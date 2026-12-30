// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.PrismaAtlas
import java.security.MessageDigest
import kotlin.math.roundToInt

internal object TrailPoseChecks {
    private fun page(worn:Int=0,low:Boolean=false,riding:Boolean=false,line:IntArray?=null,alive:Boolean=true,guarding:Int=0)=
        RootsPanel(0,IntArray(28).apply { this[7]=if(alive) 70 else 0 },IntArray(0),IntArray(0),
            worn=worn,crouched=low,riding=riding,hooked=line!=null,hookX=38,hookY=6,cord=line,guarding=guarding)

    private fun combat() {
        val wild=IntArray(28).apply { this[0]=0x574c4431 }
        val fighter=page(worn=1)
        fun field(side:Int=0,left:Int=0,recovery:Int=0,counter:Int=0):LeviathanScene? {
            val lev=IntArray(8)
            lev[0]=0x4c455631
            lev[5]=(side shl 30) or (left shl 24) or (recovery shl 16) or (counter shl 8)
            return LeviathanScene.decode(lev,lev.size,wild)
        }
        fun choose(f:LeviathanScene?,s:RootsPanel=fighter,animate:Boolean=true,
                   grounded:Boolean=true,edit:Boolean=false)=
            TrailPose.choose(s,grounded,edit,false,14L,animate,f,wild)
        for(side in 1..2) for(rest in 38..48) {
            val sample=field(side,rest)
            val pose=choose(sample)
            val expected=when(rest) {
                in 46..48 -> TrailPose.COIL
                in 42..45 -> TrailPose.DRIVE
                else -> TrailPose.SKID
            }
            check(pose==expected && pose.facesLeft(side!=1,sample)==(side==1))
            check(choose(sample,animate=false)==TrailPose.COIL)
            check(choose(sample,edit=true)==TrailPose.NORMAL)
            check(choose(sample,grounded=false)==TrailPose.NORMAL)
            check(choose(sample,page(riding=true))==TrailPose.NORMAL)
            check(choose(sample,page(alive=false))==TrailPose.NORMAL)
            check(choose(sample,page(low=true))==TrailPose.KNEEL)
            check(choose(field(0,rest))==TrailPose.NORMAL) // wall interruption
        }
        check(choose(field(2,37))==TrailPose.NORMAL && choose(field(3,48))==TrailPose.NORMAL)
        // A live impulse overrides the travelling pose, including movement
        // opposite the aim. A wall or expiry must give the very next sample
        // back to the current gait, with no leftover facing or skid.
        for(side in 1..2) for(speed in listOf(0.0,.055,.11)) {
            val dx=if(side==1)-speed else speed
            fun stride(sample:LeviathanScene?):TrailPose {
                val action=TrailPose.choose(fighter,true,false,dx!=0.0,14L,true,sample,wild)
                return HeroStride.layer(action,fighter,true,false,dx,.25,1.0,14L,true,false,null)
            }
            for(rest in 48 downTo 38) {
                val live=field(side,rest)
                check(stride(live)==choose(live) && stride(live).facesLeft(side!=1,live)==(side==1))
                val wall=field(0,rest)
                check(stride(wall)==stride(null) && stride(wall).facesLeft(side!=1,wall)==(side!=1))
            }
            val expected=when(speed) { 0.0 -> TrailPose.REST; .055 -> TrailPose.STEP_3; else -> TrailPose.RUN_3 }
            check(stride(field(0,37))==expected)
        }
        fun shield(timer:Int)=RootsPanel(0,fighter.p,IntArray(0),IntArray(0),worn=32,guarding=timer)
        check(choose(null,shield(24))==TrailPose.DEFLECT && choose(null,shield(12))==TrailPose.BRACE)
        check(choose(field(counter=89),shield(11))==TrailPose.DEFLECT)
        check(choose(null,shield(24),false)==TrailPose.BRACE)
        check(choose(null,shield(25))==TrailPose.NORMAL)
        // Earned seed 142 header. The second read immediately follows the
        // attack. A miss has recovery too but does not spend the counter.
        fun witness(counter:Int,recovery:Int,contacts:Int,hunter:Boolean=true,parries:Int=2):LeviathanScene {
            val a=IntArray(if(hunter)12 else 8)
            a[0]=0x4c455631
            a[3]=if(hunter)1 else 0
            a[5]=2 or (counter shl 8) or (recovery shl 16)
            a[6]=contacts;a[7]=parries
            if(hunter){a[8]=(7 shl 16) or 5; a[9]=3538; a[10]=90; a[11]=30}
            return checkNotNull(LeviathanScene.decode(a,a.size,wild))
        }
        val ready=witness(65,0,2)
        val impact=witness(0,10,3,false)
        val paid=checkNotNull(Longpoint.paid(11,108,4,ready,impact))
        check(!paid.facing(50.0,true) && paid.facing(60.0,false))
        for(last in listOf(true,false)) {
            check(paid.facing(3538.0/64,last)==last)
            check(paid.facing(Double.NaN,last)==last)
            check(checkNotNull(Longpoint.paid(11,108,4,ready,witness(0,10,4,false))).facing(50.0,last)==last)
        }
        check(Longpoint.paid(11,108,4,ready,witness(65,10,2))==null)
        check(Longpoint.paid(11,108,4,ready,witness(0,10,2))==null)
        check(Longpoint.paid(11,108,4,ready,witness(0,10,3,parries=3))==null)
        check(Longpoint.paid(11,108,4,witness(0,0,2),impact)==null)
        check(paid.current(11,108,4,impact) && !paid.current(12,108,4,impact))
        check(!paid.current(11,118,4,impact) && !paid.current(11,108,5,impact))
        check(!paid.current(11,107,4,impact) && !paid.current(11,108,4,witness(0,10,4)))
        val recoil=mutableSetOf<TrailPose>()
        for(i in 1..10) {
            val f=witness(0,i,3,false)
            val original=choose(f)
            recoil.add(Longpoint.stance(original,true,false,true,true,f,paid))
            check(Longpoint.stance(original,true,false,true,true,f,null)==original)
            check(Longpoint.stance(original,false,false,true,true,f,paid)==original)
            check(Longpoint.stance(original,true,false,true,false,f,paid)==original)
            check(Longpoint.stance(original,true,true,true,true,f,paid)==original)
            check(Longpoint.stance(original,true,false,false,true,f,paid)==original)
        }
        check(recoil.size==4 && recoil.all{it.spear})
        check(Longpoint.stance(TrailPose.NORMAL,true,false,true,true,ready,null)==TrailPose.POISE)
        check(Longpoint.stance(TrailPose.NORMAL,true,false,true,true,witness(90,0,2),null)==TrailPose.SET_POINT)
        val pulse=LumenQuadBatch(16,2)
        paid.mark(pulse,320f,240f,55.0,1.0,28f,9)
        check(pulse.count==14 && pulse.dropped==0)
        paid.mark(pulse,320f,240f,55.0,1.0,28f,9)
        check(pulse.count==14 && pulse.dropped==0)
        pulse.clear()
        paid.mark(pulse,320f,240f,55.0,1.0,28f,1)
        check(pulse.count==0)
        val swing=field(recovery=9)
        check(choose(swing)==TrailPose.LUNGE && choose(field(recovery=3))==TrailPose.COIL)
        check(choose(swing,animate=false)==TrailPose.NORMAL)
        // A moving guard or strike must not pin the legs to the moving body.
        check(TrailPose.choose(shield(16),true,false,true,7,true,null,wild)==TrailPose.NORMAL)
        check(TrailPose.choose(fighter,true,false,true,7,true,swing,wild)==TrailPose.NORMAL)
        check(TrailPose.choose(fighter,true,false,true,7,true,field(1,44),wild)==TrailPose.DRIVE)
        val batch=LumenQuadBatch(64,64)
        fun weapon(ready:Int,animate:Boolean,pose:TrailPose=TrailPose.LUNGE):Float {
            batch.clear()
            check(fighter.outfit(batch,16f,24f,32f,false,0,false,wild,animate,pose,ready))
            check(batch.flags[batch.count-1]==(LumenQuadBatch.TEX_SCENE or LumenQuadBatch.FLAG_CRITICAL))
            return batch.floats[(batch.count-1)*16+4]
        }
        check(weapon(9,true)!=weapon(0,true) && weapon(9,false)==weapon(0,true))
        check(weapon(9,true)!=weapon(2,true))
        check(weapon(9,true,TrailPose.NORMAL)==weapon(9,true))
        wild[11]=3
        wild[14]=3
        wild[5]=22 shl 6
        check(choose(null)==TrailPose.NORMAL)
        wild[5]=wild[5] or (10 shl 11)
        check(choose(null)==TrailPose.COIL)
        wild[5]=(16 shl 6) or (10 shl 11)
        check(choose(null)==TrailPose.LUNGE)
        wild[0]=0
        check(choose(null)==TrailPose.NORMAL)
    }

    private fun fieldWork() {
        val grove=IntArray(28).apply {this[9]=1;this[15]=7;this[16]=11;this[17]=2}
        check(WorkStroke.chop(9,2,3,40,7.6,IntArray(4))==null)
        for(tier in 1..2) {
            grove[9]=tier
            val axe=checkNotNull(WorkStroke.chop(9,2,3,40,7.6,grove))
            val life=if(tier==2)8L else 12L
            val frames=(40L until 40+life).map { axe.pose(it).toolStep }.toSet()
            check(frames==(0..5).toSet() && axe.upgraded==(tier==2) && axe.axe && axe.left)
            check(!axe.live(9,2,3,39) && axe.live(9,2,3,40))
            check(!axe.live(8,2,3,41) && !axe.live(9,0,3,41) && !axe.live(9,2,0,41))
            check(!axe.live(9,2,3,40+life) && axe.pose(40+life)==TrailPose.NORMAL)
        }
        val held=WorkStroke.pick(null,9,2,3,40,6.2,7,11,false,false)
        check(!held.axe && !held.left && !held.placing)
        check(held===WorkStroke.pick(held,9,2,3,47,6.2,7,11,false,false))
        check(held!==WorkStroke.pick(held,9,2,3,47,6.2,8,11,false,false))
        check(held.matchesTarget(7,11,.3f) && !held.matchesTarget(7,12,.3f) &&
            !held.matchesTarget(7,11,0f) && !held.matchesTarget(null,null,0f))
        val strike=WorkStroke.pick(held,9,2,3,49,6.2,7,11,true,true)
        check(strike.pose(49)==TrailPose.BITE_TOOL && strike.upgraded && strike.matchesTarget(null,null,0f))
        check(strike.pose(54)==TrailPose.TUCK_TOOL && strike.pose(55)==TrailPose.NORMAL)
        val lift=WorkStroke.place(9,2,3,46,7.2,9.0,6,7)
        val down=WorkStroke.place(9,2,3,46,7.2,9.0,8,9)
        check(lift.left && lift.placing && !down.left && down.placing)
        check(lift.pose(50)==TrailPose.SET_HIGH && down.pose(50)==TrailPose.SET_LOW)
        check(lift.pose(55)==TrailPose.NORMAL && down.pose(55)==TrailPose.NORMAL)
        check(!WorkStroke.place(0,2,3,1,0.0,0.0,1,1).live(0,2,3,1))
    }

    private fun grips() {
        val b=LumenQuadBatch(40,4)
        val narrow=LumenQuadBatch(40,4)
        for(step in 0..5) {
            val colors=mutableSetOf<Int>()
            for(kind in 0..2) {
                var right=FloatArray(0)
                for(left in listOf(false,true)) {
                    b.clear()
                    check(WorkToolArt.draw(b,32f,24f,32f,left,step,kind==2,kind==1))
                    check(b.count in 1..36 && b.dropped==0)
                    if(!left) {
                        right=b.floats.copyOf(b.count*16)
                        colors.add(right.contentHashCode())
                    } else for(i in 0 until b.count*16 step 16) {
                        check(right[i]+b.floats[i+2]==64f && right[i+2]+b.floats[i]==64f)
                        check(right[i+1]==b.floats[i+1] && right[i+3]==b.floats[i+3])
                    }
                    narrow.clear()
                    narrow.holdForLater(37-b.count)
                    check(!WorkToolArt.draw(narrow,32f,24f,32f,left,step,kind==2,kind==1))
                    check(narrow.count==0 && narrow.attempted==0)
                    narrow.holdForLater(35)
                    WorkToolArt.hatchet(narrow,32f,24f,32f,left,kind==1)
                    WorkToolArt.hatchet(narrow,32f,24f,32f,left,kind==1)
                    check(narrow.count==1 && narrow.dropped==0 && narrow.flags[0]==LumenQuadBatch.TEX_SCENE)
                    check((narrow.floats[4]>narrow.floats[6])==left)
                }
            }
            check(colors.size==3)
        }
    }

    private fun archery() {
        for(weapon in listOf(2,23,26)) for(arrow in 3..5) {
            val bow=1 shl (weapon-1)
            val worn=bow or (1 shl (arrow-1))
            check(Fletching.backdraw(worn)==(weapon!=26))
            check(!Fletching.backdraw(bow) && !Fletching.backdraw(worn or 28))
            val duration=if(weapon==26)18 else 11
            for(dx in listOf(-85,0,85)) for(dy in listOf(-50,0,50)) {
                if(dx==0 && dy==0)continue
                val shot=checkNotNull(Fletching.accepted(12,21,worn,(dx shl 16) or (dy and 65535)))
                check(shot.left==(if(dx==0)null else dx<0) && shot.tilt==dy.compareTo(0))
                check(shot.weapon==weapon && shot.arrow==arrow)
                val steps=mutableSetOf<Int>()
                for(age in 0 until duration) {
                    val frame=checkNotNull(shot.pose(12,21L+age,bow,duration-age))
                    check(frame.tilt==shot.tilt && frame.archery)
                    steps.add(frame.recoil)
                    check(shot.pose(13,21L+age,worn,duration-age)==null)
                    check(shot.pose(12,21L+age,worn,duration-age-1)==null)
                    check(shot.pose(12,21L+age,0,duration-age)==null)
                }
                check(steps.size==6 && shot.pose(12,21L+duration,worn,0)==null)
                check(shot.pose(12,20L,worn,duration)==null)
            }
            val gear=page(worn=worn or (1 shl 6) or (1 shl 21) or (1 shl 8) or (1 shl 9))
            for(tilt in -1..1) for(left in listOf(false,true)) {
                val shot=checkNotNull(Fletching.accepted(12,21,worn,
                    ((if(left)-75 else 75) shl 16) or (tilt*50 and 65535)))
                val batch=LumenQuadBatch(128,48)
                for(age in 0 until duration) {
                    val pose=checkNotNull(shot.pose(12,21L+age,worn,duration-age))
                    batch.clear()
                    batch.surveyor(22,16f,24f,32f,left,pose)
                    check(gear.outfit(batch,16f,24f,32f,left,22,false,pose=pose,shot=shot))
                    check(batch.count in 2..96 && batch.dropped==0)
                    check(batch.flags[batch.count-1]==0)
                    for(j in 0 until batch.count) {
                        val i=j*16
                        check(batch.floats[i+1]>=-18f && batch.floats[i+3]<=50f)
                    }
                }
            }
            check(Fletching.accepted(12,21,bow,100)==null)
            check(Fletching.accepted(0,21,worn,100)==null)
            check(Fletching.accepted(12,21,worn,0)==null)
            check(Fletching.accepted(12,21,worn,101)==null)
        }
    }

