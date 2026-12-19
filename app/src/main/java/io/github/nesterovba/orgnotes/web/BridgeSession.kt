package io.github.nesterovba.orgnotes.web

import java.util.UUID

internal const val FRONTEND_ORIGIN = "https://appassets.androidplatform.net"

// A document WebView owns exactly one exchange. A new read gets a new session.
internal class BridgeSession(private val revision: String) {
    val sessionId = UUID.randomUUID().toString()
    private var requestId: String? = null
    private var acknowledged = false

    enum class Action { SEND_DOCUMENT, DISPLAY, IGNORE }

    fun receive(origin: String, mainFrame: Boolean, fields: Map<String, String>): Action {
        if (!mainFrame || origin != FRONTEND_ORIGIN || acknowledged || fields["version"] != "1") {
            return Action.IGNORE
        }
        val id = fields["requestId"] ?: return Action.IGNORE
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
