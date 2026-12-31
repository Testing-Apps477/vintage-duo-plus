package com.khumam.gbaduo.transfer

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.khumam.gbaduo.library.ui.Fonts
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.settings.PixelPage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Transfer saves: while this page is open, another device can fetch a game's saves from this one or put its own here.
 * Opened from a game's menu it can also do the asking, when the other device has its page open too.
 */
class TransferActivity : PixelPage() {

    private lateinit var saves: PhoneSaves
    private lateinit var status: TextView
    private lateinit var devices: LinearLayout
    private var host: TransferHost? = null
    private var multicast: WifiManager.MulticastLock? = null
    private var game: TransferGame? = null
    @Volatile private var open = false
    /** A device was picked: the list stays as it is. */
    @Volatile private var busy = false
    private var shown: List<TransferClient.Found> = emptyList()
    private val client by lazy { TransferClient(saves.deviceName, saves.key) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        saves = PhoneSaves(applicationContext)
        game = intent.getStringExtra(PLATFORM)?.let {
            TransferGame(it, intent.getLongExtra(CRC32, 0), intent.getStringExtra(TITLE).orEmpty(), intent.getStringExtra(CODE).orEmpty())
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        page("Transfer saves")
        note("Leave this page open. On your PC, start the game, open its menu and pick Transfer saves. There you choose whether it gets the saves from here or sends its own. " +
            "Both devices need to be on the same Wi-Fi.", top = 0)
        status = hud(emptyList())
        content.addView(status, spaced(16, ViewGroup.LayoutParams.WRAP_CONTENT))
        devices = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        if (game != null) {
            content.addView(label("Or another phone or tablet with this page open"), spaced(28))
            content.addView(devices, spaced(6))
            list(emptyList())
        }
        note("A transfer is for one game: its in-game save and all of its save states. The device that gets them loses its own for that game.", top = 28)
        if (saves.anyAllowed) content.addView(button("Forget allowed devices", Pixel.WHITE_SOFT) {
            saves.forgetAll()
            say("Every device has to be allowed again.")
        }, spaced(16, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    override fun onStart() {
        super.onStart()
        open = true
        // Without it many devices don't hear a search on the Wi-Fi.
        multicast = runCatching {
            (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).createMulticastLock("transfer").apply { setReferenceCounted(false); acquire() }
        }.getOrNull()
        host = TransferHost(saves.deviceName, object : TransferHost.Saves {
            override fun knows(keyHash: String) = saves.knows(keyHash)
            override fun allow(deviceName: String, keyHash: String) = askAllow(deviceName).also { if (it) saves.remember(keyHash) }
            override fun prepare(game: TransferGame) = saves.prepare(game)
            override fun replace(game: TransferGame, files: SaveFiles, received: SaveFiles.Incoming) = saves.replace(game, files, received)
            override fun says(text: String) = say(text)
        })
        val started = runCatching { host?.start() }.isSuccess
        val address = host?.address()
        say(if (started && address != null) "Ready: ${saves.deviceName}, $address" else "Connect to Wi-Fi first, then open this page again.")
        if (game != null) search()
    }

    override fun onStop() {
        open = false
        host?.close()
        host = null
        runCatching { multicast?.release() }
        super.onStop()
    }

    private fun say(text: String) = runOnUiThread { status.text = text }

    /** On the connection's thread: waits for the player's answer. */
    private fun askAllow(device: String): Boolean {
        val answered = CountDownLatch(1)
        val yes = AtomicBoolean(false)
        var dialog: AlertDialog? = null
        runOnUiThread {
            if (!open) return@runOnUiThread answered.countDown()
            dialog = AlertDialog.Builder(this).setTitle("Allow $device?")
                .setMessage("It wants to copy saves from and to this device. It is remembered, so this is only asked once.")
                .setPositiveButton("Allow") { _, _ -> yes.set(true) }
                .setNegativeButton("Don't allow", null)
                .setOnDismissListener { answered.countDown() }
                .show()
        }
        if (!answered.await(ALLOW_SECONDS, TimeUnit.SECONDS)) runOnUiThread { runCatching { dialog?.dismiss() } }
        return yes.get()
    }

    // ---- asking another phone or tablet

    private fun search() = thread(isDaemon = true) {
        while (open) {
            val found = runCatching { client.find() }.getOrDefault(emptyList())
            runOnUiThread { if (open && !busy && found != shown) list(found) }
            Thread.sleep(1_000)
        }
    }

    private fun list(found: List<TransferClient.Found>) {
        shown = found
        devices.removeAllViews()
        for (device in found) devices.addView(button(device.name, Pixel.YELLOW) { pick(device) }, spaced(10, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (found.isEmpty()) devices.addView(TextView(this).apply {
            text = "None found yet."
            typeface = Fonts.body(this@TransferActivity)
            textSize = 13f
            setTextColor(Pixel.ON_INK_SOFT)
        }, spaced(4))
    }

    /** Runs [action] away from the UI and [then] on it, unless the page was left; says what went wrong. */
    private fun <T> work(text: String, action: () -> T, then: (T) -> Unit) {
        busy = true
        say(text)
        thread(isDaemon = true) {
            val result = runCatching(action)
            runOnUiThread {
                busy = false
                if (isDestroyed) return@runOnUiThread
                result.onSuccess(then).onFailure { say((it as? TransferProblem)?.message ?: "The transfer didn't work (${it.message}).") }
            }
        }
    }

    private fun pick(device: TransferClient.Found) {
        val game = game ?: return
        if (busy) return
        work("Asking ${device.name}. It may have to allow this device.", {
            client.info(device.address, game) to saves.prepare(game).summary()
        }) { (there, here) ->
            say("${there.name} is ready.")
            AlertDialog.Builder(this).setTitle(there.name)
                .setMessage("${TransferWords.has(there.name, there.has)}\n\n${TransferWords.has(HERE, here)}")
                .setPositiveButton("Get its saves") { _, _ ->
                    if (there.has.isEmpty) say(TransferWords.nothing(there.name))
                    else confirm(there.name, there.has, HERE, here) { get(device, game) }
                }
                .setNegativeButton("Send mine") { _, _ ->
                    if (here.isEmpty) say("This device has no saves for this game.")
                    else confirm(HERE, here, there.name, there.has) { put(device, game) }
                }
                .setNeutralButton("Cancel", null).show()
        }
    }

    private fun confirm(source: String, from: SaveSummary, target: String, to: SaveSummary, action: () -> Unit) {
        fun ask(title: String, text: String, yes: String, no: String, then: () -> Unit) {
            val dialog = AlertDialog.Builder(this).setTitle(title).setMessage(text)
                .setPositiveButton(yes) { _, _ -> then() }.setNegativeButton(no, null).show()
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.requestFocus()
        }
        ask(TransferWords.warningTitle(target), TransferWords.warning(source, from, target, to), "Replace", "Cancel") {
            val older = TransferWords.older(source, from, target, to)
            if (older == null) action() else ask(TransferWords.OLDER_TITLE, older, "Replace anyway", "Keep the newer ones", action)
        }
    }

    private fun get(device: TransferClient.Found, game: TransferGame) = work("Getting the saves…", {
        val files = saves.prepare(game)
        try { saves.replace(game, files, client.get(device.address, game, files)) } finally { files.discard() }
    }) { finish() }   // back to the game, which starts again with them

    private fun put(device: TransferClient.Found, game: TransferGame) = work("Sending the saves…", {
        client.put(device.address, game, saves.prepare(game))
    }) { say("${device.name} now has this device's saves.") }

    companion object {
        private const val PLATFORM = "platform"
        private const val CRC32 = "crc32"
        private const val TITLE = "title"
        private const val CODE = "code"
        private const val HERE = "this device"
        private const val ALLOW_SECONDS = 75L

        /** With [game], the open one, the page can ask other devices too. */
        fun intent(context: Context, game: TransferGame? = null): Intent = Intent(context, TransferActivity::class.java).apply {
            if (game != null) putExtra(PLATFORM, game.platform).putExtra(CRC32, game.crc32).putExtra(TITLE, game.title).putExtra(CODE, game.code)
        }
    }
}
