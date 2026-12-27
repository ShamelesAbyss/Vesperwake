// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs
import kotlin.math.sin

/** A middle distance between the panorama and the real grove. VRG1 gives
 * the climate at a particular bank, independent of the player's current
 * biome. None of these remnants is a waypoint, collision or interaction. */
internal object RegionalHistory {
    const val LIMIT=224 // Seven possible 23-column districts, 32 strokes each.
    private const val KEEP=768 // Later landmarks, canopies and wildlife.
    private const val VERGE=0x56524731

    fun draw(b:LumenQuadBatch,road:WaterRoad,mx:Float,my:Float,cx:Double,cy:Double,u:Float,
             left:Int,top:Int,cols:Int,rows:Int,tiles:IntArray,geo:ByteArray?,seed:Long,
             day:Float,rain:Boolean,tick:Long,vista:Int,marks:List<HorizonMark> = emptyList()) {
        val scenery=road.scenery ?: return
        val grove=scenery.forest
        if(!road.expedition || !b.artReady || !b.canFitScene(KEEP+32) || cols !in 3..128 ||
            rows !in 6..128 || tiles.size!=cols*rows || geo?.size!=tiles.size*2 ||
            grove.size !in 28..1792 || grove.size%28!=0 || !u.isFinite() || u<8f ||
            !cx.isFinite() || !cy.isFinite() || !day.isFinite())return
        val river=scenery.river
        val salt=(seed xor (seed ushr 32)).toInt()
        val phase=Math.floorMod(salt,23)
        val stop=b.count+LIMIT
        var previous=Int.MIN_VALUE
        // GroveWindow includes a margin on both sides. Resolve district
        // ownership before clipping. A pan never rerolls a visible lane.
        for(k in grove.indices step 7) {
            if(grove[k+6]!=VERGE || grove[k+2]!=0 || grove[k+4]<0 || grove[k+5]!=0 || grove[k+3] !in 1..8)continue
            val col=grove[k]
            val bank=grove[k+1]
            val district=Math.floorDiv(col+phase,23)
            if(district==previous || col+phase-23*district !in 4..18)continue
            previous=district
            if(col<left-2 || col>=left+cols+2 || bank-top !in 5 until rows-1)continue
            if(river.size>=17 && river[9] in 1..4 && abs(river[15]-col)<7)continue
            val h=(grove[k+4]*0x45d9f3b) xor salt xor (district*0x1e35a7bd)
            val key=(h xor (h ushr 16)) and Int.MAX_VALUE
            val region=grove[k+3]
            // The verge sprout stays on one flank. Neither side may
            // consume a tree, a forage sprite, or a landmark's apron.
            for(attempt in 0..1) {
                val side=if((key+attempt) and 1==0)1 else -1
                val root=col+side
                if(root-left !in 1 until cols-1)break
                if(occupied(road,marks,root))continue
                val one=k+7*side
                val two=k+14*side
                if(two !in grove.indices || grove[one+2]!=0 || grove[two+2]!=0 ||
                    grove[one+5]!=0 || grove[two+5]!=0)continue
                val at=(bank-top)*cols+root-left
                val west=foot(tiles,geo,cols,at-1)
                val middle=foot(tiles,geo,cols,at)
                val east=foot(tiles,geo,cols,at+1)
                val high=minOf(west,middle,east)
                if(maxOf(west,middle,east)-high>1 || high !in -1..0 ||
                    (if(side>0)west else east)!=0)continue
                val x=mx+(root+.5-cx).toFloat()*u
                val y=my+(bank+high-cy).toFloat()*u
                if(x+1.5f*u<=0 || x-1.5f*u>=2*mx || y+u<=0 || y-4*u>=2*my)break
                val wet=(geo[at+(middle-1)*cols].toInt() and 255) ushr 3==1
                if(wet && region in 2..6)continue
                if(b.count+32>stop || !b.canFitScene(KEEP+32))return
                paint(b,x,y,u/8,west-high,east-high,region,key,wet,
                    day.coerceIn(0f,1f),rain,tick,vista)
                break
            }
        }
    }

