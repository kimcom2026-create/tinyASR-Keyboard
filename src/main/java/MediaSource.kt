package io.tiny.voice

import android.content.*
import android.media.*
import android.net.Uri
import android.provider.OpenableColumns
import java.io.*
import java.nio.ByteOrder
import java.security.MessageDigest
import org.json.*
import kotlin.math.*

internal data class Track(val index:Int,val label:String,val length:Long)
internal data class Source(val name:String,val size:Long,val tracks:List<Track>,val duration:Long,val width:Int,val height:Int)
private fun MediaFormat.number(key:String)=if(containsKey(key))getInteger(key) else 0
internal fun Context.inspect(uri:Uri):Source{
    var name=uri.lastPathSegment?.substringAfterLast('/')?:"رسانه"
    var bytes=-1L
    if(uri.scheme=="content")contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE),null,null,null)?.use{
        if(it.moveToFirst()){name=it.getString(0)?:name;if(!it.isNull(1))bytes=it.getLong(1)}
    }
    check(bytes!=0L){"فایل خالی است"}
    val ex=MediaExtractor()
    try{
        ex.setDataSource(this,uri,null)
        check(ex.drmInitData==null){"فایل محافظت‌شده است"}
        val tracks=mutableListOf<Track>()
        var width=0
        var height=0
        var duration=0L
        for(i in 0 until ex.trackCount){
            val f=ex.getTrackFormat(i)
            val mime=f.getString(MediaFormat.KEY_MIME)?:continue
            val len=if(f.containsKey(MediaFormat.KEY_DURATION))f.getLong(MediaFormat.KEY_DURATION)/1000 else 0L
            duration=maxOf(duration,len)
            if(mime.startsWith("video/")){
                width=f.number("width")
                height=f.number("height")
                if(f.number("rotation-degrees")%180!=0){val swap=width;width=height;height=swap}
            }
            if(mime.startsWith("audio/")){
                val language=f.getString(MediaFormat.KEY_LANGUAGE)?:"نامشخص"
                val rate=f.number("sample-rate")
                tracks+=Track(i,"${i+1} · $language · $mime · $rate Hz · ${f.number("channel-count")} کانال",len)
            }
        }
        check(tracks.isNotEmpty()){"مسیر صوتی پیدا نشد. فایل دارای صدا انتخاب کنید."}
        return Source(name,bytes,tracks,duration,width,height)
    }finally{ex.release()}
}
internal fun Context.fingerprint(uri:Uri,copy:File?=null,checkRun:()->Unit={}):String{
    val digest=MessageDigest.getInstance("SHA-256")
    val out=copy?.outputStream()
    try{
        checkNotNull(contentResolver.openInputStream(uri)).use{input->
            val buf=ByteArray(262144)
            while(true){
                checkRun()
                val count=input.read(buf)
                if(count<0)break
                digest.update(buf,0,count)
                if(out!=null){
                    check(noBackupFilesDir.usableSpace>32000000){"فضای کپی کافی نیست"}
                    out.write(buf,0,count)
                }
            }
        }
    }finally{out?.close()}
    return digest.digest().joinToString(""){"%02x".format(it)}
}

internal class MediaJob(val dir:File){
    val id=dir.name
    val meta=File(dir,"project.json")
    val audio=File(dir,"recording.wav")
    val copy=File(dir,"local.media")
    val timeline=Timeline(dir)
    val transcript=File(dir,"text.json")
    val summary=File(dir,"summary.json")
    val minutes=File(dir,"minutes.json")
    val edits=File(dir,"captions.json")
    val markers=File(dir,"markers.json")
    fun source(m:JSONObject):Uri=when{
        audio.exists()->Uri.fromFile(audio)
        copy.exists()->Uri.fromFile(copy)
        else->Uri.parse(m.optString("uri"))
    }
    fun label()=meta.obj().optString("name",id)
    fun gaps(m:JSONObject=meta.obj()):List<String>{
        val gaps=mutableListOf<String>()
        var cursor=m.optLong("from")
        for(i in timeline.starts()){
            val p=timeline.read(i)?:continue
            if(p.start>cursor)gaps+="${clockMs(cursor)} – ${clockMs(p.start)}"
            if(p.gap)gaps+="${clockMs(p.start)} – ${clockMs(p.end)}"
            cursor=p.end
        }
        if(!m.optBoolean("legacy") && (cursor<m.optLong("to") || m.optLong("to")==0L))gaps+="${clockMs(cursor)} تا پایان"
        return gaps
    }
}
internal fun Context.jobs()=File(noBackupFilesDir,"projects").apply{mkdirs()}
internal fun Context.job(id:String):MediaJob{
    require(id.matches(Regex("[a-zA-Z0-9_-]+")))
    return MediaJob(File(jobs(),id))
}
internal fun Context.jobsList()=jobs().listFiles().orEmpty().map{MediaJob(it)}.filter{it.meta.exists()}.sortedByDescending{it.id}

