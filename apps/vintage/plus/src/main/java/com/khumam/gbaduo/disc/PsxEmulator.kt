package com.khumam.gbaduo.disc

import com.khumam.gbaduo.storage.GameSettings
import com.khumam.gbaduo.storage.GameSettingsKeys

/**
 * The two emulators a PS1 game can run on, picked per game: PCSX ReARMed (light, the default) or SwanStation, which
 * draws on the GPU at up to 4x and loads HD texture packs, and needs a faster tablet. A game's memory card and
 * achievements are the same on both; save states only load on the emulator that made them, so each has its own.
 */
enum class PsxEmulator(val id: String, val label: String) {
    PCSX(GameSettingsKeys.PSX_CORE_PCSX, "PCSX ReARMed"),
    SWANSTATION(GameSettingsKeys.PSX_CORE_SWANSTATION, "SwanStation");

    companion object {
        /** What a game without a choice plays on: the light one, but on a PC the better one. */
        var default = PCSX

        /** The player's choice for the game with these [settings], or null before there is one (which plays on [default]). */
        fun chosen(settings: GameSettings): PsxEmulator? =
            settings.getString(GameSettingsKeys.PSX_CORE)?.let { id -> entries.firstOrNull { it.id == id } }

        fun of(settings: GameSettings): PsxEmulator = chosen(settings) ?: default

        fun choose(settings: GameSettings, emulator: PsxEmulator) = settings.put(GameSettingsKeys.PSX_CORE, emulator.id)
    }
}
