package com.khumam.gbaduo.disc

import java.util.zip.CRC32

/**
 * What a folder of PlayStation disc images looks like to the player, worked out from its file names
 * (and the text of its small .cue / .m3u files). Pure, no Android deps, so it is unit tested.
 *
 *  - A .cue (or .toc) is the game; the track files it lists (`Game (Track 1).bin`, ...) are not shown.
 *  - An .m3u is the game; the discs it lists are not shown on their own.
 *  - Discs of one game named alike (`Game (Disc 1).chd`, `Game (Disc 2).chd`) are one game, started from
 *    disc 1, with the others a Swap disc away: the app writes their playlist itself (see [playlist]).
 */
object DiscFiles {

    /** Disc images PCSX ReARMed and PPSSPP (.iso, .cso, .chd, .pbp) open, and the playlists and cue sheets that point at them. */
    val DISC_EXTENSIONS = setOf("cue", "chd", "pbp", "m3u", "iso", "img", "bin", "mdf", "toc", "cbn", "cso")

    /** Files that only point at others. */
    private val SHEETS = setOf("cue", "toc")

    /** Raw track files a sheet usually points at. */
    private val TRACKS = setOf("bin", "img", "mdf", "iso")

    fun extension(name: String): String = name.substringAfterLast('.', "").lowercase()

    fun stem(name: String): String = name.substringBeforeLast('.')

    /** Whether the library lists [name] (or may hide it behind another file). Not macOS's "._name" copies. */
    fun isDisc(name: String): Boolean = !name.startsWith("._") && extension(name) in DISC_EXTENSIONS

    /** The files a .cue or .toc sheet's `FILE "..."` lines name, in order. */
    fun sheetFiles(text: String): List<String> = text.lineSequence().mapNotNull { line ->
        val trimmed = line.trim()
        if (!trimmed.startsWith("FILE", ignoreCase = true)) return@mapNotNull null
        val rest = trimmed.substring(4).trim()
        val name = if (rest.startsWith("\"")) rest.substring(1).substringBefore('"')
        else rest.substringBeforeLast(' ').trim().ifEmpty { rest }
        name.substringAfterLast('/').substringAfterLast('\\').takeIf { it.isNotBlank() }
    }.toList()

    /** The discs an .m3u lists, in order (its comments and blank lines left out). */
    fun playlistEntries(text: String): List<String> = text.lineSequence()
        .map { it.trim().removePrefix("﻿") }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .toList()

    /** An .m3u playing [discs] (file names beside it) in order. */
    fun playlist(discs: List<String>): String = discs.joinToString("\n", postfix = "\n")

    /** "(Disc 2)", "[CD 2]", "(Disk 2 of 3)", "(Disc B)" anywhere; "- Disc 2", "_CD2", " Disc2" at the end of the name. */
    private val DISC_TAG = Regex(
        """\s*[(\[]\s*(?:disc|disk|cd)\s*([0-9]+|[a-d])(?:\s*of\s*[0-9]+)?\s*[)\]]""" +
            """|(?:\s*[-_.]\s*|\s+)(?:disc|disk|cd)\s*([0-9]+)(?:\s*of\s*[0-9]+)?$""",
        RegexOption.IGNORE_CASE,
    )

    /** The disc number a name carries, "(Disc 2)", "[CD 2]", "(Disk 2 of 3)", "(Disc B)", "- CD2", or null. */
    fun discNumber(name: String): Int? {
        val match = DISC_TAG.find(stem(name)) ?: return null
        val tag = match.groupValues[1].ifEmpty { match.groupValues[2] }
        return tag.toIntOrNull() ?: (tag.lowercase()[0] - 'a' + 1)
    }

    /** [name] without its extension and disc tag: "Final Fantasy VII (USA) (Disc 1).chd" is "Final Fantasy VII (USA)". */
    fun title(name: String): String = DISC_TAG.replace(stem(name), "").replace(Regex("\\s{2,}"), " ").trim().ifEmpty { stem(name) }

    /**
     * One game as the library lists it: started from [fileName]; [discs] are all of its discs in order: a set
     * the library grouped ([fileName] first), an .m3u's entries, or just [fileName]. [title] is its name
     * without a disc tag.
     */
    data class Listed(val fileName: String, val discs: List<String>, val title: String) {
        val grouped: Boolean get() = discs.size > 1 && extension(fileName) != "m3u"
    }

