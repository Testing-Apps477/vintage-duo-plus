package desktop

import android.content.Context
import com.khumam.gbaduo.companion.CrcAliases
import com.khumam.gbaduo.companion.PackAssignments
import com.khumam.gbaduo.companion.PackManifest
import com.khumam.gbaduo.companion.PackStore
import com.khumam.gbaduo.library.GameTitle
import com.khumam.gbaduo.library.Platform
import com.khumam.gbaduo.library.RomArchive
import com.khumam.gbaduo.library.RomHeader
import com.khumam.gbaduo.library.RomIndex
import com.khumam.gbaduo.disc.DiscFiles
import com.khumam.gbaduo.emu.NativeDisc
import com.khumam.gbaduo.psp.PspDisc
import java.io.File
import java.io.RandomAccessFile
import org.json.JSONArray
import org.json.JSONObject

/** Where the app keeps its things: %APPDATA%\Vintage Duo Plus. */
object AppFiles {
    val home: File = System.getenv("VINTAGE_DUO_HOME")?.let(::File)
        ?: System.getenv("APPDATA")?.let { File(it, "Vintage Duo Plus") }
        ?: File(System.getProperty("user.home"), ".vintage-duo-plus")

    /** Where a PC with the power to spare starts out instead of the phone app's own defaults. */
    val context = Context(home, mapOf(
        "ds_performance" to mapOf("resolution" to "gl6"),
        "n64_performance" to mapOf("upscale" to "4x", "resolution" to "1920"),
        "psp_performance" to mapOf("resolution" to "4x", "anisotropic" to "16x", "filtering" to "best"),
        "psx_performance" to mapOf("resolution" to "2x", "swan_pgxp" to "on"),
        "appearance" to mapOf("layout" to "grid"),
        // A pack that wants to change a game asks first, once for each game.
        "companion" to mapOf("allow_memory_writes" to true),
        "player" to mapOf("rewind" to true, "rewind_buffer_mb" to 256, "ff_speed" to 10),
    ))

    /** Holding the button to rewind was what a PC started with, so it was saved with any other rewind setting: once, it becomes the pictures. */
    fun showRewindPictures() {
        val player = context.getSharedPreferences("player", Context.MODE_PRIVATE)
        if (player.contains("rewind_pictures_first")) return
        player.edit().remove("rewind_screen").putBoolean("rewind_pictures_first", true).apply()
    }

    val packsDir = File(home, "packs")
    val packs = PackStore(packsDir)
    val assignments = PackAssignments(File(home, "pack_assignments.json"))
    val downloads = File(home, "downloads")
    /** What games' achievements check, as saved from the menu. */
    val achievementRules = File(home, "achievement rules")
    /** A game taken out of its zip for a core that reads a file. */
    val unpacked = File(home, "unpacked")

    /** Every game's saves and save states: here, or where the player moved them (a synced folder, another drive). */
    var saves: File
        get() = places.getString("saves", null)?.let(::File) ?: File(home, "saves")
        set(value) = places.edit().putString("saves", value.path).apply()
    private val places by lazy { context.getSharedPreferences("folders", Context.MODE_PRIVATE) }

    /** A game's own folder for its save and save states, by checksum so a renamed ROM keeps them. */
    fun saveFolder(crc32: Long) = File(saves, "%08x".format(crc32))
}

data class Game(val file: File, val title: String, val gameCode: String, val platform: Platform, val crc32: Long,
                /** Every disc of the game, in order. */
                val discs: List<File> = listOf(file)) {
    /** The pack picked for this game, or the first installed one made for it. */
    fun pack(): PackManifest? {
        val picked = AppFiles.assignments.get(file.name)
        if (picked == Packs.NONE) return null
        return picked?.let(AppFiles.packs::byId) ?: Packs.matching(this).firstOrNull()
    }
}

/** The player's game folders and the games in them that this version can run. */
object Library {
    private const val MAX_DEPTH = 8
    private val prefs = AppFiles.context.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val index = RomIndex(File(AppFiles.home, "rom_index.json"))

    /** What this version runs. */
    val PLATFORMS = Platform.entries.toSet()

    var folders: List<File>
        get() = prefs.getString("folders", null)?.let { JSONArray(it) }?.map { File(it.toString()) } ?: emptyList()
        set(value) { prefs.edit().putString("folders", JSONArray(value.map { it.path }.distinct()).toString()).apply() }

    /** Blocking: reads each new game once, for its header and checksum. */
    fun games(): List<Game> {
        val files = folders.flatMap { folder ->
            folder.walkTopDown().maxDepth(MAX_DEPTH).onEnter { !it.name.startsWith(".") }
                .filter { it.isFile && RomArchive.isLibraryFileName(it.name) }
        }.distinctBy { it.canonicalPath }
        val (discs, roms) = files.partition { DiscFiles.isDisc(it.name) }
        val games = roms.mapNotNull { runCatching { read(it) }.getOrNull() } +
            discs.groupBy { it.parentFile }.flatMap { (folder, inIt) ->
                discsIn(folder, inIt).mapNotNull { runCatching { readDisc(folder, it) }.getOrNull() }
            }
        index.save()
        DiscCheck.save()
        return games.filter { it.platform in PLATFORMS }.sortedBy { it.title.lowercase() }
    }

