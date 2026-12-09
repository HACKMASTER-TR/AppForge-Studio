"use strict";
// Candidate lock study: run Babel with the installed exact published closure.
// This is not a native Expo build and never waives the strict stable gate.
const fs=require("node:fs"), path=require("node:path"), crypto=require("node:crypto");
const {createRequire}=require("node:module");
const root=path.resolve(process.argv[2]), output=path.resolve(process.argv[3]);
const req=createRequire(path.join(root,"package.json"));
const lock=JSON.parse(fs.readFileSync(path.join(root,"package-lock.json"),"utf8"));
const rows=Object.entries(lock.packages).filter(([p])=>p);
const unstable=rows.filter(([,v])=>!/^\d+\.\d+\.\d+(?:\+[0-9A-Za-z.-]+)?$/.test(v.version||""));
const report={scope:"EXPO_BABEL_TRANSFORM_ONLY",activation:"NO",nativeBuild:"NOT_RUN",
    stableGate:unstable.length?"BLOCKED":"SOURCE_LOCK_ONLY",prereleases:unstable.map(([p,v])=>({path:p,version:v.version})),
    consumers:rows.filter(([,v])=>v.dependencies?.gensync).map(([p,v])=>({path:p,range:v.dependencies.gensync})),
    status:"FAIL"};
(async()=>{
    try {
        const babel=req("@babel/core");
        const preset=req.resolve("babel-preset-expo");
        const source="export default function Demo(){ const n: number = 42; return <Text>{n}</Text>; }";
        const options={cwd:root,filename:path.join(root,"App.tsx"),babelrc:false,configFile:false,
            presets:[preset],caller:{name:"metro",platform:"android",isDev:false,isServer:false,supportsStaticESM:true}};
        const sync=babel.transformSync(source,options);
        const asyncResult=await babel.transformAsync(source,options);
        if(!sync?.code||sync.code!==asyncResult?.code||!sync.code.includes("42")||sync.code.includes("<Text>")) throw Error("Transform mismatch");
        report.babelVersion=babel.version; report.syncAsync="PASS";
        report.transformedSha256=crypto.createHash("sha256").update(sync.code).digest("hex");
        report.status="TRANSFORM_PASS";
    } catch(e){report.error=String(e.stack||e);process.exitCode=1;}
    finally {fs.writeFileSync(output,JSON.stringify(report,null,2)+"\n");console.log(JSON.stringify(report));}
})();
