"use strict";
// Fixed candidate fixture only; no imported source or architecture downgrade.
const fs=require("node:fs"),path=require("node:path"),crypto=require("node:crypto"),assert=require("node:assert/strict"),cp=require("node:child_process");
const sha=b=>crypto.createHash("sha256").update(b).digest("hex");

const pin=require("./r545-hermes-arm64-pin.json");
const compilerRelative="node_modules/hermes-compiler/hermesc/linux64-bin/hermesc";
const binding='    hermesCommand = new File(rootDir, "../'+compilerRelative+'").canonicalPath';

// Fixed generated Expo fixture only. An active template assignment must be
// replaced, not shadowed by a duplicate. Never pass %OS-BIN% to RNGP on ARM64.
function bindHermes(gradle){
 const blocks=[...gradle.matchAll(/^([ \t]*)react[ \t]*\{[ \t]*$/gm)];
 assert.equal(blocks.length,1,"R547_HERMES_REACT_BLOCK_UNEXPECTED");
 const active=[...gradle.matchAll(/^[ \t]*hermesCommand\b[^\r\n]*$/gm)];
 assert.ok(active.length<=1,"R547_HERMES_DUPLICATE_ASSIGNMENT");
 if(active.length===1){
  assert.match(active[0][0],/^[ \t]*hermesCommand[ \t]*=[ \t]*.+%OS-BIN%\/hermesc["'][ \t]*$/);
  gradle=gradle.replace(active[0][0],binding);
 }else{
  gradle=gradle.replace(blocks[0][0],blocks[0][0]+"\n"+binding);
 }
 const assigned=[...gradle.matchAll(/^[ \t]*hermesCommand\b[^\r\n]*$/gm)];
 assert.deepEqual(assigned.map(m=>m[0]),[binding]);
 return gradle;
}
function verifyInstalledCompiler(){
 assert.equal(process.arch,"arm64");
 const compiler=path.resolve(compilerRelative);
 assert.equal(fs.realpathSync(compiler),compiler);
 const stat=fs.lstatSync(compiler);
 assert.ok(stat.isFile()&&stat.size===pin.compilerBytes);
 fs.accessSync(compiler,fs.constants.X_OK);
 const bytes=fs.readFileSync(compiler);
 assert.equal(sha(bytes),pin.compilerSha256);
 assert.equal(bytes.subarray(0,6).toString("hex"),"7f454c460201");
 assert.equal(bytes.readUInt16LE(18),183);
 const scratch=fs.mkdtempSync(path.resolve(".r547-hermes-proof-"));
 try{
  fs.writeFileSync(path.join(scratch,"fixture.js"),'function sum(a,b){return a+b;} print("R545_HERMES_"+sum(19,23));\n',{flag:"wx"});
  cp.execFileSync(compiler,["-version"],{cwd:scratch,stdio:"inherit",timeout:30000});
  cp.execFileSync(compiler,["-emit-binary","-out","fixture.hbc","fixture.js","-O","-output-source-map"],{cwd:scratch,stdio:"inherit",timeout:30000});
  const hbc=fs.readFileSync(path.join(scratch,"fixture.hbc"));
  assert.equal(hbc.subarray(0,8).toString("hex"),"c61fbc03c103191f");
  assert.equal(hbc.readUInt32LE(8),pin.bytecodeVersion);
  assert.equal(sha(hbc),pin.referenceFixtureSha256);
  assert.ok(fs.statSync(path.join(scratch,"fixture.hbc.map")).size>0);
 }finally{fs.rmSync(scratch,{recursive:true,force:true});}
 console.log("R547_HERMES_ARM64_COMPILER_PROOF=PASS BYTECODE=99");
}
// The SDK58 fixed fixture bypassed the previous SDK54 activity inset hook.
 // Apply the platform inset contract only to the generated matrix activity.
function bindMatrixInsets(source){
 const anchor=/^[ \t]*super\.onCreate\(null\)[ \t]*$/gm;
 const matches=[...source.matchAll(anchor)];
 assert.equal(matches.length,1,"R548_EXPO_ACTIVITY_ANCHOR");
 assert.ok(!source.includes("APPFORGE_R548_MATRIX_INSETS"),"R548_EXPO_INSETS_DUPLICATE");
 const code=`
    // APPFORGE_R548_MATRIX_INSETS
    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
    window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    if (android.os.Build.VERSION.SDK_INT >= 30) {
      window.setDecorFitsSystemWindows(false)
      window.insetsController?.show(android.view.WindowInsets.Type.systemBars())
      val root = findViewById<android.view.View>(android.R.id.content)
      root.setOnApplyWindowInsetsListener { view, insets ->
        val bars = insets.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.systemBars() or
            android.view.WindowInsets.Type.displayCutout() or android.view.WindowInsets.Type.mandatorySystemGestures())
        val ime = insets.getInsets(android.view.WindowInsets.Type.ime())
        view.setPadding(maxOf(bars.left, ime.left), maxOf(bars.top, ime.top),
            maxOf(bars.right, ime.right), maxOf(bars.bottom, ime.bottom))
        insets
      }
      root.post { root.requestApplyInsets() }
    }
`;
 return source.replace(matches[0][0],matches[0][0]+"\n"+code);
}
module.exports={bindHermes,bindMatrixInsets};
function main(){
const lockHash=sha(fs.readFileSync("package-lock.json"));
const pkg=JSON.parse(fs.readFileSync("package.json"));
assert.equal(pkg.main,"index.js");
const fields=["dependencies","devDependencies","optionalDependencies","peerDependencies"];
const before=JSON.stringify(fields.map(f=>pkg[f]||{}));
const config=JSON.parse(fs.readFileSync("app.json"));
const matrix=process.env.APPFORGE_R545_MATRIX_EXPORT==="1";
if(matrix)assert.equal(process.env.APPFORGE_DEVICE_OFFLINE,"1");
const packageId=matrix?"com.appforge.r88offline":"com.appforge.research.r545";
assert.equal(config.expo.android.package,packageId);
assert.equal(config.expo.jsEngine,"hermes");
assert.ok(!fs.existsSync("android")&&!fs.existsSync("ios"));
for(const [n,v] of Object.entries({expo:"58.1.2","react-native":"0.88.2","hermes-compiler":"260318099.0.5"})){
 assert.equal(JSON.parse(fs.readFileSync(path.join("node_modules",n,"package.json"))).version,v);
}
verifyInstalledCompiler();
cp.execFileSync(process.execPath,["node_modules/expo/bin/cli","prebuild","--platform","android","--no-install","--clean"],{stdio:"inherit"});
assert.equal(sha(fs.readFileSync("package-lock.json")),lockHash);
assert.equal(JSON.stringify(fields.map(f=>JSON.parse(fs.readFileSync("package.json"))[f]||{})),before);
const wrapper=fs.readFileSync("android/gradle/wrapper/gradle-wrapper.properties","utf8");
assert.match(wrapper,/distributionUrl=.*\/gradle-9\.4\.1-bin\.zip/);
const props=fs.readFileSync("android/gradle.properties","utf8");
assert.match(props,/^hermesEnabled=true\s*$/m);assert.doesNotMatch(props,/^newArchEnabled=false\s*$/m);
const gradle=fs.readFileSync("android/app/build.gradle","utf8");
const ids=[...gradle.matchAll(/applicationId\s*(?:=\s*)?["']([^"']+)["']/g)].map(x=>x[1]);
assert.deepEqual(ids,[packageId]);
const bound=bindHermes(gradle);
fs.writeFileSync("android/app/build.gradle",bound);
assert.equal(fs.readFileSync("android/app/build.gradle","utf8"),bound);
if(matrix){
 const activity=path.join("android/app/src/main/java",...packageId.split("."),"MainActivity.kt");
 const beforeActivity=fs.readFileSync(activity,"utf8");
 const fixed=bindMatrixInsets(beforeActivity);
 fs.writeFileSync(activity,fixed);
 assert.equal(fs.readFileSync(activity,"utf8"),fixed);
 console.log("R548_EXPO_MATRIX_INSETS=APPLIED_RUNTIME_NOT_RUN");
}
console.log("R547_HERMES_GRADLE_BINDING=PASS HOST=ARM64 PLACEHOLDER=NO");
console.log("R545_EXPO58_NATIVE_PREBUILD=PASS GRADLE=9.4.1 ACTIVATION=NO");
}
if(require.main===module)main();
