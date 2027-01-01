package dev.nksv.omp

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

private enum class AgentPage(private val text:()->String){
 Main({bi("Агент OMP","OMP agent")}), Notes({bi("Заметки и правила","Notes and rules")}), Words({bi("Магические слова","Magic words")}), Context({bi("Контекст и повторы","Context and retries")});
 val title get()=text()
}

@Composable fun AgentSettings(vm:Pocket){
 var page by rememberSaveable{mutableStateOf(AgentPage.Main)}
 val back:()->Unit={if(page==AgentPage.Main)vm.panel=PocketPanel.None else page=AgentPage.Main}
 BackHandler(page!=AgentPage.Main,onBack=back)
 val main=rememberScrollState()
 Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally){
  Head(page.title,onBack=back)
  SectionContent(page,Modifier.weight(1f)){shown->
   val scroll=if(shown==AgentPage.Main)main else rememberScrollState()
   Column(Modifier.widthIn(max=640.dp).fillMaxSize().verticalScroll(scroll).padding(horizontal=15.dp)){
    when(shown){
     AgentPage.Notes->Books(vm)
     AgentPage.Words->WordSettings(vm)
     AgentPage.Context->ContextSettings(vm)
     AgentPage.Main->{
      val prefs=vm.features.prefs
      SettingGroup{
       Item(R.drawable.ic_book_marked,AgentPage.Notes.title){page=AgentPage.Notes}
       Rule()
       Item(R.drawable.ic_zap,AgentPage.Words.title,extra=if(prefs.magic)bi("Вкл.","On") else bi("Выкл.","Off")){page=AgentPage.Words}
       Rule()
       Item(R.drawable.ic_layers,AgentPage.Context.title){page=AgentPage.Context}
      }
      RuntimeOptions(vm)
      if(!vm.busy){
       Section(bi("Данные папки","Workspace data"))
       SettingGroup{
        Item(R.drawable.ic_trash_2,bi("Очистить память OMP","Clear OMP memory"),vm.project?.name?:vm.active.pretty,
         tint=Alarm,arrow=false){vm.sheet=PocketSheet.ForgetMemory}
       }
      }
     }
    }
    Spacer(Modifier.height(16.dp))
   }
  }
 }
}

@Composable private fun Hint(text:String){
 Text(text,color=Muted,fontSize=13.sp,lineHeight=18.sp,modifier=Modifier.padding(horizontal=5.dp,vertical=9.dp))
}

