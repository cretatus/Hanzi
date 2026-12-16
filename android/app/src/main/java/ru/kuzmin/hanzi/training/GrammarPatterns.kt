package ru.kuzmin.hanzi.training

data class GrammarPattern(val id: String, val title: String, val detection: Regex, val explanation: String)

val GRAMMAR_PATTERNS = listOf(
    GrammarPattern("ba", "把: действие над объектом", Regex("把.+"), "Объект перед глаголом: 把 + объект + действие и его результат."),
    GrammarPattern("bei", "被: пассивная конструкция", Regex("被.+"), "Объект воздействия + 被 + исполнитель (необязательно) + действие."),
    GrammarPattern("yinwei_suoyi", "因为…所以…", Regex("因为.+所以"), "Причина, затем следствие: потому что… поэтому…"),
    GrammarPattern("suiran_danshi", "虽然…但是…", Regex("虽然.+(但是|可是|不过)"), "Уступка и противопоставление: хотя… но…"),
    GrammarPattern("ruguo_jiu", "如果…就…", Regex("如果.+就"), "Условие и результат: если… то…"),
    GrammarPattern("yibian_yibian", "一边…一边…", Regex("一边.+一边"), "Два одновременно выполняемых действия."),
    GrammarPattern("yue_yue", "越…越…", Regex("越.+越"), "Зависимое усиление: чем… тем…"),
    GrammarPattern("budan_erqie", "不但…而且…", Regex("不但.+而且"), "Не только… но и…"),
    GrammarPattern("yi_jiu", "一…就…", Regex("一.+就"), "Как только… сразу… Проверяйте, не является ли 一 просто числительным."),
    GrammarPattern("bi", "比: сравнение", Regex(".+比.+"), "А + 比 + Б + признак. Встречаются и другие употребления 比."),
    GrammarPattern("meiyou", "没有: отсутствие / отрицание", Regex("没有"), "Отсутствие обладания или отрицание совершившегося действия; уточняйте смысл по фразе."),
    GrammarPattern("shi_de", "是…的: обстоятельства события", Regex("是.+的"), "Выделение обстоятельств события; совпадение слов ещё не доказывает эту конструкцию."),
)
private val grammarMarker = Regex("\\[grammar:([a-z0-9_-]+)]")
fun grammarTags(construction: String): Set<String> = grammarMarker.findAll(construction).map { it.groupValues[1] }.toSet()
fun withoutGrammarTags(construction: String): String = grammarMarker.replace(construction, "").trim()
fun withGrammarTags(construction: String, tags: Collection<String>): String =
    (listOf(construction.trim()) + tags.distinct().filter { id -> id !in grammarTags(construction) && GRAMMAR_PATTERNS.any { it.id==id } }
        .map { "[grammar:$it]" }).filter(String::isNotBlank).joinToString(" ")
fun suggestedGrammar(content: String): List<GrammarPattern> = GRAMMAR_PATTERNS.filter { it.detection.containsMatchIn(content) }
