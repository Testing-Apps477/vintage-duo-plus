package com.khumam.gbaduo.achievements

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
class AchievementPopupsTest {
    private fun texts(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }

    @Test fun longUnlockStaysInsideNarrowScreenAndNeverTranslatesOverTheSurface() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity)
        activity.setContentView(host)
        fun layout() {
            host.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY))
            host.layout(0, 0, 720, 1280)
        }
        layout()
        val popup = AchievementPopups(host)
        popup.onEvent(RetroAchievements.EVENT_ACHIEVEMENT,
            "A very long achievement title with descenders: g y p j",
            "Complete a long objective without letting the title push the points outside the panel.", 100, null)
        layout()
        val card = host.getChildAt(0)
        assertEquals(0f, card.translationY, 0f)
        assertTrue(card.left >= 0 && card.right <= host.width)
        assertTrue(card.top >= 0 && card.bottom <= host.height)
        for (text in texts(card)) {
            assertTrue(text.width > 0)
            assertTrue(text.includeFontPadding)
            val lines = text.layout
            assertNotNull(lines)
            if (lines.lineCount > 0) assertTrue(lines.getLineBottom(lines.lineCount - 1) <= text.height - text.paddingBottom)
        }
        popup.detach()
    }

    @Test fun popupSitsAtTheTopCentreOfTheGameArea() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity)
        activity.setContentView(host)
        fun layout() {
            host.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY))
            host.layout(0, 0, 720, 1280)
        }
        layout()
        // The game on the lower half, as in SS "companion first".
        val game = android.graphics.Rect(40, 640, 680, 1200)
        val popup = AchievementPopups(host) { game }
        popup.onEvent(RetroAchievements.EVENT_ACHIEVEMENT, "First steps", "Start the game.", 5, null)
        layout()
        val card = host.getChildAt(0)
        val margin = (16 * activity.resources.displayMetrics.density).toInt()
        assertEquals(game.top + margin, card.top)
        assertTrue(Math.abs((card.left + card.right) / 2 - game.centerX()) <= 1)
        assertTrue(card.left >= game.left && card.right <= game.right)
        popup.detach()
    }

    @Test fun withoutAGameAreaThePopupSitsAtTheTopCentreOfTheWindow() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity)
        activity.setContentView(host)
        fun layout() {
            host.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY))
            host.layout(0, 0, 720, 1280)
        }
        layout()
        val popup = AchievementPopups(host)
        popup.onEvent(RetroAchievements.EVENT_ACHIEVEMENT, "First steps", "Start the game.", 5, null)
        layout()
        val card = host.getChildAt(0)
        assertTrue(card.top < host.height / 4)
        assertTrue(Math.abs((card.left + card.right) / 2 - host.width / 2) <= 1)
        popup.detach()
    }

    @Test fun largerSizeDrawsAWiderPopupWithBiggerText() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        fun shown(size: AchievementPopupStyle.Size): Pair<Int, Float> {
            AchievementPopupStyle.setSize(activity, size)
            val host = FrameLayout(activity)
            activity.setContentView(host)
            fun layout() {
                host.measure(View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY))
                host.layout(0, 0, 2400, 1280)
            }
            layout()
            val popup = AchievementPopups(host)
            popup.onEvent(RetroAchievements.EVENT_ACHIEVEMENT, "First steps", "Start the game.", 5, null)
            layout()
            val card = host.getChildAt(0)
            val title = texts(card).first { it.text == "First steps" }
            val result = card.width to title.textSize
            popup.detach()
            return result
        }
        val normal = shown(AchievementPopupStyle.Size.NORMAL)
        val large = shown(AchievementPopupStyle.Size.LARGE)
        assertTrue(large.first > normal.first)
        assertEquals(normal.second * 1.25f, large.second, 0.5f)
    }

    @Test fun opacityDefaultsToTheOriginalPanelAndIsRemembered() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        assertEquals(70, AchievementPopupStyle.opacity(activity))
        assertEquals(179, AchievementPopupStyle.alpha(70))
        assertEquals(255, AchievementPopupStyle.alpha(100))
        AchievementPopupStyle.setOpacity(activity, 100)
        assertEquals(100, AchievementPopupStyle.opacity(activity))
        assertEquals(AchievementPopupStyle.Size.NORMAL, AchievementPopupStyle.size(activity))
    }

    @Test fun finishedSetShowsTheBigPopupWithItsStatsInsideTheGameScreen() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity)
        activity.setContentView(host)
        host.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY))
        host.layout(0, 0, 720, 1280)
        val popup = AchievementPopups(host, playtime = { 2 * 3_600_000L + 5 * 60_000L })
        popup.onSetCompleted(RetroAchievements.SetCompletion(false, "Castle Quest", "Castle Quest", null, 48, 805, false))
        val big = host.getChildAt(0)
        val shown = texts(big).map { it.text.toString() }
        assertTrue(shown.contains("Set completed"))
        assertTrue(shown.contains("48/48"))
        assertTrue(shown.contains("805"))
        assertTrue(shown.contains("2h 5m"))
        assertTrue((big.layoutParams as FrameLayout.LayoutParams).width <= 720)
        popup.detach()
    }
}
