package com.khumam.gbaduo.settings

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.khumam.gbaduo.R
import com.khumam.gbaduo.disc.Bios
import com.khumam.gbaduo.library.ui.Pixel

/**
 * Settings > PS1 BIOS: the player adds their own BIOS dump (scph5501.bin and the like), which the app
 * keeps and hands to the core. Several can be added (one per region); without any, games run on the
 * core's built-in HLE BIOS.
 */
class PsxBiosActivity : PixelPage() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        render()
    }

    private fun render() {
        page("PS1 BIOS")
        val files = Bios.list(this)
        val add = menuCard(R.drawable.ic_folders, Pixel.YELLOW, "Add a BIOS file",
            "Pick your PlayStation BIOS (a 512 KB .bin, like scph5501.bin). It's copied into the app.") { pick() }.first
        note(if (files.isEmpty())
            "No BIOS yet: games run on the built-in HLE BIOS, which plays most games but not all, and skips the boot logo."
        else "The game's region picks the BIOS: add a US, European and Japanese one to play discs from each.")
        for (file in files) {
            menuCard(R.drawable.ic_save, Pixel.MINT, file.name, "${Bios.region(file)} BIOS · tap to remove") { confirmRemove(file) }
        }
        menuCard(R.drawable.ic_settings, Pixel.PURPLE_LIGHT, "Built-in HLE BIOS",
            if (Bios.useHle(this)) "On: your BIOS files are not used" else "Off: your BIOS file is used when there is one") {
            Bios.setUseHle(this, !Bios.useHle(this)); render()
        }
        menuCard(R.drawable.ic_settings, Pixel.CORAL, "Boot logo",
            if (Bios.showBootLogo(this)) "Shown when a game starts" else "Skipped: games start right away") {
            Bios.setShowBootLogo(this, !Bios.showBootLogo(this)); render()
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
            val result = runCatching { Bios.import(this, uri) }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                result.onSuccess { Toast.makeText(this, "Added ${it.name} (${Bios.region(it)}).", Toast.LENGTH_SHORT).show() }
                    .onFailure { Toast.makeText(this, it.message ?: "That file couldn't be added.", Toast.LENGTH_LONG).show() }
                render()
            }
        }.start()
    }

    private fun confirmRemove(file: java.io.File) {
        AlertDialog.Builder(this)
            .setTitle("Remove ${file.name}?")
            .setMessage("Only the app's copy is removed.")
            .setPositiveButton("Remove") { _, _ -> Bios.remove(file); render() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private companion object {
        const val REQUEST_BIOS = 4210
    }
}