internal fun Context.preview(uri:Uri,track:Int,from:Long,end:Long,player:MediaPlayer,ready:()->Unit={}){
    player.setDataSource(this,uri)
    player.setOnPreparedListener{p->
        if(track>=0 && p.trackInfo.getOrNull(track)?.trackType==MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO)p.selectTrack(track)
        p.setOnSeekCompleteListener{
            p.start()
            ready()
        }
        p.seekTo(from,MediaPlayer.SEEK_CLOSEST)
    }
    player.setOnErrorListener{_,_,_->message("پخش ممکن نیست. دسترسی فایل را بررسی کنید.");true}
    player.prepareAsync()
}

// Decode only the selected track. PTS, rather than bytes consumed or video
// frames, anchors each buffer. Keep at most one analysis window in memory.
internal fun Context.decodeWindow(uri:Uri,track:Int,from:Long,to:Long,checkRun:()->Unit):Pair<ShortArray,Boolean>{
    val extractor=MediaExtractor()
    try{
        extractor.setDataSource(this,uri,null)
        val f=extractor.getTrackFormat(track)
        extractor.selectTrack(track)
        extractor.seekTo((from-1000).coerceAtLeast(0)*1000,MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val mime=checkNotNull(f.getString(MediaFormat.KEY_MIME))
        val codec=runCatching{MediaCodec.createDecoderByType(mime)}.getOrElse{error("رمزگشای $mime روی گوشی موجود نیست")}
        try{
            codec.configure(f,null,null,0)
            codec.start()
            val info=MediaCodec.BufferInfo()
            val pcm=ShortArray(((to-from)*16).toInt())
            var written=0
            var eos=false
            var idle=0
            while(written<pcm.size){
                checkRun()
                check(idle++<600){"رمزگشایی متوقف شد. فایل یا مسیر دیگری را امتحان کنید."}
                val i=if(eos)-1 else codec.dequeueInputBuffer(8000)
                if(i>=0){
                    val n=extractor.readSampleData(checkNotNull(codec.getInputBuffer(i)),0)
                    eos=n<0
                    check(eos || extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED==0){"صدا محافظت‌شده است"}
                    codec.queueInputBuffer(i,0,maxOf(0,n),maxOf(0L,extractor.sampleTime),if(eos)MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    if(!eos)extractor.advance()
                }
                val k=codec.dequeueOutputBuffer(info,8000)
                if(k<0)continue
                idle=0
                if(info.size>0){
                    val format=codec.outputFormat
                    val channels=format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    val rate=format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    check(rate>0 && channels>0 && format.getInteger(MediaFormat.KEY_PCM_ENCODING,2)==2){"صدای ۱۶ بیتی لازم است"}
                    val samples=checkNotNull(codec.getOutputBuffer(k)).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    val frames=samples.remaining()/channels
                    val first=((info.presentationTimeUs-from*1000)*16/1000).toInt()
                    val count=(frames*16000L/rate).toInt()
                    for(pos in maxOf(0,-first) until minOf(count,pcm.size-first)){
                        val offset=(pos.toLong()*rate/16000).toInt()*channels
                        var sum=0L
                        for(ch in 0 until channels)sum+=samples[offset+ch]
                        pcm[first+pos]=(sum/channels).toInt().toShort()
                    }
                    written=maxOf(written,minOf(pcm.size,first+count))
                }
                codec.releaseOutputBuffer(k,false)
                if(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0)return pcm.copyOf(written) to true
            }
            return pcm to false
        }finally{codec.release()}
    }finally{extractor.release()}
}

internal fun Context.analyze(job:MediaJob,m:JSONObject,start:Long,limit:Long,checkRun:()->Unit):Piece?{
    val from=maxOf(m.optLong("from"),start-800)
    val to=if(limit>0)minOf(start+16800,limit) else start+16800
    val (samples,eof)=decodeWindow(job.source(m),m.getInt("track"),from,to,checkRun)
    val available=from+samples.size/16
    if(available<=start)return null
    var end=if(eof || to==limit)available else minOf(start+16000,available)
    if(end<available && available-end>=100){
        // Pick a quiet 200 ms interval in the last four seconds.
        var energy=Double.MAX_VALUE
        for(t in end downTo start+12000 step 40L){
            val index=((t-from)*16).toInt()
            var power=0.0
            for(i in index-1600 until index+1600 step 4)power+=samples[i].toDouble().pow(2)
            if(power<energy){energy=power;end=t}
        }
    }
    checkRun()
    val count=minOf(samples.size,((end-from+800)*16).toInt())
    val pack=m.getString("pack")
    check(modelFile(pack).exists() || pack==BASE){"مدل $pack را دوباره از تنظیمات بگیرید."}
    val spec=modelSpec(pack,m.getString("code"))
    val raw=checkNotNull(Native.segment(spec,if(count==samples.size)samples else samples.copyOf(count))){"مدل خوانده نشد"}
    val words=raw.lineSequence().filter{it.isNotBlank()}.mapNotNull{
        val fields=it.split('\t',limit=4)
        val a=from+fields[0].toLong()
        val b=minOf(available,from+fields[1].toLong())
        if((a+b)/2 !in start until end || b<=a)null else WordTime(a,b,fields[3],fields[2]=="1")
    }.toList()
    return Piece(start,end,words)
}
