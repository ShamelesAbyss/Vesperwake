package com.shamelessabyss.vesperwake.core

fun checkHotbar() {
    val silhouettes=HotbarGlyph.entries
    check(silhouettes.size==5 && silhouettes.map{it.label}.distinct().size==5)
    for(g in silhouettes){
        check(g.fill ushr 24==255 && g.vertexCount>=6)
        var area=0f
        repeat(g.vertexCount){ i ->
            val j=(i+1)%g.vertexCount
            check(g.x(i) in 0.08f..0.92f && g.y(i) in 0.08f..0.92f)
            area+=g.x(i)*g.y(j)-g.x(j)*g.y(i)
        }
        check(kotlin.math.abs(area)>.20f)
    }
    println("Hotbar glyphs: five distinct bounded silhouettes, PASS")
}

