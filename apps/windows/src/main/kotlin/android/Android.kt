// The few Android calls made by the code shared with the phone app, for desktop.
package android.content

import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import org.json.JSONArray
import org.json.JSONObject

/** Settings under one name, kept as a JSON file. [defaults]: what a PC starts with instead of the phone's defaults. */
class SharedPreferences internal constructor(private val file: File, private val defaults: Map<String, Any> = emptyMap()) {
    private var saved = JSONObject()
    private var readAt = 0L
    private var stamp = -1L

    /** The library and each game are programs of their own, writing the same files: another one's change is picked up here. */
    private val values: JSONObject get() {
        val now = System.nanoTime()
        if (stamp < 0 || now - readAt > 250_000_000) reload()
        return saved
    }

    private fun reload() {
        readAt = System.nanoTime()
        val found = file.lastModified()
        if (found == stamp) return
        val text = runCatching { if (found == 0L) "{}" else file.readText() }.getOrNull() ?: return
        saved = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
        stamp = found
    }

    val all: Map<String, Any?> @Synchronized get() = values.toMap()

    @Synchronized fun getString(key: String, default: String?): String? = values.optString(key, null) ?: defaults[key] as? String ?: default
    @Synchronized fun getBoolean(key: String, default: Boolean): Boolean = values.optBoolean(key, defaults[key] as? Boolean ?: default)
    @Synchronized fun getInt(key: String, default: Int): Int = values.optInt(key, defaults[key] as? Int ?: default)
    @Synchronized fun getLong(key: String, default: Long): Long = values.optLong(key, default)
    @Synchronized fun getStringSet(key: String, default: Set<String>?): Set<String>? =
        values.optJSONArray(key)?.map { it.toString() }?.toSet() ?: default
    @Synchronized fun contains(key: String): Boolean = values.has(key)

    fun edit() = Editor()

    inner class Editor {
        private val changes = LinkedHashMap<String, Any?>()
        private var clearing = false
        fun putString(key: String, value: String?) = apply { changes[key] = value }
        fun putStringSet(key: String, value: Set<String>?) = apply { changes[key] = value?.let { JSONArray(it) } }
        fun putBoolean(key: String, value: Boolean) = apply { changes[key] = value }
        fun putLong(key: String, value: Long) = apply { changes[key] = value }
        fun putInt(key: String, value: Int) = apply { changes[key] = value }
        fun clear() = apply { clearing = true }
        fun remove(key: String) = apply { changes[key] = null }
        fun apply() { commit() }

        fun commit(): Boolean = synchronized(this@SharedPreferences) {
            stamp = -1
            reload()
            val values = saved
            if (clearing) values.keySet().toList().forEach(values::remove)
            changes.forEach { (key, value) -> if (value == null) values.remove(key) else values.put(key, value) }
            runCatching {
                file.parentFile.mkdirs()
                val partial = File(file.path + ".part")
                partial.writeText(values.toString(2))
                java.nio.file.Files.move(partial.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                stamp = file.lastModified()
            }.isSuccess
        }
    }
}

/** The app: its data folder, its bundled files and its texts. */
class Context(val filesDir: File, private val defaults: Map<String, Map<String, Any>> = emptyMap()) {
    private val preferences = HashMap<String, SharedPreferences>()

    val assets = Assets()
    val contentResolver = ContentResolver()
    val resources = Resources()
    val applicationContext get() = this

    @Synchronized
    fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        preferences.getOrPut(name) { SharedPreferences(File(filesDir, "settings/$name.json"), defaults[name].orEmpty()) }

    fun getString(text: String, vararg args: Any?): String = if (args.isEmpty()) text else text.format(*args)

    class Resources { val configuration = Configuration() }
    class Configuration { val locales = listOf(java.util.Locale.getDefault()) }

    class Assets {
        fun open(path: String): InputStream =
            Context::class.java.classLoader.getResourceAsStream(path) ?: throw FileNotFoundException(path)
    }

    companion object {
        const val MODE_PRIVATE = 0
    }
}

/** Android hands out files as addresses, and folders as tables of them: here they are the PC's own files. */
class ContentResolver {
    fun openInputStream(uri: Uri): InputStream? = uri.file.takeIf { it.isFile }?.inputStream()

    /** A folder's files, or the one file. */
    fun query(uri: Uri, columns: Array<String>, where: String?, args: Array<String>?, order: String?): Cursor =
        Cursor((if (uri.file.isDirectory) uri.file.listFiles().orEmpty().toList() else listOf(uri.file)).map { file ->
            columns.map { column ->
                when (column) {
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID -> file.path
                    DocumentsContract.Document.COLUMN_MIME_TYPE ->
                        if (file.isDirectory) DocumentsContract.Document.MIME_TYPE_DIR else "application/octet-stream"
                    else -> file.name
                }
            }
        })
}

class Cursor(private val rows: List<List<String>>) : AutoCloseable {
    private var at = -1
    fun moveToFirst(): Boolean { at = 0; return rows.isNotEmpty() }
    fun moveToNext(): Boolean = ++at < rows.size
    fun getString(column: Int): String = rows[at][column]
    override fun close() {}
}
