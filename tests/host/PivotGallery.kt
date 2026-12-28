// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.PrismaAtlas
import com.shamelessabyss.vesperwake.core.SurveyorStride
import java.awt.image.BufferedImage
import java.io.File
import java.util.UUID
import java.util.zip.GZIPInputStream
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.roundToInt

// Headless art proof. Compile alongside the game Kotlin sources, then run
// PivotGalleryKt from the repository root with the output PNG path.
// No Android window, gameplay state, or Vulkan timing is simulated here.
private fun atlas(dyes:String):IntArray {
    val src=ImageIO.read(File("app/src/main/assets/"+PrismaAtlas.SURVEYOR_ASSET))
    val hero=checkNotNull(HeroIdentity.decode(UUID(0,76).toString(),"1|"+dyes+"Surveyor"))
    check(src.width==PrismaAtlas.SURVEYOR_WIDTH && src.height==PrismaAtlas.SURVEYOR_HEIGHT)
    val w=TrailSheet.WIDTH
    val page=IntArray(w*TrailSheet.HEIGHT)
    src.getRGB(0,0,src.width,src.height,page,0,w)
    for(y in 0 until BlightSheet.HEIGHT) BlightSheet.pixels.copyInto(page,
        (y+BlightSheet.Y)*w+BlightSheet.X,y*BlightSheet.WIDTH,(y+1)*BlightSheet.WIDTH)
    for(id in 0 until PrismaAtlas.SURVEYOR_COUNT) {
        val r=PrismaAtlas.surveyor(id)
        val argb=src.getRGB(r.left,r.top,32,48,null,0,32)
        HeroPixels.tailor(argb,id,hero)
        for(y in 0..47)argb.copyInto(page,(r.top+y)*w+r.left,y*32,y*32+32)
    }
    val rgba=TrailSheet.rgba(page)
    for(i in page.indices){
        fun byte(k:Int)=rgba[4*i+k].toInt() and 255
        check(page[i]==(byte(3).shl(24) or byte(0).shl(16) or byte(1).shl(8) or byte(2)))
    }
    return page
}

private const val W=112
private const val H=84
private const val floorY=75
private val gear:IntArray by lazy{
    val a=IntArray(1280*512)
    for(v in Regex("0x([0-9a-fA-F]{8})").findAll(File("app/src/main/cpp/arsenal_cells.inc").readText())) {
        val n=v.groupValues[1].toLong(16).toInt()
        a[n ushr 12]=0xff000000.toInt() or (((n ushr 8) and 15)*0x110000) or (((n ushr 4) and 15)*0x1100) or ((n and 15)*17)
    }
    check(a.count{it!=0}>5000)
    a
}
private val fen by lazy {
    val file=File("app/src/main/assets/prisma/lanternfen.rgba.gz")
    val rgba=GZIPInputStream(file.inputStream()).use { it.readBytes() }
    check(rgba.size==512*512*4)
    IntArray(512*512) { i ->
        fun byte(k:Int)=rgba[4*i+k].toInt() and 255
        byte(3).shl(24) or byte(0).shl(16) or byte(1).shl(8) or byte(2)
    }
}

private var peak=0
private val weapons=listOf(0,1,2,13,14,15,16,23,26,27,28)
private fun item(id:Int)=if(id==0)0 else 1 shl(id-1)
private val mask=weapons.sumOf(::item)

