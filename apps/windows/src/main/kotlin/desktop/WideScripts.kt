package desktop

import com.khumam.gbaduo.companion.Fetch
import com.khumam.gbaduo.companion.PackDownloader
import com.khumam.gbaduo.companion.PackManifest
import com.khumam.gbaduo.companion.PackStore
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.library.artwork.UrlHttp
import java.io.File
import java.util.zip.CRC32

/**
 * Wide view for a GBA game that is played without a companion pack, or with one that doesn't describe the game's world: with
 * one of this app's own scripts (resources/wide), or else with a pack that does. That is looked for among the installed ones
 * and then on the web, and only its game script is used: it is kept apart from the installed packs, never shown, and never
 * changes the game.
 */
object WideScripts {
    /** The packs on the web that describe their game's world: one for each game. */
    private val KNOWN = setOf(
        "pokemon-firered-simple-companion", "pokemon-leafgreen-simple-companion", "pokemon-emerald-simple-companion",
        "pokemon-ruby-simple-companion", "pokemon-sapphire-simple-companion", "pokemon-light-platinum-simple-companion",
        "pokemon-monomyth-simple-companion", "pokemon-unbound-simple-companion", "pokemon-pinball-rs-companion",
        "zelda-minish-cap-companion", "golden-sun-companion", "golden-sun-the-lost-age-companion",
        "dragon-ball-z-legacy-of-goku-2-companion", "megaman-zero-companion", "zoids-legacy-companion",
        "koyote-wario-treasure-terminal",
    )
    private const val FRESH_MS = 30L * 24 * 60 * 60 * 1000
    private val HOOK = Regex("^function wide\\b", RegexOption.MULTILINE)

    /** The app's own scripts, by the start of the game code. */
    private val OWN = mapOf(
        "AFE" to "fire-emblem", "AE7" to "fire-emblem", "BE8" to "fire-emblem", "BMX" to "metroid-zero-mission",
        "BZ6" to "final-fantasy-6", "A4N" to "harvest-moon", "BFG" to "harvest-moon",
        "A3A" to "yoshis-island", "AZL" to "link-to-the-past",
    )
    /**
     * Pokémon games a hack was built from again, by the CRC of the code after the ROM's header: with any other than the
     * original's, everything is somewhere else, and the packs made for the original find nothing.
     */
    private val ORIGINAL_CODE = mapOf("BPEE0" to 0x12bab09bL, "BPRE0" to 0xb3a9b359L)

    /** This app's own script for the running game; [rom] reads a byte of it by its place in the ROM. */
    fun own(code: String, rom: (Int) -> Int): String? {
        val original = ORIGINAL_CODE[code + rom(0xBC)]
        val name = if (original == null) OWN[code.take(3)]
        else "pokemon-hack".takeIf {
            CRC32().apply { for (at in 0x204 until 0x400) update(rom(at)) }.value != original
        }
        return name?.let { javaClass.getResource("/wide/$it/game.lua")?.readText() }
    }

    class Script(val source: String, val dir: File)

    private val dir = File(AppFiles.home, "wide")
    private val downloader = PackDownloader(UrlHttp(), dir, AppFiles.downloads)

    private fun script(packs: File, pack: PackManifest): Script? {
        val folder = File(packs, pack.id)
        val source = runCatching { File(folder, pack.gameScriptFile ?: return null).readText() }.getOrNull() ?: return null
        return Script(source, folder).takeIf { HOOK.containsMatchIn(source) }
    }

    /** Packs for one very ROM, such as a hack with the original's game code, before the ones for any with that code. */
    private fun ofGame(packs: File, game: Game): List<Script> =
        PackStore(packs).matching(game.gameCode, game.crc32).sortedBy { it.crc32s.isEmpty() }.mapNotNull { script(packs, it) }

    /** What is on this computer already. */
    fun find(game: Game): Script? =
        if (game.platform.console != Console.GBA) null else (ofGame(AppFiles.packsDir, game) + ofGame(dir, game)).firstOrNull()

    /** Blocking: gets the game's from the web, when it is known to be there and not on this computer, or is a month old. */
    fun fetch(game: Game): Script? {
        if (game.platform.console != Console.GBA || ofGame(AppFiles.packsDir, game).isNotEmpty()) return null
        val kept = PackStore(dir).matching(game.gameCode, game.crc32)
        if (kept.any { System.currentTimeMillis() - File(dir, "${it.id}/manifest.json").lastModified() < FRESH_MS }) return null
        val found = (downloader.catalog() as? Fetch.Ok)?.value ?: return null
        val packs = found.filter { pack -> pack.id in KNOWN && pack.games.any { it.gameCode.equals(game.gameCode, ignoreCase = true) } }
        for (pack in packs) (downloader.install(pack) as? Fetch.Failed)?.let { System.err.println("${pack.id}: ${it.reason} ${it.detail.orEmpty()}") }
        return if (packs.isEmpty()) null else find(game)
    }
}
