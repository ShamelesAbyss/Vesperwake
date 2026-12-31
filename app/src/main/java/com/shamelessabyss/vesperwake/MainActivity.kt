package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.*
import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.shamelessabyss.vesperwake.core.*
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.*

data class DrawnBell(val tick:Long,val trial:BellView,val x:Float,val y:Float)
data class DrawnPrisma(val tick:Long,val x:Double,val y:Double,val moss:Int,val earth:Int,val stone:Int,val lumen:Int,
    val grounded:Boolean,val terrainSlots:Int,val terrainAndLightBytes:Long,val terrainEpoch:Long,val miningProgress:Float,
    val mineMode:Boolean,val contextual:Boolean,val profile:Int=-1,val nativeSeed:Long=0,
    val wildlife:IntArray?=null,val geology:ByteArray?=null,val fieldLeft:Int=0,val fieldTop:Int=0,val fieldWidth:Int=0,val reflected:ByteArray?=null, val heroSlot:Int=-2,
    val chandelierStage:Int=-1,val solarStage:Int=-1,val weaponDrawn:Boolean=false,val fossilStage:Int=-1,val washStage:Int=-1,
    val velvetDrawn:Boolean=false,val choirStage:Int=-1,
    val understoryStage:Int=-1,val understoryDir:Int=0,val roostQuads:Int=0,val mycelithFrame:Int= -1)

private data class TrailSurveyView(
    val pins:List<Trailmark>,val focused:Int?,val route:TrailRoute?,val bearing:TrailmarkBearing?=null, val arrival:Trailmark?=null,
)
private sealed interface TrailMenuAction {
    data class Follow(val id:Int):TrailMenuAction
    data class Remove(val id:Int):TrailMenuAction
    data object Nearest:TrailMenuAction
}

class MainActivity : Activity(), MenuSaveOwner {
    override fun canReturnToMenu(): Boolean = ::field.isInitialized && !isDestroyed && !isFinishing
    override fun requestMenuSave(returnToMenu: Boolean, done: (Boolean) -> Unit) {
        if (!::field.isInitialized || isDestroyed || isFinishing) {
            done(false)
            return
        }
        val owner=field
        val menu=dialog
        val session=owner.saveSession
        owner.saveNow { ok, notice ->
            runOnUiThread {
                if (isDestroyed || isFinishing || owner!==field || session!=owner.saveSession || dialog!==menu) return@runOnUiThread
                done(ok)
                if (ok && returnToMenu) {
                    dialog?.setOnDismissListener(null)
                    dialog?.dismiss()
                    dialog = null
                    panel = null
                    val intent = android.content.Intent(this, AwakeningActivity::class.java).apply {
                        addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    startActivity(intent)
                    finish()
                } else if (!ok) {
                    Toast.makeText(this, notice, Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    private lateinit var field: Field
    private lateinit var posture: FoldLayout
    private lateinit var glass: GlassSound
    private val stallFlightLog = StallFlightLog()
    @Volatile private var currentPostureLabel = "UNKNOWN"
    @Volatile private var foldTransitionsCount = 0L
    @Volatile private var activeLifecycleState = EidolithNativeRuntime.LIFECYCLE_LOADING
    @Volatile private var coldUploadPending = true
    @Volatile private var saveIoActive = false
    private val lifecycleTransitions = ArrayDeque<String>(32)
    private fun recordLifecycleTransition(type: String, isRealFold: Boolean = false) {
        if (isRealFold) foldTransitionsCount++
        val proof = LongArray(4)
        eidolithRuntime.vulkanProofSnapshot(proof)
        val w = if (::field.isInitialized) field.width else 0
        val h = if (::field.isInitialized) field.height else 0
        val rot = if (android.os.Build.VERSION.SDK_INT >= 30) runCatching { display?.rotation ?: 0 }.getOrDefault(0) else 0
        val entry = "{\"type\":\"$type\",\"ts_ms\":${android.os.SystemClock.elapsedRealtime()}," +
            "\"w\":$w,\"h\":$h,\"rotation\":$rot,\"posture\":\"$currentPostureLabel\"," +
            "\"real_fold\":$isRealFold,\"epoch\":${proof[1]},\"gen\":${proof[2]}}"
        synchronized(lifecycleTransitions) {
            if (lifecycleTransitions.size >= 32) lifecycleTransitions.removeFirst()
            lifecycleTransitions.addLast(entry)
        }
    }
    private fun soundIdFor(cue: GlassCue): Int = when (cue) {
        GlassCue.STEP, GlassCue.STEP_MOSS, GlassCue.STEP_EARTH, GlassCue.STEP_STONE -> EidolithNativeRuntime.SOUND_FOOTSTEP
        GlassCue.JUMP -> EidolithNativeRuntime.SOUND_JUMP
        GlassCue.LAND -> EidolithNativeRuntime.SOUND_LANDING
        GlassCue.STONE, GlassCue.EARTH, GlassCue.MOSS, GlassCue.ATTACK, GlassCue.HIT -> EidolithNativeRuntime.SOUND_MINING_IMPACT
        GlassCue.PLACE, GlassCue.LUMEN, GlassCue.LAMP_SETTLE -> EidolithNativeRuntime.SOUND_PLACEMENT
        GlassCue.UI, GlassCue.UI_BACK -> EidolithNativeRuntime.SOUND_UI_CLICK
        GlassCue.CRAFT -> EidolithNativeRuntime.SOUND_CRAFT
        GlassCue.ECHO, GlassCue.HOME_TONE, GlassCue.CREATURE -> EidolithNativeRuntime.SOUND_ECHO
        GlassCue.ARCH, GlassCue.GUARD, GlassCue.DEFEAT -> EidolithNativeRuntime.SOUND_BELL
        GlassCue.WAY_YOU_MADE -> EidolithNativeRuntime.SOUND_WAY_YOU_MADE
    }
    private fun playCue(cue: GlassCue) {
        if (eidolithRuntime.isAudioActive) {
            val prio = when (cue) {
                GlassCue.ARCH, GlassCue.GUARD, GlassCue.DEFEAT, GlassCue.WAY_YOU_MADE -> 9
                GlassCue.LAND, GlassCue.CRAFT, GlassCue.PLACE -> 7
                GlassCue.UI, GlassCue.UI_BACK -> 4
                else -> 5
            }
            eidolithRuntime.playSound(soundIdFor(cue), prio, 0.72f, 0f, 0f)
        } else {
            glass.play(cue)
        }
    }
    private fun playSpatialCue(cue: GlassCue, dx: Double, dy: Double) {
        if (eidolithRuntime.isAudioActive) {
            eidolithRuntime.playSound(soundIdFor(cue), 6, 0.75f, dx.toFloat(), dy.toFloat())
        } else {
            glass.playAt(cue, dx, dy)
        }
    }
    private fun playEchoCue(tone: Int) {
        if (eidolithRuntime.isAudioActive) {
            eidolithRuntime.playSound(EidolithNativeRuntime.SOUND_ECHO, 7, (0.55f + 0.08f * tone.coerceIn(0, 4)).coerceAtMost(0.95f), 0f, 0f)
        } else {
            glass.echo(tone)
        }
    }
    private fun playLandingCue(velocity: Double) {
        if (eidolithRuntime.isAudioActive) {
            val g = (0.35f + (kotlin.math.abs(velocity).toFloat() * 1.4f)).coerceIn(0.35f, 0.95f)
            eidolithRuntime.playSound(EidolithNativeRuntime.SOUND_LANDING, 7, g, 0f, 0f)
        } else {
            glass.land(velocity)
        }
    }
    private fun updateNativeEnvironment(day: Double, weather: Weather, cave: Boolean, biome: Biome, cue: Moonwake) {
        if (eidolithRuntime.isAudioActive) {
            val biomeId = when {
                cave -> 2
                biome == Biome.LANTERNFEN -> 1
                else -> 0
            }
            val rainPct = if (weather == Weather.RAIN) (if (cave) 35 else 85) else 0
            val ambGainPct = when {
                cave -> 50
                weather == Weather.RAIN -> 65
                else -> 38
            }
            val choice=NightSound.score(day,weather,cave,biome,cue)
            val trackId=choice.id
            val musicGainPct=choice.gain
            eidolithRuntime.setAmbienceState(biomeId, rainPct, cave, ambGainPct)
            eidolithRuntime.setMusicState(trackId, musicGainPct)
        } else {
            glass.environment(day, weather, cave, biome, cue)
        }
    }
    private enum class Panel { CRAFT, BACKPACK, WORKSHOP, SURVEY, MARKS, INFO, CONTROLS, JOURNAL, BLUEPRINT, WORLDS, PAUSE, AUDIO, TOOLS }
    private lateinit var currentSlot:WorldSlot
    private lateinit var slotDirectory:SlotDirectory
    private val handler=android.os.Handler(android.os.Looper.getMainLooper())
    private var panel: Panel? = null
    private var dialog: AlertDialog? = null
    private var scaffoldLease:AtomicBoolean?=null
    private var trailMenuLease:AtomicBoolean?=null
    private var beaconMenuLease:SurveyNoticeLease?=null
    private var nextSaveDocumentRequest=7400
    private data class PendingSaveDocument(val request:Int,val owner:Field,val dialog:AlertDialog,val envelope:ByteArray,val archive:Boolean)
    private var pendingSaveDocument:PendingSaveDocument?=null
    private var saveDocumentSignal:PortableExpeditionDocument.Stop?=null
    private data class PendingImportDocument(val request:Int,val owner:Field,val dialog:AlertDialog)
    private var pendingImportDocument:PendingImportDocument?=null
    private var importDocumentSignal:PortableExpeditionDocument.Stop?=null
    private var importCommitLease:AtomicBoolean?=null
    private var pendingDiagnosticsRequest:Int?=null
    private var pendingDiagnosticsSnapshot:String?=null
    private var lastConfirmedGameplaySnapshot:String?=null
    private val nextEditEventId=java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile private var activeWorldSessionId=0L
    private lateinit var vulkanSurface:EidolithVulkanSurfaceView
    private lateinit var vulkanRecoveryNotice:LinearLayout
    private lateinit var vulkanRecoveryText:TextView
    private var fenUploaded=false
    private var signalClothUploaded=false
    private var groundCoverUploaded=false
    private var mycelithUploaded=false
    private var pearlFrondsUploaded=false
    private var lumenUiAtlas: LumenUiAtlas? = null
    private var hero:HeroIdentity?=null
    private fun uploadPrismaSurveyorAtlasToVulkan() {
        signalClothUploaded=false
        groundCoverUploaded=false
        mycelithUploaded=false
        pearlFrondsUploaded=false
        runCatching {
            val opts = android.graphics.BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
            }
            val base = assets.open(PrismaAtlas.SURVEYOR_ASSET).use {
                android.graphics.BitmapFactory.decodeStream(it, null, opts)
            } ?: return
            val bmp=runCatching { HeroAtlas.dress(base,hero) }.getOrDefault(base)
            if(bmp!==base) base.recycle()
            // Only the copied pixels are needed for the large expanded page.
            // Release the dressed bitmap before conversion, including on failure.
            val page=try {
                if (bmp.width != PrismaAtlas.SURVEYOR_WIDTH || bmp.height != PrismaAtlas.SURVEYOR_HEIGHT) return
                IntArray(TrailSheet.WIDTH*TrailSheet.HEIGHT).also {
                    bmp.getPixels(it,0,TrailSheet.WIDTH,0,0,bmp.width,bmp.height)
                }
            } finally {
                bmp.recycle()
            }
            val sheet=TrailSheet.fieldRgba(page)
            val fitted=GroundCover.install(sheet)
            val woven=SignalCloth.install(sheet)
            // One bounded decode per atlas, never from the render loop.
            val resident=BuildConfig.MYCELITH && runCatching {
                val plain=try { assets.open(MycelithSheet.ASSET.removeSuffix(".gz")) }
                    catch(_:java.io.FileNotFoundException) { null }
                (plain ?: assets.open(MycelithSheet.ASSET)).use {
                    FungalClearing.install(it,sheet,compressed=plain==null)
                }
            }.getOrDefault(false)
            val crowned=resident && PearlFronds.install(sheet)
            val uploaded=eidolithRuntime.uploadSurveyorAtlas(TrailSheet.WIDTH,TrailSheet.HEIGHT,sheet)
            groundCoverUploaded=uploaded && fitted
            signalClothUploaded=uploaded && woven
            mycelithUploaded=uploaded && resident
            pearlFrondsUploaded=uploaded && crowned
        }
    }
    private fun uploadLumenUiAtlasToVulkan(): LumenUiAtlas? = runCatching {
        LumenUiAtlas.bake().also { it.uploadTo(eidolithRuntime) }
    }.getOrNull()

    private fun releaseModalReads() {
        scaffoldLease?.set(false); scaffoldLease=null
        trailMenuLease?.set(false); trailMenuLease=null
        beaconMenuLease?.revoke(); beaconMenuLease=null
    }
    private var deck:NightDeck?=null
    private lateinit var controls:ControlStore
    private var updateHoldTool:((Boolean)->Unit)?=null
    private lateinit var hardware:ExternalControls
    private lateinit var hotbar:Hotbar
    private var stock=Stock()
    private var trackedRecipe:BackpackCatalog.Plan?=null
    private val surveyExhibit by lazy(LazyThreadSafetyMode.NONE) { SurveyTableExhibit.read() }

    private var preparingReport=false

    // Fetch the world on its ordered lane and the host on the main looper.
    // Never accept a late answer from another session or activity.
    internal fun captureRiverReport(done:(String?)->Unit) {
        check(BuildConfig.NIGHTFALL && android.os.Looper.myLooper()==android.os.Looper.getMainLooper())
        val owner=field
        val session=owner.saveSession
        WorldLane.worker.execute {
            val sample=runCatching { owner.riverReportOnLane(session) }.getOrNull()
            handler.post {
                val live=owner===field && !isFinishing && !isDestroyed && owner.saveSession==session
                done(if(live && sample!=null) runCatching {
                    RiverReport.freeze(buildEidolithDiagnosticsJson(),sample)
                }.getOrNull() else null)
            }
        }
    }

    private fun requestRiverReport() {
        if(!BuildConfig.NIGHTFALL || preparingReport || pendingDiagnosticsRequest!=null) return
        val origin=dialog ?: return
        if(panel!=Panel.PAUSE || !ownsModal(origin)) return
        preparingReport=true
        captureRiverReport { report ->
            preparingReport=false
            if(isDestroyed || isFinishing || panel!=Panel.PAUSE || !ownsModal(origin) ||
                activeLifecycleState!=EidolithNativeRuntime.LIFECYCLE_PAUSED_MENU) return@captureRiverReport
            if(report==null || nextSaveDocumentRequest>32000) {
                Toast.makeText(this,"Report unavailable. Reopen the expedition and try again.",Toast.LENGTH_LONG).show()
                return@captureRiverReport
            }
            val request=nextSaveDocumentRequest++
            pendingDiagnosticsSnapshot=report
            pendingDiagnosticsRequest=request
            runCatching { startActivityForResult(RiverReport.document(),request) }.onFailure {
                pendingDiagnosticsRequest=null
                pendingDiagnosticsSnapshot=null
                Toast.makeText(this,"Document picker unavailable. Report was not written.",Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showAboutDialog() {
        val label = applicationInfo.loadLabel(packageManager).toString()
        val reportName=if(BuildConfig.RIVER_REPORT) "QA report" else "gameplay report"
        val msg = "$label\n" +
            "Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_SHORT_SHA})\n" +
            "Flavor: ${BuildConfig.BUILD_FLAVOR_LABEL}\n\n" +
            "Playable profiles:\n" +
            "• Classic — Water Road, Three Waterworks & Chime Spire\n" +
            "• Continental — WorldForge, Ruin Trails & Mineral Progression"
        FieldworkSkin.builder(this)
            .setTitle("About")
            .setMessage(if(BuildConfig.NIGHTFALL)
                msg+"\n\nThe optional $reportName includes timing and live engine counters"+
                    (if(BuildConfig.RIVER_REPORT) " with a world identifier" else "")+
                    ". It stays in the file you choose." else msg)
            .apply {
                if(BuildConfig.NIGHTFALL) setNeutralButton("Save $reportName") { _,_-> requestRiverReport() }
            }
            .setPositiveButton("Close", null)
            .show().also { FieldworkSkin.decorateShown(it) }
    }
    private fun showPanel(next: Panel,workshopPlan:BackpackCatalog.Plan?=null,
                          suggestSwitchbackQuantity:Boolean=false) {
        if(next==Panel.WORLDS) { worldMenu(); return }
        if(next==Panel.MARKS) { showTrailmarks(); return }
        if(next==Panel.BLUEPRINT && !BuildConfig.ENGINEERING_TOOLS) return
        if(next==Panel.INFO && !BuildConfig.ENGINEERING_TOOLS) return
        releaseModalReads()
        field.setMenuOpen(true)
        hardware.reset()
        val old=dialog
        old?.setOnDismissListener(null)
        old?.dismiss()
        val builder=FieldworkSkin.builder(this)
        var pauseSource:AlertDialog?=null
        var packSource:AlertDialog?=null
        var workshopSource:AlertDialog?=null
        val panelOwner=field
        var workshopBody:ScrollView?=null
        when(next) {
            Panel.PAUSE -> {
                val sheet=ExpeditionSheet(this,live={
                    panelOwner===field && panel==Panel.PAUSE && pauseSource?.let(::ownsModal)==true
                }, owner=this)
                sheet.primary { pauseSource?.dismiss() }
                panelOwner.ending()?.let { finale ->
                    sheet.row(finale.title) {
                        replaceDialog(FieldworkSkin.builder(this)
                            .setTitle(finale.title).setMessage(finale.story).setPositiveButton("Keep exploring",null).create())
                    }
                }
                sheet.section("Settings")
                deck?.let { layer -> sheet.row("Edit HUD layout",PauseSeal.LAYOUT,{ replaceDialog(layer.editor(this)) },
                    "HUD style",PauseSeal.STYLE,{ replaceDialog(layer.appearance(this)) }) }
                if(BuildConfig.NIGHTFALL)sheet.row("Targeting profile",PauseSeal.TARGET,{ replaceDialog(field.cursor.settings(this)) },
                    "Combat effects",PauseSeal.EFFECTS,{ replaceDialog(field.huntFeedback.settings(this)) })
                if(BuildConfig.NIGHTFALL)sheet.row("Graphics & performance",PauseSeal.SCENERY) {
                    replaceDialog(field.aion.settings(this))
                }
                sheet.row("Game diagnostics",PauseSeal.DIAGNOSTICS) {
                    val report=GameDiagnostics.open(this,currentPostureLabel,field.movementReading(),
                        field.aion.graphicsLine()+"\n"+field.clearingReading(),runCatching { eidolithRuntime.getBackendInfoJson() }.getOrDefault("{}")) {
                        showPanel(Panel.PAUSE)
                    }
                    replaceDialog(report)
                }
                sheet.row("Controls",PauseSeal.CONTROLS,{ showPanel(Panel.CONTROLS) },"Audio",PauseSeal.AUDIO,{ showPanel(Panel.AUDIO) })
                sheet.section("Expedition",panelOwner.packRoad())
                fun openBook(journal:Boolean) {
                    val pause=pauseSource ?: return
                    if(!BuildConfig.NIGHTFALL || panelOwner.packRoad()?.expedition!=true) {
                        showPanel(if(journal)Panel.JOURNAL else Panel.BACKPACK)
                    } else {
                        showNightPack(destination=if(journal)13 else 11,fromPause=pause)
                    }
                }
                sheet.row("Pack",PauseSeal.PACK,{ openBook(false) },"Workshop",PauseSeal.WORKSHOP,{ showPanel(Panel.WORKSHOP) })
                sheet.row("Journal",PauseSeal.JOURNAL,{ openBook(true) },"Worlds",PauseSeal.WORLDS,{ worldMenu() })
                if(BuildConfig.NIGHTFALL)sheet.row("Save local report",PauseSeal.REPORT) { requestRiverReport() }
                if(BuildConfig.ENGINEERING_TOOLS) {
                    sheet.section("Engineering")
                    sheet.row("Field diagnostics",PauseSeal.DIAGNOSTICS,{ showPanel(Panel.INFO) },"Tool management",PauseSeal.TOOLS,{ showPanel(Panel.TOOLS) })
                    sheet.row("About",PauseSeal.ABOUT) { showAboutDialog() }
                } else {
                    sheet.row("Tools",PauseSeal.TOOLS,{ showPanel(Panel.TOOLS) },"About",PauseSeal.ABOUT,{ showAboutDialog() })
                }
                builder.setTitle("Expedition paused").setView(sheet).setNegativeButton("Close",null)
            }
            Panel.AUDIO -> {
                val editor=AudioEditor(this,glass.readSettings(),glass::resumeAudio)
                builder.setTitle("Audio").setView(editor.scroll)
                    .setPositiveButton("Apply") { _,_ ->
                        val next=editor.result()
                        glass.updateSettings(next)
                        eidolithRuntime.setAudioVolumes(next.master,next.music,next.ambience,next.sfx,!next.enabled,next.creatures)
                    }
                    .setNeutralButton("Sound") { _,_ ->
                        val on=glass.toggle()
                        val cur=glass.readSettings()
                        eidolithRuntime.setAudioVolumes(cur.master,cur.music,cur.ambience,cur.sfx,!on,cur.creatures)
                        field.announceForAccessibility(if(on) "Game sound on" else "Game sound off")
                    }.setNegativeButton("Close",null)
            }
            Panel.TOOLS -> builder.setTitle("Tool management").setItems(arrayOf(
                "Mine · Surveyor pick", "Build earth", "Build moss", "Build stone", "Build lumen")) { _,index ->
                selectTool(arrayOf(Tile.AIR,Tile.EARTH,Tile.MOSS,Tile.STONE,Tile.LUMEN)[index])
            }.setNegativeButton("Close",null)
            Panel.BACKPACK -> {
                field.resetControl()
                val glyph=when(field.mode) {
                    Tile.EARTH->HotbarGlyph.EARTH; Tile.MOSS->HotbarGlyph.MOSS
                    Tile.STONE->HotbarGlyph.STONE; Tile.LUMEN->HotbarGlyph.LUMEN; else->HotbarGlyph.PICK
                }
                val catalog=backpackCatalog()
                val pack=FieldPack.read(catalog,glyph)
                val tracked=trackedRecipe?.let { RecipeTracker.read(catalog,it) }
                val construction=FieldConstruction.TRAIL_CAMP.quote(catalog)
                val step=SwitchbackPacking.read(catalog)
                val owner=field
                val body=ScrollView(builder.context).apply {
                    addView(FieldPackContents(builder.context,pack,tracked,construction,
                        onChooseCamp={
                            val source=packSource
                            if(source!=null && owner===field && ownsModal(source)) {
                                owner.chooseCamp(CampAction.BUILD)
                                hotbar.refresh(stock,owner.mode)
                                source.dismiss()
                            }
                        }, onOpenTrackedRecipe={ plan ->
                            val source=packSource
                            if(source!=null && owner===field && ownsModal(source) && trackedRecipe==plan) {
                                showPanel(Panel.WORKSHOP,plan)
                            }
                        },stepPacking=step,onChooseStep={
                            val source=packSource
                            if(source!=null && owner===field && ownsModal(source)) {
                                owner.chooseSwitchback()
                                source.dismiss()
                            }
                        },onPressStone={
                            val source=packSource
                            if(source!=null && owner===field && ownsModal(source))
                                showPanel(Panel.WORKSHOP,BackpackCatalog.Plan.PRESS_STONE,
                                    suggestSwitchbackQuantity=true)
                        },campGuidance=campMaterialGuidance(catalog),onPressCampStone={
                            val source=packSource
                            if(source!=null && owner===field && ownsModal(source))
                                showPanel(Panel.WORKSHOP,BackpackCatalog.Plan.PRESS_STONE)
                        }) {
                            val source=packSource
                            if(source!=null && owner===field && ownsModal(source)) {
                                showMaterialIndex(owner,owner.materialCards())
                            }
                        }.apply {
                            if(owner.hasPatternBook()) addView(Button(context).apply {
                                text="Find equipment"
                                FieldworkSkin.craftButton(this,true)
                                isAllCaps=false
                                setOnClickListener {
                                    packSource?.let { source ->
                                        if(owner===field && ownsModal(source)) showPatternBook(owner,source)
                                    }
                                }
                            },0)
                            hero?.let { person ->
                                val size=(116*resources.displayMetrics.density).roundToInt()
                                addView(HeroPreview(context,HeroAtlas.base(context)).apply { show(person) },
                                    0,LinearLayout.LayoutParams(-1,size))
                                addView(TextView(context).apply {
                                    text=person.name
                                    gravity=Gravity.CENTER
                                    textSize=18f
                                    setTextColor(FieldworkSkin.amber)
                                },1)
                            }
                        })
                }
                builder.setTitle(FieldPack.TITLE).setView(body).setNegativeButton("Close",null)
                    .setNeutralButton("Equip from pack") { origin,_-> if(ownsModal(origin)) showPackEquip() }
                    .setPositiveButton("Workshop") { origin,_-> if(ownsModal(origin)) showPanel(Panel.WORKSHOP) }
            }
            Panel.WORKSHOP -> {
                field.resetControl()
                val snapshot=backpackCatalog()
                val owner=field
                val body=workshopContent(builder.context,snapshot,owner.lastWorkshopReceipt(),
                    suggestSwitchbackQuantity=suggestSwitchbackQuantity &&
                        workshopPlan==BackpackCatalog.Plan.PRESS_STONE,
                    minerals=MineralStock.read(owner.readMineralState(),snapshot.material(Tile.STONE)?.count ?: -1),
                    vaultTool=if(workshopPlan==null)owner.workshopVaultTool() else null,
                    onMineral={ recipe ->
                        val source=workshopSource
                        if(source!=null && dialog===source && source.isShowing) {
                            source.dismiss()
                            owner.craftMineralTool(recipe)
                        }
                    }) { plan,amount ->
                    val source=workshopSource
                    if(source!=null && dialog===source && source.isShowing) {
                        source.dismiss()
                        owner.requestCraft(plan,amount)
                    }
                }
                workshopBody=body
                builder.setTitle("Workshop").setView(body).setNegativeButton("Close",null)
                    .setNeutralButton(FieldPack.TITLE) { origin,_-> if(ownsModal(origin)) showPanel(Panel.BACKPACK) }
                    .setPositiveButton(if(trackedRecipe==null) "Track recipe" else "Change tracked recipe") { origin,_->
                        if(ownsModal(origin)) showRecipeTracking()
                    }
            }
            Panel.CRAFT -> {
                val owner=field
                val rows=listOf(
                    FieldworkChoice("Press stone: 2 earth → 1 stone",BackpackCatalog.Plan.PRESS_STONE),
                    FieldworkChoice("Kindle lumen: 1 moss + 1 stone + 1 lumen → 2 lumen",BackpackCatalog.Plan.KINDLE_LUMEN),
                    FieldworkChoice("Mossbound Pick: 1 moss + 2 stone",BackpackCatalog.Plan.MOSSBOUND_PICK),
                    FieldworkChoice("Build trail camp: 1 moss + 1 stone"), FieldworkChoice("Rest at trail camp"),
                    FieldworkChoice("Pilot Cut: clear two supported stone tiles · 1 moss"),
                    FieldworkChoice("Fault Listening: read a deep stone seam"), FieldworkChoice("The Bell Below: awaken at a placed lamp"))
                val choices=if(owner.wispsAvailable) rows+FieldworkChoice("Lumen Wisp: 1 carried Lumen · temporary light") else rows
                val options=choices+FieldworkChoice("Switchback Step: 3 Stone · two treads")
                builder.setTitle("Fieldwork").setAdapter(FieldworkRows(builder.context,options,backpackCatalog())) { origin,index ->
                    if(owner===field && ownsModal(origin)) when(index) {
                        choices.size -> owner.chooseSwitchback()
                        3 -> owner.chooseCamp(CampAction.BUILD)
                        4 -> owner.chooseCamp(CampAction.REST)
                        5 -> owner.chooseCamp(CampAction.PILOT)
                        6 -> owner.chooseCamp(CampAction.PROSPECT)
                        7 -> owner.chooseCamp(CampAction.BELL)
                        8 -> if(owner.wispsAvailable) owner.chooseCamp(CampAction.WISP) else Unit
                        else -> owner.requestCraft(index)
                    }
                }.setNegativeButton("Back",null)
                    .setNeutralButton(FieldPack.TITLE) { origin,_-> if(ownsModal(origin)) showPanel(Panel.BACKPACK) }
            }
            Panel.SURVEY -> builder.setTitle("A Light to Come Back To").setMessage(field.surveyHint())
                .setPositiveButton("Mark footing") { _,_ -> field.requestTrailmark(0) }
                .setNeutralButton("Manage") { _,_ -> showPanel(Panel.MARKS) }
                .setNegativeButton("Close",null)
            Panel.MARKS -> Unit // Routed above to the owned trailmark panel.
            Panel.INFO -> {
                val backendJson=eidolithRuntime.getBackendInfoJson()
                val prePanelSnapshot=buildEidolithDiagnosticsJson()
                if(runCatching { org.json.JSONObject(backendJson).optJSONObject("lumen")?.optBoolean("proven_direct_vulkan",false) ?: false }.getOrDefault(false)) {
                    lastConfirmedGameplaySnapshot=prePanelSnapshot
                }
                val summary=runCatching {
                    val root=org.json.JSONObject(backendJson)
                    val lumen=root.optJSONObject("lumen") ?: root
                    val active=lumen.optString("active_backend","SURFACE_UNAVAILABLE")
                    val proven=lumen.optBoolean("proven_direct_vulkan",false)
                    val genFrames=lumen.optLong("frames_presented_this_gen",0L)
                    val totalFrames=lumen.optLong("frames_presented",0L)
                    val gpuUs=lumen.opt("gpu_pass_us")?.toString() ?: "unmeasured"
                    val acqUs=lumen.optLong("acquire_us",0L)
                    val subUs=lumen.optLong("submit_us",0L)
                    val presUs=lumen.optLong("present_us",0L)
                    val uncertain=lumen.optBoolean("retirement_uncertain",false)
                    val reason=lumen.optString("fallback_reason","unknown")
                    val reqEpoch=lumen.optLong("request_epoch",0L)
                    val surfGen=lumen.optLong("surface_generation",0L)
                    "Build: ${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_FLAVOR_LABEL} / ${BuildConfig.GIT_SHORT_SHA})\nEIDOLITH backend: $active (proven=$proven, epoch=$reqEpoch, gen=$surfGen, genFrames=$genFrames, totalFrames=$totalFrames, gpu_us=$gpuUs, acq=${acqUs}us, sub=${subUs}us, pres=${presUs}us, uncertain=$uncertain, reason=$reason)\n${field.kotlinTimingSummary()}"
                }.getOrDefault("EIDOLITH backend: SURFACE_UNAVAILABLE (parse_error)")
                val report="$summary\n"+field.diagnostics()+"\n"+glass.diagnostics()
                builder.setTitle("Field diagnostics")
                .setPositiveButton("Close",null).setNegativeButton("Controls") { _,_-> showPanel(Panel.CONTROLS) }.apply {
                    val actions=LinearLayout(this@MainActivity).apply {
                        orientation=LinearLayout.VERTICAL
                        val pad=(16*resources.displayMetrics.density).toInt()
                        setPadding(pad,pad/2,pad,pad/2)
                    }
                    val copy=Button(this@MainActivity).apply {
                        text="Copy diagnostics"
                        FieldworkSkin.craftButton(this)
                        isAllCaps=false
                        setOnClickListener {
                            val manager=getSystemService(android.content.ClipboardManager::class.java)
                            if(manager!=null) {
                                manager.setPrimaryClip(android.content.ClipData.newPlainText("Vesperwake diagnostics",report))
                                text="Diagnostics copied"
                                announceForAccessibility("Diagnostics copied")
                            } else {
                                text="Clipboard unavailable"
                            }
                        }
                    }
                    val exportJson=Button(this@MainActivity).apply {
                        text="Export EIDOLITH Diagnostics"
                        FieldworkSkin.craftButton(this)
                        isAllCaps=false
                        setOnClickListener {
                            if(nextSaveDocumentRequest>32000) {
                                text="Too many export requests in this session"
                                return@setOnClickListener
                            }
                            val req=nextSaveDocumentRequest++
                            pendingDiagnosticsRequest=req
                            // Capture immutable pre-picker snapshot BEFORE Android opens ACTION_CREATE_DOCUMENT.
                            pendingDiagnosticsSnapshot=prePanelSnapshot
                            activeLifecycleState = EidolithNativeRuntime.LIFECYCLE_DOCUMENT_PICKER
                            eidolithRuntime.setLifecycleState(EidolithNativeRuntime.LIFECYCLE_DOCUMENT_PICKER)
                            val intent=android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT).apply {
                                addCategory(android.content.Intent.CATEGORY_OPENABLE)
                                type="application/json"
                                putExtra(android.content.Intent.EXTRA_TITLE,"eidolith-diagnostics-v${BuildConfig.VERSION_NAME}.json")
                            }
                            runCatching { startActivityForResult(intent,req) }.onFailure {
                                pendingDiagnosticsRequest=null
                                text="Document picker unavailable"
                            }
                        }
                    }
                    actions.addView(copy)
                    actions.addView(exportJson)
                    if(BuildConfig.DEBUG) {
                        val row=LinearLayout(this@MainActivity).apply { orientation=LinearLayout.HORIZONTAL }
                        for((label, bit) in listOf("Terr" to 1, "Act" to 2, "FX" to 4, "HUD" to 8)) {
                            row.addView(CheckBox(this@MainActivity).apply {
                                text=label
                                isChecked=(field.qaPassMask and bit)!=0
                                setOnCheckedChangeListener { _, checked ->
                                    field.qaPassMask=if(checked) field.qaPassMask or bit else field.qaPassMask and bit.inv()
                                }
                            })
                        }
                        actions.addView(row)
                    }
                    // Two independent AlertDialog panels can allocate all height
                    // to the long report on a cover display. Keep the controls
                    // reachable and let the report scroll with them.
                    actions.addView(TextView(this@MainActivity).apply {
                        text=report
                        setTextIsSelectable(true)
                    })
                    setView(ScrollView(this@MainActivity).apply { addView(actions) })
                    if(BuildConfig.WSI_PREVIEW) setNeutralButton("Vulkan atlas") { _,_ ->
                        val open=android.content.Intent().setClassName(packageName,"com.shamelessabyss.vesperwake.WsiPreviewActivity")
                        open.putExtra("vesper-wsi-atlas",true)
                        startActivity(open)
                    } else if(BuildConfig.VULKAN_PROBE) setNeutralButton("Check Vulkan support") { _,_-> showVulkanInfo(this@MainActivity) }
                    else setNeutralButton("Journal") { _,_-> showPanel(Panel.JOURNAL) }
                }
            }
            Panel.JOURNAL -> {
                val owner=field
                val notes=listOf(WorkshopJournal.page,ExpeditionJournal.saveCopy)+owner.journal()
                val includeScaffold=BuildConfig.ENGINEERING_TOOLS && owner.hasFirstLightScaffold
                val names=buildList {
                    add(FIRST_SHIFT_TITLE)
                    if(includeScaffold) add(SCAFFOLD_JOURNAL_ROW)
                    notes.forEach { add(it.title) }
                }
                builder.setTitle("Field journal").setItems(names.toTypedArray()) { origin,index ->
                    if(owner===field && ownsModal(origin)) {
                        when {
                            index==0 -> showFirstFieldShift()
                            includeScaffold && index==1 -> showScaffoldCheck()
                            else -> notes.getOrNull(index-if(includeScaffold) 2 else 1)?.let(::showJournalNote)
                        }
                    }
                }.setNegativeButton("Close",null)
                    .setPositiveButton("Echo · 1 lumen") { origin,_ -> if(ownsModal(origin)) field.requestEcho() }
                if(BuildConfig.ENGINEERING_TOOLS) builder.setNeutralButton("Survey table") { origin,_->if(ownsModal(origin)) showPanel(Panel.BLUEPRINT) }
            }
            Panel.BLUEPRINT -> builder.setTitle("Field blueprint")
                .setView(surveyTablePanel(builder.context,surveyExhibit))
                .setNegativeButton("Close",null)
                .setNeutralButton("Journal") { _,_-> showPanel(Panel.JOURNAL) }
            Panel.WORLDS -> Unit
            Panel.CONTROLS -> {
                val current=controls.read()
                val content=ControlsEditor(this,current)
                if(BuildConfig.NIGHTFALL) content.addNightOptions(field.currentZoom(),field.width>=600*resources.displayMetrics.density)
                builder.setTitle("Mobile controls").setView(content.scroll)
                    .setPositiveButton("Apply") { _,_ -> controls.write(content.result())
                        if(BuildConfig.NIGHTFALL) field.changeZoom(content.applyNightOptions())
                        applyControlProfile() }
                    .setNeutralButton("Defaults") { _,_ -> controls.write(if(BuildConfig.NIGHTFALL) ControlProfile(fixed=false,dragAnywhere=true,pinch=true,immersive=true) else ControlProfile())
                        if(BuildConfig.NIGHTFALL) field.changeZoom(content.resetNightOptions())
                        applyControlProfile() }
                    .setNegativeButton("Cancel",null)
            }
        }
        playCue(GlassCue.UI)
        val window=builder.create()
        if(next==Panel.PAUSE) pauseSource=window
        if(next==Panel.BACKPACK) packSource=window
        if(next==Panel.WORKSHOP) workshopSource=window
        presentModal(window,next)
        if(next==Panel.WORKSHOP && workshopPlan!=null) workshopBody?.let { body ->
            requestWorkshopRecipeReveal(body,workshopPlan) { panelOwner===field && ownsModal(window) }
        }
        if(next==Panel.SURVEY) {
            val owner=field
            val lease=SurveyNoticeLease()
            beaconMenuLease=lease
            owner.readBeaconBearing(lease) { bearing,shown ->
                if(owner===field && ownsModal(window) && lease.isOpen()) {
                    window.setMessage(owner.surveyHint()+"\n\n"+bearing)
                    shown()
                }
            }
        }
    }
    private fun backpackCatalog()=BackpackCatalog.fromStock(stock.earth,stock.moss,stock.stone,stock.lumen,stock.pick)

    private fun showPatternBook(owner:Field,origin:AlertDialog) {
        owner.readPatternBook { sid,page ->
            if(owner!==field || !ownsModal(origin)) return@readPatternBook
            lateinit var window:AlertDialog
            val browser=PatternBrowser(this,page) { id ->
                if(owner===field && ownsModal(window)) {
                    owner.selectPattern(sid,page[1],id,id==page[2])
                    window.dismiss()
                }
            }
            window=FieldworkSkin.builder(this)
                .setTitle("Equipment patterns").setView(browser)
                .setNegativeButton("Close",null)
                .setPositiveButton("Pack") { source,_ ->
                    if(owner===field && ownsModal(source)) showPanel(Panel.BACKPACK)
                }.create()
            origin.setOnDismissListener(null)
            origin.dismiss()
            presentModal(window,Panel.BACKPACK)
        }
    }

    private fun showMaterialIndex(owner:Field,cards:List<MaterialInspection.Card>?,startOn:Tile?=null) {
        val inspector=materialInspectorDialog(this,cards,
            owns={ origin -> owner===field && ownsModal(origin) },
            returnToPack={ showPanel(Panel.BACKPACK) },
            startOn=startOn,chooseTracking={ card -> showMaterialRecipeTracking(owner,card.tile) })
        // Index and details share this exact owner. Recreate returns to the Field Pack.
        dialog?.setOnDismissListener(null); dialog?.dismiss()
        presentModal(inspector,Panel.BACKPACK)
    }

    private fun showMaterialRecipeTracking(owner:Field,tile:Tile) {
        if(owner!==field) return
        val related=owner.materialCards()?.firstOrNull { it.tile==tile }?.links?.map { it.formula.plan }.orEmpty()
        if(related.isEmpty()) return
        val back={ if(owner===field) showMaterialIndex(owner,owner.materialCards(),tile) }
        val chooser=recipeTrackingDialog(this,trackedRecipe,
            owns={ origin -> owner===field && ownsModal(origin) },
            apply={ plan ->
                if(plan!=null && plan in related && owner===field) {
                    trackedRecipe=plan
                    showPanel(Panel.BACKPACK)
                }
            },cancel=back,related=related)
        chooser.setOnCancelListener {
            if(!isDestroyed && !isFinishing && owner===field && dialog===chooser) back()
        }
        dialog?.setOnDismissListener(null); dialog?.dismiss()
        presentModal(chooser,Panel.BACKPACK)
        chooser.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=false
    }

    private fun showRecipeTracking() {
        val owner=field
        val chooser=recipeTrackingDialog(
            this,
            trackedRecipe,
            owns={ origin -> owner===field && ownsModal(origin) },
            apply={ plan ->
                trackedRecipe=plan
                showPanel(Panel.BACKPACK)
            },
            cancel={ showPanel(Panel.WORKSHOP) }
        )
        dialog?.setOnDismissListener(null); dialog?.dismiss()
        // An in-progress choice is intentionally lost on screen/world recreation.
        presentModal(chooser,Panel.WORKSHOP)
        chooser.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=false
    }

    /** A confirmed mode change only; no inventory or world mutation. */
    private fun showPackEquip() {
        val owner=field
        val chooser=packEquipDialog(
            this,
            QuickUseChoices.options(owner.mode,stock.earth,stock.moss,stock.stone,stock.lumen),
            stock.pick,
            owns={ origin -> owner===field && ownsModal(origin) },
            equip={ tile ->
                selectTool(tile)
                showPanel(Panel.BACKPACK)
            },
            cancel={ showPanel(Panel.BACKPACK) }
        )
        // Native Back and outside cancellation discard the draft as the Cancel button does.
        chooser.setOnCancelListener {
            if(!isDestroyed && !isFinishing && owner===field && dialog===chooser) showPanel(Panel.BACKPACK)
        }
        dialog?.setOnDismissListener(null); dialog?.dismiss()
        // Recreate returns to the Pack, not to a partly confirmed chooser.
        presentModal(chooser,Panel.BACKPACK)
        chooser.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=false
    }

    private fun replaceTrailmarkDialog(window:AlertDialog) {
        dialog?.setOnDismissListener(null); dialog?.dismiss()
        presentModal(window,Panel.MARKS)
    }

    private fun showTrailmarks(action:TrailMenuAction?=null) {
        val owner=field
        val loading=FieldworkSkin.builder(this).setTitle("Session trailmarks")
            .setMessage("Reading current trailmarks…").setNegativeButton("Close",null)
            .setNeutralButton("Worlds") { origin,_->if(ownsModal(origin)) worldMenu() }.create()
        replaceTrailmarkDialog(loading)
        val lease=AtomicBoolean(true)
        trailMenuLease=lease
        owner.readTrailmarks(lease,action) { view,notice ->
            if(!lease.get() || owner!==field || !ownsModal(loading)) return@readTrailmarks
            val menu=FieldworkSkin.builder(this).setTitle("Session trailmarks").setNegativeButton("Close",null)
                .setNeutralButton("Worlds") { origin,_->if(ownsModal(origin)) worldMenu() }
                .setPositiveButton("Survey") { origin,_->if(ownsModal(origin)) showPanel(Panel.SURVEY) }
            if(view.pins.isEmpty()) menu.setMessage("No trailmarks. Mark a spot with solid footing.")
            else {
                val nearest=if(view.focused==null) "Nearest mark · active" else "Use nearest mark"
                val labels=listOf(nearest)+view.pins.map { pin ->
                    "Trailmark ${pin.id}: ${pin.x}, ${pin.y}"+if(view.focused==pin.id) " · following" else ""
                }
                menu.setItems(labels.toTypedArray()) { origin,index ->
                    if(owner===field && ownsModal(origin)) {
                        if(index==0) showTrailmarks(TrailMenuAction.Nearest)
                        else view.pins.getOrNull(index-1)?.let { trailmarkActions(owner,it) }
                    }
                }
            }
            val ready=menu.create()
            replaceTrailmarkDialog(ready)
            if(notice!=null && ownsModal(ready)) ready.window?.decorView?.announceForAccessibility(notice)
        }
    }

    private fun trailmarkActions(owner:Field,pin:Trailmark) {
        val target=FieldworkSkin.builder(this).setTitle("Trailmark ${pin.id}")
            .setMessage("Map tile ${pin.x}, ${pin.y}. Guidance checks flat footing only.")
            .setNegativeButton("Back") { origin,_->if(owner===field && ownsModal(origin)) showTrailmarks() }
            .setPositiveButton("Follow") { origin,_->if(owner===field && ownsModal(origin)) showTrailmarks(TrailMenuAction.Follow(pin.id)) }
            .setNeutralButton("Remove") { origin,_->if(owner===field && ownsModal(origin)) showTrailmarks(TrailMenuAction.Remove(pin.id)) }
            .create()
        replaceTrailmarkDialog(target)
    }

    private fun presentModal(window:AlertDialog,next:Panel) {
        releaseModalReads()
        field.setMenuOpen(true)
        activeLifecycleState = EidolithNativeRuntime.LIFECYCLE_PAUSED_MENU
        eidolithRuntime.setLifecycleState(EidolithNativeRuntime.LIFECYCLE_PAUSED_MENU)
        panel=next; dialog=window
        window.setOnDismissListener {
            if(dialog===window) {
                releaseModalReads()
                dialog=null; panel=null
                field.setMenuOpen(false)
                activeLifecycleState = EidolithNativeRuntime.LIFECYCLE_ACTIVE_PLAY
                eidolithRuntime.setLifecycleState(EidolithNativeRuntime.LIFECYCLE_ACTIVE_PLAY)
            }
        }
        try {
            window.show()
            FieldworkSkin.decorateShown(window)
            // A fresh dialog owns focus. Retain the field's immersive mode
            // so Android does not slide the controls when switching sheets.
            if(BuildConfig.NIGHTFALL && android.os.Build.VERSION.SDK_INT>=30 &&
                controls.read().immersive) {
                window.window?.insetsController?.let {
                    it.systemBarsBehavior=WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    it.hide(WindowInsets.Type.systemBars())
                }
            }
        } catch(t:RuntimeException) {
            if(dialog===window) {
                dialog=null; panel=null
                field.setMenuOpen(false)
            }
            throw t
        }
    }
    private fun slotPrefs()=expeditionPreferences(this)
    private fun replaceDialog(view:AlertDialog) {
        field.setMenuOpen(true)
        dialog?.setOnDismissListener(null); dialog?.dismiss()
        presentModal(view,Panel.WORLDS)
    }
    private fun worldMenu() {
        hardware.reset()
        ExpeditionLibrary(this,slotDirectory,currentSlot,::replaceDialog,::ownsModal,
            ::selectWorld,::openSaveImport,::showExportSources).show()
    }

    private fun showExportSources() {
        val waiting=FieldworkSkin.builder(this).setTitle("Export save copy")
            .setMessage("Checking saved expeditions…")
            .setNegativeButton("Back") { origin,_->if(ownsModal(origin)) worldMenu() }.create()
        replaceDialog(waiting)
        WorldLane.worker.execute {
            val wardrobe=HeroWardrobe(this)
            val available=runCatching { slotDirectory.slots() }.getOrDefault(emptyList()).mapNotNull { slot ->
                runCatching { ExpeditionExport.candidate(slotDirectory,wardrobe.listing(slot)) }.getOrNull()
            }
            handler.post {
                if(!ownsModal(waiting)) return@post
                if(available.isEmpty()) {
                    saveExportResult("No saved expedition is available to export. Nothing was copied.")
                    return@post
                }
                val labels=available.map { it.label }.toTypedArray()
                replaceDialog(FieldworkSkin.builder(this).setTitle("Choose an expedition")
                    .setItems(labels) { origin,i->
                        if(ownsModal(origin)) reviewSaveExport(available[i])
                    }
                    .setNegativeButton("Back") { origin,_->if(ownsModal(origin)) worldMenu() }.create())
            }
        }
    }

    private fun reviewSaveExport(choice:ExpeditionExport) {
        if(!choice.archiveOnly)return confirmSaveExport(choice)
        val waiting=FieldworkSkin.builder(this).setTitle("Continental archive")
            .setMessage("Checking the last committed save and its Hero history…")
            .setNegativeButton("Cancel",null).create()
        replaceDialog(waiting)
        WorldLane.worker.execute {
            val review=runCatching { choice.review(slotDirectory,HeroWardrobe(this)) }.getOrNull()
            handler.post {
                if(!ownsModal(waiting))return@post
                if(review!=null)confirmSaveExport(review)
                else saveExportResult("This world cannot be archived. Permanent Death histories, unreadable saves and interrupted writes are excluded. No file was created.")
            }
        }
    }

    private fun confirmSaveExport(preview:ExpeditionExport) {
        val text=preview.archive?.let { archive ->
            "Archive only · ${preview.item.caption}\nSeed ${archive.seed} · Profile ${archive.profile}\n" +
                "World ID ${archive.id}\n${archive.saveBytes} bytes · ${archive.ticks} ticks\n\n" +
                "This ZIP preserves the last saved expedition and its checksum. It cannot be restored into a playable slot. " +
                "Unsaved changes and the Hero roster are excluded.\n\n" +
                "Choose a new local file. You can move it off-device afterward. Opening the picker ends active Bell trials and temporary Wisps."
        } ?: ("Copy the last committed save for seed ${preview.seed}. Current unsaved changes are not included. " +
                "Create a new file on this device for an offline copy. Do not choose Replace. " +
                "The picker pauses play, ending active Bell trials and temporary Wisps.")
        replaceDialog(FieldworkSkin.builder(this).setTitle("Export ${preview.source.displayName}")
            .setMessage(text)
            .setNegativeButton("Cancel") { origin,_->if(ownsModal(origin)) worldMenu() }
            .setPositiveButton("Choose file") { origin,_->if(ownsModal(origin)) prepareSaveDocument(preview) }
            .create())
    }

    @Suppress("DEPRECATION")
    private fun prepareSaveDocument(preview:ExpeditionExport) {
        if(PortableExpeditionDocument.busy()) {
            saveExportResult("The previous document provider is still closing. Your worlds are safe.")
            return
        }
        if(pendingSaveDocument!=null || saveDocumentSignal!=null) return
        if(nextSaveDocumentRequest>32000) {
            saveExportResult("This session cannot open another file picker. Close and reopen Vesperwake.")
            return
        }
        val owner=field
        val waiting=FieldworkSkin.builder(this).setTitle("Export save copy")
            .setMessage("Choose where to create the copy. Export does not overwrite world saves.")
            .setNegativeButton("Stop export",null).setCancelable(false).create()
        replaceDialog(waiting)
        waiting.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            if(ownsModal(waiting)) stopSaveExport(waiting,"Export stopped. Export did not replace any world save.")
        }
        WorldLane.worker.execute {
            // Pin before the system picker pauses this Activity and may cause a later autosave.
            val saved=runCatching { preview.document(slotDirectory,HeroWardrobe(this)) }.getOrNull()
            handler.post {
                if(owner!==field || !ownsModal(waiting)) return@post
                if(saved==null) {
                    saveExportResult("The save no longer matches the reviewed snapshot. Reopen Expeditions and try again.")
                    return@post
                }
                val request=nextSaveDocumentRequest++
                pendingSaveDocument=PendingSaveDocument(request,owner,waiting,saved,preview.archiveOnly)
                try {
                    startActivityForResult(PortableExpeditionDocument.createIntent(preview.filename,preview.archiveOnly),request)
                } catch(_:android.content.ActivityNotFoundException) {
                    pendingSaveDocument=null
                    saveExportResult("No system file picker is available. No copy was written.")
                } catch(_:SecurityException) {
                    pendingSaveDocument=null
                    saveExportResult("Android did not allow a system file picker. No copy was written.")
                }
            }
        }
    }

    @Deprecated("Uses the platform Activity result to avoid a storage-permission dependency")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:android.content.Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        val diagReq=pendingDiagnosticsRequest
        if(diagReq!=null && diagReq==requestCode) {
            pendingDiagnosticsRequest=null
            val prePickerJson=pendingDiagnosticsSnapshot
            pendingDiagnosticsSnapshot=null
            if(resultCode!=RESULT_OK) {
                Toast.makeText(this,"Diagnostics export canceled",Toast.LENGTH_SHORT).show()
                return
            }
            val uri=data?.data ?: run {
                Toast.makeText(this,"No document URI returned",Toast.LENGTH_SHORT).show()
                return
            }
            if(BuildConfig.NIGHTFALL) {
                val context=applicationContext
                Thread {
                    val ok=prePickerJson!=null && RiverReport.writeAndVerify(context.contentResolver,uri,prePickerJson)
                    handler.post {
                        Toast.makeText(context,if(ok) "Report saved and verified." else
                            "Could not verify the report. Check the selected file.",Toast.LENGTH_LONG).show()
                    }
                }.start()
                return
            }
            // Write immutable pre-picker snapshot; record post-picker state separately without overwriting it.
            val exportObj=runCatching { org.json.JSONObject(prePickerJson ?: buildEidolithDiagnosticsJson()) }
                .getOrElse { org.json.JSONObject() }
            exportObj.put("snapshot_stage", if(prePickerJson!=null) "pre_picker_immutable" else "post_picker_fallback")
            exportObj.put("post_picker_backend", runCatching { org.json.JSONObject(eidolithRuntime.getBackendInfoJson()) }.getOrElse { org.json.JSONObject() })
            lastConfirmedGameplaySnapshot?.let { last ->
                exportObj.put("last_confirmed_gameplay_snapshot", runCatching { org.json.JSONObject(last) }.getOrElse { org.json.JSONObject() })
            }
            val payload=exportObj.toString(2).toByteArray(Charsets.UTF_8)
            val resolver=applicationContext.contentResolver
            Thread {
                val ok=runCatching {
                    resolver.openOutputStream(uri,"wt")?.use { out -> out.write(payload); out.flush() } ?: error("null stream")
                    true
                }.getOrDefault(false)
                handler.post {
                    Toast.makeText(this,if(ok) "EIDOLITH diagnostics exported" else "Failed to write diagnostics JSON",Toast.LENGTH_SHORT).show()
                }
            }.start()
            return
        }
        val incoming=pendingImportDocument
        if(incoming!=null && incoming.request==requestCode) {
            pendingImportDocument=null
            inspectSaveImport(incoming,resultCode,data)
            return
        }
        val copy=pendingSaveDocument ?: return // cleared on process/activity replacement; never replay
        if(requestCode!=copy.request) return // a stopped picker can never target a later export
        pendingSaveDocument=null
        if(copy.owner!==field || !ownsModal(copy.dialog)) return
        if(resultCode!=RESULT_OK) {
            saveExportResult("Export canceled. No Vesperwake bytes were written.")
            return
        }
        val uri=PortableExpeditionDocument.selectedUri(data)
        if(uri==null) {
            saveExportResult("Android did not return a valid document. No Vesperwake bytes were written.")
            return
        }
        copy.dialog.setMessage("Writing and reopening the copy to verify it…")
        val signal=PortableExpeditionDocument.Stop()
        saveDocumentSignal=signal
        val resolver=applicationContext.contentResolver
        val timeout=Runnable {
            if(saveDocumentSignal===signal && ownsModal(copy.dialog)) {
                stopSaveExport(copy.dialog,"The selected provider took too long. Export did not replace any world save.")
            }
        }
        val started=PortableExpeditionDocument.begin {
            val outcome=runCatching { PortableExpeditionDocument.writeAndVerify(resolver,uri,copy.envelope,signal,copy.archive) }.getOrNull()
            handler.post {
                handler.removeCallbacks(timeout)
                if(saveDocumentSignal!==signal) return@post
                saveDocumentSignal=null
                if(copy.owner===field && ownsModal(copy.dialog)) {
                    saveExportResult(when(outcome) {
                        PortableExpeditionDocument.Outcome.VERIFIED -> if(copy.archive)
                            "Continental archive verified byte for byte. Keep the ZIP for offline safekeeping. It cannot be imported as a playable world."
                            else "Save copy exported and verified. Export did not replace any world save."
                        PortableExpeditionDocument.Outcome.NONEMPTY_DESTINATION -> "The chosen document already contains data. No Vesperwake bytes were written."
                        PortableExpeditionDocument.Outcome.UNKNOWN_DESTINATION_LENGTH -> "The provider could not show that the chosen document was empty. No Vesperwake bytes were written."
                        else -> "The copy could not be verified. Export did not replace any world save. The chosen location may contain an incomplete or unverified copy."
                    })
                }
            }
        }
        if(started) handler.postDelayed(timeout,30_000L) else {
            saveDocumentSignal=null
            saveExportResult("Another export is still closing. The chosen location may contain an empty document.")
        }
    }

    private fun stopSaveExport(waiting:AlertDialog,message:String) {
        if(!ownsModal(waiting)) return
        pendingSaveDocument=null
        val signal=saveDocumentSignal
        saveDocumentSignal=null
        signal?.cancel()
        saveExportResult(if(signal==null) message
            else "$message The chosen location may contain an incomplete or unverified copy.")
    }

    private fun saveExportResult(message:String) {
        replaceDialog(FieldworkSkin.builder(this).setTitle("Export save copy").setMessage(message)
            .setPositiveButton("Back to worlds") { origin,_->if(ownsModal(origin)) worldMenu() }.create())
    }

    @Suppress("DEPRECATION")
    private fun openSaveImport() {
        if(PortableExpeditionDocument.busy()) {
            saveImportResult("The previous document provider is still closing. Your worlds are unchanged.")
            return
        }
        if(pendingImportDocument!=null || importDocumentSignal!=null) return
        if(nextSaveDocumentRequest>32000) {
            saveImportResult("This session cannot open another file picker. Close and reopen Vesperwake.")
            return
        }
        val owner=field
        val waiting=FieldworkSkin.builder(this).setTitle("Restore save copy")
            .setMessage("Choose a .vwse copy to inspect. The picker pauses play, ending active Bell trials and temporary Wisps. Nothing is imported until you confirm an empty slot.")
            .setNegativeButton("Stop restore",null).setCancelable(false).create()
        replaceDialog(waiting)
        waiting.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            if(!ownsModal(waiting)) return@setOnClickListener
            pendingImportDocument=null
            importDocumentSignal?.cancel()
            importDocumentSignal=null
            saveImportResult("Restore stopped. No expedition was changed.")
        }
        val request=nextSaveDocumentRequest++
        pendingImportDocument=PendingImportDocument(request,owner,waiting)
        try {
            startActivityForResult(PortableExpeditionDocument.openIntent(),request)
        } catch(_:android.content.ActivityNotFoundException) {
            pendingImportDocument=null
            saveImportResult("No system file picker is available. No expedition was changed.")
        } catch(_:SecurityException) {
            pendingImportDocument=null
            saveImportResult("Android did not allow a system file picker. No expedition was changed.")
        }
    }

    private fun inspectSaveImport(pending:PendingImportDocument,resultCode:Int,data:android.content.Intent?) {
        if(pending.owner!==field || !ownsModal(pending.dialog)) return
        if(resultCode!=RESULT_OK) {
            saveImportResult("Restore canceled. No expedition was changed.")
            return
        }
        val uri=PortableExpeditionDocument.selectedUri(data)
        if(uri==null) {
            saveImportResult("Android did not return a valid document. No expedition was changed.")
            return
        }
        pending.dialog.setMessage("Reading and verifying the selected save copy…")
        val stop=PortableExpeditionDocument.Stop()
        importDocumentSignal=stop
        val resolver=applicationContext.contentResolver
        val timeout=Runnable {
            if(importDocumentSignal===stop && ownsModal(pending.dialog)) {
                importDocumentSignal=null
                stop.cancel()
                saveImportResult("The selected provider took too long. No expedition was changed.")
            }
        }
        val started=PortableExpeditionDocument.begin {
            val saved=runCatching { PortableExpeditionDocument.readVerified(resolver,uri,stop) }.getOrNull()
            handler.post {
                handler.removeCallbacks(timeout)
                if(importDocumentSignal!==stop) return@post
                importDocumentSignal=null
                if(pending.owner!==field || !ownsModal(pending.dialog)) return@post
                if(saved==null) saveImportResult("This document did not verify as a Vesperwake save. No expedition was changed.")
                else chooseImportSlot(pending.owner,pending.dialog,saved)
            }
        }
        if(started) handler.postDelayed(timeout,30_000L) else {
            importDocumentSignal=null
            saveImportResult("Another document is still closing. No expedition was changed.")
        }
    }

    private fun chooseImportSlot(owner:Field,waiting:AlertDialog,verified:PortableWorldSave.Verified) {
        waiting.setMessage("Verified seed ${verified.seed}. Checking for empty slots…")
        val activeSlot=currentSlot
        WorldLane.worker.execute {
            val targets=runCatching { slotDirectory.vacantSlots(activeSlot) }.getOrDefault(emptyList())
            handler.post {
                if(owner!==field || !ownsModal(waiting)) return@post
                if(targets.isEmpty()) {
                    saveImportResult("Seed ${verified.seed} verified, but there is no empty slot. No expedition was changed.")
                    return@post
                }
                replaceDialog(FieldworkSkin.builder(this).setTitle("Restore seed ${verified.seed}")
                    .setItems(targets.map { "${it.displayName} · empty" }.toTypedArray()) { origin,i ->
                        if(ownsModal(origin)) targets.getOrNull(i)?.let { confirmSaveImport(owner,it,verified) }
                    }
                    .setNegativeButton("Cancel") { origin,_->if(ownsModal(origin)) worldMenu() }.create())
            }
        }
    }

    private fun confirmSaveImport(owner:Field,slot:WorldSlot,verified:PortableWorldSave.Verified) {
        if(owner!==field || slot==currentSlot || slot==WorldSlot.LEGACY) return
        replaceDialog(FieldworkSkin.builder(this).setTitle("Restore to ${slot.displayName}?")
            .setMessage("Verified seed ${verified.seed}, save format ${verified.saveVersion}. This copies it into an empty slot. It does not replace or open another expedition.")
            .setNegativeButton("Cancel") { origin,_->if(ownsModal(origin)) worldMenu() }
            .setPositiveButton("Restore copy") { origin,_->if(ownsModal(origin)) commitSaveImport(owner,slot,verified) }
            .create())
    }

    private fun commitSaveImport(owner:Field,slot:WorldSlot,verified:PortableWorldSave.Verified) {
        if(owner!==field || slot==currentSlot || slot==WorldSlot.LEGACY) return
        val waiting=FieldworkSkin.builder(this).setTitle("Restoring ${slot.displayName}")
            .setMessage("Copying into the empty slot and verifying the saved bytes…").setCancelable(false).create()
        replaceDialog(waiting)
        val live=AtomicBoolean(true)
        importCommitLease=live
        WorldLane.worker.execute {
            val result=runCatching { slotDirectory.importPortable(slot,verified) { !live.get() } }.getOrNull()
            handler.post {
                if(importCommitLease!==live) return@post
                importCommitLease=null
                if(owner!==field || !ownsModal(waiting)) return@post
                saveImportResult(when(result?.status) {
                    PortableImportStatus.IMPORTED -> "Restored ${slot.displayName}, seed ${verified.seed}. It is ready to open from Expeditions."
                    PortableImportStatus.REFUSED_DESTINATION -> "That slot is no longer empty. No existing expedition was replaced."
                    PortableImportStatus.INTERRUPTED -> "Restore was interrupted. Any files created are preserved for inspection; no existing expedition was replaced."
                    else -> "The copy could not be saved. No existing expedition was replaced."
                })
            }
        }
    }

    private fun saveImportResult(message:String) {
        replaceDialog(FieldworkSkin.builder(this).setTitle("Restore save copy").setMessage(message)
            .setPositiveButton("Back to worlds") { origin,_->if(ownsModal(origin)) worldMenu() }.create())
    }

    private fun ownsModal(origin:android.content.DialogInterface):Boolean =
        !isDestroyed && !isFinishing && dialog===origin && dialog?.isShowing==true

    private fun selectWorld(entry:SlotSummary) {
        if(BuildConfig.DEBUG && entry.state==SlotState.READ_ONLY) {
            val options=FieldworkSkin.builder(this).setTitle(entry.slot.displayName)
                .setMessage(entry.notice ?: "This world is read-only. The original files are kept.")
                .setNegativeButton("Back to worlds") { origin,_->if(ownsModal(origin)) worldMenu() }
                .setNeutralButton("Copy to empty slot") { origin,_->if(ownsModal(origin)) chooseRecoveryTarget(entry.slot) }
            if(entry.slot!=currentSlot) options.setPositiveButton("Open read-only") { origin,_->if(ownsModal(origin)) activate(entry.slot,null) }
            replaceDialog(options.create())
            return
        }
        if(entry.slot==currentSlot) return
        if(entry.state==SlotState.DAMAGED || entry.state==SlotState.INTERRUPTED) {
            replaceDialog(FieldworkSkin.builder(this).setTitle(entry.slot.displayName)
                .setMessage(entry.notice ?: "The original files are preserved.")
                .setPositiveButton("Back to worlds") { _,_ -> worldMenu() }.create())
            return
        }
        if(entry.state==SlotState.VACANT && entry.slot!=WorldSlot.LEGACY) {
            planExpedition(this,entry.slot,::replaceDialog,::ownsModal) { activate(entry.slot,it) }
            return
        }
        activate(entry.slot,null)
    }
    private fun chooseRecoveryTarget(source:WorldSlot) {
        if(!BuildConfig.DEBUG) return
        val loading=FieldworkSkin.builder(this).setTitle("Make a playable copy")
            .setMessage("Checking the committed save and empty slots…")
            .setNegativeButton("Cancel") { origin,_->if(ownsModal(origin)) worldMenu() }.create()
        replaceDialog(loading)
        WorldLane.worker.execute {
            val preview=slotDirectory.previewRecoveryCopy(source)
            val empty=runCatching { slotDirectory.vacantSlots(currentSlot) }.getOrDefault(emptyList())
            handler.post {
                if(isDestroyed || isFinishing || dialog!==loading || !loading.isShowing) return@post
                if(preview==null || empty.isEmpty()) {
                    val message=if(preview==null) "There is no committed read-only save to copy."
                        else "No empty slot is available. No world was changed."
                    replaceDialog(FieldworkSkin.builder(this).setTitle("Copy unavailable").setMessage(message)
                        .setPositiveButton("Back to worlds") { origin,_->if(ownsModal(origin)) worldMenu() }.create())
                    return@post
                }
                val titles=empty.map { it.displayName }.toTypedArray()
                replaceDialog(FieldworkSkin.builder(this).setTitle("Choose an empty slot")
                    .setItems(titles) { origin,i-> if(ownsModal(origin)) confirmRecoveryCopy(source,empty[i],preview) }
                    .setNegativeButton("Cancel") { origin,_->if(ownsModal(origin)) worldMenu() }.create())
            }
        }
    }

    private fun confirmRecoveryCopy(source:WorldSlot,target:WorldSlot,preview:RecoveryCopyPreview) {
        if(!BuildConfig.DEBUG) return
        val origin=when(preview.origin) {
            RecoveryCopyOrigin.COMMITTED_PRIMARY->"committed primary"
            RecoveryCopyOrigin.COMMITTED_BACKUP->"committed backup"
        }
        replaceDialog(FieldworkSkin.builder(this).setTitle("Confirm playable copy")
            .setMessage("Copy the $origin for ${source.displayName} (seed ${preview.seed}) into ${target.displayName}? The original files will not change.")
            .setNegativeButton("Cancel") { origin,_->if(ownsModal(origin)) worldMenu() }
            .setPositiveButton("Make copy") { origin,_->if(ownsModal(origin)) commitRecoveryCopy(source,target,preview) }.create())
    }

    private fun commitRecoveryCopy(source:WorldSlot,target:WorldSlot,preview:RecoveryCopyPreview) {
        if(!BuildConfig.DEBUG) return
        val waiting=FieldworkSkin.builder(this).setTitle("Making playable copy")
            .setMessage("Writing only to the confirmed empty slot…").setCancelable(false).create()
        replaceDialog(waiting)
        WorldLane.worker.execute {
            val result=slotDirectory.copyRecovered(source,target,preview)
            handler.post {
                if(isDestroyed || isFinishing || dialog!==waiting || !waiting.isShowing) return@post
                val message=when(result) {
                    RecoveredSlotCopy.COPIED->"The copy is ready in ${target.displayName}. The original files are unchanged."
                    RecoveredSlotCopy.REFUSED_DESTINATION->"That slot is not available. No existing world was replaced."
                    RecoveredSlotCopy.NO_RECOVERABLE_SOURCE,RecoveredSlotCopy.STALE_SOURCE->
                        "The source changed. Review it again before copying."
                    RecoveredSlotCopy.NOT_PUBLISHED->"The copy could not be completed. The original files are kept."
                }
                val report=FieldworkSkin.builder(this).setTitle(if(result==RecoveredSlotCopy.COPIED)
                    "Playable copy created" else "Copy not completed").setMessage(message)
                    .setNegativeButton("Back to worlds") { origin,_->if(ownsModal(origin)) worldMenu() }
                if(result==RecoveredSlotCopy.COPIED) report.setPositiveButton("Open copy") { origin,_->if(ownsModal(origin)) activate(target,null) }
                replaceDialog(report.create())
            }
        }
    }

    private fun activate(slot:WorldSlot,plan:ExpeditionPlan?) {
        val progress=if(plan?.continentalSize!=null)CreationProgress(this,slot,plan) else null
        val loading=progress?.dialog ?: FieldworkSkin.builder(this).setTitle(slot.displayName).setMessage("Opening the local expedition…").create()
        replaceDialog(loading)
        val departing=if(::field.isInitialized) field else null
        val session=departing?.saveSession
        WorldLane.worker.execute {
            // Finish the departing expedition on the same ordered lane before
            // creating a new slot or changing the active slot preference.
            val failure=departing?.saveBeforeSwitch(session)
            if(failure!=null) {
                handler.post {
                    if(ownsModal(loading))replaceDialog(FieldworkSkin.builder(this)
                        .setTitle("Expedition still open")
                        .setMessage(failure)
                        .setPositiveButton("Back to worlds") { origin,_ -> if(ownsModal(origin))worldMenu() }
                        .create())
                }
                return@execute
            }
            val creation=runCatching { plan?.commit(this,slotDirectory,slot,progress?.permit ?: CreationPermit()) { stage ->
                if(progress!=null)handler.post { if(ownsModal(loading))progress.showStep(stage) }
            } }.getOrNull()
            if(progress?.permit?.cancelled==true || plan!=null && creation==null) {
                handler.post {
                    if(ownsModal(loading)) {
                        if(progress?.permit?.cancelled==true)worldMenu()
                        else replaceDialog(FieldworkSkin.builder(this).setTitle("Creation interrupted")
                            .setMessage("Check the worlds list before trying again.")
                            .setPositiveButton("Back to worlds") { origin,_ -> if(ownsModal(origin)) worldMenu() }.create())
                    }
                }
                return@execute
            }
            val result=creation?.opening ?: slotDirectory.open(slot)
            val ready=if(creation!=null) creation.status==WorldCreationStatus.CREATED
                else result.state==SlotState.READY || result.state==SlotState.READ_ONLY ||
                    (slot==WorldSlot.LEGACY && result.state==SlotState.VACANT)
            val denial=if(creation==null) result.notice ?: "This expedition could not be opened."
                else if(result.state==SlotState.READY || result.state==SlotState.READ_ONLY)
                    "This slot contains a world. It was not opened."
                else "World creation could not be confirmed. Check the worlds list before trying again."
            handler.post {
                if(isDestroyed || isFinishing || dialog!==loading || !loading.isShowing) return@post
                if(ready) {
                    slotPrefs().edit().putString("active",slot.name).apply()
                    loading.setOnDismissListener(null)
                    loading.dismiss(); dialog=null; panel=null
                    // Do not resume the old Field between slot selection and Activity replacement.
                    if (android.os.Build.VERSION.SDK_INT >= 37) {
                        // Recreating in the old window on Android 37 can leave the new
                        // SurfaceView rendering behind a black display. Finish first so
                        // singleTop cannot deliver the new slot to the outgoing Field.
                        val next = android.content.Intent(this, MainActivity::class.java)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION)
                        finish()
                        startActivity(next)
                    } else recreate()
                } else replaceDialog(FieldworkSkin.builder(this).setTitle(slot.displayName)
                    .setMessage(denial)
                    .setPositiveButton("Back to worlds") { origin,_ -> if(ownsModal(origin)) worldMenu() }.create())
            }
        }
    }

    private fun showScaffoldCheck() {
        val owner=field
        if(!owner.hasFirstLightScaffold) return
        val lease=AtomicBoolean(true)
        val note=FieldworkSkin.builder(this).setTitle(SCAFFOLD_TITLE)
            .setMessage("Measuring one local support step…")
            .setNegativeButton("Close") { _,_-> lease.set(false) }
            .setPositiveButton("Return to journal") { origin,_->
                lease.set(false)
                if(owner===field && ownsModal(origin)) showPanel(Panel.JOURNAL)
            }.create()
        note.setOnCancelListener { lease.set(false) }
        dialog?.setOnDismissListener(null); dialog?.dismiss()
        presentModal(note,Panel.JOURNAL)
        scaffoldLease=lease
        if(ownsModal(note)) owner.readFirstLightScaffold(lease) { observation ->
            if(lease.get() && owner===field && ownsModal(note)) note.setMessage(scaffoldReadText(observation))
        }
    }

    private fun showFirstFieldShift() {
        val owner=field
        val (page,destination)=owner.firstFieldShift()
        val route=when(destination) {
            FirstShiftGuide.Destination.WORKSHOP->"Open Workshop" to Panel.WORKSHOP
            FirstShiftGuide.Destination.FIELD_PACK->"Open Field Pack" to Panel.BACKPACK
            FirstShiftGuide.Destination.SURVEY->"Open Survey" to Panel.SURVEY
            FirstShiftGuide.Destination.NONE->null
        }
        fun canNavigate(origin:android.content.DialogInterface)=owner===field && ownsModal(origin)
        val builder=FieldworkSkin.builder(this).setTitle(page.title)
            .setMessage(page.observed+"\n\n"+page.actionHint).setNegativeButton("Close",null)
        if(route==null) {
            builder.setPositiveButton("Return to journal") { origin,_-> if(canNavigate(origin)) showPanel(Panel.JOURNAL) }
        } else {
            builder.setNeutralButton("Return to journal") { origin,_-> if(canNavigate(origin)) showPanel(Panel.JOURNAL) }
            builder.setPositiveButton(route.first) { origin,_-> if(canNavigate(origin)) showPanel(route.second) }
        }
        field.setMenuOpen(true)
        dialog?.setOnDismissListener(null); dialog?.dismiss()
        presentModal(builder.create(),Panel.JOURNAL)
    }

    private fun showJournalNote(page:JournalPage) {
        field.setMenuOpen(true)
        dialog?.setOnDismissListener(null); dialog?.dismiss()
        val note=FieldworkSkin.builder(this).setTitle(page.title)
            .setMessage(page.observed+"\n\n"+page.actionHint)
            .setPositiveButton("Return to journal") { origin,_ -> if(ownsModal(origin)) showPanel(Panel.JOURNAL) }.setNegativeButton("Close",null).create()
        presentModal(note,Panel.JOURNAL)
    }

    private fun measureStage(stage:String) {
        if(BuildConfig.DEBUG && BuildConfig.APPLICATION_ID.endsWith(".qa.river") &&
            android.os.Build.SUPPORTED_ABIS.firstOrNull()=="x86_64") {
            android.util.Log.i("RiverAlloc","$stage ${android.os.Debug.getNativeHeapAllocatedSize()}")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        nextSaveDocumentRequest=savedInstanceState?.getInt("vesper-save-document-next",7400)?.coerceIn(7400,32001) ?: 7400
        savedInstanceState?.getStringArrayList("vesper-lifecycle-transitions")?.let { saved ->
            synchronized(lifecycleTransitions) {
                lifecycleTransitions.clear()
                saved.takeLast(32).forEach { lifecycleTransitions.addLast(it) }
            }
        }
        val remembered=runCatching { slotPrefs().getString("active",null) }.getOrNull()
        currentSlot=WorldSlot.remembered(remembered) ?: WorldSlot.LEGACY
        hero=HeroWardrobe(this).assigned(currentSlot)
        eidolithRuntime.start(seed = SEED, displayHz = currentDisplayHz())
        coldUploadPending = true
        measureStage("runtime")
        uploadPrismaTerrainAtlasToVulkan()
        measureStage("terrain")
        uploadPrismaSurveyorAtlasToVulkan()
        measureStage("surveyor")
        lumenUiAtlas = uploadLumenUiAtlasToVulkan()
        measureStage("glyphs")
        fenUploaded = runCatching {
            val bytes = ByteArray(512 * 512 * 4)
            // AAPT2 strips .gz and decompresses lanternfen.rgba.gz into prisma/lanternfen.rgba in APKs;
            // fall back to reading the gzip stream if a packaging config keeps the .gz entry intact.
            val rawOpened = runCatching {
                assets.open("prisma/lanternfen.rgba").use { stream ->
                    java.io.DataInputStream(stream).use {
                        it.readFully(bytes)
                        check(it.read() == -1)
                    }
                }
                true
            }.getOrDefault(false)
            if (!rawOpened) {
                assets.open("prisma/lanternfen.rgba.gz").use { stream ->
                    java.io.DataInputStream(java.util.zip.GZIPInputStream(stream)).use {
                        it.readFully(bytes)
                        check(it.read() == -1)
                    }
                }
            }
            eidolithRuntime.uploadSceneAtlas(bytes)
        }.getOrDefault(false)
        measureStage("scene")
        glass = GlassSound(this)
        measureStage("sound")
        glass.readSettings().let { s ->
            eidolithRuntime.setAudioVolumes(s.master, s.music, s.ambience, s.sfx, !s.enabled,s.creatures)
        }
        slotDirectory=SlotDirectory(filesDir.toPath())
        field = Field(this,currentSlot,slotDirectory,::playCue,::updateNativeEnvironment,::playEchoCue,::playSpatialCue,::playLandingCue,
            onNativeFrame = { mx, my, jumpHeld, thermal, displayOnly ->
                eidolithRuntime.step(
                    displayHz = liveDisplayHz,
                    thermalSeverity = thermal,
                    moveX = mx,
                    moveY = my,
                    jumpHeld = jumpHeld,
                    displayOnly = displayOnly,
                )
            },
            onNativeSync = { seed, px, py, hp, inv ->
                if(!isDestroyed && !isFinishing) hero?.let { HeroWardrobe(this).played(it) }
                eidolithRuntime.syncWorld(seed, px, py, hp, inv)
            },
            onNativeAuthorizeEdit = { tx, ty, matId, px, py ->
                val eid = nextEditEventId.incrementAndGet()
                val sid = activeWorldSessionId
                eidolithRuntime.authorizeTileEdit(sid, eid, tx, ty, matId, px, py) >= 1L
            },
            onNativeBeginSession = { seed ->
                nextEditEventId.set(0L)
                activeWorldSessionId = eidolithRuntime.beginWorldSession(seed)
            },
            onNativeStepBody = { x, y, vy, jh, axis, jp, mask, out ->
                eidolithRuntime.stepAuthoritativeBody(x, y, vy, jh, axis, jp, mask, out)
            },
            nativeWorldRuntime = eidolithRuntime,
            onVulkanProofChanged = { proven ->
                runOnUiThread {
                    if (!isDestroyed && !isFinishing && ::vulkanRecoveryNotice.isInitialized) {
                        if (proven) {
                            vulkanRecoveryNotice.visibility = View.GONE
                            runCatching {
                                val state=org.json.JSONObject(eidolithRuntime.getBackendInfoJson()).optJSONObject("lumen")
                                if(state!=null && state.optString("active_backend")=="DIRECT_VULKAN" &&
                                    state.optBoolean("proven_direct_vulkan") && state.optBoolean("atlas_gpu_resident") &&
                                    state.optBoolean("pipeline_ready") && state.optLong("actual_presents_accepted")>0L &&
                                    state.optLong("surface_generation")>0L &&
                                    state.optLong("surface_generation")==state.optLong("proven_generation")) {
                                    android.util.Log.i("VesperAwakening","lumen_atlas_resident generation="+
                                        state.optLong("surface_generation")+" presents="+state.optLong("actual_presents_accepted"))
                                }
                            }
                        } else {
                            vulkanRecoveryText.text = if (BuildConfig.ENGINEERING_TOOLS) {
                                val reason = runCatching {
                                    val root = org.json.JSONObject(eidolithRuntime.getBackendInfoJson())
                                    (root.optJSONObject("lumen") ?: root).optString("fallback_reason", "surface_epoch_pending")
                                }.getOrDefault("surface_epoch_pending")
                                "Display surface paused — restoring Vulkan renderer. Gameplay halted.\nReason: $reason"
                            } else {
                                "Restoring display…"
                            }
                            vulkanRecoveryNotice.visibility = View.VISIBLE
                        }
                    }
                }
            },
            onRetired = {
                if(!isDestroyed && !isFinishing && hero!=null){
                    hero=null
                    deck?.refreshHero(null)
                    uploadPrismaSurveyorAtlasToVulkan()
                    field.bindSceneAtlas(fenUploaded,groundCoverUploaded,signalClothUploaded,mycelithUploaded,pearlFrondsUploaded)
                }
            },
            onWorldLoadFailed = { failed ->
                runOnUiThread {
                    if (isDestroyed || isFinishing) return@runOnUiThread
                    val b = FieldworkSkin.builder(this@MainActivity)
                        .setTitle("World could not be opened")
                        .setMessage("${failed.notice}\n\nSlot: ${failed.slot.displayName}")
                        .setPositiveButton("Retry") { _, _ -> field.requestWorldReload(WorldLoadProvenance.RETRY) }
                        .setNegativeButton("Worlds") { _, _ -> worldMenu() }
                    if (BuildConfig.ENGINEERING_TOOLS) {
                        b.setNeutralButton("Field diagnostics") { _, _ -> showPanel(Panel.INFO) }
                    }
                    if (failed.recoverableBackup) {
                        b.setMessage("${failed.notice}\n\nA backup is available for validation.\nSlot: ${failed.slot.displayName}")
                            .setPositiveButton("Open backup read-only") { _, _ -> field.requestWorldReload(WorldLoadProvenance.RESTORE) }
                    }
                    presentModal(b.create(), Panel.WORLDS)
                }
            },
            onNativeTileEdit = { tx, ty, matId, px, py ->
                eidolithRuntime.applyTileEdit(tx, ty, matId, px, py)
            },
            onNativeSound = { soundId, prio, gain, dx, dy ->
                eidolithRuntime.playSound(soundId, prio, gain, dx, dy)
            },
            onLandmarkSound = { cue ->
                val gain=cue.gain(glass.readSettings())
                if(gain>0f) {
                    if(eidolithRuntime.isAudioActive)eidolithRuntime.playSound(cue.nativeId,1,gain,cue.dx,cue.dy)
                    else glass.landmark(cue,gain)
                }
            },
            isNativeAudioActive = { eidolithRuntime.isAudioActive },
            onVulkanRender = { cols, rows, terrainIds, lightLevels, originX, originY, tilePitchPx, viewW, viewH, skyTop, skyHorizon, daylight, bg, fg, terrainDirty, lightsDirty ->
                eidolithRuntime.renderVulkanFrame(
                    cols, rows, terrainIds, lightLevels,
                    originX, originY, tilePitchPx, viewW, viewH,
                    skyTop, skyHorizon, daylight,
                    bg.floats, bg.flags, bg.count,
                    fg.floats, fg.flags, fg.count,
                    terrainDirty, lightsDirty,
                )
            },
            stallFlightLog = stallFlightLog,
            readLifecycleState = { activeLifecycleState },
            consumeColdUpload = {
                val c = coldUploadPending
                coldUploadPending = false
                c
            },
            isSaveIoActive = { saveIoActive },
            onSaveIoChanged = { active -> saveIoActive = active }) { found ->
            stock=found
            if(::hotbar.isInitialized) hotbar.refresh(found,field.mode)
        }
        field.bindUiAtlas(lumenUiAtlas)
        measureStage("field")
        field.bindSceneAtlas(fenUploaded,groundCoverUploaded,signalClothUploaded,mycelithUploaded,pearlFrondsUploaded)
        vulkanSurface=EidolithVulkanSurfaceView(this,eidolithRuntime) { attached ->
            field.setVulkanSurfaceAttached(attached)
            if (attached) {
                coldUploadPending = true
                recordLifecycleTransition("surface_attached")
            } else {
                activeLifecycleState = EidolithNativeRuntime.LIFECYCLE_SURFACE_RECOVERY
                eidolithRuntime.setLifecycleState(EidolithNativeRuntime.LIFECYCLE_SURFACE_RECOVERY)
                recordLifecycleTransition("surface_detached")
            }
        }
        hotbar=Hotbar(this,{ if(BuildConfig.NIGHTFALL) showNightPack() else showPanel(Panel.BACKPACK) }) { material -> selectTool(material) }
        controls=ControlStore(this)
        hardware=ExternalControls(this,field::hardwareAxes,{field.jump.set(1)},field::holdHardware,field::resetControl,
            field::queueGamepadJump,field::revokeGamepadJump,allowDown=BuildConfig.NIGHTFALL)
        field.onControlsReset={ hardware.releaseHeld(); deck?.resetControls() }
        applyControlProfile()
        val layout = FrameLayout(this).apply { setMotionEventSplittingEnabled(true) }
        val outer = FrameLayout(this).apply {
            setBackgroundColor(0xff181026.toInt())
            setOnApplyWindowInsetsListener { v, insets ->
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    val bars=insets.getInsets(WindowInsets.Type.systemBars())
                    val cutout=insets.getInsetsIgnoringVisibility(WindowInsets.Type.displayCutout())
                    val gestures=insets.getInsets(WindowInsets.Type.mandatorySystemGestures())
                    val tappable=insets.getInsets(WindowInsets.Type.tappableElement())
                    v.setPadding(maxOf(bars.left,cutout.left,gestures.left,tappable.left),maxOf(bars.top,cutout.top,gestures.top,tappable.top),
                        maxOf(bars.right,cutout.right,gestures.right,tappable.right),maxOf(bars.bottom,cutout.bottom,gestures.bottom,tappable.bottom))
                } else {
                    @Suppress("DEPRECATION")
                    v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                        insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                }
                insets
            }
        }
        fun LinearLayout.protectUnclaimedTouch() {
            // Child buttons still get first choice. Gaps in either surface
            // cannot hand a new contact to the full-half world sticks.
            setOnTouchListener { view,event ->
                if(BuildConfig.DEBUG) {
                    (view.getTag(R.id.vesper_dock_gap_proof) as? java.util.concurrent.atomic.AtomicIntegerArray)
                        ?.let { witness ->
                            when(event.actionMasked) {
                                MotionEvent.ACTION_DOWN -> witness.incrementAndGet(0)
                                MotionEvent.ACTION_MOVE -> witness.incrementAndGet(1)
                                MotionEvent.ACTION_UP -> witness.incrementAndGet(2)
                                else -> Unit
                            }
                        }
                }
                true
            }
        }
        val bar = LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            gravity=Gravity.CENTER
            setMotionEventSplittingEnabled(true)
            val gap=(4*resources.displayMetrics.density).toInt()
            setPadding(gap,gap,gap,gap)
            protectUnclaimedTouch()
        }
        fun nativeControl(label:String,icon:String,click:()->Unit) = Button(this).apply {
            text=icon; contentDescription=label; tooltipText=label
            isAllCaps=false; minWidth=0; minHeight=0
            setPadding(0,0,0,0); setTextColor(0xfff4e8fa.toInt()); textSize=22f
            val shape=android.graphics.drawable.GradientDrawable().apply {
                cornerRadius=14*resources.displayMetrics.density
                setColor(0xc2211534.toInt()); setStroke((resources.displayMetrics.density).toInt().coerceAtLeast(1),0xffca9be0.toInt())
            }
            background=android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x65d5b6eb),shape,null)
            if(BuildConfig.NIGHTFALL) styleNightButton(this,label)
            setOnClickListener { click() }
        }
        val edge=(48*resources.displayMetrics.density).toInt()
        val jumpButton=nativeControl("Jump","↑") {}
        jumpButton.jumpOnContact({field.gameplayAllowed}) { field.jump.set(1) }
        var touchUse=false
        val useContact=UseContact()
        val use=nativeControl("Use","⊕") { if(!touchUse && field.gameplayAllowed) field.accessibleUse() }
        use.setOnTouchListener { button,event ->
            fun settle() {
                button.isPressed=false
                button.background.setHotspotBounds(0,0,button.width,button.height)
                (button as? Button)?.let { setAimKnob(it,0f,0f) }
            }
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if(!field.gameplayAllowed)return@setOnTouchListener true
                    useContact.begin(event.getPointerId(0),event.x,event.y)
                    button.isPressed=true
                    if(BuildConfig.NIGHTFALL)field.startAttack() else field.holdUse(true)
                }
                MotionEvent.ACTION_MOVE -> if(button.isPressed && BuildConfig.NIGHTFALL) {
                    val index=event.findPointerIndex(useContact.owner)
                    if(index>=0 && useContact.move(event.getPointerId(index),event.getX(index),event.getY(index),button.width,button.height)){
                        field.aimAttack(useContact.dx,useContact.dy)
                        setAimKnob(use,useContact.dx,useContact.dy)
                    } else {
                        useContact.release(useContact.owner)
                        field.endAttack(false)
                        settle()
                    }
                }
                MotionEvent.ACTION_UP,MotionEvent.ACTION_POINTER_UP,MotionEvent.ACTION_CANCEL -> {
                    val i=event.actionIndex
                    val valid=if(event.actionMasked==MotionEvent.ACTION_CANCEL) {
                        if(!useContact.release(useContact.owner))return@setOnTouchListener true
                        false
                    } else useContact.finish(event.getPointerId(i),event.getX(i),event.getY(i),button.width,button.height)
                        ?: return@setOnTouchListener true
                    val click=button.isPressed && valid && event.flags and MotionEvent.FLAG_CANCELED==0
                    if(BuildConfig.NIGHTFALL)field.endAttack(click,useContact.dx,useContact.dy) else field.holdUse(false)
                    settle()
                    if(click) {
                        touchUse=true
                        try { button.performClick() } finally { touchUse=false }
                    }
                }
            }
            true
        }
        val tool=nativeControl("Cycle tool","⛏") {
            if(field.gameplayAllowed) {
                val next=when(field.mode) { Tile.AIR -> Tile.EARTH; Tile.EARTH -> Tile.STONE; Tile.STONE -> Tile.LUMEN; else -> Tile.AIR }
                selectTool(next)
            }
        }
        var toolTouch=false
        var touchLease:ToolAimPress?=null
        val longAction=AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK
        updateHoldTool={ enabled ->
            toolTouch=false; touchLease=null
            if(enabled) {
                tool.setOnTouchListener { view,event ->
                    when(event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> { toolTouch=true; touchLease=field.toolAimPress() }
                        MotionEvent.ACTION_MOVE -> if(event.x !in 0f..view.width.toFloat() || event.y !in 0f..view.height.toFloat())
                            touchLease=null
                        MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> { touchLease=null; toolTouch=false }
                    }
                    false // Preserve native click and long-click recognition.
                }
                tool.setOnLongClickListener {
                    val token=if(toolTouch) touchLease else null
                    field.toggleHeldBuild(token)
                    true // An opted-in long press never also cycles the current Tool on release.
                }
                ViewCompat.replaceAccessibilityAction(tool,longAction,"Hold or cancel build aim") { _,_ ->
                    field.toggleHeldBuild(field.toolAimPress())
                    true
                }
            } else {
                tool.setOnTouchListener(null)
                tool.setOnLongClickListener(null)
                tool.isLongClickable=false
                ViewCompat.removeAccessibilityAction(tool,longAction.id)
            }
        }
        updateHoldTool?.invoke(controls.read().holdBuildAim)
        var touchGuard=false
        val guardButton=nativeControl("Guard","◇") { if(!touchGuard && field.gameplayAllowed) field.skill(262) }
        guardButton.setOnTouchListener { button,event ->
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if(!field.gameplayAllowed) return@setOnTouchListener true
                    button.isPressed=true
                    field.skill(262)
                    if(BuildConfig.DEBUG) android.util.Log.i("VesperInputProof","native Guard touch down")
                }
                MotionEvent.ACTION_MOVE -> if(event.x !in 0f..button.width.toFloat() || event.y !in 0f..button.height.toFloat())
                    button.isPressed=false
                MotionEvent.ACTION_UP -> {
                    val pressed=button.isPressed
                    button.isPressed=false
                    if(pressed) {
                        touchGuard=true
                        try { button.performClick() } finally { touchGuard=false }
                    }
                }
                MotionEvent.ACTION_CANCEL -> button.isPressed=false
            }
            true
        }
        field.refreshActions()
        layout.addView(vulkanSurface, FrameLayout.LayoutParams(-1,-1))
        layout.addView(field, FrameLayout.LayoutParams(-1,-1))
        if(BuildConfig.NIGHTFALL) {
            val face=HeroPreview(this,HeroAtlas.base(this),true).apply {
                isFocusable=true
                setOnClickListener { showNightPack(true) }
            }
            hotbar.addCommands(tool,nativeControl("Craft","⚒") { showPanel(Panel.CRAFT) },
                nativeControl("Journal","▤") { showNightPack(destination=13) })
            val auto=nativeControl("Auto select","") { field.autoTool()?.let { selectTool(it) } }
            var previous:Tile?=null
            var downAt=0L
            auto.setOnTouchListener { v,e ->
                when(e.actionMasked){
                    MotionEvent.ACTION_DOWN -> if(field.gameplayAllowed) {
                        previous=field.mode;downAt=e.eventTime
                        field.autoTool()?.let { if(it!=field.mode) selectTool(it) }
                        v.isPressed=true
                    }
                    MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                        if(e.actionMasked==MotionEvent.ACTION_CANCEL || e.eventTime-downAt>300)
                            previous?.let { if(it!=field.mode)selectTool(it) }
                        previous=null;v.isPressed=false
                    }
                }
                true
            }
            val lock=nativeControl("Target lock",""){field.targetLock()}
            fun switchWeapon():Boolean {
                if(!field.gameplayAllowed)return false
                if(!field.canChangeStance()) {
                    field.cursor.message("Release aim and return to the trail to change weapons")
                    return true
                }
                toggleFieldWeapon(field)
                return true
            }
            lock.tooltipText="Tap to track · hold to draw or sheathe"
            lock.setOnLongClickListener { switchWeapon() }
            ViewCompat.replaceAccessibilityAction(lock,longAction,"Draw or sheathe weapon") { _,_-> switchWeapon() }
            val aux=listOf(nativeControl("Smart Cursor",""){field.cursor.toggleSmart()},
                nativeControl("Aim mode",""){field.cursor.toggleFire()},
                lock,auto,
                nativeControl("Cycle profile",""){field.cursor.cycle();deck?.requestLayout()})
            val mount=nativeControl("Mount","") { field.skill(260) }
            val saddle=SaddleButton(mount,field::saddlePress,field::requestEvade)
            var heldHook:HookPress?=null
            var releasedHook:HookPress?=null
            val hook=nativeControl("Hook","") {
                // Keyboard and accessibility clicks have no preceding touch.
                field.skill(259,releasedHook ?: field.hookPress(-1))
            }
            val slop=ViewConfiguration.get(this).scaledTouchSlop
            hook.setOnTouchListener { v,e ->
                fun cancel() { heldHook=null;v.isPressed=false }
                when(e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        heldHook=field.hookPress(e.getPointerId(0))
                        v.isPressed=heldHook!=null
                    }
                    MotionEvent.ACTION_CANCEL -> cancel()
                    else -> heldHook?.let { stamp ->
                        val i=e.findPointerIndex(stamp.pointer)
                        if(i<0 || e.getX(i) !in -slop.toFloat()..(v.width+slop).toFloat() ||
                            e.getY(i) !in -slop.toFloat()..(v.height+slop).toFloat())cancel()
                        else if((e.actionMasked==MotionEvent.ACTION_UP || e.actionMasked==MotionEvent.ACTION_POINTER_UP) &&
                            e.actionIndex==i) {
                            val click=v.isPressed && e.flags and MotionEvent.FLAG_CANCELED==0
                            cancel()
                            if(click) {
                                releasedHook=stamp
                                try { v.performClick() } finally { releasedHook=null }
                            }
                        }
                    }
                }
                true
            }
            field.openActions={ kind->when(kind){
                FieldChoice.BUILD->openBuildDesk()
                FieldChoice.TRADE->showMerchant()
                else->showActions(true)
            } }
            val hand=nativeControl("Interact","") { field.interact() }.apply{
                tooltipText="Hold for actions"
                setOnLongClickListener { showActions();true }
            }
            val layer=NightDeck(this,face,hotbar,
                nativeControl("Survey","⌖") { showNightMap() },
                nativeControl("Pack","▣") { showNightPack() },
                nativeControl("Pause","Ⅱ") { showPanel(Panel.PAUSE) },
                jumpButton,use,guardButton,
                hook,
                mount,
                nativeControl("Ward","") { field.skill(261) },
                hand,aux,field.cursor) { field.arrangeDeck(it) }
            field.onCombatHud={ road,resolve,lumen,scene,sight,liveCue ->
                val evade=field.evadeDisplay()
                saddle.update(evade)
                layer.contextual(field.handLabel(road))
                layer.combat(road,resolve,field.fieldArmed,field.mode,lumen,scene,evade,sight,liveCue)
            }
            field.notices=layer.notices
            deck=layer
            layer.refreshHero(hero)
            field.onPortraitKit={ face.showKit(it,compact=true) }
            controls.read().let { layer.update(it.mirrored,it.haptics) }
            layout.addView(layer,FrameLayout.LayoutParams(-1,-1))
        } else {
            bar.addView(jumpButton,LinearLayout.LayoutParams(edge,edge))
            bar.addView(hotbar,LinearLayout.LayoutParams(0,edge,1f))
            bar.addView(use,LinearLayout.LayoutParams(edge,edge))
            bar.addView(guardButton,LinearLayout.LayoutParams(edge,edge))
            val rail=LinearLayout(this).apply {
                setMotionEventSplittingEnabled(true)
                protectUnclaimedTouch()
                val gap=(4*resources.displayMetrics.density).toInt(); setPadding(gap,gap,gap,gap)
            }
            rail.addView(tool,LinearLayout.LayoutParams(edge,edge))
            rail.addView(nativeControl("Craft","⚒") { showPanel(Panel.CRAFT) },LinearLayout.LayoutParams(edge,edge))
            rail.addView(nativeControl("Survey","⌖") { showPanel(Panel.SURVEY) },LinearLayout.LayoutParams(edge,edge))
            rail.addView(nativeControl("Pause","Ⅱ") { showPanel(Panel.PAUSE) },LinearLayout.LayoutParams(edge,edge))
            // Never relayout the belt under a captured thumb. Gesture jump and
            // automatic mining supplement the dedicated accessible controls.
            layout.addView(bar, FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
            layout.addView(rail, FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.RIGHT))
            bar.addOnLayoutChangeListener { _,_,top,_,_,_,_,_,_ -> field.updateDock(top) }
            rail.addOnLayoutChangeListener { _,left,_,right,_,_,_,_,_ -> field.updateRightRailWidth((right-left).toFloat()) }
        }
        outer.addView(layout,FrameLayout.LayoutParams(-1,-1))
        val notice=TextView(this).apply {
            text="Play paused. Enlarge or unfold the window."
            setTextColor(0xfff9eafa.toInt())
            gravity=Gravity.CENTER
            visibility=View.GONE
        }
        outer.addView(notice,FrameLayout.LayoutParams(-1,-1))
        vulkanRecoveryText=TextView(this).apply {
            text=if(BuildConfig.ENGINEERING_TOOLS) "Display surface paused — restoring Vulkan renderer. Gameplay halted."
                 else "Restoring display…"
            setTextColor(0xfff9eafa.toInt())
            gravity=Gravity.CENTER
            textSize=15f
        }
        val recoveryDiag=Button(this).apply {
            text="Field diagnostics"
            isAllCaps=false
            setOnClickListener { showPanel(Panel.INFO) }
        }
        vulkanRecoveryNotice=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            gravity=Gravity.CENTER
            setBackgroundColor(0xd8181026.toInt())
            val pad=(24*resources.displayMetrics.density).toInt()
            setPadding(pad,pad,pad,pad)
            isClickable=true
            addView(vulkanRecoveryText,LinearLayout.LayoutParams(-1,-2))
            if (BuildConfig.ENGINEERING_TOOLS) {
                addView(recoveryDiag,LinearLayout.LayoutParams(-2,-2).apply { topMargin=(14*resources.displayMetrics.density).toInt() })
            }
            visibility=View.VISIBLE
        }
        outer.addView(vulkanRecoveryNotice,FrameLayout.LayoutParams(-1,-1))
        posture=FoldLayout(this,outer,layout,notice,hardware::reset,field::setViewportPlayable) { nextPosture, isRealFoldChange ->
            currentPostureLabel = nextPosture
            recordLifecycleTransition(if (isRealFoldChange) "fold_posture_change" else "posture_observed", isRealFoldChange)
            if (isRealFoldChange) {
                liveDisplayHz=currentDisplayHz()
                eidolithRuntime.step(displayHz = liveDisplayHz, foldTransition = true)
            }
        }
        setContentView(outer)
        measureStage("layout")
        outer.requestApplyInsets()
        val restored=savedInstanceState?.getString("vesper-active-panel")
        Panel.entries.firstOrNull { it.name==restored && it!=Panel.MARKS }?.let { prior ->
            outer.post { if(!isDestroyed && !isFinishing && dialog==null) showPanel(prior) }
        }
    }
    override fun onSaveInstanceState(state:Bundle) {
        state.putInt("vesper-save-document-next",nextSaveDocumentRequest) // only request cursor, never URI or bytes
        panel?.let { state.putString("vesper-active-panel",it.name) }
        synchronized(lifecycleTransitions) {
            state.putStringArrayList("vesper-lifecycle-transitions", ArrayList(lifecycleTransitions))
        }
        super.onSaveInstanceState(state)
    }
    private fun showNightMap(follow:NightHeading?=null) {
        val owner=field
        if(dialog==null && !owner.gameplayAllowed) return
        releaseModalReads()
        hardware.reset()
        owner.setMenuOpen(true)
        val old=dialog
        old?.setOnDismissListener(null)
        old?.dismiss()
        val map=NightMap(this,owner.nightChart)
        val win=map.window
        fun live()=owner===field && ownsModal(win)
        map.onSurvey={ if(live()) showPanel(Panel.SURVEY) }
        map.onManage={ if(live()) showTrailmarks() }
        map.onMark={ if(live()) { owner.requestTrailmark(0); win.dismiss() } }
        playCue(GlassCue.UI)
        presentModal(win,Panel.SURVEY)
        if(live()) {
            map.place(follow)
            owner.readNightStores { stores ->
                if(live()) { owner.nightChart.stores(stores); map.refresh() }
            }
        }
    }

    private fun showActions(drawer:Boolean=false) {
        val owner=field
        val road=owner.packRoad() ?: return
        val page=road.roots ?: return
        if(page.dead || !owner.gameplayAllowed || dialog!=null)return
        val routes=(0 until page.tabCount).toMutableList()
        routes.add(6)
        if(page.tabCount==6)routes.add(8)
        routes.addAll(listOf(9,10,11,12,13))
        val extras=linkedMapOf<Int,String>()
        if(!page.open){
            if(road.actionable)extras[21]=road.prompt()
            if(FieldChoice.fishingHere(page))extras[22]="Fish"
            for(i in 3..5)if(road.slot(i)!=0)extras[20+i]=road.command(i)
        }
        val prefs=controls.read()
        hardware.reset()
        val wheel=ActionRose.dialog(this,page.page,routes.toIntArray(),drawer,!prefs.reduceWeatherMotion,prefs.haptics,extras,road){id->
            owner.post {
                if(owner!==field || owner.packRoad()?.session!=road.session || dialog!=null || !owner.gameplayAllowed)return@post
                when(id){
                    3->showMerchant()
                    9->openBuildDesk()
                    10,11,13->showNightPack(destination=id)
                    12->showNightMap()
                    22->owner.navigatePackTab(road.session,3)
                    in 21..25->owner.chooseExtra(road,id-20)
                    else->owner.navigatePackTab(road.session,id)
                }
            }
        }
        presentModal(wheel,Panel.BACKPACK)
    }

    private fun showMerchant() {
        val owner=field
        val sid=owner.packRoad()?.takeIf{it.roots?.dead==false}?.session ?: return
        hardware.reset()
        val lease=AtomicBoolean(true)
        val slot=FrameLayout(this)
        val window=FieldworkSkin.builder(this).setView(slot).create()
        var store:MarketDesk?=null
        fun update(order:MarketOrder?) {
            if(owner===field && ownsModal(window))owner.marketSite(lease,sid,order){page,quote,stage,message->
                if(owner===field && ownsModal(window)){
                    val sheet=store
                    if(sheet==null) {
                        val next=MarketDesk(this,page,quote,stage,::update){window.dismiss()}
                        store=next
                        slot.removeAllViews()
                        slot.addView(next,FrameLayout.LayoutParams(-1,-1))
                    }else sheet.refresh(page,quote,stage,message)
                }
            }
        }
        slot.addView(TextView(this).apply {
            text="Reading the stall…";gravity=Gravity.CENTER; setTextColor(FieldworkSkin.amber)
        })
        slot.addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener{
            override fun onViewAttachedToWindow(v:View)=Unit
            override fun onViewDetachedFromWindow(v:View){lease.set(false)}
        })
        replaceDialog(window)
        window.window?.setLayout(-1,-1)
        update(null)
    }

    private fun openBuildDesk() {
        val owner=field
        val road=owner.packRoad()?.takeIf { it.expedition && !it.duel && !it.fighting && it.roots?.dead==false } ?: return
        hardware.reset()
        val lease=AtomicBoolean(true)
        lateinit var window:AlertDialog
        lateinit var desk:BuildDesk
        fun update(prior:BuildWindow?,words:IntArray) {
            if(owner===field && ownsModal(window))owner.buildSite(lease,prior,words){site,receipt->
                if(owner===field && ownsModal(window))desk.refresh(site,receipt)
            }
        }
        desk=BuildDesk(this,::update,MasonFolio.recover(road.sites,road.landmarks)){window.dismiss()}
        desk.addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener{
            override fun onViewAttachedToWindow(v:View)=Unit
            override fun onViewDetachedFromWindow(v:View){lease.set(false)}
        })
        window=FieldworkSkin.builder(this).setView(desk).create()
        replaceDialog(window)
        window.window?.setLayout(-1,-1)
        update(null,IntArray(0))
    }

    private fun showNightPack(gear:Boolean=false,destination:Int=11,fromPause:AlertDialog?=null) {
        val owner=field
        if(fromPause==null) {
            if(dialog!=null || !owner.gameplayAllowed) return
        } else {
            // Hand the paused session directly to the new sheet. A dismiss
            // callback here would briefly resume movement and the simulation.
            if(panel!=Panel.PAUSE || !ownsModal(fromPause) || !owner.packTransferReady) return
            fromPause.setOnDismissListener(null)
            fromPause.dismiss()
        }
        hardware.reset()
        owner.setMenuOpen(true)
        val sheet=NightPack(this,backpackCatalog(),owner.mode,hero,gear,owner.packRoad(),owner.hasPatternBook())
        val win=sheet.window
        fun live()=owner===field && ownsModal(win)
        sheet.onActions={ if(live()){
            win.dismiss()
            owner.post { if(owner===field)showActions(true) }
        } }
        sheet.onBuild={ if(live())openBuildDesk() }
        sheet.fieldArmed=owner.fieldArmed
        sheet.kilnAvailable=owner.hasKiln()
        if(owner.packRoad()?.expedition==true)sheet.onFieldReport={
            if(live())owner.readFieldReport { report,memory ->
                if(live())sheet.showFieldReport(report,owner.displayReading(),memory)
            }
        }
        sheet.onQuietVisit={ quote ->
            if(live() && owner.offerVisit(quote))win.dismiss()
        }
        sheet.onLeaveMoss={ quote ->
            if(live() && owner.offerNest(quote))win.dismiss()
        }
        sheet.onHomeWork={ plan,work ->
            if(live() && owner.requestHomeWork(plan,work)) { win.dismiss(); true } else false
        }
        sheet.onTrade={ quote,order ->
            if(live() && owner.acceptOrder(quote,order)) { win.dismiss(); true } else false
        }
        sheet.onFire={ quote,offer ->
            if(live() && owner.fireKiln(quote,offer))win.dismiss()
        }
        sheet.onFieldWeapon={
            if(live() && owner.packRoad()?.let { it.expedition && !it.duel && it.roots?.dead==false }==true) {
                toggleFieldWeapon(owner)
                win.dismiss()
            }
        }
        sheet.onAction={ action -> if(live()) when(action) {
            NightPack.Action.PACK -> showPanel(Panel.BACKPACK)
            NightPack.Action.EQUIPMENT -> if(owner.hasPatternBook())showPatternBook(owner,win)
            NightPack.Action.MAP -> showNightMap()
            NightPack.Action.JOURNAL -> showPanel(Panel.JOURNAL)
            NightPack.Action.CRAFT -> showPanel(Panel.WORKSHOP)
        } }
        sheet.onHomeBearing={ session,point ->
            val heading=if(live())owner.nightChart.followHome(session,owner.packRoad(),point) else null
            if(heading!=null)showNightMap(heading)
            heading!=null
        }
        sheet.onFollow={ session,place ->
            val accepted=live() && owner.nightChart.followJournal(session,owner.packRoad(),place)
            if(accepted)showNightMap(place)
            accepted
        }
        sheet.onRoad={ session,page -> if(live()) {
            if(page==3)showMerchant() else {
                owner.navigatePackTab(session,page)
                win.dismiss()
            }
        } }
        sheet.onEquip={ tile -> if(live()) {
            selectTool(tile)
            win.dismiss()
        } }
        sheet.onRecipe={ plan -> if(live()) showPanel(Panel.WORKSHOP,plan) }
        sheet.onMake={ plan,amount -> if(live()) {
            win.dismiss()
            owner.requestCraft(plan,amount)
        } }
        playCue(GlassCue.UI)
        presentModal(win,Panel.BACKPACK)
        if(live()) {
            sheet.place()
            if(destination==10)sheet.openHousePlan()
            if(destination==13)sheet.showExpeditionJournal()
            if(sheet.kilnAvailable)owner.readKiln { if(live())sheet.showKiln(it) }
            owner.readNightStores({ quote -> if(live())sheet.houseOrders=quote },
                { plan -> if(live())sheet.homePlan=plan }) { stores ->
                if(live()) { owner.nightChart.stores(stores); sheet.showStores(stores) }
            }
            if(owner.hasPatternBook()) owner.readPatternBook { sid,page ->
                if(!live()) return@readPatternBook
                sheet.enableLoadouts(owner.outfitKey(hero),page[1],
                    { mask,ready -> owner.previewOutfit(sid,mask,ready) },
                    { mask -> if(live() && owner.equipOutfit(sid,page[1],mask)) win.dismiss() })
                sheet.showPatterns(page) { id ->
                    if(live()) {
                        owner.selectPattern(sid,page[1],id,id==page[2])
                        win.dismiss()
                    }
                }
            }
        }
    }

    // Both controls enter the same stance. AIR clears placement and held
    // input, but only the final stance belongs in the HUD and speech.
    private fun toggleFieldWeapon(owner:Field) {
        val draw=!owner.fieldArmed
        owner.selectMode(Tile.AIR)
        owner.setWeaponDrawn(draw)
        hotbar.refresh(stock,Tile.AIR)
        // Allow the Gear dialog to dismiss before announcing on the field.
        owner.post {
            if(owner===field && owner.isShown && owner.fieldArmed==draw)
                owner.announceForAccessibility(if(draw)
                    "Weapon drawn. Tap Target lock to track. Guard or flick Mount to dodge."
                    else "Weapon sheathed. Pick ready.")
        }
    }

    private fun selectTool(material:Tile) {
        field.selectMode(material)
        hotbar.refresh(stock,material)
        val title=if(material==Tile.AIR) "Mine" else "Build with ${material.name.lowercase()}"
        field.announceForAccessibility(title)
        val layer=field.notices
        if(layer!=null)layer.select(material)
        else Toast.makeText(this,title,Toast.LENGTH_SHORT).show()
    }
    private fun applyControlProfile() {
        if(!::controls.isInitialized) return
        val profile=controls.read()
        field.applyProfile(profile)
        deck?.update(profile.mirrored,profile.haptics)
        updateHoldTool?.invoke(profile.holdBuildAim)
        val compact=resources.configuration.smallestScreenWidthDp in 1..599 && !isInMultiWindowMode
        val desired=if(profile.compactLandscape && compact) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if(requestedOrientation!=desired) requestedOrientation=desired
        if(hasWindowFocus()) showImmersive(profile.immersive)
    }
    private fun showImmersive(enabled:Boolean) {
        if(android.os.Build.VERSION.SDK_INT>=30) window.insetsController?.let {
            it.systemBarsBehavior=WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if(enabled) it.hide(WindowInsets.Type.systemBars()) else it.show(WindowInsets.Type.systemBars())
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility=if(enabled) View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION else 0
        }
    }
    override fun onWindowFocusChanged(hasFocus:Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if(!::hardware.isInitialized) return
        if(!hasFocus) hardware.reset() else if(dialog==null) showImmersive(controls.read().immersive)
    }
    private val eidolithRuntime = EidolithNativeRuntime()
    private fun uploadPrismaTerrainAtlasToVulkan() {
        runCatching {
            val opts = android.graphics.BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
            }
            val bmp = assets.open(PrismaAtlas.TERRAIN_ASSET).use {
                android.graphics.BitmapFactory.decodeStream(it, null, opts)
            } ?: return
            if (bmp.width == PrismaAtlas.TERRAIN_WIDTH && bmp.height == PrismaAtlas.TERRAIN_HEIGHT) {
                val bytes = ByteArray(bmp.width * bmp.height * 4)
                val buf = java.nio.ByteBuffer.wrap(bytes)
                bmp.copyPixelsToBuffer(buf)
                eidolithRuntime.uploadTerrainAtlas(bmp.width, bmp.height, bytes)
            }
            bmp.recycle()
        }
    }
    // Publish the cached rate from the UI thread. Query on attachment and mode changes, not
    // from every frame submission. Recheck on folding and activity migration.
    @Volatile internal var liveDisplayHz = 60
        private set
    private val displayEvents=object:android.hardware.display.DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId:Int) = refresh()
        override fun onDisplayRemoved(displayId:Int) = refresh()
        override fun onDisplayChanged(displayId:Int) = refresh()
        private fun refresh() { liveDisplayHz=currentDisplayHz() }
    }
    private fun currentDisplayHz(): Int =
        if (android.os.Build.VERSION.SDK_INT >= 30) (display?.refreshRate ?: 60f).toInt().coerceAtLeast(1) else 60
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onTrimMemory(level:Int) {
        super.onTrimMemory(level)
        // UI_HIDDEN is also sent for a normal task switch or fold.
        if(::field.isInitialized && level>=android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW &&
            level!=android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)field.deferSpareTerrain()
    }
    override fun onConfigurationChanged(configuration:android.content.res.Configuration) {
        super.onConfigurationChanged(configuration)
        liveDisplayHz=currentDisplayHz()
        recordLifecycleTransition("config_resize_or_rotation", isRealFold = false)
        applyControlProfile()
    }
    override fun dispatchGenericMotionEvent(event:MotionEvent):Boolean {
        if(::hardware.isInitialized && dialog==null && hasWindowFocus() && field.isShown && field.gameplayAllowed && hardware.motion(event)) return true
        return super.dispatchGenericMotionEvent(event)
    }
    override fun dispatchKeyEvent(event:KeyEvent):Boolean {
        if(::hardware.isInitialized && dialog==null && hasWindowFocus() && field.isShown && field.gameplayAllowed && hardware.key(event,currentFocus is Button)) return true
        return super.dispatchKeyEvent(event)
    }
    override fun onStart() { super.onStart(); posture.start(); hardware.start() }
    override fun onStop() { hardware.stop(); posture.stop(); super.onStop() }
    @Deprecated("Intercepts Back for LUMEN overlay menu")
    override fun onBackPressed() {
        if(::field.isInitialized && field.lumenOverlay.isOpen) { field.lumenOverlay.close(); return }
        @Suppress("DEPRECATION") super.onBackPressed()
    }
    override fun onResume() {
        super.onResume()
        measureStage("resume")
        val st = if(panel!=null) EidolithNativeRuntime.LIFECYCLE_PAUSED_MENU else EidolithNativeRuntime.LIFECYCLE_ACTIVE_PLAY
        activeLifecycleState = st
        eidolithRuntime.setLifecycleState(st)
        eidolithRuntime.setPaused(false)
        liveDisplayHz=currentDisplayHz()
        if(android.os.Build.VERSION.SDK_INT>=30) {
            getSystemService(android.hardware.display.DisplayManager::class.java)
                ?.registerDisplayListener(displayEvents, null)
        }
        eidolithRuntime.step(displayHz = liveDisplayHz)
        recordLifecycleTransition("activity_resume")
        if (!eidolithRuntime.isAudioActive) glass.resume()
        field.resume()
    }
    override fun onPause() {
        if(android.os.Build.VERSION.SDK_INT>=30) {
            getSystemService(android.hardware.display.DisplayManager::class.java)
                ?.unregisterDisplayListener(displayEvents)
        }
        if(pendingDiagnosticsRequest==null) {
            activeLifecycleState = EidolithNativeRuntime.LIFECYCLE_BACKGROUNDED
            eidolithRuntime.setLifecycleState(EidolithNativeRuntime.LIFECYCLE_BACKGROUNDED)
        } else {
            activeLifecycleState = EidolithNativeRuntime.LIFECYCLE_DOCUMENT_PICKER
        }
        recordLifecycleTransition("activity_pause")
        eidolithRuntime.setPaused(true)
        if(scaffoldLease!=null) dialog?.setMessage("Reading paused. Reopen the check from the Journal for a current observation.")
        releaseModalReads(); hardware.reset(); field.pause(); glass.pause(); super.onPause()
    }
    /** Exercise the real worker gate without pretending the fixture is a physical posture. */
    internal fun viewportGateForDebug(visible:Boolean) {
        check(BuildConfig.DEBUG && android.os.Looper.myLooper()==android.os.Looper.getMainLooper())
        field.setViewportPlayable(visible)
    }
    /** Only instrumentation running in this disposable River process can install
     * an input driver. There is no intent, file, console or release entry point. */
    internal fun driveForDebug(driver:((EidolithNativeRuntime,Long)->Unit)?) {
        check(BuildConfig.DEBUG && BuildConfig.RIVER_REPORT)
        field.driverForDebug=driver
    }
    /** Instrumentation may wait for already queued writes; does not mutate the world or expose saves. */
    fun afterWorldLaneForDebug(probe:Runnable) {
        check(BuildConfig.DEBUG)
        WorldLane.worker.execute(probe)
    }
    /** Instrumentation/in-game diagnostics may read live SENTINEL JSON from EIDOLITH without ADB. */
    fun exportNativeSentinelJson(): String = eidolithRuntime.exportSentinelJson()
    /** Combined no-ADB JSON report with version, renderer backend status, SENTINEL pacing, and Canvas diagnostics. */
    fun buildEidolithDiagnosticsJson(): String {
        val sentinelRaw = runCatching { org.json.JSONObject(eidolithRuntime.exportSentinelJson()) }.getOrElse { org.json.JSONObject() }
        val backendRaw = runCatching { org.json.JSONObject(eidolithRuntime.getBackendInfoJson()) }.getOrElse { org.json.JSONObject() }
        val flightRaw = runCatching { org.json.JSONObject(stallFlightLog.exportJson()) }.getOrElse { org.json.JSONObject() }
        val transitionsRaw = org.json.JSONArray().apply {
            synchronized(lifecycleTransitions) {
                lifecycleTransitions.forEach { entry ->
                    runCatching { put(org.json.JSONObject(entry)) }
                }
            }
        }
        return org.json.JSONObject().apply {
            put("app_version", BuildConfig.VERSION_NAME)
            put("git_short_sha", BuildConfig.GIT_SHORT_SHA)
            put("build_flavor", BuildConfig.BUILD_FLAVOR_LABEL)
            put("version_code", BuildConfig.VERSION_CODE)
            put("posture", currentPostureLabel)
            put("fold_transitions_verified", foldTransitionsCount)
            put("audio_owner", if (eidolithRuntime.isAudioActive) "RESONANCE_AAUDIO" else "GLASSSOUND_FALLBACK")
            put("scene_atlas_uploaded", fenUploaded)
            put("renderer_backend", backendRaw)
            put("kotlin_timing", field.kotlinTimingSummary())
            put("frame_intervals",field.frameIntervals())
            put("hero_motion",field.movementReading())
            put("heap_java_bytes",Runtime.getRuntime().let { it.totalMemory()-it.freeMemory() })
            put("heap_native_bytes",android.os.Debug.getNativeHeapAllocatedSize())
            if(android.os.Build.VERSION.SDK_INT>=29) {
                getSystemService(android.os.PowerManager::class.java)?.let { put("thermal_status",it.currentThermalStatus) }
            }
            put("sentinel", sentinelRaw)
            put("stall_flight_record", flightRaw)
            put("lifecycle_transitions", transitionsRaw)
            put("canvas_diagnostics", field.diagnostics())
        }.toString(2)
    }
    override fun onDestroy() {
        pendingDiagnosticsRequest=null
        pendingDiagnosticsSnapshot=null
        pendingSaveDocument=null
        saveDocumentSignal?.cancel(); saveDocumentSignal=null
        pendingImportDocument=null
        importDocumentSignal?.cancel(); importDocumentSignal=null
        importCommitLease?.set(false); importCommitLease=null
        releaseModalReads()
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        dialog=null
        field.close()
        eidolithRuntime.close()
        glass.close()
        measureStage("closed")
        super.onDestroy()
    }
}

private const val FIRST_SHIFT_TITLE = "First field shift"
private data class FirstShiftNote(val page:JournalPage,val destination:FirstShiftGuide.Destination)
private const val PERIOD = 16_666_667L
private const val SEED = 237019L
private data class Area(val cols: Int, val rows: Int, val unit: Float)
private data class Edit(val aim:MobileIntent?,val material:Tile,val generation:Long,val modeRevision:Long,
                        val held:HoldBuildAim.Request?=null)
private data class ToolAimPress(val scope:HoldBuildAim.Scope,val aimRise:Long)
private data class Dig(val x:Int,val y:Int)
private enum class CampAction { BUILD,REST,PILOT,PROSPECT,BELL,WISP }
private data class CampRequest(val aim:MobileIntent,val action:CampAction,val generation:Long,val wispLease:Long=-1L)
private data class Look(val x:Float=0f,val y:Float=0f)
private data class MenuGate(val open:Boolean=false,val revision:Long=0L)
private data class ViewportPlayGate(val playable:Boolean=false,val revision:Long=0L)
private data class BuildPreview(val material:Tile,val cell:Dig,val status:PlacementStatus,val generation:Long)
private data class CampFramePreview(val arm:Any,val scope:SwitchbackPreviewLease.Scope,
    val placement:CampFootprintPreview.View)
private data class StepPreview(val arm:SwitchbackPreviewLease.Arm,val scope:SwitchbackPreviewLease.Scope,
    val footprint:SwitchbackPreviewLease.Footprint,val status:SwitchbackStatus)
private data class SwitchbackCommit(val footprint:SwitchbackPreviewLease.Footprint,val tick:Long)
internal data class DrawnSwitchbackProof(val tick:Long,val armed:Boolean,
    val drawn:SwitchbackPreviewLease.Footprint?,val stone:Int,
    val accepted:SwitchbackPreviewLease.Footprint?=null,val acceptedTick:Long?=null)
private data class BuildCommitNotice(val edit:Edit,val label:BuildCommitLabel,val receipt:PlacementResult,
                                     val tick:Long,val expiresAt:Long)
internal data class DrawnBuildPreview(val material:Tile,val x:Int?,val y:Int?,val status:PlacementStatus?,
                                     val tick:Long,val stock:Int,val hint:String,
                                     val committedTick:Long?=null,val committed:Boolean?=null,
                                     val committedStatus:PlacementStatus?=null,val committedCaption:String?=null)
private data class Frame(val seed:Long,val flumeDatum:Int,val area: Area, val left: Int, val top: Int, val rasterEpoch:Long, val terrainRaster:FrameTerrainRaster, val layers:TerrainLayers, val cells: IntArray, val classicOverride:IntArray?, val geology:ByteArray?, val index:RasterIndex, val oreAppearance:ByteArray, val wetLampTiles:IntArray,
                         val x0: Double, val y0: Double, val x: Double, val y: Double,
                         val strideBefore:SurveyorStride.Pose,val strideAfter:SurveyorStride.Pose,val gaitPhase:Double,val pivotFrame:Int,val pivotLeft:Boolean,val sprinting:Boolean,
                         val pivotTravel:Double,val turning:Boolean,val facingLeft:Boolean,
                         val stepFrame:Int,val stepLeft:Boolean,val descent:Int,val sailing:Boolean,val floorContact:Boolean,val idleAge:Int,
                         val flight:SurveyorFlight.Pose,val landingAge:Int,
                         val time: Long, val earth: Int, val lumen: Int, val moss: Int, val stone: Int, val saveNotice: String?,
                         val clockTicks: Long, val day: Double, val weather: Weather,val rainWindow:RainWindow,val shelter:RainShelterStatus,
                         val animals: List<Sighting>, val animalMotion:MosskipperMotion.Frame,
                         val wildlifeMenu:Long,val wildlifeViewport:Long,val wildlifeLifecycle:Long,val controlRevision:Long,val reach: ListeningReach?,
                         val upgraded: Boolean, val target: Dig?, val build:BuildPreview?, val committedBuild:BuildCommitNotice?, val progress: Float,
                         val lights: LightField?, val biome: Biome, val warning: StrikeWarning?,
                         val resolve: Int, val exhausted: Boolean, val reaction: EncounterEvent, val survey: SurveyStep, val guideMode:Tile,
                         val pins:List<Trailmark>, val route:TrailRoute?, val surveyLine:SurveyLine?, val camps:List<Dig>,val echo:EchoDiscovery?,val look:Look,val landmark:FieldLandmark?,val moths:List<MirrorMoth>,val strata:StrataSlice?,val twoLights:JournalPage,val mineNotice:String?,val mineReceipt:MiningReceipt?,val miningChips:MiningChipBurst?,val mineFocus:MiningRefusalFocus?,val seamFace:Dig?,val bell:BellView?,val wisps:List<WispView>,val heldBuild:HeldBuildWorker.Preview?,val step:StepPreview?,val lastStepCommit:SwitchbackCommit?,val campFootprint:CampFramePreview?,val grounded:Boolean=false,val visibility:PrismaVisibilityMask?=null,val road:WaterRoad?=null,val wildScene:WildScene?=null,val coastReceipt:String?=null,val catchUntil:Long=0L,val grapple:GrapplePreview?=null,
                         val leviathan:LeviathanScene?=null,val fires:WayfirePage?=null,val vault:VaultSign?=null,val seamNote:SeamNote?=null,val hoistWork:Int=0,
                         val spearHit:Longpoint?=null,val toolWork:WorkStroke?=null,
                         val fletching:Fletching?=null,val hurtAge:Int=GuardMotion.QUIET,
                         val maulHit:AnvilStroke?=null,val spindle:SpellSpindle?=null,val lastwick:Lastwick?=null,val shearlight:Shearlight?=null)

internal fun expeditionPreferences(context: Context) =
    context.getSharedPreferences("vesper_worlds_v1", Context.MODE_PRIVATE)

internal object WorldLane {
    // One ordered lane for every slot. Each Field retains its original slot and store.
    val worker=ScheduledThreadPoolExecutor(1) { work ->
        Thread(work,"vesper-world").apply { isDaemon=true }
    }.also { it.removeOnCancelPolicy=true }
}
private class Field(context: Context, private val slot:WorldSlot, private val slotDirectory:SlotDirectory,
    private val chime:(GlassCue)->Unit, private val score:(Double,Weather,Boolean,Biome,Moonwake)->Unit, private val echoTone:(Int)->Unit,
    private val spatialChime:(GlassCue,Double,Double)->Unit,
    private val landingChime:(Double)->Unit,
    private val onNativeFrame:(Float,Float,Boolean,Int,Boolean)->Unit = { _,_,_,_,_ -> },
    private val onNativeSync:(Long,Long,Long,Long,Long)->Unit = { _,_,_,_,_ -> },
    private val onNativeAuthorizeEdit:(Long,Long,Int,Float,Float)->Boolean = { _,_,_,_,_ -> true },
    private val onNativeBeginSession:(Long)->Unit = {},
    private val onNativeStepBody:(Double,Double,Double,Boolean,Double,Boolean,Int,DoubleArray)->Int = { _,_,_,_,_,_,_,_ -> -1 },
    private val nativeWorldRuntime:EidolithNativeRuntime? = null,
    private val onVulkanProofChanged:(Boolean)->Unit = {},
    private val onWorldLoadFailed:(SessionLoadOutcome.Failed)->Unit = {},
    private val onRetired:()->Unit = {},
    private val onNativeTileEdit:(Long,Long,Int,Float,Float)->Unit = { _,_,_,_,_ -> },
    private val onNativeSound:(Int,Int,Float,Float,Float)->Unit = { _,_,_,_,_ -> },
    private val onLandmarkSound:(HorizonSound.Cue)->Unit = {},
    private val isNativeAudioActive:()->Boolean = { false },
    private val onVulkanRender:(Int,Int,ShortArray,ByteArray,Float,Float,Float,Int,Int,Int,Int,Float,LumenQuadBatch,LumenQuadBatch,Boolean,Boolean)->Boolean = { _,_,_,_,_,_,_,_,_,_,_,_,_,_,_,_ -> false },
    private val stallFlightLog:StallFlightLog? = null,
    private val readLifecycleState:()->Int = { EidolithNativeRuntime.LIFECYCLE_ACTIVE_PLAY },
    private val consumeColdUpload:()->Boolean = { false },
    private val isSaveIoActive:()->Boolean = { false },
    private val onSaveIoChanged:(Boolean)->Unit = {},
    private val inventoryChanged:(Stock)->Unit) : View(context) {
    private val vkBgBatch=LumenQuadBatch(LumenQuadBatch.FIELD_BACK)
    private val skyTransit=SkyTransit()
    private val vkFgBatch=LumenQuadBatch(LumenQuadBatch.FIELD_FRONT,reserveForHud=LumenQuadBatch.HUD_RESERVE)
    val lumenOverlay=LumenOverlayMenu()
    private var uiAtlas:LumenUiAtlas?=null
    private var groundCoverReady=false
    private var clearingReady=false
    @Volatile private var clearingSeen=false
    fun clearingReading():String=when {
        !BuildConfig.MYCELITH -> "Mycelith off"
        !clearingReady -> "Mycelith atlas unavailable"
        clearingSeen -> "Mycelith sent to Vulkan"
        else -> "Mycelith loaded · clearing unseen"
    }
    fun bindSceneAtlas(ready:Boolean,cover:Boolean=false,cloth:Boolean=false,resident:Boolean=false,
                       crowned:Boolean=false) {
        clearingReady=resident && ready
        vkFgBatch.pearlFrondsReady=clearingReady && crowned
        clearingSeen=false
        vkBgBatch.signalClothReady=cloth
        vkBgBatch.joineryReady=cloth
        groundCoverReady=cover
        vkBgBatch.artReady=ready
        vkFgBatch.artReady=ready
    }
    fun bindUiAtlas(atlas:LumenUiAtlas?) { uiAtlas=atlas }
    private val proofOnly=LongArray(4)
    private val proofWithCosts=LongArray(12)
    private val worldPoseBuf=DoubleArray(3)
    private val worldMetaBuf=LongArray(3)
    private val bellViewBuf=LongArray(6)
    private var rustBellSite:BellSite?=null
    private var rustBellView:BellView=BellView(BellState.IDLE)
    private var classicTileScratch=ByteArray(0)
    @Volatile private var nativeWorldSessionId=0L
    private var continentalRasterScratch = ByteArray(0)
    @Volatile private var vulkanSurfaceAttached=false
    @Volatile private var vulkanProvenCurrentEpoch=false
    @Volatile private var lastReportedProof=false
    @Volatile private var lastProvenEpoch=0L
    @Volatile private var lastProvenGeneration=0L
    private val hasLiveSurface get() = active && viewportPlaying && vulkanSurfaceAttached && vulkanProvenCurrentEpoch
    val gameplayAllowed: Boolean get() = hasLiveSurface && !menuGate.open
    val packTransferReady get() = hasLiveSurface && menuGate.open && packRoad()?.expedition==true
    fun setVulkanSurfaceAttached(attached:Boolean) {
        vulkanSurfaceAttached=attached
        if(!attached) {
            vulkanProvenCurrentEpoch=false
            resetControl()
            if(lastReportedProof) {
                lastReportedProof=false
                onVulkanProofChanged(false)
            }
        } else {
            vulkanProvenCurrentEpoch=false
            lastReportedProof=false
        }
    }
    private val bodyStateBuf=DoubleArray(3)
    // The worker publishes complete layers. Only a successful submission can
    // become the baseline for a later native cache hit.
    private var submittedLayers:TerrainLayers?=null
    @Volatile private var layerReuses=0L
    @Volatile private var layerBuilds=0L
    @Volatile private var layerTimeNs=0L
    @Volatile private var layerPeakNs=0L
    private var proofSource:ByteArray?=null
    private var proofRock:ByteArray?=null
    private var proofLight:ByteArray?=null
    @Volatile private var lastKotlinPrepUs=0L
    @Volatile private var lastJniSubmitUs=0L
    @Volatile private var vkTerrainCacheHits=0L
    @Volatile private var vkTerrainCacheMisses=0L
    @Volatile private var onDrawCalls=0L
    @Volatile private var vulkanSubmittedFrames=0L
    @Volatile private var sceneRevision=0L
    // QA-only pass isolation mask (bit 0 = terrain, 1 = actors, 2 = effects, 3 = HUD).
    @Volatile var qaPassMask=0x0F
    private var arrivalTick=0L
    private var arrival=""
    private var rightRailWidthPx=0f
    fun frameIntervals():org.json.JSONObject {
        fun buckets(w:FrameWindow)=org.json.JSONObject().apply {
            put("samples",w.samples)
            for(q in intArrayOf(50,95,99))put("p"+q+"_ms",w.percentileMs(q) ?: org.json.JSONObject.NULL)
        }
        fun range(r:SceneRange)=org.json.JSONObject().apply {
            val data=r.sortedUs()
            put("samples",data.size)
            for(q in intArrayOf(50,95,99))put("p"+q+"_us",
                if(data.isEmpty())org.json.JSONObject.NULL else data[(data.size*q+99)/100-1])
            put("worst_us",r.worstUs)
        }
        fun crossings(s:SceneIntervals)=org.json.JSONObject().apply {
            put("crossings",s.crossings)
            put("last_from",s.from)
            put("last_to",s.to)
            put("intervals",s.pairs)
            put("same_present",s.samePresent)
            put("gaps_over_50ms",s.gaps)
            put("over_budget",s.overBudget)
            put("estimated_missed_vsyncs",s.missedPeriods)
            put("callbacks",range(s.intervals))
            put("background_cpu",range(s.builderCpu))
            put("worst_previous_background_cpu_us",s.worstPreviousBuilderUs)
            put("worst_previous_prep_us",s.worstPreviousPrepUs)
            put("worst_previous_jni_us",s.worstPreviousJniUs)
        }
        return org.json.JSONObject().apply {
            put("bucket_ms",1)
            put("overflow_ms",250)
            put("callback",buckets(frameTimes))
            put("active_play",buckets(playTiming.recent).apply {
                put("intervals",playTiming.pairs)
                put("same_present",playTiming.repeatedPresent)
                put("gaps_over_50ms",playTiming.stalls)
                put("worst_us",playTiming.worstUs)
                put("previous_frame",playTiming.worstPreviousFrame)
                put("previous_prep_us",playTiming.worstPreviousPrepUs)
                put("previous_jni_us",playTiming.worstPreviousJniUs)
            })
            put("scene_transitions",org.json.JSONObject().apply {
                put("window_ms",400)
                put("recent_capacity",240)
                put("current_display_hz",(context as? MainActivity)?.liveDisplayHz ?: 0)
                put("star_cache_hits",vkBgBatch.starHits)
                put("star_cache_fills",vkBgBatch.starBuilds)
                put("biome",crossings(playTiming.biome))
                put("depth",crossings(playTiming.depth))
                put("rain",crossings(playTiming.rain))
                put("steady",crossings(playTiming.steady))
            })
            put("action_changes",roadAccessibility.changes)
            put("action_repeats",roadAccessibility.repeats)
            put("redraw",buckets(drawTimes))
            latest?.road?.scenery?.let { sky ->
                put("region_active",sky.horizon)
                put("region_switches",sky.skyChanges)
                put("region_column_reads",sky.skyReads)
                put("region_sample",sky.sampledRegion)
                put("region_sample_changes",sky.sampleChanges)
                put("region_support_pct",sky.regionalShare)
                put("region_neighbor",sky.neighbor)
                put("approach_pct",sky.approach)
                put("enclosure_pct",sky.shade)
                put("sky_blends",skyTransit.starts)
            }
            put("grove_columns",latest?.road?.scenery?.forest?.size?.div(7) ?: 0)
            put("bg_dropped",vkBgBatch.dropped)
            put("mask_hits",layerReuses)
            put("mask_fills",layerBuilds)
            put("layer_build_us",layerTimeNs/1000L)
            put("layer_peak_us",layerPeakNs/1000L)
            put("strip_hits",fringeHits)
            put("strip_prepared",fringePrepared)
            put("worker_wakes",loop.wakes)
            put("worker_overruns",loop.overruns)
        }
    }
    fun kotlinTimingSummary(): String =
        "prep=${lastKotlinPrepUs}us jni=${lastJniSubmitUs}us terrainCache=${vkTerrainCacheHits}hit/${vkTerrainCacheMisses}miss onDrawCalls=$onDrawCalls vkSubmits=$vulkanSubmittedFrames sceneRev=$sceneRevision epoch=$lastProvenEpoch gen=$lastProvenGeneration rustWorldSid=$nativeWorldSessionId"
    fun updateRightRailWidth(px:Float) {
        val clamped=px.coerceAtLeast(0f)
        if(clamped!=rightRailWidthPx) rightRailWidthPx=clamped
    }
    private fun canonicalMaterialId(tileOrdinal:Int,installedLamp:Boolean=false):Int=when(tileOrdinal) {
        Tile.LUMEN.ordinal -> if(installedLamp) 5 else 4
        Tile.BEDROCK.ordinal -> 6
        else -> tileOrdinal.coerceIn(0,3)
    }
    private val thread=WorldLane.worker
    private val loop = WorldPulse(thread,PERIOD) {
        pulse()
        if(active && !menuGate.open && viewportGate.playable && !loadFailed)time else 0L
    }
    private var committedBytes:ByteArray?=null
    val saveSession get()=nativeWorldSessionId
    private val edits = ArrayBlockingQueue<Edit>(24)
    private val campRequests=ArrayBlockingQueue<CampRequest>(4)
    private val stepLease=SwitchbackPreviewLease()
    private var lastStepCommit:SwitchbackCommit?=null // World lane; only reported by the debug observer.
    private var drawnStep:SwitchbackPreviewLease.Drawn?=null
    private var lastStepHint:String?=null
    private var lastStepScope:SwitchbackPreviewLease.Scope?=null
    private val echo=LumenEcho()
    val wispsAvailable=(context.packageName=="com.shamelessabyss.vesperwake" ||
        context.packageName=="com.shamelessabyss.vesperwake.qa.omega") &&
        !BuildConfig.VULKAN_PROBE && !BuildConfig.WSI_PREVIEW
    private val wisps=LumenWisps()
    // Only this paid action's lease is synchronized here. Existing edits, Echo and Guard stay untouched.
    private val wispGate=Any()
    private var wispLease=0L
    private fun revokeWispInput() {
        synchronized(wispGate) {
            wispLease++
            if(armedCamp==CampAction.WISP) armedCamp=null
        }
    }
    private val echoRequest=AtomicInteger(0)
    private var echoMark:EchoDiscovery?=null
    private var echoUntil=0L
    @Volatile private var armedCamp:CampAction?=null
    @Volatile private var campBuildArm:Any?=null
    @Volatile private var placedLampThisVisit=false
    @Volatile private var witnessedCover:JournalPage?=null
    private val renderedInputProof=if(BuildConfig.DEBUG) DoubleArray(9) else null
    private val caveProbeOrigin=if(BuildConfig.DEBUG) IntArray(2) else null
    private val playTiming=PlayIntervals()
    private var recordedThroughMs=0L // save lane only
    private var sceneRegion=0
    private var sceneDepth=0
    private var sceneRain=0
    private var sceneBuilderUs=-1L
    private val frameTimes=FrameWindow()
    private val drawTimes=FrameWindow()
    private val drawWall=DrawWallSamples()
    private val thermals=VisualThermals()
    @Volatile private var quality=ThermalVisuals(CosmeticTier.FULL,ThermalReport.UNAVAILABLE,null)
    private val power=context.getSystemService(android.os.PowerManager::class.java)
    @Volatile private var lastThermalSeverity=0
    private val thermalPoll=object:Runnable {
        override fun run() {
            if(!active) return
            val state=if(android.os.Build.VERSION.SDK_INT>=29) runCatching { power?.currentThermalStatus }.getOrNull() else null
            if(state!=null) lastThermalSeverity=state.coerceAtLeast(0)
            aion.poll()
            quality=thermals.update(android.os.SystemClock.elapsedRealtime(),state)
            postDelayed(this,1000)
        }
    }
    private val silkRing=Silkcut.Ring()
    private var lastFrameVsyncNs=0L
    private var lastFrameExitNs=0L
    private var lastGcCount=0L
    private var lastTerrainCacheHit=false
    private var lastSubmittedQuadCount=0
    private val choreographer=Choreographer.getInstance()
    private val frameCallback=object:Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos:Long) {
            if(!active) return
            val cbStartNs=android.os.SystemClock.elapsedRealtimeNanos()
            val intervalUs=if(lastFrameVsyncNs>0L && frameTimeNanos>lastFrameVsyncNs) (frameTimeNanos-lastFrameVsyncNs)/1000L else 0L
            lastFrameVsyncNs=frameTimeNanos
            frameTimes.frame(frameTimeNanos)
            // System motion settings may change without a pause or refocus.
            if(frameTimeNanos>=motionReadAt) {
                reduceAmbientMotion=!android.animation.ValueAnimator.areAnimatorsEnabled()
                motionReadAt=frameTimeNanos+500_000_000L
            }
            val m=mobile
            val h=hardware
            val mx=(m.moveAxis+h.move).toFloat().coerceIn(-1f,1f)
            // World decode owns the Rust mutex until the new snapshot is ready.
            // Joining it from the UI thread here used to block the first animation callback.
            if(latest!=null && !loadFailed) onNativeFrame(mx,0f,jump.get()!=0,lastThermalSeverity,nativeWorldSessionId>0L)
            // Single frame scheduler drives LUMEN Vulkan submission directly —
            // completely independent of Android View invalidation.
            val sampleCosts=stallFlightLog!=null && intervalUs>StallFlightLog.ACTIVE_FREEZE_THRESHOLD_US
            val proof=if(sampleCosts || BuildConfig.NIGHTFALL && vulkanSubmittedFrames%6L==0L) proofWithCosts else proofOnly
            // A missing frame or revoked native handle cannot donate old timings.
            proof[0]=0L
            sceneRegion=0
            sceneBuilderUs=-1L
            latest?.let { p ->
                val timed=drawWall.shouldTime(active && viewportPlaying && !menuGate.open && isShown && hasWindowFocus())
                val began=if(timed) android.os.SystemClock.elapsedRealtimeNanos() else 0L
                try { renderWorldFrameVulkan(p,proof) } finally { layersDrawn.clear() }
                if(BuildConfig.NIGHTFALL && proof===proofWithCosts && gameplayAllowed)aion.presented(proof,lastKotlinPrepUs)
                vulkanSubmittedFrames++
                if(timed) drawWall.record(began,android.os.SystemClock.elapsedRealtimeNanos())
                drawTimes.frame(frameTimeNanos)
            }
            if(gameplayAllowed && isShown && hasWindowFocus() &&
                readLifecycleState()==StallFlightLog.LIFECYCLE_ACTIVE_PLAY) {
                if(BuildConfig.NIGHTFALL)aion.callback(intervalUs,(context as? MainActivity)?.liveDisplayHz ?: 0)
                playTiming.record(frameTimeNanos,nativeWorldSessionId,proof,vulkanSubmittedFrames,
                    lastKotlinPrepUs,lastJniSubmitUs,sceneRegion,sceneDepth,sceneRain,
                    sceneBuilderUs,(context as? MainActivity)?.liveDisplayHz ?: 0,width,height,
                    quality.rawStatus ?: -1)
            } else {
                if(BuildConfig.NIGHTFALL)aion.callback(0,0)
                playTiming.interrupt()
            }
            val cbExitNs=android.os.SystemClock.elapsedRealtimeNanos()
            stallFlightLog?.let { log ->
                val gcNow=runCatching { android.os.Debug.getRuntimeStat("art.gc.gc-count")?.toLongOrNull() ?: lastGcCount }.getOrDefault(lastGcCount)
                val gcDelta=(gcNow-lastGcCount).coerceAtLeast(0L)
                lastGcCount=gcNow
                val s=log.scratch
                s.frameId=vulkanSubmittedFrames
                s.vsyncNs=frameTimeNanos
                s.callbackStartNs=cbStartNs
                s.prevCallbackExitNs=lastFrameExitNs
                s.intervalUs=intervalUs
                s.lifecycleState=readLifecycleState()
                s.worldSessionId=nativeWorldSessionId
                s.surfaceGen=lastProvenGeneration
                s.requestEpoch=lastProvenEpoch
                s.prepUs=lastKotlinPrepUs
                s.jniCopyUs=lastJniSubmitUs
                s.quadCount=lastSubmittedQuadCount
                s.terrainCacheHit=lastTerrainCacheHit
                s.coldUpload=consumeColdUpload()
                s.saveIo=isSaveIoActive()
                s.gcCountDelta=gcDelta
                // No JSON serialization, audio query, or second Vulkan lock after a stall.
                s.workerCosts(proof)
                log.recordScratch()
            }
            lastFrameExitNs=cbExitNs
            choreographer.postFrameCallback(this)
        }
    }
    private data class CraftRequest(val plan:BackpackCatalog.Plan,val amount:Int)
    private val craftGate=Any()
    // Every read, mutation and clear is under craftGate; no second per-tick queue lock.
    private val recipes=ArrayDeque<CraftRequest>(8)
    private var workerWorkshopReceipt:WorkshopReceipt?=null
    private var publishedWorkshopReceipt:WorkshopReceipt?=null
    // Only View/main thread reads or writes this observation. Update it with the matching stock.
    private var workshopObservation:WorkshopReceipt?=null
    fun lastWorkshopReceipt():WorkshopReceipt?=workshopObservation
    private val mining=AtomicReference<Dig?>(null)
    private val mineTap=AtomicReference<Dig?>(null)
    private val hud=MobileHud(::setZoom,::peek)
    private val touchRoom=TouchRoomNotice()
    @Volatile private var look=Look()
    @Volatile private var mobile=MobileIntent()
    @Volatile private var hardware=ExternalAxes()
    @Volatile private var hardwareUse=false
    @Volatile private var buttonUse=false
    val cursor=AureliaCursor(context,::disarmTargeting)
    val aion=AionView(context)
    val huntFeedback=HuntFeedback(context)
    private data class AimTap(val intent:MobileIntent,val grove:SmartGrove?,val patrol:PatrolLock?,
        val generation:Long,val tool:Long,val press:StrikePress?,val window:StrikeWindow?,val encounter:AimEncounter,val confirmedPoint:Boolean)
    private val attackTap=AtomicReference<AimTap?>(null)
    private val groveGrip=GroveGrip()
    private var presentedBuild:BuildPreview?=null
    private var weaponLatched=false
    @Volatile private var fieldStrikes=0
    // WLD1 includes the cell under the Hero. Query at submission, before
    // movement for defenses and after movement for directional attacks.
    // Hunts, menu actions and construction still require their displayed revision.
    private val fieldWild=IntArray(28)
    private var lastChannel:SpellSpindle?=null
    private var lastMaul:AnvilStroke?=null
    private var heardHeelstrike:AnvilStroke?=null
    private val stormRing=Stormglass.Cue()
    private var spearImpact:Longpoint?=null
    private var lastShot:Fletching?=null
    private var lastWork:WorkStroke?=null
    private var lastHarvest:Shearlight?=null
    private var paidShoot:GillPearls?=null
    private fun fieldCommand(session:Long,verb:Int,vector:Int):Boolean {
        val rt=nativeWorldRuntime ?: return false
        if(session<=0 || session!=nativeWorldSessionId || (verb!=258 && verb!=262 && verb!=267 && verb!=Sunshot.VERB) ||
            verb==267 && vector!=1 && vector!= -1 ||
            rt.waterRoad(session,0,0,0x574c4431,fieldWild)!=0 ||
            fieldWild[0]!=0x574c4431 || fieldWild[14]!=0)return false
        val recent=latest
        val road=recent?.road
        val g=world
        val maul=verb==258 && road?.session==session && road.scenery?.worn?.hasKit(16)==true
        val before=if(maul || (verb==258 && g?.isGrounded==true && road?.session==session &&
            road.scenery?.worn?.hasKit(1)==true && (recent?.leviathan?.riposte ?: 0)>0))
            leviathanReader.read(rt,session,road) else null
        val solar=verb==Sunshot.VERB
        val revision=if(solar)g?.clockTicks?.toInt() ?: return false else fieldWild[10]
        val accepted=rt.waterRoad(session,revision,verb,vector,roadBuffer)==1
        if(accepted && (verb==258 || solar)) {
            val burst=if(solar && g!=null) {
                val falling=g.verticalVelocity>0.0
                g.syncFromNativeSnapshot()
                if(falling && g.verticalVelocity==-.30)Sunshot(g.x,g.y,g.clockTicks) else null
            } else null
            lastShot=if(road?.session==session && g!=null)
                Fletching.accepted(session,g.clockTicks,road.scenery?.worn ?: 0,vector,burst) else null
            if(burst!=null)post {
                if(gameplayAllowed && nativeWorldSessionId==session) {
                    chime(GlassCue.LUMEN)
                    tactile()
                }
            }
            lastChannel=if(verb==258 && road?.session==session && g!=null &&
                road.scenery?.worn?.hasKit(28)==true) {
                val volley=leviathanReader.read(rt,session,road)
                SpellSpindle.paid(session,g.clockTicks,g.terrainEpoch,vector,recent.clockTicks,road.scenery,volley,g.x,g.y)
            } else null
            lastMaul=if(maul && g!=null)
                AnvilStroke.read(session,g.clockTicks,g.terrainEpoch,g.x,g.y,vector,before,
                    leviathanReader.read(rt,session,road)) else null
            spearImpact=if(!maul && before!=null && g!=null)
                Longpoint.paid(session,g.clockTicks,g.terrainEpoch,before,leviathanReader.read(rt,session,road))
                else null
        }
        return accepted
    }
    private val evadeRequest=AtomicReference<EvadeRequest?>(null)
    fun evadeDisplay():EvadeState {
        val f=latest ?: return EvadeState.HIDDEN
        if(!fieldArmed || mode!=Tile.AIR || !gameplayAllowed || !atPlayerCamera() || f.exhausted ||
            armedCamp!=null || f.bell?.site!=null || stepLease.blocksOrdinary(aimRise) ||
            f.road?.session!=nativeWorldSessionId || f.wildlifeViewport!=viewportGate.revision ||
            f.wildlifeMenu!=menuGate.revision || f.wildlifeLifecycle!=wildlifeLifecycle)return EvadeState.HIDDEN
        return evadeState(f.road,f.leviathan)
    }
    fun saddlePress():SaddlePress? {
        val state=evadeDisplay()
        if(state==EvadeState.HIDDEN || !hasWindowFocus())return null
        return SaddlePress(nativeWorldSessionId,controlsGeneration,buildModeRevision,state==EvadeState.READY)
    }
    fun requestEvade(press:SaddlePress,direction:Int):Boolean {
        val tick=latest?.clockTicks ?: return false
        val order=EvadeRequest(press,direction,tick)
        return hasWindowFocus() && evadeDisplay()==EvadeState.READY &&
            order.valid(tick,nativeWorldSessionId,controlsGeneration,buildModeRevision) &&
            evadeRequest.compareAndSet(null,order)
    }
    private fun Frame.trackPatrol(prior:PatrolLock?,steer:MobileIntent?=null):PatrolLock? {
        if(!fieldArmed || mode!=Tile.AIR || !gameplayAllowed || !atPlayerCamera() || exhausted ||
            armedCamp!=null || bell?.site!=null || stepLease.blocksOrdinary(aimRise) ||
            road==null || road.session!=nativeWorldSessionId || wildlifeViewport!=viewportGate.revision ||
            wildlifeMenu!=menuGate.revision || wildlifeLifecycle!=this@Field.wildlifeLifecycle)return null
        val below=y-road.surfaceRow>=4.0
        // The raster has two padding tiles on each side. Keep the actor's
        // center and reticle inside the playable pane, including on folds.
        return PatrolLock.select(road,leviathan,clockTicks,x,y,area.cols*.5-3,area.rows*.5-3,prior,steer){ tx,ty ->
            val col=tx-left
            val row=ty-top
            val index=row*area.cols+col
            col in 0 until area.cols && row in 0 until area.rows && cells[index]==Tile.AIR.ordinal &&
                (!below || visibility?.isLit(index)==true)
        }
    }
    fun targetLock(){
        val frame=latest ?: return
        cursor.lock(frame.road,if(cursor.locked)null else frame.trackPatrol(null,resolvedControls()),fieldArmed)
    }
    fun autoTool():Tile? {
        val frame=latest ?: return null
        val point=resolvedControls().point
        if(frame.road?.duel==true || point==null)return Tile.AIR
        val col=point.column-frame.left;val row=point.row-frame.top
        if(col !in 0 until frame.area.cols || row !in 0 until frame.area.rows)return null
        if(frame.cells[row*frame.area.cols+col]!=Tile.AIR.ordinal)return Tile.AIR
        if(frame.earth>0)return Tile.EARTH
        if(frame.stone>0)return Tile.STONE
        if(frame.moss>0)return Tile.MOSS
        return Tile.AIR
    }
    private val ability=SkillQueue()
    var onControlsReset:(()->Unit)?=null
    var onCombatHud:((WaterRoad?,Int,Int,LeviathanScene?,MobileIntent?,Boolean)->Unit)?=null
    private fun encodeAim(x:Double,y:Double):Int {
        val n=hypot(x,y)
        if(n<.12 || !n.isFinite())return 0
        return ((x*100/n).roundToInt() shl 16) or ((y*100/n).roundToInt() and 65535)
    }
    fun startAttack() {
        if(!gameplayAllowed || !atPlayerCamera())return
        if(useSwitchback() || useHeldBuild() || campUse(resolvedControls()))return
        val combat=mode==Tile.AIR && (fieldArmed || latest?.road?.duel==true)
        cursor.press(combat)
        // With a lock the player already chose a bearing. A free press still
        // permits an aim drag, and Aim Only retains release-to-confirm.
        if(combat && cursor.locked && cursor.fire && resolvedControls().locked) {
            cursor.stroke?.onDown=true
            requestUse()
        }
    }
    fun aimAttack(x:Float,y:Float) {
        if(gameplayAllowed && latest!=null)cursor.drag(x,y)
    }
    private fun groveAim(f:Frame?,input:MobileIntent):SmartGrove? {
        if(f==null || f.road?.roots?.page!=1 || armedCamp!=null || stepLease.blocksOrdinary(aimRise) ||
            f.exhausted || f.bell?.site!=null || !atPlayerCamera())return null
        return SmartGrove.pick(f.road,input,f.x,f.y,cursor.smart,mode,fieldArmed){ x,y ->
            val col=x-f.left
            val row=y-f.top
            if(col in 0 until f.area.cols && row in 0 until f.area.rows)
                Tile.entries.getOrNull(f.cells[row*f.area.cols+col]) ?: Tile.BEDROCK
            else Tile.BEDROCK
        }
    }
    private fun disarmTargeting() {
        hardwareUse=false
        mobile=hud.rearmAim()
        holdForAccessibility=false
        buttonUse=false
        attackTap.set(null)
    }
    private fun requestUse(released:WorldPoint?=null){
        val p=latest ?: return
        if(!gameplayAllowed || !atPlayerCamera() || armedCamp!=null || stepLease.blocksOrdinary(aimRise))return
        val intent=if(released==null)resolvedControls() else mobile.directTap(released,p.x,p.y) ?: return
        if(!intent.aimActive)return
        if(mode==Tile.AIR) {
            val road=p.road
            val encounter=cursor.encounter
            if(!encounter.matches(road))return
            val window=if(fieldArmed && road!=null && !road.duel && road.wild!=null)
                StrikeWindow(p.clockTicks,road.session,fieldStrikes,p.rasterEpoch,p.leviathan?.recovery ?: 0)
                else null
            attackTap.set(AimTap(intent.copy(mineRequested=true),groveAim(p,intent),cursor.patrol,
                controlsGeneration,buildModeRevision,if(released==null)cursor.stroke else null,window,encounter,
                released!=null || cursor.confirmsPoint(intent,p.x,p.y)))
        } else {
            val shown=presentedBuild ?: return
            if(shown.generation!=controlsGeneration || shown.material!=mode || shown.status!=PlacementStatus.READY ||
                p.build!=shown || p.heldBuild!=null || !p.matchesPreview(intent,shown))return
            val pin=WorldPoint(shown.cell.x+.5,shown.cell.y+.5)
            edits.offer(Edit(intent.copy(point=pin,smart=false),mode,controlsGeneration,buildModeRevision))
        }
    }
    fun endAttack(commit:Boolean,dx:Float=0f,dy:Float=0f){
        if(!commit)cursor.stroke?.cancel()
        else if(cursor.finish(dx,dy,mode==Tile.AIR))requestUse()
        cursor.release()
    }
    private var drawnHook:WaterRoad?=null
    fun hookPress(pointer:Int):HookPress? {
        val shown=drawnHook ?: return null
        if(!gameplayAllowed || !atPlayerCamera() || shown.session!=nativeWorldSessionId)return null
        return HookPress(pointer,controlsGeneration,shown)
    }
    fun skill(verb:Int,press:HookPress?=null) {
        if(!gameplayAllowed || !atPlayerCamera())return
        val hero=latest
        if(verb==262 && hero?.road?.duel!=true){guard.set(1);return}
        val road=hero?.road ?: return
        if(verb==259 && press?.admits(road,controlsGeneration)!=true)return
        val action=if(verb==259 && road.duel)263 else verb
        val input=resolvedControls(if(action==263) hero else null)
        val vector=when {
            input.aimActive -> encodeAim(input.aimX,input.aimY)
            action==263 -> {
                val target=road.wild ?: return
                encodeAim(target[2]/16.0-hero.x,target[3]/16.0-hero.y)
            }
            else -> encodeAim(input.moveAxis,if(input.moveVerticalAxis< -.12)input.moveVerticalAxis else -1.0)
        }
        ability.offer(SkillTap(action,vector,controlsGeneration.toLong(),road))
    }
    var notices:FieldNotices?=null
    @Volatile private var noticeWorld:java.util.UUID?=null
    var openActions:((Int)->Unit)?=null
    private var promptOwner:WaterRoad?=null
    private var promptChoice=0
    private var promptGeneration=-1L
    private var nearbySession=0L
    private var nearbyAt=-1L
    private var nearbyHint=0
    @Volatile private var pageActivityUntil=0L
    fun handLabel(road:WaterRoad?):String =
        if(road===promptOwner)FieldChoice.label(road,promptChoice) else ""

    fun chooseExtra(road:WaterRoad,side:Int){
        if(active && !menuGate.open && road.session==nativeWorldSessionId && !road.duel && road.permits(side))
            roadTap.compareAndSet(null,RoadTap(road,controlsGeneration,side))
    }
    private fun touchPage(){
        pageActivityUntil=android.os.SystemClock.uptimeMillis()+18_000L
    }
    private fun presentedChoice(road:WaterRoad?,frame:Frame) {
        promptOwner=null
        if(road?.roots==null || road.duel || road.roots.dead || frame.bell?.site!=null ||
            frame.exhausted || menuGate.open || !atPlayerCamera() || lumenOverlay.isOpen)return
        val input=resolvedControls()
        val claim=frame.vault?.verb==VaultSign.TAKE
        val tree=if(input.aimActive)groveAim(frame,input)?.side ?: 0 else 0
        promptChoice=FieldChoice.best(road,mode,fieldArmed,input.aimActive,road.roots.siteHint,claim,
            tree,presentedBuild?.status==PlacementStatus.READY)
        promptOwner=road
        promptGeneration=controlsGeneration
    }
    fun interact(){
        if(!gameplayAllowed || !atPlayerCamera() || lumenOverlay.isOpen)return
        val shown=promptOwner
        if(shown!=null && promptGeneration==controlsGeneration && shown.session==nativeWorldSessionId){
            val choice=promptChoice
            when(choice){
                FieldChoice.ROSE,FieldChoice.HUNT_SITE,FieldChoice.GARDEN->openActions?.invoke(0)
                FieldChoice.BUILD,FieldChoice.TRADE->openActions?.invoke(choice)
                FieldChoice.FISH->navigatePackTab(shown.session,3)
                FieldChoice.GROVE->navigatePackTab(shown.session,1)
                FieldChoice.VAULT->latest?.vault?.takeIf{it.verb==VaultSign.TAKE}?.let{
                    roadTap.compareAndSet(null,RoadTap(shown,controlsGeneration,0,it))
                }
                in 1..9->{touchPage();roadTap.compareAndSet(null,RoadTap(shown,controlsGeneration,choice))}
            }
            return
        }
        val target=currentRoad()
        if(target!=null){
            val s=target.state
            val frame=latest
            val claim=frame?.vault
            if(claim!=null && claim.verb==VaultSign.TAKE && frame.road?.session==s.session &&
                !s.duel && !s.fighting && s.roots?.open==false && !s.roots.dead && !frame.exhausted &&
                frame.bell?.site==null) {
                roadTap.compareAndSet(null,RoadTap(s,target.generation,0,claim))
                return
            }
            val id=when {
                s.duel && s.slot(3) in 89..91 -> 3
                s.duel -> -1
                FieldChoice.inspection(s)!=FieldChoice.ROSE -> { openActions?.invoke(0);return }
                FieldChoice.watchedCut(s) -> {
                    if(s.roots?.let { FieldChoice.fishingHere(it) }==true)navigatePackTab(s.session,3)
                    else openActions?.invoke(0)
                    return
                }
                s.slot(3)==96 -> { openActions?.invoke(0);return }
                s.slot(3)!=0 -> 3
                s.actionable -> 1
                s.slot(4) in 81..82 || s.slot(4)==99 -> { openActions?.invoke(0);return }
                s.slot(4)!=0 -> 4
                target.compact -> 17
                else -> -1
            }
            if(id>=0 && submitRoad(target,id))return
        }
        Toast.makeText(context,"Move closer to an active trail, resource or relic.",Toast.LENGTH_SHORT).show()
    }
    private var zoom=1f
    private var nightLayout:NightLayout?=null
    private var zoomKey=""
    private val hudPrefs=context.getSharedPreferences("night_hud",0)
    private val storeZoom=Runnable {
        if(zoomKey.isNotEmpty()) hudPrefs.edit().putFloat(zoomKey,zoom).apply()
    }
    fun arrangeDeck(layout:NightLayout) {
        // A mirror or socket swap need not change the height of the dock.
        // Keep held gestures across identical layout passes only.
        val previous=nightLayout
        if(previous!=null && previous.bottom==layout.bottom && previous.boxes!=layout.boxes)resetControl()
        nightLayout=layout
        val key=if(layout.width>=600*scale)"zoom_wide" else "zoom_cover"
        if(key!=zoomKey) {
            removeCallbacks(storeZoom)
            zoomKey=key
            zoom=hudPrefs.getFloat(key,if(key=="zoom_wide")1.35f else 1.12f).coerceIn(.78f,1.60f)
            hud.syncZoom(zoom)
            refreshArea(width,height)
        }
        updateDock(layout.bottom)
    }
    fun changeZoom(factor:Float) {
        setZoom(factor.coerceIn(.78f,1.60f))
        hud.syncZoom(zoom)
    }
    fun currentZoom()=zoom
    fun refreshActions() {
        // Context entry disarms; returning to Mine under a held aim requires neutral again.
        hud.mining(mode==Tile.AIR && armedCamp==null && !stepLease.isEngaged(),rearm=false)
        mobile=hud.intent
        updateSpokenControls()
    }
    private fun controlsHint():String {
        val moveSide=if(controlProfile.mirrored)"right" else "left"
        val aimSide=if(controlProfile.mirrored)"left" else "right"
        val movement="Move with the $moveSide stick and press Jump to jump."+
            if(controlProfile.stickJump) " Lift the move stick to jump." else ""
        val action=when {
            armedCamp!=null -> "Aim at the camp target and press Use."
            BuildConfig.NIGHTFALL && !cursor.fire -> "Aim Only. Aim with the $aimSide stick or tap the world. Press Use to confirm."
            mode!=Tile.AIR -> "Build ${mode.name.lowercase()}: aim, then press Use to place."
            controlProfile.autoMine -> "Deflect the aim stick to mine; return to neutral after selecting Mine."
            else -> "Aim with the $aimSide stick and hold Use to mine."
        }
        return "$movement $action"+(if(controlProfile.autoHop) " Held movement enables auto-hop." else "")
    }
    private fun updateSpokenControls() {
        contentDescription=touchRoom.worldHint(controlsHint()+
            (if(mobile.moveAxis!=0.0) " Move active." else "")+
            (if(mobile.aimActive) " Aim active." else ""))
    }
    private var dockTop=-1
    private var holdForAccessibility=false
    @Volatile private var controlProfile=ControlProfile()
    @Volatile private var controlsGeneration=0L
    @Volatile private var buildModeRevision=0L
    // Worker-owned latest placement action notice; snapshots only copy the reference.
    private var buildCommitNotice:BuildCommitNotice?=null
    private var observedControls=-1L
    private val autoHop=AutoHop()
    private val verticalGrip=VerticalGrip()
    private val externalDown=ExternalDown()
    private var world: Sandbox? = null
    @Volatile private var heldBuildWorker:HeldBuildWorker?=null
    @Volatile private var aimRise=0L
    private var drawnHeldStamp:HeldBuildWorker.Preview?=null // UI lane only, after drawing the reticle.
    @Volatile var hasFirstLightScaffold=false
        private set
    fun readFirstLightScaffold(lease:AtomicBoolean,onResult:(FirstLightScaffold.Hint?)->Unit) {
        val opened=menuGate
        fun stillOwned()=lease.get() && active && opened.open && menuGate===opened
        thread.execute {
            if(!stillOwned()) return@execute
            val sample=world?.let { FirstLightScaffold.sample(it,mode) }
            if(stillOwned()) post { if(stillOwned()) onResult(sample) }
        }
    }
    private var time = 0L
    @Volatile private var menuGate=MenuGate()
    @Volatile private var viewportGate=ViewportPlayGate()
    private var viewportSeen=-1L
    val viewportPlaying get()=viewportGate.playable
    fun setViewportPlayable(playable:Boolean) {
        synchronized(craftGate) {
            val old=viewportGate
            if(old.playable==playable) return
            viewportGate=ViewportPlayGate(playable,old.revision+1)
            if(!playable) recipes.clear()
        }
        if(!playable) {
            resetControl()
            echoRequest.set(0)
            trailRequests.clear()
        }
    }
    private var menuSeen=-1L
    private var resumeFrom=-1L
    private var resumedThrough=-1L
    private var resumePending=false
    fun setMenuOpen(open:Boolean) {
        if(open) {
            outfit.set(null)
            firing.set(null)
            nestRequest.set(null)
            commission.set(null)
            homeOrders.cancel()
            revokeWispInput()
            clearSwitchback()
        }
        synchronized(craftGate) {
            val old=menuGate
            if(old.open==open) return
            // A paused Gear inspection must not use up the field drawer timeout.
            // Publish the fresh deadline before the world lane sees the resume.
            if(!open)touchPage()
            menuGate=MenuGate(open,old.revision+1)
        }
        if(open) resetControl()
    }
    private var savedAt = 0L
    private val wildlifeSnapshot=WildlifeSnapshotCache()
    private val wildlifeSampleTicks=12
    private val mosskipperMotion=MosskipperMotion(normalSamplePeriod=wildlifeSampleTicks)
    private var animalMotion=mosskipperMotion.clear() // World-lane immutable publication.
    private val surveyorFlight=SurveyorFlight()
    private val surveyorStride=SurveyorStride()
    private val heroPivot=HeroPivot()
    private val highstep=HeroHighstep()
    private val downstep=Downstep()
    private val sailstep=Sailstep()
    private var floorContact=false
    private var strideBefore=SurveyorStride.Pose.NEUTRAL
    private var strideAfter=SurveyorStride.Pose.NEUTRAL

    private fun clearFieldMotion() {
        surveyorFlight.clear()
        heroReport.landing.clear()
        animalMotion=mosskipperMotion.clear()
        strideAfter=surveyorStride.clear()
        heroPivot.clear()
        highstep.clear()
        downstep.clear()
        sailstep.clear()
        floorContact=false
        strideBefore=strideAfter
        miningChips=null
    }
    private var animalMotionEpoch=-1L
    @Volatile private var wildlifeLifecycle=0L
    private var wildlifeLifecycleSeen=-1L
    private var motionReadAt=0L
    private val heroReport=HeroMotion()
    @Volatile private var reduceAmbientMotion=false
    private var lastWildlife = Long.MIN_VALUE
    private var lastReach = Long.MIN_VALUE
    private var animals: List<Sighting> = emptyList()
    private var reach: ListeningReach? = null
    private fun refreshWildlife(g:Sandbox) {
        animals=wildlifeSnapshot.read(g)
        lastWildlife=g.clockTicks
        animalMotion=mosskipperMotion.observeCached(g,animals,wildlifeSnapshot,reduceAmbientMotion)
        animalMotionEpoch=g.terrainEpoch
    }
    private var publishedStock=Stock()
    private val trailmarks=Trailmarks()
    private val trailRequests=ArrayBlockingQueue<Int>(8)
    private var trailSnapshot:List<Trailmark> = emptyList()
    @Volatile private var trailSurvey=TrailSurveyView(emptyList(),null,null)

    private fun refreshTrailSurvey(g:Sandbox?):TrailSurveyView {
        val route=if(trailSnapshot.isEmpty() || g==null) null else trailmarks.route(g)
        val chosen=trailmarks.focusedId
        val bearing=if(route==null && chosen!=null && g!=null) trailmarks.focusedBearing(g) else null
        val arrival=if(route?.steps==0 && g!=null) trailmarks.arrival(g) else null
        val prior=trailSurvey
        if(prior.pins===trailSnapshot && prior.focused==chosen && prior.route===route &&
            prior.bearing===bearing && prior.arrival===arrival) return prior
        return TrailSurveyView(trailSnapshot,chosen,route,bearing,arrival).also { trailSurvey=it }
    }

    fun readTrailmarks(lease:AtomicBoolean,action:TrailMenuAction?,
                       onResult:(TrailSurveyView,String?)->Unit) {
        val opened=menuGate
        fun stillOwned()=lease.get() && active && opened.open && menuGate===opened
        thread.execute {
            if(!stillOwned()) return@execute
            val notice=when(action) {
                is TrailMenuAction.Follow -> if(trailmarks.focus(action.id)) "Following trailmark ${action.id}" else "Trailmark no longer exists"
                is TrailMenuAction.Remove -> if(trailmarks.remove(action.id)) {
                    trailSnapshot=trailmarks.list(); "Trailmark ${action.id} removed"
                } else "Trailmark no longer exists"
                TrailMenuAction.Nearest -> { trailmarks.focus(null); "Using nearest trailmark" }
                null -> null
            }
            val snapshot=refreshTrailSurvey(world)
            if(stillOwned()) post { if(stillOwned()) onResult(snapshot,notice) }
        }
    }
    private var surveyLine:SurveyLine?=null
    private var landmark:FieldLandmark?=null
    private var moths:List<MirrorMoth> = emptyList()
    private var mothTick=-4L
    private var mothTerrain=-1L
    private var surveyX=Int.MIN_VALUE
    private var surveyY=Int.MIN_VALUE
    private var surveyTerrain=-1L
    private var surveyTick=-12L
    private val encounter=GlassbackEncounter()
    private val bellBelow=BellBelow()
    private val accessibility=context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
    @Volatile private var bellNoticeUntil=0L
    private val twoLights=TwoLightsChallenge()
    private val lightKept=LightKept()
    private val mothShelterSurvey=MothShelterSurvey()
    private val switchbackJournal=SwitchbackJournal()
    @Volatile private var switchbackPage:JournalPage?=null
    private val vitrialRoad=VitrialRoad()
    @Volatile private var vitrialRoadPage:JournalPage?=null
    @Volatile private var mothShelterPage:JournalPage?=null
    private var lightKeptPhase=LightKept.Phase.SEEK_PERCH
    @Volatile private var lightKeptPage:JournalPage?=null
    private fun publishLightKept() {
        val phase=lightKept.phase
        if(phase==lightKeptPhase) return
        lightKeptPhase=phase
        lightKeptPage=if(phase==LightKept.Phase.SEEK_PERCH) null else lightKept.journalPage()
    }
    private var reaction=EncounterEvent.NONE
    private val nightSounds=NightSound.Listener()
    private val horizonSound=HorizonSound()
    private var lastEnvironment:AudioEnvironment?=null
    private var lastAudioBiome:Biome?=null
    private var lastAdmittedScore=Moonwake.QUIET // World lane: never re-derived from raw UI weather.
    private var lastFootstep=0L
    private val weatheredIn=WeatheredIn()
    @Volatile private var weatheredInPage:JournalPage?=null
    private val rainShelter=RainShelterProbe()
    private val shelterSurvey=RainShelterSurvey()
    private val rainScoreStability=ShelterScoreStability()
    private val strataWindow=StrataWindow()
    private var reactionUntil=0L
    private var saveNotice: String? = null
    private var coastReceipt:String?=null
    private var receiptPage=3
    private var coastUntil=0L
    private var catchUntil=0L
    private var mineNotice:String?=null
    private var mineReceipt:MiningReceipt?=null
    private val mineralFeedback=MineralFeedback { words -> nativeWorldRuntime?.worldMineralState(words)==true }
    private var miningChips:MiningChipBurst?=null
    private var mineFocus:MiningRefusalFocus?=null
    private val capacityNotice=MiningCapacityNotice()
    private var seamFace:Dig?=null
    private var seamOre:SeamProspect?=null
    private var seamUntil=0L
    private var allowSave = true
    private val visibleRainLamps=VisibleRainLamps()
    private var drawnCampFootprint:CampFramePreview?=null
    private var drawnCampHint:String?=null
    private var lastBuildMode=Tile.AIR
    private var lastBuildHint:String?=null
    private var lastWispArmed=false
    private var lastBuildGeneration=0L
    private var lastBuildModeRevision=0L
    private val steppeProbeOrigin=if(BuildConfig.DEBUG) IntArray(2) else null
    private val caveLight=CaveLightWindow(placedOnly=true)
    private var skyBiome:Biome?=null
    private val scale = resources.displayMetrics.density
    private val BELL_VISIBLE=setOf(BellState.QUIET,BellState.TELLS,BellState.STAGGERED,BellState.BLOCKED,BellState.DODGED,BellState.HIT)
    private val colors = intArrayOf(0, 0xff437e70.toInt(), 0xff4c3255.toInt(), 0xff27233f.toInt(), 0xff472f62.toInt(), 0xff17112a.toInt())
    private val tileKinds = Tile.entries
    @Volatile private var area = Area(10, 10, 24f)
    @Volatile private var trailOpenUntil=0L
    @Volatile private var bankReturnSession=0L
    private data class RoadTarget(val state:WaterRoad,val generation:Long,val left:Float,val top:Float,val w:Float,val h:Float,val compact:Boolean=false,val ribbon:FieldRibbon?=null) {
        val bottom get()=top+h*(if(compact || ribbon!=null)1 else if(state.roots?.dead==true)3 else if(state.extra)2 else 1)
        fun contains(x:Float,y:Float)=(!state.duel || y>=top+h) && x in left..left+w && y in top..bottom
        fun button(x:Float,y:Float):Int{
            val f=(x-left)/w
            if(ribbon!=null)return ribbon.side(f)
            if(compact)return state.shortcut((f*state.shortcutCount).toInt().coerceAtMost(state.shortcutCount-1))
            state.roots?.let {
                val side=it.extraSide(f,((y-top)/h).toInt())
                if(side!=0 || it.open)return if(it.enabled(side))side else 0
            }
            val side=state.side(f,y>=top+h)
            return if(if(side>=3)state.permits(side) else state.accepts(f))side else 0
        }
    }
    private data class PatternPick(val session:Long,val revision:Int,val id:Int,val selected:Boolean)
    private val pickPattern=AtomicReference<PatternPick?>()
    private data class Outfit(val session:Long,val revision:Int,val mask:Int,val resume:Long)
    private val outfit=AtomicReference<Outfit?>()
    fun ending()=NightfallEnding.read(latest?.road?.wild)
    val nightChart=NightChart { announceForAccessibility(it) }
    var onPortraitKit:((RootsPanel?)->Unit)?=null
    // Commands are accepted only from the current paused menu. A detached
    // Activity cannot replay a paid stroke into a subsequently opened world.
    fun marketSite(lease:AtomicBoolean,sid:Long,order:MarketOrder?,deliver:(IntArray,IntArray?,Int,String)->Unit) {
        val gate=menuGate
        fun live()=lease.get() && active && gate.open && gate===menuGate && sid>0 && sid==nativeWorldSessionId
        WorldLane.worker.execute {
            if(!live())return@execute
            val rt=nativeWorldRuntime ?: return@execute
            fun read(page:Int)=IntArray(28).takeIf{rt.waterRoad(sid,page,0,RootsPanel.QUERY,it)==0}
            var page=read(3) ?: IntArray(28)
            var quote=read(113)
            val answer=if(order==null)"" else {
                val ok=live() && allowSave && !encounter.isExhausted && atPlayerCamera() && rustBellSite==null &&
                    page[7]>0 && order.matches(page,quote) && order.verb !in setOf(160,168) &&
                    rt.waterRoad(sid,order.revision,order.verb,0,IntArray(28))==1
                page=read(3) ?: IntArray(28)
                quote=read(113)
                if(ok) {
                    homesteadWindow.accepted(order.verb)
                    world?.syncFromNativeSnapshot()
                    when {
                        !save() -> "Confirmed · save unverified, stay here and retry"
                        order.verb==169 -> "Line cast · bait still in your pack"
                        else -> "Confirmed · saved"
                    }
                } else "No change · review the fresh offer"
            }
            // A paused cast can change the watcher without advancing a tick.
            // Read a fresh profile on this world lane, never the last drawn flag.
            val stage=if(page[27] and 1792==768) {
                homesteadWindow.sample(sid,world?.clockTicks ?: 0L,world?.terrainEpoch ?: 0L) { out ->
                    rt.waterRoad(sid,HomesteadWindow.PAGE,0,RootsPanel.QUERY,out)==0
                }?.bankStage ?: 0
            } else 0
            post { if(live()){
                if(answer.startsWith("Confirmed")) tactile()
                deliver(page,quote,stage,answer)
            } }
        }
    }

    fun buildSite(lease:AtomicBoolean,prior:BuildWindow?,edits:IntArray,deliver:(BuildWindow?,String)->Unit) {
        val sid=nativeWorldSessionId
        val gate=menuGate
        fun live()=lease.get() && active && gate.open && menuGate===gate && sid>0 && sid==nativeWorldSessionId
        WorldLane.worker.execute {
            if(!live())return@execute
            val rt=nativeWorldRuntime ?: return@execute
            fun read(page:Int):IntArray?=IntArray(28).takeIf {
                rt.waterRoad(sid,page,0,RootsPanel.QUERY,it)==0
            }
            fun safe()=allowSave && !encounter.isExhausted && rustBellSite==null && atPlayerCamera() &&
                packRoad()?.let{ !it.duel && !it.fighting && it.roots?.dead==false }==true
            var accepted=0
            var rev=prior?.revision ?: -1
            val scratch=IntArray(28)
            if(prior!=null && edits.size in 1..1050 && live() && safe()) {
                for(word in edits) {
                    if(!live() || rt.waterRoad(sid,rev,BuildWindow.EDIT,word,scratch)!=1)break
                    accepted++
                    val updated=read(BuildWindow.PAGE) ?: break
                    if(updated[0]!=BuildWindow.TAG || prior.left!=updated[10] || prior.top!=updated[11])break
                    rev=updated[1]
                }
            }
            val result=when {
                accepted>0->{
                    // Boards and backing can change without advancing the
                    // foreground terrain epoch or the paused simulation.
                    homesteadWindow.accepted(BuildWindow.EDIT)
                    vaultReader.invalidate()
                    wayfireReader.invalidate()
                    world?.syncFromNativeSnapshot()
                    if(!save())"Changed $accepted · save unconfirmed, stay here and retry"
                    else if(accepted==edits.size)"Saved · $accepted edits"
                    else "Saved $accepted of ${edits.size} · review the remaining work"
                }
                edits.isNotEmpty()->"No change · check the site again"
                else->""
            }
            if(!live())return@execute
            val next=if(safe()) {
                val shrines=read(WayfirePage.PAGE)?.let { WayfirePage.decode(it) }
                val rooms=if(shrines==null)emptyList()
                    else read(Gatehouse.PAGE)?.let { Gatehouse.read(it,shrines.sites) }.orEmpty()
                val cairn=NightStores.ClaimedCairn.read(read(NightStores.ClaimedCairn.PAGE))
                BuildWindow.read(rooms,cairn,::read)
            } else null
            post { if(live()){
                if(accepted>0)tactile()
                deliver(next,result)
            } }
        }
    }

    fun readNightStores(orders:((LanternOrders?)->Unit)?=null,plans:((HomePlan?)->Unit)?=null,
                        deliver:(NightStores)->Unit) {
        val sid=nativeWorldSessionId
        val opened=menuGate
        fun live()=active && opened.open && opened===menuGate && sid>0 && sid==nativeWorldSessionId
        WorldLane.worker.execute {
            if(!live()) return@execute
            val rt=nativeWorldRuntime ?: return@execute
            var plan:HomePlan?=null
            val stores=NightStores.read(rt,sid,packRoad()?.duel==false,hasPatternBook(),
                if(plans==null)null else { camp,loft,dig -> plan=HomePlan.read(sid,opened.revision,camp,loft,dig) })
            val frame=IntArray(28)
            val stall=stores.stall
            val quote=if(orders!=null && stall?.boards!=null &&
                rt.waterRoad(sid,LanternOrders.PAGE,0,RootsPanel.QUERY,frame)==0)
                LanternOrders.read(frame)?.takeIf { it.boards==stall.boards && it.copper==stall.coins }
                else null
            post { if(live()) {
                orders?.invoke(quote)
                plans?.invoke(plan)
                nightChart.nestLocation(sid,stores.grazers?.nest)
                deliver(stores)
            } }
        }
    }

    // Only the visible, light-gated VLT1 tool hint crosses into the menu.
    fun workshopVaultTool():VaultTool? {
        val frame=latest ?: return null
        val road=frame.road ?: return null
        if(!active || !menuGate.open || nativeWorldSessionId<=0 || road.session!=nativeWorldSessionId ||
            !road.expedition || road.duel || road.fighting || road.roots?.dead!=false || road.roots.open ||
            frame.exhausted || frame.bell?.site!=null || !atPlayerCamera() || lumenOverlay.isOpen)return null
        return frame.vault?.tool
    }

    fun packRoad():WaterRoad?=latest?.road?.takeIf { it.session==nativeWorldSessionId && it.roots!=null }
    fun navigatePackTab(session:Long,page:Int) {
        touchPage()
        bankReturnSession=0L
        trailOpenUntil=if(page==0)android.os.SystemClock.uptimeMillis()+45_000L else 0L
        WorldLane.worker.execute {
            val road=packRoad() ?: return@execute
            val panel=road.roots ?: return@execute
            if(active && session==road.session && !panel.dead &&
                (page in 0 until panel.tabCount || page==6 || page==8 && panel.tabCount==6)) rootsTab=page
        }
    }

    fun hasPatternBook():Boolean {
        val road=latest?.road ?: return false
        return NightLoadouts.available(road.roots,road.duel)
    }
    fun readPatternBook(deliver:(Long,IntArray)->Unit) {
        val sid=nativeWorldSessionId
        val opened=menuGate
        fun live()=active && opened.open && opened===menuGate && sid>0 && sid==nativeWorldSessionId
        WorldLane.worker.execute {
            if(!live()) return@execute
            val page=IntArray(28)
            if(nativeWorldRuntime?.waterRoad(sid,7,0,RootsPanel.QUERY,page)==0 && page[0]==RootsPanel.QUERY)
                post { if(live()) deliver(sid,page) }
        }
    }
    private data class NestRequest(val session:Long,val revision:Int,val resume:Long,val visit:Boolean)
    private val nestRequest=AtomicReference<NestRequest?>()
    private val homeOrders=HomeOrders()
    fun requestHomeWork(plan:HomePlan,work:HomePlan.Work):Boolean {
        val gate=menuGate
        return active && gate.open && allowSave && atPlayerCamera() &&
            packRoad()?.let { it.session==plan.session && it.expedition && !it.duel && it.roots?.dead==false }==true &&
            homeOrders.queue(plan,work,nativeWorldSessionId,gate.revision)
    }

    private class Commission(val session:Long,val resume:Long,val revision:Int,val order:LanternOrders.Offer)
    private val commission=AtomicReference<Commission?>()

    fun acceptOrder(quote:LanternOrders,order:LanternOrders.Offer):Boolean {
        val gate=menuGate
        val sid=nativeWorldSessionId
        return sid>0 && active && gate.open && allowSave && quote.accepts(order) &&
            packRoad()?.let { it.expedition && !it.duel && it.roots?.dead==false }==true &&
            commission.compareAndSet(null,Commission(sid,gate.revision+1,quote.revision,order))
    }
    private data class Firing(val session:Long,val revision:Int,val recipe:WayfireKiln.Offer,val resume:Long)
    private val firing=AtomicReference<Firing?>()
    fun hasKiln()=latest?.fires!=null && packRoad()?.let{ !it.duel && it.roots?.dead==false }==true
    // Read UI-owned counters only when the report is opened. A display
    // refresh rate and a callback interval do not measure presented FPS.
    fun displayReading():Pair<String,String> {
        fun severity(level:Int?)=when(level){
            0->"Normal"
            1->"Light"
            2->"Moderate"
            3->"Severe"
            4->"Critical"
            5->"Emergency"
            6->"Shutdown"
            else->"Unavailable"
        }
        val heat=severity(quality.rawStatus)
        val rate=(context as? MainActivity)?.liveDisplayHz ?: 0
        val hz=rate.takeIf { it>0 }?.let { "  ·  $it Hz display" }.orEmpty()
        val current=playTiming.display
        val recent=current.recent
        val last=playTiming.previousDisplay
        fun ms(n:Int?)=when(n){null->"—";250->"250+ ms";else->"$n ms"}
        val readings=if(!current.matches(width,height,rate) || !current.valid || recent.samples<2)"Waiting for active play"
            else "Callbacks  ·  ${recent.samples} samples\nMedian ${ms(recent.percentileMs(50))}   ·   p95 ${ms(recent.percentileMs(95))}"
        val comparison=if(!last.valid || last.recent.samples<2 || last.matches(width,height,rate))""
            else "\nPrior view  ·  ${last.width} × ${last.height} at ${last.hz} Hz"+
                "\n${last.recent.samples} samples   ·   p95 ${ms(last.recent.percentileMs(95))}"
        val nearby=playTiming.biome
        val crossing=if(nearby.crossings==0L)"" else
            "\nBiome crossings  ${nearby.crossings}   ·   Gaps over 50 ms within 400 ms  ${nearby.gaps}"
        fun history(title:String,view:DisplayWindow):String {
            if(!view.valid || view.intervals<2)return ""
            return "$title  ·  ${view.width} × ${view.height} at ${view.hz} Hz\n"+
                "${view.intervals} intervals  ·  ${view.longGaps} over 50 ms\n"+
                "Longest ${view.longestNs/1_000_000L} ms  ·  Peak heat ${severity(view.peakSeverity)}\n"+
                "Unchanged Vulkan counter  ${view.unchanged}\n"
        }
        val totals=history("Latest",current)+history("Previous",last)
        val summary="${width} × ${height}$hz\nThermal status  ·  $heat\n$readings$comparison$crossing" +
            "\nTerrain surveys  ${terrainRoom.surveys}   ·   Over budget  ${terrainRoom.overruns}"
        return summary to totals
    }
    fun readFieldReport(deliver:(FieldReading?,String)->Unit) {
        val sid=nativeWorldSessionId
        val opened=menuGate
        fun live()=active && opened.open && menuGate===opened && sid>0 && sid==nativeWorldSessionId
        WorldLane.worker.execute {
            if(!live())return@execute
            fun page(id:Int):IntArray?=IntArray(28).takeIf {
                nativeWorldRuntime?.waterRoad(sid,id,0,RootsPanel.QUERY,it)==0
            }
            val report=page(FieldReading.PAGE)?.let { frame ->
                FieldReading.read(frame,
                    page(FieldFamily.PAGE)?.let { FieldFamily.read(it) },
                    page(PlantingWindow.PAGE)?.let { PlantingWindow.read(it) },
                    page(QuietVisit.PAGE)?.let { QuietVisit.read(it) },
                    page(FlightReading.PAGE)?.let { FlightReading.read(it) })
            }
            // Paused menu only. No allocator inspection in the frame callback.
            val memory=runCatching {
                val vm=Runtime.getRuntime()
                val used=(vm.totalMemory()-vm.freeMemory()).coerceAtLeast(0L)
                val native=android.os.Debug.getNativeHeapAllocatedSize()
                "Heap now  ·  JVM ${used shr 20} MiB  ·  Native ${native shr 20} MiB"
            }.getOrDefault("Heap reading unavailable")
            val profile=aion.details(nativeWorldRuntime,sid)?.let { AionView.describe(it)+"\n\n"+aion.viewReport(nativeWorldRuntime)+
                "\nField encoding losses · cumulative · critical $lostCritical · cosmetic $lostCosmetic" }
            post { if(live())deliver(report,if(profile==null)memory else memory+"\n\n"+profile) }
        }
    }
    fun offerNest(quote:FieldFamily)=quote.ready && queueVisit(quote.revision,false)
    fun offerVisit(quote:QuietVisit)=quote.ready && queueVisit(quote.revision,true)
    private fun queueVisit(revision:Int,visit:Boolean):Boolean {
        val gate=menuGate
        val session=nativeWorldSessionId
        return active && gate.open && session>0L && allowSave &&
            packRoad()?.let { it.expedition && !it.duel && it.roots?.dead==false }==true &&
            nestRequest.compareAndSet(null,NestRequest(session,revision,gate.revision+1,visit))
    }
    fun readKiln(deliver:(WayfireKiln)->Unit) {
        val sid=nativeWorldSessionId
        val opened=menuGate
        fun live()=active && opened.open && menuGate===opened && sid>0 && sid==nativeWorldSessionId
        WorldLane.worker.execute {
            if(!live())return@execute
            val page=IntArray(28)
            val runtime=nativeWorldRuntime ?: return@execute
            if(runtime.waterRoad(sid,WayfireKiln.PAGE,0,RootsPanel.QUERY,page)==0) {
                val letter=if(page[27]==1)IntArray(28).takeIf {
                    runtime.waterRoad(sid,KeeperLetter.PAGE,0,RootsPanel.QUERY,it)==0
                } else null
                WayfireKiln.read(page,letter)?.let { q -> post { if(live())deliver(q) } }
            }
        }
    }
    fun fireKiln(quote:WayfireKiln,item:WayfireKiln.Offer):Boolean {
        val gate=menuGate
        return active && gate.open && nativeWorldSessionId>0 && hasKiln() &&
            item.verb in 268..271 && quote.offers.any { it===item } &&
            firing.compareAndSet(null,Firing(nativeWorldSessionId,quote.revision,item,gate.revision+1))
    }
    fun outfitKey(hero:HeroIdentity?)=NightLoadouts.key(slot.name,latest?.seed,hero,oath)
    private fun canFitOutfit()=allowSave && !encounter.isExhausted && atPlayerCamera() &&
        rustBellSite==null && hasPatternBook()
    fun previewOutfit(session:Long,mask:Int,deliver:(IntArray)->Unit) {
        val opened=menuGate
        fun live()=active && opened.open && menuGate===opened && session>0 && session==nativeWorldSessionId
        if(mask !in 1..NightLoadouts.MAX || !live()) return
        WorldLane.worker.execute {
            if(!live()) return@execute
            val page=IntArray(28)
            if(canFitOutfit()) {
                nativeWorldRuntime?.waterRoad(session,NightLoadouts.PREVIEW or mask,0,RootsPanel.QUERY,page)
            }
            post { if(live()) deliver(page) }
        }
    }
    fun equipOutfit(session:Long,revision:Int,mask:Int):Boolean {
        val opened=menuGate
        return active && opened.open && session==nativeWorldSessionId && hasPatternBook() &&
            mask in 1..NightLoadouts.MAX &&
            outfit.compareAndSet(null,Outfit(session,revision,mask,opened.revision+1))
    }

    fun selectPattern(session:Long,revision:Int,id:Int,selected:Boolean) {
        if(id in 1..28 && session==nativeWorldSessionId && hasPatternBook())
            pickPattern.set(PatternPick(session,revision,id,selected))
    }

    private data class RoadTap(val state:WaterRoad,val generation:Long,val rune:Int,val vault:VaultSign?=null)
    private val roadTap=java.util.concurrent.atomic.AtomicReference<RoadTap?>()
    private val roadBuffer=IntArray(28)
    private val leviathanReader=LeviathanReader()
    private val wayfireReader=WayfireReader()
    private val vaultReader=VaultReader()
    private var lastWayfireReceipt=0L to 0
    private val wildBuffer=IntArray(28)
    private var rootsTab=0
    private val rootsScratch=IntArray(28)
    private val sitePage=SitePage()
    private val horizonWindow=HorizonWindow()
    private val hoistStroke=HoistStroke() // world lane, same MIN1 read as the held pick
    private val homesteadWindow=HomesteadWindow()
    private val deckWindow=DeckWindow()
    private val groveWindow=com.shamelessabyss.vesperwake.core.GroveWindow()
    private val groveKey=IntArray(28)
    private val terrainRoom=TerrainHeadroom()
    fun deferSpareTerrain(){
        aion.pressure()
        terrainRoom.memoryPressure(android.os.SystemClock.uptimeMillis())
    }
    private var warmTerrain=false
    private var warmTick=Long.MIN_VALUE
    @Volatile private var fringeHits=0
    @Volatile private var fringePrepared=0
    private fun rootsSnapshot(rt:EidolithNativeRuntime,sid:Long,wild:IntArray,left:Int,cols:Int,bankStage:Int):RootsPanel?{
        fun read(page:Int)=rt.waterRoad(sid,page,0,RootsPanel.QUERY,rootsScratch)==0
        if(rootsTab!=0 && !menuGate.open && android.os.SystemClock.uptimeMillis()>pageActivityUntil && latest?.road?.roots?.dead!=true)rootsTab=0
        var page=rootsTab
        if(!read(page.coerceAtLeast(1)) || rootsScratch[0]!=RootsPanel.QUERY)return null
        if(rootsScratch[7]==0 && page!=3){
            page=3
            rootsTab=3
            if(!read(3))return null
        }
        val p=rootsScratch.copyOf()
        val tick=world?.clockTicks ?: 0L
        if(page==0 && (sid!=nearbySession || tick<nearbyAt || tick-nearbyAt>=12)){
            nearbyHint=if(read(3))FieldChoice.nearby(rootsScratch) else 0
            nearbySession=sid;nearbyAt=tick
        }
        val river=if(page==4)p else if(read(4))rootsScratch.copyOf() else IntArray(0)
        fun columns(first:Int,count:Int):IntArray {
            val out=IntArray(28*count)
            for(i in 0 until count)if(read(first+i)) rootsScratch.copyInto(out,i*28)
            return out
        }
        val worn=when {
            page==5->p[17]
            p[2]==1 && river.getOrNull(9) in 1..4 && read(5)->rootsScratch[17]
            else->0
        }
        if(!read(96))return null
        rootsScratch.copyInto(groveKey,0,0,16)
        val crouched=rootsScratch[16]==2
        val riding=rootsScratch[16]==1
        val guarding=rootsScratch[17];val ward=rootsScratch[18];val rest=rootsScratch[19]
        val hooked=rootsScratch[20]==1;val anchorX=rootsScratch[21];val anchorY=rootsScratch[22]
        val stag=rootsScratch[23]==1
        val focus=rootsScratch[24];val shotX=rootsScratch[25]
        val shotY=rootsScratch[26];val shot=rootsScratch[27]
        // Keep a live float when Market is closed. Ask for one fresh
        // quote only while Rust has an active fishing pose on this tick.
        val tide=when {
            shotX !in 601..612 || shotY!=0 || shot!=0 -> null
            page==3 -> p
            page==0 && read(3) && rootsScratch[27] and 512!=0 -> rootsScratch.copyOf()
            else -> null
        }
        val cord=if(hooked && read(99) && Mooring.accepts(rootsScratch,anchorX,anchorY))
            rootsScratch.copyOf() else null
        val blight=if(wild.getOrNull(24) in 1..3 && read(100) && rootsScratch[0]==0x43524231 &&
            rootsScratch[1] in 1..2 && (wild[24]==3 || wild[24]==rootsScratch[1]) &&
            rootsScratch[3] in 1..7) rootsScratch.copyOf() else null
        // A dry archer may send a charge across a wet bank. Only read the
        // wet projection once, even while the Hero is in the same pool.
        val riverRead=wild[14]==0 && read(Fordlight.PAGE)
        val ford=if(riverRead && !riding && !hooked && !crouched && guarding==0)Fordlight.read(rootsScratch) else null
        val storm=if(riverRead)Stormglass.read(rootsScratch) else null
        val trees=groveWindow.read(sid,left,cols,groveKey) { id,out,offset ->
            if(!read(id))false else { rootsScratch.copyInto(out,offset); true }
        } ?: return null
        val deckRows=world?.let { g ->
            deckWindow.sample(sid,g.x,g.y,left,cols,groveKey,rootsScratch,p[2]==1,gameplayAllowed){ read(it) }
        }
        return RootsPanel(page,p,trees,if(page==2 || p[2]==1)columns(70,4) else IntArray(0),river,worn,RootsPanel.victoryMask(wild),
            groveKey[6],groveKey[7],groveKey[8],groveKey[9],groveKey[10],groveKey[11],groveKey[12],groveKey[13],groveKey[14],groveKey[15],riding,guarding,ward,rest,hooked,anchorX,anchorY,stag,focus,shotX,shotY,shot,cord,blight,crouched,if(page==0)FieldChoice.trailSite(nearbyHint,tide,bankStage) else 0,deckRows=deckRows,ford=ford,tide=tide,storm=storm,bankStage=bankStage)
    }
    private var roadTarget:RoadTarget?=null
    private var roadDown:RoadTarget?=null
    private var roadPointer=-1
    private var overlayPointer=-1
    private var roadButton=0
    private fun currentRoad():RoadTarget? = roadTarget?.takeIf {
        gameplayAllowed && isShown && hasWindowFocus() && !lumenOverlay.isOpen && atPlayerCamera() &&
            it.generation==controlsGeneration && it.state.session==nativeWorldSessionId
    }
    private val roadAccessibility=RoadAccessibility(this,{ currentRoad()?.state }) { state,side ->
        val target=currentRoad()
        target!=null && target.state===state && roadPointer<0 && submitRoad(target,side)
    }
    private fun submitRoad(target:RoadTarget,side:Int):Boolean {
        touchPage()
        if(side==17) {
            val p=latest ?: return false
            if(!target.compact || !target.state.quietTrail || p.road?.session!=target.state.session)return false
            bankReturnSession=0L
            trailOpenUntil=android.os.SystemClock.uptimeMillis()+45_000L
            return true
        }
        if(side==10 || target.state.roots?.page==0 && trailOpenUntil>android.os.SystemClock.uptimeMillis()) {
            bankReturnSession=if(side==10 && target.state.roots?.page==3 &&
                target.state.house?.bankStage in 1..2)target.state.session else 0L
            trailOpenUntil=android.os.SystemClock.uptimeMillis()+45_000L
        }
        return roadTap.compareAndSet(null,RoadTap(target.state,target.generation,side))
    }
    override fun getAccessibilityNodeProvider():android.view.accessibility.AccessibilityNodeProvider? =
        roadAccessibility
    override fun dispatchHoverEvent(event:MotionEvent):Boolean =
        roadAccessibility.explore(event) || super.dispatchHoverEvent(event)
    private fun roadSnapshot(left:Int,cols:Int):WaterRoad? {
        // Consume the payment once. A lost publication must never replay it.
        val paid=paidShoot
        paidShoot=null
        val rt=nativeWorldRuntime ?: return null
        val sid=nativeWorldSessionId
        if(sid<=0 || !rt.isActive || rt.waterRoad(sid,0,0,0,roadBuffer)<0) return null
        val previous=latest?.road
        val wild=if(roadBuffer[27]==0x54524c31 && rt.waterRoad(sid,0,0,0x574c4431,wildBuffer)==0 && wildBuffer[0]==0x574c4431) wildBuffer else null
        if(wild==null && previous!=null && previous.matches(sid,roadBuffer) && previous.wild.contentEquals(wild)) return previous
        val house=if(!BuildConfig.NIGHTFALL || wild==null || roadBuffer[10] !in 1..8)null else world?.let { g ->
            homesteadWindow.sample(sid,g.clockTicks,g.terrainEpoch) { out ->
                rt.waterRoad(sid,HomesteadWindow.PAGE,0,RootsPanel.QUERY,out)==0
            }
        }
        val panel=if(wild!=null)rootsSnapshot(rt,sid,wild,left,cols,house?.bankStage ?: 0) else null
        if(panel!=null && panel.dead && previous?.roots?.dead!=true){
            roadTap.set(null)
            val retired=panel.p[27] and 64!=0
            val saved=if(previous==null && (!retired || oath?.retired==true))true else save()
            post{ announceForAccessibility(when {
                retired && !saved -> "Save failed. Stay here and retry before succession."
                retired -> "Hero retired. New scout continues with the original Surveyor."
                else -> "Buried under sand. Respawn at home."
            }) }
        }
        val sites=if(BuildConfig.NIGHTFALL && wild!=null) world?.let { g ->
            sitePage.sample(sid,g.clockTicks) { out ->
                rt.waterRoad(sid,SitePage.PAGE,0,RootsPanel.QUERY,out)==0
            }
        } else null
        // Query only in the recovery phase, on the same world lane and
        // revision as the weak point. A missing page clears the last cue.
        val ember=if(BuildConfig.NIGHTFALL && wild!=null && wild[14]==3 &&
            rt.waterRoad(sid,EmberWindow.PAGE,0,RootsPanel.QUERY,rootsScratch)==0)
            EmberWindow.read(rootsScratch,wild) else null
        val marks=if(sites==null)emptyList() else world?.let { g ->
            horizonWindow.sample(sid,g.clockTicks,floor(g.x).toInt(),g.terrainEpoch,sites.mask,g.isGrounded,
                (g.y+.72).roundToInt()) { out ->
                rt.waterRoad(sid,HorizonWindow.PAGE,0,RootsPanel.QUERY,out)==0
            }
        }.orEmpty()
        // Read the bird on the world lane, after the last user action.
        // Never borrow its position from a previous frame or another save.
        val bird=if(sites!=null && sites.mask and 1!=0 &&
            rt.waterRoad(sid,Nightjar.PAGE,0,RootsPanel.QUERY,rootsScratch)==0)
            Nightjar.read(rootsScratch) else null
        val cave=sites!=null && rt.waterRoad(sid,Chandelier.PAGE,0,RootsPanel.QUERY,rootsScratch)==0
        // All cavern readings come from this publication. A mined tooth
        // invalidates the forge without a second world query or draw cache.
        val chandelier=if(cave) Chandelier.read(rootsScratch) else null
        val comb=if(cave) Cindercomb.read(rootsScratch) else null
        val crown=if(cave) Velvetdeep.read(rootsScratch) else null
        val last=latest
        val pearls=paid ?: previous?.velvet?.pearls
        val field=world
        val velvet=if(crown!=null && pearls!=null && field!=null && last!=null &&
            last.wildlifeLifecycle==wildlifeLifecycle && last.wildlifeMenu==menuGate.revision &&
            last.wildlifeViewport==viewportGate.revision && !menuGate.open &&
            previous?.session==sid && wild?.get(14)==0 && panel!=null && !panel.dead)
            crown.withPearls(pearls,sid,field.terrainEpoch,field.clockTicks,panel.forest)
        else crown
        val echo=if(cave) Echohover.read(rootsScratch) else null
        val choir=if(cave) Chorusglass.read(rootsScratch) else null
        val belfry=if(cave) Belfry.read(rootsScratch) else null
        val understory=if(cave) Understory.read(rootsScratch) else null
        val next=WaterRoad(roadBuffer.copyOf(),sid,wild?.copyOf(),panel,sites,ember,marks,house,bird,chandelier,comb,velvet,echo,choir,belfry,understory)
        world?.let { g ->
            val greeting=if(previous?.session==sid)Thimblewick.changed(understory,previous.understory) else null
            nightSounds.observe(sid,g.clockTicks,g.x,g.y,previous?.wild,next.wild,bird,previous?.nightjar)
                ?: if(previous?.session==sid && echo!=null && echo.callsAfter(previous.echo)) {
                    val dx=echo.plug+.5-g.x
                    val dy=echo.floor-1.6-g.y
                    if(dx*dx+dy*dy<=64.0)NightSound.Voice(EidolithNativeRuntime.SOUND_ECHO,3,.26f,
                        dx.toFloat(),dy.toFloat()) else null
                } else if(previous?.session==sid && belfry?.ready==true &&
                    previous.belfry?.let { it.x==belfry.x && it.floor==belfry.floor && !it.ready }==true) {
                    NightSound.Voice(EidolithNativeRuntime.SOUND_ECHO,3,.21f,0f,-1.5f)
                } else if(greeting!=null) {
                    val bloom=greeting.stage==3
                    NightSound.Voice(if(bloom)EidolithNativeRuntime.SOUND_BELL else EidolithNativeRuntime.SOUND_ECHO,
                        3,if(bloom).24f else .18f,(greeting.x+.5+greeting.dir-g.x).toFloat(),
                        (greeting.floor-1.5-g.y).toFloat())
                } else if(previous?.session==sid && choir!=null && choir.ringsAfter(previous.choir)) {
                    val dx=choir.x+.5-g.x
                    val dy=choir.y-2.5-g.y
                    NightSound.Voice(EidolithNativeRuntime.SOUND_BELL,3,.30f,dx.toFloat(),dy.toFloat())
                } else null
        }?.let { voice ->
            post { if(active && !menuGate.open && nativeWorldSessionId==sid && hasWindowFocus() && viewportPlaying) {
                if(isNativeAudioActive()) onNativeSound(voice.nativeId,voice.priority,voice.gain,voice.dx,voice.dy)
                else if(voice.id==NightSound.CALL) spatialChime(GlassCue.CREATURE,voice.dx.toDouble(),voice.dy.toDouble())
                else if(voice.id==EidolithNativeRuntime.SOUND_BELL || voice.id==EidolithNativeRuntime.SOUND_ECHO)
                    spatialChime(GlassCue.ECHO,voice.dx.toDouble(),voice.dy.toDouble())
                else chime(GlassCue.HIT)
            } }
        }

        if(next.duel && next.wild?.get(14)==1 && previous?.wild?.get(14)!=1) {
            post { if(active && !menuGate.open && nativeWorldSessionId==sid) {
                if(next.wild[19]!=4) echoTone(if(next.wild[19]%2==1)2 else 0)
                announceForAccessibility(next.prompt())
            } }
        }
        if(next.fighting && next.verb!=previous?.verb && (next.verb in 11..12 || next.verb in 43..44)) {
            post { if(active && !menuGate.open && nativeWorldSessionId==sid) {
                when(next.verb) {
                    11 -> echoTone(0)
                    12 -> echoTone(2)
                    43 -> echoTone(1)
                    44 -> chime(GlassCue.HIT)
                }
                announceForAccessibility(next.prompt())
            } }
        }
        return next
    }
    @Volatile private var latest: Frame? = null
    @Volatile private var active = false
    @Volatile var mode = Tile.AIR; private set
    val walk = AtomicInteger()
    val nudge = AtomicInteger()
    val jump = AtomicInteger()
    private val gamepadJump = QueuedGamepadJump()
    fun queueGamepadJump(deviceId:Int)=gamepadJump.offer(deviceId)
    fun revokeGamepadJump(deviceId:Int)=gamepadJump.revoke(deviceId)
    val guard = AtomicInteger()

    init {
        isFocusable = true
        contentDescription = "Vesperwake world. Move and aim with floating thumb controls, and hold Use to mine."
    }
    private val pendingMineralCraft = java.util.concurrent.atomic.AtomicInteger(0)
    fun readMineralState(): IntArray? {
        val nrt = nativeWorldRuntime ?: return null
        if (!nrt.isActive) return null
        val out = IntArray(4)
        return if (nrt.worldMineralState(out)) out else null
    }
    fun craftMineralTool(recipeId: Int) {
        if (recipeId != 2 && recipeId != 3) return
        if (!pendingMineralCraft.compareAndSet(0, recipeId)) {
            Toast.makeText(context, "Workbench is busy", Toast.LENGTH_SHORT).show()
        }
    }
    fun requestCraft(index:Int) {
        val plan=when(index) {
            0->BackpackCatalog.Plan.PRESS_STONE
            1->BackpackCatalog.Plan.KINDLE_LUMEN
            2->BackpackCatalog.Plan.MOSSBOUND_PICK
            else->return
        }
        requestCraft(plan,1)
    }
    fun requestCraft(plan:BackpackCatalog.Plan,amount:Int) {
        if(amount !in 1..Sandbox.MAX_EDITS || (plan==BackpackCatalog.Plan.MOSSBOUND_PICK && amount!=1)) {
            announceForAccessibility("Invalid craft quantity")
            return
        }
        val queued=synchronized(craftGate) {
            if(!active || !viewportPlaying || recipes.size>=8) false
            else { recipes.addLast(CraftRequest(plan,amount)); true }
        }
        if(!queued) Toast.makeText(context,"Workbench is unavailable or busy",Toast.LENGTH_SHORT).show()
    }
    @Volatile var fieldArmed=false
        private set
    fun canChangeStance():Boolean {
        val road=packRoad() ?: return false
        return gameplayAllowed && atPlayerCamera() && road.expedition && !road.duel &&
            road.roots?.dead==false && road.verb!=11 && latest?.bell?.site==null &&
            armedCamp==null && !stepLease.blocksOrdinary(aimRise) &&
            !cursor.held && !cursor.direct && !mobile.aimHeld && !mobile.aimActive && !hardware.aiming
    }
    fun setWeaponDrawn(draw:Boolean) {
        notices?.clearChoice()
        cursor.cancel()
        fieldArmed=draw
        buildModeRevision++
        attackTap.set(null)
        cursor.release()
    }
    fun selectMode(newMode:Tile) {
        cursor.dropPatrol()
        fieldArmed=false
        cursor.release();attackTap.set(null);presentedBuild=null
        clearSwitchback()
        heldBuildWorker?.invalidate()
        revokeWispInput()
        if(mode!=newMode) buildModeRevision++
        buttonUse=false
        hardwareUse=false
        edits.clear()
        mode=newMode; holdForAccessibility=false; armedCamp=null; campBuildArm=null
        hud.mining(mode==Tile.AIR); mobile=hud.intent
        mining.set(null); mineTap.set(null)
        refreshActions()
    }
    fun chooseCamp(action:CampAction) {
        notices?.clearChoice()
        clearSwitchback()
        heldBuildWorker?.invalidate()
        if(action==CampAction.WISP) {
            if(!wispsAvailable) return
            synchronized(wispGate) {
                wispLease++
                armedCamp=action
            }
        } else {
            selectMode(Tile.AIR)
            if(action==CampAction.BUILD) campBuildArm=Any()
            armedCamp=action
        }
        refreshActions()
        val help=when(action) {
            CampAction.BUILD -> "Aim at the left of two naturally open, supported tiles and press Use"
            CampAction.REST -> "Aim at either part of your camp and press Use"
            CampAction.PILOT -> "With the Mossbound Pick, aim sideways at the near stone and press Use"
            CampAction.PROSPECT -> "Stand against a deep stone face, aim into it and press Use with the Mossbound Pick"
            CampAction.BELL -> "Aim sideways into a placed lumen lamp. Press Use to awaken a local Guard trial."
            CampAction.WISP -> "Aim into clear air and press Use to cast a Wisp. A successful cast uses 1 Lumen."
        }
        announceForAccessibility(help); Toast.makeText(context,help,Toast.LENGTH_SHORT).show()
    }
    fun chooseSwitchback() {
        if(!active || !viewportPlaying) return
        newBuildAim()
        revokeWispInput()
        armedCamp=null
        holdForAccessibility=false
        hardwareUse=false
        buttonUse=false
        hud.holdUse(false); mobile=hud.intent
        edits.clear(); campRequests.clear()
        stepLease.arm()
        refreshActions()
        holdFeedback("Aim left or right at the lower tread. Use places the three ready cells for 3 Stone.")
    }
    private fun clearSwitchback() {
        stepLease.clear()
        drawnStep=null
        lastStepHint=null
        lastStepScope=null
        refreshActions()
    }
    fun requestEcho() { if(viewportPlaying) echoRequest.set(1) }
    fun materialCards():List<MaterialInspection.Card>? {
        val frame=latest ?: return null
        val stock=BackpackCatalog.fromStock(frame.earth,frame.moss,frame.stone,frame.lumen,frame.upgraded)
        return listOf(Tile.EARTH,Tile.MOSS,Tile.STONE,Tile.LUMEN).mapNotNull {
            MaterialInspection.read(stock,it,frame.guideMode)
        }
    }

    fun firstFieldShift():FirstShiftNote {
        val frame=latest ?: return FirstShiftNote(JournalPage(FIRST_SHIFT_TITLE,
            "The field is not ready yet.", "You can open this optional note again once the world is visible."),
            FirstShiftGuide.Destination.NONE)
        val stock=BackpackCatalog.fromStock(frame.earth,frame.moss,frame.stone,frame.lumen,frame.upgraded)
        val next=FirstShiftGuide.read(stock,frame.guideMode,frame.survey==SurveyStep.DONE)
        return FirstShiftNote(JournalPage(FIRST_SHIFT_TITLE,
            "${next.title}\nPack: Earth ${frame.earth} · Stone ${frame.stone} · Moss ${frame.moss} · Lumen ${frame.lumen}",
            "${next.actionHint}\n\nOptional guidance. Explore in any order."),next.destination)
    }
    fun journal():List<JournalPage> {
        val frame=latest
        val bearing=frame?.surveyLine?.let { "Your lamp reveals natural lumen at ${it.oreX}, ${it.oreY}." }
        return FieldJournal.pages(SurveyFacts(frame?.upgraded==true,placedLampThisVisit,bearing)) +
            (frame?.twoLights ?: TwoLightsChallenge.initialPage) +
            listOfNotNull(MechanicsJournal.insert(frame?.bell,frame?.landmark,placedLampThisVisit),witnessedCover,lightKeptPage,mothShelterPage,vitrialRoadPage,switchbackPage,weatheredInPage,notices?.journal())
    }
    fun requestTrailmark(id:Int) {
        if(!viewportPlaying) return
        if(!trailRequests.offer(id)) Toast.makeText(context,"Survey queue is busy",Toast.LENGTH_SHORT).show()
    }
    /** Sample once. Only the same still-visible Survey panel can acknowledge the reading. */
    fun readBeaconBearing(lease:SurveyNoticeLease,onResult:(String,()->Unit)->Unit) {
        val opened=menuGate
        fun live()=active && opened.open && menuGate===opened && lease.isOpen()
        thread.execute {
            if(!live()) return@execute
            val source=world
            val observation=source?.let(BeaconBearing::observe)
            val nearbyCamp=if(observation==null && source!=null && live()) UnlitCampBearing.sample(source) else null
            val sheltered=source?.let { mothShelterSurvey.inspect(it,observation) }
            val hint=observation?.hint
            val message=if(source==null) "Installed light survey is not ready."
                else if(hint==null) "No installed light within ${BeaconBearing.RADIUS} map tiles."+
                    nearbyCamp?.let { "\n${it.text}" }.orEmpty()
                else {
                    val across=when(hint.across) {
                        BeaconBearing.Across.LEFT->"left"
                        BeaconBearing.Across.RIGHT->"right"
                        BeaconBearing.Across.SAME_COLUMN->"same column"
                    }
                    val depth=when(hint.depth) {
                        BeaconBearing.Depth.ABOVE->"above"
                        BeaconBearing.Depth.BELOW->"below"
                        BeaconBearing.Depth.SAME_LEVEL->"same level"
                    }
                    val range=hint.range.label
                    "Your installed light: $across, $depth ($range map tiles). No route calculated."
                }
            val report=if(sheltered!=null) "$message\nThe survey found a moth sheltering beside that lamp." else message
            post {
                if(live()) onResult(report) {
                    if(live() && source!=null && observation!=null) thread.execute {
                        if(live() && world===source && lease.acknowledge()) {
                            lightKept.observeBearing(source,observation)
                            publishLightKept()
                            if(mothShelterSurvey.record(source,sheltered)) mothShelterPage=mothShelterSurvey.page
                        }
                    }
                }
            }
        }
    }
    fun surveyHint():String {
        val frame=latest
        val hint=frame?.survey?.hint ?: SurveyStep.EARTH.hint
        val local=trailSurvey
        val route=local.route
        val direction=when {
            route==null && local.bearing!=null -> {
                val target=local.bearing
                val horizontal=target.columns.takeUnless { it==0 }?.let {
                    val quantity=abs(it)
                    "$quantity " + (if(quantity==1) "column " else "columns ") + if(it<0) "left" else "right"
                }
                val vertical=target.depth.takeUnless { it==0 }?.let {
                    val quantity=abs(it)
                    "$quantity " + (if(quantity==1) "tile " else "tiles ") + if(it<0) "above" else "below"
                }
                val offset=listOfNotNull(horizontal,vertical).joinToString(" and ").ifEmpty { "on this map tile" }
                "Trailmark ${target.markId} is $offset. Bearing only, not a walking route."
            }
            route==null && local.focused!=null -> "Following trailmark ${local.focused}. No clear level route within 16 tiles."
            route==null && local.pins.isNotEmpty() -> "No flat route within 16 tiles."
            route==null -> "Mark safe footing to find your way back."
            route.steps==0 && local.arrival===route.mark -> "You’re standing at trailmark ${route.mark.id}."
            route.steps==0 -> "Trailmark ${route.mark.id} is on this map tile. Settle on its footing."
            else -> "Trailmark ${route.mark.id}: ${route.steps} walking tiles ${if(route.direction<0) "left" else "right"}."
        }
        val bearing=frame?.surveyLine?.let { "\nLit survey line: natural lumen at ${it.oreX}, ${it.oreY}. Not a walking route." } ?: ""
        val discovery=frame?.landmark?.kind?.let { "\n${it.title}: ${it.fieldNote}" } ?: ""
        val weatherFront=frame?.let { it.rainWindow.nearestFront(floor(it.x).toInt()) }?.let { front ->
            val weather=if(front.outsideWeather==Weather.RAIN) "rain" else "clear sky"
            val columns=if(front.distance==1) "column" else "columns"
            "\nOutside: $weather ${front.distance} map $columns ${front.direction.label}. Roofs can block rain."
        }.orEmpty()
        val holding=(frame?.shelter ?: RainShelterStatus.NOT_READY).text
        return "$hint\n\n$direction\nTrailmarks are kept for this play session.$bearing$discovery\n$holding$weatherFront\nLeave a way back up. Short on steps after a fall? Look for a reachable sidewall before digging deeper."
    }
    fun movementReading():String {
        val weather=if(controlProfile.reduceWeatherMotion || reduceAmbientMotion)"reduced" else "full"
        val effects=if(reduceAmbientMotion)"off" else "on"
        val hz=display?.refreshRate?.toInt()?.let { "$it Hz" } ?: "unknown refresh"
        return heroReport.reading()+
            "\nAndroid animators $effects · weather $weather"+
            "\n$width × $height · $hz · ${quality.tier.name.lowercase()} detail"
    }
    fun diagnostics():String {
        val thermal=quality.rawStatus
        val refresh=display?.refreshRate
        val vkl=context.packageManager.systemAvailableFeatures.firstOrNull {
            it.name==android.content.pm.PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL
        }?.version
        val tail=frameTimes.percentileMs(95)
        val drawTail=drawTimes.percentileMs(95)
        val drawWallTail=drawWall.percentileMs(95)
        fun timingTail(value:Int?):String=when(value) {
            null -> "not sampled"
            250 -> "250+ ms"
            else -> "$value ms"
        }
        val local=latest
        val contextLine=if(local==null) "Field not sampled\n" else
            "${local.road?.takeIf { it.expedition }?.region ?: if(local.biome==Biome.LANTERNFEN) "Lanternfen" else "Vitrial Steppe"}, ${local.weather.name.lowercase()}, resolve ${local.resolve} of 3\n"
        return "Renderer: LUMEN Direct Vulkan GPU Graphics Pipeline (retired Canvas world renderer)\n" + contextLine +
            ((local?.saveNotice ?: local?.mineNotice)?.let { "Field note: $it\n" } ?: "") +
            "Terrain cache (LUMEN): ${kotlinTimingSummary()}\n" +
            "Legacy Canvas terrain bitmap batches: 0 (retired)\n" +
            "Display refresh: ${refresh ?: "not reported"} Hz\n" +
            "Thermal status: ${thermal ?: "not reported"}; ${quality.tier.name.lowercase()} cosmetic budget\n" +
            "Android-reported Vulkan level: ${vkl ?: "not reported"}\n" +
            "Active play · ${playTiming.recent.samples} recent intervals · median ${timingTail(playTiming.recent.percentileMs(50))} · p95 ${timingTail(playTiming.recent.percentileMs(95))} · p99 ${timingTail(playTiming.recent.percentileMs(99))}\n" +
            "Since launch · ${playTiming.stalls} gaps over 50 ms · longest ${if(playTiming.pairs==0L) "not sampled" else (playTiming.worstUs/1000L).toString()+" ms"}\n" +
            "Repeat Vulkan counter · ${playTiming.repeatedPresent} of ${playTiming.pairs} active pairs. This can include pending work.\n" +
            "Region changes · ${playTiming.biome.crossings} crossings · ${playTiming.biome.gaps} gaps over 50 ms within 400 ms · longest ${playTiming.biome.intervals.worstUs/1000L} ms\n" +
            "Frame callback intervals: ${frameTimes.samples} samples; p95 ${timingTail(tail)}\n" +
            "App redraw intervals: ${drawTimes.samples} samples; p95 ${timingTail(drawTail)}\n" +
            "App world draw wall time (1 of 8 eligible draws): ${drawWall.samples} samples; p95 ${timingTail(drawWallTail)}\n" +
            "Local app timing only. Not GPU execution, display timing, FPS, CPU utilization, or a hardware benchmark. No telemetry is sent."
    }
    fun resume() {
        wildlifeLifecycle++
        reduceAmbientMotion=!android.animation.ValueAnimator.areAnimatorsEnabled()
        synchronized(craftGate) {
            if(active) return
            active=true
        }
        playTiming.interrupt()
        frameTimes.reset(); drawTimes.reset(); drawWall.reset(); thermals.interruptSampling()
        post(thermalPoll)
        choreographer.postFrameCallback(frameCallback)
        loop.start()
    }
    fun pause() {
        notices?.flush()
        wildlifeLifecycle++
        revokeWispInput()
        synchronized(craftGate) { active=false; recipes.clear() }
        choreographer.removeFrameCallback(frameCallback)
        removeCallbacks(thermalPoll); thermals.interruptSampling()
        loop.stop()
        resetControl(); trailRequests.clear(); echoRequest.set(0)
        val closingSid=nativeWorldSessionId
        thread.execute {
            if(BuildConfig.NIGHTFALL)aion.pause(nativeWorldRuntime,closingSid)
            clearFieldMotion()
            nativeWorldRuntime?.worldBellCancel()
            rustBellSite=null; rustBellView=BellView(BellState.IDLE)
            bellBelow.cancel(); bellNoticeUntil=0; wisps.clear(); time = 0; save()
        }
    }
    fun close() {
        driverForDebug=null
        wildlifeLifecycle++
        clearSwitchback()
        heldBuildWorker?.invalidate()
        revokeWispInput()
        synchronized(craftGate) { active=false; recipes.clear() }
        loop.stop()
        thread.execute { clearFieldMotion(); wisps.clear() }
        choreographer.removeFrameCallback(frameCallback); removeCallbacks(thermalPoll)
    }

    private val sessionLoader=WorldSessionLoader()
    @Volatile private var pendingLoadProvenance:WorldLoadProvenance?=null
    @Volatile private var loadFailed=false
    fun requestWorldReload(provenance:WorldLoadProvenance) {
        pendingLoadProvenance=provenance
        loadFailed=false
        world=null
    }
    // Only the native owner determines whether death occurred. The roster
    // mirrors a verified slot commit and can be repaired from it on open.
    private var oath:HeroOath?=null
    private fun readOath(rt:EidolithNativeRuntime,sid:Long):HeroOath? {
        val frame=IntArray(28)
        check(rt.waterRoad(sid,HeroOath.PAGE,0,RootsPanel.QUERY,frame)==0)
        return HeroOath.read(frame)
    }
    private fun publishOath(record:HeroOath):Boolean {
        if(!HeroWardrobe(context).record(slot,record)) return false
        oath=record
        if(record.retired) post { onRetired() }
        return true
    }
    private fun loadWithProvenance():SessionLoadOutcome {
        val files=slotDirectory.files(slot)
        committedBytes=files.primary.bytes
        val explicit=pendingLoadProvenance
        pendingLoadProvenance=null
        val provenance=explicit ?: if(files.vacant && slot==WorldSlot.LEGACY) WorldLoadProvenance.NEW else WorldLoadProvenance.OPEN
        val nrt=nativeWorldRuntime
        val backend=nrt?.let { rt ->
            object : NativeSessionBackend {
                override val isActive: Boolean get() = rt.isActive
                override fun worldBegin(seed: Long): Long = rt.worldBegin(seed)
                override fun worldDecode(bytes: ByteArray): Long = rt.worldDecode(bytes)
                override fun worldEncode(): ByteArray? = rt.worldEncode()
                override fun readSnapshot(outPose3: DoubleArray, outInv6: IntArray, outMeta4: LongArray): Int =
                    rt.worldReadSnapshot(outPose3, outInv6, outMeta4)
            }
        }
        val outcome=sessionLoader.loadStoredSlot(
            directory = slotDirectory,
            slot = slot,
            files = files,
            provenance = provenance,
            newSeed = if (provenance == WorldLoadProvenance.NEW) SEED else null,
            backend = backend,
        )
        oath=null
        // An older generation cannot authorize play for an oath-bound Hero.
        // Do not offer a read-only restore the field would have to refuse.
        if(outcome is SessionLoadOutcome.Failed && outcome.reason=="native_world_decode_failed" &&
            outcome.recoverableBackup && !files.backup.exists &&
            runCatching { !HeroWardrobe(context).ordinary(slot) }.getOrDefault(true))
            return outcome.copy(recoverableBackup=false,
                notice="The latest save for this Hero could not open. Retry the original world. No files were changed.")
        if(outcome is SessionLoadOutcome.Ready && nrt!=null && nrt.worldIsContinental()){
            val verified=runCatching {
                val record=readOath(nrt,outcome.sessionId)
                if(record==null) HeroWardrobe(context).ordinary(slot)
                else outcome.mayAutosave && publishOath(record)
            }.getOrDefault(false)
            if(!verified) return SessionLoadOutcome.Failed(slot,provenance,outcome.loadToken,
                "unsafe_hero_binding",true,false,
                "This save is read-only, belongs to a retired Hero, or could not verify its oath. Use the latest writable world. No save was changed.")
        }
        return outcome
    }
    /** Manual, checkpoint and lifecycle saves all run on the ordered world lane. */
    fun saveNow(onResult: (Boolean, String) -> Unit) {
        val requested=nativeWorldSessionId
        thread.execute {
            if(requested!=nativeWorldSessionId){
                onResult(false,"The expedition changed. Save from the current world.")
            } else {
                val ok=save()
                onResult(ok,if(ok)"Saved and verified." else saveNotice ?: "No world to save.")
            }
        }
    }
    fun riverReportOnLane(session:Long):org.json.JSONObject {
        check(BuildConfig.NIGHTFALL && session>0 && session==nativeWorldSessionId && !loadFailed)
        val g=checkNotNull(world)
        val rt=checkNotNull(nativeWorldRuntime)
        val frame=checkNotNull(latest)
        val meta=LongArray(16){-1L}
        check(rt.worldReadSnapshot(DoubleArray(3),IntArray(6),meta)==0 && meta[12]>=0)
        return RiverReport.world(session,meta,committedBytes.takeIf { allowSave },g.nativeContinental,
            frame.road?.takeIf { it.session==session }?.wild,frame.geology,frame.cells.size,frame.clockTicks)
            .also { report -> aion.details(rt,session)?.let { report.put("aion",AionView.export(it)) } }
    }

    /** Called only on WorldLane. Failed loads and read-only previews must
     * remain escapable without ever writing to their source. */
    fun saveBeforeSwitch(expected:Long?):String? {
        if(world==null || !allowSave || loadFailed)return null
        if(expected!=nativeWorldSessionId)return "The active expedition changed. Choose a world again."
        return if(save())null else saveNotice ?: "Save this expedition before changing worlds."
    }

    private fun save():Boolean {
        val g=world ?: return false
        if(!allowSave || loadFailed)return false
        onSaveIoChanged(true)
        return try{
            val bytes=g.encodeOrNull()
            if(bytes==null){
                saveNotice="The expedition could not be saved here. Resume, move onto clear ground and try saving again."
                false
            }else if(!slotDirectory.commitCurrent(slot,committedBytes,bytes)){
                saveNotice="Could not verify this save. Stay here, check free storage and retry."
                false
            }else{
                committedBytes=bytes
                val prior=oath
                if(prior!=null && !prior.retired) {
                    val record=nativeWorldRuntime?.let {readOath(it,nativeWorldSessionId)}
                    if(record==null || record.hero!=prior.hero || record.world!=prior.world ||
                        record.retired && !publishOath(record)){
                        saveNotice="The world was saved. Retry to verify the Hero record."
                        return false
                    }
                }
                // A cosmetic cache miss must never invalidate a verified save.
                // Consume only an immutable card published by this Field.
                runCatching {
                    val book=HeroWardrobe(context)
                    val item=book.listing(slot)
                    val through=playTiming.activeNanos/1_000_000
                    book.credit(item,through-recordedThroughMs)
                    recordedThroughMs=through
                    nightChart.card?.store(context.cacheDir,item,nativeWorldSessionId,g.clockTicks)
                }
                saveNotice=null
                true
            }
        } catch(_:Exception) {
            saveNotice="Save failed. Keep this world open and retry."
            false
        } finally {onSaveIoChanged(false)}
    }
    @Volatile var driverForDebug:((EidolithNativeRuntime,Long)->Unit)?=null
    private fun pulse() {
        if (!active) return
        val motionLifecycle=wildlifeLifecycle
        if(wildlifeLifecycleSeen!=motionLifecycle) {
            wildlifeLifecycleSeen=motionLifecycle
            clearFieldMotion()
        }
        val viewport=viewportGate
        if(viewportSeen!=viewport.revision) {
            viewportSeen=viewport.revision
            clearFieldMotion()
            buildCommitNotice=null
            mineReceipt=null
            mineralFeedback.clear()
            world?.cancelMining()
            time=0L
        }
        if(!viewport.playable) {
            if(BuildConfig.DEBUG) ViewportClockProbe.publish(world?.clockTicks ?: -1L,viewport.revision,false,menuGate.open)
            return
        }
        if (loadFailed) return
        val g = world ?: when (val outcome = loadWithProvenance()) {
            is SessionLoadOutcome.Failed -> {
                allowSave = false
                loadFailed = true
                saveNotice = outcome.notice
                onWorldLoadFailed(outcome)
                return
            }
            is SessionLoadOutcome.Ready -> outcome.world.also {
                allowSave = outcome.mayAutosave
                noticeWorld=if(allowSave)FieldNotices.worldId(committedBytes) else null
                saveNotice = outcome.notice
                world = it
                recordedThroughMs=playTiming.activeNanos/1_000_000
                nativeWorldSessionId = outcome.sessionId
                val nrt = nativeWorldRuntime
                if (nrt != null && nrt.isActive && outcome.sessionId > 0L) {
                    val sid = outcome.sessionId
                    val activeWorld=it
                    val continental = nrt.worldIsContinental()
                    it.nativeContinental = continental
                    var localEventId = 0L
                    it.nativeAuthority = object : com.shamelessabyss.vesperwake.core.NativeWorldAuthority {
                        override fun generatedElevation(x:Int):Int? = if(continental) nrt.worldElevation(x) else null
                        override fun projectedTile(x:Int,y:Int):Tile? = if(continental) Tile.entries.getOrNull(nrt.worldTile(x,y)) else null
                        override fun stepTick(moveAxis: Double, jumpPressed: Boolean, outPose3: DoubleArray, outMeta3: LongArray): Int =
                            nrt.worldStepTick(moveAxis, jumpPressed, outPose3, outMeta3)
                        private val strike=IntArray(28)
                        override fun stoneProgress(tx:Int,ty:Int):Int {
                            if(!continental || !horizonWindow.hasHoist(sid))return 0
                            if(nrt.waterRoad(sid,121,0,RootsPanel.QUERY,strike)!=0)return 0
                            if(strike[0]!=0x4d494e31 || strike[1]!=tx || strike[2]!=ty ||
                                strike[3]!=Tile.STONE.ordinal)return 0
                            hoistStroke.record(sid,activeWorld.clockTicks,strike)
                            return strike[4]
                        }
                        override fun workMine(tx: Int, ty: Int): Int {
                            localEventId++
                            return nrt.worldWorkMine(sid, localEventId, tx, ty)
                        }
                        override fun place(tx: Int, ty: Int, tileOrdinal: Int): Int {
                            localEventId++
                            return nrt.worldPlace(sid, localEventId, tx, ty, tileOrdinal)
                        }
                        override fun craft(recipeOrdinal: Int, amount: Int): Boolean =
                            nrt.worldCraft(recipeOrdinal, amount)
                        override fun craftPick(): Boolean = nrt.worldCraftPick()
                        override fun buildCamp(x0: Int, y0: Int): Boolean = nrt.worldBuildCamp(x0, y0)
                        override fun buildSwitchback(x0: Int, y0: Int, dir: Int): Boolean = nrt.worldBuildSwitchback(x0, y0, dir)
                        override fun pilotCut(tx: Int, ty: Int, dir: Int): Boolean = nrt.worldPilotCut(tx, ty, dir)
                        override fun spendLumen(): Boolean = nrt.worldSpendLumen()
                        override fun readSnapshot(outPose3: DoubleArray, outInv6: IntArray, outMeta4: LongArray): Int =
                            nrt.worldReadSnapshot(outPose3, outInv6, outMeta4)
                        override fun encode(): ByteArray? = nrt.worldEncode()
                    }
                    it.syncFromNativeSnapshot()
                }
                onNativeBeginSession(it.seed)
                heldBuildWorker=HeldBuildWorker(it)
                hasFirstLightScaffold=!it.nativeContinental && it.seed==FirstLightRoute.SEED
                val invTotal=(it.count(Tile.EARTH)+it.count(Tile.MOSS)+it.count(Tile.STONE)+it.count(Tile.LUMEN)).toLong()
                val px=floor(it.x).toLong(); val py=floor(it.y).toLong()
                post { onNativeSync(it.seed,px,py,encounter.resolve.toLong(),invTotal) }
            }
        }
        // Fail-closed surface recovery: keep publishing initial snapshot so Vulkan can attach and prove,
        // but halt ALL simulation stepping and world mutations until the current surface presents!
        if (!vulkanSurfaceAttached || !vulkanProvenCurrentEpoch) {
            if (latest != null) return
        }
        val gate=menuGate
        if(menuSeen!=gate.revision) {
            menuSeen=gate.revision
            clearFieldMotion()
            buildCommitNotice=null
            mineReceipt=null
            mineralFeedback.clear()
            g.cancelMining()
            time=0L
            if(BuildConfig.DEBUG) {
                if(gate.open) { resumeFrom=-1L; resumedThrough=-1L; resumePending=false }
                else if(gate.revision>0L) resumePending=true
            }
        }
        if(gate.open && latest!=null) {
            if(BuildConfig.DEBUG) {
                MenuClockProbe.publish(g.clockTicks,gate.revision,true)
                ViewportClockProbe.publish(g.clockTicks,viewport.revision,true,true)
            }
            return
        }
        val now = System.nanoTime()
        if (time == 0L) time = if(gate.open) now else now - PERIOD
        if (now - time < PERIOD && !gate.open) return
        time = max(time, now - PERIOD*4)
        var x0 = g.x; var y0 = g.y; var changed = false
        var returnedHome=false
        val tickBefore=g.clockTicks
        while (now - time >= PERIOD) {
            if(!active || viewportGate!==viewport || menuGate!==gate || gate.open || !vulkanSurfaceAttached || !vulkanProvenCurrentEpoch) { time=0L; break }
            val driver=if(BuildConfig.DEBUG && BuildConfig.RIVER_REPORT) driverForDebug else null
            if(driver!=null) {
                driver(checkNotNull(nativeWorldRuntime),nativeWorldSessionId)
                g.syncFromNativeSnapshot()
                x0=g.x
                y0=g.y
                changed=true
                time=now
                break
            }
            val mineralRecipe = pendingMineralCraft.getAndSet(0)
            if (mineralRecipe != 0) {
                val ok = nativeWorldRuntime?.worldCraft(mineralRecipe, 1) == true
                if (ok) {
                    changed = true
                    g.syncFromNativeSnapshot()
                    save()
                }
                val label = when (mineralRecipe) {
                    2 -> if (ok) "Crafted Flint Knife" else "Need 2 Flint + 1 Stone"
                    3 -> if (ok) "Crafted Copper Pick" else "Need 3 Copper + 2 Stone"
                    else -> if (ok) "Crafted" else "Craft refused"
                }
                post {
                    if (ok) { if(!isNativeAudioActive()) chime(GlassCue.CRAFT); tactile() }
                    Toast.makeText(context, label, Toast.LENGTH_SHORT).show()
                }
            }
            // Revalidate the selected Camp, Loft or Dig receipt before the first
            // resumed movement. The exact verb and revision belong to Rust.
            homeOrders.take(nativeWorldSessionId,gate.revision)?.let { job ->
                val sid=nativeWorldSessionId
                val accepted=active && menuGate===gate && !gate.open && viewportGate===viewport && allowSave &&
                    !encounter.isExhausted && atPlayerCamera() && rustBellSite==null &&
                    nativeWorldRuntime?.waterRoad(sid,job.revision,job.verb,0,roadBuffer)==1
                val message=if(accepted) {
                    changed=true
                    g.syncFromNativeSnapshot()
                    touchPage()
                    rootsTab=when(job.verb) { 218->3; in 132..135->8; 154->2; else->6 }
                    if(save())job.success else "Work complete · Save unconfirmed"
                } else "Site changed · Check the house plan again"
                post { if(active && !menuGate.open && sid==nativeWorldSessionId) {
                    if(accepted && job.verb==215)notices?.event(FieldNotices.Event.SHELTER,sid)
                    if(accepted){if(!isNativeAudioActive())chime(GlassCue.CRAFT);tactile()}
                    announceForAccessibility(message)
                    Toast.makeText(context,message,Toast.LENGTH_SHORT).show()
                } }
            }
            // A particular Shop may submit one exact commission for the first
            // resumed tick. The Rust receipt includes prices, supplies and shift.
            commission.getAndSet(null)?.let { job ->
                val accepted=job.session==nativeWorldSessionId && job.resume==gate.revision &&
                    active && menuGate===gate && !gate.open && viewportGate===viewport && allowSave &&
                    !encounter.isExhausted && atPlayerCamera() && rustBellSite==null &&
                    nativeWorldRuntime?.waterRoad(job.session,job.revision,job.order.verb,0,roadBuffer)==1
                val line=if(accepted) {
                    changed=true
                    g.syncFromNativeSnapshot()
                    if(save())job.order.success else "Trade made   ·   Save unconfirmed"
                } else "No trade   ·   Check the home stall again"
                post { if(active && !menuGate.open && job.session==nativeWorldSessionId) {
                    if(accepted){if(!isNativeAudioActive())chime(GlassCue.CRAFT);tactile()}
                    announceForAccessibility(line)
                    Toast.makeText(context,line,Toast.LENGTH_SHORT).show()
                } }
            }
            // One confirmed nest offer, before movement advances. The
            // simulation rechecks the parents, site, price and revision.
            nestRequest.getAndSet(null)?.let { nest ->
                val accepted=nest.session==nativeWorldSessionId && nest.resume==gate.revision &&
                    active && menuGate===gate && !gate.open && viewportGate===viewport && allowSave &&
                    !encounter.isExhausted && atPlayerCamera() && rustBellSite==null &&
                    nativeWorldRuntime?.waterRoad(nest.session,nest.revision,if(nest.visit)QuietVisit.VISIT else FieldFamily.OFFER,0,roadBuffer)==1
                val line=if(accepted) {
                    changed=true
                    g.syncFromNativeSnapshot()
                    val saved=save()
                    if(nest.visit) {
                        if(saved)"Quiet visit   ·   The young one remembers" else "Visit made   ·   Save unconfirmed"
                    } else if(saved)"A new family   ·   Two moss left at the nest" else "Nest settled   ·   Save unconfirmed"
                } else if(nest.visit)"The moment passed   ·   Check the trail again"
                else "No moss spent   ·   Check the nesting ground again"
                post { if(active && !menuGate.open && nest.session==nativeWorldSessionId) {
                    if(accepted){ if(!isNativeAudioActive()) chime(GlassCue.CRAFT); tactile() }
                    announceForAccessibility(line)
                    Toast.makeText(context,line,Toast.LENGTH_SHORT).show()
                } }
            }
            // One explicit Gear action, only on the first return from its
            // own modal. Never route a kit mask through a tile or hunt tap.
            firing.getAndSet(null)?.let { order ->
                val accepted=order.session==nativeWorldSessionId && order.resume==gate.revision &&
                    active && menuGate===gate && !gate.open && viewportGate===viewport && allowSave &&
                    hasKiln() && !encounter.isExhausted && atPlayerCamera() && rustBellSite==null &&
                    nativeWorldRuntime?.waterRoad(order.session,order.revision,order.recipe.verb,0,roadBuffer)==1
                val label=if(accepted) {
                    changed=true
                    g.syncFromNativeSnapshot()
                    if(save()) order.recipe.result else "Crafted · save not confirmed"
                } else "Kiln unchanged · check the hearth again"
                post { if(active && !menuGate.open && order.session==nativeWorldSessionId) {
                    if(accepted) { chime(GlassCue.CRAFT); tactile() }
                    announceForAccessibility(label)
                    Toast.makeText(context,label,Toast.LENGTH_SHORT).show()
                } }
            }
            outfit.getAndSet(null)?.let { fit ->
                val accepted=fit.session==nativeWorldSessionId && fit.resume==gate.revision &&
                    active && menuGate===gate && !gate.open && viewportGate===viewport && canFitOutfit() &&
                    nativeWorldRuntime?.waterRoad(fit.session,fit.revision,NightLoadouts.EQUIP,fit.mask,roadBuffer)==1
                val label=if(accepted) {
                    changed=true
                    touchPage()
                    rootsTab=5
                    if(save()) "Loadout equipped" else "Equipped · save not confirmed"
                } else "Loadout unchanged · check Gear again"
                post { if(active && !menuGate.open && fit.session==nativeWorldSessionId) {
                    if(accepted) { chime(GlassCue.UI); tactile() }
                    Toast.makeText(context,label,Toast.LENGTH_SHORT).show()
                } }
            }
            pickPattern.getAndSet(null)?.let { pick ->
                if(pick.session==nativeWorldSessionId && allowSave && !encounter.isExhausted &&
                    atPlayerCamera() && rustBellSite==null && (pick.selected ||
                        nativeWorldRuntime?.waterRoad(pick.session,pick.revision,229+pick.id,0,roadBuffer)==1)) {
                    touchPage()
                    rootsTab=5
                    changed=true
                    if(!pick.selected) save()
                } else post { if(active) Toast.makeText(context,"Open the pack again to refresh patterns.",Toast.LENGTH_SHORT).show() }
            }
            ability.drain { cmd ->
                val current=latest?.road
                val w=current?.wild
                if(w!=null && cmd.sid==nativeWorldSessionId && cmd.generation==controlsGeneration.toLong() &&
                    atPlayerCamera() && !encounter.isExhausted && rustBellSite==null && allowSave &&
                    active && menuGate===gate && !gate.open && viewportGate===viewport) {
                    val ok=cmd.matches(current) &&
                        nativeWorldRuntime?.waterRoad(cmd.sid,w[10],cmd.verb,cmd.vector,roadBuffer)==1
                    if(ok) {
                        changed=true
                        g.syncFromNativeSnapshot()
                        if(cmd.verb==261 || cmd.verb==263 && cmd.kind in 3..5) save()
                        val launched=cmd.verb==263 && (w[14]==1 || w[14]==3)
                        val sound=if(launched)NightSound.launch(cmd.kind) else null
                        post {
                            if(active && !menuGate.open && nativeWorldSessionId==cmd.sid){
                                tactile()
                                if(sound!=null && isNativeAudioActive())onNativeSound(sound,6,.62f,0f,0f)
                                else chime(when(cmd.verb){262->GlassCue.GUARD;263->GlassCue.HIT;else->GlassCue.STEP})
                            }
                        }
                    } else if(cmd.verb!=262) post {
                        Toast.makeText(context,when(cmd.verb){
                            263->if(w[14]==3)"Parry or evade at the last moment, then return the attack."
                                else if(cmd.kind==0)"Equip arrows in the Kit."
                                else "Launch during the windup when the skill lights up."
                            259->"Aim up at a solid ledge within ten tiles outside a hunt."
                            260->"Claim the Reed Regent’s relic, then ride outside a hunt."
                            else->"A ward costs one Lumen. Only one ward can be active."
                        },Toast.LENGTH_SHORT).show()
                    }
                }
            }
            val mineInputGeneration=controlsGeneration
            val mineModeRevision=buildModeRevision
            val heldStroke=cursor.stroke
            val tapUse=attackTap.getAndSet(null)?.takeIf { tap ->
                tap.generation==mineInputGeneration && tap.tool==mineModeRevision &&
                    tap.encounter.admits(cursor.encounter,latest?.road) &&
                    tap.press?.allows(true,false)!=false &&
                    (tap.window==null || fieldArmed && latest?.road?.duel==false)
            }
            val gesture=tapUse?.intent?.copy(moveAxis=mobile.moveAxis,moveVerticalAxis=mobile.moveVerticalAxis) ?: resolvedControls()
            val aimedPatrol=if(tapUse!=null)tapUse.patrol else cursor.patrol
            val grove=groveGrip.poll(gesture.aimActive && gesture.mineRequested,tapUse!=null,tapUse?.grove,
                if(gesture.mineRequested)groveAim(latest,gesture) else null,g.clockTicks,controlProfile.autoSwing)
            // A real strip tap always wins. Smart chops use the very same Rust
            // revision, receipt, feedback and save path as the strip.
            val requested=roadTap.getAndSet(null) ?: grove?.takeIf {
                rootsTab==1 && active && menuGate===gate && !gate.open && viewportGate===viewport &&
                    mineModeRevision==buildModeRevision && cursor.smart && !fieldArmed && mode==Tile.AIR
            }?.let { RoadTap(it.road,mineInputGeneration,it.side) }
            requested?.let { tap ->
                val action=tap.state
                val vault=tap.vault
                if(vault!=null) {
                    if(tap.generation!=controlsGeneration || action.session!=nativeWorldSessionId ||
                        !active || menuGate!==gate || gate.open || viewportGate!==viewport ||
                        encounter.isExhausted || !atPlayerCamera() || rustBellSite!=null || !allowSave)return@let
                    val taken=vault.verb==VaultSign.TAKE &&
                        nativeWorldRuntime?.waterRoad(action.session,vault.revision,vault.verb,0,roadBuffer)==1
                    vaultReader.invalidate()
                    val notice=if(taken) {
                        changed=true
                        g.syncFromNativeSnapshot()
                        if(save())vault.reward else vault.reward+" · Save not confirmed"
                    } else "Check the vault again"
                    post {
                        if(active && nativeWorldSessionId==action.session && !menuGate.open) {
                            if(taken){ chime(GlassCue.WAY_YOU_MADE); tactile() }
                            announceForAccessibility(notice)
                            Toast.makeText(context,notice,Toast.LENGTH_SHORT).show()
                        }
                    }
                    return@let
                }
                if(tap.rune in 10..16 || tap.rune==18){
                    if(action.session==nativeWorldSessionId && tap.generation==controlsGeneration &&
                        (tap.rune!=18 || action.roots?.enabled(18)==true)){
                        rootsTab=tap.rune-10
                        changed=true
                    }
                    return@let
                }
                val verb=if(tap.rune>=6)action.roots!!.verb(tap.rune) else if(tap.rune>=3) action.slot(tap.rune) else action.verb
                val rev=if(tap.rune>=6)action.roots!!.p[1] else if(tap.rune>=3) action.wild!![10] else action.revision
                val canopy=action.roots?.takeIf {
                    verb==131 && it.page==1 && (it.windfall || Sporelight.lit(it.spore))
                }
                val oldMoss=if(canopy!=null || verb==80 || verb==144 || verb==Sporelight.TEND)g.count(Tile.MOSS) else 0
                val oldLumen=if(canopy!=null)g.count(Tile.LUMEN) else 0
                if(verb==168 && (action.session!=nativeWorldSessionId ||
                    tap.generation!=controlsGeneration || oath?.retired!=true && (!save() || oath?.retired!=true))) {
                    post { Toast.makeText(context,"Save failed. Retry before continuing.",Toast.LENGTH_LONG).show() }
                    return@let
                }
                if(tap.generation==controlsGeneration && action.session==nativeWorldSessionId &&
                    !encounter.isExhausted && atPlayerCamera() && rustBellSite==null && allowSave &&
                    nativeWorldRuntime?.waterRoad(action.session,rev,verb,tap.rune,roadBuffer)==1) {
                    changed=true
                    // Only a confirmed Respawn can raise the fallen Hero.
                    // A Permanent Death successor (168) arrives independently.
                    if(verb==160 && action.roots?.dead==true)returnedHome=true
                    homesteadWindow.accepted(verb)
                    if(verb==124 && action.roots?.page==1)
                        lastWork=WorkStroke.chop(action.session,tap.generation,buildModeRevision,g.clockTicks,g.x,action.roots.p)
                    if(action.verb==33 || action.verb==46 || action.verb==48 || action.expedition) g.syncFromNativeSnapshot()
                    var seedReceipt:String?=null
                    lastHarvest=if(canopy!=null &&
                        nativeWorldRuntime?.waterRoad(action.session,1,0,RootsPanel.QUERY,rootsScratch)==0) {
                        if(canopy.windfall) {
                            seedReceipt=RootsPanel.windfallReceipt(canopy.p,rootsScratch,oldMoss,g.count(Tile.MOSS))
                            Shearlight.windfall(canopy,rootsScratch,oldMoss,oldLumen,g.count(Tile.MOSS),g.count(Tile.LUMEN),
                                action.session,tap.generation,buildModeRevision,g.terrainEpoch,g.clockTicks,g.x,g.y)
                        } else Shearlight.paid(canopy,rootsScratch,oldMoss,oldLumen,g.count(Tile.MOSS),g.count(Tile.LUMEN),
                            action.session,tap.generation,buildModeRevision,g.terrainEpoch,g.clockTicks,g.x,g.y)
                    } else null
                    if(lastHarvest!=null)lastWork=null
                    if(verb==89 && nativeWorldRuntime?.waterRoad(action.session,0,0,0x574c4431,wildBuffer)==0) {
                        NightfallLoot.read(wildBuffer)?.let { receipt ->
                            post {
                                if(active && nativeWorldSessionId==action.session) {
                                    Toast.makeText(context,receipt,Toast.LENGTH_SHORT).show()
                                    announceForAccessibility(receipt)
                                }
                            }
                        }
                    }
                    if(verb !in 10..12 && verb!=43 && verb !in 85..88) {
                        if(save() && verb==89 && NightfallEnding.read(action.wild)==null) {
                            val sid=action.session
                            postDelayed({
                                if(active && sid==nativeWorldSessionId) ending()?.let {
                                    Toast.makeText(context,it.title+" · Open Pause for your ending",Toast.LENGTH_LONG).show()
                                }
                            },900)
                        }
                    }
                    // Only acknowledge an accepted, paid command. The worker owns
                    // expiry so pausing cannot consume the time to read it.
                    receiptPage=when(verb) { 80 -> 0; 125,131,Sporelight.TEND -> 1; 144,155,156 -> 2; 265,266 -> 6; else -> 3 }
                    coastReceipt=when(verb) {
                        80,144 -> MiningReceipt.cut(g.count(Tile.MOSS)-oldMoss)
                        Sporelight.TEND -> Sporelight.tended(action.roots,oldMoss,g.count(Tile.MOSS))?.also {
                            paidShoot=GillPearls.paid(action.roots,oldMoss,g.count(Tile.MOSS),action.session,g.terrainEpoch,g.clockTicks)
                        }
                        131 -> if(canopy?.windfall==true)seedReceipt else lastHarvest?.let {
                            if(it.relay)"Lacewing   /   +2 moss   +1 Lumen" else "Sporelight   /   +2 moss   +1 Lumen"
                        }
                        125 -> action.roots?.takeIf { it.page==1 }?.let {
                            if(nativeWorldRuntime?.waterRoad(action.session,1,0,RootsPanel.QUERY,roadBuffer)==0)
                                RootsPanel.logReceipt(it.p,roadBuffer)
                            else null
                        }
                        265 -> "Span raised   /   Jump up, press down to drop"
                        266 -> "Span reclaimed   /   +3 timber"
                        155,156 -> "Seam fired   /   +"+kotlin.math.abs(action.roots!!.p[9])+" Lumen"
                        176 -> "Wick paid   /   +44 copper"
                        170 -> action.roots?.takeIf { it.page==3 }?.let { GlassfinCatch.receipt(it.p) }
                        174 -> "Shoal netted   /   +2 Lumen"
                        175 -> action.roots?.takeIf { it.page==3 }?.let { OceanLine.receipt(it.p) }
                        else -> null
                    }
                    catchUntil=0L
                    coastReceipt?.let { line ->
                        coastUntil=g.clockTicks+120
                        if(verb==170)catchUntil=coastUntil
                        post { if(active && action.session==nativeWorldSessionId) announceForAccessibility(line) }
                    }
                    val acceptedSound=NightSound.accepted(verb,action.scenery?.worn ?: 0)
                    if(verb==215)post { notices?.event(FieldNotices.Event.SHELTER,action.session) }
                    post { if(verb==146 || verb==148) { echoTone(0); announceForAccessibility("Sand released. Move clear.") }
                    else if(verb==80) echoTone(if(action.wild!![20]>0)2 else 0)
                    else if(acceptedSound!=null && isNativeAudioActive())
                        onNativeSound(acceptedSound,7,.72f,0f,0f)
                    else chime(when(verb) {
                        83,92,120,121,122,126,153 -> GlassCue.STEP
                        86,87 -> GlassCue.GUARD
                        88,124,144,145,149 -> GlassCue.HIT
                        89,81,82,99,125,160,161,162,163,164,165,166,167 -> GlassCue.LUMEN
                        11 -> GlassCue.GUARD
                        12 -> GlassCue.HIT
                        43 -> GlassCue.STEP
                        46,265,266 -> GlassCue.PLACE
                        61,65,70 -> GlassCue.STONE
                        64,68 -> GlassCue.STEP
                        48,66,72 -> GlassCue.LUMEN
                        else -> GlassCue.CRAFT
                    }); tactile() }
                }
            }
            x0 = g.x; y0 = g.y
            var usedTool=!atPlayerCamera() || edits.isNotEmpty() || campRequests.isNotEmpty() ||
                stepLease.blocksOrdinary(aimRise)
            repeat(4) {
                if(viewportGate!==viewport) return@repeat
                val e = edits.poll()?.takeIf { it.generation==controlsGeneration }
                if(e==null) return@repeat
                val request=e.held
                var committedLumen:LumenOrigin?=null
                var placedCoord:Dig?=null
                val receipt=if(request!=null) {
                    val scope=holdScope()
                    when(val result=heldBuildWorker?.commit(scope,request) {
                        currentHoldScope(scope) && !encounter.isExhausted
                    }) {
                        is HeldBuildWorker.Commit.Checked-> {
                            if(result.receipt===PlacementResult.Placed) {
                                result.target?.let { placedCoord=Dig(it.x,it.y) }
                                if(e.material==Tile.LUMEN && placedCoord!=null) {
                                    committedLumen=g.lumenOriginAt(placedCoord!!.x,placedCoord!!.y)
                                }
                            }
                            result.receipt
                        }
                        else-> {
                            post { if(currentHoldScope(scope)) holdFeedback("Held target changed. Nothing placed.") }
                            null
                        }
                    }
                } else {
                    val current=e.modeRevision==buildModeRevision && mode==e.material
                    val tile=if(current && !encounter.isExhausted) e.aim?.let { targeted(it,g.x,g.y,false,g::tile) } else null
                    tile?.let {
                        placedCoord=it
                        val result=g.placeWithResult(it.x,it.y,e.material)
                        if(result===PlacementResult.Placed && e.material==Tile.LUMEN) {
                            committedLumen=g.lumenOriginAt(it.x,it.y)
                        }
                        result
                    }
                }
                if(receipt!=null) {
                    if(receipt===PlacementResult.Placed) {
                        changed=true
                        placedCoord?.let { pos ->
                            lastWork=WorkStroke.place(nativeWorldSessionId,e.generation,e.modeRevision,
                                g.clockTicks,g.x,g.y,pos.x,pos.y)
                        }
                        if(committedLumen==LumenOrigin.INSTALLED_LAMP) placedLampThisVisit=true
                        // Native edit already committed atomically inside editAuthorizer before mutation.
                    }
                    ChimeSynthesis.placementCue(e.material,receipt,committedLumen)?.let { cue -> post { if(receipt!==PlacementResult.Placed || !isNativeAudioActive()) chime(cue); tactile() } }
                    if(canShowBuildCommit(e)) {
                        val label=when(receipt) {
                            PlacementResult.Placed -> BuildCommitText.accepted(e.material,committedLumen)
                            is PlacementResult.Rejected -> BuildCommitText.refused(e.material,receipt.status)
                        }
                        if(label!=null) {
                            val tick=g.clockTicks
                            val expiresAt=if(tick>Long.MAX_VALUE-120L) Long.MAX_VALUE else tick+120L
                            buildCommitNotice=BuildCommitNotice(e,label,receipt,tick,expiresAt)
                        }
                    }
                }
            }
            val craft=synchronized(craftGate) {
                if(!active || viewportGate!==viewport || menuGate!==gate || gate.open) null else recipes.removeFirstOrNull()?.let { request ->
                    val outcome=if(encounter.isExhausted) null else g.craftWithResult(request.plan,request.amount)
                    val formula=if(outcome is CraftResult.Crafted) BackpackCatalog.read(g).formula(request.plan.key) else null
                    workshopReceipt(request.plan,outcome,formula).also { workerWorkshopReceipt=it }
                }
            }
            craft?.let { receipt -> post {
                if(active) {
                    announceForAccessibility(receipt.announcement)
                    Toast.makeText(context,receipt.announcement,Toast.LENGTH_SHORT).show()
                    if(receipt.crafted) { if(!isNativeAudioActive()) chime(GlassCue.CRAFT); tactile() }
                }
            } }
            if(viewportGate!==viewport) { time=0L; break }
            val held = walk.get()
            val tap = nudge.getAndSet(0)
            if(!gesture.mineRequested)weaponLatched=false
            val digital=if(held!=0) held else tap
            val axis=if(gesture.moveAxis!=0.0) gesture.moveAxis else digital.toDouble()
            val currentGeneration=controlsGeneration
            if(observedControls!=currentGeneration) {
                autoHop.reset()
                externalDown.reset()
                observedControls=currentGeneration
            }
            val directJump=jump.getAndSet(0)!=0
            val manual=gamepadJump.take() || directJump
            val silkGrip=latest?.road?.takeIf { it.session==nativeWorldSessionId }?.velvet?.silk==true
            val upward=verticalGrip.take(g.isGrounded,controlProfile.stickJump,silkGrip)
            val padLower=BuildConfig.NIGHTFALL &&
                externalDown.sample(hardware,controlProfile,manual || upward || mobile.moveHeld)
            val lower=BuildConfig.NIGHTFALL && !manual && !upward &&
                (verticalGrip.descending(controlProfile) || padLower)
            usedTool=usedTool || (gesture.aimActive && gesture.mineRequested && mode==Tile.AIR)
            // An assisted step must never spend a voluntary Maul vault.
            val hop=if(manual || upward || lower || !controlProfile.autoHop) { autoHop.reset(); false }
                else autoHop.request(g,axis,usedTool)
            // Only pay for the extra read if a hop would actually fire.
            // Several simulation ticks can elapse between displayed frames.
            val assisted=hop && !(g.nativeAuthority!=null &&
                nativeWorldRuntime?.waterRoad(nativeWorldSessionId,96,0,RootsPanel.QUERY,rootsScratch)==0 &&
                Bellvault.reserved(rootsScratch))
            val groundedBefore=g.isGrounded
            val oldX=g.x; val oldY=g.y
            val incomingVelocity=g.verticalVelocity
            val wantJump=manual||upward||assisted
            val na=g.nativeAuthority
            // Drain once before the ordinary authoritative step. Guard and
            // deliberate drop-through have priority. Rejected moves do not
            // play feedback, touch aim, or become a later buffered dodge.
            floorContact=false
            var launchedDodge=false
            val evade=evadeRequest.getAndSet(null)
            val guardPressed=guard.getAndSet(0)!=0
            val shown=latest
            val early=tapUse?.window
            val shownRecovery=shown?.leviathan?.recovery ?: 0
            val beforeStep=if(early!=null && shown!=null) {
                early.recoveryBeforeStep(g.clockTicks,shown.clockTicks,shownRecovery) {
                    leviathanReader.read(nativeWorldRuntime,nativeWorldSessionId,shown.road)?.recovery ?: 0
                }
            } else shownRecovery
            if(na!=null) {
                // This tick sweeps incoming bolts. Raise the shield before that
                // sweep, and keep the same edge for Bell and legacy encounters.
                if(guardPressed && !encounter.isExhausted && rustBellSite==null && allowSave &&
                    active && viewportGate===viewport && menuGate===gate && !gate.open) {
                    val patrol=shown?.road?.takeIf { !it.duel && it.expedition && it.session==nativeWorldSessionId }
                    if(patrol?.wild!=null && (fieldArmed || shown?.leviathan!=null) && patrol.verb!=11 &&
                        fieldCommand(patrol.session,262,0)) {
                        post { chime(GlassCue.GUARD); tactile() }
                    }
                }
                if(evade!=null && !lower && !guardPressed && allowSave && rustBellSite==null &&
                    !encounter.isExhausted && viewportGate===viewport && menuGate===gate && !gate.open &&
                    evade.valid(g.clockTicks,nativeWorldSessionId,controlsGeneration,buildModeRevision) &&
                    evadeDisplay()==EvadeState.READY && fieldCommand(evade.press.session,267,evade.direction)) {
                    launchedDodge=true
                    changed=true
                    post {
                        if(gameplayAllowed && evade.press.matches(nativeWorldSessionId,controlsGeneration,buildModeRevision)){
                            tactile()
                            chime(GlassCue.STEP)
                        }
                    }
                }
                if(lower && nativeWorldSessionId>0L) {
                    nativeWorldRuntime?.waterRoad(nativeWorldSessionId,g.clockTicks.toInt(),264,1,roadBuffer)
                }
                val flags=na.stepTick(axis,wantJump,worldPoseBuf,worldMetaBuf)
                if(flags>=0) {
                    // Bit 0 includes a support probe. Bit 2 records actual
                    // swept contact, the only point at which a boot can plant.
                    floorContact=(flags and 4)!=0
                    g.applyAuthoritativeMotion(worldPoseBuf[0],worldPoseBuf[1],worldPoseBuf[2],(flags and 2)!=0,(flags and 1)!=0,worldMetaBuf[0],worldMetaBuf[1])
                }
            } else {
                val mask5x5=g.localSolidMask5x5()
                val bodyFlags=onNativeStepBody(g.x,g.y,g.verticalVelocity,g.isJumpHeld,axis,wantJump,mask5x5,bodyStateBuf)
                if(bodyFlags>=0) {
                    g.applyAuthoritativeMotion(bodyStateBuf[0],bodyStateBuf[1],bodyStateBuf[2],(bodyFlags and 2)!=0,(bodyFlags and 1)!=0)
                }
            }
            when {
                !groundedBefore && silkGrip && (manual || upward) && incomingVelocity<0.0 &&
                    g.verticalVelocity< -.33 && g.y<oldY -> post {
                    if(active && hasWindowFocus() && viewportPlaying && !menuGate.open &&
                        wildlifeLifecycle==motionLifecycle) {
                        tactile()
                        if(isNativeAudioActive()) onNativeSound(EidolithNativeRuntime.SOUND_ECHO,5,.48f,0f,-1.5f)
                        else chime(GlassCue.ECHO)
                    }
                }
                groundedBefore && !g.isGrounded && g.y<oldY -> post {
                    if(manual || upward)tactile()
                    if(isNativeAudioActive()) onNativeSound(EidolithNativeRuntime.SOUND_JUMP,6,0.65f,0f,0f)
                    else chime(GlassCue.JUMP)
                }
                !groundedBefore && g.isGrounded -> post {
                    if(active && hasWindowFocus() && wildlifeLifecycle==motionLifecycle && viewportPlaying &&
                        viewportGate===viewport && menuGate===gate && !gate.open) {
                        landingChime(incomingVelocity)
                    }
                }
                g.isGrounded && g.x!=oldX && g.clockTicks-lastFootstep>=12 -> {
                    val stepCue=FootstepAudio.cue(g)
                    lastFootstep=g.clockTicks
                    if(stepCue!=null) post {
                        if(active && hasWindowFocus() && wildlifeLifecycle==motionLifecycle && viewportPlaying &&
                            viewportGate===viewport && menuGate===gate && !gate.open) {
                            if(isNativeAudioActive()) onNativeSound(NightSound.tread(stepCue),3,0.45f,0f,0f)
                            else chime(stepCue)
                        }
                    }
                }
            }
            strideBefore=strideAfter
            // The simulation owns stride distance even with Android animators
            // disabled. Suppress flourishes at presentation, never clear feet.
            strideAfter=surveyorStride.observe(g,false)
            val walking=!launchedDodge &&
                (shown?.leviathan?.evadeDirection ?: 0)==0 && !lower && !wantJump
            heroPivot.face(g.x-oldX)
            highstep.observe(g.clockTicks,g.x,g.y,floorContact,walking)
            downstep.observe(g.clockTicks,g.x,g.y,floorContact,g.isGrounded,walking && na!=null)
            sailstep.observe(g.clockTicks,g.x,g.y,floorContact,g.isGrounded,
                na!=null && !launchedDodge && !lower &&
                (shown?.leviathan?.evadeDirection ?: 0)==0)
            heroPivot.observe(g.clockTicks,g.x,g.y,g.isGrounded,walking && highstep.frame<0)
            surveyorFlight.observe(g)
            heroReport.landing.observe(g.clockTicks,surveyorFlight.pose,surveyorFlight.landingAge,
                g.x==oldX && !launchedDodge && !lower && g.isGrounded)
            if(lastWildlife==Long.MIN_VALUE || g.clockTicks-lastWildlife>=wildlifeSampleTicks || changed) {
                refreshWildlife(g)
            }
            trailRequests.poll()?.let { id ->
                val label=if(id==0) trailmarks.place(g)?.let { "Trailmark ${it.id} placed" }
                    ?: "Find solid footing or remove a trailmark first"
                  else if(trailmarks.remove(id)) "Trailmark $id removed" else "Trailmark already gone"
                trailSnapshot=trailmarks.list()
                post { announceForAccessibility(label); Toast.makeText(context,label,Toast.LENGTH_SHORT).show() }
            }
            if(twoLights.samplePosition(g)) {
                val report=if(twoLights.complete) TwoLightsChallenge.COMPLETE else "Chime Arch witnessed."
                post {
                    chime(GlassCue.ARCH)
                    announceForAccessibility(report)
                    Toast.makeText(context,report,Toast.LENGTH_SHORT).show()
                }
            }
            if(guardPressed && !encounter.isExhausted && rustBellSite==null && allowSave) {
                latest?.road?.takeIf { it.verb==11 && it.session==nativeWorldSessionId }?.let {
                    nativeWorldRuntime?.waterRoad(it.session,it.revision,11,0,roadBuffer)
                }
            }
            val nrtBell = nativeWorldRuntime?.takeIf { it.isActive }
            val before = if (nrtBell != null) rustBellView else bellBelow.view
            val bellWasActive = if (nrtBell != null) rustBellSite != null else bellBelow.active
            val bell = if (bellWasActive) {
                if (nrtBell != null) {
                    val stateOrd = nrtBell.worldBellTick(guardPressed, bellViewBuf)
                    val state = BellState.entries.getOrElse(stateOrd) { BellState.RETREATED }
                    val site = if (bellViewBuf[5] != 0L) rustBellSite else null
                    if (site == null || state == BellState.DORMANT || state == BellState.QUIET || state == BellState.RETREATED) {
                        rustBellSite = null
                    }
                    val view = BellView(state, site ?: rustBellSite, bellViewBuf[1].toInt(), bellViewBuf[2].toInt(), bellViewBuf[3], bellViewBuf[4] != 0L)
                    rustBellView = view
                    view
                } else {
                    bellBelow.tick(g, guardPressed)
                }
            } else before
            if(bellWasActive && bell.state!=before.state) {
                when(bell.state) {
                    BellState.STAGGERED -> post { chime(GlassCue.GUARD); echoTone(2); tactile(); announceForAccessibility("Bell resonance reflected") }
                    BellState.QUIET -> {
                        bellNoticeUntil=if(g.clockTicks>Long.MAX_VALUE-180) Long.MAX_VALUE else g.clockTicks+180
                        post { chime(GlassCue.ARCH); tactile(); announceForAccessibility("The Bell Below is quiet. Trial complete.") }
                    }
                    BellState.DORMANT, BellState.RETREATED ->
                        bellNoticeUntil=if(g.clockTicks>Long.MAX_VALUE-180) Long.MAX_VALUE else g.clockTicks+180
                    else -> Unit
                }
            }
            if(bellWasActive && bell.guardWindow && !before.guardWindow)
                post { echoTone(0); tactile(); announceForAccessibility("Bell Below: Guard now") }
            val rawEvent=if(bellWasActive || latest?.road?.fighting==true) EncounterEvent.NONE
                else encounter.step(g,animals,guardPressed)
            if(rawEvent==EncounterEvent.TELEGRAPH) {
                // Warning x/y mark the player's target cell, not the creature. Capture the
                // matching real sighting on WorldLane; never read mutable world state in post.
                val offset=GlassbackAudio.telegraph(encounter.warning,animals,g.x,g.y)
                if(offset!=null) post {
                    if(active && viewportGate===viewport && menuGate===gate && !gate.open)
                        spatialChime(GlassCue.CREATURE,offset.dx,offset.dy)
                }
            } else if(rawEvent!=EncounterEvent.NONE) post { chime(when(rawEvent) {
                EncounterEvent.STAGGER -> GlassCue.GUARD
                EncounterEvent.HIT -> GlassCue.HIT
                EncounterEvent.EXHAUSTED -> GlassCue.DEFEAT
                else -> GlassCue.STEP
            }) }
            if(rawEvent!=EncounterEvent.NONE) { reaction=rawEvent; reactionUntil=g.clockTicks+100 }
            if(rawEvent==EncounterEvent.COVERED) {
                witnessedCover=MechanicsJournal.afterEncounter(rawEvent)
                post {
                    if(active && viewportGate===viewport && menuGate===gate && !gate.open)
                        announceForAccessibility("Cover stopped the Glassback’s strike.")
                }
            }
            if(rawEvent==EncounterEvent.TELEGRAPH) post {
                if(active && viewportGate===viewport && menuGate===gate && !gate.open)
                    announceForAccessibility("Glassback warning. Dodge or take cover.")
            }
            if(g.clockTicks>=reactionUntil) reaction=EncounterEvent.NONE
            val treatedStep=stepLease.poll(g.clockTicks)?.let { request ->
                if(commitSwitchback(g,request)) changed=true
                true
            } ?:false
            val camp=campRequests.poll()?.takeIf { it.generation==controlsGeneration }
            if(camp?.action==CampAction.WISP) {
                val launched=synchronized(wispGate) {
                    val nrtWisp = nativeWorldRuntime?.takeIf { it.isActive }
                    val bellActiveNow = if (nrtWisp != null) rustBellSite != null else bellBelow.active
                    if(!active || !wispsAvailable || viewportGate!==viewport || gate.open || menuGate!==gate || !atPlayerCamera() ||
                        camp.generation!=controlsGeneration || camp.wispLease!=wispLease) null
                    else !encounter.isExhausted && !bellActiveNow &&
                        wisps.launch(g,camp.aim.aimX,camp.aim.aimY)
                }
                if(launched!=null) {
                    if(launched) changed=true
                    post {
                        val stillCurrent=synchronized(wispGate) {
                            active && viewportGate===viewport && !menuGate.open && menuGate===gate &&
                                controlsGeneration==camp.generation && wispLease==camp.wispLease
                        }
                        if(stillCurrent) {
                            val label=if(launched) "Lumen Wisp cast"
                                else "A Wisp needs a carried Lumen, clear air, and a free wisp slot."
                            announceForAccessibility(label)
                            if(launched) { chime(GlassCue.LUMEN); tactile() }
                            else Toast.makeText(context,label,Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            } else camp?.let { request ->
                val target=targeted(request.aim,g.x,g.y,request.action!=CampAction.BUILD,g::tile)
                val result=if(request.action==CampAction.BELL) {
                    val horizontal=abs(request.aim.aimX)>=abs(request.aim.aimY)
                    val toward=if(request.aim.aimX>0.0) 1 else -1
                    val nearbyEnemy=animals.any { it.species==Species.GLASSBACK &&
                        hypot(g.x-it.x-.5,g.y-it.ground+.5)<=7.0 }
                    val win = if(accessibility?.isTouchExplorationEnabled==true) 32 else 20
                    val site = target?.let { BellSite(it.x-toward, it.y, it.x) }
                    val nrtBell = nativeWorldRuntime?.takeIf { it.isActive }
                    val begun = target!=null && site!=null && horizontal && !nearbyEnemy && !encounter.isExhausted &&
                        encounter.warning==null && (if (nrtBell != null) {
                            if (nrtBell.worldBellBegin(site.x, site.y, site.lampX, win)) {
                                rustBellSite = site
                                rustBellView = BellView(BellState.TELLS, site, 3, 3, 42L, false)
                                true
                            } else false
                        } else {
                            bellBelow.begin(g, site, win)
                        })
                    if(begun) {
                        post { echoTone(0) }
                        "The Bell Below awakens. Guard at the bright warning, dodge, or shelter behind stone."
                    } else "A nearby player-placed lamp, clear air, and a safe area are required."
                } else if(request.action==CampAction.PROSPECT) {
                    val sideways=abs(request.aim.aimX)>=abs(request.aim.aimY)
                    val dx=if(sideways) if(request.aim.aimX>0) 1 else -1 else 0
                    val dy=if(sideways) 0 else if(request.aim.aimY>0) 1 else -1
                    val signal=if(target!=null && !encounter.isExhausted) g.prospectSeam(target.x,target.y,dx,dy) else null
                    if(signal!=null && target!=null) {
                        seamFace=target
                        seamOre=signal
                        seamUntil=if(g.clockTicks>Long.MAX_VALUE-120) Long.MAX_VALUE else g.clockTicks+120
                        val tone=if(dx<0 || dy<0) 1 else 2
                        post { echoTone(tone); tactile() }
                        "Lumen answers one tile behind the face."
                    } else if(!g.ownsMossboundPick) "Fault Listening needs the Mossbound Pick."
                    else "No reply here. Examine an adjacent deep stone face."
                } else if(request.action==CampAction.PILOT) {
                    val horizontal=abs(request.aim.aimX)>=abs(request.aim.aimY)
                    val direction=if(request.aim.aimX>0.0) 1 else -1
                    if(target!=null && horizontal && !encounter.isExhausted && g.pilotCut(target.x,target.y,direction)) {
                        changed=true; post { if(!isNativeAudioActive()) chime(GlassCue.STONE); tactile() }
                        "Pilot Cut opened two stone tiles."
                    } else "Pilot Cut needs the pick, one moss, and two reachable supported stones below open headroom."
                } else if(request.action==CampAction.BUILD) {
                    when {
                        encounter.isExhausted -> "Too exhausted to build a camp."
                        target==null -> "Aim at the left tile of a two-tile camp site."
                        else -> when(g.campBuildCheck(target.x,target.y)) {
                            CampBuildStatus.READY -> if(g.buildCamp(target.x,target.y)) {
                                changed=true; post { if(!isNativeAudioActive()) chime(GlassCue.PLACE); tactile() }; "Trail camp built"
                            } else "Camp could not be built. Nothing spent."
                            CampBuildStatus.OUT_OF_REACH -> "Move closer to both camp tiles."
                            CampBuildStatus.NEEDS_MATERIALS -> "A camp needs 1 Moss and 1 Stone."
                            CampBuildStatus.OCCUPIED -> "Both camp tiles must be empty."
                            CampBuildStatus.EXCAVATED -> "Use naturally open tiles. Dug-out spaces don’t count for camps."
                            CampBuildStatus.UNSUPPORTED -> "Both camp tiles need solid footing."
                            CampBuildStatus.BODY_OVERLAP -> "Step clear of the camp tiles before building."
                            CampBuildStatus.EDIT_LIMIT -> "Terrain journal full. A camp needs two available edits."
                        }
                    }
                } else {
                    val anchor=if(target!=null && g.isCamp(target.x,target.y)) target.x else (target?.x ?: 0)-1
                    val local=if(target!=null) wildlifeSnapshot.read(g) else emptyList()
                    if(target!=null && encounter.canPauseAtCamp(g,anchor,target.y,local)) {
                        val recovered=encounter.restAtCamp(g,anchor,target.y,local)
                        if(weatheredInPage==null) {
                            val restX=floor(g.x).toInt()
                            val restY=floor(g.y).toInt()
                            val restWeather=g.weatherAt(restX)
                            shelterSurvey.record(g,restX,restY,restWeather,
                                restWeather==Weather.RAIN && rainShelter.sheltered(g,restX,restY))
                            if(weatheredIn.recordAcceptedRest(g,anchor,target.y,shelterSurvey))
                                weatheredInPage=weatheredIn.page
                        }
                        if(recovered) { reaction=EncounterEvent.RECOVERED; reactionUntil=g.clockTicks+100 }
                        val observed=twoLights.recordCampRest(g,anchor,target.y)
                        val changedJourney=lightKept.recordAcceptedRest(g,anchor,target.y)
                        publishLightKept()
                        val home=changedJourney && lightKept.phase==LightKept.Phase.COMPLETE
                        if(home) post { if(active) { chime(GlassCue.HOME_TONE); tactile() } }
                        when {
                            home -> "Light Kept recorded in the Field Journal."
                            observed && twoLights.complete -> TwoLightsChallenge.COMPLETE
                            observed -> "Lantern Perch witnessed."
                            recovered -> "Restored your resolve."
                            else -> "Resting safely. Resolve is already full."
                        }
                    } else "Rest needs a nearby camp, safe footing and no immediate danger"
                }
                val fieldFeedbackOnly=request.action==CampAction.BELL && bellBelow.active
                post {
                    announceForAccessibility(result)
                    if(!fieldFeedbackOnly) Toast.makeText(context,result,Toast.LENGTH_SHORT).show()
                }
            }
            if(echoRequest.getAndSet(0)!=0 && !encounter.isExhausted) {
                val result=echo.pulse(g)
                if(result!=null) {
                    echoMark=result
                    echoUntil=if(g.clockTicks>Long.MAX_VALUE-180) Long.MAX_VALUE else g.clockTicks+180
                }
                post {
                    val label=if(result==null) "Echo needs one lumen and a nearby exposed vein"
                        else "Echo found natural lumen ${result.airDistance} connected air steps away"
                    announceForAccessibility(label); Toast.makeText(context,label,Toast.LENGTH_SHORT).show()
                    if(result!=null) { echoTone(result.toneIndex); tactile() }
                }
            }
            echoMark?.let { mark ->
                if(g.clockTicks>=echoUntil || !echo.stillThere(g,mark))
                    echoMark=null
            }
            // Keep hunt actions on their displayed phase. The engine checks
            // timing, target, reach and line of sight against the live fight.
            val duel=latest?.road?.takeIf { it.session==nativeWorldSessionId && it.duel }?.wild
            // Held aim must not spend an arrow and cancel the player's flight.
            // A deliberate new tap can still override it.
            val flight=latest?.road?.scenery?.castWord ?: 0
            val travelling=flight and 15!=0 && (flight ushr 12 and 15)==0
            val patrol=latest?.road?.takeIf {
                fieldArmed && it.expedition && !it.duel && it.roots?.dead==false &&
                    it.session==nativeWorldSessionId && rustBellSite==null
            }?.wild
            val fight=duel?.takeIf { it[14] in 1..3 } ?: patrol
            val lockValid=!gesture.locked || if(duel!=null)aimedPatrol==null else
                aimedPatrol?.admits(cursor.patrol,g.clockTicks)==true && latest?.rasterEpoch==g.terrainEpoch
            val stroke=if(tapUse!=null)tapUse.press else heldStroke
            val allowed=stroke?.allows(tapUse!=null,controlProfile.autoSwing)
                ?: (tapUse!=null || controlProfile.autoSwing || !weaponLatched)
            val recovery=if(patrol!=null) beforeStep else 0
            if(lockValid && !groveGrip.blocks && fight!=null && allowed &&
                (early==null || patrol!=null && early.valid(g.clockTicks,nativeWorldSessionId,fieldStrikes,g.terrainEpoch)) &&
                (tapUse!=null || !travelling && (g.clockTicks%3==0L || recovery==1)) &&
                camp==null && !treatedStep && armedCamp==null && !stepLease.blocksOrdinary(aimRise) &&
                gesture.aimActive && gesture.mineRequested && mode==Tile.AIR && atPlayerCamera() &&
                active && viewportGate===viewport && menuGate===gate && !gate.open &&
                mineInputGeneration==controlsGeneration && mineModeRevision==buildModeRevision) {
                val dx=(gesture.aimX*100).roundToInt()
                val dy=(gesture.aimY*100).roundToInt()
                val vector=(dx shl 16) or (dy and 65535)
                // The attack may be assisted, but a lift needs a fresh direction.
                // Holding a previously fired stroke cannot spend the next jump.
                val explicit=tapUse?.confirmedPoint==true || stroke?.freshDirection()==true ||
                    (stroke==null && tapUse==null && !weaponLatched && hardware.aiming && (hardwareUse || buttonUse))
                val primary=Sunshot.primary(dx,dy,explicit,gesture.locked,
                    early?.currentDirection(g.clockTicks) ?: true,
                    latest?.road?.scenery?.worn ?: 0)
                if(early!=null && early.waitForRecovery(g.clockTicks,recovery)) {
                    // One pending direction only. New touches always win.
                    attackTap.compareAndSet(null,tapUse)
                } else if(if(patrol!=null) recovery<=1 && fieldCommand(nativeWorldSessionId,primary,vector)
                    else nativeWorldRuntime?.waterRoad(nativeWorldSessionId,fight[10],258,vector,roadBuffer)==1) {
                    if(patrol!=null)fieldStrikes++
                    stroke?.accepted()
                    // Refresh the existing save path for successful ranged spends only.
                    val gear=latest?.road?.scenery?.worn ?: 0
                    if(patrol!=null && (gear.hasKit(2) || gear.hasKit(23) || gear.hasKit(26)) &&
                        (gear.hasKit(3) || gear.hasKit(4) || gear.hasKit(5)))save()
                    weaponLatched=true
                    val sound=NightSound.accepted(88,latest?.road?.scenery?.worn ?: 0)
                    post {
                        if(sound!=null && isNativeAudioActive()) onNativeSound(sound,7,.72f,0f,0f)
                        else chime(GlassCue.HIT)
                    }
                }
            }
            val aim=if(!groveGrip.blocks && duel==null && !fieldArmed && camp==null && !treatedStep && armedCamp==null && !stepLease.blocksOrdinary(aimRise) &&
                atPlayerCamera() && gesture.aimActive && gesture.mineRequested && mode==Tile.AIR) targeted(gesture,g.x,g.y,true,g::tile,cursor.miningPath) else null
            if(aim==null || encounter.isExhausted) { g.cancelMining(); mineNotice=null; mineFocus=null }
            else {
                val was=g.tile(aim.x,aim.y)
                val pan=was==Tile.EARTH && latest?.road?.chandelier?.sealAt(aim.x,aim.y)==true
                val supported=g.isGrounded
                val mossBefore=g.count(Tile.MOSS)
                val outcome=mineralFeedback.work(g,was,aim.x,aim.y,mineInputGeneration,mineModeRevision,pan)
                if(outcome==MineResult.MINED || outcome==MineResult.WORKING)
                    lastWork=WorkStroke.pick(lastWork,nativeWorldSessionId,mineInputGeneration,mineModeRevision,
                        g.clockTicks,g.x,aim.x,aim.y,outcome==MineResult.MINED,g.ownsMossboundPick,g.y,supported)
                mineNotice=when(outcome) {
                    MineResult.EDIT_LIMIT -> "Terrain journal full. Remove a placed block or restore a mined tile."
                    MineResult.VEIN_LIMIT -> MineralFeedback.VEIN_LIMIT_HINT
                    MineResult.STOCK_LIMIT -> mineralFeedback.note?.visual ?: if(was==Tile.STONE &&
                        g.count(was)<Sandbox.MAX_EDITS)"Mineral stack full / Free space" else capacityNotice.read(g,was)
                    MineResult.INSUFFICIENT_TOOL -> mineralFeedback.note?.visual ?: "Metal seam / Check Workshop tools"
                    else -> null
                }
                mineFocus=if(mineNotice!=null && mineInputGeneration==controlsGeneration &&
                    mineModeRevision==buildModeRevision && menuGate===gate && !gate.open &&
                    mode==Tile.AIR && armedCamp==null && camp==null && !stepLease.blocksOrdinary(aimRise) && atPlayerCamera())
                    MiningRefusalFocus.update(mineFocus,outcome,mineNotice,mineInputGeneration,mineModeRevision,
                        gesture.aimX,gesture.aimY,aimStrength(gesture)) else null
                if(outcome==MineResult.MINED) {
                    mineReceipt=MiningReceipt.read(was,outcome,g.clockTicks,mineInputGeneration,mineModeRevision,
                        g.count(Tile.MOSS)-mossBefore)
                    miningChips=MiningChipBurst.read(aim.x,aim.y,was,outcome,g.clockTicks,
                        mineInputGeneration,mineModeRevision)
                    changed=true
                    // The successful Rust transaction owns the material impact.
                    post {
                        tactile()
                        if(!isNativeAudioActive()) chime(miningCue(was))
                    }
                } else if(outcome==MineResult.WORKING && g.clockTicks%12==0L) {
                    val dx=(aim.x-g.x).toFloat(); val dy=(aim.y-g.y).toFloat()
                    post {
                        if(isNativeAudioActive()) onNativeSound(EidolithNativeRuntime.SOUND_MINING_IMPACT,5,0.55f,dx,dy)
                        else chime(miningCue(was))
                    }
                }
            }
            if(wispsAvailable) wisps.step(g)
            lightKept.observeTravel(g)
            publishLightKept()
            val scoreX=floor(g.x).toInt()
            val scoreY=floor(g.y).toInt()
            val weatherHere=g.weatherAt(scoreX)
            val sheltered=weatherHere==Weather.RAIN && rainShelter.sheltered(g,scoreX,scoreY)
            shelterSurvey.record(g,scoreX,scoreY,weatherHere,sheltered)
            val proposedScore=Moonwake.atColumn(g.dayPhase,weatherHere,scoreX,sheltered)
            val admittedScore=rainScoreStability.observe(g.clockTicks,proposedScore)
            lastAdmittedScore=admittedScore
            if(switchbackJournal.observe(g)) {
                switchbackPage=SwitchbackJournal.PAGE
                post {
                    if(active && viewportGate===viewport && menuGate===gate && !gate.open && atPlayerCamera()) {
                        chime(GlassCue.WAY_YOU_MADE)
                        announceForAccessibility("Journal: ${SwitchbackJournal.PAGE.title}")
                    }
                }
            }
            vitrialRoad.observe(g,proposedScore,admittedScore)
            val roadPage=vitrialRoad.page
            if(vitrialRoadPage!==roadPage) vitrialRoadPage=roadPage
            time += PERIOD
        }
        if(BuildConfig.DEBUG && !gate.open && resumePending && g.clockTicks>tickBefore) {
            resumeFrom=tickBefore; resumedThrough=g.clockTicks; resumePending=false
        }
        if(BuildConfig.DEBUG) {
            MenuClockProbe.publish(g.clockTicks,gate.revision,gate.open,resumeFrom,resumedThrough)
            if(viewportGate===viewport) ViewportClockProbe.publish(g.clockTicks,viewport.revision,true,gate.open)
        }
        if(active && !gate.open && BuildConfig.NIGHTFALL)
            aion.update(nativeWorldRuntime,nativeWorldSessionId,g.clockTicks,
                (context as? MainActivity)?.liveDisplayHz ?: 60,quality.rawStatus,
                terrainRoom.maySurvey(android.os.SystemClock.uptimeMillis()))
        // Classic cypresses can extend 3.5 tiles past their trunk. The
        // renderer also reads the adjacent slope, so keep six columns on
        // either side. Continental already owns the longer GroveWindow.
        val visible = area
        val a = if(g.nativeContinental) visible else visible.copy(cols=visible.cols+8)
        val camera=look
        val left = floor(g.x+camera.x).toInt() - a.cols/2
        val top = floor(g.y+camera.y).toInt() - a.rows/2
        val previous = latest
        val rasterEpoch=g.terrainEpoch
        // World identity is fixed for this Field; stock/sound/weather are not terrain.
        val reusable=previous?.takeIf {
            fieldRasterReusable(it.rasterEpoch,rasterEpoch,it.area==a && it.left==left && it.top==top)
        }
        var geology=reusable?.geology
        val raster=reusable?.cells ?: if(g.nativeContinental) {
            val n=a.cols*a.rows
            if(continentalRasterScratch.size<2*n) continentalRasterScratch=ByteArray(2*n)
            if(nativeWorldRuntime?.worldSampleViewport(left,top,a.cols,a.rows,continentalRasterScratch,geological=true)!=n) return
            g.observeContinentalField(left,top,a.cols,a.rows,continentalRasterScratch)
            // A published frame may outlive the next query. Never share scratch.
            var tagged=false
            val tiles=IntArray(n) { i ->
                val packed=continentalRasterScratch[i].toInt() and 255
                if(packed>=8 || continentalRasterScratch[n+i].toInt()!=0) tagged=true
                packed and 7
            }
            if(tagged) geology=continentalRasterScratch.copyOf(2*n)
            tiles
        } else IntArray(a.cols*a.rows) { i -> g.tile(left+i%a.cols,top+i/a.cols).ordinal }
        // Capture Classic on the world lane. A display callback can be a
        // tick behind and must never resample a newer edit or wait for Rust.
        val classicOverride=if(reusable!=null) reusable.classicOverride
        else if(!g.nativeContinental && nativeWorldSessionId>0L && nativeWorldRuntime?.isActive==true) {
            val n=raster.size
            if(classicTileScratch.size<n) classicTileScratch=ByteArray(n)
            val sampled=nativeWorldRuntime.worldSampleViewport(left,top,a.cols,a.rows,classicTileScratch)
            FieldTerrain.classicOverride(raster,classicTileScratch,sampled)
        } else null
        val terrainRaster=reusable?.terrainRaster ?: FrameTerrainRaster(g,rasterEpoch,left,top,a.cols,a.rows,raster)
        if (savedAt == 0L) savedAt = now
        if (now - savedAt >= 15_000_000_000L) { save(); savedAt = now }
        if (lastWildlife == Long.MIN_VALUE || g.clockTicks-lastWildlife>=wildlifeSampleTicks || changed) {
            refreshWildlife(g)
        }
        if(animalMotionEpoch!=rasterEpoch) {
            // Passive regrowth can change the raster without the explicit edit flag.
            animalMotion=mosskipperMotion.clear()
            animalMotionEpoch=rasterEpoch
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
        seamFace?.let { face ->
            val ore=seamOre
            if(g.clockTicks>=seamUntil || g.tile(face.x,face.y)!=Tile.STONE || ore==null || g.tile(ore.x,ore.y)!=Tile.LUMEN) {
                seamFace=null; seamOre=null
            }
        }
        val rainWindow=previous?.rainWindow?.takeIf { it.matches(g,left,a.cols) } ?: RainWindow.sample(g,left,a.cols)
        val needsSky=rainWindow.any && (!controlProfile.reduceWeatherMotion || (rainWindow.mixed && quality.tier==CosmeticTier.FULL))
        val knownIndex=previous?.takeIf { it.cells===raster }?.index
        val rasterIndex=knownIndex?.takeIf { !needsSky || it.hasSkyEvidence } ?:
            if(needsSky) RasterIndex.build(raster,a.cols,a.rows,g,left,top)
            else RasterIndex.build(raster,a.cols,a.rows)
        val lit=caveLight.sampleWithRaster(g,left,top,a.cols,a.rows,terrainRaster,emitters=wisps.emitters())
        val oreAppearance=if(raster === previous?.cells && lit === previous.lights) previous.oreAppearance else {
            ByteArray(raster.size).also { appearance ->
                for (ore in 0 until rasterIndex.oreCount) {
                    val i=rasterIndex.oreIndex(ore)
                    appearance[i]=OreVisibility.appearance(g,lit,left+i%a.cols,top+i/a.cols)
                }
            }
        }
        val wetLampTiles=visibleRainLamps.read(g,raster,oreAppearance,rasterIndex,left,top,a.cols,
            (!BuildConfig.NIGHTFALL || aion.live.lamps) && quality.tier.wetLampAccent(controlProfile.reduceWeatherMotion,a.unit))
        val visibility=if(previous!=null && previous.cells===raster && previous.lights===lit) previous.visibility else
            PrismaVisibilityMask(BooleanArray(raster.size) { i -> lit.at(left+i%a.cols,top+i/a.cols)>0 })
        val sx=floor(g.x).toInt(); val sy=floor(g.y).toInt()
        if(surveyTerrain!=g.terrainEpoch || ((surveyX!=sx || surveyY!=sy) && g.clockTicks-surveyTick>=12)) {
            surveyLine=g.surveyLine(sx,sy)
            landmark=g.fieldLandmark(sx,sy)
            surveyX=sx; surveyY=sy; surveyTerrain=g.terrainEpoch; surveyTick=g.clockTicks
        }
        val aimed=resolvedControls()
        val selected=mode
        val previewGeneration=controlsGeneration
        val stepBusy=stepLease.blocksOrdinary(aimRise)
        val stepPreview=if(stepBusy && !menuGate.open && atPlayerCamera() && !encounter.isExhausted) {
            stepLease.forPreview()?.let { arm ->
                val scope=stepScope()
                aimedSwitchback(g,aimed)?.let { target ->
                    StepPreview(arm,scope,target,g.switchbackCheck(target.x,target.y,target.direction))
                }
            }
        } else null
        val campArm=campBuildArm
        val campFootprint=if(campArm!=null && armedCamp==CampAction.BUILD && !stepBusy &&
            !menuGate.open && atPlayerCamera() && !encounter.isExhausted) {
            val scope=stepScope()
            CampFootprintPreview.read(g,aimed,aimStrength(aimed),scope.controls)?.let {
                CampFramePreview(campArm,scope,it)
            }
        } else null
        val dig=if(!fieldArmed && latest?.road?.duel!=true && armedCamp==null && !stepBusy && aimed.aimActive && atPlayerCamera() &&
            (aimed.mineRequested || aimed.point!=null) && selected==Tile.AIR && !groveGrip.blocks && groveAim(latest,aimed)==null)
            targeted(aimed,g.x,g.y,true,g::tile,cursor.miningPath) else null
        val holdPreview=if(!stepBusy && controlProfile.holdBuildAim && !encounter.isExhausted) {
            val scope=holdScope()
            if(currentHoldScope(scope)) heldBuildWorker?.workerPreview(scope) else null
        } else null
        val building=if(holdPreview!=null) {
            val target=holdPreview.target
            val status=holdPreview.status
            if(target!=null && status!=null) BuildPreview(selected,Dig(target.x,target.y),status,previewGeneration) else null
        } else if(armedCamp==null && !stepBusy && aimed.aimActive && atPlayerCamera() && !menuGate.open &&
            !encounter.isExhausted && selected!=Tile.AIR)
            targeted(aimed,g.x,g.y,false,g::tile)?.let { cell ->
                BuildPreview(selected,cell,g.placementCheck(cell.x,cell.y,selected),previewGeneration)
            } else null
        val miningFraction=dig?.let { g.miningFractionAt(it.x,it.y) } ?: 0f
        val stock=Stock(g.count(Tile.EARTH),g.count(Tile.MOSS),g.count(Tile.STONE),g.count(Tile.LUMEN),g.ownsMossboundPick)
        val receipt=workerWorkshopReceipt
        if(stock!=publishedStock || receipt!==publishedWorkshopReceipt) {
            publishedStock=stock
            publishedWorkshopReceipt=receipt
            post {
                workshopObservation=receipt
                inventoryChanged(stock)
            }
        }
        val phase=g.dayPhase; val weather=g.weatherAt(sx)
        if(phase !in .44.. .66) {
            if(moths.isNotEmpty()) moths=emptyList()
        } else if(mothTerrain!=g.terrainEpoch || g.clockTicks-mothTick>=4L) {
            moths=MirrorMoths.nearby(g)
            mothTick=g.clockTicks; mothTerrain=g.terrainEpoch
        }
        val biome=RegionClimate.at(sx)
        val underground=g.y>g.groundElevation(sx)+5
        val admittedCue=lastAdmittedScore
        val mood=AudioEnvironment.from(phase,weather,underground,admittedCue,biome)
        if(mood!=lastEnvironment || biome!=lastAudioBiome) {
            lastEnvironment=mood; lastAudioBiome=biome; post { score(phase,weather,underground,biome,admittedCue) }
        }
        val commit=buildCommitNotice
        if(commit!=null && (!canShowBuildCommit(commit.edit) || g.clockTicks>=commit.expiresAt))
            buildCommitNotice=null
        mineralFeedback.expire(g.clockTicks,controlsGeneration,buildModeRevision)
        if(mineReceipt?.label(g.clockTicks,controlsGeneration,buildModeRevision)==null)
            mineReceipt=null
        if(miningChips?.ageAt(g.clockTicks,controlsGeneration,buildModeRevision)==null)
            miningChips=null
        val nrtBellSnap = nativeWorldRuntime?.takeIf { it.isActive }
        val activeBellView = if (nrtBellSnap != null) rustBellView.takeIf { rustBellSite != null || g.clockTicks < bellNoticeUntil }
            else bellBelow.view.takeIf { bellBelow.active || g.clockTicks < bellNoticeUntil }
        val road=roadSnapshot(left,a.cols)
        // Only the game lane can sample grapple terrain. The UI will also
        // discard this result if the player changes bearing before presentation.
        val grapple=if(BuildConfig.NIGHTFALL && cursor.showHook && aimed.aimActive &&
            aimed.aimY<0.0 && !stepBusy && armedCamp==null && !gate.open &&
            !encounter.isExhausted && atPlayerCamera() && rustBellSite==null &&
            road?.scenery?.hooked==false && !road.duel) {
            val query=GrapplePreview.page(encodeAim(aimed.aimX,aimed.aimY))
            if(query!=0 && nativeWorldRuntime?.waterRoad(nativeWorldSessionId,query,0,RootsPanel.QUERY,rootsScratch)==0)
                GrapplePreview.read(query,rootsScratch,previewGeneration)
            else null
        }else null
        val wildScene=WildScene.read(nativeWorldRuntime,nativeWorldSessionId,road?.wild)
        val leviathan=if(BuildConfig.NIGHTFALL) leviathanReader.read(nativeWorldRuntime,nativeWorldSessionId,road) else null
        val fires=if(BuildConfig.NIGHTFALL && road?.expedition==true && road.session==nativeWorldSessionId)
            wayfireReader.sample(road.session,g.clockTicks,rasterEpoch,{ out ->
                nativeWorldRuntime?.waterRoad(road.session,Gatehouse.PAGE,0,RootsPanel.QUERY,out)==0
            }) { out ->
                nativeWorldRuntime?.waterRoad(road.session,WayfirePage.PAGE,0,RootsPanel.QUERY,out)==0
            } else null
        val vault=if(BuildConfig.NIGHTFALL && road?.expedition==true && road.session==nativeWorldSessionId &&
            !road.duel && !road.fighting && road.roots?.dead==false && rustBellSite==null)
            vaultReader.sample(road.session,g.clockTicks,rasterEpoch,sx,sy) { out ->
                nativeWorldRuntime?.waterRoad(road.session,VaultSign.PAGE,0,RootsPanel.QUERY,out)==0
            }?.takeIf { sign ->
                val mark=sign.art
                if(mark.stage==9)lit.at(mark.x,mark.y-1)>0 && lit.at(mark.x,mark.y-2)>0
                else lit.at(mark.x,mark.y-1)>0 || mark.stage!=1 && lit.at(mark.x,mark.y)>0
            } else null
        if(vault?.verb==VaultSign.TAKE && vault!==previous?.vault)post {
            if(active && latest?.vault===vault && !menuGate.open)announceForAccessibility(vault.hint)
        }
        if(fires?.receipt!=null &&
            (lastWayfireReceipt.first!=nativeWorldSessionId || lastWayfireReceipt.second!=fires.total)) {
            lastWayfireReceipt=nativeWorldSessionId to fires.total
            val sid=nativeWorldSessionId
            val ok=save()
            post { if(active && sid==nativeWorldSessionId) {
                if(ok) { chime(GlassCue.WAY_YOU_MADE); tactile() }
                announceForAccessibility(if(ok) fires.receipt else "Wayfire lit. Save not confirmed. Retry before leaving.")
            } }
        }
        val strata=strataWindow.sample(g,left,a.cols)
        // An unchanged immutable raster also carries the identical geology and
        // Classic sample. A new light field can uncover ore without a tile edit.
        val layers=if(reusable!=null && reusable.lights===lit && reusable.strata===strata) {
            layerReuses++
            reusable.layers
        } else {
            val start=android.os.SystemClock.elapsedRealtimeNanos()
            TerrainLayers.prepare(classicOverride ?: raster,oreAppearance,geology,
                left,top,a.cols,a.rows,lit,visibility,strata).also {
                val elapsed=android.os.SystemClock.elapsedRealtimeNanos()-start
                layerTimeNs+=elapsed
                layerPeakNs=max(layerPeakNs,elapsed)
                layerBuilds++
            }
        }
        val prior=latest
        // Any new action cancels the gesture. Interruptions do not defer
        // or replay it, even if the player returns to the same spot.
        lastHarvest=lastHarvest?.takeIf {
            val panel=road?.roots
            panel!=null && panel.page==1 && !panel.dead && !panel.riding && !panel.hooked &&
                !panel.crouched && panel.guarding==0 && panel.castWord==0 && !road.duel &&
                it.live(road.session,previewGeneration,buildModeRevision,g.terrainEpoch,g.clockTicks,g.x,g.y) &&
                lastWork==null && g.isGrounded && !gate.open &&
                prior?.wildlifeLifecycle==motionLifecycle && prior.wildlifeViewport==viewport.revision &&
                prior.wildlifeMenu==gate.revision && Tallow.quiet(aimed) && miningFraction<=0 &&
                (leviathan?.recovery ?: 0)==0 && (leviathan?.evadeDirection ?: 0)==0 &&
                it.spent(panel.forest)
        }
        val wick=if(road?.expedition==true && road.scenery!=null)Lastwick.next(
            prior?.lastwick,prior!=null && road.session==prior.road?.session &&
                prior.wildlifeLifecycle==motionLifecycle && prior.wildlifeViewport==viewport.revision &&
                prior.wildlifeMenu==gate.revision && !gate.open && !reduceAmbientMotion &&
                classicOverride==null && prior.classicOverride==null,
            prior?.road?.scenery?.dead,road.scenery.dead,returnedHome,
            Tallow.quiet(aimed) && (returnedHome || prior!=null && prior.x==g.x && prior.y==g.y) &&
                road.scenery.guarding==0 && road.scenery.castWord==0 && !road.scenery.crouched &&
                !road.scenery.riding && !road.scenery.hooked && miningFraction<=0f &&
                (leviathan?.recovery ?: 0)==0 && (leviathan?.evadeDirection ?: 0)==0,
            System.nanoTime()) else null
        val hurtAge=if(road?.expedition==true && prior!=null && road.session==prior.road?.session &&
            prior.wildlifeLifecycle==motionLifecycle && prior.wildlifeViewport==viewport.revision &&
            prior.wildlifeMenu==gate.revision && !gate.open)
            GuardMotion.age(prior.hurtAge,g.clockTicks-prior.clockTicks,
                prior.road?.scenery?.p?.getOrNull(7) ?: 0,road.scenery?.p?.getOrNull(7) ?: 0)
            else GuardMotion.QUIET
        val shelter=shelterSurvey.statusAt(g,sx,sy)
        val exposed=Tallow.exposed(shelter)
        val idleAge=Tallow.age(prior?.idleAge ?: -1,g.clockTicks-(prior?.clockTicks ?: 0L),
            prior!=null && prior.x==g.x && prior.y==g.y && prior.road?.session==road?.session &&
                prior.wildlifeLifecycle==motionLifecycle && prior.wildlifeViewport==viewport.revision &&
                prior.wildlifeMenu==gate.revision && exposed==Tallow.exposed(prior.shelter),
            (underground || exposed) && road?.expedition==true && !road.fighting && !road.duel && g.isGrounded &&
                !reduceAmbientMotion && !gate.open && !encounter.isExhausted && miningFraction<=0f &&
                armedCamp==null && !stepBusy && rustBellSite==null && Tallow.quiet(aimed) &&
                (leviathan?.recovery ?: 0)==0 && (leviathan?.evadeDirection ?: 0)==0 &&
                road.scenery?.let { s -> !s.hooked && !s.riding && !s.dead && !s.crouched &&
                    s.castWord==0 && s.guarding==0 && s.ford==null }==true)
        val finishLanding=surveyorFlight.pose==SurveyorFlight.Pose.NONE &&
            heroReport.landing.missed(g.clockTicks) && g.isGrounded && g.x==x0 &&
            !gate.open && !encounter.isExhausted && miningFraction<=0f && hurtAge==GuardMotion.QUIET &&
            road?.expedition==true && !road.duel && prior?.road?.session==road.session &&
            road.scenery?.let { !it.dead && !it.hooked && !it.riding && !it.crouched &&
                it.guarding==0 && it.castWord==0 }==true
        latest = Frame(g.seed,g.groundElevation(Lanternfen.spill(g.seed)),a,left,top,rasterEpoch,terrainRaster,layers,raster,classicOverride,geology,rasterIndex,oreAppearance,wetLampTiles,x0,y0,g.x,g.y,strideBefore,strideAfter,surveyorStride.phase,heroPivot.frame,heroPivot.left,heroPivot.sprinting,heroPivot.travel,heroPivot.turn,heroPivot.facingLeft,highstep.frame,highstep.left,downstep.frame,sailstep.flying,floorContact,idleAge,
            if(finishLanding)SurveyorFlight.Pose.LAND else surveyorFlight.pose,
            if(finishLanding)SurveyorFlight.LAND_TICKS-1 else surveyorFlight.landingAge,time,stock.earth,stock.lumen,stock.moss,stock.stone,saveNotice,g.clockTicks,phase,weather,rainWindow,shelter,animals,animalMotion,gate.revision,viewport.revision,motionLifecycle,previewGeneration,reach,g.ownsMossboundPick,dig,building,buildCommitNotice,
            miningFraction,lit,RegionClimate.at(floor(g.x).toInt()),encounter.warning,encounter.resolve,encounter.isExhausted,reaction,g.currentSurveyStep(),selected,trailSnapshot,refreshTrailSurvey(g).route,surveyLine,camps,echoMark,camera,landmark,moths,strata,twoLights.page,mineNotice,mineReceipt,miningChips,mineFocus,seamFace,activeBellView,wisps.list(),holdPreview,stepPreview,lastStepCommit,campFootprint,g.isGrounded,visibility,road,wildScene,
            coastReceipt?.takeIf { g.clockTicks<coastUntil && road?.roots?.page==receiptPage && !road.roots.dead },catchUntil,grapple,leviathan,fires,vault,mineralFeedback.note,
            if(miningFraction>0f && dig!=null)hoistStroke.current(road,g.clockTicks,dig.x,dig.y) else 0,
            spearImpact?.takeIf { it.current(nativeWorldSessionId,g.clockTicks,g.terrainEpoch,leviathan) },
            lastWork?.takeIf { it.live(nativeWorldSessionId,controlsGeneration,buildModeRevision,g.clockTicks) },
            lastShot?.takeIf { it.pose(nativeWorldSessionId,g.clockTicks,road?.scenery?.worn ?: 0,
                leviathan?.recovery ?: 0)!=null },hurtAge,
            lastMaul?.takeIf { it.current(nativeWorldSessionId,g.clockTicks,g.terrainEpoch,leviathan,
                road?.scenery?.worn ?: 0) &&
                (!it.heelstrike || road?.scenery?.castX==700+(leviathan?.recovery ?: 0)) },
            lastChannel?.takeIf { it.current(nativeWorldSessionId,g.clockTicks,g.terrainEpoch,leviathan,
                road?.scenery) },wick,lastHarvest)
        // Ring once when the staff really broke an incoming shot, even if
        // the first presented frame is a few beats into recovery.
        val strike=latest?.spindle
        if(strike!=null && strike!==previous?.spindle && road?.session==nativeWorldSessionId) {
            val mask=Hushbell.mask(road.scenery,leviathan?.recovery ?: 0)
            if(mask!=0) {
                val sid=road.session
                val offset=when(mask){1->-1.5f;2->1.5f;else->0f}
                post { if(active && gameplayAllowed && sid==nativeWorldSessionId && hasWindowFocus() &&
                    viewportPlaying && latest?.spindle===strike) {
                    if(isNativeAudioActive()) onNativeSound(EidolithNativeRuntime.SOUND_BELL,4,.36f,offset,-.4f)
                    else spatialChime(GlassCue.ECHO,offset.toDouble(),-.4)
                } }
            }
        }
        cursor.patrol?.let { prior -> cursor.follow(prior,latest?.trackPatrol(prior)) }
        // Publish the requested pose before doing any speculative work.
        // On a spare simulation pulse, warm a bounded part of the leading
        // edge. No unbounded jobs, JNI from the UI, or prefetch during saves.
        if(reusable==null)warmTerrain=road?.expedition==true
        else if(warmTerrain && !gate.open && gate===menuGate && active &&
            viewport===viewportGate && viewport.playable && g.clockTicks!=warmTick &&
            (!BuildConfig.NIGHTFALL || aion.live.survey(g.clockTicks)) &&
            terrainRoom.maySurvey(android.os.SystemClock.uptimeMillis()) &&
            quality.spareTerrain(g.clockTicks,System.nanoTime()-now,(context as? MainActivity)?.liveDisplayHz ?: 60)) {
            warmTick=g.clockTicks
            val ok=nativeWorldRuntime?.waterRoad(nativeWorldSessionId,97,0,RootsPanel.QUERY,rootsScratch)==0
            terrainRoom.measured(android.os.SystemClock.uptimeMillis(),System.nanoTime()-now,
                (context as? MainActivity)?.liveDisplayHz ?: 60)
            warmTerrain=ok && rootsScratch[2]==1
            if(ok) {
                fringeHits=rootsScratch[0]
                fringePrepared=rootsScratch[1]
            }
        }
        if(BuildConfig.NIGHTFALL && active && !gate.open)aion.worldWork(System.nanoTime()-now)
    }
    private fun miningCue(tile:Tile)=when(tile) {
        Tile.MOSS -> GlassCue.MOSS; Tile.EARTH -> GlassCue.EARTH
        Tile.LUMEN -> GlassCue.LUMEN; else -> GlassCue.STONE
    }
    fun applyProfile(profile:ControlProfile) {
        verticalGrip.reset()
        controlProfile=profile.normalized()
        resetControl()
        hud.profile(controlProfile)
        mobile=hud.intent
        refreshActions()
    }
    private fun tactile() {
        if(controlProfile.haptics)
            performHapticFeedback(if(android.os.Build.VERSION.SDK_INT>=30)
                HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
    }
    fun resetControl() {
        onControlsReset?.invoke()
        cursor.cancel();attackTap.set(null);presentedBuild=null;ability.clear()
        evadeRequest.set(null)
        overlayPointer=-1
        promptOwner=null; drawnHook=null; roadDown=null; roadTarget=null; roadPointer=-1; roadTap.set(null)
        clearSwitchback()
        newBuildAim()
        revokeWispInput()
        if(BuildConfig.DEBUG && (mobile.moveAxis!=0.0 || mobile.aimActive))
            android.util.Log.i("VesperInputProof","reset active controls; " +
                Throwable().stackTrace.take(4).joinToString(" / ") { it.methodName })
        verticalGrip.reset(); hud.cancel(); mobile=hud.intent; holdForAccessibility=false
        hardware=ExternalAxes(); hardwareUse=false; buttonUse=false
        controlsGeneration++
        edits.clear(); campRequests.clear(); armedCamp=null; campBuildArm=null; walk.set(0); nudge.set(0); jump.set(0); gamepadJump.clear(); guard.set(0)
        mining.set(null); mineTap.set(null)
        refreshActions()
    }
    override fun onWindowFocusChanged(hasFocus:Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if(!hasFocus) {
            wildlifeLifecycle++
            resetControl()
        } else reduceAmbientMotion=!android.animation.ValueAnimator.areAnimatorsEnabled()
    }
    private fun aimStrength(input:MobileIntent):Double = input.aimStick?.let {
        (hypot(it.dx,it.dy)/it.radius).coerceIn(0.0,1.0)
    } ?: .65
    private fun targeted(input:MobileIntent,x:Double,y:Double,mine:Boolean,tile:(Int,Int)->Tile,
                         pick:ToolRay.MiningPath?=null):Dig? {
        if(!input.aimActive) return null
        val point=input.point
        if(point!=null && !input.smart)
            return ToolRay.exact(x,y,point,mine,tile)?.let { Dig(it.x,it.y) }
        val range=if(point!=null && input.aimStick==null)
            ((hypot(point.x-x,point.y-y)-ToolRay.MIN_RANGE)/(ToolRay.MAX_RANGE-ToolRay.MIN_RANGE)).coerceIn(0.0,1.0)
            else aimStrength(input)
        if(point!=null && mine && input.smart && !input.locked && pick!=null)
            return ToolRay.smartMine(x,y,input.aimX,input.aimY,range,pick,input.pickLane,tile)?.let { Dig(it.x,it.y) }
        val targets=ToolRay.trace(x,y,input.aimX,input.aimY,range,tile)
        return (if(mine) targets.mine else targets.build)?.let { Dig(it.x,it.y) }
    }
    private fun toolCell(frame:Frame,tx:Int,ty:Int):Tile=with(frame) {
        val col=tx-left
        val row=ty-top
        if(col in 0 until area.cols && row in 0 until area.rows)
            Tile.entries.getOrNull(cells[row*area.cols+col]) ?: Tile.BEDROCK
        else Tile.BEDROCK
    }
    /** Match the displayed cell to this aim and immutable raster. Native
     * placement still rechecks inventory, terrain and reach on the worker. */
    private fun Frame.matchesPreview(input:MobileIntent,preview:BuildPreview):Boolean {
        if(exhausted || road?.roots?.dead==true)return false
        if(preview.status==PlacementStatus.READY && when(preview.material){
            Tile.EARTH->earth
            Tile.STONE->stone
            Tile.MOSS->moss
            Tile.LUMEN->lumen
            else->0
        }<=0)return false
        if(heldBuild!=null)return true // gated by its own lease and drawn stamp
        return targeted(input,x,y,false,{ tx,ty -> toolCell(this,tx,ty) })==preview.cell
    }
    private fun resolvedControls(castFrame:Frame?=null):MobileIntent {
        val seen=cursor.encounter
        val touch=mobile
        val remote=hardware
        val pressed=hardwareUse
        val button=buttonUse
        val f=castFrame ?: latest
        if(!BuildConfig.NIGHTFALL || f==null || armedCamp!=null || stepLease.blocksOrdinary(aimRise))
            return remote.combine(touch,pressed,button)
        return cursor.resolveLive(touch,remote,pressed,button,f.x,f.y,f.road,castFrame!=null,seen)
    }
    fun hardwareAxes(next:ExternalAxes) {
        if(next.aiming && !hardware.aiming) newBuildAim()
        hardware=next
        if(!next.aiming)buttonUse=false
        if(!next.aiming && !mobile.aimActive) hardwareUse=false
        invalidate()
    }
    private fun stepScope()=SwitchbackPreviewLease.Scope(
        controlsGeneration,buildModeRevision,viewportGate.revision,menuGate.revision,aimRise)

    private fun campPreviewAllowed() = active && hasWindowFocus() && viewportPlaying &&
        !menuGate.open && atPlayerCamera() && armedCamp==CampAction.BUILD && !stepLease.blocksOrdinary(aimRise)

    private fun liveCampPreview(frame:Frame,intent:MobileIntent):CampFramePreview? =
        if(!campPreviewAllowed() || frame.exhausted || frame.saveNotice!=null) null
        else frame.campFootprint?.takeIf {
            it.arm===campBuildArm && it.scope==stepScope() &&
                frame.wildlifeMenu==it.scope.menu && frame.wildlifeViewport==it.scope.viewport &&
                it.placement.matches(frame.clockTicks,frame.rasterEpoch,frame.x,frame.y,intent,
                    aimStrength(intent),it.scope.controls)
        }

    private fun campPreviewText(status:CampBuildStatus):String=when(status) {
        CampBuildStatus.READY -> "Camp sites ready · press Use to try"
        CampBuildStatus.OUT_OF_REACH -> "Camp · move closer to both tiles"
        CampBuildStatus.NEEDS_MATERIALS -> "Camp · bring 1 Moss and 1 Stone"
        CampBuildStatus.OCCUPIED -> "Camp · both sites need empty space"
        CampBuildStatus.EXCAVATED -> "Camp · both sites must be naturally open"
        CampBuildStatus.UNSUPPORTED -> "Camp · both sites need solid footing"
        CampBuildStatus.BODY_OVERLAP -> "Camp · step clear of the sites"
        CampBuildStatus.EDIT_LIMIT -> "Camp · terrain journal full"
    }

    private fun aimedSwitchback(world:Sandbox,input:MobileIntent):SwitchbackPreviewLease.Footprint? {
        if(!input.aimActive || abs(input.aimX)<.22) return null
        val aim=targeted(input,world.x,world.y,false,world::tile) ?:return null
        return SwitchbackPreviewLease.Footprint(aim.x,aim.y,if(input.aimX<0.0) -1 else 1)
    }

    private fun stepUsable()=active && viewportPlaying && !menuGate.open && atPlayerCamera() &&
        armedCamp==null && !encounter.isExhausted

    /** Explicit Use edge only. Absence of a stamp may never fall back to build or mine. */
    private fun useSwitchback():Boolean {
        if(!stepLease.blocksOrdinary(aimRise)) return false
        val frame=latest
        val stamp=drawnStep.takeIf {
            hasWindowFocus() && active && viewportPlaying && !menuGate.open && atPlayerCamera() &&
                frame?.exhausted==false && resolvedControls().aimActive
        }
        return when(val use=stepLease.take(stepScope(),frame?.clockTicks ?: -1L,stamp)) {
            SwitchbackPreviewLease.Use.NotArmed -> false
            SwitchbackPreviewLease.Use.Refused -> {
                if(BuildConfig.DEBUG) android.util.Log.i("VesperSwitchbackProof",
                    "Use refused tick=${frame?.clockTicks} draw=${stamp?.tick} sameScope=${stamp?.scope==stepScope()}")
                if(stepLease.forPreview()!=null) holdFeedback("Step preview not ready. Nothing spent.")
                true
            }
            is SwitchbackPreviewLease.Use.Queued -> {
                if(BuildConfig.DEBUG) android.util.Log.i("VesperSwitchbackProof",
                    "Use admitted tick=${use.request.admittedTick} frame=${frame?.clockTicks} draw=${stamp?.tick}")
                true
            }
        }
    }

    private fun commitSwitchback(g:Sandbox,request:SwitchbackPreviewLease.Request):Boolean {
        var reason:SwitchbackStatus?=null
        val result=synchronized(craftGate) {
            val scope=stepScope()
            var observed:SwitchbackPreviewLease.Footprint?=null
            var targetChecked=false
            val outcome=stepLease.commit(request,scope,g.clockTicks,
                current={
                    val current=if(stepUsable()) aimedSwitchback(g,resolvedControls()) else null
                    if(BuildConfig.DEBUG) { observed=current; targetChecked=true }
                    current
                },
                build={ target ->
                    if(!stepUsable() || stepScope()!=scope) false else {
                        val status=g.switchbackCheck(target.x,target.y,target.direction)
                        reason=status
                        status==SwitchbackStatus.READY && g.buildSwitchbackStep(target.x,target.y,target.direction)
                    }
                })
            if(BuildConfig.DEBUG) android.util.Log.i("VesperSwitchbackProof",
                "Worker $outcome tick=${g.clockTicks} admitted=${request.admittedTick} draw=${request.drawn.tick} " +
                    "sameScope=${scope==request.drawn.scope} targetChecked=$targetChecked actual=$observed " +
                    "expected=${request.drawn.footprint} terrain=$reason")
            outcome
        }
        val built=result==SwitchbackPreviewLease.Result.BUILT
        if(built) {
            val cell=request.drawn.footprint
            switchbackJournal.armAfterBuild(g,cell.x,cell.y,cell.direction)
            if(BuildConfig.DEBUG) lastStepCommit=SwitchbackCommit(cell,g.clockTicks)
        }
        val caption=if(built) "Switchback Step built. Spent 3 Stone."
            else if(reason!=null && reason!=SwitchbackStatus.READY) "${stepStatusText(checkNotNull(reason))} Nothing spent."
            else "Step target changed. Nothing spent."
        post {
            refreshActions() // Completion releases context, but MobileHud still fences the held thumb.
            if(active && !menuGate.open && stepScope()==request.drawn.scope) {
                if(built) { if(!isNativeAudioActive()) chime(GlassCue.PLACE); tactile() }
                holdFeedback(caption)
            }
        }
        return built
    }

    private fun stepStatusText(status:SwitchbackStatus):String=when(status) {
        SwitchbackStatus.READY -> "Ready · Use to place"
        SwitchbackStatus.INVALID_DIRECTION -> "Aim left or right."
        SwitchbackStatus.OUT_OF_REACH -> "Move closer to all three cells."
        SwitchbackStatus.NEEDS_STONE -> "Need 3 Stone."
        SwitchbackStatus.OCCUPIED -> "A step cell is occupied."
        SwitchbackStatus.UNSUPPORTED -> "Both bases need solid footing."
        SwitchbackStatus.HEADROOM -> "Both treads need two clear cells overhead."
        SwitchbackStatus.BODY_OVERLAP -> "Step clear of the footprint."
        SwitchbackStatus.EDIT_LIMIT -> "The terrain journal is full."
    }

    private fun campUse(intent:MobileIntent):Boolean {
        val action=armedCamp ?: return false
        if(action==CampAction.WISP) return synchronized(wispGate) {
            if(armedCamp==CampAction.WISP && intent.aimActive && atPlayerCamera() && !menuGate.open &&
                campRequests.offer(CampRequest(intent,action,controlsGeneration,wispLease))) armedCamp=null
            refreshActions()
            true
        }
        if(intent.aimActive && atPlayerCamera() && campRequests.offer(CampRequest(intent,action,controlsGeneration))) armedCamp=null
        refreshActions()
        return true
    }
    private fun holdScope()=HoldBuildAim.Scope(controlsGeneration,buildModeRevision,mode)
    private fun currentHoldScope(scope:HoldBuildAim.Scope):Boolean =
        controlProfile.holdBuildAim && active && !menuGate.open && atPlayerCamera() && armedCamp==null &&
        !stepLease.blocksOrdinary(aimRise) &&
        scope.generation==controlsGeneration && scope.modeRevision==buildModeRevision && scope.material==mode &&
        (scope.material==Tile.EARTH || scope.material==Tile.STONE)
    private fun newBuildAim() {
        aimRise++
        drawnStep=null
        drawnHeldStamp=null
        heldBuildWorker?.invalidate()
    }
    fun toolAimPress():ToolAimPress? {
        val scope=holdScope()
        return if(hasWindowFocus() && currentHoldScope(scope)) ToolAimPress(scope,aimRise) else null
    }
    private fun holdFeedback(label:String) {
        announceForAccessibility(label)
        Toast.makeText(context,label,Toast.LENGTH_SHORT).show()
    }
    fun toggleHeldBuild(press:ToolAimPress?) {
        if(!controlProfile.holdBuildAim || !hasWindowFocus() || press==null ||
            press.aimRise!=aimRise || !currentHoldScope(press.scope)) return
        val worker=heldBuildWorker ?: return
        if(worker.isLatched()) {
            worker.invalidate(); holdFeedback("Held build aim cleared."); return
        }
        val frame=latest ?: return
        val intent=resolvedControls()
        if(intent.aimActive && !frame.exhausted && worker.arm(true,press.scope,frame.clockTicks,
                intent.aimX,intent.aimY,aimStrength(intent),intent.point?.takeUnless { intent.smart }))
            holdFeedback(if(intent.smart)"Build aim held. Press Use once." else "Tile held. Press Use once.")
        else holdFeedback("Aim with Earth or Stone first.")
    }
    private fun useHeldBuild():Boolean {
        if(!controlProfile.holdBuildAim) return false
        val worker=heldBuildWorker ?: return false
        val scope=holdScope()
        val frame=latest
        // Presses use the last reticle actually drawn, never a newer unshown worker target.
        val preview=drawnHeldStamp.takeIf { currentHoldScope(scope) && hasWindowFocus() && frame?.exhausted==false }
        return when(worker.offerUse(scope,frame?.clockTicks ?: -1L,preview) { held ->
            edits.offer(Edit(null,scope.material,scope.generation,scope.modeRevision,held))
        }) {
            HeldBuildWorker.Submission.ORDINARY_USE -> false
            HeldBuildWorker.Submission.QUEUED -> true
            HeldBuildWorker.Submission.NOT_READY -> { holdFeedback("Held aim not ready. Nothing placed."); true }
            HeldBuildWorker.Submission.QUEUE_FULL -> { holdFeedback("Build queue is busy. Nothing placed."); true }
        }
    }
    fun holdHardware(on:Boolean) {
        if(on && useSwitchback()) { hardwareUse=false; return }
        if(on && useHeldBuild()) { hardwareUse=false; return }
        val intent=resolvedControls()
        if(on && campUse(intent)) { hardwareUse=false; return }
        // With no stick deflected R1/E can confirm a pin or lock once.
        // Never latch a hold that could start firing on the next stick move.
        if(on && BuildConfig.NIGHTFALL && !mobile.aimActive && !hardware.aiming) {
            hardwareUse=false
            if(intent.aimActive && !cursor.held && !cursor.direct)requestUse()
            return
        }
        hardwareUse=on && intent.aimActive
        val material=mode
        if(hardwareUse && material!=Tile.AIR && atPlayerCamera()) edits.offer(Edit(intent,material,controlsGeneration,buildModeRevision))
    }
    fun holdUse(held:Boolean) {
        if(held && useSwitchback()) { hud.holdUse(false); mobile=hud.intent; buttonUse=false; return }
        if(held && useHeldBuild()) { hud.holdUse(false); mobile=hud.intent; buttonUse=false; return }
        if(held && campUse(resolvedControls())) { hud.holdUse(false); mobile=hud.intent; buttonUse=false; return }
        hud.holdUse(held); mobile=hud.intent
        val intent=resolvedControls()
        buttonUse=held && hardware.aiming && !mobile.aimActive
        val material=mode
        if(held && material!=Tile.AIR && intent.aimActive && atPlayerCamera()) edits.offer(Edit(intent,material,controlsGeneration,buildModeRevision))
    }
    fun accessibleUse() {
        if(useSwitchback() || useHeldBuild() || campUse(resolvedControls())) return
        // An accessibility click is a deliberate confirmation. The old
        // mining toggle requires a live lower stick and cannot use a pin,
        // confirm Aim Only, or strike a locked opponent.
        if(BuildConfig.NIGHTFALL && (mode!=Tile.AIR || fieldArmed || latest?.road?.duel==true ||
                !cursor.fire || !mobile.aimActive && !hardware.aiming)) {
            if(!resolvedControls().aimActive)announceForAccessibility("Aim at a target first")
            else if(!cursor.held && !cursor.direct)requestUse()
            return
        }
        if(mode!=Tile.AIR) { holdUse(true); holdUse(false); return }
        holdForAccessibility=!holdForAccessibility && resolvedControls().aimActive
        holdUse(holdForAccessibility)
        announceForAccessibility(if(holdForAccessibility) "Mining enabled while aimed" else "Aim first; mining is off")
    }
    /** UI visibility fence only; does not change worker admission or queue semantics. */
    private fun canShowBuildCommit(edit:Edit):Boolean=!menuGate.open && atPlayerCamera() &&
        mode==edit.material && controlsGeneration==edit.generation && buildModeRevision==edit.modeRevision

    private fun atPlayerCamera():Boolean {
        val offset=look
        return offset.x==0f && offset.y==0f
    }
    private fun peek(x:Float,y:Float) {
        val unit=area.unit.coerceAtLeast(1f)
        val dx=(x/unit).coerceIn(-7f,7f); val dy=(y/unit).coerceIn(-4f,4f)
        if(dx!=look.x || dy!=look.y) {
            val starting=atPlayerCamera() && (dx!=0f || dy!=0f)
            if(starting) {
                clearSwitchback()
                heldBuildWorker?.invalidate()
                revokeWispInput()
            }
            look=Look(dx,dy)
            if(starting) {
                controlsGeneration++
                edits.clear(); campRequests.clear()
                hardwareUse=false; buttonUse=false
                hud.holdUse(false); mobile=hud.intent
            }
        }
    }
    private fun setZoom(factor:Float) {
        if(factor!=zoom) newBuildAim()
        zoom=factor; refreshArea(width,height)
        if(zoomKey.isNotEmpty()) { removeCallbacks(storeZoom); postDelayed(storeZoom,240) }
    }
    private fun refreshArea(w:Int,h:Int) {
        if(w<=0 || h<=0) return
        val base=max(20f*scale,max(w/70f,h/50f))
        val unit=max(base*zoom,max(w/74f,h/58f))
        area=Area(ceil(w/unit).toInt()+4,ceil(h/unit).toInt()+4,unit)
    }
    fun updateDock(top:Int) {
        if(top==dockTop) return
        dockTop=top
        resizeTouchHud(width,height)
        invalidate()
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        aion.resize(w,h)
        if(oldw>0 && oldh>0 && (w!=oldw || h!=oldh))
            terrainRoom.resized(android.os.SystemClock.uptimeMillis(),
                (context as? MainActivity)?.liveDisplayHz ?: 60)
        resizeTouchHud(w,h)
        refreshArea(w,h); skyBiome=null
    }
    private fun resizeTouchHud(w:Int,h:Int) {
        val touchHeight=touchRoom.update(w,h,dockTop,scale)
        resetControl()
        hud.size(w,touchHeight,scale)
        hud.mining(mode==Tile.AIR); mobile=hud.intent
    }
    private fun blend(p: Frame) = ((System.nanoTime()-p.time).toDouble()/PERIOD).coerceIn(0.0,1.0)

    /** GATE 2: Empty View.onDraw — Android Canvas never schedules or paints game frames. */
    override fun onDraw(c: Canvas) {
        onDrawCalls++
    }
    @Volatile private var lostCritical=0L
    @Volatile private var lostCosmetic=0L
    // One UI-thread scratch record per Field. Local pass functions compile
    // to separate methods without boxing each mutable result on every draw.
    // Only a successful native presentation can publish these observations.
    private class LayerReceipt {
        @JvmField var shownAim:MobileIntent?=null
        @JvmField var drawnWisps=0
        @JvmField var litWisps=0
        @JvmField var chandelierStage=-1
        @JvmField var velvetDrawn=false
        @JvmField var mycelithFrame= -1
        @JvmField var choirStage= -1
        @JvmField var understoryStage= -1
        @JvmField var understoryDir=0
        @JvmField var roostQuads=0
        @JvmField var shownCommit:BuildCommitNotice?=null
        @JvmField var shownCatch=false
        @JvmField var observedCaption:String?=null
        @JvmField var observedGlyphs=0
        @JvmField var heroSlot=-2
        @JvmField var heroBase=-1
        @JvmField var heroMoving=false
        @JvmField var heroLive=false
        @JvmField var mountedDrawn=false
        @JvmField var chainDrawn=false
        @JvmField var castDrawn=false

        fun clear() {
            shownAim=null
            drawnWisps=0
            litWisps=0
            chandelierStage=-1
            velvetDrawn=false
            mycelithFrame=-1
            choirStage=-1
            understoryStage=-1
            understoryDir=0
            roostQuads=0
            shownCommit=null
            shownCatch=false
            observedCaption=null
            observedGlyphs=0
            heroSlot=-2
            heroBase=-1
            heroMoving=false
            heroLive=false
            mountedDrawn=false
            chainDrawn=false
            castDrawn=false
        }
    }
    private val layersDrawn=LayerReceipt()

    private fun renderWorldFrameVulkan(p:Frame,vkProofBuf:LongArray) {
        val ink=layersDrawn
        sceneRevision++
        val noticeSpace=notices?.space
        noticeSpace?.begin(width,height)
        val daylight = ((sin(2.0*PI*p.day)+1.0)*.5)
        val t = blend(p)
        var shownBuild:BuildPreview?=null
        var shownStep:StepPreview?=null
        var shownDrum=0
        var shownCamp:CampFramePreview?=null
        drawnStep=null
        drawnCampFootprint=null
        drawnCampHint=null
        lastStepScope=null
        lastStepHint=null
        // Optional debug observers read this particular submission, never the
        // next simulation snapshot. Publish only after its native present.
        val wispProbe=if(BuildConfig.DEBUG) WispFrameProbe.current() else null
        var armedWisp=false
        var buildAction=""
        val playerX=p.x0+(p.x-p.x0)*t; val playerY=p.y0+(p.y-p.y0)*t
        val shake=huntFeedback.recoil(p.road,controlProfile.reduceWeatherMotion || menuGate.open)
        val cx=playerX+p.look.x+shake; val cy=playerY+p.look.y-shake*.45
        val u=p.area.unit; val mx=width/2f; val my=height/2f
        val originX=mx+(p.left-cx).toFloat()*u
        val originY=my+(p.top-cy).toFloat()*u
        // Genesis is authoritative: camouflage hidden ore before atlas policy/cache work.
        val prepStartNs=android.os.SystemClock.elapsedRealtimeNanos()
        val sceneMatchesRaster=p.classicOverride==null
        val terrainCells=p.layers.masked
        val vkTerrainIds=p.layers.ids
        val vkLightLevels=p.layers.light
        val totalCells=p.area.cols*p.area.rows
        val vulkanProvenActive=if(totalCells in 1..16384 && terrainCells.size==totalCells) {
            val cols=p.area.cols; val rows=p.area.rows
            val terrainSame=submittedLayers===p.layers
            lastTerrainCacheHit=terrainSame
            if(terrainSame) vkTerrainCacheHits++ else vkTerrainCacheMisses++
            vkBgBatch.clear()
            vkFgBatch.clear()
            vkFgBatch.holdForLater(LumenQuadBatch.ENCOUNTER_RESERVE)
            val strataRef=p.strata?.takeIf { it.first==p.left && it.columns==cols }
            val weatherMotionReduced=controlProfile.reduceWeatherMotion || reduceAmbientMotion
            val cosmeticTier=quality.tier
            val detail=if(BuildConfig.NIGHTFALL)aion.live else null
            vkBgBatch.starLimit=detail?.stars ?: 85
            val motionContextCurrent=active && viewportPlaying && hasWindowFocus() && !menuGate.open &&
                p.wildlifeMenu==menuGate.revision && p.wildlifeViewport==viewportGate.revision &&
                p.wildlifeLifecycle==wildlifeLifecycle
            val playHero=HeroMotion.eligible(motionContextCurrent,p.clockTicks)
            val canAnimateField=playHero && !reduceAmbientMotion
            if(BuildConfig.NIGHTFALL)
                vkBgBatch.rect(p.left.toFloat(),p.top.toFloat(),
                    if(canAnimateField && !weatherMotionReduced)(p.clockTicks%1440L).toFloat() else 0f,(detail?.vista ?: 800).toFloat(),0,12)
            val playerFacesLeft=p.facingLeft

            var wingLight=false
            var treeStart=0
            var treeEnd=0
            // BG layer: moon, stars, parallax skyline, strata cave backing
            if((qaPassMask and 4)!=0) {
                val road=p.road
                val continental=road?.expedition==true
                sceneRegion=if(continental)road!!.regionId else if(p.biome==Biome.LANTERNFEN)1 else 6
                val eye=floor(p.x).toInt()-p.left
                val surface=if(continental)road!!.surfaceRow else
                    if(strataRef!=null && eye in 0 until cols)strataRef.elevation(eye) else p.flumeDatum
                sceneDepth=if(p.y-surface>=4.0)1 else 0
                sceneRain=if(p.weather==Weather.RAIN)1 else 0
                val sceneBegan=android.os.Debug.threadCpuTimeNanos()
                skyTransit.draw(vkBgBatch,width,height,u,cx,cy,p.left,p.top,cols,terrainCells,
                    p.road,p.seed,p.flumeDatum,p.biome,sceneMatchesRaster,daylight.toFloat(),
                    p.clockTicks,t,canAnimateField && !weatherMotionReduced,p.weather==Weather.RAIN)
                if(p.road?.expedition!=true && sceneMatchesRaster && vkBgBatch.artReady && strataRef!=null) {
                    ClassicVista.fringe(vkBgBatch,width,height,u,originX,originY,p.left,p.top,
                        cols,terrainCells,strataRef,p.seed,daylight.toFloat(),
                        if(canAnimateField && !weatherMotionReduced) p.clockTicks else 0L)
                }
                var structures=0
                var built=0
                var lost=0
                val atSurface=road!=null && road.surfaceVisible(p.y)
                if(atSurface) {
                    val markTime=if(canAnimateField && !weatherMotionReduced)p.clockTicks else 0L
                    val issued=vkBgBatch.attempted
                    val emitted=vkBgBatch.count
                    val dropped=vkBgBatch.dropped
                    RegionalHistory.draw(vkBgBatch,road,mx,my,cx,cy,u,p.left,p.top,cols,rows,
                        terrainCells,p.geology,p.seed,daylight.toFloat(),p.weather==Weather.RAIN,
                        markTime,detail?.vista ?: 800,road.landmarks)
                    HomesteadPaint.draw(vkBgBatch,road.house,mx,my,cx,cy,u,markTime,
                        daylight.toFloat(),p.weather==Weather.RAIN,detail?.vista ?: 800,p.x,road.landmarks.size)
                    LandmarkPaint.draw(vkBgBatch,road.landmarks,mx,my,cx,cy,u,markTime,
                        daylight.toFloat(),p.weather==Weather.RAIN,detail?.vista ?: 800,road.wheelRunning,p.x)
                    structures=vkBgBatch.attempted-issued
                    built=vkBgBatch.count-emitted
                    lost=vkBgBatch.dropped-dropped
                } else if(sceneMatchesRaster && road!=null && road.landmarks.any { it.windingFloor!=null }) {
                    val issued=vkBgBatch.attempted
                    val emitted=vkBgBatch.count
                    val dropped=vkBgBatch.dropped
                    WindingHouse.draw(vkBgBatch,road,terrainCells,p.geology,p.lights,p.left,p.top,
                        cols,p.x,p.y,originX,originY,u,if(canAnimateField && !weatherMotionReduced)
                            p.clockTicks else 0L,detail?.vista ?: 800)
                    aion.architecture(vkBgBatch.attempted-issued,vkBgBatch.count-emitted,vkBgBatch.dropped-dropped)
                } else if(road?.sites?.current?.code=='2' && sceneMatchesRaster) {
                    val issued=vkBgBatch.attempted
                    val emitted=vkBgBatch.count
                    val dropped=vkBgBatch.dropped
                    AmberSteps.draw(vkBgBatch,road,terrainCells,p.geology,p.lights,p.left,p.top,
                        cols,p.x,p.y,originX,originY,u,if(canAnimateField && !weatherMotionReduced)
                            p.clockTicks else 0L,detail?.vista ?: 800)
                    aion.architecture(vkBgBatch.attempted-issued,vkBgBatch.count-emitted,vkBgBatch.dropped-dropped)
                } else aion.architecture(-1,0,0)
                p.road?.horizon(vkBgBatch,mx,my,cx,cy,u,if(canAnimateField && !weatherMotionReduced)p.clockTicks else 0L,skyDrawn=true)
                p.road?.verge(vkBgBatch,skyTransit,mx,my,cx,cy,u,p.left,p.top,cols,rows,terrainCells,p.seed,
                    if(canAnimateField && !weatherMotionReduced)p.clockTicks else 0L,detail?.mist ?: 2,
                    if(groundCoverReady)daylight.toFloat() else -1f,p.rainWindow,playerX,playerY)
                treeStart=vkBgBatch.count
                wingLight=p.road?.scenery?.canopy(vkBgBatch,mx,my,cx,cy,u,
                    if(canAnimateField && !weatherMotionReduced)p.clockTicks else 0L,p.rainWindow)==true
                treeEnd=vkBgBatch.count
                if(atSurface) {
                    val issued=vkBgBatch.attempted
                    val emitted=vkBgBatch.count
                    val dropped=vkBgBatch.dropped
                    if(sceneMatchesRaster && !road.duel && !road.fighting) {
                        GatehousePaint.draw(vkBgBatch,p.fires?.rooms.orEmpty(),cx,cy,mx,my,u,p.clockTicks,
                            canAnimateField && !weatherMotionReduced,800-structures,
                            playerX,daylight.toFloat(),p.weather==Weather.RAIN,road.house?.x)
                    }
                    aion.architecture(structures+(vkBgBatch.attempted-issued),
                        built+(vkBgBatch.count-emitted),lost+(vkBgBatch.dropped-dropped))
                }
                p.fires?.sites?.forEach { it.draw(vkBgBatch,cx,cy,mx,my,u,p.clockTicks,canAnimateField && !weatherMotionReduced) }
                p.road?.animal(vkBgBatch,mx,my,cx,cy,u,canAnimateField && !weatherMotionReduced,nativeField=true,
                    homeMark=p.wildScene?.focusMark ?: 0,young=p.wildScene?.focusYoung==true)
                p.leviathan?.background(vkBgBatch,mx,my,cx,cy,u,p.x,p.clockTicks,canAnimateField && !weatherMotionReduced)
                p.wildScene?.draw(vkBgBatch,mx,my,cx,cy,u,canAnimateField && !weatherMotionReduced)
                if(sceneMatchesRaster) p.road?.chandelier?.takeIf { it.stage==0 || it.mural }?.let { cap ->
                    val beforeCap=vkBgBatch.count
                    cap.draw(vkBgBatch,mx,my,cx,cy,u,canAnimateField && !weatherMotionReduced)
                    if(BuildConfig.DEBUG && vkBgBatch.count>beforeCap && (!cap.mural || cap.stage==0))ink.chandelierStage=cap.stage
                }
                if(sceneMatchesRaster) p.road?.nightjar?.draw(vkBgBatch,mx,my,cx,cy,u,
                    canAnimateField && !weatherMotionReduced)
                if(strataRef!=null && p.road?.expedition!=true) {
                    for(sc in 0 until cols) {
                        val sx=floor((originX+sc*u).toDouble()).toFloat()
                        val sy=floor((my+(strataRef.elevation(sc)-cy).toDouble()*u)).toFloat()
                        if(sy<height) vkBgBatch.rect(sx,sy,sx+u+1f,height.toFloat(),0xc8181229.toInt())
                    }
                }
                if(sceneBegan>0L) {
                    val stop=android.os.Debug.threadCpuTimeNanos()
                    if(stop>=sceneBegan)sceneBuilderUs=(stop-sceneBegan)/1000L
                }
            }

            // FG layer — ACTORS & WORLD PROPS (bit 1)
            val passActors=(qaPassMask and 2)!=0
            val passEffects=(qaPassMask and 4)!=0
            val passHud=(qaPassMask and 8)!=0
            if(passActors && sceneMatchesRaster)p.vault?.art?.let { vault ->
                VaultMasonry.draw(vkFgBatch,vault,terrainCells,p.geology,p.lights,p.road?.scenery?.geology,
                    p.left,p.top,cols,p.x,p.y,originX,originY,u,detail?.vista ?: 800)
            }
            val groveHand=p.road?.roots?.groveHands(fieldArmed,p.road.duel)==true
            val work=p.toolWork?.takeIf {
                val kit=p.road?.scenery
                playHero && sceneMatchesRaster && !fieldArmed && p.road?.duel==false &&
                    it.live(p.road.session,controlsGeneration,buildModeRevision,p.clockTicks) &&
                    it.matchesTarget(p.target?.x,p.target?.y,p.progress) &&
                    it.placing==(p.guideMode!=Tile.AIR) && it.footing(p.grounded,p.clockTicks,p.x,p.y) &&
                    p.x==p.x0 && !p.exhausted &&
                    kit!=null && !kit.dead && !kit.riding && !kit.hooked && !kit.crouched && kit.guarding==0 &&
                    (p.leviathan?.evadeDirection ?: 0)==0 && (p.leviathan?.recovery ?: 0)==0
            }
            if(passActors)p.road?.scenery?.soil(vkFgBatch,mx,my,cx,cy,u,p.x,p.y,terrainCells,cols,rows,p.left,p.top,
                if(canAnimateField && !weatherMotionReduced)p.clockTicks else 0L,p.geology,
                if(sceneMatchesRaster)p.fires?.rooms.orEmpty() else emptyList())
            if(passActors && sceneMatchesRaster && p.road?.sites?.current?.code=='8') {
                val issued=vkFgBatch.attempted
                val emitted=vkFgBatch.count
                val dropped=vkFgBatch.dropped
                shownDrum=PitHoist.draw(vkFgBatch,p.road,terrainCells,p.geology,p.lights,p.left,p.top,
                    cols,p.x,p.y,originX,originY,u,if(canAnimateField && !weatherMotionReduced)
                        p.clockTicks else 0L,detail?.vista ?: 800,p.hoistWork)
                aion.architecture(vkFgBatch.attempted-issued,vkFgBatch.count-emitted,vkFgBatch.dropped-dropped)
            }
            val controls=resolvedControls()
            if(passActors) vkFgBatch.waylights.blight(p.road?.scenery?.blight,p.road?.wild)
            if(passEffects) Lanternfen.shadow(vkFgBatch,terrainCells,cols,p.left,p.top,p.lights,
                strataRef,originX,originY,u,width,height)

            // Keep the passes small enough for Android's runtime compiler.
            // Each reads the same immutable frame and appends to the same
            // ordered batch. There is still only one native submission.
            fun encodeWildlife() {
                // The pilot grate, lamp and stream sit in the open cuts.
                // Drawing them before the terrain pass buried the water.
                p.road?.scenery?.waterworks(vkFgBatch,mx,my,cx,cy,u,if(canAnimateField && !weatherMotionReduced)p.clockTicks else 0L)
                // Flora (wick reeds & steppe tufts)
                if(strataRef!=null && u>=14f) {
                    for(i in p.cells.indices) {
                        if(p.cells[i]!=Tile.MOSS.ordinal) continue
                        if(!p.index.exposedTop(p.cells,i)) continue
                        val col=i%cols; val row=i/cols
                        val wx=p.left+col; val wy=p.top+row
                        val datum=strataRef.elevation(col)
                        val tx=originX+col*u; val ty=originY+row*u
                        if(tx<-u || tx>width+u || ty<-u || ty>height+u) continue
                        if(p.road?.occupies(wx,wy)==true || vkFgBatch.waylights.covers(wx,wy)) continue
                        val reed=FenSurface.reed(wx,wy,datum,true,true)
                        if(reed>=0) {
                            val phase=if(canAnimateField) ((p.clockTicks/12+wx) and 1L).toInt() else 0
                            vkFgBatch.fen(FenArt.REED,reed+phase,tx,ty-u,u,u)
                        } else if(RegionClimate.at(wx)==Biome.LANTERNFEN && (wx+wy)%3!=0) {
                            vkFgBatch.fen(FenArt.REED,3+Math.floorMod(wx*31+wy,3),tx,ty-u*.68f,u,u*.68f)
                        }
                        val variant=SteppeSurface.variant(wx,wy,datum,true,true)
                        if(variant>=0) {
                            vkFgBatch.rect(tx+u*0.24f,ty-u*0.20f,tx+u*0.31f,ty+u*0.04f,0xff9cc79e.toInt())
                            vkFgBatch.rect(tx+u*0.62f,ty-u*0.16f,tx+u*0.69f,ty+u*0.04f,0xffb6d8a6.toInt())
                        }
                    }
                }
                // Exposed crystal veins & fitted installed lamps (hidden ore never drawn)
                for(vein in 0 until p.index.oreCount) {
                    val i=p.index.oreIndex(vein)
                    if(p.oreAppearance[i]==OreVisibility.HIDDEN) continue
                    val tx=mx+(p.left+i%cols+.5-cx).toFloat()*u
                    val ty=my+(p.top+i/cols+.5-cy).toFloat()*u
                    if(tx<-u || tx>width+u || ty<-u || ty>height+u) continue
                    if(p.oreAppearance[i]==OreVisibility.INSTALLED) {
                        vkFgBatch.rect(tx-u*0.22f,ty-u*0.28f,tx+u*0.22f,ty+u*0.28f,0xff3a2e4d.toInt())
                        vkFgBatch.rect(tx-u*0.14f,ty-u*0.18f,tx+u*0.14f,ty+u*0.18f,0xffffdfa0.toInt())
                        vkFgBatch.pixelDisc(tx,ty,u*0.52f,0x33ffd88c)
                    } else {
                        vkFgBatch.pixelDisc(tx,ty,u*0.24f,0xffe4a3ff.toInt())
                    }
                }
                // Wisps
                for(w in p.wisps) {
                    val tx=mx+(w.x-cx).toFloat()*u
                    val ty=my+(w.y-cy).toFloat()*u
                    if(tx<-u || tx>width+u || ty<-u || ty>height+u) continue
                    val before=if(BuildConfig.DEBUG) vkFgBatch.count else 0
                    vkFgBatch.pixelDisc(tx,ty,u*(if(w.settled) 0.42f else 0.28f),0x66ffe7a8)
                    vkFgBatch.pixelDisc(tx,ty,u*0.16f,0xfffff6d6.toInt())
                    if(BuildConfig.DEBUG && wispProbe!=null && vkFgBatch.count-before==4 &&
                        tx>=0f && tx<width && ty>=0f && ty<height) {
                        // Two complete discs, in a visible air cell. The low
                        // nibble is the actual light submitted to Vulkan.
                        val col=floor(w.x).toInt()-p.left
                        val row=floor(w.y).toInt()-p.top
                        if(col in 0 until cols && row in 0 until rows) {
                            val i=row*cols+col
                            if(terrainCells[i]==Tile.AIR.ordinal) {
                                ink.drawnWisps++
                                if(w.settled && (vkLightLevels[i].toInt() and 15)>=CaveLight.WISP) ink.litWisps++
                            }
                        }
                    }
                }
                // Landmark
                p.landmark?.let { mark ->
                    val lx=mx+(mark.x-cx).toFloat()*u; val ly=my+(mark.y-cy).toFloat()*u
                    if(lx>=-2*u && lx<=width+2*u && ly>=-u && ly<=height+u) {
                        vkFgBatch.rect(lx-u*0.32f,ly-u*0.95f,lx+u*0.32f,ly+u*0.12f,0xff6a5987.toInt())
                        vkFgBatch.rect(lx-u*0.16f,ly-u*0.78f,lx+u*0.16f,ly-u*0.44f,0xffeed9ff.toInt())
                    }
                }
                // Mirror Moths
                for(moth in p.moths) {
                    val x=mx+(moth.x-cx).toFloat()*u; val y=my+(moth.y-cy).toFloat()*u
                    if(x>=-u && x<=width+u && y>=-u && y<=height+u) {
                        val rest=moth.behavior==MothBehavior.SHELTER
                        val beat=if(canAnimateField && !rest) (p.clockTicks%12+moth.lanternX%4*3+24).rem(12L).toInt() else 0
                        val flap=beat/3
                        val art=FenArt.MOTH
                        if(!canAnimateField || !vkFgBatch.artReady || !vkFgBatch.canFitScene(2)) {
                            vkFgBatch.fen(art,flap,x-.42f*u,y-.31f*u,.84f*u,.62f*u)
                        } else {
                            // The original four painted frames carry the full flap.
                            // Keep their shared body seam fixed as the wing tips bank.
                            val phase=beat/12f
                            val left=.42f*u*(.72f+.28f*MirrorMothPose.wingSpread(phase,rest,false))
                            val right=.42f*u*(.72f+.28f*MirrorMothPose.wingSpread(phase,rest,true))
                            val s=(art.x+flap*(art.w+4))/512f
                            val middle=s+art.w/1024f
                            val top=art.y/512f
                            val bottom=top+art.h/512f
                            vkFgBatch.textured(x-left,y-.31f*u,x,y+.31f*u,s,top,middle,bottom,-1,LumenQuadBatch.TEX_SCENE)
                            vkFgBatch.textured(x,y-.31f*u,x+right,y+.31f*u,middle,top,s+art.w/512f,bottom,-1,LumenQuadBatch.TEX_SCENE)
                        }
                    }
                }
                vkFgBatch.holdForLater(LumenQuadBatch.OUTFIT_RESERVE)
                // Wildlife (Mosskippers & Glassbacks)
                if(p.road?.expedition!=true) for(animal in p.animals) {
                    val animOk=canAnimateField && (animal.species==Species.MOSSKIPPER || animal.species==Species.GLASSBACK)
                    val pos=if(animOk) p.animalMotion.visualX(animal,p.clockTicks,t) else animal.x.toDouble()
                    val x=mx+(pos+.5-cx).toFloat()*u
                    val y=my+(animal.ground-cy).toFloat()*u
                    if(x<-u || x>width+u || y<-u || y>height+u) continue
                    Lanternfen.animal(vkFgBatch,animal,p.animalMotion,if(motionContextCurrent) p.warning else null,
                        playerX,x,y,u,p.clockTicks,t,animOk)
                }
            }

            fun encodeSites(treeStart:Int,treeEnd:Int,wingLight:Boolean) {
                // Bell Below
                p.bell?.let { trial ->
                    val site=trial.site
                    if(site!=null && trial.state in BELL_VISIBLE) {
                        val bx=mx+(site.x+.5-cx).toFloat()*u
                        val by=my+(site.y+.50-cy).toFloat()*u
                        if(trial.state==BellState.TELLS) {
                            for(dir in -1..1 step 2) for(step in 0..BellBelow.LANE_REACH) {
                                val wx=site.x+step*dir; val c0=wx-p.left; val r0=site.y-p.top
                                if(c0 !in 0 until cols || r0 !in 0 until rows || p.cells[r0*cols+c0]!=Tile.AIR.ordinal) break
                                val ll=mx+(wx-cx).toFloat()*u
                                vkFgBatch.rect(ll,by-u*.28f,ll+u,by+u*.28f,if(trial.guardWindow) 0x55fce1a5 else 0x2cc8adff)
                            }
                        }
                        if(trial.state==BellState.QUIET){
                            val fade=((bellNoticeUntil-p.clockTicks)/180f).coerceIn(0f,1f)
                            val spread=if(canAnimateField && !weatherMotionReduced) (1f-fade)*1.75f else .6f
                            val ice=((fade*239).toInt() shl 24) or 0x9bffde
                            vkFgBatch.pixelDisc(bx,by,u*.25f,ice)
                            for(d in -1..1 step 2){
                                val px=bx+d*(spread+.35f)*u
                                vkFgBatch.rect(px-.12f*u,by-.045f*u,px+.12f*u,by+.045f*u,ice)
                                vkFgBatch.rect(px-.045f*u,by-.12f*u,px+.045f*u,by+.12f*u,ice)
                            }
                        }else vkFgBatch.pixelDisc(bx,by,u*0.58f,if(trial.guardWindow) 0xfffce1a5.toInt() else 0xffb392e8.toInt())
                    }
                }
                // Trail camps, seam face, echo, survey line, trail flags
                for(camp in p.camps) {
                    val x=mx+(camp.x-cx).toFloat()*u; val y=my+(camp.y-cy).toFloat()*u
                    vkFgBatch.rect(x+u*0.1f,y+u*0.35f,x+u*0.9f,y+u,0xff7a5b4e.toInt())
                    vkFgBatch.rect(x+u*0.35f,y+u*0.1f,x+u*0.65f,y+u*0.45f,0xffffc97a.toInt())
                }
                p.seamFace?.let { face ->
                    val x=mx+(face.x-cx).toFloat()*u; val y=my+(face.y-cy).toFloat()*u
                    vkFgBatch.strokeRect(x+u*.16f,y+u*.16f,x+u*.84f,y+u*.84f,(u*.07f).coerceAtLeast(2f),0xffa7d9e3.toInt())
                }
                p.echo?.let { mark ->
                    val x=mx+(mark.x+.5-cx).toFloat()*u; val y=my+(mark.y+.5-cy).toFloat()*u
                    vkFgBatch.strokeRect(x-u*.52f,y-u*.52f,x+u*.52f,y+u*.52f,2f*scale,0xffc4b8ff.toInt())
                }
                p.surveyLine?.let { line ->
                    val x=mx+(line.oreX-cx).toFloat()*u; val y=my+(line.oreY-cy).toFloat()*u
                    vkFgBatch.strokeRect(x+1f,y+1f,x+u-1f,y+u-1f,1.5f*scale,0xffd7bfff.toInt())
                }
                for(pin in p.pins) {
                    val x=mx+((pin.x+.5-cx)*u).toFloat(); val y=my+((pin.y+.65-cy)*u).toFloat()
                    if(x<-u || y<-u || x>width+u || y>height+u) continue
                    vkFgBatch.rect(x-u*0.04f,y-u*0.8f,x+u*0.04f,y,0xffcbb8e6.toInt())
                    vkFgBatch.rect(x,y-u*0.8f,x+u*0.38f,y-u*0.48f,if(p.route?.mark==pin) 0xffffd880.toInt() else 0xff9ecae1.toInt())
                }
                if(sceneMatchesRaster && vkFgBatch.canFitScene(VelvetdeepArt.LIMIT+1))
                    ink.velvetDrawn=p.road?.velvet?.paint(vkFgBatch,vkBgBatch,treeStart,treeEnd,
                        mx,my,cx,cy,u,canAnimateField && !weatherMotionReduced)==true
                if(ink.velvetDrawn && clearingReady) p.road?.velvet?.let { home ->
                    ink.mycelithFrame=FungalClearing.draw(vkFgBatch,home,mx,my,cx,cy,u,p.clockTicks,
                        playerX,playerY,canAnimateField && !weatherMotionReduced)
                    if(ink.mycelithFrame>=0)clearingSeen=true
                }
                // Release only the linked moths from the accepted tree stream.
                if(wingLight && sceneMatchesRaster)vkFgBatch.rect(0f,0f,0f,0f,0,9)
                // Draw lit caps after the fog and before the Hero. Dark
                // colonies still belong to the distant cave wall.
                if(sceneMatchesRaster)p.road?.chandelier?.takeIf { it.stage>0 || it.pan }?.let { cap ->
                    val beforeCap=vkFgBatch.count
                    cap.draw(vkFgBatch,mx,my,cx,cy,u,canAnimateField && !weatherMotionReduced,cap.mural)
                    if(BuildConfig.DEBUG && vkFgBatch.count>beforeCap)ink.chandelierStage=cap.stage
                    cap.drawWell(vkFgBatch,mx,my,cx,cy,u,playerY,canAnimateField && !weatherMotionReduced)
                }
                if(sceneMatchesRaster)p.road?.scenery?.storm?.draw(vkFgBatch,mx,my,cx,cy,u,
                    canAnimateField && !weatherMotionReduced)
                if(sceneMatchesRaster)p.road?.comb?.draw(vkFgBatch,mx,my,cx,cy,u,canAnimateField && !weatherMotionReduced)
                if(sceneMatchesRaster)p.road?.echo?.draw(vkFgBatch,mx,my,cx,cy,u,canAnimateField && !weatherMotionReduced)
                if(sceneMatchesRaster)p.road?.understory?.let { bed ->
                    if(bed.drawPair(vkFgBatch,mx,my,cx,cy,u,canAnimateField && !weatherMotionReduced,playerX,playerY) &&
                        BuildConfig.DEBUG) {
                        ink.understoryStage=bed.stage
                        ink.understoryDir=bed.dir
                    }
                }
                if(sceneMatchesRaster)p.road?.belfry?.draw(vkFgBatch,mx,my,cx,cy,u,canAnimateField && !weatherMotionReduced)
                if(sceneMatchesRaster)p.road?.choir?.let { hall ->
                    if(ChorusglassArt.draw(vkFgBatch,mx,my,cx,cy,u,hall,canAnimateField && !weatherMotionReduced)
                        && BuildConfig.DEBUG)ink.choirStage=hall.stage
                }
                p.vault?.art?.draw(vkFgBatch,cx,cy,mx,my,u,p.clockTicks,canAnimateField && !weatherMotionReduced)
                if(sceneMatchesRaster) {
                    val house=p.road?.house
                    val animate=canAnimateField && !weatherMotionReduced
                    Bankwatch.draw(vkFgBatch,house,mx,my,cx,cy,u,animate,playerX,playerY,p.clockTicks,
                        terrainCells,p.geology,p.left,p.top,cols,p.road?.scenery?.geology,p.x,p.y)
                    val beforeKite=if(BuildConfig.DEBUG) vkFgBatch.count else 0
                    Rusk.draw(vkFgBatch,house,mx,my,cx,cy,u,animate,playerX,playerY,p.clockTicks)
                    if(BuildConfig.DEBUG)ink.roostQuads=vkFgBatch.count-beforeKite
                }
                vkFgBatch.holdForLater(LumenQuadBatch.CURSOR_RESERVE)
            }

            fun encodeHero(harvest:Shearlight?,tide:TrailPose?) {
                // Binding 1 keeps the same 32 × 48 character and feet anchor.
                val kit=p.road?.scenery
                val guarded=GuardMotion.takesHands(kit)
                val editing=p.progress>0 && !guarded
                val fieldPose=TrailPose.choose(kit,p.grounded,editing,p.x!=p.x0,p.clockTicks,playHero,
                    p.leviathan,p.road?.wild)
                val actionPose=Highline.stance(fieldPose,kit,p.x,p.y,p.x-p.x0,p.y-p.y0,p.grounded,p.clockTicks,
                    playHero && sceneMatchesRaster && p.progress<=0 && !p.exhausted && !groveHand &&
                    p.road?.expedition==true && !p.road.duel)
                val spear=fieldArmed && kit!=null && kit.worn.hasKit(1) && !kit.dead && !kit.riding &&
                    !kit.crouched && !kit.hooked && kit.guarding==0 && p.progress<=0 && p.guideMode==Tile.AIR
                val through=Slipwake.thrust(actionPose,kit,p.leviathan,
                    spear && playHero && sceneMatchesRaster && p.grounded && !p.exhausted &&
                        !groveHand && p.road?.expedition==true && !p.road.duel)
                val wakeHit=through!=actionPose
                val reach=Longpoint.stance(through,spear,p.x!=p.x0,p.grounded,playHero,p.leviathan,p.spearHit)
                val point=Shorthaft.stance(reach,spear && !groveHand && !p.exhausted,p.grounded,
                    playHero && sceneMatchesRaster && p.road?.expedition==true && !p.road.duel,
                    p.leviathan,kit)
                val maul=fieldArmed && playHero && sceneMatchesRaster && kit!=null &&
                    kit.worn.hasKit(16) && !kit.dead && !kit.riding && !kit.crouched && !kit.hooked &&
                    kit.guarding==0 && kit.castWord==0 && !p.exhausted && p.progress<=0 &&
                    p.road?.duel==false && p.guideMode==Tile.AIR && !groveHand
                val bladeReady=fieldArmed && playHero && sceneMatchesRaster && !groveHand &&
                    !p.exhausted && p.grounded && p.progress<=0 && p.guideMode==Tile.AIR &&
                    p.road?.expedition==true && !p.road.duel
                val slash=Silkcut.stance(point,kit,p.leviathan,bladeReady)
                val cut=Crosscut.stance(slash,kit,p.leviathan,bladeReady)
                val snared=Snare.caught(kit,p.leviathan,bladeReady)
                val hook=Snare.stance(cut,snared,p.leviathan?.recovery ?: 0)
                val vault=if(sceneMatchesRaster && fieldArmed && p.grounded && !p.exhausted &&
                    p.progress<=0 && p.guideMode==Tile.AIR && !groveHand && p.road?.duel==false)
                    Bellvault.active(kit) else 0
                val strike=Bellvault.pose(vault,p.leviathan?.recovery ?: 0,playHero)
                    ?: AnvilStroke.stance(hook,maul && p.grounded && p.x==p.x0,p.leviathan,p.maulHit)
                // The firing vector is sealed by the actual command. Never
                // steer a released bow with the next thumb sample.
                val skirl=Skirl.side(kit,p.leviathan)
                val release=if(fieldArmed && playHero && sceneMatchesRaster &&
                    kit!=null && !kit.dead && !kit.riding && !kit.hooked && !kit.crouched &&
                    kit.guarding==0 && kit.castWord==0 && !p.exhausted && p.progress<=0 &&
                    p.road?.duel==false && p.guideMode==Tile.AIR && p.leviathan!=null &&
                    (p.leviathan.evadeDirection==0 || skirl!=0))
                    p.fletching?.pose(p.road.session,p.clockTicks,kit.worn,p.leviathan.recovery) else null
                val loose=release?.takeIf { strike==TrailPose.LUNGE || strike==TrailPose.COIL ||
                    (strike==TrailPose.SKID && skirl!=0) }
                val flight=SurveyorAnimation.flightForContext(p.flight,motionContextCurrent)
                // A held direction carries straight out of the landing after
                // contact. A stationary Hero can take the full six-tick breath.
                val settling=flight==SurveyorFlight.Pose.LAND && (p.x==p.x0 || p.landingAge<=1)
                val cast=SpellSpindle.layer(strike,kit,playHero && sceneMatchesRaster &&
                    p.grounded && p.x==p.x0 && !p.exhausted && p.progress<=0 && p.guideMode==Tile.AIR &&
                    !groveHand && p.road?.expedition==true && (p.road.duel || fieldArmed),
                    p.road?.duel==true,p.spindle,p.leviathan)
                val recurve=Recurve.layer(cast,kit,playHero && sceneMatchesRaster &&
                    p.road?.wild?.get(14)==1 && p.grounded && p.x==p.x0 && !p.exhausted &&
                    !settling && p.progress<=0 && p.guideMode==Tile.AIR && !groveHand &&
                    (p.leviathan?.evadeDirection ?: 0)==0)
                val base=work?.pose(p.clockTicks) ?: loose ?: HeroStride.layer(recurve,kit,p.grounded,p.progress>0,
                    p.x-p.x0,p.gaitPhase,t.toDouble(),p.clockTicks,playHero,settling,p.road?.nightjar)
                val lift=Kestrel.layer(base,p.road?.nightjar,playHero && sceneMatchesRaster &&
                    !p.grounded && !p.exhausted && !groveHand && release==null &&
                    kit?.castWord==0 && kit.guarding==0 && p.road?.expedition==true && !p.road.duel &&
                    (p.leviathan?.evadeDirection ?: 0)==0 && (p.leviathan?.recovery ?: 0)==0)
                val jumpBody=Arcfall.layer(lift,kit,flight,p.landingAge,p.y-p.y0,
                    playHero && p.road?.expedition==true && !p.road.duel &&
                    p.progress<=0 && !p.exhausted && (release!=null || (p.leviathan?.recovery ?: 0)==0) &&
                    (p.leviathan?.evadeDirection ?: 0)==0)
                val descent=Downstep.layer(jumpBody,kit,p.descent,
                    flight==SurveyorFlight.Pose.FALL && sceneMatchesRaster && playHero &&
                    !p.grounded && !p.floorContact && !groveHand && work==null && release==null &&
                    p.guideMode==Tile.AIR && !editing)
                val sailing=Sailstep.layer(descent,kit,p.sailing && playHero &&
                    sceneMatchesRaster && !p.grounded && !p.floorContact &&
                    !groveHand && work==null && release==null && p.guideMode==Tile.AIR && !editing &&
                    p.road?.expedition==true && !p.road.duel && !p.exhausted &&
                    (p.leviathan?.evadeDirection ?: 0)==0 && (p.leviathan?.recovery ?: 0)==0)
                val defended=GuardMotion.layer(sailing,kit,p.leviathan?.riposte ?: 0,p.hurtAge,
                    playHero && sceneMatchesRaster && p.grounded && p.x==p.x0 &&
                    p.road?.expedition==true && !editing && p.guideMode==Tile.AIR &&
                    !p.exhausted && !groveHand)
                val wade=if(playHero && sceneMatchesRaster && kit?.ford!=null &&
                    release==null && work==null && !groveHand && !p.exhausted && p.progress<=0 &&
                    p.road?.expedition==true && !p.road.duel && kit.castWord==0 && kit.guarding==0 &&
                    !kit.dead && !kit.crouched && !kit.riding && !kit.hooked &&
                    (p.leviathan?.recovery ?: 0)==0 && (p.leviathan?.evadeDirection ?: 0)==0)
                    kit.ford.layer(defended,p.x,p.y,p.grounded,p.x-p.x0,p.y-p.y0,p.gaitPhase,t.toDouble(),p.clockTicks)
                    else defended
                val body=Lowstep.layer(wade,kit,p.grounded,playerX,p.x-p.x0,p.y-p.y0,p.clockTicks,
                    playHero && sceneMatchesRaster && !groveHand && !p.exhausted &&
                    work==null && release==null && p.progress<=0 && p.guideMode==Tile.AIR &&
                    p.road?.expedition==true && !p.road.duel &&
                    (p.leviathan?.recovery ?: 0)==0 && (p.leviathan?.evadeDirection ?: 0)==0)
                val bow=release?.takeIf { body.archery || body.gait || body.arcfall }
                // Use only the ordinary dry gait. A tool, a landing, an aimed
                // shot or another field action owns its first eligible frame.
                val walking=playHero && sceneMatchesRaster && !settling && !groveHand &&
                    p.grounded && !p.exhausted && p.progress<=0 && work==null &&
                    p.road?.expedition==true && !p.road.duel && p.guideMode==Tile.AIR &&
                    release==null && (p.leviathan?.evadeDirection ?: 0)==0 &&
                    (p.leviathan?.recovery ?: 0)==0
                val pivot=PivotStep.roll(body,p.pivotFrame,p.x-p.x0,kit,walking,
                    p.pivotTravel,p.turning,t.toDouble())
                val stepped=PivotStep.rise(pivot,p.stepFrame,kit,walking && p.floorContact)
                val travel=Windrunner.layer(stepped,kit,walking && p.sprinting && p.floorContact)
                val offDuty=canAnimateField && sceneMatchesRaster &&
                    !settling && !groveHand && work==null && release==null && !fieldArmed &&
                    p.guideMode==Tile.AIR && mode==Tile.AIR && armedCamp==null &&
                    Tallow.quiet(controls) && atPlayerCamera()
                val quiet=if(Tallow.exposed(p.shelter))
                    Tallow.rain(travel,p.idleAge,kit,offDuty && !weatherMotionReduced)
                    else Tallow.layer(travel,p.idleAge,kit,offDuty)
                val slip=Slipwake.travel(quiet,kit,p.leviathan,playHero && sceneMatchesRaster &&
                    p.grounded && !p.exhausted && !groveHand && work==null && release==null &&
                    p.progress<=0 && p.road?.expedition==true && !p.road.duel)
                val fallen=kit?.dead==true && p.road?.expedition==true
                val wickStep=if(fallen || p.lastwick!=null)Lastwick.frame(p.lastwick,fallen,
                    canAnimateField && sceneMatchesRaster,Tallow.quiet(controls) && work==null &&
                        !groveHand && p.progress<=0 && !p.exhausted && mode==Tile.AIR &&
                        release==null && tide==null && p.guideMode==Tile.AIR,System.nanoTime()) else -1
                val wing=Wingover.caught(kit,p.leviathan,p.road?.nightjar,
                    sceneMatchesRaster && fieldArmed && !p.grounded && !p.exhausted &&
                    p.progress<=0 && p.guideMode==Tile.AIR && !groveHand && !fallen && wickStep<0 &&
                    work==null && release==null && harvest==null && tide==null &&
                    p.road?.expedition==true && !p.road.duel)
                val composed=if(wickStep>=0)TrailPose.entries[TrailPose.LASTWICK_0.ordinal+wickStep]
                    else if(wing!=null) Wingover.pose(if(playHero)
                        p.leviathan?.recovery ?: 0 else 11)
                    else harvest?.pose(p.clockTicks) ?: tide ?: Arcfall.stride(slip,p.x-p.x0,if(bow!=null)p.fletching?.left else null)
                val onFoot=HeroMotion.essential(composed,reduceAmbientMotion)
                val sx=mx+(playerX-cx).toFloat()*u
                val center=my+(playerY-cy).toFloat()*u
                val mounted=sceneMatchesRaster && kit!=null && kit.riding && !kit.dead &&
                    !kit.hooked && !p.exhausted && p.road?.expedition==true && wickStep<0
                val hoof=if(mounted)Bridle.hoof(center,originY,u,p.y-p.top,p.grounded && p.floorContact) else center
                val saddle=if(mounted)Bridle.frame(p.grounded,p.x-p.x0,p.y-p.y0,p.gaitPhase,
                    t.toDouble(),p.clockTicks,flight,p.landingAge,playHero,reduceAmbientMotion) else -1
                val pass=Courser.read(kit,p.leviathan?.recovery ?: 0,mounted && playHero &&
                    onFoot==TrailPose.NORMAL && work==null && p.progress<=0 && !groveHand)
                val rideLeft=if(pass!=0)pass<0 else playerFacesLeft
                if(mounted)ink.mountedDrawn=BridleArt.draw(vkFgBatch,sx,hoof,u,rideLeft,saddle)
                // A paid tool or strike keeps its hand and direction on
                // the very first frame. Ordinary travel takes the reins.
                val pose=if(ink.mountedDrawn && pass!=0)Courser.pose(pass)
                    else if(ink.mountedDrawn && onFoot==TrailPose.NORMAL && work==null &&
                    p.progress<=0 && !groveHand && kit?.guarding==0)Bridle.pose(saddle) else onFoot
                val faceLeft=when {
                    wing!=null -> (kit?.castX ?: 0)<0
                    pose.bridle || pose.courser -> rideLeft
                    pose.slip -> p.leviathan?.evadeDirection== -1
                    pose.lastwick -> playerFacesLeft
                    pose.shear && harvest!=null -> harvest.left
                    work!=null -> work.facesLeft(playerFacesLeft)
                    bow!=null -> p.fletching?.left ?: playerFacesLeft
                    pose.spell -> SpellSpindle.facing(kit?.castWord ?: 0,p.spindle,playerFacesLeft)
                    pose.bellvault -> vault<0
                    pose.maul -> p.maulHit?.left ?: playerFacesLeft
                    pose.tidehand -> ((kit?.tide?.get(27) ?: 0) ushr 12 and 7)<2
                    pose.recurve && kit!=null -> Recurve.left(kit,pose,playerFacesLeft)
                    pose.snare -> (kit?.castX ?: 0)<0
                    pose.swimming && p.x!=p.x0 -> p.x<p.x0
                    pose.windrun -> p.x<p.x0
                    pose.highstep -> p.stepLeft
                    pose.pivot -> p.pivotLeft
                    pose.lowstep && p.x!=p.x0 -> p.x<p.x0
                    pose.highline -> Highline.left(kit,p.x,playerFacesLeft)
                    pose.shorthaft || pose.silk || pose.crown || pose.crosscut -> (kit?.castX ?: 0)<0
                    pose.spear && wakeHit -> (kit?.castX ?: 0)<0
                    pose.spear && sceneMatchesRaster && p.spearHit!=null -> p.spearHit.facing(p.x,playerFacesLeft)
                    else -> pose.facesLeft(playerFacesLeft,p.leviathan)
                }
                val sFrame=SurveyorAnimation.frame(
                    p.clockTicks,p.x!=p.x0,!p.grounded,editing && mode==Tile.AIR,
                    HeroMotion.baseFrames(playHero,reduceAmbientMotion,p.x!=p.x0,!p.grounded,editing,settling),flight,p.landingAge)
                // The body clears the lip before it moves across it. Keep
                // camera interpolation, never interpolate boots through rock.
                val sy=if(ink.mountedDrawn)Bridle.riderY(hoof,u,saddle)
                    else if(p.grounded && p.floorContact && (p.y==p.y0 || pose.highstep) && kit?.riding!=true && p.road?.expedition==true)
                    TrailPose.plantedY(center,originY,u,p.y-p.top,sFrame) else center
                if(spear && canAnimateField && sceneMatchesRaster && p.spearHit!=null)
                    p.spearHit.mark(vkFgBatch,mx,my,cx,cy,u,p.leviathan?.recovery ?: 0)
                if(!pose.lastwick && maul && !weatherMotionReduced)
                    p.maulHit?.wave(vkFgBatch,mx,my,cx,cy,u,p.leviathan?.recovery ?: 0)
                if(!pose.lastwick && bow!=null && !weatherMotionReduced)
                    p.fletching?.burst?.draw(vkFgBatch,mx,my,cx,cy,u,p.clockTicks)
                if(pose.highline && kit!=null)ink.chainDrawn=Highline.chain(vkFgBatch,pose,kit,faceLeft,
                    sx,center,sy,u,playerX,playerY)
                if(!pose.lastwick && tide!=null && kit!=null)kit.drawCast(vkFgBatch,mx,my,cx,cy,u,p.x,p.y,
                    if(!canAnimateField || weatherMotionReduced)0L else p.clockTicks,vkTerrainIds,p.left,p.top,cols,tide,sx,sy)
                if(BuildConfig.NIGHTFALL && passHud && p.road?.duel==true)
                    ink.castDrawn=Corolla.behind(vkFgBatch,kit,sx,center,u,playerX,playerY)
                if(pose.bellvault)
                    Bellvault.lift(vkFgBatch,pose,sx,sy,u,faceLeft,canAnimateField && !weatherMotionReduced)
                if(pose.kestrel && !weatherMotionReduced)
                    Kestrel.seeds(vkFgBatch,pose,p.road?.nightjar,sx,sy,u,faceLeft)
                if(pose.gait && sceneMatchesRaster && canAnimateField && !weatherMotionReduced &&
                    p.grounded && p.floorContact && p.y==p.y0 && kit?.ford==null)
                    Windrunner.tread(vkFgBatch,pose,faceLeft,sx,sy,u,playerX,playerY,
                        p.layers.masked,p.left,p.top,cols,p.x-p.x0,p.gaitPhase,t.toDouble(),
                        Tallow.exposed(p.shelter))
                if(pose.slip && !weatherMotionReduced)
                    Slipwake.dust(vkFgBatch,pose,p.leviathan,sx,sy,u,kit?.ford!=null)
                val beforeHero=vkFgBatch.count
                vkFgBatch.surveyor(sFrame,sx,sy,u,faceLeft,pose)
                if(vkFgBatch.count>beforeHero) {
                    ink.heroSlot=pose.slot
                    ink.heroBase=sFrame
                    ink.heroMoving=p.grounded && p.x!=p.x0
                    ink.heroLive=playHero
                }
                val holding=kit!=null && (kit.worn!=0 || pose.tidehand) && (!kit.dead || pose.lastwick) &&
                    kit.outfit(vkFgBatch,sx,sy,u,faceLeft,sFrame,
                        editing || (!guarded && (groveHand || (p.guideMode!=Tile.AIR && !pose.tidehand))),
                        p.road?.wild,playHero,pose,
                        p.leviathan?.takeIf {
                            (p.grounded || pose.airborne) && !kit.riding && !kit.hooked && kit.guarding==0 && it.evadeDirection==0
                        }?.recovery ?: 0,if(bow!=null)p.fletching else null,bow,wing=wing!=null)
                if(holding && wing!=null && canAnimateField && !weatherMotionReduced)
                    WingoverLine.draw(vkFgBatch,pose,wing,p.leviathan?.recovery ?: 0,faceLeft,
                        sx,sy,mx,my,cx,cy,u)
                if(pose.courser && holding && Courser.broke(pass) && !weatherMotionReduced)
                    Courser.flare(vkFgBatch,pose,sx,sy,u,faceLeft)
                if(pose.shear && harvest!=null && !weatherMotionReduced)
                    ShearlightArt.draw(vkFgBatch,harvest,pose,p.clockTicks,sx,sy,u,p.x,p.y)
                if(pose.recurve && kit!=null && !weatherMotionReduced)
                    Recurve.ring(vkFgBatch,pose,kit,sx,sy,u,faceLeft)
                if(holding && bow!=null && skirl!=0 && !weatherMotionReduced)
                    Skirl.fan(vkFgBatch,pose,bow.tilt,p.leviathan?.recovery ?: 0,skirl,sx,sy,u,faceLeft)
                if(holding && bow!=null && p.fletching?.weapon==26) {
                    val pin=Rainpin.side(kit,p.leviathan)
                    if(pin!=0)RainpinArt.draw(vkFgBatch,pose,bow.tilt,p.leviathan?.recovery ?: 0,
                        pin,sx,sy,u,faceLeft,weatherMotionReduced)
                }
                if(holding && pose.crosscut && !weatherMotionReduced) {
                    val word=kit?.castX ?: 0
                    if(kotlin.math.abs(word) in 1301..1303)
                        RepriseGlint.draw(vkFgBatch,pose,word,sx,sy,u,faceLeft)
                    else CrosscutGlint.draw(vkFgBatch,pose,word,sx,sy,u,faceLeft)
                }
                if(holding && pose.snare && snared!=null && !weatherMotionReduced)
                    Snare.line(vkFgBatch,pose,snared,p.leviathan?.recovery ?: 0,faceLeft,
                        sx,sy,mx,my,cx,cy,u)
                if(wakeHit && !weatherMotionReduced)
                    Slipwake.flash(vkFgBatch,pose,p.leviathan,sx,sy,u,faceLeft)
                if(pose.shorthaft && !weatherMotionReduced)
                    Shorthaft.sparks(vkFgBatch,pose,sx,sy,u,faceLeft)
                if((pose.wading || pose.slip) && !weatherMotionReduced)
                    kit?.ford?.wake(vkFgBatch,pose,sx,sy,mx,my,cx,cy,u,faceLeft,p.clockTicks)
                val rang=sceneMatchesRaster && p.road?.expedition==true && !p.road.duel &&
                    p.grounded && !p.exhausted && (p.leviathan?.evadeDirection ?: 0)==0 &&
                    Hushbell.draw(vkFgBatch,kit,p.leviathan?.recovery ?: 0,sx,sy,u,weatherMotionReduced)
                if(pose.spell && !weatherMotionReduced && !rang) {
                    if(p.spindle?.needle==true && p.road?.duel==false)
                        NeedleArt.draw(vkFgBatch,pose,sx,sy,u,faceLeft)
                    else SpellSpindle.thread(vkFgBatch,pose,kit?.castWord ?: 0,sx,sy,u,faceLeft)
                }
                if(pose.buckler && !weatherMotionReduced && kit?.worn?.hasKit(6)==true)
                    GuardMotion.glint(vkFgBatch,pose,p.leviathan?.riposte ?: 0,sx,sy,u,faceLeft)
                val drawnTool=when {
                    work==null -> false
                    pose.sounding -> SoundingArt.draw(vkFgBatch,pose,sx,sy,u,faceLeft,work.upgraded)
                    pose.zenith -> ZenithArt.draw(vkFgBatch,pose,sx,sy,u,faceLeft,work.upgraded)
                    else -> pose.toolStep>=0 && WorkToolArt.draw(vkFgBatch,
                        sx+(if(faceLeft)-1f else 1f)*(11.5f+pose.handX)*u/32f,
                        sy+(.5f+pose.handY)*u/32f,u,faceLeft,pose.toolStep,work.axe,work.upgraded)
                }
                val groveAxe=!guarded && work==null && groveHand && (p.road?.roots?.p?.get(9) ?: 0)>0
                if(!pose.lastwick && !drawnTool && work?.axe==true) {
                    WorkToolArt.hatchet(vkFgBatch,sx+(if(faceLeft)-1f else 1f)*(11.5f+pose.handX)*u/32f,
                        sy+(.5f+pose.handY)*u/32f,u,faceLeft,work.upgraded)
                } else if(!guarded && !pose.lastwick && !pose.shear && !pose.slip && !pose.swimming && !pose.bridle && !drawnTool && !groveAxe && !holding && !pose.rope && !pose.combat && !pose.lowstep && !pose.tidehand &&
                    p.guideMode==Tile.AIR && vkFgBatch.canFitScene(1)) Lanternfen.pick(vkFgBatch,
                    sx+u*(if(faceLeft)-Sailstep.pickX(pose) else Sailstep.pickX(pose))/32f,
                    sy+u*Sailstep.pickY(pose)/32f,u,faceLeft,
                    p.upgraded,if(pose.alive)SurveyorStride.Pose.NEUTRAL else p.strideAfter,p.progress,playHero)
            }

            if(passActors) {
                encodeWildlife()
                val harvest=p.shearlight?.takeIf {
                    playHero && sceneMatchesRaster && groveHand && work==null && p.progress<=0 &&
                        p.grounded && !p.exhausted && p.guideMode==Tile.AIR && mode==Tile.AIR &&
                        p.road!=null && it.live(p.road.session,controlsGeneration,buildModeRevision,
                            p.rasterEpoch,p.clockTicks,p.x,p.y) && Tallow.quiet(controls)
                }
                p.road?.roots?.hands(vkFgBatch,mx,my,cx,cy,u,p.x,p.y,if(playHero)p.clockTicks else 0L,work,groveHand && harvest==null)
                val tide=p.road?.roots?.takeIf { it.tide!=null }?.let { gear ->
                    Tidehand.pose(gear,p.grounded,motionContextCurrent && sceneMatchesRaster &&
                        p.road.expedition && !p.road.duel && !p.exhausted && p.x==p.x0 &&
                        p.progress<=0 && work==null && !groveHand && (gear.page==3 || p.guideMode==Tile.AIR) &&
                        (p.leviathan?.recovery ?: 0)==0 && (p.leviathan?.evadeDirection ?: 0)==0 &&
                        vkFgBatch.canFitScene(117),animate=canAnimateField)?.takeIf {
                            Tidehand.visible(gear,vkTerrainIds,p.left,p.top,cols,p.x,p.y,mx,my,cx,cy,u)
                        }
                }
                p.road?.manifestation(vkFgBatch,mx,my,cx,cy,u,p.x,p.y,
                    if(canAnimateField && !weatherMotionReduced)p.clockTicks else 0L,
                    vkTerrainIds,p.left,p.top,cols,tide!=null)
                p.road?.encode(vkFgBatch,mx,my,cx,cy,u,p.flumeDatum,if(canAnimateField) p.clockTicks else 0L)
                encodeSites(treeStart,treeEnd,wingLight)
                encodeHero(harvest,tide)
            }

            // FG layer — EFFECTS, LIGHTING, RAIN, RETICLE, PREVIEW (bit 2)
            val campAction=armedCamp
            val stepBusy=stepLease.blocksOrdinary(aimRise)
            val wispArmed=campAction==CampAction.WISP && !menuGate.open
            val drawMode=mode
            val tree=if(BuildConfig.NIGHTFALL && !stepBusy && campAction==null && !menuGate.open && atPlayerCamera())
                groveAim(p,controls) else null
            // The thumb can reverse between simulation ticks. Validate only
            // an active pick against the immutable frame, never query JNI.
            val pickTarget=when {
                !BuildConfig.NIGHTFALL || controls.locked || fieldArmed || p.road?.duel==true -> p.target
                p.target==null || tree!=null || !controls.aimActive || drawMode!=Tile.AIR || stepBusy || campAction!=null -> null
                else -> targeted(controls,p.x,p.y,true,{ tx,ty -> toolCell(p,tx,ty) },cursor.miningPath)
            }
            val heldVisible=p.heldBuild?.let { preview ->
                controlProfile.holdBuildAim && currentHoldScope(holdScope()) &&
                    heldBuildWorker?.shows(preview,holdScope(),p.clockTicks)==true
            }==true
            val building=p.build?.takeIf {
                !menuGate.open && (if(p.heldBuild!=null) heldVisible else controls.aimActive) &&
                    atPlayerCamera() && campAction==null && !stepBusy && it.material==drawMode && it.generation==controlsGeneration &&
                    p.matchesPreview(controls,it)
            }
            drawnHeldStamp=null
            if(passEffects) {
                vkFgBatch.holdForLater(LumenQuadBatch.CURSOR_RESERVE)
                // Rain streaks (sky-occluded per tile)
                val rainStreaks=detail?.drops(cosmeticTier,weatherMotionReduced)
                    ?: cosmeticTier.rainStreaks(weatherMotionReduced)
                Lanternfen.rain(vkFgBatch,p.rainWindow,p.index,rainStreaks,width,height,scale,
                    p.clockTicks,cx,cy,u,p.left,p.top,detail?.rainInk ?: 2)
                // The real mining receipt owns both halves of the fall.
                if(canAnimateField && !weatherMotionReduced && sceneMatchesRaster && atPlayerCamera()) {
                    val reward=p.seamNote
                    val age=reward?.pairedAge(p.clockTicks,controlsGeneration,buildModeRevision) ?: -1
                    if(reward!=null && age>=0)KnellArt.draw(vkFgBatch,
                        mx+(reward.x+.5-cx).toFloat()*u,my+(reward.y+.5-cy).toFloat()*u,
                        u,age,reward.ore==MinedOre.IRON)
                }
                // Mining chips
                if(canAnimateField && atPlayerCamera()) p.miningChips?.let { burst ->
                    val age=burst.ageAt(p.clockTicks,controlsGeneration,buildModeRevision)
                    if(age!=null) {
                        val bx=mx+(burst.x+.5-cx).toFloat()*u; val by=my+(burst.y+.5-cy).toFloat()*u
                        val flecks=detail?.chips ?: 4
                        repeat(flecks) { k ->
                            val ox=(k-(flecks-1)*.5f)*u*0.18f*(1f+age*0.2f)
                            val oy=(age*age*0.08f-0.25f)*u
                            vkFgBatch.rect(bx+ox-3f,by+oy-3f,bx+ox+3f,by+oy+3f,colors[burst.material.ordinal])
                        }
                    }
                }
                vkFgBatch.holdForLater(0)
                // Target reticle & mining progress bar
                pickTarget?.takeUnless { stepBusy || campAction!=null }?.let { d ->
                    val x=mx+(d.x-cx).toFloat()*u; val y=my+(d.y-cy).toFloat()*u
                    vkFgBatch.strokeRect(x+2f,y+2f,x+u-2f,y+u-2f,(2f*scale).coerceAtLeast(2f),0xfff2c68b.toInt())
                    if(p.progress>0f && d==p.target) {
                        vkFgBatch.rect(x+2f,y+u-5f*scale,x+u-2f,y+u-2f*scale,0xaa1a1428.toInt())
                        vkFgBatch.clampedFill(x+2f,y+u-5f*scale,x+u-2f,y+u-2f*scale,p.progress,0xfff2c68b.toInt())
                    }
                }
                if(stepBusy && stepUsable() && hasWindowFocus() && !p.exhausted && p.saveNotice==null) {
                    val scope=stepScope()
                    val step=p.step
                    if(step!=null && step.scope==scope && step.arm===stepLease.forPreview() &&
                        p.wildlifeMenu==scope.menu && p.wildlifeViewport==scope.viewport &&
                        controls.aimActive && abs(controls.aimX)>=.22) {
                        val f=step.footprint
                        val aim=targeted(controls,p.x,p.y,false,{ tx,ty -> toolCell(p,tx,ty) })
                        if(aim!=null && aim.x==f.x && aim.y==f.y && (controls.aimX<0)==(f.direction<0) &&
                            ConstructionGhost.step(vkFgBatch,mx+(f.x-cx).toFloat()*u,my+(f.y-cy).toFloat()*u,
                                u,f.direction,width,playTouchHeight(height,dockTop,scale),step.status==SwitchbackStatus.READY)) {
                            shownStep=step
                        }
                    }
                    if(stepLease.forPreview()!=null) {
                        lastStepScope=scope
                        lastStepHint=shownStep?.let { stepStatusText(it.status) } ?: "Step · aim left or right in clear view"
                    }
                } else if(campAction==CampAction.BUILD) {
                    liveCampPreview(p,controls)?.let { camp ->
                        val left=camp.placement.left
                        if(ConstructionGhost.camp(vkFgBatch,mx+(left.x-cx).toFloat()*u,my+(left.y-cy).toFloat()*u,
                            u,width,playTouchHeight(height,dockTop,scale),camp.placement.status==CampBuildStatus.READY))
                            shownCamp=camp
                    }
                }
                // Stamp only a complete placement preview outside the HUD reserve.
                building?.takeIf { vkFgBatch.canFitScene(if(it.status==PlacementStatus.READY)5 else 14) }?.let {
                    shownBuild=it
                    val x=mx+(it.cell.x-cx).toFloat()*u; val y=my+(it.cell.y-cy).toFloat()*u
                    val col=if(it.status==PlacementStatus.READY) 0xff9ee8be.toInt() else 0xfff59082.toInt()
                    vkFgBatch.strokeRect(x+3f,y+3f,x+u-3f,y+u-3f,(2.5f*scale).coerceAtLeast(2f),col)
                    if(it.status==PlacementStatus.READY) {
                        vkFgBatch.rect(x+5f,y+5f,x+u-5f,y+u-5f,0x78000000 or (colors[it.material.ordinal] and 0xffffff))
                    } else {
                        for(n in 1..5) {
                            val sx=x+u*n/6
                            val sy=y+u*n/6
                            vkFgBatch.rect(sx-scale,sy-scale,sx+scale,sy+scale,col)
                            vkFgBatch.rect(sx-scale,y+y+u-sy-scale,sx+scale,y+y+u-sy+scale,col)
                        }
                    }
                    if(heldVisible && it.status==PlacementStatus.READY &&
                        x+.5f*u>=0f && x+.5f*u<width && y+.5f*u>=0f && y+.5f*u<playTouchHeight(height,dockTop,scale))
                        drawnHeldStamp=p.heldBuild
                }
            }

            vkFgBatch.holdForLater(0)
            // FG layer — HUD & STATUS BANNER (bit 3, cached glyph atlas binding 2)
            val buildStock=when(drawMode) {
                Tile.EARTH->p.earth; Tile.MOSS->p.moss; Tile.STONE->p.stone; Tile.LUMEN->p.lumen; else->0
            }
            val action=if(wispArmed) "Wisp armed · Aim and press Use"
            else if(drawMode==Tile.AIR) {
                if(p.upgraded) "Mossbound pick · Hold Use to mine" else "Aim at a block and hold Use"
            } else BuildTargetText.hint(drawMode,buildStock,shownBuild?.status)
            // The action is independent of the spoken hint (suppressed under
            // menus) and any transient placement receipt overlaid on it.
            if(BuildConfig.DEBUG) {
                buildAction=action
                armedWisp=wispArmed
            }
            val holdHint=when {
                drawnHeldStamp!=null -> "Aim held · Use once"
                heldVisible && (shownBuild==null || shownBuild?.status==PlacementStatus.OCCUPIED ||
                    shownBuild?.status==PlacementStatus.OUT_OF_REACH || shownBuild?.status==PlacementStatus.BODY_OVERLAP) -> "Aim held · wait for clear target"
                p.heldBuild==null && !p.exhausted && controls.aimActive && shownBuild?.status==PlacementStatus.READY &&
                    currentHoldScope(holdScope()) -> "Ready · hold Tool to keep aim"
                else -> null
            }
            val committed=p.committedBuild?.takeIf {
                p.saveNotice==null && canShowBuildCommit(it.edit) && p.clockTicks<it.expiresAt
            }
            lastBuildMode=drawMode; lastWispArmed=wispArmed
            lastBuildGeneration=controlsGeneration; lastBuildModeRevision=buildModeRevision
            lastBuildHint=if(stepBusy || menuGate.open || !atPlayerCamera() || (drawMode==Tile.AIR && !wispArmed)) null
                else if(wispArmed) action else committed?.label?.spoken ?: holdHint ?: action
            roadTarget=null
            fun encodeHud(shownBuild:BuildPreview?,shownCamp:CampFramePreview?) {
                val gAtlas=uiAtlas
                if(gAtlas!=null) {
                    val pad=10f*scale
                    val bannerW=(width.toFloat()-rightRailWidthPx-pad*2f).coerceAtLeast(180f*scale)
                    val biomeTitle=if(p.road?.expedition==true) p.road.region else if(p.biome==Biome.LANTERNFEN) "Lanternfen" else "Vitrial Steppe"
                    val weatherLabel=if(p.weather==Weather.RAIN) " · Rain" else ""
                    val regionTitle="$biomeTitle$weatherLabel"
                    val discovery=nightChart.discovery(nativeWorldSessionId,p.clockTicks)
                    val fullTitle=discovery?.banner ?: regionTitle
                    val resolveText=if(p.road?.roots?.open==true)"Life "+p.road.roots.p[7] else if(p.road?.duel==true) "Life "+p.road.wild!![16] else "Resolve ${p.resolve}/3"
                    val examining=motionContextCurrent && tree==null && building==null && !controls.locked &&
                        lastStepHint==null && readingSeam(p)
                    val note=if(examining) currentSeamNote(p,pickTarget) else null
                    val face=if(examining && pickTarget!=null && pickTarget==p.target &&
                        (controls.mineRequested || controls.aimHeld || cursor.direct || cursor.dragging || cursor.held))
                        mineFace(p,pickTarget) else null
                    val manualTrail=android.os.SystemClock.uptimeMillis()<trailOpenUntil
                    val fallback=if(drawMode==Tile.AIR && p.road?.pickLesson(p.clockTicks,manualTrail,
                        mobile,hardware,cursor.direct || cursor.dragging,controls,p.progress>0,p.upgraded)==false) "" else action
                    val mined=if(drawMode==Tile.AIR && !wispArmed && shownCamp==null &&
                        lastStepHint==null && building==null && committed==null)miningReceiptCaption(p) else null
                    val statusLine=p.saveNotice ?: lastStepHint ?: shownCamp?.let { campPreviewText(it.placement.status) }
                        ?: (if(wispArmed) action
                        else (if(drawMode==Tile.AIR) p.mineNotice ?: mined ?: face else null)
                            ?: committed?.label?.visual ?: holdHint ?: fallback)
                    val crit=LumenQuadBatch.FLAG_CRITICAL
                    val spec=nightLayout
                    val edge=spec?.unit?.toFloat() ?: 48f*scale
                    val gap=4f*scale
                    val readoutX=spec?.textLeft?.toFloat() ?: pad
                    val room=if(spec==null) bannerW else (spec.textRight-readoutX).coerceAtLeast(1f)
                    val life=resolveText.startsWith("Life")
                    val readout=if(life || room>105f*scale) resolveText else "${p.resolve}/3"
                    val size=minOf(13f*scale,(room-6*scale).coerceAtLeast(scale)/gAtlas.measureWidth(readout,1f))
                    val rx=readoutX
                    val rw=gAtlas.measureWidth(readout,size)+6*scale
                    if(regionTitle!=arrival || arrivalTick>p.clockTicks) { arrival=regionTitle; arrivalTick=p.clockTicks }
                    val age=p.clockTicks-(discovery?.start ?: arrivalTick)
                    val rwid=minOf(width-2*gap, maxOf(288f*scale,minOf(342f*scale,width*.47f)))
                    val showing=age<250 && !p.exhausted && p.road?.duel!=true
                    val measure=if(showing)gAtlas.measureWidth(fullTitle,1f).coerceAtLeast(1f) else 1f
                    val stacked=showing && spec!=null && p.road!=null && stackArrival(width,scale,rwid,measure)
                    val y=gap+edge*(if(stacked).30f else .5f)
                    if(spec==null && size>=7f*scale) {
                        vkFgBatch.panel(rx,y-size,rx+rw,y+size,0xca18132f.toInt(),0x755d4e7d,scale,crit)
                        vkFgBatch.text(gAtlas,readout,rx+3*scale,y-size*.62f,size,0xffffdfac.toInt(),crit)
                        if(!life) for(n in 0..2) {
                            val x=rx+n*rw/3
                            vkFgBatch.rect(x+scale,y+size*.76f,x+rw/3-scale,y+size*1.04f,
                                if(n<p.resolve) 0xffffbe72.toInt() else 0xff695079.toInt(),crit)
                        }
                    }
                    if(showing && !(stacked && spec?.upper==true)) {
                        val opacity=if(reduceAmbientMotion)255 else ((250L-age)*5).coerceIn(0L,255L).toInt()
                        val available=when {
                            stacked -> room-2*gap
                            p.road!=null -> minOf(width*.42f,width-rwid-pad-3*gap)
                            else -> width*.83f
                        }
                        val label=if(stacked && available<measure*9f*scale) discovery?.title ?: biomeTitle else fullTitle
                        val em=minOf((if(stacked)12f else 15f)*scale,
                            available/gAtlas.measureWidth(label,1f).coerceAtLeast(1f))
                        if(em>=7*scale) {
                            val len=gAtlas.measureWidth(label,em)
                            val slot=if(spec!=null && p.road!=null && !p.road.fighting)
                                FieldCaption.arrivalX(spec,len,em,gap) else -1f
                            val ax=if(slot>=0f)slot else if(stacked)rx+gap else if(p.road!=null) width-pad-len else (width-len)/2f
                            val ay=if(slot>=0f && spec!=null) {
                                val head=spec.boxes[0]
                                head.y+(head.h-em)*.5f
                            } else if(spec?.upper==true)edge*2+gap*3 else if(stacked)gap+edge*.73f-em*.5f else edge+gap*3
                            val inset=if(stacked)scale else gap
                            noticeSpace?.reserve(ax-inset,ay-inset,ax+len+inset,ay+em+inset)
                            FieldCaption.backing(vkFgBatch,ax-inset,ay-inset,ax+len+inset,ay+em+inset,
                                inset*.33f,if(discovery!=null)FieldCaption.GOLD else FieldCaption.JADE,label.length,opacity)
                            vkFgBatch.text(gAtlas,label,ax,ay,em,(opacity shl 24) or 0xffebc6,crit)
                        }
                    }
                    val bearing=p.road?.roots?.takeIf { it.page==2 && it.p[17]<2 && it.p[22]>2 }?.let{
                        val diff=it.p[21]-floor(p.x).toInt()
                        when{diff<0->"Shaft   /   West "+(-diff);diff>0->"Shaft   /   East "+diff
                            else->"Dig here   /   "+(it.p[22]-(p.y+.72).roundToInt()).coerceAtLeast(0)+" to the clay plug"}
                    }
                    val wetHint=p.geology?.takeIf { p.road?.duel!=true && p.road?.roots?.open!=true &&
                        p.saveNotice==null && drawMode==Tile.AIR }?.let { cells ->
                        val col=floor(p.x).toInt()-p.left
                        val row=floor(p.y+.65).toInt()-p.top
                        if(col in 0 until p.area.cols && row in 0 until p.area.rows &&
                            cells[row*p.area.cols+col].toInt()==8)
                            "Water underfoot   /   Press stone to seal a leak" else null
                    }
                    val road=p.road
                    val fire=p.fires?.takeIf { road?.duel==false && !road.fighting &&
                        road.roots?.open==false && !road.roots.dead && !p.exhausted && p.bell?.site==null &&
                        p.target==null && building==null && atPlayerCamera() && !lumenOverlay.isOpen }
                    val vaultHint=p.vault?.takeIf { road?.duel==false && !road.fighting &&
                        road.roots?.open==false && !road.roots.dead && !p.exhausted && p.bell?.site==null &&
                        p.target==null && building==null && atPlayerCamera() && !lumenOverlay.isOpen }?.hint
                    val watchHint=vaultHint ?: fire?.hint(fieldArmed)
                    val stance=if(fieldArmed && road?.duel==false && !road.fighting && road.roots?.dead==false)
                        when {
                            road.scenery?.storm!=null -> "Stormglass   /   Aim broken"
                            Wingover.caught(road.scenery,p.leviathan,road.nightjar,!p.grounded && p.progress<=0)!=null ->
                                if((road.scenery?.castX ?: 0)<0)"Wingover   /   Steer left" else "Wingover   /   Steer right"
                            Snare.caught(road.scenery,p.leviathan,p.grounded && p.progress<=0)!=null ->
                                "Snare   /   Hook set"
                            p.maulHit?.heelstrike==true && p.grounded -> "Heelstrike   /   Both hunters staggered"
                            p.leviathan!=null && p.leviathan.riposte>0 && p.leviathan.recovery==0 &&
                                road.scenery?.worn?.hasKit(16)==true && p.grounded && p.x==p.x0 &&
                                AnvilStroke.between(p.leviathan,p.x) ->
                                "Heelstrike   /   Aim down on solid ground"
                            (p.leviathan?.riposte ?: 0)>0 && road.scenery?.worn?.hasKit(16)==true ->
                                "Anvil   /   Strike while the other hunter winds up"
                            (p.leviathan?.riposte ?: 0)>0 && road.scenery?.worn?.hasKit(1)==true ->
                                "Longpoint   /   Plant your feet and aim straight"
                            (p.leviathan?.riposte ?: 0)>0 -> "Parried!   /   Strike in melee for a critical"
                            watchHint!=null -> watchHint
                            cursor.patrol!=null && !p.grounded && road.nightjar?.action==2 &&
                                road.scenery?.worn?.hasKit(15)==true ->
                                "Wingover   /   Aim down at the warning"
                            cursor.patrol!=null && road.scenery?.worn?.hasKit(15)==true ->
                                "Snare   /   Hook a warning at the tip"
                            cursor.patrol!=null && road.scenery?.worn?.hasKit(13)==true ->
                                "Wire Sword   /   Cut into the incoming bolt"
                            cursor.patrol!=null -> "Tracking   /   Guard as the bolt arrives"
                            else -> "Weapon drawn   /   Hold lock to sheathe"
                        } else null
                    // A live hunt can begin in the drawer without ever opening Trail.
                    val bankKey=if(road?.house!=null && p.warning==null && !fieldArmed && drawMode==Tile.AIR &&
                        !wispArmed && !controls.mineRequested && p.progress<=0)
                        FieldRibbon.forBank(road,p.x,p.y,p.grounded,manualTrail,bankReturnSession) else null
                    val quiet=road?.quietField(manualTrail && bankKey==null)==true
                    // A pounce must survive both a quiet Trail and a drawn weapon.
                    val pounce=road?.takeIf { it.roots?.dead==false && !it.fighting &&
                        !p.exhausted && p.bell?.site==null && motionContextCurrent &&
                        atPlayerCamera() && !lumenOverlay.isOpen }?.wildlifeWarning
                    // A released pick has no target. Keep the earned receipt
                    // ahead of passive tips without obscuring a live threat.
                    val gathered=if(road?.duel==true || road?.fighting==true || p.warning!=null ||
                        p.exhausted || p.mineNotice!=null)null else mined ?: p.coastReceipt
                    val status=(p.saveNotice ?: pounce ?: fire?.receipt ?: stance ?: gathered ?: note?.visual ?: watchHint ?: bearing ?: wetHint ?: road?.takeIf {
                        it.roots?.open==true || it.duel || it.fighting || it.fieldNotice || it.skyNotice || it.roots?.lineHint!=null
                    }?.let { activeRoad ->
                        val line=activeRoad.fieldStatus(quiet)
                        if(activeRoad.duel) line
                        else p.coastReceipt ?: line?.takeUnless {
                            (activeRoad.roots?.open==true && it==activeRoad.roots.detail) ||
                                (activeRoad.displaysSkyGuide(it,!quiet) && !p.exhausted && p.bell?.site==null &&
                                    motionContextCurrent && atPlayerCamera() && !lumenOverlay.isOpen)
                        }
                    }
                        ?: statusLine.takeIf { p.target!=null || building!=null || p.mineNotice!=null || mined!=null ||
                            (manualTrail && drawMode==Tile.AIR && road?.expedition==true) ||
                            p.exhausted || wispArmed || committed!=null || lastStepHint!=null || shownCamp!=null }).orEmpty().take(62)
                    val rt=if(spec?.upper==true) edge*2+gap*3 else edge+gap*2
                    if(BuildConfig.NIGHTFALL && age>=250 && !p.exhausted && p.warning==null &&
                        p.bell?.site==null && road?.duel!=true && p.target==null && building==null &&
                        status.isBlank() && motionContextCurrent && atPlayerCamera() && !lumenOverlay.isOpen)
                        nightChart.mini(vkFgBatch,gAtlas,width-gap,rt,scale,
                            if(road==null)width.toFloat() else width-rwid-gap*3,height.toFloat(),noticeSpace)

                    if(BuildConfig.DEBUG && BuildConfig.RIVER_REPORT)ink.observedCaption=status
                    if(status.isNotBlank() && (road?.duel!=true || p.saveNotice!=null)) {
                        val aiming=building!=null || p.target!=null
                        val above=if(aiming) {
                            val tx=building?.cell?.x ?: p.target?.x ?: 0
                            val ty=building?.cell?.y ?: p.target?.y ?: 0
                            mx+(tx+.5-cx).toFloat()*u to my+(ty-cy).toFloat()*u-26f*scale
                        } else null
                        val priority=p.saveNotice!=null || p.warning!=null || p.exhausted ||
                            road?.fighting==true || pounce!=null ||
                            cursor.patrol!=null || committed!=null || p.mineNotice!=null || (mined!=null && status==mined)
                        // Use the empty strip beneath the deck for passive tips. Aiming,
                        // open actions, arrivals and critical feedback retain their own lanes.
                        val base=when {
                            road==null -> rt+28*scale
                            quiet && bankKey==null && road.roots?.open==false && !aiming && !showing && !priority -> rt+12*scale
                            else -> rt+(if(quiet)48 else 144)*scale+gap
                        }
                        // Keep the surveyor and the working face clear on short displays.
                        val desired=above?.second ?: base
                        val ceiling=my-2.25f*u-13f*scale-gap
                        val sy=if(base<=ceiling)desired.coerceIn(base,ceiling)
                            else maxOf(base,my+u*2.5f).coerceAtMost(height*.79f)
                        val aside=if(spec?.sightline!=null && !priority && !aiming && quiet &&
                            road?.roots?.page==1 && road.roots.open && status==road.roots.fieldCaption)
                            FieldCaption.groveAside(vkFgBatch,gAtlas,status,scale,spec,noticeSpace) else null
                        val glyphs=aside ?: FieldCaption.status(vkFgBatch,gAtlas,status,width,scale,above?.first ?: mx,sy,
                            my-2.25f*u-sy-gap,priority,noticeSpace)
                        if(BuildConfig.DEBUG && BuildConfig.RIVER_REPORT)ink.observedGlyphs=glyphs
                        if(p.catchUntil>p.clockTicks && status==p.coastReceipt)
                            ink.shownCatch=glyphs==status.count { it!=' ' }
                        if(BuildConfig.DEBUG && committed!=null && status==committed.label.visual &&
                            glyphs==status.count { it!=' ' }) ink.shownCommit=committed
                    }
                    if(road!=null && (road.verb!=0 || road.extra) && !p.exhausted && p.bell?.site==null &&
                        motionContextCurrent && atPlayerCamera() && !lumenOverlay.isOpen) {
                        val rh=48f*scale
                        if(quiet) {
                            val ribbon=bankKey ?: FieldRibbon.forPage(road.roots)
                            if(ribbon!=null){
                                val row=minOf(rwid,if(bankKey!=null)rh*4f else ribbon.items.size*rh*2.05f)
                                ribbon.draw(vkFgBatch,gAtlas,gap,rt,row,rh)
                                roadTarget=RoadTarget(road,controlsGeneration,gap,rt,row,rh,compact=bankKey!=null,ribbon=ribbon)
                            }
                        } else {
                            if(road.roots?.open!=true){
                                // The portrait deck may lose either plate independently on a remap.
                                val plates=if(road.duel && onCombatHud!=null)spec?.duelPlates() else null
                                if(plates?.cue==null)road.hud(vkFgBatch,gAtlas,gap,rt,rwid,rh)
                                road.wildBar(vkFgBatch,gAtlas,gap,rt+rh,rwid,rh,
                                    bossPlate=plates?.boss!=null,cuePlate=plates?.cue!=null)
                            }
                            road.roots?.takeIf{it.dead}?.bar(vkFgBatch,gAtlas,gap,rt,rwid,rh)
                            roadTarget=RoadTarget(road,controlsGeneration,gap,rt,rwid,rh)
                        }
                        roadTarget?.let { noticeSpace?.reserve(it.left,it.top,it.left+it.w,it.bottom) }
                    }
                }
                if(BuildConfig.NIGHTFALL && !stepBusy && campAction==null && !menuGate.open && atPlayerCamera()) {
                    val anchor=p.grapple
                    if(anchor!=null && cursor.showHook && controls.aimActive &&
                        anchor.generation==controlsGeneration &&
                        anchor.query==GrapplePreview.page(encodeAim(controls.aimX,controls.aimY))) {
                        anchor.drawGrapple(vkFgBatch,cx,cy,mx,my,u,playerX,playerY)
                    }
                    val picked=shownBuild?.cell ?: pickTarget
                    val display=if(heldVisible && picked!=null) controls.copy(
                        point=WorldPoint(picked.x+.5,picked.y+.5),smart=false,locked=false) else controls
                    ink.shownAim=display
                    cursor.draw(vkFgBatch,display,cx,cy,mx,my,u,drawMode,tree?.column ?: picked?.x,tree?.row ?: picked?.y,
                        tree!=null || shownBuild?.status==PlacementStatus.READY || pickTarget!=null || p.road?.duel==true,
                        p.clockTicks,weapon=fieldArmed || p.road?.duel==true,still=weatherMotionReduced)
                    tree?.draw(vkFgBatch,cx,cy,mx,my,u)
                }
                val latestCast=if(p.leviathan!=null && p.road?.duel==true && (ink.castDrawn || vkFgBatch.canFitScene(172))) p.road.scenery else null
                if(BuildConfig.NIGHTFALL && p.road!=null)
                    aureliaField(vkFgBatch,p.road,resolvedControls(),mx+(playerX-cx).toFloat()*u,
                        my+(playerY-cy).toFloat()*u,u,playerX,playerY,p.clockTicks,controls.mineRequested,ink.chainDrawn,ink.castDrawn,p.grounded,ink.mountedDrawn)
                if(BuildConfig.NIGHTFALL && p.road?.duel==true) {
                    huntFeedback.draw(vkFgBatch,gAtlas,p.road,mx+(playerX-cx).toFloat()*u,
                        my+(playerY-cy).toFloat()*u,u,playerX,playerY)
                    p.road.ember?.draw(vkFgBatch,mx,my,cx,cy,u,canAnimateField && !weatherMotionReduced)
                }
                if(fieldArmed && p.road?.duel==false && !p.exhausted)
                    p.leviathan?.counterMark(vkFgBatch,mx+(playerX-cx).toFloat()*u,my+(playerY-cy).toFloat()*u,u)
                p.leviathan?.shots(vkFgBatch,mx,my,cx,cy,u,latestCast,canAnimateField && !weatherMotionReduced)
                if(hud.touchesReady) hud.drawLumen(vkFgBatch,mobile)
                else if(gAtlas!=null) vkFgBatch.text(gAtlas,"Unfold or enlarge for thumb controls",10f*scale,120f*scale,13f*scale,0xffe4d9f2.toInt(),LumenQuadBatch.FLAG_CRITICAL)
                lumenOverlay.encode(vkFgBatch,gAtlas,width,height,scale)
            }
            if(passHud) encodeHud(shownBuild,shownCamp)

            val missed=vkBgBatch.dropped+vkFgBatch.dropped
            if(missed>0){
                val critical=vkBgBatch.criticalDrops+vkFgBatch.criticalDrops
                lostCritical+=critical
                lostCosmetic+=missed-critical
            }
            val jniStartNs=android.os.SystemClock.elapsedRealtimeNanos()
            lastKotlinPrepUs=(jniStartNs-prepStartNs)/1000L
            lastSubmittedQuadCount=vkBgBatch.count+vkFgBatch.count
            val proven=if((qaPassMask and 1)!=0) {
                onVulkanRender(cols,rows,vkTerrainIds,vkLightLevels,originX,originY,u,width,height,
                    p.biome.topColor,p.biome.horizon,daylight.toFloat(),vkBgBatch,vkFgBatch,!terrainSame,!terrainSame)
            } else false
            submittedLayers=if(proven) p.layers else null
            lastJniSubmitUs=(android.os.SystemClock.elapsedRealtimeNanos()-jniStartNs)/1000L
            proven
        } else false
        nativeWorldRuntime?.vulkanProofSnapshot(vkProofBuf)
        val vulkanPresented=vulkanProvenActive && vkProofBuf[0]==1L && vkProofBuf[3]>0L
        if(vulkanPresented && !menuGate.open && active && viewportPlaying && hasWindowFocus()) {
            if(BuildConfig.NIGHTFALL)aion.vegetation(groundCoverReady,vkBgBatch.groundCoverCuts,vkFgBatch.waylights.bloomCount)
            heroReport.record(vkProofBuf[1],vkProofBuf[2],vkProofBuf[3],p.clockTicks,ink.heroSlot,ink.heroBase,
                ink.heroMoving,ink.heroLive,reduceAmbientMotion)
        }
        presentedBuild=if(vulkanPresented)shownBuild else null
        if(vulkanPresented) {
            drawnStep=shownStep?.takeIf { it.status==SwitchbackStatus.READY && it.scope==stepScope() }?.let {
                stepLease.drawn(it.arm,it.scope,p.clockTicks,it.footprint)
            }
            drawnCampFootprint=shownCamp
            drawnCampHint=shownCamp?.let { campPreviewText(it.placement.status) }
        } else {
            drawnHeldStamp=null
            lastStepScope=null
            lastStepHint=null
        }
        if(vulkanPresented) {
            cursor.camera(cx,cy,mx,my,u,p.road)
            onPortraitKit?.invoke(p.road?.scenery)
            presentedChoice(p.road,p)
            drawnHook=p.road
            val liveField=BuildConfig.NIGHTFALL && p.road?.session==nativeWorldSessionId && gameplayAllowed &&
                p.wildlifeLifecycle==wildlifeLifecycle && p.wildlifeMenu==menuGate.revision &&
                p.wildlifeViewport==viewportGate.revision && hasWindowFocus() && isShown &&
                !p.exhausted && !lumenOverlay.isOpen && atPlayerCamera()
            // Deduplicate across render frames, even with motion reduction.
            val floorHit=p.maulHit
            if(floorHit?.heelstrike==true && floorHit!==heardHeelstrike) {
                heardHeelstrike=floorHit
                if(liveField && fieldArmed && p.grounded && p.controlRevision==controlsGeneration &&
                    p.bell?.site==null && (p.leviathan?.recovery ?: 0)>=15) {
                    chime(GlassCue.GUARD)
                    tactile()
                }
            }
            if(stormRing.hear(p.road?.session ?: 0L,p.clockTicks,p.road?.scenery?.storm,
                    liveField && fieldArmed && p.controlRevision==controlsGeneration && p.bell?.site==null)) {
                chime(GlassCue.GUARD)
                tactile()
            }
            if(silkRing.hear(p.road?.session ?: 0L,p.road?.scenery,p.leviathan,
                    liveField && p.controlRevision==controlsGeneration && p.bell?.site==null && fieldArmed)) {
                chime(GlassCue.GUARD)
                tactile()
            }
            onCombatHud?.invoke(p.road,p.resolve,p.lumen,p.leviathan,ink.shownAim,
                liveField && p.controlRevision==controlsGeneration && p.bell?.site==null)
            if(liveField && p.bell==null && p.warning==null)
                horizonSound.approach(p.road,p.clockTicks,p.x,p.y,p.leviathan,p.fires?.rooms.orEmpty(),shownDrum,p.grounded)?.let(onLandmarkSound)
            notices?.present(oath?.world ?: noticeWorld,p.seed,p.road,p.clockTicks,p.earth,p.moss,p.lumen,p.stone,p.seamNote,
                p.catchUntil,ink.shownCatch)
            if(BuildConfig.NIGHTFALL && active && !menuGate.open && viewportPlaying && atPlayerCamera())
                nightChart.observe(nativeWorldSessionId,p.clockTicks,p.x,p.y,p.rasterEpoch,
                    p.left,p.top,p.area.cols,p.area.rows,terrainCells,p.geology,p.visibility,
                    p.strata,p.landmark,p.pins,trailSurvey.bearing?.markId ?: p.route?.mark?.id,p.road,p.biome,
                    width/u,height/u,p.fires,p.vault?.art)

            lastProvenEpoch=vkProofBuf[1]
            lastProvenGeneration=vkProofBuf[2]
            vulkanProvenCurrentEpoch=true
            val target=currentRoad()
            if(target==null) roadAccessibility.publish(null)
            else roadAccessibility.publish(target.state,target.left,target.top,target.w,target.h,target.compact,target.ribbon)
            if(!lastReportedProof) {
                lastReportedProof=true
                onVulkanProofChanged(true)
            }
            if(BuildConfig.DEBUG) {
                if(BuildConfig.RIVER_REPORT)notices?.witnessBank(p.clockTicks,p.road?.house?.bankStage ?: -1,
                    ink.observedCaption,ink.observedGlyphs)
                wispProbe?.set(DrawnWispFrame(p.clockTicks,p.lumen,armedWisp,p.wisps.size,ink.drawnWisps,ink.litWisps))
                @Suppress("UNCHECKED_CAST")
                val proof=getTag(R.id.vesper_prisma_proof) as? AtomicReference<DrawnPrisma>
                // The proof may outlive the next raster. Keep the app-owned
                // immutable planes private and split their QA copy once per change.
                if(proof!=null && proofSource!==p.geology) {
                    proofSource=p.geology
                    proofRock=p.geology?.copyOf(p.cells.size)
                    proofLight=p.geology?.copyOfRange(p.cells.size,2*p.cells.size)
                }
                proof?.set(DrawnPrisma(p.clockTicks,p.x,p.y,p.moss,p.earth,p.stone,p.lumen,p.grounded,
                    vkTerrainIds.size,2L*vkTerrainIds.size+vkLightLevels.size,
                    p.rasterEpoch,p.progress,p.guideMode==Tile.AIR,armedCamp!=null || stepLease.isEngaged(),p.road?.wild?.get(27) ?: -1,p.seed,p.road?.wild?.copyOf(),proofRock,p.left,p.top,p.area.cols,proofLight,ink.heroSlot,ink.chandelierStage,
                    if(p.road?.chandelier?.sun==true)ink.chandelierStage else -1,fieldArmed,
                    if(p.road?.chandelier?.fossil==true)ink.chandelierStage else -1,
                    if(p.road?.chandelier?.pan==true)ink.chandelierStage else -1,ink.velvetDrawn,ink.choirStage,ink.understoryStage,ink.understoryDir,ink.roostQuads,ink.mycelithFrame))
                p.bell?.let { trial ->
                    trial.site?.takeIf { trial.state in BELL_VISIBLE }?.let { site ->
                        val bx=mx+(site.x+.5-cx).toFloat()*u
                        val by=my+(site.y+.50-cy).toFloat()*u
                        @Suppress("UNCHECKED_CAST")
                        (getTag(R.id.vesper_bell_proof) as? AtomicReference<DrawnBell>)
                            ?.set(DrawnBell(p.clockTicks,trial,bx,by))
                    }
                }
                @Suppress("UNCHECKED_CAST")
                (getTag(R.id.vesper_build_target_proof) as? AtomicReference<DrawnBuildPreview>)?.set(
                    DrawnBuildPreview(
                        mode,
                        shownBuild?.cell?.x,
                        shownBuild?.cell?.y,
                        shownBuild?.status,
                        p.clockTicks,
                        when(mode) { Tile.EARTH->p.earth; Tile.MOSS->p.moss; Tile.STONE->p.stone; Tile.LUMEN->p.lumen; else->0 },
                        buildAction,
                        ink.shownCommit?.tick,
                        ink.shownCommit?.let { it.receipt===PlacementResult.Placed },
                        (ink.shownCommit?.receipt as? PlacementResult.Rejected)?.status,
                        ink.shownCommit?.label?.visual
                    )
                )
                @Suppress("UNCHECKED_CAST")
                (getTag(R.id.vesper_switchback_proof) as? AtomicReference<DrawnSwitchbackProof>)?.set(
                    DrawnSwitchbackProof(
                        p.clockTicks,
                        stepLease.forPreview()!=null,
                        drawnStep?.footprint,
                        p.stone,
                        p.lastStepCommit?.footprint,
                        p.lastStepCommit?.tick
                    )
                )
            }
            renderedInputProof?.let { s ->
                val controls=resolvedControls()
                s[0]=p.area.unit.toDouble(); s[1]=p.look.x.toDouble(); s[2]=p.look.y.toDouble()
                s[3]=p.area.cols.toDouble(); s[4]=p.clockTicks.toDouble(); s[5]=p.x
                s[6]=controls.moveAxis; s[7]=if(controls.aimActive) 1.0 else 0.0
                s[8]=if(controls.mineRequested) 1.0 else 0.0
                if(tag!==s) tag=s
            }
            return
        }
        roadAccessibility.publish(null)
        if(lastReportedProof) {
            vulkanProvenCurrentEpoch=false
            lastReportedProof=false
            resetControl()
            onVulkanProofChanged(false)
        }
        // Surface unavailable / awaiting fresh Vulkan frame proof — NO Canvas fallback, NO stale proofs!
        return
    }
    private fun readingSeam(frame:Frame):Boolean =
        active && hasWindowFocus() && !menuGate.open && !lumenOverlay.isOpen && mode==Tile.AIR &&
            !fieldArmed && frame.guideMode==Tile.AIR && armedCamp==null &&
            !stepLease.blocksOrdinary(aimRise) && atPlayerCamera() && !frame.exhausted &&
            frame.warning==null && frame.saveNotice==null && frame.bell?.site==null &&
            frame.road?.duel!=true && frame.road?.fighting!=true && frame.road?.roots?.dead!=true &&
            (frame.road?.wild?.get(5) ?: 0) !in 8..9

    private fun currentSeamNote(frame:Frame,aim:Dig?):SeamNote?=frame.seamNote?.takeIf {
        it.current(frame.clockTicks,controlsGeneration,buildModeRevision) &&
            (it.result==MineResult.MINED || aim==null || (aim.x==it.x && aim.y==it.y))
    }

    private fun mineFace(frame:Frame,aim:Dig):String?=with(frame) {
        val col=aim.x-left
        val row=aim.y-top
        if(col !in 0 until area.cols || row !in 0 until area.rows)return null
        val i=row*area.cols+col
        val tile=Tile.entries.getOrNull(cells[i]) ?: return null
        MineFace.caption(tile,geology?.get(i)?.toInt()?.and(255) ?: 0,
            MineFace.exposed(cells,area.cols,i,visibility),oreAppearance[i],aim.x,aim.y,road?.roots?.river)
    }

    private fun miningReceiptCaption(frame:Frame):String? =
        if(active && hasWindowFocus() && !menuGate.open && mode==Tile.AIR && armedCamp==null &&
            !stepLease.blocksOrdinary(aimRise) && atPlayerCamera() && !frame.exhausted && frame.warning==null && frame.saveNotice==null && frame.mineNotice==null)
            frame.mineReceipt?.label(frame.clockTicks,controlsGeneration,buildModeRevision)
        else null

    override fun onInitializeAccessibilityNodeInfo(info:android.view.accessibility.AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if(stepLease.blocksOrdinary(aimRise) && active && hasWindowFocus() && !menuGate.open && atPlayerCamera()) {
            if(lastStepScope==stepScope()) lastStepHint?.let { info.contentDescription=touchRoom.worldHint(it) }
            return
        }
        if(campPreviewAllowed()) {
            val frame=latest
            val exact=frame?.let { liveCampPreview(it,resolvedControls()) }
            val drawn=drawnCampFootprint
            // A newer tick can still describe the exact same drawn verdict when standing still.
            val same=exact!=null && drawn!=null && exact.arm===drawn.arm && exact.scope==drawn.scope &&
                exact.placement.left==drawn.placement.left && exact.placement.right==drawn.placement.right &&
                exact.placement.status==drawn.placement.status && exact.placement.playerX==drawn.placement.playerX &&
                exact.placement.playerY==drawn.placement.playerY
            val hint=if(frame?.exhausted==true) "Too exhausted to build a camp."
                else if(same) drawnCampHint ?: "Camp · aim at the left of two sites"
                else "Camp · aim at the left of two sites"
            info.contentDescription=touchRoom.worldHint(hint)
            return
        }
        val frame=latest
        if(frame!=null && frame.seamNote!=null && readingSeam(frame) &&
            frame.wildlifeMenu==menuGate.revision && frame.wildlifeViewport==viewportGate.revision &&
            frame.wildlifeLifecycle==wildlifeLifecycle) {
            val gesture=resolvedControls()
            if(!gesture.locked && groveAim(frame,gesture)==null) {
                val aim=if(gesture.aimActive)targeted(gesture,frame.x,frame.y,true,
                    { tx,ty -> toolCell(frame,tx,ty) },cursor.miningPath) else null
                currentSeamNote(frame,aim)?.let {
                    info.contentDescription=touchRoom.worldHint(it.spoken)
                    return
                }
            }
        }
        val refusal=latest?.mineFocus
        if(refusal!=null && active && hasWindowFocus() && !menuGate.open &&
            mode==Tile.AIR && armedCamp==null && atPlayerCamera()) {
            val gesture=resolvedControls()
            if(gesture.aimActive && gesture.mineRequested) {
                val hint=refusal.hint(controlsGeneration,buildModeRevision,gesture.aimX,gesture.aimY,aimStrength(gesture))
                if(hint!=null) {
                    info.contentDescription=touchRoom.worldHint(hint)
                    return
                }
            }
        }
        val received=latest?.let(::miningReceiptCaption)
        if(received!=null) {
            // Expose on query without generating a stream of automatic announcements.
            info.contentDescription="${info.contentDescription ?: "Vesperwake world."} $received."
            return
        }
        val hint=lastBuildHint
        if(!menuGate.open && atPlayerCamera() && lastBuildMode==mode && hint!=null &&
            lastBuildGeneration==controlsGeneration && lastBuildModeRevision==buildModeRevision &&
            (!lastWispArmed || armedCamp==CampAction.WISP))
            info.contentDescription=touchRoom.worldHint(hint)
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if(lumenOverlay.isOpen) {
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> overlayPointer=event.getPointerId(0)
                MotionEvent.ACTION_POINTER_DOWN,MotionEvent.ACTION_CANCEL -> overlayPointer=-1
                MotionEvent.ACTION_UP -> {
                    val owns=overlayPointer==event.getPointerId(0)
                    overlayPointer=-1
                    if(owns) lumenOverlay.handleTap(event.x,event.y)
                }
            }
            return true
        }
        if(!gameplayAllowed || !hasWindowFocus()) return false
        val i=event.actionIndex
        val id=event.getPointerId(i)
        val px=event.getX(i); val py=event.getY(i)
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN,MotionEvent.ACTION_POINTER_DOWN -> {
                if(event.actionMasked==MotionEvent.ACTION_DOWN) { roadDown=null; roadPointer=-1 }
                val target=currentRoad()
                if(target!=null && target.contains(px,py)) {
                    // Additional contacts on a panel, including a disabled or
                    // already-held button, must never arm the aim reducer.
                    if(roadPointer>=0) return true
                    if(event.actionMasked==MotionEvent.ACTION_DOWN) {
                        hud.beginStripStream()
                        mobile=hud.intent
                    }
                    roadButton=target.button(px,py)
                    roadDown=target.takeIf { roadButton!=0 }
                    roadPointer=id
                    return true
                }
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_POINTER_UP -> if(id==roadPointer) {
                if(event.actionMasked==MotionEvent.ACTION_UP) {
                    hud.cancel()
                    mobile=hud.intent
                }
                val target=roadDown
                roadDown=null; roadPointer=-1
                if(target!=null && target.contains(px,py) && target.generation==controlsGeneration &&
                    target.button(px,py)==roadButton) {
                    submitRoad(target,roadButton)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> { roadDown=null; roadPointer=-1; roadTap.set(null) }
        }
        val prior=mobile
        if(BuildConfig.DEBUG && (event.actionMasked==MotionEvent.ACTION_POINTER_UP || event.actionMasked==MotionEvent.ACTION_CANCEL))
            android.util.Log.i("VesperInputProof","dispatch " + event.actionMasked + " pointers=" + event.pointerCount +
                " generation=" + controlsGeneration)
        val directUse=if(BuildConfig.NIGHTFALL && hud.accepts(event) && !controlProfile.cameraPeek && atPlayerCamera())
            cursor.touch(event,hud.cameraBoundary,controlProfile.offsetCursor,mode!=Tile.AIR) else null
        val used=hud.handle(event)
        mobile=hud.intent
        if(event.actionMasked==MotionEvent.ACTION_CANCEL || !gameplayAllowed)verticalGrip.reset()
        else {
            val shown=latest
            verticalGrip.sample(mobile,shown?.grounded==true,controlProfile,shown?.road?.velvet?.silk==true)
        }
        if(directUse!=null)requestUse(directUse)
        if(event.actionMasked==MotionEvent.ACTION_CANCEL) {
            clearSwitchback()
            newBuildAim()
        } else if(mobile.aimActive && !prior.aimActive) newBuildAim()
        if(prior.aimActive!=mobile.aimActive || (prior.moveAxis!=0.0)!=(mobile.moveAxis!=0.0)) {
            updateSpokenControls()
        }
        return used
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}
