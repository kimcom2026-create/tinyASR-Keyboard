package io.tiny.voice

import org.json.*
import java.util.UUID

internal const val ACTION="اقدام"
internal const val APPROVED="مصوبه"
internal const val DECISION="تصمیم"
internal const val PROPOSED="پیشنهاد"
internal const val CANCELED="لغوشده"
internal const val TOPIC="موضوع"
internal const val OPEN="پرسش باز"
internal const val UNSET="تعیین نشده"
internal val kinds=listOf(TOPIC,"نکته",PROPOSED,"مخالفت","مشروط","موکول‌شده","ردشده",DECISION,APPROVED,CANCELED,ACTION,OPEN,"جلسهٔ بعد","نتیجه‌گیری")
internal fun JSONArray.objects()=List(length()){getJSONObject(it)}
internal fun JSONObject.str(key:String)=optString(key,"")
internal fun JSONObject.refs()=optJSONArray("refs")?.objects().orEmpty()
internal fun JSONObject.uid()=getString("id")
internal fun JSONObject.rowKind()=str("kind")
internal fun JSONObject.noteText()=str("text")
internal fun JSONObject.review()=optBoolean("review") || rowKind()==ACTION &&
    (str("owner") in listOf("",UNSET,"نیازمند تعیین") || str("due") in listOf("",UNSET))
internal fun JSONObject.refLabel()=str("name")+" ["+clockMs(getLong("start")).substringBefore('.')+"]"
internal fun JSONObject.sourceKey()=str("job")+"/"+optLong("start")+"/"+optLong("end")
internal fun JSONObject.original()=wordText(getJSONArray("words").words())
internal fun MediaJob.sources():List<JSONObject>{
    val name=label()
    return transcript.obj().optJSONArray("turns")?.objects().orEmpty().map{
        JSONObject().put("job",id).put("name",name).put("start",it.getLong("start"))
            .put("end",it.getLong("end")).put("text",it.original())
    }
}
internal fun noteRow(kind:String,text:String,ref:JSONObject?=null):JSONObject{
    val row=JSONObject().put("id",UUID.randomUUID().toString()).put("kind",kind).put("text",text)
        .put("refs",if(ref==null)JSONArray() else JSONArray().put(ref))
    if(kind==ACTION)row.put("owner",UNSET).put("due",UNSET).put("status","باز")
    return row
}
private val duePattern=Regex("""(?:تا |موعد |مهلت |تحویل |by )((?:آخر هفته|پس‌فردا|پس فردا|فردا|امروز|شنبه|یکشنبه|دوشنبه|سه‌شنبه|چهارشنبه|پنجشنبه|جمعه|tomorrow|today|monday|sunday|saturday|[۰-۹0-9]+[/.-][۰-۹0-9]+(?:[/.-][۰-۹0-9]+)?))""",RegexOption.IGNORE_CASE)
private val topicPattern=Regex("""تحویل|بودجه|قرارداد|گزارش|خرید|فروش|پرداخت|برنامه|delivery|budget|contract|report|payment""",RegexOption.IGNORE_CASE)
private fun classify(text:String):String{
    val s=text.lowercase()
    fun has(vararg words:String)=words.any{s.contains(it)}
    return when{
        s.endsWith("?") || s.endsWith("؟") || has("آیا ","چه کسی","who will")->OPEN
        has("جلسه بعد","جلسهٔ بعد","next meeting")->"جلسهٔ بعد"
        has("لغو نشد","رد نشد","تصویب نشد","تصویب نشده","not approved","not cancelled")->"مخالفت"
        has("لغو شد","لغو گردید","منتفی شد","باطل شد","فسخ شد","cancelled","canceled","revoked")->CANCELED
        has("رد شد","rejected")->"ردشده"
        has("موکول","به تعویق","deferred","postponed")->"موکول‌شده"
        has("اگر ","مشروط","در صورت ","به شرط","if ","unless ")->"مشروط"
        has("مخالف","اختلاف","موافق نیست","نپذیرفت","disagree","opposed")->"مخالفت"
        has("تصویب شد","مصوب شد","تصویب گردید","همه موافقت کردند","به تصویب رسید","was approved","unanimously agreed")->APPROVED
        has("قطعی شد","تصمیم گرفت","توافق شد","مقرر شد","نهایی شد","تصمیم شد","decided","confirmed")->DECISION
        has("پیشنهاد","بهتر است","شاید","suggest","propos")->PROPOSED
        has("مسئول","موظف","متعهد","می‌فرستم","میفرستم","ارسال می‌کنم","پیگیری می‌کنم","انجام می‌دهم","لطفاً","لطفا","i will","please ","assigned")->ACTION
        has("نتیجه گرفت","در نتیجه","conclusion")->"نتیجه‌گیری"
        has("موضوع ","دستور جلسه","agenda")->TOPIC
        else->"نکته"
    }
}
private fun extract(ref:JSONObject):List<JSONObject>{
    val clauses=ref.noteText().split(Regex("""(?<=[.!?؟؛])\s+|\n+|،\s*(?=اما |سپس |بعد |در نهایت )""")).map{it.trim()}.filter{it.isNotBlank()}
    return clauses.flatMap{clause->
        val kind=classify(clause)
        val rows=mutableListOf(noteRow(kind,clause,ref))
        if(kind in listOf(APPROVED,DECISION) && Regex("موظف|مسئول|متعهد").containsMatchIn(clause))rows+=noteRow(ACTION,clause,ref)
        rows.forEach{row->
            if(row.rowKind()==ACTION){
                val name=Regex("""(?:^|\s)([\p{L}‌]+(?: [\p{L}‌]+)?) (?:موظف شد|مسئول شد|متعهد شد)""").find(clause)?.groupValues?.get(1)
                if(name!=null && name.split(' ').none{it in listOf("من","شما","او","ایشان","ما","که","شد")})row.put("owner",name)
                else if(Regex("""(^|\s)(من|شما|I|you)(\s|$)""").containsMatchIn(clause))row.put("owner","نیازمند تعیین")
                duePattern.find(clause)?.let{row.put("due",it.groupValues[1])}
            }
            if(kind in listOf("مشروط","مخالفت",OPEN,"موکول‌شده"))row.put("review",true)
        }
        rows
    }
}
internal fun reconcile(input:List<JSONObject>):List<JSONObject>{
    val rows=linkedMapOf<String,JSONObject>()
    var topic=""
    val decisions=mutableMapOf<String,JSONObject>()
    for(original in input){
        val row=JSONObject(original.toString())
        val kind=row.rowKind()
        val text=row.noteText()
        val subject=topicPattern.find(text)?.value?.lowercase()
        val followsResolution=text.contains("این مصوبه") || text.contains("همان مصوبه")
        if(kind==TOPIC)topic=text else if(subject!=null && !followsResolution)topic=subject
        row.put("topic",topic)
        val key=listOf(topic,kind,text,row.str("owner"),row.str("due")).joinToString("|")
        val previous=rows[key]
        if(previous!=null && kind !in listOf(APPROVED,DECISION,CANCELED)){
            row.refs().forEach{previous.getJSONArray("refs").put(it)}
            continue
        }
        val prior=decisions[topic]
        if(kind in listOf(APPROVED,DECISION,CANCELED)){
            if(prior!=null){
                val revision=Regex("همان مصوبه|مصوبه قبلی|تصمیم قبلی|جایگزین|به جای|اصلاح شد|instead|replaced",RegexOption.IGNORE_CASE).containsMatchIn(text)
                val cancel=kind==CANCELED && (revision || subject!=null && decisions.size==1)
                if((revision||cancel) && prior.rowKind()!=CANCELED){
                    prior.put("history",true).put("status",if(cancel)"لغو شد" else "اصلاح شد")
                    prior.refs().forEach{row.getJSONArray("refs").put(it)}
                }else if(prior.noteText()!=text){
                    prior.put("review",true)
                    row.put("review",true)
                }
            }else if(kind==CANCELED)row.put("review",true)
            decisions[topic]=row
        }
        if(kind==ACTION && prior?.rowKind()==APPROVED && (text==prior.noteText() || text.contains("این مصوبه") || text.contains("همان مصوبه"))){
            row.put("parent",prior.uid())
        }
        rows[if(previous==null)key else row.uid()]=row
    }
    return rows.values.toList()
}

