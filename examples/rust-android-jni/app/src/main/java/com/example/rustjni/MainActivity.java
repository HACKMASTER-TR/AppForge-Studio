package com.example.rustjni;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.TextView;

public final class MainActivity extends Activity {
    private static native int rustAnswer();

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        TextView text = new TextView(this);
        text.setBackgroundColor(Color.BLACK);
        text.setTextColor(Color.WHITE);
        text.setTextSize(26);
        text.setGravity(Gravity.CENTER);
        text.setPadding(32, 32, 32, 32);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            final int l=text.getPaddingLeft(), t=text.getPaddingTop(), r=text.getPaddingRight(), b=text.getPaddingBottom();
            text.setOnApplyWindowInsetsListener((view,insets)->{
                android.graphics.Insets safe=insets.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.systemBars()
                    | android.view.WindowInsets.Type.displayCutout());
                android.graphics.Insets ime=insets.getInsets(android.view.WindowInsets.Type.ime());
                view.setPadding(l+Math.max(safe.left,ime.left),t+Math.max(safe.top,ime.top),
                    r+Math.max(safe.right,ime.right),b+Math.max(safe.bottom,ime.bottom));
                return insets;
            });
        }
        setContentView(text);
        text.post(text::requestApplyInsets);

        try {
            System.loadLibrary("appforge_jni");
            int result = rustAnswer();
            text.setText("RUST JNI TEST\n\n" +
                "Native library: PASS\n" +
                "JNI call: PASS\n" +
                "Result: " + result + "\n\n" +
                (result == 42 ? "SUCCESS" : "FAIL"));
            text.setTextColor(result == 42 ? Color.GREEN : Color.RED);
        } catch (Throwable error) {
            text.setTextColor(Color.RED);
            text.setText("RUST JNI ERROR\n\n" + error.toString());
        }
    }
}
