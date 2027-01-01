package io.tiny.voice

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*
import java.io.*
import java.nio.*
import java.util.concurrent.atomic.AtomicBoolean
import org.json.*

internal val microphone=AtomicBoolean(false)
internal fun Context.control(job:MediaJob,action:String){
    val recording=action.startsWith("rec")
    val service=if(recording)MeetingRecorder::class.java else MediaTasks::class.java
    val intent=Intent(this,service).putExtra("job",job.id).setAction(action)
    runCatching{
        if(action in listOf("run","recStart"))startForegroundService(intent) else startService(intent)
    }.onFailure{message("از داخل برنامه دوباره شروع کنید.")}
}
abstract class ForegroundTask:Service(){
    internal abstract val recording:Boolean
    internal val channel get()=if(recording)"record" else "media"
    private val number get()=if(recording)781 else 782
    private var lock:PowerManager.WakeLock?=null
    protected fun keepAwake(enabled:Boolean){
        if(enabled && lock?.isHeld!=true){
            lock=getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"tinyASR:$channel").apply{acquire()}
        }else if(!enabled)lock?.let{if(it.isHeld)it.release()}
    }
    override fun onBind(intent:Intent?):IBinder?=null
    internal fun notify(job:MediaJob,text:String,percent:Int,paused:Boolean=false,start:Boolean=false){
        val manager=getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(channel,if(recording)"ضبط جلسه" else "تبدیل گفتار",NotificationManager.IMPORTANCE_LOW))
        val flags=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open=Intent(this,Meeting::class.java).putExtra("job",job.id)
        val note=Notification.Builder(this,channel).setSmallIcon(R.drawable.mic).setContentTitle(job.label())
            .setContentText(text).setOngoing(!paused).setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(this,job.id.hashCode(),open,flags))
        fun button(label:String,action:String){
            val command=Intent(this,javaClass).setAction(action).putExtra("job",job.id)
            val token=if(action=="run")PendingIntent.getForegroundService(this,job.id.hashCode(),command,flags)
                else PendingIntent.getService(this,job.id.hashCode(),command,flags)
            note.addAction(Notification.Action.Builder(null,label,token).build())
        }
        if(recording){
            button(if(paused)"ادامه" else "مکث",if(paused)"recResume" else "recPause")
            button("پایان و ذخیره","recStop")
        }else{
            note.setProgress(100,percent.coerceAtLeast(0),percent<0)
            button(if(paused)"ادامه" else "مکث",if(paused)"run" else "pause")
            button("توقف","stop")
        }
        if(!start)manager.notify(number,note.build())
        else{
            val type=when{
                recording && Build.VERSION.SDK_INT>=30->ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                recording->0
                Build.VERSION.SDK_INT>=35->ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
                else->ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            }
            if(Build.VERSION.SDK_INT>=29)startForeground(number,note.build(),type) else startForeground(number,note.build())
            keepAwake(true)
        }
    }
    override fun onDestroy(){
        keepAwake(false)
        super.onDestroy()
    }
}
class MediaTasks:ForegroundTask(){
    override val recording=false
    companion object{
        @Volatile internal var active:String?=null
        internal val queue=linkedSetOf<String>()
    }
    @Volatile private var cancel=""
    private var destroyed=false
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        val id=intent?.getStringExtra("job")?:return START_NOT_STICKY
        val project=job(id)
        if(intent.action!="run"){
            if(active==id)cancel=if(intent.action=="pause")"مکث" else "ناقص"
            else{
                queue.remove(id)
                if(project.meta.exists())project.meta.atomic(project.meta.obj().put("state","ناقص").toString())
                if(active==null){getSystemService(NotificationManager::class.java).cancel(782);stopSelf()}
            }
        }else if(active!=id && project.meta.exists()){
            if(active==null)start(project)
            else if(queue.add(id))project.meta.atomic(project.meta.obj().put("state","در صف").toString())
        }
        return START_NOT_STICKY
    }
    private fun start(project:MediaJob){
        cancel=""
        active=project.id
        notify(project,"آماده‌سازی صدا",-1,start=true)
        Thread{
            val m=project.meta.obj()
            fun save(state:String){
                m.put("state",state)
                project.meta.atomic(m.toString())
            }
            val power=getSystemService(PowerManager::class.java)
            val battery=getSystemService(BatteryManager::class.java)
            val manager=getSystemService(ActivityManager::class.java)
            val info=ActivityManager.MemoryInfo()
            var nextCheck=0L
            fun guard(){
                check(cancel.isEmpty())
                if(microphone.get())error("پس از پایان ضبط ادامه دهید")
                // Codec loops poll cancellation per buffer. Limit system service calls.
                val now=SystemClock.elapsedRealtime()
                if(now<nextCheck)return
                nextCheck=now+750
                check(project.dir.usableSpace>24000000){"فضای آزاد کافی نیست"}
                if(Build.VERSION.SDK_INT>=29 && power.currentThermalStatus>=PowerManager.THERMAL_STATUS_SEVERE)error("گوشی داغ است")
                if(!battery.isCharging && battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) in 1..5)error("شارژ باتری کم است")
                manager.getMemoryInfo(info)
                check(!info.lowMemory){"حافظهٔ آزاد کافی نیست"}
            }
            runCatching{
                guard()
                m.remove("error")
                save("آماده‌سازی صدا")
                check(m.getString("revision")==ASR_REV){"نسخهٔ مدل تغییر کرده؛ پروژهٔ تازه بسازید."}
                val uri=project.source(m)
                val temp=if(m.optBoolean("needsCopy") && !project.copy.exists())File(project.dir,"copy.tmp") else null
                if(temp!=null)check(project.dir.usableSpace>m.optLong("size")+32000000){"فضای کپی کافی نیست"}
                val hash=try{
                    var checks=0
                    fingerprint(uri,temp){if(checks++%8==0)guard()}
                }catch(e:SecurityException){error("مجوز فایل از دست رفته؛ فایل را دوباره انتخاب کنید.")}
                check(m.optString("hash",hash)==hash){"محتوای فایل عوض شده؛ پروژهٔ تازه بسازید."}
                if(temp!=null)check(temp.renameTo(project.copy))
                m.put("hash",hash)
                val info=inspect(project.source(m))
                val track=info.tracks.firstOrNull{it.index==m.getInt("track")}
                check(track!=null && (!m.has("trackInfo") || track.label==m.getString("trackInfo"))){"مسیر صوتی عوض شده است"}
                val from=m.optLong("from")
                var limit=m.optLong("to")
                var cursor=project.timeline.next(from)
                if(m.has("redo"))cursor=m.getLong("redo")
                save("در حال پردازش")
                val upcoming=java.util.TreeSet(project.timeline.starts())
                while(limit==0L || cursor<limit){
                    guard()
                    val prior=project.timeline.read(cursor)
                    val until=prior?.end?:upcoming.higher(cursor)?:limit
                    val piece=analyze(project,m,cursor,until,::guard)
                    guard()
                    if(piece==null){
                        check(cursor>from){"صدای قابل خواندن پیدا نشد"}
                        if(limit>cursor+250)error("از ${clockMs(cursor)} تا پایان، صدا کامل خوانده نشد")
                        limit=cursor
                        m.put("to",limit)
                        break
                    }
                    project.timeline.commit(piece)
                    cursor=if(piece.end in upcoming)project.timeline.next(piece.end) else piece.end
                    if(m.has("redo")){
                        m.remove("redo")
                        cursor=project.timeline.next(from)
                    }
                    m.put("cursor",cursor)
                    save("در حال پردازش")
                    val pct=if(limit>from)((cursor-from)*100/(limit-from)).toInt() else -1
                    notify(project,"تبدیل به متن · "+if(pct<0)clockMs(cursor) else "$pct٪",pct)
                }
                guard()
                if(!m.optBoolean("video")){
                    if(!project.transcript.exists()){
                        val turns=groupWords(project.timeline.all())
                        project.transcript.atomic(JSONObject().put("turns",turns).put("lang",if(m.optString("code")=="en")1 else 0).toString())
                    }
                }
                save(if(project.gaps(m).isEmpty())"تکمیل‌شده" else "ناقص")
            }.onFailure{e->
                if(cancel.isEmpty())m.put("error",if(e is FileNotFoundException)"فایل پیدا نشد؛ دوباره انتخاب کنید" else e.message?:"خطای رسانه یا حافظه")
                runCatching{save(cancel.ifEmpty{"نیازمند اقدام"})}
            }
            Handler(mainLooper).post{
                if(!destroyed && active==project.id){
                    active=null
                    if(queue.isNotEmpty()){
                        val next=queue.first()
                        queue.remove(next)
                        start(job(next))
                    }else{
                        if(cancel=="مکث"){
                            notify(project,"مکث · "+clockMs(m.optLong("cursor")),0,true)
                            stopForeground(STOP_FOREGROUND_DETACH)
                        }else stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
        }.start()
    }
    override fun onTimeout(startId:Int,fgsType:Int){cancel="مکث";stopSelf()}
    override fun onDestroy(){
        cancel="مکث"
        destroyed=true
        queue.clear()
        active=null
        super.onDestroy()
    }
}

internal fun sealWav(file:File){
    val size=file.length()-44
    if(size<2)return
    val header=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
    header.put("RIFF".toByteArray()).putInt(size.toInt()+36).put("WAVEfmt ".toByteArray())
        .putInt(16).putShort(1).putShort(1).putInt(16000).putInt(32000)
        .putShort(2).putShort(16).put("data".toByteArray()).putInt(size.toInt())
    RandomAccessFile(file,"rw").use{it.write(header.array())}
}
class MeetingRecorder:ForegroundTask(){
    override val recording=true
    companion object{
        @Volatile internal var current:String?=null
        @Volatile internal var paused=false
        @Volatile internal var elapsed=0L
        @Volatile internal var levels=FloatArray(4)
        @Volatile internal var liveText=""
    }
    @Volatile private var finished=false
    private val gate=Object()
    private fun resumeOrStop(stop:Boolean)=synchronized(gate){
        keepAwake(true)
        if(stop)finished=true else paused=false
        gate.notifyAll()
    }
    private var cause=""
    private fun mark(job:MediaJob,title:String){
        val marks=job.markers.array()
        job.markers.atomic(marks.put(JSONArray().put(elapsed).put(title)).toString())
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        val id=intent?.getStringExtra("job")?:return START_NOT_STICKY
        val item=job(id)
        if(intent.action!="recStart"){
            if(current==null)stopSelf()
            if(current!=id)return START_NOT_STICKY
            when(intent.action){
                "recMark"->mark(item,"نکتهٔ مهم")
                "recPause"->{paused=true;mark(item,"مکث")}
                "recResume"->resumeOrStop(false)
                "recStop"->resumeOrStop(true)
            }
            return START_NOT_STICKY
        }
        if(current!=null)return START_NOT_STICKY
        if(!item.meta.exists()){stopSelf();return START_NOT_STICKY}
        if(!microphone.compareAndSet(false,true)){message("ابتدا دیکته را متوقف کنید");stopSelf();return START_NOT_STICKY}
        current=id
        liveText=""
        elapsed=((item.audio.length()-44)/32).coerceAtLeast(0)
        paused=false
        finished=false
        try{notify(item,"در حال ضبط",-1,start=true)}
        catch(_:Exception){
            current=null
            microphone.set(false)
            message("دسترسی ضبط فعال نیست. ضبط را از صفحهٔ برنامه شروع کنید.")
            stopSelf()
            return START_NOT_STICKY
        }
        Thread{
            val m=item.meta.obj()
            runCatching{capture(item)}.onFailure{cause=it.message?:"وقفه در ضبط"}
            runCatching{
                sealWav(item.audio)
                if(cause.isNotBlank())mark(item,cause)
                m.put("to",elapsed).put("state","آمادهٔ تبدیل").put("error",cause)
                m.remove("hash")
                item.meta.atomic(m.toString())
            }
            liveText=""
            current=null
            microphone.set(false)
            stopSelf()
        }.start()
        return START_NOT_STICKY
    }
    @Suppress("MissingPermission")
    private fun capture(item:MediaJob){
        val audio=getSystemService(AudioManager::class.java)
        val meta=item.meta.obj()
        val chunks=java.util.concurrent.ArrayBlockingQueue<ShortArray>(20)
        val closed=AtomicBoolean()
        // Inference never blocks the WAV writer. A slow device can skip preview frames.
        val preview=Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            try{
                val pack=meta.getString("pack")
                val code=meta.getString("code")
                val spec=if(pack==BASE)Native.prepare(this) else modelSpec(pack,code)
                val language=when(code){"fa"->0;"en"->1;else->2}
                val state=IntArray(2)
                var samples=0
                var previous=""
                while(!closed.get()){
                    val block=chunks.take()
                    if(block.isEmpty())break
                    if(samples==0)check(Native.start(spec,language))
                    samples+=block.size
                    val flush=samples>=16000*30
                    val draft=checkNotNull(Native.step(block,block.size,flush,state))
                    liveText=(previous+draft).takeLast(150)
                    if(flush){
                        previous=liveText+" "
                        Native.close()
                        samples=0
                    }
                }
            }catch(_:Exception){liveText="پیش‌نمایش در دسترس نیست. ضبط ادامه دارد."}
            finally{runCatching{Native.close()}}
        },"meeting-preview")
        val rec=AudioRecord(1,16000,16,2,maxOf(8192,AudioRecord.getMinBufferSize(16000,16,2)))
        try{
            preview.start()
            RandomAccessFile(item.audio,"rw").use{out->
                if(out.length()==0L)out.write(ByteArray(44))
                out.seek(out.length())
                val bytes=ByteArray(4096)
                val data=ShortArray(2048)
                var route:Int?=null
                var last=-1L
                while(!finished){
                    if(paused){
                        if(rec.recordingState==AudioRecord.RECORDSTATE_RECORDING)rec.stop()
                        notify(item,"مکث · "+clockMs(elapsed),-1,true)
                        synchronized(gate){
                            if(paused && !finished){
                                keepAwake(false)
                                while(paused && !finished)gate.wait()
                            }
                        }
                        continue
                    }
                    check(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==0 && audio.mode !in 2..3){"وقفهٔ تماس یا مجوز"}
                    if(rec.recordingState!=AudioRecord.RECORDSTATE_RECORDING){
                        rec.startRecording()
                        check(rec.recordingState==AudioRecord.RECORDSTATE_RECORDING){"میکروفون در دسترس نیست"}
                        last=-1
                    }
                    val n=rec.read(bytes,0,bytes.size)
                    check(n>0){"ارتباط میکروفون قطع شد"}
                    val device=rec.routedDevice?.id
                    if(route!=null && device!=null && route!=device)error("مسیر میکروفون عوض شد")
                    if(device!=null)route=device
                    if(Build.VERSION.SDK_INT>=29 && rec.activeRecordingConfiguration?.isClientSilenced==true)error("ورودی میکروفون قطع شد")
                    check(item.dir.usableSpace>16000000 && out.length()<3999990000L){"فضای ضبط کافی نیست"}
                    out.write(bytes,0,n)
                    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(data,0,n/2)
                    levels=envelope(data,n/2)
                    if(preview.isAlive){
                        val frame=data.copyOf(n/2)
                        if(!chunks.offer(frame)){chunks.poll();chunks.offer(frame)}
                    }
                    elapsed=(out.length()-44)/32
                    if(last!=elapsed/1000){
                        last=elapsed/1000
                        sealWav(item.audio)
                        notify(item,"در حال ضبط · "+meetingTime(elapsed),-1)
                    }
                }
            }
        }finally{
            closed.set(true)
            chunks.offer(ShortArray(0))
            rec.release()
            preview.join()
        }
    }
    override fun onDestroy(){
        synchronized(gate){finished=true;gate.notifyAll()}
        super.onDestroy()
    }
}