// Use the actual foreground batch, including the ordinary unarmed pick.
private fun sprite(hero:IntArray,pose:TrailPose,left:Boolean,worn:Int,foundry:Boolean=true):IntArray {
    val b=LumenQuadBatch(128,64)
    val cy=floorY-22
    b.artReady=foundry
    val y=cy.toFloat()
    val x=W/2f
    b.surveyor(0,x,y,32f,left,pose)
    check(b.dropped==0 && b.count==1)
    val root=RootsPanel(0,IntArray(28).apply{this[7]=70},IntArray(0),IntArray(0),worn=worn)
    val holding=root.outfit(b,x,y,32f,left,0,false,pose=pose)
    check(holding==(!pose.recurve && worn and mask!=0))
    if(!holding && foundry && !pose.combat) Lanternfen.pick(b,x+(if(left)-pose.handX else pose.handX),
        y+pose.handY,32f,left,false,SurveyorStride.Pose.NEUTRAL,0f,true)
    peak=maxOf(b.count,peak)
    check(b.dropped==0 && b.count<=64){"$pose dropped equipment $worn"}
    val art=IntArray(W*H)
    val f=b.floats
    for(q in 0 until b.count) {
        val k=q*16
        val l=if(left)W-(W-f[k]).roundToInt() else f[k].roundToInt()
        val t=f[k+1].roundToInt()
        val r=if(left)W-(W-f[k+2]).roundToInt() else f[k+2].roundToInt()
        val bottom=f[k+3].roundToInt()
        val kind=b.flags[q] and 255
        val full=if(kind==2)TrailSheet.WIDTH else 512
        val u0=(f[k+4]*full).roundToInt()
        val v0=(f[k+5]*(if(kind==2)TrailSheet.HEIGHT else 512)).roundToInt()
        val u1=(f[k+6]*full).roundToInt()
        if(q==0)check(v0==TrailSheet.top(pose) && minOf(u0,u1)==TrailSheet.left(pose))
        val color=(f[k+11]*255).roundToInt().shl(24) or (f[k+8]*255).roundToInt().shl(16) or
            (f[k+9]*255).roundToInt().shl(8) or (f[k+10]*255).roundToInt()
        for(py in t until bottom)for(px in l until r) {
            val dx=if(u0>u1)r-px-1 else px-l
            val u=minOf(u0,u1)+((dx+.5)*abs(u1-u0)/(r-l)).toInt()
            val v=v0+py-t
            val c=when(kind) {
                LumenQuadBatch.TEX_SURVEYOR -> hero[v*full+u]
                LumenQuadBatch.TEX_SCENE -> if(u>=512)gear[v*1280+u-512]
                    else fen[(v0+((py-t+.5)*FenArt.PICK.h/(bottom-t)).toInt())*512+u]
                0 -> color
                else -> error("Unexpected texture $kind")
            }
            if(c ushr 24==0)continue
            val rel=if(left) W-1-px else px
            if(q>0 && rel in (W/2+pose.headX)..(W/2+pose.headX+9) &&
                    py in (cy-14+pose.headY)..(cy-11+pose.headY)) {
                error("$pose visor obscured by $worn, scene atlas $foundry")
            }
            check(py in 0 until floorY && px in 0 until W){"$pose clip at $px,$py, kit $worn"}
            val i=py*W+px
            art[i]=if(art[i]!=0 && (c ushr 24)<255)over(art[i],c) or 0xff000000.toInt() else c
        }
    }
    check((0 until W).any { art[(floorY-1)*W+it]!=0 })
    return art
}

private fun over(a:Int,b:Int):Int {
    val alpha=b ushr 24
    if(alpha==255)return b and 0xffffff
    var out=0
    for(k in 0..16 step 8)out=out or ((((a ushr k and 255)*(255-alpha)+(b ushr k and 255)*alpha+127)/255) shl k)
    return out
}

private val glyphs=mapOf(
    '0' to "75557",'1' to "26227",'2' to "71747",'3' to "71717",'4' to "55711",
    '5' to "74717",'6' to "74757",'7' to "71122",'8' to "75757",'9' to "75717",
    'A' to "25755",'B' to "65656",'C' to "34443",'D' to "65556",'E' to "74647",'F' to "74644",
    'G' to "34553",'H' to "55755",'I' to "72227",'J' to "11152",'K' to "55655",
    'L' to "44447",'M' to "57755",'N' to "57775",'O' to "25552",'P' to "65644",
    'R' to "65655",'S' to "34716",'T' to "72222",'U' to "55557",'V' to "55552",
    'W' to "55775",'X' to "55255",'Y' to "55222",'Z' to "71247",' ' to "00000",'-' to "00700")
