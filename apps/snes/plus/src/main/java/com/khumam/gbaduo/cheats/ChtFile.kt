package com.khumam.gbaduo.cheats

/**
 * Reads RetroArch's .cht cheat files:
 *
 * ```
 * cheats = 2
 * cheat0_desc = "Infinite Health"
 * cheat0_code = "82025D84+0063"
 * cheat0_enable = false
 * ```
 *
 * Only code cheats are read. RetroArch's own memory-search cheats (an address and a value
 * instead of a code) need RetroArch's cheat engine, so they are counted in [Result.skipped].
 */
object ChtFile {

    data class Entry(val description: String, val code: String, val enabled: Boolean)

    data class Result(val entries: List<Entry>, val skipped: Int) {
        /** No cheat of either kind: probably not a .cht file at all. */
        val isEmpty: Boolean get() = entries.isEmpty() && skipped == 0
    }

    private val KEY = Regex("""^cheat(\d+)_([a-z_]+)$""")

    /** At most this many cheats are read from one file. */
    const val MAX_CHEATS = 2000

    fun parse(text: String): Result {
        val fields = sortedMapOf<Int, MutableMap<String, String>>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val key = line.substring(0, eq).trim()
            val match = KEY.matchEntire(key) ?: continue
            val index = match.groupValues[1].toIntOrNull() ?: continue
            if (index >= MAX_CHEATS) continue
            fields.getOrPut(index) { HashMap() }[match.groupValues[2]] = value(line.substring(eq + 1))
        }
        val entries = ArrayList<Entry>()
        var skipped = 0
        for ((index, f) in fields) {
            val code = f["code"].orEmpty().trim()
            if (code.isEmpty()) {
                if (f.containsKey("address") || f.containsKey("handler") || f.containsKey("desc")) skipped++
                continue
            }
            val description = f["desc"].orEmpty().trim().ifEmpty { "Cheat ${index + 1}" }
            entries += Entry(description, code, f["enable"].equals("true", ignoreCase = true))
        }
        return Result(entries, skipped)
    }

    /** Biggest .cht file read; RetroArch's largest are well under 1 MB. */
    const val MAX_BYTES = 4 * 1024 * 1024

    /** The file's text, or null when it is bigger than [MAX_BYTES]. */
    fun readCapped(input: java.io.InputStream): String? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (out.size() + n > MAX_BYTES) return null
            out.write(buffer, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    /** `"quoted"` or bare; RetroArch writes no escapes inside the quotes. */
    private fun value(raw: String): String {
        val v = raw.trim()
        if (v.length >= 2 && v.startsWith('"')) {
            val end = v.lastIndexOf('"')
            return if (end > 0) v.substring(1, end) else v.substring(1)
        }
        return v
    }
}
