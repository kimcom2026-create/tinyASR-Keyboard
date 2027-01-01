package io.tiny.voice

import android.icu.text.BreakIterator
import android.view.inputmethod.*
import java.util.Locale

// Never infer a range from the transcript alone. Require a collapsed cursor at
// both ends of this dictation, plus an exact check of the original prefix.
class DictationAnchor(private val ic:InputConnection){
    private fun cursor():Int?{
        val state=ic.getExtractedText(ExtractedTextRequest().apply{
            hintMaxChars=128;hintMaxLines=2
        },0)?:return null
        if(state.selectionStart!=state.selectionEnd||state.selectionStart<0)return null
        return state.startOffset+state.selectionStart
    }
    private val start=cursor()
    private val prefix=ic.getTextBeforeCursor(24,0)?.toString()
    fun verified(inserted:String):Boolean{
        if(start==null||prefix==null||inserted.isEmpty()||cursor()!=start+inserted.length)return false
        val expected=prefix+inserted
        return ic.getTextBeforeCursor(expected.length,0)?.toString()==expected
    }
    fun replace(inserted:String,value:String):Boolean{
        if(!verified(inserted)||start==null)return false
        ic.beginBatchEdit()
        try{
            if(!ic.finishComposingText()||!verified(inserted))return false
            if(android.os.Build.VERSION.SDK_INT>=34)ic.replaceText(start,start+inserted.length,value,1,null)
            else{
                val snapshot=ic.commandState()?:return false
                val lo=start-snapshot.offset
                val hi=lo+inserted.length
                if(lo<0 || hi>snapshot.text.length || snapshot.text.substring(lo,hi)!=inserted)return false
                val cursor=start+value.length
                val expected=snapshot.copy(text=snapshot.text.replaceRange(lo,hi,value),a=cursor,b=cursor)
                return ic.applyOnce(snapshot,lo,hi,value,expected)
            }
            return verified(value)
        }finally{ic.endBatchEdit()}
    }
    fun remove(inserted:String):Boolean{
        if(start==null||prefix==null||inserted.isEmpty())return false
        if(cursor()!=start+inserted.length)return false
        val expected=prefix+inserted
        if(ic.getTextBeforeCursor(expected.length,0)?.toString()!=expected)return false
        ic.beginBatchEdit()
        try{
            ic.finishComposingText()
            return ic.deleteSurroundingText(inserted.length,0)
        }finally{ic.endBatchEdit()}
    }
}
fun backspace(ic:InputConnection):Boolean{
    if(!ic.getSelectedText(0).isNullOrEmpty())return ic.commitText("",1)
    val before=ic.getTextBeforeCursor(128,0)?.toString()?:return false
    if(before.isEmpty())return false
    val iterator=BreakIterator.getCharacterInstance(Locale.ROOT)
    iterator.setText(before)
    val start=iterator.preceding(before.length)
    return start>=0 && ic.deleteSurroundingText(before.length-start,0)
}
