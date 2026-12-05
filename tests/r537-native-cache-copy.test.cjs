'use strict';
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),os=require('node:os');
const {atomicCopy}=require('../android-app/app/src/main/assets/device-build/r536-native-cache.cjs');
const root=fs.mkdtempSync(path.join(os.tmpdir(),'r537-'));
try{
 const src=path.join(root,'source'),dst=path.join(root,'destination');
 const bytes=Buffer.from([0,1,2,127,128,255]);
 fs.writeFileSync(src,bytes);
 // Simulate unavailable platform copy primitive.
 fs.copyFileSync=()=>{throw Error('copyFileSync must not be used')};
 atomicCopy(src,dst);assert.deepEqual(fs.readFileSync(dst),bytes);
 fs.writeFileSync(src,Buffer.from('replacement'));
 atomicCopy(src,dst);assert.equal(fs.readFileSync(dst,'utf8'),'replacement');
 fs.writeFileSync(src,Buffer.alloc(8*1024*1024+1));
 assert.throws(()=>atomicCopy(src,dst));assert.equal(fs.readFileSync(dst,'utf8'),'replacement');
 assert.equal(fs.readdirSync(root).filter(x=>x.startsWith('.r536-')).length,0);
 console.log('R537_REFERENCE_COPY=PASS');
}finally{fs.rmSync(root,{recursive:true,force:true})}
