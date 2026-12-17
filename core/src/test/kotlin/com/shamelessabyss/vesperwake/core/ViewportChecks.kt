package com.shamelessabyss.vesperwake.core

fun checkViewport() {
    val area=Pane(10,20,1010,620)
    val center=Fold(Pane(510,0,510,700),true)
    val thick=Fold(Pane(470,0,530,700),true)
    val horizontal=Fold(Pane(0,320,1100,330),false)
    check(safePane(area,emptyList())==area)
    check(safePane(area,listOf(center))==Pane(10,20,510,620))
    check(safePane(area,listOf(thick))==Pane(530,20,1010,620))
    check(safePane(area,listOf(horizontal))==Pane(10,20,1010,320))
    check(safePane(area,listOf(thick,horizontal))==Pane(530,20,1010,320))
    check(safePane(area,listOf(Fold(Pane(10,0,10,700),true)))==area)
    check(safePane(area,listOf(center),minWidth=501)==null)
    check(safePane(area,listOf(Fold(Pane(1,0,1100,700),true)))==null)
    check(safePane(area,List(9){center})==null)
    checkExactPaneGeometry()
    check(playTouchHeight(200,29,1f)==0)
    check(playTouchHeight(200,81,1f)==0)
    check(playTouchHeight(420,249,1f)==249)
    check(playTouchHeight(900,600,2.625f)==600)
    check(playTouchHeight(1200,0,2f)==0)
    check(playTouchHeight(1200,-1,2f)==1200)
    check(playTouchHeight(999,200,Float.NaN)==0)
    val w=FrameWindow(4)
    check(w.percentileMs(95)==null)
    for(ms in listOf(0L,8L,24L,40L,72L)) w.frame(ms*1_000_000L)
    check(w.samples==4 && w.percentileMs(50)==16 && w.percentileMs(95)==32)
    w.frame(104_000_000); check(w.percentileMs(1)==16)
    w.frame(103_000_000); w.frame(404_000_000)
    check(w.percentileMs(100)==250)
    w.reset(); check(w.percentileMs(50)==null)
    println("Safe viewport and bounded frame histogram checks passed")
}

private fun checkExactPaneGeometry() {
    val screen=Pane(0,0,800,500)
    val partial=Fold(Pane(300,0,320,145),true)
    // The prior implementation removed the strip across the entire screen, selecting
    // only 480×500 although the entire 800×355 area below the feature is safe.
    check(safePane(screen,listOf(partial),600,300)==Pane(0,145,800,500))
    check(safePane(screen,listOf(Fold(Pane(400,0,400,500),true)),401,1)==null)
    check(safePane(screen,listOf(Fold(Pane(0,250,800,250),false)),1,251)==null)
    check(safePane(screen,listOf(Fold(Pane(800,0,800,500),true)))==screen)
    check(safePane(screen,listOf(Fold(Pane(300,80,300,80),true)))==null)

    // Exhaustively try every rectangle on a tiny integer screen independently of candidate edges.
    val tiny=Pane(1,2,9,9)
    val order=compareByDescending<Pane> { it.area }.thenBy { it.left }.thenBy { it.top }.thenByDescending { it.right }
    val random=java.util.Random(160308L)
    repeat(240) {
        val folds=List(random.nextInt(5)) {
            val x=random.nextInt(13)-1
            val y=random.nextInt(12)
            val vertical=random.nextBoolean()
            Fold(Pane(x,y,x+if(vertical) random.nextInt(3) else 1+random.nextInt(10),
                y+if(vertical) 1+random.nextInt(10) else random.nextInt(3)),vertical)
        }
        val minWidth=1+random.nextInt(4)
        val minHeight=1+random.nextInt(4)
        val expected=buildList {
            for(l in tiny.left..tiny.right-minWidth) for(r in l+minWidth..tiny.right)
                for(t in tiny.top..tiny.bottom-minHeight) for(b in t+minHeight..tiny.bottom) {
                    val crosses=folds.any { (f,_) -> f.right>l && f.left<r && f.bottom>t && f.top<b }
                    if(!crosses) add(Pane(l,t,r,b))
                }
        }.minWithOrNull(order)
        check(safePane(tiny,folds,minWidth,minHeight)==expected) { "Fold geometry: ${folds.joinToString()} size=$minWidth×$minHeight" }
        check(safePane(tiny,folds.asReversed(),minWidth,minHeight)==expected)
    }
    println("EXACT_FOLD_PANE_PASS: partial occlusion, physical crease boundaries, and 240 exhaustive small geometries")
}
