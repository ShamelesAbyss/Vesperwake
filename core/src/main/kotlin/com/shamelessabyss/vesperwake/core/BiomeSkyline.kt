package com.shamelessabyss.vesperwake.core

/** Distant static, authored silhouettes, normalized to viewport coordinates. */
enum class BiomeSkyline(private val far:FloatArray,private val near:FloatArray) {
    LANTERNFEN(
        floatArrayOf(.61f,.59f,.60f,.56f,.58f,.57f,.60f,.56f,.55f,.58f,.57f,.60f,.61f),
        floatArrayOf(.76f,.74f,.71f,.65f,.68f,.73f,.70f,.66f,.69f,.72f,.67f,.73f,.75f)),
    VITRIAL_STEPPE(
        floatArrayOf(.62f,.62f,.49f,.57f,.58f,.52f,.61f,.61f,.48f,.55f,.47f,.59f,.61f),
        floatArrayOf(.79f,.71f,.78f,.55f,.69f,.71f,.61f,.79f,.69f,.70f,.57f,.77f,.71f));

    fun points(layer:Int):Int=profile(layer).size
    fun y(layer:Int,index:Int):Float=profile(layer)[index]
    private fun profile(layer:Int)=when(layer) { 0->far; 1->near; else->error("invalid skyline layer") }
}
