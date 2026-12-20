package io.github.nesterovba.orgnotes.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.charset.CharacterCodingException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class DocumentEntry(
    val uri: Uri,
    val name: String,
    val mimeType: String,
    val flags: Int,
) {
    val isDirectory: Boolean get() = mimeType == Document.MIME_TYPE_DIR
}

internal data class LocatedDocument(val entry: DocumentEntry, val parents: List<Uri>)

internal sealed interface DocumentResult<out T> {
    data class Success<T>(val value: T) : DocumentResult<T>
    enum class Error : DocumentResult<Nothing> {
        PERMISSION, NOT_FOUND, PROVIDER, LOADING, INVALID_UTF8, TOO_LARGE
    }
}

internal class DocumentRepository(
    private val resolver: ContentResolver,
    private val tree: Uri,
) {
    suspend fun listChildren(parent: Uri? = null): DocumentResult<List<DocumentEntry>> = documentIo {
        val id = if (parent == null) DocumentsContract.getTreeDocumentId(tree) else checkedId(parent)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
        val columns = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_FLAGS,
        )
        val cursor = resolver.query(children, columns, null, null, null)
            ?: return@documentIo DocumentResult.Error.PROVIDER
        cursor.use {
            if (it.extras.getString(DocumentsContract.EXTRA_ERROR) != null) {
                return@documentIo DocumentResult.Error.PROVIDER
            }
            if (it.extras.getBoolean(DocumentsContract.EXTRA_LOADING)) {
                return@documentIo DocumentResult.Error.LOADING
            }
            val entries = mutableListOf<DocumentEntry>()
            while (it.moveToNext()) {
                currentCoroutineContext().ensureActive()
                val childId = it.getString(0) ?: return@documentIo DocumentResult.Error.PROVIDER
                entries.add(DocumentEntry(
                    uri = DocumentsContract.buildDocumentUriUsingTree(tree, childId),
                    name = it.getString(1) ?: return@documentIo DocumentResult.Error.PROVIDER,
                    mimeType = it.getString(2) ?: return@documentIo DocumentResult.Error.PROVIDER,
                    flags = it.getInt(3),
                ))
            }
            DocumentResult.Success(entries)
        }
    }

    suspend fun resolveRelative(
        parents: List<Uri>,
        target: RelativePath,
    ): DocumentResult<LocatedDocument> = withContext(Dispatchers.IO) {
        val folders = parents.take(target.depth).toMutableList()
        for ((index, name) in target.names.withIndex()) {
            val children = when (val result = listChildren(folders.lastOrNull())) {
                is DocumentResult.Error -> return@withContext result
                is DocumentResult.Success -> result.value
            }
            val child = children.singleOrNull { it.name == name }
                ?: return@withContext DocumentResult.Error.NOT_FOUND
            if (index == target.names.lastIndex) {
                if (child.isDirectory) return@withContext DocumentResult.Error.NOT_FOUND
                return@withContext DocumentResult.Success(LocatedDocument(child, folders))
            }
            if (!child.isDirectory) return@withContext DocumentResult.Error.NOT_FOUND
            folders.add(child.uri)
        }
        DocumentResult.Error.NOT_FOUND
    }

    suspend fun read(uri: Uri): DocumentResult<NoteSource> = documentIo {
        checkedId(uri)
        val stream = resolver.openInputStream(uri) ?: return@documentIo DocumentResult.Error.PROVIDER
        stream.use { readUtf8(it) }
    }

    suspend fun readImage(entry: DocumentEntry, mime: String): DocumentResult<NoteImage> = documentIo {
        checkedId(entry.uri)
        val stream = resolver.openInputStream(entry.uri) ?: return@documentIo DocumentResult.Error.PROVIDER
        val bytes = when (val result = stream.use { readBounded(it, MAX_IMAGE_BYTES) }) {
            is DocumentResult.Error -> return@documentIo result
            is DocumentResult.Success -> result.value
        }
        checkImage(bytes, mime)
    }

    private fun checkedId(uri: Uri): String {
        val id = DocumentsContract.getDocumentId(uri)
        if (DocumentsContract.buildDocumentUriUsingTree(tree, id) != uri) {
            throw SecurityException("Document belongs to another tree")
        }
        return id
    }
}

internal suspend fun <T> documentIo(block: suspend () -> DocumentResult<T>): DocumentResult<T> =
    withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            DocumentResult.Error.PERMISSION
        } catch (e: FileNotFoundException) {
            DocumentResult.Error.NOT_FOUND
        } catch (e: CharacterCodingException) {
            DocumentResult.Error.INVALID_UTF8
        } catch (e: IOException) {
            DocumentResult.Error.PROVIDER
        } catch (e: RuntimeException) {
            // Binder can propagate unchecked exceptions from a document provider.
            DocumentResult.Error.PROVIDER
        }
    }
