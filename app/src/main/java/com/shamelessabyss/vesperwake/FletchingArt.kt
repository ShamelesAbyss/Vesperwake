// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** The released string rings down at the glove. Projectiles belong to
 * LEV1. The inset on the riser keeps the colour of the arrow just spent. */
internal object FletchingArt {
    private const val LIMIT=36
    private const val INK=0xff201933.toInt()
    private const val HIDE=0xff9a4b47.toInt()
    private const val WRAP=0xff604367.toInt()
    private const val COPPER=0xffdf7c4c.toInt()
    private const val BRASS=0xffffbb5f.toInt()
    private const val GILT=0xffffeda5.toInt()
    private const val BONE=0xffcae4eb.toInt()
    private const val PEARL=0xfffcfff2.toInt()
    private const val TEAL=0xff35cbb9.toInt()
    private const val STEEL=0xff6883aa.toInt()
    private const val CORD=0xffffd283.toInt()
    private const val INSET=0 // Replaced at emission with the spent arrow's colour.

    // Distances in whole texels. The first rebound carries the tips forward,
    // then the string crosses the rest line with a smaller amplitude.
    private val recoil=intArrayOf(0,-1,-1,0,0,0)
    private val flick=intArrayOf(1,-2,1,-1,0,0)
    private val ring=intArrayOf(1,-1,1,0,1,0)

    private class Cel(private val step:Int,private val kind:Int,private val tilt:Int) {
        val runs=IntArray(LIMIT*5)
        var count=0
            private set
        private val marrow=kind==1
        private val grip=8+recoil[step]
        private val shift=flick[step]
        private val tip=grip-7+shift
        private val span=if(tilt==0)17 else 14
        // The raised arm presents the bow farther forwards so the upper
        // horn clears the fitted face, even at the peak of recoil.
        private val reach=if(kind==2)0 else if(tilt==0)5 else 9

        init {
            if(kind==2)windlass() else bow()
        }

        private fun box(x:Int,y:Int,w:Int,h:Int,color:Int) {
            val i=count++*5
            runs[i]=x
            runs[i+1]=if(tilt<0)1-y-h else y
            runs[i+2]=x+w
            runs[i+3]=if(tilt<0)1-y else y+h
            runs[i+4]=color
        }

        // Integer projection at 35 degrees. Stage all cels once, including
        // the sloped steps of the string, without rotating a finished sprite.
        private fun px(x:Int,y:Int)=reach+if(tilt==0)x else Math.floorDiv(13*x-9*y+8,16)
        private fun py(x:Int,y:Int)=if(tilt==0)y else Math.floorDiv(9*x+13*y+8,16)
        private fun stud(x:Int,y:Int,w:Int,h:Int,color:Int) {
            box(px(x,y)-w/2,py(x,y)-h/2,w,h,color)
        }
        private fun bar(x:Int,y:Int,x2:Int,y2:Int,pad:Int,color:Int) {
            val a=px(x,y)
            val b=py(x,y)
            val c=px(x2,y2)
            val d=py(x2,y2)
            box(minOf(a,c)-pad,minOf(b,d)-pad,
                kotlin.math.abs(a-c)+1+pad*2,kotlin.math.abs(b-d)+1+pad*2,color)
        }

