package com.khumam.gbaduo.library

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LaunchIntentResolverTest {

    private class FakeIntent(
        val dataString: String? = null,
        val extras: Map<String, String> = emptyMap(),
    ) : LaunchIntentResolver.IntentAccessor {
        override fun dataString(): String? = dataString
        override fun extraString(key: String): String? = extras[key]
    }

    @Test
    fun resolvesFromContentUriWithDecodedPath() {
        val target = LaunchIntentResolver.resolveAccessor(
            FakeIntent(dataString = "content://com.android.externalstorage.documents/document/primary%3AROMs%2Fgame.nds"),
        )

        assertEquals("content://com.android.externalstorage.documents/document/primary%3AROMs%2Fgame.nds", target?.uriString)
        assertEquals("game.nds", target?.fileName)
    }

    @Test
    fun resolvesFromDataFileUri() {
        val target = LaunchIntentResolver.resolveAccessor(
            FakeIntent(dataString = "file:///sdcard/ROMs/pokemon.zip"),
        )

        assertEquals("file:///sdcard/ROMs/pokemon.zip", target?.uriString)
        assertEquals("pokemon.zip", target?.fileName)
    }

    @Test
    fun resolvesFromRomExtraPath() {
        val target = LaunchIntentResolver.resolveAccessor(
            FakeIntent(extras = mapOf("rom" to "/storage/emulated/0/ROMs/zelda.nds")),
        )

        assertEquals("file:///storage/emulated/0/ROMs/zelda.nds", target?.uriString)
        assertEquals("zelda.nds", target?.fileName)
        assertEquals("/storage/emulated/0/ROMs/zelda.nds", target?.path)
    }

    @Test
    fun resolvesFromUppercaseRomExtra() {
        val target = LaunchIntentResolver.resolveAccessor(
            FakeIntent(extras = mapOf("ROM" to "/sdcard/fusion.zip")),
        )

        assertEquals("file:///sdcard/fusion.zip", target?.uriString)
        assertEquals("fusion.zip", target?.fileName)
    }

    @Test
    fun resolvesFromPathExtra() {
        val target = LaunchIntentResolver.resolveAccessor(
            FakeIntent(extras = mapOf("path" to "/sdcard/game.NDS")),
        )

        assertEquals("file:///sdcard/game.NDS", target?.uriString)
        assertEquals("game.NDS", target?.fileName)
    }

    @Test
    fun resolvesBarePathWithUrlSpecialCharacters() {
        val target = LaunchIntentResolver.resolveAccessor(
            FakeIntent(extras = mapOf("ROM" to "/storage/9C33-6BBD/ROMs/gba/Pokemon #1 100%+.nds")),
        )

        assertEquals("Pokemon #1 100%+.nds", target?.fileName)
        assertEquals("/storage/9C33-6BBD/ROMs/gba/Pokemon #1 100%+.nds", target?.path)
    }

    @Test
    fun fileUriKeepsDecodedPathAndContentUriHasNone() {
        assertEquals(
            "/sdcard/ROMs/a b+c.nds",
            LaunchIntentResolver.resolveAccessor(FakeIntent(dataString = "file:///sdcard/ROMs/a%20b+c.nds"))?.path,
        )
        assertNull(LaunchIntentResolver.resolveAccessor(FakeIntent(dataString = "content://x/doc/game.nds"))?.path)
    }

    @Test
    fun mapsPathsToExternalStorageDocumentIds() {
        assertEquals("primary:ROMs/gba/a.nds", LaunchIntentResolver.documentIdForPath("/storage/emulated/0/ROMs/gba/a.nds"))
        assertEquals("primary:ROMs/a.nds", LaunchIntentResolver.documentIdForPath("/sdcard/ROMs/a.nds"))
        assertEquals("9C33-6BBD:ROMs/gba/a.zip", LaunchIntentResolver.documentIdForPath("/storage/9C33-6BBD/ROMs//gba/a.zip"))
        assertNull(LaunchIntentResolver.documentIdForPath("/data/data/x/a.nds"))
        assertNull(LaunchIntentResolver.documentIdForPath("/storage/9C33-6BBD/../emulated/0/a.nds"))
    }

    @Test
    fun findsTheLibraryFolderHoldingADocument() {
        val trees = listOf("primary:Download", "9C33-6BBD:ROMs/gba")
        assertEquals("9C33-6BBD:ROMs/gba", LaunchIntentResolver.coveringTree("9C33-6BBD:ROMs/gba/sub/a.nds", trees))
        assertNull(LaunchIntentResolver.coveringTree("9C33-6BBD:ROMs/gbaX/a.nds", trees))
        assertEquals("9C33-6BBD:", LaunchIntentResolver.coveringTree("9C33-6BBD:ROMs/a.nds", listOf("9C33-6BBD:")))
    }

    @Test
    fun rejectsNonRomExtension() {
        val target = LaunchIntentResolver.resolveAccessor(
            FakeIntent(dataString = "file:///sdcard/document.pdf"),
        )

        assertNull(target)
    }

    @Test
    fun rejectsEmptyIntent() {
        assertNull(LaunchIntentResolver.resolve(null as Intent?))
        assertNull(LaunchIntentResolver.resolveAccessor(null))
        assertNull(LaunchIntentResolver.resolveAccessor(FakeIntent()))
    }

    @Test
    fun retainsDevAliasesQuotesAndOpaqueProviderUris() {
        for (key in listOf("rom_uri", "rom_path")) {
            assertEquals("/sdcard/A B.zip", LaunchIntentResolver.resolveAccessor(FakeIntent(extras=mapOf(key to "\"/sdcard/A B.zip\"")))?.path)
        }
        assertEquals("content://provider/document/123", LaunchIntentResolver.resolveAccessor(FakeIntent(dataString="content://provider/document/123"))?.uriString)
        assertNull(LaunchIntentResolver.resolveAccessor(FakeIntent(dataString="https://example.org/a.nds")))
        assertNull(LaunchIntentResolver.resolveAccessor(FakeIntent(extras=mapOf("ROM" to "https://example.org/a.nds"))))
    }

    @Test
    fun retainsStrictPathAndGrantBoundaries() {
        assertEquals("primary:Roms/a.nds", LaunchIntentResolver.documentIdForPath("/storage/self/primary/Roms/a.nds"))
        assertNull(LaunchIntentResolver.documentIdForPath("/storage/emulated/10/Roms/a.nds"))
        assertNull(LaunchIntentResolver.coveringTree("primary:ROMs2/a.nds", listOf("primary:ROMs")))
    }
}
