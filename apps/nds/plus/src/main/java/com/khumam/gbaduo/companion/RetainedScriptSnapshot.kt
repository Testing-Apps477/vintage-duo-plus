package com.khumam.gbaduo.companion

/** Keep a complete view across failed Lua ticks; never replay one-shot UI actions. */
internal class RetainedScriptSnapshot {
    private var valid: Map<String, Any?>? = null

    @Synchronized fun clear() { valid = null }

    @Synchronized fun accept(next: Map<String, Any?>): Map<String, Any?> {
        if (next["_scriptError"] == null) {
            valid = next - "ui"
            return next
        }
        val previous = valid ?: return next + ("_scriptStale" to true)
        return previous + next.filterKeys { it in LIVE_CONTROLS } + mapOf(
            "_frameCounter" to next["_frameCounter"],
            "_scriptError" to next["_scriptError"],
            "_scriptStale" to true,
            "_scriptDataFrame" to previous["_frameCounter"],
        )
    }

    private companion object {
        /** Built-in controls the app owns: they follow the live state even while the script's data is stale. */
        val LIVE_CONTROLS = setOf("_wide", "_wideMode", "_wideLabel", "_ambient", "_ambientLabel", "_writePerm", "_writePermLabel")
    }
}
