package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.MineResult
import com.shamelessabyss.vesperwake.core.OreVisibility
import com.shamelessabyss.vesperwake.core.PrismaVisibilityMask
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.Tile

/** Quotes only. Rust rechecks the costs and tool tier on the game lane. */
internal enum class MineralTool(val recipe:Int,val title:String,val cost:Int,val stone:Int,
                                val ingredient:String,val unlock:String) {
    KNIFE(2,"Flint Knife",2,1,"Flint","Cuts copper deposits"),
    PICK(3,"Copper Pick",3,2,"Copper","Cuts copper and iron deposits");

    fun missing(stock:MineralStock):String {
        val short=cost-if(this==KNIFE)stock.flint else stock.copper
        val rock=stone-stock.stone
        val extra=if(rock>0)"$rock stone" else ""
        return when {
            short<=0 -> extra
            rock<=0 -> "$short ${ingredient.lowercase()}"
            else -> "$short ${ingredient.lowercase()} + $extra"
        }
    }
}

internal class MineralStock private constructor(val tier:Int,val flint:Int,val copper:Int,val iron:Int,val stone:Int) {
    val tool get()=if(tier==0)"Hands" else MineralTool.entries[tier-1].title
    fun owned(tool:MineralTool)=tier>tool.ordinal
    companion object {
        fun read(words:IntArray?,stone:Int):MineralStock? {
            if(words==null || words.size!=4 || words[0] !in 0..2 || stone !in 0..Sandbox.MAX_EDITS) return null
            for(i in 1..3) if(words[i] !in 0..Sandbox.MAX_EDITS) return null
            return MineralStock(words[0],words[1],words[2],words[3],stone)
        }
    }
}

/** Only the first plane of worldSampleViewport contains a CosmoMatter host.
 * Its upper five bits are NOT the mineral reward. Never forecast a hidden vein. */
internal object MineFace {
    private val hosts=arrayOf(null,null,null,"Soil",null,"Ice","Reef","Sand","Aetherstone","Obsidian",
        null,"Topsoil","Loam","Wet clay","Silt","Gravel","Peat","Chalk","Shale","Basalt","Crystal host",
        "Shell band","Timber","Charred wood",null,null,null,null,"Crust","Ash","Resin",null)
    private fun labels(yield:String)=Array(hosts.size){i->hosts[i]?.let { "$it  /  Yields $yield" } ?: "$yield  /  Hold Use"}
    private val earth=labels("Earth")
    private val moss=labels("Moss")
    private val stone=labels("Stone")

    // LightField propagates through air, never through solid rock.
    fun exposed(cells:IntArray,cols:Int,index:Int,light:PrismaVisibilityMask?):Boolean {
        if(cols<=0 || index !in cells.indices || light==null || light.size!=cells.size)return false
        fun air(i:Int)=cells[i]==Tile.AIR.ordinal && light.isLit(i)
        return (index>=cols && air(index-cols)) || (index<cells.size-cols && air(index+cols)) ||
            (index%cols>0 && air(index-1)) || (index%cols<cols-1 && index<cells.lastIndex && air(index+1))
    }

    fun caption(tile:Tile,packed:Int,lit:Boolean,appearance:Byte,x:Int,y:Int,river:IntArray?):String? {
        if(tile==Tile.LUMEN) return when(appearance) {
            OreVisibility.INSTALLED -> "Placed Lumen  /  Hold to recover"
            OreVisibility.NATURAL -> "Lumen  /  Hold Use"
            else -> null
        }
        if(!lit)return null
        val host=if(packed in 0..255 && (packed and 7)==tile.ordinal)packed ushr 3 else 0
        return when(tile) {
            Tile.MOSS -> moss[host]
            Tile.EARTH -> earth[host]
            Tile.STONE -> {
                // RRT1 exposes exactly two starter flakes, individually, when uncovered.
                if(river!=null && river.size==28 && river[0]==RootsPanel.QUERY &&
                    river[9] in 1..4 && x==river[21]) {
                    val row=y.toLong()-river[16]
                    if(row in 0L..1L && (river[10] and (1 shl (21+row.toInt())))!=0)
                        return "Flint + Stone  /  Hold Use"
                }
                stone[host]
            }
            else -> null
        }
    }
}

