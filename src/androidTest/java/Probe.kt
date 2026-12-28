package io.tiny.voice
import android.app.Instrumentation
import android.os.*
import android.content.Intent
import android.view.inputmethod.*
import android.widget.EditText
import java.nio.*

class Probe:Instrumentation(){
 override fun onCreate(arguments:Bundle?){super.onCreate(arguments);start()}
 override fun onStart(){
  val out=StringBuilder()
  try{
   val now=SystemClock.elapsedRealtime()
   val dir=Native.prepare(targetContext)
   out.appendLine("prep="+(SystemClock.elapsedRealtime()-now))
   for(sample in listOf("en","fa","fa2")){
    if(sample+".raw" !in context.assets.list("")!!)continue
    val raw=context.assets.open(sample+".raw").readBytes()
    for(lang in listOf(if(sample.startsWith("fa"))0 else 1,2)){
     val t=SystemClock.elapsedRealtime()
     check(Native.start(dir,lang))
     val loaded=SystemClock.elapsedRealtime()-t
     val meta=IntArray(2)
     val pcm=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
     val block=ShortArray(2048)
     var first=-1L
     var quiet=0
     while(pcm.hasRemaining()){
      val n=minOf(block.size,pcm.remaining())
      pcm.get(block,0,n)
      val txt=Native.step(block,n,false,meta)!!
      if(txt.isNotBlank()&&first<0)first=SystemClock.elapsedRealtime()-t
     }
     block.fill(0)
     for(i in 1..36){Native.step(block,block.size,false,meta);if(meta[0]>=3000){quiet=i*128;break}}
     val text=Native.step(block,0,true,meta)
     Native.close()
     out.appendLine("$sample mode=$lang detected=${meta[1]} load=$loaded first=$first silence=$quiet total=${SystemClock.elapsedRealtime()-t} $text")
    }
   }
   for(sample in listOf("long-en","fa")){
   val speech=context.assets.open("$sample.raw").use{it.readBytes()}
   val audio=ByteBuffer.wrap(speech).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
   val phrase=ShortArray(audio.remaining()+16000)
   audio.get(phrase,0,audio.remaining())
   check(Native.start(dir,if(sample=="fa")0 else 1))
   val stats=IntArray(2)
   var live=""
   repeat(if(sample=="fa")14 else 1){
    for(offset in phrase.indices step 2048){
     val part=phrase.copyOfRange(offset,minOf(offset+2048,phrase.size))
     live=Native.step(part,part.size,false,stats)!!
    }
   }
   val formatted=Native.step(ShortArray(2048),0,true,stats)!!
   Native.close()
   out.appendLine("$sample chars=${formatted.length} lines=${formatted.lines().size}")
   check(formatted.length>=300 && '\n' in formatted)
   runOnMainSync{
    val field=EditText(android.view.ContextThemeWrapper(targetContext,android.R.style.Theme_Material_Light))
    for(finalOnly in listOf(false,true)){
     field.setText("")
     val writer=Writer(field.onCreateInputConnection(EditorInfo())!!,finalOnly){}
     check(writer.put(live,false))
     check(writer.put(formatted,true))
     check(field.text.toString()==formatted)
    }
   }
   }
   var error:Throwable?=null
   runOnMainSync{
    try{
     for((dark,stage) in listOf(true to Stage.LIVE,true to Stage.READY,false to Stage.LIVE,false to Stage.ENDING)){
        val png=preview(targetContext,dark,stage)
        for(chunk in png.chunked(8000))sendStatus(1,Bundle().apply{putString("stream","\nPNG-$dark-$stage $chunk\n")})
     }
    val field=EditText(android.view.ContextThemeWrapper(targetContext,android.R.style.Theme_Material_Light))
    for(mode in 0..3){
     field.setText("سلام");field.setSelection(4)
     val base=field.onCreateInputConnection(EditorInfo())!!
     val ic=if(mode<2)base else object:InputConnectionWrapper(base,false){
       override fun setComposingText(text:CharSequence?,newCursorPosition:Int)=if(mode==2) false else super.setComposingText(text,newCursorPosition)
       override fun setComposingRegion(start:Int,end:Int)=false
     }
     var preview=""
     val w=Writer(ic,mode==1){preview=it}
     w.put("دنی",false);w.put("دنیا",false)
     out.append("mode=$mode partial=${field.text} preview=$preview ")
     w.put("دنیا!",true);out.appendLine("final=${field.text}")
     check(field.text.toString()=="سلام دنیا!")
     if(mode>=2)check(preview=="دنیا")
    }
    editingChecks(field)
    out.appendLine("All editing checks passed")
    }catch(t:Throwable){error=t}
   }
   error?.let{throw it}
   finish(-1,Bundle().apply{putString("stream",out.toString())})
  }catch(t:Throwable){finish(0,Bundle().apply{putString("stream",out.toString()+t.stackTraceToString())})}
 }
}
