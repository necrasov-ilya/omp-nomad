package dev.nksv.omp

// One aligned list per phase. Pick a permutation with a step coprime to 30,
// so a long request doesn't repeat a phrase until its phase deck has cycled.
internal enum class WorkPhase(ru:String,en:String){
 Think(
  "Размышляю|Собираю мысли|Перебираю варианты|Проверяю догадку|Смотрю под другим углом|Вникаю в детали|Ищу закономерность|Выстраиваю логику|Прикидываю ход|Уточняю нюансы|Сравниваю подходы|Ищу зацепку|Сопоставляю факты|Распутываю узел|Углубляюсь|Прокладываю маршрут|Думаю на шаг вперёд|Обдумываю план|Оцениваю масштаб|Ищу короткий путь|Взвешиваю варианты|Делаю мысленный эскиз|Раскладываю по полочкам|Ловлю мысль|Держу нить|Сверяюсь с картой|Нащупываю решение|Подбираю ключ|Мысленно проверяю|Отмечаю главное",
  "Thinking|Gathering my thoughts|Exploring options|Testing a hunch|Looking from another angle|Digging into details|Looking for a pattern|Building the logic|Considering the next move|Checking the nuances|Comparing approaches|Looking for clues|Connecting facts|Untangling a knot|Diving deeper|Mapping a route|Thinking ahead|Working out a plan|Sizing things up|Finding a shortcut|Weighing options|Sketching an idea|Sorting things out|Following a thought|Holding the thread|Checking the map|Feeling out a solution|Finding the right key|Doing a mental check|Picking out the essentials"),
 Search(
  "Ищу зацепки|Копаю глубже|Иду по следу|Собираю сведения|Ищу совпадения|Изучаю источники|Сверяю ориентиры|Ищу нужное место|Смотрю внимательнее|Расширяю поиск|Собираю факты|Осматриваюсь|Изучаю местность|Ищу нужную деталь|Проверяю направление|Ищу полезные примеры|Изучаю контекст|Отсеиваю лишнее|Просматриваю данные|Ищу ответ|Иду по цепочке|Вглядываюсь в детали|Ищу подсказки|Читаю между строк|Смотрю, что рядом|Разбираюсь в структуре|Намечаю путь|Собираю картину|Сужаю круг|Поднимаю материалы",
  "Looking for leads|Digging deeper|Following the trail|Gathering information|Looking for matches|Exploring sources|Checking landmarks|Finding the right spot|Taking a closer look|Broadening the search|Gathering facts|Looking around|Surveying the terrain|Finding the missing detail|Checking my bearings|Looking for examples|Studying the context|Filtering out noise|Scanning the data|Looking for answers|Following the chain|Zooming in|Looking for hints|Reading between the lines|Looking nearby|Exploring the structure|Tracing a path|Piecing it together|Narrowing it down|Pulling up references"),
 Work(
  "Экспериментирую|Работаю с инструментами|Разбираюсь на месте|Собираю по частям|Прохожу этап|Продвигаюсь|Работаю над деталями|Иду по плану|Делаю следующий шаг|Проверяю на практике|Разбираю задачу|Подгоняю детали|Работаю над решением|Ищу рабочий вариант|Двигаюсь дальше|Уточняю ход работы|Проверяю результат|Пробую подход|Вникаю в процесс|Беру инструмент|Делаю ещё один проход|Слежу за ходом работы|Иду шаг за шагом|Прорабатываю детали|Держу курс|Решаю по порядку|Смотрю, как идёт|Проверяю гипотезу|Разворачиваю инструменты|Довожу до ума",
  "Experimenting|Using tools|Working it out|Assembling the pieces|Working through a step|Making progress|Working on details|Following the plan|Taking the next step|Trying it in practice|Breaking down the task|Fitting pieces together|Working on a solution|Looking for a working option|Moving forward|Checking progress|Checking the result|Trying an approach|Following the process|Reaching for a tool|Making another pass|Tracking progress|Going step by step|Refining the details|Staying on course|Working in order|Seeing how it goes|Testing a hypothesis|Setting out the tools|Fine-tuning"),
 Write(
  "Пишу ответ|Свожу всё воедино|Формулирую|Собираю ответ|Подбираю слова|Объясняю по порядку|Расставляю акценты|Вычленяю суть|Перехожу к сути|Оформляю мысли|Складываю в слова|Соединяю детали|Собираю итог|Пишу по существу|Составляю ответ|Намечаю выводы|Уточняю формулировку|Связываю части|Раскрываю детали|Записываю результат|Переношу на бумагу|Вывожу строку|Подвожу итог|Укладываю мысли|Описываю решение|Расставляю точки|Пишу дальше|Заполняю страницу|Отвечаю|Подбираю формулировки",
  "Writing a reply|Bringing it together|Finding the phrasing|Composing a response|Choosing words|Explaining in order|Adding emphasis|Extracting the gist|Getting to the point|Shaping my thoughts|Putting it into words|Connecting the details|Gathering the results|Keeping it relevant|Drafting an answer|Outlining conclusions|Clarifying the wording|Linking the parts|Spelling out details|Writing down results|Putting pen to paper|Writing a line|Summing it up|Organizing my thoughts|Describing the solution|Adding punctuation|Writing on|Filling the page|Answering|Choosing a turn of phrase"),
 Camp(
  "Завариваю горячий шоколад|Развожу костёр|Обустраиваю лагерь|Грею чайник|Ставлю палатку|Поправляю рюкзак|Подкидываю дров|Настраиваю компас|Перевожу дух|Зажигаю фонарь|Смотрю на звёзды|Завариваю чай|Сверяю маршрут|Ищу перевал|Распаковываю припасы|Считаю искры|Чищу котелок|Иду к вершине|Грею руки|Запасаюсь терпением|Перешнуровываю ботинки|Достаю карту|Смотрю за горизонт|Обхожу камни|Выбираю тропу|Собираю хворост|Натягиваю тент|Вслушиваюсь в лес|Ищу Полярную звезду|Готовлю кофе",
  "Making hot chocolate|Lighting a campfire|Setting up camp|Warming the kettle|Pitching a tent|Adjusting my pack|Adding firewood|Checking the compass|Catching my breath|Lighting the lantern|Stargazing|Brewing tea|Checking the route|Finding the pass|Unpacking supplies|Counting sparks|Cleaning the pot|Climbing to the summit|Warming my hands|Practicing patience|Tying my boots|Unfolding the map|Looking beyond the horizon|Stepping around rocks|Choosing a trail|Gathering kindling|Stretching the tarp|Listening to the woods|Finding the North Star|Making coffee");

