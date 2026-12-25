package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.ExerciseType
import kotlin.random.Random

val REPAIR_EXERCISES = listOf(ExerciseType.HANZI_TO_TONES, ExerciseType.HANZI_TO_TRANSLATION, ExerciseType.TRANSLATION_TO_HANZI,
    ExerciseType.HANZI_TO_PINYIN, ExerciseType.PINYIN_TO_HANZI, ExerciseType.TRANSLATION_TO_PINYIN,
    ExerciseType.PINYIN_TO_TRANSLATION, ExerciseType.WORD_MATCH, ExerciseType.WORD_PINYIN_MATCH,ExerciseType.WRITE_HANZI)

fun repairAnswerKind(type: ExerciseType?): String = when(type) {
    ExerciseType.HANZI_TO_TONES,ExerciseType.HANZI_TO_TONE_GRID,ExerciseType.HANZI_TO_PINYIN,ExerciseType.TRANSLATION_TO_PINYIN -> "pinyin"
    ExerciseType.TRANSLATION_TO_HANZI,ExerciseType.PINYIN_TO_HANZI -> "hanzi"
    ExerciseType.HANZI_TO_TRANSLATION,ExerciseType.PINYIN_TO_TRANSLATION -> "translation"
    else -> ""
}

private fun canArrangeKinds(kinds: List<String>,previous: String): Boolean = kinds.isEmpty() ||
    kinds.distinct().filter { it!=previous }.any { next ->
        canArrangeKinds(kinds.toMutableList().apply { remove(next) },next)
    }

data class RepairPlan(val order: List<ExerciseType>,val writingCharacters: List<String>)
fun repairPlan(allowed: List<ExerciseType>,lastSeen: Map<String,Long>,characters: List<String>,random: Random=Random.Default): RepairPlan {
    fun direction(a: ExerciseType,b: ExerciseType) = listOf(a,b).filter { it in allowed }.shuffled(random)
        .minByOrNull { lastSeen[it.name] ?: 0L }
    val first = listOfNotNull(ExerciseType.HANZI_TO_TONES.takeIf { it in allowed },
        ExerciseType.HANZI_TO_TRANSLATION.takeIf { it in allowed },ExerciseType.TRANSLATION_TO_HANZI.takeIf { it in allowed },
        direction(ExerciseType.PINYIN_TO_HANZI,ExerciseType.HANZI_TO_PINYIN),
        direction(ExerciseType.TRANSLATION_TO_PINYIN,ExerciseType.PINYIN_TO_TRANSLATION))
    val writing = if(ExerciseType.WRITE_HANZI in allowed) characters.distinct() else emptyList()
    return RepairPlan(first + listOf(ExerciseType.WORD_MATCH,ExerciseType.WORD_PINYIN_MATCH).filter { it in allowed } +
        List(writing.size) { ExerciseType.WRITE_HANZI },writing)
}

data class RepairItem(val cardId: Long, val step: Int = 0, val hadErrors: Boolean = false,
    val usedPhrases: List<Long> = emptyList(), val retryPhrases: List<Long> = emptyList(),
    val order: List<ExerciseType> = emptyList(),val writingCharacters: List<String> = emptyList())

/** A finite root snapshot; each root owns an independent mixed repair queue. */
data class StudyProgram(val roots: List<Long>, val rootIndex: Int = 0,
    val repairs: List<RepairItem> = emptyList(), val resolved: Set<Long> = emptySet()) {
    val complete: Boolean get() = rootIndex >= roots.size && repairs.isEmpty()
    val currentId: Long? get() = repairs.firstOrNull()?.cardId ?: roots.getOrNull(rootIndex)
    fun rootCorrect(): StudyProgram = copy(rootIndex = rootIndex + 1).skipResolved()
    fun rootFailed(confused: List<Long>): StudyProgram {
        val current = currentId ?: return this
        return copy(repairs = (listOf(current) + confused).distinct().map(::RepairItem))
    }
    fun success(): StudyProgram = copy(repairs = repairs.mapIndexed { i, item -> if (i == 0) item.copy(step = item.step + 1) else item })
    fun fail(confused: List<Long>): StudyProgram {
        if (repairs.isEmpty()) return rootFailed(confused)
        return failCards(listOf(repairs.first().cardId)+confused)
    }
    /** A mistake in another pair must not restart the anchor's successful series. */
    fun failCards(ids: List<Long>): StudyProgram {
        val affected=ids.toSet()
        val restarted = repairs.map { item -> if(item.cardId in affected) item.copy(step=0,hadErrors=true,order=emptyList(),writingCharacters=emptyList()) else item }
        val existing = restarted.map { it.cardId }.toSet()
        return copy(repairs = restarted + ids.distinct().filterNot { it in existing }.map { RepairItem(it,hadErrors=true) })
    }
    fun selectNext(lastType: ExerciseType?,lastKind: String,lastCardId: Long?,random: Random=Random.Default): StudyProgram {
        if(repairs.isEmpty()) return this
        data class Candidate(val cardIndex: Int,val stage: Int,val score: Int)
        val choices=repairs.flatMapIndexed { i,item ->
            if(item.step>=item.order.size) listOf(Candidate(i,item.step,-1000)) else {
                val remaining=item.order.drop(item.step)
                val count=(if(remaining.first().isWordMatching()) remaining.takeWhile { it.isWordMatching() }.size
                    else remaining.takeWhile { repairAnswerKind(it).isNotEmpty() }.size).coerceAtLeast(1)
                (item.step until item.step+count).map { stage ->
                    val type=item.order[stage]; val kind=repairAnswerKind(type)
                    val rest=(item.step until item.step+count).filter { it!=stage }.map { repairAnswerKind(item.order[it]) }
                    Candidate(i,stage,(if(type==lastType) 100 else 0)+(if(kind.isNotEmpty() && kind==lastKind) 30 else 0)+
                        (if(kind.isNotEmpty() && !canArrangeKinds(rest,kind)) 10 else 0)+
                        if(item.cardId==lastCardId) 1 else 0)
                }
            }
        }
        val next=choices.shuffled(random).minBy { it.score }
        val chosen=repairs[next.cardIndex]
        val order=chosen.order.toMutableList()
        if(next.stage in order.indices && next.stage!=chosen.step) order.add(chosen.step,order.removeAt(next.stage))
        return copy(repairs=listOf(chosen.copy(order=order))+repairs.filterIndexed { i,_ -> i!=next.cardIndex })
    }
    fun finishRepair(): StudyProgram {
        val first = repairs.firstOrNull() ?: return this
        val next = copy(repairs = repairs.drop(1), resolved = resolved + first.cardId)
        return if (next.repairs.isEmpty()) next.copy(rootIndex = rootIndex + 1).skipResolved() else next
    }
    fun phraseShown(id: Long): StudyProgram = updateHead { it.copy(usedPhrases = (it.usedPhrases + id).distinct()) }
    fun phraseFailed(id: Long, confused: List<Long>): StudyProgram = fail(confused).updateHead {
        it.copy(retryPhrases = (it.retryPhrases + id).distinct()) }
    fun phraseSucceeded(id: Long): StudyProgram = updateHead { it.copy(retryPhrases = it.retryPhrases - id) }
    private fun updateHead(change: (RepairItem) -> RepairItem) = copy(repairs = repairs.mapIndexed { i, item -> if (i == 0) change(item) else item })
    private fun skipResolved(): StudyProgram {
        var index = rootIndex
        while (roots.getOrNull(index) in resolved) index++
        return copy(rootIndex = index)
    }
}
