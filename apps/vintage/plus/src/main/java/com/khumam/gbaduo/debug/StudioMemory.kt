package com.khumam.gbaduo.debug

/** Read-only GBA ROM/graphics inspection; called only on the emulator thread. */
internal object StudioMemory {
    init { com.khumam.gbaduo.emu.NativeLibs.load() }
    external fun romSize(): Long
    external fun read(address: Long, length: Int): ByteArray
}