internal fun summarize(refs:List<JSONObject>,old:JSONObject=JSONObject(),guard:()->Unit={}):JSONObject{
    val cache=old.optJSONObject("cache")?:JSONObject()
    val next=JSONObject()
    val extracted=refs.flatMap{ref->
        guard()
        val key=ref.sourceKey()
        val previous=cache.optJSONObject(key)
        val rows=if(previous?.str("text")==ref.noteText())previous.getJSONArray("rows").objects() else extract(ref)
        next.put(key,JSONObject().put("text",ref.noteText()).put("rows",JSONArray(rows)))
        rows
    }
    return JSONObject().put("cache",next).put("rows",JSONArray(reconcile(extracted)))
}
internal fun buildSummary(project:MediaJob,guard:()->Unit={}){
    val result=summarize(project.sources(),project.summary.obj(),guard)
    guard()
    project.summary.atomic(result.toString())
}
internal fun selectedNotes(rows:List<JSONObject>,detailed:Boolean):List<JSONObject>{
    if(detailed || rows.size<=3)return rows
    val important=rows.filter{it.rowKind()!="نکته" || Regex("""[\p{N}]|نیست|نمی|نباید|not |don't""").containsMatchIn(it.noteText())}
    val byTopic=rows.groupBy{it.str("topic")}
    val picks=byTopic.values.flatMap{group->group.sortedByDescending{it.noteText().length.coerceAtMost(160)}.take(2)}
    return rows.filter{it in important || it in picks || it===rows.first() || it===rows.last()}
}
internal fun JSONObject.display(timed:Boolean):String=buildString{
    append(noteText())
    if(rowKind()==ACTION)append("  ·  مسئول ${str("owner").ifBlank{UNSET}}  ·  موعد ${str("due").ifBlank{UNSET}}")
    if(timed)refs().forEach{append("  "+it.refLabel())}
}
internal fun JSONObject.replaceNote(row:JSONObject){
    val rows=getJSONArray("rows")
    val i=rows.objects().indexOfFirst{it.uid()==row.uid()}
    if(i>=0)rows.put(i,row) else rows.put(row)
}
