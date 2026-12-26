package com.khumam.gbaduo.artwork

import com.khumam.gbaduo.library.Platform
import org.json.JSONArray
import java.net.URI
import java.net.URLDecoder
import java.text.Normalizer
import java.util.Locale

/**
 * Public Libretro thumbnails: their server's, or their collection's on GitHub while the server can't answer.
 * No account, hash service or ROM upload is involved.
 */
class LibretroArtworkProvider(
    private val transport: ArtworkTransport = ArtworkHttp.transport,
    private val clock: () -> Long = System::currentTimeMillis,
) : ArtworkProvider {
    override val id = "libretro"
    private data class Index(val timestamp: Long, val games: List<ArtworkGame>, val github: Boolean)
    private val cache = mutableMapOf<Platform, Index>()

    override fun search(query: String, platform: Platform): List<ArtworkGame> {
        val normalized = normalize(query.take(240))
        if (normalized.isBlank()) return emptyList()
        val words = normalized.split(' ')
        return index(platform).games.filter { game -> words.all { normalize(game.title).contains(it) } }.take(100)
    }

    override fun lookupRom(rom: ArtworkRomInfo): ArtworkGame? {
        val platform = Platform.byId(rom.identity.platform) ?: return null
        // File names retain subtitles that cartridge headers often abbreviate or omit.
        val name = normalize(rom.fileName).ifBlank { normalize(rom.title) }
        if (name.isBlank()) return null
        val games = index(platform).games
        val stem = rom.fileName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("\\.(gba|gbc|gb|zip|7z)$", RegexOption.IGNORE_CASE), "")
        games.singleOrNull { it.title.equals(stem, ignoreCase = true) }?.let { return it }
        return games.filter { normalize(it.title) == name }.singleOrNull()
    }

    override fun images(game: ArtworkGame, platform: Platform, region: String?): List<ArtworkCandidate> {
        val index = index(platform)
        if (game.provider != id || index.games.none { it.id == game.id }) return emptyList()
        val name = ArtworkHttp.encode(game.id + ".png")
        val repository = repository(platform)
        val url = if (index.github) "https://raw.githubusercontent.com/libretro-thumbnails/$repository/master/$COVERS/$name" else base(platform) + name
        return listOf(ArtworkCandidate(id, game.id, url, thumbnailUrl = url,
            sourcePage = if (index.github) "https://github.com/libretro-thumbnails/$repository" else base(platform), mediaType = "cover"))
    }

    @Synchronized private fun index(platform: Platform): Index {
        ArtworkHttp.checkInterrupted()
        val now = clock()
        cache[platform]?.takeIf { now >= it.timestamp && now - it.timestamp < CACHE_MS }?.let { return it }
        val index = try {
            Index(now, serverGames(platform), false)
        } catch (_: ArtworkProviderException) {
            ArtworkHttp.checkInterrupted()
            try { Index(now, gitHubGames(platform), true) }
            catch (_: ArtworkProviderException) { throw ArtworkProviderException("Libretro's covers aren't available right now. Try again later.") }
        }
        cache[platform] = index
        return index
    }

    private fun serverGames(platform: Platform): List<ArtworkGame> {
        // The public server exposes Apache directory indexes; .index URLs return 404.
        val html = ArtworkHttp.text(URI(base(platform)), transport = transport)
        return games(HREF.findAll(html).mapNotNull { match ->
            val href = match.groupValues[1]
            if (href.length > 1800 || href.contains('/') || href.contains('?') || href.contains('#')) return@mapNotNull null
            try { URLDecoder.decode(href.replace("+", "%2B"), "UTF-8") } catch (_: Exception) { null }
        })
    }

    /** One of the few requests an hour that GitHub allows without an account, so an answer is kept as long as the server's. */
    private fun gitHubGames(platform: Platform): List<ArtworkGame> {
        val uri = URI("https://api.github.com/repos/libretro-thumbnails/${repository(platform)}/git/trees/master:$COVERS")
        val files = ArtworkHttp.json(uri, transport = transport, maxBytes = ArtworkHttp.MAX_INDEX_BYTES).optJSONArray("tree") ?: JSONArray()
        return games((0 until files.length()).asSequence().mapNotNull { files.optJSONObject(it)?.optString("path") })
    }

    private fun games(files: Sequence<String>): List<ArtworkGame> = files.mapNotNull { filename ->
        if (!filename.endsWith(".png", true) || filename.length > 600 || filename.any { it.isISOControl() || it in "/\\" }) return@mapNotNull null
        val title = filename.dropLast(4)
        if (title.isBlank() || title == "." || title == "..") return@mapNotNull null
        ArtworkGame(id, title, title)
    }.distinctBy { it.id }.take(15000).toList()
        .ifEmpty { throw ArtworkProviderException("The artwork source returned an empty or invalid game index.") }

    private fun base(platform: Platform): String = "https://thumbnails.libretro.com/" + ArtworkHttp.encode(name(platform)) + "/$COVERS/"

    private fun repository(platform: Platform): String = name(platform).replace(' ', '_')

    private fun name(platform: Platform): String = when (platform) {
        Platform.GB -> "Nintendo - Game Boy"
        Platform.GBC -> "Nintendo - Game Boy Color"
        Platform.GBA -> "Nintendo - Game Boy Advance"
        Platform.SNES -> "Nintendo - Super Nintendo Entertainment System"
        Platform.NES -> "Nintendo - Nintendo Entertainment System"
        Platform.NDS -> "Nintendo - Nintendo DS"
        Platform.PSX -> "Sony - PlayStation"
        Platform.N64 -> "Nintendo - Nintendo 64"
        Platform.PSP -> "Sony - PlayStation Portable"
    }

    companion object {
        private const val COVERS = "Named_Boxarts"
        private const val CACHE_MS = 24 * 60 * 60 * 1000L
        private val HREF = Regex("href=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
        private val TAGS = Regex("\\([^)]*\\)|\\[[^]]*]")
        /** Regional/translation dump tags are ignored; multiple variants still require user review. */
        internal fun normalize(value: String): String {
            val filename = value.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("\\.(gba|gbc|gb|zip|7z|png)$", RegexOption.IGNORE_CASE), "")
            return Normalizer.normalize(TAGS.replace(filename, " "), Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT)
                .replace('đ', 'd').replace(Regex("[^a-z0-9]+"), " ").trim()
        }
    }
}
