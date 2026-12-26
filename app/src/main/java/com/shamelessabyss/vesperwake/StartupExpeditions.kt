package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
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

    fun show(newWorld:Boolean=false, resumeOriginal:Boolean=false) {
        if(current!=null)return
        val directory=SlotDirectory(activity.filesDir.toPath())
        ExpeditionLibrary(activity,directory,null,::show,{ it===current && current?.isShowing==true &&
            !activity.isDestroyed && !activity.isFinishing },{ row ->
            if(row.state==SlotState.VACANT && row.slot!=WorldSlot.LEGACY)askForSeed(directory,row.slot)
            else {
                close()
                open(row.slot)
            }
        }).show(newWorld,resumeOriginal)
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
        val saving = progress?.dialog ?: FieldworkSkin.builder(activity).setTitle("Creating ${slot.displayName}")
            .setMessage("Verifying a new save in this empty slot…").setCancelable(false).create()
        show(saving)
        WorldLane.worker.execute {
            val made = runCatching { plan.commit(activity,directory,slot,progress?.permit ?: CreationPermit()) { stage ->
                if(progress!=null)main.post { if(owns(saving))progress.showStep(stage) }
            } }.getOrNull()
            main.post {
                if (!owns(saving)) return@post
                if(progress?.permit?.cancelled==true) {
                    close()
                    show()
                    return@post
                }
                val success = made?.status == WorldCreationStatus.CREATED
                val result = FieldworkSkin.builder(activity)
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
