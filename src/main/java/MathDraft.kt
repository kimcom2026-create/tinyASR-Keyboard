package io.tiny.voice

internal data class MathStep(val items:List<String>,val cursor:Int,val end:Int)
internal class MathDraft{
    private val past=ArrayDeque<MathStep>()
    private val future=ArrayDeque<MathStep>()
    var step=MathStep(emptyList(),0,0)
        private set
    var formula=MathSpeech.parse(emptyList())
        private set
    var hint=""
    val selected get()=step.items.subList(step.cursor,step.end)
    fun select(a:Int,b:Int=a){
        val x=a.coerceIn(0,step.items.size)
        step=step.copy(cursor=x,end=b.coerceIn(x,step.items.size))
        hint=""
    }
    private fun load(s:MathStep){
        val parsed=MathSpeech.parse(s.items)
        step=s
        formula=parsed
        hint=""
    }
    fun reset(items:List<String> = emptyList()){
        load(MathStep(items,items.size,items.size))
        past.clear()
        future.clear()
    }
    fun insert(items:List<String>,all:Boolean=false){
        replaceRange(items,if(all)0 else step.cursor,if(all)step.items.size else step.end)
    }
    private fun replaceRange(items:List<String>,left:Int,right:Int){
        val next=step.items.take(left)+items+step.items.drop(right)
        val hole=items.indexOf("□")
        val cursor=left+if(hole<0)items.size else hole
        val old=step
        load(MathStep(next,cursor,if(hole<0)cursor else cursor+1))
        past.addLast(old)
        if(past.size>80)past.removeFirst()
        future.clear()
    }
    fun undo(){
        if(past.isEmpty())return
        future.addLast(step)
        load(past.removeLast())
    }
    fun redo(){
        if(future.isEmpty())return
        past.addLast(step)
        load(future.removeLast())
    }
    fun move(dir:Int){
        select(if(dir<0)step.cursor-1 else if(step.end>step.cursor)step.end else step.cursor+1)
    }
    fun part(kind:String,index:Int){
        val matches=formula.root.nodes().filter{it.kind==kind && it.parts.size>index}
        val m=matches.filter{step.cursor>=it.from && step.cursor<it.until}.minByOrNull{it.until-it.from}
            ?:matches.firstOrNull{it.from>=step.cursor}?:matches.firstOrNull()
        if(m==null)hint="این بخش پیدا نشد" else m.parts[index].let{select(it.from,it.until)}
    }
    fun act(key:String){
        val previous=step.items.getOrNull(step.cursor-1)
        val number=previous?.takeIf{it.matches(Regex("""[0-9]+(?:\.[0-9]*)?""")) && selected.isEmpty()}
        if(key.length==1 && key[0] in "0123456789."){
            if(key=="." && number?.contains('.')==true){hint="عدد فقط یک ممیز دارد";return}
            if(number!=null)replaceRange(listOf(number+key),step.cursor-1,step.cursor)
            else insert(listOf(if(key==".")"0." else key))
            return
        }
        if(key=="⌫" && number!=null && number.length>1){
            replaceRange(listOf(number.dropLast(1)),step.cursor-1,step.cursor)
            return
        }
        val chosen=selected.ifEmpty{listOf("□")}
        when(key){
            "x²","x³"->{
                val power=if(key=="x²")"2" else "3"
                val base=when{
                    selected.size>1->listOf("(")+selected+")"
                    selected.isNotEmpty()->selected
                    previous==null || previous in listOf("+","−","×","÷","=","(","den","frac")->listOf("□")
                    else->emptyList()
                }
                insert(base+listOf("^",power))
            }
            "↶","بازگردانی","برگرد","undo"->undo()
            "↷","انجام مجدد","redo"->redo()
            "→","یک نماد به جلو"->move(1)
            "←","یک نماد به عقب"->move(-1)
            "⇤","برو به ابتدا"->select(0)
            "⇥","برو به انتها"->select(step.items.size)
            "برو به صورت","صورت"->part("frac",0)
            "برو به مخرج","مخرج"->part("frac",1)
            "برو به توان","برو به اندیس"->{
                val mark=if(key.endsWith("توان"))"^" else "_"
                val args=formula.root.nodes().filter{it.kind=="script" && it.value==mark}
                val item=args.firstOrNull{it.until>step.cursor}?:args.firstOrNull()
                if(item==null)hint="این بخش پیدا نشد" else item.parts[1].let{select(it.from,it.until)}
            }
            "برو به رادیکال"->part("function",0)
            "همه","انتخاب همه"->select(0,step.items.size)
            "پاک","پاک کردن فرمول","فرمول جدید"->insert(emptyList(),true)
            "⌫","حذف نماد","حذف انتخاب"->{
                if(selected.isEmpty() && step.cursor>0)select(step.cursor-1,step.cursor)
                if(selected.isNotEmpty())insert(emptyList())
            }
            "( )","داخل پرانتز قرار بده"->insert(listOf("(")+chosen+")")
            "√","داخل رادیکال قرار بده"->insert(listOf("√")+chosen+"endRoot")
            "a/b","تبدیل به کسر"->insert(listOf("frac")+chosen+listOf("den","□","endFrac"))
            "حرف بزرگ","حرف کوچک","Aa"->if(selected.isNotEmpty())insert(chosen.map{if(key=="حرف کوچک" || key=="Aa" && it.first().isUpperCase())it.lowercase() else it.uppercase()})
            "تبدیل به توان","تبدیل به اندیس"->insert(listOf(if(key.endsWith("توان"))"^" else "_")+chosen+"endScript")
            "جزء"->{
                val scope=formula.root.nodes().filter{it.from<=step.cursor && it.until>=step.end && it.until-it.from>selected.size}.minByOrNull{it.until-it.from}
                if(scope!=null)select(scope.from,scope.until)
            }
            else->insert(listOf(key))
        }
    }
    fun receive(raw:String,custom:Map<String,String>,commands:Boolean):List<Pair<String,()->Unit>>{
        val value=MathSpeech.normalize(raw).trimEnd('.','،','؟')
        if(commands){
            val instruction=value.removePrefix("فرمان ")
            if(instruction in listOf("برو به ابتدا","برو به انتها","برو به توان","برو به اندیس","برو به صورت","برو به مخرج","برو به رادیکال","یک نماد به جلو","یک نماد به عقب","بازگردانی","انجام مجدد","حذف نماد","حذف انتخاب","انتخاب همه","داخل پرانتز قرار بده","داخل رادیکال قرار بده","تبدیل به کسر","تبدیل به توان","تبدیل به اندیس","حرف بزرگ","حرف کوچک","undo","redo")){
                act(instruction)
                return emptyList()
            }
            val change=Regex("""(.+?) (?:را|رو) (?:به|با) (.+?) (?:تغییر بده|جایگزین کن)""").matchEntire(instruction)
            if(change!=null){
                val old=MathSpeech.tokens(change.groupValues[1].removePrefix("علامت "),custom)
                val to=MathSpeech.tokens(change.groupValues[2],custom)
                val matches=step.items.indices.filter{it+old.size<=step.items.size && step.items.subList(it,it+old.size)==old}
                if(matches.isEmpty())hint="نماد پیدا نشد"
                return matches.map{pos->
                    val label=step.items.drop(maxOf(0,pos-3)).take(minOf(3,pos)).joinToString(" ")+" 【"+old.joinToString("")+"】 "+step.items.drop(pos+old.size).take(3).joinToString(" ")
                    label to {select(pos,pos+old.size);insert(to)}
                }
            }
        }
        val items=MathSpeech.dictation(value,custom)
        if(items.isNotEmpty() && items.any{it!="□"})insert(items)
        if("□" in items)hint="بخش نامشخص را دوباره بگو یا نماد را انتخاب کن"
        return emptyList()
    }
}
