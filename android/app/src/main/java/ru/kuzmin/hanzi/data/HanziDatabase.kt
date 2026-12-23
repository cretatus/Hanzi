package ru.kuzmin.hanzi.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import ru.kuzmin.hanzi.training.CardStatus
import ru.kuzmin.hanzi.training.LearningOrigin
import ru.kuzmin.hanzi.training.ScheduledCard
import ru.kuzmin.hanzi.training.SystemTrainingClock
import ru.kuzmin.hanzi.training.TrainingClock
import ru.kuzmin.hanzi.training.PhraseUnlockPlanner
import ru.kuzmin.hanzi.training.PhraseNewCard
import ru.kuzmin.hanzi.training.answerPhraseMatching
import ru.kuzmin.hanzi.training.PhraseVocabulary
import ru.kuzmin.hanzi.training.PhraseWordResolver
import ru.kuzmin.hanzi.training.learnedMatchingWordIds
import ru.kuzmin.hanzi.training.phraseWordsLearned
import ru.kuzmin.hanzi.training.phraseAssemblyWords
import ru.kuzmin.hanzi.training.phraseMatchingWordKey
import ru.kuzmin.hanzi.training.answerVoluntaryReview
import ru.kuzmin.hanzi.training.withAnnualReview

class HanziDatabase(
    private val appContext: Context,
    private val clock: TrainingClock = SystemTrainingClock,
) : SQLiteOpenHelper(appContext, "hanzi.db", null, 58) {
    internal val consolidationCache = ConsolidationCache()
    internal val consolidationContext get() = appContext
    internal fun consolidationNow() = clock.nowMillis()
    companion object {
        /** Increase when the bundled HSK or General Chinese catalogue changes. */
        private const val SYSTEM_CATALOG_VERSION = 37
        private const val SYSTEM_CATALOG_VERSION_KEY = "system_catalog_version"
        private const val PROGRESS_EXPORT_FORMAT = "hanzi-progress"
        /**
         * Version 8 adds successful-review history; key-only metadata keeps
         * sets.  The catalogue itself is still deliberately absent from a
         * backup: it always comes from the APK being restored into.
         */
        private const val PROGRESS_EXPORT_VERSION = 28
        private val PHRASE_EXERCISE_TYPES = setOf(
            ExerciseType.SENTENCE_GAP,
            ExerciseType.SENTENCE_ORDER,
            ExerciseType.SENTENCE_MATCH,
            ExerciseType.MINI_TEXT,
            ExerciseType.COLLOCATION,
            ExerciseType.CONFUSABLE_WORDS,
            ExerciseType.SENTENCE_ERROR,
        )
        private val PROGRESS_TABLES = listOf(
            "card_sets", "cards", "card_set_entries", "card_progress", "card_scheduler", "study_order",
            "training_answers", "training_settings", "training_session", "dictionary_phrases",
            "phrase_training_attempts", "card_timer_history",
            "dictionary_phrase_cards", "card_translations", "phrase_translations", "application_settings", "writing_progress", "learning_events", "phrase_presentations", "phrase_answer_stats", "phrase_learning_progress", "phrase_order_progress", "phrase_card_training_progress", "successful_review_events", "system_card_corrections",
        )
    }

    /** Smaller rank means a word occurs more often in the offline SUBTLEX-CH corpus. */
    private val hskFrequencyRanks: Map<String, Int> by lazy {
        val root = JSONObject(appContext.assets.open("hsk_frequency_ranks.json").bufferedReader().use { it.readText() })
        root.getJSONObject("ranks").let { ranks ->
            buildMap {
                ranks.keys().forEach { word -> put(word, ranks.getInt(word)) }
            }
        }
    }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE card_sets (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                description TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                is_read_only INTEGER NOT NULL DEFAULT 0
            )
        """.trimIndent())
        db.execSQL("""
            CREATE TABLE cards (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                hanzi TEXT NOT NULL,
                pinyin TEXT NOT NULL,
                translation TEXT NOT NULL,
                note TEXT NOT NULL DEFAULT '',
                part_of_speech TEXT NOT NULL DEFAULT '',
                is_system INTEGER NOT NULL DEFAULT 0
            )
        """.trimIndent())
        db.execSQL("""
            CREATE TABLE card_set_entries (
                set_id INTEGER NOT NULL,
                card_id INTEGER NOT NULL,
                PRIMARY KEY (set_id, card_id),
                FOREIGN KEY (set_id) REFERENCES card_sets(id) ON DELETE CASCADE,
                FOREIGN KEY (card_id) REFERENCES cards(id) ON DELETE CASCADE
            )
        """.trimIndent())
        db.execSQL("""
            CREATE TABLE card_progress (
                card_id INTEGER PRIMARY KEY,
                correct_answers INTEGER NOT NULL DEFAULT 0,
                wrong_answers INTEGER NOT NULL DEFAULT 0,
                last_practiced_at INTEGER NOT NULL DEFAULT 0,
                FOREIGN KEY (card_id) REFERENCES cards(id) ON DELETE CASCADE
            )
        """.trimIndent())
        createAnswerHistoryTable(db)
        createCardSchedulerTable(db)
        createTrainingSettingsTable(db)
        createTrainingSessionTable(db)
        addWordMatchingStorage(db)
        addPhraseMatchingSetting(db)
        createPhraseTables(db)
        addPhraseAttemptStorage(db)
        createPhraseTranslationsTable(db)
        createCardTranslationsTable(db)
        createSystemCardCorrectionsTable(db)
        createApplicationSettingsTable(db)
        createWritingProgressTable(db)
        createLearningEventsTable(db)
        createPhrasePresentationsTable(db)
        createPhraseAnswerStatsTable(db)
        createPhraseLearningProgressTable(db)
        createPhraseOrderProgressTable(db)
        createPhraseCardTrainingProgressTable(db)
        createSuccessfulReviewEventsTable(db)
        addConsolidationStorage(db)
        addColumnIfMissing(db, "writing_progress", "mastery_strokes INTEGER NOT NULL DEFAULT -1")
        addColumnIfMissing(db, "phrase_order_progress", "full_assembly_last_success_at INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "phrase_order_progress", "last_assembly_result INTEGER NOT NULL DEFAULT -1")
        addColumnIfMissing(db, "card_progress", "last_writing_result INTEGER NOT NULL DEFAULT -1")
        addColumnIfMissing(db, "card_progress", "last_writing_at INTEGER NOT NULL DEFAULT 0")
        seedSystemCatalog(db)
        ensureExtraSet(db)
        seedHskPhrases(db)
        markSystemCatalogVersion(db)
        ensureStudyOrder(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 58 && newVersion >= 58) {
            if (oldVersion < 57) onUpgrade(db, oldVersion, 57)
            addColumnIfMissing(db, "phrase_order_progress", "last_assembly_result INTEGER NOT NULL DEFAULT -1")
            addColumnIfMissing(db, "card_progress", "last_writing_result INTEGER NOT NULL DEFAULT -1")
            addColumnIfMissing(db, "card_progress", "last_writing_at INTEGER NOT NULL DEFAULT 0")
            return
        }
        if (oldVersion < 57 && newVersion >= 57) {
            if(oldVersion < 56) onUpgrade(db,oldVersion,56)
            ensureStudyOrder(db)
            return
        }
        if (oldVersion < 56 && newVersion >= 56) {
            if(oldVersion < 55) onUpgrade(db,oldVersion,55)
            normalizeCompletedConsolidationStorage(db,clock.nowMillis())
            return
        }
        if (oldVersion < 55 && newVersion >= 55) {
            if(oldVersion < 54) onUpgrade(db,oldVersion,54)
            normalizeAnnualReviewStorage(db,clock.nowMillis())
            return
        }
        if (oldVersion < 54 && newVersion >= 54) {
            if (oldVersion < 53) onUpgrade(db, oldVersion, 53)
            addColumnIfMissing(db, "phrase_order_progress", "full_assembly_last_success_at INTEGER NOT NULL DEFAULT 0")
            return
        }
        if (oldVersion < 53 && newVersion >= 53) {
            if (oldVersion < 52) onUpgrade(db, oldVersion, 52)
            addColumnIfMissing(db, "writing_progress", "mastery_strokes INTEGER NOT NULL DEFAULT -1")
            return
        }
        if (oldVersion < 52 && newVersion >= 52) {
            onUpgrade(db, oldVersion, 51)
            addConsolidationStorage(db)
            backfillConsolidationStorage(db)
            return
        }
        // Do this before historic card reconciliation can delete per-card rows.
        if (oldVersion < 47 && newVersion >= 47) migrateSharedWritingProgress(db)
        if (oldVersion == 45 && newVersion == 46) {
            addSentenceOrderDifficulty(db)
            return
        }
        // Versions 40..43 add only local metadata. Older upgrade paths
        // reseed built-in phrases, so do not run them for these small upgrades:
        // doing so would discard the user's phrase history through cascades.
        if (oldVersion >= 39 && newVersion <= 51) {
            if (oldVersion < 40) createPhraseCardIndex(db)
            if (newVersion >= 41) createSystemCardCorrectionsTable(db)
            if (newVersion >= 42) addReviewStartingCorrectAnswersSetting(db)
            if (oldVersion < 43 && newVersion >= 43) addFullAssemblyProgress(db)
            if (newVersion >= 44) addWordMatchingStorage(db)
            if (newVersion >= 45) addPhraseMatchingSetting(db)
            if (newVersion >= 46) addSentenceOrderDifficulty(db)
            if (newVersion >= 48) addColumnIfMissing(db, "phrase_order_progress", "translation_level INTEGER NOT NULL DEFAULT 0")
            if (newVersion >= 49) addFirstReviewExercisePriority(db)
            if (newVersion >= 50) addColumnIfMissing(db, "phrase_order_progress", "translation_last_success_at INTEGER NOT NULL DEFAULT 0")
            if (newVersion >= 51) addPhraseAttemptStorage(db)
            return
        }
        if (oldVersion < 2) createAnswerHistoryTable(db)
        if (oldVersion < 4) {
            createCardSchedulerTable(db)
            db.execSQL("INSERT OR IGNORE INTO card_scheduler(card_id) SELECT id FROM cards")
        }
        if (oldVersion < 6) createTrainingSettingsTable(db)
        if (oldVersion < 7) createTrainingSessionTable(db)
        if (oldVersion < 8) addColumnIfMissing(db, "training_settings", "auto_pronounce INTEGER NOT NULL DEFAULT 1")
        if (oldVersion < 9) createPhraseTables(db)
        if (oldVersion < 16) {
            createPhraseTranslationsTable(db)
            db.execSQL("INSERT OR IGNORE INTO phrase_translations(phrase_id, language_code, translation) SELECT id, 'ru', translation FROM dictionary_phrases")
        }
        if (oldVersion < 17) createWritingProgressTable(db)
        if (oldVersion < 18) createLearningEventsTable(db)
        if (oldVersion < 20) reconcileUserCardsWithSystemCards(db)
        if (oldVersion < 21) addColumnIfMissing(db, "training_answers", "exercise_type TEXT NOT NULL DEFAULT ''")
        if (oldVersion < 23) addColumnIfMissing(db, "dictionary_phrases", "exercise_types TEXT NOT NULL DEFAULT ''")
        if (oldVersion < 24) addColumnIfMissing(db, "dictionary_phrases", "exercise_data TEXT NOT NULL DEFAULT ''")
        if (oldVersion < 26) addColumnIfMissing(db, "dictionary_phrases", "card_exercise_data TEXT NOT NULL DEFAULT ''")
        if (oldVersion < 27) addColumnIfMissing(db, "card_scheduler", "learning_origin TEXT NOT NULL DEFAULT 'NONE'")
        if (oldVersion < 28) createPhrasePresentationsTable(db)
        if (oldVersion < 29) createPhraseAnswerStatsTable(db)
        if (oldVersion < 30) {
            createSuccessfulReviewEventsTable(db)
            backfillSuccessfulReviewEvents(db)
        }
        if (oldVersion < 31) addColumnIfMissing(db, "training_settings", "study_share REAL NOT NULL DEFAULT 0.5")
        if (oldVersion < 32) createPhraseOrderProgressTable(db)
        if (oldVersion < 33) createPhraseCardTrainingProgressTable(db)
        if (oldVersion < 34) addColumnIfMissing(db, "training_settings", "phrase_training_user_texts_only INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 35) purgeDanglingCardData(db)
        if (oldVersion < 36) createPhraseLearningProgressTable(db)
        if (oldVersion < 37) backfillPhraseLearningProgress(db)
        // Version 37 could already contain the table, but no rows for phrase
        // answers made by an older build. Fill only missing rows on upgrade.
        if (oldVersion < 38) backfillPhraseLearningProgress(db)
        if (oldVersion < 39) {
            addColumnIfMissing(db, "training_settings", "word_correct_answers_required INTEGER NOT NULL DEFAULT 5")
            addColumnIfMissing(db, "training_settings", "phrase_correct_answers_required INTEGER NOT NULL DEFAULT 3")
        }
        if (oldVersion < 40) createPhraseCardIndex(db)
        if (oldVersion < 41) createSystemCardCorrectionsTable(db)
        if (oldVersion < 42) addReviewStartingCorrectAnswersSetting(db)
        if (oldVersion < 43) addFullAssemblyProgress(db)
        if (oldVersion < 44) addWordMatchingStorage(db)
        if (oldVersion < 45) addPhraseMatchingSetting(db)
        if (oldVersion < 46) addSentenceOrderDifficulty(db)
        if (oldVersion < 48) addColumnIfMissing(db, "phrase_order_progress", "translation_level INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 49) addFirstReviewExercisePriority(db)
        if (oldVersion < 50) addColumnIfMissing(db, "phrase_order_progress", "translation_last_success_at INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 51) addPhraseAttemptStorage(db)
        if (oldVersion < 10) {
            db.execSQL("ALTER TABLE card_sets ADD COLUMN is_read_only INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE cards ADD COLUMN is_system INTEGER NOT NULL DEFAULT 0")
            markExistingHskDataAsSystem(db)
        }
        if (oldVersion < 11) db.execSQL("ALTER TABLE cards ADD COLUMN part_of_speech TEXT NOT NULL DEFAULT ''")
        if (oldVersion in 6..11) addColumnIfMissing(db, "training_settings", "min_review_interval_millis INTEGER NOT NULL DEFAULT 86400000")
        if (oldVersion < 13) {
            createCardTranslationsTable(db)
            createApplicationSettingsTable(db)
            db.execSQL("""
                INSERT OR IGNORE INTO card_translations(card_id, language_code, translation)
                SELECT id, 'ru', translation FROM cards
            """.trimIndent())
        }
        ensureExtraSet(db)
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        if (!db.isReadOnly) {
            syncSystemCatalogIfNeeded(db)
            ensureStudyOrder(db)
            val identityVersion = "2:$SYSTEM_CATALOG_VERSION"
            val identitiesRepaired = db.rawQuery("SELECT value FROM application_settings WHERE key='card_identity_version'", null)
                .use { it.moveToFirst() && it.getString(0) == identityVersion }
            if (!identitiesRepaired) {
                db.beginTransaction()
                try {
                    mergeDuplicateCardIdentities(db)
                    db.insertWithOnConflict("application_settings", null,
                        valuesOf("key" to "card_identity_version", "value" to identityVersion), SQLiteDatabase.CONFLICT_REPLACE)
                    db.setTransactionSuccessful()
                } finally { db.endTransaction() }
            }
            // Earlier versions could leave history behind after a user card
            // was deleted.  Remove that unreachable state before it can affect
            // statistics or be written into the next progress export.
            purgeDanglingCardData(db)
            // Also repair installations which received the table in an
            // intermediate build without migrating existing phrase answers.
            backfillPhraseLearningProgress(db)
            backfillLearningEvents(db)
            backfillSuccessfulReviewEvents(db)
        }
    }

    /**
     * Earlier list imports always copied a card.  The card identity is now its
     * Hanzi and Pinyin, so safely replace those old user copies with a link to
     * the first matching bundled card.  Translation is intentionally ignored.
     */
    private fun reconcileUserCardsWithSystemCards(db: SQLiteDatabase) {
        val userCards = db.rawQuery(
            "SELECT id, hanzi, pinyin FROM cards WHERE is_system = 0",
            null,
        ).use { cursor -> buildList { while (cursor.moveToNext()) add(Triple(cursor.getLong(0), cursor.getString(1), cursor.getString(2))) } }
        userCards.forEach { (userCardId, hanzi, pinyin) ->
            val systemCardId = findCardIdByKey(db, hanzi, pinyin, systemOnly = true) ?: return@forEach
            db.execSQL("""
                INSERT OR IGNORE INTO card_set_entries(set_id, card_id)
                SELECT set_id, ? FROM card_set_entries WHERE card_id = ?
            """.trimIndent(), arrayOf(systemCardId, userCardId))
            db.delete("card_set_entries", "card_id = ?", arrayOf(userCardId.toString()))
        }
        deleteOrphanUserCards(db)
    }

    private fun normalizedPinyinKey(value: String): String = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFC)
        .lowercase(java.util.Locale.ROOT)
        .replace(Regex("\\s+"), "")

    /** Removes an old source-only suffix such as 别1; it is not part of the word. */
    private fun normalizedHanziKey(value: String): String = value.trim().replace(Regex("\\d+$"), "")

    /** One card represents one pronunciation; the first listed reading is the standard study form. */
    private fun primaryPinyin(value: String): String = value.substringBefore('/').trim()

    /** Pinyin spelling is case- and whitespace-insensitive, but tones remain part of the key. */
    private fun findCardIdByKey(db: SQLiteDatabase, hanzi: String, pinyin: String, systemOnly: Boolean = false): Long? {
        val targetPinyin = normalizedPinyinKey(pinyin)
        val where = if (systemOnly) "hanzi = ? AND is_system = 1" else "hanzi = ?"
        return db.rawQuery("SELECT id, pinyin FROM cards WHERE $where ORDER BY id", arrayOf(hanzi.trim())).use { cursor ->
            while (cursor.moveToNext()) {
                if (normalizedPinyinKey(cursor.getString(1)) == targetPinyin) return@use cursor.getLong(0)
            }
            null
        }
    }

    /** Import identity ignores spaces/tones; explicit system corrections have priority. */
    private fun findImportCardId(db: SQLiteDatabase, hanzi: String, pinyin: String, systemOnly: Boolean = false): Long? {
        val target = cardReadingKey(pinyin)
        val word = cardHanziKey(hanzi)
        val system = if (systemOnly) " AND c.is_system=1" else ""
        return db.rawQuery("""SELECT c.id,c.pinyin,c.hanzi FROM cards c WHERE (c.hanzi=? OR c.hanzi GLOB ?)$system
            ORDER BY c.is_system DESC, EXISTS(SELECT 1 FROM system_card_corrections s WHERE s.card_id=c.id) DESC,c.id""",
            arrayOf(word, "$word[0-9]*")).use { cursor ->
            while (cursor.moveToNext()) if (cardHanziKey(cursor.getString(2)) == word && cardReadingKey(cursor.getString(1)) == target) return@use cursor.getLong(0)
            null
        }
    }

    /**
     * Versions before the milestone journal already retained answer history
     * and the scheduler timestamp. Recover what can be known exactly so an
     * update does not make the user's current-day statistics appear empty.
     */
    private fun backfillLearningEvents(db: SQLiteDatabase) {
        db.execSQL("""
            INSERT OR IGNORE INTO learning_events(card_id, event_type, happened_at)
            SELECT card_id, 'NEW_WORD', MIN(answered_at)
            FROM training_answers
            GROUP BY card_id
        """.trimIndent())
        db.execSQL("""
            INSERT OR IGNORE INTO learning_events(card_id, event_type, happened_at)
            SELECT card_id, 'LEARNED_WORD', enqueued_at
            FROM card_scheduler
            WHERE successful_review_cycles > 0 AND enqueued_at > 0
        """.trimIndent())
    }

    /** Old development builds occasionally created a newer settings schema early. */
    private fun addColumnIfMissing(db: SQLiteDatabase, table: String, definition: String) {
        val column = definition.substringBefore(' ')
        val exists = db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            val nameIndex = cursor.getColumnIndexOrThrow("name")
            generateSequence { if (cursor.moveToNext()) cursor.getString(nameIndex) else null }.any { it == column }
        }
        if (!exists) db.execSQL("ALTER TABLE $table ADD COLUMN $definition")
    }

    private fun createAnswerHistoryTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS training_answers (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                card_id INTEGER NOT NULL,
                set_id INTEGER NOT NULL,
                is_correct INTEGER NOT NULL,
                exercise_type TEXT NOT NULL DEFAULT '',
                answered_at INTEGER NOT NULL
            )
        """.trimIndent())
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_answers_card_id ON training_answers(card_id,id)")
    }

    /** Per-user display counts make contextual prompts rotate fairly. */
    private fun createPhrasePresentationsTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS phrase_presentations (
                phrase_id INTEGER PRIMARY KEY,
                presentation_count INTEGER NOT NULL DEFAULT 0,
                last_presented_at INTEGER NOT NULL DEFAULT 0
            )
        """.trimIndent())
    }

    /** Aggregate results of contextual exercises for one phrase. */
    private fun createPhraseAnswerStatsTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS phrase_answer_stats (
                phrase_id INTEGER PRIMARY KEY,
                correct INTEGER NOT NULL DEFAULT 0,
                errors INTEGER NOT NULL DEFAULT 0,
                FOREIGN KEY (phrase_id) REFERENCES dictionary_phrases(id) ON DELETE CASCADE
            )
        """.trimIndent())
    }

    /** Consecutive correct answers across every type of phrase exercise. */
    private fun createPhraseLearningProgressTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS phrase_learning_progress (
                phrase_id INTEGER PRIMARY KEY,
                correct_streak INTEGER NOT NULL DEFAULT 0,
                FOREIGN KEY (phrase_id) REFERENCES dictionary_phrases(id) ON DELETE CASCADE
            )
        """.trimIndent())
    }

    /**
     * Preserves sentence-order streaks created before phrase learning tracked a
     * common streak for every context exercise. IGNORE is intentional: an
     * error in another exercise must not be overwritten by old history.
     */
    private fun backfillPhraseLearningProgress(db: SQLiteDatabase) {
        db.execSQL("""
            INSERT OR IGNORE INTO phrase_learning_progress(phrase_id, correct_streak)
            SELECT phrase_id, correct_streak FROM phrase_order_progress
        """.trimIndent())
    }

    /** Consecutive correct sentence-order answers control gaps and then distractors. */
    private fun createPhraseOrderProgressTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS phrase_order_progress (
                phrase_id INTEGER PRIMARY KEY,
                correct_streak INTEGER NOT NULL DEFAULT 0,
                full_assembly_correct INTEGER NOT NULL DEFAULT 0,
                difficulty_level INTEGER NOT NULL DEFAULT 0,
                translation_level INTEGER NOT NULL DEFAULT 0,
                translation_last_success_at INTEGER NOT NULL DEFAULT 0,
                FOREIGN KEY (phrase_id) REFERENCES dictionary_phrases(id) ON DELETE CASCADE
            )
        """.trimIndent())
    }

    private fun addSentenceOrderDifficulty(db: SQLiteDatabase) {
        val exists = db.rawQuery("PRAGMA table_info(phrase_order_progress)", null).use { cursor ->
            val index = cursor.getColumnIndexOrThrow("name")
            generateSequence { if (cursor.moveToNext()) cursor.getString(index) else null }.any { it == "difficulty_level" }
        }
        if (!exists) {
            addColumnIfMissing(db, "phrase_order_progress", "difficulty_level INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE phrase_order_progress SET difficulty_level = MAX(0, correct_streak)")
        }
    }

    private fun addFullAssemblyProgress(db: SQLiteDatabase) {
        val exists = db.rawQuery("PRAGMA table_info(phrase_order_progress)", null).use { cursor ->
            val index = cursor.getColumnIndexOrThrow("name")
            generateSequence { if (cursor.moveToNext()) cursor.getString(index) else null }
                .any { it == "full_assembly_correct" }
        }
        if (!exists) {
            addColumnIfMissing(db, "phrase_order_progress", "full_assembly_correct INTEGER NOT NULL DEFAULT 0")
            // Before templates were introduced, every successful assembly was complete.
            db.execSQL("UPDATE phrase_order_progress SET full_assembly_correct = CASE WHEN correct_streak > 0 THEN 1 ELSE 0 END")
        }
    }

    /** Progress of one phrase specifically while training one linked card. */
    private fun createPhraseCardTrainingProgressTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS phrase_card_training_progress (
                card_id INTEGER NOT NULL,
                phrase_id INTEGER NOT NULL,
                correct_streak INTEGER NOT NULL DEFAULT 0,
                exercise_count INTEGER NOT NULL DEFAULT 0,
                retry_exercise_type TEXT NOT NULL DEFAULT '',
                last_failed_at INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (card_id, phrase_id),
                FOREIGN KEY (card_id) REFERENCES cards(id) ON DELETE CASCADE,
                FOREIGN KEY (phrase_id) REFERENCES dictionary_phrases(id) ON DELETE CASCADE
            )
        """.trimIndent())
    }

    /** One row for every successfully completed review cycle. */
    private fun createSuccessfulReviewEventsTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS successful_review_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                card_id INTEGER NOT NULL,
                set_id INTEGER NOT NULL,
                happened_at INTEGER NOT NULL,
                FOREIGN KEY (card_id) REFERENCES cards(id) ON DELETE CASCADE,
                FOREIGN KEY (set_id) REFERENCES card_sets(id) ON DELETE CASCADE
            )
        """.trimIndent())
    }

    /**
     * Older installs retained only a per-card counter. Restore any missing
     * history once, while keeping the operation safe to run on every launch.
     */
    private fun backfillSuccessfulReviewEvents(db: SQLiteDatabase) {
        db.rawQuery("""
            SELECT s.card_id, e.set_id, s.successful_review_cycles,
                   COALESCE((SELECT MIN(l.happened_at) FROM learning_events l
                             WHERE l.card_id = s.card_id AND l.event_type = 'LEARNED_WORD'), s.enqueued_at),
                   COUNT(r.id)
            FROM card_scheduler s JOIN card_set_entries e ON e.card_id = s.card_id
            LEFT JOIN successful_review_events r ON r.card_id = s.card_id
            WHERE s.successful_review_cycles > 0
            GROUP BY s.card_id, e.set_id, s.successful_review_cycles, s.enqueued_at
        """.trimIndent(), null).use { cursor ->
            while (cursor.moveToNext()) {
                val cardId = cursor.getLong(0)
                val setId = cursor.getLong(1)
                val happenedAt = cursor.getLong(3).takeIf { it > 0 } ?: clock.nowMillis()
                repeat((cursor.getInt(2) - cursor.getInt(4)).coerceAtLeast(0)) {
                    db.insert("successful_review_events", null, valuesOf(
                        "card_id" to cardId, "set_id" to setId, "happened_at" to happenedAt,
                    ))
                }
            }
        }
    }

    /** Timestamped milestones which cannot be reconstructed from the current queue state. */
    private fun createLearningEventsTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS learning_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                card_id INTEGER NOT NULL,
                event_type TEXT NOT NULL,
                happened_at INTEGER NOT NULL,
                UNIQUE(card_id, event_type),
                FOREIGN KEY (card_id) REFERENCES cards(id) ON DELETE CASCADE
            )
        """.trimIndent())
    }

    private fun createCardSchedulerTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS card_scheduler (
                card_id INTEGER PRIMARY KEY,
                status TEXT NOT NULL DEFAULT 'NEW',
                repeat_level INTEGER NOT NULL DEFAULT 0,
                cycle_correct INTEGER NOT NULL DEFAULT 0,
                cycle_errors INTEGER NOT NULL DEFAULT 0,
                global_correct_streak INTEGER NOT NULL DEFAULT 0,
                review_interval_millis INTEGER NOT NULL DEFAULT 0,
                next_review_at INTEGER NOT NULL DEFAULT 0,
                successful_review_cycles INTEGER NOT NULL DEFAULT 0,
                total_presentations INTEGER NOT NULL DEFAULT 0,
                total_correct INTEGER NOT NULL DEFAULT 0,
                total_errors INTEGER NOT NULL DEFAULT 0,
                enqueued_at INTEGER NOT NULL DEFAULT 0,
                learning_origin TEXT NOT NULL DEFAULT 'NONE',
                review_first_pending INTEGER NOT NULL DEFAULT 0,
                FOREIGN KEY (card_id) REFERENCES cards(id) ON DELETE CASCADE
            )
        """.trimIndent())
    }

    private fun addFirstReviewExercisePriority(db: SQLiteDatabase) {
        val exists = db.rawQuery("PRAGMA table_info(card_scheduler)", null).use { cursor ->
            var found = false
            while (cursor.moveToNext()) if (cursor.getString(1) == "review_first_pending") found = true
            found
        }
        if (!exists) {
            addColumnIfMissing(db, "card_scheduler", "review_first_pending INTEGER NOT NULL DEFAULT 0")
            // Historical versions had no way to distinguish a matching answer
            // from completion of this one-off requirement. Keep active reviews eligible once.
            db.execSQL("UPDATE card_scheduler SET review_first_pending=1 WHERE status='LEARNING' AND learning_origin='REVIEW'")
        }
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_answers_card_id ON training_answers(card_id,id)")
    }

    private fun createTrainingSettingsTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS training_settings (
                id INTEGER PRIMARY KEY CHECK (id = 1),
                known_hsk_level INTEGER NOT NULL,
                working_stack_size INTEGER NOT NULL,
                auto_pronounce INTEGER NOT NULL DEFAULT 1,
                min_review_interval_millis INTEGER NOT NULL DEFAULT 86400000,
                study_share REAL NOT NULL DEFAULT 0.5,
                phrase_training_user_texts_only INTEGER NOT NULL DEFAULT 0,
                word_correct_answers_required INTEGER NOT NULL DEFAULT 5,
                phrase_correct_answers_required INTEGER NOT NULL DEFAULT 3,
                review_starting_correct_answers INTEGER NOT NULL DEFAULT 3,
                session_question_limit INTEGER NOT NULL
            )
        """.trimIndent())
    }

    private fun addReviewStartingCorrectAnswersSetting(db: SQLiteDatabase) {
        addColumnIfMissing(db, "training_settings", "review_starting_correct_answers INTEGER NOT NULL DEFAULT 3")
        clampReviewStartingCorrectAnswers(db)
    }

    private fun clampReviewStartingCorrectAnswers(db: SQLiteDatabase) {
        db.execSQL("""
            UPDATE training_settings SET review_starting_correct_answers =
                MIN(MAX(review_starting_correct_answers, 0), MAX(1, MIN(word_correct_answers_required, 10)) - 1)
        """.trimIndent())
    }

    private fun createTrainingSessionTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS training_session (
                id INTEGER PRIMARY KEY CHECK (id = 1),
                exercise_type TEXT NOT NULL,
                round_card_ids TEXT NOT NULL,
                correct_streak INTEGER NOT NULL DEFAULT 0
            )
        """.trimIndent())
    }

    private fun addPhraseMatchingSetting(db: SQLiteDatabase) {
        addColumnIfMissing(db, "training_settings", "match_words_after_phrase INTEGER NOT NULL DEFAULT 1")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_matching_error_cards ON training_answers(exercise_type, is_correct, card_id)")
    }

    private fun addWordMatchingStorage(db: SQLiteDatabase) {
        addColumnIfMissing(db, "training_session", "matching_state TEXT NOT NULL DEFAULT ''")
        addColumnIfMissing(db, "training_answers", "attempt_key TEXT NOT NULL DEFAULT ''")
        // One user attempt can affect two cards. Card histories retain both rows.
        val key = "CASE WHEN attempt_key = '' THEN 'row-' || id ELSE attempt_key END"
        db.execSQL("CREATE VIEW IF NOT EXISTS training_attempts AS SELECT MIN(id) AS id, MIN(answered_at) AS answered_at, MIN(is_correct) AS is_correct, exercise_type FROM training_answers GROUP BY $key")
        db.execSQL("CREATE VIEW IF NOT EXISTS dictionary_attempts AS SELECT MIN(id) AS id, set_id, MIN(answered_at) AS answered_at, MIN(is_correct) AS is_correct FROM training_answers GROUP BY set_id, $key")
    }

    private fun addPhraseAttemptStorage(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS phrase_training_attempts (
            id INTEGER PRIMARY KEY AUTOINCREMENT, attempt_key TEXT NOT NULL UNIQUE,
            set_id INTEGER NOT NULL, answered_at INTEGER NOT NULL, is_correct INTEGER NOT NULL,
            FOREIGN KEY(set_id) REFERENCES card_sets(id) ON DELETE CASCADE)""")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_phrase_attempts_time ON phrase_training_attempts(answered_at)")
        db.execSQL("DROP VIEW IF EXISTS training_attempts")
        db.execSQL("DROP VIEW IF EXISTS dictionary_attempts")
        val key = "CASE WHEN attempt_key = '' THEN 'row-' || id ELSE attempt_key END"
        val ordinary = "exercise_type != 'CHOICE_CONFUSION' AND NOT EXISTS (SELECT 1 FROM phrase_training_attempts p WHERE p.attempt_key=training_answers.attempt_key)"
        db.execSQL("""CREATE VIEW training_attempts AS
            SELECT MIN(id) AS id, CAST(MIN(answered_at) AS INTEGER) AS answered_at, MIN(is_correct) AS is_correct, exercise_type
            FROM training_answers WHERE $ordinary GROUP BY $key
            UNION ALL SELECT -id, CAST(answered_at AS INTEGER), is_correct, 'SENTENCE_ORDER' FROM phrase_training_attempts""")
        db.execSQL("""CREATE VIEW dictionary_attempts AS
            SELECT MIN(id) AS id, set_id, CAST(MIN(answered_at) AS INTEGER) AS answered_at, MIN(is_correct) AS is_correct
            FROM training_answers WHERE $ordinary GROUP BY set_id, $key
            UNION ALL SELECT -id, set_id, CAST(answered_at AS INTEGER), is_correct FROM phrase_training_attempts""")
    }

    fun recordPhraseTrainingAttempt(setId: Long, correct: Boolean, attemptKey: String) {
        writableDatabase.insertOrThrow("phrase_training_attempts", null, valuesOf("set_id" to setId,
            "answered_at" to clock.nowMillis(), "is_correct" to if (correct) 1 else 0, "attempt_key" to attemptKey))
    }

    private fun createPhraseTables(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS dictionary_phrases (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                set_id INTEGER NOT NULL,
                text_key TEXT NOT NULL,
                phrase_number INTEGER NOT NULL,
                content TEXT NOT NULL,
                pinyin TEXT NOT NULL DEFAULT '',
                translation TEXT NOT NULL DEFAULT '',
                construction TEXT NOT NULL DEFAULT '',
                exercise_types TEXT NOT NULL DEFAULT '',
                exercise_data TEXT NOT NULL DEFAULT '',
                card_exercise_data TEXT NOT NULL DEFAULT '',
                UNIQUE(set_id, text_key, phrase_number),
                FOREIGN KEY (set_id) REFERENCES card_sets(id) ON DELETE CASCADE
            )
        """.trimIndent())
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS dictionary_phrase_cards (
                phrase_id INTEGER NOT NULL,
                card_id INTEGER NOT NULL,
                position INTEGER NOT NULL,
                PRIMARY KEY (phrase_id, card_id),
                FOREIGN KEY (phrase_id) REFERENCES dictionary_phrases(id) ON DELETE CASCADE,
                FOREIGN KEY (card_id) REFERENCES cards(id) ON DELETE CASCADE
            )
        """.trimIndent())
        createPhraseCardIndex(db)
    }

    private fun createPhraseCardIndex(db: SQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_phrase_cards_card_phrase ON dictionary_phrase_cards(card_id, phrase_id)")
    }

    private fun createCardTranslationsTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS card_translations (
                card_id INTEGER NOT NULL,
                language_code TEXT NOT NULL,
                translation TEXT NOT NULL,
                PRIMARY KEY (card_id, language_code),
                FOREIGN KEY (card_id) REFERENCES cards(id) ON DELETE CASCADE
            )
        """.trimIndent())
    }

    private fun createSystemCardCorrectionsTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS system_card_corrections (
                card_id INTEGER PRIMARY KEY,
                original_hanzi TEXT NOT NULL,
                original_pinyin TEXT NOT NULL,
                original_data TEXT NOT NULL,
                corrected_data TEXT NOT NULL,
                FOREIGN KEY (card_id) REFERENCES cards(id) ON DELETE CASCADE
            )
        """.trimIndent())
    }

    private fun createPhraseTranslationsTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS phrase_translations (
                phrase_id INTEGER NOT NULL,
                language_code TEXT NOT NULL,
                translation TEXT NOT NULL,
                PRIMARY KEY (phrase_id, language_code),
                FOREIGN KEY (phrase_id) REFERENCES dictionary_phrases(id) ON DELETE CASCADE
            )
        """.trimIndent())
    }

    private fun createApplicationSettingsTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS application_settings (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            )
        """.trimIndent())
    }

    private fun createWritingProgressTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS writing_progress (
                hanzi TEXT NOT NULL PRIMARY KEY,
                required_tail_strokes INTEGER NOT NULL DEFAULT 1,
                last_practiced_at INTEGER NOT NULL DEFAULT 0
            )
        """.trimIndent())
    }

    private fun migrateSharedWritingProgress(db: SQLiteDatabase) {
        val perCard = db.rawQuery("PRAGMA table_info(writing_progress)", null).use { cursor ->
            var found = false
            while (cursor.moveToNext()) if (cursor.getString(1) == "card_id") found = true
            found
        }
        if (!perCard) { createWritingProgressTable(db); return }
        db.execSQL("ALTER TABLE writing_progress RENAME TO writing_progress_per_card")
        createWritingProgressTable(db)
        db.execSQL("""
            INSERT INTO writing_progress(hanzi, required_tail_strokes)
            SELECT hanzi, MAX(1, MAX(required_tail_strokes)) FROM writing_progress_per_card GROUP BY hanzi
        """.trimIndent())
        db.execSQL("DROP TABLE writing_progress_per_card")
    }

    private val systemCatalog: JSONObject by lazy {
        JSONObject(appContext.assets.open("system_catalog.json").bufferedReader().use { it.readText() }).also {
            require(it.getInt("version") == SYSTEM_CATALOG_VERSION) { "Bundled catalogue version mismatch" }
        }
    }

    private fun seedSystemCatalog(db: SQLiteDatabase) {
        val sets = systemCatalog.getJSONArray("sets")
        val updatedCards = mutableSetOf<Long>()
        for (index in 0 until sets.length()) {
            val set = sets.getJSONObject(index)
            syncSystemSet(db, set.getString("name"), set.getString("description"), set.getJSONArray("cards"), updatedCards)
        }
    }

    private fun markSystemCatalogVersion(db: SQLiteDatabase) {
        db.insertWithOnConflict("application_settings", null,
            valuesOf("key" to SYSTEM_CATALOG_VERSION_KEY, "value" to SYSTEM_CATALOG_VERSION.toString()),
            SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun markExistingHskDataAsSystem(db: SQLiteDatabase) {
        db.execSQL("UPDATE card_sets SET is_read_only = 1 WHERE name GLOB 'HSK-[0-9]*'")
        db.execSQL("""
            UPDATE cards SET is_system = 1
            WHERE id IN (
                SELECT e.card_id FROM card_set_entries e
                JOIN card_sets s ON s.id = e.set_id
                WHERE s.name GLOB 'HSK-[0-9]*'
            )
        """.trimIndent())
    }

    private fun ensureExtraSet(db: SQLiteDatabase) {
        val exists = db.rawQuery("SELECT 1 FROM card_sets WHERE name = 'Extra' LIMIT 1", null).use { it.moveToFirst() }
        if (!exists) db.insert("card_sets", null, valuesOf(
            "name" to "Extra", "description" to "Дополнительные слова", "created_at" to clock.nowMillis(),
        ))
    }

    /** Reconcile final catalogue values, preserving IDs, history and local corrections. */
    private fun syncSystemCatalogIfNeeded(db: SQLiteDatabase) {
        val installedVersion = db.rawQuery(
            "SELECT value FROM application_settings WHERE key = ?", arrayOf(SYSTEM_CATALOG_VERSION_KEY),
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) else 0 }
        if (installedVersion >= SYSTEM_CATALOG_VERSION) return
        db.beginTransaction()
        try {
            restoreSystemCardOriginals(db)
            seedSystemCatalog(db)
            seedHskPhrases(db)
            refreshSystemCardOriginals(db)
            applySystemCardCorrections(db)
            markSystemCatalogVersion(db)
            db.delete("application_settings", "key='card_identity_version'", null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun syncSystemSet(db: SQLiteDatabase, name: String, description: String, cards: JSONArray, updatedCards: MutableSet<Long>) {
        val setId = db.rawQuery("SELECT id FROM card_sets WHERE name = ?", arrayOf(name)).use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else 0L
        }.let { existingId ->
            if (existingId != 0L) {
                db.update("card_sets", valuesOf("description" to description, "is_read_only" to 1), "id = ?", arrayOf(existingId.toString()))
                existingId
            } else {
                db.insertOrThrow("card_sets", null, valuesOf(
                    "name" to name, "description" to description, "created_at" to clock.nowMillis(), "is_read_only" to 1,
                ))
            }
        }
        val expectedHanzi = buildSet { for (index in 0 until cards.length()) add(cards.getJSONObject(index).getString("hanzi")) }
        db.rawQuery(
            "SELECT e.card_id, c.hanzi FROM card_set_entries e JOIN cards c ON c.id = e.card_id WHERE e.set_id = ?",
            arrayOf(setId.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.getString(1) !in expectedHanzi) {
                    // Keep the card itself and any progress; only remove it from this official list.
                    db.delete("card_set_entries", "set_id = ? AND card_id = ?", arrayOf(setId.toString(), cursor.getLong(0).toString()))
                }
            }
        }
        val expected = (0 until cards.length()).map { cards.getJSONObject(it) }.groupBy { it.getString("hanzi") }
        val assignments = expected.mapValues { (hanzi, senses) ->
            val existing = db.rawQuery("""
                SELECT c.id, c.pinyin FROM cards c JOIN card_set_entries e ON e.card_id = c.id
                WHERE e.set_id = ? AND c.hanzi = ? ORDER BY c.id
            """.trimIndent(), arrayOf(setId.toString(), hanzi)).use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getLong(0) to cursor.getString(1)) }
            }
            matchCatalogReadings(senses.map { primaryPinyin(it.getString("pinyin")) }, existing)
        }
        val occurrences = mutableMapOf<String, Int>()
        for (index in 0 until cards.length()) {
            val seed = cards.getJSONObject(index)
            val hanzi = seed.getString("hanzi")
            val occurrence = occurrences.getOrDefault(hanzi, 0)
            occurrences[hanzi] = occurrence + 1
            val cardId = assignments.getValue(hanzi)[occurrence] ?: 0L
            // A consolidated card may belong to multiple catalogue levels. Its first source owns the text.
            if (cardId != 0L && cardId in updatedCards) continue
            val pinyin = primaryPinyin(seed.getString("pinyin"))
            val translation = seed.getString("translation")
            val partOfSpeech = seed.optString("partOfSpeech")
            val storedId = if (cardId == 0L) {
                addCard(db, setId, hanzi, pinyin, translation, "", partOfSpeech, isSystem = true)
            } else {
                db.update("cards", valuesOf(
                    "pinyin" to pinyin, "translation" to translation, "note" to "",
                    "part_of_speech" to partOfSpeech, "is_system" to 1,
                ), "id = ?", arrayOf(cardId.toString()))
                db.insertWithOnConflict(
                    "card_translations", null,
                    valuesOf("card_id" to cardId, "language_code" to AppLanguage.RUSSIAN.code, "translation" to translation),
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
                db.insertWithOnConflict("card_scheduler", null, valuesOf("card_id" to cardId), SQLiteDatabase.CONFLICT_IGNORE)
                cardId
            }
            updatedCards += storedId
            db.delete("card_translations", "card_id = ?", arrayOf(storedId.toString()))
            val translations = seed.getJSONObject("translations")
            translations.keys().forEach { language ->
                db.insertOrThrow("card_translations", null, valuesOf(
                    "card_id" to storedId, "language_code" to language, "translation" to translations.getString(language)))
            }
        }
    }

    /** Installs the bundled HSK contextual corpus; user-created phrases are untouched. */
    private fun seedHskPhrases(db: SQLiteDatabase) {
        data class CardReference(val id: Long, val hskLevel: Int)

        val setIdsByLevel = db.rawQuery("SELECT id, name FROM card_sets WHERE name GLOB 'HSK-[1-6]'", null).use { cursor ->
            buildMap<Int, Long> {
                while (cursor.moveToNext()) {
                    put(cursor.getString(1).removePrefix("HSK-").toInt(), cursor.getLong(0))
                }
            }
        }
        if (setIdsByLevel.size != 6) return

        val phrases = systemCatalog.getJSONArray("phrases")
        val phraseSeeds = (0 until phrases.length()).map { index ->
            val item = phrases.getJSONObject(index)
            item.getInt("hskLevel") to item
        }

        val cardsByKey = db.rawQuery("""
            SELECT c.id, c.hanzi, c.pinyin, s.name
            FROM cards c
            JOIN card_set_entries e ON e.card_id = c.id
            JOIN card_sets s ON s.id = e.set_id
            WHERE s.name GLOB 'HSK-[1-6]'
        """.trimIndent(), null).use { cursor ->
            buildMap<String, MutableList<CardReference>> {
                while (cursor.moveToNext()) {
                    val key = "${normalizedHanziKey(cursor.getString(1))}\u0000${cardReadingKey(cursor.getString(2))}"
                    val level = cursor.getString(3).removePrefix("HSK-").toInt()
                    getOrPut(key) { mutableListOf() } += CardReference(cursor.getLong(0), level)
                }
            }
        }
        for ((level, item) in phraseSeeds) {
            val setId = setIdsByLevel.getValue(level)
            val exerciseTypes = item.optJSONArray("exerciseTypes")?.let { declared ->
                buildList {
                    for (typeIndex in 0 until declared.length()) {
                        val type = runCatching { ExerciseType.valueOf(declared.getString(typeIndex)) }.getOrNull()
                            ?: error("У фразы ${item.getString("textKey")}:${item.getInt("number")} указан неизвестный тип упражнения")
                        require(type in PHRASE_EXERCISE_TYPES) {
                            "У фразы ${item.getString("textKey")}:${item.getInt("number")} указан неподдерживаемый тип упражнения"
                        }
                        add(type)
                    }
                }.distinct().joinToString(",") { it.name }
            }.orEmpty()
            // A prior catalogue update can be interrupted after some rows
            // were written (for example when Android kills the process).
            // Replacing the deterministic system row makes the retry safe.
            val phraseValues = valuesOf(
                "set_id" to setId,
                "text_key" to item.getString("textKey"),
                "phrase_number" to item.getInt("number"),
                "content" to item.getString("content"),
                "pinyin" to item.getString("pinyin"),
                "translation" to item.getString("translation"),
                "construction" to item.getString("construction"),
                "exercise_types" to exerciseTypes,
                "exercise_data" to item.optJSONObject("exerciseData")?.toString().orEmpty(),
                "card_exercise_data" to item.optJSONObject("cardExerciseData")?.toString().orEmpty(),
            )
            val existingId = db.rawQuery(
                "SELECT id FROM dictionary_phrases WHERE set_id = ? AND text_key = ? AND phrase_number = ?",
                arrayOf(setId.toString(), item.getString("textKey"), item.getInt("number").toString()),
            ).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }
            val phraseId = if (existingId == null) db.insertOrThrow("dictionary_phrases", null, phraseValues)
            else existingId.also { db.update("dictionary_phrases", phraseValues, "id = ?", arrayOf(it.toString())) }
            db.delete("phrase_translations", "phrase_id = ?", arrayOf(phraseId.toString()))
            db.delete("dictionary_phrase_cards", "phrase_id = ?", arrayOf(phraseId.toString()))
            db.insertOrThrow("phrase_translations", null, valuesOf(
                "phrase_id" to phraseId, "language_code" to AppLanguage.RUSSIAN.code,
                "translation" to item.getString("translation"),
            ))
            db.insertOrThrow("phrase_translations", null, valuesOf(
                "phrase_id" to phraseId, "language_code" to AppLanguage.ENGLISH.code,
                "translation" to item.getString("translationEn"),
            ))
            val keys = item.getJSONArray("cardKeys")
            val cardIds = buildList {
                for (keyIndex in 0 until keys.length()) {
                    val key = keys.getJSONObject(keyIndex)
                    val label = "${key.getString("hanzi")} + ${key.getString("pinyin")}" 
                    val cardIdsForKey = cardsByKey["${normalizedHanziKey(key.getString("hanzi"))}\u0000${cardReadingKey(key.getString("pinyin"))}"]
                        ?.filter { it.hskLevel <= level }
                        ?.map { it.id }
                        .orEmpty()
                    if (cardIdsForKey.isEmpty()) {
                        // A user can upgrade from an older catalogue in which
                        // this homograph was not present.  One stale phrase
                        // link must not prevent the whole application from
                        // opening; the phrase simply stays unavailable for it.
                        Log.w("HanziDatabase", "Skipping unavailable phrase card link: $label for HSK-$level")
                        continue
                    }
                    addAll(cardIdsForKey)
                }
            }
            cardIds.distinct().forEachIndexed { position, cardId ->
                db.insert("dictionary_phrase_cards", null, valuesOf(
                    "phrase_id" to phraseId, "card_id" to cardId, "position" to position,
                ))
            }
        }
    }

    fun getSets(): List<CardSet> = readableDatabase.rawQuery("""
        SELECT s.id, s.name, s.description, s.created_at, s.is_read_only,
               COUNT(e.card_id) AS card_count,
               COALESCE(SUM(p.correct_answers), 0) AS correct_count,
               COALESCE(SUM(p.wrong_answers), 0) AS wrong_count,
               COALESCE(SUM(CASE WHEN (sch.status = 'REVIEW_WAITING' AND sch.next_review_at > ?) OR sch.status = 'MASTERED' THEN 1 ELSE 0 END), 0) AS learned_count,
                COALESCE(SUM(CASE WHEN sch.status = 'LEARNING' OR (sch.status = 'REVIEW_WAITING' AND sch.next_review_at <= ?) THEN 1 ELSE 0 END), 0) AS training_count,
               COALESCE(SUM(CASE WHEN sch.status = 'REVIEW_WAITING' AND sch.next_review_at > ? THEN 1 ELSE 0 END), 0) AS waiting_count,
               COALESCE(SUM(CASE WHEN sch.status != 'NEW' OR sch.total_presentations > 0 OR sch.enqueued_at > 0 THEN 1 ELSE 0 END), 0) AS introduced_count,
               COALESCE(SUM(CASE WHEN e.card_id IS NOT NULL AND (sch.card_id IS NULL OR (sch.status = 'NEW' AND sch.total_presentations = 0 AND sch.enqueued_at = 0 AND sch.learning_origin = 'NONE')) THEN 1 ELSE 0 END), 0) AS unintroduced_count
        FROM card_sets s
        LEFT JOIN card_set_entries e ON e.set_id = s.id
        LEFT JOIN card_progress p ON p.card_id = e.card_id
        LEFT JOIN card_scheduler sch ON sch.card_id = e.card_id
        GROUP BY s.id
        ORDER BY CASE WHEN s.name GLOB 'HSK-[0-9]*' THEN 0 WHEN s.name = 'Extra' THEN 2 ELSE 1 END,
                 CASE WHEN s.name GLOB 'HSK-[0-9]*' THEN CAST(SUBSTR(s.name, 5) AS INTEGER) ELSE 0 END,
                 s.created_at ASC
    """.trimIndent(), arrayOf(clock.nowMillis().toString(), clock.nowMillis().toString(), clock.nowMillis().toString())).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(CardSet(
                id = cursor.getLong(0), name = cursor.getString(1), description = cursor.getString(2),
                createdAt = cursor.getLong(3), isReadOnly = cursor.getInt(4) != 0, cardCount = cursor.getInt(5),
                correctAnswers = cursor.getInt(6), wrongAnswers = cursor.getInt(7), learnedCards = cursor.getInt(8),
                trainingCards = cursor.getInt(9), waitingCards = cursor.getInt(10), introducedCards = cursor.getInt(11), unintroducedCards = cursor.getInt(12),
            ))
        }
    }.let { withGlobalExtraStats(it) }

    fun getBrowseCards(setId: Long, languageCode: String = AppLanguage.RUSSIAN.code): List<HanziCard> =
        if (isExtraSet(setId)) getCardsByIds(readableDatabase.rawQuery("SELECT id FROM cards ORDER BY hanzi", null).use {
            buildList { while (it.moveToNext()) add(it.getLong(0)) }
        }, languageCode) else getCards(setId, languageCode)

    fun getBrowsePhrases(setId: Long, languageCode: String = AppLanguage.RUSSIAN.code): List<DictionaryPhrase> =
        if (isExtraSet(setId)) getAllPhrases(languageCode) else getPhrases(setId, languageCode)

    private fun isExtraSet(setId: Long): Boolean = readableDatabase.rawQuery(
        "SELECT 1 FROM card_sets WHERE id=? AND name='Extra'", arrayOf(setId.toString())).use { it.moveToFirst() }

    fun getCardOwnerSetId(cardId: Long): Long = readableDatabase.rawQuery(
        "SELECT e.set_id FROM card_set_entries e JOIN card_sets s ON s.id=e.set_id WHERE e.card_id=? ORDER BY s.is_read_only DESC,e.set_id LIMIT 1", arrayOf(cardId.toString()))
        .use { check(it.moveToFirst()); it.getLong(0) }

    fun getCards(setId: Long, languageCode: String = AppLanguage.RUSSIAN.code): List<HanziCard> = readableDatabase.rawQuery("""
        SELECT c.id, c.hanzi, c.pinyin, COALESCE(NULLIF(ct.translation, ''), c.translation), c.note, c.part_of_speech, c.is_system,
               COALESCE(p.correct_answers, 0), COALESCE(p.wrong_answers, 0)
        FROM cards c JOIN card_set_entries e ON e.card_id = c.id
        LEFT JOIN card_progress p ON p.card_id = c.id
        LEFT JOIN card_translations ct ON ct.card_id = c.id AND ct.language_code = ?
        WHERE e.set_id = ?
        ORDER BY c.hanzi COLLATE NOCASE
    """.trimIndent(), arrayOf(languageCode, setId.toString())).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(HanziCard(
                id = cursor.getLong(0), hanzi = cursor.getString(1), pinyin = cursor.getString(2),
                translation = cursor.getString(3), note = cursor.getString(4), partOfSpeech = cursor.getString(5), isSystem = cursor.getInt(6) != 0,
                correctAnswers = cursor.getInt(7), wrongAnswers = cursor.getInt(8),
            ))
        }
    }

    /** Load queue additions independently of dictionary membership or scheduler status. */
    fun getCardsByIds(
        cardIds: Collection<Long>,
        languageCode: String = AppLanguage.RUSSIAN.code,
    ): List<HanziCard> = cardIds.distinct().chunked(900).flatMap { ids ->
        readableDatabase.rawQuery("""
            SELECT c.id, c.hanzi, c.pinyin, COALESCE(NULLIF(ct.translation, ''), c.translation),
                   c.note, c.part_of_speech, c.is_system,
                   COALESCE(p.correct_answers, 0), COALESCE(p.wrong_answers, 0)
            FROM cards c
            LEFT JOIN card_progress p ON p.card_id = c.id
            LEFT JOIN card_translations ct ON ct.card_id = c.id AND ct.language_code = ?
            WHERE c.id IN (${ids.joinToString(",") { "?" }})
            ORDER BY c.id
        """.trimIndent(), (listOf(languageCode) + ids.map(Long::toString)).toTypedArray()).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(HanziCard(
                    id = cursor.getLong(0), hanzi = cursor.getString(1), pinyin = cursor.getString(2),
                    translation = cursor.getString(3), note = cursor.getString(4),
                    partOfSpeech = cursor.getString(5), isSystem = cursor.getInt(6) != 0,
                    correctAnswers = cursor.getInt(7), wrongAnswers = cursor.getInt(8),
                ))
            }
        }
    }

    fun getSetCardIds(setId: Long): Set<Long> = readableDatabase.rawQuery(
        "SELECT card_id FROM card_set_entries WHERE set_id = ?",
        arrayOf(setId.toString()),
    ).use { cursor -> buildSet { while (cursor.moveToNext()) add(cursor.getLong(0)) } }

    /** All dictionaries containing this card, including any linked system dictionary. */
    fun getCardSetNames(cardId: Long): List<String> = readableDatabase.rawQuery("""
        SELECT s.name
        FROM card_sets s
        JOIN card_set_entries e ON e.set_id = s.id
        WHERE e.card_id = ?
        ORDER BY CASE WHEN s.name GLOB 'HSK-[0-9]*' THEN 0 ELSE 1 END, s.name COLLATE NOCASE
    """.trimIndent(), arrayOf(cardId.toString())).use { cursor ->
        buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
    }

    fun getPhrases(setId: Long, languageCode: String = AppLanguage.RUSSIAN.code): List<DictionaryPhrase> = readableDatabase.rawQuery("""
        SELECT p.id, p.set_id, p.text_key, p.phrase_number, p.content, p.pinyin, COALESCE(NULLIF(pt.translation, ''), p.translation), p.construction, p.exercise_types, p.exercise_data, p.card_exercise_data,
               GROUP_CONCAT(pc.card_id), GROUP_CONCAT(c.hanzi, '、')
        FROM dictionary_phrases p
        LEFT JOIN dictionary_phrase_cards pc ON pc.phrase_id = p.id
        LEFT JOIN cards c ON c.id = pc.card_id
        LEFT JOIN phrase_translations pt ON pt.phrase_id = p.id AND pt.language_code = ?
        WHERE p.set_id = ?
        GROUP BY p.id
        ORDER BY p.text_key COLLATE NOCASE, p.phrase_number
    """.trimIndent(), arrayOf(languageCode, setId.toString())).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(DictionaryPhrase(
                id = cursor.getLong(0), setId = cursor.getLong(1), textKey = cursor.getString(2), number = cursor.getInt(3),
                content = cursor.getString(4), pinyin = cursor.getString(5), translation = cursor.getString(6), construction = cursor.getString(7),
                exerciseTypes = parsePhraseExerciseTypes(cursor.getString(8)),
                exerciseData = parsePhraseExerciseData(cursor.getString(9)),
                cardExerciseData = parsePhraseCardExerciseData(cursor.getString(10)),
                linkedCardIds = cursor.getString(11)?.split(',')?.mapNotNull(String::toLongOrNull) ?: emptyList(),
                linkedHanzi = cursor.getString(12)?.split('、')?.filter(String::isNotBlank) ?: emptyList(),
            ))
        }
    }

    /** Phrases linked to one card, together with their individual learning use. */
    fun getRelatedPhrases(cardId: Long, languageCode: String = AppLanguage.RUSSIAN.code): List<RelatedPhraseInfo> = readableDatabase.rawQuery("""
        SELECT p.id, p.set_id, p.text_key, p.phrase_number, p.content, p.pinyin,
               COALESCE(NULLIF(pt.translation, ''), p.translation), p.construction,
               p.exercise_types, p.exercise_data, p.card_exercise_data,
               COALESCE(pp.presentation_count, 0), COALESCE(ps.correct, 0), COALESCE(ps.errors, 0)
        FROM dictionary_phrases p
        JOIN dictionary_phrase_cards link ON link.phrase_id = p.id AND link.card_id = ?
        LEFT JOIN phrase_translations pt ON pt.phrase_id = p.id AND pt.language_code = ?
        LEFT JOIN phrase_presentations pp ON pp.phrase_id = p.id
        LEFT JOIN phrase_answer_stats ps ON ps.phrase_id = p.id
        ORDER BY p.set_id, p.text_key, p.phrase_number
    """.trimIndent(), arrayOf(cardId.toString(), languageCode)).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                val phrase = DictionaryPhrase(
                    id = cursor.getLong(0), setId = cursor.getLong(1), textKey = cursor.getString(2), number = cursor.getInt(3),
                    content = cursor.getString(4), pinyin = cursor.getString(5), translation = cursor.getString(6), construction = cursor.getString(7),
                    exerciseTypes = parsePhraseExerciseTypes(cursor.getString(8)), exerciseData = parsePhraseExerciseData(cursor.getString(9)),
                    cardExerciseData = parsePhraseCardExerciseData(cursor.getString(10)), linkedCardIds = listOf(cardId),
                )
                add(RelatedPhraseInfo(phrase, cursor.getInt(11), cursor.getInt(12), cursor.getInt(13)))
            }
        }
    }

    private fun parsePhraseExerciseTypes(value: String?): Set<ExerciseType> = value.orEmpty()
        .split(',')
        .mapNotNull { code -> runCatching { ExerciseType.valueOf(code) }.getOrNull() }
        .intersect(PHRASE_EXERCISE_TYPES)

    private fun parsePhraseExerciseData(value: String?): Map<ExerciseType, PhraseExerciseData> = runCatching {
        val root = JSONObject(value.orEmpty())
        buildMap {
            root.keys().forEach { code ->
                val type = runCatching { ExerciseType.valueOf(code) }.getOrNull() ?: return@forEach
                if (type !in PHRASE_EXERCISE_TYPES) return@forEach
                val item = root.getJSONObject(code)
                val options = item.optJSONArray("options")?.let { array -> List(array.length()) { array.getString(it) } }.orEmpty()
                val tokens = item.optJSONArray("orderingTokens")?.let { array -> List(array.length()) { array.getString(it) } }.orEmpty()
                put(type, PhraseExerciseData(item.getString("question"), item.getString("correct"), options, tokens))
            }
        }
    }.getOrDefault(emptyMap())

    private fun parsePhraseCardExerciseData(value: String?): Map<String, Map<ExerciseType, PhraseExerciseData>> = runCatching {
        val root = JSONObject(value.orEmpty())
        buildMap {
            root.keys().forEach { cardKey ->
                val data = parsePhraseExerciseData(root.getJSONObject(cardKey).toString())
                if (data.isNotEmpty()) put(cardKey, data)
            }
        }
    }.getOrDefault(emptyMap())

    private fun phraseExerciseDataJson(data: Map<ExerciseType, PhraseExerciseData>): JSONObject = JSONObject().apply {
        data.forEach { (type, item) ->
            put(type.name, JSONObject().apply {
                put("question", item.question)
                put("correct", item.correct)
                put("options", JSONArray(item.options))
                put("orderingTokens", JSONArray(item.orderingTokens))
            })
        }
    }

    /** Phrase material available to contextual training exercises. */
    fun getAllPhrases(languageCode: String = AppLanguage.RUSSIAN.code): List<DictionaryPhrase> = queryPhrases(languageCode)

    private fun queryPhrases(
        languageCode: String,
        where: String = "1 = 1",
        arguments: List<String> = emptyList(),
    ): List<DictionaryPhrase> = readableDatabase.rawQuery("""
        SELECT p.id, p.set_id, p.text_key, p.phrase_number, p.content, p.pinyin, COALESCE(NULLIF(pt.translation, ''), p.translation), p.construction, p.exercise_types, p.exercise_data, p.card_exercise_data,
               GROUP_CONCAT(pc.card_id), GROUP_CONCAT(c.hanzi, '、')
        FROM dictionary_phrases p
        LEFT JOIN dictionary_phrase_cards pc ON pc.phrase_id = p.id
        LEFT JOIN cards c ON c.id = pc.card_id
        LEFT JOIN phrase_translations pt ON pt.phrase_id = p.id AND pt.language_code = ?
        WHERE $where
        GROUP BY p.id
        ORDER BY p.set_id, p.text_key COLLATE NOCASE, p.phrase_number
    """.trimIndent(), (listOf(languageCode) + arguments).toTypedArray()).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(DictionaryPhrase(
                id = cursor.getLong(0), setId = cursor.getLong(1), textKey = cursor.getString(2), number = cursor.getInt(3),
                content = cursor.getString(4), pinyin = cursor.getString(5), translation = cursor.getString(6), construction = cursor.getString(7),
                exerciseTypes = parsePhraseExerciseTypes(cursor.getString(8)),
                exerciseData = parsePhraseExerciseData(cursor.getString(9)),
                cardExerciseData = parsePhraseCardExerciseData(cursor.getString(10)),
                linkedCardIds = cursor.getString(11)?.split(',')?.mapNotNull(String::toLongOrNull) ?: emptyList(),
                linkedHanzi = cursor.getString(12)?.split('、')?.filter(String::isNotBlank) ?: emptyList(),
            ))
        }
    }

    /** Bundled phrases are shared; user phrases belong only to their training dictionary. */
    fun getContextTrainingPhrases(
        setId: Long?,
        languageCode: String = AppLanguage.RUSSIAN.code,
        userTextsOnly: Boolean = false,
    ): List<DictionaryPhrase> = queryTrainingPhrases(setId, languageCode, userTextsOnly)

    /** User dictionary cards that do not belong to any bundled HSK dictionary. */
    fun getUserCardsOutsideHsk(): Set<Long> = readableDatabase.rawQuery("""
        SELECT DISTINCT e.card_id FROM card_set_entries e
        WHERE e.set_id IN (SELECT id FROM card_sets WHERE is_read_only=0 AND name!='Extra') AND NOT EXISTS (
            SELECT 1 FROM card_set_entries h WHERE h.card_id=e.card_id AND h.set_id IN (
                SELECT id FROM card_sets WHERE is_read_only=1
                  AND name IN ('HSK-1','HSK-2','HSK-3','HSK-4','HSK-5','HSK-6')))
    """.trimIndent(), null).use { c -> buildSet { while(c.moveToNext()) add(c.getLong(0)) } }

    internal fun isUserCardOutsideHsk(cardId: Long): Boolean = readableDatabase.rawQuery("""
        SELECT EXISTS(SELECT 1 FROM card_set_entries e WHERE e.card_id=? AND e.set_id IN (
            SELECT id FROM card_sets WHERE is_read_only=0 AND name!='Extra'))
        AND NOT EXISTS(SELECT 1 FROM card_set_entries e WHERE e.card_id=? AND e.set_id IN (
            SELECT id FROM card_sets WHERE is_read_only=1
              AND name IN ('HSK-1','HSK-2','HSK-3','HSK-4','HSK-5','HSK-6')))
    """.trimIndent(), arrayOf(cardId.toString(), cardId.toString())).use { it.moveToFirst() && it.getInt(0)!=0 }

    private fun queryTrainingPhrases(
        setId: Long?,
        languageCode: String,
        userTextsOnly: Boolean,
        linkedToSet: Boolean = false,
        maxCorrectStreakExclusive: Int? = null,
        includeWithoutFullAssembly: Boolean = false,
    ): List<DictionaryPhrase> {
        val arguments = mutableListOf<String>()
        val scopes = mutableListOf<String>()
        if (!userTextsOnly) scopes += "p.set_id IN (SELECT id FROM card_sets WHERE is_read_only = 1)"
        if (setId != null) {
            scopes += "(p.set_id = ? AND p.set_id IN (SELECT id FROM card_sets WHERE is_read_only = 0))"
            arguments += setId.toString()
        }
        if (scopes.isEmpty()) return emptyList()
        val conditions = mutableListOf("(${scopes.joinToString(" OR ")})")
        if (linkedToSet) {
            conditions += """p.id IN (
                SELECT linked.phrase_id FROM card_set_entries e
                JOIN dictionary_phrase_cards linked ON linked.card_id = e.card_id
                WHERE e.set_id = ?
            )""".trimIndent()
            arguments += checkNotNull(setId).toString()
        }
        if (!includeWithoutFullAssembly && maxCorrectStreakExclusive != null) {
            val belowThreshold = "COALESCE((SELECT correct_streak FROM phrase_learning_progress WHERE phrase_id = p.id), 0) < CAST(? AS INTEGER)"
            conditions += belowThreshold
            arguments += maxCorrectStreakExclusive.toString()
        }
        val phrases = queryPhrases(languageCode, conditions.joinToString(" AND "), arguments)
        if (!includeWithoutFullAssembly) return phrases
        val learned = getLearnedPhraseIds(phrases.map { it.id })
        return phrases.filter { it.id !in learned }
    }

    fun savePhrase(phrase: DictionaryPhrase, cardIds: List<Long>, translationLanguageCode: String = AppLanguage.RUSSIAN.code): Long {
        consolidationCache.revision++
        val db = writableDatabase
        db.beginTransaction()
        try {
            val values = valuesOf(
                "set_id" to phrase.setId, "text_key" to phrase.textKey, "phrase_number" to phrase.number,
                "content" to phrase.content, "pinyin" to phrase.pinyin, "translation" to phrase.translation,
                "construction" to phrase.construction, "exercise_types" to phrase.exerciseTypes.intersect(PHRASE_EXERCISE_TYPES).joinToString(",") { it.name },
                "exercise_data" to phrase.exerciseData.filterKeys { it in PHRASE_EXERCISE_TYPES }.let(::phraseExerciseDataJson).toString(),
                "card_exercise_data" to JSONObject().apply { phrase.cardExerciseData.forEach { (cardKey, data) -> put(cardKey, phraseExerciseDataJson(data.filterKeys { it in PHRASE_EXERCISE_TYPES })) } }.toString(),
            )
            val phraseId = if (phrase.id == 0L) db.insertOrThrow("dictionary_phrases", null, values) else {
                db.update("dictionary_phrases", values, "id = ?", arrayOf(phrase.id.toString()))
                phrase.id
            }
            db.delete("dictionary_phrase_cards", "phrase_id = ?", arrayOf(phraseId.toString()))
            db.insertWithOnConflict("phrase_translations", null, valuesOf("phrase_id" to phraseId, "language_code" to translationLanguageCode, "translation" to phrase.translation), SQLiteDatabase.CONFLICT_REPLACE)
            cardIds.distinct().forEachIndexed { index, cardId ->
                db.insertOrThrow("dictionary_phrase_cards", null, valuesOf(
                    "phrase_id" to phraseId, "card_id" to cardId, "position" to index,
                ))
            }
            db.setTransactionSuccessful()
            return phraseId
        } finally {
            db.endTransaction()
        }
    }

    fun deletePhrase(id: Long) {
        consolidationCache.revision++
        val db = writableDatabase
        db.beginTransaction()
        try {
            listOf("phrase_presentations", "phrase_answer_stats", "phrase_learning_progress", "phrase_order_progress").forEach { table ->
                db.delete(table, "phrase_id = ?", arrayOf(id.toString()))
            }
            db.delete("phrase_card_training_progress", "phrase_id = ?", arrayOf(id.toString()))
            db.delete("dictionary_phrase_cards", "phrase_id = ?", arrayOf(id.toString()))
            db.delete("phrase_translations", "phrase_id = ?", arrayOf(id.toString()))
            db.delete("dictionary_phrases", "id = ?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Enabled dictionaries in curriculum order. Legacy HSK/priority arguments are ignored. */
    @Suppress("UNUSED_PARAMETER")
    fun getTrainingCards(
        firstHskLevel: Int,
        languageCode: String = AppLanguage.RUSSIAN.code,
        learningUserSetId: Long? = null,
    ): List<HanziCard> {
        val ranks=curriculumCardRanks()
        return getCardsByIds(ranks.keys.toList(),languageCode).sortedWith(
            compareBy<HanziCard> { ranks[it.id] ?: Int.MAX_VALUE }
                .thenBy { hskFrequencyRanks[it.hanzi] ?: Int.MAX_VALUE }.thenBy { it.id })
    }

    /**
     * Cards needed for a one-off dictionary session.  New words are limited to
     * [setId]; due reviews and the existing common working stack stay shared.
     */
    fun getLocalTrainingCards(
        setId: Long,
        languageCode: String = AppLanguage.RUSSIAN.code,
    ): List<HanziCard> = readableDatabase.rawQuery("""
        SELECT DISTINCT c.id, c.hanzi, c.pinyin, COALESCE(NULLIF(ct.translation, ''), c.translation), c.note,
               COALESCE(p.correct_answers, 0), COALESCE(p.wrong_answers, 0)
        FROM cards c
        JOIN card_set_entries e ON e.card_id = c.id
        JOIN card_scheduler sch ON sch.card_id = c.id
        LEFT JOIN card_progress p ON p.card_id = c.id
        LEFT JOIN card_translations ct ON ct.card_id = c.id AND ct.language_code = ?
        WHERE e.set_id = ?
           OR sch.status = 'LEARNING'
           OR (sch.status = 'REVIEW_WAITING' AND sch.next_review_at <= ?)
        ORDER BY c.id
    """.trimIndent(), arrayOf(languageCode, setId.toString(), clock.nowMillis().toString())).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(HanziCard(
                id = cursor.getLong(0), hanzi = cursor.getString(1), pinyin = cursor.getString(2),
                translation = cursor.getString(3), note = cursor.getString(4),
                correctAnswers = cursor.getInt(5), wrongAnswers = cursor.getInt(6),
            ))
        }
    }

    /** Cards with at least one correct answer; used to unlock contextual exercises. */
    fun getCorrectlyAnsweredCardIds(): Set<Long> = readableDatabase.rawQuery(
        "SELECT card_id FROM card_progress WHERE correct_answers > 0",
        null,
    ).use { cursor -> buildSet { while (cursor.moveToNext()) add(cursor.getLong(0)) } }

    /** Familiar only after entering learning or review; exclusion never implies familiarity. */
    @Suppress("UNUSED_PARAMETER")
    fun getKnownPhraseCards(
        firstHskLevel: Int,
        activeCardIds: Set<Long>,
        languageCode: String = AppLanguage.RUSSIAN.code,
    ): List<HanziCard> {
        val activeClause = activeCardIds.takeIf { it.isNotEmpty() }?.joinToString(",") { "?" }
            ?.let { " OR c.id IN ($it)" }.orEmpty()
        val arguments = buildList {
            add(languageCode)
            activeCardIds.forEach { add(it.toString()) }
        }.toTypedArray()
        return readableDatabase.rawQuery("""
            SELECT DISTINCT c.id, c.hanzi, c.pinyin, COALESCE(NULLIF(ct.translation, ''), c.translation), c.note,
                   COALESCE(p.correct_answers, 0), COALESCE(p.wrong_answers, 0)
            FROM cards c
            LEFT JOIN card_progress p ON p.card_id = c.id
            LEFT JOIN card_translations ct ON ct.card_id = c.id AND ct.language_code = ?
            WHERE c.id IN (
                SELECT card_id FROM card_scheduler WHERE status != 'NEW' OR total_presentations > 0
            )$activeClause
            ORDER BY c.id
        """.trimIndent(), arguments).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(HanziCard(
                    id = cursor.getLong(0), hanzi = cursor.getString(1), pinyin = cursor.getString(2),
                    translation = cursor.getString(3), note = cursor.getString(4),
                    correctAnswers = cursor.getInt(5), wrongAnswers = cursor.getInt(6),
                ))
            }
        }
    }

    /** Same known-word gate as training; duplicate spellings share word-level availability. */
    fun getPhraseUnlockPlanner(
        setId: Long,
        firstHskLevel: Int,
        activeCardIds: Set<Long> = emptySet(),
        states: List<ScheduledCard> = getScheduledCards(setId),
    ): PhraseUnlockPlanner {
        val known = getKnownPhraseCards(firstHskLevel, activeCardIds).map { it.hanzi }
        val learned = readableDatabase.rawQuery("""
            SELECT DISTINCT c.hanzi FROM cards c
            LEFT JOIN card_scheduler sch ON sch.card_id = c.id
            WHERE sch.status = 'MASTERED' OR (sch.status = 'REVIEW_WAITING' AND sch.next_review_at > ?)
        """.trimIndent(), arrayOf(clock.nowMillis().toString())).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
        val newStates = states.filter { it.status == CardStatus.NEW }.associateBy { it.cardId }
        val candidates = getCards(setId).mapNotNull { card -> newStates[card.id]?.let {
            PhraseNewCard(card.id, card.hanzi, it.enqueuedAt)
        } }
        return PhraseUnlockPlanner(known, learned, candidates)
    }

    fun getLocalPhraseNewCardPriorities(
        setId: Long, firstHskLevel: Int, states: Collection<ScheduledCard>, activeCardIds: Set<Long>,
    ): Map<Long, Int> {
        // Bundled dictionaries/phrases and other user dictionaries do not influence this order.
        if (readableDatabase.rawQuery("SELECT is_read_only FROM card_sets WHERE id = ?", arrayOf(setId.toString()))
                .use { !it.moveToFirst() || it.getInt(0) != 0 }) return emptyMap()
        val phrases = getPhrases(setId)
        if (phrases.isEmpty()) return emptyMap()
        return getPhraseUnlockPlanner(setId, firstHskLevel, activeCardIds, states.toList()).priorities(phrases)
    }

    fun getPhrasePresentationCounts(): Map<Long, Int> = readableDatabase.rawQuery(
        "SELECT phrase_id, presentation_count FROM phrase_presentations", null,
    ).use { cursor -> buildMap { while (cursor.moveToNext()) put(cursor.getLong(0), cursor.getInt(1)) } }

    fun getPhraseLearningDetails(phraseId: Long): PhraseLearningDetails {
        val summary = readableDatabase.rawQuery("""
            SELECT COALESCE(presentation.presentation_count, 0), COALESCE(stats.correct, 0),
                   COALESCE(stats.errors, 0), COALESCE(learning_progress.correct_streak, 0),
                   COALESCE(order_progress.correct_streak, 0)
            FROM dictionary_phrases phrase
            LEFT JOIN phrase_presentations presentation ON presentation.phrase_id = phrase.id
            LEFT JOIN phrase_answer_stats stats ON stats.phrase_id = phrase.id
            LEFT JOIN phrase_learning_progress learning_progress ON learning_progress.phrase_id = phrase.id
            LEFT JOIN phrase_order_progress order_progress ON order_progress.phrase_id = phrase.id
            WHERE phrase.id = ?
        """.trimIndent(), arrayOf(phraseId.toString())).use { cursor ->
            if (cursor.moveToFirst()) List(5) { cursor.getInt(it) } else List(5) { 0 }
        }
        val progress = readableDatabase.rawQuery("""
            SELECT c.hanzi, progress.correct_streak, progress.exercise_count, progress.retry_exercise_type
            FROM phrase_card_training_progress progress
            JOIN cards c ON c.id = progress.card_id
            WHERE progress.phrase_id = ?
            ORDER BY c.hanzi
        """.trimIndent(), arrayOf(phraseId.toString())).use { cursor ->
            buildList { while (cursor.moveToNext()) add(PhraseCardTrainingDetails(
                cursor.getString(0), cursor.getInt(1), cursor.getInt(2),
                runCatching { ExerciseType.valueOf(cursor.getString(3)) }.getOrNull(),
            )) }
        }
        return PhraseLearningDetails(summary[0], summary[1], summary[2], summary[3], summary[4], progress)
    }

    fun recordPhrasePresentation(phraseId: Long) {
        if (phraseId == 0L) return
        val db = writableDatabase
        val now = clock.nowMillis()
        db.execSQL(
            "UPDATE phrase_presentations SET presentation_count = presentation_count + 1, last_presented_at = ? WHERE phrase_id = ?",
            arrayOf(now, phraseId),
        )
        db.execSQL(
            "INSERT OR IGNORE INTO phrase_presentations(phrase_id, presentation_count, last_presented_at) VALUES(?, 1, ?)",
            arrayOf(phraseId, now),
        )
    }

    fun recordPhraseAnswer(phraseId: Long, correct: Boolean) {
        if (phraseId == 0L) return
        val column = if (correct) "correct" else "errors"
        val db = writableDatabase
        db.execSQL(
            "INSERT INTO phrase_answer_stats(phrase_id, $column) VALUES(?, 1) " +
                "ON CONFLICT(phrase_id) DO UPDATE SET $column = $column + 1",
            arrayOf(phraseId),
        )
        db.execSQL(
            "INSERT INTO phrase_learning_progress(phrase_id, correct_streak) VALUES(?, ?) " +
                "ON CONFLICT(phrase_id) DO UPDATE SET correct_streak = excluded.correct_streak",
            arrayOf(phraseId, if (correct) getPhraseLearningStreak(phraseId) + 1 else 0),
        )
    }

    fun getPhraseWordCardIds(phrases: List<DictionaryPhrase>, vocabulary: PhraseVocabulary? = null): Map<Long, List<Long>> {
        if (phrases.isEmpty()) return emptyMap()
        val linked = getCardsByIds(phrases.flatMap { it.linkedCardIds }.distinct())
        fun loadKnown() = getKnownPhraseCards(getTrainingSettings()?.firstLearningHskLevel ?: 1, emptySet())
        var known: List<HanziCard>? = if (vocabulary == null) loadKnown() else null
        val segmenter = vocabulary ?: PhraseVocabulary(known.orEmpty().map { it.hanzi })
        val byId = linked.associateBy { it.id }
        val words = phrases.associate { it.id to phraseAssemblyWords(it, segmenter).orEmpty() }
        val needsFallback = phrases.any { phrase ->
            val linkedWords = phrase.linkedCardIds.mapNotNull(byId::get).map(::phraseMatchingWordKey).toSet()
            words.getValue(phrase.id).any { it !in linkedWords }
        }
        if (needsFallback && known == null) known = loadKnown()
        val neededWords = words.values.flatten().toSet()
        val relevantKnown = known.orEmpty().filter { phraseMatchingWordKey(it) in neededWords }
        val states = getScheduledCardsByIds((relevantKnown + linked.filter { phraseMatchingWordKey(it) in neededWords }).map { it.id })
        val resolver = PhraseWordResolver(segmenter, relevantKnown, linked,
            learnedMatchingWordIds(states, clock.nowMillis()))
        return phrases.associate { it.id to resolver.wordIds(it).orEmpty() }
    }

    /** A full assembly and all actual exercise words learned, not every technical link. */
    fun getLearnedPhraseIds(phraseIds: Collection<Long>, correctAnswersRequired: Int = 3): Set<Long> {
        val ids = phraseIds.distinct()
        if (ids.isEmpty()) return emptySet()
        val phrases = ids.chunked(800).flatMap { chunk ->
            queryPhrases(AppLanguage.RUSSIAN.code,
                "p.id IN (${chunk.joinToString(",") { "?" }}) AND EXISTS(SELECT 1 FROM phrase_order_progress op WHERE op.phrase_id=p.id AND op.full_assembly_correct=1)",
                chunk.map(Long::toString))
        }
        val wordIds = getPhraseWordCardIds(phrases)
        val states = getScheduledCardsByIds(wordIds.values.flatten().distinct())
        val now = clock.nowMillis()
        return phrases.filter { phraseWordsLearned(wordIds[it.id].orEmpty(), states, now) }.mapTo(mutableSetOf()) { it.id }
    }

    fun recordSentenceOrderAnswer(phraseId: Long, correct: Boolean, fullAssembly: Boolean = true, wordCount: Int = 2, usedLevel: Int? = null) {
        consolidationCache.revision++
        if (phraseId == 0L) return
        val level = usedLevel ?: readableDatabase.rawQuery("SELECT difficulty_level FROM phrase_order_progress WHERE phrase_id = ?",
            arrayOf(phraseId.toString())).use { if (it.moveToFirst()) it.getInt(0) else 0 }
        val nextStreak = if (correct) getSentenceOrderStreak(phraseId) + 1 else 0
        writableDatabase.execSQL(
            "INSERT INTO phrase_order_progress(phrase_id, correct_streak, full_assembly_correct, difficulty_level, full_assembly_last_success_at, last_assembly_result) VALUES(?, ?, ?, ?, ?, ?) " +
                "ON CONFLICT(phrase_id) DO UPDATE SET correct_streak = excluded.correct_streak, " +
                "difficulty_level = excluded.difficulty_level, " +
                "full_assembly_correct = CASE WHEN excluded.correct_streak = 0 THEN 0 " +
                "ELSE MAX(phrase_order_progress.full_assembly_correct, excluded.full_assembly_correct) END, " +
                "full_assembly_last_success_at = MAX(phrase_order_progress.full_assembly_last_success_at, excluded.full_assembly_last_success_at), " +
                "last_assembly_result = excluded.last_assembly_result",
            arrayOf<Any>(phraseId, nextStreak, if (correct && fullAssembly) 1 else 0,
                ru.kuzmin.hanzi.training.sentenceOrderLevelAfterAnswer(level, wordCount, correct, nextStreak),
                if (correct && fullAssembly) clock.nowMillis() else 0L, if (correct) 1 else 0),
        )
    }

    fun getSentenceOrderLevels(): Map<Long, Int> = readableDatabase.rawQuery(
        "SELECT phrase_id, difficulty_level FROM phrase_order_progress", null,
    ).use { cursor -> buildMap { while (cursor.moveToNext()) put(cursor.getLong(0), cursor.getInt(1)) } }

    fun recordSentenceTranslationAnswer(phraseId: Long, correct: Boolean): Long {
        val successAt = if (correct) clock.nowMillis() else 0L
        if (correct) writableDatabase.execSQL("INSERT INTO phrase_order_progress(phrase_id, translation_last_success_at) VALUES(?,?) " +
            "ON CONFLICT(phrase_id) DO UPDATE SET " +
            "translation_last_success_at=MAX(phrase_order_progress.translation_last_success_at,excluded.translation_last_success_at)",
            arrayOf<Any>(phraseId, successAt))
        return successAt
    }

    /** Normalize duplicates across dictionaries; one successful translation protects every copy. */
    fun getSentenceTranslationSuccessTimes(): Map<String, Long> = readableDatabase.rawQuery("""
        SELECT p.content, progress.translation_last_success_at FROM phrase_order_progress progress
        JOIN dictionary_phrases p ON p.id=progress.phrase_id WHERE progress.translation_last_success_at > 0
    """.trimIndent(), null).use { cursor ->
        buildMap { while (cursor.moveToNext()) {
            val key = phraseContentKey(cursor.getString(0))
            put(key, maxOf(get(key) ?: 0L, cursor.getLong(1)))
        } }
    }

    fun getFullAssemblyPhraseIds(): Set<Long> = readableDatabase.rawQuery(
        "SELECT phrase_id FROM phrase_order_progress WHERE full_assembly_correct = 1", null,
    ).use { cursor -> buildSet { while (cursor.moveToNext()) add(cursor.getLong(0)) } }

    /** Only whole words that were hidden receive credit; visible context is not an answer. */
    fun getSentenceOrderCreditedCardIds(phraseId: Long, missingWords: Set<String>): List<Long> {
        val linked = readableDatabase.rawQuery("""
            SELECT c.id, c.hanzi FROM dictionary_phrase_cards link
            JOIN cards c ON c.id = link.card_id WHERE link.phrase_id = ?
        """.trimIndent(), arrayOf(phraseId.toString())).use { cursor ->
            val suffix = Regex("\\d+$")
            buildList {
                while (cursor.moveToNext()) {
                    val word = cursor.getString(1).trim().replace(suffix, "")
                    if (word in missingWords) add(cursor.getLong(0) to word)
                }
            }.distinct()
        }
        val uncovered = missingWords - linked.map { it.second }.toSet()
        if (uncovered.isEmpty()) return linked.map { it.first }
        val text = readableDatabase.rawQuery("SELECT content FROM dictionary_phrases WHERE id=?",
            arrayOf(phraseId.toString())).use { if (it.moveToFirst()) it.getString(0) else "" }
        val actual = uncovered.filter { text.contains(it) }.toSet()
        if (actual.isEmpty()) return linked.map { it.first }
        val fallback = getKnownPhraseCards(getTrainingSettings()?.firstLearningHskLevel ?: 1, emptySet())
            .filter { phraseMatchingWordKey(it) in actual }.distinctBy(::phraseMatchingWordKey)
        return (linked.map { it.first } + fallback.map { it.id }).distinct()
    }

    /** Resolve actual task words, including distractors, without importing or enrolling anything. */
    fun getPhraseMatchingCards(phrase: DictionaryPhrase, words: List<String>, firstHskLevel: Int,
        activeIds: Set<Long>, languageCode: String): List<HanziCard> {
        val linked = getCardsByIds(phrase.linkedCardIds, languageCode)
        val known = getKnownPhraseCards(firstHskLevel, activeIds, languageCode)
        fun key(card: HanziCard) = card.hanzi.trim().replace(Regex("\\d+$"), "")
        val byWord = known.groupBy(::key)
        return words.distinct().flatMap { word ->
            val exact = linked.filter { key(it) == word }
            exact.ifEmpty { byWord[word].orEmpty() }.sortedBy { it.id !in activeIds }.take(1)
        }.distinctBy { it.id }.filter { it.translation.isNotBlank() }
    }

    fun getSentenceOrderStreaks(): Map<Long, Int> = readableDatabase.rawQuery(
        "SELECT phrase_id, correct_streak FROM phrase_order_progress", null,
    ).use { cursor -> buildMap { while (cursor.moveToNext()) put(cursor.getLong(0), cursor.getInt(1)) } }

    fun getPhraseTrainingProgress(setId: Long): Map<Pair<Long, Long>, PhraseTrainingProgress> = readableDatabase.rawQuery("""
        SELECT progress.card_id, progress.phrase_id, progress.correct_streak, progress.exercise_count,
               progress.retry_exercise_type, progress.last_failed_at
        FROM phrase_card_training_progress progress
        JOIN card_set_entries entry ON entry.card_id = progress.card_id
        WHERE entry.set_id = ?
    """.trimIndent(), arrayOf(setId.toString())).use { cursor ->
        buildMap {
            while (cursor.moveToNext()) {
                val cardId = cursor.getLong(0)
                val phraseId = cursor.getLong(1)
                put(cardId to phraseId, PhraseTrainingProgress(
                    cardId, phraseId, cursor.getInt(2), cursor.getInt(3),
                    runCatching { ExerciseType.valueOf(cursor.getString(4)) }.getOrNull(), cursor.getLong(5),
                ))
            }
        }
    }

    /**
     * Phrase-mode completion is a property of one transient training run.
     * Ordinary answer history and the scheduler are intentionally untouched.
     */
    fun clearPhraseTrainingProgress(setId: Long, phraseIds: Collection<Long>) {
        val ids = phraseIds.distinct()
        if (ids.isEmpty()) return
        val placeholders = ids.joinToString(",") { "?" }
        writableDatabase.execSQL("""
            DELETE FROM phrase_card_training_progress
            WHERE card_id IN (SELECT card_id FROM card_set_entries WHERE set_id = ?)
              AND phrase_id IN ($placeholders)
        """.trimIndent(), arrayOf(setId.toString()) + ids.map(Long::toString).toTypedArray())
    }

    /** Records one phrase-mode answer and retains the exact exercise after an error. */
    fun recordPhraseTrainingAnswer(cardId: Long, phraseId: Long, type: ExerciseType, correct: Boolean): PhraseTrainingProgress {
        val old = readableDatabase.rawQuery("""
            SELECT correct_streak, exercise_count FROM phrase_card_training_progress
            WHERE card_id = ? AND phrase_id = ?
        """.trimIndent(), arrayOf(cardId.toString(), phraseId.toString())).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) to cursor.getInt(1) else 0 to 0
        }
        val result = PhraseTrainingProgress(
            cardId = cardId,
            phraseId = phraseId,
            correctStreak = if (correct) old.first + 1 else 0,
            exerciseCount = old.second + 1,
            retryExerciseType = if (correct) null else type,
            lastFailedAt = if (correct) 0 else clock.nowMillis(),
        )
        writableDatabase.insertWithOnConflict("phrase_card_training_progress", null, valuesOf(
            "card_id" to result.cardId, "phrase_id" to result.phraseId,
            "correct_streak" to result.correctStreak, "exercise_count" to result.exerciseCount,
            "retry_exercise_type" to (result.retryExerciseType?.name ?: ""), "last_failed_at" to result.lastFailedAt,
        ), SQLiteDatabase.CONFLICT_REPLACE)
        return result
    }

    /** Only cards from [setId] which are linked to any available phrase are candidates. */
    fun getPhraseTrainingCards(setId: Long, languageCode: String = AppLanguage.RUSSIAN.code, userTextsOnly: Boolean = false): List<HanziCard> = readableDatabase.rawQuery("""
        SELECT DISTINCT c.id, c.hanzi, c.pinyin, COALESCE(NULLIF(ct.translation, ''), c.translation), c.note,
               COALESCE(p.correct_answers, 0), COALESCE(p.wrong_answers, 0)
        FROM cards c
        JOIN card_set_entries entry ON entry.card_id = c.id AND entry.set_id = ?
        JOIN dictionary_phrase_cards phrase_card ON phrase_card.card_id = c.id
        JOIN dictionary_phrases phrase ON phrase.id = phrase_card.phrase_id
        JOIN card_sets phrase_set ON phrase_set.id = phrase.set_id
        LEFT JOIN card_progress p ON p.card_id = c.id
        LEFT JOIN card_translations ct ON ct.card_id = c.id AND ct.language_code = ?
        WHERE (phrase_set.is_read_only = 1 OR phrase.set_id = ?)
          AND (CAST(? AS INTEGER) = 0 OR phrase_set.is_read_only = 0)
        ORDER BY c.id
    """.trimIndent(), arrayOf(setId.toString(), languageCode, setId.toString(), if (userTextsOnly) "1" else "0")).use { cursor ->
        buildList { while (cursor.moveToNext()) add(HanziCard(
            cursor.getLong(0), cursor.getString(1), cursor.getString(2), cursor.getString(3), cursor.getString(4),
            correctAnswers = cursor.getInt(5), wrongAnswers = cursor.getInt(6),
        )) }
    }

    fun getPhraseTrainingScheduledCards(setId: Long): List<ScheduledCard> = readableDatabase.rawQuery("""
        SELECT DISTINCT sch.card_id, sch.status, sch.repeat_level, sch.cycle_correct, sch.cycle_errors,
               sch.global_correct_streak, sch.review_interval_millis, sch.next_review_at,
               sch.successful_review_cycles, sch.total_presentations, sch.total_correct,
               sch.total_errors, sch.enqueued_at, sch.learning_origin, sch.review_first_pending, sch.clean_cycles, sch.consolidation_step
        FROM card_scheduler sch
        JOIN card_set_entries entry ON entry.card_id = sch.card_id AND entry.set_id = ?
        JOIN dictionary_phrase_cards phrase_card ON phrase_card.card_id = sch.card_id
        JOIN dictionary_phrases phrase ON phrase.id = phrase_card.phrase_id
        ORDER BY sch.card_id
    """.trimIndent(), arrayOf(setId.toString())).use { cursor ->
        buildList { while (cursor.moveToNext()) add(ScheduledCard(
            cardId = cursor.getLong(0), status = CardStatus.valueOf(cursor.getString(1)),
            repeatLevel = cursor.getInt(2), cycleCorrect = cursor.getInt(3), cycleErrors = cursor.getInt(4),
            globalCorrectStreak = cursor.getInt(5), reviewIntervalMillis = cursor.getLong(6), nextReviewAt = cursor.getLong(7),
            successfulReviewCycles = cursor.getInt(8), totalPresentations = cursor.getInt(9), totalCorrect = cursor.getInt(10),
            totalErrors = cursor.getInt(11), enqueuedAt = cursor.getLong(12), learningOrigin = LearningOrigin.valueOf(cursor.getString(13)), reviewFirstPending = cursor.getInt(14) != 0,
            cleanCycles = cursor.getInt(15), consolidationStep = cursor.getInt(16),
        )) }
    }

    /**
     * Returns cards which completed every phrase available in the current
     * phrase-training session.  Phrases excluded by its filters must not keep
     * a card in the temporary stack forever.
     */
    fun getCompletedPhraseTrainingCardIds(
        setId: Long,
        availablePhraseIds: Set<Long>,
        correctAnswersRequired: Int = 3,
    ): Set<Long> {
        if (availablePhraseIds.isEmpty()) return emptySet()
        val phrasePlaceholders = availablePhraseIds.joinToString(",") { "?" }
        return readableDatabase.rawQuery("""
        SELECT phrase_card.card_id
        FROM dictionary_phrases phrase
        JOIN dictionary_phrase_cards phrase_card ON phrase_card.phrase_id = phrase.id
        JOIN card_set_entries entry ON entry.card_id = phrase_card.card_id AND entry.set_id = ?
        LEFT JOIN phrase_learning_progress progress ON progress.phrase_id = phrase.id
        WHERE phrase.id IN ($phrasePlaceholders)
        GROUP BY phrase_card.card_id
        HAVING MIN(COALESCE(progress.correct_streak, 0)) >= ?
    """.trimIndent(), arrayOf(setId.toString()) + availablePhraseIds.map(Long::toString).toTypedArray() + correctAnswersRequired.coerceIn(1, 10).toString()).use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getLong(0)) }
        }
    }

    /** Shared bundled phrases and this dictionary's own user phrases, linked to its cards. */
    fun getPhraseTrainingPhrases(
        setId: Long,
        languageCode: String = AppLanguage.RUSSIAN.code,
        userTextsOnly: Boolean = false,
        maxCorrectStreakExclusive: Int? = null,
        includeWithoutFullAssembly: Boolean = false,
    ): List<DictionaryPhrase> = queryTrainingPhrases(
        setId, languageCode, userTextsOnly, linkedToSet = true,
        maxCorrectStreakExclusive = maxCorrectStreakExclusive,
        includeWithoutFullAssembly = includeWithoutFullAssembly,
    )

    private fun getSentenceOrderStreak(phraseId: Long): Int = readableDatabase.rawQuery(
        "SELECT correct_streak FROM phrase_order_progress WHERE phrase_id = ?", arrayOf(phraseId.toString()),
    ).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    private fun getPhraseLearningStreak(phraseId: Long): Int = readableDatabase.rawQuery(
        "SELECT correct_streak FROM phrase_learning_progress WHERE phrase_id = ?", arrayOf(phraseId.toString()),
    ).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /** Shared phrase streaks across every context exercise and training mode. */
    fun getPhraseLearningStreaks(): Map<Long, Int> = readableDatabase.rawQuery(
        "SELECT phrase_id, correct_streak FROM phrase_learning_progress", null,
    ).use { cursor -> buildMap { while (cursor.moveToNext()) put(cursor.getLong(0), cursor.getInt(1)) } }

    /**
     * Returns new cards from exactly one HSK level. A level becomes permanently
     * available after every card in the preceding level has completed its first
     * learning cycle; later scheduled reviews never close an already opened level.
     */
    @Suppress("UNUSED_PARAMETER")
    fun getNewCardIdsForCurrentHskLevel(firstHskLevel: Int): Set<Long> = curriculumNewCardIds()

    @Suppress("UNUSED_PARAMETER")
    fun getAvailableTrainingCardIds(firstHskLevel: Int, learningUserSetId: Long? = null): Set<Long> = curriculumAvailableCardIds()

    fun getCardsFromSameSet(cardId: Long, languageCode: String = AppLanguage.RUSSIAN.code): List<HanziCard> = readableDatabase.rawQuery("""
        SELECT c.id, c.hanzi, c.pinyin, COALESCE(NULLIF(ct.translation, ''), c.translation), c.note,
               COALESCE(p.correct_answers, 0), COALESCE(p.wrong_answers, 0)
        FROM cards c
        JOIN card_set_entries e ON e.card_id = c.id
        LEFT JOIN card_progress p ON p.card_id = c.id
        LEFT JOIN card_translations ct ON ct.card_id = c.id AND ct.language_code = ?
        WHERE e.set_id = (
            SELECT set_id FROM card_set_entries WHERE card_id = ? LIMIT 1
        )
        ORDER BY c.id
    """.trimIndent(), arrayOf(languageCode, cardId.toString())).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(HanziCard(
                id = cursor.getLong(0), hanzi = cursor.getString(1), pinyin = cursor.getString(2),
                translation = cursor.getString(3), note = cursor.getString(4),
                correctAnswers = cursor.getInt(5), wrongAnswers = cursor.getInt(6),
            ))
        }
    }

    fun createSet(name: String, description: String): Long {
        val sql=writableDatabase
        sql.beginTransaction()
        try {
            val id=sql.insertOrThrow("card_sets", null, valuesOf("name" to name.trim(), "description" to description.trim(), "created_at" to clock.nowMillis()))
            ensureStudyOrder(sql)
            sql.setTransactionSuccessful()
            return id
        } finally { sql.endTransaction() }
    }

    fun updateSetName(setId: Long, name: String) {
        writableDatabase.update(
            "card_sets",
            valuesOf("name" to name.trim()),
            "id = ?",
            arrayOf(setId.toString()),
        )
    }

    fun addCard(setId: Long, hanzi: String, pinyin: String, translation: String, note: String, partOfSpeech: String = ""): Long =
        addCard(writableDatabase, setId, hanzi, pinyin, translation, note, partOfSpeech)

    /**
     * Imports a list without duplicating cards. Hanzi + Pinyin is the stable
     * identity; existing translations stay unchanged unless a built-in correction is requested.
     */
    fun importCardsLinkingExisting(setId: Long, rows: Collection<Triple<String, String, String>>,
        correctTranslation: Boolean = false) = importCardListRows(setId,
            rows.map { CardListRow(it.first, it.second, it.third) }, correctTranslation)

    fun exportCardListCsv(setId: Long): String = CardListCsv.encode(getCards(setId, AppLanguage.RUSSIAN.code).map {
        CardListRow(it.hanzi, it.pinyin, it.translation, it.note, it.partOfSpeech,
            getCardTranslation(it.id, AppLanguage.ENGLISH.code).orEmpty())
    })

    /** Export exactly the visible IDs, in display order, using import-compatible Russian data. */
    fun exportCardListCsv(cardIds: List<Long>): String {
        val cards = getCardsByIds(cardIds, AppLanguage.RUSSIAN.code).associateBy { it.id }
        val english = cardIds.distinct().chunked(900).flatMap { ids ->
            readableDatabase.rawQuery("SELECT card_id,translation FROM card_translations WHERE language_code=? AND card_id IN (${ids.joinToString(",") { "?" }})",
                (listOf(AppLanguage.ENGLISH.code) + ids.map(Long::toString)).toTypedArray()).use { c ->
                buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) }
            }
        }.toMap()
        return CardListCsv.encode(cardIds.mapNotNull(cards::get).map {
            CardListRow(it.hanzi, it.pinyin, it.translation, it.note, it.partOfSpeech, english[it.id].orEmpty())
        })
    }

    fun getLinkedPhraseCounts(cardIds: Collection<Long>): Map<Long, Int> = cardIds.distinct().chunked(900).flatMap { ids ->
        readableDatabase.rawQuery("SELECT card_id,COUNT(DISTINCT phrase_id) FROM dictionary_phrase_cards WHERE card_id IN (${ids.joinToString(",") { "?" }}) GROUP BY card_id",
            ids.map(Long::toString).toTypedArray()).use { c -> buildList {
                while (c.moveToNext()) add(c.getLong(0) to c.getInt(1))
            } }
    }.toMap()

    fun importCardListRows(setId: Long, rows: Collection<CardListRow>, correctTranslation: Boolean = false) {
        consolidationCache.revision++
        require(rows.all { it.hanzi.isNotBlank() && it.pinyin.isNotBlank() && it.translation.isNotBlank() }) {
            "Заполните слово, пиньинь и перевод."
        }
        val db = writableDatabase
        db.beginTransaction()
        try {
            rows.forEach { row ->
                val hanzi = row.hanzi
                val pinyin = compactCardPinyin(row.pinyin)
                val translation = row.translation
                val existingId = findImportCardId(db, hanzi, pinyin)
                if (existingId != null) {
                    db.insertWithOnConflict(
                        "card_set_entries", null, valuesOf("set_id" to setId, "card_id" to existingId),
                        SQLiteDatabase.CONFLICT_IGNORE,
                    )
                    val existing = getCardsByIds(listOf(existingId)).single()
                    val correctedPinyin = if (compactCardPinyin(existing.pinyin).equals(pinyin, ignoreCase = true)) compactCardPinyin(existing.pinyin) else pinyin
                    if (existing.isSystem) {
                        if (correctTranslation && (existing.translation != translation.trim() || existing.pinyin != correctedPinyin)) {
                            val corrected = existing.copy(pinyin = correctedPinyin, translation = translation.trim())
                            updateSystemCard(setId, corrected,
                                getCardTranslation(existingId, AppLanguage.ENGLISH.code).orEmpty())
                            addPhraseExerciseReadingAlias(db, existingId, corrected)
                        }
                    } else if (existing.pinyin != correctedPinyin || correctTranslation && existing.translation != translation.trim()) {
                        val corrected = existing.copy(pinyin = correctedPinyin,
                            translation = if (correctTranslation) translation.trim() else existing.translation)
                        updateCard(corrected)
                        addPhraseExerciseReadingAlias(db, existingId, corrected)
                    }
                } else {
                    val id = addCard(db, setId, hanzi, pinyin, translation, row.note, row.partOfSpeech)
                    if (row.translationEnglish.isNotBlank()) saveCardTranslation(id, AppLanguage.ENGLISH.code, row.translationEnglish)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun addCard(db: SQLiteDatabase, setId: Long, hanzi: String, pinyin: String, translation: String, note: String, partOfSpeech: String = "", isSystem: Boolean = false): Long {
        val cardId = db.insert("cards", null, valuesOf(
            "hanzi" to hanzi.trim(), "pinyin" to pinyin.trim(), "translation" to translation.trim(), "note" to note.trim(),
            "part_of_speech" to partOfSpeech.trim(),
            "is_system" to if (isSystem) 1 else 0,
        ))
        db.insert("card_translations", null, valuesOf(
            "card_id" to cardId,
            "language_code" to AppLanguage.RUSSIAN.code,
            "translation" to translation.trim(),
        ))
        db.insert("card_set_entries", null, valuesOf("set_id" to setId, "card_id" to cardId))
        db.insert("card_scheduler", null, valuesOf("card_id" to cardId))
        return cardId
    }

    fun updateCard(card: HanziCard) {
        consolidationCache.revision++
        if (card.isSystem) return
        val updated = writableDatabase.update("cards", valuesOf(
            "hanzi" to card.hanzi.trim(), "pinyin" to card.pinyin.trim(),
            "translation" to card.translation.trim(), "note" to card.note.trim(),
            "part_of_speech" to card.partOfSpeech.trim(),
        ), "id = ? AND is_system = 0", arrayOf(card.id.toString()))
        if (updated > 0) saveCardTranslation(card.id, AppLanguage.RUSSIAN.code, card.translation)
    }

    /** Explicit, owner-scoped correction; ordinary updateCard never edits built-in cards. */
    fun updateSystemCard(setId: Long, card: HanziCard, englishTranslation: String) {
        consolidationCache.revision++
        val db = writableDatabase
        db.beginTransaction()
        try {
            val allowed = db.rawQuery("""
                SELECT 1 FROM cards c JOIN card_set_entries e ON e.card_id = c.id
                WHERE c.id = ? AND e.set_id = ? AND c.is_system = 1
            """.trimIndent(), arrayOf(card.id.toString(), setId.toString())).use { it.moveToFirst() }
            require(allowed) { "Встроенная карточка не найдена в выбранном словаре." }
            require(card.hanzi.isNotBlank() && card.pinyin.isNotBlank() && card.translation.isNotBlank()) {
                "Заполните слово, пиньинь и перевод."
            }
            val previous = checkNotNull(systemCardData(db, card.id))
            if (card.hanzi.trim() != previous.getString("hanzi") ||
                normalizedPinyinKey(card.pinyin) != normalizedPinyinKey(previous.getString("pinyin"))) {
                val duplicate = findCardIdByKey(db, card.hanzi, card.pinyin)
                require(duplicate == null || duplicate == card.id) { "Карточка с таким словом и пиньинем уже существует." }
            }
            val corrected = JSONObject().apply {
                put("hanzi", card.hanzi.trim()); put("pinyin", card.pinyin.trim())
                put("translation", card.translation.trim()); put("translation_en", englishTranslation.trim())
                put("note", card.note.trim()); put("part_of_speech", card.partOfSpeech.trim())
            }
            db.insertWithOnConflict("system_card_corrections", null, valuesOf(
                "card_id" to card.id, "original_hanzi" to previous.getString("hanzi"),
                "original_pinyin" to previous.getString("pinyin"), "original_data" to previous.toString(),
                "corrected_data" to corrected.toString(),
            ), SQLiteDatabase.CONFLICT_IGNORE)
            db.update("system_card_corrections", valuesOf("corrected_data" to corrected.toString()), "card_id = ?", arrayOf(card.id.toString()))
            writeSystemCardData(db, card.id, corrected)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun systemCardData(db: SQLiteDatabase, cardId: Long): JSONObject? = db.rawQuery("""
        SELECT c.hanzi, c.pinyin, COALESCE(ru.translation, c.translation), c.note, c.part_of_speech,
               COALESCE(en.translation, '')
        FROM cards c
        LEFT JOIN card_translations ru ON ru.card_id = c.id AND ru.language_code = 'ru'
        LEFT JOIN card_translations en ON en.card_id = c.id AND en.language_code = 'en'
        WHERE c.id = ? AND c.is_system = 1
    """.trimIndent(), arrayOf(cardId.toString())).use { cursor ->
        if (!cursor.moveToFirst()) null else JSONObject().apply {
            listOf("hanzi", "pinyin", "translation", "note", "part_of_speech", "translation_en")
                .forEachIndexed { index, key -> put(key, cursor.getString(index)) }
        }
    }

    private fun writeSystemCardData(db: SQLiteDatabase, cardId: Long, data: JSONObject) {
        require(listOf("hanzi", "pinyin", "translation").all { data.getString(it).isNotBlank() }) { "Некорректные данные исправленной карточки." }
        db.update("cards", valuesOf(
            "hanzi" to data.getString("hanzi"), "pinyin" to data.getString("pinyin"),
            "translation" to data.getString("translation"), "note" to data.optString("note"),
            "part_of_speech" to data.optString("part_of_speech"),
        ), "id = ? AND is_system = 1", arrayOf(cardId.toString()))
        for ((language, translation) in listOf("ru" to data.getString("translation"), "en" to data.optString("translation_en"))) {
            if (translation.isBlank()) db.delete("card_translations", "card_id = ? AND language_code = ?", arrayOf(cardId.toString(), language))
            else db.insertWithOnConflict("card_translations", null, valuesOf(
                "card_id" to cardId, "language_code" to language, "translation" to translation,
            ), SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    private fun restoreSystemCardOriginals(db: SQLiteDatabase) {
        db.rawQuery("SELECT card_id, original_data FROM system_card_corrections", null).use { cursor ->
            while (cursor.moveToNext()) writeSystemCardData(db, cursor.getLong(0), JSONObject(cursor.getString(1)))
        }
    }

    private fun refreshSystemCardOriginals(db: SQLiteDatabase) {
        db.rawQuery("SELECT card_id FROM system_card_corrections", null).use { cursor ->
            while (cursor.moveToNext()) {
                val cardId = cursor.getLong(0)
                val original = systemCardData(db, cardId) ?: continue
                db.update("system_card_corrections", valuesOf(
                    "original_hanzi" to original.getString("hanzi"), "original_pinyin" to original.getString("pinyin"),
                    "original_data" to original.toString(),
                ), "card_id = ?", arrayOf(cardId.toString()))
            }
        }
    }

    private fun applySystemCardCorrections(db: SQLiteDatabase) {
        db.rawQuery("SELECT card_id, corrected_data FROM system_card_corrections", null).use { cursor ->
            while (cursor.moveToNext()) writeSystemCardData(db, cursor.getLong(0), JSONObject(cursor.getString(1)))
        }
    }

    fun getApplicationLanguage(): AppLanguage = readableDatabase.rawQuery(
        "SELECT value FROM application_settings WHERE key = 'ui_language'",
        null,
    ).use { cursor ->
        if (cursor.moveToFirst()) AppLanguage.fromCode(cursor.getString(0)) else AppLanguage.RUSSIAN
    }

    fun setApplicationLanguage(language: AppLanguage) {
        writableDatabase.insertWithOnConflict(
            "application_settings", null,
            valuesOf("key" to "ui_language", "value" to language.code),
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    /** One editable dictionary may be selected as the next-card priority source. */
    fun getLearningUserSetId(): Long? {
        val setId = readableDatabase.rawQuery("""
        SELECT s.id
        FROM application_settings a
        JOIN card_sets s ON s.id = CAST(a.value AS INTEGER)
        WHERE a.key = 'learning_user_set_id' AND s.is_read_only = 0 AND s.name != 'Extra'
        """.trimIndent(), null).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null } ?: return null
        val hasNewCards = readableDatabase.rawQuery("""
            SELECT 1
            FROM card_set_entries e
            LEFT JOIN card_scheduler sch ON sch.card_id = e.card_id
            WHERE e.set_id = ? AND (sch.card_id IS NULL OR (sch.status = 'NEW' AND sch.total_presentations = 0 AND sch.enqueued_at = 0 AND sch.learning_origin = 'NONE'))
            LIMIT 1
        """.trimIndent(), arrayOf(setId.toString())).use { it.moveToFirst() }
        if (hasNewCards) return setId

        // The priority has fulfilled its one purpose: every selected card is
        // now in learning or waiting for review. Restore normal HSK intake.
        writableDatabase.delete("application_settings", "key = 'learning_user_set_id'", null)
        return null
    }

    fun setLearningUserSetId(setId: Long?) {
        val db = writableDatabase
        if (setId == null) {
            db.delete("application_settings", "key = 'learning_user_set_id'", null)
            return
        }
        val isEditable = db.rawQuery(
            """
            SELECT 1
            FROM card_sets s
            WHERE s.id = ? AND s.is_read_only = 0 AND s.name != 'Extra'
              AND EXISTS (
                  SELECT 1
                  FROM card_set_entries e
                  LEFT JOIN card_scheduler sch ON sch.card_id = e.card_id
                  WHERE e.set_id = s.id AND (sch.card_id IS NULL OR (sch.status = 'NEW' AND sch.total_presentations = 0 AND sch.enqueued_at = 0 AND sch.learning_origin = 'NONE'))
              )
            """.trimIndent(),
            arrayOf(setId.toString()),
        ).use { it.moveToFirst() }
        require(isEditable) { "Можно включить только пользовательский словарь с ещё не введёнными в обучение словами." }
        db.insertWithOnConflict(
            "application_settings", null,
            valuesOf("key" to "learning_user_set_id", "value" to setId.toString()),
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    /** Stores an additional display translation without touching card progress or other languages. */
    fun saveCardTranslation(cardId: Long, languageCode: String, translation: String) {
        if (translation.isBlank()) {
            writableDatabase.delete(
                "card_translations",
                "card_id = ? AND language_code = ?",
                arrayOf(cardId.toString(), languageCode),
            )
            return
        }
        writableDatabase.insertWithOnConflict(
            "card_translations", null,
            valuesOf("card_id" to cardId, "language_code" to languageCode, "translation" to translation.trim()),
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun getCardTranslation(cardId: Long, languageCode: String): String? = readableDatabase.rawQuery(
        "SELECT translation FROM card_translations WHERE card_id = ? AND language_code = ?",
        arrayOf(cardId.toString(), languageCode),
    ).use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }

    fun deleteCard(setId: Long, cardId: Long) {
        consolidationCache.revision++
        val db = writableDatabase
        db.beginTransaction()
        try {
            // A bundled card is never deleted from the database. Removing it
            // from an editable dictionary only removes that dictionary link.
            db.delete("card_set_entries", "set_id = ? AND card_id = ?", arrayOf(setId.toString(), cardId.toString()))
            deleteOrphanUserCards(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun findCardsByHanzi(hanzi: String): List<HanziCard> = readableDatabase.rawQuery("""
        SELECT c.id, c.hanzi, c.pinyin, c.translation, c.note, c.part_of_speech, c.is_system,
               COALESCE(p.correct_answers, 0), COALESCE(p.wrong_answers, 0)
        FROM cards c LEFT JOIN card_progress p ON p.card_id = c.id
        WHERE c.hanzi = ?
        ORDER BY c.is_system DESC, c.id
    """.trimIndent(), arrayOf(hanzi.trim())).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(HanziCard(
                id = cursor.getLong(0), hanzi = cursor.getString(1), pinyin = cursor.getString(2),
                translation = cursor.getString(3), note = cursor.getString(4), partOfSpeech = cursor.getString(5), isSystem = cursor.getInt(6) != 0,
                correctAnswers = cursor.getInt(7), wrongAnswers = cursor.getInt(8),
            ))
        }
    }

    fun linkExistingCard(setId: Long, cardId: Long) {
        writableDatabase.insertWithOnConflict("card_set_entries", null, valuesOf("set_id" to setId, "card_id" to cardId), SQLiteDatabase.CONFLICT_IGNORE)
    }

    /** Text imports link every known card, preferring bundled cards on a tie. */
    fun getTextImportCards(): List<HanziCard> = readableDatabase.rawQuery("""
        SELECT DISTINCT c.id, c.hanzi, c.pinyin, c.translation, c.note, c.part_of_speech, c.is_system
        FROM cards c
        JOIN card_set_entries e ON e.card_id = c.id
        JOIN card_sets s ON s.id = e.set_id
        ORDER BY c.is_system DESC, LENGTH(c.hanzi) DESC, c.id
    """.trimIndent(), null).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(HanziCard(
                id = cursor.getLong(0), hanzi = cursor.getString(1), pinyin = cursor.getString(2),
                translation = cursor.getString(3), note = cursor.getString(4), partOfSpeech = cursor.getString(5),
                isSystem = cursor.getInt(6) != 0,
            ))
        }
    }

    /** Links existing cards without copying their text or creating duplicates. */
    fun linkExistingCards(setId: Long, cardIds: Collection<Long>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            cardIds.distinct().forEach { cardId ->
                db.insertWithOnConflict(
                    "card_set_entries", null,
                    valuesOf("set_id" to setId, "card_id" to cardId),
                    SQLiteDatabase.CONFLICT_IGNORE,
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Adds recognised words and complete sentences from a text to one personal
     * dictionary.  Text-imported phrases deliberately have no translation and
     * only participate in the sentence-order exercise.
     */
    fun importRecognizedText(
        setId: Long,
        cardIds: Collection<Long>,
        phrases: Collection<ImportedTextPhrase>,
    ): Int {
        consolidationCache.revision++
        val db = writableDatabase
        db.beginTransaction()
        try {
            cardIds.distinct().forEach { cardId ->
                db.insertWithOnConflict(
                    "card_set_entries", null,
                    valuesOf("set_id" to setId, "card_id" to cardId),
                    SQLiteDatabase.CONFLICT_IGNORE,
                )
            }
            var createdPhrases = 0
            val existing = uniquePhrasesByContent(getPhrases(setId))
                .associateBy { phraseContentKey(it.content) }.toMutableMap()
            phrases.forEach { phrase ->
                val key = phraseContentKey(phrase.content)
                val old = existing[key]
                // Match prepared imports as well as text imports; punctuation is not identity.
                val phraseId = old?.id ?: db.insertWithOnConflict(
                    "dictionary_phrases", null,
                    valuesOf(
                        "set_id" to setId,
                        "text_key" to "text-import:${phrase.content}",
                        "phrase_number" to 1,
                        "content" to phrase.content,
                        "pinyin" to phrase.pinyin,
                        "translation" to "",
                        "construction" to "",
                        "exercise_types" to ExerciseType.SENTENCE_ORDER.name,
                        "exercise_data" to "",
                        "card_exercise_data" to "",
                    ),
                    SQLiteDatabase.CONFLICT_IGNORE,
                )
                if (phraseId != -1L) {
                    val linkedIds = (old?.linkedCardIds.orEmpty() + phrase.cardIds).distinct()
                    linkedIds.forEachIndexed { position, cardId ->
                        db.insertWithOnConflict(
                            "dictionary_phrase_cards", null,
                            valuesOf("phrase_id" to phraseId, "card_id" to cardId, "position" to position),
                            SQLiteDatabase.CONFLICT_IGNORE,
                        )
                    }
                    existing[key] = old?.copy(linkedCardIds = linkedIds) ?: DictionaryPhrase(
                        id = phraseId, setId = setId, textKey = "text-import:${phrase.content}", number = 1,
                        content = phrase.content, pinyin = phrase.pinyin, translation = "", construction = "",
                        exerciseTypes = setOf(ExerciseType.SENTENCE_ORDER), linkedCardIds = linkedIds,
                    )
                    if (old == null) createdPhrases++
                }
            }
            db.setTransactionSuccessful()
            return createdPhrases
        } finally {
            db.endTransaction()
        }
    }

    /** Merge by content inside the owner dictionary, keeping IDs and all learning history. */
    fun importPreparedPhrases(
        setId: Long, phrases: List<DictionaryPhrase>, languageCode: String,
        newWords: List<HanziCard> = emptyList(),
        wordReadings: Map<Long, String> = emptyMap(),
    ): PhraseImportResult {
        consolidationCache.revision++
        val db = writableDatabase
        db.beginTransaction()
        try {
            require(getSets().any { it.id == setId && !it.isReadOnly }) { "Импорт разрешён только в пользовательский словарь." }
            val existing = uniquePhrasesByContent(getPhrases(setId, languageCode))
                .associateBy { phraseContentKey(it.content) }.toMutableMap()
            val temporaryIds = phrases.flatMap { it.linkedCardIds }.filter { it < 0 }.toSet()
            val resolvedIds = mutableMapOf<Long, Long>()
            var wordsAdded = 0
            if (temporaryIds.isNotEmpty()) {
                // Recheck the live catalogue: the same preview may be imported twice, or
                // another dictionary may have created a word after preview generation.
                val byKey = getTextImportCards().groupBy(::phraseImportIdentity)
                    .mapValues { (_, cards) -> cards.firstOrNull { it.isSystem } ?: cards.first() }
                    .toMutableMap()
                for (word in newWords.filter { it.id in temporaryIds }) {
                    require(word.hanzi.isNotBlank() && word.pinyin.isNotBlank() && word.translation.isNotBlank()) {
                        "Для нового слова нужны иероглифы, пиньинь и перевод."
                    }
                    val key = phraseImportIdentity(word)
                    val existingWord = byKey[key]
                    val id = existingWord?.id ?: addCard(db, setId, word.hanzi, compactCardPinyin(word.pinyin), word.translation, "").also { createdId ->
                        check(createdId > 0) { "Не удалось добавить слово «${word.hanzi}»." }
                        if (languageCode != AppLanguage.RUSSIAN.code) {
                            db.delete("card_translations", "card_id = ? AND language_code = ?", arrayOf(createdId.toString(), AppLanguage.RUSSIAN.code))
                            saveCardTranslation(createdId, languageCode, word.translation)
                        }
                        byKey[key] = word.copy(id = createdId)
                        wordsAdded++
                    }
                    resolvedIds[word.id] = id
                    if (existingWord != null && !existingWord.isSystem) {
                        val corrected = existingWord.copy(pinyin = compactCardPinyin(word.pinyin))
                        db.update("cards", valuesOf("pinyin" to corrected.pinyin), "id=?", arrayOf(id.toString()))
                        addPhraseExerciseReadingAlias(db, id, corrected)
                    }
                }
                require(temporaryIds.all { it in resolvedIds }) { "Не хватает данных новых слов. Повторите проверку JSON." }
            }
            for ((id, incoming) in wordReadings) {
                val card = getCardsByIds(listOf(id)).singleOrNull() ?: continue
                require(cardReadingKey(card.pinyin) == cardReadingKey(incoming)) { "Чтение слова изменилось. Повторите проверку JSON." }
                if (!card.isSystem) {
                    val corrected = card.copy(pinyin = compactCardPinyin(incoming))
                    db.update("cards", valuesOf("pinyin" to corrected.pinyin), "id=?", arrayOf(id.toString()))
                    addPhraseExerciseReadingAlias(db, id, corrected)
                }
            }
            var added = 0
            var updated = 0
            for (incoming in phrases) {
                require(incoming.setId == setId) { "Фраза принадлежит другому словарю." }
                val old = existing[phraseContentKey(incoming.content)]
                val mergedCardData = old?.cardExerciseData.orEmpty().toMutableMap()
                incoming.cardExerciseData.forEach { (key, data) ->
                    mergedCardData[key] = mergedCardData[key].orEmpty() + data
                }
                val merged = incoming.copy(
                    id = old?.id ?: 0,
                    textKey = old?.textKey ?: incoming.textKey,
                    number = old?.number ?: incoming.number,
                    construction = incoming.construction.ifBlank { old?.construction.orEmpty() },
                    exerciseTypes = old?.exerciseTypes.orEmpty() + incoming.exerciseTypes,
                    exerciseData = old?.exerciseData.orEmpty() + incoming.exerciseData,
                    cardExerciseData = mergedCardData,
                    linkedCardIds = (old?.linkedCardIds.orEmpty() + incoming.linkedCardIds.map { id ->
                        if (id < 0) resolvedIds.getValue(id) else id
                    }).distinct(),
                )
                linkExistingCards(setId, merged.linkedCardIds)
                val id = savePhrase(merged, merged.linkedCardIds, languageCode)
                existing[phraseContentKey(incoming.content)] = merged.copy(id = id)
                if (old == null) added++ else updated++
            }
            getCardsByIds((wordReadings.keys + resolvedIds.values).toList()).forEach { addPhraseExerciseReadingAlias(db, it.id, it) }
            db.setTransactionSuccessful()
            return PhraseImportResult(added, updated, wordsAdded)
        } finally {
            db.endTransaction()
        }
    }

    fun replaceCardInSet(setId: Long, oldCardId: Long, newCardId: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.insertWithOnConflict("card_set_entries", null, valuesOf("set_id" to setId, "card_id" to newCardId), SQLiteDatabase.CONFLICT_IGNORE)
            db.delete("card_set_entries", "set_id = ? AND card_id = ?", arrayOf(setId.toString(), oldCardId.toString()))
            deleteOrphanUserCards(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deleteSet(setId: Long) {
        consolidationCache.revision++
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("application_settings", "key = 'learning_user_set_id' AND value = ?", arrayOf(setId.toString()))
            db.delete("card_sets", "id = ? AND is_read_only = 0", arrayOf(setId.toString()))
            deleteOrphanUserCards(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun deleteOrphanUserCards(db: SQLiteDatabase) {
        db.execSQL("DELETE FROM cards WHERE is_system = 0 AND id NOT IN (SELECT card_id FROM card_set_entries)")
        purgeDanglingCardData(db)
    }

    /**
     * Foreign-key cascades were not enabled on some older installations.  A
     * deleted user card could consequently leave its statistics and exercise
     * history behind even though the card itself was gone.  Besides keeping
     * the database consistent, this prevents unreachable rows from entering a
     * progress export.
     */
    private fun purgeDanglingCardData(db: SQLiteDatabase) {
        val missingCard = "NOT EXISTS (SELECT 1 FROM cards c WHERE c.id = card_id)"
        listOf(
            "card_set_entries",
            "card_progress",
            "card_scheduler",
            "training_answers",
            "card_translations",
            "learning_events",
            "dictionary_phrase_cards",
            "phrase_card_training_progress",
            "successful_review_events",
            "system_card_corrections",
        ).forEach { table -> db.delete(table, missingCard, null) }
        val hasTimers = db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='card_timer_history'",null).use { it.moveToFirst() }
        if(hasTimers) db.delete("card_timer_history",missingCard,null)
    }

    /** Scheduler state is intentionally separate from the card content and UI. */
    fun getScheduledCards(setId: Long): List<ScheduledCard> = readableDatabase.rawQuery("""
        SELECT s.card_id, s.status, s.repeat_level, s.cycle_correct, s.cycle_errors,
               s.global_correct_streak, s.review_interval_millis, s.next_review_at,
               s.successful_review_cycles, s.total_presentations, s.total_correct,
               s.total_errors, s.enqueued_at, s.learning_origin, s.review_first_pending, s.clean_cycles, s.consolidation_step
        FROM card_scheduler s
        JOIN card_set_entries e ON e.card_id = s.card_id
        WHERE e.set_id = ?
    """.trimIndent(), arrayOf(setId.toString())).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(ScheduledCard(
                cardId = cursor.getLong(0), status = CardStatus.valueOf(cursor.getString(1)),
                repeatLevel = cursor.getInt(2), cycleCorrect = cursor.getInt(3), cycleErrors = cursor.getInt(4),
                globalCorrectStreak = cursor.getInt(5), reviewIntervalMillis = cursor.getLong(6),
                nextReviewAt = cursor.getLong(7), successfulReviewCycles = cursor.getInt(8),
                totalPresentations = cursor.getInt(9), totalCorrect = cursor.getInt(10),
                totalErrors = cursor.getInt(11), enqueuedAt = cursor.getLong(12),
                learningOrigin = LearningOrigin.valueOf(cursor.getString(13)), reviewFirstPending = cursor.getInt(14) != 0,
                cleanCycles = cursor.getInt(15), consolidationStep = cursor.getInt(16),
            ))
        }
    }

    /** Scheduler state for an arbitrary phrase's linked cards, across dictionaries. */
    fun getScheduledCardsByIds(cardIds: Collection<Long>): List<ScheduledCard> {
        if (cardIds.isEmpty()) return emptyList()
        val ids = cardIds.distinct()
        if(ids.size>900) return ids.chunked(900).flatMap { getScheduledCardsByIds(it) }
        val placeholders = ids.joinToString(",") { "?" }
        return readableDatabase.rawQuery("""
            SELECT s.card_id, s.status, s.repeat_level, s.cycle_correct, s.cycle_errors,
                   s.global_correct_streak, s.review_interval_millis, s.next_review_at,
                   s.successful_review_cycles, s.total_presentations, s.total_correct,
                   s.total_errors, s.enqueued_at, s.learning_origin, s.review_first_pending, s.clean_cycles, s.consolidation_step
            FROM card_scheduler s
            WHERE s.card_id IN ($placeholders)
        """.trimIndent(), ids.map(Long::toString).toTypedArray()).use { cursor ->
            buildList { while (cursor.moveToNext()) add(ScheduledCard(
                cardId = cursor.getLong(0), status = CardStatus.valueOf(cursor.getString(1)),
                repeatLevel = cursor.getInt(2), cycleCorrect = cursor.getInt(3), cycleErrors = cursor.getInt(4),
                globalCorrectStreak = cursor.getInt(5), reviewIntervalMillis = cursor.getLong(6), nextReviewAt = cursor.getLong(7),
                successfulReviewCycles = cursor.getInt(8), totalPresentations = cursor.getInt(9), totalCorrect = cursor.getInt(10),
                totalErrors = cursor.getInt(11), enqueuedAt = cursor.getLong(12), learningOrigin = LearningOrigin.valueOf(cursor.getString(13)), reviewFirstPending = cursor.getInt(14) != 0,
                cleanCycles = cursor.getInt(15), consolidationStep = cursor.getInt(16),
            )) }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun getScheduledTrainingCards(firstHskLevel: Int, learningUserSetId: Long? = null): List<ScheduledCard> =
        getScheduledCardsByIds(curriculumAvailableCardIds())

    /** Scheduler states available to a transient dictionary-specific stack. */
    fun getLocalScheduledTrainingCards(setId: Long, includeLearned: Boolean = false): List<ScheduledCard> = readableDatabase.rawQuery("""
        SELECT DISTINCT sch.card_id, sch.status, sch.repeat_level, sch.cycle_correct, sch.cycle_errors,
               sch.global_correct_streak, sch.review_interval_millis, sch.next_review_at,
               sch.successful_review_cycles, sch.total_presentations, sch.total_correct,
               sch.total_errors, sch.enqueued_at, sch.learning_origin, sch.review_first_pending, sch.clean_cycles, sch.consolidation_step
        FROM card_scheduler sch
        JOIN card_set_entries e ON e.card_id = sch.card_id
        WHERE e.set_id = ?
           OR sch.status = 'LEARNING'
           OR (sch.status = 'REVIEW_WAITING' AND sch.next_review_at <= ?)
           OR (CAST(? AS INTEGER) = 1 AND sch.status != 'NEW')
        ORDER BY sch.card_id
    """.trimIndent(), arrayOf(setId.toString(), clock.nowMillis().toString(), if (includeLearned) "1" else "0")).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(ScheduledCard(
                cardId = cursor.getLong(0), status = CardStatus.valueOf(cursor.getString(1)),
                repeatLevel = cursor.getInt(2), cycleCorrect = cursor.getInt(3), cycleErrors = cursor.getInt(4),
                globalCorrectStreak = cursor.getInt(5), reviewIntervalMillis = cursor.getLong(6),
                nextReviewAt = cursor.getLong(7), successfulReviewCycles = cursor.getInt(8),
                totalPresentations = cursor.getInt(9), totalCorrect = cursor.getInt(10),
                totalErrors = cursor.getInt(11), enqueuedAt = cursor.getLong(12),
                learningOrigin = LearningOrigin.valueOf(cursor.getString(13)), reviewFirstPending = cursor.getInt(14) != 0,
                cleanCycles = cursor.getInt(15), consolidationStep = cursor.getInt(16),
            ))
        }
    }

    fun getSpeechWarmupEnabled(): Boolean = readableDatabase.rawQuery(
        "SELECT value FROM application_settings WHERE key = 'speech_warmup_enabled'", null,
    ).use { cursor -> !cursor.moveToFirst() || cursor.getString(0) != "0" }

    fun getTrainingSettings(): TrainingSettings? = readableDatabase.rawQuery(
        "SELECT known_hsk_level, working_stack_size, auto_pronounce, min_review_interval_millis, study_share, phrase_training_user_texts_only, word_correct_answers_required, phrase_correct_answers_required, review_starting_correct_answers, match_words_after_phrase FROM training_settings WHERE id = 1",
        null,
    ).use { cursor ->
        if (!cursor.moveToFirst()) null else TrainingSettings(
            cursor.getInt(0), cursor.getInt(1), cursor.getInt(2) != 0, cursor.getLong(3),
            cursor.getDouble(4), cursor.getInt(5) != 0, cursor.getInt(6).coerceIn(1, 10), cursor.getInt(7).coerceIn(1, 10),
            cursor.getInt(8).coerceIn(0, cursor.getInt(6).coerceIn(1, 10) - 1),
            cursor.getInt(9) != 0,
            getSpeechWarmupEnabled(),
            readableDatabase.rawQuery("SELECT value FROM application_settings WHERE key='word_exercises_after_matching'", null)
                .use { !it.moveToFirst() || it.getString(0) != "0" },
            readableDatabase.rawQuery("SELECT value FROM application_settings WHERE key='hanzi_font_mode'", null)
                .use { ru.kuzmin.hanzi.training.HanziFontMode.fromStored(if (it.moveToFirst()) it.getString(0) else null) },
            getAiPromptTemplates(),
            getDailyCorrectGoal(),
            readableDatabase.rawQuery("SELECT value FROM application_settings WHERE key='main_user_phrases'", null)
                .use { it.moveToFirst() && it.getString(0) == "1" },
        )
    }

    fun saveTrainingSettings(settings: TrainingSettings) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val replan=db.rawQuery("SELECT study_share,working_stack_size FROM training_settings WHERE id=1",null).use {
                it.moveToFirst() && (it.getDouble(0)!=settings.studyShare || it.getInt(1)!=settings.workingStackSize)
            }
            saveAiPromptTemplates(settings.aiPromptTemplates)
            db.insertWithOnConflict("application_settings",null,valuesOf(
                "key" to "daily_correct_goal","value" to settings.dailyCorrectGoal.coerceIn(0,9999).toString()),SQLiteDatabase.CONFLICT_REPLACE)
            db.insertWithOnConflict("application_settings", null, valuesOf(
                "key" to "speech_warmup_enabled", "value" to if (settings.speechWarmupEnabled) "1" else "0",
            ), SQLiteDatabase.CONFLICT_REPLACE)
            db.insertWithOnConflict("application_settings", null, valuesOf(
                "key" to "word_exercises_after_matching", "value" to if (settings.wordExercisesAfterMatching) "1" else "0",
            ), SQLiteDatabase.CONFLICT_REPLACE)
            db.insertWithOnConflict("application_settings", null, valuesOf(
                "key" to "hanzi_font_mode", "value" to settings.hanziFontMode.name,
            ), SQLiteDatabase.CONFLICT_REPLACE)
            db.insertWithOnConflict("application_settings", null, valuesOf(
                "key" to "main_user_phrases", "value" to if (settings.includeUserPhrasesInMainTraining) "1" else "0",
            ), SQLiteDatabase.CONFLICT_REPLACE)
            db.insertWithOnConflict("training_settings", null, valuesOf(
                "id" to 1,
                "known_hsk_level" to settings.knownHskLevel,
                "working_stack_size" to settings.workingStackSize,
                "auto_pronounce" to if (settings.autoPronounce) 1 else 0,
                "min_review_interval_millis" to settings.minReviewIntervalMillis,
                "study_share" to settings.studyShare,
                "phrase_training_user_texts_only" to if (settings.phraseTrainingUserTextsOnly) 1 else 0,
                "word_correct_answers_required" to settings.wordCorrectAnswersRequired.coerceIn(1, 10),
                "phrase_correct_answers_required" to settings.phraseCorrectAnswersRequired.coerceIn(1, 10),
                "review_starting_correct_answers" to settings.reviewStartingCorrectAnswers.coerceIn(0, settings.wordCorrectAnswersRequired.coerceIn(1, 10) - 1),
                "match_words_after_phrase" to if (settings.matchWordsAfterPhrase) 1 else 0,
                // This legacy column remains in existing installations but no longer controls a session limit.
                "session_question_limit" to 0,
            ), SQLiteDatabase.CONFLICT_REPLACE)
            if(replan) db.delete("training_session",null,null)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun getTrainingSession(): TrainingSession? = readableDatabase.rawQuery(
        "SELECT exercise_type, round_card_ids, correct_streak, matching_state FROM training_session WHERE id = 1",
        null,
    ).use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        val ids = JSONArray(cursor.getString(1)).let { json -> List(json.length()) { json.getLong(it) } }
        TrainingSession(ExerciseType.valueOf(cursor.getString(0)), ids, cursor.getInt(2), parseMatchingBoard(cursor.getString(3)), parsePhraseMatchingQueue(cursor.getString(3)), parseSentenceRetryPhraseId(cursor.getString(3)),parseTrainingStack(cursor.getString(3)))
    }

    fun saveTrainingSession(session: TrainingSession) {
        val ids = JSONArray().apply { session.roundCardIds.forEach(::put) }.toString()
        writableDatabase.insertWithOnConflict("training_session", null, valuesOf(
            "id" to 1,
            "exercise_type" to session.exerciseType.name,
            "round_card_ids" to ids,
            "correct_streak" to session.correctStreak,
            "matching_state" to matchingBoardJson(session.matchingBoard, session.phraseMatchingQueue, session.sentenceRetryPhraseId,session.activeCardIds),
        ), SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Keeps every card and set, but returns the user's learning state to first-launch status. */
    fun resetTrainingProgress() {
        consolidationCache.revision++
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("training_answers", null, null)
            db.delete("phrase_training_attempts", null, null)
            db.delete("card_progress", null, null)
            db.delete("card_scheduler", null, null)
            db.execSQL("INSERT INTO card_scheduler(card_id) SELECT id FROM cards")
            db.delete("training_settings", null, null)
            ensureStudyOrder(db)
            db.delete("training_session", null, null)
            db.delete("writing_progress", null, null)
            db.delete("card_timer_history", null, null)
            db.delete("learning_events", null, null)
            db.delete("phrase_presentations", null, null)
            db.delete("phrase_answer_stats", null, null)
            db.delete("phrase_learning_progress", null, null)
            db.delete("phrase_order_progress", null, null)
            db.delete("phrase_card_training_progress", null, null)
            db.delete("successful_review_events", null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getWritingProgress(hanzi: String): WritingProgress = readableDatabase.rawQuery(
        "SELECT required_tail_strokes, last_practiced_at, full_drawing_correct, mastery_strokes FROM writing_progress WHERE hanzi = ?",
        arrayOf(hanzi),
    ).use { cursor ->
        if (cursor.moveToFirst()) WritingProgress(cursor.getInt(0).coerceAtLeast(1), cursor.getLong(1), cursor.getInt(2) != 0, cursor.getInt(3)) else WritingProgress()
    }

    @Suppress("UNUSED_PARAMETER")
    fun getWritingProgress(cardId: Long, hanzi: String): WritingProgress = getWritingProgress(hanzi)

    fun recordWritingResult(cardId: Long, hanzi: String, totalStrokes: Int, success: Boolean) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            recordWritingResult(hanzi, totalStrokes, success)
            db.execSQL("INSERT OR IGNORE INTO card_progress(card_id) VALUES(?)", arrayOf(cardId))
            db.execSQL("UPDATE card_progress SET last_writing_result=?,last_writing_at=? WHERE card_id=?",
                arrayOf<Any>(if (success) 1 else 0, clock.nowMillis(), cardId))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun recordWritingResult(hanzi: String, totalStrokes: Int, success: Boolean) {
        consolidationCache.revision++
        require(totalStrokes > 0)
        val db = writableDatabase
        db.beginTransaction()
        try {
            val old = getWritingProgress(hanzi)
            val current = old.requiredTailStrokes.coerceIn(1, totalStrokes)
            val next = if (success) (current + 1).coerceAtMost(totalStrokes) else (current - 1).coerceAtLeast(1)
            val mastery = writingMasteryAfterAnswer(old, totalStrokes, success)
            db.insertWithOnConflict("writing_progress", null, valuesOf(
                "hanzi" to hanzi, "required_tail_strokes" to next, "last_practiced_at" to clock.nowMillis(),
                "full_drawing_correct" to if(success && (old.fullDrawingCorrect || current == totalStrokes)) 1 else 0,
                "mastery_strokes" to mastery,
            ), SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    /** Produces an indented JSON backup of user data and changed system-card state. */
    fun exportProgressSnapshot(): String {
        val tables = JSONObject()
        val db = readableDatabase
        val queries = mapOf(
            "card_sets" to "SELECT * FROM card_sets WHERE is_read_only = 0",
            "cards" to "SELECT * FROM cards WHERE is_system = 0",
            "card_set_entries" to "SELECT e.* FROM card_set_entries e JOIN card_sets s ON s.id = e.set_id WHERE s.is_read_only = 0",
            "card_progress" to "SELECT * FROM card_progress",
            "card_scheduler" to "SELECT sch.* FROM card_scheduler sch JOIN cards c ON c.id = sch.card_id WHERE c.is_system = 0 OR sch.status != 'NEW' OR sch.cycle_correct != 0 OR sch.cycle_errors != 0 OR sch.global_correct_streak != 0 OR sch.review_interval_millis != 0 OR sch.next_review_at != 0 OR sch.successful_review_cycles != 0 OR sch.total_presentations != 0 OR sch.total_correct != 0 OR sch.total_errors != 0 OR sch.enqueued_at != 0",
            "training_answers" to "SELECT * FROM training_answers",
            "phrase_training_attempts" to "SELECT * FROM phrase_training_attempts",
            "card_timer_history" to "SELECT * FROM card_timer_history",
            "study_order" to "SELECT * FROM study_order",
            "training_settings" to "SELECT * FROM training_settings",
            "training_session" to "SELECT * FROM training_session",
            "dictionary_phrases" to "SELECT p.* FROM dictionary_phrases p JOIN card_sets s ON s.id = p.set_id WHERE s.is_read_only = 0",
            "dictionary_phrase_cards" to "SELECT pc.* FROM dictionary_phrase_cards pc JOIN dictionary_phrases p ON p.id = pc.phrase_id JOIN card_sets s ON s.id = p.set_id WHERE s.is_read_only = 0",
            "card_translations" to "SELECT ct.* FROM card_translations ct JOIN cards c ON c.id = ct.card_id WHERE c.is_system = 0",
            "phrase_translations" to "SELECT pt.* FROM phrase_translations pt JOIN dictionary_phrases p ON p.id = pt.phrase_id JOIN card_sets s ON s.id = p.set_id WHERE s.is_read_only = 0",
            "application_settings" to "SELECT * FROM application_settings WHERE key IN ('daily_correct_goal', 'ui_language', 'learning_user_set_id', 'speech_warmup_enabled', 'word_exercises_after_matching', 'hanzi_font_mode', 'main_user_phrases', 'ai_prompt_explain', 'ai_prompt_check', 'ai_prompt_error', 'ai_prompt_memory', 'deferred_drill_queue') OR key LIKE 'matching_seen:%' OR key LIKE 'study:%'",
            "writing_progress" to "SELECT * FROM writing_progress",
            "learning_events" to "SELECT * FROM learning_events",
            "phrase_presentations" to "SELECT x.* FROM phrase_presentations x JOIN dictionary_phrases p ON p.id=x.phrase_id",
            "phrase_answer_stats" to "SELECT x.* FROM phrase_answer_stats x JOIN dictionary_phrases p ON p.id=x.phrase_id",
            "phrase_learning_progress" to "SELECT x.* FROM phrase_learning_progress x JOIN dictionary_phrases p ON p.id=x.phrase_id",
            "phrase_order_progress" to "SELECT x.* FROM phrase_order_progress x JOIN dictionary_phrases p ON p.id=x.phrase_id",
            "phrase_card_training_progress" to "SELECT x.* FROM phrase_card_training_progress x JOIN dictionary_phrases p ON p.id=x.phrase_id",
            "successful_review_events" to "SELECT * FROM successful_review_events",
            "system_card_corrections" to "SELECT * FROM system_card_corrections",
        )
        PROGRESS_TABLES.forEach { table -> tables.put(table, exportQuery(db, queries.getValue(table))) }
        return JSONObject().apply {
            put("format", PROGRESS_EXPORT_FORMAT)
            put("version", PROGRESS_EXPORT_VERSION)
            put("system_catalog_version", SYSTEM_CATALOG_VERSION)
            put("system_card_keys", exportChangedSystemCardKeys(db))
            put("system_set_keys", exportSystemSetKeys(db))
            put("system_phrase_keys", exportPresentedSystemPhraseKeys(db))
            put("exported_at", clock.nowMillis())
            put("tables", tables)
        }.toString(2)
    }

    /** Replaces the complete persisted learning state with a validated JSON snapshot. */
    fun importProgressSnapshot(text: String) {
        val root = JSONObject(text)
        require(root.optString("format") == PROGRESS_EXPORT_FORMAT) { "Это не файл прогресса Hanzi." }
        if (root.optInt("version", -1) == 1) {
            importLegacyFullProgressSnapshot(root)
            return
        }
        if (root.optInt("version", -1) == 2) {
            // Version 2 used the compact format before writing difficulty was
            // introduced. Its absence means the default one-stroke level.
            root.getJSONObject("tables").put("writing_progress", JSONArray()).put("learning_events", JSONArray()).put("phrase_presentations", JSONArray())
            root.put("version", PROGRESS_EXPORT_VERSION)
        }
        if (root.optInt("version", -1) == 3) {
            // Version 3 predates timestamped learning milestones.
            root.getJSONObject("tables").put("learning_events", JSONArray()).put("phrase_presentations", JSONArray())
            root.put("version", PROGRESS_EXPORT_VERSION)
        }
        if (root.optInt("version", -1) == 4) {
            // Version 4 lacks exercise_type in historical answer rows. SQLite
            // supplies the new column's default while importing those rows.
            root.getJSONObject("tables").put("phrase_presentations", JSONArray())
            root.put("version", PROGRESS_EXPORT_VERSION)
        }
        val snapshotVersion = root.optInt("version", -1)
        require(snapshotVersion in 5..PROGRESS_EXPORT_VERSION) { "Неподдерживаемая версия файла прогресса." }
        require(root.optInt("system_catalog_version", -1) <= SYSTEM_CATALOG_VERSION) {
            "Файл создан более новой версией встроенного словаря."
        }
        val tables = root.optJSONObject("tables") ?: error("В файле отсутствуют таблицы состояния.")
        if (snapshotVersion < 6) tables.put("phrase_presentations", JSONArray())
        if (snapshotVersion < 7) tables.put("phrase_answer_stats", JSONArray())
        if (snapshotVersion < 8) tables.put("successful_review_events", JSONArray())
        if (snapshotVersion < 9) tables.put("phrase_order_progress", JSONArray())
        if (snapshotVersion < 10) tables.put("phrase_card_training_progress", JSONArray())
        if (snapshotVersion < 11) tables.put("phrase_learning_progress", JSONArray())
        // Early compact snapshots are normalised to the current version above.
        // They therefore need this new optional table explicitly as well.
        if (tables.optJSONArray("phrase_card_training_progress") == null) tables.put("phrase_card_training_progress", JSONArray())
        if (tables.optJSONArray("phrase_learning_progress") == null) tables.put("phrase_learning_progress", JSONArray())
        if (snapshotVersion < 12 || tables.optJSONArray("system_card_corrections") == null) tables.put("system_card_corrections", JSONArray())
        if (tables.optJSONArray("phrase_training_attempts") == null) tables.put("phrase_training_attempts", JSONArray())
        if (tables.optJSONArray("card_timer_history") == null) tables.put("card_timer_history", JSONArray())
        if (tables.optJSONArray("study_order") == null) tables.put("study_order",JSONArray())
        PROGRESS_TABLES.forEach { table ->
            require(tables.optJSONArray(table) != null) { "В файле отсутствует таблица: $table." }
        }

        val db = writableDatabase
        db.beginTransaction()
        try {
            // Leave the bundled dictionaries on the device. Only user content
            // and mutable learning state are replaced by the backup.
            db.delete("study_order",null,null)
            restoreSystemCardOriginals(db)
            db.delete("system_card_corrections", null, null)
            db.delete("training_session", null, null)
            db.delete("training_answers", null, null)
            db.delete("phrase_training_attempts", null, null)
            db.delete("card_timer_history", null, null)
            db.delete("learning_events", null, null)
            db.delete("phrase_presentations", null, null)
            db.delete("phrase_answer_stats", null, null)
            db.delete("phrase_learning_progress", null, null)
            db.delete("phrase_order_progress", null, null)
            db.delete("phrase_card_training_progress", null, null)
            db.delete("successful_review_events", null, null)
            db.delete("card_scheduler", null, null)
            db.delete("card_progress", null, null)
            db.execSQL("DELETE FROM dictionary_phrase_cards WHERE phrase_id IN (SELECT p.id FROM dictionary_phrases p JOIN card_sets s ON s.id = p.set_id WHERE s.is_read_only = 0)")
            db.execSQL("DELETE FROM phrase_translations WHERE phrase_id IN (SELECT p.id FROM dictionary_phrases p JOIN card_sets s ON s.id = p.set_id WHERE s.is_read_only = 0)")
            db.execSQL("DELETE FROM dictionary_phrases WHERE set_id IN (SELECT id FROM card_sets WHERE is_read_only = 0)")
            db.execSQL("DELETE FROM card_translations WHERE card_id IN (SELECT id FROM cards WHERE is_system = 0)")
            db.execSQL("DELETE FROM card_set_entries WHERE set_id IN (SELECT id FROM card_sets WHERE is_read_only = 0)")
            db.delete("cards", "is_system = 0", null)
            db.delete("card_sets", "is_read_only = 0", null)
            db.delete("training_settings", null, null)
            db.delete("writing_progress", null, null)
            db.delete("card_timer_history", null, null)
            db.delete("learning_events", null, null)
            db.delete("application_settings", "key IN ('daily_correct_goal', 'ui_language', 'learning_user_set_id', 'speech_warmup_enabled', 'word_exercises_after_matching', 'hanzi_font_mode', 'main_user_phrases', 'ai_prompt_explain', 'ai_prompt_check', 'ai_prompt_error', 'ai_prompt_memory', 'deferred_drill_queue') OR key LIKE 'matching_seen:%' OR key LIKE 'study:%'", null)

            // User rows receive fresh local ids.  A backup must not overwrite
            // a bundled row merely because a later catalogue grew into an old
            // user id range.
            val setIds = insertRowsWithNewIds(db, "card_sets", tables.getJSONArray("card_sets"))
            val cardIds = insertRowsWithNewIds(db, "cards", tables.getJSONArray("cards"))
            val systemCardIds = importedSystemCardIds(db, root)
            val systemSetIds = importedSystemSetIds(db, root)
            val systemPhraseIds = importedSystemPhraseIds(db, root)
            // Legacy backups without phrase identity metadata can only refer to
            // existing bundled IDs. Never fall back to a newly allocated user ID.
            val legacySystemPhraseIds = db.rawQuery("SELECT p.id FROM dictionary_phrases p JOIN card_sets s ON s.id=p.set_id WHERE s.is_read_only=1", null).use { cursor ->
                buildSet { while (cursor.moveToNext()) add(cursor.getLong(0)) }
            }
            val existingCardIds = db.rawQuery("SELECT id FROM cards", null).use { cursor ->
                buildSet { while (cursor.moveToNext()) add(cursor.getLong(0)) }
            }
            val existingSetIds = db.rawQuery("SELECT id FROM card_sets", null).use { cursor ->
                buildSet { while (cursor.moveToNext()) add(cursor.getLong(0)) }
            }
            fun mapCardId(oldId: Long): Long? = when {
                cardIds.containsKey(oldId) -> cardIds.getValue(oldId)
                oldId in systemCardIds -> systemCardIds[oldId]
                systemCardIds.knownIds.contains(oldId) -> null
                // Version 5 did not carry key metadata; its catalogue ids are
                // usable only when that card still exists on this device.
                else -> oldId.takeIf { it in existingCardIds }
            }
            fun mapSetId(oldId: Long): Long? = when {
                setIds.containsKey(oldId) -> setIds.getValue(oldId)
                oldId in systemSetIds -> systemSetIds[oldId]
                systemSetIds.knownIds.contains(oldId) -> null
                else -> oldId.takeIf { it in existingSetIds }
            }

            insertRows(db, "system_card_corrections", tables.getJSONArray("system_card_corrections")) { row ->
                val cardId = mapCardId(row.getLong("card_id")) ?: return@insertRows null
                // Preserve this installation's catalogue baseline, not the backup's version.
                val original = systemCardData(db, cardId) ?: return@insertRows null
                row.put("card_id", cardId).put("original_hanzi", original.getString("hanzi"))
                    .put("original_pinyin", original.getString("pinyin")).put("original_data", original.toString())
            }

            insertRows(db,"study_order",tables.getJSONArray("study_order")) { row ->
                mapSetId(row.getLong("set_id"))?.let {
                    row.put("set_id",it).put("position",row.optInt("position").coerceAtLeast(0))
                        .put("enabled",if(row.optInt("enabled",1)!=0) 1 else 0)
                }
            }
            insertRows(db, "card_set_entries", tables.getJSONArray("card_set_entries")) { row ->
                val setId = mapSetId(row.getLong("set_id")) ?: return@insertRows null
                val cardId = mapCardId(row.getLong("card_id")) ?: return@insertRows null
                row.put("set_id", setId).put("card_id", cardId)
            }
            val phraseIds = insertRowsWithNewIds(db, "dictionary_phrases", tables.getJSONArray("dictionary_phrases")) { row ->
                mapSetId(row.getLong("set_id"))?.let { row.put("set_id", it) }
            }
            fun mapPhraseId(oldId: Long): Long? = phraseIds[oldId] ?: systemPhraseIds[oldId]
                ?: oldId.takeIf { !root.has("system_phrase_keys") && it in legacySystemPhraseIds }
            insertRows(db, "dictionary_phrase_cards", tables.getJSONArray("dictionary_phrase_cards")) { row ->
                val phraseId = phraseIds[row.getLong("phrase_id")] ?: return@insertRows null
                val cardId = mapCardId(row.getLong("card_id")) ?: return@insertRows null
                row.put("phrase_id", phraseId).put("card_id", cardId)
            }
            insertRows(db, "card_translations", tables.getJSONArray("card_translations")) { row ->
                mapCardId(row.getLong("card_id"))?.let { row.put("card_id", it) }
            }
            insertRows(db, "phrase_translations", tables.getJSONArray("phrase_translations")) { row ->
                phraseIds[row.getLong("phrase_id")]?.let { row.put("phrase_id", it) }
            }
            insertRows(db, "application_settings", tables.getJSONArray("application_settings")) { row ->
                if (row.optString("key") == DEFERRED_DRILL_KEY) {
                    val queue = parseDeferredDrillQueue(row.getString("value"))
                    fun remap(items: List<ru.kuzmin.hanzi.training.DeferredDrillItem>) = items.mapNotNull { item ->
                        mapCardId(item.cardId)?.let { item.copy(cardId = it) }
                    }
                    row.put("value", deferredDrillJson(queue.copy(pending = remap(queue.pending).distinct(), active = remap(queue.active),
                        seriesIds = queue.seriesIds?.mapNotNull(::mapCardId),
                        ordinary = queue.ordinary.mapNotNull { item -> mapCardId(item.cardId)?.let { item.copy(cardId = it) } }.distinctBy { it.cardId })))
                }
                if (row.optString("key").startsWith("study:session:")) {
                    val tail = row.getString("key").removePrefix("study:session:")
                    val setId = mapSetId(tail.substringBefore(':').toLongOrNull() ?: return@insertRows null) ?: return@insertRows null
                    val checkpoint = parseStudySession(row.getString("value")) ?: return@insertRows null
                    row.put("key", "study:session:$setId:${tail.substringAfter(':')}")
                    row.put("value", checkpoint.remap(::mapCardId, ::mapPhraseId).json())
                }
                if (row.optString("key") == "learning_user_set_id") {
                    val oldId = row.optString("value").toLongOrNull() ?: return@insertRows null
                    val newId = mapSetId(oldId) ?: return@insertRows null
                    row.put("value", newId.toString())
                }
                row
            }
            insertRows(db, "training_settings", tables.getJSONArray("training_settings"))
            insertRows(db, "training_session", tables.getJSONArray("training_session")) { row ->
                val stack=parseTrainingStack(row.optString("matching_state"))?.mapNotNull(::mapCardId)
                val retryId = parseSentenceRetryPhraseId(row.optString("matching_state"))?.let { old ->
                    mapPhraseId(old)
                }
                val queue = parsePhraseMatchingQueue(row.optString("matching_state"))?.let { pending ->
                    pending.remap(::mapCardId)
                }
                parseMatchingBoard(row.optString("matching_state"))?.let { board ->
                    val mapped = board.remap(::mapCardId)
                    row.put("matching_state", matchingBoardJson(mapped, queue))
                    if (mapped == null) row.put("exercise_type", ExerciseType.HANZI_TO_TRANSLATION.name)
                }
                if (parseMatchingBoard(row.optString("matching_state")) == null && queue != null) {
                    row.put("matching_state", matchingBoardJson(null, queue))
                }
                val oldIds = JSONArray(row.getString("round_card_ids"))
                if(stack!=null) {
                    val state=runCatching { JSONObject(row.optString("matching_state")) }.getOrElse { JSONObject() }
                    row.put("matching_state",state.put("stackIds",JSONArray(stack)).toString())
                }
                if (retryId != null) {
                    val state = runCatching { JSONObject(row.optString("matching_state")) }.getOrElse { JSONObject() }
                    row.put("matching_state", state.put("retryPhrase", retryId).toString())
                } else if (parseSentenceRetryPhraseId(row.optString("matching_state")) != null) {
                    val state = JSONObject(row.optString("matching_state"))
                    state.remove("retryPhrase")
                    row.put("matching_state", state.toString())
                }
                val newIds = JSONArray()
                for (index in 0 until oldIds.length()) mapCardId(oldIds.getLong(index))?.let(newIds::put)
                if (newIds.length() == 0 && queue == null && parseMatchingBoard(row.optString("matching_state")) == null) null
                else row.put("round_card_ids", newIds.toString())
            }
            // Legacy rows were per card; shared progress survives even if that
            // card no longer exists. Keep the highest level across old copies.
            val writingRows = tables.getJSONArray("writing_progress")
            for (index in 0 until writingRows.length()) {
                val row = writingRows.getJSONObject(index)
                val hanzi = row.getString("hanzi")
                val previous = getWritingProgress(hanzi)
                db.insertWithOnConflict("writing_progress", null, valuesOf(
                    "hanzi" to hanzi,
                    "required_tail_strokes" to maxOf(previous.requiredTailStrokes, row.getInt("required_tail_strokes"), 1),
                    "last_practiced_at" to maxOf(previous.lastPracticedAt, row.optLong("last_practiced_at", 0)),
                    "full_drawing_correct" to if(previous.fullDrawingCorrect || row.optInt("full_drawing_correct",0) != 0) 1 else 0,
                    "mastery_strokes" to maxOf(previous.masteryStrokes, row.optInt("mastery_strokes", -1)),
                ), SQLiteDatabase.CONFLICT_REPLACE)
            }
            // A legacy export can contain a milestone twice (for example after
            // an interrupted earlier import).  The table deliberately keeps a
            // single event per card and type, therefore restoration replaces
            // that row instead of aborting the whole user-data import.
            insertRows(db, "learning_events", tables.getJSONArray("learning_events"), SQLiteDatabase.CONFLICT_REPLACE) { row ->
                mapCardId(row.getLong("card_id"))?.let { row.put("card_id", it) }
            }
            insertRows(db, "card_timer_history", tables.getJSONArray("card_timer_history"), SQLiteDatabase.CONFLICT_IGNORE) { row ->
                mapCardId(row.getLong("card_id"))?.let { row.put("card_id", it) }
            }
            insertRows(db, "phrase_presentations", tables.getJSONArray("phrase_presentations")) { row ->
                val oldId = row.getLong("phrase_id")
                val phraseId = mapPhraseId(oldId)
                phraseId?.let { row.put("phrase_id", it) }
            }
            insertRows(db, "phrase_answer_stats", tables.getJSONArray("phrase_answer_stats")) { row ->
                val oldId = row.getLong("phrase_id")
                val phraseId = mapPhraseId(oldId)
                phraseId?.let { row.put("phrase_id", it) }
            }
            insertRows(db, "phrase_learning_progress", tables.getJSONArray("phrase_learning_progress")) { row ->
                val oldId = row.getLong("phrase_id")
                val phraseId = mapPhraseId(oldId)
                phraseId?.let { row.put("phrase_id", it) }
            }
            insertRows(db, "phrase_order_progress", tables.getJSONArray("phrase_order_progress")) { row ->
                if (!row.has("difficulty_level")) row.put("difficulty_level", row.optInt("correct_streak").coerceAtLeast(0))
                if (!row.has("full_assembly_correct")) {
                    row.put("full_assembly_correct", if (snapshotVersion < 14 && row.optInt("correct_streak") > 0) 1 else 0)
                }
                val oldId = row.getLong("phrase_id")
                val phraseId = mapPhraseId(oldId)
                phraseId?.let { row.put("phrase_id", it) }
            }
            insertRows(db, "phrase_card_training_progress", tables.getJSONArray("phrase_card_training_progress")) { row ->
                val cardId = mapCardId(row.getLong("card_id")) ?: return@insertRows null
                val oldPhraseId = row.getLong("phrase_id")
                val phraseId = mapPhraseId(oldPhraseId) ?: return@insertRows null
                row.put("card_id", cardId).put("phrase_id", phraseId)
            }
            insertRows(db, "successful_review_events", tables.getJSONArray("successful_review_events")) { row ->
                val cardId = mapCardId(row.getLong("card_id")) ?: return@insertRows null
                val setId = mapSetId(row.getLong("set_id")) ?: return@insertRows null
                row.put("card_id", cardId).put("set_id", setId)
            }
            db.execSQL("INSERT INTO card_scheduler(card_id) SELECT id FROM cards")
            insertRows(db, "card_scheduler", tables.getJSONArray("card_scheduler"), SQLiteDatabase.CONFLICT_REPLACE) { row ->
                if (!row.has("review_first_pending")) row.put("review_first_pending",
                    if (row.optString("status") == "LEARNING" && row.optString("learning_origin") == "REVIEW") 1 else 0)
                mapCardId(row.getLong("card_id"))?.let { row.put("card_id", it) }
            }
            insertRows(db, "card_progress", tables.getJSONArray("card_progress"), SQLiteDatabase.CONFLICT_REPLACE) { row ->
                mapCardId(row.getLong("card_id"))?.let { row.put("card_id", it) }
            }
            insertRows(db, "training_answers", tables.getJSONArray("training_answers")) { row ->
                val cardId = mapCardId(row.getLong("card_id")) ?: return@insertRows null
                val setId = mapSetId(row.getLong("set_id")) ?: return@insertRows null
                row.put("card_id", cardId).put("set_id", setId)
            }
            insertRows(db, "phrase_training_attempts", tables.getJSONArray("phrase_training_attempts")) { row ->
                mapSetId(row.getLong("set_id"))?.let { row.put("set_id", it) }
            }
            applySystemCardCorrections(db)
            mergeDuplicateCardIdentities(db)
            clampReviewStartingCorrectAnswers(db)
            if(snapshotVersion < 23) backfillConsolidationStorage(db) else seedCurrentTimers(db)
            normalizeAnnualReviewStorage(db,clock.nowMillis())
            consolidationCache.revision++
            normalizeCompletedConsolidationStorage(db,clock.nowMillis())
            ensureStudyOrder(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Maps ids from backup metadata without importing any bundled card or set. */
    private data class ImportedIdMap(val values: Map<Long, Long>, val knownIds: Set<Long>) {
        operator fun contains(id: Long) = id in values
        operator fun get(id: Long) = values[id]
    }

    private fun exportChangedSystemCardKeys(db: SQLiteDatabase): JSONObject = JSONObject().apply {
        db.rawQuery("""
            SELECT DISTINCT c.id, COALESCE(correction.original_hanzi, c.hanzi), COALESCE(correction.original_pinyin, c.pinyin)
            FROM cards c
            LEFT JOIN system_card_corrections correction ON correction.card_id = c.id
            WHERE c.is_system = 1 AND (
                correction.card_id IS NOT NULL
                OR EXISTS(SELECT 1 FROM card_progress p WHERE p.card_id = c.id)
                OR EXISTS(SELECT 1 FROM training_answers a WHERE a.card_id = c.id)
                OR EXISTS(SELECT 1 FROM learning_events e WHERE e.card_id = c.id)
                OR EXISTS(SELECT 1 FROM card_set_entries e JOIN card_sets s ON s.id = e.set_id
                          WHERE e.card_id = c.id AND s.is_read_only = 0)
                OR EXISTS(SELECT 1 FROM dictionary_phrase_cards pc JOIN dictionary_phrases p ON p.id = pc.phrase_id
                          JOIN card_sets s ON s.id = p.set_id WHERE pc.card_id = c.id AND s.is_read_only = 0)
                OR EXISTS(SELECT 1 FROM phrase_card_training_progress fp WHERE fp.card_id = c.id)
                OR EXISTS(SELECT 1 FROM card_scheduler s WHERE s.card_id = c.id AND
                    (s.status != 'NEW' OR s.cycle_correct != 0 OR s.cycle_errors != 0 OR
                     s.global_correct_streak != 0 OR s.review_interval_millis != 0 OR
                     s.next_review_at != 0 OR s.successful_review_cycles != 0 OR
                     s.total_presentations != 0 OR s.total_correct != 0 OR s.total_errors != 0 OR s.enqueued_at != 0))
            )
        """.trimIndent(), null).use { cursor ->
            while (cursor.moveToNext()) put(cursor.getLong(0).toString(), JSONObject().apply {
                put("hanzi", cursor.getString(1)); put("pinyin", cursor.getString(2))
            })
        }
    }

    private fun exportSystemSetKeys(db: SQLiteDatabase): JSONObject = JSONObject().apply {
        db.rawQuery("SELECT id, name FROM card_sets WHERE is_read_only = 1", null).use { cursor ->
            while (cursor.moveToNext()) put(cursor.getLong(0).toString(), cursor.getString(1))
        }
    }

    private fun exportPresentedSystemPhraseKeys(db: SQLiteDatabase): JSONObject = JSONObject().apply {
        db.rawQuery("""
            SELECT p.id, s.name, p.text_key, p.phrase_number
            FROM dictionary_phrases p
            JOIN card_sets s ON s.id = p.set_id
            WHERE s.is_read_only = 1 AND (
                EXISTS(SELECT 1 FROM phrase_presentations pp WHERE pp.phrase_id = p.id)
                OR EXISTS(SELECT 1 FROM phrase_answer_stats ps WHERE ps.phrase_id = p.id)
                OR EXISTS(SELECT 1 FROM phrase_learning_progress lp WHERE lp.phrase_id = p.id)
                OR EXISTS(SELECT 1 FROM phrase_order_progress op WHERE op.phrase_id = p.id)
                OR EXISTS(SELECT 1 FROM phrase_card_training_progress fp WHERE fp.phrase_id = p.id)
            )
        """.trimIndent(), null).use { cursor ->
            while (cursor.moveToNext()) put(cursor.getLong(0).toString(), JSONObject().apply {
                put("set_name", cursor.getString(1)); put("text_key", cursor.getString(2)); put("number", cursor.getInt(3))
            })
        }
    }

    private fun importedSystemCardIds(db: SQLiteDatabase, root: JSONObject): ImportedIdMap {
        val keys = root.optJSONObject("system_card_keys") ?: return ImportedIdMap(emptyMap(), emptySet())
        val used = mutableSetOf<Long>()
        val mapped = buildMap {
            keys.keys().forEach { idText ->
                val item = keys.getJSONObject(idText)
                val candidate = findCardIdByKey(db, item.getString("hanzi"), item.getString("pinyin"), systemOnly = true)
                    .let { it ?: findImportCardId(db, item.getString("hanzi"), item.getString("pinyin"), systemOnly = true) }
                if (candidate != null) {
                    // Keep old identities separate during restore; merge only after every state/history row is restored.
                    val id = if (used.add(candidate)) candidate else {
                        val data = checkNotNull(systemCardData(db, candidate))
                        db.insertOrThrow("cards", null, valuesOf("hanzi" to item.getString("hanzi"),
                            "pinyin" to item.getString("pinyin"), "translation" to data.getString("translation"),
                            "note" to data.optString("note"), "part_of_speech" to data.optString("part_of_speech"), "is_system" to 1))
                            .also { used.add(it) }
                    }
                    put(idText.toLong(), id)
                }
            }
        }
        return ImportedIdMap(mapped, keys.keys().asSequence().map(String::toLong).toSet())
    }

    private fun importedSystemSetIds(db: SQLiteDatabase, root: JSONObject): ImportedIdMap {
        val keys = root.optJSONObject("system_set_keys") ?: return ImportedIdMap(emptyMap(), emptySet())
        val mapped = buildMap {
            keys.keys().forEach { idText ->
                val name = keys.getString(idText)
                db.rawQuery("SELECT id FROM card_sets WHERE name = ? AND is_read_only = 1", arrayOf(name)).use { cursor ->
                    if (cursor.moveToFirst()) put(idText.toLong(), cursor.getLong(0))
                }
            }
        }
        return ImportedIdMap(mapped, keys.keys().asSequence().map(String::toLong).toSet())
    }

    private fun importedSystemPhraseIds(db: SQLiteDatabase, root: JSONObject): ImportedIdMap {
        val keys = root.optJSONObject("system_phrase_keys") ?: return ImportedIdMap(emptyMap(), emptySet())
        val mapped = buildMap {
            keys.keys().forEach { idText ->
                val item = keys.getJSONObject(idText)
                db.rawQuery("""
                    SELECT p.id FROM dictionary_phrases p
                    JOIN card_sets s ON s.id = p.set_id
                    WHERE s.name = ? AND s.is_read_only = 1 AND p.text_key = ? AND p.phrase_number = ?
                """.trimIndent(), arrayOf(item.getString("set_name"), item.getString("text_key"), item.getInt("number").toString())).use { cursor ->
                    if (cursor.moveToFirst()) put(idText.toLong(), cursor.getLong(0))
                }
            }
        }
        return ImportedIdMap(mapped, keys.keys().asSequence().map(String::toLong).toSet())
    }

    private fun insertRowsWithNewIds(
        db: SQLiteDatabase,
        table: String,
        rows: JSONArray,
        transform: ((JSONObject) -> JSONObject?)? = null,
    ): Map<Long, Long> = buildMap {
        for (index in 0 until rows.length()) {
            val row = JSONObject(rows.getJSONObject(index).toString())
            val oldId = row.getLong("id")
            val prepared = if (transform == null) row else transform(row)
            if (prepared == null) continue
            prepared.remove("id")
            put(oldId, db.insertOrThrow(table, null, jsonRowToValues(prepared)))
        }
    }

    private fun insertRows(
        db: SQLiteDatabase,
        table: String,
        rows: JSONArray,
        conflictAlgorithm: Int = SQLiteDatabase.CONFLICT_ABORT,
        transform: ((JSONObject) -> JSONObject?)? = null,
    ) {
        for (index in 0 until rows.length()) {
            val row = JSONObject(rows.getJSONObject(index).toString())
            val prepared = if (transform == null) row else transform(row)
            if (prepared != null) db.insertWithOnConflict(table, null, jsonRowToValues(prepared), conflictAlgorithm)
                .also { id -> check(id != -1L) { "Не удалось восстановить таблицу: $table." } }
        }
    }

    /** Supports backups written by the first, full-catalog export format. */
    private fun importLegacyFullProgressSnapshot(root: JSONObject) {
        val tables = root.optJSONObject("tables") ?: error("В файле отсутствуют таблицы состояния.")
        val legacyTables = PROGRESS_TABLES - "study_order" - "writing_progress" - "learning_events" - "phrase_learning_progress" - "system_card_corrections" - "phrase_training_attempts" - "card_timer_history"
        legacyTables.forEach { table -> require(tables.optJSONArray(table) != null) { "В файле отсутствует таблица: $table." } }
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("study_order",null,null)
            db.delete("phrase_training_attempts", null, null)
            db.delete("card_timer_history", null, null)
            listOf("system_card_corrections", "training_session", "training_answers", "learning_events", "card_scheduler", "card_progress", "writing_progress", "dictionary_phrase_cards", "phrase_translations", "dictionary_phrases", "card_translations", "card_set_entries", "cards", "card_sets", "training_settings", "application_settings").forEach { db.delete(it, null, null) }
            listOf("card_sets", "cards", "card_set_entries", "card_progress", "card_scheduler", "training_settings", "training_session", "dictionary_phrases", "dictionary_phrase_cards", "card_translations", "phrase_translations", "application_settings", "training_answers").forEach { table ->
                val rows = tables.getJSONArray(table)
                for (index in 0 until rows.length()) db.insertOrThrow(table, null, jsonRowToValues(rows.getJSONObject(index)))
            }
            mergeDuplicateCardIdentities(db)
            clampReviewStartingCorrectAnswers(db)
            seedCurrentTimers(db)
            normalizeAnnualReviewStorage(db,clock.nowMillis())
            consolidationCache.revision++
            normalizeCompletedConsolidationStorage(db,clock.nowMillis())
            ensureStudyOrder(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun exportQuery(db: SQLiteDatabase, query: String): JSONArray = db.rawQuery(query, null).use { cursor ->
        JSONArray().apply {
            while (cursor.moveToNext()) {
                put(JSONObject().apply {
                    for (index in 0 until cursor.columnCount) {
                        val name = cursor.getColumnName(index)
                        when (cursor.getType(index)) {
                            Cursor.FIELD_TYPE_NULL -> put(name, JSONObject.NULL)
                            Cursor.FIELD_TYPE_INTEGER -> put(name, cursor.getLong(index))
                            Cursor.FIELD_TYPE_FLOAT -> put(name, cursor.getDouble(index))
                            Cursor.FIELD_TYPE_STRING -> put(name, cursor.getString(index))
                            Cursor.FIELD_TYPE_BLOB -> put(name, android.util.Base64.encodeToString(cursor.getBlob(index), android.util.Base64.NO_WRAP))
                        }
                    }
                })
            }
        }
    }

    private fun jsonRowToValues(row: JSONObject): ContentValues = ContentValues().apply {
        row.keys().forEach { key ->
            when (val value = row.get(key)) {
                JSONObject.NULL -> putNull(key)
                is Int -> put(key, value)
                is Long -> put(key, value)
                is Double -> put(key, value)
                is Boolean -> put(key, value)
                else -> put(key, value.toString())
            }
        }
    }

    fun saveScheduledCards(cards: Collection<ScheduledCard>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            cards.forEach { incoming ->
                val card = incoming.withAnnualReview(clock.nowMillis())
                val previous = db.rawQuery(
                    "SELECT status, successful_review_cycles, total_presentations, next_review_at, review_interval_millis, total_errors FROM card_scheduler WHERE card_id = ?",
                    arrayOf(card.cardId.toString()),
                ).use { cursor ->
                    if (cursor.moveToFirst()) StoredScheduleSummary(cursor.getString(0), cursor.getInt(1), cursor.getInt(2), cursor.getLong(3), cursor.getLong(4), cursor.getInt(5)) else null
                }
                val now = clock.nowMillis()
                if (previous?.first == CardStatus.NEW.name && card.status == CardStatus.LEARNING) {
                    // A returned card can enter the stack again, but is not a
                    // new word for the learner a second time.
                    db.insertWithOnConflict(
                        "learning_events", null,
                        valuesOf("card_id" to card.cardId, "event_type" to "NEW_WORD", "happened_at" to now),
                        SQLiteDatabase.CONFLICT_IGNORE,
                    )
                }
                val completedAnswer = previous?.first == CardStatus.LEARNING.name &&
                    card.totalPresentations > (previous?.third ?: 0) &&
                    (card.status == CardStatus.MASTERED || card.status == CardStatus.REVIEW_WAITING && card.nextReviewAt > now)
                if ((previous?.second ?: 0) == 0 && card.successfulReviewCycles > 0 || completedAnswer) {
                    // Manual 8/32-day deferral leaves this counter at zero,
                    // so it is intentionally excluded from learned words.
                    db.insertWithOnConflict(
                        "learning_events", null,
                        valuesOf("card_id" to card.cardId, "event_type" to "LEARNED_WORD", "happened_at" to now),
                        SQLiteDatabase.CONFLICT_IGNORE,
                    )
                }
                val completedCycles = (card.successfulReviewCycles - (previous?.second ?: 0)).coerceAtLeast(0)
                recordTimerChange(db,previous,card,now,completedAnswer)
                if (previous == null || previous.first != card.status.name || previous.third == 0 && card.totalPresentations > 0) consolidationCache.revision++
                if (completedCycles > 0) {
                    val setId = db.rawQuery(
                        "SELECT set_id FROM card_set_entries WHERE card_id = ? LIMIT 1",
                        arrayOf(card.cardId.toString()),
                    ).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }
                    if (setId != null) repeat(completedCycles) {
                        db.insert("successful_review_events", null, valuesOf(
                            "card_id" to card.cardId, "set_id" to setId, "happened_at" to now,
                        ))
                    }
                }
                db.insertWithOnConflict("card_scheduler", null, valuesOf(
                    "card_id" to card.cardId, "status" to card.status.name, "repeat_level" to card.repeatLevel,
                    "cycle_correct" to card.cycleCorrect, "cycle_errors" to card.cycleErrors,
                    "global_correct_streak" to card.globalCorrectStreak, "review_interval_millis" to card.reviewIntervalMillis,
                    "next_review_at" to card.nextReviewAt, "successful_review_cycles" to card.successfulReviewCycles,
                    "total_presentations" to card.totalPresentations, "total_correct" to card.totalCorrect,
                    "total_errors" to card.totalErrors, "enqueued_at" to card.enqueuedAt,
                    "learning_origin" to card.learningOrigin.name,
                    "review_first_pending" to if (card.reviewFirstPending) 1 else 0,
                    "clean_cycles" to card.cleanCycles, "consolidation_step" to card.consolidationStep,
                ), SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** One indexed batch for pending first-review cards, never a scan per transition. */
    fun getReviewExerciseHistory(cardIds: Collection<Long>): Map<Long, List<ExerciseAnswerStats>> {
        val result = mutableMapOf<Long, MutableList<ExerciseAnswerStats>>()
        cardIds.distinct().chunked(800).forEach { ids ->
            readableDatabase.rawQuery("""
                SELECT card_id, exercise_type, SUM(is_correct), COUNT(*) - SUM(is_correct)
                FROM training_answers WHERE card_id IN (${ids.joinToString(",") { "?" }})
                    AND exercise_type NOT IN ('WORD_MATCH','WORD_PINYIN_MATCH','')
                GROUP BY card_id, exercise_type
            """.trimIndent(), ids.map(Long::toString).toTypedArray()).use { cursor ->
                while (cursor.moveToNext()) result.getOrPut(cursor.getLong(0)) { mutableListOf() }
                    .add(ExerciseAnswerStats(cursor.getString(1), cursor.getInt(2), cursor.getInt(3)))
            }
        }
        return result
    }

    fun getMatchingLastSeen(cardIds: Collection<Long>): Map<Long, Long> = cardIds.distinct().chunked(800).flatMap { ids ->
        readableDatabase.rawQuery("""
            SELECT c.id, MAX(COALESCE(p.last_practiced_at, 0), COALESCE(CAST(s.value AS INTEGER), 0))
            FROM cards c LEFT JOIN card_progress p ON p.card_id=c.id
            LEFT JOIN application_settings s ON s.key='matching_seen:' || c.hanzi
            WHERE c.id IN (${ids.joinToString(",") { "?" }})
        """.trimIndent(), ids.map(Long::toString).toTypedArray()).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getLong(0) to cursor.getLong(1)) }
        }
    }.toMap()

    fun recordMatchingPresentation(cardIds: Collection<Long>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            getCardsByIds(cardIds.toList()).forEach { card ->
                db.insertWithOnConflict("application_settings", null,
                    valuesOf("key" to "matching_seen:${card.hanzi}", "value" to clock.nowMillis().toString()), SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    /** Learned phrase words and distractors need no compulsory follow-up matching. */
    fun getLearnedWordIdsForPhraseMatching(cardIds: Collection<Long>): Set<Long> = cardIds.distinct().chunked(800).flatMap { ids ->
        readableDatabase.rawQuery("""
            SELECT sch.card_id FROM card_scheduler sch
            WHERE sch.card_id IN (${ids.joinToString(",") { "?" }})
              AND (sch.status = 'MASTERED' OR (sch.status = 'REVIEW_WAITING' AND sch.next_review_at > ?))
        """.trimIndent(), (ids.map(Long::toString) + clock.nowMillis().toString()).toTypedArray()).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) }
        }
    }.toSet()

    /** Snapshot order: local learned words first, then all others; one row per card. */
    fun getVoluntaryReviewCardIds(preferredSetId: Long? = null): List<Long> {
        val now = clock.nowMillis()
        return readableDatabase.rawQuery("""
            SELECT sch.card_id FROM card_scheduler sch
            JOIN cards c ON c.id = sch.card_id
            LEFT JOIN (
                SELECT card_id, COUNT(*) AS attempts,
                    SUM(CASE WHEN is_correct = 0 THEN 1 ELSE 0 END) AS errors
                FROM training_answers WHERE answered_at >= ? AND answered_at <= ? GROUP BY card_id
            ) recent ON recent.card_id = sch.card_id
            WHERE (sch.status = 'MASTERED' OR (sch.status = 'REVIEW_WAITING' AND sch.next_review_at > ?))
              AND (EXISTS(SELECT 1 FROM card_set_entries e JOIN study_order o ON o.set_id=e.set_id
                    WHERE e.card_id=sch.card_id AND o.enabled=1)
                OR EXISTS(SELECT 1 FROM card_set_entries e WHERE e.card_id=sch.card_id AND e.set_id=?))
            ORDER BY CASE WHEN EXISTS(SELECT 1 FROM card_set_entries e
                WHERE e.card_id = sch.card_id AND e.set_id = ?) THEN 0 ELSE 1 END,
                COALESCE(1.0 * recent.errors / recent.attempts, 0) DESC,
                COALESCE(recent.errors, 0) DESC, sch.card_id
        """.trimIndent(), arrayOf((now - 30L * 24 * 60 * 60 * 1000).toString(), now.toString(),
            now.toString(), (preferredSetId ?: -1L).toString(), (preferredSetId ?: -1L).toString())).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) }
        }
    }

    /** Persist one early review atomically without replacing the main training session. */
    fun recordVoluntaryReviewAnswer(cardId: Long, correct: Boolean, type: ExerciseType, scheduler: ru.kuzmin.hanzi.training.CardScheduler): ScheduledCard {
        val sql = writableDatabase
        sql.beginTransaction()
        try {
            val current = getScheduledCardsByIds(listOf(cardId)).single()
            val updated = scheduler.answerVoluntaryReview(current, correct, clock.nowMillis())
            saveScheduledCards(listOf(updated))
            recordAnswer(cardId, correct, exerciseType = type.name, attemptKey = "voluntary-review:${System.nanoTime()}")
            sql.setTransactionSuccessful()
            return updated
        } finally { sql.endTransaction() }
    }

    /** The latest real answer, not the latest successful answer or a scheduler counter. */
    fun getStandaloneMatchingEligibleIds(cardIds: Collection<Long>): Set<Long> =
        getLatestNonMatchingAnswerIds(cardIds, requireCorrect = true)

    /** Phrase fillers prefer another exercise regardless of whether its last answer was correct. */
    fun getPhraseMatchingPreferredIds(cardIds: Collection<Long>): Set<Long> =
        getLatestNonMatchingAnswerIds(cardIds, requireCorrect = false)

    private fun getLatestNonMatchingAnswerIds(cardIds: Collection<Long>, requireCorrect: Boolean): Set<Long> = cardIds.distinct().chunked(900)
        .flatMap { ids ->
            readableDatabase.rawQuery("""
                SELECT a.card_id FROM training_answers a
                JOIN (SELECT MAX(id) AS last_id FROM training_answers
                      WHERE card_id IN (${ids.joinToString(",") { "?" }}) GROUP BY card_id) last_answer
                    ON a.id = last_answer.last_id
                WHERE ${if (requireCorrect) "a.is_correct = 1 AND" else ""}
                    a.exercise_type NOT IN ('WORD_MATCH', 'WORD_PINYIN_MATCH', '')
            """.trimIndent(), ids.map(Long::toString).toTypedArray()).use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) }
            }
        }.toSet()

    fun recordAnswer(cardId: Long, correct: Boolean, correctCredit: Int = 1, exerciseType: String = "", attemptKey: String = "") {
        val db = writableDatabase
        db.execSQL("INSERT OR IGNORE INTO card_progress(card_id) VALUES(?)", arrayOf(cardId))
        val column = if (correct) "correct_answers" else "wrong_answers"
        val answeredAt = clock.nowMillis()
        val increment: Long = if (correct) correctCredit.toLong() else 1L
        db.execSQL("UPDATE card_progress SET $column = $column + ?, last_practiced_at = ? WHERE card_id = ?", arrayOf(increment, answeredAt, cardId))
        val setId = db.rawQuery("SELECT set_id FROM card_set_entries WHERE card_id = ? LIMIT 1", arrayOf(cardId.toString())).use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else return
        }
        db.insert("training_answers", null, valuesOf(
            "card_id" to cardId,
            "set_id" to setId,
            "is_correct" to if (correct) 1 else 0,
            "exercise_type" to exerciseType,
            "answered_at" to answeredAt,
            "attempt_key" to attemptKey,
        ))
        consolidationCache.masteries.remove(cardId)
    }

    /** Pair credit, both error records and the main-board pause state commit atomically. */
    fun recordWordMatchingPair(
        left: Long, right: Long, scheduler: ru.kuzmin.hanzi.training.CardScheduler, now: Long,
        session: TrainingSession? = null,
        allowLearned: Boolean = false,
        exerciseType: ExerciseType = ExerciseType.WORD_MATCH,
    ): List<ScheduledCard> {
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (session != null) getTrainingSession()?.matchingBoard?.let { require(it.accepts(left, right)) }
            val ids = listOf(left, right).distinct()
            val old = getScheduledCardsByIds(ids).map(::prepareConsolidation)
            require(old.size == ids.size && (allowLearned || old.all { it.status == CardStatus.LEARNING }))
            val correct = left == right
            val updated = old.map { previous ->
                val after = cardMastery(previous.cardId, exerciseType to correct)
                val prepared = previous.copy(masteryComplete=after.complete,
                    practicePending = !after.complete || !previous.writingComplete)
                if (allowLearned) scheduler.answerPhraseMatching(prepared, correct, now)
                else scheduler.answer(prepared, correct, now)
            }
            saveScheduledCards(updated)
            val key = "match-" + java.util.UUID.randomUUID().toString()
            require(exerciseType == ExerciseType.WORD_MATCH || exerciseType == ExerciseType.WORD_PINYIN_MATCH ||
                exerciseType == ExerciseType.SENTENCE_STEPS)
            ids.forEach { recordAnswer(it, correct, exerciseType = exerciseType.name, attemptKey = key) }
            session?.let(::saveTrainingSession)
            db.setTransactionSuccessful()
            return updated
        } finally { db.endTransaction() }
    }

    fun getCardLearningDetails(cardId: Long): CardLearningDetails {
        val schedule = readableDatabase.rawQuery("""
            SELECT card_id, status, repeat_level, cycle_correct, cycle_errors,
                   global_correct_streak, review_interval_millis, next_review_at,
                   successful_review_cycles, total_presentations, total_correct,
                   total_errors, enqueued_at, learning_origin, review_first_pending, clean_cycles, consolidation_step
            FROM card_scheduler WHERE card_id = ?
        """.trimIndent(), arrayOf(cardId.toString())).use { cursor ->
            if (!cursor.moveToFirst()) ScheduledCard(cardId) else ScheduledCard(
                cardId = cursor.getLong(0), status = CardStatus.valueOf(cursor.getString(1)),
                repeatLevel = cursor.getInt(2), cycleCorrect = cursor.getInt(3), cycleErrors = cursor.getInt(4),
                globalCorrectStreak = cursor.getInt(5), reviewIntervalMillis = cursor.getLong(6), nextReviewAt = cursor.getLong(7),
                successfulReviewCycles = cursor.getInt(8), totalPresentations = cursor.getInt(9), totalCorrect = cursor.getInt(10),
                totalErrors = cursor.getInt(11), enqueuedAt = cursor.getLong(12),
                learningOrigin = LearningOrigin.valueOf(cursor.getString(13)), reviewFirstPending = cursor.getInt(14) != 0,
                cleanCycles = cursor.getInt(15), consolidationStep = cursor.getInt(16),
            )
        }
        val exerciseStats = readableDatabase.rawQuery("""
            SELECT exercise_type, COALESCE(SUM(is_correct), 0),
                   COALESCE(SUM(CASE WHEN is_correct = 0 THEN 1 ELSE 0 END), 0)
            FROM training_answers WHERE card_id = ?
            GROUP BY exercise_type ORDER BY exercise_type
        """.trimIndent(), arrayOf(cardId.toString())).use { cursor ->
            buildList { while (cursor.moveToNext()) add(ExerciseAnswerStats(cursor.getString(0), cursor.getInt(1), cursor.getInt(2))) }
        }
        val dueIn = if (schedule.status == CardStatus.REVIEW_WAITING) (schedule.nextReviewAt - clock.nowMillis()).coerceAtLeast(0) else 0L
        return CardLearningDetails(schedule, dueIn, exerciseStats)
    }

    fun getDashboardStats(): DashboardStats = calculateDashboardStats(clock.nowMillis())

    fun getDetailedLearningStats(languageCode: String = AppLanguage.RUSSIAN.code): DetailedLearningStats {
        val db = readableDatabase
        val now = clock.nowMillis()
        val periods = ru.kuzmin.hanzi.training.StatisticsPeriods(now)
        val todayStart = periods.start(1)
        fun scalar(query: String, args: Array<String> = emptyArray()): Int = db.rawQuery(query, args).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
        val firstActivity = db.rawQuery("SELECT MIN(value) FROM (SELECT MIN(answered_at) AS value FROM training_attempts UNION ALL SELECT MIN(happened_at) AS value FROM learning_events)", null).use {
            if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
        }
        val daysSinceStart = firstActivity?.let(periods::daysSince) ?: 1
        fun period(start: Long, days: Int): PeriodLearningStats {
            val args = arrayOf(start.toString())
            val exercises = scalar("SELECT COUNT(*) FROM training_attempts WHERE answered_at >= CAST(? AS INTEGER) AND answered_at <= $now", args)
            val correct = scalar("SELECT COUNT(*) FROM training_attempts WHERE answered_at >= CAST(? AS INTEGER) AND answered_at <= $now AND is_correct = 1", args)
            val errors = exercises - correct
            val newCards = scalar("SELECT COUNT(DISTINCT card_id) FROM learning_events WHERE event_type = 'NEW_WORD' AND happened_at >= ?", args)
            val learned = scalar("SELECT COUNT(DISTINCT card_id) FROM learning_events WHERE event_type = 'LEARNED_WORD' AND happened_at >= ?", args)
            val learnedFromNew = scalar("""
                SELECT COUNT(DISTINCT n.card_id) FROM learning_events n
                JOIN learning_events l ON l.card_id = n.card_id AND l.event_type = 'LEARNED_WORD' AND l.happened_at >= ?
                WHERE n.event_type = 'NEW_WORD' AND n.happened_at >= ?
            """.trimIndent(), arrayOf(start.toString(), start.toString()))
            val reviews = scalar("SELECT COUNT(*) FROM successful_review_events WHERE happened_at >= ?", args)
            return PeriodLearningStats(days, exercises, correct, errors, newCards, learned, learnedFromNew, reviews)
        }
        val weekDays = 7
        val monthDays = 30
        val today = period(todayStart, 1)
        val week = period(periods.start(weekDays), weekDays)
        val month = period(periods.start(monthDays), monthDays)
        val allTime = period(firstActivity?.let(periods::dayStart) ?: todayStart, daysSinceStart)
        val dictionaryStats = getSets().map { set ->
            val setArgs = arrayOf(set.id.toString())
            val exercises = scalar("SELECT COUNT(*) FROM dictionary_attempts WHERE set_id = ?", setArgs)
            val correct = scalar("SELECT COUNT(*) FROM dictionary_attempts WHERE set_id = ? AND is_correct = 1", setArgs)
            val newCards = scalar("""
                SELECT COUNT(DISTINCT e.card_id) FROM card_set_entries e JOIN learning_events l ON l.card_id = e.card_id
                WHERE e.set_id = ? AND l.event_type = 'NEW_WORD'
            """.trimIndent(), setArgs)
            val learned = scalar("""
                SELECT COUNT(DISTINCT e.card_id) FROM card_set_entries e JOIN learning_events l ON l.card_id = e.card_id
                WHERE e.set_id = ? AND l.event_type = 'LEARNED_WORD'
            """.trimIndent(), setArgs)
            val reviews = scalar("SELECT COUNT(*) FROM successful_review_events WHERE set_id = ?", setArgs)
            val newQueue = scalar("SELECT COUNT(*) FROM card_set_entries e JOIN card_scheduler s ON s.card_id = e.card_id WHERE e.set_id = ? AND s.status = 'NEW'", setArgs)
            val learning = scalar("SELECT COUNT(*) FROM card_set_entries e JOIN card_scheduler s ON s.card_id = e.card_id WHERE e.set_id = ? AND s.status = 'LEARNING'", setArgs)
            val waiting = scalar("SELECT COUNT(*) FROM card_set_entries e JOIN card_scheduler s ON s.card_id = e.card_id WHERE e.set_id = ? AND s.status = 'REVIEW_WAITING' AND s.next_review_at > $now", setArgs)
            val due = scalar("SELECT COUNT(*) FROM card_set_entries e JOIN card_scheduler s ON s.card_id = e.card_id WHERE e.set_id = ? AND s.status = 'REVIEW_WAITING' AND s.next_review_at <= $now", setArgs)
            val mastered = scalar("SELECT COUNT(*) FROM card_set_entries e JOIN card_scheduler s ON s.card_id = e.card_id WHERE e.set_id = ? AND s.status = 'MASTERED'", setArgs)
            DictionaryLearningStats(set.name, exercises, correct, exercises - correct, newCards, learned, reviews, newQueue, learning, waiting, due, mastered)
        }
        val exerciseStats = db.rawQuery("""
            SELECT exercise_type, SUM(is_correct), SUM(CASE WHEN is_correct = 0 THEN 1 ELSE 0 END)
            FROM training_attempts GROUP BY exercise_type ORDER BY COUNT(*) DESC, exercise_type
        """.trimIndent(), null).use { cursor ->
            buildList { while (cursor.moveToNext()) add(ExerciseAnswerStats(cursor.getString(0), cursor.getInt(1), cursor.getInt(2))) }
        }
        val difficultCards = db.rawQuery("""
            SELECT c.id, c.hanzi, c.pinyin, COALESCE(NULLIF(t.translation, ''), c.translation), c.note, c.part_of_speech, c.is_system,
                   SUM(CASE WHEN a.is_correct = 0 THEN 1 ELSE 0 END) AS errors, COUNT(*) AS attempts
            FROM training_answers a JOIN cards c ON c.id = a.card_id
            LEFT JOIN card_translations t ON t.card_id = c.id AND t.language_code = ?
            WHERE a.answered_at >= ? AND a.is_correct = 0
            GROUP BY c.id ORDER BY errors DESC, attempts DESC, c.hanzi LIMIT 5
        """.trimIndent(), arrayOf(languageCode, periods.start(month.dayCount).toString())).use { cursor ->
            buildList { while (cursor.moveToNext()) add(DifficultyCard(
                HanziCard(cursor.getLong(0), cursor.getString(1), cursor.getString(2), cursor.getString(3), cursor.getString(4), cursor.getString(5), isSystem = cursor.getInt(6) != 0),
                cursor.getInt(7), cursor.getInt(8),
            )) }
        }
        return DetailedLearningStats(today, week, month, allTime, dictionaryStats, exerciseStats, difficultCards)
    }

    private fun valuesOf(vararg pairs: Pair<String, Any>): ContentValues = ContentValues().apply {
        pairs.forEach { (key, value) ->
            when (value) {
                is String -> put(key, value)
                is Long -> put(key, value)
                is Int -> put(key, value)
                is Double -> put(key, value)
            }
        }
    }
}
