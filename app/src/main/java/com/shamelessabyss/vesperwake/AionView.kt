// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Context
import android.os.SystemClock
import android.widget.*
import com.shamelessabyss.vesperwake.core.CosmeticTier
import org.json.JSONObject

/** The world lane owns JNI. Renderer reads one immutable envelope per frame.
 * No world records, asset switches, control timing or additional worker. */
internal class AionView(context:Context) {
    private val prefs=context.getSharedPreferences("aion_scenery",0)
    private val host=context.getSystemService(ActivityManager::class.java)
    private val info=ActivityManager.MemoryInfo()
    @Volatile private var choices=read()
    @Volatile private var memory=127
    @Volatile private var sampledAt=-1L
    @Volatile private var stopUntil=0L
    @Volatile private var extent=0
    @Volatile var live=Scenery()
        private set
    private val output=IntArray(28)
    private var prior=-1L
    private var priorSid=0L
    private var lastChoice:Choices?=null
    private var priorWord=-1
    private var dimensions=0

    private fun read()=Choices(prefs.getInt("profile",2).coerceIn(0,3),
        prefs.getInt("weather",2).coerceIn(0,3),prefs.getInt("sky",2).coerceIn(0,3),
        prefs.getInt("chips",2).coerceIn(0,3),prefs.getBoolean("lamps",true))

    /** Android's low-memory threshold as a share of available RAM. This is
     * a pressure signal, never an estimate of our own heap or GPU usage. */
    fun poll() {
        memory=runCatching {
            checkNotNull(host).getMemoryInfo(info)
            when {
                info.lowMemory -> 100
                info.threshold<=0 || info.availMem<=0 -> 127
                else -> ((info.threshold.toDouble()/info.availMem)*100).toInt().coerceIn(0,100)
            }
        }.getOrDefault(127)
        sampledAt=SystemClock.uptimeMillis()
    }
    fun pressure(){ stopUntil=SystemClock.uptimeMillis()+30_000 }
    fun resize(w:Int,h:Int) {
        if(w in 1..32767 && h in 1..32767)extent=(1 shl 30) or (w shl 15) or h
    }
    fun pause(rt:EidolithNativeRuntime?,sid:Long) {
        if(rt!=null && sid>0)rt.waterRoad(sid,0,0,TAG,output)
        priorSid=0
        dimensions=0
        live=Scenery()
    }
    fun update(rt:EidolithNativeRuntime?,sid:Long,tick:Long,hz:Int,heat:Int?) {
        if(rt==null || sid<=0)return
        val c=choices
        val now=SystemClock.uptimeMillis()
        val stale=sampledAt<0 || now-sampledAt !in 0L..2400L
        val mem=when { now<stopUntil -> 100; stale -> 127; else -> memory }
        val word=word(c.profile,if(stale)null else heat,mem,hz)
        val size=extent
        if(priorSid==sid && lastChoice==c && priorWord==word && dimensions==size && tick-prior in 0L..5L)return
        lastChoice=c
        if(rt.waterRoad(sid,word,0,TAG,output)!=0 || !valid(output)) {
            live=Scenery()
            priorSid=0
            return
        }
        val value=c.limit(output)
        if(live!=value)live=value
        if(size!=0 && (size!=dimensions || priorSid!=sid)) {
            if(rt.waterRoad(sid,size,0,TAG,output)==0 && valid(output))dimensions=size
        }
        prior=tick
        priorWord=word
        priorSid=sid
    }
    fun details(rt:EidolithNativeRuntime?,sid:Long):IntArray?=IntArray(28).takeIf {
        sid>0 && rt?.waterRoad(sid,1,0,TAG,it)==0 && valid(it)
    }

    data class Scenery(val rain:Int=16,val stars:Int=36,val chips:Int=2,
                       val lamps:Boolean=false,val surveyEvery:Int=0) {
        fun survey(tick:Long)=surveyEvery>0 && tick%surveyEvery==0L
        fun drops(tier:CosmeticTier,reduced:Boolean)=when {
            reduced -> 0
            tier==CosmeticTier.FULL -> rain
            else -> minOf(tier.rain,rain)
        }
    }

