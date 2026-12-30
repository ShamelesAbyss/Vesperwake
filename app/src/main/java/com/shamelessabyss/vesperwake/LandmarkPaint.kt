// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.SignalCloth.Joint
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * One view of each ATLAS place, from the distant skyline down to the actual floor.
 * The frame owns discovery, position, restoration and socket eligibility. No camera
 * history, inventory probes, random rolls or alternate copy of a TRL1 mechanism.
 */
internal object LandmarkPaint {
    private const val SITES = 9
    private const val BASE = 44
    private const val DETAIL = 66
    private const val FINE = 96
    private const val LIMIT = 396
    // A building may sit directly behind an Atlas flag. Always leave room
    // for the original detail tier, even when all nine bearings coincide.
    fun reservation(count:Int,budget:Int)=min(LIMIT,count.coerceIn(0,SITES)*when {
        budget>=2048 -> FINE
        budget>=1600 -> DETAIL
        else -> BASE
    })
    private val brushes = object : ThreadLocal<Brush>() {
        override fun initialValue() = Brush()
    }

    fun draw(b:LumenQuadBatch, marks:List<HorizonMark>, mx:Float, my:Float, cx:Double, cy:Double,
             u:Float, tick:Long, day:Float, rain:Boolean, budget:Int, wheelRunning:Boolean=false, playerX:Double=cx) {
        if (marks.isEmpty() || mx <= 0f || my <= 0f || u <= 0f || !b.canFitScene(BASE)) return
        brushes.get()!!.draw(b,marks,mx,my,cx,cy,u,tick,day.coerceIn(0f,1f),rain,budget,wheelRunning,playerX)
    }

    private fun ease(value:Float):Float {
        val t = value.coerceIn(0f,1f)
        return t*t*(3f-2f*t)
    }

    // Follow the true bearing at contact. Blend into a shallow, still positive
    // slope instead of piling all distant landmarks onto a clamped screen edge.
    private fun bearing(d:Float, half:Float, scale:Float):Float {
        val near = min(8f,half*.45f)
        if (d <= near) return d
        // Keep a share of the angular travel for the receding outer edge.
        // Otherwise a pennant mounted to one side of a shrinking roof drifts
        // briefly backwards on a narrow display.
        val outer = min(2.75f,(half*.89f-near)*.78f)
        val room = half*.89f-near-outer*.78f
        val shoulder = room*.34f
        val slope = (room-shoulder)/(128f-near)
        val run = d-near
        return near+run*slope+shoulder*(1f-exp(-run*(1f-slope)/shoulder))+outer*(1f-scale)
    }

    private class Brush {
        private val order = IntArray(SITES)
        private val costs = IntArray(SITES)
        private val distance = FloatArray(SITES)
        private val side = FloatArray(SITES)
        private val retreat = FloatArray(SITES)
        private val scale = FloatArray(SITES)
        private var target:LumenQuadBatch? = null
        private val batch get() = target!!
        private var baseX = 0f
        private var baseY = 0f
        private var headroom = 0f
        private var step = 0f
        private var detail = false
        private var fine = false
        private var tick = 0L
        private var wet = false
        private var wind = 0f
        private var detailFade = 1f
        private var fineFade = 1f
        private var wash = 1f
        private var dark = 0
        private var wall = 0
        private var edge = 0
        private var trim = 0
        private var roof = 0
        private var light = 0
        private var household=false
        private var device = 0
        private var cloth = 0
        private var braid = 0
        private var fog = 0
        private var haze = 0f
        private var alpha = 0

        fun draw(b:LumenQuadBatch, marks:List<HorizonMark>, mx:Float, my:Float, cx:Double, cy:Double,
                 u:Float, clock:Long, day:Float, rain:Boolean, budget:Int, wheelRunning:Boolean, playerX:Double) {
            var n = 0
            for (i in 0 until min(marks.size,SITES)) {
                val m = marks[i]
                val d = abs(m.x+.5-cx).toFloat()
                if (d >= 128f || m.slot !in 0 until SITES) continue
                var j = n
                while (j>0 && distance[j-1]>d) {
                    order[j] = order[j-1]
                    distance[j] = distance[j-1]
                    j--
                }
                order[j] = i
                distance[j] = d
                n++
            }
            // Admit whole silhouettes nearest first. Reserve their full cost
            // before adding any decorative courses. Paint distant roofs first.
            while (n>0 && !b.canFitScene(n*BASE)) n--
            if (n==0) return
            var reserved = n*BASE
            for (i in 0 until n) {
                val d = distance[i]
                val cost = when {
                    budget>=2048 && d<72 && reserved+FINE-BASE<=LIMIT && b.canFitScene(reserved+FINE-BASE) -> FINE
                    budget>=1600 && d<92 && reserved+DETAIL-BASE<=LIMIT && b.canFitScene(reserved+DETAIL-BASE) -> DETAIL
                    else -> BASE
                }
                costs[i] = cost
                reserved += cost-BASE
            }
            project(marks,n,mx/u,cx)
            target = b
            headroom = my*.3f
            wet = rain
            tick = clock
            wind = if (clock==0L) 0f else sin((clock%144)*(Math.PI/72)).toFloat()*(if(wet).95f else .55f)
            var supper:HorizonMark?=null
            var road:HorizonMark?=null
            for (i in n-1 downTo 0) {
                val mark = marks[order[i]]
                val d = distance[i]
                val dx = mark.x+.5-cx
                val far = retreat[i]
                val ground = (mark.y-cy).toFloat()*u
                val air = min(my*.24f,u*3f)
                val skyline = (ground*.16f).coerceIn(-air*.6f,air*.6f) -
                    air*(.18f+.63f*d/128f + if(mark.slot==8).45f else 0f)
                baseX = mx+side[i]*u
                baseY = my+ground*(1f-far)+skyline*far
                step = u*.25f*scale[i]
                if (baseY+step*(if(mark.slot==4)12 else 9)<0 || baseY-step*42>my*2) continue
                detail = costs[i]>=DETAIL
                fine = costs[i]>=FINE
                detailFade = ease((92f-d)/18f)
                fineFade = ease((72f-d)/16f)
                // Peeking moves the camera up to seven columns past the explorer.
                // Fade at both boundaries without changing the projected bearing.
                palette(mark,day,maxOf(d,abs(mark.x+.5-playerX).toFloat()),far)
                if (alpha==0) continue
                // The projected bank recedes into the panorama. Foreground
                // terrain and the physical ruin are still drawn over this layer.
                if (far>0f) {
                    val foot = faded(dark,.61f*far)
                    val bottom = maxOf(my+2*u,baseY+step*4)
                    b.gradient(baseX-14*step,baseY,baseX+14*step,bottom,foot,foot and 0xffffff)
                    b.gradient(baseX-17*step,baseY+step,baseX+17*step,bottom,faded(foot,.45f),foot and 0xffffff)
                    box(-14,-1,28,1,foot)
                }
                when(mark.slot) {
                    0 -> roost(mark.variant,mark.known && mark.restored && mark.socket!=0)
                    1 -> honey(mark.variant,mark.known && mark.restored)
                    2 -> wheel(mark.variant,wheelRunning)
                    3 -> lanterns(mark.variant)
                    4 -> net(mark.variant,mark.known && mark.restored,mark.x<0)
                    5 -> wreck(mark.variant,mark.restored,mark.x<0)
                    6 -> bells(mark.variant,mark.restored)
                    7 -> crane(mark.variant,mark.known && mark.restored)
                    8 -> viaduct(mark.variant)
                }
                if (mark.socket!=0 && d<12) {
                    val x=mx+dx.toFloat()*u
                    val y=my+ground
                    val opacity=ease((12f-d)*.25f)
                    if(!mark.restored)socket(mark.socket,x,y,u,opacity)
                    // The flag can be on either roof. Mark the actual center
                    // column on the ground, even when the lamp is occupied.
                    b.rect(x-.42f*u,y-.14f*u,x+.42f*u,y,faded(light,opacity))
                }
                if(mark.linked && mark.known && mark.restored && (mark.socket==-1 || mark.socket==1)) {
                    if(mark.slot==3)supper=mark
                    if(mark.slot==8)road=mark
                }
            }
            // Journal illustrations have only one mark. Both buildings must
            // have been admitted, including their independent reservations.
            if(supper!=null && road!=null)prismway(supper,road,mx,my,cx,cy,u)
            target = null
        }

