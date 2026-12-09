package io.github.nesterovba.orgnotes

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class FixtureIntegrityTest {
    @Test
    fun t004_computesExpectedChecksumsForSharedVault() {
        val entries = read("SHA256SUMS").toString(Charsets.UTF_8).lineSequence()
            .filter { it.isNotBlank() }
            .toList()
        check(entries.isNotEmpty()) { "Empty fixture checksum manifest" }

        for (line in entries) {
            val (expected, path) = line.split("  ", limit = 2)
            val actual = MessageDigest.getInstance("SHA-256").digest(read(path))
                .joinToString("") { "%02x".format(it) }
            assertEquals(path, expected, actual)
        }
    }

    @Test
    fun t004_preservesBomAndOriginalLineEndings() {
        val bytes = read("vault/cases/utf8-bom-crlf.org")
        assertArrayEquals(byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte()), bytes.copyOfRange(0, 3))
        assertEquals("#+TITLE: Переносы\r\n* UTF-8 😀\r\nТекст\r\n", bytes.decodeToString(startIndex = 3))
        assertEquals(
            "* LF\n* CRLF\r\n* Without final newline",
            read("vault/cases/mixed-eol.org").decodeToString(),
        )
        assertThrows(CharacterCodingException::class.java) {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(read("vault/cases/invalid-utf8.org")))
        }
    }

    private fun read(path: String): ByteArray =
        checkNotNull(javaClass.getResourceAsStream("/$path")) { "Missing fixture: $path" }.use { it.readBytes() }
}