    private fun jointedGear() {
        val poses=TrailPose.entries.filter { it.arc!=null }
        check(poses.map { it.slot }==(84..354).toList())
        val guard=poses.filter { it.buckler }
        val hurt=poses.filter { it.hurt }
        check(guard.map { it.slot }==(94..99).toList())
        check(hurt.map { it.slot }==(100..105).toList())
        for(p in guard+hurt) {
            check(p.combat && !p.arcfall && !p.airborne && !p.landing && !p.alive)
            check(p.buckler==p.guard && p.hurt!=p.guard && !p.dodge && !p.spear && !p.archery)
            check(maxOf(p.toeY,p.heelY)==44)
            check(p.facesLeft(true,null) && !p.facesLeft(false,null))
        }
        check(TrailPose.GUARD_RAISE.toeY<44 && TrailPose.GUARD_BRACE.toeY==44)
        check(TrailPose.PARRY_CONTACT.handX<TrailPose.GUARD_BRACE.handX)
        check(TrailPose.PARRY_SWEEP.handY<TrailPose.PARRY_CONTACT.handY)
        check(TrailPose.HURT_STAGGER.toeY<TrailPose.HURT_CATCH.toeY)
        check(TrailPose.HURT_RECOIL.headY>TrailPose.HURT_REGAIN.headY)
        val blows=poses.filter { it.maul }
        check(blows.map { it.slot }==(106..115).toList()+(311..315).toList())
        check(blows.map { it.maulStep }==(0..9).toList()+listOf(8,4,9,5,0))
        check(TrailPose.entries.all { it.maul || it.maulStep == -1 })
        check(TrailPose.MAUL_DRAG.headY>TrailPose.MAUL_STRIKE.headY)
        check(TrailPose.ANVIL_TURN.handY<TrailPose.MAUL_LIFT.handY)
        check(TrailPose.ANVIL_CRUSH.heelY<TrailPose.MAUL_STRIKE.heelY)
        for(p in blows) {
            check(p.combat && !p.arcfall && !p.airborne && !p.guard && !p.dodge && !p.hurt)
            check(maxOf(p.toeY,p.heelY)==44)
            check(p.facesLeft(true,null) && !p.facesLeft(false,null))
            val arc=checkNotNull(p.arc)
            val dx=27+p.handX-arc.backX
            val dy=24+p.handY-arc.backY
            // Six texels along a rotating haft, rounded to the nearest pixel.
            check(dx*dx+dy*dy in 32..41)
        }
        val casts=poses.filter { it.spell }
        check(casts.map { it.slot }==(116..127).toList())
        check(casts.map { it.spellStep }==(0..11).toList())
        check(TrailPose.entries.all { it.spell || it.spellStep == -1 })
        check(TrailPose.CAST_0.handX>TrailPose.CAST_2.handX && TrailPose.CAST_0.heelY<44)
        check(TrailPose.CHANNEL_2.handY<TrailPose.CAST_2.handY && TrailPose.CHANNEL_2.toeY<44)
        for(p in casts) {
            check(p.combat && !p.arcfall && !p.airborne && !p.guard && !p.dodge && !p.hurt && !p.maul)
            check(maxOf(p.toeY,p.heelY)==44)
            check(p.facesLeft(true,null) && !p.facesLeft(false,null))
            // At full extension the glove must still clear the eyes and
            // the recovery must pass below the visor, including the cuff.
            check(24+p.handY-4>p.headY+13 || 25+p.handX>p.headX+25)
        }
        val kneepads=page(worn=1 shl 8)
        val b=LumenQuadBatch(8,8)
        for(p in poses) {
            val arc=checkNotNull(p.arc)
            for(left in listOf(false,true)) {
                b.clear()
                check(!kneepads.outfit(b,16f,24f,32f,left,0,false,pose=p))
                val expected=when {
                    p.lowstep || p.tidehand || p.lastStep in 4..6 || p.shearStep in 5..7 -> 4
                    p.highline || p.recurve || p.tallow || p.lastwick || p.shear || p.slip || p.highstep || p.snare || p.swimming || p.bridle || p.zenith || p.sounding || p.downstep || p.sailstep || p.rainruff -> 3
                    else -> 2
                }
                check(b.count==expected && b.dropped==0)
                for(i in 0..1) {
                    val kneeX=if(i==0)arc.rearX else arc.leadX
                    val kneeY=if(i==0)arc.rearY else arc.leadY
                    val x=if(left)31-kneeX else kneeX
                    check(b.floats[i*16]==x-2f && b.floats[i*16+2]==x+3f)
                    check(b.floats[i*16+1]==kneeY-2f && b.floats[i*16+3]==kneeY+3f)
                }
            }
        }
    }

    private fun casting() {
        val staff=page(worn=1 shl 27)
        val b=LumenQuadBatch(1,1).apply { artReady=true }
        val local=LumenQuadBatch(16,16).apply { artReady=false }
        val clips=intArrayOf(11,14,16,18,20,21)
        // Independently sampled shaft centers on the wrist row, relative
        // to the unshifted Foundry anchor, in right-facing texel units.
        val grips=intArrayOf(8,9,10,12,13,13)
        for(p in TrailPose.entries.filter { it.spellStep in 6..11 }) for(left in listOf(false,true)) {
            b.clear()
            check(staff.outfit(b,16f,24f,32f,left,0,false,pose=p))
            check(b.count==1 && b.dropped==0)
            check(b.flags[0]==(LumenQuadBatch.TEX_SCENE or LumenQuadBatch.FLAG_CRITICAL))
            val f=b.floats
            val phase=p.spellStep-6
            val clip=ArsenalFrames.pose28
            val i=(clip.first+clips[phase])*7
            val a=ArsenalFrames.poses
            check((minOf(f[4],f[6])*512).roundToInt()==a[i] && (f[5]*512).roundToInt()==a[i+1])
            check((f[4]>f[6])==left && f[3]<=46f)
            val shaft=grips[phase]+.5f-a[i+4]
            val anchor=if(left)f[2]-shaft else f[0]+shaft
            check(anchor==16f+(if(left)-1 else 1)*(11.5f+p.handX))
            check(f[1]-a[i+5]==24f+p.handY)
            local.clear()
            check(staff.outfit(local,16f,24f,32f,left,0,false,pose=p))
            check(local.count in 1..16 && local.dropped==0)
            check((local.floats[0]+local.floats[2])*.5f==anchor)
            for(j in 0 until local.count) {
                val q=j*16
                val edge=if(left)32f-local.floats[q+2] else local.floats[q]
                check(local.floats[q+3]<=46f)
                check(local.floats[q+3]<=6+p.headY || edge>=26+p.headX || local.floats[q+1]>=15+p.headY)
            }
        }
    }

    private fun wading() {
        val water=TrailPose.entries.filter { it.wading && !it.swimming }
        check(water.map { it.slot }==(128..139).toList())
        check(water.map { it.wadeStep }==(0..11).toList())
        check(TrailPose.entries.all { it.wading || it.wadeStep == -1 })
        val local=LumenQuadBatch(32,32).apply { artReady=false }
        for((i,p) in water.withIndex()) {
            check(p.alive && !p.combat && !p.arcfall && !p.gait && !p.working && !p.suspension)
            check(p.facesLeft(true,null) && !p.facesLeft(false,null))
            check(p.handY in -6..-3 && p.lampY<=22)
            // A lifted weapon must leave a clear view through the visor,
            // including the stock, crossguard and hanging staff bell.
            for(id in intArrayOf(1,2,13,14,15,16,23,26,27,28)) for(left in listOf(false,true)) {
                local.clear()
                check(page(worn=1 shl (id-1)).outfit(local,16f,24f,32f,left,0,false,pose=p))
                check(local.count in 1..32 && local.dropped==0)
                for(j in 0 until local.count) {
                    val k=j*16
                    val f=local.floats
                    val l=if(left)32f-f[k+2] else f[k]
                    val r=if(left)32f-f[k] else f[k+2]
                    check(f[k+3]<=6+p.headY || f[k+1]>=14+p.headY || l>=26+p.headX || r<=15+p.headX)
                }
            }
            check(p.airborne==(i>=10) && p.airborne==(maxOf(p.toeY,p.heelY)<44))
            if(i<8) {
                val other=water[(i+4)%8]
                check(p.heel==other.toe && p.heelY==other.toeY)
                check((minOf(p.heelY,p.toeY)==44)==(i%4==0))
                if(i<4)check(p.toeY==44 && water[i+1].toe<p.toe)
                else check(p.heelY==44 && water[(i+1)%8].heel<p.heel)
            }
        }
        check(water[2].heelY<=35 && water[6].toeY<=35)
        check(water[8].toe==water[9].toe && water[8].heel==water[9].heel)
        check(TrailPose.WATER_RISE.toeY<TrailPose.WATER_FALL.toeY)
    }

    private fun swimming() {
        val strokes=TrailPose.entries.filter { it.swimming }
        check(strokes.map { it.slot }==(266..277).toList())
        check(TrailPose.entries.all { it.swimming || it.swimStep == -1 })
        for((i,p) in strokes.withIndex()) {
            check(p.name=="SWIM_$i" && p.swimStep==i && p.arc!=null && p.wading && p.wadeStep == -1)
            check(p.alive && p.airborne && !p.combat && !p.working && !p.gait && !p.arcfall)
            check(p.facesLeft(true,null) && !p.facesLeft(false,null))
            check(maxOf(p.heelY,p.toeY)<44)
            check(TrailSheet.left(p)==2+36*i && TrailSheet.top(p)==366)
        }
        // The leading hand reaches above the visor on ascent. On descent
        // the lamp rises and the hand dives beneath the tucked rear foot.
        check(strokes.take(6).any { 24+it.handY < 10+it.headY && it.lampY>it.headY+22 })
        check(strokes.drop(6).any { 24+it.handY > it.heelY && it.lampY<it.headY+10 })
    }

    private fun bridle() {
        val riders=TrailPose.entries.filter { it.bridle }
        check(riders.map { it.slot }==(278..293).toList())
        check(TrailPose.entries.all { it.bridle || it.rideStep == -1 })
        for((i,p) in riders.withIndex()) {
            check(p.name=="BRIDLE_$i" && p.rideStep==i && p.arc!=null)
            check(!p.swimming && !p.wading && !p.alive && !p.combat && !p.working && !p.gait && !p.arcfall && !p.rope)
            check(p.facesLeft(true,null) && !p.facesLeft(false,null))
            check(TrailSheet.left(p)==434+36*i && TrailSheet.top(p)==366)
            // The rider posts in the saddle without losing the rein or stirrup.
            check(27+p.handX==25 && 24+p.handY==23)
            check(p.toe==20 && p.toeY==40 && p.heelY<p.toeY)
            check(p.arc.leadY<p.toeY && p.arc.rearY<p.heelY)
        }
        check(riders.any { it.headX<0 } && riders.any { it.headX>0 })
        check(riders.minOf { it.headY }<0 && riders.maxOf { it.headY }>0)
        check(riders.map { it.heelY }.distinct().size>=4)
        // A free hand must not make the equipped item vanish. Inspect the
        // pack without armor so a jacket cannot count as a stowed weapon.
        val pack=LumenQuadBatch(32,32)
        for(id in listOf(1,2,6,13,14,15,16,23,26,27,28)) {
            val kit=page(worn=1 shl (id-1),riding=true)
            for(p in riders) for(left in listOf(false,true)) for(foundry in listOf(false,true)) {
                pack.clear()
                pack.artReady=foundry
                check(!kit.outfit(pack,16f,24f,32f,left,22,false,pose=p))
                val lamp=pack.count-1
                check(lamp>0 && pack.dropped==0)
                check(pack.flags[lamp]==(LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL))
                for(i in 0 until lamp) {
                    val behind=if(left)pack.floats[i*16]>=16f else pack.floats[i*16+2]<=16f
                    check(behind) { "$p item $id obscures the rein hand" }
                }
            }
        }
    }

    private fun highline() {
        val loop=TrailPose.entries.filter { it.highline }
        check(loop.map { it.slot }==(146..157).toList())
        check(loop.map { it.lineStep }==(0..11).toList())
        check(TrailPose.entries.filter { it.rope && !it.highline }.map { it.slot }==listOf(3,4,5))
        check(TrailPose.entries.all { it.highline || it.lineStep == -1 })
        for((i,p) in loop.withIndex()) {
            val a=checkNotNull(p.arc)
            check(p.rope && !p.combat && !p.alive && !p.working && !p.arcfall)
            check(p.airborne==(i<10) && p.airborne==(maxOf(p.heelY,p.toeY)<44))
            check(p.lineX==11.5f+p.handX && p.lineY==.5f+p.handY)
            check(p.lineX>=p.headX+13 && p.lineY<=a.backY-30f)
            check(a.backX in 24..26 && a.backY in 16..23)
        }
        check(loop[0].lineY<loop[1].lineY && loop[2].lineY<loop[3].lineY)
        check(loop[0].heelY>loop[0].toeY && loop[2].heelY<loop[2].toeY)
        check(loop[7].toeY<loop[6].toeY && loop[6].toeY<loop[4].toeY)
        check(loop[10].chest<loop[11].chest)
    }

