// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.content.SharedPreferences
import com.shamelessabyss.vesperwake.core.ControlProfile
import java.util.concurrent.atomic.AtomicInteger

/** IDs address Aurelia's established targeting and movable HUD slots. Neither
 * the controls editor nor a preset owns the user's aim or layout records. */
internal enum class ControlRole(val slot:Int,val title:String,val glyph:String,val tip:String) {
    EXPLORE(0,"Exploration","Survey","Floating grips, smooth travel and camera peek"),
    FIGHT(1,"Combat","Hunt blade","Fixed grips, fast aim and repeat attacks"),
    BUILD(2,"Building","Craft","Fine aim, manual mining and a raised cursor");

    // Start from the draft so handedness, accessibility and both sets of stick
    // positions survive trying a role. Only Recall opts into these changes.
    fun starter(p:ControlProfile):ControlProfile=when(this) {
        EXPLORE -> p.copy(fixed=false,followThumb=true,smoothMovement=true,cameraPeek=true,
            sensitivity=100,aimSensitivity=100,holdBuildAim=false,offsetCursor=false)
        FIGHT -> p.copy(fixed=true,dragAnywhere=true,smoothMovement=false,autoSwing=true,
            deadZonePercent=10,aimSensitivity=125,autoMine=false,holdBuildAim=false,offsetCursor=false)
        BUILD -> p.copy(fixed=true,dragAnywhere=false,aimSensitivity=75,autoMine=false,
            autoSwing=false,holdBuildAim=true,offsetCursor=true)
    }
}

internal data class ControlSnapshot(val profile:ControlProfile,val zoom:Int,val scale:Int,val lower:Boolean)

/** Draft lifetime is exactly one controls dialog. The normal Apply path is
 * the only writer. Cancel, dismissal and Defaults never flush staged saves.
 * The other display's grip positions are retained when recalling a snapshot. */
internal class ControlPresets(context:Context,private val pane:String) {
    init { require(pane=="cover" || pane=="wide") }
    private val hud=context.getSharedPreferences("night_hud",Context.MODE_PRIVATE)
    private val slots=ControlRole.entries.associateWith {
        context.getSharedPreferences("vesper_controls_${pane}_${it.slot}_v1",Context.MODE_PRIVATE)
    }
    private val pending=mutableMapOf<ControlRole,ControlSnapshot>()
    val original=hud.getInt("current_$pane",0).coerceIn(0,4)
    var activated:ControlRole?=null
        private set
    fun exists(role:ControlRole)=role in pending || slots.getValue(role).all.isNotEmpty()
    fun queued(role:ControlRole)=role in pending
    fun saved(role:ControlRole):ControlSnapshot? {
        pending[role]?.let { return it }
        val file=slots.getValue(role)
        val fields=file.all
        if(fields["version"]!=1)return null
        val zoom=(fields["zoom"] as? Int)?.takeIf { it in 78..160 } ?: return null
        val scale=(fields["scale"] as? Int)?.takeIf { it in 100..135 } ?: return null
        val lower=fields["lower"] as? Boolean ?: return null
        return ControlSnapshot(ControlStore(file).preset() ?: return null,zoom,scale,lower)
    }

    fun stage(role:ControlRole,draft:ControlSnapshot,replace:Boolean):Boolean {
        if(exists(role) && !replace)return false
        if(draft.zoom !in 78..160 || draft.scale !in 100..135)return false
        pending[role]=draft.copy(profile=draft.profile.normalized())
        activated=role
        return true
    }

    fun recall(role:ControlRole,draft:ControlSnapshot):ControlSnapshot? {
        val value=saved(role) ?: if(exists(role))return null
            else draft.copy(profile=role.starter(draft.profile))
        val p=draft.profile
        val loaded=value.profile
        val merged=if(pane=="wide") loaded.copy(activationStart=p.activationStart,activationWidth=p.activationWidth,
            wideStart=loaded.top(true),wideWidth=loaded.side(true))
        else loaded.copy(wideStart=p.wideStart,wideWidth=p.wideWidth)
        activated=role
        return value.copy(profile=merged)
    }

    fun apply(edit:SharedPreferences.Editor) {
        for((role,draft) in pending) {
            ControlStore(slots.getValue(role)).prepare(draft.profile)
                .putInt("version",1).putInt("zoom",draft.zoom)
                .putInt("scale",draft.scale).putBoolean("lower",draft.lower).apply()
        }
        pending.clear()
        val chosen=activated
        if(chosen!=null)edit.putInt("current_$pane",chosen.slot)
        edit.apply()
        if(chosen!=null)generation.incrementAndGet()
    }

    companion object {
        // A pane can be measured again after Apply without changing size.
        // Avoid reading preferences in the steady-state measurement path.
        private val generation=AtomicInteger()
        val revision get()=generation.get()
    }
}
