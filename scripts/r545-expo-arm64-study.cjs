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
const [mode,a,b]=process.argv.slice(2);
if(mode==="fixture")fixture(a);else if(mode==="inventory")inventory(a,b);else if(mode==="verify")verify(a,b);else throw Error("Unknown mode");
