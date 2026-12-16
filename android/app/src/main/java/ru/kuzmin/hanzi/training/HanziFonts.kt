package ru.kuzmin.hanzi.training

enum class HanziFontMode { PRINTED, HANDWRITTEN, MIXED;
    companion object {
        fun fromStored(value: String?) = entries.firstOrNull { it.name == value } ?: MIXED
    }
}

/** The random choice is made once per task, never after each click or answer. */
fun handwrittenHanzi(mode: HanziFontMode, previouslyCorrect: Boolean, randomHandwritten: Boolean): Boolean = when (mode) {
    HanziFontMode.PRINTED -> false
    HanziFontMode.HANDWRITTEN -> true
    HanziFontMode.MIXED -> previouslyCorrect && randomHandwritten
}
