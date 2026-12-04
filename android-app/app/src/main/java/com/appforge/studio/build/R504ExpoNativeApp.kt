package com.appforge.studio.build

/** Only the explicit Expo Rust consumer relocates the app build directory. */
internal object R504ExpoNativeApp {
    fun enabled(engine: String, hasRust: Boolean): Boolean = engine == "expo" && hasRust

    // Registered before project evaluation, unlike the root script's late callbacks.
    const val earlyInitArgument = "--init-script \"\$APPFORGE_EXPO_NATIVE_ROOT/appforge-r505-app-early.init.gradle\" "

    // Preserve Gradle failure and fail closed on any unsuccessful artifact export.
    const val copybackCommand = "if [ \"\$APPFORGE_GRADLE_RC\" -eq 0 ]; then " +
        "/opt/appforge-device/node-22.23.3/bin/node /workspace/runtime/r506-expo-output.cjs " +
        "\"\$APPFORGE_EXPO_NATIVE_ROOT\" \"\$APPFORGE_GRADLE_PROJECT_DIR/app\" || APPFORGE_GRADLE_RC=92; " +
        "if [ \"\$APPFORGE_GRADLE_RC\" -eq 92 ]; then echo R506_GRADLE_PASSED_OUTPUT_EXPORT_FAILED; fi; fi; "
}
