package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.widget.ScrollView

/** Anchor the moon in the open part of the safe pane. A static scene also respects reduced motion. */
internal class MoonriseMenu @JvmOverloads constructor(
    context:Context,
    private val scene:Bitmap? = BitmapFactory.decodeResource(context.resources,R.drawable.lanternfen_moonrise)
):ScrollView(context) {
    private val density=resources.displayMetrics.density
    // A failed resource decode must never block access to the player's saves.
    private val sky=Paint(Paint.ANTI_ALIAS_FLAG)
    private val moon=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0xffffd69d.toInt() }
    private val dest=RectF()
    private val shade=Paint()
    private val pixels=Paint(Paint.FILTER_BITMAP_FLAG)

    init {
        isFillViewport=true
        setWillNotDraw(false)
        clipToPadding=true
        isVerticalScrollBarEnabled=true
    }
    override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int) {
        val w=MeasureSpec.getSize(widthMeasureSpec)
        val h=MeasureSpec.getSize(heightMeasureSpec)
        val wide=w>=h*.88f && w>=620*density
        val column=if(wide) (w*.49f).toInt() else w
        val inset=((column-minOf(column,(414*density).toInt()))/2)
        if (paddingLeft!=inset || paddingRight!=w-column+inset) setPadding(inset,0,w-column+inset,0)
        super.onMeasure(widthMeasureSpec,heightMeasureSpec)
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        super.onSizeChanged(w,h,oldw,oldh)
        if(w<=0 || h<=0) return
        if (scene != null) {
            val scale=maxOf(w.toFloat()/scene.width,h.toFloat()/scene.height)
            val left=(w-scene.width*scale)*.78f
            val top=(h-scene.height*scale)*.30f
            dest.set(left,top,left+scene.width*scale,top+scene.height*scale)
        } else {
            sky.shader=RadialGradient(w*.78f,h*.30f,maxOf(w,h)*.7f,
                intArrayOf(0xffce7768.toInt(),0xff593663.toInt(),0xff100f27.toInt()),
                floatArrayOf(0f,.34f,1f),Shader.TileMode.CLAMP)
        }
        shade.shader=if(w>=h*.88f && w>=620*density)
            LinearGradient(0f,0f,w*.65f,0f,0xe4080a20.toInt(),0x00080a20,Shader.TileMode.CLAMP)
        else LinearGradient(0f,0f,0f,h.toFloat(),intArrayOf(0x10060915,0xb3080a20.toInt(),0xec080a20.toInt()),floatArrayOf(0f,.4f,1f),Shader.TileMode.CLAMP)
    }
    override fun draw(canvas:Canvas) {
        val save=canvas.save()
        canvas.translate(0f,scrollY.toFloat())
        if (scene != null) {
            canvas.drawBitmap(scene,null,dest,pixels)
        } else {
            canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),sky)
            val radius=minOf(width,height)*.095f
            canvas.drawCircle(width*.78f,height*.30f,radius,moon)
            canvas.drawCircle(width*.78f-radius*.18f,height*.30f-radius*.18f,radius*.91f,sky)
        }
        canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),shade)
        canvas.restoreToCount(save)
        super.draw(canvas)
    }
}

/** Enamel badges are decorative. The native buttons carry the names. */
internal class MenuSeal(private val kind:Int):Drawable() {
    private val p=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color=FieldworkSkin.amber; style=Paint.Style.STROKE; strokeWidth=1.6f
        strokeJoin=Paint.Join.ROUND; strokeCap=Paint.Cap.ROUND
    }
    private val enamel=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=FieldworkSkin.seaGlass }
    private val path=Path()
    override fun draw(c:Canvas) {
        val save=c.save()
        c.translate(bounds.left.toFloat(),bounds.top.toFloat())
        c.scale(bounds.width()/24f,bounds.height()/24f)
        path.rewind()
        when(kind) {
            0 -> {
                c.drawCircle(12f,12f,9f,p)
                c.drawCircle(12f,12f,3f,enamel)
                path.moveTo(17f,6f); path.lineTo(14f,14f); path.lineTo(7f,18f); path.lineTo(10f,10f); path.close()
            }
            1 -> {
                path.moveTo(2f,6f); path.lineTo(8f,3f); path.lineTo(16f,6f); path.lineTo(22f,3f)
                path.lineTo(22f,18f); path.lineTo(16f,21f); path.lineTo(8f,18f); path.lineTo(2f,21f); path.close()
                c.drawLine(8f,3f,8f,18f,p); c.drawLine(16f,6f,16f,21f,p)
                c.drawCircle(5f,15f,1.6f,enamel)
                c.drawCircle(12f,12f,1.6f,enamel)
                c.drawCircle(19f,8f,1.6f,enamel)
            }
            3 -> {
                // Crested Surveyor helm.
                c.drawRect(6f,5f,14f,7f,enamel)
                c.drawRect(9f,3f,16f,5f,enamel)
                c.drawRect(15f,4f,19f,6f,enamel)
                c.drawRect(18f,5f,21f,8f,enamel)
                path.moveTo(4f,19f); path.lineTo(4f,12f); path.lineTo(7f,8f)
                path.lineTo(16f,8f); path.lineTo(19f,12f); path.lineTo(10f,12f)
                path.lineTo(10f,15f); path.lineTo(18f,15f); path.lineTo(18f,20f)
                path.lineTo(9f,20f); path.lineTo(9f,17f); path.lineTo(4f,19f)
            }
            4 -> {
                // A route out of the mountains, marked by the evening star.
                path.moveTo(2f,19f); path.lineTo(8f,7f); path.lineTo(15f,19f); path.close()
                path.moveTo(12f,14f); path.lineTo(16f,10f); path.lineTo(22f,19f); path.lineTo(15f,19f)
                c.drawRect(15f,1f,17f,8f,enamel)
                c.drawRect(12.5f,3.5f,19.5f,5.5f,enamel)
            }
            else -> {
                c.drawCircle(12f,12f,5f,p)
                c.drawCircle(12f,12f,2.2f,enamel)
                repeat(8) { c.drawLine(12f,2f,12f,4f,p); c.rotate(45f,12f,12f) }
            }
        }
        c.drawPath(path,p)
        c.restoreToCount(save)
    }
    override fun setAlpha(alpha:Int) { p.alpha=alpha; enamel.alpha=alpha }
    override fun setColorFilter(filter:ColorFilter?) { p.colorFilter=filter; enamel.colorFilter=filter }
    @Deprecated("Drawable opacity") override fun getOpacity()=PixelFormat.TRANSLUCENT
}
