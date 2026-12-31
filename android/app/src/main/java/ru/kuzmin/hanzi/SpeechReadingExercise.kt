package ru.kuzmin.hanzi

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.content.res.AssetManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineParaformerModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.kuzmin.hanzi.data.ExerciseType
import ru.kuzmin.hanzi.ui.tr

private const val SAMPLE_RATE = 16_000
private const val MAX_RECORDING_SAMPLES = 45 * SAMPLE_RATE
private const val ATTEMPT_LIMIT = 3

@SuppressLint("MissingPermission") // The gesture checks permission before starting this worker.
private suspend fun recordReading(held: AtomicBoolean): FloatArray = withContext(Dispatchers.IO) {
    if (!held.get()) return@withContext FloatArray(0)
    val channel = AudioFormat.CHANNEL_IN_MONO
    val encoding = AudioFormat.ENCODING_PCM_16BIT
    val minimumBytes = AudioRecord.getMinBufferSize(SAMPLE_RATE, channel, encoding)
    check(minimumBytes > 0) { "16 kHz microphone input unavailable" }
    val recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, channel, encoding,
        maxOf(minimumBytes, 4096))
    try {
        check(recorder.state == AudioRecord.STATE_INITIALIZED)
        recorder.startRecording()
        check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
        val samples = FloatArray(MAX_RECORDING_SAMPLES)
        val buffer = ShortArray(1024)
        var size = 0
        while (held.get() && size < samples.size) {
            ensureActive()
            val count = recorder.read(buffer, 0, minOf(buffer.size, samples.size - size))
            check(count >= 0) { "Microphone read failed ($count)" }
            for (index in 0 until count) samples[size + index] = buffer[index] / 32768f
            size += count
        }
        samples.copyOf(size)
    } finally {
        try {
            if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
        } finally {
            recorder.release()
        }
    }
}

internal suspend fun recognizeReading(assets: AssetManager, samples: FloatArray): String = withContext(Dispatchers.Default) {
    val config = OfflineRecognizerConfig(modelConfig = OfflineModelConfig(
        paraformer = OfflineParaformerModelConfig(model = "mandarin/model.int8.onnx"),
        tokens = "mandarin/tokens.txt", modelType = "paraformer", numThreads = 2,
    ))
    val recognizer = OfflineRecognizer(assets, config)
    try {
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            recognizer.decode(stream)
            recognizer.getResult(stream).text.trim()
        } finally {
            stream.release()
        }
    } finally {
        recognizer.release()
    }
}

@Composable
internal fun SpeechReadingExercise(prompt: SpeechReadingPrompt, onClose: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val held = remember { AtomicBoolean(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var recording by remember { mutableStateOf(false) }
    var decoding by remember { mutableStateOf(false) }
    var attempts by remember { mutableIntStateOf(0) }
    var feedback by remember { mutableStateOf<SpeechReadingFeedback?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val permissionError = tr("Разрешите доступ к микрофону", "Allow microphone access")
    val shortRecording = tr("Удерживайте кнопку до конца чтения", "Hold the button until you finish reading")
    val recognitionError = tr("Не удалось записать или распознать речь", "Could not record or recognize speech")
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        error = if (allowed) null else permissionError
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                held.set(false)
                job?.cancel()
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            held.set(false)
            job?.cancel()
        }
    }

    fun startRecording() {
        if (recording || decoding || feedback?.score?.accepted == true || attempts >= ATTEMPT_LIMIT) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        error = null
        feedback = null
        recording = true
        held.set(true)
        job = scope.launch {
            try {
                val samples = recordReading(held)
                held.set(false)
                recording = false
                if (samples.size < SAMPLE_RATE / 5) {
                    error = shortRecording
                    return@launch
                }
                decoding = true
                val text = recognizeReading(context.assets, samples)
                feedback = withContext(Dispatchers.Default) { evaluateSpokenReading(context, prompt, text) }
                attempts++
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("HanziSpeech", "Offline speech recognition failed", failure)
                error = recognitionError
            } catch (failure: LinkageError) {
                Log.w("HanziSpeech", "Could not load sherpa-onnx", failure)
                error = recognitionError
            } finally {
                held.set(false)
                recording = false
                decoding = false
            }
        }
    }

    val begin by rememberUpdatedState(::startRecording)
    val accepted = feedback?.score?.accepted == true
    val finished = accepted || attempts >= ATTEMPT_LIMIT
    val buttonText = when {
        recording -> tr("Отпустите для проверки", "Release to check")
        decoding -> tr("Распознаём речь…", "Recognizing speech…")
        else -> tr("Удерживайте и говорите", "Hold and speak")
    }
    Dialog(onDismissRequest = onClose) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr(ExerciseType.SPEAK_HANZI.title, "Read aloud"), style = MaterialTheme.typography.titleLarge)
                Text(prompt.hanzi, style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
                if (finished) {
                    Text(if (accepted) tr("Зачтено", "Accepted") else tr("Попытки закончились", "No attempts left"))
                    if (prompt.pinyin.isNotBlank()) Text(prompt.pinyin)
                } else {
                    Text(tr("Осталось попыток: ${ATTEMPT_LIMIT - attempts}", "Attempts left: ${ATTEMPT_LIMIT - attempts}"))
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().testTag("training.speech.hold")
                            .pointerInput(Unit) {
                                detectTapGestures(onPress = {
                                    begin()
                                    try { tryAwaitRelease() } finally { held.set(false) }
                                })
                            }
                            .semantics {
                                role = Role.Button
                                onClick {
                                    if (held.get()) held.set(false) else begin()
                                    true
                                }
                            }) {
                        Text(buttonText, Modifier.padding(14.dp), textAlign = TextAlign.Center)
                    }
                }
                feedback?.let { result ->
                    Text(tr("Предполагаемые иероглифы: ", "Estimated characters: ") + result.hanzi.ifBlank { "—" },
                        modifier = Modifier.testTag("training.speech.hanzi"))
                    Text(tr("Предполагаемый пиньинь: ", "Estimated pinyin: ") + result.pinyin.ifBlank { "—" },
                        modifier = Modifier.testTag("training.speech.pinyin"))
                    val score = result.score
                    Text(if (score == null) tr("Не удалось сравнить слоги", "Could not compare syllables") else
                        tr("Соответствие: ${score.percent}% · ${score.matched} из ${score.expectedCount} слогов",
                            "Match: ${score.percent}% · ${score.matched} of ${score.expectedCount} syllables"),
                        modifier = Modifier.testTag("training.speech.score"))
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onClose) { Text(tr("Закрыть", "Close")) }
            }
        }
    }
}
