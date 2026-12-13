package io.github.nesterovba.orgnotes

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.provider.DocumentsContract
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.github.nesterovba.orgnotes.data.FolderAccess
import io.github.nesterovba.orgnotes.ui.MainActivity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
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
            ActivityScenario.launch(MainActivity::class.java).use {
                clickLabel(context.getString(if (previous.isEmpty()) R.string.choose_folder else R.string.change_folder))
                awaitLabel("vault")
                clickLabel("Use this folder")
                clickLabel("Allow")
                awaitLabel(context.getString(R.string.folder_access))
                awaitLabel("Mathematics")
                val folders = listOf("assets", "cases", "EmptyFolder", "Mathematics")
                assertEquals(folders, visibleLabels().filter { it in folders })
                clickLabel("Mathematics")
                clickLabel("Algebra")
                awaitLabel("Groups.org")
                clickLabel("Mathematics")
                awaitLabel("日本語")
                assertTrue("Groups.org" !in visibleLabels())
                clickLabel("日本語")
                awaitLabel("文法.org")
                clickLabel("Mathematics")
                awaitLabel("Groups.org")
            }
            ActivityScenario.launch(MainActivity::class.java).use {
                awaitLabel("Groups.org")
                clickLabel("Mathematics")
                awaitLabel("文法.org")
            }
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
