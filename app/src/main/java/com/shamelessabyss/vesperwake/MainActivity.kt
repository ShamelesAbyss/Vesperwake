package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.*
import android.os.Bundle
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.AtomicFile
import android.view.*
import android.widget.*
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.shamelessabyss.vesperwake.core.*
import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.*

data class DrawnBell(val tick:Long,val trial:BellView,val x:Float,val y:Float)
data class DrawnPrisma(val tick:Long,val x:Double,val y:Double,val moss:Int,val earth:Int,val stone:Int,val lumen:Int,
    val grounded:Boolean,val terrainBatches:Int,val cacheBytes:Long,val terrainEpoch:Long,val miningProgress:Float,
    val mineMode:Boolean,val contextual:Boolean,
    val canvasRaster:(() -> DrawnCanvasRaster)?=null)

/** Debug observer payload; copies are created only when an opted-in test reads them. */
data class DrawnCanvasRaster(val left:Int,val top:Int,val cols:Int,val rows:Int,val tiles:IntArray,val ore:ByteArray)
internal class PrismaCanvasProof : AtomicReference<DrawnPrisma>() {
    @Volatile var captureArmed = true
}

private data class TrailSurveyView(
    val pins:List<Trailmark>,val focused:Int?,val route:TrailRoute?,val bearing:TrailmarkBearing?=null, val arrival:Trailmark?=null,
)
private sealed interface TrailMenuAction {
    data class Follow(val id:Int):TrailMenuAction
    data class Remove(val id:Int):TrailMenuAction
    data object Nearest:TrailMenuAction
}

class MainActivity : Activity(), MenuSaveOwner {
    private lateinit var field: Field
    private var foldDiagnosticExport: EidolithReportExport? = null
    private lateinit var posture: FoldLayout
    private lateinit var glass: GlassSound
    private enum class Panel { CRAFT, BACKPACK, WORKSHOP, SURVEY, MARKS, INFO, CONTROLS, JOURNAL, BLUEPRINT, WORLDS, PAUSE, AUDIO, TOOLS }
    private lateinit var currentSlot:WorldSlot
    private lateinit var slotDirectory:SlotDirectory
    private var ownerFoldMode=false
    private var strictQaOwner:EidolithStrictOwnerHandle?=null
    private var pendingFoldReopenDialog:AlertDialog?=null // UI only, never restored across lifecycle.
    private val pauseMenuSave=PauseMenuSaveGate() // UI owns each ticket; WorldLane may claim it.
    private data class PendingPauseSave(val ticket:PauseMenuSaveGate.Ticket,val owner:Field,
                                        val menu:AlertDialog,val done:(Boolean)->Unit)
    private var pendingPauseSave:PendingPauseSave?=null
    private var pauseSaveForeground=false
    private val handler=android.os.Handler(android.os.Looper.getMainLooper())
    private var panel: Panel? = null
    private var dialog: AlertDialog? = null
    private var scaffoldLease:AtomicBoolean?=null
    private var trailMenuLease:AtomicBoolean?=null
    private var beaconMenuLease:SurveyNoticeLease?=null
    private var nextSaveDocumentRequest=7400
    private data class PendingSaveDocument(val request:Int,val owner:Field,val dialog:AlertDialog,val envelope:ByteArray)
    private var pendingSaveDocument:PendingSaveDocument?=null
    private var saveDocumentSignal:PortableExpeditionDocument.Stop?=null
    private data class PendingImportDocument(val request:Int,val owner:Field,val dialog:AlertDialog)
    private var pendingImportDocument:PendingImportDocument?=null
    private var importDocumentSignal:PortableExpeditionDocument.Stop?=null
    private var importCommitLease:AtomicBoolean?=null

    private fun releaseModalReads() {
        retirePauseMenuSave()
        scaffoldLease?.set(false); scaffoldLease=null
        trailMenuLease?.set(false); trailMenuLease=null
        beaconMenuLease?.revoke(); beaconMenuLease=null
    }
    private lateinit var controls:ControlStore
    private var updateHoldTool:((Boolean)->Unit)?=null
    private lateinit var hardware:ExternalControls
    private lateinit var hotbar:Hotbar
    private var stock=Stock()
    private var trackedRecipe:BackpackCatalog.Plan?=null
    private val surveyExhibit by lazy(LazyThreadSafetyMode.NONE) { SurveyTableExhibit.read() }

