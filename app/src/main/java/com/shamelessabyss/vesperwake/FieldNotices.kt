// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.os.SystemClock
import android.view.View
import android.view.accessibility.AccessibilityManager
import com.shamelessabyss.vesperwake.core.JournalPage
import com.shamelessabyss.vesperwake.core.Tile
import com.shamelessabyss.vesperwake.core.NightBox
import com.shamelessabyss.vesperwake.core.NightLayout
import java.io.DataInputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

internal class DrawnFieldNotice(val label:FieldLabel,val box:NightBox)

/** Decoration on NightDeck. No extra view, pointer capture, poll, JNI or world writes.
 * All methods except worldId run on the presentation thread. */
internal class FieldNotices(private val host:View) {
    enum class Event { SHELTER, RECIPE, FULL, PICK }

    companion object {
        /** Called once on the world lane, after the native loader accepts these bytes.
         * The UUID is never inferred from a selected slot, world name or seed. */
        fun worldId(bytes:ByteArray?):UUID? {
            if(bytes==null)return null
            return runCatching {
                val header=DataInputStream(bytes.inputStream(0,minOf(34,bytes.size)))
                val parts=HeroIdentity.binding(header)?.split('/') ?: return null
                if(parts.size==5 && parts[0]=="continental")UUID.fromString(parts[2]) else null
            }.getOrNull()
        }
    }

    private val store=host.context.getSharedPreferences("field_notices_v1",0)
    private val reader=host.context.getSystemService(AccessibilityManager::class.java)
    private val log=FieldNoticesLog()
    private val ink=FieldNoticesArt()
    val space=FieldNoticeSpace()
    private var duration=2600
    private var opacity=100
    private var previousNote:SeamNote?=null
    private var queued=false
    private var speech=false
    private val persist=Runnable { flush() }
    private var fadeAt=-1L
    private val fade=Runnable {
        fadeAt=-1L
        host.invalidate()
    }
    private val speak=Runnable {
        speech=false
        log.visible?.let {
            if(host.isShown && host.hasWindowFocus())host.announceForAccessibility(it.text)
        }
    }

    fun style(durationMs:Int,opacity:Int) {
        duration=if(durationMs<=0)0 else durationMs.coerceIn(1200,8000)
        this.opacity=opacity.coerceIn(0,100)
        host.invalidate()
    }

    fun present(world:UUID?,seed:Long,road:WaterRoad?,tick:Long,
                earth:Int,moss:Int,lumen:Int,stone:Int,seam:SeamNote?,
                catchUntil:Long,shownCatch:Boolean) {
        val prior=log.visible
        val painted=log.label
        if(space.publish() && painted!=null && opacity>0 &&
            SystemClock.uptimeMillis()-painted.time<duration)host.invalidate()
        val p=road?.scenery?.p
        if(road==null || road.session<=0 || tick<0L ||
            road.expedition && (p==null || p.size!=28 || p[0]!=RootsPanel.QUERY)) {
            log.suspendReading()
            if(painted!=null)host.invalidate()
            if(prior!=null)changed(prior)
            return
        }
        if(!log.matches(world,seed,road.session,tick)) {
            flush()
            previousNote=null
            val saved=world?.let { runCatching { store.getString(it.toString(),null) }.getOrNull() }
            log.bind(world,seed,road.session,tick,saved)
        }
        // RRT1 shares the same header on each live tab. Copy its numbers only.
        val values=p?.takeIf { road.expedition }
        val coins=if(values==null)0L else
            (values[12].toLong() shl 32) or (values[11].toLong() and 0xffffffffL)
        val signal=seam?.takeUnless { it===previousNote }
        previousNote=seam
        log.read(tick,SystemClock.uptimeMillis(),values?.get(7) ?: 100,earth,moss,lumen,stone,
            values?.get(8) ?: 0,coins,road.duel || road.fighting,signal,catchUntil,shownCatch)
        if(painted!==log.label && prior===log.visible)host.invalidate()
        if(prior!==log.visible || log.dirty && !queued)changed(prior)
    }

    // Optional non-inventory confirmations, posted only for an accepted action.
    fun event(value:Event,sid:Long) {
        val prior=log.visible
        log.event(FieldItem.valueOf(value.name),sid,SystemClock.uptimeMillis())
        if(prior!==log.visible || log.dirty && !queued)changed(prior)
    }

    private fun changed(prior:FieldNoticesLog.Line?) {
        if(log.dirty && !queued) {
            queued=true
            host.postDelayed(persist,1800)
        }
        if(prior===log.visible)return
        host.removeCallbacks(fade)
        fadeAt=-1L
        host.invalidate()
        if(log.visible==null) {
            host.removeCallbacks(speak)
            speech=false
        } else if(!speech && reader?.isEnabled==true) {
            // Announce the combined quantity once for a burst of acquisitions.
            speech=true
            host.postDelayed(speak,550)
        }
    }

    fun select(tile:Tile) {
        val before=log.label
        log.select(tile,SystemClock.uptimeMillis())
        if(log.label!==before)host.invalidate()
    }

    fun clearChoice() {
        if(log.label is ToolLabel) {
            log.clearChoice()
            host.invalidate()
        }
    }

    fun flush() {
        host.removeCallbacks(persist)
        queued=false
        if(log.dirty) {
            log.key?.let { store.edit().putString(it.toString(),log.encode()).apply() }
            log.markSaved()
        }
    }

    fun history():List<String> = log.history()
    fun journal()=JournalPage("Field notices",history().joinToString("\n").ifEmpty {
        "New finds and completed work will appear here."
    }, log.workshop()+"Newest first. Rapid pickups are grouped. "+if(log.key==null)
        "These notes last for this visit." else "The last ${FieldNoticesLog.LIMIT} notes stay on this device.")

    // River attaches a read-only witness for the three live Understory frames.
    var drawWitness:AtomicReference<DrawnFieldNotice>?=null

    // River only. Pair the submitted caption with the actual notice selected
    // for this presentation. No extra draws, timers or inventory reads.
    var bankWitness:((Long,Int,String?,Int,FieldLabel?)->Unit)?=null
    fun witnessBank(tick:Long,stage:Int,caption:String?,glyphs:Int) {
        bankWitness?.invoke(tick,stage,caption,glyphs,log.label)
    }

    fun draw(canvas:Canvas,layout:NightLayout) {
        val line=log.label ?: return
        if(duration==0 || opacity==0)return
        val age=SystemClock.uptimeMillis()-line.time
        if(age<0 || age>=duration)return
        val motion=ValueAnimator.areAnimatorsEnabled()
        val tail=if(motion)360 else 0
        val alpha=if(motion)minOf(1f,(duration-age)/360f) else 1f
        val box=ink.draw(canvas,layout,line,host.resources.displayMetrics.density,
            host.resources.configuration.fontScale,alpha*opacity*.01f,
            if(motion)(1f-age/180f).coerceIn(0f,1f) else 0f,space)
        if(box!=null)drawWitness?.set(DrawnFieldNotice(line,box))
        if(motion && (age<180 || age>=duration-tail))host.postInvalidateOnAnimation()
        else if(fadeAt!=line.time+duration-tail) {
            fadeAt=line.time+duration-tail
            host.removeCallbacks(fade)
            host.postDelayed(fade,duration-tail-age)
        }
    }
}
