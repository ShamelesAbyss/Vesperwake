// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Acknowledged staff interception. Each bit names a world flank, not a
 * direction relative to the glove. Turning cannot move a bell to another side. */
internal object Hushbell {
    private const val HALF=36
    const val LIMIT=2*HALF

    fun mask(kit:RootsPanel?,recovery:Int):Int {
        if(recovery !in 1..14 || kit==null || !kit.worn.hasKit(28) ||
            kit.p.size!=28 || kit.p[7]<=0 || kit.riding || kit.crouched || kit.hooked ||
            kit.guarding!=0 || kit.ford!=null || kit.castY!=0 || kit.castWord!=0)return 0
        return when(kit.castX-recovery) {
            1720 -> 1
            1740 -> 2
            1760 -> 3
            else -> 0
        }
    }

    fun draw(b:LumenQuadBatch,kit:RootsPanel?,recovery:Int,x:Float,y:Float,u:Float,reduced:Boolean):Boolean {
        val sides=mask(kit,recovery)
        if(sides==0 || !b.artReady || !b.canFitScene(if(sides==3)LIMIT else HALF) ||
            x !in -65536f..65536f || y !in -65536f..65536f || u !in 1f..2048f)return false
        val age=if(reduced)5 else 14-recovery
        val fade=if(reduced)205 else minOf(255,(14-age)*42)
        fun ink(rgb:Int,opacity:Int=255)=rgb or ((opacity*fade/255) shl 24)
        val pearl=ink(0xfff9da)
        val gold=ink(0xffc452)
        val mint=ink(0x93ffec)
        val iris=ink(0xc492ff)
        val sea=ink(0x57bad7)
        val q=u/32f
        val reach=50+minOf(8,age*2)+maxOf(0,age-9)
        val height= -3-age/2
        val spread=minOf(4,age)
        val rim=10+spread
        val crown= -10-spread
        val swing=if(age<8)3-age else minOf(0,age-11)
        for(d in -1..1 step 2) {
            if((sides and if(d<0)1 else 2)==0)continue
            fun cut(dx:Int,dy:Int,w:Int,h:Int,color:Int,base:Int=color) {
                val a=x+d*(reach+dx)*q
                val z=x+d*(reach+dx+w)*q
                b.gradient(minOf(a,z),y+(height+dy)*q,maxOf(a,z),y+(height+dy+h)*q,color,base)
            }
            // Two panes of glass beneath a pierced gold finial. Keep the
            // inner edge well clear of the staff, its jewel and the face.
            cut(-rim-2,crown-1,2*rim+4,9-crown,ink(0x82ebec,8),ink(0xa681ff,83))
            cut(-3,crown-4,6,3,gold,iris)
            cut(-1,crown-5,2,5,pearl)
            cut(-5,crown,10,3,mint,sea)
            cut(-8,crown+3,16,3,sea,ink(0x645ecb,186))
            cut(-9,crown+6,18,2-crown,ink(0x458bbd,155),ink(0x562d96,115))
            cut(-rim+2,2,2*rim-4,4,ink(0x8fa8fc,136),iris)
            for(s in -1..1 step 2) {
                val edge=if(s<0)mint else iris
                cut(s*6-1,crown+2,2,3,pearl,edge)
                cut(s*9-1,crown+5,2,-2-crown,edge,sea)
                cut(s*(rim-3)-2,2,4,3,sea,edge)
                cut(s*(rim-1)-1,5,2,3,edge,pearl)
            }
            cut(-6,crown+5,2,-crown-5,pearl,ink(0x8df8ff,116))
            cut(-5,crown+4,4,2,mint)
            cut(4,-5,2,6,iris,ink(0xa471ff,84))
            // The clapper swings into the rim on receipt. A short bright
            // strike crosses it before the two reflected arcs peel away.
            cut(-1,-3,2,12,gold,iris)
            cut(minOf(0,swing)-1,8,kotlin.math.abs(swing)+2,2,gold)
            cut(swing-3,10,6,3,gold,ink(0xf48b62))
            cut(swing-1,9,2,5,pearl,gold)
            cut(-rim,5,2*rim,3,mint,iris)
            cut(-rim-1,6,2*rim+2,1,pearl)
            if(reduced)continue
            val gap=age/2
            val gleam=ink(0xa2fce1,190)
            cut(-rim-3,7,2*rim+7+gap,2,ink(0xffab53,159))
            cut(-rim+1,12+gap,2*rim-2,1,gleam)
            cut(-rim+6,14+gap,2*rim-12,1,iris)
            val wave=rim+2+age
            cut(wave-2,-10,2,4,iris)
            cut(wave,-6,2,11,pearl,mint)
            cut(wave-2,5,2,4,sea)
            val spark=rim-3+age/2
            cut(spark-2,crown-1-age/2,5,1,pearl)
            cut(spark,crown-3-age/2,1,5,pearl)
            cut(-rim-1,crown+3-age/3,2,2,gold)
            cut(-rim+2,crown-4-age/3,1,2,mint)
        }
        return true
    }
}
