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

private enum class AgentPage(val title:String){
 Main("Агент OMP"), Notes("Заметки и правила"), Words("Магические слова"), Context("Контекст и повторы")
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
       Item(R.drawable.ic_zap,AgentPage.Words.title,extra=if(prefs.magic)"Вкл." else "Выкл."){page=AgentPage.Words}
       Rule()
       Item(R.drawable.ic_layers,AgentPage.Context.title){page=AgentPage.Context}
      }
      RuntimeOptions(vm)
      if(!vm.busy){
       Section("Данные папки")
       SettingGroup{
        Item(R.drawable.ic_trash_2,"Очистить память OMP",vm.project?.name?:vm.active.pretty,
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
 if(fromChat)ChoiceBar(listOf(if(project!=null)"Этот проект" else if(shared)"Все ветки" else "Этот чат","Везде"),scope){scope=it}
 Hint(when{
  id==GlobalBook->"Эти записи получит модель во всех чатах и проектах."
  project!=null->"Модель получит эти записи во всех чатах проекта «${project.name}»."
  shared->"Модель получит эти записи во всех ветках с общей папкой."
  else->"Модель получит эти записи только в чате «${vm.active.pretty}»."
 })
 SettingGroup{
  if(book.notes.isNotEmpty()){
   Item(R.drawable.ic_book_marked,"Добавлять заметки","${book.notes.size} из $NoteLimit",toggle=book.useNotes){save(book.copy(useNotes=!book.useNotes))}
   book.notes.forEachIndexed{i,note->
    Rule()
    Row(Modifier.fillMaxWidth().settingTile().clickable(role=Role.Button,onClickLabel="Изменить заметку",onClick=touch{editor=i})
     .heightIn(min=56.dp).padding(horizontal=16.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically){
     Text(note,Modifier.weight(1f),fontSize=15.sp,lineHeight=21.sp,color=if(book.useNotes)Ink else Muted,
      maxLines=3,overflow=TextOverflow.Ellipsis)
     Spacer(Modifier.width(10.dp));Glyph(R.drawable.ic_pencil,Muted,18)
    }
   }
   if(book.notes.size<NoteLimit)Rule()
  }
  if(book.notes.size<NoteLimit)Item(R.drawable.ic_plus,"Добавить заметку",
   if(book.notes.isEmpty())"Факты и решения, о которых не хочется напоминать" else "",tint=Sky,arrow=false){editor=book.notes.size}
 }
 Spacer(Modifier.height(12.dp))
 SettingGroup{
  if(book.rules.isNotBlank()){
   Item(R.drawable.ic_list_checks,"Применять правила",toggle=book.useRules){save(book.copy(useRules=!book.useRules))}
   Rule()
  }
  Item(R.drawable.ic_square_pen,if(book.rules.isEmpty())"Задать правила" else "Изменить правила",
   book.rules.take(140).let{if(book.rules.length>140)"$it…" else it}.ifEmpty{"Стиль ответов, соглашения о коде и порядке работы"}){editor=-1}
 }
 Hint("Включённые записи Pocket добавляет к системным инструкциям со следующего запроса. Не сохраняйте здесь ключи и пароли.")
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
 Sheet(vm,"Инструкции проекта",close){
  Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())){
   Hint("Для всех чатов проекта «${p.name}». Текущие задачи не изменятся.")
   Field(text,"Что учитывать в этом проекте?",lines=9){text=it}
   EntryCounter(text,RulesLength,issue)
   if(book.rules.isNotBlank()){
    Item(R.drawable.ic_list_checks,"Применять инструкции",toggle=enabled){enabled=!enabled}
   }
   if(value.isEmpty()&&book.rules.isNotEmpty()){
    Primary("Удалить инструкции",background=Alarm){deleting=true}
   }else{
    Primary("Сохранить",issue==null&&value.isNotEmpty()&&(value!=book.rules||enabled!=book.useRules)){save(value)}
   }
  }
 }
 if(deleting)Confirm("Удалить инструкции?","Заметки проекта и общие правила сохранятся.","Удалить",{deleting=false}){save("")}
}

private fun entryIssue(text:String,limit:Int)=when{
 '\u0000' in text->"Удалите нулевой символ из текста"
 text.length>limit->"Сократите текст до $limit символов"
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
  Confirm(if(rule)"Удалить правила?" else "Удалить заметку?","Уже отправленные сообщения и ответы модели не изменятся.",
   "Удалить",{deleting=false}){save("")}
  return
 }
 AlertDialog(onDismissRequest=close,containerColor=Panel,title={Text(if(rule)"Правила" else "Заметка",color=Ink)},
  text={
   Column(Modifier.verticalScroll(rememberScrollState())){
    Field(text,if(rule)"Например, отвечай по-русски и приводи команды проверки" else "Что учесть в следующих ответах?",lines=if(rule)9 else 6){text=it}
    EntryCounter(text,limit,issue)
    if(draft.isNotBlank()&&text.isBlank())TextButton({text=draft.trim()}){Text("Вставить черновик",color=Sky)}
    if(original.isNotEmpty())TextButton({deleting=true}){Text(if(rule)"Удалить правила" else "Удалить заметку",color=Alarm)}
   }
  },confirmButton={TextButton({save(text.trim())},enabled=issue==null&&text.isNotBlank()&&text.trim()!=original){Text("Сохранить")}},
  dismissButton={TextButton(close){Text("Отмена")}})
}

