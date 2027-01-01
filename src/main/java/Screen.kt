package io.tiny.voice

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.os.Build
import android.view.*
import android.widget.*

internal class Screen(val host:Activity) {
    val ui=Ui(host)
    val content=ui.row(true)
    var collect:((String,String)->Unit)?=null
    var closeSearch:(()->Boolean)?=null
    val bar=ui.row()
    val pinned=ui.row(true)
    val scroll=ScrollView(host)
    private fun dp(value:Int)=host.dp(value)
    private fun remaining()=LinearLayout.LayoutParams(0,-2,1f)
    private val refresh=mutableListOf<()->Unit>()

    init {
        val root=ui.row(true).apply {
            layoutDirection=View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(0xfff1f5fa.toInt())
            bar.setBackgroundColor(ui.bg)
            addView(bar,-1,-2)
            addView(pinned,-1,-2)
            addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
            setOnApplyWindowInsetsListener { v,insets ->
                if(Build.VERSION.SDK_INT>=30){
                    val bounds=insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                    v.setPadding(bounds.left,bounds.top,bounds.right,bounds.bottom)
                }
                insets
            }
        }
        scroll.addView(content,-1,-2)
        scroll.isVerticalScrollBarEnabled=false
        content.setPadding(dp(20),dp(4),dp(20),dp(26))
        bar.setPadding(dp(14),dp(6),dp(14),dp(4))
        bar.minimumHeight=dp(64)
        host.setContentView(root)
    }

    fun clear(){
        bar.removeAllViews()
        pinned.removeAllViews()
        content.removeAllViews()
        refresh.clear()
        scroll.scrollTo(0,0)
    }

    fun text(title:String,size:Int=15,color:Int=ui.ink)=ui.label(title,size).apply {
        gravity=Gravity.START or Gravity.CENTER_VERTICAL
        textDirection=View.TEXT_DIRECTION_FIRST_STRONG_RTL
        setTextColor(color)
        setPadding(0,dp(3),0,dp(3))
    }

    fun link(title:String,action:()->Unit)=ui.key(title,action).apply {
        val danger=destructive(title)
        setTextColor(if(danger)ui.danger else 0xff244c99.toInt())
        background=if(title=="→")null else ui.round(if(danger)0xffffe5e9.toInt() else 0xffdfebff.toInt(),15)
        textSize=14f
        minHeight=dp(48)
        minWidth=dp(48)
        setPadding(dp(8),dp(4),dp(8),dp(4))
    }

    fun header(title:String,back:(()->Unit)?=null,action:View?=null){
        if(back!=null)bar.addView(icon(R.drawable.ic_right,"بازگشت",action=back).apply{background=null}) else bar.addView(ImageView(host).apply {
            setImageResource(R.drawable.mic)
        },dp(36),dp(36))
        bar.addView(text(title,if(back==null)24 else 20).apply {
            typeface=Typeface.DEFAULT_BOLD
            gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL
            setPadding(dp(10),0,dp(10),0)
        },remaining())
        if(action!=null)bar.addView(action)
    }

