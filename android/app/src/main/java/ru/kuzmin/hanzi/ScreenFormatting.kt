package ru.kuzmin.hanzi

import androidx.compose.material3.*
import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.TextUnit
import ru.kuzmin.hanzi.data.AppLanguage
import ru.kuzmin.hanzi.ui.*

/**
 * Routes all fixed labels through the selected UI language. It intentionally
 * falls back to the original Russian text until a future language provides a
 * translation, so partial translation data cannot make the UI unreadable.
 */
@Composable
internal fun LocalizedText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
    style: TextStyle = LocalTextStyle.current,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    fontFamily: FontFamily? = null,
) {
    MaterialText(
        text = styledHanzi(translateFixedUiText(LocalAppLanguage.current, text), fontFamily),
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        fontWeight = fontWeight,
        textAlign = textAlign,
        style = style,
        maxLines = maxLines,
        overflow = overflow,
    )
}

@Composable
internal fun pluralNoun(
    count: Int,
    russianOne: String,
    russianFew: String,
    russianMany: String,
    englishOne: String,
    englishMany: String,
): String = when (LocalAppLanguage.current) {
    AppLanguage.ENGLISH -> if (count == 1) englishOne else englishMany
    AppLanguage.RUSSIAN -> when {
        count % 100 in 11..14 -> russianMany
        count % 10 == 1 -> russianOne
        count % 10 in 2..4 -> russianFew
        else -> russianMany
    }
}
