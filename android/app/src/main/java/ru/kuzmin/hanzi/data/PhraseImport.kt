package ru.kuzmin.hanzi.data

import org.json.JSONArray
import org.json.JSONObject

data class PhraseImportPreview(
    val phrases: List<DictionaryPhrase> = emptyList(),
    val issues: List<String> = emptyList(),
    val sourceCount: Int = 0,
    /** Temporary negative IDs are replaced with database IDs in the import transaction. */
    val newWords: List<HanziCard> = emptyList(),
    val wordReadings: Map<Long, String> = emptyMap(),
) {
    val exerciseCounts: Map<ExerciseType, Int> get() = phrases
        .flatMap { phrase -> phrase.exerciseData.keys + phrase.cardExerciseData.values.flatMap { it.keys } }
        .groupingBy { it }.eachCount()
}

data class PhraseImportResult(val added: Int, val updated: Int, val wordsAdded: Int = 0)

internal fun phraseImportHanzi(value: String): String = value.trim().replace(Regex("\\d+$"), "")
internal fun phraseImportPinyin(value: String): String = compactCardPinyin(value).lowercase(java.util.Locale.ROOT)
internal fun phraseImportCardKey(card: HanziCard): String =
    phraseImportHanzi(card.hanzi) + "\u0000" + phraseImportPinyin(card.pinyin)
internal fun phraseImportIdentity(card: HanziCard): String =
    phraseImportHanzi(card.hanzi) + "\u0000" + cardReadingKey(card.pinyin)
private fun sentenceLetters(value: String): String = value.filter(Char::isLetterOrDigit)

