// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.*
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.*
import kotlin.math.*

/** A workbench over the paused world. No free stock, NPCs or contents cross the plan shelf. */
internal class BuildDesk(context:Context,private val send:(BuildWindow,IntArray)->Unit,
                         private val studies:List<MasonPlan> = emptyList(),close:()->Unit):LinearLayout(context) {
    private val view=BuildCanvas(context)
    private val palette=LinearLayout(context)
    private val tools=LinearLayout(context)
    private val work=LinearLayout(context)
    private val shelf=LinearLayout(context)
    private val scroll=ScrollView(context)
    private val note=text("Reading your work site…")
    private val place=button("Set",true){commit()}
    private val storage=BuildPatternStore(context)
    private val prefs=context.getSharedPreferences("builder_profiles",Context.MODE_PRIVATE)
    private val profile=if(resources.configuration.screenWidthDp<600)"cover" else "open"
    private var material=prefs.getInt("brush_$profile",2).takeIf { it in 1..4 || it==6 || it==BuildWindow.PLATFORM } ?: 2
    private var boardShape=0
    private var anchor=-1
    private var sketch:List<Int> = emptyList()
    private var saveSpan:Button?=null
    private val boards get()=material==BuildWindow.PLATFORM && pattern==null && !view.selecting
    private val shaping get()=boards && boardShape!=0
    private var shape=prefs.getInt("shape_$profile",0).coerceIn(0,3)
    private var direct=prefs.getBoolean("paint_$profile",false)
    private var snapshot:BuildWindow?=null
    private var pattern:BuildPattern?=null
    private var stage:BuildWindow.Stage?=null
    private var busy=false
    private var x=0
    private var y=0
    private val names=listOf("","Moss","Earth","Stone","Lumen","","Timber","Strip panel","Lift block","Platform","Lift platform")
    private fun dp(n:Int)=(resources.displayMetrics.density*n+.5f).toInt()
    private fun button(title:String,lit:Boolean=false,action:()->Unit)=Button(context).apply{
        text=title;isAllCaps=false
        FieldworkSkin.craftButton(this,lit)
        minHeight=dp(48);minimumWidth=dp(54);textSize=14f
        setPadding(dp(12),dp(3),dp(12),dp(3))
        setOnClickListener { if(!busy && view.strokeOrigin<0)action() }
    }
    private fun text(label:String)=TextView(context).apply {
        text=label;textSize=15f;setTextColor(FieldworkSkin.seaGlass)
        setPadding(dp(8),dp(4),dp(8),dp(4));gravity=Gravity.CENTER_VERTICAL
    }
    private fun LinearLayout.add(v:View)=addView(v,LayoutParams(-2,-2))
    private fun LinearLayout.rail(content:LinearLayout)=addView(HorizontalScrollView(context).apply{
        isHorizontalScrollBarEnabled=false;addView(content)
    },LayoutParams(-1,-2))
    init {
        orientation=VERTICAL
        setBackgroundColor(0xff16142c.toInt())
        note.setHorizontallyScrolling(false)
        note.accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        val top=LinearLayout(context).apply{
            gravity=Gravity.CENTER_VERTICAL
            add(button("Back"){close()})
            addView(ScrollView(context).apply{addView(note)},LayoutParams(0,dp(58),1f))
            add(place)
        }
        addView(top,LayoutParams(-1,-2))
        work.orientation=VERTICAL
        view.grid=prefs.getBoolean("grid_$profile",true)
        work.addView(view,LayoutParams(-1,0,1f))
        work.rail(palette);work.rail(tools)
        addView(work,LayoutParams(-1,0,1f))
        shelf.orientation=VERTICAL;scroll.addView(shelf);scroll.visibility=GONE
        addView(scroll,LayoutParams(-1,0,1f))
        view.onStroke={points -> if(!busy && !view.selecting && points.size>=2)stroke(points)}
        view.onCursor={cx,cy->if(!busy && !view.selecting){x=cx;y=cy;aim()}}
        view.onCancelDraft={if(!busy && pattern==null)preview(emptyList())}
        view.onSelection={a,b,c,d->if(!busy)capture(min(a,c),min(b,d),abs(a-c)+1,abs(b-d)+1)}
        place.isEnabled=false
    }
    fun refresh(site:BuildWindow?,result:String) {
        busy=false;view.panOnly=false;anchor=-1
        val initial=snapshot==null
        snapshot=site
        if(site==null){place.isEnabled=false;view.panOnly=true;note.text=result.ifBlank{"Leave combat or return to the trail."};return}
        if(!site.platforms){
            if(material>=BuildWindow.PLATFORM)material=2
            if(pattern?.hasPlatforms==true)pattern=null
        }
        view.terrain(site.left,site.top,BuildWindow.W,BuildWindow.H,site.terrain())
        view.hero(site.left+12,site.top+10)
        if(initial){x=site.left+14;y=site.top+10;view.cursor(x,y)}
        controls()
        if(pattern!=null)stamp() else preview(emptyList())
        if(result.isNotEmpty())note.text=result
    }
    private fun controls(){
        val a=snapshot ?: return
        view.projectionOnly=shaping || pattern!=null
        view.pin=if(shaping)anchor else -1
        saveSpan=null
        palette.removeAllViews();tools.removeAllViews()
        val options=if(a.platforms)listOf(2,3,9,1,4,6,7,8,10) else listOf(2,3,1,4,6,7,8)
        for(id in options) {
            val selected=material==id && pattern==null && !view.selecting
            val title=names[id]+if(id<7 || id==9)" "+a.stock[BuildPattern.stockId(id)] else ""
            palette.add(button(title,selected){brush(id)}.apply {
                isSelected=selected
                if(id==9)contentDescription="Timber platform. ${a.stock[6]} timber available. One per platform."
            })
        }
        tools.apply{
            if(boards) {
                for(id in 1..2)add(button(if(id==1)"Bridge" else "Stairs",boardShape==id){
                    boardShape=if(boardShape==id)0 else id
                    anchor=-1;preview(emptyList());controls()
                }.apply { isSelected=boardShape==id })
                if(shaping)add(button(if(anchor<0)"Start here" else "Release start",anchor>=0){
                    anchor=if(anchor<0)a.index(this@BuildDesk.x,this@BuildDesk.y) else -1
                    preview(emptyList());controls()
                })
                add(button("Save span"){
                    a.boardPlan(sketch,boardShape==2)?.let(::editPlan)
                }.also{saveSpan=it;it.isEnabled=sketch.isNotEmpty()})
                add(button("Lift platform"){brush(BuildWindow.RECLAIM)})
            }
            add(button("Plans",pattern!=null){library()})
            if(pattern!=null){
                add(button("Mirror"){pattern=pattern?.mirrored();stamp()})
                add(button("Copy"){pattern?.let{copy(it)}})
            }
            add(button("Capture",view.selecting){
                anchor=-1;pattern=null;view.selecting=!view.selecting;view.clearSelection();preview(emptyList());controls()
            })
            add(button("Inspect"){panel("Housing inspection");shelf.add(text(a.inspection()))
                shelf.add(text("Stand inside. Seal the roof, leave three clear bays and a two-high doorway under a lintel. Panel only its upper half. Back the lower bays in timber, then fit upper panels. Leave room for a light."))})
            if(!boards)add(button(listOf("Freehand","Line","Frame","Fill")[shape],shape!=0){
                shape=(shape+1)%4;preview(emptyList());controls()
            })
            if(!boards && material<=6 && pattern==null)add(button(if(direct)"Drag & set" else "Aim only",direct){direct=!direct;controls()})
            add(button("Grid",view.grid){view.grid=!view.grid;controls()})
            add(button("Center"){view.resetView()})
            for((title,d) in listOf("←" to (-1 to 0),"↑" to (0 to -1),"↓" to (0 to 1),"→" to (1 to 0)))
                add(button(title){
                    if(a.index(this@BuildDesk.x+d.first,this@BuildDesk.y+d.second)>=0){
                        this@BuildDesk.x+=d.first;this@BuildDesk.y+=d.second;view.cursor(this@BuildDesk.x,this@BuildDesk.y)
                        aim()
                    }
                })
        }
        prefs.edit().putInt("brush_$profile",if(material<7 || material==9)material else 2).putInt("shape_$profile",shape)
            .putBoolean("grid_$profile",view.grid).putBoolean("paint_$profile",direct).apply()
    }
    private fun brush(id:Int) {
        material=id;pattern=null;anchor=-1;boardShape=0
        view.selecting=false;view.clearSelection();preview(emptyList());controls()
    }
    private fun aim(start:Int=view.strokeOrigin){
        val a=snapshot ?: return
        if(pattern!=null){stamp();return}
        val end=a.index(x,y)
        val origin=if(anchor>=0)anchor else if(start>=0)start else end
        val path=if(shaping)BuildWindow.spanPath(origin,end,boardShape==2) else listOf(end)
        preview(path.map{(material shl 10) or it})
        if(path.isEmpty())note.text="Allow at least one column per step. Drag farther sideways."
    }
    private fun stroke(points:IntArray){
        val a=snapshot ?: return
        val indices=points.asList().chunked(2).map{a.index(it[0],it[1])}.filter{it>=0}
        if(indices.isEmpty())return
        // onCursor retains the actual release cell even when backtracking
        // over an already visited point. Shaped spans always require Set.
        if(shaping){aim(indices.first());return}
        x=points[points.size-2];y=points.last()
        if(pattern!=null){stamp();return}
        val path=if(boards || shape==0)indices else BuildWindow.outline(indices.first(),indices.last(),shape)
        preview(path.map{(material shl 10) or it})
        if(direct && material<=6 && place.isEnabled)commit()
    }
    private fun stamp(){
        val p=pattern ?: return
        val a=snapshot ?: return
        val xx=(x-p.width/2).coerceIn(a.left,a.left+BuildWindow.W-p.width)
        val yy=(y-p.height+1).coerceIn(a.top,a.top+BuildWindow.H-p.height)
        preview(a.plan(p,xx,yy))
    }
    private fun bill(stock:IntArray)=stock.indices.filter{stock[it]>0}.joinToString(" · "){ "${stock[it]} ${names[it]}" }
    private fun preview(next:List<Int>){
        val a=snapshot ?: return
        val quote=a.preview(next)
        stage=quote
        sketch=if(boards)next else emptyList()
        saveSpan?.isEnabled=sketch.isNotEmpty()
        view.feedback(quote.feedback)
        val remove=pattern==null && (material==7 || material==8 || material==BuildWindow.RECLAIM)
        if(next.isEmpty())view.clearGhost() else view.ghost(a.left,a.top,BuildWindow.W,BuildWindow.H,quote.ghost,quote.words.isNotEmpty())
        place.isEnabled=!busy && quote.words.isNotEmpty()
        place.text=when{!place.isEnabled->"Set";remove->"Return ${quote.words.size}";else->"Set ${quote.words.size}"}
        place.contentDescription=when{
            !place.isEnabled->null
            material==10 && remove->"Return ${quote.words.size} timber from selected platforms"
            boards || pattern?.hasPlatforms==true->"Set ${quote.words.size}. Cost ${bill(quote.counts)}"
            else->null
        }
        note.text=when{
            view.selecting->"Drag around your work to save a plan."
            next.isEmpty() && boards->when {
                anchor>=0->"Start pinned · tap the end or use arrows, then Set."
                boardShape==1->"Drag a level bridge or pin Start here. Set to build."
                boardShape==2->"Drag diagonally or pin Start here. Jump up · Down to drop."
                else->"1 timber each · Jump up, Down to drop. Tap or drag, then Set."
            }
            next.isEmpty() && material==10->"Mark visible platforms and confirm Return for 1 timber each."
            next.isEmpty() && remove->"Mark your work, then confirm its return. Natural blocks require a pick."
            next.isEmpty()->if(direct)"Drag to set on release. Pinch to zoom." else "Drag to preview · pinch to zoom · Set to build"
            else->listOfNotNull(pattern?.name,bill(quote.remaining).takeIf{it.isNotBlank()},
                if(quote.remaining[6]>0 && (boards || pattern?.hasPlatforms==true))"${a.stock[6]} held" else null,
                if(quote.matched>0)"${quote.matched} fitted" else null,
                if(quote.distant>0)"${quote.distant} beyond reach" else null,
                if(quote.short>0)"${quote.short} missing" else null,
                if(quote.blocked==0)null else when(quote.firstError){
                    5->"Leave space for your Hero";6->if(material==10)"Check timber space" else "Check capacity"
                    4->when {
                        boards->"Need dry, unmarked air and two clear spaces above"
                        material==10->"Select exposed platforms"
                        else->"${quote.blocked} blocked"
                    }
                    else->"${quote.blocked} blocked"
                },if(remove)"Confirm return" else null).joinToString(" · ")
        }
    }
    private fun commit(){
        val a=snapshot ?: return
        val words=stage?.words?.takeIf{it.isNotEmpty()} ?: return
        if(busy || scroll.visibility==VISIBLE || view.strokeOrigin>=0)return
        busy=true;place.isEnabled=false;view.panOnly=true;note.text="Checking the site…"
        send(a,words)
    }
    private fun panel(title:String){
        work.visibility=GONE;scroll.visibility=VISIBLE;place.visibility=GONE
        note.text=title
        shelf.removeAllViews()
        shelf.add(button("Return to site"){resume()})
        scroll.scrollTo(0,0)
    }
    private fun resume(){
        scroll.visibility=GONE;place.visibility=VISIBLE;work.visibility=VISIBLE
        view.selecting=false;view.clearSelection();controls()
        if(pattern!=null)stamp() else preview(emptyList())
    }
    private fun tiles(p:BuildPattern)=IntArray(p.width*p.height).apply{
        for(c in p.cells){val i=c.y*p.width+c.x
            this[i]=if(c.tile==6)this[i] or 256 else (this[i] and 256) or c.tile}
    }
    private fun choose(p:BuildPattern){
        if(p.hasPlatforms && snapshot?.platforms!=true){
            note.text="This design needs platform building.";return
        }
        anchor=-1;pattern=p;resume()
    }
    private fun copy(p:BuildPattern){
        val clipboard=context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(p.name,p.share()))
        note.text="Copied ${p.name} · layout only"
    }
    private fun library(){
        panel("Builder’s folio")
        shelf.addView(LinearLayout(context).apply{
            gravity=Gravity.CENTER_VERTICAL
            add(button("Paste plan"){
                val cm=context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clip=cm.primaryClip?.takeIf{it.itemCount==1}?.getItemAt(0)?.text
                val item=clip?.takeIf{it.length<=16000}?.let{BuildPattern.parse(it.toString())}
                if(item==null)note.text="No compatible Vesperwake plan on the clipboard."
                else editPlan(item)
            })
            addView(text("Only the design travels."),LayoutParams(0,-2,1f))
        },LayoutParams(-1,-2))
        snapshot?.let { site ->
            site.shaftSteps()?.let { climb ->
                val bill=bill(climb.drawing.cost())
                shelf.addView(LinearLayout(context).apply {
                    orientation=VERTICAL
                    setPadding(dp(10),dp(10),dp(10),dp(10))
                    background=VesperSurface(context,VesperSurface.Kind.PAGE)
                    add(text("Shaft steps · "+climb.heightLeft+" tiles to the cairn").apply {
                        setTypeface(Typeface.SERIF,Typeface.BOLD)
                        setTextColor(0xfff6cf86.toInt())
                    })
                    add(text("Set the next platforms. Jump from board to board, then reopen Plans to keep climbing. Down drops through."))
                    add(button("Preview · "+bill,true) {
                        this@BuildDesk.x=climb.x
                        this@BuildDesk.y=climb.bottom
                        view.cursor(climb.x,climb.bottom)
                        choose(climb.drawing)
                    }.apply { contentDescription="Preview the next shaft steps. Cost "+bill })
                },LayoutParams(-1,-2))
            }
            for(room in site.gatehouses) {
                if(room.stage!=2 || site.index(room.center,room.floor)<0)continue
                val drawing=room.parts(site)
                shelf.addView(LinearLayout(context).apply {
                    orientation=VERTICAL
                    setPadding(dp(10),dp(10),dp(10),dp(10))
                    background=VesperSurface(context,VesperSurface.Kind.PAGE)
                    add(text(room.title+" · "+room.side+" of the wayfire").apply {
                        setTypeface(Typeface.SERIF,Typeface.BOLD);setTextColor(0xfff6cf86.toInt())
                    })
                    if(drawing!=null) {
                        add(text("Six timber backs, three stone overhead. Keep the two rows below the roof clear to walk in."))
                        add(button("Preview · "+bill(drawing.cost()),true) {
                            this@BuildDesk.x=room.center
                            this@BuildDesk.y=room.floor-1
                            view.cursor(room.center,room.floor-1)
                            choose(drawing)
                        }.apply { contentDescription="Preview missing gatehouse fittings. Cost "+bill(drawing.cost()) })
                    } else {
                        add(text(if(room.service==1 && room.faults==0)
                            "Stand beside the room and check the three bays." else room.hint.orEmpty()))
                    }
                    if(room.service<3)add(text("Step inside for the keeper’s rates in Pack → Kiln."))
                },LayoutParams(-1,-2))
            }
        }
        val custom=storage.list()
        val learned=studies.associateBy { it.drawing }
        for(p in custom+learned.keys+BuildPattern.builtIns){
            val study=learned[p]
            val fit=study?.let { snapshot?.let(it::anchor) }
            val footing=study?.let { snapshot?.let(it::foundation) }
            val lamps=study?.let { snapshot?.let(it::lamps) }
            val hoist=study?.let { snapshot?.let(it::hoist) }
            val bay=study?.let { snapshot?.let(it::sideRoom) }
            if(p.hasPlatforms && snapshot?.platforms!=true && p !in custom)continue
            val card=LinearLayout(context).apply{gravity=Gravity.CENTER_VERTICAL}
            val thumb=BuildCanvas.thumbnail(context,p.width,p.height,tiles(p))
            card.addView(thumb,LayoutParams(dp(88),dp(80)))
            val body=LinearLayout(context).apply{
                orientation=VERTICAL
                add(text(p.name+" · "+p.width+" × "+p.height).apply{
                    setTypeface(Typeface.SERIF,Typeface.BOLD);setTextColor(0xfff6cf86.toInt())
                })
                if(study!=null)add(text("Found at "+study.origin.title).apply{setTextColor(0xff97e7df.toInt())})
                add(text(bill(p.cost())+if(p.hasPlatforms)" · Jump up, Down to drop" else ""))
                study?.let { snapshot?.let(it::guidance) }?.let { add(text(it)) }
                rail(LinearLayout(context).apply{
                    if(hoist!=null)add(button("Pit hoist",true){
                        this@BuildDesk.x=study.origin.x
                        this@BuildDesk.y=study.origin.y-1
                        view.cursor(study.origin.x,study.origin.y-1)
                        choose(hoist)
                    }.apply { contentDescription="Preview missing pit hoist parts. Cost "+bill(hoist.cost()) })
                    if(lamps!=null)add(button("Twin lamps",true){
                        this@BuildDesk.x=study.origin.x
                        this@BuildDesk.y=study.origin.y-3
                        view.cursor(study.origin.x,study.origin.y-3)
                        choose(lamps)
                    }.apply { contentDescription="Preview missing chapel lamps. Cost "+bill(lamps.cost()) })
                    if(footing!=null)add(button("Footing",true){
                        this@BuildDesk.x=study.origin.x
                        this@BuildDesk.y=study.origin.y
                        view.cursor(study.origin.x,study.origin.y)
                        choose(footing)
                    }.apply { contentDescription="Preview footing. Cost "+bill(footing.cost()) })
                    if(fit!=null)add(button("Fit here",true){
                        this@BuildDesk.x=fit.first
                        this@BuildDesk.y=fit.second
                        view.cursor(fit.first,fit.second)
                        choose(p)
                    }.apply { contentDescription="Preview "+p.name+" at the refuge. Review the cost before Set." })
                    if(bay!=null && fit!=null)add(button("Inland bay"){
                        this@BuildDesk.x=fit.first
                        this@BuildDesk.y=fit.second
                        view.cursor(fit.first,fit.second)
                        choose(bay)
                    }.apply { contentDescription="Preview the two rear panels below the lamp. Review the timber cost before Set." })
                    add(button("Aim",fit==null && lamps==null){choose(p)}.apply{
                        contentDescription="Aim ${p.name}. Cost ${bill(p.cost())}"
                    })
                    add(button("Copy"){copy(p)})
                    if(p in custom)add(button("Remove"){
                        panel("Remove ${p.name} from your folio?")
                        shelf.add(text("Built structures and your other plans remain in place."))
                        shelf.add(button("Keep"){library()})
                        shelf.add(button("Remove plan"){
                            if(storage.remove(p))library() else note.text="Plan changed. Reopen the folio."
                        })
                    })
                })
            }
            card.addView(body,LayoutParams(0,-2,1f));shelf.addView(card,LayoutParams(-1,-2))
        }
    }
    private fun capture(xx:Int,yy:Int,w:Int,h:Int){
        val a=snapshot ?: return
        if((yy until yy+h).any{r->(xx until xx+w).any{c->a.capture(c,r)<0}}){
            note.text="Keep covered or backed platforms outside your selection.";return
        }
        val p=BuildPattern.capture("My shelter",w,h){c,r->a.capture(xx+c,yy+r)}
        if(p==null){note.text="Select your own blocks, panels or platforms.";return}
        editPlan(p)
    }
    private fun editPlan(p:BuildPattern){
        panel("Save a plan · no contents or occupants")
        shelf.addView(BuildCanvas.thumbnail(context,p.width,p.height,tiles(p)),LayoutParams(-1,dp(132)))
        val label=EditText(context).apply{
            setSingleLine(true);hint="Plan name";setText(p.name);setTextColor(FieldworkSkin.seaGlass)
            setHintTextColor(FieldworkSkin.lilac);selectAll()
        }
        shelf.addView(label,LayoutParams(-1,-2))
        shelf.add(text(bill(p.cost())))
        shelf.rail(LinearLayout(context).apply{
            add(button("Save & aim",true){
                val plan=p.renamed(label.text.toString())
                when{
                    plan==null->note.text="Use a shorter plan name."
                    !storage.save(plan)->note.text="Use a new name or check folio space."
                    else->choose(plan)
                }
            })
            add(button("Aim once"){choose(p)})
            add(button("Copy"){copy(p)})
        })
    }
}
