package io.tiny.voice

import android.app.*
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import java.io.File

object Native {
    init { System.loadLibrary("voice") }
    external fun correct(text:String,flags:Int,rules:String,end:Boolean):String?
    external fun start(dir:String,lang:Int):Boolean
    external fun step(data:ShortArray,count:Int,end:Boolean,meta:IntArray):String?
    external fun timed(dir:String?,lang:Int,data:ShortArray,count:Int,end:Boolean):String?
    external fun segment(spec:String,pcm:ShortArray):String?
    external fun translate(spec:String,text:String):String?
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
    val bg=Color.WHITE
    val ink=0xff152c45.toInt()
    val muted=0xff53686c.toInt()
    val accent=0xff006b59.toInt()
    val panel=0xffedf2fa.toInt()
    val tint=0xffe1f5ee.toInt()
    val line=0xffe4ebea.toInt()
    val danger=0xffb52c39.toInt()
    fun round(color:Int,r:Int=12)=GradientDrawable().apply{setColor(color);cornerRadius=c.dp(r).toFloat()}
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
        if(negativeState(s))status(this,s)
        isFocusable=true;setOnClickListener{action()}
        val a=c.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        foreground=a.getDrawable(0);a.recycle()
        clipToOutline=true
    }
}
val seconds=intArrayOf(1,2,3,5,10,0)
val languages=listOf("فارسی","English","خودکار")

class TinyApp:Application(){
    override fun onCreate(){
        super.onCreate()
        if(pack() !in activeModels() || choice("lang") !in codes().indices){
            prefs.edit().putString("pack",BASE).putInt("lang",0).putInt("translateMode",0).apply()
        }
        // Remove the optional model imported by earlier versions.
        File(noBackupFilesDir,"speaker.onnx").delete()
        File(noBackupFilesDir,"speaker.part").delete()
        if(prefs.contains("speakerFavorites"))prefs.edit().remove("speakerFavorites").apply()
    }
}

class KeyboardSettings:Main(){
    override fun onCreate(state:Bundle?){
        intent.putExtra("page","تنظیمات")
        super.onCreate(state)
    }
}

open class Main:Activity(){
    private lateinit var screen:Screen
    private var languageValue:TextView?=null
    private var modelSummary:TextView?=null
    private var translationSelection:SpeechLanguage?=null
    private val changes=SharedPreferences.OnSharedPreferenceChangeListener{_,key->
        if(key=="lang" || key=="pack")updateLanguage()
        if(key=="recovery" || key=="keep" || key=="ttl")DictationRecoveryManager.configure(this)
    }
    private fun updateLanguage(){
        languageValue?.text=languageName(sourceCode())
    }
    private var setup:TextView?=null
    private val mic=android.Manifest.permission.RECORD_AUDIO
    private val ime by lazy{getSystemService(InputMethodManager::class.java)}
    private val sections=listOf("میکروفون و فرمان‌ها","فارسی و انگلیسی","سبک نوشتن","نگارش فارسی",
        "نشانه‌گذاری","اعداد و مبالغ","تاریخ، ساعت و واحدها","فرمول‌نویسی","یادگیری املا","بازیابی دیکته")

    override fun onCreate(state:Bundle?){
        super.onCreate(state)

        screen=Screen(this)
        val title=intent.getStringExtra("page")
        if(title==null)home() else {
            screen.header(title,{finish()})
            if(title=="تنظیمات")settings() else details(title)
        }
        intent.getStringExtra("focusSetting")?.let(screen::highlight)
    }

    @Deprecated("Legacy Android navigation")
    override fun onBackPressed(){
        if(screen.closeSearch?.invoke()!=true)super.onBackPressed()
    }

    private fun open(title:String){
        startActivity(Intent(this,Main::class.java).putExtra("page",title))
    }

    private fun enabled()=ime.enabledInputMethodList.any{it.packageName==packageName}
    private fun selected()=android.provider.Settings.Secure.getString(contentResolver,
        android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("$packageName/")==true

    private fun updateSetup(){
        val button=setup?:return
        val current=selected()
        val label=when{
            checkSelfPermission(mic)!=0->"اجازهٔ دسترسی به میکروفون"
            !enabled()->"فعال‌سازی کیبورد"
            !current->"انتخاب کیبورد tinyASR"
            else->"کیبورد آماده است"
        }
        if(button.text==label)return
        button.text=label
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(getDrawable(R.drawable.keyboard)?.mutate()?.apply{setTint(0xff244c99.toInt())},null,null,null)
        button.compoundDrawablePadding=dp(6)
        button.tooltipText=if(current)"تغییر کیبورد" else button.text
        button.contentDescription=if(current)"کیبورد آماده است، تغییر کیبورد" else button.text
    }

    private fun configure(){
        when{
            checkSelfPermission(mic)!=0->requestPermissions(arrayOf(mic),1)
            !enabled()->startActivity(Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS))
            else->ime.showInputMethodPicker()
        }
    }

