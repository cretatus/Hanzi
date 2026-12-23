package ru.kuzmin.hanzi.data

import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** The archive contains the unchanged JSON format, so it can also be extracted manually. */
internal fun writeProgressArchive(output: OutputStream, snapshot: String) {
    ZipOutputStream(output.buffered()).use { zip ->
        zip.putNextEntry(ZipEntry("hanzi-progress.json"))
        zip.write(snapshot.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }
}

/** Detect ZIP from its signature; older uncompressed JSON backups remain supported. */
internal fun readProgressBackup(input: InputStream): String = input.buffered().use { source ->
    source.mark(4)
    val signature = ByteArray(4)
    var count = 0
    while (count < signature.size) {
        val next = source.read()
        if (next < 0) break
        signature[count++] = next.toByte()
    }
    source.reset()
    val archive = count == 4 && signature[0] == 0x50.toByte() && signature[1] == 0x4b.toByte() &&
        ((signature[2] == 3.toByte() && signature[3] == 4.toByte()) ||
            (signature[2] == 5.toByte() && signature[3] == 6.toByte()) ||
            (signature[2] == 7.toByte() && signature[3] == 8.toByte()))
    if (!archive) return@use source.reader(Charsets.UTF_8).readText()
    ZipInputStream(source).use { zip ->
        var snapshot: String? = null
        while (true) {
            val entry = zip.nextEntry ?: break
            if (!entry.isDirectory && entry.name.endsWith(".json", ignoreCase = true) &&
                !entry.name.startsWith("__MACOSX/")) {
                require(snapshot == null) { "В архиве должно быть ровно одно резервное копирование JSON." }
                snapshot = zip.readBytes().toString(Charsets.UTF_8)
            }
            zip.closeEntry()
        }
        snapshot ?: throw IllegalArgumentException("В архиве не найден файл резервной копии JSON.")
    }
}
