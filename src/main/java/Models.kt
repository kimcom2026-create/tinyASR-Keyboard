package io.tiny.voice

import android.app.*
import android.content.*
import android.widget.*
import java.io.*
import java.net.URL
import java.security.*
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection

internal const val ASR_REV="7a22af6ecb5b28aab96afb92be6b528b079a4d7d"
private const val MT_REV="7a5531ca12c0712394664dd7dc9f94d888c9a6c5"
internal const val BASE="en-fa"
internal val modes=listOf("متن اصلی","فقط ترجمه","اصل و ترجمه")
internal fun languageName(code:String)=if(code=="auto")"خودکار" else
    Locale.forLanguageTag(code).getDisplayName(Locale.forLanguageTag(code)).ifBlank{code}
internal fun Context.pack()=prefs.getString("pack",BASE)?:BASE
internal fun Context.codes(pack:String=pack()):List<String>{
    if(pack==BASE)return listOf("fa","en","auto")
    val list=prefs.getString("codes.$pack","").orEmpty().split(",").filter{it.isNotBlank()}
    return if(list.size>1)list+"auto" else list
}
internal fun Context.sourceCode()=codes().getOrNull(choice("lang"))?:"fa"
internal fun Context.target()=prefs.getString("translateTo","fa")?:"fa"
internal fun Context.modelFile(name:String)=File(noBackupFilesDir,"v1/$name.tzf")
internal fun Context.modelSpec(pack:String,code:String)=Native.prepare(this)+"|$pack|$code"
internal fun Context.message(s:String)=Toast.makeText(this,s,Toast.LENGTH_LONG).show()
internal fun destructive(title:String)=title!="توقف با سکوت" && listOf("لغو","حذف","انصراف","توقف","پاک کردن","کنسل").any{title.startsWith(it)}
internal fun AlertDialog.polish(){
    val u=Ui(context)
    window?.apply{
        decorView.layoutDirection=android.view.View.LAYOUT_DIRECTION_RTL
        setBackgroundDrawable(android.graphics.drawable.InsetDrawable(u.round(u.bg,22),context.dp(12)))
    }
    stylePanels(u)
    for(id in listOf(DialogInterface.BUTTON_NEGATIVE,DialogInterface.BUTTON_POSITIVE,DialogInterface.BUTTON_NEUTRAL)){
        val v=getButton(id)?:continue
        val label=v.text.toString()
        if(label.isBlank())continue
        val navigation=label in setOf("بازگشت","بستن","انصراف","لغو")
        val icon=when(label){
            "حذف","پاک کردن"->R.drawable.trash
            "ذخیره","ثبت","تأیید"->R.drawable.ic_check
            "اشتراک‌گذاری"->R.drawable.ic_share
            else->null
        }
        v.backgroundTintList=null
        v.background=android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x226789be),null,u.round(android.graphics.Color.WHITE,12))
        v.setTextColor(when{
            navigation->Tone.OCEAN.ink
            destructive(label)->u.danger
            else->u.accent
        })
        v.gravity=android.view.Gravity.CENTER
        v.minHeight=context.dp(48)
        if(navigation){
            v.isAllCaps=false
            v.textSize=15f
            v.minWidth=context.dp(80)
            v.setPadding(context.dp(14),0,context.dp(14),0)
            v.setCompoundDrawablesRelative(null,null,null,null)
            v.typeface=android.graphics.Typeface.create("sans-serif-medium",0)
            if(label=="بازگشت"){
                v.textAlignment=android.view.View.TEXT_ALIGNMENT_CENTER
                v.setTextColor(u.danger)
                val outline=u.round(android.graphics.Color.TRANSPARENT,14).apply{
                    setStroke(context.dp(1),u.danger)
                }
                v.background=android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x18b52c39),outline,u.round(android.graphics.Color.WHITE,14))
                val bar=v.parent as? LinearLayout
                if(bar!=null){
                    for(i in 0 until bar.childCount){
                        val child=bar.getChildAt(i)
                        if(child is Space || child.javaClass==android.view.View::class.java)child.visibility=android.view.View.GONE
                    }
                    bar.gravity=android.view.Gravity.CENTER
                    bar.setPadding(context.dp(6),context.dp(10),context.dp(6),context.dp(10))
                    v.translationY=0f
                    val horizontal=bar.orientation==LinearLayout.HORIZONTAL
                    v.layoutParams=LinearLayout.LayoutParams(if(horizontal)0 else -1,-2,if(horizontal)1f else 0f).apply{
                        setMargins(context.dp(12),context.dp(4),context.dp(12),context.dp(8))
                    }
                }
            }
        }else if(icon!=null)actionIcon(id,icon)
    }
}
internal fun Activity.choose(title:String,list:List<String>,pick:(Int)->Unit)=choose(title,list,-1,pick)
internal fun Activity.choose(title:String,list:List<String>,selected:Int,pick:(Int)->Unit){
    val b=AlertDialog.Builder(this).heading(title).setNegativeButton("بازگشت",null)
    if(selected in list.indices){
        val ui=Ui(this)
        val rows=ui.row(true)
        val scroll=ScrollView(this).apply{addView(rows)}
        val dialog=b.setView(scroll).create()
        list.forEachIndexed{i,name->
            val row=ui.key(name){dialog.dismiss();pick(i)}.apply{
                textSize=16f
                markChoice(i==selected)
                accessibilityDelegate=object:android.view.View.AccessibilityDelegate(){
                    override fun onInitializeAccessibilityNodeInfo(host:android.view.View,node:android.view.accessibility.AccessibilityNodeInfo){
                        super.onInitializeAccessibilityNodeInfo(host,node)
                        node.className=RadioButton::class.java.name
                        node.isCheckable=true
                        node.isChecked=i==selected
                    }
                }
            }
            rows.addView(row,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(3)})
        }
        dialog.show()
        dialog.polish()
        scroll.post{
            val row=rows.getChildAt(selected)
            if(row.bottom>scroll.height)scroll.scrollTo(0,(row.top-scroll.height/3).coerceAtLeast(0))
        }
        return
    }
    else b.setItems(list.toTypedArray()){_,i->pick(i)}
    val dialog=b.create()
    dialog.window?.decorView?.layoutDirection=android.view.View.LAYOUT_DIRECTION_RTL
    dialog.show()
    dialog.polish()
    dialog.listView?.apply{
        dividerHeight=dp(3)
        selector=Ui(this@choose).round(0xffddf6ec.toInt())
    }
}
internal fun Activity.ask(title:String,body:String,yes:String="تأیید",done:()->Unit):AlertDialog{
    return AlertDialog.Builder(this).heading(title).setMessage(body).setNegativeButton("انصراف",null)
        .setPositiveButton(yes){_,_->done()}.show().apply{polish()}
}
internal fun Activity.field(title:String,old:String,save:(String)->Unit){
    val input=EditText(this).apply{
        setText(old);maxLines=8
        textDirection=android.view.View.TEXT_DIRECTION_FIRST_STRONG_RTL
        setPadding(dp(20),dp(10),dp(20),dp(12))
        setSelection(length())
    }
    AlertDialog.Builder(this).heading(title).setView(input).setPositiveButton("ثبت"){_,_->save(input.text.toString().trim())}
        .setNegativeButton("انصراف",null).show().polish()
}
internal fun Context.mtDir()=File(noBackupFilesDir,"translate").apply{mkdirs()}
private data class Part(val name:String,val size:Long,val digest:String,val translation:Boolean){
    val filename=name+if(translation)".ttpack" else ".tzf"
    val url=if(translation)"https://raw.githubusercontent.com/dkaraush/tinytranslate/$MT_REV/models/$filename.gz"
        else "https://huggingface.co/TelegramMessenger/TinyASR/resolve/$ASR_REV/models/$filename.gz"
    fun file(c:Context)=if(translation)File(c.mtDir(),filename) else c.modelFile(name)
}
private fun Context.catalog(mt:Boolean)=assets.open(if(mt)"translation.tsv" else "catalog.tsv").bufferedReader().useLines{lines->
    lines.map{val (name,size,id)=it.split('\t');Part(name,size.toLong(),id,mt)}.toList()
}

