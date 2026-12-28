// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** LEV1 owns both the travel and the end of evasion. Cooldown with
 * zero direction means a wall or an interrupt, never a sliding pose. */
internal object Slipwake {
    fun travel(base:TrailPose,kit:RootsPanel?,field:LeviathanScene?,enabled:Boolean):TrailPose {
        if(!enabled || !base.dodge || kit==null || kit.dead || kit.hooked || kit.riding ||
            kit.crouched || kit.guarding!=0 || field==null || field.evadeDirection==0 ||
            field.evadeRest !in 38..48 || field.recovery!=0)return base
        return TrailPose.entries[TrailPose.SLIP_0.ordinal+48-field.evadeRest]
    }

    fun thrust(base:TrailPose,kit:RootsPanel?,field:LeviathanScene?,enabled:Boolean):TrailPose {
        if(!enabled || kit==null || field==null || !kit.worn.hasKit(1) || kit.dead ||
            kit.riding || kit.hooked || kit.crouched || kit.guarding!=0 || kit.castWord!=0 ||
            kit.castY!=0 || field.riposte!=0 || field.recovery !in 1..10)return base
        val word=800+field.recovery
        if(kit.castX!=word && kit.castX!= -word)return base
        // A commanded thrust can land during the last four travel ticks.
        // The skid keeps moving, while the grip follows the strike.
        if(!base.dodge && !base.slip && base!=TrailPose.NORMAL && base!=TrailPose.LUNGE)return base
        return when(field.recovery) {
            9,10 -> TrailPose.FLECHE
            7,8 -> TrailPose.EXTEND
            in 4..6 -> TrailPose.DRAW_BACK
            else -> TrailPose.GATHER
        }
    }

    // A bright fork travels out along the shaft. The tip separates into
    // two sparks as the grip comes back. This is a paid hit, never a preview.
    fun flash(b:LumenQuadBatch,pose:TrailPose,field:LeviathanScene?,sx:Float,sy:Float,u:Float,left:Boolean) {
        if(!pose.spear || field==null || field.recovery !in 5..10 || !b.canFitScene(10))return
        val age=10-field.recovery
        val s=u/32f
        val d=if(left)-1 else 1
        val x=sx+d*(17+age*4)*s
        val y=sy+s*(pose.handY+2)
        for(i in 0..1) {
            val h=if(i==0)1 else -1
            for(j in 0..3) {
                val px=x-d*s*j*4
                val py=y+h*s*(1+j+age)
                b.rect(px-3*s,py,px+3*s,py+s,if(j<2)0xffaff9ff.toInt() else 0xb67068eb.toInt())
            }
            b.rect(x-s,y+h*s*(age+1)-s,x+s,y+h*s*(age+1)+s,0xffffce73.toInt())
        }
    }

    // Indigo behind the shoulders during protection. Brass at the boots
    // when the skid is vulnerable. Never carry the flash into recovery.
    fun dust(b:LumenQuadBatch,pose:TrailPose,field:LeviathanScene?,sx:Float,sy:Float,u:Float,
        wet:Boolean) {
        val age=pose.slipStep
        if(age !in 0..10 || field==null || field.evadeDirection==0 ||
            field.evadeRest!=48-age || !b.canFitScene(8))return
        val s=u/32f
        val d=field.evadeDirection
        if(field.evading) {
            for(i in 0..2) {
                val x=sx-d*s*(10+age+i*3)
                val y=sy+s*(pose.chest-7+i*4)
                val width=s*(2+minOf(age,6-age)*2+i)
                b.rect(x-width,y,x+width,y+s,0x884c71c6.toInt())
                b.rect(x-s,y,x+s,y+s,0xf29ffdee.toInt())
            }
        }
        if(wet || age==0 || age==10)return
        val push=if(age<4)pose.heel else pose.toe
        val foot=sx+d*(push-16)*s
        val n=if(field.evading)1 else 4
        for(i in 0 until n) {
            val x=foot-d*s*(4+i*4+age%3)
            val y=sy+s*(20-(i+age)%5)
            b.rect(x-2*s,y,x+2*s,y+s,0x9c783e49.toInt())
            b.rect(x-s,y-s,x+s,y,0xe9ffcd77.toInt())
        }
    }
}
