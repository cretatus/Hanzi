package ru.kuzmin.hanzi

import android.os.Bundle
import android.speech.tts.TextToSpeech
import ru.kuzmin.hanzi.training.speechPlaybackPlan

/** Both parts are queued together, so a newer QUEUE_FLUSH cancels the entire old request. */
internal fun speakChinese(engine: TextToSpeech, text: String, warmupEnabled: Boolean, utteranceId: String): Boolean {
    val plan = speechPlaybackPlan(text, warmupEnabled)
    if (plan.isEmpty()) return false
    for (part in plan) {
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, part.volume) }
        val result = engine.speak(part.text, if (part.flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
            params, if (part.warmup) "warmup-$utteranceId" else utteranceId)
        if (result == TextToSpeech.ERROR) {
            engine.stop()
            return false
        }
    }
    return true
}
