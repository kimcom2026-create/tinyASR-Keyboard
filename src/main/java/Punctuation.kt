package io.tiny.voice

import android.app.*
import android.content.*
import android.widget.*

private val commands=("""
نقطه|.
ویرگول|،
کاما|،
نقطه ویرگول|؛
سمی کالن|؛
دونقطه|:
دو نقطه|:
علامت سؤال|؟
علامت تعجب|!
سه‌نقطه|…
علامت سؤال و تعجب|؟!
پرانتز باز|(
باز پرانتز|(
پرانتز بسته|)
بستن پرانتز|)
گیومه باز|«
باز کردن گیومه|«
گیومه بسته|»
بستن گیومه|»
کروشه باز|[
کروشه بسته|]
آکولاد باز|{
آکولاد بسته|}
خط تیره|–
خط تیره بلند|—
خط اتصال|-
اسلش|/
بک اسلش|\
ستاره|*
علامت درصد|٪
علامت مساوی|=
علامت مثبت|+
علامت منفی|−
علامت ضرب|×
علامت تقسیم|÷
خط جدید|LINE
برو به خط بعد|LINE
برو به خط بعدی|LINE
برو خط بعدی|LINE
سطر بعد|LINE
سطر بعدی|LINE
برو سطر بعد|LINE
خط بعد|LINE
خط بعدی|LINE
برو خط بعد|LINE
سطر جدید|LINE
پاراگراف جدید|PAR
پاراگراف بعد|PAR
برو پاراگراف بعد|PAR
برو به پاراگراف بعد|PAR
برو به پاراگراف بعدی|PAR
پاراگراف بعدی|PAR
یک خط خالی|PAR
period|.
full stop|.
comma|,
question mark|?
exclamation mark|!
colon|:
semicolon|;
open parenthesis|(
close parenthesis|)
open quote|“
close quote|”
open bracket|[
close bracket|]
new line|LINE
new paragraph|PAR
dash|—
hyphen|-
slash|/
backslash|\
ellipsis|…
علامت سوال|؟
علامت سوال و تعجب|؟!
نقطه‌ویرگول|؛
سه نقطه|…
پرانتز را ببند|)
گیومه را ببند|»
""").trim().lines().associate{it.substringBefore('|') to when(val mark=it.substringAfter('|')){
    "LINE"->"\n"
    "PAR"->"\n\n"
    else->mark
}}

private val commandPattern=Regex("""(?<![\p{L}\p{N}‌])(?:(بنویس (?:کلمه|عبارت)|درج|insert|write literally) +)?("""+
    commands.keys.sortedByDescending{it.length}.joinToString("|"){Regex.escape(it)}+""")(?![\p{L}\p{N}‌])""",RegexOption.IGNORE_CASE)
private val guarded=Regex("""(?m)^\h*(?:fun |val |class |const |SELECT |import |def |//).*|`[^`]*(?:`|$)|(?:https?://|www\.|[A-Za-z]:\\|/)[^\s]+|[\w.+-]+@[\w.-]+|[\p{L}\d_-]+(?:[./:٫٬][\p{L}\d_-]+)+|[@#][\p{L}\d_]+""")
private val question=Regex("""^(?:آیا|چرا|چطور|چطوری|چگونه|کجا|کی|چند|کدام|چه زمانی|چه خبر|مگر|مگه|can you|could you|where|when|why|what|how|is it|are you|do you)(?![\p{L}\p{N}‌])""",RegexOption.IGNORE_CASE)
private val spokenQuestion=Regex("""(?:می‌?تونی|می‌?تونید|میشه|می‌شه|خوبی|میای|می‌آیی|می‌آیید|داری|دارید|رسیدی|آماده‌اید|چنده|کجاست|کجایی)[؟?.!]*$""")
private val indirect=Regex("""^(?:نمی‌?دانم|نمی‌?دونم|باید ببینیم|او پرسید|پرسیدم|مشخص نیست|بررسی کنید|لطفاً بررسی|می‌?خواهم بدانم|می‌?خوام بدونم|I wonder|I don't know)(?![\p{L}\p{N}‌])""",RegexOption.IGNORE_CASE)
private val lastMark=Regex("""[.،,؛;:!؟?…]+(?=[»”)}\]]*\s*$)""")
private val fixes=mapOf("حذف آخرین علامت" to "","نقطه را حذف کن" to "","تبدیل به علامت سؤال" to "؟","تبدیل به علامت سوال" to "؟","تبدیل به علامت تعجب" to "!","به جای نقطه ویرگول بگذار" to "،")
fun changeMark(text:String,mark:String):String?{
    val m=lastMark.find(text)?:return null
    if(m.range.first==0||text.substring(0,m.range.first).endsWith("://"))return null
    return text.replaceRange(m.range,mark)
}