private class Paper(val width:Int,val height:Int) {
    val pixels=IntArray(width*height){0x151529}
    fun fill(l:Int,t:Int,w:Int,h:Int,c:Int) {
        for(y in t until t+h)pixels.fill(c,y*width+l,y*width+l+w)
    }
    fun text(x:Int,y:Int,msg:String,ink:Int) {
        for((i,c) in msg.withIndex())for((row,v) in glyphs.getValue(c).withIndex())
            for(j in 0..2)if(v.digitToInt() and (4 shr j)!=0)fill(x+i*4+j,y+row,1,1,ink)
    }
    fun row(y:Int,msg:String,second:Boolean){
        val gold=if(second)0xf5b789 else 0x8ee7d8
        fill(0,y,width,14,0x16172c)
        text(10,y+4,msg,gold)
        val a=10+msg.length*4+9
        fill(a,y+6,width-a-9,1,0x453751)
        for(c in listOf(a,width-12)){
            fill(c,y+5,3,3,0x8c5b5c)
            fill(c+1,y+6,1,1,gold)
        }
    }
    fun panel(x:Int,y:Int,sprite:IntArray,second:Boolean) {
        val a=if(second)0x262344 else 0x202343
        val sky=if(second)0xe99979 else 0x85bac1
        for(row in 0 until H){
            var color=0
            for(k in 0..16 step 8)color=color or ((((a shr k and 255)*(H-row)+(sky shr k and 255)*row)/H) shl k)
            fill(x,y+row,W,1,color)
        }
        for(i in 0..11) {
            val col=(i*i*7+i*3+x/4+y+8)%W
            val row=11+(i*17)%20
            fill(x+col,y+row,1,1,if(i%3==0)0xffdfbc else 0xb3b4cd)
        }
        for(col in 0 until W) {
            val c=x+col
            // Keep Lanternfen's real ridge and treeline quiet behind the eyes.
            for(row in 14 until floorY) {
                val index=(y+row)*width+c
                val range=FenArt.RANGE
                val wood=FenArt.WOOD
                val hill=fen[(range.y+(row-14)*range.h/(floorY-14))*512+range.x+(c+y)%range.w]
                if(hill!=0)pixels[index]=over(pixels[index],hill and 0xffffff or 0x66000000)
                if(row<38)continue
                val fir=fen[(wood.y+(row-38)*wood.h/(floorY-38))*512+wood.x+(c+y/2)%wood.w]
                if(fir!=0)pixels[index]=over(pixels[index],fir and 0xffffff or 0x93000000.toInt())
            }
            val lane=c%40
            fill(x+col,y+floorY,1,H-floorY,0x252439)
            fill(x+col,y+floorY,1,1,if(lane in listOf(6,7,22,30))0x705471 else if(second)0xd88470 else 0x63cabe)
            if(lane%10!=0)fill(x+col,y+floorY+1,1,1,0x65475c)
            if(lane in 13..15 || lane in 33..34)fill(x+col,y+floorY+4,1,1,0x4b364d)
            if(lane in 8..10 || lane==25)fill(x+col,y+floorY+3,1,1,0x46354d)
        }
        for(i in sprite.indices)if(sprite[i]!=0) {
            val pixel=(y+i/W)*width+x+i%W
            pixels[pixel]=over(pixels[pixel],sprite[i])
        }
        fill(x,y,1,H,0x24233f)
    }
    fun png(scale:Int):BufferedImage {
        val pic=BufferedImage(width*scale,height*scale,BufferedImage.TYPE_INT_RGB)
        val px=IntArray(pic.width*pic.height){ pixels[(it/pic.width/scale)*width+it%pic.width/scale] }
        pic.setRGB(0,0,pic.width,pic.height,px,0,pic.width)
        return pic
    }
}