/** An ore name requires a verified inventory delta. The guide records the
 * Workshop step at the time of the attempt, never authority to craft. */
internal enum class MinedOre(val title:String) { FLINT("Flint"), COPPER("Copper"), IRON("Iron") }
internal data class SeamGuide(val tool:MineralTool,val x:Int,val y:Int,val ready:Boolean)

/** A confirmed event survives lifting the finger, never a control or mode change. */
internal class SeamNote(val visual:String,val spoken:String,val result:MineResult,
                        val x:Int,val y:Int,private val tick:Long,private val generation:Long,private val mode:Long,
                        val ore:MinedOre?=null,val guide:SeamGuide?=null,
                        val amount:Int=1) {
    fun pairedAge(now:Long,controls:Long,revision:Long):Int =
        if(amount==2 && result==MineResult.MINED && (ore==MinedOre.FLINT || ore==MinedOre.IRON) &&
            current(now,controls,revision) && now-tick<30)(now-tick).toInt() else -1
    fun current(now:Long,controls:Long,revision:Long)=generation==controls && mode==revision &&
        now>=tick && now-tick in 0L until 96L
    fun reuse(tx:Int,ty:Int,reason:MineResult,now:Long,controls:Long,revision:Long)=
        result==reason && x==tx && y==ty && current(now,controls,revision) && now-tick<24
}

/** Single worker. Read stock only around a possible final ore or seal hit, or on refusal.
 * Never poll native stock in the HUD or estimate deposits from depth, seed or colour. */
internal class MineralFeedback(private val read:(IntArray)->Boolean) {
    companion object {
        const val VEIN_LIMIT_HINT = "World ore limit / Mine plain stone"
    }
    private val before=IntArray(4)
    private val after=IntArray(4)
    var note:SeamNote?=null
        private set

    fun clear(){ note=null }
    fun expire(now:Long,controls:Long,mode:Long) {
        if(note?.current(now,controls,mode)==false) clear()
    }

    fun work(world:Sandbox,tile:Tile,x:Int,y:Int,generation:Long,mode:Long,pan:Boolean=false):MineResult {
        val stone=world.count(Tile.STONE)
        val wash=pan && tile==Tile.EARTH
        val snapshot=(tile==Tile.STONE || wash) && world.miningProgress>=world.requiredMiningTicks(tile)-1 && read(before)
        val moss=if(snapshot)world.count(Tile.MOSS) else 0
        val lumen=if(snapshot)world.count(Tile.LUMEN) else 0
        val result=world.workMine(x,y)
        val time=world.clockTicks
        if (result == MineResult.VEIN_LIMIT) {
            if (note?.reuse(x,y,result,time,generation,mode) != true) {
                note = SeamNote(VEIN_LIMIT_HINT,
                    "This world has reached its ore limit. You can still mine plain stone and build.",
                    result,x,y,time,generation,mode)
            }
            return result
        }
        val reason=tile==Tile.STONE && (result==MineResult.INSUFFICIENT_TOOL ||
            (result==MineResult.STOCK_LIMIT && stone<Sandbox.MAX_EDITS))
        if(reason && note?.reuse(x,y,result,time,generation,mode)==true) return result
        when {
            reason || (result==MineResult.MINED && snapshot) -> {
                val stock=if(read(after))MineralStock.read(after,world.count(Tile.STONE)) else null
                note=when {
                    stock==null -> null
                    reason -> refusal(stock,result,x,y,time,generation,mode)
                    wash -> {
                        val prior=MineralStock.read(before,stone)
                        if(prior!=null && stock.flint-prior.flint==2 && stock.tier==prior.tier &&
                            stock.stone==stone && stock.copper==prior.copper && stock.iron==prior.iron)
                            SeamNote("Siltbell · Flint +2",
                                "The first wash carried two flint. You have ${stock.flint}.",
                                result,x,y,time,generation,mode,MinedOre.FLINT,amount=2)
                        else null
                    }
                    else -> reward(before,stock,stone,x,y,time,generation,mode,world.count(Tile.MOSS)==moss+1,
                        world.count(Tile.LUMEN)==lumen+1)
                }
            }
            result==MineResult.MINED || result==MineResult.EDIT_LIMIT || result==MineResult.STOCK_LIMIT ||
                result==MineResult.REJECTED || note?.result!=MineResult.MINED -> clear()
        }
        return result
    }

