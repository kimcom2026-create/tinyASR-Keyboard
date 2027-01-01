package io.tiny.voice

import android.app.*
import android.content.*
import android.media.*
import android.net.Uri
import android.os.*
import android.widget.*
import java.io.*
import org.json.*

internal object SummaryInsert{
    var destination:Destination?=null
    var value:String?=null
    fun clear(){destination=null;value=null}
}
internal fun Context.detectCode(text:String,model:String,hint:Int=2):String{
    if(model==BASE && hint in 0..1)return if(hint==0)"fa" else "en"
    val options=codes(model).filter{it!="auto"}
    return when{
        options.size==1->options.first()
        "ko" in options && text.any{it in '가'..'힣'}->"ko"
        "fa" in options && text.any{it in '\u0600'..'\u06ff'}->"fa"
        "en" in options && text.any{it in 'A'..'z'}->"en"
        else->options.firstOrNull()?:"fa"
    }
}
internal fun Context.copyText(value:String){
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("tinyASR",value))
    message("کپی شد")
}
internal fun Activity.background(task:()->Unit,done:()->Unit){
    val alert=AlertDialog.Builder(this).setView(ProgressCard(this).apply{update(-1,"در حال آماده‌سازی…")}).setCancelable(false).show().apply{polish()}
    Thread{
        val result=runCatching(task)
        runOnUiThread{
            if(!isFinishing && !isDestroyed){
                alert.dismiss()
                result.fold({done()},{message(it.message?:"عملیات کامل نشد")})
            }
        }
    }.start()
}

abstract class MediaPage:Activity(){
    internal lateinit var screen:Screen
    private var pending:File?=null
    private var disposable=false
    private var mime=""
    internal var player:MediaPlayer?=null
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        screen=Screen(this)
        pending=state?.getString("export")?.let{File(it)}
        disposable=state?.getBoolean("temp")==true
        mime=state?.getString("type").orEmpty()
    }
    override fun onSaveInstanceState(out:Bundle){
        out.putString("export",pending?.path)
        out.putBoolean("temp",disposable)
        out.putString("type",mime)
        super.onSaveInstanceState(out)
    }
    internal fun play(job:MediaJob,start:Long,end:Long){
        stopPlayer()
        val p=MediaPlayer()
        player=p
        val m=job.meta.obj()
        runCatching{
            preview(job.source(m),m.optInt("track",0),start,end,p){
                if(end>start)screen.content.postDelayed({if(player===p)stopPlayer()},end-start)
            }
        }.onFailure{stopPlayer();message("صدا در دسترس نیست؛ فایل را دوباره انتخاب کنید.")}
    }
    internal fun stopPlayer(){player?.release();player=null}
    override fun onStop(){stopPlayer();super.onStop()}
    internal fun reference(ref:JSONObject){
        val job=job(ref.str("job"))
        val all=job.sources()
        val index=all.indexOfFirst{it.sourceKey()==ref.sourceKey()}
        val box=screen.ui.row(true)
        if(index<0)box.addView(screen.text(ref.noteText()),-1,-2)
        else for(i in maxOf(0,index-1)..minOf(all.lastIndex,index+1)){
            box.addView(screen.text(all[i].noteText()).apply{
                if(i==index)background=screen.ui.round(screen.ui.tint)
                setPadding(dp(12),dp(10),dp(12),dp(10))
            },-1,-2)
        }
        AlertDialog.Builder(this).heading(ref.refLabel()).setView(ScrollView(this).apply{addView(box)})
            .setPositiveButton("بستن",null).setOnDismissListener{stopPlayer()}.show().polish()
        if(job.meta.exists())play(job,(ref.getLong("start")-2000).coerceAtLeast(0),ref.getLong("end")+400)
    }
    internal fun saveAs(file:File,name:String,temporary:Boolean=true){
        pending=file
        disposable=temporary
        mime=when(file.extension){
            "wav"->"audio/wav"
            "docx"->"application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "pdf"->"application/pdf"
            "json"->"application/json"
            "vtt"->"text/vtt"
            "srt"->"application/x-subrip"
            else->"text/plain"
        }
        runCatching{
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType(mime)
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,name.replace(Regex("""[/\\\p{Cntrl}]"""),"_")),80)
        }.onFailure{message("انتخاب محل ذخیره ممکن نیست؛ دوباره تلاش کنید.")}
    }
    override fun onActivityResult(request:Int,result:Int,data:Intent?){
        super.onActivityResult(request,result,data)
        if(request!=80)return
        val file=pending?:return
        pending=null
        val uri=data?.data
        if(result!=RESULT_OK || uri==null){if(disposable)file.delete();return}
        val remove=disposable
        val type=mime
        background({
            checkNotNull(contentResolver.openOutputStream(uri,"wt")).use{out->file.inputStream().use{it.copyTo(out)}}
            if(remove)file.delete()
        }){
            AlertDialog.Builder(this).setMessage("فایل ذخیره شد.").setPositiveButton("بستن",null)
                .setNeutralButton("اشتراک‌گذاری"){_,_->
                    runCatching{
                        val send=Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM,uri)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        startActivity(Intent.createChooser(send,"اشتراک‌گذاری"))
                    }.onFailure{message("اشتراک‌گذاری ممکن نشد. فایل ذخیره شده است.")}
                }.show().polish()
        }
    }
}

class ReceiveMedia:Activity(){
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        val media=intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?:intent.clipData?.getItemAt(0)?.uri
        if(media?.scheme=="content"){
            startActivity(Intent(this,Meeting::class.java).setData(media).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .putExtra("video",intent.type?.startsWith("video/")==true))
        }else message("فایل قابل خواندن نیست")
        finish()
    }
}

internal fun MediaPage.translationMenu(source:String,current:Int,dst:String,callback:(Int,String,String)->Unit){
    fun select(code:String){
        choose("خروجی",modes,current){i->
            if(i==0)callback(0,dst,code)
            else pickTarget("زبان مقصد"){target->translationPair(code,target){callback(i,target,code)}}
        }
    }
    if(source!="auto")select(source)
    else pickTarget("زبان اصلی گفتار"){select(it)}
}
