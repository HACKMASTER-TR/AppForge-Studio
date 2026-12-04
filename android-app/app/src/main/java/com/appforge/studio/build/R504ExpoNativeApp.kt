package com.appforge.studio.build

/** Only the explicit Expo Rust consumer relocates the app build directory. */
internal object R504ExpoNativeApp {
    fun enabled(engine: String, hasRust: Boolean): Boolean = engine == "expo" && hasRust

    // Preserve Gradle failure and fail closed on any unsuccessful artifact export.
    const val copybackCommand = "if [ \"\$APPFORGE_GRADLE_RC\" -eq 0 ]; then " +
        "/usr/bin/python3.12 -I -S /workspace/runtime/r504-expo-output.py " +
        "\"\$APPFORGE_EXPO_NATIVE_ROOT\" \"\$APPFORGE_GRADLE_PROJECT_DIR/app\" || APPFORGE_GRADLE_RC=92; fi; "
}
