package io.github.nesterovba.orgnotes

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.provider.DocumentsContract
import android.webkit.WebView
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.github.nesterovba.orgnotes.data.FolderAccess
import io.github.nesterovba.orgnotes.ui.MainActivity
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.json.JSONTokener
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class FolderSelectionTest {
    @Test
    fun t006_selectCancelRestoreRevokeAndReselect() {
        val folder = InstrumentationRegistry.getArguments().getString("safSelectionFolder").orEmpty()
        assumeTrue("Set safSelectionFolder on a dedicated AVD", folder.isNotEmpty())
        require(folder.matches(Regex("OrgNotes-P101-[A-Za-z0-9-]+")))
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val resolver = context.contentResolver
        val provider = "com.android.externalstorage.documents"
        val id = "primary:Documents/$folder"
        val tree = DocumentsContract.buildTreeDocumentUri(provider, id)
        check(resolver.persistedUriPermissions.isEmpty()) { "Use a fresh test installation" }

        // Only steer DocumentsUI to the staged directory. The app launches and handles the picker.
        val monitor = TestPicker(provider, id)
        fun selectFolder() {
            clickLabel(context.getString(R.string.choose_folder))
            awaitLabel(folder)
            clickLabel("Use this folder")
            clickLabel("Allow")
            awaitLabel(context.getString(R.string.folder_access))
            awaitLabel(folder)
            assertTrue(resolver.persistedUriPermissions.any {
                it.uri == tree && it.isReadPermission && it.isWritePermission
            })
        }

        instrumentation.addMonitor(monitor)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                selectFolder()
                scenario.onActivity { monitor.cancelNext = true }
                clickLabel(context.getString(R.string.change_folder))
                assertTrue(monitor.cancelled.await(5, TimeUnit.SECONDS))
                instrumentation.waitForIdleSync()
                awaitLabel(folder)
                awaitLabel(context.getString(R.string.folder_access))
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                awaitLabel(folder)
                awaitLabel(context.getString(R.string.folder_access))
                scenario.moveToState(Lifecycle.State.CREATED)
                resolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                scenario.moveToState(Lifecycle.State.RESUMED)
                awaitLabel(context.getString(R.string.folder_read_only))
                scenario.moveToState(Lifecycle.State.CREATED)
                resolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                scenario.moveToState(Lifecycle.State.RESUMED)
                awaitLabel(context.getString(R.string.folder_permission_error))
                selectFolder()
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test
    fun t008_displaysSortedTreeAndRestoresExpandedBranches() {
        withFixtureTree(afterClose = {
            ActivityScenario.launch(MainActivity::class.java).use {
                awaitLabel("Groups.org")
                clickLabel("Mathematics")
                awaitLabel("文法.org")
            }
        }) {
            awaitLabel("Mathematics")
            val folders = listOf("assets", "cases", "EmptyFolder", "Mathematics")
            assertEquals(folders, visibleLabels().filter { it in folders })
            clickLabel("Mathematics")
            clickLabel("Algebra")
            awaitLabel("Groups.org")
            clickLabel("Mathematics")
            awaitCollapsedBranch("Mathematics", "Groups.org")
            clickLabel("日本語")
            awaitLabel("文法.org")
            clickLabel("Mathematics")
            awaitLabel("Groups.org")
        }
    }

    @Test
    fun t010_opensInboxAndEmptyNotesWithoutWriting() {
        withFixtureTree { scenario ->
            val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
            val tree = resolver.persistedUriPermissions.single().uri
            fun bytes(name: String): ByteArray {
                val id = DocumentsContract.getTreeDocumentId(tree) + "/" + name
                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                return checkNotNull(resolver.openInputStream(uri)).use { it.readBytes() }
            }

            val original = bytes("Inbox.org")
            assertTrue(original.decodeToString().startsWith("#+TITLE: Входящие"))
            assertEquals(0, bytes("Empty.org").size)
            clickLabel("cases")
            scrollToLabel("invalid-utf8.org")
            clickLabel("invalid-utf8.org")
            awaitLabel(string(R.string.note_invalid_utf8))
            clickLabel(string(R.string.retry))
            awaitLabel(string(R.string.note_invalid_utf8))
            clickLabel(string(R.string.back_to_files))

            scrollToLabel("Inbox.org")
            clickLabel("Inbox.org")
            awaitReading(scenario, "header", "Входящие")
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            clickLabel("Empty.org")
            awaitLabel(string(R.string.empty_note))
            clickLabel(string(R.string.back_to_files))
            clickLabel("Inbox.org")
            awaitReading(scenario, "header", "Входящие")
            assertArrayEquals(original, bytes("Inbox.org"))
            assertEquals(0, bytes("Empty.org").size)
        }
    }

    @Test
    fun t011_refreshAndResumeReflectExternalChangesAndRevokedAccess() {
        withFixtureTree { scenario ->
            val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
            val tree = resolver.persistedUriPermissions.single().uri
            val parentId = DocumentsContract.getTreeDocumentId(tree) + "/EmptyFolder"
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, parentId)
            clickLabel("EmptyFolder")
            awaitLabel(string(R.string.empty_folder))

            // Change only a throwaway document through the provider, outside the app's repository.
            val token = UUID.randomUUID().toString().take(8)
            val original = "A-$token.org"
            val renamed = "B-$token.org"
            var file = checkNotNull(DocumentsContract.createDocument(
                resolver, parent, "application/octet-stream", original,
            ))
            var deleted = false
            try {
                clickLabel(string(R.string.refresh))
                awaitLabel(original)
                scenario.moveToState(Lifecycle.State.CREATED)
                file = checkNotNull(DocumentsContract.renameDocument(resolver, file, renamed))
                scenario.moveToState(Lifecycle.State.RESUMED)
                awaitLabel(renamed)
                assertTrue(original !in visibleLabels())

                clickLabel(renamed)
                awaitLabel(string(R.string.empty_note))
                val changed = "* Внешняя правка"
                checkNotNull(resolver.openOutputStream(file, "rwt")).use { it.write(changed.encodeToByteArray()) }
                clickLabel(string(R.string.refresh))
                awaitReading(scenario, "h1", "Внешняя правка")
                scenario.moveToState(Lifecycle.State.CREATED)
                deleted = DocumentsContract.deleteDocument(resolver, file)
                assertTrue(deleted)
                scenario.moveToState(Lifecycle.State.RESUMED)
                awaitLabel(string(R.string.note_missing))
                clickLabel(string(R.string.back_to_files))
                awaitLabel(string(R.string.empty_folder))
                assertTrue(renamed !in visibleLabels())
            } finally {
                if (!deleted) check(DocumentsContract.deleteDocument(resolver, file))
            }

            resolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clickLabel(string(R.string.refresh))
            awaitLabel(string(R.string.folder_permission_error))
            awaitLabel(string(R.string.choose_folder))
        }
    }

    @Test
    fun t012_deliversHostileSourceAsTextInTheLocalWebView() {
        withFixtureTree { scenario ->
            val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
            val tree = resolver.persistedUriPermissions.single().uri
            val id = DocumentsContract.getTreeDocumentId(tree) + "/cases/hostile.org"
            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
            val source = checkNotNull(resolver.openInputStream(uri)).bufferedReader().use { it.readText() }
            clickLabel("cases")
            scrollToLabel("hostile.org")
            clickLabel("hostile.org")
            awaitReading(scenario, "pre", source.substringAfter("\n\n").substringBefore("\n\n"))
            clickLabel(string(R.string.back_to_files))
            scrollToLabel("markup.org")
            clickLabel("markup.org")
            awaitReading(scenario, "table tbody tr td", "alpha")
            awaitReading(scenario, "pre code", "Текст с <угловыми скобками>.\n")
        }
    }

    private fun awaitReading(scenario: ActivityScenario<MainActivity>, selector: String, expected: String) {
        val deadline = SystemClock.elapsedRealtime() + 15_000
        val responses = LinkedBlockingQueue<String>()
        val script = """
            (() => {
                if (!window.orgNotes || window !== window.top ||
                    location.origin !== "https://appassets.androidplatform.net" ||
                    document.querySelector("main script, main iframe, main img, main a, main [style]")) return null;
                return document.querySelector("main article $selector")?.textContent;
            })()
        """.trimIndent()
        while (SystemClock.elapsedRealtime() < deadline) {
            scenario.onActivity { activity ->
                val web = activity.findViewById<WebView>(R.id.frontend_webview)
                if (web != null && web.alpha == 1f && web.isShown) {
                    web.evaluateJavascript(script) { responses.offer(it ?: "null") }
                }
            }
            val response = responses.poll(150, TimeUnit.MILLISECONDS)
            if (response != null && JSONTokener(response).nextValue() == expected &&
                string(R.string.loading_note) !in visibleLabels()
            ) return
            SystemClock.sleep(100)
        }
        error("The active document WebView did not display the expected reading element: $selector")
    }

    private fun string(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun withFixtureTree(
        afterClose: () -> Unit = {},
        test: (ActivityScenario<MainActivity>) -> Unit,
    ) {
        val args = InstrumentationRegistry.getArguments()
        val folder = args.getString("safRepositoryFolder").orEmpty()
        assumeTrue("Set safRepositoryFolder on a dedicated AVD", folder.isNotEmpty())
        require(folder.matches(Regex("OrgNotes-P102-[A-Za-z0-9-]+")))
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val resolver = context.contentResolver
        val provider = "com.android.externalstorage.documents"
        val id = "primary:Documents/$folder/vault"
        val tree = DocumentsContract.buildTreeDocumentUri(provider, id)
        val previous = resolver.persistedUriPermissions
        val selection = args.getString("safSelectionFolder").orEmpty()
        check(previous.isEmpty() || (selection.matches(Regex("OrgNotes-P101-[A-Za-z0-9-]+")) &&
            previous.single().uri == DocumentsContract.buildTreeDocumentUri(provider, "primary:Documents/$selection")))
        // A previous run may have left this test tree expanded even after releasing its grant.
        runBlocking { FolderAccess(context).saveExpansion(tree, emptySet()) }
        val picker = TestPicker(provider, id)
        instrumentation.addMonitor(picker)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                clickLabel(context.getString(if (previous.isEmpty()) R.string.choose_folder else R.string.change_folder))
                awaitLabel("vault")
                clickLabel("Use this folder")
                clickLabel("Allow")
                awaitLabel(context.getString(R.string.folder_access))
                check(resolver.persistedUriPermissions.single().uri == tree)
                test(scenario)
            }
            afterClose()
        } finally {
            instrumentation.removeMonitor(picker)
            if (resolver.persistedUriPermissions.any { it.uri == tree }) {
                resolver.releasePersistableUriPermission(
                    tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
    }

    private class TestPicker(val provider: String, val id: String) : Instrumentation.ActivityMonitor() {
        val cancelled = CountDownLatch(1)
        var cancelNext = false
        override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
            if (intent.action != Intent.ACTION_OPEN_DOCUMENT_TREE) return null
            if (cancelNext) {
                cancelNext = false
                cancelled.countDown()
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
            intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri(provider, id))
            return null
        }
    }
}
