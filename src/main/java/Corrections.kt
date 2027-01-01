package io.tiny.voice

internal data class Spelling(val language:Int,val source:String,val target:String){
    fun valid():Boolean{
        fun word(s:String)=s.length in 1..64 && s.matches(Regex("""[\p{L}][\p{L}\p{M}]*(?:[ ‌][\p{L}][\p{L}\p{M}]*)?"""))
        val numbers=setOf("صفر","یک","دو","سه","چهار","پنج","شش","هفت","هشت","نه","ده","صد","هزار","میلیون","میلیارد",
            "zero","one","two","three","four","five","six","seven","eight","nine","ten")
        if(source.lowercase() in numbers || target.lowercase() in numbers)return false
        if(language !in 0..1 || source==target || !word(source) || !word(target))return false
        // A space inside a single compound is evidence only when the spelling joins its parts.
        if(' ' in source || ' ' in target){
            fun joined(value:String)=value.replace(" ","").replace("‌","")
            return joined(source)==joined(target)
        }
        return true
    }
}
internal enum class Decision { WAIT, MUTE, RULE }
internal data class Evidence(val pair:Spelling,val count:Int=0,val decision:Decision=Decision.WAIT,val later:Int=0){
    val ready get()=decision==Decision.WAIT && count>=3 && later==0
}
internal class Corrections(val entries:MutableList<Evidence> = mutableListOf()){
    private val seen=mutableSetOf<Spelling>()
    private var round=-1L
    fun record(pair:Spelling,id:Long):Boolean{
        if(!pair.valid() || id<round)return false
        if(id!=round){round=id;seen.clear()}
        if(!seen.add(pair))return false
        val old=entries.find{it.pair==pair}?:Evidence(pair)
        if(old.decision!=Decision.WAIT)return false
        entries.remove(old)
        entries.add(old.copy(count=old.count+1,later=(old.later-1).coerceAtLeast(0)))
        if(entries.count{it.decision==Decision.WAIT}>200)entries.removeAt(entries.indexOfFirst{it.decision==Decision.WAIT})
        return true
    }
    fun undo(pair:Spelling,id:Long){
        if(id!=round || !seen.remove(pair))return
        val i=entries.indexOfFirst{it.pair==pair}
        if(i<0)return
        val row=entries[i]
        if(row.count<=1 && row.decision==Decision.WAIT)entries.removeAt(i)
        else entries[i]=row.copy(count=(row.count-1).coerceAtLeast(0),later=if(row.later in 1..2)row.later+1 else row.later)
    }
    fun decide(p:Spelling,d:Decision){
        val i=entries.indexOfFirst{it.pair==p}
        if(i>=0)entries[i]=entries[i].copy(decision=d,later=if(d==Decision.WAIT)3 else 0)
    }
    fun options(p:Spelling)=entries.filter{it.pair.language==p.language && it.pair.source==p.source && it.decision==Decision.WAIT && it.later==0}.sortedByDescending{it.count}
    private fun containsWord(text:String,key:String)=(" $text ").contains(" $key ")
    fun conflict(p:Spelling,editing:Spelling?=null):String?{
        if(!p.valid())return "دو املای متفاوت و تک‌واژه‌ای وارد کن"
        for(row in entries){
            val q=row.pair
            if(q==editing || q.language!=p.language || row.decision!=Decision.RULE)continue
            if(q==p)return "این قاعده ذخیره شده است"
            if(q.source==p.source)return "برای این واژه قاعده‌ای هست؛ آن را در تنظیمات ویرایش کن"
            if(containsWord(q.target,p.source) || containsWord(p.target,q.source))return "این تغییر زنجیره یا چرخه ایجاد می‌کند"
        }
        return null
    }
    fun applyTo(text:String,language:Int):String{
        val rules=entries.filter{it.decision==Decision.RULE && it.pair.language==language}
            .sortedByDescending{it.pair.source.length}.associate{it.pair.source to it.pair.target}
        if(rules.isEmpty())return text
        val pattern=Regex("""(?:[a-zA-Z][\w+.-]*://|www\.|[@#]|[\p{L}\p{M}\p{N}_.‌+-]+@|[\p{L}\d-]+\.[a-zA-Z]{2,}\b)\S*|(?<![\p{L}\p{M}\p{N}_‌@#/.\-])(?:"""+
            rules.keys.joinToString("|"){Regex.escape(it)}+""")(?![\p{L}\p{M}\p{N}_‌@/\-])""")
        return pattern.replace(text){rules[it.value]?:it.value}
    }
}
