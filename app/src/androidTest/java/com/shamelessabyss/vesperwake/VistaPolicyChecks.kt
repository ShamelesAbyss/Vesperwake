// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object VistaPolicyChecks {
    fun verify(){
        // A full vegetation pass, full action pass and downpour cannot
        // consume the last target or the 1024 critical slots.
        val b=LumenQuadBatch(LumenQuadBatch.FIELD_FRONT,LumenQuadBatch.HUD_RESERVE)
        repeat(2){
            b.clear()
            for(n in listOf(LumenQuadBatch.ENCOUNTER_RESERVE,LumenQuadBatch.OUTFIT_RESERVE,
                LumenQuadBatch.CURSOR_RESERVE)){
                b.holdForLater(n)
                while(b.canFitScene(1))b.rect(0f,0f,1f,1f,-1)
                b.rect(0f,0f,1f,1f,-1)
                check(b.count==3072-n)
            }
            b.holdForLater(0)
            check(b.canFitScene(32) && !b.canFitScene(33))
            repeat(32){b.rect(0f,0f,1f,1f,-1)}
            repeat(1024){b.rect(0f,0f,1f,1f,-1,LumenQuadBatch.FLAG_CRITICAL)}
            check(b.count==4096 && b.dropped==3 && b.criticalDrops==0)
            b.rect(0f,0f,1f,1f,-1,LumenQuadBatch.FLAG_CRITICAL)
            check(b.dropped==4 && b.criticalDrops==1)
        }
        val options=listOf(800,1600,2048,4096,8192)
        for(s in 0..4)for(p in 0..3)for(e in 0..3)for(h in 0..4){
            val n=VistaPolicy.records(VistaPolicy.tier(s,p,e,h))
            check(n in options && n<=options[s] && n<=options[h])
            if(n==8192)check(e==3 && p==3 && h==4 && s==4)
        }
        val cost=VistaPolicy.costs(2944,1792,14,2)
        check(cost==(1 shl 29 or (2 shl 27) or (14 shl 20) or (28 shl 10) or 46))
        check(VistaPolicy.costs(0,-1,-1,-1)==(1 shl 29 or (127 shl 20)))
        val samples=VistaPolicy.Costs()
        samples.put(cost,50)
        check(samples.take(100)==cost && samples.take(101)==0)
        samples.put(cost,100)
        check(samples.take(601)==0)
        samples.put(cost,200)
        samples.clear()
        check(samples.take(201)==0)
        samples.put(cost,0xfffffff0L)
        check(samples.take(0x100000015L)==cost)
        samples.put(cost,1100)
        samples.put(cost+1,1200)
        check(samples.take(1201)==cost+1)
        for(hz in listOf(30,60,90,120)){
            val window=VistaPolicy.LoadWindow(24,6)
            val period=1000000L/hz
            repeat(3){repeat(24){window.observe(if(it==0)period*3 else period,hz)}}
            check(!window.constrained)
            repeat(24){window.observe(period*2,hz)}
            check(!window.constrained)
            repeat(24){window.observe(period*2,hz)}
            check(window.constrained)
            repeat(24){window.observe(period,hz)}
            check(!window.constrained)
            repeat(48){window.observe(period*2,hz)}
            window.observe(0,hz)
            check(!window.constrained)
        }
        val a=VistaPolicy.Recovery()
        check(a.update(4,100,true)==0)
        for(i in 1..120)check(a.update(4,100+i*100L,false)==i/30)
        check(a.update(0,12200,false)==0)
        for(i in 1..120)check(a.update((i%2)*4,12200+i*100L,false)==0)
        check(a.update(4,32000,false)==0)
    }
}
