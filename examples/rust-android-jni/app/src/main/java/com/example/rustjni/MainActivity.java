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
        setContentView(text);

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
