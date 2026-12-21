package io.github.nesterovba.orgnotes.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nesterovba.orgnotes.R
import io.github.nesterovba.orgnotes.data.FolderState
import io.github.nesterovba.orgnotes.session.EditorSession
import io.github.nesterovba.orgnotes.session.FolderViewModel
import io.github.nesterovba.orgnotes.web.LinkTarget
import io.github.nesterovba.orgnotes.web.createFrontendWebView

class MainActivity : ComponentActivity() {
    private val folders by viewModels<FolderViewModel>()
    private val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            folders.select(result.data?.data, result.data?.flags ?: 0)
        }
    }

    override fun onResume() {
        super.onResume()
        folders.refresh()
    }

    private fun chooseFolder() {
        try {
            picker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE))
        } catch (e: ActivityNotFoundException) {
            folders.pickerUnavailable()
        }
    }

    private fun openBrowser(link: LinkTarget.External) {
        val intent = Intent(Intent.ACTION_VIEW, link.url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.browser_unavailable, Toast.LENGTH_LONG).show()
        } catch (e: SecurityException) {
            Toast.makeText(this, R.string.browser_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by folders.state.collectAsStateWithLifecycle()
            val note by folders.note.collectAsStateWithLifecycle()
            val treeList = rememberLazyListState()
            var pending by remember(note?.openingId) { mutableStateOf<(() -> Unit)?>(null) }
            fun leave(action: (EditorSession?) -> Unit) {
                val editor = folders.note.value?.editor
                if (editor?.dirty == true) pending = { action(editor) } else action(null)
            }
            val close = { leave(folders::closeNote) }
            BackHandler(enabled = note != null, onBack = close)
            val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = colors) {
                pending?.let { action ->
                    AlertDialog(
                        onDismissRequest = { pending = null },
                        title = { Text(stringResource(R.string.discard_title)) },
                        text = { Text(stringResource(R.string.discard_info)) },
                        confirmButton = {
                            TextButton(onClick = {
                                pending = null
                                action()
                            }) { Text(stringResource(R.string.discard)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { pending = null }) { Text(stringResource(R.string.keep_editing)) }
                        },
                    )
                }
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding()) {
                        val selected = note
                        val folder = state.folder
                        if (selected != null && folder is FolderState.Open) {
                            val images = remember(folder.uri, selected.entry) { folders.imagesFor(folder, selected.entry) }
                            NotePanel(
                                selected, images, close, refresh = { leave(folders::refresh) },
                                onOpened = { folders.attachEditor(selected.openingId, it) },
                                onChange = folders::editorChanged,
                            ) { sessionId, link ->
                                val active = folders.note.value
                                if (active?.editor?.id != sessionId) return@NotePanel
                                when (link) {
                                    is LinkTarget.Note -> leave { folders.followNote(active.entry, link.path, it) }
                                    is LinkTarget.External -> openBrowser(link)
                                }
                            }
                        } else if (selected != null && state.folder == FolderState.Checking) {
                            Text(stringResource(R.string.checking_folder), Modifier.padding(16.dp))
                        } else {
                            Frontend()
                            FolderTree(state, treeList, folders::toggle, folders::openNote, folders::retry) {
                                FolderPanel(state.folder, ::chooseFolder, folders::refresh)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Frontend() {
    var rendererGone by remember { mutableStateOf(false) }
    if (rendererGone) {
        Text(stringResource(R.string.frontend_stopped))
        Button(onClick = { rendererGone = false }) {
            Text(stringResource(R.string.retry))
        }
    } else {
        AndroidView(
            factory = { context -> createFrontendWebView(context) { rendererGone = true } },
            modifier = Modifier.fillMaxWidth().height(96.dp),
            onRelease = { it.destroy() },
        )
    }
}

@Composable
private fun FolderPanel(state: FolderState, choose: () -> Unit, refresh: () -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when (state) {
            FolderState.Checking -> Text(stringResource(R.string.checking_folder))
            FolderState.Empty -> Text(stringResource(R.string.folder_prompt))
            is FolderState.Open -> {
                Text(state.name, style = MaterialTheme.typography.titleMedium)
                val accessLabel = if (state.writeGranted) R.string.folder_access else R.string.folder_read_only
                Text(stringResource(accessLabel), style = MaterialTheme.typography.bodySmall)
            }
            is FolderState.Error -> {
                val message = when (state) {
                    FolderState.Error.PERMISSION -> R.string.folder_permission_error
                    FolderState.Error.UNAVAILABLE -> R.string.folder_unavailable
                    FolderState.Error.SETTINGS -> R.string.folder_settings_error
                    FolderState.Error.PICKER -> R.string.picker_unavailable
                }
                Text(stringResource(message), color = MaterialTheme.colorScheme.error)
            }
        }
        if (state is FolderState.Open) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = choose) { Text(stringResource(R.string.change_folder)) }
                TextButton(onClick = refresh) { Text(stringResource(R.string.refresh)) }
            }
        } else if (state != FolderState.Checking) {
            Button(onClick = choose) { Text(stringResource(R.string.choose_folder)) }
            if (state is FolderState.Error) {
                TextButton(onClick = refresh) { Text(stringResource(R.string.retry)) }
            }
        }
    }
}