class Punctuation(c:Context,type:Int=1){
    private val mode=c.choice("punct")
    private val voice=c.choice("punctVoice",1)
    private val lang=c.choice("punctLang")
    private val quotes=c.choice("punctQuote")
    private val enabled=c.choice("punctCommands")==0
    private val english=c.choice("punctEn",1)==0
    private val fa=c.choice("punctFa")==0
    private val spacing=c.choice("punctSpace")==0
    private val dedup=c.choice("punctRepeat")==0
    private val ask=c.choice("punctAsk")==0
    private val period=c.choice("punctPeriod")==0
    private val comma=c.choice("punctComma")==0
    private val colon=c.choice("punctColon")==0
    private val paragraphs=c.choice("punctPara",1)==0
    private val sensitivity=c.choice("punctPause",1)
    private val balance=c.choice("punctPair",1)==0
    private val active=mode!=3&&type and 15==1&&type and 4080 !in listOf(16,32,48,128,144,208,224)
    private fun persian(s:String)=when(lang){
        1->true
        2->false
        else->s.lastOrNull{it.isLetter()}?.let{it in 'آ'..'ی'}?:true
    }
    private fun local(mark:String,p:Boolean)=when(mark){
        "،",","->if(p)"،" else ","
        "؟","?"->if(p)"؟" else "?"
        "؛",";"->if(p)"؛" else ";"
        "٪","%"->if(p)"٪" else "%"
        "«","“"->when(quotes){3->"\"";2->"“";1->"«";else->if(p)"«" else "“"}
        "»","”"->when(quotes){3->"\"";2->"”";1->"»";else->if(p)"»" else "”"}
        else->mark
    }
    fun possibleCorrection(raw:String):Boolean{
        val candidate=raw.trim().trimEnd('.','؟','!')
        return active&&enabled&&fa&&fixes.keys.any{it.startsWith(candidate)}
    }
    fun correction(raw:String):String?{
        if(!active||!enabled||!fa)return null
        return fixes[raw.trim().trimEnd('.','؟','!')]
    }
    private val pauses=mutableListOf<String>()
    fun observe(text:String,ms:Int){
        if(!active||mode!=0||!comma||ms<listOf(1100,750,450)[sensitivity])return
        val prefix=text.trimEnd()
        if(prefix.length<8||prefix.lastOrNull()?.isLetter()!=true||prefix.endsWith(" و")||prefix.endsWith(" که"))return
        if(pauses.lastOrNull()!=prefix&&pauses.size<128)pauses.add(prefix)
    }
    fun boundaries(raw:String):String{
        if(pauses.isEmpty())return raw
        val result=StringBuilder(raw)
        for(p in pauses.asReversed()){
            if(raw.startsWith(p)&&raw.getOrNull(p.length)==' '&&raw.substring(p.length+1).contains(Regex("""^(?:اما |ولی |با این حال |سپس |در نتیجه |از سوی دیگر )"""))){
                result.insert(p.length,local("،",persian(p)))
            }
        }
        return result.toString()
    }
    fun prepare(raw:String):String{
        if(!active||!enabled)return raw
        val out=StringBuilder()
        var start=0
        for(m in guarded.findAll(raw)){
            out.append(commandText(raw.substring(start,m.range.first)))
            out.append(m.value)
            start=m.range.last+1
        }
        return out.append(commandText(raw.substring(start))).toString()
    }
    private fun commandText(s:String):String{
        val out=StringBuilder()
        var start=0
        for(m in commandPattern.findAll(s)){
            val prefix=m.groupValues[1].lowercase()
            val key=m.groupValues[2].lowercase()
            val tail=s.substring(m.range.last+1,minOf(s.length,m.range.last+65)).trimStart()
            if(key.first().isASCII()&&!english||!key.first().isASCII()&&!fa)continue
            val literal=prefix.startsWith("بنویس")||prefix=="write literally"
            if(prefix.isEmpty()){
                if(voice==2)continue
                val breakCommand=commands[key] in listOf("\n","\n\n")
                if(voice==1 && breakCommand){
                    // Continuing dictation must not undo an already recognized break.
                    val before=s.substring(0,m.range.first)
                    if(Regex("""(?:^|\s)(?:عبارت|معنی|درباره|در|از|روی|به|متن|محتوای)\s*$""").containsMatchIn(before))continue
                    if(Regex("""^(?:را|رو|چیست|یعنی|است|بود|نوشته|بخوان)(?![\p{L}\p{N}‌])""").containsMatchIn(tail))continue
                }
                if(voice==1 && !breakCommand){
                    if(key in listOf("دو نقطه","دونقطه","سه نقطه","سه‌نقطه")&&tail.isNotBlank())continue
                    if(key in listOf("نقطه","کاما","ستاره","اسلش","خط تیره","period","colon","dash","slash","hyphen","comma","ellipsis"))continue
                    if(Regex("""(?:واژه|کلمه|عبارت|نام|معنی|کاربرد|جای|یک|این|دو|سه|از|درباره|علامت|نشانه)\s*$""").containsMatchIn(s.substring(0,m.range.first)))continue
                    if(Regex("""^(?:است|بود|دارد|را|رو|چیست|یعنی|بگذار|نویسی|در|برای|به|و|گذاری|می‌شود|گذاشتن)(?![\p{L}\p{N}‌])""").containsMatchIn(tail))continue
                    if(m.range.first==0&&tail.any{it.isLetter()}&&commands[key] !in listOf("(","«","“","[","{"))continue
                }
            }
            out.append(s,start,m.range.first)
            val symbol=commands.getValue(key)
            if(literal)out.append(m.groupValues[2])
            else{
                while(out.lastOrNull()==' ')out.deleteCharAt(out.lastIndex)
                val p=if(lang==0&&key.first().isASCII())false else persian(out.takeLast(96).toString())
                val sign=local(symbol,p)
                if(sign in listOf("/","\\","-")&&out.lastOrNull()==' ')out.deleteCharAt(out.lastIndex)
                if(sign in listOf("«","“","(","[","{")&&out.isNotEmpty()&&!out.last().isWhitespace())out.append(' ')
                if(sign in listOf(".","؟","?","!","؟!","،",",",":","؛",";","…")&&out.lastOrNull() in listOf('.',',','،','؟','?','!','؛',';',':'))out.deleteCharAt(out.lastIndex)
                out.append(sign)
            }
            start=m.range.last+1
            if(!literal&&s.getOrNull(start) in listOf('.', '،',',','؟','?','!')&&s.getOrNull(start+1)?.isLetterOrDigit()!=true)start++
            if(!literal&&symbol in listOf("«","“","(","[","{","/","\\","-","\n","\n\n")){
                while(start<s.length&&s[start]==' ')start++
            }
        }
        return out.append(s.substring(start)).toString()
    }
    private fun Char.isASCII()=code<128
    fun finish(text:String,style:Int):String{
        if(!active||text.isBlank())return text
        if(text.trim() in commands.keys)return text
        val saved=mutableListOf<String>()
        val marker=generateSequence(0xE000){it+1}.takeWhile{it<=0xF8FF}.map{it.toChar()}.firstOrNull{it !in text}?:return text
        var value=guarded.replace(text){m->
            val body=m.value.trimEnd('.','،',',','!','؟','؛')
            saved.add(body)
            "$marker${saved.lastIndex}$marker"+m.value.drop(body.length)
        }
        if(mode<2){
            val lines=value.split(10.toChar())
            value=lines.mapIndexed{lineIndex,line->
                var v=line
                if(mode==0){
                    if(style==2&&ask)v=v.replace(Regex("""(چه خبر|خوبی|چطوری|می‌?تونی بیای|بررسی کنی) +(?=اگه |اگر |می‌?خواستم |فردا |چه خبر )"""),"$1؟ ")
                    if(style==2&&comma)v=v.replace(Regex("""((?:اگه|اگر) +(?:نمی‌?تونی|نمی‌?شه|مشکلی نداشتن)) +"""),"$1، ")
                    if(period)v=v.replace(Regex("""(اشکالی نداره|مشکلی نیست) +فقط """),"$1. فقط ")
                    if(paragraphs&&style==1)v=v.replace(Regex("""^(با سلام و احترام|سلام و عرض ادب) +(?=\S)"""),"$1\n\n")
                        .replace(Regex("""(?<=\S) +(?=خواهشمند است|با تشکر و احترام)""")){if(v.substring(0,it.range.first).last() in ".؟!")"\n\n" else ".\n\n"}
                    if(colon)v=v.replace(Regex("""(به شرح زیر است|موارد زیر مشاهده شد|عبارت‌اند از|عبارتند از|پیوست‌ها عبارتند از) +(?=\S)"""),"$1: ")
                    if(comma)v=v.replace(Regex("""(?<!\S)(سلام) +(?=خوبی|چطوری)"""),"$1، ")
                        .replace(Regex("""(به استحضار می‌رساند|به اطلاع می‌رساند|با این حال|در نتیجه|به همین دلیل|از سوی دیگر|در واقع|سلام)(?= (?:خوبی|با توجه|این|لطفاً|من|برای|باید|امروز|به))"""),"$1، ")
                        .replace(Regex(""" +(?=اما |ولی |با این حال )""")){if(v.getOrNull(it.range.first-1)?.let{ch->ch in ".؟!،؛"}!=false)" " else "، "}
                    if(ask&&style==2)v=v.replace(Regex("""^(سلام[،,]? +)?خوبی +چه خبر(?= |$)"""),"$1خوبی؟ چه خبر؟")
                        .replace(Regex("""(بود|شد|است|کرد|شدند|کردند) +آیا """),"$1. آیا ")
                }
                val sentence=v.substringAfterLast('\n').substringAfterLast(". ").substringAfterLast("؟ ").substringAfterLast("، آیا ").trim()
                val isQuestion=ask&&!indirect.containsMatchIn(sentence)&&(question.containsMatchIn(sentence)||spokenQuestion.containsMatchIn(sentence)||v.contains("، آیا ")||sentence.startsWith("می‌تونی ")||sentence.startsWith("می‌تونید "))
                val trimmed=v.trimEnd()
                val suffix=v.drop(trimmed.length)
                when{
                    trimmed.isEmpty()||trimmed.last() in "!?؟…:؛،,;»”)]}«([{"->v
                    isQuestion->trimmed.removeSuffix(".")+local("؟",persian(trimmed))+suffix
                    lineIndex==lines.lastIndex&&period&&trimmed.last().isLetterOrDigit()&&trimmed.split(' ').size>=2&&trimmed.last()!=marker&&trimmed.any{it.isLetter()}->"$trimmed.$suffix"
                    else->v
                }
            }.joinToString("\n")
        }
        if(mode<2)value=value.replace(Regex("""([\p{L}])[?,;،؛؟]""")){m->
            m.groupValues[1]+local(m.value.last().toString(),persian(m.groupValues[1]))
        }
        if(dedup)value=value.replace(Regex("""([،,؛;؟?:!])\1+"""),"$1").replace(Regex("""(?<!\.)\.\.(?!\.)"""),".")
        if(spacing)value=value.replace(Regex(""" +([،,؛;؟?!:.٪%»”)}\]])"""),"$1")
            .replace(Regex("""([«“({\[]) +"""),"$1")
            .replace(Regex("""([،؛؟!,;:])(?=[\p{L}])"""),"$1 ")
            .replace(Regex(""" +\n *"""),"\n")
        if(balance){
            val stack=mutableListOf<Char>()
            val pairs=mapOf('«' to '»','“' to '”','(' to ')','[' to ']','{' to '}')
            for(ch in value)if(ch in pairs)stack.add(pairs.getValue(ch)) else if(stack.lastOrNull()==ch)stack.removeAt(stack.lastIndex)
            value+=stack.asReversed().joinToString("")
        }
        return Regex("$marker([0-9]+)$marker").replace(value){saved[it.groupValues[1].toInt()]}
    }
}