    private fun corolla() {
        fun spell(id:Int,burst:Int,dx:Int=0,dy:Int=0)=RootsPanel(0,IntArray(28),IntArray(0),IntArray(0),
            castWord=id or (36 shl 4) or (burst shl 12) or (36 shl 16),castX=dx,castY=dy)
        val b=LumenQuadBatch(448)
        val lens=LumenQuadBatch(20)
        val full=LumenQuadBatch(447)
        val small=LumenQuadBatch(19)
        for(kind in 1..11)for(burst in 0..12) {
            val s=spell(kind,burst)
            b.clear()
            lens.clear()
            check(Corolla.behind(b,s,42f,50f,26.7f,0.0,0.0))
            Corolla.cast(lens,s,42f,50f,26.7f,0.0,0.0)
            val n=if(burst!=0)20 else when(kind) { 1->16;2->11;else->14 }
            check(b.count==n && lens.count==n && b.dropped==0 && lens.dropped==0)
            for(i in 0 until n*16)check(b.floats[i].isFinite() && b.floats[i]==lens.floats[i])
            check(!Corolla.behind(full,s,42f,50f,9f,0.0,0.0))
            Corolla.cast(small,s,42f,50f,9f,0.0,0.0)
            check(small.count==0 && full.count==0 && small.dropped==0 && full.dropped==0)
        }
        for(u in floatArrayOf(9f,16.75f,26.7f,36f,72f)) {
            var last=0f
            for(beat in 12 downTo 1) {
                b.clear()
                Corolla.briar(b,0f,0f,u,beat)
                check(b.count==20)
                var radius=0f
                for(j in 0..4) {
                    val o=(j*4+1)*16
                    val x=(b.floats[o]+b.floats[o+2])*.5f
                    val y=(b.floats[o+1]+b.floats[o+3])*.5f
                    val r=kotlin.math.hypot(x,y)/u
                    check(r in .47f..1.14f && r>last && (j==0 || kotlin.math.abs(radius-r)<.001f))
                    radius=r
                }
                last=radius
            }
        }
        b.clear()
        for(c in listOf(null,spell(7,6,145),spell(7,6,0,-161),spell(0,7),spell(12,3)))
            check(!Corolla.behind(b,c,10f,10f,9f,0.0,0.0))
        check(b.count==0 && b.dropped==0)
    }

    private fun recurve() {
        val set=TrailPose.entries.filter { it.recurve }
        check(set.map { it.slot }==(208..215).toList())
        check(set.map { it.recurveStep }==(0..7).toList())
        val b=LumenQuadBatch(256,16)
        val normal=TrailPose.NORMAL
        for(kind in 1..2)for(left in listOf(true,false)) {
            fun snapshot(t:Int,grip:Int=0,held:Int=0,burst:Int=0):RootsPanel {
                val vx=if((t>32) xor left) -36 else 36
                val word=if(t<0)0 else kind or (t shl 4) or (burst shl 12) or ((vx and 255) shl 16)
                return RootsPanel(0,IntArray(28).apply { this[7]=80 },IntArray(0),IntArray(0),
                    guarding=held,guardRest=if(held==0)0 else held+6,
                    focusWord=(kind shl 8) or (grip shl 16) or 80 or (if(left && grip>0)1 shl 20 else 0),
                    castWord=word)
            }
            for(t in 0..48) {
                val s=snapshot(t)
                val pose=Recurve.layer(normal,s,true)
                val step=when(t){
                    in 0..7 -> t/2
                    in 33..40 -> 4
                    in 41..47 -> 5
                    else -> -1
                }
                check(pose.recurveStep==step)
                if(pose.recurve)check(Recurve.left(s,pose,!left)==left)
                check(Recurve.layer(normal,s,false)==normal)
                check(Recurve.layer(TrailPose.DRIVE,s,true)==TrailPose.DRIVE)
                check((Recurve.cue(s,1,100)!=null)==(t in 33..47))
                check(Recurve.cue(s,1,24)==null && Recurve.cue(s,3,100)==null)
            }
            for(t in 1..8) {
                val s=snapshot(-1,t,11+t)
                val pose=Recurve.layer(TrailPose.DEFLECT,s,true)
                check(pose.recurveStep==if(t>4)6 else 7)
                check(Recurve.left(s,pose,!left)==left)
                check(Recurve.cue(s,1,30)?.startsWith("Caught")==true)
                b.clear()
                Recurve.ring(b,pose,s,48f,48f,32f,left)
                check(b.count==8 && b.dropped==0)
            }
            check(Recurve.caught(snapshot(-1,9,20))==0)
            check(Recurve.caught(snapshot(-1,8,0))==0)
            check(Recurve.age(snapshot(33,burst=1))== -1)
            check(Recurve.age(snapshot(1,burst=12))==1)
            check(Recurve.age(snapshot(5,burst=8))== -1)
        }
    }

    private fun pivot() {
        val run=TrailPose.RUN_2
        val idle=TrailPose.REST
        val field=page()
        val bank=IntArray(28).apply { this[0]=0x464f5231;this[6]=1;this[3]=251;this[12]=1 }
        val wet=RootsPanel(0,field.p,field.forest,field.geology,ford=checkNotNull(Fordlight.read(bank)))
        val turns=TrailPose.entries.filter { it.pivot }
        check(turns.map { it.slot }==(196..207).toList())
        check(turns.map { it.pivotStep }==(0..11).toList())
        for((i,p) in turns.withIndex()){
            val stop=i in 4..7
            val dx=if(stop)0.0 else -.11
            val ordinary=if(stop)idle else run
            check(p.alive && !p.gait && !p.combat && !p.airborne && p.arc!=null)
            check(PivotStep.layer(ordinary,i,dx,field,true)==p)
            check(PivotStep.layer(ordinary,i,dx,field,false)==ordinary)
            for(excluded in listOf(page(low=true),page(guarding=1),page(riding=true),
                page(line=IntArray(28)),page(alive=false),wet,null)){
                check(PivotStep.layer(ordinary,i,dx,excluded,true)==ordinary)
            }
            for(special in TrailPose.entries) if(!special.gait && special.slot !in 12..17)
                check(PivotStep.layer(special,i,dx,field,true)==special)
        }
        // The grip follows the rear glove. Even on a low pivot the tip
        // clears the floor and the point stays below the visor.
        for(p in TrailPose.entries.filter { it.gait || it.pivot || it.highstep || it.downstep || it.sailstep ||
            it.arcfall || it.slot in 12..17 }) for(shield in listOf(0,1 shl 5))
        for(left in listOf(false,true)) {
            val b=LumenQuadBatch(100,64)
            val rear=if(shield!=0) -20 else p.lampX-19
            val tip=24+minOf(1,p.lampY-27)+18
            check(page(worn=(1 shl 13) or shield).outfit(b,16f,24f,32f,left,0,false,pose=p))
            val x=if(left)16-rear-3 else 16+rear
            check(tip+2<=46 && tip>14+p.headY && (0 until b.count).any {
                val k=it*16
                b.floats[k]==x.toFloat() && b.floats[k+2]==x+3f &&
                    b.floats[k+1]==tip.toFloat() && b.floats[k+3]==tip+2f
            }) { "rear knife $p $left $shield" }
        }
        val feet=HeroPivot()
        for(side in listOf(-1,1)){
            feet.clear()
            var pos=-.45
            var tick=0L
            fun move(d:Double,enabled:Boolean=true,grounded:Boolean=true,dy:Double=0.0):Int {
                pos+=d*side
                tick++
                val result=feet.observe(tick,pos,1.28+dy,grounded,enabled)
                check(feet.observe(tick,pos,1.28+dy,grounded,enabled)==result)
                return result
            }
            repeat(8){check(move(0.0)== -1)}
            repeat(8){check(move(.11)==8+it/2 && feet.left==(side<0))}
            repeat(8){check(move(-.11)==it/2 && feet.left==(side>0))}
            repeat(8){check(move(0.0)==4+it/2 && feet.left==(side>0))}
            check(move(0.0)== -1)
            repeat(4){check(move(.03)== -1)}
            repeat(4){check(move(-.11)== -1)}
            check(move(.11)==0)
            check(move(.11,grounded=false)== -1)
            repeat(5){check(move(.11)== -1)}
            check(move(-.11,enabled=false)== -1)
            repeat(5){check(move(.11)== -1)}
            check(move(-.11,dy=1.0)== -1)
            check(move(20.0)== -1)
            repeat(5){check(move(.11)== -1)}
            tick++
            check(move(-.11)== -1)
            check(move(Double.NaN)== -1)
        }
    }

    private fun tidehand() {
        val cast=TrailPose.entries.filter { it.tidehand }
        check(cast.map { it.slot }==(184..195).toList())
        check(cast.map { it.tideStep }==(0..11).toList())
        check(TrailPose.entries.all { it.tidehand || it.tideStep == -1 })
        val bare=page()
        val b=LumenQuadBatch(1,1)
        for((i,p) in cast.withIndex()) {
            val a=checkNotNull(p.arc)
            check(!p.working && !p.combat && !p.airborne && !p.rope && !p.low)
            check(maxOf(p.heelY,p.toeY)==44 && p.facesLeft(true,null) && !p.facesLeft(false,null))
            if(i in 4..7)check(p.heelY==44 && p.toeY==44 && p.heel==8 && p.toe==23)
            val dx=27+p.handX-a.backX
            val dy=24+p.handY-a.backY
            check(dx*dx+dy*dy in 60..75)
            for(left in listOf(true,false))for(unit in listOf(11.75f,32f,62.25f)) {
                b.clear()
                val scale=unit/32
                check(!bare.outfit(b,16f,24f,unit,left,0,false,pose=p))
                check(b.dropped==0 && b.count==1)
                check(b.flags[0]==(LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL))
                val f=b.floats
                check(f[0]==16f-(if(left)48 else 12)*scale && f[1]==24f-34*scale)
                check(f[2]-f[0]==60*scale && f[3]-f[1]==48*scale)
                val l=434+i*64
                check((f[4]*TrailSheet.WIDTH).roundToInt()==if(left)l+60 else l)
                check((f[6]*TrailSheet.WIDTH).roundToInt()==if(left)l else l+60)
                check((f[5]*TrailSheet.HEIGHT).roundToInt()==262 && (f[7]*TrailSheet.HEIGHT).roundToInt()==310)
                val tx=12.5f+TidehandArt.tipX(p)
                val x=if(left)f[2]-tx*scale else f[0]+tx*scale
                check(x==16f+(if(left)-1 else 1)*(TidehandArt.tipX(p)+.5f)*scale)
                check(f[1]+(34.5f+TidehandArt.tipY(p))*scale==24f+(TidehandArt.tipY(p)+.5f)*scale)
            }
        }
        check(TidehandArt.tipY(cast[1])<TidehandArt.tipY(cast[0]))
        check(TidehandArt.tipX(cast[3])>TidehandArt.tipX(cast[2]))
        check(TidehandArt.tipY(cast[8])>TidehandArt.tipY(cast[7]))
        check(TidehandArt.tipY(cast[10])<TidehandArt.tipY(cast[8]))
    }

    private fun lowWalk() {
        val low=TrailPose.entries.filter { it.lowstep }
        check(low.map { it.slot }==(172..183).toList())
        check(low.map { it.lowStep }==(0..11).toList())
        check(TrailPose.entries.filter { it.low && !it.lowstep }.map { it.slot }==listOf(0,1,2))
        check(TrailPose.entries.all { it.lowstep || it.lowStep == -1 })
        for((i,p) in low.withIndex()) {
            val arc=checkNotNull(p.arc)
            check(p.low && !p.combat && !p.gait && !p.airborne && !p.working && !p.suspension)
            check(maxOf(p.heelY,p.toeY)==44 && p.facesLeft(true,null) && !p.facesLeft(false,null))
            check(arc.rearY>p.chest+21 && arc.leadY>p.chest+21)
            if(i<8) {
                val other=low[(i+4)%8]
                val next=low[(i+1)%8]
                check(p.heel==other.toe && p.toe==other.heel && p.heelY==other.toeY && p.toeY==other.heelY)
                check((minOf(p.heelY,p.toeY)==44)==(i%4==0))
                if(i<4)check(p.toe-next.toe==4 && p.toeY==44)
                else check(p.heel-next.heel==4 && p.heelY==44)
                if(i<2)check(p.handX-next.handX==4 && p.handY==19 && next.handY==19)
                check(p.headY>=10)
            }
        }
        for(i in 8..10)check(low[i].headY>low[i+1].headY && low[i].chest>low[i+1].chest)
    }

    private fun crosscut() {
        val cuts=TrailPose.entries.filter { it.crosscut }
        check(cuts.map { it.slot }==(166..171).toList())
        check(cuts.map { it.crossStep }==(0..5).toList())
        check(TrailPose.entries.all { it.crosscut || it.crossStep == -1 })
        val twins=page(worn=1 shl 13)
        val b=LumenQuadBatch(1,1)
        // Five wrist blocks and two seven-block knives in fallback art.
        val packed=LumenQuadBatch(19,19)
        for((i,p) in cuts.withIndex()) {
            val arc=checkNotNull(p.arc)
            check(p.combat && !p.airborne && !p.guard && !p.silk && !p.spear && !p.working)
            check(maxOf(p.heelY,p.toeY)==44 && p.facesLeft(true,null) && !p.facesLeft(false,null))
            for(offhand in listOf(true,false)) {
                val dx=CrosscutArt.tipX(p,offhand)-(if(offhand)arc.backX-16 else 11+p.handX)
                val dy=CrosscutArt.tipY(p,offhand)-(if(offhand)arc.backY-24 else p.handY)
                check(dx*dx+dy*dy in 380..420)
            }
            for(left in listOf(false,true))for(foundry in listOf(false,true)) {
                b.clear()
                b.artReady=foundry
                check(twins.outfit(b,16f,24f,32f,left,0,false,pose=p))
                check(b.count==1 && b.dropped==0)
                check(b.flags[0]==(LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL))
                val f=b.floats
                check(f[0]==(if(left)-22f else -18f) && f[1]==-4f && f[2]-f[0]==72f && f[3]==44f)
                val x=1018+i*76
                check((f[4]*TrailSheet.WIDTH).roundToInt()==if(left)x+72 else x)
                check((f[6]*TrailSheet.WIDTH).roundToInt()==if(left)x else x+72)
                check((f[5]*TrailSheet.HEIGHT).roundToInt()==210 && (f[7]*TrailSheet.HEIGHT).roundToInt()==258)
                // Even a stale buckler in a mixed snapshot stays behind
                // both hands. It cannot replace either fitted blade.
                packed.clear()
                packed.artReady=foundry
                check(page(worn=(1 shl 13) or 32).outfit(packed,16f,24f,32f,left,0,false,pose=p))
                check(packed.count>1 && packed.dropped==0)
                val end=(packed.count-1)*16
                for(n in 0..7)check(packed.floats[end+n]==f[n])
                for(mode in 0..2) {
                    packed.clear()
                    val s=if(mode==0)page(worn=1) else twins
                    s.outfit(packed,16f,24f,32f,left,0,mode==1,animate=mode!=2,pose=p)
                    check(packed.count>0 && packed.dropped==0)
                    for(n in 0 until packed.count)check(packed.flags[n] and 255!=LumenQuadBatch.TEX_SURVEYOR)
                }
            }
        }
        check(CrosscutArt.tipX(cuts[1])==32 && CrosscutArt.tipX(cuts[3],true)==32)
        check(CrosscutArt.tipX(cuts[2])<CrosscutArt.tipX(cuts[2],true))
        check(CrosscutArt.tipY(cuts[2])< -20 && CrosscutArt.tipY(cuts[2],true)< -20)
        check(cuts[1].heelY<44 && cuts[4].toeY<44 && cuts[2].chest>cuts[5].chest)
    }

