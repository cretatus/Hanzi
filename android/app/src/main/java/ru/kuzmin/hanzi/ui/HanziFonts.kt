package ru.kuzmin.hanzi.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.kuzmin.hanzi.R

val HandwrittenHanziKey = SemanticsPropertyKey<Boolean>("HandwrittenHanzi")
var SemanticsPropertyReceiver.handwrittenHanziStyle by HandwrittenHanziKey

// The unmodified TTC's first face (index 0) is AR PL UKai CN, used in the approved sample.
val HandwrittenHanziFont = FontFamily(Font(R.font.ar_pl_ukai))
private val hanziRuns = Regex("\\p{IsHan}+")

/** Russian, pinyin and punctuation retain their existing fonts. */
fun styledHanzi(text: String, family: FontFamily?): AnnotatedString = buildAnnotatedString {
    append(text)
    if (family != null) hanziRuns.findAll(text).forEach {
        addStyle(SpanStyle(fontFamily = family), it.range.first, it.range.last + 1)
    }
}

@Composable
fun HanziFontComparison(word: String, modifier: Modifier = Modifier, compact: Boolean = false, preferredSize: Float? = null) {
    val text = word.replace(Regex("(?<=\\p{IsHan})\\d+$"), "")
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    Row(modifier.testTag("hanzi.comparison"), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(false, true).forEach { handwritten ->
            BoxWithConstraints(Modifier.weight(1f)) {
                val styled = styledHanzi(text, if (handwritten) HandwrittenHanziFont else FontFamily.Default)
                val baseSize = preferredSize ?: if (compact) (if (text.length > 5) 16f else 20f) else 28f
                val naturalWidth = measurer.measure(styled, TextStyle(fontSize = baseSize.sp)).size.width.coerceAtLeast(1)
                val availableWidth = with(density) { maxWidth.toPx() }
                val size = baseSize * minOf(1f, (availableWidth - 2).coerceAtLeast(1f) / naturalWidth)
                Column {
                    if (!compact) Text(tr(if (handwritten) "Рукописный" else "Печатный", if (handwritten) "Handwritten" else "Printed"),
                        style = MaterialTheme.typography.labelSmall)
                    Text(styled,
                        modifier = Modifier.testTag(if (handwritten) "hanzi.comparison.handwritten" else "hanzi.comparison.printed"),
                        fontSize = size.sp, maxLines = 1, softWrap = false,
                        style = TextStyle(letterSpacing = 0.sp))
                }
            }
        }
    }
}