    override fun onRequestPermissionsResult(code:Int,permissions:Array<out String>,results:IntArray){
        super.onRequestPermissionsResult(code,permissions,results)
        if(code==1 && checkSelfPermission(mic)!=0)permissionsPage()
        updateSetup()
    }

    private fun permissionsPage(){
        startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            android.net.Uri.parse("package:$packageName")))
    }

    private fun home()=with(screen){
        val settings=icon(R.drawable.tune,"تنظیمات"){open("تنظیمات")}
        val field=EditText(this@Main).apply{
            id=android.R.id.edit
            isSaveEnabled=false
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
            hint="اینجا دیکته را امتحان کن"
            setTextColor(ui.ink)
            setHintTextColor(ui.muted)
            textSize=16f
            minHeight=dp(84)
            maxLines=5
            textDirection=View.TEXT_DIRECTION_FIRST_STRONG_RTL
            gravity=Gravity.START or Gravity.TOP
            background=ui.round(ui.bg,16).apply{setStroke(dp(1),0xffbbcce3.toInt())}
            setPadding(dp(16),dp(14),dp(16),dp(14))
        }
        val copy=icon(R.drawable.ic_copy,"کپی متن دیکته"){
            if(field.text.isNotEmpty())copyText(field.text.toString())
        }
        val clear=icon(R.drawable.trash,"پاک کردن متن آزمایشی",Tone.STOP){
            val before=field.text.toString()
            if(before.isNotEmpty())ask("پاک کردن متن","متن داخل کادر دیکته پاک شود؟","حذف"){
                if(field.text.toString()==before)field.text.clear() else message("متن تغییر کرده است.")
            }
        }
        val actions=ui.row()
        listOf(clear,copy,settings).forEach{
            actions.addView(it,LinearLayout.LayoutParams(dp(48),dp(48)).apply{marginStart=dp(5)})
        }
        header("tinyASR",action=actions)
        fun syncActions(){
            val state=if(field.text.isEmpty())View.GONE else View.VISIBLE
            copy.visibility=state
            clear.visibility=state
        }
        syncActions()
        field.addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){}
            override fun afterTextChanged(s:android.text.Editable?){syncActions()}
        })
        content.isFocusableInTouchMode=true
        content.requestFocus()
        add(field,10)
        setup=link(""){configure()}.also{add(it)}
        section("دیکته")
        languageValue=text(languageName(sourceCode()),14).apply{
            ui.valueLabel(this)
            setPadding(dp(10),dp(5),dp(10),dp(5))
        }
        item("زبان گفتار",end=languageValue){
            chooseSpeech{updateLanguage()}
        }
        option("شروع ضبط","mode",listOf("خودکار","لمس برای ضبط","نگه داشتن"))
        option("توقف با سکوت","silence",listOf("۱ ثانیه","۲ ثانیه","۳ ثانیه","۵ ثانیه","۱۰ ثانیه","غیرفعال"),2)
        option("درج متن","final",listOf("زنده با اصلاح نهایی","پس از توقف"))
        option("بعد از دیکته","back",listOf("ماندن در کیبورد","بازگشت خودکار"))
        val launches=ui.row()
        listOf("ضبط و متن جلسه","ساخت زیرنویس").forEachIndexed{i,label->
            val button=link(label){
                startActivity(Intent(this@Main,Meeting::class.java).putExtra("video",i==1))
            }.apply{
                background=ui.round(if(i==0)0xffd5f3ed.toInt() else 0xffe1e5ff.toInt(),18)
                setTextColor(if(i==0)ui.accent else 0xff383f98.toInt())
                setCompoundDrawablesWithIntrinsicBounds(0,if(i==0)R.drawable.sound_wave else R.drawable.subtitles,0,0)
                compoundDrawablePadding=dp(6)
                setPadding(dp(5),dp(13),dp(5),dp(13))
            }
            launches.addView(button,LinearLayout.LayoutParams(0,-2,1f).apply{if(i>0)marginStart=dp(10)})
        }
        add(launches,17)
    }

    private fun settings()=with(screen){
        val index=mutableListOf<SearchHit>()
        for(name in listOf("زبان گفتار","شروع ضبط","توقف با سکوت","درج متن","بعد از دیکته")){
            index.add(SearchHit("دیکته",name,""){
                startActivity(Intent(this@Main,Main::class.java).putExtra("focusSetting",name))
            })
        }
        try{
            for(page in sections+"ترجمهٔ آفلاین"){
                collect={name,aliases->
                    index.add(SearchHit(page,name,aliases){
                        startActivity(Intent(this@Main,Main::class.java).putExtra("page",page).putExtra("focusSetting",name))
                    })
                }
                if(page=="ترجمهٔ آفلاین")translateSettings() else details(page)
            }
        }finally{collect=null}
        search("جست‌وجو در تنظیمات",index){
            categories()
        }
    }
    private fun categories()=with(screen){
        modelSummary=rowItem("مدل‌های گفتار"," ",null){open("مدل‌های گفتار")}
        keywords("زبان دانلود حذف")
        item("ترجمهٔ آفلاین"){open("ترجمهٔ آفلاین")}
        sections.forEachIndexed{i,title->
            when(i){
                0->section("گفتار")
                2->section("تبدیل به متن")
                8->section("داده‌های روی گوشی")
            }
            item(title){open(title)}
            keywords(listOf("کاهش نویز فرمان صوتی صدا","زبان ترکیبی مخفف برند","لحن رسمی محاوره‌ای سبک","املای فارسی نیم‌فاصله اصلاح","ویرگول نقطه علامت سوال","رقم عدد پول تومان","تقویم زمان اندازه","ریاضی معادله فرمول","واژه نامه املا","حافظه بازیابی حذف آخرین متن")[i])
        }
        section("راهنما و دسترسی")
        item("میکروفون شناور"){
            ask("میکروفون شناور","در تنظیمات دسترس‌پذیری، «میکروفون شناور tinyASR» را روشن کنید.","دسترس‌پذیری"){
                startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
        item("راهنمای دیکته"){open("راهنمای دیکته")}
        item("کیبوردهای فعال"){startActivity(Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS))}
        item("مجوز میکروفون"){permissionsPage()}
        item("tinyASR  1.6.2  ·  GPL 3.0+") {
            AlertDialog.Builder(this@Main).setTitle("tinyASR").setMessage(assets.open("LICENSE.txt").bufferedReader().use{it.readText()}).show().polish()
        }
    }

    private fun details(title:String)=with(screen){
        when(title){
            "مدل‌های گفتار"->modelSettings()
            "ترجمهٔ آفلاین"->{translationSelection=currentLanguage();translateSettings()}
            "راهنمای دیکته"->{
                section("شروع")
                note("در صفحهٔ اصلی، دسترسی میکروفون را بدهید. کیبورد tinyASR را در تنظیمات اندروید فعال و از فهرست کیبوردها انتخاب کنید.")
                section("آزمایش دیکته")
                note("کادر دیکته را لمس کنید. در حالت خودکار با باز شدن کیبورد ضبط شروع می‌شود. در حالت لمسی، برای شروع و پایان یک بار روی میکروفون بزنید.")
                section("نگه داشتن")
                note("میکروفون را تا پایان جمله نگه دارید. با رها کردن آن، ضبط تمام می‌شود. در این حالت سکوت ضبط را متوقف نمی‌کند.")
                section("زمان درج متن")
                note("برای دیدن واژه‌ها حین صحبت، «زنده با اصلاح نهایی» را انتخاب کنید. صدای داخلی، فرمان‌های صوتی و تشخیص هوشمند فرمول می‌توانند درج متن را به پایان ضبط موکول کنند.")
                section("ذخیرهٔ صدا")
                note("دیکتهٔ کیبورد فایل صوتی نمی‌سازد. در بخش جلسات، فایل صوتی و متن روی گوشی ذخیره می‌شوند.")
            }
            sections[0]->{
                option("کاهش نویز","noise",default=1,enabled=choice("audioInput")!=1)
                option("فرمان‌های صوتی","voiceCommands",default=1)

            }
            sections[1]->{
                section("تشخیص دو زبان")
                val toggles=listOf("فعال","غیرفعال")
                option("تشخیص ترکیبی خودکار (آزمایشی)","mix2",toggles,1)
                option("انگلیسی در حالت فارسی","mix0",toggles,1)
                option("فارسی در حالت انگلیسی","mix1",toggles,1)
                option("نام نرم‌افزار و برند","brands",toggles)
                option("مخفف‌های انگلیسی","abbr",toggles)
                option("واژه‌نامه تخصصی","terms",toggles)
                option("نشانگر زبان","indicator",toggles)
                option("نگارش اصطلاحات انگلیسی","style",listOf("هوشمند","ترجیح انگلیسی","ترجیح فارسی"))
                option("اولویت پردازش زندهٔ دوزبانه","effort",listOf("سرعت","متعادل","دقت"),1)
            }
            sections[2]->{
                val styleSwitch=listOf("فعال","غیرفعال")
                option("سبک پیش‌فرض","writingStyle",styles)
                option("رسمی‌سازی","formalLevel",listOf("سبک","استاندارد","پیشرفته"),1)
                option("انتخاب هوشمند","fallbackStyle",styles,2)
                option("نمایش دکمه سبک","showStyle",styleSwitch)
                option("حفظ آخرین انتخاب","rememberStyle",styleSwitch)
                option("تشخیص از برنامه","byApp",styleSwitch)
                option("تشخیص از گفتار","styleCues",styleSwitch)
                option("رسمی به محاوره‌ای","reverseStyle",styleSwitch,1)
                option("تغییر هنگام ضبط","duringStyle",listOf("جمله بعد","کل دیکته","ضبط بعد"))
                option("پیشنهاد تغییر متن","suggestStyle",styleSwitch)
                option("نمایش پیش‌نمایش","stylePreview",styleSwitch)
                item("واژه‌نامه و استثناهای سبک"){dictionary(this@Main)}
                item("آزمایش سبک نگارش"){styleDemo(this@Main)}
            }
            sections[3]->{
                option("سطح اصلاح","writingLevel",listOf("محافظه‌کارانه","استاندارد","پیشرفته"),1)
                writingOptions.forEachIndexed{i,name->option(name,"writing$i",default=if(i>=10)1 else 0)}
                item("واژه‌نامه و استثناهای نگارشی"){dictionary(this@Main)}
                item("آزمایش نگارش فارسی"){writingDemo(this@Main)}
                item("بازنشانی تنظیمات نگارش"){
                    ask("بازنشانی نگارش","گزینه‌های نگارش فارسی به حالت اولیه برگردند؟","بازنشانی"){
                    prefs.edit().apply{
                        writingOptions.indices.forEach{remove("writing$it")}
                        remove("writingLevel")
                    }.apply()
                    screen.update()
                    }
                }
            }
            sections[4]->punctuationSettings(screen)
            sections[5]->{
                val yesNo=listOf("فعال","غیرفعال")
                option("تبدیل گفتار به رقم","num",yesNo)
                option("فرمان صوتی اعداد","numberCommands",yesNo,1)
                option("فاصله‌گذاری موبایل","mobileGroups",yesNo,1)
                option("نوع رقم","digits",listOf("هوشمند","فارسی","انگلیسی"))
                option("جداسازی هزارگان","group",yesNo)
                option("نمایش مبلغ","money",listOf("فقط عدد","فقط حروف","عدد و حروف","حروف و عدد"))
                option("تبدیل تومن به تومان","toman",yesNo,1)
                option("رقم انگلیسی بانکی","bankDigits",yesNo,1)
                option("گروه چهارتایی کارت","cardGroups",yesNo)
                option("تاریخ و ساعت","dateTime",yesNo)
                item("آزمایش تبدیل اعداد"){writingDemo(this@Main,true)}
            }
            sections[6]->measureSettings(screen)
            sections[7]->formulaSettings(screen)
            sections[8]->{
                option("یادگیری از اصلاحات","learnEdits",default=1)
                option("اعمال املای آموخته‌شده","useEdits")
                item("مدیریت املای آموخته‌شده"){manageLearning(this@Main)}
            }
            sections[9]->{
                option("بازیابی آخرین دیکته","recovery")
                option("مدت نگهداری","ttl",listOf("۱ دقیقه","۵ دقیقه","۱۵ دقیقه","۳۰ دقیقه","۱ ساعت"),2)
                option("پیشنهاد خودکار","suggest")
                option("نگهداری دیکتهٔ موفق","keep")
                item("پاک کردن دیکتهٔ ذخیره‌شده"){
                    DictationRecoveryManager.clear()
                    Toast.makeText(this@Main,"حافظهٔ بازیابی پاک شد",Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    override fun onWindowFocusChanged(focused:Boolean){
        super.onWindowFocusChanged(focused)
        if(focused)updateSetup()
    }

    override fun onResume(){
        super.onResume()
        updateSetup()
        if(translationSelection!=null && translationSelection!=currentLanguage()){recreate();return}
        updateLanguage()
        modelSummary?.text=activeModels().flatMap{codes(it)}.filter{it!="auto"}.distinct().joinToString("، ",limit=5){languageName(it)}
        screen.update()
    }
    override fun onStart(){
        super.onStart()
        prefs.registerOnSharedPreferenceChangeListener(changes)
    }
    override fun onStop(){
        prefs.unregisterOnSharedPreferenceChangeListener(changes)
        super.onStop()
    }
}
