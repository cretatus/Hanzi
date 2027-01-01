package ru.kuzmin.hanzi

import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.kuzmin.hanzi.data.*
import ru.kuzmin.hanzi.training.*

internal data class HeaderAnswer(val question: TrainingQuestion,val selected: String,val credit: Int=1,
    val phraseOnly: Boolean=false,val voluntary: Boolean=false,
    val mode: CardAnswerMode = if(voluntary) CardAnswerMode.VOLUNTARY else CardAnswerMode.ORDINARY,
    val phraseCorrection: Boolean = false, val hintedWords: Set<String> = emptySet(),
    val committed: Boolean = false) {
    val correct get()=selected==question.correctAnswer

    fun masteryPreview() = MasteryPreview(question.type, correct, question.phrase?.id,
        question.sentenceOrderTask?.isFullAssembly == true, question.writingHanzi, credit)
}

internal data class TrainingCardInfo(
    val details: CardLearningDetails,
    val exercises: List<CardExerciseHistoryItem>,
)

/** Read-only projection. Header rendering never enrols words or records an answer. */
internal fun HanziDatabase.headerAnswerStates(answer: HeaderAnswer?,config: SchedulerConfig,now: Long,
    anchor: ScheduledCard?=null): Pair<Map<Long,ScheduledCard>,Map<Long,ScheduledCard>> {
    if(answer==null || answer.committed) return emptyMap<Long,ScheduledCard>() to emptyMap()
    val q=answer.question
    val ids=if(answer.correct && q.phrase!=null) {
        if(q.type==ExerciseType.SENTENCE_ORDER || q.type==ExerciseType.KEYBOARD_PHRASE) getSentenceOrderCreditedCardIds(q.phrase.id,checkNotNull(q.sentenceOrderTask).missingWords)
        else q.phrase.linkedCardIds
    } else listOf(q.card.id)
    val hintedIds=if(q.type==ExerciseType.KEYBOARD_PHRASE && q.phrase!=null && answer.hintedWords.isNotEmpty())
        getSentenceOrderCreditedCardIds(q.phrase.id,answer.hintedWords).toSet() else emptySet()
    val confused=if(!answer.correct && q.phrase==null && answer.mode!=CardAnswerMode.CORRECTION)
        q.optionCards[answer.selected]?.takeIf { it.id!=q.card.id } else null
    val before=getScheduledCardsByIds((ids+hintedIds+listOfNotNull(confused?.id)).distinct()).associateBy { it.cardId }
    val scheduler=CardScheduler(config)
    val after=before.mapValues { (id,original) ->
        val state=if(id==q.card.id) anchor ?: original else original
        when {
            id in hintedIds -> {
                val started=if(state.status==CardStatus.NEW) scheduler.beginCycle(state) else state
                val penalized=if(started.difficultUntil>now) started else scheduler.answerMatchingError(started,now)
                penalized.withExerciseFailure(q.type)
            }
            id==confused?.id -> confusedChoiceResult(state,config,now).let { result ->
                if(result != state) pauseDifficultAfterError(state,result.withExerciseFailure(q.type),now) else result
            }
            q.type==ExerciseType.WRITE_HANZI && answer.credit==-1 -> calculateCardAnswer(scheduler,state,answer.correct,now,q.type,answer.credit,answer.mode)
            answer.voluntary -> scheduler.answerVoluntaryReview(scheduler.prepareExerciseAnswer(state,q.type,answer.correct),answer.correct,now)
            !answer.correct && answer.phraseOnly -> state
            !answer.phraseOnly && (!answer.correct || q.phrase==null) ->
                calculateCardAnswer(scheduler,state,answer.correct,now,q.type,answer.credit,answer.mode)
            q.type == ExerciseType.SENTENCE_ORDER || q.type == ExerciseType.KEYBOARD_PHRASE -> {
                if (answer.phraseCorrection) completeReadyDebt(scheduler, state, q.type, now)
                else {
                    val prepared = prepareConsolidation(state)
                    fun credit(active: ScheduledCard): ScheduledCard {
                        if (!answer.phraseOnly && id == q.card.id) return answerIndividual(scheduler, active, true, now, q.type)
                        return scheduler.answer(scheduler.prepareExerciseAnswer(active, q.type, true,
                            closeDebt = q.type !in active.exerciseDebts || debtCanClose(id, q.type, now)), true, now)
                    }
                    if (!answer.phraseOnly) scheduler.answerSharedPhraseWord(prepared, now, ::credit)
                    else if (state.status == CardStatus.MASTERED ||
                        (state.status == CardStatus.REVIEW_WAITING && state.nextReviewAt > now)) state
                    else credit(scheduler.beginCycle(prepared))
                }
            }
            else -> scheduler.answerPhraseMatching(scheduler.prepareExerciseAnswer(state,q.type,answer.correct),answer.correct,now)
        }
    }
    return before to after
}

