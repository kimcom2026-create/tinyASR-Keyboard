package io.tiny.voice

import android.text.*
import android.view.*
import android.view.inputmethod.*
import android.widget.*

internal fun searchKey(value:String)=buildString{
    for(ch in value.lowercase())when(ch){
        'ـ'->Unit
        'ي','ى'->append('ی')
        'ك'->append('ک')
        'آ','أ','إ'->append('ا')
        else->if(ch.isLetterOrDigit())append(ch)
    }
}

// Build the index once. Filtering only changes visibility, so the input keeps focus.
internal fun Screen.search(hintText:String,deep:List<SearchHit> = emptyList(),build:()->Unit){
    val c=host
    val clear=link("×"){}.apply{
        contentDescription="پاک کردن جست‌وجو"
        textSize=20f
        visibility=View.GONE
        background=null
    }
    val field=EditText(c).apply{
        hint=hintText
        textSize=15f
        background=null
        gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL
        textDirection=View.TEXT_DIRECTION_FIRST_STRONG_RTL
        setTextColor(ui.ink)
        setHintTextColor(ui.muted)
        setSingleLine()
        imeOptions=EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        isSaveEnabled=false
        importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
        setOnEditorActionListener{_,id,_->
            if(id!=EditorInfo.IME_ACTION_SEARCH)false else{
                c.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken,0)
                true
            }
        }
    }
    clear.setOnClickListener{field.text.clear()}
    content.isFocusableInTouchMode=true
    content.requestFocus()
    val searchBox=ui.row().apply{
        background=ui.round(ui.bg,16).apply{setStroke(c.dp(1),0xffc1cee0.toInt())}
        setPadding(c.dp(5),0,c.dp(13),0)
        addView(icon(R.drawable.ic_right,"بستن جست‌وجو"){closeSearch?.invoke()}.apply{background=null},c.dp(48),c.dp(48))
        addView(field,LinearLayout.LayoutParams(0,-2,1f).apply{marginStart=c.dp(8)})
        addView(clear)
    }
    val normal=(0 until bar.childCount).map{bar.getChildAt(it)}.toMutableList()
    var expanded=false
    fun swap(open:Boolean){
        android.transition.TransitionManager.beginDelayedTransition(bar,android.transition.AutoTransition().apply{
            setOrdering(android.transition.TransitionSet.ORDERING_TOGETHER)
            setDuration(190L)
        })
        expanded=open
        normal.forEach{it.visibility=if(open)View.GONE else View.VISIBLE}
        searchBox.visibility=if(open)View.VISIBLE else View.GONE
        searchBox.animate().cancel()
        if(open){
            searchBox.pivotX=0f
            searchBox.scaleX=0.78f
            searchBox.animate().scaleX(1f).setDuration(190).start()
        }
        if(open)field.post{
            if(expanded && field.requestFocus())c.getSystemService(InputMethodManager::class.java).showSoftInput(field,InputMethodManager.SHOW_IMPLICIT)
        } else{
            field.text.clear()
            c.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken,0)
            content.requestFocus()
        }
    }
    val trigger=icon(R.drawable.find_small,"جست‌وجو"){swap(true)}.apply{background=null}
    bar.addView(trigger,c.dp(48),c.dp(48))
    bar.addView(searchBox.apply{visibility=View.GONE},LinearLayout.LayoutParams(0,-2,1f))
    normal.add(trigger)
    closeSearch={
        if(!expanded)false else{
            swap(false)
            true
        }
    }
    val empty=text("نتیجه‌ای پیدا نشد",15,ui.muted).apply{
        gravity=Gravity.CENTER
        visibility=View.GONE
    }
    add(empty,18)
    val start=content.childCount
    build()
    val entries=(start until content.childCount).map{content.getChildAt(it)}
    val index=entries.associateWith{searchKey((it.tag as? String).orEmpty())}
    val codes=entries.associateWith{v->(v.tag as? String).orEmpty().split(' ').filter{it.length==2 && it.all{ch->ch in 'a'..'z'}}}
    val hits=ui.row(true)
    if(deep.isNotEmpty())add(hits,4)
    field.addTextChangedListener(object:TextWatcher{
        override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
        override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){}
        override fun afterTextChanged(s:Editable?){
            val q=searchKey(s.toString())
            clear.visibility=if(s.isNullOrEmpty())View.GONE else View.VISIBLE
            val exact=q.length==2 && codes.values.any{q in it}
            var found=false
            var group=false
            for(view in entries.asReversed()){
                val show=when{
                    q.isEmpty()->true
                    view is TextView->group.also{group=false}
                    else->(if(exact)q in codes.getValue(view) else index.getValue(view).contains(q)).also{if(it){group=true;found=true}}
                }
                view.visibility=if(show)View.VISIBLE else View.GONE
            }
            hits.removeAllViews()
            if(q.isNotEmpty())for(hit in deep){
                if(!hit.key.contains(q))continue
                found=true
                hits.addView(ui.key(hit.title+"  ·  "+hit.page,hit.open).apply{
                    layoutDirection=View.LAYOUT_DIRECTION_RTL
                    gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL
                    background=ui.round(ui.bg,14)
                    minHeight=c.dp(50)
                    setPadding(c.dp(14),c.dp(6),c.dp(14),c.dp(6))
                },LinearLayout.LayoutParams(-1,-2).apply{topMargin=c.dp(6)})
            }
            empty.visibility=if(q.isNotEmpty()&&!found)View.VISIBLE else View.GONE
            scroll.scrollTo(0,0)
        }
    })
}

internal class SearchHit(val page:String,val title:String,aliases:String,val open:()->Unit){
    val key=searchKey("$title $aliases")
}
