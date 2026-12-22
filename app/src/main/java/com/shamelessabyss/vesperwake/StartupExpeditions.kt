package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.widget.ArrayAdapter
import com.shamelessabyss.vesperwake.core.SlotDirectory
import com.shamelessabyss.vesperwake.core.SlotState
import com.shamelessabyss.vesperwake.core.WorldCreationStatus
import com.shamelessabyss.vesperwake.core.WorldSlot

/** Title-screen choices reuse existing slot semantics; opening a list never starts a Field. */
internal class StartupExpeditions(
    private val activity: Activity,
    private val open: (WorldSlot) -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private var current: AlertDialog? = null

    private data class Row(val slot: WorldSlot, val state: SlotState?, val seed: Long?, val terrain: String, val displayName:String) {
        val enabled get() = state == SlotState.READY || state == SlotState.VACANT
        val text: String get() = "$displayName$terrain · " + when (state) {
            SlotState.READY -> "seed $seed"
            SlotState.VACANT -> if (slot == WorldSlot.LEGACY) "start Classic world" else "empty · create world"
            SlotState.READ_ONLY -> "read-only · kept"
            SlotState.DAMAGED -> "damaged · kept"
            SlotState.INTERRUPTED -> "interrupted · kept"
            null -> "unable to read · kept"
        }
    }

    fun show(newWorld:Boolean=false, resumeOriginal:Boolean=false) {
        if (current != null) return
        val waiting = AlertDialog.Builder(activity,R.style.VesperFieldworkDialog).setTitle("Choose expedition")
            .setMessage("Checking local world saves…").setNegativeButton("Cancel", null).create()
        show(waiting)
        val directory = SlotDirectory(activity.filesDir.toPath())
        WorldLane.worker.execute {
            val rows = WorldSlot.entries.map { slot ->
                val existing = runCatching { directory.open(slot) }.getOrNull()
                Row(slot,existing?.state,existing?.seed,existing?.let { it.terrainLabel()+it.discoveryLabel() }.orEmpty(),
                    if(existing?.state==SlotState.READY)HeroWardrobe(activity).displayName(slot) else slot.displayName)
            }
            main.post {
                if (!owns(waiting)) return@post
                if(resumeOriginal && rows.first().state==SlotState.READY) {
                    close()
                    open(WorldSlot.LEGACY)
                    return@post
                }
                if(newWorld || (resumeOriginal && rows.all { it.state==SlotState.VACANT })) {
                    val empty=rows.firstOrNull { it.slot!=WorldSlot.LEGACY && it.state==SlotState.VACANT }
                    if(empty!=null) {
                        askForSeed(directory,empty.slot)
                        return@post
                    }
                }
                val list = object : ArrayAdapter<String>(activity, android.R.layout.simple_list_item_1,
                    rows.map { it.text }) {
                    override fun getView(position:Int, convertView:android.view.View?, parent:android.view.ViewGroup):android.view.View {
                        val view=super.getView(position,convertView,parent) as android.widget.TextView
                        FieldworkSkin.listRow(view,isEnabled(position))
                        view.setCompoundDrawablesRelative(MenuSeal(1).apply {
                            val side=(24*activity.resources.displayMetrics.density).toInt()
                            setBounds(0,0,side,side)
                        },null,null,null)
                        return view
                    }
                    override fun areAllItemsEnabled() = false
                    override fun isEnabled(position: Int) = rows.getOrNull(position)?.enabled == true
                }
                show(AlertDialog.Builder(activity,R.style.VesperFieldworkDialog).setTitle(if(newWorld) "No empty slots" else "Choose expedition")
                    .setAdapter(list) { origin, index ->
                        if (current !== origin || !list.isEnabled(index)) return@setAdapter
                        val row = rows[index]
                        if (row.state == SlotState.VACANT && row.slot != WorldSlot.LEGACY)
                            askForSeed(directory, row.slot)
                        else {
                            close()
                            open(row.slot)
                        }
                    }.setNegativeButton("Cancel", null).create())
            }
        }
    }

    fun close() {
        val dialog = current
        current = null
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
    }

    private fun askForSeed(directory: SlotDirectory, slot: WorldSlot) {
        planExpedition(activity,slot,::show,{ it===current && current?.isShowing==true &&
            !activity.isDestroyed && !activity.isFinishing }) { create(directory,slot,it) }
    }

    private fun create(directory: SlotDirectory, slot: WorldSlot, plan: ExpeditionPlan) {
        val progress=if(plan.continentalSize!=null)CreationProgress(activity,slot,plan) else null
        val saving = progress?.dialog ?: AlertDialog.Builder(activity,R.style.VesperFieldworkDialog).setTitle("Creating ${slot.displayName}")
            .setMessage("Verifying a new save in this empty slot…").setCancelable(false).create()
        show(saving)
        WorldLane.worker.execute {
            val made = runCatching { plan.commit(activity,directory,slot) { stage ->
                if(progress!=null)main.post { if(owns(saving))progress.showStep(stage) }
            } }.getOrNull()
            main.post {
                if (!owns(saving)) return@post
                val success = made?.status == WorldCreationStatus.CREATED
                val result = AlertDialog.Builder(activity,R.style.VesperFieldworkDialog)
                    .setTitle(if (success) "${slot.displayName} is ready" else "Couldn’t create expedition")
                    .setMessage(if (success) "Seed ${plan.seed}${made?.opening?.terrainLabel()}. Other worlds are unchanged."
                        else "The save could not be confirmed. Existing worlds were not replaced.")
                    .setNegativeButton("Close", null)
                if (success) result.setPositiveButton("Enter expedition") { origin, _ ->
                    if (current === origin) {
                        close()
                        open(slot)
                    }
                }
                show(result.create())
            }
        }
    }

    private fun show(dialog: AlertDialog) {
        close()
        if (activity.isDestroyed || activity.isFinishing) return
        current = dialog
        dialog.setOnDismissListener { if (current === dialog) current = null }
        dialog.show()
        FieldworkSkin.decorateShown(dialog, styleList = true)
    }

    private fun owns(dialog: AlertDialog) =
        current === dialog && dialog.isShowing && !activity.isDestroyed && !activity.isFinishing
}
