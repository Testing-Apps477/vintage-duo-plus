package desktop

import android.content.Context
import com.khumam.gbaduo.companion.PackCatalog
import com.khumam.gbaduo.library.artwork.UrlHttp
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import org.json.JSONArray

/**
 * Newer versions of this program, from the project's releases. A change to Windows alone replaces the downloads on the
 * newest release, so its number says nothing here: the build workflow writes the version on the download itself, in its
 * label. Everything that reaches the network blocks.
 */
object Updates {
    class Release(val version: String, val address: String, val size: Long, val sha256: String?)

    /** This version, or null when it runs from the sources. */
    val installed: String? = System.getProperty("jpackage.app-version")
    private val program = System.getProperty("jpackage.app-path")?.let(::File)

    /** From the zip, which has this file beside the program, it's replaced where it is. An installed one gets the installer. */
    private val portable get() = program != null && File(program.parentFile, "portable.txt").exists()

    private val prefs = AppFiles.context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    var atStart: Boolean
        get() = prefs.getBoolean("at_start", true)
        set(value) = prefs.edit().putBoolean("at_start", value).apply()

    private val folder = File(AppFiles.home, "update")
    private val problem = File(folder, "problem.txt")

    /** The newest version when it's newer than this one, or null. */
    fun check(): Release? {
        val response = UrlHttp().get("https://api.github.com/repos/$REPO/releases?per_page=100", mapOf("Accept" to "application/vnd.github+json"))
        if (response.code != 200) throw IOException("GitHub answered with ${response.code}. Try again later.")
        return newest(response.body.toString(Charsets.UTF_8), if (portable) ZIP else SETUP)?.takeIf { installed != null && PackCatalog.compareVersions(it.version, installed) > 0 }
    }

    /** The newest download called [name] in GitHub's list of releases. */
    fun newest(releases: String, name: String): Release? {
        val list = JSONArray(releases)
        return (0 until list.length()).map(list::getJSONObject)
            .filter { it.optString("tag_name").startsWith(TAG) && !it.optBoolean("draft") && !it.optBoolean("prerelease") }
            .flatMap { release -> release.getJSONArray("assets").let { assets -> (0 until assets.length()).map(assets::getJSONObject) } }
            .filter { it.optString("name") == name }
            .mapNotNull { asset ->
                val version = Regex("""\d+\.\d+\.\d+""").find(asset.optString("label"))?.value ?: return@mapNotNull null
                Release(version, asset.getString("browser_download_url"), asset.getLong("size"), asset.optString("digest").removePrefix("sha256:").takeIf { it.length == 64 })
            }
            .maxWithOrNull { a, b -> PackCatalog.compareVersions(a.version, b.version) }
    }

    /** Null when [progress], which gets how much of 1 is done, answers false to stop it. */
    fun download(release: Release, progress: (Float) -> Boolean): File? {
        folder.deleteRecursively()
        folder.mkdirs()
        val file = File(folder, release.address.substringAfterLast('/'))
        val connection = URI(release.address).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        val sum = MessageDigest.getInstance("SHA-256")
        var size = 0L
        try {
            if (connection.responseCode != 200) throw IOException("GitHub answered with ${connection.responseCode}. Try again later.")
            connection.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        sum.update(buffer, 0, n)
                        size += n
                        if (!progress((size.toFloat() / release.size).coerceAtMost(1f))) return null
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        val whole = size == release.size && (release.sha256 == null || release.sha256 == sum.digest().joinToString("") { "%02x".format(it) })
        if (!whole) { file.delete(); throw IOException("The download came in damaged. Try again.") }
        return file
    }

    /** Whether a game or another window of the program is open: its files can't be replaced then. */
    fun inUse(): Boolean {
        val path = program?.path ?: return false
        // The launcher starts a second process of itself, so this one's parent has the same program too.
        val own = generateSequence(ProcessHandle.current()) { it.parent().orElse(null) }.map { it.pid() }.toSet()
        return ProcessHandle.allProcesses().anyMatch { it.pid() !in own && it.info().command().orElse("").equals(path, ignoreCase = true) }
    }

    /** Hands [file] to a script that waits for this program to close, puts the new version in and opens it. */
    fun install(release: Release, file: File) {
        val script = File(folder, "update.ps1")
        script.writeBytes(Updates::class.java.getResourceAsStream("/update.ps1")!!.use { it.readBytes() })
        val started = File(folder, "started")
        started.delete()
        val shell = File(System.getenv("SystemRoot") ?: "C:\\Windows", "System32\\WindowsPowerShell\\v1.0\\powershell.exe")
        val process = ProcessBuilder(shell.path, "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-ExecutionPolicy", "Bypass",
            "-File", script.path, "-Folder", program!!.parent, "-Download", file.path)
            .directory(folder).redirectErrorStream(true).redirectOutput(File(folder, "log.txt")).start()
        repeat(150) {
            if (started.exists()) {
                prefs.edit().putString("to", release.version).commit()
                return
            }
            if (!process.isAlive) throw IOException("Windows didn't let the update start. The download is in $folder")
            Thread.sleep(100)
        }
        process.destroy()
        throw IOException("Windows didn't let the update start. The download is in $folder")
    }

    /** What to say about an update that just ran, once. */
    fun outcome(): String? {
        val to = prefs.getString("to", null) ?: return null
        prefs.edit().remove("to").apply()
        val why = problem.takeIf { it.exists() }?.readText()?.trim()
        if (to != installed) return "The update to $to didn't go through${why?.let { ": $it" } ?: "."}"
        folder.deleteRecursively()
        return "Updated to version $to"
    }

    const val REPO = "Testing-Apps477/vintage-duo-plus"
    const val SETUP = "Vintage-Duo-Plus-Windows-Setup.exe"
    const val ZIP = "Vintage-Duo-Plus-Windows.zip"
    private const val TAG = "vintage-ss-full-"
}
