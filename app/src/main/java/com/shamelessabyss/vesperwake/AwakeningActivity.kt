package com.shamelessabyss.vesperwake

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.core.util.Consumer
import androidx.window.java.layout.WindowInfoTrackerCallbackAdapter
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import com.shamelessabyss.vesperwake.core.Fold
import com.shamelessabyss.vesperwake.core.Pane
import com.shamelessabyss.vesperwake.core.WorldSlot
import com.shamelessabyss.vesperwake.core.safePane
import java.util.concurrent.Executor
import kotlin.math.roundToInt

/** Owns presentation only. A Field and its workers exist only after entering the expedition. */
class AwakeningActivity : Activity() {
    private lateinit var root: FrameLayout
    // Reuse the original title bitmap for the waiting screen and the menu.
    private val moonrise by lazy(LazyThreadSafetyMode.NONE) {
        BitmapFactory.decodeResource(resources, R.drawable.lanternfen_moonrise)
    }
    private var intro: OpeningPlayback? = null
    private var sound:GlassSound?=null
    private fun titleSound():GlassSound = sound ?: GlassSound(this,titleOnly=true).also {
        sound=it
        if(active)it.resume()
    }
    private fun startMenuMusic() {
        if(active && !entering && intro==null)titleSound().title()
    }
    private var active = false
    private var entering = false
    private var menuNotice: String? = null
    private var expeditions: StartupExpeditions? = null
    private var heroes: HeroRoster? = null
    private val systemPadding = Rect()
    private val windowLocation = IntArray(2)
    private val layoutTracker by lazy(LazyThreadSafetyMode.NONE) {
        WindowInfoTrackerCallbackAdapter(WindowInfoTracker.getOrCreate(this))
    }
    private var folds: List<Fold> = emptyList()
    private var foldListener: Consumer<WindowLayoutInfo>? = null
    private val settledLayout = android.view.ViewTreeObserver.OnGlobalLayoutListener { fitSafePane() }
    private val prefs by lazy(LazyThreadSafetyMode.NONE) {
        getSharedPreferences("vesper-awakening", MODE_PRIVATE)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            setOnApplyWindowInsetsListener { _, insets ->
                updateInsets(insets)
                insets
            }
        }
        setContentView(root)
        val showIntro = state?.getBoolean(KEY_PLAYING) ?: prefs.getBoolean(KEY_AUTOPLAY, true)
        if (showIntro) showOpening(state?.getInt(KEY_POSITION) ?: 0, state?.getBoolean(KEY_REPLAY) == true)
        else showMenu()
    }

    override fun onStart() {
        super.onStart()
        val listener = Consumer<WindowLayoutInfo> { info ->
            folds = info.displayFeatures.filterIsInstance<FoldingFeature>()
                .filter { it.isSeparating || it.occlusionType == FoldingFeature.OcclusionType.FULL }
                .take(8)
                .map { f -> Fold(Pane(f.bounds.left, f.bounds.top, f.bounds.right, f.bounds.bottom),
                    f.orientation == FoldingFeature.Orientation.VERTICAL) }
            fitSafePane()
        }
        foldListener = listener
        root.viewTreeObserver.addOnGlobalLayoutListener(settledLayout)
        layoutTracker.addWindowLayoutInfoListener(this, Executor { work ->
            runOnUiThread { if (foldListener === listener) work.run() }
        }, listener)
    }

    override fun onStop() {
        foldListener?.let {
            foldListener = null
            layoutTracker.removeWindowLayoutInfoListener(it)
        }
        if (root.viewTreeObserver.isAlive) root.viewTreeObserver.removeOnGlobalLayoutListener(settledLayout)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        active = true
        entering = false
        sound?.resume()
        intro?.let(::resumeOpening)
        startMenuMusic()
        if (intro == null) prewarmAtlas()
        applyImmersive()
    }

    override fun onPause() {
        active = false
        sound?.clearTitle()
        sound?.pause()
        intro?.suspendPlayback()
        if (!entering) SpriteAtlasWarmup.discardUnclaimed()
        super.onPause()
    }

    override fun onConfigurationChanged(configuration: Configuration) {
        super.onConfigurationChanged(configuration)
        // The view remeasures to fit the new pane; don't recreate or seek a live decoder.
        root.requestLayout()
        root.requestApplyInsets()
        applyImmersive()
    }

    override fun onWindowFocusChanged(focused: Boolean) {
        super.onWindowFocusChanged(focused)
        if (focused && ::root.isInitialized) applyImmersive()
    }

    override fun onSaveInstanceState(state: Bundle) {
        state.putBoolean(KEY_PLAYING, intro != null)
        state.putBoolean(KEY_REPLAY, intro?.manual == true)
        state.putInt(KEY_POSITION, intro?.positionMs() ?: 0)
        super.onSaveInstanceState(state)
    }

    @Deprecated("This intercepts Back only while the film is playing; the remaining behavior is Android's.")
    override fun onBackPressed() {
        if (intro != null) showMenu() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    override fun onDestroy() {
        heroes?.close()
        preferences?.dismiss()
        intro?.close()
        intro = null
        expeditions?.close()
        if (!entering) SpriteAtlasWarmup.discardUnclaimed()
        sound?.close()
        sound=null
        super.onDestroy()
    }

    private fun resumeOpening(playback: OpeningPlayback) {
        // Prepare the existing compressed stream under the cover. Only a
        // displayed picture may start it, including on decoder recovery.
        titleSound().title {
            if(active && intro===playback) playback.shownPosition() else -1
        }
        playback.resume()
    }

    private fun showOpening(positionMs: Int, manual: Boolean) {
        sound?.clearTitle()
        heroes?.close()
        intro?.close()
        expeditions?.close()
        // Respond to portrait and landscape while honoring the user's rotation lock.
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        root.removeAllViews()
        menuNotice = null
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val view = FrameLayout(this).apply {
            id = R.id.awakening_intro
            setBackgroundColor(Color.BLACK)
        }
        val frame = OpeningFrame(this, prefs.getBoolean(KEY_FILL, false), moonrise)
        val video = TextureView(this).apply {
            id = R.id.awakening_video
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        frame.addView(video)
        val recovery = ImageView(this).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = View.INVISIBLE
        }
        frame.addView(recovery)
        view.addView(frame, FrameLayout.LayoutParams(-1, -1))
        // Leave the real TextureView attached and visible for the decoder.
        // The initial picture is title art, never counted as a movie frame.
        val cover = MoonriseMenu(this, moonrise).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            isFocusable = false
            addView(titlePanel(),FrameLayout.LayoutParams(-1,-2))
        }
        view.addView(cover,FrameLayout.LayoutParams(-1,-1))
        val skip = action(getString(R.string.awakening_skip)).apply {
            id = R.id.awakening_skip
            addOnLayoutChangeListener { button, _, _, _, _, _, _, _, _ ->
                if (button.width > 0 && button.height > 0) {
                    val origin = IntArray(2)
                    button.getLocationOnScreen(origin)
                    Log.i("VesperAwakening", "skip_center x=${origin[0] + button.width / 2} y=${origin[1] + button.height / 2}")
                }
            }
            setOnClickListener { showMenu() }
        }
        view.addView(skip, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END)
            .apply { setMargins(dp(12), dp(12), dp(12), dp(12)) })
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        lateinit var playback: OpeningPlayback
        playback = OpeningPlayback(video, recovery, cover, manual, positionMs, {
            if(active && intro===playback) {
                sound?.pictureReady()
                // Avoid competing for CPU with the first video and audio buffers.
                root.postDelayed({ if(active && intro===playback)prewarmAtlas() }, 1200)
            }
        }) { fallback ->
            if (intro === playback && !isDestroyed && !isFinishing) {
                if (fallback != null) menuNotice = getString(R.string.awakening_unavailable)
                showMenu()
            }
        }
        intro = playback
        if (active) resumeOpening(playback)
        root.requestApplyInsets()
        applyImmersive()
    }

    private fun showMenu() {
        // Clear the controller and listeners before exposing a route into gameplay.
        val previous = intro
        intro = null
        previous?.close()
        startMenuMusic()
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if (active) prewarmAtlas()
        root.removeAllViews()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val scroll = MoonriseMenu(this, moonrise).apply {
            id = R.id.awakening_menu
            isFillViewport = true
        }
        val panel = titlePanel()
        fun picker()=expeditions ?: StartupExpeditions(this,::enterExpedition).also { expeditions=it }
        val fresh=action("New expedition").apply {
            setOnClickListener {
                if(active && !entering && intro==null) picker().show(newWorld=true)
            }
        }
        val enter = action(getString(R.string.awakening_enter)).apply {
            id = R.id.awakening_enter
            setOnClickListener {
                if(active && !entering && intro==null) {
                    if(BuildConfig.NIGHTFALL && !expeditionPreferences(this@AwakeningActivity).contains("active"))
                        picker().show(resumeOriginal=true)
                    else enterExpedition(null)
                }
            }
        }
        val choose = action(getString(R.string.awakening_choose)).apply {
            id = R.id.awakening_choose
            setOnClickListener {
                if (active && !entering && intro == null) {
                    picker().show()
                }
            }
        }
        val settings = action("Settings").apply {
            id = R.id.awakening_settings
            setOnClickListener { showPreferences() }
        }
        val roster=action("Heroes").apply {
            setOnClickListener {
                if(active && !entering && intro==null) {
                    val picker=heroes ?: HeroRoster(this@AwakeningActivity).also { heroes=it }
                    picker.show()
                }
            }
        }
        // Keep the last explicit choice prominent without opening, rewriting or
        // claiming any slot while the player is still in presentation.
        val activeSlot = runCatching { expeditionPreferences(this).getString("active",null) }.getOrNull()
        val actions = when {
            !BuildConfig.NIGHTFALL -> listOf(enter,choose,settings)
            WorldSlot.entries.any { it.name == activeSlot } -> listOf(enter,fresh,choose,settings)
            else -> listOf(fresh,enter,choose,settings)
        }
        for ((index,button) in actions.withIndex()) {
            val seal=when(button) { choose -> 1; settings -> 2; else -> 0 }
            button.setCompoundDrawablesRelative(MenuSeal(seal).apply { setBounds(0,0,dp(24),dp(24)) },null,null,null)
            button.compoundDrawablePadding = dp(12)
            button.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            button.textSize = 17f
            FieldworkSkin.craftButton(button, primary = index == 0, menuTone = true)
            button.setPadding(dp(18),dp(10),dp(18),dp(10))
            button.minHeight = dp(54)
            if (index == 0) button.setTypeface(button.typeface, Typeface.BOLD)
            val margins=LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(8) }
            if(button===settings) {
                FieldworkSkin.craftButton(roster,menuTone=true)
                roster.minHeight=dp(54)
                val stacked = resources.configuration.run { screenWidthDp < 356 * fontScale }
                val pair=LinearLayout(this).apply {
                    if (stacked) {
                        orientation=LinearLayout.VERTICAL
                        addView(settings,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(8) })
                        addView(roster,LinearLayout.LayoutParams(-1,-2))
                    } else {
                        orientation=LinearLayout.HORIZONTAL
                        addView(settings,LinearLayout.LayoutParams(0,-2,1.16f).apply { marginEnd=dp(6) })
                        addView(roster,LinearLayout.LayoutParams(0,-2,.84f))
                    }
                }
                panel.addView(pair,margins)
            } else panel.addView(button,margins)
        }
        menuNotice?.let { message ->
            panel.addView(TextView(this).apply {
                text = message
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(0xffe7c9eb.toInt())
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            })
        }
        scroll.addView(panel, FrameLayout.LayoutParams(-1, -2))
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        root.requestApplyInsets()
        applyImmersive()
    }

    private fun titlePanel() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(20), dp(14), dp(20), dp(14))
        addView(TextView(context).apply {
            text = getString(R.string.awakening_title)
            setTextColor(0xfff4e8fa.toInt())
            textSize = 29f
            setShadowLayer(dp(6).toFloat(), 0f, 2f, Color.BLACK)
            typeface = Typeface.create("serif", Typeface.NORMAL)
            letterSpacing = .055f
            gravity = Gravity.CENTER
            if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        }, LinearLayout.LayoutParams(-2, -2))
        addView(TextView(context).apply {
            text = getString(R.string.awakening_subtitle)
            setTextColor(FieldworkSkin.title)
            setShadowLayer(dp(4).toFloat(), 0f, 1f, Color.BLACK)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(17))
        }, LinearLayout.LayoutParams(-2, -2))
    }

    private var preferences: android.app.AlertDialog? = null

    private fun showPreferences() {
        if (!active || entering || intro != null || preferences != null) return
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(12))
        }
        val autoplay = Switch(this).apply {
            id = R.id.awakening_autoplay
            text = getString(R.string.awakening_autoplay)
            setTextColor(0xfff4e8fa.toInt())
            minHeight = dp(48)
            switchPadding = dp(16)
            isChecked = prefs.getBoolean(KEY_AUTOPLAY, true)
            setOnCheckedChangeListener { _, enabled ->
                prefs.edit().putBoolean(KEY_AUTOPLAY, enabled).apply()
            }
        }
        body.addView(autoplay, LinearLayout.LayoutParams(-1,-2))
        val fill = Switch(this).apply {
            id = R.id.awakening_fill
            minHeight = dp(52)
            switchPadding = dp(12)
            setTextColor(FieldworkSkin.title)
            isChecked = prefs.getBoolean(KEY_FILL, false)
            fun describe() { text = if (isChecked) "Fill · crop the edges" else "Fit · whole film with moonrise surround" }
            describe()
            setOnCheckedChangeListener { _, enabled ->
                prefs.edit().putBoolean(KEY_FILL, enabled).apply()
                describe()
            }
        }
        body.addView(fill, LinearLayout.LayoutParams(-1,-2))
        body.addView(action("Mobile controls").apply {
            setOnClickListener {
                if(active && !entering && intro==null) {
                    preferences?.dismiss()
                    val controls=ControlStore(this@AwakeningActivity)
                    val draft=ControlsEditor(this@AwakeningActivity,controls.read())
                    presentPreferences(android.app.AlertDialog.Builder(this@AwakeningActivity,R.style.VesperFieldworkDialog)
                        .setTitle("Mobile controls").setView(draft.scroll)
                        .setPositiveButton("Apply") { _,_ -> controls.write(draft.result()) }
                        .setNegativeButton("Cancel",null)
                        .setNeutralButton("Defaults") { _,_ ->
                            controls.write(com.shamelessabyss.vesperwake.core.ControlProfile())
                        }.create())
                }
            }
        },LinearLayout.LayoutParams(-1,-2))
        val replay = action(getString(R.string.awakening_replay)).apply {
            id = R.id.awakening_replay
            setOnClickListener { if (!entering && intro == null) { preferences?.dismiss(); showOpening(0,true) } }
        }
        body.addView(replay, LinearLayout.LayoutParams(-1,-2))
        body.addView(action("Sound and music").apply {
            setOnClickListener {
                if(active && !entering && intro==null) {
                    preferences?.dismiss()
                    val owner=titleSound()
                    val draft=AudioEditor(this@AwakeningActivity,owner.readSettings(),owner::resumeAudio)
                    presentPreferences(android.app.AlertDialog.Builder(this@AwakeningActivity,R.style.VesperFieldworkDialog)
                        .setTitle("Sound and music").setView(draft.scroll)
                        .setPositiveButton("Apply"){ _,_ -> owner.updateSettings(draft.result()) }
                        .setNegativeButton("Cancel",null).create())
                }
            }
        }, LinearLayout.LayoutParams(-1,-2))
        val sheet = android.app.AlertDialog.Builder(this, R.style.VesperFieldworkDialog)
            .setTitle("Settings").setView(ScrollView(this).apply { addView(body) })
            .setNegativeButton("Done", null).create()
        presentPreferences(sheet)
    }

    private fun presentPreferences(sheet:android.app.AlertDialog) {
        preferences = sheet
        val cleanup = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) { sheet.dismiss() }
        }
        root.addOnAttachStateChangeListener(cleanup)
        sheet.setOnDismissListener {
            root.removeOnAttachStateChangeListener(cleanup)
            if (preferences === sheet) preferences = null
        }
        sheet.show()
        FieldworkSkin.decorateShown(sheet)
    }

    private fun prewarmAtlas() {
        if (active && !entering) SpriteAtlasWarmup.prewarm(applicationContext.assets)
    }

    private fun enterExpedition(slot: WorldSlot?) {
        if (!active || entering || intro != null) return
        entering = true
        sound?.clearTitle()
        if (slot != null) expeditionPreferences(this).edit().putString("active", slot.name).apply()
        startActivity(Intent(this, MainActivity::class.java))
    }

    private fun action(label: String) = Button(this).apply {
        text = label
        isAllCaps = false
        setSingleLine(false)
        minWidth = dp(88)
        minHeight = dp(48)
        setPadding(dp(16), dp(6), dp(16), dp(6))
        setTextColor(0xfff9edff.toInt())
        val shape = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(0xe52d1c40.toInt())
            setStroke(dp(1).coerceAtLeast(1), 0xff9679ad.toInt())
        }
        background = RippleDrawable(android.content.res.ColorStateList.valueOf(0x65d5b6eb), shape, null)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private fun applyImmersive() {
        val immersive = intro != null
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let { controls ->
                controls.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (immersive) controls.hide(WindowInsets.Type.systemBars())
                else controls.show(WindowInsets.Type.systemBars())
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (immersive) View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION else 0
        }
    }

    @Suppress("DEPRECATION")
    private fun updateInsets(insets: WindowInsets) {
        if (Build.VERSION.SDK_INT >= 30) {
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            val cutout = insets.getInsetsIgnoringVisibility(WindowInsets.Type.displayCutout())
            val gestures = insets.getInsets(WindowInsets.Type.mandatorySystemGestures())
            systemPadding.set(maxOf(bars.left, cutout.left, gestures.left),
                maxOf(bars.top, cutout.top, gestures.top),
                maxOf(bars.right, cutout.right, gestures.right),
                maxOf(bars.bottom, cutout.bottom, gestures.bottom))
        } else if (Build.VERSION.SDK_INT >= 28) {
            val cutout = insets.displayCutout
            systemPadding.set(maxOf(insets.systemWindowInsetLeft, cutout?.safeInsetLeft ?: 0),
                maxOf(insets.systemWindowInsetTop, cutout?.safeInsetTop ?: 0),
                maxOf(insets.systemWindowInsetRight, cutout?.safeInsetRight ?: 0),
                maxOf(insets.systemWindowInsetBottom, cutout?.safeInsetBottom ?: 0))
        } else {
            systemPadding.set(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
        }
        fitSafePane()
    }

    private fun fitSafePane() {
        root.getLocationInWindow(windowLocation)
        val x = windowLocation[0]
        val y = windowLocation[1]
        val right = x + root.width
        val bottom = y + root.height
        val usable = Pane(x + systemPadding.left, y + systemPadding.top,
            right - systemPadding.right, bottom - systemPadding.bottom)
        val pane = if (folds.isNotEmpty() && !root.isLayoutRequested)
            safePane(usable, folds, dp(140), dp(112)) else null
        // During a requested layout the global-layout callback will reconcile the
        // new size. Do not oscillate between bare insets and the previous pane.
        if (folds.isNotEmpty() && root.isLayoutRequested && root.width > 0) return
        val leftPad = pane?.let { it.left - x } ?: systemPadding.left
        val topPad = pane?.let { it.top - y } ?: systemPadding.top
        val rightPad = pane?.let { right - it.right } ?: systemPadding.right
        val bottomPad = pane?.let { bottom - it.bottom } ?: systemPadding.bottom
        if (root.paddingLeft != leftPad || root.paddingTop != topPad ||
            root.paddingRight != rightPad || root.paddingBottom != bottomPad) {
            root.setPadding(leftPad, topPad, rightPad, bottomPad)
        }
    }

    private companion object {
        const val KEY_PLAYING = "vesperwakening.playing"
        const val KEY_REPLAY = "vesperwakening.replay"
        const val KEY_POSITION = "vesperwakening.positionMs"
        const val KEY_FILL = "opening-fill"
        const val KEY_AUTOPLAY = "opening-autoplay"
    }
}

