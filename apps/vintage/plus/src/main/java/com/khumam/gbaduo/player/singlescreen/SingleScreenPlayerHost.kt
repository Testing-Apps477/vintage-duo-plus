package com.khumam.gbaduo.player.singlescreen

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Canvas
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.ProgressBar
import com.khumam.gbaduo.R
import com.khumam.gbaduo.emu.AspectRatio
import com.khumam.gbaduo.companion.CompanionController
import com.khumam.gbaduo.companion.android.ComposeHostOwner
import com.khumam.gbaduo.companion.android.companionView
import com.khumam.gbaduo.player.singlescreen.SingleScreenLayout.Control
import com.khumam.gbaduo.player.singlescreen.SingleScreenLayout.ScreenMode
import kotlin.math.roundToInt

/**
 * One Activity, one core and one live companion; resizing never reparents the GL surface.
 *
 * A DS game: the game frame always shows the main DS screen ([gameSurface]); the second frame shows either
 * the other DS screen ([secondSurface]) or the companion pack, and Swap flips between them (with no pack it
 * swaps which DS screen is the main one). With the companion up, [pipSurface] can show the other DS screen
 * small in a corner of the game frame.
 */
internal class SingleScreenPlayerHost(
    context: Context,
    gameSurface: View,
    private val onKeys: (Int) -> Unit,
    onMenu: () -> Unit,
    onQuickSave: () -> Unit = {},
    onQuickLoad: () -> Unit = {},
    private val onFastForward: (Boolean) -> Unit = {},
    private val secondSurface: View? = null,
    private val pipSurface: View? = null,
    /** Swap with no companion pack: the main DS screen changes (top to bottom and back). */
    private val onSwapMainScreen: () -> Unit = {},
    /** N64: the footer's Smooth button (Select's place) turns frame smoothing on and off. */
    onSmoothing: () -> Unit = {},
) : ViewGroup(context) {
    private val gameFrame = FrameLayout(context)
    private val companionFrame = FrameLayout(context)
    /** The companion pack's view inside [companionFrame], once it is attached. */
    private var companionContent: View? = null
    private val owner = ComposeHostOwner()
    private var skin = SingleScreenSkin(resources.displayMetrics.density)
    private val themePreferences = context.getSharedPreferences("single_screen_theme", Context.MODE_PRIVATE)
    internal var darkTheme = themePreferences.getBoolean("dark", false)
        private set
    private val displayPreferences = context.getSharedPreferences("single_screen_display", Context.MODE_PRIVATE)
    internal var screenMode = ScreenMode.entries.firstOrNull { it.name == displayPreferences.getString("screen_mode", null) }
        ?: if (displayPreferences.getBoolean("swapped", false)) ScreenMode.COMPANION_FIRST else ScreenMode.GAME_FIRST
        private set
    internal val screensSwapped get() = screenMode == ScreenMode.COMPANION_FIRST
    internal val companionVisible get() = companionFrame.visibility == VISIBLE
    /** The player's choice; shown by default so a fresh install without a controller can still play. */
    internal var touchControlsHidden = displayPreferences.getBoolean("touch_controls_hidden", false)

    /** With the touch controls hidden, also hide the Menu and Swap buttons left on screen (Back still opens the menu). */
    internal var cornerButtonsHidden = displayPreferences.getBoolean("corner_buttons_hidden", false)
        private set
    private var companionPackActive = false
    /** Screens fill the window and only Menu and Swap stay on screen. */
    internal val fillsScreen get() = touchControlsHidden
    /**
     * With no companion pack running, a filled screen shows the game alone instead of an empty pane. A DS game always
     * has a second screen to show: only when the player asks for it (quick menu > Layout).
     */
    private val gameOnlyLayout get() = screenMode == ScreenMode.GAME_ONLY ||
        (secondSurface == null && fillsScreen && !companionPackActive) ||
        (landscapeGameOnly && landscape)

    /** The player's choice: turned sideways, the game fills the screen alone; upright, the chosen layout comes back. */
    internal var landscapeGameOnly = displayPreferences.getBoolean("landscape_game_only", false)
        private set
    /** Whether the window is wider than tall now. */
    private var landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    /** Whether the second frame shows the companion pack (true) or the other DS screen (false). */
    internal var companionShowing = false
        private set

    /** The player's choice: the other DS screen small in a corner of the game frame while the companion is up. */
    internal var pictureInPicture = displayPreferences.getBoolean("picture_in_picture", false)
        private set
    /** The player's choice: drop the bar and frames and float Menu and Swap over the screens. */
    internal var borderlessScreen = displayPreferences.getBoolean("borderless_screen", false)
        private set
    /** The player's choice: the two DS screens touch, with no bar or gap between them (on by default). */
    internal var joinedScreens = displayPreferences.getBoolean("joined_screens", true)
        private set
    /** Joined applies while both frames show DS screens. */
    private val joinedNow get() = joinedScreens && secondSurface != null && !companionShowing && !gameOnlyLayout
    /** Borderless only applies on top of the filled layout. */
    internal val isBorderless get() = fillsScreen && borderlessScreen
    private var companionAttached = false
    /** The PSP has an analog stick beside its D-pad (the N64's takes the D-pad's place). */
    private val hasStick get() = com.khumam.gbaduo.emu.Console.current == com.khumam.gbaduo.emu.Console.PSP
    private val held = HashMap<Control, Int>()
    private val controls = Control.entries.associateWith { control ->
        TouchControlView(context, control, { keys ->
            held[control] = keys
            onKeys(held.values.fold(0) { a, b -> a or b })
        }, when (control) {
            Control.QUICK_SAVE -> onQuickSave
            Control.QUICK_LOAD -> onQuickLoad
            Control.FAST_FORWARD -> ::toggleFastForward
            Control.THEME -> ::toggleTheme
            Control.SWAP -> ::swapButton
            Control.SELECT -> onSmoothing
            else -> onMenu
        })
    }
    private val loading = label(context.getString(R.string.ss_loading_game))
    private val progress = ProgressBar(context).apply {
        translationY = -32 * resources.displayMetrics.density
        indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.LTGRAY)
    }
    private var gameAspect = com.khumam.gbaduo.emu.Console.current.frameWidth.toFloat() / com.khumam.gbaduo.emu.Console.current.frameHeight
    private var nativeWidth = com.khumam.gbaduo.emu.Console.current.frameWidth
    private var nativeHeight = com.khumam.gbaduo.emu.Console.current.frameHeight
    private var aspect = AspectRatio.ORIGINAL
    private var integerScaling = false
    private var wideView = false
    private var portraitTopInset = 0f
    internal var arrangement = SingleScreenLayout.arrange(1f, 1f, 1f)
        private set

    init {
        // A plain Activity has no root LifecycleOwner. WindowRecomposer looks at
        // this root, so owning only the nested ComposeView is insufficient.
        owner.attach(this)
        setWillNotDraw(false)
        keepScreenOn = true
        isMotionEventSplittingEnabled = true
        gameFrame.addView(gameSurface, FrameLayout.LayoutParams(-1, -1))
        pipSurface?.let { pip ->
            (pip as? android.view.SurfaceView)?.setZOrderMediaOverlay(true)
            pip.visibility = GONE
            gameFrame.addView(pip, FrameLayout.LayoutParams(0, 0, Gravity.END or Gravity.BOTTOM))
        }
        gameFrame.addView(loading, FrameLayout.LayoutParams(-1, -1))
        val progressSize = (24 * resources.displayMetrics.density).roundToInt()
        gameFrame.addView(progress, FrameLayout.LayoutParams(progressSize, progressSize, Gravity.CENTER))
        if (secondSurface != null) companionFrame.addView(secondSurface, FrameLayout.LayoutParams(-1, -1))
        else companionFrame.addView(label(context.getString(R.string.ss_loading_companion)), FrameLayout.LayoutParams(-1, -1))
        addView(gameFrame)
        addView(companionFrame)
        controls.forEach { (control, view) -> view.isEnabled = control in listOf(Control.MENU, Control.THEME, Control.SWAP); addView(view) }
        applyScreenMode()
        applyTheme()
        applyControlVisibility()
    }

    fun setGameAspect(ratio: Float) {
        if (ratio > 0 && ratio.isFinite() && ratio != gameAspect) { gameAspect = ratio; requestLayout() }
    }

    fun setGameSize(width: Int, height: Int) {
        require(width > 0 && height > 0)
        nativeWidth = width
        nativeHeight = height
        setGameAspect(width.toFloat() / height)
        // The console is known now: before, the last game's was.
        if ((controls.getValue(Control.STICK).visibility == VISIBLE) != (hasStick && !fillsScreen)) applyControlVisibility()
    }

    fun setDisplayOptions(aspect: AspectRatio, integer: Boolean, wide: Boolean) {
        if (aspect == this.aspect && integer == integerScaling && wide == wideView) return
        this.aspect = aspect
        integerScaling = integer
        wideView = wide
        requestLayout()
    }

    fun gameLoaded() {
        loading.visibility = GONE
        progress.visibility = GONE
        controls.values.forEach { it.isEnabled = true }
    }

    fun showCompanion(controller: CompanionController) {
        check(!companionAttached)
        if (secondSurface == null) companionFrame.removeAllViews()
        val view = companionView(context, owner, controller)
        companionContent = view
        view.visibility = if (secondSurface == null || companionShowing) VISIBLE else GONE
        companionFrame.addView(view, FrameLayout.LayoutParams(-1, -1))
        companionAttached = true
    }

    /**
     * Shows the companion pack ([show] true) or the other DS screen in the second frame. A pack that is running
     * comes up first; without one the second frame always shows the DS screen.
     */
    fun setCompanionShowing(show: Boolean) {
        val wanted = show && companionPackActive
        if (wanted == companionShowing && companionContent?.visibility == (if (wanted) VISIBLE else GONE)) return
        releaseControls()
        companionShowing = wanted
        if (secondSurface != null) {
            secondSurface.visibility = if (wanted) GONE else VISIBLE
            companionContent?.visibility = if (wanted) VISIBLE else GONE
        }
        applyPip()
        applyScreenMode()
        requestLayout()
    }

    fun toggleCompanionShowing() = setCompanionShowing(!companionShowing)

    /** Whether a companion pack is running, so Swap trades it for the DS screen. */
    internal val companionPackShowing get() = companionPackActive

    /** The quick menu's Layout row: how the two frames share the screen now. */
    internal val screenModeLabel: String get() = when (screenMode) {
        ScreenMode.GAME_FIRST -> "Main screen first"
        ScreenMode.COMPANION_FIRST -> "Second screen first"
        else -> "Main screen only"
    }

    fun setPictureInPicture(on: Boolean) {
        if (on == pictureInPicture) return
        pictureInPicture = on
        displayPreferences.edit().putBoolean("picture_in_picture", on).apply()
        applyPip()
        requestLayout()
    }

    /** Whether the small corner view of the other DS screen is up now. */
    internal val pipShowing get() = pipSurface != null && pictureInPicture && companionShowing && !gameOnlyLayout

    private fun applyPip() {
        pipSurface?.visibility = if (pipShowing) VISIBLE else GONE
    }

    /** Swap: the companion and the other DS screen trade places; with no pack, the two DS screens do. */
    private fun swapButton() {
        if (secondSurface == null) { swapScreens(); return }
        if (companionPackActive) toggleCompanionShowing() else { releaseControls(); onSwapMainScreen() }
    }

    /** The quick menu's layout choice: game first, companion first or game only. */
    fun cycleScreenMode() = swapScreens()

    /** Sets how the two frames share the screen (see [ScreenMode]) and remembers it. */
    fun setScreenMode(mode: ScreenMode) {
        if (mode == screenMode) return
        releaseControls()
        screenMode = mode
        displayPreferences.edit().putString("screen_mode", screenMode.name).putBoolean("swapped", screensSwapped).apply()
        applyScreenMode()
        applyControlVisibility()
        requestLayout()
    }

    fun setJoinedScreens(joined: Boolean) {
        if (joined == joinedScreens) return
        joinedScreens = joined
        displayPreferences.edit().putBoolean("joined_screens", joined).apply()
        requestLayout()
        invalidate()
    }

    /** A companion pack is showing: hide the touch controls if the player chose to. */
    fun setCompanionPackActive(active: Boolean) {
        if (active == companionPackActive) return
        companionPackActive = active
        // A pack that starts up is shown first; the player swaps to the DS screen when the game needs it.
        if (secondSurface != null) setCompanionShowing(active)
        applyControlVisibility()
    }

    fun setTouchControlsHidden(hidden: Boolean) {
        if (hidden == touchControlsHidden) return
        touchControlsHidden = hidden
        displayPreferences.edit().putBoolean("touch_controls_hidden", hidden).apply()
        applyControlVisibility()
    }

    fun setCornerButtonsHidden(hidden: Boolean) {
        if (hidden == cornerButtonsHidden) return
        cornerButtonsHidden = hidden
        displayPreferences.edit().putBoolean("corner_buttons_hidden", hidden).apply()
        applyControlVisibility()
    }

    fun setLandscapeGameOnly(on: Boolean) {
        if (on == landscapeGameOnly) return
        landscapeGameOnly = on
        displayPreferences.edit().putBoolean("landscape_game_only", on).apply()
        applyOrientationLayout()
    }

    /** Rotation or a new setting may change whether the game shows alone. */
    private fun applyOrientationLayout() {
        applyPip()
        applyScreenMode()
        applyControlVisibility()
    }

    /** Turning borderless on also hides the touch controls, since it builds on that layout. */
    fun setBorderlessScreen(borderless: Boolean) {
        if (borderless == borderlessScreen) return
        borderlessScreen = borderless
        displayPreferences.edit().putBoolean("borderless_screen", borderless).apply()
        if (borderless && !touchControlsHidden) setTouchControlsHidden(true) else applyControlVisibility()
    }

    private fun applyControlVisibility() {
        releaseControls()
        val fill = fillsScreen
        val floating = isBorderless
        companionFrame.visibility = if (gameOnlyLayout) GONE else VISIBLE
        controls.forEach { (control, view) ->
            val corner = control == Control.MENU || control == Control.SWAP
            view.visibility = if ((!fill || (corner && !cornerButtonsHidden)) && (control != Control.STICK || hasStick)) VISIBLE else GONE
            view.alpha = if (floating && (control == Control.MENU || control == Control.SWAP)) FLOATING_ALPHA else 1f
        }
        requestLayout()
        invalidate()
    }

    /** Lights the N64's Smooth button while frame smoothing is on. */
    fun setSmoothingShown(on: Boolean) {
        val button = controls.getValue(Control.SELECT)
        if (com.khumam.gbaduo.emu.Console.current != com.khumam.gbaduo.emu.Console.N64) return
        button.isActivated = on
        button.contentDescription = if (on) "Frame smoothing on: tap to turn off" else "Frame smoothing off: tap to turn on"
        button.invalidate()
    }

    fun releaseControls() {
        controls.values.forEach { it.release() }
        held.clear()
        onKeys(0)
        controls[Control.FAST_FORWARD]?.let {
            if (it.isActivated) { it.isActivated = false; it.invalidate(); onFastForward(false) }
        }
    }

    private fun toggleFastForward() {
        controls.getValue(Control.FAST_FORWARD).let {
            it.isActivated = !it.isActivated
            it.invalidate()
            onFastForward(it.isActivated)
        }
    }

    private fun toggleTheme() {
        darkTheme = !darkTheme
        themePreferences.edit().putBoolean("dark", darkTheme).apply()
        applyTheme()
    }

    private fun swapScreens() {
        releaseControls()
        screenMode = screenMode.next()
        displayPreferences.edit().putString("screen_mode", screenMode.name).putBoolean("swapped", screensSwapped).apply()
        applyScreenMode()
        requestLayout()
    }

    private fun applyScreenMode() {
        companionFrame.visibility = if (gameOnlyLayout) GONE else VISIBLE
        if (secondSurface != null) {
            controls.getValue(Control.SWAP).contentDescription =
                if (!companionPackActive) "Swap the DS screens"
                else if (companionShowing) "Companion showing. Swap to the DS screen" else "DS screen showing. Swap to the companion"
            return
        }
        controls.getValue(Control.SWAP).contentDescription = when (screenMode) {
            ScreenMode.GAME_FIRST -> "Game first. Swap to companion first"
            ScreenMode.COMPANION_FIRST -> "Companion first. Swap to game only"
            ScreenMode.GAME_ONLY -> "Game only. Swap to game and companion"
        }
    }

    private fun applyTheme() {
        skin.darkTheme = darkTheme
        controls.values.forEach { it.darkTheme = darkTheme }
        invalidate()
    }

    fun close() {
        releaseControls()
        owner.destroy()
    }

    internal fun controlView(control: Control): TouchControlView = controls.getValue(control)

    /** The game screen (the virtual top screen) in this view's coordinates; null before the first layout. */
    internal fun gameScreenBounds(): android.graphics.Rect? {
        if (width == 0 || height == 0) return null
        val area = arrangement.gameArea
        val x = paddingLeft + area.x.roundToInt()
        val y = paddingTop + area.y.roundToInt()
        return android.graphics.Rect(x, y, x + area.width.roundToInt(), y + area.height.roundToInt())
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        setPadding(0, 0, 0, 0)
        val cutoutTop = insets.displayCutout?.safeInsetTop?.toFloat() ?: 0f
        if (cutoutTop != portraitTopInset) {
            portraitTopInset = cutoutTop
            requestLayout()
        }
        if (insets.isVisible(WindowInsets.Type.systemBars())) post {
            val activity = context as? android.app.Activity
            if (activity != null && !activity.isDestroyed && activity.hasWindowFocus()) SingleScreenWindows.hideBars(activity)
        }
        return insets
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        releaseControls()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        skin = SingleScreenSkin(resources.displayMetrics.density)
        applyTheme()
        releaseControls()
        val nowLandscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (nowLandscape != landscape) {
            landscape = nowLandscape
            applyOrientationLayout()
        }
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val base = SingleScreenLayout.arrange(w.toFloat(), h.toFloat(), resources.displayMetrics.density,
            gameAspect, portraitTopInset, screensSwapped, gameOnly = gameOnlyLayout, fill = fillsScreen,
            borderless = isBorderless, joined = joinedNow, stick = hasStick)
        arrangement = SingleScreenLayout.withDisplayOptions(base, nativeWidth, nativeHeight, aspect, integerScaling, wideView, gameAspect)
        fun measure(view: View, rect: SingleScreenLayout.Rect) = view.measure(
            MeasureSpec.makeMeasureSpec(rect.width.roundToInt(), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(rect.height.roundToInt(), MeasureSpec.EXACTLY))
        pipSurface?.let { pip ->
            // A quarter-ish of the game frame, 4:3 like a DS screen, in its bottom-right corner.
            val pw = (arrangement.game.width * PIP_SHARE).roundToInt().coerceAtLeast(1)
            val ph = (pw * 3f / 4f).roundToInt().coerceAtLeast(1)
            val params = pip.layoutParams as FrameLayout.LayoutParams
            if (params.width != pw || params.height != ph) { params.width = pw; params.height = ph }
        }
        measure(gameFrame, arrangement.game)
        // Keep the hidden companion's last viewport and composition intact.
        if (companionVisible) measure(companionFrame, arrangement.companion)
        controls.forEach { (control, view) -> if (view.visibility != GONE) measure(view, arrangement.controls[control] ?: SingleScreenLayout.Rect(0f, 0f, 0f, 0f)) }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        fun place(view: View, rect: SingleScreenLayout.Rect) {
            val x = paddingLeft + rect.x.roundToInt()
            val y = paddingTop + rect.y.roundToInt()
            view.layout(x, y, x + view.measuredWidth, y + view.measuredHeight)
        }
        place(gameFrame, arrangement.game)
        if (companionVisible) place(companionFrame, arrangement.companion)
        controls.forEach { (control, view) -> if (view.visibility != GONE) place(view, arrangement.controls[control] ?: SingleScreenLayout.Rect(0f, 0f, 0f, 0f)) }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        skin.draw(canvas, arrangement)
    }

    private companion object {
        const val FLOATING_ALPHA = .45f
        /** The corner view's share of the game frame's width. */
        const val PIP_SHARE = .3f
    }

    private fun label(value: String) = TextView(context).apply {
        text = value
        setBackgroundColor(Color.rgb(27, 32, 34))
        setTextColor(Color.LTGRAY)
        gravity = Gravity.CENTER
        textSize = 14f
    }
}
