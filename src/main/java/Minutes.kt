package io.tiny.voice

import android.os.Bundle
import org.json.*
import java.io.File

class Minutes:MediaPage(){
    private val project by lazy{job(checkNotNull(intent.getStringExtra("job")))}
    private lateinit var doc:JSONObject
    private var undo:String?=null
    private var review=false
    private val rows get()=doc.getJSONArray("rows").objects()
    private val files get()=doc.getJSONArray("files").let{a->List(a.length()){job(a.getString(it))}}
    private val revisions get()=project.dir.listFiles().orEmpty().filter{it.name.startsWith("final-")}.sortedByDescending{it.name}

    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        if(project.minutes.exists())doc=project.minutes.obj()
        else{
            val refs=project.sources()
            doc=summarize(refs).put("files",JSONArray().put(project.id))
                .put("title","صورت‌جلسه · "+refs.firstOrNull()?.noteText().orEmpty().take(55))
                .put("signatures","رئیس جلسه\nدبیر جلسه")
            project.minutes.atomic(doc.toString())
        }
        render()
    }
    private fun change(action:()->Unit){
        val before=doc.toString()
        runCatching{
            doc.put("final",false)
            action()
            project.minutes.atomic(doc.toString())
            undo=before
        }.onFailure{doc=JSONObject(before);message("تغییر ذخیره نشد")}
        render()
    }
    private fun fields(row:JSONObject,options:Map<String,String>){
        val keys=options.keys.toList()
        choose("ویرایش",keys.map{options[it]+" · "+row.str(it)}){i->
            val key=keys[i]
            field(options.getValue(key),row.str(key)){value->
                change{row.put(key,value).put("manual",true)}
            }
        }
    }
    private fun sources(){
        val list=files
        choose("ترتیب فایل‌ها",list.map{it.label()}+"افزودن فایل"){i->
            if(i==list.size){
                val others=jobsList().filter{it.transcript.exists() && list.none{j->j.id==it.id}}
                if(others.isEmpty()){message("ابتدا فایل بعدی را به متن تبدیل کنید");return@choose}
                choose("فایل بعدی",others.map{it.label()}){n->
                    change{
                        doc.getJSONArray("files").put(others[n].id)
                        combine()
                    }
                }
            }else if(i>0)change{
                val ids=list.map{it.id}.toMutableList()
                ids.add(i-1,ids.removeAt(i))
                doc.put("files",JSONArray(ids))
                combine()
            }
        }
    }
    private fun combine(){
        val fresh=summarize(files.flatMap{it.sources()},doc)
        val old=rows.associateBy{it.uid()}
        val updated=fresh.getJSONArray("rows").objects().map{new->old[new.uid()]?.takeIf{it.optBoolean("manual")}?:new}
        val extra=rows.filter{it.optBoolean("manual") && updated.none{n->n.uid()==it.uid()}}
        doc.put("rows",JSONArray(updated+extra)).put("cache",fresh.getJSONObject("cache"))
    }
    private fun edit(r:JSONObject){
        val i=rows.indexOf(r)
        val attrs=linkedMapOf("text" to "متن","topic" to "موضوع","speaker" to "انتساب دستی","status" to "وضعیت")
        if(r.rowKind()==ACTION)attrs.putAll(mapOf("owner" to "مسئول","team" to "همکاران","due" to "موعد"))
        else attrs.putAll(mapOf("official" to "شمارهٔ رسمی","votes" to "آرا، حد نصاب و اسامی"))
        val options=linkedMapOf<String,()->Unit>()
        options["اصلاح مشخصات"]={fields(r,attrs)}
        options["نوع و وضعیت"]={choose("نوع",kinds){k->change{r.put("kind",kinds[k]).put("manual",true).put("review",false)}}}
        if(r.rowKind()==ACTION)options["ارتباط با مصوبه"]={
            val decisions=doc.resolutions()
            choose("مصوبه",listOf("مستقل")+decisions.map{it.noteText()}){k->
                change{r.put("parent",decisions.getOrNull(k-1)?.uid().orEmpty()).put("manual",true)}
            }
        }
        if(i>0)options["بالا"]={change{doc.reorder(i,i-1)}}
        if(i<rows.lastIndex){
            options["پایین"]={change{doc.reorder(i,i+1)}}
            options["ادغام با بعدی"]={change{
                val next=rows[i+1]
                r.put("text",r.noteText()+"\n"+next.noteText()).put("manual",true)
                next.refs().forEach{r.getJSONArray("refs").put(it)}
                rows.filter{it.str("parent")==next.uid()}.forEach{it.put("parent",r.uid()).put("manual",true)}
                doc.getJSONArray("rows").remove(i+1)
            }}
        }
        options["تفکیک با سطر جدید"]={field("بخش دوم را در سطر جدید قرار دهید",r.noteText()){value->
            val parts=value.lines().filter{it.isNotBlank()}
            if(parts.size>1)change{
                val copy=rows.toMutableList()
                r.put("text",parts.first()).put("manual",true)
                parts.drop(1).forEachIndexed{j,t->
                    copy.add(i+j+1,JSONObject(r.toString()).put("id",java.util.UUID.randomUUID().toString()).put("text",t))
                }
                doc.put("rows",JSONArray(copy))
            }
        }}
        options["حذف"]={
            val deps=rows.filter{it.str("parent")==r.uid()}
            fun remove(delete:Boolean)=change{
                if(!delete)deps.forEach{it.remove("parent");it.put("manual",true)}
                doc.put("rows",JSONArray(rows.filterNot{it===r||delete&&it in deps}))
            }
            if(deps.isEmpty())remove(false) else choose("اقدام‌های وابسته",listOf("حفظ مستقل","حذف همراه مصوبه")){remove(it==1)}
        }
        choose("ویرایش ردیف",options.keys.toList()){options.values.elementAt(it)()}
    }

    private fun export(){
        choose("خروجی",listOf("ورد با زمان","ورد بدون زمان","کپی با زمان","کپی بدون زمان")){kind->
            val file=File(cacheDir,"minutes-${System.nanoTime()}.docx")
            val writer=MinutesFile(doc,kind%2==0)
            if(kind>=2)copyText(writer.plain())
            else background({writer.write(file)}){saveAs(file,"minutes-${project.id}.docx")}
        }
    }
    private fun render(){
        val refs=files.flatMap{it.sources()}.associateBy{it.sourceKey()}
        val gaps=files.flatMap{p->p.gaps().map{p.label()+" · "+it}}
        with(screen){
            clear()
            header(if(doc.optBoolean("final"))"صورت‌جلسهٔ نهایی" else "پیش‌نویس",{finish()},icon(R.drawable.ic_export,"خروجی",Tone.MAIN){export()})
            if(gaps.isNotEmpty())note("ناقص · "+gaps.joinToString())
            item(doc.str("title"),"ویرایش مشخصات، حاضران و امضاها"){fields(doc,metadata)}
            item("قالب",if(doc.optBoolean("formal"))"رسمی" else "کوتاه"){change{doc.put("formal",!doc.optBoolean("formal"))}}
            item("فایل‌ها · لمس برای انتقال به بالا",files.joinToString("، "){it.label()}){sources()}
            if(undo!=null)item("بازگردانی آخرین تغییر"){
                val old=checkNotNull(undo)
                project.minutes.atomic(old)
                doc=JSONObject(old);undo=null;render()
            }
            if(revisions.isNotEmpty())item("نسخه‌های نهایی"){
                val stored=revisions
                choose("بازیابی پیش‌نویس",stored.map{java.util.Date(it.lastModified()).toString()}){k->change{doc=stored[k].obj().put("final",false)}}
            }
            item(if(review)"همهٔ موارد" else "نیازمند بررسی"){review=!review;render()}
            if(rows.none{it.rowKind()==APPROVED})note("در متن بررسی‌شده مصوبه صریحی پیدا نشد")
            item("افزودن ردیف"){choose("نوع",kinds){i->
                field(kinds[i],""){value->if(value.isNotBlank())change{doc.replaceNote(noteRow(kinds[i],value).put("manual",true))}}
            }}
            for(r in rows){
                val changed=r.sourceChanged(refs)
                if(review && !changed && !r.review())continue
                section(r.rowKind()+if(r.optBoolean("history"))" · سابقه" else if(r.review())" · نیازمند بررسی" else "")
                item(r.display(false),r.str("status")){edit(r)}
                if(changed)item("نیازمند به‌روزرسانی"){
                    val now=r.refs().mapNotNull{refs[it.sourceKey()]}
                    val suggested=now.joinToString(" "){it.noteText()}
                    if(suggested.isBlank())message("بازهٔ منبع تغییر کرده است. متن را دستی بررسی کنید.")
                    else ask("مقایسه",r.noteText()+"\n\nمنبع جدید\n"+suggested,"جایگزینی"){
                        change{r.put("text",suggested).put("refs",JSONArray(now)).put("manual",true)}
                    }
                }
                r.refs().forEach{ref->add(link(ref.refLabel()){reference(ref)})}
            }
            if(!doc.optBoolean("final"))add(primary("نهایی‌سازی"){
                ask("تأیید صورت‌جلسه",if(gaps.isEmpty())"نسخهٔ نهایی ذخیره شود؟" else "بازه‌های ناقص\n"+gaps.joinToString("\n")){
                    change{
                        doc.put("final",true)
                        File(project.dir,"final-${System.currentTimeMillis()}.json").atomic(doc.toString())
                    }
                }
            },16)
        }
    }
}
