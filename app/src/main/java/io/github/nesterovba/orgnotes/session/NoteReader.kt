package io.github.nesterovba.orgnotes.session

import io.github.nesterovba.orgnotes.data.DocumentResult
import io.github.nesterovba.orgnotes.data.NoteSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class EditorSession(val id: String, val revision: Long = 0, val dirty: Boolean = false)

internal data class OpenNote(
    val entry: TreeEntry,
    val result: DocumentResult<NoteSource>? = null,
    val linkError: DocumentResult.Error? = null,
    val editor: EditorSession? = null,
    val openingId: Long = 0,
)

internal class NoteReader(private val scope: CoroutineScope) {
    private val current = MutableStateFlow<OpenNote?>(null)
    val state = current.asStateFlow()
    private var nextId = 0L
    private var pending: Job? = null

    // A replacement WebView must acknowledge the exact read it was created for.
    fun attach(openingId: Long, sessionId: String) {
        val note = current.value ?: return
        if (note.openingId != openingId || note.result !is DocumentResult.Success) return
        pending?.cancel()
        current.value = note.copy(editor = EditorSession(sessionId))
    }

    fun changed(editor: EditorSession) {
        val note = current.value ?: return
        val active = note.editor ?: return
        if (editor.id != active.id || editor.revision <= active.revision) return
        // Discarding an earlier edit cannot authorize dropping subsequent keystrokes.
        pending?.cancel()
        current.value = note.copy(editor = editor)
    }

    private fun canLeave(discard: EditorSession?): Boolean {
        val editor = current.value?.editor
        return if (discard != null) editor == discard else editor?.dirty != true
    }

    fun prepareRefresh(discard: EditorSession?): Boolean {
        if (!canLeave(discard)) return false
        pending?.cancel()
        current.value = current.value?.let { OpenNote(it.entry) }
        return true
    }

    fun open(entry: TreeEntry, read: suspend () -> DocumentResult<NoteSource>) {
        if (!canLeave(null)) return
        pending?.cancel()
        current.value = OpenNote(entry, openingId = ++nextId)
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
        discard: EditorSession? = null,
        read: suspend (TreeEntry) -> DocumentResult<NoteSource>,
    ) {
        val source = current.value ?: return
        if (!canLeave(discard) || source.entry != from || source.result !is DocumentResult.Success) return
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
                is DocumentResult.Success -> OpenNote(entry, result, openingId = ++nextId)
            }
        }
    }

    fun updateEntry(entry: TreeEntry) {
        val note = current.value ?: return
        if (note.entry.id == entry.id) current.value = note.copy(entry = entry)
    }

    fun close(discard: EditorSession? = null) {
        if (!canLeave(discard)) return
        pending?.cancel()
        current.value = null
    }
}