/** Parses untrusted AI output. Invalid exercises never enable an exercise type. */
fun parsePhraseImport(text: String, setId: Long, catalog: List<HanziCard>): PhraseImportPreview {
    if (text.isBlank()) return PhraseImportPreview()
    val issues = mutableListOf<String>()
    val result = mutableListOf<DictionaryPhrase>()
    val byHanzi = catalog.groupBy { phraseImportHanzi(it.hanzi) }
    val pendingWords = mutableMapOf<String, HanziCard>()
    val wordReadings = mutableMapOf<Long, String>()
    var nextTemporaryId = -1L
    var sourceCount = 0
    try {
        val trimmed = text.trim()
        val jsonText = if (trimmed.startsWith("```")) {
            require(trimmed.endsWith("```")) { "Не закрыт блок JSON." }
            trimmed.substringAfter('\n').substringBeforeLast("```").trim()
        } else trimmed
        val root = JSONObject(jsonText)
        require(root.getInt("version") == 1) { "Поддерживается version: 1." }
        val rows = root.getJSONArray("phrases")
        sourceCount = rows.length()
        for (index in 0 until rows.length()) {
            val label = "Фраза ${index + 1}"
            try {
                val row = rows.getJSONObject(index)
                val content = row.getString("content").trim()
                val translation = row.getString("translation").trim()
                require(content.any { it in '\u3400'..'\u9fff' } && translation.isNotBlank()) {
                    "нужны китайский текст и перевод."
                }
                require(result.none { phraseContentKey(it.content) == phraseContentKey(content) }) {
                    "повтор фразы в этом импорте (кавычки, пунктуация и пробелы не учитываются)."
                }
                val words = row.getJSONArray("words")
                val rowNewWords = mutableMapOf<String, HanziCard>()
                val rowReadings = mutableMapOf<Long, String>()
                require(words.length() >= 2) { "нужно не менее двух слов."
                }
                val cards = (0 until words.length()).mapNotNull { wordIndex ->
                    val word = words.getJSONObject(wordIndex)
                    val hanzi = word.getString("hanzi").trim()
                    if (hanzi.none { it in '\u3400'..'\u9fff' }) return@mapNotNull null
                    val pinyin = compactCardPinyin(word.optString("pinyin"))
                    val candidates = (byHanzi[hanzi].orEmpty() + pendingWords.values.filter { it.hanzi == hanzi } +
                        rowNewWords.values.filter { it.hanzi == hanzi }).filter {
                        pinyin.isBlank() || cardReadingKey(it.pinyin) == cardReadingKey(pinyin)
                    }
                    if (candidates.isEmpty()) {
                        val wordTranslation = word.optString("translation").trim()
                        require(pinyin.isNotBlank() && wordTranslation.isNotBlank()) {
                            "для нового слова «$hanzi» нужны pinyin и translation в words; дополните JSON с помощью обновлённого промпта."
                        }
                        val draft = HanziCard(nextTemporaryId--, hanzi, pinyin, wordTranslation)
                        rowNewWords[phraseImportIdentity(draft)] = draft
                        return@mapNotNull draft
                    }
                    require(candidates.map(::phraseImportIdentity).distinct().size == 1) {
                        "у слова «$hanzi» несколько чтений; укажите пиньинь."
                    }
                    val selected = candidates.firstOrNull { it.isSystem } ?: candidates.first()
                    if (!selected.isSystem && pinyin.isNotBlank()) {
                        val corrected = selected.copy(pinyin = pinyin)
                        if (selected.id < 0) rowNewWords[phraseImportIdentity(corrected)] = corrected
                        else rowReadings[selected.id] = pinyin
                        corrected
                    } else selected
                }
                val tokens = (0 until words.length()).map { words.getJSONObject(it).getString("hanzi").trim() }
                require(tokens.joinToString("").filter { it in '\u3400'..'\u9fff' } == content.filter { it in '\u3400'..'\u9fff' }) {
                    "список words не восстанавливает исходное предложение."
                }
                val shared = mutableMapOf<ExerciseType, PhraseExerciseData>()
                val perCard = mutableMapOf<String, MutableMap<ExerciseType, PhraseExerciseData>>()
                shared[ExerciseType.SENTENCE_ORDER] = PhraseExerciseData(
                    question = translation, correct = tokens.joinToString(""), orderingTokens = tokens,
                )
                val exercises = row.optJSONArray("exercises") ?: JSONArray()
                for (exerciseIndex in 0 until exercises.length()) {
                    try {
                        val exercise = exercises.getJSONObject(exerciseIndex)
                        val type = ExerciseType.valueOf(exercise.getString("type"))
                        require(type in setOf(ExerciseType.SENTENCE_ORDER, ExerciseType.SENTENCE_GAP,
                            ExerciseType.SENTENCE_MATCH, ExerciseType.MINI_TEXT, ExerciseType.COLLOCATION,
                            ExerciseType.CONFUSABLE_WORDS, ExerciseType.SENTENCE_ERROR)) { "неподдерживаемый тип."
                        }
                        if (type == ExerciseType.SENTENCE_ORDER) {
                            val fragments = exercise.getJSONArray("orderingTokens").strings()
                            require(fragments.size >= 2 && fragments.all { it.isNotBlank() && '|' !in it }) {
                                "нужны как минимум два непустых фрагмента без символа |."
                            }
                            require(fragments.joinToString("").filter { it in '\u3400'..'\u9fff' } == content.filter { it in '\u3400'..'\u9fff' }) {
                                "фрагменты сборки не восстанавливают предложение."
                            }
                            shared[type] = PhraseExerciseData(translation, fragments.joinToString(""), orderingTokens = fragments)
                        } else {
                            val target = exercise.getJSONObject("target")
                            val targetCards = cards.filter {
                                phraseImportHanzi(it.hanzi) == target.getString("hanzi").trim() &&
                                    cardReadingKey(it.pinyin) == cardReadingKey(target.getString("pinyin"))
                            }.distinctBy(::phraseImportIdentity)
                            require(targetCards.size == 1) { "target должен указывать слово из этой фразы и его точное чтение."
                            }
                            val question = exercise.getString("question").trim()
                            val correct = exercise.getString("correct").trim()
                            val options = exercise.getJSONArray("options").strings()
                            require(question.isNotBlank() && correct.isNotBlank()) { "пустой вопрос или ответ."
                            }
                            require(options.size in 2..5 && options.all(String::isNotBlank) &&
                                options.distinct().size == options.size && correct in options) {
                                "нужно 2–5 разных вариантов, включая правильный."
                            }
                            if (type in setOf(ExerciseType.SENTENCE_GAP, ExerciseType.COLLOCATION, ExerciseType.CONFUSABLE_WORDS)) {
                                require(question.windowed(4).count { it == "____" } == 1) { "в вопросе должен быть один пропуск ____."
                                }
                                require(correct == target.getString("hanzi").trim()) { "ответ должен совпадать с целевым словом."
                                }
                                val restored = sentenceLetters(question.replace("____", correct))
                                require(restored in sentenceLetters(content)) { "задание с пропуском не соответствует исходной фразе." }
                            }
                            if (type == ExerciseType.SENTENCE_ERROR) require(sentenceLetters(correct) == sentenceLetters(content)) {
                                "правильное предложение должно совпадать с исходной фразой."
                            }
                            if (type == ExerciseType.MINI_TEXT) require(sentenceLetters(content) in sentenceLetters(question)) {
                                "мини-текст должен содержать исходную фразу и полный контекст."
                            }
                            require(type !in perCard[phraseImportCardKey(targetCards.single())].orEmpty()) {
                                "этот тип для данного слова уже задан."
                            }
                            perCard.getOrPut(phraseImportCardKey(targetCards.single())) { mutableMapOf() }[type] =
                                PhraseExerciseData(question, correct, options)
                        }
                    } catch (error: Exception) {
                        issues += "$label, задание ${exerciseIndex + 1}: ${error.message ?: "некорректные данные"}"
                    }
                }
                result += DictionaryPhrase(
                    setId = setId, textKey = "phrase-import:$content", number = 1, content = content,
                    pinyin = row.optString("pinyin").trim().ifBlank { cards.joinToString(" ") { it.pinyin } },
                    translation = translation, construction = ru.kuzmin.hanzi.training.withGrammarTags(row.optString("construction"),
                        row.optJSONArray("grammarTags")?.let { tags -> List(tags.length()) { tags.optString(it) } }.orEmpty()),
                    exerciseTypes = shared.keys + perCard.values.flatMap { it.keys },
                    exerciseData = shared, cardExerciseData = perCard,
                    linkedCardIds = cards.map { it.id }.distinct(), linkedHanzi = cards.map { it.hanzi }.distinct(),
                )
                pendingWords.putAll(rowNewWords)
                wordReadings.putAll(rowReadings)
            } catch (error: Exception) {
                issues += "$label: ${error.message ?: "некорректные данные"}"
            }
        }
    } catch (error: Exception) {
        issues += "Некорректный JSON: ${error.message ?: "проверьте формат"}"
    }
    return PhraseImportPreview(result, issues, sourceCount, pendingWords.values.toList(), wordReadings)
}

