package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.ExerciseType

internal data class ExerciseReferenceGroup(val title: String, val exercises: List<ExerciseType>)

/** Display order follows the exercise reference; scheduling capabilities remain in ExerciseCatalog. */
internal val exerciseReference = listOf(
    ExerciseReferenceGroup("А. Индивидуальные вопросы с вариантами", listOf(
        ExerciseType.HANZI_TO_TRANSLATION, ExerciseType.HANZI_TO_PINYIN, ExerciseType.TRANSLATION_TO_HANZI,
        ExerciseType.TRANSLATION_TO_PINYIN, ExerciseType.PINYIN_TO_HANZI, ExerciseType.PINYIN_TO_TRANSLATION,
        ExerciseType.AUDIO_TO_HANZI, ExerciseType.AUDIO_TO_TRANSLATION)),
    ExerciseReferenceGroup("Б. Тоны", listOf(ExerciseType.HANZI_TO_TONES, ExerciseType.HANZI_TO_TONE_GRID)),
    ExerciseReferenceGroup("В. Воспроизведение слова и графика", listOf(
        ExerciseType.WORD_ASSEMBLY, ExerciseType.HANZI_COMPONENTS, ExerciseType.WRITE_HANZI,
        ExerciseType.KEYBOARD_HANZI, ExerciseType.KEYBOARD_PINYIN, ExerciseType.SPEAK_HANZI)),
    ExerciseReferenceGroup("Г. Сопоставления", listOf(ExerciseType.WORD_MATCH, ExerciseType.WORD_PINYIN_MATCH)),
    ExerciseReferenceGroup("Д. Фразы", listOf(ExerciseType.SENTENCE_ORDER, ExerciseType.SENTENCE_STEPS,
        ExerciseType.SENTENCE_WRITING, ExerciseType.SENTENCE_TRANSLATION, ExerciseType.KEYBOARD_PHRASE)),
    ExerciseReferenceGroup("Е. Подготовленные контекстные упражнения", listOf(ExerciseType.SENTENCE_GAP,
        ExerciseType.SENTENCE_MATCH, ExerciseType.MINI_TEXT, ExerciseType.COLLOCATION,
        ExerciseType.CONFUSABLE_WORDS, ExerciseType.SENTENCE_ERROR)),
)
