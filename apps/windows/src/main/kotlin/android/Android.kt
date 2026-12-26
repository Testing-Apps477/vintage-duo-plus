// The few Android calls made by the code shared with the phone app, for desktop.
package android.content

import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import org.json.JSONObject

/** Settings under one name, kept as a JSON file. */
class SharedPreferences internal constructor(private val file: File) {
    private val values: JSONObject = runCatching { JSONObject(file.readText()) }.getOrElse { JSONObject() }

    val all: Map<String, Any?> @Synchronized get() = values.toMap()

    @Synchronized fun getString(key: String, default: String?): String? = values.optString(key, null) ?: default
    @Synchronized fun getBoolean(key: String, default: Boolean): Boolean = values.optBoolean(key, default)
    @Synchronized fun getInt(key: String, default: Int): Int = values.optInt(key, default)

    fun edit() = Editor()

    inner class Editor {
        private val changes = LinkedHashMap<String, Any?>()
        fun putString(key: String, value: String?) = apply { changes[key] = value }
        fun putBoolean(key: String, value: Boolean) = apply { changes[key] = value }
        fun putInt(key: String, value: Int) = apply { changes[key] = value }
        fun remove(key: String) = apply { changes[key] = null }
        fun apply() { commit() }

        fun commit(): Boolean = synchronized(this@SharedPreferences) {
            changes.forEach { (key, value) -> if (value == null) values.remove(key) else values.put(key, value) }
            runCatching {
                file.parentFile.mkdirs()
                val partial = File(file.path + ".part")
                partial.writeText(values.toString(2))
                java.nio.file.Files.move(partial.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }.isSuccess
        }
    }
}

/** The app: its data folder, its bundled files and its texts. */
class Context(val filesDir: File) {
    private val preferences = HashMap<String, SharedPreferences>()

    val assets = Assets()

    @Synchronized
    fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        preferences.getOrPut(name) { SharedPreferences(File(filesDir, "settings/$name.json")) }

    fun getString(text: String, vararg args: Any?): String = if (args.isEmpty()) text else text.format(*args)

    class Assets {
        fun open(path: String): InputStream =
            Context::class.java.classLoader.getResourceAsStream(path) ?: throw FileNotFoundException(path)
    }

    companion object {
        const val MODE_PRIVATE = 0
    }
}
