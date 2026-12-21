package io.github.nesterovba.orgnotes.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewFeature
import io.github.nesterovba.orgnotes.R
import io.github.nesterovba.orgnotes.data.DocumentResult
import io.github.nesterovba.orgnotes.data.NoteImages
import io.github.nesterovba.orgnotes.data.NoteSource
import io.github.nesterovba.orgnotes.session.EditorSession
import io.github.nesterovba.orgnotes.session.OpenNote
import io.github.nesterovba.orgnotes.web.BridgeSession
import io.github.nesterovba.orgnotes.web.ImageRequests
import io.github.nesterovba.orgnotes.web.LinkTarget
import io.github.nesterovba.orgnotes.web.attachDocumentBridge
import io.github.nesterovba.orgnotes.web.createFrontendWebView
import kotlinx.coroutines.delay
import kotlinx.coroutines.job

@Composable
internal fun NotePanel(
    note: OpenNote,
    images: NoteImages,
    close: () -> Unit,
    refresh: () -> Unit,
    onOpened: (String) -> Unit,
    onChange: (EditorSession) -> Unit,
    onLink: (String, LinkTarget) -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row {
            TextButton(onClick = close) { Text(stringResource(R.string.back_to_files)) }
            if (note.result is DocumentResult.Success) {
                TextButton(onClick = refresh) { Text(stringResource(R.string.refresh)) }
            }
        }
        Text(note.entry.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 12.dp))
        if (note.linkError != null) {
            Text(stringResource(R.string.link_unavailable), color = MaterialTheme.colorScheme.error)
        }
        when (val result = note.result) {
            null -> Text(stringResource(R.string.loading_note))
            is DocumentResult.Error -> {
                val message = when (result) {
                    DocumentResult.Error.NOT_FOUND -> R.string.note_missing
                    DocumentResult.Error.PERMISSION -> R.string.note_permission
                    DocumentResult.Error.INVALID_UTF8 -> R.string.note_invalid_utf8
                    DocumentResult.Error.TOO_LARGE -> R.string.note_too_large
                    DocumentResult.Error.LOADING, DocumentResult.Error.PROVIDER -> R.string.note_unavailable
                }
                Text(stringResource(message), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = refresh) { Text(stringResource(R.string.retry)) }
            }
            is DocumentResult.Success -> {
                if (result.value.text.isEmpty() && note.editor?.dirty != true) {
                    Text(stringResource(R.string.empty_note))
                }
                key(note.openingId) {
                    DocumentView(result.value, images, onLink, onOpened, onChange)
                }
            }
        }
    }
}

@Composable
private fun DocumentView(
    source: NoteSource,
    images: NoteImages,
    onLink: (String, LinkTarget) -> Unit,
    onOpened: (String) -> Unit,
    onChange: (EditorSession) -> Unit,
) {
    val supported = remember { WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) }
    if (!supported) {
        Text(stringResource(R.string.bridge_unsupported))
        return
    }
    var opened by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    if (failed) {
        Text(stringResource(R.string.frontend_stopped))
        TextButton(onClick = {
            opened = false
            failed = false
        }) { Text(stringResource(R.string.retry)) }
        return
    }
    if (!opened) {
        Text(stringResource(R.string.loading_note))
        LaunchedEffect(Unit) {
            delay(15_000)
            failed = true
        }
    }
    val scope = rememberCoroutineScope()
    AndroidView(
        modifier = Modifier.fillMaxSize().alpha(if (opened) 1f else 0f),
        factory = { context ->
            val session = BridgeSession(source.sha256)
            val requests = ImageRequests(session, images, scope.coroutineContext.job)
            createFrontendWebView(context, images = requests, configure = {
                attachDocumentBridge(source, session, images.depth, scope, { onLink(session.sessionId, it) }, onChange) {
                    onOpened(session.sessionId)
                    opened = true
                }
            }) { failed = true }
        },
        onRelease = { it.destroy() },
    )
}
