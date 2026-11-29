// Fixed app-shipped lock; fetch only missing, integrity-pinned npm tarballs.
'use strict';
const fs=require('node:fs');
const path=require('node:path');
const {Writable}=require('node:stream');
const {pipeline}=require('node:stream/promises');
const npm= '/opt/appforge-device/node-22.23.3/lib/node_modules/npm';
const pacote=require(path.join(npm,'node_modules','pacote'));
const cache='/opt/appforge-device/npm-cache-expo54-v1/_cacache';
const lock=JSON.parse(fs.readFileSync('/workspace/source/package-lock.json','utf8'));
const online=process.env.APPFORGE_R91_NETWORK==='1';
async function verify(url,integrity,offline) {
  const options={cache,integrity,offline,preferOnline:!offline,fetchRetries:2,fetchTimeout:120000};
  await pacote.tarball.stream(url,async stream=>{
    let count=0;
    const sink=new Writable({write(chunk,_,cb){count+=chunk.length;cb(count<=128*1024*1024?null:Error('R91_NPM_PACKAGE_TOO_LARGE'));}});
    await pipeline(stream,sink);
    if(!count)throw Error('R91_EMPTY_TARBALL');
  },options);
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
  let fetched=0,verified=0;
  for(const [url,integrity] of items.values()){
    try {await verify(url,integrity,true);}
    catch(e){
      if(!online)throw Error('R91_OFFLINE_CACHE_MISSING:'+url);
      console.log('R91_NPM_FETCH='+url);
      await verify(url,integrity,false);
      await verify(url,integrity,true);
      fetched++;
    }
    verified++;
  }
  console.log('R91_EXPO_CACHE=PASS VERIFIED='+verified+' FETCHED='+fetched);
})().catch(e=>{console.error(e.message);process.exitCode=1;});
