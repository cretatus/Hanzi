package ru.kuzmin.hanzi.data

data class CardSet(
    val id: Long,
    val name: String,
    val description: String,
    val createdAt: Long,
    val cardCount: Int = 0,
    val correctAnswers: Int = 0,
    val wrongAnswers: Int = 0,
    val learnedCards: Int = 0,
    val trainingCards: Int = 0,
    val waitingCards: Int = 0,
    val introducedCards: Int = 0,
    /** Cards that have not yet been brought into the learning stack. */
    val unintroducedCards: Int = 0,
    val isReadOnly: Boolean = false,
)

data class HanziCard(
    val id: Long,
    val hanzi: String,
    val pinyin: String,
    val translation: String,
    val note: String = "",
    val partOfSpeech: String = "",
    val correctAnswers: Int = 0,
    val wrongAnswers: Int = 0,
    val isSystem: Boolean = false,
)

/** A display translation of one card. Progress always belongs to the card itself. */
data class CardTranslation(
    val cardId: Long,
    val languageCode: String,
    val translation: String,
)

enum class AppLanguage(val code: String, val displayName: String) {
    RUSSIAN("ru", "Русский"),
    ENGLISH("en", "English");

    companion object {
        fun fromCode(code: String?) = entries.firstOrNull { it.code == code } ?: RUSSIAN
    }
}

/** A text fragment belonging to one dictionary, with direct links to its word cards. */
data class DictionaryPhrase(
    val id: Long = 0,
    val setId: Long,
    val textKey: String,
    val number: Int,
    val content: String,
    val pinyin: String,
    val translation: String,
    val construction: String,
    /** Context exercise types for which this phrase has been explicitly validated. */
    val exerciseTypes: Set<ExerciseType> = emptySet(),
    /** Prepared prompt data for exercise types that cannot be inferred safely from a sentence. */
    val exerciseData: Map<ExerciseType, PhraseExerciseData> = emptyMap(),
    /** Prepared prompt data keyed by the exact `{hanzi}\u0000{pinyin}` card key within this phrase. */
    val cardExerciseData: Map<String, Map<ExerciseType, PhraseExerciseData>> = emptyMap(),
    val linkedCardIds: List<Long> = emptyList(),
    val linkedHanzi: List<String> = emptyList(),
)

/** A fully recognised sentence prepared by the text importer. */
data class ImportedTextPhrase(
    val content: String,
    val pinyin: String,
    val cardIds: List<Long>,
)

/** Per-card progress in the transient phrase-training mode. */
data class PhraseTrainingProgress(
    val cardId: Long,
    val phraseId: Long,
    val correctStreak: Int,
    val exerciseCount: Int,
    val retryExerciseType: ExerciseType? = null,
    val lastFailedAt: Long = 0,
)

data class PhraseCardTrainingDetails(
    val hanzi: String,
    val correctStreak: Int,
    val exerciseCount: Int,
    val retryExerciseType: ExerciseType? = null,
)

data class PhraseLearningDetails(
    val presentationCount: Int = 0,
    val correct: Int = 0,
    val errors: Int = 0,
    val correctStreak: Int = 0,
    val sentenceOrderStreak: Int = 0,
    val cardProgress: List<PhraseCardTrainingDetails> = emptyList(),
)

data class PhraseExerciseData(
    val question: String,
    val correct: String,
    val options: List<String> = emptyList(),
    val orderingTokens: List<String> = emptyList(),
)

