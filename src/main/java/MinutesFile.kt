package io.tiny.voice

import org.json.*
import java.io.File
import java.util.zip.*

internal val metadata=linkedMapOf("title" to "عنوان","number" to "شمارهٔ جلسه","org" to "سازمان یا پروژه",
    "date" to "تاریخ","start" to "شروع","end" to "پایان","place" to "محل یا بستر","chair" to "رئیس","secretary" to "دبیر",
    "agenda" to "دستور جلسه","present" to "حاضران","absent" to "غایبان","invited" to "مدعوین","next" to "جلسهٔ بعد",
    "signatures" to "محل‌های امضا، هر عنوان در یک سطر","private" to "یادداشت داخلی")
internal val resolutionKinds=setOf(APPROVED,DECISION,CANCELED,"ردشده","موکول‌شده")
internal fun JSONObject.resolutions()=getJSONArray("rows").objects().filter{it.rowKind() in resolutionKinds && !it.optBoolean("history")}
internal fun JSONObject.linkNumber(action:JSONObject)=resolutions().indexOfFirst{it.uid()==action.str("parent")}.let{if(it<0)"—" else (it+1).toString()}
internal fun JSONObject.reorder(from:Int,to:Int){
    val list=getJSONArray("rows").objects().toMutableList()
    list.add(to,list.removeAt(from))
    put("rows",JSONArray(list))
}
internal fun JSONObject.sourceChanged(refs:Map<String,JSONObject>)=refs().any{refs[it.sourceKey()]?.noteText()!=it.noteText()}

