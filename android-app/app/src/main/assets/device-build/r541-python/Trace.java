package com.appforge.r541.pythondiag;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.view.WindowInsets;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

final class Trace {
    private static File file(Context c){return new File(c.getFilesDir(),"python-trace.txt");}
    static void reset(Context c) throws IOException {
        try(FileOutputStream o=new FileOutputStream(file(c),false)){o.getFD().sync();}
    }
    static synchronized void put(Context c,String line) {
        try(FileOutputStream o=new FileOutputStream(file(c),true)){
            o.write((line+"\n").getBytes(StandardCharsets.UTF_8));o.getFD().sync();
        }catch(IOException e){throw new IllegalStateException("TRACE_WRITE_FAILED",e);}
    }
    static String read(Context c) {
        try(FileInputStream i=new FileInputStream(file(c))){
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] buffer=new byte[2048];int n;
            while(out.size()<32768 && (n=i.read(buffer,0,Math.min(buffer.length,32768-out.size())))!=-1)out.write(buffer,0,n);
            return new String(out.toByteArray(),StandardCharsets.UTF_8);
        }catch(FileNotFoundException e){return "TRACE=NOT_STARTED\n";}
         catch(IOException e){return "TRACE_READ=FAIL\n";}
    }
    static String failure(Throwable t){
        StringWriter w=new StringWriter();t.printStackTrace(new PrintWriter(w));
        String s=w.toString();return s.substring(0,Math.min(s.length(),4000));
    }
    static void copy(Activity a,String s){
        ClipboardManager c=a.getSystemService(ClipboardManager.class);
        if(c!=null)c.setPrimaryClip(ClipData.newPlainText("R541 Python",s));
    }
    static LinearLayout screen(Activity a){
        LinearLayout l=new LinearLayout(a);l.setOrientation(LinearLayout.VERTICAL);l.setBackgroundColor(Color.BLACK);
        int pad=(int)(16*a.getResources().getDisplayMetrics().density);
        l.setPadding(pad,pad,pad,pad);
        if(Build.VERSION.SDK_INT>=30){
            a.getWindow().setDecorFitsSystemWindows(false);
            a.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            l.setOnApplyWindowInsetsListener((v,i)->{
                android.graphics.Insets bars=i.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.mandatorySystemGestures());
                android.graphics.Insets ime=i.getInsets(WindowInsets.Type.ime());
                v.setPadding(pad+Math.max(bars.left,ime.left),pad+Math.max(bars.top,ime.top),
                    pad+Math.max(bars.right,ime.right),pad+Math.max(bars.bottom,ime.bottom));return i;
            });
        }
        a.setContentView(l);l.post(l::requestApplyInsets);return l;
    }
    static Button button(Activity a,LinearLayout l,String title,Runnable action){
        Button b=new Button(a);b.setText(title);b.setOnClickListener(v->action.run());
        l.addView(b,new LinearLayout.LayoutParams(-1,-2));return b;
    }
    static TextView text(Activity a,LinearLayout l){
        ScrollView scroll=new ScrollView(a);TextView t=new TextView(a);t.setTextColor(Color.WHITE);
        t.setTextSize(15);t.setTextIsSelectable(true);scroll.addView(t);
        l.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));return t;
    }
}
