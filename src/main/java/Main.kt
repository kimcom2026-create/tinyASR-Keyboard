package io.tiny.voice

import android.app.*
import android.content.*
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import java.io.File

object Native {
    init { System.loadLibrary("voice") }
    external fun start(dir:String,lang:Int):Boolean
    external fun step(data:ShortArray,count:Int,end:Boolean,meta:IntArray):String?
    external fun close()
    @Synchronized fun prepare(c:Context):String {
        val dir=File(c.noBackupFilesDir,"v1").apply{mkdirs()}
        for(name in listOf("en-fa.tzf","tinylid.bin","vad","tinypar.tpar")){
            val dst=File(dir,name)
            if(!dst.exists()){
                val tmp=File(dir,"part")
                c.assets.open(name).use{input-> tmp.outputStream().use{input.copyTo(it,65536)}}
                check(tmp.renameTo(dst))
            }
        }
        return dir.absolutePath
    }
}
val Context.prefs get()=getSharedPreferences("voice",0)
fun Context.choice(key:String,default:Int=0)=prefs.getInt(key,default)
fun Context.save(key:String,n:Int)=prefs.edit().putInt(key,n).apply()
fun Context.dp(i:Int)=(i*resources.displayMetrics.density+0.5f).toInt()
class Ui(val c:Context){
    val dark=c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    fun tone(light:Int,night:Int)=c.getColor(if(dark) night else light)
    val bg=tone(android.R.color.system_neutral1_50,android.R.color.system_neutral1_900)
    val panel=tone(android.R.color.system_neutral1_0,android.R.color.system_neutral1_800)
    val ink=tone(android.R.color.system_neutral1_900,android.R.color.system_neutral1_50)
    val accent=tone(android.R.color.system_accent1_600,android.R.color.system_accent1_200)
    val tint=tone(android.R.color.system_accent1_100,android.R.color.system_accent1_700)
    fun round(color:Int,r:Int=24)=GradientDrawable().apply{setColor(color);cornerRadius=c.dp(r).toFloat()}
    fun row(vertical:Boolean=false)=LinearLayout(c).apply{
        orientation=if(vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        gravity=Gravity.CENTER
    }
    fun label(s:String,size:Int=16)=TextView(c).apply{
        text=s;textSize=size.toFloat();setTextColor(ink);gravity=Gravity.CENTER
        setPadding(c.dp(6),c.dp(5),c.dp(6),c.dp(5))
    }
    fun key(s:String,action:()->Unit)=label(s,15).apply{
        typeface=Typeface.DEFAULT_BOLD;background=round(panel)
        isFocusable=true;setOnClickListener{action()}
        val a=c.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        foreground=a.getDrawable(0);a.recycle()
        clipToOutline=true
    }
}
val seconds=intArrayOf(1,2,3,5,10,0)
val languages=listOf("فارسی","English","خودکار")
class Main:Activity(){
    lateinit var access:TextView
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        actionBar?.hide()
        val u=Ui(this)
        with(u){
            val scroll=ScrollView(c).apply{
                layoutDirection=View.LAYOUT_DIRECTION_RTL;setBackgroundColor(bg)
                setOnApplyWindowInsetsListener{v,i->
                    val bars=i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                    v.setPadding(dp(18),bars.top+dp(10),dp(18),bars.bottom+dp(12));i
                }
            }
            val col=row(true);scroll.addView(col)
            fun add(v:View,h:Int=56){
                col.addView(v,LinearLayout.LayoutParams(-1,dp(h)).apply{bottomMargin=dp(8)})
            }
            add(label("tinyASR",32).apply{setTextColor(accent);typeface=Typeface.DEFAULT_BOLD},56)
            add(label("تایپ صوتی آفلاین  ·  فارسی و انگلیسی",15),42)
            access=key("مجوز میکروفون"){
                if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=0)
                    requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO),1)
                else startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:$packageName")))
            }
            add(access,48)
            val bar=row()
            bar.addView(key("فعال‌سازی کیبورد"){startActivity(Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS))},LinearLayout.LayoutParams(0,-1,1f))
            bar.addView(Space(c),dp(8),1)
            bar.addView(key("انتخاب کیبورد"){getSystemService(InputMethodManager::class.java).showInputMethodPicker()}.apply{background=round(accent);setTextColor(bg)},LinearLayout.LayoutParams(0,-1,1f))
            add(bar,52)
            add(EditText(c).apply{
                hint="اینجا دیکته را امتحان کن";setTextColor(ink);setHintTextColor(accent)
                background=round(panel);setPadding(dp(16),0,dp(16),0);textSize=16f
                id=android.R.id.edit;isSaveEnabled=false;importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
                textDirection=View.TEXT_DIRECTION_FIRST_STRONG_RTL
            },86)
            fun option(title:String,keyName:String,items:List<String>,def:Int=0){
                val button=key(""){}
                fun update(){button.text=items[choice(keyName,def)]}
                update()
                button.setOnClickListener{
                    AlertDialog.Builder(c).setTitle(title).setSingleChoiceItems(items.toTypedArray(),choice(keyName,def)){d,i->
                        save(keyName,i);update();d.dismiss()
                    }.show()
                }
                button.setTextColor(accent);button.background=round(tint)
                val line=row().apply{background=round(panel);setPadding(dp(10),dp(8),dp(10),dp(8))}
                line.addView(label(title,15).apply{gravity=Gravity.CENTER_VERTICAL or Gravity.START},LinearLayout.LayoutParams(0,-1,1f))
                line.addView(button,dp(142),-1)
                line.setOnClickListener{button.performClick()}
                add(line,68)
            }
            option("زبان گفتار","lang",languages)
            option("شروع ضبط","mode",listOf("خودکار","لمس برای ضبط","نگه داشتن"))
            option("توقف با سکوت","silence",listOf("۱ ثانیه","۲ ثانیه","۳ ثانیه","۵ ثانیه","۱۰ ثانیه","غیرفعال"),2)
            option("درج متن","final",listOf("زنده با اصلاح نهایی","پس از توقف"))
            option("بعد از دیکته","back",listOf("ماندن در کیبورد","بازگشت خودکار"))
            add(label("در حالت نگه داشتن، ضبط با رها کردن دکمه متوقف می‌شود.\nصدا روی دستگاه ذخیره نمی‌شود.",13),74)
            add(key("tinyASR  ·  GPL 3.0+"){AlertDialog.Builder(c).setTitle("tinyASR").setMessage(assets.open("LICENSE.txt").bufferedReader().readText()).show()},48)
            setContentView(scroll)
        }
    }
    override fun onResume(){
        super.onResume()
        access.text=if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==0)"میکروفون فعال است  ·  مدیریت مجوز" else "۱   اجازهٔ دسترسی به میکروفون"
    }
}
