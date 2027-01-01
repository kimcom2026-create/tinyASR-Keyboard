package io.tiny.voice

import android.content.*
import android.graphics.*
import android.view.*
import android.widget.*
import org.json.*

internal class MathDesk(
    val c:Context,val host:LinearLayout,val menu:()->LinearLayout,val dismiss:()->Unit,
    val insert:(String)->Boolean,val exit:()->Unit,val idle:()->Boolean
){
    private val ui=Ui(c)
    private val draft=MathDraft()
    private val picture=MathPreview(c).apply{ink=ui.ink}
    private val content=HorizontalScrollView(c).apply{isFillViewport=true;addView(picture)}
    private val chips=ui.row()
    private val track=HorizontalScrollView(c).apply{layoutDirection=View.LAYOUT_DIRECTION_LTR;addView(chips)}
    private val summary=ui.label("",12).apply{maxLines=2;setTextIsSelectable(true)}
    private val format=ui.key(""){if(idle())formats()}
    private val commitButton=ui.key("درج"){if(idle())safe{send()}}
    private val raw=ui.label("",12).apply{maxLines=2}
    private val tools=ui.row()
    private var spoken=""
    private var prefix=""
    private var suffix=""
    private var ownLine=false
    private var expanded=false
    var active=false
        private set
    private val digits get()=c.choice("mathDigits")
    private val mode get()=c.choice("mathFormat")
    private val multiplication get()=c.choice("mathProduct")
    private fun key(title:String,fn:()->Unit)=ui.key(title){if(idle())safe(fn)}.apply{
        minWidth=c.dp(42);minHeight=c.dp(42);setPadding(c.dp(7),0,c.dp(7),0);textSize=15f
    }
    private fun safe(fn:()->Unit){
        try{fn()}catch(e:Exception){summary.text=e.message?:"عبارت را بررسی کن"}
    }
    private fun choose(title:String,actions:List<Pair<String,()->Unit>>,selected:Int=-1){
        val list=menu()
        list.addView(ui.label(title,14),-1,-2)
        actions.forEachIndexed{i,(label,fn)->list.addView(key(label){dismiss();fn()}.apply{if(selected>=0)markChoice(i==selected)},-1,-2)}
        list.addView(key("لغو"){dismiss()},-1,-2)
    }
    private val compact=c.resources.configuration.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE
    private val tabs=ui.row()
    private val navigation=ui.row()
    private val preview=FrameLayout(c)
    private val empty=ui.row(true)
    private val keys=HorizontalScrollView(c).apply{addView(tools);isHorizontalScrollBarEnabled=false}
    private val tabScroll=HorizontalScrollView(c).apply{
        layoutDirection=View.LAYOUT_DIRECTION_RTL
        addView(tabs)
        isHorizontalScrollBarEnabled=false
    }
    private var category="پایه"
    private val buttonNames=mapOf("^" to "xⁿ","_" to "xₙ","a/b" to "a/b","( )" to "( )","abs" to "|x|","vec" to "→v")
    private fun toolsRow(names:List<String>){
        tools.removeAllViews()
        val rows=if(compact)1 else 2
        val columns=maxOf(8,(names.size+rows-1)/rows)
        val available=host.width.takeIf{it>0}?: (c.resources.displayMetrics.widthPixels-c.dp(32))
        val cell=maxOf(c.dp(38),available/8)
        for(col in 0 until columns){
            val column=ui.row(true)
            for(row in 0 until rows){
                val v=names.getOrNull(row*columns+col)?.replace("()","( )")
                val tile=if(v==null)Space(c) else key(labels[v]?:buttonNames[v]?:v){
                    draft.act(v)
                    update()
                }.apply{
                    directionLTR()
                    minWidth=0
                    minHeight=0
                    textSize=if(text.length>3)12f else if(text.length==1)20f else 16f
                    typeface=Typeface.create("sans-serif-medium",0)
                    setPadding(c.dp(3),0,c.dp(3),0)
                    setSingleLine()
                    background=ui.round(0xfff2f5f9.toInt(),10)
                    setTextColor(if(v in listOf("+","−","×","÷","=","±","^","_","x²","x³","√","a/b","( )"))ui.accent else ui.ink)
                    contentDescription=when(v){"^"->"توان";"_"->"اندیس";"a/b"->"کسر";else->text}
                }
                column.addView(tile,LinearLayout.LayoutParams(-1,0,1f).apply{setMargins(c.dp(2),c.dp(2),c.dp(2),c.dp(2))})
            }
            tools.addView(column,if(category=="محدوده")c.dp(94) else cell,-1)
        }
        keys.scrollTo(0,0)
    }
    private fun selectCategory(name:String){
        category=name
        for(i in 0 until tabs.childCount){
            val tab=tabs.getChildAt(i) as TextView
            tab.isSelected=tab.text==name
            tab.setTextColor(if(tab.isSelected)ui.accent else ui.muted)
            tab.typeface=if(tab.isSelected)Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            tab.background=if(tab.isSelected)ui.round(ui.tint,10) else null
            if(tab.isSelected)tab.post{tab.requestRectangleOnScreen(Rect(0,0,tab.width,tab.height),true)}
        }
        toolsRow(symbols.getValue(name).split(" "))
    }
    fun edit(action:String){
        if(active && idle())safe{draft.act(action);update()}
    }
    private val symbols=linkedMapOf(
        "پایه" to "+ − × ÷ = () ± π x y z x² ^ _ √ a/b",
        "اعداد" to "1 2 3 4 5 6 7 8 9 0 . − + × ÷ =",
        "لاتین" to "x y z a b c d e f g h i j k l m n o p q r s t u v w Aa",
        "یونانی" to (MathSpeech.greek+"Δ"+"Σ"+"Ω").joinToString(" "),
        "توابع" to "sin cos tan cot log ln exp lim abs vec ∑ ∏ ∫ ∂ ∇ !",
        "بیشتر" to "∞ · ∛ % ° ! x³ ± ∫ ∑ ∏ ∂ ∇ ∠ ∝ ∅",
        "مقایسه و مجموعه" to "= ≈ ≠ ≥ ≤ < > ± ∈ ∉ ∅ ⊂ ∩ ∪ ∀ ∃ ∧ ∨ ⇒ → ℕ ℝ",
        "واحد" to "mm cm m km kg s N kN Pa kPa MPa GPa Hz ° % ‰",
        "محدوده" to "frac den endFrac endScript endRoot endAbs from to matrix , ; endMatrix [ ] { }"
    )
    private val labels=mapOf("frac" to "صورت","den" to "مخرج","endFrac" to "پایان کسر","endScript" to "پایان توان / اندیس","endRoot" to "پایان جذر","endAbs" to "پایان قدر مطلق","from" to "از","to" to "تا","matrix" to "ماتریس","endMatrix" to "پایان ماتریس","when" to "وقتی","approach" to "میل کند")
    init{
        host.layoutDirection=View.LAYOUT_DIRECTION_LTR
        val top=ui.row()
        fun icon(res:Int,label:String,action:()->Unit)=ui.icon(res,label){
            if(idle())safe(action)
        }.apply{
            setPadding(c.dp(10),c.dp(10),c.dp(10),c.dp(10))
            setColorFilter(ui.ink)
        }
        top.addView(icon(R.drawable.ic_close,"خروج از فرمول"){close()},c.dp(42),-1)
        format.apply{
            background=null
            setTextColor(Tone.OCEAN.ink)
            isSingleLine=true
            ellipsize=android.text.TextUtils.TruncateAt.END
            setPadding(0,0,0,0)
        }
        top.addView(format,LinearLayout.LayoutParams(0,-1,1f))
        top.addView(icon(R.drawable.ic_copy,"کپی فرمول"){copy()},c.dp(42),-1)
        top.addView(icon(R.drawable.ic_more,"ابزارهای فرمول"){more()},c.dp(42),-1)
        commitButton.apply{
            setTextColor(ui.bg)
            background=ui.round(ui.accent,12)
            setPadding(0,0,0,0)
        }
        top.addView(commitButton,LinearLayout.LayoutParams(c.dp(68),c.dp(36)).apply{marginStart=c.dp(6)})
        host.addView(top,-1,c.dp(if(compact)36 else 46))
        preview.background=ui.round(0xfff4f9f8.toInt(),14).apply{setStroke(c.dp(1),0xffd2e6e1.toInt())}
        content.isHorizontalScrollBarEnabled=false
        preview.addView(content,-1,-1)
        empty.addView(ui.label("فرمول را بگو یا از نمادها بساز",14).apply{
            setTextColor(ui.ink)
            setPadding(0,0,0,0)
        })
        if(!compact)empty.addView(ui.label("مثلاً «ایکس به توان دو به‌علاوهٔ یک»",12).apply{
            setTextColor(ui.muted);setPadding(0,c.dp(2),0,0)
        })
        preview.addView(empty,-1,-1)
        host.addView(preview,-1,c.dp(if(compact)40 else 66))
        host.addView(raw,-1,-2)
        summary.setPadding(0,c.dp(2),0,c.dp(2))
        summary.setTextColor(ui.muted)
        summary.addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){summary.visibility=if(s.isNullOrBlank())View.GONE else View.VISIBLE}
            override fun afterTextChanged(s:android.text.Editable?){}
        })
        host.addView(summary,-1,-2)
        navigation.addView(icon(R.drawable.ic_left,"یک نماد به عقب"){edit("←")},c.dp(40),-1)
        track.isHorizontalScrollBarEnabled=false
        navigation.addView(track,LinearLayout.LayoutParams(0,-1,1f))
        navigation.addView(icon(R.drawable.ic_right,"یک نماد به جلو"){edit("→")},c.dp(40),-1)
        host.addView(navigation,-1,c.dp(if(compact)32 else 40))
        tabs.layoutDirection=View.LAYOUT_DIRECTION_RTL
        (symbols.keys+"دلخواه").forEach{name->
            val tab=key(name){
                if(name=="دلخواه"){
                    val pins=c.mathMap("formulaPins")
                    if(pins.isEmpty())summary.text="نمادهای دلخواه را در تنظیمات فرمول‌نویسی اضافه کن"
                    else choose("نمادهای دلخواه",pins.map{(k,v)->k to {draft.insert(MathSpeech.tokens(v));update()}})
                }else selectCategory(name)
            }.apply{
                textSize=13f
                setPadding(c.dp(12),0,c.dp(12),0)
                minHeight=0
            }
            tabs.addView(tab,-2,-1)
        }
        host.addView(tabScroll,LinearLayout.LayoutParams(-1,c.dp(34)).apply{setMargins(0,c.dp(4),0,c.dp(4))})
        host.addView(keys,-1,c.dp(if(compact)40 else 88))
        host.addOnLayoutChangeListener{_,l,_,r,_,oldL,_,oldR,_->
            if(r-l!=oldR-oldL && r>l)toolsRow(symbols.getValue(category).split(" "))
        }
        selectCategory("پایه")
    }
    fun open(parsed:Formula?=null,before:String="",after:String="",source:String=""){
        prefix=before
        suffix=after
        spoken=source
        ownLine=false
        draft.reset(parsed?.tokens.orEmpty())
        active=true
        host.visibility=View.VISIBLE
        update()
    }
    fun hide(){
        active=false
        host.visibility=View.GONE
        draft.reset()
        spoken="";prefix="";suffix=""
        raw.text="";summary.text="";picture.drawing=null;chips.removeAllViews()
    }
    private fun close(){hide();exit()}
    fun live(text:String){
        if(!active || c.choice("mathLive")!=0)return
        runCatching{
            val tokens=MathSpeech.dictation(text,c.mathWords())
            val f=MathSpeech.parse(draft.step.items.take(draft.step.cursor)+tokens+draft.step.items.drop(draft.step.end))
            showDrawing(f)
            summary.text=if(f.complete)FormulaFormats.output(f,0,digits,multiplication).takeLast(120) else "در حال تشخیص فرمول…"
        }
    }
    private fun showDrawing(f:Formula){
        empty.visibility=if(f.tokens.isEmpty())View.VISIBLE else View.GONE
        picture.drawing=if(f.tokens.isEmpty())null else MathDrawing(f,digits)
        picture.zoom=c.resources.displayMetrics.density*listOf(.65f,.9f,.5f)[c.choice("mathSize")]
        picture.requestLayout()
        picture.invalidate()
        if(draft.step.cursor==draft.step.items.size)content.post{content.fullScroll(View.FOCUS_RIGHT)}
    }
    fun audio(text:String,internal:Boolean){
        if(!active)return
        spoken=text
        safe{
            val choices=draft.receive(text,c.mathWords(),!internal && c.choice("mathVoice")==0)
            update()
            if(choices.isNotEmpty())choose("کدام بخش تغییر کند؟",choices.map{(label,act)->label to {act();update()}})
        }
    }
    private fun text():String{
        val value=FormulaFormats.output(draft.formula,mode,digits,multiplication)
        if(mode>=4)return value
        val tag=if(ownLine && c.choice("mathNumber",1)==0)"   ("+c.choice("mathSerial",1)+")" else ""
        val math=if(ownLine)"\n$value$tag\n" else if(prefix.isNotEmpty() || suffix.isNotEmpty())"\u2066$value\u2069" else value
        return prefix+math+suffix
    }
    private fun update(){
        val f=draft.formula
        val step=draft.step
        raw.visibility=if(spoken.isNotEmpty() && c.choice("mathRaw",1)==0)View.VISIBLE else View.GONE
        raw.text=spoken
        showDrawing(f)
        format.text=mathFormats[mode]+"  ▾"
        format.textSize=14f
        commitButton.text=if(mode>=5)"فایل" else "درج"
        commitButton.isEnabled=f.complete
        commitButton.alpha=if(f.complete)1f else .45f
        navigation.visibility=if(step.items.isEmpty())View.GONE else View.VISIBLE
        summary.setTextColor(if(!f.complete && f.tokens.isNotEmpty())Tone.GOLD.ink else ui.muted)
        summary.text=when{
            draft.hint.isNotBlank()->draft.hint
            f.tokens.isEmpty()->""
            f.tokens.last().endsWith(".")->"رقم بعد از ممیز را وارد کن"
            !f.complete->f.issues.take(2).joinToString(" • ")
            mode>=5->mathFormats[mode]+"  ·  ذخیره به‌صورت فایل"
            mode in 1..3->text().take(120)
            else->""
        }
        summary.textDirection=if(prefix.isBlank() && suffix.isBlank())View.TEXT_DIRECTION_LTR else View.TEXT_DIRECTION_FIRST_STRONG_RTL
        chips.removeAllViews()
        var focus:View?=null
        for(i in 0..step.items.size){
            if(i==step.cursor && i==step.end){
                val caret=View(c).apply{background=ui.round(ui.accent,2)}
                chips.addView(caret,c.dp(2),c.dp(22))
                focus=caret
            }
            if(i==step.items.size)break
            val v=step.items[i]
            val chip=key(labels[v]?:v){
                if(draft.step.cursor==i && draft.step.end==i+1)draft.select(i+1)
                else draft.select(i,i+1)
                update()
            }.apply{
                directionLTR()
                minWidth=c.dp(32)
                background=null
                typeface=Typeface.DEFAULT
                setTextColor(ui.muted)
                if(i in step.cursor until step.end){
                    background=ui.round(ui.tint,10);setTextColor(ui.accent)
                    if(i==step.cursor)focus=this
                }
                setOnLongClickListener{
                    if(idle()){
                        val lo=minOf(i,draft.step.cursor)
                        draft.select(lo,maxOf(i+1,draft.step.end));update()
                    }
                    true
                }
            }
            chips.addView(chip,-2,-1)
        }
        track.post{focus?.let{track.scrollTo((it.left-track.width/2).coerceAtLeast(0),0)}}
        val token=draft.selected.singleOrNull()
        val alternatives=when(token){
            "p","P","π"->listOf("p","P","π")
            "e","E","a","A"->listOf("a","A","e","E")
            "i","I","l","L","1"->listOf("i","I","l","L","1")
            "×","x","X"->listOf("x","X","×","·")
            "sin","cos","tan"->listOf("sin","cos","tan")
            else->emptyList()
        }
        if(alternatives.isNotEmpty()){
            val current=chips.getChildAt(step.cursor) as? TextView
            current?.apply{
                text=text.toString()+" ▾"
                setOnClickListener{if(idle())choose("جایگزینی نماد",alternatives.map{v->v to {draft.insert(listOf(v));update()}}+
                    ("ادامه بعد از نماد" to {draft.select(step.end);update()}))}
            }
        }
    }
    private fun TextView.directionLTR(){textDirection=View.TEXT_DIRECTION_LTR}
    private fun copy(){
        val selected=draft.selected
        val value=if(selected.isEmpty())text() else FormulaFormats.output(MathSpeech.parse(selected),mode,digits,multiplication)
        if(mode>=5){summary.text="برای این قالب از ذخیرهٔ فایل استفاده کن";return}
        c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ƒx",value))
        summary.text="کپی شد"
    }
    private fun send(){
        if(!draft.formula.complete)return
        if(mode>=5){c.mathFile(draft.formula,mode);return}
        if(insert(text())){
            if(c.choice("mathRemember",1)==0)c.prefs.edit().putString("mathLast",JSONArray(draft.step.items).toString()).apply()
            if(ownLine && c.choice("mathNumber",1)==0)c.save("mathSerial",c.choice("mathSerial",1)+1)
            close()
        }else summary.text="کادر یا نشانگر تغییر کرده؛ دوباره مقصد را انتخاب کن"
    }
    private fun formats(){
        choose("قالب درج یا ذخیره",mathFormats.mapIndexed{i,label->label to {c.save("mathFormat",i);update()}},mode)
    }
    private fun more(){
        val actions=linkedMapOf<String,()->Unit>()
        actions["بزرگ‌نمایی / کوچک‌نمایی"]={
            expanded=!expanded
            preview.layoutParams=preview.layoutParams.apply{height=c.dp(if(expanded)124 else if(compact)40 else 66)}
        }
        actions[if(ownLine)"درج در متن" else "سطر مستقل"]={ownLine=!ownLine;update()}
        actions["پیش‌نمایش کامل قالب"]={if(draft.formula.complete)choose(text(),emptyList())}
        actions["کتابخانهٔ محلی"]={
            val rows=c.mathMap("formulaShelf").map{(k,v)->k to {draft.insert(MathSpeech.tokens(v));update()}}
            choose("فرمول‌ها",rows+formulaSamples.map{(k,v)->k to {draft.insert(v.split(" "));update()}})
        }
        actions["ذخیره در کتابخانه"]={
            check(draft.formula.complete){"فرمول ناقص است"}
            val shelf=JSONObject(c.prefs.getString("formulaShelf",null)?:"{}")
            shelf.put(FormulaFormats.output(draft.formula,0).take(80),draft.step.items.joinToString(" "))
            check(c.prefs.edit().putString("formulaShelf",shelf.toString()).commit())
            summary.text="به کتابخانه افزوده شد"
        }
        if(c.choice("mathRemember",1)==0 && c.prefs.contains("mathLast"))actions["بازیابی آخرین فرمول"]={
            val json=JSONArray(c.prefs.getString("mathLast","[]"))
            draft.insert(List(json.length()){json.getString(it)},true);update()
        }
        actions["اجزای ساختاری"]={
            val nodes=draft.formula.root.nodes().filter{it.until>it.from && it.parts.isNotEmpty()}
            choose("بخش موردنظر",nodes.map{n->
                (draft.step.items.subList(n.from,n.until).joinToString(" ").take(75)) to {draft.select(n.from,n.until);update()}
            })
        }
        actions["جایگذاری مقدار متغیر"]={
            val vars=draft.formula.root.nodes().filter{it.kind=="atom" && it.value.length==1 && it.value.first().isLetter()}.map{it.value}.distinct()
            choose("متغیر را انتخاب کن",vars.map{v->v to {
                val at=draft.step.items.indexOf(v)
                draft.select(at,at+1)
                update()
                summary.text="مقدار $v را بگو یا از پنل اعداد انتخاب کن"
                selectCategory("اعداد")
            }})
        }
        listOf("صورت","مخرج","جزء","همه","پاک","برو به توان","برو به اندیس","تبدیل به کسر","حرف بزرگ","حرف کوچک").forEach{key->
            actions[key]={draft.act(key);update()}
        }
        actions["ذخیره فایل"]={if(draft.formula.complete)c.mathFile(draft.formula,mode)}
        choose("ابزارهای فرمول",actions.toList())
    }
}