private fun verifyMirrors(body:IntArray,poses:List<TrailPose>,
                          probe:((TrailPose,IntArray,(Int,Int)->Int)->Unit)?):Int {
    val outfits=listOf(0,item(7),item(8) or item(9),item(10) or item(22),
        item(21) or item(11),item(6) or item(24),item(25) or item(6) or item(21),
        item(7) or item(22) or item(9) or item(10) or item(25) or item(5) or item(21))
    var mirrors=0
    for(p in poses)for(id in weapons)for(layer in outfits)for(foundry in listOf(true,false)) {
        if(layer and item(6)!=0 && id !in listOf(0,1,13,27)) continue
        val worn=item(id) or layer
        val east=sprite(body,p,false,worn,foundry)
        val west=sprite(body,p,true,worn,foundry)
        for(k in east.indices)check(east[k]==west[k/W*W+(W-1-k%W)]){"$p mirror $k"}
        probe?.invoke(p,body) { x,y -> east[(floorY-46+y)*W+W/2-16+x] }
        ++mirrors
    }
    return mirrors
}

// Reuse the same two field outfits, rasterizer and mirror checks for
// additional grounded cels. The optional probe reads finished pixels
// in unmirrored 32x48 body coordinates, with gear already applied.
internal fun trailGallery(output:File, name:String, poses:List<TrailPose>, captions:List<String>,
                          west:String, shield:Boolean=false,
                          probe:((TrailPose,IntArray,(Int,Int)->Int)->Unit)?=null) {
    check(poses.size==4*captions.size)
    ImageIO.setUseCache(false)
    peak=0
    val body=atlas("01223030")
    val kit=atlas("20110111")
    val mirrors=verifyMirrors(body,poses,probe)

    val plate=Paper(W*4,22+captions.size*(H*2+14)+14)
    plate.text(10,8,"VESPERWAKE",0xffedca)
    plate.text(64,8,name,0xffbd88)
    plate.text(plate.width-54,8,"HOST RENDER",0xb1efdd)
    for(row in captions.indices) {
        val y=22+row*(H*2+14)
        plate.row(y,captions[row],row==1)
        for(col in 0..3) {
            val p=poses[4*row+col]
            val worn=item(7) or item(9) or item(10) or item(22) or item(13) or (if(shield)item(6) else 0)
            plate.panel(col*W,y+14,sprite(body,p,false,0),false)
            plate.panel(col*W,y+14+H,sprite(kit,p,true,worn),true)
        }
    }
    plate.text(10,plate.height-9,if(poses.first().combat)"EAST   FREE HAND" else "EAST   PICK",0xb1efdd)
    plate.text(plate.width-95,plate.height-9,west,0xffbd88)
    check(ImageIO.write(plate.png(3),"png",output))
    println("${name}_HOST_PASS $mirrors mirror pairs, peak $peak/64 quads")
}

fun main(args:Array<String>) {
    val poses=TrailPose.entries.filter{it.pivot}
    check(poses.map { it.pivotStep }==(0..11).toList())
    val captions=listOf("TURN    CATCH   SINK   PUSH   RECOVER",
        "STOP    BRAKE   SET   GATHER   REST","START   COIL   LIFT   DRIVE   STRIDE")
    trailGallery(File(args.single()),"PIVOT",poses,captions,"WEST   WIRE SWORD")
}

/** Read the twenty production cuts from the branch used for close returns.
 * Both rows show the same impact, aligned to opposite hands. */
