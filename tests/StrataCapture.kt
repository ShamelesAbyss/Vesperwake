// SPDX-License-Identifier: Apache-2.0
// Host-only adapter. The atlas copy is local to the test. No Android transport claim.
package com.shamelessabyss.vesperwake
import android.graphics.*
import com.shamelessabyss.vesperwake.core.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.io.File
import java.util.concurrent.FutureTask

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StrataCapture {
    @Test fun frames() {
        val output=File(requireNotNull(System.getProperty("shale.output"))).apply { mkdirs() }
        val assets=RuntimeEnvironment.getApplication().assets
        val task=FutureTask { val bank=EidolithTerrainTileBank.prepare(assets).pixels(); val bmp=Bitmap.createBitmap(384,360,Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(bank)
            val rgba=ByteArray(384*360*4)
            for(i in 0 until 384*360) {
                val c=bmp.getPixel(i%384,i/384)
                rgba[4*i]=Color.red(c).toByte(); rgba[4*i+1]=Color.green(c).toByte()
                rgba[4*i+2]=Color.blue(c).toByte(); rgba[4*i+3]=Color.alpha(c).toByte()
            }
            File(requireNotNull(System.getProperty("shale.source"))).writeBytes(rgba) }
        Thread(task).start()
        task.get()
        verifyPrismaAtlasPainting(assets)
        println("PASS logical color fixture, Canvas direct, cached, concealed, revealed and restored")
        var world=Sandbox.begin(8)
        repeat(20) { world.tick() }
        val x=kotlin.math.floor(world.x).toInt()
        val y=world.groundElevation(x)
        val w=34; val h=22
        val u=24f
        val bitmap=Bitmap.createBitmap((w-2)*24,(h-2)*24,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bitmap)
        val atlas=SpriteAtlas(assets)
        val gpu=File(requireNotNull(System.getProperty("shale.bank")))
        if(gpu.exists()) {
            val rgba=java.nio.ByteBuffer.wrap(gpu.readBytes())
            val field=SpriteAtlas::class.java.getDeclaredField("textures").apply { isAccessible=true }
            @Suppress("UNCHECKED_CAST") val textures=field.get(atlas) as MutableMap<String,Bitmap>
            val terrain=textures.getValue(PrismaAtlas.TERRAIN_ASSET).copy(Bitmap.Config.ARGB_8888,true)!!
            val bank=Bitmap.createBitmap(384,360,Bitmap.Config.ARGB_8888)
            for(i in 0 until 384*360) {
                val r=rgba.get().toInt() and 255; val g=rgba.get().toInt() and 255
                val b=rgba.get().toInt() and 255; val a=rgba.get().toInt() and 255
                bank.setPixel(i%384,i/384,Color.argb(a,r,g,b))
            }
            for(id in 96..143) {
                val box=PrismaAtlas.terrain(id)
                val pixels=IntArray(576)
                bank.getPixels(pixels,0,24,id%16*24,id/16*24,24,24)
                terrain.setPixels(pixels,0,24,box.left,box.top,24,24)
            }
            textures[PrismaAtlas.TERRAIN_ASSET]=terrain
        }
        val painter=TerrainSpritePainter(atlas)
        val direct=TerrainSpritePainter(atlas,maxBitmapBuildsPerFrame=0)
        val art=FieldArt(atlas)
        val sky=SkylinePainter()
        val curtain=CavernCurtainPainter()
        val strata=CaveStrataPainter()
        val moon=MoonCrescentPainter()
        val buffer=PrismaTerrainBuffer()
        var hidden=0
        val times=mutableListOf<Long>()
        fun frame(dx:Int,dy:Int,name:String) {
            val left=x-17+dx; val top=y-9+dy
            val light=CaveLightWindow(placedOnly=true).sample(world,left,top,w,h)
            val raw=IntArray(w*h) { world.tile(left+it%w,top+it/w).ordinal }
            val ore=ByteArray(w*h) { i ->
                if(raw[i]==Tile.LUMEN.ordinal) OreVisibility.appearance(world,light,left+i%w,top+i/w) else 0
            }
            val visible=PrismaVisibilityMask(BooleanArray(w*h){ light.at(left+it%w,top+it/w)>0 })
            val cells=buffer.prepare(raw,ore)
            for(i in cells.indices) if(raw[i]==Tile.LUMEN.ordinal && ore[i]==OreVisibility.HIDDEN) {
                check(cells[i]==Tile.STONE.ordinal); hidden++
            }
            val climate=RegionClimate.at(x+dx)
            val layers=checkNotNull(StrataWindow().sample(world,left,w))
            // Host bridge only. Pass the resolved halo, never raw ore, to AURORA.
            val mode=System.getProperty("aurora.mode")
            val number=times.size+1
            val request=java.nio.ByteBuffer.allocate((4+w*h)*4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            request.putInt(left).putInt(top).putInt(w).putInt(h)
            for(i in cells.indices) {
                val column=i%w
                val depth=(top+i/w-layers.elevation(column)).coerceIn(-128,127)
                request.putInt(cells[i] or ((depth and 255) shl 8) or
                    (RegionClimate.at(left+column).ordinal shl 16))
            }
            val snapshot=File(output,"frame-$number.bin")
            if(mode=="export") snapshot.writeBytes(request.array())
            val overlay=if(mode=="compare") {
                check(snapshot.readBytes().contentEquals(request.array()))
                val pixelData=File(output,"layer-$number.bin").readBytes()
                check(pixelData.size==768*480*4)
                val ints=IntArray(768*480)
                java.nio.ByteBuffer.wrap(pixelData).order(java.nio.ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(ints)
                Bitmap.createBitmap(ints,768,480,Bitmap.Config.ARGB_8888)
            } else null
            val gleam=Paint()
            fun draw(p:TerrainSpritePainter) {
                val bg=Paint().apply { shader=LinearGradient(0f,0f,0f,480f,climate.topColor,climate.horizon,Shader.TileMode.CLAMP) }
                canvas.drawRect(0f,0f,768f,480f,bg)
                moon.draw(canvas,593f,94f,u,.25)
                art.stars(canvas,768,480,1f,.7f)
                sky.draw(canvas,768,480,BiomeSkyline.LANTERNFEN,x+dx.toDouble(),.25f,world.clockTicks)
                strata.draw(canvas,layers,-u,-(top+1)*u,u)
                curtain.draw(canvas,raw,layers,top,-u,-u,u,climate)
                val start=System.nanoTime()
                p.draw(canvas,cells,w,h,left,top,-u,-u,u,visibility=visible)
                if(overlay!=null) canvas.drawBitmap(overlay,0f,0f,null)
                if(p===painter) times.add(System.nanoTime()-start)
                for(i in cells.indices) {
                    val col=i%w; val row=i/w
                    val level=light.at(left+col,top+row)
                    if(level>0 && (raw[i]!=0 || top+row>3)) {
                        gleam.color=(level*17 shl 24) or 0x9b5ce9
                        canvas.drawRect((col-1)*u,(row-1)*u,col*u+1,row*u+1,gleam)
                    }
                }
                art.surveyorAnimation(world.clockTicks,name=="walk",!world.isGrounded,
                    name=="cut-after",true)
                art.surveyor(canvas,(world.x.toFloat()-left-1)*u,(world.y.toFloat()-top-1)*u,u,false)
            }
            draw(painter)
            val ref=bitmap.copy(Bitmap.Config.ARGB_8888,false)!!
            draw(direct)
            check(ref.sameAs(bitmap)) { "pan drift $dx $dy" }
            check(painter.bitmapBuilds<=2 && painter.cachedBytes<=PrismaAtlas.DEFAULT_CACHE_BYTES)
            if(name.isNotEmpty()) File(output,(if(overlay!=null) "aurora-" else if(gpu.exists()) "shale-" else "stock-")+name+".png").outputStream().use {
                ref.compress(Bitmap.CompressFormat.PNG,100,it)
            }
            File(output,(if(overlay!=null) "aurora-" else if(gpu.exists()) "new-" else "old-")+"pan-"+times.size+".png").outputStream().use {
                ref.compress(Bitmap.CompressFormat.PNG,100,it)
            }
            if(mode!=null && name in setOf("surface","cut-before","descent","cave","light-shift")) {
                // Repeat the draw at two transforms. Keep the world and overlay on one grid.
                val prefix=if(overlay==null) "before" else "after"
                for(scale in listOf(.5f,1.5f)) {
                    val token=canvas.save()
                    canvas.drawColor(Color.BLACK)
                    canvas.scale(scale,scale)
                    if(scale>1f) canvas.translate(-128f,-80f)
                    draw(direct)
                    val width=if(scale<1f) 384 else 768
                    val shot=Bitmap.createBitmap(bitmap,0,0,width,width*5/8)
                    val label=if(scale<1f) "phone" else "zoom"
                    File(output,"$prefix-$name-$label.png").outputStream().use {
                        shot.compress(Bitmap.CompressFormat.PNG,100,it)
                    }
                    check(shot.getPixel(width/2,width*5/16)!=Color.BLACK)
                    if(shot!==bitmap) shot.recycle()
                    canvas.restoreToCount(token)
                }
            }
            overlay?.recycle()
            ref.recycle()
        }
        frame(0,0,"surface")
        val start=world.encode()
        val playerX=world.x
        val playerY=world.y
        repeat(8) { world.tick(Input(move=1)) }
        check(world.x>playerX)
        frame(0,0,"walk")
        world.tick(Input(jump=true))
        repeat(9) { world.tick() }
        check(world.y<playerY && !world.isGrounded)
        frame(0,0,"jump")
        world=Sandbox.decode(start)
        check(world.workMine(x,y)==MineResult.MINED)
        frame(0,0,"mined")
        val save=world.encode()
        world=Sandbox.decode(save)
        check(world.count(Tile.MOSS)==1 && world.tile(x,y)==Tile.AIR)
        repeat(32) { i ->
            frame(i/3,i,when(i) {0->"reopened"; 7->"descent"; 17->"cave"; 26->"deep"; else->""})
        }
        check(hidden>0 && world.encode().contentEquals(save))
        var restoredStone=false
        for(depth in 1..8) {
            repeat(32) { world.tick() }
            val tile=world.tile(x,y+depth)
            if(tile==Tile.STONE) frame(0,depth,"cut-before")
            val had=world.count(tile)
            var result=MineResult.WORKING
            repeat(45) {
                if(result==MineResult.WORKING) { world.tick(); result=world.workMine(x,y+depth) }
            }
            check(result==MineResult.MINED) { "depth=$depth tile=$tile result=$result y="+world.y }
            check(world.count(tile)==had+1)
            if(tile==Tile.STONE) {
                frame(0,depth,"cut-after")
                val reopened=Sandbox.decode(world.encode())
                check(reopened.tile(x,y+depth)==Tile.AIR && reopened.count(tile)==had+1)
                check(world.place(x,y+depth,Tile.STONE))
                check(world.count(Tile.STONE)==had && world.tile(x,y+depth)==Tile.STONE)
                restoredStone=Sandbox.decode(world.encode()).tile(x,y+depth)==Tile.STONE
                frame(0,depth,"placed")
                val beforeLight=CaveLightWindow(true).sample(world,x-4,y,9,12)
                val actorY=kotlin.math.floor(world.y).toInt()
                world.tick(Input(jump=true))
                repeat(10) { world.tick() }
                val afterLight=CaveLightWindow(true).sample(world,x-4,y,9,12)
                check(beforeLight.at(x,actorY)!=afterLight.at(x,actorY))
                frame(0,depth,"light-shift")
                println("Stone mined and reopened at depth="+depth)
                break
            }
        }
        check(restoredStone && world.count(Tile.STONE)==0 && times.size==40)
        println("PASS frames="+times.size+" hidden="+hidden+" builds="+painter.totalBitmapBuilds+" cache="+painter.cachedBytes+" medianNs="+times.sorted()[times.size/2])
        painter.close(); direct.close(); atlas.close()
    }
}