        // Lantern Supper and Vitrial Road are only ten tiles apart. Reserve a
        // little angular space for silhouettes on the same shore. The entering
        // mark has zero influence at the horizon and a nearby one stays fixed.
        private fun project(marks:List<HorizonMark>,n:Int,half:Float,cx:Double) {
            val near = min(8f,half*.45f)
            for (i in 0 until n) {
                val d = distance[i]
                val sign = if (marks[order[i]].x+.5 < cx) -1f else 1f
                retreat[i] = ease((d-near)/(12f+half*.7f))
                scale[i] = 1f-retreat[i]*(.58f+.2f*d/128f)
                side[i] = sign*bearing(d,half,scale[i])
                for (j in 0 until i) {
                    if (side[j]*sign<=0f || d<=near) continue
                    val gap = 4f*(scale[i]+scale[j])+.32f-(side[i]-side[j])*sign
                    if (gap<=0f) continue
                    val outer = (half-side[i]*sign-2.9f*scale[i]).coerceAtLeast(0f)
                    val inner = (side[j]*sign-2f).coerceAtLeast(0f)*ease((distance[j]-near)/6f)
                    val push = min(outer,maxOf(gap*.5f,gap-inner))
                    side[i] += sign*push
                    side[j] -= sign*min(inner,gap-push)*ease((128f-d)/24f)
                }
            }
        }

        private fun mix(a:Int,b:Int,t:Float):Int {
            val k = (256*t).toInt()
            val rb = ((a and 0xff00ff)*(256-k)+(b and 0xff00ff)*k) ushr 8
            val g = ((a and 0xff00)*(256-k)+(b and 0xff00)*k) ushr 8
            return (rb and 0xff00ff) or (g and 0xff00)
        }

        private fun color(a:Int,b:Int,t:Float) = alpha or mix(mix(a,b,t),fog,haze)
        private fun faded(c:Int,t:Float) = (c and 0xffffff) or (((c ushr 24)*t).toInt() shl 24)

        private fun palette(m:HorizonMark,day:Float,d:Float,far:Float) {
            val sun = if(wet) day*.58f else day
            fog = mix(0x525174,if(wet)0x7a91a8 else 0xb4a1af,day)
            haze = far*(if(wet).50f else .35f)
            alpha = ((255f-42f*far)*ease((128f-d)/24f)).toInt() shl 24
            dark = color(0x15172f,0x352641,sun)
            wall = color(0x333158,0x945760,sun)
            trim = color(0x98626c,0xf5b46b,sun)
            edge = color(0x786186,0xd2886d,sun)
            roof = color(0x363460,when(m.slot) {
                0,2 -> 0x28737b
                1,7 -> 0xc85b44
                3,4 -> 0x644474
                5 -> 0xa23c4d
                6 -> 0x7a96c5
                else -> 0x4691a6
            },sun)
            light = if (m.restored && (m.slot!=1 || m.known)) color(0x95ffe1,0x95ffe1,sun) else color(0xffc56b,0xffdf90,sun)
            // Consistent wayfinding colours, even at dusk. Discovered sites
            // receive a gold finial without changing either stripe.
            device = m.slot
            cloth = alpha or mix(0xff7151,fog,haze*.22f)
            braid = alpha or mix(0x81ffe4,fog,haze*.22f)
            household=m.home
            finial = if(m.home) alpha or 0xffd05c else if (m.known) light else trim
        }

        private var finial = 0

        // Four architectural units per world cell, with +y above the footing.
        private fun box(x:Int,y:Int,w:Int,h:Int,c:Int,base:Int=c) =
            shape(x.toFloat(),y.toFloat(),w.toFloat(),h.toFloat(),c,base)

        private fun shape(x:Float,y:Float,w:Float,h:Float,c:Int,base:Int=c) {
            batch.gradient(baseX+x*step,baseY-(y+h)*step,baseX+(x+w)*step,baseY-y*step,
                if(wash==1f) c else faded(c,wash),if(wash==1f) base else faded(base,wash))
        }

        // Dress the existing structural quads. Preserve the light gradient,
        // draw order, trim, sockets and all three reservation limits.
        private fun timber(joint:Joint,x:Int,y:Int,w:Int,h:Int,c:Int,base:Int=c) =
            timber(joint,x.toFloat(),y.toFloat(),w.toFloat(),h.toFloat(),c,base)

        private fun timber(joint:Joint,x:Float,y:Float,w:Float,h:Float,c:Int,base:Int=c) {
            val i=batch.count
            shape(x,y,w,h,c,base)
            if(batch.joineryReady && batch.count>i)joint.bind(batch,i)
        }

        private inline fun detail(paint:()->Unit) {
            if(!detail) return
            val old = wash
            wash = min(old,detailFade)
            paint()
            wash = old
        }

        private inline fun fine(paint:()->Unit) {
            if(!fine) return
            val old = wash
            wash = min(old,fineFade)
            paint()
            wash = old
        }

        private fun flag(x:Int,y:Int) {
            // A close camera on a short display may crop the crown entirely.
            // Fly from the same support lower down until the crown is visible.
            val foot = min(y.toFloat(),maxOf(2f,(baseY-headroom)/step-9))
            shape(x-1f,foot,1f,8f,dark)
            if(household) shape(x-3f,foot+8f,7f,1.5f,finial) else shape(x-1f,foot+8f,1f,1f,finial)
            stripe(x.toFloat(),foot+5f,cloth,false,false)
            stripe(x.toFloat(),foot+3f,braid,true,false)
            stripe(x+6f,foot+6f+wind,cloth,false,true)
            stripe(x+6f,foot+3f+wind,braid,true,true)
        }

        private fun stripe(x:Float,y:Float,c:Int,lower:Boolean,tail:Boolean) {
            val w=if(tail)2f else 6f
            val h=if(tail)1f else 2f
            if(!batch.signalClothReady) {
                shape(x,y,w,h,c)
                return
            }
            SignalCloth.stripe(batch,device,lower,tail,baseX+x*step,baseY-(y+h)*step,
                baseX+(x+w)*step,baseY-y*step,if(wash==1f)c else faded(c,wash))
        }

        // The socket belongs to the real grid, never the distant projection.
        private fun socket(side:Int,x:Float,y:Float,u:Float,opacity:Float) {
            val left = x+(side*2-.5f)*u
            val top = y-4*u
            val c = faded(light,opacity)
            val stroke = u*.10f
            batch.rect(left,top,left+u,top+stroke,c)
            batch.rect(left,top+u-stroke,left+u,top+u,c)
            batch.rect(left,top+stroke,left+stroke,top+u-stroke,c)
            batch.rect(left+u-stroke,top+stroke,left+u,top+u-stroke,c)
        }

        // Low eaves over a long shadow. The cap position changes with the seed.
        private fun gable(x:Int,y:Int,r:Int,lean:Int) {
            box(x-r,y,r*2,1,dark)
            box(x-r,y+1,r*2,2,roof)
            box(x-r+2,y+3,r*2-4,2,roof)
            box(x-r+4+lean,y+5,r*2-8,2,roof)
            box(x+lean-2,y+7,4,1,trim)
            detail {
                box(x-r,y+2,2,2,edge)
                box(x+r-2,y+2,2,2,edge)
                box(x-r+2,y+4,3,1,edge)
                box(x-r+4+lean,y+6,3,1,trim)
            }
            fine {
                for(i in -1..1) {
                    shape(x-1f+i*2,y+2.75f,1.65f,.35f,dark)
                    shape(x-1.2f+i*2,y+1.25f,.8f,.45f,edge)
                    shape(x-1f+i*2,y-.5f,.7f,1.1f,wall)
                }
            }
        }

