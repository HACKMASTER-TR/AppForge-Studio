"use strict";
// R545 candidate-only preparation. Never selects a generation, installs a
// package, edits a user source tree, or accepts arbitrary local npm sources.
const fs=require("node:fs"),path=require("node:path"),crypto=require("node:crypto"),assert=require("node:assert/strict");
const LOCK="85159d872725b27e112e32dd51d4aacccb535e31135daf9eb74211dd1499b5d0";
const ARCHIVE="ed4454118b4c9321fded5da82e7ace6adf7248e8b947eecb76cfcf5bfd8fbf5c";
const CORE="node_modules/@babel/core",VENDOR="vendor/babel-core-7.29.17-appforge.1.tgz";
const fields=["dependencies","devDependencies","optionalDependencies","peerDependencies"];
const forbidden=["overrides","workspaces","bundleDependencies","bundledDependencies","peerDependenciesMeta"];
const hash=(data,algo="sha256",encoding="hex")=>crypto.createHash(algo).update(data).digest(encoding);
function regular(root,rel,max){
    assert.ok(!path.isAbsolute(rel)&&rel.split("/").every(x=>x&&x!=="."&&x!==".."));
    let f=root;
    for(const part of rel.split("/")){
        f=path.join(f,part);const st=fs.lstatSync(f);assert.ok(!st.isSymbolicLink(),"Symlink input");
    }
    const st=fs.lstatSync(f);assert.ok(st.isFile()&&st.size>0&&st.size<=max,"Invalid input size/type");
    return fs.readFileSync(f);
}
function rootDir(p){const r=path.resolve(p);assert.equal(fs.realpathSync(r),r);assert.ok(fs.lstatSync(r).isDirectory());return r;}
function inspect(bundle){
    const root=rootDir(bundle);
    const raw=regular(root,"package-lock.json",4*1024*1024);
    const archive=regular(root,VENDOR,32*1024*1024);
    assert.equal(hash(raw),LOCK);assert.equal(hash(archive),ARCHIVE);
    const lock=JSON.parse(raw),rows=Object.entries(lock.packages);
    assert.equal(lock.lockfileVersion,3);assert.equal(rows.length,499);
    const registry=[];
    for(const [p,v] of rows){
        if(!p)continue;
        assert.ok(p.startsWith("node_modules/")&&p.split("/").every(x=>x&&x!=="."&&x!==".."));
        assert.match(v.version,/^\d+\.\d+\.\d+(?:\+[0-9A-Za-z.-]+)?$/);
        assert.ok(v.license&&!v.link);
        assert.ok(p.split("/").at(-1)!=="gensync"&&!fields.some(f=>Object.hasOwn(v[f]||{},"gensync")));
        assert.match(v.integrity,/^sha512-[A-Za-z0-9+/]{86}==$/);
        if(p===CORE){
            assert.equal(v.version,"7.29.17+appforge.1");
            assert.equal(v.resolved,"file:"+VENDOR);
            assert.equal(v.integrity,"sha512-"+hash(archive,"sha512","base64"));
        }else{
            assert.match(v.resolved,/^https:\/\/registry\.npmjs\.org\/[A-Za-z0-9@._%+/-]+\.tgz$/);
            registry.push({path:p,url:v.resolved,integrity:v.integrity,version:v.version,license:v.license});
        }
    }
    assert.equal(registry.length,497);
    for(const [p,v] of Object.entries({expo:"58.1.2","react-native":"0.88.2",react:"19.3.0","react-dom":"19.3.0"})){
        assert.equal(lock.packages["node_modules/"+p].version,v);
    }
    return {lock,raw,archive,registry};
}
function equivalent(a,b){return JSON.stringify(Object.entries(a||{}).sort())===JSON.stringify(Object.entries(b||{}).sort());}
function prepare(bundle,workspace){
    const source=rootDir(bundle),root=rootDir(workspace);
    assert.ok(root!==source&&!root.startsWith(source+path.sep)&&!source.startsWith(root+path.sep),"Separate disposable workspace required");
    const {lock,archive,registry}=inspect(source);
    const manifest=JSON.parse(regular(root,"package.json",1024*1024));
    for(const f of forbidden)assert.ok(manifest[f]==null,"Unsupported manifest field "+f);
    for(const f of fields)assert.ok(equivalent(manifest[f],lock.packages[""][f]),"Exact dependency declaration mismatch "+f);
    for(const p of ["package-lock.json","vendor","node_modules",".npmrc"]){
        try{fs.lstatSync(path.join(root,p));throw Error("Existing candidate path "+p);}
        catch(e){if(e.code!=="ENOENT")throw e;}
    }
    // Only identity fields are changed in this disposable lock. The exact
    // canonical fixture and archive were checked before any project writes.
    for(const f of ["name","version"]){
        if(manifest[f]!==undefined){
            assert.equal(typeof manifest[f],"string");assert.ok(manifest[f].length<=200);
            lock[f]=lock.packages[""][f]=manifest[f];
        }
    }
    const target=path.join(root,"vendor");
    fs.mkdirSync(target);
    try{
        fs.writeFileSync(path.join(root,VENDOR),archive,{flag:"wx"});
        fs.writeFileSync(path.join(root,"package-lock.json"),JSON.stringify(lock,null,2)+"\n",{flag:"wx"});
    }catch(e){
        // Preserve partial evidence. A disposable failed workspace is never reused.
        throw e;
    }
    return {scope:"EXACT_DERIVED_RESEARCH_WORKSPACE",registryEntries:registry.length,localEntries:1,
        prereleases:0,sourceLockSha256:LOCK,derivedArchiveSha256:ARCHIVE,
        workspaceLockSha256:hash(fs.readFileSync(path.join(root,"package-lock.json"))),activation:"NO"};
}
module.exports={inspect,prepare};
if(require.main===module){
    try{
        const [mode,bundle,workspace]=process.argv.slice(2);
        if(mode==="inspect"){
            const {registry}=inspect(bundle);
            console.log(JSON.stringify({scope:"EXACT_DERIVED_RESEARCH",registryEntries:registry.length,localEntries:1,prereleases:0,activation:"NO"}));
        }else if(mode==="prepare")console.log(JSON.stringify(prepare(bundle,workspace)));
        else throw Error("Unknown candidate mode");
    }catch(e){console.error("R545_EXPO_ADMISSION_REJECTED: "+e.message);process.exitCode=1;}
}
