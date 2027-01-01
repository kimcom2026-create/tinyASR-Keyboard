package io.tiny.voice

import java.io.File
import java.io.FileOutputStream
import org.json.*

internal fun File.atomic(text:String){
    parentFile?.mkdirs()
    val tmp=File(parentFile,".$name.tmp")
    FileOutputStream(tmp).use{it.write(text.toByteArray());it.fd.sync()}
    check(tmp.renameTo(this)){"ذخیره انجام نشد"}
}
internal fun File.obj()=if(isFile)JSONObject(readText()) else JSONObject()
internal fun File.array()=if(isFile)JSONArray(readText()) else JSONArray()
internal data class Piece(val start:Long,val end:Long,val words:List<WordTime>,val gap:Boolean=false)
internal class Timeline(val dir:File){
    fun file(start:Long)=File(dir,"$start.part.json")
    fun commit(piece:Piece){
        require(piece.end>piece.start)
        file(piece.start).atomic(JSONObject().put("end",piece.end).put("gap",piece.gap)
            .put("words",piece.words.asWords()).toString())
    }
    fun starts()=dir.listFiles().orEmpty().filter{it.name.endsWith(".part.json")}
        .mapNotNull{it.name.substringBefore('.').toLongOrNull()}.sorted()
    fun read(start:Long):Piece?=runCatching{
        val value=file(start).obj()
        Piece(start,value.getLong("end"),value.getJSONArray("words").words(),value.optBoolean("gap"))
    }.getOrNull()
    fun next(start:Long):Long{
        var cursor=start
        while(true){
            val piece=read(cursor)?:break
            if(piece.end<=cursor)break
            cursor=piece.end
        }
        return cursor
    }
    fun all():List<WordTime>{
        val words=mutableListOf<WordTime>()
        for(start in starts()){
            val piece=read(start)?:continue
            val previous=words.takeLast(12)
            for(word in piece.words){
                val duplicate=previous.any{old->
                    old.text==word.text && minOf(old.end,word.end)-maxOf(old.start,word.start)>
                        minOf(old.end-old.start,word.end-word.start)/2
                }
                if(!duplicate)words+=word
            }
        }
        return words
    }
}
internal fun groupWords(words:List<WordTime>):JSONArray{
    val out=JSONArray()
    var i=0
    while(i<words.size){
        val first=i++
        while(i<words.size){
            val prev=words[i-1]
            val next=words[i]
            if(!next.join && (next.start-prev.end>=620 || next.start-words[first].start>=14000 ||
                prev.text.lastOrNull() in listOf('.','؟','?','!','。')))break
            i++
        }
        out.put(JSONObject().put("start",words[first].start).put("end",words[i-1].end)
            .put("words",words.subList(first,i).asWords()))
    }
    return out
}
