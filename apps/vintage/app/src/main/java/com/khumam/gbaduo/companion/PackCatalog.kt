package com.khumam.gbaduo.companion

import org.json.JSONArray
import org.json.JSONObject

/** A game a catalog pack is for: by header code, by ROM checksum (`crc32`, for consoles whose ROMs carry no code), or both. */
data class CatalogGame(val title: String, val gameCode: String, val crc32s: List<Long> = emptyList())

data class CatalogPack(
    val id: String,
    val title: String,
    val description: String,
    val version: String,
    val author: String,
    val official: Boolean,
    val download: String,
    val sha256: String?,
    val games: List<CatalogGame>,
    val minAppVersion: String?,
    val canModifyGame: Boolean,
    /** An https image shown on the pack's carousel card; the catalog's optional `overview` field. */
    val overview: String? = null,
    /** The console it's for ("GBA", "SNES", "NES", "DS", "PS1"): the catalog's `platform`, else the catalog it came from. */
    val platform: String? = null,
)

enum class CatalogStatus { NEW, INSTALLED, UPDATE, NEEDS_NEWER_APP }

/** The web catalog of companion packs (`companions.json`): parsing and the questions the page asks of it. */
object PackCatalog {
    const val URL = "https://raw.githubusercontent.com/khumam/gba-duo-companions/refs/heads/main/companions.json"

    /** This app's own catalogs: one per console, in this repository's `plus/<console>/` folders. */
    val OWN_URLS: List<String> = com.khumam.gbaduo.emu.Console.entries.map { it.packCatalogUrl }

    /** Every catalog the web page reads, merged by [merge]; on the same pack id the first one listed wins. */
    val SOURCES: List<String> = OWN_URLS + URL

    const val SUPPORTED_FORMAT_VERSION = 1

    class UnsupportedCatalogException(message: String) : Exception(message)

