// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Tiny 142 after the live western shoot payment. Exercise the same
 * publication and scene encoder as a field frame, including its reserve. */
internal object GillPearlChecks {
    fun verify(grove:RootsPanel,moss:Int,sid:Long,tick:Long,trees:IntArray,raw:IntArray) {
        val epoch=3L
        val paid=checkNotNull(GillPearls.paid(grove,3,moss,sid,epoch,tick))
        val cap=checkNotNull(Velvetdeep.read(raw))
        check(cap.host==-19 && cap.side==-1 && cap.floor==44)
        check(grove.p.slice(15..19)==listOf(-22,44,1,15,0))
        for(after in intArrayOf(0,1,3,4))check(GillPearls.paid(grove,3,after,sid,epoch,tick)==null)
        fun reject(p:IntArray,forest:IntArray) {
            val panel=RootsPanel(1,p,forest,IntArray(0))
            check(GillPearls.paid(panel,3,moss,sid,epoch,tick)==null)
        }
        reject(grove.p.clone().also { it[3]=131 },trees)
        reject(grove.p.clone().also { it[15]=-19 },trees)
        reject(grove.p,IntArray(0))
        reject(grove.p,trees+trees)
        val i=trees.indexOf(-22)
        check(i>=0 && i%7==0)
        reject(grove.p,trees.clone().also { it[i+6]=it[i+6] and 65535 })
        fun attach(home:Velvetdeep=cap,session:Long=sid,terrain:Long=epoch,at:Long=tick,strip:IntArray=trees)=
            home.withPearls(paid,session,terrain,at,strip)
        check(attach().pearls===paid)
        check(attach(session=sid+1).pearls==null && attach(terrain=epoch+1).pearls==null)
        check(attach(at=tick-1).pearls==null && attach(at=tick+240).pearls==null)
        check(attach(strip=trees.clone().also { it[i+6]=it[i+6] xor 1 }).pearls==null)
        check(attach(strip=trees.clone().also { it[i+2]=2 }).pearls==null)
        val opposite=raw.clone().also { it[18]=1; it[19]=it[16]+5; it[22]=it[16]-1 }
        check(attach(checkNotNull(Velvetdeep.read(opposite))).pearls==null)
        check(attach(checkNotNull(Velvetdeep.read(raw.clone().also { it[27]=0x4c4f4f4d }))).pearls==null)

        val budget=GillPearls.LIMIT+FungalClearing.LIMIT+1
        val b=LumenQuadBatch(budget)
        fun pose(age:Int,motion:Boolean,cx:Double=-21.5,cy:Double=44.0) {
            b.clear()
            paid.draw(b,320f,220f,cx,cy,48f,tick+age,motion)
        }
        pose(0,false)
        val still=b.floats.clone()
        pose(GillPearls.TICKS-1,false)
        check(b.count==20 && still.contentEquals(b.floats))
        for(j in 0..4)check(b.flags[j*4]==LumenQuadBatch.TEX_SCENE && still[j*64+4]==1160f/512f)
        check(still[128]+still[130]==640f) // -22 + half a tile, never the keeper or Hero
        pose(0,true)
        check(still[129]<b.floats[129] && still[0]<b.floats[0])
        pose(0,false,-21.0,43.75)
        for(j in 0 until b.count*16 step 16) {
            check(b.floats[j]==still[j]-24f && b.floats[j+1]==still[j+1]+12f)
        }
        for(j in intArrayOf(-1,GillPearls.TICKS)) {
            pose(j,true)
            check(b.count==0)
        }
        pose(2,true,50.0)
        check(b.count==0)
        pose(2,true,cy=Double.NaN)
        check(b.count==0)
        val tight=LumenQuadBatch(budget,1)
        paid.draw(tight,320f,220f,-21.5,44.0,48f,tick,true)
        check(tight.count==0 && tight.dropped==0)
        val room=LumenQuadBatch(128)
        val back=LumenQuadBatch(4)
        fun scene(v:Velvetdeep) {
            room.clear()
            check(v.paint(room,back,0,0,320f,220f,-21.5,44.0,48f,false))
        }
        scene(cap)
        val start=room.count
        scene(attach())
        check(room.count==start+20 && room.dropped==0)
        check(still.copyOf(20*16).contentEquals(room.floats.copyOfRange(start*16,room.count*16)))
    }
}
