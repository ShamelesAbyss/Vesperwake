// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.widget.*
import com.shamelessabyss.vesperwake.core.*
import kotlin.math.*

/** Owns input intent only. Edits are submitted through the gameplay lane. */
internal class AureliaCursor(private val context:Context) {
    private val prefs=context.getSharedPreferences("night_hud",0)
    private val names=listOf("Exploration","Combat","Building","Mining","Custom")
    private val grids=listOf("Off","Local","All","Building","Mining")
    private var display=""
    private val key get()="aim_${display}_$profile"
    @Volatile var profile=0;private set
    @Volatile var smart=true;private set
    @Volatile var fire=true;private set
    @Volatile var movement=true;private set
    @Volatile var locked=false;private set
    @Volatile var grid=0;private set
    @Volatile var opacity=28;private set
    @Volatile var sensitivity=100;private set
    @Volatile var dead=15;private set
    @Volatile private var lift=0
    @Volatile var point:WorldPoint?=null;private set
    @Volatile private var pinned=false
    @Volatile private var vector:WorldPoint?=null
    @Volatile var direct=false;private set
    @Volatile var held=false;private set
    @Volatile var dragging=false;private set
    @Volatile private var since=0L
    @Volatile private var pressed=0L
    @Volatile private var boss=0
    private var finger=-1
    private var cameraX=0.0
    private var cameraY=0.0
    private var mx=0f
    private var my=0f
    private var unit=0f
    private var startX=0f
    private var startY=0f
    private var moved=false
    @Volatile var lastTouch=0L;private set
    fun pane(suffix:String) {
        if(display==suffix)return
        display=suffix
        profile=prefs.getInt("current_$display",0).coerceIn(0,4)
        load()
    }
    private fun load() {
        cancel()
        lift=prefs.getInt(key+"lift",0).coerceIn(0,4)
        smart=prefs.getBoolean(key+"smart",profile!=2)
        fire=prefs.getBoolean(key+"fire",profile!=2)
        movement=prefs.getBoolean(key+"move",profile==0)
        grid=prefs.getInt(key+"grid",if(profile==2)3 else 0).coerceIn(0,4)
        opacity=prefs.getInt(key+"alpha",28).coerceIn(5,65)
        dead=prefs.getInt(key+"dead",15).coerceIn(5,45)
        sensitivity=prefs.getInt(key+"gain",100).coerceIn(50,175)
    }
    fun cycle() {
        profile=(profile+1)%names.size
        prefs.edit().putInt("current_$display",profile).apply()
        load()
        message(names[profile])
    }
    private var notice:Toast?=null
    fun message(label:String) {
        notice?.cancel()
        notice=Toast.makeText(context,label,Toast.LENGTH_SHORT).apply { show() }
    }
    fun toggleSmart(){
        smart=!smart; pinned=false
        prefs.edit().putBoolean(key+"smart",smart).apply()
        message(if(smart)"Smart Cursor" else "Manual Cursor")
    }
    fun toggleFire(){
        fire=!fire
        prefs.edit().putBoolean(key+"fire",fire).apply()
        message(if(fire)"Aim and Use" else "Aim Only")
    }
    fun lock(road:WaterRoad?) {
        val w=road?.wild
        if(locked){locked=false;message("Lock released");return}
        if(w==null || w[14] !in 1..3){message("No hostile hunt target in view");return}
        boss=w[11];locked=true;point=null
        message("Tracking "+road.boss())
    }
    fun settings(owner:Activity):AlertDialog {
        val form=LinearLayout(owner).apply {orientation=LinearLayout.VERTICAL;setPadding(20,8,20,8)}
        val move=CheckBox(owner).apply { text="Movement Stick Aim";isChecked=movement;form.addView(this) }
        val contact=Spinner(owner).apply {
            adapter=ArrayAdapter(owner,android.R.layout.simple_spinner_dropdown_item,listOf(
                "Touch aim · use global offset","Touch aim · under finger",
                "Touch aim · 1 tile above","Touch aim · 2 tiles above","Touch aim · 3 tiles above"))
            setSelection(lift);form.addView(this)
        }
        val gridChoice=Spinner(owner).apply {
            adapter=ArrayAdapter(owner,android.R.layout.simple_spinner_dropdown_item,grids.map {"Tile grid · $it"})
            setSelection(grid);form.addView(this)
        }
        fun slider(name:String,initial:Int,low:Int,high:Int):SeekBar {
            val caption=TextView(owner)
            form.addView(caption)
            return SeekBar(owner).apply {
                max=high-low
                setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                    override fun onProgressChanged(s:SeekBar,p:Int,user:Boolean){ caption.text="$name   "+(p+low)+"%" }
                    override fun onStartTrackingTouch(s:SeekBar){}
                    override fun onStopTrackingTouch(s:SeekBar){}
                })
                progress=initial-low
                caption.text="$name   $initial%"
                form.addView(this)
            }
        }
        val alpha=slider("Grid opacity",opacity,5,65)
        val gain=slider("Attack stick sensitivity",sensitivity,50,175)
        val zone=slider("Attack stick dead zone",dead,5,45)
        val id=key
        return AlertDialog.Builder(owner).setTitle(names[profile]+" · targeting")
            .setView(ScrollView(owner).apply {addView(form)})
            .setNegativeButton("Cancel",null).setPositiveButton("Save"){_,_->
                prefs.edit().putInt(id+"lift",contact.selectedItemPosition).putBoolean(id+"move",move.isChecked).putInt(id+"grid",gridChoice.selectedItemPosition)
                    .putInt(id+"alpha",alpha.progress+5).putInt(id+"gain",gain.progress+50)
                    .putInt(id+"dead",zone.progress+5).apply()
                if(id==key)load()
            }.create()
    }
    fun camera(x:Double,y:Double,midX:Float,midY:Float,size:Float,road:WaterRoad?) {
        cameraX=x;cameraY=y;mx=midX;my=midY;unit=size
        if(locked && (road?.wild?.get(11)!=boss || road?.wild?.get(14) !in 1..3))locked=false
    }
    fun cancel(){
        finger=-1;direct=false;held=false;dragging=false;point=null;locked=false;unit=0f;vector=null;pinned=false
    }
    fun shortPress()=SystemClock.uptimeMillis()-pressed<125
    fun press(){pressed=SystemClock.uptimeMillis();held=true;dragging=false;lastTouch=pressed}
    fun release(){held=false;dragging=false}
    fun drag(x:Float,y:Float,heroX:Double,heroY:Double) {
        if(!held)return
        val mag=hypot(x,y)
        if(mag<dead/100f)return
        val distance=(mag*sensitivity/100f).coerceIn(.06f,1f)*ToolRay.MAX_RANGE
        val ray=WorldPoint((x/mag*distance).toDouble(),(y/mag*distance).toDouble())
        locked=false
        vector=ray
        pinned=false
        point=WorldPoint(heroX+ray.x,heroY+ray.y)
        dragging=true
        lastTouch=SystemClock.uptimeMillis()
    }
    /** The upper surface remains a two-finger camera. A second camera
     * contact revokes use before either contact can complete a placement. */
    fun touch(e:MotionEvent,top:Float,offset:Boolean):Boolean {
        val i=e.actionIndex
        val id=e.getPointerId(i)
        fun sample(x:Float,y:Float) {
            pinned=true
            val tiles=if(lift==0){if(offset)1 else 0}else lift-1
            val py=if(tiles==0)y else (y-unit*tiles).coerceAtLeast(minOf(y,.5f*unit))
            point=WorldPoint.project(x,py,mx,my,cameraX,cameraY,unit)
            lastTouch=SystemClock.uptimeMillis()
            moved=moved || hypot(x-startX,y-startY)>.2f*unit
        }
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN,MotionEvent.ACTION_POINTER_DOWN -> if(e.getY(i)<top && unit>0f){
                if(finger>=0){finger=-1;direct=false;point=null;return false}
                locked=false
                finger=id;since=SystemClock.uptimeMillis()
                startX=e.getX(i);startY=e.getY(i);moved=false
                sample(startX,startY);direct=true
            }
            MotionEvent.ACTION_MOVE -> {
                val p=e.findPointerIndex(finger)
                if(p>=0)sample(e.getX(p),e.getY(p))
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_POINTER_UP -> if(id==finger){
                sample(e.getX(i),e.getY(i));finger=-1;direct=false
                return fire && !moved
            }
            MotionEvent.ACTION_CANCEL -> {finger=-1;direct=false;point=null}
        }
        return false
    }
    /** Direction and magnitude are independent from walking. A lock can
     * track a live WLD1 boss only. Rust evaluates timing, ammo, reach and walls. */
    fun resolve(base:MobileIntent,x:Double,y:Double,road:WaterRoad?,trigger:Boolean=false):MobileIntent {
        val w=road?.wild
        val tracking=locked && !direct && !dragging && !base.aimActive && w!=null && w[11]==boss && w[14] in 1..3
        val ray=vector
        val saved=if(dragging && ray!=null)WorldPoint(x+ray.x,y+ray.y) else point
        val follow=movement && !direct && !dragging && !base.aimActive && !tracking &&
            (abs(base.moveAxis)>.1 || abs(base.moveVerticalAxis)>.1) &&
            (saved==null || (!held && SystemClock.uptimeMillis()-lastTouch>=650))
        val manual=direct || dragging
        val target=when {
            tracking -> WorldPoint(w!![2]/16.0,w[3]/16.0)
            manual -> saved
            base.aimActive || follow -> null
            else -> saved
        }
        val dx=target?.let { it.x-x } ?: if(follow)base.moveAxis else base.aimX
        val dy=target?.let { it.y-y } ?: if(follow)base.moveVerticalAxis else base.aimY
        val length=hypot(dx,dy)
        val active=target!=null || base.aimActive || follow || held || trigger
        if(!active)return base
        val ax=if(length>.0001)dx/length else 1.0
        val ay=if(length>.0001)dy/length else 0.0
        val now=SystemClock.uptimeMillis()
        val use=trigger || (held && fire && (dragging || now-pressed>=125)) ||
            (direct && fire && now-since>=160) || (!manual && fire && base.mineRequested)
        val cursor=target ?: WorldPoint(x+ax*ToolRay.MAX_RANGE,y+ay*ToolRay.MAX_RANGE)
        return base.copy(aimX=ax,aimY=ay,aimActive=true,mineRequested=use,point=cursor,
            smart=smart && !(pinned && target!=null && !tracking),locked=tracking,aimStick=if(manual)null else base.aimStick)
    }
}

