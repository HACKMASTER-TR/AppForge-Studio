package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.model.ProjectDraft
import com.appforge.studio.terminal.LinuxShellEngine
import java.io.File
import java.util.UUID
import java.util.zip.ZipFile
import org.json.JSONObject

/** Fixed candidate-only integration, not production dispatch or user imports. */
internal object R541AndroidIntegration {
    private val nodeId=OfflineModuleId.NODE_WEB
    private val rustId=OfflineModuleId.RUST_ANDROID_NDK
    private val inputNames=mapOf(nodeId to "r88-output.html",rustId to "r88-output.so")
    private val outputNames=mapOf(nodeId to "r541-node-android.apk",rustId to "r541-rust-jni.apk")

    fun capture(root:File,id:OfflineModuleId,file:File,size:Long,sha:String,checkpoint:()->Unit) {
        val name=inputNames[id]?:return
        if(file.name!=name)return
        checkpoint()
        require(size in 1..16L*1024*1024 && file.length()==size){"R541_INTEGRATION_INPUT_SIZE"}
        val dst=RecoveryPathAnchor.checkedAndroidPath(File(root,name))
        require(!dst.exists())
        file.copyTo(dst)
        require(VerifiedModuleDownload.sha(dst)==sha){"R541_INTEGRATION_INPUT_HASH"}
    }

    suspend fun build(app:Context,stage:R540MigrationStage,root:File,checkpoint:()->Unit,
        log:(String)->Unit,onArtifact:(OfflineModuleId,File,Long,String)->Unit):List<String> {
        val privateRoot=RecoveryPathAnchor.checkedAndroidPath(root)
        val html=RecoveryPathAnchor.checkedAndroidPath(File(privateRoot,inputNames.getValue(nodeId)))
        val library=RecoveryPathAnchor.checkedAndroidPath(File(privateRoot,inputNames.getValue(rustId)))
        require(R88ProjectMatrix.validOutput(html,nodeId)){"R541_INTEGRATION_INPUT_NODE"}
        require(R88ProjectMatrix.validOutput(library,rustId)){"R541_INTEGRATION_INPUT_RUST"}
        val htmlHash=VerifiedModuleDownload.sha(html)
        val soHash=VerifiedModuleDownload.sha(library)
        return R87PersistentContent.projectEvidenceCopy(app,OfflineModuleId.ANDROID_CORE,checkpoint,
            timing=log,migrationStage=stage) { clone,workspace ->
            checkpoint()
            val runtime=File(workspace,"runtime").apply{check(mkdir())}
            for(name in listOf("FastActivity.java","AppForgeLocalAssets.java","AppForgeShareProvider.java","AppForgeDocuments.java","AppForgePdfReader.java")){
                app.assets.open("device-build/"+name).use{input->File(runtime,name).outputStream().use{input.copyTo(it)}}
            }
            val site=File(workspace,"r541-node-site").apply{check(mkdir())}
            html.copyTo(File(site,"index.html"))
            val draft=ProjectDraft(appName="R541 Node Android",packageName="com.appforge.r541.node189",
                importedFolder=site.path,startPage=File(site,"index.html").path,
                sourceBuildEngine="node-web",splashEnabled=false,fileUpload=false,downloads=false,
                javascriptBridge=false,shareBridge=false,clipboardBridge=false,vibrationBridge=false,networkState=false)
            val nodeProject=DeviceBuildEngine.prepareWebWrapperProject(app,draft,workspace,site,
                nodeWebAssets=true,fastWebBuild=false)
            val jniProject=File(workspace,"r541-rust-project")
            prepareJni(jniProject,library)
            val shell=LinuxShellEngine(app,candidateTermux=true)
            val rows=mutableListOf<String>()
            for((id,project) in listOf(nodeId to nodeProject,rustId to jniProject)){
                checkpoint()
                log("R541_INTEGRATION_STAGE="+id.name)
                val command="export JAVA_HOME=/opt/appforge-device/jdk-17 GRADLE_USER_HOME=/root/.gradle-appforge "+
                    "ANDROID_HOME=/opt/appforge-device/android-sdk ANDROID_SDK_ROOT=/opt/appforge-device/android-sdk; "+
                    "export PATH=/opt/appforge-device/jdk-17/bin:/usr/sbin:/usr/bin:/sbin:/bin; "+
                    "/opt/appforge-device/gradle-9.3.1/bin/gradle -p /workspace/"+project.name+
                    " --offline --no-daemon --no-configuration-cache --console=plain :app:assembleDebug"
                val result=shell.execute("r541-integration-"+UUID.randomUUID(),clone,workspace,command,
                    confirmed=true,timeoutMs=1_800_000L)
                if(result.exitCode!=0 || result.timedOut) {
                    R88ProjectMatrix.diagnosticFailure(result.output).forEach{log("R541_INTEGRATION_DIAG="+id.name+" "+it)}
                    R88ProjectMatrix.diagnosticTail(result.output).forEach{log("R541_INTEGRATION_DIAG="+id.name+" "+it)}
                }
                require(result.exitCode==0 && !result.timedOut){"R541_INTEGRATION_GRADLE_"+id.name}
                val dir=File(project,"app/build/outputs/apk/debug")
                val apk=dir.listFiles().orEmpty().single{it.isFile && it.extension=="apk"}
                val dest=File(workspace,outputNames.getValue(id))
                apk.copyTo(dest)
                require(R88ProjectMatrix.validOutput(dest,OfflineModuleId.ANDROID_CORE)){"R541_INTEGRATION_APK"}
                require(com.android.apksig.ApkVerifier.Builder(dest).build().verify().isVerified){"R541_INTEGRATION_SIGNATURE"}
                ZipFile(dest).use{z->
                    val name=if(id==nodeId)"assets/site/index.html" else "lib/arm64-v8a/libr88.so"
                    val entry=requireNotNull(z.getEntry(name))
                    val expected=if(id==nodeId)htmlHash else soHash
                    val size=if(id==nodeId)html.length() else library.length()
                    require(entry.size==size && z.getInputStream(entry).use{R541ArtifactExport.digest(it,size,checkpoint)}==expected){"R541_INTEGRATION_PAYLOAD"}
                    if(id==nodeId) {
                        val config=requireNotNull(z.getEntry("assets/appforge-fast.json"))
                        require(config.size in 1..65536)
                        val parsed=JSONObject(z.getInputStream(config).bufferedReader().use{it.readText()})
                        require(parsed.getBoolean("assetHttpsEnabled") && !parsed.getBoolean("fullscreen"))
                    }
                }
                checkpoint()
                val sha=VerifiedModuleDownload.sha(dest)
                onArtifact(id,dest,dest.length(),sha)
                rows.add("R541_INTEGRATION_ARTIFACT="+id.name+"/"+dest.name+" BYTES="+dest.length()+" SHA256="+sha)
            }
            require(VerifiedModuleDownload.sha(html)==htmlHash && VerifiedModuleDownload.sha(library)==soHash)
            rows
        }
    }

