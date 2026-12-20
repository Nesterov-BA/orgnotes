package io.github.nesterovba.orgnotes

import io.github.nesterovba.orgnotes.data.DocumentResult
import io.github.nesterovba.orgnotes.data.NoteSource
import io.github.nesterovba.orgnotes.data.readUtf8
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
        assertEquals(OpenNote(first), reader.state.value)

        val source = readUtf8("* Топология\r\n日本語".byteInputStream())
        reader.open(second) { source }
        late.resume(DocumentResult.Error.NOT_FOUND)
        assertEquals(OpenNote(second, source), reader.state.value)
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
        assertEquals(OpenNote(entry, DocumentResult.Error.PERMISSION), reader.state.value)
        reader.open(entry) { empty }
        assertEquals(OpenNote(entry, empty), reader.state.value)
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
        assertEquals(OpenNote(renamed, source), reader.state.value)
        reader.open(renamed) { DocumentResult.Error.NOT_FOUND }
        assertEquals(OpenNote(renamed, DocumentResult.Error.NOT_FOUND), reader.state.value)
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
        assertEquals(OpenNote(first, original, DocumentResult.Error.NOT_FOUND), reader.state.value)
        reader.follow(first, { DocumentResult.Success(second) }) { DocumentResult.Error.INVALID_UTF8 }
        assertEquals(OpenNote(first, original, DocumentResult.Error.INVALID_UTF8), reader.state.value)

        lateinit var late: Continuation<DocumentResult<TreeEntry>>
        reader.follow(first, { suspendCoroutine { late = it } }) { error("cancelled link") }
        reader.follow(first, { DocumentResult.Success(second) }) { linked }
        late.resume(DocumentResult.Success(first))
        reader.follow(first, { error("stale source") }) { error("unreachable") }
        assertEquals(OpenNote(second, linked), reader.state.value)
        reader.follow(second, { suspendCoroutine { late = it } }) { error("closed") }
        reader.close()
        late.resume(DocumentResult.Success(first))
        assertNull(reader.state.value)
    }
}
