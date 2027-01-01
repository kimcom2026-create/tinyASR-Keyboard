package io.tiny.voice

import android.app.*
import android.content.*
import android.media.*
import android.os.*
import android.net.Uri
import android.view.*
import android.widget.*
import java.io.*
import org.json.*

class Meeting:MediaPage(){
    private var video=false
    private var current:MediaJob?=null
    private var selectedPack=BASE
    private var code="fa"
    private var route="home"
    private var track=0
    private var start=0L
    private var end=0L
    private var showTime=true
    private var lang=0
    private var turns=JSONArray()
    private var search=""
    private var awaiting:(()->Unit)?=null
    private val job get()=checkNotNull(current)
    private val main=Handler(Looper.getMainLooper())

    private val micPermission=android.Manifest.permission.RECORD_AUDIO

    private var ticking:Runnable?=null
    private fun editor(p:MediaJob){
        home()
        startActivityForResult(Intent(this,CaptionEditor::class.java).putExtra("job",p.id),13)
    }
    private var foreground=false
    private fun watch(interval:Long=800,block:()->Unit){
        ticking?.let{main.removeCallbacks(it)}
        val task=object:Runnable{
            override fun run(){
                if(!foreground || ticking!==this)return
                block()
                if(ticking===this && foreground)main.postDelayed(this,interval)
            }
        }
        ticking=task
        if(foreground)main.postDelayed(task,interval)
    }
    override fun onStart(){
        super.onStart()
        foreground=true
        ticking?.let{main.post(it)}
    }
    override fun onStop(){
        foreground=false
        ticking?.let{main.removeCallbacks(it)}
        super.onStop()
    }
    private fun reset(page:String){
        ticking=null
        main.removeCallbacksAndMessages(null)
        stopPlayer()
        generation++
        route=page
        screen.clear()
    }
    override fun onDestroy(){generation++;reader.shutdownNow();main.removeCallbacksAndMessages(null);super.onDestroy()}
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        video=state?.getBoolean("video")?:intent.getBooleanExtra("video",false)
        val id=if(state!=null)state.getString("job") else intent.getStringExtra("job")
        showTime=choice("meetingTimes")==0
        migrate()
        val media=intent.data
        when{
            id!=null && job(id).meta.exists()->open(job(id))
            state==null && media!=null->inspectFile(media,false)
            else->home()
        }
    }
    override fun onSaveInstanceState(out:Bundle){
        out.putBoolean("video",video)
        out.putString("job",current?.id)
        super.onSaveInstanceState(out)
    }
    private fun migrate(){
        val old=File(noBackupFilesDir,"meetings")
        old.listFiles().orEmpty().filter{it.extension=="wav"}.forEach{file->
            val id=file.nameWithoutExtension.toLongOrNull()?:return@forEach
            val project=job(id.toString())
            val transcript=File(old,file.name+".json")
            project.dir.mkdirs()
            if(transcript.isFile && !project.transcript.exists())transcript.renameTo(project.transcript)
            if(transcript.exists())return@forEach
            val m=JSONObject().put("name","جلسه · "+java.text.SimpleDateFormat("yyyy/MM/dd HH:mm",java.util.Locale.US).format(java.util.Date(id)))
                .put("track",0).put("code",if(project.transcript.obj().optInt("lang")==1)"en" else "fa")
                .put("pack",BASE).put("revision",ASR_REV).put("to",(file.length()-44)/32)
                .put("legacy",project.transcript.exists()).put("state",if(project.transcript.exists())"تکمیل‌شده" else "آمادهٔ تبدیل")
            project.meta.atomic(m.toString())
            file.renameTo(project.audio)
        }
    }
    private val reader=java.util.concurrent.Executors.newSingleThreadExecutor()
    @Volatile private var generation=0
    private fun previewText(p:MediaJob,compact:Boolean)=with(screen){
        val token=generation
        val box=text("",if(compact)14 else 16).apply{
            setLineSpacing(dp(3).toFloat(),1f)
            setPadding(dp(14),dp(10),dp(14),dp(10))
            background=ui.round(ui.bg,14)
            visibility=View.GONE
            if(compact){maxLines=3;ellipsize=android.text.TextUtils.TruncateAt.END}
            else setTextIsSelectable(true)
        }
        add(box,3)
        val isMovie=video
        reader.execute{
            if(token!=generation)return@execute
            val result=runCatching{
                val limit=if(compact)3 else Int.MAX_VALUE
                if(!isMovie && p.transcript.exists()){
                    val data=p.transcript.obj().getJSONArray("turns")
                    (0 until minOf(limit,data.length())).joinToString("\n\n"){body(data.getJSONObject(it))}
                }else{
                    val saved=p.edits.obj()
                    val rows=saved.optJSONArray("rows")
                    val parts=saved.optJSONArray("parts")
                    val seen=if(parts==null)emptySet() else List(parts.length()){parts.getLong(it)}.toSet()
                    val words=if(rows==null && !compact)p.timeline.all() else p.timeline.starts().asSequence()
                        .filterNot{it in seen}.take(if(compact)1 else Int.MAX_VALUE).flatMap{p.timeline.read(it)?.words.orEmpty()}.toList()
                    if(isMovie){
                        val layout=CaptionLayout(p.meta.obj().optInt("chars",26))
                        (rows?.captions().orEmpty()+layout.split(words)).sortedBy{it.start}.take(limit).joinToString("\n"){it.text}
                    }else wordText(words)
                }
            }.getOrDefault("")
            main.post{
                if(token!=generation || result.isBlank())return@post
                box.visibility=View.VISIBLE
                box.text=if(compact)result.take(300) else result
                if(compact)box.setOnClickListener{open(p)}
            }
        }
    }
    private fun home(){
        reset("home")
        current=null
        selectedPack=pack()
        code=sourceCode()
        showTime=choice("meetingTimes")==0
        history.clear()
        with(screen){
            header(if(video)"ساخت زیرنویس" else "ضبط و متن جلسه",{finish()})
            if(!video){
                add(primary("ضبط جلسه"){recordOptions()},12)
                add(link("انتخاب فایل صوتی"){picker(false)})
            }else add(primary("انتخاب ویدیو"){picker(false)},12)
            section(if(video)"پروژه‌های زیرنویس" else "ضبط‌ها و فایل‌ها")
            val jobs=jobsList().filter{it.meta.obj().optBoolean("video")==video}
            if(jobs.isEmpty())note("فایل‌ها و نتیجهٔ پردازش روی همین گوشی می‌مانند.")
            val live=mutableMapOf<MediaJob,TextView>()
            for(p in jobs){
                val remove=if(active(p))null else icon(R.drawable.trash,"حذف "+p.label(),Tone.STOP){deleteJob(p)}
                val label=rowItem(p.label(),status(p),remove){open(p)}
                if(!active(p))previewText(p,true)
                if(active(p))live[p]=label
            }
            if(live.isNotEmpty())watch{
                val iter=live.iterator()
                while(iter.hasNext()){
                    val (p,label)=iter.next()
                    val running=active(p)
                    val value=status(p)
                    if(label.text!=value)label.text=value
                    if(!running){home();return@watch}
                }
                if(live.isEmpty())ticking=null
            }
        }
    }
    private fun picker(relink:Boolean){
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType(if(relink)"*/*" else if(video)"video/*" else "*/*")
            .addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),if(relink)12 else 11)
    }
    override fun onActivityResult(request:Int,result:Int,data:Intent?){
        super.onActivityResult(request,result,data)
        if(request==13){
            val id=data?.getStringExtra("job")
            if(result==RESULT_OK && id!=null && job(id).meta.exists())open(job(id),details=true)
            else home()
            return
        }
        if(request !in 11..12 || result!=RESULT_OK)return
        val uri=data?.data?:return
        runCatching{contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)}
        inspectFile(uri,request==12)
    }
    private fun inspectFile(uri:Uri,relink:Boolean){
        if(!relink)home()
        var info:Source?=null
        background({
            info=try{inspect(uri)}catch(_:IOException){error("رسانه خراب یا پشتیبانی‌نشده است. فایل دیگری را امتحان کنید.")}
        }){
            val source=checkNotNull(info)
            val persistent=contentResolver.persistedUriPermissions.any{it.uri==uri && it.isReadPermission}
            fun proceed(){
                if(relink){
                    val p=job
                    val m=p.meta.obj()
                    background({
                        val temp=File(p.dir,"restore.tmp")
                        try{
                            val hash=fingerprint(uri,if(persistent)null else temp)
                            check(m.has("hash") && hash==m.str("hash") && source.tracks.any{it.index==m.optInt("track") &&
                                (!m.has("trackInfo") || it.label==m.str("trackInfo"))}){"هویت فایل تأیید نشد. پروژهٔ جدید بسازید."}
                            if(!persistent)check(temp.renameTo(p.copy))
                            m.put("uri",uri.toString()).put("needsCopy",false)
                            p.meta.atomic(m.toString())
                        }finally{temp.delete()}
                    }){open(p)}
                }else{
                    if(source.width>0)video=true
                    if(video && source.width==0){message("یک فایل ویدیویی انتخاب کنید.");return}
                    track=0
                    start=0
                    end=source.duration
                    setup(uri,source,!persistent)
                }
            }
            if(persistent)proceed()
            else ask("کپی خصوصی","مجوز موقت است. برای ادامه پس از خروج، یک کپی لازم است. حجم "+
                if(source.size>0)"%.1f MiB".format(source.size/1048576.0) else "نامشخص است؛ هنگام کپی فضا بررسی می‌شود.","ادامه"){proceed()}
        }
    }
    private fun config(refresh:()->Unit)=with(screen){
        fun modelName(id:String)=codes(id).filter{it!="auto"}.joinToString("، "){languageName(it)}.ifEmpty{id}
        item("مدل گفتار",modelName(selectedPack)){
            val packs=listOf(BASE)+File(noBackupFilesDir,"v1").listFiles().orEmpty().filter{it.extension=="tzf" && it.nameWithoutExtension!=BASE}.map{it.nameWithoutExtension}
            choose("مدل گفتار",packs.map(::modelName)+"دریافت مدل دیگر",packs.indexOf(selectedPack)){i->
                if(i==packs.size)openModels() else{
                    selectedPack=packs[i]
                    code=codes(selectedPack).firstOrNull()?:"auto"
                    refresh()
                }
            }
        }
        item("زبان گفتار",languageName(code)){
            val list=speechLanguages(selectedPack)
            choose("زبان گفتار",list.map{it.label},list.indexOfFirst{it.model==selectedPack && it.code==code}){
                selectedPack=list[it].model
                code=list[it].code
                refresh()
            }
        }
    }
    private fun newProject(name:String):MediaJob{
        val p=job(System.currentTimeMillis().toString())
        p.dir.mkdirs()
        p.meta.atomic(JSONObject().put("name",name).put("pack",selectedPack).put("revision",ASR_REV)
            .put("code",code).put("video",video).put("track",0).put("state","آمادهٔ تبدیل").toString())
        return p
    }
    private fun setup(uri:Uri,source:Source,copy:Boolean){
        reset("setup")
        val audio=source.tracks[track]
        with(screen){
            header("بررسی رسانه",{home()})
            note(source.name+" · "+if(source.duration==0L)"مدت نامشخص" else clockMs(source.duration))
            config{setup(uri,source,copy)}
            item("مسیر صوتی",audio.label){
                choose("انتخاب صدا",source.tracks.map{it.label},track){track=it;setup(uri,source,copy)}
            }
            val listen=icon(R.drawable.ic_headphones,"شنیدن نمونهٔ ۸ ثانیه‌ای"){
                stopPlayer()
                val p=MediaPlayer()
                player=p
                runCatching{preview(uri,audio.index,start,start+8000,p){
                    content.postDelayed({if(player===p)stopPlayer()},8000)
                }}.onFailure{message("پخش این مسیر ممکن نیست")}
            }
            if(video){
                item("شروع",clockMs(start)){field("شروع · ساعت:دقیقه:ثانیه",clockMs(start)){s->
                    runCatching{start=parseMs(s);setup(uri,source,copy)}.onFailure{message("زمان نامعتبر است")}
                }}
                item("پایان",if(end==0L)"پایان فایل" else clockMs(end)){field("پایان",clockMs(end)){s->
                    runCatching{end=parseMs(s);setup(uri,source,copy)}.onFailure{message("زمان نامعتبر است")}
                }}
            }
            val process=primary(if(video)"ساخت زیرنویس" else "تبدیل به متن"){
                if(end!=0L && end<=start || source.duration>0 && (start>=source.duration || end>source.duration)){
                    message("بازه را بررسی کنید")
                }else permissions(false){
                    val p=newProject(source.name)
                    val props=p.meta.obj().put("uri",uri.toString()).put("needsCopy",copy).put("size",source.size)
                        .put("track",audio.index).put("trackInfo",audio.label).put("from",start).put("to",end)
                        .put("duration",source.duration).put("width",source.width).put("height",source.height)
                    p.meta.atomic(props.toString())
                    runJob(p)
                }
            }
            add(ui.row().apply{
                addView(process,LinearLayout.LayoutParams(0,-2,1f))
                addView(listen)
            },16)
        }
    }
    private fun permissions(mic:Boolean,action:()->Unit){
        val needs=mutableListOf<String>()
        if(mic && checkSelfPermission(micPermission)!=0)needs+=micPermission
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=0)
            needs+=android.Manifest.permission.POST_NOTIFICATIONS
        if(needs.isEmpty())action() else{
            awaiting=action
            requestPermissions(needs.toTypedArray(),22)
        }
    }
    override fun onRequestPermissionsResult(code:Int,permissions:Array<out String>,results:IntArray){
        super.onRequestPermissionsResult(code,permissions,results)
        val block=awaiting
        awaiting=null
        if(micPermission in permissions && checkSelfPermission(micPermission)!=0)message("مجوز میکروفون لازم است")
        else block?.invoke()
    }
    private fun recordOptions(){
        reset("setup")
        with(screen){
            header("ضبط جلسه",{home()})
            config{recordOptions()}
            note("قبل از ضبط، حاضران را مطلع کنید. صدا ابتدا روی گوشی ذخیره می‌شود.")
            add(primary("شروع ضبط"){
                permissions(true){
                    if(microphone.get()){message("میکروفون در حال استفاده است");return@permissions}
                    val now=System.currentTimeMillis()
                    val title="جلسه · "+java.text.SimpleDateFormat("yyyy/MM/dd HH:mm",java.util.Locale.US).format(java.util.Date(now))
                    val p=newProject(title)
                    p.meta.atomic(p.meta.obj().put("date",now).toString())
                    startMic(p)
                }
            },16)
        }
    }
    private fun startMic(p:MediaJob){
        control(p,"recStart")
        current=p
        main.postDelayed({open(p)},400)
    }
    private fun recording(p:MediaJob){
        reset("record")
        with(screen){
            header("ضبط جلسه",{home()})
            val status=ui.label("")
            val timer=ui.label("",28).apply{textDirection=View.TEXT_DIRECTION_LTR}
            val meter=VoiceMeter(this@Meeting,Palette(ui)).apply{minimumHeight=dp(108);stage(Stage.LIVE);contentDescription="پایان ضبط";setOnClickListener{control(p,"recStop")}}
            val pause=icon(R.drawable.ic_pause,"مکث"){control(p,if(MeetingRecorder.paused)"recResume" else "recPause")}
            add(status,8)
            add(timer)
            add(meter)
            add(strip(pause,icon(R.drawable.ic_plus,"ثبت لحظهٔ مهم",Tone.IRIS){control(p,"recMark");message("نشانگر ثبت شد")},
                icon(R.drawable.ic_stop,"پایان و ذخیرهٔ صدا",Tone.STOP){control(p,"recStop")}),4)
            section("متن زنده")
            val live=text("در انتظار گفتار…",16).apply{
                minHeight=dp(72)
                setPadding(dp(12),dp(10),dp(12),dp(10))
                background=ui.round(ui.bg,14)
                gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL
            }
            add(live)
            val silence=FloatArray(4)
            watch(140){
                if(MeetingRecorder.current!=p.id){
                    val m=p.meta.obj()
                    if(m.str("error").isBlank() && m.optLong("to")>0 && !active(p) && !p.transcript.exists())
                        runJob(p) else open(p)
                    return@watch
                }
                val preview=MeetingRecorder.liveText.ifBlank{"در انتظار متن زنده…"}
                if(live.text!=preview)live.text=preview
                val paused=MeetingRecorder.paused
                val levels=MeetingRecorder.levels
                val hint=when{paused->"مکث";levels.maxOrNull()==0f->"صدای ورودی ضعیف است";else->"در حال ضبط"}
                if(status.text!=hint)status.text=hint
                val time=meetingTime(MeetingRecorder.elapsed)
                if(timer.text!=time)timer.text=time
                if(paused!=pause.isSelected){
                    pause.isSelected=paused
                    if(paused)pause.symbol(R.drawable.ic_play,"ادامه") else pause.symbol(R.drawable.ic_pause,"مکث")
                }
                meter.update(if(paused)silence else levels,0f)
            }
        }
    }
    private fun active(p:MediaJob)=MediaTasks.active==p.id || p.id in MediaTasks.queue || MeetingRecorder.current==p.id
    private fun status(p:MediaJob):String{
        val m=p.meta.obj()
        if(MeetingRecorder.current==p.id)return "ضبط · "+meetingTime(MeetingRecorder.elapsed)
        val state=m.str("state")
        val label=if(!active(p) && state in listOf("در صف","آماده‌سازی صدا","در حال پردازش","خلاصه‌سازی"))"مکث" else state
        val from=m.optLong("from")
        val end=m.optLong("to")
        val cursor=m.optLong("cursor",from)
        val progress=if(end>from && cursor>from)" · ${(cursor-from)*100/(end-from)}٪" else ""
        return label+progress+" · "+meetingTime(if(cursor>from)cursor else end)
    }
    private fun runJob(p:MediaJob){
        control(p,"run")
        current=p
        reset("waiting")
        screen.add(ProgressCard(this).apply{update(-1,"در حال آماده‌سازی…")})
        main.postDelayed({open(p)},400)
    }
    private fun open(p:MediaJob,details:Boolean=false){
        current=p
        val m=p.meta.obj()
        video=m.optBoolean("video")
        if(MeetingRecorder.current==p.id){recording(p);return}
        if(video && !details && !active(p) && p.timeline.starts().isNotEmpty()){
            editor(p)
            return
        }
        reset("project")
        if(p.audio.exists() && m.optLong("to")!=(p.audio.length()-44)/32){
            sealWav(p.audio)
            val duration=(p.audio.length()-44)/32
            m.put("to",duration).put("error","ضبط قطع شد · "+meetingTime(duration))
            p.meta.atomic(m.toString())
        }
        if(!video && !active(p) && (p.transcript.exists() || p.timeline.starts().isNotEmpty())){
            val token=generation
            screen.header("متن جلسه",{home()})
            reader.execute{
                val result=runCatching{
                    if(p.transcript.exists())p.transcript.readText()
                    else JSONObject().put("turns",groupWords(p.timeline.all())).put("lang",if(m.str("code")=="en")1 else 0).toString()
                }
                main.post{
                    if(token!=generation)return@post
                    runCatching{restore(result.getOrThrow())}.onSuccess{render()}.onFailure{
                        screen.note("خواندن متن جلسه ممکن نشد.")
                        playerBar(p,m)
                    }
                }
            }
            return
        }
        with(screen){
            header(if(video)"زیرنویس" else "جلسه",{home()})
            note(p.label()+" · "+languageName(m.str("code")))
            if(!active(p))section(status(p))
            if(m.str("error").isNotBlank())note(m.str("error"))
            if(active(p)){
                val running=MediaTasks.active==p.id
                val card=ProgressCard(this@Meeting)
                add(card,12)
                val stop=icon(R.drawable.ic_stop,"توقف و نگهداری نتیجه",Tone.STOP){control(p,"stop")}
                val pause=icon(R.drawable.ic_pause,"مکث"){control(p,"pause")}
                add(if(running)strip(pause,stop) else strip(stop),16)
                fun updateCard(){
                    val meta=p.meta.obj()
                    val from=meta.optLong("from")
                    val end=meta.optLong("to").takeIf{it>from}?:meta.optLong("duration")
                    val cursor=meta.optLong("cursor",from)
                    val pct=if(end>from)((cursor-from)*100/(end-from)).toInt() else -1
                    card.update(pct,meta.str("state")+"  ·  "+meetingTime(cursor))
                }
                updateCard()
                watch{if(!active(p)||running!=(MediaTasks.active==p.id))open(p,details=p.meta.obj().str("state")!="تکمیل‌شده") else updateCard()}
            }else{
                val done=m.str("state")=="تکمیل‌شده"
                val hasText=p.transcript.exists()
                val hasParts=p.timeline.starts().isNotEmpty()
                val actions=mutableListOf<View>()
                if(video && hasParts)actions+=icon(R.drawable.subtitles,"پیش‌نمایش، ویرایش و ترجمه",Tone.MAIN){
                    editor(p)
                }
                if(!done && (!hasText || video)){
                    val action=if(hasParts)"ادامه از آخرین بخش ذخیره‌شده" else "تبدیل به متن"
                    add(primary(action){permissions(false){runJob(p)}}.apply{contentDescription=action},10)
                    if(m.has("error") && m.str("error").isNotBlank() && m.has("hash")){
                        val pos=p.timeline.next(m.optLong("from"))
                        val until=if(m.optLong("to")>0)minOf(pos+16000,m.optLong("to")) else pos+16000
                        if(until>pos)item("رد کردن بازهٔ مشکل‌دار",clockMs(pos)+" – "+clockMs(until)){
                            ask("ثبت بازهٔ ناقص","این قسمت پردازش نشود؟"){
                                p.timeline.commit(Piece(pos,until,emptyList(),true))
                                runJob(p)
                            }
                        }
                    }
                }
                if(hasParts && !done)p.gaps().forEach{note("ناقص · $it")}
                if(p.audio.exists() && !hasText && !hasParts)item("ادامهٔ ضبط"){permissions(true){startMic(p)}}
                playerBar(p,m,actions)
                if(hasParts || hasText){
                    section(if(video)"متن زیرنویس" else "متن جلسه")
                    previewText(p,false)
                }
            }
        }
    }
    private fun deleteJob(p:MediaJob){
        ask("حذف پروژه",p.label()+"\nمتن و فایل‌های ذخیره‌شده در برنامه حذف شوند؟","حذف"){
            if(active(p))message("ابتدا پردازش را متوقف کنید")
            else{
                stopPlayer()
                if(!p.dir.deleteRecursively())message("حذف کامل نشد")
                home()
            }
        }
    }

    private fun playerBar(p:MediaJob,m:JSONObject,extra:List<View> = emptyList(),
                          timeToggle:View?=null,saveText:(()->Unit)?=null,
                          highlight:(Long)->Unit={}):(Long)->Unit{
        val ui=screen.ui
        val base=m.optLong("from")
        val end=m.optLong("to").takeIf{it>base}?:m.optLong("duration")
        val seek=SeekBar(this).apply{
            max=end.coerceIn(1,Int.MAX_VALUE.toLong()).toInt()
            min=base.coerceIn(0,max.toLong()).toInt()
            layoutDirection=View.LAYOUT_DIRECTION_LTR
            contentDescription="موقعیت پخش"
        }
        val time=ui.label("",12).apply{textDirection=View.TEXT_DIRECTION_LTR;setTextColor(ui.muted)}
        val available=p.audio.exists() || p.copy.exists() || m.str("uri").isNotBlank()
        lateinit var button:ImageView
        var ready=false
        var playing=false
        var dragging=false
        fun status(on:Boolean){
            playing=on
            if(on)button.symbol(R.drawable.ic_pause,"مکث پخش") else button.symbol(R.drawable.ic_play,"پخش صدا")
        }
        fun position(value:Long){
            val ms=value.coerceIn(seek.min.toLong(),seek.max.toLong())
            seek.progress=ms.toInt()
            time.text=meetingTime(ms)+" / "+meetingTime(seek.max.toLong())
            highlight(ms)
        }
        fun jump(at:Long){
            if(!available)return
            position(at)
            stopPlayer()
            ready=false
            val mp=MediaPlayer()
            player=mp
            status(true)
            fun failed(){
                if(player!==mp)return
                stopPlayer();ready=false;status(false)
                message("پخش ممکن نشد. دسترسی به فایل را بررسی کنید.")
            }
            runCatching{
                mp.setDataSource(this,p.source(m))
                mp.setOnErrorListener{_,_,_->failed();true}
                mp.setOnPreparedListener{
                    if(player!==mp)return@setOnPreparedListener
                    runCatching{
                        if(end<=base)seek.max=mp.duration.coerceAtLeast(1)
                        val track=m.optInt("track",0)
                        if(mp.trackInfo.getOrNull(track)?.trackType==MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO)mp.selectTrack(track)
                        ready=true
                        mp.seekTo(at,MediaPlayer.SEEK_CLOSEST)
                        if(playing)mp.start()
                    }.onFailure{failed()}
                }
                mp.setOnCompletionListener{
                    if(player===mp){stopPlayer();ready=false;status(false);position(base)}
                }
                mp.prepareAsync()
            }.onFailure{failed()}
        }
        button=screen.icon(R.drawable.ic_play,"پخش صدا",Tone.MAIN){
            val mp=player
            when{
                mp==null->jump(if(seek.progress==seek.max)base else seek.progress.toLong())
                !ready->{stopPlayer();status(false)}
                playing->{mp.pause();status(false)}
                else->{mp.start();status(true)}
            }
        }
        button.isEnabled=available
        if(!available)button.alpha=.32f
        seek.isEnabled=available
        seek.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
            override fun onStartTrackingTouch(v:SeekBar){dragging=true}
            override fun onProgressChanged(v:SeekBar,n:Int,manual:Boolean){if(manual)position(n.toLong())}
            override fun onStopTrackingTouch(v:SeekBar){
                dragging=false
                if(ready && player!=null)player?.seekTo(v.progress.toLong(),MediaPlayer.SEEK_CLOSEST)
                else if(playing)jump(v.progress.toLong())
            }
        })
        val panel=ui.row(true).apply{setBackgroundColor(ui.bg);setPadding(dp(12),0,dp(12),dp(5))}
        if(available)panel.addView(ui.row().apply{
            layoutDirection=View.LAYOUT_DIRECTION_LTR
            addView(time)
            addView(seek,LinearLayout.LayoutParams(0,dp(36),1f))
        },-1,-2)
        val bar=ui.row()
        fun add(v:View){bar.addView(v,LinearLayout.LayoutParams(0,dp(48),1f))}
        add(button)
        extra.forEach{add(it)}
        if(timeToggle!=null)add(timeToggle)
        if(saveText!=null || p.audio.length()>44)add(screen.icon(R.drawable.ic_export,"ذخیره"){
            fun wav(){saveAs(p.audio,"tinyASR-${p.id}.wav",false)}
            if(saveText==null)wav() else if(p.audio.length()<=44)saveText()
            else choose("ذخیره",listOf("متن جلسه","صدای اصلی (WAV)")){if(it==0)saveText() else wav()}
        })
        add(screen.icon(R.drawable.trash,"حذف پروژه",Tone.STOP){deleteJob(p)})
        add(screen.icon(R.drawable.ic_more,"گزینه‌های بیشتر"){
            val menu=linkedMapOf<String,()->Unit>()
            if(!p.audio.exists())menu["انتخاب دوبارهٔ فایل"]={picker(true)}
            val marks=p.markers.array()
            if(marks.length()>0)menu["نشانگرهای جلسه"]={
                choose("نشانگرها",List(marks.length()){i->val a=marks.getJSONArray(i);meetingTime(a.getLong(0))+" · "+a.getString(1)}){i->jump(marks.getJSONArray(i).getLong(0))}
            }
            if(p.audio.exists() || p.copy.exists())menu["حذف صدای محلی"]={
                ask("حذف صدای محلی","صدای ذخیره‌شده در برنامه حذف شود؟ متن باقی می‌ماند.","حذف"){
                    stopPlayer()
                    p.audio.delete()
                    p.copy.delete()
                    open(p)
                }
            }
            if(p.transcript.exists() || p.timeline.starts().isNotEmpty())menu["حذف متن و زمان‌ها"]={
                ask("حذف متن و زمان‌ها","متن، زمان‌ها و ویرایش‌های این پروژه حذف شوند؟","حذف"){
                    p.timeline.starts().forEach{p.timeline.file(it).delete()}
                    p.transcript.delete()
                    p.edits.delete()
                    p.meta.atomic(m.put("state","آمادهٔ تبدیل").put("cursor",base).put("legacy",false).toString())
                    history.clear()
                    open(p)
                }
            }
            val temporary=p.dir.listFiles().orEmpty().filter{it.extension=="tmp"}
            if(temporary.isNotEmpty())menu["پاک کردن فایل‌های موقت"]={
                ask("فایل‌های موقت","فایل‌های موقت این پروژه پاک شوند؟","حذف"){temporary.forEach{it.delete()}}
            }
            if(menu.isEmpty()){message("گزینهٔ دیگری موجود نیست");return@icon}
            choose("گزینه‌های بیشتر",menu.keys.toList()){menu.values.elementAt(it)()}
        })
        panel.addView(bar,-1,-2)
        screen.pinned.addView(panel,-1,-2)
        position(base)
        watch(180){
            val mp=player
            if(mp==null){if(playing)status(false);ready=false}
            else if(playing && ready && !dragging){
                val now=mp.currentPosition.toLong()
                if(end>base && now>=end){stopPlayer();ready=false;status(false);position(base)} else position(now)
            }
        }
        return ::jump
    }
    private fun data()=job.transcript
    private fun list()=turns.objects()
    private fun body(t:JSONObject)=t.optString("translated",t.original())
    private fun input(title:String,value:String,accept:(String)->Unit)=field(title,value,accept)
    private fun toast(value:String)=message(value)
    private fun saveSession(){
        data().atomic(snapshot())

    }
    private fun prepareExport(visible:List<JSONObject>,ext:String,timed:Boolean){
        val output=File(cacheDir,"meeting-${System.nanoTime()}.$ext")
        val p=job
        val m=p.meta.obj()
        background({
            if(ext in listOf("srt","vtt")){
                val captions=visible.flatMap{t->
                    val words=t.getJSONArray("words").words()
                    CaptionLayout().split(words)
                }
                output.writeText(subtitleText(captions,ext=="vtt"))
            }else{
                val rows=visible.map{SpeechLine(it.getLong("start"),it.getLong("end"),body(it))}
                MeetingOutput.write(output,rows,timed,lang==0)
            }
        }){
            val suffix=if(p.gaps(m).isNotEmpty())"-partial" else if(timed)"-timed" else ""
            saveAs(output,"tinyASR-${p.id}$suffix.$ext")
        }
    }
    private fun turn(words:JSONArray)=JSONObject().put("words",words)
        .put("start",words.getJSONArray(0).getLong(0)).put("end",words.getJSONArray(words.length()-1).getLong(1))
    private fun append(t:JSONObject,extra:JSONArray){
        val w=t.getJSONArray("words")
        for(i in 0 until extra.length())w.put(extra.get(i))
        t.put("end",w.getJSONArray(w.length()-1).getLong(1))
    }
    private fun snapshot()=JSONObject().put("turns",turns).put("lang",lang).toString()
    private fun restore(raw:String){
        val obj=JSONObject(raw)
        turns=obj.getJSONArray("turns")
        for(i in 0 until turns.length())turns.getJSONObject(i).remove("id")
        lang=obj.getInt("lang")
    }
    private val history=ArrayDeque<String>()
    private fun change(action:()->Unit){
        val old=snapshot()
        try{
            action()
            saveSession()
            history.addLast(old)
            while(history.size>8 || history.size>1 && history.sumOf{it.length.toLong()}>4000000L)history.removeFirst()
        }
        catch(_:Exception){restore(old);toast("تغییر ذخیره نشد")}
        render(search)
    }
    private fun export(visible:List<JSONObject>){
        val formats=listOf("متن ساده  (TXT)","سند پی‌دی‌اف  (PDF)","سند ورد  (DOCX)",
            "زیرنویس  (SRT)","زیرنویس وب  (VTT)","دادهٔ زمان‌دار  (JSON)")
        val extensions=listOf("txt","pdf","docx","srt","vtt","json")
        val timed=CheckBox(this).apply{
            text="درج زمان شروع و پایان هر بخش"
            isChecked=showTime
            setPadding(dp(8),dp(6),dp(8),dp(6))
        }
        val dialog=AlertDialog.Builder(this).heading(if(search.isEmpty())"ذخیرهٔ متن جلسه" else "ذخیرهٔ نتایج جست‌وجو")
            .setItems(formats.toTypedArray()){_,index->
                prepareExport(visible,extensions[index],timed.isChecked)
            }.setView(FrameLayout(this).apply{setPadding(dp(16),0,dp(16),0);addView(timed)})
            .setNegativeButton("انصراف",null).create()
        dialog.window?.decorView?.layoutDirection=View.LAYOUT_DIRECTION_RTL
        dialog.show()
        dialog.polish()
    }

    private fun edit(i:Int){
        val t=turns.getJSONObject(i)
        val words=t.getJSONArray("words")
        val actions=linkedMapOf<String,()->Unit>()
        actions["ویرایش متن"]={
            input("متن بخش",body(t)){value->
                if(value.isNotBlank())change{
                    val word=JSONArray().put(t.getLong("start")).put(t.getLong("end")).put(false).put(value)
                    t.put("words",JSONArray().put(word))
                }
            }
        }
        if(words.length()>1)actions["تقسیم پیش از کلمه…"]={
            AlertDialog.Builder(this).setNegativeButton("بازگشت",null).setItems((1 until words.length()).map{meetingTime(words.getJSONArray(it).getLong(0))+"  "+words.getJSONArray(it).getString(3)}.toTypedArray()){_,k->
                change{
                    val parts=List(words.length()){words.getJSONArray(it)}
                    val copy=list().toMutableList()
                    copy[i]=turn(JSONArray(parts.take(k+1))).put("manual",true)
                    copy.add(i+1,turn(JSONArray(parts.drop(k+1))).put("manual",true))
                    turns=JSONArray(copy)
                }
            }.show().polish()
        }
        val next=turns.optJSONObject(i+1)
        if(next!=null)actions["ادغام با بخش بعد"]={
            change{append(t,next.getJSONArray("words"));t.put("manual",true);turns.remove(i+1)}
        }
        AlertDialog.Builder(this).setNegativeButton("بازگشت",null).setItems(actions.keys.toTypedArray()){_,k->actions.values.elementAt(k)()}.show().polish()
    }


    private fun render(query:String="",mode:Int=0,translation:List<JSONObject>?=null,offset:Int=0){
        reset("text")
        search=query
        val p=job
        val m=p.meta.obj()
        val partial=!p.transcript.exists()
        val rows=translation?:list()
        val filtered=rows.withIndex().filter{body(it.value).contains(query,true)}
        with(screen){
            val tools=ui.row()
            header("متن جلسه",{home()},tools)
            tools.addView(icon(R.drawable.ic_translate,"ترجمهٔ آفلاین",Tone.IRIS){
                translationMenu(m.str("code"),mode,target()){which,target,source->
                    if(which==0)render() else{
                        val result=mutableListOf<JSONObject>()
                        background({
                            list().forEach{
                                val text=translated(body(it),source,target,which)
                                result+=turn(estimatedWords(it.getLong("start"),it.getLong("end"),text).asWords())
                                    .put("translated",text)
                            }
                        }){render("",which,result)}
                    }
                }
            })
            tools.addView(icon(if(query.isEmpty())R.drawable.find_small else R.drawable.ic_close,if(query.isEmpty())"جست‌وجو" else "لغو جست‌وجو"){
                if(query.isEmpty())field("جست‌وجو",""){render(it,mode,translation)} else render("",mode,translation)
            })
            val stamps=mutableListOf<TextView>()
            lateinit var stampButton:TextView
            stampButton=ui.key("زمان"){
                showTime=!showTime
                save("meetingTimes",if(showTime)0 else 1)
                stamps.forEach{it.visibility=if(showTime)View.VISIBLE else View.GONE}
                stampButton.setTextColor(if(showTime)ui.accent else ui.muted)
            }.apply{background=null;textSize=14f;setTextColor(if(showTime)ui.accent else ui.muted)}
            if(history.isNotEmpty() && mode==0)tools.addView(icon(R.drawable.ic_undo,"واگرد"){
                val old=snapshot()
                try{restore(history.last());saveSession();history.removeLast();render()}
                catch(_:Exception){restore(old);toast("بازگردانی انجام نشد")}
            })
            val cards=mutableMapOf<Int,View>()
            var last=-1
            val visible=filtered.drop(offset).take(60)
            val exportAction:(()->Unit)?=if(filtered.isEmpty())null else ({export(filtered.map{it.value})})
            val jump=playerBar(p,m,timeToggle=stampButton,saveText=exportAction){ms->
                val index=visible.firstOrNull{ms>=it.value.getLong("start") && ms<it.value.getLong("end")}?.index?:-1
                if(index!=last){
                    cards[last]?.background=ui.round(ui.bg,14)
                    cards[index]?.background=ui.round(ui.tint,14)
                    last=index
                }
            }
            if(partial){
                note("متن ناقص · "+p.gaps().joinToString())
                add(primary("ادامهٔ تبدیل"){permissions(false){runJob(p)}})
            }
            if(m.str("error").isNotBlank())note(m.str("error"))
            if(filtered.isEmpty())note(if(rows.isEmpty())"گفتاری شناسایی نشد." else "عبارتی پیدا نشد.")
            if(offset>0)add(icon(R.drawable.ic_right,"صفحهٔ قبل"){render(query,mode,translation,offset-60)})
            for((i,t) in visible){
                val from=t.getLong("start")
                val stamp=text(meetingTime(from)+"  –  "+meetingTime(t.getLong("end")),12,ui.accent).apply{
                    textDirection=View.TEXT_DIRECTION_LTR
                    gravity=Gravity.RIGHT
                    visibility=if(showTime)View.VISIBLE else View.GONE
                    setOnClickListener{jump(from)}
                }
                stamps+=stamp
                val block=ui.row(true).apply{
                    addView(stamp,-1,-2)
                    addView(text(body(t),16).apply{setTextIsSelectable(true);setLineSpacing(dp(3).toFloat(),1f)},-1,-2)
                }
                val card=ui.row().apply{
                    background=ui.round(if(last==i)ui.tint else ui.bg,14)
                    setPadding(dp(4),dp(8),dp(14),dp(8))
                    addView(block,LinearLayout.LayoutParams(0,-2,1f))
                    addView(icon(R.drawable.ic_play,"پخش از بخش ${i+1}"){jump(from)})
                    if(mode==0 && !partial)addView(icon(R.drawable.ic_pen,"ویرایش بخش ${i+1}"){edit(i)})
                }
                cards[i]=card
                add(card,8)
            }
            if(offset+60<filtered.size)add(icon(R.drawable.ic_left,"صفحهٔ بعد"){render(query,mode,translation,offset+60)})
        }
    }

    override fun onBackPressed(){
        when(route){
            "home"->finish()
            else->home()
        }
    }
}