private class OpeningFrame(context: android.content.Context, private val fill:Boolean,
    private val backdrop:android.graphics.Bitmap?) : FrameLayout(context) {
    // Reuse the existing title art on the uncovered sides only. Never copy,
    // blur or resize live video buffers to paint portrait and foldable margins.
    private val surround=android.graphics.RectF()
    private val tint=android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
    init { setWillNotDraw(fill) }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        super.onSizeChanged(w,h,oldw,oldh)
        if(w<=0 || h<=0 || fill)return
        backdrop?.let {
            val scale=maxOf(w.toFloat()/it.width,h.toFloat()/it.height)
            val left=(w-it.width*scale)*.72f
            val top=(h-it.height*scale)*.4f
            surround.set(left,top,left+it.width*scale,top+it.height*scale)
        }
    }
    override fun onDraw(canvas:android.graphics.Canvas) {
        super.onDraw(canvas)
        val movie=getChildAt(0) ?: return
        if(fill || movie.width<=0 || movie.height<=0)return
        canvas.save()
        canvas.clipOutRect(movie.left,movie.top,movie.right,movie.bottom)
        canvas.drawColor(0xff130e21.toInt())
        backdrop?.let {
            tint.style=android.graphics.Paint.Style.FILL
            tint.alpha=95
            canvas.drawBitmap(it,null,surround,tint)
        }
        tint.color=0x96e6b67c.toInt()
        tint.style=android.graphics.Paint.Style.STROKE
        tint.strokeWidth=resources.displayMetrics.density*1.5f
        canvas.drawRect(movie.left.toFloat(),movie.top.toFloat(),movie.right.toFloat(),movie.bottom.toFloat(),tint)
        canvas.restore()
    }
    private var sampledWidth = 0
    private var sampledHeight = 0
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val movie = PresentationBounds.movie(width, height, fill)
        // Keep the decoder surface bounded by the safe pane even on tall phones.
        for (i in 0 until childCount) getChildAt(i).measure(
            MeasureSpec.makeMeasureSpec(if (fill) width else movie.width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(if (fill) height else movie.height, MeasureSpec.EXACTLY))
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val child = getChildAt(0) ?: return
        val left = (width - child.measuredWidth) / 2
        val top = (height - child.measuredHeight) / 2
        child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
        (getChildAt(1) as? ImageView)?.let {
            it.scaleType = if (fill) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
            it.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
        }
        if (child.width > 0 && child.height > 0 &&
            (child.width != sampledWidth || child.height != sampledHeight)) {
            sampledWidth = child.width
            sampledHeight = child.height
            if (fill) {
                val movie = PresentationBounds.movie(width, height, true)
                (child as TextureView).setTransform(android.graphics.Matrix().apply {
                    setScale(movie.width.toFloat()/width, movie.height.toFloat()/height, width/2f, height/2f)
                })
                Log.i("VesperAwakening", "fill width=${movie.width} height=${movie.height} pane=${width}x$height")
            } else Log.i("VesperAwakening", "fit width=$sampledWidth height=$sampledHeight")
        }
    }
}

