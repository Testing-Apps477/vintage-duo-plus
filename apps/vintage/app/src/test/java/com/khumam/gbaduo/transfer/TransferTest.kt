package com.khumam.gbaduo.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress

class TransferTest {
    @get:Rule val tmp = TemporaryFolder()

    private val game = TransferGame("gba", 0xFFFF0001L, "Some Game", "ABCD")
    private val old = 1_700_000_000_000L
    private val new = 1_700_000_900_000L

    private fun File.put(path: String, text: String, time: Long = old) = File(this, path).apply { parentFile!!.mkdirs(); writeText(text); setLastModified(time) }
    /** Everything in the folder, by path. */
    private fun File.all() = walkTopDown().filter { it.isFile }.associate { it.relativeTo(this).invariantSeparatorsPath to it.readText() }

    private fun phone(psx: Boolean = false) = SaveFiles(tmp.newFolder(), PhoneLayout(psx))
    private fun pc(psx: Boolean = false) = SaveFiles(tmp.newFolder(), DesktopLayout(psx))
    private fun sent(from: SaveFiles) = ByteArrayOutputStream().also { from.write(it) }.toByteArray()
    private fun SaveFiles.take(bytes: ByteArray) = replace(receive(ByteArrayInputStream(bytes)))

    @Test fun phoneToPcReplacesEverythingAndKeepsTheRest() {
        val from = phone().apply {
            folder.put("game.sav", "phone save", new)
            folder.put("states/slot3.ss", "three", new); folder.put("states/slot3.ss.png", "picture"); folder.put("states/slot3.ss.ra", "progress")
            folder.put("states/slot0.ss", "touch"); folder.put("states/auto.ss", "auto"); folder.put("states/before-pack-write.ss", "before")
            folder.put("states/undo-save.ss", "undo"); folder.put("settings.json", "phone's")
        }
        val to = pc().apply {
            folder.put("game.sav", "pc save"); folder.put("state-3.state", "pc three"); folder.put("state-7.state", "pc seven"); folder.put("state-7.state.png", "p")
            folder.put("settings.json", "pc's"); folder.put("cheats.json", "pc's")
        }
        to.take(sent(from))
        assertEquals(mapOf("game.sav" to "phone save", "state-3.state" to "three", "state-3.state.png" to "picture", "state-3.state.ra" to "progress",
            "state-0.state" to "touch", "state-auto.state" to "auto", "state-before-pack.state" to "before",
            "settings.json" to "pc's", "cheats.json" to "pc's"), to.folder.all())
        assertEquals(new, File(to.folder, "state-3.state").lastModified())
        // And back again, onto a phone without the game.
        val back = phone()
        back.take(sent(to))
        assertEquals(from.folder.all() - "states/undo-save.ss" - "settings.json", back.folder.all())
    }

    @Test fun ps1StatesStayWithTheirEmulator() {
        val from = phone(psx = true).apply { folder.put("states/slot1.ss", "pcsx"); folder.put("states-swanstation/slot1.ss", "swan") }
        val to = pc(psx = true)
        to.take(sent(from))
        assertEquals(mapOf("state-1-pcsx.state" to "pcsx", "state-1.state" to "swan"), to.folder.all())
        val back = phone(psx = true)
        back.take(sent(to))
        assertEquals(from.folder.all(), back.folder.all())
    }

    @Test fun aBrokenTransferChangesNothing() {
        val bytes = sent(phone().apply { folder.put("game.sav", "x".repeat(5_000)); folder.put("states/slot1.ss", "one") })
        val to = pc().apply { folder.put("game.sav", "mine"); folder.put("state-2.state", "two") }
        val before = to.folder.all()
        for (cut in listOf(0, 1, 10, bytes.size / 2, bytes.size - 9)) {
            try { to.receive(ByteArrayInputStream(bytes.copyOf(cut))); fail("$cut") } catch (e: IOException) { }
            assertEquals(before, to.folder.all())
        }
        try { to.receive(ByteArrayInputStream(sent(phone()))); fail("empty") } catch (e: IOException) { }
        assertEquals(before, to.folder.all())
    }

    /** The sender keeps the connection open for the answer: a read past the end would wait for good. */
    @Test fun readsNothingPastTheEnd() {
        val from = phone().apply { folder.put("game.sav", "save"); File(folder, "states").mkdirs(); File(folder, "states/slot1.ss").writeBytes(kotlin.random.Random(1).nextBytes(200_000)) }
        val bytes = sent(from)
        for (atOnce in listOf(1, 1000, Int.MAX_VALUE)) {
            var at = 0
            pc().receive(object : java.io.InputStream() {
                override fun available() = bytes.size - at
                override fun read(): Int { check(at < bytes.size) { "read past the end" }; return bytes[at++].toInt() and 0xff }
                override fun read(to: ByteArray, off: Int, len: Int): Int {
                    check(at < bytes.size) { "read past the end" }
                    val n = minOf(len, atOnce, bytes.size - at)
                    bytes.copyInto(to, off, at, at + n); at += n
                    return n
                }
            })
            assertEquals(bytes.size, at)
        }
    }

    @Test fun namesCantLeaveTheFolder() {
        for (name in listOf("../save", "state/main/../../x", "state/main/1/2", "state/main/undo-save", "settings.json", "state/main/1.exe", "state/other/1", "")) {
            assertNull(name, TransferNames.state(name))
            assertNull(name, PhoneLayout(false).path(name)); assertNull(name, DesktopLayout(false).path(name))
        }
    }

