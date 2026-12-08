package com.khumam.gbaduo.cheats

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * RetroArch's own cheat database: the `cht` folder of libretro-database on GitHub, where
 * RetroArch's "Update Cheats" gets its files. One [folder] per platform, such as
 * "Nintendo - Game Boy Advance"; each game has one or more .cht files named the No-Intro
 * way ("Pokemon - Emerald Version (USA, Europe) (Code Breaker).cht").
 *
 * [list] asks GitHub's API for the folder's file names (two requests, kept in [cacheDir] for a
 * week, since GitHub allows few unsigned API requests an hour); [download] reads one file from
 * raw.githubusercontent.com. Both block: call them off the main thread.
 */
class RetroArchCheats(
    /** The platform's folder under `cht/`. */
    val folder: String,
    /** What the player calls the platform ("GBA"), for messages. */
    val platformLabel: String,
    private val cacheDir: File,
    private val http: (String) -> String = ::httpGet,
    private val now: () -> Long = System::currentTimeMillis,
) {

    /** The folder's .cht file names, sorted; from the cache while it is fresh, or when GitHub can't be reached. */
    @Throws(IOException::class)
    fun list(): List<String> {
        val cache = File(cacheDir, "retroarch-cht-" + folder.replace(Regex("[^A-Za-z0-9]+"), "_") + ".txt")
        val cached = runCatching { if (cache.isFile) cache.readLines().filter { it.isNotBlank() } else null }.getOrNull()
        if (cached != null && cached.isNotEmpty() && now() - cache.lastModified() < CACHE_MS) return cached
        return try {
            val sha = folderSha(http(API_ROOT + "/contents/cht?ref=" + BRANCH), folder)
                ?: throw IOException("RetroArch has no cheat folder for $folder")
            val names = chtNames(http(API_ROOT + "/git/trees/" + sha))
            runCatching {
                cacheDir.mkdirs()
                cache.writeText(names.joinToString("\n"))
            }
            names
        } catch (e: IOException) {
            if (!cached.isNullOrEmpty()) cached else throw e
        }
    }

    /** One file's text, as RetroArch would download it. */
    @Throws(IOException::class)
    fun download(name: String): String = http(rawUrl(folder, name))

    companion object {
        const val BRANCH = "master"
        const val API_ROOT = "https://api.github.com/repos/libretro/libretro-database"
        private const val CACHE_MS = 7L * 24 * 60 * 60 * 1000

        /** raw.githubusercontent.com address of `cht/<folder>/<name>`, each path part escaped (spaces, commas, ampersands). */
        fun rawUrl(folder: String, name: String): String =
            URI("https", "raw.githubusercontent.com", "/libretro/libretro-database/$BRANCH/cht/$folder/$name", null).toASCIIString()

        /** The git tree id of [folder] in a `contents/cht` listing, or null. */
        fun folderSha(contentsJson: String, folder: String): String? {
            val entries = JSONArray(contentsJson)
            for (i in 0 until entries.length()) {
                val e = entries.optJSONObject(i) ?: continue
                if (e.optString("name") == folder && e.optString("type") == "dir") return e.optString("sha").ifEmpty { null }
            }
            return null
        }

        /** The .cht file names in a `git/trees/<sha>` answer, sorted case-blind. */
        fun chtNames(treeJson: String): List<String> {
            val tree = JSONObject(treeJson).optJSONArray("tree") ?: return emptyList()
            val names = ArrayList<String>(tree.length())
            for (i in 0 until tree.length()) {
                val e = tree.optJSONObject(i) ?: continue
                val path = e.optString("path")
                if (e.optString("type") == "blob" && path.endsWith(".cht", ignoreCase = true)) names += path
            }
            return names.sortedWith(String.CASE_INSENSITIVE_ORDER)
        }

        private fun httpGet(url: String): String {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                connection.setRequestProperty("User-Agent", "Duo-Plus-cheats")
                if (url.startsWith(API_ROOT)) connection.setRequestProperty("Accept", "application/vnd.github+json")
                val code = connection.responseCode
                if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
                return connection.inputStream.use { ChtFile.readCapped(it) } ?: throw IOException("Too large")
            } finally {
                connection.disconnect()
            }
        }
    }
}

