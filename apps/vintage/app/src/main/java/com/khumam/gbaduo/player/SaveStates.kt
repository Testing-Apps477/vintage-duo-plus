package com.khumam.gbaduo.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.khumam.gbaduo.storage.GameStorage
import java.io.File

/** Save state slots, stored in the game's folder: `<game dir>/states/slot<N>.ss`. */
class SaveStates(private val storage: GameStorage) {

    /** The slot quick save and quick load use. */
    val currentSlot: Int get() = storage.currentSlot

    fun slotPath(slot: Int): String = storage.ensureDirs().stateFile(slot).absolutePath

    /** [slotPath] without making the folder (the caller has). */
    fun slotFile(slot: Int): String = storage.stateFile(slot).absolutePath

    fun slotExists(slot: Int): Boolean = storage.stateFile(slot).exists()

    fun slotModified(slot: Int): Long = storage.stateFile(slot).lastModified()

    /** Every slot with a state in it, and when it was saved: one look at the folder, not one per slot. */
    fun usedSlots(): Map<Int, Long> = storage.statesDir.listFiles().orEmpty().mapNotNull { file ->
        val slot = file.name.removePrefix("slot").removeSuffix(".ss").takeIf { file.name.startsWith("slot") && file.name.endsWith(".ss") }
            ?.toIntOrNull()?.takeIf { it in 1..GameStorage.SLOTS }
        slot?.let { it to file.lastModified() }
    }.toMap()

    /** What the game looked like when [slot] was saved; null when it's empty or was saved before pictures were kept. */
    fun slotPicture(slot: Int): Bitmap? = runCatching {
        BitmapFactory.decodeFile(storage.statePicture(storage.stateFile(slot)).path)
    }.getOrNull()

    /** The state written when the game was last left, if there is one. */
    val auto: File? get() = storage.autoState.takeIf { it.exists() }

    /** Removes the undo states a past session left behind (undo only reaches back within one session). */
    fun clearUndo() {
        storage.statesDir.listFiles().orEmpty()
            .filter { it.name.startsWith(GameStorage.UNDO_SAVE_NAME) || it.name.startsWith(GameStorage.UNDO_LOAD_NAME) }
            .forEach { it.delete() }
    }

    /** The state made just before a companion pack first changed the game, if there is one. */
    val beforePackWrite: File? get() = storage.beforePackWriteState.takeIf { it.exists() }
}
