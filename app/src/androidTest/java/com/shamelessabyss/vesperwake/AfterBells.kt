// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import com.shamelessabyss.vesperwake.core.SlotDirectory
import com.shamelessabyss.vesperwake.core.WorldCreationStatus
import com.shamelessabyss.vesperwake.core.WorldSlot
import com.shamelessabyss.vesperwake.core.WorldSlots
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import java.io.File

/** Open only the next unused slot on a disposable River guest. */
internal class AfterBells(private val test:Instrumentation,private val bow:Boolean,private val whale:Boolean=false,private val pan:Boolean=false,private val wing:Boolean=false,private val undertow:Boolean=false,private val choir:Boolean=false,private val garden:Boolean=false,private val bankwatch:Boolean=false) {
    private val context=test.targetContext
    private val directory=SlotDirectory(context.filesDir.toPath())
    private val previous=linkedMapOf<WorldSlot,ByteArray>()
    private val prefs=expeditionPreferences(context)
    private val slot=when {
        bankwatch -> WorldSlot.TWO
        garden -> WorldSlot.numbered(9)
        choir -> WorldSlot.numbered(8)
        undertow -> WorldSlot.numbered(7)
        wing -> WorldSlot.SIX
        pan -> WorldSlot.FIVE
        whale -> WorldSlot.FOUR
        bow -> WorldSlot.THREE
        else -> WorldSlot.TWO
    }

    fun prepare():String {
        check(BuildConfig.DEBUG && BuildConfig.RIVER_REPORT && BuildConfig.NIGHTFALL &&
            context.packageName=="com.shamelessabyss.vesperwake.qa.river")
        check(directory.files(slot).vacant)
        for(number in 1 until slot.number) {
            val other=WorldSlot.numbered(number)
            previous[other]=checkNotNull(directory.files(other).primary.bytes)
        }
        check(prefs.getString("active",null)==previous.keys.last().name)
        lateinit var earned:ByteArray
        val branch=File(context.filesDir,"river-lacewing.bin")
        val pool=File(context.noBackupFilesDir,"river-undertow.bin")
        val native=when {
            bankwatch -> {
                // Only the supper guest after its original save and reopen.
                // Never take a spare slot on the longer Wind Bells journey.
                check(!bow && !whale && !pan && !wing && !undertow && !choir && !garden)
                check(directory.files(WorldSlot.LEGACY).vacant)
                val empty=directory.vacantSlots().toSet()
                check(directory.slots().all { it==WorldSlot.LEGACY || it==WorldSlot.ONE || it in empty })
                val supper=WorldSlots.inspect(WorldSlot.ONE,directory.files(WorldSlot.ONE))
                check(supper.mayAutosave && supper.seed==12L)
                val header=ByteBuffer.wrap(previous.getValue(WorldSlot.ONE))
                check(header.int==0x56504331 && header.getShort(6).toInt()==4 && header.get(32).toInt()==0)
                val rt=EidolithNativeRuntime()
                try {
                    test.runOnMainSync { check(rt.start()) }
                    WorldLane.worker.submit<String> {
                        BankwatchJourney.verify(rt) { earned=it }
                    }.get()
                } finally {
                    test.runOnMainSync { rt.close() }
                }
            }
            garden -> EchohoverJourney.understory(test) { earned=it }
            choir -> ChorusglassJourney.verify(test,readyHall={earned=it})
            undertow -> {
                check(pool.isFile && pool.length()>0)
                earned=pool.readBytes()
                "Undertow from the excavated Siltbell shaft"
            }
            wing -> {
                check(branch.isFile && branch.length()>0)
                earned=branch.readBytes()
                "Lacewing from the lit Whalefall save"
            }
            pan -> {
                val wash=SiltbellJourney.verify(test){earned=it}
                wash+"\n"+FordJourney.verify(test,earned)+"\n"+UndertowJourney.verify(test,earned) { bytes ->
                    check(pool.createNewFile())
                    pool.outputStream().use { it.write(bytes);it.fd.sync() }
                    check(bytes.contentEquals(pool.readBytes()))
                }
            }
            whale -> {
                val fossil=WhalefallJourney.verify(test){earned=it}
                val spore=SporelightJourney.verify(test,earned) { bytes ->
                    check(branch.createNewFile())
                    branch.outputStream().use { it.write(bytes);it.fd.sync() }
                    check(bytes.contentEquals(branch.readBytes()))
                }
                val bower=VelvetdeepJourney.verify(test,branch.readBytes())
                fossil+"\n"+spore+"\n"+bower
            }
            bow -> PivotJourney.verify(test)+"\n"+FletchingJourney.verify(test){earned=it}
            else -> HollowSunJourney.verify(test){earned=it}
        }
        WorldLane.worker.submit {
            check(directory.createContinentalWithReceipt(slot,earned).status==WorldCreationStatus.CREATED)
            check(prefs.edit().putString("active",slot.name).commit())
        }.get(10,TimeUnit.SECONDS)
        check(earned.contentEquals(directory.files(slot).primary.bytes))
        return native
    }
    fun checkSiblings(){
        check(prefs.getString("active",null)==slot.name)
        for((key,bytes) in previous)check(bytes.contentEquals(directory.files(key).primary.bytes))
    }
}
