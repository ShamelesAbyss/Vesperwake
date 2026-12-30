// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*
import kotlin.math.*

/** Main-thread cartography from confirmed frames only. No native sampling,
 * prediction, terrain generation, or serialized world state. The sheet and
 * the mini share one bounded survey for the lifetime of this Field. */
internal class NightChart(private val announce:(String)->Unit={}) {
    companion object {
        const val LIMIT=768
        const val ROCK=2
        const val WATER=3
        const val GRASS=4
        const val TRACK=5
        const val RADIUS=14
        private const val AIR=1
        private const val VOID=0
        val MARK_INK=0xffd898ff.toInt()
        private fun key(x:Int,y:Int)=(x.toLong() shl 32) or (y.toLong() and 0xffffffffL)
        private fun offset(x:Int,y:Int)=(x and 15) or ((y and 15) shl 4)
        private val colors=intArrayOf(0xff110f23.toInt(),0xff302546.toInt(),0xff986c82.toInt(),
            0xff59bbef.toInt(),0xff70d5aa.toInt(),0xffffc772.toInt())
    }

    private val sheets=LinkedHashMap<Long,ByteArray>(64,.75f,true)
    private val finds=LinkedHashMap<Long,NightStores.Location>()
    private val profile=IntArray(RADIUS*2+1)
    private val trace=IntArray(profile.size)
    @Volatile var card:TrailCard?=null
        private set
    private var session=0L
    private var epoch=Long.MIN_VALUE
    private var tick=Long.MIN_VALUE
    private var label=""
    private var home:NightStores.Location?=null
    private var pack:NightStores.Location?=null
    private var nest:NightStores.Location?=null
    private var claimedMouth:NightStores.Location?=null
    // Only a previously settled nest is a destination. No hidden forage
    // or proposed nest enters chart data. Never evict a session pin.
    fun nestLocation(sid:Long,point:NightStores.Location?) {
        if(sid<=0L || sid!=session)return
        nest=published(point)?.takeIf { it.label=="Nest" }
        updateLabel()
    }
    private fun published(location:NightStores.Location?)=location?.takeIf { NightHeading.inBounds(it) }
    private var target:Trailmark?=null
    private var pinHeading:NightHeading?=null
    private var markLabel:String?=null
    private var pins:List<Trailmark> = emptyList()
    private val waypoints=arrayOfNulls<NightWaypoint>(NightWaypoint.COUNT)
    private var observed=0L
    var following:NightWaypoint?=null; private set
    private var destination:NightStores.Location?=null
    var guidance:NightHeading?=null; private set
    private var survey:SiteSurvey?=null
    var fires:WayfirePage?=null; private set
    private var visibleStone:Drystone?=null
    // Only already charted, light-gated marks from the current frame.
    // A player can leave to upgrade a tool without remembering a coordinate.
    val cairn:Drystone? get()=visibleStone?.takeIf { cell(it.x,it.y)!=VOID }
    fun cairnSlot(mark:Drystone):Int? {
        if(!ready || mark!==cairn)return null
        return waypoints.firstOrNull { it?.x==mark.x && it.y==mark.y }?.slot
            ?: waypoints.indexOfFirst { it==null }.takeIf { it>=0 }
    }
    fun pinCairn(mark:Drystone):NightWaypoint? {
        val free=cairnSlot(mark) ?: return null
        return pin(free,mark.x,mark.y)
    }
    // Three affliction notes and one workshop. Only ink a cell the Hero
    // actually visited. Keep a selected bearing stationary until released.
    private val traces=arrayOfNulls<NightHeading>(4)
    val fieldNotes get()=traces.filterNotNull()
    private fun observeTraces(road:WaterRoad?) {
        for(i in traces.indices) {
            val note=traces[i] ?: continue
            if(cell(note.x,note.y)==VOID) {
                if(guidance===note)guidance=null
                traces[i]=null
            }
        }
        if(road==null || !road.expedition || road.session!=session || session<=0L)return
        if(cell(x,y)!=TRACK)return
        // The new survey can see a room from a long way off. Neither its
        // walls nor its inhabitants disclose a route through unexplored rock.
        val room=road.understory
        if(room!=null && x==room.x && y==room.floor-1) {
            val visit=traces[3]
            if(visit==null || guidance!==visit && (visit.x!=x || visit.y!=y))
                traces[3]=NightHeading("Thimblewick visit",'T',x,y,0xffffb68c.toInt())
        }
        val p=road.wild ?: return
        if(!SeamGarden.present(p) || p[25] !in 0..60)return
        val i=when {
            SeamGarden.contested(p)->2
            SeamGarden.echo(p)->0
            else->1
        }
        val prior=traces[i]
        if(prior!=null && (guidance===prior ||
            abs(x-prior.x)<=5 && abs(y-prior.y)<=4))return
        traces[i]=when(i) {
            0->NightHeading("Violet trace",'V',x,y,0xffd697ff.toInt())
            1->NightHeading("Golden trace",'G',x,y,0xffffb948.toInt())
            else->NightHeading("Contested ground",'X',x,y,0xffff8ec2.toInt())
        }
    }
    private val signs=FieldSigns()
    private var seam=Int.MIN_VALUE
    private var wheel=Int.MIN_VALUE
    var clue:SiteClue?=null; private set
    val notes get()=survey
    // Transient bearings only. A pennant never enters the surveyed rectangle,
    // hit plane, remembered marker set, pin list or persistent directions.
    private var pennants:List<HorizonMark> = emptyList()
    fun pennant(lead:SiteClue)=pennants.firstOrNull { it.slot==lead.code-'1' && kotlin.math.abs(it.x-x)<=110 }
    private fun signal(lead:SiteClue):String? {
        val mark=pennant(lead) ?: return null
        if(mark.known)return null
        return when {
            mark.x==x && (mark.slot==1 || mark.slot==7) -> "Shaft below"
            mark.x==x -> "At the flag"
            mark.x<x -> "Flag W"
            else -> "Flag E"
        }
    }
    val clueBearing get()=if(clue!=null)label else null
    fun followClue(source:SiteSurvey,lead:SiteClue):Boolean {
        if(!ready || survey!==source || sites.any { it.code==lead.code }) return false
        follow(null)
        clue=lead
        updateLabel()
        return true
    }
    private fun leadColumn(lead:SiteClue)=when(lead) {
        SiteClue.SEAM -> seam
        SiteClue.WHEEL -> wheel
        else -> Int.MIN_VALUE
    }
    fun clueText(lead:SiteClue):String {
        val mark=pennant(lead)
        if(mark!=null && !mark.known) {
            val distance=kotlin.math.abs(mark.x-x)
            val line=when {
                distance==0 && (mark.slot==1 || mark.slot==7) -> "The forked flag marks a shaft here. Leave a way back up."
                distance==0 -> "You are beneath the forked flag."
                distance<=12 -> "The forked flag is close to the "+if(mark.x<x)"west." else "east."
                else -> "A forked flag is visible to the "+if(mark.x<x)"west." else "east."
            }
            return line+" "+lead.note
        }
        val column=leadColumn(lead)
        val hint=when {
            column==Int.MIN_VALUE -> signs.advice(lead,x)
            column==x -> "The River guide marks this column. "
            column<x -> "The River guide points west. "
            else -> "The River guide points east. "
        }
        return hint+lead.note
    }
    private fun trailLabel(lead:SiteClue):String {
        signal(lead)?.let { return it }
        val column=leadColumn(lead)
        return when {
            column==Int.MIN_VALUE -> signs.label(lead,x)
            column==x -> lead.short+" HERE"
            column<x -> lead.short+" W"
            else -> lead.short+" E"
        }
    }
    // The Rust site footprint is the arrival authority. A survey address
    // is the ground block, usually one row below the player's map tile.
    fun compass(point:NightHeading)=if(point===currentSite)point.code+" HERE" else point.compass(x,y)
    fun directions(point:NightHeading)=if(point===currentSite)point.title+" · here" else point.directions(x,y)
    fun spoken(point:NightHeading)=if(point===currentSite)point.title+", here." else point.spoken(x,y)
    val tracksSites get()=survey!=null
    val sites get()=survey?.places.orEmpty()
    val currentSite get()=survey?.current
    class Discovery(val title:String,val start:Long) {
        val banner="Mapped · $title"
    }
    private var arrival:Discovery?=null
    fun discovery(sid:Long,time:Long)=arrival?.takeIf { sid==session && time-it.start in 0L..249L }
    fun waypoint(slot:Int)=waypoints.getOrNull(slot)
    fun follow(slot:Int?) {
        if(slot!=null && waypoint(slot)==null) return
        clue=null
        following=slot?.let(::waypoint)
        destination=null
        guidance=following?.heading
        updateLabel()
    }
    /** Only accept the actual object from this Field's latest destination
     * observation. Navigation never submits a command or sets a trailmark. */
    fun guideTo(point:NightStores.Location):Boolean {
        if(!ready || (point!==home && point!==pack && point!==nest && point!==claimedMouth)) return false
        val aim=NightHeading.location(point) ?: return false
        clue=null
        following=null
        destination=point
        guidance=aim
        updateLabel()
        return true
    }
    /** The paused journal and chart share one Camp publication. Spawn is
     * still a map target, but never a built home. NightMap needs the exact
     * heading selected here to frame the destination without adding a pin. */
    fun followHome(session:Long,live:WaterRoad?,point:NightStores.Location):NightHeading? {
        if(session<=0L || session!=this.session || live==null || live.session!=session || !live.expedition ||
            point!==home || (point.label!="Home" && point.label!="Repair home"))return null
        val roots=live.roots?.p ?: return null
        val wild=live.wild ?: return null
        // A call can own the arena before the first attack warning.
        if(roots.size!=28 || roots[0]!=RootsPanel.QUERY || roots[7] !in 1..100 ||
            wild.size!=28 || wild[0]!=0x574c4431 || wild[14]!=0 || wild[26]==90)return null
        return if(guideTo(point))guidance else null
    }
    /** Accept only the exact address from this session's public survey. */
    fun guideToSite(point:NightHeading):Boolean {
        if(!ready || sites.none { it===point } && fires?.bearings?.any { it===point }!=true &&
            traces.none { it===point }) return false
        clue=null
        following=null
        destination=null
        guidance=point
        updateLabel()
        return true
    }
    private fun observeSites(next:SiteSurvey,time:Long) {
        val prior=survey
        survey=next
        signs.survey(x,next)
        val lead=clue
        if(lead!=null && next.places.any { it.code==lead.code }) clue=null
        val active=guidance
        if(active!=null && active.code in '1'..'9' && next.places.none { it===active }) guidance=null
        // On reopen the first page is the baseline, never a list of new arrivals.
        if(prior==null) return
        val added=next.mask and prior.mask.inv()
        if(added==0) return
        val title=if(Integer.bitCount(added)>1) "${Integer.bitCount(added)} new sites" else
            next.places.first { it.code=='1'+Integer.numberOfTrailingZeros(added) }.title
        arrival=Discovery(title,time)
        announce("Mapped $title. Open the map and choose Guide for a bearing.")
    }
    fun erase(slot:Int) {
        if(slot !in waypoints.indices) return
        waypoints[slot]=null
        if(following?.slot==slot) follow(null)
    }
    fun pin(slot:Int,hit:NightHits,pixel:Int):NightWaypoint? {
        if(hit.source!==this || hit.revision!=observed || pixel !in hit.cells.indices) return null
        val where=hit.cells[pixel]
        if(where==Long.MIN_VALUE) return null
        return pin(slot,(where shr 32).toInt(),where.toInt())
    }
    fun pin(slot:Int,tx:Int,ty:Int):NightWaypoint? {
        if(slot !in waypoints.indices || !NightHeading.inBounds(tx,ty) ||
            cell(tx,ty)==VOID) return null
        // A second tap on the same point recalls it instead of covering it.
        val point=waypoints.firstOrNull { it?.x==tx && it.y==ty } ?: NightWaypoint(slot,tx,ty)
        waypoints[point.slot]=point
        follow(point.slot)
        return point
    }
    private fun markHeading(mark:Trailmark)=NightHeading("Trailmark ${mark.id}",'M',mark.x,mark.y,MARK_INK)
    fun markSpoken(mark:Trailmark):String {
        val focus=if(mark==target)"Highlighted. " else ""
        return focus+markHeading(mark).spoken(x,y)+" Center map."
    }

