import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import test from 'node:test';
const read=name=>readFileSync(new URL('../../android-app/app/src/main/java/com/appforge/studio/build/'+name,import.meta.url),'utf8');
test('candidate evidence uses only the selected isolated candidate root',()=>{
  const s=read('R87PersistentContent.kt');
  assert.ok(s.includes('migrationStage?.rootForEvidence(app,id) ?: evidenceRoot(app,id)'));
  assert.ok(s.includes('require(migrationStage==null){"R540_CANDIDATE_PACKED_UNSUPPORTED"}'));
  const m=read('R88ProjectMatrix.kt');
  for(const field of ['seed','gradleSeed','partialBaseline'])assert.ok(m.includes('val '+field+'=if(migrationStage==null'));
  assert.ok(m.includes('migrationStage=migrationStage,action=build'));
  assert.ok(m.includes('R540_ACTIVE_PACKED_CATALOG_USED=NO'));
});
test('candidate matrix cannot claim activation or use a caller supplied report',()=>{
  const s=read('R539DeviceEvidence.kt');
  assert.ok(s.includes('passed.size==10 && passed.toSet()==expected'));
  assert.ok(s.includes('R540_ACTIVATION=NOT_AUTHORIZED'));
  assert.ok(s.includes('PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN'));
  const m=read('R540MigrationStage.kt');
  assert.ok(m.includes('R539DeviceEvidence.runCandidate(context,this,progress,onStage,onResult,checkpoint,retainArtifacts)'));
  assert.ok(m.includes('StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING'));
  assert.ok(m.includes('RuntimeFileClone.sync(parent,true)'));
});

