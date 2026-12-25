package com.khumam.gbaduo.settings

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import com.khumam.gbaduo.R
import com.khumam.gbaduo.library.ui.Pixel

/**
 * Settings > About > Credits: the people and projects Vintage Duo Plus is built on. Each section ends with a
 * link, which also gives a controller something to move to as the page scrolls.
 */
class CreditsActivity : PixelPage() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page(getString(R.string.credits_title), hints = listOf("A" to "Open", "B" to "Back"))

        dialogBox(getString(R.string.credits_support_tab)) {
            addView(boxText(getString(R.string.support_message), 15f))
        }
        val first = link(getString(R.string.credits_support_link), getString(R.string.support_kofi_url), top = 16)

        content.addView(android.view.View(this), spaced(12, ViewGroup.LayoutParams.WRAP_CONTENT))
        dialogBox(getString(R.string.credits_thanks_tab)) {
            addView(boxText(getString(R.string.credits_thanks), 15f))
        }
        link(getString(R.string.credits_gba_duo_link), "https://github.com/khumam/gba-duo", top = 16)
        note(getString(R.string.credits_khumam_note), top = 10)
        link(getString(R.string.credits_kofi_link), getString(R.string.kofi_url))

        section(R.string.credits_fork_title, R.string.credits_fork)
        link("GBA Duo Plus", "https://github.com/levi-soft/gba-duo-plus")
        link("GBA Duo Companion Builder", "https://github.com/levi-soft/gba-duo-companion-builder")

        section(R.string.credits_emulators_title, R.string.credits_emulators)
        link("mGBA", "https://github.com/mgba-emu/mgba")
        link("Snes9x", "https://github.com/libretro/snes9x")
        link("FCEUmm", "https://github.com/libretro/libretro-fceumm")
        link("melonDS", "https://github.com/melonDS-emu/melonDS")
        link("melonDS-android-lib", "https://github.com/rafaelvcaetano/melonDS-android-lib")
        link("PCSX ReARMed", "https://github.com/libretro/pcsx_rearmed")
        link("SwanStation", "https://github.com/libretro/swanstation")

        section(R.string.credits_built_with_title, R.string.credits_built_with)
        link("rcheevos", "https://github.com/RetroAchievements/rcheevos")
        link("libretro slang-shaders", "https://github.com/libretro/slang-shaders")

        section(R.string.credits_inspiration_title, R.string.credits_inspiration)
        link("RetroArch", "https://github.com/libretro/RetroArch")
        link("WatermelonDS", "https://github.com/SapphireRhodonite/WatermelonDS")
        link("libretro-database", "https://github.com/libretro/libretro-database")

        section(R.string.credits_packs_title, R.string.credits_packs)
        link(getString(R.string.credits_readme_link), "https://github.com/Testing-Apps477/vintage-duo-plus#credits")

        note(getString(R.string.credits_license), top = 24)
        focusFirst(first)
    }

    private fun section(title: Int, text: Int) {
        content.addView(label(getString(title)), spaced(28))
        note(getString(text), top = 6)
    }

    private fun link(text: String, url: String, top: Int = 10) = button(text, Pixel.YELLOW) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }.also { content.addView(it, spaced(top, ViewGroup.LayoutParams.WRAP_CONTENT)) }
}
