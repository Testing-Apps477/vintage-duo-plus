package com.khumam.gbaduo.settings

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.FileProvider
import com.khumam.gbaduo.BuildConfig
import com.khumam.gbaduo.R
import com.khumam.gbaduo.library.artwork.UrlHttp
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.update.AppRelease
import com.khumam.gbaduo.update.AppUpdater
import com.khumam.gbaduo.update.ForkUpdates
import com.khumam.gbaduo.update.UpdateCheck
import com.khumam.gbaduo.update.UpdateNotifications
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Settings > About: what Vintage Duo Plus is, its version, source, and its credits ([CreditsActivity]).
 * Builds from the fork's release workflow also get Check for updates (see [ForkUpdates]) and the switch for
 * the update popup ([UpdateNotifications]). [EXTRA_DOWNLOAD] (from that popup) checks and downloads at once.
 */
class AboutActivity : PixelPage() {

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var updateArea: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page(getString(R.string.about_title), hints = listOf("A" to "Open", "B" to "Back"))

        content.addView(hud(listOf("Version" to "V${BuildConfig.VERSION_NAME}", "Build" to BuildConfig.VERSION_CODE.toString().padStart(3, '0'))),
            spaced(0, ViewGroup.LayoutParams.WRAP_CONTENT))

        dialogBox(getString(R.string.app_name)) {
            addView(boxText(getString(R.string.about_tagline), 15f))
            addView(boxText(getString(R.string.about_disclaimer), 13f, top = 12))
        }