/**
 * Finds the database's files for the game being played, from its file name (usually the
 * No-Intro name the database uses too) or the cartridge's header title. Pure, no Android deps.
 */
object RetroArchCheatMatch {

    private val TAGS = Regex("""[(\[][^)\]]*[)\]]""")
    private val STOP = setOf("the", "a", "an", "of", "and")

    /** A .cht file's name as a row shows it: without the extension, tags kept, so variants can be told apart. */
    fun label(name: String): String = name.removeSuffix(".cht").removeSuffix(".CHT")

    /** The letter a file is listed under when browsing: A–Z, or # for the rest. */
    fun letter(name: String): Char {
        val c = name.trimStart().firstOrNull()?.uppercaseChar() ?: '#'
        return if (c in 'A'..'Z') c else '#'
    }

    /**
     * The files that look like this game, best first, at most [limit]. [names] are the game's
     * own names: file name and header title, any of them blank.
     */
    fun best(files: List<String>, names: List<String>, limit: Int = 8): List<String> {
        val queries = names.map { stripExtension(it) }.filter { words(it).isNotEmpty() }
        if (queries.isEmpty()) return emptyList()
        val regions = names.flatMap { tags(it) }.toSet()
        return files.asSequence()
            .map { file -> file to queries.maxOf { score(it, file) } }
            .filter { it.second >= MIN_SCORE }
            // The player's own region breaks ties between equally good names; it never lets a weaker name in.
            .map { (file, s) -> file to if (regions.isNotEmpty() && tags(file).any { it in regions }) s + 0.05 else s }
            .sortedWith(compareByDescending<Pair<String, Double>> { it.second }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.first })
            .take(limit)
            .map { it.first }
            .toList()
    }

    private const val MIN_SCORE = 0.7

    /** How much [file] looks like [query], 0 to about 1. */
    internal fun score(query: String, file: String): Double {
        val q = words(query)
        val f = words(label(file))
        if (q.isEmpty() || f.isEmpty()) return 0.0
        val qCompact = q.joinToString("")
        val fCompact = f.joinToString("")
        return when {
            qCompact == fCompact -> 1.0
            else -> {
                // Header titles are cut short ("POKEMON EMER"), so a word may match the start of one.
                val matchedQ = q.count { w -> f.any { it == w || (w.length >= 3 && it.startsWith(w)) } }
                val matchedF = f.count { w -> q.any { it == w || (it.length >= 3 && w.startsWith(it)) } }
                val words = 0.65 * matchedQ / q.size + 0.35 * matchedF / f.size
                if (qCompact.length >= 6 && fCompact.startsWith(qCompact)) maxOf(words, 0.8) else words
            }
        }
    }

    private fun stripExtension(name: String): String {
        val base = name.substringAfterLast('/')
        val dot = base.lastIndexOf('.')
        return if (dot > 0 && base.length - dot <= 5) base.substring(0, dot) else base
    }

    /** Lower-case words without tags, articles or punctuation; "&" reads as "and" and is dropped with it. */
    internal fun words(name: String): List<String> =
        name.replace(TAGS, " ").lowercase()
            .replace("'", "")
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotEmpty() && it !in STOP }

    /** The words inside a name's tags: "usa", "europe", "japan"… */
    private fun tags(name: String): List<String> =
        TAGS.findAll(name).flatMap { it.value.lowercase().split(Regex("[^a-z0-9]+")) }
            .filter { it.length >= 2 && it in REGIONS }.toList()

    private val REGIONS = setOf("usa", "europe", "japan", "world", "australia", "korea", "france", "germany", "spain", "italy", "brazil", "china")
}
