package ru.kuzmin.hanzi.training

import java.io.File
import kotlin.math.max
import kotlin.random.Random

private const val DAY_MS = 86_400_000L
private const val WINDOW_MS = 14 * DAY_MS
private data class Meta(val id: Long, val level: Int, val priority: Int, val sets: Set<Long>)
private data class StudySet(val id: Long, val position: Int, val enabled: Boolean, val name: String)
private data class Action(val offset: Long, val type: String, val phraseSet: Long)
private data class Phrase(val id: Long, val setId: Long, val words: List<Long>, var full: Boolean,
    var level: Int, var streak: Int, var presentations: Int)
private fun File.rows() = readLines(Charsets.UTF_8).filter { it.isNotEmpty() }.map { it.split('\t') }
private fun ids(s: String) = if (s.isBlank()) emptyList() else s.split(',').map(String::toLong)

/** Batch projection, driven by CardScheduler rather than a second interval implementation. */
fun main(args: Array<String>) {
    val dir = File(args[0]); val mode = args[1]; val seed = args[2].toInt()
    val cfg = File(dir, "config.tsv").rows().single()
    val start = cfg[0].toLong(); val stackSize = cfg[1].toInt(); val originalShare = cfg[2].toDouble()
    val share = when (mode) { "new30" -> .3; "new50" -> .5; else -> originalShare }
    val baseInterval = cfg[5].toLong(); val boundaries = cfg.drop(7).map(String::toLong)
    val scheduler = CardScheduler(SchedulerConfig(workingStackSize = stackSize, studyShare = share,
        correctAnswersPerCycle = cfg[3].toInt(), reviewStartingCorrectAnswers = cfg[4].toInt(),
        initialIntervalMillis = baseInterval, minIntervalMillis = baseInterval))
    val random = Random(seed)
    val sets = File(dir, "sets.tsv").rows().map { StudySet(it[0].toLong(),it[1].toInt(),it[2] == "1",it[3]) }.sortedBy { it.position }
    val enabled = sets.filter { it.enabled }.map { it.id }.toSet()
    val ranks = sets.filter { it.enabled }.associate { it.id to it.position }
    val meta = mutableMapOf<Long, Meta>(); val states = mutableMapOf<Long, ScheduledCard>(); val ever = mutableSetOf<Long>()
    for (r in File(dir, "cards.tsv").rows()) {
        val id = r[0].toLong()
        meta[id] = Meta(id,r[18].toInt(),r[19].toInt(),ids(r.getOrElse(20) { "" }).toSet())
        val status = CardStatus.valueOf(r[1])
        states[id] = ScheduledCard(id,status,r[2].toInt(),r[3].toInt(),r[4].toInt(),r[5].toInt(),
            r[6].toLong(),r[7].toLong(),r[8].toInt(),r[9].toInt(),r[10].toInt(),r[11].toInt(),
            r[12].toLong(),LearningOrigin.valueOf(r[13]),r[14] == "1",r[15].toInt(),r[16].toInt()).withAnnualReview(start)
        if (r[17] == "1") ever.add(id)
    }
    val phrases = File(dir, "phrases.tsv").rows().map { r -> Phrase(r[0].toLong(),r[1].toLong(),
        ids(r.getOrElse(6) { "" }),r[2] == "1",r[3].toInt(),r[4].toInt(),r[5].toInt()) }
    val phrasesBySet = phrases.groupBy { it.setId }
    val phrasesByCard = mutableMapOf<Long,MutableList<Phrase>>()
    phrases.forEach { phrase -> phrase.words.forEach { id -> phrasesByCard.getOrPut(id) { mutableListOf() }.add(phrase) } }
    val actions = File(dir, "actions.tsv").rows().map { Action(it[0].toLong(),it[1],it[2].toLong()) }
    val rates = File(dir, "rates.tsv").rows().associate { (it[0] to it[1]) to it[2].toDouble() }
    val factors = File(dir, "factors.tsv").rows().associate { (it[0] to it[1].toInt()) to it[2].toDouble() }
    val priority = meta.mapValues { it.value.priority }
    val reviewRanks = meta.mapNotNull { (id,m) -> m.sets.mapNotNull(ranks::get).minOrNull()?.let { id to it } }.toMap()
    val membersBySet = mutableMapOf<Long, MutableList<Long>>()
    meta.values.forEach { m -> m.sets.forEach { membersBySet.getOrPut(it) { mutableListOf() }.add(m.id) } }
    val unlearnedBySet = membersBySet.mapValues { (_, members) -> members.count { it !in ever } }.toMutableMap()
    val introduced = states.values.filter { it.status != CardStatus.NEW || it.totalPresentations > 0 }
        .mapTo(mutableSetOf()) { it.cardId }
    var active = ids(cfg[6]).filter { states[it]?.status == CardStatus.LEARNING }.take(stackSize)
    var round = mutableListOf<Long>(); var previous: Long? = null
    val newEvents = mutableListOf<Pair<Long,Long>>(); val reviewEvents = mutableListOf<Pair<Long,Long>>()
    var answered = 0; var skipped = 0; var errors = 0; var phraseActs = 0; var sharedCredits = 0
    var newActions = 0; var reviewActions = 0; var peakDue = 0; var checkedDay = Long.MIN_VALUE
    var monthIndex = 0; var previousBoundary = start

    fun day(now: Long) = (now + 3 * 3_600_000L) / DAY_MS
    fun activeIds() = active.filter { states[it]?.status == CardStatus.LEARNING }
    fun refresh(now: Long) {
        val firstNewSet = sets.firstOrNull { it.enabled && (unlearnedBySet[it.id] ?: 0) > 0 }?.id
        val candidates = introduced + (firstNewSet?.let { membersBySet[it] }.orEmpty().filter { it !in ever })
        val allowed = candidates.mapNotNull(states::get).filter { card -> meta.getValue(card.cardId).sets.any { it in enabled } }
        val selected = scheduler.buildWorkingStack(allowed,now,priority,reviewRanks,currentActiveIds=active.toSet())
        selected.forEach { states[it.cardId] = it; introduced.add(it.cardId) }
        active = selected.map { it.cardId }
        round = round.filter { it in active }.toMutableList()
    }
    fun nextCard(now: Long): Long? {
        if (activeIds().size < stackSize) refresh(now)
        if (round.isEmpty()) round = scheduler.nextRound(activeIds(),previous,random).toMutableList()
        if (round.isEmpty()) return null
        return round.removeAt(0).also { previous = it }
    }
    fun isNew(id: Long) = id !in ever
    fun failChance(id: Long, type: String): Double {
        val phase = if (isNew(id)) "new" else "review"
        val base = rates[phase to type] ?: rates[phase to "HANZI_TO_TRANSLATION"] ?: .10
        val level = meta[id]?.level ?: 0
        val factor = factors[phase to level] ?: 1.0
        // Stress is a sensitivity assumption, not an effect size from a paper.
        val stress = if (mode == "hard" && level >= 3) 1.5 else if (mode == "hard" && level == 0) 1.2 else 1.0
        return (base * factor * stress).coerceIn(.005,.80)
    }
    fun answerCard(id: Long, correct: Boolean, now: Long, countAsAction: Boolean = false) {
        var old = states[id] ?: return
        if (old.status == CardStatus.MASTERED || old.status == CardStatus.REVIEW_WAITING && old.nextReviewAt > now) return
        if (old.status != CardStatus.LEARNING) old = scheduler.beginCycle(old)
        introduced.add(id)
        val wasNew = isNew(id)
        val after = scheduler.answer(old, correct, now)
        states[id] = after
        if (after.status == CardStatus.REVIEW_WAITING) {
            if (wasNew) {
                ever.add(id)
                meta.getValue(id).sets.forEach { set -> unlearnedBySet[set] = (unlearnedBySet[set] ?: 1) - 1 }
                newEvents.add(now to id)
            }
            else reviewEvents.add(now to id)
            active = active.filterNot { it == id }
            round.removeAll { it == id }
        }
        if (countAsAction && !correct) errors++
    }
    fun readable(p: Phrase): Boolean = p.words.size >= 2 && p.words.all { id ->
        val state = states[id]; state != null && (state.status != CardStatus.NEW || state.totalPresentations > 0 || id in ever)
    }
    fun phraseAction(action: Action, now: Long) {
        val anchor = if (action.phraseSet < 0) nextCard(now) else null
        val pool = if (action.phraseSet >= 0) phrasesBySet[action.phraseSet].orEmpty()
            else phrasesByCard[anchor].orEmpty().filter { it.setId in 1L..6L || (anchor != null && meta[anchor]?.level == 0) }
        val candidates = pool.filter(::readable)
        if (candidates.isEmpty()) { skipped++; return }
        val least = candidates.minOf { it.presentations }
        val p = candidates.filter { it.presentations == least }.random(random)
        val target = anchor ?: p.words.firstOrNull { states[it]?.status == CardStatus.LEARNING }
            ?: p.words.first()
        val correct = random.nextDouble() >= failChance(target,"SENTENCE_ORDER")
        phraseActs++; answered++; p.presentations++
        val fullLevel = max(0,p.words.size - 3)
        if (!correct) {
            errors++; p.streak = 0; p.level = max(0,p.level - 1); p.full = false
            if (anchor != null) answerCard(anchor,false,now)
            return
        }
        val previousLevel = p.level
        val fullyAssembled = previousLevel >= fullLevel
        p.streak++
        p.level = if (p.level >= fullLevel) minOf(fullLevel + 5,p.level + 1)
            else minOf(fullLevel,p.level + p.streak)
        if (fullyAssembled) p.full = true
        val missing = minOf(p.words.size, 3 + previousLevel)
        p.words.shuffled(random).take(missing).forEach { id ->
            val old = states[id]
            if (old != null && old.status != CardStatus.MASTERED && !(old.status == CardStatus.REVIEW_WAITING && old.nextReviewAt > now)) {
                answerCard(id,true,now); sharedCredits++
            }
        }
    }
    fun runAction(action: Action, now: Long) {
        if (action.type == "SENTENCE_ORDER") { phraseAction(action,now); return }
        val id = nextCard(now)
        if (id == null) { skipped++; return }
        val correct = random.nextDouble() >= failChance(id, action.type)
        answered++
        if (isNew(id)) newActions++ else reviewActions++
        if (action.type == "SENTENCE_TRANSLATION") {
            // Translation errors do not penalise the word card in the app.
            if (!correct) errors++ else answerCard(id,true,now)
        } else {
            answerCard(id,correct,now,true)
            if (!correct && (action.type == "WORD_MATCH" || action.type == "WORD_PINYIN_MATCH")) {
                activeIds().filter { it != id }.randomOrNull(random)?.let { answerCard(it,false,now) }
            }
        }
    }
    fun output(now: Long, reportedMonth: Int = monthIndex + 1) {
        val days = (now - previousBoundary).toDouble() / DAY_MS
        val news = newEvents.filter { it.first >= previousBoundary && it.first < now }.map { day(it.first) to it.second }.toSet().size
        val reviews = reviewEvents.filter { it.first >= previousBoundary && it.first < now }.map { day(it.first) to it.second }.toSet().size
        val dueGlobal = states.values.count { it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt <= now }
        peakDue = maxOf(peakDue, dueGlobal)
        val firstSet = sets.firstOrNull { it.enabled && (unlearnedBySet[it.id] ?: 0) > 0 }?.id ?: -1L
        val firstRemaining = unlearnedBySet[firstSet] ?: 0
        for (set in sets) {
            val cards = meta.values.filter { set.id in it.sets }
            val green = cards.count { val s=states.getValue(it.id); s.status == CardStatus.MASTERED || s.status == CardStatus.REVIEW_WAITING && s.nextReviewAt > now }
            val yellow = cards.count { val s=states.getValue(it.id); s.status == CardStatus.LEARNING || s.status == CardStatus.REVIEW_WAITING && s.nextReviewAt <= now }
            val currentPhrases = phrasesBySet[set.id].orEmpty()
            println(listOf(mode,seed,reportedMonth,set.id,green,yellow,currentPhrases.count { it.full },cards.size,currentPhrases.size,
                if (days > 0) news / days else 0,if (days > 0) reviews / days else 0,dueGlobal,answered,skipped,errors,phraseActs,sharedCredits,
                newActions,reviewActions,firstSet,firstRemaining,peakDue).joinToString("\t"))
        }
        val green = states.values.count { it.status == CardStatus.MASTERED || it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt > now }
        val yellow = states.values.count { it.status == CardStatus.LEARNING || it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt <= now }
        println(listOf(mode,seed,reportedMonth,-1,green,yellow,phrases.count { it.full },states.size,phrases.size,
            if (days > 0) news/days else 0,if (days > 0) reviews/days else 0,dueGlobal,answered,skipped,errors,phraseActs,sharedCredits,
            newActions,reviewActions,firstSet,firstRemaining,peakDue).joinToString("\t"))
        previousBoundary = now
        peakDue = 0
    }
    if (actions.isEmpty()) error("No recent actions to simulate")
    output(start,0)
    var cycle = 0L
    while (monthIndex < boundaries.size) {
        for (a in actions) {
            val now = start + cycle * WINDOW_MS + a.offset
            while (monthIndex < boundaries.size && now >= boundaries[monthIndex]) {
                output(boundaries[monthIndex]); monthIndex++
            }
            if (monthIndex >= boundaries.size) break
            if (day(now) != checkedDay) {
                checkedDay = day(now)
                peakDue = maxOf(peakDue, states.values.count { it.status == CardStatus.REVIEW_WAITING && it.nextReviewAt <= now })
            }
            runAction(a,now)
        }
        cycle++
    }
}