    private fun occupied(road:WaterRoad,marks:List<HorizonMark>,x:Int):Boolean {
        val silhouette=road.trailSilhouetteX
        if(silhouette!=null && abs(silhouette-x)<7)return true
        for(i in marks.indices)if(abs(marks[i].x-x)<7)return true
        val sites=road.sites?.places ?: return false
        for(i in sites.indices)if(abs(sites[i].x-x)<5)return true
        return false
    }

    /** Natural, exposed support only. Edits have no geological source
     * tag. A missing support is never moved down to a cave or a roof. */
    private fun foot(tiles:IntArray,geo:ByteArray,cols:Int,at:Int):Int {
        for(d in -5..1) {
            val cell=at+d*cols
            val tile=tiles[cell]
            if(tile==0)continue
            val tag=geo[cell].toInt() and 255
            return if(d>=-1 && tile in 1..3 && tag and 7==tile && tag ushr 3>=2)d else 9
        }
        return 9
    }

    private val earth=longArrayOf(0,0x514054,0x694545,0x35374f,0x3c4163,0x734347,0x494061,0x3c374f,0x4a425d)
    private val body=longArrayOf(0,0x77645c,0xb76d47,0x57605a,0x65729c,0xad6246,0x7866a1,0x765464,0x76698b)
    private val trim=longArrayOf(0,0xbfa25b,0xe9b968,0xa7a869,0xc7d4ef,0xedac61,0xc8b0f6,0xb39087,0xffb56c)

