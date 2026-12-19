package io.github.nesterovba.orgnotes

import io.github.nesterovba.orgnotes.web.BridgeSession
import io.github.nesterovba.orgnotes.web.BridgeSession.Action
import io.github.nesterovba.orgnotes.web.FRONTEND_ORIGIN
import org.junit.Assert.assertEquals
import org.junit.Test

class BridgeSessionTest {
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
        assertEquals(Action.DISPLAY, receive(opened))
        assertEquals(Action.IGNORE, receive(opened))
    }
}