internal object CorollaGallery {
    @JvmStatic fun main(args:Array<String>) {
        val page=atlas("01223030")
        val plate=Paper(W*4,22+2*(14+H)+12)
        plate.text(10,8,"VESPERWAKE    COROLLA",0xffedca)
        plate.text(plate.width-54,8,"HOST RENDER",0xb1efdd)
        var protected=0
        for(side in 0..1) {
            val left=side==1
            val y=22+side*(H+14)
            plate.row(y,if(left)"WEST   ARMORED RETURN" else "EAST   BRIAR RETURN",left)
            for((col,beat) in listOf(12,9,6,3).withIndex()) {
                val pose=TrailPose.entries.single { it.slot==117+col }
                val hero=sprite(page,pose,left,if(left)item(7) or item(9) or item(10) else 0)
                val b=LumenQuadBatch(448)
                val s=RootsPanel(0,IntArray(28),IntArray(0),IntArray(0),
                    castX=if(left)-8 else 8,castY=-25,castWord=7 or (beat shl 12))
                check(Corolla.behind(b,s,W/2f,floorY-22f,32f,0.0,0.0) && b.count==20)
                val art=IntArray(W*H)
                val f=b.floats
                for(q in 0 until b.count) {
                    val i=q*16
                    fun channel(offset:Int)=(f[i+offset]*255).roundToInt()
                    val color=(channel(11) shl 24) or (channel(8) shl 16) or (channel(9) shl 8) or channel(10)
                    for(v in f[i+1].roundToInt() until f[i+3].roundToInt())
                    for(u in f[i].roundToInt() until f[i+2].roundToInt()) {
                        check(v in 0 until H && u in 0 until W)
                        val j=v*W+u
                        if(hero[j]!=0)protected++
                        art[j]=color
                    }
                }
                for(i in art.indices)if(hero[i]!=0)art[i]=hero[i]
                plate.panel(col*W,y+14,art,left)
            }
        }
        check(protected>0)
        plate.text(10,plate.height-9,"MOTION STUDY    DIRECT CONTACT TO OPEN FLOWER",0xb1efdd)
        check(ImageIO.write(plate.png(3),"png",File(args.single())))
        println("COROLLA_GALLERY_PASS protected samples="+protected)
    }
}

/** Run TallowGallery with the destination PNG. The cavern is static proof
 * scenery. The Surveyor, tools, armor and lamp are the actual game quads. */
internal object TallowGallery {
    private const val cell=80
    private const val crop=(W-cell)/2

    // A continuous cutaway so the stance and rising light can be compared
    // along a single baseline. Keep the center of each cel free of detail.
    private fun Paper.cavern(top:Int,warm:Boolean) {
        val shadow=if(warm)0x2d2039 else 0x142038
        val mist=if(warm)0xcf7974 else 0x66b5b5
        val rock=if(warm)0x513044 else 0x273752
        val seam=if(warm)0xd67957 else 0x42a79e
        val spark=if(warm)0xffd697 else 0x93efe0
        val near=0x17162a
        val random=kotlin.random.Random(if(warm)76 else 102)
        for(y in 0 until floorY) {
            val tint=(minOf(y,59)*239/59) shl 24
            fill(0,top+y,width,1,over(shadow,mist or tint))
        }
        for(x in 0 until width) {
            val d=abs(x%cell-cell/2)
            val split=random.nextInt(3)
            val far=abs((x+17)%32-16)
            val tooth=abs((x+3)%13-6)
            val cut=8+d*d/77+split
            val wall=62-d*d/114-split
            fill(x,top,1,cut+far*far/11,over(rock,mist or 0x34000000))
            fill(x,top+wall-far*far/8,1,floorY-wall+far*far/8,over(rock,mist or 0x5a000000))
            fill(x,top,1,cut+tooth,rock)
            fill(x,top,1,cut-5+tooth*tooth/3,near)
            fill(x,top+wall,1,floorY-wall,rock)
            if(d>35)fill(x,top,1,floorY,rock)
            if(d>32+split)fill(x,top+wall-10,1,floorY-wall+10,near)
            if(tooth==6 && d<32) {
                val drop=cut+random.nextInt(9,16)
                fill(x,top+cut+5,1,drop-cut-5,over(rock,seam or 0x90000000.toInt()))
                fill(x,top+drop,1,1,seam)
            }
            fill(x,top+floorY-3-split,1,H-floorY+3+split,near)
            fill(x,top+floorY,1,1,if(x%17<2)rock else seam)
            if(x%17>3)fill(x,top+floorY+1,1,split+1,rock)
            if(x%17 in 7..10)fill(x,top+floorY+5,1,1,rock)
        }
        for(i in 1..5) {
            val base=i*cell
            for(offset in listOf(-6,0,6)) {
                val height=if(offset==0)random.nextInt(15,24) else random.nextInt(6,13)
                for(h in 0 until height) {
                    val half=minOf(2,height-1-h)
                    val x=base+offset+offset*h/18
                    val y=top+floorY-1-h
                    fill(x-half,y,half+1,1,if(h+4>=height)spark else seam)
                    fill(x+1,y,half,1,over(rock,seam or 0x68000000))
                }
            }
        }
    }

