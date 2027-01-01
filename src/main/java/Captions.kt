package io.tiny.voice

import java.util.Locale
import kotlin.math.*
import org.json.*

internal data class WordTime(val start:Long,val end:Long,val text:String,val join:Boolean=false){
    fun json()=JSONArray().put(start).put(end).put(join).put(text)
    companion object{
        fun read(a:JSONArray)=WordTime(a.getLong(0),a.getLong(1),a.getString(3),a.getBoolean(2))
    }
}
internal data class Caption(val start:Long,val end:Long,val text:String,val warning:String="",val manual:Boolean=false){
    fun json()=JSONArray().put(start).put(end).put(text).put(warning).put(manual)
    companion object{
        fun read(a:JSONArray)=Caption(a.getLong(0),a.getLong(1),a.getString(2),a.optString(3),a.optBoolean(4))
    }
}
internal fun String.charsCount()=codePointCount(0,length)
internal fun clockMs(ms:Long)=String.format(Locale.US,"%02d:%02d:%02d.%03d",ms/3600000,ms/60000%60,ms/1000%60,ms%1000)
internal fun parseMs(s:String):Long{
    val parts=s.trim().map{if(it.isDigit())it.digitToInt().digitToChar() else it}.joinToString("").replace(',','.').split(':')
    require(parts.size in 1..3)
    val seconds=parts.fold(0.0){v,n->v*60+n.toDouble()}
    require(seconds.isFinite() && seconds>=0)
    return (seconds*1000).roundToLong()
}

internal fun estimatedWords(start:Long,end:Long,text:String):List<WordTime>{
    val tokens=Regex("\\S+").findAll(text).map{it.value}.toList()
    val length=tokens.sumOf{it.charsCount()}.coerceAtLeast(1)
    var count=0L
    return tokens.map{
        val a=start+(end-start)*count/length
        count+=it.charsCount()
        WordTime(a,start+(end-start)*count/length,it)
    }
}
internal fun wordText(words:List<WordTime>)=buildString{
    words.forEach{if(isNotEmpty()&&!it.join)append(' ');append(it.text)}
}
internal fun JSONArray.words()=List(length()){WordTime.read(getJSONArray(it))}
internal fun List<WordTime>.asWords()=JSONArray().also{a->forEach{a.put(it.json())}}
internal fun List<Caption>.asCaptions()=JSONArray().also{a->forEach{a.put(it.json())}}
internal fun JSONArray.captions()=List(length()){Caption.read(getJSONArray(it))}

internal class CaptionLayout(private val goal:Int=26,private val fits:(String)->Boolean={true}){
    private val unit=Regex("کیلوگرم|کیلو|گرم|متر|درصد|تومان|ریال|دلار|یورو|میلیون|میلیارد|ساعت|دقیقه|ثانیه|سانتی‌متر|کیلومتر|kg|km|cm|m|mm|%|٪|USD",RegexOption.IGNORE_CASE)
    private val names=setOf("آقای","خانم","دکتر","مهندس","محمد","علی","سید","رضا","امیر","حسین","احمد","کیم","پارک","لی","جان","قای","Mr.","Dr.")
    private val before=setOf("و","به","تا","برای","از","در","با","که","یک","the","of","to","a","and")
    private fun boundary(a:WordTime,b:WordTime):Double{
        val l=a.text
        val r=b.text.trimEnd('.',',','،')
        if(b.start-a.end>=520)return -11.0
        if(l.lastOrNull() in listOf('.','!','؟','?','؛','。','！','？'))return -8.0
        if(l in names || l.any{it.isDigit()} && (unit.matches(r)||r.firstOrNull()?.isDigit()==true) ||
            l.firstOrNull()?.isUpperCase()==true && r.firstOrNull()?.isUpperCase()==true)return 70.0
        if(l in before)return 14.0
        if(b.start-a.end>=230||l.endsWith("،")||l.endsWith(','))return -5.0
        return 0.0
    }

    private fun tokens(input:List<WordTime>):List<WordTime>{
        val out=mutableListOf<WordTime>()
        for(w in input){
            val pieces=if(w.text.any{it.isWhitespace()})estimatedWords(w.start,w.end,w.text) else listOf(w)
            pieces.forEachIndexed{i,p->
                if(p.text.isBlank())return@forEachIndexed
                val last=out.lastOrNull()
                if(last!=null && (i==0 && w.join || last.text.endsWith('\u200c') || p.text.startsWith('\u200c'))){
                    out[out.lastIndex]=last.copy(end=p.end,text=last.text+p.text)
                }else out.add(p.copy(join=false))
            }
        }
        return out
    }
    fun split(input:List<WordTime>):List<Caption>{
        val words=tokens(input)
        val output=mutableListOf<Caption>()
        var first=0
        for(i in words.indices){
            if(i==words.lastIndex || words[i+1].start-words[i].end>=650){
                output+=phrase(words.subList(first,i+1))
                first=i+1
            }
        }
        return output
    }

