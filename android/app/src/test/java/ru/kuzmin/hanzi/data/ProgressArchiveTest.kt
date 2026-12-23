package ru.kuzmin.hanzi.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class ProgressArchiveTest {
    @Test fun archivedBackupAndOldJsonRoundTripInUtf8() {
        val json = """{"format":"hanzi-progress","words":["朋友","друг"]}"""
        val out = ByteArrayOutputStream()
        writeProgressArchive(out, json)
        val archive = out.toByteArray()
        ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
            assertEquals("hanzi-progress.json", zip.nextEntry.name)
            assertEquals(json, zip.readBytes().toString(Charsets.UTF_8))
            assertNull(zip.nextEntry)
        }
        assertEquals(json, readProgressBackup(ByteArrayInputStream(archive)))
        assertEquals(json, readProgressBackup(ByteArrayInputStream(json.toByteArray(Charsets.UTF_8))))
    }

    @Test fun archiveRequiresExactlyOneJsonBackup() {
        fun archive(vararg names: String): ByteArray = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip -> names.forEach { name ->
                zip.putNextEntry(ZipEntry(name)); zip.write("{}".toByteArray()); zip.closeEntry()
            } }
        }.toByteArray()
        assertThrows(IllegalArgumentException::class.java) { readProgressBackup(ByteArrayInputStream(archive("note.txt"))) }
        assertThrows(IllegalArgumentException::class.java) { readProgressBackup(ByteArrayInputStream(archive("a.json", "b.json"))) }
        assertEquals("{}", readProgressBackup(ByteArrayInputStream(archive("notes.txt", "backup.JSON"))))
    }
}
