package com.khumam.gbaduo.settings

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import com.khumam.gbaduo.R
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.n64.N64Settings
import com.khumam.gbaduo.n64.N64Textures

/**
 * N64 texture packs: the player adds a pack (a folder of PNGs, a .hts or .htc file, or a .zip of them), which is
 * copied into the app for the game it belongs to. Opened from Settings or from the N64 menu in game, which passes
 * the running game's internal name.
 */
class N64TexturesActivity : PixelPage() {

    private var pendingName: String? = null
    private var progressText: android.widget.TextView? = null
    private var shownRun = 0
    private val ticker = object : Runnable {
        override fun run() {
            val job = Copy
            if (job.running) {
                progressText?.text = job.status()
                window.decorView.postDelayed(this, 500)
            } else {
                if (job.run != shownRun) report()
                render()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        shownRun = savedInstanceState?.getInt(KEY_SHOWN_RUN) ?: Copy.run
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_SHOWN_RUN, shownRun)
    }

    override fun onResume() {
        super.onResume()
        if (Copy.running) watch() else if (Copy.run != shownRun) { report(); render() }
    }

    override fun onPause() {
        super.onPause()
        window.decorView.removeCallbacks(ticker)
    }

    private fun watch() {
        window.decorView.removeCallbacks(ticker)
        window.decorView.post(ticker)
    }

    /** Says how the last copy went, once. */
    private fun report() {
        shownRun = Copy.run
        Copy.error?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show(); return }
        val hint = if (N64Settings.renderer(this) == "parallel") " Switch Renderer to GLideN64 to use it." else " Restart the game to see it."
        Toast.makeText(this, "Added ${Copy.files} texture file(s) for ${Copy.name}.$hint", Toast.LENGTH_LONG).show()
    }

    private val gameName: String? get() = intent.getStringExtra(EXTRA_GAME_NAME)?.takeIf { it.isNotBlank() }

    private fun render() {
        page("N64 texture packs")
        progressText = null
        if (Copy.running) {
            progressText = note(Copy.status())
        }
        if (N64Settings.renderer(this) == "parallel") {
            menuCard(R.drawable.ic_settings, Pixel.CORAL, "Texture packs need Renderer: GLideN64",
                "The renderer now is ParaLLEl-RDP, which can't load them. Tap to switch to GLideN64 (on the next game start).") {
                N64Settings.set(this, N64Settings.RENDERER, N64Settings.RENDERER.choices.first { it.id == "gliden64" })
                render()
            }
        }
        val on = N64Settings.current(this, N64Settings.TEXTURES).id == "on"
        val toggle = menuCard(R.drawable.ic_settings, Pixel.MINT, "Use texture packs",
            if (on) "On: a game's pack is loaded when the game starts" else "Off: games use their own textures") {
            N64Settings.set(this, N64Settings.TEXTURES, N64Settings.TEXTURES.choices.first { it.id == if (on) "off" else "on" })
            render()
        }.first
        menuCard(R.drawable.ic_folders, Pixel.YELLOW, "Add a pack file",
            "A .hts or .htc file, or a .zip of PNG textures. It's copied into the app.") { pickFile() }
        menuCard(R.drawable.ic_folders, Pixel.YELLOW, "Add a pack folder",
            "A folder of PNG textures (often named like the game, e.g. THE LEGEND OF ZELDA).") { pickFolder() }
        note("Packs load when the game starts, so restart the game after adding one. Big packs take a while to copy " +
            "and the first start with them is slower. A .7z or .rar pack has to be unpacked first." +
            (gameName?.let { "\n\nThe game running now is \"$it\"." } ?: ""))
        for (pack in N64Textures.installed(this)) {
            menuCard(R.drawable.ic_save, Pixel.PURPLE_LIGHT, pack.name,
                "${pack.bytes / (1024 * 1024)} MB · ${if (pack.file.isDirectory) "PNG folder" else pack.file.extension + " file"} · tap to remove") {
                confirmRemove(pack)
            }
        }
        focusFirst(toggle)
    }

