// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.PrismaAtlas

/** Attachment points on a right-facing 32 × 48 Hero. Offsets are from the
 * standing head and chest. Boot centers use sheet pixels, before facing. */
internal enum class TrailPose(
    val slot:Int,val headX:Int,val headY:Int,val chest:Int,
    val heel:Int,val toe:Int,val heelY:Int,val toeY:Int,val lampX:Int,val lampY:Int
) {
    NORMAL(-1, 0,0,0, 11,21,44,44,3,29),
    KNEEL(0, 3,10,8, 8,24,44,44,2,34),
    PROWL(1, 3,11,9, 11,22,43,44,3,35),
    PLANT(2, 4,10,8, 7,25,44,43,1,33),
    HANG(3, -2,1,0, 8,23,44,40,2,28),
    REACH(4, -3,0,-1, 9,23,44,38,1,27),
    HAUL(5, -2,2,1, 6,24,42,39,3,26),
    COIL(6, 1,4,4, 10,23,44,44,2,30),
    DRIVE(7, 5,8,7, 5,24,40,44,0,26),
    SKID(8, -2,6,5, 8,25,44,44,2,32),
    DEFLECT(9, 2,3,3, 8,22,44,44,1,28),
    BRACE(10, -2,2,2, 8,22,44,44,3,30),
    LUNGE(11, 4,2,2, 6,25,44,44,1,26);

    val rope get()=slot in 3..5
    val combat get()=slot>=6
    val dodge get()=slot in 6..8
    fun facesLeft(facing:Boolean,field:LeviathanScene?)=if(!dodge) facing else when(field?.evadeDirection) {
        -1 -> true
        1 -> false
        else -> facing
    }
    val guard get()=this==DEFLECT || this==BRACE
    // Vertical displacement of the weapon pivot, independent of the
    // shoulder. Long weapons must clear the same ground as the boots.
    val handY get()=when(this) {
        COIL -> 1
        DRIVE -> 2
        DEFLECT -> -2
        LUNGE -> -1
        else -> 0
    }
    val low get()=slot in 0..2

    companion object {
        // Rust places a grounded body 0.72 tiles above the floor. Standing,
        // walking, working and landing soles end just after texel 45. Align
        // that edge to the same floored row as the Vulkan terrain instances.
        fun plantedY(center:Float,origin:Float,unit:Float,localY:Double,frame:Int):Float {
            if(frame in 12..13 || frame in 18..21) return center
            val feet=localY+.72
            val row=kotlin.math.round(feet)
            if(kotlin.math.abs(feet-row)>.001) return center
            return kotlin.math.floor(origin+row.toFloat()*unit)-unit*(22f/32f)
        }

        /** A paid-out, released or absent line cannot play a pull stroke.
         * Attack, guard and travel poses only use published observations. */
        fun choose(s:RootsPanel?,grounded:Boolean,editing:Boolean,moving:Boolean,tick:Long,animate:Boolean,
                   field:LeviathanScene?=null,wild:IntArray?=null):TrailPose {
            if(s==null || s.dead || s.riding || editing) return NORMAL
            if(grounded && !s.crouched && !s.hooked) {
                // LEV1 cancels direction immediately on a wall. The remaining
                // cooldown alone must never carry a sliding Hero through it.
                if(field!=null && field.evadeDirection!=0) return when {
                    !animate || field.evadeRest>=46 -> COIL
                    field.evading -> DRIVE
                    else -> SKID
                }
                // Dodging owns the impulse. During ordinary movement keep
                // the stride animation beneath the shield or weapon clip.
                if(moving && animate) return NORMAL
                if(s.guarding in 1..24) return when {
                    !animate -> BRACE
                    s.guarding>12 || (field?.riposte ?: 0)>84 -> DEFLECT
                    else -> BRACE
                }
                // A committed reach, never a predicted hit. Field throws
                // and close strikes share recovery. A hunt needs a real hit.
                if(animate && wild!=null && wild.size==28 && wild[0]==0x574c4431) {
                    if(wild[14]==0 && field!=null && field.recovery>0) {
                        return if(field.recovery>3) LUNGE else COIL
                    }
                    if(wild[14] in 1..4 && wild[11] in 1..10 &&
                        (wild[5] ushr 11 and 4095)>0 && s.castWord==0) {
                        when(wild[5] ushr 6 and 31) {
                            in 21..24 -> return COIL
                            in 12..20 -> return LUNGE
                            in 7..11 -> return COIL
                        }
                    }
                }
            }
            if(grounded) {
                if(!s.crouched) return NORMAL
                if(!animate || !moving) return KNEEL
                return when((tick ushr 3).toInt() and 3) {
                    1 -> PROWL
                    3 -> PLANT
                    else -> KNEEL
                }
            }
            val line=s.cord
            if(!s.hooked || line==null || !Mooring.accepts(line,s.hookX,s.hookY)) return NORMAL
            val remaining=line[3]-line[4]
            return when {
                remaining<=1 -> HANG
                !animate || remaining<=410 -> HAUL
                else -> REACH
            }
        }
    }
}

