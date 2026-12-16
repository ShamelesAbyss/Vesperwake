package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.*
import android.os.Bundle
import android.util.AtomicFile
import android.view.*
import android.widget.*
import com.shamelessabyss.vesperwake.core.*
import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.*

class MainActivity : Activity() {
    private lateinit var field: Field
    private lateinit var posture: FoldLayout
    private lateinit var glass: GlassSound
    private enum class Panel { CRAFT, SURVEY, MARKS, INFO }
    private var panel: Panel? = null
    private var dialog: AlertDialog? = null

    private fun showPanel(next: Panel) {
        val old=dialog
        old?.setOnDismissListener(null)
        old?.dismiss()
        val builder=AlertDialog.Builder(this)
        when(next) {
            Panel.CRAFT -> builder.setTitle("Fieldwork").setItems(arrayOf(
                "Press stone: 2 earth → 1 stone", "Kindle lumen: 1 moss + 1 stone + 1 lumen → 2 lumen",
                "Mossbound Pick: 1 moss + 2 stone", "Build trail camp: 1 moss + 1 stone",
                "Rest at trail camp")) { _,index ->
                    when(index) {
                        3 -> field.chooseCamp(CampAction.BUILD)
                        4 -> field.chooseCamp(CampAction.REST)
                        else -> field.requestCraft(index)
                    }
                }
                .setNegativeButton("Back",null)
            Panel.SURVEY -> builder.setTitle("A Light to Come Back To").setMessage(field.surveyHint())
                .setPositiveButton("Mark footing") { _,_ -> field.requestTrailmark(0) }
                .setNeutralButton("Manage") { _,_ -> showPanel(Panel.MARKS) }
                .setNegativeButton("Close",null)
            Panel.MARKS -> {
                val pins=field.surveyPins()
                builder.setTitle("Session trailmarks").setNegativeButton("Close",null)
                if(pins.isEmpty()) builder.setMessage("No trailmarks. Mark a spot with solid footing.")
                else builder.setItems(pins.map { "Remove trailmark ${it.id}: ${it.x}, ${it.y}" }.toTypedArray()) { _,index ->
                    field.requestTrailmark(pins[index].id)
                }
            }
            Panel.INFO -> builder.setTitle("Field diagnostics").setMessage(field.diagnostics())
                .setPositiveButton("Close",null).apply {
                    if(BuildConfig.VULKAN_PROBE) setNeutralButton("Check Vulkan support") { _,_-> showVulkanInfo(this@MainActivity) }
                }
        }
        val window=builder.create()
        panel=next; dialog=window
        window.setOnDismissListener {
            if(dialog===window) { dialog=null; panel=null }
        }
        window.show()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        glass = GlassSound(this)
        field = Field(this,glass::play)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val outer = FrameLayout(this).apply {
            setBackgroundColor(0xff181026.toInt())
            setOnApplyWindowInsetsListener { v, insets ->
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    val sides = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    v.setPadding(sides.left, sides.top, sides.right, sides.bottom)
                } else {
                    @Suppress("DEPRECATION")
                    v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                        insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                }
                insets
            }
        }
        val bar = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        val entries=ArrayList<Button>()
        fun rebuild(width:Int) {
            val scale=resources.displayMetrics.density
            val per=if(width<530*scale) 5 else 10
            bar.removeAllViews()
            for (part in entries.chunked(per)) {
                val row=LinearLayout(this)
                for(button in part) {
                    (button.parent as? LinearLayout)?.removeView(button)
                    row.addView(button,LinearLayout.LayoutParams(0,-2,1f))
                }
                bar.addView(row,LinearLayout.LayoutParams(-1,-2))
            }
        }
        fun action(label: String, dir: Int = 0, click: () -> Unit) {
            val b = Button(this).apply {
                text = label
                isAllCaps = false
                minWidth = 0
                setPadding(0, 0, 0, 0)
                setOnClickListener { click() }
                if (dir != 0) setOnTouchListener { _, e ->
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> field.walk.set(dir)
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> field.walk.compareAndSet(dir, 0)
                    }
                    false
                }
            }
            entries.add(b)
        }
        action("Left", -1) { field.nudge.set(-1) }
        action("Right", 1) { field.nudge.set(1) }
        action("Jump") { field.jump.set(1) }
        action("Mine") { field.selectMode(Tile.AIR); field.announceForAccessibility("Mine mode. Hold a nearby tile.") }
        action("Build") {
            field.selectMode(when (field.mode) { Tile.AIR -> Tile.EARTH; Tile.EARTH -> Tile.STONE; Tile.STONE -> Tile.LUMEN; else -> Tile.EARTH })
            field.announceForAccessibility("Build with " + field.mode.name.lowercase())
        }
        action("Craft") { showPanel(Panel.CRAFT) }
        action("Sound") {
            val label=if(glass.toggle()) "Game sound on" else "Game sound off"
            field.announceForAccessibility(label); Toast.makeText(this,label,Toast.LENGTH_SHORT).show()
        }
        action("Guard") { field.guard.set(1) }
        action("Survey") { showPanel(Panel.SURVEY) }
        action("Info") { showPanel(Panel.INFO) }
        rebuild(resources.displayMetrics.widthPixels)
        var lastWidth=resources.displayMetrics.widthPixels
        layout.addOnLayoutChangeListener { _,l,_,r,_,_,_,_,_ ->
            val now=r-l
            if(now>0 && lastWidth!=now) { lastWidth=now; rebuild(now) }
        }
        layout.addView(field, LinearLayout.LayoutParams(-1, 0, 1f))
        layout.addView(bar, LinearLayout.LayoutParams(-1, -2))
        outer.addView(layout,FrameLayout.LayoutParams(-1,-1))
        val notice=TextView(this).apply {
            text="Not enough room to play. Enlarge or unfold the window."
            setTextColor(0xfff9eafa.toInt())
            gravity=Gravity.CENTER
            visibility=View.GONE
        }
        outer.addView(notice,FrameLayout.LayoutParams(-1,-1))
        posture=FoldLayout(this,outer,layout,notice)
        setContentView(outer)
        outer.requestApplyInsets()
        val restored=savedInstanceState?.getString("vesper-active-panel")
        Panel.entries.firstOrNull { it.name==restored && it!=Panel.MARKS }?.let { prior ->
            outer.post { if(!isDestroyed && !isFinishing && dialog==null) showPanel(prior) }
        }
    }
    override fun onSaveInstanceState(state:Bundle) {
        panel?.let { state.putString("vesper-active-panel",it.name) }
        super.onSaveInstanceState(state)
    }
    override fun onStart() { super.onStart(); posture.start() }
    override fun onStop() { posture.stop(); super.onStop() }
    override fun onResume() { super.onResume(); glass.resume(); field.resume() }
    override fun onPause() { field.pause(); glass.pause(); super.onPause() }
    override fun onDestroy() {
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        dialog=null
        field.close(); glass.close()
        super.onDestroy()
    }
}