    /**
     * What the library lists of a folder holding [names] (every file in it). [read] gives a small file's text
     * (a .cue or .m3u), or null when it can't be read.
     */
    fun select(names: List<String>, read: (String) -> String?): List<Listed> {
        val byLower = names.associateBy { it.lowercase() }
        val discs = names.filter(::isDisc)
        val hidden = HashSet<String>()

        // Track files: the ones a sheet names, and any named after the sheet ("Game (Track 2).bin").
        val sheets = discs.filter { extension(it) in SHEETS }
        for (sheet in sheets) {
            read(sheet)?.let(::sheetFiles)?.forEach { file -> byLower[file.lowercase()]?.let(hidden::add) }
            val sheetStem = stem(sheet).lowercase()
            discs.filter { extension(it) in TRACKS && stem(it).lowercase().startsWith(sheetStem) }.forEach(hidden::add)
        }
        // Discs a playlist plays.
        val playlists = discs.filter { extension(it) == "m3u" }
        val playlistDiscs = HashMap<String, List<String>>()
        for (playlist in playlists) {
            val entries = read(playlist)?.let(::playlistEntries).orEmpty()
                .map { entry -> byLower[entry.substringAfterLast('/').substringAfterLast('\\').lowercase()] ?: entry }
            playlistDiscs[playlist] = entries
            entries.forEach { entry -> if (entry != playlist) hidden += entry }
        }

        val shown = discs.filter { it !in hidden }
        // Disc sets: the same name and kind of file but for the disc tag. A set needs a disc numbered 1 or 2 or more discs.
        val sets = shown.filter { extension(it) != "m3u" && discNumber(it) != null }
            .groupBy { title(it).lowercase() + "." + extension(it) }
            .filterValues { it.size >= 2 }
        val inSet = HashMap<String, List<String>>()
        for (set in sets.values) {
            val ordered = set.sortedWith(compareBy({ discNumber(it) ?: Int.MAX_VALUE }, { it.lowercase() }))
            ordered.forEach { inSet[it] = ordered }
        }

        val out = ArrayList<Listed>()
        for (name in shown) {
            val set = inSet[name]
            when {
                extension(name) == "m3u" -> out += Listed(name, playlistDiscs[name].orEmpty(), stem(name))
                set == null -> out += Listed(name, listOf(name), stem(name))
                set.first() == name -> out += Listed(name, set, title(name))
                // the set's other discs: listed through its first
            }
        }
        return out
    }

    /** A game as its folder lists it ([select]): [folder] is that folder's name, [parent] says which folder holds it. */
    class InFolder(val parent: String, val folder: String, val listed: Listed)

    /**
     * Disc sets split over folders side by side ("Game (Disc 1)/Game (Disc 1).cue", "Game (Disc 2)/Game (Disc 2).cue"),
     * which [select] can't see in one folder: the indexes of [games] to leave out (each set's later discs), and the
     * set's title for each first disc kept. A folder belongs to the set when its name has the game's title in it,
     * which is also how the player finds the other discs (DiscMount.siblingDiscs).
     */
    fun splitSets(games: List<InFolder>): Pair<Set<Int>, Map<Int, String>> {
        val hidden = HashSet<Int>()
        val titles = HashMap<Int, String>()
        games.indices.filter { i ->
            val game = games[i]
            val name = game.listed.fileName
            game.listed.discs.size == 1 && extension(name) != "m3u" && discNumber(name) != null &&
                game.folder.lowercase().contains(title(name).lowercase())
        }.groupBy { i -> games[i].parent + "\u0000" + title(games[i].listed.fileName).lowercase() + "." + extension(games[i].listed.fileName) }
            .values.filter { set -> set.map { games[it].folder.lowercase() }.distinct().size >= 2 }
            .forEach { set ->
                val ordered = set.sortedWith(compareBy({ discNumber(games[it].listed.fileName) ?: Int.MAX_VALUE }, { games[it].listed.fileName.lowercase() }))
                titles[ordered.first()] = title(games[ordered.first()].listed.fileName)
                hidden += ordered.drop(1)
            }
        return hidden to titles
    }

    /**
     * The game's identity, which keeps its memory card, states, pack and cheats together however its files
     * are named or moved: the disc's [serial] ("SLUS-00892", a PSP game's "ULUS-10041") when known, else its [title] without disc tag.
     */
    fun identityCrc32(serial: String?, title: String): Long {
        val plain = DISC_TAG.replace(title, "").replace(Regex("\\s{2,}"), " ").trim()
        val key = serial?.takeIf { it.isNotBlank() }?.uppercase() ?: ("title:" + plain.lowercase())
        return CRC32().apply { update(key.toByteArray(Charsets.UTF_8)) }.value
    }
}
