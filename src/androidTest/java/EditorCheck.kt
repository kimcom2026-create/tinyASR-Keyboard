package io.tiny.voice

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.VideoView
import org.json.JSONObject

internal fun Instrumentation.checkEditor(){
    val c=targetContext
    val job=c.job("editor_"+java.util.UUID.randomUUID())
    check(job.dir.mkdir())
    try{
        context.assets.open("preview161.mp4").use{input->job.copy.outputStream().use{input.copyTo(it)}}
        job.meta.atomic(JSONObject().put("name","پیش‌نمایش آزمایشی").put("video",true).put("state","تکمیل‌شده")
            .put("code","fa").put("to",12000).put("width",640).put("height",360).toString())
        val words=listOf("آغاز ویدیو","صدا و تصویر هماهنگ هستند.","زمان نمایش زیرنویس","پایان ویدیو")
            .flatMapIndexed{i,s->estimatedWords(i*3000L,(i+1)*3000L,s)}
        job.timeline.commit(Piece(0,12000,words))
        val monitor=addMonitor(CaptionEditor::class.java.name,null,false)
        val parent=startActivitySync(Intent(c,Meeting::class.java).putExtra("job",job.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try{
            val page=checkNotNull(monitor.waitForActivityWithTimeout(5000)){"Expected direct subtitle preview"}
            verifyCaptionControls(page)
        }finally{
            removeMonitor(monitor)
            runOnMainSync{parent.finish()}
            waitForIdleSync()
        }
    }finally{job.dir.deleteRecursively()}
}

private fun Instrumentation.verifyCaptionControls(page:android.app.Activity){
    try{
        fun views(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap{views(v.getChildAt(it))} else emptyList()
        var playing=false
        var hasControls=false
        SystemClock.sleep(900)
        runOnMainSync{
            val all=views(page.window.decorView)
            hasControls=listOf("ترجمه","خروجی","واگرد","اصلاح زیرنویس 1").all{name->all.any{it.contentDescription==name}}
            all.firstOrNull{it.contentDescription=="پخش"}?.performClick()
        }
        SystemClock.sleep(1900)
        runOnMainSync{
            val all=views(page.window.decorView)
            playing=all.filterIsInstance<VideoView>().any{it.isPlaying && it.currentPosition>0}
            all.firstOrNull{it.contentDescription=="مکث"}?.performClick()
        }
        check(hasControls && playing){"Controls=$hasControls playing=$playing"}
        SystemClock.sleep(1800)
        runOnMainSync{views(page.window.decorView).firstOrNull{it.contentDescription=="ابزار ویرایش"}?.performClick()}
        SystemClock.sleep(1600)
    }finally{runOnMainSync{page.finish()};waitForIdleSync()}
}
