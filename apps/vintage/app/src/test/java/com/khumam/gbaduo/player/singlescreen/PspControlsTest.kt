package com.khumam.gbaduo.player.singlescreen

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.MotionEvent
import android.view.View
import com.khumam.gbaduo.controls.KeyNames
import com.khumam.gbaduo.controls.TouchLayout
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.GbaKeys
import com.khumam.gbaduo.player.singlescreen.SingleScreenLayout.Control
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The PSP's touch controls: its shapes, and an analog stick beside the D-pad. Pictures go to app/build/psp-controls. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w800dp-h360dp-land-mdpi")
class PspControlsTest {
    private val before = Console.current

    @Before fun setUp() {
        RuntimeEnvironment.getApplication().getSharedPreferences("single_screen_display", Activity.MODE_PRIVATE).edit().clear().commit()
    }

    @After fun tearDown() { Console.current = before }

    private fun host(activity: Activity, onKeys: (Int) -> Unit = {}): SingleScreenPlayerHost {
        // As in the app: laid out before the game (and its console) is known.
        Console.current = Console.GBA
        val host = SingleScreenPlayerHost(activity, View(activity).apply { setBackgroundColor(Color.rgb(40, 60, 110)) }, onKeys, {})
        activity.setContentView(host)
        size(host, 800, 360)
        assertEquals(View.GONE, host.controlView(Control.STICK).visibility)
        Console.current = Console.PSP
        host.setGameSize(480, 272)
        host.gameLoaded()
        return host
    }

    private fun size(view: View, w: Int, h: Int) {
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, w, h)
    }

    private fun touch(view: View, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(0, 0, action, x * view.width, y * view.height, 0)
        view.dispatchTouchEvent(event)
        event.recycle()
    }

    @Test fun stickAndDpadAreBothThereAndPressOnlyTheirOwn() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        var keys = 0
        val host = host(activity) { keys = it }
        for ((w, h) in listOf(915 to 412, 412 to 915, 1280 to 800, 800 to 1280)) {
            size(host, w, h)
            val stick = host.controlView(Control.STICK)
            assertEquals(View.VISIBLE, stick.visibility)
            assertTrue("$w x $h ${stick.width}", stick.width >= 72)
            touch(stick, MotionEvent.ACTION_DOWN, .5f, .1f)
            assertEquals("the stick is no button", 0, keys)
            touch(host.controlView(Control.DPAD), MotionEvent.ACTION_DOWN, .5f, .1f)
            assertEquals(GbaKeys.UP, keys)
            touch(host.controlView(Control.FACE), MotionEvent.ACTION_DOWN, .5f, .82f)
            assertEquals(GbaKeys.UP or GbaKeys.B, keys)
            val picture = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            host.draw(Canvas(picture))
            File("build/psp-controls").apply { mkdirs() }.resolve("${w}x$h.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            host.releaseControls()
            assertEquals(0, keys)
        }
        host.close()
        activity.finish()
    }

    @Test fun hiddenControlsHideTheStickToo() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = host(activity)
        host.setTouchControlsHidden(true)
        size(host, 915, 412)
        assertEquals(View.GONE, host.controlView(Control.STICK).visibility)
        host.setTouchControlsHidden(false)
        size(host, 412, 915)
        assertEquals(View.VISIBLE, host.controlView(Control.STICK).visibility)
        host.close()
        activity.finish()
    }

    @Test fun buttonsHaveThePlayStationsNames() {
        assertEquals(listOf("Circle", "Cross", "Triangle", "Square", "L", "R"),
            listOf(GbaKeys.A, GbaKeys.B, GbaKeys.X, GbaKeys.Y, GbaKeys.L, GbaKeys.R).map { KeyNames.gameButton(it, Console.PSP) })
        Console.current = Console.PSP
        val layout = TouchLayout(800f, 360f, 1f)
        assertEquals(listOf("○", "✕", "△", "□"), listOf(layout.a, layout.b, layout.xButton, layout.yButton).map { it.label })
    }
}
