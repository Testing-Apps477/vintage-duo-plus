package com.khumam.gbaduo.update

import com.khumam.gbaduo.library.artwork.Http
import com.khumam.gbaduo.library.artwork.HttpResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ForkUpdatesTest {

    private fun release(tag: String, draft: Boolean = false) = """
        {"tag_name":"$tag","draft":$draft,"prerelease":false,"body":"Build notes",
         "assets":[{"name":"$tag.apk","browser_download_url":"https://x/$tag.apk","size":42}]}
    """.trimIndent()

    private fun list(vararg tags: String) = tags.joinToString(",", "[", "]") { release(it) }

    private fun http(code: Int = 200, body: String = "", fail: Boolean = false) = object : Http {
        override fun get(url: String, headers: Map<String, String>): HttpResponse {
            if (fail) throw IOException("offline")
            return HttpResponse(code, body.toByteArray())
        }
    }

    @Test fun readsBuildNumberFromTag() {
        assertEquals(12, ForkUpdates.buildOf("ss-full-12"))
        assertEquals(104, ForkUpdates.buildOf("snes-ss-full-104"))
        assertNull(ForkUpdates.buildOf("ss-full"))
    }

    @Test fun offersOnlyHigherBuildsOfThisApp() {
        val body = list("nes-ss-full-150", "snes-ss-full-104", "snes-ss-full-107", "snes-ss-full-103")
        val newer = ForkUpdates.check(http(body = body), installed = 104, url = "u", tagPrefix = "snes-ss-full-")
        assertTrue(newer is UpdateCheck.Available)
        assertEquals("107", (newer as UpdateCheck.Available).release.version)
        assertEquals("https://x/snes-ss-full-107.apk", newer.release.apkUrl)
        assertEquals(UpdateCheck.UpToDate, ForkUpdates.check(http(body = body), installed = 107, url = "u", tagPrefix = "snes-ss-full-"))
        assertEquals(UpdateCheck.UpToDate, ForkUpdates.check(http(body = list("nes-ss-full-150")), installed = 1, url = "u", tagPrefix = "snes-ss-full-"))
    }

    @Test fun skipsDrafts() {
        val body = "[" + release("gba-ss-full-120", draft = true) + "," + release("gba-ss-full-110") + "]"
        val newer = ForkUpdates.check(http(body = body), installed = 101, url = "u", tagPrefix = "gba-ss-full-")
        assertEquals("110", (newer as UpdateCheck.Available).release.version)
    }

    @Test fun reportsFailures() {
        assertTrue(ForkUpdates.check(http(fail = true), installed = 1, url = "u", tagPrefix = "p-") is UpdateCheck.Failed)
        assertTrue(ForkUpdates.check(http(code = 403), installed = 1, url = "u", tagPrefix = "p-") is UpdateCheck.Failed)
        assertTrue(ForkUpdates.check(http(body = "{}"), installed = 1, url = "u", tagPrefix = "p-") is UpdateCheck.Failed)
    }
}
