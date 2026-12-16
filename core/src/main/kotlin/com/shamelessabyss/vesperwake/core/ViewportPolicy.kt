package com.shamelessabyss.vesperwake.core

data class Pane(val left:Int,val top:Int,val right:Int,val bottom:Int) {
    val width get()=right-left
    val height get()=bottom-top
    val area get()=width.toLong()*height
}
data class Fold(val bounds:Pane,val vertical:Boolean)

/** Find the largest axis-aligned pane that does not cross a reported occlusion or fold line. */
fun safePane(content:Pane,folds:List<Fold>,minWidth:Int=1,minHeight:Int=1):Pane? {
    require(minWidth>0 && minHeight>0)
    if(content.width<minWidth || content.height<minHeight || folds.size>8) return null
    val blockers=ArrayList<Pane>(folds.size)
    val edges=sortedSetOf(content.left,content.right)
    for((f,vertical) in folds) {
        if(f.right<f.left || f.bottom<f.top ||
            (vertical && f.top==f.bottom) || (!vertical && f.left==f.right)) return null
        if(f.right<=content.left || f.left>=content.right ||
            f.bottom<=content.top || f.top>=content.bottom) continue
        val clipped=Pane(f.left.coerceIn(content.left,content.right),f.top.coerceIn(content.top,content.bottom),
            f.right.coerceIn(content.left,content.right),f.bottom.coerceIn(content.top,content.bottom))
        blockers.add(clipped)
        edges.add(clipped.left)
        edges.add(clipped.right)
    }
    if(blockers.isEmpty()) return content

    // A largest valid rectangle may expand to content or blocker edges. For each
    // horizontal span, its largest clear vertical gaps follow the blockers' y order.
    // Keeping exact folds, including zero-thickness creases, avoids discarding
    // usable space beside a partial occlusion.
    blockers.sortBy { it.top }
    val x=edges.toIntArray()
    var best:Pane?=null
    fun consider(left:Int,top:Int,right:Int,bottom:Int) {
        if(bottom-top<minHeight) return
        val area=(right-left).toLong()*(bottom-top)
        val old=best
        if(old==null || area>old.area || (area==old.area &&
            (left<old.left || (left==old.left && (top<old.top || (top==old.top && right>old.right))))))
            best=Pane(left,top,right,bottom)
    }
    for(i in 0 until x.size-1) for(j in i+1 until x.size) {
        val left=x[i]
        val right=x[j]
        if(right-left<minWidth) continue
        var clearFrom=content.top
        for(block in blockers) {
            if(block.right<=left || block.left>=right || block.bottom<clearFrom) continue
            consider(left,clearFrom,right,block.top)
            clearFrom=maxOf(clearFrom,block.bottom)
        }
        consider(left,clearFrom,right,content.bottom)
    }
    return best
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
        duration(dt)
    }
    internal fun duration(nanos:Long) {
        if(nanos<0L) return
        val b=(nanos/1_000_000L).coerceAtMost(250L).toInt()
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
