package com.khumam.gbaduo.transfer

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.khumam.gbaduo.library.Platform
import com.khumam.gbaduo.psp.PspSaves
import com.khumam.gbaduo.storage.GameStorage
import com.khumam.gbaduo.storage.SaveFolder
import com.khumam.gbaduo.storage.SaveLibrary
import com.khumam.gbaduo.storage.SaveSync
import java.util.UUID

/** The game that is open, for a transfer to reach: its saves aren't all on the disk while it runs. */
interface PlayingGame {
    val platform: String
    val crc32: Long

    /** Blocking, not on the UI thread: the game writes what it saved. */
    fun writeSaves()

    /** Blocking, not on the UI thread: closes the game without saving, does [action], and has it start again when the player is back. */
    fun closeFor(action: () -> Unit)

    /** Also what is held while a game's saves are replaced. */
    companion object {
        @Volatile var now: PlayingGame? = null
        fun of(game: TransferGame): PlayingGame? = now?.takeIf { it.platform == game.platform && it.crc32 == game.crc32 }
    }
}

/** This phone's or tablet's saves for a transfer: the games' folders, the game that is open, and the save folder if one is set. */
class PhoneSaves(private val context: Context) {
    private val prefs = context.getSharedPreferences("transfer", Context.MODE_PRIVATE)

    val deviceName: String = runCatching { Settings.Global.getString(context.contentResolver, "device_name") }.getOrNull()
        ?.takeIf { it.isNotBlank() } ?: Build.MODEL

    /** What this device is known by on the ones it asks. */
    val key: String get() = prefs.getString("key", null) ?: UUID.randomUUID().toString().also { prefs.edit().putString("key", it).apply() }

    fun knows(keyHash: String) = keyHash in prefs.getStringSet("allowed", null).orEmpty()
    fun remember(keyHash: String) = prefs.edit().putStringSet("allowed", prefs.getStringSet("allowed", null).orEmpty() + keyHash).apply()
    val anyAllowed get() = prefs.getStringSet("allowed", null).orEmpty().isNotEmpty()
    fun forgetAll() = prefs.edit().remove("allowed").apply()

    private fun storage(game: TransferGame): GameStorage {
        val platform = Platform.byId(game.platform) ?: throw TransferProblem("Update Vintage Duo Plus on both devices first.")
        return GameStorage.forGame(context.filesDir, platform, game.title, game.code, game.crc32)
    }

    private fun files(storage: GameStorage, game: TransferGame) = SaveFiles(storage.dir, PhoneLayout(game.platform == Platform.PSX.id))

    /** The game's saves, all on the disk. Blocking. */
    fun prepare(game: TransferGame): SaveFiles {
        val storage = storage(game)
        val files = files(storage, game)
        val playing = PlayingGame.of(game)
        if (playing != null) playing.writeSaves()
        else if (storage.dir.isDirectory) {
            files.recover()
            if (game.platform == Platform.PSP.id) runCatching { PspSaves(storage.dir).pack() }
            // The save folder may have newer ones from a device that shares it.
            SaveFolder.uri(context)?.let { uri ->
                runCatching { SaveFolder.open(context)?.let { SaveLibrary.syncGame(storage, it, uri.toString(), SaveSync.Direction.BOTH) } }
            }
        }
        return files
    }

    /** Replaces the game's saves here, and in the save folder. Blocking. */
    fun replace(game: TransferGame, files: SaveFiles, received: SaveFiles.Incoming) {
        val uri = SaveFolder.uri(context)
        val root = uri?.let { SaveFolder.open(context) ?: throw TransferProblem("The save folder on $deviceName can't be reached, so nothing was replaced.") }
        val storage = storage(game)
        val action = {
            files.replace(received)
            // The save folder gets back what is missing in it, and gives back what is missing here: the old ones have to go there too.
            if (root != null) runCatching {
                SaveLibrary.gameDir(root, storage.platformId, storage.folderName, create = true)?.let { there ->
                    there.delete(SaveSync.SAVE)
                    for (states in listOf(SaveSync.STATES, SaveSync.SWANSTATION_STATES)) there.subdir(states, create = false)?.let { dir ->
                        dir.entries().filter { !it.isDir }.forEach { dir.delete(it.name) }
                    }
                }
                SaveLibrary.syncGame(storage, root, uri.toString(), SaveSync.Direction.OUT)
            }
            Unit
        }
        PlayingGame.of(game)?.closeFor(action) ?: action()
    }
}
