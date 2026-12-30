// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.sign

/** Android test APK only. Launch with a player-created seed 8 slot already selected.
 * Reads location/tick from the rendered pose and labels from Android accessibility.
 * Every action, including Save, is a screen touch. No file or preference setup.
 */
internal class WaterJourney(
    private val test:Instrumentation, private val field:View, private val tray:View,
    private val args:Bundle
) {
    private val ui=test.uiAutomation
    private val pose=AtomicReference<DrawnPrisma>()
    private val folder=File(test.targetContext.filesDir,"journey").apply { mkdirs() }
    private val stamp=System.currentTimeMillis()
    private val trace=File(folder,"$stamp.tsv")
    private fun now()=SystemClock.uptimeMillis()
    private var stage="start"
    private val area=Rect()
    private var radius=0f
    private val prefix="Vesperwake world"
    private var cached:AccessibilityNodeInfo?=null

    private fun log(message:String) {
        val p=pose.get()
        val line="${now()}\t${p?.tick}\t${p?.x}\t${p?.y}\t$stage\t$message"
        android.util.Log.i("WaterJourney",line)
        trace.appendText(line+"\n")
    }
    private fun shot(name:String) {
        if(args.getString("shots")=="off") return
        if(stage in listOf("regent","wheel","bore","bed","quarry")){
            var audio:String?=null
            test.runOnMainSync { audio=(field.context as? MainActivity)?.exportNativeSentinelJson() }
            audio?.let { File(folder,"$stamp-$stage-$name-audio.json").writeText(it) }
        }
        val bmp=checkNotNull(ui.takeScreenshot()) { "No screenshot for $stage/$name" }
        try {
            if((stage=="fenwalk" || stage=="fenreturn") && name!="saved") {
                val colors=HashSet<Int>()
                for(y in bmp.height*2/5 until bmp.height*3/5 step 13)
                    for(x in bmp.width/9 until bmp.width*8/9 step 17)colors.add(bmp.getPixel(x,y))
                check(colors.size>=24) { "Empty Classic field in $name, only ${colors.size} central colors" }
            }
            val f=File(folder,"$stamp-$stage-$name.png")
            f.outputStream().use { check(bmp.compress(Bitmap.CompressFormat.PNG,100,it)) }
            log("image "+f.name)
        } finally { bmp.recycle() }
    }
    private fun frame()=checkNotNull(pose.get()) { "Waiting for a rendered player pose" }
    private fun until(ms:Long,why:String,ok:()->Boolean) {
        val end=now()+ms
        while(now()<end) {
            if(ok()) return
            SystemClock.sleep(12)
        }
        error("Timeout waiting for $why at $stage. Visible strip: ${labels()}")
    }

    private fun search(predicate:(AccessibilityNodeInfo)->Boolean):AccessibilityNodeInfo? {
        val root=ui.rootInActiveWindow ?: return null
        if(root.packageName?.toString()!=test.targetContext.packageName) return null
        val q=java.util.ArrayDeque<AccessibilityNodeInfo>()
        q.add(root)
        while(q.isNotEmpty()) {
            val node=q.removeFirst()
            if(node.isVisibleToUser && predicate(node)) return node
            for(i in 0 until node.childCount) node.getChild(i)?.let(q::add)
        }
        return null
    }
    private data class Action(val label:String,val box:Rect,val enabled:Boolean)
    private fun action(node:AccessibilityNodeInfo):Action {
        val bounds=Rect()
        node.getBoundsInScreen(bounds)
        return Action(node.text?.toString().orEmpty(),bounds,
            node.isEnabled && node.isClickable && node.isVisibleToUser && !bounds.isEmpty)
    }
    private fun labels():List<Action> {
        val world=cached?.takeIf { it.refresh() && it.isVisibleToUser }
            ?: search { it.contentDescription?.toString()?.startsWith(prefix)==true }?.also { cached=it }
            ?: return emptyList()
        return (0 until world.childCount).mapNotNull { world.getChild(it)?.let(::action) }
    }

    private var downAt=0L
    private var lastX=0f
    private var lastY=0f
    private fun send(mask:Int,x:Float=lastX,y:Float=lastY) {
        val clock=now()
        if(mask==MotionEvent.ACTION_DOWN) downAt=clock
        val ev=MotionEvent.obtain(downAt,clock,mask,x,y,0)
        ev.source=InputDevice.SOURCE_TOUCHSCREEN
        try { check(ui.injectInputEvent(ev,false)) { "Touch refused $mask at $x, $y" } }
        finally { ev.recycle() }
        lastX=x; lastY=y
    }
    private fun tap(a:Action) {
        check(a.enabled) { "Inactive $a" }
        log("tap ${a.label} ${a.box}")
        send(MotionEvent.ACTION_DOWN,a.box.exactCenterX(),a.box.exactCenterY())
        send(MotionEvent.ACTION_UP)
    }
    private fun prompt(name:String,ms:Long=4500):Action {
        val tab=name in listOf("Grove","Dig","Market","River","Kit")
        var opened=false
        var found:Action?=null
        until(ms,name) {
            val items=labels()
            found=items.firstOrNull { it.enabled && it.label.startsWith(name) }
            if(tab && found==null && !opened) {
                items.firstOrNull { it.enabled && it.label=="Actions" }?.let { menu ->
                    tap(menu)
                    opened=true
                }
            }
            found!=null
        }
        return checkNotNull(found)
    }
    private fun use(name:String,ms:Long=4500) {
        // A compact Grove reflows the remaining actions as one is consumed.
        // A cached child can still refer to the old slot on the first response.
        val a=if(stage=="grove") {
            var seen:Action?=null
            var since=frame().tick
            until(ms,"settled $name") {
                val fresh=search { it.isEnabled && it.isClickable &&
                    it.text?.toString()?.startsWith(name)==true && it.refresh() &&
                    it.text?.toString()?.startsWith(name)==true }?.let(::action)
                if(seen!=fresh) { seen=fresh; since=frame().tick }
                fresh?.enabled==true && frame().tick-since>=5
            }
            checkNotNull(seen)
        } else prompt(name,ms)
        tap(a)
        until(4500,"response to ${a.label}") {
            val strip=labels()
            (stage!="grove" || strip.isNotEmpty()) && strip.none { it.label==a.label }
        }
        log("response ${labels()}")
    }
    private fun button(name:String) {
        var hit:Action?=null
        var since=now()
        // Entering a second immersive dialog moves accessibility bounds
        // while the IME/navigation insets settle. Never tap a moving row.
        until(9000,name) {
            val current=search { (it.text?.toString()==name || it.contentDescription?.toString()==name) &&
                it.refresh() && it.isClickable && it.isEnabled &&
                (it.text?.toString()==name || it.contentDescription?.toString()==name) }?.let(::action)
            if(current!=hit) {
                hit=current
                since=now()
            }
            current?.enabled==true && now()-since>=260
        }
        tap(checkNotNull(hit))
    }

    // The upgrade leg really runs the old application. Detect the published
    // strip, not the instrumentation APK's own version or available classes.
    private val oldStrip by lazy {
        args.getString("fromBuild")=="30013" ||
            labels().any { it.enabled && it.label in listOf("Actions","Grove","Market") }
    }

    private fun visibleText(label:String)=search { it.text?.toString()==label && !it.isClickable }!=null

    /** The compact Pack's More leaf, the drawer and the desk are scrollable.
     * Swipe their visible viewport rather than tapping a clipped or moving row.
     * Even scrolling goes through touchscreen events on the foreground app. */
    private fun sheetRow(label:String,click:Boolean=true,up:Boolean=false,ms:Long=9000,
                         match:(String)->Boolean={ it==label }):Action {
        var nextSwipe=now()+450
        var backward=up
        var observed:Action?=null
        var stableAt=now()
        until(ms,label) {
            val node=search { match(it.text?.toString().orEmpty()) && it.isClickable==click &&
                it.refresh() && it.isVisibleToUser && it.isEnabled && it.isClickable==click &&
                match(it.text?.toString().orEmpty()) }
            fun scroll(n:AccessibilityNodeInfo)=n.isScrollable && n.className=="android.widget.ScrollView"
            val pane=if(node==null)search(::scroll) else
                generateSequence(node.parent) { it.parent }.firstOrNull(::scroll)
            val viewport=pane?.let { action(it).box }
            val current=node?.let(::action)?.takeIf { a ->
                (!click || a.enabled) && (viewport==null || a.box.intersect(viewport)) &&
                    a.box.height()>=field.resources.displayMetrics.density*8
            }
            if(current!=observed) {
                observed=current
                stableAt=now()
            }
            if(current!=null)return@until !click ||
                now()-stableAt>=maxOf(260,ViewConfiguration.getDoubleTapTimeout()).toLong()+30
            if(pane!=null && viewport!=null && now()>=nextSwipe) {
                // The drawer prepends contextual commands. A row can move off
                // either end after a scroll, especially with a bank nearby.
                // Follow actual scroll limits, never a presumed row index.
                val moves=pane.actionList
                val canBack=AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD in moves
                val canForward=AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD in moves
                if(canBack!=canForward)backward=canBack
                val x=viewport.exactCenterX()
                val span=viewport.height()*(if(backward)-.48f else .48f)
                val y=viewport.exactCenterY()+span/2
                log("scroll for $label backward=$backward $viewport")
                send(MotionEvent.ACTION_DOWN,x,y)
                try {
                    for(i in 1..7) {
                        SystemClock.sleep(24)
                        send(MotionEvent.ACTION_MOVE,x,y-span*i/7)
                    }
                    // Holding still must send MOVE samples too. Otherwise the
                    // last moving sample can fling Market past the viewport.
                    repeat(3) {
                        SystemClock.sleep(40)
                        send(MotionEvent.ACTION_MOVE,x,y-span)
                    }
                } finally { send(MotionEvent.ACTION_UP) }
                nextSwipe=now()+500
            }
            false
        }
        return checkNotNull(observed)
    }

    private fun resumeField() {
        cached=null
        val tick=frame().tick
        until(7000,"resumed gameplay") {
            frame().tick>tick && search { it.contentDescription?.startsWith(prefix)==true }!=null
        }
    }

    private fun profession(name:String) {
        if(oldStrip) { tap(prompt(name));return }
        if(name=="Trail") {
            labels().firstOrNull { it.enabled && it.label=="Trail" }?.let { tap(it);return }
        }
        button("Pack")
        until(9000,"Pack actions or compact More") {
            search { it.isClickable && it.text?.toString() in listOf("Actions","More") }!=null
        }
        if(search { it.isClickable && it.text?.toString()=="Actions" }==null) {
            button("More")
            until(6000,"More leaf") { search { it.isClickable && it.text?.toString()=="Back" }!=null }
        }
        tap(sheetRow("Actions"))
        until(7000,"Quick actions drawer") { visibleText("Quick actions") }
        tap(sheetRow(if(name=="Camp")"Cabin" else name))
        if(name=="Market") {
            until(9000,"merchant quote") { visibleText("Market") &&
                (visibleText("Bank keeper\nRiver market") || visibleText("House keeper\nHome stall")) }
        } else {
            resumeField()
            if(name!="Trail")until(6000,"$name ribbon") { labels().any { it.enabled && it.label=="Trail" } }
        }
    }

    private fun closeMarket() {
        tap(sheetRow("Close",up=true))
        resumeField()
    }

    private fun purse(amount:Long) {
        sheetRow(if(amount<100)"$amount copper" else "Purse  ·  $amount copper",click=false)
    }

    private fun confirmOrder(coins:Boolean) {
        tap(sheetRow(if(coins)"Confirm trade" else "Confirm"))
        until(15000,"saved market transaction") {
            check(!visibleText("Confirmed · save unverified, stay here and retry") &&
                !visibleText("No change · review the fresh offer")) { "Trade was refused or failed verified saving" }
            visibleText("Confirmed · saved")
        }
    }

    private fun verifyNoRecovery() {
        // Check the service catalogue, even when a purchase tab was selected
        // by default. Include rows below the visible part of the scroll pane.
        fun listed(label:String):Boolean {
            val root=checkNotNull(ui.rootInActiveWindow)
            check(root.packageName?.toString()==test.targetContext.packageName)
            fun contains(node:AccessibilityNodeInfo):Boolean =
                node.isClickable && node.text?.toString()==label ||
                    (0 until node.childCount).any { node.getChild(it)?.let(::contains)==true }
            return contains(root)
        }
        check(listed("Buy") && listed("Sell"))
        if(listed("Services")) {
            tap(sheetRow("Services"))
            until(6000,"Services selected") { search { it.isSelected && it.text?.toString()=="Services" }!=null }
        }
        check(!listed("Recover pack") && !listed("Recover coins"))
    }

    private fun trade(item:String,price:Int):Long {
        val sale=price>0
        tap(sheetRow(if(sale)"Sell" else "Buy"))
        val total=if(sale)"Earn $price copper" else "Pay "+(-price)+" copper"
        tap(sheetRow("$item\n$total"))
        until(6000,"review $item") { visibleText("Review") }
        sheetRow(if(sale)"Receive $price copper" else total,click=false)
        val projection="Balance after trade  ·  "
        val after=sheetRow("projected balance",click=false) { it.startsWith(projection) }
            .label.removePrefix(projection).removeSuffix(" copper").toLong()
        confirmOrder(true)
        purse(after)
        log("confirmed $item at $after copper")
        return after
    }

    private fun save() {
        button("Pause")
        button("Save")
        until(15000,"verified manual save") { search { it.text?.toString()=="Saved and verified." }!=null }
        log("manual save verified")
        shot("saved")
        button("Resume expedition")
    }

    /** Horizontal servo uses only the Surveyor's rendered coordinates. Deflect up
     * to clear the shaft or when a genuine ledge stops horizontal movement. */
    private fun walk(column:Int,cross:Boolean=false) {
        repeat(7) {
            if(abs(frame().x-(column+.5))<.24) return
            approach(column,cross)
            if(abs(frame().x-(column+.5))<.34) return
        }
        error("Missed column $column")
    }

    private fun approach(column:Int,cross:Boolean) {
        val dest=column+.5
        val originX=area.left+area.width()*.1932f
        val originY=area.top+area.height()*.85f
        val end=now()+(if(stage in listOf("recover","returnhome","bore","bed"))18000 else 150000)
        var progress=frame()
        var jumpUntil=-1L
        var lastJump=-100L
        var lastWalkTick=-100L
        var old=Double.NaN
        log("walk $column")
        send(MotionEvent.ACTION_DOWN,originX,originY)
        try {
            while(now()<end) {
                val p=frame()
                val distance=dest-p.x
                if(abs(distance)<.14) break
                if(abs(p.x-progress.x)>.08 || abs(p.y-progress.y)>.09) progress=p
                val stuck=p.tick-progress.tick>=16 && p.grounded
                val gap=(args.getString("column")?.toIntOrNull()?:4)+.5
                val rim=cross && (dest-gap)*(p.x-gap)<0 && abs(p.x-gap) in .75..1.65
                if((stuck || rim) && p.tick-lastJump>=15) {
                    jumpUntil=p.tick+4
                    lastJump=p.tick
                    log("jump")
                }
                val speed=when {
                    p.tick<jumpUntil -> .82
                    abs(distance)>1.65 -> 1.0
                    abs(distance)>.75 -> .45
                    else -> .29
                } * distance.sign
                val key=if(p.tick<jumpUntil) 2.0*distance.sign else speed
                if(key!=old) {
                    send(MotionEvent.ACTION_MOVE,originX+radius*speed.toFloat(),
                        originY-(if(p.tick<jumpUntil) radius else 0f))
                    old=key
                }
                if(p.tick-lastWalkTick>100) { log("travel"); lastWalkTick=p.tick }
                SystemClock.sleep(9)
            }
        } finally { send(MotionEvent.ACTION_UP) }
        val stopped=frame().tick
        until(3000,"stick release") { frame().tick>=stopped+3 }
        check(now()<end) { "Blocked on the approach to $column" }
        log("arrived")
    }
    private fun drill() {
        walk(4)
        repeat(5) {
            val available=labels()
            if(available.any { a -> a.label.startsWith("Left rune") }) return
            if(available.any { a -> a.label.startsWith("Step up") }) {
                tap(prompt("Step up"))
                val t=frame().tick
                until(2500,"packed earth") { frame().tick>=t+6 }
            } else {
                until(2500,"digging hint") { labels().any { it.label.startsWith("Mine down") } }
                val x=area.left+area.width()*.83f
                val y=area.top+area.height()*.63f
                val t=frame().tick
                log("aim down")
                send(MotionEvent.ACTION_DOWN,x,y)
                try {
                    send(MotionEvent.ACTION_MOVE,x,y+radius)
                    until(3000,"drilling pulse") { frame().tick>=t+7 }
                } finally { send(MotionEvent.ACTION_UP) }
                val stop=frame().tick
                until(3500,"settle in shaft") { frame().tick>=stop+25 }
            }
        }
        prompt("Left rune")
    }
    private fun fight() {
        walk(6,true)
        shot("bank")
        if(labels().any { it.label.startsWith("Recover") }) use("Recover")
        use("Call Regent")
        var prior=""
        val seen=mutableSetOf<String>()
        var previousTap=""
        var tapTick=-100L
        val end=now()+60000
        while(now()<end) {
            val a=labels().firstOrNull()
            val name=a?.label.orEmpty()
            if(prior!=name) {
                log("cue $name")
                prior=name
            }
            if(name.startsWith("Recover")) error("Defeat. Retry from fight")
            if(a!=null && a.enabled && (name!=previousTap || frame().tick-tapTick>12)) {
                when {
                    name.startsWith("Claim") -> {
                        shot("claim")
                        use("Claim")
                        shot("light")
                        return
                    }
                    name.startsWith("Thorns") -> {
                        SystemClock.sleep(args.getString("leapMs")?.toLong() ?: 130L)
                        if(labels().none { it.label==name }) continue
                    }
                    !name.startsWith("Guard") && !name.startsWith("Strike exposed") -> error("Unrecognized combat cue $name")
                }
                tap(a)
                if(name.startsWith("Guard") && seen.add("guard")) shot("guard")
                if(name.startsWith("Thorns") && seen.add("jump")) shot("jump")
                previousTap=name
                tapTick=frame().tick
            }
            SystemClock.sleep(10)
        }
        error("No claim in sixty seconds")
    }
    private fun climb(label:String) {
        val y=frame().y
        tap(prompt(label))
        until(3500,"rise from shaft") { frame().y<y-1.92 }
        walk(2)
        until(3500,"land beside shaft") { abs(frame().y-9.28)<.1 }
        shot("rim")
    }

    /** A selected player-created Continental Tiny slot. Subscribe only to
     * published coordinates, visible prompts and saved-and-verified UI. */
    private fun trail(reopen:Boolean) {
        val type=checkNotNull(args.getString("ruin"))
        val column=checkNotNull(args.getString("column")).toInt()
        fun arrived() {
            walk(column)
            until(4000,"ground at ruin"){frame().grounded}
        }
        if(!reopen) {
            check(frame().moss+frame().earth+frame().stone+frame().lumen==0)
            shot("start")
            log("initial clues ${labels()}")
            walk(column-if(column>0) 6 else -6)
            shot("approach")
            arrived()
            shot("found")
            when(type){
                "ridge" -> {
                    use("Salvage")
                    shot("flight-response")
                    prompt("Brace vane",6500)
                    shot("kite")
                    use("Brace vane",6500)
                    prompt("Ride updraft")
                }
                "cave" -> {
                    var cuts=0
                    while(cuts<20) {
                        until(5000,"next step or vault"){
                            labels().any{it.label.startsWith("Split stair") || it.label.startsWith("Moth waking") || it.label.startsWith("Take Mossbound")}
                        }
                        if(labels().none{it.label.startsWith("Split stair")})break
                        val depth=frame().y
                        tap(prompt("Split stair"))
                        until(4000,"drop to next slab"){frame().y>depth+.78 && frame().grounded}
                        cuts++
                        if(cuts==4)shot("well")
                    }
                    log("slabs $cuts")
                    shot("chamber")
                    use("Take Mossbound",6500)
                    prompt("Ride echo")
                }
                "shore" -> {
                    use("Sift drowned")
                    prompt("Bind pearl",6500)
                    shot("ray")
                    use("Bind pearl",6500)
                    until(4000,"two loose Lumen"){frame().lumen==2}
                }
                else -> error("Unknown route")
            }
            val tick=frame().tick
            until(4000,"reward presentation"){frame().tick>=tick+25}
            shot("reward")
        } else {
            check(abs(frame().x-column-.5)<.4)
            log("return ${labels()} inventory ${frame().lumen}")
            shot("return")
            if(type=="shore"){
                check(frame().lumen==2)
                until(3000,"live beacon"){labels().any{it.label.startsWith("Pearl lamp")}}
            } else {
                val y=frame().y
                tap(prompt(if(type=="ridge")"Ride updraft" else "Ride echo"))
                until(4500,"travel beyond ordinary jump"){frame().y<y-4}
                shot("flight")
                if(type=="cave"){
                    until(4500,"clear shaft"){frame().y<y-12}
                    walk(column+1)
                }
                until(5000,"land again"){frame().grounded}
                shot("landed")
            }
        }
    }

    private fun duel(call:String){
        fun settle(ticks:Int=19) {
            val now=frame().tick
            until(12000,"presentation after action"){frame().tick>=now+ticks}
        }
        if(call=="Call Unstruck")settle()
        shot("shrine")
        if(args.getString("loss")=="1"){
            tap(prompt(call))
            settle(23)
            shot("warning")
            prompt("Recover",28000)
            settle()
            shot("loss")
            tap(prompt("Recover"))
        }
        tap(prompt(call))
        var strikes=0
        while(strikes<7){
            until(18000,"tell or relic"){labels().any{it.label.startsWith("Take relic")||it.label.contains("/   Deflect")||it.label.contains("/   Ground")}}
            if(labels().any{it.label.startsWith("Take relic")})break
            val guard=if(labels().any{it.label.contains("/   Deflect")})"Deflect" else "Ground"
            if(strikes<3){settle(9);shot("tell-$strikes")}
            tap(prompt(guard))
            val strike=prompt("Strike",12500)
            if(strikes==0){settle(12);shot("open")}
            tap(strike)
            strikes++
        }
        settle()
        shot("quiet")
        tap(prompt("Take relic"))
        prompt(if(call=="Call Reed")"Chime lift" else "Tongue lift")
        settle(25)
        shot("reward")
    }

    private fun depthRun(reopened:Boolean){
        val column=checkNotNull(args.getString("column")).toInt()
        if(reopened){
            // A save may be mid-flight. Start measuring travel at rest.
            until(32000,"floor on cold resume"){frame().grounded}
            val y=frame().y
            shot("return")
            tap(prompt("Tongue lift"))
            until(14000,"relic lift"){frame().y<y-25}
            shot("ascent")
            if(args.getString("sky")=="1"){
                repeat(12){
                    until(6500,"cloud layer or lift"){
                        labels().any{it.enabled && (it.label=="Tongue lift"||it.label.startsWith("Call Tempest"))}
                    }
                    if(labels().any{it.label.startsWith("Call Tempest")}){
                        duel("Call Tempest")
                        return
                    }
                    tap(prompt("Tongue lift"))
                    val t=frame().tick
                    until(1500,"next lift"){frame().tick>t+12}
                }
                error("No storm in this ascent")
            }
            val end=now()+75000
            var next=frame().tick
            while(now()<end && frame().y>=6) {
                val offer=labels().firstOrNull{it.label=="Tongue lift" && it.enabled}
                if(offer!=null && frame().tick>=next) {
                    tap(offer)
                    next=frame().tick+9
                }
                SystemClock.sleep(30)
            }
            check(frame().y<6)
            shot("sky")
            walk(column-4)
            until(30000,"ground by the wheel"){frame().grounded}
            check(frame().y < 14.0)
            shot("bank")
            return
        }
        if(stage=="echo"){
            // Leave the player's own receiver intact. The equipped bow, light,
            // journal and mill all belong to this same earned campaign.
            prompt("Chime lift")
            shot("camp")
            // A restored campaign can already be in the vault. Let loose sand
            // settle before choosing a cut and never lift out of a found chamber.
            if(frame().y in 8.5..12.0)tap(prompt("Chime lift"))
            if(frame().y>60) {
                val start=frame().tick
                until(32000,"settled vault"){frame().tick>start+300 && frame().grounded}
                shot("settled")
                if(labels().any{it.label=="Cut alcove"}){
                    tap(prompt("Cut alcove"))
                    val progress=frame().tick
                    until(30000,"vault floor"){frame().tick>progress+160 && frame().grounded}
                    shot("alcove")
                }
                duel("Call Unstruck")
                return
            }
        } else check(frame().stone+frame().earth+frame().moss+frame().lumen==0)
        shot("start")
        walk(column)
        shot("threshold")
        var cuts=0
        while(cuts<90){
            until(25000,"survey settled"){
                frame().grounded && labels().any{it.enabled && (it.label.startsWith("Cut")||it.label=="Center"||it.label.startsWith("Call Unstruck"))}
            }
            if(frame().y>60){
                val at=frame().tick
                until(25000,"stable bell landing"){frame().tick>at+510 && frame().grounded}
                log("vault after settling "+labels())
            }
            val actions=labels()
            if(actions.any{it.label.startsWith("Call Unstruck")})break
            if(actions.none{it.enabled && (it.label.startsWith("Cut") || it.label=="Center")}) continue
            if(actions.any{it.label=="Center"}){tap(prompt("Center"));until(3500,"centered"){labels().none{it.label=="Center"}};continue}
            if(actions.any{it.label.startsWith("Chime /")}){
                tap(prompt(if(args.getString("rot")=="1")"Chime / Rot" else "Chime / Null"))
                prompt("Chime lift")
                shot("chime")
                continue
            }
            if(actions.any{it.label=="Cut alcove"}){
                shot("slate")
                tap(prompt("Cut alcove"))
                val opened=frame().tick
                until(20000,"stone settled"){frame().tick>=opened+300 && frame().grounded}
                if(labels().any{it.label.startsWith("Call Unstruck")})break
                cuts++
                continue
            }
            val y=frame().y
            tap(prompt("Cut down"))
            until(9000,"land after cut"){frame().y>y+.7 && frame().grounded}
            cuts++
            if(cuts==10||cuts==18)shot("shaft-$cuts")
        }
        prompt("Call Unstruck")
        duel("Call Unstruck")
        if(stage=="echo") return
        val y=frame().y
        tap(prompt("Tongue lift"))
        until(6000,"rise 25 tiles"){frame().y<y-25}
        shot("flight")
        until(10000,"back on stone"){frame().grounded && abs(frame().y-y)<.5}
    }
    private fun waterworks(route:String){
        fun waitForTicks(n:Int){
            val tick=frame().tick
            until(maxOf(5000L,n*90L),"clock +$n"){frame().tick>=tick+n}
        }
        fun hit(s:String){
            if(s=="River" || s=="Dig" || s=="Trail")profession(s) else tap(prompt(s))
            waitForTicks(12)
            log("after $s "+labels())
        }
        fun watch(s:String){
            log("capture $s "+labels()+" stock "+frame())
            shot(s)
        }
        val ore=args.getString("ore")?.toInt()?:-7
        val span=args.getString("span")?.toInt()?:-12
        when(route){
            "quarry"->{
                hit("River")
                watch("bearing")
                if(frame().y<9.0)walk(ore)
                watch("flint")
                hit("Dig")
                var cuts=0
                while(frame().stone<(if(args.getString("inlet")=="old")7 else 6) && cuts<6 && frame().y<13.0){
                    val prev=frame()
                    tap(prompt("Dig down"))
                    until(6000,"quarry floor"){frame().y>prev.y+.65 && frame().grounded}
                    cuts++
                    log("cut $cuts "+frame())
                    if(cuts==2)watch("seam")
                }
                // Accumulate construction stone by ordinary held side mining.
                // Stop at six rather than cutting through the next seam.
                var witnessedPick:String?=null
                for(side in listOf(-1,1,-1,1,-1,1)){
                    if(frame().stone>=if(args.getString("inlet")=="old")7 else 6)break
                    val ox=area.left+area.width()*.83f
                    val oy=area.top+area.height()*.63f
                    val last=frame()
                    var stroke:DrawnPrisma?=null
                    send(MotionEvent.ACTION_DOWN,ox,oy)
                    try{
                        send(MotionEvent.ACTION_MOVE,ox+side*radius,oy)
                        until(6000,"work quarry face"){
                            val p=frame()
                            // Sample every rendered pose we see during the hold. Never
                            // delay release to chase a particular animation frame.
                            if(p.tick>last.tick && p.stone==last.stone && p.grounded && p.mineMode &&
                                p.miningProgress>0f && p.heroSlot in 54..59)stroke=p
                            p.stone>last.stone || p.tick-last.tick>90
                        }
                    }finally{send(MotionEvent.ACTION_UP)}
                    waitForTicks(6)
                    val after=frame()
                    log("face $side "+after)
                    stroke?.let { p ->
                        if(after.stone>p.stone && after.terrainEpoch>p.terrainEpoch){
                            witnessedPick="FLINT_WORK_PASS seed=${p.nativeSeed} tick=${p.tick} heroSlot=${p.heroSlot} "+
                                "progress=${p.miningProgress} stone=${p.stone}->${after.stone}"
                        }
                    }
                }
                // The standard River quarry needs three side cuts. Other seams
                // can supply all required stone through the Dig down action.
                if(frame().nativeSeed==40101L && args.getString("kit")=="on"){
                    val proof=checkNotNull(witnessedPick) {
                        "No drawn pick pose during a successful held quarry cut"
                    }
                    log(proof)
                    test.sendStatus(1,Bundle().apply { putString("stage",proof) })
                }
                hit("River")
                watch("stock")
                hit("Flint knife")
                watch("knife")
                hit("Trail")
                hit("Chime / Null")
                watch("chime")
            }
            "regent"->{
                tap(prompt("Chime lift"))
                walk(span)
                until(7000,"ground after lift"){frame().grounded}
                hit("River")
                watch("dry")
                hit("Nodule")
                profession("Trail")
                duel("Call Reed")
                hit("River")
                watch("seal")
                hit("Fit Seal")
                args.getString("inlet")?.let {key->
                    hit(when(key){ "root"->"Drain roots";"dry"->"Prime mill";"old"->"Fit inlet";else->key })
                    watch("lined")
                }
                if(labels().any{it.label=="Open gate"}) hit("Open gate")
                watch("release")
                prompt("Lift marl",18000)
                watch("hydrated")
                hit("Lift marl")
                if(args.getString("inlet")=="old" && frame().stone<1) error("another stone required for pick")
                hit("Forge pick")
                hit("Set grate")
                hit("Float lamp")
                prompt("Dam outlet")
                waitForTicks(20)
                watch("metered")
            }
            "wheel"->{
                hit("River")
                prompt("Lift grate")
                watch("resumed")
                hit("Dam outlet")
                prompt("Clear dam")
                waitForTicks(32)
                watch("stalled")
                hit("Clear dam")
                waitForTicks(32)
                watch("turn")
                hit("Lift grate")
                prompt("Set grate")
                waitForTicks(30)
                watch("rush")
                hit("Set grate")
                watch("meter")
                profession("Trail")
                tap(prompt("Chime lift"))
                walk(0,true)
                until(7000,"home"){frame().grounded}
                watch("home")
            }
        }
    }

    /** Walk the ordinary Pack UI on both sides of the Lodge process restart.
     * The active map must speak the very same home shown in Discoveries. */
    private fun followCabin() {
        button("Pack")
        until(9000,"Journal tab or More") {
            search { it.isClickable && it.text?.toString() in listOf("Journal","More") }!=null
        }
        if(search { it.isClickable && it.text?.toString()=="Journal" }==null) {
            button("More")
            until(6000,"Pack destinations") { visibleText("Pack & journal") }
        }
        tap(sheetRow("Journal"))
        tap(sheetRow("Discoveries"))
        val follow=sheetRow("Guide me home")
        until(6000,"Journal owns the visible header") {
            val journal=search { it.isVisibleToUser && it.isClickable && it.text?.toString()=="Journal" }
            val selected=journal ?: search { it.isVisibleToUser && it.isClickable && it.text?.toString()=="More" }
            selected?.isSelected==true && search {
                it.isVisibleToUser && it.isClickable && it.isSelected && it.text?.toString()=="Pack"
            }==null
        }
        val target=checkNotNull(search { it.isClickable && it.text?.toString()=="Guide me home" })
            .contentDescription.toString().substringAfter(" · ")
        val xy=target.split(", ")
        check(xy.size==2 && NightHeading.inBounds(xy[0].toInt(),xy[1].toInt()))
        check(search { it.text?.toString()?.contains("Home   ·   $target")==true }!=null)
        shot("homeward")
        tap(follow)
        until(9000,"active Home bearing") {
            search {
                val description=it.contentDescription?.toString().orEmpty()
                description.startsWith("Guide. Home,") && "At $target." in description && it.isEnabled
            }!=null
        }
        shot("home-bearing")
        log("HOMEWARD_TOUCH_PASS $target")
        button("Close")
        resumeField()
    }

    private fun homestead(route:String) {
        fun waitTicks(n:Int){
            val t=frame().tick
            until(6000,"$n simulation ticks"){frame().tick>=t+n}
        }
        fun selectTab(s:String){
            profession(s)
            SystemClock.sleep(400)
            log("opened $s "+labels())
        }
        fun photo(s:String){
            SystemClock.sleep(275)
            log("state $s "+labels())
            shot(s)
        }
        fun hit(s:String){
            tap(prompt(s))
            SystemClock.sleep(390)
        }
        val shaft=args.getString("column")?.toInt()?:4
        when(route){
            "grove"->{
                check(frame().stone+frame().earth+frame().moss+frame().lumen==0)
                photo("start")
                selectTab("Grove")
                photo("kit")
                use("Branch");use("Bark cord");use("Flake");use("Make axe")
                waitTicks(18)
                photo("axe")
                args.getString("tree")?.toInt()?.let{walk(it)}
                var taps=0
                while(taps<10 && labels().none{it.label=="Take logs"}){
                    until(6500,"trunk or logs"){labels().any{it.label=="Take logs" || it.label=="Chop"}}
                    if(labels().any{it.label=="Take logs"}) break
                    tap(prompt("Chop"))
                    waitTicks(14)
                    taps++
                    if(taps==1)photo("notch")
                    if(taps==4)shot("fall")
                }
                prompt("Take logs")
                photo("down")
                use("Take logs")
                photo("stump")
                if(labels().any{it.label=="Plant"}){hit("Plant");photo("sapling")}
                if(args.containsKey("tree"))walk(0)
                // Walking settles the stick, but the last hop may still
                // be in flight. Opening the drawer pauses the world and
                // correctly disables trade until the hero has landed.
                until(7000,"solid footing at the timber stall"){frame().grounded}
                selectTab("Market")
                photo("offer")
                if(oldStrip) {
                    // The upgrade route first drives the actual merged Preview 08.
                    val prior=args.getString("fromBuild")=="30013"
                    hit(if(prior) "Sell 100C" else "Sell1 +100C")
                    photo("bronze")
                    prompt(if(prior) "Lamp 40C" else "Lamp -40C")
                } else {
                    check(trade("Timber  ·  1 log",100)==100L)
                    photo("bronze")
                    tap(sheetRow("Buy"))
                    sheetRow("Lamp  ·  1 Lumen\nPay 40 copper")
                    closeMarket()
                }
                if(args.getString("kit")=="on"){
                    selectTab("Kit")
                    hit("Next")
                    hit("Next")
                    hit("Make 6")
                    prompt("Stow")
                    photo("ammo")
                }
            }
            "camp","homecheck"->{
                if(route=="camp"){
                    selectTab("Market")
                    // The quote includes the balance after this purchase. A
                    // second tap on the previous revision is deliberately
                    // rejected. Wait for both the stock and the next quote.
                    if(oldStrip)repeat(2) {
                        val before=frame().earth
                        val offer=prompt("Soil2 -10C = ")
                        val balance=offer.label.substringAfterLast("= ").toInt()
                        tap(offer)
                        until(4500,"two earth and a fresh soil quote") {
                            frame().earth==before+2 &&
                                labels().any { it.enabled && it.label=="Soil2 -10C = ${balance-10}" }
                        }
                        log("soil received at balance $balance")
                    } else repeat(2) { n ->
                        val before=frame().earth
                        if(n>0)selectTab("Market")
                        purse(100L-n*10)
                        check(trade("Soil  ·  2 earth",-10)==90L-n*10)
                        // A refreshed, still-purchasable card has no sold-out or
                        // capacity suffix. Check actual tile stock after resume.
                        sheetRow("Soil  ·  2 earth\nPay 10 copper")
                        closeMarket()
                        until(4500,"two earth and a fresh soil quote") { frame().earth==before+2 }
                    }
                    photo("soil")
                    walk(args.getString("campColumn")?.toInt() ?: 2)
                    waitTicks(12)
                }
                selectTab("Dig")
                selectTab("Camp")
                if(route=="camp"){
                    photo("site")
                    hit("Build ")
                    photo("shelter")
                    hit("Set home")
                }
                prompt("Use spawn")
                photo("home")
                if(route=="homecheck"){
                    hit("Cut roof")
                    waitTicks(16)
                    photo("breach")
                    hit("Build ")
                    waitTicks(16)
                    prompt("Use spawn")
                    photo("restored")
                }
                if(args.getString("terrain")=="4" && args.getString("seed")=="2047400137" &&
                    args.getString("campColumn")=="294") {
                    fun enterLoft() {
                        selectTab("Market")
                        check(visibleText("House keeper\nHome stall"))
                        purse(80)
                        closeMarket()
                        selectTab("Loft")
                    }
                    // The loft is changed only by on-screen taps. Confirm
                    // the live submitted batch before retaining each image.
                    fun loftPhoto(name:String) {
                        val stored=when(name) {
                            "loft-full","loft-restored" -> 4
                            "loft-three" -> 3
                            "loft-one" -> 1
                            "loft-empty","loft-returned" -> 0
                            else -> error("Unknown loft photo $name")
                        }
                        val from=frame().tick
                        until(6000,"Rusk at $stored boards") {
                            val p=frame()
                            p.tick>from && (if(stored>=3)p.roostQuads in 60..Rusk.LIMIT else p.roostQuads==0)
                        }
                        photo(name)
                        val count=frame().roostQuads
                        check(if(stored>=3)count in 60..Rusk.LIMIT else count==0)
                        log("GABLE_TOUCH_PASS $name boards=$stored quads=$count")
                    }
                    NightLoft.replay(route,frame(),::hit,{labels().map { it.label }},::loftPhoto,
                        if(oldStrip)null else ::enterLoft)
                    followCabin()
                }
            }
            "shaft","brace"->{
                selectTab("Grove")
                photo("saved-stump")
                check(labels().none{it.label=="Take logs"||it.label=="Branch"})
                selectTab("Dig")
                photo("bank")
                walk(shaft,true)
                photo("lip")
                var cuts=0
                while(cuts<12){
                    until(7000,"bank settled"){frame().grounded && labels().any{it.label=="Footway"||it.label=="Dig down"}}
                    if(labels().any{it.label=="Footway"})break
                    val y=frame().y
                    tap(prompt("Dig down"))
                    until(6500,"land after excavation"){frame().grounded && frame().y>y+.65}
                    cuts++
                    if(cuts==2||cuts==4)photo("cut-$cuts")
                }
                photo("under")
                if(labels().any{it.label=="Wall 1W"}){
                    hit("Wall 1W")
                    prompt("Lift wall")
                    photo("lining")
                    use("Lift wall")
                    photo("exposed")
                    hit("Wall 1W")
                }
                use("Footway")
                prompt("Cut plug")
                photo("plug")
                if(route=="brace"){hit("Brace 1W");prompt("Unbrace");photo("beam")}
                val before=frame().tick
                tap(prompt("Cut plug"))
                waitTicks(9)
                shot("grains")
                walk(shaft+1)
                log("under sand after "+(frame().tick-before))
                shot("risk")
                if(route=="brace"){
                    waitTicks(330)
                    check(labels().none{it.label=="Respawn"})
                    photo("safe")
                }else{
                    val successor=args.getString("oath")=="on"
                    val resume=if(successor)"New scout" else "Respawn"
                    prompt(resume,22000)
                    // Rust stops the world clock at zero HP. Wait for a
                    // second presented frame, not for another game tick.
                    until(7000,"settled Lastwick pose"){frame().heroSlot==227}
                    val fallen=frame()
                    check(fallen.heroSlot==227)
                    until(7000,"fallen Hero held on the same tick"){
                        val p=frame()
                        p!==fallen && p.heroSlot==227 && p.tick==fallen.tick &&
                            p.x==fallen.x && p.y==fallen.y && p.nativeSeed==fallen.nativeSeed
                    }
                    photo("death")
                    check(labels().none {it.label==if(successor)"Respawn" else "New scout"})
                    check(frame().let { it.tick==fallen.tick && it.heroSlot==227 })
                    tap(prompt(resume))
                    // A slow compositor can skip the short rising sequence.
                    // Always require a drawn live Hero after recovery.
                    var rise:Int?=null
                    fun standingAtHome(p:DrawnPrisma)=
                        p.nativeSeed==fallen.nativeSeed && p.grounded && abs(p.x-.5)<.7 &&
                            (p.heroSlot==TrailPose.NORMAL.slot || p.heroSlot in 12..17 || p.heroSlot in 216..221)
                    until(7000,"home after death"){
                        val p=frame()
                        if(p.heroSlot in 228..233)rise=p.heroSlot
                        abs(p.x-.5)<.7 && p.grounded && p.tick>fallen.tick
                    }
                    val landing=frame().tick
                    until(7000,"ordinary Hero after $resume"){
                        val p=frame()
                        if(p.heroSlot in 228..233)rise=p.heroSlot
                        p.tick>landing && standingAtHome(p) &&
                            labels().none { it.label=="Respawn" || it.label=="New scout" }
                    }
                    photo("home")
                    val home=frame()
                    check(home.tick>landing && standingAtHome(home))
                    val proof="LASTWICK_DRAW_PASS seed=${home.nativeSeed} fallen=${fallen.heroSlot} " +
                        "action=$resume rise=${rise ?: "unobserved"} home=${home.heroSlot} ticks=${fallen.tick},${home.tick}"
                    log(proof)
                    test.sendStatus(1,Bundle().apply { putString("stage",proof) })
                }
            }
            "recover"->{
                selectTab("Market")
                photo("marker")
                if(!oldStrip)closeMarket()
                // Reach the sling from the bank nearest spawn on either route.
                val rim=if(shaft<0) shaft+1 else shaft-1
                // A previous attempt may have slipped off the edge. Use the
                // earned lift to leave the trench, never move the actor by fiat.
                if(frame().y>9.0){
                    selectTab("Trail")
                    tap(prompt("Chime lift"))
                    walk(rim,true)
                    until(6000,"bank after lift"){frame().grounded && frame().y<9.0}
                    if(oldStrip)selectTab("Market")
                } else walk(rim,true)
                if(oldStrip) {
                    prompt("Recover")
                    photo("pack")
                    hit("Recover")
                    check(labels().none{it.label=="Recover"})
                    photo("owned")
                } else {
                    selectTab("Market")
                    tap(sheetRow("Services"))
                    tap(sheetRow("Recover pack"))
                    photo("pack")
                    confirmOrder(false)
                    verifyNoRecovery()
                    photo("owned")
                    closeMarket()
                }
                walk(0,true)
                val old=frame().lumen
                if(oldStrip)hit("Lamp -40C") else {
                    selectTab("Market")
                    trade("Lamp  ·  1 Lumen",-40)
                    closeMarket()
                }
                until(4500,"bought one lamp"){frame().lumen==old+1}
                photo("receipt")
            }
            "returnhome"->{
                selectTab("Market")
                photo("ledger")
                check(frame().lumen>0)
                if(!oldStrip)closeMarket()
                selectTab("Grove")
                photo("return")
                selectTab("Dig")
                walk(if(shaft<0) shaft+1 else shaft-1,true)
                photo("collapse")
                val balance=frame().lumen
                hit("Fit lamp")
                until(6000,"spend purchased lamp"){frame().lumen==balance-1}
                photo("light")
            }
            "bore"->{
                selectTab("Kit")
                prompt("Stow")
                photo("retained")
                if(args.getString("bow")=="on"){
                    hit("Prev")
                    hit("Make")
                    hit("Equip")
                    prompt("Stow")
                    photo("bow")
                }
                selectTab("Trail")
                // Cross the flint cut with one deliberate lift from its
                // eastern lip, or climb straight out if already inside.
                if(frame().x > -4.0 && frame().y < 9.0) walk(-4,true)
                tap(prompt("Chime lift"))
                walk(-12,true)
                until(7000,"mill bank"){frame().grounded}
                selectTab("River")
                hit("Lift grate")
                walk(-10)
                photo("fault")
                hit("Brace 1W")
                walk(0,true)
                until(7000,"home bank"){frame().grounded}
                selectTab("Dig")
                repeat(2){
                    val y=frame().y
                    hit("Dig down")
                    until(7000,"pilot"){frame().grounded && frame().y>y+.6}
                }
                selectTab("River")
                photo("pilot")
                hit("Bore home")
                hit("Recall lamp")
                prompt("Lift marl",18000)
                photo("branch")
            }
            "bed"->{
                if(args.getString("bow")=="on"){
                    selectTab("Kit")
                    prompt("Stow")
                    photo("bow-restored")
                    if(args.getString("index")=="on") {
                        fun pick(name:String,caption:String) {
                            button("Pause")
                            // The field also has a Pack button. Wait for the modal
                            // before addressing the equipment index by its label.
                            until(6000,"focused pause sheet") {
                                search { it.text?.toString()=="Resume expedition" }!=null
                            }
                            button("Pack")
                            button("Find equipment")
                            button("Packed")
                            var row:Action?=null
                            until(6000,name) {
                                row=search { it.isClickable && it.contentDescription?.startsWith(name)==true }?.let(::action)
                                row?.enabled==true
                            }
                            shot(caption)
                            tap(checkNotNull(row))
                        }
                        pick("3  Wood arrows","packed")
                        prompt("Make 6")
                        photo("arrows-selected")
                        pick("2  Yew bow","equipped")
                        prompt("Stow")
                        photo("bow-selected")
                        if(BuildConfig.RIVER_REPORT) {
                            // Use the restored player's own bow. Selecting Hand first
                            // also puts its cards above the fold on the cover screen.
                            button("Pack")
                            button("Gear")
                            until(6000,"gear list ready") { search { it.text?.toString()=="All gear" }!=null }
                            button("Hand, Yew bow. Browse slot")
                            fun wornBow():Action?=search {
                                val label=it.contentDescription?.toString().orEmpty()
                                it.isClickable && label.startsWith("Yew bow, ") && ", equipped" in label &&
                                    it.refresh() && it.isVisibleToUser && it.contentDescription?.toString()==label
                            }?.let(::action)?.takeIf { it.enabled }
                            var bow:Action?=null
                            // A stale pre-filter coordinate selects the spear after the
                            // Field pick disappears. First observe the new heading,
                            // then require a stable, freshly read target as in button().
                            var stableSince=now()
                            until(6000,"worn bow in Hand") {
                                val filtered=search { it.text?.toString()=="Hand" && !it.isClickable }!=null
                                val current=if(filtered) wornBow() else null
                                if(current!=bow) {
                                    bow=current
                                    stableSince=now()
                                }
                                current!=null && now()-stableSince>=260
                            }
                            tap(checkNotNull(bow))
                            until(6000,"current bow beside stowed preview") {
                                listOf("Current","Yew bow","If stowed","Hand empty").all { label ->
                                    search { it.text?.toString()==label }!=null
                                }
                            }
                            photo("bow-fit")
                            button("Back")
                            until(6000,"preview cancelled with bow still worn") { wornBow()!=null }
                            button("Close")
                            waitTicks(5)
                            // Closing Gear should keep the selected Kit page, even after
                            // a long preview. Do not reopen it or reselect the bow.
                            prompt("Stow")
                            if(!oldStrip) {
                                until(4500,"same worn Yew bow after cancelling its preview") {
                                    val kit=labels()
                                    kit.any { it.enabled && it.label=="Stow" } &&
                                        kit.any { !it.enabled && it.label.startsWith("2/") &&
                                            "Yew bow  Worn" in it.label }
                                }
                                photo("bow-retained")
                            }
                        }
                    }
                }
                selectTab("River")
                prompt("Lift marl",18000)
                photo("receiver")
                hit("Lift marl")
                photo("harvest")
                hit("Lift grate")
                waitTicks(36)
                photo("removed")
                hit("Bore home")
                waitTicks(36)
                photo("diverted")
            }
            "relight"->{
                selectTab("Dig")
                photo("reopened")
                // A natural Lumen seam in a Deep Country bank remains
                // separate from the one purchased and installed here.
                val saved=File(test.targetContext.filesDir,"vesperwake-world-slot-1.bin").readBytes()
                val expected=java.nio.ByteBuffer.wrap(saved).getInt(38+53)
                check(frame().lumen==expected)
                log("purchased lamp still installed, loose stock="+expected)
                selectTab("Market")
                if(oldStrip)check(labels().none{it.label=="Recover"}) else verifyNoRecovery()
                photo("cleared")
                if(!oldStrip)closeMarket()
            }
        }
    }
    /** Follow the visible bank from the rendered WLD1 packet. No fixed walk length,
     * teleports, direct action calls or test-only terrain. */
    /** Use the on-screen pool and local bedding. No preview map or test edits. */
    fun breach(seed:Long) {
        stage="spill"
        trace.writeText("uptime_ms\ttick\tx\ty\tleg\tevent\n")
        test.runOnMainSync {
            val at=IntArray(2)
            field.getLocationOnScreen(at)
            area.set(at[0],at[1],at[0]+field.width,at[1]+field.height)
            tray.getLocationOnScreen(at)
            area.bottom=at[1]
            radius=minOf(ControlStore(test.targetContext).read().sizeDp*field.resources.displayMetrics.density,area.width()*.14f,area.height()*.17f)
            field.setTag(R.id.vesper_prisma_proof,pose)
        }
        try {
            until(8000,"profile 4 pool"){pose.get()?.let{it.nativeSeed==seed && it.grounded && it.geology!=null}==true}
            val start=frame()
            val bed=checkNotNull(start.geology)
            val width=start.fieldWidth
            val roof=bed.indices.filter { i ->
                i>=width && i%width>0 && i+4*width<bed.size && bed[i-width].toInt()==8 && bed[i-width-1].toInt()==8 &&
                (0..3).all { (bed[i+it*width].toInt() and 7) in 1..3 } &&
                bed[i+4*width].toInt()==0 && abs(i/width+start.fieldTop-start.y)<9
            }.minByOrNull { abs(it%width+start.fieldLeft+.5-start.x) } ?: error("No wet roof over a visible hollow")
            val column=roof%width+start.fieldLeft
            val level=roof/width+start.fieldTop
            fun reflectedAt(p:DrawnPrisma):Int {
                val i=(level-p.fieldTop)*p.fieldWidth+column-p.fieldLeft
                return checkNotNull(p.reflected)[i].toInt() and 7
            }
            check(reflectedAt(start)==0)
            log("seed=$seed reservoir=$column,$level")
            walk(column)
            until(5000,"settled on pool bed"){frame().grounded && frame().mineMode}
            val before=frame()
            check(kotlin.math.floor(before.x).toInt()==column && kotlin.math.round(before.y+.72).toInt()==level)
            shot("roof")
            val x=area.left+area.width()*.65f
            val y=area.top+area.height()*.67f
            fun stock(p:DrawnPrisma)=p.moss+p.earth+p.stone+p.lumen
            send(MotionEvent.ACTION_DOWN,x,y)
            try {
                send(MotionEvent.ACTION_MOVE,x,y+radius)
                until(12500,"first cut"){stock(frame())>stock(before)}
                log("breach first cut")
                shot("first")
                until(22000,"open the lower corridor"){stock(frame())>=stock(before)+4}
            } finally {send(MotionEvent.ACTION_UP)}
            val open=frame()
            until(8000,"water below the old sill") {
                val p=frame()
                p.tick>=open.tick+25 && p.geology?.let { layer ->
                    layer.indices.any { i ->
                        val dy=i/p.fieldWidth+p.fieldTop-level
                        dy in 1..12 && abs(i%p.fieldWidth+p.fieldLeft-column)<=8 && layer[i].toInt()==8
                    }
                }==true
            }
            val after=frame()
            val depths=checkNotNull(after.reflected).map { (it.toInt() ushr 3) and 15 }
            check(depths.any { it in 1..14 }){"No partial water levels in the final plane"}
            val tone=reflectedAt(after)
            check(tone in 4..7){"No cool light through the excavated bed ($tone)"}
            log("stock=${stock(before)}->${stock(after)} water below sill light 0->$tone partial=${depths.count{it in 1..14}}")
            shot("runoff")
        } finally {
            test.runOnMainSync {field.setTag(R.id.vesper_prisma_proof,null)}
        }
    }

    fun reapBank(seed:Long):Pair<Int,Int> {
        stage="reed"
        trace.writeText("uptime_ms\ttick\tx\ty\tleg\tevent\n")
        test.runOnMainSync {
            val at=IntArray(2)
            field.getLocationOnScreen(at)
            area.set(at[0],at[1],at[0]+field.width,at[1]+field.height)
            tray.getLocationOnScreen(at)
            area.bottom=at[1]
            radius=minOf(ControlStore(test.targetContext).read().sizeDp*field.resources.displayMetrics.density,area.width()*.14f,area.height()*.17f)
            field.setTag(R.id.vesper_prisma_proof,pose)
        }
        try {
            until(8000,"living reed") { pose.get()?.wildlife?.let { it[1]==18 && it[5]==13 }==true }
            val start=frame()
            check(start.nativeSeed==seed)
            val bank=checkNotNull(start.wildlife)
            val x=Math.floorDiv(bank[2],16)
            val y=Math.floorDiv(bank[3],16)
            check(abs(bank[4])==1)
            log("seed=$seed anchor=$x,$y side=${bank[4]}")
            until(8500,"water contact") {
                frame().wildlife?.let { it[5]==13 && it[7] in 110..130 && it[6] and 4096!=0 && it[2]==bank[2] && it[3]==bank[3] }==true
            }
            shot("contact")
            walk(x-2*bank[4])
            until(4500,"same reachable cutting") {
                frame().wildlife?.let { it[26]==107 && it[17]==x && it[18]==y }==true
            }
            val offered=frame().tick
            until(3500,"settled offer on original bank") {
                val live=frame()
                live.tick>=offered+25 && live.wildlife?.let {
                    it[26]==107 && it[17]==x && it[18]==y
                }==true
            }
            shot("offer")
            // On the dock a nearby tree can own the hand. Selecting Trail
            // brings up the full WLD1 controls, including the bank cutting.
            if(!oldStrip)profession("Trail")
            prompt("Cut reed")
            shot("cutting")
            val cut=prompt("Cut reed")
            val before=frame()
            check(before.wildlife?.let { it[26]==107 && it[17]==x && it[18]==y &&
                it[1]==18 && it[5]==13 && it[2]==bank[2] && it[3]==bank[3] }==true)
            tap(cut)
            until(4500,"one moss, active remedy and perch retired") {
                val p=frame()
                p.moss==before.moss+1 && p.wildlife?.let {
                    it[16]==107 && (it[5]!=13 || it[2]!=bank[2] || it[3]!=bank[3]) &&
                        (it[26]!=107 || it[17]!=x || it[18]!=y)
                }==true
            }
            log("harvested=$x,$y moss=${before.moss}->${frame().moss} remedy=107")
            // UiAutomation snapshots the composed surface, which may trail
            // the published Vulkan pose. Confirm the settled receipt too.
            val applied=frame().tick
            until(3500,"settled cutting") { frame().tick>=applied+25 }
            val settled=frame()
            check(settled.moss==before.moss+1 && settled.wildlife?.let {
                it[16]==107 && (it[5]!=13 || it[2]!=bank[2] || it[3]!=bank[3])
            }==true)
            shot("harvest")
            return x to y
        } catch(t:Throwable) {
            log("failed $t")
            runCatching { shot("failure") }
            throw t
        } finally {
            test.runOnMainSync { field.setTag(R.id.vesper_prisma_proof,null) }
        }
    }

    fun run() {
        val legs=linkedMapOf<String,()->Unit>(
            "fenwalk" to {
                check(abs(frame().x+3.5)<.1)
                shot("lanternfen")
                walk(35); shot("east-marsh")
                walk(108); shot("steppe")
                // Seed 237019 crosses from Lanternfen to Vitrial at x=96.
                // Re-enter twice on the same surface. Do not reset the
                // renderer, reposition the character or clear the cache.
                walk(93); shot("west-return")
                walk(101); shot("east-return")
                walk(93)
                walk(133); shot("windbreak")
            },
            "fenreturn" to {
                check(abs(frame().x-133.5)<.6)
                shot("steppe-reopened")
            },
            "camp" to { homestead("camp") },
            "homecheck" to { homestead("homecheck") },
            "grove" to { homestead("grove") },
            "quarry" to { waterworks("quarry") },
            "regent" to { waterworks("regent") },
            "wheel" to { waterworks("wheel") },
            "shaft" to { homestead("shaft") },
            "brace" to { homestead("brace") },
            "recover" to { homestead("recover") },
            "returnhome" to { homestead("returnhome") },
            "bore" to { homestead("bore") },
            "bed" to { homestead("bed") },
            "relight" to { homestead("relight") },
            "echo" to { depthRun(false) },
            "depth" to { depthRun(false) },
            "tongue" to { depthRun(true) },
            "cut" to { walk(0); shot("reed"); use("Cut wick") },
            "pry" to { walk(1); use("Pry stone") },
            "amber" to { walk(2); use("Extract peat") },
            "tracks" to { walk(3); use("Read heron") },
            "fitting" to { walk(5); use("Salvage wheel") },
            "lamp" to { walk(-1); use("Bind lamp") },
            "bench" to { walk(-1); use("Build bench"); shot("workspace") },
            "lure" to { walk(3); use("Set heron") },
            "drill" to { drill(); shot("lock") },
            "rune" to { use("Left rune"); use("Right rune"); use("Left rune"); shot("drive") },
            "exit" to { climb("Vault jump") },
            "weave" to { walk(-1); use("Weave crown") },
            "fight" to { fight() },
            "fit" to { walk(-1,true); use("Fit seal"); shot("mill") },
            "recut" to { walk(0); use("Cut wick",30000) },
            "spin" to {
                walk(-1)
                val a=prompt("Mill 2")
                tap(a)
                val t=frame().tick
                until(2000,"mill turn") { frame().tick>=t+12 }
                shot("lumen")
            },
            "grit" to { walk(105,true); shot("tower"); use("Lift glass") },
            "wind" to { walk(-1,true); use("Wind line"); shot("line") },
            "hook" to { walk(4); prompt("Hook wall"); shot("shaft"); climb("Hook wall") },
            "reuse" to { walk(4); prompt("Hook wall"); shot("reopened"); climb("Hook wall") },
            "trail" to { trail(false) },
            "return" to { trail(true) },
            "west" to {
                val wheel=checkNotNull(args.getString("wheel")).toInt()
                val reed=checkNotNull(args.getString("reed")).toInt()
                walk(reed)
                use("Cut wick")
                val gather=args.getString("gather")?.toInt()
                if(gather!=null) {
                    walk(gather)
                    val x=area.left+area.width()*.83f
                    val y=area.top+area.height()*.65f
                    send(MotionEvent.ACTION_DOWN,x,y)
                    try {
                        send(MotionEvent.ACTION_MOVE,x,y+radius)
                        until(2500,"collect bank") { frame().moss>0 }
                    } finally { send(MotionEvent.ACTION_UP) }
                }
                walk(wheel)
                shot("approach")
                use(checkNotNull(args.getString("choice")))
                shot("flow")
                val before=frame().lumen
                tap(prompt("Mill 2"))
                until(4500,"milled fiber") { frame().lumen==before+2 }
                shot("milled")
            }
        )
        val keys=legs.keys.toList()
        val from=args.getString("from") ?: "cut"
        val to=args.getString("until") ?: if(from=="reuse") "reuse" else "hook"
        require(from in keys && to in keys && keys.indexOf(from)<=keys.indexOf(to)) { "Choose legs from $keys" }
        trace.writeText("uptime_ms\ttick\tx\ty\tleg\tevent\n")
        test.runOnMainSync {
            val at=IntArray(2)
            field.getLocationOnScreen(at)
            area.set(at[0],at[1],at[0]+field.width,at[1]+field.height)
            tray.getLocationOnScreen(at)
            area.bottom=at[1]
            radius=minOf(ControlStore(test.targetContext).read().sizeDp*field.resources.displayMetrics.density,area.width()*.14f,area.height()*.17f)
            field.setTag(R.id.vesper_prisma_proof,pose)
        }
        try {
            until(10000,"first rendered player") { pose.get()!=null }
            val continental=from in listOf("camp","homecheck","quarry","regent","wheel","grove","shaft","brace","recover","returnhome","relight","bore","bed","echo","depth","tongue","trail","return")
            val actual=frame()
            val expected=args.getString("seed")?.toLong()
            if(continental){
                check(expected!=null && actual.nativeSeed==expected && actual.profile==(args.getString("size")?.toInt()?:0)) {
                    "Wrong native profile or seed. Found ${actual.profile} ${actual.nativeSeed}"
                }
                val secondary=args.getString("slot")=="2"
                val active=test.targetContext.getSharedPreferences("vesper_worlds_v1",0).getString("active",null)
                check(active==(if(secondary)"TWO" else "ONE"))
                val filename=if(secondary)"vesperwake-world-slot-2.bin" else "vesperwake-world-slot-1.bin"
                val bytes=File(test.targetContext.filesDir,filename).readBytes()
                val b=java.nio.ByteBuffer.wrap(bytes)
                check(b.int==0x56504331 && b.getLong(24)==expected && b.get(32).toInt()==actual.profile)
                val terrain=b.getShort(6).toInt()
                args.getString("terrain")?.toInt()?.let{check(terrain==it){"Wrong terrain revision $terrain"}}
                log("native + VPC1 verified seed=$expected size=${actual.profile} terrain=$terrain envelope="+b.getShort(4))
            }else check(actual.profile<0 && (expected==null || actual.nativeSeed==expected))
            log("begin $from through $to $area radius=$radius")
            for(name in keys.subList(keys.indexOf(from),keys.indexOf(to)+1)) {
                stage=name
                log("start")
                // Lifts and alternate survey routes used to occupy the idle
                // strip. Reveal them deliberately through the same player UI.
                if(name in listOf("trail","return","depth","echo","tongue","regent") && !oldStrip)
                    profession("Trail")
                legs.getValue(name)()
                log("done")
            }
            save()
            if(from=="fenwalk") {
                // Sampling after Save keeps serialization out of the walking series.
                var snapshot=""
                test.runOnMainSync { snapshot=(field.context as MainActivity).buildEidolithDiagnosticsJson() }
                val stats=org.json.JSONObject(snapshot).getJSONObject("frame_intervals")
                    .getJSONObject("scene_transitions").getJSONObject("biome")
                log("biome crossings="+stats.getLong("crossings")+" pairs="+stats.getLong("intervals"))
                check(stats.getLong("crossings")>=5 && stats.getLong("intervals")>=5)
                check(stats.getInt("last_from")==1 && stats.getInt("last_to")==6)
                check(stats.getJSONObject("callbacks").getLong("p95_us")>0)
            }
        } catch(t:Throwable) {
            log("failed $t")
            runCatching { shot("failure") }
            val p=pose.get()
            throw IllegalStateException("Leg $stage at ${p?.x},${p?.y}, tick ${p?.tick}. $t",t)
        } finally {
            test.runOnMainSync { field.setTag(R.id.vesper_prisma_proof,null) }
        }
    }
}