    private fun paint(b:LumenQuadBatch,x:Float,y:Float,d:Float,west:Int,east:Int,region:Int,
                      key:Int,wet:Boolean,day:Float,rain:Boolean,tick:Long,vista:Int) {
        fun cut(l:Int,base:Int,r:Int,cap:Int,ink:Int) {
            b.rect(x+l*d,y-cap*d,x+r*d,y-base*d,ink)
        }
        val sunlight=if(rain)day*.66f else day
        val shade=ClassicVista.tint(0x201e3a,earth[region],sunlight) and 0xffffff or 0xdc000000.toInt()
        val wall=ClassicVista.tint(0x373451,body[region],sunlight) and 0xffffff or 0xe4000000.toInt()
        val rim=ClassicVista.tint(0x756592,trim[region],sunlight) and 0xffffff or 0xdf000000.toInt()
        val glow=ClassicVista.tint(0xffcc73,trim[region],sunlight) and 0xffffff or 0xde000000.toInt()
        val worn=key and 4!=0
        val rise=(key ushr 4) and 3
        val sway=if(tick==0L)0 else (sin((tick%240)*.02617994f+key%31)*1.45f).toInt()
        val inlay=vista>=1600
        val fine=vista>=2048
        val masonry=region in 4..6
        if(masonry) {
            cut(-10,-west*8,-4,3,shade); cut(4,-east*8,10,3,shade)
            cut(-4,0,4,3,wall)
        } else {
            cut(-9,-west*8,-7,3,shade);cut(7,-east*8,9,3,shade)
        }
        cut(-10,2,10,4,shade)
        if(inlay)cut(-9,3,-2+rise,4,wall)
        when(region) {
            1 -> { // Lanternfen. Raised eel smokehouse, thatch and tide staff.
                val h=12+rise
                cut(-7,4,5,h,shade); cut(-6,5,-2,h-1,wall); cut(1,5,4,h-2,wall)
                cut(-10,h-1,8,h+1,shade); cut(-9,h+1,7,h+3,wall)
                cut(-6,h+3,4,h+5,wall);cut(-4,h+5,2,h+6,rim)
                cut(-9,h,if(worn)-4 else 3,h+1,rim);cut(-5,7,-3,9,glow)
                cut(9,3,10,h+5,shade)
                for(i in 0..2)cut(8,5+i*3,9,6+i*3,rim)
                if(!worn) { cut(-5,h+6,-4,h+9,shade);cut(-7,h+8,-2,h+9,rim) }
                if(fine) {
                    cut(-2,h-3,4,h-2,rim);cut(-8,h-2,-7,h,wall)
                    cut(-6,h+2,-2,h+3,rim);cut(2,h-2,3,h,wall)
                    cut(-7,h-4,-6,h,shade)
                    if(wet || rain)cut(7,5+sway,11,6+sway,0x99cad5df.toInt())
                }
            }
            2 -> { // Windgrass. Vented grain crib on piles with a wheatsheaf.
                val h=14+rise
                cut(-8,4,5,h,shade);cut(-7,6,4,h-1,wall)
                for(i in 0..2)cut(-6+i*3,h-5,-5+i*3,h-2,shade)
                cut(-10,h-1,7,h+1,shade)
                for(i in 0..3) {
                    cut(-9+2*i,h+1+2*i,6-2*i,h+3+2*i,wall)
                    if(inlay)cut(-9+2*i,h+2+2*i,-6+2*i,h+3+2*i,rim)
                }
                cut(-3,h+9,0,h+10,rim);cut(-8,6,5,7,rim)
                if(!worn) {
                    cut(7,4,9,13,wall);cut(6,6,10,8,shade)
                    cut(5,10,7,14,rim);cut(9,11,11,15,rim);cut(7+sway,13,9+sway,17,rim)
                }
                if(fine) {
                    cut(-6,h-4,-5,h-3,glow);cut(-8,h-1,-2,h,wall)
                    cut(-4,h+4,3,h+5,shade);cut(-3,h+6,1,h+7,shade)
                }
            }
            3 -> { // Cloudpine. Abandoned resin press, hanging pitch pots.
                val h=16+rise
                cut(-7,4,-4,h,shade);cut(4,4,7,h,shade)
                cut(-9,h-5,9,h-3,wall); cut(-11,h-2,11,h,shade)
                cut(-8,h,8,h+2,wall);cut(-10,h+2,10,h+3,rim)
                cut(-11,h+2,-9,h+5,wall); if(!worn)cut(9,h+2,11,h+5,wall)
                cut(-2,h+3,2,h+4,shade);cut(-1,h+4,1,h+7,wall)
                cut(-1,9,1,h-3,wall);cut(-3,8,3,10,rim);cut(-2,5,2,8,shade)
                cut(-1,6,1,7,glow)
                if(fine) { cut(-3,h+3,3,h+4,wall);cut(5,6,6,h-6,wall) }
                if(inlay)for(i in 0..2){
                    val l=-10+i*2
                    cut(l,h-4-i*2,l+1,h,rim)
                    if(fine)cut(l+sway,h-6-i*2,l+1+sway,h-4-i*2,rim)
                }
            }
            4 -> { // Rimepeak. Steep snow shed with a stone flue.
                val h=11+rise
                cut(-8,4,8,h,shade);cut(-7,5,7,h,wall)
                cut(3,h,6,h+10,shade);cut(2,h+9,7,h+11,rim)
                for(i in 0..4){
                    cut(-10+2*i,h+2*i,10-2*i,h+2+2*i,shade)
                    cut(-10+2*i,h+1+2*i,-6+2*i,h+2+2*i,rim)
                    if(!worn || i>=2)cut(7-2*i,h+1+2*i,10-2*i,h+2+2*i,rim)
                }
                cut(-3,4,0,9,shade);cut(2,7,5,9,glow)
                if(fine) {
                    cut(-7,h-2,-6,h+1,rim)
                    cut(-7,6,-4,7,shade);cut(5,4,9,5,rim)
                }
                if(vista>=4096 && !worn) {
                    cut(3+sway,h+12,6+sway,h+14,0x7edacede)
                    cut(5+2*sway,h+15,9+2*sway,h+16,0x54dad6e4)
                }
            }
            5 -> { // Sunscar. Split ochre sundial and stepped plinth.
                val h=(if(worn)16 else 22)+rise
                cut(-8,4,8,6,wall);cut(-7,6,7,8,shade);cut(-5,8,5,10,wall)
                cut(-4,10,3,h,shade);cut(-3,10,1,h-1,wall)
                cut(-4,h-2,3,h-1,rim);cut(-3,h,if(worn)-1 else 2,h+2,wall)
                if(!worn)cut(-2,h+2,1,h+3,rim)
                cut(-1,13,0,h-2,rim);cut(-2,11,1,12,rim)
                cut(7,6,9,11,shade);cut(6,10,10,12,rim)
                if(inlay){cut(-8,5,4,6,rim);cut(-10,4,-9,9,shade)}
                if(fine) {
                    cut(-5,9,-1,10,rim);cut(5,5,8,6,shade)
                    cut(-2,h-4,2,h-3,wall);cut(-7,1,-2,2,wall)
                    cut(3,2,8,3,wall)
                }
            }
            6 -> { // Vitrial Steppe. Amethyst kiln with a suspended lens.
                val h=12+rise
                cut(-7,4,7,6,wall);cut(-4,6,4,8,shade)
                for(i in 0..2) {
                    cut(-7-i,5+3*i,-5-i,9+3*i,shade)
                    if(!worn || i==0)cut(5+i,5+3*i,7+i,9+3*i,shade)
                }
                cut(-9,14,-8,18,rim);if(!worn)cut(8,14,9,18,rim)
                val z=h+sway
                cut(-1,z-3,1,z+6,wall);cut(-2,z-1,2,z+4,wall)
                cut(-3,z,3,z+3,wall);cut(-2,z+1,0,z+4,rim)
                cut(-1,z+3,0,z+6,0xc4f5dafa.toInt())
                if(fine) {
                    cut(-5,5,4,6,rim);cut(-1,7,1,8,rim)
                    cut(-6,0,-5,3,rim);cut(5,0,6,3,rim)
                    cut(-1,2,1,4,wall)
                }
                if(vista>=4096)cut(3-sway,h+6,4-sway,h+8,rim)
            }
            7 -> { // Dreadtide. Grounded hull, split ribs and a broken mast.
                val h=(if(worn)13 else 19)+rise
                cut(-6,4,6,6,wall);cut(-8,6,8,8,shade);cut(-10,8,10,10,wall)
                cut(-11,10,-8,14,shade);cut(8,10,11,12,shade)
                cut(-4,10,-2,h,shade);cut(-5,h,-3,h+3,shade)
                cut(-7,h-3,3,h-2,wall)
                for(i in 0..2)cut(i*3,7,i*3+1,11+i,shade)
                cut(-9,9,-1,10,rim)
                if(inlay){cut(-8,6,2,7,wall);cut(-11,13,-9,14,rim)}
                if(fine){
                    cut(-1,8,0,9,shade);cut(-8,8,-6,9,shade)
                    cut(-5,h-2,-4,h+1,rim);cut(-7,3,-3,4,wall)
                    cut(9,12,10,15,wall)
                }
                if(fine && (wet || rain))cut(-8+sway,4,-3+sway,5,0x77bcc5dd)
            }
            else -> { // Auroral Sea. Salt nets and amber sinkers hung to dry.
                val h=15+rise
                cut(-9,4,-7,h+4,shade);cut(7,4,9,h+1,shade)
                cut(-11,h,0,h+2,wall);cut(0,h-1,10,h+1,wall)
                cut(-10,h+4,-6,h+5,rim)
                val n=if(worn)3 else 5
                for(i in 0 until n) {
                    val l=-6+3*i
                    val z=h-11+abs(i-2)
                    cut(l,z,l+1,h,wall)
                    cut(l+sway,z-2,l+2+sway,z,rim)
                }
                cut(-6,h-4,3*n-8,h-3,wall);cut(-6,h-7,3*n-8,h-6,wall)
                if(inlay)cut(-9,5,-7,7,rim)
                if(fine) {
                    cut(7,h-3,9,h-2,rim);cut(-7,h+1,-3,h+2,rim)
                    cut(-9,h-5,-8,h-2,wall);cut(-11,h-2,-10,h,shade)
                }
            }
        }
    }
}