/** Only the Vulkan upload is wider. Leave the 24 dressed cells, every gutter
 * and the CRB1 tail unchanged. Four additional columns, each with a two-texel gutter.
 * Bake on the existing upload path, never in the frame loop. */
internal object TrailSheet {
    const val WIDTH=PrismaAtlas.SURVEYOR_WIDTH+144
    const val HEIGHT=PrismaAtlas.SURVEYOR_HEIGHT
    const val U=1f/WIDTH
    const val V=1f/HEIGHT
    fun left(pose:TrailPose)=PrismaAtlas.SURVEYOR_WIDTH+2+(pose.slot/6)*72+(pose.slot%2)*36
    fun top(pose:TrailPose)=2+(pose.slot%6/2)*52

    fun rgba(pixels:IntArray):ByteArray {
        require(pixels.size==WIDTH*HEIGHT)
        for(pose in TrailPose.entries) if(pose!=TrailPose.NORMAL) paint(pixels,pose)
        val out=ByteArray(pixels.size*4)
        for(i in pixels.indices) {
            val c=pixels[i]
            out[i*4]=(c ushr 16).toByte()
            out[i*4+1]=(c ushr 8).toByte()
            out[i*4+2]=c.toByte()
            out[i*4+3]=(c ushr 24).toByte()
        }
        return out
    }