@Composable private fun Books(vm:Pocket,fromChat:Boolean=false){
 val features=vm.features
 val project=vm.project
 val workspaceId=vm.active.workspaceId
 val shared=fromChat&&project==null&&vm.chats.any{it.id!=vm.active.id&&it.workspaceId==workspaceId}
 var scope by rememberSaveable(workspaceId){mutableIntStateOf(0)}
 val id=if(fromChat&&scope==0)workspaceId else GlobalBook
 val book=remember(features,id,features.bookRevision){features.book(id)}
 var editor by rememberSaveable(id){mutableStateOf<Int?>(null)}
 fun save(next:AgentBook){
  features.saveBook(id,next)
  // Keep a standalone, still-empty chat reachable after switching away from its private folder.
  if(project==null&&id==workspaceId&&vm.active.lines.isEmpty()&&vm.chats.none{it.id==vm.active.id})vm.replace(vm.active)
 }
 if(fromChat)ChoiceBar(listOf(if(project!=null)bi("Этот проект","This project") else if(shared)bi("Все ветки","All branches") else bi("Этот чат","This chat"),bi("Везде","Everywhere")),scope){scope=it}
 Hint(when{
  id==GlobalBook->bi("Эти записи получит модель во всех чатах и проектах.","These entries apply to all chats and projects.")
  project!=null->bi("Модель получит эти записи во всех чатах проекта «${project.name}».","These entries apply to every chat in “${project.name}”.")
  shared->bi("Модель получит эти записи во всех ветках с общей папкой.","These entries apply to all branches sharing this workspace.")
  else->bi("Модель получит эти записи только в чате «${vm.active.pretty}».","These entries apply only to “${vm.active.pretty}”.")
 })
 SettingGroup{
  if(book.notes.isNotEmpty()){
   Item(R.drawable.ic_book_marked,bi("Добавлять заметки","Include notes"),bi("${book.notes.size} из $NoteLimit","${book.notes.size} of $NoteLimit"),toggle=book.useNotes){save(book.copy(useNotes=!book.useNotes))}
   book.notes.forEachIndexed{i,note->
    Rule()
    Row(Modifier.fillMaxWidth().settingTile().clickable(role=Role.Button,onClickLabel=bi("Изменить заметку","Edit note"),onClick=touch{editor=i})
     .heightIn(min=56.dp).padding(horizontal=16.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically){
     Text(note,Modifier.weight(1f),fontSize=15.sp,lineHeight=21.sp,color=if(book.useNotes)Ink else Muted,
      maxLines=3,overflow=TextOverflow.Ellipsis)
     Spacer(Modifier.width(10.dp));Glyph(R.drawable.ic_pencil,Muted,18)
    }
   }
   if(book.notes.size<NoteLimit)Rule()
  }
  if(book.notes.size<NoteLimit)Item(R.drawable.ic_plus,bi("Добавить заметку","Add note"),
   if(book.notes.isEmpty())bi("Факты и решения, о которых не хочется напоминать","Facts and decisions to remember") else "",tint=Sky,arrow=false){editor=book.notes.size}
 }
 Spacer(Modifier.height(12.dp))
 SettingGroup{
  if(book.rules.isNotBlank()){
   Item(R.drawable.ic_list_checks,bi("Применять правила","Apply rules"),toggle=book.useRules){save(book.copy(useRules=!book.useRules))}
   Rule()
  }
  Item(R.drawable.ic_square_pen,if(book.rules.isEmpty())bi("Задать правила","Add rules") else bi("Изменить правила","Edit rules"),
   book.rules.take(140).let{if(book.rules.length>140)"$it…" else it}.ifEmpty{bi("Стиль ответов, соглашения о коде и порядке работы","Answer style, coding conventions and workflow")}){editor=-1}
 }
 Hint(bi("Включённые записи Bivak добавляет к системным инструкциям со следующего запроса. Не сохраняйте здесь ключи и пароли.","Bivak adds enabled entries to system instructions starting with your next request. Keep keys and passwords out of notes and rules."))
 editor?.let{index->
  val rule=index<0
  val original=if(rule)book.rules else book.notes.getOrNull(index).orEmpty()
  BookEditor(rule,original,if(fromChat)vm.draft else "",{editor=null}){value->
   if(rule)save(book.copy(rules=value))
   else{
    val notes=book.notes.toMutableList()
    when{
     value.isEmpty()->notes.removeAt(index)
     index==notes.size->notes.add(value)
     else->notes[index]=value
    }
    save(book.copy(notes=notes))
   }
   editor=null
  }
 }
}

// The active chat may still belong to another workspace when a project opens.
// Bind the saved draft and the same rule book used by chat shortcuts to the selected project.
@Composable internal fun ProjectInstructions(vm:Pocket,p:Project,close:()->Unit)=key(p.id){
 val features=vm.features
 val book=remember(features,p.id,features.bookRevision){features.book(p.id)}
 var text by rememberSaveable{mutableStateOf(book.rules)}
 var enabled by rememberSaveable{mutableStateOf(book.rules.isBlank()||book.useRules)}
 var deleting by rememberSaveable{mutableStateOf(false)}
 val value=text.trim()
 val issue=entryIssue(text,RulesLength)
 fun save(next:String){
  features.saveBook(p.id,book.copy(rules=next,useRules=next.isEmpty()||enabled))
  close()
 }
 Sheet(vm,bi("Инструкции проекта","Project instructions"),close){
  Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())){
   Hint(bi("Для всех чатов проекта «${p.name}». Текущие задачи не изменятся.","Applies to all chats in “${p.name}”. Current tasks will continue unchanged."))
   Field(text,bi("Что учитывать в этом проекте?","What should the agent know about this project?"),lines=9){text=it}
   EntryCounter(text,RulesLength,issue)
   if(book.rules.isNotBlank()){
    Item(R.drawable.ic_list_checks,bi("Применять инструкции","Apply instructions"),toggle=enabled){enabled=!enabled}
   }
   if(value.isEmpty()&&book.rules.isNotEmpty()){
    Primary(bi("Удалить инструкции","Delete instructions"),background=Alarm){deleting=true}
   }else{
    Primary(bi("Сохранить","Save"),issue==null&&value.isNotEmpty()&&(value!=book.rules||enabled!=book.useRules)){save(value)}
   }
  }
 }
 if(deleting)Confirm(bi("Удалить инструкции?","Delete instructions?"),bi("Заметки проекта и общие правила сохранятся.","Project notes and global rules will be kept."),bi("Удалить","Delete"),{deleting=false}){save("")}
}

