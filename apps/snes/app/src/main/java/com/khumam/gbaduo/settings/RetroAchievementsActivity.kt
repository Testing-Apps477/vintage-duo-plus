package com.khumam.gbaduo.settings

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.khumam.gbaduo.R
import com.khumam.gbaduo.achievements.AchievementPopupStyle
import com.khumam.gbaduo.achievements.HardcoreMode
import com.khumam.gbaduo.achievements.RetroAchievements
import com.khumam.gbaduo.achievements.UnlockSound
import com.khumam.gbaduo.library.ui.Fonts
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.library.ui.PixelButton
import com.khumam.gbaduo.player.PixelMenuDialog

/**
 * Settings > RetroAchievements: log in with your retroachievements.org username and
 * password (only the returned token is kept), or log out.
 */
class RetroAchievementsActivity : PixelPage() {

    private lateinit var account: LinearLayout
    private lateinit var form: LinearLayout
    private lateinit var playerHud: TextView
    private lateinit var status: TextView
    private lateinit var username: EditText
    private lateinit var password: EditText
    private lateinit var login: PixelButton
    private lateinit var logout: PixelButton

    private lateinit var hardcoreSummary: TextView
    private lateinit var soundSummary: TextView
    private lateinit var soundFileSummary: TextView
    private lateinit var soundReset: View
    private lateinit var volumeSummary: TextView
    private lateinit var popupSizeSummary: TextView
    private lateinit var popupOpacitySummary: TextView

    private val listener: (RetroAchievements.State) -> Unit = { render(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RetroAchievements.init(this)
        page(getString(R.string.ra_title), hints = listOf("▲ ▼" to "Choose", "A" to "Select", "B" to "Back"))
        note(getString(R.string.ra_intro), top = 0)

        // Logged in: who and how many points, and log out.
        account = section()
        playerHud = hud(emptyList())
        account.addView(playerHud, spaced(16, ViewGroup.LayoutParams.WRAP_CONTENT))
        logout = button(getString(R.string.ra_logout), Pixel.CORAL) { RetroAchievements.logout() }
        account.addView(logout, spaced(20, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Logged out: the form. field() adds to [content], so move them into [form] after.
        form = section()
        username = field(getString(R.string.ra_username), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        password = field(getString(R.string.ra_password), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, password = true)
            .apply {
                imeOptions = EditorInfo.IME_ACTION_DONE
                setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_DONE) { submit(); true } else false }
            }
        moveLastViews(count = 4, into = form) // label + field, twice
        login = button(getString(R.string.ra_login), Pixel.YELLOW) { submit() }
        form.addView(login, spaced(20, ViewGroup.LayoutParams.WRAP_CONTENT))

        status = TextView(this).apply {
            typeface = Fonts.body(this@RetroAchievementsActivity, 600)
            textSize = 14f
            setTextColor(Pixel.CORAL)
            visibility = View.GONE
        }
        content.addView(status, spaced(14))

        hardcoreSummary = menuCard(R.drawable.ic_trophy, Pixel.CORAL, getString(R.string.hardcore_title), "") { toggleHardcore() }.second
        renderHardcore()
        note(getString(R.string.hardcore_rules), top = 6)

        soundSummary = menuCard(R.drawable.ic_trophy, Pixel.YELLOW, getString(R.string.unlock_sound_title), "") { toggleSound() }.second
        soundFileSummary = menuCard(R.drawable.ic_folder_open, Pixel.YELLOW, getString(R.string.unlock_sound_file), "") { pickSound() }.second
        soundReset = menuCard(R.drawable.ic_reload, Pixel.CORAL, getString(R.string.unlock_sound_reset), getString(R.string.unlock_sound_reset_summary)) {
            releaseCustomSound()
            UnlockSound.setCustom(this, null, null)
            renderSound()
        }.first
        volumeSummary = menuCard(R.drawable.ic_play, Pixel.YELLOW, getString(R.string.unlock_sound_volume), "") { chooseVolume() }.second
        menuCard(R.drawable.ic_play, Pixel.YELLOW, getString(R.string.unlock_sound_test), getString(R.string.unlock_sound_test_summary)) {
            UnlockSound.play(this)
        }
        renderSound()
        note(getString(R.string.unlock_sound_note), top = 6)

        popupSizeSummary = menuCard(R.drawable.ic_trophy, Pixel.MINT, getString(R.string.popup_size_title), "") { chooseSize() }.second
        popupOpacitySummary = menuCard(R.drawable.ic_trophy, Pixel.MINT, getString(R.string.popup_opacity_title), "") { chooseOpacity() }.second
        renderPopupStyle()
        note(getString(R.string.popup_style_note), top = 6)
        note(getString(R.string.ra_softcore), top = 8)
        note(getString(R.string.ra_privacy), top = 8)

        username.setText(RetroAchievements.storedUsername.orEmpty())
    }

    override fun onStart() {
        super.onStart()
        RetroAchievements.addStateListener(listener)
    }

    override fun onStop() {
        RetroAchievements.removeStateListener(listener)
        super.onStop()
    }

    private fun renderHardcore() {
        hardcoreSummary.text = getString(if (HardcoreMode.enabled(this)) R.string.hardcore_on else R.string.hardcore_off)
    }

    /** Takes effect for the next game started; a game in progress keeps what it began with. */
    private fun toggleHardcore() {
        HardcoreMode.setEnabled(this, !HardcoreMode.enabled(this))
        renderHardcore()
    }

    private fun renderSound() {
        soundSummary.text = getString(if (UnlockSound.enabled(this)) R.string.unlock_sound_on else R.string.unlock_sound_off)
        val custom = UnlockSound.customUri(this)
        soundFileSummary.text = if (custom == null) getString(R.string.unlock_sound_builtin)
            else getString(R.string.unlock_sound_custom, UnlockSound.customName(this) ?: custom.lastPathSegment.orEmpty())
        soundReset.visibility = if (custom == null) View.GONE else View.VISIBLE
        volumeSummary.text = getString(R.string.percent_value, UnlockSound.volume(this))
    }

    private fun renderPopupStyle() {
        popupSizeSummary.text = AchievementPopupStyle.size(this).displayName
        popupOpacitySummary.text = getString(R.string.percent_value, AchievementPopupStyle.opacity(this))
    }

    /** Picking a volume plays the sound at it, so the choice can be heard straight away. */
    private fun chooseVolume() = pick(R.string.unlock_sound_volume, UnlockSound.VOLUMES, UnlockSound.volume(this),
        { getString(R.string.percent_value, it) }) {
        UnlockSound.setVolume(this, it)
        renderSound()
        UnlockSound.play(this)
    }

    private fun chooseSize() = pick(R.string.popup_size_title, AchievementPopupStyle.Size.entries, AchievementPopupStyle.size(this),
        { it.displayName }) {
        AchievementPopupStyle.setSize(this, it)
        renderPopupStyle()
    }

    private fun chooseOpacity() = pick(R.string.popup_opacity_title, AchievementPopupStyle.OPACITIES, AchievementPopupStyle.opacity(this),
        { getString(R.string.percent_value, it) }) {
        AchievementPopupStyle.setOpacity(this, it)
        renderPopupStyle()
    }

    /** The same picker as Settings: the current choice ticked and under the cursor. */
    private fun <T> pick(title: Int, options: List<T>, current: T, name: (T) -> String, onPick: (T) -> Unit) {
        val rows = options.map { option ->
            val label = name(option)
            (if (option == current) getString(R.string.companion_selected, label) else label) to { onPick(option) }
        }
        PixelMenuDialog(this, getString(title), rows, focusIndex = options.indexOf(current).coerceAtLeast(0)).show()
    }

    private fun toggleSound() {
        UnlockSound.setEnabled(this, !UnlockSound.enabled(this))
        renderSound()
    }

    private fun pickSound() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
        }
        runCatching { startActivityForResult(intent, REQUEST_PICK_SOUND) }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_PICK_SOUND || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        // Keep read access across restarts; the old file's grant is no longer needed.
        releaseCustomSound()
        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        UnlockSound.setCustom(this, uri, displayName(uri))
        renderSound()
        UnlockSound.play(this)
    }

