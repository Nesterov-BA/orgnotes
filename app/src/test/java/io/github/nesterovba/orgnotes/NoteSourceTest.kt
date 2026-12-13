package io.github.nesterovba.orgnotes

import io.github.nesterovba.orgnotes.data.DocumentResult
import io.github.nesterovba.orgnotes.data.LineEndings
import io.github.nesterovba.orgnotes.data.NoteSource
import io.github.nesterovba.orgnotes.data.documentIo
import io.github.nesterovba.orgnotes.data.readUtf8
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteSourceTest {
    @Test
    fun t007_hashesOriginalBytesAndPreservesLineEndings() {
        val bom = fixture("cases/utf8-bom-crlf.org")
        assertTrue(bom.hasUtf8Bom)
        assertEquals("#+TITLE: Переносы\r\n* UTF-8 😀\r\nТекст\r\n", bom.text)
        assertEquals(LineEndings.CRLF, bom.lineEndings)
        assertEquals("c558a3f8b59cf7f84dbe377a7667e1623a8e753b1d6477294ea3b84409cc4aac", bom.sha256)

        val mixed = fixture("cases/mixed-eol.org")
        assertFalse(mixed.hasUtf8Bom)
        assertEquals(LineEndings.MIXED, mixed.lineEndings)
        assertEquals("* LF\n* CRLF\r\n* Without final newline", mixed.text)
        assertEquals(LineEndings.LF, fixture("Inbox.org").lineEndings)
        assertEquals(LineEndings.NONE, fixture("Empty.org").lineEndings)
        assertEquals("", fixture("Empty.org").text)
        assertTrue(fixture("日本語/文法.org").text.contains("λ, 😀, 𠮷"))
    }

    @Test
    fun t007_refusesMalformedAndOversizedInputs() = runBlocking {
        val invalid = checkNotNull(javaClass.getResourceAsStream("/vault/cases/invalid-utf8.org"))
        assertEquals(DocumentResult.Error.INVALID_UTF8, documentIo { invalid.use { readUtf8(it) } })
        val oversized = ByteArray(8 * 1024 * 1024 + 1).inputStream()
        assertEquals(DocumentResult.Error.TOO_LARGE, documentIo { oversized.use { readUtf8(it) } })
    }

    @Test
    fun t007_mapsFailuresAndPropagatesCancellation() {
        fun failWith(error: Exception) = runBlocking { documentIo<Unit> { throw error } }
        assertEquals(DocumentResult.Error.NOT_FOUND, failWith(FileNotFoundException()))
        assertEquals(DocumentResult.Error.PERMISSION, failWith(SecurityException()))
        assertEquals(DocumentResult.Error.PROVIDER, failWith(IOException()))
        assertEquals(DocumentResult.Error.PROVIDER, failWith(IllegalStateException()))
        assertThrows(CancellationException::class.java) { failWith(CancellationException()) }
    }

    private fun fixture(path: String): NoteSource = runBlocking {
        val stream = checkNotNull(javaClass.getResourceAsStream("/vault/$path"))
        val result = documentIo { stream.use { readUtf8(it) } }
        check(result is DocumentResult.Success) { "$path: $result" }
        result.value
    }
}