        private fun window(x:Int,y:Int) {
            box(x,y,3,4,dark)
            box(x,y+1,2,2,light,trim)
            fine {
                shape(x+.25f,y+1f,.3f,2f,light)
                shape(x+.9f,y+.5f,.3f,3f,dark)
                shape(x-.25f,y+.5f,3.5f,.5f,edge)
            }
        }

        private fun lantern(x:Int,y:Int,len:Int) {
            box(x,y-len,1,len,dark)
            box(x-1,y-len-3,3,3,light,trim)
            detail {
                box(x-1,y-len,3,1,trim)
                box(x,y-len-4,1,1,dark)
                box(x-2,y-len-4,5,5,faded(light,.16f))
            }
        }

        // Moonfir Grove. Two piers straddle the live trees. Keep both lamp
        // cells (6..10 units from centre, 12..16 up) completely clear.
        private fun roost(v:Int,lit:Boolean) {
            val deck = 16+(v and 3)
            val family = v%3
            val sap = alpha or mix(roof,0x9ad8a3,.49f)
            val leaf = alpha or mix(roof,dark,.46f)
            val amber = if(lit) light else trim
            for (s in -1..1 step 2) {
                fun bough(x:Int,y:Int,w:Int,h:Int,c:Int,base:Int=c) =
                    box(if(s<0)-x-w else x,y,w,h,c,base)
                val rise = if(s<0) 0 else 1+v/3
                val sill = deck+1
                timber(Joint.POST,if(s<0)-10-2 else 10,0,2,deck,dark)
                bough(10,0,4,5,wall,dark)
                timber(Joint.BEAM,if(s<0)-6-10 else 6,deck,10,1,trim,dark)
                when(family) {
                    0 -> { // Flaring wings, with a second sweep over the east loft.
                        bough(7,sill,8,4+rise,edge,wall)
                        bough(9,sill,3,3+rise,amber,trim)
                        val y=sill+4+rise
                        bough(5,y,12,1,dark)
                        bough(6,y+1,10,2,roof,leaf)
                        bough(8,y+3,6,1,sap,roof)
                        bough(4,y+1,3,1,sap,roof)
                        bough(15,y+2,2,2+rise,sap,roof)
                        bough(10,y+4,2,1,trim)
                        bough(9,y+2,4,1,leaf)
                        detail {
                            bough(8,sill,1,4+rise,dark)
                            bough(13,sill,1,4+rise,dark)
                            bough(6,y+1,10,1,roof,leaf)
                            bough(7,y-1,8,1,wall)
                        }
                        fine {
                            bough(14,y+2,2,1,trim)
                            bough(7,y+2,2,1,trim)
                            bough(9,y+3,4,1,roof,sap)
                            bough(13,y-1,1,1,trim)
                            bough(8,y-1,1,1,trim)
                            bough(16,y-3,1,3,wall,amber)
                        }
                    }
                    1 -> { // Needle watch, one steep crown above a shorter lookout.
                        val y=sill+3+rise*2
                        bough(8,sill,6,y-sill,wall,dark)
                        bough(10,sill,2,y-sill,amber,edge)
                        bough(7,sill+1+rise,8,1,trim,leaf)
                        bough(7,y,8,1,trim,wall)
                        bough(6,y+1,10,1,leaf)
                        bough(8,y+2,6,2,roof,leaf)
                        bough(9,y+4,4,2,sap,roof)
                        bough(10,y+6,2,3,sap,leaf)
                        bough(10,y+9,2,1,trim)
                        detail {
                            bough(8,y-1,6,1,edge,wall)
                            bough(9,sill,1,y-sill,dark)
                            bough(12,sill,1,y-sill,dark)
                            bough(8,y+3,6,1,sap,roof)
                        }
                        fine {
                            bough(7,y+1,1,2,trim)
                            bough(14,y+1,1,2,trim)
                            bough(9,y+2,1,1,dark)
                            bough(12,y+2,1,1,dark)
                            bough(10,y+4,1,2,leaf)
                            bough(9,sill+1+rise,4,1,trim,leaf)
                        }
                    }
                    else -> { // Split seed pods suspended from a long green spar.
                        val y=sill+7+rise
                        bough(4,y,13,1,trim,dark)
                        bough(6,y+1,9,2,sap,roof)
                        bough(9,y+3,3,1,leaf)
                        bough(8,sill+4,1,y-sill-4,wall)
                        bough(12,sill+4,1,y-sill-4,wall)
                        bough(8,sill,5,6,roof,leaf)
                        bough(6,sill+1,9,4,sap,roof)
                        bough(5,sill+2,11,2,roof,leaf)
                        bough(8,sill+1,5,4,amber,trim)
                        detail {
                            bough(8,y-1,5,1,leaf)
                            bough(7,sill+1,1,3,dark)
                            bough(13,sill+1,1,3,dark)
                            bough(8,sill+5,5,1,trim,roof)
                        }
                        fine {
                            bough(9,sill+1,1,3,leaf)
                            bough(11,sill+1,1,3,leaf)
                            bough(5,sill+3,2,1,trim)
                            bough(14,sill+3,2,1,trim)
                            bough(5,y-2,1,2,wall,amber)
                            bough(15,y-2,1,2,wall,amber)
                        }
                    }
                }
                detail {
                    bough(11,2,1,deck-2,edge,wall)
                    bough(10,6,3,1,trim,wall)
                    bough(12,deck-2,2,2,wall,dark)
                    bough(12,deck-3,1,1,edge,wall)
                }
                fine {
                    bough(10,4,3,1,edge,wall)
                    bough(10,7,2,1,wall)
                    bough(10,10,2,1,edge)
                    bough(13,deck-1,2,1,edge)
                    bough(10,deck-2,2,1,trim,wall)
                    if(family==2) bough(10,sill+1,1,1,light)
                    else shape(s*10.5f-.24f,sill.toFloat(),.48f,3f+rise,dark)
                }
            }
            // An empty cable before discovery. A paid refuge suspends a woven
            // rescue litter between two slings. Only the fabric moves.
            for (i in -2..2) {
                val y = deck-1+abs(i)
                box(i*4-2,y,5,1,dark)
                detail { shape(i*4-2f,y+.62f,4.8f,.38f,trim) }
                fine { shape(i*4-.3f,y-.35f,.6f,1.7f,edge) }
            }
            if(lit) {
                val y=deck-5f+wind*.42f
                for(s in -1..1 step 2) {
                    shape(s*3.5f-.4f,y+1.5f,.8f,deck-y-1.5f,light,roof)
                    shape(s*3f-1f,y+.6f,2f,1.5f,light,leaf)
                }
                shape(-2.5f,y,5f,1.5f,light,roof)
                detail { shape(-2.5f,y-.8f,5f,.8f,roof,leaf) }
                fine { shape(-1.5f,y+.5f,3f,.45f,trim) }
            }
            flag(-10,deck+8)
        }