    private fun showPanel(next: Panel,workshopPlan:BackpackCatalog.Plan?=null,
                          suggestSwitchbackQuantity:Boolean=false) {
        if(next==Panel.WORLDS) { worldMenu(); return }
        if(next==Panel.MARKS) { showTrailmarks(); return }
        if(next==Panel.BLUEPRINT && !BuildConfig.DEBUG) return
        releaseModalReads()
        field.setMenuOpen(true)
        hardware.reset()
        val old=dialog
        old?.setOnDismissListener(null)
        old?.dismiss()
        val builder=AlertDialog.Builder(this,R.style.VesperFieldworkDialog)
        var pauseSource:AlertDialog?=null
        var packSource:AlertDialog?=null
        var workshopSource:AlertDialog?=null
        val panelOwner=field
        var workshopBody:ScrollView?=null
        when(next) {
            Panel.PAUSE -> {
                val sheet=ExpeditionSheet(this,live={
                    panelOwner===field && panel==Panel.PAUSE && pauseSource?.let(::ownsModal)==true
                })
                sheet.primary { pauseSource?.dismiss() }
                sheet.section("Settings")
                sheet.row("Audio",{ showPanel(Panel.AUDIO) },"Field diagnostics",{ showPanel(Panel.INFO) })
                sheet.row("Controls") { showPanel(Panel.CONTROLS) }
                sheet.section("Expedition")
                sheet.row("Journal",{ showPanel(Panel.JOURNAL) },"Tool management",{ showPanel(Panel.TOOLS) })
                if(foldDiagnosticExport!=null) {
                    sheet.section("Preview")
                    sheet.row("Export EIDOLITH gameplay report") {
                        field.ownerFoldReport()?.let { foldDiagnosticExport?.select(it) }
                        pauseSource?.dismiss()
                    }
                    sheet.row("Save and reopen Fold test world") { worldMenu() }
                }
                builder.setTitle("Expedition paused").setView(sheet)
            }
            Panel.AUDIO -> {
                val editor=AudioEditor(this,glass.readSettings(),glass::resumeAudio)
                builder.setTitle("Audio").setView(editor.scroll)
                    .setPositiveButton("Apply") { _,_ -> glass.updateSettings(editor.result()) }
                    .setNeutralButton("Sound") { _,_ ->
                        val label=if(glass.toggle()) "Game sound on" else "Game sound off"
                        field.announceForAccessibility(label)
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
                        workshopPlan==BackpackCatalog.Plan.PRESS_STONE) { plan,amount ->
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
                val rows=arrayOf(
                    "Press stone: 2 earth → 1 stone", "Kindle lumen: 1 moss + 1 stone + 1 lumen → 2 lumen",
                    "Mossbound Pick: 1 moss + 2 stone", "Build trail camp: 1 moss + 1 stone",
                    "Rest at trail camp", "Pilot Cut: clear two supported stone tiles · 1 moss",
                    "Fault Listening: read a deep stone seam", "The Bell Below: awaken at a placed lamp")
                val choices=if(owner.wispsAvailable) rows+"Lumen Wisp: 1 carried Lumen · temporary light" else rows
                val options=choices+"Switchback Step: 3 Stone · two treads"
                builder.setTitle("Fieldwork").setItems(options) { origin,index ->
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
                val report=field.diagnostics()+"\n"+glass.diagnostics()
                builder.setTitle("Field diagnostics").setMessage(report)
                .setPositiveButton("Close",null).setNegativeButton("Controls") { _,_-> showPanel(Panel.CONTROLS) }.apply {
                    val copy=Button(this@MainActivity).apply {
                        text="Copy diagnostics"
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
                    if(EidolithAndroidRenderer.policy.nativeLab == EidolithNativeLab.SURFACE_ATLAS) {
                        setView(LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.VERTICAL
                            addView(copy)
                            addView(Button(this@MainActivity).apply {
                                text = "EIDOLITH Strata"
                                isAllCaps = false
                                setOnClickListener { EidolithAndroidRenderer.openSurfaceLab(this@MainActivity, strata=true) }
                            })
                        })
                    } else setView(copy)
                    when(EidolithAndroidRenderer.policy.nativeLab) {
                        EidolithNativeLab.SURFACE_ATLAS -> setNeutralButton("Vulkan atlas") { _,_ ->
                            EidolithAndroidRenderer.openSurfaceLab(this@MainActivity)
                        }
                        EidolithNativeLab.CAPABILITY_PROBE -> setNeutralButton("Check Vulkan support") { _,_ ->
                            showVulkanInfo(this@MainActivity)
                        }
                        EidolithNativeLab.NONE -> setNeutralButton("Journal") { _,_-> showPanel(Panel.JOURNAL) }
                    }
                }
            }
            Panel.JOURNAL -> {
                val owner=field
                val notes=listOf(WorkshopJournal.page,ExpeditionJournal.saveCopy)+owner.journal()
                val includeScaffold=owner.hasFirstLightScaffold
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
                if(BuildConfig.DEBUG) builder.setNeutralButton("Survey table") { origin,_->if(ownsModal(origin)) showPanel(Panel.BLUEPRINT) }
            }
            Panel.BLUEPRINT -> builder.setTitle("Field blueprint")
                .setView(surveyTablePanel(builder.context,surveyExhibit))
                .setNegativeButton("Close",null)
                .setNeutralButton("Journal") { _,_-> showPanel(Panel.JOURNAL) }
            Panel.WORLDS -> Unit
            Panel.CONTROLS -> {
                val current=controls.read()
                val content=ControlsEditor(this,current)
                builder.setTitle("Mobile controls").setView(content.scroll)
                    .setPositiveButton("Apply") { _,_ -> controls.write(content.result()); applyControlProfile() }
                    .setNeutralButton("Defaults") { _,_ -> controls.write(ControlProfile()); applyControlProfile() }
                    .setNegativeButton("Cancel",null)
            }
        }
        glass.play(GlassCue.UI)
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
    /** No title handoff until the actual task stack is verified on Android. */
    override fun canReturnToMenu():Boolean = false

    /**
     * Main-thread only. Request a read-back-verified save through the existing world lane.
     * Immediate refusals and live completions call done on the main thread.
     * Backgrounding reports "not verified" to the still-owned sheet before retiring it.
     * An already claimed disk write may finish; other retired sheets get no callback.
     */
    override fun requestMenuSave(returnToMenu:Boolean,done:(Boolean)->Unit) {
        check(android.os.Looper.myLooper()==android.os.Looper.getMainLooper())
        val menu=dialog
        if(returnToMenu || !pauseSaveForeground || menu==null || !ownsPauseSaveMenu(menu) ||
            menu.window?.decorView?.hasWindowFocus()!=true || !::field.isInitialized) {
            done(false)
            return
        }
        val ticket=pauseMenuSave.begin()
        if(ticket==null) {
            done(false)
            return
        }
        val pending=PendingPauseSave(ticket,field,menu,done)
        pendingPauseSave=pending
        pending.owner.checkpointPauseMenu(ticket) { verified ->
            handler.post {
                if(pendingPauseSave!==pending || !pauseMenuSave.complete(ticket)) return@post
                pendingPauseSave=null
                // Focus only controls admission. An owned, visible sheet can learn the result.
                if(pauseSaveForeground && pending.owner===field && ownsPauseSaveMenu(menu)) done(verified)
            }
        }
    }

    private fun ownsPauseSaveMenu(menu:AlertDialog):Boolean =
        !isDestroyed && !isFinishing && panel==Panel.PAUSE && ownsModal(menu)

    private fun retirePauseMenuSave(reportInterrupted:Boolean=false) {
        val pending=pendingPauseSave
        pendingPauseSave=null
        pauseMenuSave.retire()
        if(reportInterrupted && pending!=null && pending.owner===field && ownsPauseSaveMenu(pending.menu)) {
            // The visible sheet survives backgrounding. Release its UI ticket now without
            // asserting whether an already-started write eventually reached the disk.
            pending.done(false)
        }
    }

    private fun backpackCatalog()=BackpackCatalog.fromStock(stock.earth,stock.moss,stock.stone,stock.lumen,stock.pick)

    private fun showMaterialIndex(owner:Field,cards:List<MaterialInspection.Card>?,startOn:Tile?=null) {
        val inspector=materialInspectorDialog(this,cards,
            owns={ origin -> owner===field && ownsModal(origin) },
            returnToPack={ showPanel(Panel.BACKPACK) },
            startOn=startOn,chooseTracking={ card -> showMaterialRecipeTracking(owner,card.tile) })
        // Index and details share this exact owner. Recreate returns to the Field Pack.
        dialog?.setOnDismissListener(null); dialog?.dismiss()
        presentModal(inspector,Panel.BACKPACK)
        if(ownsModal(inspector)) FieldworkSkin.decorateShown(inspector)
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
        if(ownsModal(chooser)) FieldworkSkin.decorateShown(chooser)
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
        val loading=AlertDialog.Builder(this).setTitle("Session trailmarks")
            .setMessage("Reading current trailmarks…").setNegativeButton("Close",null)
            .setNeutralButton("Worlds") { origin,_->if(ownsModal(origin)) worldMenu() }.create()
        replaceTrailmarkDialog(loading)
        val lease=AtomicBoolean(true)
        trailMenuLease=lease
        owner.readTrailmarks(lease,action) { view,notice ->
            if(!lease.get() || owner!==field || !ownsModal(loading)) return@readTrailmarks
            val menu=AlertDialog.Builder(this).setTitle("Session trailmarks").setNegativeButton("Close",null)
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
        val target=AlertDialog.Builder(this).setTitle("Trailmark ${pin.id}")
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
        panel=next; dialog=window
        window.setOnDismissListener {
            if(dialog===window) {
                releaseModalReads()
                dialog=null; panel=null
                field.setMenuOpen(false)
            }
        }
        try { window.show(); FieldworkSkin.decorateShown(window) } catch(t:RuntimeException) {
            if(dialog===window) {
                dialog=null; panel=null
                field.setMenuOpen(false)
            }
            throw t
        }
    }
    private data class SlotSummary(val slot:WorldSlot,val state:SlotState,val seed:Long?,val notice:String?)
    private fun slotPrefs()=expeditionPreferences(this)
    private fun replaceDialog(view:AlertDialog) {
        field.setMenuOpen(true)
        dialog?.setOnDismissListener(null); dialog?.dismiss()
        presentModal(view,Panel.WORLDS)
    }
    private fun worldMenu() {
        hardware.reset()
        if(ownerFoldMode) {
            val owner=field
            val confirm=AlertDialog.Builder(this).setTitle("Fold test world")
                .setMessage("Save and reopen this isolated world. Your regular Vesperwake worlds are not opened.")
                .setNegativeButton("Cancel",null)
                .setPositiveButton("Save and reopen",null).create()
            replaceDialog(confirm)
            val action=confirm.getButton(AlertDialog.BUTTON_POSITIVE)
            action.setOnClickListener {
                if(!ownsModal(confirm) || pendingFoldReopenDialog!=null ||
                    confirm.window?.decorView?.hasWindowFocus()!=true) return@setOnClickListener
                pendingFoldReopenDialog=confirm
                action.isEnabled=false
                confirm.setMessage("Verifying the isolated save…")
                // The modal keeps the real gameplay/menu gate paused. Do not change the FoldLayout viewport.
                owner.checkpointOwnerFold { receipt ->
                    if(pendingFoldReopenDialog!==confirm) return@checkpointOwnerFold
                    pendingFoldReopenDialog=null
                    if(!ownsModal(confirm) || isDestroyed || isFinishing || owner!==field) return@checkpointOwnerFold
                    if(confirm.window?.decorView?.hasWindowFocus()!=true) {
                        confirm.setMessage("Save check ended without reopening. Try again when this window is active.")
                        action.isEnabled=true
                        return@checkpointOwnerFold
                    }
                    if(receipt?.state==EidolithFoldStore.State.WRITE_VERIFIED) {
                        // Keep the menu's gameplay gate closed through destruction; do not restore this dialog.
                        confirm.setOnDismissListener(null)
                        confirm.dismiss(); dialog=null; panel=null
                        recreate()
                    } else {
                        confirm.setMessage("Fold test save not verified. Existing files kept. Check the diagnostic report.")
                        action.isEnabled=true
                    }
                }
            }
            return
        }
        val loading=AlertDialog.Builder(this).setTitle("Expeditions").setMessage("Checking local world saves…")
            .setNegativeButton("Close",null).create()
        replaceDialog(loading)
        WorldLane.worker.execute {
            val entries=WorldSlot.entries.map { slot ->
                val x=slotDirectory.open(slot)
                SlotSummary(slot,x.state,x.seed,x.notice)
            }
            handler.post {
                if(isDestroyed || isFinishing || dialog!==loading || !loading.isShowing) return@post
                val labels=entries.map { entry ->
                    val status=when(entry.state) {
                        SlotState.VACANT -> if(entry.slot==WorldSlot.LEGACY) "default seed" else "empty"
                        SlotState.READY -> "seed ${entry.seed}"
                        SlotState.READ_ONLY -> "seed ${entry.seed}, read-only"
                        SlotState.DAMAGED -> "damaged, preserved"
                        SlotState.INTERRUPTED -> "interrupted, preserved"
                    }
                    "${entry.slot.displayName} · $status"+(if(entry.slot==currentSlot) " · active" else "")
                }.toTypedArray()
                val enabled=entries.map { entry ->
                    expeditionRowActionable(entry.slot==currentSlot,entry.state==SlotState.READ_ONLY,BuildConfig.DEBUG)
                }
                val rows=object:ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,labels) {
                    override fun areAllItemsEnabled()=false
                    override fun isEnabled(position:Int)=enabled.getOrElse(position){false}
                    override fun getView(position:Int,convertView:View?,parent:ViewGroup):View =
                        super.getView(position,convertView,parent).apply {
                            isEnabled=isEnabled(position)
                            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES
                        }
                }
                replaceDialog(AlertDialog.Builder(this).setTitle("Expeditions")
                    .setAdapter(rows) { origin,i ->
                        if(ownsModal(origin) && rows.isEnabled(i)) selectWorld(entries[i])
                    }.setNegativeButton("Close",null)
                    .setPositiveButton("Restore a copy") { origin,_->if(ownsModal(origin)) openSaveImport() }
                    .setNeutralButton("Export save copy") { origin,_->if(ownsModal(origin)) showExportSources() }.create())
            }
        }
    }

    private fun showExportSources() {
        val waiting=AlertDialog.Builder(this).setTitle("Export save copy")
            .setMessage("Checking which last-saved expeditions can be copied…")
            .setNegativeButton("Back") { origin,_->if(ownsModal(origin)) worldMenu() }.create()
        replaceDialog(waiting)
        WorldLane.worker.execute {
            val available=WorldSlot.entries.mapNotNull { slot ->
                runCatching { slotDirectory.previewPortableExport(slot) }.getOrNull()
                    ?.takeIf { it.origin==RecoveryCopyOrigin.COMMITTED_PRIMARY }
            }
            handler.post {
                if(!ownsModal(waiting)) return@post
                if(available.isEmpty()) {
                    saveExportResult("No committed primary save is available. Nothing was copied.")
                    return@post
                }
                val labels=available.map { "${it.source.displayName} · seed ${it.seed}" }.toTypedArray()
                replaceDialog(AlertDialog.Builder(this).setTitle("Choose an expedition")
                    .setItems(labels) { origin,i->
                        if(ownsModal(origin)) confirmSaveExport(available[i])
                    }
                    .setNegativeButton("Back") { origin,_->if(ownsModal(origin)) worldMenu() }.create())
            }
        }
    }

    private fun confirmSaveExport(preview:PortableExportPreview) {
        replaceDialog(AlertDialog.Builder(this).setTitle("Export ${preview.source.displayName}")
            .setMessage("Copy the last committed save for seed ${preview.seed}. Current unsaved changes are not included. " +
                "Create a new file on this device for an offline copy; do not choose Replace. " +
                "The picker pauses play, ending active Bell trials and temporary Wisps.")
            .setNegativeButton("Cancel") { origin,_->if(ownsModal(origin)) worldMenu() }
            .setPositiveButton("Choose file") { origin,_->if(ownsModal(origin)) prepareSaveDocument(preview) }
            .create())
    }

    @Suppress("DEPRECATION")
    private fun prepareSaveDocument(preview:PortableExportPreview) {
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
        val waiting=AlertDialog.Builder(this).setTitle("Export save copy")
            .setMessage("Choose where to create the copy. Export does not overwrite world saves.")
            .setNegativeButton("Stop export",null).setCancelable(false).create()
        replaceDialog(waiting)
        waiting.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            if(ownsModal(waiting)) stopSaveExport(waiting,"Export stopped. Export did not replace any world save.")
        }
        WorldLane.worker.execute {
            // Pin before the system picker pauses this Activity and may cause a later autosave.
            val saved=runCatching { slotDirectory.exportPortable(preview.source,preview) }.getOrNull()
            handler.post {
                if(owner!==field || !ownsModal(waiting)) return@post
                if(saved !is PortableExportResult.Exported) {
                    saveExportResult("The save no longer matches the reviewed snapshot. Reopen Expeditions and try again.")
                    return@post
                }
                val request=nextSaveDocumentRequest++
                pendingSaveDocument=PendingSaveDocument(request,owner,waiting,saved.envelopeBytes())
                val name="Vesperwake-${preview.source.name.lowercase()}-${preview.seed}.vwse"
                try {
                    startActivityForResult(PortableExpeditionDocument.createIntent(name),request)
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
        if(foldDiagnosticExport?.consume(requestCode,resultCode,data)==true) return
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
            val outcome=runCatching { PortableExpeditionDocument.writeAndVerify(resolver,uri,copy.envelope,signal) }.getOrNull()
            handler.post {
                handler.removeCallbacks(timeout)
                if(saveDocumentSignal!==signal) return@post
                saveDocumentSignal=null
                if(copy.owner===field && ownsModal(copy.dialog)) {
                    saveExportResult(when(outcome) {
                        PortableExpeditionDocument.Outcome.VERIFIED -> "Save copy exported and verified. Export did not replace any world save."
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
        replaceDialog(AlertDialog.Builder(this).setTitle("Export save copy").setMessage(message)
            .setPositiveButton("Back to worlds") { origin,_->if(ownsModal(origin)) worldMenu() }.create())
    }

    @Suppress("DEPRECATION")
    private fun openSaveImport() {
        if(EidolithCandidateProvider.active(packageName)) {
            saveImportResult("This rendering candidate accepts only worlds created in this installation.")
            return
        }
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
        val waiting=AlertDialog.Builder(this).setTitle("Restore save copy")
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
            val targets=WorldSlot.entries.filter { it!=WorldSlot.LEGACY && it!=activeSlot &&
                runCatching { slotDirectory.files(it).vacant }.getOrDefault(false) }
            handler.post {
                if(owner!==field || !ownsModal(waiting)) return@post
                if(targets.isEmpty()) {
                    saveImportResult("Seed ${verified.seed} verified, but there is no empty slot. No expedition was changed.")
                    return@post
                }
                replaceDialog(AlertDialog.Builder(this).setTitle("Restore seed ${verified.seed}")
                    .setItems(targets.map { "${it.displayName} · empty" }.toTypedArray()) { origin,i ->
                        if(ownsModal(origin)) targets.getOrNull(i)?.let { confirmSaveImport(owner,it,verified) }
                    }
                    .setNegativeButton("Cancel") { origin,_->if(ownsModal(origin)) worldMenu() }.create())
            }
        }
    }

    private fun confirmSaveImport(owner:Field,slot:WorldSlot,verified:PortableWorldSave.Verified) {
        if(owner!==field || slot==currentSlot || slot==WorldSlot.LEGACY) return
        replaceDialog(AlertDialog.Builder(this).setTitle("Restore to ${slot.displayName}?")
            .setMessage("Verified seed ${verified.seed}, save format ${verified.saveVersion}. This copies it into an empty slot. It does not replace or open another expedition.")
            .setNegativeButton("Cancel") { origin,_->if(ownsModal(origin)) worldMenu() }
            .setPositiveButton("Restore copy") { origin,_->if(ownsModal(origin)) commitSaveImport(owner,slot,verified) }
            .create())
    }

    private fun commitSaveImport(owner:Field,slot:WorldSlot,verified:PortableWorldSave.Verified) {
        if(owner!==field || slot==currentSlot || slot==WorldSlot.LEGACY) return
        val waiting=AlertDialog.Builder(this).setTitle("Restoring ${slot.displayName}")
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
        replaceDialog(AlertDialog.Builder(this).setTitle("Restore save copy").setMessage(message)
            .setPositiveButton("Back to worlds") { origin,_->if(ownsModal(origin)) worldMenu() }.create())
    }

    private fun ownsModal(origin:android.content.DialogInterface):Boolean =
        !isDestroyed && !isFinishing && dialog===origin && dialog?.isShowing==true

    private fun selectWorld(entry:SlotSummary) {
        if(BuildConfig.DEBUG && entry.state==SlotState.READ_ONLY) {
            val options=AlertDialog.Builder(this).setTitle(entry.slot.displayName)
                .setMessage(entry.notice ?: "This world is read-only. The original files are kept.")
                .setNegativeButton("Back to worlds") { origin,_->if(ownsModal(origin)) worldMenu() }
                .setNeutralButton("Copy to empty slot") { origin,_->if(ownsModal(origin)) chooseRecoveryTarget(entry.slot) }
            if(entry.slot!=currentSlot) options.setPositiveButton("Open read-only") { origin,_->if(ownsModal(origin)) activate(entry.slot,null) }
            replaceDialog(options.create())
            return
        }
        if(entry.slot==currentSlot) return
        if(entry.state==SlotState.DAMAGED || entry.state==SlotState.INTERRUPTED) {
            replaceDialog(AlertDialog.Builder(this).setTitle(entry.slot.displayName)
                .setMessage(entry.notice ?: "The original files are preserved.")
                .setPositiveButton("Back to worlds") { _,_ -> worldMenu() }.create())
            return
        }
        if(entry.state==SlotState.VACANT && entry.slot!=WorldSlot.LEGACY) {
            val edit=EditText(this).apply {
                hint="World seed"
                contentDescription="World seed, signed 64-bit integer"
                inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
                filters=arrayOf(android.text.InputFilter.LengthFilter(20))
            }
            val routes=FieldRoutePreset.entries.associateWith { route ->
                Button(this).apply {
                    text="Choose field route · ${route.title}"
                    isAllCaps=false
                    minHeight=(48*resources.displayMetrics.density+.5f).toInt()
                    setSingleLine(false)
                }
            }
            val hint=TextView(this).apply {
                visibility=View.GONE
                accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
            val pane=LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL
                val pad=(18*resources.displayMetrics.density).toInt()
                setPadding(pad,0,pad,0); addView(edit,LinearLayout.LayoutParams(-1,-2))
                routes.values.forEach { addView(it,LinearLayout.LayoutParams(-1,-2)) }
                addView(hint,LinearLayout.LayoutParams(-1,-2))
            }
            val scroll=ScrollView(this).apply { addView(pane) }
            val prompt=AlertDialog.Builder(this).setTitle("Start ${entry.slot.displayName}")
                .setMessage("Enter a signed seed, use a random one, or choose a field route. Choosing only fills in the seed. Other worlds are kept.")
                .setView(scroll).setPositiveButton("Create",null)
                .setNeutralButton("Random seed",null).setNegativeButton("Cancel",null).create()
            replaceDialog(prompt)
            edit.addTextChangedListener(object:TextWatcher {
                override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
                override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) {
                    val preset=FieldRoutePreset.fromSeedField(s?.toString().orEmpty())
                    val message=preset?.hint.orEmpty()
                    if(hint.text!=message) hint.text=message
                    hint.visibility=if(preset==null) View.GONE else View.VISIBLE
                }
                override fun afterTextChanged(s:Editable?) {}
            })
            routes.forEach { (route,button) ->
                button.setOnClickListener {
                    if(ownsModal(prompt)) {
                        edit.error=null
                        edit.setText(route.seed.toString())
                        edit.setSelection(edit.length())
                        scroll.scrollTo(0,0)
                    }
                }
            }
            prompt.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                if(ownsModal(prompt)) edit.setText(java.security.SecureRandom().nextLong().toString())
            }
            prompt.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if(ownsModal(prompt)) {
                    val seed=edit.text.toString()
                    if(WorldSlots.parseSeed(seed)==null) edit.error="Enter a signed 64-bit whole number"
                    else activate(entry.slot,seed)
                }
            }
            return
        }
        activate(entry.slot,null)
    }
    private fun chooseRecoveryTarget(source:WorldSlot) {
        if(!BuildConfig.DEBUG) return
        val loading=AlertDialog.Builder(this).setTitle("Make a playable copy")
            .setMessage("Checking the committed save and empty slots…")
            .setNegativeButton("Cancel") { origin,_->if(ownsModal(origin)) worldMenu() }.create()
        replaceDialog(loading)
        WorldLane.worker.execute {
            val preview=slotDirectory.previewRecoveryCopy(source)
            val empty=WorldSlot.entries.filter { it!=WorldSlot.LEGACY && it!=source &&
                slotDirectory.open(it).state==SlotState.VACANT }
            handler.post {
                if(isDestroyed || isFinishing || dialog!==loading || !loading.isShowing) return@post
                if(preview==null || empty.isEmpty()) {
                    val message=if(preview==null) "There is no committed read-only save to copy."
                        else "No empty slot is available. No world was changed."
                    replaceDialog(AlertDialog.Builder(this).setTitle("Copy unavailable").setMessage(message)
                        .setPositiveButton("Back to worlds") { origin,_->if(ownsModal(origin)) worldMenu() }.create())
                    return@post
                }
                val titles=empty.map { it.displayName }.toTypedArray()
                replaceDialog(AlertDialog.Builder(this).setTitle("Choose an empty slot")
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
        replaceDialog(AlertDialog.Builder(this).setTitle("Confirm playable copy")
            .setMessage("Copy the $origin for ${source.displayName} (seed ${preview.seed}) into ${target.displayName}? The original files will not change.")
            .setNegativeButton("Cancel") { origin,_->if(ownsModal(origin)) worldMenu() }
            .setPositiveButton("Make copy") { origin,_->if(ownsModal(origin)) commitRecoveryCopy(source,target,preview) }.create())
    }

    private fun commitRecoveryCopy(source:WorldSlot,target:WorldSlot,preview:RecoveryCopyPreview) {
        if(!BuildConfig.DEBUG) return
        val waiting=AlertDialog.Builder(this).setTitle("Making playable copy")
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
                val report=AlertDialog.Builder(this).setTitle(if(result==RecoveredSlotCopy.COPIED)
                    "Playable copy created" else "Copy not completed").setMessage(message)
                    .setNegativeButton("Back to worlds") { origin,_->if(ownsModal(origin)) worldMenu() }
                if(result==RecoveredSlotCopy.COPIED) report.setPositiveButton("Open copy") { origin,_->if(ownsModal(origin)) activate(target,null) }
                replaceDialog(report.create())
            }
        }
    }

    private fun activate(slot:WorldSlot,seed:String?) {
        if(ownerFoldMode) return // Never persist or route a stock slot from the dedicated preview.
        val loading=AlertDialog.Builder(this).setTitle(slot.displayName).setMessage("Opening the local expedition…").create()
        replaceDialog(loading)
        WorldLane.worker.execute {
            val creation=seed?.let { slotDirectory.createWithReceipt(slot,it) }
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
                    recreate()
                } else replaceDialog(AlertDialog.Builder(this).setTitle(slot.displayName)
                    .setMessage(denial)
                    .setPositiveButton("Back to worlds") { origin,_ -> if(ownsModal(origin)) worldMenu() }.create())
            }
        }
    }

    private fun showScaffoldCheck() {
        val owner=field
        if(!owner.hasFirstLightScaffold) return
        val lease=AtomicBoolean(true)
        val note=AlertDialog.Builder(this).setTitle(SCAFFOLD_TITLE)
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
        val builder=AlertDialog.Builder(this).setTitle(page.title)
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
        val note=AlertDialog.Builder(this).setTitle(page.title)
            .setMessage(page.observed+"\n\n"+page.actionHint)
            .setPositiveButton("Return to journal") { origin,_ -> if(ownsModal(origin)) showPanel(Panel.JOURNAL) }.setNegativeButton("Close",null).create()
        presentModal(note,Panel.JOURNAL)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        nextSaveDocumentRequest=savedInstanceState?.getInt("vesper-save-document-next",7400)?.coerceIn(7400,32001) ?: 7400
        glass = GlassSound(this)
        ownerFoldMode=EidolithFoldStore.isCandidate(BuildConfig.DEBUG,packageName)
        strictQaOwner=EidolithCandidateProvider.strictOwner(this,intent.getStringExtra("vesper-strict-qa-route"))
        val ownerSaveRoot=filesDir.toPath()
        val openedFoldStore=if(ownerFoldMode) OwnerFoldStoreLease.open(packageName,ownerSaveRoot) else null
        currentSlot=if(ownerFoldMode) WorldSlot.TWO else {
            val remembered=runCatching { slotPrefs().getString("active",null) }.getOrNull()
            WorldSlot.entries.firstOrNull { it.name==remembered } ?: WorldSlot.LEGACY
        }
        slotDirectory=SlotDirectory(if(ownerFoldMode) EidolithFoldStore.privateRoot(ownerSaveRoot) else ownerSaveRoot)
        field = Field(this,currentSlot,slotDirectory,glass::play,{day,weather,cave,biome,cue -> glass.environment(day,weather,cave,biome,cue)},glass::echo,glass::playAt,glass::land,
            ownerFoldMode=ownerFoldMode, ownerFoldStore=openedFoldStore,strictSceneSource=strictQaOwner?.source,
            strictEditAllowed=strictQaOwner?.let { it::isObservedViewport },
            strictTargetObserved=strictQaOwner?.let { it::isObservedTarget }) { found ->
            stock=found
            if(::hotbar.isInitialized) hotbar.refresh(found,field.mode)
        }
        hotbar=Hotbar(this,{ showPanel(Panel.BACKPACK) }) { material -> selectTool(material) }
        controls=ControlStore(this)
        hardware=ExternalControls(this,field::hardwareAxes,{field.jump.set(1)},field::holdHardware,field::resetControl,
            field::queueGamepadJump,field::revokeGamepadJump)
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
            setOnClickListener { click() }
        }
        val edge=(48*resources.displayMetrics.density).toInt()
        val jumpButton=nativeControl("Jump","↑") { field.jump.set(1) }
        var touchUse=false
        val use=nativeControl("Use","⊕") { if(!touchUse) field.accessibleUse() }
        use.setOnTouchListener { button,event ->
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    button.isPressed=true
                    field.holdUse(true)
                }
                MotionEvent.ACTION_MOVE -> if(event.x !in 0f..button.width.toFloat() || event.y !in 0f..button.height.toFloat()) {
                    button.isPressed=false
                    field.holdUse(false)
                }
                MotionEvent.ACTION_UP -> {
                    val wasPressed=button.isPressed
                    button.isPressed=false
                    field.holdUse(false)
                    if(wasPressed) {
                        touchUse=true
                        try { button.performClick() } finally { touchUse=false }
                    }
                }
                MotionEvent.ACTION_CANCEL -> { button.isPressed=false; field.holdUse(false) }
            }
            true
        }
        val tool=nativeControl("Tool","⚒") {
            val next=when(field.mode) { Tile.AIR -> Tile.EARTH; Tile.EARTH -> Tile.STONE; Tile.STONE -> Tile.LUMEN; else -> Tile.AIR }
            selectTool(next)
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
        val guardButton=nativeControl("Guard","◇") { if(!touchGuard) field.guard.set(1) }
        guardButton.setOnTouchListener { button,event ->
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    button.isPressed=true
                    field.guard.set(1)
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
        if(EidolithCandidateProvider.strictQaAvailable(packageName)) {
            val test=strictQaOwner!=null
            if(test) rail.addView(nativeControl("Copy strict GPU QA report; hold to share","QA") {
                strictQaOwner?.copyReport()
            }.apply {
                setOnLongClickListener { strictQaOwner?.shareReport(); true }
            },LinearLayout.LayoutParams(edge,edge))
            rail.addView(nativeControl(if(test) "Exit strict GPU QA" else "Strict GPU QA",if(test) "×" else "GPU") {
                if(test) {
                    intent.removeExtra("vesper-strict-qa-route")
                    recreate() // Explicit exit, never an automatic Canvas fallback.
                } else AlertDialog.Builder(this).setTitle("EIDOLITH strict GPU QA")
                    .setItems(arrayOf("Direct Vulkan Test","ANGLE Test (force Vulkan preflight failure)")) { _,index ->
                        intent.putExtra("vesper-strict-qa-route",if(index==0)"direct" else "force_angle")
                        recreate()
                    }.setNegativeButton("Cancel",null).show()
            },LinearLayout.LayoutParams(edge,edge))
        }
        field.actionVisibility={ manualUse,manualJump ->
            use.visibility=if(manualUse) View.VISIBLE else View.GONE
            jumpButton.visibility=if(manualJump) View.VISIBLE else View.GONE
        }
        field.refreshActions()
        strictQaOwner?.install(layout,layout,field::strictQaViewport)
        layout.addView(field, FrameLayout.LayoutParams(-1,-1))
        layout.addView(bar, FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
        layout.addView(rail, FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.RIGHT))
        if(EidolithCandidateProvider.active(packageName) && !BuildConfig.EIDOLITH_STRICT_DUAL_QA) {
            foldDiagnosticExport=EidolithReportExport(this) { text ->
                Toast.makeText(this,text,Toast.LENGTH_SHORT).show()
            }
            val renderer=object:TextView(this) {
                private val update=object:Runnable {
                    override fun run() {
                        if(!isAttachedToWindow) return
                        val label=field.ownerFoldStatus().label
                        if(text.toString()!=label) text=label
                        postDelayed(this,500L)
                    }
                }
                override fun onAttachedToWindow() {
                    super.onAttachedToWindow(); post(update)
                }
                override fun onDetachedFromWindow() {
                    removeCallbacks(update); super.onDetachedFromWindow()
                }
            }.apply {
                text=EidolithOwnerRunReport.State.NOT_OBSERVED.label
                setTextColor(0xfff9eafa.toInt()); setBackgroundColor(0xd0181026.toInt())
                textSize=13f; maxLines=2
                accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
                val pad=(6*resources.displayMetrics.density).roundToInt()
                setPadding(pad,pad,pad,pad)
            }
            layout.addView(renderer,FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.LEFT).apply {
                topMargin=(56*resources.displayMetrics.density).roundToInt()
            })
        }
        bar.addOnLayoutChangeListener { _,_,top,_,_,_,_,_,_ -> field.updateDock(top) }
        outer.addView(layout,FrameLayout.LayoutParams(-1,-1))
        val notice=TextView(this).apply {
            text="Play paused. Enlarge or unfold the window."
            setTextColor(0xfff9eafa.toInt())
            gravity=Gravity.CENTER
            visibility=View.GONE
        }
        outer.addView(notice,FrameLayout.LayoutParams(-1,-1))
        posture=FoldLayout(this,outer,layout,notice,hardware::reset,field::setViewportPlayable)
        setContentView(outer)
        outer.requestApplyInsets()
        val restored=savedInstanceState?.getString("vesper-active-panel")
        Panel.entries.firstOrNull { it.name==restored && it!=Panel.MARKS }?.let { prior ->
            outer.post { if(!isDestroyed && !isFinishing && dialog==null) showPanel(prior) }
        }
    }
    override fun onSaveInstanceState(state:Bundle) {
        state.putInt("vesper-save-document-next",nextSaveDocumentRequest) // only request cursor, never URI or bytes
        panel?.let { state.putString("vesper-active-panel",it.name) }
        super.onSaveInstanceState(state)
    }
    private fun selectTool(material:Tile) {
        field.selectMode(material)
        hotbar.refresh(stock,material)
        val title=if(material==Tile.AIR) "Mine" else "Build with ${material.name.lowercase()}"
        field.announceForAccessibility(title)
        Toast.makeText(this,title,Toast.LENGTH_SHORT).show()
    }
    private fun applyControlProfile() {
        if(!::controls.isInitialized) return
        val profile=controls.read()
        field.applyProfile(profile)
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
    override fun onConfigurationChanged(configuration:android.content.res.Configuration) {
        super.onConfigurationChanged(configuration)
        applyControlProfile()
    }
    override fun dispatchGenericMotionEvent(event:MotionEvent):Boolean {
        if(::hardware.isInitialized && dialog==null && hasWindowFocus() && field.isShown && field.viewportPlaying && hardware.motion(event)) return true
        return super.dispatchGenericMotionEvent(event)
    }
    override fun dispatchKeyEvent(event:KeyEvent):Boolean {
        if(::hardware.isInitialized && dialog==null && hasWindowFocus() && field.isShown && field.viewportPlaying && hardware.key(event,currentFocus is Button)) return true
        return super.dispatchKeyEvent(event)
    }
    override fun onStart() { super.onStart(); posture.start(); hardware.start() }
    override fun onStop() { hardware.stop(); posture.stop(); super.onStop() }
    override fun onResume() {
        super.onResume()
        pauseSaveForeground=true
        glass.resume(); field.resume(); strictQaOwner?.resume()
    }
    override fun onPause() {
        strictQaOwner?.pause()
        pauseSaveForeground=false
        retirePauseMenuSave(reportInterrupted=true)
        pendingFoldReopenDialog?.let { pending ->
            pendingFoldReopenDialog=null
            // Backgrounding invalidates UI reopen authorization but never interrupts a writer in progress.
            if(dialog===pending) pending.dismiss()
        }
        EidolithCandidateProvider.backgroundOwnerConsent()
        if(scaffoldLease!=null) dialog?.setMessage("Reading paused. Reopen the check from the Journal for a current observation.")
        releaseModalReads(); hardware.reset(); field.pause(); glass.pause(); super.onPause()
    }
    /** Exercise the real worker gate without pretending the fixture is a physical posture. */
    internal fun viewportGateForDebug(visible:Boolean) {
        check(BuildConfig.DEBUG && android.os.Looper.myLooper()==android.os.Looper.getMainLooper())
        field.setViewportPlayable(visible)
    }
    /** Instrumentation may wait for already queued writes; does not mutate the world or expose saves. */
    fun afterWorldLaneForDebug(probe:Runnable) {
        check(BuildConfig.DEBUG)
        WorldLane.worker.execute(probe)
    }
    override fun onDestroy() {
        foldDiagnosticExport?.close(); foldDiagnosticExport=null
        pendingSaveDocument=null
        saveDocumentSignal?.cancel(); saveDocumentSignal=null
        pendingImportDocument=null
        importDocumentSignal?.cancel(); importDocumentSignal=null
        importCommitLease?.set(false); importCommitLease=null
        releaseModalReads()
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        dialog=null
        strictQaOwner?.close(); strictQaOwner=null
        field.close(); glass.close()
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
    val accepted:SwitchbackPreviewLease.Footprint?=null,val acceptedTick:Long?=null,
    val terrainDrawTick:Long=tick,val sampledAtPaintTick:Long=tick,val afterPaintPublishedTick:Long=tick)
private data class BuildCommitNotice(val edit:Edit,val label:BuildCommitLabel,val receipt:PlacementResult,
                                     val tick:Long,val expiresAt:Long)
internal data class DrawnBuildPreview(val material:Tile,val x:Int?,val y:Int?,val status:PlacementStatus?,
                                     val tick:Long,val stock:Int,val hint:String,
                                     val committedTick:Long?=null,val committed:Boolean?=null,
                                     val committedStatus:PlacementStatus?=null,val committedCaption:String?=null)
private data class Frame(val worldIncarnation:Any,val area: Area, val left: Int, val top: Int, val rasterEpoch:Long, val terrainRaster:FrameTerrainRaster, val cells: IntArray, val index:RasterIndex, val oreAppearance:ByteArray, val wetLampTiles:IntArray,
                         val x0: Double, val y0: Double, val x: Double, val y: Double,
                         val strideBefore:SurveyorStride.Pose,val strideAfter:SurveyorStride.Pose,
                         val flight:SurveyorFlight.Pose,val landingAge:Int,
                         val time: Long, val earth: Int, val lumen: Int, val moss: Int, val stone: Int, val saveNotice: String?,
                         val clockTicks: Long, val day: Double, val weather: Weather,val rainWindow:RainWindow,val shelter:RainShelterStatus,
                         val animals: List<Sighting>, val animalMotion:MosskipperMotion.Frame,
                         val wildlifeMenu:Long,val wildlifeViewport:Long,val wildlifeLifecycle:Long,val reach: ListeningReach?,
                         val upgraded: Boolean, val target: Dig?, val build:BuildPreview?, val committedBuild:BuildCommitNotice?, val progress: Float,
                         val lights: LightField?, val biome: Biome, val warning: StrikeWarning?,
                         val resolve: Int, val exhausted: Boolean, val reaction: EncounterEvent, val survey: SurveyStep, val guideMode:Tile,
                         val pins:List<Trailmark>, val route:TrailRoute?, val surveyLine:SurveyLine?, val camps:List<Dig>,val echo:EchoDiscovery?,val look:Look,val landmark:FieldLandmark?,val moths:List<MirrorMoth>,val strata:StrataSlice?,val twoLights:JournalPage,val mineNotice:String?,val mineReceipt:MiningReceipt?,val miningChips:MiningChipBurst?,val mineFocus:MiningRefusalFocus?,val seamFace:Dig?,val bell:BellView?,val wisps:List<WispView>,val heldBuild:HeldBuildWorker.Preview?,val step:StepPreview?,val lastStepCommit:SwitchbackCommit?,val campFootprint:CampFramePreview?,val grounded:Boolean=false,val visibility:PrismaVisibilityMask?=null)

internal fun expeditionPreferences(context: Context) =
    context.getSharedPreferences("vesper_worlds_v1", Context.MODE_PRIVATE)

internal object WorldLane {
    // One ordered lane for every slot. Each Field retains its original slot and store.
    val worker=ScheduledThreadPoolExecutor(1) { work ->
        Thread(work,"vesper-world").apply { isDaemon=true }
    }.also { it.removeOnCancelPolicy=true }
}
/** Matches only the checked test app and physical application-private directory; one process lease. */
private object OwnerFoldStoreLease {
    private var currentRoot:java.nio.file.Path?=null
    private var current:EidolithFoldStore?=null
    fun open(packageName:String,appFiles:java.nio.file.Path):EidolithFoldStore? {
        val root=EidolithFoldStore.privateRoot(appFiles)
        if(currentRoot==null) {
            val created=EidolithFoldStore.admit(BuildConfig.DEBUG,packageName,WorldSlot.TWO,appFiles) ?: return null
            currentRoot=root
            current=created
        }
        return current.takeIf { currentRoot==root && EidolithFoldStore.isCandidate(BuildConfig.DEBUG,packageName) }
    }
}
internal fun newTransientOwnerPreviewField(context:Context,slot:WorldSlot,
        transient:EidolithTransientOwnerField):EidolithOwnerPreviewPlayfield {
    check(EidolithCandidateProvider.active(context.packageName) && transient.isLive())
    val worldView=Field(context,slot,null,{}, { _,_,_,_,_ -> },{}, { _,_,_ -> },{},
        ownerSyntheticField=transient,inventoryChanged={})
    return object:EidolithOwnerPreviewPlayfield {
        override val view:View get()=worldView
        override fun begin():Boolean {
            if(!transient.isLive() || !worldView.armOwnerSyntheticEdit()) return false
            worldView.setViewportPlayable(true)
            worldView.resume()
            return true
        }
        override fun observedEdit()=worldView.ownerSyntheticEditSnapshot()!=null
        override fun close()=worldView.close()
    }
}
private class Field(context: Context, private val slot:WorldSlot, private val slotDirectory:SlotDirectory?,
    private val chime:(GlassCue)->Unit, private val score:(Double,Weather,Boolean,Biome,Moonwake)->Unit, private val echoTone:(Int)->Unit,
    private val spatialChime:(GlassCue,Double,Double)->Unit,
    private val landingChime:(Double)->Unit,
    private val ownerSyntheticField:EidolithTransientOwnerField?=null,
    private val ownerFoldMode:Boolean=false,
    private val ownerFoldStore:EidolithFoldStore?=null,
    private val strictSceneSource:EidolithLiveSceneSource?=null,
    private val strictEditAllowed:((Long)->Boolean)?=null,
    private val strictTargetObserved:((Long,EidolithQaEditWitness.Target)->Boolean)?=null,
    private val inventoryChanged:(Stock)->Unit) : View(context) {
    private val thread=WorldLane.worker
    private var loop: java.util.concurrent.ScheduledFuture<*>? = null
    private val store = if(ownerSyntheticField==null && !ownerFoldMode) AtomicFile(File(context.filesDir,slot.basename)) else null
    private var ownerFoldScope:EidolithFoldStore.Scope?=null // WorldLane only.
    private var ownerFoldAttempted=false
    @Volatile var ownerFoldStoreReceipt:EidolithFoldStore.Receipt?=null
        private set
    @Volatile var ownerFoldOpenReceipt:EidolithFoldStore.Receipt?=null
        private set

    fun checkpointOwnerFold(done:(EidolithFoldStore.Receipt?)->Unit) {
        if(!ownerFoldMode) return
        thread.execute {
            save()
            val receipt=ownerFoldStoreReceipt
            post { done(receipt) }
        }
    }
    fun checkpointPauseMenu(ticket:PauseMenuSaveGate.Ticket,done:(Boolean)->Unit) {
        thread.execute {
            // A replacement/dismissal before WorldLane claims this request must not start a write.
            if(ticket.claim()) done(save(verifyStock=true))
        }
    }

    private val edits = ArrayBlockingQueue<Edit>(24)
    private val campRequests=ArrayBlockingQueue<CampRequest>(4)
    private val stepLease=SwitchbackPreviewLease()
    private val switchbackWorkerScope=::stepScope
    private val stepPainter=SwitchbackTargetPainter()
    private var lastStepCommit:SwitchbackCommit?=null // World lane; only reported by the debug observer.
    private var drawnStep:SwitchbackPreviewLease.Drawn?=null
    private var lastStepHint:String?=null
    private var lastStepScope:SwitchbackPreviewLease.Scope?=null
    private val echo=LumenEcho()
    val wispsAvailable=context.packageName=="com.shamelessabyss.vesperwake" &&
        !BuildConfig.VULKAN_PROBE && !BuildConfig.WSI_PREVIEW
    private val wisps=LumenWisps()
    private val wispPainter=LumenWispPainter()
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
    private val frameTimes=FrameWindow()
    private val drawTimes=FrameWindow()
    private val drawWall=DrawWallSamples()
    private val canvasFrames=EidolithCanvasFrames<Frame>(::renderWorldFrame)
    private val thermals=VisualThermals()
    @Volatile private var quality=ThermalVisuals(CosmeticTier.FULL,ThermalReport.UNAVAILABLE,null)
    private val power=context.getSystemService(android.os.PowerManager::class.java)
    private val thermalPoll=object:Runnable {
        override fun run() {
            if(!active) return
            val state=if(android.os.Build.VERSION.SDK_INT>=29) runCatching { power?.currentThermalStatus }.getOrNull() else null
            quality=thermals.update(android.os.SystemClock.elapsedRealtime(),state)
            if(foldPacing!=null && foldVisible())
                foldPacing.conditions(state,display?.mode?.refreshRate?.times(1000f)?.roundToInt(),width,height)
            postDelayed(this,1000)
        }
    }
    private val choreographer=Choreographer.getInstance()
    private val frameCallback=object:Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos:Long) {
            if(!active) return
            frameTimes.frame(frameTimeNanos)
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
    private var zoom=1f
    var actionVisibility:((Boolean,Boolean)->Unit)?=null
    fun refreshActions() {
        // Context entry disarms; returning to Mine under a held aim requires neutral again.
        hud.mining(mode==Tile.AIR && armedCamp==null && !stepLease.isEngaged(),rearm=false)
        mobile=hud.intent
        actionVisibility?.invoke(mode!=Tile.AIR || armedCamp!=null || stepLease.isEngaged() || !controlProfile.autoMine,!controlProfile.stickJump)
        updateSpokenControls()
    }
    private fun controlsHint():String {
        val movement=if(controlProfile.stickJump) "Lift the move stick to jump." else "Move with the left stick; press Jump to jump."
        val action=when {
            armedCamp!=null -> "Aim at the camp target and press Use."
            mode!=Tile.AIR -> "Build ${mode.name.lowercase()}: aim, then press Use to place."
            controlProfile.autoMine -> "Deflect the aim stick to mine; return to neutral after selecting Mine."
            else -> "Aim with the right stick and hold Use to mine."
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
    private val gestureJump=GestureJump()
    private var world: Sandbox? = null
    // Opaque identity copied into immutable worker publications; never exposes the Sandbox.
    private var paintWorldIncarnation=Any()
    @Volatile private var ownerEditObserver:EidolithOwnerEditObserver?=null
    private var ownerEditGeneration=0L // Main thread; never saved or exported here.
    /** Only the candidate-owned transient world token can arm this slot. */
    fun armOwnerSyntheticEdit():Boolean {
        check(Looper.myLooper()==Looper.getMainLooper())
        val transient=ownerSyntheticField ?: return false
        if(!transient.isLive() || ownerEditGeneration==Long.MAX_VALUE) return false
        val next=EidolithCandidateProvider.openOwnerEditObserver(context,slot,++ownerEditGeneration,transient) ?: return false
        clearOwnerEditObservation()
        ownerEditObserver=next
        return true
    }
    fun ownerSyntheticEditSnapshot():EidolithOwnerEditObserver.Partial? =
        ownerEditObserver?.partial()
    private fun clearOwnerEditObservation() {
        ownerEditObserver?.revoke()
        ownerEditObserver=null
    }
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
    private fun canEditTerrain():Boolean = if(strictSceneSource==null) true
        else viewportGate.let { it.playable && strictEditAllowed?.invoke(it.revision)==true }
    private fun canEditTarget(g:Sandbox,at:Dig,mode:EidolithQaEditWitness.Mode,buildMaterial:Tile?=null):Boolean =
        if(strictSceneSource==null) true else viewportGate.let { scope ->
            scope.playable && strictTargetObserved?.invoke(scope.revision,
                EidolithQaEditWitness.Target(mode,at.x,at.y,g.tile(at.x,at.y).ordinal,
                    buildMaterial.takeIf { strictSceneSource.companionRequired }))==true
        }
    fun strictQaViewport():Long?=viewportGate.takeIf { active && it.playable && !menuGate.open && hasWindowFocus() }?.revision
    fun setViewportPlayable(playable:Boolean) {
        synchronized(craftGate) {
            val old=viewportGate
            if(old.playable==playable) return
            viewportGate=ViewportPlayGate(playable,old.revision+1)
            if(!playable) recipes.clear()
        }
        invalidateFoldDraw()
        eidolithFieldChunks?.revoke()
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
            revokeWispInput()
            clearSwitchback()
        }
        synchronized(craftGate) {
            val old=menuGate
            if(old.open==open) return
            menuGate=MenuGate(open,old.revision+1)
        }
        invalidateFoldDraw()
        eidolithFieldChunks?.revoke()
        if(open) resetControl()
    }
    private var savedAt = 0L
    private val wildlifeSnapshot=WildlifeSnapshotCache()
    private val wildlifeSampleTicks=12
    private val mosskipperMotion=MosskipperMotion(normalSamplePeriod=wildlifeSampleTicks)
    private var animalMotion=mosskipperMotion.clear() // World-lane immutable publication.
    private val surveyorFlight=SurveyorFlight()
    private val surveyorStride=SurveyorStride()
    private var strideBefore=SurveyorStride.Pose.NEUTRAL
    private var strideAfter=SurveyorStride.Pose.NEUTRAL

    private fun clearFieldMotion() {
        surveyorFlight.clear()
        animalMotion=mosskipperMotion.clear()
        strideAfter=surveyorStride.clear()
        strideBefore=strideAfter
        miningChips=null
    }
    private var animalMotionEpoch=-1L
    @Volatile private var wildlifeLifecycle=0L
    private var wildlifeLifecycleSeen=-1L
    @Volatile private var reduceAmbientMotion=false
    private val mosskipperPainter=MosskipperPainter()
    private val glassbackPainter=GlassbackPainter()
    private val miningChipPainter=MiningChipPainter()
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
    private val landmarkPainter=FieldLandmarkPainter()
    private val trailFlagPainter=TrailFlagPainter()
    private val trailCampPainter=TrailCampPainter()
    private val mothPainter=MirrorMothPainter()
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
    private var bellNoticeUntil=0L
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
    private var lastEnvironment:AudioEnvironment?=null
    private var lastAudioBiome:Biome?=null
    private var lastAdmittedScore=Moonwake.QUIET // World lane: never re-derived from raw UI weather.
    private var lastFootstep=0L
    private val weatheredIn=WeatheredIn()
    @Volatile private var weatheredInPage:JournalPage?=null
    private val rainShelter=RainShelterProbe()
    private val shelterSurvey=RainShelterSurvey()
    private val rainScoreStability=ShelterScoreStability()
    private val skyline=SkylinePainter()
    private val moon=MoonCrescentPainter()
    private val rainfront=RainfrontShadePainter()
    private val rainImpacts=RainSurfaceImpactPainter()
    private val steppeVeil=SteppeVeil()
    private val bellPainter=BellBelowPainter()
    private val strataWindow=StrataWindow()
    private val strataPainter=CaveStrataPainter()
    private val genesisWorldPreview=BuildConfig.DEBUG && context.packageName=="com.shamelessabyss.vesperwake.preview.genesis"
    private val cavernCurtain=if (genesisWorldPreview) CavernCurtainPainter() else null
    private var reactionUntil=0L
    private var saveNotice: String? = null
    private var mineNotice:String?=null
    private var mineReceipt:MiningReceipt?=null
    private var miningChips:MiningChipBurst?=null
    private var mineFocus:MiningRefusalFocus?=null
    private val capacityNotice=MiningCapacityNotice()
    private var seamFace:Dig?=null
    private var seamOre:SeamProspect?=null
    private var seamUntil=0L
    private var allowSave = ownerSyntheticField==null && !ownerFoldMode
    private val foldPacing=if(ownerFoldMode) EidolithOwnerRunReport.pacing else null
    private var foldDraw=EidolithOwnerRunReport.State.NOT_OBSERVED
    private var lastFoldDraw=EidolithOwnerRunReport.State.NOT_OBSERVED
    private var foldDrawValid=false
    private fun invalidateFoldDraw() {
        if(foldPacing==null) return
        foldDrawValid=false
        foldPacing.interrupt()
    }
    private fun foldVisible() = active && viewportPlaying && !menuGate.open && isShown && hasWindowFocus()
    fun ownerFoldStatus() = when {
        ownerFoldOpenReceipt?.state==EidolithFoldStore.State.REFUSED -> EidolithOwnerRunReport.State.WORLD_UNAVAILABLE
        !foldVisible() -> EidolithOwnerRunReport.State.PAUSED
        !foldDrawValid -> EidolithOwnerRunReport.State.NOT_OBSERVED
        else -> foldDraw
    }
    fun ownerFoldReport() = foldPacing?.let {
        val state=if(ownerFoldOpenReceipt?.state==EidolithFoldStore.State.REFUSED)
            EidolithOwnerRunReport.State.WORLD_UNAVAILABLE else lastFoldDraw
        EidolithOwnerRunReport.json(state,it.snapshot(),eidolithFieldChunks?.foldHealth())
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val form = Path()
    private var spriteAtlas: SpriteAtlas? = null
    private var terrainSprites: TerrainSpritePainter? = null
    private val eidolithFieldChunks=EidolithCandidateProvider.bind(context,slot) ?: if(BuildConfig.DEBUG &&
        (context.packageName=="com.shamelessabyss.vesperwake.eidolithstratalab" ||
            context.packageName=="com.shamelessabyss.vesperwake.preview.eidolith"))
        EidolithFieldChunkFixture.bind(context.packageName,slot) else null
    private val terrainBuffer=PrismaTerrainBuffer()
    private val artwork = FieldArt()
    private val startupAtlas = SpriteAtlasWarmup.claim(context.applicationContext.assets) { atlas ->
        spriteAtlas = atlas
        terrainSprites = TerrainSpritePainter(atlas,gpuChunks=eidolithFieldChunks)
        artwork.bindSprites(atlas)
        invalidate()
    }
    private val fieldStatus=FieldStatusPainter()
    private val steppeTufts=SteppeSplinterPainter()
    private val installedLamps=InstalledLampPainter()
    private val visibleRainLamps=VisibleRainLamps()
    private val buildTargetPainter=BuildTargetPainter()
    private val campFootprintPainter=CampFootprintPainter()
    private var drawnCampFootprint:CampFramePreview?=null
    private var drawnCampHint:String?=null
    private var lastBuildMode=Tile.AIR
    private var lastBuildHint:String?=null
    private var lastWispArmed=false
    private var lastBuildGeneration=0L
    private var lastBuildModeRevision=0L
    private val wickReeds=WickReedPainter()
    private val steppeProbeOrigin=if(BuildConfig.DEBUG) IntArray(2) else null
    private var playerFacesLeft = false
    private val caveLight=CaveLightWindow(placedOnly=true)
    private val terrainWindow=FrameTerrainWindow()
    private var skyBiome:Biome?=null
    private val gleams=IntArray(9) { l -> (l*17 shl 24) or 0x9b5ce9 }
    private var sky: Shader? = null
    private val scale = resources.displayMetrics.density
    private val BELL_VISIBLE=setOf(BellState.TELLS,BellState.STAGGERED,BellState.BLOCKED,BellState.DODGED,BellState.HIT)
    private val colors = intArrayOf(0, 0xff437e70.toInt(), 0xff4c3255.toInt(), 0xff27233f.toInt(), 0xff472f62.toInt(), 0xff17112a.toInt())
    private val tileKinds = Tile.entries
    @Volatile private var area = Area(10, 10, 24f)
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
    fun selectMode(newMode:Tile) {
        clearSwitchback()
        heldBuildWorker?.invalidate()
        revokeWispInput()
        if(mode!=newMode) buildModeRevision++
        mode=newMode; holdForAccessibility=false; armedCamp=null; campBuildArm=null
        hud.mining(mode==Tile.AIR); mobile=hud.intent
        mining.set(null); mineTap.set(null)
        refreshActions()
    }
    fun chooseCamp(action:CampAction) {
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
            listOfNotNull(MechanicsJournal.insert(frame?.bell,frame?.landmark,placedLampThisVisit),witnessedCover,lightKeptPage,mothShelterPage,vitrialRoadPage,switchbackPage,weatheredInPage)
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
    fun diagnostics():String {
        val thermal=quality.rawStatus
        val refresh=display?.mode?.refreshRate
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
            "${if(local.biome==Biome.LANTERNFEN) "Lanternfen" else "Vitrial Steppe"}, ${local.weather.name.lowercase()}, resolve ${local.resolve} of 3\n"
        return "Renderer: ${EidolithAndroidRenderer.policy.renderer.label} (accelerated: $isHardwareAccelerated)\n" +
            (eidolithFieldChunks?.diagnostics()?.let { "$it\n" } ?: "") + contextLine +
            ((local?.saveNotice ?: local?.mineNotice)?.let { "Field note: $it\n" } ?: "") +
            "Original atlas: ${if(spriteAtlas!=null) "loaded" else "vector fallback"}; terrain bitmap batches: ${terrainSprites?.bitmapDraws ?: 0}\n" +
            "Terrain bitmap builds this redraw: ${terrainSprites?.bitmapBuilds ?: 0}/2; direct atlas tiles: ${terrainSprites?.directTileDraws ?: 0}\n" +
            "Terrain cache: ${terrainSprites?.cachedChunks ?: 0} chunks; ${terrainSprites?.cachedBytes ?: 0L} bytes (tracked bound 4 MiB)\n" +
            "Display refresh: ${refresh ?: "not reported"} Hz\n" +
            "Thermal status: ${thermal ?: "not reported"}; ${quality.tier.name.lowercase()} cosmetic budget\n" +
            "Android-reported Vulkan level: ${vkl ?: "not reported"}\n" +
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
        frameTimes.reset(); drawTimes.reset(); drawWall.reset(); thermals.interruptSampling()
        if(foldPacing!=null) {
            invalidateFoldDraw()
            EidolithOwnerRunReport.note(EidolithOwnerRunReport.Event.RESUME)
        }
        post(thermalPoll)
        choreographer.postFrameCallback(frameCallback)
        loop = thread.scheduleWithFixedDelay({ pulse() }, 0, 8, TimeUnit.MILLISECONDS)
        postInvalidateOnAnimation()
    }
    fun pause() {
        if(foldPacing!=null) {
            invalidateFoldDraw()
            EidolithOwnerRunReport.note(EidolithOwnerRunReport.Event.PAUSE)
        }
        ownerSyntheticField?.revoke()
        clearOwnerEditObservation()
        eidolithFieldChunks?.revoke()
        wildlifeLifecycle++
        revokeWispInput()
        synchronized(craftGate) { active=false; recipes.clear() }
        choreographer.removeFrameCallback(frameCallback)
        removeCallbacks(thermalPoll); thermals.interruptSampling()
        loop?.cancel(false); loop = null
        resetControl(); trailRequests.clear(); echoRequest.set(0)
        thread.execute {
            clearFieldMotion()
            bellBelow.cancel(); bellNoticeUntil=0; wisps.clear(); time = 0; save()
        }
    }
    fun close() {
        ownerSyntheticField?.revoke()
        clearOwnerEditObservation()
        eidolithFieldChunks?.close()
        wildlifeLifecycle++
        clearSwitchback()
        heldBuildWorker?.invalidate()
        revokeWispInput()
        synchronized(craftGate) { active=false; recipes.clear() }
        loop?.cancel(false); loop=null
        thread.execute { clearFieldMotion(); wisps.clear() }
        choreographer.removeFrameCallback(frameCallback); removeCallbacks(thermalPoll)
        startupAtlas.close()
        artwork.bindSprites(null); terrainSprites?.close(); spriteAtlas?.close()
        terrainSprites = null; spriteAtlas = null
    }

    private fun load():Sandbox? {
        if(ownerFoldMode) {
            if(ownerFoldAttempted) return null
            ownerFoldAttempted=true
            val result=ownerFoldStore?.openNew()
            ownerFoldScope=result?.scope
            ownerFoldOpenReceipt=result?.receipt ?: EidolithFoldStore.Receipt(EidolithFoldStore.State.REFUSED)
            EidolithOwnerRunReport.open(ownerFoldOpenReceipt)
            if(result?.world==null) saveNotice="Fold test save unavailable. Existing files kept."
            return result?.world
        }
        ownerSyntheticField?.let {
            check(!allowSave && store==null)
            return it.claimWorld()
        }
        val inspected=requireNotNull(slotDirectory).open(slot)
        allowSave=inspected.mayAutosave || (slot==WorldSlot.LEGACY && inspected.state==SlotState.VACANT)
        saveNotice=if(inspected.world==null && !allowSave)
            "Original save files kept. Playing a temporary world; saving is paused." else inspected.notice
        return inspected.world ?: Sandbox.begin(SEED)
    }
    private fun save(verifyStock:Boolean=false):Boolean {
        if(ownerFoldMode) {
            val scope=ownerFoldScope
            val testWorld=world
            val receipt=if(scope!=null && testWorld!=null)
                ownerFoldStore?.save(scope,testWorld,::writeEidolithFoldAtomic) else null
            ownerFoldStoreReceipt=receipt ?: EidolithFoldStore.Receipt(EidolithFoldStore.State.REFUSED)
            val verified=receipt?.state==EidolithFoldStore.State.WRITE_VERIFIED
            EidolithOwnerRunReport.write(ownerFoldStoreReceipt)
            if(!verified) saveNotice="Fold test save not verified."
            return verified
        }
        val g = world ?: return false
        if (!allowSave) return false
        val output=store ?: return false
        val bytes:ByteArray
        try {
            bytes = g.encode()
            val out = output.startWrite()
            try { out.write(bytes); output.finishWrite(out) }
            catch (e: Exception) { output.failWrite(out); throw e }
        } catch (_: Exception) {
            saveNotice = "Save failed. Previous file retained."
            return false
        }
        if(!verifyStock) return true // Existing periodic/lifecycle saves do not reread the file.
        val verified=try {
            output.openRead().use { exactPauseSaveReadback(bytes,it) }
        } catch(_:Exception) { false }
        if(!verified) saveNotice="Save was not verified."
        return verified
    }
    private fun pulse() {
        if (!active || ownerSyntheticField?.isLive()==false) return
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
            world?.cancelMining()
            time=0L
        }
        if(!viewport.playable) {
            if(BuildConfig.DEBUG) ViewportClockProbe.publish(world?.clockTicks ?: -1L,viewport.revision,false,menuGate.open)
            return
        }
        val g = world ?: (load() ?: return).also {
            world=it
            paintWorldIncarnation=Any()
            eidolithFieldChunks?.worldLoaded(it.seed)
            heldBuildWorker=HeldBuildWorker(it)
            hasFirstLightScaffold=it.seed==FirstLightRoute.SEED
        }
        val gate=menuGate
        if(menuSeen!=gate.revision) {
            menuSeen=gate.revision
            clearFieldMotion()
            buildCommitNotice=null
            mineReceipt=null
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
        val tickBefore=g.clockTicks
        while (now - time >= PERIOD) {
            if(!active || viewportGate!==viewport || menuGate!==gate || gate.open) { time=0L; break }
            x0 = g.x; y0 = g.y
            var usedTool=!atPlayerCamera() || edits.isNotEmpty() || campRequests.isNotEmpty() ||
                stepLease.blocksOrdinary(aimRise)
            repeat(4) {
                if(viewportGate!==viewport) return@repeat
                val e = edits.poll()?.takeIf { it.generation==controlsGeneration }
                if(e==null || !canEditTerrain()) return@repeat
                val request=e.held
                var committedLumen:LumenOrigin?=null
                val receipt=if(request!=null) {
                    val scope=holdScope()
                    when(val result=heldBuildWorker?.commit(scope,request) {
                        currentHoldScope(scope) && !encounter.isExhausted && canEditTerrain()
                    }) {
                        is HeldBuildWorker.Commit.Checked->result.receipt
                        else-> {
                            post { if(currentHoldScope(scope)) holdFeedback("Held target changed. Nothing placed.") }
                            null
                        }
                    }
                } else {
                    val tile=if(!encounter.isExhausted) e.aim?.let { targeted(it,g.x,g.y,false,g::tile) } else null
                    tile?.takeIf {
                        (strictSceneSource==null || (e.modeRevision==buildModeRevision && e.material==mode)) &&
                            canEditTarget(g,it,EidolithQaEditWitness.Mode.PLACE,e.material)
                    }?.let {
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
                        if(committedLumen==LumenOrigin.INSTALLED_LAMP) placedLampThisVisit=true
                    }
                    ChimeSynthesis.placementCue(e.material,receipt,committedLumen)?.let { cue -> post { chime(cue); tactile() } }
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
                    if(receipt.crafted) { chime(GlassCue.CRAFT); tactile() }
                }
            } }
            if(viewportGate!==viewport) { time=0L; break }
            val held = walk.get()
            val tap = nudge.getAndSet(0)
            val mineInputGeneration=controlsGeneration
            val mineModeRevision=buildModeRevision
            val gesture=resolvedControls()
            val digital=if(held!=0) held else tap
            val axis=if(gesture.moveAxis!=0.0) gesture.moveAxis else digital.toDouble()
            val currentGeneration=controlsGeneration
            if(observedControls!=currentGeneration) { autoHop.reset(); gestureJump.reset(); observedControls=currentGeneration }
            val directJump=jump.getAndSet(0)!=0
            val manual=gamepadJump.take() || directJump
            val upward=if(controlProfile.stickJump) gestureJump.request(gesture,g.isGrounded)
                else { gestureJump.reset(); false }
            usedTool=usedTool || (gesture.aimActive && gesture.mineRequested && mode==Tile.AIR)
            val assisted=if(manual || upward || !controlProfile.autoHop) { autoHop.reset(); false }
                else autoHop.request(g,axis,usedTool)
            val groundedBefore=g.isGrounded
            val oldX=g.x; val oldY=g.y
            val incomingVelocity=g.verticalVelocity
            g.tick(Input(jump=manual||upward||assisted,moveAxis=axis))
            when {
                groundedBefore && !g.isGrounded && g.y<oldY -> post { chime(GlassCue.JUMP) }
                !groundedBefore && g.isGrounded -> post {
                    if(active && hasWindowFocus() && wildlifeLifecycle==motionLifecycle && viewportPlaying &&
                        viewportGate===viewport && menuGate===gate && !gate.open) landingChime(incomingVelocity)
                }
                g.isGrounded && g.x!=oldX && g.clockTicks-lastFootstep>=12 -> {
                    val stepCue=FootstepAudio.cue(g)
                    lastFootstep=g.clockTicks
                    if(stepCue!=null) post {
                        if(active && hasWindowFocus() && wildlifeLifecycle==motionLifecycle && viewportPlaying &&
                            viewportGate===viewport && menuGate===gate && !gate.open) chime(stepCue)
                    }
                }
            }
            strideBefore=strideAfter
            strideAfter=surveyorStride.observe(g,reduceAmbientMotion)
            surveyorFlight.observe(g)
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
            val guardPressed=guard.getAndSet(0)!=0
            val before=bellBelow.view
            val bellWasActive=bellBelow.active
            val bell=if(bellWasActive) bellBelow.tick(g,guardPressed) else before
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
            val rawEvent=if(bellWasActive) EncounterEvent.NONE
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
            val treatedStep=stepLease.pollWorker(g.clockTicks,switchbackWorkerScope)?.let { request ->
                if(commitSwitchback(g,request)) changed=true
                true
            } ?:false
            val camp=campRequests.poll()?.takeIf { it.generation==controlsGeneration &&
                ((it.action!=CampAction.PILOT && it.action!=CampAction.BUILD) || strictSceneSource==null) }
            if(camp?.action==CampAction.WISP) {
                val launched=synchronized(wispGate) {
                    if(!active || !wispsAvailable || viewportGate!==viewport || gate.open || menuGate!==gate || !atPlayerCamera() ||
                        camp.generation!=controlsGeneration || camp.wispLease!=wispLease) null
                    else !encounter.isExhausted && !bellBelow.active &&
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
                    if(target!=null && horizontal && !nearbyEnemy && !encounter.isExhausted &&
                        encounter.warning==null && bellBelow.begin(g,BellSite(target.x-toward,target.y,target.x),
                            if(accessibility?.isTouchExplorationEnabled==true) 32 else 20)) {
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
                    if(target!=null && horizontal && !encounter.isExhausted && canEditTerrain() && g.pilotCut(target.x,target.y,direction)) {
                        changed=true; post { chime(GlassCue.STONE); tactile() }
                        "Pilot Cut opened two stone tiles."
                    } else "Pilot Cut needs the pick, one moss, and two reachable supported stones below open headroom."
                } else if(request.action==CampAction.BUILD) {
                    when {
                        !canEditTerrain() -> "The renderer has not verified this view. Nothing placed."
                        encounter.isExhausted -> "Too exhausted to build a camp."
                        target==null -> "Aim at the left tile of a two-tile camp site."
                        else -> when(g.campBuildCheck(target.x,target.y)) {
                            CampBuildStatus.READY -> if(g.buildCamp(target.x,target.y)) {
                                changed=true; post { chime(GlassCue.PLACE); tactile() }; "Trail camp built"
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
            val aim=if(canEditTerrain() && camp==null && !treatedStep && armedCamp==null && !stepLease.blocksOrdinary(aimRise) &&
                atPlayerCamera() && gesture.aimActive && gesture.mineRequested && mode==Tile.AIR) targeted(gesture,g.x,g.y,true,g::tile) else null
            if(aim==null || encounter.isExhausted || !canEditTarget(g,aim,EidolithQaEditWitness.Mode.MINE)) { g.cancelMining(); mineNotice=null; mineFocus=null }
            else {
                val was=g.tile(aim.x,aim.y)
                val observedEdit=ownerEditObserver?.takeIf { was==Tile.MOSS && !allowSave && g.seed==8L && it.wantsMossEdit() }
                val observedStock=if(observedEdit!=null) g.count(Tile.MOSS) else -1
                val outcome=g.workMine(aim.x,aim.y)
                mineNotice=when(outcome) {
                    MineResult.EDIT_LIMIT -> "Terrain journal full. Remove a placed block or restore a mined tile."
                    MineResult.STOCK_LIMIT -> capacityNotice.read(g,was)
                    else -> null
                }
                mineFocus=if(mineNotice!=null && mineInputGeneration==controlsGeneration &&
                    mineModeRevision==buildModeRevision && menuGate===gate && !gate.open &&
                    mode==Tile.AIR && armedCamp==null && camp==null && !stepLease.blocksOrdinary(aimRise) && atPlayerCamera())
                    MiningRefusalFocus.update(mineFocus,outcome,mineNotice,mineInputGeneration,mineModeRevision,
                        gesture.aimX,gesture.aimY,aimStrength(gesture)) else null
                if(outcome==MineResult.MINED) {
                    if(foldPacing!=null) EidolithOwnerRunReport.note(EidolithOwnerRunReport.Event.MINE)
                    observedEdit?.acceptMossEdit(aim.x,aim.y,g.clockTicks,observedStock,g.count(Tile.MOSS),
                        g.tile(aim.x,aim.y)==Tile.AIR)
                    mineReceipt=MiningReceipt.read(was,outcome,g.clockTicks,mineInputGeneration,mineModeRevision)
                    miningChips=MiningChipBurst.read(aim.x,aim.y,was,outcome,g.clockTicks,
                        mineInputGeneration,mineModeRevision)
                    changed=true
                    post { chime(miningCue(was)); tactile() }
                } else if(outcome==MineResult.WORKING && g.clockTicks%12==0L) {
                    post { chime(miningCue(was)) }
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
        val a = area
        val camera=look
        val left = floor(g.x+camera.x).toInt() - a.cols/2
        val top = floor(g.y+camera.y).toInt() - a.rows/2
        val rasterEpoch=g.terrainEpoch
        val previous = latest
        // The simulation-lane cache copies only overlap and proven one-epoch cell deltas.
        val terrainRaster=terrainWindow.sample(g,left,top,a.cols,a.rows)
        val raster=terrainRaster.visibleCells()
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
            quality.tier.wetLampAccent(controlProfile.reduceWeatherMotion,a.unit))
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
        val dig=if(armedCamp==null && !stepBusy && aimed.aimActive && atPlayerCamera() &&
            (aimed.mineRequested || strictSceneSource!=null) && selected==Tile.AIR)
            targeted(aimed,g.x,g.y,true,g::tile) else null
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
        if(mineReceipt?.label(g.clockTicks,controlsGeneration,buildModeRevision)==null)
            mineReceipt=null
        if(miningChips?.ageAt(g.clockTicks,controlsGeneration,buildModeRevision)==null)
            miningChips=null
        latest = Frame(paintWorldIncarnation,a,left,top,rasterEpoch,terrainRaster,raster,rasterIndex,oreAppearance,wetLampTiles,x0,y0,g.x,g.y,strideBefore,strideAfter,surveyorFlight.pose,surveyorFlight.landingAge,time,stock.earth,stock.lumen,stock.moss,stock.stone,saveNotice,g.clockTicks,phase,weather,rainWindow,shelterSurvey.statusAt(g,sx,sy),animals,animalMotion,gate.revision,viewport.revision,motionLifecycle,reach,g.ownsMossboundPick,dig,building,buildCommitNotice,
            miningFraction,lit,RegionClimate.at(floor(g.x).toInt()),encounter.warning,encounter.resolve,encounter.isExhausted,reaction,g.currentSurveyStep(),selected,trailSnapshot,refreshTrailSurvey(g).route,surveyLine,camps,echoMark,camera,landmark,moths,strataWindow.sample(g,left,a.cols),twoLights.page,mineNotice,mineReceipt,miningChips,mineFocus,seamFace,bellBelow.view.takeIf { bellBelow.active || g.clockTicks<bellNoticeUntil },wisps.list(),holdPreview,stepPreview,lastStepCommit,campFootprint,g.isGrounded,visibility)
        strictSceneSource?.let { sink ->
            val frame=checkNotNull(latest)
            if(active && !gate.open && menuGate===gate && viewportGate===viewport &&
                wildlifeLifecycle==motionLifecycle && area==a && frame.visibility!=null) {
                val selectedTarget=frame.target ?: frame.build?.cell
                val expedition=if(sink.companionRequired) {
                    val pose=SurveyorAnimation.frame(frame.clockTicks,frame.x!=frame.x0,!frame.grounded,
                        frame.progress>0 && selected==Tile.AIR,!reduceAmbientMotion,frame.flight,frame.landingAge)
                    ExpeditionVisual(lit,frame.strata,pose,
                        if(aimed.aimActive) aimed.aimX<0 else frame.x<frame.x0,
                        frame.upgraded,selected,frame.build?.status==PlacementStatus.READY,
                        if(selected==Tile.AIR && frame.target!=null) frame.progress else 0f,
                        frame.moss,frame.earth,frame.stone,frame.lumen,
                        ExpeditionEnvironment(frame.animals,frame.animalMotion,frame.warning,frame.clockTicks,
                            frame.x,frame.day,frame.weather,!reduceAmbientMotion,frame.strideAfter,frame.progress>0))
                } else null
                sink.publish(viewport.revision,frame.left,frame.top,a.cols,a.rows,frame.cells,frame.oreAppearance,
                    frame.visibility,frame.x,frame.y,frame.x+frame.look.x,frame.y+frame.look.y,
                    selectedTarget?.x,selectedTarget?.y,frame.resolve,3,
                    if(frame.target!=null) EidolithQaEditWitness.Mode.MINE else if(frame.build!=null)
                        EidolithQaEditWitness.Mode.PLACE else null, visual=expedition)
            }
        }
    }
    private fun miningCue(tile:Tile)=when(tile) {
        Tile.MOSS -> GlassCue.MOSS; Tile.EARTH -> GlassCue.EARTH
        Tile.LUMEN -> GlassCue.LUMEN; else -> GlassCue.STONE
    }
    fun applyProfile(profile:ControlProfile) {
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
        clearSwitchback()
        newBuildAim()
        revokeWispInput()
        if(BuildConfig.DEBUG && (mobile.moveAxis!=0.0 || mobile.aimActive))
            android.util.Log.i("VesperInputProof","reset active controls; " +
                Throwable().stackTrace.take(4).joinToString(" / ") { it.methodName })
        hud.cancel(); mobile=hud.intent; holdForAccessibility=false
        hardware=ExternalAxes(); hardwareUse=false; buttonUse=false
        controlsGeneration++
        edits.clear(); campRequests.clear(); armedCamp=null; campBuildArm=null; walk.set(0); nudge.set(0); jump.set(0); gamepadJump.clear(); guard.set(0)
        mining.set(null); mineTap.set(null)
        refreshActions()
    }
    override fun onWindowFocusChanged(hasFocus:Boolean) {
        super.onWindowFocusChanged(hasFocus)
        invalidateFoldDraw()
        if(!hasFocus) {
            eidolithFieldChunks?.revoke()
            wildlifeLifecycle++
            resetControl()
        } else reduceAmbientMotion=!android.animation.ValueAnimator.areAnimatorsEnabled()
    }
    private fun aimStrength(input:MobileIntent):Double = input.aimStick?.let {
        (hypot(it.dx,it.dy)/it.radius).coerceIn(0.0,1.0)
    } ?: .65
    private fun targeted(input:MobileIntent,x:Double,y:Double,mine:Boolean,tile:(Int,Int)->Tile):Dig? {
        if(!input.aimActive) return null
        val targets=ToolRay.trace(x,y,input.aimX,input.aimY,aimStrength(input),tile)
        return (if(mine) targets.mine else targets.build)?.let { Dig(it.x,it.y) }
    }
    private fun resolvedControls():MobileIntent {
        val touch=mobile
        val remote=hardware
        val aiming=touch.aimActive||remote.aiming
        return touch.withResolvedAxes(moveAxis=if(touch.moveAxis!=0.0) touch.moveAxis else remote.move,
            aimX=if(touch.aimActive) touch.aimX else remote.aimX,
            aimY=if(touch.aimActive) touch.aimY else remote.aimY,
            aimActive=aiming,
            // Controllers retain explicit trigger/Use admission; touch auto-mine belongs only to its reducer.
            mineRequested=aiming && (touch.mineRequested || hardwareUse || (buttonUse && remote.aiming)),
            aimStick=if(touch.aimActive) touch.aimStick else null)
    }
    fun hardwareAxes(next:ExternalAxes) {
        if(next.aiming && !hardware.aiming) newBuildAim()
        hardware=next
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
        return when(stepLease.take(stepScope(),frame?.clockTicks ?: -1L,stamp)) {
            SwitchbackPreviewLease.Use.NotArmed -> false
            SwitchbackPreviewLease.Use.Refused -> {
                if(BuildConfig.DEBUG) android.util.Log.i("VesperSwitchbackProof",
                    "Use refused tick=${frame?.clockTicks} draw=${stamp?.tick} sameScope=${stamp?.scope==stepScope()}")
                if(stepLease.forPreview()!=null) holdFeedback("Step preview not ready. Nothing spent.")
                true
            }
            is SwitchbackPreviewLease.Use.Queued -> {
                if(BuildConfig.DEBUG) android.util.Log.i("VesperSwitchbackProof",
                    "Use admitted tick=${frame?.clockTicks} draw=${stamp?.tick}")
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
                    if(strictSceneSource!=null || !stepUsable() || stepScope()!=scope || !canEditTerrain()) false else {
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
                if(built) { chime(GlassCue.PLACE); tactile() }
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
        if(strictSceneSource!=null && (action==CampAction.PILOT || action==CampAction.BUILD)) return true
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
        if(strictSceneSource!=null) return null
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
                intent.aimX,intent.aimY,aimStrength(intent)))
            holdFeedback("Build aim held. Press Use once.")
        else holdFeedback("Aim with Earth or Stone first.")
    }
    private fun useHeldBuild():Boolean {
        if(strictSceneSource!=null || !controlProfile.holdBuildAim) return false
        val worker=heldBuildWorker ?: return false
        if(!canEditTerrain()) return false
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
        hardwareUse=on && intent.aimActive
        val material=mode
        if(hardwareUse && material!=Tile.AIR && atPlayerCamera() && canEditTerrain()) edits.offer(Edit(intent,material,controlsGeneration,buildModeRevision))
    }
    fun holdUse(held:Boolean) {
        if(held && useSwitchback()) { hud.holdUse(false); mobile=hud.intent; buttonUse=false; return }
        if(held && useHeldBuild()) { hud.holdUse(false); mobile=hud.intent; buttonUse=false; return }
        if(held && campUse(resolvedControls())) { hud.holdUse(false); mobile=hud.intent; buttonUse=false; return }
        hud.holdUse(held); mobile=hud.intent
        val intent=resolvedControls()
        buttonUse=held && hardware.aiming && !mobile.aimActive
        val material=mode
        if(held && material!=Tile.AIR && intent.aimActive && atPlayerCamera() && canEditTerrain()) edits.offer(Edit(intent,material,controlsGeneration,buildModeRevision))
    }
    fun accessibleUse() {
        if(useSwitchback() || campUse(resolvedControls())) return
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
        if(strictSceneSource!=null)return // Strict QA deliberately uses one fixed logical pitch.
        if(factor!=zoom) newBuildAim()
        zoom=factor; refreshArea(width,height)
    }
    private fun refreshArea(w:Int,h:Int) {
        if(w<=0 || h<=0) return
        val next=if(strictSceneSource!=null) {
            val fit=EidolithQaViewport.fit(w,h) ?: return
            Area(EidolithQaViewport.RASTER_COLS,EidolithQaViewport.RASTER_ROWS,fit.pixelsPerTile)
        } else {
            val base=max(20f*scale,max(w/70f,h/50f))
            val unit=max(base*zoom,max(w/74f,h/58f))
            Area(ceil(w/unit).toInt()+4,ceil(h/unit).toInt()+4,unit)
        }
        if(next!=area) {
            invalidateFoldDraw()
            eidolithFieldChunks?.revoke()
        }
        area=next
    }
    fun updateDock(top:Int) {
        if(top==dockTop) return
        dockTop=top
        resizeTouchHud(width,height)
        invalidate()
    }
    override fun onDetachedFromWindow() {
        invalidateFoldDraw()
        clearOwnerEditObservation()
        eidolithFieldChunks?.revoke()
        super.onDetachedFromWindow()
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        if(foldPacing!=null && (w!=oldw || h!=oldh)) {
            invalidateFoldDraw()
            EidolithOwnerRunReport.note(EidolithOwnerRunReport.Event.VIEWPORT)
        }
        clearOwnerEditObservation()
        eidolithFieldChunks?.revoke()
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

    override fun onDraw(c: Canvas) {
        // Isolated strict mode uses the owned GPU surface, not a Canvas game frame.
        if(strictSceneSource!=null)return
        super.onDraw(c)
        if(active) {
            drawTimes.frame(System.nanoTime())
            val delay=quality.tier.redrawDelayMs
            if(delay==0L) postInvalidateOnAnimation() else postInvalidateDelayed(delay)
        }
        if(foldPacing!=null) {
            foldDraw=EidolithOwnerRunReport.State.NOT_OBSERVED
            foldDrawValid=false
        }
        val p = latest ?: run { foldPacing?.interrupt(); touchRoom.drawBeforeFrame(c,width,scale); return }
        val timed=drawWall.shouldTime(active && viewportPlaying && !menuGate.open && isShown && hasWindowFocus())
        val observe=foldPacing!=null && foldVisible() && p.wildlifeMenu==menuGate.revision &&
            p.wildlifeViewport==viewportGate.revision && p.wildlifeLifecycle==wildlifeLifecycle && p.area==area
        val began=if(timed || observe) android.os.SystemClock.elapsedRealtimeNanos() else 0L
        canvasFrames.submit(c,p)
        if(timed) drawWall.record(began,android.os.SystemClock.elapsedRealtimeNanos())
        foldPacing?.let { pacing ->
            if(observe && foldVisible() && p.wildlifeLifecycle==wildlifeLifecycle &&
                p.wildlifeMenu==menuGate.revision && p.wildlifeViewport==viewportGate.revision && p.area==area) {
                foldDrawValid=true
                lastFoldDraw=foldDraw
                val backend=when(foldDraw) {
                    EidolithOwnerRunReport.State.NATIVE_TERRAIN -> EidolithPlayablePacing.Backend.NATIVE_TERRAIN_PRESENT
                    EidolithOwnerRunReport.State.NO_ENDPOINT,EidolithOwnerRunReport.State.NO_NATIVE_DRAW ->
                        EidolithPlayablePacing.Backend.CANVAS_TERRAIN_ONLY
                    else -> EidolithPlayablePacing.Backend.UNKNOWN
                }
                pacing.completedDraw(began,backend)
            } else pacing.interrupt()
        }
    }
    private fun renderWorldFrame(c:Canvas,p:Frame) {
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
        val playerX=p.x0+(p.x-p.x0)*t; val playerY=p.y0+(p.y-p.y0)*t
        val cx=playerX+p.look.x; val cy=playerY+p.look.y
        val u=p.area.unit; val mx=width/2f; val my=height/2f
        if(quality.tier==CosmeticTier.FULL)
            rainfront.draw(c,p.rainWindow,p.index,p.area.rows,mx+(p.left-cx).toFloat()*u,my+(p.top-cy).toFloat()*u,u)
        moon.draw(c,width*.78f,height*.19f,u,daylight)
        artwork.stars(c,width,height,scale,(1.0-daylight*.76).toFloat())
        if(p.biome==Biome.VITRIAL_STEPPE) steppeVeil.draw(c,width.toFloat(),height.toFloat(),daylight.toFloat())
        skyline.draw(c,width,height,if(p.biome==Biome.LANTERNFEN) BiomeSkyline.LANTERNFEN else BiomeSkyline.VITRIAL_STEPPE,cx,daylight.toFloat(),p.clockTicks,
            allowAtmosphericVeil=quality.tier==CosmeticTier.FULL && !reduceAmbientMotion && !controlProfile.reduceWeatherMotion)
        p.strata?.let { strataPainter.draw(c,it,mx+(p.left-cx).toFloat()*u,my-cy.toFloat()*u,u) }
        if (cavernCurtain!=null && quality.tier==CosmeticTier.FULL) {
            p.strata?.takeIf { it.first==p.left && it.columns==p.area.cols }?.let {
                cavernCurtain.draw(c,p.cells,it,p.top,mx+(p.left-cx).toFloat()*u,my+(p.top-cy).toFloat()*u,u,p.biome)
            }
        }
        if(BuildConfig.DEBUG && caveProbeOrigin!=null) {
            val output=CaveFrameProbe.current()
            val layers=p.strata
            val lighting=p.lights
            if(output!=null && layers!=null && lighting!=null && p.biome==Biome.LANTERNFEN &&
                layers.first==p.left && layers.columns==p.area.cols) {
                fun airLight(x:Int,y:Int):Int {
                    val col=x-p.left; val row=y-p.top
                    return if(col in 0 until p.area.cols && row in 0 until p.area.rows &&
                        p.cells[row*p.area.cols+col]==Tile.AIR.ordinal) lighting.at(x,y) else -1
                }
                getLocationOnScreen(caveProbeOrigin)
                output.set(CavePixelFrame(cx,cy,u,mx,my,caveProbeOrigin[0],caveProbeOrigin[1],
                    airLight(CaveFrameProbe.UPPER_X,CaveFrameProbe.UPPER_Y),
                    airLight(CaveFrameProbe.LOWER_X,CaveFrameProbe.LOWER_Y),
                    airLight(CaveFrameProbe.LIT_X,CaveFrameProbe.LIT_Y)))
            } else output?.set(null)
        }
        @Suppress("UNCHECKED_CAST")
        val steppeProbe=if(BuildConfig.DEBUG && p.biome==Biome.VITRIAL_STEPPE)
            getTag(R.id.vesper_steppe_pixel_probe) as? AtomicReference<SteppeDrawProbe> else null
        var steppeSeen=0
        val visibleStrata=p.strata?.takeIf { it.first==p.left && it.columns==p.area.cols }
        // Genesis is authoritative: camouflage hidden ore before atlas policy/cache work.
        val terrainCells=terrainBuffer.prepare(p.cells,p.oreAppearance)
        val terrainOriginX=mx+(p.left-cx).toFloat()*u
        val terrainOriginY=my+(p.top-cy).toFloat()*u
        val scene=eidolithFieldChunks
        if(scene==null) {
            terrainSprites?.let { painter ->
                painter.draw(c,terrainCells,p.area.cols,p.area.rows,p.left,p.top,
                    terrainOriginX,terrainOriginY,u,visibility=p.visibility)
                if(foldPacing!=null && (painter.bitmapDraws>0 || painter.directTileDraws>0))
                    foldDraw=EidolithOwnerRunReport.State.NO_ENDPOINT
            }
        } else {
            scene.beginDraw(c.isHardwareAccelerated && active && viewportPlaying && hasWindowFocus() &&
                isShown && !menuGate.open && p.wildlifeMenu==menuGate.revision &&
                p.wildlifeViewport==viewportGate.revision && p.wildlifeLifecycle==wildlifeLifecycle && p.area==area,
                p.left,p.top,p.area.cols,p.area.rows,p.cells,p.oreAppearance,p.visibility,terrainOriginX,terrainOriginY,u,width,height)
            try {
                terrainSprites?.let { painter ->
                    val receipt=ownerEditObserver?.takeIf { it.wantsNativeFrame() }
                    painter.draw(c,terrainCells,p.area.cols,p.area.rows,p.left,p.top,
                        terrainOriginX,terrainOriginY,u,visibility=p.visibility,ownerTarget=receipt?.targetForNextDraw())
                    val nativeDraw=scene.recordTerrainDraw(painter.visibleGpuChunkDraws,painter.gpuChunkDraws,
                        painter.bitmapDraws,painter.frameCacheHits)
                    if(foldPacing!=null) foldDraw=when {
                        nativeDraw -> EidolithOwnerRunReport.State.NATIVE_TERRAIN
                        painter.visibleGpuChunkDraws>0 -> EidolithOwnerRunReport.State.UNKNOWN
                        painter.bitmapDraws>0 || painter.directTileDraws>0 -> EidolithOwnerRunReport.State.NO_NATIVE_DRAW
                        else -> EidolithOwnerRunReport.State.NOT_OBSERVED
                    }
                    if(nativeDraw) receipt?.acceptNativeFrame(p.clockTicks,p.moss,p.left,p.top,p.area.cols,
                        p.area.rows,p.cells,painter.renderedOwnerTarget)
                }
            } finally { scene.endDraw() }
        }
        val weatherMotionReduced=controlProfile.reduceWeatherMotion
        val cosmeticTier=quality.tier
        val motionContextCurrent=active && viewportPlaying && hasWindowFocus() && !menuGate.open &&
            p.wildlifeMenu==menuGate.revision && p.wildlifeViewport==viewportGate.revision &&
            p.wildlifeLifecycle==wildlifeLifecycle
        val canAnimateField=motionContextCurrent && p.clockTicks<Long.MAX_VALUE && !reduceAmbientMotion
        for(i in p.cells.indices) {
            val actual=p.cells[i]
            val tile=if(actual==Tile.LUMEN.ordinal && p.oreAppearance[i]==OreVisibility.HIDDEN) Tile.STONE.ordinal else actual
            val wx=p.left+i%p.area.cols; val wy=p.top+i/p.area.cols
            val intensity=p.lights?.at(wx,wy) ?: 0
            val tx=mx+(p.left+i%p.area.cols-cx).toFloat()*u
            val ty=my+(p.top+i/p.area.cols-cy).toFloat()*u
            if(tile==0) {
                if(p.strata==null && wy>13) {
                    paint.color=0xc0161029.toInt()
                    c.drawRect(tx,ty,tx+u+1,ty+u+1,paint)
                }
                if(intensity>0 && wy>3) {
                    paint.color=gleams[intensity]
                    c.drawRect(tx,ty,tx+u+1,ty+u+1,paint)
                }
                continue
            }
            if(terrainSprites==null) {
                paint.color=colors[tile]
                c.drawRect(tx,ty,tx+u+1,ty+u+1,paint)
            }
            // Surface-visible ore and installed lamps can be shown by Genesis even
            // without the atlas's in-viewport lit-air witness. Restore their material
            // directly, without allocating a bitmap or weakening the actual-light mask.
            if(terrainSprites!=null && tile==Tile.LUMEN.ordinal &&
                !PrismaAtlas.isOreVisible(terrainCells,p.area.cols,p.area.rows,i%p.area.cols,i/p.area.cols,p.visibility)) {
                val col=i%p.area.cols; val row=i/p.area.cols
                var mask=0
                if(row==0 || terrainCells[i-p.area.cols]==tile) mask=mask or PrismaAtlas.NORTH
                if(col==p.area.cols-1 || terrainCells[i+1]==tile) mask=mask or PrismaAtlas.EAST
                if(row==p.area.rows-1 || terrainCells[i+p.area.cols]==tile) mask=mask or PrismaAtlas.SOUTH
                if(col==0 || terrainCells[i-1]==tile) mask=mask or PrismaAtlas.WEST
                spriteAtlas?.terrain(c,PrismaAtlas.terrainId(tile,mask,PrismaAtlas.variant(wx,wy,tile)),
                    tx.roundToInt().toFloat(),ty.roundToInt().toFloat(),
                    (tx+u).roundToInt().toFloat(),(ty+u).roundToInt().toFloat())
            }
            val cap=p.index.exposedTop(p.cells,i)
            if(terrainSprites==null) artwork.tileDetails(c,wx,wy,tile,tx,ty,u,cap)
            if(tile==Tile.MOSS.ordinal && visibleStrata!=null && u>=14f && cap) {
                val datum=visibleStrata.elevation(i%p.area.cols)
                val variant=SteppeSurface.variant(wx,wy,datum,true,true)
                val reed=FenSurface.reed(wx,wy,datum,true,true)
                if(reed>=0) {
                    val sway=WickReedSway.angleDegrees(p.clockTicks,t,wx,wy,reed,canAnimateField)
                    wickReeds.draw(c,reed,tx,ty,u,sway)
                }
                if(variant>=0) {
                    val sway=SteppeTuftSway.angleDegrees(p.clockTicks,t,wx,wy,variant,canAnimateField)
                    steppeTufts.draw(c,variant,tx,ty,u,sway)
                    if(steppeProbe!=null && wy==4) {
                        if(wx==131 && variant==1) steppeSeen=steppeSeen or 1
                        if(wx==138 && variant==0) steppeSeen=steppeSeen or 2
                    }
                }
            }
            val rainColumn=i%p.area.cols
            val rainRow=i/p.area.cols
            if(cap && cosmeticTier==CosmeticTier.FULL && !weatherMotionReduced &&
                p.rainWindow.raining(rainColumn) && p.index.rainReachesFromSky(rainColumn,rainRow)) {
                rainImpacts.draw(c,tx,ty,u,p.clockTicks,wx,wy)
            }
            if(intensity>0) {
                paint.color=gleams[intensity]
                c.drawRect(tx,ty,tx+u+1,ty+u+1,paint)
            }
        }
        if(steppeProbe!=null && steppeProbeOrigin!=null) {
            getLocationOnScreen(steppeProbeOrigin)
            steppeProbe.set(SteppeDrawProbe(cx,cy,u,mx,my,steppeProbeOrigin[0],steppeProbeOrigin[1],steppeSeen))
        }
        val rainStreaks=cosmeticTier.rainStreaks(weatherMotionReduced)
        if (p.rainWindow.any && rainStreaks>0) {
            paint.color=0x668cbbde
            val h=max(1,height); val w=max(1,width)
            val shift=(p.clockTicks%1800).toInt()
            repeat(rainStreaks) { i ->
                val rx=((i*109+shift*2)%w).toFloat()
                val ry=((i*173+shift*11)%h).toFloat()
                val tx=floor(cx+(rx-mx)/u).toInt()
                val ty=floor(cy+(ry-my)/u).toInt()
                val ex=rx-3*scale; val ey=ry+12*scale
                val ix=tx-p.left; val iy=ty-p.top
                val jx=floor(cx+(ex-mx)/u).toInt()-p.left
                val jy=floor(cy+(ey-my)/u).toInt()-p.top
                if(p.rainWindow.streakVisible(p.index,ix,iy,jx,jy)) c.drawLine(rx,ry,ex,ey,paint)
            }
        }
        // Retain natural crystal marks and draw fitted lamps only for installed tiles from the worker.
        val wetLampArt=cosmeticTier.wetLampAccent(weatherMotionReduced,u)
        for(vein in 0 until p.index.oreCount) {
            val i=p.index.oreIndex(vein)
            if(p.oreAppearance[i]==OreVisibility.HIDDEN) continue
            val tx=mx+(p.left+i%p.area.cols+.5-cx).toFloat()*u
            val ty=my+(p.top+i/p.area.cols+.5-cy).toFloat()*u
            if(p.oreAppearance[i]==OreVisibility.INSTALLED &&
                installedLamps.draw(c,tx,ty,u,wetLampArt && i in p.wetLampTiles)) continue
            c.save(); c.translate(tx,ty); c.scale(u,u)
            paint.color=0xffe4a3ff.toInt()
            form.rewind(); form.moveTo(0f,-.39f); form.lineTo(.22f,.01f); form.lineTo(-.10f,.34f); form.lineTo(-.24f,-.04f); form.close()
            c.drawPath(form,paint); c.restore()
        }
        val campAction=armedCamp
        val stepBusy=stepLease.blocksOrdinary(aimRise)
        val wispArmed=campAction==CampAction.WISP && !menuGate.open
        val wispProbe=if(BuildConfig.DEBUG) WispFrameProbe.current() else null
        var drawnWisps=0
        var litWisps=0
        for(w in p.wisps) {
            val wx=floor(w.x).toInt(); val wy=floor(w.y).toInt()
            val col=wx-p.left; val row=wy-p.top
            if(col !in 0 until p.area.cols || row !in 0 until p.area.rows ||
                p.cells[row*p.area.cols+col]!=Tile.AIR.ordinal) continue
            val leftTile=mx+(wx-cx).toFloat()*u
            val topTile=my+(wy-cy).toFloat()*u
            val rightTile=leftTile+u; val bottomTile=topTile+u
            if(rightTile<=0f || leftTile>=width || bottomTile<=0f || topTile>=height) continue
            val before=c.save()
            c.clipRect(leftTile,topTile,rightTile,bottomTile)
            val drew=wispPainter.draw(c,mx+(w.x-cx).toFloat()*u,my+(w.y-cy).toFloat()*u,u,w.settled)
            c.restoreToCount(before)
            if(wispProbe!=null && drew) {
                drawnWisps++
                if(w.settled && (p.lights?.at(wx,wy) ?: 0)>=CaveLight.WISP) litWisps++
            }
        }
        if(wispProbe!=null) wispProbe.set(DrawnWispFrame(p.clockTicks,p.lumen,
            wispArmed,p.wisps.size,drawnWisps,litWisps))
        p.landmark?.let { mark ->
            val lx=mx+(mark.x-cx).toFloat()*u
            val ly=my+(mark.y-cy).toFloat()*u
            if(lx >= -2*u && lx <= width+2*u && ly >= -u && ly <= height+u)
                landmarkPainter.draw(c,mark.kind,lx,ly,u)
        }
        for(moth in p.moths) {
            val x=mx+(moth.x-cx).toFloat()*u
            val y=my+(moth.y-cy).toFloat()*u
            if(x >= -u && x <= width+u && y >= -u && y <= height+u) {
                val wing=if (!canAnimateField) 0f else (((p.clockTicks % 16L).toDouble()+t+(moth.lanternX and 7))%16.0/16.0).toFloat()
                mothPainter.draw(c,x,y,.34f*u,wing,moth.behavior==MothBehavior.SHELTER)
            }
        }
        if(canAnimateField && atPlayerCamera()) p.miningChips?.let { burst ->
            val age=burst.ageAt(p.clockTicks,controlsGeneration,buildModeRevision) ?:return@let
            val column=burst.x-p.left
            val row=burst.y-p.top
            if(column in 0 until p.area.cols && row in 0 until p.area.rows &&
                p.cells[row*p.area.cols+column]==Tile.AIR.ordinal) {
                val limit=when(quality.tier) {
                    CosmeticTier.FULL->6
                    CosmeticTier.REDUCED->3
                    CosmeticTier.CRITICAL->0
                }
                if(limit>0) miningChipPainter.draw(c,mx+(burst.x-cx).toFloat()*u,
                    my+(burst.y-cy).toFloat()*u,u,burst.material,(age+t).toFloat(),limit,
                    burst.x*31 xor burst.y)
            }
        }
        val previewAmbient = genesisWorldPreview && canAnimateField && quality.tier==CosmeticTier.FULL
        for (animal in p.animals) {
            val animateAnimal=canAnimateField &&
                (animal.species==Species.MOSSKIPPER || animal.species==Species.GLASSBACK)
            val position=if(animateAnimal)
                p.animalMotion.visualX(animal,p.clockTicks,t) else animal.x.toDouble()
            val gait=if(animateAnimal)
                p.animalMotion.gait(animal,p.clockTicks,t).toFloat() else 0f
            val x=mx+(position+.5-cx).toFloat()*u
            val y=my+(animal.ground-cy).toFloat()*u
            if(x < -u || x > width+u || y < -u || y > height+u) continue
            val moving=position!=animal.x.toDouble() || gait!=0f
            if(animal.species==Species.MOSSKIPPER) {
                val left=if(position!=animal.x.toDouble()) position>animal.x else
                    animal.intent==Intent.FLEE && animal.x+.5<p.x
                val leaf=if (previewAmbient) PreviewCreatureAmbient.leafDegrees(animal,p.clockTicks,t.toFloat(),moving,true) else 0f
                mosskipperPainter.draw(c,x,y,u,left,gait,leaf)
            } else {
                val admitted=if(motionContextCurrent) p.warning else null
                val warned=GlassbackTelegraph.warningVisible(animal.intent==Intent.WARN,admitted,animal.id,p.clockTicks)
                val crest=GlassbackTelegraph.extension(admitted,animal.id,p.clockTicks,t,canAnimateField)
                val facingLeft=if(position!=animal.x.toDouble()) position>animal.x
                    else animal.intent==Intent.WARN && animal.x+.5>p.x
                val lift=if (previewAmbient && !warned)
                    PreviewCreatureAmbient.mantleLiftTiles(animal,p.clockTicks,t.toFloat(),moving,true) else 0f
                glassbackPainter.draw(c,x,y,u,warned,crest,gait,facingLeft,lift)
            }
        }
        if(p.x != p.x0) playerFacesLeft=p.x<p.x0
        p.bell?.let { trial ->
            val site=trial.site
            if(site!=null && trial.state in BELL_VISIBLE) {
                val x=mx+(site.x+.5-cx).toFloat()*u
                val y=my+(site.y+.50-cy).toFloat()*u
                if(x>=-2*u && x<=width+2*u && y>=-u && y<=height+u) {
                    if(trial.state==BellState.TELLS) {
                        for(direction in -1..1 step 2) {
                            for(step in 0..BellBelow.LANE_REACH) {
                                val wx=site.x+step*direction; val col=wx-p.left; val row=site.y-p.top
                                if(col !in 0 until p.area.cols || row !in 0 until p.area.rows ||
                                    p.cells[row*p.area.cols+col]!=Tile.AIR.ordinal) break
                                val ll=mx+(wx-cx).toFloat()*u
                                paint.color=if(trial.guardWindow) 0x55fce1a5 else 0x2cc8adff
                                c.drawRect(ll,y-u*.28f,ll+u,y+u*.28f,paint)
                            }
                        }
                    }
                    bellPainter.draw(c,x,y,u*.62f,trial.resonance,trial.guardWindow)
                }
            }
            val line=when(trial.state) {
                BellState.TELLS -> if(trial.guardWindow) "GUARD NOW" else "Watch the horizontal ring"
                BellState.BLOCKED -> "The stone broke the ring"
                BellState.DODGED -> "Ring dodged"
                BellState.STAGGERED -> "Resonance reflected"
                BellState.HIT -> "Focus lost"
                BellState.QUIET -> "The Bell Below is quiet"
                BellState.DORMANT -> "Lamp gone. The Bell sleeps."
                BellState.RETREATED -> "Trial ended"
                else -> ""
            }
            paint.color=0xfffae5ff.toInt(); paint.textSize=14*scale
            c.drawText("$line · Focus ${trial.focus}/3 · Ribs ${trial.resonance}/3",10*scale,123*scale,paint)
            if(BuildConfig.DEBUG && site!=null) {
                @Suppress("UNCHECKED_CAST")
                val output=getTag(R.id.vesper_bell_proof) as? AtomicReference<DrawnBell>
                if(output!=null) {
                    val tx=mx+(site.x+.5-cx).toFloat()*u; val ty=my+(site.y+.50-cy).toFloat()*u
                    if(tx in 0f..width.toFloat() && ty in 0f..height.toFloat())
                        output.set(DrawnBell(p.clockTicks,trial,tx,ty))
                }
            }
        }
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
            trailCampPainter.draw(c,x,y,u,daylight.toFloat(),cosmeticTier==CosmeticTier.FULL)
        }
        p.seamFace?.let { face ->
            val x=mx+(face.x-cx).toFloat()*u; val y=my+(face.y-cy).toFloat()*u
            if(x>=-u && x<=width+u && y>=-u && y<=height+u) {
                paint.style=Paint.Style.STROKE
                paint.strokeWidth=(u*.07f).coerceAtLeast(1f)
                paint.color=0xffa7d9e3.toInt()
                c.drawRoundRect(x+u*.16f,y+u*.16f,x+u*.84f,y+u*.84f,u*.09f,u*.09f,paint)
                paint.style=Paint.Style.FILL
            }
        }
        p.echo?.let { mark ->
            val x=mx+(mark.x+.5-cx).toFloat()*u
            val y=my+(mark.y+.5-cy).toFloat()*u
            if(x in -u..(width+u) && y in -u..(height+u)) {
                paint.color=0xffc4b8ff.toInt(); paint.style=Paint.Style.STROKE; paint.strokeWidth=2*scale
                c.drawCircle(x,y,u*.58f,paint); paint.style=Paint.Style.FILL
            }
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
            trailFlagPainter.draw(c,x,y,u,p.route?.mark==pin)
        }
        artwork.surveyorAnimation(p.clockTicks,p.x!=p.x0,!p.grounded,p.progress>0 && mode==Tile.AIR,
            animate=canAnimateField,flight=SurveyorAnimation.flightForContext(p.flight,motionContextCurrent),landingAge=p.landingAge)
        fun phase(before:Float,after:Float)=if(canAnimateField)
            (before+(after-before)*t).toFloat() else 0f
        val heldMode=mode
        val gear=if(heldMode!=p.guideMode) SurveyorGear.EMPTY else {
            val carried=when(heldMode) {
                Tile.EARTH->p.earth; Tile.MOSS->p.moss; Tile.STONE->p.stone; Tile.LUMEN->p.lumen
                else->0
            }
            SurveyorGear.read(heldMode,p.upgraded,carried)
        }
        artwork.surveyor(c,mx+(playerX-cx).toFloat()*u,my+(playerY-cy).toFloat()*u,u,playerFacesLeft,
            phase(p.strideBefore.swing,p.strideAfter.swing),phase(p.strideBefore.tuck,p.strideAfter.tuck),gear)
        // Foreground darkness follows real air/light propagation. Enclosed ore never
        // contributes a visible source through an opaque face. HUD stays above this pass.
        for(i in p.cells.indices) {
            val col=i%p.area.cols; val row=i/p.area.cols
            val wx=p.left+col; val wy=p.top+row
            val datum=p.strata?.elevation(col) ?: 10
            val depth=wy-datum
            if(depth<0) continue
            val exposed=p.cells[i]==0 || PrismaAtlas.hasAirNeighbor(p.cells,p.area.cols,p.area.rows,col,row)
            val level=if(!exposed) 0 else maxOf(p.lights?.at(wx,wy) ?: 0,
                p.lights?.at(wx-1,wy) ?: 0,p.lights?.at(wx+1,wy) ?: 0,
                p.lights?.at(wx,wy-1) ?: 0,p.lights?.at(wx,wy+1) ?: 0)
            val underground=(depth/7f).coerceIn(0f,1f)
            val shadow=((if(exposed) 210 else 228)*underground*(1-level/8f)).toInt().coerceIn(0,235)
            if(shadow>0) {
                val tx=mx+(wx-cx).toFloat()*u; val ty=my+(wy-cy).toFloat()*u
                paint.color=(shadow shl 24) or 0x0b0918
                c.drawRect(floor(tx.toDouble()).toFloat(),floor(ty.toDouble()).toFloat(),ceil((tx+u).toDouble()).toFloat(),ceil((ty+u).toDouble()).toFloat(),paint)
            }
        }
        p.target?.takeUnless { stepBusy || campAction!=null }?.let { d ->
            val x=mx+(d.x-cx).toFloat()*u
            val y=my+(d.y-cy).toFloat()*u
            paint.color=0xfff2c68b.toInt(); paint.style=Paint.Style.STROKE; paint.strokeWidth=2*scale
            c.drawRect(x+2,y+2,x+u-2,y+u-2,paint); paint.style=Paint.Style.FILL
            if(p.progress>0) c.drawRect(x+2,y+u-5*scale,x+2+(u-4)*p.progress,y+u-2*scale,paint)
        }
        val controls=resolvedControls()
        val drawMode=mode
        val heldVisible=p.heldBuild?.let { preview ->
            controlProfile.holdBuildAim && currentHoldScope(holdScope()) &&
                heldBuildWorker?.shows(preview,holdScope(),p.clockTicks)==true
        }==true
        val building=p.build?.takeIf {
            !menuGate.open && (if(p.heldBuild!=null) heldVisible else controls.aimActive) &&
                atPlayerCamera() && campAction==null && !stepBusy && it.material==drawMode && it.generation==controlsGeneration
        }
        val buildStock=when(drawMode) {
            Tile.EARTH->p.earth; Tile.MOSS->p.moss; Tile.STONE->p.stone; Tile.LUMEN->p.lumen; else->0
        }
        drawnHeldStamp=null
        building?.let {
            val x=mx+(it.cell.x-cx).toFloat()*u
            val y=my+(it.cell.y-cy).toFloat()*u
            buildTargetPainter.draw(c,x,y,u,it.status==PlacementStatus.READY)
            if(heldVisible && it.status==PlacementStatus.READY &&
                x+.5f*u>=0f && x+.5f*u<width && y+.5f*u>=0f && y+.5f*u<playTouchHeight(height,dockTop,scale))
                drawnHeldStamp=p.heldBuild
        }
        drawnStep=null
        lastStepHint=null
        lastStepScope=null
        var stepPaintSampleTick=p.clockTicks
        if(stepBusy && hasWindowFocus() && viewportPlaying && !menuGate.open && atPlayerCamera()) {
            val scope=stepScope()
            val armed=stepLease.forPreview()
            val original=p.step?.takeIf { it.scope==scope && it.arm===armed && controls.aimActive }
            val sampled=latest
            if(BuildConfig.DEBUG && sampled!=null) stepPaintSampleTick=sampled.clockTicks
            // On a slow terrain traversal the WorldLane may publish several ticks.
            // Actually draw the latest immutable preview only when its footprint,
            // terrain, pane and interpolated projection equal the already drawn scene.
            // Moving/recentered frames and different gestures use the original path.
            val current=sampled?.takeIf {
                original!=null && original.status==SwitchbackStatus.READY &&
                    it.clockTicks>=p.clockTicks && it.worldIncarnation===p.worldIncarnation &&
                    it.rasterEpoch==p.rasterEpoch && it.area==p.area &&
                    it.left==p.left && it.top==p.top &&
                    it.wildlifeViewport==p.wildlifeViewport && it.wildlifeMenu==p.wildlifeMenu &&
                    it.wildlifeLifecycle==p.wildlifeLifecycle && it.wildlifeLifecycle==wildlifeLifecycle &&
                    it.wildlifeViewport==scope.viewport && it.wildlifeMenu==scope.menu &&
                    it.area==area && it.look==p.look &&
                    p.x0==p.x && p.y0==p.y && it.x0==it.x && it.y0==it.y &&
                    it.x==p.x && it.y==p.y && it.stone==p.stone &&
                    !it.exhausted && it.step==original
            }
            val painted=current ?: p
            val step=current?.step ?: original
            val hint=when {
                p.exhausted -> "Too exhausted to build a step."
                armed==null -> "Switchback Step · release aim to use ordinary tools"
                step==null -> "Switchback Step · Aim left or right at the lower site"
                else -> {
                    val cell=step.footprint
                    val visible=stepPainter.draw(c,mx+(cell.x-cx).toFloat()*u,my+(cell.y-cy).toFloat()*u,
                        u,cell.direction,0f,0f,width.toFloat(),playTouchHeight(height,dockTop,scale).toFloat(),
                        step.status==SwitchbackStatus.READY)
                    if(visible && step.status==SwitchbackStatus.READY)
                        drawnStep=stepLease.drawn(step.arm,scope,painted.clockTicks,cell)
                    if(!visible) "Switchback Step · move so all three sites are visible"
                    else "Switchback Step · ${stepStatusText(step.status)}"
                }
            }
            lastStepScope=scope
            lastStepHint=hint
        }
        if(BuildConfig.DEBUG) {
            @Suppress("UNCHECKED_CAST")
            val proof=getTag(R.id.vesper_switchback_proof) as? AtomicReference<DrawnSwitchbackProof>
            proof?.set(DrawnSwitchbackProof(drawnStep?.tick ?: p.clockTicks,stepLease.forPreview()!=null,
                drawnStep?.footprint,p.stone,p.lastStepCommit?.footprint,p.lastStepCommit?.tick,
                p.clockTicks,stepPaintSampleTick,latest?.clockTicks ?: p.clockTicks))
        }
        val action=if(wispArmed) "Wisp armed · Aim and press Use"
        else if(drawMode==Tile.AIR) {
            if(p.upgraded) "Mossbound pick · Hold Use to mine" else "Aim at a block and hold Use"
        } else BuildTargetText.hint(drawMode,buildStock,building?.status)
        val holdHint=when {
            drawnHeldStamp!=null -> "Aim held · Use once"
            heldVisible && (building==null || building.status==PlacementStatus.OCCUPIED ||
                building.status==PlacementStatus.OUT_OF_REACH || building.status==PlacementStatus.BODY_OVERLAP) -> "Aim held · wait for clear target"
            p.heldBuild==null && !p.exhausted && controls.aimActive && building?.status==PlacementStatus.READY &&
                currentHoldScope(holdScope()) -> "Ready · hold Tool to keep aim"
            else -> null
        }
        val committed=p.committedBuild?.takeIf {
            p.saveNotice==null && canShowBuildCommit(it.edit) && p.clockTicks<it.expiresAt
        }
        lastBuildMode=drawMode
        lastWispArmed=wispArmed
        lastBuildGeneration=controlsGeneration
        lastBuildModeRevision=buildModeRevision
        lastBuildHint=if(stepBusy || menuGate.open || !atPlayerCamera() || (drawMode==Tile.AIR && !wispArmed)) null
            else if(wispArmed) action else committed?.label?.spoken ?: holdHint ?: action
        if(BuildConfig.DEBUG) {
            @Suppress("UNCHECKED_CAST")
            val probe=getTag(R.id.vesper_build_target_proof) as? AtomicReference<DrawnBuildPreview>
            if(probe!=null) probe.set(DrawnBuildPreview(drawMode,building?.cell?.x,building?.cell?.y,
                building?.status,p.clockTicks,buildStock,action,committed?.tick,
                committed?.let { it.receipt===PlacementResult.Placed },
                (committed?.receipt as? PlacementResult.Rejected)?.status,committed?.label?.visual))
        }
        drawnCampFootprint=null
        drawnCampHint=null
        val campHint=if(campPreviewAllowed()){
            val check=liveCampPreview(p,controls)
            if(p.exhausted) "Too exhausted to build a camp."
            else if(check==null) "Camp · aim at the left of two sites"
            else {
                val left=check.placement.left
                val shown=campFootprintPainter.draw(c,mx+(left.x-cx).toFloat()*u,
                    my+(left.y-cy).toFloat()*u,u,width.toFloat(),
                    playTouchHeight(height,dockTop,scale).toFloat(),check.placement.status==CampBuildStatus.READY)
                drawnCampFootprint=check
                val hint=if(shown) campPreviewText(check.placement.status) else "Camp · move so both sites fit"
                drawnCampHint=hint
                hint
            }
        } else null
        val warning=when {
            p.warning!=null -> GLASSBACK_WARNING_HUD
            p.exhausted -> "Exhausted. You can still move."
            p.reaction==EncounterEvent.STAGGER -> "Glassback staggered"
            p.reaction==EncounterEvent.DODGE -> "Strike dodged"
            p.reaction==EncounterEvent.COVERED -> "Cover stopped the strike"
            else -> null
        }
        val bearing=if(p.reach==null) null else if(p.reach.lightX < p.x) "Listening Reaches · lumen west"
            else "Listening Reaches · lumen east"
        val holdHelp=if(!heldVisible && p.heldBuild==null && controls.aimActive && !p.exhausted &&
            currentHoldScope(holdScope())) "Hold Tool to keep build aim" else null
        fieldStatus.draw(c,width,scale,if(p.biome==Biome.LANTERNFEN) "Lanternfen" else "Vitrial Steppe",
            p.weather==Weather.RAIN,p.resolve,p.saveNotice ?: lastStepHint ?: campHint ?: if(wispArmed) action
                else (if(drawMode==Tile.AIR) p.mineNotice ?: miningReceiptCaption(p) else null)
                    ?: committed?.label?.visual ?: holdHint ?: action,warning?:bearing?:holdHelp?:touchRoom.statusDetail(),
            p.warning!=null || p.exhausted)
        // Camp construction has a two-site worker verdict; other camp actions retain the old target.
        if(!stepBusy && !menuGate.open && campAction!=CampAction.BUILD && (campAction!=null || (drawMode==Tile.AIR && controls.mineRequested)))
            targeted(controls,playerX,playerY,true) { tx,ty ->
            val col=tx-p.left; val row=ty-p.top
            if(col in 0 until p.area.cols && row in 0 until p.area.rows) tileKinds[p.cells[row*p.area.cols+col]]
            else Tile.BEDROCK
        }?.let { target ->
            val left=mx+(target.x-cx).toFloat()*u
            val top=my+(target.y-cy).toFloat()*u
            val pad=u*.17f; val corner=u*.19f
            paint.color=0xff0e0b1a.toInt(); paint.strokeWidth=5*scale; paint.style=Paint.Style.STROKE
            form.rewind()
            for(dx in 0..1) for(dy in 0..1) {
                val x=left+if(dx==0) pad else u-pad; val y=top+if(dy==0) pad else u-pad
                val a=if(dx==0) corner else -corner; val b=if(dy==0) corner else -corner
                form.moveTo(x+a,y); form.lineTo(x,y); form.lineTo(x,y+b)
            }
            c.drawPath(form,paint)
            paint.strokeWidth=2*scale; paint.color=if(drawMode==Tile.AIR) 0xffa9e7ce.toInt() else 0xffffd787.toInt()
            c.drawPath(form,paint); paint.style=Paint.Style.FILL
        }
        if(hud.touchesReady) hud.draw(c,mobile) else {
            paint.textSize=13*scale; paint.color=0xffe4d9f2.toInt()
            c.drawText("Unfold or enlarge for thumb controls",10*scale,120*scale,paint)
        }
        if(BuildConfig.DEBUG) {
            @Suppress("UNCHECKED_CAST")
            val proof=getTag(R.id.vesper_prisma_proof) as? AtomicReference<DrawnPrisma>
            proof?.set(DrawnPrisma(p.clockTicks,p.x,p.y,p.moss,p.earth,p.stone,p.lumen,p.grounded,
                terrainSprites?.bitmapDraws ?: 0,terrainSprites?.cachedBytes ?: 0L,p.rasterEpoch,p.progress,
                p.guideMode==Tile.AIR,armedCamp!=null || stepLease.isEngaged(),
                if(proof is PrismaCanvasProof && proof.captureArmed && active && isAttachedToWindow && isShown && hasWindowFocus()) {
                    // Capture the exact immutable frame drawn above, not the advancing worker's latest frame.
                    { DrawnCanvasRaster(p.left,p.top,p.area.cols,p.area.rows,p.cells.copyOf(),p.oreAppearance.copyOf()) }
                } else null))
        }
        renderedInputProof?.let { s ->
            s[0]=p.area.unit.toDouble(); s[1]=p.look.x.toDouble(); s[2]=p.look.y.toDouble()
            s[3]=p.area.cols.toDouble(); s[4]=p.clockTicks.toDouble(); s[5]=p.x
            s[6]=controls.moveAxis; s[7]=if(controls.aimActive) 1.0 else 0.0
            s[8]=if(controls.mineRequested) 1.0 else 0.0
            if(tag!==s) tag=s
        }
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
        if(menuGate.open || !viewportPlaying) return false
        val prior=mobile
        if(BuildConfig.DEBUG && (event.actionMasked==MotionEvent.ACTION_POINTER_UP || event.actionMasked==MotionEvent.ACTION_CANCEL))
            android.util.Log.i("VesperInputProof","dispatch " + event.actionMasked + " pointers=" + event.pointerCount +
                " generation=" + controlsGeneration)
        val used=hud.handle(event)
        mobile=hud.intent
        if(event.actionMasked==MotionEvent.ACTION_CANCEL) {
            clearSwitchback()
            newBuildAim()
        } else if(mobile.aimActive && !prior.aimActive) newBuildAim()
        if(prior.aimActive!=mobile.aimActive || (prior.moveAxis!=0.0)!=(mobile.moveAxis!=0.0)) {
            updateSpokenControls()
        }
        invalidate()
        return used
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}
