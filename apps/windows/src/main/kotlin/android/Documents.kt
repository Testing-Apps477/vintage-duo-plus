package android.provider

import android.net.Uri
import java.io.File

object OpenableColumns { const val DISPLAY_NAME = "_display_name" }

/** A document's id is its path. */
object DocumentsContract {
    fun getTreeDocumentId(tree: Uri): String = tree.file.path
    fun buildChildDocumentsUriUsingTree(tree: Uri, id: String) = Uri(File(id))
    fun buildDocumentUriUsingTree(tree: Uri, id: String) = Uri(File(id))

    object Document {
        const val COLUMN_DOCUMENT_ID = "document_id"
        const val COLUMN_DISPLAY_NAME = "_display_name"
        const val COLUMN_MIME_TYPE = "mime_type"
        const val MIME_TYPE_DIR = "vnd.android.document/directory"
    }
}