        // A Sunscar gate over the bore. The high side follows HZN1, never
        // the camera. Keep the three columns between the piers open.
        private fun honey(v:Int,lit:Boolean) {
            val order=v and 3
            val cap=12+order
            val ivory=alpha or mix(trim,0xffebbb,.46f)
            val shale=alpha or mix(dark,0x39566e,.43f)
            val crest=alpha or mix(roof,0xff8233,.27f)
            val sway=if(lit && tick!=0L)sin((tick%240)*(Math.PI/120)).toFloat() else 0f
            for(s in -1..1 step 2) {
                val high=(s>0)==(v<4)
                fun wing(x:Int,y:Int,w:Int,h:Int,c:Int,low:Int=c) =
                    box(if(s<0)-x-w else x,y,w,h,c,low)

                // Red sandstone, narrow glazed reveals and worn foundation.
                wing(6,0,5,cap,if(order%2==0)roof else wall,shale)
                wing(6,0,1,cap,trim,wall)
                wing(6,0,7,5,roof,dark)
                wing(6,0,10,3,wall,dark)
                timber(Joint.BEAM,if(s<0)-6-9 else 6,cap-2,9,2,trim,roof)
                detail {
                    wing(8,5,2,cap-7,if(order==3)edge else shale,dark)
                    wing(6,4,7,1,trim,wall)
                    wing(6,cap-3,6,1,wall,dark)
                }
                fine {
                    for(j in 0..1) {
                        wing(7+4*j,1,3,1,edge,wall)
                        when(order) {
                            0 -> wing(7,5+3*j,4,1,edge,shale)
                            1 -> wing(8,6+2*j,1,1,trim)
                            2 -> wing(7+2*j,6+j,2,3,trim,roof)
                            else -> wing(8+j,5+2*j,1,4,shale,wall)
                        }
                        wing(8+j*4,cap-2,1,1,shale)
                    }
                }
                val y=cap+4
                when(order) {
                    0 -> { // Solar horns. The two tips bend back over the gate.
                        val h=if(high)9 else 4
                        wing(5,y,8,2,crest,wall)
                        wing(8,y+2,7,3,roof,shale)
                        wing(12,y+5,4,h,wall,shale)
                        wing(10,y+5+h,5,2,trim,roof)
                        wing(8,y+7+h,5,2,ivory,trim)
                        wing(6,y+9+h,4,1,trim)
                        wing(2,y,3,3,trim,roof)
                        detail {
                            wing(9,y+3,5,1,ivory,trim)
                            wing(13,y+5,2,h,edge,roof)
                            wing(11,y+6+h,2,1,shale)
                            wing(3,y+1,1,2,ivory)
                        }
                        fine {
                            wing(6,y+1,2,1,ivory)
                            wing(12,y+5,1,h,trim,roof)
                            wing(14,y+5,2,1,shale)
                            wing(10,y+7+h,1,1,crest)
                            wing(6,y+9+h,1,1,ivory)
                        }
                    }
                    1 -> { // The honeycomb cloister hangs a brass weight in each arch.
                        val h=if(high)10 else 5
                        wing(5,y,10,3,roof,shale)
                        wing(6,y+3,2,h,edge,wall)
                        wing(12,y+3,2,h,edge,wall)
                        wing(4,y+3+h,12,2,trim,shale)
                        wing(6,y+5+h,8,2,crest,wall)
                        wing(8,y+7+h,4,2,ivory,roof)
                        wing(9,y+1+h,2,2,trim)
                        detail {
                            wing(6,y+2,8,1,trim,edge)
                            wing(9,y+1+h,2,1,crest)
                            wing(7,y+3+h,6,1,shale)
                            wing(6,y+6+h,8,1,ivory)
                        }
                        fine {
                            wing(7,y+3,1,h,shale,wall)
                            wing(12,y+3,1,h,shale,wall)
                            wing(10,y+1+h,1,1,ivory)
                            wing(5,y+4+h,1,1,ivory)
                            wing(14,y+4+h,1,1,ivory)
                        }
                    }
                    2 -> { // Fanned stone feathers, with an open notch at the heel.
                        val r=if(high)3 else 2
                        for(j in 0..3) {
                            wing(3+3*j,y+j*r,5,r+1,if(j%2==0)crest else trim,shale)
                            detail { wing(4+3*j,y+j*r,1,r,roof,wall) }
                            fine { wing(5+3*j,y+(j+1)*r-1,3,1,ivory,trim) }
                        }
                        wing(13,y+4*r,3,r,trim,roof)
                        wing(14,y+5*r,1,2,ivory)
                        wing(10,y,3,3,roof,wall)
                        fine { wing(11,y+2,1,1,trim) }
                    }
                    else -> { // Terraced burial shrine, one tall funerary obelisk.
                        val h=if(high)11 else 4
                        wing(0,y,9,3,roof,wall)
                        wing(0,y+3,7,3,trim,crest)
                        wing(0,y+6,4,3,crest,wall)
                        wing(0,y+9,2,2,ivory,trim)
                        wing(10,y,4,h,edge,shale)
                        wing(10,y+h,4,2,trim,wall)
                        wing(11,y+h+2,2,3,ivory,crest)
                        detail {
                            wing(2,y+6,1,3,wall)
                            wing(5,y+3,1,3,wall)
                            wing(8,y,1,3,shale)
                            wing(11,y+1,2,h-1,roof,wall)
                        }
                        fine {
                            wing(4,y+4,1,1,ivory)
                            wing(6,y+4,1,1,ivory)
                            wing(7,y+2,1,1,trim)
                            wing(11,y+h,2,1,shale)
                            wing(12,y+h+2,1,2,trim,roof)
                        }
                    }
                }
                // Only a confirmed pair of lamps below lights these braziers.
                // The bowls are fixed. Tick zero parks both flames upright.
                if(lit) {
                    val flame=s*14f+sway*.35f
                    val tip=cap-4.5f+s*sway*.65f
                    wing(11,cap-7,5,2,trim,shale)
                    wing(13,cap-5,2,3,light,shale)
                    detail {
                        wing(11,cap-7,2,1,edge,dark)
                        shape(flame-1.5f,cap-5f,3f,1.5f,light,shale)
                    }
                    fine {
                        wing(12,cap-6,4,1,ivory,trim)
                        shape(flame-3f,cap-6f,6f,5f,faded(light,.05f),faded(light,.18f))
                    }
                    shape(flame-.5f,tip,1f,2.5f,alpha or 0xfffee0,light)
                }
            }
            box(-14,cap,28,3,if(order==2)roof else wall,shale)
            box(-15,cap+3,30,1,ivory,trim)
            box(-3,cap+1,6,6,shale,dark)
            box(-2,cap+2,4,4,if(lit)light else trim,crest)
            detail {
                box(-1,cap+3,2,2,shale,roof)
                box(-2,cap+6,4,1,trim)
            }
            fine { for(i in -2..2)if(i!=0)box(5*i-1,cap+1,2,1,ivory,trim) }
            val mast=when(v){3->15;7->10;else->if(v<4)7 else 4}
            flag(if(v<4)0 else -6,cap+mast)
        }

        // Spring Hollow. Only restoration sets the paddles in motion. The
        // wheel rim, sluice and watercourse share one fixed axle position.
        private fun wheel(v:Int,turning:Boolean) {
            val eaves = 12+(v and 3)
            val axle = 5+(v shr 2)
            box(-12,0,11,eaves,edge,wall)
            box(-12,0,2,eaves,dark)
            box(-3,0,2,eaves,dark)
            timber(Joint.BEAM,-13,eaves-7,13,1,wall)
            window(-8,eaves-5)
            gable(-7,eaves,8,if (v<4) -1 else 1)
            timber(Joint.BEAM,-1,13,15,2,wall,dark)
            box(12,0,2,13,dark)
            box(11,0,1,13,if(turning) braid else roof,roof)
            // Eight stepped felloe segments and a cutout centre.
            for (i in -1..1 step 2) {
                box(axle-3,if(i<0) 0 else 11,6,1,trim)
                box(if(i<0) axle-6 else axle+5,3,1,6,trim)
                box(axle+i*4-1,1,2,2,edge)
                box(axle+i*4-1,9,2,2,edge)
            }
            val a = if (turning) (tick%180)*(.03490658503988659) else 0.0
            var dx = cos(a).toFloat()
            var dy = sin(a).toFloat()
            for (i in 0 until 6) {
                shape(axle-1f+dx*5,5f+dy*5,2f,2f,if(i==0) light else wall)
                detail {
                    for (j in 2..3) shape(axle-.8f+dx*j,5.2f+dy*j,1.6f,1.6f,edge)
                }
                fine {
                    shape(axle-.65f+dx*5,5.35f+dy*5,1.3f,1.3f,trim)
                    shape(axle-.5f+dx*4,5.5f+dy*4,1f,1f,dark)
                    if(turning) {
                        val drop = ((tick+17*i)%54).toFloat()/54f
                        shape(10.75f+(i%2)*.6f,11f-11*drop,.35f,1f,light)
                    }
                }
                val nx = dx*.5f-dy*.8660254f
                dy = dy*.5f+dx*.8660254f
                dx = nx
            }
            box(axle-2,4,4,4,dark)
            box(axle-1,5,2,2,light)
            flag(-7,eaves+8)
        }

