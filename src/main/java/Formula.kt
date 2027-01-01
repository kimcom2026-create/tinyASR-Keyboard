package io.tiny.voice

// Token offsets refer to the editable sequence, never to the rendered glyphs.
internal data class MathNode(val kind:String,val value:String,val parts:List<MathNode>,val from:Int,val until:Int){
    fun nodes():List<MathNode> = listOf(this)+parts.flatMap{it.nodes()}
}
internal data class Formula(val tokens:List<String>,val root:MathNode,val issues:List<String>){
    val complete get()=issues.isEmpty() && tokens.isNotEmpty()
}
internal object MathSpeech{
    val greek=listOf("α","β","γ","δ","ε","ζ","η","θ","ι","κ","λ","μ","ν","ξ","ο","π","ρ","σ","τ","υ","φ","χ","ψ","ω")
    val greekNames="alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu nu xi omicron pi rho sigma tau upsilon phi chi psi omega".split(" ")
    private val words=mutableMapOf<String,List<String>>()
    private val numbers=mutableMapOf<String,Int>()
    private fun add(symbol:String,aliases:String){
        aliases.split('|').forEach{words[it]=symbol.split(' ')}
    }
    init{
        "ای|بی|سی|دی|ای انگلیسی|اف|جی|اچ|آی|جی انگلیسی|کی|ال|ام|ان|او|پی|کیو|آر|اس|تی|یو|وی|دبلیو|ایکس|وای|زد".split('|').forEachIndexed{i,v->add(('a'+i).toString(),v)}
        add("x","اکس");add("y","وای انگلیسی");add("z","زِد|زی")
        val fa="آلفا بتا گاما دلتا اپسیلون زتا اتا تتا یوتا کاپا لامبدا مو نو کسی اومیکرون عددپی رو سیگما تاو اوپسیلون فی خی پسی امگا".split(" ")
        greek.forEachIndexed{i,g->add(g,fa[i]+"|"+greekNames[i])}
        add("π","عدد پی|پی یونانی");add("Δ","دلتای|دلتا بزرگ");add("Σ","سیگما بزرگ");add("Ω","امگا بزرگ")
        add("+","به علاوه|بعلاوه|به اضافه|جمع|مثبت|plus|positive")
        add("−","منهای|منفی|تفریق|minus|negative|-")
        add("×","ضرب در|ضربدر|ضرب|times|multiplied by|*")
        add("÷","تقسیم بر|تقسیم|divided by")
        add("/","روی|بر|over|slash")
        add("=","مساوی است با|برابر است با|برابر با|مساوی با|برابر|مساوی|equals|equal to|is equal to")
        add("±","مثبت منفی|به علاوه منهای|plus or minus")
        add("≠","نامساوی|مخالف|not equal to|!=")
        add("≥","بزرگتر یا مساوی|بزرگ تر یا مساوی|greater than or equal to|>=")
        add("≤","کوچکتر یا مساوی|کوچک تر یا مساوی|less than or equal to|<=")
        add(">","بزرگتر از|بزرگ تر از|greater than")
        add("<","کوچکتر از|کوچک تر از|less than")
        add("≈","تقریبا برابر|تقریباً مساوی|approximately")
        add("→","میل می کند به|میل به|tends to|approaches|->")
        add("∞","بی نهایت|بینهایت|infinity")
        add("^","به توان|توان|to the power of|raised to|power")
        add("^ 2","squared|به توان دوم|مجذور")
        add("^ 3","cubed|به توان سوم|مکعب")
        add("_","اندیس|زیرنویس|زیر نویس|subscript|زیروند")
        add("endScript","پایان توان|پایان اندیس|end power|end subscript")
        add("(","پرانتز باز|باز پرانتز|open parenthesis|open bracket")
        add(")","پرانتز بسته|بستن پرانتز|close parenthesis|close bracket")
        add("[","کروشه باز");add("]","کروشه بسته");add("{","آکولاد باز");add("}","آکولاد بسته")
        add("frac","شروع کسر صورت|شروع کسر|صورت|fraction numerator|start fraction numerator|numerator")
        add("den","مخرج|denominator");add("endFrac","پایان کسر|end fraction")
        add("√","رادیکال|جذر|ریشه دوم|square root of|square root")
        add("∛","ریشه سوم|رادیکال با فرجه سه|cube root of")
        add("endRoot","پایان رادیکال|پایان جذر|end root|end square root")
        add("abs","قدر مطلق|قدر مطلق باز|absolute value of");add("endAbs","پایان قدر مطلق|قدر مطلق بسته")
        add("sin","سینوس|sine");add("cos","کسینوس|cosine");add("tan","تانژانت|tangent")
        add("cot","کتانژانت");add("ln","ال ان|لگاریتم طبیعی|natural log of")
        add("log","لگاریتم|لگاریتم در مبنای");add("exp","نمایی")
        add("∑","مجموع|سیگما از|sum|summation");add("∏","حاصل ضرب|product")
        add("∫","انتگرال|integral");add("from","از|from");add("to","تا|to")
        add("lim","حد|limit");add("when","وقتی|هنگامی که|as")
        add("approach","میل می کند|میل کند")
        add("dx","دی ایکس|d x");add("dy","دی وای|d y")
        add("→","به سمت");add("∂","مشتق جزئی|partial");add("∇","نابلا|nabla")
        add("vec","بردار|vector");add("!","فاکتوریل|factorial")
        add("∈","عضو|عضو مجموعه|belongs to");add("∉","عضو نیست");add("∪","اجتماع|union");add("∩","اشتراک|intersection")
        add("⊂","زیرمجموعه");add("∀","برای هر");add("∃","وجود دارد");add("⇒","نتیجه می دهد");add("∧","و منطقی");add("∨","یا منطقی")
        add("∅","مجموعه تهی");add("ℝ","اعداد حقیقی");add("ℕ","اعداد طبیعی")
        add("°","درجه|degrees");add("%","درصد|percent");add("‰","در هزار")
        add("mm","میلی متر|میلیمتر|millimeters");add("cm","سانتی متر|سانتیمتر|centimeters")
        add("m","متر|meters");add("km","کیلومتر|kilometers")
        add("MPa","مگاپاسکال|مگا پاسکال|megapascals");add("Pa","پاسکال");add("kPa","کیلو پاسکال")
        add("N","نیوتن");add("kN","کیلو نیوتن|کیلونیوتن");add("kg","کیلوگرم|کیلو گرم")
        add("s","ثانیه");add("Hz","هرتز");add("GPa","گیگاپاسکال")
        add("1 / 2","یک دوم|یک تقسیم بر دو به صورت کسر|one half");add("1 / 3","یک سوم|one third")
        add("2 / 3","دو سوم");add("3 / 4","سه چهارم");add("1 / 4","یک چهارم")
        add("matrix","ماتریس|matrix");add("endMatrix","پایان ماتریس|end matrix")
        add(";","سطر بعد|سطر دوم|سطر سوم|سطر چهارم|next row")
        add(",","ستون بعد|کاما|comma");add("·","ضرب نقطه ای|dot")
        listOf("صفر یک دو سه چهار پنج شش هفت هشت نه ده یازده دوازده سیزده چهارده پانزده شانزده هفده هجده نوزده",
            "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen").forEach{line->
            line.split(' ').forEachIndexed{i,w->numbers[w]=i}
        }
        listOf("بیست سی چهل پنجاه شصت هفتاد هشتاد نود","twenty thirty forty fifty sixty seventy eighty ninety").forEach{line->
            line.split(' ').forEachIndexed{i,w->numbers[w]=(i+2)*10}
        }
        "صد دویست سیصد چهارصد پانصد ششصد هفتصد هشتصد نهصد".split(' ').forEachIndexed{i,w->numbers[w]=(i+1)*100}
        numbers.putAll(mapOf("هزار" to 1000,"میلیون" to 1000000,"thousand" to 1000,"million" to 1000000))
        add("=","مساویست|برابرست|is equal to")
        add("+","پلاس|به علاوه ی");add("−","ماینس|منها")
        add("×","تایمز|ضرب شود در");add("÷","تقسیم به|دیواید بای")
        add("π","عدد پای|پای یونانی");add("p","پی لاتین")
        add("a","اِی");add("b","بِی");add("c","سی لاتین");add("d","دی لاتین")
        add("dx","دی اکس|differential x");add("dz","دی زد|d z")
        add("endRoot","پایان ریشه|آخر رادیکال")
        add("frac","کسر با صورت|کسر صورت|آغاز کسر صورت|start fraction")
        add("den","شروع مخرج|بر روی مخرج")
        add("→","میل می کند به|approaches|goes to")
        add("ln","لگاریتم طبیعی|natural logarithm of")
        add("log","لگاریتم|logarithm of|log of")
        add("exp","تابع نمایی|exponential of")
        add("e","عدد اویلر|euler number")
        add("base","در مبنای|با پایه|base")
        add("differentiate","مشتق|derivative of")
        add("differentiate2","مشتق دوم|second derivative of")
        add("partialDiff","مشتق جزئی|partial derivative of")
        add("partialDiff2","مشتق دوم جزئی|مشتق جزئی دوم|second partial derivative of")
        add("wrt","نسبت به|with respect to")
        add("∫","انتگرال معین|integral of")
        add("∬","انتگرال دوگانه|double integral")
        add("∭","انتگرال سه گانه|triple integral")
        add("∮","انتگرال مسیر|line integral")
        add("∏","حاصلضرب|شروع حاصل ضرب")
        add("∑","شروع مجموع|سیگمای مجموع|summation of")
        add("from","کران پایین");add("to","کران بالا")
        add("′","پریم|prime");add("″","دو پریم|double prime")
        add("system","دستگاه معادلات|شروع دستگاه|system of equations")
        add("endMatrix","پایان دستگاه|پایان دستگاه معادلات|end system")
        add(";","معادله بعد|معادله دوم|رابطه بعد|next equation|سطر بعدی")
        add(",","ستون بعدی|خانه بعدی")
        add("∥","موازی");add("⊥","عمود بر")
        add("⇒","نتیجه می شود|implies")
        add("⊆","زیرمجموعه یا مساوی|subset of")
        add("∧","and logical");add("⇔","اگر و تنها اگر|if and only if")
        add("∝","متناسب با|proportional to")
        add("∠","زاویه");add("′","دقیقه قوسی");add("″","ثانیه قوسی")
        add("_","ساب اسکریپت|اندیس پایین|زیرنویس|sub")
        add("1","اولین عدد");add("≤","<=");add("≥",">=")
        add("ℤ","اعداد صحیح");add("ℚ","اعداد گویا")
        add("∇","گرادیان|gradient")
        add("mn","میلی نیوتن")
        add("kN","کیلو نیوتون");add("N","نیوتون")
        add("0.5","نیم");add("1 / 2","یک دوم");add("1 / 3","یک سوم")
        add("□","جای خالی|placeholder")
        add("(", "open paren");add(")", "close paren")
        add("(", "open parentheses");add(")", "close parentheses")
        add("→","به سمت");add("endScript","خروج از توان|خروج از اندیس")
        add("x","ایکس انگلیسی")
        add("∛","ریشه سوم|ریشه با فرجه سه")
        add("fourthRoot","ریشه چهارم|ریشه با فرجه چهار|fourth root of")
        add("nthRoot","ریشه با فرجه|ریشه از درجه|root of order")
        add("endRoot","خروج از رادیکال|پایان ریشه|پایان ریشه دوم")
        add("√","رادیکال باز|جذر عبارت|ریشه دوم از|root of")
        add("endScript","پایان زیرنویس|پایان زیر نویس|پایان توان و اندیس")
        add("x","ایکس لاتین");add("z","زد انگلیسی")
        add("i","آی لاتین");add("j","جی لاتین");add("P","پی بزرگ انگلیسی")
        add("ℂ","اعداد مختلط")
        add("∩","اشتراک مجموعه ها");add("∪","اجتماع مجموعه ها")
        add("∧","و منطقی");add("∨","یا منطقی")
        add("∫","انتگرال نامعین|integrate")
        add("∑","سیگمای جمع")
        add("ℝ","مجموعه اعداد حقیقی")
        add("abs","قدر مطلق از|قدر مطلق عبارت")
        add("θ","تیتا");add("Δ","تغییرات|دلتای بزرگ")
        add("endRoot","پایان رادیکال|پایان ریشه سوم")
        add("(","پرانتز باز کن");add(")","پرانتز را ببند|پرانتز ببند")
        add("x","متغیر ایکس")
        add("f","اف لاتین")
        add("+","علامت جمع")
        add("−","علامت تفریق|علامت منفی")
        add("°","درجه زاویه")
        add("x","ایکسِ|ایکس کوچک|ایکس لاتین|ای کس")
        add("y","وای کوچک|وای لاتین")
        add("=","مساویه با|مساویه|میشود|می شود|میشه|می شه|برابره با|برابره|مساوی است|برابر است")
        add("+","به علاوهٔ|به علاوۀ|به علاو ه|باضافه|به اضافۀ|به اضافه ی|جمع با")
        add("−","منهایِ|منهای ی|منفیِ")
        add("×","ضربدرِ|ضرب در عدد|ضرب درِ|ضربه در")
        add("÷","تقسیم بر عدد|تقسیم برِ")
        add("^","بتوان|به توانِ|به توان عدد")
        add("^ 2","توان دوم|مربع")
        add("^ 3","توان سوم")
        add("√","جذر عدد|جذرِ|رادیکالِ")
        add("(","باز پرانتز|پرانتز باز میشه")
        add(")","بسته پرانتز|پرانتز بسته میشه")
    }
    val units=setOf("mn","mN","Nm","MN","mL","km","kWh","rad","mol","ms","mm","cm","km","MPa","Pa","kPa","GPa","kN","kg","Hz")
    private val pieces=Regex("""\d+(?:[.٫]\d+)?|[a-zA-Z]+|[\p{L}\p{M}]+|>=|<=|!=|->|\S""")
    fun normalize(input:String)=input.replace('‌',' ').replace('ي','ی').replace('ك','ک')
        .map{if(it.isDigit())it.digitToInt().digitToChar() else it}.joinToString("").trim().replace(Regex("""\s+""")," ")
    fun dictation(input:String,custom:Map<String,String>):List<String>{
        val cleaned=normalize(input).trimEnd('.','،','؟','!','?')
            .replace(Regex("""^(?:لطفا(?:ً)? )?(?:بنویس |فرمول |رابطه |معادله |شروع فرمول )+"""),"")
            .replace(Regex(""" (?:پایان فرمول|را بنویس|رو بنویس|است)$"""),"")
            .replace(Regex("""(?<=\d) ممیز (?=\d)"""),".")
        return tokens(cleaned,custom).map{token->
            if(token.any{it in 'آ'..'ی'} && token !in setOf("در","و","سطر","اول","دوم","سوم","چهارم","پنجم","معادله"))"□" else token
        }
    }
    fun tokens(input:String,custom:Map<String,String> = emptyMap()):List<String>{
        require(input.length<=4096){"گفتار طولانی است؛ آن را بخش‌بندی کن"}
        val text=normalize(input).trimEnd('.','،','؟')
        val terms=pieces.findAll(text).map{it.value}.toList()
        val out=mutableListOf<String>()
        var i=0
        while(i<terms.size){
            val w=terms[i]
            if(w=="،" && terms.firstOrNull() !in listOf("ماتریس","matrix")){i++;continue}
            if(w=="و" && out.lastOrNull()==";"){i++;continue}
            if(w=="و" && out.lastOrNull()=="matrix"){i++;continue}
            if(w in setOf("frac","den","endFrac","endRoot","endScript","endAbs","endMatrix","when","approach","from","to","dx","dy","dz")){
                out.add(w);i++;continue
            }
            if(w=="پایان" && terms.getOrNull(i+1)=="ماتریس"){out.add("endMatrix");i+=2;continue}
            if(w in setOf("توان","اندیس") && terms.getOrNull(i+1)=="منفی" && terms.getOrNull(i-1)=="به"){
                out.add(if(w=="توان")"^" else "_");i++;continue
            }
            if(w=="شروع" && terms.getOrNull(i+1)=="ماتریس"){out.add("matrix");i+=2;continue}
            if(w in listOf("بزرگ","کوچک") && out.lastOrNull() in greek){
                val prev=out.last()
                out[out.lastIndex]=if(w=="بزرگ")prev.uppercase() else prev.lowercase()
                i++;continue
            }
            if(w in listOf("بزرگ","کوچک","capital","uppercase","lowercase") && out.lastOrNull()?.matches(Regex("[a-zA-Z]"))==true){
                out[out.lastIndex]=if(w in listOf("بزرگ","capital","uppercase"))out.last().uppercase() else out.last().lowercase()
                i++;continue
            }
            if(w=="انگلیسی" && out.lastOrNull()?.matches(Regex("[a-zA-Z]"))==true){i++;continue}
            if(w=="تغییر" || w=="فرمان"){out.add(w);i++;continue}
            val customKey=(minOf(8,terms.size-i) downTo 1).firstOrNull{k->terms.subList(i,i+k).joinToString(" ") in custom}
            if(customKey!=null){
                out.addAll(tokens(custom.getValue(terms.subList(i,i+customKey).joinToString(" "))))
                i+=customKey;continue
            }
            if(w=="در" && out.lastOrNull()?.toIntOrNull()!=null && out.getOrNull(out.size-2)=="matrix"){
                out.add("در");i++;continue
            }
            if(w in listOf("capital","uppercase","lowercase") && terms.getOrNull(i+1)?.matches(Regex("[a-zA-Z]"))==true){
                val letter=terms[i+1]
                out.add(if(w=="lowercase")letter.lowercase() else letter.uppercase())
                i+=2;continue
            }
            if(w in listOf("تا","to") && out.lastOrNull()=="from"){out.add("to");i++;continue}
            val key=(minOf(5,terms.size-i) downTo 1).firstOrNull{k->terms.subList(i,i+k).joinToString(" ").lowercase() in words}
            if(key!=null){
                out.addAll(words.getValue(terms.subList(i,i+key).joinToString(" ").lowercase()))
                i+=key;continue
            }
            if(w in numbers){
                var n=numbers.getValue(w).toLong()
                i++
                while(i<terms.size){
                    val and=terms[i] in listOf("و","and")
                    val next=numbers[terms.getOrNull(i+if(and)1 else 0)]?:break
                    if(next>=1000 && n in 1..999){n*=next;i++}
                    else if((and || w.first() in 'a'..'z') && n>=20 && next<n && n%10==0L){n+=next;i+=if(and)2 else 1}
                    else break
                }
                var value=n.toString()
                if(terms.getOrNull(i) in listOf("ممیز","point")){
                    val digits=StringBuilder()
                    var j=i+1
                    while(j<terms.size && numbers[terms[j]] in 0..9){digits.append(numbers[terms[j]]);j++}
                    if(digits.isNotEmpty()){value+="."+digits;i=j}
                }
                out.add(value);continue
            }
            if(w in listOf("big","capital","uppercase") && terms.getOrNull(i+1)?.length==1){out.add(terms[i+1].uppercase());i+=2;continue}
            val sup="⁰¹²³⁴⁵⁶⁷⁸⁹"
            val sub="₀₁₂₃₄₅₆₇₈₉"
            if(w.first() in sup+sub){
                val alphabet=if(w.first() in sup)sup else sub
                out.add(if(alphabet==sup)"^" else "_")
                val digits=StringBuilder()
                while(i<terms.size && terms[i].first() in alphabet)digits.append(alphabet.indexOf(terms[i++].first()))
                out.add(digits.toString());continue
            }
            out.add(w.replace('٫','.'))
            i++
        }
        if(out.firstOrNull()=="system" && out.getOrNull(1)=="معادله" && out.getOrNull(2)=="اول"){
            out.removeAt(1);out.removeAt(1)
        }
        if(out.firstOrNull()=="!" && out.size==2){out.removeAt(0);out.add("!")}
        if(out.firstOrNull()=="!" && out.size==2){out.removeAt(0);out.add("!")}
        require(out.size<=384){"حداکثر ۳۸۴ نماد"}
        return out
    }
    fun auto(text:String,custom:Map<String,String> = emptyMap()):Triple<String,Formula,String>?{
        if(text.length>4096)return null
        val marked=Regex("""(?:شروع فرمول|شروع رابطه|فرمول جدید)\s+(.+?)\s+پایان (?:فرمول|رابطه)""").find(text)
        val match=marked?.groups?.get(1)?:Regex("""(?<!\S)(?:ایکس|وای|[a-zA-Z]|[0-9۰-۹]+|رادیکال|سینوس|square root)(?:\s+[^،؛؟!\n]+?)(?=\s+را\s|[،؛؟!\n]|[.]?$)""").find(text)?.groups?.get(0)?:return null
        val parsed=runCatching{parse(tokens(match.value,custom))}.getOrNull()?:return null
        if(!parsed.complete || marked==null && parsed.tokens.none{it in listOf("^","_","=","×","÷","√","≤","≥","+","−")})return null
        if(marked==null && parsed.tokens.none{it.length==1 && it.first().isLetter()} && parsed.tokens.none{it in listOf("√","=","^")})return null
        val range=marked?.range?:match.range
        return Triple(text.take(range.first),parsed,text.drop(range.last+1))
    }
    fun parse(tokens:List<String>)=FormulaParser(tokens).read()
}