    @Test fun aReplacementCutOffHalfWayIsUndone() {
        val files = pc()
        val folder = files.folder
        // While the old ones were being moved away.
        folder.put("state-2.state", "two"); folder.put("transfer-old/game.sav", "mine"); folder.put("transfer-new/game.sav", "theirs")
        files.recover()
        assertEquals(mapOf("game.sav" to "mine", "state-2.state" to "two"), folder.all())
        // While the new ones were being moved in.
        folder.put("transfer-old/game.sav", "mine"); folder.put("transfer-old/state-2.state", "two"); folder.put("transfer-old/all", "")
        File(folder, "state-2.state").delete()
        folder.put("game.sav", "theirs"); folder.put("state-9.state", "theirs"); folder.put("transfer-new/state-8.state", "theirs")
        files.recover()
        assertEquals(mapOf("game.sav" to "mine", "state-2.state" to "two"), folder.all())
        // Once they were all in.
        folder.put("transfer-done/game.sav", "older"); folder.put("transfer-done/all", "")
        files.recover()
        assertEquals(mapOf("game.sav" to "mine", "state-2.state" to "two"), folder.all())
    }

    @Test fun aPspGameWithoutASaveLeavesNoneBehind() {
        val to = phone().apply { folder.put("game.sav", "zip"); folder.put("memstick/PSP/SAVEDATA/X/DATA", "old"); folder.put("memstick-saved.txt", "mark") }
        to.take(sent(pc().apply { folder.put("state-1.state", "one") }))
        assertEquals(mapOf("states/slot1.ss" to "one"), to.folder.all())
    }

    @Test fun olderIsToldByTheNewestState() {
        fun has(state: Long, save: Long) = SaveSummary(if (state > 0) 1 else 0, state, save, 10)
        assertTrue(has(old, new).isOlderThan(has(new, old)))
        assertFalse(has(new, old).isOlderThan(has(old, new)))
        assertFalse(has(new, new).isOlderThan(has(new + 2_000, new)))
        // One of them has no states.
        assertTrue(has(0, old).isOlderThan(has(new, 0)))
        assertFalse(has(new, 0).isOlderThan(has(0, old)))
        assertNull(TransferWords.older("a", has(old, 0), "b", SaveSummary(0, 0, 0, 0)))
        assertNotNull(TransferWords.older("a", has(old, 0), "b", has(new, 0)))
        assertEquals(new, phone().apply { folder.put("states/slot1.ss", "1", old); folder.put("states/auto.ss", "a", new); folder.put("states/before-pack-write.ss", "b", new + 100_000) }.summary().newestState)
    }

    /** A phone that waits. */
    private inner class Phone(val files: SaveFiles, var allows: Boolean = true) : TransferHost.Saves {
        val known = mutableSetOf<String>()
        var asked = 0
        override fun knows(keyHash: String) = keyHash in known
        override fun allow(deviceName: String, keyHash: String): Boolean { asked++; if (allows) known += keyHash; return allows }
        override fun prepare(game: TransferGame) = files
        override fun replace(game: TransferGame, files: SaveFiles, received: SaveFiles.Incoming) = files.replace(received)
        override fun says(text: String) = Unit
    }

    @Test fun overTheNetworkBothWays() {
        val phone = Phone(phone().apply { folder.put("game.sav", "phone", new); folder.put("states/slot1.ss", "p".repeat(3_000_000), new) }, allows = false)
        val host = TransferHost("Tablet", phone)
        host.start()
        try {
            val to = InetSocketAddress("127.0.0.1", host.address()?.substringAfter(':', "")?.toIntOrNull() ?: TransferWire.PORT)
            val client = TransferClient("PC", "a key")
            val pc = pc().apply { folder.put("game.sav", "pc", old); folder.put("state-5.state", "five", old) }
            // Not allowed: nothing is told or changed.
            try { client.info(to, game); fail() } catch (e: TransferProblem) { assertEquals("Tablet didn't allow it.", e.message) }
            try { client.put(to, game, pc); fail() } catch (e: TransferProblem) { }
            assertEquals("phone", File(phone.files.folder, "game.sav").readText())
            // Allowed once, and known from then on.
            phone.allows = true
            phone.asked = 0
            val info = client.info(to, game)
            assertEquals("Tablet", info.name)
            assertEquals(phone.files.summary(), info.has)
            pc.replace(client.get(to, game, pc))
            assertEquals(setOf("game.sav", "state-1.state"), pc.folder.all().keys)
            assertEquals("phone", File(pc.folder, "game.sav").readText())
            pc.folder.put("state-2.state", "played on", new + 60_000)
            client.put(to, game, pc)
            assertEquals(setOf("game.sav", "states/slot1.ss", "states/slot2.ss"), phone.files.folder.all().keys)
            assertEquals(1, phone.asked)
        } finally { host.close() }
        try { TransferClient("PC", "a key").info(InetSocketAddress("127.0.0.1", TransferWire.PORT), game); fail() } catch (e: TransferProblem) { }
    }

    @Test fun addresses() {
        assertEquals(TransferWire.PORT, TransferClient.address(" 192.168.1.20 ")!!.port)
        assertEquals(5000, TransferClient.address("192.168.1.20:5000")!!.port)
        for (bad in listOf("", "tablet", "300.1.1.1", "1.2.3", "1.2.3.4:99999")) assertNull(bad, TransferClient.address(bad))
    }
}
