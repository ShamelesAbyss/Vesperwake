// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Same target, phase and grip registration used for admitted mining on the playfield. */
internal object SoundingChecks {
    fun verify() {
        fun cut(old:WorkStroke?=null,now:Long=20,hx:Double=4.25,hy:Double=10.0,
                x:Int=5,y:Int=11,done:Boolean=false,fine:Boolean=false)=
            WorkStroke.pick(old,7,21,4,now,hx,x,y,done,fine,hy)
        val low=cut()
        check(low.sounding && !low.left && !low.placing && !low.axe)
        check(cut(low,24)===low && low.live(7,21,4,31) && !low.live(7,21,4,32))
        check(!low.live(8,21,4,21) && !low.live(7,22,4,21) && !low.live(7,21,5,21))
        check(low.matchesTarget(5,11,.3f) && !low.matchesTarget(4,11,.3f) && !low.matchesTarget(5,11,0f))
        check(low.pose(19)==TrailPose.NORMAL && low.pose(32)==TrailPose.NORMAL)
        check((20L..31).map{ low.pose(it).soundingStep }==List(12){it/2})
        val hit=cut(low,23,done=true,fine=true)
        check(hit.upgraded && hit.matchesTarget(null,null,0f))
        check((23L..28).map{ hit.pose(it).soundingStep }==listOf(3,3,4,4,5,5))
        check(hit.pose(29)==TrailPose.NORMAL && cut(low,24,fine=true)!==low)
        check(!cut(low,24,hy=11.0).sounding && cut(low,24,x=3).left)
        check(cut(hx=4.0).sounding && !cut(hx=3.99).sounding)
        check(cut(x=4,hy=10.75).sounding && !cut(x=4,hy=10.76).sounding)
        check(!cut(hy=Double.NaN).sounding && !cut(hx=Double.NaN).sounding)
        check(cut(x=4,hx=4.45).facesLeft(true) && !cut(x=4,hx=4.55).facesLeft(false))
        check(cut(x=4,hx=4.7).facesLeft(false) && !cut(x=4,hx=4.2).facesLeft(true))
        check(cut(y=10).pose(20)==TrailPose.LIFT_TOOL && cut(y=10,done=true).pose(20).toolStep==3)
        check(!WorkStroke.place(7,21,4,20,4.25,10.0,4,12).pose(20).sounding)
        check(cut(low,24,hy=13.0).overhead && !cut(low,24,hy=13.0).sounding)
        check(!cut(low,24,hy=11.0).sounding && cut(low,24,hx=5.5)!==low)
        check(!cut(hy=Double.NEGATIVE_INFINITY).sounding && !cut(hx=Double.POSITIVE_INFINITY).sounding)
        check(!WorkStroke.pick(null,7,21,4,20,4.25,4,12,true,false).sounding)
        // The edited cell can be air on the very snapshot that owns contact.
        // Require the original supported sole and hand flight back immediately.
        fun plug(done:Boolean=true,support:Boolean=true,tx:Int=4,ty:Int=11,hy:Double=10.28)=
            WorkStroke.pick(null,7,21,4,20,4.5,tx,ty,done,false,hy,support)
        val impact=plug()
        check(!impact.footing(false,19,4.5,10.28))
        for(tick in 20L..25) {
            check(impact.footing(true,tick,4.5,10.28))
            check(impact.footing(false,tick,4.5,10.28)==(impact.pose(tick)==TrailPose.SOUND_3))
        }
        check(!impact.footing(false,21,4.5,10.298) && !impact.footing(false,20,4.5,10.27))
        check(!impact.footing(false,20,4.61,10.28) && !impact.footing(false,20,Double.NaN,10.28))
        check(!plug(done=false).footing(false,20,4.5,10.28))
        check(!plug(support=false).footing(false,20,4.5,10.28))
        check(!plug(tx=5).footing(false,20,5.5,10.28))
        check(!plug(ty=12).footing(false,20,4.5,10.28))
        check(!plug(ty=9).footing(false,20,4.5,10.28))
        check(plug(hy=10.2755).footing(false,20,4.5,10.2755))
        check(!plug(hy=10.275).footing(false,20,4.5,10.275))
        val batch=LumenQuadBatch(5,4)
        val cuts=mutableSetOf<Int>()
        for(step in 0..5)for(fine in listOf(false,true)) {
            val pose=low.pose(20L+step*2)
            check(pose.working && pose.toolStep<0 && pose.slot==334+step)
            val x=SoundingArt.cut(step,fine)
            check(x>=222 && x+48<TrailSheet.WIDTH && cuts.add(x))
            for(scale in listOf(.5f,1f,2f))for(left in listOf(false,true)) {
                batch.clear()
                check(SoundingArt.draw(batch,pose,100f,80f,32f*scale,left,fine))
                check(batch.count==1 && batch.dropped==0 && batch.flags[0]==
                    (LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL))
                val q=batch.floats
                check(q[0]+scale*(if(left)23.5f else 24.5f)==
                    100f+scale*(11.5f+pose.handX)*(if(left)-1 else 1))
                val down=step in 3..4
                check(SoundingArt.flipped(step)==down)
                check(q[1]+scale*(if(down)23.5f else 24.5f)==80f+scale*(.5f+pose.handY))
                check(q[2]-q[0]==48*scale && q[3]-q[1]==48*scale)
                check(q[4]==(if(left)x+48 else x)*TrailSheet.U && q[6]==(if(left)x else x+48)*TrailSheet.U)
                check(q[5]==(if(down)466 else 418)*TrailSheet.V && q[7]==(if(down)418 else 466)*TrailSheet.V)
            }
        }
        batch.clear()
        check(!SoundingArt.draw(batch,TrailPose.NORMAL,0f,0f,32f,false,false))
        check(!SoundingArt.draw(batch,low.pose(20),0f,0f,Float.NaN,false,false))
        batch.holdForLater(1)
        check(!SoundingArt.draw(batch,low.pose(20),0f,0f,32f,false,false))
        check(batch.count==0 && batch.attempted==0)
    }
}
