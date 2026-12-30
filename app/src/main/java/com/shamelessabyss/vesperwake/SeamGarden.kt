// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.*

/** Projection of the idle WLD1 seam. Only Rust admits faces and anchors. */
internal object SeamGarden {
    fun present(p:IntArray)=p.size==28 && p[0]==0x574c4431 &&
        p[14]==0 && p[26]!=90 && p[24] in 1..3 &&
        p[19] ushr 16==0x4257 && p[19] and 7 in 0..5 &&
        p[19] and 7!=2 && p[19] and 1024!=0

    // In Convergence the global choice is permanent. The current seam
    // can shift between territories without a change to the world identity.
    fun echo(p:IntArray)=p[24]==1 || p[24]==3 && p[19] and 0x8000==0
    fun contested(p:IntArray)=present(p) && p[24]==3 && p[25] in 0..60 && (p[15]==3 || p[15]==7 && restored(p))
    fun sheltered(p:IntArray)=present(p) && p[19] and 7!=5

    // A second light can nurse a young garden before any trophy. Only
    // the Rust offer or its ingredient reserve proves the pair.
    fun wayside(p:IntArray)=sheltered(p) && p[22] and 1==0 && p[23]==0 &&
        p[19] and 7 in 0..1 && (p[26]==(if(echo(p))97 else 98) || p[19] and 16384!=0)

    // Restored light is reported by Rust for one protected, unbroken seam.
    // During Sundering, word 15 is instead a signed world coordinate.
    fun restored(p:IntArray)=sheltered(p) && p[25] in 0..60 && p[23]>=6 &&
        p[22] and 1!=0 && p[19] and 8192!=0 && (p[15]==4 || p[24]==3 && p[15]==7)

    // Never treat boss phases, a Sundering anchor or the local conflict
    // marker as a bearing. Rust only publishes a band, never a buried tile.
    fun bearingTarget(p:IntArray):Int {
        if(p.size!=28 || p[0]!=0x574c4431 || p[24]!=3 ||
            p[11]!=0 || p[14]!=0 || p[26]==90 || p[25] !in 0..60 ||
            p[19] ushr 16==0x4257 || p[15] !in 1..2 || p[13]==Int.MIN_VALUE) return 0
        // The pre-relic bearing is a hint from ingredients actually in
        // the pack. It grants no call, receipt, seal or map discovery.
        // Rust compares columns 1 and 5 of three adjacent 49-tile bands.
        if(p[22] and 1==0 && (p[22]!=0 || p[12]!=0 || p[23]!=0 || p[19]!=0 ||
                p[8]==84 || p[13] !in -96..54 ||
                p[20]<0 || p[26]!=0 && p[26]!=94))return 0
        val boss=6+p[15]
        return if(p[12] and (1 shl (boss-1))==0) boss else 0
    }

    fun name(kind:Int)=when(kind) {
        1->"Nullbloom"
        2->"Gilded Rot"
        3->"Convergence"
        else->""
    }

    fun hint(p:IntArray):String {
        val seconds=if(p[19] and 8192!=0)"45s" else "30s"
        return when {
            p[16] in 97..98 && p[22] and 1==0 -> "Brew active   /   Mine both lamps to call here"
            p[16] in 97..98->"Guard ready   /   Mine the lamp to challenge"
            p[16] in 100..119->"Dressing active   /   Mine the lamp to challenge"
            restored(p) && p[26] in 97..98->if(p[22] and 16!=0)"Heal 20   /   Ward 8s   /   Boss life 90s"
                else "Heal 20   /   Ward 8s   /   Boss life 60s"
            p[26]==97 && p[22] and 1==0->"Echo   /   One extra boss life for "+seconds
            p[26]==97->"Higher lift and one boss life for "+seconds
            p[26]==98->"Heal up to 20 and gain one boss life for "+seconds
            p[19] and 16384!=0->if(echo(p))"Bring 3 stone   /   Keep 2 for Choir"
                else "Bring 2 moss   /   Keep 1 for Saint"
            p[26]==93->"Forge the drill or mine the lamp to challenge"
            else->"Mine the placed lamp to wake the seam"
        }
    }