@Composable
internal fun rememberCardProgressPanel(db: HanziDatabase,question: TrainingQuestion,revision: Any?,
    config: SchedulerConfig,now: Long,answer: HeaderAnswer?=null): ProgressPanel {
    val policy=db.consolidationCache.masteryTypes[question.card.id]
    // produceState keeps its previous value when its producer keys change.
    // A different card must never inherit the preceding card's counter.
    val panel by key(db,question.card.id) { produceState(LoadingProgressPanel,db,question.card.id,revision,answer,policy) {
        value=withContext(Dispatchers.IO) {
            val card=question.card
            val base=db.getScheduledCardsByIds(listOf(card.id)).firstOrNull() ?: ScheduledCard(card.id)
            val preview=answer?.takeUnless { it.committed }?.masteryPreview()
            val mastery=if(preview==null) db.cachedCardMastery(card.id) else db.cardMastery(card.id,preview=preview)
            val prepared=base.copy(practicePending=!mastery.complete,masteryComplete=mastery.complete)
            val after=db.headerAnswerStates(answer,config,now,prepared).second[card.id] ?: base
            val count=if(after.status==CardStatus.REVIEW_WAITING && after.nextReviewAt>now) config.correctAnswersPerCycle else after.cycleCorrect
            val consolidating=after.cleanCycles>=3 && !mastery.complete
            ProgressPanel(if(consolidating) "${mastery.percent}%" else after.cycleCounterLabel(count),"Статус карточки",
                buildString {
                    appendLine("${card.hanzi} · ${card.pinyin}");appendLine(card.translation);appendLine()
                    appendLine(if(after.status==CardStatus.REVIEW_WAITING && after.nextReviewAt>now)
                        "Выучена. До повторения: ${cardReviewTimer(after.nextReviewAt-now)}" else "В обучении / на повторении")
                    appendLine("Правильных в текущем цикле: $count / ${config.correctAnswersPerCycle}")
                    if(after.exerciseDebts.isNotEmpty()) {
                        appendLine("Долгов: ${after.exerciseDebts.size}")
                        after.exerciseDebts.forEachIndexed { index, type -> appendLine("${index+1}. ${type.title}") }
                    }
                    appendLine("Фактическая серия без ошибок: ${after.globalCorrectStreak}")
                    appendLine("Всего верных ответов: ${after.totalCorrect}; ошибок: ${after.totalErrors}")
                    appendLine("Освоение: ${mastery.percent}% (${mastery.earned}/${mastery.total})")
                    appendLine("В счётчик входят доступные виды упражнений, черты и подтверждённая полная сборка каждой доступной фразы.")
                    appendLine("Новые и сложные упражнения постепенно включаются в обычную тренировку.")
                },tag=if(consolidating) "training.mastery" else "training.wordCycleCounter",
                mastery=MasteryDetailsRequest(db,card.id,mastery,preview),
                learned=answer != null && after.exerciseDebts.isEmpty() && (after.status==CardStatus.MASTERED ||
                    (after.status==CardStatus.REVIEW_WAITING && after.nextReviewAt>now)),
                error=answer != null && !answer.correct,
                debt=answer == null && question.type in base.exerciseDebts)
        }
    } }
    return panel
}

