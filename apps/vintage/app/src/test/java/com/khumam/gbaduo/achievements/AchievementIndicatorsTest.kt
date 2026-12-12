package com.khumam.gbaduo.achievements

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AchievementIndicatorsTest {
    @Test fun readsCountAndPercentProgress() {
        assertEquals(0.375f, AchievementIndicators.progressFraction("3/8")!!, 0.0001f)
        assertEquals(0.45f, AchievementIndicators.progressFraction("45%")!!, 0.0001f)
        assertEquals(0.5f, AchievementIndicators.progressFraction("1,000/2,000")!!, 0.0001f)
        assertEquals(1f, AchievementIndicators.progressFraction("9/8")!!, 0.0001f)
    }

    @Test fun anythingElseHasNoBar() {
        assertNull(AchievementIndicators.progressFraction(null))
        assertNull(AchievementIndicators.progressFraction(""))
        assertNull(AchievementIndicators.progressFraction("3/0"))
        assertNull(AchievementIndicators.progressFraction("abc"))
    }
}