    data class Choices(val profile:Int,val weather:Int,val sky:Int,val chips:Int,val lamps:Boolean) {
        val preset:Int get()=if(weather==sky && chips==sky && lamps==(sky>=1))sky else 4
        fun limit(d:IntArray):Scenery {
            val tier=d[6]
            val cadence=when {d[5]==0 -> 0;d[5]==1 -> 2;else -> 1}
            return Scenery(drops[minOf(tier,weather)],stars[minOf(tier,sky)],
                flecks[minOf(tier,chips)],lamps && d[7]==1 && tier>0,cadence)
        }
    }

    fun settings(activity:Activity):AlertDialog {
        var pick=choices
        val column=LinearLayout(activity).apply {orientation=LinearLayout.VERTICAL}
        val pad=(12*activity.resources.displayMetrics.density).toInt()
        fun label(value:String,heading:Boolean=false)=TextView(activity).apply {
            text=value
            textSize=if(heading)17f else 14f
            if(heading)FieldworkSkin.recipeHeading(this) else FieldworkSkin.recipeBody(this)
            setPadding(pad,pad,pad,pad/2)
            column.addView(this)
        }
        label("Aegis  ·  Power and scenery",true)
        val help=label("")
        val refresh=mutableListOf<()->Unit>()
        fun group(names:List<String>,current:()->Int,choose:(Int)->Unit) {
            val across=if(activity.resources.configuration.screenWidthDp<365 ||
                activity.resources.configuration.fontScale>1.35f)1 else 2
            names.indices.chunked(across).forEach { cells ->
                val row=LinearLayout(activity)
                column.addView(row)
                cells.forEach { i ->
                    val b=Button(activity).apply {
                        isAllCaps=false
                        setSingleLine(false)
                        textSize=15f
                        minimumWidth=0
                        minWidth=0
                        setOnClickListener { choose(i);refresh.forEach { f->f() } }
                    }
                    row.addView(b,LinearLayout.LayoutParams(0,-2,1f))
                    refresh.add {
                        val chosen=i==current()
                        b.text=if(chosen)"✦  "+names[i] else names[i]
                        b.isSelected=chosen
                        FieldworkSkin.craftButton(b,chosen)
                    }
                }
            }
        }
        group(profiles,{pick.profile}) { pick=pick.copy(profile=it) }
        label("Scenery",true)
        val custom=label("")
        group(presets.take(4),{pick.preset}) {pick=pick.copy(weather=it,sky=it,chips=it,lamps=it>=1)}
        label("Customize  ·  Tap to change",true)
        fun adjust(name:String,value:()->String,cycle:()->Unit) {
            val button=Button(activity).apply {
                isAllCaps=false
                setSingleLine(false)
                FieldworkSkin.craftButton(this)
                setOnClickListener { cycle(); refresh.forEach { it() } }
            }
            refresh.add { button.text=name+"  ·  "+value() }
            column.addView(button,LinearLayout.LayoutParams(-1,-2))
        }
        adjust("Rain",{presets[pick.weather]}){pick=pick.copy(weather=(pick.weather+1)%4)}
        adjust("Starlight",{presets[pick.sky]}){pick=pick.copy(sky=(pick.sky+1)%4)}
        adjust("Mining sparks",{presets[pick.chips]}){pick=pick.copy(chips=(pick.chips+1)%4)}
        adjust("Wet lamp glow",{if(pick.lamps)"On" else "Off"}){pick=pick.copy(lamps=!pick.lamps)}
        label("Reduce motion and Android heat limits take priority. Combat, movement and world time stay the same. See Pack › Field report for active limits.")
        refresh.add {
            help.text=guides[pick.profile]
            custom.text=presets[pick.preset]+" requested  ·  "+presets[pick.profile]+" ceiling"
        }
        refresh.forEach { it() }
        val scroll=ScrollView(activity).apply {
            setPadding(pad,0,pad,0)
            background=VesperSurface(activity,VesperSurface.Kind.PAGE)
            addView(column)
        }
        return FieldworkSkin.builder(activity).setTitle("Graphics & performance").setView(scroll)
            .setNegativeButton("Cancel",null)
            .setNeutralButton("Defaults"){_,_->save(Choices(2,2,2,2,true))}
            .setPositiveButton("Apply"){_,_->save(pick)}.create()
    }
    private fun save(c:Choices) {
        prefs.edit().putInt("profile",c.profile).putInt("weather",c.weather)
            .putInt("sky",c.sky).putInt("chips",c.chips).putBoolean("lamps",c.lamps).apply()
        choices=c
    }

