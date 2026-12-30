// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.*
import com.shamelessabyss.vesperwake.core.MobileIntent
import com.shamelessabyss.vesperwake.core.RainWindow

// WLD1 display ids 4..43 follow the two GENESIS species in each
// treatment row. Dot is transparent, # coat, + markings, @ ink, * eye.
// One-time row run encoding keeps a whole silhouette under 44 quads.
private class FieldAnimal(val name:String, val rig:Int, val tint:Int, bitmap:String) {
    val rows=bitmap.split('/')
    val width=rows.maxOf { it.length }
    val strokes=buildList {
        for((y,row) in rows.withIndex()) {
            var l=0
            while(l<row.length){
                var r=l+1
                while(r<row.length && row[r]==row[l])r++
                if(row[l]!='.')add(l or (r shl 4) or (y shl 8) or (row[l].code shl 12))
                l=r
            }
        }
    }.toIntArray()
}
internal fun localSpecies(kind:Int):String?=fauna.getOrNull(kind-4)?.name

internal fun trailRegionName(regionId:Int)=when(regionId){
    1->"Lanternfen";2->"Windgrass";3->"Cloudpine";4->"Rimepeak"
    5->"Sunscar";6->"Vitrial Steppe";7->"Dreadtide";8->"Auroral Sea"
    9->"Rootlands";10->"Sporewood";11->"Hollow Deeps";12->"Crystal Vault"
    13->"Buried Ages";14->"Abyssal Crust";15->"Infernum";16->"Cloudgardens";17->"Zephyr Isles";18->"Empyrean Cities";19->"Thunderwreath";20->"Astral Frontier"
    21->"Flooded Clay Chambers";22->"Unstable Sand Galleries";23->"Deep Crystal Shale"
    else->"Continental"
}

private val fauna=arrayOf(
    FieldAnimal("Orbit ray",1,0x8496f6,".......+/......++#/....#####+/..#####*##/++#..####/......#+/.......+"),
    FieldAnimal("Void wyrm",1,0x784797,".#........+/..#....+#@##/..##...###*##/...##.##..@@/#..#####/####..+#"),
    FieldAnimal("Cloud manta",1,0x84c2c8,".....+++../....++####/...######@#/##+#####*##/...######@#/....++####/.....+++"),
    FieldAnimal("Needle kite",1,0x53a6aa,"....+...+/.+..##.##/..+#####/..###*##++++/##.##.../..#.#+"),
    FieldAnimal("Relay swift",1,0xe0a267,"..+#/+..###../.#####@#+/..##+#*/.#...##/+.....+#"),
    FieldAnimal("Gale wyvern",1,0x85ac91,"..+....+/..##..##.+/..#####.###/..#######*##/##.##.@@..+/.##..##/....+#"),
    FieldAnimal("Choir finch",1,0xe8b560,"......+/....####/..####*#+/++##++++/..###++/...#.#"),
    FieldAnimal("Spire dragon",1,0xb27858,".......+.+/..+...####/..#+.##*##/.#######.+/##+##++/...#.#/..@@.@@"),
    FieldAnimal("Static moth",1,0xb89cef,"++.....++/##+.+.+##/.###*###/..#+@+#/.##.#.##/.+..#..+"),
    FieldAnimal("Coil hawk",1,0x9598d6,"...+/.+.##/..####.##/.+#####*#+/..##++#/+##..@@/.+"),
    FieldAnimal("Lantern skate",2,0x53bdaa,".....++../...##++##/++######*+/...##++##/.....++"),
    FieldAnimal("Reef eel",2,0x52a298,".+......###/.##....###*#+/..##.##+..@@/...####/....++"),
    FieldAnimal("Echo whale",2,0x687ac4,"#.#......++/.##..#######/..########*##/...##+#######/.....##+++++/......#"),
    FieldAnimal("Trench leviathan",2,0x7d6a9b,"...+..+...+/##.#+.#+.###/.#########*##/##.@@#@##...+/.....#..####/.........++"),
    FieldAnimal("Candle frog",0,0x82c558,".....+./....+##/..##.#*#/.#####++/###.#++/.@@..@@"),
    FieldAnimal("Bog heron",0,0x75a8ad,"......++/....###*#++/......+#/.....++/..#####/#####+/.###++/..@.@/..@..@/..@@.@@"),
    FieldAnimal("Mirror moth",1,0xb569a1,".+......+/.##.++.##/+#++##++#+/.##.##.##/..++##++/.#..@@..#"),
    FieldAnimal("Shard jackal",0,0xc46774,"+......+.+/.#..+..###/.+#######*##/..##@##.++/..#..##/..@@..@@"),
    FieldAnimal("Dune hare",0,0xf1b16f,"...#+.#+/....##+/....####/..###.*#+/+####++/.##..#/.+++..++"),
    FieldAnimal("Veil asp",0,0xda8e51,".......++/......##*#+/......###/..####.+#/##...###+/.++##@@"),
    FieldAnimal("Snow goat",0,0xcee0ec,".....@..@/.....@.@/....+####/.######*#+/######..+/.####/.@..@/.@@.@@"),
    FieldAnimal("Rime lynx",0,0x7ea9c4,".......@.@/..+...####/.######*#+/####@##++/.#@.#@./.@..@/@@..@@"),
    FieldAnimal("Banner deer",0,0xb87656,"......+..+/......+#++/........#/......###*+/.++....##/.#######/####+#./.#...#/..@..@/..@..@@"),
    FieldAnimal("Grass wolf",0,0x73815d,".......#.#/......####/..######*#+/.##+##..++/##.#...#/#.@@..@@"),
    FieldAnimal("Tuft owl",1,0xac8260,"..#...#/..#####/###*@*###/+###++##+/..#+++#/..#####/..@...@"),
    FieldAnimal("Briar bear",0,0x975d50,"..###.##.#/.#########/#####+##*##/######..++/.#####+/.#..##/.@@.@@"),
    FieldAnimal("Bark vole",0,0xc18b66,"......#/....###/...####*+/..##+++/##.@@.@@"),
    FieldAnimal("Snare grub",0,0xc98d66,"..##..##/##++##++##/#@##@###*#+/.@..@..@"),
    FieldAnimal("Veil snail",0,0xbe7dda,"...+++...*/..#####.#/..#+###.#/..####++#/++######+/+++++++"),
    FieldAnimal("Bloom crawler",0,0xc173a5,"..+..+..+/..#+.#+.##/.########*#/.+#++#++#/.@..@..@"),
    FieldAnimal("Prism bat",1,0x809aef,".++....++/####..####/#+.####.+#/#..#**#..#/.+.@##@.+/....##"),
    FieldAnimal("Geode crab",0,0x8096c2,"##.....##/+#.+++.+#/.###*###/.#++@@+#/..#####/.@.@.@.@"),
    FieldAnimal("Hollow bat",1,0x9585a4,"...#..#/.########/##.#**#.##/#..####..#/.#..##..#"),
    FieldAnimal("Gloom spider",0,0x846394,"....###/.@.#####.@/..###**##/.@.@##@.@/@..@..@..@"),
    FieldAnimal("Script beetle",0,0xe2ad50,".....#..#/..++++##/.#++@@#*#/..++##+#/.@..@.@"),
    FieldAnimal("Vault sentinel",0,0xb68b52,"...++/..####/..@++@/####*###/#.++++.#/@.####.@/..@..@/.@@..@@"),
    FieldAnimal("Cinder mite",0,0xd37447,"...+..+/..##.##/.##+##*#/.#++++#/@.@..@.@"),
    FieldAnimal("Slag worm",0,0xe17044,".......##/..##..##*#+/.##+###+/##@#@#@+/..+++++"),
    FieldAnimal("Ash salamander",0,0xbb644a,".......++/#....###*#/..####+++/##.#+#.#/..@@..@@"),
    FieldAnimal("Kiln demon",0,0xcb5a47,".+....+/.##..##/..####/..#**#/###++###/#.#++#.#/+.####.+/..@..@/.@@..@@")
)