    @JvmStatic fun main(args:Array<String>) {
        val poses=TrailPose.entries.filter { it.tallow }
        check(poses.map { it.slot }==(216..221).toList())
        ImageIO.setUseCache(false)
        peak=0
        val body=atlas("01223030")
        val kit=atlas("20110111")
        val mirrors=verifyMirrors(body,poses) { p,page,drawn ->
            check(p.alive && !p.combat && p.heelY==44 && p.toeY==44)
            val base=TrailSheet.top(p)*TrailSheet.WIDTH+TrailSheet.left(p)
            var opaque=0
            for(y in p.lampY..p.lampY+8)for(x in p.lampX..p.lampX+5) {
                val ink=page[base+y*TrailSheet.WIDTH+x]
                if(ink!=0) {
                    check(drawn(x,y)==ink) { "$p lamp obscured at $x,$y" }
                    opaque++
                }
            }
            check(opaque>0)
        }
        val plate=Paper(cell*poses.size,34+2*(14+H)+14)
        val captions=listOf("DIP","GATHER","LIFT","RAISE","LOOK","HOLD")
        plate.text(10,8,"VESPERWAKE",0xffedca)
        plate.text(64,8,"T A L L O W",0xffbd88)
        plate.text(plate.width-54,8,"HOST RENDER",0xb1efdd)
        plate.fill(0,20,plate.width,14,0x27223c)
        for((i,caption) in captions.withIndex()) {
            val x=i*cell+cell/2-caption.length*2-6
            plate.text(x,24,"0"+(i+1),0xf5b789)
            plate.text(x+12,24,caption,0xffedca)
        }
        val worn=item(7) or item(9) or item(10) or item(22) or item(13)
        for(west in listOf(false,true)) {
            val y=34+if(west)14+H else 0
            plate.row(y,if(west)"WEST    WIRE SWORD AND ARMOR" else "EAST    PICK",west)
            plate.cavern(y+14,west)
            val seen=mutableListOf<IntArray>()
            for((i,p) in poses.withIndex()) {
                val art=if(west)sprite(kit,p,true,worn) else sprite(body,p,false,0)
                check(seen.none { it.contentEquals(art) }) { "$p repeated frame" }
                seen.add(art)
                for(k in art.indices)if(art[k]!=0) {
                    val dx=k%W-crop
                    check(dx in 0 until cell) { "$p clipped at $dx" }
                    val dst=(y+14+k/W)*plate.width+i*cell+dx
                    plate.pixels[dst]=over(plate.pixels[dst],art[k])
                }
            }
        }
        plate.text(10,plate.height-9,"PRODUCTION HERO SHEET",0xb1efdd)
        plate.text(plate.width-86,plate.height-9,"STATIC TEST CAVERN",0xffbd88)
        check(ImageIO.write(plate.png(4),"png",File(args.single())))
        println("TALLOW_HOST_PASS $mirrors mirror pairs, lamp visible, peak $peak/64 quads")
    }
}

/** Tiny 142, AnvilJourney's paid Maul route. Replay the six captured LEV1
 * samples against the actual stroke, pose and outfit paths. This host
 * study uses a static Lanternfen backdrop, not a Vulkan screen capture. */