internal fun punctuationSettings(screen:Screen)=with(screen){
    val a=host
    val u=ui
    option("نشانه‌گذاری","punct",listOf("هوشمند","ساده","فقط فرمان صوتی","غیرفعال"))
    option("تشخیص فرمان","punctVoice",listOf("طبیعی","هوشمند","فقط با درج"),1)
    option("حساسیت به مکث","punctPause",listOf("کم","متعادل","زیاد"),1)
    option("زبان علائم","punctLang",listOf("خودکار","فارسی","English"))
    option("گیومه","punctQuote",listOf("خودکار","« »","“ ”","\" \""))
    option("فرمان صوتی","punctCommands")
    option("فرمان فارسی","punctFa")
    option("فرمان انگلیسی","punctEn",default=1)
    option("نقطه","punctPeriod")
    option("ویرگول","punctComma")
    option("پرسش","punctAsk")
    option("دونقطه","punctColon")
    option("فاصله‌گذاری","punctSpace")
    option("حذف علائم تکراری","punctRepeat")
    option("تکمیل علائم جفتی","punctPair",default=1)
    option("پاراگراف‌بندی نامه","punctPara",default=1)
    option("ابزار سریع علائم","punctTools")
    item("آزمایش نشانه‌گذاری"){
        val form=u.row(true)
        val input=EditText(a).apply{isSaveEnabled=false;maxLines=5;setText("سلام درج ویرگول خوبی درج علامت سؤال درج خط جدید آیا گزارش آماده است")}
        val output=u.label("").apply{isSaveEnabled=false;background=u.round(u.tint);visibility=android.view.View.GONE}
        form.addView(input,-1,-2)
        form.addView(u.key("مشاهده نتیجه"){
            val raw=input.text.toString()
            Thread{
                val result=StyleEngine(a).format(raw,0)
                a.runOnUiThread{output.text=result;output.visibility=android.view.View.VISIBLE}
            }.start()
        },-1,a.dp(48))
        form.addView(output,-1,-2)
        AlertDialog.Builder(a).heading("آزمایش نشانه‌گذاری").setView(ScrollView(a).apply{addView(form)}).setPositiveButton("بستن",null).show().polish()
    }
}