internal class MinutesFile(private val doc:JSONObject,private val timed:Boolean){
    private val rows=doc.getJSONArray("rows").objects()
    private val formal=doc.optBoolean("formal")
    private val text=StringBuilder()
    private val xml=StringBuilder()
    private fun escape(s:String)=s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
    private fun paragraph(value:String,bold:Boolean=false){
        text.appendLine(value)
        val font=if(bold)"B Titr" else "B Nazanin"
        val size=if(bold)32 else 28
        xml.append("""<w:p><w:pPr>""")
        if(bold)xml.append("""<w:pStyle w:val="Heading1"/><w:keepNext/>""")
        xml.append("""<w:bidi/><w:spacing w:after="100"/><w:jc w:val="right"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii="Arial" w:hAnsi="Arial" w:cs="$font"/><w:sz w:val="$size"/><w:szCs w:val="$size"/><w:rtl/><w:lang w:bidi="fa-IR"/></w:rPr>""")
        value.lines().forEachIndexed{i,line->
            if(i>0)xml.append("<w:br/>")
            xml.append("<w:t xml:space=\"preserve\">"+escape(line)+"</w:t>")
        }
        xml.append("</w:r></w:p>")
    }
    private fun table(header:List<String>,data:List<List<String>>,widths:List<Int>){
        xml.append("""<w:tbl><w:tblPr><w:bidiVisual/><w:tblW w:w="9600" w:type="dxa"/><w:tblBorders>""")
        for(edge in listOf("top","bottom","left","right","insideH","insideV"))xml.append("""<w:$edge w:val="single" w:sz="5" w:color="B6C7C4"/>""")
        xml.append("</w:tblBorders></w:tblPr><w:tblGrid>")
        widths.forEach{xml.append("""<w:gridCol w:w="$it"/>""")}
        xml.append("</w:tblGrid>")
        (listOf(header)+data).forEachIndexed{i,row->
            xml.append("<w:tr>")
            if(i==0)xml.append("<w:trPr><w:tblHeader/></w:trPr>")
            row.forEachIndexed{j,cell->
                xml.append("""<w:tc><w:tcPr><w:tcW w:w="${widths[j]}" w:type="dxa"/>""")
                if(i==0)xml.append("""<w:shd w:fill="E1F5EE"/>""")
                xml.append("</w:tcPr>")
                paragraph(cell)
                xml.append("</w:tc>")
            }
            xml.append("</w:tr>")
        }
        xml.append("</w:tbl>")
    }
    private fun line(row:JSONObject):String{
        val value=listOf(row.str("speaker"),row.noteText(),row.str("official"),row.str("votes")).filter{it.isNotBlank()}.joinToString(" · ")
        return value+if(timed)row.refs().joinToString(" ",prefix=" "){it.refLabel()} else ""
    }
    init{
        paragraph(doc.str("title").ifBlank{"صورت‌جلسه"},true)
        paragraph(if(doc.optBoolean("final"))"نهایی" else "پیش‌نویس")
        for((key,label) in metadata){
            if(key in setOf("title","private","signatures","next","agenda"))continue
            if(!formal && key in listOf("present","absent","invited"))continue
            paragraph("$label   "+doc.str(key))
        }
        paragraph(if(doc.str("agenda").isBlank())"موضوعات مطرح‌شده" else "دستور جلسه",true)
        if(doc.str("agenda").isNotBlank())paragraph(doc.str("agenda"))
        rows.filter{it.rowKind()==TOPIC}.forEach{paragraph(line(it))}
        if(formal)paragraph("شرح مذاکرات و موارد باز",true)
        rows.filter{it.rowKind() !in resolutionKinds && it.rowKind()!=ACTION && it.rowKind()!=TOPIC || it.optBoolean("history")}
            .groupBy{it.str("topic")}.forEach{(topic,group)->
                if(topic.isNotBlank())paragraph(topic,true)
                (if(formal)group else selectedNotes(group,false)).forEach{paragraph(it.rowKind()+" · "+line(it)+ " "+it.str("status"))}
            }
        paragraph("تصمیم‌ها و مصوبات",true)
        val decisions=doc.resolutions()
        if(rows.none{it.rowKind()==APPROVED})paragraph("در متن بررسی‌شده مصوبه صریحی پیدا نشد")
        table(listOf("ردیف","موضوع","متن مصوبه یا تصمیم","وضعیت"),decisions.mapIndexed{i,r->
            listOf((i+1).toString(),r.str("topic"),line(r),r.str("status").ifEmpty{r.rowKind()})
        },listOf(850,1900,5050,1800))
        paragraph("اقدامات و پیگیری",true)
        table(listOf("ردیف مصوبه","شرح کار","مسئول و همکاران","موعد","وضعیت"),rows.filter{it.rowKind()==ACTION}.map{r->
            listOf(doc.linkNumber(r),line(r),r.str("owner").ifBlank{"نیازمند تعیین"}+" "+r.str("team"),r.str("due").ifBlank{UNSET},r.str("status"))
        },listOf(1050,3450,2100,1600,1400))
        if(formal){
            paragraph("جلسهٔ بعد   "+doc.str("next"))
            doc.str("signatures").lines().filter{it.isNotBlank()}.forEach{paragraph("\nامضای $it\n")}
        }
    }
    fun plain()=text.toString()
    fun write(file:File){
        ZipOutputStream(file.outputStream().buffered()).use{zip->
            fun add(path:String,data:String){
                zip.putNextEntry(ZipEntry(path))
                zip.write(data.toByteArray())
                zip.closeEntry()
            }
            val ns="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
            val rel="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
            val content="application/vnd.openxmlformats-officedocument.wordprocessingml"
            add("[Content_Types].xml","""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="$content.document.main+xml"/><Override PartName="/word/styles.xml" ContentType="$content.styles+xml"/><Override PartName="/word/fontTable.xml" ContentType="$content.fontTable+xml"/></Types>""")
            val root="http://schemas.openxmlformats.org/package/2006/relationships"
            add("_rels/.rels","""<Relationships xmlns="$root"><Relationship Id="rId1" Type="$rel/officeDocument" Target="word/document.xml"/></Relationships>""")
            add("word/_rels/document.xml.rels","""<Relationships xmlns="$root"><Relationship Id="rId1" Type="$rel/styles" Target="styles.xml"/><Relationship Id="rId2" Type="$rel/fontTable" Target="fontTable.xml"/></Relationships>""")
            add("word/fontTable.xml","""<w:fonts xmlns:w="$ns"><w:font w:name="B Nazanin"><w:altName w:val="Arial"/></w:font><w:font w:name="B Titr"><w:altName w:val="Tahoma"/></w:font></w:fonts>""")
            add("word/styles.xml","""<w:styles xmlns:w="$ns"><w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:pPr><w:outlineLvl w:val="0"/></w:pPr><w:rPr><w:b/><w:bCs/></w:rPr></w:style></w:styles>""")
            add("word/document.xml","""<w:document xmlns:w="$ns"><w:body>$xml<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1134" w:bottom="1134" w:left="1134" w:right="1134"/><w:bidi/></w:sectPr></w:body></w:document>""")
        }
    }
}
