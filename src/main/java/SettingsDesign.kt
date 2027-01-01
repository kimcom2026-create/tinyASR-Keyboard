package io.tiny.voice

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.*
import android.widget.*

internal fun negativeState(name:String)=name in setOf("خاموش","غیرفعال","لغو","کنسل","انصراف","غیر فعال","بدون پردازش")
internal fun Ui.valueLabel(view:TextView){
    view.setTextColor(Color.BLACK)
    view.background=round(0xfff2f2f2.toInt(),10)
}

internal fun Ui.status(view:TextView,name:String){
    val bad=negativeState(name)
    val positive=name in listOf("روشن","فعال")
    view.setTextColor(if(bad)danger else if(positive)accent else Tone.OCEAN.ink)
    view.background=round(if(bad)Tone.STOP.fill else if(positive)tint else panel,10)
}

internal fun categoryIcon(title:String)=when(title){
    "مدل‌های گفتار"->R.drawable.settings_models
    "ترجمهٔ آفلاین"->R.drawable.ic_translate
    "میکروفون و فرمان‌ها"->R.drawable.ic_mic
    "فارسی و انگلیسی"->R.drawable.globe
    "سبک نوشتن"->R.drawable.settings_style
    "نگارش فارسی"->R.drawable.ic_pen
    "نشانه‌گذاری"->R.drawable.settings_quotes
    "اعداد و مبالغ"->R.drawable.settings_amount
    "تاریخ، ساعت و واحدها"->R.drawable.settings_date
    "فرمول‌نویسی"->R.drawable.settings_formula
    "یادگیری املا"->R.drawable.settings_spelling
    "بازیابی دیکته"->R.drawable.settings_restore
    "میکروفون شناور"->R.drawable.settings_floating
    "راهنمای دیکته"->R.drawable.settings_guide
    "کیبوردهای فعال"->R.drawable.keyboard
    "مجوز میکروفون"->R.drawable.settings_permission
    else->if(title.startsWith("tinyASR"))R.drawable.settings_license else R.drawable.tune
}

// Data rows (names, timestamps, samples) do not represent commands.
private fun actionSymbol(title:String):Int?=when(title){
    "ویرایش","ویرایش متن","اصلاح مشخصات"->R.drawable.ic_pen
    "تفکیک با سطر جدید","تقسیم پیش از کلمه…"->R.drawable.ic_cut
    "ادغام با بخش بعد","ادغام با بعدی"->R.drawable.ic_join
    "نوع و وضعیت"->R.drawable.tune
    "ارتباط با مصوبه"->R.drawable.settings_link
    "بالا"->R.drawable.settings_up
    "پایین"->R.drawable.settings_down
    "حذف صدای محلی"->R.drawable.sound_wave
    "حذف متن و زمان‌ها"->R.drawable.subtitles
    "حذف خلاصه"->R.drawable.ic_lines
    "پاک کردن فایل‌های موقت"->R.drawable.settings_clean
    "حذف پروژه","حذف","پاک کردن سابقهٔ پیشنهادها"->R.drawable.trash
    "بازنشانی «دیگر نپرس»"->R.drawable.ic_undo
    "کپی با زمان"->R.drawable.settings_copytime
    "کپی بدون زمان"->R.drawable.ic_copy
    "اشتراک‌گذاری متن"->R.drawable.ic_share
    "اشتراک‌گذاری با زمان"->R.drawable.settings_sharetime
    "درج در مقصد کیبورد"->R.drawable.keyboard
    "افزودن فایل"->R.drawable.ic_plus
    else->null
}

internal fun Ui.addButton(action:()->Unit)=key("＋  افزودن",action).apply{
    setTextColor(bg)
    background=round(accent,16)
    minHeight=c.dp(48)
    setPadding(c.dp(24),0,c.dp(24),0)
}

internal fun Screen.library(title:String,items:List<String>,pick:(Int)->Unit){
    val box=ui.row(true)
    val dialog=AlertDialog.Builder(host).heading(title).setNegativeButton("بازگشت",null).setView(ScrollView(host).apply{addView(box)}).create()
    fun select(i:Int){dialog.dismiss();pick(i)}
    if(items.isEmpty())box.addView(text(when(title){"نمادها"->"∑";"فرمول‌ها"->"ƒx";else->"≈"},30,Tone.IRIS.ink).apply{
        gravity=Gravity.CENTER
        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
    },-1,host.dp(64))
    box.addView(ui.addButton{select(items.size)})
    items.forEachIndexed{i,name->
        box.addView(ui.key(name){select(i)}.apply{
            gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL
            minHeight=host.dp(48)
            setPadding(host.dp(12),host.dp(6),host.dp(12),host.dp(6))
        },-1,-2)
    }
    dialog.show()
    dialog.polish()
}

