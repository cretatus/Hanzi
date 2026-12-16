package ru.kuzmin.hanzi.training

/** Correct joins depend on visible words, not the identity of duplicate buttons. */
fun sentenceOrderCorrectJoins(
    chosenTokens: List<String>,
    availableTokens: List<String>,
    correctAnswer: String,
): List<Boolean> {
    if (chosenTokens.size < 2) return emptyList()
    val words = chosenTokens.map { it.substringAfter('|') }
    // Grading already compares the completed text. Feedback must agree with it,
    // including equivalent fragments originating from different token positions.
    if (words.joinToString("") == correctAnswer) return List(words.size - 1) { true }
    val expectedWords = availableTokens.mapNotNull { token ->
        token.substringBefore('|').toIntOrNull()?.let { it to token.substringAfter('|') }
    }.sortedBy { it.first }.map { it.second }
    val correctPairs = expectedWords.zipWithNext().toSet()
    return words.zipWithNext { left, right -> (left to right) in correctPairs }
}
