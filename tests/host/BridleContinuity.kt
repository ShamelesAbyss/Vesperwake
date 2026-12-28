// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.PrismaAtlas
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import javax.imageio.ImageIO

/** Run with Velvetdeep's TrailSheet and TrailPoseChecks first, passing
 * "reference" and an empty directory. Run with Bridle from its own root
 * using "compare" and the same directory. For the next five poses use
 * "saddle" on Bridle and "charge" on Courser with a fresh directory.
 * Only new body texels may differ. */
internal object BridleContinuity {
    @JvmStatic fun main(args:Array<String>) {
        require(args.size==2 && args[0] in listOf("reference","compare","saddle","charge"))
        val lance=args[0]=="saddle" || args[0]=="charge"
        val prior=args[0]=="reference" || args[0]=="saddle"
        val cells=if(lance)5 else 16
        val offset=if(lance)1008 else 432
        val reference=File(args[1])
        check(TrailPose.entries.last().slot==if(lance && !prior)298 else if(!lance && prior)277 else 293)
        check(TrailSheet.WIDTH==1956 && TrailSheet.HEIGHT==416)
        val original=ImageIO.read(File("app/src/main/assets/"+PrismaAtlas.SURVEYOR_ASSET))
        val hero=checkNotNull(HeroIdentity.decode(UUID(0,106).toString(),"1|01223030Surveyor"))
        var compared=0
        fun sample(name:String,source:IntArray) {
            val page=IntArray(1956*416)
            for(y in 0..155)source.copyInto(page,y*1956,324*y,324*(y+1))
            val bytes=TrailSheet.rgba(page)
            val file=File(reference,"$name.rgba")
            if(prior) {
                check(file.createNewFile())
                file.writeBytes(bytes)
            } else {
                val old=file.readBytes()
                check(old.size==bytes.size && bytes.size==1956*416*4)
                val changes=IntArray(cells)
                for(i in bytes.indices) {
                    val x=i/4%1956
                    val y=i/4/1956
                    if(y in 366..413 && x in offset until offset+36*cells && x%36 in 2..33) {
                        check(old[i].toInt()==0) { "$name occupied at $x,$y" }
                        if(i%4==3 && bytes[i].toInt()!=0)changes[(x-offset)/36]++
                    } else {
                        check(bytes[i]==old[i]) { "$name changed at $x,$y channel ${i%4}" }
                        compared++
                    }
                }
                check(changes.all{it>0}) { "$name empty rider" }
            }
            val hash=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            println("${args[0]} $name $hash")
            TrailPoseChecks.verifySheet(source)
        }
        sample("synthetic",IntArray(324*156) { i ->
            if(i%324>=216 && i/324>=104)BlightSheet.pixels[(i/324-104)*108+i%324-216]
            else 0xffad4381.toInt()+i
        })
        check(NightLook.styles.size==6)
        for(look in listOf(null)+NightLook.styles) {
            val source=original.getRGB(0,0,324,156,null,0,324)
            if(look!=null)for(id in 0 until PrismaAtlas.SURVEYOR_COUNT) {
                val r=PrismaAtlas.surveyor(id)
                val pixels=original.getRGB(r.left,r.top,32,48,null,0,32)
                HeroPixels.tailor(pixels,id,look.applyTo(hero))
                for(y in 0..47)pixels.copyInto(source,(r.top+y)*324+r.left,y*32,y*32+32)
            }
            for(y in 0 until BlightSheet.HEIGHT)BlightSheet.pixels.copyInto(source,
                (y+BlightSheet.Y)*324+BlightSheet.X,y*BlightSheet.WIDTH,(y+1)*BlightSheet.WIDTH)
            sample(look?.name ?: "original",source)
        }
        TrailPoseChecks.verify()
        if(!prior) {
            check(compared==8*(1956*416-cells*32*48)*4)
            println("BRIDLE_CONTINUITY_PASS sheets=8 bytes=$compared cells=$cells extent=1956x416")
        }
    }
}
