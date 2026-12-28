package io.tiny.voice

import android.content.*
import android.inputmethodservice.InputMethodService
import android.media.*
import android.os.*
import android.text.InputType
import android.view.*
import android.view.inputmethod.*
import android.widget.*
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

// A failed composing operation must not cause a second copy of the transcript.
class Writer(val ic:InputConnection,val finalOnly:Boolean,val preview:(String)->Unit){
    private val anchor=DictationAnchor(ic)
    private var last=""
    private var committed=""
    fun undo()=anchor.remove(committed)
    fun discard()=last.isEmpty() || anchor.remove(last)
    fun hasText()=committed.isNotEmpty()
    private fun commit(text:String):Boolean{
        val ok=ic.commitText(text,1)
        if(ok)committed=text
        return ok
    }
    private var fallback=false
    private var blocked=false
    private val before=ic.getTextBeforeCursor(48,0)?.toString()
    private val prefix=if(before?.lastOrNull()?.isLetterOrDigit()==true)" " else ""
    private fun matches(value:String):Boolean{
        val expected=(before.orEmpty()+value).takeLast(96)
        return expected.isEmpty() || ic.getTextBeforeCursor(expected.length,0)?.toString()==expected
    }
    fun put(s:String,end:Boolean):Boolean{
        if(!end && (finalOnly||s.isEmpty()))return true
        val text=if(s.isEmpty())"" else prefix+s
        if(blocked)return false
        if(last.isNotEmpty()&&!matches(last)){blocked=true;return false}
        if(end){
            if(text.isEmpty() && last.isEmpty())return true
            if(last.isNotEmpty() && !ic.setComposingRegionSafe(last)){
                // Replace only the previously verified suffix in a non-composing editor.
                if(!matches(last))return false
                ic.beginBatchEdit()
                try{
                    ic.finishComposingText()
                    if(!ic.deleteSurroundingText(last.length,0))return false
                    return commit(text)
                }finally{ic.endBatchEdit()}
            }
            return commit(text)
        }
        if(!fallback && text!=last){
            if(before==null)fallback=true
            else if(!ic.setComposingText(text,1)){if(matches(text))last=text;fallback=true}
            else if(matches(text)){
                last=text
                if(!ic.setComposingRegionSafe(text))fallback=true
            }else fallback=true
        }
        if(fallback)preview(s)
        return true
    }
    private fun InputConnection.setComposingRegionSafe(value:String):Boolean{
        val snap=getExtractedText(ExtractedTextRequest(),0)?:return true
        val pos=snap.selectionEnd
        val data=snap.text?:return true
        if(pos<value.length||pos>data.length||!data.subSequence(pos-value.length,pos).toString().equals(value))return false
        return setComposingRegion(snap.startOffset+pos-value.length,snap.startOffset+pos)
    }
}
class Voice:InputMethodService(){
    val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor()
    private var epoch=0
    private var stop:AtomicBoolean?=null
    private lateinit var panel:Recorder
    private val info get()=panel.info
    private var recent:Writer?=null
    private val repeatErase=object:Runnable{
        override fun run(){
            if(visible && panel.erase.isPressed && eraseOne())main.postDelayed(this,85)
        }
    }
    private fun eraseOne():Boolean{
        val ic=currentInputConnection?:return false
        if(!visible||!allowed)return false
        if(stop!=null)abandon()
        recent=null
        refresh()
        return backspace(ic)
    }
    private fun discard(){
        val live=stop!=null
        val w=if(live)writer else recent
        if(w==null)return
        val ok=if(live)w.discard() else w.undo()
        recent=null
        abandon()
        info.text=when{
            !ok->"متن یا نشانگر تغییر کرده؛ حذف نشد"
            live->"دیکته لغو شد"
            else->"آخرین دیکته پاک شد"
        }
    }
    private var visible=false
    private var allowed=false
    private var writer:Writer?=null
    private var composing=false
    private var pendingBack=false
    override fun onEvaluateFullscreenMode()=false
    override fun onCreateInputView():View{
        panel=Recorder(this)
        panel.keyboard.setOnClickListener{leave()}
        panel.keyboard.setOnLongClickListener{
            getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            true
        }
        panel.tune.setOnClickListener{abandon();settings()}
        panel.choose={i->
            if(choice("lang")!=i){
                val again=stop!=null
                abandon();save("lang",i);refresh()
                if(again&&choice("mode")!=2)begin()
            }
        }
        panel.trash.setOnClickListener{discard()}
        panel.erase.setOnClickListener{eraseOne()}
        panel.erase.setOnLongClickListener{
            if(eraseOne())main.postDelayed(repeatErase,120)
            true
        }
        panel.erase.setOnTouchListener{_,event->
            if(event.actionMasked!=MotionEvent.ACTION_DOWN && event.actionMasked!=MotionEvent.ACTION_MOVE)
                main.removeCallbacks(repeatErase)
            false
        }
        panel.mic.setOnClickListener{
            if(stop!=null)stop?.set(true) else begin()
        }
        panel.mic.setOnTouchListener{v,event->
            if(choice("mode")!=2)false else{
                when(event.actionMasked){
                    MotionEvent.ACTION_DOWN->{v.isPressed=true;begin()}
                    MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{v.isPressed=false;stop?.set(true)}
                };true
            }
        }
        refresh()
        return panel
    }
    private fun settings(){startActivity(Intent(this,Main::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}
    private fun leave(preferGboard:Boolean=true){
        if(stop!=null){
            pendingBack=true
            stop?.set(true)
            return
        }
        abandon()
        val manager=getSystemService(InputMethodManager::class.java)
        if(preferGboard){
            val target=manager.enabledInputMethodList.firstOrNull{
                it.packageName=="com.google.android.inputmethod.latin"
            }
            if(target!=null && runCatching{ switchInputMethod(target.id) }.isSuccess)return
        }
        if(!runCatching{switchToPreviousInputMethod()}.getOrDefault(false))manager.showInputMethodPicker()
    }
    private fun refresh(){
        if(!::panel.isInitialized)return
        val stage=when{
            !allowed->Stage.LOCKED
            stop!=null->Stage.STARTING
            else->Stage.READY
        }
        val message=when{
            !allowed->"دیکته در این کادر غیرفعال است"
            stop!=null->"آماده‌سازی…"
            choice("mode")==2->"برای صحبت نگه دار"
            else->"برای شروع لمس کن"
        }
        panel.render(stage,message,recent!=null)
    }
    private fun abandon(){
        epoch++;stop?.set(true);stop=null;pendingBack=false
        if(composing)writer?.ic?.finishComposingText()
        writer=null;composing=false;refresh()
    }
    override fun onStartInput(attribute:EditorInfo?,restarting:Boolean){
        recent=null
        super.onStartInput(attribute,restarting)
        if(!restarting || ((attribute?.inputType ?: 0) and InputType.TYPE_MASK_VARIATION) in listOf(128,144,224)){visible=false;recent=null;main.removeCallbacks(repeatErase);abandon()}
    }
    override fun onStartInputView(attribute:EditorInfo,restarting:Boolean){
        super.onStartInputView(attribute,restarting)
        if(restarting && visible)return
        abandon();visible=true
        val type=attribute.inputType
        val variant=type and InputType.TYPE_MASK_VARIATION
        allowed=when(type and InputType.TYPE_MASK_CLASS){
            InputType.TYPE_CLASS_TEXT->variant !in listOf(128,144,224)
            InputType.TYPE_CLASS_NUMBER->variant!=16
            else->type!=0
        }
        refresh()
        if(allowed&&choice("mode")==0)begin()
    }
    override fun onFinishInputView(finishingInput:Boolean){visible=false;recent=null;main.removeCallbacks(repeatErase);abandon();super.onFinishInputView(finishingInput)}
    override fun onFinishInput(){visible=false;recent=null;main.removeCallbacks(repeatErase);abandon();super.onFinishInput()}
    override fun onWindowHidden(){visible=false;recent=null;main.removeCallbacks(repeatErase);abandon();super.onWindowHidden()}
    override fun onDestroy(){abandon();worker.shutdown();super.onDestroy()}
    private fun begin(){
        if(!visible||!allowed||stop!=null)return
        if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=0){info.text="مجوز میکروفون را فعال کن";settings();return}
        val ic=currentInputConnection?:return
        val multiline=((currentInputEditorInfo?.inputType ?: 0) and InputType.TYPE_TEXT_FLAG_MULTI_LINE)!=0
        val id=++epoch
        val flag=AtomicBoolean(false);stop=flag
        val lang=choice("lang")
        val limit=if(choice("mode")==2)0 else seconds[choice("silence",2)]*1000
        val finalOnly=choice("final")==1
        recent=null
        val w=Writer(ic,finalOnly){panel.preview(it)};writer=w
        refresh()
        fun post(action:()->Unit){main.post{if(epoch==id&&visible)action()}}
        worker.execute{
            var recorder:AudioRecord?=null
            try{
                val size=AudioRecord.getMinBufferSize(16000,16,2)
                val rec=AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,16,2,maxOf(size,256000))
                recorder=rec
                if(flag.get()) {post{val back=pendingBack;abandon();if(back)leave()};return@execute}
                rec.startRecording()
                check(rec.recordingState==AudioRecord.RECORDSTATE_RECORDING)
                post{panel.render(Stage.LIVE,"در حال ضبط",false)}
                check(Native.start(Native.prepare(this),lang))
                val data=ShortArray(2048);val meta=IntArray(2)
                var last=""
                while(!flag.get()){
                    val n=rec.read(data,0,data.size)
                    check(n>0)
                    val levels=envelope(data,n)
                    val value=checkNotNull(Native.step(data,n,false,meta))
                    val silence=meta[0];val currentLanguage=meta[1]
                    post{panel.levels(levels,silence,limit,currentLanguage)}
                    if(!finalOnly&&last!=value){
                        last=value
                        post{composing=true;if(!w.put(value,false))panel.preview(value)}
                    }
                    if(limit>0 && meta[0]>=limit)break
                }
                rec.stop()
                post{panel.render(Stage.ENDING,"در حال اصلاح متن…",false)}
                val result=checkNotNull(Native.step(data,0,true,meta))
                post{
                    val ok=w.put(if(multiline) result else result.replace(Regex("\\n+")," "),true)
                    if(ok&&w.hasText())recent=w
                    val goBack=pendingBack
                    abandon()
                    if(goBack)leave()
                    else if(!ok) info.text="درج نشد؛ جای نشانگر تغییر کرده است"
                    else if(result.isBlank())info.text="گفتاری شنیده نشد"
                    else if(choice("back")==1)leave(preferGboard=false)
                }
            }catch(ex:Exception){
                android.util.Log.e("TinyVoice","Session failed",ex)
                post{abandon();info.text="ضبط انجام نشد. مجوز و دسترسی میکروفون را بررسی کن."}
            }finally{recorder?.release();Native.close()}
        }
    }
}