enum class ExerciseType(val title: String, val prompt: String) {
    HANZI_TO_TRANSLATION("Иероглиф → перевод", "Что означает это слово?"),
    HANZI_TO_PINYIN("Иероглиф → пиньинь", "Как это читается?"),
    HANZI_TO_TONES("Иероглиф → тоны пиньиня", "Выберите правильные тоны."),
    TRANSLATION_TO_HANZI("Перевод → иероглиф", "Как это пишется по-китайски?"),
    PINYIN_TO_HANZI("Пиньинь → иероглиф", "Как это пишется иероглифами?"),
    PINYIN_TO_TRANSLATION("Пиньинь → перевод", "Что означает это слово?"),
    TRANSLATION_TO_PINYIN("Перевод → пиньинь", "Как это читается?"),
    AUDIO_TO_HANZI("Аудио → иероглиф", "Прослушайте слово и выберите иероглифы."),
    AUDIO_TO_TRANSLATION("Аудио → перевод", "Прослушайте слово и выберите перевод."),
    WRITE_HANZI("Написать иероглиф", "Напишите иероглиф пальцем."),
    WORD_MATCH("Сопоставление слов", "Сопоставьте слова и переводы."),
    WORD_PINYIN_MATCH("Сопоставление с пиньинем", "Сопоставьте иероглифы и пиньинь."),
    WORD_ASSEMBLY("Сборка слова", "Соберите слово из иероглифов."),
    SENTENCE_GAP("Слово в пропуске", "Выберите слово, которое подходит в пропуск."),
    SENTENCE_ORDER("Сборка предложения", "Расположите фрагменты в правильном порядке."),
    SENTENCE_TRANSLATION("Перевод фразы", "Соберите перевод в исходном порядке."),
    SENTENCE_STEPS("Фраза по словам", "Выбирайте слова по порядку."),
    SENTENCE_WRITING("Фраза по словам — рисование", "Напишите слова по порядку."),
    SENTENCE_MATCH("Соотнесение частей", "Выберите подходящее окончание фразы."),
    MINI_TEXT("Мини-текст", "Прочитайте текст и выберите верное утверждение."),
    COLLOCATION("Словосочетание", "Выберите подходящее слово в выражении."),
    CONFUSABLE_WORDS("Похожие слова", "Выберите слово, которое подходит по смыслу."),
    SENTENCE_ERROR("Поиск ошибки", "Выберите грамматически правильное предложение."),
    KEYBOARD_HANZI("Перевод → ввод иероглифов", "Введите китайское слово."),
    KEYBOARD_PINYIN("Иероглиф → ввод пиньиня", "Введите пиньинь с тонами."),
    KEYBOARD_PHRASE("Фраза → ввод пропусков", "Введите пропущенные слова."),
    HANZI_COMPONENTS("Сборка иероглифа", "Соберите иероглиф из частей."),
    HANZI_TO_TONE_GRID("Иероглиф → все тоны", "Выберите тоны всех слогов."),
    SPEAK_HANZI("Чтение вслух", "Прочитайте иероглифы вслух.");

    val isSequential: Boolean get() = this == SENTENCE_STEPS || this == SENTENCE_WRITING
}

enum class WritingPromptSource { PINYIN, TRANSLATION, AUDIO }

data class TrainingQuestion(
    val card: HanziCard,
    val type: ExerciseType,
    val question: String,
    val correctAnswer: String,
    val options: List<String>,
    val writingPromptSource: WritingPromptSource? = null,
    val writingHanzi: String? = null,
    val writingCharacterIndex: Int = 0,
    val writingCharacterTotal: Int = 0,
    val writingRequiredTailStrokes: Int = 1,
    val phrase: DictionaryPhrase? = null,
    /** Individual, stable tokens used by the sentence-order exercise. */
    val orderingTokens: List<String> = emptyList(),
    /** Number of correct fragments in a sentence-order answer (excluding distractors). */
    val orderingAnswerSize: Int = 0,
    /** Template, missing positions and distractors for progressive sentence assembly. */
    val sentenceOrderTask: ru.kuzmin.hanzi.training.SentenceOrderTask? = null,
    /** Exact source of each ordinary choice, including fallback distractors. */
    val optionCards: Map<String, HanziCard> = emptyMap(),
    val sequentialSteps: List<SequentialPhraseStep> = emptyList(),
    /** Listening variant of the existing sequential phrase exercise. */
    val sequentialAudioPrompt: Boolean = false,
    val keyboardWordTask: ru.kuzmin.hanzi.training.KeyboardWordTask? = null,
    val toneSyllableIndex: Int? = null,
    val toneGridLevel: Int = 0,
    val guidedToneGrid: Boolean = false,
)

data class SequentialPhraseStep(val target: HanziCard, val options: List<HanziCard>)

data class TrainingSummary(
    val total: Int,
    val correct: Int,
    val wrongCards: List<HanziCard>,
) {
    val accuracy: Int get() = if (total == 0) 0 else correct * 100 / total
}

data class LearningMetrics(
    val exercises: Int = 0,
    val newWords: Int = 0,
    val learnedWords: Int = 0,
)

data class ExerciseAnswerStats(
    val exerciseType: String,
    val correct: Int,
    val errors: Int,
)

data class CardLearningDetails(
    val schedule: ru.kuzmin.hanzi.training.ScheduledCard,
    /** Zero means either no timer or that its due time has passed. */
    val reviewDueInMillis: Long,
    val exerciseStats: List<ExerciseAnswerStats>,
)

data class RelatedPhraseInfo(
    val phrase: DictionaryPhrase,
    val presentationCount: Int,
    val correct: Int,
    val errors: Int,
)

data class DashboardStats(
    val total: LearningMetrics,
    val month: LearningMetrics,
    val monthDayCount: Int,
    val today: LearningMetrics,
    val todayCorrect: Int = 0,
    val monthActiveDays: Int = 0,
    val currentlyLearned: Int = 0,
    val currentlyLearning: Int = 0,
    val dueForReview: Int = 0,
    val todayTimersStarted: Int = 0,
    val todayTimersExpired: Int = 0,
    val monthTimersStarted: Int = 0,
    val monthTimersExpired: Int = 0,
    val monthNewLearned: Int = 0,
    val monthPhrasesCompleted: Int = 0,
    val availablePhrases: Int = 0,
    val hskLevel: Int = 1,
    val hskLearned: Int = 0,
    val hskTotal: Int = 0,
    val todayTimersRemaining: Int = 0,
)