/** Immutable per published frame. The Rust v1 contract owns all decisions. */
internal class WaterRoad(private val a:IntArray, val session:Long,val wild:IntArray?=null,
                        val scenery:RootsPanel?=null,sites:SiteSurvey?=null,
                        val ember:EmberWindow?=null,
                        val landmarks:List<HorizonMark> = emptyList(),val house:Homestead?=null,
                        val nightjar:Nightjar?=null,val chandelier:Chandelier?=null,val comb:Cindercomb?=null,
                        val velvet:Velvetdeep?=null,val echo:Echohover?=null,val choir:Chorusglass?=null,val belfry:Belfry?=null,
                        val understory:Understory?=null) {
    // Keep scenery and river telemetry on screen during combat. Only the
    // action surface changes ownership while the boss controls the strip.
    val sites=if(wild?.getOrNull(24)==3)sites?.convergence else sites
    val roots=scenery?.takeIf { wild==null || wild[14]==0 }
    init { require(a.size==28) }
    fun matches(sid:Long,words:IntArray)=session==sid && a.contentEquals(words)
    val verb=a[0]
    val revision=a[1]
    private fun has(bit:Int)=a[2] and bit != 0
    private val spring=a[27]
    val expedition=a[27]==0x54524c31
    val fighting=!expedition && a[10]!=0
    val region get()=trailRegionName(regionId)
    private val landmark get()=when(a[2]){1->"Wind belfry";2->"Moth stair";else->"Pearl beacon"}
    private fun bearing(dx:Int)=if(dx==0) "center here" else if(dx<0) "W "+(-dx) else "E "+dx
    private fun hint():String {
        if(verb==60 && abs(a[8])>2){
            val next=when {a[2]!=2 && a[18]!=0 -> "Moths "+bearing(a[18])
                a[2]!=1 && a[19]!=0 -> "Kite "+bearing(a[19])
                a[2]!=3 && a[17]!=0 -> "Surf "+bearing(a[17])
                else -> "Watch the skyline"}
            return if(a[2]==1 && a[17]!=0 && a[18]!=0) "Moths "+bearing(a[18])+"   Surf "+bearing(a[17]) else next
        }
        return when(a[2]){
            1 -> if(a[7]!=0) "Lift active   /   jump higher" else "Follow the kite   /   rise "+(if(a[24] in 1..5 && a[20]==0x534b03)a[6] and 65535 else a[6])
            2 -> if(a[7]!=0) "Mossbound pick   /   fast stone" else "Roof "+a[6]+"   /   depth "+max(0,a[9])
            else -> if(a[7]!=0) "Beacon lit   /   Lumen "+a[14] else "Water "+(a[4]-a[6])+"   /   wait for the ray"
        }
    }
    private val western = a[8]<0
    private val family get()=when(a[12]) {1->"High Leat"; 2->"Drowned Orchard"; else->"Dry Engine"}
    private val block get()=when(a[24]) {1->"moss"; 2->"earth"; 3->"stone"; else->"block"}
    fun socket(side:Int):String=when {
        a[12]==2 -> if(side==1) "Cut drain" else "Cut bypass"
        side==2 -> if(a[12]==1) "Dam 1 $block" else "Cut sump"
        a[24]==0 -> "Need block"
        else -> "Brace 1 $block"
    }
    val actionable get()=!duel && (verb==61 || verb in 63..66 || verb==68 || verb==70 || verb==72 || verb==46 || verb==48 || verb in 1..16 || verb==33 || verb in 35..39 || verb==43)
    // Reserve the entire panel for the gesture. Only a tap starting and ending
    // in the lit zone may fire. A held finger cannot follow a phase change.
    fun accepts(fraction:Float):Boolean {
        if (!actionable || fraction !in 0f..1f) return false
        if (verb==46 && fraction<.5f && a[12]!=2 && a[24]==0) return false
        if (!fighting) return true
        return when (verb) {
            11 -> fraction < .4f
            12 -> fraction > .6f
            13,43 -> fraction in 0.4f..0.6f
            else -> false
        }
    }
    fun occupies(x:Int,y:Int)=!expedition && x in spring-5..spring+1 && a[17+x-spring+5]==y
    val duel get()=(wild?.get(14) ?: 0)>0
    private fun calling(p:IntArray)=p[14]==0 && p[26]==90
    // A fight always owns the action row. Only exploration can collapse
    // into the small contextual ribbon after the manual Trail timer.
    // An empty seam already has a visible flower and an Interact badge.
    // Keep its full description in Trail and the drawer. Never quiet a
    // useful offer, a loose floor, a pounce or an active hunt this way.
    val passingGarden get()=wild?.let { p ->
        expedition && a[2]==0 && !actionable && roots?.page==0 && !roots.dead &&
            SeamGarden.present(p) && !SeamGarden.sheltered(p) &&
            p[22] and 1==0 && p[11]==0 && p[16]==0 && p[20]>=0 && p[25] in 0..60 &&
            p[5] !in 8..9 && p[26]==0 && (p[8]==0 || p[8]==80 || p[8]==95) &&
            (p[9]==0 || p[9]==99)
    }==true

    fun quietField(manual:Boolean)=!duel && roots?.dead==false &&
        !(roots.page==0 && (actionable || manual || fieldNotice && !passingGarden))

    // A target can outlive the touch that selected it. Never let the
    // generic mining tutorial cover a working pick or a parked cursor.
    // Only the fallback line uses this. Receipts and warnings take priority.
    fun pickLesson(tick:Long,manual:Boolean,touch:MobileIntent,pad:ExternalAxes,pointing:Boolean,
                   resolved:MobileIntent,working:Boolean,upgraded:Boolean):Boolean {
        if(!expedition)return true
        if(working || resolved.mineRequested)return false
        // The cast survives closing Market. An open Trail is not a request
        // for a mining tutorial while Sedge is tending the line.
        if(house?.bankStage in 1..2)return false
        // A saved tap and automatic walk-follow both set resolved.aimActive.
        val aiming=touch.aimActive || pad.aiming || pointing
        return manual || (aiming && !upgraded && tick in 0L until 900L)
    }

    fun fieldStatus(quiet:Boolean):String? =
        if(quiet && passingGarden)roots?.lineHint else status()

    val extra get()=wild!=null
    fun slot(side:Int):Int {
        val p=wild ?: return 0
        val verb=p[when(side) { 3->8; 4->9; else->26 }]
        if(verb==99 || verb==81 || verb==82) {
            if(p[0]!=0x574c4431 || p[14]!=0 || p[26]==90 || p[22] and 1!=0)return 0
            if(verb==99 && (side!=4 || p[24] !in 1..3))return 0
            if(verb!=99 && p[24]!=0)return 0
        }
        return verb
    }
    // Only a prepared, birthbound encounter can offer this path. Rust
    // revalidates the local arena and stock when the player chooses Call.
    val firstHunt get() = wild?.let { p ->
        p[0]==0x574c4431 && p[14]==0 && p[24] in 1..3 && p[22] and 1==0 &&
            p[11] in 1..8 && p[26]==85
    } == true

    // UI navigation only. Never submit this value as a world verb.
    val quietTrail get()=expedition && a[2]==0 && !actionable && !duel &&
        roots?.page==0 && !roots.dead && wild?.get(11)==0 && wild[19] ushr 16 != 0x4257
    // A nearby chamber or lamp can occupy unmarked terrain. The actual
    // hazard still takes priority on the second line and the action strip.
    val fieldNotice get() = wild?.let {
        it[14]==0 && (it[11]>0 || SeamGarden.present(it) || deepTrail(it))
    } == true
    // Only the Rust station selects a viable side. During Sundering or a
    // duel the same bearing word belongs to the camera or the boss phase.
    private fun oracleGate(p:IntArray)=p[11]==5 && p[14]==0 && p[25]<=60 &&
        p[23]>=6 && RootsPanel.victoryMask(p) and 0x210==0x10
    private fun deepTrail(p:IntArray)=p[11]==0 && p[9]==92 && p[23]>=6 &&
        RootsPanel.victoryMask(p) and 0x300==0x100 && p[21]>45 && p[25]<=60 && p[14]==0 &&
        p[26]!=84 && p[26]!=93 && a[2]==0 && scenery?.tabCount==6
    private fun oracleHint(p:IntArray)=when {
        abs(p[13])!=1->"Oracle   /   Lift out and dig one column over"
        p[8]==84->"Oracle   /   Cut "+bearing(p[13])+" through stone"
        else->"Walk "+bearing(p[13])+"   /   Oracle needs "+offering(10)
    }
    val shortcutCount get()=1+(3..5).count { slot(it)!=0 }
    fun shortcut(index:Int):Int {
        if(index==0)return 17
        var i=0
        for(side in 3..5)if(slot(side)!=0 && ++i==index)return side
        return 0
    }
    fun shortcuts(b:LumenQuadBatch,font:LumenUiAtlas,x:Float,y:Float,w:Float,h:Float) {
        val tag=LumenQuadBatch.FLAG_CRITICAL
        val n=shortcutCount
        val span=w/n
        for(i in 0 until n) {
            val l=x+span*i
            val r=l+span
            val a=shortcut(i)
            val tone=if(i==0)0xfff4cc91.toInt() else 0xff9eedda.toInt()
            val bg=if(i==0)0xcb281930.toInt() else 0xcf142032.toInt()
            val d=h/16f
            // Notched slate with a single lit edge. Hit box stays at 48dp.
            b.rect(l+3*d,y+d,r-3*d,y+15*d,bg,tag)
            b.rect(l+d,y+3*d,l+3*d,y+13*d,bg,tag)
            b.rect(r-3*d,y+3*d,r-d,y+13*d,bg,tag)
            b.rect(l+3*d,y+d,r-3*d,y+d*1.42f,tone,tag)
            val title=if(i==0)"Actions" else command(a)
            b.actionLabel(font,title,l+span*.5f,y+h*.5f,span-d*5,h,tone,tag)
        }
    }
    fun permits(side:Int)=if(side==17)quietTrail else if(side>=6) roots?.enabled(side)==true else if(roots?.open==true)false else if(side>=3)slot(side)!=0 else actionable
    fun side(f:Float,lower:Boolean)=if(lower) 3+(f*3).toInt().coerceIn(0,2) else if(f<.5f) 1 else 2
    fun boss()=when(wild?.get(11)){
        1->"Reed Regent";2->"Unstruck Bell";3->"Pearl Widow";4->"Tempest Scribe"
        5->"Walking Furnace";6->"Last Sounding";7->"Hollow Choir";8->"Saint of Wax"
        9->"Star Keeper";10->"Oracle of Ash";else->""
    }
    private fun relic(id:Int)=when(id){
        1->if(scenery?.tabCount==6)"Marsh Seal / +1 life / Fen sickle at bench" else "Marsh Seal / one more life"
        2->if(scenery?.tabCount==6)"Bell Tongue / lift / Bell staff at bench" else "Bell Tongue / long ascent"
        3->"Tide Silk / resist undertow"
        4->"Quill / longer lift and storm counters"
        5->"Crucible / deeper drill and ember counters"
        6->"Abyss Lens / resist silence"
        7->"Void Chord / longer warnings"
        8->"Golden Marrow / keep dressings"
        9->"Star Mantle / lift and easier perfect dodges"
        10->"Oracle Glass / resist embers and pierce harder"
        else->"Take relic"
    }
    // Indexed by the published WLD1 boss and effect, never by a visual timer.
    fun crescendoName():String? {
        val p=wild ?: return null
        if(p[13]!=3 || p[14] !in 1..2)return null
        return when(p[11]*100+p[19]){
            110->"Briar Bloom"
            209->"Bell Rift"
            302->"Coral Lance"
            411->"Star Squall"
            507->"Kiln Blast"
            603->"Trench Break"
            701->"Binding Hymn"
            808->"Waxfire"
            906->"Sky Needle"
            1004->"Final Hush"
            else->null
        }
    }
    fun attack()=crescendoName() ?: when(wild?.get(19)){
        1->"Snare";2->"Thorns";3->"Quake";4->"Silence";5->"Undertow"
        6->"Lightning";7->"Gust";8->"Ember";9->"Fracture";10->"Spores";11->"Meteor";else->"Listen"
    }
    private fun herb(v:Int)=when(v){
        100->"Star iron";101->"Rain amber";102->"Sailstone";103->"Sky bronze";104->"Storm opal"
        105->"Prism pearl";106->"Black nacre";107->"Peat amber";108->"Glass grit";109->"Salt crystal"
        110->"Blue ice";111->"Flax";112->"Resin";113->"Heartwood";114->"Spore silk"
        115->"Prism ore";116->"Echo slate";117->"Relic brass";118->"Basalt glass";119->"Hellglass"
        else->""
    }
    fun command(side:Int):String=when(val v=slot(side)){
        107->if(wild?.let { it[1]==18 && it[5]==13 && it[2]==16*it[17]+8 && it[3]==16*it[18] }==true)"Cut reed" else herb(v)
        in 100..119->herb(v)
        96->"Seal seam"
        97->"Echo -1 stone";98->"Wax -1 moss"
        80->if(wild!![22] and 2!=0)"Core drill" else "Cut down"
        81->"Chime / Null";82->"Chime / Rot";83->"Chime lift"
        99->"Awaken Chime"
        84->if(side==3 && oracleGate(wild!!)) "Cut "+bearing(wild[13]) else "Cut alcove"
        85->"Call "+boss();86->"Deflect";87->"Ground";88->"Strike"
        89->"Take relic";90->"Withdraw";91->"Recover";92->"Tongue lift";93->"Forge drill"
        94->"Set lamp";95->"Center";else->""
    }
    private fun wildTitle(p:IntArray)=when(p[14]){
        1->attack()+"   /   "+(if(p[19]%2==1)"Deflect" else "Ground")
        2->"Listen for contact"
        3->when {
            ember!=null->ember.name+"   /   "+ember.instruction()
            p[8]==88 && p[5] and 2!=0->"Perfect dodge   /   Strike +50%"
            p[8]==88->"Open   /   Strike now"
            p[15]<0->when(p[11]){
                3,6->"Watch the receding tide"
                7->"Masks shifting"
                8->"Wax hardening"
                else->"Watch the rising coals"
            }
            else->"Recovering"
        }
        4->if(p[8]==89)"Quiet   /   Claim relic" else "Return to core"
        5->"Fallen   /   Pack safe"
        else->when {
            calling(p) || (lowPerch(p) && p[26]==85)->boss()
            SeamGarden.wayside(p)->if(SeamGarden.echo(p))"Wayside   /   Silver bud" else "Wayside   /   Honey bud"
            SeamGarden.restored(p)->if(SeamGarden.contested(p))"Twinroot Dawnwell" else "Dawnwell"
            SeamGarden.contested(p)->if(SeamGarden.echo(p))"Contested Nullbloom" else "Contested Rot"
            SeamGarden.sheltered(p)->if(SeamGarden.echo(p))"Quiet Choir" else "Wax garden"
            SeamGarden.present(p)->if(SeamGarden.echo(p))"Nullbloom seam" else "Gilded seam"
            oracleGate(p) && abs(p[13])==1->"Oracle passage"
            deepTrail(p)->"Infernum descent"
            p[11]>0 && a[2]==0->boss()
            a[2]==0->"Unmarked ground"
            else->trailTitle()
        }
    }
    // The River page exists only on Deep Country. V1 has the original stone cost.
    internal fun offering(id:Int)=if(scenery?.tabCount!=6) "1 stone" else when(id) {
        3->"1 stone + 1 moss"
        4->"1 stone + 1 Lumen"
        5->"1 stone + 2 earth"
        6->"1 stone + 1 earth + 1 Lumen"
        7->"2 stone"
        8->"1 stone + 1 moss + 1 earth"
        9->"2 stone + 1 Lumen"
        10->"1 stone + 2 Lumen"
        else->"1 stone"
    }
    private fun warning(p:IntArray)=when(p[19]) {
        1->if(p[11]==3)"Snare   /   dodge toward dry land" else "Snare   /   jump clear of the roots"
        2->"Thorns   /   ground the incoming barbs"
        3->if(p[11]==5)"Quake   /   take shelter on earth" else "Quake   /   jump above the marked floor"
        4->if(p[11]==2)"Silence   /   a lamp carries the echo" else "Silence   /   watch the blue ring"
        5->"Undertow   /   reach dry land or deflect"
        6->"Lightning   /   clear the marked stroke"
        7->"Gust   /   deflect or leave the lane"
        8,11->"Stand beneath a low roof or dodge"
        9->if(p[11]==7)"Fracture   /   stand beside placed Lumen" else "Fracture   /   cross the nearest edge"
        10->"Spores   /   stand on moss or ground"
        else->"Dodge the marked floor or answer the beat"
    }
    private fun fieldCue(p:IntArray):String? {
        if(p[14]!=0 || p[1] !in 4..43)return null
        val name=fauna[p[1]-4].name
        return when(p[5]){
            13->"Candle Frog   /   Bog Heron watching the reed"
            8->"$name   /   Move now or set a lamp"
            9->"$name   /   Dodge"
            11->"$name   /   Sprig underfoot"
            12->"$name   /   Kept back"
            else->null
        }
    }
    internal val skyTier get()=if(expedition && a[2]==1 && a[20]==0x534b03 && a[24] in 1..5)a[24] else 0
    internal val skyBellX get()=a[3]
    internal val skyBellFloor get()=a[4]
    internal val skyBellIntact get()=a[13]==1
    internal val skyBellHere get()=a[9]==0 && a[8] in -2..2
    val skyNotice get()=expedition && a[2]==1 && a[20] in 0x534b01..0x534b03 &&
        !duel && roots?.open!=true && (a[20]!=0x534b01 || a[8]==0) && (a[9]<=1 || a[20]==0x534b03)
    // Read the pier and destination from the same TRL1 receipt. The tip
    // changes before the lip, leaving room to steer a wider crossing.
    private fun crossing(tier:Int,destination:String):String {
        val name=when(tier) {
            1 -> "Zephyr"
            2 -> "Empyrean"
            3 -> "Thunderwreath"
            else -> "Astral"
        }
        val remaining=a[4]+a[9]-a[22]
        return when {
            a[9]==0 && a[8]!=0 -> "Bell "+tier+"   /   Stand "+bearing(a[8])
            a[7]==0 && a[9]!=0 -> "Land under ring "+tier+"   /   "+bearing(a[8])
            a[7]==0 && a[11]==0 -> "Bring one block for bell "+tier
            a[7]==0 -> "Fit one block   /   Next "+name
            verb==64 && a[9]<0 -> "Catch the gust   /   Stay centered"
            a[9]>=0 -> "Ride to "+name+"   /   "+destination
            remaining>14 -> "Rise straight   /   Next "+name
            remaining> -2 -> {
                val lip=a[21]-a[3]+a[8]-(a[21]-a[3]).sign*3
                if(lip==0)"Wait for the rim   /   "+name else "Edge "+bearing(lip)+"   /   "+name
            }
            a[21]-a[3]+a[8]==0 -> "Release to land   /   "+name
            else -> "Steer "+destination+"   /   "+name
        }
    }
    private fun windGuide():String {
        val high=a[20]==0x534b03
        val destination=bearing(a[21]-a[3]+a[8])
        return when {
            high && a[24]==5 -> "Astral Frontier   /   Star Warden at Ascension"
            a[13]==0 -> "Repair the stone under the bell"
            verb==75 -> "Clear the socket left of the bell"
            verb==60 && a[8]==0 && a[9]==0 -> "Stand in the middle of the bell"
            high && a[24] in 1..4 -> crossing(a[24],destination)
            high && a[9] in -2..10 && a[8]!=0 && verb==69 -> "Climb straight until above the ledge"
            high && a[8]!=0 -> "Steer "+bearing(a[8])+"   /   Land under the ring"
            high && a[9]<0 && a[7]==0 -> "Release the stick to land"
            verb==64 && a[9]<0 -> "Catch the next gust straight above the bell"
            high && a[7]!=0 -> "Upper wind   /   Steer around stone"
            high -> "Brace the sky bell with one block"
            a[20]==0x534b02 && a[7]!=0 -> "Climb straight   /   Then steer "+destination
            a[20]==0x534b02 -> "Sky bell "+destination+"   /   Bring two blocks"
            a[7]!=0 -> "Ride the wind   /   Steer from the rim"
            else -> "Brace the wind bell with one block"
        }
    }
    // With Trail folded, a quiet crossing has no ribbon. Keep its direction
    // in the status line unless the full strip really paints the same words.
    internal fun displaysSkyGuide(line:String,fullStrip:Boolean):Boolean =
        fullStrip && skyNotice && (verb!=0 || extra) &&
            wild!=null && roots?.open!=true && line==wildInfo(wild)
    private fun wildInfo(p:IntArray,strip:Boolean=false)=if(calling(p))boss() else
        (if(strip && p[5] in 8..9) null else fieldCue(p)) ?: when{
        duel && p[11]==2 && p[13]==2 -> "Chain strikes or set Lumen"
        duel->boss()+" "+p[12]+(if(p[13]==3 && p[12]>0)"  /  Rage" else "  /  Life "+p[16])
        p[25]>60 && p[23]==6->"Sundering   /   Ascension"
        p[20]<0->"Sand shifting / wait"
        !strip && SeamGarden.wayside(p)->SeamGarden.hint(p)
        firstHunt->boss()+"   /   "+offering(p[11])
        p[26]==94 && p[22] and 1==0->"Lamp   /   Earth + stone"
        p[26]==84 && p[22] and 1==0->"Hollow slate   /   Cut alcove"
        SeamGarden.restored(p)->if(SeamGarden.echo(p))"Dawnwell   /   Silver echo" else "Dawnwell   /   Golden wax"
        strip && SeamGarden.sheltered(p) && p[22] and 1==0 && p[1] in 4..43 ->
            fauna[p[1]-4].name+"   /   "+region
        SeamGarden.sheltered(p)->if(SeamGarden.echo(p))"Quiet Choir   /   Resonator" else "Golden sanctuary   /   Living wax"
        skyNotice && p[11]==0->windGuide()
        p[8]==96->if(p[11]==7)"Nullbloom / lamp seals" else "Gilded Rot / lamp seals"
        oracleGate(p) && abs(p[13])==1->"Rematch / "+offering(5)
        p[11]>0->boss()+" / "+offering(p[11])
        p[26]==107 && p[5]==13->"Reed   /   Moss and 30s guard"
        p[26] in 100..119->"Cut the sprig / +1 life"
        p[16] in 100..119->herb(p[16])+" / +1 life"
        p[9]==81->"3 stone / choose blight"
        p[24] in 1..3 && p[22] and 1==0->when {
            p[1] in 4..43->fauna[p[1]-4].name+"   /   "+region
            p[21]>4->"Depth "+p[21]+"   /   "+region
            else->SeamGarden.name(p[24])+"   /   "+region
        }
        p[26]==84->"Echo slate / widen sides"
        p[26]==93->"12 stone / 1 Lumen"
        p[25]>0->if(p[20]>0)"Hollow / "+p[20]+" away" else "Solid / muted"
        p[1] in 4..43 -> fauna[p[1]-4].name+"   /   "+region
        p[21]>18->"Depth "+p[21]+"  /  Seals "+p[23]
        p[24]==3 && p[23]>=6->"Ascended   /   "+p[23]+" of 8 seals"
        p[23]>=6->"Ascended / Hard"
        p[22]!=0->"Seals "+p[23]+" of 6"
        a[2]==0->"Dig for 3 stone"
        else->hint()
    }
    val wildlifeWarning get()=wild?.takeIf {
        it[0]==0x574c4431 && it[26]!=90 && it[5] in 8..9
    }?.let(::fieldCue)
    fun status():String? {
        if(wild!=null && calling(wild))return "Watch for the first mark"
        wildlifeWarning?.let { return it }
        if(roots?.open==true)return roots.fieldCaption
        if(!duel && !fighting && (wild?.get(20) ?: 0)>=0)roots?.lineHint?.let { return it }
        val p=wild ?: return null
        return when {
            p[14]==1 && scenery?.skillReady==true && p[5] and 1!=0->
                scenery.skillName+"   /   Tap the glowing skill"
            p[14]==1 && p[5] and 1!=0->"Right stick at gold   /   Dodge on impact"
            p[14]==1 && p[5] and 8!=0->"Shell cracked   /   Guard or dodge"
            p[14]==1->warning(p)
            p[14]==3->when {
                ember!=null->when(ember.cue) {
                    EmberWindow.Cue.TRACK->"Follow the wound   /   Wait for the ring"
                    EmberWindow.Cue.MOVE->"Get closer with a clear line"
                    EmberWindow.Cue.STRIKE->"Strike the wound once"
                    EmberWindow.Cue.PRECISE->"Strike now for a critical hit"
                    EmberWindow.Cue.HIT->"Wound closed   /   "+ember.instruction()
                }
                scenery?.skillKind in 7..11 && scenery?.skillReady==true ->
                    "Tap "+scenery.skillName+"   /   Or strike the core"
                p[8]==88->"Aim at gold or tap Strike before it fades"
                p[15]<0->"Wait for the core to surface"
                else->"Watch for the next pulse"
            }
            p[14]==4->if(p[8]==89) relic(p[11]) else "Return to the core with the offering"
            p[14]==5->"Recover or retreat   /   your pack is safe"
            p[14]!=0->if(p[7]!=0)"Avoid both marks   /   The gap is safe" else "Hold your stance"
            p[25]>60 && p[23]==6->"Six seals   /   Ascended to Hard   /   Act to skip"
            p[20]<0->"Loose footing   /   Move to stone or wait"
            SeamGarden.sheltered(p) && p[22] and 1==0->when {
                p[16] in 97..98 || p[16] in 100..119 || p[26] in 97..98 || p[19] and 16384!=0 ->
                    SeamGarden.hint(p)
                else -> "Light both sides of the seam before brewing"
            }
            firstHunt->"Pay on claim   /   "+offering(p[11])+"   /   Relic grants lift"
            p[26]==94 && p[22] and 1==0->"Lamp   /   One earth and one stone"
            p[26]==84 && p[22] and 1==0->"Hollow slate   /   Widen the chamber"
            SeamGarden.present(p) && p[22] and 1==0->"Garden   /   One lamp on each side"
            slot(4)==99->"Optional lift   /   Chime for 3 stone or claim a relic"
            SeamGarden.sheltered(p)->SeamGarden.hint(p)
            skyNotice && (p[11]==0 || a[9]<0)->windGuide()
            p[16]==97 && p[11]==0 && p[22] and 1==0->"Echo   /   One extra boss life"
            p[16]==97 && p[11]==0->"Echo   /   Higher lift and one extra boss life"
            p[16]==98 && p[11]==0->"Wax   /   One extra boss life"
            p[9]==81->"Echo Chime   /   3 stone   /   permanent choice"
            p[24] in 1..3 && p[22] and 1==0 && p[11]==0 && p[26]!=90->
                "Lift   /   First relic or a Chime for 3 stone"
            SeamGarden.contested(p) && p[11] in 7..8 && p[12] and (1 shl (p[11]-1))==0 && p[26]!=85->
                (if(SeamGarden.echo(p))"Dry   /   Choir" else "Wet   /   Saint")+"   /   "+offering(p[11])
            oracleGate(p)->oracleHint(p)
            deepTrail(p)->when {
                p[8]==95->"Center before cutting deeper"
                p[8]!=80->"Mine by hand or lift out to try a new shaft"
                p[12] and 16==0->"Dig to the Furnace   /   Bring "+offering(5)
                else->"Dig to Infernum   /   Oracle needs "+offering(10)
            }
            p[25]>40 && p[11]>0 && p[12] and (1 shl (p[11]-1))!=0->relic(p[11])
            p[11]>0 && p[12] and (1 shl (p[11]-1))!=0->
                if(p[26]==85)"Rematch costs "+offering(p[11])+"   /   No new seal" else relic(p[11])
            p[11]>0->
                (if(p[26]==85)"Pay on claim   /   " else "Bring   /   ")+offering(p[11])
            p[26]==93->"Ascension   /   forge a five-block drill"
            p[16]>=100->"Field dressing   /   +1 life on your next call"
            p[26] in 100..119->"A cutting protects you for 30 seconds"
            roots?.tabCount==6 && p[22]!=0 && p[12] and 1==0->"Follow River to the aqueduct bank"
            p[26]==84->"Cut alcove   /   Wake the slate between the chimes"
            roots?.tabCount==6 && p[22]!=0 && p[12] and 2==0->when {
                p[8]==95->"Center your stance before cutting deeper"
                p[21]>45 && p[8]==80->"Seek twin chimes   /   Try another shaft if needed"
                p[21]>12 && p[8]==0->"Mine a seam or lift out to try another shaft"
                else->"Cut down to the Hollow Deeps and widen an alcove"
            }
            roots?.tabCount==6 && p[9]==92->when {
                p[12] and 4==0->"Pearl Widow   /   wet footing in Auroral Sea"
                SeamGarden.bearingTarget(p)==7->"Nullbloom   /   "+bearing(p[13])+"   /   Unlit stone"
                SeamGarden.bearingTarget(p)==8->"Gilded Rot   /   "+bearing(p[13])+"   /   Seek moss"
                p[24]==3 && p[12] and 192!=192->when(p[12] and 192) {
                    64->"Seek the Saint in the amber orchard"
                    128->"Seek the Choir in the crystal chamber"
                    else->"Seek violet stone or amber moss on natural ground"
                }
                p[12] and 192==0->when {
                    p[13]==0->"Seek an unlit fracture on natural ground"
                    p[24]==1->"Nullbloom band   /   "+bearing(p[13])+"   /   Unlit stone"
                    else->"Gilded band   /   "+bearing(p[13])+"   /   Seek moss"
                }
                p[12] and 8==0->"Scribe   /   Thunderwreath or a perch in rain"
                p[12] and 32==0->"Last Sounding   /   wet footing in Dreadtide"
                p[23]>=6 && p[12] and 256==0->"Ascension   /   climb above the storm"
                p[12] and 16==0->"Dig down to the Walking Furnace"
                p[23]>=6 && p[12] and 512==0->"Seek the Oracle on an even Infernum column"
                else->"Bell Tongue   /   lift through open stone"
            }
            p[26]==94->"Lamp   /   one earth and one stone"
            p[9]==92->"Bell Tongue   /   lift through open stone"
            p[21]>12->"Listen below   /   a wide chamber can answer"
            p[22]==0->"Cut down for stone   /   keep the way up clear"
            p[24]==3 && p[23]>=6->"Seals "+p[23]+" of 8   /   See Pack, Hunts"
            else->"Seals "+p[23]+" of 6   /   seek a change in terrain"
        }
    }
    fun wildBar(b:LumenQuadBatch,font:LumenUiAtlas,x:Float,y:Float,w:Float,h:Float,
                bossPlate:Boolean=false,cuePlate:Boolean=false){
        val p=wild?:return
        val crit=LumenQuadBatch.FLAG_CRITICAL
        for(i in 0..2){
            val label=command(i+3)
            if(label.isEmpty())continue
            val l=x+w*i/3
            if(expedition && !duel && !calling(p)) {
                FieldStrip.offer(b,font,l,y,w/3,h,slot(i+3),label)
                continue
            }
            val tint=if(duel && i!=2)FieldCaption.GOLD else FieldCaption.JADE
            val inset=h/24
            FieldCaption.enamel(b,l+inset,y+inset,l+w/3-inset,y+h-inset,h/32,tint,crit)
            b.actionLabel(font,label,l+w/6,y+h*.5f,w/3-8,h,tint,crit)
        }
        if(!bossPlate && duel && p[4]>0 && p[12]>0){
            val health=(p[12].toFloat()/p[4]).coerceIn(.01f,1f)
            b.rect(x,y-h*.16f,x+w,y-h*.09f,0xec311d32.toInt(),crit)
            b.rect(x,y-h*.16f,x+w*health,y-h*.09f,if(p[13]==3)0xffff614c.toInt() else 0xffe18ead.toInt(),crit)
            for(i in 1..2)b.rect(x+w*i/3-1,y-h*.16f,x+w*i/3+1,y-h*.09f,0xff311d32.toInt(),crit)
        }
        // Aurelia shows a windup and an Ember opening, but never the
        // contact countdown or the short strike window without Ember.
        if(cuePlate && ((p[14]==1 && p[6]>0) || (p[14]==3 && ember!=null)))return
        val span=if(p[6]>0)p[6].toFloat() else 180f
        if(p[14] in 1..2)b.rect(x,y-h*.055f,x+w*(p[15]/span).coerceIn(.01f,1f),y,0xffffbe7b.toInt(),crit)
        if(p[14]==3 && p[8]==88)b.rect(x,y-h*.055f,x+w*(ember?.progress ?: (p[15]/span).coerceIn(.01f,1f)),
            y,ember?.cue?.ink ?: 0xff87f5ce.toInt(),crit)
    }
    fun prompt():String=wild?.let { wildTitle(it) } ?: trailTitle()
    private fun trailTitle():String=when(verb) {
        60 -> if(skyNotice && a[20]==0x534b03 && a[24]==5)"Astral landing"
            else if(skyNotice && a[20]==0x534b03 && a[24] in 1..4 && a[9]<0 && a[7]==1)
            "Crossing   /   "+bearing(a[21]-a[3]+a[8])
            else (if(skyNotice && a[20]==0x534b03)"Sky bell" else landmark)+"   /   "+bearing(a[8])
        61 -> "Salvage fallen masonry"
        62 -> "Kite circling   /   watch"
        63 -> "Brace vane   /   1 block"
        64 -> if(skyNotice && a[9]<0)"Catch updraft" else "Ride updraft"
        65 -> "Split stair   /   dig down"
        66 -> "Take Mossbound pick"
        67 -> "Moth waking   /   watch"
        68 -> if(a[2]==3)"Pearl winch   /   Ride up" else "Ride echo   /   move aside"
        69 -> when {
            a[2]==3 -> if(a[3]<0)"Steer east to shore" else "Steer west to shore"
            skyNotice && a[20]==0x534b02 -> "Wind belfry   /   Rising"
            skyNotice && a[20]==0x534b03 && a[24] in 1..4 -> "Sky bell "+a[24]+"   /   Rising"
            else -> "Rise   /   steer to the rim"
        }
        70 -> "Sift drowned sand"
        71 -> "Ray diving   /   watch"
        72 -> "Bind pearl   /   1 earth"
        74 -> "Pearl lamp   /   relit"
        75 -> "Repair base or clear socket"
        76 -> "Make room in pack"
        77 -> "Mine a block for the vane"
        78 -> "Mine sand for the lamp"
        1 -> "Cut wick reed   +6 fiber"
        2 -> "Pry stone edge   /   Bench"
        3 -> "Extract peat amber   /   Lamp"
        4 -> "Read heron tracks   /   Dusk"
        5 -> "Salvage wheel fitting"
        6 -> "Bind lamp   /   1 fiber + amber"
        7 -> "Build bench   /   2 fiber + edge"
        8 -> (if(a[25]==1) "I  II  I" else "II  I  II")+"    "+a[6]+"/3"
        9 -> "Weave crown   /   2 fiber + fitting"
        10 -> "Call Regent   /   Claim spends crown"
        11 -> if(fighting) "Guard   /   "+(if(a[14]==1) "Thorns" else "Snare") else "Guard   /   Beak"
        12 -> "Strike exposed seed"
        13 -> "Claim Marsh Seal"
        14 -> "Fit seal   /   Power tide mill"
        15 -> "Recover   /   Crown kept"
        16 -> "Set heron lure   /   1 fiber"
        17 -> "Cut reed just right of bench"
        18 -> "Amber glints left of falls"
        19 -> "Pry stone beside reed"
        20 -> "Bind lamp west of reed"
        21 -> "Dig two deep beneath falls"
        22 -> "Wheel fitting east of falls"
        23 -> "Level four tiles east of wheel"
        24 -> "Mine down two at waterfall"
        25 -> "Reed cut   /   Seek edge east"
        26 -> "Lamp site west of reed"
        27 -> "Take crown east past wheel"
        28 -> "Mill ready   /   Bring 1 fiber"
        33 -> "Mill 2 Lumen   /   1 fiber"
        34 -> "Need space for 2 Lumen"
        35 -> "Step up   /   Pack 1 earth"
        36 -> "Vault jump   /   Steer at rim"
        37 -> "Lift glass grit   /   Mill hook"
        38 -> "Wind line   /   2 fiber + grit"
        39 -> "Hook wall   /   Climb shaft"
        40 -> if(a[12]>=0) "Chime spire   /   East "+a[12] else "Chime spire   /   West "+(-a[12])
        41 -> "Grit packed   /   Mill west "+(a[14]-spring+5)
        42 -> "Line needs 2 fiber at mill"
        43 -> "Thorns   /   Jump or sidestep"
        44 -> "Caught   /   Recovering"
        45 -> family+when { a[15]==0 -> " / Stand by wheel"; a[15]>0 -> "   East "+a[15]; else -> "   West "+(-a[15]) }
        46 -> family+"   /   Choose repair"
        47 -> when(a[16]) {1->"Rebuild the wheel footing"; 2->"Clear the wheel housing"; else->"Inspect the spring lip"}
        48 -> "Mill 2 Lumen   /   1 fiber"
        49 -> "Bring moss, earth or stone"
        29 -> "Fiber pouch full"
        30 -> "Close in on solid ground"
        31 -> if(a[6]<0) "Braced" else if(a[16]==2) "Impact" else if(a[6]>0) "Strike landed" else "Watch the seed"
        32 -> "Stand on the original ledge"
        else -> ""
    }

    val surfaceRow get() = a[16]
    // Mirror only the existing nearby TRL1 bell prompt. An island's
    // relay must never replace the bearing back to the ground vane.
    val lowVaneOffset get()=if(expedition && a[2]==1 && verb!=0 && a[20] in 0x534b01..0x534b02 &&
        a[8] in -12..12 && a[9] in -2..1 && !duel && roots?.open!=true) a[8] else Int.MIN_VALUE
    // The shared score and panorama follow Rust's regional observation.
    // TRL1 remains local for scenery, hazards and every interaction.
    private val horizon=if(expedition)scenery?.horizon?.takeIf { it in 1..23 } else null
    val regionId get() = horizon ?: a[10]
    fun skyRegion(cy:Double):Int = horizon ?: when {
        deepBackdrop(cy) -> a[10]
        wild!=null && cy>a[16]+9.0 && a[10] !in 7..20 -> 24
        a[10] in 1..20 -> a[10]
        else -> 1
    }
    internal fun surfaceVisible(y:Double)=expedition && regionId in 1..8 && skyRegion(y) in 1..8
    internal val wheelRunning get()=scenery?.river?.let {
        it.size==28 && it[0]==RootsPanel.QUERY && it[9] in 1..4 && it[14]>0
    }==true
    internal val trailSilhouetteX:Int? get()=if(expedition && a[2]!=0)a[3] else null
    internal fun deepBackdrop(cy:Double)=if(horizon!=null) horizon in 21..23 else expedition && cy>a[16]+1.0 && a[10] in 21..23 &&
            a[25]==a[10]-20 && a[26]==a[25]

    fun distant(b:LumenQuadBatch,width:Int,height:Int,cx:Double,cy:Double,u:Float,day:Float,
                seed:Long,tick:Long,rain:Boolean,region:Int,datum:Double,cols:Int,storm:Float,zenith:Int) {
        if(region==24) {
            shelves(b,width*.5f,height*.5f,cx,u,cols,seed,tick)
            return
        }
        // The trail's surface ID is independent of the WLD1 species and Classic stripe.
        if(expedition && (region in 2..20 || (region==1 && !b.artReady))) {
            ClassicVista.landscape(b,width,height,u,cx,cy,datum,seed,day,tick,rain,region,storm,zenith)
            return
        }
        val base=height*.5f+((datum-cy)*u).toFloat().coerceIn(-height*.65f,height*.4f)
        val ocean=region==7 || region==8
        val ice=region==4
        val glow=when { ice->0xff85cde0.toInt(); ocean->0xff83bacd.toInt()
            else->ClassicVista.tint(0xffa66791,0xfff5ae7c,ClassicVista.fade((day-.48f)/.24f)) }
        val w=width.toFloat()
        b.gradient(0f,0f,w,height.toFloat(),0xff171434.toInt(),0xff363053.toInt())
        if(base<=0f)return
        b.gradient(0f,0f,w,base,if(ocean) 0xff172253.toInt() else 0xff332855.toInt(),glow)
        b.stars(width,height,(u/24f).coerceAtLeast(.7f),1f-day*.85f)
        if(!b.artReady)return
        // Match the native disc on the adjacent skyline even on a folded screen.
        val unit=min(u,min(height*.038f,width*.059f))
        val d=min(unit*2.42f,min(height*.087f,width*.15f))*2f
        val bearing=min(height*.295f,base-min(height*.298f,unit*10.5f))
        b.fen(FenArt.MOON,0,w*.64f-d*.5f,bearing-d*.5f,d,d,0xeaffffff.toInt())
        for(i in 0..1){
            if(ocean && i==1)break
            val art=if(i==0)FenArt.RANGE else FenArt.WOOD
            val scale=u/(if(i==0)14f else 18f)
            val span=art.w*scale
            val off=(-(cx*(if(i==0).08 else .26))*u).toFloat()
            var x=off-floor(off/span)*span-span
            repeat(12){
                if(x<w)b.fen(art,0,x,base-art.h*scale,span,art.h*scale,
                    if(ocean)0x889de2ff.toInt() else if(ice)0xffbcdcff.toInt() else 0xffe9d5ff.toInt())
                x+=span
            }
            if(i==0)b.gradient(0f,base-4*u,w,base,0x00af91da,0x72b7a2ce)
        }
    }

    private fun shelves(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,u:Float,cols:Int,seed:Long,tick:Long) {
        val drift=(tick%600)*.01047198f
        // Receding vertical shelves stay behind the actual terrain.
        val col=if(!expedition && a[10]==11) 0xff385268.toInt() else 0xff4d3864.toInt()
        b.gradient(0f,0f,2*mx,2*my,0xff120f23.toInt(),col)
        val offset=(cx*.26).toFloat()
        val start=floor(offset-mx/u).toInt()-4
        for(j in start..start+cols+8 step 1){
            if(Math.floorMod(j,4)!=1)continue
            val k=(j*1103515245+seed.toInt()) ushr 18
            val x=mx+(j-offset)*u
            val h=(2+k%7)*u
            b.gradient(x,0f,x+2.2f*u,my+h,0x98262140.toInt(),0x08052b35)
            b.gradient(x+u*.17f,0f,x+u*.26f,my+h,0x604594ab,0x02163b4a)
            val tint=when(if(expedition)0 else a[10]){15->0xbfff8844.toInt();12->0xbf9dafff.toInt();else->0x996fb5d8.toInt()}
            b.fen(FenArt.SPIRE,0,x,my+h*.3f,3*u,7*u,tint)
            b.fen(FenArt.FRACTURE,if(!expedition && a[10]==15)1 else 0,x,my-.81f*h,4*u,1.6f*h,tint)
            b.fen(FenArt.MIST,((tick/6+k)%6).toInt(),x,my+h*.2f,5*u,2*u,0xbac3dfff.toInt())
        }
    }

    // A private LUMEN command, expanded on the native worker before terrain.
    // Frame-local world coordinates only. No calls back into a live session.
    fun verge(b:LumenQuadBatch,sky:SkyTransit,mx:Float,my:Float,cx:Double,cy:Double,u:Float,
              left:Int,top:Int,cols:Int,rows:Int,tiles:IntArray,seed:Long,tick:Long,mist:Int=2,
              coverDay:Float=-1f,rain:RainWindow?=null,px:Double=Double.NaN,py:Double=Double.NaN){
        if(wild==null || u<=0f || cols<=0 || rows<=0 || tiles.size/cols<rows)return
        val surface=a[16]
        // SkyTransit has already sent the dedicated native deep command.
        // An opaque fallback gradient here would bury the regional pass.
        if(deepBackdrop(cy))return
        val drift=(tick%600)*.01047198f
        if(surface-cy < -9){
            if(!expedition)shelves(b,mx,my,cx,u,cols,seed,tick)
            return
        }
        // A thin, uneven veil above the far wood. Do not layer another
        // skyline over the panorama, and keep movement in world space.
        val veil=SurfaceAtmosphere.mistTint(sky.mistTint(cy),mist)
        if(b.artReady && veil ushr 24!=0){
            val offset=(cx*.12).toFloat()
            val first=floor((offset-mx/u)/18f).toInt()
            for(i in first..first+5){
                val key=(i*816997 xor seed.toInt()) ushr 11
                val x=mx+(i*18f-offset+sin(drift+key%19)*.67f)*u
                if(x>=mx*2 || x+u*11f<=0)continue
                val y=my+(sky.mistLine-cy).toFloat()*u-(2.3f+key%6*.41f)*u
                b.fen(FenArt.MIST,((tick/13+key)%6).toInt(),x,y,9f*u,1.52f*u,
                    veil,i%2==0)
            }
        }
        // Reserve the mill and real stumps, saplings or
        // harvestable trees. Background scrub never owns a second target.
        val trees=scenery?.forest
        val river=scenery?.river
        fun occupied(col:Int):Boolean {
            if(a[2]!=0 && abs(col-a[3])<3)return true
            if(river!=null && river.size>=16 && river[9] in 1..4 && abs(col-river[15])<=4)return true
            if(trees!=null)for(k in 0 until trees.size-6 step 7)
                if(trees[k+2]>0 && abs(trees[k]-col)<=1)return true
            return false
        }
        // A vacant tree row tagged VRG1 carries the root column's own
        // habitat. An unobserved column has no decoration. Never borrow
        // the player's current biome to fill a hole as the camera moves.
        if(trees==null || !b.artReady)return
        for(k in 0 until trees.size-6 step 7){
            if(trees[k+2]!=0 || trees[k+6]!=0x56524731)continue
            val col=trees[k]
            val i=col-left
            if(i !in 0 until cols || occupied(col))continue
            val bank=trees[k+1]
            val climate=trees[k+3]
            val hash=trees[k+4]
            if(climate !in 1..8 || hash<0)continue
            // Keep the same root when a bridge crosses overhead. A dug
            // ledge removes its vegetation instead of moving it downstairs.
            val j=bank-top
            if(j !in 2 until rows)continue
            val at=j*cols+i
            if(tiles[at] !in 1..3 || tiles[at-cols]!=0 || tiles[at-2*cols]!=0)continue
            val sprig=trees[k+5]
            val x=mx+(col+.5-cx).toFloat()*u
            val ground=my+(j+top-cy).toFloat()*u
            if(sprig in 100..119){
                // The live interaction already paints this exact plant.
                if(wild.getOrNull(26)!=sprig || wild[17]!=col || wild[18]!=bank)
                    b.fen(FenArt.FIND,(sprig-100)%12,x-u*.45f,ground-u*1.08f,u*.9f,u*1.08f)
                continue
            }
            val scale=.58f+(hash%13)*.052f
            val tall=(climate==3 || climate==4 || hash%11==0) && climate<6 && j>=5 &&
                tiles[at-3*cols]==0 && tiles[at-4*cols]==0 && tiles[at-5*cols]==0
            if(coverDay>=0f && !tall && climate!=6) {
                GroundCover.draw(b,col,bank,climate,hash,seed,x,ground,u,tick,coverDay,rain?.raining(i)==true,px,py)
                continue
            }
            val swing=sin(drift*3+hash%45)
            when{
                climate in 7..8 -> b.fen(FenArt.REED,hash%6,x-u*.5f,ground-u,u,u,0xaa92b9ed.toInt())
                climate==6->{
                    // Keep jumping room legible. The backed thorns have no GRV1 reward.
                    val h=scale*.82f*u
                    val dx=.08f*u*swing
                    b.fen(FenArt.FRACTURE,0,x-h*.42f+dx,ground-h,h*.84f,h,0x8793e0dd.toInt(),hash%2==1)
                }
                tall->{
                    val h=u*(3.25f+hash%4*.49f)
                    b.fen(FenArt.CYPRESS,0,x-h*.4f,ground-h,h*.8f,h,
                        if(climate==4)0xff93cdf2.toInt() else 0xffaf92b8.toInt(),hash%2==0)
                }
                else->b.fen(FenArt.WILLOW,if(swing>.35f)1 else 0,
                    x-u*scale,ground-1.52f*u*scale,2*u*scale,1.52f*u*scale,0xbcd5bbd1.toInt())
            }
        }
    }
    // World-space light only. The six cuts are transient at the claim site.
    // Later visits derive their sky, channel and gate from the saved seal count.
    // Motion disabled supplies tick zero and leaves every signal at full strength.
    private fun ascended(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,
                         px:Double,py:Double,p:IntArray,tick:Long){
        val ramp=if(tick==0L)1f else .74f+.26f*sin((tick%240)*.02617994f)
        val gold=0xffffda93.toInt()
        val cyan=0xff83f6e2.toInt()
        if(p[25]>60 && roots?.open!=true){
            val x=mx+(p[13]+.5-cx).toFloat()*u
            val y=my+(p[15]-cy).toFloat()*u
            val count=if(tick==0L)6 else (1+(210-p[25])/16).coerceIn(1,6)
            for(i in 0..5){
                val xx=x+(i-2.5f)*.94f*u
                val yy=y-(.5f+.135f*(i-2.5f)*(i-2.5f))*u
                val bright=i<count
                if(bright)b.fen(FenArt.HALO,0,xx-u,yy-1.4f*u,2*u,2*u,0x88ffb766.toInt())
                b.rect(xx-.26f*u,yy-.75f*u,xx+.26f*u,yy+.08f*u,0xff383050.toInt())
                b.rect(xx-.19f*u,yy-.82f*u,xx+.19f*u,yy-.68f*u,if(bright)gold else 0xff8485a2.toInt())
                b.rect(xx-.055f*u,yy-.65f*u,xx+.055f*u,yy-.08f*u,if(bright)cyan else 0xff171928.toInt())
            }
        }
        val river=scenery?.river
        if(river!=null && river.size>=17 && abs(cx-river[15])<32 && abs(cy-river[16])<18){
            val x=mx+(river[15]+.5-cx).toFloat()*u
            val y=my+(river[16]-cy).toFloat()*u
            b.gradient(x-4*u,y-.48f*u*ramp,x+4*u,y,0x0048f5ed,0x8331d4e8.toInt())
            for(i in -3..3){
                val xx=x+i*u
                b.rect(xx-.37f*u,y-.08f*u,xx+.37f*u,y,cyan)
            }
        }
        if(!lowPerch(p) && (a[10] in 16..20 || p[11]==4 || p[11]==9)){
            // Slow parallax keeps this sextet distinct from the near sky.
            for(i in 0..5){
                val angle=i*1.047198f
                val xx=mx+u*(4.8f*cos(angle)+sin((cx*.01).toFloat()))
                val yy=my-u*(4.2f+1.25f*sin(angle*2)+.25f*i)
                val r=u*(if(i==0).24f else .15f)*ramp
                b.fen(FenArt.HALO,0,xx-u,yy-u,2*u,2*u,0x6485c0ff)
                b.rect(xx-r,yy-r*.23f,xx+r,yy+r*.23f,cyan)
                b.rect(xx-r*.22f,yy-r,xx+r*.22f,yy+r,gold)
            }
        }else if(p[11]==5 || p[11]==10){
            val x=mx+(floor(px)+.5-cx).toFloat()*u
            val y=my+(round(py+.72)-cy).toFloat()*u
            val glow=if(p[11]==10)0xfff2a2ff.toInt() else 0xffff853e.toInt()
            b.fen(FenArt.HALO,0,x-3*u,y-4*u,6*u,5*u,(glow and 0xffffff) or 0x60000000)
            for(side in -1..1 step 2){
                val post=x+side*1.75f*u
                b.rect(post-.17f*u,y-2.6f*u,post+.17f*u,y+.48f*u,0xff502c46.toInt())
                b.rect(post-.06f*u,y-(1.4f+ramp)*u,post+.06f*u,y,glow)
                b.rect(min(post,x),y-2.6f*u,max(post,x),y-2.48f*u,glow)
            }
        }
    }
    // A low eyrie uses the same 18 quads as the high constellation. WLD1
    // supplies the station and the depth. A natural sky call is above -8.
    private fun lowPerch(p:IntArray)=p[0]==0x574c4431 && p[11]==4 &&
        p[14]==0 && p[21] in -8..-3 && p[26]!=90

    private fun quills(b:LumenQuadBatch,x:Float,y:Float,u:Float,tick:Long) {
        if(!b.canFitScene(18))return
        val glint=if(tick==0L)0f else .08f*sin((tick%120)*.05235988f)
        for(side in -1..1 step 2) {
            val foot=x+side*1.04f*u
            b.gradient(foot-.4f*u,y-1.1f*u,foot+.4f*u,y,0x0014c2ec,0x8048bde7.toInt())
            for(i in 0..2) {
                val rib=foot+side*i*.14f*u
                val tip=y-(.39f+.24f*i)*u
                val base=y-i*.19f*u
                b.rect(rib-.13f*u,tip-.05f*u,rib+.13f*u,base,0xff212a55.toInt())
                b.gradient(rib-.075f*u,tip,rib+.075f*u,base,0xfff6fff7.toInt(),0xff41afdc.toInt())
            }
            val end=foot+side*.28f*u
            val star=y-(1.17f+glint)*u
            b.rect(end-.15f*u,star-.036f*u,end+.15f*u,star+.036f*u,0xffffc177.toInt())
            b.rect(end-.04f*u,star-.14f*u,end+.04f*u,star+.14f*u,0xfffff3cc.toInt())
        }
    }
    fun manifestation(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,
                      px:Double,py:Double,tick:Long,ids:ShortArray?=null,left:Int=0,terrainTop:Int=0,cols:Int=0,
                      deferRod:Boolean=false){
        val p=wild?:return
        val crit=LumenQuadBatch.FLAG_CRITICAL
        val playerX=mx+(px-cx).toFloat()*u
        val playerY=my+(py+.72-cy).toFloat()*u
        val t=(tick%360)*.017453293f
        // Call publishes the arena coordinates before the first telegraph.
        // During these few ticks Y is not a relic mask and X is not depth.
        val calling=calling(p)
        if(calling || p[21]>8 || duel){
            val warm=a[10]==15
            val sheen=if(warm)0x52ff7d33 else 0x4663c3ce
            b.fen(FenArt.HALO,0,playerX-9*u,playerY-10*u,18*u,16*u,sheen)
            b.fen(FenArt.HALO,0,playerX-4*u,playerY-2*u,8*u,3*u,0x33ffe1ba)
            for(j in 0 until 16){
                val a=j*2.3999f
                val xx=playerX+cos(a)*u*(2.7f+j*.29f)
                val yy=playerY-u*(2+sin(a)*3.8f+sin(t*2+j)*.58f)
                b.rect(xx,yy,xx+u*.08f,yy+u*.09f,if(warm)0xffffa755.toInt() else 0xb39cd7dc.toInt())
            }
        }
        if(calling)return
        if(!duel){
            roots?.drawCast(b,mx,my,cx,cy,u,px,py,tick,ids,left,terrainTop,cols,deferRod=deferRod)
            if(p[23]>=6 && scenery?.tabCount==6) ascended(b,mx,my,cx,cy,u,px,py,p,tick)
            // Two slate wind chimes mark an actual cut or a finished vault.
            // At most 26 decorative quads, anchored to the cell, never the camera.
            if(p[26]==84 || p[11]==2){
                val open=p[11]==2
                val x=mx+(floor(px)+.5-cx).toFloat()*u
                val floorY=my+(round(py+.72)-cy).toFloat()*u
                val rim=if(open)0xffffdf91.toInt() else 0xff94eee2.toInt()
                val top=floorY-u*2.1f
                for(sign in -1..1 step 2){
                    val at=x+sign*u*(if(open)1.35f else .82f)
                    b.fen(FenArt.HALO,0,at-u,top-.45f*u,2*u,2.6f*u,if(open)0x75ffd096 else 0x663adacb)
                    b.rect(at-.31f*u,top,at+.31f*u,top+.13f*u,0xff613856.toInt())
                    b.rect(at-.28f*u,top,at+.28f*u,top+.05f*u,rim)
                    for(i in 0..2){
                        val tone=sin(t*5+i+sign*.6f)
                        val stem=at+u*((i-1)*.19f+.03f*tone)
                        val end=top+u*(.54f+i*.17f+.09f*tone)
                        b.rect(stem-.02f*u,top+.12f*u,stem+.02f*u,end,0xff97627a.toInt())
                        b.rect(stem-.065f*u,end,stem+.065f*u,end+.22f*u,rim)
                        b.rect(stem-.04f*u,end+.02f*u,stem+.02f*u,end+.12f*u,0xfffff3d7.toInt())
                    }
                }
            }
            if(p[22]!=0){
                val stage=if(p[22] and 2!=0)2 else if(p[12] and 2!=0)1 else 0
                val swing=sin(t*4)*.09f
                b.fen(FenArt.RELIC,stage,playerX+u*(.15f+swing),playerY-1.03f*u,.55f*u,.78f*u)
                if(p[25]>0 && stage>0)b.fen(FenArt.HALO,0,playerX-u,playerY-1.8f*u,2.5f*u,2.5f*u,0x604ef3be)
            }
            if(p[26] in 100..119){
                val xx=mx+(p[17]+.5-cx).toFloat()*u
                val yy=my+(p[18]-cy).toFloat()*u
                b.fen(FenArt.FIND,(p[26]-100)%12,xx-u*.45f,yy-u*1.08f,u*.9f,u*1.08f)
            }
            if(p[20]<0) {
                for(i in 0..7) {
                    val phase=((tick+7*i)%36).toFloat()/36f
                    val x=playerX+((i*17%11)-5)*u*.094f
                    val y=playerY+(.66f+phase*1.16f)*u
                    b.rect(x,y,x+u*.075f,y+u*.15f,0xffffbf67.toInt(),crit)
                }
            }
            if(p[25]>0){
                val r=(1+(36-p[25].coerceAtMost(36))/10f)*u
                val c=if(p[20]>0)0xff92ffeb.toInt() else 0xffc48d70.toInt()
                for(side in -1..1 step 2){
                    val x=playerX+side*r
                    b.rect(x-.45f*u,playerY,x+.45f*u,playerY+u*.09f,c,crit)
                }
            }
            if(lowPerch(p))quills(b,mx+(floor(px)+.5-cx).toFloat()*u,
                my+(round(py+.72)-cy).toFloat()*u,u,tick)
            else if(SeamGarden.present(p))SeamGarden.draw(p,b,mx,my,cx,cy,u,px,py,tick)
            else if(p[11]==7||p[11]==8)b.fen(FenArt.FRACTURE,p[11]-7,playerX-2*u,playerY-1.7f*u,2*u,1.7f*u)
            // Five moving sparks form a violet chevron on the actual face.
            // Keep the same silhouette with motion off and skip under pressure.
            if(oracleGate(p) && abs(p[13])==1 && b.canFitScene(5)){
                val x=mx+(floor(px)+.5-cx).toFloat()*u
                val y=my+(round(py+.72)-cy).toFloat()*u
                val ramp=if(tick==0L)1f else .74f+.26f*sin((tick%240)*.02617994f)
                val tip=x+p[13]*u*(.87f+.22f*ramp)
                for(i in -2..2){
                    val xx=tip-p[13]*abs(i)*.12f*u
                    val yy=y-u*(1f+i*.14f)
                    b.rect(xx-.09f*u,yy-.09f*u,xx+.09f*u,yy+.09f*u,
                        if(i==0)0xfffff4dc.toInt() else 0xfff2a2ff.toInt())
                }
            }
            return
        }
        val base=mx+(p[21]+.5-cx).toFloat()*u
        val foot=my+(p[22]-cy).toFloat()*u
        val warning=p[14]==1||p[14]==2
        val impact=mx+(p[17]+.5-cx).toFloat()*u
        val line=my+(p[18]-cy).toFloat()*u
        val color=if(p[19]%2==1)0xffffb562.toInt() else 0xff95e5f9.toInt()
        val span=(p[20]+.5f)*u
        val clock=1f-(p[15]/(if(p[6]>0)p[6].toFloat() else 180f)).coerceIn(0f,1f)
        if(warning){
            b.gradient(impact-span,line-1.8f*u,impact+span,line,0x00000000,(color and 0xffffff) or 0x45000000,crit)
            // Pale lightning needs an edge against bright sky. Trade three
            // orbit sparks for an underlay at the fixed WLD1 boundary.
            // In a nearly full batch admit the original bright rails first.
            val rail=.06f*u
            val baseLine=line+.09f*u
            val railTop=line-u*.8f
            val laneSlots=if(p[7]!=0)10 else 5 // Two posts, two heads, floor, optional flank
            if(b.maxQuads-b.count>=laneSlots+3){
                val ink=0xff251d3b.toInt()
                val pad=rail.coerceIn(1f,2f)
                for(s in -1..1 step 2){
                    val edge=impact+s*span
                    b.rect(edge-rail-pad,railTop-pad,edge+rail+pad,baseLine+pad,ink,crit)
                }
                b.rect(impact-span,line-pad,impact+span,baseLine+pad,ink,crit)
            }
            for(s in -1..1 step 2){
                val edge=impact+s*span
                b.rect(edge-rail,railTop,edge+rail,line,color,crit)
                val head=impact+s*clock*span
                b.rect(head-.17f*u,line-u*.22f,head+.17f*u,line,color,crit)
            }
            b.rect(impact-span,line,impact+span,baseLine,color,crit)
            if(p[7]!=0){
                val flank=impact+p[7]*u
                b.gradient(flank-.5f*u,line-1.8f*u,flank+.5f*u,line,0x00000000,0x85ff7064.toInt(),crit)
                b.strokeRect(flank-.5f*u,line-u*(.4f+clock),flank+.5f*u,line+.09f*u,.07f*u,color,crit)
            }
        }
        // Duel WLD1 publishes the moving weak point in sixteenths of a
        // tile. The head follows that socket. No host-side combat clock.
        val x=if(p[4]>0)mx+(p[2]/16.0-cx).toFloat()*u else base
        val socket=if(p[4]>0)my+(p[3]/16.0-cy).toFloat()*u else foot-.5f*u
        val y=socket-(if(p[14]==4)1.3f else 2.15f+sin(t*3)*.13f)*u
        b.fen(FenArt.HALO,0,x-4.4f*u,y-4.4f*u,8.8f*u,8.8f*u,(color and 0xffffff) or 0x48000000)
        if(p[11]==2){
            for(i in 0..10){
                val xx=x+sin(t*2+i*.36f)*u*.18f
                val yy=y-i*u*.56f
                b.strokeRect(xx-u*.14f,yy-u*.31f,xx+.14f*u,yy+.31f*u,u*.085f,color,crit)
            }
        }
        if(p[11]==2){
            val depth=if(warning)clock else .1f
            for(i in -4..4){
                val xx=impact+(i+.35f*sin(i+t))*u
                val yy=line+u*(.38f+sin(t+i)*.2f)
                b.rect(xx,yy,xx+.27f*u,yy+.1f*u,0xffbc866a.toInt(),crit)
            }
            b.gradient(x-2*u,y,x+2*u,line,0x0ae19e58,((30+depth*35).toInt() shl 24) or 0xe9b06f,crit)
        }
        if(p[11]==3){
            for(i in -1..1 step 2){
                val anchor=x+i*(2.2f+sin(t*4)*.4f)*u
                for(j in 0..10){
                    val f=j*.1f
                    val tx=anchor+i*u*sin(f*3.14f)*.58f
                    val ty=y+(foot-y)*f
                    b.rect(tx,ty,tx+.063f*u,ty+.41f*u,0xada0f8ef.toInt())
                }
                b.fen(FenArt.HALO,0,anchor-u,foot-.44f*u,2*u,.8f*u,0x88aaeeff.toInt())
            }
        }
        if(p[11]==4){
            for(i in 1..6){
                val tip=x+(if(warning)1 else -1)*u*i*.78f
                b.fen(FenArt.GRIT,0,tip,y+u*sin(i*.83f+t),u*.65f,u*.52f,0x99a9faff.toInt())
            }
        }
        if(p[11]>=5){
            val arm=if(p[11]==6||p[11]==10)FenArt.SCRIBE else FenArt.FRACTURE
            val many=if(p[11]==7)5 else if(p[11]==9)8 else 2
            for(j in 0 until many){
                val a=t+j*6.2831853f/many
                val xx=x+if(many==2)(j*2-1)*u*2.7f else cos(a)*u*3.6f
                val yy=y+sin(a)*u*(if(many==2).52f else 2.1f)
                val piece=if(p[11]==7)FenArt.MASK else arm
                b.fen(piece,if(p[11]==8)1 else 0,xx-u,yy-1.1f*u,2*u,2.2f*u,if(p[11]==10)0xffff9966.toInt() else -1,j%2==1)
            }
        }
        // The crown splits into orbiting shards. Its outer points contract
        // on the native impact beat. Keep the core and danger line unobscured.
        if(p[13]==3 && p[14] in 1..3 && b.canFitScene(48)){
            val burst=crescendoName()!=null
            val n=5+p[11]%6
            val radius=if(burst)4.1f-clock*1.5f else 2.65f
            val turn=if(p[11]%2==0)-1f else 1f
            val hue=if(burst)0xffffd579.toInt() else 0xffdc97ff.toInt()
            for(i in 0 until n){
                val a=i*6.2831853f/n + turn*(t*.52f+if(burst)clock*1.6f else 0f)
                val dx=cos(a)
                val dy=sin(a)
                val reach=radius+.22f*sin(t*3f+i)
                val px=x+u*dx*reach
                val py=y+u*dy*reach*.82f
                val q=u*if(burst).13f else .08f
                b.rect(px-q,py-q,px+q,py+q,hue)
                if(burst){
                    val tx=px+dx*u*.29f
                    val ty=py+dy*u*.29f
                    b.rect(tx-q*.52f,ty-q*.52f,tx+q*.52f,ty+q*.52f,0xfffff3d4.toInt())
                }
            }
        }
        val art=when(p[11]){1->FenArt.REGENT;2->FenArt.CARILLON;3->FenArt.WIDOW;4->FenArt.SCRIBE;else->FenArt.MASK}
        val size=if(p[14]==4)2.1f*u else 5f*u
        if(b.artReady) {
            val slot=b.count
            b.fen(art,if(p[11]>=5)p[11]-5 else 0,x-size/2,y-size/2,size,size,
                when {
                    p[5] and 4!=0->0xffffb56c.toInt()
                    p[14]==3 && p[8]==88->0xff89ffda.toInt()
                    p[13]==3 && warning->0xffffa897.toInt()
                    else->-1
                })
            if(b.count>slot && p[11] in 1..10 && p[14] in 1..5){
                // LUMEN command 14. The native pass consumes these four words
                // before submission. The top tint and original Fen UV survive.
                val i=slot*16
                b.floats[i+12]=p[11].toFloat()
                b.floats[i+13]=p[14].toFloat()
                b.floats[i+14]=abs(p[15].toFloat())*(if(p[13]>=2) -1f else 1f)
                b.floats[i+15]=if(tick<=0) 0f else ((tick%240)+1).toFloat()*(if(playerX<x) -1f else 1f)
                b.flags[slot]=14 or crit
            }
        } else b.strokeRect(x-size/2,y-size/2,x+size/2,y+size/2,3f,color,crit)
        val flash=p[5] ushr 6 and 31
        if(flash>0 && (p[5] ushr 11 and 4095)>0 && b.canFitScene(16)){
            val critical=p[5] and 32!=0
            val f=1f-flash/24f
            val hue=((flash*10) shl 24) or when {
                p[5] and (1 shl 23)!=0 -> 0xdc97ff
                critical -> 0xffbc48
                else -> 0xa0faf1
            }
            for(i in 0 until if(critical)14 else 8){
                val a=i*2.4f
                val reach=(.25f+f*(1.1f+i%4*.27f))*u
                val px=x+cos(a)*reach
                val py=socket+sin(a)*reach+f*f*u
                val q=(.095f-.06f*f)*u
                b.rect(px-q,py-q,px+q,py+q,hue)
            }
        }
        // The moving boss cannot occlude the captured warning. Keep the
        // actual strike socket and the last weak-point marks above the art.
        if(warning) AttackWarningArt.draw(b,p[19],impact,line,span,u,clock,tick>0)
        if(p[14]==4 || p[8]==88 || p[5] and 1!=0){
            val center=socket
            val radius=if(p[14]==4).51f*u else .36f*u
            b.fen(FenArt.HALO,0,x-1.5f*u,center-1.5f*u,3*u,3*u,0x8effc776.toInt())
            b.strokeRect(x-radius,center-radius,x+radius,center+radius,.085f*u,0xffffda93.toInt(),crit)
            b.rect(x-.09f*u,center-.09f*u,x+.09f*u,center+.09f*u,0xfffff6d4.toInt(),crit)
        }
        if(warning){
            for(i in 0 until 11){
                val angle=i*(6.2831853f/11f)+t
                val sx=x+cos(angle)*size*.58f
                val sy=y+sin(angle)*size*.58f
                b.rect(sx,sy,sx+.11f*u,sy+.11f*u,color,crit)
            }
        }
    }
    fun animal(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,animate:Boolean,nativeField:Boolean=false,homeMark:Int=0,young:Boolean=false) {
        val p=wild ?: return
        if(p[1] in 4..43){
            val x=mx+((p[2]/16.0-cx)*u).toFloat()
            val y=my+((p[3]/16.0-cy)*u).toFloat()
            if(u<=0f || x !in -2*u..(mx*2+2*u) || y !in -2*u..(my*2+2*u) ||
                p[14]!=0 || abs(p[4])!=1 || p[7] !in 0..239)return
            if(p[1]==18 && p[5]==13) {
                // WLD1 bank pair. Send the unmodified support, phase and pose
                // to command 8 v2. No scene construction on the host.
                if(p[6] !in 0..8191 || b.count>=b.maxQuads)return
                val start=b.count
                b.rect(x,y,u,p[7].toFloat(),0,8)
                if(start==b.count)return
                val i=start*16
                for(j in 4..7)b.floats[i+j]=p[if(j==4)1 else j-1].toFloat()
                b.floats[i+8]=if(animate)1f else 0f
                b.floats[i+15]=2f
                return
            }
            if(nativeField) {
                // WLD1 command revision 3. Copy actor state and the signed
                // sub-tile step. No host animation, palette or simulated gait.
                if(p[5] !in 0..12 || p[6] !in 0..1 || b.count>=b.maxQuads)return
                val start=b.count
                val size=WildScene.bodySize(u,young)
                b.rect(x,y+(u-size)*.5f,size,p[7].toFloat(),0,8)
                if(start==b.count)return
                val i=start*16
                b.floats[i+4]=p[1].toFloat()
                b.floats[i+5]=p[4].toFloat()
                b.floats[i+6]=p[5].toFloat()
                b.floats[i+7]=p[6].toFloat()
                b.floats[i+8]=if(animate)1f else 0f
                b.floats[i+9]=Math.floorMod(p[2]*p[4],16).toFloat()
                // WLD1 remains valid without a matching WLF1 home.
                if(homeMark in 1..32768)b.floats[i+10]=homeMark.toFloat()
                if(young)b.floats[i+12]=1f
                b.floats[i+15]=3f
                return
            }
            val art=fauna[p[1]-4]
            val alert=p[5] in 8..9
            val sign=p[4]
            val mark=if(alert || p[5]==11 || p[5]==12)2 else 0
            // Atomic admission. The scene batch has no HUD reserve. The
            // foreground HUD and Surveyor have separate budgets.
            if(b.maxQuads-b.count<art.strokes.size+mark){b.cull();return}
            val critical=LumenQuadBatch.FLAG_CRITICAL
            val beat=if(animate && p[6]==0)sin(p[7]*.26f)else 0f
            val w=u*(if(p[5]==9).155f else .129f)
            val h=u*(if(p[5]==8).081f else .111f)
            val top=y+(if(art.rig==0)u*.5f-art.rows.size*h else -art.rows.size*h*.5f)
            for(run in art.strokes){
                val row=(run ushr 8) and 15
                val l=run and 15
                val r=(run ushr 4) and 15
                val col=if(sign==1)l else art.width-r
                val tail=if(art.rig==2 && l<3)beat else 0f
                val leg=if(art.rig==0 && row>=art.rows.size-2)beat*.57f else 0f
                val wing=if(art.rig==1 && row<art.rows.size/2)min(0f,beat)*.67f else 0f
                val left=x+(col-art.width*.5f+leg)*w
                val y0=top+(row+tail+wing)*h
                val color=when((run ushr 12).toChar()){
                    '+'->if(alert)0xffff9855.toInt() else 0xffffeec0.toInt()
                    '@'->0xff251d39.toInt()
                    '*'->if(alert)0xffff4d30.toInt() else 0xff191322.toInt()
                    else->0xff000000.toInt() or art.tint
                }
                b.rect(left,y0,left+(r-l)*w,y0+h,color,critical)
            }
            if(alert){
                b.rect(x-w*.62f,top-.66f*u,x+w*.62f,top-.29f*u,0xffff9052.toInt(),critical)
                b.rect(x-w*.62f,top-.24f*u,x+w*.62f,top-.09f*u,0xfffff0b6.toInt(),critical)
            } else if(mark!=0){
                val ink=if(p[5]==11)0xffb6ffa9.toInt() else 0xff81ffef.toInt()
                b.rect(x-w,top-u*.38f,x+w,top-u*.26f,ink,critical)
                b.rect(x-w*.5f,top-u*.26f,x+w*.5f,top-u*.12f,ink,critical)
            }
            return
        }
        if(p[1] !in 1..3)return
        val start=b.count
        b.rect(mx+((p[2]/16.0-cx)*u).toFloat(),my+((p[3]/16.0-cy)*u).toFloat(),u,if(animate)p[7].toFloat() else 0f,0,8)
        if(start==b.count)return
        val i=start*16
        b.floats[i+4]=p[1].toFloat()
        b.floats[i+5]=p[4].toFloat()
        b.floats[i+6]=p[5].toFloat()
        b.floats[i+7]=p[6].toFloat()
        b.floats[i+15]=1f
    }
    fun deepSky(b:LumenQuadBatch,my:Float,cx:Double,cy:Double,u:Float,tick:Long,region:Int,datum:Double) {
        val start=b.count
        b.rect((cx%256).toFloat(),(cy%256).toFloat(),u,(tick%240).toFloat(),0,7)
        if(start!=b.count){
            b.floats[start*16+4]=(3+region-20).toFloat()
            b.floats[start*16+5]=((my+((datum-cy)*u).toFloat())/(my*2f).coerceAtLeast(1f)).coerceIn(0f,1f)
            b.floats[start*16+15]=1f
        }
    }
    fun horizon(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,tick:Long,skyDrawn:Boolean=false) {
        if(deepBackdrop(cy)){
            if(!skyDrawn)deepSky(b,my,cx,cy,u,tick,regionId,a[16].toDouble())
            return
        }
        if(!expedition || a[2]==0)return
        val start=b.count
        val bell=if(a[2]==1)when(a[20]){0x534b03->4;0x534b02->8;else->0} else 0
        val paired=bell==4 && a[24] in 1..4 && a[6] ushr 16 in 4..7
        // One existing native ruin descriptor. Show the next physical ring
        // once the camera is nearer it. Its live supports come from Rust.
        // Steering and repair still use the actual interaction at a[3..5].
        val next=paired && a[22]<a[4] && cy<(a[4].toDouble()+a[22])*.5-3.5
        val x=if(next)a[21] else a[3]
        val y=if(next)a[22] else a[4]
        b.rect(mx+((x+.5-cx)*u).toFloat(),my+((y-cy)*u).toFloat(),u,(tick%240).toFloat(),0,7)
        if(start==b.count)return
        val i=start*16
        b.floats[i+4]=a[2].toFloat()
        b.floats[i+5]=(a[5]-a[4]).toFloat()
        b.floats[i+6]=(if(a[2]==3)a[6]-a[4] else if(paired)a[6] and 65535 else a[6]).toFloat()
        b.floats[i+7]=(if(next)a[6] ushr 16 else a[7]+2*a[13]+bell).toFloat()
        for(j in 0..6)b.floats[i+8+j]=a[20+j].toFloat()
        if(next)b.floats[i+12]=(a[24]+1).toFloat()
        if(bell==8)b.floats[i+9]=(a[21]-a[3]).toFloat()
        b.floats[i+15]=(cx%256).toFloat()
    }

    fun encode(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,datum:Int,tick:Long) {
        if(expedition) return
        fun x(col:Int)=mx+(col-cx).toFloat()*u
        fun y(row:Int)=my+(row-cy).toFloat()*u
        val gold=0xffffda84.toInt()
        val hot=0xffff785d.toInt()
        val critical=LumenQuadBatch.FLAG_CRITICAL
        if(western && abs(cx-a[8])<mx/u+5 && a[16]>=0) {
            val side=a[6]
            val base=y(a[9])
            val hub=x(a[8])+.5f*u
            val start=if(side==1) hub-.5f*u else hub-3.5f*u
            val powered=a[14]>0
            if(a[16]!=1 && a[16]!=2) {
                b.fen(FenArt.INTAKE,a[12]-1,start,base-3.55f*u,4f*u,3.55f*u,flip=side<0)
                if(powered) {
                    val lip=base-(if(a[12]==1) 2.8f else .83f)*u
                    for (i in 0..8) {
                        val phase=(tick/3+i).mod(9)
                        val px=hub+side*(8-i)*.34f*u
                        val py=lip+(base-.45f*u-lip)*i/9
                        b.rect(px-.2f*u,py,px+.2f*u,py+.12f*u,
                            if(phase==0) -1 else 0xff82ccbe.toInt())
                    }
                    b.gradient(hub-u,base-2*u,hub+u,base,0x00ffe496,0x80ffc164.toInt())
                }
                val axle=hub-side*.72f*u
                b.rect(min(hub,axle),base-1.1f*u,max(hub,axle),base-.92f*u,0xff784358.toInt())
                if(b.artReady) b.fen(FenArt.WHEEL,if(powered) ((tick/(if(a[14]>500) 4 else 8))%6).toInt() else 0,
                    axle-u,base-2*u,u*2,u*2,flip=side<0)
                else b.strokeRect(axle-u,base-2*u,axle+u,base,2f,gold,critical)
            }
            if(!powered) for(i in 0..1) {
                val col=if(a[16]==1) a[8] else a[25+i]
                val build=a[16]==1 || a[12]==1 || (a[12]==3 && i==0)
                val py=if(build && a[16]!=1) base-u else base
                val px=x(col)
                b.strokeRect(px,py,px+u,py+u,1.5f,gold,critical)
                b.rect(px+.21f*u,py+.44f*u,px+.79f*u,py+.55f*u,gold,critical)
                if(build) b.rect(px+.44f*u,py+.21f*u,px+.55f*u,py+.79f*u,gold,critical)
                if(a[16]==1) break
            }
        }
        if(!western && !fighting && a[9]>0 && abs(cx-a[8])<mx/u+3) {
            val l=x(a[8])
            val base=y(a[9])
            if(b.artReady) {
                b.fen(FenArt.SPIRE,0,l-u*.62f,base-4.5f*u,2.24f*u,4.5f*u)
                if(!has(4096)) b.fen(FenArt.GRIT,0,l,base-2.3f*u,u,u)
                val t=(tick%180)*Math.PI/90
                b.fen(FenArt.MOTH,((tick/5)%4).toInt(),l+cos(t).toFloat()*u,
                    base-(2.8f+sin(t).toFloat()*.36f)*u,u*.78f,u*.6f)
            } else b.strokeRect(l,base-4*u,l+u,base,2f,gold,critical)
        }
        if(!fighting && a[13]!=0) {
            val l=x(a[14])
            val top=y(a[15]-1)
            val anchor=if(a[13]<0) l else l+u
            b.rect(anchor-u*.1f,top,anchor+u*.1f,top+u*.2f,gold,critical)
            for(i in 0..6) {
                val px=anchor-a[13]*i*.08f*u
                b.rect(px,top+i*.16f*u,px+u*.09f,top+(i+1)*.16f*u,gold,critical)
            }
        }
        if(abs(cx-spring)>mx/u+16) return
        fun find(i:Int,art:Int){
            if(a[17+i]==0) return
            val l=x(spring-5+i)
            val base=y(a[17+i])
            if(b.artReady) b.fen(FenArt.FIND,art,l,base-u*1.2f,u,u*1.2f)
            else b.strokeRect(l+.2f*u,base-.8f*u,l+.8f*u,base,2f,gold,critical)
        }
        if(has(32)) find(0,if(has(512)) 11 else 7)
        else if(has(16)) find(0,7)
        else if(a[17]!=0) b.fen(FenArt.ROOTS,1,x(spring-5),y(a[17])-u,u,u)
        if(a[18]!=0 && a[4]==0 && b.artReady)
            b.fen(FenArt.FIND,0,x(spring-4)-u*.26f,y(a[18])-1.85f*u,1.25f*u,1.85f*u)
        else find(1,a[4])
        if(!has(1)) find(2,2)
        if(!has(2)) find(3,3)
        find(4,if(has(1024)) 9 else 4)
        if(!has(8)) find(6,5)
        if(!western && has(16) && a[26]!=0) {
            val l=x(spring)
            val base=y(datum+2)
            b.gradient(l,base-u*2,l+u,base,0x20ffe7ac,0x78ffb55a)
            b.fen(FenArt.FIND,if(has(64)) 10 else 8,l,base-u*1.2f,u,u*1.2f)
            for(i in 0..2) {
                val mark=l+(.14f+i*.28f)*u
                val high=if((i%2==0)==(a[25]==1)) .15f else .32f
                b.rect(mark,base-(1.5f+high)*u,mark+.12f*u,base-1.5f*u,if(i<a[6]) -1 else gold)
            }
        }
        if(!fighting && a[7]!=0) {
            val l=x(spring-1)
            val base=y(a[21])
            if(b.artReady) b.fen(FenArt.HERON,if(a[7]==3) 1 else 0,l-.25f*u,base-u*2,1.7f*u,u*2)
            else b.strokeRect(l,base-2*u,l+u,base,2f,hot,critical)
            if(a[7] in 2..3 && !has(1024)) {
                b.strokeRect(l,base-u,l+2*u,base,2f,hot,critical)
                b.fen(FenArt.REED,4,l,base-.6f*u,u,.6f*u)
            }
        }
        if(has(256)) {
            val top=y(datum-5)+.14f*u
            for(i in -14..10) {
                if(i in -2..-1) continue
                val l=x(spring+i)
                b.rect(l,top,l+.94f*u,top+.09f*u,if((tick/6-i).mod(9)==0) -1 else gold)
                b.gradient(l,top,l+.94f*u,top+.42f*u,0x73ffab64,0x00ffa463)
            }
        }
        if(!fighting) return
        val l=x(a[8])
        fun bank(col:Int):Float {
            val shift=8*(col-spring-2).coerceIn(0,3)
            return y((a[7] shr shift).toByte().toInt())
        }
        val base=bank(a[8])
        val pose=if(a[9]==0 || (a[16]==3 && verb!=44)) 2 else if(a[14]==1) 1 else 0
        if(b.artReady) b.fen(FenArt.REGENT,pose,l-1.1f*u,base-3.5f*u,3.2f*u,3.5f*u)
        else {
            b.strokeRect(l-u,base-3*u,l+2*u,base,3f,gold,critical)
            b.pixelDisc(l+u*.5f,base-u*2,u*.35f,hot)
        }
        if(a[6]<0) {
            b.strokeRect(mx-.57f*u,my-.9f*u,mx+.57f*u,my+.6f*u,max(1f,.09f*u),gold,critical)
        }
        if(a[6]>0) {
            val blade=(9-a[6])*.16f
            val hand=if(l+u/2>mx) 1 else -1
            b.rect(mx+hand*.27f*u-.12f*u,my+(.35f-blade)*u,mx+hand*.27f*u+.12f*u,my+(.44f-blade)*u,-1,critical)
        }
        if(a[16] in 1..2 && a[14]==1) {
            val col=a[12]
            val foot=bank(col)
            val tint=if(a[16]==2) hot else gold
            b.strokeRect(x(col),foot-u,x(col+1),foot,2f,tint,critical)
            for(i in 0..2) {
                val tine=x(col)+(.16f+i*.28f)*u
                b.rect(tine,foot-u*(if(a[16]==2) .92f else .32f),tine+u*.12f,foot,tint,critical)
            }
            if(a[16]==2) b.fen(FenArt.ROOTS,2,x(col),foot-u,u,u)
        } else if(a[16] in 1..2 && a[13]>0) {
            val tint=if(a[16]==2) hot else gold
            for(i in -a[13]..a[13]) {
                val col=a[12]+i
                if(col !in spring+2..spring+5) continue
                val h=sqrt((a[13]*a[13]-i*i).toFloat()).toInt()
                val t=y(a[24])+(a[15]-h-1)*u
                val bot=min(bank(col),y(a[24])+(a[15]+h)*u)
                if(bot<=t) continue
                b.strokeRect(x(col),t,x(col+1),bot,max(1f,u*.055f),tint,critical)
                b.rect(x(col),bot-u*.14f,x(col+1),bot,tint,critical)
                if(a[16]==2) b.fen(FenArt.ROOTS,2,x(col),bot-u,u,u)
            }
        }
    }

    fun hud(b:LumenQuadBatch,font:LumenUiAtlas,left:Float,top:Float,w:Float,h:Float) {
        val crit=LumenQuadBatch.FLAG_CRITICAL
        val gold=FieldCaption.GOLD
        val mid=left+w*.5f
        if(expedition && wild!=null && !duel && !calling(wild) && (verb==0 || verb in 60..78)) {
            val mark=when {
                SeamGarden.sheltered(wild) -> 17
                wild[11]>0 -> 18
                SeamGarden.present(wild) -> 13
                verb==65 || verb==66 -> 2
                verb in 60..64 || verb==68 || verb==69 -> 32
                verb in 70..74 -> 4
                else -> 0
            }
            // The central alert owns "Dodge" and the timed Wayside tip.
            // Keep the location readable during a strike or a brew.
            FieldStrip.trail(b,font,left,top,w,h,prompt(),wildInfo(wild,strip=roots?.dead==false),mark,actionable)
            return
        }
        FieldCaption.enamel(b,left,top,left+w,top+h,h/32,if(actionable)gold else FieldCaption.JADE,crit)
        fun line(text:String,center:Float,y:Float,size:Float,room:Float,color:Int){
            val height=min(size,room/font.measureWidth(text,1f).coerceAtLeast(1f))
            b.text(font,text,center-font.measureWidth(text,height)*.5f,y,height,color,crit)
        }
        val icon=when(verb){1->0;2->2;3->3;4->4;5->5;6,7->7;9,14,33->10;else->-1}
        if(icon>=0 && b.artReady) b.fen(FenArt.FIND,icon,left+h*.08f,top+h*.22f,h*.42f,h*.52f)
        if(verb==46) {
            b.rect(mid-1f,top,mid+1f,top+h,gold,crit)
            for(side in 1..2) {
                val at=left+w*(if(side==1) .25f else .75f)
                line(socket(side),at,top+h*.1f,h*.35f,w*.45f,if(accepts((at-left)/w)) gold else -1)
                val dx=a[24+side]-a[8]
                line(if(dx<0) "West "+(-dx) else "East "+dx,at,top+h*.55f,h*.28f,w*.42f,-1)
            }
        } else if (fighting && (verb in 11..13 || verb==43)) {
            val start = when (verb) { 11 -> 0f; 12 -> .6f; else -> .4f }
            val end = when (verb) { 11 -> .4f; 12 -> 1f; else -> .6f }
            val hue = if (verb == 11) 0xffffbb77.toInt() else 0xff92f5d9.toInt()
            b.rect(left+w*start,top,left+w*end,top+h,0x3026b5ad,crit)
            b.strokeRect(left+w*start,top,left+w*end,top+h,2f,hue,crit)
            if (verb == 43) {
                line("Thorns",left+w*.2f,top+.3f*h,h*.36f,.35f*w,gold)
                line("Jump",mid,top+.3f*h,h*.35f,.18f*w,hue)
                line("or step out",left+w*.8f,top+.3f*h,h*.31f,.36f*w,-1)
            } else if (verb == 13) {
                line("Claim",mid,top+.32f*h,h*.32f,.18f*w,hue)
                line("Marsh Seal",left+w*.2f,top+.32f*h,h*.32f,.37f*w,gold)
                line("Light flume",left+w*.8f,top+.32f*h,h*.32f,.37f*w,gold)
            } else {
                val guard = verb == 11
                val button = left + w * if (guard) .2f else .8f
                val stats = left + w * if (guard) .7f else .3f
                val cue = if (!guard) "Open seed" else if (a[14]==1) "Thorns" else "Snare"
                line(if (guard) "Guard" else "Strike",button,top+h*.09f,h*.38f,w*.36f,hue)
                line(cue,button,top+h*.55f,h*.29f,w*.36f,-1)
                line("Reed Regent "+a[9],stats,top+h*.09f,h*.34f,w*.56f,gold)
                line("Phase "+a[10]+"   Life "+a[5],stats,top+h*.55f,h*.29f,w*.56f,-1)
            }
        } else if(verb==8){
            line("I",left+w*.16f,top+h*.29f,h*.4f,w*.25f,gold)
            line(prompt(),mid,top+h*.33f,h*.3f,w*.45f,-1)
            line("II",left+w*.84f,top+h*.29f,h*.4f,w*.25f,gold)
        } else {
            line(prompt(),if(icon>=0) mid+.24f*h else mid,top+h*.09f,h*.36f,if(icon>=0) w-.72f*h else w*.93f,if(actionable) gold else -1)
            val info=if(wild!=null) wildInfo(wild) else if(expedition) hint() else if(western && a[14]>0) family+"   Flow "+a[14]+"   Fiber "+a[3]
                else if(fighting) "Regent "+a[9]+"    Phase "+a[10]+"    Life "+a[5]
                else if(has(8192)) "Wall hook   Fiber "+a[3]+"   Life "+a[5]
                else if(has(512) && verb!=40 && !has(4096) && a[12]>0) "Fiber "+a[3]+"   Spire east "+a[12]
                else "Fiber "+a[3]+(if(has(1)&&!has(32)) "   Edge" else "")+
                    (if(has(2)&&!has(16)) "   Amber" else "")+(if(has(64)) "   Drive" else "")+
                    (if(has(256)) "   Seal" else "")+"   Life "+a[5]
            // Leave the bottom 16% clear for the two combat meters.
            if(duel) line(info,mid,top+h*.49f,h*.28f,w*.9f,0xff9de4d1.toInt())
            else line(info,mid,top+h*.55f,h*.30f,w*.9f,0xff9de4d1.toInt())
        }
    }
}
