package io.tiny.voice

import android.animation.*
import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.text.TextUtils
import android.view.*
import android.widget.*
import android.content.res.Configuration
import kotlin.math.*
import java.util.Locale

enum class Stage { READY, STARTING, LIVE, ENDING, LOCKED }

// Amplitude only. The visualization never holds PCM outside the capture worker.
fun envelope(samples:ShortArray, n:Int):FloatArray = FloatArray(4){i->
    val a=i*n/4
    val b=(i+1)*n/4
    var energy=0.0
    for(j in a until b) energy+=samples[j].toDouble()*samples[j]
    val db=10*log10(1e-10 + energy/max(1,b-a)/1073741824.0)
    ((db+56)/40).toFloat().coerceIn(0f,1f)
}

class Palette(val ui:Ui){
    val bg=ui.bg
    val rail=ui.panel
    val accent=ui.accent
    val live=0xff006291.toInt()
    val on=Color.WHITE
    val fg=ui.ink
}

class VoiceMeter(c:Context,val colors:Palette):View(c){
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG)
    private val history=FloatArray(48)
    private var lastTime=0L
    private var quiet=0f
    private var state=Stage.READY
    private var halo=0f
    private val unit=resources.displayMetrics.density
    private val microphone=Path().apply{
        moveTo(-12f,0f);cubicTo(-12f,16f,12f,16f,12f,0f)
        moveTo(0f,12f);lineTo(0f,17f)
        moveTo(-5f,17f);lineTo(5f,17f)
    }
    fun stage(s:Stage){
        state=s;history.fill(0f);quiet=0f;halo=0f;invalidate()
    }
    fun update(levels:FloatArray,remaining:Float){
        if(state!=Stage.LIVE)return
        history.copyInto(history,levels.size,0,history.size-levels.size)
        for(i in levels.indices)history[i]=levels[levels.lastIndex-i]
        quiet=remaining;lastTime=SystemClock.uptimeMillis()
        halo=levels.maxOrNull()?:0f
        invalidate()
    }
    override fun onDraw(canvas:Canvas){
        val live=state==Stage.LIVE
        val busy=state==Stage.STARTING||state==Stage.ENDING
        val color=if(live)colors.live else colors.accent
        val now=SystemClock.uptimeMillis()
        val animate=ValueAnimator.areAnimatorsEnabled()
        val phase=if(animate)((now-lastTime)/128f).coerceIn(0f,1f) else 1f
        canvas.translate(width/2f,height/2f)
        val scale=min(unit,height/120f)
        canvas.scale(scale,scale)
        val space=width/(2*scale)-66f
        val count=(space/5.6f).roundToInt().coerceIn(1,38)
        pen.strokeCap=Paint.Cap.ROUND
        pen.style=Paint.Style.FILL
        for(side in -1..1 step 2)for(i in 0 until count){
            val pos=i.toFloat()/count
            val x=(65f+i*space/count)*side
            val index=i+if(side>0)0 else 2
            val level=history[index]*(phase)+history[index+4]*(1-phase)
            val h=1.6f+level*32f*(1f-pos.pow(1.7f))
            pen.color=if(live&&pos<.54f)colors.live else colors.accent
            pen.alpha=(225-161*pos).toInt()
            canvas.drawRoundRect(x-1.6f,-h,x+1.6f,h,1.6f,1.6f,pen)
        }
        pen.color=color;pen.alpha=16
        canvas.drawCircle(0f,0f,55f+halo*4,pen)
        pen.alpha=34;canvas.drawCircle(0f,0f,51f,pen)
        pen.style=Paint.Style.STROKE;pen.strokeWidth=1.4f
        pen.alpha=if(quiet>0||busy)55 else 158
        canvas.drawCircle(0f,0f,46f,pen)
        if(quiet>0||busy){
            pen.alpha=255;pen.strokeWidth=2.6f
            val start=if(busy&&animate)(now%1000L)*.36f else -90f
            canvas.drawArc(-46f,-46f,46f,46f,start,if(busy)100f else 360*quiet,false,pen)
        }
        pen.style=Paint.Style.FILL;pen.color=color
        canvas.drawCircle(0f,0f,40f,pen)
        pen.color=colors.on
        when{
            busy->for(j in -1..1){
                pen.alpha=if(animate)(155+95*sin((now%900)*2*PI/900-j*1.1)).toInt() else 200
                canvas.drawCircle(j*12f,0f,3.2f,pen)
            }
            live->canvas.drawRoundRect(-11f,-11f,11f,11f,5.5f,5.5f,pen)
            else->{
                canvas.drawRoundRect(-6.5f,-17f,6.5f,7f,6.5f,6.5f,pen)
                pen.style=Paint.Style.STROKE;pen.strokeWidth=2.8f
                canvas.drawPath(microphone,pen)
            }
        }
        if(animate&&isShown&&(busy||live&&phase<1f))postInvalidateOnAnimation()
    }
}

