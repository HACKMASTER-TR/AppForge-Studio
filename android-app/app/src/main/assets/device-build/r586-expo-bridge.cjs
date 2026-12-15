"use strict";
// Only a disposable fixed Expo58/RN0.88 prebuild. Fail closed on template drift.
const fs=require("node:fs"),path=require("node:path"),assert=require("node:assert/strict");
const runtime="/workspace/runtime";
const id="com.appforge.r586.expo";
const dir=path.join("android/app/src/main/java",...id.split("."));
function once(text,from,to){
 assert.equal(text.split(from).length,2,"R586_EXACT_ANCHOR");
 return text.replace(from,()=>to);
}
function put(file,data){
 fs.mkdirSync(path.dirname(file),{recursive:true});
 fs.writeFileSync(file,data,{flag:"wx"});
}
const app=JSON.parse(fs.readFileSync("app.json","utf8"));
assert.equal(app.expo.android.package,id);
assert.equal(JSON.parse(fs.readFileSync("node_modules/react-native/package.json")).version,"0.88.2");
const main=path.join(dir,"MainApplication.kt");
const original=fs.readFileSync(main,"utf8");
const anchor="PackageList(this).packages.apply {";
const updated=once(original,anchor,anchor+"\n          add(R586Package())");
fs.writeFileSync(main,updated);
put(path.join(dir,"R586Package.kt"),[
 "package "+id,
 "import com.facebook.react.ReactPackage",
 "import com.facebook.react.bridge.*",
 "import com.facebook.react.uimanager.ViewManager",
 "class R586Package : ReactPackage {",
 " override fun createNativeModules(context: ReactApplicationContext): List<NativeModule> = listOf(R586Module(context))",
 " override fun createViewManagers(context: ReactApplicationContext): List<ViewManager<*, *>> = emptyList()",
 "}",
 "class R586Module(context: ReactApplicationContext): ReactContextBaseJavaModule(context) {",
 " override fun getName() = \"AppForgeR586\"",
 " @ReactMethod fun answer(promise: Promise) {",
 "  try { System.loadLibrary(\"r88\"); promise.resolve(com.appforge.r88.Native.answer()) }",
 "  catch (e: Throwable) { promise.reject(\"R586_NATIVE\", e) }",
 " }",
 "}"
].join("\n"));
put("android/app/src/main/java/com/appforge/r88/Native.java",fs.readFileSync(path.join(runtime,"Native.java")));
put("android/app/src/main/jniLibs/arm64-v8a/libr88.so",fs.readFileSync(path.join(runtime,"libr88.so")));
const data=fs.readFileSync("r586-data.json");
assert.equal(JSON.parse(data).value,42);
assert.deepEqual(data,fs.readFileSync(path.join(runtime,"r586-data.json")));
put("android/app/src/main/assets/r586-data.json",data);
const gradle="android/app/build.gradle";
const g=fs.readFileSync(gradle,"utf8");
fs.writeFileSync(gradle,g+"\nandroid { packaging { jniLibs { keepDebugSymbols += ['**/libr88.so'] } } }\n");
console.log("R586_EXPO_BRIDGE_STAGED=PASS");
