package io.tiny.voice

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.media.projection.*
import android.os.*

// Only a short-lived request crosses the consent activity. Never persist a projection token.
internal data class Destination(val app:String,val field:Int,val type:Int,val state:FieldState)
internal class CaptureRequest(val target:Destination){
    val key=java.util.UUID.randomUUID().toString()
    var onReady:(()->Unit)?=null
    var ready=false
    var started=false
    var failure:String?=null
    var owner:PlaybackService?=null
    var onLost:(()->Unit)?=null
    fun finish(){
        if(pending===this)pending=null
        onReady=null
        onLost=null
        owner?.shutdown()
        owner=null
    }
    fun fail(reason:String){
        if(pending!==this)return
        failure=reason
        ready=false
        owner?.shutdown()
        owner=null
        onLost?.invoke()
    }
    companion object{
        var pending:CaptureRequest?=null
        fun find(intent:Intent)=pending?.takeIf{it.key==intent.getStringExtra("request")}
    }
}

class CaptureConsent:Activity(){
    private fun reject(){
        CaptureRequest.find(intent)?.fail("مجوز ضبط صدای داخلی داده نشد")
        finish()
    }
    private var awaiting=false
    override fun onSaveInstanceState(outState:Bundle){
        outState.putBoolean("awaiting",awaiting)
        super.onSaveInstanceState(outState)
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        if(CaptureRequest.find(intent)==null || Build.VERSION.SDK_INT<29){finish();return}
        if(state?.getBoolean("awaiting")==true){awaiting=true;return}
        AlertDialog.Builder(this).heading("ضبط صدای داخلی دستگاه")
            .setMessage("فقط صدای برنامه‌هایی دریافت می‌شود که اجازهٔ ضبط می‌دهند. پنجرهٔ سیستم برای اجازهٔ اشتراک‌گذاری باز می‌شود. برای درج، به همان کادر برگرد.")
            .setNegativeButton("لغو"){_,_->reject()}.setOnCancelListener{reject()}
            .setPositiveButton("ادامه"){_,_->
                awaiting=true
                if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=0)
                    requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO),9)
                else notificationThenConsent()
            }.show().polish()
    }
    private fun notificationThenConsent(){
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=0)
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),11)
        else consent()
    }
    private fun consent(){
        runCatching{startActivityForResult(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent(),10)}
            .onFailure{reject()}
    }
    override fun onRequestPermissionsResult(code:Int,permissions:Array<out String>,results:IntArray){
        super.onRequestPermissionsResult(code,permissions,results)
        when{
            code==11->consent()
            code==9 && results.firstOrNull()==0->notificationThenConsent()
            else->reject()
        }
    }
    override fun onActivityResult(code:Int,result:Int,data:Intent?){
        super.onActivityResult(code,result,data)
        val request=CaptureRequest.find(intent)?:return finish()
        if(code!=10 || result!=RESULT_OK || data==null){reject();return}
        runCatching{
            startForegroundService(Intent(this,PlaybackService::class.java).putExtra("request",request.key).putExtra("grant",data))
        }.onFailure{request.fail("شروع سرویس ضبط ممکن نیست")}
        finish()
    }
}

class PlaybackService:Service(){
    private var request:CaptureRequest?=null
    var projection:MediaProjection?=null
        private set
    private val callback=object:MediaProjection.Callback(){
        override fun onStop(){request?.fail("دسترسی صدای داخلی قطع شد")}
    }
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        val ticket=intent?.let{CaptureRequest.find(it)}
        if(ticket==null || Build.VERSION.SDK_INT<29){
            if(request==null)stopSelf()
            return START_NOT_STICKY
        }
        if(intent.action=="stop"){ticket.fail("ضبط متوقف شد");return START_NOT_STICKY}
        if(ticket.owner!=null || ticket.failure!=null){if(request==null)stopSelf();return START_NOT_STICKY}
        request=ticket
        ticket.owner=this
        runCatching{
            val channel="playback"
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(channel,"ضبط صدای داخلی",NotificationManager.IMPORTANCE_LOW))
            val cancel=PendingIntent.getService(this,startId,Intent(this,PlaybackService::class.java)
                .setAction("stop").putExtra("request",ticket.key),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val notice=Notification.Builder(this,channel).setSmallIcon(R.drawable.mic).setContentTitle("tinyASR • صدای داخلی دستگاه")
                .setContentText("اشتراک‌گذاری فعال است").setOngoing(true)
                .addAction(Notification.Action.Builder(null,"توقف",cancel).build()).build()
            startForeground(417,notice,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            val grant=checkNotNull(intent.getParcelableExtra<Intent>("grant"))
            projection=checkNotNull(getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK,grant))
            projection!!.registerCallback(callback,Handler(mainLooper))
            ticket.ready=true
            ticket.onReady?.invoke()
            Handler(mainLooper).postDelayed({if(request===ticket && !ticket.started)ticket.fail("مهلت بازگشت به کادر تمام شد")},30000)
        }.onFailure{ticket.fail("راه‌اندازی صدای داخلی ممکن نشد")}
        return START_NOT_STICKY
    }
    fun shutdown(){
        request=null
        runCatching{projection?.unregisterCallback(callback)}
        runCatching{projection?.stop()}
        projection=null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy(){
        request?.fail("سرویس ضبط متوقف شد")
        super.onDestroy()
    }
}