        // Lantern Supper. Five courses at every distance. The HZN1 pose
        // sets the sweep, hip and shoulder independently. The lashings
        // stay inside the reed bundles as the higher tiers fade away.
        private fun thatch(y:Int,v:Int) {
            val lean = if (v<4) -1 else 1
            val hip = -5+lean
            val crown = hip+lean
            val skirt = 8-(v and 1)
            val shoulder = 6-((v shr 1) and 1)
            val reed = alpha or mix(trim,roof,.38f)
            box(-14,y,18,1,dark)
            box(-14,y+1,18,2,wall,roof)
            box(hip-skirt,y+3,2*skirt,2,reed,wall)
            box(crown-shoulder,y+5,2*shoulder,2,reed,roof)
            box(crown-3,y+7,6,1,trim,reed)
            detail {
                box(-14,y+1,3,1,edge,wall)
                box(1,y+1,3,1,edge,wall)
                box(hip-skirt,y+4,3,1,trim,reed)
                box(crown+shoulder-3,y+6,3,1,trim,reed)
            }
            fine {
                for (i in -1..1) {
                    shape(hip+4f*i,y+2.5f,.65f,2.5f,wall,dark)
                    shape(-6f+i*5,y+.25f,1.5f,2.25f,reed,roof)
                }
            }
        }

        // A pair of salted fish hung by the tails. Keep the bellies
        // silver so they remain distinct from the refuge lights.
        private fun dryingRack(y:Int) {
            box(-6,y+3,7,5,dark)
            box(-6,y+8,7,1,edge,wall)
            detail {
                val silver = alpha or mix(edge,0xa1cbcb,.58f)
                shape(-6f,y+8f,7f,.45f,trim)
                for (i in 0..1) {
                    val x = -5f+3*i+wind*.22f
                    val head = y+3.5f+.75f*i
                    shape(x,head,2f,y+8-head,silver,edge)
                    fine {
                        shape(x-.4f,y+7.25f,2.8f,.75f,roof,silver)
                        shape(x,head+.5f,.55f,2f,silver,trim)
                        shape(x+1,head+.5f,.6f,.6f,dark)
                    }
                }
            }
        }

        private fun lanterns(v:Int) {
            val deck = 4+(v and 3)
            timber(Joint.BEAM,-14,deck,28,2,edge,dark)
            for (i in -2..2) {
                timber(Joint.POST,i*6-1,-3,2,deck+3,wall,dark)
            }
            fine {
                // Knee braces meet in pairs under the two outer spans.
                for (s in -1..1 step 2) {
                    for (j in 0..2) box(s*(11-j)-1,deck-3+j,2,1,edge,wall)
                    for (j in 0..1) box(s*(7+j)-1,deck-2+j,2,1,trim,edge)
                }
            }
            box(-11,deck+2,13,7,wall,dark)
            window(-9,deck+4)
            dryingRack(deck)
            thatch(deck+9,v)
            box(11,deck+2,1,12,wall)
            box(2,deck+10,11,1,dark)
            lantern(5,deck+10,2)
            lantern(9,deck+10,4)
            flag(-5,deck+17)
        }

        // Auroral Net occupies the last dry column. The instrument deck
        // leaves both lamp sockets and the first two fishing tiles clear.
        private fun net(v:Int,lit:Boolean,west:Boolean) {
            val order=v and 3
            val mast=if(v<4)-4 else -2
            val snow=alpha or mix(roof,0xc5f4ff,.76f)
            val cobalt=alpha or mix(dark,0x215978,.64f)
            val copper=alpha or mix(wall,0xfa9b55,.66f)
            val lens=if(lit)light else trim
            val orbit=if(lit && tick!=0L)sin((tick%300)*(Math.PI/150)).toFloat() else 0f
            for(s in -1..1 step 2) {
                val sea=(s<0)==west
                val tall=sea==(v<4)
                fun plate(x:Int,y:Int,w:Int,h:Int,c:Int,base:Int=c) =
                    box(if(s<0)-x-w else x,y,w,h,c,base)
                // The Auroral shelf extends three tiles below the dry bank.
                timber(Joint.COLLAR,if(s<0)-10-3 else 10,if(sea)-12 else 0,3,if(sea)29 else 17,cobalt,dark)
                plate(10,5,5,3,roof,dark)
                plate(10,7,1,9,copper,roof)
                timber(Joint.BEAM,if(s<0)-7-9 else 7,16,9,2,snow,cobalt)
                detail {
                    plate(11,1,1,4,wall,dark)
                    plate(10,6,5,1,trim,wall)
                    plate(12,10,2,4,roof,dark)
                    plate(11,14,4,2,wall,dark)
                    plate(11,16,3,1,lens,roof)
                }
                fine {
                    plate(10,3,3,1,edge,dark)
                    plate(13,7,1,2,snow,roof)
                    plate(11,9,2,1,copper)
                    plate(12,11,1,2,lens,copper)
                    plate(10,15,6,1,trim,cobalt)
                }
                when(order) {
                    0 -> { // Two unequal lunar mirrors.
                        val r=if(tall)2 else 1
                        plate(7,20,6,r,copper,roof)
                        for(i in 1..2) {
                            plate(8+2*i,20+i*r,6-i,r,snow,cobalt)
                            plate(8+2*i,20+(7-i)*r,6-i,r,snow,cobalt)
                            detail {
                                plate(14-i,20+i*r,1,r,trim,copper)
                                plate(14-i,20+(7-i)*r,1,r,trim,copper)
                            }
                        }
                        plate(13,20+3*r,3,2*r,snow,cobalt)
                        plate(7,20+7*r,6,r,lens,snow)
                        plate(6,20+8*r,3,1,trim)
                        fine {
                            val y=20+4*r
                            plate(14,y-r,1,2*r,roof,trim)
                            plate(10,20+r,2,1,trim)
                            plate(10,19+7*r,2,1,trim)
                            plate(9,20,2,1,snow)
                            plate(8,19+8*r,2,1,snow)
                            shape(s*9f-1.4f,y-.5f+orbit,2.8f,1f,lens)
                            shape(s*9f-.5f,y-1.6f+orbit,1f,3.2f,lens,snow)
                        }
                    }
                    1 -> { // Stepped navigation cloisters with inlaid slits.
                        val hip=if(tall)28 else 23
                        plate(6,20,9,hip-20,roof,dark)
                        plate(8,20,2,hip-20,lens,copper)
                        plate(12,20,2,hip-20,lens,copper)
                        plate(5,hip,11,2,snow,cobalt)
                        plate(7,hip+2,7,3,roof,cobalt)
                        plate(6,hip+5,9,1,snow)
                        plate(8,hip+6,5,2,cobalt,roof)
                        plate(9,hip+8,3,2,snow,copper)
                        detail {
                            plate(6,hip-1,9,1,dark)
                            plate(11,20,1,hip-20,cobalt)
                            plate(9,hip+2,3,2,lens,roof)
                            plate(8,hip+7,5,1,snow,cobalt)
                        }
                        fine {
                            for(i in 0..1) {
                                plate(7+4*i,20,1,hip-20,copper,wall)
                                plate(8+4*i,hip-2,2,1,trim,wall)
                                plate(6+8*i,hip,1,1,lens)
                            }
                            plate(10,hip+2,1,2,dark)
                        }
                    }
                    2 -> { // Brass sighting arms riding on stepped arcs.
                        val r=if(tall)3 else 2
                        val y=20+4*r
                        plate(6,20,2,4*r+2,copper,roof)
                        plate(6,y,11,2,trim,wall)
                        for(i in 0..3)plate(8+i*2,20+i*r,3,r,snow,copper)
                        plate(5,y-1,4,4,cobalt,dark)
                        plate(6,y,2,2,lens,trim)
                        detail { for(i in 0..3)plate(9+i*2,20+i*r,1,r,trim,cobalt) }
                        fine {
                            val angle=.73+orbit*.09f*s
                            val dx=s*cos(angle).toFloat()
                            val dy=sin(angle).toFloat()
                            for(i in 1..6) {
                                val t=i*(if(tall)1.5f else 1.15f)
                                shape(s*7f+dx*t-1,y+.1f-dy*t,2f,1.8f,copper,roof)
                            }
                            plate(15,y+1,2,2,lens,snow)
                        }
                    }
                    else -> { // Glass tide drums with an open gallery.
                        val y=if(tall)30 else 24
                        plate(7,20,7,y-20,roof,dark)
                        plate(9,20,3,y-20,lens,cobalt)
                        plate(5,y,11,2,copper,wall)
                        plate(7,y+2,1,4,dark)
                        plate(13,y+2,1,4,dark)
                        plate(6,y+6,9,1,snow)
                        plate(8,y+7,5,2,cobalt,roof)
                        plate(10,y+9,1,2,lens,trim)
                        detail {
                            plate(6,y-1,9,1,trim,wall)
                            plate(10,20,1,y-20,dark)
                            plate(9,y+3,3,2,lens,roof)
                            plate(9,y+8,3,1,snow)
                        }
                        fine {
                            for(i in 0..1) {
                                plate(8+4*i,20,1,y-20,edge,roof)
                                plate(6+8*i,y,1,1,lens)
                                plate(7+6*i,y+5,1,1,trim)
                            }
                            shape(s*10.5f+orbit-.4f,y+2f,.8f,4f,snow,lens)
                        }
                    }
                }
            }
            box(-14,17,28,3,cobalt,dark)
            box(-15,19,30,1,copper,trim)
            box(mast,17,1,4+order,wall)
            for(s in -1..1 step 2) {
                box(s*4-1,12,2,5,roof,cobalt)
                detail {
                    box(s*4-2,16,4,1,trim,copper)
                    box(s*4-1,11,2,2,lens,roof)
                }
            }
            // The star denotes a working refuge. Rust evaluates the hero's
            // eligibility independently. Reduced motion parks the star.
            if(lit) {
                val y=12.75f+orbit*.64f
                val violet=alpha or mix(roof,0xcb8cff,.82f)
                shape(-2.75f,y-.45f,5.5f,.9f,snow,violet)
                shape(-1.55f,y-1.35f,3.1f,2.7f,violet,roof)
                shape(-.85f,y-2.1f,1.7f,4.2f,snow,violet)
                shape(-.34f,y-3f,.68f,6f,light,snow)
            }
            fine { for(i in -2..3)box(i*4-3,18,2,1,if(i%2==0)lens else snow,roof) }
            flag(mast+1,21+order)
        }