@Composable private fun WordSettings(vm:Pocket){
 val f=vm.features
 val p=f.prefs
 SettingGroup{
  Item(R.drawable.ic_sparkles,"Учитывать слова в запросах","OMP добавит скрытую подсказку к запросу.",toggle=p.magic){
   f.update(p.copy(magic=!p.magic))
  }
 }
 Hint(if(p.magic)"Пишите строчными буквами как отдельное слово. В коде, путях и разметке слова не срабатывают."
  else "При включении восстановится ваш выбор.")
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
 if(!vm.advancedTools||!vm.editing)Hint("Для слов с замком можно сохранить выбор заранее. Доступ к инструментам они не включают.")
}

@Composable private fun ContextSettings(vm:Pocket){
 val f=vm.features
 val p=f.prefs
 SettingGroup{
  Item(R.drawable.ic_list_tree,"Дерево проекта","Передавать модели структуру папок и имена файлов.",toggle=p.tree){f.update(p.copy(tree=!p.tree))}
  Rule()
  Item(R.drawable.ic_layers,"Расширенный контекст","Если модель поддерживает длинные запросы. Они могут стоить дороже.",
   toggle=p.extended){f.update(p.copy(extended=!p.extended))}
 }
 Section("Сжатие истории")
 SettingGroup{
  Item(R.drawable.ic_archive,"Автосжатие","Освобождать место до заполнения окна контекста.",toggle=p.autoCompact){f.update(p.copy(autoCompact=!p.autoCompact))}
  if(p.autoCompact&&!(p.notebook&&vm.editing)){
   Rule()
   Item(R.drawable.ic_clock,"Готовить сводку заранее","Меньше ожидания у порога сжатия, но возможны дополнительные запросы к модели.",
    toggle=p.precompute){f.update(p.copy(precompute=!p.precompute))}
  }
 }
 if(p.autoCompact){
  Section("Порог заполнения окна")
  val values=listOf(-1,60,80,90)
  ChoiceBar(listOf("Авто","60%","80%","90%"),values.indexOf(p.threshold)){f.update(p.copy(threshold=values[it]))}
  Hint(when{
   p.notebook&&vm.editing->"Если работает тетрадь, OMP перенесёт её и недавние сообщения в новое окно вместо сводки."
   p.threshold<0->"OMP сам оставит место для ответа с учётом размера окна модели."
   else->"OMP начнёт сжимать историю при заполнении ${p.threshold}% окна модели."
  })
 }
 Section("Повторы при сбоях API")
 val counts=listOf(0,1,3,10)
 ChoiceBar(listOf("Нет","1","3","10"),counts.indexOf(p.retries)){f.update(p.copy(retries=counts[it]))}
 Hint("Сколько раз OMP может повторить запрос при временной ошибке провайдера.")
}

@Composable fun AgentShortcuts(vm:Pocket){
 var tab by rememberSaveable{mutableIntStateOf(0)}
 fun insert(text:String){
  if(text.length>DraftLimit){vm.toast("Сократите черновик, чтобы вставить текст");return}
  vm.updateDraft(text);vm.sheet=PocketSheet.None
 }
 Sheet(vm,"Быстрые действия"){
  ChoiceBar(listOf("Слова","Команды","Заметки"),tab){tab=it}
  key(tab){
   Column(Modifier.weight(1f,fill=false).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top=10.dp)){
    val slash=vm.draft.trimStart().startsWith('/')
    when(tab){
     0->{
      val prefs=vm.features.prefs
      val advanced=vm.advancedTools&&vm.editing
      val words=MagicWord.entries.filter{it.key !in prefs.disabled&&(it.needs.isEmpty()||advanced)}
      when{
       !prefs.magic->Item(R.drawable.ic_sparkles,"Магические слова","Включите, чтобы вставлять их в запросы.",toggle=false){vm.features.update(prefs.copy(magic=true))}
       words.isEmpty()->Hint("Нет доступных слов. Выберите слова в настройках агента.")
       else->{
        if(slash)Hint("Слова доступны для обычных сообщений.")
        words.forEach{word->Shortcut(word.word,word.detail,!slash){insert(word.insert(vm.draft))}}
        if(!advanced)Hint("Для остальных слов включите субагентов и команды.")
       }
      }
     }
     1->{
      val files=vm.attachments.isNotEmpty()
      val empty=vm.draft.isBlank()
      Hint(when{
       files->"Отправьте или уберите вложения. Команды OMP работают без файлов."
       slash->"В черновике уже есть команда. Очистите его перед выбором другой."
       !empty->"К /compact можно добавить текст черновика как указание, что сохранить. Для остальных команд нужен пустой черновик."
       else->"Команда попадёт в черновик. Отправьте её, когда будете готовы."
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
 Row(Modifier.fillMaxWidth().clip(rounded(14)).clickable(enabled=enabled,role=Role.Button,onClickLabel="Вставить $label",onClick=touch(onTap))
  .heightIn(min=56.dp).padding(horizontal=8.dp,vertical=11.dp),verticalAlignment=Alignment.CenterVertically){
  Column(Modifier.weight(1f)){
   Text(label,color=if(enabled)Ink else Quiet,fontSize=16.sp,fontFamily=Mono,fontWeight=Bold)
   Text(detail,color=if(enabled)Muted else Quiet,fontSize=14.sp,lineHeight=19.sp,modifier=Modifier.padding(top=3.dp))
  }
  Spacer(Modifier.width(12.dp));Glyph(R.drawable.ic_plus,if(enabled)Sky else Quiet,20)
 }
}
