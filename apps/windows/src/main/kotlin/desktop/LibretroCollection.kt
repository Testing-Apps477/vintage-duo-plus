package desktop

import com.khumam.gbaduo.artwork.ArtworkHttp
import com.khumam.gbaduo.artwork.ArtworkRequest
import com.khumam.gbaduo.library.Platform
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject

/** Libretro's covers as they stand on GitHub, for when their own server is down. */
object LibretroCollection {
    private const val WEEK = 7 * 24 * 60 * 60 * 1000L
    private const val LIST_BYTES = 24 * 1024 * 1024
    private const val COVERS = "Named_Boxarts"
    private val folder = File(AppFiles.home, "cover-lists")
    private val lists = ConcurrentHashMap<Platform, List<String>>()

    private fun repository(platform: Platform) = when (platform) {
        Platform.GB -> "Nintendo_-_Game_Boy"
        Platform.GBC -> "Nintendo_-_Game_Boy_Color"
        Platform.GBA -> "Nintendo_-_Game_Boy_Advance"
        Platform.SNES -> "Nintendo_-_Super_Nintendo_Entertainment_System"
        Platform.NES -> "Nintendo_-_Nintendo_Entertainment_System"
        Platform.NDS -> "Nintendo_-_Nintendo_DS"
        Platform.PSX -> "Sony_-_PlayStation"
        Platform.N64 -> "Nintendo_-_Nintendo_64"
        Platform.PSP -> "Sony_-_PlayStation_Portable"
    }

    /** The names of all covers for a console. GitHub allows few of these requests, so each list is kept for a week. Blocking. */
    @Synchronized fun titles(platform: Platform): List<String> = lists[platform] ?: run {
        val kept = File(folder, "${platform.id}.txt")
        val old = kept.takeIf { it.isFile }?.readLines()?.takeIf { it.isNotEmpty() }
        val titles = if (old != null && System.currentTimeMillis() - kept.lastModified() < WEEK) old
        else try {
            fetch(platform).also { folder.mkdirs(); kept.writeText(it.joinToString("\n")) }
        } catch (e: IOException) {
            old ?: throw e
        }
        titles.also { lists[platform] = it }
    }

    private fun fetch(platform: Platform): List<String> {
        val body = get("https://api.github.com/repos/libretro-thumbnails/${repository(platform)}/git/trees/master:$COVERS", LIST_BYTES)
        val files = runCatching { JSONObject(String(body)).getJSONArray("tree") }.getOrElse { throw IOException("Libretro's cover list couldn't be read.") }
        return (0 until files.length()).map { files.getJSONObject(it).getString("path") }
            .filter { it.endsWith(".png") && '\n' !in it }.map { it.removeSuffix(".png") }
            .ifEmpty { throw IOException("Libretro's cover list is empty.") }
    }

    /** Blocking. */
    fun picture(title: String, platform: Platform): ByteArray {
        val body = file("$title.png", platform)
        // A cover shared by several versions is stored once; the others only hold its file name.
        val other = body.takeIf { it.size < 512 }?.let { String(it).trim() }?.takeIf { it.endsWith(".png") } ?: return body
        return file(other.substringAfterLast('/'), platform)
    }

    private fun file(name: String, platform: Platform) =
        get("https://raw.githubusercontent.com/libretro-thumbnails/${repository(platform)}/master/$COVERS/${ArtworkHttp.encode(name)}", ArtworkHttp.MAX_IMAGE_BYTES)

    private fun get(address: String, most: Int): ByteArray {
        val response = try {
            ArtworkHttp.transport.request(ArtworkRequest(URI(address), maxBytes = most))
        } catch (e: Exception) {
            throw IOException("Couldn't reach Libretro's covers.", e)
        }
        return when (response.status) {
            200 -> response.body
            403, 429 -> throw IOException("GitHub asks to wait before looking for more covers. Try again in an hour.")
            else -> throw IOException("Libretro's covers aren't available right now.")
        }
    }
}