        // Shoreward breakwater. The drowned beacon and its supports remain
        // strictly owned by TRL1, three columns offshore on the seabed.
        private fun wreck(v:Int,lit:Boolean,west:Boolean) {
            // The bank sign fixes the seaward end even when approaching
            // from offshore. Mirror the stonework, never the wind.
            fun cut(l:Int,y:Int,w:Int,h:Int,c:Int,low:Int=c) = box(if(west) -l-w else l,y,w,h,c,low)
            val top = 19+(v and 3)
            val x = if(v<4) -7 else -6
            val copper = alpha or mix(dark,0x46a3a2,if(wet) .47f else .69f)
            val salt = alpha or mix(trim,0xdbe9d4,.48f)
            cut(x-6,-2,13,5,wall,dark)
            when(v and 3) {
                0 -> { // Whitewashed signal bands on a battered drum.
                    cut(x-5,3,11,5,edge,wall)
                    cut(x-4,8,9,5,salt,edge)
                    cut(x-3,13,7,6,roof,wall)
                    cut(x-3,16,7,3,salt,edge)
                    cut(x+2,3,2,10,wall,dark)
                    cut(x+1,13,2,6,faded(dark,.45f))
                }
                1 -> { // Lantern carried on two riveted iron legs.
                    cut(x-5,3,3,12,copper,dark)
                    cut(x+3,3,3,12,copper,dark)
                    cut(x-6,7,13,1,edge,dark)
                    cut(x-6,13,13,2,trim,wall)
                    cut(x-4,15,9,5,wall,dark)
                    cut(x-3,18,7,2,copper,dark)
                }
                2 -> { // Squat floodgate and twin crenellated shoulders.
                    cut(x-5,3,11,10,edge,wall)
                    cut(x-6,11,13,3,copper,dark)
                    cut(x-6,14,2,2,wall)
                    cut(x+5,14,2,2,wall)
                    cut(x-2,14,5,7,salt,edge)
                    cut(x-1,3,3,5,dark)
                }
                else -> { // A sea arch cut through the foundations.
                    cut(x-6,3,4,6,edge,wall)
                    cut(x+3,3,4,6,edge,wall)
                    cut(x-5,9,11,4,trim,wall)
                    cut(x-2,13,5,9,copper,dark)
                    cut(x-4,16,9,2,roof,wall)
                    cut(x-3,20,7,2,copper,dark)
                }
            }
            // Rotating return on the glass only while the beacon is paid
            // and both footings stand. Tick zero parks it in reduced motion.
            timber(Joint.BEAM,if(west) -x-6 else x-5,top,11,2,trim,dark)
            cut(x-3,top+2,7,4,dark)
            cut(x-2,top+2,5,4,if(lit) light else copper,if(lit) copper else dark)
            val gleam = x+if(lit) 1.9f*cos((tick%240)*(Math.PI/120)).toFloat() else -1f
            shape(if(west) -gleam-1f else gleam,top+2f,1f,4f,if(lit) alpha or 0xfffee0 else dark)
            cut(x-4,top+6,9,1,roof)
            cut(x-3,top+7,7,2,trim,roof)
            // The listing mast or high ship's prow points to the sea.
            timber(Joint.BEAM,if(west) -11 else -1,0,12,2,wall,dark)
            cut(6,2,8,2,roof,wall)
            cut(11,4,5,2,edge,dark)
            if(v<4) {
                for(i in 0..3) cut(3+i,2+3*i,2,3,wall,dark)
                cut(4,12,10,1,dark)
                cut(8,9,5,3,roof,wall)
                cut(9,7,2,2,edge,roof)
            } else {
                cut(13,6,2,4,copper,dark)
                cut(12,10,4,2,trim,wall)
                cut(11,8,2,2,copper,dark)
                for(i in 0..3) cut(1+3*i,2+i/2,2,3+2*i-i/2,wall,dark)
            }
            detail {
                cut(x-1,top-4,3,3,dark)
                cut(x,top-3,1,2,if(lit) light else edge)
                cut(x-5,top+1,11,1,salt)
                cut(x-3,top+7,7,1,copper)
                for(i in 0..3) {
                    cut(2+3*i,1+i/2,1,1,trim)
                    cut(x-5+3*i,1,2,1,copper)
                }
                // The bell salvors tied to the yard or the end of the prow.
                val hook=if(v<4)13 else 14
                val lip=if(v<4)8 else 7
                cut(hook,lip,1,4,dark)
                cut(hook,lip,1,2,trim,wall)
                cut(hook-1,lip-1,3,1,salt,trim)
                if(lit) cut(x-4,top,9,8,faded(light,.13f))
            }
            fine {
                for(s in -1..1 step 2) {
                    cut(x+s*5,top+2,1,2,wall)
                    cut(x+s*4-1,top+4,3,1,edge)
                    cut(x+s*3,top+2,1,4,trim,dark)
                    cut(x+s*4,3,1,4,trim,edge)
                }
                for(i in 0..3) {
                    cut(x-5+3*i,2,2,1,edge)
                    cut(1+3*i,1+i/2,1,1,dark)
                    if(v<4) cut(3+i,4+3*i,1,1,trim)
                    else cut(1+3*i,4+2*i,2,1,edge)
                }
                cut(11,5,5,1,salt,edge)
                if(lit) cut(x-8,top+2,17,4,faded(light,.09f))
            }
            // Fly from the eastern cap rail. On a compact screen the
            // lowered cloth then clears the whole working Fresnel lens.
            flag((if(west) -x else x+1)+3,top+9)
        }

