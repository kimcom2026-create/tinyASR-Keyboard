package io.tiny.voice

import android.app.*
import android.graphics.*
import android.media.*
import android.os.*
import android.view.*
import android.widget.*
import org.json.*
import java.io.File
import kotlin.math.*

class CaptionEditor:MediaPage(){
    private val project by lazy{job(checkNotNull(intent.getStringExtra("job")))}
    private val settings by lazy{project.meta.obj()}
    private val duration get()=settings.optLong("to")
    private val movie by lazy{VideoView(this)}
    private val canvas by lazy{FrameLayout(this)}
    private val subtitle by lazy{TextView(this)}
    private val pages by lazy{screen.ui.row(true)}
    private val playButton by lazy{screen.icon(R.drawable.ic_play,"پخش",Tone.MAIN){
        if(movie.isPlaying)movie.pause() else{
            if(duration>0 && movie.currentPosition>=duration)movie.seekTo(settings.optLong("from").toInt())
            movie.start()
        }
        refreshSoon()
    }}
    private val undoButton by lazy{screen.icon(R.drawable.ic_undo,"واگرد"){
        if(undo.isNotEmpty())replace(undo.last(),false)
    }}
    private val seek by lazy{SeekBar(this)}
    private val clock by lazy{screen.ui.label("",12).apply{textDirection=View.TEXT_DIRECTION_LTR}}
    private val undo=ArrayDeque<List<Caption>>()
    private var rows=listOf<Caption>()
    private var labels=mutableMapOf<Int,TextView>()
    private var page=0
    private var active=-1
    private var width=0
    private var target=26
    private var size=16
    private var manual=false
    private var reviewing=false
    private lateinit var layout:CaptionLayout
    private val main=Handler(Looper.getMainLooper())
    private var oldParts=emptySet<Long>()
    private val original by lazy{project.timeline.all()}
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        target=settings.optInt("chars",26)
        size=settings.optInt("font",16)
        with(screen){
            header("زیرنویس",{finish()},icon(R.drawable.ic_export,"خروجی",Tone.MAIN){export(rows,"")})
            canvas.setBackgroundColor(Color.BLACK)
            canvas.addView(movie,FrameLayout.LayoutParams(-1,-1,Gravity.CENTER))
            subtitle.apply{
                setTextColor(Color.WHITE)
                setBackgroundColor(0xa0000000.toInt())
                gravity=Gravity.CENTER
                textDirection=View.TEXT_DIRECTION_FIRST_STRONG_RTL
                setHorizontallyScrolling(true)
                setPadding(dp(4),0,dp(4),0)
                visibility=View.GONE
            }
            canvas.addView(subtitle,FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply{bottomMargin=dp(12)})
            add(canvas)
            val from=settings.optLong("from").toInt()
            seek.min=from
            seek.max=duration.coerceAtMost(Int.MAX_VALUE.toLong()).toInt().coerceAtLeast(from)
            seek.layoutDirection=View.LAYOUT_DIRECTION_LTR
            seek.contentDescription="موقعیت پخش"
            seek.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                override fun onStartTrackingTouch(v:SeekBar){}
                override fun onStopTrackingTouch(v:SeekBar){movie.seekTo(v.progress);refreshSoon()}
                override fun onProgressChanged(v:SeekBar,value:Int,manual:Boolean){
                    if(manual)clock.text=meetingTime(value.toLong())
                }
            })
            add(ui.row().apply{
                layoutDirection=View.LAYOUT_DIRECTION_LTR
                addView(clock)
                addView(seek,LinearLayout.LayoutParams(0,dp(42),1f))
            })
            add(strip(playButton,icon(R.drawable.ic_translate,"ترجمه",Tone.IRIS){translation()},
                icon(R.drawable.tune,"ابزار ویرایش"){tools()},undoButton),4)
            add(pages)
        }
        fit(settings.optInt("width",16).coerceAtLeast(1),settings.optInt("height",9).coerceAtLeast(1))
        movie.setOnPreparedListener{p->
            val track=settings.optInt("track")
            if(p.trackInfo.getOrNull(track)?.trackType==MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO)p.selectTrack(track)
            fit(p.videoWidth,p.videoHeight)
            movie.seekTo(settings.optLong("from").toInt())
        }
        movie.setOnErrorListener{_,_,_->message("ویدیو در دسترس نیست؛ فایل را دوباره انتخاب کنید.");true}
        runCatching{movie.setVideoURI(project.source(settings))}.onFailure{message("پخش ویدیو ممکن نیست")}
    }
    private var visiblePage=false
    private fun refreshSoon(){
        main.removeCallbacks(playbackTick)
        if(visiblePage)main.post(playbackTick)
    }
    private val playbackTick=object:Runnable{
        override fun run(){
                val ms=movie.currentPosition.toLong()
                if(duration>0 && ms>=duration && movie.isPlaying)movie.pause()
                val playing=movie.isPlaying
                if(!seek.isPressed){
                    val position=ms.toInt().coerceIn(seek.min,seek.max)
                    if(seek.progress!=position)seek.progress=position
                    val time=meetingTime(position.toLong())
                    if(clock.text!=time)clock.text=time
                }
                if(playButton.isSelected!=playing){
                    playButton.isSelected=playing
                    if(playing)playButton.symbol(R.drawable.ic_pause,"مکث") else playButton.symbol(R.drawable.ic_play,"پخش")
                }
                val found=rows.binarySearchBy(ms){it.start}.let{if(it<0)-it-2 else it}
                val i=if(found in rows.indices && ms<rows[found].end)found else -1
                if(active!=i){
                    labels[active]?.background=null
                    active=i
                    subtitle.visibility=if(i<0)View.GONE else View.VISIBLE
                    if(i>=0){
                        if(movie.isPlaying && !reviewing && i/40!=page){page=i/40;render()}
                        labels[i]?.background=screen.ui.round(screen.ui.tint)
                        val text=rows[i].text
                        subtitle.text=text
                        subtitle.textScaleX=1f
                        val need=text.lines().maxOf{subtitle.paint.measureText(it)}.coerceAtLeast(1f)
                        subtitle.textScaleX=min(1f,width/need)
                    }
                }
                if(visiblePage)main.postDelayed(this,if(playing)100L else 550L)
        }
    }

    private fun fit(w:Int,h:Int){
        if(w<=0 || h<=0)return
        val d=resources.displayMetrics
        val available=(d.widthPixels-dp(40)).coerceAtLeast(1)
        val height=min(available.toLong()*h/w,(d.heightPixels*0.42).toLong()).toInt().coerceAtLeast(1)
        canvas.layoutParams=LinearLayout.LayoutParams(-1,height)
        width=(min(available,height*w/h)*0.92f).toInt().coerceAtLeast(1)
        subtitle.textSize=size.toFloat()
        subtitle.textScaleX=1f
        val paint=Paint(subtitle.paint)
        layout=CaptionLayout(target){paint.measureText(it)<=width}
        val saved=project.edits.obj()
        manual=saved.has("rows")
        val list=if(manual)saved.getJSONArray("rows").captions() else layout.split(original)
        if(manual){
            val parts=saved.getJSONArray("parts")
            oldParts=List(parts.length()){parts.getLong(it)}.toSet()
        }
        val added=if(manual)project.timeline.starts().filterNot{it in oldParts}.flatMap{project.timeline.read(it)?.words.orEmpty()} else emptyList()
        rows=(list.flatMap{layout.reflow(it)}+layout.split(added)).sortedBy{it.start}
        active=-1
        subtitle.visibility=View.GONE
        render()
    }

    private fun render(){
        pages.removeAllViews()
        labels.clear()
        val warnings=issues(rows,duration)
        fun put(v:View)=pages.addView(v,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(4)})
        undoButton.isEnabled=undo.isNotEmpty()
        undoButton.alpha=if(undoButton.isEnabled)1f else .38f
        val choices=rows.indices.filter{!reviewing || it in warnings}
        val last=(choices.size-1).coerceAtLeast(0)/40
        page=page.coerceIn(0,last)
        with(screen){
            val filter=if(reviewing)icon(R.drawable.ic_all,"همهٔ زیرنویس‌ها"){reviewing=false;page=0;render()}
                else icon(R.drawable.ic_review,"فقط موارد نیازمند بررسی",Tone.GOLD){reviewing=true;page=0;render()}
            put(ui.row().apply{
                if(reviewing || warnings.isNotEmpty())addView(filter)
                addView(text(if(reviewing)"نیازمند بررسی · "+warnings.size else "زیرنویس‌ها · "+rows.size+if(warnings.isEmpty())"" else "   ·   نیازمند بررسی "+warnings.size,13,ui.muted).apply{
                    setPadding(dp(6),0,dp(8),0)
                },LinearLayout.LayoutParams(0,-2,1f))
                if(page>0)addView(icon(R.drawable.ic_right,"صفحهٔ قبل"){page--;render()})
                if(last>0)addView(ui.label("${page+1} / ${last+1}",12))
                if(page<last)addView(icon(R.drawable.ic_left,"صفحهٔ بعد"){page++;render()})
            })
        }
        for(i in choices.drop(40*page).take(40)){
            val row=rows[i]
            val view=screen.ui.row(true)
            val time=screen.text(clockMs(row.start)+"  –  "+clockMs(row.end),12,screen.ui.accent)
            time.textDirection=View.TEXT_DIRECTION_LTR
            view.addView(time,-1,-2)
            val line=screen.text(row.text,15)
            labels[i]=line
            if(active==i)line.background=screen.ui.round(screen.ui.tint)
            view.addView(line,-1,-2)
            warnings[i]?.let{view.addView(screen.text(it,12,Tone.GOLD.ink),-1,-2)}
            view.setOnClickListener{movie.seekTo(row.start.toInt());movie.start();refreshSoon()}
            view.setPadding(dp(8),0,dp(6),0)
            val bar=screen.ui.row().apply{
                background=screen.ui.round(Color.WHITE,16)
                setPadding(dp(6),dp(4),dp(6),dp(4))
            }
            bar.addView(view,LinearLayout.LayoutParams(0,-2,1f))
            bar.addView(screen.icon(R.drawable.ic_pen,"اصلاح زیرنویس ${i+1}"){movie.pause();edit(i)})
            bar.addView(screen.icon(R.drawable.trash,"حذف زیرنویس ${i+1}",Tone.STOP){
                movie.pause()
                ask("حذف زیرنویس",row.text,"حذف"){replace(rows.filterIndexed{index,_->index!=i})}
            })
            put(bar)
        }
        if((page+1)*40<choices.size)put(screen.strip(screen.icon(R.drawable.ic_left,"صفحهٔ بعد"){page++;render();screen.scroll.scrollTo(0,0)}))
    }
    private fun replace(list:List<Caption>,record:Boolean=true){
        val next=list.sortedBy{it.start}
        val doc=JSONObject().put("rows",next.asCaptions()).put("parts",JSONArray(project.timeline.starts()))
        if(runCatching{project.edits.atomic(doc.toString())}.isFailure){message("ویرایش ذخیره نشد");return}
        if(record){
            undo.addLast(rows)
            if(undo.size>12)undo.removeFirst()
        }else if(undo.isNotEmpty())undo.removeLast()
        rows=next
        manual=true
        active=-1
        subtitle.visibility=View.GONE
        render()
    }

    private fun edit(i:Int){
        val c=rows[i]
        fun apply(vararg values:Caption){
            val next=rows.toMutableList()
            next.removeAt(i)
            next.addAll(i,values.flatMap{layout.reflow(it.copy(manual=true,warning=""))})
            replace(next)
        }
        fun time(start:Boolean,value:String){
            runCatching{
                val ms=parseMs(value)
                require(ms in settings.optLong("from")..duration && (if(start)ms<c.end else ms>c.start))
                apply(if(start)c.copy(start=ms) else c.copy(end=ms))
            }.onFailure{message("زمان معتبر وارد کنید")}
        }
        screen.commands("ویرایش زیرنویس",listOf(
            R.drawable.ic_pen to "متن",R.drawable.ic_clockin to "زمان شروع",R.drawable.ic_clockout to "زمان پایان",
            R.drawable.trash to "حذف",R.drawable.ic_setin to "شروع در موقعیت پخش",
            R.drawable.ic_setout to "پایان در موقعیت پخش",R.drawable.ic_cut to "تقسیم",R.drawable.ic_join to "ادغام با بعدی")){n->
            when(n){
                0->field("متن",c.text){if(it.isNotBlank())apply(c.copy(text=it))}
                1,2->field("زمان",clockMs(if(n==1)c.start else c.end)){time(n==1,it)}
                4,5->time(n==4,clockMs(movie.currentPosition.toLong()))
                6->{
                    val parts=c.text.split(Regex("\\s+"))
                    if(parts.size<2){message("این بخش یک واژه دارد");return@commands}
                    choose("تقسیم پیش از",parts.drop(1)){k->
                        val source=original.filter{it.start>=c.start && it.end<=c.end}
                        val middle=if(source.size==parts.size)source[k+1].start else c.start+(c.end-c.start)*(k+1)/parts.size
                        apply(c.copy(end=middle,text=parts.take(k+1).joinToString(" ")),c.copy(start=middle,text=parts.drop(k+1).joinToString(" ")))
                    }
                }
                7->if(i<rows.lastIndex){
                    val other=rows[i+1]
                    val merged=c.copy(end=other.end,text=c.text+" "+other.text,manual=true)
                    replace(rows.take(i)+layout.reflow(merged)+rows.drop(i+2))
                }else message("این آخرین زیرنویس است")
                3->ask("حذف زیرنویس","این بخش حذف شود؟","حذف"){apply()}
            }
        }
    }

    private fun tools(){
        movie.pause()
        screen.commands("ابزار زیرنویس",listOf(
            R.drawable.ic_plus to "افزودن در محل پخش",R.drawable.ic_shift to "جابه‌جایی زمان",
            R.drawable.ic_sync to "هماهنگی با دو نقطه",R.drawable.ic_lines to "طول سطر",
            R.drawable.ic_font to "اندازهٔ پیش‌نمایش",R.drawable.ic_compare to "بازبینی با متن اصلی",
            R.drawable.ic_redo to "پردازش دوبارهٔ بازه",R.drawable.ic_more to "مدیریت پروژه")){i->
            when(i){
                0->field("متن",""){value->
                    val pos=movie.currentPosition.toLong()
                    if(value.isNotEmpty())replace(rows+layout.reflow(Caption(pos,minOf(duration,pos+2000),value,manual=true)))
                }
                1,2->align(i==2)
                3,4->{
                    val values=if(i==3)listOf(26,30,33,35,40) else listOf(12,14,16,18,20)
                    choose("اندازه",values.map{it.toString()},values.indexOf(if(i==3)target else size)){index->
                        if(i==3)target=values[index] else size=values[index]
                        settings.put("chars",target).put("font",size)
                        project.meta.atomic(settings.toString())
                        fit(settings.optInt("width",16).coerceAtLeast(1),settings.optInt("height",9).coerceAtLeast(1))
                    }
                }
                5->diff()
                7->{
                    setResult(RESULT_OK,android.content.Intent().putExtra("job",project.id))
                    finish()
                }
                6->{
                    val parts=project.timeline.starts()
                    choose("بازهٔ شروع",parts.map{clockMs(it)}){k->
                        ask("پردازش دوباره","ویرایش‌ها حفظ می‌شوند. بعد از تبدیل، از بازبینی با متن اصلی استفاده کنید."){
                            settings.put("redo",parts[k])
                            project.meta.atomic(settings.toString())
                            control(project,"run")
                            finish()
                        }
                    }
                }
            }
        }
    }
    private fun diff(){
        val fresh=layout.split(original)
        val known=rows.mapTo(hashSetOf()){Triple(it.start,it.end,it.text)}
        val differences=fresh.filter{Triple(it.start,it.end,it.text) !in known}
        if(differences.isEmpty()){message("تفاوتی پیدا نشد");return}
        choose("پیشنهادها",differences.map{clockMs(it.start)+" "+it.text}){n->
            val candidate=differences[n]
            val affected=rows.filter{it.start<candidate.end && it.end>candidate.start}
            val range=fresh.filter{f->f==candidate || affected.any{it.start<f.end && it.end>f.start}}
            ask("جایگزینی با متن اصلی",affected.joinToString("\n"){it.text}+"\n\nپیشنهاد جدید\n"+range.joinToString("\n"){it.text}){
                replace(rows-affected.toSet()+range)
            }
        }
    }
    private fun align(drift:Boolean){
        val hint=if(drift)"زمان اول، مقصد اول، زمان دوم، مقصد دوم" else "از ردیف، تا ردیف، تغییر به میلی‌ثانیه"
        field(hint,if(drift)"0,0,60,60" else "1,${rows.size},0"){raw->
            runCatching{
                val args=raw.replace('،',',').split(',').map{it.trim()}
                val anchors=if(drift)args.map(::parseMs) else emptyList()
                if(drift)require(anchors.size==4 && anchors[2]>anchors[0] && anchors[3]>anchors[1])
                val range=if(drift)rows.indices else args[0].toInt()-1..args[1].toInt()-1
                require(range.first in rows.indices && range.last in rows.indices && !range.isEmpty())
                fun map(t:Long)=if(drift)anchors[1]+((t-anchors[0]).toDouble()*(anchors[3]-anchors[1])/(anchors[2]-anchors[0])).roundToLong() else t+args[2].toLong()
                val next=rows.mapIndexed{i,c->if(i in range)c.copy(start=map(c.start),end=map(c.end),manual=true) else c}
                val preview=listOf(range.first,range.last).distinct().joinToString("\n"){clockMs(rows[it].start)+" ← "+clockMs(next[it].start)}
                ask("پیش‌نمایش تغییر زمان",preview+"\nموارد بازبینی · "+issues(next,duration).size){replace(next)}
            }.onFailure{message("مقادیر را بررسی کنید")}
        }
    }
    private fun translation(){
        movie.pause()
        fun translate(code:String){
            pickTarget("زبان ترجمه"){target->
                translationPair(code,target){
                    val translated=mutableListOf<Caption>()
                    background({
                        rows.forEach{c->
                            val value=translated(c.text.replace('\n',' '),code,target,1)
                            translated+=layout.split(estimatedWords(c.start,c.end,value))
                        }
                    }){export(translated,"-$target")}
                }
            }
        }
        val source=settings.str("code")
        if(source=="auto")pickTarget("زبان اصلی فیلم"){translate(it)} else translate(source)
    }
    private fun export(list:List<Caption>,suffix:String){
        movie.pause()
        if(list.isEmpty()){message("زیرنویسی برای ذخیره نیست");return}
        val from=settings.optLong("from")
        val gaps=project.gaps()
        val issues=issues(list,duration)
        if(list.any{it.start<from||it.end<=it.start||it.end>duration} || list.zipWithNext().any{it.first.end>it.second.start}){
            message("زمان‌های نامعتبر یا هم‌پوشان را اصلاح کنید")
            return
        }
        val zero=CheckBox(this).apply{text="شروع زمان از صفر";isChecked=false}
        val note=buildString{
            if(gaps.isNotEmpty())appendLine("ناقص · "+gaps.joinToString())
            if(issues.isNotEmpty())appendLine("نیازمند بررسی · "+issues.size)
            if(suffix.isNotEmpty())appendLine("تقسیم ترجمه در بازهٔ اصلی تقریبی است.")
            append("فونت و شکست نهایی سطرها به پخش‌کننده هم بستگی دارد.")
        }
        AlertDialog.Builder(this).heading("ذخیرهٔ زیرنویس").setMessage(note).setView(zero)
            .setPositiveButton("انتخاب قالب"){_,_->
                choose("قالب فایل",listOf("SRT","WebVTT")){index->
                    val ext=if(index==0)"srt" else "vtt"
                    val name=project.label().substringBeforeLast('.')+suffix+(if(gaps.isEmpty())"" else "-partial")+".$ext"
                    val file=File(cacheDir,"sub-${System.nanoTime()}.$ext")
                    background({file.writeText(subtitleText(list,index==1,if(zero.isChecked)from else 0))}){saveAs(file,name)}
                }
            }.setNegativeButton("بستن",null).show().apply{
                polish()
                actionIcon(AlertDialog.BUTTON_POSITIVE,R.drawable.ic_export)
            }
    }
    override fun onConfigurationChanged(config:android.content.res.Configuration){
        super.onConfigurationChanged(config)
        fit(settings.optInt("width",16).coerceAtLeast(1),settings.optInt("height",9).coerceAtLeast(1))
    }
    override fun onStart(){super.onStart();visiblePage=true;refreshSoon()}
    override fun onStop(){visiblePage=false;main.removeCallbacks(playbackTick);movie.pause();super.onStop()}
    override fun onDestroy(){main.removeCallbacksAndMessages(null);movie.stopPlayback();super.onDestroy()}
}