    companion object {
        const val TAG=0x41494f31
        val profiles=listOf("Efficiency","Balanced","Performance","Overdrive")
        val presets=listOf("Low","Medium","High","Intense","Custom")
        private val guides=listOf("Fewer stars and sparks. Terrain scouts rest between surveys.",
            "Moderate detail with room for optional terrain surveys.",
            "Full trail detail and the familiar weather density.",
            "Allows the densest sky and rain. Can use more power.")
        private val drops=intArrayOf(10,26,48,76)
        private val stars=intArrayOf(24,48,72,85)
        private val flecks=intArrayOf(1,2,4,6)
        private val reason=listOf("Clear","Missing readings","Late readings","Heat","Memory pressure",
            "Protecting the device","Battery","Frame budget","Cooling down","Paused","Worker limit","New display")
        fun word(profile:Int,thermal:Int?,memory:Int,hz:Int)=(1 shl 28) or profile or
            ((thermal?.takeIf { it in 0..6 } ?: 7) shl 2) or (memory shl 5) or (hz.coerceIn(1,240) shl 12)
        fun valid(d:IntArray)=d.size==28 && d[0]==TAG && d[1]==255 && d[2] in 0..3 &&
            d[3] in 0..5 && d[4] in reason.indices && d[5] in 0..4 && d[6] in 0..3 &&
            d[7] in 0..1 && d[12] in 0..64 && d[13]>=0 && d[14]>=d[13] && d[15]>=d[14]
        fun describe(d:IntArray):String=buildString {
            append("Aegis  ·  "+profiles[d[2]]+"\n"+reason[d[4]]+"  ·  "+presets[d[6]]+" ceiling")
            append(if(d[5]==0)"\nTerrain surveys resting" else "\nTerrain surveys allowed")
            if(d[12]>0)append("\nOracle  ·  "+d[12]+" sampled steps\nMedian "+d[13]+" µs  ·  p95 "+d[14]+" µs")
            if(d[19]!=0 || d[20]+d[21]!=0)
                append("\nGrove regions "+d[19]+"  ·  Waiting "+d[20]+"\nTracked trees "+d[21]+"  ·  Tall "+d[22])
            if(d[23]>=0)append("\nLast save encoding  "+d[23]+" µs")
            if(d[24]>=0)append("\nLast world decoding  "+d[24]+" µs")
        }
        fun export(d:IntArray)=JSONObject().put("profile",profiles[d[2]]).put("pressure",d[3])
            .put("reason",reason[d[4]]).put("prefetch_rings_ceiling",d[5]).put("lumen_ceiling",d[6])
            .put("step_samples",d[12]).put("step_median_us",d[13]).put("step_p95_us",d[14])
            .put("step_worst_us",d[15]).put("budget_changes",d[16])
            .put("grove_regions",d[19]).put("pending_roots",d[20])
            .put("tracked_standing",d[21]).put("tall",d[22])
            .put("last_encode_us",d[23].takeIf { it>=0 }).put("last_decode_us",d[24].takeIf { it>=0 })
    }
}
