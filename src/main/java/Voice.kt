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
    fun verified()=anchor.verified(committed)
    fun restyle(value:String):Boolean{
        val next=prefix+value
        if(!anchor.replace(committed,next))return false
        committed=next
        return true
    }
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
        val text=if(s.isEmpty() || s.startsWith('\n'))s else prefix+s
        if(blocked)return false
        if(!end&&last==text)return true
        if((last.isNotEmpty()||end&&before!=null)&&!matches(last)){blocked=true;return false}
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
internal fun allowsDictation(type:Int):Boolean{
    val variation=type and InputType.TYPE_MASK_VARIATION
    return when(type and InputType.TYPE_MASK_CLASS){
        InputType.TYPE_CLASS_TEXT->variation!=InputType.TYPE_TEXT_VARIATION_PASSWORD &&
            variation!=InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD &&
            variation!=InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
        InputType.TYPE_CLASS_NUMBER->variation!=InputType.TYPE_NUMBER_VARIATION_PASSWORD
        else->type!=InputType.TYPE_NULL
    }
}
class Voice:InputMethodService(){
    private lateinit var recovery:RecoveryPanel
    private val store=DictationRecoveryManager
    private fun safeField(attribute:EditorInfo?):Boolean{
        val type=attribute?.inputType?:return false
        if(attribute.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING!=0)return false
        val kind=type and InputType.TYPE_MASK_CLASS
        return allowsDictation(type) && (kind==InputType.TYPE_CLASS_TEXT || kind==InputType.TYPE_CLASS_NUMBER)
    }
    fun canRecover()=visible&&allowed&&stop==null&&safeField(currentInputEditorInfo)&&choice("recovery")==0
    fun resumeAuto(){if(!mathActive()&&!internalAudio()&&visible&&allowed&&choice("mode")==0)begin()}
    val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor()
    @Volatile private var epoch=0
    private var stop:AtomicBoolean?=null
    private lateinit var panel:Recorder
    private val info get()=panel.info
    private var detectedStyle=0
    @Volatile private var styleMode=0
    @Volatile private var stylePlan=listOf(0 to 0)
    @Volatile private var spoken=""
    private var stylePopup:PopupWindow?=null
    private var latestId=-1L
    private fun styleLabel(){
        val name=if(styleMode==0&&detectedStyle!=0)"✦ "+styles[detectedStyle].removePrefix("حفظ گفتار ") else if(styleMode==3)"اصلی" else styles[styleMode]

        panel.styleButton.tooltipText="سبک • "+name
        panel.styleButton.contentDescription="سبک نگارش، "+styles[styleMode]
        panel.styleButton.visibility=if(choice("showStyle")==0&&allowed)View.VISIBLE else View.GONE
    }
    private fun menuBox():LinearLayout=popupBox(308)
    private fun popupBox(width:Int):LinearLayout{
        stylePopup?.dismiss()
        val u=Ui(this)
        val box=u.row(true).apply{
            layoutDirection=View.LAYOUT_DIRECTION_RTL
            setPadding(dp(8),dp(6),dp(8),dp(6))
            background=u.round(u.bg,16)
        }
        val scroll=ScrollView(this).apply{addView(box)}
        val popup=PopupWindow(scroll,minOf((panel.width-dp(12)).coerceAtLeast(dp(96)),dp(width)),ViewGroup.LayoutParams.WRAP_CONTENT,false)
        popup.isOutsideTouchable=true
        popup.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        stylePopup=popup
        popup.setOnDismissListener{if(stylePopup===popup)stylePopup=null}
        popup.elevation=dp(9).toFloat()
        popup.isClippingEnabled=true
        scroll.background=u.round(u.bg,18).apply{setStroke(dp(1),0xffb7c8e0.toInt())}
        scroll.setPadding(dp(2),dp(2),dp(2),dp(2))
        scroll.clipToOutline=true
        popup.setTouchInterceptor{_,e->
            if(e.actionMasked==MotionEvent.ACTION_OUTSIDE){
                panel.dismissedAt=e.downTime
                popup.dismiss()
                true
            }else false
        }
        // Keep editor focus in the destination while the IME owns the menu.
        popup.inputMethodMode=PopupWindow.INPUT_METHOD_NOT_NEEDED
        val origin=IntArray(2)
        panel.getLocationOnScreen(origin)
        panel.post{
            if(stylePopup===popup && panel.isAttachedToWindow){
                val maxH=(panel.height-dp(28)).coerceAtLeast(dp(48))
                scroll.measure(View.MeasureSpec.makeMeasureSpec(popup.width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(maxH,View.MeasureSpec.AT_MOST))
                popup.height=scroll.measuredHeight
                popup.showAtLocation(panel,Gravity.TOP or Gravity.CENTER_HORIZONTAL,0,origin[1]+dp(6))
            }
        }
        return box
    }
    private fun showStyles(){
        if(!allowed||!visible)return
        val box=popupBox(266)
        val u=Ui(this)
        box.addView(u.label("سبک نگارش",16).apply{
            setTextColor(0xff5143a3.toInt())
            typeface=android.graphics.Typeface.DEFAULT_BOLD
        },-1,dp(38))
        val pairs=List(2){u.row().also{box.addView(it,-1,-2)}}
        styles.forEachIndexed{i,title->
            val row=u.key(title){
                stylePopup?.dismiss()
                detectedStyle=0
                styleMode=i
                if(choice("rememberStyle")==0)save("writingStyle",i)
                styleLabel()
                if(stop!=null){
                    val offset=spoken.indexOfLast{it in ".!?؟\n"}+1
                    stylePlan=when(choice("duringStyle")){
                        1->listOf(0 to i)
                        2->stylePlan
                        else->stylePlan.filter{it.first<offset}+(offset to i)
                    }
                }else if(choice("suggestStyle")==0)previewStyle(i)
            }
            row.markChoice(i==styleMode)
            row.compoundDrawablePadding=dp(3)
            row.gravity=Gravity.CENTER
            row.textSize=14f
            row.setPadding(dp(3),dp(5),dp(3),dp(5))
            row.minHeight=dp(48)
            row.isSelected=i==styleMode
            pairs[i/2].addView(row,LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(dp(2),dp(2),dp(2),dp(2))})
        }
        val item=store.get()
        if(item?.original!=null&&item.inserted&&item.id==latestId&&stop==null&&recent?.verified()==true){
            box.addView(u.key("تغییر سبک آخرین دیکته"){stylePopup?.dismiss();previewStyle(styleMode)},-1,dp(44))
        }
        if(item?.previous!=null&&item.id==latestId&&stop==null){
            box.addView(u.key("بازگردانی سبک قبلی"){stylePopup?.dismiss();replaceStyle(item,item.previous,true)},-1,dp(44))
        }
    }
    private fun showExtras(){
        val box=menuBox()
        val u=Ui(this)
        if(stop==null)box.addView(u.key("درج سریع تاریخ و ساعت"){
            val quick=menuBox()
            listOf("تاریخ امروز","ساعت فعلی","تاریخ و ساعت","روز هفته").forEachIndexed{kind,title->
                quick.addView(u.key(title){
                    stylePopup?.dismiss()
                    val connection=currentInputConnection
                    if(allowed&&visible&&stop==null&&connection!=null&&connection.getSelectedText(0).isNullOrEmpty()){
                        connection.commitText(Measures(this).now(kind),1)
                    }
                },-1,dp(48))
            }
        },-1,dp(44))
        if(stop==null&&choice("punctTools")==0)box.addView(u.key("، ؟ !  نشانه‌گذاری"){
            val tools=menuBox()
            val active=recent
            val item=store.get()
            val canEdit=item!=null&&item.inserted&&item.id==latestId&&active?.verified()==true&&changeMark(item.text,"")!=null
            tools.addView(u.label(if(canEdit)"اصلاح علامت پایانی" else "درج در محل نشانگر"),-1,dp(38))
            val connection=currentInputConnection
            for(signs in listOf(listOf("،","؛","؟","!",".",":","…"),listOf("«","»","(",")","[","]","—"),listOf(",",";","?","“","”","/","-"))){
                val row=u.row()
                for(sign in signs)row.addView(u.key(sign){
                    stylePopup?.dismiss()
                    if(canEdit)changeMark(item.text,sign)?.let{replaceStyle(item,it,false)}
                    else if(visible&&allowed&&stop==null&&connection!=null&&connection===currentInputConnection&&connection.getSelectedText(0).isNullOrEmpty())connection.commitText(sign,1)
                },LinearLayout.LayoutParams(0,dp(46),1f))
                tools.addView(row,-1,dp(46))
            }
            if(canEdit)tools.addView(u.key("حذف آخرین علامت"){
                stylePopup?.dismiss()
                changeMark(item.text,"")?.let{replaceStyle(item,it,false)}
            },-1,dp(46))
        },-1,dp(44))
        val shortcuts=u.row()
        fun shortcut(res:Int,title:String,action:()->Unit){
            shortcuts.addView(u.icon(res,title,action=action),LinearLayout.LayoutParams(dp(48),dp(48)).apply{marginStart=dp(6)})
        }
        if(stop==null){
            listOf("ضبط و متن جلسه","ساخت زیرنویس").forEachIndexed{i,title->
                shortcut(if(i==0)R.drawable.sound_wave else R.drawable.subtitles,title){
                    SummaryInsert.destination=destination()
                    SummaryInsert.value=null
                    stylePopup?.dismiss()
                    startActivity(Intent(this,Meeting::class.java).putExtra("video",i==1).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            shortcut(R.drawable.ic_translate,"ترجمهٔ آفلاین"){
                stylePopup?.dismiss()
                startActivity(Intent(this,Main::class.java).putExtra("page","ترجمهٔ آفلاین").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        shortcut(R.drawable.tune,"تنظیمات بیشتر"){stylePopup?.dismiss();abandon();settings(true)}
        box.addView(shortcuts,-1,dp(58))
    }
    private fun previewStyle(mode:Int){
        val item=store.get()?:return
        val original=item.original?:return
        val w=recent?:return
        if(!item.inserted||item.id!=latestId||!canRecover()||!w.verified())return
        val engine=StyleEngine(this,currentInputEditorInfo)
        val multiline=(currentInputEditorInfo.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE)!=0
        val token=epoch
        worker.execute{
            val formatted=runCatching{engine.format(original,mode)}.getOrDefault(original)
            val value=if(multiline)formatted else formatted.replace(Regex("\n+")," ")
            main.post{
                if(token!=epoch||styleMode!=mode||!canRecover()||recent!==w||store.get()!==item||!w.verified())return@post
                if(value.isBlank()||value==item.text)return@post
                val u=Ui(this)
                val box=menuBox()
                box.addView(u.label("سبک آخرین دیکته هم تغییر کند؟"),-1,dp(42))
                if(choice("stylePreview")==0)box.addView(ScrollView(this).apply{
                    addView(u.label(value).apply{gravity=Gravity.START;textDirection=View.TEXT_DIRECTION_FIRST_STRONG_RTL;isSaveEnabled=false})
                },-1,dp(96))
                box.addView(u.key("تغییر متن"){stylePopup?.dismiss();replaceStyle(item,value,false)},-1,dp(46))
                box.addView(u.key("فقط از این به بعد"){stylePopup?.dismiss()},-1,dp(46))
            }
        }
    }
    private fun replaceStyle(item:DictationRecoveryManager.Entry,value:String,undo:Boolean){
        val w=recent?:return
        if(!canRecover()||item.id!=latestId||store.get()!==item||w.ic!==currentInputConnection||!w.restyle(value)){
            info.text="متن یا نشانگر تغییر کرده است"
            return
        }
        store.replaceStyle(item,value,undo)
        info.text=if(undo)"نسخهٔ قبلی برگشت" else "سبک تغییر کرد • بازگردانی"
        info.setOnClickListener{store.get()?.let{e->e.previous?.let{replaceStyle(e,it,true)}}}
    }
    private val learning by lazy{Learning(this)}
    private var contribution:Pair<Spelling,Long>?=null
    private var dictationRound=0L
    private var recordingTicket:CaptureRequest?=null
    private var waiting:CaptureRequest?=null
    private var permissionScreen=false
    private fun internalAudio()=choice("audioInput")==1
    private fun destination():Destination?{
        val editor=currentInputEditorInfo?:return null
        if(!safeField(editor))return null
        val state=currentInputConnection?.commandState()?:return null
        return Destination(editor.packageName?:return null,editor.fieldId,editor.inputType,state)
    }
    private fun clearNotice(){
        panel.notice.removeAllViews()
        panel.notice.visibility=View.GONE
        panel.pending(false)
    }
    private fun notice(title:String,options:List<Pair<String,()->Unit>>){
        clearNotice()
        val u=Ui(this)
        panel.notice.addView(u.label(title,14),-1,-2)
        val bar=u.row()
        options.forEach{(label,action)->
            bar.addView(u.key(label){clearNotice();action()},LinearLayout.LayoutParams(0,dp(44),1f))
        }
        panel.notice.addView(bar,-1,-2)
        panel.notice.visibility=View.VISIBLE
        panel.pending(true)
    }
    private fun learn(pair:Spelling){
        if(choice("learnEdits",1)!=0 || !safeField(currentInputEditorInfo) || internalAudio())return
        if(!pair.valid())return
        val options=learning.record(pair,dictationRound)?:return
        contribution=pair to dictationRound
        if(options.isEmpty())return
        fun suggest(index:Int){
            val p=options[index].pair
            fun save(version:String?=null){
                if(!visible || !safeField(currentInputEditorInfo) || choice("learnEdits",1)!=0 || internalAudio())return
                val ok=learning.approve(p,null,version){snapshot->
                    notice(manualWarning,listOf("تأیید" to {save(snapshot)},"لغو" to {}))
                }
                if(ok)info.text="املا ذخیره شد"
            }
            val title="از این به بعد «${p.source}» را «${p.target}» بنویسم؟"
            notice(title,listOf("ذخیره" to {save()},"بعداً" to {learning.update{it.decide(p,Decision.WAIT)};Unit},
                "دیگر نپرس" to {learning.update{it.decide(p,Decision.MUTE)};Unit}))
        }
        if(options.size==1)suggest(0)
        else{
            val row=LinearLayout(this)
            val ui=Ui(this)
            notice("املای دلخواه «${pair.source}» را انتخاب کن",listOf("بستن" to {}))
            options.forEachIndexed{i,r->row.addView(ui.key("${r.pair.target}  ·  ${r.count}"){suggest(i)},-2,dp(44))}
            panel.notice.addView(HorizontalScrollView(this).apply{addView(row)},-1,-2)
        }
    }
    private fun setSource(value:Int){
        if(stop!=null)return
        waiting?.finish()
        waiting=null
        permissionScreen=false
        clearNotice()
        save("audioInput",value)
        refresh()
        if(value==1)info.text="برای دریافت مجوز، ضبط را لمس کن"
    }
    private fun outputMenu(){
        if(!allowed || pendingCommand!=null)return
        if(mathActive()){info.text="قالب فرمول را از بالای پنل انتخاب کن";return}
        val src=sourceCode()
        val dst=target()
        val current=if(mtCode(src)==dst)0 else choice("translateMode")
        val box=popupBox(242)
        val u=Ui(this)
        fun select(mode:Int,chooseTarget:Boolean=false){
            stylePopup?.dismiss()
            if(chooseTarget || mode!=0 && !hasTranslation(src,dst)){
                if(stop!=null){info.text="پس از پایان ضبط، زبان مقصد را تنظیم کن";return}
                startActivity(Intent(this,OutputSetup::class.java).apply{
                    putExtra("mode",mode)
                    if(!chooseTarget && mtCode(src)!=dst)putExtra("target",dst)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
                return
            }
            save("translateMode",mode)
            if(stop==null)refresh() else message("از ضبط بعدی اعمال می‌شود")
        }
        modes.forEachIndexed{i,label->
            box.addView(u.key(label){select(i)}.apply{
                gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL
                markChoice(i==current)
                minHeight=dp(48)
                setPadding(dp(14),dp(6),dp(14),dp(6))
            },-1,-2)
        }
        box.addView(u.key("زبان مقصد · "+languageName(dst)){select(current,true)}.apply{
            background=null
            setTextColor(u.accent)
            textSize=13f
        },-1,dp(44))
    }
    private fun sourceMenu(){
        if(stop!=null || pendingCommand!=null)return
        val box=menuBox()
        val ui=Ui(this)
        val supported=Build.VERSION.SDK_INT>=29
        listOf("میکروفون",if(supported)"صدای داخلی دستگاه" else "نیازمند اندروید ۱۰ یا بالاتر").forEachIndexed{i,label->
            val active=choice("audioInput")==i
            box.addView(ui.key(label){stylePopup?.dismiss();setSource(i)}.apply{
                markChoice(active)
                isEnabled=i==0 || supported
                if(!isEnabled)alpha=.5f

            },-1,dp(48))
        }
    }
    private fun playbackError(reason:String){
        waiting?.finish()
        waiting=null
        permissionScreen=false
        if(!visible || !internalAudio())return
        refresh()
        notice(reason,listOf("تلاش دوباره" to {begin()},"انتخاب میکروفون" to {setSource(0)}))
    }
    private fun requestPlayback(){
        clearNotice()
        if(Build.VERSION.SDK_INT<29){playbackError("نیازمند اندروید ۱۰ یا بالاتر");return}
        val target=destination()?:return playbackError("کادر مقصد قابل بررسی نیست")
        val request=CaptureRequest(target)
        CaptureRequest.pending?.finish()
        CaptureRequest.pending=request
        waiting=request
        permissionScreen=true
        request.onReady={
            if(visible && !permissionScreen && waiting===request)resumePlayback()
        }
        request.onLost={
            if(visible && !permissionScreen && waiting===request)playbackError(request.failure?:"مجوز قطع شد")
        }
        runCatching{
            startActivity(Intent(this,CaptureConsent::class.java).putExtra("request",request.key)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
        }.onFailure{request.fail("پنجرهٔ مجوز باز نشد");playbackError("پنجرهٔ مجوز باز نشد")}
        main.postDelayed({if(waiting===request && !request.started){
            request.finish()
            playbackError("مهلت مجوز تمام شد")
        }},90000)
    }
    private fun resumePlayback(){
        val ticket=waiting?:return
        permissionScreen=false
        if(ticket.failure!=null){playbackError(ticket.failure!!);return}
        if(ticket.target!=destination()){playbackError("کادر مقصد تغییر کرده است");return}
        if(ticket.ready){
            if(choice("mode")==2)info.text="برای ضبط صدای داخلی نگه دار"
            else begin()
        }else info.text="در انتظار مجوز صدای داخلی"
    }
    private var commandUndo:CommandUndo?=null
    private var guard:FieldState?=null
    private var checkingSpeech=false
    private var pendingCommand:PopupWindow?=null

    override fun onUpdateSelection(oldSelStart:Int,oldSelEnd:Int,newSelStart:Int,newSelEnd:Int,candidatesStart:Int,candidatesEnd:Int){
        super.onUpdateSelection(oldSelStart,oldSelEnd,newSelStart,newSelEnd,candidatesStart,candidatesEnd)
        val state=guard?:return
        if(state.a!=newSelStart || state.b!=newSelEnd || !state.validFor(currentInputConnection?.commandState())){
            val playback=recordingTicket!=null
            abandon()
            if(playback)playbackError("کادر مقصد تغییر کرد؛ ضبط لغو شد") else info.text="متن یا نشانگر تغییر کرد؛ عملیات لغو شد"
        }
    }

    private fun command(ic:InputConnection,state:FieldState?,action:SpokenAction,raw:String,multiline:Boolean,language:Int){
        fun message(msg:String){info.text=msg}
        if(state==null || currentInputConnection!==ic || !state.validFor(ic.commandState())){
            message("خواندن مطمئن این کادر ممکن نیست یا متن تغییر کرده")
            return
        }
        guard=state
        val token=epoch
        fun valid()=visible && allowed && epoch==token && guard===state && currentInputConnection===ic &&
            safeField(currentInputEditorInfo) && state.validFor(ic.commandState())
        fun applyEdit(range:IntRange,value:String,explicit:Boolean=false){
            if(!valid()){message("متن یا نشانگر تغییر کرده؛ ویرایش لغو شد");return}
            val start=range.first
            val end=range.last+1
            val original=state.text.substring(start,end)
            guard=null
            if(original==value){message("متن جدید با قبلی یکسان است");return}
            val cursor=state.offset+start+value.length
            val next=state.copy(text=state.text.replaceRange(start,end,value),a=cursor,b=cursor)
            if(ic.applyOnce(state,start,end,value,next)){
                commandUndo=CommandUndo(ic,next,state,start,start+value.length)
                refresh()
                message("انجام شد • بازگردانی با دکمهٔ حذف دیکته")
                if(explicit && language in 0..1)learn(Spelling(language,original,value))
            }else message("ویرایش تأیید نشد؛ متن را بررسی کن")
        }
        fun prompt(title:String,options:List<Pair<String,()->Unit>>){
            if(!valid()){message("ویرایش لغو شد");return}
            val box=menuBox()
            val popup=stylePopup?:return
            pendingCommand=popup
            popup.setOnDismissListener{
                if(pendingCommand===popup){pendingCommand=null;guard=null;refresh()}
                if(stylePopup===popup)stylePopup=null
            }
            val ui=Ui(this)
            box.addView(ui.label(title),-1,-2)
            for((label,run) in options){
                box.addView(ui.key(label){
                    if(pendingCommand===popup){
                        pendingCommand=null
                        popup.dismiss()
                        if(valid())run() else {guard=null;message("ویرایش لغو شد")}
                    }
                }.apply{minHeight=dp(48);setSingleLine(false);textDirection=View.TEXT_DIRECTION_FIRST_STRONG},-1,-2)
            }
            box.addView(ui.key("لغو"){popup.dismiss()},-1,dp(48))
        }
        val selection=state.left until state.right
        fun replaceWords(pair:Pair<String,String>,confirm:Boolean){
            val (source,value)=pair
            if(value.isBlank()){guard=null;message("متن جایگزین خالی است");return}
            val hits=state.matches(source)
            if(hits.isEmpty()){guard=null;message(if(state.partial && selection.isEmpty())"در بخش قابل خواندن پیدا نشد" else "عبارت پیدا نشد");return}
            val partial=state.partial && selection.isEmpty()
            if(hits.size==1 && !partial && !confirm){applyEdit(hits.first(),value,true);return}
            val scope=when{
                !selection.isEmpty()->"انتخاب فعلی"
                partial->"فقط بخش قابل خواندن از ${state.offset} تا ${state.offset+state.text.length}"
                else->"کل کادر"
            }
            prompt("$scope • جایگزینی «$source» با «$value»",hits.mapIndexed{index,r->
                val before=state.text.take(r.first).takeLast(96).split(' ').takeLast(5).joinToString(" ")
                val after=state.text.drop(r.last+1).take(96).split(' ').take(5).joinToString(" ")
                val context="${index+1} · $before 【${state.text.substring(r)}】 $after"
                context to {applyEdit(r,value,true)}
            })
        }
        when(action){
            SpokenAction.Unknown->prompt("فرمان نامشخص\n$raw",listOf("درج به‌عنوان متن" to {applyEdit(selection,raw)}))
            is SpokenAction.Literal->applyEdit(selection,action.text)
            SpokenAction.Line,SpokenAction.Paragraph->{
                if(!multiline){guard=null;message("این کادر تک‌خطی است");return}
                val value=if(action==SpokenAction.Line)"\n" else state.paragraph()
                if(state.partial && action==SpokenAction.Paragraph && (state.left<2 || state.text.length-state.right<2)){
                    guard=null;message("مرز پاراگراف مشخص نیست");return
                }
                if(selection.isEmpty())applyEdit(selection,value)
                else prompt("جایگزینی متن انتخاب‌شده؟\n«${state.text.substring(selection)}»",listOf("تأیید جایگزینی" to {applyEdit(selection,value)}))
            }
            SpokenAction.Delete->{
                val target=state.sentence()
                if(target==null){guard=null;message("مرز جمله مشخص نیست");return}
                prompt("حذف این متن؟\n«${state.text.substring(target)}»",listOf("تأیید حذف" to {applyEdit(target,"")}))
            }
            is SpokenAction.Replace->{
                if(action.alternatives.size==1)replaceWords(action.alternatives.first(),false)
                else prompt("برداشت درست را انتخاب کن",action.alternatives.map{pair->
                    "«${pair.first}» به «${pair.second}»" to {replaceWords(pair,true)}
                })
            }
            SpokenAction.Dictate->guard=null
        }
    }
    private var recent:Writer?=null
    private val repeatErase=object:Runnable{
        override fun run(){
            if(visible && panel.erase.isPressed && eraseOne())main.postDelayed(this,85)
        }
    }
    private fun eraseOne():Boolean{
        if(mathActive()){desk.edit("⌫");return stop==null}
        val ic=currentInputConnection?:return false
        if(!visible||!allowed)return false
        if(stop!=null || pendingCommand!=null)abandon()
        commandUndo=null
        recent=null
        refresh()
        return backspace(ic)
    }
    private fun discard(){
        val edit=commandUndo
        if(stop==null && edit!=null){
            commandUndo=null
            val restored=edit.connection===currentInputConnection && edit.restore()
            refresh()
            if(restored){
                clearNotice()
                contribution?.let{(pair,round)->learning.undo(pair,round)}
                contribution=null
            }
            info.text=if(restored)"فرمان بازگردانده شد" else "متن یا نشانگر تغییر کرده؛ بازگردانی نشد"
            return
        }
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
    private lateinit var desk:MathDesk
    private var mathConnection:InputConnection?=null
    private var mathState:FieldState?=null
    private var manualMath=false
    private fun mathActive()=::desk.isInitialized && desk.active
    private fun mathAccess()=allowed && safeField(currentInputEditorInfo)
    private fun openFormula(f:Formula?=null,left:String="",right:String="",raw:String=""){
        if(!visible || !mathAccess() || stop!=null)return
        val ic=currentInputConnection?:return
        val state=ic.commandState()?:run{info.text="کادر مقصد خوانا نیست";return}
        mathConnection=ic
        mathState=state
        recent=null
        recovery.hide()
        panel.collapse()
        desk.open(f,left,right,raw)
        refresh()
    }
    private fun insertFormula(value:String):Boolean{
        val state=mathState?:return false
        val ic=mathConnection?:return false
        if(!visible || !mathAccess() || stop!=null || currentInputConnection!==ic || !state.validFor(ic.commandState()))return false
        if(10.toChar() in value && currentInputEditorInfo.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE==0){
            info.text="برای کادر تک‌خطی، درج در متن را انتخاب کن"
            return false
        }
        val cursor=state.offset+state.left+value.length
        val next=state.copy(text=state.text.replaceRange(state.left,state.right,value),a=cursor,b=cursor)
        if(!ic.applyOnce(state,state.left,state.right,value,next))return false
        commandUndo=CommandUndo(ic,next,state,state.left,state.left+value.length)
        if(manualMath || choice("mathMode")==2)main.post{
            if(visible && currentInputConnection===ic && mathAccess() && stop==null){
                manualMath=true
                openFormula()
            }
        }
        return true
    }
    private fun hideFormula(){
        mathConnection=null
        mathState=null
        if(::desk.isInitialized)desk.hide()
    }
    private fun mixedKeys(){
        val box=panel.typing
        box.removeAllViews()
        val mixed=panel.inputMode.isEnabled && choice("mixedKeys")==1
        panel.inputMode.setImageResource(if(mixed)R.drawable.keyboard else R.drawable.input_modes)
        panel.inputMode.contentDescription=if(mixed)"نوع ورودی، ترکیبی" else "نوع ورودی، صوتی"
        panel.inputMode.tooltipText=panel.inputMode.contentDescription
        box.visibility=if(mixed && allowed && !mathActive())View.VISIBLE else View.GONE
        if(!mixed || !allowed)return
        val u=Ui(this)
        val height=dp(if(resources.configuration.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE)30 else 42)
        fun insert(value:String){
            if(!allowed || !visible || stop!=null || pendingCommand!=null || mathActive())return
            if(currentInputConnection?.commitText(value,1)==true){
                recent=null
                commandUndo=null
                refresh()
            }
        }
        fun line()=u.row().also{box.addView(it,-1,height)}
        fun key(row:LinearLayout,label:String,weight:Float=1f,action:()->Unit){
            row.addView(u.key(label,action).apply{
                setPadding(0,0,0,0)
                textSize=if(label.length>1)12f else 17f
                background=u.round(u.panel,7)
            },LinearLayout.LayoutParams(0,-1,weight).apply{setMargins(dp(1),dp(1),dp(1),dp(1))})
        }
        val mode=choice("typingLayout",if(sourceCode()=="en")1 else 0)
        val rows=when(mode){
            0->listOf("ضصثقفغعهخحجچ","شسیبلاتنمکگ","ظطزرذدپوژآ")
            1->listOf("qwertyuiop","asdfghjkl","zxcvbnm")
            2->listOf("QWERTYUIOP","ASDFGHJKL","ZXCVBNM")
            else->listOf("1234567890","۰۱۲۳۴۵۶۷۸۹","،.؟!@#-+/():")
        }
        rows.forEach{letters->
            val row=line()
            letters.forEach{ch->key(row,ch.toString()){insert(ch.toString())}}
        }
        fun layout(next:Int){save("typingLayout",next);mixedKeys()}
        val row=line()
        key(row,if(mode==0)"EN" else "فا"){layout(if(mode==0)1 else 0)}
        key(row,if(mode==3)"abc" else "۱۲۳"){layout(if(mode==3)1 else 3)}
        if(mode==1 || mode==2)key(row,"⇧"){layout(3-mode)}
        if(mode==0)key(row,"نیم",1.3f){insert("‌")}
        key(row,"فاصله",3f){insert(" ")}
        key(row,"."){insert(".")}
        key(row,"↵"){
            if(visible && allowed && stop==null && pendingCommand==null && !sendDefaultEditorAction(true))insert("\n")
        }
    }

    override fun onCreateInputView():View{
        panel=Recorder(this)
        panel.dismissMenu={
            val open=stylePopup?.isShowing==true
            if(open)stylePopup?.dismiss()
            open
        }
        desk=MathDesk(this,panel.mathHost,::menuBox,{stylePopup?.dismiss()},::insertFormula,{
            manualMath=false
            hideFormula()
            refresh()
        },{stop==null && visible && mathAccess()})
        listOf(Triple(R.drawable.ic_undo,"واگرد","↶"),Triple(R.drawable.ic_redo,"انجام مجدد","↷")).forEach{(res,label,action)->
            panel.mathHistory.addView(Ui(this).icon(res,label){desk.edit(action)},dp(44),dp(44))
        }
        panel.mathButton.setOnClickListener{
            if(stop!=null)abandon()
            if(mathActive()){manualMath=false;hideFormula();refresh()}
            else{manualMath=true;openFormula()}
        }
        panel.mathButton.setOnLongClickListener{
            if(stop==null){
                val box=menuBox()
                listOf("خاموش","تشخیص هوشمند","حالت تخصصی").forEachIndexed{i,label->
                    box.addView(Ui(this).key(label){
                        stylePopup?.dismiss()
                        save("mathMode",i)
                        manualMath=i==2
                        if(manualMath)openFormula() else{hideFormula();refresh()}
                    }.apply{markChoice(choice("mathMode")==i)},-1,-2)
                }
            }
            true
        }
        panel.source.setOnClickListener{sourceMenu()}
        panel.styleButton.setOnClickListener{showStyles()}
        panel.styleButton.setOnLongClickListener{
            val app=currentInputEditorInfo?.packageName
            val box=menuBox()
            val u=Ui(this)
            box.addView(u.label("سبک پیش‌فرض این برنامه"),-1,dp(44))
            styles.forEachIndexed{i,title->box.addView(u.key(title){save("styleApp.$app",i);stylePopup?.dismiss()}.apply{markChoice(choice("styleApp.$app",-1)==i)},-1,-2)}
            true
        }
        recovery=RecoveryPanel(this,panel)
        store.configure(this)
        store.changed={if(store.get()==null){stylePopup?.dismiss();recovery.expired()}}
        panel.language.setOnClickListener{
            val options=speechLanguages()
            val current=currentLanguage()
            val box=popupBox(if(options.size>4)264 else 218)
            val u=Ui(this)
            options.forEach{option->
                val active=option==current
                val name=option.label
                box.addView(u.key(name){
                    stylePopup?.dismiss()
                    if(!active){
                        val again=stop!=null
                        abandon()
                        selectLanguage(option)
                        refresh()
                        if(again&&choice("mode")!=2)begin()
                    }
                }.apply{
                    gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL
                    markChoice(active)
                    minHeight=dp(48)
                    setPadding(dp(14),dp(6),dp(14),dp(6))
                },-1,-2)
            }
        }
        panel.output.setOnClickListener{outputMenu()}
        panel.inputMode.isEnabled=false
        panel.inputMode.visibility=View.INVISIBLE
        panel.keyboard.setOnClickListener{leave()}
        panel.tune.tooltipText="تنظیمات · نگه‌داشتن برای ابزارها"
        panel.tune.setOnLongClickListener{showExtras();true}
        panel.tune.setOnClickListener{abandon();settings(true)}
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
                    MotionEvent.ACTION_UP->{v.isPressed=false;stop?.set(true)}
                    MotionEvent.ACTION_CANCEL->{v.isPressed=false;if(checkingSpeech || recordingTicket!=null)abandon() else stop?.set(true)}
                };true
            }
        }
        mixedKeys()
        refresh()
        return panel
    }
    private fun settings(direct:Boolean=false){
        startActivity(Intent(this,if(direct)KeyboardSettings::class.java else Main::class.java).apply{
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }
    private fun leave(preferGboard:Boolean=true){
        if(checkingSpeech || recordingTicket!=null || waiting!=null){permissionScreen=false;abandon()}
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
        styleLabel()
        panel.mathHistory.visibility=if(mathActive())View.VISIBLE else View.GONE
        panel.erase.contentDescription=if(mathActive())"حذف نماد فرمول" else "پاک کردن یک نویسه"
        panel.erase.tooltipText=panel.erase.contentDescription
        panel.mathButton.visibility=if(mathAccess() && (choice("mathKey")==0 || mathActive()))View.VISIBLE else View.GONE
        panel.mathButton.background=Ui(this).round(if(mathActive())Ui(this).accent else Ui(this).tint)
        panel.mathButton.setTextColor(if(mathActive())Ui(this).bg else Ui(this).ink)
        panel.styleButton.visibility=if(mathActive())View.GONE else panel.styleButton.visibility
        panel.typing.visibility=if(panel.inputMode.isEnabled && allowed && !mathActive() && choice("mixedKeys")==1 && stop==null)View.VISIBLE else View.GONE
        panel.render(stage,message,recent!=null || commandUndo!=null)
    }
    private fun abandon(){
        recordingTicket?.finish()
        recordingTicket=null
        if(!permissionScreen){waiting?.finish();waiting=null}
        if(::panel.isInitialized)clearNotice()
        checkingSpeech=false
        guard=null
        pendingCommand=null
        stylePopup?.dismiss();stylePopup=null;spoken=""
        if(::recovery.isInitialized)recovery.hide()
        epoch++;stop?.set(true);stop=null;pendingBack=false
        if(composing)writer?.ic?.finishComposingText()
        writer=null;composing=false;refresh()
        if(visible && ::recovery.isInitialized && commandUndo==null && !internalAudio() && !mathActive())recovery.show()
    }
    override fun onStartInput(attribute:EditorInfo?,restarting:Boolean){
        if(checkingSpeech || pendingCommand!=null || recordingTicket!=null)abandon()
        commandUndo=null
        recent=null
        super.onStartInput(attribute,restarting)
        val nextAllowed=allowsDictation(attribute?.inputType?:0)
        if(!restarting || !nextAllowed || nextAllowed!=allowed)endInputSession()
    }
    override fun onStartInputView(attribute:EditorInfo,restarting:Boolean){
        super.onStartInputView(attribute,restarting)
        if(restarting && visible && waiting==null)return
        hideFormula();manualMath=false
        abandon();visible=true
        detectedStyle=0
        styleMode=choice("writingStyle")
        allowed=allowsDictation(attribute.inputType)
        mixedKeys()
        refresh()
        if(choice("mathMode")==2 && mathAccess())openFormula()
        val insertion=SummaryInsert.value
        if(insertion!=null && SummaryInsert.destination!=null && SummaryInsert.destination==destination()){
            notice("درج خلاصه در این کادر؟",listOf("درج" to {
                if(SummaryInsert.destination==destination() && currentInputConnection?.commitText(insertion,1)==true)SummaryInsert.clear()
                clearNotice()
            },"انصراف" to {SummaryInsert.clear();clearNotice()}))
            return
        }
        if(internalAudio()){
            if(waiting!=null)resumePlayback() else info.text="برای ضبط صدای داخلی لمس کن"
        }else if(!recovery.show(true))resumeAuto()
    }
    private fun endInputSession(){
        visible=false
        if(::panel.isInitialized)panel.collapse()
        hideFormula()
        commandUndo=null
        recent=null
        main.removeCallbacks(repeatErase)
        abandon()
    }
    override fun onFinishInputView(finishingInput:Boolean){endInputSession();super.onFinishInputView(finishingInput)}
    override fun onFinishInput(){endInputSession();super.onFinishInput()}
    override fun onWindowHidden(){endInputSession();super.onWindowHidden()}
    override fun onDestroy(){permissionScreen=false;store.changed={};endInputSession();worker.shutdown();super.onDestroy()}
    private fun begin(){
        if(!visible||!allowed||!allowsDictation(currentInputEditorInfo?.inputType?:0)||stop!=null||pendingCommand!=null)return
        val ic=currentInputConnection?:return
        val internal=internalAudio()
        val ticket=if(internal)waiting else null
        if(internal){
            if(ticket==null){requestPlayback();return}
            if(ticket.failure!=null){playbackError(ticket.failure!!);return}
            if(!ticket.ready || ticket.started || ticket.target!=destination()){playbackError("مجوز یا کادر مقصد تغییر کرده");return}
            ticket.started=true
            waiting=null
            recordingTicket=ticket
            ticket.onLost={
                if(recordingTicket===ticket){
                    abandon()
                    playbackError(ticket.failure?:"ضبط داخلی قطع شد")
                }
            }
        }
        val projection=ticket?.owner?.projection
        val selection=currentLanguage()
        val model=selection.model
        val src=selection.code
        val dst=target()
        // Keep the destination unchanged until every paragraph has translated.
        val mt=if(mtCode(src)==dst)0 else choice("translateMode")
        val noiseRequested=!internal && choice("noise",1)==0
        if(!internal && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=0){info.text="مجوز میکروفون را فعال کن";settings();return}
        clearNotice()
        contribution=null
        val math=mathActive()
        val smart=!math && mathAccess() && choice("mathMode")==1
        val glossary=if(math || smart)mathWords() else emptyMap()
        val commands=!internal && !math && choice("voiceCommands",1)==0
        checkingSpeech=commands
        commandUndo=null
        val finalOnly=mt!=0 || math || smart || internal || commands || choice("final")==1
        val initial=ticket?.target?.state?:if(((mt!=0 && finalOnly) || math || smart || commands) && safeField(currentInputEditorInfo))ic.commandState() else null
        guard=initial
        val multiline=((currentInputEditorInfo?.inputType ?: 0) and InputType.TYPE_TEXT_FLAG_MULTI_LINE)!=0
        recovery.hide()
        val prior=store.get()?.takeIf{it.inserted&&it.id==latestId&&recent?.verified()==true}
        val priorWriter=if(prior!=null)recent else null
        val session=store.beginSession(!math && canRecover())
        latestId=session
        stylePlan=listOf(0 to styleMode)
        val engine=StyleEngine(this,currentInputEditorInfo)
        panel.info.setOnClickListener(null)
        val id=++epoch
        val flag=AtomicBoolean(false);stop=flag
        val selected=selection.index
        var lang=selected
        if(model==BASE && choice("mix$selected",1)==0){
            lang=lang or 4 or (choice("style") shl 7) or (choice("effort",1) shl 9)
            if(choice("brands")==0)lang=lang or 8
            if(choice("abbr")==0)lang=lang or 16
            if(choice("terms")==0)lang=lang or 32
        }
        val limit=if(choice("mode")==2)0 else seconds[choice("silence",2)]*1000
        val punctuation=Punctuation(this,currentInputEditorInfo?.inputType?:0)
        val writing=Writing(this,currentInputEditorInfo?.inputType?:0)
        val eligible=safeField(currentInputEditorInfo)
        val useLearned=eligible && choice("useEdits")==0
        recent=null
        val w=Writer(ic,finalOnly){panel.preview(it)};writer=w
        refresh()
        fun post(action:()->Unit){main.post{if(epoch==id&&visible)action()}}
        worker.execute{
            var claimed=false
            var recorder:AudioRecord?=null
            var noise:MicNoise?=null
            try{
                if(flag.get()){post{abandon()};return@execute}
                if(!internal){
                    claimed=microphone.compareAndSet(false,true)
                    if(!claimed){post{abandon();info.text="میکروفون در حال ضبط جلسه است"};return@execute}
                }
                val rec=openInput(internal,projection)
                recorder=rec
                if(flag.get()) {post{val back=pendingBack;abandon();if(back)leave()};return@execute}
                rec.startRecording()
                check(rec.recordingState==AudioRecord.RECORDSTATE_RECORDING)
                post{panel.render(Stage.LIVE,"در حال ضبط",false)}
                if(!internal)noise=runCatching{MicNoise(rec,noiseRequested){status->
                    post{if(panel.state==Stage.LIVE)panel.source.tooltipText=status}
                }}.getOrElse{
                    post{panel.source.tooltipText="کاهش نویز در دسترس نیست"}
                    null
                }
                var silentSamples=0
                var warned=false
                check(Native.start(if(model==BASE)Native.prepare(this) else modelSpec(model,src),lang))
                val data=ShortArray(2048);val meta=IntArray(2)
                var last=""
                while(!flag.get()){
                    val n=rec.read(data,0,data.size)
                    check(n>0)
                    if(internal){
                        if((0 until n).any{k->kotlin.math.abs(data[k].toInt())>8})silentSamples=0
                        else silentSamples+=n
                        if(!warned && silentSamples>=48000){
                            warned=true
                            post{notice("صدایی دریافت نمی‌شود",listOf("ادامه" to {},"توقف" to {flag.set(true)}))}
                        }
                    }
                    val levels=envelope(data,n)
                    val draft=checkNotNull(Native.step(data,n,false,meta))
                    if(epoch==id)spoken=draft
                    punctuation.observe(draft,meta[0])
                    val value=if(model!=BASE || math || smart)draft else if(stylePlan.last().second==3)draft else writing.apply(punctuation.prepare(draft),false)
                    val silence=meta[0];val currentLanguage=meta[1]
                    post{panel.levels(levels,silence,limit,currentLanguage)}
                    if(last!=value){
                        last=value
                        if(!math && !smart && !internal && !commands && (prior==null||!punctuation.possibleCorrection(draft)))store.updateDraft(session,value,raw=draft)
                        if(math)post{desk.live(draft)}
                        else if(commands || internal || smart || mt!=0)post{panel.preview(draft)}
                        else if(!finalOnly)post{composing=true;if(!w.put(value,false))panel.preview(value)}
                    }
                    if(limit>0 && meta[0]>=limit && (!internal || draft.isNotBlank()))break
                }
                rec.stop()
                runCatching{noise?.close()}
                noise=null
                if(internal)post{
                    clearNotice()
                    ticket?.finish()
                }
                post{panel.render(Stage.ENDING,"در حال اصلاح متن…",false)}
                val rawResult=checkNotNull(Native.step(data,0,true,meta))
                val language=if(model!=BASE)-1 else if(selected==2)meta[1] else selected
                if(math){
                    post{
                        val cancelled=pendingBack
                        abandon()
                        if(cancelled)leave()
                        else if(mathActive() && ic===currentInputConnection && mathAccess())desk.audio(rawResult,internal)
                    }
                    return@execute
                }
                if(commands){
                    val action=parseSpeech(rawResult)
                    if(action!=SpokenAction.Dictate){
                        post{
                            val back=pendingBack
                            abandon()
                            recovery.hide()
                            if(back)leave() else command(ic,initial,action,rawResult,multiline,language)
                        }
                        return@execute
                    }
                }
                if(smart){
                    val match=MathSpeech.auto(rawResult,glossary)
                    if(match!=null){
                        post{
                            val cancelled=pendingBack
                            abandon()
                            if(cancelled)leave()
                            else if(ic===currentInputConnection && initial?.validFor(ic.commandState())==true)
                                openFormula(match.second,match.first,match.third,rawResult)
                            else info.text="مقصد تغییر کرد؛ فرمول درج نشد"
                        }
                        return@execute
                    }
                }
                val plan=stylePlan
                val fix=if(internal || plan.last().second==3 || commands && initial==null)null else punctuation.correction(rawResult)
                if(fix!=null&&prior!=null&&priorWriter!=null){
                    post{
                        if(commands && (ic!==currentInputConnection || initial?.validFor(ic.commandState())!=true)){abandon();return@post}
                        val revised=changeMark(prior.text,fix)
                        val restored=store.get()===prior&&priorWriter.ic===currentInputConnection&&w.discard()
                        abandon()
                        if(restored&&revised!=null&&store.get()===prior&&priorWriter.ic===currentInputConnection&&priorWriter.verified()){
                            latestId=prior.id
                            recent=priorWriter
                            replaceStyle(prior,revised,false)
                            refresh()
                        }else info.text="امکان تأیید علامت قبلی وجود ندارد"
                    }
                    return@execute
                }
                val source=if(plan.size==1&&plan.first().second!=3)punctuation.boundaries(rawResult) else rawResult
                val formatted=if(model!=BASE)rawResult else runCatching{
                    buildString{
                        plan.forEachIndexed{index,(start,mode)->
                            val end=plan.getOrNull(index+1)?.first?:source.length
                            if(start<source.length)append(engine.format(source.substring(start,end.coerceAtMost(source.length)),mode))
                        }
                    }
                }.getOrDefault(rawResult)
                val original=if(model!=BASE)rawResult else if(useLearned && language in 0..1 && parseSpeech(rawResult)==SpokenAction.Dictate)
                    learning.transform(formatted,language) else formatted
                val sourceLanguage=if(src=="auto")detectCode(rawResult,model,language) else src
                if(mt!=0)store.updateDraft(session,original,true,rawResult)
                val result=runCatching{translated(original,sourceLanguage,dst,mt)}.getOrElse{
                    post{
                        if(!finalOnly && ic===currentInputConnection && w.put(original,true)){
                            recent=w
                            store.get()?.takeIf{it.id==session}?.let{store.inserted(it,this)}
                            abandon()
                            info.text="ترجمه آماده نیست؛ متن اصلی درج شد"
                        }else{
                            abandon()
                            info.text="بستهٔ ترجمه آماده نیست؛ اصل متن در بازیابی است"
                        }
                    }
                    return@execute
                }
                post{
                    if(internal && (ticket?.failure!=null || ticket?.target!=destination())){
                        abandon()
                        playbackError("کادر مقصد تغییر کرد؛ درج نشد")
                        return@post
                    }
                    if(mt!=0 || commands || internal || smart){
                        if(ic!==currentInputConnection || (initial!=null && !initial.validFor(ic.commandState()))){
                            abandon()
                            info.text="متن یا نشانگر تغییر کرد؛ درج نشد"
                            return@post
                        }
                        guard=null
                    }
                    store.updateDraft(session,result,true,rawResult)
                    if(styleMode==0){detectedStyle=engine.resolve(rawResult,0);styleLabel()}
                    val ok=w.put(if(multiline) result else result.replace(Regex("\\n+")," "),true)
                    if(ok&&w.hasText()){
                        if(!internal)dictationRound++
                        recent=w
                        store.get()?.takeIf{it.id==session}?.let{store.inserted(it,this)}
                    }
                    val goBack=pendingBack
                    abandon()
                    if(goBack)leave()
                    else if(!ok) info.text="درج نشد؛ جای نشانگر تغییر کرده است"
                    else if(result.isBlank())info.text="گفتاری شنیده نشد"
                    else if(choice("back")==1)leave(preferGboard=false)
                }
            }catch(ex:Exception){
                android.util.Log.e("TinyVoice","Session failed",ex)
                post{abandon();if(internal)playbackError("ضبط صدای داخلی انجام نشد") else info.text="ضبط انجام نشد. مجوز و دسترسی میکروفون را بررسی کن."}
            }finally{runCatching{noise?.close()};recorder?.release();if(claimed)microphone.set(false);Native.close();if(mt!=0)Native.translate("","")}
        }
    }
}
