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

/**
 * A page of one console's texture packs: the player picks a pack, a file or a folder, which is copied into the app for
 * the game it belongs to, a name the console knows it by.
 */
abstract class TexturePacksPage : PixelPage() {

    /** This console's copy in progress; kept outside the page (see [PackCopy]). */
    protected abstract val copy: PackCopy

    /** The game the page was opened from, or null (from Settings). */
    protected abstract val gameName: String?

    protected abstract fun render()

    /** What to do next, after a pack went in: " Restart the game to see it." */
    protected abstract fun addedHint(): String

    /** What the player is asked when it isn't known which game the pack is for. */
    protected class NameQuestion(val message: String, val hint: String, val last: String?)
    protected abstract val nameQuestion: NameQuestion

    /** What the player typed, as the pack's game; null when it can't be one. */
    protected abstract fun parseName(typed: String): String?

    protected abstract fun importPack(context: Context, uri: Uri, fileName: String?, name: String, progress: (Long) -> Unit): Int

    private var pendingName: String? = null
    private var progressText: android.widget.TextView? = null
    private var shownRun = 0
    private val ticker = object : Runnable {
        override fun run() {
            val job = copy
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
        shownRun = savedInstanceState?.getInt(KEY_SHOWN_RUN) ?: copy.run
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_SHOWN_RUN, shownRun)
    }

    override fun onResume() {
        super.onResume()
        if (copy.running) watch() else if (copy.run != shownRun) { report(); render() }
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
        shownRun = copy.run
        copy.error?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show(); return }
        Toast.makeText(this, "Added ${copy.files} texture file(s) for ${copy.name}.${addedHint()}", Toast.LENGTH_LONG).show()
    }

    /** Shows the copy going on, if any. After [page]. */
    protected fun progressNote() {
        progressText = if (copy.running) note(copy.status()) else null
    }

    protected fun pickFile() {
        if (copy.running) return
        askName { name ->
            pendingName = name
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            runCatching { startActivityForResult(intent, REQUEST_FILE) }
                .onFailure { Toast.makeText(this, "No file picker on this device.", Toast.LENGTH_LONG).show() }
        }
    }

    protected fun pickFolder() {
        if (copy.running) return
        askName { name ->
            pendingName = name
            runCatching { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQUEST_FOLDER) }
                .onFailure { Toast.makeText(this, "No folder picker on this device.", Toast.LENGTH_LONG).show() }
        }
    }

    /** Which game the pack is for: the running game's name, or typed (the last game played filled in). */
    private fun askName(then: (String) -> Unit) {
        gameName?.let { return then(it) }
        val question = nameQuestion
        val field = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            setText(question.last.orEmpty())
            hint = question.hint
        }
        AlertDialog.Builder(this)
            .setTitle("Which game is the pack for?")
            .setMessage(question.message)
            .setView(field)
            .setPositiveButton("Next") { _, _ ->
                val name = parseName(field.text.toString().trim())
                if (name == null) Toast.makeText(this, "Type the game's name first, like ${question.hint}.", Toast.LENGTH_SHORT).show()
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
        if (copy.running) return
        val app = applicationContext
        val fileName = if (requestCode == REQUEST_FILE) displayName(uri) else null
        // [importPack] only uses what it's given, so the copy can outlive this page.
        copy.start(name) { progress -> importPack(app, uri, fileName, name, progress) }
        render()
        watch()
    }

    private fun displayName(uri: Uri): String =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: uri.lastPathSegment.orEmpty()

    protected fun confirmRemove(name: String, remove: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle("Remove the pack for $name?")
            .setMessage("Only the app's copy is removed.")
            .setPositiveButton("Remove") { _, _ -> remove(); render() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private companion object {
        const val KEY_SHOWN_RUN = "shown_run"
        const val REQUEST_FILE = 4310
        const val REQUEST_FOLDER = 4311
    }
}

/**
 * The copy in progress, kept apart from the page: the page can be closed or rebuilt (a rotation, a theme change)
 * while a big pack copies, and the copy goes on; the page shows it again when it comes back.
 */
class PackCopy {
    @Volatile var running = false
        private set
    @Volatile var name = ""
        private set
    @Volatile var files = 0
        private set
    @Volatile var error: String? = null
        private set
    @Volatile var run = 0     // counts finished copies, so each is reported once
        private set
    @Volatile private var bytes = 0L

    fun status() = "Copying the pack for $name: ${bytes / (1024 * 1024)} MB so far. You can leave this page, it keeps going."

    /** [import] does the copying, on a thread of its own: it tells its argument the bytes so far and returns the files copied. */
    fun start(name: String, import: ((Long) -> Unit) -> Int) {
        running = true
        this.name = name
        bytes = 0L
        files = 0
        error = null
        Thread {
            runCatching { import { bytes = it } }
                .onSuccess { files = it }.onFailure { error = it.message ?: "That pack couldn't be added." }
            run++
            running = false
        }.start()
    }
}
