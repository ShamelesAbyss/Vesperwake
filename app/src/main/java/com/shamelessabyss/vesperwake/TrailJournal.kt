// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.BackpackCatalog.Plan
import com.shamelessabyss.vesperwake.core.Tile

/** One paused publication. A link navigates to another view. It never carries
 * a command, prices, a native revision, or a second copy of world history. */
internal class TrailJournal private constructor(
    private val road:WaterRoad,private val p:IntArray,private val panel:RootsPanel,
    private val stock:BackpackCatalog.Snapshot,private val stores:NightStores?,private val guide:HuntGuide
) {
    enum class Page(val title:String) { NOW("Around you"), GUIDE("Field guide"), RECORD("Discoveries") }
    sealed interface Link {
        data class Work(val tab:Int):Link
        data class Recipe(val plan:Plan):Link
        data class Hunt(val id:Int):Link
        data class Follow(val place:NightHeading):Link
        data class Home(val point:NightStores.Location):Link
        data object Build:Link
        data object Map:Link
        data object Defense:Link
        data object FieldReport:Link
    }
    enum class Portrait { SEDGE, RUSK }
    data class Note(val title:String,val text:String,val badge:Int,val links:List<Link> = emptyList(),
                    val illustration:HorizonMark?=null,val portrait:Portrait?=null,
                    val workshop:Understory?=null,val pollen:FoxgloveInk?=null,
                    val gills:GillsongInk?=null,val crossing:Boolean=false)

    companion object {
        fun read(road:WaterRoad?,stock:BackpackCatalog.Snapshot,stores:NightStores?,guide:HuntGuide):TrailJournal? {
            if(road==null || !road.expedition || road.session<=0)return null
            val panel=road.roots ?: return null
            if(panel.p.size!=28 || panel.p[0]!=RootsPanel.QUERY || panel.p[7] !in 1..100)return null
            val p=road.wild ?: return null
            if(p.size!=28 || p[0]!=0x574c4431 || p[14]!=0 || p[26]==90 || p[24] !in 0..3)return null
            // Between call and first warning WLD1 already holds health and
            // arena coordinates. Never turn an incomplete page into a story.
            if(p[12]!=RootsPanel.victoryMask(p) || p[23]!=Integer.bitCount(p[12] and 255))return null
            if(p[22] and 1==0 && p[12]!=0 || p[22] and 1!=0 && p[24]==0)return null
            if(p[24]==1 && p[12] and 128!=0 || p[24]==2 && p[12] and 64!=0)return null
            if(p[22] and 16!=0 && NightfallEnding.read(p)==null)return null
            return TrailJournal(road,p,panel,stock,stores?.takeIf { it.session==0L || it.session==road.session },guide)
        }
    }

    private val awakened=p[22] and 1!=0
    private val river=panel.tabCount==6
    // Older rivers have six tabs too. Only a valid BRD1 in this session
    // means a family can settle here.
    private val grazers=stores?.takeIf { it.session==road.session }?.grazers
    private val stone=stock.material(Tile.STONE)?.count ?: 0
    private val earth=stock.material(Tile.EARTH)?.count ?: 0
    private val claim=NightfallEnding.read(p)
    private val stoneIcon=nightToolArt(Tile.STONE)
    private val mossIcon=nightToolArt(Tile.MOSS)
    private val lampIcon=nightToolArt(Tile.LUMEN)
    private val flags=road.landmarks.filter { it.known || road.regionId in 1..8 }
    private val survey=road.sites?.takeIf { it.mask in 0..511 }
    private val known=survey?.let { sheet ->
        sheet.places.filter { it.code in '1'..'9' && sheet.mask and (1 shl (it.code-'1'))!=0 }.distinctBy { it.code }
    }.orEmpty()
    // A world slot can be replaced while the first store read is in flight.
    private val home=stores?.takeIf { it.session==road.session }?.home?.takeIf {
        (it.label=="Home" || it.label=="Repair home") && NightHeading.inBounds(it)
    }
    // A recipe is not a dose. Only the current WLD1 marks an unexpired brew.
    val pollen get()=when {
        !BlightFlora.ripeVine(road.scenery?.blight) -> null
        BlightFlora.wax(p) -> FoxgloveInk.WAX
        else -> FoxgloveInk.VEIL
    }
    val plate get()=HomewardInk(known.fold(0) { bits,place -> bits or (1 shl (place.code-'1')) },
        p[12],when(home?.label) {
            "Home" -> HomewardInk.Hearth.CABIN
            "Repair home" -> HomewardInk.Hearth.DAMAGED
            else -> HomewardInk.Hearth.CLEARING
        })
    val recordLine get()=road.region+"   ·   "+if(p[24]==0)"Unbound" else SeamGarden.name(p[24])
    val introduction get()=!awakened
    val line get()=road.region+"   ·   "+if(awakened)guide.heading()
        else if(p[24]==0)"The first Chime" else SeamGarden.name(p[24])

    fun entries(page:Page)=when(page) {
        Page.NOW -> now()
        Page.GUIDE -> guidebook()
        Page.RECORD -> record()
    }

    private fun chime():Note {
        val links=mutableListOf<Link>()
        val press=stock.formula(Plan.PRESS_STONE.key)
        val short=(3-stone).coerceAtLeast(0)
        val ready=when(p[24]) {
            0->road.slot(4)==81 && road.slot(5)==82
            else->road.slot(4)==99
        }
        val step=when {
            short==0 && ready && p[24]==0 ->
                "On Trail, spend 3 stone once. Chime / Null binds this world to the Hollow Choir. Chime / Rot binds it to the Saint of Wax. The choice is permanent."
            short==0 && ready ->
                "On Trail, Awaken Chime costs 3 stone. You keep "+SeamGarden.name(p[24])+"."
            short==0 -> "Return to Trail and check the live Chime offer before spending your stone."
            else -> {
                if(press!=null)links.add(Link.Recipe(press.plan))
                val batches=minOf(short,press?.maxBatch ?: 0)
                val pressNow=if(batches>0)"You can press $batches stone now. " else ""
                val dig=when(road.slot(3)) {
                    80->"Trail offers Cut down here."
                    95->"Center yourself over a tile before cutting down."
                    else->"Aim the pick at exposed stone below the soil."
                }
                val needed=short*2-earth
                val extra=if(needed>0)" Mine $needed more earth to press all the missing stone." else ""
                "$dig ${pressNow}Two earth make one stone.$extra"
            }
        }
        links.add(Link.Work(0))
        val title=if(guide.optionalChime)"Optional Chime" else if(short==0)"Wake the Chime" else "Gather stone"
        val choice=if(guide.optionalChime)"Choose the Chime or your first relic for lift and deeper cuts. " else ""
        return Note(title+if(short>0)"   ·   $stone of 3" else "",choice+step,stoneIcon,links)
    }

    private fun paths():Note {
        val fishing=if(!river)"" else if((stock.material(Tile.MOSS)?.count ?: 0)>0)
            " At an inland bank, cast in Market. Reel on a bite for Lumen or sell for 25 copper without timber. Each catch costs 1 moss."
        else " Bring 1 moss to a fishing bank and cast in Market."
        val actions=buildList {
            add(Link.Work(1)); add(Link.Build)
            if(river)add(Link.Work(3))
            add(Link.Map)
        }
        val place=when {
            panel.p[8]>0 -> "A stack of timber could be the start of a cabin. Try the house plan on a dry ledge."
            earth>0 -> "An earth step can turn a steep bank into a crossing. Use Build to leave a way home."
            else -> "A tree can become a cabin. Make an axe in Grove, collect the logs and plant a seed in the clearing."
        }
        return Note("Make your own trail",place+fishing+" Or follow a flag into the unknown.",mossIcon,actions)
    }

    private fun now()=buildList {
        val local=guide.optionalChime && guide.canCall(guide.station)
        val trace=guide.sign
        val garden=if(river && !awakened && SeamGarden.present(p)) {
            val echo=SeamGarden.echo(p)
            val recipe=if(echo)"One stone makes an Echo. Keep two more for the Choir."
                else "One moss makes Wax. Keep one more for the Saint. Wax also heals up to 20 life."
            val practice=when {
                p[16] in 97..98 -> "Your brew is active. "
                SeamGarden.wayside(p) -> "The buds have answered both lights. "
                else -> "Keep the natural floor. In Build, place one Lumen on each side at foot height, one or two tiles away. Keep both paths clear. "
            }
            Note(if(echo)"The silver garden" else "The honey garden",
                practice+recipe+" Brew on Trail for one extra life in a hunt called within 30 seconds. Remove both lamps to fight here, or leave them for your return.",
                lampIcon,listOf(Link.Work(0),Link.Build))
        } else null
        road.house?.takeIf { river && it.bankOffset!=0 }?.let { cabin ->
            val direction=if(cabin.bankOffset>0)"east" else "west"
            val distance=kotlin.math.abs(cabin.bankOffset)
            val words=when(cabin.bankStage) {
                2 -> "There! See the amber tails? Come back to my post and reel in Market before it slips away."
                1 -> "I’ve got your line. Walk home if you like. Keep your feet on the path and watch for my amber flag."
                else -> "Orrin taught me this knot on a moving ferry. A board under a dry roof is luxury. Stand at my post and cast in Market with one moss. I’ll mind the line while you walk home."
            }
            add(Note("Sedge   ·   Net-mender","“$words”\n\nFishing post   ·   $distance tiles $direction of home   ·   ${cabin.x+cabin.bankOffset}, ${cabin.y}",
                mossIcon,listOf(Link.Work(3)),portrait=Portrait.SEDGE))
        }
        road.house?.takeIf { river && it.roost!=0 }?.let { cabin ->
            val story=when {
                cabin.roost==2 -> "Rusk spreads both wings. While the kite can see you here, diving hunters turn away. Ground hunters and bosses still hunt."
                cabin.bankStage==2 -> "The amber flag goes up. Rusk leans over the eaves. Sedge won’t share a catch twice."
                cabin.bankOffset!=0 -> "A length of green fishing twine holds the nest together. Sedge swears the kite asked first."
                else -> "Three boards in the Loft and a stranger has moved in. Look for a forked tail above the door."
            }
            add(Note("Rusk   ·   Red kite",story+"\n\nThe roof is a lookout. Leave the two rows above it open.",stoneIcon,listOf(Link.Build),portrait=Portrait.RUSK))
        }
        road.understory?.let { bed ->
            val voices=buildString {
                fun voice(person:Understory,other:Understory?) {
                    append(Thimblewick.name(person)).append("   “").append(Thimblewick.words(person,other)).append("”")
                }
                voice(bed,bed.sibling)
                bed.sibling?.let { append('\n'); voice(it,bed) }
                Thimblewick.custom(bed)?.let { append("\n\n").append(it) }
            }
            add(Note("Thimblewick   ·   The cup and spindle",voices,mossIcon,listOf(Link.Build,Link.Work(1)),workshop=bed))
            if(bed.stage==3 && bed.sibling?.stage==3) {
                add(Note("The third bowl",
                    "Purl   “Two bowls for us. The little one is yours. Mallow made it the day you came.”\n\n"+
                    "When hurt, stand between the two beds and open Camp. Bring one wood to rest for 15 life. "+
                    "If you carry moss, the stew uses one moss too and restores 40. Leave both beds growing for your next visit.",
                    mossIcon,listOf(Link.Work(6))))
            }
        }
        if(BuildConfig.MYCELITH && road.velvet==null)Sporelight.fieldNote(panel)?.let {
            add(Note("Sporelight   ·   The little shelves",it,lampIcon,listOf(Link.Build,Link.Work(1))))
        }
        road.scenery?.blight?.let { flowers ->
            val nest=BlightFlora.pip(flowers)
            if(river && nest>=0) {
                val at=4+3*nest
                val x=flowers[at]
                val y=flowers[at+1]
                val west=nest>0 && flowers[at-3]==x-1 && flowers[at-1]>=8
                val east=nest+1<flowers[3] && flowers[at+3]==x+1 && flowers[at+5]>=8
                val cutting=when {
                    west && east -> "either glinting vine beside the nest"
                    west -> "the glinting vine just west of the nest"
                    else -> "the glinting vine just east of the nest"
                }
                add(Note("Pip   ·   A button for a blanket",
                    "“I once mended my cuff with a green button. Pip unpicked it in my sleep.”   — Ivy\n\n"+
                    "The striped tail marks Pip’s nest at $x, $y. Mine $cutting. Leave the nest standing and Pip shares one moss if you have room.",
                    mossIcon,listOf(Link.Work(2)),pollen=when {
                        west && east -> FoxgloveInk.PIP_BOTH
                        west -> FoxgloveInk.PIP_WEST
                        else -> FoxgloveInk.PIP_EAST
                    }))
            }
            val perch=BlightFlora.shuttle(flowers)
            if(river && perch>=0) {
                val at=4+3*perch
                add(Note("Shuttle   ·   A stitch in the dark",
                    "“See that thread? I’d trade my whole loom for one spool.”   — Purl\n\n"+
                    "Stand on the stone orchid at ${flowers[at]}, ${flowers[at+1]}. The little moth can catch one pack hunter’s bolt. The orchid closes and must flower again. Mine it while it glints if you’d prefer a ward.",
                    lampIcon,listOf(Link.Defense)))
            }
        }
        pollen?.let { print ->
            val clue=if(print==FoxgloveInk.WAX)
                "Your Wax is warm. Look for twin glints of mint and gold. Crouch on that vine before a pack hunter takes aim. Jump toward the hunter just before it fires. It aims where you crouched. Jump straight up and you may land on the bolt."
            else "Crouch on a glinting gold vine before a pack hunter takes aim. The pollen buys a longer warning. A Wax brew can leave your scent behind when you jump. Cut the vine for health instead, or contain it with Lumen."
            add(Note("Pollenveil   ·   A hunter loses the scent",clue,mossIcon,listOf(Link.Defense),pollen=print))
        }
        if(!local && garden!=null)add(garden)
        if(!awakened && !local) {
            if(guide.optionalChime) {
                add(paths())
                if(trace==null)add(chime())
            } else {
                // A permanent choice on an old unbound save must stay explicit.
                add(chime())
                add(paths())
            }
        }
        if(!awakened && !guide.optionalChime) {
            add(Note("After the Chime","Keep one more stone for the Reed Regent. A call starts the fight. Taking the relic spends the stone.",1,listOf(Link.Hunt(1))))
        } else if(claim!=null) {
            add(Note(claim.title,"All relics claimed. Open Pause to read your ending. The land stays open for building and rematches.",lampIcon))
        } else guide.next?.let { hunt ->
            val here=guide.station==hunt.id
            val next=when {
                guide.canCall(hunt.id) -> "The call is ready here. Choose Call on Trail. Keep the offering until you take the relic."+
                    if(local)" Your first relic grants lift and deeper cuts." else ""
                here -> "Bring the offering below. Check the ground and watch Trail for Call."
                trace==hunt -> guide.objective()
                else -> guide.directions(hunt)
            }
            val icon=when(trace?.id) {7->22;8->23;else->1}
            add(Note(hunt.title,next,icon,listOf(Link.Hunt(hunt.id),Link.Work(0))))
            val recipes=guide.recipes(hunt).map { Link.Recipe(it.plan) }
            add(Note(guide.supplyHeading(hunt),guide.supplies(hunt).joinToString("\n"),stoneIcon,recipes))
            if(hunt.id==1)add(Note("Against the Regent","Deflect the Snare and ground the Thorns. Aim at the gold mark, then strike the open core. The Marsh Seal unlocks riding.",6,listOf(Link.Defense)))
        }
        if(trace!=null)add(chime())
        if(local) {
            if(garden!=null)add(garden)
            add(paths())
            add(chime())
        }
        if(grazers?.species!=null && grazers.nest==null) {
            add(Note("${grazers.species}   ·   Nesting ground",
                "Two grazers are resting here. Bring 2 moss and check Field report to give one family a permanent nest.",
                mossIcon,listOf(Link.FieldReport)))
        }
        if(!awakened) {
            add(Note("Leave a way back","Select the pick in the hotbar. Aim into the ground and hold Use. Cut steps down the side of the shaft. Select earth to place a foothold if you get stuck.",0))
        }
        if(awakened && p[24]==3 && p[12] and 192!=192) {
            val open=(7..8).filterNot(guide::claimed)
            val text=if(SeamGarden.contested(p)) {
                val local=if(SeamGarden.echo(p))"The Choir holds this bank." else "The Saint holds this bank."
                "$local Rain and water favor gold. Dry ground favors violet. A lamp keeps both at bay."
            } else open.joinToString("\n") { id ->
                val target=HuntNotes.routes[id-1]
                val site=if(id==7)"crystal chamber" else "orchard"
                target.title+" · "+(guide.band(target) ?: "Seek the $site.")
            }
            add(Note("The two territories",text,if(7 in open)22 else 23,open.map { Link.Hunt(it) }))
        }
        if(river && p[23]>=6 && (guide.claimed(7) || guide.claimed(8))) {
            val span=if(claim!=null)"90" else "60"
            add(Note(if(SeamGarden.restored(p))"Dawnwell   ·   Lit" else "Build a Dawnwell",
                "Find a seam whose regional relic you hold. Stand on its natural floor and place a lamp on each side at foot height, one or two tiles away. Keep the light paths open. " +
                "Brew on Trail for up to 20 health, an 8-second impact ward and an extra boss life if you call within $span seconds. Mine the lamps to return the seam to the wild.",
                lampIcon,listOf(Link.Work(0))))
        }
        if(river)guide.harvest()?.let { add(Note("The ripe seam",it,if(guide.claimed(7))18 else 19,listOf(Link.Work(5)))) }
        stores?.dropped?.let { pack ->
            add(Note("Lost pack","A pack waits at ${pack.x}, ${pack.y}. Stand beside it and open Market to check recovery.",0,listOf(Link.Map,Link.Work(3))))
        }
        val clue=when(road.regionId) {
            1->SiteClue.MARSH
            3->SiteClue.FIR
            4->SiteClue.WIND
            5->SiteClue.VAULT
            6->SiteClue.GLASS
            7->SiteClue.WRECK
            8->SiteClue.DAWN
            else->SiteClue.SEAM
        }
        if(survey!=null) {
            val next=(listOf(clue)+SiteClue.entries).firstOrNull { survey.mask and (1 shl (it.code-'1'))==0 }
            if(next!=null)add(Note("Optional   ·   "+next.sign,next.note,mossIcon))
        }
    }

    private fun guidebook()=buildList {
        if(awakened)add(paths())
        if(road.scenery?.worn?.hasKit(16)==true)add(Note("Bellvault   ·   Borrow the blow",
            "Run at full stride on level dry ground. Finish a hunter as it aims, two to three tiles ahead. Swing the Maul straight toward it. Jump while the two arrows rise to vault higher. Keep running or turn in the air.",
            stoneIcon,listOf(Link.Work(5))))
        if(flags.isNotEmpty())add(Note("Forked pennants",
            "The coral and sea-glass flags mark places you can reach. Follow them until you reach the ground beneath the flag. A shaft can lead much deeper. Check Discoveries for signs and lamp sockets.",mossIcon))
        val timber=panel.p[8]
        val axe=when {
            panel.page !in 0..1->"Open Grove on solid ground."
            panel.p[9]!=0->"Your axe is ready."
            panel.p[23]==7->"Choose Make axe in Grove."
            else->"Collect Branch, Bark cord and Flake in Grove, then Make axe."
        }
        val shower=if(grazers!=null || panel.bankCultivation)
            " Away from the millrace, prune a tree you’ve grown on surface moss while it rains. Leave the crown open to the sky and the roots out of standing water. The shoot takes a quarter less time to return."
        else ""
        add(Note("Fell and replant   ·   $timber timber",
            "$axe Chop near a trunk. Let it fall and take the logs. Plant on open ground, then stand clear as the seedling grows.$shower",
            mossIcon,listOf(Link.Work(1))))
        if(road.nightjar!=null || known.any { it.code=='1' })add(Note("Swoop   ·   The hunter’s pause",
            "Tend a fir and light the lamp at Moonfir. Glide over a hunter, then press down as you fall. Aim along the copper quill on Attack. Strike before the blue rim runs out with a spear, wire sword, knives or sickle. Feathers mark a spoiled shot. Land to try again.",
            mossIcon,listOf(Link.Work(5))))
        if(road.nightjar!=null || known.any { it.code=='1' })add(Note("Kilnwing   ·   Raise a hearthwind",
            "Leave Moonfir lit. Buy a spare Lamp at Market. Press eight earth into four stone. Place the Lumen on flat, dry ground and stand on it. In Pack → Build, draw one stone line four to six high beside you. Keep the sky clear. Jump twice, then follow the gold arrow on Jump.",
            mossIcon,listOf(Link.Work(3),Link.Recipe(Plan.PRESS_STONE))))
        if(road.scenery?.worn?.hasKit(1)==true)add(Note("Longpoint   ·   Answer a bolt",
            "Guard as a hunter’s bolt arrives. While the gold diamond shines, take a stand on dry ground and aim straight at the hunter. A reed spear can reach six and a quarter tiles on the counter. A closer foe takes the strike first. Stone still stops the point.",1,listOf(Link.Defense)))
        if(road.scenery?.worn?.let { it.hasKit(2) || it.hasKit(23) }==true)
            add(Note("Backdraw   ·   A hunter’s reprieve",
                "Load a Yew or Marrow bow. Parry a bolt, then find dry footing more than four tiles from the hunter, up to nine. Fire straight at it. Your arrow must reach that hunter before the mint ring fades. A clean hit shields you briefly from patrol bolts.",
                2,listOf(Link.Defense,Link.Work(5))))
        add(Note("A naturalist’s sketchbook","When an animal appears on Trail, open Pack → Field report → Bestiary. Watch for feeding, shelter or a lunge. Opening the book records your observations. Find them again under Discoveries → Field album.",mossIcon))
        if(panel.bankCultivation)add(Note("Windfall   ·   An orchard on the millrace",
            "A waterwheel can tend an orchard before you fight the Regent. Look for natural moss four to seven tiles downstream. Placed moss won’t work. Check Field report for irrigated soil, then plant in Grove. " +
            "Once the tree is grown, look for Prune +seed while the wheel turns. Take two moss and a seed for a second tree. The first grows back from its shoot.",
            mossIcon,listOf(Link.FieldReport,Link.Work(1),Link.Work(4))))
        add(Note("A path between trees",
            "Replant both sides of a path. Once the trunks are grown, stand between them to turn back a land predator. Keep a healthy trunk within five steps on either side, its roots within two levels of the path. A cut or a blocked trunk breaks the shelter. Keep a lamp for the way out.",
            mossIcon,listOf(Link.Work(1))))
        grazers?.let { herd ->
            add(Note("A bridge for shy feet",
                "A fresh sprig can draw a grazer across a gap. Lay dry timber platforms level with the banks. Leave two clear rows above them. Step back and watch. Only the soil can feed the herd.",
                mossIcon,listOf(Link.Build,Link.FieldReport),crossing=true))
            val start=if(herd.nest==null)
                "Find two grazers of one kind on dry, level ground. In Field report, choose Leave 2 moss and confirm a permanent nest."
            else "${herd.species} family   ·   Map → Guide → Nest."
            add(Note("Following a young grazer",
                "$start Make two quiet visits on firm ground in dry daylight. After that, your guide can cross level, dry timber platforms. Leave a stump on moss and let the herd settle. When the young one arrives, check Field report and plant a seed through Grove. A working wheel takes priority.",
                mossIcon,listOf(Link.FieldReport,Link.Work(1))))
        }
        val home=stores?.home
        val shelter=when(home?.label) {
            "Home"->"Your home is at ${home.x}, ${home.y}. Use one timber to rest. Add one moss for stew."
            "Repair home"->"Your home at ${home.x}, ${home.y} needs repairs. Return and check the Build offer in Camp."
            else->"Stand on three level, dry tiles away from spawn and trees. A bare site needs six timber and three earth. Open Camp, then Build and Set home."
        }
        add(Note("A roof before night",shelter,nightToolArt(Tile.EARTH),listOf(Link.Work(6),Link.Work(1))))
        val pick=stock.formula(Plan.MOSSBOUND_PICK.key)
        if(stock.equippedPick==BackpackCatalog.Tool.FIELD_PICK && pick!=null) {
            val cost=pick.ingredients.joinToString("   ·   ") { "${it.tile.name.lowercase()} ${it.held}/${it.required}" }
            val reserve=if(p[24]==0)" Keep three stone for your Chime choice." else ""
            add(Note("Mossbound pick","$cost\nIt cuts stone faster.$reserve",MOSSBOUND_BADGE,listOf(Link.Recipe(pick.plan))))
        }
        road.choir?.let { hall ->
            add(Note("Chorusglass   ·   The answering vein",hall.hint,stoneIcon))
        }
        road.understory?.let { bed ->
            val lamp="${bed.x+2*bed.dir}, ${bed.floor-1}"
            val edge="${bed.x+bed.dir}, ${bed.floor}"
            val here="${bed.x}, ${bed.floor}"
            val hint=when(bed.stage) {
                1 -> "Stand at $here. Cut the gold seam at $edge for double progress. Fill the cut with Earth before lifting the lamp to grow moss."
                2 -> "The bell has closed around the soil. Stand at $here and mine your lamp at $lamp to open it."
                3 -> "The mint bell marks a bed of moss at $edge. Cut it to take the moss home, or leave your garden here."
                else -> "The pale caps lean toward an empty shelf. Place Lumen at $lamp and watch the roots reach for the stone at $edge."
            }
            add(Note(if(bed.stage>=2)"Goldroot   ·   The mint bell" else "Understory   ·   The lantern bed",hint,mossIcon))
        }
        road.belfry?.let { chamber ->
            add(Note("Belfry   ·   A way out",chamber.hint,stoneIcon))
        }
        road.echo?.let { bat ->
            add(Note("Echohover   ·   The singing stone",bat.hint,stoneIcon))
        }
        road.velvet?.let { bower ->
            add(Note("Velvetdeep   ·   A breathing roof",bower.hint,mossIcon,listOf(Link.Work(1))))
            if(BuildConfig.MYCELITH) {
                val ink=GillsongInk.from(bower)
                val silk=if(bower.silk)"" else " When the cap turns gold, jump again to catch the silk."
                val bank=if(bower.side<0)"west" else "east"
                add(Note("Mycelith   ·   Keeper of the gills",
                    ink.description+silk+" Leave the old stem and lamp. Look three steps $bank of the stem for a Lacewing. Prune it under living gills and its shoot can return in half the time. Offer one moss in Grove while the shoot is fresh to help it along. Stand clear.",
                    mossIcon,listOf(Link.Work(1)),gills=ink))
            }
        }
        road.comb?.let { forge ->
            val side=if(forge.side==1)"west" else "east"
            val hint=when(forge.stage) {
                1->"Cut the cracked iron at the back. Keep the tooth above it and both floor blocks."
                2->"Set a Lumen in the turquoise socket. Keep the pocket dry."
                3->"Bring a field bench. Stand on the $side side, just outside the mouth. Keep the floor and tooth intact."
                else->"Choose iron arrows in Kit. One timber and one iron give twelve shots with room for twelve. With less space, check the normal batch of six."
            }
            add(Note("Cindercomb   ·   The iron hive",hint,5,when(forge.stage) {
                1->listOf(Link.Work(2))
                2->listOf(Link.Work(3))
                else->listOf(Link.Work(5))
            }))
        }
        if(road.chandelier?.sun==true)add(Note("Hollow Sun   ·   The buried sky",
            road.chandelier.solarHint,mossIcon,listOf(Link.Work(2))))
        else if(road.chandelier?.fossil==true)add(Note("Whalefall   ·   The last sound",
            road.chandelier.whaleHint,mossIcon,listOf(Link.Work(2))))
        else if(road.chandelier?.pan==true)add(Note(
            if(road.chandelier.well>0)"Wellrise   ·   The returning light" else "Siltbell   ·   The first wash",
            road.chandelier.washHint,mossIcon,if(road.chandelier.well==1)listOf(Link.Work(2),Link.Work(3)) else listOf(Link.Work(2))))
        else if(road.chandelier?.reef==true)add(Note("Glassreef   ·   A garden of bait",
            "Light the coral with a Lumen. Cut the vein marked by its swimming ray to collect moss with the ore. Leave room for moss in your pack. The stone can be replaced, but the vein is gone. Take your moss fishing or start another garden.",mossIcon,listOf(Link.Work(2),Link.Work(3))))
        else if(road.chandelier?.tuned==true)add(Note("Overtones   ·   The answering wall",
            road.chandelier.overtoneHint,mossIcon,listOf(Link.Work(2))))
        else if(road.chandelier!=null)add(Note("The miner’s moth",
            "Hang a Lumen near the bells under a dry stone roof. The caps glow in its light. Watch the moth. Three sparks lead to a vein within reach. Orange means copper, blue means iron, and lilac means flint. No sparks? Move the lamp or try a stronger tool. To grow a reef, set moss on stone two tiles to the side, in sight of the bells.",mossIcon,listOf(Link.Work(2))))
        if(road.chandelier?.let { !it.mural && !it.reef && !it.tuned }==true)
            add(Note("Verdigris   ·   A second vein",
                "Across from the iron, cut out all three copper veins. Tuck moss into the low socket farthest from the iron. An awakened Chime works too if you leave all three empty. Keep both rows clear and dry. Hang a lamp one step in from the iron, one row above it. A thread of sparks means the iron holds a last fleck of copper.",mossIcon,listOf(Link.Work(2))))
        add(Note("Into the caves","Brace loose sand before digging. If sand traps you, open Dig and use Dig free. Carry a lamp and leave steps back to daylight.",0,listOf(Link.Work(2))))
        if(river) {
            if(road.understory==null)add(Note("Smoke under stone",
                "The woodcutters say they smell a potter’s kiln in certain shafts. Make an axe in Grove and bring a Lumen. Eight tiles or more below the surface, cut down through a stone roof into a dry gallery. Look for pale fans on the stone landing below your opening.",
                mossIcon,listOf(Link.Work(1),Link.Work(2))))
            val boards=stores?.stall?.boards
            val inn=if(boards==null)"Set home in a cabin, then open Market inside and enter Loft." else
                "At home   ·   $boards of 6 boards. "+LanternHouse.next(boards)+"."
            add(Note("Lantern House","$inn Stow timber to welcome Wick, Ivy and Bran. Wick sells lamps. Ivy heals. Bran buys logs. At home, open Pack → Shop for their commissions. Each takes a turn offering a better price. Grow a tree within 12 tiles of the counter, at most three tiles above or below. Keep the trunk clear and healthy. Ivy will take just 1 moss.",lampIcon,listOf(Link.Work(3),Link.Work(6))))
            if(road.house!=null)add(Note("A fork in the sky",
                "Stow three boards in the Loft of your surface home. Leave two dry rows clear above all three roof tiles, even of lamps. "+
                "A red kite may roost there. Climb onto the roof and watch for spread wings. Near the nest, Rusk turns back ordinary diving hunters.",
                stoneIcon,listOf(Link.Work(3),Link.Build)))
            if(road.house!=null)add(Note("The fish-tail flag",
                "Ferry folk say a dry walk is worth a boat. Set home two to six level steps from open inland water. Stow a board in the Loft and keep the path clear. "+
                "Cast at Sedge’s post with one moss. Walk back to the cabin while Sedge tends the line. When the amber flag goes up, return to the post and reel. A jump or a detour can lose the catch.",
                mossIcon,listOf(Link.Work(3),Link.Build)))
            add(Note("Feathers in the rain","Storm fishers used to leave three stones across the tops of their masts. Build that perch three tiles above ground or higher. Leave two spaces free below each end and six overhead. Stand in the middle in rain with 1 stone and 1 Lumen. Two quills mark a low perch. Only Call wakes the Scribe.",
                stoneIcon,listOf(Link.Hunt(4),Link.Build)))
            add(Note("A line in the water","Cast at an inland bank. When the line bites, reel for Lumen or open Market → Sell. "+
                "Without timber, a fresh catch earns 25 copper. With a log, cook to heal or sell for 125 copper at full life. Each catch costs one moss.",
                mossIcon,listOf(Link.Work(3))))
            add(Note("A first weapon","In Kit, one timber and one stone make a reed spear. Equip it for reach. Draw your weapon to face patrols and sheathe it to mine again.",1,listOf(Link.Work(5),Link.Defense)))
            add(Note("A break in the warning","Draw the Windlass and attack during a patrol’s amber warning. The paired bolts spend two arrows and can stop the shot. Your last arrow flies alone. Use the skill for one aimed arrow.",1,listOf(Link.Work(5))))
        }
        if(p[24] in 1..3)add(Note("Traces on the map","V marks violet growth, G marks gold and X marks contested ground. Open Map and follow a trace to where you saw it this trip. The ground may have changed since then.",lampIcon,listOf(Link.Map)))
        add(Note("When the core opens","Move clear of the painted warning or follow Deflect or Ground on Trail. Strike the exposed core, then move close to the call site to take the relic.",6,listOf(Link.Defense)))
    }

    private fun cairnNote(record:NightStores.ClaimedCairn):Note {
        // The player may be far from the shaft. Use the seal's verified
        // geology, never the surface biome under the current expedition.
        val (region,ore,story)=when(record.family) {
            1 -> Triple("Chalk seam","flint","The chalk cutters carried one spark home from every shift.")
            2 -> Triple(trailRegionName(21),"copper ore","The clay crews beat copper bowls to warn of rising water.")
            else -> Triple(trailRegionName(23),"iron ore","The first miners here rang iron on crystal to find one another in the dark.")
        }
        val mouth=record.mouth
        val text="$story\nOriginal cairn at ${mouth.x}, ${mouth.y}   ·   Seal ${record.depth} tiles below\n"+
            "This vault yielded ${record.amount} $ore. It stays empty on return.\n"+
            "Vaults claimed in this world   ·   ${record.total}\nMap → Guide → ${mouth.label}\n"+
            "In the open shaft use Build → Plans → Shaft steps to climb back on timber platforms. A guild lamp marks a complete run."
        return Note("$region   ·   Nearest claimed vault",text,stoneIcon,listOf(Link.Map))
    }

    private fun record()=buildList {
        val milestones=buildList {
            home?.let {
                val state=if(it.label=="Home")"Home" else "Home needs repair"
                add("$state   ·   ${it.x}, ${it.y}")
            }
            val relics=Integer.bitCount(p[12])
            if(known.isNotEmpty() || relics>0) {
                val stars=if(known.size==1)"1 place" else "${known.size} places"
                val lights=if(relics==1)"1 relic" else "$relics relics"
                add("$stars in the stars   ·   $lights on the shore")
            }
            // Lift can come from the first relic. WLD1 does not retain which path was taken.
            if(awakened)add("Lift and deeper cuts   ·   "+SeamGarden.name(p[24]))
            if(stock.equippedPick==BackpackCatalog.Tool.MOSSBOUND_PICK)add("Mossbound pick")
            if(p[23]>=6)add("Ascension   ·   six seals")
            if(claim!=null)add(claim.title)
        }
        val title=when {
            home?.label=="Repair home" -> "The dark window"
            home!=null -> "A light across the water"
            known.isNotEmpty() -> "Under familiar stars"
            p[12]!=0 -> "Lights on the shore"
            else -> "An open shore"
        }
        val memory=milestones.joinToString("\n").ifEmpty {
            "Each landmark you discover lights a star. Each relic lights the shore. A home of your own will appear among the firs."
        }
        add(Note(title,memory,lampIcon,home?.let { listOf(Link.Home(it)) }.orEmpty()))
        stores?.claimed?.let { add(cairnNote(it)) }
        if(survey!=null) {
            val studies=MasonFolio.recover(survey,flags).associate { it.origin.code to it.drawing.name }
            val places=known.joinToString("\n") { place ->
                val plan=studies[place.code]?.let { "  ·  "+it }.orEmpty()
                "${place.title}   ·   ${place.x}, ${place.y}$plan"
            }
            val hint=if(known.isEmpty())"" else "\nBuild → Plans holds your drawings. At a refuge, use Fit here to line up the lamp. Review the cost before Set."
            add(Note("Places found   ·   ${known.size} of 9",places.ifEmpty { "Walk into a landmark to record it on your map." }+hint,mossIcon,if(known.isEmpty())emptyList() else listOf(Link.Map)))
        }
        for(mark in flags) {
            val found=known.firstOrNull { it.code=='1'+mark.slot }
            val page=mark.forPage(found!=null)
            val name=found?.title ?: page.clue.sign
            val state=when {
                page.restored -> "Restored"
                page.known -> "Visited"
                page.bearing==0 -> "At the flag"
                else -> "Sighted"
            }
            val title=if(page.bearing==0)"$name   ·   $state" else "$name   ·   $state · "+page.direction
            add(Note(title,page.account(),if(page.restored)lampIcon else mossIcon,
                if(found!=null && page.known)listOf(Link.Follow(found)) else emptyList(),page))
        }
        // The live account wins. A remembered place has no compass arrow
        // or status claim, even when the player last saw it restored.
        for(place in known) {
            if(flags.any { '1'+it.slot==place.code })continue
            val page=survey?.sketch(place) ?: continue
            add(Note(place.title+"   ·   Travel sketch",page.account(),mossIcon,
                listOf(Link.Follow(place)),page))
        }
        for(hunt in HuntNotes.routes)if(guide.claimed(hunt.id))
            add(Note(hunt.relic+"   ·   "+hunt.title,hunt.benefit,1,listOf(Link.Hunt(hunt.id))))
    }
}
