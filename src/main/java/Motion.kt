package io.tiny.voice

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.*
import android.widget.*

internal class ProgressCard(c:Context):LinearLayout(c){
    private val ui=Ui(c)
    private val number=ui.label("…",23).apply{typeface=Typeface.DEFAULT_BOLD;setTextColor(ui.accent);textDirection=TEXT_DIRECTION_LTR}
    private val caption=ui.label("",14).apply{gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL}
    private var fraction=0f
    private var shown=-1
    private var target=-2
    private var motion:ValueAnimator?=null
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val track=object:View(c){
        private lateinit var gradient:LinearGradient
        override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
            gradient=LinearGradient(0f,0f,w.coerceAtLeast(1).toFloat(),0f,0xff007e68.toInt(),0xff5264da.toInt(),Shader.TileMode.CLAMP)
        }
        override fun onDraw(canvas:Canvas){
            val h=height.toFloat()
            val w=width.toFloat()
            paint.shader=null;paint.color=0xffdce6ef.toInt()
            canvas.drawRoundRect(0f,0f,w,h,h/2,h/2,paint)
            paint.shader=gradient
            val busy=target<0
            val x=if(busy)w*.33f*(1+ kotlin.math.sin(android.os.SystemClock.uptimeMillis()/320.0).toFloat()) else 0f
            canvas.drawRoundRect(x,0f,if(busy)x+w*.34f else w*fraction,h,h/2,h/2,paint)
            if(busy && isShown && ValueAnimator.areAnimatorsEnabled())postInvalidateOnAnimation()
        }
    }
    init{
        orientation=VERTICAL
        background=ui.round(Color.WHITE,19)
        setPadding(c.dp(16),c.dp(10),c.dp(16),c.dp(18))
        addView(ui.row().apply{
            layoutDirection=LAYOUT_DIRECTION_RTL
            addView(caption,LayoutParams(0,-2,1f));addView(number)
        },-1,-2)
        addView(track,LayoutParams(-1,c.dp(14)).apply{topMargin=c.dp(7)})
    }
    fun update(value:Int,label:String){
        if(caption.text!=label)caption.text=label
        val next=value.coerceIn(-1,100)
        if(next==target)return
        target=next
        motion?.cancel()
        if(next<0){shown=-1;number.text="…";track.invalidate();return}
        motion=ValueAnimator.ofFloat(fraction,next/100f).apply{
            duration=240
            addUpdateListener{
                fraction=it.animatedValue as Float
                val percent=Math.round(fraction*100)
                if(percent!=shown){
                    shown=percent
                    number.text="$percent٪"
                }
                track.invalidate()
            }
            start()
        }
    }
    override fun onDetachedFromWindow(){motion?.end();super.onDetachedFromWindow()}
}
