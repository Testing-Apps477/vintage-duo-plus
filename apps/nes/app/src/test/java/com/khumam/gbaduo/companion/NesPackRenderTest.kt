package com.khumam.gbaduo.companion

import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.platform.graphics.HardwareRendererCompat
import com.khumam.gbaduo.companion.android.AndroidCompanionPlatform
import com.khumam.gbaduo.companion.style.CssParser
import com.khumam.gbaduo.companion.tree.CompanionTree
import com.khumam.gbaduo.companion.ui.CompanionScreen
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Color as ComposeColor

/**
 * Renders every NES pack in `nes-packs/` with each snapshot in its `art/samples/` (captured from the real game
 * by running the pack's main.lua; the snapshot's `ui` entry opens the page) through the real companion UI, and
 * checks that the layout and stylesheet parse and apply without warnings. The pictures go to
 * `build/pack-renders/<pack>-<sample>.png` for a look.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// The Thor's bottom screen as packs are designed for it: 248 x 216 ap at 2.168 px an ap.
@Config(sdk = [34], qualifiers = "w538dp-h468dp-mdpi")
class NesPackRenderTest(private val packName: String, private val sampleName: String) {

    @get:Rule
    val compose = createComposeRule()

    private val output = File("build/pack-renders")

    private fun render(packDir: File, sample: File): Bitmap {
        val manifest = PackManifest.parse(File(packDir, "manifest.json").readText())
        val builtIn = CssParser.parse(File("src/main/assets/${PackStyles.BUILT_IN_ASSET}").readText())
        val styles = PackStyles.forPack(manifest, packDir)
        styles.forEach { assertTrue("${packDir.name} CSS warnings: ${it.warnings}", it.warnings.isEmpty()) }
        val layout = LayoutParser.parseWithWarnings(File(packDir, manifest.layoutFile).readText())
        assertTrue("${packDir.name} layout warnings: ${layout.warnings}", layout.warnings.isEmpty())
        val platform = AndroidCompanionPlatform(packDir, (listOf(builtIn) + styles).flatMap { it.fontFaces })
        // Pictures the script draws ("gfx:" keys) come from the native sandbox, which unit tests don't load.
        val tree = CompanionTree(layout.root, listOf(builtIn), styles) { key -> if (key.startsWith("gfx:")) null else platform.loadImage(key) }
        tree.updateFromScript(JsonTree.parseObject(sample.readText()))   // its `ui` entry opens the page
        compose.setContent {
            Box(Modifier.fillMaxSize().background(ComposeColor.Black)) { CompanionScreen(tree, platform) }
        }
        compose.waitForIdle()
        val style = tree.warnings.filterNot { it.contains("gfx:") }
        assertTrue("${packDir.name}/${sample.name}: style warnings $style", style.isEmpty())
        return capture()
    }

    private fun capture(): Bitmap {
        val node = compose.onRoot().fetchSemanticsNode()
        val view = (node.root as ViewRootForTest).view
        val bounds = node.boundsInRoot
        val rect = Rect(bounds.left.roundToInt(), bounds.top.roundToInt(), bounds.right.roundToInt(), bounds.bottom.roundToInt())
        val location = IntArray(2)
        view.getLocationInWindow(location)
        rect.offset(location[0], location[1])
        var context = view.context
        while (context is ContextWrapper && context !is Activity) context = context.baseContext
        val window = (context as Activity).window
        val bitmap = Bitmap.createBitmap(rect.width(), rect.height(), Bitmap.Config.ARGB_8888)
        val drawingEnabled = HardwareRendererCompat.isDrawingEnabled()
        try {
            HardwareRendererCompat.setDrawingEnabled(true)
            var result = -1
            compose.runOnUiThread { PixelCopy.request(window, rect, bitmap, { result = it }, Handler(Looper.getMainLooper())) }
            compose.waitForIdle()
            assertTrue("PixelCopy failed: $result", result == PixelCopy.SUCCESS)
            return bitmap
        } finally {
            HardwareRendererCompat.setDrawingEnabled(drawingEnabled)
        }
    }

    @Test
    fun sampleRenders() {
        val dir = File(PACKS, packName)
        val bitmap = render(dir, File(dir, "art/samples/$sampleName.json"))
        output.mkdirs()
        File(output, "$packName-$sampleName.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    companion object {
        private val PACKS = File("../nes-packs")

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}/{1}")
        fun samples(): List<Array<Any>> {
            val dirs = PACKS.listFiles { f -> File(f, "manifest.json").isFile }.orEmpty().sortedBy { it.name }
            val out = dirs.flatMap { dir ->
                File(dir, "art/samples").listFiles { f -> f.extension == "json" }.orEmpty().sortedBy { it.name }
                    .map { arrayOf<Any>(dir.name, it.nameWithoutExtension) }
            }
            check(out.isNotEmpty()) { "no samples in ${PACKS.absolutePath}" }
            return out
        }
    }
}