@Composable
internal fun rememberDailyProgressPanel(db: HanziDatabase,revision: Any?,now: Long,answer: HeaderAnswer?=null,
    config: SchedulerConfig = SchedulerConfig()): ProgressPanel {
    val day=StatisticsPeriods(now).start(1)
    val panel by produceState(LoadingProgressPanel,db,revision,day,answer,config) {
        value=withContext(Dispatchers.IO) {
            var progress=db.getDailyWordProgress(now)
            var pending=db.getTodayPendingReviewIds(now)
            progress=progress.copy(expired=progress.expired+db.getTodayEarlyReviewReturnIds(now))
            if(answer != null && !answer.committed) {
                val (before,baseAfter)=db.headerAnswerStates(answer,config,now)
                pending=pendingReviewsAfterAnswer(pending,baseAfter,now,StatisticsPeriods(now).tomorrowStart)
                if (!answer.correct) progress=progress.withReviewReturns(before,baseAfter,now)
                if (answer.correct && answer.credit>0) {
                val q=answer.question
                val original=before[q.card.id]
                val after=if(q.type==ExerciseType.WRITE_HANZI && original?.status==CardStatus.LEARNING) {
                    baseAfter + (q.card.id to db.calculateCardAnswer(CardScheduler(config),original,true,now,q.type,answer.credit,answer.mode))
                } else baseAfter
                val completed=after.filter { (id,state) ->
                    before[id]?.let { headerWordGroup(it,now)!=0 }==true && headerWordGroup(state,now)==0
                }.keys
                val previouslyLearned=db.getPreviouslyLearnedCardIds(completed) +
                    completed.filter { (before[it]?.successfulReviewCycles ?: 0)>0 }
                progress=progress.withCompletions(completed - previouslyLearned,completed.intersect(previouslyLearned))
                }
            }
            val planned=progress.reviewTotal(pending)
            ProgressPanel("${progress.completedCount}/$planned","Прогресс за сегодня",
                "Выучено сегодня: ${progress.completedCount}\n"+
                    "Перешло на повторение (таймер или ошибка): ${progress.expired.size}\n"+
                    "Ожидается до полуночи: ${pending.size}\n"+
                    "Всего на повторение сегодня: $planned\n"+
                    "Учитываются разные карточки с 00:00 по времени телефона; пересечения не удваиваются.")
        }
    }
    return panel
}

@Composable
internal fun rememberDictionaryProgressPanel(db: HanziDatabase,setId: Long,name: String?,revision: Any?,
    config: SchedulerConfig,now: Long,answer: HeaderAnswer?=null): ProgressPanel {
    val panel by produceState(LoadingProgressPanel,db,setId,revision,answer) {
        value=withContext(Dispatchers.IO) {
            var counts=db.getHeaderWordCounts(setId,now)
            val (before,after)=db.headerAnswerStates(answer,config,now)
            if(after.isNotEmpty()) {
                val ids=after.keys
                val members=db.readableDatabase.rawQuery("SELECT card_id FROM card_set_entries WHERE set_id=? AND card_id IN (${ids.joinToString(",") { "?" }})",
                    (listOf(setId.toString())+ids.map(Long::toString)).toTypedArray()).use { c -> buildSet { while(c.moveToNext()) add(c.getLong(0)) } }
                counts=counts.withChanges(before,after,members,now)
            }
            ProgressPanel("${counts.learned}+${counts.learning}","Прогресс словаря",
                "${name.orEmpty()}\nВыучены (зелёные): ${counts.learned}\nВ обучении и на повторении (жёлтые): ${counts.learning}\n"+
                    "Новые: ${counts.fresh}\nВсего карточек: ${counts.total}\nКарточки других словарей, добавленные в стек, в эти числа не входят.")
        }
    }
    return panel
}

