package ru.kuzmin.hanzi.training

/** Ordinary answers do not change which words are known; keep the trie and its phrase memo. */
internal class TrainingVocabularyCache {
    private data class Key(val level: Int,val language: String,val contentRevision: Int,val knownIds: Set<Long>,val newWordLimit: Int)
    private var key: Key?=null
    private var vocabulary: PhraseVocabulary?=null
    private var words=emptySet<String>()

    @Synchronized
    fun get(level: Int,language: String,contentRevision: Int,states: Collection<ScheduledCard>,activeIds: Collection<Long>,
        newWordLimit: Int = 0, load: ()->List<String>): PhraseVocabulary {
        val ids=states.filter { it.status!=CardStatus.NEW || it.totalPresentations>0 }.mapTo(hashSetOf()) { it.cardId }
        ids.addAll(activeIds)
        val nextKey=Key(level,language,contentRevision,ids,newWordLimit)
        if(nextKey==key) return checkNotNull(vocabulary)
        val loaded=load().map(String::trim).filter(String::isNotBlank).toSet()
        if(vocabulary?.newWordLimit != newWordLimit || loaded!=words) { vocabulary=PhraseVocabulary(loaded,newWordLimit); words=loaded }
        key=nextKey
        return checkNotNull(vocabulary)
    }
}
