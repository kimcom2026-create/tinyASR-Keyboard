package io.tiny.voice

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.json.JSONObject

internal fun Instrumentation.checkSessionView(){
    val c=targetContext
    val p=c.job("session_"+java.util.UUID.randomUUID())
    check(p.dir.mkdir())
    val old=c.prefs.all["meetingTimes"] as? Int
    try{
        c.save("meetingTimes",0)
        p.audio.writeBytes(ByteArray(44+32000*20))
        sealWav(p.audio)
        p.meta.atomic(JSONObject().put("name","جلسهٔ آزمایشی").put("code","fa").put("track",0)
            .put("to",20000).put("state","تکمیل‌شده").toString())
        val words=listOf("گزارش پیشرفت کار را مرور کردیم.","نقشه‌های جدید تا چهارشنبه آماده می‌شوند.","جلسهٔ بعدی هفتهٔ آینده برگزار می‌شود.")
            .flatMapIndexed{i,s->estimatedWords(i*6000L,i*6000L+5000,s)}
        p.transcript.atomic(JSONObject().put("turns",groupWords(words)).put("lang",0).toString())
        p.summary.atomic("{}");p.minutes.atomic("{}")
        val page=startActivitySync(Intent(c,Meeting::class.java).putExtra("job",p.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as Meeting
        try{
            fun views(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap{views(v.getChildAt(it))} else emptyList()
            fun all()=views(page.window.decorView)
            fun button(name:String)=all().first{it.contentDescription==name}
            SystemClock.sleep(800)
            runOnMainSync{
                check(all().filterIsInstance<TextView>().none{it.text.contains("خلاصه") || it.text.contains("صورت‌جلسه")})
                check(button("حذف پروژه").isShown && button("ذخیره").isShown)
                button("پخش صدا").performClick()
            }
            SystemClock.sleep(900)
            runOnMainSync{
                check(page.player?.isPlaying==true)
                val time=all().filterIsInstance<TextView>().first{it.text=="زمان"}
                val stamp=all().filterIsInstance<TextView>().first{it.text.contains("00:00:06  –")}
                check(stamp.isShown)
                time.performClick()
                check(!stamp.isShown && page.player?.isPlaying==true)
                time.performClick()
                check(stamp.isShown)
                stamp.performClick()
            }
            SystemClock.sleep(1000)
            runOnMainSync{
                check(checkNotNull(page.player).currentPosition in 6000..9000)
                button("مکث پخش").performClick()
                check(page.player?.isPlaying==false)
                check(button("پخش صدا").isShown)
            }
            SystemClock.sleep(2300)
        }finally{runOnMainSync{page.finish()};waitForIdleSync()}
    }finally{
        if(old==null)c.prefs.edit().remove("meetingTimes").apply() else c.save("meetingTimes",old)
        p.dir.deleteRecursively()
    }
}
