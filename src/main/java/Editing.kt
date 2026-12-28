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