class Recorder(c:Context):LinearLayout(c){
    private val u=Ui(c)
    val mathButton=u.label("ƒx",17).apply{background=u.round(u.tint);isFocusable=true;contentDescription="فرمول‌نویسی"}
    val mathHost=u.row(true).apply{visibility=GONE}
    val styleButton=ImageView(c).apply{setImageResource(R.drawable.spark);scaleType=ImageView.ScaleType.CENTER;background=u.round(0xffeeeaff.toInt());isFocusable=true}
    private val p=Palette(u)
    private val meter=VoiceMeter(c,p)
    val mathHistory=u.row().apply{visibility=GONE}
    val keyboard=tool(R.drawable.keyboard,"بازگشت به کیبورد عادی",false)
    private val badge=u.label("",10).apply{
        setPadding(dp(4),0,dp(4),0);setTextColor(Color.WHITE);background=u.round(u.accent,7)
        typeface=Typeface.DEFAULT_BOLD;importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    val language=FrameLayout(c).apply{
        isFocusable=true
        addView(ImageView(c).apply{setImageResource(R.drawable.globe)},FrameLayout.LayoutParams(dp(25),dp(25),Gravity.CENTER))
        addView(badge,FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.RIGHT).apply{topMargin=dp(7);rightMargin=dp(7)})
    }
    val source=tool(R.drawable.ic_mic,"میکروفون",false)
    val notice=u.row(true).apply{visibility=GONE;layoutDirection=LAYOUT_DIRECTION_RTL}
    val mic=View(c)
    val info=u.label("",14)
    val timer=u.label("",14)
    val tune=tool(R.drawable.tune,"تنظیمات",false)
    val trash=tool(R.drawable.trash,"حذف آخرین دیکته",true)
    val erase=tool(R.drawable.erase,"پاک کردن یک نویسه",false)
    internal var dismissedAt=-1L
    internal var dismissMenu:()->Boolean={false}
    override fun dispatchTouchEvent(event:MotionEvent):Boolean{
        // Non-focusable IME popups dispatch outside touches to the underlying keyboard too.
        if(event.actionMasked==MotionEvent.ACTION_DOWN && dismissMenu())dismissedAt=event.downTime
        if(event.downTime==dismissedAt)return true
        return super.dispatchTouchEvent(event)
    }
    var state=Stage.READY
        private set
    private var start=0L
    private val compact=resources.configuration.orientation==Configuration.ORIENTATION_LANDSCAPE
    private fun dp(i:Int)=context.dp(i)
    private fun tool(icon:Int,name:String,filled:Boolean)=ImageView(context).apply{
        setImageResource(icon);contentDescription=name;setColorFilter(p.fg)
        scaleType=ImageView.ScaleType.CENTER
        isFocusable=true;isClickable=true;tooltipText=name
        if(filled)background=u.round(p.rail)
        foreground=android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x346789be),null,u.round(Color.WHITE))
    }
    val extrasHost=u.row(true).apply{visibility=GONE}
    val tools=u.row().apply{visibility=GONE}
    private val edit=tool(R.drawable.edit_tools,"ابزار ویرایش",false)
    private val center=u.row()
    private val tray=HorizontalScrollView(c).apply{
        isFillViewport=true
        isHorizontalScrollBarEnabled=false
        visibility=GONE
        addView(tools,FrameLayout.LayoutParams(-2,-1))
    }
    val output=tool(R.drawable.ic_translate,"نوع خروجی",false).apply{
        scaleType=ImageView.ScaleType.FIT_CENTER
        setPadding(dp(13),dp(13),dp(13),dp(13))
    }
    val inputMode=tool(R.drawable.ic_compare,"نوع ورودی",false)
    val typing=u.row(true).apply{visibility=GONE}
    private var hasSuggestion=false
    private var lastSecond=-1L
    private var plainStatus=false
    private fun editState(){
        edit.setColorFilter(if(hasSuggestion || edit.isSelected)u.accent else p.fg)
        edit.background=if(edit.isSelected)u.round(u.tint,20) else null
    }
    fun collapse(){

        tray.visibility=GONE
        tools.visibility=GONE
        center.visibility=VISIBLE
        (notice.parent as? View)?.visibility=GONE
        edit.isSelected=false
        editState()
    }
    fun pending(value:Boolean){
        edit.contentDescription=if(value)"ابزار ویرایش، پیشنهاد جدید" else "ابزار ویرایش"
        hasSuggestion=value
        editState()
    }
    init{
        orientation=VERTICAL;layoutDirection=LAYOUT_DIRECTION_LTR
        setBackgroundColor(p.bg);gravity=Gravity.CENTER
        // Keep the bottom controls clear of Android's navigation and IME switcher buttons.
        setPadding(dp(16),dp(if(compact)2 else 10),dp(16),dp(if(compact)52 else 64))
        val bar=u.row()
        bar.addView(keyboard,dp(48),dp(48))
        bar.addView(language,dp(52),dp(48))
        bar.addView(Space(c),LayoutParams(0,1,1f))

        bar.addView(mathHistory)
        bar.addView(tune,dp(48),dp(48))
        bar.addView(erase,dp(48),dp(48))
        addView(bar,-1,dp(48))
        pending(false)
        collapse()
        edit.setOnClickListener{
            if(tools.visibility==VISIBLE)collapse() else{
                center.visibility=GONE
                tray.visibility=VISIBLE
                tools.visibility=VISIBLE
                tools.alpha=0f
                tools.animate().alpha(1f).setDuration(155).start()
                (notice.parent as View).visibility=VISIBLE
                edit.isSelected=true
                editState()
            }
        }
        tools.addView(styleButton,dp(48),dp(48))
        tools.addView(mathButton,dp(48),dp(48))
        tools.addView(source,dp(48),dp(48))
        trash.background=null
        trash.setColorFilter(u.danger)
        source.background=null
        tools.addView(trash,dp(48),dp(48))
        for(i in 0 until tools.childCount)(tools.getChildAt(i).layoutParams as LayoutParams).marginEnd=dp(5)
        val extras=extrasHost
        extras.addView(notice,-1,-2)
        addView(extras,-1,-2)

        addView(mathHost,-1,-2)
        val pad=FrameLayout(c)
        pad.addView(meter,-1,-1)
        mic.apply{
            isFocusable=true;isClickable=true
            background=android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33ffffff),null,u.round(Color.WHITE,50))
            accessibilityDelegate=object:View.AccessibilityDelegate(){
                override fun onInitializeAccessibilityNodeInfo(host:View,node:android.view.accessibility.AccessibilityNodeInfo){
                    super.onInitializeAccessibilityNodeInfo(host,node);node.className="android.widget.Button"
                }
            }
        }
        val hit=dp(if(compact)72 else 92)
        pad.addView(mic,FrameLayout.LayoutParams(hit,hit,Gravity.CENTER))
        addView(pad,-1,dp(if(compact)86 else 126))
        fun sizeMic(){
            val height=dp(when{
                mathHost.visibility==VISIBLE->76
                typing.visibility==VISIBLE->if(compact)58 else 86
                compact->86
                else->126
            })
            if(pad.layoutParams.height!=height)pad.layoutParams=pad.layoutParams.apply{this.height=height}
        }
        mathHost.addOnLayoutChangeListener{_,_,_,_,_,_,_,_,_->sizeMic()}
        typing.addOnLayoutChangeListener{_,_,_,_,_,_,_,_,_->sizeMic()}
        val footer=u.row()
        footer.addView(edit,dp(48),dp(48))
        timer.setTextColor(p.live);timer.textDirection=TEXT_DIRECTION_LTR;timer.typeface=Typeface.create("sans-serif-medium",0)
        info.maxLines=2;info.ellipsize=TextUtils.TruncateAt.END;info.textDirection=TEXT_DIRECTION_FIRST_STRONG_RTL
        info.setPadding(dp(3),0,dp(3),0)
        center.addView(timer)
        center.addView(info,LayoutParams(-2,-2))
        footer.addView(center,LayoutParams(0,-1,1f))
        footer.addView(tray,LayoutParams(0,-1,1f))
        footer.addView(output,dp(48),dp(48))
        addView(typing,-1,-2)
        addView(footer,-1,dp(48))
    }
    fun render(stage:Stage,message:String,canUndo:Boolean){
        state=stage
        source.isEnabled=stage==Stage.READY
        source.setImageResource(if(context.choice("audioInput")==1)R.drawable.ic_speaker else R.drawable.ic_mic)
        source.alpha=if(source.isEnabled)1f else .45f
        source.contentDescription=if(context.choice("audioInput")==1)"صدای داخلی دستگاه" else "میکروفون"
        source.tooltipText=source.contentDescription
        val code=context.sourceCode()
        val mode=if(mtCode(code)==context.target())0 else context.choice("translateMode")
        output.contentDescription="نوع خروجی، "+modes[mode]+if(mode==0)"" else "، "+languageName(context.target())
        output.tooltipText=output.contentDescription
        output.setColorFilter(when(mode){1->u.accent;2->Tone.IRIS.ink;else->p.fg})
        badge.text=when(code){"fa"->"فا";"auto"->"Au";else->code.take(3).replaceFirstChar{it.uppercase()}}
        language.contentDescription="زبان گفتار، "+languageName(code)
        language.tooltipText=language.contentDescription
        meter.stage(stage)
        info.text=message;info.setTextColor(p.fg)
        timer.visibility=if(stage==Stage.LIVE)VISIBLE else GONE
        if(stage==Stage.LIVE){
            start=SystemClock.elapsedRealtime()
            lastSecond=-1
            plainStatus=context.pack()!=BASE || (context.choice("lang")==2 && context.choice("mix2",1)==0 && context.choice("indicator")==1)
            timer.text="00:00  •"
        }
        val active=stage==Stage.LIVE||stage==Stage.STARTING
        mic.contentDescription=when{
            stage==Stage.ENDING->"در حال اصلاح متن"
            active->"توقف ضبط"
            context.choice("mode")==2->"برای ضبط نگه دار"
            else->"شروع ضبط"
        }
        mic.isEnabled=stage!=Stage.LOCKED&&stage!=Stage.ENDING
        meter.alpha=if(stage==Stage.LOCKED).35f else 1f
        trash.contentDescription=if(active)"لغو دیکته" else "حذف آخرین دیکته"
        trash.tooltipText=trash.contentDescription
        trash.isEnabled=(canUndo||active)&&stage!=Stage.LOCKED&&stage!=Stage.ENDING
        trash.visibility=if(trash.isEnabled)VISIBLE else GONE
        erase.isEnabled=stage!=Stage.LOCKED&&stage!=Stage.ENDING&&(!active||context.choice("final")==0)
        for(v in listOf(trash,erase))v.alpha=if(v.isEnabled)1f else .38f
    }
    fun preview(s:String){timer.visibility=GONE;info.text=s.takeLast(66)}
    fun levels(values:FloatArray,quietMs:Int,limit:Int,language:Int){
        if(state!=Stage.LIVE)return
        meter.update(values,if(limit>0&&quietMs>0)(1f-quietMs.toFloat()/limit).coerceIn(0f,1f) else 0f)
        if(timer.visibility==VISIBLE){
            val t=(SystemClock.elapsedRealtime()-start)/1000
            if(t!=lastSecond){
                timer.text=String.format(Locale.US,"%02d:%02d  •",t/60,t%60)
                lastSecond=t
            }
            info.text=when{
                plainStatus->"در حال ضبط"
                language==3->"Auto · FA/EN"
                language==2->"تشخیص زبان…"
                context.choice("lang")==2&&context.choice("mix2",1)==0->if(language==0)"Auto · FA" else "Auto · EN"
                context.choice("lang")==2->if(language==0)"ضبط فارسی" else "ضبط انگلیسی"
                else->"در حال ضبط"
            }
        }
    }
}
