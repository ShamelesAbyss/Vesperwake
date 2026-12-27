// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object MasonFolioChecks {
    fun example(i:Int,hand:Int,x:Int=12,y:Int=11,known:Boolean=true):MasonPlan {
        val place=NightHeading("River house",'1'+i,x,y,0)
        val sign=HorizonMark(i,x,y,6,known,false,hand)
        return MasonFolio.recover(SiteSurvey(1 shl i,null,listOf(place)),listOf(sign)).single()
    }
    fun verify() {
        val places=List(9) { NightHeading("Region "+it,'1'+it,12,11,0) }
        val signs=List(9) { HorizonMark(it,12,11,6,true,false,1) }
        check(MasonFolio.recover(null,signs).isEmpty())
        // All combinations, including a sighted pennant with no discovery.
        for(mask in 0..511){
            val found=MasonFolio.recover(SiteSurvey(mask,null,places+places),signs)
            check(found.size==Integer.bitCount(mask))
            check(found.all{mask and (1 shl (it.origin.code-'1'))!=0})
        }
        check(MasonFolio.recover(SiteSurvey(512,null,places),signs).isEmpty())
        fun bank(badX:Int=-1,badY:Int=-1,bad:Int=0,state:Int=8)=checkNotNull(BuildWindow.read { page->
            BuildWindowChecks.frame(page,99)?.apply {
                if(page==112){
                    for(col in 4..9)this[col]=99
                    this[13]=0x46495431
                    for(i in 14..22)this[i]=state
                }
                if(page==203)for(col in 3..27)this[col]=3
                if(page==192+badY && badX>=0)this[3+badX]=bad
            }
        })
        val desk=bank()
        val bay=places[1]
        val pin=HorizonMark(1,12,-44,3,true,false,0)
        fun recovered(sign:HorizonMark=pin,current:NightHeading?=bay)=MasonFolio.recover(
            SiteSurvey(2,current,listOf(bay)),listOf(sign)).single()
        check(recovered(current=null).lamps(desk)==null)
        check(recovered(pin.copy(x=11)).lamps(desk)==null)
        check(recovered(pin.copy(y=11)).lamps(desk)==null)
        check(recovered(pin.copy(known=false)).lamps(desk)==null)
        val plan=recovered()
        val pair=checkNotNull(plan.lamps(desk))
        val edits=desk.plan(pair,10,8)
        check(edits==listOf(10,14).map { (4 shl 10) or desk.index(it,8) })
        check(desk.preview(edits).counts[4]==2 && pair.cost()[4]==2)
        for(side in listOf(10,14)){
            val one=bank(side,8,4 or 512)
            val rest=checkNotNull(plan.lamps(one))
            check(rest.cost()[4]==1 && one.plan(rest,10,8).single()==((4 shl 10) or one.index(24-side,8)))
            check(plan.lamps(bank(side,8,3))==null)
            check(plan.lamps(bank(side,8,4 shl 19))==null)
            check(plan.lamps(bank(side,10,1))==null)
        }
        check(plan.lamps(bank(12,11,0))==null)
        val mine=places[7]
        fun head(sign:HorizonMark=pin.copy(slot=7),here:NightHeading?=mine)=MasonFolio.recover(
            SiteSurvey(128,here,listOf(mine)),listOf(sign)).single()
        check(head(here=null).hoist(desk)==null && head(pin).hoist(desk)==null)
        check(head(pin.copy(slot=7,known=false)).hoist(desk)==null)
        val rig=checkNotNull(head().hoist(desk))
        val weight=desk.plan(rig,10,8)
        val preview=desk.preview(weight)
        check(weight.size==6 && preview.counts[3]==2 && preview.counts[6]==4)
        check(preview.counts.contentEquals(rig.cost()))
        for(post in listOf(10,14)) {
            check(head().hoist(bank(post,11,0))==null)
            check(head().hoist(bank(post,10,3))==null)
            check(head().hoist(bank(post,8,3))==null)
            check(head().hoist(bank(post,8,3 or 512))!!.cost()[3]==1)
            check(head().hoist(bank(post,9,256))!!.cost()[6]==3)
            check(head().hoist(bank(post,11,4 or 512))==null)
        }
        val drawings=mutableSetOf<List<BuildPattern.Cell>>()
        for(i in 0..8) {
            val study=example(i,-1)
            val p=study.drawing
            check(drawings.add(p.cells))
            check(BuildPattern.parse(p.share())?.cells==p.cells)
            check(p.mirrored().mirrored().cells==p.cells)
            val edits=desk.plan(p,12-p.width/2,11-p.height)
            val quote=desk.preview(edits)
            check(quote.words.size==p.cells.size && quote.counts.contentEquals(p.cost()))
            check(quote.words.all{it ushr 10 in listOf(1,2,3,4,6,9)})
            if(i !in listOf(0,3,4,8)){check(study.anchor(desk)==null);continue}
            for(side in listOf(-1,1)){
                val fit=example(i,side)
                val plan=fit.drawing
                check(fit.anchor(desk)==(12 to 10))
                check(fit.anchor(bank(12,11,0))==null)
                check(fit.anchor(bank(state=0))==null)
                check(fit.foundation(bank(state=0))==null)
                val marsh=bank(11,11,0,24)
                check(fit.anchor(marsh)==(12 to 10) && fit.foundation(marsh)==null)
                if(i==3 || i==4){
                    check(fit.guidance(marsh)?.contains(if(side<0)"west" else "east")==true)
                    val bay=checkNotNull(fit.sideRoom(marsh))
                    check(bay.cost()[6]==2 && bay.cells.all{it.x==2+2*side})
                    check(fit.sideRoom(desk)==null)
                    val words=marsh.preview(marsh.plan(bay,10,9)).words
                    check(words.size==2 && words.all { it ushr 10==6 && (it and 1023)%25==12+2*side })
                }else{
                    check(fit.sideRoom(marsh)==null && fit.guidance(marsh)?.contains("firmer ground")==true)
                }
                for(col in 0..2){
                    val gap=bank(11+col,11,0,8 or (1 shl col))
                    check(fit.anchor(gap)==null)
                    val patch=checkNotNull(fit.foundation(gap))
                    val words=gap.preview(gap.plan(patch,11,11)).words
                    check(words.single()==((3 shl 10) or gap.index(11+col,11)))
                }
                check(fit.anchor(bank(12,10,2))==null)
                check(fit.anchor(bank(12+side*2,7,1))==null)
                check(fit.anchor(bank(12+side*2,7,4))==(12 to 10))
                check(example(i,side,x=1).anchor(desk)==null)
                check(example(i,side,known=false).anchor(desk)==null)
                val lamp=plan.cells.single { it.tile==4 }
                check(lamp.x==plan.width/2+side*2 && lamp.y==plan.height-4)
                for(dx in -1..1)for(dy in 1..3){
                    val cell=plan.cells.single { it.x==plan.width/2+dx && it.y==plan.height-dy }
                    check(if(dy==3)cell.tile in 1..3 else cell.tile==6)
                }
            }
        }
        println("MASON_FOLIO_PASS 512 masks, nine designs, eight lamp alignments")
    }
}
