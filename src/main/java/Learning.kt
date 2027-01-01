package io.tiny.voice

import android.app.*
import android.content.*
import android.widget.*
import org.json.*
import java.io.File

internal class Learning(private val context:Context){
    private val file=android.util.AtomicFile(File(context.noBackupFilesDir,"corrections.json"))
    private val counted=Corrections()
    private fun load():Corrections{
        val rows=try{JSONArray(file.readFully().toString(Charsets.UTF_8))}catch(_:java.io.FileNotFoundException){JSONArray()}
        val book=Corrections()
        for(i in 0 until rows.length()){
            val r=rows.getJSONArray(i)
            val pair=Spelling(r.getInt(0),r.getString(1),r.getString(2))
            book.entries.add(Evidence(pair,r.getInt(3),Decision.valueOf(r.getString(4)),r.getInt(5)))
        }
        return book
    }
    private fun persist(book:Corrections){
        val data=JSONArray()
        book.entries.forEach{r->
            data.put(JSONArray().put(r.pair.language).put(r.pair.source).put(r.pair.target).put(r.count).put(r.decision.name).put(r.later))
        }
        val out=file.startWrite()
        try{
            val bytes=data.toString().toByteArray()
            out.write(bytes)
            out.fd.sync()
            file.finishWrite(out)
            check(bytes.contentEquals(file.readFully()))
        }catch(e:Exception){file.failWrite(out);throw e}
    }
    fun <T> read(block:(Corrections)->T):T?=synchronized(lock){
        try{block(load())}catch(_:Exception){error();null}
    }
    fun update(block:(Corrections)->Unit)=read{book->block(book);persist(book);true}==true
    private fun error(){android.os.Handler(context.mainLooper).post{
        Toast.makeText(context,"خطای واژه‌نامهٔ محلی؛ متن کادر حفظ شد",Toast.LENGTH_LONG).show()
    }}
    fun record(p:Spelling,id:Long):List<Evidence>?=read{book->
        counted.entries.clear()
        counted.entries.addAll(book.entries)
        if(!counted.record(p,id))return@read null
        persist(counted)
        if(counted.entries.any{it.pair==p && it.ready})counted.options(p) else emptyList()
    }
    fun undo(p:Spelling,id:Long)=update{book->
        counted.entries.clear()
        counted.entries.addAll(book.entries)
        counted.undo(p,id)
        book.entries.clear()
        book.entries.addAll(counted.entries)
    }
    private fun manual()=JSONArray(context.prefs.getString("customWriting","[]"))
    private fun keys(row:JSONObject)=row.getString("keys").split('|').map{it.trim()}
    private fun conflict(p:Spelling,rows:JSONArray):Boolean{
        for(i in 0 until rows.length()){
            val r=rows.getJSONObject(i)
            val inputs=keys(r)
            val output=r.getString("target")
            if(p.source in inputs || p.source==output || p.target in inputs && r.getInt("mode")!=1 && output!=p.target)return true
        }
        return false
    }
    fun transform(text:String,language:Int):String{
        if(language !in 0..1)return text
        return read{book->
            val rows=manual()
            book.entries.removeAll{it.decision!=Decision.RULE || conflict(it.pair,rows)}
            book.applyTo(text,language)
        }?:text
    }
    fun approve(pair:Spelling,old:Spelling?,confirmed:String?=null,ask:(String)->Unit):Boolean{
        return read{book->
            val issue=book.conflict(pair,old)
            if(issue!=null){Toast.makeText(context,issue,Toast.LENGTH_LONG).show();return@read false}
            val rows=manual()
            val manualText=rows.toString()
            val overlap=conflict(pair,rows)
            if(overlap && confirmed!=manualText){ask(manualText);return@read false}
            if(overlap){
                for(i in rows.length()-1 downTo 0){
                    val r=rows.getJSONObject(i)
                    if(r.getString("target")==pair.source && r.getInt("mode")!=1){
                        Toast.makeText(context,"ابتدا مقصد قاعدهٔ دستی را در واژه‌نامه تغییر بده",Toast.LENGTH_LONG).show()
                        return@read false
                    }
                    val kept=keys(r).filterNot{it==pair.source || it==pair.target && r.getInt("mode")!=1 && r.getString("target")!=pair.target}
                    if(kept.isEmpty())rows.remove(i) else r.put("keys",kept.joinToString("|"))
                }
            }
            book.entries.removeAll{it.pair==old || it.pair==pair}
            book.entries.add(Evidence(pair,decision=Decision.RULE))
            persist(book)
            if(overlap && !context.prefs.edit().putString("customWriting",rows.toString()).commit()){
                context.prefs.edit().putString("customWriting",manualText).commit()
                throw java.io.IOException()
            }
            true
        }==true
    }
    companion object{private val lock=Any()}
}

internal fun manageLearning(a:Activity){
    val learning=Learning(a)
    val book=learning.read{it}?:return
    val entries=book.entries.filter{it.decision==Decision.RULE}
    val labels=entries.map{r->"${languages[r.pair.language]}  ·  ${r.pair.source} ← ${r.pair.target}"}
    fun confirm(msg:String,action:()->Unit){
        AlertDialog.Builder(a).setMessage(msg).setPositiveButton("تأیید"){_,_->action()}.setNegativeButton("لغو",null).show().polish()
    }
    AlertDialog.Builder(a).heading("املای آموخته‌شده").setNegativeButton("بازگشت",null).setItems((labels+listOf("پاک کردن سابقهٔ پیشنهادها","بازنشانی «دیگر نپرس»")).toTypedArray()){_,i->
        when(i){
            entries.size->confirm("سابقهٔ تأییدنشده پاک شود؟"){learning.update{it.entries.removeAll{row->row.decision==Decision.WAIT}}}
            entries.size+1->confirm("همهٔ جفت‌های بی‌صدا از صفر شروع شوند؟"){learning.update{it.entries.removeAll{row->row.decision==Decision.MUTE}}}
            else->{
                val p=entries[i].pair
                val form=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL}
                val source=EditText(a).apply{hint="املای اولیه";setText(p.source)}
                val target=EditText(a).apply{hint="املای دلخواه";setText(p.target)}
                form.addView(source);form.addView(target)
                AlertDialog.Builder(a).heading(languages[p.language]).setView(form).setPositiveButton("ذخیره"){_,_->
                    val next=p.copy(source=source.text.toString().trim(),target=target.text.toString().trim())
                    learning.approve(next,p){version->
                        confirm(manualWarning){learning.approve(next,p,version){}}
                    }
                }.setNeutralButton("حذف"){_,_->learning.update{it.entries.removeAll{row->row.pair==p}}}.setNegativeButton("لغو",null).show().polish()
            }
        }
    }.show().polish()
}
internal const val manualWarning="ورودی‌های متعارض واژه‌نامهٔ دستی برای همهٔ زبان‌ها حذف شوند؟"