        // The low vane's banner rises nearly eight tiles. Keep that entire
        // throat clear for TRL1, including the sky bell's orbiting light.
        private fun bells(v:Int,braced:Boolean) {
            val order = v and 3
            val westFlag = v<4
            val ice = alpha or mix(roof,0xc5e5ff,.62f)
            val brass = alpha or mix(trim,roof,.25f)
            val dial = if(braced) light else brass
            for (s in -1..1 step 2) {
                // The choir side rises opposite the pennant. None of the
                // four orders moves the two inner piers or the flagstaff.
                val high = (s<0)!=westFlag
                fun wing(r:Int,y:Int,w:Int,h:Int,c:Int,base:Int=c) =
                    box(if(s<0)-r-w else r,y,w,h,c,base)
                timber(Joint.COLLAR,if(s<0)-8-3 else 8,-3,3,36,roof,dark)
                wing(8,-2,6,6,wall,dark)
                wing(8,4,5,2,brass,roof)
                when(order) {
                    0 -> { // Curved horns, with a high outward tip.
                        wing(10,18,2,10,wall,roof)
                        wing(8,26,6,2,trim,roof)
                        wing(12,28,2,if(high)10 else 3,ice,roof)
                    }
                    1 -> { // Tiered snow eaves.
                        wing(8,13,6,3,ice,roof)
                        wing(8,22,5,3,ice,roof)
                        wing(8,31,if(high)6 else 4,if(high)5 else 3,ice,roof)
                    }
                    2 -> { // An open lancet in each flying buttress.
                        val sill=if(high)12 else 8
                        val arch=if(high)34 else 25
                        wing(8,6,6,sill-6,roof,wall)
                        wing(13,sill,1,arch-sill,brass,wall)
                        wing(8,arch,6,3,ice,roof)
                    }
                    else -> { // Paired domes over the star library.
                        val dome=if(high)33 else 25
                        wing(10,6,3,dome-6,wall,dark)
                        wing(8,dome,6,3,roof,wall)
                        wing(9,dome+3,4,2,ice,roof)
                    }
                }
                wing(9,7,1,if(braced)21 else 5,dial,wall)
                detail {
                    wing(8,0,1,4,edge,wall)
                    wing(8,5,5,1,ice)
                    wing(8,27,3,2,brass,wall)
                    wing(9,28,1,3,ice)
                    wing(8,11,3,1,dial)
                }
                fine {
                    for (i in 0..2) {
                        when(order) {
                            0 -> { // Graduated pipes below the horns.
                                val foot=13+i*3
                                wing(8+i,foot,1,26-foot,if(i==1)dark else brass,roof)
                                wing(8+i,foot,1,1,dial)
                                wing(8+i,foot+1,1,1,dark)
                            }
                            2 -> { // Weights on chains in the open lancet.
                                val length=5+3*i
                                val y=(if(high)34 else 25)-length
                                val x=if(s<0)-11.75f-i*.5f else 11.25f+i*.5f
                                shape(x,y.toFloat(),.4f,length.toFloat(),wall,brass)
                                shape(x-.3f,y-1.6f,1f,1.6f,roof,wall)
                                shape(x-.3f,y-1.6f,1f,.55f,dial)
                            }
                            else -> {
                                val y=if(order==1)9+i*9 else 10+i*5
                                val w=if(order==1)3 else 5
                                wing(8,y,w,3,dark,wall)
                                wing(9,y,w-2,2,if(braced)light else brass,roof)
                                wing(8,y-1,w,1,ice,roof)
                            }
                        }
                    }
                }
            }
            // Brass armillary rail. With the vane braced, the star leaves
            // its seat and tracks a shallow ellipse. The west pennant
            // streams inward, so mount its rail three units to the east.
            val hub = if(westFlag)3 else 0
            val phase = if(braced && tick!=0L)(tick%240)*(Math.PI/120) else 0.0
            val x = hub+if(braced)2.25f*cos(phase).toFloat() else 0f
            val y = if(braced)36f+sin(phase).toFloat() else 34.5f
            timber(Joint.BEAM,-11,32,22,2,roof,dark)
            box(-8,33,16,1,trim,wall)
            box(hub-3,34,6,1,brass,roof)
            box(hub-1,34,2,3,ice,wall)
            detail { box(hub-4,36,8,1,brass,roof) }
            fine {
                for(s in -1..1 step 2) {
                    box(hub+s*3-1,34,2,1,ice)
                    box(hub+if(s<0)-4 else 3,35,1,3,brass)
                    box(hub+s*2-1,37,2,1,trim)
                    box(hub+if(s<0)-3 else 0,38,3,1,ice)
                    box(hub+s*2-1,35,2,1,roof)
                }
            }
            shape(x-1.75f,y-.6f,3.5f,1.2f,dial,trim)
            shape(x-.55f,y-1.5f,1.1f,3f,if(braced)light else ice)
            flag(if(westFlag) -9 else 10,31+order)
        }

        // First Light. The east bent stands over the stone pier at +1.2
        // tiles. Leave the sounding light and the travelling bucket clear.
        private fun crane(v:Int,working:Boolean) {
            val y = 21+(v and 3)
            val iron = color(0x484668,0x55536a,if(wet).4f else .9f)
            val steel = color(0x9298b6,0xc1b4a1,if(wet).28f else .72f)
            timber(Joint.POST,-13,0,3,y,wall,dark)
            timber(Joint.POST,-8,0,2,y,wall,dark)
            timber(Joint.BEAM,-14,3,9,3,roof,dark)
            timber(Joint.COLLAR,3.5f,0f,2f,y.toFloat(),iron,dark)
            shape(3.75f,0f,.75f,y.toFloat(),edge,wall)
            for (h in 0..1) {
                val at=if(h==0) 0f else y-1.5f
                shape(3f,at,2.75f,1.5f,dark,iron)
                detail { shape(3f,at+1f,2.75f,.5f,steel) }
                fine { shape(4f,at+.25f,.5f,.5f,trim) }
            }
            timber(Joint.BEAM,-14,y,26,2,trim,wall)
            fine { shape(-14f,y.toFloat(),26f,.5f,iron,dark) }
            timber(Joint.PAIL,-12,y+2,6,3,roof)
            box(-13,y+4,8,1,trim,roof)
            // Pitch the timber to meet the same knee on every roof. The
            // fixed collar spans from TRL1's stone crest (+3.98 tiles) to
            // the east post, above the halo and inside the bucket's rim.
            for (i in 0..7) {
                val x=-10.75f+i*2f
                val foot=y-2f-i*(y-17)/7f
                timber(Joint.PLATE,x,foot,2.25f,2f,wall,dark)
                if(i%2==0)detail { shape(x,foot+.5f,.75f,1.5f,iron) }
                fine { shape(x,foot+1.5f,2f,.5f,edge) }
            }
            shape(0f,14.5f,5.75f,1.5f,dark,iron)
            detail { shape(0f,15.5f,5.75f,.5f,steel) }
            fine {
                shape(1f,14.75f,.5f,.5f,trim)
                shape(4f,14.75f,.5f,.5f,trim)
            }
            for (i in 0..4) {
                detail { box(-12,i*4+1,5,1,edge) }
                fine {
                    box(-12,i*4+1,1,2,trim)
                    box(-8+i*3,y,2,1,dark)
                }
            }
            timber(Joint.PLATE,8,y-1,3,4,dark)
            box(7,y,5,2,iron,dark)
            box(9,y,1,1,light)
            // A green cradle rides the cable only while both weights stand.
            val rise=if(working) 3f+2f*cos((tick%360)*(Math.PI/180)).toFloat() else 0f
            timber(Joint.CHAIN,9.25f,12f+rise,.5f,y-12f-rise,dark)
            shape(7.5f,12f+rise,4f,.75f,iron)
            shape(7.5f,11f+rise,.75f,1f,dark)
            shape(10.75f,11f+rise,.75f,1f,dark)
            timber(Joint.PAIL,7f,6f+rise,5f,4f,edge,dark)
            timber(Joint.BEAM,6f,10f+rise,7f,1f,if(working)light else trim)
            detail {
                shape(7f,6f+rise,5f,.75f,iron)
                shape(7.5f,6.75f+rise,.75f,3.25f,iron,dark)
                shape(10.75f,6.75f+rise,.75f,3.25f,iron,dark)
                lantern(-4,y,1)
            }
            fine {
                shape(9f,12f+rise,1f,1f,trim)
                box(8,y+2,3,1,steel,iron)
                shape(7f,y+1.5f,5f,.5f,steel)
                shape(8.5f,y-.5f,2f,.5f,trim)
                shape(9f,8f+rise,1f,1f,light)
                shape(7f,6f+rise,5f,.25f,steel)
            }
            flag(if(v<4) -10 else -6,y+5)
        }

