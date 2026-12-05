import {createRequire} from 'node:module';

const require = createRequire(import.meta.url);
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),os=require('node:os'),crypto=require('node:crypto');
const {check,sourceDigest,nativeStagePath}=require('../../android-app/app/src/main/assets/device-build/r513-expo-turbo-check.cjs');
function fixture(fn){
  const root=fs.realpathSync(fs.mkdtempSync(path.join(os.tmpdir(),'r513-')));
  function write(p,v){const f=path.join(root,p);fs.mkdirSync(path.dirname(f),{recursive:true});fs.writeFileSync(f,typeof v==='string'?v:JSON.stringify(v));}
  try {
    write('appforge-rust-jsi.json',{schema:2,library:'appforge_jsi',bridgeLibrary:'appmodules',reactNative:'0.81',expoSdk:54,minApi:26,architecture:'turbomodule'});
    write('package.json',{dependencies:{expo:'54.0.22','react-native':'0.81.5'}});
    write('app.json',{expo:{newArchEnabled:true}});
    write('Cargo.toml','fixture');write('Cargo.lock','fixture');write('src/lib.rs','fixture');
    for(const name of ['RustTurboModule.cpp','RustTurboModule.h','OnLoad.cpp','CMakeLists.txt'])write('native/'+name,'fixture');
    write('appforge-rust/libappforge_jsi.so','fixture artifact');
    write('appforge-rust/artifacts.json',{schema:2,target:'aarch64-linux-android',integration:'react-native-turbomodule',minApi:26,file:'libappforge_jsi.so',sourceSha256:sourceDigest(root),sha256:crypto.createHash('sha256').update('fixture artifact').digest('hex')});
    fn(root,write);
  }finally{fs.rmSync(root,{recursive:true,force:true});}
}
test('copied valid receipt accepted',()=>fixture(r=>check(r)));
test('architecture mismatch rejected',()=>fixture((r,w)=>{w('app.json',{expo:{newArchEnabled:false}});assert.throws(()=>check(r),/architecture mismatch/);}));
test('source mutation rejected',()=>fixture((r,w)=>{w('src/lib.rs','changed');assert.throws(()=>check(r),/changed source/);}));
test('artifact mutation rejected',()=>fixture((r,w)=>{w('appforge-rust/libappforge_jsi.so','changed');assert.throws(()=>check(r),/changed artifact/);}));
test('native symlink rejected',()=>fixture(r=>{const f=path.join(r,'native/OnLoad.cpp');fs.unlinkSync(f);fs.symlinkSync(path.join(r,'src/lib.rs'),f);assert.throws(()=>check(r),/unsafe/);}));
test('legacy and foreign output rejected',()=>fixture((r,w)=>{w('appforge-rust/foreign','foreign');assert.throws(()=>check(r));}));

test('native stage path only',()=>{
  assert(nativeStagePath('/opt/appforge-device/expo-npm-work.Ab123xY9/project'));
  for(const p of ['/workspace/source','/opt/appforge-device/expo-npm-work.Ab123xY9/project/../project','/opt/appforge-device/expo-npm-work.bad/project','/opt/appforge-device/expo-npm-work.Ab123xY9/project\n'])assert(!nativeStagePath(p));
});
test('missing receipt still rejected',()=>fixture(r=>{fs.rmSync(path.join(r,'appforge-rust'),{recursive:true});assert.throws(()=>check(r),/ENOENT/);}));
test('native tar copy preserves source digest and receipt',()=>fixture(r=>{
  const tmp=fs.realpathSync(fs.mkdtempSync(path.join(os.tmpdir(),'r514-')));
  try {
    const dest=path.join(tmp,'project');fs.mkdirSync(dest);
    const cp=require('node:child_process');
    cp.execFileSync('tar',['-cf',path.join(tmp,'source.tar'),'-C',r,'.']);
    cp.execFileSync('tar',['-xf',path.join(tmp,'source.tar'),'-C',dest]);
    assert.equal(sourceDigest(dest),sourceDigest(r));check(dest);
  } finally {fs.rmSync(tmp,{recursive:true,force:true});}
}));