private val downloading=AtomicBoolean(false)
private fun Activity.download(parts:List<Part>,inline:Boolean=false,done:()->Unit){
    val missing=parts.filterNot{it.file(this).isFile}
    if(missing.isEmpty()){done();return}
    val total=missing.sumOf{it.size}
    val mb="%.1f".format(Locale.US,total/1048576.0)
    ask("دریافت مدل","$mb مگابایت از مخزن رسمی دریافت می‌شود. بعد از دریافت، پردازش روی گوشی انجام می‌شود.","دانلود"){
        if(!downloading.compareAndSet(false,true)){message("یک دانلود دیگر در جریان است");return@ask}
        val cancel=AtomicBoolean()
        val progress=ProgressCard(this).apply{update(0,"0 / $mb MiB")}
        val dialog=if(inline)null else AlertDialog.Builder(this).heading("دانلود مدل").setView(progress)
            .setNegativeButton("لغو"){_,_->cancel.set(true)}.setCancelable(false).show()
        dialog?.polish()
        if(inline)ModelTransfer.start(missing.single().name,cancel)
        fun report(percent:Int,label:String)=runOnUiThread{
            if(inline)ModelTransfer.update(percent) else progress.update(percent,label)
        }
        Thread{
            val result=runCatching{
                Native.prepare(this)
                check(noBackupFilesDir.usableSpace>total*3+32000000){"فضای کافی برای باز کردن مدل وجود ندارد"}
                var received=0L
                for(part in missing){
                    val dst=part.file(this)
                    val temp=File(dst.path+".part")
                    val digest=MessageDigest.getInstance(if(part.translation)"SHA-1" else "SHA-256")
                    if(part.translation)digest.update("blob ${part.size}\u0000".toByteArray())
                    val connection=URL(part.url).openConnection() as HttpsURLConnection
                    connection.connectTimeout=20000
                    connection.readTimeout=30000
                    connection.setRequestProperty("Accept-Encoding","identity")
                    try{
                        val start=received
                        val stream=object:DigestInputStream(connection.inputStream,digest){
                            override fun read(b:ByteArray,off:Int,len:Int):Int{
                                check(!cancel.get()){"دانلود لغو شد"}
                                return super.read(b,off,len).also{if(it>0)received+=it}
                            }
                            override fun read():Int=super.read().also{if(it>=0)received++}
                        }
                        GZIPInputStream(stream.buffered(65536)).use{gzip->
                            temp.outputStream().use{out->
                                val bytes=ByteArray(65536)
                                var last=-1
                                var written=0L
                                while(true){
                                    val n=gzip.read(bytes)
                                    if(n<0)break
                                    written+=n
                                    check(written<150000000 && !cancel.get())
                                    out.write(bytes,0,n)
                                    val percent=(received*100/total).toInt().coerceIn(0,99)
                                    if(last!=percent){last=percent;val count=received
                                        report(percent,"%.1f / %s MiB".format(Locale.US,count/1048576.0,mb))}
                                }
                            }
                        }
                        if(part==missing.last())report(99,"بررسی فایل…")
                        check(received-start==part.size && digest.digest().joinToString(""){"%02x".format(it)}==part.digest){"فایل دریافتی معتبر نیست"}
                        check(!cancel.get() && temp.renameTo(dst))
                        if(!part.translation){
                            val codes=Native.segment(modelSpec(part.name,"auto"),ShortArray(0))
                            if(codes.isNullOrBlank()){dst.delete();error("مدل با این موتور سازگار نیست")}
                            prefs.edit().putString("codes.${part.name}",codes).apply()
                        }
                    }finally{connection.disconnect();temp.delete()}
                }
            }
            runOnUiThread{
                if(inline){
                    if(result.isSuccess && !cancel.get()){
                        ModelTransfer.update(100)
                        android.os.Handler(mainLooper).postDelayed({
                            ModelTransfer.update(-1)
                            downloading.set(false)
                            if(!isFinishing && !isDestroyed)done()
                        },450)
                        return@runOnUiThread
                    }
                    ModelTransfer.update(-1)
                }
                downloading.set(false)
                if(!isFinishing && !isDestroyed){
                    if(!cancel.get() && result.isSuccess){
                        progress.update(100,"دریافت شد")
                        dialog?.getButton(DialogInterface.BUTTON_NEGATIVE)?.isEnabled=false
                        progress.postDelayed({
                            if(!isFinishing && !isDestroyed){dialog?.dismiss();done()}
                        },280)
                    }else{
                        dialog?.dismiss()
                        if(!cancel.get())result.exceptionOrNull()?.let{
                            val reason=when(it){
                                is java.net.SocketTimeoutException->"زمان اتصال تمام شد. دوباره تلاش کنید."
                                is IOException->"دانلود کامل نشد. اتصال اینترنت و فضای گوشی را بررسی کنید."
                                else->it.message?:"دریافت کامل نشد. دوباره تلاش کنید."
                            }
                            message(reason)
                        }
                    }
                }
            }
        }.start()
    }
}
internal fun Screen.modelSettings(){
    val c=host
    val enabled=c.activeModels()
    fun activate(name:String){
        c.setModelEnabled(name,true)
        c.recreate()
    }
    val packs=c.catalog(false).sortedBy{languageName(it.name.substringBefore("-"))}
    val (installed,available)=packs.partition{it.file(c).isFile}
    fun activeMark()=text("✓  فعال",14,ui.accent).apply{
        minHeight=c.dp(48)
        minWidth=c.dp(48)
        gravity=android.view.Gravity.CENTER
    }
    fun entry(part:Part){
        val keys=part.name.split("-").joinToString(" "){it+" "+Locale.forLanguageTag(it).getDisplayName(Locale.ENGLISH)+" "+Locale.forLanguageTag(it).getDisplayName(Locale.forLanguageTag("fa"))}
        val file=part.file(c)
        val active=part.name in enabled
        val label=part.name.split("-").joinToString("، "){languageName(it)}
        val size="%.1f MiB".format(Locale.US,part.size/1048576.0)
        if(!file.isFile){
            val button=ModelDownload(c,part.name,label,size)
            val get:()->Unit={
                val cancel=ModelTransfer.cancellation(part.name)
                if(cancel!=null)c.ask("لغو دانلود",label,"توقف"){cancel.set(true)}
                else if(downloading.get())c.message("دانلود در جریان است")
                else c.download(listOf(part),inline=true){
                c.ask("مدل دانلود شد","$label به مدل‌های گوشی اضافه شد. این مدل فعال شود؟","فعال‌سازی"){activate(part.name)}
                    .setOnDismissListener{if(part.name !in c.activeModels() && !c.isFinishing)c.recreate()}
            }}
            button.setOnClickListener{get()}
            item(label,end=button,action=get)
            keywords(keys)
            return
        }
        val controls=ui.row()
        fun select(){
            if(active){
                c.chooseSpeech{}
                return
            }
            if(c.codes(part.name).isNotEmpty())activate(part.name)
            else c.ask("دریافت دوباره","اطلاعات زبان این مدل ناقص است. مدل دوباره دریافت شود؟","دریافت"){
                if(file.delete())c.download(listOf(part)){activate(part.name)}
            }
        }
        if(!active)controls.addView(icon(R.drawable.ic_plus,"فعال‌سازی "+label,Tone.OCEAN,::select))
        else controls.addView(activeMark().apply{
            contentDescription="فعال، غیرفعال‌سازی "+label
            tooltipText="غیرفعال‌سازی بدون حذف مدل"
            isFocusable=true
            setOnClickListener{
                c.setModelEnabled(part.name,false)
                c.recreate()
            }
        })
        controls.addView(icon(R.drawable.trash,"حذف "+label,Tone.STOP){
            c.ask("حذف مدل",label+"\nبرای ادامهٔ پروژه‌های این مدل باید آن را دوباره دریافت کنید."+if(c.pack()==part.name)" زبان گفتار به فارسی برمی‌گردد." else "","حذف"){
                if(file.delete()){
                    c.setModelEnabled(part.name,false)
                    c.prefs.edit().remove("codes."+part.name).remove("output."+part.name).remove("destination."+part.name).apply()
                    c.recreate()
                }else c.message("حذف مدل انجام نشد")
            }
        },android.widget.LinearLayout.LayoutParams(c.dp(48),c.dp(48)).apply{marginStart=c.dp(5)})
        item(label,"روی گوشی",controls,::select)
        keywords(keys)
    }
    search("نام زبان یا کد آن، مثل فارسی یا fa"){
        section("مدل‌های فعال")
        item("فارسی و English","همراه برنامه",activeMark()){c.chooseSpeech{}}
        keywords("fa en farsi persian english انگلیسی")
        installed.filter{it.name in enabled}.forEach(::entry)
        val others=installed.filter{it.name !in enabled}
        if(others.isNotEmpty()){section("دانلودشده");others.forEach(::entry)}
        section("قابل دانلود")
        available.forEach(::entry)
    }
}
internal fun mtCode(code:String)=code.substringBefore('-').let{if(it=="nb" || it=="nn")"no" else it}
internal fun Context.translationIds(source:String,target:String):List<String>{
    val src=if(source=="auto")codes().filter{it!="auto"} else listOf(source)
    return src.map(::mtCode).filter{it!=target}.flatMap{listOf("core",it,it+"_in",target,target+"_out")}.distinct()
}
internal fun Context.hasTranslation(source:String,target:String):Boolean{
    val ids=translationIds(source,target)
    return ids.isNotEmpty() && ids.all{File(mtDir(),"$it.ttpack").isFile}
}
internal fun Activity.translationPair(source:String,target:String,done:()->Unit){
    val all=catalog(true).associateBy{it.name}
    val ids=translationIds(source,target)
    if(ids.isEmpty()){message("زبان مقصد با مبدأ یکی است");return}
    if(ids.any{it !in all}){message("این جفت زبان در tinytranslate موجود نیست");return}
    download(ids.map{all.getValue(it)},done=done)
}
internal fun Activity.pickTarget(title:String,done:(String)->Unit){
    val options=catalog(true).map{it.name}.filter{it.endsWith("_out")}.map{it.removeSuffix("_out")}
        .sortedBy{when(it){"fa"->"0";"en"->"1";"ko"->"2";else->languageName(it)}}
    choose(title,options.map(::languageName),if(title.contains("اصلی"))-1 else options.indexOf(target())){done(options[it])}
}
internal fun Screen.translateSettings(){
    val c=host
    val code=c.sourceCode()
    item("زبان گفتار",languageName(code)){c.chooseSpeech{c.recreate()}}
    item("مدل‌های گفتار"){c.openModels()}
    item("زبان مقصد",languageName(c.target())){
        c.pickTarget("ترجمه به"){target->
            c.translationPair(code,target){
                c.prefs.edit().putString("translateTo",target).apply()
                c.recreate()
            }
        }
    }
    item("خروجی کیبورد",modes[c.choice("translateMode")]){
        c.choose("خروجی کیبورد",modes,c.choice("translateMode")){i->
            fun apply(){c.save("translateMode",i);c.recreate()}
            if(i==0)apply() else c.translationPair(code,c.target()){apply()}
        }
    }
    item("حذف بسته‌های ترجمه"){
        c.ask("پاک کردن ترجمه‌ها","بسته‌های زبان tinytranslate از گوشی حذف شوند؟"){
            if(!downloading.get()){
                c.prefs.edit().apply{
                    c.prefs.all.keys.filter{it.startsWith("output.")}.forEach{remove(it)}
                    putInt("translateMode",0)
                }.apply()
                c.mtDir().deleteRecursively()
                c.recreate()
            }
        }
    }
}
internal fun Context.openModels()=startActivity(Intent(this,Main::class.java).putExtra("page","مدل‌های گفتار"))
internal fun Context.translated(text:String,source:String,target:String,mode:Int):String{
    val code=mtCode(source)
    if(code==target || mode==0 || text.isBlank())return text
    val spec=mtDir().path+"|$code|$target"
    return paragraphOutput(text,mode){Native.translate(spec,it)}
}

class OutputSetup:Main(){
    override fun onCreate(state:android.os.Bundle?){
        intent.putExtra("page","ترجمهٔ آفلاین")
        super.onCreate(state)
        if(state!=null)return
        val mode=intent.getIntExtra("mode",0)
        val src=sourceCode()
        val dst=intent.getStringExtra("target")
        fun install(code:String){
            translationPair(src,code){
                prefs.edit().putString("translateTo",code).putInt("translateMode",mode).apply()
                finish()
            }
        }
        if(dst==null)pickTarget("ترجمه به",::install) else install(dst)
    }
}
