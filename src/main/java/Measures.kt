package io.tiny.voice

import android.app.*
import android.content.*
import android.icu.util.Calendar
import android.icu.util.ULocale
import android.widget.*
import java.util.Locale

private val months="فروردین اردیبهشت خرداد تیر مرداد شهریور مهر آبان آذر دی بهمن اسفند ژانویه فوریه مارس آوریل مه ژوئن ژوئیه اوت سپتامبر اکتبر نوامبر دسامبر".split(" ")
private val weekdays="یکشنبه دوشنبه سه‌شنبه چهارشنبه پنجشنبه جمعه شنبه".split(" ")
private val units=mapOf(
    "متر مربع" to "m²","مترمربع" to "m²","متر مکعب" to "m³","مترمکعب" to "m³",
    "متر مکعب بر ثانیه" to "m³/s","متر بر مجذور ثانیه" to "m/s²","متر بر ثانیه" to "m/s",
    "کیلومتر بر ساعت" to "km/h","لیتر بر ثانیه" to "L/s","کیلوگرم بر متر مکعب" to "kg/m³",
    "کیلوگرم بر متر مربع" to "kg/m²","کیلو نیوتن بر متر مربع" to "kN/m²","کیلونیوتن بر متر مربع" to "kN/m²",
    "کیلونیوتن متر" to "kN·m","متر طول" to "m","کیلومتر" to "km","متر" to "m",
    "سانتی‌متر" to "cm","سانتی متر" to "cm","میلی‌متر" to "mm","میلی متر" to "mm",
    "سانتی‌متر مربع" to "cm²","میلی‌متر مربع" to "mm²","سانتی‌متر مکعب" to "cm³",
    "میکرومتر" to "µm","نانومتر" to "nm","هکتار" to "ha","لیتر" to "L","میلی‌لیتر" to "mL",
    "گرم" to "g","کیلوگرم" to "kg","میلی‌گرم" to "mg","تن" to "t","پاسکال" to "Pa",
    "کیلوپاسکال" to "kPa","مگاپاسکال" to "MPa","مگا پاسکال" to "MPa","گیگاپاسکال" to "GPa",
    "نیوتن" to "N","کیلو نیوتن" to "kN","کیلونیوتن" to "kN","درجه سانتی‌گراد" to "°C",
    "درجه سانتی گراد" to "°C","درجه سلسیوس" to "°C","درجه فارنهایت" to "°F",
    "ولت" to "V","آمپر" to "A","وات" to "W","کیلووات" to "kW","اهم" to "Ω","هرتز" to "Hz",
    "مگاهرتز" to "MHz","گیگاهرتز" to "GHz","گیگابایت" to "GB","مگابایت" to "MB",
    "ترابایت" to "TB","کیلوبایت" to "KB","مگابیت بر ثانیه" to "Mb/s","اینچ" to "in","فوت" to "ft"
)
private const val digit="[0-9۰-۹]"
private const val number="[+−-]?[0-9۰-۹٬,]+(?:[٫.][0-9۰-۹]+)?"
private val amount=Regex("""(?<![\p{L}\p{N}_/.])((?:$number × )*$number) (""" +units.keys.sortedByDescending{it.length}.joinToString("|"){Regex.escape(it)}+""")(?![\p{L}‌/])""")
private val durationPattern=Regex("""(?<![\p{N}:٫.])($digit+) ساعت و (?:(نیم|ربع)|($digit{1,2}) دقیقه(?: و ($digit{1,2}) ثانیه)?)""")
private val minuteDuration=Regex("""(?<![\p{N}:٫.])($digit{1,2}) دقیقه و ($digit{1,2}) ثانیه""")
private val angle=Regex("""($number) درجه و ($digit{1,2}) دقیقه(?: و ($number) ثانیه)?""")
private val calendarPattern=Regex("""(?<![\p{L}\p{N}/._-])($digit{4})/($digit{1,2})/($digit{1,2})(?![\p{L}\p{N}/._-])""")
private val timePattern=Regex("""(?<![\d:])($digit{1,2}):($digit{2})(:$digit{2})?(?: (صبح|ظهر|عصر|شب|بعدازظهر))?(?![\d:])""")
private fun String.ascii()=map{if(it in '۰'..'۹')'0'+(it-'۰') else it}.joinToString("").replace('٫','.').replace('٬',',')
private fun String.localDigits(english:Boolean)=if(english)ascii() else map{if(it in '0'..'9')'۰'+(it-'0') else it}.joinToString("")
private fun calendar(western:Boolean)=Calendar.getInstance(ULocale(if(western)"en@calendar=gregorian" else "fa_IR@calendar=persian"))
private fun Int.padded()=toString().padStart(2,'0')

