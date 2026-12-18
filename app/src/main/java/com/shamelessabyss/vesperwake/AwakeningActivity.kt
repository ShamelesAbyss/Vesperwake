package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
import android.content.pm.ActivityInfo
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
    private var intro: OpeningPlayback? = null
    private var active = false
    private var entering = false
    private var ownerFieldAction: Any? = null
    private var menuNotice: String? = null
    private var expeditions: StartupExpeditions? = null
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
        if (showIntro) showOpening(state?.getInt(KEY_POSITION) ?: 0) else showMenu()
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
        intro?.resume()
        if (intro == null) prewarmAtlas()
        applyImmersive()
    }

    override fun onPause() {
        active = false
        ownerFieldAction = null // A new explicit confirmation is required after leaving.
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
        state.putInt(KEY_POSITION, intro?.positionMs() ?: 0)
        super.onSaveInstanceState(state)
    }

    @Deprecated("This intercepts Back only while the film is playing; the remaining behavior is Android's.")
    override fun onBackPressed() {
        if (intro != null) showMenu() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    override fun onDestroy() {
        intro?.close()
        intro = null
        expeditions?.close()
        if (!entering) SpriteAtlasWarmup.discardUnclaimed()
        super.onDestroy()
    }

    private fun showOpening(positionMs: Int) {
        ownerFieldAction = null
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
        // A centered 16:9 TextureView is measured, not cropped or stretched to the display.
        val frame = OpeningFrame(this)
        val video = TextureView(this).apply {
            id = R.id.awakening_video
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        frame.addView(video)
        view.addView(frame, FrameLayout.LayoutParams(-1, -1))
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
        playback = OpeningPlayback(video, positionMs, ::prewarmAtlas) { fallback ->
            if (intro === playback && !isDestroyed && !isFinishing) {
                if (fallback != null) menuNotice = getString(R.string.awakening_unavailable)
                showMenu()
            }
        }
        intro = playback
        if (active) playback.resume()
        root.requestApplyInsets()
        applyImmersive()
    }

    private fun showMenu() {
        // Clear the controller and listeners before exposing a route into gameplay.
        val previous = intro
        intro = null
        previous?.close()
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if (active) prewarmAtlas()
        root.removeAllViews()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val scroll = ScrollView(this).apply {
            id = R.id.awakening_menu
            isFillViewport = true
            setBackgroundColor(0xff110d1c.toInt())
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(20), dp(24), dp(24))
        }
        val title = TextView(this).apply {
            text = getString(R.string.awakening_title)
            setTextColor(0xfff4e8fa.toInt())
            textSize = 32f
            typeface = Typeface.create("serif", Typeface.NORMAL)
            letterSpacing = .09f
            gravity = Gravity.CENTER
            if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        }
        val subtitle = TextView(this).apply {
            text = getString(R.string.awakening_subtitle)
            setTextColor(0xffd6bedf.toInt())
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(17))
        }
        panel.addView(title, LinearLayout.LayoutParams(-2, -2))
        panel.addView(subtitle, LinearLayout.LayoutParams(-2, -2))
        val enter = action(getString(R.string.awakening_enter)).apply {
            id = R.id.awakening_enter
            setOnClickListener { enterExpedition(null) }
        }
        val choose = action(getString(R.string.awakening_choose)).apply {
            id = R.id.awakening_choose
            setOnClickListener {
                if (active && !entering && intro == null) {
                    val picker = expeditions ?: StartupExpeditions(this@AwakeningActivity, ::enterExpedition)
                        .also { expeditions = it }
                    picker.show()
                }
            }
        }
        val replay = action(getString(R.string.awakening_replay)).apply {
            id = R.id.awakening_replay
            setOnClickListener { if (!entering && intro == null) showOpening(0) }
        }
        for (button in listOf(enter, choose, replay)) {
            panel.addView(button, LinearLayout.LayoutParams(-2, -2)
                .apply { bottomMargin = dp(8) })
        }
        if (EidolithOwnerFieldStorage.permitted(
                BuildConfig.DEBUG, BuildConfig.EIDOLITH_FIELD_TERRAIN, packageName)) {
            panel.addView(action("EIDOLITH owner Field trial").apply {
                tag = "EIDOLITH_FIELD_NOADB_LAUNCH_V1"
                setOnClickListener { confirmOwnerFieldTrial() }
            }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(8) })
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
        panel.addView(autoplay, LinearLayout.LayoutParams(-2, -2))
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

    private fun confirmOwnerFieldTrial() {
        if (!active || entering || intro != null || ownerFieldAction != null || isFinishing || isDestroyed) return
        val ticket = Any()
        ownerFieldAction = ticket
        AlertDialog.Builder(this)
            .setTitle("Start a local Field trial?")
            .setMessage(
                "This opens the actual game with a fresh synthetic world in this preview app. " +
                    "Your regular worlds are not used or changed. " +
                    "Vulkan terrain is requested; Canvas may be used if Vulkan is unavailable. " +
                    "Nothing is sent or collected automatically."
            )
            .setNegativeButton(android.R.string.cancel) { _, _ -> }
            .setPositiveButton("Start trial") { _, _ ->
                if (ownerFieldAction === ticket && active && !entering && intro == null &&
                    !isFinishing && !isDestroyed) prepareOwnerFieldTrial(ticket)
            }
            .create().apply {
                setOnDismissListener {
                    // Positive click replaces the dialog ticket with the independent worker ticket.
                    if (ownerFieldAction === ticket) ownerFieldAction = null
                }
                show()
            }
    }

    private fun prepareOwnerFieldTrial(dialogTicket: Any) {
        if (ownerFieldAction !== dialogTicket) return
        val ticket = Any()
        ownerFieldAction = ticket
        val app = applicationContext
        WorldLane.worker.execute {
            val prepared = EidolithOwnerFieldRoute.prepareOnWorldLane(app, ownerConfirmed = true)
            runOnUiThread {
                if (ownerFieldAction !== ticket) return@runOnUiThread
                ownerFieldAction = null
                if (!active || entering || intro != null || isFinishing || isDestroyed) return@runOnUiThread
                val route = prepared?.let { EidolithOwnerFieldRoute.launchIntent(this, it) }
                if (route == null) {
                    menuNotice = "The isolated trial could not start. No regular expedition was opened."
                    showMenu()
                    return@runOnUiThread
                }
                entering = true
                try {
                    startActivity(route)
                } catch (_: android.content.ActivityNotFoundException) {
                    entering = false
                    menuNotice = "The trial route is unavailable. No regular expedition was opened."
                    showMenu()
                } catch (_: SecurityException) {
                    entering = false
                    menuNotice = "The trial route is unavailable. No regular expedition was opened."
                    showMenu()
                }
            }
        }
    }

    private fun prewarmAtlas() {
        if (active && !entering) SpriteAtlasWarmup.prewarm(applicationContext.assets)
    }

    private fun enterExpedition(slot: WorldSlot?) {
        if (!active || entering || intro != null) return
        ownerFieldAction = null
        entering = true
        if (slot != null) expeditionPreferences(this).edit().putString("active", slot.name).apply()
        startActivity(Intent(this, MainActivity::class.java))
    }

    private fun action(label: String) = Button(this).apply {
        text = label
        isAllCaps = false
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
        const val KEY_POSITION = "vesperwakening.positionMs"
        const val KEY_AUTOPLAY = "opening-autoplay"
    }
}

