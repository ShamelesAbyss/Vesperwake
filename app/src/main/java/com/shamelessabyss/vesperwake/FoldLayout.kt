package com.shamelessabyss.vesperwake

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.core.util.Consumer
import androidx.window.java.layout.WindowInfoTrackerCallbackAdapter
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import com.shamelessabyss.vesperwake.core.*
import java.util.concurrent.Executor
import kotlin.math.ceil

internal class FoldLayout(private val activity:Activity,private val outer:FrameLayout,private val inner:View,private val notice:View,
    private val invalidateControls:()->Unit, private val setPlayable:(Boolean)->Unit,
    private val onPostureChanged:(posture:String,isRealFoldChange:Boolean)->Unit = { _,_ -> }) {
    private val adapter=WindowInfoTrackerCallbackAdapter(WindowInfoTracker.getOrCreate(activity))
    private var callback:Consumer<WindowLayoutInfo>?=null
    private var hinges:List<Fold> = emptyList()
    private var lastPosture:String="UNKNOWN"
    private val location=IntArray(2)
    private var applied:Pane?=null
    private var evaluated=false
    // Reconcile after Android finishes laying out BOTH views. Calling apply from
    // an individual child's onLayout can hide that child and lose the follow-up
    // layout request during a portrait/landscape or inset transition.
    private val settledLayout=ViewTreeObserver.OnGlobalLayoutListener { if(callback!=null) apply() }
    private var observedTree:ViewTreeObserver?=null
    fun start() {
        if(callback!=null) return
        val c=Consumer<WindowLayoutInfo> { info ->
            val features=info.displayFeatures.asSequence().filterIsInstance<FoldingFeature>().toList()
            val nextPosture=when {
                features.any { it.state==FoldingFeature.State.HALF_OPENED } -> "HALF_OPENED"
                features.any { it.state==FoldingFeature.State.FLAT } -> "FLAT"
                else -> "UNKNOWN"
            }
            if(nextPosture!=lastPosture) {
                val isRealFold=lastPosture!="UNKNOWN" && nextPosture!="UNKNOWN"
                lastPosture=nextPosture
                onPostureChanged(nextPosture,isRealFold)
            }
            hinges=features.asSequence()
                .filter { it.isSeparating || it.occlusionType==FoldingFeature.OcclusionType.FULL }
                .take(9).map { f -> Fold(Pane(f.bounds.left,f.bounds.top,f.bounds.right,f.bounds.bottom),
                    f.orientation==FoldingFeature.Orientation.VERTICAL) }.toList()
            apply()
        }
        callback=c
        observedTree=outer.viewTreeObserver.also { it.addOnGlobalLayoutListener(settledLayout) }
        val executor=Executor { cmd -> activity.runOnUiThread { if(callback===c) cmd.run() } }
        adapter.addWindowLayoutInfoListener(activity,executor,c)
        apply()
    }
    fun stop() {
        val c=callback ?: return
        callback=null
        adapter.removeWindowLayoutInfoListener(c)
        val tree=observedTree
        (if(tree?.isAlive==true) tree else outer.viewTreeObserver).removeOnGlobalLayoutListener(settledLayout)
        observedTree=null
        setPlayable(false)
        evaluated=false
    }
    private fun apply() {
        if(outer.width<=0 || outer.height<=0) { setPlayable(false); return }
        if(outer.isLayoutRequested) return
        outer.getLocationInWindow(location)
        val content=Pane(location[0]+outer.paddingLeft,location[1]+outer.paddingTop,
            location[0]+outer.width-outer.paddingRight,location[1]+outer.height-outer.paddingBottom)
        val d=outer.resources.displayMetrics.density
        val pane=safePane(content,hinges,ceil(240*d).toInt(),ceil(200*d).toInt())
        // Identical dimensions do not mean an unchanged coordinate space.
        if(!evaluated || pane!=applied) {
            setPlayable(false)
            evaluated=true; applied=pane; invalidateControls()
        }
        notice.visibility=if(pane==null) View.VISIBLE else View.GONE
        if(pane==null) { inner.visibility=View.INVISIBLE; return }
        val x=pane.left-content.left; val y=pane.top-content.top
        val old=inner.layoutParams as? FrameLayout.LayoutParams
        if(old?.width!=pane.width || old.height!=pane.height || old.leftMargin!=x || old.topMargin!=y) {
            inner.visibility=View.INVISIBLE
            @Suppress("RtlHardcoded")
            inner.layoutParams=FrameLayout.LayoutParams(pane.width,pane.height,Gravity.TOP or Gravity.LEFT).apply {
                leftMargin=x; topMargin=y
            }
            return
        }
        val mapped=inner.width==pane.width && inner.height==pane.height &&
            inner.left==outer.paddingLeft+x && inner.top==outer.paddingTop+y
        inner.visibility=if(mapped) View.VISIBLE else View.INVISIBLE
        setPlayable(mapped)
    }
}
