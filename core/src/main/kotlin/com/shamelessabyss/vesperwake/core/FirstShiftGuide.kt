package com.shamelessabyss.vesperwake.core

/** Optional field objective, observed now; never stores progress or operates the controls. */
object FirstShiftGuide {
    enum class Step { SELECT_MINE, GATHER_EARTH, PRESS_STONE, GATHER_MOSS, CRAFT_MOSSBOUND_PICK,
                      FIND_NATURAL_LUMEN, SELECT_LUMEN, PLACE_LUMEN, COMPLETE }
    enum class Destination { WORKSHOP, FIELD_PACK, SURVEY, NONE }
    data class Objective(val step:Step,val title:String,val actionHint:String) {
        val destination:Destination get()=when(step) {
            Step.PRESS_STONE,Step.CRAFT_MOSSBOUND_PICK -> Destination.WORKSHOP
            Step.SELECT_MINE,Step.SELECT_LUMEN -> Destination.FIELD_PACK
            Step.COMPLETE -> Destination.SURVEY
            Step.GATHER_EARTH,Step.GATHER_MOSS,Step.FIND_NATURAL_LUMEN,Step.PLACE_LUMEN -> Destination.NONE
        }
    }
    private val selectMine=Objective(Step.SELECT_MINE,"Select Mine","Open Field Pack, tap Equip from pack, select the Mine row, then tap Equip.")
    private val earth=Objective(Step.GATHER_EARTH,"Gather Earth","Aim at exposed Earth and hold Use. If Moss covers the soil, clear one surface tile first. Press Stone needs two Earth.")
    private val stone=Objective(Step.PRESS_STONE,"Press Stone","Open the Workshop, then choose Press Stone to turn two Earth into one Stone.")
    private val moss=Objective(Step.GATHER_MOSS,"Gather Moss","Aim at surface Moss and hold Use. The Mossbound pick uses one Moss and two Stone.")
    private val pick=Objective(Step.CRAFT_MOSSBOUND_PICK,"Craft the Mossbound pick","Open the Workshop and choose Mossbound pick. It is used automatically in Mine mode.")
    private val find=Objective(Step.FIND_NATURAL_LUMEN,"Look for natural Lumen","Explore exposed cave faces for Lumen. Keep a way back; this guide has not found a deposit or route.")
    private val selectLumen=Objective(Step.SELECT_LUMEN,"Select Lumen","Tap Lumen in the hotbar, or open Equip from pack, select Lumen, and tap Equip.")
    private val place=Objective(Step.PLACE_LUMEN,"Place a Lumen light","Aim at an empty tile away from your body. Four corners mark a placement that is ready now; an X means blocked. When the corners show, tap Use once.")
    private val complete=Objective(Step.COMPLETE,"A light to come back to","You have an installed Lumen light. Check the Survey for nearby light hints.")

    /** Call on the storage/simulation lane, or use the immutable snapshot overload. */
    fun read(world:Sandbox,mode:Tile):Objective =
        read(BackpackCatalog.read(world),mode,world.currentSurveyStep()==SurveyStep.DONE)
    fun read(catalog:BackpackCatalog.Snapshot,mode:Tile,hasInstalledLumen:Boolean):Objective {
        if(hasInstalledLumen) return complete
        fun has(t:Tile,n:Int)= (catalog.material(t)?.count?:0)>=n
        fun observedReady(plan:BackpackCatalog.Plan)=
            catalog.formula(plan.key)?.status==BackpackCatalog.Status.READY
        if(has(Tile.LUMEN,1)) return if(mode==Tile.LUMEN) place else selectLumen
        if(catalog.equippedPick==BackpackCatalog.Tool.MOSSBOUND_PICK) return if(mode==Tile.AIR) find else selectMine
        if(observedReady(BackpackCatalog.Plan.MOSSBOUND_PICK)) return pick
        if(has(Tile.STONE,2)) return if(mode==Tile.AIR) moss else selectMine
        if(observedReady(BackpackCatalog.Plan.PRESS_STONE)) return stone
        return if(mode==Tile.AIR) earth else selectMine
    }
}