        val updates = if (ForkUpdates.enabled) LinearLayout(this).apply { orientation = LinearLayout.VERTICAL } else null
        if (updates != null) {
            updateArea = updates
            content.addView(updates, spaced(24))
            showCheckButton()
            val notify = button(notifyLabel(), Pixel.YELLOW) {}
            notify.setOnClickListener {
                UpdateNotifications.setEnabled(this, !UpdateNotifications.enabled(this))
                notify.text = notifyLabel()
            }
            content.addView(notify, spaced(12, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        val source = button(getString(R.string.about_source), Pixel.YELLOW) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.github_url)))) }
        }
        content.addView(source, spaced(if (updates != null) 12 else 24, ViewGroup.LayoutParams.WRAP_CONTENT))

        content.addView(label(getString(R.string.about_credits_title)), spaced(28))
        note(getString(R.string.about_credits), top = 6)
        content.addView(button(getString(R.string.about_credits_button), Pixel.YELLOW) {
            startActivity(Intent(this, CreditsActivity::class.java))
        }, spaced(16, ViewGroup.LayoutParams.WRAP_CONTENT))
        content.addView(button(getString(R.string.credits_gba_duo_link), Pixel.YELLOW) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/khumam/gba-duo"))) }
        }, spaced(12, ViewGroup.LayoutParams.WRAP_CONTENT))
        content.addView(label(getString(R.string.about_thanks_title)), spaced(28))
        note(getString(R.string.about_thanks_intro), top = 6)
        for (t in Thanked.ALL) {
            content.addView(label(t.name), spaced(20))
            note(t.what, top = 4)
            link(t.projectLabel, t.project, top = 8)
            for ((text, url) in t.support) link(text, url, top = 8)
        }

        content.addView(View(this), spaced(24, ViewGroup.LayoutParams.WRAP_CONTENT))
        dialogBox(getString(R.string.credits_support_tab)) {
            addView(boxText(getString(R.string.support_message), 15f))
        }
        link(getString(R.string.credits_support_link), getString(R.string.support_kofi_url), top = 16)
        note(getString(R.string.credits_license), top = 24)

        focusFirst(updates?.getChildAt(0) ?: source)
        if (updates != null && savedInstanceState == null && intent.getBooleanExtra(EXTRA_DOWNLOAD, false)) check(downloadIfAvailable = true)
    }

    private fun link(text: String, url: String, top: Int) = content.addView(button(text, Pixel.YELLOW) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }, spaced(top, ViewGroup.LayoutParams.WRAP_CONTENT))

    /** Someone the app is built on: what they made, their project, and where to support them (if they say). */
    private class Thanks(val name: String, val what: String, val projectLabel: String, val project: String, val support: List<Pair<String, String>> = emptyList())

    private object Thanked {
        val ALL = listOf(
            Thanks("khumam", "Created GBA Duo: the app itself, the companion screen idea, the companion pack format and engine, the pixel-art look and the first packs. Vintage Duo Plus could not exist without it.",
                "GBA Duo on GitHub", "https://github.com/khumam/gba-duo", listOf("Support khumam on Ko-fi" to "https://ko-fi.com/khumam")),
            Thanks("levi-soft", "Made GBA Duo Plus, the fork this app grew from: local companion pack creation, shaders, cursor profiles, and the idea of playing the game and its companion on one screen.",
                "GBA Duo Plus on GitHub", "https://github.com/levi-soft/gba-duo-plus"),
            Thanks("Vicki Pfau (endrift) and the mGBA team", "mGBA, the GBA, GBC and GB emulator.",
                "mGBA on GitHub", "https://github.com/mgba-emu/mgba",
                listOf("Support mGBA on Patreon" to "https://www.patreon.com/mgba", "Donate to mGBA" to "https://mgba.io/donate.html")),
            Thanks("The Snes9x team", "Snes9x, the SNES emulator.", "Snes9x on GitHub", "https://github.com/snes9xgit/snes9x"),
            Thanks("The FCE Ultra and FCEUmm contributors", "FCEUmm, the NES emulator.", "FCEUmm on GitHub", "https://github.com/libretro/libretro-fceumm"),
            Thanks("Arisotura and the melonDS team", "melonDS, the DS emulator.", "melonDS on GitHub", "https://github.com/melonDS-emu/melonDS",
                listOf("Support Arisotura on Patreon" to "https://www.patreon.com/Arisotura", "Donate to Arisotura on PayPal" to "https://paypal.me/Arisotura")),
            Thanks("Rafael Caetano", "melonDS-android-lib, which brings melonDS to Android for this app.",
                "melonDS-android-lib on GitHub", "https://github.com/rafaelvcaetano/melonDS-android-lib",
                listOf("Sponsor Rafael Caetano on GitHub" to "https://github.com/sponsors/rafaelvcaetano")),
            Thanks("The PCSX ReARMed authors", "PCSX ReARMed, the PS1 emulator, built on PCSX and PCSX-Reloaded.",
                "PCSX ReARMed on GitHub", "https://github.com/libretro/pcsx_rearmed"),
            Thanks("Stenzek, DuckStation's contributors and the SwanStation authors", "SwanStation, the PS1 emulator for HD textures: libretro's fork of DuckStation, from when it was GPL.",
                "SwanStation on GitHub", "https://github.com/libretro/swanstation"),
            Thanks("Henrik Rydgård and the PPSSPP contributors", "PPSSPP, the PSP emulator.", "PPSSPP on GitHub", "https://github.com/hrydgard/ppsspp",
                listOf("Buy PPSSPP Gold" to "https://www.ppsspp.org/buygold")),
            Thanks("RetroArch and libretro", "The core interface the SNES, NES, PS1, N64 and PSP emulators run through, the cheat database, the slang shaders, and the idea for the achievement popups.",
                "RetroArch on GitHub", "https://github.com/libretro/RetroArch",
                listOf("Support libretro on Patreon" to "https://www.patreon.com/libretro", "Sponsor libretro on GitHub" to "https://github.com/sponsors/libretro")),
            Thanks("SapphireRhodonite", "WatermelonDS, whose approach the DS frame pacing and performance settings follow.",
                "WatermelonDS on GitHub", "https://github.com/SapphireRhodonite/WatermelonDS",
                listOf("Sponsor SapphireRhodonite on GitHub" to "https://github.com/sponsors/SapphireRhodonite", "Support SapphireRhodonite on Patreon" to "https://www.patreon.com/SapphireRhodonite")),
            Thanks("RetroAchievements", "The achievements service and its community, and rcheevos, the library that runs them.",
                "RetroAchievements", "https://retroachievements.org", listOf("Support RetroAchievements on Patreon" to "https://www.patreon.com/retroachievements")),
            Thanks("Lua.org, PUC-Rio", "Lua, the language companion pack scripts are written in.", "Lua", "https://www.lua.org"),
            Thanks("No-Intro", "The ROM checksums SNES and NES companion packs recognize games by, through libretro-database.",
                "libretro-database on GitHub", "https://github.com/libretro/libretro-database"),
            Thanks("Romain Tisserand", "libchdr, for playing PS1 games from .chd files.", "libchdr on GitHub", "https://github.com/rtissera/libchdr"),
            Thanks("The font makers", "Silkscreen by Jason Kottke and IBM Plex Mono by IBM, both under the SIL Open Font License.",
                "Silkscreen", "https://kottke.org/plus/type/silkscreen/"),
            Thanks("The dual-screen handheld community", "Everyone who tested, reported problems and suggested companion packs.",
                "Vintage Duo Plus on GitHub", "https://github.com/Testing-Apps477/vintage-duo-plus"),
        )
    }

    private fun notifyLabel() = getString(if (UpdateNotifications.enabled(this)) R.string.update_notify_on else R.string.update_notify_off)

    override fun onDestroy() {
        io.shutdownNow()
        super.onDestroy()
    }

    private val installedLabel get() = "${BuildConfig.VERSION_NAME}, build ${BuildConfig.UPDATE_BUILD}"

    private fun showCheckButton(message: String? = null, error: Boolean = false) {
        updateArea.removeAllViews()
        val check = button(getString(R.string.update_check), Pixel.YELLOW) { check() }
        updateArea.addView(check, spaced(0, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (message != null) updateArea.addView(statusLine(message, error))
        check.requestFocus()
    }

    private fun statusLine(text: String, error: Boolean = false) = note(text, top = 8).also { content.removeView(it) }.apply {
        setTextColor(if (error) Pixel.CORAL else Pixel.ON_INK_SOFT)
    }

    private fun check(downloadIfAvailable: Boolean = false) {
        updateArea.removeAllViews()
        updateArea.addView(busyRow(getString(R.string.update_checking)))
        io.execute {
            val result = ForkUpdates.check(UrlHttp())
            main.post {
                if (isDestroyed) return@post
                when (result) {
                    is UpdateCheck.Available -> if (downloadIfAvailable) download(result.release) else showAvailable(result.release)
                    UpdateCheck.UpToDate -> showCheckButton(getString(R.string.update_up_to_date, installedLabel))
                    is UpdateCheck.Failed -> showCheckButton(getString(R.string.update_failed), error = true)
                }
            }
        }
    }

    private fun showAvailable(release: AppRelease, message: String? = null) {
        updateArea.removeAllViews()
        updateArea.addView(statusLine(getString(R.string.update_available, "build ${release.version}")).apply { setTextColor(Pixel.YELLOW) })
        if (message != null) updateArea.addView(statusLine(message, error = true))
        val action = button(getString(R.string.update_download), Pixel.YELLOW) { download(release) }
        updateArea.addView(action, spaced(12, ViewGroup.LayoutParams.WRAP_CONTENT))
        action.requestFocus()
    }

    private fun download(release: AppRelease) {
        updateArea.removeAllViews()
        val progress = busyRow(getString(R.string.update_downloading, ""))
        updateArea.addView(progress)
        val updater = AppUpdater(UrlHttp(), File(cacheDir, "updates"))
        io.execute {
            val apk = try {
                updater.download(release) { done, total ->
                    val text = if (total > 0) "${done * 100 / total}%" else "${done / 1024} KB"
                    main.post { if (!isDestroyed) progress.findTextView()?.text = getString(R.string.update_downloading, text) }
                }
            } catch (e: IOException) {
                null
            }
            main.post {
                if (isDestroyed) return@post
                if (apk == null) showAvailable(release, getString(R.string.update_download_failed)) else {
                    showInstall(release, apk)
                    install(apk)
                }
            }
        }
    }

    private fun showInstall(release: AppRelease, apk: File) {
        updateArea.removeAllViews()
        updateArea.addView(statusLine(getString(R.string.update_available, "build ${release.version}")).apply { setTextColor(Pixel.YELLOW) })
        val install = button(getString(R.string.update_install), Pixel.YELLOW) { install(apk) }
        updateArea.addView(install, spaced(12, ViewGroup.LayoutParams.WRAP_CONTENT))
        install.requestFocus()
    }

    /** Opens the system installer for [apk], or the "install unknown apps" screen first when the app isn't allowed yet. */
    private fun install(apk: File) {
        if (!packageManager.canRequestPackageInstalls()) {
            updateArea.addView(statusLine(getString(R.string.update_permission), error = true))
            runCatching {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            }
            return
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.updates", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { startActivity(intent) }.onFailure {
            updateArea.addView(statusLine(getString(R.string.update_install_failed), error = true))
        }
    }

    companion object {
        /** From the update popup: check for the update and start downloading it straight away. */
        const val EXTRA_DOWNLOAD = "download_update"
    }

    private fun View.findTextView(): TextView? =
        (this as? LinearLayout)?.let { row -> (0 until row.childCount).map { row.getChildAt(it) }.filterIsInstance<TextView>().firstOrNull() }
}
