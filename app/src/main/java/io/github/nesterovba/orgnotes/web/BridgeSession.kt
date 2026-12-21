package io.github.nesterovba.orgnotes.web

import java.util.UUID

internal const val FRONTEND_ORIGIN = "https://appassets.androidplatform.net"

// A document WebView owns one document. A new read gets a new session.
internal class BridgeSession(private val revision: String) {
    val sessionId = UUID.randomUUID().toString()
    private var requestId: String? = null
    private var acknowledged = false
    var editorRevision = 0L
        private set

    enum class Action { SEND_DOCUMENT, DISPLAY, LINK, MODIFIED, RESTORED, IGNORE }

    fun receive(origin: String, mainFrame: Boolean, fields: Map<String, String>): Action {
        if (!mainFrame || origin != FRONTEND_ORIGIN || fields["version"] != "1") {
            return Action.IGNORE
        }
        val id = fields["requestId"] ?: return Action.IGNORE
        if (acknowledged) {
            if (id != requestId || fields["sessionId"] != sessionId) return Action.IGNORE
            return when {
                fields["type"] == "linkActivated" && fields.size == 5 && "target" in fields -> Action.LINK
                fields["type"] in listOf("modified", "restored") && fields.size == 5 -> {
                    val next = fields["editorRevision"]?.toLongOrNull() ?: return Action.IGNORE
                    if (next <= editorRevision || next > 9_007_199_254_740_991L) return Action.IGNORE
                    editorRevision = next
                    if (fields["type"] == "modified") Action.MODIFIED else Action.RESTORED
                }
                else -> Action.IGNORE
            }
        }
        if (requestId == null && fields["type"] == "ready" && fields.size == 3 &&
            id.matches(Regex("[a-f0-9]{32}"))
        ) {
            requestId = id
            return Action.SEND_DOCUMENT
        }
        if (requestId == id && fields["type"] == "opened" && fields.size == 5 &&
            fields["sessionId"] == sessionId && fields["revision"] == revision
        ) {
            acknowledged = true
            return Action.DISPLAY
        }
        return Action.IGNORE
    }
}
