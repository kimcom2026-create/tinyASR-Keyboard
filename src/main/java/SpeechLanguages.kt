package io.tiny.voice

import android.app.Activity
import android.content.Context

// The native engine expects an index local to the model, never a menu position.
internal data class SpeechLanguage(val model:String,val code:String,val index:Int){
    val label:String get()=when{
        code=="auto" && model!=BASE->"خودکار · "+model.split("-").joinToString("، "){languageName(it)}
        model!=BASE && (code=="fa" || code=="en")->languageName(code)+" · "+model
        else->languageName(code)
    }
}

private const val ENABLED_MODELS="enabledSpeechModels"
internal fun Context.activeModels():Set<String>{
    // Older versions saved only the selected model. Preserve it on upgrade.
    val extra=prefs.getStringSet(ENABLED_MODELS,null)?:setOf(pack())
    return linkedSetOf(BASE).apply{
        addAll(extra.filter{it!=BASE && modelFile(it).isFile && codes(it).isNotEmpty()}.sorted())
    }
}

internal fun Context.currentLanguage():SpeechLanguage{
    val model=pack()
    val list=codes(model)
    val index=choice("lang")
    return if(index in list.indices)SpeechLanguage(model,list[index],index)
        else SpeechLanguage(BASE,"fa",0)
}

internal fun Context.speechLanguages(extra:String?=null):List<SpeechLanguage>{
    val models=activeModels().toMutableSet()
    if(extra!=null && modelFile(extra).isFile)models.add(extra)
    val options=models.flatMap{model->codes(model).mapIndexed{i,code->SpeechLanguage(model,code,i)}}
    return options.sortedBy{it.code=="auto"}
}

internal fun Context.selectLanguage(next:SpeechLanguage){
    val old=currentLanguage()
    if(old==next)return
    if(next.model!=BASE && next.model !in activeModels()){message("مدل روی گوشی نیست");return}
    val edit=prefs.edit().putString("pack",next.model).putInt("lang",next.index)
    if(next.model!=old.model){
        // Keep each model's translation settings without applying them to unrelated languages.
        edit.putInt("output."+old.model,choice("translateMode"))
            .putString("destination."+old.model,target())
            .putInt("translateMode",choice("output."+next.model))
            .putString("translateTo",prefs.getString("destination."+next.model,"fa"))
    }
    edit.apply()
}

internal fun Context.setModelEnabled(name:String,enabled:Boolean){
    if(name==BASE)return
    val models=activeModels().toMutableSet()
    if(enabled){
        if(!modelFile(name).isFile || codes(name).isEmpty())return
        models.add(name)
    }else{
        models.remove(name)
        if(pack()==name)selectLanguage(SpeechLanguage(BASE,"fa",0))
    }
    prefs.edit().putStringSet(ENABLED_MODELS,models).apply()
}

internal fun Activity.chooseSpeech(after:()->Unit){
    val options=speechLanguages()
    choose("زبان گفتار",options.map{it.label},options.indexOf(currentLanguage())){i->
        selectLanguage(options[i])
        after()
    }
}