    private fun updateLabel() {
        // A different nearest pack or cairn ends the bearing, never retargets it.
        // Equal fresh reports retain the selected point.
        if(destination!=null && destination!=home && destination!=pack && destination!=nest && destination!=claimedMouth) {
            destination=null
            guidance=null
        }
        label=clue?.let(::trailLabel) ?: guidance?.let(::compass) ?: markLabel ?: "X $x"
    }
    var x=0; private set
    var y=0; private set
    var region=""; private set
    var depth:Int?=null; private set
    var miniEnabled=true
    val ready get()=sheets.isNotEmpty()
    val sheetCount get()=sheets.size
    val landmarks get()=finds.values
    val flags get()=pins
    val destinations get()=listOfNotNull(home,pack,nest,claimedMouth)
    val bearing get()=target

    fun stores(stores:NightStores) {
        if(stores.session!=0L && stores.session!=session)return
        home=published(stores.home)
        pack=published(stores.dropped)
        claimedMouth=published(stores.claimed?.mouth)
        updateLabel()
    }

    fun cell(x:Int,y:Int):Int=sheets[key(x shr 4,y shr 4)]?.get(offset(x,y))?.toInt() ?: VOID

    /** Omit the padding outside the display, looking no further than ten
     * columns. Stop at the first solid face and collapse ore into rock. */
    fun observe(sid:Long,time:Long,px:Double,py:Double,revision:Long,
                left:Int,top:Int,cols:Int,rows:Int,cells:IntArray,geology:ByteArray?,
                light:PrismaVisibilityMask?,strata:StrataSlice?,landmark:FieldLandmark?,
                marks:List<Trailmark>,focused:Int?,road:WaterRoad?,biome:Biome,
                spanX:Float,spanY:Float,watch:WayfirePage?=null,stone:Drystone?=null) {
        visibleStone=null
        if(cols !in 1..16384 || rows !in 1..16384 || cols*rows !in 1..16384 ||
            cells.size<cols*rows || !px.isFinite() || !py.isFinite() ||
            px !in -1_000_096.0..1_000_096.0 || py < -NightHeading.VERTICAL || py >= NightHeading.VERTICAL ||
            !spanX.isFinite() || !spanY.isFinite() || spanX<2f || spanY<2f) return
        val cx=floor(px).toInt()
        val cy=floor(py).toInt()
        if(cx-left !in 0 until cols || cy-top !in 0 until rows) return
        if(sid!=session || time<tick) {
            card=null
            sheets.clear(); finds.clear()
            waypoints.fill(null)
            following=null
            destination=null
            guidance=null
            survey=null
            pennants=emptyList()
            fires=null
            clue=null
            seam=Int.MIN_VALUE; wheel=Int.MIN_VALUE
            signs.clear()
            traces.fill(null)
            arrival=null
            home=null; pack=null; nest=null; claimedMouth=null
            session=sid
        }
        val mark=stone?.takeIf { road?.session==sid && road.expedition && it.stage!=6 && it.stage!=9 &&
            it.x-left in 0 until cols && it.y-top in 0 until rows }
        visibleStone=mark
        val nearby=watch?.takeIf { road?.session==sid && road.expedition }
        if(fires!==nearby){
            fires=nearby
            val current=guidance
            if(current?.code=='F' && nearby?.bearings?.contains(current)!=true) {
                guidance=null
                updateLabel()
            }
        }
        val next=road?.sites?.takeIf { road.session==sid && road.expedition }
        // Direction only. No y position, map ink, marker or hit target
        // comes from these public River hints. Reject cross-session pages.
        val river=if(next!=null)road?.scenery?.river else null
        val visible=if(next!=null && road!!.surfaceVisible(py))road.landmarks else emptyList()
        var changed=visible!==pennants
        pennants=visible
        if(river!=null && river.size==28 && river[0]==RootsPanel.QUERY && river[9] in 1..4 &&
            river[15] in -65536..65535 && river[21] in -65536..65535) {
            changed=changed || seam!=river[21] || wheel!=river[15]
            seam=river[21]
            wheel=river[15]
        }
        if(ready && !changed && (next==null || next===survey) && cx==x && cy==y && focused==target?.id && marks===pins &&
            time>=tick && time-tick<if(revision==epoch)24L else 5L) return
        // Cache the same straight-line bearing as the chart. HERE means
        // the observed cell, never a claim of safe footing or a walkable route.
        val focus=marks.firstOrNull { it.id==focused }
        if(focus!=target || cx!=x || cy!=y) {
            val heading=if(focus==target)pinHeading else focus?.let(::markHeading)
            pinHeading=heading
            markLabel=if(heading==null || focus==null)null else {
                val bearing=heading.compass(cx,cy)
                val numbered="M${focus.id}"+bearing.drop(1)
                // Long-running sessions can have ten-digit ids. Keep the
                // bearing legible here and the full number on the map.
                if(numbered.length<=13)numbered else bearing
            }
        }
        x=cx; y=cy
        observed++
        tick=time
        epoch=revision
        region=if(road?.expedition==true) road.region else
            if(biome==Biome.LANTERNFEN) "Lanternfen" else "Vitrial Steppe"
        val column=if(strata==null) -1 else x-strata.first
        depth=if(strata!=null && column in 0 until strata.columns)
            (y-strata.elevation(column)+1).coerceAtLeast(0) else null
        pins=marks
        target=focus
        if(next!=null && next!==survey) observeSites(next,time)
        val signsRoad=road?.takeIf { next!=null }
        if(signsRoad!=null) signs.lowVane(x,signsRoad.lowVaneOffset)
        // Values from pages already published to the HUD take precedence.
        road?.roots?.let { panel ->
            if(panel.page==6) home=published(NightStores.from(null,panel.p,null,null).home)
            if(panel.page==3) pack=published(NightStores.from(panel.p,null,null,null).dropped)
        }
        val rx=min(10,(spanX/2-1).toInt())
        val ry=min(6,(spanY/2-1).toInt())
        val minX=max(x-rx,left); val maxX=min(x+rx,left+cols-1)
        val minY=max(y-ry,top); val maxY=min(y+ry,top+rows-1)
        val start=(y-top)*cols+x-left
        fun clear(dx:Int,dy:Int):Boolean {
            val steps=max(abs(dx),abs(dy))
            for(i in 1 until steps) {
                val mx=(dx*i+if(dx<0) -steps/2 else steps/2)/steps
                val my=(dy*i+if(dy<0) -steps/2 else steps/2)/steps
                if(cells[start+my*cols+mx]!=Tile.AIR.ordinal) return false
            }
            return true
        }
        for(v in (minY shr 4)..(maxY shr 4)) for(u in (minX shr 4)..(maxX shr 4)) {
            val k=key(u,v)
            var bytes=sheets[k]
            val baseX=u*16; val baseY=v*16
            for(j in max(minY,baseY)..min(maxY,baseY+15)) {
                for(i in max(minX,baseX)..min(maxX,baseX+15)) {
                    val idx=(j-top)*cols+i-left
                    val distance=max(abs(i-x),abs(j-y))
                    if(distance>2 && light!=null && (idx>=light.size || !light.isLit(idx))) continue
                    if(!clear(i-x,j-y)) continue
                    if(signsRoad!=null && j==signsRoad.surfaceRow && distance<=2 && geology!=null &&
                        idx<geology.size && j>=y) {
                        signs.face(i,j,geology[idx].toInt() and 255)
                    }
                    if(bytes==null) {
                        if(sheets.size>=LIMIT) sheets.remove(sheets.keys.first())
                        bytes=ByteArray(256)
                        sheets[k]=bytes
                    }
                    val off=offset(i,j)
                    val tile=cells[idx]
                    val value=when {
                        i==x && j==y -> TRACK
                        tile==Tile.MOSS.ordinal -> GRASS
                        tile!=Tile.AIR.ordinal -> ROCK
                        bytes[off].toInt()==TRACK -> TRACK
                        geology?.getOrNull(idx)?.toInt()==8 -> WATER
                        else -> AIR
                    }
                    bytes[off]=value.toByte()
                }
            }
        }
        observeTraces(road)
        updateLabel()
        if(landmark!=null && abs(landmark.x-x)<=1 && abs(landmark.y-y)<=1 &&
            cell(landmark.x,landmark.y)!=VOID && (light==null ||
                ((landmark.y-top)*cols+landmark.x-left).let { it in 0 until light.size && light.isLit(it) })) {
            val k=key(landmark.x,landmark.y)
            if(k !in finds && finds.size>=32) finds.remove(finds.keys.first())
            finds[k]=NightStores.Location(landmark.kind.title,landmark.x,landmark.y)
        }
        // Cache a profile so idle frames are allocation free.
        for(n in profile.indices) {
            profile[n]=0; trace[n]=0
            for(r in 0..12) {
                val dy=if(r%2==0) -(r/2) else (r+1)/2
                val tile=cell(x+n-RADIUS,y+dy)
                if(tile==TRACK && trace[n]==0) trace[n]=dy+7
                if(tile in ROCK..GRASS && profile[n]==0) profile[n]=(tile shl 8) or (dy+7)
            }
        }
        val prior=card
        if(sid>0 && (prior==null || time-prior.tick>=120))
            card=TrailCard.capture(this,sid,time)
    }

