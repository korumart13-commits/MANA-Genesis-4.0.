package com.mana.nativeworld

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

class MiniMapView(context: Context, private val world: NativeWorld) : View(context) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect=RectF()
    private val scale=context.resources.displayMetrics.density
    private val labelTypeface=android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.BOLD)
    override fun onDraw(canvas:Canvas){
        super.onDraw(canvas)
        val w=width.toFloat();val h=height.toFloat()
        rect.set(0f,0f,w,h);paint.color=0xdd071426.toInt();canvas.drawRoundRect(rect,14f*scale,14f*scale,paint)
        paint.style=Paint.Style.STROKE;paint.strokeWidth=1f*scale;paint.color=0xff54c8f5.toInt();canvas.drawRoundRect(rect,14f*scale,14f*scale,paint);paint.style=Paint.Style.FILL
        val pad=12f*scale;val cx=w/2f;val cy=h/2f
        paint.color=0x3354c8f5;paint.strokeWidth=1f*scale
        for(i in -2..2){canvas.drawLine(cx+i*22f*scale,pad,cx+i*22f*scale,h-pad,paint);canvas.drawLine(pad,cy+i*22f*scale,w-pad,cy+i*22f*scale,paint)}
        fun dot(x:Float,z:Float,color:Int,r:Float){
            val dx=(x-world.playerX)/2.5f*scale;val dy=(z-world.playerZ)/2.5f*scale
            if(kotlin.math.abs(dx)<w*.48f&&kotlin.math.abs(dy)<h*.48f){paint.color=color;canvas.drawCircle(cx+dx,cy+dy,r*scale,paint)}
        }
        val snapshot=world.renderThings()
        snapshot.take(300).forEach{t->val color=when{t.type=="build_house"->0xffffc27a.toInt();t.type.contains("tree")->0xff63c76a.toInt();t.type.startsWith("spawn_")->0xfff0d7a2.toInt();else->0xff9aa7b8.toInt()};dot(t.x,t.z,color,2.2f)}
        world.remotePlayers.values.forEach{dot(it.x,it.z,0xffffd36a.toInt(),3.4f)}
        val manaDx=(world.manaX-world.playerX)/2.5f*scale
        val manaDy=(world.manaZ-world.playerZ)/2.5f*scale
        val mapRadius=(minOf(w,h)*.43f).coerceAtLeast(8f*scale)
        val manaLength=kotlin.math.hypot(manaDx.toDouble(),manaDy.toDouble()).toFloat().coerceAtLeast(.001f)
        val markerScale=minOf(1f,mapRadius/manaLength)
        val markerX=cx+manaDx*markerScale
        val markerY=cy+manaDy*markerScale
        paint.color=0x9954c8f5.toInt();paint.strokeWidth=1.5f*scale
        canvas.drawLine(cx,cy,markerX,markerY,paint)
        paint.color=0xff54c8f5.toInt()
        canvas.drawCircle(markerX,markerY,5.2f*scale,paint)
        paint.color=0xff071426.toInt()
        canvas.drawCircle(markerX,markerY,2.4f*scale,paint)
        paint.color=0xffeaf4ff.toInt();paint.textSize=10f*scale;paint.typeface=labelTypeface
        val distance=kotlin.math.hypot((world.manaX-world.playerX).toDouble(),(world.manaZ-world.playerZ).toDouble()).toInt()
        canvas.drawText("MANA", (markerX+7f*scale).coerceAtMost(w-34f*scale), (markerY-6f*scale).coerceAtLeast(12f*scale),paint)
        paint.color=0xff54c8f5.toInt();paint.textSize=9f*scale
        canvas.drawText(if(distance>0)"MANA · ${distance} м" else "MANA рядом",10f*scale,h-9f*scale,paint)
        paint.color=0xffffffff.toInt();canvas.drawCircle(cx,cy,4.2f*scale,paint)
        paint.color=0xff071426.toInt();canvas.drawCircle(cx,cy,2.2f*scale,paint)
    }
}
