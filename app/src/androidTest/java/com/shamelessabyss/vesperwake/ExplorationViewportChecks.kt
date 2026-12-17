package com.shamelessabyss.vesperwake
internal fun verifyExplorationViewportBuckets() {
    val compact=ExplorationViewport(540,1200,412,210)
    check(compact.supports("compact") && compact.supports("observed") && !compact.supports("wide"))
    check(compact.checkpoint("begin")=="exploration-viewport-begin-compact-540x1200-sw412-dpi210")
    val tablet=ExplorationViewport(860,1100,600,160)
    check(tablet.kind=="portrait" && !tablet.supports("compact") && tablet.supports("observed"))
    val wide=ExplorationViewport(1000,820,599,160)
    check(wide.kind=="wide" && wide.supports("wide") && !wide.supports("compact"))
    check(ExplorationViewport(620,620,600,160).kind=="square")
    check(!compact.supports("portrait") && runCatching{ExplorationViewport(0,620,1,160)}.isFailure)
    println("EXPLORATION_VIEWPORT_HOST_PASS")
}
