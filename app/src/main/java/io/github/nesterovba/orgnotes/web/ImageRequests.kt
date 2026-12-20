package io.github.nesterovba.orgnotes.web

import android.webkit.WebResourceResponse
import io.github.nesterovba.orgnotes.data.DocumentResult
import io.github.nesterovba.orgnotes.data.NoteImages
import java.nio.charset.CharacterCodingException
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal fun imagePath(request: String, sessionId: String): String? {
    val prefix = "/images/$sessionId/"
    if (!request.startsWith(prefix) || request.length > prefix.length + 8192) return null
    val token = request.removePrefix(prefix)
    if (token.isEmpty()) return null
    return try {
        val bytes = Base64.getUrlDecoder().decode(token)
        if (Base64.getUrlEncoder().withoutPadding().encodeToString(bytes) != token) return null
        bytes.decodeToString(throwOnInvalidSequence = true)
    } catch (e: IllegalArgumentException) {
        null
    } catch (e: CharacterCodingException) {
        null
    }
}

internal class ImageRequests(
    private val session: BridgeSession,
    private val images: NoteImages,
    private val lifetime: Job,
) {
    private val mutex = Mutex()

    // WebView runs shouldInterceptRequest on a worker and requires a synchronous response.
    fun intercept(request: String): WebResourceResponse? {
        val path = imagePath(request, session.sessionId) ?: return null
        val result = try {
            runBlocking(lifetime) { mutex.withLock { images.load(path) } }
        } catch (e: CancellationException) {
            return null
        }
        if (result !is DocumentResult.Success || !lifetime.isActive) return null
        return WebResourceResponse(
            result.value.mime, null, 200, "OK",
            mapOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff"),
            result.value.bytes.inputStream(),
        )
    }
}