    /** Local relief and breadcrumb trail. Never borrow the HUD reserve.
     * At most 5 border + 58 samples + 2 player + 4 flag + 11 inked
     * glyphs. A chosen guide replaces the flag with a two-quad point. */
    fun mini(batch:LumenQuadBatch,atlas:LumenUiAtlas?,right:Float,top:Float,scale:Float,
             room:Float,height:Float,noticeSpace:FieldNoticeSpace?=null) {
        if(!miniEnabled || !ready || room<110*scale || height<top+235*scale ||
            batch.maxQuads-batch.count<400 || !batch.canFitScene(80) || scale<=0f) return
        // Compress the margin and sample pitch, never the surveyed range.
        val compact=room<180*scale || height<550*scale
        val left=right-(if(compact)94f else 100f)*scale
        val bottom=top+(if(compact)56f else 59f)*scale
        val s=(if(compact)2.75f else 3f)*scale
        val midX=(left+right)*.5f
        val midY=top+(if(compact)22f else 23f)*scale
        noticeSpace?.reserve(left,top,right,bottom)
        FieldCaption.enamel(batch,left,top,right,bottom,scale,FieldCaption.GOLD,0,226)
        for(n in profile.indices) {
            val xx=midX+(n-RADIUS)*s
            val v=profile[n]
            if(v!=0) {
                val yy=midY+((v and 255)-7)*s
                batch.rect(xx-s*.5f,yy,xx+s*.5f,yy+s,colors[v ushr 8])
            }
            if(trace[n]!=0) {
                val yy=midY+(trace[n]-7)*s
                batch.rect(xx-scale,yy-scale,xx+scale,yy+scale,colors[TRACK])
            }
        }
        val point=guidance
        val active=point ?: if(clue==null)pinHeading else null
        if(active!=null && active!==currentSite && (active.x!=x || active.y!=y)) {
            // Clip the ray to the relief's edge without skewing the bearing.
            val dx=(active.x-x).toFloat()
            val dy=(active.y-y).toFloat()
            val trim=max(1f,max(abs(dx)/RADIUS,abs(dy)/6f))
            val xx=midX+s*dx/trim
            val yy=midY+s*dy/trim
            if(point!=null) {
                batch.rect(xx-3*scale,yy-3*scale,xx+3*scale,yy+3*scale,colors[0])
                batch.rect(xx-2*scale,yy-2*scale,xx+2*scale,yy+2*scale,point.color)
            } else {
                // Lilac, like the map. Fly the pennant away from the
                // player so a mark one cell away still has a distinct shape.
                val l=if(dx<0)xx-4*scale else xx
                batch.rect(xx-1.5f*scale,yy-3*scale,xx+1.5f*scale,yy+3*scale,colors[0])
                batch.rect(l,yy-2*scale,l+4*scale,yy+scale,colors[0])
                batch.rect(l,yy-3*scale,l+4*scale,yy-.5f*scale,MARK_INK)
                batch.rect(xx-.75f*scale,yy-3*scale,xx+.75f*scale,yy+2*scale,FieldCaption.PEARL)
            }
        }
        batch.rect(midX-s,midY-scale,midX+s,midY+scale,-1)
        batch.rect(midX-scale,midY-s,midX+scale,midY+s,-1)
        if(atlas!=null) {
            val size=min(11f,(right-left-8*scale)/scale/atlas.measureWidth(label,1f).coerceAtLeast(1f))
            batch.text(atlas,label,midX-atlas.measureWidth(label,size*scale)*.5f,bottom-13*scale,
                size*scale,active?.color ?: FieldCaption.PEARL)
        }
    }

