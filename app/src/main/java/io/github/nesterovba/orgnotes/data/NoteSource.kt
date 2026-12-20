package io.github.nesterovba.orgnotes.data

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class NoteSource(
    val text: String,
    val sha256: String,
    val hasUtf8Bom: Boolean,
    val lineEndings: LineEndings,
)

internal enum class LineEndings { NONE, LF, CRLF, CR, MIXED }

// Bound the in-memory copy even when the provider cannot report a reliable size.
private const val MAX_NOTE_BYTES = 8 * 1024 * 1024

internal suspend fun readBounded(input: InputStream, limit: Int): DocumentResult<ByteArray> {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = input.read(buffer)
        if (count < 0) break
        if (count > limit - output.size()) return DocumentResult.Error.TOO_LARGE
        output.write(buffer, 0, count)
    }

    return DocumentResult.Success(output.toByteArray())
}

internal suspend fun readUtf8(input: InputStream): DocumentResult<NoteSource> {
    val bytes = when (val result = readBounded(input, MAX_NOTE_BYTES)) {
        is DocumentResult.Error -> return result
        is DocumentResult.Success -> result.value
    }
    val bom = bytes.size >= 3 && bytes[0] == 0xef.toByte() &&
        bytes[1] == 0xbb.toByte() && bytes[2] == 0xbf.toByte()
    val offset = if (bom) 3 else 0
    val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, offset, bytes.size - offset)).toString()
    val sha256 = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
    return DocumentResult.Success(NoteSource(text, sha256, bom, detectLineEndings(text)))
}

private fun detectLineEndings(text: String): LineEndings {
    var result = LineEndings.NONE
    var index = 0
    while (index < text.length) {
        val ending = when (text[index++]) {
            '\n' -> LineEndings.LF
            '\r' -> if (text.getOrNull(index) == '\n') {
                index++
                LineEndings.CRLF
            } else LineEndings.CR
            else -> continue
        }
        if (result != LineEndings.NONE && result != ending) return LineEndings.MIXED
        result = ending
    }
    return result
}