        // Rust owns the ward. Connect its two paid lamp centres in physical
        // space, never in the compressed skyline. The terrain pass draws the
        // actual Lumen blocks over the ends. Even at BASE, a linked Supper
        // and Road use at most 32 + 40 quads, leaving 16 for this light.
        private fun prismway(a:HorizonMark,b:HorizonMark,mx:Float,my:Float,cx:Double,cy:Double,u:Float) {
            if(a.y!=b.y || b.x.toLong()-a.x!=10L)return
            val left=mx+(a.x+.5+2*a.socket-cx).toFloat()*u
            val right=mx+(b.x+.5+2*b.socket-cx).toFloat()*u
            val y=my+(a.y-3.5-cy).toFloat()*u
            if(left>=2*mx || right<=0f || y+.47f*u<=0f || y-.47f*u>=2*my)return
            val glow=0x775dffe0
            val tip=0xffe6ffed.toInt()
            batch.gradient(left,y-.46f*u,right,y,glow and 0xffffff,glow)
            batch.gradient(left,y,right,y+.46f*u,glow,glow and 0xffffff)
            batch.rect(left,y-.10f*u,right,y+.10f*u,0xd1263759.toInt())
            batch.gradient(left,y-.05f*u,right,y+.05f*u,tip,0xff55eacf.toInt())
            // Four suspended prisms breathe in sequence. Constant positions
            // and a smooth closed cycle make pauses and camera pans independent.
            val phase=(tick%240)*(Math.PI/120)
            val p=if(tick==0L)0f else .5f*cos(phase).toFloat()
            val q=if(tick==0L)0f else .5f*sin(phase).toFloat()
            for(i in 0..3) {
                val x=left+(right-left)*(.125f+.25f*i)
                val shine=.5f+when(i){0->p;1->q;2->-p;else->-q}
                val r=(.19f+.14f*shine)*u
                batch.gradient(x-.065f*u,y-r,x+.065f*u,y+r,0xffffe094.toInt(),tip)
                batch.rect(x-.15f*u,y-.13f*u,x+.15f*u,y+.13f*u,0xff215065.toInt())
                batch.rect(x-.08f*u,y-.09f*u,x+.08f*u,y+.09f*u,
                    0xff000000.toInt() or mix(0x8bffdc,0xffef98,shine))
            }
        }

        // Three freely suspended glass chimes occupy the centre. Leave
        // both sockets open at x=±8, 12..16 units above the road.
        private fun viaduct(v:Int) {
            val side=if(v<4)-1 else 1
            val order=v and 3
            val face=alpha or mix(roof,0x79f9f5,.58f)
            val shade=alpha or mix(dark,0x45478e,.66f)
            val gilt=alpha or mix(trim,light,.39f)
            val violet=alpha or mix(roof,0xd289ef,.55f)
            for(s in -1..1 step 2) {
                fun pane(x:Int,y:Int,w:Int,h:Int,c:Int,base:Int=c) =
                    box(if(s<0)-x-w else x,y,w,h,c,base)
                val high=s==side
                val top=23+order+if(high)7 else 0
                timber(Joint.COLLAR,if(s<0)-10-3 else 10,0,3,18,shade,dark)
                pane(9,0,5,4,roof,dark)
                pane(4,0,2,9,shade,dark)
                timber(Joint.BEAM,if(s<0)-3-11 else 3,8,11,2,face,shade)
                pane(10,4,1,14,face,roof)
                when(order) {
                    0 -> { // Horns swept outwards from a sunken ridge.
                        pane(5,20,9,2,roof,shade)
                        pane(7,21,4,top-21,face,roof)
                        pane(12,22,2,top-20,violet,shade)
                        pane(14,top,2,5,face,roof)
                        pane(15,top+4,1,2,light,trim)
                    }
                    1 -> { // Tapering shard, with a gold clasp around its foot.
                        pane(4,20,11,2,shade,dark)
                        pane(6,22,7,top-21,violet,shade)
                        pane(7,top,4,3,face,roof)
                        pane(8,top+3,2,3,light,face)
                        pane(5,22,9,1,gilt,roof)
                    }
                    2 -> { // An array of tuned glass pipes.
                        for(i in 0..4) {
                            val h=top-20+if(i%2==0)4-i else -2
                            pane(4+2*i,20,2,h,if(i%2==0)face else violet,shade)
                        }
                    }
                    else -> { // Gilded belfry with fluted shoulders.
                        pane(5,20,9,2,shade,roof)
                        pane(4,22,3,top-22,face,shade)
                        pane(12,22,3,top-22,face,shade)
                        pane(5,top,9,2,violet,shade)
                        pane(7,top+2,5,2,gilt,face)
                    }
                }
                detail {
                    pane(4,6,3,2,roof,shade)
                    pane(10,6,3,2,roof,shade)
                    pane(4,9,9,1,gilt,roof)
                    pane(11,11,1,6,dark)
                    pane(9,16,5,2,roof,shade)
                    pane(9,3,5,1,gilt,shade)
                    pane(7,20,5,1,face,shade)
                    pane(7,top-1,if(order==3)1 else 3,1,gilt,roof)
                    if(order==3)pane(11,top-1,1,1,gilt,roof)
                }
                fine {
                    pane(4,0,2,1,trim,roof)
                    pane(5,2,1,4,roof,dark)
                    pane(10,1,3,2,shade,dark)
                    pane(11,12,1,1,light)
                    pane(11,15,1,1,light)
                    pane(10,17,3,1,gilt,roof)
                    when(order) {
                        0 -> {
                            pane(13,22,1,top-20,gilt,shade)
                            pane(14,top+1,1,3,light,face)
                            pane(8,21,1,top-21,shade,roof)
                            pane(9,top-2,1,2,light,face)
                            pane(12,top,3,1,gilt,roof)
                        }
                        1 -> {
                            pane(8,23,1,top-20,light,roof)
                            pane(10,23,1,top-21,shade,roof)
                            pane(6,21,7,1,face,roof)
                            pane(12,23,1,top-22,face,roof)
                            pane(8,top+3,1,2,gilt,shade)
                        }
                        2 -> {
                            for(i in 0..2)pane(4+4*i,top+3-2*i,2,1,gilt,roof)
                            pane(4,20,1,top-17,face,shade)
                            pane(8,20,1,top-19,face,shade)
                        }
                        else -> {
                            pane(5,22,1,top-22,violet,shade)
                            pane(13,22,1,top-22,violet,shade)
                            pane(9,top-2,1,2,dark,gilt)
                            pane(8,top-4,3,2,light,violet)
                            pane(9,top-5,1,1,gilt)
                        }
                    }
                }
            }
            box(-13,18,26,2,roof,dark)
            box(-14,19,28,1,gilt,face)
            for(i in -1..1) {
                val shift=wind*(.38f+.08f*i)
                val x=4*i+shift
                val y=if(i==0)10f else 12f+(order and 1)
                shape(x-.31f,y+2,.62f,16-y,dark,gilt)
                shape(x-1,y,2f,3f,if(i==0)light else face,shade)
                detail {
                    shape(x-.45f,y-1,.9f,2f,light,roof)
                    shape(i*4-1f,17.5f,2f,1f,trim,shade)
                }
                fine {
                    shape(x-.7f,y+1,.45f,2f,braid)
                    shape(x-1.2f,y+2.7f,2.4f,.45f,dark)
                }
            }
            flag(-side*8+1,23+order)
        }
    }
}
