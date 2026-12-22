package ru.kuzmin.hanzi

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.kuzmin.hanzi.data.*

@Composable
internal fun CardMasteryCounter(db: HanziDatabase, cardId: Long, revision: Any?,
    question: TrainingQuestion? = null, selected: String? = null, writingCredit: Int = 1,
    answerSaved: Boolean = false, pendingAnswer: Pair<ExerciseType,Boolean>? = null) {
    val preview = if (question != null && selected != null && !answerSaved) MasteryPreview(
        type = question.type, correct = selected == question.correctAnswer, phraseId = question.phrase?.id,
        fullAssembly = question.sentenceOrderTask?.isFullAssembly == true,
        writingHanzi = question.writingHanzi, writingCredit = writingCredit,
    ) else null
    val available = db.consolidationCache.masteryTypes[cardId]
    val progress by produceState<CardMastery?>(null, db, cardId, revision, preview, pendingAnswer, available) {
        value = withContext(Dispatchers.IO) {
            if(preview == null && pendingAnswer == null) db.cachedCardMastery(cardId)
            else db.cardMastery(cardId, pendingAnswer, preview)
        }
    }
    progress?.let { Text("${it.earned}/${it.total}", style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.testTag("training.mastery")) }
}
