package com.khumam.gbaduo.emu

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenFitTest {

    private fun fit(w: Int, h: Int, vw: Int, vh: Int, aspect: AspectRatio, integer: Boolean) =
        ScreenFit.viewport(w, h, vw, vh, aspect, integer)

    @Test
    fun byIdFindsAspectAndFallsBackToOriginal() {
        assertEquals(AspectRatio.FOUR_THREE, AspectRatio.byId("4_3"))
        assertEquals(AspectRatio.SIXTEEN_NINE, AspectRatio.byId("16_9"))
        assertEquals(AspectRatio.STRETCH, AspectRatio.byId("stretch"))
        assertEquals(AspectRatio.ORIGINAL, AspectRatio.byId("nonsense"))
        assertEquals(AspectRatio.ORIGINAL, AspectRatio.byId(null))
    }

    @Test
    fun gbaOnTopScreenWithoutIntegerScaling() {
        assertEquals(ViewportSize(1620, 1080), fit(1920, 1080, 240, 160, AspectRatio.ORIGINAL, false))
        assertEquals(ViewportSize(1440, 1080), fit(1920, 1080, 240, 160, AspectRatio.FOUR_THREE, false))
        assertEquals(ViewportSize(1920, 1080), fit(1920, 1080, 240, 160, AspectRatio.SIXTEEN_NINE, false))
        assertEquals(ViewportSize(1920, 1080), fit(1920, 1080, 240, 160, AspectRatio.STRETCH, false))
    }

    @Test
    fun gbOnTopScreenWithoutIntegerScaling() {
        assertEquals(ViewportSize(1200, 1080), fit(1920, 1080, 160, 144, AspectRatio.ORIGINAL, false))
        assertEquals(ViewportSize(1440, 1080), fit(1920, 1080, 160, 144, AspectRatio.FOUR_THREE, false))
        assertEquals(ViewportSize(1920, 1080), fit(1920, 1080, 160, 144, AspectRatio.SIXTEEN_NINE, false))
        assertEquals(ViewportSize(1920, 1080), fit(1920, 1080, 160, 144, AspectRatio.STRETCH, false))
    }

    @Test
    fun integerScalingOriginalKeepsSquareWholePixels() {
        assertEquals(ViewportSize(1440, 960), fit(1920, 1080, 240, 160, AspectRatio.ORIGINAL, true))
        assertEquals(ViewportSize(1120, 1008), fit(1920, 1080, 160, 144, AspectRatio.ORIGINAL, true))
    }

    @Test
    fun integerScalingFloorsEachAxisOnItsOwn() {
        assertEquals(ViewportSize(1440, 960), fit(1920, 1080, 240, 160, AspectRatio.FOUR_THREE, true))
        assertEquals(ViewportSize(1920, 960), fit(1920, 1080, 240, 160, AspectRatio.SIXTEEN_NINE, true))
    }

    @Test
    fun stretchWithIntegerScalingRoundsEachAxisDownOnItsOwn() {
        assertEquals(ViewportSize(1920, 960), fit(1920, 1080, 240, 160, AspectRatio.STRETCH, true))
        assertEquals(ViewportSize(1200, 960), fit(1240, 1080, 240, 160, AspectRatio.STRETCH, true))
    }

    @Test
    fun stretchFillsTheNarrowScreenToo() {
        assertEquals(ViewportSize(1240, 1080), fit(1240, 1080, 240, 160, AspectRatio.STRETCH, false))
    }

    @Test
    fun prescaleIsTheSmallestWholeFactorThatCoversTheViewport() {
        assertEquals(8, ScreenFit.prescale(ViewportSize(1920, 1080), 240, 160))
        assertEquals(7, ScreenFit.prescale(ViewportSize(1240, 1080), 240, 160))
        assertEquals(12, ScreenFit.prescale(ViewportSize(1920, 1080), 160, 144))
        assertEquals(1, ScreenFit.prescale(ViewportSize(100, 80), 240, 160))
    }

    @Test
    fun wholeNumberViewportNeedsNoSharpening() {
        assertEquals(true, ScreenFit.isWholeNumber(ViewportSize(1440, 960), 240, 160))
        assertEquals(false, ScreenFit.isWholeNumber(ViewportSize(1620, 1080), 240, 160))
        assertEquals(true, ScreenFit.isWholeNumber(ViewportSize(1920, 960), 240, 160))
        assertEquals(false, ScreenFit.isWholeNumber(ViewportSize(1920, 1080), 240, 160))
    }

    @Test
    fun exactFitIsTheSameWithOrWithoutIntegerScaling() {
        assertEquals(ViewportSize(960, 640), fit(960, 640, 240, 160, AspectRatio.ORIGINAL, false))
        assertEquals(ViewportSize(960, 640), fit(960, 640, 240, 160, AspectRatio.ORIGINAL, true))
    }

    @Test
    fun narrowSurfaceLeavesBarsAboveAndBelow() {
        assertEquals(ViewportSize(1240, 698), fit(1240, 1080, 240, 160, AspectRatio.SIXTEEN_NINE, false))
    }

    @Test
    fun integerScalingNeverGoesBelowTheVideoSize() {
        assertEquals(ViewportSize(240, 160), fit(200, 100, 240, 160, AspectRatio.ORIGINAL, true))
    }

    @Test
    fun snesOriginalIsTheFourThreeTvShapeLikeRetroArch() {
        // A 2560x1600 tablet: 4:3 is 2133 wide, square 256x224 pixels (8:7) only 1829.
        val tv = ScreenFit.viewport(2560, 1600, 256, 224, AspectRatio.ORIGINAL, false, originalShape = 4f / 3f)
        assertEquals(ViewportSize(2133, 1600), tv)
        assertEquals(ViewportSize(1829, 1600), fit(2560, 1600, 256, 224, AspectRatio.SQUARE_PIXELS, false))
        // Integer scaling keeps each axis whole: 8 x 256 by 7 x 224, close to 4:3.
        assertEquals(
            ViewportSize(2048, 1568),
            ScreenFit.viewport(2560, 1600, 256, 224, AspectRatio.ORIGINAL, true, originalShape = 4f / 3f),
        )
    }

    @Test
    fun prescaleSizeCoversTheViewportOnEachAxisOnItsOwn() {
        // A 512-wide hi-res SNES frame shown 2133x1600: 5 columns and 8 rows per texel, not 8 and 8.
        assertEquals(ViewportSize(2560, 1792), ScreenFit.prescaleSize(ViewportSize(2133, 1600), 512, 224))
        assertEquals(ViewportSize(2304, 1792), ScreenFit.prescaleSize(ViewportSize(2133, 1600), 256, 224))
        assertEquals(ViewportSize(2560, 1792), ScreenFit.prescaleSize(ViewportSize(2133, 1600), 512, 448))
        assertEquals(ViewportSize(240, 160), ScreenFit.prescaleSize(ViewportSize(100, 80), 240, 160))
    }
}
