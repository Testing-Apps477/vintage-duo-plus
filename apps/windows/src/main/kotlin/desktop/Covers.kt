package desktop

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.khumam.gbaduo.artwork.ArtworkHttp
import com.khumam.gbaduo.artwork.LibretroArtworkProvider
import com.khumam.gbaduo.library.GameTitle
import com.khumam.gbaduo.library.artwork.Sgdb
import com.khumam.gbaduo.library.artwork.SteamGridDb
import com.khumam.gbaduo.library.artwork.SteamGridDb.CoverShape
import com.khumam.gbaduo.library.artwork.UrlHttp
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface

/** The games' cover pictures, kept by checksum in the app's folder. */
object Covers {
    private const val SIDE = 600
    private val TYPES = setOf("png", "jpg", "jpeg", "webp")

    private val folder = File(AppFiles.home, "covers")
    private val prefs = AppFiles.context.getSharedPreferences("artwork", Context.MODE_PRIVATE)
    private val libretro = LibretroArtworkProvider()
    private val shown = ConcurrentHashMap<Long, ImageBitmap>()

    /** Goes up when a picture changes, so what shows them looks again. */
    var version by mutableStateOf(0)
        private set

    private fun file(game: Game) = File(folder, "%08x".format(game.crc32))
    fun has(game: Game) = file(game).isFile
    fun count(): Int = folder.list()?.size ?: 0

    /** Blocking; null without one. */
    fun load(game: Game): ImageBitmap? = shown[game.crc32]
        ?: file(game).takeIf { it.isFile }?.let { decode(it.readBytes()) }?.also { shown[game.crc32] = it }

    /** Small enough to keep a whole library of them in memory. */
    private fun decode(bytes: ByteArray): ImageBitmap? = runCatching {
        Image.makeFromEncoded(bytes).use { image ->
            val scale = minOf(1f, SIDE.toFloat() / maxOf(image.width, image.height))
            val width = (image.width * scale).toInt().coerceAtLeast(1)
            val height = (image.height * scale).toInt().coerceAtLeast(1)
            Surface.makeRasterN32Premul(width, height).use { surface ->
                surface.canvas.drawImageRect(image, Rect.makeWH(image.width.toFloat(), image.height.toFloat()), Rect.makeWH(width.toFloat(), height.toFloat()),
                    SamplingMode.MITCHELL, null, true)
                surface.makeImageSnapshot().toComposeImageBitmap()
            }
        }
    }.getOrNull()

    /** False when it isn't a picture. */
    fun set(game: Game, bytes: ByteArray): Boolean {
        val picture = decode(bytes) ?: return false
        folder.mkdirs()
        file(game).writeBytes(bytes)
        shown[game.crc32] = picture
        version++
        return true
    }

    fun remove(game: Game) { file(game).delete(); shown -= game.crc32; version++ }

    // ---- finding them

    /** The player's own SteamGridDB key, for games Libretro has no cover of. */
    var steamGridDbKey: String?
        get() = prefs.getString("sgdb_key", null)?.let { saved -> runCatching { String(Secrets.open(Base64.getDecoder().decode(saved))!!) }.getOrNull() }
        set(value) = prefs.edit().putString("sgdb_key", value?.takeIf { it.isNotBlank() }
            ?.let { Secrets.seal(it.trim().toByteArray()) }?.let { Base64.getEncoder().encodeToString(it) }).apply()

    /** Finds and keeps the game's cover; false when nobody has one by its name. Throws when the source can't be reached. Blocking. */
    fun find(game: Game): Boolean {
        // One source out of reach doesn't keep the others from being asked.
        val libretro = runCatching { fromLibretro(game) }.recoverCatching { fromCollection(game) }
        return libretro.getOrDefault(false) || fromSteamGridDb(game) || libretro.getOrThrow()
    }

    /** Until when Libretro's server isn't asked again, after it couldn't answer. */
    @Volatile private var serverRests = 0L

    private fun fromLibretro(game: Game): Boolean {
        if (System.currentTimeMillis() < serverRests) throw IOException("Libretro's covers aren't available right now.")
        try {
            val name = pick(game) { words -> libretro.search(words, game.platform).map { it.title } } ?: return false
            val cover = libretro.search(name, game.platform).firstOrNull { it.title == name } ?: return false
            val picture = libretro.images(cover, game.platform).firstOrNull() ?: return false
            return set(game, ArtworkHttp.download(picture))
        } catch (e: Exception) {
            serverRests = System.currentTimeMillis() + 60 * 60 * 1000L
            throw e
        }
    }

