// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import com.shamelessabyss.vesperwake.core.Biome
import java.util.UUID
import kotlin.math.floor

/** Detached Tiny expedition. Only walking changes this world. Both native
 * ownership and the chart's transient memory are discarded on reopen. */
internal object MasonJourney {
    fun verify(runner:Instrumentation):String {
        var rt=EidolithNativeRuntime()
        try {
            check(rt.start())
            val id=0x3535353535353535L
            val birth=checkNotNull(rt.forgeBirth(21,UUID(id,id),0,1,null,IntArray(24),1))
            var sid=rt.worldDecode(birth)
            check(sid>0)
            val pose=DoubleArray(3)
            val meta=LongArray(4)
            val alerts=mutableListOf<String>()
            var chart=NightChart { alerts.add(it) }
            var survey=SitePage()
            var skyline=HorizonWindow()
            fun walk(n:Int,axis:Double) {
                repeat(n) { check(rt.worldStepTick(axis,false,pose,meta)>=0) }
                check(meta[2] and 1L!=0L)
            }
            fun page(n:Int,tag:Int=RootsPanel.QUERY)=IntArray(28).also {
                check(rt.waterRoad(sid,n,0,tag,it)==0)
            }
            fun observe():WaterRoad {
                val cx=floor(pose[0]).toInt()
                val cy=floor(pose[1]).toInt()
                val way=page(SitePage.PAGE)
                check(way[0]==SitePage.MAGIC)
                if(way[1]==0)check(way.drop(2).all { it==0 })
                val notes=checkNotNull(survey.sample(sid,meta[0]) { way.copyInto(it); true })
                val marks=skyline.sample(sid,meta[0],cx,meta[1],notes.mask) {
                    rt.waterRoad(sid,HorizonWindow.PAGE,0,RootsPanel.QUERY,it)==0
                }
                val road=WaterRoad(page(0,0),sid,page(0,0x574c4431),sites=notes,landmarks=marks)
                check(road.surfaceVisible(pose[1]))
                val raster=ByteArray(2*27*17)
                check(rt.worldSampleViewport(cx-13,cy-8,27,17,raster,true)==27*17)
                chart.observe(sid,meta[0],pose[0],pose[1],meta[1],cx-13,cy-8,27,17,
                    IntArray(27*17){raster[it].toInt() and 7},raster,null,null,null,emptyList(),
                    null,road,Biome.LANTERNFEN,24f,16f)
                check(chart.notes===notes && chart.sites.size==Integer.bitCount(way[1]))
                return road
            }
            fun drawing(road:WaterRoad):String {
                val site=checkNotNull(chart.currentSite)
                check(site.code=='1' && site.x == -22 && site.y == -9)
                val mark=checkNotNull(chart.pennant(SiteClue.FIR))
                check(mark.known && mark.bearing==0 && mark.socket==1 && !mark.restored)
                val plan=MasonFolio.recover(chart.notes,road.landmarks).single()
                check(plan.origin==site && plan.drawing.name=="Fir bough lodge")
                val desk=checkNotNull(BuildWindow.read { page(it) })
                val (x,y)=checkNotNull(plan.anchor(desk))
                check(x==site.x && y==site.y-1)
                val p=plan.drawing
                val quote=desk.preview(desk.plan(p,x-p.width/2,y-p.height+1))
                // Fresh hands have no supplies. Knowing the plan grants no free construction.
                check(quote.short==20 && quote.words.isEmpty() && quote.remaining.contentEquals(p.cost()))
                return p.share()
            }

            walk(30,0.0)
            val sight=observe()
            val fir=checkNotNull(chart.pennant(SiteClue.FIR))
            check(!fir.known && fir.bearing == -1 && chart.x==45)
            check(chart.followClue(checkNotNull(chart.notes),SiteClue.FIR) && chart.clueBearing=="Flag W")
            val batch=LumenQuadBatch(512)
            LandmarkPaint.draw(batch,listOf(fir),480f,270f,pose[0],pose[1],24f,meta[0],1f,false,8192)
            check(batch.count in 6..96 && batch.dropped==0 && batch.attempted==batch.count)
            check(MasonFolio.recover(chart.notes,sight.landmarks).isEmpty())
            walk(585,-1.0)
            val near=observe()
            check(chart.x==fir.x+5 && chart.sites.isEmpty() && alerts.isEmpty())
            check(MasonFolio.recover(chart.notes,near.landmarks).isEmpty())
            walk(1,-1.0)
            observe()
            val mapped=meta[0]
            check(mapped==616L && chart.clue==null && chart.x==fir.x+4)
            check(chart.discovery(sid,mapped)?.title=="Moonfir Grove" && alerts.single().contains("Moonfir Grove"))
            walk(40,-1.0)
            val save=checkNotNull(rt.worldEncode())
            val plan=drawing(observe())
            check(save.contentEquals(rt.worldEncode()))

            runner.runOnMainSync { rt.close() }
            rt=EidolithNativeRuntime()
            check(rt.start())
            sid=rt.worldDecode(save)
            check(sid>0 && save.contentEquals(rt.worldEncode()))
            check(rt.worldReadSnapshot(pose,IntArray(6),meta)==0 && meta[0]==656L)
            chart=NightChart { alerts.add(it) }
            survey=SitePage()
            skyline=HorizonWindow()
            check(drawing(observe())==plan && chart.discovery(sid,meta[0])==null)
            walk(73,1.0)
            observe()
            check(chart.currentSite==null && chart.sites.single().code=='1')
            walk(73,-1.0)
            check(drawing(observe())==plan && chart.discovery(sid,meta[0])==null)
            check(alerts.size==1 && meta[0]==802L)
            return "MASON_JNI_PASS seed=21 tick=$mapped drawing=20 cold=1 alerts=${alerts.size}"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
