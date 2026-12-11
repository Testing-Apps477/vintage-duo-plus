package com.khumam.gbaduo.emu

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer

class StatePictureTest {
    /** RGBA, with an alpha that isn't opaque (the layer probe keeps depth there). */
    private fun frame(vararg rgb: Int): ByteBuffer = ByteBuffer.allocateDirect(rgb.size * 4).apply {
        rgb.forEach { put((it shr 16).toByte()); put((it shr 8).toByte()); put(it.toByte()); put(0) }
    }

    @Test fun keepsColorsAndDropsAlpha() {
        assertArrayEquals(intArrayOf(0xFFFF8001.toInt(), 0xFF102030.toInt()),
            StatePicture.shrink(frame(0xFF8001, 0x102030), 2, 1, 2, 1))
    }

    @Test fun shrinksABiggerFrame() {
        // 4x2 (SNES hi-res style) to 2x1: every other column of the first row.
        assertArrayEquals(intArrayOf(0xFF000001.toInt(), 0xFF000003.toInt()),
            StatePicture.shrink(frame(1, 2, 3, 4, 5, 6, 7, 8), 4, 2, 2, 1))
    }

    @Test fun shapes() {
        assertEquals(1.5f, StatePicture.aspect(Console.GBA, 0, 0), 0.001f)
        assertEquals(160f / 144f, StatePicture.aspect(Console.GBA, 160, 144), 0.001f)
        assertEquals(4f / 3f, StatePicture.aspect(Console.SNES, 256, 224), 0.001f)
        assertEquals(2f / 3f, StatePicture.aspect(Console.NDS, 256, 384), 0.001f)
    }
}