private fun entryIssue(text:String,limit:Int)=when{
 '\u0000' in text->bi("Удалите нулевой символ из текста","Remove the null character")
 text.length>limit->bi("Сократите текст до $limit символов","Shorten the text to $limit characters")
 else->null
}
@Composable private fun EntryCounter(text:String,limit:Int,issue:String?){
 Text(issue?:"${text.length} / $limit",color=if(issue!=null)Alarm else Muted,fontSize=13.sp,modifier=Modifier.padding(6.dp))
}

@Composable private fun BookEditor(rule:Boolean,original:String,draft:String,close:()->Unit,save:(String)->Unit){
 var text by rememberSaveable{mutableStateOf(original)}
 var deleting by rememberSaveable{mutableStateOf(false)}
 val limit=if(rule)RulesLength else NoteLength
 val issue=entryIssue(text,limit)
 if(deleting){
  Confirm(if(rule)bi("Удалить правила?","Delete rules?") else bi("Удалить заметку?","Delete note?"),bi("Уже отправленные сообщения и ответы модели не изменятся.","Sent messages and replies will stay the same."),
   bi("Удалить","Delete"),{deleting=false}){save("")}
  return
 }
 AlertDialog(onDismissRequest=close,containerColor=Panel,title={Text(if(rule)bi("Правила","Rules") else bi("Заметка","Note"),color=Ink)},
  text={
   Column(Modifier.verticalScroll(rememberScrollState())){
    Field(text,if(rule)bi("Например, отвечай по-русски и приводи команды проверки","For example, answer in English and include verification commands") else bi("Что учесть в следующих ответах?","What should the agent remember?"),lines=if(rule)9 else 6){text=it}
    EntryCounter(text,limit,issue)
    if(draft.isNotBlank()&&text.isBlank())TextButton({text=draft.trim()}){Text(bi("Вставить черновик","Insert draft"),color=Sky)}
    if(original.isNotEmpty())TextButton({deleting=true}){Text(if(rule)bi("Удалить правила","Delete rules") else bi("Удалить заметку","Delete note"),color=Alarm)}
   }
  },confirmButton={TextButton({save(text.trim())},enabled=issue==null&&text.isNotBlank()&&text.trim()!=original){Text(bi("Сохранить","Save"))}},
  dismissButton={TextButton(close){Text(bi("Отмена","Cancel"))}})
}

