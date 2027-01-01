package io.tiny.voice

internal class FormulaParser(private val t:List<String>){
    private var i=0
    private val warnings=linkedSetOf<String>()
    private val pairs=mapOf("(" to ")","[" to "]","{" to "}")
    private val ends=setOf(")","]","}","den","endFrac","endRoot","endScript","endAbs","endMatrix",",",";","when","approach")
    private val relations=setOf("∝","⊆","∥","⊥","⇔","=","≠","<",">","≥","≤","≈","→","∈","∉","⊂","⇒")
    private val operators=relations+setOf("∪","∩","⊂","∈","∉","∧","∨","+","−","×","·","/","÷","±","∪","∩","∧","∨",":")
    private val functions=setOf("sin","cos","tan","cot","log","ln","exp","vec","abs","√","∛")
    private fun next()=t.getOrNull(i).orEmpty()
    private fun eat(s:String):Boolean{
        if(next()!=s)return false
        i++
        return true
    }
    private fun issue(msg:String):MathNode{
        warnings.add(msg)
        return MathNode("missing","□",emptyList(),i,i)
    }
    private fun node(type:String,start:Int,vararg children:MathNode,value:String="")=MathNode(type,value,children.toList(),start,i)
    private fun expect(s:String,msg:String){if(!eat(s))warnings.add(msg)}
    fun read():Formula{
        require(t.size<=384)
        require(t.count{it in setOf("^","_","/","÷","frac","√","∛","(")}<=100){"ساختار را بخش‌بندی کن"}
        require(t.none{it.length>100 || it.any{c->c in "\\&$" || c.isISOControl()}}){"نماد نامعتبر است"}
        val result=sequence(emptySet(),0)
        if(result.nodes().any{it.kind=="atom" && it.value in listOf("∫","∑","∏") && it.until==t.size} || t.lastOrNull() in listOf("∫","∑","∏","lim","∂","∇","∀","∃"))
            warnings.add("عبارت پس از عملگر را مشخص کن")
        if(i<t.size)warnings.add("نماد اضافی: "+next())
        return Formula(t,result,warnings.toList())
    }
    private fun sequence(stops:Set<String>,depth:Int):MathNode{
        require(depth<=24){"ساختار خیلی عمیق است"}
        val start=i
        val children=mutableListOf<MathNode>()
        var needsTerm=true
        while(i<t.size && next() !in stops && (next() !in ends || next()=="," && "," !in stops)){
            val pos=i
            val v=next()
            if(v=="," && "," !in stops){
                i++
                if(needsTerm)warnings.add("عضو پیش از ویرگول خالی است")
                children.add(node("op",pos,value=","))
                needsTerm=true
            }else if(v in operators){
                i++
                if(needsTerm && v !in setOf("−","+","±"))warnings.add("عملوند پیش از $v مشخص نیست")
                if(v in listOf("/","÷") && !needsTerm){
                    val numerator=children.removeAt(children.lastIndex)
                    val denominator=term(depth+1)
                    children.add(node("frac",numerator.from,numerator,denominator,value=v))
                    needsTerm=false
                }else{
                    children.add(node(if(needsTerm)"sign" else "op",pos,value=v))
                    needsTerm=true
                }
            }else{
                val item=term(depth+1)
                if(!needsTerm && children.last().value.firstOrNull()?.isDigit()==true && item.value.firstOrNull()?.isDigit()==true)
                    warnings.add("بین دو عدد عملگر مشخص کن")
                children.add(item)
                needsTerm=false
            }
            if(pos==i)break
        }
        if(needsTerm)children.add(issue("عبارت ناقص است"))
        return MathNode("row","",children,start,i)
    }
    private fun term(depth:Int,scripts:Boolean=true):MathNode{
        require(depth<=24){"عمق فرمول بیشتر از ۲۴ است"}
        val start=i
        val v=next()
        if(v.isEmpty() || v in ends)return issue("جزء فرمول خالی است")
        i++
        var base=when{
            v in pairs->{
                val close=pairs.getValue(v)
                val inner=sequence(setOf(close),depth+1)
                expect(close,"$close جا افتاده است")
                node("group",start,inner,value=v+close)
            }
            v=="frac"->{
                val top=sequence(setOf("den"),depth+1)
                expect("den","مخرج مشخص نشده")
                val bottom=sequence(setOf("endFrac"),depth+1)
                expect("endFrac","پایان کسر را مشخص کن")
                node("frac",start,top,bottom,value="frac")
            }
            v=="matrix" || v=="system"->matrix(start,depth)
            v=="nthRoot" || v=="fourthRoot"->{
                val order=if(v=="fourthRoot")MathNode("atom","4",emptyList(),start,start+1) else term(depth+1,false)
                val radicand=if("endRoot" in t.drop(i))sequence(setOf("endRoot"),depth+1).also{eat("endRoot")} else term(depth+1)
                node("rootN",start,radicand,order)
            }
            v in listOf("differentiate","differentiate2","partialDiff","partialDiff2")->{
                val body=sequence(setOf("wrt"),depth+1)
                expect("wrt","متغیر مشتق را با «نسبت به» مشخص کن")
                val variable=term(depth+1,false)
                val d=if(v.startsWith("partial"))"∂" else "d"
                fun diff()=MathNode("atom",d,emptyList(),start,start+1)
                fun square(base:MathNode)=if(!v.endsWith("2"))base else MathNode("script","^",listOf(base,MathNode("atom","2",emptyList(),start,start+1)),base.from,base.until)
                val top=MathNode("row","",listOf(square(diff()),body),start,body.until)
                val bottom=MathNode("row","",listOf(diff(),square(variable)),variable.from,variable.until)
                node("frac",start,top,bottom,value="derivative")
            }
            v=="log" && "base" in t.drop(i)->{
                val argument=sequence(setOf("base"),depth+1)
                expect("base","مبنای لگاریتم را مشخص کن")
                node("logbase",start,argument,term(depth+1))
            }
            v=="lim" && "when" in t.drop(i)->{
                val expr=sequence(setOf("when"),depth+1)
                eat("when")
                val variable=term(depth+1)
                if(!eat("به"))expect("→","جهت حد مشخص نیست")
                val bound=term(depth+1)
                expect("approach","پایان حد مشخص نیست")
                node("limit",start,variable,bound,expr)
            }
            v in setOf("∑","∏","∫")->{
                val variable=if(v!="∫" && t.getOrNull(i+1)=="from")term(depth+1) else null
                if(eat("from")){
                    val low=sequence(setOf("to"),depth+1)
                    expect("to","کران بالا مشخص نیست")
                    val high=term(depth+1)
                    val sub=if(variable==null)low else MathNode("row","",listOf(variable,MathNode("op","=",emptyList(),variable.until,variable.until),low),variable.from,low.until)
                    node("bounds",start,sub,high,value=v)
                }else node("atom",start,value=v)
            }
            v in functions->{
                val marker=when(v){"√","∛"->"endRoot";"abs"->"endAbs";else->""}
                val power=if(eat("^"))term(depth+1,false) else null
                val arg=when{
                    marker!="" && marker in t.drop(i)->sequence(setOf(marker),depth+1).also{eat(marker)}
                    v in listOf("√","∛") && next() !in pairs->sequence(relations,depth+1)
                    else->term(depth+1)
                }
                if(arg.kind=="script" && v in listOf("sin","cos","tan","cot"))warnings.add("محدودهٔ توان تابع را با پرانتز مشخص کن")
                node("function",start,*listOfNotNull(arg,power).toTypedArray(),value=v)
            }
            v in listOf("−","+","±")->node("signed",start,term(depth+1,false),value=v)
            else->{
                if(!v.matches(Regex("""(?:[A-Za-z]|[Α-ω]|[0-9]+(?:\.[0-9]+)?|[∞∇∂ℕℝ∅∀∃°%‰!′])""")) && v !in MathSpeech.units && v !in listOf("dx","dy","dz","ℂ","∠","lim","□","″","ℤ","ℚ","∠","∬","∭","∮","ℂ","∇"))
                    warnings.add("نماد ناشناخته: $v")
                if(v=="□")warnings.add("جای خالی را انتخاب و تکمیل کن")
                node("atom",start,value=v)
            }
        }
        while(next() in setOf("!","′","″","%","‰","°")){
            val suffix=next()
            i++
            base=node("postfix",start,base,value=suffix)
        }
        if(!scripts)return base
        while(next()=="^" || next()=="_"){
            val mark=next()
            i++
            val close=t.subList(i,t.size).takeWhile{it !in setOf("^","_","den","endFrac","endRoot","=")}.contains("endScript")
            val arg=if(close)sequence(setOf("endScript"),depth+1).also{eat("endScript")} else term(depth+1,false)
            if(base.kind=="script" && base.value==mark)warnings.add("محدودهٔ توان یا اندیس تکراری است")
            if(base.kind=="script" && base.parts[0].kind=="script")warnings.add("توان یا اندیس تکراری است؛ پرانتز بگذار")
            base=node("script",start,base,arg,value=mark)
        }
        return base
    }
    private fun matrix(start:Int,depth:Int):MathNode{
        val rows=mutableListOf<MathNode>()
        val nr=next().toIntOrNull()?.takeIf{t.getOrNull(i+1)=="در"}
        val nc=if(nr!=null)t.getOrNull(i+2)?.toIntOrNull() else null
        if(nr!=null && t.getOrNull(i+1)=="در" && nc!=null)i+=3
        if(eat("سطر"))expect("اول","شمارهٔ سطر را بررسی کن")
        while(i<t.size && next()!="endMatrix"){
            val begin=i
            val cells=mutableListOf<MathNode>()
            do{
                cells.add(sequence(setOf("و","and",",",";","endMatrix"),depth+1))
            }while(eat("و") || eat("and") || eat(","))
            rows.add(MathNode("cells","",cells,begin,i))
            if(!eat(";"))break
            if(next()=="endMatrix")warnings.add("ردیف آخر خالی است")
        }
        expect("endMatrix","پایان ماتریس را مشخص کن")
        if(rows.isEmpty() || rows.any{it.parts.size!=rows.first().parts.size || nc!=null && it.parts.size!=nc} || nr!=null && rows.size!=nr)
            warnings.add("تعداد خانه‌ها و ابعاد ماتریس سازگار نیست")
        return MathNode("matrix",t[start],rows,start,i)
    }
}