internal fun AureliaCursor.draw(b:LumenQuadBatch,input:MobileIntent,cx:Double,cy:Double,
    mx:Float,my:Float,u:Float,mode:Tile,cellX:Int?,cellY:Int?,valid:Boolean,tick:Long) {
    val point=input.point
    if(u<=0f)return
    val x=cellX ?: point?.column
    val y=cellY ?: point?.row
    val local=grid==1 && x!=null && y!=null
    if(local || grid==2 || grid==3 && mode!=Tile.AIR || grid==4 && mode==Tile.AIR){
        val l=if(local)x!!-3 else floor(cx-mx/u).toInt()
        val t=if(local)y!!-3 else floor(cy-my/u).toInt()
        val r=if(local)x!!+4 else ceil(cx+mx/u).toInt()
        val d=if(local)y!!+4 else ceil(cy+my/u).toInt()
        if(r-l in 1..192 && d-t in 1..192 && b.canFitScene(r-l+d-t+2)){
            val color=(opacity*255/100 shl 24) or 0x9cdcd7
            val left=mx+(l-cx).toFloat()*u;val top=my+(t-cy).toFloat()*u
            for(i in l..r){
                val a=mx+(i-cx).toFloat()*u
                b.rect(a,top,a+1f,my+(d-cy).toFloat()*u,color)
            }
            for(j in t..d){
                val a=my+(j-cy).toFloat()*u
                b.rect(left,a,mx+(r-cx).toFloat()*u,a+1f,color)
            }
        }
    }
    if(point==null || x==null || y==null || !b.canFitScene(18))return
    val fade=if(input.locked || input.mineRequested || input.aimHeld || held || direct ||
        SystemClock.uptimeMillis()-lastTouch<1600)255 else 125
    val hue=(fade shl 24) or when {
        !valid && mode!=Tile.AIR -> 0xff796a
        input.smart || input.locked -> 0xffcb72
        else -> 0x72fbe0
    }
    val sx=mx+((if(input.locked)point.x else x+.5)-cx).toFloat()*u
    val sy=my+((if(input.locked)point.y else y+.5)-cy).toFloat()*u
    val h=u*(if(input.locked).55f+.08f*sin((tick%48)*.131f) else .48f)
    val q=maxOf(1.2f,u*.043f)
    for(i in -1..1 step 2)for(j in -1..1 step 2){
        val a=sx+i*h;val d=sy+j*h
        val a1=sx+i*h*.51f;val d1=sy+j*h*.51f
        b.rect(minOf(a,a1)-q,d-q,maxOf(a,a1)+q,d+q,hue)
        b.rect(a-q,minOf(d,d1),a+q,maxOf(d,d1),hue)
    }
    val px=if(input.smart && cellX!=null)sx else mx+(point.x-cx).toFloat()*u
    val py=if(input.smart && cellY!=null)sy else my+(point.y-cy).toFloat()*u
    b.rect(px-q,py-q,px+q,py+q,hue)
    if(!valid && !input.smart)for(i in -3..3){
        val a=sx+u*i*.09f;val d=sy-u*i*.09f
        b.rect(a-q,d-q,a+q,d+q,0xffed817b.toInt())
    }
}
