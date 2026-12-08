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
 * The SNES companion packs in `snes-packs/`: each one installs (a valid manifest naming files that exist), matches
 * only the ROMs it lists by checksum (SNES ROMs have no game code, the app reports ""), and its layout and CSS load
 * without a warning and render its `sample-snapshot.json` through the real companion UI at the Thor's bottom-screen
 * size. The pictures go to `build/snes-pack-screens/` to look at. The scripts themselves are tested against fake
 * SNES memory by `src/test/native/snes_packs_harness.c`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w538dp-h468dp-mdpi")
class SnesPacksTest {

    @get:Rule
    val compose = createComposeRule()

    private val packs = File("../snes-packs")
    private val output = File("build/snes-pack-screens")

    private val expected = mapOf(
        "secret-of-mana-companion" to listOf(0xD0176B24L, 0x89990EF7L),
        "super-metroid-companion" to listOf(0xD63ED5F8L, 0x45913E52L),
        "donkey-kong-country-2-companion" to listOf(0x006364DBL, 0x4E2D90F4L, 0x46272B03L, 0x24AAE139L),
    )

    /** Packs that may change the game (gear swaps, the action grid), with the player's permission. */
    private val writers = setOf("secret-of-mana-companion")

    private fun manifest(id: String): Pair<File, PackManifest> {
        val dir = File(packs, id)
        return dir to PackManifest.parse(File(dir, "manifest.json").readText())
    }

    @Test
    fun everyPackIsListedAndInstallable() {
        val dirs = packs.listFiles { f -> f.isDirectory }!!.map { it.name }.sorted()
        assertEquals(expected.keys.sorted(), dirs)
        for (id in dirs) {
            val (dir, manifest) = manifest(id)
            assertEquals(id, manifest.id)
            assertTrue(PackManifest.isValidId(manifest.id))
            if (id in writers) {
                // Changes the game only at the addresses it declares, all in work RAM.
                assertTrue("$id asks to change the game", manifest.canWriteMemory)
                assertTrue("$id declares what it writes", manifest.writeRanges.isNotEmpty())
                manifest.writeRanges.forEach { assertTrue("$id writes outside work RAM: $it", it.first >= 0x7E0000L && it.last <= 0x7FFFFFL) }
            } else {
                assertFalse("$id must only read the game", manifest.canWriteMemory)
            }
            val files = listOfNotNull(manifest.layoutFile, manifest.scriptFile) + manifest.styleFiles
            files.forEach { assertTrue("$id is missing $it", File(dir, it).isFile) }
            assertTrue("$id has no sample snapshot", File(dir, "sample-snapshot.json").isFile)
        }
    }

    @Test
    fun packsMatchTheirRomsByChecksumOnly() {
        for ((id, crcs) in expected) {
            val (_, manifest) = manifest(id)
            assertTrue("$id names no game code", manifest.gameCodes.isEmpty())
            assertEquals(crcs, manifest.crc32s)
            crcs.forEach { assertTrue("$id should match %08X".format(it), manifest.matches("", it)) }
            assertFalse("$id matched another ROM", manifest.matches("", 0x12345678L))
            // Another pack's ROM isn't this pack's.
            expected.filterKeys { it != id }.values.flatten().forEach { assertFalse(manifest.matches("", it)) }
        }
    }

    private fun render(id: String, name: String, extra: Map<String, Any?> = emptyMap()) {
        val (dir, manifest) = manifest(id)
        val builtIn = CssParser.parse(File("src/main/assets/${PackStyles.BUILT_IN_ASSET}").readText())
        val styles = PackStyles.forPack(manifest, dir)
        val layout = LayoutParser.parseWithWarnings(File(dir, manifest.layoutFile).readText())
        val warnings = styles.flatMap { it.warnings } + layout.warnings
        if (warnings.isNotEmpty()) {
            // CI shows only the assertion's line: keep the list beside the pictures (the uploaded artifact).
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

    @Test
    fun secretOfManaParty() = render("secret-of-mana-companion", "secret-of-mana-party")

    @Test
    fun secretOfManaHeroPage() =
        render("secret-of-mana-companion", "secret-of-mana-hero", mapOf("ui" to mapOf("navigate" to "hero")))

    @Test
    fun secretOfManaEquip() = page("secret-of-mana-companion", "secret-of-mana-equip", "equip")

    @Test
    fun secretOfManaGear() = page("secret-of-mana-companion", "secret-of-mana-gear", "gear")

    @Test
    fun secretOfManaWeapons() = page("secret-of-mana-companion", "secret-of-mana-weapons", "weapons")

    @Test
    fun secretOfManaItems() = page("secret-of-mana-companion", "secret-of-mana-items", "items")

    @Test
    fun superMetroidMap() = render("super-metroid-companion", "super-metroid-map")

    @Test
    fun superMetroidStatus() = page("super-metroid-companion", "super-metroid-status", "status")

    @Test
    fun superMetroidSectors() = page("super-metroid-companion", "super-metroid-sectors", "sectors")

    @Test
    fun superMetroidLog() = page("super-metroid-companion", "super-metroid-log", "log")

    private fun page(id: String, name: String, page: String) = render(id, name, mapOf("ui" to mapOf("navigate" to page)))

    @Test
    fun donkeyKongCountry2() = render("donkey-kong-country-2-companion", "donkey-kong-country-2")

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
