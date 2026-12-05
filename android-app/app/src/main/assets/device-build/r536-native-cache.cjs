'use strict';
// R536: local Node 22 port. Cache exact invocation only; no fabricated outputs.
const fs=require('node:fs'), path=require('node:path'), os=require('node:os');
const crypto=require('node:crypto'), cp=require('node:child_process');
const CACHE='/workspace/r528-native-cache', LIMIT=64*1024*1024, MAX_OBJ=8*1024*1024, MAX_PP=96*1024*1024;
const BLOCKED=['@','-save-temps','-fmodules','-fmodule','-fprofile','-fplugin','-Xclang','-include-pch','-ftime-trace','-fcoverage','-MJ','-Wa,','-Wp,','-Xpreprocessor','-Xassembler','-fpass-plugin','-gsplit-dwarf','-flto','-fdebug-compilation-dir','-fdiagnostics-serialization-file','-fmacro-prefix-map','-fdebug-prefix-map','-ffile-prefix-map','-fembed-bitcode','-foptimization-record','-fsave-optimization-record','-fthinlto','--config','-resource-dir=','--serialize-diagnostics','-fstack-usage','-frecord-command-line'];
const event=v=>console.log('R528_NATIVE_OBJECT='+v);
const regular=p=>{try{return fs.lstatSync(p).isFile()}catch{return false}};
const inside=(p,root)=>p.startsWith(root+path.sep);
function elf(p){if(!regular(p))return false;const size=fs.statSync(p).size;if(size<64||size>MAX_OBJ)return false;const fd=fs.openSync(p,'r');try{const h=Buffer.alloc(64);return fs.readSync(fd,h,0,64,0)===64&&h.subarray(0,6).equals(Buffer.from([127,69,76,70,2,1]))&&h.readUInt16LE(16)===1&&h.readUInt16LE(18)===183}finally{fs.closeSync(fd)}}
function parse(a){
 const count=v=>a.filter(x=>x===v).length;
 if(a.length<4||count('-c')!==1||count('-o')!==1||count('-MF')!==1||count('-MT')+count('-MQ')!==1||count('-MD')+count('-MMD')!==1||!path.isAbsolute(a[0])||a.slice(1).some(x=>BLOCKED.some(b=>x.startsWith(b))))return null;
 const targets=a.filter(x=>x.startsWith('--target='));
 if(targets.length!==1||!/^--target=aarch64-(?:none-)?linux-android[0-9]+$/.test(targets[0]))return null;
 const sources=a.slice(1).filter(x=>/\.(cpp|cxx|cc|C)$/.test(x));
 if(sources.length!==1)return null;
 const source=fs.realpathSync(sources[0]), core='/workspace/source/node_modules/expo-modules-core';
 if(!['android','common/cpp'].some(v=>inside(source,fs.realpathSync(path.join(core,v)))))return null;
 const cwd=fs.realpathSync(process.cwd()), output=path.resolve(a[a.indexOf('-o')+1]), dep=path.resolve(a[a.indexOf('-MF')+1]);
 if(!output.endsWith('.o')||!dep.endsWith('.d'))return null;
 for(const p of [output,dep]){
  if(!inside(p,cwd)||!inside(fs.realpathSync(path.dirname(p)),cwd)&&fs.realpathSync(path.dirname(p))!==cwd)return null;
  if(fs.existsSync(p)&&!regular(p))return null;
 }
 return {cwd,output,dep};
}
function run(a,pre=false){
 const r=cp.spawnSync('timeout',['--foreground','--kill-after=2s',pre?'20s':'65s',...a],{stdio:pre?'ignore':'inherit'});
 if(r.error)return 1;
 return r.status===null?(128+(os.constants.signals[r.signal]||1)):r.status;
}
// Avoid host-specific copy_file_range/sendfile/chmod paths on the guest bind mount.
function ioEvent(stage,e){
 const codes=['EACCES','EPERM','EXDEV','ENOSYS','EOPNOTSUPP','ENOTSUP','EINVAL','ENOENT','EEXIST','ENOSPC','EROFS','EIO','EMFILE','ENFILE','EBUSY'];
 console.log('R537_CACHE_IO='+stage+':'+(codes.includes(e?.code)?e.code:'OTHER'));
}
function atomicCopy(src,dst){
 if(!regular(src))throw Error('not regular');
 const bytes=fs.readFileSync(src);
 if(bytes.length<1||bytes.length>MAX_OBJ)throw Error('size');
 const tmp=path.join(path.dirname(dst),'.r536-'+crypto.randomBytes(12).toString('hex'));
 let fd,created=false;
 try{
  fd=fs.openSync(tmp,'wx',0o600);created=true;
  fs.writeFileSync(fd,bytes);fs.closeSync(fd);fd=undefined;
  if(!fs.readFileSync(tmp).equals(bytes))throw Error('copy verify');
  fs.renameSync(tmp,dst);created=false;
 }finally{if(fd!==undefined)try{fs.closeSync(fd)}catch{};if(created)try{fs.unlinkSync(tmp)}catch{}}
}
function digest(p){if(!regular(p)||fs.statSync(p).size<1||fs.statSync(p).size>MAX_PP)throw Error('size');return crypto.createHash('sha256').update(fs.readFileSync(p)).digest('hex')}
function preprocess(a,tmp){
 const pp=path.join(tmp,'source.ii'),deps=path.join(tmp,'source.d'),b=a.slice();
 b[b.indexOf('-c')]='-E';b[b.indexOf('-o')+1]=pp;b[b.indexOf('-MF')+1]=deps;
 if(run(b,true)!==0||!regular(pp)||!regular(deps)||fs.statSync(deps).size>2*1024*1024||fs.statSync(pp).size>MAX_PP)return null;
 const data=fs.readFileSync(pp);
 if(['.incbin','#pragma clang __debug','__TIMESTAMP__'].some(x=>data.includes(x)))return null;
 return {deps,hash:crypto.createHash('sha256').update(data).digest('hex')};
}
function main(a){
 let p;try{p=parse(a);if(!fs.lstatSync(CACHE).isDirectory())p=null}catch{p=null}
 if(!p){event('BYPASS');return run(a)}
 let tmp,entry,expected;
 try{
  tmp=fs.mkdtempSync(path.join(os.tmpdir(),'r536-'));
  const pre=preprocess(a,tmp);
  if(!pre){event('BYPASS_PREPROCESS');return run(a)}
  expected=pre.hash;
  // Exact cwd/argv/env intentionally retained until deterministic relocation is verified.
  const key=crypto.createHash('sha256').update(JSON.stringify(['r536-node-v1',p.cwd,a,Object.entries(process.env).filter(([k])=>!['_','SHLVL'].includes(k)).sort(),expected])).digest('hex');
  entry=path.join(CACHE,key);
  if(elf(entry)){
   try{atomicCopy(entry,p.output);atomicCopy(pre.deps,p.dep);event('HIT');return 0}
   catch(e){ioEvent('RESTORE',e);for(const f of [p.output,p.dep])try{fs.unlinkSync(f)}catch{}}
  }
  event('MISS');
 }catch{event('BYPASS');return run(a)}
 finally{if(tmp)try{fs.rmSync(tmp,{recursive:true,force:true})}catch{}}
 const rc=run(a);if(rc!==0)return rc;
 try{
  if(!elf(p.output)||!regular(p.dep))return rc;
  tmp=fs.mkdtempSync(path.join(os.tmpdir(),'r536-check-'));
  const after=preprocess(a,tmp);if(!after||after.hash!==expected){event('BYPASS_CHANGED_INPUT');return rc}
  // Atomic exclusive mkdir serializes short publication, never compiler execution.
  const lock=path.join(CACHE,'.r536-lock');
  try{fs.mkdirSync(lock)}catch(e){ioEvent('LOCK',e);event('PRESERVED');return rc}
  try{
   let used=0;for(const name of fs.readdirSync(CACHE)){const f=path.join(CACHE,name);if(/^[a-f0-9]{64}$/.test(name)&&regular(f))used+=fs.statSync(f).size}
   if(!fs.existsSync(entry)&&used+fs.statSync(p.output).size<=LIMIT){atomicCopy(p.output,entry);event('STORED')}
  }finally{fs.rmdirSync(lock)}
 }catch(e){ioEvent('PUBLISH',e);event('PRESERVED')}
 finally{if(tmp)try{fs.rmSync(tmp,{recursive:true,force:true})}catch{}}
 return rc;
}
if(require.main===module)process.exitCode=main(process.argv.slice(2));
module.exports={parse,elf,main,atomicCopy};