    private fun releaseCustomSound() {
        val old = UnlockSound.customUri(this) ?: return
        runCatching { contentResolver.releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    private fun section() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
    }.also { content.addView(it, spaced(0)) }

    private fun moveLastViews(count: Int, into: LinearLayout) {
        val moved = (content.childCount - count until content.childCount).map { content.getChildAt(it) }
        moved.forEach { v -> content.removeView(v); into.addView(v) }
    }

    private fun submit() {
        val user = username.text.toString().trim()
        val pass = password.text.toString()
        if (user.isEmpty() || pass.isEmpty()) return
        password.setText("")
        RetroAchievements.login(user, pass)
    }

    private fun render(state: RetroAchievements.State) {
        val loggedIn = state is RetroAchievements.State.LoggedIn
        account.visibility = if (loggedIn) View.VISIBLE else View.GONE
        form.visibility = if (loggedIn) View.GONE else View.VISIBLE
        if (state is RetroAchievements.State.LoggedIn) {
            playerHud.text = hud(listOf(
                getString(R.string.ra_player_label) to state.displayName,
                getString(R.string.ra_points_label) to state.score.toString().padStart(6, '0'),
            )).text
        }
        status.visibility = View.VISIBLE
        when (state) {
            is RetroAchievements.State.Failed -> {
                status.setTextColor(Pixel.CORAL)
                status.text = getString(R.string.ra_login_failed, state.message)
            }
            RetroAchievements.State.LoggingIn -> {
                status.setTextColor(Pixel.ON_INK_SOFT)
                status.text = getString(R.string.ra_logging_in)
            }
            else -> status.visibility = View.GONE
        }
        login.isEnabled = state != RetroAchievements.State.LoggingIn
        // Not the username field: focusing it would pop the keyboard up on every visit.
        focusFirst(if (loggedIn) logout else login)
    }

    private companion object {
        const val REQUEST_PICK_SOUND = 41
    }
}