data class PeriodLearningStats(
    val dayCount: Int,
    val exercises: Int,
    val correct: Int,
    val errors: Int,
    val newCards: Int,
    val learnedCards: Int,
    val learnedFromNewCards: Int,
    val successfulReviews: Int,
)

data class DictionaryLearningStats(
    val name: String,
    val exercises: Int,
    val correct: Int,
    val errors: Int,
    val newCards: Int,
    val learnedCards: Int,
    val successfulReviews: Int,
    val newQueue: Int,
    val learning: Int,
    val waiting: Int,
    val due: Int,
    val mastered: Int,
)

data class DifficultyCard(val card: HanziCard, val errors: Int, val attempts: Int)

data class DailyReviewDetails(
    val learned: Int = 0, val total: Int = 0, val expired: Int = 0, val pending: Int = 0,
    val scheduledTotal: Int = 0, val earlyErrors: Int = 0, val earlyOther: Int = 0, val tomorrow: Int = 0,
)

data class DetailedLearningStats(
    val today: PeriodLearningStats,
    val week: PeriodLearningStats,
    val month: PeriodLearningStats,
    val allTime: PeriodLearningStats,
    val byDictionary: List<DictionaryLearningStats>,
    val exerciseStats: List<ExerciseAnswerStats>,
    val difficultCards: List<DifficultyCard>,
    val dailyReview: DailyReviewDetails = DailyReviewDetails(),
)

/** Saved user choices for the common learning programme. */
data class TrainingSettings(
    val knownHskLevel: Int,
    val workingStackSize: Int,
    val autoPronounce: Boolean = true,
    /** The first review delay and the lower bound after an error. */
    val minReviewIntervalMillis: Long = 24L * 60 * 60 * 1000,
    /** Fraction of the working stack reserved for new words. */
    val studyShare: Double = 0.5,
    /** Restricts dictionary phrase sessions to phrases created in user dictionaries. */
    val phraseTrainingUserTextsOnly: Boolean = false,
    /** Consecutive correct answers required to finish one card cycle. */
    val wordCorrectAnswersRequired: Int = 5,
    /** Consecutive correct phrase answers required for the phrase to be learned. */
    val phraseCorrectAnswersRequired: Int = 3,
    /** Starting credit when a previously learned word begins a new review cycle. */
    val reviewStartingCorrectAnswers: Int = minOf(3, wordCorrectAnswersRequired.coerceIn(1, 10) - 1),
    val matchWordsAfterPhrase: Boolean = true,
    val speechWarmupEnabled: Boolean = true,
    val wordExercisesAfterMatching: Boolean = true,
    val hanziFontMode: ru.kuzmin.hanzi.training.HanziFontMode = ru.kuzmin.hanzi.training.HanziFontMode.MIXED,
    val aiPromptTemplates: ru.kuzmin.hanzi.training.AiPromptTemplates = ru.kuzmin.hanzi.training.AiPromptTemplates(),
    val dailyCorrectGoal: Int = 200,
    val includeUserPhrasesInMainTraining: Boolean = false,
    val keyboardExercisesEnabled: Boolean = false,
    val difficultErrorLimit: Int = 5,
    val difficultDelayHours: Int = 1,
    val matchingDistractorPairs: Int = 2,
    val learnedWordWritingEnabled: Boolean = true,
    val guidedAfterErrorEnabled: Boolean = true,
    val debtDelayMinutes: Int = 10,
    val skipNewPhrasesWithLearnedWords: Boolean = false,
    val newWordsPerPhrase: Int = 0,
) {
    // Kept for old callers/backups; dictionary order now determines the programme.
    val firstLearningHskLevel: Int get() = 1
}

data class TrainingSession(
    val exerciseType: ExerciseType,
    val roundCardIds: List<Long>,
    val correctStreak: Int,
    val matchingBoard: ru.kuzmin.hanzi.training.WordMatchingBoard? = null,
    val phraseMatchingQueue: ru.kuzmin.hanzi.training.PhraseMatchingQueue? = null,
    val sentenceRetryPhraseId: Long? = null,
    val activeCardIds: List<Long>? = null,
)

/** Persistent difficulty for completing one character inside a word card. */
data class WritingProgress(val requiredTailStrokes: Int = 1, val lastPracticedAt: Long = 0,
    val fullDrawingCorrect: Boolean = false, val masteryStrokes: Int = -1)
