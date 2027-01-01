package io.tiny.voice

// Keep blank lines and line boundaries, even in text with mixed CRLF and LF.
internal fun paragraphOutput(text:String,mode:Int,translate:(String)->String?):String{
    if(mode==0 || text.isBlank())return text
    return Regex("""[^\r\n]+""").replace(text){match->
        val source=match.value
        if(source.isBlank())return@replace source
        val result=translate(source)?.trim()
        check(!result.isNullOrEmpty()){"بستهٔ ترجمه را در تنظیمات دریافت کنید"}
        if(mode==2 && result!=source.trim())source+"\n"+result else result
    }
}
