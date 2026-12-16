package com.shamelessabyss.vesperwake.core

import java.nio.file.Files
import java.nio.file.Path

/** Bounded developer diagnostic, never a gameplay screenshot. Samples the actual LivingWorldPlan. */
fun main(args:Array<String>) {
    require(args.size==2) { "Usage: LivingStrataMap <signed seed> <output.svg>" }
    val seed=args[0].toLongOrNull() ?: error("Seed must be a signed 64-bit integer")
    val output=Path.of(args[1])
    require(output.fileName.toString().endsWith(".svg"))
    val desc=LivingWorldDescriptor(LivingWorldDescriptor.Size.MEDIUM,seed)
    val original=LivingWorldPlan(desc)
    val plan=LivingWorldPlan(desc,RegionCaves.VERSION,RegionAnomalies.Mode.GLASSBLIGHT)
    val originX=-320
    val originY=-48
    val cols=208
    val rows=112
    val unit=4
    val width=928
    val height=590
    val margin=48
    val top=78
    val layer=RegionBlueprint.Stratum.entries.associateWith { value ->
        when(value){
            RegionBlueprint.Stratum.AIR->"#151222"
            RegionBlueprint.Stratum.SILT->"#735678"
            RegionBlueprint.Stratum.BEDROCK->"#302746"
            RegionBlueprint.Stratum.GLASS_SHELF->"#826bbe"
            RegionBlueprint.Stratum.LUMEN_POCKET->"#f5bc80"
        }
    }
    val svg=StringBuilder(300000)
    fun line(s:String){svg.append(s).append('\n')}
    fun span(x:Int,y:Int,w:Int,h:Int,color:String,extra:String="") {
        line("""<rect x="$x" y="$y" width="$w" height="$h" fill="$color"$extra/>""")
    }
    fun text(x:Int,y:Int,px:Int,color:String,value:String) {
        line("""<text x="$x" y="$y" fill="$color" font-family="monospace" font-size="$px">$value</text>""")
    }
    line("""<svg xmlns="http://www.w3.org/2000/svg" width="$width" height="$height" viewBox="0 0 $width $height" role="img" aria-label="Vesperwake developer geology map, generated from real preview data">""")
    span(0,0,width,height,"#0e0c18")
    text(46,36,23,"#eadbe9","VESPERWAKE  /  GALLERY TRANSECT")
    text(46,58,13,"#b29cbf","Seed $seed · exact sampled cells · developer preview, not in-game rendering")
    var carved=0
    var crust=0
    for(y in 0 until rows) {
        var x=0
        while(x<cols) {
            fun shade(dx:Int):String {
                val wx=originX+dx
                val wy=originY+y
                val current=plan.tile(wx,wy)
                val prior=original.tile(wx,wy)
                if(current.stratum==RegionBlueprint.Stratum.AIR && prior.stratum!=current.stratum) {
                    return "#234854"
                }
                return layer.getValue(current.stratum)
            }
            val color=shade(x)
            var right=x+1
            while(right<cols && shade(right)==color) right++
            span(margin+x*unit,top+y*unit,(right-x)*unit,unit,color)
            if(color=="#234854") carved+=right-x
            x=right
        }
        for(c in 0 until cols) {
            val model=plan.tile(originX+c,originY+y)
            if(model.signal.crustPotential>=40 && model.stratum!=RegionBlueprint.Stratum.AIR) {
                crust++
                span(margin+c*unit+1,top+y*unit+1,2,2,"#d99ac9")
            }
        }
    }
    line("""<rect x="$margin" y="$top" width="${cols*unit}" height="${rows*unit}" fill="none" stroke="#66547f" stroke-width="1"/>""")
    // World coordinates label exact cell boundaries outside the sampled terrain.
    val axisY=top+rows*unit
    text(16,axisY+15,11,"#b29cbf","X")
    for(offset in 0 until cols) {
        val wx=originX+offset
        if(Math.floorMod(wx,32)!=0) continue
        val sx=margin+offset*unit
        line("""<path d="M$sx $axisY v5" stroke="#9382aa" fill="none"/>""")
        line("""<text x="$sx" y="${axisY+15}" text-anchor="middle" font-family="monospace" font-size="11" fill="#c9bbdb">$wx</text>""")
    }
    span(48,552,11,11,"#234854")
    text(68,562,13,"#d2bccc","Gallery air: $carved")
    span(280,552,11,11,"#f5bc80")
    text(300,562,13,"#d2bccc","Lumen pocket")
    span(480,552,11,11,"#d99ac9")
    text(500,562,13,"#d2bccc","Shallow crust potential: $crust cells")
    line("</svg>")
    Files.writeString(output,svg.toString())
    println("REGION_SVG_PASS: ${cols*rows} cells, carved=$carved, crust=$crust. Developer diagnostic, not gameplay.")
}
