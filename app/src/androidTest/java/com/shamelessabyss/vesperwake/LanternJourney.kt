// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Walk from a bare landing to a visible sign, then restore the bank with
 * the proceeds of the first catch. Only the player-facing JNI is used. */
internal object LanternJourney {
    fun verify(runner:Instrumentation):String {
        var rt=EidolithNativeRuntime()
        try {
            check(rt.start())
            val id=0x2323232323232323L
            var sid=rt.worldDecode(checkNotNull(rt.forgeCreate(29,UUID(id,id),0,1,null,IntArray(24))))
            check(sid>0)
            val pose=DoubleArray(3)
            val meta=LongArray(4)
            fun stock():IntArray=IntArray(6).also { check(rt.worldReadSnapshot(pose,it,meta)==0) }
            fun step(axis:Double=0.0,jump:Boolean=false) {
                check(rt.worldStepTick(axis,jump,pose,meta)>=0)
            }
            fun ground()=meta[2] and 1L!=0L
            fun page(n:Int)=IntArray(28).also { check(rt.waterRoad(sid,n,0,RootsPanel.QUERY,it)==0) }
            fun use(report:IntArray,verb:Int) {
                check(rt.waterRoad(sid,report[1],verb,0,IntArray(28))==1)
                check(rt.waterRoad(sid,report[1],verb,0,IntArray(28))==0)
            }
            check(stock().all { it==0 })
            repeat(30){step()}
            var sign:IntArray?=null
            var first=0
            while(meta[0]<3750L) {
                val d=sign?.let { it[10]+.5-pose[0] } ?: -1000.0
                if(abs(d)<.01 && ground())break
                step((d/.11).coerceIn(-1.0,1.0),abs(d)>1.25 && ground())
                if(sign==null) {
                    val report=page(HorizonWindow.PAGE)
                    if(report[1] and 8!=0) {
                        sign=report
                        first=floor(pose[0]).toInt()
                    }
                }
            }
            val bank=checkNotNull(sign)
            val x=bank[10]
            val y=bank[11]
            val arrival=meta[0]
            check(first==-160 && x==-288 && y==6 && ground())
            check(abs(pose[0]-x-.5)<.01 && (pose[1]+.72).roundToInt()==y)
            val site=page(HorizonWindow.PAGE)
            check(site[23] and 8!=0 && site[24] and 8!=0 && site[2] and 8==0)
            val socket=x+if(site[22] and 8!=0)2 else -2
            for(i in 1..2) {
                step()
                check(rt.worldWorkMine(sid,meta[0],x-i,y)==3)
            }
            check(stock().contentEquals(intArrayOf(0,2,0,0,0,0)))
            fun reel(restored:Boolean):Int {
                val offer=page(3)
                check((offer[27] and (1 shl 25)!=0)==restored)
                use(offer,169)
                var ticks=0
                var line=page(3)
                while(line[27] and 1024==0) {
                    check(line[27] and 512!=0 && ticks<120)
                    check((line[27] and (1 shl 25)!=0)==restored)
                    step()
                    ticks++
                    line=page(3)
                }
                use(line,170)
                return ticks
            }
            val earned=checkNotNull(rt.worldEncode())
            val tide=TidehandJourney.verify(runner,earned)
            val saltwind=freshCatch(runner,earned,first)
            check(earned.contentEquals(rt.worldEncode()))
            val dark=reel(false)
            check(dark==60 && stock().contentEquals(intArrayOf(0,1,0,0,1,0)))
            check(rt.worldPlace(sid,meta[0],socket,y-4,4)==0)
            check(stock()[4]==0)
            val saved=checkNotNull(rt.worldEncode())
            runner.runOnMainSync { rt.close() }
            rt=EidolithNativeRuntime()
            check(rt.start())
            sid=rt.worldDecode(saved)
            check(sid>0 && saved.contentEquals(rt.worldEncode()))
            check(stock().contentEquals(intArrayOf(0,1,0,0,0,0)))
            check(page(HorizonWindow.PAGE)[2] and 8!=0)
            val lit=reel(true)
            check(lit==30 && stock().contentEquals(intArrayOf(0,0,0,0,1,0)))
            return "LANTERN_JNI_PASS seed=29 seen=$first x=$x arrival=$arrival dark=$dark lit=$lit lumen=1,0,1 cold=1\n$tide\n$saltwind"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }

    // Spend the same two pieces of mined moss on a separate route. Leave the
    // live Lantern journey at the bank, still able to reel both lights.
    private fun freshCatch(runner:Instrumentation,earned:ByteArray,signColumn:Int):String {
        var rt=EidolithNativeRuntime()
        var sid=0L
        val pose=DoubleArray(3)
        val meta=LongArray(4)
        val stock=IntArray(6)
        val reply=IntArray(28)
        fun open(bytes:ByteArray) {
            check(rt.start())
            sid=rt.worldDecode(bytes)
            check(sid>0 && bytes.contentEquals(rt.worldEncode()))
        }
        fun reopen() {
            val bytes=checkNotNull(rt.worldEncode())
            runner.runOnMainSync { rt.close() }
            rt=EidolithNativeRuntime()
            open(bytes)
        }
        fun step(axis:Double=0.0,jump:Boolean=false):Boolean {
            val flags=rt.worldStepTick(axis,jump,pose,meta)
            check(flags>=0)
            return flags and 1!=0
        }
        fun page(n:Int=3)=IntArray(28).also { check(rt.waterRoad(sid,n,0,RootsPanel.QUERY,it)==0) }
        fun ledger(moss:Int,coins:Long,lamps:Int=0) {
            check(rt.worldReadSnapshot(pose,stock,meta)==0)
            check(stock.contentEquals(intArrayOf(0,moss,0,0,lamps,0)))
            val book=checkNotNull(MarketBook.read(page(),page(113)))
            check(book.balance==coins && book.timber==0 && page(1)[9]==0)
        }
        fun action(p:IntArray,verb:Int)=rt.waterRoad(sid,p[1],verb,0,reply)
        fun accept(p:IntArray,verb:Int,label:String,price:Long) {
            val quote=page(113)
            val book=checkNotNull(MarketBook.read(p,quote))
            val order=checkNotNull(book.order(verb)) { "Missing Market offer $verb in ${p.slice(3..6)}" }
            check(order.matches(p,quote) && order.revision==p[1] && book.price(verb)==price)
            val panel=RootsPanel(3,p,IntArray(0),IntArray(0))
            val side=(6..9).single { panel.verb(it)==verb }
            check(panel.enabled(side) && panel.label(side)==label)
            if(verb==173) {
                check(p[3]==170 && p[4]==173 && 173 in book.entries(MarketShelf.SELL))
                check(book.title(173)=="Fresh catch  ·  1 fish" && book.stock(173)=="Moss "+stock[1])
                check(book.description(173)=="Spend one moss to sell the catch fresh. No timber needed.")
            }
            check(action(p,verb)==1 && action(p,verb)==0)
            check(!order.matches(page(),page(113)))
        }
        try {
            open(earned)
            step()
            ledger(2,0)
            for(n in 1..2) {
                accept(page(),169,"Cast line",0)
                val start=meta[0]
                repeat(60) {
                    val line=page()
                    check(line[27] and 512!=0 && line[27] and 1024==0 && (3..6).none { i->line[i]==173 })
                    if(it==59)check(action(line,173)==0)
                    step()
                }
                val bite=page()
                check(meta[0]==start+60 && bite[27] and 1024!=0 && bite[27] and (3 shl 17)==0)
                val paid=25L*n
                accept(bite,173,"Fresh +25C = $paid",25)
                check(action(bite,170)==0 && 173 !in page().slice(3..6))
                ledger(2-n,paid)
            }
            reopen()
            ledger(0,50)
            // Follow the actual stall quote back to dry footing. The bank
            // pays for fish but cannot sell a lamp from across the map.
            val market=page()
            check(164 !in market.slice(3..6) && action(market,164)==0)
            var grounded=step()
            val start=meta[0]
            // Land on the west lip at the original sign before taking the
            // running jump over the two-column shaft on the way home.
            for(target in listOf(signColumn+.5,market[19]+.5)) {
                while(true) {
                    val d=target-pose[0]
                    if(abs(d)<.01 && grounded)break
                    check(meta[0]-start<4000) { "Stall ${market[19]},${market[20]} unreachable at ${pose.contentToString()}" }
                    grounded=step((d/.11).coerceIn(-1.0,1.0),abs(d)>1.25 && grounded)
                }
            }
            val stall=page()
            check(stall[27] and 1!=0)
            accept(stall,164,"Lamp -40C = 10",-40)
            ledger(0,10,1)
            reopen()
            ledger(0,10,1)
            return "SALTWIND_JNI_PASS seed=29 bank=-288,6 moss=2,1,0 timber=0 axe=0 copper=0,25,50,10 lamp=1 cold=2"
        } finally {
            runner.runOnMainSync { rt.close() }
        }
    }
}
