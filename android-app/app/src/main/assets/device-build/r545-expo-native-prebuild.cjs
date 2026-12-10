"use strict";
// Fixed candidate fixture only; no imported source or architecture downgrade.
const fs=require("node:fs"),path=require("node:path"),crypto=require("node:crypto"),assert=require("node:assert/strict"),cp=require("node:child_process");
const sha=b=>crypto.createHash("sha256").update(b).digest("hex");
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
console.log("R545_EXPO58_NATIVE_PREBUILD=PASS GRADLE=9.4.1 ACTIVATION=NO");