    private fun silkcut() {
        val cuts=TrailPose.entries.filter { it.silk }
        check(cuts.map { it.slot }==(158..165).toList())
        check(cuts.map { it.silkStep }==(0..7).toList())
        check(TrailPose.entries.all { it.silk || it.silkStep == -1 })
        val sword=page(worn=1 shl 12)
        val b=LumenQuadBatch(1,1)
        val other=LumenQuadBatch(32,32)
        for((i,p) in cuts.withIndex()) {
            check(p.combat && !p.guard && !p.spear && !p.maul && !p.working && !p.airborne)
            check(p.facesLeft(true,null) && !p.facesLeft(false,null))
            check(maxOf(p.heelY,p.toeY)==44)
            val dx=SilkcutArt.tipX(p)-11-p.handX
            val dy=SilkcutArt.tipY(p)-p.handY
            check(dx*dx+dy*dy in 1080..1240)
            for(left in listOf(false,true))for(foundry in listOf(false,true)) {
                b.clear()
                b.artReady=foundry
                check(sword.outfit(b,16f,24f,32f,left,0,false,pose=p))
                check(b.count==1 && b.dropped==0)
                check(b.flags[0]==(LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL))
                val f=b.floats
                check(f[0]==(if(left)-38f else 10f) && f[1]==-2f && f[2]-f[0]==60f && f[3]==46f)
                val x=290+i*64
                check((f[4]*TrailSheet.WIDTH).roundToInt()==if(left)x+60 else x)
                check((f[6]*TrailSheet.WIDTH).roundToInt()==if(left)x else x+60)
                check((f[5]*TrailSheet.HEIGHT).roundToInt()==210 && (f[7]*TrailSheet.HEIGHT).roundToInt()==258)
                // A changed kit, editing or disabled animation cannot
                // put a lit Wire edge over a different live action.
                for(which in 0..2) {
                    other.clear()
                    other.artReady=foundry
                    val s=if(which==0)page(worn=1) else sword
                    s.outfit(other,16f,24f,32f,left,0,which==1,animate=which!=2,pose=p)
                    check(other.dropped==0 && other.count>0)
                    for(q in 0 until other.count)check(other.flags[q] and 255!=LumenQuadBatch.TEX_SURVEYOR)
                }
            }
        }
        check(SilkcutArt.tipY(cuts[0])<0 && SilkcutArt.tipY(cuts[2])>0)
        check(SilkcutArt.tipX(cuts[1])>SilkcutArt.tipX(cuts[0]))
        check(SilkcutArt.tipY(cuts[7])<SilkcutArt.tipY(cuts[6]))
        check(cuts[2].heelY<44 && cuts[4].toeY<44 && cuts[7].toeY<cuts[6].toeY)
    }

    private fun shorthaft() {
        val cuts=TrailPose.entries.filter { it.shorthaft }
        check(cuts.map { it.slot }==(140..145).toList())
        check(cuts.map { it.shortStep }==(0..5).toList())
        check(TrailPose.entries.all { it.shorthaft || it.shortStep == -1 })
        check(ShorthaftArt.tipX(cuts[1])>ShorthaftArt.tipX(cuts[0]))
        check(ShorthaftArt.tipX(cuts[1])-ShorthaftArt.tipX(cuts[4])>=10)
        check(cuts[1].heelY<44 && cuts[4].toeY<44 && cuts[2].chest>cuts[4].chest)
        val spear=page(worn=1)
        val b=LumenQuadBatch(1,1)
        for((i,p) in cuts.withIndex()) {
            check(p.combat && !p.spear && !p.spell && !p.guard && !p.alive && !p.airborne)
            check(maxOf(p.heelY,p.toeY)==44)
            val a=checkNotNull(p.arc)
            val dx=27+p.handX-a.backX
            val dy=24+p.handY-a.backY
            check(dx*dx+dy*dy in 132..151)
            val reach=ShorthaftArt.tipX(p)-11-p.handX
            val lift=ShorthaftArt.tipY(p)-p.handY
            check(reach*reach+lift*lift in 320..410)
            check(kotlin.math.abs(reach*dy-lift*dx)<=10)
            for(left in listOf(false,true)) for(foundry in listOf(false,true)) {
                b.clear()
                b.artReady=foundry
                check(spear.outfit(b,16f,24f,32f,left,0,false,pose=p))
                check(b.count==1 && b.dropped==0)
                check(b.flags[0]==(LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL))
                val f=b.floats
                check(f[0]==(if(left)-18f else -14f) && f[1]==6f && f[2]-f[0]==64f && f[3]==46f)
                val u=1406+i*68
                check((f[4]*TrailSheet.WIDTH).roundToInt()==if(left)u+64 else u)
                check((f[6]*TrailSheet.WIDTH).roundToInt()==if(left)u else u+64)
                check((f[5]*TrailSheet.HEIGHT).roundToInt()==158)
                check((f[7]*TrailSheet.HEIGHT).roundToInt()==198)
            }
        }
    }

    private fun arcfall() {
        val poses=TrailPose.entries.filter { it.arcfall }
        check(poses.map { it.slot }==(84..93).toList())
        check(poses.first()==TrailPose.AIR_LAUNCH && poses.last()==TrailPose.LAND_RISE)
        for(p in poses) {
            check(p.alive && !p.gait && !p.archery && !p.working && !p.spear && !p.dodge)
            check(p.airborne==(p.slot<=90) && p.landing!=p.airborne)
            val sole=maxOf(p.heelY,p.toeY)
            check(if(p.landing)sole==44 else sole<44)
        }
        check(TrailPose.LAND_TOUCH.toeY==44 && TrailPose.LAND_TOUCH.heelY<44)
        check(TrailPose.LAND_SINK.heelY==44 && TrailPose.LAND_SINK.headY>TrailPose.LAND_RISE.headY)
        // High shot on the deepest backswing, directly after spending the
        // last arrow. A short batch must fall back without a detached sleeve.
        val stride=TrailPose.RUN_1
        val archer=page(worn=2)
        val paid=checkNotNull(Fletching.accepted(5,10,6,(75 shl 16) or (-50 and 65535)))
        val release=checkNotNull(paid.pose(5,10,archer.worn,11))
        for(left in listOf(false,true))for(reserve in 0..1) {
            val hand=LumenQuadBatch(38,reserve)
            check(archer.outfit(hand,16f,24f,32f,left,0,false,pose=stride,shot=paid,release=release))
            check(hand.dropped==0 && hand.count in 1..38)
            if(reserve!=0) {
                check((0 until hand.count).all { hand.flags[it] and LumenQuadBatch.FLAG_CRITICAL!=0 })
                continue
            }
            check(hand.count>32)
            val eye=if(left)10.5f-stride.headX else 21.5f+stride.headX
            val row=10.5f+stride.headY
            for(i in 0 until hand.count) {
                val j=i*16
                val f=hand.floats
                check(f[j]>eye || f[j+2]<eye || f[j+1]>row || f[j+3]<row)
            }
        }
    }

    private fun tallow() {
        val hero=page()
        val rest=TrailPose.REST
        val shake=TrailPose.entries.filter { it.rainruff }
        check(shake.map { it.slot }==(349..354).toList())
        check(shake.all { it.alive && !it.airborne && !it.combat && it.heelY==44 && it.toeY==44 })
        check((0..359).map { Tallow.rain(rest,it,hero,true) }.filter { it.rainruff }.distinct()==shake)
        for(status in com.shamelessabyss.vesperwake.core.RainShelterStatus.entries)
            check(Tallow.exposed(status)==(status==com.shamelessabyss.vesperwake.core.RainShelterStatus.WET_EXPOSED))
        for(age in -1..360) {
            for(other in TrailPose.entries) if(other.slot !in 12..17)check(Tallow.rain(other,age,hero,true)==other)
            check(Tallow.rain(rest,age,hero,false)==rest)
            for(s in listOf(page(alive=false),page(low=true),page(guarding=1),page(riding=true),null))
                check(Tallow.rain(rest,age,s,true)==rest)
            check(Tallow.rain(rest,age,hero,true).rainruff==(age in 72..109))
        }
        val cels=TrailPose.entries.filter { it.tallow }
        check(cels.map { it.slot }==(216..221).toList())
        check((0..359).map { Tallow.layer(rest,it,hero,true) }.filter { it.tallow }.distinct()==cels)
        check(cels.all { it.alive && !it.combat && it.heelY==44 && it.toeY==44 })
        check(Tallow.age(359,1,true,true)==0 && Tallow.age(73,0,true,true)==73)
        check(Tallow.age(73,2,true,true)==75 && Tallow.age(73,2,false,true)==0)
        for(gap in listOf(-1L,13L,Long.MAX_VALUE)) check(Tallow.age(73,gap,true,true)==0)
        check(Tallow.age(73,1,true,false)== -1)
        val intent=com.shamelessabyss.vesperwake.core.MobileIntent()
        check(Tallow.quiet(intent))
        for(c in listOf(intent.copy(moveHeld=true),intent.copy(aimActive=true),intent.copy(moveAxis=.01),
            intent.copy(aimHeld=true),intent.copy(mineRequested=true),intent.copy(locked=true)))check(!Tallow.quiet(c))
        for(age in -1..360) {
            for(other in TrailPose.entries) if(other.slot !in 12..17)check(Tallow.layer(other,age,hero,true)==other)
            check(Tallow.layer(rest,age,hero,false)==rest)
            for(s in listOf(page(alive=false),page(low=true),page(guarding=1),page(riding=true),null))
                check(Tallow.layer(rest,age,s,true)==rest)
            check(Tallow.layer(rest,age,hero,true).tallow==(age in 48..128))
        }
    }

    private fun lastwick() {
        val cels=TrailPose.entries.filter { it.lastwick }
        check(cels.map { it.slot }==(222..233).toList() && cels.map { it.lastStep }==(0..11).toList())
        check(TrailPose.entries.all { it.lastwick || it.lastStep == -1 })
        check(cels.all { !it.airborne && !it.combat && !it.alive && maxOf(it.heelY,it.toeY)==44 })
        check(cels.take(6).zipWithNext().all { (a,b) -> a.headY<b.headY })
        check(cels.drop(5).zipWithNext().all { (a,b) -> a.headY>b.headY })
        check(cels[5].headY>=26 && cels[5].lampY==37 && cels[11].headY==0)
    }

    private fun shearlight() {
        val cels=TrailPose.entries.filter { it.shear }
        check(cels.map { it.slot }==(234..241).toList() && cels.map { it.shearStep }==(0..7).toList())
        check(TrailPose.entries.all { it.shear || it.shearStep == -1 })
        check(cels.all { it.arc!=null && it.toeY==44 && !it.airborne && !it.combat && !it.working })
        check(cels.map { 27+it.handX }==listOf(26,28,28,28,26,17,10,13))
        check(cels.map { 24+it.handY }==listOf(20,12,7,11,17,23,26,22))
        check(cels.map { it.lampX }==listOf(3,2,2,1,1,2,5,1))
        check(cels.map { it.lampY }==listOf(29,30,31,31,30,28,27,15))
        check(cels[2].heelY<cels[3].heelY && cels[3].heelY<cels[4].heelY)
        check(24+cels[6].handY==cels[6].lampY-1)
    }

    private fun slipwake() {
        val cels=TrailPose.entries.filter { it.slip }
        check(cels.map { it.slot }==(242..252).toList() && cels.map { it.slipStep }==(0..10).toList())
        check(TrailPose.entries.all { it.slip || it.slipStep == -1 })
        check(cels.all { it.arc!=null && !it.airborne && !it.combat && !it.working && it.heel<it.toe })
        check(cels.map { it.heelY }==listOf(44,44,44,44,42,39,38,40,42,44,44))
        check(cels.map { it.toeY }==listOf(44,42,39,41,44,44,44,44,44,44,44))
        check(cels.all { maxOf(it.heelY,it.toeY)==44 })
        check(cels.take(5).zipWithNext().all { (a,b) -> a.headY<b.headY })
        check(cels.drop(4).zipWithNext().all { (a,b) -> a.headY>b.headY })
        check(cels.minBy { it.lampY }.slipStep==5)
        check(cels.minBy { checkNotNull(it.arc).scarfY }.slipStep==5)
    }

    private fun snare() {
        val cuts=TrailPose.entries.filter { it.snare }
        check(cuts.map { it.slot }==(261..265).toList() && cuts.map { it.snareStep }==(0..4).toList())
        check(TrailPose.entries.all { it.snare || it.snareStep == -1 })
        check(cuts.maxBy { SnareArt.tipX(it) }==cuts[1] && cuts.maxBy { SnareArt.tipY(it) }==cuts[2])
        check(SnareArt.tipX(cuts[1])-SnareArt.tipX(cuts[3])>=14)
        check(cuts[1].headX-cuts[3].headX>=8)
        val hook=page(worn=1 shl 14)
        val b=LumenQuadBatch(1,1)
        for((i,p) in cuts.withIndex()) {
            check(p.combat && !p.spear && !p.spell && !p.guard && !p.alive && !p.airborne)
            check(p.heel==5 && p.toe==24 && p.toeY==44 && p.heelY==44)
            val arc=checkNotNull(p.arc)
            val dx=27+p.handX-arc.backX
            val dy=24+p.handY-arc.backY
            check(dx*dx+dy*dy in 95..120)
            val reach=SnareArt.tipX(p)-11-p.handX
            val lift=SnareArt.tipY(p)-p.handY
            check(kotlin.math.abs(reach*dy-lift*dx)<=10)
            for(left in listOf(false,true))for(foundry in listOf(false,true)) {
                b.clear()
                b.artReady=foundry
                check(hook.outfit(b,16f,24f,32f,left,0,false,pose=p))
                check(b.count==1 && b.dropped==0)
                check(b.flags[0]==(LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL))
                val f=b.floats
                check(f[0]==(if(left)-36f else 0f) && f[1]==0f && f[2]-f[0]==68f && f[3]==46f)
                val x=1586+i*72
                check((f[4]*TrailSheet.WIDTH).roundToInt()==if(left)x+68 else x)
                check((f[6]*TrailSheet.WIDTH).roundToInt()==if(left)x else x+68)
                check((f[5]*TrailSheet.HEIGHT).roundToInt()==314)
                check((f[7]*TrailSheet.HEIGHT).roundToInt()==360)
            }
        }
    }

