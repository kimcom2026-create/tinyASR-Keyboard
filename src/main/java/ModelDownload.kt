package io.tiny.voice

import android.content.Context
import android.graphics.*
import android.view.View
import java.util.concurrent.atomic.AtomicBoolean

// State lives on the main thread so returning to the catalog restores the active row.
internal object ModelTransfer {
    private var name:String?=null
    private var cancel:AtomicBoolean?=null
    private var percent=0
    private val visible=mutableSetOf<ModelDownload>()
    fun attach(view:ModelDownload){visible+=view;view.show(if(name==view.idName)percent else -1)}
    fun detach(view:ModelDownload){visible-=view}
    fun start(id:String,cancellation:AtomicBoolean){
        name=id
        cancel=cancellation
        update(0)
    }
    fun update(value:Int){
        percent=value
        visible.filter{it.idName==name}.forEach{it.show(value)}
        if(value<0){name=null;cancel=null}
    }
    fun cancellation(id:String)=if(id==name && percent<100)cancel else null
}

internal class ModelDownload(c:Context,val idName:String,private val label:String,private val size:String):View(c){
    private val ui=Ui(c)
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        textAlign=Paint.Align.CENTER
        strokeCap=Paint.Cap.ROUND
        strokeWidth=c.dp(2).toFloat()
    }
    private val arrow=requireNotNull(c.getDrawable(R.drawable.ic_export)).mutate().apply{setTint(Tone.OCEAN.ink)}
    private var percent=-1
    init{
        minimumWidth=c.dp(66)
        minimumHeight=c.dp(48)
        isFocusable=true
    }
    override fun onMeasure(w:Int,h:Int){
        setMeasuredDimension(resolveSize(minimumWidth,w),resolveSize(minimumHeight,h))
    }
    override fun onAttachedToWindow(){super.onAttachedToWindow();ModelTransfer.attach(this)}
    override fun onDetachedFromWindow(){ModelTransfer.detach(this);super.onDetachedFromWindow()}
    fun show(value:Int){
        percent=value
        contentDescription=if(value<0)"دانلود $label، $size" else "$label، $value٪"+if(value<100)"، لغو دانلود" else ""
        invalidate()
    }
    override fun onDraw(canvas:Canvas){
        val x=width/2f
        val y=height/2f
        pen.textSize=context.dp(11).toFloat()
        if(percent<0){
            val r=context.dp(9)
            val cy=y.toInt()-context.dp(7)
            arrow.setBounds(x.toInt()-r,cy-r,x.toInt()+r,cy+r)
            arrow.draw(canvas)
            pen.color=ui.muted
            pen.style=Paint.Style.FILL
            canvas.drawText(size,x,y+context.dp(15),pen)
        }else{
            val r=context.dp(19).toFloat()
            pen.style=Paint.Style.STROKE
            pen.color=0xffdee7ee.toInt()
            canvas.drawCircle(x,y,r,pen)
            pen.color=ui.accent
            canvas.drawArc(x-r,y-r,x+r,y+r,-90f,percent*3.6f,false,pen)
            pen.style=Paint.Style.FILL
            canvas.drawText("$percent%",x,y-(pen.ascent()+pen.descent())/2,pen)
        }
    }
}
