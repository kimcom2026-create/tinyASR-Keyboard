package io.tiny.voice

import android.media.*
import android.media.audiofx.NoiseSuppressor
import android.media.projection.MediaProjection
import android.os.*

internal object AudioPolicy{
    fun source(internal:Boolean,authorized:Boolean):Int?=when{
        !internal->MediaRecorder.AudioSource.VOICE_RECOGNITION
        authorized->MediaRecorder.AudioSource.DEFAULT
        else->null
    }
    fun noise(request:Boolean,supported:Boolean,existing:Boolean,enable:()->Boolean):String=when{
        existing->"کاهش نویز سیستم فعال"
        !request->"کاهش نویز خاموش"
        !supported->"کاهش نویز پشتیبانی نمی‌شود"
        runCatching{enable()}.getOrDefault(false)->"کاهش نویز فعال"
        else->"کاهش نویز در دسترس نیست"
    }
}

internal fun openInput(internal:Boolean,projection:MediaProjection?):AudioRecord{
    val source=checkNotNull(AudioPolicy.source(internal,projection!=null))
    val size=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
    check(size>0)
    val builder=AudioRecord.Builder().setAudioFormat(AudioFormat.Builder().setSampleRate(16000)
        .setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
        .setBufferSizeInBytes(maxOf(size,256000))
    if(internal){
        check(Build.VERSION.SDK_INT>=29)
        val capture=AudioPlaybackCaptureConfiguration.Builder(checkNotNull(projection))
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build()
        builder.setAudioPlaybackCaptureConfig(capture)
    }else builder.setAudioSource(source)
    val rec=builder.build()
    if(rec.state!=AudioRecord.STATE_INITIALIZED || rec.sampleRate!=16000 || rec.channelCount!=1 || rec.audioFormat!=AudioFormat.ENCODING_PCM_16BIT){
        rec.release()
        error("Unsupported PCM format")
    }
    return rec
}

internal class MicNoise(private val rec:AudioRecord,private val request:Boolean,private val report:(String)->Unit):AutoCloseable{
    private var effect:NoiseSuppressor?=null
    private var closed=false
    private val listener=AudioRouting.OnRoutingChangedListener{checkRoute()}
    init{
        rec.addOnRoutingChangedListener(listener,Handler(Looper.getMainLooper()))
        checkRoute()
    }
    @Synchronized private fun checkRoute(){
        if(closed)return
        runCatching{effect?.release()}
        effect=null
        val available=runCatching{NoiseSuppressor.isAvailable()}.getOrDefault(false)
        val platform=Build.VERSION.SDK_INT>=29 && runCatching{
            rec.activeRecordingConfiguration?.effects?.any{it.type==android.media.audiofx.AudioEffect.EFFECT_TYPE_NS}==true
        }.getOrDefault(false)
        if(available && request && !platform)effect=runCatching{NoiseSuppressor.create(rec.audioSessionId)}.getOrNull()
        val fx=effect
        val existing=platform || runCatching{fx?.enabled==true}.getOrDefault(false)
        val status=AudioPolicy.noise(request,available,existing){
            fx!=null && fx.hasControl() && fx.setEnabled(true)==0 && fx.enabled
        }
        report(status)
    }
    @Synchronized override fun close(){
        closed=true
        runCatching{rec.removeOnRoutingChangedListener(listener)}
        effect?.release()
        effect=null
    }
}