    private fun highstep() {
        val cels=TrailPose.entries.filter { it.highstep }
        check(cels.map { it.slot }==(253..260).toList() && cels.map { it.highStep }==(0..7).toList())
        check(TrailPose.entries.all { it.highstep || it.highStep == -1 })
        check(cels.all { it.arc!=null && it.alive && !it.gait && !it.airborne && !it.combat && !it.working })
        check(cels.map { it.heelY }==listOf(41,37,34,35,38,42,44,44))
        check(cels.map { it.toe }==listOf(25,25,24,23,22,21,21,21))
        check(cels.all { it.toeY==44 && it.toe+6>=25 && it.heel<it.toe })
        check(cels.maxBy { it.headY }.highStep==1 && cels.minBy { it.headY }.highStep==5)
        check(cels.minBy { it.lampY }.highStep==3)
        check(cels.minBy { checkNotNull(it.arc).scarfY }.highStep==2)
    }

    private fun windrun() {
        val run=TrailPose.entries.filter { it.windrun }
        check(run.map { it.slot }==(299..310).toList())
        check(TrailPose.entries.all { it.windrun || it.windStep == -1 })
        for((i,p) in run.withIndex()) {
            val arc=checkNotNull(p.arc)
            val other=run[(i+6)%12]
            val opposite=checkNotNull(other.arc)
            check(p.windStep==i && p.name=="WINDRUN_$i")
            check(p.alive && p.gait && !p.airborne && !p.combat && !p.working)
            check(p.facesLeft(true,null) && !p.facesLeft(false,null))
            check(TrailSheet.left(p)==1190+36*i && TrailSheet.top(p)==366)
            check(p.suspension==(i%6>=4))
            check((p.toeY==44)==(i in 0..3) && (p.heelY==44)==(i in 6..9))
            check(maxOf(p.toeY,p.heelY)==when(i%6){4->40;5->42;else->44})
            check(p.heel==other.toe && p.heelY==other.toeY)
            check(arc.rearX==opposite.leadX && arc.rearY==opposite.leadY)
            if(i%6<4) {
                val foot=if(i<6)p.toe else p.heel
                val phase=i%6
                check(foot==listOf(22,18,15,11)[phase])
                val drift=foot+phase*com.shamelessabyss.vesperwake.core.SurveyorStride.CYCLE*32/12-22
                check(kotlin.math.abs(drift)<=.5)
            }
            check(arc.rearY<p.heelY && arc.leadY<p.toeY)
            check(minOf(p.heelY,p.toeY)>p.lampY+8)
        }
        check(run[2].chest>run[0].chest && run[5].chest<run[3].chest)
        check(run[7].toeY<=33 && run[8].toe<checkNotNull(run[8].arc).leadX)
        check(run[0].handX<run[6].handX && run[0].lampX<run[6].lampX)
        check(run.map { it.lampY }.distinct().size>=6 && run.map { it.arc!!.scarfY }.distinct().size>=6)
    }

    private fun bellvault() {
        val strike=TrailPose.entries.filter { it.bellvault }
        check(strike.map { it.slot }==(311..315).toList())
        check(TrailPose.entries.all { it.bellvault || it.vaultStep == -1 })
        for((i,p) in strike.withIndex()) {
            val arc=checkNotNull(p.arc)
            check(p.vaultStep==i && p.name=="BELLVAULT_$i")
            check(p.maul && p.combat && !p.alive && !p.airborne && !p.suspension)
            check(p.toe==24 && p.toeY==44 && (p.heelY<44)==(i==0 || i==3))
            check(TrailSheet.left(p)==1622+36*i && TrailSheet.top(p)==366)
            // Follow the tangent of the actual baked handle through both gloves.
            check(27+p.handX-arc.backX==listOf(6,6,6,5,4)[i])
            check(24+p.handY-arc.backY==listOf(2,1,1,-3,-5)[i])
        }
        // A reduced-motion vault holds the real coiled pose. Neither
        // armour nor the generic held-item path may replace its two grips.
        val coil=strike[2]
        val maul=1 shl 15
        val armour=(1 shl 6) or (1 shl 7) or (1 shl 8) or (1 shl 9)
        val b=LumenQuadBatch(64,64)
        for(left in listOf(false,true))for(native in listOf(false,true))
            for(worn in listOf(maul,maul or armour))for(moving in listOf(false,true)) {
                b.clear()
                b.artReady=native
                check(page(worn).outfit(b,16f,24f,32f,left,0,false,animate=moving,pose=coil))
                check(b.dropped==0 && b.count in 1..64)
                val f=b.floats
                val j=(0 until b.count).single { i ->
                    b.flags[i]==(LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL) &&
                        f[i*16+2]-f[i*16]==44f && f[i*16+3]-f[i*16+1]==48f
                }*16
                check(f[j]==if(left)-24f else 12f)
                check(f[j+1]==2f)
                check((f[j+4]*TrailSheet.WIDTH).roundToInt()==if(left)1858 else 1814)
                check((f[j+5]*TrailSheet.HEIGHT).roundToInt()==106)
                check((f[j+6]*TrailSheet.WIDTH).roundToInt()==if(left)1814 else 1858)
            }
        check(strike[1].chest>strike[0].chest && strike[2].headX<strike[1].headX)
        check(strike[3].chest<strike[2].chest && strike[4].handY<strike[3].handY)
    }

    private fun kestrel() {
        val rise=TrailPose.entries.filter { it.kestrel }
        check(rise.map { it.slot }==(316..319).toList())
        check(TrailPose.entries.all { it.kestrel || it.liftStep == -1 })
        for((i,p) in rise.withIndex()) {
            val a=checkNotNull(p.arc)
            check(p.liftStep==i && p.name=="KESTREL_$i")
            check(p.alive && p.airborne && !p.gait && !p.arcfall && !p.landing && !p.swimming)
            check(!p.combat && !p.working && !p.highline && !p.suspension)
            check(p.facesLeft(true,null) && !p.facesLeft(false,null))
            check(TrailSheet.left(p)==1802+36*i && TrailSheet.top(p)==366)
            check(p.heelY<44 && p.toeY<44 && p.heelY>a.rearY && p.toeY>a.leadY)
            check(p.heel<p.toe && a.rearX<a.leadX && a.scarfY<p.lampY)
        }
        val crest=rise[2]
        check(rise.minBy { it.heelY }==rise[1] && rise.minBy { it.toeY }==crest)
        check(rise.minBy { it.headY }==crest && rise.maxBy { it.lampY }==crest)
        check(rise.minBy { checkNotNull(it.arc).scarfY }==crest)
        check(rise.map { it.arc!!.scarfY }.distinct().size==4)
    }

    private fun zenith() {
        val strokes=TrailPose.entries.filter { it.zenith }
        check(strokes.map { it.slot }==(320..325).toList())
        check(TrailPose.entries.all { it.zenith || it.zenithStep == -1 })
        for((i,p) in strokes.withIndex()) {
            val a=checkNotNull(p.arc)
            check(p.zenithStep==i && p.name=="ZENITH_$i")
            check(p.working && p.toolStep == -1 && !p.alive && !p.combat && !p.airborne)
            check(p.facesLeft(true,null) && !p.facesLeft(false,null))
            check(TrailSheet.left(p)==2+36*i && TrailSheet.top(p)==418)
            check(p.toe==23 && p.toeY==44 && p.heelY in 40..44)
            check(p.heelY>a.rearY && p.toeY>a.leadY && a.rearX<a.leadX)
        }
        check(strokes.maxBy { it.chest }==strokes[1])
        check(strokes.minBy { it.handY }==strokes[3] && strokes.minBy { it.heelY }==strokes[3])
        check(strokes[3].handY<strokes[3].headY-14)
    }

    private fun downstep() {
        val poses=TrailPose.entries.filter { it.downstep }
        check(poses==listOf(TrailPose.DOWNSTEP_0,TrailPose.DOWNSTEP_1))
        for((i,p) in poses.withIndex()) {
            val a=checkNotNull(p.arc)
            check(p.slot==340+i && TrailSheet.left(p)==1862+i*36 && TrailSheet.top(p)==418)
            check(p.airborne && p.alive && !p.gait && !p.arcfall && !p.landing && !p.combat && !p.working)
            check(p.facesLeft(true,null) && !p.facesLeft(false,null))
            check(p.heel<a.rearX && a.rearX<a.leadX && p.heelY<p.toeY)
            check(p.heelY>a.rearY && p.toeY>a.leadY && p.toeY>TrailPose.AIR_FALL.toeY)
        }
        val (lip,drop)=poses
        check(lip.toeY==44 && lip.heelY>drop.heelY && lip.headY<drop.headY)
        check(lip.lampY>drop.lampY && drop.lampY>TrailPose.AIR_FALL.lampY)
        check(lip.handY>drop.handY && lip.arc!!.scarfY>drop.arc!!.scarfY)
    }

    private fun sounding() {
        val cuts=TrailPose.entries.filter { it.sounding }
        check(cuts.map { it.slot }==(334..339).toList())
        check(TrailPose.entries.all { it.sounding || it.soundingStep == -1 })
        for((i,p) in cuts.withIndex()) {
            val a=checkNotNull(p.arc)
            check(p.soundingStep==i && p.name=="SOUND_$i")
            check(p.working && p.toolStep == -1 && !p.alive && !p.combat && !p.airborne && !p.zenith)
            check(p.facesLeft(true,null) && !p.facesLeft(false,null))
            check(TrailSheet.left(p)==1646+36*i && TrailSheet.top(p)==418)
            check(p.toe==23 && p.toeY==44 && p.heelY in 40..44)
            check(p.heelY>a.rearY && p.toeY>a.leadY && a.rearX<a.leadX)
        }
        check(cuts.maxBy { it.handY }==cuts[3] && cuts.maxBy { it.chest }==cuts[3])
        check(cuts.minBy { it.handY }==cuts[1] && cuts.minBy { it.heelY }==cuts[3])
    }

    private fun crowncut() {
        val cuts=TrailPose.entries.filter { it.crown }
        check(cuts.map { it.slot }==(326..333).toList())
        check(TrailPose.entries.all { it.crown || it.crownStep == -1 })
        val blade=page(worn=1 shl 12)
        val b=LumenQuadBatch(1,1)
        val other=LumenQuadBatch(32,32)
        for((i,p) in cuts.withIndex()) {
            check(p.crownStep==i && p.name=="CROWN_$i" && p.combat && !p.silk && p.silkStep == -1)
            check(!p.maul && !p.guard && !p.working && !p.airborne && !p.spear)
            check(p.facesLeft(true,null) && !p.facesLeft(false,null))
            check(maxOf(p.heelY,p.toeY)==44)
            val dx=CrowncutArt.tipX(p)-11-p.handX
            val dy=CrowncutArt.tipY(p)-p.handY
            check(dx*dx+dy*dy in 1080..1240 && dy<0)
            if(i in 1..3 || i>=6)check(-dy>2*kotlin.math.abs(dx))
            for(left in listOf(false,true))for(foundry in listOf(false,true)) {
                b.clear()
                b.artReady=foundry
                check(blade.outfit(b,16f,24f,32f,left,0,false,pose=p))
                check(b.count==1 && b.dropped==0)
                check(b.flags[0]==(LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL))
                val f=b.floats
                val cut=1134+64*i
                check(f[0]==(if(left)-38f else 10f) && f[1]==-18f && f[2]-f[0]==60f && f[3]==30f)
                check((f[4]*1956).roundToInt()==if(left)cut+60 else cut)
                check((f[6]*1956).roundToInt()==if(left)cut else cut+60)
                check((f[5]*TrailSheet.HEIGHT).roundToInt()==418 && (f[7]*TrailSheet.HEIGHT).roundToInt()==466)
                for(which in 0..2) {
                    other.clear()
                    other.artReady=foundry
                    val s=if(which==0)page(worn=1) else blade
                    s.outfit(other,16f,24f,32f,left,0,which==1,animate=which!=2,pose=p)
                    check(other.dropped==0 && other.count>0)
                    for(q in 0 until other.count)check(other.flags[q] and 255!=LumenQuadBatch.TEX_SURVEYOR)
                }
            }
        }
        check(cuts[2].heelY<44 && cuts[7].toeY<cuts[6].toeY)
        check(CrowncutArt.tipX(cuts[7])<CrowncutArt.tipX(cuts[6]))
    }

