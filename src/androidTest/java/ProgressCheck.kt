package io.tiny.voice

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import org.json.JSONObject

internal fun Instrumentation.checkMediaProgress(){
    val c=targetContext
    val job=c.job("probe_"+java.util.UUID.randomUUID())
    check(job.dir.mkdir())
    try{
        val sample=context.assets.open("long-en.raw").use{it.readBytes()}
        job.audio.outputStream().use{out->out.write(ByteArray(44));repeat(5){out.write(sample)}}
        sealWav(job.audio)
        job.meta.atomic(JSONObject().put("name","نمونهٔ تست زیرنویس").put("pack",BASE)
            .put("revision",ASR_REV).put("code","en").put("track",0).put("video",true)
            .put("to",(job.audio.length()-44)/32).put("state","آمادهٔ تبدیل").toString())
        fun open()=startActivitySync(Intent(c,Meeting::class.java).putExtra("job",job.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val first=open()
        fun descendants(v:android.view.View):List<android.view.View> = listOf(v)+if(v is android.view.ViewGroup)(0 until v.childCount).flatMap{descendants(v.getChildAt(it))} else emptyList()
        runOnMainSync{
            descendants(first.window.decorView).first{it.contentDescription=="تبدیل به متن"}.performClick()
        }
        val until=SystemClock.elapsedRealtime()+100000
        while(MediaTasks.active!=job.id && SystemClock.elapsedRealtime()<until && job.meta.obj().optString("state")=="آمادهٔ تبدیل")SystemClock.sleep(80)
        var shown=false
        try{
            var progress=false
            while(MediaTasks.active==job.id && SystemClock.elapsedRealtime()<until){
                val m=job.meta.obj()
                if(m.optLong("cursor") in 1 until m.optLong("to"))progress=true
                runOnMainSync{if(descendants(first.window.decorView).any{it is ProgressCard})shown=true}
                SystemClock.sleep(200)
            }
            val result=job.meta.obj()
            check(shown && progress && result.optString("state")=="تکمیل‌شده"){result.toString()}
        }finally{runOnMainSync{first.finish()}}
    }finally{if(MediaTasks.active!=job.id)job.dir.deleteRecursively()}
}
