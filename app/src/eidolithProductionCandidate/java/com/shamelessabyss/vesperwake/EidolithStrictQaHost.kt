// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import org.json.JSONObject
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.TextureView
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import com.shamelessabyss.vesperwake.core.EidolithLiveSceneSource
import com.shamelessabyss.vesperwake.core.EidolithSourceWake
import com.shamelessabyss.vesperwake.core.EidolithExpeditionFrame
import com.shamelessabyss.vesperwake.core.EidolithQaViewport
import com.shamelessabyss.vesperwake.core.EidolithQaEditWitness
import com.shamelessabyss.vesperwake.core.EidolithProcessSurfaceGeneration
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation
import com.shamelessabyss.vesperwake.core.EidolithStrictStressObservation
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation.Backend
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation.State
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation.Stop
import com.shamelessabyss.vesperwake.eidolith.EidolithStrictQaBackend
import com.shamelessabyss.vesperwake.eidolith.EidolithStrictQaSurface

internal class EidolithStrictQaHost(private val activity:Activity,private val force:Boolean,
                                   private val requireExpedition:Boolean=false):EidolithStrictOwnerHandle {
    private val ui=Handler(Looper.getMainLooper())
    private val wake=EidolithSourceWake({ ui.post(it) },::drainScene)
    override val source=EidolithLiveSceneSource(companionRequired=requireExpedition,onReady=wake::signal)
    private val workerThread=HandlerThread("eidolith-strict-qa").apply { start() }
    private val worker=Handler(workerThread.looper)
    private val gate=EidolithStrictPresentation()
    private val surfaceLayer=FrameLayout(activity)
    private val label=TextView(activity).apply {
        text="EIDOLITH QA: waiting"
        setTextColor(0xffffffff.toInt());setBackgroundColor(0xd0191229.toInt())
        textSize=13f;isClickable=false;contentDescription="Strict EIDOLITH QA status"
    }
    private var viewport:()->Long?={null}
    private var texture:TextureView?=null
    private var presenter:EidolithStrictQaSurface?=null
    private var request:EidolithLiveSceneSource.Request?=null
    private var prior:ByteArray?=null
    private var priorExpedition:EidolithExpeditionFrame?=null
    private var foreground=false
    private var stopped=false
    @Volatile private var observedViewport:Long?=null
    private val editWitness=EidolithQaEditWitness()
    private var reportRoute:Backend?=null
    private var verifiedCount=0L
    private var oldestFailure:String?=null
    private var latestFailure:String?=null
    private var retirement="NONE"
    private val consumerFailures=linkedMapOf<Backend,JSONObject>()
    private val backendFailures=linkedMapOf<Backend,String>()
    private var lastReportedVulkanTrace:LongArray?=null
    private val verifiedConsumerPolicies=mutableSetOf<String>()
    private var verifiedConsumerMaxRgbDelta=0
    // Strict debug only; no observer attached to stock gameplay or device data.
    private val stress=if(requireExpedition)EidolithStrictStressObservation() else null
    private var stressScope:EidolithStrictStressObservation.Scope?=null
    private fun recordStress(route:Backend,q:EidolithLiveSceneSource.Request,serial:Long,policy:String,delta:Int?) {
        val recorder=stress ?: return
        val match=EidolithStrictStressObservation.Match.entries.firstOrNull { it.name==policy } ?: return
        val rgb=delta ?: return
        val backend=if(route==Backend.VULKAN)EidolithStrictStressObservation.Backend.VULKAN
          else EidolithStrictStressObservation.Backend.GLES_ANGLE
        val scope=EidolithStrictStressObservation.Scope(backend,q.surface,q.world,q.viewport,q.art)
        val priorScope=stressScope
        if(priorScope==null) {
            if(!recorder.open(scope))return
            stressScope=scope
        } else if(priorScope!=scope) {
            if(!recorder.viewport(scope))return
            stressScope=scope
        }
        recorder.observed(scope,serial,SystemClock.elapsedRealtimeNanos(),match,rgb)
    }
    private fun finishStress(gen:Long,what:Stop,state:State) {
        val recorder=stress ?: return
        if(stressScope?.generation!=gen)return
        val end=when(state) {
            State.QUARANTINED -> EidolithStrictStressObservation.Retirement.UNPROVEN
            State.ANGLE_ALLOWED,State.REBIND,State.BLOCKED ->
                EidolithStrictStressObservation.Retirement.RELEASED
            else -> return
        }
        val reason=when(what) {
            Stop.RESIZE_OR_BACKGROUND -> EidolithStrictStressObservation.Stop.LIFECYCLE_REBIND
            Stop.CLOSED -> EidolithStrictStressObservation.Stop.EXIT
            else -> EidolithStrictStressObservation.Stop.BACKEND_FAILURE
        }
        if(recorder.retired(gen,reason,end))stressScope=null
    }
    override fun isObservedViewport(viewport:Long)=observedViewport==viewport
    override fun isObservedTarget(viewport:Long,target:EidolithQaEditWitness.Target)=editWitness.permits(viewport,target)

    // Report construction never samples a texture or reads saves, device IDs or files.
    private fun report():String=JSONObject().apply {
        put("schema","vesperwake-eidolith-strict-qa-v1")
        put("build_revision",BuildConfig.EIDOLITH_FOLD_SOURCE)
        put("android_sdk",android.os.Build.VERSION.SDK_INT)
        put("route_attempt",reportRoute?.name ?: JSONObject.NULL)
        put("phase",gate.state.name)
        put("surface_generation",gate.generation)
        put("logical_width",EidolithQaViewport.WIDTH)
        put("logical_height",EidolithQaViewport.HEIGHT)
        put("verified_consumer_matches_this_session",verifiedCount)
        put("verified_consumer_rgb_policies",org.json.JSONArray(verifiedConsumerPolicies.toList()))
        if(verifiedCount>0L)put("verified_consumer_max_rgb_channel_difference",verifiedConsumerMaxRgbDelta)
        put("current_viewport_observed",observedViewport!=null)
        put("oldest_failure",oldestFailure ?: JSONObject.NULL)
        put("latest_failure",latestFailure ?: JSONObject.NULL)
        put("last_retirement",retirement)
        put("forced_direct_refusal_requested",force)
        lastReportedVulkanTrace?.let { trace ->
            val keys=arrayOf("schema","generation","serial","stage","requested_width","requested_height",
                "window_width","window_height","swap_width","swap_height","min_width","min_height",
                "max_width","max_height","source_format","swap_format","color_space","surface_transform",
                "composite_alpha","image_count","maintenance_fences","vk_acquire","vk_acquire_fence",
                "vk_submit","vk_present","vk_render_fence","vk_failure")
            put("direct_vulkan_trace",JSONObject().apply {
                for(i in keys.indices)put(keys[i],if(trace[i]==Int.MIN_VALUE.toLong())JSONObject.NULL else trace[i])
            })
        }
        put("backend_failure_details",JSONObject().apply {
            for ((route,detail) in backendFailures)put(route.name,detail)
        })
        put("consumer_failure_details",JSONObject().apply {
            for ((route,detail) in consumerFailures)put(route.name,detail)
        })
        stress?.let {
            val result=JSONObject(it.localJson())
            // These outcomes require an authoritative WorldLane receipt and are not sampled here.
            result.remove("verified_mines");result.remove("verified_placements");result.remove("preflight_no_owner")
            result.put("generation_scope","Generations with at least one verified consumer sample; preflight failures are reported separately.")
            put("gameplay_stress",result)
        }
        put("scope","Matched TextureView pixels under the reported RGB policy and backend acknowledgment; not panel timing or FPS.")
    }.toString(2)

    override fun copyReport() {
        activity.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("EIDOLITH QA report",report())) ?: return
        Toast.makeText(activity,"Strict GPU QA report copied",Toast.LENGTH_SHORT).show()
    }
    override fun shareReport() {
        val share=Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,report())
        activity.startActivity(Intent.createChooser(share,"Share EIDOLITH QA report"))
    }
    private val poll=object:Runnable {
        override fun run() {
            if(!foreground||stopped)return
            drainScene()
            ui.postDelayed(this,160L) // Lifecycle recovery only; ordinary frames wake on source readiness.
        }
    }
    private fun drainScene() {
            if(!foreground||stopped)return
            val v=viewport()
            if(v==null) {
                if(request!=null) pauseGeneration()
            } else {
                if(request?.viewport!=null&&request?.viewport!=v)pauseGeneration()
                if(presenter==null&&(gate.state==State.IDLE||gate.state==State.REBIND||gate.state==State.ANGLE_ALLOWED))startRoute()
                val p=presenter
                if(p!=null&&gate.backend!=null&&gate.state in listOf(State.STARTING,State.OBSERVED,State.QUEUED_UNOBSERVED)) {
                    val q=request ?: EidolithLiveSceneSource.Request(gate.generation,1L,v,1L,
                        EidolithQaViewport.WIDTH,EidolithQaViewport.HEIGHT,EidolithQaViewport.TILE_PITCH)
                        .also { request=it;source.bind(it);editWitness.bind(scope(it)) }
                    if(!p.acceptsOffer())return
                    source.take(q)?.let { current ->
                        val paired=current.expeditionFrame
                        val old=prior
                        val different=if(requireExpedition) {
                            paired!=null && priorExpedition?.sameRenderedInput(paired)!=true
                        } else old==null||old.size!=current.packet.size||(68 until old.size).any { old[it]!=current.packet[it] }
                        if(different) {
                            p.offer(current)?.let { ticket ->
                                wake.block()
                                prior=current.packet
                                priorExpedition=paired
                                editWitness.offered(scope(q),ticket.serial,current.editTarget)
                            }
                        }
                    }
                }
            }
    }
    override fun install(world:FrameLayout,status:FrameLayout,viewport:()->Long?) {
        this.viewport=viewport
        world.addView(surfaceLayer,0,FrameLayout.LayoutParams(-1,-1))
        status.addView(label,FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.LEFT).apply { topMargin=56 })
        surfaceLayer.addOnLayoutChangeListener { _,l,t,r,b,ol,ot,or,ob ->
            if(r-l!=or-ol||b-t!=ob-ot) {
                if(presenter!=null)pauseGeneration()
            }
        }
    }
    override fun resume() {
        if(stopped)return
        foreground=true;ui.removeCallbacks(poll);ui.post(poll);wake.unblock()
    }
    override fun pause() {
        foreground=false;wake.block();ui.removeCallbacks(poll);pauseGeneration()
    }
    override fun close() {
        stopped=true;pause()
        // A native TLS destructor could free uncertain WSI objects. Do not stop
        // its worker on an unresolved or quarantined retirement.
        finishWorkerIfSafe()
    }
    private fun finishWorkerIfSafe() {
        if(stopped && gate.state!=State.RETIRING && gate.state!=State.QUARANTINED)
            workerThread.quitSafely()
    }
    private fun pauseGeneration() {
        wake.block()
        stress?.interrupt()
        observedViewport=null;editWitness.bind(null);source.bind(null);request=null;prior=null;priorExpedition=null
        presenter?.retire(Stop.RESIZE_OR_BACKGROUND)
        val old=texture
        if(old!=null)surfaceLayer.removeView(old)
        texture=null;presenter=null
    }
    private fun startRoute() {
        val fit=EidolithQaViewport.fit(surfaceLayer.width,surfaceLayer.height) ?: return
        if(gate.generation==Long.MAX_VALUE)return
        val angled=gate.state==State.ANGLE_ALLOWED||lastResizeRoute==Backend.GLES_ANGLE&&gate.state==State.REBIND
        val route=if(angled)Backend.GLES_ANGLE else Backend.VULKAN
        val gen=EidolithProcessSurfaceGeneration.take() ?: return
        val skip=force&&route==Backend.VULKAN
        val target=TextureView(activity).apply { isOpaque=true }
        val engine=EidolithStrictQaBackend(route,activity.assets,!skip,angled)
        val p=EidolithStrictQaSurface(target,ui,worker,gate,gen,engine,{ g,state,stop,fault,observedSerial ->
            if(g==gate.generation) {
                reportRoute=route
                if(route==Backend.VULKAN)engine.lastVulkanTrace?.let { lastReportedVulkanTrace=it }
                if(observedSerial!=null && state==State.OBSERVED) {
                    if(foreground&&!stopped)wake.unblock()
                    if(verifiedCount<Long.MAX_VALUE) verifiedCount++
                    verifiedConsumerPolicies+=engine.lastConsumerPolicy
                    engine.lastConsumerAcceptedMax?.let { verifiedConsumerMaxRgbDelta=maxOf(verifiedConsumerMaxRgbDelta,it) }
                    observedViewport=request?.takeIf { it.surface==g }?.also {
                        editWitness.acknowledge(scope(it),observedSerial)
                        recordStress(route,it,observedSerial,engine.lastConsumerPolicy,engine.lastConsumerAcceptedMax)
                    }?.viewport
                } else if(state!=State.OBSERVED && state!=State.QUEUED_UNOBSERVED && state!=State.STARTING) {
                    observedViewport=null;editWitness.bind(null)
                }
                if(fault!=null) {
                    if(fault==EidolithStrictQaSurface.Fault.OPEN_OR_QUEUE_REJECTED)
                        engine.lastBackendFailure?.let { backendFailures[route]=it }
                    if(fault==EidolithStrictQaSurface.Fault.CONSUMER_NOT_MATCHED)
                        consumerFailures[route]=JSONObject().apply {
                            put("probe",engine.lastConsumerProbe)
                            put("rgb_policy",engine.lastConsumerPolicy)
                            engine.lastConsumerDiff?.let { diff ->
                                put("compared_pixels",diff.pixels)
                                put("exact_pixels",diff.exact)
                                put("nonopaque_pixels",diff.alphaNotOpaque)
                                put("black_rgb_pixels",diff.blackRgb)
                                put("vertical_flip_exact_pixels",diff.verticalFlipExact)
                                put("red_blue_swap_exact_pixels",diff.redBlueSwapExact)
                                put("max_rgb_channel_difference",diff.maxRgbDelta)
                            }
                        }
                    val failure=if(skip) "VULKAN:FORCED_PREFLIGHT_REFUSAL" else "${route.name}:${fault.name}"
                    if(oldestFailure==null) oldestFailure=failure
                    latestFailure=failure
                }
                if(stop!=null) retirement=when(state) {
                    State.RETIRING -> "${route.name}:${stop.name}:PENDING"
                    State.QUARANTINED -> "${route.name}:${stop.name}:UNPROVEN"
                    State.ANGLE_ALLOWED,State.REBIND,State.BLOCKED -> "${route.name}:${stop.name}:PROVEN_OR_NOT_ACQUIRED"
                    else -> retirement
                }
                if(stop!=null)finishStress(g,stop,state)
                finishWorkerIfSafe()
                if(state==State.REBIND)lastResizeRoute=route
                label.text=when(state) {
                    State.OBSERVED -> "EIDOLITH QA: ${route.name} · consumer pixels matched"
                    State.QUEUED_UNOBSERVED -> "EIDOLITH QA: queued · not yet observed"
                    State.ANGLE_ALLOWED -> "EIDOLITH QA: ${if(force) "forced Vulkan preflight refusal" else "Vulkan retired"} · trying ANGLE"
                    State.QUARANTINED -> "EIDOLITH QA: retirement unproven · quit test process"
                    State.BLOCKED -> "EIDOLITH QA: no qualified GPU route · exit test"
                    else -> "EIDOLITH QA: ${state.name.lowercase()}"
                }
                if(state==State.ANGLE_ALLOWED)ui.post {
                    if(g==gate.generation&&gate.state==State.ANGLE_ALLOWED) {
                        source.bind(null);request=null;prior=null;priorExpedition=null;presenter=null
                        texture?.let(surfaceLayer::removeView);texture=null
                    }
                }
            }
        },engine::sample,requireExpedition,onDrawable={ if(foreground&&!stopped)wake.unblock() }) { ticket ->
            if(foreground&&!stopped)wake.unblock()
            request?.takeIf { it.surface==ticket.generation }?.let { editWitness.discardUnobserved(scope(it),ticket.serial) }
        }
        texture=target;presenter=p
        surfaceLayer.addView(target,FrameLayout.LayoutParams(fit.width,fit.height,Gravity.CENTER))
        if(!p.attach()&&gate.state!=State.ANGLE_ALLOWED) {
            surfaceLayer.removeView(target);texture=null;presenter=null
        }
    }
    private fun scope(q:EidolithLiveSceneSource.Request)=EidolithQaEditWitness.Scope(q.surface,q.world,q.viewport,q.art)
    private var lastResizeRoute:Backend?=null
}