class Measures(private val c:Context){
    private val date=c.choice("dateTime")==0&&c.choice("dates")==0
    private val time=c.choice("dateTime")==0&&c.choice("times")==0
    private val engineering=c.choice("engineering",1)==0
    private val unitMode=if(engineering)1 else c.choice("unitMode")
    private val digits=c.choice("digits")
    private val dateMode=c.choice("dateMode")
    private val calendarMode=c.choice("calendarMode")
    private val clockMode=c.choice("clockMode")
    private val enabled=c.choice("measures")==0
    private fun display(cal:Calendar,western:Boolean,mode:Int=dateMode):String{
        val year=cal.get(Calendar.YEAR)
        val month=cal.get(Calendar.MONTH)
        val day=cal.get(Calendar.DAY_OF_MONTH)
        val name=months[month+if(western)12 else 0]
        val weekday=weekdays[cal.get(Calendar.DAY_OF_WEEK)-1]
        val numeric="$year/${(month+1).padded()}/${day.padded()}"
        return when(mode){
            1->numeric.replace('/','-')
            2->numeric.replace('/','.')
            3->"$day $name $year"
            4->"$day $name"+(if(western)" " else "ماه ")+year
            5->"$weekday $day $name $year"
            6->"$weekday $numeric"
            else->numeric
        }.localDigits(digits==2||western&&digits==0)
    }
    fun now(kind:Int,delta:Int=0,western:Boolean=false):String{
        val useWestern=western||calendarMode==2
        val cal=calendar(useWestern)
        cal.add(Calendar.DATE,delta)
        val today=display(cal,useWestern)
        val clock=(cal.get(Calendar.HOUR_OF_DAY).padded()+":"+cal.get(Calendar.MINUTE).padded()).localDigits(digits==2)
        return when(kind){1->clock;2->"$today – $clock";3->weekdays[cal.get(Calendar.DAY_OF_WEEK)-1];else->today}
    }
    fun format(input:String,end:Boolean):String{
        if(end&&c.choice("dateCommands",1)==0){
            val cmd=input.trim().trimEnd('.','!','؟')
            when(cmd){
                "درج تاریخ امروز","درج تاریخ شمسی"->if(date)return now(0)
                "درج تاریخ فردا"->if(date)return now(0,1)
                "درج تاریخ دیروز"->if(date)return now(0,-1)
                "درج تاریخ میلادی"->if(date)return now(0,0,true)
                "درج ساعت فعلی"->if(time)return now(1)
                "درج تاریخ و ساعت"->if(date&&time)return now(2)
                "درج روز هفته"->if(date)return now(3)
            }
        }
        var result=input
        if(date){
            result=calendarPattern.replace(result){m->
                val before=input.substring(maxOf(0,m.range.first-28),m.range.first)
                if(Regex("""(?:شماره|کد|شناسه|پلاک)(?: [^ ]+)? $""").containsMatchIn(before))return@replace m.value
                val y=m.groupValues[1].ascii().toInt()
                val western=y>=1700
                val cal=calendar(western)
                cal.clear();cal.isLenient=false
                cal.set(y,m.groupValues[2].ascii().toInt()-1,m.groupValues[3].ascii().toInt(),12,0)
                runCatching{
                    val instant=cal.timeInMillis
                    val other=calendar(!western).apply{timeInMillis=instant}
                    val primary=display(cal,western)
                    when(calendarMode){
                        1->if(western)display(other,false) else primary
                        2->if(western)primary else display(other,true)
                        3->primary+" ("+display(other,!western)+")"
                        else->primary
                    }
                }.getOrDefault(m.value)
            }
            if(end&&c.choice("relative",1)==0){
                result=Regex("""(?<![\p{L}‌])(پس‌فردا|پریروز|دیروز|امروز|فردا)(?![\p{L}‌])""").replace(result){
                    now(0,when(it.value){"پس‌فردا"->2;"پریروز"->-2;"دیروز"->-1;"فردا"->1;else->0})
                }
            }
        }
        if(time&&clockMode!=0)result=timePattern.replace(result){m->
            val h=m.groupValues[1].ascii().toInt()
            if(h>23||m.groupValues[2].ascii().toInt()>59)return@replace m.value
            val hour=if(clockMode==1)(h+11)%12+1 else h
            (hour.padded()+":"+m.groupValues[2]+m.groupValues[3]+if(clockMode==1)if(h<12)" ق.ظ" else " ب.ظ" else "").localDigits(digits==2)
        }
        if(time&&c.choice("durationMode")!=0){
            result=durationPattern.replace(result){m->
                val minutes=when(m.groupValues[2]){"نیم"->30;"ربع"->15;else->m.groupValues[3].ascii().toInt()}
                val seconds=m.groupValues[4].ascii().toIntOrNull()?:0
                if(minutes>59||seconds>59)m.value else (m.groupValues[1].ascii().padStart(2,'0')+":"+minutes.padded()+":"+seconds.padded()).localDigits(digits==2)
            }
            val source=result
            result=minuteDuration.replace(source){m->
                val before=source.substring(maxOf(0,m.range.first-18),m.range.first)
                val minutes=m.groupValues[1].ascii().toInt()
                val seconds=m.groupValues[2].ascii().toInt()
                if(before.endsWith("درجه و ")||minutes>59||seconds>59)m.value else ("00:"+minutes.padded()+":"+seconds.padded()).localDigits(digits==2)
            }
        }
        if(!enabled)return result
        val scientific=unitMode==1||unitMode==2&&result.contains(Regex("مهندس|بتن|ستون|فونداسیون|برداشت|تراز|زاویه|میلگرد|مقاومت"))
        if(scientific){
            result=angle.replace(result){m->
                val seconds=m.groupValues[3].ascii()
                if(m.groupValues[2].ascii().toInt()>59||(seconds.toBigDecimalOrNull()?:java.math.BigDecimal.ZERO)>=java.math.BigDecimal(60))m.value
                else m.groupValues[1].ascii()+"°"+m.groupValues[2].ascii()+"′"+if(seconds.isEmpty())"" else "$seconds″"
            }
        }
        result=amount.replace(result){m->
            val value=m.groupValues[1]
            val name=m.groupValues[2]
            val metric=value.ascii()+" "+units.getValue(name)
            val fa=value+" "+when(name){"متر مربع"->"مترمربع";"متر مکعب"->"مترمکعب";"سانتی متر"->"سانتی‌متر";"میلی متر"->"میلی‌متر";else->name}
            when{scientific->metric;unitMode==3->"$fa ($metric)";else->fa}
        }
        if(scientific)result=Regex("""میلگرد قطر ($number) mm""").replace(result){"میلگرد Ø"+it.groupValues[1]+" mm"}
        return result
    }
}

