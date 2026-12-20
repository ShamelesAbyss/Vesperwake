// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.*

/** Immutable UI projection of one Rust field page and bounded nearby columns. */
internal class RootsPanel(val page:Int,val p:IntArray,val forest:IntArray,val geology:IntArray,val river:IntArray=IntArray(0)){
    companion object {
        const val QUERY=0x52525431
        val tabs=arrayOf("Trail","Grove","Dig","Market","River")
        val species=arrayOf("Clearing", "Orbit arbor", "Mist pear", "Sail cedar", "Belfry plane", "Fork ash", "Tide mangrove", "Abyss fan", "Wickwillow", "Chime acacia", "Cistern tree", "Frost larch", "Banner poplar", "Moon fir", "Cathedral root", "Bellcap giant", "Glasswood", "Hush yew", "Archive fig", "Coalroot", "Cinder cypress")
    }
    val tabCount get()=if(river.getOrNull(9) in 1..4)5 else 4
    val open get()=page!=0
    val dead get()=p[7]==0
    fun verb(side:Int)=if(side in 6..9) p[side-3] else 0
    fun enabled(side:Int)=when(side){
        in 10 until 10+tabCount -> !dead && side-10!=page
        in 6..9 -> open && verb(side)!=0
        else -> false
    }
    fun label(side:Int)=if(side in 10 until 10+tabCount) tabs[side-10] else when(verb(side)){
        120->"Branch";121->"Bark cord";122->"Flake";123->"Make axe";124->"Chop"
        125->"Take logs";126->"Plant";127->"Hone 1W";128->"Steel 3W";129->"Stair 2W";130->"Reset edge"
        144->"Dig down";145->"Footway";146->"Cut plug";147->"Brace 1W";148->"Unbrace"
        149->"Dig free";150->"Wall 1W";151->"Lift wall";152->"Pour sand";153->"Step up";154->"Fit lamp"
        204->"Flint knife";205->"Copper pick"
        190->"Open gate";191->"Shut gate";192->"Fit Seal";193->if(p[18]>0)"Lift marl" else "Nodule"
        194->"Forge pick";195->"Set grate";196->"Lift grate";197->"Float lamp"
        198->"Dam outlet";199->"Clear dam";200->"Fix bed";201->"Drain roots";202->"Prime mill";203->"Fit inlet"
        160->"Respawn";161->"Recover";162->"Coins";163->"Sell 100C";164->"Lamp 40C";165->"Soil 10C";166->"Sell all";167->"Log 150C"
        else->""
    }
    fun extraSide(f:Float,line:Int):Int=when{
        line==2 -> 10+(f*tabCount).toInt().coerceIn(0,tabCount-1)
        line==1 && open -> 6+(f*4).toInt().coerceIn(0,3)
        else->0
    }
    private fun dir(d:Int)=when{d<0->"W "+(-d);d>0->"E "+d;else->"here"}
    private fun material(i:Int)=when(i){
        1->"Topsoil";2->"Loam";3->"Packed dirt";4->"Peat";5->"Mud";6->"Red clay"
        7->"Pale clay";8->"Silt";9->"Loose sand";10->"Sandstone";11->"Shale";12->"Limestone"
        13->"Basalt";14->"Timber brace";else->"Air"
    }
    private fun has(bit:Int)=p[10] and bit!=0
    private fun works()=when(p[9]){1->"High Leat";2->"Orchard";3->"Dry Engine";else->"Old inlet"}
    val title get()=when{
        page==4 -> works()+"   /   "+if(!has(1))dir(p[15]-p[17]) else if(p[14]>0)"Wheel "+p[14]+" rpm" else "Still"

        dead->"Buried under sand"
        page==1 && p[9]==0->"A branch, cord and edge"
        page==1 && p[17]==0->if(p[26]!=0)"Trunk   /   "+dir(p[26]) else "Seek a wooded bank"
        page==1->species.getOrNull(p[18]).orEmpty()+"  /  "+when(p[17]){
            1->"Sapling";4->"Falling";5->p[27].toString()+" logs";6->"Stump";7->"Stair";else->""+p[19]+" of "+p[20]}
        page==2 && p[14]>0->"Buried  /  Dig free!"
        page==2 && p[17]==3->"Move clear  /  "+((p[18]+59)/60)+"s"
        page==2 && p[17]==4->"Sand falling"
        page==2 ->material(p[23])+"  /  "+when(p[17]){2->"Loose roof";5->"Braced";6->"Settled";else->"Wood "+p[8]}
        p[13]>0->"Pack   /   "+p[21]+", "+p[22]
        else->"Wood "+p[8]+"   /   Lamps "+p[26]
    }
    val detail get()=when{
        page==4 && !has(1) && p[23]==0->"Flint   "+dir(p[21]-p[17])+"   /   "+p[22]+" of 2"
        page==4->"Tank "+p[13]+"   Marl "+p[19]+"   "+if(has(32))"Metered" else "Bed "+p[18]
        dead->"Pack   "+p[23]+" wood   "+p[24]+"C   "+p[25]+" tiles"
        page==1 && p[9]==0->"Gathered "+Integer.bitCount(p[23])+" of 3   /   use the bank"
        page==1->"Axe "+p[24]+"   Wood "+p[8]+"   Seeds "+p[25]
        page==2 && p[22]==2->"No gallery found nearby"
        page==2->"Shaft X "+p[21]+"   Floor "+p[22]+"   Soil "+p[24]
        else->""+p[15]+"G  "+p[16]+"S  "+p[17]+"B  "+p[18]+"C"
    }
    val status get()=when{
        page==4 && has(512)->"Rebuild the outlet floor with soil"
        page==4 && has(128)->"Remove the dam to turn the wheel"
        page==4 && !has(1) && p[23]==0->"Dig two flint. Craft a knife with one stone."
        page==4 && !has(1)->"Follow the wheel   /   "+dir(p[15]-p[17])
        page==4 && !has(2)->"Trail   /   Chime 3 stone, Regent 1 more"
        page==4 && !has(4)->"Fit the Marsh Seal into the gate"
        page==4 && !has(8)->"Release water to wet the clay"
        page==4 && !has(256)->"Watch the beds. Lift one bright marl."
        page==4 && !has(16)->"Sluice pick   /   Knife, 1 marl, 1 stone"
        page==4 && !has(32)->"Grate   /   1 earth   /   limits flow to 25"
        page==4 && !has(64)->"Lamp   /   1 marl and 1 earth, here or home"
        page==4->"Dam with 1 earth   /   Clear it to restart"
        dead->"A cave-in took your pack. Your axe is safe."
        page==1 && p[9]==0->"Choose each material, then bind the axe"
        page==1 && p[17]==5->"Take the wood. The stump will grow back."
        page==1 && p[17]==6->"Try planting nearby or take timber to Market"
        page==1->"Tap Chop near a trunk   /   W means wood"
        page==2 && p[14]>0->"Trapped   /   dig free before life runs out"
        page==2 && p[17]==3->"Sand to the east   /   stay west of the plug"
        page==2 && p[17]==2->"Brace first   /   the east passage can bury you"
        page==2 && p[17]==5->"The wooden brace is bearing the load"
        page==2->"Go to the shaft and cut a footway below sand"
        p[13]>0->"Recover "+p[23]+" wood, "+p[25]+" tiles, "+p[24]+" copper"
        p[27] and 1!=0->"Sell 1 wood for 100 copper   /   100C = 1B"
        else->"Return to the stall at "+p[19]+", "+p[20]
    }
    fun bar(b:LumenQuadBatch,font:LumenUiAtlas,x:Float,y:Float,w:Float,h:Float){
        val crit=LumenQuadBatch.FLAG_CRITICAL
        val white=0xfff9ead1.toInt()
        val green=0xff9ce8cb.toInt()
        val gold=0xffffbb68.toInt()
        val danger=dead || page==2 && (p[14]!=0 || p[17] in 3..4)
        val accent=if(danger)0xffff8865.toInt() else green
        fun line(s:String,l:Float,t:Float,width:Float,em:Float,color:Int){
            val size=min(h*em,(width-7)/font.measureWidth(s,1f).coerceAtLeast(1f))
            b.text(font,s,l+(width-font.measureWidth(s,size))/2,t,size,color,crit)
        }
        if(open){
            b.panel(x,y,x+w,y+h,0xf0201932.toInt(),accent,1f,crit)
            line(title,x,y+h*.09f,w,.37f,if(danger)accent else white)
            line(detail,x,y+h*.56f,w,.29f,accent)
        }
        for(side in (if(open)6 else 10) until 10+tabCount){
            val s=label(side)
            if(s.isEmpty())continue
            val nav=side>=10
            val active=nav && side-10==page
            val span=w/(if(nav)tabCount else 4)
            val l=x+(side-(if(nav)10 else 6))*span
            val t=y+(if(nav)2 else 1)*h
            val color=when{active->gold;nav->0xffcdc4ec.toInt();else->accent}
            b.panel(l+1,t+2,l+span-1,t+h,if(active)0xf0442b43.toInt() else 0xeb171628.toInt(),color,1f,crit)
            line(s,l,t+h*.34f,span,.31f,color)
        }
    }
}
