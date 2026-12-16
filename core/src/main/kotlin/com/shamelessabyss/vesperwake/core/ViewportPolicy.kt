package com.shamelessabyss.vesperwake.core

data class Pane(val left:Int,val top:Int,val right:Int,val bottom:Int) {
    val width get()=right-left
    val height get()=bottom-top
    val area get()=width.toLong()*height
}
data class Fold(val bounds:Pane,val vertical:Boolean)

fun safePane(content:Pane,folds:List<Fold>,minWidth:Int=1,minHeight:Int=1):Pane? {
    require(minWidth>0 && minHeight>0)
    if(content.width<minWidth || content.height<minHeight || folds.size>8) return null
    var panes=listOf(content)
    for((f,vertical) in folds) {
        if(f.right<f.left || f.bottom<f.top) return null
        panes=panes.flatMap { p ->
            if(f.bottom<=p.top || f.top>=p.bottom || f.right<=p.left || f.left>=p.right) listOf(p)
            else if(vertical) listOf(p.copy(right=f.left.coerceIn(p.left,p.right)),p.copy(left=f.right.coerceIn(p.left,p.right)))
            else listOf(p.copy(bottom=f.top.coerceIn(p.top,p.bottom)),p.copy(top=f.bottom.coerceIn(p.top,p.bottom)))
        }.filter { it.width>=minWidth && it.height>=minHeight }
    }
    return panes.minWithOrNull(compareByDescending<Pane> { it.area }.thenBy { it.left }.thenBy { it.top })
}

class FrameWindow(private val capacity:Int=240) {
    init { require(capacity in 2..2048) }
    private val ring=IntArray(capacity)
    private val hist=IntArray(251)
    private var slot=0
    var samples=0; private set
    private var lastNanos=0L
    private var started=false
    fun frame(nanos:Long) {
        if(!started) { lastNanos=nanos; started=true; return }
        val dt=nanos-lastNanos
        if(dt<=0) return
        lastNanos=nanos
        val b=(dt/1_000_000L).coerceAtMost(250L).toInt()
        if(samples==capacity) hist[ring[slot]]-- else samples++
        ring[slot]=b; hist[b]++
        if(++slot==capacity) slot=0
    }
    /** Nearest-rank, returning lower edge of the 1 ms bucket; 250 is >=250. */
    fun percentileMs(p:Int):Int? {
        require(p in 1..100)
        if(samples==0) return null
        val target=(samples*p+99)/100
        var count=0
        for(i in hist.indices) { count+=hist[i]; if(count>=target) return i }
        error("frame histogram invariant")
    }
    fun reset() { started=false; samples=0; slot=0; hist.fill(0) }
}

/** Actual free height, in field coordinates. Empty means the overlay consumed usable touch space. */
fun playTouchHeight(fieldHeight:Int,hudTop:Int,pixelsPerDp:Float):Int {
    if(fieldHeight<=0 || !pixelsPerDp.isFinite() || pixelsPerDp<=0f) return 0
    val free=if(hudTop>=0) hudTop.coerceIn(0,fieldHeight) else fieldHeight
    return if(free>=kotlin.math.ceil(144.0*pixelsPerDp)) free else 0
}
