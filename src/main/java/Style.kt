package io.tiny.voice

import android.app.*
import android.content.*
import android.widget.*
import android.view.*
import android.view.inputmethod.EditorInfo

val styles=listOf("هوشمند","رسمی","محاوره‌ای","حفظ گفتار اصلی")
private val formal=buildMap<String,String>{
    for(line in """
واسه|برای
اگه|اگر
اینو|این را
اونو|آن را
اینارو|این‌ها را
اونارو|آن‌ها را
اون|آن
اونا|آن‌ها
همون|همان
همینجوری|همین‌طور
اینجوری|این‌گونه
اونجوری|آن‌گونه
چجوری|چگونه
خونه|خانه
ماشینشون|ماشینشان
کارمون|کارمان
پروژه‌هامون|پروژه‌هایمان
بشه|بشود
بکنه|بکند
بدین|بدهید
بگین|بگویید
بفرستین|بفرستید
بذارین|بگذارید
ببینین|ببینید
برام|برایم
برامون|برایمان
اطلاعتون|اطلاعتان
برسونم|برسانم
تموم|تمام
بدونم|بدانم
بگید|بگویید
بفرستن|بفرستند
بفرسته|بفرستد
بخوام|بخواهم
میخواستم|می‌خواستم
نمیخواستم|نمی‌خواستم
میخواستن|می‌خواستند
میدونستم|می‌دانستم
نمیدونستم|نمی‌دانستم
براتون|برایتان
""".trim().lines()){put(line.substringBefore('|'),line.substringAfter('|'))}
    for((stem,base) in listOf("خوا" to "خواه","تون" to "توان","دون" to "دان","ر" to "رو","گ" to "گوی","ش" to "شو","کن" to "کن","بین" to "بین","فرست" to "فرست","خون" to "خوان","گیر" to "گیر")){
        for((a,b) in listOf("م" to "م","ی" to "ی","ه" to "د","یم" to "یم","ید" to "ید","ین" to "ید","ن" to "ند")){
            for(prefix in listOf("می","نمی")){
                val target=prefix+"‌"+base+b
                put(prefix+"‌"+stem+a,target)
                put(prefix+stem+a,target)
                put("$prefix $stem$a",target)
            }
        }
    }
}
private val casual=buildMap{
    put("اگر","اگه");put("خانه","خونه");put("آن‌ها","اونا");put("چگونه","چطوری")
    formal.forEach{(key,value)->if(key.contains('‌')&&!key.endsWith("ین"))putIfAbsent(value,key)}
}
private val protectedStyle=Regex("""(?m)^.*(?:=|\bfun |\bclass |\breturn |\bval ).*$|«[^»]*(?:»|$)|“[^”]*(?:”|$)|"[^"]*(?:"|$)|`[^`]*(?:`|$)|\S*[@/#_=:\\]\S*|(?:https?://|www\.)\S+|[\p{L}\p{N}‌]+(?:\.[\p{L}\p{N}‌]+)+""")
private val tokenStyle=Regex("""[\p{L}\p{M}\p{N}‌]+""")
class StyleEngine(c:Context,editor:EditorInfo?=null){
    private val punctuation=Punctuation(c,editor?.inputType?:1)
    private val writing=Writing(c,editor?.inputType?:1)
    private val level=c.choice("formalLevel",1)
    private val reverse=c.choice("reverseStyle",1)==0
    private val fallback=c.choice("fallbackStyle",2)
    private val app=if(c.choice("byApp")==0)c.choice("styleApp."+editor?.packageName,0) else 0
    private val cues=c.choice("styleCues")==0
    private val field=editor?.inputType?.and(4080)
    private val custom=mutableMapOf<String,String>()
    init{
        if(c.choice("writing8")==0){
            val rows=org.json.JSONArray(c.prefs.getString("customWriting","[]"))
            for(i in 0 until rows.length()){
                val r=rows.getJSONObject(i)
                if(!r.getBoolean("on"))continue
                for(k in r.getString("keys").split('|')){
                    custom[k.trim()]=if(r.getInt("mode")==1)k.trim() else r.getString("target")
                }
            }
        }
    }
    fun resolve(raw:String,mode:Int):Int=when{
        mode!=0->mode
        app!=0->app
        field==32||field==48->1
        field==16||field==208->3
        cues&&listOf("با سلام و احترام","به استحضار","احتراماً","بدین وسیله","به اطلاع","خواهشمند","صورت وضعیت","پیمانکار").any{raw.contains(it)}->1
        cues&&listOf("میخوام","می‌خوام","خونه","رفیق","میتونی","می‌تونی","چطوری").any{raw.contains(it)}->2
        else->fallback
    }
    fun format(source:String,mode:Int):String{
        if(mode==3)return source
        val raw=punctuation.prepare(source)
        val style=resolve(raw,mode)
        if(style==3)return raw
        val out=StringBuilder()
        var start=0
        for(m in protectedStyle.findAll(raw)){
            out.append(convert(raw.substring(start,m.range.first),style))
            out.append(m.value)
            start=m.range.last+1
        }
        out.append(convert(raw.substring(start),style))
        return punctuation.finish(out.toString(),style)
    }
    private fun convert(s:String,style:Int):String{
        if(s.isBlank()||s.none{it in 'آ'..'ی'})return s
        val tokens=tokenStyle.findAll(s).toList()
        val out=StringBuilder()
        var pos=0
        var i=0
        while(i<tokens.size){
            val t=tokens[i]
            out.append(s,pos,t.range.first)
            val prev=tokens.getOrNull(i-1)?.value
            val next=tokens.getOrNull(i+1)
            val pair=if(next!=null&&next.range.first==t.range.last+2&&s[t.range.last+1]==' ')t.value+" "+next.value else ""
            val word=t.value
            val combined=custom[pair]?:when{
                pair in formal->if(style==1)formal[pair] else pair.replace(' ','‌')
                pair in listOf("خونه مون","فایل هات","پروژه هامون")->if(style==1)mapOf("خونه مون" to "خانه‌مان","فایل هات" to "فایل‌هایت","پروژه هامون" to "پروژه‌هایمان")[pair] else pair.replace(' ','‌')
                pair=="صورت وضعیت"->"صورت‌وضعیت"
                else->null
            }
            if(combined!=null&&word !in custom){out.append(combined);i++;pos=tokens[i].range.last+1;i++;continue}
            val value=custom[word]?:when{
                style==2&&reverse->casual[word]?:word
                style==2&&word in formal&&word.startsWith("می")&&word.length>2->"می‌"+word.drop(2).trimStart('‌')
                style==2&&word in formal&&word.startsWith("نمی")->"نمی‌"+word.drop(3).trimStart('‌')
                style==2->word
                word=="رو"&&prev!=null&&s.substring(tokens[i-1].range.last+1,t.range.first)==" "&&prev !in listOf("به","از","رو","پشت","روبرو","روی","زیر","بالا","این")&&next!=null&&next.value !in listOf("به","میز","زمین","دیوار","سر")->"را"
                word=="بهش"&&next?.value in listOf("گفتم","بگو","گفت","بگید")->"به او"
                word=="بهش"&&next?.value=="دست"->"به آن"
                word=="بهشون"&&next?.value in listOf("بگید","بگویید","گفتم")->"به ایشان"
                word=="بهت"&&next?.value in listOf("گفتم","گفت","میگم","می‌گم")->"به تو"
                word=="بهم"&&next?.value in listOf("بگو","بده","گفت","بدین")->"به من"
                word=="بیان"&&prev in listOf("فردا","امروز","اینجا")&&s.substring(0,t.range.first).contains(Regex("می‌?خوان "))->"بیایند"
                word=="ولی"&&level==2->"اما"
                word=="هم"&&level==2&&prev=="رو"->"نیز"
                else->formal[word]?:word
            }
            out.append(value)
            pos=t.range.last+1;i++
        }
        var result=out.append(s.substring(pos)).toString()
        if(style==1&&level>0){
            result=result.replace("می‌خواهم بدانم فردا می‌توانید","می‌خواهم بدانم آیا فردا می‌توانید")
                .replace("تمام نکرده نمی‌توانیم","تمام نکرده است، نمی‌توانیم")
            if(level==2)result=result.replace("تا آخر هفته","تا پایان هفته").replace("برایمان بفرستند","برایمان ارسال کنند")
        }
        if(result.startsWith("با سلام و احترام "))result="با سلام و احترام\n\n"+result.removePrefix("با سلام و احترام ")
        return writing.apply(result.replace(". لطفاً ",".\n\nلطفاً "),true)
    }
}

