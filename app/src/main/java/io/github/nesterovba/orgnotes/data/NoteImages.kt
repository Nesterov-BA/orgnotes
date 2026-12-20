package io.github.nesterovba.orgnotes.data

import android.graphics.BitmapFactory
import android.net.Uri

internal const val MAX_IMAGE_BYTES = 8 * 1024 * 1024
private const val MAX_PIXELS = 16_000_000L

internal class NoteImage(val mime: String, val bytes: ByteArray)

internal fun imageSizeAllowed(width: Int, height: Int): Boolean =
    width in 1..8192 && height in 1..8192 && width.toLong() * height <= MAX_PIXELS

internal fun checkImage(bytes: ByteArray, mime: String): DocumentResult<NoteImage> {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outMimeType != mime || bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        return DocumentResult.Error.PROVIDER
    }
    if (!imageSizeAllowed(bounds.outWidth, bounds.outHeight)) return DocumentResult.Error.TOO_LARGE
    return DocumentResult.Success(NoteImage(mime, bytes))
}

internal data class ImagePath(val relative: RelativePath, val mime: String)

internal fun resolveImagePath(path: String, parentDepth: Int): ImagePath? {
    val relative = resolveRelativePath(path, parentDepth) ?: return null
    val mime = when (path.substringAfterLast('.', "").lowercase()) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        else -> return null
    }
    return ImagePath(relative, mime)
}

internal class NoteImages(private val repo: DocumentRepository, private val parents: List<Uri>) {
    val depth get() = parents.size

    suspend fun load(path: String): DocumentResult<NoteImage> {
        val target = resolveImagePath(path, depth) ?: return DocumentResult.Error.PERMISSION
        val child = when (val result = repo.resolveRelative(parents, target.relative)) {
            is DocumentResult.Error -> return result
            is DocumentResult.Success -> result.value.entry
        }
        if (child.mimeType != target.mime && child.mimeType != "application/octet-stream") {
            return DocumentResult.Error.PERMISSION
        }
        return repo.readImage(child, target.mime)
    }
}
