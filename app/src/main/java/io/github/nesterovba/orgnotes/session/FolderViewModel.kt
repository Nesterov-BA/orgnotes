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
    private var tree = FileTree(emptySet())
    private val pending = mutableMapOf<String?, Job>()

    fun refresh() {
        if (current.value.folder != FolderState.Checking) update { access.restore() }
    }

    fun select(uri: Uri?, flags: Int) = update { access.select(uri, flags) }

    fun pickerUnavailable() {
        current.value = FolderScreenState(FolderState.Error.PICKER)
    }

    private fun update(operation: suspend () -> FolderState) {
        pending.values.forEach { it.cancel() }
        pending.clear()
        current.value = FolderScreenState(FolderState.Checking)
        viewModelScope.launch {
            val folder = operation()
            current.value = FolderScreenState(folder)
            if (folder is FolderState.Open) {
                tree = FileTree(folder.expanded)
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
                            TreeEntry(it.uri.toString(), it.name, it.isDirectory)
                        }))
                    }
                }
                pending.remove(row.parent)
                tree.loaded(row.parent, result)
                showTree()
            }
        }
    }
}
