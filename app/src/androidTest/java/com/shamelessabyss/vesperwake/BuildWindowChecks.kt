// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object BuildWindowChecks {
    fun verify(){
        fun site(page:Int):IntArray=IntArray(28).apply{
            this[0]=BuildWindow.TAG;this[1]=918
            if(page==112){
                this[3]=278;this[5]=2;this[9]=1;this[10]=-14;this[11]=-25
            }else{
                this[2]=page-192
                this[3]=256 or 512 or 2
                this[4]=3
                this[5]=2 shl 13
                this[6]=5 shl 13
            }
        }
        check(BuildWindow.read{if(it==198)null else site(it)}==null)
        check(BuildWindow.read{site(it).apply{if(it==212)this[1]++}}==null)
        val a=checkNotNull(BuildWindow.read(::site))
        check(a.index(-14,-25)==0 && a.index(-15,-25)==-1 && a.index(10,-5)==524)
        check(a.capture(-14,-25)==258 && a.capture(-13,-25)==0)
        check(BuildWindow.outline(0,52,2).size==8 && BuildWindow.outline(52,0,3).size==9)
        check(BuildWindow.outline(26,30,1)==listOf(26,27,28,29,30))
        val marks=a.preview((0..6).map{(2 shl 10) or it})
        check(marks.matched==1 && marks.words.size==2 && marks.short==2 && marks.distant==1 && marks.blocked==1)
        val p=BuildPattern.capture("Light",1,1){_,_->258}!!
        val both=a.plan(p,-9,-25)
        check(both==listOf((6 shl 10)+5,(2 shl 10)+5))
        check(a.preview(both+both).words.size==2 && a.plan(p,-15,-25).isEmpty())
        check(a.preview(a.plan(p,-14,-25)).matched==2)
        val bridge=BuildPattern.builtIns.single { it.name=="Creek crossing" }
        check(!a.platforms && a.plan(bridge,-14,-25).isEmpty())
        check(a.status(4,9)==1 && a.status(4,10)==1)
        spans()
        shaftSteps()
        MasonFolioChecks.verify()
    }

    // A deterministic 25 × 21 ARC1 window. Mode 9/10 is encoded once
    // per cell, including the sign nibble and the partially used last word.
    fun frame(page:Int,timber:Int=8,marks:Map<Int,Int> = emptyMap()):IntArray? {
        if(page==111)return null
        return IntArray(28).apply {
            this[0]=BuildWindow.TAG;this[1]=374
            when(page){
                112->{this[3]=278;this[9]=timber;this[12]=BuildWindow.SPAN}
                in 192..212->this[2]=page-192
                in 114..116->{
                    this[0]=BuildWindow.SPAN
                    this[2]=page-114
                    for((i,value) in marks)if(i/200==page-114){
                        val j=3+i%200/8
                        this[j]=this[j] or (value shl (4*(i%8)))
                    }
                }
                else->error("Unexpected page $page")
            }
        }
    }

    private fun shaftSteps(){
        fun board(row:Int)=row*BuildWindow.W+12
        fun run(rise:Int,marks:Map<Int,Int> = emptyMap(),col:Int=12,stock:Int=8):BuildWindow {
            val paid=checkNotNull(NightStores.ClaimedCairn.read(IntArray(28).apply {
                this[0]=0x564c5231;this[1]=1;this[2]=col;this[3]=11-rise
                this[4]=this[3]+27;this[5]=1;this[6]=2
            }))
            return checkNotNull(BuildWindow.read(emptyList(),paid){frame(it,stock,marks)})
        }
        fun preview(s:BuildWindow):BuildWindow.Stage {
            val c=checkNotNull(s.shaftSteps())
            return s.preview(s.plan(c.drawing,c.x,c.bottom-c.drawing.height+1))
        }
        check(BuildWindow.read{frame(it)}?.shaftSteps()==null)
        check(run(0).shaftSteps()==null && run(29).shaftSteps()==null && run(20,col=11).shaftSteps()==null)
        for(rise in 1..28){
            val s=run(rise)
            val p=preview(s)
            val expected=(1..minOf(3,(rise+1)/2)).map{board(11-minOf(rise,2*it))}
            check(p.words.map{it and 1023}==expected && p.counts[6]==expected.size)
            check(p.words.all{it ushr 10==BuildWindow.PLATFORM})
            check(run(rise,expected.associateWith{8}).shaftSteps()==null)
        }
        val half=preview(run(12,mapOf(board(9) to 8,board(5) to 4)))
        check(half.words.single() and 1023==board(7) && half.counts[6]==1)
        check(run(12,mapOf(board(9) to 4)).shaftSteps()==null)
        val short=preview(run(12,mapOf(board(9) to 3),stock=0))
        check(short.words.isEmpty() && short.short==3 && short.remaining[6]==3)
    }

    private fun spans(){
        fun edit(op:Int,i:Int)=(op shl 10) or i
        for(part in 114..116){
            check(BuildWindow.read{if(it==part)null else frame(it)}==null)
            for(field in 0..2)check(BuildWindow.read{page->
                frame(page)?.apply{if(page==part)this[field]++}
            }==null)
        }
        check(BuildWindow.read{frame(it,marks=mapOf(525 to 8))}==null)
        check(BuildWindow.read{frame(it,marks=mapOf(23 to 15))}==null)
        val marks=mapOf(7 to 8,8 to 12,9 to 8,199 to 2,200 to 4,399 to 6,400 to 5,524 to 8)
        val site=checkNotNull(BuildWindow.read{page->
            frame(page,2,marks)?.apply{if(page==192){this[11]=3;this[12]=256}}
        })
        check(site.platforms && site.status(7,10)==0 && site.status(7,9)==4)
        check(site.status(0,10)==4 && site.status(0,9)==0 && site.status(525,9)==2)
        check(site.status(8,10)==4 && site.status(9,10)==0)
        check(site.capture(7,0)==9 && site.capture(8,0)==-1 && site.capture(9,0)==-1)
        check(site.capture(24,20)==9 && site.terrain()[524]==BuildWindow.DECK_MARK)
        check(site.existing(7,9)==9 && site.existing(8,9)==3)
        val draft=site.preview(listOf(7,8,199,200,399,400,524).map{edit(9,it)})
        check(draft.matched==2 && draft.distant==1 && draft.blocked==4 && draft.words.isEmpty())
        val mixed=BuildPattern.capture("Railing",4,1){x,_->if(x==2)6 else 9}!!
        val ops=site.plan(mixed,0,0)
        val stage=site.preview(ops+ops)
        check(stage.words.contentEquals(intArrayOf(edit(6,2),edit(9,0))))
        check(stage.counts[6]==2 && stage.remaining[6]==4 && stage.short==2)
        check(stage.ghost[1]==BuildWindow.DECK_MARK && stage.feedback[1]==3)
        check(site.boardPlan(ops,false)==null)
        val sketch=checkNotNull(site.boardPlan(listOf(6,7,8,9).map{edit(9,it)},false))
        check(sketch.cost()[6]==4 && sketch.width==4 && sketch.height==1)
        check(site.preview(site.plan(sketch,0,0)).short==2)
        check(site.preview(listOf(edit(10,7))).ghost[7]==10)
        val nearCap=checkNotNull(BuildWindow.read{frame(it,998,marks)})
        val lifting=nearCap.preview(listOf(edit(10,7),edit(10,524)))
        check(lifting.words.contentEquals(intArrayOf(edit(10,7))) && lifting.firstError==6)
        check(BuildWindow.spanPath(50,4,false)==listOf(50,51,52,53,54))
        check(BuildWindow.spanPath(50,5,true)==listOf(50,51,27,28,4,5))
        check(BuildWindow.spanPath(50,1,true).isEmpty() && BuildWindow.spanPath(4,4,true)==listOf(4))
        for(dx in 0..24)for(dy in 0..minOf(dx,20)){
            val end=500-dy*25+dx
            val path=BuildWindow.spanPath(500,end,true)
            check(path.first()==500 && path.last()==end && path.size==dx+1)
            check(path==BuildWindow.spanPath(end,500,true).reversed())
            check(path.zipWithNext().all { (a,b)-> b-a==1 || b-a== -24 })
        }
    }
}
