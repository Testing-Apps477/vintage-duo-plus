package desktop

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Typing into [field] with a controller: a keyboard on the screen. [done] when the text is ready, [close] to only take it away. */
class Typing(private val field: MenuField, val close: () -> Unit, private val done: () -> Unit) {
    var capitals by mutableStateOf(false)
        private set
    var symbols by mutableStateOf(false)
        private set
    /** The key the controller is on. */
    var row by mutableStateOf(1)
        private set
    var column by mutableStateOf(0)
        private set

    val rows: List<List<String>> get() = (if (symbols) SYMBOLS else if (capitals) LETTERS.map { it.uppercase() } else LETTERS).map { line -> line.map { it.toString() } } +
        listOf(listOf(if (symbols) "abc" else "#+=", "Capitals", "Space", "Delete", "Done"))

    fun onPad(new: Int) {
        when {
            new and Pad.UP != 0 -> move(-1)
            new and Pad.DOWN != 0 -> move(1)
            new and Pad.LEFT != 0 -> column = (column - 1).mod(rows[row].size)
            new and Pad.RIGHT != 0 -> column = (column + 1).mod(rows[row].size)
            new and Pad.A != 0 -> press(rows[row][column])
            new and Pad.X != 0 -> press("Delete")
            new and Pad.Y != 0 -> press("Space")
            new and Pad.LEFT_BUTTON != 0 -> press("Capitals")
            new and Pad.RIGHT_BUTTON != 0 -> press("#+=")
            new and Pad.START != 0 -> done()
            new and Pad.B != 0 -> close()
        }
    }

    /** To the key that is above or below, where the rows have different numbers of them. */
    private fun move(by: Int) {
        val place = (column + 0.5f) / rows[row].size
        row = (row + by).mod(rows.size)
        column = (place * rows[row].size).toInt()
    }

    fun press(key: String) {
        when (key) {
            "#+=", "abc" -> symbols = !symbols
            "Capitals" -> { capitals = !capitals; symbols = false }
            "Space" -> field.value += " "
            "Delete" -> field.value = field.value.dropLast(1)
            "Done" -> done()
            else -> field.value += key
        }
    }

    private companion object {
        val LETTERS = listOf("1234567890", "qwertyuiop", "asdfghjkl-", "zxcvbnm_.@")
        val SYMBOLS = listOf("1234567890", "!\"#$%&'()*", "+,-./:;<=>", "?@[\\]^_`{|}~")
    }
}

@Composable
fun KeysOnScreen(typing: Typing) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    typing.rows.forEachIndexed { r, keys ->
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            keys.forEachIndexed { c, key ->
                val on = r == typing.row && c == typing.column
                PixelButton(key, Modifier.weight(1f), if (on || key == "Capitals" && typing.capitals) Look.theme.yellow else Look.theme.whiteSoft,
                    if (key.length > 1) 10.sp else 14.sp, if (on) 4.dp else 2.dp, lightUp = false, side = 2.dp) { typing.press(key) }
            }
        }
    }
    Label("${Pad.short(Pad.A)} types, ${Pad.short(Pad.X)} deletes, ${Pad.short(Pad.Y)} is a space, ${Pad.short(Pad.START)} is done.", size = 11.sp, color = Look.theme.inkSoft)
}
