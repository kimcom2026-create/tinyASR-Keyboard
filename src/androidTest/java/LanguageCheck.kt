package io.tiny.voice

import android.app.Instrumentation
import android.content.*
import android.text.InputType

internal fun Instrumentation.checkLanguages():String{
    val c=targetContext
    val tmp="probe_"+java.util.UUID.randomUUID()
    val test=object:ContextWrapper(c){
        override fun getSharedPreferences(name:String,mode:Int)=c.getSharedPreferences(tmp,mode)
    }
    try{
        check(!allowsDictation(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
        check(!allowsDictation(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD))
        check(allowsDictation(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        check(searchKey("كـره‌اي")==searchKey("کره ای"))
        check(test.speechLanguages().map{it.code}==listOf("fa","en","auto"))
        if(!c.modelFile("ko").isFile)return "Base languages only. No ko installed."
        val spec=c.modelSpec("ko","ko")
        val codes=checkNotNull(Native.segment(spec,ShortArray(0)))
        check("ko" in codes.split(","))
        check(c.codes("ko").contains("ko"))
        test.prefs.edit().putString("codes.ko",codes).putInt("lang",1).putInt("translateMode",2).apply()
        test.setModelEnabled("ko",true)
        val options=test.speechLanguages()
        check(options.map{it.code}==listOf("fa","en","ko","auto"))
        check(test.sourceCode()=="en" && test.choice("translateMode")==2)
        test.selectLanguage(options[2])
        check(test.pack()=="ko" && test.sourceCode()=="ko" && test.choice("lang")==0)
        check(Native.start(spec,0))
        try{
            val samples=ShortArray(2048)
            check(Native.step(samples,samples.size,false,IntArray(2))!=null)
            check(Native.step(samples,0,true,IntArray(2))!=null)
        }finally{Native.close()}
        test.selectLanguage(options.last())
        check(test.pack()==BASE && test.choice("lang")==2 && test.choice("translateMode")==2)
        test.selectLanguage(options[2])
        test.setModelEnabled("ko",false)
        check(test.sourceCode()=="fa" && test.pack()==BASE && test.modelFile("ko").isFile)
        check(test.speechLanguages().map{it.code}==listOf("fa","en","auto"))
        return "Passed model routes, ko load + silence, translation persistence, password restrictions and search"
    }finally{c.deleteSharedPreferences(tmp)}
}
