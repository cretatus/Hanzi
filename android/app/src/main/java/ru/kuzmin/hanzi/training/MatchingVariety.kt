package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.HanziCard
import kotlin.math.ln
import kotlin.random.Random

/** Soft preferences: no introduced word is excluded merely for being familiar or recent. */
internal class MatchingVariety {
    private val lastSeen=mutableMapOf<Long,Long>()
    private val streaks=mutableMapOf<Long,Int>()
    private val sessionShows=mutableMapOf<Long,Int>()

    fun seed(seen: Map<Long,Long>,correctStreaks: Map<Long,Int>) {
        lastSeen.putAll(seen); streaks.putAll(correctStreaks)
    }
    fun updateStreaks(values: Map<Long,Int>) { streaks.putAll(values) }
    fun presented(ids: Collection<Long>,now: Long) {
        ids.distinct().forEach { id -> lastSeen[id]=now; sessionShows[id]=(sessionShows[id] ?: 0)+1 }
    }
    fun weight(id: Long,now: Long): Double {
        val age=(now-(lastSeen[id] ?: 0L)).coerceAtLeast(0L)
        val recency=when {
            (lastSeen[id] ?: 0L)<=0L -> 1.0
            age<10L*60_000 -> 0.08
            age<60L*60_000 -> 0.2
            age<24L*60*60_000 -> 0.5
            age<72L*60*60_000 -> 0.75
            else -> 1.0
        }
        val repetitions=1.0+(sessionShows[id] ?: 0)
        val mastery=1.0+(streaks.getOrDefault(id,0)-10).coerceAtLeast(0)/2.0
        return (recency/(repetitions*repetitions)* (1.0/(mastery*mastery)).coerceAtLeast(0.03)).coerceAtLeast(0.0001)
    }
}

/** Exponential races sample without replacement; all positive weights remain eligible. */
internal fun variedMatchingCards(cards: List<HanziCard>,weight: (HanziCard)->Double,
    random: Random=Random.Default,preferSimilarityRank: Boolean=false): List<HanziCard> =
    cards.mapIndexed { rank,card ->
        val similarity=if(preferSimilarityRank) 1.0+12.0/(1.0+rank/5.0) else 1.0
        card to -ln(random.nextDouble().coerceAtLeast(1e-12))/(weight(card).coerceAtLeast(0.0001)*similarity)
    }.sortedBy { it.second }.map { it.first }
