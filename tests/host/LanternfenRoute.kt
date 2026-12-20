// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/** Drive the actual simulation. Emit input for the production C++ instance builder. */
fun main(args:Array<String>) {
    // Each touch point has one role across defense, attack and claim.
    fun combat(verb:Int)=WaterRoad(IntArray(28).apply { this[0]=verb; this[10]=1 },1)
    val targets=listOf(11,12,13,31).map(::combat)
    for (i in 0..100) {
        val point=i/100f
        check(targets.count { it.accepts(point) }==1)
        check(targets[if (i<40) 0 else if (i>60) 1 else 2].accepts(point))
    }
    check(targets.none { it.accepts(Float.NaN) || it.accepts(-.01f) || it.accepts(1.01f) })
    println("REGENT_TOUCH_ZONES_PASS")
    val dir=File(args.single()).apply { mkdirs() }
    fun snapshot(label:String):Sandbox {
        val bytes=File(dir,"$label.vspr").readBytes()
        val view=Sandbox.decode(bytes)
        check(view.encode().contentEquals(bytes))
        val sampled=File(dir,"$label.tiles").readBytes()
        check(sampled.size==4096)
        val start=if(label=="spire" || label.startsWith("west-")) floor(view.x).toInt()-32 else -32
        for(i in sampled.indices)
            check(view.tile(i%64+start,i/64-22).ordinal==sampled[i].toInt()) { "$label viewport mismatch at $i" }
        return view
    }
    var world=snapshot("surface")
    val spring=Lanternfen.spill(world.seed)
    val motion=MosskipperMotion()
    val bg=LumenQuadBatch(512)
    val fg=LumenQuadBatch(1536,reserveForHud=320)
    repeat(5000) { fg.rect(1f,1f,2f,2f,-1) }
    check(fg.count==1216 && fg.dropped==3784)
    fg.fen(FenArt.REGENT,1,0f,0f,44f,48f)
    fg.surveyor(0,1f,1f,28f,false)
    fg.text(LumenUiAtlas.bake(),"Guard",0f,0f,14f,-1,LumenQuadBatch.FLAG_CRITICAL)
    check(fg.count==1223 && (1216 until fg.count).all {fg.flags[it] and LumenQuadBatch.FLAG_CRITICAL != 0})
    fg.clear()
    val stride=SurveyorStride()
    fun capture(name:String,w:Int=800,h:Int=360,u:Float=28f,old:Boolean=false) {
        val state=when(name) {"bindings","fold","before" -> "surface"; else -> name}
        val packet=ByteBuffer.wrap(File(dir,"$state.road").readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val road=WaterRoad(IntArray(28){packet.int},1)
        val cols=ceil(w/u).toInt()+4
        val rows=ceil(h/u).toInt()+4
        val left=floor(world.x).toInt()-cols/2
        val top=floor(world.y).toInt()-rows/2
        val ox=w/2f+(left-world.x).toFloat()*u
        val oy=h/2f+(top-world.y).toFloat()*u
        val day=((sin(2*PI*world.dayPhase)+1)*.5).toFloat()
        val datum=world.groundElevation(Lanternfen.spill(world.seed))
        val strata=checkNotNull(StrataWindow().sample(world,left,cols))
        val light=CaveLight.sample(world,left,top,cols,rows,placedOnly=true)
        val raw=IntArray(cols*rows){world.tile(left+it%cols,top+it/cols).ordinal}
        val ore=ByteArray(raw.size){OreVisibility.appearance(world,light,left+it%cols,top+it/cols)}
        val cells=PrismaTerrainBuffer().prepare(raw,ore)
        val lit=PrismaVisibilityMask(BooleanArray(raw.size){light.at(left+it%cols,top+it/cols)>0})
        val tick=world.clockTicks
        val animals=Wildlife.nearby(world)
        val moves=motion.observe(world,animals,false)
        val gait=stride.observe(world,false)
        val rain=world.weatherAt(floor(world.x).toInt())==Weather.RAIN
        bg.clear(); fg.clear()
        val biome=RegionClimate.at(floor(world.x).toInt())
        if(old || biome!=Biome.LANTERNFEN) {
            bg.moon(w*.78f,h*.19f,u,day.toDouble())
            bg.stars(w,h,1f,1f-day*.76f)
            bg.skyline(w,h,world.x,day)
        } else Lanternfen.vista(bg,w,h,u,world.x,world.y,left,top,cols,cells,world.seed,datum,day,tick,true,rain)
        for(i in 0 until cols) {
            val x=floor(ox+i*u)
            val y=floor(oy+(strata.elevation(i)-top)*u)
            if(y<h) bg.rect(x,y,x+u+1,h.toFloat(),0xc8181229.toInt())
        }
        if(!old) Lanternfen.shadow(fg,cells,cols,left,top,light,strata,ox,oy,u,w,h)
        for(i in cells.indices) {
            if(cells[i]!=Tile.MOSS.ordinal || i<cols || cells[i-cols]!=0) continue
            val x=left+i%cols
            val y=top+i/cols
            if(!old && road.occupies(x,y)) continue
            val reed=FenSurface.reed(x,y,strata.elevation(i%cols),true,true)
            val tx=ox+i%cols*u
            val ty=oy+i/cols*u
            if(old && reed>=0) {
                val sway=WickReedSway.angleDegrees(tick,0.0,x,y,reed,true)
                val tipX=tx+u*.5f+sway*.04f*u
                fg.rect(tx+u*.46f,ty-u*.48f,tx+u*.54f,ty+u*.04f,0xff7cb092.toInt())
                fg.rect(tipX-u*.09f,ty-u*.56f,tipX+u*.09f,ty-u*.38f,0xfff2d28a.toInt())
            } else if(reed>=0) fg.fen(FenArt.REED,reed+(((tick/12+x) and 1).toInt()),tx,ty-u,u,u)
            else if(!old && (x+y)%3!=0) fg.fen(FenArt.REED,3+Math.floorMod(x*31+y,3),tx,ty-u*.68f,u,u*.68f)
        }
        for(a in animals) {
            val x=w/2f+(moves.visualX(a,tick)+.5-world.x).toFloat()*u
            val y=h/2f+(a.ground-world.y).toFloat()*u
            if(x !in -u..w+u || y !in -u..h+u) continue
            if(!old) Lanternfen.animal(fg,a,moves,null,world.x,x,y,u,tick,0.0,true)
            else {
                fg.rect(x-u*.26f,y-u*.30f,x+u*.26f,y,0xff74b889.toInt())
                fg.rect(x-u*.18f,y-u*.40f,x-u*.06f,y-u*.28f,0xff1b1429.toInt())
                fg.rect(x+u*.06f,y-u*.40f,x+u*.18f,y-u*.28f,0xff1b1429.toInt())
            }
        }
        if(!old) road.encode(fg,w/2f,h/2f,world.x,world.y,u,datum,tick)
        fg.surveyor(SurveyorAnimation.frame(tick,name=="walk",!world.isGrounded,false,true),w/2f,h/2f,u,false)
        if(!old) Lanternfen.pick(fg,w/2f,h/2f,u,false,world.ownsMossboundPick,gait,0f,true)
        if(old) for(i in raw.indices) {
            val col=i%cols; val row=i/cols
            val depth=top+row-strata.elevation(col)
            // This surface comparison has no placed lamps.
            if(depth<=0) continue
            val exposed=raw[i]==0 || PrismaAtlas.hasAirNeighbor(raw,cols,rows,col,row)
            val alpha=((if(exposed) 185 else 210)*(depth/7f).coerceAtMost(1f)).toInt()
            fg.rect(floor(ox+col*u),floor(oy+row*u),ceil(ox+(col+1)*u),ceil(oy+(row+1)*u),(alpha shl 24) or 0x0b0918)
        }
        Lanternfen.rain(fg,RainWindow.sample(world,left,cols),RasterIndex.build(raw,cols,rows,world,left,top),
            64,w,h,1f,tick,world.x,world.y,u,left,top)
        if(!old && name!="bindings" && road.verb!=0)
            road.hud(fg,LumenUiAtlas.bake(),10f,67f,310f,48f)
        if(name=="bindings") {
            // Native UI glyphs and world art share one draw, never a texture.
            fg.rect(0f,0f,60f,80f,0xff000000.toInt(),LumenQuadBatch.FLAG_CRITICAL)
            fg.text(LumenUiAtlas.bake(),"A",2f,2f,14f,-1,LumenQuadBatch.FLAG_CRITICAL)
            check(fg.flags[fg.count-1]==(3 or LumenQuadBatch.FLAG_CRITICAL))
            fg.fen(FenArt.FALL,0,24f,2f,24f,72f)
            check(fg.flags[fg.count-1]==4)
        }
        val b=ByteBuffer.allocate(64+3*cells.size+68*(bg.count+fg.count)).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(cols).putInt(rows).putFloat(ox).putFloat(oy).putFloat(u).putInt(w).putInt(h)
        b.putInt(biome.topColor).putInt(biome.horizon).putFloat(day)
        for(i in cells.indices) {
            val x=i%cols; val y=i/cols
            val mat=PrismaAtlas.renderMaterial(cells,cols,rows,x,y,lit)
            if(raw[i]==4 && ore[i]==OreVisibility.HIDDEN) check(mat==3)
            val id=if(mat==0) -1 else PrismaAtlas.terrainId(mat,PrismaAtlas.mask(cells,cols,rows,x,y,lit),
                PrismaAtlas.variant(left+x,top+y,mat))
            b.putShort(id.toShort())
        }
        for(i in cells.indices) {
            val x=i%cols; val y=top+i/cols
            b.put((light.at(left+x,y) or if(y>strata.elevation(x)) 128 else 0).toByte())
        }
        for(batch in listOf(bg,fg)) {
            check(batch.dropped==0 && batch.attempted==batch.count+batch.culled)
            b.putInt(batch.count)
            repeat(batch.count){i->
                repeat(16){b.putFloat(batch.floats[i*16+it])}
                b.putInt(batch.flags[i])
            }
        }
        File(dir,"$name.stream").writeBytes(b.array().copyOf(b.position()))
        println("$name tick=$tick rain=$rain bg=${bg.count} fg=${fg.count} dropped=0 bytes=${b.position()}")
    }
    for(a in FenArt.entries) check(a.x>=2 && a.x+(a.w+4)*a.frames-4<=510 && a.y+a.h<=510)
    val blocked=intArrayOf(0,1,0,3)
    check(Lanternfen.impact(blocked,1,-1,0,-1)==0)
    check(Lanternfen.impact(blocked,1,-1,0,-2)==Int.MIN_VALUE)
    check(Lanternfen.impact(blocked,1,-1,1,0)==Int.MIN_VALUE)
    fg.fen(FenArt.FALL,6,0f,0f,1f,1f)
    check(fg.count==0 && fg.culled==1)
    fg.artReady=false
    fg.fen(FenArt.FALL,0,0f,0f,1f,1f)
    check(fg.count==0)
    val wildlife=Wildlife.nearby(world)
    val threat=wildlife.first().copy(species=Species.GLASSBACK,intent=Intent.WARN)
    Lanternfen.animal(fg,threat,motion.observe(world,wildlife,false),null,world.x,
        10f,10f,10f,world.clockTicks,0.0,false)
    check(fg.count>=2 && (0 until fg.count).all { fg.flags[it]==LumenQuadBatch.TEX_SOLID })
    fg.artReady=true
    capture("before",old=true)
    capture("surface")
    capture("bindings")
    capture("fold",740,800,32f)
    val y=world.groundElevation(spring)
    fun impact():Int {
        val column=IntArray(10){world.tile(spring,y-5+it).ordinal}
        return Lanternfen.impact(column,1,y-5,0,y-4)
    }
    check(impact()==y)
    world=snapshot("walk")
    capture("walk")
    check(floor(world.x).toInt()==spring)
    world=snapshot("mined")
    check(impact()==y+1)
    capture("mined")
    world=snapshot("restored")
    check(impact()==y)
    capture("restored")
    world=snapshot("clear")
    check(world.weatherAt(spring)!=Weather.RAIN)
    capture("clear")
    for(name in listOf("vault","warning","impact","opening","thorn","heart","claim","mill","night","hook","spire")) {
        world=snapshot(name)
        capture(name)
    }
    for(site in listOf("engine","orchard","leat")) for(time in listOf("before","after","night")) {
        val name="west-$site-$time"
        world=snapshot(name)
        capture(name)
    }
}
