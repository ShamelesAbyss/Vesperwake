// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** One native reading, never a prediction of the next focus tick. */
internal class Velvetdeep private constructor(val host:Int,val floor:Int,val side:Int,
    val roof:Int,val zone:Int,val species:Int,val phase:Int,val active:Boolean,val silk:Boolean,
    val pearls:GillPearls?=null,private val pearlTick:Long=0L) {
    val hint:String get() {
        val bank=if(side<0)"left" else "right"
        val first=if(active)"The gills are open. Focus returns twice as fast underfoot."
            else "Stand beneath the gills, $bank of the lamp at "+(host-side)+", "+(floor-1)+", to double focus recovery."
        if(silk)return "Jump again now to catch a strand. Steer through the canopy. Pruning spends this crown."
        return first+" Jump, release and jump again on the rising silk. Pruning gives two moss and a Lumen, but spends this crown."
    }

    // The working lamp, keeper and paid shoot are separate columns. A new
    // VEL1 focus, lost shoot or second-jump offer retires the flourish.
    fun withPearls(paid:GillPearls,sid:Long,terrain:Long,tick:Long,forest:IntArray):Velvetdeep {
        if(silk || phase!=(tick%240L).toInt() || !paid.matches(this,sid,terrain,tick,forest))return this
        return Velvetdeep(host,floor,side,roof,zone,species,phase,active,silk,paid,tick)
    }

    fun paint(b:LumenQuadBatch,back:LumenQuadBatch,start:Int,end:Int,
              mx:Float,my:Float,cx:Double,cy:Double,u:Float,animate:Boolean):Boolean {
        val before=b.count
        VelvetdeepArt.draw(b,mx,my,cx,cy,u,host,floor,side,roof,zone,species,phase,active,animate)
        // Preserve the old tree if the camera clips the crown or the
        // foreground is full. Its neighbours keep their own silhouettes.
        if(b.count==before)return false
        LoomThread.draw(b,this,mx,my,cx,cy,u,animate)
        pearls?.draw(b,mx,my,cx,cy,u,pearlTick,animate)
        val x=mx+(host+.5-cx).toFloat()*u
        val y=my+(floor-cy).toFloat()*u
        for(i in start until end) {
            val offset=i*16
            val q=back.floats
            if(back.flags[i]==9 && q[offset]==x && q[offset+1]==y &&
                q[offset+5]==species.toFloat() && q[offset+8].toInt() and (1 shl 18)!=0) {
                q[offset+9]=1f // native grove retains any deferred Lacewing
                break
            }
        }
        return true
    }

    companion object {
        private const val LOOM=0x4c4f4f4d
        fun read(p:IntArray):Velvetdeep? {
            if(p.size!=28 || p[15]!=0x56454c31)return null
            val x=p[16]
            val y=p[17]
            val side=p[18]
            if(x !in -65536..65535 || y !in -4096..4095 || side!=1 && side!= -1 ||
                p[19]!=x+5*side || p[19] !in -65536..65535 || p[20] !in -4096..4095 ||
                y-p[20] !in 8..10 || p[21]!=p[20]+2 || p[22]!=x-side ||
                p[22] !in -65536..65535 || p[23]!=y-1 || p[24] !in 1..3 ||
                p[25] !in 1..20 || p[26] !in 0..239 || (p[27] !in 0..1 && p[27]!=LOOM))return null
            return Velvetdeep(x,y,side,p[20],p[24],p[25],p[26],p[27]==1,p[27]==LOOM)
        }
    }
}
