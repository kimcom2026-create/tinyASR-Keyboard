package io.tiny.voice

import android.content.Context
import android.content.res.Configuration
import android.graphics.*
import android.view.*
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import java.io.ByteArrayOutputStream

fun editingChecks(field:EditText){
    fun init(s:String,pos:Int=s.length):android.view.inputmethod.InputConnection{
        field.setText(s);field.setSelection(pos)
        return field.onCreateInputConnection(EditorInfo())!!
    }
    val engine=StyleEngine(field.context)
    val punctuation=Punctuation(field.context)
    for((phrase,separator) in listOf("خط بعد" to "\n","سطر بعدی" to "\n","پاراگراف بعد" to "\n\n","پاراگراف بعدی" to "\n\n")){
        val writer=Writer(init(""),false){}
        check(writer.put(punctuation.prepare("سلام $phrase"),false))
        check(writer.put(engine.format("سلام $phrase خداحافظ",1),true))
        check(field.text.toString()=="سلام"+separator+"خداحافظ"){field.text.toString()}
    }
    check(punctuation.prepare("بنویس عبارت خط بعد")=="خط بعد")
    check(punctuation.prepare("در خط بعد نوشته شده")=="در خط بعد نوشته شده")
    for(final in listOf(false,true)){
        val c=init("سلام، بعد",5)
        val w=Writer(c,final){}
        w.put("صدا",false)
        check(w.put("صدا و متن",true))
        check(w.undo())
        check(field.text.toString()=="سلام، بعد")
        check(!w.undo())
    }
    val active=Writer(init("پیش"),false){}
    active.put("دیکته",false)
    check(active.discard()&&field.text.toString()=="پیش")
    val moved=Writer(init("شروع"),false){}
    moved.put("دوم",true)
    field.setSelection(0)
    check(!moved.undo()&&field.text.toString()=="شروع دوم")
    val changed=Writer(init("قبلی"),false){}
    changed.put("سه",true)
    field.text.replace(5,7,"دو")
    field.setSelection(field.length())
    check(!changed.undo())
    for(tail in listOf("ن","👨‍👩‍👧‍👦","بِ","🚀")){
        check(backspace(init("آ"+tail)))
        check(field.text.toString()=="آ")
    }
    val selection=init("ABC")
    field.setSelection(1,2)
    check(backspace(selection)&&field.text.toString()=="AC")
}
fun preview(c:Context,dark:Boolean,stage:Stage):String{
    val cfg=Configuration(c.resources.configuration).apply{
        uiMode=(uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            (if(dark)Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
        densityDpi=320;screenWidthDp=392
    }
    val ctx=ContextThemeWrapper(c.createConfigurationContext(cfg),android.R.style.Theme_DeviceDefault_DayNight)
    val panel=Recorder(ctx)
    panel.render(stage,when(stage){
        Stage.LIVE->"در حال ضبط"
        Stage.ENDING->"در حال اصلاح متن…"
        else->"برای شروع لمس کن"
    },false)
    if(stage==Stage.LIVE){
        val pattern=floatArrayOf(.2f,.32f,.11f,.41f,.59f,.93f,.25f,.53f,.12f,.29f,.42f,.31f,.8f,.9f,.4f,.12f,.7f,.45f,.34f,.13f,.61f,.48f,.9f,.33f,.2f,.42f,.65f,.52f)
        for(i in 0..6)panel.levels(pattern.copyOfRange(i*4,i*4+4),0,3000,0)
        panel.timer.text="00:08  •"
    }
    panel.measure(View.MeasureSpec.makeMeasureSpec(ctx.dp(392),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
    panel.layout(0,0,panel.measuredWidth,panel.measuredHeight)
    val b=Bitmap.createBitmap(panel.width,panel.height,Bitmap.Config.ARGB_8888)
    panel.draw(Canvas(b))
    val stream=ByteArrayOutputStream()
    b.compress(Bitmap.CompressFormat.PNG,100,stream)
    return android.util.Base64.encodeToString(stream.toByteArray(),android.util.Base64.NO_WRAP)
}
