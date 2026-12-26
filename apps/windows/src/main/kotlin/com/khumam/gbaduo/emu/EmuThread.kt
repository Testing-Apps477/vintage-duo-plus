package com.khumam.gbaduo.emu

/** What the shared code knows of the phone's emulation thread (here: desktop.Emulator). */
object EmuThread {
    /** May the pack change the game: never, after asking the player, or yes. */
    enum class WriteAccess { NONE, ASK, ALLOWED }
}
