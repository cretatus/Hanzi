package ru.kuzmin.hanzi

import android.content.Context
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.PathParser
import org.json.JSONObject
import ru.kuzmin.hanzi.ui.tr
import kotlin.math.hypot

private const val WRITING_ASSET = "hsk_writing_strokes.json"
private const val WRITING_VIEWBOX = 1024f
// Make Me a Hanzi uses font coordinates: Y grows from the glyph baseline upwards.
private const val WRITING_Y_ORIGIN = 900f

internal data class WritingCharacter(
    val hanzi: String,
    val strokes: List<String>,
    val medians: List<List<Offset>>,
)

private var cachedWritingCharacters: List<WritingCharacter>? = null

internal fun loadWritingCharacters(context: Context): List<WritingCharacter> = cachedWritingCharacters ?: runCatching {
    val root = JSONObject(context.assets.open(WRITING_ASSET).bufferedReader().use { it.readText() })
    val items = root.getJSONArray("characters")
    buildList {
        for (index in 0 until items.length()) {
            val item = items.getJSONObject(index)
            val strokes = item.getJSONArray("strokes")
            val medians = item.getJSONArray("medians")
            add(WritingCharacter(
                hanzi = item.getString("hanzi"),
                strokes = List(strokes.length()) { strokes.getString(it) },
                medians = List(medians.length()) { strokeIndex ->
                    val points = medians.getJSONArray(strokeIndex)
                    List(points.length()) { pointIndex ->
                        val point = points.getJSONArray(pointIndex)
                        Offset(point.getDouble(0).toFloat(), point.getDouble(1).toFloat())
                    }
                },
            ))
        }
    }
}.getOrDefault(emptyList()).also { cachedWritingCharacters = it }

/** Read-only stroke picture used by card information, never an answer field. */
@Composable
internal fun WritingCharacterPreview(character: WritingCharacter, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val native = drawContext.canvas.nativeCanvas
        val saved = native.save()
        native.scale(size.width / WRITING_VIEWBOX, size.height / WRITING_VIEWBOX)
        native.translate(0f, WRITING_Y_ORIGIN)
        native.scale(1f, -1f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0x55245A9B }
        character.strokes.forEach { pathData ->
            PathParser.createPathFromPathData(pathData)?.let { native.drawPath(it, paint) }
        }
        native.restoreToCount(saved)
    }
}

