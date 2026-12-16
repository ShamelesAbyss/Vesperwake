package com.shamelessabyss.vesperwake.core

/** Artist-authored closed silhouettes in a normalized unit square. No game behavior. */
enum class HotbarGlyph(val label:String,val fill:Int,private val xy:FloatArray) {
    EARTH("Earth",0xffbe8b75.toInt(),floatArrayOf(.14f,.33f,.32f,.22f,.61f,.26f,.85f,.42f,.79f,.69f,.55f,.81f,.21f,.71f)),
    MOSS("Moss",0xffa6dba9.toInt(),floatArrayOf(.25f,.77f,.17f,.57f,.22f,.36f,.42f,.34f,.52f,.16f,.69f,.31f,.83f,.31f,.81f,.55f,.59f,.67f,.53f,.84f)),
    STONE("Stone",0xffcac8df.toInt(),floatArrayOf(.11f,.55f,.28f,.25f,.67f,.18f,.86f,.47f,.73f,.77f,.36f,.82f)),
    LUMEN("Lumen",0xffefaafa.toInt(),floatArrayOf(.49f,.08f,.77f,.44f,.66f,.70f,.48f,.92f,.28f,.71f,.24f,.42f)),
    PICK("Mossbound pick",0xffe9c99e.toInt(),floatArrayOf(.12f,.29f,.35f,.13f,.65f,.15f,.88f,.39f,.76f,.49f,.57f,.31f,.48f,.30f,.51f,.39f,.70f,.78f,.56f,.88f,.39f,.47f,.31f,.34f,.21f,.42f));
    val vertexCount get()=xy.size/2
    fun x(vertex:Int)=xy[2*vertex]
    fun y(vertex:Int)=xy[2*vertex+1]
}