    private fun paint(page:IntArray,p:TrailPose) {
        val base=top(p)*WIDTH+left(p)
        fun original(x:Int,y:Int)=page[(2+y)*WIDTH+2+x]
        // Read all three cloth pigments from the dressed first pose.
        // These hem samples are below the longest sash and outside the cape.
        val coat=original(21,27)
        val shadow=original(16,27)
        val light=original(22,27)
        fun stamp(l:Int,t:Int,art:Array<String>) {
            for(y in art.indices) for(x in art[y].indices) {
                val c=when(art[y][x]) {
                    '.' -> continue
                    '#' -> 0xff211e32.toInt()
                    'd' -> 0xff40354b.toInt()
                    'b' -> 0xff66546b.toInt()
                    'r' -> 0xffab6553.toInt()
                    'g' -> 0xffe0ae72.toInt()
                    'w' -> 0xffffefbd.toInt()
                    'm' -> 0xff79bcb8.toInt()
                    's' -> 0xffb8fff0.toInt()
                    'c' -> coat
                    'h' -> shadow
                    'l' -> light
                    else -> error("Unknown thread")
                }
                page[base+(t+y)*WIDTH+l+x]=c
            }
        }
        fun patch(x:Int,y:Int,w:Int,h:Int,l:Int,t:Int) {
            for(row in 0 until h) for(col in 0 until w) {
                val c=original(x+col,y+row)
                if(c!=0) page[base+(t+row)*WIDTH+l+col]=c
            }
        }
        val y=p.chest
        if(p.combat) {
            // Draw through the joints. The scarf, knee and shin move
            // independently, with a planted sole on the original row 45.
            fun limb(ax:Int,ay:Int,bx:Int,by:Int,strip:String) {
                val stroke=arrayOf(strip)
                val steps=maxOf(kotlin.math.abs(bx-ax),kotlin.math.abs(by-ay),1)
                for(i in 0..steps) {
                    val x=(ax*(steps-i)+bx*i+steps/2)/steps
                    val row=(ay*(steps-i)+by*i+steps/2)/steps
                    stamp(x-strip.length/2,row,stroke)
                }
            }
            val knee=when(p) {
                TrailPose.COIL -> 8
                TrailPose.DRIVE -> 9
                TrailPose.SKID -> 6
                TrailPose.DEFLECT -> 11
                TrailPose.BRACE -> 9
                else -> 10
            }
            val lead=when(p) {
                TrailPose.DRIVE -> 27
                TrailPose.COIL -> 25
                TrailPose.SKID -> 20
                TrailPose.BRACE -> 21
                else -> 24
            }
            val kneeY=if(p==TrailPose.DRIVE) 37 else 36+y/2
            limb(14,28+y,knee,kneeY,"#hhchh#")
            limb(knee,kneeY,p.heel,p.heelY-1,"#ddbd#")
            stamp(knee-3,kneeY-1,rearKnee)
            limb(19,28+y,lead,kneeY-1,"#hhcccl#")
            limb(lead,kneeY,p.toe,43,"#ddbbd#")
            stamp(lead-3,kneeY-2,leadKnee)
            stamp(p.heel-3,p.heelY-2,boot)
            stamp(p.toe-3,p.toeY-2,boot)
            // The off arm swings the same caged lamp. The leading cuff
            // meets the equipped grip, even in the low travelling pose.
            limb(12,20+y,p.lampX+3,p.lampY-1,"#hccl#")
            stamp(p.lampX,p.lampY-3,wrist)
            stamp(6,25+y,skirt)
            patch(8,17,17,7,8,17+y)
            patch(10,24,14,4,10,24+y)
            patch(8,3,18,14,8+p.headX,3+p.headY)
            patch(8,17,4,3,8+p.headX,17+p.headY)
            val elbow=if(p.guard) 21 else if(p==TrailPose.LUNGE) 25 else 23
            val bend=if(p.guard) 3 else if(p==TrailPose.LUNGE) 0 else 2
            limb(21,21+y,elbow,23+y+bend,"#hccl#")
            limb(elbow,23+y+bend,27,24+p.handY,"#hclm#")
            stamp(25,22+p.handY,knuckle)
            patch(3,29,6,9,p.lampX,p.lampY)
            return
        }
        if(p.low) {
            stamp(3,19+y,fold)
            stamp(p.heel-4,p.heelY-7,kneecap)
            stamp(p.toe-6,p.toeY-10,stride)
        } else {
            stamp(6,22+y,flare)
            stamp(p.heel-3,p.heelY-11,calf)
            stamp(p.toe-6,p.toeY-8,bent)
        }
        stamp(p.heel-3,p.heelY-2,boot)
        stamp(p.toe-3,p.toeY-2,boot)
        // Use exactly the Hero's build, collar and outerwear, including
        // the braid clasp at the shoulder and the lantern's cage and wick.
        patch(8,17,16,7,8,17+y)
        patch(10,24,13,4,10,24+y)
        patch(8,3,18,14,8+p.headX,3+p.headY)
        patch(8,17,4,3,8+p.headX,17+p.headY)
        if(p.low) {
            stamp(p.lampX+2,p.lampY-6,sleeve)
            stamp(21,21+y,fist)
        } else {
            stamp(4,19+y,harness)
            stamp(13,21+y,ratchet)
            when(p) {
                TrailPose.REACH -> stamp(19,4,reach)
                TrailPose.HAUL -> stamp(18,14,haul)
                else -> stamp(19,11,hang)
            }
        }
        patch(3,29,6,9,p.lampX,p.lampY)
    }
    // The coat folds over the low thigh. One knee takes the weight
    // and the forward boot plants a separate, raised shin.
    private val fold=arrayOf(
        "........##########",
        "......##hccccclllc##",
        "....##hhhccclcccccch#",
        "...#hlhhhhcccccccchh#",
        "...#clchhhcccccccchh#",
        "..#hclchhhccccccchhh#",
        "..#cclcchhhhccccchhh#",
        ".#hclccchhhhccchhhhh#",
        ".#hccc######ggg#######",
        "#hcch##gggggwwwgggg#h#",
        "#lll##hhccchggghhhccch#",
        "#cc##hhhccllllcchhhhh#",
        "###.##hhhhhhcccc####",
        ".....###########"
    )
    private val rearKnee=arrayOf(
        ".#ddbd#",
        "#dgrrd#",
        ".#dbd#"
    )
    private val leadKnee=arrayOf(
        ".#####",
        "#bmmsg#",
        "#dgggr#",
        ".#dbd#"
    )
    private val knuckle=arrayOf(
        ".#####",
        "#mgwwg#",
        "#mgggr#",
        ".#rrr#",
        "..###"
    )
    private val wrist=arrayOf(
        "..#mmg#",
        ".#gggr#",
        ".#rgg#"
    )
    private val skirt=arrayOf(
        "...#hccccccccllllc#",
        "...#hhcccccccclllc#",
        "..#hhccccccccccllc#",
        "..#hdggggwwgggggrd#",
        "..#hdrrrgwwgrrrrrd#",
        ".#hhhhhccgghccccllc#",
        ".#hccccchhhcccccccl#",
        "#llcchh###hhccclllcc#",
        "#ccch##...###cccccch#",
        ".###.........#######"
    )
    private val kneecap=arrayOf(
        "...##########",
        "..#hhcccclll#",
        ".#hhccchhhh#",
        "#ddd######",
        "#ddbgggd#",
        "#dbddddd#",
        ".######"
    )
    private val stride=arrayOf(
        "..#########",
        ".#lccccccll#",
        "#ccccchhhcc#",
        "#hhhhhhhhhh#",
        ".######mmg#",
        "....#ddbbd#",
        "....#gggrd#",
        "....#bbdd#",
        "....#ddd#"
    )
    private val boot=arrayOf(
        ".#dbdd#",
        "#dbbbbd##",
        "#rggggggr#",
        "##########"
    )
    private val sleeve=arrayOf(
        ".....#####",
        "....#llcc#",
        "...#ccch#",
        "..#mbhh#",
        ".#ggbb#",
        "#wrgg#",
        "#ggg#",
        ".###"
    )
    private val fist=arrayOf(
        ".######",
        "#clllcc#",
        "#chhmmgg#",
        "#hhdggwg#",
        ".##dgggr#",
        "...####"
    )
    // Climbing coat streams out over the trailing heel. The forward
    // knee tucks against the harness while the other boot swings free.
    private val flare=arrayOf(
        "....############",
        "...#hhccclllccch#",
        "...#hhcccccccchh#",
        "..#chhhhcccchhhhc#",
        "..#chhhhhcchhhhcc#",
        "..#chhhhhccchhhhcl#",
        ".#hc#####ggg#####c#",
        ".#hc#ggggwwggggg#ch#",
        ".#hchhhccgggccllccc#",
        "#hchhhhcchhhcccclllc#",
        "#lchhccc####cccllccc#",
        "#cchhhh#....#ccccchh#",
        "#hhh###......######",
        "####"
    )
    private val calf=arrayOf(
        "....#######",
        "...#ccchhh#",
        "..#hhchhh#",
        "..#ddhhh#",
        ".#ddbd##",
        ".#gggr#",
        ".#bbdd#",
        "#dbbd#",
        "#dbdd#",
        "#dddd#",
        ".####"
    )
    private val bent=arrayOf(
        "...########",
        "..#cclllclc#",
        ".#cccccchhc#",
        "#chhh####mm#",
        ".####ddbbgd#",
        "....#ddggr#",
        "....#dbbd#",
        "....#dddd#"
    )
    private val harness=arrayOf(
        "....#######",
        "...#hcllllc#",
        "..#hhclcchhc#",
        ".#hcchhchhh#",
        ".#rgghhmm##",
        "#bdggggrr#",
        "#bggwrgggg#",
        "#dggrrddgg#",
        "#bgd#####",
        ".##"
    )
    private val ratchet=arrayOf(
        ".#####",
        "#ggwgg#",
        "#g#smg#",
        "#rmm#r#",
        "#rrggr#",
        ".#####"
    )
    private val hang=arrayOf(
        ".......##",
        "......#sg#",
        "......#mg#",
        ".....#wggg#",
        ".....#gggr#",
        ".....#rgg##",
        "....#msmm#",
        "....#llch#",
        "...#lcchh#",
        "...#cchh#",
        "..#gchh#",
        ".#gggr#",
        "#ggwgr#",
        "#dgrr#",
        ".####"
    )
    private val reach=arrayOf(
        "........##",
        ".......#sm#",
        ".......#mg#",
        "......#wggg#",
        "......#gggr#",
        "......#rgg##",
        "......#msm#",
        "......#lcc#",
        "......#cch#",
        ".....#lcch#",
        ".....#cchh#",
        "....#clch#",
        "....#cchh#",
        "...#ccch#",
        "...#mhh#",
        "..#ggg#",
        ".#wggg#",
        "#gggr#",
        "#rgr#",
        ".###"
    )
    private val haul=arrayOf(
        "........##",
        ".......#sm#",
        "......#wggg#",
        "......#gggr#",
        "......#rrg##",
        "......#msmm#",
        "......#llcc#",
        "....###lccch#",
        "..##gg#ccchh#",
        ".#wgggmmhhh#",
        "#gggrrhh###",
        "#rgr####",
        ".###"
    )
}
