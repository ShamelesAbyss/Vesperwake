package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.shamelessabyss.vesperwake.core.PrismaAtlas
import com.shamelessabyss.vesperwake.core.SurveyorAnimation
import com.shamelessabyss.vesperwake.core.SurveyorFlight
import com.shamelessabyss.vesperwake.core.SurveyorGear

internal class FieldArt(private var sprites:SpriteAtlas?=null) {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape=Path()
    private val heldGear=SurveyorHeldGearPainter()
    private val box=RectF()
    private var surveyorFrame=0
    private var surveyorMoving=false
    private var surveyorMining=false
    private var animationAdmitted=false
    fun bindSprites(atlas:SpriteAtlas?) { sprites=atlas }
    /** Presentation only. Simulation ticks, not wall time, make pause/replay stable. */
    fun surveyorAnimation(clockTicks:Long,moving:Boolean,airborne:Boolean,mining:Boolean=false,animate:Boolean=false,
        flight:SurveyorFlight.Pose=SurveyorFlight.Pose.NONE,landingAge:Int=0) {
        surveyorMoving=moving
        surveyorMining=mining
        animationAdmitted=animate
        surveyorFrame=SurveyorAnimation.frame(clockTicks,moving,airborne,mining,animate,flight,landingAge)
    }
    private val borders=intArrayOf(0,0xff9fc2a0.toInt(),0xff966c99.toInt(),0xff696286.toInt(),0xffa972bc.toInt(),0xff4c4561.toInt())
    private fun bits(x:Int,y:Int,s:Int):Int {
        var h=x*0x1f123bb5 xor y*0x159a55e5 xor s
        h=(h xor (h ushr 16))*0x45d9f3b
        h=(h xor (h ushr 16))*0x45d9f3b
        return h xor (h ushr 16)
    }
    private fun sample(h:Int)=((h ushr 8) and 65535)/65536f
    internal fun edgeHeight(edgeX:Int,row:Int):Float=.36f+.25f*sample(bits(edgeX,row,0x5c13))
    fun stars(c:Canvas,w:Int,h:Int,density:Float,visibility:Float) {
        for(i in 0 until 85) {
            val a=sample(bits(i,0,173)); val b=sample(bits(i,7,947)); val q=sample(bits(i,11,349))
            val cluster=i>=39
            val x=w*(if(cluster) (.36f+(a+b)*.32f) else a)
            val y=h*(if(cluster) (.065f+q*q*.31f) else b*.48f)
            val bright=i%13==0
            p.color=if(bright) 0xfff2d9f7.toInt() else if(cluster) 0x779db2de else 0x888e83bd.toInt()
            p.alpha=(p.alpha*visibility).toInt().coerceIn(0,255)
            c.drawCircle(x,y,density*(if(bright) 1.35f else .35f+q*.45f),p)
            if(bright) { c.drawLine(x-2*density,y,x+2*density,y,p); c.drawLine(x,y-density*2,x,y+density*2,p) }
        }
    }
    fun tileDetails(c:Canvas,wx:Int,wy:Int,tile:Int,x:Float,y:Float,u:Float,cap:Boolean) {
        if(tile !in 1..5) return
        sprites?.let { atlas ->
            // Compatibility path has only the existing top-cap knowledge. The chunk
            // renderer uses all four actual snapshot neighbors; do not call both.
            val mask=if(cap) 14 else 15
            atlas.terrain(c,PrismaAtlas.terrainId(tile,mask,PrismaAtlas.variant(wx,wy,tile)),x,y,x+u,y+u)
            return
        }
        if(tile==3 && u>=12f) {
            if(cap) {
                p.color=borders[tile]
                c.drawRect(x,y,x+u,y+u*.055f,p)
            }
            // Every left/right pair hashes the shared world edge, not its tile center.
            // Adjacent stone forms a continuous fault ribbon without paths or atlas textures.
            val left=edgeHeight(wx,wy)*u+y
            val right=edgeHeight(wx+1,wy)*u+y
            p.color=0x486e7d9b
            c.drawLine(x,left,x+u,right,p)
            p.color=0x76628e9e
            c.drawLine(x+u*.25f,left+(right-left)*.25f+u*.075f,
                x+u*.69f,left+(right-left)*.69f+u*.075f,p)
            return
        }
        val a=sample(bits(wx,wy,271)); val b=sample(bits(wx,wy,699)); val f=x+u*(.14f+.52f*a)
        if(cap) {
            p.color=borders[tile]
            c.drawRect(x,y,x+u,y+u*(if(tile==1) .13f else .055f),p)
            if(tile==1) {
                c.drawLine(f,y+.10f*u,f-.04f*u,y-.12f*u,p)
                c.drawLine(f,y+.10f*u,f+.13f*u,y-.06f*u,p)
            }
        }
        p.color=if(tile==2 || tile==1) 0x558e7593 else 0x426f6a94
        val fy=y+u*(.32f+.42f*b)
        c.drawLine(f,fy,f+u*.16f,fy-u*.05f,p)
        c.drawRect(x+u*.28f,y+u*(.67f-.21f*b),x+u*.34f,y+u*(.73f-.21f*b),p)
    }
    /** Visual-only player pose. Invalid or disabled phase uses the exact historic idle geometry. */
    fun surveyor(c:Canvas,x:Float,y:Float,u:Float,facingLeft:Boolean,swing:Float=0f,tuck:Float=0f,
                 gear:SurveyorGear=SurveyorGear.EMPTY) {
        sprites?.let {
            it.surveyor(c,surveyorFrame,x,y,u,facingLeft)
            if(gear!=SurveyorGear.EMPTY) {
                val checkpoint=c.save()
                try { c.translate(x,y); c.scale(if(facingLeft) -u else u,u)
                    heldGear.draw(c,gear,swing,tuck,surveyorMoving,surveyorMining,animationAdmitted) }
                finally { c.restoreToCount(checkpoint) }
            }
            return
        }
        val valid=swing >= -1f && swing <= 1f && tuck >= 0f && tuck <= 1f
        val stride=if(valid) swing else 0f
        val lift=if(valid) tuck else 0f
        val strength=kotlin.math.abs(stride)
        val leftShift=strength*(if(stride>0f) .026f else .073f)+lift*.012f
        val rightShift=strength*(if(stride<0f) .026f else .073f)+lift*.012f
        val leftLift=lift*.105f+(if(stride>0f) strength*.078f else 0f)
        val rightLift=lift*.105f+(if(stride<0f) strength*.078f else 0f)
        // Lantern can swing only inward from its original outer edge, with signed vertical sway.
        val lampIn=strength*(if(stride>0f) .036f else .013f)+lift*.015f
        val lampUp=stride*.027f+lift*.031f
        val checkpoint=c.save()
        try {
            c.translate(x,y); c.scale(if(facingLeft) -u else u,u)
            p.color=0xff1d152b.toInt()
            box.set(-.30f+leftShift,.59f-leftLift,-.04f+leftShift,.72f-leftLift)
            c.drawRoundRect(box,.028f,.028f,p)
            box.set(.06f-rightShift,.59f-rightLift,.30f-rightShift,.72f-rightLift)
            c.drawRoundRect(box,.028f,.028f,p)
            shape.rewind(); shape.moveTo(-.15f,-.36f); shape.lineTo(.16f,-.36f); shape.lineTo(.33f,.57f)
            shape.lineTo(-.02f,.50f); shape.lineTo(-.30f,.63f); shape.close()
            p.color=0xff9b719d.toInt(); c.drawPath(shape,p)
            p.color=0xffe1bdd2.toInt(); c.drawCircle(.02f,-.43f,.245f,p)
            p.color=0xff302541.toInt(); box.set(-.01f,-.56f,.29f,-.33f); c.drawRoundRect(box,.075f,.075f,p)
            p.color=0xfff9cd91.toInt(); c.drawRect(.10f,-.49f,.24f,-.445f,p)
            p.color=0xffe4bb96.toInt(); c.drawLine(-.18f,-.12f,-.43f+lampIn,.23f-lampUp,p)
            box.set(-.47f+lampIn,.15f-lampUp,-.27f+lampIn,.42f-lampUp); c.drawRoundRect(box,.048f,.048f,p)
            p.color=0xffffe5a7.toInt(); c.drawRect(-.423f+lampIn,.214f-lampUp,-.314f+lampIn,.36f-lampUp,p)
            if(gear!=SurveyorGear.EMPTY)
                heldGear.draw(c,gear,stride,lift,surveyorMoving,surveyorMining,animationAdmitted)
        } finally {
            c.restoreToCount(checkpoint)
        }
    }
}