/** Offline writing exercise for characters available in the current HSK dictionary. */
@Composable
fun WritingPracticePage(onBack: () -> Unit, allowedHanzi: Set<String>) {
    val context = LocalContext.current
    val characters = remember(allowedHanzi) { loadWritingCharacters(context).filter { it.hanzi in allowedHanzi } }
    var characterIndex by remember { mutableIntStateOf(0) }
    var strokeIndex by remember { mutableIntStateOf(0) }
    var completed by remember { mutableStateOf(false) }
    var savedLines by remember { mutableStateOf(emptyList<List<Offset>>()) }
    var activeLine by remember { mutableStateOf(emptyList<Offset>()) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var message by remember { mutableStateOf("") }

    fun resetCurrent() {
        strokeIndex = 0
        completed = false
        savedLines = emptyList()
        activeLine = emptyList()
        message = ""
    }
    fun nextCharacter() {
        if (characters.isNotEmpty()) characterIndex = (characterIndex + 1) % characters.size
        resetCurrent()
    }

    if (characters.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(20.dp)) {
            OutlinedButton(onClick = onBack) { Text("← Назад") }
            Spacer(Modifier.height(22.dp))
            Text("Не удалось загрузить данные черт. Переустановите приложение.")
        }
        return
    }
    val character = characters[characterIndex]
    val expectedMedian = character.medians.getOrNull(strokeIndex).orEmpty()
    val allLines = savedLines + listOfNotNull(activeLine.takeIf { it.isNotEmpty() })

    fun finishStroke(points: List<Offset>) {
        if (completed || points.size < 2 || expectedMedian.isEmpty() || canvasSize == IntSize.Zero) return
        if (matchesExpectedStroke(points, expectedMedian, canvasSize)) {
            savedLines = savedLines + listOf(points)
            val nextStroke = strokeIndex + 1
            if (nextStroke == character.strokes.size) {
                completed = true
                message = "Иероглиф написан. Отлично!"
            } else {
                strokeIndex = nextStroke
                message = "Верно. Теперь черта ${nextStroke + 1} из ${character.strokes.size}."
            }
        } else {
            message = "Попробуйте ещё раз: начните с синей точки и ведите к зелёной."
        }
        activeLine = emptyList()
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedButton(onClick = onBack, modifier = Modifier.height(36.dp)) { Text("← Назад") }
        Text("Письмо и черты", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "${characterIndex + 1} из ${characters.size}. Обведите черту по образцу: синяя точка — начало, зелёная — конец.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Box(
                modifier = Modifier.fillMaxWidth().height(330.dp).padding(12.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .onSizeChanged { canvasSize = it }
                    .pointerInput(character.hanzi, strokeIndex, completed) {
                        detectDragGestures(
                            onDragStart = { point -> if (!completed) activeLine = listOf(point) },
                            onDrag = { change, _ ->
                                if (!completed) {
                                    change.consume()
                                    activeLine = activeLine + change.position
                                }
                            },
                            onDragEnd = { finishStroke(activeLine) },
                            onDragCancel = { activeLine = emptyList() },
                        )
                    },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val native = drawContext.canvas.nativeCanvas
                    val scaleX = size.width / WRITING_VIEWBOX
                    val scaleY = size.height / WRITING_VIEWBOX
                    val saved = native.save()
                    native.scale(scaleX, scaleY)
                    native.translate(0f, WRITING_Y_ORIGIN)
                    native.scale(1f, -1f)
                    character.strokes.forEachIndexed { index, pathData ->
                        val isCurrent = index == strokeIndex && !completed
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            style = Paint.Style.FILL
                            color = if (index < strokeIndex || completed) 0x55466A9F else if (isCurrent) 0x453C89C9 else 0x1C000000
                        }
                        PathParser.createPathFromPathData(pathData)?.let { native.drawPath(it, paint) }
                    }
                    native.restoreToCount(saved)

                    allLines.forEach { line ->
                        line.zipWithNext().forEach { (from, to) ->
                            drawLine(Color(0xFF245A9B), from, to, strokeWidth = 11f, cap = StrokeCap.Round)
                        }
                    }
                    if (!completed && expectedMedian.isNotEmpty()) {
                        val start = expectedMedian.first().scaledTo(size)
                        val end = expectedMedian.last().scaledTo(size)
                        drawCircle(Color(0xFF2196F3), radius = 12f, center = start)
                        drawCircle(Color(0xFF24A148), radius = 10f, center = end, style = Stroke(5f))
                    }
                }
            }
        }
        Text(
            if (completed) "Все ${character.strokes.size} черт выполнены." else "Черта ${strokeIndex + 1} из ${character.strokes.size}",
            fontWeight = FontWeight.Bold,
            color = if (completed) Color(0xFF187A3F) else MaterialTheme.colorScheme.primary,
        )
        if (message.isNotBlank()) Text(message, color = if (message.startsWith("Попробуйте")) MaterialTheme.colorScheme.error else Color(0xFF187A3F))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = ::resetCurrent, modifier = Modifier.weight(1f)) { Text("Очистить") }
            Button(onClick = ::nextCharacter, modifier = Modifier.weight(1f)) { Text("Следующий") }
        }
        Spacer(Modifier.weight(1f))
        Text(
            "Данные черт: Make Me a Hanzi · APL",
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** A training version of the exercise. First attempt has no visual cue. */
@Composable
internal fun WritingAnswerField(
    character: WritingCharacter,
    requiredTailStrokes: Int,
    modifier: Modifier = Modifier,
    onCompleted: (Int) -> Unit,
    onHint: () -> Unit = {},
    startWithHint: Boolean = false,
    startWithVerification: Boolean = false,
    phraseWriting: Boolean = false,
    tracingOnly: Boolean? = null,
    onTracingStarted: () -> Unit = {},
    allowSkip: Boolean = true,
) {
    var guidedMode by remember(character.hanzi) { mutableStateOf(tracingOnly != null || startWithHint) }
    var guidedVerification by remember(character.hanzi) {
        mutableStateOf(tracingOnly == false || startWithHint && startWithVerification)
    }
    LaunchedEffect(guidedMode, guidedVerification) {
        if (guidedMode && !guidedVerification) onTracingStarted()
    }
    var completed by remember(character.hanzi) { mutableStateOf(false) }
    var lines by remember(character.hanzi) { mutableStateOf(emptyList<List<Offset>>()) }
    var activeLine by remember(character.hanzi) { mutableStateOf(emptyList<Offset>()) }
    var canvasSize by remember(character.hanzi) { mutableStateOf(IntSize.Zero) }
    var feedback by remember(character.hanzi) { mutableStateOf("") }
    var failedStroke by remember(character.hanzi) { mutableStateOf(false) }
    var mistakes by remember(character.hanzi) { mutableIntStateOf(0) }
    val targetStrokeCount = requiredTailStrokes.coerceIn(1, character.strokes.size)
    val targetStartIndex = character.strokes.size - targetStrokeCount
    val targetMedians = if (guidedMode) character.medians else character.medians.drop(targetStartIndex)

    fun clear() { lines = emptyList(); activeLine = emptyList(); feedback = "" }
    fun finishGuided(points: List<Offset>) {
        val stroke = targetMedians.getOrNull(lines.size).orEmpty()
        if (points.size < 2 || stroke.isEmpty() || canvasSize == IntSize.Zero) return
        if (matchesExpectedStroke(points, stroke, canvasSize)) {
            lines = lines + listOf(points)
            if (lines.size == targetMedians.size) {
                if (tracingOnly == true) {
                    completed = true
                    onCompleted(-1)
                } else if (!guidedVerification) {
                    guidedVerification = true
                    clear()
                    feedback = "Trace complete"
                } else {
                    completed = true
                    feedback = "Correct"
                    onCompleted(-1)
                }
            } else feedback = "Next stroke"
        } else if (guidedVerification && tracingOnly == false) {
            completed = true
            onCompleted(0)
        } else if (guidedVerification) {
            clear()
            guidedVerification = false
            feedback = "Trace again"
        } else feedback = "Try again"
        activeLine = emptyList()
    }
    fun checkFreeAttempt() {
        if (matchesCharacter(lines, targetMedians, canvasSize)) {
            completed = true
            feedback = "Correct"
            onCompleted(1)
        } else {
            clear()
            onHint()
            guidedMode = true
            guidedVerification = false
            feedback = "Trace again"
        }
    }
    fun showHint() {
        onHint()
        guidedMode = true
        guidedVerification = false
        clear()
        feedback = "Hint"
        failedStroke = false
    }
    fun finishPhraseStroke(points: List<Offset>) {
        val stroke = targetMedians.getOrNull(lines.size).orEmpty()
        if (points.size < 2 || stroke.isEmpty() || canvasSize == IntSize.Zero) return
        if (matchesExpectedStroke(points, stroke, canvasSize)) {
            lines = lines + listOf(points)
            if (lines.size == targetMedians.size) {
                completed = true
                onCompleted(1)
            }
        } else {
            mistakes++
            if (mistakes >= ru.kuzmin.hanzi.training.DRAWING_CHAIN_HINT_AFTER_ERRORS) {
                showHint()
                feedback = "Automatic hint"
            } else {
                failedStroke = true
                feedback = "Stroke error"
            }
        }
    }
    fun skip() {
        completed = true
        feedback = "Incorrect"
        onCompleted(-2)
    }

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Box(
                Modifier.fillMaxWidth().height(if (phraseWriting) 235.dp else 290.dp).padding(10.dp)
                    .clip(RoundedCornerShape(14.dp)).testTag("writing.canvas")
                    .onSizeChanged { canvasSize = it }
                    .pointerInput(character.hanzi, guidedMode, guidedVerification, completed, lines.size, failedStroke, phraseWriting) {
                        detectDragGestures(
                            onDragStart = { point -> if (!completed && !failedStroke) activeLine = listOf(point) },
                            onDrag = { change, _ -> if (!completed && !failedStroke) { change.consume(); activeLine = activeLine + change.position } },
                            onDragEnd = {
                                if (completed || failedStroke) Unit
                                else if (guidedMode) finishGuided(activeLine)
                                else if (phraseWriting) finishPhraseStroke(activeLine)
                                else if (activeLine.size > 1) lines = lines + listOf(activeLine)
                                activeLine = emptyList()
                            },
                            onDragCancel = { activeLine = emptyList() },
                        )
                    },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val native = drawContext.canvas.nativeCanvas
                    val saved = native.save()
                    native.scale(size.width / WRITING_VIEWBOX, size.height / WRITING_VIEWBOX)
                    native.translate(0f, WRITING_Y_ORIGIN)
                    native.scale(1f, -1f)
                    // Already-known strokes remain visible. The user supplies
                    // only the trailing [targetStrokeCount] strokes.
                    character.strokes.forEachIndexed { index, pathData ->
                        if (!guidedMode && index < targetStartIndex) {
                            PathParser.createPathFromPathData(pathData)?.let { path ->
                                native.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                    style = Paint.Style.FILL
                                    color = 0x44000000
                                })
                            }
                        }
                    }
                    if (guidedMode || completed || phraseWriting) {
                        character.strokes.forEachIndexed { index, pathData ->
                            val shouldShow = if (guidedMode) !guidedVerification || index < lines.size
                                else if (phraseWriting && !completed) index < lines.size || failedStroke && index == lines.size
                                else index >= targetStartIndex
                            val isCurrent = guidedMode && !guidedVerification && index == lines.size && !completed
                            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                style = Paint.Style.FILL
                                color = if (phraseWriting && failedStroke && index == lines.size) 0x99C62828.toInt()
                                    else if (completed || phraseWriting && !guidedMode) 0x55466A9F else if (isCurrent) 0x453C89C9 else 0x1C000000
                            }
                            if (shouldShow) PathParser.createPathFromPathData(pathData)?.let { native.drawPath(it, paint) }
                        }
                    }
                    native.restoreToCount(saved)
                    ((if (phraseWriting && !guidedMode) emptyList() else lines) + listOfNotNull(activeLine.takeIf { it.isNotEmpty() })).forEach { line ->
                        line.zipWithNext().forEach { (from, to) -> drawLine(Color(0xFF245A9B), from, to, 11f, StrokeCap.Round) }
                    }
                    if (guidedMode && !guidedVerification && !completed) {
                        targetMedians.getOrNull(lines.size)?.let { median ->
                            drawCircle(Color(0xFF2196F3), 12f, median.first().scaledTo(size))
                            drawCircle(Color(0xFF24A148), 10f, median.last().scaledTo(size), style = Stroke(5f))
                        }
                    }
                }
            }
        }
        if (!completed && (!guidedMode || guidedVerification)) {
            val remaining = (targetMedians.size-lines.size).coerceAtLeast(0)
            Text(tr("Осталось черт: $remaining из ${targetMedians.size}", "Strokes remaining: $remaining of ${targetMedians.size}"),
                color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!completed && phraseWriting && !guidedMode) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (failedStroke) OutlinedButton(onClick = { clear(); failedStroke = false }, modifier = Modifier.weight(1f)) {
                    Text(tr("Снова", "Again"))
                }
                OutlinedButton(onClick = ::showHint, modifier = Modifier.weight(1f)) { Text(tr("Подсказка", "Hint")) }
            }
        } else if (!completed && !guidedMode) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = ::checkFreeAttempt, enabled = lines.isNotEmpty(), modifier = Modifier.weight(1f)) {
                    Text(tr("Проверить", "Check"))
                }
                OutlinedButton(onClick = ::showHint, modifier = Modifier.weight(1f)) {
                    Text(tr("Подсказать", "Hint"))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = ::clear, modifier = Modifier.weight(1f)) { Text(tr("Очистить", "Clear")) }
                OutlinedButton(onClick = ::skip, modifier = Modifier.weight(1f)) { Text(tr("Пропустить", "Skip")) }
            }
        } else if (!completed) {
            Text(if (guidedVerification) tr("Напишите иероглиф самостоятельно. После каждой черты появится образец.",
                "Write the character yourself. Each stroke appears after you draw it.")
            else tr("Подсказка: обведите иероглиф по трафарету.", "Hint: trace the whole character."), color = MaterialTheme.colorScheme.primary)
            if (!phraseWriting && allowSkip) OutlinedButton(onClick = ::skip, modifier = Modifier.fillMaxWidth()) { Text(tr("Пропустить", "Skip")) }
        }
        if (feedback.isNotBlank() && !completed) Text(when (feedback) {
            "Stroke error" -> tr("Ошибка. Посмотрите на черту и попробуйте снова.", "Incorrect stroke. Look at it and try again.")
            "Automatic hint" -> tr("Три ошибки. Обведите иероглиф по образцу.", "Three mistakes. Trace the character.")
            "Correct" -> tr("Верно", "Correct")
            "Next stroke" -> tr("Верно. Следующая черта.", "Correct. Next stroke.")
            "Trace complete" -> tr("Теперь нарисуйте иероглиф без трафарета.", "Now draw the character without the guide.")
            "Trace again" -> tr("Ошибка. Снова обведите иероглиф по трафарету.", "Incorrect. Trace the character again.")
            "Try again" -> tr("Попробуйте ещё раз.", "Try again.")
            else -> tr("Подсказка добавлена.", "A hint was added.")
        }, color = if (feedback in setOf("Try again", "Trace again", "Stroke error", "Automatic hint")) MaterialTheme.colorScheme.error else Color(0xFF187A3F))
    }
}

