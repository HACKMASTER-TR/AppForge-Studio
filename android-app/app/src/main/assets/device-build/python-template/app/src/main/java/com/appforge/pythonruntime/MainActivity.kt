package com.appforge.pythonruntime

import android.app.Activity
import android.os.Bundle
import android.os.Build
import android.graphics.Color
import android.view.Gravity
import android.view.WindowInsets
import android.widget.ScrollView
import android.widget.TextView
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform

class MainActivity : Activity() {

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {
        super.onCreate(
            savedInstanceState
        )

        val text =
            TextView(
                this
            ).apply {
                setTextColor(
                    Color.rgb(
                        235,
                        238,
                        242
                    )
                )
                setBackgroundColor(
                    Color.rgb(
                        8,
                        7,
                        13
                    )
                )
                textSize =
                    16f
                gravity =
                    Gravity.START
                setPadding(
                    32,
                    32,
                    32,
                    32
                )
                this.text =
                    "Python başlatılıyor..."
            }

        val root =
            ScrollView(
                this
            ).apply {
                setBackgroundColor(
                    Color.rgb(
                        8,
                        7,
                        13
                    )
                )

                if (this@MainActivity.packageName == "com.appforge.r541.python192") {
                    isFillViewport = true
                    val panel = android.widget.LinearLayout(this@MainActivity).apply {
                        orientation = android.widget.LinearLayout.VERTICAL
                        fun edge(label: String) = TextView(this@MainActivity).apply {
                            this.text = label
                            setTextColor(Color.WHITE)
                            setBackgroundColor(Color.rgb(23,74,99))
                            gravity = Gravity.CENTER
                            setPadding(16,16,16,16)
                        }
                        addView(edge("SAFE AREA TOP"))
                        addView(text, android.widget.LinearLayout.LayoutParams(-1,0,1f))
                        addView(android.widget.EditText(this@MainActivity).apply {
                            hint = "Klavye testi"
                            setSingleLine(true)
                            setTextColor(Color.WHITE)
                            setHintTextColor(Color.LTGRAY)
                        }, android.widget.LinearLayout.LayoutParams(-1,-2))
                        addView(edge("SAFE AREA BOTTOM"))
                        isFocusableInTouchMode = true
                        requestFocus()
                    }
                    addView(panel, android.widget.FrameLayout.LayoutParams(-1,-2))
                } else {
                    addView(text)
                }
            }

        /*
         * Android 15+ edge-to-edge keeps generated content behind
         * system bars unless the runtime applies safe-area insets.
         * Keep this template dependency-free: use platform WindowInsets.
         */
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        window.setDecorFitsSystemWindows(false)
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        window.insetsController?.show(WindowInsets.Type.systemBars())
        root.setOnApplyWindowInsetsListener {
            view,
            insets ->

            val left: Int
            val top: Int
            val right: Int
            val bottom: Int

            if (
                Build.VERSION.SDK_INT >=
                    Build.VERSION_CODES.R
            ) {
                val bars =
                    insets.getInsetsIgnoringVisibility(
                        WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.mandatorySystemGestures()
                    )
                val ime = insets.getInsets(WindowInsets.Type.ime())

                left = maxOf(bars.left, ime.left)
                top = maxOf(bars.top, ime.top)
                right = maxOf(bars.right, ime.right)
                bottom = maxOf(bars.bottom, ime.bottom)
            } else {
                @Suppress(
                    "DEPRECATION"
                )
                left =
                    insets.systemWindowInsetLeft

                @Suppress(
                    "DEPRECATION"
                )
                top =
                    insets.systemWindowInsetTop

                @Suppress(
                    "DEPRECATION"
                )
                right =
                    insets.systemWindowInsetRight

                @Suppress(
                    "DEPRECATION"
                )
                bottom =
                    insets.systemWindowInsetBottom
            }

            view.setPadding(
                left,
                top,
                right,
                bottom
            )

            insets
        }
        }

        setContentView(
            root
        )

        root.post {
            root.requestApplyInsets()
        }

        Thread {
            val result =
                runCatching {
                    if (
                        !Python.isStarted()
                    ) {
                        Python.start(
                            AndroidPlatform(
                                this
                            )
                        )
                    }

                    Python
                        .getInstance()
                        .getModule(
                            "appforge_entry"
                        )
                        .callAttr(
                            "run"
                        )
                        .toString()
                }
                    .getOrElse {
                        "Python çalışma hatası:\n" +
                            (
                                it.message
                                    ?: it.javaClass.simpleName
                            )
                    }

            runOnUiThread {
                text.text =
                    result
            }
        }.start()
    }
}
