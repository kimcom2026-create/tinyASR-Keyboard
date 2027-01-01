package io.tiny.voice

import android.app.*
import android.content.*
import android.graphics.Color
import android.os.Bundle
import android.view.*
import android.widget.*
import org.json.*

internal val mathProfiles=listOf("عمومی","عمران و مقاومت مصالح","نقشه‌برداری","فیزیک","آمار")
internal val formulaSamples=linkedMapOf(
    "معادله درجه دو" to "x ^ 2 + 2 x = 8",
    "مربع مجموع" to "( a + b ) ^ 2 = a ^ 2 + 2 a b + b ^ 2",
    "ریشه‌های معادله" to "x = frac − b ± √ b ^ 2 − 4 a c endRoot den 2 a endFrac",
    "مساحت دایره" to "A = π r ^ 2",
    "حجم کره" to "V = frac 4 den 3 endFrac π r ^ 3",
    "اتحاد مثلثاتی" to "sin ^ 2 ( θ ) + cos ^ 2 ( θ ) = 1",
    "تنش محوری" to "σ = frac P den A endFrac",
    "کرنش طولی" to "ε = frac Δ L den L _ 0 endFrac",
    "تغییر طول محوری" to "Δ L = frac P L den A E endFrac",
    "ممان اینرسی مستطیل" to "I = frac b h ^ 3 den 12 endFrac",
    "بار بحرانی اویلر" to "P _ c r endScript = frac π ^ 2 E I den ( K L ) ^ 2 endFrac",
    "فاصله دو نقطه" to "D = √ ( X _ 2 − X _ 1 ) ^ 2 + ( Y _ 2 − Y _ 1 ) ^ 2 endRoot",
    "مدول الاستیسیته" to "E = 2.1 × 10 ^ 5 MPa",
    "انتگرال معین" to "∫ from 0 to 1 x ^ 2 dx = 1 / 3",
    "حد مثلثاتی" to "lim sin x / x when x → 0 approach = 1",
    "ماتریس" to "matrix 1 , 2 ; 3 , 4 endMatrix",
    "بردار" to "vec v = ( x , y )",
    "نیروی خالص" to "F = m × a",
    "فشار هیدرواستاتیک" to "P = ρ g h",
    "تنش خمشی" to "σ = frac M y den I endFrac",
    "رابطه مانینگ" to "V = frac 1 den n endFrac R ^ frac 2 den 3 endFrac S ^ frac 1 den 2 endFrac",
    "میانگین" to "μ = frac ∑ i from 1 to n x _ i den n endFrac"
)
internal fun Context.mathMap(key:String):Map<String,String>{
    val obj=runCatching{JSONObject(prefs.getString(key,null)?:"{}")}.getOrDefault(JSONObject())
    return obj.keys().asSequence().associateWith{obj.optString(it)}
}
internal fun Context.mathWords():Map<String,String>{
    val profile=when(choice("mathProfile")){
        1->mapOf("مدول الاستیسیته" to "E","ممان اینرسی" to "I","لنگر خمشی" to "M","بار بحرانی" to "P _ c r endScript","تنش" to "σ","کرنش" to "ε","نیروی برشی" to "V")
        2->mapOf("اختلاف ارتفاع" to "Δ H","فاصله افقی" to "D","آزیموت" to "α")
        3->mapOf("mass" to "m","acceleration" to "a","جرم" to "m","شتاب" to "a","سرعت" to "v","نیرو" to "F")
        4->mapOf("انحراف معیار" to "σ","میانگین" to "μ","واریانس" to "σ ^ 2")
        else->emptyMap()
    }
    return profile+mathMap("formulaWords")
}
internal fun Context.mathFile(formula:Formula,format:Int){
    val key=java.util.UUID.randomUUID().toString()
    FormulaFile.pending=key to {out->
        when(format){
            5->formulaDocx(out,FormulaFormats.output(formula,5),if(choice("mathNumber",1)==0)choice("mathSerial",1) else null)
            6->MathDrawing(formula,choice("mathDigits")).png(out)
            7->out.write(MathDrawing(formula,choice("mathDigits")).svg().toByteArray())
            else->out.write(FormulaFormats.output(formula,format,choice("mathDigits"),choice("mathProduct")).toByteArray())
        }
    }
    startActivity(Intent(this,FormulaFile::class.java).putExtra("key",key).putExtra("format",format)
        .addFlags(if(this is Activity)0 else Intent.FLAG_ACTIVITY_NEW_TASK))
}
class FormulaFile:Activity(){
    internal companion object{var pending:Pair<String,(java.io.OutputStream)->Unit>?=null}
    private fun current()=pending?.takeIf{it.first==intent.getStringExtra("key")}
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        if(current()==null){finish();return}
        if(state!=null)return
        val k=intent.getIntExtra("format",0)
        val type=when(k){5->"application/vnd.openxmlformats-officedocument.wordprocessingml.document";6->"image/png";7->"image/svg+xml";4->"application/mathml+xml";else->"text/plain"}
        val ext=listOf("txt","txt","tex","tex","mml","docx","png","svg")[k]
        runCatching{startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType(type).putExtra(Intent.EXTRA_TITLE,"formula.$ext"),41)}
            .onFailure{finish()}
    }
    override fun onActivityResult(request:Int,result:Int,data:Intent?){
        super.onActivityResult(request,result,data)
        val write=current()?.second?:return finish()
        pending=null
        val uri=data?.data
        if(result!=RESULT_OK || uri==null)return finish()
        Thread{
            val ok=runCatching{contentResolver.openOutputStream(uri)!!.buffered().use{write(it)}}.isSuccess
            runOnUiThread{
                if(ok && intent.getIntExtra("format",0)==5 && choice("mathNumber",1)==0)save("mathSerial",choice("mathSerial",1)+1)
                Toast.makeText(this,if(ok)"فایل ذخیره شد" else "ذخیره انجام نشد",Toast.LENGTH_SHORT).show()
                finish()
            }
        }.start()
    }
    override fun onDestroy(){if(isFinishing && current()!=null)pending=null;super.onDestroy()}
}