        private fun bow() {
            val wood=if(marrow)BONE else BRASS
            val edge=if(marrow)PEARL else GILT
            val cord=if(marrow)0xff9fe3ff.toInt() else CORD
            // A fine vibrating cord. The hand occludes the middle.
            for(side in -1..1 step 2) {
                val sections=if(tilt==0)3 else 4
                for(i in 0 until sections) {
                    val a=span*i/sections
                    val b=span*(i+1)/sections
                    val x=tip+ring[step]*(sections-i)/sections
                    val next=tip+ring[step]*(sections-i-1)/sections
                    bar(x,side*a,next,side*(b-1),0,cord)
                }
            }
            for(pad in 1 downTo 0) for(side in -1..1 step 2) {
                val bend=grip-4+shift/2
                val flared=if(marrow)1 else 0
                val root=if(pad>0)INK else if(marrow)TEAL else COPPER
                val bark=if(pad>0)INK else wood
                bar(grip,side,grip+flared,side*5,pad,root)
                bar(grip+flared,side*5,grip-1,side*8,pad,bark)
                bar(grip-2,side*9,bend,side*(span-3),pad,bark)
                bar(bend,side*(span-2),tip,side*span,pad,if(pad>0)INK else edge)
            }
            for(side in -1..1 step 2) {
                if(marrow)stud(grip+2,side*7,4,2,PEARL)
                else stud(grip,side*7,2,2,GILT)
                stud(tip,side*span,2,2,if(step<2)INSET else if(marrow)TEAL else COPPER)
            }
            // Wrist, bracer, glove and enamel inset.
            val hx=px(grip,0)
            val hy=py(grip,0)
            box(-1,-2,reach,5+hy/3,INK)
            box(reach-2,hy/2-2,hx-reach+4,hy/2+5,INK)
            box(0,-1,reach,3+hy/3,WRAP)
            box(reach-1,hy/2-1,hx-reach+1,hy/2+3,HIDE)
            box(reach-2,hy/2-1,2,3,BRASS)
            stud(grip,0,5,6,INK)
            stud(grip,0,4,3,BRASS)
            stud(grip+1,0,2,2,INSET)
        }

        private fun windlass() {
            val slide=recoil[step]
            val pivot=13+slide
            val hook=8+slide+shift
            val y=if(tilt==0)-3 else -1
            val span=if(tilt==0)10 else 9
            for(side in -1..1 step 2) {
                bar(hook,y+side*span,hook,y+side*(span/2),0,CORD)
                bar(hook+ring[step],y+side*(span/2),hook+ring[step],y+side*2,0,CORD)
            }
            // The two short prod limbs ride a rigid stock.
            for(pad in 1 downTo 0) for(side in -1..1 step 2) {
                val elbow=y+side*(span-2)
                bar(pivot,y,pivot-1,elbow,pad,if(pad>0)INK else STEEL)
                bar(pivot-1,elbow,hook,y+side*span,pad,if(pad>0)INK else BONE)
            }
            for(pad in 2 downTo 1) for(i in -2..3) {
                val start=slide+i*4
                val c=when {
                    pad==2 -> INK
                    i<1 -> HIDE
                    i==1 -> BRASS
                    else -> STEEL
                }
                bar(start,y,start+3,y,pad,c)
            }
            for(side in -1..1 step 2) {
                stud(hook,y+side*span,2,2,if(step<2)INSET else BRASS)
                stud(pivot-1,y+side*6,2,3,PEARL)
            }
            stud(slide-7,y,3,4,COPPER)
            stud(pivot,y,4,5,INK)
            stud(pivot,y,2,3,INSET)
            stud(4+slide,y-1,4,1,GILT)
            bar(1,y,0,1,1,INK)
            stud(0,0,4,3,HIDE)
            stud(0,-1,3,1,BRASS)
            stud(8+slide,y-1,2,1,PEARL)
        }
    }

    private val cels=Array(54) { Cel(it%6,it/6%3,it/18-1) }

    fun draw(b:LumenQuadBatch,handX:Float,handY:Float,u:Float,left:Boolean,
             step:Int,weapon:Int,arrow:Int,tilt:Int):Boolean {
        if(step !in 0..5 || tilt !in -1..1 || !(u>=1f && u<=2048f) ||
            !(kotlin.math.abs(handX)<=131072f && kotlin.math.abs(handY)<=131072f))return false
        val kind=when(weapon) {
            2 -> 0
            23 -> 1
            26 -> 2
            else -> return false
        }
        val charge=when(arrow) {
            3 -> 0xffff794a.toInt()
            4 -> 0xff82fcff.toInt()
            5 -> 0xffe89dff.toInt()
            else -> return false
        }
        val cel=cels[step+kind*6+(tilt+1)*18]
        if(!b.canFitScene(cel.count))return false
        val unit=u/32f
        val x=handX+if(left)unit*.5f else -unit*.5f
        val y=handY-unit*.5f
        val a=cel.runs
        var i=0
        while(i<cel.count*5) {
            val l=if(left)-a[i+2] else a[i]
            val r=if(left)-a[i] else a[i+2]
            b.rect(x+l*unit,y+a[i+1]*unit,x+r*unit,y+a[i+3]*unit,if(a[i+4]==INSET)charge else a[i+4])
            i+=5
        }
        return true
    }
}
