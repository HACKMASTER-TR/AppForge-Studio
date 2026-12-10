"use strict";
const fs=require("node:fs"),path=require("node:path"),assert=require("node:assert/strict"),crypto=require("node:crypto");
const marker="APPFORGE_R545_ARM64_METRO_FIXTURE";
const hash=b=>crypto.createHash("sha256").update(b).digest("hex");
function walk(root,visit){
  for(const d of fs.readdirSync(root,{withFileTypes:true})){
    const p=path.join(root,d.name);
    if(d.isDirectory())walk(p,visit);
    else if(d.isFile())visit(p);
  }
}
function fixture(root){
  const p=path.join(root,"package.json"),m=JSON.parse(fs.readFileSync(p));
  m.main="index.js";fs.writeFileSync(p,JSON.stringify(m,null,2)+"\n");
  fs.writeFileSync(path.join(root,"app.json"),JSON.stringify({expo:{name:"R545 ARM64",slug:"r545-arm64",jsEngine:"hermes",android:{package:"com.appforge.research.arm64"}}}));
  fs.writeFileSync(path.join(root,"index.js"),'import React from "react"; import {Text} from "react-native"; import {registerRootComponent} from "expo"; import {message} from "./message"; function App(){return <Text>{message}</Text>} registerRootComponent(App);');
  fs.writeFileSync(path.join(root,"message.ts"),'export const message:string="'+marker+'";');
}
function inventory(root,out){
  assert.equal(process.arch,"arm64");
  const bins=[];
  walk(path.join(root,"node_modules"),p=>{
    if(path.basename(p)!=="hermesc")return;
    const b=fs.readFileSync(p);
    const elf=b.length>=20&&b.subarray(0,4).toString("hex")==="7f454c46";
    bins.push({path:path.relative(root,p),bytes:b.length,sha256:hash(b),elfMachine:elf?b.readUInt16LE(18):null});
  });
  const data={host:process.arch,binaries:bins,physical:"NOT_RUN",activation:"NO"};
  fs.writeFileSync(out,JSON.stringify(data,null,2)+"\n");
  console.log("R545_ARM64_HERMES_HOST_INVENTORY="+JSON.stringify(data));
}
function verify(root,kind){
  const matches=[],maps=[];
  walk(root,p=>{
    if(p.endsWith(".map")){maps.push(p);return;}
    if(!p.endsWith(".js")&&!p.endsWith(".hbc"))return;
    const b=fs.readFileSync(p);
    if(kind==="JS"&&b.includes(Buffer.from(marker))||kind==="HERMES"&&b.subarray(0,8).toString("hex")==="c61fbc03c103191f")matches.push({path:path.relative(root,p),sha256:hash(b),bytes:b.length});
  });
  assert.equal(matches.length,1,"Expected one real output bundle");
  assert.ok(maps.some(p=>JSON.parse(fs.readFileSync(p)).version===3),"Source map missing");
  console.log("R545_ARM64_"+kind+"_EXPORT=PASS "+JSON.stringify(matches));
}
const cp=require("node:child_process");
const originalHash="779ca1886d05cb2f6cda2e90d6ec5dfb0f69563a1734c9404c955009876a6f50";
function compilerInfo(root){
  const p=path.join(root,"node_modules/hermes-compiler/hermesc/linux64-bin/hermesc");
  const version=JSON.parse(fs.readFileSync(path.join(root,"node_modules/hermes-compiler/package.json"))).version;
  const b=fs.readFileSync(p);
  assert.equal(hash(b),originalHash);
  assert.equal(b.readUInt16LE(18),62);
  return {p,version};
}
function compileFixture(compiler,out){
  fs.mkdirSync(out,{recursive:true});
  fs.writeFileSync(path.join(out,"fixture.js"),'function sum(a,b){return a+b;} print("R545_HERMES_"+sum(19,23));\n');
  cp.execFileSync(compiler,["-emit-binary","-out","fixture.hbc","fixture.js","-O","-output-source-map"],{cwd:out,stdio:"inherit"});
  const b=fs.readFileSync(path.join(out,"fixture.hbc"));
  assert.equal(b.subarray(0,8).toString("hex"),"c61fbc03c103191f");
  assert.ok(fs.existsSync(path.join(out,"fixture.hbc.map")));
  return {bytecodeVersion:b.readUInt32LE(8),sha256:hash(b),bytes:b.length};
}
function reference(root,out){
  assert.equal(process.arch,"x64");
  const {p,version}=compilerInfo(root);
  const result={version,compilerSha256:originalHash,...compileFixture(p,out)};
  fs.writeFileSync(path.join(out,"reference.json"),JSON.stringify(result,null,2));
  console.log("R545_HERMES_X64_REFERENCE=PASS "+JSON.stringify(result));
}
function compare(root,compiler,ref,out){
  assert.equal(process.arch,"arm64");
  const {version}=compilerInfo(root);
  const b=fs.readFileSync(compiler);assert.equal(b.subarray(0,6).toString("hex"),"7f454c460201");assert.equal(b.readUInt16LE(18),183);
  const baseline=JSON.parse(fs.readFileSync(path.join(ref,"reference.json")));
  assert.equal(baseline.version,version);assert.equal(baseline.compilerSha256,originalHash);
  const result=compileFixture(compiler,out);
  assert.equal(result.bytecodeVersion,baseline.bytecodeVersion);
  assert.equal(result.sha256,baseline.sha256,"Deterministic fixture bytecode differs");
  fs.copyFileSync(path.join(out,"fixture.hbc"),path.join(out,"arm-fixture.hbc"));
  console.log("R545_HERMES_ARM64_COMPARATOR=PASS "+JSON.stringify({version,compilerSha256:hash(b),...result}));
}
function install(root,compiler,receipt){
  assert.equal(process.arch,"arm64");const {p}=compilerInfo(root);
  const b=fs.readFileSync(compiler);assert.equal(b.readUInt16LE(18),183);
  const expected=fs.readFileSync(receipt,"utf8").trim().split(/\s+/)[0];assert.match(expected,/^[a-f0-9]{64}$/);assert.equal(hash(b),expected);
  assert.ok(fs.lstatSync(p).isFile()&&!fs.lstatSync(p).isSymbolicLink());
  fs.writeFileSync(p+".r545",b,{flag:"wx",mode:0o755});fs.renameSync(p+".r545",p);
  assert.equal(hash(fs.readFileSync(p)),expected);
  console.log("R545_HERMES_ARM64_DISPOSABLE_COMPILER=PASS ACTIVATION=NO");
}
const [mode,a,b,c,d]=process.argv.slice(2);
if(mode==="fixture")fixture(a);else if(mode==="inventory")inventory(a,b);else if(mode==="verify")verify(a,b);else if(mode==="compiler-reference")reference(a,b);else if(mode==="compiler-compare")compare(a,b,c,d);else if(mode==="install-compiler")install(a,b,c);else throw Error("Unknown mode");
