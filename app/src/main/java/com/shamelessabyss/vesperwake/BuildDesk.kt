// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.*
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.*
import kotlin.math.*

/** A workbench over the paused world. No free stock, NPCs or contents cross the plan shelf. */
internal class BuildDesk(context:Context,private val send:(BuildWindow,IntArray)->Unit,close:()->Unit):LinearLayout(context) {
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
    private var material=prefs.getInt("brush_$profile",2).takeIf { it in 1..4 || it==6 } ?: 2
    private var shape=prefs.getInt("shape_$profile",0).coerceIn(0,3)
    private var direct=prefs.getBoolean("paint_$profile",false)
    private var snapshot:BuildWindow?=null
    private var pattern:BuildPattern?=null
    private var stage:BuildWindow.Stage?=null
    private var busy=false
    private var x=0
    private var y=0
    private val names=listOf("","Moss","Earth","Stone","Lumen","","Timber","Strip panel","Lift block")
    private fun dp(n:Int)=(resources.displayMetrics.density*n+.5f).toInt()
    private fun button(title:String,lit:Boolean=false,action:()->Unit)=Button(context).apply{
        text=title;isAllCaps=false
        FieldworkSkin.craftButton(this,lit)
        minHeight=dp(48);minimumWidth=dp(54);textSize=14f
        setPadding(dp(12),dp(3),dp(12),dp(3))
        setOnClickListener { if(!busy)action() }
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
        view.onCursor={cx,cy->if(!busy && !view.selecting){x=cx;y=cy
            if(pattern!=null)stamp() else preview(listOf((material shl 10) or (snapshot?.index(x,y) ?: -1))) }}
        view.onSelection={a,b,c,d->if(!busy)capture(min(a,c),min(b,d),abs(a-c)+1,abs(b-d)+1)}
        place.isEnabled=false
    }
    fun refresh(site:BuildWindow?,result:String) {
        busy=false;view.panOnly=false
        val initial=snapshot==null
        snapshot=site
        if(site==null){place.isEnabled=false;view.panOnly=true;note.text=result.ifBlank{"Leave combat or return to the trail."};return}
        view.terrain(site.left,site.top,BuildWindow.W,BuildWindow.H,site.terrain())
        view.hero(site.left+12,site.top+10)
        if(initial){x=site.left+14;y=site.top+10;view.cursor(x,y)}
        controls()
        if(pattern!=null)stamp() else preview(emptyList())
        if(result.isNotEmpty())note.text=result
    }
    private fun controls(){
        val a=snapshot ?: return
        palette.removeAllViews();tools.removeAllViews()
        for(id in listOf(2,3,1,4,6,7,8))palette.add(button(names[id]+if(id<7)" "+a.stock[id] else "",
            material==id && pattern==null && !view.selecting){
            material=id;pattern=null;view.selecting=false;view.clearSelection();preview(emptyList());controls()
        })
        tools.apply{
            add(button("Plans",pattern!=null){library()})
            if(pattern!=null){
                add(button("Mirror"){pattern=pattern?.mirrored();stamp()})
                add(button("Copy"){pattern?.let{copy(it)}})
            }
            add(button("Capture",view.selecting){
                pattern=null;view.selecting=!view.selecting;view.clearSelection();preview(emptyList());controls()
            })
            add(button("Inspect"){panel("Housing inspection");shelf.add(text(a.inspection()))
                shelf.add(text("Stand inside. Seal the roof, leave three clear bays and a two-high doorway under a lintel. Panel only its upper half. Back the lower bays in timber, then fit upper panels. Leave room for a light."))})
            add(button(listOf("Freehand","Line","Frame","Fill")[shape],shape!=0){
                shape=(shape+1)%4;preview(emptyList());controls()
            })
            add(button(if(direct)"Drag & set" else "Aim only",direct){direct=!direct;controls()})
            add(button("Grid",view.grid){view.grid=!view.grid;controls()})
            add(button("Center"){view.resetView()})
            for((title,d) in listOf("←" to (-1 to 0),"↑" to (0 to -1),"↓" to (0 to 1),"→" to (1 to 0)))
                add(button(title){
                    if(a.index(this@BuildDesk.x+d.first,this@BuildDesk.y+d.second)>=0){
                        this@BuildDesk.x+=d.first;this@BuildDesk.y+=d.second;view.cursor(this@BuildDesk.x,this@BuildDesk.y)
                        if(pattern!=null)stamp() else preview(listOf((material shl 10) or a.index(this@BuildDesk.x,this@BuildDesk.y)))
                    }
                })
        }
        prefs.edit().putInt("brush_$profile",if(material<7)material else 2).putInt("shape_$profile",shape)
            .putBoolean("grid_$profile",view.grid).putBoolean("paint_$profile",direct).apply()
    }
    private fun stroke(points:IntArray){
        val a=snapshot ?: return
        val indices=points.asList().chunked(2).map{a.index(it[0],it[1])}.filter{it>=0}
        if(indices.isEmpty())return
        x=points[points.size-2];y=points.last()
        if(pattern!=null){stamp();return}
        val path=if(shape==0)indices else BuildWindow.outline(indices.first(),indices.last(),shape)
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
        view.feedback(quote.feedback)
        val remove=pattern==null && material>=7
        if(next.isEmpty())view.clearGhost() else view.ghost(a.left,a.top,BuildWindow.W,BuildWindow.H,quote.ghost,quote.words.isNotEmpty())
        place.isEnabled=!busy && quote.words.isNotEmpty()
        place.text=when{!place.isEnabled->"Set";remove->"Return ${quote.words.size}";else->"Set ${quote.words.size}"}
        note.text=when{
            view.selecting->"Drag around your work to save a plan."
            next.isEmpty() && remove->"Mark your work, then confirm its return. Natural blocks require a pick."
            next.isEmpty()->if(direct)"Drag to set on release. Pinch to zoom." else "Drag to preview · pinch to zoom · Set to build"
            else->listOfNotNull(pattern?.name,bill(quote.remaining).takeIf{it.isNotBlank()},
                if(quote.matched>0)"${quote.matched} fitted" else null,
                if(quote.distant>0)"${quote.distant} beyond reach" else null,
                if(quote.short>0)"${quote.short} missing" else null,
                if(quote.blocked==0)null else when(quote.firstError){
                    5->"Leave space for your Hero";6->"Check capacity"
                    else->"${quote.blocked} blocked"
                },if(remove)"Confirm return" else null).joinToString(" · ")
        }
    }
    private fun commit(){
        val a=snapshot ?: return
        val words=stage?.words?.takeIf{it.isNotEmpty()} ?: return
        if(busy || scroll.visibility==VISIBLE)return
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
    private fun choose(p:BuildPattern){pattern=p;resume()}
    private fun copy(p:BuildPattern){
        val clipboard=context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(p.name,p.share()))
        note.text="Copied ${p.name} · layout only"
    }
    private fun library(){
        panel("Builder’s folio · tap a design to aim")
        shelf.rail(LinearLayout(context).apply{
            add(button("Paste plan"){
                val cm=context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clip=cm.primaryClip?.takeIf{it.itemCount==1}?.getItemAt(0)?.text
                val item=clip?.takeIf{it.length<=16000}?.let{BuildPattern.parse(it.toString())}
                if(item==null)note.text="No compatible Vesperwake plan on the clipboard."
                else editPlan(item)
            })
            add(text("Only shape and materials travel between worlds."))
        })
        val custom=storage.list()
        for(p in custom+BuildPattern.builtIns){
            val card=LinearLayout(context).apply{gravity=Gravity.CENTER_VERTICAL}
            val thumb=BuildCanvas.thumbnail(context,p.width,p.height,tiles(p))
            card.addView(thumb,LayoutParams(dp(88),dp(80)))
            val body=LinearLayout(context).apply{
                orientation=VERTICAL
                add(text(p.name+" · "+p.width+" × "+p.height).apply{
                    setTypeface(Typeface.SERIF,Typeface.BOLD);setTextColor(0xfff6cf86.toInt())
                })
                add(text(bill(p.cost())))
                rail(LinearLayout(context).apply{
                    add(button("Aim",true){choose(p)})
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
        val p=BuildPattern.capture("My shelter",w,h){c,r->a.capture(xx+c,yy+r)}
        if(p==null){note.text="Select your own placed blocks or timber panels.";return}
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
