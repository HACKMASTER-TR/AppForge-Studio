package com.appforge.pythonruntime

import android.app.Activity
import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform

/** Fixed acceptance fixture only; normal in-process Python startup, not the isolated worker.
 * Persist only fixed stage names and exception class, never user project contents. */
class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("r548-normal-probe", MODE_PRIVATE) }
    private lateinit var output:TextView
    private lateinit var retry:Button
    private var running=false
    private fun checkpoint(stage:String) {
        check(prefs.edit().putString("stage",stage).commit()){"TRACE_WRITE_FAILED"}
    }
    private fun report():String=buildString{
        appendLine("=== R548 NORMAL PYTHON DIAGNOSTIC ===")
        appendLine("DEVICE="+Build.MODEL)
        appendLine("SDK="+Build.VERSION.SDK_INT)
        appendLine("PYTHON_LAST_STAGE="+prefs.getString("stage","NOT_STARTED"))
        val start=prefs.getLong("started",0L)
        if(Build.VERSION.SDK_INT>=30 && start>0L){
            val exit=runCatching{
                getSystemService(ActivityManager::class.java)
                    ?.getHistoricalProcessExitReasons(packageName,0,16)
                    ?.firstOrNull{it.processName==packageName && it.timestamp>=start}
            }.getOrNull()
            if(exit!=null)appendLine("PREVIOUS_PROCESS_EXIT="+exit.reason+" STATUS="+exit.status)
            else appendLine("PREVIOUS_PROCESS_EXIT=NO_MATCHING_RECORD")
        }
        appendLine("PRODUCTION_ACTIVATION=NO")
    }
    private fun refresh(){output.text=report()}
    private fun copy(){
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("R548 Python",report()))
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        val root=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(7,16,31))
        }
        val scroll=ScrollView(this)
        val panel=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(24,24,24,24)}
        scroll.addView(panel)
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        val edit=EditText(this).apply{hint="Klavye testi";setSingleLine(true);setTextColor(Color.WHITE);setHintTextColor(Color.LTGRAY)}
        panel.addView(edit)
        retry=Button(this).apply{text="Python testini başlat / yeniden dene";setOnClickListener{startProbe()}}
        panel.addView(retry)
        panel.addView(Button(this).apply{text="Raporu kopyala";setOnClickListener{refresh();copy()}})
        output=TextView(this).apply{setTextColor(Color.WHITE);setTextIsSelectable(true)}
        panel.addView(output)
        if(Build.VERSION.SDK_INT>=30){
            window.setDecorFitsSystemWindows(false)
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            root.setOnApplyWindowInsetsListener{v,i->
                val bars=i.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.mandatorySystemGestures())
                val ime=i.getInsets(WindowInsets.Type.ime())
                v.setPadding(maxOf(bars.left,ime.left),maxOf(bars.top,ime.top),maxOf(bars.right,ime.right),maxOf(bars.bottom,ime.bottom))
                i
            }
        }
        setContentView(root)
        // PhoneWindow has no DecorView before content installation on some devices.
        root.post{
            if(Build.VERSION.SDK_INT>=30 && root.isAttachedToWindow){
                root.windowInsetsController?.show(WindowInsets.Type.systemBars())
            }
            root.requestApplyInsets()
        }
        refresh()
        // The first launch runs automatically like the normal template. A
        // subsequent launch preserves evidence instead of looping on a crash.
        if(prefs.getString("stage",null)==null)root.post{startProbe()}
    }
    private fun startProbe(){
        if(running)return
        running=true;retry.isEnabled=false
        check(prefs.edit().putLong("started",System.currentTimeMillis()).putString("stage","ACTIVITY_PASS").commit())
        Thread({
            try{
                checkpoint("PYTHON_CLASS_BEGIN")
                val started=Python.isStarted()
                checkpoint("PYTHON_START_BEGIN")
                if(!started)Python.start(AndroidPlatform(applicationContext))
                check(Python.isStarted())
                checkpoint("PYTHON_MODULE_BEGIN")
                val module=Python.getInstance().getModule("appforge_entry")
                checkpoint("PYTHON_CALL_BEGIN")
                val result=module.callAttr("run").toString()
                checkpoint(if(result=="APPFORGE_R548_PYTHON_42")"PYTHON_RESULT_42_PASS" else "PYTHON_RESULT_FAIL")
            }catch(e:Throwable){
                checkpoint("JAVA_FAILURE_"+e.javaClass.simpleName.take(80))
            }finally{
                runOnUiThread{
                    running=false
                    if(!isFinishing && !isDestroyed){retry.isEnabled=true;refresh();if(hasWindowFocus())copy()}
                }
            }
        },"r548-python-normal").start()
    }
}
