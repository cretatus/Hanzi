package ru.kuzmin.hanzi

import android.content.Context
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*
import java.util.UUID

/** Separate sessions never replace the ordinary training_session or its round. */
internal class StudyController(val db: HanziDatabase, context: Context, val set: CardSet,
    val settings: TrainingSettings, val mode: String, val requested: List<ExerciseType>, val family: String = "") {
    private val config = SchedulerConfig(workingStackSize=settings.workingStackSize,
        correctAnswersPerCycle=settings.wordCorrectAnswersRequired, reviewStartingCorrectAnswers=settings.reviewStartingCorrectAnswers,
        initialIntervalMillis=settings.minReviewIntervalMillis, minIntervalMillis=settings.minReviewIntervalMillis)
    private val scheduler = CardScheduler(config)
    private val checkpoint = "session:${set.id}:$mode:${requested.joinToString { it.name }}:$family"
    private val writing = loadWritingCharacters(context).associateBy { it.hanzi }
    private var pool = emptyList<HanziCard>()
    private var known = PhraseVocabulary()
    private var knownCards = emptyList<HanziCard>()
    private var phrases = emptyList<DictionaryPhrase>()
    private val eligiblePhrases = mutableMapOf<Long,List<DictionaryPhrase>>()
    private val matchingVariety=MatchingVariety()
    var session: StudySession
        private set
    val currentCard: HanziCard? get() = session.program.currentId?.let { id -> db.getCardsByIds(listOf(id)).firstOrNull() }
    private var activeQuestion: TrainingQuestion? = null
    private var presentationKey = ""
    private val localWords = db.getSetCardIds(set.id)

    init {
        db.configureConsolidation(set.id, settings.firstLearningHskLevel, settings.phraseTrainingUserTextsOnly)
        refreshPool()
        val roots = if(mode.startsWith("grammar:")) phrases.filter { mode.substringAfter(':') in grammarTags(it.construction) }
            .mapNotNull { p -> p.linkedCardIds.firstOrNull { id -> id in localWords && pool.any { it.id==id && p in availablePhrases(it) } } }
            else db.studyRootIds(set.id, System.currentTimeMillis()).filter { id ->
                family.isEmpty() || pool.firstOrNull { it.id==id }?.hanzi?.contains(family)==true }
        session = StudySession(StudyProgram(roots), mode, requested)
        if(mode=="repair") save()
    }
    fun restart() { db.saveStudyValue(checkpoint, null) }
    fun save() { db.saveStudyValue(checkpoint, session.json()) }
    private fun atomic(block: () -> Unit) {
        val before = session
        try { db.withAnswerTransaction(block) } catch(error: Exception) { session=before; refreshPool(); throw error }
    }
    private fun refreshPool() {
        val candidates = db.getKnownPhraseCards(1, emptySet())
        val states=db.getScheduledCardsByIds(candidates.map { it.id })
        val allowed = states.filter { it.status!=CardStatus.NEW }.mapTo(hashSetOf()) { it.cardId }
        pool = candidates.filter { it.id in allowed }
        if(mode=="repair") matchingVariety.seed(db.getMatchingLastSeen(pool.map { it.id }),states.associate { it.cardId to it.globalCorrectStreak })
        knownCards = db.getKnownPhraseCards(settings.firstLearningHskLevel, emptySet())
        known = PhraseVocabulary(knownCards.map { it.hanzi })
        phrases = db.applyStudyGrammar(db.getContextTrainingPhrases(set.id))
        eligiblePhrases.clear()
    }
    fun available(card: HanziCard, sound: Boolean): List<ExerciseType> = ExerciseType.entries.filter { type ->
        structurallyAvailable(type,card,sound,writing.keys) && when(type) {
        ExerciseType.HANZI_TO_TONES -> true
        ExerciseType.HANZI_TO_TONE_GRID -> canBuildToneGrid(card,db.consolidationContext)
        ExerciseType.WORD_ASSEMBLY -> type in requested
        ExerciseType.WRITE_HANZI -> true
        ExerciseType.AUDIO_TO_HANZI, ExerciseType.AUDIO_TO_TRANSLATION -> true
        ExerciseType.WORD_MATCH, ExerciseType.WORD_PINYIN_MATCH -> (matchingTargetPairCount(settings.matchingDistractorPairs)==1 &&
            (type!=ExerciseType.WORD_PINYIN_MATCH || card.pinyin.isNotBlank())) || pool.any {
            it.id!=card.id && cardHanziKey(it.hanzi)!=cardHanziKey(card.hanzi) &&
                (mode!="family" || it.hanzi.contains(family)) &&
                !matchingGlossesOverlap(card.translation,it.translation) &&
                (type!=ExerciseType.WORD_PINYIN_MATCH || compactCardPinyin(it.pinyin).lowercase()!=compactCardPinyin(card.pinyin).lowercase())
        }
        ExerciseType.SENTENCE_ORDER -> type in requested && availablePhrases(card).isNotEmpty()
        ExerciseType.HANZI_TO_TRANSLATION, ExerciseType.HANZI_TO_PINYIN, ExerciseType.TRANSLATION_TO_HANZI,
        ExerciseType.TRANSLATION_TO_PINYIN, ExerciseType.PINYIN_TO_HANZI, ExerciseType.PINYIN_TO_TRANSLATION -> true
        else -> false
    } }
    private fun availablePhrases(card: HanziCard): List<DictionaryPhrase> = eligiblePhrases.getOrPut(card.id) { phrases.filter { p ->
        (!mode.startsWith("grammar:") || mode.substringAfter(':') in grammarTags(p.construction)) &&
        ExerciseType.SENTENCE_ORDER in p.exerciseTypes && (phraseAssemblyWordsForCard(p,known,card)?.size ?: 0)>=2 &&
            (card.id in p.linkedCardIds || p.linkedHanzi.any { cardHanziKey(it)==cardHanziKey(card.hanzi) }) } }
    private fun prepareRepairs(sound: Boolean) {
        val needed=session.program.repairs.filter { it.order.isEmpty() }
        if(needed.isEmpty()) return
        val cards=db.getCardsByIds(needed.map { it.cardId }).associateBy { it.id }
        session=session.copy(program=session.program.copy(repairs=session.program.repairs.map { item ->
            val card=cards[item.cardId]
            if(item.order.isNotEmpty() || card==null) item else {
                val chars=card.hanzi.map(Char::toString).distinct().filter { it in writing }
                val plan=repairPlan(available(card,sound),db.studyLastTypes(card.id),chars)
                item.copy(order=plan.order,writingCharacters=plan.writingCharacters)
            }
        }))
    }
    private fun typeFor(card: HanziCard, sound: Boolean): ExerciseType? {
        val allowed = available(card,sound)
        if(mode!="repair") return requested.filter { it in allowed }.getOrNull(session.typeStep)
        val repair = session.program.repairs.firstOrNull()
        if(repair!=null) return repair.order.getOrNull(repair.step) ?: repair.order.firstOrNull { !it.isWordMatching() }
        val individual = allowed.filter { !it.isWordMatching() && it!=ExerciseType.SENTENCE_ORDER }
        val recent = db.studyExerciseHistory(card.id,System.currentTimeMillis())
        val last = db.studyLastTypes(card.id)
        return worstReviewExercise(recent.ifEmpty { db.studyExerciseHistory(card.id,System.currentTimeMillis(),false) },individual)
            ?: individual.minByOrNull { last[it.name] ?: 0 }
    }
    /** Called once per stage; answer choices remain immutable until commit. */
    fun question(sound: Boolean): TrainingQuestion? {
        activeQuestion?.let { return it }
        repeat(100_000) {
            if(session.program.complete) { save(); return null }
            if(mode=="repair" && session.phase=="card") {
                prepareRepairs(sound)
                if(session.rotatePending) session=session.copy(program=session.program.selectNext(session.lastExercise,
                    session.lastAnswerKind,session.lastCardId),rotatePending=false)
            }
            val card = currentCard
            if(card==null) { session=session.copy(program=if(session.program.repairs.isEmpty()) session.program.rootCorrect()
                else session.program.finishRepair()); return@repeat }
            if(session.phase=="followup") { prepareFollowupBoard(); if(session.board!=null) return null else return@repeat }
            val repair = session.program.repairs.firstOrNull()
            if(mode=="repair" && repair!=null && session.phase=="card" && repair.step>=repair.order.size) {
                val retry = repair.retryPhrases.firstOrNull { id -> availablePhrases(card).any { it.id==id } }
                if(retry!=null) { session=session.copy(phase="phrase",phraseId=retry); return@repeat }
                val state = db.getScheduledCardsByIds(listOf(card.id)).single()
                if(state.isAvailableForVoluntaryReview(System.currentTimeMillis())) {
                    session=session.copy(program=session.program.finishRepair(),rotatePending=true); return@repeat
                }
                val extra=available(card,sound).filter { repairAnswerKind(it).isNotEmpty() }.minByOrNull {
                    (if(it==session.lastExercise) 100 else 0)+(if(repairAnswerKind(it)==session.lastAnswerKind) 10 else 0)
                }
                if(extra!=null) session=session.copy(program=session.program.copy(repairs=
                    listOf(repair.copy(order=repair.order+extra))+session.program.repairs.drop(1)))
            }
            val type = if(session.phase=="phrase") ExerciseType.SENTENCE_ORDER else typeFor(card,sound)
            if(type==null) { session=session.copy(program=session.program.rootCorrect(),typeStep=0); return@repeat }
            if(type.isWordMatching()) {
                if(session.board==null) {
                    val eligible = matchingEligible(if(mode=="family") pool.filter { it.hanzi.contains(family) } else pool, type)
                    if (eligible.none { it.id == card.id }) {
                        session=if(mode=="repair") session.copy(program=session.program.success(),rotatePending=true)
                            else session.copy(typeStep=session.typeStep+1)
                        save(); return@repeat
                    }
                    val now=System.currentTimeMillis()
                    val targetCount=matchingTargetPairCount(settings.matchingDistractorPairs)
                    val others = similarWords(card,eligible,targetCount-1,type==ExerciseType.WORD_PINYIN_MATCH,
                        matchingWeight=if(mode=="repair") { candidate -> matchingVariety.weight(candidate.id,now) } else null)
                    val candidates = if(type==ExerciseType.WORD_PINYIN_MATCH) {
                        val ids = wordMatchingCandidates(matchingSelectionCards(listOf(card)+others,true),card.id,targetCount).map { it.id }.toSet()
                        (listOf(card)+others).filter { it.id in ids }
                    } else listOf(card)+others
                    val built=db.addMatchingDistractors(makeWordMatchingBoard(candidates),candidates+pool,type==ExerciseType.WORD_PINYIN_MATCH,settings.matchingDistractorPairs)
                    if(built.leftOrder.size != WORD_MATCHING_PAIR_COUNT || built.distractorCount != settings.matchingDistractorPairs) {
                        session=if(mode=="repair") session.copy(program=session.program.success(),rotatePending=true)
                            else session.copy(typeStep=session.typeStep+1)
                        save(); return@repeat
                    }
                    session=session.copy(board=built,exerciseFailed=false,boardType=type,lastExercise=type,lastCardId=card.id)
                    recordMatchingBoard(db.getCardsByIds(session.board?.wordOrder.orEmpty())); save()
                }
                return null
            }
            if(type==ExerciseType.SENTENCE_ORDER) {
                val lastShown = db.studyLastPhrases()
                val p = availablePhrases(card).firstOrNull { it.id==session.phraseId }
                    ?: availablePhrases(card).minByOrNull { lastShown[it.id] ?: 0L }
                if(p==null) { session=session.copy(phase="card",phraseId=0,typeStep=session.typeStep+1); return@repeat }
                val words = phraseAssemblyWordsForCard(p,known,card) ?: return@repeat
                if(words.size<2) { session=session.copy(phase="card",typeStep=session.typeStep+1); return@repeat }
                val task = makeSentenceOrderTask(words,cardHanziKey(card.hanzi),db.sentenceOrderLevelFor(p, known, words),
                    pool.map { cardHanziKey(it.hanzi) },p.content)
                activeQuestion=TrainingQuestion(card,type,p.translation,words.joinToString(""),emptyList(),phrase=p,
                    orderingTokens=task.tokens,orderingAnswerSize=task.answerSize,sentenceOrderTask=task)
                session=session.copy(phase="phrase",phraseId=p.id,program=session.program.phraseShown(p.id))
                db.recordPhrasePresentation(p.id)
            } else {
                val hard = mode=="repair" && session.program.repairs.isNotEmpty()
                val isPinyin = type in listOf(ExerciseType.HANZI_TO_PINYIN,ExerciseType.TRANSLATION_TO_PINYIN,ExerciseType.PINYIN_TO_HANZI)
                val candidates = (if(hard) similarWords(card,pool,80,isPinyin) else pool).filter {
                    type !in listOf(ExerciseType.PINYIN_TO_HANZI,ExerciseType.PINYIN_TO_TRANSLATION) ||
                        it.id==card.id || compactCardPinyin(it.pinyin).lowercase()!=compactCardPinyin(card.pinyin).lowercase()
                }
                activeQuestion=makeQuestion(card,emptyList(),emptyList(),candidates,type,sound,writing.keys,
                    fallbackAnswerCards={ candidates }, writingCharacterFor={ chars ->
                        val item=session.program.repairs.firstOrNull()
                        val forced=if(mode=="repair" && item!=null) item.writingCharacters.getOrNull(item.order.take(item.step).count { it==ExerciseType.WRITE_HANZI }) else null
                        forced?.takeIf { it in chars } ?: selectWritingCharacter(chars,db::getWritingProgress) { writing.getValue(it).strokes.size }
                    },
                    writingRequiredTailFor={ db.getWritingProgress(it).requiredTailStrokes },preserveCandidateOrder=hard)
                if(hard && type==ExerciseType.HANZI_TO_TONES) activeQuestion=activeQuestion?.copy(options=repairToneOptions(card.pinyin))
            }
            session=session.copy(lastExercise=type,lastCardId=card.id,lastAnswerKind=repairAnswerKind(type).ifEmpty { session.lastAnswerKind })
            presentationKey="study:"+UUID.randomUUID()
            save(); return activeQuestion
        }
        error("Не удалось подготовить доступное задание")
    }
    fun boardCards(): List<HanziCard> = db.getCardsByIds(session.board?.displayIds.orEmpty())
    fun boardPinyin(): Boolean = session.boardType==ExerciseType.WORD_PINYIN_MATCH
    private fun matchingEligible(cards: List<HanziCard>, type: ExerciseType = ExerciseType.WORD_MATCH): List<HanziCard> {
        val counts = matchingCycleCorrectCounts(db.getScheduledCardsByIds(cards.map { it.id }),
            settings.wordCorrectAnswersRequired, System.currentTimeMillis(), settings.reviewStartingCorrectAnswers)
        val candidates = cards.filter { (counts[it.id] ?: 0) < 5 }
        val recent = db.recentMatchingTypesByCard(candidates.map { it.id })
        return candidates.filter { type !in recent[it.id].orEmpty() }
    }
    private fun matchingFillers(): List<HanziCard> {
        if(mode!="repair") return matchingEligible(pool)
        val now=System.currentTimeMillis()
        return variedMatchingCards(matchingEligible(pool),{ matchingVariety.weight(it.id,now) })
    }
    private fun recordMatchingBoard(cards: List<HanziCard>) {
        db.recordMatchingPresentation(cards.map { it.id })
        if(mode=="repair") matchingVariety.presented(cards.map { it.id },System.currentTimeMillis())
    }
    private fun prepareFollowupBoard() {
        if(session.board!=null) return
        val required = matchingEligible(db.getCardsByIds(session.remainingWords))
        if(required.isEmpty()) { session=session.copy(phase="card",shownWords=emptyList(),rotatePending=true); return }
        val seen = db.getCardsByIds(session.shownWords)
        val fillers = unusedPhraseMatchingFillers(matchingFillers(), seen+required)
        val chosen = phraseMatchingCandidates(required,fillers,matchingTargetPairCount(settings.matchingDistractorPairs))
        check(chosen.isNotEmpty())
        val built=db.addMatchingDistractors(makeWordMatchingBoard(chosen),chosen+pool,false,settings.matchingDistractorPairs)
        if(built.leftOrder.size != WORD_MATCHING_PAIR_COUNT || built.distractorCount != settings.matchingDistractorPairs) {
            session=session.copy(phase="card",remainingWords=emptyList(),shownWords=emptyList(),rotatePending=true)
            save(); return
        }
        val actual=db.getCardsByIds(built.wordOrder)
        val names = actual.map { cardHanziKey(it.hanzi) }.toSet()
        session=session.copy(board=built,boardType=ExerciseType.WORD_MATCH,
            remainingWords=required.filterNot { cardHanziKey(it.hanzi) in names }.map { it.id },
            shownWords=(session.shownWords+built.wordOrder).distinct(),exerciseFailed=false,lastExercise=ExerciseType.WORD_MATCH)
        recordMatchingBoard(actual); save()
    }
    private fun afterBase(card: HanziCard) {
        if(mode!="repair" || session.program.repairs.isEmpty()) { session=session.copy(phase="card"); return }
        val used = session.program.repairs.first().usedPhrases
        val last = db.studyLastPhrases()
        val phrase = availablePhrases(card).filter { it.id !in used }.minByOrNull { last[it.id] ?: 0L }
        session=session.copy(phase=if(phrase==null) "card" else "phrase",phraseId=phrase?.id ?: 0)
    }
    private fun advanceBase(correct: Boolean, errors: List<Long>) {
        session = if(mode=="repair") {
            val p = if(session.program.repairs.isEmpty()) {
                if(correct) session.program.rootCorrect() else session.program.rootFailed(errors)
            } else if(correct) session.program.success() else session.program.fail(errors)
            session.copy(program=p,rotatePending=true)
        } else if(correct) session.copy(typeStep=session.typeStep+1) else session
    }
    fun commit(correct: Boolean, chosen: List<String> = emptyList(), writingCredit: Int = 1) {
        val q = checkNotNull(activeQuestion)
        val phraseWords = q.sentenceOrderTask?.words?.toSet().orEmpty()
        val phraseCards = q.phrase?.let { p -> (db.getCardsByIds(p.linkedCardIds)+knownCards)
            .filter { cardHanziKey(it.hanzi) in phraseWords }.distinctBy { cardHanziKey(it.hanzi) } }.orEmpty()
        val before = db.getScheduledCardsByIds((phraseCards.map { it.id }+q.card.id+listOfNotNull(q.optionCards[selectedLabel]?.id)).distinct()).associateBy { it.cardId }
        val wasRepair = session.program.repairs.isNotEmpty()
        atomic {
            if(q.type==ExerciseType.WRITE_HANZI && writingCredit<0) {
                q.writingHanzi?.let { db.recordWritingResult(q.card.id,it,writing.getValue(it).strokes.size,false) }
                if(writingCredit == -1) {
                    db.saveScheduledCards(listOf(writingHintResult(before.getValue(q.card.id))))
                    session=session.copy(rotatePending=true)
                }
                else advanceBase(true,emptyList())
            } else if(q.phrase!=null) {
                val phrase = q.phrase
                val task = checkNotNull(q.sentenceOrderTask)
                val history = q.historyContext(chosen)
                db.recordPhraseExerciseResult(phrase.id,q.type,correct)
                db.recordPhraseAnswer(phrase.id,correct)
                db.recordSentenceOrderAnswer(phrase.id,correct,task.isFullAssembly,task.words.size,task.difficultyLevel)
                db.recordPhraseTrainingAttempt(set.id,correct,presentationKey)
                if(mode.startsWith("grammar:")) db.recordStudyUnit(mode,correct)
                val all = phraseCards
                val missing = task.missingWords
                if (correct) db.recordCleanPhraseRecognition(q,config,System.currentTimeMillis(),presentationKey,history=history)
                if(correct) all.filter { cardHanziKey(it.hanzi) in missing }.distinctBy { it.id }.forEach {
                    val credited=db.recordStudyAnswer(it.id,true,q.type,scheduler,System.currentTimeMillis(),presentationKey,
                        allowNewPhraseWord=true,individual=it.id==q.card.id,history=history)
                    if(mode=="repair") matchingVariety.updateStreaks(mapOf(it.id to credited.globalCorrectStreak))
                } else db.recordStudyAnswer(q.card.id,false,q.type,scheduler,System.currentTimeMillis(),presentationKey,history=history)
                val wrongWords = task.completedTokens(chosen).mapIndexedNotNull { i, token ->
                    token.substringAfter('|').takeIf { i in task.missingIndices && it!=task.words[i] }
                }.toSet()
                val errors = (all+pool).filter { cardHanziKey(it.hanzi) in wrongWords }.map { it.id }.distinct()
                if(mode=="repair" && session.program.repairs.isNotEmpty()) {
                    if(!correct && errors.isNotEmpty()) {
                        val newlyActive=db.getScheduledCardsByIds(errors).filter { it.status==CardStatus.NEW }.map { scheduler.beginCycle(it) }
                        if(newlyActive.isNotEmpty()) {
                            db.saveScheduledCards(newlyActive)
                            pool=(pool+db.getCardsByIds(newlyActive.map { it.cardId })).distinctBy { it.id }
                        }
                    }
                    session=session.copy(program=if(correct) session.program.phraseSucceeded(phrase.id) else session.program.phraseFailed(phrase.id,errors),rotatePending=true)
                    val extras = task.tokens.filter { it.startsWith("x") }.map { it.substringAfter('|') }.toSet()
                    val actual = (all+pool.filter { cardHanziKey(it.hanzi) in extras }).distinctBy { it.id }
                    val learned = db.getLearnedWordIdsForPhraseMatching(actual.map { it.id })
                    val required = phraseMatchingRequiredCards(actual,learned)
                    val balanced = balancedPhraseMatchingCards(required,matchingFillers())
                    session=session.copy(phase=if(balanced.isEmpty()) "card" else "followup",remainingWords=balanced.map { it.id },shownWords=emptyList(),board=null)
                } else { advanceBase(correct,errors); session=session.copy(phase="card") }
            } else {
                var history = q.historyContext()
                if (q.type == ExerciseType.WRITE_HANZI) q.writingHanzi?.let {
                    val total = writing.getValue(it).strokes.size
                    db.recordWritingResult(q.card.id, it, total, correct)
                    history = history.copy(progress = db.writingHistoryProgress(it, total))
                }
                db.recordStudyAnswer(q.card.id,correct,q.type,scheduler,System.currentTimeMillis(),presentationKey,
                    diagnostic=mode=="repair" && session.program.repairs.isEmpty(), history=history)
                val confused = if(correct) null else q.optionCards[selectedLabel]?.takeIf { it.id!=q.card.id }
                confused?.let { db.recordConfusedChoice(it.id,config,System.currentTimeMillis()) }
                advanceBase(correct,listOfNotNull(confused?.id))
            }
            refill(before)
            if(wasRepair && q.phrase==null) afterBase(q.card)
            session=session.copy(revision=session.revision+1)
            save()
        }
        activeQuestion=null
    }
    var selectedLabel: String? = null
    fun pair(left: Long,right: Long,after: WordMatchingBoard, pinyin: Boolean): Boolean {
        val before = db.getScheduledCardsByIds(listOf(left,right)).associateBy { it.cardId }
        atomic {
            db.recordWordMatchingPair(left,right,scheduler,System.currentTimeMillis(),allowLearned=true,
                exerciseType=if(pinyin) ExerciseType.WORD_PINYIN_MATCH else ExerciseType.WORD_MATCH)
            if (after.complete) db.recordDebtScenarioSuccess(after.matched)
            val anchorFailed=left!=right && (mode!="repair" || session.program.currentId in listOf(left,right))
            session=session.copy(board=after,exerciseFailed=session.exerciseFailed || anchorFailed)
            if(left!=right && mode=="repair") session=session.copy(program=session.program.failCards(listOf(left,right)),rotatePending=true)
            refill(before); save()
        }
        return true
    }
    fun nextBoard() {
        val card = currentCard ?: return
        atomic {
            if(session.phase=="followup") session=session.copy(board=null,
                phase=if(session.remainingWords.isEmpty()) "card" else "followup")
            else {
                if(!session.exerciseFailed) advanceBase(true,emptyList())
                if(mode=="family") session=session.copy(program=session.program.copy(
                    resolved=session.program.resolved+session.board?.matched.orEmpty()))
                session=session.copy(board=null)
                afterBase(card)
            }
            session=session.copy(revision=session.revision+1); save()
        }
        activeQuestion=null
    }
    private fun refill(before: Map<Long,ScheduledCard>) {
        val after = db.getScheduledCardsByIds(before.keys).associateBy { it.cardId }
        if(mode=="repair") matchingVariety.updateStreaks(after.values.associate { it.cardId to it.globalCorrectStreak })
        val introduced = db.replenishLearningStackAfterAnswer(before,after,config,settings.firstLearningHskLevel,db.getLearningUserSetId(),set.id,System.currentTimeMillis())
        if(introduced.isNotEmpty()) {
            pool=(pool+db.getCardsByIds(introduced.map { it.cardId })).distinctBy { it.id }
            if(mode=="repair") matchingVariety.seed(db.getMatchingLastSeen(introduced.map { it.cardId }),
                introduced.associate { it.cardId to it.globalCorrectStreak })
            knownCards=db.getKnownPhraseCards(settings.firstLearningHskLevel,emptySet())
            known=PhraseVocabulary(knownCards.map { it.hanzi })
            eligiblePhrases.clear()
        }
    }
    fun writingCharacter(question: TrainingQuestion): WritingCharacter? = writing[question.writingHanzi]
}
