package com.mana.voice

import android.inputmethodservice.InputMethodService
import android.graphics.*
import android.view.*
import android.view.inputmethod.InputConnection

class ManaImeService : InputMethodService() {
 override fun onCreateInputView(): View = ManaKeyboardView().apply { minimumHeight = (260 * resources.displayMetrics.density).toInt(); layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (260 * resources.displayMetrics.density).toInt()) }
 inner class ManaKeyboardView : View(this@ManaImeService) {
  private val p=Paint(3); private val keys=listOf("йцукенгшщзх","фывапролджэ","ячысмитьбю")
  private val cyan=Color.rgb(84,200,245); private var shift=false
  override fun onDraw(c:Canvas) { super.onDraw(c); val w=width.toFloat(); val h=height.toFloat()
   c.drawColor(Color.rgb(7,20,38)); p.shader=LinearGradient(0f,0f,w,h,Color.rgb(7,20,38),Color.rgb(16,43,80),Shader.TileMode.CLAMP); c.drawRoundRect(8f,8f,w-8,h-8,28f,28f,p); p.shader=null
   p.color=0x1854C8F5; p.style=Paint.Style.STROKE; p.strokeWidth=5f; val cx=w/2; val cy=h*.47f; val path=Path(); path.moveTo(cx-90,cy); path.cubicTo(cx-90,cy-65,cx-15,cy-65,cx,cy); path.cubicTo(cx+15,cy+65,cx+90,cy+65,cx+90,cy); path.cubicTo(cx+90,cy-65,cx+15,cy-65,cx,cy); path.cubicTo(cx-15,cy+65,cx-90,cy+65,cx-90,cy); c.drawPath(path,p); val bolt=Path().apply { moveTo(cx+5,cy-55); lineTo(cx-22,cy+3); lineTo(cx+2,cy+3); lineTo(cx-8,cy+54); lineTo(cx+31,cy-12); lineTo(cx+8,cy-12); close() }; p.style=Paint.Style.FILL; p.color=0x3354C8F5; c.drawPath(bolt,p)
   val rowH=h/5f; drawRow(c,"1234567890",0,rowH,w,true); keys.forEachIndexed { i,s -> drawRow(c,s,i+1,rowH,w,false) }; drawRow(c,"⇧,🌐,☻,space,.,↵",4,rowH,w,false)
  }
  private fun drawRow(c:Canvas,s:String,index:Int,rh:Float,w:Float,numeric:Boolean) { val labels=if(index==4) listOf("⇧",",","🌐","☻","space",".","↵") else s.map{it.toString()}; val gap=5f; val kw=(w-gap*(labels.size+1))/labels.size; labels.forEachIndexed { i,t -> val x=gap+i*(kw+gap); val y=index*rh+5; p.color=if(numeric) 0xFF12385C.toInt() else 0xFF102B50.toInt(); p.style=Paint.Style.FILL; c.drawRoundRect(x,y,x+kw,y+rh-10,12f,12f,p); p.color=0x7754C8F5; p.style=Paint.Style.STROKE; c.drawRoundRect(x,y,x+kw,y+rh-10,12f,12f,p); p.style=Paint.Style.FILL; p.color=Color.WHITE; p.textAlign=Paint.Align.CENTER; p.textSize=if(t=="space") 13f else 20f; c.drawText(if(t=="space") "Русский · English" else t,x+kw/2,y+rh*.62f,p) } }
  override fun onTouchEvent(e:android.view.MotionEvent):Boolean { if(e.action!=MotionEvent.ACTION_UP)return true; val rh=height/5f; val row=(e.y/rh).toInt().coerceIn(0,4); val ic=currentInputConnection ?: return true
   if(row==0) { val n=(e.x/width*10).toInt().coerceIn(0,9); ic.commitText("1234567890"[n].toString(),1) }
   else if(row in 1..3) { val s=keys[row-1]; val idx=(e.x/width*s.length).toInt().coerceIn(0,s.length-1); ic.commitText(s[idx].toString(),1) }
   else { if(e.x<width*.18f) { } else if(e.x>width*.82f) ic.commitText("\n",1) else ic.commitText(" ",1) }; return true
  }
 }
}
