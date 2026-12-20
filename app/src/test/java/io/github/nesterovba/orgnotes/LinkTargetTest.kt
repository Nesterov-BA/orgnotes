package io.github.nesterovba.orgnotes

import io.github.nesterovba.orgnotes.data.RelativePath
import io.github.nesterovba.orgnotes.web.LinkTarget
import io.github.nesterovba.orgnotes.web.parseLinkTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkTargetTest {
    @Test
    fun t020_resolvesTheExactNoteFromItsParentChain() {
        assertEquals(LinkTarget.Note(RelativePath(1, listOf("Topology", "Groups.org"))),
            parseLinkTarget("file:../Topology/Groups.org", 2))
        assertEquals(LinkTarget.Note(RelativePath(0, listOf("Русский язык", "заметка с пробелами.ORG"))),
            parseLinkTarget("file:../Русский язык/заметка с пробелами.ORG", 1))
        for (invalid in listOf("file:../../other.org", "file:/x.org", "file:%2e%2e/x.org",
            "file:..\\x.org", "file:abc.txt", "file://host/a.org", "content://tree/a.org",
            "file:.stversions/a.org", "file:foo.org::#id", "file:~/a.org")) {
            assertNull(invalid, parseLinkTarget(invalid, 1))
        }
    }

    @Test
    fun t021_acceptsOnlyHttpAndHttpsWithAHostAndNoCredentials() {
        for (url in listOf("http://example.invalid/", "https://example.invalid/path?q=1#test")) {
            assertEquals(LinkTarget.External(url), parseLinkTarget(url, 0))
        }
        for (invalid in listOf("javascript:alert(1)", "data:text/plain,x", "intent://x",
            "https:///x.org", "https://user@example.invalid/x", "http://bad host/", "http://a\\b/",
            "https://", "https://example.invalid:99999/", "http://example.invalid/\nnext")) {
            assertNull(invalid, parseLinkTarget(invalid, 0))
        }
    }
}