internal object HeelstrikeGallery {
    private const val width=344
    private const val ground=91
    private const val pitch=32f
    private const val x=52.5
    private const val y=1.2775000000000107
    private const val cy=ground-.72f*pitch
    private const val cx=width/2f
    private const val worn=32768
    private val ages=listOf(-1,0,2,6,12,16)
    private val records=listOf(
        intArrayOf(0x4c455631,0,0,2,3,12802,2,2,458779,3536,90,16,458779,3184,90,16),
        intArrayOf(0x4c455631,0,0,2,24,1310722,2,2,589851,3536,90,16,589851,3184,90,16),
        intArrayOf(0x4c455631,0,0,2,21,1179650,2,2,589851,3558,90,16,589851,3162,90,16),
        intArrayOf(0x4c455631,0,0,2,21,917506,2,2,589851,3589,90,16,589851,3131,90,16),
        intArrayOf(0x4c455631,0,0,2,20,524290,2,2,589851,3600,90,16,589851,3120,90,16),
        intArrayOf(0x4c455631,0,0,2,19,262146,2,2,589851,3600,90,16,589851,3120,90,16)
    )

    // Command 8, species 27. The only clips in this capture are the
    // Grass Wolf's pack call and first 16 ticks of scent reacquisition.
    // Read both facings directly from the shipping Foundry cells.
    private val creatures by lazy {
        val stream=File("app/src/main/cpp/foundry.rgba.z").inputStream()
        java.util.zip.InflaterInputStream(stream).use { it.readBytes() }
            .also { check(it.size==1792*1536*4) }
    }
    private val table by lazy {
        File("app/src/main/cpp/foundry_cells.inc").readText().substringAfter("Frame cells[]={")
            .substringBefore("};").lines().filter { it.contains('{') }.map { line ->
                line.substringAfter('{').substringBefore('}').split(',').map { it.toInt() }
            }
    }
    private fun Paper.wolf(f:FloatArray,k:Int,age:Int) {
        check(f[k+4]==27f && (f[k+6]==0f || f[k+6]==8f))
        val start=if(f[k+6]==8f)1681 else 1633
        val first=start+if(f[k+5]<0f)6 else 0
        val elapsed=maxOf(0,age)*1000/60
        val frame=table.subList(first,first+6).first { elapsed<it[6] }
        val s=f[k+2]*2.10f/42f
        val l=f[k]-s*frame[4]
        val t=f[k+1]+.5f*pitch-s*frame[5]
        for(j in t.roundToInt() until (t+s*frame[3]).roundToInt())
        for(i in l.roundToInt() until (l+s*frame[2]).roundToInt()) {
            val u=frame[0]+((i+.5f-l)/s).toInt()
            val v=frame[1]+((j+.5f-t)/s).toInt()
            val pos=((v-512)*1792+u)*4
            fun ch(n:Int)=creatures[pos+n].toInt() and 255
            val c=(ch(3) shl 24) or (ch(0) shl 16) or (ch(1) shl 8) or ch(2)
            val at=j*width+i
            pixels[at]=over(pixels[at],c)
        }
    }

    private fun Paper.paint(b:LumenQuadBatch,age:Int) {
        check(b.dropped==0 && b.criticalDrops==0)
        val f=b.floats
        for(q in 0 until b.count) {
            val k=q*16
            if(b.flags[q] and 255==8) {
                wolf(f,k,age)
                continue
            }
            check(b.flags[q] and 255==0)
            fun ch(n:Int)=(f[k+n]*255).roundToInt()
            val c=(ch(11) shl 24) or (ch(8) shl 16) or (ch(9) shl 8) or ch(10)
            for(j in f[k+1].roundToInt() until minOf(height,f[k+3].roundToInt()))
            for(i in f[k].roundToInt() until f[k+2].roundToInt()) {
                val at=j*width+i
                pixels[at]=over(pixels[at],c)
            }
        }
    }

    private fun Paper.vista() {
        fun layer(art:FenArt,left:Int,top:Int,w:Int,h:Int) {
            for(j in 0 until h)for(i in 0 until w) {
                val c=fen[(art.y+j*art.h/h)*512+art.x+i*art.w/w]
                val at=(top+j)*width+left+i
                pixels[at]=over(pixels[at],c)
            }
        }
        for(j in 0 until ground)fill(0,j,width,1,over(0x212046,0xffad82 or ((j*255/ground) shl 24)))
        for(i in 0..26)fill((i*61+7)%width,2+(i*i*17)%28,1,1,0xd1b7c4)
        layer(FenArt.MOON,190,4,41,41)
        layer(FenArt.RANGE,0,31,width,ground-31)
        layer(FenArt.WOOD,0,57,width,ground-57)
    }