private const val PERIOD = 16_666_667L
private const val SEED = 237019L
private data class Area(val cols: Int, val rows: Int, val unit: Float)
private data class Edit(val x: Int, val y: Int, val material: Tile)
private data class Dig(val x:Int,val y:Int)
private enum class CampAction { BUILD, REST }
private data class CampRequest(val target:Dig,val action:CampAction)
private data class Frame(val area: Area, val left: Int, val top: Int, val cells: IntArray,
                         val x0: Double, val y0: Double, val x: Double, val y: Double,
                         val time: Long, val earth: Int, val lumen: Int, val moss: Int, val stone: Int, val saveNotice: String?,
                         val clockTicks: Long, val day: Double, val weather: Weather,
                         val animals: List<Sighting>, val reach: ListeningReach?,
                         val upgraded: Boolean, val target: Dig?, val progress: Float,
                         val lights: LightField?, val biome: Biome, val warning: StrikeWarning?,
                         val resolve: Int, val exhausted: Boolean, val reaction: EncounterEvent, val survey: SurveyStep,
                         val pins:List<Trailmark>, val route:TrailRoute?, val surveyLine:SurveyLine?, val camps:List<Dig>)

private class Field(context: Context, private val chime:(GlassCue)->Unit) : View(context) {
    private companion object {
        // One ordered lane for the store. An old Activity's pause save is queued
        // before the replacement Activity's first load, rather than racing it.
        val thread=ScheduledThreadPoolExecutor(1) { work ->
            Thread(work,"vesper-world").apply { isDaemon=true }
        }.also { it.removeOnCancelPolicy=true }
    }
    private var loop: java.util.concurrent.ScheduledFuture<*>? = null
    private val store = AtomicFile(File(context.filesDir, "vesperwake-world-v1.bin"))
    private val edits = ArrayBlockingQueue<Edit>(24)
    private val campRequests=ArrayBlockingQueue<CampRequest>(4)
    @Volatile private var armedCamp:CampAction?=null
    private val frameTimes=FrameWindow()
    private val choreographer=Choreographer.getInstance()
    private val frameCallback=object:Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos:Long) {
            if(!active) return
            frameTimes.frame(frameTimeNanos)
            choreographer.postFrameCallback(this)
        }
    }
    private val recipes = ArrayBlockingQueue<Int>(8)
    private val mining=AtomicReference<Dig?>(null)
    private val mineTap=AtomicReference<Dig?>(null)
    private var pointer=-1
    private var world: Sandbox? = null
    private var time = 0L
    private var savedAt = 0L
    private var lastWildlife = Long.MIN_VALUE
    private var lastReach = Long.MIN_VALUE
    private var animals: List<Sighting> = emptyList()
    private var reach: ListeningReach? = null
    private var guide:SurveyGuide?=null
    private val trailmarks=Trailmarks()
    private val trailRequests=ArrayBlockingQueue<Int>(8)
    private var trailSnapshot:List<Trailmark> = emptyList()
    private var surveyLine:SurveyLine?=null
    private var surveyX=Int.MIN_VALUE
    private var surveyY=Int.MIN_VALUE
    private var surveyTerrain=-1L
    private var surveyTick=-12L
    private val encounter=GlassbackEncounter()
    private var reaction=EncounterEvent.NONE
    private var reactionUntil=0L
    private var saveNotice: String? = null
    private var allowSave = true
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val form = Path()
    private val artwork = FieldArt()
    private var playerFacesLeft = false
    private val caveLight=CaveLightWindow()
    private var skyBiome:Biome?=null
    private val gleams=IntArray(9) { l -> (l*17 shl 24) or 0x9b5ce9 }
    private var sky: Shader? = null
    private val scale = resources.displayMetrics.density
    private val colors = intArrayOf(0, 0xff437e70.toInt(), 0xff4c3255.toInt(), 0xff27233f.toInt(), 0xff472f62.toInt(), 0xff17112a.toInt())
    private val tileKinds = Tile.entries
    @Volatile private var area = Area(10, 10, 24f)
    @Volatile private var latest: Frame? = null
    @Volatile private var active = false
    @Volatile var mode = Tile.AIR; private set
    val walk = AtomicInteger()
    val nudge = AtomicInteger()
    val jump = AtomicInteger()
    val guard = AtomicInteger()

    init {
        isFocusable = true
        contentDescription = "Vesperwake world. Choose Mine or Build, then tap within reach."
    }
    fun requestCraft(index: Int) {
        if (index !in 0..Recipe.entries.size || !recipes.offer(index)) Toast.makeText(context,"Workbench is busy",Toast.LENGTH_SHORT).show()
    }
    fun selectMode(newMode:Tile) {
        armedCamp=null
        mode=newMode; mining.set(null); mineTap.set(null); pointer=-1
    }
    fun chooseCamp(action:CampAction) {
        selectMode(Tile.AIR)
        armedCamp=action
        val text=if(action==CampAction.BUILD) "Tap the empty left tile of a two-tile camp site" else "Tap either tile of your trail camp"
        announceForAccessibility(text)
        Toast.makeText(context,text,Toast.LENGTH_SHORT).show()
    }
    fun surveyPins():List<Trailmark> = latest?.pins ?: emptyList()
    fun requestTrailmark(id:Int) {
        if(!trailRequests.offer(id)) Toast.makeText(context,"Survey queue is busy",Toast.LENGTH_SHORT).show()
    }
    fun surveyHint():String {
        val frame=latest
        val hint=frame?.survey?.hint ?: SurveyStep.EARTH.hint
        val route=frame?.route
        val direction=when {
            route==null && frame?.pins?.isNotEmpty()==true -> "No flat route within 16 tiles."
            route==null -> "Mark safe footing to find your way back."
            route.steps==0 -> "You’re at trailmark ${route.mark.id}."
            else -> "Trailmark ${route.mark.id}: ${route.steps} walking tiles ${if(route.direction<0) "left" else "right"}."
        }
        val bearing=frame?.surveyLine?.let { "\nLit survey line: natural lumen at ${it.oreX}, ${it.oreY}. Not a walking route." } ?: ""
        return "$hint\n\n$direction\nTrailmarks are kept for this play session.$bearing"
    }
    fun diagnostics():String {
        val power=context.getSystemService(android.os.PowerManager::class.java)
        val thermal=if(android.os.Build.VERSION.SDK_INT>=29) power?.currentThermalStatus else null
        val refresh=display?.mode?.refreshRate
        val vkl=context.packageManager.systemAvailableFeatures.firstOrNull {
            it.name==android.content.pm.PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL
        }?.version
        val tail=frameTimes.percentileMs(95)
        return "Renderer: Android Canvas (accelerated: $isHardwareAccelerated)\n" +
            "Display refresh: ${refresh ?: "not reported"} Hz\n" +
            "Thermal status: ${thermal ?: "not reported"}\n" +
            "Android-reported Vulkan level: ${vkl ?: "not reported"}\n" +
            "Frame callback intervals: ${frameTimes.samples} samples; p95 ${if(tail==250) "250+" else tail ?: "not sampled"} ms\n" +
            "Callback pacing is not GPU execution or display presentation timing. No telemetry is sent."
    }
    fun resume() {
        if (active) return
        active = true
        frameTimes.reset()
        choreographer.postFrameCallback(frameCallback)
        loop = thread.scheduleWithFixedDelay({ pulse() }, 0, 8, TimeUnit.MILLISECONDS)
        postInvalidateOnAnimation()
    }
    fun pause() {
        active = false
        choreographer.removeFrameCallback(frameCallback)
        loop?.cancel(false); loop = null
        walk.set(0); nudge.set(0); jump.set(0); guard.set(0); edits.clear(); recipes.clear(); trailRequests.clear(); campRequests.clear(); armedCamp=null; mining.set(null); mineTap.set(null); pointer=-1
        thread.execute { time = 0; save() }
    }
    fun close() { active=false; loop?.cancel(false); loop=null }

    private fun readCandidate(file:File):SaveCandidate {
        if(!file.exists()) return SaveCandidate(false,null)
        val blob=try {
            file.inputStream().use { input ->
                val b=ByteArray(Sandbox.MAX_SAVE_LENGTH+1)
                var pos=0
                while(pos<b.size) {
                    val n=input.read(b,pos,b.size-pos)
                    if(n<=0) break
                    pos+=n
                }
                if(pos>Sandbox.MAX_SAVE_LENGTH) null else b.copyOf(pos)
            }
        } catch(_:Exception) { null }
        return SaveCandidate(true,blob)
    }
    private fun load():Sandbox {
        val file=store.baseFile
        // AtomicFile.openRead() can promote a legacy backup before validation.
        // Inspect candidates without mutating any of them.
        val decision=SaveRecovery.choose(SEED,readCandidate(file),readCandidate(File(file.path+".bak")),File(file.path+".new").exists())
        allowSave=decision.mode.canWrite
        saveNotice=decision.mode.notice
        return decision.world
    }
    private fun save() {
        val g = world ?: return
        if (!allowSave) return
        try {
            val bytes = g.encode()
            val out = store.startWrite()
            try { out.write(bytes); store.finishWrite(out) }
            catch (e: Exception) { store.failWrite(out); throw e }
        } catch (_: Exception) { saveNotice = "Save failed. Previous file retained." }
    }
    private fun pulse() {
        if (!active) return
        val g = world ?: load().also { world = it }
        val journal=guide ?: SurveyGuide(g.count(Tile.EARTH),g.count(Tile.STONE),g.count(Tile.LUMEN)).also { guide=it }
        val now = System.nanoTime()
        if (time == 0L) time = now - PERIOD
        if (now - time < PERIOD) return
        time = max(time, now - PERIOD*4)
        var x0 = g.x; var y0 = g.y; var changed = false
        val oldEpoch = g.terrainEpoch
        while (now - time >= PERIOD) {
            x0 = g.x; y0 = g.y
            repeat(4) {
                val e = edits.poll()
                if(e!=null && !encounter.isExhausted && g.place(e.x,e.y,e.material)) {
                    changed=true; journal.placed(e.material)
                    post { chime(GlassCue.PLACE) }
                }
            }
            recipes.poll()?.let { index ->
                val recipe=Recipe.entries.getOrNull(index)
                val crafted=!encounter.isExhausted && (if(recipe!=null) g.craft(recipe) else g.craftMossboundPick())
                if(crafted && recipe!=null) journal.crafted(recipe,g.count(Tile.LUMEN))
                post {
                    val label=if(crafted) "Crafted " + (recipe?.output?.name?.lowercase() ?: "Mossbound Pick")
                        else "Already crafted, missing materials, or inventory full"
                    Toast.makeText(context,label,Toast.LENGTH_SHORT).show()
                    if(crafted) chime(GlassCue.PLACE)
                }
            }
            val held = walk.get()
            val tap = nudge.getAndSet(0)
            g.tick(Input(if (held != 0) held else tap, jump.getAndSet(0) != 0))
            if(lastWildlife==Long.MIN_VALUE || g.clockTicks-lastWildlife>=12 || changed) {
                animals=Wildlife.nearby(g); lastWildlife=g.clockTicks
            }
            trailRequests.poll()?.let { id ->
                val label=if(id==0) trailmarks.place(g)?.let { "Trailmark ${it.id} placed" }
                    ?: "Find solid footing or remove a trailmark first"
                  else if(trailmarks.remove(id)) "Trailmark $id removed" else "Trailmark already gone"
                trailSnapshot=trailmarks.list()
                post { announceForAccessibility(label); Toast.makeText(context,label,Toast.LENGTH_SHORT).show() }
            }
            val rawEvent=encounter.step(g.clockTicks,g.x,g.y,animals,guard.getAndSet(0)!=0)
            if(rawEvent!=EncounterEvent.NONE) { reaction=rawEvent; reactionUntil=g.clockTicks+100 }
            if(g.clockTicks>=reactionUntil) reaction=EncounterEvent.NONE
            campRequests.poll()?.let { request ->
                val (x,y)=request.target
                val text=if(request.action==CampAction.BUILD) {
                    if(!encounter.isExhausted && g.buildCamp(x,y)) {
                        changed=true; post { chime(GlassCue.PLACE) }; "Trail camp built"
                    } else "Camp needs two supported empty tiles, 1 moss and 1 stone"
                } else {
                    val anchor=if(g.isCamp(x,y)) x else x-1
                    if(encounter.restAtCamp(g,anchor,y,Wildlife.nearby(g))) {
                        reaction=EncounterEvent.RECOVERED; reactionUntil=g.clockTicks+100
                        "Restored your resolve"
                    } else "Rest requires a nearby camp, safe footing and no immediate danger"
                }
                post { announceForAccessibility(text); Toast.makeText(context,text,Toast.LENGTH_SHORT).show() }
            }
            val shortTap=mineTap.getAndSet(null)
            val aim=mining.get() ?: shortTap
            if(aim==null || encounter.isExhausted) g.cancelMining()
            else {
                val was=g.tile(aim.x,aim.y)
                if(g.workMine(aim.x,aim.y)==MineResult.MINED) {
                    changed=true; journal.mined(was,g.count(was))
                    post { chime(if(was==Tile.LUMEN) GlassCue.LUMEN else GlassCue.STONE) }
                }
            }
            time += PERIOD
        }
        val a = area
        val left = floor(g.x).toInt() - a.cols/2
        val top = floor(g.y).toInt() - a.rows/2
        val previous = latest
        val raster = if (!changed && oldEpoch == g.terrainEpoch && previous != null && previous.area == a && previous.left == left && previous.top == top)
            previous.cells else IntArray(a.cols*a.rows) { i -> g.tile(left+i%a.cols, top+i/a.cols).ordinal }
        if (savedAt == 0L) savedAt = now
        if (now - savedAt >= 15_000_000_000L) { save(); savedAt = now }
        if (lastWildlife == Long.MIN_VALUE || g.clockTicks-lastWildlife>=12 || changed) {
            animals=Wildlife.nearby(g); lastWildlife=g.clockTicks
        }
        if (lastReach == Long.MIN_VALUE || g.clockTicks-lastReach>=60 || changed) {
            reach=g.listeningReach(floor(g.x).toInt(),floor(g.y).toInt()); lastReach=g.clockTicks
        }
        val camps=if(previous!=null && raster===previous.cells) previous.camps else buildList {
            for(i in 0 until raster.lastIndex) {
                if(i%a.cols==a.cols-1 || raster[i]!=Tile.STONE.ordinal || raster[i+1]!=Tile.MOSS.ordinal) continue
                val tx=left+i%a.cols; val ty=top+i/a.cols
                if(g.isCamp(tx,ty)) add(Dig(tx,ty))
            }
        }
        val lit=caveLight.sample(g,left,top,a.cols,a.rows)
        val sx=floor(g.x).toInt(); val sy=floor(g.y).toInt()
        if(surveyTerrain!=g.terrainEpoch || ((surveyX!=sx || surveyY!=sy) && g.clockTicks-surveyTick>=12)) {
            surveyLine=g.surveyLine(sx,sy)
            surveyX=sx; surveyY=sy; surveyTerrain=g.terrainEpoch; surveyTick=g.clockTicks
        }
        val dig=mining.get()
        val required=if(dig==null) 0 else g.requiredMiningTicks(g.tile(dig.x,dig.y))
        latest = Frame(a,left,top,raster,x0,y0,g.x,g.y,time,g.count(Tile.EARTH),g.count(Tile.LUMEN),g.count(Tile.MOSS),g.count(Tile.STONE),saveNotice,g.clockTicks,g.dayPhase,g.weatherAt(floor(g.x).toInt()),animals,reach,g.ownsMossboundPick,dig,
            if(required>0) g.miningProgress.toFloat()/required else 0f,lit,RegionClimate.at(floor(g.x).toInt()),encounter.warning,encounter.resolve,encounter.isExhausted,reaction,journal.step,trailSnapshot,if(trailSnapshot.isEmpty()) null else trailmarks.route(g),surveyLine,camps)
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w <= 0 || h <= 0) return
        // The wider display reveals more world instead of enlarging the player.
        val unit = max(20f * scale, max(w/70f, h/50f))
        area = Area(ceil(w/unit).toInt()+4, ceil(h/unit).toInt()+4, unit)
        skyBiome=null
    }
    private fun blend(p: Frame) = ((System.nanoTime()-p.time).toDouble()/PERIOD).coerceIn(0.0,1.0)

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        if (active) postInvalidateOnAnimation()
        val p = latest ?: return
        if(skyBiome!=p.biome || sky==null) {
            skyBiome=p.biome
            sky=LinearGradient(0f,0f,0f,height.toFloat().coerceAtLeast(1f),p.biome.topColor,p.biome.horizon,Shader.TileMode.CLAMP)
        }
        paint.shader = sky
        c.drawRect(0f,0f,width.toFloat(),height.toFloat(),paint)
        paint.shader = null
        val daylight = ((sin(2.0*PI*p.day)+1.0)*.5)
        c.drawColor(((25.0+96.0*(1.0-daylight)).toInt() shl 24) or 0x0a071d)
        val t = blend(p)
        val cx=p.x0+(p.x-p.x0)*t; val cy=p.y0+(p.y-p.y0)*t
        val u=p.area.unit; val mx=width/2f; val my=height/2f
        paint.color=0xfff0dcf3.toInt()
        c.drawCircle(width*.78f,height*.19f,1.72f*u,paint)
        paint.color=0xff18122f.toInt()
        c.drawCircle(width*.78f+.60f*u,height*.19f-.35f*u,1.60f*u,paint)
        artwork.stars(c,width,height,scale,(1.0-daylight*.76).toFloat())
        repeat(2) { band ->
            paint.color = if (band==0) 0xff2e2149.toInt() else 0xff3a2a53.toInt()
            form.rewind(); form.moveTo(0f,height.toFloat())
            for(i in 0..16) {
                val f=i/16f
                val h=(height*(.55+.09*band)+sin(f*13+cx*(.02+band*.016))*u*(2.4+band)).toFloat()
                form.lineTo(f*width,h)
            }
            form.lineTo(width.toFloat(),height.toFloat()); form.close(); c.drawPath(form,paint)
        }
        for(i in p.cells.indices) {
            val tile=p.cells[i]
            val wx=p.left+i%p.area.cols; val wy=p.top+i/p.area.cols
            val intensity=p.lights?.at(wx,wy) ?: 0
            val tx=mx+(p.left+i%p.area.cols-cx).toFloat()*u
            val ty=my+(p.top+i/p.area.cols-cy).toFloat()*u
            if(tile==0) {
                if(wy>13) {
                    paint.color=0xc0161029.toInt()
                    c.drawRect(tx,ty,tx+u+1,ty+u+1,paint)
                }
                if(intensity>0 && wy>3) {
                    paint.color=gleams[intensity]
                    c.drawRect(tx,ty,tx+u+1,ty+u+1,paint)
                }
                continue
            }
            paint.color=colors[tile]
            c.drawRect(tx,ty,tx+u+1,ty+u+1,paint)
            artwork.tileDetails(c,wx,wy,tile,tx,ty,u,i<p.area.cols || p.cells[i-p.area.cols]==0)
            if(intensity>0) {
                paint.color=gleams[intensity]
                c.drawRect(tx,ty,tx+u+1,ty+u+1,paint)
            }
        }
        if (p.weather == Weather.RAIN) {
            paint.color=0x668cbbde
            val h=max(1,height); val w=max(1,width)
            val shift=(p.clockTicks%1800).toInt()
            repeat(48) { i ->
                val rx=((i*109+shift*2)%w).toFloat()
                val ry=((i*173+shift*11)%h).toFloat()
                val tx=floor(cx+(rx-mx)/u).toInt()
                val ty=floor(cy+(ry-my)/u).toInt()
                val ix=tx-p.left; val iy=ty-p.top
                if(ix in 0 until p.area.cols && iy in 0 until p.area.rows) {
                    var open=true
                    for(row in iy downTo 0) if(p.cells[row*p.area.cols+ix]!=0) { open=false; break }
                    if(open) c.drawLine(rx,ry,rx-3*scale,ry+12*scale,paint)
                }
            }
        }
        // Fluorescent veins mark actual sources, while propagation is from the simulation snapshot.
        for(i in p.cells.indices) {
            if(p.cells[i]!=Tile.LUMEN.ordinal) continue
            val tx=mx+(p.left+i%p.area.cols+.5-cx).toFloat()*u
            val ty=my+(p.top+i/p.area.cols+.5-cy).toFloat()*u
            c.save(); c.translate(tx,ty); c.scale(u,u)
            paint.color=0xffe4a3ff.toInt()
            form.rewind(); form.moveTo(0f,-.39f); form.lineTo(.22f,.01f); form.lineTo(-.10f,.34f); form.lineTo(-.24f,-.04f); form.close()
            c.drawPath(form,paint); c.restore()
        }
        for (animal in p.animals) {
            val x=mx+(animal.x+.5-cx).toFloat()*u
            val y=my+(animal.ground-cy).toFloat()*u
            if(x < -u || x > width+u || y < -u || y > height+u) continue
            if(animal.species==Species.MOSSKIPPER) {
                paint.color=0xff8dc7ae.toInt()
                c.drawOval(x-.33f*u,y-.29f*u,x+.25f*u,y-.06f*u,paint)
                c.drawCircle(x+.22f*u,y-.23f*u,.12f*u,paint)
                paint.color=0xffe7ffee.toInt()
                c.drawCircle(x+.25f*u,y-.25f*u,.033f*u,paint)
            } else {
                paint.color=if(animal.intent==Intent.WARN) 0xfff0a47e.toInt() else 0xffa594e7.toInt()
                form.rewind(); form.moveTo(x-.39f*u,y-.03f*u); form.lineTo(x-.22f*u,y-.44f*u)
                form.lineTo(x+.17f*u,y-.55f*u); form.lineTo(x+.40f*u,y-.03f*u); form.close()
                c.drawPath(form,paint)
                paint.color=0xff312741.toInt()
                c.drawCircle(x+.23f*u,y-.19f*u,.06f*u,paint)
            }
        }
        if(p.x != p.x0) playerFacesLeft=p.x<p.x0
        p.warning?.let { strike ->
            val x=mx+(strike.x-cx).toFloat()*u; val y=my+(strike.y-cy).toFloat()*u
            paint.color=0x44f98870
            c.drawCircle(x,y,1.25f*u,paint)
            paint.color=0xfff6a976.toInt()
            paint.style=Paint.Style.STROKE;paint.strokeWidth=2*scale
            c.drawCircle(x,y,1.25f*u,paint);paint.style=Paint.Style.FILL
        }
        for(camp in p.camps) {
            val x=mx+(camp.x-cx).toFloat()*u
            val y=my+(camp.y-cy).toFloat()*u
            paint.color=0xffb87776.toInt()
            form.rewind(); form.moveTo(x-u*.1f,y+u*.2f); form.lineTo(x+u,y-u*.72f)
            form.lineTo(x+u*2.1f,y+u*.2f); form.close()
            c.drawPath(form,paint)
            paint.color=0xffffd58b.toInt()
            c.drawCircle(x+u,y+u*.46f,u*.17f,paint)
        }
        p.surveyLine?.let { line ->
            val x=mx+(line.oreX-cx).toFloat()*u
            val y=my+(line.oreY-cy).toFloat()*u
            if(x in -u..(width+u) && y in -u..(height+u)) {
                paint.color=0xffd7bfff.toInt()
                paint.style=Paint.Style.STROKE; paint.strokeWidth=1.4f*scale
                c.drawRect(x+1,y+1,x+u-1,y+u-1,paint)
                paint.style=Paint.Style.FILL
            }
        }
        for(pin in p.pins) {
            val x=mx+((pin.x+.5-cx)*u).toFloat()
            val y=my+((pin.y+.65-cy)*u).toFloat()
            if(x < -u || y < -u || x > width+u || y > height+u) continue
            paint.color=if(p.route?.mark==pin) 0xffffd787.toInt() else 0xffb2eafb.toInt()
            c.drawRect(x-u*.026f,y-u*.68f,x+u*.026f,y,paint)
            form.rewind(); form.moveTo(x,y-u*.68f); form.lineTo(x+u*.38f,y-u*.58f)
            form.lineTo(x,y-u*.47f); form.close(); c.drawPath(form,paint)
        }
        artwork.surveyor(c,mx,my,u,playerFacesLeft)
        p.target?.let { d ->
            val x=mx+(d.x-cx).toFloat()*u
            val y=my+(d.y-cy).toFloat()*u
            paint.color=0xfff2c68b.toInt(); paint.style=Paint.Style.STROKE; paint.strokeWidth=2*scale
            c.drawRect(x+2,y+2,x+u-2,y+u-2,paint); paint.style=Paint.Style.FILL
            if(p.progress>0) c.drawRect(x+2,y+u-5*scale,x+2+(u-4)*p.progress,y+u-2*scale,paint)
        }
        paint.color=0xfff9eafa.toInt(); paint.textSize=14*scale
        val modeLabel = when(mode) { Tile.AIR -> if(p.upgraded) "Pick equipped" else "Hold to mine"; Tile.LUMEN -> "Build light"; Tile.STONE -> "Build stone"; else -> "Build earth" }
        c.drawText("Vesperwake · Earth ${p.earth} · Lumen ${p.lumen}",10*scale,20*scale,paint)
        c.drawText(p.saveNotice ?: "$modeLabel · Moss ${p.moss} · Stone ${p.stone} · ${if (p.weather==Weather.RAIN) "Rain" else "Clear"}",10*scale,40*scale,paint)
        val warningText=when {
            p.warning!=null -> "Glassback warning: step outside the circle"
            p.exhausted -> "Exhausted. You can still move."
            p.reaction==EncounterEvent.STAGGER -> "Glassback staggered"
            p.reaction==EncounterEvent.DODGE -> "Strike dodged"
            else -> ""
        }
        c.drawText("Resolve ${p.resolve}/3   $warningText",10*scale,100*scale,paint)
        p.reach?.let { c.drawText("Listening Reaches · lumen " + if(it.lightX < p.x) "west" else "east",10*scale,80*scale,paint) }
        c.drawText(if(p.biome==Biome.LANTERNFEN) "Lanternfen" else "Vitrial Steppe",10*scale,60*scale,paint)
    }
    private fun aim(e:MotionEvent,index:Int):Dig? {
        val p=latest ?: return null
        val t=blend(p)
        val x=floor(p.x0+(p.x-p.x0)*t+(e.getX(index)-width/2f)/p.area.unit).toInt()
        val y=floor(p.y0+(p.y-p.y0)*t+(e.getY(index)-height/2f)/p.area.unit).toInt()
        return Dig(x,y)
    }
    override fun onTouchEvent(e:MotionEvent):Boolean {
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pointer=e.getPointerId(0)
                if(mode==Tile.AIR && armedCamp==null) aim(e,0)?.let { mining.set(it); mineTap.set(it) }
            }
            MotionEvent.ACTION_MOVE -> {
                val index=e.findPointerIndex(pointer)
                if(mode==Tile.AIR && armedCamp==null && index>=0) mining.set(aim(e,index))
            }
            MotionEvent.ACTION_CANCEL -> { mining.set(null); mineTap.set(null); pointer=-1 }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                if(e.getPointerId(e.actionIndex)==pointer) {
                    val camp=armedCamp
                    if(camp!=null) {
                        armedCamp=null
                        aim(e,e.actionIndex)?.let { target ->
                            if(!campRequests.offer(CampRequest(target,camp))) announceForAccessibility("Camp queue is busy")
                        }
                    } else if(mode!=Tile.AIR) aim(e,e.actionIndex)?.let { edits.offer(Edit(it.x,it.y,mode)) }
                    mining.set(null); pointer=-1
                    performClick()
                }
            }
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}
