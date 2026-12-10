"use strict";
// Read-only local inventory: codegen is evidence, not a compatibility verdict.
const fs=require("node:fs"),path=require("node:path"),assert=require("node:assert/strict");
const fields=["dependencies","devDependencies","optionalDependencies","peerDependencies"];
function audit(root){
 root=fs.realpathSync(root);const lock=JSON.parse(fs.readFileSync(path.join(root,"package-lock.json"),"utf8"));
 assert.equal(lock.lockfileVersion,3);assert.ok(lock.packages&&lock.packages[""]);
 const rows=[];
 for(const [rel,entry] of Object.entries(lock.packages)){
  if(!rel)continue;
  assert.ok(rel.startsWith("node_modules/")&&rel.split("/").every(p=>p&&p!=="."&&p!==".."));
  const dir=path.join(root,rel);let file=path.join(dir,"package.json");
  if(!fs.existsSync(file)){rows.push({path:rel,version:entry.version,status:entry.optional?"OPTIONAL_NOT_INSTALLED":"MISSING_REQUIRED"});continue;}
  assert.equal(fs.realpathSync(file),file,"Unexpected symlink package");
  const m=JSON.parse(fs.readFileSync(file,"utf8"));
  const native=["android","ios","react-native.config.js","expo-module.config.json"].filter(n=>fs.existsSync(path.join(dir,n)));
  const codegen=m.codegenConfig!=null;
  const status=m.version!==entry.version?"VERSION_MISMATCH":codegen?"CODEGEN_DECLARED_UNVERIFIED":native.length?"NATIVE_REVIEW_REQUIRED":"NO_LOCAL_NATIVE_SIGNAL";
  rows.push({path:rel,version:m.version,status,native,codegen});
 }
 const counts={};for(const row of rows)counts[row.status]=(counts[row.status]||0)+1;
 return {scope:"LOCAL_SIGNALS_ONLY",counts,rows,blocking:rows.filter(r=>["MISSING_REQUIRED","VERSION_MISMATCH"].includes(r.status)).length,compatibility:"NOT_ESTABLISHED",activation:"NO"};
}
module.exports={audit};
if(require.main===module){const r=audit(process.argv[2]);console.log(JSON.stringify(r,null,2));process.exitCode=r.blocking?1:0;}
