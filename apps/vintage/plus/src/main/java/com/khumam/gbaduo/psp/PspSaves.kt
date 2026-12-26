package com.khumam.gbaduo.psp

import java.io.File
import java.io.IOException
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * A PSP game saves folders of files to a memory stick, while the rest of the app (the save folder, Load a save file)
 * knows one `game.sav` per game. So each game has a memory stick of its own in its folder, and its `game.sav` is a
 * zip of that stick's PSP/SAVEDATA: [pack] writes it when the saves change, [unpack] lays a newer one out before the
 * game starts. Pure, no Android deps. One thread at a time.
 */
class PspSaves(private val gameDir: File) {

    /** What the core gets as its memory stick. */
    val memoryStick: File get() = File(gameDir, "memstick")

    private val saveData: File get() = File(memoryStick, SAVEDATA)
    private val saveFile: File get() = File(gameDir, "game.sav")

    /** What [saveFile] and [saveData] were when they last held the same: the zip's checksum, then the folders' [listing]. */
    private val marker: File get() = File(gameDir, "memstick-saved.txt")

    private var lastSeen: String? = null

    /**
     * Brings `game.sav` up to date with the memory stick. True when it wrote it. Does nothing when `game.sav` changed
     * on its own since (a save from another device, or one the player loaded): that one waits for [unpack].
     */
    fun pack(): Boolean {
        val listing = listing()
        val (savedZip, savedListing) = marks()
        if (listing == savedListing) return false
        if (saveFile.exists() && checksum(saveFile) != savedZip) return false
        if (!saveFile.exists() && listing.isEmpty()) return false
        val tmp = File(gameDir, "game.sav.partial")
        ZipOutputStream(tmp.outputStream().buffered()).use { zip ->
            for (file in files()) {
                zip.putNextEntry(ZipEntry(name(file)).apply { time = file.lastModified() })
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        if (!tmp.renameTo(saveFile)) {
            tmp.delete()
            throw IOException("can't write ${saveFile.name}")
        }
        mark(checksum(saveFile), listing)
        return true
    }

    /**
     * [pack], but only once the saves have stayed the same since the last call: a game writes several files for one
     * save, and half of them isn't a save. Call every few seconds while the game runs.
     */
    fun packWhenSettled(): Boolean {
        val now = listing()
        val settled = now == lastSeen
        lastSeen = now
        return settled && pack()
    }

    /**
     * Lays `game.sav` out on the memory stick when it isn't the one the stick already holds. What was there is kept
     * beside it as one older copy. False when `game.sav` isn't a zip of PSP saves: the stick stays as it was.
     */
    fun unpack(): Boolean {
        memoryStick.mkdirs()
        if (!saveFile.isFile) return true
        val sum = checksum(saveFile)
        if (sum == marks().first) return true
        val fresh = File(memoryStick, "SAVEDATA.new").apply { deleteRecursively() }
        try {
            fresh.mkdirs()
            ZipFile(saveFile).use { zip ->
                for (entry in zip.entries()) {
                    if (entry.isDirectory) continue
                    val path = savePath(entry.name) ?: continue
                    val out = File(fresh, path)
                    out.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { from -> out.outputStream().use { from.copyTo(it) } }
                    if (entry.time > 0) out.setLastModified(entry.time)
                }
            }
        } catch (e: IOException) {
            fresh.deleteRecursively()
            return false
        }
        saveData.parentFile?.mkdirs()
        if (files().isNotEmpty()) {
            val old = File(memoryStick, "SAVEDATA.old").apply { deleteRecursively() }
            saveData.renameTo(old)
        }
        saveData.deleteRecursively()
        if (!fresh.renameTo(saveData)) return false
        mark(sum, listing())
        return true
    }

    private fun files(): List<File> =
        saveData.walkTopDown().filter { it.isFile }.sortedBy(::name).toList()

    private fun name(file: File) = file.relativeTo(saveData).invariantSeparatorsPath

    /** Every file's name, size and time; "" without any. */
    private fun listing(): String = files().joinToString("\n") { "${name(it)}|${it.length()}|${it.lastModified()}" }

    private fun marks(): Pair<String, String> {
        val text = runCatching { marker.readText() }.getOrDefault("")
        return text.substringBefore('\n') to text.substringAfter('\n', "")
    }

    private fun mark(zip: String, listing: String) = marker.writeText("$zip\n$listing")

    private fun checksum(file: File): String {
        val crc = CRC32()
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                crc.update(buffer, 0, n)
            }
        }
        return "%08X".format(crc.value)
    }

    companion object {
        private const val SAVEDATA = "PSP/SAVEDATA"

        /**
         * Where a zip's entry goes under SAVEDATA: "ULUS10041DATA00/PARAM.SFO", from our own zips and from ones made
         * by hand of a PSP's or PPSSPP's PSP or SAVEDATA folder. Null for anything that isn't a file of a save.
         */
        fun savePath(entry: String): String? {
            val parts = entry.replace('\\', '/').split('/').filter { it.isNotEmpty() }
            val root = parts.indexOfFirst { it.equals("SAVEDATA", true) }
            val path = parts.drop(root + 1)
            if (path.size != 2 || path.any { it == "." || it == ".." || it == "__MACOSX" }) return null
            return path.joinToString("/")
        }

        /** Whether [bytes] is a zip with at least one PSP save in it. */
        fun isSaveZip(bytes: ByteArray): Boolean = runCatching {
            java.util.zip.ZipInputStream(bytes.inputStream()).use { zip ->
                generateSequence { zip.nextEntry }.any { !it.isDirectory && savePath(it.name) != null }
            }
        }.getOrDefault(false)
    }
}