    @JvmStatic fun main(args:Array<String>) {
        ImageIO.setUseCache(false)
        val world=IntArray(28).apply { this[0]=0x574c4431 }
        val samples=records.map { checkNotNull(LeviathanScene.decode(it,it.size,world)) }
        val strike=checkNotNull(AnvilStroke.read(14,932,0,x,y,100,samples[0],samples[1]))
        check(strike.heelstrike && strike.left==null && AnvilStroke.between(samples[0],x))
        val body=atlas("01223030")
        val stone=ImageIO.read(File("app/src/main/assets/"+PrismaAtlas.TERRAIN_ASSET))
        val titles=listOf("TWO WARNINGS","CRUSH","SPLIT","FULL REACH","RECOIL","RETURN")
        val plate=Paper(2*width+12,422)
        plate.text(10,8,"VESPERWAKE    H E E L S T R I K E",0xffdb9b)
        plate.text(plate.width-154,8,"TINY 142    LEV1 REPLAY    HOST STUDY",0x9eead4)
        val waveCounts=mutableListOf<Int>()
        for((i,field) in samples.withIndex()) {
            val frame=Paper(width,107)
            val b=LumenQuadBatch(128,64)
            val age=ages[i]
            val tick=932L+maxOf(0,age)
            val current=if(age<0)null else strike
            check(strike.current(14,tick,0,field,worn)==(age>=0))
            val pose=AnvilStroke.stance(if(age<0)TrailPose.NORMAL else TrailPose.LUNGE,true,field,current)
            check(pose.slot==listOf(112,114,114,110,115,111)[i])
            frame.vista()
            field.background(b,cx,cy,x,y,pitch,x,tick,true)
            check(b.count==if(age<0)30 else 6)
            frame.paint(b,age)
            for(j in ground until frame.height)for(col in 0 until width) {
                val px=col+4
                val tile=PrismaAtlas.terrain(PrismaAtlas.terrainId(2,14,px/32%3))
                frame.pixels[j*width+col]=stone.getRGB(tile.left+px%32*3/4,tile.top+(j-ground)*3/4)
            }
            b.clear()
            current?.wave(b,cx,cy,x,y,pitch,field.recovery)
            waveCounts.add(b.count)
            for(q in 0 until b.count/2) {
                val l=q*16
                val r=(q+b.count/2)*16
                check(b.floats[l]<cx && b.floats[r]>cx)
                check(abs(b.floats[l]+b.floats[r+2]-width)<.001f)
            }
            frame.paint(b,age)
            val hero=sprite(body,pose,false,worn)
            for(k in hero.indices)if(hero[k]!=0) {
                val at=(ground-floorY+k/W)*width+(width-W)/2+k%W
                frame.pixels[at]=over(frame.pixels[at],hero[k])
            }
            b.clear()
            field.counterMark(b,cx,cy,pitch)
            frame.paint(b,age)
            val left=4+i%2*(width+4)
            val top=21+i/2*127
            plate.fill(left,top,width,15,0x2b2440)
            plate.text(left+6,top+5,"0"+(i+1),0xf8bd80)
            plate.text(left+19,top+5,titles[i],0xffedca)
            plate.text(left+width-38,top+5,"TICK $tick",0x99dfce)
            for(row in 0 until frame.height)
                frame.pixels.copyInto(plate.pixels,(top+15+row)*plate.width+left,row*width,(row+1)*width)
        }
        check(waveCounts==listOf(0,2,6,14,4,0))
        plate.text(10,407,"MAUL    PARRY THEN AIM DOWN",0xffdb9b)
        plate.text(plate.width-134,407,"BOTH GRASS WOLVES KEEP 16 HP",0x9eead4)
        check(ImageIO.write(plate.png(3),"png",File(args.single())))
        println("HEELSTRIKE_HOST_PASS six LEV1 samples, wave cuts $waveCounts")
    }
}
