package ru.kuzmin.hanzi

import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import ru.kuzmin.hanzi.data.HanziDatabase
import ru.kuzmin.hanzi.data.TrainingSettings
import java.util.Collections
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class SpeechPlaybackInstrumentedTest {
    @Test fun warmupSettingDefaultsOnAndDisabledValueSurvivesOtherSettingChanges() {
        val db = HanziDatabase(InstrumentationRegistry.getInstrumentation().targetContext)
        val sql = db.writableDatabase
        sql.beginTransaction()
        try {
            sql.delete("application_settings", "key = 'speech_warmup_enabled'", null)
            assertTrue(db.getSpeechWarmupEnabled())
            val settings = (db.getTrainingSettings() ?: TrainingSettings(0, 20)).copy(speechWarmupEnabled = false)
            db.saveTrainingSettings(settings)
            assertFalse(db.getSpeechWarmupEnabled())
            assertFalse(checkNotNull(db.getTrainingSettings()).speechWarmupEnabled)
            db.saveTrainingSettings(checkNotNull(db.getTrainingSettings()).copy(autoPronounce = false))
            assertFalse(checkNotNull(db.getTrainingSettings()).speechWarmupEnabled)
            db.saveTrainingSettings(settings.copy(speechWarmupEnabled = true))
            assertTrue(checkNotNull(db.getTrainingSettings()).speechWarmupEnabled)
        } finally { sql.endTransaction(); db.close() }
    }

    @Test fun realChineseTtsQueuesWarmupBeforeSpeechAndOmitsItWhenDisabled() {
        val ready = CountDownLatch(1)
        val status = AtomicInteger(TextToSpeech.ERROR)
        val engine = TextToSpeech(InstrumentationRegistry.getInstrumentation().targetContext) {
            status.set(it); ready.countDown()
        }
        try {
            assertTrue("TTS initialization timed out", ready.await(15, TimeUnit.SECONDS))
            assumeTrue(status.get() == TextToSpeech.SUCCESS)
            assumeTrue(engine.setLanguage(Locale.SIMPLIFIED_CHINESE) >= TextToSpeech.LANG_AVAILABLE)
            for (enabled in listOf(true, false)) {
                val starts = Collections.synchronizedList(mutableListOf<String>())
                val done = CountDownLatch(1)
                val errors = Collections.synchronizedList(mutableListOf<String>())
                val id = "speech-test-$enabled"
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { starts += utteranceId.orEmpty() }
                    override fun onDone(utteranceId: String?) { if (utteranceId == id) done.countDown() }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { errors += utteranceId.orEmpty(); done.countDown() }
                })
                assertTrue(speakChinese(engine, "好", enabled, id))
                assertTrue("Speech did not finish", done.await(15, TimeUnit.SECONDS))
                assertTrue(errors.toString(), errors.isEmpty())
                assertEquals(if (enabled) listOf("warmup-$id", id) else listOf(id), starts.toList())
            }
        } finally { engine.stop(); engine.shutdown() }
    }
}
