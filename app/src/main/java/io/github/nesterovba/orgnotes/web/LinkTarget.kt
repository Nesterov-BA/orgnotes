package io.github.nesterovba.orgnotes.web

import io.github.nesterovba.orgnotes.data.RelativePath
import io.github.nesterovba.orgnotes.data.resolveRelativePath
import java.net.URI
import java.net.URISyntaxException

internal sealed interface LinkTarget {
    data class Note(val path: RelativePath) : LinkTarget
    data class External(val url: String) : LinkTarget
}

// The frontend sends file: plus the literal Org path, or a canonical HTTP(S) URL.
internal fun parseLinkTarget(target: String, depth: Int): LinkTarget? {
    if (target.startsWith("file:")) {
        val path = target.removePrefix("file:")
        if (!path.endsWith(".org", ignoreCase = true)) return null
        return resolveRelativePath(path, depth)?.let { LinkTarget.Note(it) }
    }
    if (target.length > 2048 || target.any { it.isISOControl() || it == '\\' }) return null
    val uri = try {
        URI(target)
    } catch (e: URISyntaxException) {
        return null
    }
    if (uri.scheme !in setOf("https", "http") || uri.host.isNullOrEmpty() ||
        uri.rawUserInfo != null || uri.port > 65535
    ) return null
    return LinkTarget.External(target)
}
