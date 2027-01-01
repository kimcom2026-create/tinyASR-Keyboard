package io.tiny.voice

internal sealed interface SpokenAction {
    object Dictate:SpokenAction
    object Unknown:SpokenAction
    object Line:SpokenAction
    object Paragraph:SpokenAction
    object Delete:SpokenAction
    data class Literal(val text:String):SpokenAction
    data class Replace(val alternatives:List<Pair<String,String>>):SpokenAction
}

// Android selection offsets and Kotlin string indices both count UTF-16 units.
private class Folded(val original:String){
    val starts=ArrayList<Int>()
    val ends=ArrayList<Int>()
    val text=buildString{
        original.forEachIndexed{i,c->
            when{
                c.category in setOf(CharCategory.NON_SPACING_MARK,CharCategory.COMBINING_SPACING_MARK,CharCategory.ENCLOSING_MARK)->{
                    if(ends.isNotEmpty())ends[ends.lastIndex]=i+1
                }
                c.isWhitespace() || c=='\u200c'->{
                    if(lastOrNull()==' ')ends[ends.lastIndex]=i+1
                    else if(isNotEmpty()){append(' ');starts.add(i);ends.add(i+1)}
                }
                else->{
                    append(when(c){'ي','ى'->'ی';'ك'->'ک';else->c})
                    starts.add(i)
                    ends.add(i+1)
                }
            }
        }
        if(lastOrNull()==' ')deleteCharAt(lastIndex)
    }
    fun slice(a:Int,b:Int)=if(a>=b)"" else original.substring(starts[a],ends[b-1]).trim()
}

internal fun parseSpeech(raw:String):SpokenAction{
    val map=Folded(raw)
    val s=map.text.trimEnd(' ','.','!','?','؟','،',',','؛','…',':','。')
    if(s.startsWith("متن فرمان ") || s=="متن فرمان")return SpokenAction.Literal(raw.substring(map.starts[4]).trimEnd())
    if(s=="فرمان")return SpokenAction.Unknown
    if(!s.startsWith("فرمان "))return SpokenAction.Dictate
    val cmd=s.drop(6)
    return when(cmd){
        "خط بعد","خط بعدی","خط جدید","سطر بعد","سطر بعدی","سطر جدید"->SpokenAction.Line
        "پاراگراف جدید","پاراگراف بعد","پاراگراف بعدی","یک خط خالی"->SpokenAction.Paragraph
        "حذف جمله آخر"->SpokenAction.Delete
        else->{
            val suffix=Regex(" تغییر ?بده$").find(cmd)?:return SpokenAction.Unknown
            val args=cmd.take(suffix.range.first)
            val choices=Regex(" (?:را|رو) به(?= |$)").findAll(args).map{m->
                map.slice(6,6+m.range.first) to map.slice(6+m.range.last+2,6+args.length)
            }.filter{it.first.isNotBlank()}.toList()
            if(choices.isEmpty())SpokenAction.Unknown else SpokenAction.Replace(choices)
        }
    }
}

internal data class FieldState(val text:String,val offset:Int,val a:Int,val b:Int,val partial:Boolean){
    val left get()=minOf(a,b)-offset
    val right get()=maxOf(a,b)-offset
    fun validFor(current:FieldState?)=this==current
    fun matches(source:String):List<IntRange>{
        val map=Folded(text.substring(left.takeIf{a!=b}?:0,if(a!=b)right else text.length))
        val needle=Folded(source).text
        if(needle.isEmpty())return emptyList()
        val base=if(a!=b)left else 0
        val ranges=mutableListOf<IntRange>()
        var pos=0
        while(true){
            val i=map.text.indexOf(needle,pos)
            if(i<0)break
            val end=i+needle.length
            val startIndex=base+map.starts[i]
            val endIndex=base+map.ends[end-1]
            val before=if(startIndex>0)Character.codePointBefore(text,startIndex) else -1
            val after=if(endIndex<text.length)Character.codePointAt(text,endIndex) else -1
            if(!Character.isLetterOrDigit(before) && !Character.isLetterOrDigit(after) &&
                text.getOrNull(startIndex-1)!='_' && text.getOrNull(endIndex)!='_'){
                ranges.add(startIndex until endIndex)
            }
            pos=i+1
        }
        return ranges
    }
    fun paragraph():String{
        val n=text.take(left).takeLastWhile{it=='\n'}.length+text.drop(right).takeWhile{it=='\n'}.length
        return "\n".repeat((2-n).coerceAtLeast(0))
    }
    fun sentence():IntRange?{
        if(a!=b)return left until right
        val boundaries=mutableListOf<Int>()
        var i=0
        while(i<text.length){
            val c=text[i]
            if(c=='.' && text.getOrNull(i-1)?.isDigit()==true && text.getOrNull(i+1)?.isDigit()==true){i++;continue}
            if(c in ".؟?!…\n"){
                while(i<text.length && text[i] in ".؟?!…»”’\"')]}")i++
                if(c=='\n')i++
                boundaries.add(i)
            }else i++
        }
        val end=text.take(left).trimEnd().length
        if(end==0)return null
        if(left==text.length && partial)return null
        if(end !in boundaries && (left<text.length && text.drop(left).trimStart().firstOrNull()!='\n' && !text.substring(end,left).contains('\n')))return null
        if(boundaries.any{it>left && it<=end+1 && text.getOrNull(left)!='\n'})return null
        val start=boundaries.lastOrNull{it<end}?:if(offset==0)0 else return null
        val first=(start until end).firstOrNull{!text[it].isWhitespace()}?:return null
        return first until end
    }
}
