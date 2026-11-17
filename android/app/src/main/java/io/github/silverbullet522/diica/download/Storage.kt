package io.github.silverbullet522.diica.download

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** A folder the downloader writes into: the user's chosen tree, or plain files in tests. */
interface StorageFolder {
    /** Size of the file called name, or null when there is none. */
    fun fileSize(name: String): Long?

    /** The subfolder called name; created when create is true. */
    fun subfolder(name: String, create: Boolean): StorageFolder?

    /**
     * Write name via "name.part", moved into place only after block succeeds;
     * an existing file of that name is replaced (like Python's os.replace).
     */
    fun write(name: String, block: (OutputStream) -> Unit)

    fun readText(name: String): String?
}

/** The first saved image called base plus one of the known extensions, if any. */
fun StorageFolder.savedVariant(base: String): String? =
    IMAGE_EXTENSIONS.values.map { base + it }.firstOrNull { (fileSize(it) ?: 0L) > 0L }

class FileFolder(private val directory: File) : StorageFolder {
    override fun fileSize(name: String): Long? = File(directory, name).takeIf { it.isFile }?.length()

    override fun subfolder(name: String, create: Boolean): StorageFolder? {
        val child = File(directory, name)
        if (create) child.mkdirs()
        return if (child.isDirectory) FileFolder(child) else null
    }

    override fun write(name: String, block: (OutputStream) -> Unit) {
        directory.mkdirs()
        val temporary = File(directory, "$name.part")
        try {
            temporary.outputStream().use(block)
            Files.move(temporary.toPath(), File(directory, name).toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
    }

    override fun readText(name: String): String? =
        File(directory, name).takeIf { it.isFile }?.readText(Charsets.UTF_8)
}

/**
 * A folder inside a tree the user granted through the system folder picker.
 * Children are listed once with a single query and kept up to date as we write.
 */
class SafFolder(
    private val context: Context,
    private val treeUri: Uri,
    private val documentId: String,
) : StorageFolder {
    private data class Child(val documentId: String, val directory: Boolean, val size: Long)

    private val resolver get() = context.contentResolver
    private var cache: MutableMap<String, Child>? = null

    private val documentUri: Uri get() = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)

    private fun children(): MutableMap<String, Child> {
        cache?.let { return it }
        val result = HashMap<String, Child>()
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
        val projection = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
        resolver.query(uri, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1) ?: continue
                val size = if (cursor.isNull(3)) 0L else cursor.getLong(3)
                result[name] = Child(cursor.getString(0), cursor.getString(2) == Document.MIME_TYPE_DIR, size)
            }
        }
        cache = result
        return result
    }

    override fun fileSize(name: String): Long? = children()[name]?.takeIf { !it.directory }?.size

    override fun subfolder(name: String, create: Boolean): StorageFolder? {
        children()[name]?.let { child ->
            return if (child.directory) SafFolder(context, treeUri, child.documentId) else null
        }
        if (!create) return null
        val created = DocumentsContract.createDocument(resolver, documentUri, Document.MIME_TYPE_DIR, name)
            ?: throw IOException("无法创建文件夹：$name")
        val id = DocumentsContract.getDocumentId(created)
        children()[displayName(created) ?: name] = Child(id, true, 0L)
        return SafFolder(context, treeUri, id)
    }

    override fun write(name: String, block: (OutputStream) -> Unit) {
        val partName = "$name.part"
        children().remove(partName)?.let { delete(it.documentId) }
        // octet-stream keeps the provider from adding an extension to the temporary name.
        val part = DocumentsContract.createDocument(resolver, documentUri, "application/octet-stream", partName)
            ?: throw IOException("无法创建文件：$name")
        var finished = false
        try {
            var written = 0L
            val output = resolver.openOutputStream(part, "w") ?: throw IOException("无法写入文件：$name")
            output.use { stream ->
                val counting = object : OutputStream() {
                    override fun write(b: Int) { stream.write(b); written++ }
                    override fun write(b: ByteArray, off: Int, len: Int) { stream.write(b, off, len); written += len }
                    override fun flush() = stream.flush()
                }
                block(counting)
            }
            // Providers make "name (1)" rather than overwrite, so clear the old file first.
            children().remove(name)?.let { delete(it.documentId) }
            val renamed = DocumentsContract.renameDocument(resolver, part, name) ?: part
            val actual = displayName(renamed)
            if (actual != null && actual != name) {
                delete(DocumentsContract.getDocumentId(renamed))
                throw IOException("无法保存文件：$name")
            }
            children()[name] = Child(DocumentsContract.getDocumentId(renamed), false, written)
            finished = true
        } finally {
            if (!finished) runCatching { DocumentsContract.deleteDocument(resolver, part) }
        }
    }

    override fun readText(name: String): String? {
        val child = children()[name]?.takeIf { !it.directory } ?: return null
        val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, child.documentId)
        return try {
            resolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        } catch (e: FileNotFoundException) {
            null
        }
    }

    private fun delete(id: String) {
        runCatching { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(treeUri, id)) }
    }

    private fun displayName(uri: Uri): String? =
        resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    companion object {
        /** The "DiiCa Images" folder in the chosen tree (or the tree itself when it has that name). */
        fun saveRoot(context: Context, treeUri: Uri): StorageFolder {
            val rootId = DocumentsContract.getTreeDocumentId(treeUri)
            val root = SafFolder(context, treeUri, rootId)
            val rootName = root.displayName(DocumentsContract.buildDocumentUriUsingTree(treeUri, rootId))
            return if (rootName == ROOT_FOLDER) root
            else root.subfolder(ROOT_FOLDER, create = true) ?: throw IOException("无法创建文件夹：$ROOT_FOLDER")
        }
    }
}