    fun verify() {
        for(n in 1..24) {
            val shield=page(worn=1 shl 5,guarding=n)
            val raised=GuardMotion.takesHands(shield)
            check(raised)
            val base=TrailPose.choose(shield,true,!raised,false,7L,true)
            check(GuardMotion.layer(base,shield,90,GuardMotion.QUIET,raised).buckler)
        }
        check(!GuardMotion.takesHands(null) && !GuardMotion.takesHands(page()))
        check(!GuardMotion.takesHands(page(riding=true,guarding=21)))
        check(!GuardMotion.takesHands(page(low=true,guarding=21)))
        check(!GuardMotion.takesHands(page(alive=false,guarding=21)))
        sounding()
        downstep()
        SailstepChecks.verify()
        HeroMotionChecks.verify()
        crowncut()
        zenith()
        kestrel()
        bellvault()
        windrun()
        snare()
        highstep()
        slipwake()
        shearlight()
        lastwick()
        tallow()
        jointedGear()
        casting()
        wading()
        swimming()
        bridle()
        val passes=TrailPose.entries.filter { it.courser }
        check(passes.map { it.slot }==(294..298).toList())
        passes.forEachIndexed { i,p ->
            check(p.name=="COURSER_$i" && p.chargeStep==i && p.combat && p.arc!=null)
            check(p.toe==20 && p.toeY==40 && p.handX in -4..1 && p.handY in 0..2)
        }
        shorthaft()
        highline()
        silkcut()
        crosscut()
        lowWalk()
        tidehand()
        pivot()
        recurve()
        corolla()
        arcfall()
        archery()
        grips()
        combat()
        fieldWork()
        val hero=page()
        fun layer(dx:Double=0.0,phase:Double=0.0,t:Long=0,animate:Boolean=true,air:Boolean=false,
                  landing:Boolean=false,bird:Nightjar?=null,prior:TrailPose=TrailPose.NORMAL,
                  edit:Boolean=false,alpha:Double=1.0)=
            HeroStride.layer(prior,hero,!air,edit,dx,phase,alpha,t,animate,landing,bird)
        for(speed in listOf(.055,.11)) for(i in 0..11) {
            val phase=(i+.5)/12.0
            val step=layer(speed,phase)
            check(step.gait && step.slot==i+if(speed<.08)18 else 30)
            check(layer(-speed,phase,900)==step)
            check(step.suspension==(step.slot==35 || step.slot==41))
            check(maxOf(step.heelY,step.toeY)==if(step.suspension)42 else 44)
            check(step.handX in -4..0)
            check(layer(speed,phase,animate=false)==TrailPose.NORMAL)
            check(layer(speed,phase,landing=true)==TrailPose.NORMAL)
            check(layer(speed,phase,edit=true)==TrailPose.NORMAL)
            check(layer(speed,phase,prior=TrailPose.DRIVE)==TrailPose.DRIVE)
        }
        check(layer(.11,.01,alpha=0.0)==TrailPose.RUN_11)
        check(layer(.11,.01,alpha=1.0)==TrailPose.RUN_0)
        check((0L..479L).map{layer(t=it)}.toSet().size==6)
        val sail=Nightjar.read(IntArray(28).apply {this[0]=0x4e4a5231;this[1]=1;this[4]=1;this[6]=2})
        check((0L..27L).map{layer(t=it,air=true,bird=sail)}.toSet().size==4)
        val dive=Nightjar.read(IntArray(28).apply {
            this[0]=0x4e4a5231;this[4]=1;this[6]=1;this[11]=1;this[15]=1
        })
        check(layer(air=true,bird=dive)==TrailPose.STOOP)
        check(layer(air=true,bird=dive,t=4)==TrailPose.PLUNGE)
        check(layer(air=true,bird=dive,animate=false)==TrailPose.NORMAL)
        check(layer(air=true)==TrailPose.NORMAL)
        check(TrailSheet.MAUL_X==1764 && TrailSheet.WIDTH==1956 && TrailSheet.CLEARING_TOP==520 && TrailSheet.HEIGHT==572)
        for(unit in listOf(9f,17.25f,32f,44.125f,72f)) for(row in 1..127) {
            val origin=-85.27f
            val body=origin+(row-.72f)*unit
            for(frame in 0..23) {
                val y=TrailPose.plantedY(body,origin,unit,row-.72,frame)
                if(frame in 12..13 || frame in 18..21) check(y==body)
                else check(kotlin.math.abs(y+unit*(22f/32)-kotlin.math.floor(origin+row*unit))<.001f)
            }
            for(sign in listOf(-1,1)) {
                val drift=body+sign*.0045f*unit
                val near=TrailPose.plantedY(drift,origin,unit,row-.72+sign*.0045,0)
                check(kotlin.math.abs(near+unit*(22f/32)-kotlin.math.floor(origin+row*unit))<.001f)
                check(TrailPose.plantedY(drift,origin,unit,row-.72+sign*.0045,12)==drift)
                val off=body+sign*.005f*unit
                check(TrailPose.plantedY(off,origin,unit,row-.72+sign*.005,0)==off)
            }
            check(TrailPose.plantedY(body,origin,unit,row-.4,0)==body)
        }
        val low=page(low=true)
        val line=IntArray(28).apply { this[0]=0x43524431; this[1]=38; this[2]=6; this[3]=7012; this[4]=7012 }
        val rope=page(line=line)
        fun choose(s:RootsPanel?,ground:Boolean=false,t:Long=0L,animate:Boolean=true,edit:Boolean=false)=
            TrailPose.choose(s,ground,edit,true,t,animate)
        check(choose(low,true)==TrailPose.KNEEL && choose(low,true,8)==TrailPose.PROWL)
        check(choose(low,true,24)==TrailPose.PLANT && choose(low,true,24,false)==TrailPose.KNEEL)
        check(choose(low)==TrailPose.NORMAL && choose(low,true,edit=true)==TrailPose.NORMAL)
        check(choose(page(low=true,alive=false),true)==TrailPose.NORMAL)
        check(choose(page(low=true,riding=true),true)==TrailPose.NORMAL)
        check(choose(rope)==TrailPose.HANG && choose(rope,true)==TrailPose.NORMAL)
        line[4]-=825
        check(choose(rope)==TrailPose.REACH && choose(rope,animate=false)==TrailPose.HAUL)
        line[4]+=535
        check(choose(rope)==TrailPose.HAUL && choose(rope,edit=true)==TrailPose.NORMAL)
        line[1]++
        check(choose(rope)==TrailPose.NORMAL && choose(null)==TrailPose.NORMAL)
        check(choose(page(line=IntArray(6)))==TrailPose.NORMAL)
        val b=LumenQuadBatch(64,64)
        for(i in 0 until PrismaAtlas.SURVEYOR_COUNT) {
            b.clear()
            b.surveyor(i,16f,24f,32f,false)
            val r=PrismaAtlas.surveyor(i)
            check((b.floats[4]*TrailSheet.WIDTH).roundToInt()==r.left && (b.floats[5]*TrailSheet.HEIGHT).roundToInt()==r.top)
            check((b.floats[6]*TrailSheet.WIDTH).roundToInt()==r.left+32 && (b.floats[7]*TrailSheet.HEIGHT).roundToInt()==r.top+48)
        }
        var peak=0
        fun item(id:Int)=1 shl (id-1)
        val full=item(21) or item(7) or item(22) or item(9) or item(10) or item(5) or item(25)
        for(pose in TrailPose.entries.drop(1)) for(left in listOf(false,true)) for(foundry in listOf(false,true)) {
            b.artReady=foundry
            for(id in listOf(0,1,2,13,14,15,16,23,26,27,28)) {
                val hand=if(id==0) 0 else item(id)
                val shield=if(id in listOf(0,1,13,27)) item(6) else 0
                val s=page(worn=full or hand or shield,riding=pose.bridle,guarding=if(pose.buckler && shield!=0)23 else 0)
                b.clear()
                b.surveyor(22,16f,24f,32f,left,pose)
                val f=b.floats
                check(b.count==1 && b.flags[0]==(LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL))
                check(f[0]==0f && f[1]==0f && f[2]==32f && f[3]==48f)
                val cell=if(pose.slot>=94)96+pose.slot-94 else pose.slot
                val x=when(pose.slot) {
                    in 349..354 -> 254+(pose.slot-349)*36
                    in 342..348 -> 2+(pose.slot-342)*36
                    in 340..341 -> 1862+(pose.slot-340)*36
                    in 334..339 -> 1646+(pose.slot-334)*36
                    in 326..333 -> 846+(pose.slot-326)*36
                    in 320..325 -> 2+(pose.slot-320)*36
                    in 316..319 -> 1802+(pose.slot-316)*36
                    in 311..315 -> 1622+(pose.slot-311)*36
                    in 299..310 -> 1190+(pose.slot-299)*36
                    in 294..298 -> 1010+(pose.slot-294)*36
                    in 278..293 -> 434+(pose.slot-278)*36
                    in 266..277 -> 2+(pose.slot-266)*36
                    in 261..265 -> 1406+(pose.slot-261)*36
                    in 253..260 -> 1118+(pose.slot-253)*36
                    in 242..252 -> 722+(pose.slot-242)*36
                    in 234..241 -> 434+(pose.slot-234)*36
                    in 222..233 -> 2+(pose.slot-222)*36
                    216 -> 1406
                    217 -> 1442
                    218 -> 1694
                    219 -> 1730
                    220,221 -> 1922
                    in 208..215 -> 1634+(pose.slot-208)*36
                    in 196..207 -> 1202+(pose.slot-196)*36
                    in 184..195 -> 2+(pose.slot-184)*36
                    in 172..183 -> 1474+(pose.slot-172)*36
                    in 166..171 -> 802+(pose.slot-166)*36
                    in 158..165 -> 2+(pose.slot-158)*36
                    in 155..157 -> 1814+(pose.slot-155)*36
                    in 146..154 -> 2+(pose.slot-146)*36
                    in 116..145 -> 326+(pose.slot-116)*36
                    else -> 326+cell/6*72+cell%2*36
                }
                val y=when {
                    pose.slot>=342 -> 470
                    pose.slot>=320 -> 418
                    pose.slot>=266 -> 366
                    pose.slot>=222 -> 314
                    pose.slot in 216..219 -> 106
                    pose.slot==220 -> 158
                    pose.slot>=184 -> 262
                    pose.slot>=158 -> 210
                    pose.slot>=116 -> 158
                    else -> 2+cell%6/2*52
                }
                val limit=if(pose.highline || pose.lowstep || pose.recurve || pose.tallow || pose.bellvault || pose.kestrel || pose.sounding || pose.downstep)TrailSheet.WIDTH else TrailSheet.MAUL_X
                check(x>=2 && x+34<=limit && y+50<=TrailSheet.HEIGHT)
                check((f[4]*TrailSheet.WIDTH).roundToInt()==(if(left)x+32 else x))
                check((f[6]*TrailSheet.WIDTH).roundToInt()==(if(left)x else x+32))
                check((f[5]*TrailSheet.HEIGHT).roundToInt()==y && (f[7]*TrailSheet.HEIGHT).roundToInt()==y+48)
                val armed=id!=0 && !pose.rope && !pose.working && !pose.lowstep && !pose.tidehand && !pose.recurve && !pose.lastwick && !pose.shear && !pose.slip && !pose.swimming && !pose.bridle && pose.spellStep !in 0..5
                check(s.outfit(b,16f,24f,32f,left,22,false,pose=pose)==armed)
                peak=maxOf(peak,b.count)
                check(b.dropped==0 && b.count<=64)
                if(pose.highline || pose.lowstep || pose.tidehand || pose.recurve || pose.tallow || pose.rainruff || pose.lastwick || pose.shear || pose.slip || pose.highstep || pose.swimming || pose.bridle || pose.zenith || pose.sounding || pose.downstep || pose.sailstep || (pose.snare && id!=15)) {
                    // The swinging lamp belongs outside the gear. Its
                    // duplicate crop may never sample the neighboring cell.
                    val at=(b.count-if(pose.lowstep || pose.tidehand)2 else 1)*16
                    check(b.flags[at/16]==(LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL))
                    check(f[at]==(if(left)26-pose.lampX else pose.lampX).toFloat())
                    check(f[at+1]==pose.lampY.toFloat() && f[at+2]-f[at]==6f && f[at+3]-f[at+1]==9f)
                    val lamp=x+pose.lampX
                    check((f[at+4]*TrailSheet.WIDTH).roundToInt()==if(left)lamp+6 else lamp)
                    check((f[at+6]*TrailSheet.WIDTH).roundToInt()==if(left)lamp else lamp+6)
                    check((f[at+5]*TrailSheet.HEIGHT).roundToInt()==y+pose.lampY)
                    check((f[at+7]*TrailSheet.HEIGHT).roundToInt()==y+pose.lampY+9)
                }
                if(pose.shearStep in 5..7) {
                    val at=(b.count-2)*16
                    check(b.flags[at/16]==(LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL))
                    val palm=24+pose.handX
                    val cuff=21+pose.handY
                    check(f[at]==(if(left)25-palm else palm).toFloat() && f[at+1]==cuff.toFloat())
                    check(f[at+2]-f[at]==7f && f[at+3]-f[at+1]==7f)
                    check((f[at+4]*TrailSheet.WIDTH).roundToInt()==x+palm+if(left)7 else 0)
                    check((f[at+6]*TrailSheet.WIDTH).roundToInt()==x+palm+if(left)0 else 7)
                    check((f[at+5]*TrailSheet.HEIGHT).roundToInt()==y+cuff)
                    check((f[at+7]*TrailSheet.HEIGHT).roundToInt()==y+cuff+7)
                }
                if(pose.tidehand) {
                    val at=(b.count-1)*16
                    check(b.flags[b.count-1]==(LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL))
                    val start=434+64*pose.tideStep
                    check((f[at+4]*TrailSheet.WIDTH).roundToInt()==if(left)start+60 else start)
                    check((f[at+6]*TrailSheet.WIDTH).roundToInt()==if(left)start else start+60)
                    check((f[at+5]*TrailSheet.HEIGHT).roundToInt()==262 && (f[at+7]*TrailSheet.HEIGHT).roundToInt()==310)
                }
                if(pose.lowstep) {
                    val at=(b.count-1)*16
                    check(b.flags[b.count-1]==(LumenQuadBatch.TEX_SURVEYOR or LumenQuadBatch.FLAG_CRITICAL))
                    val gloveX=if(left)31-27-pose.handX else 27+pose.handX
                    check(f[at]==gloveX-4f && f[at+2]==gloveX+5f)
                    check(f[at+1]==20f+pose.handY && f[at+3]==27f+pose.handY)
                    val l=1906+(pose.lowStep%4)*13
                    val t=210+(pose.lowStep/4)*11
                    check((f[at+4]*TrailSheet.WIDTH).roundToInt()==if(left)l+9 else l)
                    check((f[at+6]*TrailSheet.WIDTH).roundToInt()==if(left)l else l+9)
                    check((f[at+5]*TrailSheet.HEIGHT).roundToInt()==t && (f[at+7]*TrailSheet.HEIGHT).roundToInt()==t+7)
                }
                for(j in 0 until b.count) {
                    val k=j*16
                    check(f[k]<f[k+2] && f[k+1]<f[k+3])
                    check(f[k+3]<=50f && f[k+1]>=-18f) { "$pose weapon=$id native=$foundry quad=$j bounds="+f.slice(k..k+3) }
                    if(pose.lastwick || pose.shear || pose.slip || pose.highstep || pose.snare)check(f[k+3]<=if(j==0)48f else 46f) { "$pose kit $id crosses floor" }
                    if(pose.lowstep && j>0) {
                        val l=if(left)32f-f[k+2] else f[k]
                        val r=if(left)32f-f[k] else f[k+2]
                        check(f[k+3]<=46f) { "Lowstep floor $pose kit $id quad $j" }
                        check(f[k+3]<=10+pose.headY || f[k+1]>=14+pose.headY ||
                            l>=26+pose.headX || r<=16+pose.headX) { "Lowstep eye $pose kit $id quad $j" }
                    }
                    if(pose.highline && j>0) {
                        // Check the actual overlay quads. Neither the raised
                        // glove nor its lower grip can hide beneath the kit.
                        val arc=checkNotNull(pose.arc)
                        val l=if(left)32f-f[k+2] else f[k]
                        val r=if(left)32f-f[k] else f[k+2]
                        check(l>=31+pose.handX || r<=24+pose.handX ||
                            f[k+1]>=28+pose.handY || f[k+3]<=21+pose.handY)
                        check(l>arc.backX || r<=arc.backX || f[k+1]>arc.backY || f[k+3]<=arc.backY)
                    }
                    // Keep the heel of the long Reed shaft above the
                    // planted floor, even in the deepest compression.
                    if((pose.buckler || pose.hurt) && id==1 && b.flags[j] and 255==LumenQuadBatch.TEX_SCENE)
                        check(f[k+3]<=46f)
                    if((pose.silk || pose.crown || pose.crosscut) && id==28) {
                        if(b.flags[j] and 255==LumenQuadBatch.TEX_SCENE)check(f[k+3]<=46f)
                        if(j>0 && b.flags[j] and 255==LumenQuadBatch.TEX_SOLID) {
                            val l=if(left)32f-f[k+2] else f[k]
                            val r=if(left)32f-f[k] else f[k+2]
                            check(f[k+3]<=10+pose.headY || f[k+1]>=14+pose.headY ||
                                l>=26+pose.headX || r<=16+pose.headX)
                        }
                    }
                }
            }
        }
        // Both procedural and Foundry spear grips track the hand and face.
        for(foundry in listOf(false,true)) for(left in listOf(false,true)) {
            fun spear(p:TrailPose):Float {
                b.clear()
                b.artReady=foundry
                check(page(worn=item(1)).outfit(b,16f,24f,32f,left,22,false,pose=p))
                return b.floats[(b.count-if(p.rainruff || p.tallow || p.highstep || p.downstep || p.sailstep)2 else 1)*16]
            }
            val neutral=spear(TrailPose.REST)
            for(p in TrailPose.entries.filter{it.alive && !it.swimming || it.spear}) {
                check(spear(p)-neutral==(if(left)-p.handX else p.handX).toFloat())
            }
        }
        val source=IntArray(324*156) { i -> if(i%324>=216 && i/324>=104)
            BlightSheet.pixels[(i/324-104)*108+i%324-216] else 0xffad4381.toInt()+i }
        // Hash the original seven rows and earlier strips using fixed synthetic
        // inputs above. Hero dyes in the live page remain unconstrained.
        verifySheet(source,checkLegacy=true)
        println("TRAIL_POSES_PASS 48 actions, 36 stride poses, 10 jump and landing poses, 12 guard and hurt poses, 10 maul poses, 12 spell poses, 12 water poses, 6 close counters, 12 highline poses, 8 wire poses, 6 twin poses, 12 low poses, 12 fishing poses, 12 pivots, 8 throws and catches, 6 lamp poses, 12 Lastwick poses, 8 Shearlight poses, 11 Slipwake poses, 8 Highstep poses, 5 Snare poses, 12 swim poses, 16 rider poses, 5 lance poses, 12 Windrunner poses, 5 Bellvault poses, 4 Kestrel poses, 6 Zenith poses, 8 Crowncut poses, 6 Sounding poses, 2 Downstep poses, 7 Sailstep poses, 6 Rainruff poses, 24 original frames, CRB1 bytes, mirror, two gear paths, reduced motion, peak $peak/64")
    }