    fun add(view:View,gap:Int=0){
        content.addView(view,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(if(view.isClickable)maxOf(gap,7) else gap)})
    }

    fun section(title:String){
        if(collect!=null)return
        add(text(title,15,0xff46459b.toInt()).apply{typeface=Typeface.DEFAULT_BOLD},16)
    }

    fun note(body:String)=add(text(body,14,ui.muted).apply{setLineSpacing(dp(2).toFloat(),1f)},4)

    fun primary(title:String,action:()->Unit)=link(title,action).apply{
        background=ui.round(if(destructive(title))ui.danger else ui.accent)
        setTextColor(ui.bg)
        textSize=16f
    }

    fun item(title:String,detail:String="",end:View?=null,action:()->Unit){
        collect?.let{it(title,detail);return}
        rowItem(title,detail,end,action=action)
    }

    fun rowItem(title:String,detail:String,end:View?,guide:Boolean=false,action:()->Unit):TextView{
        val line=ui.row().apply {
            minimumHeight=dp(52)
            background=ui.round(ui.bg,17)
            clipToOutline=true
            setPadding(dp(12),dp(2),dp(14),dp(2))
            isFocusable=true
            setOnClickListener{action()}
            val ripple=host.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
            foreground=ripple.getDrawable(0)
            ripple.recycle()
        }
        val description=text(detail,if(guide)12 else 13,ui.muted).apply{
            if(guide){
                gravity=Gravity.RIGHT
                setPadding(0,0,0,dp(3))
                setLineSpacing(dp(1).toFloat(),1f)
            }
        }
        val color=if(destructive(title))ui.danger else ui.ink
        if(host is Main && host.intent.getStringExtra("page")=="تنظیمات"){
            val icon=categoryIcon(title)
            line.addView(ImageView(host).apply{
                setImageResource(icon)
                setColorFilter(when{
                    destructive(title)->ui.danger
                    icon==R.drawable.settings_style || icon==R.drawable.ic_review->Tone.IRIS.ink
                    icon==R.drawable.tune || icon==R.drawable.ic_mic->ui.accent
                    else->Tone.OCEAN.ink
                })
            },LinearLayout.LayoutParams(dp(20),dp(20)).apply{marginEnd=dp(9)})
        }
        val labels=ui.row(true).apply{
            setPadding(dp(5),dp(3),0,dp(3))
            val heading=text(title,15,color).apply{
                typeface=Typeface.create("sans-serif-medium",0)
                gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL
            }
            addView(heading,-1,-2)
            if(guide || detail.isNotEmpty())addView(description,-1,-2)
        }
        line.addView(labels,remaining())
        line.addView(end?:text("‹",23,ui.muted).apply{textDirection=View.TEXT_DIRECTION_LTR})
        line.transitionName=title
        line.tag=title+" "+detail
        add(line)
        return description
    }

    fun highlight(name:String){
        val row=(0 until content.childCount).map{content.getChildAt(it)}.firstOrNull{it.transitionName==name}?:return
        scroll.post{
            scroll.scrollTo(0,(row.top-scroll.height/3).coerceAtLeast(0))
            row.background=ui.round(ui.tint,17).apply{setStroke(dp(1),ui.accent)}
            row.postDelayed({row.background=ui.round(ui.bg,17)},2000)
        }
    }

    fun keywords(value:String){
        val row=content.getChildAt(content.childCount-1)
        row.tag=row.tag.toString()+" "+value
    }

    fun update()=refresh.forEach{it()}

    fun option(title:String,key:String,items:List<String> =listOf("فعال","غیرفعال"),default:Int=0,enabled:Boolean=true){
        collect?.let{it(title,items.joinToString(" "));return}
        fun index()=host.choice(key,default).coerceIn(items.indices)
        if(items==listOf("فعال","غیرفعال") || items==listOf("روشن","خاموش")){
            val control=Switch(host).apply{
                val states=arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf(android.R.attr.state_checked),intArrayOf())
                thumbTintList=android.content.res.ColorStateList(states,intArrayOf(0xffc7cbd0.toInt(),ui.accent,0xffeeeeee.toInt()))
                trackTintList=android.content.res.ColorStateList(states,intArrayOf(0xffe2e4e6.toInt(),0xffacdacf.toInt(),0xffb7b9bc.toInt()))
                isChecked=index()==0
                isEnabled=enabled
                contentDescription=title
                minHeight=dp(48)

            }
            val info=if(enabled)guideFor(key,0,items) else "فقط هنگام استفاده از میکروفون"
            val guide=rowItem(title,info,control,true){if(enabled)control.toggle()}
            fun showGuide(){guide.visibility=if(!control.isChecked && info.isNotBlank())View.VISIBLE else View.GONE}
            control.setOnCheckedChangeListener{_,checked->
                showGuide()
                if(index()!=(if(checked)0 else 1))host.save(key,if(checked)0 else 1)
            }
            showGuide()
            refresh.add{control.isChecked=index()==0;showGuide()}
            return
        }
        val value=text("",14).apply {
            maxWidth=(host.resources.displayMetrics.widthPixels*0.36f).toInt()
            gravity=Gravity.CENTER
            ui.valueLabel(this)
            setPadding(dp(10),dp(5),dp(10),dp(5))
        }
        lateinit var guide:TextView
        fun display(){
            val selected=index()
            value.text=items[selected]
            val description=guideFor(key,selected,items)
            guide.text=description
            guide.visibility=if(description.isBlank() || items[selected] in setOf("فعال","روشن"))View.GONE else View.VISIBLE
        }
        guide=rowItem(title,"",value,true){
            host.choose(title,items,index()){i->
                host.save(key,i)
                display()
            }
        }
        display()
        refresh.add(::display)
    }
}
