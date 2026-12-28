// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.TextView
import com.shamelessabyss.vesperwake.core.*

/** Widget and transaction checks, detached from the active world and its saves. */
internal object OreChecks {
    fun verify(context:Context) {
        val rock=Tile.STONE.ordinal
        val cells=intArrayOf(0,rock,0,rock,rock,rock)
        fun lights(i:Int)=PrismaVisibilityMask(BooleanArray(6){it==i})
        check(!MineFace.exposed(cells,3,3,lights(2))) // row wrap
        check(!MineFace.exposed(cells,3,3,lights(4))) // lit rock is not exposed air
        check(MineFace.exposed(cells,3,3,lights(0)))
        val river=IntArray(28).apply {
            this[0]=RootsPanel.QUERY
            this[9]=1
            this[10]=1 shl 21
            this[16]=22
            this[21]=-17
        }
        fun face(x:Int=-17,y:Int=22,lit:Boolean=true,tag:Int=(19 shl 3) or rock)=
            MineFace.caption(Tile.STONE,tag.toByte().toInt() and 255,lit,0,x,y,river)
        check(face()=="Flint + Stone  /  Hold Use" && face(lit=false)==null)
        check(face(-18)=="Basalt  /  Yields Stone" && face(y=23)==face(-18))
        river[10]=1 shl 22
        check(face()?.startsWith("Basalt")==true && face(y=23)?.startsWith("Flint")==true)
        river[0]=0
        check(face(y=23)?.contains("Flint")==false)
        check(face(tag=(31 shl 3) or rock)=="Stone  /  Hold Use") // host alone cannot identify ore
        check(face(tag=(19 shl 3) or Tile.MOSS.ordinal)=="Stone  /  Hold Use")
        check(MineFace.caption(Tile.LUMEN,4,true,OreVisibility.HIDDEN,0,0,null)==null)
        check(MineFace.caption(Tile.LUMEN,4,true,OreVisibility.INSTALLED,0,0,null)?.startsWith("Placed")==true)
        check(MineFace.caption(Tile.BEDROCK,0,true,0,0,0,null)==null)
        check(MineralStock.read(intArrayOf(3,0,0,0),0)==null && MineralStock.read(IntArray(3),0)==null)
        check(MineralStock.read(intArrayOf(1,0,-1,0),0)==null && MineralStock.read(IntArray(4),8193)==null)

        checkMineralReceipts()
        verifyWorkshop(context)
    }

