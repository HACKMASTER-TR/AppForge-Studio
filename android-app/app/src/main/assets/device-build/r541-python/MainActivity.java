package com.appforge.r541.pythondiag;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.widget.*;
import java.util.List;

public final class MainActivity extends Activity {
    private TextView output;
    private String report="";
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout l=Trace.screen(this);
        Trace.button(this,l,"Python teşhisini başlat",()->{
            try{
                Trace.reset(this);Trace.put(this,"DIAGNOSTIC_STARTED_MS="+System.currentTimeMillis());
                startActivity(new Intent().setClassName(getPackageName(),"com.appforge.r541.pythondiag.WorkerActivity"));
            }catch(Exception e){output.setText(Trace.failure(e));}
        });
        Trace.button(this,l,"Raporu yenile ve kopyala",()->{refresh();Trace.copy(this,report);});
        output=Trace.text(this,l);refresh();
    }
    @Override protected void onResume(){super.onResume();if(output!=null)refresh();}
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(focused && output!=null){refresh();Trace.copy(this,report);}
    }
    private void refresh(){
        String raw=Trace.read(this);
        StringBuilder b=new StringBuilder("=== R541 PYTHON DIAGNOSTIC ===\nDEVICE="+Build.MODEL+"\nSDK="+Build.VERSION.SDK_INT+"\n"+raw);
        long start=0;
        for(String line:raw.split("\n"))if(line.startsWith("DIAGNOSTIC_STARTED_MS=")){
            try{start=Long.parseLong(line.substring(line.indexOf('=')+1));}catch(NumberFormatException ignored){}
        }
        if(Build.VERSION.SDK_INT>=30 && start>0){
            try{
                List<ApplicationExitInfo> exits=getSystemService(ActivityManager.class).getHistoricalProcessExitReasons(getPackageName(),0,16);
                int count=0;
                for(ApplicationExitInfo e:exits){
                    if(e.getTimestamp()<start || !(getPackageName()+":python").equals(e.getProcessName()))continue;
                    b.append("WORKER_EXIT_REASON=").append(e.getReason()).append(" STATUS=").append(e.getStatus()).append(" TIME=").append(e.getTimestamp()).append("\n");
                    String desc=e.getDescription();if(desc!=null)b.append("WORKER_EXIT_DESCRIPTION=").append(desc.substring(0,Math.min(1000,desc.length()))).append("\n");
                    if(++count>=3)break;
                }
                if(count==0)b.append("WORKER_EXIT=NO_MATCHING_RECORD\n");
            }catch(RuntimeException e){b.append("WORKER_EXIT_QUERY=").append(e.getClass().getSimpleName()).append("\n");}
        }
        b.append("ORIGINAL_STUDIO_ACTIVATION=NO\n");
        report=b.toString();output.setText(report);
    }
}
