// Fixed app-shipped lock; fetch only missing, integrity-pinned npm tarballs.
'use strict';
const fs=require('node:fs');
const path=require('node:path');
const {Writable}=require('node:stream');
const crypto=require('node:crypto');
const dns=require('node:dns').promises;
const cacache=require(path.join('/opt/appforge-device/node-22.23.3/lib/node_modules/npm','node_modules','cacache'));
const {pipeline}=require('node:stream/promises');
const npm= '/opt/appforge-device/node-22.23.3/lib/node_modules/npm';
const pacote=require(path.join(npm,'node_modules','pacote'));
const cache='/opt/appforge-device/npm-cache-expo54-v1/_cacache';
const seedOnly=process.argv[2]==='--seed-only';
const lock=JSON.parse(fs.readFileSync(seedOnly?'/workspace/runtime/r88-expo-package-lock.json':'/workspace/source/package-lock.json','utf8'));
const online=process.env.APPFORGE_R91_NETWORK==='1';
const seed='/workspace/r159-npm-seed';
const limit=384*1024*1024;
let seedBytes=Number(process.env.APPFORGE_R159_SEED_BYTES||0);
if(!Number.isSafeInteger(seedBytes)||seedBytes<0||seedBytes>limit)throw Error('R159_SEED_BUDGET');
function key(integrity){return Buffer.from(integrity.slice(7),'base64').toString('hex');}
let checkedDns=false;
async function preflight(){
  if(checkedDns)return;
  let timer;
  try {
    await Promise.race([dns.lookup('registry.npmjs.org'),new Promise((_,reject)=>{timer=setTimeout(()=>reject(Error('R159_DNS_TIMEOUT')),12000);})]);
    checkedDns=true;console.log('R159_DNS=PASS');
  }catch(e){console.log('R159_DNS=FAIL');throw Error('R159_DNS:'+String(e.code||e.message));}
  finally{clearTimeout(timer);}
}
async function importSeed(url,integrity){
  const file=path.join(seed,key(integrity)+'.tgz');
  try{
    const st=fs.lstatSync(file);
    if(!st.isFile()||st.size<=0||st.size>128*1024*1024)return false;
    await pipeline(fs.createReadStream(file),cacache.put.stream(cache,'pacote:tarball:'+url,{integrity}));
    await verify(url,integrity,true);
    return true;
  }catch(e){return false;}
}
async function verify(url,integrity,offline) {
  const options={cache,integrity,offline,preferOnline:!offline,fetchRetries:1,fetchRetryMintimeout:1000,fetchRetryMaxtimeout:3000,fetchTimeout:25000};
  const file=path.join(seed,key(integrity)+'.tgz'),tmp=file+'.part';
  let fd=null,count=0,keep=!offline && seedBytes<limit && !fs.existsSync(file);
  const hash=crypto.createHash('sha512');
  try{
    if(keep){try{fd=fs.openSync(tmp,'wx');}catch(e){keep=false;}}
    await pacote.tarball.stream(url,async stream=>{
      const sink=new Writable({write(chunk,_,cb){
        try{
          count+=chunk.length;
          if(count>128*1024*1024)throw Error('R91_NPM_PACKAGE_TOO_LARGE');
          hash.update(chunk);
          if(fd!==null){
            if(seedBytes+count>limit){fs.closeSync(fd);fd=null;keep=false;fs.unlinkSync(tmp);}
            else {let off=0;while(off<chunk.length)off+=fs.writeSync(fd,chunk,off,chunk.length-off);}
          }
          cb();
        }catch(e){cb(e);}
      }});
      await pipeline(stream,sink);
      if(!count)throw Error('R91_EMPTY_TARBALL');
    },options);
    if(hash.digest('base64')!==integrity.slice(7))throw Error('R159_INTEGRITY');
    if(fd!==null){fs.fsyncSync(fd);fs.closeSync(fd);fd=null;fs.renameSync(tmp,file);seedBytes+=count;console.log('R159_NPM_SEED_WRITTEN');}
  }finally{if(fd!==null)fs.closeSync(fd);if(keep&&fs.existsSync(tmp))fs.unlinkSync(tmp);}
}
(async()=>{
  if(lock.lockfileVersion!==3 || !lock.packages)throw Error('R91_LOCK_FORMAT');
  const items=new Map();
  for(const [name,p] of Object.entries(lock.packages)){
    if(!name)continue;
    if(!/^https:\/\/registry\.npmjs\.org\/[A-Za-z0-9@._%+/-]+\.tgz$/.test(p.resolved||'') ||
       !/^sha512-[A-Za-z0-9+/]{86}==$/.test(p.integrity||''))throw Error('R91_LOCK_PIN_INVALID:'+name);
    const key=p.resolved+' '+p.integrity;
    items.set(key,[p.resolved,p.integrity]);
  }
  if(!items.size || items.size>1000)throw Error('R91_LOCK_BOUND');
  let fetched=0,verified=0,reused=0;
  if(seedOnly){
    for(const [url,integrity] of items.values())if(await importSeed(url,integrity))reused++;
    console.log('R199_EXPO_SEED_IMPORT=PASS PACKAGES='+reused+'; USER_LOCK_UNCHANGED=YES');
    return;
  }
  for(const [url,integrity] of items.values()){
    try {await verify(url,integrity,true);}
    catch(e){
      if(await importSeed(url,integrity)){reused++;}
      else {
        if(!online)throw Error('R91_OFFLINE_CACHE_MISSING:'+url);
        await preflight();
        console.log('R91_NPM_FETCH='+url);
        await verify(url,integrity,false);
        await verify(url,integrity,true);
        fetched++;
      }
    }
    verified++;
  }
  console.log('R91_EXPO_CACHE=PASS VERIFIED='+verified+' FETCHED='+fetched+' REUSED_SEED='+reused);
})().catch(e=>{console.error(e.message);process.exitCode=1;});
