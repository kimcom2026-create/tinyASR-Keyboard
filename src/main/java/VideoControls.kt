package io.tiny.voice

import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.RippleDrawable
import android.view.*
import android.widget.*

internal enum class Tone(val ink:Int,val fill:Int){
    OCEAN(0xff224d96.toInt(),0xffe0ebff.toInt()),
    MAIN(Color.WHITE,0xff006b59.toInt()),
    IRIS(0xff5042ac.toInt(),0xffebe7ff.toInt()),
    STOP(0xffad1d39.toInt(),0xffffe5eb.toInt()),
    MINT(0xff006b59.toInt(),0xffe1f5ee.toInt()),
    SLATE(0xff42546a.toInt(),0xffedf2fa.toInt()),
    GOLD(0xff854300.toInt(),0xffffedd1.toInt())
}

internal fun ImageView.symbol(res:Int,label:String){
    setImageResource(res)
    contentDescription=label
    tooltipText=label
}

internal fun Screen.icon(res:Int,label:String,tone:Tone=Tone.OCEAN,action:()->Unit)=ui.icon(res,label,tone,action)
internal fun Ui.icon(res:Int,label:String,tone:Tone=Tone.OCEAN,action:()->Unit)=ImageButton(c).apply{
    symbol(res,label)
    setColorFilter(if(tone==Tone.MAIN)tone.fill else tone.ink)
    minimumHeight=context.dp(48)
    minimumWidth=context.dp(48)
    scaleType=ImageView.ScaleType.CENTER
    background=android.util.TypedValue().let{v->
        c.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless,v,true)
        if(v.resourceId!=0)c.getDrawable(v.resourceId) else null
    }
    scaleType=ImageView.ScaleType.FIT_CENTER
    setPadding(c.dp(14),c.dp(14),c.dp(14),c.dp(14))
    layoutParams=LinearLayout.LayoutParams(c.dp(48),c.dp(48))
    setOnClickListener{action()}
}

internal fun Screen.strip(vararg buttons:View)=ui.row().apply{
    buttons.forEach{
        addView(it,LinearLayout.LayoutParams(host.dp(48),host.dp(48)).apply{
            marginStart=host.dp(2);marginEnd=host.dp(2)
        })
    }
}

internal fun Screen.commands(title:String,choices:List<Pair<Int,String>>,pick:(Int)->Unit){
    val panel=ui.row(true).apply{
        layoutDirection=View.LAYOUT_DIRECTION_RTL
        setPadding(0,host.dp(10),0,host.dp(18))
    }
    val popup=AlertDialog.Builder(host).heading(title).setNegativeButton("بازگشت",null).setView(ScrollView(host).apply{addView(panel)}).create()
    val columns=if(host.resources.configuration.screenWidthDp<350)3 else 4
    choices.withIndex().chunked(columns).forEach{group->
        val buttons=group.map{(index,pair)->
            val (res,name)=pair
            icon(res,name,if(destructive(name))Tone.STOP else if(index%2==0)Tone.OCEAN else Tone.IRIS){
                popup.dismiss()
                pick(index)
            }
        }
        panel.addView(strip(*buttons.toTypedArray()),LinearLayout.LayoutParams(-1,-2).apply{topMargin=host.dp(9)})
    }
    popup.show()
    popup.polish()
}

internal fun AlertDialog.actionIcon(button:Int,res:Int){
    val b=getButton(button)?:return
    if(b.text.isNullOrBlank())return
    val name=b.text.toString()
    b.contentDescription=name
    b.tooltipText=name
    b.text=""
    val d=context.getDrawable(res)?.mutate()?:return
    d.setTint(b.currentTextColor)
    b.minWidth=context.dp(48)
    b.minimumWidth=context.dp(48)
    b.minHeight=context.dp(48)
    b.layoutParams=b.layoutParams.apply{width=context.dp(48);height=context.dp(48)}
    b.setPadding(context.dp(14),0,context.dp(14),0)
    d.setBounds(0,0,context.dp(20),context.dp(20))
    b.setCompoundDrawables(d,null,null,null)
}