    private fun fromCollection(game: Game): Boolean {
        val name = pick(game) { LibretroCollection.titles(game.platform) } ?: return false
        return set(game, LibretroCollection.picture(name, game.platform))
    }

    /** The cover's name that fits the game best, out of what [search] has for some words. */
    private fun pick(game: Game, search: (String) -> List<String>): String? {
        val stem = game.file.name.substringBeforeLast('.')
        val names = listOf(GameTitle.fromFileName(game.file.name), game.title).map(::plain).filter { it.isNotEmpty() }.distinct()
        // The covers' own names keep the article at the end: "Legend of Zelda, The".
        val found = names.firstNotNullOfOrNull { name ->
            search(name.split(' ').filter { it !in ARTICLES }.joinToString(" "))
                .filter { plain(GameTitle.fromFileName("$it.png")) == name }.takeIf { it.isNotEmpty() }
        } ?: return null
        return found.firstOrNull { it.equals(stem, ignoreCase = true) }
            ?: found.minBy { cover -> REGIONS.indexOfFirst { it in cover }.let { if (it < 0) REGIONS.size else it } * 1000 + cover.length }
    }

    /** SteamGridDB's answer, or null when it has none. Throws with what to tell the player when it couldn't answer. */
    private fun <T> Sgdb<T>.answer(): T? = when (this) {
        is Sgdb.Ok -> value
        is Sgdb.Failed -> when (reason) {
            Sgdb.Reason.NOT_FOUND -> null
            Sgdb.Reason.KEY_REJECTED -> throw IOException("SteamGridDB didn't accept your key. Copy it again from their website.")
            Sgdb.Reason.SLOW_DOWN -> throw IOException("SteamGridDB asks to wait a while. Try again later.")
            Sgdb.Reason.OFFLINE -> throw IOException("Couldn't reach SteamGridDB.")
        }
    }

    private fun fromSteamGridDb(game: Game): Boolean {
        val source = SteamGridDb(steamGridDbKey ?: return false, UrlHttp())
        val titles = listOf(game.title, GameTitle.fromFileName(game.file.name)).flatMap { listOf(it, it.substringBefore(":").substringBefore(" - ").trim()) }
        val wanted = titles.map(::plain).toSet()
        for (title in titles.filter { it.isNotBlank() }.distinct()) {
            // Many games have several entries, and some of those have no pictures.
            val found = source.search(title).answer().orEmpty().sortedBy { plain(it.name) !in wanted }.take(3)
            for (entry in found) for (shape in listOf(CoverShape.PORTRAIT, CoverShape.SQUARE, CoverShape.ALL)) {
                for (picture in source.grids(entry.id, shape).answer().orEmpty().take(3)) {
                    if (source.download(picture.url).answer()?.let { set(game, it) } == true) return true
                }
            }
        }
        return false
    }

    /** Asks SteamGridDB whether the key works; what to tell the player. Blocking. */
    fun checkKey(): String = try {
        SteamGridDb(steamGridDbKey!!, UrlHttp()).testKey().answer()
        "The key works."
    } catch (e: IOException) {
        e.message!!
    }

    /** Takes the pictures named like a game from a folder of the player's own; how many. Blocking. */
    fun fromFolder(from: File, games: List<Game>): Int {
        val pictures = from.walkTopDown().maxDepth(4).filter { it.isFile && it.extension.lowercase() in TYPES }.toList()
        val byName = pictures.groupBy { plain(GameTitle.fromFileName(it.name)) }
        return games.count { game ->
            val stem = game.file.name.substringBeforeLast('.')
            val picture = pictures.firstOrNull { it.nameWithoutExtension.equals(stem, ignoreCase = true) }
                ?: byName[plain(GameTitle.fromFileName(game.file.name))]?.first() ?: byName[plain(game.title)]?.first()
            picture != null && set(game, picture.readBytes())
        }
    }

    private fun plain(title: String) = java.text.Normalizer.normalize(title, java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

    private val ARTICLES = setOf("the", "a", "an")
    private val REGIONS = listOf("(USA", "(World", "(Europe", "(Japan")
}