@Composable private fun WordSettings(vm:Pocket){
 val f=vm.features
 val p=f.prefs
 SettingGroup{
  Item(R.drawable.ic_sparkles,bi("Учитывать слова в запросах","Detect magic words in prompts"),bi("OMP добавит скрытую подсказку к запросу.","OMP adds hidden guidance to the prompt."),toggle=p.magic){
   f.update(p.copy(magic=!p.magic))
  }
 }
 Hint(if(p.magic)bi("Пишите строчными буквами как отдельное слово. В коде, путях и разметке слова не срабатывают.","Type each word separately in lowercase. Words in code, paths and markup are ignored.")
  else bi("При включении восстановится ваш выбор.","Turn this on to restore your selection."))
 if(!p.magic)return
 SettingGroup{
  MagicWord.entries.forEachIndexed{i,word->
   if(i!=0)Rule()
   val enabled=word.key !in p.disabled
   val available=word.needs.isEmpty()||vm.advancedTools&&vm.editing
   val detail=word.detail
   Item(if(available)R.drawable.ic_zap else R.drawable.ic_lock,word.word,detail,toggle=enabled){
    f.update(p.copy(disabled=if(enabled)p.disabled+word.key else p.disabled-word.key))
   }
  }
 }
 if(!vm.advancedTools||!vm.editing)Hint(bi("Для слов с замком можно сохранить выбор заранее. Доступ к инструментам они не включают.","You can select locked words in advance. This does not grant tool access."))
}

@Composable private fun ContextSettings(vm:Pocket){
 val f=vm.features
 val p=f.prefs
 SettingGroup{
  Item(R.drawable.ic_list_tree,bi("Дерево проекта","Project tree"),bi("Передавать модели структуру папок и имена файлов.","Share the folder structure and file names with the model."),toggle=p.tree){f.update(p.copy(tree=!p.tree))}
  Rule()
  Item(R.drawable.ic_layers,bi("Расширенный контекст","Extended context"),bi("Если модель поддерживает длинные запросы. Они могут стоить дороже.","Longer prompts may cost more on supported models."),
   toggle=p.extended){f.update(p.copy(extended=!p.extended))}
 }
 Section(bi("Сжатие истории","History compaction"))
 SettingGroup{
  Item(R.drawable.ic_archive,bi("Автосжатие","Auto-compact"),bi("Освобождать место до заполнения окна контекста.","Free up space before the context window fills up."),toggle=p.autoCompact){f.update(p.copy(autoCompact=!p.autoCompact))}
  if(p.autoCompact&&!(p.notebook&&vm.editing)){
   Rule()
   Item(R.drawable.ic_clock,bi("Готовить сводку заранее","Prepare summary in advance"),bi("Меньше ожидания у порога сжатия, но возможны дополнительные запросы к модели.","Reduces waiting at the compaction threshold but may trigger more model requests."),
    toggle=p.precompute){f.update(p.copy(precompute=!p.precompute))}
  }
 }
 if(p.autoCompact){
  Section(bi("Порог заполнения окна","Context threshold"))
  val values=listOf(-1,60,80,90)
  ChoiceBar(listOf(bi("Авто","Auto"),"60%","80%","90%"),values.indexOf(p.threshold)){f.update(p.copy(threshold=values[it]))}
  Hint(when{
   p.notebook&&vm.editing->bi("Если работает тетрадь, OMP перенесёт её и недавние сообщения в новое окно вместо сводки.","When the notebook is active, OMP moves it and recent messages to a fresh context window.")
   p.threshold<0->bi("OMP сам оставит место для ответа с учётом размера окна модели.","OMP reserves room for a reply based on the model’s context window.")
   else->bi("OMP начнёт сжимать историю при заполнении ${p.threshold}% окна модели.","OMP starts compacting history when the context window is ${p.threshold}% full.")
  })
 }
 Section(bi("Повторы при сбоях API","Retry API requests"))
 val counts=listOf(0,1,3,10)
 ChoiceBar(listOf(bi("Нет","None"),"1","3","10"),counts.indexOf(p.retries)){f.update(p.copy(retries=counts[it]))}
 Hint(bi("Сколько раз OMP может повторить запрос при временной ошибке провайдера.","How many times OMP can retry a request after a temporary provider error."))
}