private fun JSONArray.strings(): List<String> = (0 until length()).map { getString(it).trim() }

/** The schema is the same in both UI languages; only the requested translations differ. */
fun phraseImportAiPrompt(language: AppLanguage): String = """
Подготовь приложенный текст для импорта в офлайн-тренажёр китайского языка.
Разбей исходный китайский текст на законченные предложения, сохрани смысл, порядок и содержание; не сочиняй дополнительные предложения.
Не дублируй одинаковые фразы: различия только в кавычках, пунктуации и пробелах не создают новую фразу.
Переводы фраз, переводы КАЖДОГО слова и инструкции заданий должны быть на ${if (language == AppLanguage.ENGLISH) "английском" else "русском"} языке.
Верни только валидный JSON без Markdown, комментариев и пояснений. Схема:
{"version":1,"phrases":[{"content":"我喜欢喝茶。","pinyin":"wǒ xǐhuan hē chá","translation":"Я люблю пить чай.","words":[{"hanzi":"我","pinyin":"wǒ","translation":"я"},{"hanzi":"喜欢","pinyin":"xǐhuan","translation":"любить; нравиться"},{"hanzi":"喝","pinyin":"hē","translation":"пить"},{"hanzi":"茶","pinyin":"chá","translation":"чай"}],"exercises":[{"type":"SENTENCE_ORDER","orderingTokens":["我","喜欢","喝","茶"]},{"type":"SENTENCE_GAP","target":{"hanzi":"茶","pinyin":"chá"},"question":"我喜欢喝____。","correct":"茶","options":["茶","书","车","狗"]}]}]}
Для каждой фразы обязательно заполни content, translation, words; pinyin желательно указывать всегда, с диакритическими знаками тонов, нейтральный тон без знака. В words перечисли ВСЕ слова исходного предложения в исходном порядке, включая повторы; выбирай обычные словарные формы, не разбивай слова на отдельные иероглифы. Чтение каждого слова должно соответствовать контексту. Не включай пунктуацию и отдельные арабские числа в words: они остаются в content неподвижной частью фразы.
У КАЖДОГО элемента words обязательны hanzi, pinyin с тонами и translation — самостоятельный краткий словарный перевод слова в данном контексте, пригодный для карточки. Перевод всего предложения не заменяет переводы слов. Приложение импортирует одновременно фразы и все их слова: существующие карточки связывает со словарём, недостающие создаёт по этим данным. Не пропускай слово из-за предположения, что оно уже есть в приложении.
Необязательное поле grammarTags — массив подтверждённых меток конструкций: ba, bei, yinwei_suoyi, suiran_danshi, ruguo_jiu, yibian_yibian, yue_yue, budan_erqie, yi_jiu, bi, meiyou, shi_de. Добавляй метку только если конструкция действительно используется, а не просто встречаются похожие слова. В construction можно описать грамматику обычным текстом. Если не уверен, не добавляй метку.
Сборка SENTENCE_ORDER доступна по words автоматически. Необязательное задание SENTENCE_ORDER задаёт orderingTokens: минимум два упорядоченных фрагмента, вместе восстанавливающих предложение без пунктуации. Символ | запрещён.
Остальные задания необязательны. У каждого обязательно type, target {hanzi,pinyin} (слово из words), question, correct, options (2–5 разных строк, правильная ровно одна и присутствует в options).
SENTENCE_GAP — исходное предложение с одним пропуском ____ вместо target; correct равен target.hanzi.
COLLOCATION — подходящее словосочетание с одним пропуском ____; correct равен target.hanzi.
CONFUSABLE_WORDS — контекст с одним пропуском ____ и похожими словами; correct равен target.hanzi.
SENTENCE_MATCH — question содержит начало предложения, варианты содержат окончания.
MINI_TEXT — question содержит полный связный отрывок из 1–3 соседних исходных предложений И вопрос/инструкцию по смыслу; options содержат ответы. Контекст должен быть самодостаточным, без ссылок на другие записи JSON.
SENTENCE_ERROR — question содержит инструкцию выбрать грамматически правильное предложение; correct — правильная фраза, остальные варианты — фразы с конкретной грамматической ошибкой.
Готовь только действительно подходящие задания. Не старайся дать все типы каждой фразе. Не повторяй один тип для одного target. Проверь грамматику, пиньинь, перевод и ЕДИНСТВЕННОСТЬ ответа: если два варианта допустимы, исправь контекст или пропусти задание. Не выдавай сомнительное за проверенное.
Не добавляй числовые ID карточек/словарей. Приложение само сопоставит слова по иероглифам и чтению. Нельзя менять смысл исходника ради упражнений.
Текст для обработки будет следующим сообщением или после этого промпта.
""".trimIndent()