    fun checkMineralReceipts() {
        fun hit(before:IntArray,after:IntArray,result:MineResult=MineResult.MINED,fast:Boolean=false,
                stone:Int=1,gain:Int=1,assisted:Boolean=false,mossGain:Int=0):SeamNote? {
            val rt=Responses(fast,stone,assisted)
            val world=Sandbox(7).apply { nativeContinental=true;nativeAuthority=rt;syncFromNativeSnapshot() }
            var reads=0
            val feedback=MineralFeedback { out ->
                (if(result==MineResult.MINED && reads==0)before else after).copyInto(out)
                reads++
                true
            }
            fun work():MineResult {
                world.syncFromNativeSnapshot()
                val response=feedback.work(world,Tile.STONE,0,0,7,11)
                rt.tick++
                return response
            }
            if(result==MineResult.MINED) {
                val step=if(assisted)2 else 1
                repeat((if(fast)6 else 14)/step) {
                    check(work()==MineResult.WORKING && feedback.note==null)
                    check(world.miningProgress==(it+1)*step)
                }
                check(reads==0)
                rt.stone+=gain
            }
            rt.response=result
            // Publish the new inventory only in the post-commit snapshot.
            rt.mossGain=mossGain
            rt.gain=if(result==MineResult.MINED)gain else 0
            check(work()==result)
            if(result!=MineResult.MINED) repeat(8){ check(work()==result) }
            check(reads==if(result==MineResult.MINED)2 else if(result==MineResult.VEIN_LIMIT ||
                (result==MineResult.STOCK_LIMIT && stone==8192))0 else 1)
            val note=feedback.note
            feedback.expire(rt.tick,7,12)
            check(feedback.note==null)
            return note
        }

        val knife=intArrayOf(0,2,0,0)
        val flint=checkNotNull(hit(intArrayOf(0,1,0,0),knife))
        check(flint.visual.startsWith("Flint +1 · Stone +1") && flint.spoken.contains("Flint Knife"))
        check(flint.ore==MinedOre.FLINT && flint.guide==SeamGuide(MineralTool.KNIFE,0,0,true))
        // The third flint is still a pickup, never a second recipe unlock.
        val reef=checkNotNull(hit(intArrayOf(1,0,2,0),intArrayOf(1,0,3,0),mossGain=1))
        check(reef.visual=="Copper +1 · Stone +1 · Moss +1" && reef.spoken.contains("Glassreef"))
        check(reef.guide==SeamGuide(MineralTool.PICK,0,0,true) && reef.spoken.contains("Copper Pick"))
        check(hit(knife,knife,mossGain=1)==null)
        check(hit(knife,intArrayOf(0,3,0,0),mossGain=2)?.visual?.contains("Moss")==false)
        val extra=checkNotNull(hit(knife,intArrayOf(0,3,0,0)))
        check(extra.ore==MinedOre.FLINT && extra.guide==null)
        // Having enough copper can make the very next ordinary stone matter.
        val finalStone=hit(intArrayOf(1,0,3,0),intArrayOf(1,1,3,0))
        check(finalStone?.guide==SeamGuide(MineralTool.PICK,0,0,true))
        check(flint.current(109,7,11) && !flint.current(110,7,11) && !flint.current(14,8,11))
        check(hit(intArrayOf(1,0,2,0),intArrayOf(1,0,3,0),fast=true)?.visual?.contains("Copper Pick ready")==true)
        check(hit(intArrayOf(2,0,0,7),intArrayOf(2,0,0,8))?.spoken?.contains("8 Iron")==true)
        check(hit(knife,knife)==null && hit(knife,intArrayOf(0,3,0,1))==null)
        check(hit(knife,intArrayOf(1,3,0,0))==null && hit(knife,intArrayOf(0,3,0,0),gain=0)==null)
        val copperPick=intArrayOf(2,0,0,1)
        val twin=intArrayOf(2,0,0,3)
        for(fast in listOf(false,true))for(assisted in listOf(false,true)) {
            val pair=checkNotNull(hit(copperPick,twin,fast=fast,assisted=assisted))
            check(pair.ore==MinedOre.IRON && pair.amount==2 && pair.guide==null)
            check(pair.visual=="Iron +2 · Stone +1 / 3 iron held" && pair.spoken.contains("two iron"))
            val now=(if(fast)6L else 14L)/(if(assisted)2 else 1)
            check(pair.pairedAge(now,7,11)==0 && pair.pairedAge(now+29,7,11)==29)
            check(pair.pairedAge(now+30,7,11)== -1 && pair.pairedAge(now-1,7,11)== -1)
            check(pair.pairedAge(now,8,11)== -1 && pair.pairedAge(now,7,12)== -1)
        }
        check(hit(copperPick,twin,gain=0)==null && hit(copperPick,twin,mossGain=1)==null)
        check(hit(copperPick,intArrayOf(2,1,0,3))==null)
        check(hit(copperPick,intArrayOf(2,0,0,4))==null)
        check(hit(intArrayOf(1,0,0,1),intArrayOf(1,0,0,3))==null)
        check(hit(intArrayOf(2,0,0,8190),intArrayOf(2,0,0,8192))?.amount==2)
        val weak=MineResult.INSUFFICIENT_TOOL
        val unknown=checkNotNull(hit(knife,IntArray(4),weak,stone=0))
        check(unknown.ore==null && unknown.guide==SeamGuide(MineralTool.KNIFE,0,0,false))
        check(unknown.visual.startsWith("Metal") && !unknown.visual.contains("Iron"))
        check(unknown.spoken.contains("Missing 2 flint + 1 stone"))
        val iron=checkNotNull(hit(knife,intArrayOf(1,0,2,0),weak))
        check(iron.ore==null && iron.guide==SeamGuide(MineralTool.PICK,0,0,false))
        check(iron.visual.startsWith("Iron") && iron.visual.contains("1 copper + 1 stone"))
        check(hit(knife,intArrayOf(1,0,8192,0),MineResult.STOCK_LIMIT)?.visual?.startsWith("Copper stack")==true)
        check(hit(knife,knife,MineResult.STOCK_LIMIT,stone=8192)==null)
        check(MineResult.entries.take(8).map { it.name } == listOf("REJECTED","ALREADY_WORKED","WORKING",
            "MINED","EDIT_LIMIT","STOCK_LIMIT","INSUFFICIENT_TOOL","VEIN_LIMIT"))
        val limit = checkNotNull(hit(knife,knife,MineResult.VEIN_LIMIT))
        check(limit.ore == null && limit.guide == null && limit.visual == MineralFeedback.VEIN_LIMIT_HINT)
        check(limit.spoken.contains("plain stone") && limit.spoken.contains("build"))
        val focus = checkNotNull(MiningRefusalFocus.update(null,limit.result,limit.visual,7,11,.4,.5,1.0))
        check(focus.hint(7,11,.4,.5,1.0) == limit.visual && focus.hint(7,12,.4,.5,1.0) == null)

        for(fast in listOf(true,false)) {
            val seam=hit(intArrayOf(1,0,2,0),intArrayOf(1,0,3,0),fast=fast,assisted=true)
            check(seam?.ore==MinedOre.COPPER && seam.guide?.ready==true)
        }
    }

