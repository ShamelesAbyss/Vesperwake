// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.Tile
import kotlin.math.*

/** Only displayed while the player explicitly uses a profession. The same
 * list drives pixels, pointer hit testing, and virtual accessibility nodes. */
internal class FieldRibbon private constructor(val items:List<Item>) {
    class Item(val id:Int,val side:Int,val label:String)
    fun side(fraction:Float)=items[(items.size*fraction).toInt().coerceIn(0,items.lastIndex)].side
    fun draw(b:LumenQuadBatch,font:LumenUiAtlas,x:Float,y:Float,w:Float,h:Float){
        val tag=LumenQuadBatch.FLAG_CRITICAL
        val unit=w/items.size
        for((i,key) in items.withIndex()) {
            val l=x+i*unit;val r=l+unit; val d=h/20f
            val tone=if(key.side==10)FieldCaption.GOLD else FieldCaption.JADE
            FieldCaption.enamel(b,l+d,y+2*d,r-d,y+h-2*d,d*.65f,tone,tag,tab=true)
            b.actionLabel(font,key.label,l+unit*.5f,y+h*.5f,unit-4*d,h,tone,tag)
        }
    }
    companion object {
        fun forPage(panel:RootsPanel?):FieldRibbon? {
            if(panel==null || !panel.open || panel.dead)return null
            val items=ArrayList<Item>(5)
            items.add(Item(40010,10,"Trail"))
            for(side in 6..9)if(panel.enabled(side)){
                val verb=panel.verb(side)
                // Currency verbs never enter a field hit box.
                if(panel.page!=3 || verb in listOf(161,162,169,170,171,174,175))
                    items.add(Item(40000+verb,side,panel.label(side)))
            }
            return FieldRibbon(items)
        }
    }
}

internal object FieldChoice {
    const val ROSE=0
    const val TRADE=13
    const val BUILD=19
    const val STASH=18
    const val FISH=30
    const val GROVE=11
    const val VAULT=31
    const val HUNT_SITE=32
    const val GARDEN=33

    // The first slot may dig out the very floor that supports this garden.
    // Resolve both the drawn prompt and the between-frame fallback here.
    fun inspection(road:WaterRoad):Int=when {
        road.firstHunt -> HUNT_SITE
        road.wild?.let { SeamGarden.present(it) && it[22] and 1==0 }==true -> GARDEN
        else -> ROSE
    }

    // The active tool, any held gesture and an explicit manual selection
    // take precedence. Merely crossing a trunk never chops it.
    fun best(road:WaterRoad?,tool:Tile,armed:Boolean,aimed:Boolean,site:Int,
             vault:Boolean=false,aimedTree:Int=0,validBuild:Boolean=false):Int {
        val p=road?.roots ?: return ROSE
        if(p.dead || road.duel || road.fighting)return ROSE
        if(vault && !p.open)return VAULT
        if(aimedTree in 6..9 && p.verb(aimedTree) in 124..125)return aimedTree
        if(p.open)return ROSE
        if(!armed && tool!=Tile.AIR && validBuild)return BUILD
        if(!armed && !aimed && site!=0)return site
        if(!armed && !aimed && tool==Tile.AIR && (6..9).any{p.verb(it) in 124..125})return GROVE
        // Inspect the offering, never start a new hunt or buy a Chime
        // on an ambiguous contextual tap. Explicit Trail keys still work.
        val context=inspection(road)
        if(context!=ROSE)return context
        if(road.actionable)return 1
        for(side in 3..5)if(road.slot(side)!=0) {
            return when(road.slot(side)) {
                81,82,85,93,94,96,97,98,99 -> ROSE
                else -> side
            }
        }
        return ROSE
    }
    fun label(road:WaterRoad?,choice:Int)=when(choice){
        TRADE->"Trade";BUILD->"Build";FISH->"Fish";STASH->"Open";GROVE->if(Sporelight.lit(road?.roots?.spore ?: 0))"Lit grove" else "Grove";VAULT->"Claim"
        HUNT_SITE->"Hunt site"
        GARDEN->"Garden"
        1->"Explore"
        in 3..5->road?.command(choice).orEmpty().substringBefore(" /").take(14)
        in 6..9->road?.roots?.label(choice).orEmpty()
        else->""
    }
    fun nearby(p:IntArray):Int {
        if(p.size!=28 || p[0]!=RootsPanel.QUERY || p[7]<=0)return 0
        // Only the RRT1 Market page sets BANK. Rust recognises the shore
        // before it checks bait or storage. Inspecting it is still useful
        // with no legal cast, especially after selling the last catch.
        if(p[27] and 256!=0)return FISH
        for(i in 3..6)if(p[i] in 169..170 || p[i] in 174..175)return FISH
        if(p[27] and 1!=0)return TRADE
        return 0
    }

    // On Trail, p itself is Grove. Its last word is a log count, not BANK.
    fun fishingHere(panel:RootsPanel) = !panel.open && !panel.dead && panel.siteHint==FISH
}