    private fun prepareJni(project:File,library:File) {
        DeviceBuildEngine.prepareR541JniScaffold(project)
        File(project,"app").mkdirs()
        File(project,"app/build.gradle.kts").writeText("""
            plugins { id("com.android.application") }
            android {
                namespace = "com.appforge.r88"
                compileSdk = 37
                defaultConfig {
                    applicationId = "com.appforge.r541.rustjni189"
                    minSdk = 26
                    targetSdk = 37
                    versionCode = 1
                    versionName = "1.0"
                    ndk { abiFilters += "arm64-v8a" }
                }
                packaging { jniLibs { keepDebugSymbols += "**/libr88.so" } }
            }
        """.trimIndent())
        val main=File(project,"app/src/main").apply{check(mkdirs())}
        File(main,"AndroidManifest.xml").writeText("""
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
              <application android:allowBackup="false" android:label="R541 Rust JNI" android:theme="@android:style/Theme.Material.NoActionBar">
                <activity android:name="com.appforge.r88.MainActivity" android:exported="true">
                  <intent-filter>
                    <action android:name="android.intent.action.MAIN"/>
                    <category android:name="android.intent.category.LAUNCHER"/>
                  </intent-filter>
                </activity>
              </application>
            </manifest>
        """.trimIndent())
        val values=File(main,"res/values").apply{check(mkdirs())}
        File(values,"strings.xml").writeText("""<resources><string name="r541_probe">R541 Rust JNI</string></resources>""")
        val jni=File(main,"jniLibs/arm64-v8a").apply{check(mkdirs())}
        library.copyTo(File(jni,"libr88.so"))
        val java=File(main,"java/com/appforge/r88").apply{check(mkdirs())}
        File(java,"Native.java").writeText("""
            package com.appforge.r88;
            public final class Native {
                public static native int answer();
            }
        """.trimIndent())
        File(java,"MainActivity.java").writeText("""
            package com.appforge.r88;
            public final class MainActivity extends android.app.Activity {
                @Override public void onCreate(android.os.Bundle state) {
                    super.onCreate(state);
                    android.widget.TextView view=new android.widget.TextView(this);
                    view.setGravity(android.view.Gravity.CENTER);
                    view.setTextSize(22);
                    view.setTextColor(android.graphics.Color.WHITE);
                    view.setBackgroundColor(0xff07101f);
                    getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
                    if(android.os.Build.VERSION.SDK_INT>=30) {
                        getWindow().setDecorFitsSystemWindows(false);
                        android.view.WindowInsetsController controller=getWindow().getInsetsController();
                        if(controller!=null)controller.show(android.view.WindowInsets.Type.systemBars());
                        view.setOnApplyWindowInsetsListener((v,insets)->{
                            android.graphics.Insets bars=insets.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.systemBars()|android.view.WindowInsets.Type.displayCutout());
                            android.graphics.Insets ime=insets.getInsets(android.view.WindowInsets.Type.ime());
                            v.setPadding(Math.max(bars.left,ime.left),Math.max(bars.top,ime.top),Math.max(bars.right,ime.right),Math.max(bars.bottom,ime.bottom));
                            return insets;
                        });
                    }
                    setContentView(view);
                    view.post(view::requestApplyInsets);
                    try {
                        System.loadLibrary("r88");
                        int answer=Native.answer();
                        view.setText("R541 RUST JNI\nNATIVE_RESULT="+answer+"\n"+(answer==42?"JNI_APP_INTEGRATION=PASS":"JNI_APP_INTEGRATION=FAIL"));
                    } catch(LinkageError|RuntimeException failure) {
                        view.setText("JNI_APP_INTEGRATION=FAIL\n"+failure.getClass().getSimpleName());
                    }
                }
            }
        """.trimIndent())
    }
}
