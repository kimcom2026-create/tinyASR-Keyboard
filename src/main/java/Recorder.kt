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
    private fun mix(c:Int,system:Int,t:Float)=Color.argb(255,
        (Color.red(c)*(1-t)+Color.red(system)*t).roundToInt(),
        (Color.green(c)*(1-t)+Color.green(system)*t).roundToInt(),
        (Color.blue(c)*(1-t)+Color.blue(system)*t).roundToInt())
    val dark=ui.dark
    val bg=mix(if(dark)0xff11151f.toInt() else 0xfff4f7ff.toInt(),ui.bg,.14f)
    val rail=mix(if(dark)0xff202737.toInt() else 0xffe3e9f6.toInt(),ui.panel,.17f)
    val accent=mix(if(dark)0xffbbc8ff.toInt() else 0xff4357bd.toInt(),ui.accent,.35f)
    val live=if(dark)0xff78efdb.toInt() else 0xff01796c.toInt()
    val on=if(dark)0xff0b1d36.toInt() else Color.WHITE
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
        levels.reversedArray().copyInto(history)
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
        for(side in intArrayOf(-1,1))for(i in 0 until count){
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
    private val p=Palette(u)
    private val meter=VoiceMeter(c,p)
    private val tabs=ArrayList<TextView>()
    val mic=View(c)
    val info=u.label("",14)
    val timer=u.label("",14)
    val keyboard=tool(R.drawable.keyboard,"بازگشت به Gboard یا کیبورد قبلی",false)
    val tune=tool(R.drawable.tune,"تنظیمات",false)
    val trash=tool(R.drawable.trash,"حذف آخرین دیکته",true)
    val erase=tool(R.drawable.erase,"پاک کردن یک نویسه",true)
    var choose:(Int)->Unit={}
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
    init{
        orientation=VERTICAL;layoutDirection=LAYOUT_DIRECTION_LTR
        setBackgroundColor(p.bg);gravity=Gravity.CENTER
        setPadding(dp(16),dp(if(compact)2 else 10),dp(16),dp(if(compact)4 else 16))
        val bar=u.row()
        bar.addView(keyboard,dp(48),dp(48))
        val track=u.row().apply{
            setPadding(dp(4),dp(4),dp(4),dp(4));background=u.round(p.rail)
        }
        listOf("فارسی","EN","Auto").forEachIndexed{i,name->
            val t=u.label(name).apply{
                isFocusable=true
                setOnClickListener{choose(i)}
                textSize=14f;typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
                setPadding(0,0,0,0);maxLines=1;includeFontPadding=false
                contentDescription=languages[i]
            }
            tabs.add(t);track.addView(t,LayoutParams(0,-1,1f))
        }
        bar.addView(Space(c),LayoutParams(0,1,1f))
        val railWidth=min(216,resources.configuration.screenWidthDp-136).coerceAtLeast(130)
        bar.addView(track,dp(railWidth),dp(40))
        bar.addView(Space(c),LayoutParams(0,1,1f))
        bar.addView(tune,dp(48),dp(48))
        addView(bar,-1,dp(48))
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
        val footer=u.row()
        footer.addView(trash,dp(48),dp(48))
        timer.setTextColor(p.live);timer.textDirection=TEXT_DIRECTION_LTR;timer.typeface=Typeface.create("sans-serif-medium",0)
        info.maxLines=2;info.ellipsize=TextUtils.TruncateAt.END;info.textDirection=TEXT_DIRECTION_FIRST_STRONG_RTL
        info.setPadding(dp(3),0,dp(3),0)
        val center=u.row();center.addView(timer)
        center.addView(info,LayoutParams(-2,-2))
        footer.addView(center,LayoutParams(0,-1,1f))
        footer.addView(erase,dp(48),dp(48))
        addView(footer,-1,dp(48))
    }
    fun render(stage:Stage,message:String,canUndo:Boolean){
        state=stage
        tabs.forEachIndexed{i,t->
            val on=i==context.choice("lang")
            t.background=u.round(if(on)p.accent else Color.TRANSPARENT)
            t.setTextColor(if(on)p.on else p.fg);t.isSelected=on
        }
        meter.stage(stage)
        info.text=message;info.setTextColor(p.fg)
        timer.visibility=if(stage==Stage.LIVE)VISIBLE else GONE
        if(stage==Stage.LIVE){start=SystemClock.elapsedRealtime();timer.text="00:00  •"}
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
        erase.isEnabled=stage!=Stage.LOCKED&&stage!=Stage.ENDING&&(!active||context.choice("final")==0)
        for(v in listOf(trash,erase))v.alpha=if(v.isEnabled)1f else .38f
    }
    fun preview(s:String){timer.visibility=GONE;info.text=s.takeLast(66)}
    fun levels(values:FloatArray,quietMs:Int,limit:Int,language:Int){
        if(state!=Stage.LIVE)return
        meter.update(values,if(limit>0&&quietMs>0)(1f-quietMs.toFloat()/limit).coerceIn(0f,1f) else 0f)
        if(timer.visibility==VISIBLE){
            val t=(SystemClock.elapsedRealtime()-start)/1000
            timer.text=String.format(Locale.US,"%02d:%02d  •",t/60,t%60)
            info.text=when{
                language==2->"تشخیص زبان…"
                context.choice("lang")==2->if(language==0)"ضبط فارسی" else "ضبط انگلیسی"
                else->"در حال ضبط"
            }
        }
    }
}
