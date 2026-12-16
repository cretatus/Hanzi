package ru.kuzmin.hanzi.training

import ru.kuzmin.hanzi.data.*
import java.text.Normalizer
import kotlin.random.Random

fun similarWords(target: HanziCard, pool: List<HanziCard>, limit: Int, pinyin: Boolean = false,
    random: Random = Random.Default, matchingWeight: ((HanziCard)->Double)? = null): List<HanziCard> {
    val word = cardHanziKey(target.hanzi)
    val reading = cardReadingKey(target.pinyin)
    fun marked(value: String) = Normalizer.normalize(compactCardPinyin(value).lowercase(), Normalizer.Form.NFC)
    fun score(card: HanziCard): Int {
        val other = cardHanziKey(card.hanzi)
        val shared = word.toSet().intersect(other.toSet()).size
        val positions = word.zip(other).count { it.first == it.second }
        val sound = cardReadingKey(card.pinyin)
        val sameSound = if (sound == reading) 100 else 0
        val soundOverlap = reading.zip(sound).count { it.first == it.second }
        return (if (other.length == word.length) 10000 else -100 * kotlin.math.abs(other.length - word.length)) +
            if (pinyin) sameSound * 10 + soundOverlap * 10 + shared else shared * 100 + positions * 10 + sameSound
    }
    val result = mutableListOf<HanziCard>()
    val ranked = pool.filter { it.id != target.id && cardHanziKey(it.hanzi) != word &&
        (!pinyin || marked(it.pinyin) != marked(target.pinyin)) &&
        !matchingGlossesOverlap(target.translation, it.translation) }
        .distinctBy { it.id }.shuffled(random).sortedByDescending(::score)
    val ordered=if(matchingWeight==null) ranked else variedMatchingCards(ranked,matchingWeight,random,preferSimilarityRank=true)
    ordered.forEach { candidate ->
            if (result.size < limit && result.none { cardHanziKey(it.hanzi) == cardHanziKey(candidate.hanzi) ||
                matchingGlossesOverlap(it.translation, candidate.translation) ||
                pinyin && marked(it.pinyin) == marked(candidate.pinyin) }) result += candidate
        }
    return result
}
