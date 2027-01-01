package io.tiny.voice

import android.content.Context
import android.graphics.*
import android.view.*
import java.io.*
import java.util.zip.*

private data class Mark(val str:String,val left:Float,val y:Float,val scale:Float,val width:Float)
private class MathBox(val width:Float,val up:Float,val down:Float,val marks:List<Mark>){
    fun move(dx:Float,dy:Float)=marks.map{it.copy(left=it.left+dx,y=it.y+dy)}
}
internal class MathDrawing(val formula:Formula,val digits:Int=0){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{typeface=Typeface.SERIF}
    private fun glyph(text:String,s:Float):MathBox{
        val str=text.mathDigits(digits)
        paint.textSize=s
        val width=paint.measureText(str)
        return MathBox(width,s*.89f,s*.28f,listOf(Mark(str,0f,0f,s,width)))
    }
    private fun rule(x:Float,y:Float,width:Float,s:Float)=Mark("",x,y,s,width)
    private fun line(parts:List<MathBox>):MathBox{
        var x=0f
        val marks=parts.flatMap{p->p.move(x,0f).also{x+=p.width}}
        return MathBox(x,parts.maxOfOrNull{it.up}?:0f,parts.maxOfOrNull{it.down}?:0f,marks)
    }
    private fun layout(n:MathNode,s:Float):MathBox{
        val v=n.value
        val small=(s*.72f).coerceAtLeast(9f)
        fun child(i:Int,size:Float=s)=layout(n.parts[i],size)
        fun symbol(value:String)=glyph(value,s)
        fun raised(base:MathBox,arg:MathBox,upper:Boolean):MathBox{
            val dy=if(upper)-base.up*.75f else base.down+arg.up*.5f
            return MathBox(base.width+arg.width,maxOf(base.up,arg.up-dy),maxOf(base.down,arg.down+dy),base.marks+arg.move(base.width,dy))
        }
        return when(n.kind){
            "row"->line(n.parts.mapIndexed{i,k->
                val before=n.parts.getOrNull(i-1)
                val gap=k.value in MathSpeech.units || k.value in listOf("dx","dy") || before?.kind=="bounds"
                val box=layout(k,s)
                if(gap)line(listOf(symbol(" "),box)) else box
            })
            "op"->symbol(" $v ")
            "rootN"->{
                val rad=child(0)
                val degree=child(1,small)
                val left=degree.width+s*.6f
                val y=-rad.up-s*.08f
                val w=left+rad.width+3
                MathBox(w,maxOf(-y+s*.1f,degree.up+s*.5f),rad.down,rad.move(left,0f)+symbol("√").move(degree.width,0f)+degree.move(0f,-s*.5f)+rule(left-2,y,w-left+2,s))
            }
            "postfix"->line(listOf(child(0),symbol(v)))
            "logbase"->line(listOf(raised(symbol("log"),child(1,small),false),symbol("("),child(0),symbol(")")))
            "group"->line(listOf(symbol(v.take(1)),child(0),symbol(v.takeLast(1))))
            "signed"->line(listOf(symbol(v),child(0)))
            "script"->raised(child(0),child(1,small),v=="^")
            "frac"->{
                val top=child(0,maxOf(s*.88f,10f))
                val bottom=child(1,maxOf(s*.88f,10f))
                val w=maxOf(top.width,bottom.width)+s*.45f
                val y=-s*.25f
                val dy=y-top.down-s*.12f
                val by=y+bottom.up+s*.12f
                MathBox(w,top.up-dy,bottom.down+by,top.move((w-top.width)/2,dy)+bottom.move((w-bottom.width)/2,by)+rule(2f,y,w-4,s))
            }
            "function"->{
                val arg=child(0)
                when(v){
                    "√","∛"->{
                        val start=s*.74f
                        val y=-arg.up-s*.08f
                        val w=start+arg.width+3
                        val radical=if(v=="√")"√" else "∛"
                        MathBox(w,-y+s*.1f,arg.down,arg.move(start,0f)+symbol(radical).marks+rule(start-2,y,w-start+2,s))
                    }
                    "abs"->line(listOf(symbol("|"),arg,symbol("|")))
                    "vec"->MathBox(arg.width,arg.up+s*.45f,arg.down,arg.marks+glyph("→",small).move(0f,-arg.up))
                    else->{
                        val label=if(n.parts.size==2)raised(symbol(v),child(1,small),true) else symbol(v)
                        if(n.parts[0].kind=="group")line(listOf(label,arg)) else line(listOf(label,symbol("("),arg,symbol(")")))
                    }
                }
            }
            "bounds","limit"->{
                val sign=symbol(if(n.kind=="limit")"lim" else v)
                val low=if(n.kind=="limit")line(listOf(child(0,small),glyph("→",small),child(1,small))) else child(0,small)
                val high=if(n.kind=="bounds")child(1,small) else line(emptyList())
                val w=maxOf(sign.width,low.width,high.width)
                val base=MathBox(w,sign.up+high.up+high.down,sign.down+low.up+low.down,sign.move((w-sign.width)/2,0f)+
                    low.move((w-low.width)/2,sign.down+low.up)+high.move((w-high.width)/2,-sign.up-high.down))
                if(n.kind=="limit")line(listOf(base,child(2))) else base
            }
            "matrix"->{
                val rows=n.parts.map{row->row.parts.map{layout(it,s)}}
                val widths=List(rows.maxOfOrNull{it.size}?:0){i->rows.maxOf{it.getOrNull(i)?.width?:0f}+s*.65f}
                val height=rows.sumOf{(it.maxOf{c->c.up}+it.maxOf{c->c.down}+s*.25f).toDouble()}.toFloat()
                var y=-height/2
                val marks=mutableListOf<Mark>()
                rows.forEach{row->
                    y+=row.maxOf{it.up}
                    var x=0f
                    row.forEachIndexed{i,cell->marks.addAll(cell.move(x+(widths[i]-cell.width)/2,y));x+=widths[i]}
                    y+=row.maxOf{it.down}+s*.25f
                }
                line(listOf(glyph(if(v=="system")"{" else "[",maxOf(s,height*.85f)),MathBox(widths.sum(),height/2,height/2,marks),glyph(if(v=="system")"" else "]",maxOf(s,height*.85f))))
            }
            else->symbol(v)
        }
    }
    private val box=layout(formula.root,36f)
    val width=kotlin.math.ceil(box.width).toInt()+32
    val height=kotlin.math.ceil(box.up+box.down).toInt()+24
    private val shapes=box.move(16f,box.up+12f)
    fun draw(c:Canvas,color:Int){
        paint.color=color
        shapes.forEach{m->
            if(m.str.isEmpty()){
                paint.strokeWidth=m.scale*.045f
                c.drawLine(m.left,m.y,m.left+m.width,m.y,paint)
            }else{
                paint.textSize=m.scale
                c.drawText(m.str,m.left,m.y,paint)
            }
        }
    }
    fun svg()=buildString{
        append("""<svg xmlns="http://www.w3.org/2000/svg" width="$width" height="$height" viewBox="0 0 $width $height">""")
        shapes.forEach{m->
            if(m.str.isEmpty())append("""<path d="M${m.left} ${m.y}h${m.width}" stroke="black" stroke-width="${m.scale*.045f}"/>""")
            else append("""<text xml:space="preserve" font-family="serif" x="${m.left}" y="${m.y}" font-size="${m.scale}">${m.str.xmlText()}</text>""")
        }
        append("</svg>")
    }
    fun png(out:OutputStream){
        require(width<=8192 && height<=4096 && width.toLong()*height<4500000){"برای این ابعاد SVG را انتخاب کن"}
        val image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
        try{
            draw(Canvas(image),Color.BLACK)
            check(image.compress(Bitmap.CompressFormat.PNG,100,out))
        }finally{image.recycle()}
    }
}
internal class MathPreview(c:Context):View(c){
    var drawing:MathDrawing?=null
    var ink=Color.BLACK
    var zoom=1f
    override fun onMeasure(w:Int,h:Int){
        val d=drawing
        setMeasuredDimension(maxOf(MeasureSpec.getSize(w),((d?.width?:1)*zoom).toInt()),resolveSize(((d?.height?:1)*zoom).toInt(),h))
    }
    override fun onDraw(canvas:Canvas){
        val d=drawing?:return
        val scale=minOf(zoom,height.toFloat()/d.height)
        canvas.save()
        canvas.translate((width-d.width*scale)/2,(height-d.height*scale)/2)
        canvas.scale(scale,scale)
        d.draw(canvas,ink)
        canvas.restore()
    }
}
internal fun formulaDocx(out:OutputStream,omml:String,number:Int?){
    ZipOutputStream(out).use{zip->
        fun part(path:String,xml:String){zip.putNextEntry(ZipEntry(path));zip.write(xml.toByteArray());zip.closeEntry()}
        part("[Content_Types].xml","""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""")
        part("_rels/.rels","""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
        val tag=if(number==null)"" else "<w:r><w:t xml:space=\"preserve\">    ($number)</w:t></w:r>"
        part("word/document.xml","""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:pPr><w:jc w:val="center"/></w:pPr>$omml$tag</w:p></w:body></w:document>""")
    }
}
