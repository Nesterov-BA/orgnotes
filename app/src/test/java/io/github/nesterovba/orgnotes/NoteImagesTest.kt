package io.github.nesterovba.orgnotes

import io.github.nesterovba.orgnotes.data.DocumentResult
import io.github.nesterovba.orgnotes.data.ImagePath
import io.github.nesterovba.orgnotes.data.RelativePath
import io.github.nesterovba.orgnotes.data.imageSizeAllowed
import io.github.nesterovba.orgnotes.data.readBounded
import io.github.nesterovba.orgnotes.data.resolveImagePath
import io.github.nesterovba.orgnotes.web.imagePath
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteImagesTest {
    @Test
    fun t018_resolvesRelativeNamesAtTheCorrectParent() {
        val path = "../assets/Схема 画像.png"
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(path.encodeToByteArray())
        assertEquals(path, imagePath("/images/current/$token", "current"))
        assertEquals(ImagePath(RelativePath(0, listOf("assets", "Схема 画像.png")), "image/png"), resolveImagePath(path, 1))
        assertEquals(ImagePath(RelativePath(2, listOf("images", "A.JPEG")), "image/jpeg"),
            resolveImagePath("./images/sub/../A.JPEG", 2))
        assertEquals(ImagePath(RelativePath(1, listOf("a.webp")), "image/webp"), resolveImagePath("../a.webp", 2))
        assertEquals(ImagePath(RelativePath(0, listOf("a.gif")), "image/gif"), resolveImagePath("a.gif", 0))
    }

    @Test
    fun t019_rejectsTraversalAndUnexpectedSchemesBeforeProviderAccess() {
        for (path in listOf(
            "../../assets/x.png", "a/../../../x.png", "/x.jpg", "~/x.gif", "C:\\a.png", "//example.invalid/a.png",
            "content://vault/x.png", "file:x.png", "data:image/png,x.png", "https://example.invalid/x.png",
            "%2e%2e/x.png", "%252e%252e/x.png", "a%2fb.png", "a//b.png", ".stversions/x.png",
            "a\u0000.png", "a.png?x=.png", "a#b.png", "a.svg", "a.png.org", "a/".repeat(64) + "b.png",
        )) assertNull(path, resolveImagePath(path, 1))
        assertNull(resolveImagePath("../x.png", 0))
        assertNull(imagePath("/images/previous/eC5wbmc", "current"))
        assertNull(imagePath("/images/current/../eC5wbmc", "current"))
        assertNull(imagePath("/images/current/%2F", "current"))
        assertNull(imagePath("/images/current/_w", "current"))
    }

    @Test
    fun t018_boundsDimensionsAndTotalPixels() {
        assertTrue(imageSizeAllowed(4000, 4000))
        assertTrue(imageSizeAllowed(8192, 1))
        assertFalse(imageSizeAllowed(4001, 4000))
        assertFalse(imageSizeAllowed(1, 8193))
        assertFalse(imageSizeAllowed(0, 200))
        assertFalse(imageSizeAllowed(Int.MAX_VALUE, Int.MAX_VALUE))
    }

    @Test
    fun t018_limitsActualBytesReadFromProvider() = runBlocking {
        assertEquals(DocumentResult.Error.TOO_LARGE, readBounded(ByteArray(11).inputStream(), 10))
        val exact = readBounded(ByteArray(10).inputStream(), 10) as DocumentResult.Success
        assertEquals(10, exact.value.size)
    }
}