    data class Viewport(val x:Int,val y:Int,val step:Float)
    fun fit(width:Int,height:Int):Viewport {
        var a=x; var b=x; var c=y; var d=y
        fun add(i:Int,j:Int) { a=min(a,i); b=max(b,i); c=min(c,j); d=max(d,j) }
        for(k in sheets.keys) {
            val tx=(k shr 32).toInt()*16; val ty=k.toInt()*16
            add(tx,ty); add(tx+15,ty+15)
        }
        for(pin in pins) add(pin.x,pin.y)
        for(pin in waypoints) if(pin!=null) add(pin.x,pin.y)
        for(pos in destinations) add(pos.x,pos.y)
        for(site in sites) add(site.x,site.y)
        for(pos in landmarks) add(pos.x,pos.y)
        return Viewport((a+b)/2,(c+d)/2,max(.125f,max((b-a+2f)/(width-20),(d-c+2f)/(height-20))))
    }

    /** Small pixel map for the paused Android dialog. At overview scale,
     * select the most useful sample per pixel regardless of traversal order. */
    fun pixels(width:Int,height:Int,view:Viewport,hit:NightHits?=null,letterScale:Int=1):IntArray {
        require(width in 32..512 && height in 32..320 && view.step>=.0625f)
        hit?.prepare(width,height,this,observed)
        val values=ByteArray(width*height)
        val result=IntArray(width*height)
        val size=max(1,ceil(1f/view.step).toInt())
        fun sx(i:Int)=width/2+((i-view.x)/view.step).roundToInt()
        fun sy(j:Int)=height/2+((j-view.y)/view.step).roundToInt()
        for((k,page) in sheets) {
            val tx=(k shr 32).toInt()*16; val ty=k.toInt()*16
            if(sx(tx)>=width+size || sx(tx+15)<-size || sy(ty)>=height+size || sy(ty+15)<-size) continue
            for(i in page.indices) {
                val v=page[i]
                if(v.toInt()==VOID) continue
                val wx=tx+(i and 15)
                val wy=ty+(i shr 4)
                val l=sx(wx)-size/2
                val t=sy(wy)-size/2
                for(row in max(0,t) until min(height,t+size)) {
                    for(col in max(0,l) until min(width,l+size)) {
                        val off=row*width+col
                        if(v>values[off]) {
                            values[off]=v
                            if(hit!=null) hit.cells[off]=key(wx,wy)
                        }
                    }
                }
            }
        }
        for(i in values.indices) {
            val v=values[i].toInt()
            result[i]=if(v==VOID && i%width%16==0 && i/width%16==0) 0xff473957.toInt() else colors[v]
        }
        fun dot(i:Int,j:Int,color:Int) {
            if(i in 0 until width && j in 0 until height) result[j*width+i]=color
        }
        fun marker(i:Int,j:Int,r:Int,color:Int,cross:Boolean=false) {
            val xx=sx(i); val yy=sy(j)
            for(dx in -r..r) for(dy in -r..r) {
                val n=abs(dx)+abs(dy)
                if(n<=r) dot(xx+dx,yy+dy,if(n==r || cross && dx*dy!=0) colors[0] else color)
            }
        }
        for(loc in landmarks) marker(loc.x,loc.y,3,0xff8fead9.toInt())
        // Ink stays below sites, flags and the player. No effect on the
        // terrain hit plane that drives direct waypoint placement.
        for(note in traces) if(note!=null) {
            val xx=sx(note.x)
            val yy=sy(note.y)
            if(note.code=='T') {
                // Mallow’s bowl. Keep the dark rim readable on soil and water.
                for(d in -3..3) {
                    dot(xx+d,yy-1,colors[0])
                    dot(xx+d,yy,colors[0])
                    if(abs(d)<=2) {
                        dot(xx+d,yy+1,colors[0])
                        dot(xx+d,yy,note.color)
                    }
                }
                for(d in -1..1) {
                    dot(xx+d,yy+1,note.color)
                    dot(xx+d,yy+2,colors[0])
                }
                dot(xx,yy-2,note.color)
                dot(xx+1,yy-3,note.color)
                continue
            }
            for(d in -3..3) {
                dot(xx+d,yy+d,colors[0])
                dot(xx+d,yy-d,colors[0])
            }
            for(d in -2..2) {
                if(note.code!='G')dot(xx+d,yy+d,note.color)
                if(note.code!='V')dot(xx+d,yy-d,note.color)
            }
        }
        for(site in sites) marker(site.x,site.y,5,site.color)
        home?.let { marker(it.x,it.y,5,0xffffd373.toInt()) }
        nest?.let { marker(it.x,it.y,4,0xff94ebce.toInt()) }
        claimedMouth?.let { marker(it.x,it.y,4,NightHeading.CAIRN_INK) }
        pack?.let { marker(it.x,it.y,5,0xffff8f92.toInt()) }
        for(pin in pins) marker(pin.x,pin.y,if(pin==target) 5 else 3,MARK_INK)
        fun pennant(pin:NightHeading) {
            val xx=sx(pin.x)
            val yy=sy(pin.y)
            if(xx !in 0 until width || yy !in 0 until height) return
            val scale=letterScale.coerceIn(1,when { height>=46 -> 3; height>=36 -> 2; else -> 1 })
            val w=3*scale+4
            val h=5*scale+4
            val top=if(yy<h+4) yy+4 else yy-3-h
            val left=if(xx+w<width) xx+1 else xx-w
            val color=pin.color
            val glyph=pin.glyph
            for(i in min(yy,top)..max(yy,top+h-1)) dot(xx,i,color)
            for(i in 0 until w) for(j in 0 until h) {
                val ink=i==0 || i==w-1 || j==0 || j==h-1 ||
                    i in 2 until w-2 && j in 2 until h-2 &&
                    glyph and (1 shl (14-(j-2)/scale*3-(i-2)/scale))!=0
                dot(left+i,top+j,if(ink) colors[0] else color)
            }
        }
        for(pin in waypoints) if(pin!=null && pin!=following) pennant(pin.heading)
        guidance?.let(::pennant)
        if(ready) marker(x,y,4,-1,true)
        if(hit!=null) for(dir in intArrayOf(-1,1)) for(d in 5..7) {
            dot(width/2+dir*d,height/2,0xffffdda8.toInt())
            dot(width/2,height/2+dir*d,0xffffdda8.toInt())
        }
        return result
    }
}