test('R540 fixed project evidence is bound to exact immutable inputs before and after acceptance',()=>{
 const s=read('R539DeviceEvidence.kt');
 assert.match(s,/else if\(historicalRequalification\)R567Requalification.inputs\(app,requireNotNull\(migrationStage\),::checkOffline\)\s+else migrationStage\?\.evidenceInputs\(app,::checkOffline\)/);
 assert.match(s,/else if\(historicalRequalification\)R567Requalification.inputs\(app,migrationStage,::checkOffline\)\s+else migrationStage.evidenceInputs\(app,::checkOffline\)/);
 assert.match(s,/require\(inputs==after\)/);
 assert.match(s,/R540BuildEvidenceBinding.lines\(after\)/);
 assert.match(s,/R540_STABLE_CLOSURE=NOT_VERIFIED/);
 const stage=read('R540MigrationStage.kt');
 assert.match(stage,/if\(id !in references\)\{[\s\S]*?inputs\["ROOT_"\+id.name\]=localInventory\(app,id,canceled,objects\).digest/);
 assert.match(stage,/inputs.put\("ROOT_"\+owner.name,reference.seal\)/);
 assert.match(stage,/TemplateIntegrity.requireBundled/);
 assert.match(stage,/WindowsPortableHostStore.requireVerifiedHost/);
 assert.match(stage,/app.applicationInfo.sourceDir/);
 assert.match(stage,/R540BuildEvidenceBinding.requireMatchingDiagnostic/);
 const review=stage.slice(stage.indexOf('internal fun reviewBuildEvidence'),stage.indexOf('internal fun recordEvidence'));
 assert.doesNotMatch(review,/\.select\(|\.rollback\(|\.write\(/);
});

test('offline matrix service owns only its own operation and partial reports cannot authorize activation',()=>{
 const screen=read('../OfflineBuildPackScreen.kt');
 const service=read('../R540OfflineService.kt');
 assert.ok(screen.includes('if(offlineToken!=null)return;pauseRequested=true;job?.cancel()'));
 assert.ok(screen.includes('if(!ownsOffline(token))return'));
 assert.ok(screen.includes('R540_CANCEL_REASON='));
 assert.ok(screen.includes('R540_PARTIAL_RESULTS='));
 assert.ok(service.includes('FOREGROUND_SERVICE_TYPE_SPECIAL_USE'));
 assert.ok(service.includes('PARTIAL_WAKE_LOCK'));
 assert.ok(service.includes('offlineServiceStopped'));
 assert.ok(read('R539DeviceEvidence.kt').includes('checkpoint()'));
});

test('Rust Android offline matrix stages pinned target in a fresh private compiler like normal project preparation',()=>{
 const script=readFileSync(new URL('../../android-app/app/src/main/assets/device-build/r88-project-matrix.sh',import.meta.url),'utf8');
 const block=script.slice(script.indexOf('\n RUST_ANDROID_NDK)'),script.indexOf('\n WINDOWS_NATIVE)'));
 assert.ok(block.length>0);
 assert.match(block,/prefix=\/workspace\/r88-rust-android-toolchain/);
 assert.match(block,/rust-android\.py --prepare-target \\\s*--prefix "\$prefix" --base-prefix "\$ROOT\/rust-1\.100\.1" --cache "\$ROOT\/cache"/);
 assert.match(block,/"\$prefix\/bin\/rustc" --sysroot "\$prefix" --edition=2021[^\n]*--crate-type cdylib[^\n]*--target aarch64-linux-android/);
 assert.match(block,/discover_linker/);
 assert.match(block,/m\["select_linker"\]/);
 assert.match(block,/APPFORGE_R545_NDK30_CANDIDATE/);
 assert.match(block,/test "\$linker" = "\$ROOT\/r543-ndk30\/bin\/aarch64-linux-android26-clang"/);
 const matrixSource=readFileSync(new URL('../../android-app/app/src/main/java/com/appforge/studio/build/R88ProjectMatrix.kt',import.meta.url),'utf8');
 assert.match(matrixSource,/if\(migrationStage!=null\)R545Ndk30Install\.requireInstalled\(app,clone\)/);
 assert.match(matrixSource,/APPFORGE_R545_NDK30_CANDIDATE="\+\(if\(migrationStage!=null && id==OfflineModuleId.RUST_ANDROID_NDK\)"1" else "0"\)/);
 assert.match(matrixSource,/R545_NDK30_MATRIX_LINKER_REQUIRED/);
 assert.match(block,/exports.*Java_com_appforge_r88_Native_answer|Java_com_appforge_r88_Native_answer.*exports/);
 assert.match(block,/cp \/tmp\/r88-rust-android\/libr88\.so \/workspace\/r88-output\.so/);
 assert.doesNotMatch(block,/find "\$target"|"\$ROOT\/rust-1\.100\.1\/bin\/rustc"|curl |wget |--base-prefix "\$prefix"/);
 const helper=readFileSync(new URL('../../android-app/app/src/main/assets/device-build/rust-android.py',import.meta.url),'utf8');
 assert.match(helper,/sha\(archive\)!=a\['sha256'\]/);
 assert.match(helper,/if prefix.exists\(\)/);
 assert.match(helper,/verify_native_target\(prefix,target\)/);
});

test('R540 unified operation exposes no manual stop or pause and rejects stale manual callbacks',()=>{
 const screen=read('../OfflineBuildPackScreen.kt');
 const branch=screen.slice(screen.indexOf('item(key="r540-archive-delta")'),screen.indexOf('items(OfflineModules.all'));
 assert.ok(branch.length>0);
 assert.match(branch,/LinearProgressIndicator/);
 assert.doesNotMatch(branch,/ModuleInstallOperations\.(cancel|pause)\(|Text\("Durdur"\)/);
 assert.match(screen,/fun cancel\(\)\{if\(r540Prefetch.value \|\| offlineToken!=null\)return;pauseRequested=false;downloadControl.requestCancel\(\)/);
 assert.match(screen,/fun pause\(\)\{if\(r540Prefetch.value \|\| offlineToken!=null\)return;pauseRequested=true;downloadControl.requestPause\(\)/);
 assert.match(screen,/dismissButton=\{if\(!r540Prefetch\)TextButton/);
 assert.match(screen,/dismissButton=\{if\(active && !r540Prefetch\) Row/);
 assert.match(screen,/fun serviceStopped\(\)\{if\(offlineToken!=null\)return;pauseRequested=true;job\?\.cancel\(\)\}/);
 assert.match(screen,/offlineStopReason=reason[\s\S]*?job\?\.cancel\(\)/);
});

test('R541 opt-in fixed artifacts are copied before cleanup and published only after full input revalidation',()=>{
 const evidence=read('R539DeviceEvidence.kt'), matrix=read('R88ProjectMatrix.kt'), archive=read('R541ArtifactExport.kt'), screen=read('../OfflineBuildPackScreen.kt');
 assert.match(evidence,/if\(retainArtifacts\)R541ArtifactExport/);
 assert.match(evidence,/deliver\(id,artifact,artifact.length\(\),hash\)[\s\S]*?workspace.deleteRecursively\(\)/);
 assert.match(evidence,/fun deliver\([\s\S]*?export\?\.add\(id,file,size,sha\)/);
 assert.match(matrix,/onArtifact\(id,aab,size,sha\)/);
 assert.match(matrix,/onArtifact\(id,file,size,sha\)/);
 assert.match(evidence,/require\(inputs==after\)[\s\S]*?R540BuildEvidenceBinding.requireMatchingDiagnostic[\s\S]*?export.publish/);
 assert.match(evidence,/finally \{export\?\.close\(\);integrationRoot\?\.deleteRecursively\(\)\}/);
 assert.match(archive,/StandardCopyOption.ATOMIC_MOVE/);
 assert.match(archive,/require\(rows.keys==allowed.keys\)/);
 assert.match(screen,/ActivityResultContracts.CreateDocument\("application\/zip"\)/);
 assert.match(screen,/require\(result==readback\)/);
 assert.doesNotMatch(screen,/READ_EXTERNAL_STORAGE|MANAGE_EXTERNAL_STORAGE/);
});

test('R541 targeted HTML probe preserves matching route fixture bytes and legacy origin while using canonical file URL',()=>{
 const screen=read('../OfflineBuildPackScreen.kt');
 const template=readFileSync(new URL('../../android-app/html-apk-template/src/main/java/com/appforge/htmlstub/TinyHtmlActivity.java',import.meta.url),'utf8');
 assert.match(template,/new java\.net\.URI\("file", "", localPath, null, null\)\.toASCIIString\(\)/);
 assert.match(template,/setAllowFileAccess\(false\)/);
 assert.match(template,/setAllowFileAccessFromFileURLs\(false\)/);
 assert.match(template,/setAllowUniversalAccessFromFileURLs\(false\)/);
 const probe=screen.slice(screen.indexOf('val r541HtmlSave='),screen.indexOf('val preparing by ProjectDependencyPreparation'));
 assert.match(probe,/APPFORGE_R539_HTML_42/);
 assert.match(probe,/val packageId="com.appforge.r541.htmlprobe187"\+route/);
 assert.match(probe,/if\(route=="https"\)java\.io\.File\(source,"route.wasm"\)/);
 assert.match(probe,/packageName=packageId/);
 assert.match(probe,/FastHtmlApkPackager.build/);
 assert.match(probe,/require\(hash==copied && copied==readback\)/);
 assert.match(probe,/RUNTIME=NOT_RUN/);
 assert.match(probe,/finally\{workspace.deleteRecursively\(\)\}/);
 assert.doesNotMatch(probe,/startR540Offline|startR540Prefetch|installSelected/);
});

test('R541 runtime trace is limited to fixed diagnostic packages and reports no visual PASS',()=>{
 const template=readFileSync(new URL('../../android-app/html-apk-template/src/main/java/com/appforge/htmlstub/TinyHtmlActivity.java',import.meta.url),'utf8');
 assert.match(template,/"com.appforge.r541.htmlprobe187file".equals\(getPackageName\(\)\)/);
 assert.match(template,/"com.appforge.r541.htmlprobe187https".equals\(getPackageName\(\)\)/);
 assert.match(template,/if \(r541Probe\) getWindow\(\).getDecorView\(\).postDelayed\(this::r541Inspect, 8000\)/);
 assert.match(template,/CALLBACK_TIMEOUT/);
 assert.match(template,/PAGE_ERROR=/);
 assert.match(template,/PAGE_COMMIT_VISIBLE=/);
 assert.match(template,/APPFORGE_R539_HTML_42/);
 assert.match(template,/RUNTIME_VISUAL=NOT_VERIFIED/);
});

test('R541 native startup gate precedes WebView and focused diagnostics do not require airplane mode',()=>{
 const screen=read('../OfflineBuildPackScreen.kt');
 const template=readFileSync(new URL('../../android-app/html-apk-template/src/main/java/com/appforge/htmlstub/TinyHtmlActivity.java',import.meta.url),'utf8');
 assert.match(template,/R541 NATIVE START PASS/);
 assert.match(template,/setContentView\(nativeScreen\)[\s\S]*?setPositiveButton\("WebView'i başlat"[\s\S]*?initializeHtml\(state\)/);
 assert.match(template,/WEBVIEW_CONSTRUCTOR=BEGIN[\s\S]*?new WebView\(this\)[\s\S]*?WEBVIEW_CONSTRUCTOR=PASS/);
 assert.match(template,/WEBVIEW_INIT_ERROR=/);
 const probe=screen.slice(screen.indexOf('val r541HtmlSave='),screen.indexOf('val preparing by ProjectDependencyPreparation'));
 assert.doesNotMatch(probe,/allNetworks|R541_HTML_NETWORK_ON/);
 assert.match(probe,/OFFLINE_ACCEPTANCE=NOT_RUN/);
 assert.match(screen,/R541-FastHTML-v187-"\+route\+"-"\+java.util.UUID.randomUUID/);
});

test('R541 fixed probes preserve checkpoints on disk and offer isolated minimal WebView',()=>{
 const template=readFileSync(new URL('../../android-app/html-apk-template/src/main/java/com/appforge/htmlstub/TinyHtmlActivity.java',import.meta.url),'utf8');
 assert.match(template,/r541-probe-trace\.txt/);
 assert.match(template,/if \(!r541Probe \|\| r541Trace.length\(\)>=8000\) return/);
 assert.match(template,/out.getFD\(\).sync\(\)/);
 assert.match(template,/final String previous=r541Previous\(\)/);
 assert.match(template,/setNegativeButton\("Basit WebView"[\s\S]*?r541Minimal\(\)/);
 assert.match(template,/MINIMAL_WEBVIEW_CONSTRUCTOR=BEGIN[\s\S]*?new WebView\(this\)[\s\S]*?MINIMAL_WEBVIEW_CONSTRUCTOR=PASS/);
 assert.match(template,/MINIMAL_LOAD_DATA=BEGIN[\s\S]*?loadDataWithBaseURL\(null,[\s\S]*?MINIMAL_LOAD_DATA=RETURNED/);
 assert.match(template,/DOM_RESULT=/);
});

test('R541 owned Android surfaces use system bar, cutout and IME safe areas without altering user source',()=>{
 const template=readFileSync(new URL('../../android-app/html-apk-template/src/main/java/com/appforge/htmlstub/TinyHtmlActivity.java',import.meta.url),'utf8');
 assert.match(template,/attachWebContent\(false,0xffffffff\)/);
 assert.match(template,/attachWebContent\(config.optBoolean\("fullscreen",false\)/);
 assert.match(template,/if \(!fullscreen\) types \|= android.view.WindowInsets.Type.systemBars\(\)/);
 assert.match(template,/view.setPadding\(left,top,right,bottom\)/);
 assert.match(template,/getInsetsIgnoringVisibility\(types\)/);
 assert.match(template,/getInsets\(android.view.WindowInsets.Type.ime\(\)\)/);
 assert.match(template,/controller.show\(android.view.WindowInsets.Type.systemBars\(\)\)/);
 const assets='../../android-app/app/src/main/assets/device-build/';
 for(const p of ['FastActivity.java','python-template/app/src/main/java/com/appforge/pythonruntime/MainActivity.kt','prepare-offline-pack.sh','r88-project-matrix.sh']){
  const source=readFileSync(new URL(assets+p,import.meta.url),'utf8');
  assert.match(source,/displayCutout\(\)/);
  assert.match(source,/ime\(\)/);
 }
 const android=readFileSync(new URL(assets+'prepare-offline-pack.sh',import.meta.url),'utf8');
 assert.match(android,/APPFORGE_ANDROID_KOTLIN_/);
 assert.match(android,/android.intent.category.LAUNCHER/);
 const expo=readFileSync(new URL(assets+'r88-project-matrix.sh',import.meta.url),'utf8');
 assert.match(expo,/com\/appforge\/r88offline\/MainActivity.kt/);
});

test('R541 visible fixed fixture has matching explicit contrast and top/bottom witnesses',()=>{
 const screen=read('../OfflineBuildPackScreen.kt'), evidence=read('R539DeviceEvidence.kt');
 const fixture=s=>s.match(/writeText\("([^"\n]*SAFE AREA TOP[^"\n]*)"\)/)[1];
 assert.equal(fixture(screen),fixture(evidence));
 for(const value of ['background:#07101F','color:#FFFFFF','SAFE AREA TOP','SAFE AREA BOTTOM','APPFORGE_R539_HTML_42','Klavye testi'])assert.ok(fixture(screen).includes(value));
 const base='../../android-app/app/src/main/assets/device-build/';
 for(const path of ['FastActivity.java','python-template/app/src/main/java/com/appforge/pythonruntime/MainActivity.kt','prepare-offline-pack.sh','r88-project-matrix.sh']){
  const source=readFileSync(new URL(base+path,import.meta.url),'utf8');
  assert.match(source,/getInsetsIgnoringVisibility\(/);
  assert.match(source,/getInsets\([^;\n]*Type.ime\(\)/);
 }
});

test('R541 fixed Expo and Portable fixtures explicitly display visible content without changing user projects',()=>{
 const evidence=read('R539DeviceEvidence.kt');
 const base='../../android-app/app/src/main/assets/device-build/';
 const expo=readFileSync(new URL(base+'r88-project-matrix.sh',import.meta.url),'utf8');
 const fixed=expo.split("<<'R541_EXPO_FIXTURE'\n")[1].split('\nR541_EXPO_FIXTURE')[0];
 for(const s of ['backgroundColor: "#07101F"','color: "#FFFFFF"','SAFE AREA TOP','SAFE AREA BOTTOM','R88 {6 * 7}','TextInput','hidden={false}'])assert.ok(fixed.includes(s));
 assert.match(expo,/R541_SAFE_AREA=/);
 assert.match(expo,/SOFT_INPUT_ADJUST_RESIZE/);
 const win=evidence.match(/File\(site, "index.html"\).writeText\("([^"\n]+)"\)/)[1];
 for(const s of ['background:#07101F','color:#FFFFFF','WINDOWS PORTABLE TOP','WINDOWS PORTABLE BOTTOM','APPFORGE_R539_PORTABLE_42'])assert.ok(win.includes(s));
 const core=readFileSync(new URL(base+'prepare-offline-pack.sh',import.meta.url),'utf8');
 assert.match(core,/setTextColor\(android.graphics.Color.WHITE\)/);
 assert.match(core,/APPFORGE_ANDROID_KOTLIN_.*KotlinProbe.verify/);
});

test('R541 Node and JNI integration uses exact fixed outputs and shared normal wrapper generator',()=>{
 const script=readFileSync(new URL('../../android-app/app/src/main/assets/device-build/r88-project-matrix.sh',import.meta.url),'utf8');
 const node=script.split("<<'R541_NODE_FIXTURE'\n")[1].split('\nR541_NODE_FIXTURE')[0];
 for(const token of ['APPFORGE_R88_NODE_','(6*7)','background:#07101F','color:#FFFFFF','SAFE AREA TOP','SAFE AREA BOTTOM','Klavye testi'])assert.ok(node.includes(token));
 const source=read('DeviceBuildEngine.kt'), integration=read('R541AndroidIntegration.kt'), evidence=read('R539DeviceEvidence.kt'), archive=read('R541ArtifactExport.kt');
 assert.match(source,/val project=prepareWebWrapperProject\(context,draft,workspace,siteRoot,nodeWebAssets,fastWebBuild,stages\)/);
 assert.match(integration,/DeviceBuildEngine.prepareWebWrapperProject\(app,draft,workspace,site,/);
 assert.match(integration,/nodeWebAssets=true,fastWebBuild=false/);
 const worker=readFileSync(new URL('../../android-app/app/src/main/assets/device-build/r541-jni/com/appforge/r541/jnidiag/WorkerActivity.java',import.meta.url),'utf8');
 assert.match(worker,/System.loadLibrary\("r88"\)/);
 assert.match(worker,/int answer=Native.answer\(\)/);
 assert.match(integration,/android:process=":jni"/);
 assert.match(integration,/useLegacyPackaging = false/);
 assert.match(integration,/R541NativeZipLayout.requireAlignedStored/);
 assert.match(integration,/keepDebugSymbols \+= "\*\*\/libr88.so"/);
 assert.match(integration,/lib\/arm64-v8a\/libr88.so/);
 assert.match(integration,/R541ArtifactExport.digest\(it,size,checkpoint\)\}==expected/);
 assert.match(integration,/--offline --no-daemon/);
 assert.match(integration,/migrationStage=stage/);
 assert.match(evidence,/if\(export!=null && matrixPassed && integrationPassed && \(r608==null \|\| hybrid!=null\)\)/);
 assert.match(archive,/R541_INTEGRATION_BUILD=PASS/);
 assert.match(archive,/R541_INTEGRATION_ARTIFACT=/);
 assert.doesNotMatch(integration,/\.select\(|\.rollback\(|installSelected/);
});

test('R541 targeted retry normalizes only known Android alias and never publishes a full matrix',()=>{
 const i=read('R541AndroidIntegration.kt'), e=read('R539DeviceEvidence.kt'), a=read('R541ArtifactExport.kt'), s=read('../OfflineBuildPackScreen.kt');
 assert.match(i,/val privateRoot=RecoveryPathAnchor.checkedAndroidPath\(root\)/);
 assert.match(i,/R541_INTEGRATION_INPUT_NODE/);
 assert.match(i,/R541_INTEGRATION_INPUT_RUST/);
 const t=e.slice(e.indexOf('internal suspend fun runIntegrationOnly'));
 assert.match(t,/setOf\(OfflineModuleId.NODE_WEB,OfflineModuleId.RUST_ANDROID_NDK\)/);
 assert.match(t,/selected=targets,strictOffline=true/);
 assert.match(t,/before==after/);
 assert.match(t,/R540_BUILD_MATRIX=NOT_RUN/);
 assert.doesNotMatch(t,/recordEvidence\(|R540_BUILD_MATRIX=PASS/);
 assert.match(a,/if\(targeted\)expected.filterKeys/);
 assert.match(s,/integrationOnly=true/);
});

test('R541 owned wrappers reserve gesture and cutout insets without adding prior padding',()=>{
 const base='../../android-app/app/src/main/assets/device-build/';
 const normal=readFileSync(new URL(base+'FastActivity.java',import.meta.url),'utf8');
 assert.match(normal,/mandatorySystemGestures\(\)/);
 assert.match(normal,/SOFT_INPUT_ADJUST_RESIZE/);
 assert.doesNotMatch(normal.slice(normal.indexOf('private void applyAppForgeSystemBarInsets()')),/baseBottom \+ bottom/);
 const tiny=readFileSync(new URL('../../android-app/html-apk-template/src/main/java/com/appforge/htmlstub/TinyHtmlActivity.java',import.meta.url),'utf8');
 assert.match(tiny,/mandatorySystemGestures\(\)/);
 const policy=read('RustProjectPolicy.kt');
 assert.match(policy,/if\(kind=="apk"\)R541NativeZipLayout.verifyIfStored/);
});

test('R541 Python probe isolates native runtime from launcher and records each call',()=>{
 const base='../../android-app/app/src/main/assets/device-build/';
 const get=p=>readFileSync(new URL(base+p,import.meta.url),'utf8');
 const shell=get('prepare-offline-pack.sh'), manifest=get('r541-python/AndroidManifest.xml');
 const main=get('r541-python/MainActivity.java'), worker=get('r541-python/WorkerActivity.java'), trace=get('r541-python/Trace.java');
 assert.match(shell,/APPFORGE_R541_PYTHON_PROBE:-0/);
 assert.match(shell,/com\.appforge\.r541\.python193/);
 assert.match(manifest,/android:process=":python"/);
 assert.doesNotMatch(main,/import com\.chaquo|Python\.start\(/);
 assert.match(worker,/PYTHON_CLASS=BEGIN/);
 assert.match(worker,/PYTHON_START=BEGIN/);
 assert.match(worker,/PYTHON_MODULE=BEGIN/);
 assert.match(worker,/PYTHON_CALL=BEGIN/);
 assert.match(worker,/module\.callAttr\("run"\)/);
 assert.match(trace,/getFD\(\)\.sync\(\)/);
 assert.match(trace,/WindowInsets\.Type\.ime\(\)/);
 assert.match(main,/getHistoricalProcessExitReasons/);
});

test('R544 candidate source copy is exclusive and candidate pin paths admit only the known Android data alias',()=>{
 const engine=read('DeviceBuildEngine.kt');
 const block=engine.slice(engine.indexOf('val sourceCopyStarted=System.nanoTime()'),engine.indexOf('state.logs.add("R530_SOURCE_COPY_MS='));
 assert.ok(block.length>0);
 assert.match(block,/if\(state.r542CandidateStage!=null\)[\s\S]*?R530SourceCopy.copyAndSeal[\s\S]*?\}else if \(state.offline/);
 for(const file of ['R543AndroidCore.kt','R543PythonCandidate.kt']){
  assert.match(read(file),/private fun marker\(root:File\)=RecoveryPathAnchor.checkedAndroidPath\(File\(root,RECORD\)\)/);
 }
});

test('R545 sealed Expo matrix must rebuild the exact SDK58 candidate and export both new artifacts',()=>{
 const matrix=read('R88ProjectMatrix.kt');
 const base='../../android-app/app/src/main/assets/device-build/';
 const shell=readFileSync(new URL(base+'r88-project-matrix.sh',import.meta.url),'utf8');
 const smoke=readFileSync(new URL(base+'r545-expo-candidate-smoke.sh',import.meta.url),'utf8');
 const native=readFileSync(new URL(base+'r545-expo-native-candidate.sh',import.meta.url),'utf8');
 const fixture=readFileSync(new URL(base+'r545-expo-matrix-index.js',import.meta.url),'utf8');
 assert.match(matrix,/if\(migrationStage!=null && id==OfflineModuleId.EXPO_REACT_NATIVE\)\s*R545ExpoCandidateInputs\.requireNativeBuild\(clone\)/);
 assert.match(matrix,/APPFORGE_R545_EXPO58_MATRIX="\+\(if\(migrationStage!=null && id==OfflineModuleId.EXPO_REACT_NATIVE\)"1" else "0"\)/);
 assert.match(matrix,/R545_EXPO58_MATRIX_OUTPUTS_REQUIRED/);
 assert.match(matrix,/R545_EXPO58_MATRIX_APK_SIGNATURE/);
 const block=shell.slice(shell.indexOf('\n EXPO_REACT_NATIVE)'),shell.indexOf('echo R88_STAGE=EXPO_NODE_PREFLIGHT'));
 assert.match(block,/APPFORGE_R545_MATRIX_EXPORT=1 \/bin\/sh \/workspace\/runtime\/r545-expo-candidate-smoke\.sh offline/);
 assert.match(block,/test -s \/workspace\/r88-output\.apk/);
 assert.match(block,/test -s \/workspace\/r539-output\.aab/);
 assert.match(smoke,/com\.appforge\.r88offline/);
 assert.match(native,/fs\.copyFileSync\(src,dst,fs\.constants\.COPYFILE_EXCL\)/);
 for(const token of ['R88 {6 * 7}','SAFE AREA TOP','SAFE AREA BOTTOM','Klavye testi','registerRootComponent(App)'])assert.ok(fixture.includes(token));
});

test('R547 exact Node matrix export preserves existing outputs and rejects symlinks',async()=>{
 const fs=await import('node:fs'),path=await import('node:path'),os=await import('node:os'),cp=await import('node:child_process');
 const native=readFileSync(new URL('../../android-app/app/src/main/assets/device-build/r545-expo-native-candidate.sh',import.meta.url),'utf8');
 const snippet=native.match(/node - "\$apk" "\$aab" <<'COPY'\n([\s\S]+?)\nCOPY\n/);
 assert.ok(snippet,'Exact device exporter must be present');
 const dir=fs.mkdtempSync(path.join(os.tmpdir(),'r547-copy-'));
 try{
  const apk=path.join(dir,'src.apk'),aab=path.join(dir,'src.aab'),outApk=path.join(dir,'out.apk'),outAab=path.join(dir,'out.aab');
  fs.writeFileSync(apk,'APK bytes');fs.writeFileSync(aab,'AAB bytes');
  // Relocate only the two fixed output paths into the disposable test directory.
  const program=snippet[1].replace('"/workspace/r88-output.apk"',JSON.stringify(outApk)).replace('"/workspace/r539-output.aab"',JSON.stringify(outAab));
  const run=()=>cp.spawnSync(process.execPath,['--input-type=commonjs','-',apk,aab],{input:program,encoding:'utf8'});
  const read=p=>fs.readFileSync(p,'utf8');
  let result=run();assert.equal(result.status,0,result.stderr);
  assert.equal(read(outApk),'APK bytes');assert.equal(read(outAab),'AAB bytes');
  fs.unlinkSync(outApk);fs.writeFileSync(outAab,'existing');
  result=run();assert.notEqual(result.status,0);assert.ok(!fs.existsSync(outApk));assert.equal(read(outAab),'existing');
  fs.unlinkSync(outAab);fs.symlinkSync(path.join(dir,'absent'),outAab);
  result=run();assert.notEqual(result.status,0);assert.ok(!fs.existsSync(outApk));assert.ok(fs.lstatSync(outAab).isSymbolicLink());
  fs.unlinkSync(outAab);fs.unlinkSync(aab);fs.symlinkSync(apk,aab);
  result=run();assert.notEqual(result.status,0);assert.ok(!fs.existsSync(outApk));assert.ok(!fs.existsSync(outAab));
 }finally{fs.rmSync(dir,{recursive:true,force:true});}
});


test('R547 v202 candidate fixture pin, Expo aliases and scoped evidence preserve admission',()=>{
 const matrix=read('R88ProjectMatrix.kt');
 assert.match(matrix,/preparePythonFixture\(clone,File\(workspace,"runtime"\)\)/);
 assert.match(matrix,/R543PythonCandidate\.version\(root\)/);
 assert.match(matrix,/R543PythonCandidate\.prepareTemplate\(runtime,version\)/);
 assert.match(matrix,/migrationStage!=null && id==OfflineModuleId\.EXPO_REACT_NATIVE/);
 assert.match(matrix,/libhermesvm\.so/);
 assert.match(matrix,/R547_EXPO_MISSING_ENTRIES=/);
 assert.match(matrix,/ApkVerifier\.Builder\(file\)\.build\(\)\.verify\(\)\.isVerified/);
 const evidence=read('R539DeviceEvidence.kt');
 const focused=evidence.slice(evidence.indexOf('internal suspend fun runExpoOnly'),evidence.indexOf('internal suspend fun runIntegrationOnly'));
 assert.match(focused,/selected=setOf\(target\)/);
 assert.match(focused,/require\(before==after\)/);
 assert.match(focused,/R540_BUILD_MATRIX=NOT_RUN/);
 assert.match(focused,/R540_ACTIVATION=NOT_AUTHORIZED/);
 // Diagnostic ZIP publication is now permitted, but no other publication or selection.
 assert.doesNotMatch(focused,/recordEvidence\(|\.select\(/);
 assert.equal((focused.match(/\.publish\(/g)||[]).length,1);
 assert.match(focused,/export\.publish\(report.toString\(\)\)/);
 const screen=read('../OfflineBuildPackScreen.kt');
 assert.match(screen,/Ağlar kapalı — yalnız Expo testi/);
 assert.match(screen,/Aday hazırlığı • /);
 const timing=read('R540OperationTiming.kt');
 assert.match(timing,/R547_GUEST_CPU=NOT_MEASURED/);
 assert.match(timing,/R547_CPU_SCOPE=APP_PROCESS_ONLY_INCLUDES_OTHER_APP_THREADS/);
});


test('R548 fixed Windows GUI and Python runtime traces remain distinct from ordinary projects',()=>{
 const assets='../../android-app/app/src/main/assets/device-build/';
 const shell=readFileSync(new URL(assets+'r88-project-matrix.sh',import.meta.url),'utf8');
 const windows=shell.slice(shell.indexOf('\n WINDOWS_NATIVE)'),shell.indexOf('\n EXPO_REACT_NATIVE)'));
 assert.match(windows,/add_executable\(r88 WIN32 main.cpp\)/);
 assert.match(windows,/target_link_options\(r88 PRIVATE -static-libgcc -static-libstdc\+\+\)/);
 assert.match(windows,/MessageBoxW\(/);
 assert.match(windows,/APPFORGE_R548_WINDOWS_NATIVE_42/);
 assert.match(windows,/clicked == IDOK \? 0 : 3/);
 const python=readFileSync(new URL(assets+'prepare-offline-pack.sh',import.meta.url),'utf8');
 assert.match(python,/APPFORGE_R548_PYTHON_NORMAL_PROBE:-0/);
 assert.match(python,/r548-python-normal\/MainActivity.kt/);
 assert.match(python,/APPFORGE_R541_PYTHON_PROBE:-0/);
 const matrix=read('R88ProjectMatrix.kt');
 assert.match(matrix,/id==OfflineModuleId.PYTHON_ANDROID && \(targets.size>1 \|\| normalPythonOnly\)/);
 const probe=readFileSync(new URL(assets+'r548-python-normal/MainActivity.kt',import.meta.url),'utf8');
 for(const stage of ['PYTHON_CLASS_BEGIN','PYTHON_START_BEGIN','PYTHON_MODULE_BEGIN','PYTHON_CALL_BEGIN','PYTHON_RESULT_42_PASS'])
   assert.ok(probe.includes(stage));
 assert.match(probe,/AndroidPlatform\(applicationContext\)/);
 assert.match(probe,/getHistoricalProcessExitReasons/);
 assert.match(probe,/prefs.getString\("stage",null\)==null/);
 assert.match(probe,/result=="APPFORGE_R548_PYTHON_42"/);
});
test('R548 Expo matrix inset binding rejects ambiguous generated activities',async()=>{
 const {default:helper}=await import('../../android-app/app/src/main/assets/device-build/r545-expo-native-prebuild.cjs');
 const input='override fun onCreate(state: Bundle?) {\n  super.onCreate(null)\n}';
 const fixed=helper.bindMatrixInsets(input);
 assert.match(fixed,/APPFORGE_R548_MATRIX_INSETS/);
 assert.match(fixed,/mandatorySystemGestures\(\)/);
 assert.match(fixed,/WindowInsets.Type.ime\(\)/);
 assert.match(fixed,/root.requestApplyInsets\(\)/);
 assert.throws(()=>helper.bindMatrixInsets('no anchor'));
 assert.throws(()=>helper.bindMatrixInsets(input+'\n'+input));
 assert.throws(()=>helper.bindMatrixInsets(fixed));
});
test('R548 candidate inventory reuse retains independent clone and final seal checks',()=>{
 const store=read('RuntimeGenerationStore.kt');
 const clone=store.slice(store.indexOf('internal suspend fun <T> withDiagnosticClone'),store.indexOf('internal fun compactInstallArchives'));
 assert.match(clone,/val before=initialVerified\?\.entries \?: inventory\(active,canceled\)/);
 assert.match(clone,/require\(treeDigest\(before\)==stableSeal\)/);
 assert.match(clone,/require\(inventory\(clone,canceled\)==before\)/);
 assert.equal((clone.match(/require\(recheckCandidate\(\)==stableSeal\)/g)||[]).length,2);
 assert.match(clone,/R540TermuxCopySeal.verifyAndRebase/);
 assert.match(clone,/R548_CLONE_SOURCE_INVENTORY_REUSED=YES/);
 assert.match(read('R87PersistentContent.kt'),/stage.stableInventory\(app,id,canceled\)/);
});


test('R548 full candidate checkpoint commits only complete rows and still verifies all final inputs',()=>{
 const e=read('R539DeviceEvidence.kt'), m=read('R88ProjectMatrix.kt'), c=read('R548MatrixCheckpoint.kt');
 assert.match(e,/else if\(historicalRequalification\)R567Requalification.inputs\(app,requireNotNull\(migrationStage\),::checkOffline\)\s+else migrationStage\?\.evidenceInputs\(app,::checkOffline\)[\s\S]*?R548MatrixCheckpoint.open/);
 assert.match(e,/if\(row.startsWith\(id.name\+" PROJECT=PASS "\)\)saved\?\.complete\(id,row\)/);
 assert.match(m,/strictOffline && migrationStage!=null && targets.size==7\)resume\(id\)/);
 assert.match(c,/R540BuildEvidenceBinding.lines\(inputs\)/);
 assert.match(c,/R541ArtifactExport.digest\(input,it.size,checkpoint\)/);
 assert.match(c,/require\(proof\(id,rows\)==row\)/);
 assert.match(c,/StandardCopyOption.ATOMIC_MOVE/);
 assert.match(e,/require\(inputs==after\)[\s\S]*?export.publish[\s\S]*?saved\?\.clearAfterPublication/);
});


test('R548 fixed candidate artifact audit preserves signature and CRC gates and reports unverified policy',()=>{
 const a=read('R548ArtifactAudit.kt'), m=read('R88ProjectMatrix.kt'), e=read('R539DeviceEvidence.kt'), i=read('R541AndroidIntegration.kt');
 assert.match(a,/crc.value==e.crc/);
 assert.match(a,/ApkVerifier.Builder\(file\).build\(\).verify\(\).isVerified/);
 assert.match(a,/R548_AAB_SIGNER_POLICY=NOT_CHECKED BUNDLETOOL_VALIDATE=NOT_RUN/);
 assert.match(a,/R548_ELF_STRTAB_MAPPING/);
 assert.match(m,/R548ArtifactAudit.inspect\(aab,canceled\)/);
 assert.match(m,/R548ArtifactAudit.inspect\(file,canceled\)/);
 assert.match(e,/saved\?\.restore[\s\S]*?R548ArtifactAudit.inspect/);
 assert.match(i,/R548ArtifactAudit.inspect\(dest,checkpoint\)/);
});


test('R548 disposable reflink keeps native durability for published copies and full clone verification',()=>{
 const c=read('RuntimeFileClone.kt'), s=read('RuntimeGenerationStore.kt');
 const n=readFileSync(new URL('../../android-app/app/src/main/cpp/runtime_clone.c',import.meta.url),'utf8');
 assert.match(n,/clone_regular\(env, source, target, 1\)/);
 assert.match(n,/clone_regular\(env, source, target, 0\)/);
 assert.match(n,/O_EXCL/);
 assert.match(n,/!durable \|\| fsync\(out\) == 0/);
 assert.match(c,/check\(!Files.isSameFile\(source,target\)\)/);
 assert.match(s,/if\(durable\)RuntimeFileClone.copy\(file,dst,reflink\)/);
 assert.match(s,/RuntimeFileClone.copyScratch\(file,dst,reflink && attrs.size\(\)>=65536L\)/);
 assert.match(s,/requireCopySpace\(attrs.size\(\)\)/);
 assert.match(s,/R540TermuxCopySeal.verifyAndRebase/);
 assert.match(s,/require\(inventory\(clone,canceled\)==before\)/);
});


test('R548 closed archive readback precedes publication and durable checkpoint clearance',()=>{
 const a=read('R541ArtifactExport.kt'), e=read('R539DeviceEvidence.kt');
 assert.match(a,/zip.finish\(\);zip.flush\(\);raw.fd.sync\(\);zip.close\(\);closed=true[\s\S]*?verifyPrepared\(temp,[\s\S]*?Files.move\(temp.toPath\(\),target.toPath\(\),StandardCopyOption.ATOMIC_MOVE\)[\s\S]*?RuntimeFileClone.sync\(root,true\)/);
 assert.match(a,/crc.value==e.crc/);
 assert.match(a,/names==proof.keys\+text.keys/);
 assert.match(e,/val archive=export.publish\(results.toString\(\)\)[\s\S]*?migrationStage.recordEvidence\(app,results.toString\(\)\)[\s\S]*?saved\?\.clearAfterPublication/);
 assert.match(e,/R548_EXPORT_READBACK=PASS/);
});


test('R553 reuses only the freshly verified donor inventory in a single stableInventory call',()=>{
 const source=read('R540MigrationStage.kt');
 const origin=source.slice(source.indexOf('private fun evidenceOrigin('),source.indexOf('internal fun stableDigest('));
 const stable=source.slice(source.indexOf('internal fun stableInventory('),source.indexOf('private fun localInventory('));
 assert.equal((origin.match(/donor\.localInventory\(/g)||[]).length,1);
 assert.ok(origin.indexOf('require(verified.digest==ref.seal)')<origin.indexOf('onVerified(verified)'));
 assert.ok(origin.indexOf('require(R549MixedGeneration.read(home)==mixed)')<origin.indexOf('onVerified(verified)'));
 assert.match(stable,/val origin=evidenceOrigin\(context,id,canceled\)\{donorInventory=it\}/);
 assert.match(stable,/requireNotNull\(donorInventory\)/);
 assert.match(stable,/require\(it.digest==ref.seal\)/);
 assert.match(stable,/require\(origin===this && donorInventory==null\)/);
 assert.doesNotMatch(stable,/origin\.localInventory\(/);
 assert.match(stable,/require\(R549MixedGeneration.read\(home\)==route\)/);
 assert.equal((stable.match(/\blocalInventory\(/g)||[]).length,1);
});


test('R553 mixed evidence verifies each routed root at one gate per evidence collection',()=>{
 const s=read('R540MigrationStage.kt');
 const e=s.slice(s.indexOf('internal fun evidenceInputs('),s.indexOf('internal fun recordGenerationReferences('));
 assert.equal((e.match(/verifyMixedWithObjects\(app,requireNotNull\(verifiedPlan\),canceled,objects\)/g)||[]).length,1);
 assert.match(e,/if\(id !in references\)\{[\s\S]*?inputs\["ROOT_"\+id.name\]=localInventory\(app,id,canceled,objects\).digest/);
 assert.match(e,/require\(checkedReferences==references.keys\)/);
 assert.ok(e.indexOf('val checkedReferences=verifyMixedWithObjects(')<e.indexOf('inputs.put("ROOT_"+owner.name,reference.seal)'));
 assert.ok(e.indexOf('inputs.put("ROOT_"+owner.name,reference.seal)')<e.indexOf('require(inputs.keys==R540BuildEvidenceBinding.keys)'));
 assert.match(e,/require\(mixed==null\)/);
});


test('R553 evidence uses one bounded shared object session for local and routed owners',()=>{
 const s=read('R540MigrationStage.kt');
 const e=s.slice(s.indexOf('internal fun evidenceInputs('),s.indexOf('internal fun recordGenerationReferences('));
 assert.equal((e.match(/R553SharedVerificationSession\(\)/g)||[]).length,1);
 assert.match(e,/localInventory\(app,id,canceled,objects\)/);
 assert.match(e,/verifyMixedWithObjects\(app,requireNotNull\(verifiedPlan\),canceled,objects\)/);
 assert.match(s,/donor.localInventory\(app,owner,check,objects\).digest/);
 const o=read('R553SharedVerificationSession.kt');
 assert.match(o,/proof\(\)/);
 assert.match(o,/require\(before==previous\)/);
 assert.match(o,/require\(before==after\)/);
 assert.match(o,/if\(after!=null && proofs.size<100000\)/);
});


test('R553 completed resume and mixed install skip avoid an extra donor content scan',()=>{
 const s=read('R540MigrationStage.kt');
 const resume=s.slice(s.indexOf('val resumedRoute='),s.indexOf('// The host is an independently pinned'));
 assert.match(resume,/resume.verifyMixed\(app,requireNotNull\(resumePlan\)\)/);
 assert.match(resume,/require\(resumedRefs==resumedRoute\?\.refs.orEmpty\(\).map\{it.owner\}.toSet\(\)\)/);
 assert.match(resume,/else if\(id in resumedRefs\)true/);
 assert.doesNotMatch(resume,/stableDigest\(/);
 assert.match(resume,/R549MixedGeneration.read\(resume.checkedHome\(app\)\)==resumedRoute/);
 const skip=s.slice(s.indexOf('if(id in referencedOwners)'),s.indexOf('// Existing complete owners'));
 assert.match(skip,/require\(route.refs.map\{it.owner\}.toSet\(\)==referencedOwners\)/);
 assert.doesNotMatch(skip,/stableDigest\(/);
 assert.match(s,/if\(referencedOwners.isNotEmpty\(\)\)require\(candidate.verifyMixed/);
});


test("R554 targeted Expo retains exactly its own audited outputs without promotion",()=>{
 const a=read("R541ArtifactExport.kt"), e=read("R539DeviceEvidence.kt");
 const block=e.slice(e.indexOf("internal suspend fun runExpoOnly"),e.indexOf("internal suspend fun runIntegrationOnly"));
 assert.match(a,/if\(expoOnly\)expected.filterKeys\{it.startsWith\("EXPO_REACT_NATIVE\/"\)\}/);
 assert.match(block,/expoOnly=true/);
 assert.match(block,/onArtifact=\{owner,file,size,sha->[\s\S]*?require\(owner==target\)[\s\S]*?export.add\(owner,file,size,sha\)/);
 assert.match(block,/require\(before==after\)[\s\S]*?R540_ACTIVATION=NOT_AUTHORIZED[\s\S]*?export.publish\(report.toString\(\)\)/);
 assert.match(block,/R541_EXPORT=READY/);
 assert.doesNotMatch(block,/recordEvidence\(|R540_BUILD_MATRIX=PASS/);
});


test("R554 retained archive history uses the same constrained resolver and readback exporter",()=>{
 const a=read("R541ArtifactExport.kt"), s=read("../OfflineBuildPackScreen.kt");
 assert.match(a,/fun history\(noBackup:File\):List<File> =/);
 assert.match(a,/resolve\(noBackup,it.name\)/);
 assert.match(s,/R568ArtifactHistory.history\(context.noBackupFilesDir\)/);
 assert.match(s,/r541Pending=name;r541Save.launch\(R568ArtifactHistory.displayName\(name\)\)/);
});


test("R554 diagnostic installation verifies local archive before explicit Android handoff",()=>{
 const a=read("R541ArtifactExport.kt"), h=read("R554DiagnosticApk.kt"), s=read("../OfflineBuildPackScreen.kt");
 assert.match(a,/require\(path in apkPaths\(name\)\)/);
 assert.match(a,/verifyPrepared\(archive,proof,report,checkpoint\)/);
 assert.match(h,/ApkVerifier.Builder\(temp\)/);
 assert.match(h,/info.packageName!=app.packageName/);
 assert.match(s,/FLAG_GRANT_READ_URI_PERMISSION/);
 assert.match(s,/canRequestPackageInstalls\(\)/);
 assert.doesNotMatch(h,/\.select\(|\.rollback\(|recordEvidence\(/);
});


test("R554 named APK handoff and individual SAF export preserve canonical evidence paths",()=>{
 const a=read("R541ArtifactExport.kt"), h=read("R554DiagnosticApk.kt"), s=read("../OfflineBuildPackScreen.kt");
 assert.match(a,/EXPO_REACT_NATIVE\/r88-output.apk"->"Expo-React-Native.apk"/);
 assert.match(h,/File\(version,R541ArtifactExport.apkDisplayName\(path\)\)/);
 assert.match(s,/r554ApkSave.launch\(R541ArtifactExport.apkDisplayName\(apkPath\)\)/);
 assert.match(s,/R554_APK_EXPORT_READBACK/);
});


test("R555 cross-engine census binds verified roots and donor seals without mutation",()=>{
 const a=read("R555SharedEnginePlan.kt"),s=read("../OfflineBuildPackScreen.kt");
 assert.match(a,/generation.verifiedInventory\(check\)/);
 assert.match(a,/R549ToolProjection.verify\(/);
 assert.match(a,/R549ArchiveProjection.verify\(/);
 assert.match(a,/require\(seals\[origin\]==seal\)/);
 assert.match(a,/R555_PHYSICAL_SAVINGS=NOT_MEASURED/);
 assert.match(a,/R555_ROOT_REUSE_AUTHORIZATION=NO/);
 assert.doesNotMatch(a,/Files.delete|Files.move|\.select\(|\.rollback\(/);
 assert.match(s,/startR555SharedEnginePlan\(context\)/);
});


test("R555 npm content uses verified byte-addressed projection only",()=>{
 const a=read("R549ToolProjection.kt"), n=read("R555NpmContent.kt");
 assert.match(n,/content-v2\/sha512/);
 assert.match(n,/MessageDigest.getInstance\("SHA-512"\)/);
 assert.match(n,/MessageDigest.getInstance\("SHA-256"\)/);
 assert.match(a,/R555NpmContent.requireContent\(rel,file\(root,rel\),e,canceled\)[\s\S]*?val plan=Plan/);
 assert.match(a,/R91PackedObject.materializeDisposable[\s\S]*?R555NpmContent.requireContent\(rel,dest,e,canceled\)/);
});


test("R555 Ubuntu payload expansion stays reversible and excludes aliases",()=>{
 const a=read("R549ToolProjection.kt"), u=read("R549UbuntuContent.kt"), s=read("../OfflineBuildPackScreen.kt");
 assert.match(u,/usr\/include\//);
 assert.match(u,/e.executable/);
 assert.match(a,/R549UbuntuContent.independent\(original\)/);
 assert.match(a,/!R549UbuntuContent.coveredByAlias\(rel,ubuntuAliases\)/);
 assert.match(a,/R91PackedObject.materializeDisposable/);
 assert.match(s,/progress=\{r540Result.value="Ortak motor • "\+it\}\)/);
});


test("R555 Python wheel projection is restricted to package cache payloads and shape checks",()=>{
 const a=read("R549ToolProjection.kt"), p=read("R555PythonWheelContent.kt"), c=read("R555SharedEnginePlan.kt");
 assert.match(p,/root\/\[\.\]cache\/pip\/wheels/);
 assert.match(p,/R525Digest.FileHasher\(\).sha\(file,check\)/);
 assert.match(p,/listOf\("WHEEL","METADATA","RECORD"\)/);
 assert.match(a,/R555PythonWheelContent.requireContent\(rel,file\(root,rel\),e,canceled\)[\s\S]*?val plan=Plan/);
 assert.match(a,/R555PythonWheelContent.requireContent\(rel,dest,e,canceled\)/);
 assert.match(c,/R555_WHEEL_FORMAT_PROOF=NOT_RUN_IN_CENSUS/);
});


test("R555 Rust library projection extends small sysroot payloads without crate store duplication",()=>{
 const a=read("R549ToolProjection.kt"), r=read("R555RustContent.kt"), c=read("R555SharedEnginePlan.kt");
 assert.match(r,/lib\/rustlib\//);
 assert.match(r,/rlib\|rmeta\|a/);
 assert.match(a,/if\(R555RustContent.eligible\(relative,e\)\)return true/);
 assert.match(c,/R555_PINNED_CRATE_STORE=EXISTING_SEPARATE_NAMESPACE_NOT_COUNTED/);
});


test("R555 Windows content shares exact CMake and MinGW payloads, not the Portable host",()=>{
 const a=read("R549ToolProjection.kt"), n=read("R555WindowsContent.kt"), c=read("R555SharedEnginePlan.kt");
 assert.match(n,/windows-native-v1\/cmake-/);
 assert.match(n,/android-sdk\/cmake\//);
 assert.match(n,/x86_64-w64-mingw32/);
 assert.match(a,/if\(R555WindowsContent.eligible\(relative,e\)\)return true/);
 assert.match(c,/R555_WINDOWS_PORTABLE_HOST=EXISTING_SEPARATE_NAMESPACE_NOT_COUNTED/);
});


test("R555 Android tool payloads include assembled NDK target and keep pinned witnesses private",()=>{
 const a=read("R549ToolProjection.kt"), n=read("R555AndroidToolContent.kt"), c=read("R555SharedEnginePlan.kt");
 assert.match(n,/r543-ndk30\/target/);
 assert.match(n,/protectedR30/);
 assert.match(n,/e.executable/);
 assert.match(a,/if\(R555AndroidToolContent.eligible\(relative,e\)\)return true/);
 assert.match(c,/androidToolPrivate/);
});


test("R556 base payload projection requires fresh vendor snapshot and exact unchanged entries",()=>{
 const a=read("R549ToolProjection.kt"), b=read("R556UbuntuBaseContent.kt"), i=read("IsolatedModuleInstallerV3.kt");
 assert.match(b,/BaseRuntimeOwnership.paths\(root\)/);
 assert.match(b,/snapshot\[relative\]==e/);
 assert.match(i,/migrationStage!=null && freshBaseline/);
 assert.match(a,/R556UbuntuBaseContent.unchanged\(rel,e,baseline\)/);
 assert.match(a,/R549UbuntuContent.independent\(original\)/);
 assert.match(a,/R91PackedObject.materializeDisposable/);
});


test("R556 raw projection restore uses isolated optional FICLONE with verified fallback",()=>{
 const a=read("R549ToolProjection.kt");
 assert.match(a,/RuntimeFileClone.supported\(root,false\)/);
 assert.match(a,/RuntimeFileClone.copyScratch\(obj.toPath\(\),dest.toPath\(\),true\)/);
 assert.match(a,/hasher.sha\(dest,canceled\)==e.digest/);
 assert.match(a,/else R91PackedObject.materializeDisposable/);
 assert.match(a,/store.acceptanceInventory\(canceled\)==before\+plan.entries/);
 assert.doesNotMatch(a,/Files.createLink\(/);
});


test("R558 retirement review never deletes or weakens quarantine and protects donors and selections",()=>{
 const a=read("R558RetirementReview.kt"),s=read("../OfflineBuildPackScreen.kt");
 assert.match(a,/REFERENCED_DONOR/);
 assert.match(a,/PRODUCTION_OR_ROLLBACK/);
 assert.match(a,/R558_RETIREMENT_AUTHORIZED=NO/);
 assert.match(a,/R558_GC_QUARANTINE_GATE=UNCHANGED/);
 assert.match(a,/hashDuplicates=false/);
 assert.doesNotMatch(a,/Files.delete|Files.move|\.select\(|\.rollback\(/);
 assert.match(s,/startR558RetirementReview\(context,keep\)/);
});


test("R559 acceptance checkpoint binds current full matrix and export to actual UID storage without authorization",()=>{
 const a=read("R559AcceptanceCheckpoint.kt");
 assert.match(a,/stage.reviewBuildEvidence\(app,check\)/);
 assert.match(a,/R541ArtifactExport.verifyPrepared\(archive,proof,report,check\)/);
 assert.match(a,/R553StorageOptimization.appSize\(app\)/);
 assert.match(a,/R559_ANDROID_RUNTIME=NOT_VERIFIED/);
 assert.match(a,/R559_RETIREMENT_AUTHORIZED=NO/);
 assert.doesNotMatch(a,/Files.delete|Files.move|\.select\(|\.rollback\(/);
});


test("R560 interrupted recovery preserves original journal and gates partial owner repair",()=>{
 const a=read("R560InterruptedRecovery.kt"),u=read("R549UpdateTransaction.kt"),m=read("R540MigrationStage.kt");
 assert.match(a,/requireBridge/);
 assert.match(a,/preservationRecordState\(\)=="PREPARING"/);
 assert.match(a,/requireOwnerMutable/);
 assert.match(a,/R560_RECOVERY_COMPLETED_OWNER_INVALID/);
 assert.match(u,/r560-recovery-transaction-v1.txt/);
 assert.match(m,/R560InterruptedRecovery.rebindIfNeeded/);
 assert.match(m,/R560InterruptedRecovery.preserve/);
 assert.doesNotMatch(a,/Files.delete|deleteRecursively/);
});


test("R561 foreground handshake and bounded local heartbeat preserve offline ownership",()=>{
 const screen=read("../OfflineBuildPackScreen.kt"), service=read("../R540OfflineService.kt"), journal=read("R549CrashJournal.kt");
 assert.match(screen,/while\(offlineForegroundToken!=token\)/);
 assert.ok(screen.indexOf("R561_FOREGROUND_READY_TIMEOUT")<screen.indexOf("R540MigrationStage.reopen(app,stageId)",screen.indexOf("R561_FOREGROUND_READY_TIMEOUT")));
 assert.match(service,/acquire\(6\*60\*60\*1000L\)[\s\S]*?offlineServiceReady\(token\)/);
 assert.match(service,/nextHeartbeat=now\+15_000L/);
 assert.match(service,/START_NOT_STICKY/);
 assert.match(service,/onTaskRemoved\(rootIntent:Intent\?\)/);
 assert.match(journal,/R561_LAST_HEARTBEAT_MS/);
 assert.match(journal,/R561_TASK_REMOVED_MS/);
 assert.match(journal,/getString\("token",null\)!=token \|\| p.getString\("state",null\)!="RUNNING"/);
});


test("R562 complete stage bridge preserves prior identities and fixed-fixture checkpoints",()=>{
 const r=read("R560InterruptedRecovery.kt"), u=read("R549UpdateTransaction.kt"), p=read("R549EngineInputPlan.kt"), e=read("R539DeviceEvidence.kt"), c=read("R548MatrixCheckpoint.kt"), j=read("R549CrashJournal.kt"), m=read("R88ProjectMatrix.kt");
 assert.match(r,/requireCompleteBridge/);
 assert.match(r,/old.completed==R548EngineSpec.installOrder/);
 assert.match(r,/prior.copy\(apk=current.apk\)==next/);
 assert.match(r,/R560_ORIGINAL_SIGNER_REQUIRED/);
 assert.match(u,/r562-complete-recovery-transaction-v1.txt/);
 assert.match(u,/R562_COMPLETE_RECOVERY_IMMUTABLE/);
 assert.match(p,/completeRecoveryActive\(home\)/);
 assert.match(e,/val saved=if\(detachedProof!=null \|\| packedTrial!=null \|\| r608!=null\)null else if\(migrationStage!=null\)R548MatrixCheckpoint.open/);
 assert.match(c,/r562-matrix-checkpoint-previous/);
 assert.match(c,/R562_PREVIOUS_CHECKPOINT_PROTECTED/);
 assert.match(j,/R562_COMPILER_TAIL/);
 assert.match(m,/if\(recordCompilerTail && strictOffline && migrationStage!=null\)R549CrashJournal.compilerTail/);
});


test("R563 only a valid binding-only slot may be recycled without historical preservation",()=>{
 const c=read("R548MatrixCheckpoint.kt");
 assert.match(c,/val emptyBindingOnly=Files.isRegularFile\(record.toPath\(\),LinkOption.NOFOLLOW_LINKS\)/);
 assert.match(c,/root.list\(\)\?\.toSet\(\)==setOf\("binding"\)/);
 assert.match(c,/if\(emptyBindingOnly\)\{[\s\S]*?removeOwned\(root\)[\s\S]*?else\{[\s\S]*?R562_PREVIOUS_CHECKPOINT_PROTECTED[\s\S]*?Files.move\(root.toPath\(\),previous.toPath\(\),StandardCopyOption.ATOMIC_MOVE\)/);
});


test('R567 and R568 preserve original acceptance and isolate new archive and checkpoint namespace',()=>{
 const e=read('R539DeviceEvidence.kt'), r=read('R567Requalification.kt'), h=read('R568ArtifactHistory.kt');
 assert.match(e,/val evidenceHome=if\(historicalRequalification\)R567Requalification.namespace/);
 assert.match(e,/R548MatrixCheckpoint.open\(evidenceHome,/);
 assert.match(e,/R541ArtifactExport.directory\(evidenceHome\)/);
 assert.equal((e.match(/if\(!historicalRequalification\)migrationStage.recordEvidence/g)||[]).length,2);
 assert.match(e,/if\(!historicalRequalification\)migrationStage.recordGenerationReferences/);
 assert.match(r,/R564StorageAudit.historicalUnderMutation/);
 assert.match(h,/R567Requalification.existingNamespace/);
 assert.match(h,/R541ArtifactExport.resolve/);
 assert.match(h,/R541ArtifactExport.extractApk/);
});


test('R577 detached full matrix never replays pre-detach checkpoints and recovery is proof-bound',()=>{
 const e=read('R539DeviceEvidence.kt'), r=read('R576FinalRetirement.kt');
 assert.match(e,/R574RetirementHolding.detachedProof\(app,::checkOffline\)/);
 assert.match(e,/R576_FRESH_MATRIX_NO_REPLAY=YES/);
 assert.match(r,/R577_RECOVERY_PROOF_CHANGED/);
 assert.match(r,/R574RetirementHolding.treeProof\(p,File\(hold,id\),check\)/);
 assert.match(r,/R574RetirementHolding.treeProof\(p,root,check\)==hashes.getValue\(id\)/);
 const hold=read('R574RetirementHolding.kt'), tree=read('R575TreeProof.kt');
 assert.match(hold,/if\(p.relocatable\)R575TreeProof.scanRelocatable\(root,check\) else R575TreeProof.scan\(root,check\)/);
 assert.match(r,/require\(it.sha==p.treeSeals.getValue\(id\)\)/);
 assert.match(tree,/if\(relocatable && depth==0\)"ROOT_RENAME_MTIME" else before.lastModifiedTime\(\).toString\(\)/);
 assert.match(tree,/if\(relocatable\)"R602_RELOCATABLE_TREE_V2" else "R575_PHYSICAL_TREE_V1"/);
 assert.match(tree,/out.write\(fileDigest.digest\(\)\)/);
 assert.match(hold,/val relocatable:Boolean=false\)/);
 assert.match(hold,/if\(p.relocatable\)"R602_HOLD_V3" else "R575_HOLD_V2"/);
 assert.match(hold,/l.first\(\) in setOf\("R575_HOLD_V2","R602_HOLD_V3"\)/);
 assert.match(hold,/rows.associate\{it\[0\] to it\[2\]\},l.first\(\)=="R602_HOLD_V3"\)/);
 assert.match(hold,/R602_LEGACY_EQUIVALENCE=NOT_ESTABLISHED/);
 assert.match(hold,/R602_PERMANENT_RETIREMENT_AUTHORIZED=NO/);
 assert.match(r,/R564StorageAudit.historicalUnderMutation/);
});

test('R604 packed trial is explicit, fresh, verified, and does not overwrite historical authority',()=>{
 const e=read('R539DeviceEvidence.kt'), p=read('R604PackedTrial.kt'), c=read('R604PackedPayload.kt'),
   r=read('R603StorageRetirement.kt'), ui=read('../OfflineBuildPackScreen.kt'), clone=read('RuntimeGenerationStore.kt');
 assert.match(e,/val inputs=if\(packedTrial!=null\)R603StorageRetirement.completedInputs/);
 assert.match(e,/val after=if\(packedTrial!=null\)R603StorageRetirement.completedInputs/);
 assert.match(e,/packedTrial\?\.finish\(matrixPassed && integrationPassed\)/);
 assert.match(e,/R604_FRESH_MATRIX_NO_REPLAY=YES/);
 assert.match(p,/R549ScratchLifecycle.register\(app,work\)/);
 assert.match(p,/R549ScratchLifecycle.removeOwned\(requireNotNull\(cache\),work\)/);
 assert.match(p,/R604_RAW_ROOT_RETIREMENT=NOT_AUTHORIZED/);
 assert.match(r,/currentExport\(app,current\+\("STUDIO_APK" to p.apk\),p,i,check\)/);
 assert.match(c,/R604_PAYLOAD_HASH/);
 assert.match(c,/R604_PARENT_NOT_DIRECTORY/);
 assert.match(c,/R604_ARCHIVE_MEMBERS/);
 assert.match(clone,/packedCopy\(clone,before,requireNotNull\(stableSeal\)\)[\s\S]*?require\(inventory\(clone,canceled\)==before\)/);
 assert.match(ui,/retainArtifacts=true,packedTrial=true/);
 assert.match(ui,/if\(r540Evidence.value.isBlank\(\)\)r540Evidence.value=report/);
});
