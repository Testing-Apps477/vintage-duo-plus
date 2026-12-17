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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Color as ComposeColor

/**
 * The GBA companion packs in `gba-packs/`: each one installs (a valid manifest naming files that exist), says exactly
 * which RAM it may change, and its layout and CSS load without a warning and render its `sample-snapshot.json` (made
 * by the native harness's fake chapter) through the real companion UI at the Thor's bottom-screen size, page by page.
 * The pictures go to `build/gba-pack-screens/` to look at. The scripts themselves are tested against a fake cartridge
 * and RAM by `src/test/native/gba_packs_harness.c`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w538dp-h468dp-mdpi")
class GbaPacksTest {

    @get:Rule
    val compose = createComposeRule()

    private val packs = File("../gba-packs")
    private val output = File("build/gba-pack-screens")
    private val fe7 = "fire-emblem-blazing-blade-companion"

    private fun manifest(id: String): Pair<File, PackManifest> {
        val dir = File(packs, id)
        return dir to PackManifest.parse(File(dir, "manifest.json").readText())
    }

    @Test
    fun everyPackIsListedAndInstallable() {
        val dirs = packs.listFiles { f -> f.isDirectory }!!.map { it.name }.sorted()
        assertEquals(listOf(fe7), dirs)
        for (id in dirs) {
            val (dir, manifest) = manifest(id)
            assertEquals(id, manifest.id)
            assertTrue(PackManifest.isValidId(manifest.id))
            val files = listOfNotNull(manifest.layoutFile, manifest.scriptFile) + manifest.styleFiles
            files.forEach { assertTrue("$id is missing $it", File(dir, it).isFile) }
            assertTrue("$id has no sample snapshot", File(dir, "sample-snapshot.json").isFile)
        }
    }

    @Test
    fun blazingBladeMatchesBothCartridgesAndWritesOnlyUnitsAndConvoy() {
        val (_, manifest) = manifest(fe7)
        assertTrue(manifest.matches("AE7E", 0x2A524221L))
        assertTrue(manifest.matches("AE7Y", 0x9DECC754L))
        assertFalse(manifest.matches("BE8E", 0xA47246AEL))
        assertTrue(manifest.canWriteMemory)
        // The player's unit table (62 x 0x48 bytes) and the 100-slot convoy, as gba_packs_harness.c hands them over.
        assertEquals(listOf(0x0202BD50L..0x0202CEBFL, 0x0203A720L..0x0203A7E7L), manifest.writeRanges)
        assertEquals(0x0202BD50L + 62 * 0x48 - 1, manifest.writeRanges[0].last)
        assertEquals(0x0203A720L + 100 * 2 - 1, manifest.writeRanges[1].last)
    }

    private fun render(id: String, name: String, extra: Map<String, Any?> = emptyMap()) {
        val (dir, manifest) = manifest(id)
        val builtIn = CssParser.parse(File("src/main/assets/${PackStyles.BUILT_IN_ASSET}").readText())
        val styles = PackStyles.forPack(manifest, dir)
        val layout = LayoutParser.parseWithWarnings(File(dir, manifest.layoutFile).readText())
        val warnings = styles.flatMap { it.warnings } + layout.warnings
        if (warnings.isNotEmpty()) {
            output.mkdirs()
            File(output, "$name-warnings.txt").writeText(warnings.joinToString("\n"))
        }
        assertTrue("$id CSS/layout warnings: $warnings", warnings.isEmpty())

        val platform = AndroidCompanionPlatform(dir, (listOf(builtIn) + styles).flatMap { it.fontFaces })
        val tree = CompanionTree(layout.root, listOf(builtIn), styles, platform::loadImage)
        val snapshot = JsonTree.parseObject(File(dir, "sample-snapshot.json").readText())
        tree.update(snapshot)
        if (extra.isNotEmpty()) tree.updateFromScript(snapshot + extra)
        compose.setContent {
            Box(Modifier.fillMaxSize().background(ComposeColor.Black)) { CompanionScreen(tree, platform) }
        }
        compose.waitForIdle()
        if (tree.warnings.isNotEmpty()) {
            output.mkdirs()
            File(output, "$name-style-warnings.txt").writeText(tree.warnings.joinToString("\n"))
        }
        assertTrue("$id style warnings: ${tree.warnings}", tree.warnings.isEmpty())
        val bitmap = capture()
        output.mkdirs()
        File(output, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun page(name: String, page: String, more: Map<String, Any?> = emptyMap()) =
        render(fe7, name, more + mapOf("ui" to mapOf("navigate" to page), "nav_" + (if (page in listOf("items", "weapons")) "unit" else page) to true))

    @Test
    fun blazingBladeUnit() = page("fe7-unit", "unit")

    @Test
    fun blazingBladeItems() = page("fe7-items", "items")

    @Test
    fun blazingBladeWeaponsAndSupports() = page("fe7-weapons", "weapons")

    @Test
    fun blazingBladeMap() = page("fe7-map", "map")

    @Test
    fun blazingBladeMovePreview() = page("fe7-move-preview", "map",
        mapOf("mv" to mapOf("on" to true, "hot" to true, "safe" to false, "text" to "Eliwood: 2 enemies can attack this tile")))

    @Test
    fun blazingBladeUnits() = page("fe7-units", "units")

    @Test
    fun blazingBladeSupply() = page("fe7-supply", "supply")

    @Test
    fun blazingBladeStatus() = page("fe7-status", "status")

    @Test
    fun blazingBladeSettings() = page("fe7-settings", "settings")

    @Test
    fun blazingBladeEnemyOnUnit() = page("fe7-enemy-on-unit", "unit",
        mapOf("ud" to mapOf("text" to "Enemy", "hot" to true, "safe" to false), "isFoe" to true, "isArmy" to false,
            "fs" to mapOf("side" to "Enemy", "weapon" to "Iron Axe", "drop" to "Drops Door Key when defeated", "hasDrop" to true,
                "reach" to "Can reach Eliwood")))

    @Test
    fun blazingBladeChapterNotes() = page("fe7-chapter-notes", "status")

    /** As [PackScreenshotTest]: PixelCopy of the root, drawn synchronously by Robolectric. */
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
            compose.runOnUiThread {
                PixelCopy.request(window, rect, bitmap, { result = it }, Handler(Looper.getMainLooper()))
            }
            compose.waitForIdle()
            assertTrue("PixelCopy failed: $result", result == PixelCopy.SUCCESS)
            return bitmap
        } finally {
            HardwareRendererCompat.setDrawingEnabled(drawingEnabled)
        }
    }
}
