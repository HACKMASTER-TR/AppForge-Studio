"use strict";
// A narrow, candidate-only compiler admission helper. No network, root
// mutation, engine selection or original project writes.
const fs=require("node:fs"),path=require("node:path"),crypto=require("node:crypto"),assert=require("node:assert/strict");
const pin=require("./r545-hermes-arm64-pin.json");
const hash=b=>crypto.createHash("sha256").update(b).digest("hex");
function root(p){const r=path.resolve(p);assert.equal(fs.realpathSync(r),r);assert.ok(fs.lstatSync(r).isDirectory());return r;}
function read(r,relative,max){
  let p=r;
  for(const part of relative.split("/")){
    assert.ok(part&&part!=="."&&part!=="..");
    p=path.join(p,part);assert.ok(!fs.lstatSync(p).isSymbolicLink(),"Symlink input");
  }
  const s=fs.lstatSync(p);assert.ok(s.isFile()&&s.size>0&&s.size<=max,"Invalid input type/size");
  return {p,b:fs.readFileSync(p)};
}
function verify(bundle){
  const r=root(bundle),{b}=read(r,"hermesc",8*1024*1024);
  assert.equal(b.length,pin.compilerBytes);assert.equal(hash(b),pin.compilerSha256);
  assert.equal(b.subarray(0,6).toString("hex"),"7f454c460201");assert.equal(b.readUInt16LE(18),183);
  assert.ok([2,3].includes(b.readUInt16LE(16)),"ELF executable required");
  const license=read(r,"LICENSE",64*1024).b;
  assert.match(license.toString(),/MIT License/i);
  return {b,licenseSha256:hash(license)};
}
function install(bundle,workspace){
  assert.equal(process.arch,"arm64");
  const source=root(bundle),project=root(workspace);
  assert.ok(project!==source&&!project.startsWith(source+path.sep)&&!source.startsWith(project+path.sep),"Separate disposable workspace required");
  const {b,licenseSha256}=verify(source);
  const manifest=JSON.parse(read(project,"node_modules/hermes-compiler/package.json",1024*1024).b);
  assert.equal(manifest.version,pin.version);
  const lock=JSON.parse(read(project,"package-lock.json",4*1024*1024).b);
  assert.equal(lock.packages["node_modules/hermes-compiler"].version,pin.version);
  const {p,b:original}=read(project,"node_modules/hermes-compiler/hermesc/linux64-bin/hermesc",8*1024*1024);
  assert.equal(hash(original),pin.publisherCompilerSha256);assert.equal(original.readUInt16LE(18),62);
  const tmp=p+".r545";
  fs.writeFileSync(tmp,b,{flag:"wx",mode:0o755});
  try{fs.renameSync(tmp,p);}catch(e){fs.unlinkSync(tmp);throw e;}
  assert.equal(hash(fs.readFileSync(p)),pin.compilerSha256);
  return {scope:pin.scope,version:pin.version,sourceCommit:pin.sourceCommit,compilerSha256:pin.compilerSha256,licenseSha256,elfMachine:183,activation:"NO"};
}
module.exports={verify,install};
if(require.main===module){
  try{
    const [mode,a,b]=process.argv.slice(2);
    if(mode==="verify"){const v=verify(a);console.log(JSON.stringify({scope:pin.scope,compilerSha256:hash(v.b),licenseSha256:v.licenseSha256,activation:"NO"}));}
    else if(mode==="install")console.log(JSON.stringify(install(a,b)));
    else throw Error("Unknown mode");
  }catch(e){console.error("R545_HERMES_ARM64_ADMISSION=FAIL "+e.message);process.exitCode=1;}
}
