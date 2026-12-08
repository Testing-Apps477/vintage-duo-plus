package com.khumam.gbaduo.cheats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChtFileTest {

    @Test
    fun readsRetroArchCodeCheatsInFileOrder() {
        val result = ChtFile.parse(
            """
            cheats = 3

            cheat0_desc = "(M) Must Be On"
            cheat0_code = "A2B4D1A1+4F2E9E33"
            cheat0_enable = false

            cheat1_desc = "Max "Gold""
            cheat1_code = "82025D84+0063"
            cheat1_enable = true

            cheat2_desc = ""
            cheat2_code = 3202BE1C 00000063
            """.trimIndent(),
        )
        assertEquals(0, result.skipped)
        assertEquals(
            listOf(
                ChtFile.Entry("(M) Must Be On", "A2B4D1A1+4F2E9E33", false),
                ChtFile.Entry("Max \"Gold\"", "82025D84+0063", true),
                ChtFile.Entry("Cheat 3", "3202BE1C 00000063", false),
            ),
            result.entries,
        )
    }

    @Test
    fun ordersByCheatNumberNotLinePosition() {
        val result = ChtFile.parse(
            "cheat10_desc = \"Ten\"\ncheat10_code = \"1\"\ncheat2_desc = \"Two\"\ncheat2_code = \"2\"\r\n",
        )
        assertEquals(listOf("Two", "Ten"), result.entries.map { it.description })
    }

    @Test
    fun countsMemorySearchCheatsAsSkipped() {
        val result = ChtFile.parse(
            """
            cheats = 2
            cheat0_desc = "Lives"
            cheat0_code = ""
            cheat0_handler = "1"
            cheat0_address = "12345"
            cheat0_value = "9"
            cheat1_desc = "Code"
            cheat1_code = "82025D84+0063"
            """.trimIndent(),
        )
        assertEquals(1, result.skipped)
        assertEquals(listOf("Code"), result.entries.map { it.description })
    }

    @Test
    fun notAChtFileIsEmpty() {
        assertTrue(ChtFile.parse("[Section]\nkey=value\n").isEmpty)
        assertTrue(ChtFile.parse("").isEmpty)
    }

    @Test
    fun readCappedRefusesHugeFiles() {
        assertEquals("abc", ChtFile.readCapped("abc".byteInputStream()))
        assertNull(ChtFile.readCapped(ByteArray(ChtFile.MAX_BYTES + 1).inputStream()))
    }
}
