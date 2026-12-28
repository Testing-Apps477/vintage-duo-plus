package desktop

import android.content.Context
import com.khumam.gbaduo.companion.CatalogPack
import com.khumam.gbaduo.companion.CatalogStatus
import com.khumam.gbaduo.companion.Fetch
import com.khumam.gbaduo.companion.PackCatalog
import com.khumam.gbaduo.companion.PackDownloader
import com.khumam.gbaduo.companion.PackInstaller
import com.khumam.gbaduo.companion.PackManifest
import com.khumam.gbaduo.library.artwork.UrlHttp
import java.io.File

/** The companion packs: this project's own, which come with the program, and the ones on the web. */
object Packs {
    /** Picked for a game that should run without one. */
    const val NONE = "-"

    private class Bundled(val file: String) {
        val id = file.removeSuffix(".zip").substringBeforeLast('-')
        val version = file.removeSuffix(".zip").substringAfterLast('-')
    }

    private val bundled: List<Bundled> by lazy {
        resource("list.txt")?.use { it.readBytes().decodeToString() }.orEmpty().lines().filter { it.isNotBlank() }.map(::Bundled)
    }
    private val prefs = AppFiles.context.getSharedPreferences("packs", Context.MODE_PRIVATE)
    private val removed get() = prefs.getStringSet("removed", null).orEmpty()
    private val downloader = PackDownloader(UrlHttp(), AppFiles.packsDir, AppFiles.downloads)

    private fun resource(name: String) = Packs::class.java.getResourceAsStream("/packs/$name")

    fun isOwn(id: String) = bundled.any { it.id == id }

    /** Installs the packs that came with this version, except the ones the player took out. Blocking, and quick when there is nothing new. */
    fun installOwn() {
        val versions = AppFiles.packs.list().associate { it.id to it.version }
        val out = removed + replaced()
        for (pack in bundled) {
            val installed = versions[pack.id]
            if (pack.id in out || installed != null && PackCatalog.compareVersions(pack.version, installed) <= 0) continue
            runCatching {
                AppFiles.downloads.mkdirs()
                val zip = File.createTempFile("pack", ".zip", AppFiles.downloads)
                try {
                    zip.writeBytes(resource(pack.file)!!.use { it.readBytes() })
                    PackInstaller.install(zip, AppFiles.packsDir)
                } finally { zip.delete() }
            }.onFailure { System.err.println("${pack.file}: $it") }
        }
    }

    /** The packs a guide is there instead of, while it is installed: this program leaves them out. */
    private fun replaced(): Set<String> = AppFiles.packs.list().flatMap { GuideSpec.of(it.id)?.replaces.orEmpty() }.toSet()

    /** Every installed pack this program shows. */
    fun installed(): List<PackManifest> { val out = replaced(); return AppFiles.packs.list().filter { it.id !in out } }

    fun byId(id: String): PackManifest? = installed().find { it.id == id }

    /** The installed packs made for this very game, this project's own first. */
    fun matching(game: Game): List<PackManifest> =
        installed().filter { it.matches(game.gameCode, game.crc32) }.sortedWith(compareBy({ !isOwn(it.id) }, { it.name }))

    /** Installed packs for another region or version of the game. */
    fun related(game: Game): List<PackManifest> = installed().filter { it.matchesOtherRegion(game.gameCode) }

    fun choose(game: Game, pack: String?) = AppFiles.assignments.set(game.file.name, pack)

    /** Everything on the web, this project's own first. Blocking. */
    fun catalog(): Fetch<List<CatalogPack>> = when (val found = downloader.catalog()) {
        is Fetch.Ok -> Fetch.Ok(replaced().let { out -> found.value.filter { it.id !in out } }.sortedWith(compareBy({ !isOwn(it.id) }, { it.title })))
        is Fetch.Failed -> found
    }

    // Every version of this program reads every pack there is.
    fun status(pack: CatalogPack, installed: Map<String, PackManifest>): CatalogStatus =
        PackCatalog.status(pack.version, null, installed[pack.id]?.version, "")

    /** Blocking; says how it went. */
    fun install(pack: CatalogPack): Pair<Boolean, String> = when (val result = downloader.install(pack)) {
        is Fetch.Ok -> { keep(pack.id); true to "Installed ${result.value.name}" }
        is Fetch.Failed -> false to "Couldn't install ${pack.title}: " + why(result)
    }

    fun import(zip: File): String = runCatching { "Installed ${PackInstaller.install(zip, AppFiles.packsDir).also { keep(it.id) }.name}" }
        .getOrElse { it.message ?: "That file isn't a companion pack." }

    fun why(failed: Fetch.Failed) = when (failed.reason) {
        Fetch.Reason.OFFLINE -> "the pack list couldn't be reached. Check your connection."
        Fetch.Reason.DOWNLOAD_FAILED -> "the download failed."
        Fetch.Reason.TOO_BIG -> "the file is too big."
        Fetch.Reason.BAD_CHECKSUM -> "the download came through damaged. Try again."
        Fetch.Reason.UNSUPPORTED_CATALOG -> "this list needs a newer version of the app."
        Fetch.Reason.INSTALL_FAILED -> failed.detail ?: "the pack is broken."
    }

    fun remove(id: String) {
        File(AppFiles.packsDir, id).deleteRecursively()
        if (isOwn(id)) prefs.edit().putStringSet("removed", removed + id).apply()
    }

    private fun keep(id: String) { if (id in removed) prefs.edit().putStringSet("removed", removed - id).apply() }
}