    /** Entries missing something the app needs are skipped, so one bad entry doesn't hide the rest. */
    fun parse(json: String, base: String = URL): List<CatalogPack> {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            throw UnsupportedCatalogException("Malformed catalog: ${e.message}")
        }
        val format = root.optInt("formatVersion", -1)
        if (format != SUPPORTED_FORMAT_VERSION) throw UnsupportedCatalogException("Unsupported catalog formatVersion $format")
        val entries = root.optJSONArray("companions") ?: return emptyList()
        return (0 until entries.length()).mapNotNull { i ->
            runCatching { entries.optJSONObject(i)?.let { parsePack(it, base) } }.getOrNull()
        }
    }

    private fun parsePack(o: JSONObject, base: String): CatalogPack? {
        val id = o.optString("id").takeIf { PackManifest.isValidId(it) } ?: return null
        val title = o.optString("title").ifBlank { return null }
        val version = o.optString("version").ifBlank { return null }
        val download = o.optString("download").takeIf { it.startsWith("https://") } ?: return null
        val gamesJson = o.optJSONArray("games") ?: return null
        val games = (0 until gamesJson.length()).mapNotNull { i ->
            val g = gamesJson.optJSONObject(i) ?: return@mapNotNull null
            val code = g.optString("gameCode").trim()
            val crcs = g.optJSONArray("crc32")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optString(it).trim().removePrefix("0x").toLongOrNull(16) }
            } ?: emptyList()
            if (code.isEmpty() && crcs.isEmpty()) return@mapNotNull null
            CatalogGame(g.optString("title", code), code, crcs)
        }
        if (games.isEmpty()) return null
        return CatalogPack(
            id = id,
            title = title,
            description = o.optString("description"),
            version = version,
            author = o.optString("author"),
            official = o.optBoolean("official", false),
            download = download,
            sha256 = o.optString("sha256").lowercase().ifBlank { null },
            games = games,
            minAppVersion = o.optString("minAppVersion").ifBlank { null },
            canModifyGame = o.optBoolean("canModifyGame", false),
            overview = overviewUrl(o.optString("overview"), base),
            platform = o.optString("platform").ifBlank { null },
        )
    }

    /** The catalog's `overview` is a full https URL or a path in the repo next to companions.json; anything else is no image. */
    private fun overviewUrl(raw: String, base: String = URL): String? = when {
        raw.startsWith("https://") -> raw
        raw.isBlank() || "://" in raw || ".." in raw || raw.startsWith("/") -> null
        else -> base.substringBeforeLast('/') + "/" + raw
    }

    /**
     * One catalog from several: each (url, json) that parses adds its packs, with repo-relative
     * `overview` paths made absolute against its own url. The same pack id twice keeps the first.
     * Null when none of them is a catalog this app reads.
     */
    fun merge(sources: List<Pair<String, String>>): String? {
        val seen = HashSet<String>()
        val merged = JSONArray()
        var any = false
        for ((url, json) in sources) {
            val root = runCatching { JSONObject(json) }.getOrNull() ?: continue
            if (root.optInt("formatVersion", -1) != SUPPORTED_FORMAT_VERSION) continue
            any = true
            val entries = root.optJSONArray("companions") ?: continue
            for (i in 0 until entries.length()) {
                val entry = entries.optJSONObject(i) ?: continue
                val id = entry.optString("id")
                if (id.isBlank() || !seen.add(id)) continue
                if (entry.optString("platform").isBlank()) platformOf(url)?.let { entry.put("platform", it) }
                val overview = entry.optString("overview")
                if (overview.isNotBlank()) {
                    val resolved = overviewUrl(overview, url)
                    if (resolved == null) entry.remove("overview") else entry.put("overview", resolved)
                }
                merged.put(entry)
            }
        }
        if (!any) return null
        return JSONObject().put("formatVersion", SUPPORTED_FORMAT_VERSION).put("companions", merged).toString()
    }

    private fun normalize(code: String) = code.trim().uppercase()

    /** The console a catalog url is for: one of this app's own, or the original GBA Duo catalog. */
    fun platformOf(url: String): String? =
        com.khumam.gbaduo.emu.Console.entries.firstOrNull { it.packCatalogUrl == url }?.label ?: if (url == URL) "GBA" else null

    /** Packs for this game: the same header code, or (for ROMs without one) a listed checksum. */
    fun forGame(packs: List<CatalogPack>, gameCode: String, crc32: Long = 0L): List<CatalogPack> {
        val wanted = normalize(gameCode)
        if (wanted.isEmpty() && crc32 == 0L) return emptyList()
        return packs.filter { pack ->
            pack.games.any { game ->
                (wanted.isNotEmpty() && normalize(game.gameCode) == wanted) || (crc32 != 0L && CrcAliases.matches(game.crc32s, crc32))
            }
        }
    }

    /**
     * Packs for another region or revision of the same game: GBA codes share their first
     * three letters. GB/GBC codes (`DMG-`/`CGB-`) carry no game identity, so they never relate.
     */
    fun relatedTo(packs: List<CatalogPack>, gameCode: String): List<CatalogPack> {
        val wanted = normalize(gameCode)
        if (wanted.length != 4 || wanted.contains('-')) return emptyList()
        val exact = forGame(packs, wanted).map { it.id }.toSet()
        return packs.filter { pack ->
            pack.id !in exact && pack.games.any {
                val code = normalize(it.gameCode)
                code.length == 4 && !code.contains('-') && code.take(3) == wanted.take(3)
            }
        }
    }

    /** Compares dot-separated numbers; a missing or non-numeric segment counts as 0. */
    fun compareVersions(a: String, b: String): Int {
        val pa = a.split('.').map { it.toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val c = pa.getOrElse(i) { 0 }.compareTo(pb.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }

    fun status(pack: CatalogPack, installedVersion: String?, appVersion: String): CatalogStatus =
        status(pack.version, pack.minAppVersion, installedVersion, appVersion)

    fun status(version: String, minAppVersion: String?, installedVersion: String?, appVersion: String): CatalogStatus = when {
        // Edition/build suffixes such as 0.1.9-plus.1-ss do not lower the upstream base.
        minAppVersion != null && compareVersions(minAppVersion, appVersion.substringBefore('-')) > 0 -> CatalogStatus.NEEDS_NEWER_APP
        installedVersion == null -> CatalogStatus.NEW
        compareVersions(version, installedVersion) > 0 -> CatalogStatus.UPDATE
        else -> CatalogStatus.INSTALLED
    }
}
