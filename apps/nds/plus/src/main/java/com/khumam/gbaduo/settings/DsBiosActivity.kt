package com.khumam.gbaduo.settings

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.khumam.gbaduo.R
import com.khumam.gbaduo.ds.DsBios
import com.khumam.gbaduo.library.ui.Pixel

/**
 * Settings > DS BIOS and firmware: optional. The player adds their own dumps (bios9.bin, bios7.bin,
 * firmware.bin), which the app keeps and hands to the core. Nothing is bundled: without them melonDS runs
 * its own free BIOS and generated firmware and starts games directly.
 */
class DsBiosActivity : PixelPage() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        render()
    }

    private fun render() {
        page("DS BIOS and firmware")
        val add = menuCard(R.drawable.ic_folders, Pixel.YELLOW, "Add a file",
            "Pick bios9.bin (4 KB), bios7.bin (16 KB) or firmware.bin (256 KB). The app tells them apart by size.") { pick() }.first
        val have = DsBios.Part.entries.filter { DsBios.file(this, it) != null }
        note(if (have.isEmpty())
            "Optional. Without these, games run on melonDS's built-in free BIOS and start straight away, which plays nearly every game."
        else "Both BIOS files are needed together; the firmware adds your DS's own settings.")
        for (part in DsBios.Part.entries) {
            val present = DsBios.file(this, part) != null
            menuCard(R.drawable.ic_save, if (present) Pixel.MINT else Pixel.PURPLE_LIGHT, part.label,
                if (present) "Added · tap to remove" else "Not added") { if (present) confirmRemove(part) else pick() }
        }
        menuCard(R.drawable.ic_settings, Pixel.CORAL, "Built-in free BIOS",
            if (DsBios.useFree(this)) "On: your files are not used" else "Off: your files are used when they're there") {
            DsBios.setUseFree(this, !DsBios.useFree(this)); render()
        }
        focusFirst(add)
    }

    private fun pick() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        runCatching { startActivityForResult(intent, REQUEST_BIOS) }
            .onFailure { Toast.makeText(this, "No file picker on this device.", Toast.LENGTH_LONG).show() }
    }

    @Deprecated("Activity result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != REQUEST_BIOS || resultCode != RESULT_OK || uri == null) return
        Thread {
            val result = runCatching { DsBios.import(this, uri) }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                result.onSuccess { Toast.makeText(this, "Added ${it.label}.", Toast.LENGTH_SHORT).show() }
                    .onFailure { Toast.makeText(this, it.message ?: "That file couldn't be added.", Toast.LENGTH_LONG).show() }
                render()
            }
        }.start()
    }

    private fun confirmRemove(part: DsBios.Part) {
        AlertDialog.Builder(this)
            .setTitle("Remove ${part.fileName}?")
            .setMessage("Only the app's copy is removed.")
            .setPositiveButton("Remove") { _, _ -> DsBios.remove(this, part); render() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private companion object {
        const val REQUEST_BIOS = 4210
    }
}
