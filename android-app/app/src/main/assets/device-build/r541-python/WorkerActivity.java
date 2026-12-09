package com.appforge.r541.pythondiag;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.*;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;

/** Fixed probe only. No Python API called before an explicit user action. */
public final class WorkerActivity extends Activity {
    private boolean busy=false, started=false;
    private TextView output;
    private Button load, run, back;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        Trace.put(this,"WORKER_ACTIVITY=BEGIN");
        final Thread.UncaughtExceptionHandler old=Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread,error)->{
            try{Trace.put(this,"JAVA_UNCAUGHT="+Trace.failure(error));}catch(Throwable ignored){}
            if(old!=null)old.uncaughtException(thread,error);else android.os.Process.killProcess(android.os.Process.myPid());
        });
        LinearLayout root=Trace.screen(this);
        edge(root,"SAFE AREA TOP");
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setFocusableInTouchMode(true);
        scroll.addView(panel,new android.widget.FrameLayout.LayoutParams(-1,-2));
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        load=Trace.button(this,panel,"1. Python runtime başlat",()->execute(false));
        run=Trace.button(this,panel,"2. Python fonksiyonunu çalıştır",()->execute(true));
        back=Trace.button(this,panel,"Raporu kopyala ve geri dön",()->{Trace.copy(this,Trace.read(this));finish();});
        EditText edit=new EditText(this);
        edit.setHint("Klavye testi");
        edit.setSingleLine(true);
        edit.setTextColor(Color.WHITE);
        edit.setHintTextColor(Color.LTGRAY);
        panel.addView(edit,new LinearLayout.LayoutParams(-1,-2));
        output=new TextView(this);
        output.setTextColor(Color.WHITE);
        output.setTextSize(16);
        output.setTextIsSelectable(true);
        panel.addView(output,new LinearLayout.LayoutParams(-1,-2));
        edge(root,"SAFE AREA BOTTOM");
        panel.requestFocus();
        Trace.put(this,"WORKER_ACTIVITY=PASS");
        refresh();
    }
    private void edge(LinearLayout parent,String title){
        TextView v=new TextView(this);
        v.setText(title);v.setTextColor(Color.WHITE);v.setBackgroundColor(Color.rgb(23,74,99));
        v.setGravity(Gravity.CENTER);v.setPadding(8,8,8,8);
        parent.addView(v,new LinearLayout.LayoutParams(-1,-2));
    }
    private void execute(boolean call){
        if(busy || (call && !started))return;
        busy=true;refresh();
        new Thread(()->{
            String stage=call?"PYTHON_MODULE":"PYTHON_CLASS";
            boolean success=false;
            try{
                if(!call){
                    Trace.put(this,"PYTHON_CLASS=BEGIN");
                    boolean running=Python.isStarted();
                    Trace.put(this,"PYTHON_CLASS=PASS");
                    stage="PYTHON_START";
                    Trace.put(this,"PYTHON_START=BEGIN");
                    if(!running)Python.start(new AndroidPlatform(getApplicationContext()));
                    if(!Python.isStarted())throw new IllegalStateException("PYTHON_NOT_STARTED");
                    Trace.put(this,"PYTHON_START=PASS");success=true;
                }else{
                    Trace.put(this,"PYTHON_MODULE=BEGIN");
                    com.chaquo.python.PyObject module=Python.getInstance().getModule("appforge_entry");
                    Trace.put(this,"PYTHON_MODULE=PASS");
                    stage="PYTHON_CALL";
                    Trace.put(this,"PYTHON_CALL=BEGIN");
                    String result=module.callAttr("run").toString();
                    Trace.put(this,"PYTHON_RESULT="+result);
                    Trace.put(this,"PYTHON_APP_INTEGRATION="+("APPFORGE_R541_PYTHON_42".equals(result)?"PASS":"FAIL"));
                }
            }catch(Throwable e){Trace.put(this,stage+"=FAIL "+Trace.failure(e));}
            final boolean loaded=success;
            runOnUiThread(()->{
                if(!call)started=loaded;
                busy=false;
                if(!isFinishing() && !isDestroyed())refresh();
            });
        },"r541-python-probe").start();
    }
    private void refresh(){
        load.setEnabled(!busy && !started);run.setEnabled(!busy && started);back.setEnabled(!busy);
        String report=Trace.read(this);output.setText(report);
        if(hasWindowFocus())Trace.copy(this,report);
    }
}
