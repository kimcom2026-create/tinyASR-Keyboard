package io.tiny.voice

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.PixelFormat
import android.os.*
import android.provider.Settings
import android.view.*
import android.view.accessibility.*
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import kotlin.math.*

class FloatingMic:AccessibilityService(){
    private val windowsManager by lazy{getSystemService(WindowManager::class.java)}
    private val main=Handler(Looper.getMainLooper())
    private val observer=object:ContentObserver(main){
        override fun onChange(selfChange:Boolean)=refresh()
    }
    private var button:ImageView?=null
    private var connected=false
    private val params by lazy{
        WindowManager.LayoutParams(dp(46),dp(46),WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT).apply{gravity=Gravity.TOP or Gravity.LEFT}
    }
    override fun onServiceConnected(){
        connected=true
        contentResolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.DEFAULT_INPUT_METHOD),false,observer)
        refresh()
    }
    private fun reposition(){
        val d=resources.displayMetrics
        params.x=(prefs.getFloat("micX",0.95f)*(d.widthPixels-params.width)).roundToInt()
        params.y=(prefs.getFloat("micY",0.52f)*(d.heightPixels-params.height)).roundToInt()
        button?.let{windowsManager.updateViewLayout(it,params)}
    }
    private fun refresh(){
        if(!connected)return
        val current=Settings.Secure.getString(contentResolver,Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
        val show=!current.startsWith("$packageName/") && !getSystemService(KeyguardManager::class.java).isKeyguardLocked &&
            windows.any{it.type==AccessibilityWindowInfo.TYPE_INPUT_METHOD}
        if(!show){hide();return}
        if(button!=null)return
        reposition()
        val mic=ImageView(this).apply{
            setImageResource(R.drawable.mic)
            contentDescription="برگشت به کیبورد صوتی"
            setPadding(dp(3),dp(3),dp(3),dp(3))
            setOnClickListener{
                val manager=getSystemService(InputMethodManager::class.java)
                val target=manager.enabledInputMethodList.firstOrNull{it.packageName==packageName}
                if(target==null)message("ابتدا کیبورد tinyASR را فعال کنید.")
                else if(Build.VERSION.SDK_INT<30 || !runCatching{softKeyboardController.switchToInputMethod(target.id)}.getOrDefault(false))
                    manager.showInputMethodPicker()
            }
        }
        var x=0f
        var y=0f
        var ox=0
        var oy=0
        var drag=false
        val slop=ViewConfiguration.get(this).scaledTouchSlop
        mic.setOnTouchListener{v,e->
            when(e.actionMasked){
                MotionEvent.ACTION_DOWN->{x=e.rawX;y=e.rawY;ox=params.x;oy=params.y;drag=false}
                MotionEvent.ACTION_MOVE->{
                    val dx=e.rawX-x
                    val dy=e.rawY-y
                    if(hypot(dx,dy)>slop)drag=true
                    if(drag){
                        val d=resources.displayMetrics
                        params.x=(ox+dx).roundToInt().coerceIn(0,d.widthPixels-params.width)
                        params.y=(oy+dy).roundToInt().coerceIn(0,d.heightPixels-params.height)
                        windowsManager.updateViewLayout(v,params)
                    }
                }
                MotionEvent.ACTION_UP->if(!drag)v.performClick() else{
                    val d=resources.displayMetrics
                    prefs.edit().putFloat("micX",params.x.toFloat()/(d.widthPixels-params.width))
                        .putFloat("micY",params.y.toFloat()/(d.heightPixels-params.height)).apply()
                }
            }
            true
        }
        if(runCatching{windowsManager.addView(mic,params)}.isSuccess)button=mic
    }
    override fun onAccessibilityEvent(event:AccessibilityEvent?){refresh()}
    override fun onConfigurationChanged(config:Configuration){super.onConfigurationChanged(config);reposition()}
    private fun hide(){button?.let{windowsManager.removeView(it)};button=null}
    override fun onInterrupt(){hide()}
    override fun onDestroy(){
        connected=false
        contentResolver.unregisterContentObserver(observer)
        hide()
        super.onDestroy()
    }
}