    // Optimize over word boundaries, never over UTF-16 substrings. The second
    // line costs more than two readable cues, but less than flashing fragments.
    private fun phrase(w:List<WordTime>):List<Caption>{
        val n=w.size
        val best=DoubleArray(n+1){Double.POSITIVE_INFINITY}
        best[n]=0.0
        val next=IntArray(n)
        val result=arrayOfNulls<Caption>(n)
        val breaks=DoubleArray(n+1){if(it in 1 until n)boundary(w[it-1],w[it]) else 0.0}
        val lines=Array(n){i->
            val options=mutableListOf<String>()
            var line=""
            for(j in i until n){
                val candidate=if(j==i)w[j].text else "$line ${w[j].text}"
                val okay=candidate.charsCount()<=40 && fits(candidate)
                if(!okay && j>i)break
                options+=candidate
                line=candidate
                if(!okay)break
            }
            options
        }
        for(i in n-1 downTo 0){
            fun consider(a:String,j:Int,b:String="",k:Int=j){
                val size=a.charsCount()+b.charsCount()
                val duration=w[k-1].end-w[i].start
                if(k>i+1 && (duration>4500 || size>goal+8 || k-i>9))return
                val short=max(0.0,1.05-duration/1000.0)
                val fast=max(0.0,size/18.0-duration/1000.0)
                val long=a.charsCount()>40||!fits(a)
                val two=b.isNotEmpty()
                val cost=best[k]+10+breaks[k]+short*28+fast*6+
                    max(0,a.charsCount()-goal).toDouble().pow(2)*0.45+
                    (if(two) 13+breaks[j]+abs(a.charsCount()-b.charsCount())*0.25+
                        max(0,b.charsCount()-goal)*1.3 else 0.0)+
                    (if(size<8)5 else 0)
                if(cost>=best[i])return
                val warning=when{
                    long->"واژهٔ بلند"
                    duration<700 || fast>0.08->"فرصت خواندن کم است"
                    k<n && w[k].start<w[k-1].end->"هم‌پوشانی زمان"
                    else->""
                }
                best[i]=cost
                result[i]=Caption(w[i].start,w[k-1].end,if(two)"$a\n$b" else a,warning)
                next[i]=k
            }
            for((offset,a) in lines[i].withIndex()){
                val j=i+offset+1
                consider(a,j)
                if(j>=n || !fits(a) || a.charsCount()>40)continue
                for((extra,b) in lines[j].withIndex()){
                    val k=j+extra+1
                    if(b.charsCount()>40||!fits(b))break
                    if(w[k-1].end-w[i].start>5000)break
                    if(w[j-1].end-w[i].start>=1150 && w[k-1].end-w[j].start>=1150 &&
                        (a.charsCount()+b.charsCount())*1000 <= (w[k-1].end-w[i].start)*18)continue
                    consider(a,j,b,k)
                }
            }
        }
        val out=mutableListOf<Caption>()
        var i=0
        while(i<n){out+=checkNotNull(result[i]);i=next[i]}
        return out
    }
    fun reflow(c:Caption):List<Caption>{
        val lines=c.text.lines()
        if(lines.size<=2 && lines.all{it.charsCount()<=40 && fits(it)})return listOf(c)
        return split(estimatedWords(c.start,c.end,c.text)).map{it.copy(manual=c.manual,warning=it.warning.ifEmpty{"زمان تقریبی"})}
    }
}
internal fun issues(rows:List<Caption>,duration:Long):Map<Int,String>{
    val result=mutableMapOf<Int,String>()
    rows.forEachIndexed{i,r->
        val warning=when{
            r.start<0 || r.end<=r.start || duration>0 && r.end>duration->"زمان نامعتبر"
            i>0 && r.start<rows[i-1].end->"هم‌پوشانی زمان"
            r.text.isBlank()->"متن خالی"
            r.warning.isNotEmpty()->r.warning
            r.text.charsCount()*1000L>(r.end-r.start)*18->"گفتار سریع"
            i>0 && r.start-rows[i-1].end in 1..60->"فاصلهٔ کم"
            else->return@forEachIndexed
        }
        result[i]=warning
    }
    return result
}
internal fun subtitleText(rows:List<Caption>,vtt:Boolean,offset:Long=0)=buildString{
    if(vtt)append("WEBVTT\n\n")
    fun stamp(t:Long):String{
        require(t>=offset)
        return clockMs(t-offset).let{if(vtt)it else it.replace('.',',')}
    }
    rows.sortedBy{it.start}.forEachIndexed{i,c->
        require(c.end>c.start)
        appendLine(i+1)
        appendLine("${stamp(c.start)} --> ${stamp(c.end)}")
        appendLine(c.text.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;"))
        appendLine()
    }
}