    private fun reward(prior:IntArray,stock:MineralStock,was:Int,x:Int,y:Int,time:Long,generation:Long,mode:Long,reef:Boolean,whale:Boolean):SeamNote? {
        val old=MineralStock.read(prior,was) ?: return null
        if(old.tier!=stock.tier || was+1!=stock.stone)return null
        val f=stock.flint-old.flint
        val c=stock.copper-old.copper
        val i=stock.iron-old.iron
        // The first ringing seam spends one stone host for two iron.
        // Read both native stocks rather than trusting an earlier lamp preview.
        if(i==2 && stock.tier==2 && f==0 && c==0 && !reef && !whale)
            return SeamNote("Iron +2 · Stone +1 / ${stock.iron} iron held",
                "The ringing seam yielded two iron and one stone. Carrying ${stock.iron} iron.",
                MineResult.MINED,x,y,time,generation,mode,MinedOre.IRON,amount=2)
        if(f<0 || c<0 || i<0 || f+c+i!=1)return null
        val ore=when { f==1 -> MinedOre.FLINT; c==1 -> MinedOre.COPPER; else -> MinedOre.IRON }
        val name=ore.title
        val count=when { f==1 -> stock.flint; c==1 -> stock.copper; else -> stock.iron }
        val next=when {
            f==1 && stock.tier==0 -> MineralTool.KNIFE
            c==1 && stock.tier<2 -> MineralTool.PICK
            else -> null
        }
        val ready=next!=null && next.missing(stock).isEmpty()
        val tail=if(ready)"${next?.title} ready" else "$count ${name.lowercase()} held"
        // A final stone can complete a recipe even if this seam gave a
        // different mineral. Never repeat readiness on every later strike.
        val newlyReady=MineralTool.entries.lastOrNull {
            !stock.owned(it) && it.missing(stock).isEmpty() && it.missing(old).isNotEmpty()
        }
        val label=when {
            whale -> "$name +1 · Stone +1 · Lumen +1"
            reef -> "$name +1 · Stone +1 · Moss +1"
            else -> "$name +1 · Stone +1 / $tail"
        }
        return SeamNote(label,
            "Mined one $name and one Stone. Carrying $count $name."+
                (if(whale)" The Whalefall yielded one Lumen." else if(reef)" The Glassreef yielded one moss." else "")+
                if(ready)" Craft the ${next?.title} in Workshop." else "",MineResult.MINED,x,y,time,generation,mode,
            ore,newlyReady?.let { SeamGuide(it,x,y,true) })
    }

    private fun refusal(stock:MineralStock,result:MineResult,x:Int,y:Int,time:Long,generation:Long,mode:Long):SeamNote? {
        if(result==MineResult.STOCK_LIMIT) {
            val cap=Sandbox.MAX_EDITS
            val name=when {
                stock.flint==cap && stock.copper<cap && stock.iron<cap -> "Flint"
                stock.flint<cap && stock.copper==cap && stock.iron<cap -> "Copper"
                stock.flint<cap && stock.copper<cap && stock.iron==cap -> "Iron"
                else -> "Mineral"
            }
            return SeamNote("$name stack full / Free space","$name stack full. Free space before mining.",
                result,x,y,time,generation,mode)
        }
        // Both copper and iron reject tier zero. Only tier one resolves the ambiguity.
        if(stock.tier>1)return null
        val tool=if(stock.tier==1 || MineralTool.PICK.missing(stock).isEmpty())MineralTool.PICK else MineralTool.KNIFE
        val face=if(stock.tier==1)"Iron" else "Metal"
        val missing=tool.missing(stock)
        val cue=if(missing.isEmpty())"Workshop · ${tool.title}" else "${tool.title} / Need $missing"
        return SeamNote("$face / $cue","$face seam. ${stock.tool} cannot cut it. Next tool in Workshop is the ${tool.title}. "+
            if(missing.isEmpty())"Ready to craft." else "Missing $missing.",result,x,y,time,generation,mode,
            guide=SeamGuide(tool,x,y,missing.isEmpty()))
    }
}
