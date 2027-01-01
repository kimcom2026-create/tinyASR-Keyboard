package io.tiny.voice

import android.app.*
import android.content.*
import android.widget.*
import android.text.*
import android.text.style.BackgroundColorSpan
import org.json.JSONArray
import org.json.JSONObject

val writingOptions=listOf("اصلاح خودکار نیم‌فاصله","می و نمی","پسوندهای جمع","افعال محاوره‌ای","ضمایر و پسوندهای وابسته","تر و ترین","کلمات مرکب","حفظ نام‌های خاص","واژه‌نامه شخصی","اصلاح زنده","جمع واژه‌های لاتین","استانداردسازی نویسه‌ها")

class Writing(c:Context,inputType:Int=1){
    private val measures=Measures(c)
    private val numeric=inputType and 15 in listOf(2,3,4)
    private val numberFlags=if(c.choice("num")!=0)0 else {
        var mask=(1 shl 24) or (c.choice("digits") shl 14) or (c.choice("money") shl 17)
        if(!numeric&&c.choice("group")==0)mask=mask or (1 shl 16)
        if(c.choice("toman",1)==0)mask=mask or (1 shl 19)
        if(numeric)mask=mask or (1 shl 20)
        if(c.choice("bankDigits",1)==0)mask=mask or (1 shl 21)
        if(c.choice("dateTime")==0)mask=mask or (1 shl 22)
        if(c.choice("shortYear",1)==0)mask=mask or (1 shl 27)
        if(c.choice("dates")!=0)mask=mask or (1 shl 28)
        if(c.choice("times")!=0)mask=mask or (1 shl 29)
        mask=mask or (1 shl 30)
        if(!numeric&&c.choice("cardGroups")==0)mask=mask or (1 shl 23)
        if(c.choice("numberCommands",1)==0)mask=mask or (1 shl 25)
        if(!numeric&&c.choice("mobileGroups",1)==0)mask=mask or (1 shl 26)
        mask
    }
    private val flags=writingOptions.indices.fold(c.choice("writingLevel",1) shl 12){bits,i->
        if(c.choice("writing$i",if(i>=10)1 else 0)==0)bits or (1 shl i) else bits
    }
    private val rules=buildString{
        val rows=JSONArray(c.prefs.getString("customWriting","[]"))
        for(mode in listOf(1,0,2))for(i in 0 until rows.length()){
            val row=rows.getJSONObject(i)
            if(!row.getBoolean("on")||row.getInt("mode")!=mode)continue
            val target=row.getString("target")
            if(mode!=1)appendLine("$target\t$target")
            for(key in row.getString("keys").split('|')){
                val term=key.trim()
                appendLine(term+"\t"+if(mode==1)term else target)
            }
        }
    }
    private var previous=""
    private var preview=""
    private var stableInput=""
    private var stableOutput=""
    fun apply(text:String,end:Boolean):String{
        if(end)return format(text,true)
        if(text==previous)return preview
        if(!text.startsWith(stableInput)){
            stableInput=""
            stableOutput=""
        }
        val start=text.lastIndexOf('\n')+1
        if(start>stableInput.length){
            stableOutput+=format(text.substring(stableInput.length,start),true)
            stableInput=text.substring(0,start)
        }
        previous=text
        preview=stableOutput+format(text.substring(start),false)
        return preview
    }
    private fun format(text:String,end:Boolean):String{
        if((flags and 1==0&&numberFlags==0)||text.isBlank())return text
        val corrected=runCatching{Native.correct(text,flags or numberFlags,rules,end)}.getOrNull()?:text
        if(numeric||numberFlags==0)return corrected
        return runCatching{measures.format(corrected,end)}.getOrDefault(corrected)
    }
}