@Composable
internal fun rememberPhraseSeriesPanel(db: HanziDatabase,wordIds: Map<Long,List<Long>>?,revision: Any?,
    config: SchedulerConfig,now: Long,answer: HeaderAnswer?=null): ProgressPanel {
    val panel by produceState(LoadingProgressPanel,db,wordIds,revision,answer) {
        value=withContext(Dispatchers.IO) {
            if(wordIds==null) LoadingProgressPanel else {
                val states=db.getScheduledCardsByIds(wordIds.values.flatten().distinct()).associateBy { it.cardId }+
                    db.headerAnswerStates(answer,config,now).second
                val full=db.getFullAssemblyPhraseIds().toMutableSet()
                answer?.takeIf { !it.committed && it.question.type==ExerciseType.SENTENCE_ORDER }?.let {
                    it.question.phrase?.id?.let { id ->
                        if(!it.correct) full.remove(id) else if(it.question.sentenceOrderTask?.isFullAssembly==true) full.add(id)
                    }
                }
                val learnedWords=learnedMatchingWordIds(states.values,now)
                val learned=wordIds.count { (id,words) -> id in full && words.isNotEmpty() && learnedWords.containsAll(words) }
                ProgressPanel("$learned/${wordIds.size}","Прогресс фраз словаря",
                    "Выучено фраз: $learned\nДоступно для обучения: ${wordIds.size}\n"+
                        "Выученная фраза успешно собрана целиком и все её слова имеют действующий таймер.\n"+
                        "Учитываются уникальные доступные фразы с текущим фильтром пользовательских текстов.")
            }
        }
    }
    return panel
}

@Composable
internal fun rememberPhraseStatusPanel(db: HanziDatabase,q: TrainingQuestion,revision: Any?,answer: HeaderAnswer?=null): ProgressPanel {
    val panel by produceState(LoadingProgressPanel,db,q.phrase?.id,revision,answer) {
        value=withContext(Dispatchers.IO) {
            val phrase=q.phrase
            if(phrase==null || q.sentenceOrderTask==null) EmptyStatusPanel else {
                val words=q.sentenceOrderTask.words.size
                if (q.type == ExerciseType.KEYBOARD_PHRASE) {
                    val used = q.sentenceOrderTask.answerSize
                    val next = when {
                        answer?.committed == true -> db.getKeyboardPhraseLevels()[phrase.id] ?: used
                        answer != null -> nextKeyboardGapCount(used,words,answer.correct)
                        else -> used
                    }
                    return@withContext ProgressPanel("$next/$words", "Ввод пропущенных слов",
                        "Пропусков в текущем упражнении: $used\nПропусков в следующем: $next\nВсего слов: $words")
                }
                val base=db.getSentenceOrderLevels()[phrase.id] ?: 0
                val level=if(answer==null || answer.committed) base else sentenceOrderLevelAfterAnswer(q.sentenceOrderTask.difficultyLevel,words,
                    answer.correct,if(answer.correct) (db.getSentenceOrderStreaks()[phrase.id] ?: 0)+1 else 0)
                var full=phrase.id in db.getFullAssemblyPhraseIds()
                answer?.takeUnless { it.committed }?.let { if(!it.correct) full=false else if(q.sentenceOrderTask.isFullAssembly) full=true }
                val u=phraseHeaderProgress(level,words,full)
                ProgressPanel("$u/$words","Прогресс фразы",
                    "${phrase.content}\n${phrase.translation}\n\nШкала освоения: $u / $words\n"+
                        "Полная сборка подтверждена: ${if(full) "да" else "нет"}\n"+
                        "Слов для подстановки в следующем задании: ${minOf(words,3+level)}\n"+
                        "Отвлекающих вариантов: ${(level-(words-3).coerceAtLeast(0)).coerceIn(0,5)}\n"+
                        "1 — начальный уровень; $words — этап полной сборки; ${words+1} — полная сборка выполнена. Для короткой фразы полный этап доступен сразу. Выученность дополнительно требует выученных слов.")
            }
        }
    }
    return panel
}

internal fun remainingSeriesPanel(remaining: Int,total: Int,title: String,details: String="",tag: String=""): ProgressPanel =
    ProgressPanel("${remaining.coerceAtLeast(0)}/${total.coerceAtLeast(remaining)}",title,
        "Осталось заданий: ${remaining.coerceAtLeast(0)}\nВсего в серии: ${total.coerceAtLeast(remaining)}\n$details",tag=tag)
