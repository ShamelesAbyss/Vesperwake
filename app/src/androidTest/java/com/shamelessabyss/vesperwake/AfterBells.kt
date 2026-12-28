// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import com.shamelessabyss.vesperwake.core.SlotDirectory
import com.shamelessabyss.vesperwake.core.WorldCreationStatus
import com.shamelessabyss.vesperwake.core.WorldSlot
import java.util.concurrent.TimeUnit

/** Open only the next unused slot on a disposable River guest. */
internal class AfterBells(private val test:Instrumentation,private val bow:Boolean,private val whale:Boolean=false,private val pan:Boolean=false) {
    private val context=test.targetContext
    private val directory=SlotDirectory(context.filesDir.toPath())
    private val previous=linkedMapOf<WorldSlot,ByteArray>()
    private val prefs=expeditionPreferences(context)
    private val slot=if(pan)WorldSlot.FIVE else if(whale)WorldSlot.FOUR else if(bow)WorldSlot.THREE else WorldSlot.TWO

    fun prepare():String {
        check(BuildConfig.DEBUG && BuildConfig.RIVER_REPORT && BuildConfig.NIGHTFALL &&
            context.packageName=="com.shamelessabyss.vesperwake.qa.river")
        check(directory.files(slot).vacant)
        for(other in WorldSlot.entries.subList(1,slot.number)) {
            previous[other]=checkNotNull(directory.files(other).primary.bytes)
        }
        check(prefs.getString("active",null)==previous.keys.last().name)
        lateinit var earned:ByteArray
        val native=when {
            pan -> {
                val wash=SiltbellJourney.verify(test){earned=it}
                wash+"\n"+FordJourney.verify(test,earned)
            }
            whale -> {
                val fossil=WhalefallJourney.verify(test){earned=it}
                fossil+"\n"+SporelightJourney.verify(test,earned)
            }
            bow -> FletchingJourney.verify(test){earned=it}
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