    // Five admitted faces at eight quads each, plus a halo, two ribbons
    // and four sparks. Sub-cell player movement never drags the flowers.
    fun draw(p:IntArray,b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,
             u:Float,px:Double,py:Double,tick:Long){
        if(!present(p) || u<=0f || !b.canFitScene(47))return
        val code=p[19]
        val lit=code and 7!=5
        val echo=echo(p)
        val crossing=contested(p)
        val victory=code and 8192!=0
        val ground=my+(round(py+.72)-cy).toFloat()*u
        val col=floor(px).toInt()
        val center=mx+(col+.5-cx).toFloat()*u
        val habitat=code ushr 3 and 31
        val wave=(tick%240)*.02617994f
        val renewal=restored(p)
        val deep=if(renewal)0xff194250.toInt() else if(echo)0xff36224e.toInt() else 0xff612733.toInt()
        val bloom=when {
            renewal->0xff7bf1c5.toInt()
            echo && lit->0xff90d8fe.toInt()
            echo->0xffad7fdf.toInt()
            lit->0xffffd471.toInt()
            else->0xffdf692e.toInt()
        }
        val light=if(echo)0xffeeeaff.toInt() else 0xfffff1b8.toInt()
        if(renewal) {
            // Two crossing fireflies and a hinged pair of leaves take the
            // normal seven light records. Root them on the restored face.
            val crown=ground-(1.52f+.09f*sin(wave))*u
            b.fen(FenArt.HALO,0,center-1.4f*u,crown-1.3f*u,2.8f*u,2.8f*u,0x6056edcd)
            for(side in -1..1 step 2) {
                val ray=center+side*(.26f+.05f*sin(wave))*u
                b.gradient(ray-.04f*u,crown-.42f*u,ray+.04f*u,crown+.67f*u,0,bloom)
                val spark=center+side*.48f*cos(wave)*u
                val sy=crown+.16f*sin(wave*2)*u
                b.rect(spark-.046f*u,sy,spark+.046f*u,sy+.092f*u,light)
                val leaf=center+side*.119f*u
                b.rect(leaf-.085f*u,crown+.2f*u,leaf+.085f*u,crown+.31f*u,bloom)
            }
        } else if(wayside(p)){
            // A paired bud rises between the posts. Share the seven
            // existing lamp quads and keep a readable shape at rest.
            val crown=ground-1.64f*u
            val tone=if(echo)0x7062b6ee else 0x70ffa550
            b.fen(FenArt.HALO,0,center-u,crown-u,2*u,2*u,tone)
            val open=if(code and 16384==0).19f+.035f*sin(wave*2) else .075f
            for(d in -1..1 step 2) {
                val x=center+d*open*u
                val base=center+d*.31f*u
                b.gradient(base-.06f*u,crown-.08f*u,base+.06f*u,crown+.31f*u,bloom,deep)
                b.rect(x-.08f*u,crown-.22f*u,x+.08f*u,crown+.08f*u,bloom)
                b.rect(x-.048f*u,crown-.26f*u,x+.048f*u,crown-.15f*u,light)
            }
        } else if(lit){
            val x=center+((code and 7)-2)*u
            val halo=if(echo)0x7062b6ee else 0x70ffa550
            b.fen(FenArt.HALO,0,x-1.45f*u,ground-1.95f*u,2.9f*u,2.8f*u,halo)
            for(d in -1..1 step 2){
                val edge=x+d*.27f*u
                b.gradient(edge-.04f*u,ground-1.14f*u,edge+.04f*u,ground-.4f*u,0,halo)
            }
            repeat(4){i->
                val t=((tick+31*i)%120)/120f
                val sx=x+sin(wave*3+i*1.9f)*(.3f+.26f*t)*u
                val sy=ground-(.42f+1.28f*t)*u
                b.rect(sx,sy,sx+.074f*u,sy+.088f*u,if(victory)light else bloom)
            }
        }
        for(d in -2..2){
            if(code and (1 shl (10+d))==0)continue
            val h=((col+d)*31+habitat*13) and 15
            val x=center+(d+if(h and 1==0).19f else -.19f)*u
            val pulse=sin(wave*(if(lit)2f else 5f)+h)
            val height=(.25f+h*.016f+if(lit).18f else 0f)*u
            val top=ground-height
            b.rect(x-.22f*u,ground-.035f*u,x+.22f*u,ground+.05f*u,deep)
            // Alternating amber/violet tips mark a contested bank. The
            // silhouette and base keep the current local species readable.
            val tipColor=if(!crossing || h and 1==0)light
                else if(echo)0xffffb43e.toInt() else 0xffbd92ff.toInt()
            if(echo){
                // Violet splinters soften into a pair of silver chimes.
                b.gradient(x-.048f*u,top,x+.048f*u,ground,bloom,deep)
                for(sign in -1..1 step 2){
                    val a=x+sign*.13f*u
                    val tip=top+sign*.055f*u
                    b.rect(a-.05f*u,tip,a+.05f*u,tip+.21f*u,deep)
                    b.rect(a-.026f*u,tip-.056f*u,a+.026f*u,tip+.14f*u,bloom)
                }
                val note=top-(if(lit).13f+.045f*pulse else .025f)*u
                b.rect(x-.055f*u,note,x+.055f*u,note+.11f*u,tipColor)
                b.rect(x-.13f*u,top+.12f*u,x+.13f*u,top+.17f*u,bloom)
            } else {
                // A resin seam weeps wax, then opens into a gilded blossom.
                b.gradient(x-.065f*u,top,x+.065f*u,ground,bloom,deep)
                val spread=(if(lit).18f else .1f)*u
                for(sign in -1..1 step 2){
                    val a=x+sign*spread
                    b.rect(a-.085f*u,top,a+.085f*u,top+.17f*u,deep)
                    b.rect(a-.068f*u,top-.024f*u,a+.068f*u,top+.11f*u,bloom)
                }
                val bead=top+(.08f+.036f*pulse)*u
                b.rect(x-.09f*u,bead,x+.09f*u,bead+.16f*u,if(lit || crossing)tipColor else bloom)
                b.rect(x-.06f*u,top-.09f*u,x+.06f*u,top+.04f*u,light)
            }
        }
    }
}
