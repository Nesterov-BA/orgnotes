package io.github.nesterovba.orgnotes

import io.github.nesterovba.orgnotes.web.BridgeSession
import io.github.nesterovba.orgnotes.web.BridgeSession.Action
import io.github.nesterovba.orgnotes.web.FRONTEND_ORIGIN
import org.junit.Assert.assertEquals
import org.junit.Test

class BridgeSessionTest {
    @Test
    fun t024_acceptsDirtyStateOnlyFromTheOpenDocument() {
        val revision = "a".repeat(64)
        val session = BridgeSession(revision)
        val base = mapOf("version" to "1", "requestId" to "e".repeat(32))
        val message = base + ("sessionId" to session.sessionId)
        val modified = message + mapOf("type" to "modified", "editorRevision" to "1")
        val restored = message + mapOf("type" to "restored", "editorRevision" to "2")
        fun receive(fields: Map<String, String>) = session.receive(FRONTEND_ORIGIN, true, fields)
        assertEquals(Action.SEND_DOCUMENT, receive(base + ("type" to "ready")))
        assertEquals(Action.IGNORE, receive(modified))
        assertEquals(Action.DISPLAY, receive(message + mapOf("type" to "opened", "revision" to revision)))
        assertEquals(Action.MODIFIED, receive(modified))
        assertEquals(Action.IGNORE, receive(restored + ("sessionId" to "stale")))
        assertEquals(Action.IGNORE, receive(restored + ("requestId" to "foreign")))
        assertEquals(Action.IGNORE, receive(restored + ("extra" to "unexpected")))
        assertEquals(Action.IGNORE, session.receive(FRONTEND_ORIGIN, false, restored))
        assertEquals(Action.RESTORED, receive(restored))
        // T-026: delayed and duplicate revisions cannot flip the flag again.
        assertEquals(Action.IGNORE, receive(modified))
        assertEquals(Action.IGNORE, receive(restored))
        for (invalid in listOf("0", "-1", "3.5", "9007199254740992")) {
            assertEquals(Action.IGNORE, receive(modified + ("editorRevision" to invalid)))
        }
        assertEquals(Action.MODIFIED, receive(modified + ("editorRevision" to "3")))
        assertEquals(3L, session.editorRevision)
    }

    @Test
    fun t012_onlyMatchingMainFrameCanOpenAndAcknowledgeOnce() {
        val revision = "a".repeat(64)
        val session = BridgeSession(revision)
        val ready = mapOf("type" to "ready", "version" to "1", "requestId" to "b".repeat(32))
        val opened = ready + mapOf("type" to "opened", "sessionId" to session.sessionId, "revision" to revision)
        fun receive(fields: Map<String, String>) = session.receive(FRONTEND_ORIGIN, true, fields)
        assertEquals(Action.IGNORE, session.receive("$FRONTEND_ORIGIN.example", true, ready))
        assertEquals(Action.IGNORE, session.receive(FRONTEND_ORIGIN, false, ready))
        assertEquals(Action.IGNORE, receive(opened))
        for (invalid in listOf("version" to "2", "type" to "unknown", "extra" to "", "requestId" to "")) {
            assertEquals(Action.IGNORE, receive(ready + invalid))
        }
        assertEquals(Action.SEND_DOCUMENT, receive(ready))
        assertEquals(Action.IGNORE, receive(ready))
        assertEquals(Action.IGNORE, session.receive(FRONTEND_ORIGIN, false, opened))
        for (invalid in listOf("sessionId" to BridgeSession(revision).sessionId,
            "revision" to "c".repeat(64), "requestId" to "d".repeat(32), "unexpected" to "1")) {
            assertEquals(Action.IGNORE, receive(opened + invalid))
        }
        // T-020: a link is valid only for the acknowledged main-frame session.
        val link = ready + mapOf("type" to "linkActivated", "sessionId" to session.sessionId, "target" to "file:x.org")
        assertEquals(Action.IGNORE, receive(link))
        assertEquals(Action.DISPLAY, receive(opened))
        assertEquals(Action.IGNORE, receive(opened))
        assertEquals(Action.IGNORE, session.receive(FRONTEND_ORIGIN, false, link))
        assertEquals(Action.IGNORE, session.receive("https://example.invalid", true, link))
        for (invalid in listOf("sessionId" to "stale", "requestId" to "wrong", "extra" to "1")) {
            assertEquals(Action.IGNORE, receive(link + invalid))
        }
        assertEquals(Action.LINK, receive(link))
        assertEquals(Action.LINK, receive(link + ("target" to "https://example.invalid/")))
    }
}