    private fun pickFile() {
        if (Copy.running) return
        askName { name ->
            pendingName = name
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            runCatching { startActivityForResult(intent, REQUEST_FILE) }
                .onFailure { Toast.makeText(this, "No file picker on this device.", Toast.LENGTH_LONG).show() }
        }
    }

    private fun pickFolder() {
        if (Copy.running) return
        askName { name ->
            pendingName = name
            runCatching { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQUEST_FOLDER) }
                .onFailure { Toast.makeText(this, "No folder picker on this device.", Toast.LENGTH_LONG).show() }
        }
    }

    /** Which game the pack is for: the running game's name, or typed (the last N64 game played filled in). */
    private fun askName(then: (String) -> Unit) {
        gameName?.let { return then(it) }
        val field = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            setText(N64Textures.lastGame(this@N64TexturesActivity).orEmpty())
            hint = "THE LEGEND OF ZELDA"
        }
        AlertDialog.Builder(this)
            .setTitle("Which game is the pack for?")
            .setMessage("The game's internal name, as the pack's folder is usually named. Start the game once and this fills in by itself, or add the pack from the game's N64 menu.")
            .setView(field)
            .setPositiveButton("Next") { _, _ ->
                val name = field.text.toString().trim()
                if (name.isEmpty() || name.contains('/')) Toast.makeText(this, "Type the game's name first.", Toast.LENGTH_SHORT).show()
                else then(name)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    @Deprecated("Activity result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        val name = pendingName
        if (resultCode != RESULT_OK || uri == null || name == null) return
        if (requestCode != REQUEST_FILE && requestCode != REQUEST_FOLDER) return
        if (Copy.running) return
        val fileName = if (requestCode == REQUEST_FILE) displayName(uri) else ""
        Copy.start(applicationContext, uri, fileName, name, folder = requestCode == REQUEST_FOLDER)
        render()
        watch()
    }

    private fun displayName(uri: Uri): String =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: uri.lastPathSegment.orEmpty()

    private fun confirmRemove(pack: N64Textures.Pack) {
        AlertDialog.Builder(this)
            .setTitle("Remove the pack for ${pack.name}?")
            .setMessage("Only the app's copy is removed.")
            .setPositiveButton("Remove") { _, _ -> N64Textures.remove(pack); render() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /**
     * The copy in progress, kept apart from the page: the page can be closed or rebuilt (a rotation, a theme change)
     * while a big pack copies, and the copy goes on; the page shows it again when it comes back.
     */
    private object Copy {
        @Volatile var running = false
        @Volatile var name = ""
        @Volatile var bytes = 0L
        @Volatile var files = 0
        @Volatile var error: String? = null
        @Volatile var run = 0     // counts finished copies, so each is reported once

        fun status() = "Copying the pack for $name: ${bytes / (1024 * 1024)} MB so far. You can leave this page, it keeps going."

        fun start(context: Context, uri: Uri, fileName: String, name: String, folder: Boolean) {
            running = true
            this.name = name
            bytes = 0L
            files = 0
            error = null
            Thread {
                val result = runCatching {
                    if (folder) N64Textures.importFolder(context, uri, name) { bytes = it }
                    else N64Textures.importFile(context, uri, fileName, name) { bytes = it }
                }
                result.onSuccess { files = it }.onFailure { error = it.message ?: "That pack couldn't be added." }
                run++
                running = false
            }.start()
        }
    }

    companion object {
        private const val KEY_SHOWN_RUN = "shown_run"
        const val EXTRA_GAME_NAME = "game_name"
        private const val REQUEST_FILE = 4310
        private const val REQUEST_FOLDER = 4311

        fun open(context: Context, gameName: String?) {
            context.startActivity(Intent(context, N64TexturesActivity::class.java).putExtra(EXTRA_GAME_NAME, gameName))
        }
    }
}
