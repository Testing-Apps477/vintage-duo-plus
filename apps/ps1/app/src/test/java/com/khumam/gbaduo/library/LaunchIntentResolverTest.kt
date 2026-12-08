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
            FakeIntent(dataString = "content://com.android.externalstorage.documents/document/primary%3AROMs%2Fgame.iso"),
        )

        assertEquals("content://com.android.externalstorage.documents/document/primary%3AROMs%2Fgame.iso", target?.uriString)
        assertEquals("game.iso", target?.fileName)
    }

    @Test
    fun resolvesFromDataFileUri() {
        val target = LaunchIntentResolver.resolveAccessor(
            FakeIntent(dataString = "file:///sdcard/ROMs/pokemon.chd"),
        )

        assertEquals("file:///sdcard/ROMs/pokemon.chd", target?.uriString)
        assertEquals("pokemon.chd", target?.fileName)
    }

    @Test
    fun resolvesFromRomExtraPath() {
        val target = LaunchIntentResolver.resolveAccessor(
            FakeIntent(extras = mapOf("rom" to "/storage/emulated/0/ROMs/zelda.iso")),
        )

        assertEquals("file:///storage/emulated/0/ROMs/zelda.iso", target?.uriString)
        assertEquals("zelda.iso", target?.fileName)
        assertEquals("/storage/emulated/0/ROMs/zelda.iso", target?.path)
    }

    @Test
    fun resolvesFromUppercaseRomExtra() {
        val target = LaunchIntentResolver.resolveAccessor(
            FakeIntent(extras = mapOf("ROM" to "/sdcard/fusion.chd")),
        )

        assertEquals("file:///sdcard/fusion.chd", target?.uriString)
        assertEquals("fusion.chd", target?.fileName)
    }

    @Test
    fun resolvesFromPathExtra() {
        val target = LaunchIntentResolver.resolveAccessor(
            FakeIntent(extras = mapOf("path" to "/sdcard/game.cue")),
        )

        assertEquals("file:///sdcard/game.cue", target?.uriString)
        assertEquals("game.cue", target?.fileName)
    }

    @Test
    fun resolvesBarePathWithUrlSpecialCharacters() {
        val target = LaunchIntentResolver.resolveAccessor(
            FakeIntent(extras = mapOf("ROM" to "/storage/9C33-6BBD/ROMs/gba/Pokemon #1 100%+.iso")),
        )

        assertEquals("Pokemon #1 100%+.iso", target?.fileName)
        assertEquals("/storage/9C33-6BBD/ROMs/gba/Pokemon #1 100%+.iso", target?.path)
    }

    @Test
    fun fileUriKeepsDecodedPathAndContentUriHasNone() {
        assertEquals(
            "/sdcard/ROMs/a b+c.iso",
            LaunchIntentResolver.resolveAccessor(FakeIntent(dataString = "file:///sdcard/ROMs/a%20b+c.iso"))?.path,
        )
        assertNull(LaunchIntentResolver.resolveAccessor(FakeIntent(dataString = "content://x/doc/game.iso"))?.path)
    }

    @Test
    fun mapsPathsToExternalStorageDocumentIds() {
        assertEquals("primary:ROMs/gba/a.iso", LaunchIntentResolver.documentIdForPath("/storage/emulated/0/ROMs/gba/a.iso"))
        assertEquals("primary:ROMs/a.iso", LaunchIntentResolver.documentIdForPath("/sdcard/ROMs/a.iso"))
        assertEquals("9C33-6BBD:ROMs/gba/a.zip", LaunchIntentResolver.documentIdForPath("/storage/9C33-6BBD/ROMs//gba/a.zip"))
        assertNull(LaunchIntentResolver.documentIdForPath("/data/data/x/a.iso"))
        assertNull(LaunchIntentResolver.documentIdForPath("/storage/9C33-6BBD/../emulated/0/a.iso"))
    }

    @Test
    fun findsTheLibraryFolderHoldingADocument() {
        val trees = listOf("primary:Download", "9C33-6BBD:ROMs/gba")
        assertEquals("9C33-6BBD:ROMs/gba", LaunchIntentResolver.coveringTree("9C33-6BBD:ROMs/gba/sub/a.iso", trees))
        assertNull(LaunchIntentResolver.coveringTree("9C33-6BBD:ROMs/gbaX/a.iso", trees))
        assertEquals("9C33-6BBD:", LaunchIntentResolver.coveringTree("9C33-6BBD:ROMs/a.iso", listOf("9C33-6BBD:")))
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
            assertEquals("/sdcard/A B.chd", LaunchIntentResolver.resolveAccessor(FakeIntent(extras=mapOf(key to "\"/sdcard/A B.chd\"")))?.path)
        }
        assertEquals("content://provider/document/123", LaunchIntentResolver.resolveAccessor(FakeIntent(dataString="content://provider/document/123"))?.uriString)
        assertNull(LaunchIntentResolver.resolveAccessor(FakeIntent(dataString="https://example.org/a.iso")))
        assertNull(LaunchIntentResolver.resolveAccessor(FakeIntent(extras=mapOf("ROM" to "https://example.org/a.iso"))))
    }

    @Test
    fun retainsStrictPathAndGrantBoundaries() {
        assertEquals("primary:Roms/a.iso", LaunchIntentResolver.documentIdForPath("/storage/self/primary/Roms/a.iso"))
        assertNull(LaunchIntentResolver.documentIdForPath("/storage/emulated/10/Roms/a.iso"))
        assertNull(LaunchIntentResolver.coveringTree("primary:ROMs2/a.iso", listOf("primary:ROMs")))
    }
}
