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
import java.io.File
import org.json.JSONArray

/** Where the app keeps its things: %APPDATA%\Vintage Duo Plus. */
object AppFiles {
    val home: File = System.getenv("VINTAGE_DUO_HOME")?.let(::File)
        ?: System.getenv("APPDATA")?.let { File(it, "Vintage Duo Plus") }
        ?: File(System.getProperty("user.home"), ".vintage-duo-plus")

    val context = Context(home)
    val packsDir = File(home, "packs")
    val packs = PackStore(packsDir)
    val assignments = PackAssignments(File(home, "pack_assignments.json"))
    val downloads = File(home, "downloads")

    /** A game's own folder for its save and save states, by checksum so a renamed ROM keeps them. */
    fun saveFolder(crc32: Long) = File(home, "saves/%08x".format(crc32))
}

data class Game(val file: File, val title: String, val gameCode: String, val platform: Platform, val crc32: Long) {
    /** The pack picked for this game, or the first installed one made for it. */
    fun pack(): PackManifest? {
        val matching = AppFiles.packs.matching(gameCode, crc32)
        return AppFiles.assignments.get(file.name)?.let(AppFiles.packs::byId) ?: matching.firstOrNull()
    }
}

/** The player's game folders and the games in them that this version can run. */
object Library {
    private const val MAX_DEPTH = 8
    private val prefs = AppFiles.context.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val index = RomIndex(File(AppFiles.home, "rom_index.json"))

    /** What this version runs. */
    val PLATFORMS = setOf(Platform.GBA, Platform.GB, Platform.GBC, Platform.SNES, Platform.NES)

    var folders: List<File>
        get() = prefs.getString("folders", null)?.let { JSONArray(it) }?.map { File(it.toString()) } ?: emptyList()
        set(value) { prefs.edit().putString("folders", JSONArray(value.map { it.path }.distinct()).toString()).apply() }

    /** Blocking: reads each new ROM once, for its header and checksum. */
    fun games(): List<Game> {
        val games = folders.flatMap { folder ->
            folder.walkTopDown().maxDepth(MAX_DEPTH).onEnter { !it.name.startsWith(".") }
                .filter { it.isFile && RomArchive.isLibraryFileName(it.name) }
        }.distinctBy { it.canonicalPath }.mapNotNull { runCatching { read(it) }.getOrNull() }
        index.save()
        return games.filter { it.platform in PLATFORMS }.sortedBy { it.title.lowercase() }
    }

    fun read(file: File): Game? {
        // A platform this version doesn't run is left alone: a disc is hundreds of megabytes.
        RomHeader.platformForName(file.name)?.let { if (it !in PLATFORMS) return null }
        val key = file.path
        val size = file.length()
        val modified = file.lastModified()
        val known = index.header(key, size, modified)
        val knownCrc = index.crc32(key, size, modified)
        if (known != null && knownCrc != null && (known.platform != Platform.NES || CrcAliases.has(knownCrc))) {
            return Game(file, GameTitle.display(file.name, known.title), known.gameCode, known.platform, knownCrc)
        }
        val rom = file.inputStream().buffered().use { RomArchive.readRom(file.name, it) } ?: return null
        val header = RomHeader.parse(rom.fileName, rom.bytes.copyOf(minOf(rom.bytes.size, RomHeader.SIZE)))
        val crc = RomIndex.crc32Of(rom.bytes)
        if (header.platform == Platform.NES) CrcAliases.nesCoreCrc32(rom.bytes)?.let { CrcAliases.put(crc, it) }
        index.putHeader(key, size, modified, RomIndex.Header(header.title, header.gameCode, header.platform))
        index.put(key, size, modified, crc)
        return Game(file, GameTitle.display(file.name, header.title), header.gameCode, header.platform, crc)
    }
}
