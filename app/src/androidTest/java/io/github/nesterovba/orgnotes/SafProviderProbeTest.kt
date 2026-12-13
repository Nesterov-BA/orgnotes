package io.github.nesterovba.orgnotes

import android.app.Activity
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.github.nesterovba.orgnotes.ui.MainActivity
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
        val documentId = "primary:Documents/$folder"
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
            clickPickerButton("Use this folder")
            clickPickerButton("Allow")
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
                val root = DocumentsContract.buildDocumentUriUsingTree(tree, documentId)
                val original = findInbox(resolver, tree, documentId)
                checkTruncation(resolver, root, original)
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

    private fun clickPickerButton(label: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = SystemClock.elapsedRealtime() + 15_000
        while (SystemClock.elapsedRealtime() < deadline) {
            val matches = automation.rootInActiveWindow?.findAccessibilityNodeInfosByText(label).orEmpty()
            for (node in matches) {
                if (node.text?.toString()?.equals(label, ignoreCase = true) != true) continue
                val button = if (node.isClickable) node else node.parent
                if (button?.isEnabled == true && button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            }
            SystemClock.sleep(200)
        }
        error("Could not click DocumentsUI button: $label")
    }
}
