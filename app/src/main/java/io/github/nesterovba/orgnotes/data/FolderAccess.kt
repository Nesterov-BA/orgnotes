package io.github.nesterovba.orgnotes.data

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
import androidx.core.net.toUri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private val Context.settings by preferencesDataStore(name = "settings")
private val folderKey = stringPreferencesKey("folder_uri")
private val expandedKey = stringSetPreferencesKey("expanded_folders")
private const val READ = Intent.FLAG_GRANT_READ_URI_PERMISSION
private const val WRITE = Intent.FLAG_GRANT_WRITE_URI_PERMISSION

internal sealed interface FolderState {
    data object Checking : FolderState
    data object Empty : FolderState
    data class Open(
        val uri: Uri,
        val name: String,
        val writeGranted: Boolean,
        val expanded: Set<String> = emptySet(),
    ) : FolderState
    enum class Error : FolderState { PERMISSION, UNAVAILABLE, SETTINGS, PICKER }
}

internal class FolderAccess(context: Context) {
    private val settings = context.applicationContext.settings
    private val resolver = context.contentResolver

    suspend fun restore(): FolderState = access {
        val preferences = settings.data.first()
        val saved = preferences[folderKey] ?: return@access FolderState.Empty
        inspect(saved.toUri(), preferences[expandedKey].orEmpty())
    }

    suspend fun saveExpansion(tree: Uri, expanded: Set<String>) {
        settings.edit {
            if (it[folderKey] == tree.toString()) it[expandedKey] = expanded
        }
    }

    suspend fun select(uri: Uri?, flags: Int): FolderState = access {
        if (uri == null || uri.scheme != ContentResolver.SCHEME_CONTENT ||
            !DocumentsContract.isTreeUri(uri) || flags and READ == 0 ||
            flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION == 0
        ) return@access FolderState.Error.PERMISSION

        val preferences = settings.data.first()
        val previous = preferences[folderKey]?.toUri()
        val requested = flags and (READ or WRITE)
        val original = persistedFlags(uri)
        resolver.takePersistableUriPermission(uri, requested)
        var saved = false
        try {
            val folder = inspect(uri, if (previous == uri) preferences[expandedKey].orEmpty() else emptySet())
            if (folder !is FolderState.Open) return@access folder
            settings.edit {
                if (previous != uri) it.remove(expandedKey)
                it[folderKey] = uri.toString()
            }
            saved = true
            if (previous != null && previous != uri) release(previous, READ or WRITE)
            folder
        } finally {
            // A failed switch must keep the previous folder and its permissions intact.
            if (!saved) release(uri, requested and original.inv())
        }
    }

    private fun inspect(uri: Uri, expanded: Set<String>): FolderState {
        val flags = persistedFlags(uri)
        if (flags and READ == 0) return FolderState.Error.PERMISSION
        val root = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        val columns = arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        resolver.query(root, columns, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && cursor.getString(1) == Document.MIME_TYPE_DIR) {
                val name = cursor.getString(0) ?: return FolderState.Error.UNAVAILABLE
                return FolderState.Open(uri, name, flags and WRITE != 0, expanded)
            }
        }
        return FolderState.Error.UNAVAILABLE
    }

    private fun persistedFlags(uri: Uri): Int {
        val grant = resolver.persistedUriPermissions.firstOrNull { it.uri == uri } ?: return 0
        return (if (grant.isReadPermission) READ else 0) or (if (grant.isWritePermission) WRITE else 0)
    }

    private fun release(uri: Uri, flags: Int) {
        if (flags == 0) return
        try {
            resolver.releasePersistableUriPermission(uri, flags)
        } catch (e: SecurityException) {
            Log.w("FolderAccess", "Folder permission could not be released", e)
        }
    }

    private suspend fun access(block: suspend () -> FolderState): FolderState = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            FolderState.Error.PERMISSION
        } catch (e: IOException) {
            FolderState.Error.SETTINGS
        } catch (e: RuntimeException) {
            // Content providers can propagate runtime errors through ContentResolver.
            Log.w("FolderAccess", "Could not access folder", e)
            FolderState.Error.UNAVAILABLE
        }
    }
}
