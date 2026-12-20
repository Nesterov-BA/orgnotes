package io.github.nesterovba.orgnotes

import android.app.Activity
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.github.nesterovba.orgnotes.data.DocumentEntry
import io.github.nesterovba.orgnotes.data.DocumentRepository
import io.github.nesterovba.orgnotes.data.DocumentResult
import io.github.nesterovba.orgnotes.data.LineEndings
import io.github.nesterovba.orgnotes.data.NoteImages
import io.github.nesterovba.orgnotes.data.checkImage
import io.github.nesterovba.orgnotes.ui.MainActivity
import kotlinx.coroutines.runBlocking
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class SafProviderProbeTest {
    // T-005: the host stages Inbox.org in a dedicated AVD folder before running the probe.
    @Test
    fun t005_readsSelectedTreeAndTruncatesOnlyATestCopy() {
        val folder = InstrumentationRegistry.getArguments().getString("safProbeFolder").orEmpty()
        assumeTrue("Set safProbeFolder to run the real local provider probe", folder.isNotEmpty())
        require(folder.matches(Regex("OrgNotes-P005-[A-Za-z0-9-]+")))
        withTestTree("primary:Documents/$folder") { resolver, tree ->
            val id = DocumentsContract.getTreeDocumentId(tree)
            val root = DocumentsContract.buildDocumentUriUsingTree(tree, id)
            checkTruncation(resolver, root, findInbox(resolver, tree, id))
        }
    }

    @Test
    fun t007_listsNestedDocumentsAndReadsUtf8ThroughSaf() {
        val folder = InstrumentationRegistry.getArguments().getString("safRepositoryFolder").orEmpty()
        assumeTrue("Set safRepositoryFolder to run T-007", folder.isNotEmpty())
        require(folder.matches(Regex("OrgNotes-P102-[A-Za-z0-9-]+")))
        withTestTree("primary:Documents/$folder/vault") { resolver, tree ->
            runBlocking {
                val repo = DocumentRepository(resolver, tree)
                val entries = mutableMapOf<String, DocumentEntry>()
                suspend fun visit(parent: Uri?, prefix: String) {
                    val children = repo.listChildren(parent).success()
                    if (prefix == "EmptyFolder/") assertTrue(children.isEmpty())
                    for (child in children) {
                        val path = prefix + child.name
                        check(entries.put(path, child) == null)
                        assertEquals("content", child.uri.scheme)
                        assertEquals(tree.authority, child.uri.authority)
                        assertEquals(DocumentsContract.getTreeDocumentId(tree), DocumentsContract.getTreeDocumentId(child.uri))
                        if (child.isDirectory) visit(child.uri, "$path/")
                    }
                }
                visit(null, "")
                assertTrue(entries.getValue("EmptyFolder").isDirectory)
                assertEquals(23, entries.values.count { !it.isDirectory })
                assertEquals("image/png", entries.getValue("assets/diagram.png").mimeType)
                assertTrue(entries.containsKey("Русский язык/заметка с пробелами.org"))

                // T-018, T-019: validate paths and real image headers independently of WebView.
                val images = NoteImages(repo, listOf(entries.getValue("cases").uri))
                val diagram = images.load("../assets/Схема 画像.png").success()
                assertEquals("image/png", diagram.mime)
                assertEquals(DocumentResult.Error.NOT_FOUND, images.load("../assets/missing.png"))
                assertEquals(DocumentResult.Error.PROVIDER, checkImage(diagram.bytes, "image/jpeg"))
                assertEquals(DocumentResult.Error.PROVIDER, checkImage("<svg/>".encodeToByteArray(), "image/png"))
                for (path in listOf("../../outside.png", "%2e%2e/x.png", "/x.png", "content://other/x.jpg")) {
                    assertEquals(DocumentResult.Error.PERMISSION, images.load(path))
                }

                suspend fun read(path: String) = repo.read(entries.getValue(path).uri).success()
                val algebra = read("Mathematics/Algebra/Groups.org")
                val topology = read("Mathematics/Topology/Groups.org")
                assertTrue(algebra.text.startsWith("#+TITLE: Основы теории групп"))
                assertTrue(topology.text.startsWith("#+TITLE: Топологические группы"))
                assertEquals("", read("Empty.org").text)
                assertTrue(read("日本語/文法.org").text.contains("λ, 😀, 𠮷"))
                val bom = read("cases/utf8-bom-crlf.org")
                assertTrue(bom.hasUtf8Bom)
                assertEquals(LineEndings.CRLF, bom.lineEndings)
                assertEquals("c558a3f8b59cf7f84dbe377a7667e1623a8e753b1d6477294ea3b84409cc4aac", bom.sha256)
                assertEquals(LineEndings.MIXED, read("cases/mixed-eol.org").lineEndings)
                assertEquals(DocumentResult.Error.INVALID_UTF8, repo.read(entries.getValue("cases/invalid-utf8.org").uri))

                val other = DocumentsContract.buildTreeDocumentUri(tree.authority, "other")
                val foreign = DocumentsContract.buildDocumentUriUsingTree(other, "other")
                assertEquals(DocumentResult.Error.PERMISSION, repo.read(foreign))
                assertEquals(DocumentResult.Error.PERMISSION, repo.listChildren(foreign))
            }
        }
    }

    private fun <T> DocumentResult<T>.success(): T {
        check(this is DocumentResult.Success) { "Unexpected result: $this" }
        return value
    }

    private fun withTestTree(documentId: String, test: (ContentResolver, Uri) -> Unit) {
        val provider = "com.android.externalstorage.documents"
        val initialUri = DocumentsContract.buildDocumentUri(provider, documentId)
        val results = LinkedBlockingQueue<ActivityResult>()

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val launcher = activity.activityResultRegistry.register(
                    "saf-probe",
                    ActivityResultContracts.StartActivityForResult(),
                ) { results.offer(it) }
                launcher.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                    putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri)
                })
            }
            clickLabel("Use this folder")
            clickLabel("Allow")
            val result = checkNotNull(results.poll(15, TimeUnit.SECONDS)) { "No folder picker result" }
            assertEquals(Activity.RESULT_OK, result.resultCode)
            val data = checkNotNull(result.data)
            val tree = checkNotNull(data.data)
            assertEquals(provider, tree.authority)
            assertEquals(documentId, DocumentsContract.getTreeDocumentId(tree))

            val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
            val access = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            assertEquals(access, data.flags and access)
            resolver.takePersistableUriPermission(tree, access)
            try {
                assertTrue(resolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission && it.isWritePermission })
                test(resolver, tree)
            } finally {
                resolver.releasePersistableUriPermission(tree, access)
            }
        }
    }

    private fun findInbox(resolver: ContentResolver, tree: Uri, documentId: String): Uri {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId)
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        )
        checkNotNull(resolver.query(children, columns, null, null, null)).use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.getString(1) == "Inbox.org") {
                    return DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0))
                }
            }
        }
        error("Inbox.org is missing from the selected test folder")
    }

    private fun checkTruncation(resolver: ContentResolver, root: Uri, original: Uri) {
        val source = read(resolver, original)
        assertTrue(source.decodeToString().startsWith("#+TITLE: Входящие"))
        val copy = checkNotNull(DocumentsContract.createDocument(
            resolver, root, "application/octet-stream", "probe-${UUID.randomUUID()}.org",
        ))
        try {
            write(resolver, copy, source)
            assertArrayEquals(source, read(resolver, copy))
            val replacement = "* Короткая копия 😀\n".encodeToByteArray()
            assertTrue(source.size > replacement.size)
            write(resolver, copy, replacement)
            assertArrayEquals(replacement, read(resolver, copy))
            assertArrayEquals(source, read(resolver, original))
        } finally {
            assertTrue("Temporary probe file could not be removed", DocumentsContract.deleteDocument(resolver, copy))
        }
    }

    private fun read(resolver: ContentResolver, uri: Uri): ByteArray =
        checkNotNull(resolver.openInputStream(uri)).use { it.readBytes() }

    private fun write(resolver: ContentResolver, uri: Uri, bytes: ByteArray) {
        checkNotNull(resolver.openOutputStream(uri, "rwt")).use { it.write(bytes) }
    }
}
