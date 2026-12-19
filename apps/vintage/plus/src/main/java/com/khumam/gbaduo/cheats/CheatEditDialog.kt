package com.khumam.gbaduo.cheats

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.khumam.gbaduo.library.ui.Fonts
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.library.ui.PixelBoxDrawable

/**
 * Types in a cheat by hand, or changes one already in the list: a name and its code, in the
 * Cheats screen's look. The code can be one line or many (one code per line, or joined with +),
 * the way cheat sites print them.
 */
class CheatEditDialog(
    context: Context,
    private val title: String,
    private val initialName: String = "",
    private val initialCode: String = "",
    /** Called with the name (never blank) and the cleaned code; returns false to keep the dialog open. */
    private val onSave: (name: String, code: String) -> Boolean,
) : Dialog(context) {

    private lateinit var name: EditText
    private lateinit var code: EditText

    private fun dp(v: Float) = Pixel.dp(context, v).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.3f)
            setGravity(Gravity.CENTER)
            setWindowAnimations(0)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        }

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = PixelBoxDrawable(context, Pixel.INK, shadowDp = 5f, borderDp = 3f, border = Pixel.PURPLE_LIGHT, shadowColor = SHADOW)
            val edge = dp(16f)
            setPadding(edge, edge - dp(2f), edge + dp(5f), edge + dp(5f))
        }
        panel.addView(TextView(context).apply {
            text = title.uppercase()
            typeface = Fonts.display(context, bold = true)
            textSize = 15f
            letterSpacing = 0.08f
            setTextColor(Pixel.YELLOW)
        }, wide().apply { bottomMargin = dp(4f) })

        panel.addView(label("Name"), wide().apply { topMargin = dp(6f) })
        name = input(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, lines = 1).apply {
            hint = "Infinite health"
            setText(initialName)
        }
        panel.addView(name, wide().apply { topMargin = dp(4f) })

        panel.addView(label("Code"), wide().apply { topMargin = dp(10f) })
        code = input(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, lines = 4).apply {
            hint = "One code per line"
            typeface = android.graphics.Typeface.MONOSPACE
            setText(initialCode.replace("+", "\n"))
        }
        panel.addView(code, wide().apply { topMargin = dp(4f) })
        panel.addView(TextView(context).apply {
            text = "Paste a code from a cheat site, or type it in. Codes of several lines stay together as one cheat."
            typeface = Fonts.body(context, 500)
            textSize = 11f
            setTextColor(Pixel.ON_INK_SOFT)
        }, wide().apply { topMargin = dp(6f) })

        val buttons = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(button("Cancel") { cancel() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        buttons.addView(button("Save") { save() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(8f) })
        panel.addView(buttons, wide().apply { topMargin = dp(12f) })

        val screen = context.resources.displayMetrics
        val width = minOf(dp(420f), (screen.widthPixels * 0.92f).toInt())
        setContentView(panel, ViewGroup.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT))
        window?.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)

        // A new cheat starts on its name; an edit starts on its code, which is what usually needs fixing.
        val first = if (initialName.isEmpty()) name else code
        first.post {
            first.requestFocus()
            first.setSelection(first.text.length)
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showSoftInput(first, 0)
        }
    }

    private fun save() {
        val cleaned = cleanCode(code.text.toString())
        if (cleaned.isEmpty()) {
            Toast.makeText(context, "Type in a code first.", Toast.LENGTH_SHORT).show()
            code.requestFocus()
            return
        }
        val typedName = name.text.toString().trim().ifEmpty { "Cheat" }
        if (onSave(typedName, cleaned)) dismiss()
    }

    private fun wide() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    private fun label(text: String) = TextView(context).apply {
        this.text = text.uppercase()
        typeface = Fonts.display(context)
        textSize = 11f
        letterSpacing = 0.1f
        setTextColor(Pixel.ON_INK_SOFT)
    }

    private fun input(type: Int, lines: Int) = EditText(context).apply {
        inputType = type
        if (lines == 1) isSingleLine = true else { minLines = lines; maxLines = 8; gravity = Gravity.TOP or Gravity.START }
        typeface = Fonts.body(context, 500)
        textSize = 15f
        setTextColor(Pixel.INK)
        setHintTextColor(Pixel.INK_SOFT)
        background = PixelBoxDrawable(context, Pixel.LAVENDER, shadowDp = 4f, shadowColor = SHADOW, focusedFill = Pixel.WHITE_SOFT)
        setPadding(dp(12f), dp(10f), dp(16f), dp(14f))
    }

    private fun button(label: String, onClick: () -> Unit) = TextView(context).apply {
        text = label
        typeface = Fonts.body(context, 600)
        textSize = 15f
        setTextColor(Pixel.ON_INK)
        gravity = Gravity.CENTER
        background = PixelBoxDrawable(context, Pixel.PURPLE_DARK, shadowDp = 0f, borderDp = 2f, border = Pixel.PURPLE,
            focusedFill = Pixel.YELLOW, focusedBorder = Pixel.PINK)
        setPadding(dp(14f), dp(11f), dp(14f), dp(11f))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
        setOnFocusChangeListener { v, focused -> (v as TextView).setTextColor(if (focused) Pixel.INK else Pixel.ON_INK) }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // A controller's B closes; A presses the focused button (in a text box, the keyboard has it).
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_BUTTON_B -> { cancel(); return true }
                KeyEvent.KEYCODE_BUTTON_A -> if (currentFocus !is EditText) { currentFocus?.performClick(); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        private const val SHADOW = 0x99000000.toInt()

        /**
         * A typed or pasted code as the list keeps it: upper case, blank lines dropped, lines
         * joined with + as RetroArch's files do. Spaces inside a line stay (a GBA code's two halves).
         */
        fun cleanCode(text: String): String = text
            .split('\n', '\r', '+')
            .map { it.trim().replace(Regex("\\s+"), " ").uppercase() }
            .filter { it.isNotEmpty() }
            .joinToString("+")
    }
}
