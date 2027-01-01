package ru.kuzmin.hanzi

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import ru.kuzmin.hanzi.training.speechPlaybackPlan
import java.util.Locale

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

/** One lifecycle and playback implementation for settings, training and reference dialogs. */
internal class ChineseSpeechSession {
    var engine by mutableStateOf<TextToSpeech?>(null)
        internal set
    var initialized by mutableStateOf(false)
        internal set
    var pending by mutableStateOf(false)
        private set
    private var activeId: String? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var watchdog: Runnable? = null

    fun speak(text: String, warmup: Boolean): Boolean {
        val current = engine ?: return false
        val id = "hanzi-${System.nanoTime()}"
        watchdog?.let { mainHandler.removeCallbacks(it) }
        activeId = id
        pending = true
        val started = speakChinese(current,text,warmup,id)
        if (!started) {
            finish(id)
            return false
        }
        val guard = Runnable { finish(id) }
        watchdog = guard
        mainHandler.postDelayed(guard, (5000L + text.codePointCount(0, text.length) * 400L).coerceAtMost(45_000L))
        return true
    }

    internal fun finish(id: String) {
        if(id == activeId) {
            watchdog?.let { mainHandler.removeCallbacks(it) }
            watchdog = null
            activeId = null
            pending = false
        }
    }

    internal fun dispose() {
        watchdog?.let { mainHandler.removeCallbacks(it) }
        watchdog = null
        activeId=null; pending=false; engine=null
    }
}

@Composable
internal fun rememberChineseSpeech(): ChineseSpeechSession {
    val context = LocalContext.current.applicationContext
    val voice = remember(context) { ChineseSpeechSession() }
    DisposableEffect(context) {
        val main = Handler(Looper.getMainLooper())
        var disposed = false
        var candidate: TextToSpeech? = null
        candidate = TextToSpeech(context) { status ->
            main.post {
                if (!disposed) {
                    val language = if(status==TextToSpeech.SUCCESS) candidate?.setLanguage(Locale.SIMPLIFIED_CHINESE) else null
                    if(language!=null && language>=0) voice.engine=candidate
                    voice.initialized=true
                }
            }
        }
        candidate?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) {
                // Warm-up is followed by audible playback; only the real utterance completes it.
                if(utteranceId!=null && !utteranceId.startsWith("warmup-")) main.post { if(!disposed) voice.finish(utteranceId) }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if(utteranceId!=null && !utteranceId.startsWith("warmup-")) main.post { if(!disposed) voice.finish(utteranceId) }
            }
            override fun onError(utteranceId: String?, errorCode: Int) {
                if(utteranceId!=null && !utteranceId.startsWith("warmup-")) main.post { if(!disposed) voice.finish(utteranceId) }
            }
            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                if(utteranceId!=null && !utteranceId.startsWith("warmup-")) main.post { if(!disposed) voice.finish(utteranceId) }
            }
        })
        onDispose { disposed=true; voice.dispose(); candidate?.stop(); candidate?.shutdown() }
    }
    return voice
}
