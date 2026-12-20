package io.github.nesterovba.orgnotes.session

import io.github.nesterovba.orgnotes.data.DocumentResult
import io.github.nesterovba.orgnotes.data.NoteSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class OpenNote(
    val entry: TreeEntry,
    val result: DocumentResult<NoteSource>? = null,
    val linkError: DocumentResult.Error? = null,
)

internal class NoteReader(private val scope: CoroutineScope) {
    private val current = MutableStateFlow<OpenNote?>(null)
    val state = current.asStateFlow()
    private var pending: Job? = null

    fun open(entry: TreeEntry, read: suspend () -> DocumentResult<NoteSource>) {
        pending?.cancel()
        current.value = OpenNote(entry)
        pending = scope.launch {
            val result = read()
            ensureActive()
            current.value = current.value?.copy(result = result)
        }
    }

    // Retain the current document until the linked note has been read successfully.
    fun follow(
        from: TreeEntry,
        resolve: suspend () -> DocumentResult<TreeEntry>,
        read: suspend (TreeEntry) -> DocumentResult<NoteSource>,
    ) {
        val source = current.value ?: return
        if (source.entry != from || source.result !is DocumentResult.Success) return
        pending?.cancel()
        current.value = source.copy(linkError = null)
        pending = scope.launch {
            val target = resolve()
            ensureActive()
            if (target is DocumentResult.Error) {
                current.value = current.value?.copy(linkError = target)
                return@launch
            }
            val entry = (target as DocumentResult.Success).value
            val result = read(entry)
            ensureActive()
            current.value = when (result) {
                is DocumentResult.Error -> current.value?.copy(linkError = result)
                is DocumentResult.Success -> OpenNote(entry, result)
            }
        }
    }

    fun updateEntry(entry: TreeEntry) {
        val note = current.value ?: return
        if (note.entry.id == entry.id) current.value = note.copy(entry = entry)
    }

    fun close() {
        pending?.cancel()
        current.value = null
    }
}