@Composable fun AgentShortcuts(vm:Pocket){
 var tab by rememberSaveable{mutableIntStateOf(0)}
 fun insert(text:String){
  if(text.length>DraftLimit){vm.toast(bi("Сократите черновик, чтобы вставить текст","Shorten your draft to insert this text"));return}
  vm.updateDraft(text);vm.sheet=PocketSheet.None
 }
 Sheet(vm,bi("Быстрые действия","Quick actions")){
  ChoiceBar(listOf(bi("Слова","Words"),bi("Команды","Commands"),bi("Заметки","Notes")),tab){tab=it}
  key(tab){
   Column(Modifier.weight(1f,fill=false).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top=10.dp)){
    val slash=vm.draft.trimStart().startsWith('/')
    when(tab){
     0->{
      val prefs=vm.features.prefs
      val advanced=vm.advancedTools&&vm.editing
      val words=MagicWord.entries.filter{it.key !in prefs.disabled&&(it.needs.isEmpty()||advanced)}
      when{
       !prefs.magic->Item(R.drawable.ic_sparkles,AgentPage.Words.title,bi("Включите, чтобы вставлять их в запросы.","Turn this on to insert words in prompts."),toggle=false){vm.features.update(prefs.copy(magic=true))}
       words.isEmpty()->Hint(bi("Нет доступных слов. Выберите слова в настройках агента.","No available words. Choose words in agent settings."))
       else->{
        if(slash)Hint(bi("Слова доступны для обычных сообщений.","Magic words are available for regular messages."))
        words.forEach{word->Shortcut(word.word,word.detail,!slash){insert(word.insert(vm.draft))}}
        if(!advanced)Hint(bi("Для остальных слов включите субагентов и команды.","Enable subagents and commands to use more words."))
       }
      }
     }
     1->{
      val files=vm.attachments.isNotEmpty()
      val empty=vm.draft.isBlank()
      Hint(when{
       files->bi("Отправьте или уберите вложения. Команды OMP работают без файлов.","Send or remove attachments. OMP commands require a message without files.")
       slash->bi("В черновике уже есть команда. Очистите его перед выбором другой.","Your draft already contains a command. Clear it to select another.")
       !empty->bi("К /compact можно добавить текст черновика как указание, что сохранить. Для остальных команд нужен пустой черновик.","Use your draft with /compact to specify what to keep. Other commands need an empty draft.")
       else->bi("Команда попадёт в черновик. Отправьте её, когда будете готовы.","The command will appear in your draft. Send it when ready.")
      })
      agentCommands.forEach{cmd->
       if(!cmd.memory||vm.nativeMemory&&vm.editing){
        Shortcut(cmd.text,cmd.detail,!files&&(empty||cmd.text=="/compact"&&!slash)){
         insert(if(empty)cmd.text else "${cmd.text} ${vm.draft}")
        }
       }
      }
     }
     else->Books(vm,fromChat=true)
    }
   }
  }
 }
}

@Composable private fun Shortcut(label:String,detail:String,enabled:Boolean,onTap:()->Unit){
 Row(Modifier.fillMaxWidth().clip(rounded(14)).clickable(enabled=enabled,role=Role.Button,onClickLabel=bi("Вставить $label","Insert $label"),onClick=touch(onTap))
  .heightIn(min=56.dp).padding(horizontal=8.dp,vertical=11.dp),verticalAlignment=Alignment.CenterVertically){
  Column(Modifier.weight(1f)){
   Text(label,color=if(enabled)Ink else Quiet,fontSize=16.sp,fontFamily=Mono,fontWeight=Bold)
   Text(detail,color=if(enabled)Muted else Quiet,fontSize=14.sp,lineHeight=19.sp,modifier=Modifier.padding(top=3.dp))
  }
  Spacer(Modifier.width(12.dp));Glyph(R.drawable.ic_plus,if(enabled)Sky else Quiet,20)
 }
}
