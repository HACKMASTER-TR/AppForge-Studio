package com.example.rustjni;
public final class MainActivity extends android.app.Activity {
    static { System.loadLibrary("appforge_jni"); }
    private static native int rustAnswer();
    @Override public void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        android.widget.TextView text = new android.widget.TextView(this);
        text.setText("Rust JNI: " + rustAnswer());
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            final int l=text.getPaddingLeft(), t=text.getPaddingTop(), r=text.getPaddingRight(), b=text.getPaddingBottom();
            text.setOnApplyWindowInsetsListener((view,insets)->{
                android.graphics.Insets safe=insets.getInsets(android.view.WindowInsets.Type.systemBars()
                    | android.view.WindowInsets.Type.displayCutout() | android.view.WindowInsets.Type.ime());
                view.setPadding(l+safe.left,t+safe.top,r+safe.right,b+safe.bottom);
                return insets;
            });
        }
        setContentView(text);
        text.post(text::requestApplyInsets);
    }
}
