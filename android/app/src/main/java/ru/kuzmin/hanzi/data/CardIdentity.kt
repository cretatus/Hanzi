package ru.kuzmin.hanzi.data

import java.text.Normalizer
import java.util.Locale

/** Legacy catalogue sense labels are hidden by displayHanzi and are not part of the word. */
internal fun cardHanziKey(value: String): String = value.trim().replace(Regex("(?<=\\p{IsHan})\\d+$"), "")

/** Stored imported spelling: preserve tones, remove spaces including nonbreaking spaces. */
internal fun compactCardPinyin(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFC)
    .filterNot { it.isWhitespace() || Character.isSpaceChar(it) }

/** Remove tone marks, not the diaeresis: lu and lü are different readings. */
internal fun cardReadingKey(value: String): String = Normalizer.normalize(
    compactCardPinyin(value).lowercase(Locale.ROOT).replace("u:", "ü").replace('v', 'ü'),
    Normalizer.Form.NFD,
).filterNot { it in "\u0304\u0301\u030c\u0300" || it in '0'..'5' }
    .let { Normalizer.normalize(it, Normalizer.Form.NFC) }

