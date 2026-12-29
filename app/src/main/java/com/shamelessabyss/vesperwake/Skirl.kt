// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Two feathers open at the string. Only a confirmed return gets
 * this mark. Keep actor, direction and timing on the same Rust sample. */
internal object Skirl {
    const val LIMIT=20

    fun side(kit:RootsPanel?,field:LeviathanScene?):Int {
        if(kit==null || field==null || kit.dead || kit.hooked || kit.riding || kit.crouched ||
            kit.guarding!=0 || kit.castWord!=0 || kit.castY!=0 || field.evading ||
            field.recovery !in 1..11 || (!kit.worn.hasKit(2) && !kit.worn.hasKit(23)))return 0
        val word=1600+field.recovery
        return when(kit.castX) {word->1; -word-> -1; else->0}
    }

    fun fan(b:LumenQuadBatch,pose:TrailPose,tilt:Int,remaining:Int,side:Int,
            x:Float,y:Float,u:Float,left:Boolean) {
        val d=if(left)-1 else 1
        if(side!=d || remaining !in 1..11 || tilt !in -1..1 ||
            !(pose.archery || pose.gait || pose.arcfall) || !b.artReady || !b.canFitScene(LIMIT) ||
            u !in 1f..2048f || x !in -65536f..65536f || y !in -65536f..65536f)return
        val age=11-remaining
        val unit=u/32f
        val hand=12+pose.bowHandX(tilt)
        fun mark(a:Int,h:Int,w:Int,color:Int) {
            val rise=if(tilt==0)h else (h*13+tilt*a*9)/16
            val along=if(tilt==0)a else (a*13-tilt*h*9)/16
            val start=hand+along
            val px=x+(if(left)-start-w else start)*unit
            val py=y+(pose.handY+rise)*unit
            b.rect(px,py,px+w*unit,py+unit,color)
        }
        // Five pairs of vanes peel away in the first half, then cool
        // from pearl to sea glass. Never paint another projectile.
        val shine=when(age) {
            in 0..2->0xfffff9c2.toInt()
            in 3..6->0xffb4ffea.toInt()
            else->0x953ed6cf.toInt()
        }
        val edge=if(age<6)0xe85de9db.toInt() else 0x715da7cf
        for(s in -1..1 step 2)for(i in 0..4) {
            val a=8+age+i*2
            val h=s*(2+i*(if(age<3)1 else 2)+age)
            mark(a-3,h,if(age<7)4 else 2,edge)
            mark(a,h+s,if(i==0 || age>6)1 else 2,shine)
        }
    }
}