    private fun verifyWorkshop(context:Context) {
        val knife=intArrayOf(0,2,0,0)
        val requests=mutableListOf<Int>()
        val stock=BackpackCatalog.fromStock(2,0,1,0,false)
        val body=workshopContent(context,stock,minerals=MineralStock.read(knife,1),
            onMineral={ requests.add(it) }) { _,_->error("Unrelated recipe") }
        val list=ArrayList<View>()
        fun walk(v:View) {
            list.add(v)
            if(v is ViewGroup)for(i in 0 until v.childCount)walk(v.getChildAt(i))
        }
        walk(body)
        fun button(prefix:String)=list.filterIsInstance<Button>().single { it.text.startsWith(prefix) }
        val filter=list.filterIsInstance<CheckBox>().single()
        val craft=button("Craft Flint Knife")
        val pick=button("Craft Copper Pick")
        check(filter.text.endsWith("(2 of 5)") && craft.isEnabled && !pick.isEnabled)
        val width=(context.resources.displayMetrics.density*268).toInt()
        fun spec(size:Int)=View.MeasureSpec.makeMeasureSpec(size,View.MeasureSpec.EXACTLY)
        body.measure(spec(width),spec(width/2))
        body.layout(0,0,width,width/2)
        check(button("Mineral tools").performClick() && body.scrollY>0)
        check(list.filterIsInstance<TextView>().any { it.text.contains("Missing 3 copper + 1 stone") })
        filter.performClick()
        check(filter.isChecked && (pick.parent as View).visibility==View.GONE &&
            (craft.parent as View).visibility==View.VISIBLE)
        filter.performClick()
        check(!filter.isChecked && (pick.parent as View).visibility==View.VISIBLE && requests.isEmpty())
        check(craft.performClick() && requests==listOf(2))

        // A lit iron cache routes to the missing tool in this same scroll.
        // Opening or returning to a recipe must never enqueue a transaction.
        requests.clear()
        fun cache(tier:Int,copper:Int,stone:Int,reported:Int=tier):android.widget.ScrollView {
            val sign=checkNotNull(VaultSign.read(IntArray(28).apply {
                intArrayOf(0x564c5431,99,3,0,0,0,0,7,-41,4,2,2,reported).copyInto(this)
            }))
            val supplies=BackpackCatalog.fromStock(2,0,stone,0,false)
            val widget=workshopContent(context,supplies,
                minerals=MineralStock.read(intArrayOf(tier,2,copper,0),stone),
                vaultTool=sign.tool,onMineral={ requests.add(it) }) { _,_->error("Unrelated recipe") }
            list.clear()
            walk(widget)
            widget.measure(spec(width),spec(width/2))
            widget.layout(0,0,width,width/2)
            return widget
        }
        val start=cache(0,2,1)
        val step=button("Vault · Flint Knife")
        check(step.text.contains("Copper Pick") && step.performClick() && start.scrollY>0)
        check(start.scrollY==(button("Craft Flint Knife").parent as View).top)
        val waiting=cache(1,2,1)
        val show=button("Vault · Copper Pick")
        val required=button("Craft Copper Pick")
        check(show.text.contains("Missing 1 copper + 1 stone") && !required.isEnabled)
        val only=list.filterIsInstance<CheckBox>().single()
        only.performClick()
        check(show.text.contains("Uncheck") && show.performClick() && only.isChecked)
        check((required.parent as View).visibility==View.GONE)
        only.performClick()
        waiting.measure(spec(width),spec(width/2))
        waiting.layout(0,0,width,width/2)
        check(show.performClick() && waiting.scrollY>0 && !only.isChecked)
        cache(1,3,2,reported=0)
        check(button("Mineral tools").isEnabled && requests.isEmpty())
        val stocked=cache(0,3,2)
        val showPick=button("Vault · Copper Pick")
        check(showPick.text.contains("Ready to craft") && showPick.performClick() && stocked.scrollY>0)
        check(requests.isEmpty() && button("Craft Copper Pick").performClick() && requests==listOf(3))
    }

    /** Feed the same ordinal outcomes and snapshot calls that the JNI delegate exposes. */
    private class Responses(val fast:Boolean,var stone:Int,val assisted:Boolean):NativeWorldAuthority {
        override fun stoneProgress(tx:Int,ty:Int)=if(assisted)(tick.toInt()+1)*2 else 0
        var tick=0L
        var response=MineResult.WORKING
        var gain=0
        var mossGain=0
        override fun projectedTile(x:Int,y:Int)=Tile.STONE
        override fun workMine(tx:Int,ty:Int):Int { gain=0; return response.ordinal }
        override fun readSnapshot(outPose3:DoubleArray,outInv6:IntArray,outMeta4:LongArray):Int {
            outInv6[Tile.STONE.ordinal]=stone-gain
            outInv6[Tile.MOSS.ordinal]=if(gain==0)mossGain else 0
            outMeta4[0]=tick
            outMeta4[2]=if(fast)1 else 0
            return 0
        }
        override fun stepTick(moveAxis:Double,jumpPressed:Boolean,outPose3:DoubleArray,outMeta3:LongArray)=error("No step")
        override fun place(tx:Int,ty:Int,tileOrdinal:Int)=error("No place")
        override fun craft(recipeOrdinal:Int,amount:Int)=error("No craft")
        override fun craftPick()=error("No pick")
        override fun buildCamp(x0:Int,y0:Int)=error("No camp")
        override fun buildSwitchback(x0:Int,y0:Int,dir:Int)=error("No switchback")
        override fun pilotCut(tx:Int,ty:Int,dir:Int)=error("No cut")
        override fun spendLumen()=error("No spend")
        override fun encode()=error("No save")
    }
}