private class OpeningFrame(context: android.content.Context) : FrameLayout(context) {
    private var sampledWidth = 0
    private var sampledHeight = 0
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        // Use whole 16x9 units so axes can never scale at different ratios.
        val unit = minOf(width / 16, height / 9)
        getChildAt(0)?.measure(MeasureSpec.makeMeasureSpec(unit * 16, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(unit * 9, MeasureSpec.EXACTLY))
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val child = getChildAt(0) ?: return
        val left = (width - child.measuredWidth) / 2
        val top = (height - child.measuredHeight) / 2
        child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
        if (child.width > 0 && child.height > 0 &&
            (child.width != sampledWidth || child.height != sampledHeight)) {
            sampledWidth = child.width
            sampledHeight = child.height
            Log.i("VesperAwakening", "fit width=$sampledWidth height=$sampledHeight")
        }
    }
}

/** Own exactly one sampled TextureView Surface and one decoder, exclusively on the UI lane. */
private class OpeningPlayback(
    private val view: TextureView,
    startPositionMs: Int,
    private val onRendered: () -> Unit,
    private val exit: (fallback: String?) -> Unit
) : TextureView.SurfaceTextureListener {
    private val handler = Handler(Looper.getMainLooper())
    private var savedPositionMs = startPositionMs.coerceAtLeast(0)
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var positionAvailable = false
    private var active = false
    private var closed = false
    private val loadTimeout = Runnable { finish("first_frame_timeout") }

    init { view.surfaceTextureListener = this }

    fun positionMs(): Int {
        val decoder = player
        return if (positionAvailable && decoder != null) {
            runCatching { decoder.currentPosition }.getOrDefault(savedPositionMs)
        } else savedPositionMs
    }

    fun resume() {
        if (closed || active) return
        active = true
        handler.postDelayed(loadTimeout, FIRST_FRAME_TIMEOUT_MS)
        if (view.isAvailable) view.surfaceTexture?.let(::open)
    }

    fun suspendPlayback() {
        if (!active) return
        active = false
        savedPositionMs = positionMs()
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
        savedPositionMs = positionMs()
        release()
        if (active && !closed) handler.postDelayed(loadTimeout, FIRST_FRAME_TIMEOUT_MS)
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    private fun open(texture: SurfaceTexture) {
        if (closed || !active || player != null) return
        try {
            val renderSurface = Surface(texture).also { surface = it }
            val decoder = MediaPlayer().also { player = it }
            decoder.setSurface(renderSurface)
            view.context.assets.openFd(MASTER_ASSET).use { asset ->
                decoder.setDataSource(asset.fileDescriptor, asset.startOffset, asset.length)
            }
            decoder.setOnPreparedListener { media ->
                if (player === media && active && !closed) {
                    val position = savedPositionMs.coerceAtMost((media.duration - 1).coerceAtLeast(0))
                    Log.i(TAG, "prepared resume_ms=$position")
                    try {
                        if (position > 0) {
                            media.setOnSeekCompleteListener { ready ->
                                if (player === ready && active && !closed) start(ready)
                            }
                            media.seekTo(position.toLong(), MediaPlayer.SEEK_CLOSEST)
                        } else start(media)
                    } catch (_: RuntimeException) { finish("seek_or_start") }
                }
            }
            decoder.setOnInfoListener { media, info, _ ->
                if (player === media && active && !closed &&
                    info == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    handler.removeCallbacks(loadTimeout)
                    Log.i(TAG, "rendered first frame position_ms=${positionMs()}")
                    onRendered()
                }
                false
            }
            decoder.setOnCompletionListener { media ->
                if (player === media && active && !closed) {
                    Log.i(TAG, "completed duration_ms=${media.duration}")
                    finish(null)
                }
            }
            decoder.setOnErrorListener { media, what, extra ->
                if (player === media && active && !closed) finish("decoder_${what}_${extra}")
                true
            }
            decoder.prepareAsync()
        } catch (_: Exception) { finish("open_asset_or_surface") }
    }

    private fun start(media: MediaPlayer) {
        try {
            media.start()
            positionAvailable = true
        } catch (_: RuntimeException) { finish("start") }
    }

    private fun release() {
        handler.removeCallbacks(loadTimeout)
        val decoder = player
        player = null
        positionAvailable = false
        decoder?.release()
        surface?.release()
        surface = null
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
        const val MASTER_ASSET = "vesperwake-opening-cinematic.mp4"
        const val FIRST_FRAME_TIMEOUT_MS = 12_000L
    }
}
