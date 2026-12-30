// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Paint one live VEL1 tree after the old canopy has been masked. Both
 * the clearance and the focus signal come from the same Rust receipt.
 * Coordinates here match eidolith_velvetdeep.hpp in the scene atlas. */
internal object VelvetdeepArt {
    const val LIMIT=20

    fun draw(
        b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,
        hostX:Int,floorY:Int,side:Int,topY:Int,zone:Int,species:Int,
        phase:Int,active:Boolean,animate:Boolean
    ) {
        if(!b.artReady || !b.canFitScene(LIMIT) || !mx.isFinite() || !my.isFinite() ||
            mx<=0 || my<=0 || !cx.isFinite() || !cy.isFinite() || u !in 1f..2048f ||
            hostX !in -65536..65535 || floorY !in -4096..4095 || topY !in -4096..4095 ||
            side!=1 && side!= -1 || zone !in 1..3 || species !in 1..20 || phase !in 0..239)return
        val height=floorY-topY
        if(height !in 8..10)return
        val root=mx+((hostX+(if(side<0)1.0 else 0.0)-cx)*u).toFloat()
        val far=root+6*side*u
        val roof=my+((topY-cy)*u).toFloat()
        if(!root.isFinite() || !roof.isFinite() || max(root,far)<=0 ||
            min(root,far)>=2*mx || roof+height*u<=0 || roof>=2*my)return

        // Only stretch the middle flutes. Keep both the lip two tiles
        // below the vault and the rooted daughters at full proportion.
        fun y(v:Int)=roof+u*when {
            v<=72 -> v/24f
            v>=144 -> height-(216-v)/24f
            else -> 3f+(v-72)*(height-6)/72f
        }
        fun tile(l:Int,t:Int,r:Int,d:Int,s:Int,v:Int,w:Int,h:Int,c:Int) {
            val x0=root+side*l*u/24f
            val x1=root+side*r*u/24f
            // Bias nearest-neighbour ties into the cut. Changing screen edges
            // here would leave a crack between flutes when the camera moves.
            val inset=1f/64f
            val u0=(s+inset)/512f
            val u1=(s+w-inset)/512f
            b.textured(min(x0,x1),y(t),max(x0,x1),y(d),if(side>0)u0 else u1,(v+inset)/512f,
                if(side>0)u1 else u0,(v+h-inset)/512f,c,LumenQuadBatch.TEX_SCENE)
        }
        fun white(a:Int)=(a shl 24) or 0xffffff
        fun halo(x:Int,v:Int,r:Int,alpha:Int,gold:Boolean=false) {
            tile(x-r,v-r,x+r,v+r,if(gold)1196 else 1160,146,32,32,white(alpha))
        }
        val beat=((if(animate)phase else 0)+species*17)%240
        val pulse=abs(120-beat)
        halo(75,58,55,68+pulse/3)
        halo(118,175,26,85-pulse/4)
        halo(24,192,24,117,true)
        val tint=when(zone){
            1 -> 0xffffffff.toInt()
            2 -> 0xffdeedff.toInt()
            else -> 0xffffdae7.toInt()
        }
        for(i in 0..5)tile(0,36*i,144,36*(i+1),832+148*i,66,144,36,tint)
        halo(62,18,17,24+pulse/4,true)
        halo(84,46,22,(if(active)131 else 46)+pulse/2,true)
        tile(79,41,88,50,1234,146,9,9,white(if(active)255 else 112))
        // Falling spores follow the open bell down to the receiver,
        // three cells from the trunk. They never leave Rust's six cells.
        for(i in 0..3) {
            val f=(beat+60*i)%240
            val bend=abs(40-f%80)-20
            val x=84+bend/(if(active)5 else 2)
            val v=51+f*139/240
            val a=min(255,min(f+6,240-f)*(if(active)9 else 5))
            halo(x,v,if(active)12 else 8,a/3)
            if(active)tile(x-3,v-5,x+4,v+5,1235,161,7,10,white(a))
            else tile(x-3,v-3,x+4,v+4,1234,146,9,9,white(a*2/3))
        }
    }
}