private fun matchesCharacter(lines: List<List<Offset>>, medians: List<List<Offset>>, canvasSize: IntSize): Boolean =
    canvasSize != IntSize.Zero && lines.size == medians.size && lines.zip(medians).all { (line, median) ->
        line.size >= 2 && matchesExpectedStroke(line, median, canvasSize)
    }

private fun Offset.scaledTo(size: androidx.compose.ui.geometry.Size) = Offset(
    x / WRITING_VIEWBOX * size.width,
    (WRITING_Y_ORIGIN - y) / WRITING_VIEWBOX * size.height,
)

private fun matchesExpectedStroke(points: List<Offset>, median: List<Offset>, canvasSize: IntSize): Boolean {
    if (median.size < 2) return false
    val canvas = androidx.compose.ui.geometry.Size(canvasSize.width.toFloat(), canvasSize.height.toFloat())
    val expected = median.map { it.scaledTo(canvas) }
    val side = minOf(canvas.width, canvas.height)
    val startDistance = points.first().distanceTo(expected.first())
    val endDistance = points.last().distanceTo(expected.last())
    val sampled = points.filterIndexed { index, _ -> index == 0 || index == points.lastIndex || index % 4 == 0 }
    val averageDistance = sampled.map { userPoint -> expected.minOf { it.distanceTo(userPoint) } }.average()
    return startDistance <= side * .24f && endDistance <= side * .28f && averageDistance <= side * .17f
}

private fun Offset.distanceTo(other: Offset): Float = hypot(x - other.x, y - other.y)