 val russian=ru.split('|')
 val english=en.split('|')
 fun phrase(seed:Int,step:Int,en:Boolean):String {
  val deck=if(en)english else russian
  return deck[Math.floorMod(seed+step*7,deck.size)]
 }
}

internal fun workLabel(run:LiveRun?,line:Line,live:Boolean,tick:Int):String {
 val progress=run?.label.orEmpty()
 val tool=line.steps.lastOrNull{it.phase=="run"}
 if(run?.pending!=null||run?.stopping==true||progress.contains("·")||progress in listOf(
  "В очереди","Queued","Восстанавливаю связь","Повторяю","Reconnecting","Retrying"))return progress
 if(!live)return tool?.let(::summary)?:progress.ifBlank{bi("Работаю","Working")}
 val phase=when{
  tick>0&&tick%7==5->WorkPhase.Camp
  tool?.name in setOf("grep","find","read","glob","web_search","fetch","web_fetch")->WorkPhase.Search
  tool!=null->WorkPhase.Work
  line.body.isNotBlank()->WorkPhase.Write
  else->WorkPhase.Think
 }
 return phase.phrase(line.id.hashCode(),if(phase==WorkPhase.Camp)tick/7 else tick,Language.english)
}

internal fun elapsedLabel(ms:Long):String {
 val sec=ms/1000L
 return when{
  sec<1->bi("<1 с","<1s")
  sec<60->bi("$sec с","${sec}s")
  else->bi("${sec/60} мин ${sec%60} с","${sec/60}m ${sec%60}s")
 }
}
