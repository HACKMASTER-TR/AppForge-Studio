'use strict';
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const assert = require('node:assert/strict');
const ignored = new Set(['target','node_modules','.git','.gradle','.expo','.next','appforge-rust']);

function directory(p) {
  if (!fs.lstatSync(p).isDirectory() || fs.realpathSync(p) !== p)
    throw new Error('R513 unsafe directory');
}
function regular(p, limit) {
  const stat = fs.lstatSync(p);
  if (!stat.isFile() || fs.realpathSync(p) !== p || stat.size < 1 || stat.size > limit)
    throw new Error('R513 unsafe or oversized file: '+path.basename(p));
  return stat;
}
function json(p, limit) { regular(p,limit); return JSON.parse(fs.readFileSync(p,'utf8')); }
function digest(p) { return crypto.createHash('sha256').update(fs.readFileSync(p)).digest('hex'); }
function sourceDigest(root) {
  const files=[]; let bytes=0;
  function scan(dir) {
    directory(dir);
    for (const name of fs.readdirSync(dir)) {
      const file=path.join(dir,name), st=fs.lstatSync(file);
      if (st.isDirectory()) {
        if (name==='.git' || ((dir===root || fs.existsSync(path.join(dir,'Cargo.toml'))) && ignored.has(name))) continue;
        scan(file);
      } else {
        if (!st.isFile() || fs.realpathSync(file)!==file) throw new Error('R513 unsafe source');
        bytes+=st.size; files.push(path.relative(root,file));
        if (files.length>20000 || bytes>512*1024*1024) throw new Error('R513 source limits');
      }
    }
  }
  scan(root);
  const hash=crypto.createHash('sha256');
  for (const rel of files.sort()) hash.update(rel+'\0'+digest(path.join(root,rel))+'\n');
  return hash.digest('hex');
}
function check(root) {
  directory(root);
  const binding=json(path.join(root,'appforge-rust-jsi.json'),4096);
  assert.deepEqual(binding,{schema:2,library:'appforge_jsi',bridgeLibrary:'appmodules',reactNative:'0.81',expoSdk:54,minApi:26,architecture:'turbomodule'});
  regular(path.join(root,'Cargo.toml'),2*1024*1024);
  regular(path.join(root,'Cargo.lock'),2*1024*1024);
  directory(path.join(root,'native'));
  for(const name of ['RustTurboModule.cpp','RustTurboModule.h','OnLoad.cpp','CMakeLists.txt'])
    regular(path.join(root,'native',name),128*1024);
  const pkg=json(path.join(root,'package.json'),1024*1024);
  assert(typeof pkg.dependencies?.['react-native']==='string' && /^0\.81\.\d+$/.test(pkg.dependencies['react-native']),'R513 unsupported React Native');
  assert(typeof pkg.dependencies?.expo==='string' && /^54\.\d+\.\d+$/.test(pkg.dependencies.expo),'R513 unsupported Expo');
  assert.equal(json(path.join(root,'app.json'),1024*1024).expo?.newArchEnabled,true,'R513 architecture mismatch');
  const output=path.join(root,'appforge-rust');directory(output);
  assert.deepEqual(fs.readdirSync(output).sort(),['artifacts.json','libappforge_jsi.so']);
  const receipt=json(path.join(output,'artifacts.json'),16384);
  assert.equal(receipt.schema,2);assert.equal(receipt.target,'aarch64-linux-android');
  assert.equal(receipt.integration,'react-native-turbomodule');assert.equal(receipt.minApi,26);
  assert.equal(receipt.file,'libappforge_jsi.so');
  assert.equal(receipt.sourceSha256,sourceDigest(root),'R513 changed source');
  const lib=path.join(output,receipt.file);regular(lib,256*1024*1024);
  assert.equal(receipt.sha256,digest(lib),'R513 changed artifact');
  // ELF exports, SONAME and Cargo manifest/lock policy are independently
  // enforced by the existing Rust owner and Kotlin requireReactNativeJsi.
}
function nativeStagePath(root) {
  return typeof root==='string' && !root.includes('\n') && !root.includes('\r') && /^\/opt\/appforge-device\/expo-npm-work\.[A-Za-z0-9]{8}\/project$/.test(root);
}
if (require.main===module) {
  try {
    if(process.argv.length!==3 || !nativeStagePath(process.argv[2])) throw new Error('R514 invalid native workspace');
    check(process.argv[2]);
    console.log('AUTHORED_JSI_BINDINGS_VALIDATED_NO_EXECUTION');
    console.log('R513_EXPO_TURBO_NODE_CHECK=PASS');
  } catch(e) { console.error('R513_EXPO_TURBO_NODE_CHECK=FAIL: '+e.message);process.exitCode=1; }
}
module.exports={check,sourceDigest,nativeStagePath};