fun dictionary(a:Activity,seed:String=""){
    val rows=JSONArray(a.prefs.getString("customWriting","[]"))
    val ui=Ui(a)
    val list=ui.row(true)
    val search=EditText(a).apply{hint="جست‌وجو"}
    val modes=listOf("اصلاح خودکار","حفظ املای اصلی","نگارش دلخواه")
    fun saveRows(){a.prefs.edit().putString("customWriting",rows.toString()).apply()}
    lateinit var refresh:()->Unit
    fun edit(index:Int){
        val old=rows.optJSONObject(index)
        val box=ui.row(true)
        val keys=EditText(a).apply{hint="تلفظ‌ها را با | جدا کن";setText(old?.getString("keys")?:seed)}
        val target=EditText(a).apply{hint="نگارش دلخواه";setText(old?.getString("target").orEmpty())}
        val mode=Spinner(a).apply{adapter=ArrayAdapter(a,android.R.layout.simple_spinner_dropdown_item,modes);setSelection(old?.getInt("mode")?:if(seed.isEmpty())0 else 1)}
        val enabled=CheckBox(a).apply{text="فعال";isChecked=old?.getBoolean("on")?:true}
        listOf(keys,mode,target,enabled).forEach{box.addView(it,-1,-2)}
        val dialog=AlertDialog.Builder(a).setView(box).setPositiveButton("ذخیره",null).setNegativeButton("انصراف",null)
        if(old!=null)dialog.setNeutralButton("حذف"){_,_->rows.remove(index);saveRows();refresh()}
        val window=dialog.show().apply{polish()}
        window.getButton(-1).setOnClickListener{
            val input=keys.text.toString().trim()
            val output=target.text.toString().trim()
            if(input.split('|').any{it.isBlank()}||input.contains(Regex("[\\r\\n\\t]"))){keys.error="ورودی معتبر وارد کن";return@setOnClickListener}
            if(mode.selectedItemPosition!=1&&(output.isBlank()||output.contains(Regex("[\\r\\n\\t]")))){target.error="نگارش را وارد کن";return@setOnClickListener}
            rows.put(if(index<0)rows.length() else index,JSONObject().put("keys",input).put("target",output).put("mode",mode.selectedItemPosition).put("on",enabled.isChecked))
            saveRows();refresh();window.dismiss()
        }
    }
    refresh={
        list.removeAllViews()
        if(rows.length()==0)list.addView(ui.label("آ  ·  Aa",26).apply{setTextColor(Tone.IRIS.ink)})
        for(i in 0 until rows.length()){
            val row=rows.getJSONObject(i)
            val title=row.getString("keys")+" • "+(if(row.getBoolean("on"))modes[row.getInt("mode")] else "غیرفعال")+" "+row.getString("target")
            if(title.contains(search.text.toString(),true))list.addView(ui.key(title){edit(i)},-1,-2)
        }
    }
    search.addTextChangedListener(object:TextWatcher{
        override fun afterTextChanged(s:Editable?){refresh()}
        override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
        override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){}
    })
    refresh()
    val body=ui.row(true)
    body.addView(search,-1,-2)
    body.addView(ScrollView(a).apply{addView(list)},LinearLayout.LayoutParams(-1,-2,1f))
    body.addView(ui.addButton{edit(-1)},LinearLayout.LayoutParams(-2,-2).apply{gravity=android.view.Gravity.CENTER_HORIZONTAL})
    AlertDialog.Builder(a).heading("واژه‌نامه و استثناها").setView(body).setPositiveButton("بستن",null).setNeutralButton("بازنشانی"){_,_->
        AlertDialog.Builder(a).setMessage("همهٔ قانون‌های شخصی حذف شوند؟").setPositiveButton("حذف"){_,_->a.prefs.edit().remove("customWriting").apply()}.setNegativeButton("انصراف",null).show().polish()
    }.show().polish()
    if(seed.isNotBlank())edit(-1)
}

fun writingDemo(a:Activity,numbers:Boolean=false,measure:Boolean=false){
    val ui=Ui(a)
    val body=ui.row(true)
    val input=EditText(a).apply{setText(if(measure)"در تاریخ دوازدهم مرداد هزار و چهارصد و پنج ساعت هشت و نیم صبح، ضخامت پنجاه سانتی‌متر و مقاومت بتن بیست و پنج مگاپاسکال بود." else if(numbers)"مبلغ سه میلیون و پانصد هزار تومان و پیشرفت هفتاد و دو ممیز پنج درصد" else "من میخوام گزارش های پروژه های دانشگاه رو بررسی کنم ولی هنوز فایل ها رو دریافت نکرده ام.");maxLines=5}
    val output=ui.label("").apply{background=ui.round(ui.panel);visibility=android.view.View.GONE}
    val visible=CheckBox(a).apply{text="نمایش نیم‌فاصله با علامت ◇"}
    var result=""
    var original=""
    fun display(){
        val view=SpannableString(if(visible.isChecked)result.replace('‌','◇') else result)
        var changes=0
        val source=original.split(Regex("\\s+"))
        var i=0
        Regex("\\S+").findAll(result).forEach{m->
            if(m.value!=source.getOrNull(i)){
                changes++
                view.setSpan(BackgroundColorSpan(ui.tint),m.range.first,m.range.last+1,0)
                i+=m.value.count{it=='‌'}+1
            }else i++
        }
        output.visibility=android.view.View.VISIBLE
        output.text=SpannableStringBuilder(view).append("\n$changes واژهٔ تغییرکرده")
    }
    visible.setOnCheckedChangeListener{_,_->display()}
    body.addView(input,-1,-2)
    body.addView(ui.key("بررسی متن"){
        val raw=input.text.toString()
        Thread{
            val corrected=Writing(a).apply(raw,true)
            a.runOnUiThread{original=raw;result=corrected;display()}
        }.start()
    },-1,a.dp(48))
    body.addView(visible)
    body.addView(output,-1,-2)
    body.addView(ui.icon(R.drawable.ic_copy,"کپی نتیجه"){a.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("متن",result))},-1,a.dp(48))
    body.addView(ui.key("افزودن انتخاب به استثناها"){dictionary(a,input.text.toString().substring(minOf(input.selectionStart,input.selectionEnd).coerceAtLeast(0),maxOf(input.selectionStart,input.selectionEnd).coerceAtLeast(0)))},-1,a.dp(48))
    AlertDialog.Builder(a).heading(if(measure)"آزمایش تاریخ، ساعت و واحدها" else if(numbers)"آزمایش تبدیل اعداد" else "آزمایش نگارش فارسی").setView(ScrollView(a).apply{addView(body)}).setPositiveButton("بستن",null).show().polish()
}
