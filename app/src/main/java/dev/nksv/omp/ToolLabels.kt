package dev.nksv.omp

import org.json.JSONObject

fun symbol(s:Step)=when(s.name){
 "todo"->R.drawable.ic_list_checks
 "web_search","fetch","web_fetch"->R.drawable.ic_globe
 "bash","shell"->R.drawable.ic_square_terminal
 "read"->R.drawable.ic_book_open
 "edit","patch"->R.drawable.ic_file_code_2
 "write"->R.drawable.ic_file_plus_2
 "glob","find"->R.drawable.ic_folder_open
 "grep","search"->R.drawable.ic_search
 "task","spawn_agent"->R.drawable.ic_sparkles
 "wait"->R.drawable.ic_clock
 "eval"->R.drawable.ic_braces
 "ask"->R.drawable.ic_circle_help
 "recall","retain","memory_edit","reflect"->R.drawable.ic_brain
 else->R.drawable.ic_wrench
}
internal fun Step.searchLabel()=searchName(provider).let{if(it.isEmpty())bi("Поиск в интернете","Web search") else bi("Поиск · $it","Search · $it")}

private fun commandTitle(command:String,live:Boolean):String {
 val parts=command.trim().split(Regex("""\s+"""),limit=5)
 val binary=parts.first().substringAfterLast('/')
 val sub=parts.getOrNull(1)
 return when{
  binary=="git"&&sub=="diff"->if(live)bi("Изучаю изменения","Reviewing changes") else bi("Сравнил изменения","Reviewed changes")
  binary=="git"&&sub=="status"->bi("Статус репозитория","Repository status")
  binary=="git"&&sub=="log"->bi("История коммитов","Commit history")
  binary in listOf("gradlew","gradle","mvn","npm","cargo")&&parts.drop(1).any{it.startsWith("test")}->bi("Запуск тестов","Running tests")
  binary in listOf("gradlew","gradle","mvn")&&parts.drop(1).any{it.startsWith("assemble")||it.startsWith("bundle")||it=="build"}->
   if(live)bi("Собираю приложение","Building the app") else bi("Сборка приложения","App build")
  binary in listOf("python","python3")->bi("Запуск Python","Running Python")
  binary in listOf("rg","grep","find","fd")->bi("Поиск по проекту","Project search")
  binary in listOf("ls","tree","pwd")->bi("Структура проекта","Project structure")
  else->listOf(if(live)bi("Запускаю команду","Running command") else bi("Команда","Command"),binary.take(42)).filter{it.isNotBlank()}.joinToString(" · ")
 }
}

fun summary(s:Step):String {
 val live=s.phase=="run"
 val done=s.phase=="done"
 val j=runCatching{JSONObject(s.args)}.getOrNull()
 fun field(vararg names:String)=names.firstNotNullOfOrNull{j?.optString(it)?.takeIf(String::isNotBlank)}.orEmpty().substringBefore('\n').take(100)
 fun name(doing:String,finished:String,noun:String)=if(live)doing else if(done)finished else noun
 val file=field("path","file","filePath","target").substringAfterLast('/')
 val label=when(s.name){
  "todo"->return planAction(s.args)
  "bash","shell"->return commandTitle(field("command","cmd"),live)
  "eval"->return name(bi("Выполняю JavaScript","Running JavaScript"),bi("Выполнил JavaScript","Ran JavaScript"),"JavaScript")
  "read"->name(bi("Читаю","Reading"),bi("Прочитал","Read"),bi("Чтение","Read"))
  "write"->name(bi("Создаю","Creating"),bi("Создал","Created"),bi("Запись","Write"))
  "patch","edit"->name(bi("Редактирую","Editing"),bi("Изменил","Edited"),bi("Изменение","Edit"))
  "grep","search"->name(bi("Ищу","Searching for"),bi("Поиск","Search"),bi("Поиск","Search"))
  "glob","find"->if(live)bi("Изучаю структуру","Exploring files") else bi("Структура проекта","Project structure")
  "web_search"->s.searchLabel()
  "fetch","web_fetch"->bi("Загрузка страницы","Fetching page")
  "ask"->return if(live)bi("Уточняю детали","Asking for input") else bi("Уточнение","Question")
  "task","spawn_agent"->if(live)bi("Подключаю субагента","Delegating to agent") else bi("Субагент","Subagent")
  "wait"->return if(live)bi("Жду субагентов","Waiting for agents") else bi("Ожидание субагентов","Agent wait")
  "recall"->return bi("Поиск в памяти","Memory lookup")
  "retain","memory_edit"->return bi("Обновление памяти","Memory update")
  "reflect"->return bi("Анализ памяти","Memory review")
  else->return s.name.replace('_',' ').take(70)
 }
 val detail=when(s.name){
  "grep","search","web_search","glob","find"->field("pattern","query","glob")
  "task","spawn_agent"->field("agent","name","description")
  "fetch","web_fetch"->runCatching{java.net.URI(field("url")).host}.getOrNull().orEmpty()
  else->file
 }
 return listOf(label,detail).filter(String::isNotBlank).joinToString(" ")
}
