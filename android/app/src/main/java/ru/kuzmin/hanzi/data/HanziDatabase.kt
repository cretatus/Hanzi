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

class HanziDatabase(
    private val appContext: Context,
    private val clock: TrainingClock = SystemTrainingClock,
) : SQLiteOpenHelper(appContext, "hanzi.db", null, 39) {
    companion object {
        /** Increase when the bundled HSK or General Chinese catalogue changes. */
        private const val SYSTEM_CATALOG_VERSION = 29
        private const val SYSTEM_CATALOG_VERSION_KEY = "system_catalog_version"
        private const val PROGRESS_EXPORT_FORMAT = "hanzi-progress"
        /**
         * Version 8 adds successful-review history; key-only metadata keeps
         * sets.  The catalogue itself is still deliberately absent from a
         * backup: it always comes from the APK being restored into.
         */
        private const val PROGRESS_EXPORT_VERSION = 11
        private val PHRASE_EXERCISE_TYPES = setOf(
            ExerciseType.SENTENCE_GAP,
            ExerciseType.SENTENCE_ORDER,
            ExerciseType.SENTENCE_MATCH,
            ExerciseType.MINI_TEXT,
            ExerciseType.COLLOCATION,
            ExerciseType.CONFUSABLE_WORDS,
            ExerciseType.SENTENCE_ERROR,
        )
        /** Corrections for incomplete or corrupted translations in bundled sources. */
        private val SYSTEM_CARD_TRANSLATION_CORRECTIONS = mapOf(
            "中\u0000zhōng" to "середина; центр; внутри; среди",
            "中\u0000zhòng" to "попасть в цель; подвергнуться",
            "别1\u0000bié" to "не; не надо; другой",
            "打1\u0000dǎ" to "бить; делать; играть",
            "等1\u0000děng" to "ждать; и так далее",
            "点2\u0000diǎn" to "немного; точка; час",
            "过去1\u0000guòqù" to "проходить; прошлое",
            "花1\u0000huā" to "цветок",
            "花2\u0000huā" to "цветок",
            "面1\u0000miàn" to "сторона; поверхность",
            "站1\u0000zhàn" to "станция; стоять",
            "才1\u0000cái" to "только; лишь",
            "该1\u0000gāi" to "следует; должен",
            "过去2\u0000guòqù" to "проходить; прошлое",
            "会2\u0000huì" to "собрание; встреча",
            "站2\u0000zhàn" to "стоять",
            "乘1\u0000chéng" to "умножать; ехать (на транспорте)",
            "等2\u0000děng" to "ждать; и так далее",
            "两2\u0000liǎng" to "два",
            "生1\u0000shēng" to "рождаться; жизнь",
            "生2\u0000shēng" to "сырой; незрелый",
            "省1\u0000shěng" to "провинция",
            "为1\u0000wéi" to "быть; делать; становиться",
            "之1\u0000zhī" to "из; его; её",
            "转机1\u0000zhuǎnjī" to "пересадка; поворотный момент",
            "作为1\u0000zuòwéi" to "в качестве; действие",
            "本2\u0000běn" to "этот; книга; корень",
            "别2\u0000bié" to "не; не надо; не делай",
            "才2\u0000cái" to "талант; способность",
            "称1\u0000chēng" to "называть; именовать",
            "称2\u0000chēng" to "взвешивать",
            "成年1\u0000chéngnián" to "совершеннолетний; взрослый",
            "调1\u0000diào" to "мелодия; тон",
            "副1\u0000fù" to "вторичный; помощник; счётное слово",
            "面2\u0000miàn" to "лицо; поверхность; сторона",
            "碗\u0000wǎn" to "миска",
            "前面\u0000qiánmiàn" to "впереди; перед",
            "零钱\u0000língqián" to "мелочь; разменные деньги",
            "命1\u0000mìng" to "жизнь; судьба; приказ",
            "批1\u0000pī" to "партия; порция",
            "批2\u0000pī" to "критиковать; одобрять",
            "签1\u0000qiān" to "подписывать; подпись",
            "升1\u0000shēng" to "подниматься; литр",
            "省2\u0000shěng" to "экономить; беречь",
            "所1\u0000suǒ" to "место; учреждение",
            "为2\u0000wéi" to "быть; делать; становиться",
            "喂2\u0000wèi" to "кормить",
            "支1\u0000zhī" to "ветвь; поддерживать; счётное слово",
            "乘2\u0000chéng" to "умножать; ехать (на транспорте)",
            "副2\u0000fù" to "вторичный; помощник; счётное слово",
            "该2\u0000gāi" to "следует; должен",
            "局1\u0000jú" to "бюро; ситуация; партия",
            "局2\u0000jú" to "бюро; ситуация; партия",
            "料1\u0000liào" to "материал; ожидать",
            "料2\u0000liào" to "материал; ожидать",
            "露1\u0000lù" to "роса; показывать; обнажать",
            "升2\u0000shēng" to "подниматься; литр",
            "所2\u0000suǒ" to "место; учреждение",
            "则1\u0000zé" to "правило; тогда",
            "支2\u0000zhī" to "ветвь; поддерживать; счётное слово",
            "还是\u0000háishi" to "или",
            "比\u0000bǐ" to "сравнивать; чем",
            "出\u0000chū" to "выходить; появляться",
            "出来\u0000chūlái" to "выходить; появляться",
            "次\u0000cì" to "раз; случай",
            "得\u0000de" to "структурная частица дополнения",
            "地\u0000de" to "структурная частица обстоятельства",
            "过\u0000guò" to "проходить; проводить (время)",
            "过\u0000guo" to "частица опыта",
            "告诉\u0000gàosu" to "говорить; сообщать",
            "个子\u0000gèzi" to "рост; телосложение",
            "过年\u0000guònián" to "праздновать Китайский Новый год",
            "花2\u0000huā" to "тратить (деньги)",
            "介绍\u0000jièshào" to "представлять; знакомить",
            "考\u0000kǎo" to "сдавать экзамен; проверять",
            "快要\u0000kuàiyào" to "скоро; вот-вот",
            "累\u0000lèi" to "уставший; уставать",
            "离\u0000lí" to "от; на расстоянии от",
            "旁边\u0000pángbiān" to "рядом; возле",
            "上网\u0000shàngwǎng" to "выходить в интернет",
            "手表\u0000shǒubiǎo" to "наручные часы",
            "舒服\u0000shūfu" to "удобный; хорошо себя чувствовать",
            "条\u0000tiáo" to "счётное слово для длинных предметов; полоса; пункт",
            "完\u0000wán" to "закончить; завершиться",
            "万\u0000wàn" to "десять тысяч",
            "往\u0000wǎng" to "в направлении; к",
            "位\u0000wèi" to "место; вежливое счётное слово для людей",
            "希望\u0000xīwàng" to "надеяться; надежда",
            "阴\u0000yīn" to "пасмурный; облачно",
            "右\u0000yòu" to "правый",
            "右边\u0000yòubian" to "справа; правая сторона",
            "姓名\u0000xìngmíng" to "имя и фамилия",
            "药\u0000yào" to "лекарство; медикамент",
            "着\u0000zhe" to "частица длительности действия",
            "正\u0000zhèng" to "как раз; ровно",
            "这么\u0000zhème" to "так; настолько",
            "最\u0000zuì" to "самый; наиболее",
            "左\u0000zuǒ" to "левый",
            "左边\u0000zuǒbian" to "слева; левая сторона",
            "差\u0000chà" to "плохой; недостающий",
            "常见\u0000cháng jiàn" to "часто встречающийся",
            "打扫\u0000dǎsǎo" to "убирать; подметать",
            "大人\u0000dàren" to "взрослый",
            "担心\u0000dānxīn" to "беспокоиться",
            "得\u0000dé" to "получить",
            "的话\u0000dehuà" to "если (условная частица)",
            "得\u0000děi" to "должен; нужно",
            "丢\u0000diū" to "терять",
            "放学\u0000fàngxué" to "заканчивать занятия",
            "封\u0000fēng" to "запечатывать; счётное слово для писем",
            "感冒\u0000gǎnmào" to "простуда; простудиться",
            "干\u0000gàn" to "делать; работать",
            "更\u0000gèng" to "более; ещё",
            "关注\u0000guānzhù" to "обращать внимание; следить",
            "过节\u0000guòjié" to "праздновать праздник",
            "后年\u0000hòunián" to "через два года",
            "还\u0000huán" to "ещё; также",
            "检票\u0000jiǎnpiào" to "проверять билеты",
            "脚\u0000jiǎo" to "нога (ступня)",
            "节\u0000jié" to "праздник; раздел",
            "斤\u0000jīn" to "мера веса (цзинь)",
            "可\u0000kě" to "можно; возможно",
            "凉快\u0000liángkuai" to "прохладно",
            "留学生\u0000liúxuéshēng" to "иностранный студент; студент, обучающийся за рубежом",
            "毛\u0000máo" to "волосы; перья; мао (денежная единица)",
            "男生\u0000nánshēng" to "ученик-мальчик; студент мужского пола",
            "难题\u0000nántí" to "трудная задача",
            "难听\u0000nántīng" to "неприятный на слух",
            "女生\u0000nǚshēng" to "ученица; студентка",
            "起\u0000qǐ" to "вставать; подниматься",
            "请客\u0000qǐngkè" to "угощать; приглашать в гости",
            "扫\u0000sǎo" to "подметать",
            "上衣\u0000shàngyī" to "верхняя одежда; куртка",
            "腿\u0000tuǐ" to "нога (бедро, голень)",
            "外地\u0000wàidì" to "другой город; другая провинция",
            "小区\u0000xiǎoqū" to "жилой квартал; микрорайон",
            "心里\u0000xīnlǐ" to "в душе; в сердце",
            "养\u0000yǎng" to "растить; содержать",
            "以外\u0000yǐwài" to "кроме; за исключением",
            "以为\u0000yǐwéi" to "думать; полагать",
            "一般\u0000yìbān" to "обычный; общий",
            "一边\u0000yìbiān" to "одна сторона; одновременно",
            "越\u0000yuè" to "пересекать; превосходить",
            "张\u0000zhāng" to "счётное слово для плоских предметов",
            "长\u0000zhǎng" to "старший; руководитель; расти",
            "只要\u0000zhǐyào" to "лишь бы; при условии что",
            "注意\u0000zhùyì" to "обращать внимание",
        )
        /** Curated English meanings for HSK-2, keyed by the source word and its reading. */
        private val HSK_TWO_ENGLISH_TRANSLATION_CORRECTIONS = mapOf(
            "班\u0000bān" to "class; team; work shift",
            "帮\u0000bāng" to "to help; to assist",
            "包\u0000bāo" to "package; bag; to wrap",
            "比\u0000bǐ" to "to compare; than",
            "别1\u0000bié" to "do not; don't",
            "不错\u0000búcuò" to "not bad; pretty good",
            "词\u0000cí" to "word",
            "次\u0000cì" to "time; occurrence",
            "从\u0000cóng" to "from",
            "错\u0000cuò" to "wrong; mistake",
            "打1\u0000dǎ" to "to hit; to do",
            "得\u0000de" to "complement particle",
            "等1\u0000děng" to "to wait; and so on",
            "点2\u0000diǎn" to "dot; point",
            "高\u0000gāo" to "tall; high",
            "告诉\u0000gàosu" to "to tell; to inform",
            "过\u0000guò" to "to pass; to spend (time)",
            "过\u0000guo" to "experiential aspect particle",
            "过去1\u0000guòqù" to "past; to go past",
            "还是\u0000háishi" to "or",
            "花1\u0000huā" to "flower",
            "花2\u0000huā" to "to spend (money or time)",
            "教\u0000jiāo" to "to teach",
            "酒店\u0000jiǔdiàn" to "hotel",
            "考\u0000kǎo" to "to take an exam; to test",
            "累\u0000lèi" to "tired",
            "离\u0000lí" to "to leave; from; away from",
            "里面\u0000lǐmiàn" to "inside",
            "楼\u0000lóu" to "building; floor",
            "路\u0000lù" to "road; way",
            "门\u0000mén" to "door",
            "面1\u0000miàn" to "side; face; surface",
            "拿\u0000ná" to "to take; to hold",
            "鸟\u0000niǎo" to "bird",
            "妻子\u0000qīzi" to "wife",
            "时\u0000shí" to "time; hour",
            "题\u0000tí" to "question; problem",
            "条\u0000tiáo" to "measure word for long, thin objects; strip; item",
            "万\u0000wàn" to "ten thousand",
            "位\u0000wèi" to "place; polite measure word for people",
            "笑\u0000xiào" to "to laugh",
            "姓\u0000xìng" to "surname; to be surnamed",
            "姓名\u0000xìngmíng" to "full name",
            "药\u0000yào" to "medicine; drug",
            "阴\u0000yīn" to "overcast; cloudy",
            "游\u0000yóu" to "to travel; to tour",
            "鱼\u0000yú" to "fish",
            "站1\u0000zhàn" to "station; stop",
            "着\u0000zhe" to "aspect particle indicating an ongoing state",
            "正\u0000zhèng" to "just; exactly",
            "周\u0000zhōu" to "week",
            "最\u0000zuì" to "most",
            "左\u0000zuǒ" to "left",
        )
        /** Curated English meanings for HSK-3, keyed by the displayed word and reading. */
        private val HSK_THREE_ENGLISH_TRANSLATION_CORRECTIONS = mapOf(
            "该1\u0000gāi" to "should; must",
            "得\u0000dé" to "to get; to obtain",
            "得\u0000děi" to "must; have to",
            "的话\u0000dehuà" to "if (conditional particle)",
            "差\u0000chà" to "bad; lacking",
            "常见\u0000chángjiàn" to "common",
            "打扫\u0000dǎsǎo" to "to clean; to sweep",
            "大人\u0000dàrén" to "adult",
            "担心\u0000dānxīn" to "to worry",
            "丢\u0000diū" to "to lose",
            "放学\u0000fàngxué" to "to finish school",
            "封\u0000fēng" to "to seal; measure word for letters",
            "感冒\u0000gǎnmào" to "cold (illness); to catch a cold",
            "干\u0000gàn" to "to do; to work",
            "更\u0000gèng" to "more; even more",
            "关注\u0000guānzhù" to "to pay attention to; to follow",
            "过节\u0000guòjié" to "to celebrate a festival",
            "后年\u0000hòunián" to "the year after next",
            "还\u0000hái" to "still; also",
            "检票\u0000jiǎnpiào" to "to check tickets",
            "脚\u0000jiǎo" to "foot",
            "节\u0000jié" to "festival; section",
            "斤\u0000jīn" to "jin (weight unit)",
            "可\u0000kě" to "can; may",
            "凉快\u0000liángkuai" to "cool (weather)",
            "留学生\u0000liúxuéshēng" to "international student; overseas student",
            "毛\u0000máo" to "hair; feather; mao",
            "男生\u0000nánshēng" to "male student",
            "难题\u0000nántí" to "difficult problem",
            "难听\u0000nántīng" to "unpleasant to hear",
            "女生\u0000nǚshēng" to "female student",
            "起\u0000qǐ" to "to rise; to get up",
            "请客\u0000qǐngkè" to "to treat; to invite",
            "扫\u0000sǎo" to "to sweep",
            "上衣\u0000shàngyī" to "upper garment; jacket",
            "腿\u0000tuǐ" to "leg",
            "外地\u0000wàidì" to "another city or province; out of town",
            "小区\u0000xiǎoqū" to "residential area",
            "心里\u0000xīnlǐ" to "in one's heart",
            "养\u0000yǎng" to "to raise; to support",
            "以外\u0000yǐwài" to "except; besides",
            "以为\u0000yǐwéi" to "to think; to believe",
            "一般\u0000yìbān" to "general; ordinary",
            "一边\u0000yìbiān" to "one side; at the same time",
            "越\u0000yuè" to "to cross; to exceed",
            "张\u0000zhāng" to "measure word for flat objects",
            "长\u0000zhǎng" to "elder; leader; to grow",
            "只要\u0000zhǐyào" to "as long as; provided that",
            "注意\u0000zhùyì" to "to pay attention to",
        )
        /** Readings normalized after loading the source catalogue. */
        private val SYSTEM_CARD_PINYIN_CORRECTIONS = mapOf(
            "常见\u0000cháng jiàn" to "chángjiàn",
            "大人\u0000dàren" to "dàrén",
            "还\u0000huán" to "hái",
        )
        private val PROGRESS_TABLES = listOf(
            "card_sets", "cards", "card_set_entries", "card_progress", "card_scheduler",
            "training_answers", "training_settings", "training_session", "dictionary_phrases",
            "dictionary_phrase_cards", "card_translations", "phrase_translations", "application_settings", "writing_progress", "learning_events", "phrase_presentations", "phrase_answer_stats", "phrase_learning_progress", "phrase_order_progress", "phrase_card_training_progress", "successful_review_events",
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
        createPhraseTables(db)
        createPhraseTranslationsTable(db)
        createCardTranslationsTable(db)
        createApplicationSettingsTable(db)
        createWritingProgressTable(db)
        createLearningEventsTable(db)
        createPhrasePresentationsTable(db)
        createPhraseAnswerStatsTable(db)
        createPhraseLearningProgressTable(db)
        createPhraseOrderProgressTable(db)
        createPhraseCardTrainingProgressTable(db)
        createSuccessfulReviewEventsTable(db)
        seedHskSets(db)
        applySystemCardPinyinCorrections(db)
        seedGeneralChineseSet(db)
        ensureExtraSet(db)
        seedEnglishTranslations(db)
        seedCurriculumTranslations(db)
        applySystemEnglishTranslationCorrections(db)
        seedHskPhrases(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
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
        if (oldVersion < 3) seedHskSets(db)
        seedGeneralChineseSet(db)
        ensureExtraSet(db)
        if (oldVersion < 14) seedEnglishTranslations(db)
        seedHskPhrases(db)
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        if (!db.isReadOnly) {
            syncSystemCatalogIfNeeded(db)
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

    /** Consecutive correct sentence-order answers control its gradual distractors. */
    private fun createPhraseOrderProgressTable(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS phrase_order_progress (
                phrase_id INTEGER PRIMARY KEY,
                correct_streak INTEGER NOT NULL DEFAULT 0,
                FOREIGN KEY (phrase_id) REFERENCES dictionary_phrases(id) ON DELETE CASCADE
            )
        """.trimIndent())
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
                FOREIGN KEY (card_id) REFERENCES cards(id) ON DELETE CASCADE
            )
        """.trimIndent())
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
                session_question_limit INTEGER NOT NULL
            )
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
                card_id INTEGER NOT NULL,
                hanzi TEXT NOT NULL,
                required_tail_strokes INTEGER NOT NULL DEFAULT 1,
                PRIMARY KEY (card_id, hanzi),
                FOREIGN KEY (card_id) REFERENCES cards(id) ON DELETE CASCADE
            )
        """.trimIndent())
    }

    private fun seedHskSets(db: SQLiteDatabase) {
        val exists = db.rawQuery("SELECT 1 FROM card_sets WHERE name = 'HSK-1' LIMIT 1", null).use { it.moveToFirst() }
        if (exists) return
        val sets = appContext.assets.open("hsk_seed.json").bufferedReader().use { JSONArray(it.readText()) }
        db.beginTransaction()
        try {
            for (index in 0 until sets.length()) {
                val set = sets.getJSONObject(index)
                val setId = db.insert("card_sets", null, valuesOf(
                    "name" to set.getString("name"),
                    "description" to set.getString("description"),
                    "created_at" to clock.nowMillis(),
                    "is_read_only" to 1,
                ))
                val cards = set.getJSONArray("cards")
                for (cardIndex in 0 until cards.length()) {
                    val card = cards.getJSONObject(cardIndex)
                    val hanzi = card.getString("hanzi")
                    val pinyin = primaryPinyin(card.getString("pinyin"))
                    addCard(db, setId, hanzi, pinyin, systemCardTranslation(hanzi, pinyin, card.getString("translation")), "", isSystem = true)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Installs the compact offline frequency dictionary once, without altering user data. */
    private fun seedGeneralChineseSet(db: SQLiteDatabase) {
        val exists = db.rawQuery("SELECT 1 FROM card_sets WHERE name = 'Общий китайский' LIMIT 1", null).use { it.moveToFirst() }
        if (exists) return
        val source = appContext.assets.open("general_chinese_seed.json").bufferedReader().use { it.readText() }
        val dictionary = org.json.JSONObject(source)
        // SQLiteOpenHelper already wraps creation and schema upgrades in one
        // transaction.  Keeping this method transaction-free avoids nesting a
        // transaction during an upgrade and makes the complete seed atomic.
        val setId = db.insert("card_sets", null, valuesOf(
            "name" to dictionary.getString("name"),
            "description" to dictionary.getString("description"),
            "created_at" to clock.nowMillis(),
            "is_read_only" to 1,
        ))
        val cards = dictionary.getJSONArray("cards")
        for (index in 0 until cards.length()) {
            val card = cards.getJSONObject(index)
            addCard(
                db = db, setId = setId,
                hanzi = card.getString("hanzi"), pinyin = card.getString("pinyin"),
                translation = card.getString("translation"), note = "",
                partOfSpeech = card.optString("partOfSpeech"), isSystem = true,
            )
        }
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

    /** Adds English definitions to bundled system cards without changing Russian or user data. */
    private fun seedEnglishTranslations(db: SQLiteDatabase) {
        val source = appContext.assets.open("english_translations_seed.json").bufferedReader().use { it.readText() }
        val translations = org.json.JSONObject(source).getJSONArray("translations")
        for (index in 0 until translations.length()) {
            val entry = translations.getJSONObject(index)
            db.execSQL(
                """
                INSERT OR IGNORE INTO card_translations(card_id, language_code, translation)
                SELECT id, 'en', ? FROM cards
                WHERE hanzi = ? AND is_system = 1
                """.trimIndent(),
                arrayOf(entry.getString("translation"), entry.getString("hanzi")),
            )
        }
    }

    /**
     * Reconciles read-only dictionaries with the catalogue shipped in the APK.
     * It restores missing cards and links, updates system-owned text, and removes
     * obsolete links from a system dictionary. Card ids that still match stay in
     * place, so scheduling state and answer history are preserved.
     */
    private fun syncSystemCatalogIfNeeded(db: SQLiteDatabase) {
        val installedVersion = db.rawQuery(
            "SELECT value FROM application_settings WHERE key = ?",
            arrayOf(SYSTEM_CATALOG_VERSION_KEY),
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) else 0 }
        if (installedVersion >= SYSTEM_CATALOG_VERSION) return

        val hskSets = appContext.assets.open("hsk_seed.json").bufferedReader().use { JSONArray(it.readText()) }
        val general = appContext.assets.open("general_chinese_seed.json").bufferedReader().use { org.json.JSONObject(it.readText()) }
        db.beginTransaction()
        try {
            for (index in 0 until hskSets.length()) {
                val set = hskSets.getJSONObject(index)
                syncSystemSet(db, set.getString("name"), set.getString("description"), set.getJSONArray("cards"))
            }
            syncSystemSet(db, general.getString("name"), general.getString("description"), general.getJSONArray("cards"))
            applySystemCardPinyinCorrections(db)
            syncEnglishTranslations(db)
            seedCurriculumTranslations(db)
            applySystemEnglishTranslationCorrections(db)
            seedHskPhrases(db)
            db.insertWithOnConflict(
                "application_settings", null,
                valuesOf("key" to SYSTEM_CATALOG_VERSION_KEY, "value" to SYSTEM_CATALOG_VERSION.toString()),
                SQLiteDatabase.CONFLICT_REPLACE,
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun syncSystemSet(db: SQLiteDatabase, name: String, description: String, cards: JSONArray) {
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
        for (index in 0 until cards.length()) {
            val seed = cards.getJSONObject(index)
            val hanzi = seed.getString("hanzi")
            val cardId = db.rawQuery(
                """SELECT c.id FROM cards c JOIN card_set_entries e ON e.card_id = c.id
                   WHERE e.set_id = ? AND c.hanzi = ? LIMIT 1""",
                arrayOf(setId.toString(), hanzi),
            ).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L }
            val pinyin = primaryPinyin(seed.getString("pinyin"))
            val translation = systemCardTranslation(hanzi, pinyin, seed.getString("translation"))
            val partOfSpeech = seed.optString("partOfSpeech")
            if (cardId == 0L) {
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
            }
        }
    }

    private fun systemCardTranslation(hanzi: String, pinyin: String, seedTranslation: String): String =
        SYSTEM_CARD_TRANSLATION_CORRECTIONS["$hanzi\u0000$pinyin"] ?: seedTranslation

    /** Normalizes a few readings that are inconsistent in the bundled source. */
    private fun applySystemCardPinyinCorrections(db: SQLiteDatabase) {
        SYSTEM_CARD_PINYIN_CORRECTIONS.forEach { (key, correctedPinyin) ->
            val (hanzi, sourcePinyin) = key.split("\u0000", limit = 2)
            db.update(
                "cards",
                valuesOf("pinyin" to correctedPinyin),
                "hanzi = ? AND pinyin = ? AND is_system = 1",
                arrayOf(hanzi, sourcePinyin),
            )
        }
    }

    /** Overrides generic dictionary glosses with meanings curated for the HSK curriculum. */
    private fun applySystemEnglishTranslationCorrections(db: SQLiteDatabase) {
        mapOf(
            "HSK-2" to HSK_TWO_ENGLISH_TRANSLATION_CORRECTIONS,
            "HSK-3" to HSK_THREE_ENGLISH_TRANSLATION_CORRECTIONS,
        ).forEach { (setName, corrections) ->
            corrections.forEach { (key, translation) ->
                val (hanzi, pinyin) = key.split("\u0000", limit = 2)
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO card_translations(card_id, language_code, translation)
                    SELECT c.id, 'en', ?
                    FROM cards c
                    JOIN card_set_entries e ON e.card_id = c.id
                    JOIN card_sets s ON s.id = e.set_id
                    WHERE s.name = ? AND c.hanzi = ? AND c.pinyin = ? AND c.is_system = 1
                    """.trimIndent(),
                    arrayOf(translation, setName, hanzi, pinyin),
                )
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

        // The old HSK-1 source remains valid; all new levels use the shared format and declare hskLevel.
        val phraseSeeds = buildList<Pair<Int, JSONObject>> {
            listOf(
                "hsk1_phrases_seed.json" to 1,
                "hsk1_context_pack_01.json" to null,
                "hsk1_source_phrases.json" to 1,
                "hsk2_source_phrases.json" to 2,
                "hsk3_source_phrases.json" to 3,
                "hsk4_source_phrases.json" to 4,
                "hsk4_hsk3_rejected_phrases.json" to 4,
                "hsk5_source_phrases.json" to 5,
                "hsk6_source_phrases.json" to 6,
                "hsk_context_exercises_seed.json" to null,
                "hsk3_context_pack_01.json" to null,
            ).forEach { (assetName, defaultLevel) ->
                val root = appContext.assets.open(assetName).bufferedReader().use { JSONObject(it.readText()) }
                val phrases = root.getJSONArray("phrases")
                for (index in 0 until phrases.length()) {
                    val item = phrases.getJSONObject(index)
                    val level = item.optInt("hskLevel", defaultLevel ?: 0)
                    require(level in 1..6) { "У фразы ${item.optString("textKey")} указан недопустимый уровень HSK: $level" }
                    // "请听：<слово>" и "请读：<слово>" — это служебные
                    // подсказки, а не учебные фразы. Такие записи не должны
                    // попадать в словарь фраз или использоваться в упражнениях.
                    if (!item.optString("content").trim().matches(Regex("^请(?:听|读)[：:].+[。.!！]?$"))) {
                        add(level to item)
                    }
                }
            }
        }
        phraseSeeds.map { it.first }.distinct().forEach { level ->
            db.delete(
                "dictionary_phrases",
                "set_id = ? AND text_key LIKE ?",
                arrayOf(setIdsByLevel.getValue(level).toString(), "H${level}_%"),
            )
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
                    val key = "${normalizedHanziKey(cursor.getString(1))}\u0000${normalizedPinyinKey(cursor.getString(2))}"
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
            val phraseId = db.insertWithOnConflict("dictionary_phrases", null, valuesOf(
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
            ), SQLiteDatabase.CONFLICT_REPLACE).also { id ->
                check(id != -1L) { "Не удалось сохранить фразу ${item.getString("textKey")}:${item.getInt("number")}" }
            }
            db.insertOrThrow("phrase_translations", null, valuesOf(
                "phrase_id" to phraseId, "language_code" to AppLanguage.RUSSIAN.code,
                "translation" to item.getString("translation"),
            ))
            db.insertOrThrow("phrase_translations", null, valuesOf(
                "phrase_id" to phraseId, "language_code" to AppLanguage.ENGLISH.code,
                "translation" to item.optString("translationEn").ifBlank {
                    if (level == 1) hsk1EnglishTranslation(item.getString("textKey"), item.getInt("number"))
                    // The checked source corpora currently provide Russian
                    // translations only.  Keep the phrase usable in the
                    // English UI until a curated English translation is
                    // supplied instead of aborting database initialization.
                    else item.getString("translation")
                },
            ))
            val keys = item.getJSONArray("cardKeys")
            val cardIds = buildList {
                for (keyIndex in 0 until keys.length()) {
                    val key = keys.getJSONObject(keyIndex)
                    val label = "${key.getString("hanzi")} + ${key.getString("pinyin")}" 
                    val cardIdsForKey = cardsByKey["${normalizedHanziKey(key.getString("hanzi"))}\u0000${normalizedPinyinKey(key.getString("pinyin"))}"]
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

    private fun hsk1EnglishTranslation(textKey: String, number: Int): String = when ("$textKey:$number") {
        "H1_INTRO_01:1" -> "Hello! I am a teacher."
        "H1_INTRO_01:2" -> "What is your name?"
        "H1_INTRO_01:3" -> "I am very happy to meet you."
        "H1_FAMILY_01:1" -> "There are four people in my family."
        "H1_FAMILY_01:2" -> "Dad and Mum are at home."
        "H1_FAMILY_01:3" -> "I have a younger brother and an older sister."
        "H1_SCHOOL_01:1" -> "I study Chinese at school."
        "H1_SCHOOL_01:2" -> "Does the teacher have a lesson today?"
        "H1_SCHOOL_01:3" -> "We finish class at three in the afternoon."
        "H1_DAY_01:1" -> "It is Sunday today, and the weather is very good."
        "H1_DAY_01:2" -> "It is very cold outside. Did you put on clothes?"
        "H1_DAY_01:3" -> "I want to watch a film at home."
        "H1_FOOD_01:1" -> "I would like tea. Would you like water?"
        "H1_FOOD_01:2" -> "I would like to eat rice and dishes."
        "H1_FOOD_01:3" -> "The baozi at this restaurant are very tasty."
        "H1_SHOP_01:1" -> "How much is this apple?"
        "H1_SHOP_01:2" -> "Ten yuan? That is too expensive."
        "H1_SHOP_01:3" -> "Then I will buy two."
        "H1_TRAVEL_01:1" -> "How do you get to the company?"
        "H1_TRAVEL_01:2" -> "I am going to school by train."
        "H1_TRAVEL_01:3" -> "Excuse me, where is the shop?"
        "H1_CALL_01:1" -> "Hello, what are you doing?"
        "H1_CALL_01:2" -> "I am calling a friend right now."
        "H1_CALL_01:3" -> "See you this evening!"
        "H1_HEALTH_01:1" -> "What is wrong?"
        "H1_HEALTH_01:2" -> "I am ill."
        "H1_HEALTH_01:3" -> "You are going to the hospital to see a doctor."
        else -> ""
    }

    private fun syncEnglishTranslations(db: SQLiteDatabase) {
        db.execSQL("""
            DELETE FROM card_translations
            WHERE language_code = 'en' AND card_id IN (SELECT id FROM cards WHERE is_system = 1)
        """.trimIndent())
        val source = appContext.assets.open("english_translations_seed.json").bufferedReader().use { it.readText() }
        val translations = org.json.JSONObject(source).getJSONArray("translations")
        for (index in 0 until translations.length()) {
            val entry = translations.getJSONObject(index)
            db.execSQL(
                """
                INSERT OR IGNORE INTO card_translations(card_id, language_code, translation)
                SELECT id, 'en', ? FROM cards WHERE hanzi = ? AND is_system = 1
                """.trimIndent(),
                arrayOf(entry.getString("translation"), entry.getString("hanzi")),
            )
        }
    }

    /**
     * Applies curriculum-specific meanings after the general dictionary has been seeded.
     *
     * A word can have several valid dictionary meanings.  The general catalogue is useful
     * as a fallback, whereas an HSK exercise must show the meaning taught at that level.
     * The JSON format is deliberately language-neutral: adding a new UI language only
     * requires rows with its language code, without a schema or application-code change.
     */
    private fun seedCurriculumTranslations(db: SQLiteDatabase) {
        val source = appContext.assets.open("hsk_translations_seed.json").bufferedReader().use { it.readText() }
        val translations = JSONObject(source).getJSONArray("translations")
        for (index in 0 until translations.length()) {
            val entry = translations.getJSONObject(index)
            db.execSQL(
                """
                INSERT OR REPLACE INTO card_translations(card_id, language_code, translation)
                SELECT c.id, ?, ?
                FROM cards c
                JOIN card_set_entries e ON e.card_id = c.id
                JOIN card_sets s ON s.id = e.set_id
                WHERE s.name = ? AND c.hanzi = ? AND c.is_system = 1
                """.trimIndent(),
                arrayOf(
                    entry.getString("language"), entry.getString("translation"),
                    entry.getString("set"), entry.getString("hanzi"),
                ),
            )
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
    }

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
    fun getAllPhrases(languageCode: String = AppLanguage.RUSSIAN.code): List<DictionaryPhrase> = readableDatabase.rawQuery("""
        SELECT p.id, p.set_id, p.text_key, p.phrase_number, p.content, p.pinyin, COALESCE(NULLIF(pt.translation, ''), p.translation), p.construction, p.exercise_types, p.exercise_data, p.card_exercise_data,
               GROUP_CONCAT(pc.card_id), GROUP_CONCAT(c.hanzi, '、')
        FROM dictionary_phrases p
        LEFT JOIN dictionary_phrase_cards pc ON pc.phrase_id = p.id
        LEFT JOIN cards c ON c.id = pc.card_id
        LEFT JOIN phrase_translations pt ON pt.phrase_id = p.id AND pt.language_code = ?
        GROUP BY p.id
        ORDER BY p.set_id, p.text_key COLLATE NOCASE, p.phrase_number
    """.trimIndent(), arrayOf(languageCode)).use { cursor ->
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

    fun savePhrase(phrase: DictionaryPhrase, cardIds: List<Long>): Long {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val values = valuesOf(
                "set_id" to phrase.setId, "text_key" to phrase.textKey, "phrase_number" to phrase.number,
                "content" to phrase.content, "pinyin" to phrase.pinyin, "translation" to phrase.translation,
                "construction" to phrase.construction, "exercise_types" to phrase.exerciseTypes.intersect(PHRASE_EXERCISE_TYPES).joinToString(",") { it.name },
                "exercise_data" to phrase.exerciseData.filterKeys { it in PHRASE_EXERCISE_TYPES }.let(::phraseExerciseDataJson),
                "card_exercise_data" to JSONObject().apply { phrase.cardExerciseData.forEach { (cardKey, data) -> put(cardKey, phraseExerciseDataJson(data.filterKeys { it in PHRASE_EXERCISE_TYPES })) } }.toString(),
            )
            val phraseId = if (phrase.id == 0L) db.insertOrThrow("dictionary_phrases", null, values) else {
                db.update("dictionary_phrases", values, "id = ?", arrayOf(phrase.id.toString()))
                phrase.id
            }
            db.delete("dictionary_phrase_cards", "phrase_id = ?", arrayOf(phraseId.toString()))
            db.insertWithOnConflict("phrase_translations", null, valuesOf("phrase_id" to phraseId, "language_code" to AppLanguage.RUSSIAN.code, "translation" to phrase.translation), SQLiteDatabase.CONFLICT_REPLACE)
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

    /**
     * The selected personal dictionary is an additional source of new cards.
     * It is deliberately not a replacement for the HSK course: when its new
     * cards are exhausted, the regular HSK order resumes automatically.
     */
    fun getTrainingCards(
        firstHskLevel: Int,
        languageCode: String = AppLanguage.RUSSIAN.code,
        learningUserSetId: Long? = null,
    ): List<HanziCard> {
        val preferredCardIds = learningUserSetId?.let { setId ->
            readableDatabase.rawQuery(
                "SELECT card_id FROM card_set_entries WHERE set_id = ?",
                arrayOf(setId.toString()),
            ).use { cursor -> buildSet { while (cursor.moveToNext()) add(cursor.getLong(0)) } }
        }.orEmpty()
        return readableDatabase.rawQuery("""
        SELECT c.id, c.hanzi, c.pinyin, COALESCE(NULLIF(ct.translation, ''), c.translation), c.note,
               COALESCE(p.correct_answers, 0), COALESCE(p.wrong_answers, 0)
        FROM cards c
        JOIN card_set_entries e ON e.card_id = c.id
        JOIN card_sets s ON s.id = e.set_id
        LEFT JOIN card_progress p ON p.card_id = c.id
        LEFT JOIN card_translations ct ON ct.card_id = c.id AND ct.language_code = ?
        WHERE (s.name GLOB 'HSK-[0-9]*' AND CAST(SUBSTR(s.name, 5) AS INTEGER) >= ?)
           OR s.id = ?
        ORDER BY CAST(SUBSTR(s.name, 5) AS INTEGER), c.id
    """.trimIndent(), arrayOf(languageCode, firstHskLevel.toString(), (learningUserSetId ?: -1L).toString())).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(HanziCard(
                id = cursor.getLong(0), hanzi = cursor.getString(1), pinyin = cursor.getString(2),
                translation = cursor.getString(3), note = cursor.getString(4),
                correctAnswers = cursor.getInt(5), wrongAnswers = cursor.getInt(6),
            ))
        }
    }.distinctBy { it.id }.sortedWith(
        compareBy<HanziCard> { if (it.id in preferredCardIds) 0 else 1 }
            .thenBy { hskFrequencyRanks[it.hanzi] ?: Int.MAX_VALUE }
            .thenBy { it.id },
    )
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

    /**
     * Words which may safely appear in a sentence exercise.  A lower HSK level
     * is assumed known when the learner deliberately starts above it; otherwise
     * a card becomes known as soon as it enters the working stack or review queue.
     */
    fun getKnownPhraseCards(
        firstHskLevel: Int,
        activeCardIds: Set<Long>,
        languageCode: String = AppLanguage.RUSSIAN.code,
    ): List<HanziCard> {
        val activeClause = activeCardIds.takeIf { it.isNotEmpty() }?.joinToString(",") { "?" }
            ?.let { " OR c.id IN ($it)" }.orEmpty()
        val arguments = buildList {
            add(languageCode)
            add(firstHskLevel.toString())
            activeCardIds.forEach { add(it.toString()) }
        }.toTypedArray()
        return readableDatabase.rawQuery("""
            SELECT DISTINCT c.id, c.hanzi, c.pinyin, COALESCE(NULLIF(ct.translation, ''), c.translation), c.note,
                   COALESCE(p.correct_answers, 0), COALESCE(p.wrong_answers, 0)
            FROM cards c
            LEFT JOIN card_progress p ON p.card_id = c.id
            LEFT JOIN card_translations ct ON ct.card_id = c.id AND ct.language_code = ?
            WHERE c.id IN (
                SELECT e.card_id
                FROM card_set_entries e
                JOIN card_sets s ON s.id = e.set_id
                WHERE s.name GLOB 'HSK-[0-9]*' AND CAST(SUBSTR(s.name, 5) AS INTEGER) < ?
                UNION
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

    /**
     * A phrase is learned only after the configured consecutive correct answers and
     * while every word in it has an active, non-expired review timer.
     */
    fun getLearnedPhraseIds(phraseIds: Collection<Long>, correctAnswersRequired: Int = 3): Set<Long> {
        val ids = phraseIds.distinct()
        if (ids.isEmpty()) return emptySet()
        val placeholders = ids.joinToString(",") { "?" }
        val now = clock.nowMillis()
        return readableDatabase.rawQuery("""
            SELECT phrase.id
            FROM dictionary_phrases phrase
            LEFT JOIN phrase_learning_progress progress ON progress.phrase_id = phrase.id
            LEFT JOIN phrase_order_progress order_progress ON order_progress.phrase_id = phrase.id
            WHERE phrase.id IN ($placeholders)
              AND COALESCE(progress.correct_streak, order_progress.correct_streak, 0) >= ?
              AND EXISTS(SELECT 1 FROM dictionary_phrase_cards link WHERE link.phrase_id = phrase.id)
              AND NOT EXISTS(
                  SELECT 1
                  FROM dictionary_phrase_cards link
                  LEFT JOIN card_scheduler schedule ON schedule.card_id = link.card_id
                  WHERE link.phrase_id = phrase.id
                    AND (schedule.status IS NULL OR schedule.status != 'REVIEW_WAITING' OR schedule.next_review_at <= ?)
              )
        """.trimIndent(), ids.map(Long::toString).toTypedArray() + correctAnswersRequired.coerceIn(1, 10).toString() + now.toString()).use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getLong(0)) }
        }
    }

    fun recordSentenceOrderAnswer(phraseId: Long, correct: Boolean) {
        if (phraseId == 0L) return
        writableDatabase.execSQL(
            "INSERT INTO phrase_order_progress(phrase_id, correct_streak) VALUES(?, ?) " +
                "ON CONFLICT(phrase_id) DO UPDATE SET correct_streak = excluded.correct_streak",
            arrayOf(phraseId, if (correct) getSentenceOrderStreak(phraseId) + 1 else 0),
        )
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
        WHERE ? = 0 OR phrase_set.is_read_only = 0
        ORDER BY c.id
    """.trimIndent(), arrayOf(setId.toString(), languageCode, if (userTextsOnly) "1" else "0")).use { cursor ->
        buildList { while (cursor.moveToNext()) add(HanziCard(
            cursor.getLong(0), cursor.getString(1), cursor.getString(2), cursor.getString(3), cursor.getString(4),
            correctAnswers = cursor.getInt(5), wrongAnswers = cursor.getInt(6),
        )) }
    }

    fun getPhraseTrainingScheduledCards(setId: Long): List<ScheduledCard> = readableDatabase.rawQuery("""
        SELECT DISTINCT sch.card_id, sch.status, sch.repeat_level, sch.cycle_correct, sch.cycle_errors,
               sch.global_correct_streak, sch.review_interval_millis, sch.next_review_at,
               sch.successful_review_cycles, sch.total_presentations, sch.total_correct,
               sch.total_errors, sch.enqueued_at, sch.learning_origin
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
            totalErrors = cursor.getInt(11), enqueuedAt = cursor.getLong(12), learningOrigin = LearningOrigin.valueOf(cursor.getString(13)),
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

    /** Phrases linked to cards in this dictionary, optionally excluding bundled texts. */
    fun getPhraseTrainingPhrases(setId: Long, languageCode: String = AppLanguage.RUSSIAN.code, userTextsOnly: Boolean = false): List<DictionaryPhrase> {
        val cardIds = getSetCardIds(setId)
        val userPhraseIds = if (userTextsOnly) readableDatabase.rawQuery("""
            SELECT p.id FROM dictionary_phrases p
            JOIN card_sets s ON s.id = p.set_id
            WHERE s.is_read_only = 0
        """.trimIndent(), null).use { cursor -> buildSet { while (cursor.moveToNext()) add(cursor.getLong(0)) } } else emptySet()
        return getAllPhrases(languageCode).filter { phrase ->
            phrase.linkedCardIds.any { it in cardIds } && (!userTextsOnly || phrase.id in userPhraseIds)
        }
    }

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
    fun getNewCardIdsForCurrentHskLevel(firstHskLevel: Int): Set<Long> {
        val currentLevel = currentLearningHskLevel(firstHskLevel) ?: return emptySet()

        return readableDatabase.rawQuery("""
            SELECT e.card_id
            FROM card_set_entries e
            JOIN card_sets s ON s.id = e.set_id
            WHERE s.name = ?
        """.trimIndent(), arrayOf("HSK-$currentLevel")).use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getLong(0)) }
        }
    }

    /** Includes every previously opened level for scheduled reviews, but no future level. */
    fun getAvailableTrainingCardIds(firstHskLevel: Int, learningUserSetId: Long? = null): Set<Long> {
        val lastOpenedLevel = currentLearningHskLevel(firstHskLevel) ?: 6
        return readableDatabase.rawQuery("""
            SELECT e.card_id
            FROM card_set_entries e
            JOIN card_sets s ON s.id = e.set_id
            WHERE (s.name GLOB 'HSK-[0-9]*' AND CAST(SUBSTR(s.name, 5) AS INTEGER) BETWEEN ? AND ?)
               OR s.id = ?
        """.trimIndent(), arrayOf(firstHskLevel.toString(), lastOpenedLevel.toString(), (learningUserSetId ?: -1L).toString())).use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getLong(0)) }
        }
    }

    private fun currentLearningHskLevel(firstHskLevel: Int): Int? =
        (firstHskLevel..6).firstOrNull { level ->
            val progress = readableDatabase.rawQuery("""
                SELECT COUNT(e.card_id),
                       COALESCE(SUM(CASE WHEN sch.successful_review_cycles > 0 OR sch.status = 'MASTERED' THEN 1 ELSE 0 END), 0)
                FROM card_sets s
                LEFT JOIN card_set_entries e ON e.set_id = s.id
                LEFT JOIN card_scheduler sch ON sch.card_id = e.card_id
                WHERE s.name = ?
            """.trimIndent(), arrayOf("HSK-$level")).use { cursor ->
                cursor.moveToFirst()
                cursor.getInt(0) to cursor.getInt(1)
            }
            progress.first > 0 && progress.second < progress.first
        }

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

    fun createSet(name: String, description: String): Long = writableDatabase.insert(
        "card_sets", null, valuesOf("name" to name.trim(), "description" to description.trim(), "created_at" to clock.nowMillis())
    )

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
     * identity; an existing card keeps its translation and learning progress.
     */
    fun importCardsLinkingExisting(setId: Long, rows: Collection<Triple<String, String, String>>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            rows.forEach { (hanzi, pinyin, translation) ->
                val existingId = findCardIdByKey(db, hanzi, pinyin)
                if (existingId != null) {
                    db.insertWithOnConflict(
                        "card_set_entries", null, valuesOf("set_id" to setId, "card_id" to existingId),
                        SQLiteDatabase.CONFLICT_IGNORE,
                    )
                } else {
                    addCard(db, setId, hanzi, pinyin, translation, "")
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
        if (card.isSystem) return
        writableDatabase.update("cards", valuesOf(
            "hanzi" to card.hanzi.trim(), "pinyin" to card.pinyin.trim(),
            "translation" to card.translation.trim(), "note" to card.note.trim(),
            "part_of_speech" to card.partOfSpeech.trim(),
        ), "id = ?", arrayOf(card.id.toString()))
        saveCardTranslation(card.id, AppLanguage.RUSSIAN.code, card.translation)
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
            phrases.distinctBy { it.content }.forEach { phrase ->
                // The content is part of the key, so a repeated import does not
                // create another copy of the same sentence in this dictionary.
                val phraseId = db.insertWithOnConflict(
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
                    phrase.cardIds.distinct().forEachIndexed { position, cardId ->
                        db.insertOrThrow(
                            "dictionary_phrase_cards", null,
                            valuesOf("phrase_id" to phraseId, "card_id" to cardId, "position" to position),
                        )
                    }
                    createdPhrases++
                }
            }
            db.setTransactionSuccessful()
            return createdPhrases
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
            "writing_progress",
            "learning_events",
            "dictionary_phrase_cards",
            "phrase_card_training_progress",
            "successful_review_events",
        ).forEach { table -> db.delete(table, missingCard, null) }
    }

    /** Scheduler state is intentionally separate from the card content and UI. */
    fun getScheduledCards(setId: Long): List<ScheduledCard> = readableDatabase.rawQuery("""
        SELECT s.card_id, s.status, s.repeat_level, s.cycle_correct, s.cycle_errors,
               s.global_correct_streak, s.review_interval_millis, s.next_review_at,
               s.successful_review_cycles, s.total_presentations, s.total_correct,
               s.total_errors, s.enqueued_at, s.learning_origin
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
                learningOrigin = LearningOrigin.valueOf(cursor.getString(13)),
            ))
        }
    }

    /** Scheduler state for an arbitrary phrase's linked cards, across dictionaries. */
    fun getScheduledCardsByIds(cardIds: Collection<Long>): List<ScheduledCard> {
        if (cardIds.isEmpty()) return emptyList()
        val ids = cardIds.distinct()
        val placeholders = ids.joinToString(",") { "?" }
        return readableDatabase.rawQuery("""
            SELECT s.card_id, s.status, s.repeat_level, s.cycle_correct, s.cycle_errors,
                   s.global_correct_streak, s.review_interval_millis, s.next_review_at,
                   s.successful_review_cycles, s.total_presentations, s.total_correct,
                   s.total_errors, s.enqueued_at, s.learning_origin
            FROM card_scheduler s
            WHERE s.card_id IN ($placeholders)
        """.trimIndent(), ids.map(Long::toString).toTypedArray()).use { cursor ->
            buildList { while (cursor.moveToNext()) add(ScheduledCard(
                cardId = cursor.getLong(0), status = CardStatus.valueOf(cursor.getString(1)),
                repeatLevel = cursor.getInt(2), cycleCorrect = cursor.getInt(3), cycleErrors = cursor.getInt(4),
                globalCorrectStreak = cursor.getInt(5), reviewIntervalMillis = cursor.getLong(6), nextReviewAt = cursor.getLong(7),
                successfulReviewCycles = cursor.getInt(8), totalPresentations = cursor.getInt(9), totalCorrect = cursor.getInt(10),
                totalErrors = cursor.getInt(11), enqueuedAt = cursor.getLong(12), learningOrigin = LearningOrigin.valueOf(cursor.getString(13)),
            )) }
        }
    }

    fun getScheduledTrainingCards(firstHskLevel: Int, learningUserSetId: Long? = null): List<ScheduledCard> = readableDatabase.rawQuery("""
        SELECT sch.card_id, sch.status, sch.repeat_level, sch.cycle_correct, sch.cycle_errors,
               sch.global_correct_streak, sch.review_interval_millis, sch.next_review_at,
               sch.successful_review_cycles, sch.total_presentations, sch.total_correct,
               sch.total_errors, sch.enqueued_at, sch.learning_origin
        FROM card_scheduler sch
        JOIN card_set_entries e ON e.card_id = sch.card_id
        JOIN card_sets s ON s.id = e.set_id
        WHERE (s.name GLOB 'HSK-[0-9]*' AND CAST(SUBSTR(s.name, 5) AS INTEGER) >= ?)
           OR s.id = ?
        ORDER BY sch.card_id
    """.trimIndent(), arrayOf(firstHskLevel.toString(), (learningUserSetId ?: -1L).toString())).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(ScheduledCard(
                cardId = cursor.getLong(0), status = CardStatus.valueOf(cursor.getString(1)),
                repeatLevel = cursor.getInt(2), cycleCorrect = cursor.getInt(3), cycleErrors = cursor.getInt(4),
                globalCorrectStreak = cursor.getInt(5), reviewIntervalMillis = cursor.getLong(6),
                nextReviewAt = cursor.getLong(7), successfulReviewCycles = cursor.getInt(8),
                totalPresentations = cursor.getInt(9), totalCorrect = cursor.getInt(10),
                totalErrors = cursor.getInt(11), enqueuedAt = cursor.getLong(12),
                learningOrigin = LearningOrigin.valueOf(cursor.getString(13)),
            ))
        }
    }.distinctBy { it.cardId }

    /** Scheduler states available to a transient dictionary-specific stack. */
    fun getLocalScheduledTrainingCards(setId: Long): List<ScheduledCard> = readableDatabase.rawQuery("""
        SELECT DISTINCT sch.card_id, sch.status, sch.repeat_level, sch.cycle_correct, sch.cycle_errors,
               sch.global_correct_streak, sch.review_interval_millis, sch.next_review_at,
               sch.successful_review_cycles, sch.total_presentations, sch.total_correct,
               sch.total_errors, sch.enqueued_at, sch.learning_origin
        FROM card_scheduler sch
        JOIN card_set_entries e ON e.card_id = sch.card_id
        WHERE e.set_id = ?
           OR sch.status = 'LEARNING'
           OR (sch.status = 'REVIEW_WAITING' AND sch.next_review_at <= ?)
        ORDER BY sch.card_id
    """.trimIndent(), arrayOf(setId.toString(), clock.nowMillis().toString())).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(ScheduledCard(
                cardId = cursor.getLong(0), status = CardStatus.valueOf(cursor.getString(1)),
                repeatLevel = cursor.getInt(2), cycleCorrect = cursor.getInt(3), cycleErrors = cursor.getInt(4),
                globalCorrectStreak = cursor.getInt(5), reviewIntervalMillis = cursor.getLong(6),
                nextReviewAt = cursor.getLong(7), successfulReviewCycles = cursor.getInt(8),
                totalPresentations = cursor.getInt(9), totalCorrect = cursor.getInt(10),
                totalErrors = cursor.getInt(11), enqueuedAt = cursor.getLong(12),
                learningOrigin = LearningOrigin.valueOf(cursor.getString(13)),
            ))
        }
    }

    fun getTrainingSettings(): TrainingSettings? = readableDatabase.rawQuery(
        "SELECT known_hsk_level, working_stack_size, auto_pronounce, min_review_interval_millis, study_share, phrase_training_user_texts_only, word_correct_answers_required, phrase_correct_answers_required FROM training_settings WHERE id = 1",
        null,
    ).use { cursor ->
        if (!cursor.moveToFirst()) null else TrainingSettings(cursor.getInt(0), cursor.getInt(1), cursor.getInt(2) != 0, cursor.getLong(3), cursor.getDouble(4), cursor.getInt(5) != 0, cursor.getInt(6), cursor.getInt(7))
    }

    fun saveTrainingSettings(settings: TrainingSettings) {
        writableDatabase.insertWithOnConflict("training_settings", null, valuesOf(
            "id" to 1,
            "known_hsk_level" to settings.knownHskLevel,
            "working_stack_size" to settings.workingStackSize,
            "auto_pronounce" to if (settings.autoPronounce) 1 else 0,
            "min_review_interval_millis" to settings.minReviewIntervalMillis,
            "study_share" to settings.studyShare,
            "phrase_training_user_texts_only" to if (settings.phraseTrainingUserTextsOnly) 1 else 0,
            "word_correct_answers_required" to settings.wordCorrectAnswersRequired.coerceIn(1, 10),
            "phrase_correct_answers_required" to settings.phraseCorrectAnswersRequired.coerceIn(1, 10),
            // This legacy column remains in existing installations but no longer controls a session limit.
            "session_question_limit" to 0,
        ), SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getTrainingSession(): TrainingSession? = readableDatabase.rawQuery(
        "SELECT exercise_type, round_card_ids, correct_streak FROM training_session WHERE id = 1",
        null,
    ).use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        val ids = JSONArray(cursor.getString(1)).let { json -> List(json.length()) { json.getLong(it) } }
        TrainingSession(ExerciseType.valueOf(cursor.getString(0)), ids, cursor.getInt(2))
    }

    fun saveTrainingSession(session: TrainingSession) {
        val ids = JSONArray().apply { session.roundCardIds.forEach(::put) }.toString()
        writableDatabase.insertWithOnConflict("training_session", null, valuesOf(
            "id" to 1,
            "exercise_type" to session.exerciseType.name,
            "round_card_ids" to ids,
            "correct_streak" to session.correctStreak,
        ), SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Keeps every card and set, but returns the user's learning state to first-launch status. */
    fun resetTrainingProgress() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("training_answers", null, null)
            db.delete("card_progress", null, null)
            db.delete("card_scheduler", null, null)
            db.execSQL("INSERT INTO card_scheduler(card_id) SELECT id FROM cards")
            db.delete("training_settings", null, null)
            db.delete("training_session", null, null)
            db.delete("writing_progress", null, null)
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

    fun getWritingProgress(cardId: Long, hanzi: String): WritingProgress = readableDatabase.rawQuery(
        "SELECT required_tail_strokes FROM writing_progress WHERE card_id = ? AND hanzi = ?",
        arrayOf(cardId.toString(), hanzi),
    ).use { cursor ->
        if (cursor.moveToFirst()) WritingProgress(cursor.getInt(0).coerceAtLeast(1)) else WritingProgress()
    }

    fun recordWritingResult(cardId: Long, hanzi: String, totalStrokes: Int, success: Boolean) {
        require(totalStrokes > 0)
        val current = getWritingProgress(cardId, hanzi).requiredTailStrokes.coerceIn(1, totalStrokes)
        val next = if (success) (current + 1).coerceAtMost(totalStrokes) else (current - 1).coerceAtLeast(1)
        writableDatabase.insertWithOnConflict("writing_progress", null, valuesOf(
            "card_id" to cardId,
            "hanzi" to hanzi,
            "required_tail_strokes" to next,
        ), SQLiteDatabase.CONFLICT_REPLACE)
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
            "training_settings" to "SELECT * FROM training_settings",
            "training_session" to "SELECT * FROM training_session",
            "dictionary_phrases" to "SELECT p.* FROM dictionary_phrases p JOIN card_sets s ON s.id = p.set_id WHERE s.is_read_only = 0",
            "dictionary_phrase_cards" to "SELECT pc.* FROM dictionary_phrase_cards pc JOIN dictionary_phrases p ON p.id = pc.phrase_id JOIN card_sets s ON s.id = p.set_id WHERE s.is_read_only = 0",
            "card_translations" to "SELECT ct.* FROM card_translations ct JOIN cards c ON c.id = ct.card_id WHERE c.is_system = 0",
            "phrase_translations" to "SELECT pt.* FROM phrase_translations pt JOIN dictionary_phrases p ON p.id = pt.phrase_id JOIN card_sets s ON s.id = p.set_id WHERE s.is_read_only = 0",
            "application_settings" to "SELECT * FROM application_settings WHERE key IN ('ui_language', 'learning_user_set_id')",
            "writing_progress" to "SELECT * FROM writing_progress",
            "learning_events" to "SELECT * FROM learning_events",
            "phrase_presentations" to "SELECT * FROM phrase_presentations",
            "phrase_answer_stats" to "SELECT * FROM phrase_answer_stats",
            "phrase_learning_progress" to "SELECT * FROM phrase_learning_progress",
            "phrase_order_progress" to "SELECT * FROM phrase_order_progress",
            "phrase_card_training_progress" to "SELECT * FROM phrase_card_training_progress",
            "successful_review_events" to "SELECT * FROM successful_review_events",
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
        PROGRESS_TABLES.forEach { table ->
            require(tables.optJSONArray(table) != null) { "В файле отсутствует таблица: $table." }
        }

        val db = writableDatabase
        db.beginTransaction()
        try {
            // Leave the bundled dictionaries on the device. Only user content
            // and mutable learning state are replaced by the backup.
            db.delete("training_session", null, null)
            db.delete("training_answers", null, null)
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
            db.delete("learning_events", null, null)
            db.delete("application_settings", "key IN ('ui_language', 'learning_user_set_id')", null)

            // User rows receive fresh local ids.  A backup must not overwrite
            // a bundled row merely because a later catalogue grew into an old
            // user id range.
            val setIds = insertRowsWithNewIds(db, "card_sets", tables.getJSONArray("card_sets"))
            val cardIds = insertRowsWithNewIds(db, "cards", tables.getJSONArray("cards"))
            val systemCardIds = importedSystemCardIds(db, root)
            val systemSetIds = importedSystemSetIds(db, root)
            val systemPhraseIds = importedSystemPhraseIds(db, root)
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

            insertRows(db, "card_set_entries", tables.getJSONArray("card_set_entries")) { row ->
                val setId = mapSetId(row.getLong("set_id")) ?: return@insertRows null
                val cardId = mapCardId(row.getLong("card_id")) ?: return@insertRows null
                row.put("set_id", setId).put("card_id", cardId)
            }
            val phraseIds = insertRowsWithNewIds(db, "dictionary_phrases", tables.getJSONArray("dictionary_phrases")) { row ->
                mapSetId(row.getLong("set_id"))?.let { row.put("set_id", it) }
            }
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
                if (row.optString("key") == "learning_user_set_id") {
                    val oldId = row.optString("value").toLongOrNull() ?: return@insertRows null
                    val newId = mapSetId(oldId) ?: return@insertRows null
                    row.put("value", newId.toString())
                }
                row
            }
            insertRows(db, "training_settings", tables.getJSONArray("training_settings"))
            insertRows(db, "training_session", tables.getJSONArray("training_session")) { row ->
                val oldIds = JSONArray(row.getString("round_card_ids"))
                val newIds = JSONArray()
                for (index in 0 until oldIds.length()) mapCardId(oldIds.getLong(index))?.let(newIds::put)
                if (newIds.length() == 0) null else row.put("round_card_ids", newIds.toString())
            }
            // Different historic card ids can resolve to one current catalogue
            // card after a catalogue migration.  Writing state is keyed by the
            // resulting (card, character) pair, so restoring it must be
            // idempotent instead of aborting the whole progress import on a
            // repeated key.
            insertRows(db, "writing_progress", tables.getJSONArray("writing_progress"), SQLiteDatabase.CONFLICT_REPLACE) { row ->
                mapCardId(row.getLong("card_id"))?.let { row.put("card_id", it) }
            }
            // A legacy export can contain a milestone twice (for example after
            // an interrupted earlier import).  The table deliberately keeps a
            // single event per card and type, therefore restoration replaces
            // that row instead of aborting the whole user-data import.
            insertRows(db, "learning_events", tables.getJSONArray("learning_events"), SQLiteDatabase.CONFLICT_REPLACE) { row ->
                mapCardId(row.getLong("card_id"))?.let { row.put("card_id", it) }
            }
            insertRows(db, "phrase_presentations", tables.getJSONArray("phrase_presentations")) { row ->
                val oldId = row.getLong("phrase_id")
                val phraseId = phraseIds[oldId] ?: systemPhraseIds[oldId]
                    ?: if (oldId in systemPhraseIds.knownIds) null else oldId
                phraseId?.let { row.put("phrase_id", it) }
            }
            insertRows(db, "phrase_answer_stats", tables.getJSONArray("phrase_answer_stats")) { row ->
                val oldId = row.getLong("phrase_id")
                val phraseId = phraseIds[oldId] ?: systemPhraseIds[oldId]
                    ?: if (oldId in systemPhraseIds.knownIds) null else oldId
                phraseId?.let { row.put("phrase_id", it) }
            }
            insertRows(db, "phrase_learning_progress", tables.getJSONArray("phrase_learning_progress")) { row ->
                val oldId = row.getLong("phrase_id")
                val phraseId = phraseIds[oldId] ?: systemPhraseIds[oldId]
                    ?: if (oldId in systemPhraseIds.knownIds) null else oldId
                phraseId?.let { row.put("phrase_id", it) }
            }
            insertRows(db, "phrase_order_progress", tables.getJSONArray("phrase_order_progress")) { row ->
                val oldId = row.getLong("phrase_id")
                val phraseId = phraseIds[oldId] ?: systemPhraseIds[oldId]
                    ?: if (oldId in systemPhraseIds.knownIds) null else oldId
                phraseId?.let { row.put("phrase_id", it) }
            }
            insertRows(db, "phrase_card_training_progress", tables.getJSONArray("phrase_card_training_progress")) { row ->
                val cardId = mapCardId(row.getLong("card_id")) ?: return@insertRows null
                val oldPhraseId = row.getLong("phrase_id")
                val phraseId = phraseIds[oldPhraseId] ?: systemPhraseIds[oldPhraseId]
                    ?: if (oldPhraseId in systemPhraseIds.knownIds) null else oldPhraseId
                    ?: return@insertRows null
                row.put("card_id", cardId).put("phrase_id", phraseId)
            }
            insertRows(db, "successful_review_events", tables.getJSONArray("successful_review_events")) { row ->
                val cardId = mapCardId(row.getLong("card_id")) ?: return@insertRows null
                val setId = mapSetId(row.getLong("set_id")) ?: return@insertRows null
                row.put("card_id", cardId).put("set_id", setId)
            }
            db.execSQL("INSERT INTO card_scheduler(card_id) SELECT id FROM cards")
            insertRows(db, "card_scheduler", tables.getJSONArray("card_scheduler"), SQLiteDatabase.CONFLICT_REPLACE) { row ->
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
            SELECT DISTINCT c.id, c.hanzi, c.pinyin
            FROM cards c
            WHERE c.is_system = 1 AND (
                EXISTS(SELECT 1 FROM card_progress p WHERE p.card_id = c.id)
                OR EXISTS(SELECT 1 FROM training_answers a WHERE a.card_id = c.id)
                OR EXISTS(SELECT 1 FROM learning_events e WHERE e.card_id = c.id)
                OR EXISTS(SELECT 1 FROM writing_progress w WHERE w.card_id = c.id)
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
        val mapped = buildMap {
            keys.keys().forEach { idText ->
                val item = keys.getJSONObject(idText)
                findCardIdByKey(db, item.getString("hanzi"), item.getString("pinyin"), systemOnly = true)
                    ?.let { put(idText.toLong(), it) }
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
        val legacyTables = PROGRESS_TABLES - "writing_progress" - "learning_events" - "phrase_learning_progress"
        legacyTables.forEach { table -> require(tables.optJSONArray(table) != null) { "В файле отсутствует таблица: $table." } }
        val db = writableDatabase
        db.beginTransaction()
        try {
            listOf("training_session", "training_answers", "learning_events", "card_scheduler", "card_progress", "writing_progress", "dictionary_phrase_cards", "phrase_translations", "dictionary_phrases", "card_translations", "card_set_entries", "cards", "card_sets", "training_settings", "application_settings").forEach { db.delete(it, null, null) }
            listOf("card_sets", "cards", "card_set_entries", "card_progress", "card_scheduler", "training_settings", "training_session", "dictionary_phrases", "dictionary_phrase_cards", "card_translations", "phrase_translations", "application_settings", "training_answers").forEach { table ->
                val rows = tables.getJSONArray(table)
                for (index in 0 until rows.length()) db.insertOrThrow(table, null, jsonRowToValues(rows.getJSONObject(index)))
            }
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
            cards.forEach { card ->
                val previous = db.rawQuery(
                    "SELECT status, successful_review_cycles FROM card_scheduler WHERE card_id = ?",
                    arrayOf(card.cardId.toString()),
                ).use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) to cursor.getInt(1) else null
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
                if ((previous?.second ?: 0) == 0 && card.successfulReviewCycles > 0) {
                    // Manual 8/32-day deferral leaves this counter at zero,
                    // so it is intentionally excluded from learned words.
                    db.insertWithOnConflict(
                        "learning_events", null,
                        valuesOf("card_id" to card.cardId, "event_type" to "LEARNED_WORD", "happened_at" to now),
                        SQLiteDatabase.CONFLICT_IGNORE,
                    )
                }
                val completedCycles = (card.successfulReviewCycles - (previous?.second ?: 0)).coerceAtLeast(0)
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
                ), SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun recordAnswer(cardId: Long, correct: Boolean, correctCredit: Int = 1, exerciseType: String = "") {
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
        ))
    }

    fun getCardLearningDetails(cardId: Long): CardLearningDetails {
        val schedule = readableDatabase.rawQuery("""
            SELECT card_id, status, repeat_level, cycle_correct, cycle_errors,
                   global_correct_streak, review_interval_millis, next_review_at,
                   successful_review_cycles, total_presentations, total_correct,
                   total_errors, enqueued_at, learning_origin
            FROM card_scheduler WHERE card_id = ?
        """.trimIndent(), arrayOf(cardId.toString())).use { cursor ->
            if (!cursor.moveToFirst()) ScheduledCard(cardId) else ScheduledCard(
                cardId = cursor.getLong(0), status = CardStatus.valueOf(cursor.getString(1)),
                repeatLevel = cursor.getInt(2), cycleCorrect = cursor.getInt(3), cycleErrors = cursor.getInt(4),
                globalCorrectStreak = cursor.getInt(5), reviewIntervalMillis = cursor.getLong(6), nextReviewAt = cursor.getLong(7),
                successfulReviewCycles = cursor.getInt(8), totalPresentations = cursor.getInt(9), totalCorrect = cursor.getInt(10),
                totalErrors = cursor.getInt(11), enqueuedAt = cursor.getLong(12),
                learningOrigin = LearningOrigin.valueOf(cursor.getString(13)),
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

    fun getDashboardStats(): DashboardStats {
        val now = clock.nowMillis()
        val dayMillis = 24L * 60 * 60 * 1000
        val todayStart = now - now % dayMillis
        fun scalar(query: String, args: Array<String>? = null): Int = readableDatabase.rawQuery(query, args).use { cursor ->
            cursor.moveToFirst(); cursor.getInt(0)
        }
        fun metricsFrom(start: Long): LearningMetrics = LearningMetrics(
            exercises = scalar("SELECT COUNT(*) FROM training_answers WHERE answered_at >= ?", arrayOf(start.toString())),
            newWords = scalar("SELECT COUNT(*) FROM learning_events WHERE event_type = 'NEW_WORD' AND happened_at >= ?", arrayOf(start.toString())),
            learnedWords = scalar("SELECT COUNT(*) FROM learning_events WHERE event_type = 'LEARNED_WORD' AND happened_at >= ?", arrayOf(start.toString())),
        )
        val total = LearningMetrics(
            exercises = scalar("SELECT COUNT(*) FROM training_answers"),
            newWords = scalar("""
                SELECT COUNT(*) FROM (
                    SELECT card_id FROM card_scheduler WHERE status != 'NEW' OR total_presentations > 0
                    UNION SELECT card_id FROM learning_events WHERE event_type = 'NEW_WORD'
                )
            """.trimIndent()),
            learnedWords = scalar("""
                SELECT COUNT(*) FROM (
                    SELECT card_id FROM card_scheduler WHERE successful_review_cycles > 0
                    UNION SELECT card_id FROM learning_events WHERE event_type = 'LEARNED_WORD'
                )
            """.trimIndent()),
        )
        val firstActivityAt = readableDatabase.rawQuery("""
            SELECT MIN(happened_at) FROM learning_events
            UNION ALL SELECT MIN(answered_at) FROM training_answers
        """.trimIndent(), null).use { cursor ->
            var first: Long? = null
            while (cursor.moveToNext()) if (!cursor.isNull(0)) first = minOf(first ?: Long.MAX_VALUE, cursor.getLong(0))
            first
        }
        val daysSinceStart = firstActivityAt?.let { ((todayStart - (it - it % dayMillis)) / dayMillis + 1).toInt() } ?: 1
        val monthDayCount = daysSinceStart.coerceIn(1, 30)
        val monthStart = todayStart - (monthDayCount - 1L) * dayMillis
        return DashboardStats(total, metricsFrom(monthStart), monthDayCount, metricsFrom(todayStart))
    }

    fun getDetailedLearningStats(languageCode: String = AppLanguage.RUSSIAN.code): DetailedLearningStats {
        val db = readableDatabase
        val now = clock.nowMillis()
        val dayMillis = 24L * 60 * 60 * 1000
        val todayStart = now - now % dayMillis
        fun scalar(query: String, args: Array<String> = emptyArray()): Int = db.rawQuery(query, args).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
        val firstActivity = db.rawQuery("SELECT MIN(value) FROM (SELECT MIN(answered_at) AS value FROM training_answers UNION ALL SELECT MIN(happened_at) AS value FROM learning_events)", null).use {
            if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
        }
        val daysSinceStart = firstActivity?.let { ((todayStart - (it - it % dayMillis)) / dayMillis + 1).toInt() } ?: 1
        fun period(start: Long, days: Int): PeriodLearningStats {
            val args = arrayOf(start.toString())
            val exercises = scalar("SELECT COUNT(*) FROM training_answers WHERE answered_at >= ?", args)
            val correct = scalar("SELECT COUNT(*) FROM training_answers WHERE answered_at >= ? AND is_correct = 1", args)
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
        val weekDays = daysSinceStart.coerceIn(1, 7)
        val monthDays = daysSinceStart.coerceIn(1, 30)
        val today = period(todayStart, 1)
        val week = period(todayStart - (weekDays - 1L) * dayMillis, weekDays)
        val month = period(todayStart - (monthDays - 1L) * dayMillis, monthDays)
        val allTime = period(firstActivity?.let { it - it % dayMillis } ?: todayStart, daysSinceStart)
        val dictionaryStats = getSets().map { set ->
            val setArgs = arrayOf(set.id.toString())
            val exercises = scalar("SELECT COUNT(*) FROM training_answers WHERE set_id = ?", setArgs)
            val correct = scalar("SELECT COUNT(*) FROM training_answers WHERE set_id = ? AND is_correct = 1", setArgs)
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
            FROM training_answers GROUP BY exercise_type ORDER BY COUNT(*) DESC, exercise_type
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
        """.trimIndent(), arrayOf(languageCode, month.let { (todayStart - (it.dayCount - 1L) * dayMillis).toString() })).use { cursor ->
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
            }
        }
    }
}
