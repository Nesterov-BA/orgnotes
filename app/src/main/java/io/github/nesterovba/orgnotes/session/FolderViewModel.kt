package io.github.nesterovba.orgnotes.session

import android.app.Application
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.nesterovba.orgnotes.data.DocumentRepository
import io.github.nesterovba.orgnotes.data.DocumentResult
import io.github.nesterovba.orgnotes.data.FolderAccess
import io.github.nesterovba.orgnotes.data.FolderState
import io.github.nesterovba.orgnotes.data.NoteImages
import io.github.nesterovba.orgnotes.data.RelativePath
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class FolderScreenState(
    val folder: FolderState,
    val rows: List<TreeRow> = emptyList(),
    val expansionSaveFailed: Boolean = false,
)

internal class FolderViewModel(application: Application) : AndroidViewModel(application) {
    private val access = FolderAccess(application)
    private val current = MutableStateFlow(FolderScreenState(FolderState.Empty))
    val state = current.asStateFlow()
    private val reader = NoteReader(viewModelScope)
    val note = reader.state
    private var tree = FileTree(emptySet())
    private val pending = mutableMapOf<String?, Job>()

    fun refresh(discard: EditorSession? = null) {
        if (current.value.folder == FolderState.Checking || !reader.prepareRefresh(discard)) return
        update { access.restore() }
    }

    fun openNote(entry: TreeEntry) {
        val folder = current.value.folder as? FolderState.Open ?: return
        val repository = DocumentRepository(getApplication<Application>().contentResolver, folder.uri)
        reader.open(entry) {
            val uri = entry.id.toUri()
            val result = repository.read(uri)
            // Some SAF providers wrap a missing file in a generic provider error.
            if (result != DocumentResult.Error.PROVIDER) return@open result
            val children = repository.listChildren(entry.parents.lastOrNull()?.toUri())
            if (children is DocumentResult.Success && children.value.none { it.uri == uri }) {
                DocumentResult.Error.NOT_FOUND
            } else result
        }
    }

    fun followNote(from: TreeEntry, path: RelativePath, discard: EditorSession?) {
        val folder = current.value.folder as? FolderState.Open ?: return
        val repository = DocumentRepository(getApplication<Application>().contentResolver, folder.uri)
        reader.follow(from, discard = discard, resolve = {
            val parents = from.parents.map { it.toUri() }
            when (val result = repository.resolveRelative(parents, path)) {
                is DocumentResult.Error -> result
                is DocumentResult.Success -> {
                    val (entry, ancestors) = result.value
                    DocumentResult.Success(TreeEntry(
                        entry.uri.toString(), entry.name, false, ancestors.map { it.toString() },
                    ))
                }
            }
        }, read = { repository.read(it.id.toUri()) })
    }

    fun imagesFor(folder: FolderState.Open, entry: TreeEntry) = NoteImages(
        DocumentRepository(getApplication<Application>().contentResolver, folder.uri),
        entry.parents.map { it.toUri() },
    )

    fun attachEditor(openingId: Long, sessionId: String) = reader.attach(openingId, sessionId)

    fun editorChanged(editor: EditorSession) = reader.changed(editor)

    fun closeNote(discard: EditorSession? = null) = reader.close(discard)

    fun select(uri: Uri?, flags: Int) {
        closeNote()
        update { access.select(uri, flags) }
    }

    fun pickerUnavailable() {
        closeNote()
        current.value = FolderScreenState(FolderState.Error.PICKER)
    }

    private fun update(operation: suspend () -> FolderState) {
        val previousRoot = (current.value.folder as? FolderState.Open)?.uri
        pending.values.forEach { it.cancel() }
        pending.clear()
        current.value = FolderScreenState(FolderState.Checking)
        viewModelScope.launch {
            val folder = operation()
            if (folder !is FolderState.Open || folder.uri != previousRoot) closeNote()
            current.value = FolderScreenState(folder)
            if (folder is FolderState.Open) {
                note.value?.entry?.let(::openNote)
                // The latest expansion may still be queued for persistence.
                if (folder.uri == previousRoot) tree.refresh() else tree = FileTree(folder.expanded)
                showTree()
            }
        }
    }

    fun toggle(id: String) {
        val folder = current.value.folder as? FolderState.Open ?: return
        tree.toggle(id)
        showTree()
        val expanded = tree.expanded
        viewModelScope.launch {
            val failed = try {
                access.saveExpansion(folder.uri, expanded)
                false
            } catch (e: IOException) {
                true
            }
            if (current.value.folder === folder) {
                current.value = current.value.copy(expansionSaveFailed = failed)
            }
        }
    }

    fun retry(parent: String?) {
        tree.retry(parent)
        showTree()
    }

    private fun showTree() {
        val folder = current.value.folder as? FolderState.Open ?: return
        val rows = tree.rows()
        current.value = current.value.copy(rows = rows)
        for (row in rows) {
            if (row !is TreeRow.Status || row.kind != TreeRow.Kind.LOADING || row.parent in pending) continue
            pending[row.parent] = viewModelScope.launch {
                val result = withContext(Dispatchers.Default) {
                    val repo = DocumentRepository(getApplication<Application>().contentResolver, folder.uri)
                    when (val children = repo.listChildren(row.parent?.toUri())) {
                        is DocumentResult.Error -> children
                        is DocumentResult.Success -> DocumentResult.Success(visibleEntries(children.value.map {
                            TreeEntry(it.uri.toString(), it.name, it.isDirectory, row.parents)
                        }))
                    }
                }
                pending.remove(row.parent)
                tree.loaded(row.parent, result)
                val selected = note.value
                if (selected != null && result is DocumentResult.Success) {
                    result.value.firstOrNull { it.id == selected.entry.id }?.let(reader::updateEntry)
                }
                showTree()
            }
        }
    }
}
