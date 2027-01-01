package io.tiny.voice

import android.view.inputmethod.*

internal fun InputConnection.commandState():FieldState?=runCatching{
    val e=getExtractedText(ExtractedTextRequest().apply{hintMaxChars=32768;hintMaxLines=1000},0)?:return null
    val text=e.text?.toString()?:return null
    if(e.startOffset<0 || e.partialStartOffset>=0 || e.selectionStart !in 0..text.length || e.selectionEnd !in 0..text.length)return null
    val lo=minOf(e.selectionStart,e.selectionEnd)
    val hi=maxOf(e.selectionStart,e.selectionEnd)
    val before=getTextBeforeCursor(lo+1,0)?.toString()?:return null
    val after=getTextAfterCursor(text.length-hi+1,0)?.toString()?:return null
    if(!before.endsWith(text.take(lo)) || !after.startsWith(text.drop(hi)))return null
    if(e.startOffset==0 && before.length!=lo)return null
    if(lo!=hi && getSelectedText(0)?.toString()!=text.substring(lo,hi))return null
    FieldState(text,e.startOffset,e.startOffset+e.selectionStart,e.startOffset+e.selectionEnd,
        e.startOffset!=0 || after.length>text.length-hi || text.length>=32768)
}.getOrNull()

internal data class CommandUndo(val connection:InputConnection,val after:FieldState,val before:FieldState,val start:Int,val end:Int){
    fun restore():Boolean{
        val value=before.text.substring(start,before.text.length-(after.text.length-end))
        return connection.applyOnce(after,start,end,value,before)
    }
}

// One checked replacement, including for editors returning false after a successful mutation.
internal fun InputConnection.applyOnce(old:FieldState,start:Int,end:Int,value:String,expected:FieldState):Boolean{
    if(!old.validFor(commandState()))return false
    beginBatchEdit()
    try{
        if(!finishComposingText() || !old.validFor(commandState()))return false
        val target=old.copy(a=old.offset+start,b=old.offset+end)
        if(old!=target){
            setSelection(target.a,target.b)
            if(!target.validFor(commandState())){
                if(old.text==commandState()?.text)setSelection(old.a,old.b)
                return false
            }
        }
        commitText(value,1)
        val actual=commandState()?:return false
        if(actual.text!=expected.text || actual.offset!=expected.offset){
            if(actual==target)setSelection(old.a,old.b)
            return false
        }
        if(actual!=expected)setSelection(expected.a,expected.b)
        return expected.validFor(commandState())
    }finally{endBatchEdit()}
}