internal fun measureSettings(screen:Screen)=with(screen){
    val a=host
    option("حالت تخصصی مهندسی","engineering",default=1)
    option("تاریخ","dates")
    option("قالب تاریخ","dateMode",listOf("۱۴۰۵/۰۵/۱۲","۱۴۰۵-۰۵-۱۲","۱۴۰۵.۰۵.۱۲","۱۲ مرداد ۱۴۰۵","۱۲ مردادماه ۱۴۰۵","روز هفته و نام ماه","روز هفته و تاریخ عددی"))
    option("تقویم","calendarMode",listOf("تقویم گفتار","شمسی","میلادی","هر دو"))
    option("تشخیص سال کوتاه","shortYear",default=1)
    option("تبدیل امروز و فردا به تاریخ","relative",default=1)
    option("ساعت","times")
    option("نمایش ساعت","clockMode",listOf("۲۴ ساعته با قید زمان","۱۲ ساعته","۲۴ ساعته"))
    option("مدت‌زمان","durationMode",listOf("با نام واحد","ساعت، دقیقه، ثانیه"))
    option("واحدهای اندازه‌گیری","measures")
    option("نمایش واحد","unitMode",listOf("فارسی","علمی","هوشمند","فارسی و علمی"))
    option("فرمان صوتی درج تاریخ و ساعت","dateCommands",default=1)
    item("آزمایش تاریخ، ساعت و واحدها"){writingDemo(a,true,true)}
    item("بازنشانی تاریخ، ساعت و واحدها"){
        val keys=listOf("engineering", "dates", "dateMode", "calendarMode", "shortYear", "relative", "times", "clockMode", "durationMode", "measures", "unitMode", "dateCommands")
        a.prefs.edit().apply{keys.forEach{remove(it)}}.apply()
        a.recreate()
    }
}