    // Invoked with both synthetic pigments and the fitted production page.
    fun verifySheet(source:IntArray,checkLegacy:Boolean=false) {
        val page=IntArray(TrailSheet.WIDTH*TrailSheet.HEIGHT)
        for(y in 0 until 156) source.copyInto(page,y*TrailSheet.WIDTH,y*324,y*324+324)
        val rgba=TrailSheet.rgba(page)
        check(rgba.size==TrailSheet.WIDTH*TrailSheet.HEIGHT*4)
        if(!checkLegacy) {
            // A single oversized drawing can cancel the entire Kit book.
            // Fit every leaf against both real packaged and dressed sheets.
            val strips=mutableSetOf<Int>()
            for(id in 1..KIT_LAST)for(lesson in Fieldnotes.lessons(id)) {
                val strip=TechniqueInk.figures(page,id,lesson.frames)
                check(strip.size==TechniqueInk.STRIP*TechniqueInk.H)
                check(strips.add(strip.contentHashCode()))
                for(i in 0..2)check(strip.indices.any { n ->
                    n%TechniqueInk.STRIP/TechniqueInk.W==i && strip[n]!=0
                })
            }
            check(strips.size==21)
        }
        if(checkLegacy) {
            GreaveChecks.verify(page)
            // Mask just the six new cells. Retain the entire Sailstep row,
            // including transparent spacing and the remaining free area.
            val sailed=MessageDigest.getInstance("SHA-256")
            val zero=ByteArray(32*4)
            for(row in 0 until TrailSheet.CLEARING_TOP) {
                var start=row*TrailSheet.WIDTH*4
                if(row in 470..517)for(i in 0..5) {
                    val at=(row*TrailSheet.WIDTH+254+i*36)*4
                    sailed.update(rgba,start,at-start)
                    sailed.update(zero)
                    start=at+zero.size
                }
                sailed.update(rgba,start,(row+1)*TrailSheet.WIDTH*4-start)
            }
            check(sailed.digest().joinToString("") { "%02x".format(it) }==
                "d2e0bd6e82be018f5b2d415529864c29a9ac0a2ac213d661d9bb5119cbbcf3f0")
            val before=rgba.copyOf(1956*468*4)
            check(MessageDigest.getInstance("SHA-256").digest(before).joinToString("") { "%02x".format(it) }==
                "fcce7529323a2870560d1a00a37f447a8baf7899fc2c323cca39bf4028d9a43c")
            // Restore only the two formerly empty 32-by-48 cuts. Include
            // every gutter and all previously fitted art in the comparison.
            for(y in 418..465) for(i in 0..1) {
                val start=(y*1956+1862+i*36)*4
                before.fill(0,start,start+32*4)
            }
            check(MessageDigest.getInstance("SHA-256").digest(before).joinToString("") { "%02x".format(it) }==
                "d31a9bccc22ec16008d739c486ae7c56aa37b1587b68ed9bde615bdead27d47c")
            // Remove only the six low-cut bodies. The pick uses the existing
            // Zenith texels. Check the previous full sheet including gutters.
            for(y in 418..465) for(i in 0..5) {
                val start=(y*1956+1646+i*36)*4
                before.fill(0,start,start+32*4)
            }
            check(MessageDigest.getInstance("SHA-256").digest(before).joinToString("") { "%02x".format(it) }==
                "5674876fe79c401bcd1b4aefb73333b83cbdac6f96c3efbf6a79a2cf3fa3acaf")
            // Rebuild the entire pre-Crowncut sheet, preserving all pixels
            // outside the new body and weapon strips, even the empty tail.
            val zenith=MessageDigest.getInstance("SHA-256")
            zenith.update(before,0,1956*416*4)
            val blank=ByteArray(800*4)
            for(y in 416..467) {
                val row=y*1956*4
                zenith.update(before,row,844*4)
                zenith.update(blank)
                zenith.update(before,row+1644*4,(1956-1644)*4)
            }
            check(zenith.digest().joinToString("") { "%02x".format(it) }==
                "b76e46181de767a31e0fd99eb6c0a08c9690ad76e3cd7a0f78c6c8797e855d87")
            // Reconstruct each complete synthetic sheet. The only
            // ignored texels are in the later additions to the last row.
            // Gutters and every byte beyond Kestrel stay checked.
            fun prior(first:Int):String {
                val digest=MessageDigest.getInstance("SHA-256")
                digest.update(rgba,0,1956*364*4)
                val empty=ByteArray((1944-first)*4)
                for(y in 364..415) {
                    val row=y*1956*4
                    digest.update(rgba,row,first*4)
                    digest.update(empty)
                    digest.update(rgba,row+1944*4,(1956-1944)*4)
                }
                return digest.digest().joinToString("") { "%02x".format(it) }
            }
            check(prior(1944)=="fa0ef0a0a2a27722a8dffbee19812024b6411f6bec97cd221708495e71ecf664")
            check(prior(1800)=="31dab91f5c325a31fe4b8bfe5f6af606f6b88e82c4c436a12b1d2ddcaae4dd56")
            check(prior(1620)=="d05b1c013f45d177a3cee1f31dbccce5c6ac88b917b3ff620e3383ddf0e44e78")
            check(prior(1188)=="2885e8ab2cf1d2945a76129bd194d7791e569397e62af8ea429c9aeff265fd49")
            check(prior(1008)=="034de3f5e6dd4c32b33a32ff0d4bce74786c984b9f9b3681777bc40e2f2e535d")
            check(prior(432)=="0bdf32d49e4d1fa78eee96df6a6cfcde8647ae67d895cf7e6a9ed41158a447fc")
            // Cindercomb's complete 1956 × 364 page, including Snare weapons
            // and every transparent gutter. Hash in place to avoid a second page.
            val legacy=MessageDigest.getInstance("SHA-256").apply { update(rgba,0,1956*364*4) }
            check(legacy.digest().joinToString("") { "%02x".format(it) }==
                "17a2dfd9eb982a64ab4161296c220838c4ff2353e8f2bdbba6dc3101940dee4e")
            check(rgba.copyOf(1956*312*4).contentHashCode()==-1522626479)
            var prefix=1
            for(y in 312..363)for(x in 0..431)for(k in 0..3)
                prefix=31*prefix+rgba[(y*1956+x)*4+k]
            check(prefix == -958321399)
            var shear=1
            for(y in 312..363)for(x in 432..719)for(k in 0..3)
                shear=31*shear+rgba[(y*1956+x)*4+k]
            check(shear == -377544362)
            var slip=1
            for(y in 312..363)for(x in 720..1115)for(k in 0..3)
                slip=31*slip+rgba[(y*1956+x)*4+k]
            check(slip == 345146402)
            var high=1
            for(y in 312..363)for(x in 1116..1403)for(k in 0..3)
                high=31*high+rgba[(y*1956+x)*4+k]
            check(high == -497387152)
        }
        val maulPixels=IntArray(10)
        for(i in page.indices) {
            val x=i%TrailSheet.WIDTH
            val y=i/TrailSheet.WIDTH
            val color=page[i]
            if(y>=TrailSheet.CLEARING_TOP) {
                check(color==0) { "Hero bake overwrote the clearing at $x, $y" }
            } else if(y>=468) {
                if(x>=468 || x%36 !in 2..33 || y !in 470..517)
                    check(color==0) { "Sailstep and Rainruff gutter at $x, $y" }
            } else if(y>=416) {
                val body=x<216 && x%36 in 2..33 && y in 418..465
                val tool=x in 220..843 && (x-220)%52 in 2..49 && y in 418..465
                val sword=x in 844..1131 && (x-844)%36 in 2..33 && y in 418..465
                val wire=x in 1132..1643 && (x-1132)%64 in 2..61 && y in 418..465
                val low=x in 1644..1859 && (x-1644)%36 in 2..33 && y in 418..465
                val descent=x in 1860..1931 && (x-1860)%36 in 2..33 && y in 418..465
                if(!body && !tool && !sword && !wire && !low && !descent)check(color==0) { "Ninth row gutter at $x, $y" }
            } else if(y>=364) {
                if(x>=1944 || x%36 !in 2..33 || y !in 366..413)
                    check(color==0) { "Eighth row gutter at $x, $y" }
            } else if(y>=312) {
                val body=x<1584 && x%36 in 2..33 && y in 314..361
                val pole=x in 1584..1943 && (x-1584)%72 in 2..69 && y in 314..359
                if(!body && !pole)
                    check(color==0) { "Seventh row gutter at $x, $y" }
            } else if(y>=260) {
                val hero=x<432 && x%36 in 2..33
                val rod=x in 432 until 1200 && (x-432)%64 in 2..61
                val pivot=x in 1200 until 1632 && (x-1200)%36 in 2..33
                val recurve=x in 1632 until 1920 && (x-1632)%36 in 2..33
                val lift=x in 1922..1953
                if(y !in 262..309 || !hero && !rod && !pivot && !recurve && !lift)check(color==0) { "Sixth row gutter at $x, $y" }
            } else if(y>=208) {
                val hero=x<288 && x%36 in 2..33
                val blade=x in 288 until 800 && (x-288)%64 in 2..61
                val twin=x in 800 until 1016 && (x-800)%36 in 2..33
                val pair=x in 1016 until 1472 && (x-1016)%76 in 2..73
                val low=x in 1472 until 1904 && (x-1472)%36 in 2..33
                val palm=x>=1904 && (x-1904)%13 in 2..10 && y<241 && (y-208)%11 in 2..8
                if(y !in 210..257 || !hero && !blade && !twin && !pair && !low && !palm)
                    check(color==0) { "Shelf gutter at $x, $y" }
            } else if(y>=156) {
                val hero=y in 158..205 && (x<1404 && x%36 in 2..33 ||
                    x in 1812 until 1920 && (x-1812)%36 in 2..33 || x in 1922..1953)
                val reed=x in 1404 until 1812 && (x-1404)%68 in 2..65 && y in 158..197
                if(!hero && !reed) check(color==0)
            } else if(x<324) check(color==source[y*324+x])
            else if(x>=TrailSheet.MAUL_X) {
                val col=x-TrailSheet.MAUL_X
                val step=y/52*4+col/48
                if(step>=10 || col%48 !in 2..45 || y%52 !in 2..49)check(color==0)
                else if(color!=0)maulPixels[step]++
            } else if(x%36 !in 2..33 || y%52 !in 2..49) check(color==0)
            for(channel in 0..3) check(rgba[i*4+channel]==(color ushr (((2-channel) and 3)*8)).toByte())
        }
        check(maulPixels.all { it>0 })
        val marks=mutableSetOf<Int>()
        for(p in TrailPose.entries.drop(1)) {
            val base=TrailSheet.top(p)*TrailSheet.WIDTH+TrailSheet.left(p)
            val pose=IntArray(32*48) { i -> page[base+i/32*TrailSheet.WIDTH+i%32] }
            check(marks.add(pose.contentHashCode())) { "Duplicate pixels in $p" }
            check(pose[32*(p.headY+10)+p.headX+21]==source[12*324+23])
            check(pose[32*(p.lampY+3)+p.lampX+2]==source[34*324+7])
            if(p.arc!=null) {
                check(pose[p.arc.elbowY*32+p.arc.elbowX]!=0)
                if(p.maul || p.shorthaft || p.highline || p.crosscut || p.tidehand || p.snare)check(pose[p.arc.backY*32+p.arc.backX]!=0)
                if(p.bellvault || p.windrun || p.slip || p.highstep || p.snare) {
                    // Only the bearing boot(s) may touch the floor.
                    for(x in 0..31) {
                        val contact=p.heelY==44 && x in p.heel-3..p.heel+6 ||
                            p.toeY==44 && x in p.toe-3..p.toe+6
                        check((pose[45*32+x]!=0)==contact) { "$p sole $x" }
                    }
                    check(pose[p.arc.scarfY*32+3]!=0)
                }
                if(p.swimming || p.bridle || p.windrun || p.kestrel || p.zenith || p.sounding || p.crown || p.downstep || p.sailstep || p.rainruff) {
                    check(pose[p.arc.scarfY*32+3]!=0)
                    check(pose[(p.lampY-2)*32+p.lampX+3]!=0) { "$p lantern glove" }
                }
                if(p.sounding) {
                    check(pose[(24+p.handY)*32+27+p.handX]!=0 && pose[p.arc.leadY*32+p.arc.leadX]!=0)
                    check(pose[p.arc.rearY*32+p.arc.rearX]!=0 && pose[p.heelY*32+p.heel]!=0)
                    val rear=if(p.soundingStep in 2..4)12 else 5
                    for(x in 0..31)
                        check((pose[45*32+x]!=0)==(x in rear..14 || x in 20..29)) { "$p sole $x" }
                }
                if(p.zenith) {
                    for(y in 13+p.headY..20+p.chest) for(x in 13..15)
                        check(pose[y*32+x] ushr 24!=0) { "$p open collar at $x,$y" }
                    val hx=27+p.handX
                    val hy=24+p.handY
                    check(pose[hy*32+hx]!=0 && pose[p.arc.leadY*32+p.arc.leadX]!=0)
                    check(pose[p.arc.rearY*32+p.arc.rearX]!=0 && pose[p.heelY*32+p.heel]!=0)
                    for(x in 0..31) {
                        val rear=if(p.zenithStep in 3..4)12 else 5
                        val sole=x in rear..14 || x in 20..29
                        check((pose[45*32+x]!=0)==sole) { "$p sole $x" }
                    }
                    for(tier in 0..1) {
                        val first=418*1956+222+52*(p.zenithStep+6*tier)
                        var count=0
                        for(y in 0..47)for(x in 0..47)if(page[first+y*1956+x]!=0) {
                            count++
                            val col=hx+x-24
                            val row=hy+y-24
                            check(row<=45 && (row-p.headY !in 10..13 || col-p.headX !in 15..25))
                        }
                        check(count>150 && page[first+24*1956+24]==0)
                    }
                }
                if(p.kestrel) {
                    for(y in 13+p.headY..20+p.chest)for(x in 14..16)
                        check(pose[y*32+x] ushr 24!=0) { "$p open collar at $x,$y" }
                    check(pose[32*(24+p.handY)+27+p.handX]!=0)
                    check(pose[p.arc.leadY*32+p.arc.leadX]!=0 && pose[p.arc.rearY*32+p.arc.rearX]!=0)
                    check(pose[(p.toeY+1)*32+p.toe]!=0 && pose[(p.heelY+1)*32+p.heel]!=0)
                    for(k in 32*(maxOf(p.heelY,p.toeY)+2) until 48*32)check(pose[k]==0)
                }
                if(p.bellvault) {
                    val hx=27+p.handX
                    val hy=24+p.handY
                    val a=p.arc
                    check(pose[hy*32+hx]!=0 && pose[a.backY*32+a.backX]!=0)
                    for(y in 13+p.headY..20+p.chest)for(x in 14+p.headX..15+p.headX)
                        check(pose[y*32+x] ushr 24!=0) { "$p open collar at $x,$y" }
                    val shaft=TrailSheet.MAUL_X+2+p.maulStep%4*48
                    val top=2+p.maulStep/4*52
                    fun metal(dx:Int,dy:Int)=page[(top+29+dy)*TrailSheet.WIDTH+shaft+12+dx]!=0
                    // These cutouts must remain seated on the two painted palms.
                    check(!metal(0,0) && !metal(a.backX-hx,a.backY-hy))
                    val edge=when(p.vaultStep) { 0->45; 1->43; 2->40; 3->31; else->19 }
                    val face=(10..31).filter { dx -> metal(dx,edge-hy) }
                    check(face.isNotEmpty() && (p.vaultStep>1 || 44-hx in face))
                    for(dy in edge+1-hy..18)check((10..31).none { dx -> metal(dx,dy) })
                }
                if(p.windrun || p.downstep || p.sailstep) {
                    for(y in 13+p.headY..20+p.chest)for(x in 17..19)
                        check(pose[y*32+x] ushr 24!=0) { "$p open collar at $x,$y" }
                    check(pose[(24+p.handY)*32+27+p.handX]!=0)
                    check(pose[p.arc.leadY*32+p.arc.leadX]!=0 && pose[p.arc.rearY*32+p.arc.rearX]!=0)
                    check(pose[(p.toeY+1)*32+p.toe]!=0 && pose[(p.heelY+1)*32+p.heel]!=0)
                    if(p.downstep || p.sailstep) for(x in 0..31) {
                        check((pose[45*32+x]!=0)==(p.toeY==44 && x in p.toe..p.toe+6))
                    }
                }
                if(p.bridle) {
                    for(x in 19..23)check(pose[41*32+x]!=0) { "$p stirrup $x" }
                    for(x in 22..27)check(pose[23*32+x]!=0) { "$p rein hand $x" }
                }
                if(p.lastwick || p.shear || p.slip || p.highstep || p.snare || p.swimming || p.bridle || p.windrun || p.bellvault || p.kestrel || p.zenith || p.sounding || p.crown || p.downstep || p.sailstep || p.rainruff) {
                    for(y in 10..13)for(x in 15..25) {
                        val original=source[(y+2)*324+x+2]
                        if(original!=0)check(pose[32*(y+p.headY)+x+p.headX]==original) { "$p visor $x,$y" }
                    }
                    for(y in 0..8)for(x in 0..5) {
                        if(p.shearStep==7 && x in 1..4 && y in 4..6) {
                            val pane=pose[32*(p.lampY+y)+p.lampX+x]
                            check(pane==when {
                                x==1 || x==4 -> 0xff79bcb8.toInt()
                                x==3 && y==5 -> 0xffffefbd.toInt()
                                else -> 0xffb8fff0.toInt()
                            })
                            continue
                        }
                        val original=source[(31+y)*324+5+x]
                        if(original!=0)check(pose[32*(p.lampY+y)+p.lampX+x]==original) { "$p lamp $x,$y" }
                    }
                }
                if(p.tidehand) {
                    val rod=262*TrailSheet.WIDTH+434+p.tideStep*64
                    fun pigment(x:Int,y:Int)=page[rod+(y+34)*TrailSheet.WIDTH+x+12]
                    val tx=TidehandArt.tipX(p)
                    val ty=TidehandArt.tipY(p)
                    check(pigment(tx,ty)==0xfffff9d9.toInt())
                    check(pigment(tx,ty-1)==if(p.tideStep>=8)0xffff8650.toInt() else 0xff77fadb.toInt())
                    check(pigment(11+p.handX,p.handY)==pose[(24+p.handY)*32+27+p.handX])
                    check(pigment(p.arc.backX-16,p.arc.backY-24)==pose[p.arc.backY*32+p.arc.backX])
                    for(y in 6..13)for(x in 15..25) {
                        val original=source[(y+2)*324+x+2]
                        if(original!=0)check(pose[32*(y+p.headY)+x+p.headX]==original)
                        check(pigment(x-16+p.headX,y-24+p.headY)==0) { "$p visor $x,$y" }
                    }
                }
                if(p.lowstep) {
                    val palm=TrailSheet.palmY(p)*TrailSheet.WIDTH+TrailSheet.palmX(p)
                    val center=24+p.handY
                    for(j in 0..6)for(i in 0..8) {
                        val c=page[palm+j*TrailSheet.WIDTH+i]
                        if(c!=0)check(c==pose[32*(center-4+j)+23+p.handX+i])
                    }
                    check(page[palm+4*TrailSheet.WIDTH+4]!=0)
                    check((center==43)==(p.lowStep in 0..2 || p==TrailPose.LOW_REST))
                    if(center==43)check(page[palm+6*TrailSheet.WIDTH+5]!=0)
                    for(y in 6..13)for(x in 15..25) {
                        val original=source[(y+2)*324+x+2]
                        if(original!=0)check(pose[32*(y+p.headY)+x+p.headX]==original)
                    }
                }
                if(p.highline) {
                    val grip=(p.lineY+24f).toInt()*32+(p.lineX+16f).toInt()
                    check(pose[grip]==0xffb8fff0.toInt())
                    // The visor is from the fitted Hero. The raised cuff
                    // must not change any of its painted texels.
                    for(y in 6..13)for(x in 15..25) {
                        val original=source[(y+2)*324+x+2]
                        if(original!=0)check(pose[32*(y+p.headY)+x+p.headX]==original)
                    }
                }
                if(p.crosscut) {
                    val weapon=210*TrailSheet.WIDTH+1018+p.crossStep*76
                    fun pigment(x:Int,y:Int)=page[weapon+(y+28)*TrailSheet.WIDTH+x+34]
                    for(offhand in listOf(true,false)) {
                        val x=if(offhand)p.arc.backX else 27+p.handX
                        val y=if(offhand)p.arc.backY else 24+p.handY
                        check(pigment(x-16,y-24)==pose[y*32+x])
                        check(pigment(CrosscutArt.tipX(p,offhand),CrosscutArt.tipY(p,offhand))!=0)
                    }
                    for(y in 6..13)for(x in 15..25) {
                        val original=source[(y+2)*324+x+2]
                        if(original!=0)check(pose[32*(y+p.headY)+x+p.headX]==original)
                        check(pigment(x-16+p.headX,y-24+p.headY)==0) { "$p visor $x,$y" }
                    }
                }
                if(p.crown) {
                    val weapon=418*TrailSheet.WIDTH+1134+p.crownStep*64
                    fun pigment(x:Int,y:Int)=page[weapon+(y+42)*TrailSheet.WIDTH+x+6]
                    val tx=CrowncutArt.tipX(p)
                    val ty=CrowncutArt.tipY(p)
                    check(pigment(tx,ty)==(if(p.crownStep in 3..5)0xfffff6cb.toInt() else 0xffedffff.toInt()))
                    check(pigment(11+p.handX,p.handY)==pose[(24+p.handY)*32+27+p.handX])
                    check(pigment(p.arc.elbowX-16,p.arc.elbowY-24)==pose[p.arc.elbowY*32+p.arc.elbowX])
                    check((pigment(tx-5,ty)==0xffffb762.toInt())==(p.crownStep>=6))
                    for(y in 6..13)for(x in 15..25) {
                        val original=source[(y+2)*324+x+2]
                        if(original!=0)check(pose[32*(y+p.headY)+x+p.headX]==original)
                        check(pigment(x-16+p.headX,y-24+p.headY)==0) { "$p visor strike at $x,$y" }
                    }
                }
                if(p.silk) {
                    val weapon=210*TrailSheet.WIDTH+290+p.silkStep*64
                    fun pigment(x:Int,y:Int)=page[weapon+(y+26)*TrailSheet.WIDTH+x+6]
                    val tx=SilkcutArt.tipX(p)
                    val ty=SilkcutArt.tipY(p)
                    check(pigment(tx,ty)!=0)
                    check(pigment(11+p.handX,p.handY)==pose[(24+p.handY)*32+27+p.handX])
                    check(pigment(p.arc.elbowX-16,p.arc.elbowY-24)==pose[p.arc.elbowY*32+p.arc.elbowX])
                    check((pigment(tx+5,ty-2)==0xfffff6cb.toInt())==(p.silkStep>=6))
                    for(y in 6..13)for(x in 15..25) {
                        val original=source[(y+2)*324+x+2]
                        if(original!=0)check(pose[32*(y+p.headY)+x+p.headX]==original)
                        check(pigment(x-16+p.headX,y-24+p.headY)==0)
                    }
                }
                if(p.snare) {
                    val hook=314*TrailSheet.WIDTH+1586+p.snareStep*72
                    fun pigment(x:Int,y:Int)=page[hook+(y+24)*TrailSheet.WIDTH+x+16]
                    check(pigment(SnareArt.tipX(p),SnareArt.tipY(p))==0xfffff6d0.toInt())
                    check(pigment(11+p.handX,p.handY)==pose[(24+p.handY)*32+27+p.handX])
                    check(pigment(p.arc.backX-16,p.arc.backY-24)==pose[p.arc.backY*32+p.arc.backX])
                    for(y in 10..13)for(x in 15..25)check(pigment(x-16+p.headX,y-24+p.headY)==0)
                    for(y in p.lampY until p.lampY+9)for(x in p.lampX until p.lampX+6) {
                        val original=source[(31+y-p.lampY)*324+5+x-p.lampX]
                        if(original!=0)check(pigment(x-16,y-24)==original)
                    }
                }
                if(p.shorthaft) {
                    val weapon=158*TrailSheet.WIDTH+1406+p.shortStep*68
                    fun pigment(x:Int,y:Int)=page[weapon+(y+18)*TrailSheet.WIDTH+30+x]
                    check(pigment(ShorthaftArt.tipX(p),ShorthaftArt.tipY(p))!=0)
                    check(pigment(11+p.handX,p.handY)==pose[(24+p.handY)*32+27+p.handX])
                    check(pigment(p.arc.backX-16,p.arc.backY-24)==pose[p.arc.backY*32+p.arc.backX])
                    for(x in -1..9) for(y in -18..-11) check(pigment(p.headX+x,p.headY+y)==0)
                }
                check(pose[(24+p.handY)*32+27+p.handX]!=0)
                check(pose[(p.toeY+1)*32+p.toe]!=0 && pose[(p.heelY+1)*32+p.heel]!=0)
                check(pose.indexOfLast { it!=0 }/32==maxOf(p.heelY,p.toeY)+1)
            }
            if(p==TrailPose.DRIVE || p==TrailPose.SKID) {
                check(pose[(24+p.handY)*32+27+p.handX]!=0)
                check(pose[(p.toeY+1)*32+p.toe]!=0 && pose[(p.heelY+1)*32+p.heel]!=0)
                check((pose[45*32+p.heel]==0)==(p==TrailPose.DRIVE))
            }
            if(p.archery) for(row in (15+p.headY)..(19+p.chest))
                check((10..21).any { pose[32*row+it]!=0 })
            if(p.low || p.combat || p.working || p.alive && !p.airborne) {
                val sole=when {
                    p.windrun -> maxOf(p.heelY,p.toeY)+1
                    p.courser -> 41
                    p.suspension -> 43
                    else -> 45
                }
                check(pose.sliceArray(sole*32 until (sole+1)*32).any { it!=0 })
                check(pose.sliceArray((sole+1)*32 until 48*32).all { it==0 })
            }
        }
        BootRollChecks.verify(source,page,rgba)
    }
}
