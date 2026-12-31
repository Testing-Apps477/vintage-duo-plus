package com.khumam.gbaduo.transfer

import java.text.DateFormat
import java.util.Date

/** What the player is told and asked about a transfer, the same on every device. [source] and [target] are devices' names. */
object TransferWords {
    const val HOW = "On the other device, open Vintage Duo Plus and pick Transfer saves, in a game's menu or in Settings. Leave that page open. Both devices need to be on the same Wi-Fi."

    private fun time(at: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(at))

    /** "this PC" at the start of a sentence. */
    private fun start(device: String) = if (device.startsWith("this ")) "T" + device.drop(1) else device

    fun has(device: String, saves: SaveSummary): String = "${start(device)}: " + if (saves.isEmpty) "no saves for this game" else listOfNotNull(
        when (saves.states) {
            0 -> "no save states"
            1 -> "1 save state"
            else -> "${saves.states} save states"
        } + if (saves.newestState > 0) ", the newest from ${time(saves.newestState)}" else "",
        if (saves.save > 0) "in-game save from ${time(saves.save)}" else "no in-game save",
    ).joinToString("; ")

    fun nothing(device: String) = "${start(device)} has no saves for this exact game file. Both devices need the same one: another version, region or patch of a game has saves of its own."

    fun warningTitle(target: String) = "Replace the saves on $target?"

    fun warning(source: String, from: SaveSummary, target: String, to: SaveSummary): String =
        (if (to.isEmpty) "${start(target)} has no saves for this game yet, so nothing is lost there."
        else "This permanently deletes every save and save state this game has on $target and puts the ones from $source in their place. It can't be undone.") +
            "\n\n${has(source, from)}\n\n${has(target, to)}"

    const val OLDER_TITLE = "Warning: these saves are older"

    /** The second warning; null when nothing newer would be lost. */
    fun older(source: String, from: SaveSummary, target: String, to: SaveSummary): String? {
        if (to.isEmpty || !from.isOlderThan(to)) return null
        val states = from.newestState > 0 && to.newestState > 0
        val what = if (states) "newest save state" else "newest save"
        val mine = if (states) from.newestState else maxOf(from.newestState, from.save)
        val theirs = if (states) to.newestState else maxOf(to.newestState, to.save)
        return "The $what on $target is from ${time(theirs)}. The one from $source is from ${time(mine)}, which is earlier.\n\nIf you go on, you go back to the older one and lose the newer one for good."
    }

    /** PS1: save states that [device] can't load as it is. [uses]: the emulator the game has there, null when that isn't known. */
    fun otherEmulator(names: Set<String>, uses: String?, device: String): String? {
        val emulators = names.mapNotNull { TransferNames.state(it)?.emulator }.toSet() - TransferNames.MAIN
        if (emulators.isEmpty() || uses in emulators || emulators.size > 1) return null
        val label = if (emulators.single() == TransferNames.PCSX) "PCSX ReARMed" else "SwanStation"
        return "The save states were made with $label: to load them, $device has to use that emulator for this game (PS1 settings in the game's menu)."
    }
}
