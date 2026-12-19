// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake
import android.app.Activity
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Gravity
import android.view.TextureView
import android.widget.FrameLayout
import android.widget.TextView
import com.shamelessabyss.vesperwake.core.EidolithLiveSceneSource
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation.Backend
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation.State
import com.shamelessabyss.vesperwake.core.EidolithStrictPresentation.Stop
import com.shamelessabyss.vesperwake.eidolith.EidolithStrictQaBackend
import com.shamelessabyss.vesperwake.eidolith.EidolithStrictQaSurface

internal class EidolithStrictQaHost(private val activity:Activity,private val force:Boolean):EidolithStrictOwnerHandle {
    override val source=EidolithLiveSceneSource()
    private val ui=Handler(Looper.getMainLooper())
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
    private var foreground=false
    private var stopped=false
    private val poll=object:Runnable {
        override fun run() {
            if(!foreground||stopped)return
            val v=viewport()
            if(v==null) {
                if(request!=null) pauseGeneration()
            } else {
                if(request?.viewport!=null&&request?.viewport!=v)pauseGeneration()
                if(presenter==null&&(gate.state==State.IDLE||gate.state==State.REBIND||gate.state==State.ANGLE_ALLOWED))startRoute()
                val p=presenter
                if(p!=null&&gate.backend!=null&&gate.state in listOf(State.STARTING,State.OBSERVED,State.QUEUED_UNOBSERVED)) {
                    val q=request ?: EidolithLiveSceneSource.Request(gate.generation,1L,v,1L,192,128,8)
                        .also {request=it;source.bind(it)}
                    source.take(q)?.let { current ->
                        val old=prior
                        if(old==null||old.size!=current.packet.size||(68 until old.size).any { old[it]!=current.packet[it] }) {
                            if(p.offer(current.packet))prior=current.packet
                        }
                    }
                }
            }
            ui.postDelayed(this,160L)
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
        foreground=true;ui.removeCallbacks(poll);ui.post(poll)
    }
    override fun pause() {
        foreground=false;ui.removeCallbacks(poll);pauseGeneration()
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
        source.bind(null);request=null;prior=null
        presenter?.retire(Stop.RESIZE_OR_BACKGROUND)
        val old=texture
        if(old!=null)surfaceLayer.removeView(old)
        texture=null;presenter=null
    }
    private fun startRoute() {
        if(surfaceLayer.width<1||surfaceLayer.height<1||gate.generation==Long.MAX_VALUE)return
        val angled=gate.state==State.ANGLE_ALLOWED||lastResizeRoute==Backend.GLES_ANGLE&&gate.state==State.REBIND
        val route=if(angled)Backend.GLES_ANGLE else Backend.VULKAN
        val gen=gate.generation+1
        val skip=force&&route==Backend.VULKAN
        val target=TextureView(activity).apply { isOpaque=true }
        val fit=minOf(surfaceLayer.width/192f,surfaceLayer.height/128f)
        val w=(192*fit).toInt().coerceAtLeast(1);val h=(128*fit).toInt().coerceAtLeast(1)
        val engine=EidolithStrictQaBackend(route,activity.assets,!skip,angled)
        val p=EidolithStrictQaSurface(target,ui,worker,gate,gen,engine,{ g,state ->
            if(g==gate.generation) {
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
                        source.bind(null);request=null;prior=null;presenter=null
                        texture?.let(surfaceLayer::removeView);texture=null
                    }
                }
            }
        },engine::sample)
        texture=target;presenter=p
        surfaceLayer.addView(target,FrameLayout.LayoutParams(w,h,Gravity.CENTER))
        if(!p.attach()&&gate.state!=State.ANGLE_ALLOWED) {
            surfaceLayer.removeView(target);texture=null;presenter=null
        }
    }
    private var lastResizeRoute:Backend?=null
}
