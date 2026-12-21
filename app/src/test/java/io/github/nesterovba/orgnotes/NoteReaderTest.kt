package io.github.nesterovba.orgnotes

import io.github.nesterovba.orgnotes.data.DocumentResult
import io.github.nesterovba.orgnotes.data.NoteSource
import io.github.nesterovba.orgnotes.data.readUtf8
import io.github.nesterovba.orgnotes.session.EditorSession
import io.github.nesterovba.orgnotes.session.NoteReader
import io.github.nesterovba.orgnotes.session.OpenNote
import io.github.nesterovba.orgnotes.session.TreeEntry
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class NoteReaderTest {
    @Test
    fun t010_lateReadCannotReplaceAnotherNoteWithTheSameName() = runBlocking {
        val reader = NoteReader(CoroutineScope(coroutineContext + Dispatchers.Unconfined))
        val first = TreeEntry("algebra", "Groups.org", false)
        val second = TreeEntry("topology", "Groups.org", false)
        lateinit var late: Continuation<DocumentResult<NoteSource>>
        reader.open(first) { suspendCoroutine { late = it } }
        val loading = reader.state.value

        val source = readUtf8("* Топология\r\n日本語".byteInputStream())
        reader.open(second) { source }
        late.resume(DocumentResult.Error.NOT_FOUND)
        assertEquals(OpenNote(first, openingId = 1), loading)
        assertEquals(OpenNote(second, source, openingId = 2), reader.state.value)
    }

    @Test
    fun t010_closedReadCannotReopenNoteAndErrorsCanBeRetried() = runBlocking {
        val reader = NoteReader(CoroutineScope(coroutineContext + Dispatchers.Unconfined))
        val entry = TreeEntry("empty", "Empty.org", false)
        lateinit var late: Continuation<DocumentResult<NoteSource>>
        reader.open(entry) { suspendCoroutine { late = it } }
        reader.close()
        val empty = readUtf8("".byteInputStream())
        late.resume(empty)
        assertNull(reader.state.value)

        reader.open(entry) { DocumentResult.Error.PERMISSION }
        assertEquals(OpenNote(entry, DocumentResult.Error.PERMISSION, openingId = 2), reader.state.value)
        reader.open(entry) { empty }
        assertEquals(OpenNote(entry, empty, openingId = 3), reader.state.value)
    }

    @Test
    fun t011_renameWithStableIdSurvivesPendingRead() = runBlocking {
        val reader = NoteReader(CoroutineScope(coroutineContext + Dispatchers.Unconfined))
        val entry = TreeEntry("stable", "Before.org", false)
        val renamed = entry.copy(name = "After.org")
        lateinit var pending: Continuation<DocumentResult<NoteSource>>
        reader.open(entry) { suspendCoroutine { pending = it } }
        reader.updateEntry(renamed)
        val source = readUtf8("* Updated".byteInputStream())
        pending.resume(source)
        assertEquals(OpenNote(renamed, source, openingId = 1), reader.state.value)
        reader.open(renamed) { DocumentResult.Error.NOT_FOUND }
        assertEquals(OpenNote(renamed, DocumentResult.Error.NOT_FOUND, openingId = 2), reader.state.value)
    }

    @Test
    fun t020_failedAndLateLinksCannotReplaceTheCurrentNote() = runBlocking {
        val reader = NoteReader(CoroutineScope(coroutineContext + Dispatchers.Unconfined))
        val first = TreeEntry("algebra", "Groups.org", false)
        val second = TreeEntry("topology", "Groups.org", false)
        val original = readUtf8("Algebra".byteInputStream())
        val linked = readUtf8("Topology".byteInputStream())
        reader.open(first) { original }
        reader.follow(first, { DocumentResult.Error.NOT_FOUND }) { error("must not read") }
        assertEquals(OpenNote(first, original, DocumentResult.Error.NOT_FOUND, openingId = 1), reader.state.value)
        reader.follow(first, { DocumentResult.Success(second) }) { DocumentResult.Error.INVALID_UTF8 }
        assertEquals(OpenNote(first, original, DocumentResult.Error.INVALID_UTF8, openingId = 1), reader.state.value)

        lateinit var late: Continuation<DocumentResult<TreeEntry>>
        reader.follow(first, { suspendCoroutine { late = it } }) { error("cancelled link") }
        reader.follow(first, { DocumentResult.Success(second) }) { linked }
        late.resume(DocumentResult.Success(first))
        reader.follow(first, { error("stale source") }) { error("unreachable") }
        assertEquals(OpenNote(second, linked, openingId = 2), reader.state.value)
        reader.follow(second, { suspendCoroutine { late = it } }) { error("closed") }
        reader.close()
        late.resume(DocumentResult.Success(first))
        assertNull(reader.state.value)
    }

    @Test
    fun t025_onlyReturningToOriginalClearsDirtyAndAllowsRefresh() = runBlocking {
        val reader = NoteReader(CoroutineScope(coroutineContext + Dispatchers.Unconfined))
        val entry = TreeEntry("id", "Note.org", false)
        val original = readUtf8("日本語\r\n".byteInputStream())
        reader.open(entry) { original }
        val id = reader.state.value!!.openingId
        reader.attach(id, "view")
        val edited = EditorSession("view", 1, true)
        reader.changed(edited)
        reader.open(entry) { error("must not reload a dirty file") }
        reader.close()
        assertFalse(reader.prepareRefresh(null))
        assertEquals(edited, reader.state.value?.editor)
        assertEquals(original, reader.state.value?.result)
        reader.changed(EditorSession("view", 2, false))
        reader.changed(edited)
        assertEquals(false, reader.state.value?.editor?.dirty)
        reader.close()
        assertNull(reader.state.value)
    }

    @Test
    fun t026_discardOnlyAppliesToOneRevisionEvenWhileFollowingALink() = runBlocking {
        val reader = NoteReader(CoroutineScope(coroutineContext + Dispatchers.Unconfined))
        val entry = TreeEntry("id", "Note.org", false)
        val original = readUtf8("original".byteInputStream())
        reader.open(entry) { original }
        val id = reader.state.value!!.openingId
        reader.attach(id, "first")
        val edit = EditorSession("first", 1, true)
        reader.changed(edit)
        reader.follow(entry, { error("needs confirmation") }) { error("must not read") }
        reader.follow(entry, { DocumentResult.Error.NOT_FOUND }, edit) { error("missing") }
        assertEquals(edit, reader.state.value?.editor)

        val target = DocumentResult.Success(TreeEntry("other", "Other.org", false))
        lateinit var late: Continuation<DocumentResult<NoteSource>>
        reader.follow(entry, { target }, edit) { suspendCoroutine { late = it } }
        val newer = edit.copy(revision = 2)
        reader.changed(newer)
        late.resume(readUtf8("other".byteInputStream()))
        reader.close(edit)
        assertFalse(reader.prepareRefresh(edit))
        assertEquals(newer, reader.state.value?.editor)
        assertEquals(original, reader.state.value?.result)
        reader.close(newer)
        assertNull(reader.state.value)

        reader.open(entry) { original }
        reader.attach(reader.state.value!!.openingId, "second")
        reader.attach(id, "first")
        reader.changed(edit.copy(revision = 3))
        assertEquals(EditorSession("second"), reader.state.value?.editor)
    }
}
