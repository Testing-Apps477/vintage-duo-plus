package com.khumam.gbaduo.cheats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class RetroArchCheatsTest {

    private val files = listOf(
        "Pokemon - Emerald Version (USA, Europe) (Code Breaker).cht",
        "Pokemon - Emerald Version (USA, Europe) (GameShark).cht",
        "Pokemon - Ruby Version (USA, Europe) (Code Breaker).cht",
        "Pokemon - FireRed Version (USA) (Code Breaker).cht",
        "Legend of Zelda, The - The Minish Cap (USA) (Action Replay).cht",
        "Legend of Zelda, The - A Link to the Past & Four Swords (USA).cht",
        "Mario & Luigi - Superstar Saga (USA).cht",
        "Advance Wars (USA).cht",
        "Advance Wars 2 - Black Hole Rising (USA).cht",
        "007 - Everything or Nothing (USA).cht",
    )

    @Test
    fun noIntroFileNameFindsItsCheatFilesFirst() {
        val best = RetroArchCheatMatch.best(files, listOf("Pokemon - Emerald Version (USA, Europe).gba", "POKEMON EMER"))
        assertEquals(
            listOf(
                "Pokemon - Emerald Version (USA, Europe) (Code Breaker).cht",
                "Pokemon - Emerald Version (USA, Europe) (GameShark).cht",
            ),
            best,
        )
    }

    @Test
    fun cutShortHeaderTitleStillFindsTheGame() {
        val best = RetroArchCheatMatch.best(files, listOf("", "POKEMON EMER"))
        assertEquals("Pokemon - Emerald Version (USA, Europe) (Code Breaker).cht", best.first())
        assertTrue(best.none { "Ruby" in it })
    }

    @Test
    fun loosePlayerFileNamesMatch() {
        assertEquals(
            "Mario & Luigi - Superstar Saga (USA).cht",
            RetroArchCheatMatch.best(files, listOf("mario_and_luigi_superstar_saga.gba", "MARIO&LUIGIU")).first(),
        )
        assertEquals(
            "Legend of Zelda, The - The Minish Cap (USA) (Action Replay).cht",
            RetroArchCheatMatch.best(files, listOf("Legend of Zelda, The - The Minish Cap (Europe) (En,Fr,De,Es,It).gba", "GBAZELDA MC")).first(),
        )
    }

    @Test
    fun sequelRanksBelowTheExactGame() {
        val best = RetroArchCheatMatch.best(files, listOf("Advance Wars (USA).gba", ""))
        assertEquals("Advance Wars (USA).cht", best.first())
    }

    @Test
    fun unrelatedGameFindsNothing() {
        assertTrue(RetroArchCheatMatch.best(files, listOf("Golden Sun (USA).gba", "Golden_Sun_A")).isEmpty())
        assertTrue(RetroArchCheatMatch.best(files, listOf("", "  ")).isEmpty())
    }

    @Test
    fun lettersAndLabels() {
        assertEquals('P', RetroArchCheatMatch.letter("pokemon.cht"))
        assertEquals('#', RetroArchCheatMatch.letter("007 - Everything or Nothing (USA).cht"))
        assertEquals("Advance Wars (USA)", RetroArchCheatMatch.label("Advance Wars (USA).cht"))
    }

    @Test
    fun rawUrlEscapesEachPathPart() {
        assertEquals(
            "https://raw.githubusercontent.com/libretro/libretro-database/master/cht/Nintendo%20-%20Game%20Boy%20Advance/Mario%20&%20Luigi%20-%20Superstar%20Saga%20(USA).cht",
            RetroArchCheats.rawUrl("Nintendo - Game Boy Advance", "Mario & Luigi - Superstar Saga (USA).cht"),
        )
    }

    private val contents = """[{"name":"Nintendo - Game Boy","type":"dir","sha":"aaa"},{"name":"Nintendo - Game Boy Advance","type":"dir","sha":"bbb"},{"name":"README.md","type":"file","sha":"ccc"}]"""
    private val tree = """{"sha":"bbb","tree":[{"path":"b game.cht","type":"blob"},{"path":"A game.cht","type":"blob"},{"path":"notes.txt","type":"blob"},{"path":"sub","type":"tree"}],"truncated":false}"""

    @Test
    fun listsThePlatformFolderAndCachesIt() {
        val dir = Files.createTempDirectory("ra-cheats").toFile()
        val asked = ArrayList<String>()
        val db = RetroArchCheats("Nintendo - Game Boy Advance", "GBA", dir, http = { url ->
            asked += url
            when {
                url.endsWith("/contents/cht?ref=master") -> contents
                url.endsWith("/git/trees/bbb") -> tree
                else -> throw IOException("unexpected $url")
            }
        })
        assertEquals(listOf("A game.cht", "b game.cht"), db.list())
        assertEquals(2, asked.size)
        // Fresh cache: no more requests.
        assertEquals(listOf("A game.cht", "b game.cht"), db.list())
        assertEquals(2, asked.size)
    }

    @Test
    fun staleCacheIsUsedWhenOffline() {
        val dir = Files.createTempDirectory("ra-cheats").toFile()
        var time = 0L
        var online = true
        val http: (String) -> String = { url ->
            if (!online) throw IOException("offline")
            if (url.contains("/contents/")) contents else tree
        }
        RetroArchCheats("Nintendo - Game Boy Advance", "GBA", dir, http = http, now = { time }).list()
        File(dir.listFiles()!!.single().path).setLastModified(0L)
        time = 30L * 24 * 60 * 60 * 1000
        online = false
        assertEquals(listOf("A game.cht", "b game.cht"), RetroArchCheats("Nintendo - Game Boy Advance", "GBA", dir, http = http, now = { time }).list())
    }

    @Test(expected = IOException::class)
    fun missingFolderIsAnError() {
        RetroArchCheats("Nintendo - Virtual Boy", "VB", Files.createTempDirectory("ra-cheats").toFile(), http = { contents }).list()
    }
}
