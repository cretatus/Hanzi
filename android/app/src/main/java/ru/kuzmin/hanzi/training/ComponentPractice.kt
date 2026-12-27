package ru.kuzmin.hanzi.training

/** Help belongs to this task; retries must never redraw the character or its distractors. */
internal fun componentPracticeTask(original: SentenceOrderTask, errors: Int): SentenceOrderTask {
    val distractors = original.tokens.filter { it.substringAfter('|') !in original.words }
    val remaining = when {
        errors >= 3 -> distractors.size / 2 / 2
        errors >= 2 -> distractors.size / 2
        else -> distractors.size
    }
    val allowed = distractors.take(remaining).toSet()
    val fixed = original.missingIndices.minOrNull()?.takeIf { errors >= 3 && original.answerSize > 1 }
    return original.copy(
        missingIndices = original.missingIndices - setOfNotNull(fixed),
        tokens = original.tokens.filter { token ->
            token != fixed?.let { "$it|${original.words[it]}" } &&
                (token.substringAfter('|') in original.words || token in allowed)
        },
    )
}

/** Mask exactly the occurrence being assembled, preserving the rest of the word. */
internal fun componentWordPrompt(word: String, character: String, revealed: Boolean): String {
    val index = word.indexOf(character)
    return if (revealed || index < 0) word else word.replaceRange(index, index + character.length, "＿")
}
