package ru.kuzmin.hanzi.training

import kotlin.random.Random

fun translationSenses(text: String): List<String> = text.split(';', '；').map(String::trim)
    .filter(String::isNotEmpty).distinctBy { it.lowercase().replace('ё', 'е') }

fun translationSense(text: String, random: Random = Random.Default): String =
    translationSenses(text).let { if (it.isEmpty()) "" else it.random(random) }