// Keep the platform's message, button and list panels intact.
internal fun AlertDialog.stylePanels(u:Ui){
    val c=context
    val decor=window?.decorView?:return
    decor.findViewById<TextView>(android.R.id.message)?.apply{
        gravity=Gravity.RIGHT
        textAlignment=View.TEXT_ALIGNMENT_GRAVITY
        setLineSpacing(c.dp(3).toFloat(),1f)
    }
    listView?.apply{
        setPadding(c.dp(12),c.dp(4),c.dp(12),c.dp(8))
        setRecyclerListener{v->(v as? TextView)?.setCompoundDrawablesRelative(null,null,null,null)}
        setOnHierarchyChangeListener(object:ViewGroup.OnHierarchyChangeListener{
            override fun onChildViewRemoved(parent:View?,child:View?){}
            override fun onChildViewAdded(parent:View?,child:View?){
                val label=child as? TextView?:return
                val name=label.text.toString()
                label.gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL
                label.setTextColor(if(destructive(name)||negativeState(name))u.danger else u.ink)
                if(label !is CheckedTextView){
                    label.setCompoundDrawablesRelative(null,null,null,null)
                    val icon=c.getDrawable(actionSymbol(name)?:return)?.mutate()?:return
                    icon.setBounds(0,0,c.dp(20),c.dp(20))
                    icon.setTint(if(destructive(name))u.danger else Tone.OCEAN.ink)
                    label.compoundDrawablePadding=c.dp(10)
                    label.setCompoundDrawablesRelative(icon,null,null,null)
                }
            }
        })
    }
    val custom=decor.findViewById<ViewGroup>(android.R.id.custom)?:return
    custom.setPadding(c.dp(18),c.dp(10),c.dp(18),c.dp(10))
    val form=when(val first=custom.getChildAt(0)){
        is ScrollView->first.getChildAt(0)
        else->first
    } as? LinearLayout?:return
    if(form.orientation!=LinearLayout.VERTICAL)return
    for(i in 0 until form.childCount){
        val child=form.getChildAt(i)
        val lp=child.layoutParams as? LinearLayout.LayoutParams?:continue
        if(i>0)lp.topMargin=maxOf(lp.topMargin,c.dp(8))
        when(child){
            is EditText->{
                child.background=u.round(0xfff7f9fd.toInt(),12).apply{setStroke(c.dp(1),0xffbdcce0.toInt())}
                child.setPadding(c.dp(12),c.dp(10),c.dp(12),c.dp(10))
                child.setTextColor(u.ink)
                child.setHintTextColor(u.muted)
                if(child.textDirection!=View.TEXT_DIRECTION_LTR)child.gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL
            }
            is ImageButton->{
                lp.width=c.dp(48)
                lp.gravity=Gravity.CENTER_HORIZONTAL
                child.background=null
                child.setColorFilter(Tone.OCEAN.ink)
            }
            is TextView->if(child.isClickable && child !is CompoundButton){
                val name=child.text.toString()
                if(name in listOf("بررسی متن","مشاهده نتیجه","تبدیل و پیش‌نمایش")){
                    child.background=u.round(u.accent,13)
                    child.setTextColor(u.bg)
                }else if(name=="انتخاب نمونه" || name.startsWith("افزودن انتخاب")){
                    child.background=u.round(Color.TRANSPARENT,13).apply{setStroke(c.dp(1),0xffccc4f1.toInt())}
                    child.setTextColor(Tone.IRIS.ink)
                }
            }
        }
        child.layoutParams=lp
    }
}

internal fun AlertDialog.Builder.heading(name:CharSequence):AlertDialog.Builder{
    val c=context
    val u=Ui(c)
    return setCustomTitle(u.label(name.toString(),19).apply{
        layoutDirection=View.LAYOUT_DIRECTION_RTL
        gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL
        textAlignment=View.TEXT_ALIGNMENT_GRAVITY
        textDirection=View.TEXT_DIRECTION_FIRST_STRONG_RTL
        setTypeface(android.graphics.Typeface.DEFAULT_BOLD)
        setPadding(c.dp(20),c.dp(18),c.dp(20),c.dp(8))
        isAccessibilityHeading=true
        if("آزمایش" in name){
            val icon=c.getDrawable(R.drawable.ic_review)?.mutate()
            icon?.setTint(Tone.IRIS.ink)
            icon?.setBounds(0,0,c.dp(21),c.dp(21))
            compoundDrawablePadding=c.dp(8)
            setCompoundDrawablesRelative(icon,null,null,null)
        }
    })
}

// A fixed marker slot prevents the label from shifting when selection changes.
internal fun TextView.markChoice(active:Boolean){
    val c=context
    val u=Ui(c)
    val negative=negativeState(text.toString())
    val color=if(negative)u.danger else u.accent
    val disc=u.round(if(active)color else Color.TRANSPARENT,20).apply{
        if(!active)setStroke(c.dp(2),0xff8493a3.toInt())
    }
    val marker=if(active){
        val check=requireNotNull(c.getDrawable(R.drawable.ic_check)).mutate()
        check.setTint(Color.WHITE)
        android.graphics.drawable.LayerDrawable(arrayOf(disc,check)).apply{
            val d=c.dp(3)
            setLayerInset(1,d,d,d,d)
        }
    }else disc
    marker.setBounds(0,0,c.dp(23),c.dp(23))
    layoutDirection=View.LAYOUT_DIRECTION_RTL
    setCompoundDrawablesRelative(marker,null,null,null)
    compoundDrawablePadding=c.dp(12)
    isSelected=active
    setTextColor(if(active || negative)color else u.ink)
    typeface=if(active)android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
    background=if(active)u.round(if(negative)Tone.STOP.fill else u.tint,13).apply{
        setStroke(c.dp(1),color)
    }else u.round(Color.TRANSPARENT,13)
    gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL
    minHeight=c.dp(50)
    setPadding(c.dp(14),c.dp(8),c.dp(14),c.dp(8))
}
