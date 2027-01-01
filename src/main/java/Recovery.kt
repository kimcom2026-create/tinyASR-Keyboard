package io.tiny.voice

import android.content.*
import android.os.*
import android.view.*
import android.view.inputmethod.*
import android.widget.*

object DictationRecoveryManager {
    data class Entry(val id:Long,val text:String,val time:Long,val final:Boolean,val inserted:Boolean=false,val original:String?=null,val previous:String?=null)
    private var entry:Entry?=null
    private var session=0L
    private val handler=Handler(Looper.getMainLooper())
    private var expiry=0L
    var changed:()->Unit={}
    private val expire=Runnable{clearIfExpired()}
    @Synchronized fun beginSession(enabled:Boolean):Long {
        session++
        return if(enabled)session else -1
    }
    private val sensitive=Regex("""(?:کارت|رمز|شبا|حساب|کد|تأیید|تایید|تصدیق|ملی|بانکی|پرداخت|یکبار|یک‌بار|اعتبارسنجی|شماره|تلفن|موبایل|verification|otp|password|pin|account|card|iban|IR[0-9۰-۹]|(?:[0-9۰-۹٠-٩][ ,٬-]*){4,}|(?:(?:صفر|یک|دو|سه|چهار|پنج|شش|هفت|هشت|نه) +){3})""",RegexOption.IGNORE_CASE)
    @Synchronized fun updateDraft(id:Long,text:String,final:Boolean=false,raw:String=text){
        if(id!=session||text.isBlank())return
        if(sensitive.containsMatchIn(text)||sensitive.containsMatchIn(raw)){clear();return}
        entry=Entry(id,text,SystemClock.elapsedRealtime(),final,original=if(final)raw else null)
        schedule()
    }
    private var duration=900000L
    @Synchronized fun configure(c:Context){
        duration=listOf(1,5,15,30,60)[c.choice("ttl",2)]*60000L
        if(c.choice("recovery")!=0 || (entry?.inserted==true&&c.choice("keep")!=0))clear()
        else {schedule();clearIfExpired()}
    }
    private fun schedule(){
        handler.removeCallbacks(expire)
        val item=entry?:return
        expiry=item.time+duration
        handler.postDelayed(expire,maxOf(0L,expiry-SystemClock.elapsedRealtime()))
    }
    @Synchronized fun clearIfExpired(){
        if(entry!=null&&SystemClock.elapsedRealtime()>=expiry)clear()
    }
    @Synchronized fun get():Entry?{clearIfExpired();return entry}
    @Synchronized fun replaceStyle(item:Entry,text:String,undo:Boolean){
        if(entry!==item)return
        if(sensitive.containsMatchIn(text)){clear();return}
        entry=item.copy(text=text,previous=if(undo)null else item.text)
    }
    @Synchronized fun inserted(item:Entry,c:Context){
        if(entry!==item)return
        if(c.choice("keep")==0)entry=item.copy(inserted=true) else clear()
    }
    @Synchronized fun clear(){
        session++
        entry=null
        handler.removeCallbacks(expire)
        handler.post{changed()}
    }
}

