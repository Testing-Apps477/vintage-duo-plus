package com.khumam.gbaduo.cheats

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * One cheat from a loaded .cht file.
 *
 * @param id when it was added, counting up per game: the core runs the cheats that are on
 *   in this order, which is the files' own order, so a master code ("must be on") listed
 *   first in its file still comes before the codes that need it, however the list is sorted.
 */
data class Cheat(
    val id: Long,
    val description: String,
    val code: String,
    val enabled: Boolean = false,
    val favorite: Boolean = false,
)

/**
 * A game's cheats, in the order the player sees them: favourites first, then the rest,
 * each group in the order the player arranged it. Immutable: every change returns a new list.
 */
class CheatList private constructor(val cheats: List<Cheat>, private val nextId: Long) {

    val isEmpty: Boolean get() = cheats.isEmpty()

    operator fun get(id: Long): Cheat? = cheats.firstOrNull { it.id == id }

    /** The codes of the cheats that are on, with their ids, in the order the core runs them. */
    fun active(): List<Cheat> = cheats.filter { it.enabled }.sortedBy { it.id }

    /**
     * Adds [parsed] cheats after the ones already here, leaving out any with the same name
     * and code as one in the list. Returns the new list and how many were added.
     */
    fun addAll(parsed: List<ChtFile.Entry>): Pair<CheatList, Int> {
        val seen = cheats.mapTo(HashSet()) { it.description to normalized(it.code) }
        var id = nextId
        val added = ArrayList<Cheat>()
        for (entry in parsed) {
            if (!seen.add(entry.description to normalized(entry.code))) continue
            added += Cheat(id++, entry.description, entry.code, entry.enabled)
        }
        return CheatList(groupFavorites(cheats + added), id) to added.size
    }

    /**
     * Replaces the whole list with [parsed]: favourites, order and on/off from before are gone.
     * Ids keep counting up, so the core's order stays the file's order.
     */
    fun replaceAll(parsed: List<ChtFile.Entry>): Pair<CheatList, Int> = clear().addAll(parsed)

    /**
     * Adds one cheat typed in by hand, at the end of the list and turned on. Returns the new
     * list and the new cheat's id, or null for the id when the same name and code are already here.
     */
    fun addManual(description: String, code: String): Pair<CheatList, Long?> {
        val (next, added) = addAll(listOf(ChtFile.Entry(description, code, true)))
        return next to (if (added == 1) next.nextId - 1 else null)
    }

    /** Changes a cheat's name and code, keeping its place, star and on/off. */
    fun edit(id: Long, description: String, code: String): CheatList =
        update(id) { it.copy(description = description, code = code) }

    fun toggle(id: Long): CheatList = update(id) { it.copy(enabled = !it.enabled) }

    /**
     * Favouriting moves a cheat to the end of the favourites; taking the star off moves it
     * to the top of the rest, so it stays near where the player was looking.
     */
    fun toggleFavorite(id: Long): CheatList {
        val cheat = this[id] ?: return this
        val others = cheats.filter { it.id != id }
        val changed = cheat.copy(favorite = !cheat.favorite)
        // Between the two groups is both the end of the favourites and the top of the rest.
        return CheatList(others.filter { it.favorite } + changed + others.filter { !it.favorite }, nextId)
    }

    /** Swaps the cheat with its neighbour [delta] (-1 up, +1 down) within its group; no change at a group's edge. */
    fun move(id: Long, delta: Int): CheatList {
        val from = cheats.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in cheats.indices || cheats[to].favorite != cheats[from].favorite) return this
        val list = cheats.toMutableList()
        list[from] = cheats[to]
        list[to] = cheats[from]
        return CheatList(list, nextId)
    }

    fun remove(id: Long): CheatList = CheatList(cheats.filter { it.id != id }, nextId)

    /** Turns every cheat off, keeping the list. */
    fun allOff(): CheatList = CheatList(cheats.map { it.copy(enabled = false) }, nextId)

    fun clear(): CheatList = CheatList(emptyList(), nextId)

    private fun update(id: Long, change: (Cheat) -> Cheat) = CheatList(cheats.map { if (it.id == id) change(it) else it }, nextId)

    fun toJson(): JSONObject = JSONObject()
        .put("version", 1)
        .put("nextId", nextId)
        .put("cheats", JSONArray().apply {
            cheats.forEach {
                put(JSONObject().put("id", it.id).put("desc", it.description).put("code", it.code)
                    .put("enabled", it.enabled).put("favorite", it.favorite))
            }
        })

    companion object {
        val EMPTY = CheatList(emptyList(), 0)

        /** Unreadable or missing JSON is an empty list. */
        fun fromJson(json: JSONObject?): CheatList {
            if (json == null) return EMPTY
            val array = json.optJSONArray("cheats") ?: return EMPTY
            val list = ArrayList<Cheat>()
            val ids = HashSet<Long>()
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val id = o.optLong("id", -1)
                val code = o.optString("code")
                if (id < 0 || code.isBlank() || !ids.add(id)) continue
                list += Cheat(id, o.optString("desc"), code, o.optBoolean("enabled"), o.optBoolean("favorite"))
            }
            val next = maxOf(json.optLong("nextId", 0), (list.maxOfOrNull { it.id } ?: -1) + 1)
            return CheatList(groupFavorites(list), next)
        }

        private fun groupFavorites(list: List<Cheat>) = list.filter { it.favorite } + list.filter { !it.favorite }

        private fun normalized(code: String) = code.uppercase().filter { it.isLetterOrDigit() || it == ':' || it == '-' }
    }
}

/** A game's cheat list, kept in its folder as `cheats.json`. */
class CheatStore(private val file: File) {

    fun load(): CheatList = CheatList.fromJson(runCatching { JSONObject(file.readText()) }.getOrNull())

    fun save(list: CheatList) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(list.toJson().toString())
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    companion object {
        fun forGameDir(dir: File) = CheatStore(File(dir, "cheats.json"))
    }
}
