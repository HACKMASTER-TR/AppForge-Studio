package com.appforge.r541.jnidiag;
import android.app.Activity;
import android.os.Bundle;
import android.widget.*;
import com.appforge.r88.Native;

public final class WorkerActivity extends Activity {
    private boolean loaded=false;
    private TextView output;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        Trace.put(this,"WORKER_ACTIVITY=BEGIN");
        final Thread.UncaughtExceptionHandler old=Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread,error)->{
            try{Trace.put(this,"JAVA_UNCAUGHT="+Trace.failure(error));}catch(Throwable ignored){}
            if(old!=null)old.uncaughtException(thread,error);else android.os.Process.killProcess(android.os.Process.myPid());
        });
        LinearLayout l=Trace.screen(this);
        Trace.button(this,l,"1. Rust kütüphanesini yükle",()->{
            if(loaded)return;
            Trace.put(this,"SYSTEM_LOAD_LIBRARY=BEGIN");
            try{System.loadLibrary("r88");loaded=true;Trace.put(this,"SYSTEM_LOAD_LIBRARY=PASS");}
            catch(LinkageError|RuntimeException e){Trace.put(this,"SYSTEM_LOAD_LIBRARY=FAIL "+Trace.failure(e));}
            refresh();
        });
        Trace.button(this,l,"2. JNI fonksiyonunu çağır",()->{
            if(!loaded){Toast.makeText(this,"Önce kütüphaneyi yükle",Toast.LENGTH_SHORT).show();return;}
            Trace.put(this,"JNI_CALL=BEGIN");
            try{
                int answer=Native.answer();
                Trace.put(this,"NATIVE_RESULT="+answer);
                Trace.put(this,"JNI_APP_INTEGRATION="+(answer==42?"PASS":"FAIL"));
            }catch(LinkageError|RuntimeException e){Trace.put(this,"JNI_CALL=FAIL "+Trace.failure(e));}
            refresh();
        });
        Trace.button(this,l,"Raporu kopyala ve geri dön",()->{Trace.copy(this,Trace.read(this));finish();});
        output=Trace.text(this,l);
        Trace.put(this,"WORKER_ACTIVITY=PASS");refresh();
    }
    private void refresh(){
        String report=Trace.read(this);output.setText(report);
        if(hasWindowFocus())Trace.copy(this,report);
    }
}
