package io.tiny.voice

internal val mathFormats=listOf("Unicode","خطی","LaTeX","LaTeX نمایشی","MathML","Word · OMML","PNG","SVG")
internal fun String.xmlText()=replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;")
internal fun String.mathDigits(mode:Int)=map{if(!it.isDigit())it else when(mode){
    1->'۰'+it.digitToInt()
    2->'٠'+it.digitToInt()
    else->it.digitToInt().digitToChar()
}}.joinToString("")

internal object FormulaFormats{
    private val latex=mapOf("⊆" to "subseteq","∝" to "propto","∥" to "parallel","⊥" to "perp","⇔" to "Leftrightarrow","∬" to "iint","∭" to "iiint","∮" to "oint","∠" to "angle","×" to "times","÷" to "div","±" to "pm","≤" to "le","≥" to "ge","≠" to "ne","≈" to "approx","∑" to "sum","∫" to "int","∏" to "prod","∞" to "infty","∇" to "nabla","→" to "to","∂" to "partial","·" to "cdot","∈" to "in","∉" to "notin","∪" to "cup","∩" to "cap","⊂" to "subset","∀" to "forall","∃" to "exists","∧" to "land","∨" to "lor","⇒" to "Rightarrow","∅" to "emptyset","Δ" to "Delta","Ω" to "Omega","Σ" to "Sigma","%" to "%","{" to "{","}" to "}")
    fun glyph(v:String):String{
        val idx=MathSpeech.greek.indexOf(v)
        val code=if(idx>=0)MathSpeech.greekNames[idx] else latex[v]
        return when{
            v=="ℤ"->"\\mathbb{Z}"
            v=="ℚ"->"\\mathbb{Q}"
            v=="ℂ"->"\\mathbb{C}"
            v=="−"->"-"
            v=="″"->"''"
            v=="′"->"'"
            v=="°"->"^{\\circ}"
            v=="ℝ"->"\\mathbb{R}"
            v=="ℕ"->"\\mathbb{N}"
            v in MathSpeech.units->"\\mathrm{$v}"
            code!=null->"\\$code"
            else->v
        }
    }
    private fun script(s:String,mark:String):String{
        val normal="0123456789+−()"
        val alphabet=if(mark=="^")"⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁽⁾" else "₀₁₂₃₄₅₆₇₈₉₊₋₍₎"
        return if(s.isNotEmpty() && s.all{it in normal})s.map{alphabet[normal.indexOf(it)]}.joinToString("")
        else if(s.length==1 && mark=="_")"_$s" else "$mark($s)"
    }
    fun output(formula:Formula,format:Int,digits:Int=0,product:Int=0):String{
        require(formula.complete){"ابتدا ساختار را تکمیل کن"}
        val root=formula.root
        return when(format){
            0->linear(root,0,product).mathDigits(digits)
            1->linear(root,1,product)
            2->linear(root,2,product)
            3->"\\["+linear(root,2,product)+"\\]"
            4->"""<math xmlns="http://www.w3.org/1998/Math/MathML" dir="ltr">"""+xml(root,false)+"</math>"
            5->"""<m:oMath xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math">"""+xml(root,true)+"</m:oMath>"
            else->linear(root,0,product).mathDigits(digits)
        }
    }
    private fun linear(node:MathNode,f:Int,product:Int):String{
        val v=node.value
        val tex=f==2
        val children=node.parts.map{linear(it,f,product)}
        val a=children.getOrElse(0){""}
        val b=children.getOrElse(1){""}
        fun grouped(s:String)=if(s.length==1 || s.toDoubleOrNull()!=null || s.startsWith("(") && s.endsWith(")") && s.dropLast(1).runningFold(0){n,c->n+when(c){'('->1;')'->-1;else->0}}.drop(1).none{it==0})s else "($s)"
        fun power(mark:String,s:String)=when(f){
            0->script(s,mark)
            1->mark+grouped(s)
            else->"$mark{$s}"
        }
        fun symbol(s:String)=when(f){
            1->when(s){"−"->"-";"×","·"->"*";"÷"->"/";else->s}
            2->glyph(s)
            else->s
        }
        return when(node.kind){
            "row"->buildString{
                node.parts.forEachIndexed{i,n->
                    val prev=node.parts.getOrNull(i-1)
                    if(prev!=null && prev.kind !in listOf("op","sign") && n.kind !in listOf("op","sign") && n.value !in listOf("!","°","%","‰","′")){
                        val unit=n.value in MathSpeech.units || n.value in listOf("m","s","N") && prev.value.firstOrNull()?.isDigit()==true ||
                            n.kind=="script" && n.parts.first().value in MathSpeech.units
                        append(when{
                            prev.kind=="frac" && !tex && f==0->" · "
                            unit->if(tex)"\\," else " "
                            n.value in listOf("dx","dy") || prev.kind in listOf("bounds","limit") || prev.value=="∫"->" "
                            f==1->"*"
                            product>0->symbol(listOf("","×","·","*")[product]).let{if(tex)"$it " else " $it "}
                            tex && lastOrNull()?.isLetter()==true && this.contains('\\')->" "
                            else->""
                        })
                    }
                    append(children[i])
                }
            }.trim()
            "postfix"->a+symbol(v)
            "rootN"->if(tex)"\\sqrt[$b]{$a}" else when{
                f==0 && b=="4"->"∜($a)"
                else->"root($b,$a)"
            }
            "logbase"->(if(tex)"\\log" else "log")+power("_",b)+"("+a+")"
            "group"->symbol(v.take(1))+a+symbol(v.takeLast(1))
            "op"->if(v==",")", " else if(tex)symbol(v)+(if(symbol(v).startsWith("\\"))" " else "") else " "+symbol(v)+" "
            "sign"->symbol(v)
            "signed"->symbol(v)+a
            "frac"->if(tex)"\\frac{$a}{$b}" else grouped(a)+"/"+grouped(b)
            "script"->(if(node.parts[0].kind=="frac" && !tex)"($a)" else a)+power(v,b)
            "bounds"->symbol(v)+power("_",a)+power("^",b)
            "limit"->(if(tex)"\\lim_{"+a+"\\to "+b+"}" else "lim($a→$b)")+" "+children[2]
            "function"->when(v){
                "√","∛"->if(tex)(if(v=="√")"\\sqrt" else "\\sqrt[3]")+"{$a}" else (if(f==1)if(v=="√")"sqrt" else "cbrt" else v)+if(node.parts[0].kind=="group")a else "($a)"
                "abs"->"|$a|"
                "vec"->if(tex)"\\vec{$a}" else "vec($a)"
                else->(if(tex)"\\$v" else v)+(if(children.size>1)power("^",b) else "")+if(node.parts[0].kind=="group")a else "($a)"
            }
            "cells"->children.joinToString(if(tex)" & " else ", ")
            "matrix"->if(v=="system") (if(tex)"\\begin{cases}"+children.joinToString(" \\\\ ")+"\\end{cases}" else children.joinToString(" ; ","{ "," }")) else if(tex)"\\begin{bmatrix}"+children.joinToString(" \\\\ ")+"\\end{bmatrix}" else children.joinToString("; ","[","]")
            else->symbol(v)
        }
    }
    private fun xml(n:MathNode,word:Boolean):String{
        val v=n.value
        val kids=n.parts.map{xml(it,word)}
        val a=kids.getOrElse(0){""}
        val b=kids.getOrElse(1){""}
        fun leaf(value:String):String{
            val s=value.xmlText()
            val tag=when{value.firstOrNull()?.isDigit()==true->"mn";value.firstOrNull()?.isLetter()==true->"mi";else->"mo"}
            return if(word)"<m:r><m:t>$s</m:t></m:r>" else "<$tag>$s</$tag>"
        }
        fun wrap(tag:String,body:String)="<$tag>$body</$tag>"
        fun row(s:String)=if(word)s else wrap("mrow",s)
        fun script(base:String,arg:String,top:Boolean):String{
            val type=if(top)"sup" else "sub"
            return if(word)wrap(if(top)"m:sSup" else "m:sSub",wrap("m:e",base)+wrap("m:$type",arg))
                else wrap("m$type",base+arg)
        }
        return when(n.kind){
            "row"->row(kids.joinToString(""))
            "postfix"->row(a+leaf(v))
            "rootN"->if(word)wrap("m:rad",wrap("m:deg",b)+wrap("m:e",a)) else wrap("mroot",a+b)
            "logbase"->row(script(leaf("log"),b,false)+leaf("(")+a+leaf(")"))
            "group"->row(leaf(v.take(1))+a+leaf(v.takeLast(1)))
            "signed"->row(leaf(v)+a)
            "frac"->if(word)wrap("m:f",wrap("m:num",a)+wrap("m:den",b)) else wrap("mfrac",a+b)
            "script"->if(n.parts[0].kind=="script" && n.parts[0].value!=v){
                val inner=n.parts[0]
                val base=xml(inner.parts[0],word)
                val first=xml(inner.parts[1],word)
                val low=if(v=="_")b else first
                val high=if(v=="^")b else first
                if(word)wrap("m:sSubSup",wrap("m:e",base)+wrap("m:sub",low)+wrap("m:sup",high))
                else wrap("msubsup",base+low+high)
            }else script(a,b,v=="^")
            "bounds"->if(word)wrap("m:sSubSup",wrap("m:e",leaf(v))+wrap("m:sub",a)+wrap("m:sup",b)) else wrap("munderover",leaf(v)+a+b)
            "limit"->row(script(leaf("lim"),row(a+leaf("→")+b),false)+kids[2])
            "function"->when(v){
                "√","∛"->if(word)wrap("m:rad",(if(v=="√")"""<m:radPr><m:degHide m:val="1"/></m:radPr>""" else "")+wrap("m:deg",if(v=="∛")leaf("3") else "")+wrap("m:e",a))
                    else if(v=="√")wrap("msqrt",a) else wrap("mroot",a+leaf("3"))
                "abs"->row(leaf("|")+a+leaf("|"))
                "vec"->if(word)wrap("m:acc","""<m:accPr><m:chr m:val="⃗"/></m:accPr>"""+wrap("m:e",a)) else wrap("mover",a+leaf("→"))
                else->row((if(b.isBlank())leaf(v) else script(leaf(v),b,true))+if(n.parts.first().kind=="group")a else leaf("(")+a+leaf(")"))
            }
            "matrix"->row(leaf(if(v=="system")"{" else "[")+wrap(if(word)"m:m" else "mtable",kids.joinToString(""))+if(v=="system")"" else leaf("]"))
            "cells"->wrap(if(word)"m:mr" else "mtr",kids.joinToString(""){wrap(if(word)"m:e" else "mtd",it)})
            else->leaf(v)
        }
    }
}
