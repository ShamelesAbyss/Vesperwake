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
    private val battery=context.getSystemService(android.os.BatteryManager::class.java)
    @Volatile private var energy=127
    private val samples=VistaPolicy.Costs()
    private val cadence=VistaPolicy.LoadWindow(24,6)
    private val work=VistaPolicy.LoadWindow(12,3)
    @Volatile private var pressureNote="Waiting for the field"
    @Volatile private var adjustments=0L
    // One atomic reading across the UI and draw lanes. These are actual
    // Kotlin quad submissions after distance culling, before native admission.
    @Volatile private var architectureFrame=-1L
    fun architecture(attempted:Int,emitted:Int,dropped:Int) {
        architectureFrame=if(attempted !in 0..65535 || emitted !in 0..attempted || dropped !in 0..attempted-emitted) -1L
            else (attempted.toLong() shl 32) or (emitted.toLong() shl 16) or dropped.toLong()
    }
    fun callback(us:Long,hz:Int)=cadence.observe(us,hz)
    fun worldWork(totalNs:Long)=work.observe(totalNs/1000,60)
    private var previousPresented=0L
    private var previousEpoch=-1L
    private val recovery=VistaPolicy.Recovery()
    private var fold=context.resources.configuration.screenWidthDp>=600
    private val density=context.resources.displayMetrics.density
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

    private fun key(name:String,wide:Boolean=fold)=if(wide)"wide_"+name else "compact_"+name
    private fun read():Choices {
        fun value(name:String)=prefs.getInt(key(name),prefs.getInt(name,2)).coerceIn(0,3)
        return Choices(value("profile"),value("weather"),value("sky"),value("chips"),
            prefs.getBoolean(key("lamps"),prefs.getBoolean("lamps",true)),
            prefs.getInt(key("vista"),value("sky")).coerceIn(0,4),
            value("rainInk").coerceAtMost(2),value("mist").coerceAtMost(2))
    }
    fun presented(proof:LongArray,prepare:Long){
        if(proof.size<12 || proof[0]!=1L || proof[3]<=0 ||
            (previousEpoch==proof[1] && previousPresented==proof[3]))return
        previousEpoch=proof[1];previousPresented=proof[3]
        val power=energy
        // Different CPU lanes overlap, so report the slower measured phase.
        samples.put(VistaPolicy.costs(maxOf(prepare,proof[7]),proof[4],power and 127,power ushr 7),
            SystemClock.uptimeMillis())
    }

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
        energy=runCatching{
            val device=checkNotNull(battery)
            val percent=device.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val status=device.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_STATUS)
            val source=when(status){
                android.os.BatteryManager.BATTERY_STATUS_DISCHARGING->2
                android.os.BatteryManager.BATTERY_STATUS_FULL,android.os.BatteryManager.BATTERY_STATUS_CHARGING->1
                else->0
            }
            (if(percent in 0..100)percent else 127) or (source shl 7)
        }.getOrDefault(127)
        sampledAt=SystemClock.uptimeMillis()
    }
    fun pressure(){ stopUntil=SystemClock.uptimeMillis()+30_000 }
    fun resize(w:Int,h:Int) {
        samples.clear()
        cadence.clear()
        val wide=minOf(w,h)>=600*density
        if(w>0 && h>0 && wide!=fold){fold=wide;choices=read()}
        if(w in 1..32767 && h in 1..32767)extent=(1 shl 30) or (w shl 15) or h
    }
    fun pause(rt:EidolithNativeRuntime?,sid:Long) {
        if(rt!=null && sid>0)rt.waterRoad(sid,0,0,TAG,output)
        samples.clear()
        work.clear()
        priorSid=0
        dimensions=0
        live=Scenery()
    }
    fun update(rt:EidolithNativeRuntime?,sid:Long,tick:Long,hz:Int,heat:Int?,terrainReady:Boolean) {
        if(rt==null || sid<=0)return
        val c=choices
        val now=SystemClock.uptimeMillis()
        val stale=sampledAt<0 || now-sampledAt !in 0L..2400L
        val mem=when { now<stopUntil -> 100; stale -> 127; else -> memory }
        val word=word(c.profile,if(stale)null else heat,mem,hz)
        val size=extent
        if(priorSid==sid && lastChoice==c && priorWord==word && dimensions==size && tick-prior in 0L..5L)return
        lastChoice=c
        val measurement=samples.take(now)
        if(priorSid==sid && dimensions==size && !stale && measurement!=0)
            rt.waterRoad(sid,measurement,0,TAG,output)
        if(rt.waterRoad(sid,word,0,TAG,output)!=0 || !valid(output)) {
            live=Scenery()
            priorSid=0
            return
        }
        val top=VistaPolicy.tier(c.vista,c.profile,output[6],if(mem>=90 && mem!=127 || (heat ?: 0)>=3)0 else output[25])
        val resizing=size!=dimensions || priorSid!=sid
        if(resizing)work.clear()
        val slowDisplay=cadence.constrained
        val slowWorld=work.constrained
        val hostCap=when {
            slowWorld && slowDisplay->0
            slowWorld || slowDisplay->1
            !terrainReady->2
            else->4
        }
        val requested=minOf(top,hostCap)
        val allowed=recovery.update(requested,now,resizing)
        val value=c.limit(output).copy(vista=VistaPolicy.records(allowed))
        val note=when {
            resizing->"New display"
            mem>=90 && mem!=127->"Memory pressure"
            (heat ?: 0)>=3->"Heat"
            top<=hostCap && top<c.vista->if(output[4]==0)"Power profile" else reason[output[4]]
            hostCap<top && slowWorld && slowDisplay->"World and display busy"
            hostCap<top && slowWorld->"World preparation"
            hostCap<top && slowDisplay->"Callback pacing"
            hostCap<top->"Terrain survey cooling down"
            allowed<requested->"Gradual recovery"
            else->"Within limits"
        }
        if(pressureNote!=note)pressureNote=note
        if(live.vista!=value.vista)adjustments++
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
                       val lamps:Boolean=false,val surveyEvery:Int=0,val vista:Int=800,val rainInk:Int=2,val mist:Int=2) {
        fun survey(tick:Long)=surveyEvery>0 && tick%surveyEvery==0L
        fun drops(tier:CosmeticTier,reduced:Boolean)=when {
            reduced -> 0
            tier==CosmeticTier.FULL -> rain
            else -> minOf(tier.rain,rain)
        }
    }

    data class Choices(val profile:Int,val weather:Int,val sky:Int,val chips:Int,val lamps:Boolean,val vista:Int=sky,
                       val rainInk:Int=2,val mist:Int=2) {
        val preset:Int get()=if(rainInk==2 && mist==2 && vista==sky && weather==sky && chips==sky && lamps==(sky>=1))sky else 4
        fun limit(d:IntArray):Scenery {
            val tier=d[6]
            val cadence=when {d[5]==0 -> 0;d[5]==1 -> 2;else -> 1}
            return Scenery(drops[minOf(tier,weather)],stars[minOf(tier,sky)],
                flecks[minOf(tier,chips)],lamps && d[7]==1 && tier>0,cadence,rainInk=rainInk,mist=mist)
        }
    }

    // Report admitted cuts in the most recent live field batch. Queued
    // instances may still be occluded or culled by native rendering.
    @Volatile private var plants=-1
    fun vegetation(ready:Boolean,tufts:Int,blooms:Int) {
        plants=(if(ready)1 shl 24 else 0) or (blooms shl 16) or tufts
    }

    fun graphicsLine():String {
        val sample=plants
        val vegetation=when {
            sample<0 -> ""
            else -> {
                val sheet=if(sample ushr 24==1)"ready" else "fallback"
                "\nGround cover $sheet · last batch"+
                    "\n${sample and 65535} tufts · ${(sample ushr 16) and 255} blooms"
            }
        }
        val selected=choices
        val shown=live
        return "${presets[selected.preset]} · ${profiles[selected.profile]}"+
            "\nVista ${shown.vista} · stars ${shown.stars} · rain ${shown.rain}"+
            "\nWet lamp accents "+(if(shown.lamps)"on" else "off")+vegetation
    }

    fun viewReport(rt:EidolithNativeRuntime?):String=runCatching{
        val vk=JSONObject(rt?.getBackendInfoJson() ?: "{}").getJSONObject("lumen")
        val v=vk.getJSONObject("scenery")
        if(v.optInt("draw_calls")==0)return@runCatching "No presented scenery sample yet."
        fun n(key:String)=v.getLong(key)
        val c=choices
        val gpu=vk.optLong("gpu_pass_us",-1L)
        buildString{
            append("Requested now · ${presets[c.preset]} · ${profiles[c.profile]}")
            append("\n$pressureNote · $adjustments allowance changes")
            if(n("allocated_per_sky")<VistaPolicy.records(c.vista))append("\nUsing smaller instance buffers")
            append("\nPer sky · ${VistaPolicy.records(c.vista)} requested · ${n("limit_per_sky")} last presented · ${n("allocated_per_sky")} allocated")
            append("\n${n("skies")} skies · ${n("emitted")} emitted of ${n("attempted")} attempted")
            append("\n${n("culled")} offscreen · ${n("deferred")} deferred · ${n("dropped")} dropped")
            append("\nPeak emitted ${n("peak_emitted")} · peak attempts ${n("peak_attempted")}")
            val skyline=architectureFrame
            if(skyline>=0L) {
                val issued=skyline ushr 32
                val drawn=(skyline ushr 16) and 65535L
                val refused=skyline and 65535L
                append("\nRegional structures and flags · last scene batch")
                append("\n$drawn of $issued quads · $refused dropped by the scene batch")
            }
            append("\nInstances · terrain ${n("terrain")} · trees ${n("trees")} · wildlife ${n("creatures")}")
            append("\nOther scenery ${n("other_scenery")} · foreground ${n("foreground")}")
            append("\n${n("instances")} / ${n("slot_instances")} instances · ${n("draw_calls")} Vulkan draw")
            append("\nInstance memory ${n("vk_instance_bytes")/1024} KiB · all slots")
            append("\nNative preparation ${n("prepare_us")} µs · last completed GPU pass ")
            append(if(gpu>=0)"$gpu µs" else "unmeasured")
            append("\nNative admission losses · cumulative · critical ${vk.optLong("dropped_critical_quads")} · cosmetic ${vk.optLong("dropped_cosmetic_quads")}")
        }
    }.getOrDefault("Scenery measurements unavailable")

    fun settings(activity:Activity):AlertDialog {
        // Keep a dialog opened before a fold bound to its original profile.
        val editingWide=fold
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
                val row=LinearLayout(activity).apply { isBaselineAligned=false }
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
        group(presets.take(4),{pick.preset}) {pick=pick.copy(weather=it,sky=it,chips=it,lamps=it>=1,vista=it,rainInk=2,mist=2)}
        label(if(fold)"Unfolded profile" else "Compact profile",true)
        label("Scenery adjusts distant silhouettes, cave details and weather. The two skies in a crossing share the same quality. Extra layers cost more power. Heat and memory always take priority.")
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
        adjust("Vista detail",{listOf("Low","Medium","High","Intense","Overdrive")[pick.vista]+" · "+VistaPolicy.records(pick.vista)}){pick=pick.copy(vista=(pick.vista+1)%5)}
        label("Overdrive detail requires Overdrive power. The number limits records per landscape. Detail returns gradually after resizing or heavy frames.")
        adjust("Rain",{presets[pick.weather]}){pick=pick.copy(weather=(pick.weather+1)%4)}
        adjust("Rain contrast",{SurfaceAtmosphere.rainLabels[pick.rainInk]}){pick=pick.copy(rainInk=(pick.rainInk+1)%3)}
        adjust("Woodland mist",{SurfaceAtmosphere.mistLabels[pick.mist]}){pick=pick.copy(mist=(pick.mist+1)%3)}
        label("Rain controls streak count. Contrast softens the streaks, and mist adjusts the veil behind the trees. These two visibility controls leave weather and shelter unchanged.")
        adjust("Starlight",{presets[pick.sky]}){pick=pick.copy(sky=(pick.sky+1)%4)}
        adjust("Mining sparks",{presets[pick.chips]}){pick=pick.copy(chips=(pick.chips+1)%4)}
        adjust("Wet lamp glow",{if(pick.lamps)"On" else "Off"}){pick=pick.copy(lamps=!pick.lamps)}
        label("Reduce motion and Android heat limits take priority. Combat, movement and world time stay the same. See Pack › Field report for active limits.")
        refresh.add {
            help.text=guides[pick.profile]
            custom.text=presets[pick.preset]+" requested  ·  "+(if(pick.vista==4 && pick.profile==3)"Overdrive" else presets[pick.profile])+" ceiling"
        }
        refresh.forEach { it() }
        val scroll=ScrollView(activity).apply {
            setPadding(pad,0,pad,0)
            background=VesperSurface(activity,VesperSurface.Kind.PAGE)
            addView(column)
        }
        return FieldworkSkin.builder(activity).setTitle("Graphics & performance").setView(scroll)
            .setNegativeButton("Cancel",null)
            .setNeutralButton("Defaults"){_,_->save(Choices(2,2,2,2,true),editingWide)}
            .setPositiveButton("Apply"){_,_->save(pick,editingWide)}.create()
    }
    private fun save(c:Choices,wide:Boolean) {
        fun key(name:String)=this@AionView.key(name,wide)
        prefs.edit().putInt(key("profile"),c.profile).putInt(key("weather"),c.weather)
            .putInt(key("sky"),c.sky).putInt(key("chips"),c.chips).putBoolean(key("lamps"),c.lamps)
            .putInt(key("vista"),c.vista).putInt(key("rainInk"),c.rainInk)
            .putInt(key("mist"),c.mist).apply()
        if(fold==wide)choices=c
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
            d[7] in 0..1 && d[25] in 0..4 && d[12] in 0..64 && d[13]>=0 && d[14]>=d[13] && d[15]>=d[14]
        fun describe(d:IntArray):String=buildString {
            append("Aegis  ·  "+profiles[d[2]]+"\n"+reason[d[4]]+"  ·  "+presets[d[6]]+" ceiling")
            append("\nVista ceiling ${VistaPolicy.records(d[25])} · ${d[16]} governor changes")
            append(if(d[5]==0)"\nTerrain surveys resting" else "\nTerrain surveys allowed")
            if(d[12]>0)append("\nOracle  ·  "+d[12]+" sampled steps\nMedian "+d[13]+" µs  ·  p95 "+d[14]+" µs")
            if(d[19]!=0 || d[20]+d[21]!=0)
                append("\nGrove regions "+d[19]+"  ·  Waiting "+d[20]+"\nTracked trees "+d[21]+"  ·  Tall "+d[22])
            if(d[23]>=0)append("\nLast save encoding  "+d[23]+" µs")
            if(d[24]>=0)append("\nLast world decoding  "+d[24]+" µs")
        }
        fun export(d:IntArray)=JSONObject().put("profile",profiles[d[2]]).put("pressure",d[3])
            .put("reason",reason[d[4]]).put("prefetch_rings_ceiling",d[5]).put("lumen_ceiling",d[6])
            .put("vista_ceiling",VistaPolicy.records(d[25])).put("step_samples",d[12]).put("step_median_us",d[13]).put("step_p95_us",d[14])
            .put("step_worst_us",d[15]).put("budget_changes",d[16])
            .put("grove_regions",d[19]).put("pending_roots",d[20])
            .put("tracked_standing",d[21]).put("tall",d[22])
            .put("last_encode_us",d[23].takeIf { it>=0 }).put("last_decode_us",d[24].takeIf { it>=0 })
    }
}