/** Own one playback route. Release the Surface player before starting buffer recovery. */
private class OpeningPlayback(
    private val view: TextureView,
    private val preview: ImageView,
    private val cover: View,
    val manual: Boolean,
    startPositionMs: Int,
    private val onRendered: () -> Unit,
    private val exit: (fallback: String?) -> Unit
) : TextureView.SurfaceTextureListener {
    private val handler = Handler(Looper.getMainLooper())
    private val limits = if (manual) OpeningLimits.REPLAY else OpeningLimits.STARTUP
    private var savedPositionMs = startPositionMs.coerceAtLeast(0)
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var recovery: OpeningRecovery? = null
    private var bitmap: Bitmap? = null
    private var rendered = false
    private var preferBuffer = false
    private var initialTimestamp = 0L
    private var positionAvailable = false
    private var active = false
    private var closed = false
    private val loadTimeout = Runnable { finish("first_frame_timeout") }
    private val retry = Runnable { if (!rendered) recover("no_first_frame") }

    init { view.surfaceTextureListener = this }

    fun shownPosition():Int = if(active && rendered && !closed)positionMs() else -1

    fun positionMs(): Int {
        val decoder = player
        return if (positionAvailable && rendered && decoder != null) {
            runCatching { decoder.currentPosition }.getOrDefault(savedPositionMs).coerceAtLeast(0)
        } else savedPositionMs
    }

    fun resume() {
        if (closed || active) return
        active = true
        awaitFrame()
        if (preferBuffer) recover("resume")
        else if (view.isAvailable) view.surfaceTexture?.let(::open)
    }

    private fun awaitFrame() {
        rendered = false
        cover.visibility = View.VISIBLE
        Log.i(TAG, "title_cover awaiting_frame_ms=${limits.deadlineMs}")
        handler.postDelayed(retry, limits.retryMs)
        handler.postDelayed(loadTimeout, limits.deadlineMs)
    }

    fun suspendPlayback() {
        if (!active) return
        active = false
        savedPositionMs = positionMs()
        cover.visibility = View.VISIBLE
        // A startup interrupted before latching a single frame already
        // paid for an unsuccessful surface. Give the buffer route the full
        // next window instead of opening and tearing down a second player.
        if(!manual && !rendered && player!=null) preferBuffer=true
        Log.i(TAG, "suspend position_ms=$savedPositionMs")
        release()
    }

    fun close() {
        if (closed) return
        closed = true
        view.surfaceTextureListener = null
        release()
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        if (active && !closed) open(texture)
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        if (recovery != null) return true
        savedPositionMs = positionMs()
        release()
        if (active && !closed) awaitFrame()
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        // MEDIA_INFO_VIDEO_RENDERING_START can arrive before the TextureView
        // latches a buffer. Keep the illustration over the decoder until a
        // fresh image arrives. A retained surface on resume is not evidence.
        if (!rendered && positionAvailable && player != null && texture === view.surfaceTexture &&
            texture.timestamp > 0 && texture.timestamp != initialTimestamp) frameShown("texture")
    }

    private fun frameShown(route: String) {
        if (rendered || closed || !active) return
        rendered = true
        cover.visibility = View.INVISIBLE
        handler.removeCallbacks(retry)
        handler.removeCallbacks(loadTimeout)
        Log.i(TAG, "rendered first frame position_ms=${positionMs()} route=$route")
        onRendered()
    }

    private fun open(texture: SurfaceTexture) {
        if (closed || !active || player != null || recovery != null) return
        try {
            initialTimestamp = texture.timestamp
            val renderSurface = Surface(texture).also { surface = it }
            val decoder = MediaPlayer().also { player = it }
            decoder.setSurface(renderSurface)
            view.context.assets.openFd(OpeningRecovery.MASTER_ASSET).use { asset ->
                decoder.setDataSource(asset.fileDescriptor, asset.startOffset, asset.length)
            }
            decoder.setOnPreparedListener { media ->
                if (player === media && active && !closed) {
                    val position = savedPositionMs.coerceIn(0,(media.duration - 1).coerceAtLeast(0))
                    Log.i(TAG, "prepared resume_ms=$position")
                    try {
                        if (position > 0) {
                            media.setOnSeekCompleteListener { ready ->
                                if (player === ready && active && !closed) start(ready)
                            }
                            media.seekTo(position.toLong(), MediaPlayer.SEEK_CLOSEST)
                        } else start(media)
                    } catch (_: RuntimeException) { recover("seek_or_start") }
                }
            }
            decoder.setOnCompletionListener { media ->
                if (player === media && active && !closed) {
                    Log.i(TAG, "completed duration_ms=${media.duration}")
                    finish(null)
                }
            }
            decoder.setOnErrorListener { media, what, extra ->
                if (player === media && active && !closed) recover("decoder_${what}_${extra}")
                true
            }
            decoder.prepareAsync()
        } catch (_: java.io.FileNotFoundException) { finish("open_asset_or_surface") }
        catch (_: Exception) { recover("open_asset_or_surface") }
    }

    private fun start(media: MediaPlayer) {
        try {
            media.start()
            positionAvailable = true
        } catch (_: RuntimeException) { recover("start") }
    }

    private fun recover(reason: String) {
        if (closed || !active || recovery != null) return
        handler.removeCallbacks(retry)
        if (rendered) {
            savedPositionMs = positionMs()
            rendered = false
            cover.visibility = View.VISIBLE
            handler.postDelayed(loadTimeout, limits.deadlineMs)
        }
        releasePlayer()
        preferBuffer = true
        Log.i(TAG,"retry_buffer reason=$reason resume_ms=$savedPositionMs")
        lateinit var session: OpeningRecovery
        session = OpeningRecovery(view.context.assets, savedPositionMs, limits, { pixels, position ->
            if (active && !closed && recovery === session) {
                val image = bitmap ?: Bitmap.createBitmap(OpeningPixels.WIDTH, OpeningPixels.HEIGHT,
                    Bitmap.Config.ARGB_8888).also { bitmap = it }
                image.setPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
                if (preview.drawable == null) preview.setImageBitmap(image) else preview.invalidate()
                preview.visibility = View.VISIBLE
                savedPositionMs = position
                frameShown("buffer")
            }
        }) { duration ->
            if (active && !closed && recovery === session) {
                if (duration == null || !rendered) finish("buffer_decoder")
                else {
                    Log.i(TAG,"completed duration_ms=$duration")
                    finish(null)
                }
            }
        }
        recovery = session
        session.start()
    }

    private fun releasePlayer() {
        val decoder = player
        player = null
        positionAvailable = false
        decoder?.release()
        surface?.release()
        surface = null
    }

    private fun release() {
        handler.removeCallbacks(retry)
        handler.removeCallbacks(loadTimeout)
        recovery?.close()
        recovery = null
        preview.visibility = View.INVISIBLE
        preview.setImageDrawable(null)
        bitmap = null
        releasePlayer()
    }

    private fun finish(reason: String?) {
        if (closed) return
        close()
        if (reason != null) Log.w(TAG, "fallback reason=$reason")
        // Keep onCreate from completing a callback before the Activity owns this controller.
        handler.post { exit(reason) }
    }

    private companion object {
        const val TAG = "VesperAwakening"
    }
}