internal fun formulaSettings(screen:Screen)=with(screen){
    val activity=host
    val toggle=listOf("روشن","خاموش")
    option("حالت","mathMode",listOf("خاموش","تشخیص هوشمند","تخصصی"))
    option("دکمهٔ ƒx","mathKey",toggle)
    option("قالب پیش‌فرض","mathFormat",mathFormats)
    option("ارقام","mathDigits",listOf("لاتین","فارسی","عربی"))
    option("ضرب ضمنی","mathProduct",listOf("ضمنی","×","·","*"))
    option("پروفایل","mathProfile",mathProfiles)
    option("اندازهٔ نمایش","mathSize",listOf("متوسط","بزرگ","کوچک"))
    option("نمایش گفتار","mathRaw",toggle,1)
    option("پیش‌نمایش زنده","mathLive",toggle)
    option("فرمان ویرایش در ƒx","mathVoice",toggle)
    option("بازیابی آخرین فرمول روی دستگاه","mathRemember",toggle,1)
    option("شماره‌گذاری در سطر مستقل","mathNumber",toggle,1)
    item("پاک کردن آخرین فرمول"){activity.prefs.edit().remove("mathLast").apply()}
    fun manage(title:String,id:String){
        val rows=activity.mathMap(id).toMutableMap()
        fun store(){activity.prefs.edit().putString(id,JSONObject(rows as Map<*,*>).toString()).apply()}
        val items=rows.keys.toList()
        library(title,items){k->
            val old=items.getOrNull(k)
            val group=ui.row(true)
            val name=EditText(activity).apply{hint="عبارت صوتی یا نام";setText(old)}
            val value=EditText(activity).apply{hint="نماد، فرمول یا گفتار";setText(rows[old]);textDirection=View.TEXT_DIRECTION_LTR}
            group.addView(name,-1,-2);group.addView(value,-1,-2)
            val dialog=AlertDialog.Builder(activity).setView(group).setNegativeButton("لغو",null).setPositiveButton("ذخیره",null)
            if(old!=null)dialog.setNeutralButton("حذف"){_,_->rows.remove(old);store()}
            val shown=dialog.show().apply{polish()}
            shown.getButton(-1).setOnClickListener{
                val alias=MathSpeech.normalize(name.text.toString())
                val math=value.text.toString().trim()
                val parsed=runCatching{MathSpeech.parse(MathSpeech.tokens(math))}.getOrNull()
                when{
                    alias.isBlank() || alias.length>80 || alias!=old && alias in rows->name.error="نام خالی، بلند یا تکراری"
                    parsed?.complete!=true->value.error="فرمول معتبر وارد کن"
                    else->{if(old!=null)rows.remove(old);rows[alias]=math;store();shown.dismiss()}
                }
            }
        }
    }
    item("واژه‌نامه و میان‌برهای صوتی"){manage("تلفظ ← فرمول","formulaWords")}
    item("کتابخانهٔ شخصی"){manage("فرمول‌ها","formulaShelf")}
    item("نمادهای دلخواه"){manage("نمادها","formulaPins")}
    item("آزمایش گفتار متنی و خروجی‌ها"){formulaLab(activity)}
}
private fun formulaLab(a:Activity){
    val ui=Ui(a)
    val form=ui.row(true)
    val input=EditText(a).apply{hint="گفتار یا عبارت ریاضی";setText("ایکس به توان دو به علاوه دو ایکس مساوی هشت")}
    val preview=MathPreview(a).apply{ink=ui.ink;zoom=1.6f}
    val output=ui.label("",15).apply{background=ui.round(ui.panel);setTextIsSelectable(true);textDirection=View.TEXT_DIRECTION_LTR}
    var current:Formula?=null
    fun render(){
        current=runCatching{MathSpeech.parse(MathSpeech.tokens(input.text.toString(),a.mathWords()))}.getOrNull()
        val f=current
        preview.drawing=f?.let{MathDrawing(it)}
        preview.requestLayout();preview.invalidate()
        output.text=if(f?.complete==true)(0..4).joinToString("\n\n"){mathFormats[it]+"\n"+FormulaFormats.output(f,it)}
            else f?.issues?.joinToString(" • ")?:"عبارت نامعتبر است"
    }
    form.addView(input,-1,-2)
    form.addView(ui.key("تبدیل و پیش‌نمایش"){render()},-1,a.dp(48))
    form.addView(HorizontalScrollView(a).apply{addView(preview)},-1,a.dp(116))
    form.addView(ui.key("انتخاب نمونه"){
        AlertDialog.Builder(a).setNegativeButton("بازگشت",null).setItems(formulaSamples.keys.toTypedArray()){_,k->
            input.setText(formulaSamples.values.elementAt(k));render()
        }.show().polish()
    },-1,a.dp(46))
    form.addView(ui.icon(R.drawable.ic_export,"ذخیره با قالب انتخابی"){
        render()
        current?.takeIf{it.complete}?.let{a.mathFile(it,a.choice("mathFormat"))}
    },-1,a.dp(46))
    form.addView(output,-1,-2)
    render()
    AlertDialog.Builder(a).heading("آزمایش فرمول").setView(ScrollView(a).apply{addView(form)}).setPositiveButton("بستن",null).show().polish()
}