    /** What the library remembers of cartridge games it has read, also of files that are gone, by the name of their save folder. */
    fun pastTitles(): Map<String, String> = runCatching {
        val known = JSONObject(File(AppFiles.home, "rom_index.json").readText())
        known.keys().asSequence().mapNotNull { path ->
            val entry = known.getJSONObject(path)
            val crc = entry.optLong("crc32", -1).takeIf { it >= 0 } ?: return@mapNotNull null
            val platform = Platform.byId(entry.optString("platform")) ?: return@mapNotNull null
            AppFiles.saveFolder(crc).name to titleOf(path.substringAfterLast('\\').substringAfterLast('/'), entry.optString("title"), platform)
        }.toMap()
    }.getOrDefault(emptyMap())

    /** DS and GBA dumps are often named with their release number in front ("0479 - "). */
    private fun titleOf(fileName: String, headerTitle: String, platform: Platform) = GameTitle.display(
        if (platform == Platform.NDS || platform == Platform.GBA) fileName.replace(Regex("^\\d{4} - "), "") else fileName, headerTitle)

    private fun discsIn(folder: File, files: List<File>) =
        DiscFiles.select(files.map { it.name }) { name -> File(folder, name).takeIf { it.length() < 1 shl 20 }?.readText() }

    /** Null for another console's disc. */
    private fun readDisc(folder: File, listed: DiscFiles.Listed): Game? {
        val file = File(folder, listed.fileName)
        val discs = if (listed.grouped) listed.discs.map { File(folder, it) } else listOf(file)
        val known = index.header(file.path, file.length(), file.lastModified())
        val header = known ?: identify(file, listed).also { index.putHeader(file.path, file.length(), file.lastModified(), it) }
        // A game's code comes from the disc itself. Without one it could be any console's.
        if (header.gameCode.isEmpty() && (header.platform == Platform.PSX || DiscFiles.extension(file.name) == "cso") && !DiscCheck.plays(file)) return null
        val crc = if (header.platform == Platform.PSP) PspDisc.identityCrc32(header.gameCode, file.name)
            else DiscFiles.identityCrc32(header.gameCode, listed.title)
        return Game(file, titleOf(file.name, header.title, header.platform), header.gameCode, header.platform, crc, discs)
    }

    /** A disc says itself whether it is a PSP's or a PS1's, and which game it is. */
    private fun identify(file: File, listed: DiscFiles.Listed): RomIndex.Header {
        psp(file)?.let { return RomIndex.Header(DiscFiles.stem(file.name), it.serial, Platform.PSP) }
        return RomIndex.Header(listed.title, NativeDisc.serial(file.absolutePath.replace('\\', '/')).orEmpty(), Platform.PSX)
    }

    private fun psp(file: File): PspDisc.Info? {
        if (!PspDisc.maybePsp(file.name)) return null
        val found = runCatching {
            if (DiscFiles.extension(file.name) == "chd") {
                val handle = NativeDisc.chdOpen(file.absolutePath.replace('\\', '/'))
                if (handle == 0L) return null
                try {
                    PspDisc.iso(source { position, out, offset, length -> NativeDisc.chdRead(handle, position, out, offset, length) })
                } finally { NativeDisc.chdClose(handle) }
            } else RandomAccessFile(file, "r").use { open ->
                PspDisc.identify(source { position, out, offset, length -> open.seek(position); open.read(out, offset, length) })
            }
        }.getOrNull()
        // The PS1 has no .cso files.
        return found ?: if (DiscFiles.extension(file.name) == "cso") PspDisc.Info("", "") else null
    }

    private fun source(read: (Long, ByteArray, Int, Int) -> Int) = object : PspDisc.Source {
        override fun read(position: Long, out: ByteArray, offset: Int, length: Int) = read(position, out, offset, length)
    }

    fun read(file: File): Game? {
        if (DiscFiles.isDisc(file.name)) {
            val folder = file.absoluteFile.parentFile
            val listed = discsIn(folder, folder.listFiles().orEmpty().filter { DiscFiles.isDisc(it.name) })
            return readDisc(folder, listed.firstOrNull { it.fileName == file.name || file.name in it.discs } ?: DiscFiles.Listed(file.name, listOf(file.name), DiscFiles.stem(file.name)))
        }
        val key = file.path
        val size = file.length()
        val modified = file.lastModified()
        val known = index.header(key, size, modified)
        val knownCrc = index.crc32(key, size, modified)
        if (known != null && knownCrc != null && (known.platform != Platform.NES || CrcAliases.has(knownCrc))) {
            return Game(file, titleOf(file.name, known.title, known.platform), known.gameCode, known.platform, knownCrc)
        }
        val rom = file.inputStream().buffered().use { RomArchive.readRom(file.name, it) } ?: return null
        val header = RomHeader.parse(rom.fileName, rom.bytes.copyOf(minOf(rom.bytes.size, RomHeader.SIZE)))
        val crc = RomIndex.crc32Of(rom.bytes)
        if (header.platform == Platform.NES) CrcAliases.nesCoreCrc32(rom.bytes)?.let { CrcAliases.put(crc, it) }
        index.putHeader(key, size, modified, RomIndex.Header(header.title, header.gameCode, header.platform))
        index.put(key, size, modified, crc)
        return Game(file, titleOf(file.name, header.title, header.platform), header.gameCode, header.platform, crc)
    }
}
