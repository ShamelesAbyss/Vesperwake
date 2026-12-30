// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import com.shamelessabyss.vesperwake.core.SlotDirectory
import com.shamelessabyss.vesperwake.core.WorldCreationStatus
import com.shamelessabyss.vesperwake.core.WorldSlot
import com.shamelessabyss.vesperwake.core.BackpackCatalog
import java.nio.file.Files
import java.util.UUID
import kotlin.math.abs

/** Production JNI, default equipment, no grants or teleportation. The four
 * temporary directories never share files or preferences with a player's slots. */
internal object ConvergenceJourney {
    fun verify(runner:Instrumentation, rt:EidolithNativeRuntime, arrived:((ByteArray)->Unit)?=null):String {
        val id=UUID(0x1a1a1a1a1a1a1a1aL,0x1a1a1a1a1a1a1a1aL)
        val settings=IntArray(24)
        val seed=541L
        var sid=0L
        val page=IntArray(28)
        val result=IntArray(28)
        val pose=DoubleArray(3)
        val meta=LongArray(3)
        val stock=IntArray(6)
        fun read() {
            check(rt.waterRoad(sid,0,0,0x574c4431,page)==0 && page[0]==0x574c4431)
        }
        fun saved(bytes:ByteArray) {
            sid=rt.worldDecode(bytes)
            check(sid>0 && bytes.contentEquals(rt.worldEncode()))
            check(rt.worldReadSnapshot(pose,stock,LongArray(16))>=0)
            read()
        }
        fun reopen()=saved(checkNotNull(rt.worldEncode()))
        fun command(verb:Int) {
            check(verb==page[8] || verb==page[9] || verb==page[26]) { "Missing $verb in ${page.contentToString()}" }
            val revision=page[10]
            val rune=when(verb) {page[8]->3; page[9]->4; else->5}
            check(rt.waterRoad(sid,revision,verb,rune,result)==1)
            check(rt.waterRoad(sid,revision,verb,rune,result)==0)
            read()
        }
        fun step(axis:Double=0.0,jump:Boolean=false) {
            check(rt.worldStepTick(axis,jump,pose,meta)>=0)
        }
        fun dig(x:Int,y:Int) {
            repeat(32) {
                step()
                when(val code=rt.worldWorkMine(sid,meta[0],x,y)) {
                    2->Unit
                    3->return
                    else->error("Mine ($x,$y) returned $code")
                }
            }
            error("Mining timeout")
        }
        fun walk(x:Int) {
            var stuck=0
            repeat(800) {
                val before=pose[0]
                val dx=x+0.5-before
                val grounded=(meta[2] and 1L)!=0L
                if(abs(dx)<.03 && grounded) { read(); return }
                if(stuck>12 && grounded) {
                    read()
                    if(page[9]==83) { command(83); stuck=0 }
                }
                step((dx/.11).coerceIn(-1.0,1.0),stuck>3 && grounded)
                stuck=if(before==pose[0])stuck+1 else 0
            }
            error("Blocked at ${pose[0]} toward $x")
        }
        fun defeat(boss:Int) {
            check(page[11]==boss)
            val original=page[12]
            command(85)
            var strikes=0
            repeat(4800) {
                step()
                read()
                when(page[14]) {
                    1->command(if(page[19]%2==1)86 else 87)
                    3->if(page[8]==88) { command(88); strikes++ }
                    4->{
                        command(89)
                        check(strikes>0 && page[12]==(original or (1 shl (boss-1))))
                        reopen()
                        check(page[24]==3 && page[12]==(original or (1 shl (boss-1))))
                        return
                    }
                    5->error("Lost hunt $boss")
                }
            }
            error("Hunt timeout")
        }
        check(rt.forgeBirth(seed,id,0,1,null,settings,-1)==null)
        check(rt.forgeBirth(seed,id,0,1,null,settings,4)==null)
        check(NativeAffliction.resolve(seed,0)==2)
        for(choice in 0..3) {
            val expected=NativeAffliction.resolve(seed,choice)
            val hero=if(choice==1)UUID(1,53) else null
            val bytes=checkNotNull(rt.forgeBirth(seed,id,0,1,hero,settings,choice))
            saved(bytes)
            check(page[24]==expected && page[22] and 1==0 && page[12]==0)
            val oath=IntArray(28)
            check(rt.waterRoad(sid,31,0,RootsPanel.QUERY,oath)==0)
            check(HeroOath.read(oath)?.hero==hero)
            val root=Files.createTempDirectory(runner.targetContext.cacheDir.toPath(),"born")
            try {
                val dir=SlotDirectory(root)
                val receipt=dir.createContinentalWithReceipt(WorldSlot.ONE,bytes,5)
                check(receipt.status==WorldCreationStatus.CREATED)
                val slot=dir.open(WorldSlot.ONE)
                check(slot.mayAutosave && slot.world?.savedAffliction==expected)
                check(bytes.contentEquals(dir.files(WorldSlot.ONE).primary.bytes))
            } finally {
                root.toFile().deleteRecursively()
            }
        }
        val birth=checkNotNull(rt.worldEncode())
        repeat(30) {step()}
        val start=checkNotNull(rt.worldEncode())
        fun trail(boss:Int,dx:Int) {
            val bytes=checkNotNull(rt.worldEncode())
            saved(bytes)
            check(page[11]==0 && page[12]==0 && page[22]==0 && page[23]==0 && page[13]==dx)
            check(SeamGarden.bearingTarget(page)==boss) { "Bearing $boss in ${page.contentToString()}" }
            val raw=IntArray(28).apply { this[27]=0x54524c31 }
            val panel=RootsPanel(0,IntArray(28).apply { this[0]=RootsPanel.QUERY; this[7]=100 },
                IntArray(0),IntArray(0),IntArray(28).apply { this[9]=3 })
            val road=WaterRoad(raw,sid,page,panel)
            val bag=BackpackCatalog.fromStock(stock[2],stock[1],stock[3],stock[4],false)
            val guide=HuntGuide(road,bag)
            val entries=checkNotNull(TrailJournal.read(road,bag,null,guide)).entries(TrailJournal.Page.NOW)
            if(boss==0)check(guide.sign==null)
            else {
                check(guide.sign?.id==boss && guide.next==guide.sign && !guide.canCall(boss))
                val note=entries.single { TrailJournal.Link.Hunt(boss) in it.links }
                check("$dx tiles east" in note.text && note.text==guide.objective())
                check(entries.first().title=="Make your own trail")
            }
            check(bytes.contentEquals(rt.worldEncode()))
        }
        for(y in -18..-17)dig(68,y)
        trail(0,0)
        dig(68,-16)
        trail(8,20)
        val honey=checkNotNull(rt.worldEncode())
        dig(68,-15)
        trail(7,16)
        for((x,boss) in listOf(85 to 7,89 to 8)) {
            if(boss==8)saved(honey)
            val bag=stock.copyOf()
            walk(x)
            check(page[11]==boss && page[26]==85 && SeamGarden.bearingTarget(page)==0)
            command(85)
            step()
            read()
            check(SeamGarden.bearingTarget(page)==0)
            command(90)
            reopen()
            check(stock.contentEquals(bag) && page[22]==0 && page[12]==0)
        }
        val traces="TRACES_JNI_PASS seed=$seed bearings=0,20,16 calls=7,8 retreat=2 chime=0"
        saved(start)
        for(x in 68 downTo 66)for(y in -18..(if(x==66)-16 else -15))dig(x,y)
        val unpressed=checkNotNull(rt.worldEncode())
        check(rt.worldCraft(0,1))
        read()
        check(page[9]==99 && page[24]==3)
        for(verb in listOf(81,82))check(rt.waterRoad(sid,page[10],verb,4,result)==0)
        // Fork the same paid quarry, never a pre-awakened fixture. On
        // each branch the first trophy must survive a real decode. Restore
        // the quarry to exercise the original Chime route in full as well.
        val fork=checkNotNull(rt.worldEncode())
        val claims=mutableListOf<Int>()
        for((column,boss) in listOf(85 to 7,89 to 8)) {
            saved(fork)
            walk(column)
            check(page[22] and 1==0 && page[26]==85 && page[11]==boss && page[9]==99)
            // Before any summons. Keep the earned position, inventory and
            // original RNG so the River guest can play this branch by hand.
            if(boss==7)arrived?.invoke(checkNotNull(rt.worldEncode()))
            command(85)
            step()
            read()
            command(90)
            reopen()
            check(page[22] and 1==0 && page[12]==0 && stock[3]==6)
            defeat(boss)
            check(page[9]==83 && page[22] and 1==1 && page[23]==1)
            check(stock[3]==if(boss==7)4 else 5)
            claims.add(page[12])
            check(rt.waterRoad(sid,page[10],99,4,result)==0)
        }
        check(claims==listOf(64,128))
        val report="FREEHOLD_JNI_PASS seed=$seed first=7,8 masks=${claims.joinToString(",")} retreat reopen"
        android.util.Log.i("WorldForge",report)
        saved(fork)
        command(99)
        reopen()
        check(page[24]==3 && page[22] and 1==1 && stock[3]==3)
        walk(85)
        defeat(7)
        walk(87)
        check(page[15]==3)
        walk(89)
        defeat(8)
        check(page[12]==192 && page[23]==2 && stock.slice(1..4)==listOf(6,0,0,2))
        android.util.Log.i("WorldForge","CONVERGENCE_JNI_PASS seed=541 masks=64,192 paid=3")
        val completed=checkNotNull(rt.worldEncode())

        // On a fresh fork leave the earth unpressed. Set a lamp on open
        // ground, mine it back and kindle it into two real building tiles.
        saved(unpressed)
        walk(69)
        check(page[26]==94 && rt.worldTile(70,-19)==0)
        command(94)
        check(rt.worldTile(70,-19)==4)
        dig(70,-19)
        check(rt.worldTile(70,-19)==0 && rt.worldCraft(1,1))
        reopen()
        check(stock.slice(1..4)==listOf(2,2,3,2))
        val lamps=checkNotNull(rt.worldEncode())
        val brews=mutableListOf<Int>()
        for((x,row,remedy) in listOf(Triple(84,-20,97),Triple(89,-21,98))) {
            saved(lamps)
            walk(x)
            val boss=if(remedy==97)7 else 8
            check(page[11]==boss && page[26]==85 && page[19] ushr 16==0x4257)
            val posts=listOf(x-1,x+1)
            for(post in posts) {
                step()
                read()
                val prior=page[10]
                val offered=page[26]
                check(rt.worldTile(post,row)==0 && rt.worldPlace(sid,meta[0],post,row,4)==0)
                check(rt.waterRoad(sid,prior,offered,5,result)==0)
                read()
                check(page[11]==0 && page[26]==if(post<x)94 else remedy)
            }
            reopen()
            check(posts.all {rt.worldTile(it,row)==4} && stock.slice(1..4)==listOf(2,2,3,0))
            check(page[22] and 1==0 && page[12]==0 && page[23]==0 && page[15] and 4==0)
            check(page[26]==remedy && page[16]==0)
            command(remedy)
            check(page[16]==remedy && page[26] !in 97..98)
            brews.add(page[16])
            // The temporary effect expires on decode. Its payment persists
            // and the last local offering cannot be spent a second time.
            reopen()
            val paid=if(remedy==97)listOf(2,2,2) else listOf(1,2,3)
            check(stock.slice(1..4)==paid+0 && page[16]==0 && page[19] and 16384!=0)
            check(rt.waterRoad(sid,page[10],remedy,5,result)==0)
            for(post in posts)dig(post,row)
            reopen()
            check(stock.slice(1..4)==paid+2 && page[11]==boss && page[26]==85)
            check(page[22] and 1==0 && page[12]==0 && page[23]==0)
        }
        val pollen=PollenveilJourney.verify(rt) {
            // Every trial starts before the first footstep. Reopening on
            // top of the vine would discard its live growth and patrol.
            saved(birth)
            repeat(30) { step() }
            walk(89)
            sid
        }
        val shuttle=ShuttleJourney.verify(rt)
        saved(completed)
        val wayside="WAYSIDE_JNI_PASS seed=$seed sites=84,89 lamps=2 remedies=${brews.joinToString(",")} reserve=2,1 chime=0 trophies=0"
        android.util.Log.i("WorldForge",wayside)
        return report+"\n"+wayside+"\n"+traces+"\n"+pollen+"\n"+shuttle
    }
}
