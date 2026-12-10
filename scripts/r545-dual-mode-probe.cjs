"use strict";
// Two separate node processes: published comparator and beta-free execution experiment.
const fs=require("node:fs"),path=require("node:path"),crypto=require("node:crypto"),assert=require("node:assert/strict");
const {createRequire}=require("node:module");
const [rootArg,mode,out]=process.argv.slice(2);
const root=path.resolve(rootArg),req=createRequire(path.join(root,"package.json"));
const sha=b=>crypto.createHash("sha256").update(b).digest("hex");
const lockBytes=fs.readFileSync(path.join(root,"package-lock.json"));
if(mode!=="packaged")assert.equal(sha(lockBytes),"00b1bb1e0322e7d5b3ecb89f9087de64864ebc2544f6a9259ea0894ba13f4f5d");
const lock=JSON.parse(lockBytes);
const rows=Object.entries(lock.packages).filter(([p])=>p);
const beta=rows.filter(([,v])=>!(/^\d+\.\d+\.\d+(?:\+[0-9A-Za-z.-]+)?$/.test(v.version||"")));
const consumers=rows.filter(([,v])=>v.dependencies?.gensync);
if(mode==="packaged"){
    const proof=JSON.parse(fs.readFileSync(path.join(root,"provenance.json")));
    assert.equal(sha(lockBytes),proof.lockSha256);
    assert.equal(sha(fs.readFileSync(path.join(root,"vendor/babel-core-7.29.17-appforge.1.tgz"))),proof.derivedArchiveSha256);
    assert.equal(lock.packages["node_modules/@babel/core"].version,"7.29.17+appforge.1");
    assert.equal(req("@babel/core/package.json").version,"7.29.17+appforge.1");
    assert.deepEqual(beta,[]);assert.deepEqual(consumers,[]);
    assert.throws(()=>req.resolve("gensync"),{code:"MODULE_NOT_FOUND"});
    assert.equal(sha(fs.readFileSync(path.join(root,"node_modules/@babel/core/lib/appforge-dual-mode.cjs"))),proof.runtimeSha256);
}else{
    assert.deepEqual(beta.map(([p,v])=>[p,v.version]),[["node_modules/gensync","1.0.0-beta.2"]]);
    assert.deepEqual(consumers.map(([p,v])=>[p,v.version,v.dependencies.gensync]),[["node_modules/@babel/core","7.29.17","^1.0.0-beta.2"]]);
}
let patches=[];
if(mode==="candidate"){
    const core=path.join(root,"node_modules/@babel/core");
    const dest=path.join(root,"appforge-dual-mode.cjs");
    fs.copyFileSync(path.join(__dirname,"r545-dual-mode.cjs"),dest,fs.constants.COPYFILE_EXCL);
    function walk(dir){
        for(const e of fs.readdirSync(dir,{withFileTypes:true})){
            const file=path.join(dir,e.name);
            if(e.isSymbolicLink())throw Error("Unexpected symlink in Babel lib");
            if(e.isDirectory())walk(file);
            else if(e.isFile()&&e.name.endsWith(".js")){
                const before=fs.readFileSync(file,"utf8");
                const relative=path.relative(path.dirname(file),dest).split(path.sep).join("/");
                const after=before.replace(/require\((["'])gensync\1\)/g,()=> "require("+JSON.stringify(relative)+")");
                if(after!==before){fs.writeFileSync(file,after);patches.push({path:path.relative(root,file),before:sha(before),after:sha(after)});}
                if(/require\((["'])gensync\1\)/.test(after))throw Error("Residual import");
            }
        }
    }
    walk(path.join(core,"lib"));
    assert.ok(patches.length>0);
    // Only a disposable npm tree is modified, and the comparator has already exited.
    fs.rmSync(path.join(root,"node_modules/gensync"),{recursive:true,force:false});
    assert.throws(()=>req.resolve("gensync"),{code:"MODULE_NOT_FOUND"});
}else assert.ok(mode==="baseline"||mode==="packaged");
const babel=req("@babel/core"),preset=req.resolve("babel-preset-expo");
const opts={cwd:root,filename:path.join(root,"App.tsx"),babelrc:false,configFile:false,presets:[preset],
    caller:{name:"metro",platform:"android",isDev:false,isServer:false,supportsStaticESM:true}};
const sources=[
    'export default function Demo(){ const n: number = 42; return <Text>{n}</Text>; }',
    'export const x = (v?: {n:number}) => v?.n ?? 7;',
    'export async function load(){ return await Promise.resolve(12); }',
    'export const list = [1,2,3].map(x => x * 2);'
];
(async()=>{
    const evidence=[];
    for(const source of sources){
        const sync=babel.transformSync(source,opts),asyncResult=await babel.transformAsync(source,opts);
        assert.ok(sync?.code);assert.equal(sync.code,asyncResult.code);
        const callback=await new Promise((resolve,reject)=>babel.transform(source,opts,(e,v)=>e?reject(e):resolve(v)));
        assert.equal(callback.code,sync.code);
        const ast=await babel.parseAsync(source,opts);
        assert.ok(ast?.program);
        const fromAst=babel.transformFromAstSync(ast,source,opts);
        assert.equal(fromAst.code,sync.code);
        evidence.push(sha(sync.code));
    }
    const filename=path.join(root,"App.tsx");
    fs.writeFileSync(filename,sources[0]);
    const fileSync=babel.transformFileSync(filename,opts);
    const fileAsync=await babel.transformFileAsync(filename,opts);
    assert.equal(fileSync.code,fileAsync.code);assert.equal(sha(fileSync.code),evidence[0]);
    assert.ok(babel.loadPartialConfigSync(opts));assert.ok(await babel.loadPartialConfigAsync(opts));
    assert.throws(()=>babel.transformSync("const =;",opts));
    await assert.rejects(babel.transformAsync("const =;",opts));
    fs.writeFileSync(out,JSON.stringify({mode,babelVersion:babel.version,evidence,patches,
        lockSha256:sha(lockBytes),runtimeSourceSha256:mode==="candidate"?sha(fs.readFileSync(path.join(root,"appforge-dual-mode.cjs"))):null,
        scope:"ISOLATED_EXECUTION_EXPERIMENT",stableAdmission:"BLOCKED_LOCK_AND_LOCAL_SOURCE_REVIEW",nativeBuild:"NOT_RUN",activation:"NO"},null,2)+"\n");
})().catch(e=>{console.error(e);process.exitCode=1;});