class RecoveryPanel(val voice:Voice,val recorder:Recorder){
    private val store=DictationRecoveryManager
    private val ui=Ui(voice)
    private val strip=ui.row(true)
    private val icon=ui.icon(R.drawable.ic_undo,"بازیابی آخرین دیکته"){open()}
    private var dismissed=false
    private var editing:EditText?=null
    private var pending=false
    private var editor:InputConnection?=null
    init{
        recorder.tools.addView(icon,LinearLayout.LayoutParams(voice.dp(48),voice.dp(48)))
        recorder.extrasHost.addView(strip,0,LinearLayout.LayoutParams(-1,-2))
        strip.background=ui.round(ui.tint,16)
        hide()
    }
    fun hide(){
        strip.removeAllViews()
        strip.visibility=View.GONE
        icon.visibility=View.GONE
        recorder.pending(recorder.notice.visibility==View.VISIBLE)
        editing=null
        editor=null
    }
    fun show(reset:Boolean=false):Boolean{
        hide()
        if(reset)dismissed=false
        val item=store.get()?:return false
        if(!voice.canRecover())return false
        icon.visibility=View.VISIBLE
        if(dismissed||item.inserted||voice.choice("suggest")!=0)return false
        recorder.pending(true)
        strip.visibility=View.VISIBLE
        strip.alpha=1f
        strip.addView(ui.label("آخرین دیکته ذخیره شده • "+details(item.text,item),13))
        actions("بازیابی" to {restore(item,item.text)},"مشاهده" to {open()},"حذف" to {delete()},"×" to {close()})
        return true
    }
    private fun details(text:String,item:DictationRecoveryManager.Entry):String{
        val minutes=(SystemClock.elapsedRealtime()-item.time)/60000
        val count=Regex("\\S+").findAll(text).count()
        return "$count کلمه • "+if(minutes==0L)"همین حالا" else "$minutes دقیقه پیش"
    }
    private fun actions(vararg buttons:Pair<String,()->Unit>){
        val row=ui.row()
        buttons.forEachIndexed{i,(title,action)->
            val button=when(title){
                "کپی"->ui.icon(R.drawable.ic_copy,title,action=action)
                "×","انصراف"->ui.icon(R.drawable.ic_close,"بستن",Tone.STOP,action)
                "برگشت"->ui.icon(R.drawable.ic_right,title,action=action)
                "حذف"->ui.icon(R.drawable.trash,title,Tone.STOP,action)
                "بازیابی"->ui.icon(R.drawable.ic_undo,title,Tone.MAIN,action)
                else->ui.key(title,action).apply{
                    if(i==0){background=ui.round(ui.accent);setTextColor(ui.panel)}
                }
            }
            row.addView(button,LinearLayout.LayoutParams(0,voice.dp(48),1f).apply{marginStart=voice.dp(4)})
        }
        strip.addView(row,-1,-2)
    }
    private fun close(){
        dismissed=true
        show()
        resume()
    }
    private fun resume(){
        if(pending){pending=false;voice.resumeAuto()}
    }
    private fun delete(){store.clear();hide();resume()}
    fun expired(){hide();resume()}
    private fun open(){
        val item=store.get()?:return
        if(!voice.canRecover())return
        pending=true
        editor=voice.currentInputConnection
        strip.removeAllViews()
        strip.visibility=View.VISIBLE
        val status=ui.label("",13)
        strip.addView(status)
        val field=EditText(voice).apply{
            setTextColor(ui.ink)
            background=ui.round(ui.panel,12)
            setPadding(voice.dp(10),0,voice.dp(10),0)
            isSaveEnabled=false
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
            setText(item.text)
            setSelection(length())
            showSoftInputOnFocus=false
            isVerticalScrollBarEnabled=true
            setOnTouchListener{v,event->v.parent.requestDisallowInterceptTouchEvent(event.actionMasked!=MotionEvent.ACTION_UP);false}
        }
        editing=field
        fun update(){status.text=details(field.text.toString(),item)+if(item.final)" • نهایی" else " • ناتمام"}
        update()
        field.addTextChangedListener(object:android.text.TextWatcher{
            override fun afterTextChanged(s:android.text.Editable?){update()}
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){}
        })
        strip.addView(field,-1,voice.dp(92))
        actions("درج" to {restore(item,field.text.toString())},"کپی" to {
            if(store.get()===item)voice.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("دیکته",field.text.toString()))
        },"حذف" to {delete()},"برگشت" to {show()})
    }
    private fun restore(item:DictationRecoveryManager.Entry,text:String,confirmed:Boolean=false){
        if(!voice.canRecover()||store.get()!==item||text.isBlank())return
        val ic=voice.currentInputConnection?:return
        if(editor!=null&&editor!==ic)return
        val snap=ic.getExtractedText(ExtractedTextRequest(),0)
        if(snap==null||snap.selectionStart<0||snap.selectionStart!=snap.selectionEnd||!ic.getSelectedText(0).isNullOrEmpty()){
            recorder.info.text="نشانگر را در محل درج قرار بده"
            return
        }
        val value=if(voice.currentInputEditorInfo.inputType and android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE!=0)text else text.replace(Regex("[\\r\\n]+")," ")
        val before=ic.getTextBeforeCursor(value.length,0)?.toString()
        val after=ic.getTextAfterCursor(value.length,0)?.toString()
        if(!confirmed){
            if(before?.endsWith(value)==true||after?.startsWith(value)==true||snap.text?.contains(value)==true){
                recorder.info.text="متن قبلاً درج شده"
                return
            }
            val partial=before.orEmpty()
            val overlap=(minOf(partial.length,value.length-1) downTo 8).firstOrNull{partial.endsWith(value.substring(0,it))}
            if(overlap!=null||before==null||after==null||!item.final||item.inserted||snap.text?.isNotEmpty()==true){
                strip.removeAllViews()
                strip.visibility=View.VISIBLE
                strip.addView(ui.label("ممکن است بخشی از دیکته قبلاً درج شده باشد",13))
                val options=mutableListOf<Pair<String,()->Unit>>()
                if(overlap!=null)options.add("ادامه" to {
                    if(ic.getTextBeforeCursor(overlap,0)?.toString()==value.take(overlap))restore(item,value.drop(overlap),true)
                })
                options.add("درج کامل" to {restore(item,text,true)})
                options.add("مشاهده" to {open()})
                options.add("انصراف" to {show()})
                actions(*options.toTypedArray())
                return
            }
        }
        if(ic.finishComposingText()&&ic.commitText(value,1)){
            store.inserted(item,voice)
            pending=false
            dismissed=true
            show()
            recorder.info.text="دیکته درج شد"
        }else recorder.info.text="درج نشد؛ دوباره تلاش کن"
    }
}
