package io.tiny.voice

import android.graphics.pdf.PdfDocument
import android.text.*
import org.json.*
import java.io.File
import java.util.Locale
import java.util.zip.*

internal data class SpeechLine(val start:Long,val end:Long,val text:String){
    val interval:String get()=stamp(start,true)+" – "+stamp(end,true)
}
internal fun meetingTime(ms:Long)=String.format(Locale.US,"%02d:%02d:%02d",ms/3600000,ms/60000%60,ms/1000%60)
private fun stamp(ms:Long,vtt:Boolean)=meetingTime(ms)+(if(vtt)"." else ",")+String.format(Locale.US,"%03d",ms%1000)
internal object MeetingOutput{
    fun write(file:File,rows:List<SpeechLine>,timed:Boolean,rtl:Boolean){
        when(file.extension){
            "pdf"->pdf(file,rows,timed,rtl)
            "docx"->word(file,rows,timed,rtl)
            "json"->{
                val data=JSONArray()
                rows.forEach{r->data.put(JSONObject().put("startMs",r.start).put("endMs",r.end).put("text",r.text))}
                file.writeText(JSONObject().put("turns",data).toString())
            }
            "srt","vtt"->file.bufferedWriter().use{out->
                val vtt=file.extension=="vtt"
                if(vtt)out.write("WEBVTT\n\n")
                rows.forEachIndexed{i,r->
                    out.write("${i+1}\n${stamp(r.start,vtt)} --> ${stamp(r.end,vtt)}\n")
                    val line=r.text.replace(Regex("\\s+")," ").trim()
                    var pos=0
                    while(pos<line.length){
                        var end=minOf(pos+42,line.length)
                        if(end<line.length){
                            val space=line.lastIndexOf(' ',end)
                            if(space>pos)end=space
                            if(line[end-1].isHighSurrogate())end--
                        }
                        out.write(line.substring(pos,end)+"\n")
                        pos=end
                        while(pos<line.length && line[pos]==' ')pos++
                    }
                    out.write("\n")
                }
            }
            else->file.bufferedWriter().use{out->
                rows.forEach{row->
                    if(timed)out.write(row.interval+"\n")
                    out.write(row.text+"\n\n")
                }
            }
        }
    }
    private fun word(file:File,rows:List<SpeechLine>,timed:Boolean,rtl:Boolean){
        ZipOutputStream(file.outputStream().buffered()).use{zip->
            fun entry(path:String,xml:String){
                zip.putNextEntry(ZipEntry(path))
                zip.write(xml.toByteArray())
            }
            entry("[Content_Types].xml","""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""")
            entry("_rels/.rels","""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
            zip.putNextEntry(ZipEntry("word/document.xml"))
            val out=zip.bufferedWriter()
            out.write("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>""")
            val direction=if(rtl)"<w:bidi/>" else ""
            for(r in rows){
                if(timed){
                    val align=if(rtl)"right" else "left"
                    out.write("""<w:p><w:pPr><w:keepNext/><w:spacing w:after="40"/><w:jc w:val="$align"/></w:pPr><w:r><w:rPr><w:color w:val="006953"/><w:sz w:val="20"/></w:rPr><w:t>${r.interval}</w:t></w:r></w:p>""")
                }
                val text=android.text.TextUtils.htmlEncode(r.text)
                out.write("""<w:p><w:pPr>$direction<w:spacing w:after="180"/></w:pPr><w:r><w:rPr><w:rFonts w:cs="B Nazanin"/><w:sz w:val="28"/><w:szCs w:val="28"/></w:rPr><w:t>$text</w:t></w:r></w:p>""")
            }
            out.write("</w:body></w:document>")
            out.flush()
        }
    }
    private fun pdf(file:File,rows:List<SpeechLine>,timed:Boolean,rtl:Boolean){
        val doc=PdfDocument()
        try{
            val paint=TextPaint(1).apply{textSize=14f}
            val timePaint=TextPaint(1).apply{
                textSize=11f
                color=0xff006953.toInt()
                textAlign=if(rtl)android.graphics.Paint.Align.RIGHT else android.graphics.Paint.Align.LEFT
            }
            var number=0
            fun page()=doc.startPage(PdfDocument.PageInfo.Builder(595,842,++number).create())
            var current=page()
            var y=44
            try{
                rows.forEach{row->
                    val line=row.text
                    val layout=StaticLayout.Builder.obtain(line,0,line.length,paint,505)
                        .setTextDirection(if(rtl)TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR).build()
                    if(timed){
                        if(y+20+layout.getLineBottom(0)>798){
                            doc.finishPage(current)
                            current=page()
                            y=44
                        }
                        current.canvas.drawText(row.interval,if(rtl)550f else 45f,y+12f,timePaint)
                        y+=20
                    }
                    for(i in 0 until layout.lineCount){
                        val h=layout.getLineBottom(i)-layout.getLineTop(i)
                        if(y+h>798){doc.finishPage(current);current=page();y=44}
                        current.canvas.apply{
                            save()
                            clipRect(45,y,550,y+h)
                            translate(45f,(y-layout.getLineTop(i)).toFloat())
                            layout.draw(this)
                            restore()
                        }
                        y+=h
                    }
                    y+=12
                }
            }finally{doc.finishPage(current)}
            file.outputStream().use{doc.writeTo(it)}
        }finally{doc.close()}
    }
}