fun styleDemo(a:Activity){
    val u=Ui(a)
    val box=u.row(true)
    val input=EditText(a).apply{setText("می‌خوام بدونم فردا می‌تونید گزارش رو برام بفرستید؟");maxLines=4;isSaveEnabled=false}
    box.addView(input,-1,-2)
    val output=u.label("").apply{
        isSaveEnabled=false
        gravity=Gravity.RIGHT
        setTextIsSelectable(true)
        setPadding(a.dp(12),a.dp(12),a.dp(12),a.dp(12))
        background=u.round(u.tint)
        visibility=View.GONE
    }
    val copy=u.icon(R.drawable.ic_copy,"کپی نتیجه"){a.copyText(output.text.toString())}.apply{visibility=View.GONE}
    val tones=listOf(Tone.IRIS,Tone.OCEAN,Tone.MINT,Tone.SLATE)
    val icons=listOf(R.drawable.spark,R.drawable.ic_folder,R.drawable.ic_lines,R.drawable.ic_review)
    val buttons=mutableMapOf<Int,TextView>()
    var revision=0
    fun select(index:Int){
        val token=++revision
        val raw=input.text.toString()
        output.visibility=View.GONE
        copy.visibility=View.GONE
        buttons.forEach{(i,button)->
            val tone=tones[i]
            button.isSelected=i==index
            button.background=u.round(if(i==index)tone.fill else u.bg,14).apply{
                setStroke(a.dp(if(i==index)2 else 1),if(i==index)tone.ink else 0xffd0dbe6.toInt())
            }
        }
        if(index<0 || raw.isBlank())return
        Thread{
            val result=StyleEngine(a).format(raw,index)
            a.runOnUiThread{
                if(token==revision && !a.isFinishing && !a.isDestroyed){
                    output.text=result
                    output.visibility=View.VISIBLE
                    copy.visibility=View.VISIBLE
                }
            }
        }.start()
    }
    listOf(3,2,1,0).chunked(2).forEach{pair->
        val row=u.row()
        pair.forEach{i->
            val tone=tones[i]
            val button=u.key(if(i==3)"اصلی" else styles[i]){select(i)}.apply{
                minHeight=a.dp(52)
                textSize=14f
                setTextColor(tone.ink)
                val image=a.getDrawable(icons[i])?.mutate()
                image?.setTint(tone.ink)
                image?.setBounds(0,0,a.dp(19),a.dp(19))
                setCompoundDrawablesRelative(image,null,null,null)
                compoundDrawablePadding=a.dp(4)
                setPadding(a.dp(8),a.dp(6),a.dp(8),a.dp(6))
            }
            buttons[i]=button
            row.addView(button,LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(a.dp(3),0,a.dp(3),0)})
        }
        box.addView(row,-1,-2)
    }
    box.addView(output,-1,-2)
    box.addView(copy)
    input.addTextChangedListener(object:android.text.TextWatcher{
        override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
        override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){}
        override fun afterTextChanged(s:android.text.Editable?){select(-1)}
    })
    select(3)
    AlertDialog.Builder(a).heading("آزمایش سبک نگارش").setView(ScrollView(a).apply{addView(box)}).setPositiveButton("بستن",null).show().polish()
}
