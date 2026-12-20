package io.github.nesterovba.orgnotes.web

import android.util.JsonReader
import android.util.JsonToken
import android.webkit.WebView
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import io.github.nesterovba.orgnotes.data.NoteSource
import java.io.IOException
import java.io.StringReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal fun WebView.attachDocumentBridge(
    source: NoteSource,
    session: BridgeSession,
    depth: Int,
    scope: CoroutineScope,
    onLink: (LinkTarget) -> Unit,
    onDirty: (Boolean) -> Unit,
    onOpened: () -> Unit,
) {
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
    WebViewCompat.addWebMessageListener(this, "orgNotes", setOf(FRONTEND_ORIGIN)) {
            _, message, origin, mainFrame, reply ->
        if (message.type != WebMessageCompat.TYPE_STRING) return@addWebMessageListener
        val fields = parseBridgeMessage(message.data.orEmpty()) ?: return@addWebMessageListener
        when (session.receive(origin.toString(), mainFrame, fields)) {
            BridgeSession.Action.SEND_DOCUMENT -> scope.launch {
                val json = withContext(Dispatchers.Default) {
                    JSONObject()
                        .put("version", 1)
                        .put("type", "openDocument")
                        .put("requestId", fields.getValue("requestId"))
                        .put("sessionId", session.sessionId)
                        .put("payload", JSONObject()
                            .put("revision", source.sha256)
                            .put("text", source.text)
                            .put("depth", depth))
                        .toString()
                }
                reply.postMessage(json)
            }
            BridgeSession.Action.DISPLAY -> onOpened()
            BridgeSession.Action.MODIFIED -> onDirty(true)
            BridgeSession.Action.RESTORED -> onDirty(false)
            BridgeSession.Action.LINK -> {
                val target = parseLinkTarget(fields.getValue("target"), depth) ?: return@addWebMessageListener
                scope.launch { onLink(target) }
            }
            BridgeSession.Action.IGNORE -> Unit
        }
    }
}

// Web requests are small control messages. Only version is numeric.
internal fun parseBridgeMessage(raw: String): Map<String, String>? {
    if (raw.length > 4608) return null
    val fields = mutableMapOf<String, String>()
    try {
        JsonReader(StringReader(raw)).use { reader ->
            if (reader.peek() != JsonToken.BEGIN_OBJECT) return null
            reader.beginObject()
            while (reader.hasNext()) {
                val key = reader.nextName()
                val expected = if (key == "version") JsonToken.NUMBER else JsonToken.STRING
                if (key in fields || reader.peek() != expected) return null
                fields[key] = reader.nextString()
            }
            reader.endObject()
            if (reader.peek() != JsonToken.END_DOCUMENT) return null
        }
    } catch (e: IOException) {
        return null
    } catch (e: IllegalStateException) {
        return null
    }
    if (raw.length > 512 && fields["type"] != "linkActivated") return null
    return fields
}
