import {readFileSync} from 'node:fs';
import assert from 'node:assert/strict';
import test from 'node:test';
const read=p=>readFileSync(new URL('../../'+p,import.meta.url),'utf8');
const base='android-app/app/src/main/java/com/appforge/studio/';
const benchmark=read(base+'build/R605BInventoryBenchmark.kt');
const bridge=read(base+'build/R605BRust.kt');
const native=read('native/r605b/src/lib.rs');
const screen=read(base+'OfflineBuildPackScreen.kt');
test('R605B preserves the standard seal authority and measures actual eight local roots',()=>{
  assert.match(benchmark,/BuildModuleUsage\.mutationLease\(\)\.use/);
  assert.match(benchmark,/RuntimeMutationLock\.acquire\(family\)\.use/);
  assert.match(benchmark,/stage\.requireUnselected\(app\)/);
  assert.match(benchmark,/R549MixedGeneration\.read\(home\)==null/);
  assert.match(benchmark,/stage\.stableInventory\(app,id,check\)/);
  assert.match(benchmark,/store\.acceptanceInventory\(check\)/);
  assert.match(benchmark,/R605BRust\.scan\(root,workers,check\)/);
  assert.match(benchmark,/require\(actual==expected\)/);
  assert.match(benchmark,/require\(verified\(app,stage,id,check\)==expected\)/);
  assert.match(benchmark,/owners.size==8/);
  assert.match(benchmark,/R540SelectionStore\(family\).read\(\)==production/);
  assert.doesNotMatch(benchmark,/recordEvidence|startR540Offline|deleteRecursively|\.writeBytes\(|\.renameTo\(/);
});
test('R605B native scan is anchored, bounded and checks exact UTF-16 order',()=>{
  assert.match(native,/libc::openat/);
  assert.match(native,/libc::O_NOFOLLOW/);
  assert.match(native,/LIMIT: usize = 250_000/);
  assert.match(native,/a.encode_utf16\(\).cmp\(b.encode_utf16\(\)\)/);
  assert.match(native,/fs::read_link\(/);
  assert.match(native,/same\(&before,&f.metadata\(\)\?\)/);
  assert.doesNotMatch(native,/create_dir|remove_file|File::create|\.write_all\(/);
  assert.match(bridge,/System.loadLibrary\("appforge_r605b"\)/);
  assert.match(bridge,/nativeCancel\(\)/);
});
test('R605C replaces the previous diagnostic action and keeps automatic report delivery',()=>{
  const op=screen.slice(screen.indexOf('fun startR605CInventoryTrial'),screen.indexOf('fun startR558RetirementReview'));
  assert.match(op,/!BuildConfig.DEBUG/);
  assert.match(op,/R540OfflineService.start\(app,token\)/);
  assert.match(op,/R605CInventoryTrial.run\(app,stageId/);
  assert.match(op,/publishR540Report\(report.toString\(\)\)/);
  assert.match(op,/APPFORGE_ENGINE_MUTATION=NO USER_DATA_DELETION=NO PRODUCTION_ACTIVATION=NO/);
  assert.match(screen,/ModuleInstallOperations.startR605CInventoryTrial\(context,id\)/);
  assert.match(screen,/Ortak çekirdek testi • Rust \/ JVM/);
});

test('R605C returns lossless entry maps only for an explicit unselected local trial',()=>{
 const trial=read(base+'build/R605CInventoryTrial.kt');
 const stage=read(base+'build/R540MigrationStage.kt');
 const generation=read(base+'build/R540PathStableGeneration.kt');
 const wire=read(base+'build/R605CInventoryWire.kt');
 assert.match(trial,/BuildModuleUsage\.mutationLease\(\)\.use/);
 assert.match(trial,/RuntimeMutationLock\.acquire\(family\)\.use/);
 assert.match(trial,/prior\.entries==actual\.entries/);
 assert.match(trial,/store\.acceptanceInventory\(check\)==expected\.entries/);
 assert.match(stage,/profile:R606Profile\?=null/);
 assert.match(stage,/if\(profile!=null\)generation\.verifiedInventoryTrial\(canceled,profile\) else generation\.verifiedInventory\(canceled\)/);
 assert.match(stage,/R549ArchiveProjection\.verify\(context,generation\.root,canceled\)/);
 assert.match(stage,/R549ToolProjection\.verify\(context,generation\.root,verified\.entries,canceled\)/);
 assert.match(generation,/verifiedInventoryImpl\(canceled,null\)/);
 assert.match(generation,/store\.treeDigest\(inventory\)==digest/);
 assert.match(generation,/validatedLocalMembers\(root\.toPath\(\)\)/);
 assert.match(native,/WIRE_LIMIT: usize = 64 \* 1024 \* 1024/);
 assert.match(wire,/input\.remaining\(\)==0/);
 assert.doesNotMatch(trial,/recordEvidence|deleteRecursively|\.writeBytes\(|\.renameTo\(/);
});

test('R609 pairs all sealed owners and rebuilds offline only after independent checks',()=>{
 const trial=read(base+'build/R605CInventoryTrial.kt');
 const stage=read(base+'build/R540MigrationStage.kt');
 const probe=read(base+'build/R607Probe.kt');
 const installer=read(base+'build/IsolatedModuleInstallerV3.kt');
 const matrix=read(base+'build/R539DeviceEvidence.kt');
 assert.match(trial,/owners\.size==8 && owners\.distinct\(\).size==8/);
 assert.match(trial,/total\.values\.all\{it\.runs==8\}/);
 assert.match(trial,/R610A_SELECTION_UNCHANGED=PASS/);
 assert.match(trial,/finally\{probe.stop\(\)\}/);
 assert.match(trial,/stage\.stableInventoryTrial\(app,id,check,profile,null\)/);
 assert.match(trial,/if\(optimized\)\{\s+profile.objects=shared/);
 assert.match(trial,/shared.finishTrial\(check\)[\s\S]*runR608Candidate/);
 assert.match(matrix,/entries.containsAll\(r608.entries\)/);
 assert.equal((matrix.match(/else if\(r608!=null\)R603StorageRetirement.completedInputs/g)||[]).length,2);
 assert.match(trial,/R540_BUILD_MATRIX=PASS.*R541_INTEGRATION_BUILD=PASS[\s\S]*R548_EXPORT_READBACK=PASS/);
 assert.equal((screen.match(/ModuleInstallOperations.startR605CInventoryTrial\(context,id\)/g)||[]).length,1);
 assert.match(stage,/if\(repeatProfile==null\) first else/);
 assert.match(stage,/it.digest==first.digest && it.entries==first.entries/);
 assert.match(installer,/readyImpl\(context,target,allowArchiveCompaction,allowTmpRecovery,migrationStage,null\)/);
 assert.match(installer,/trial.verified=R607Verification.run/);
 assert.match(probe,/verifiedInventoryTrial[\s\S]*R549ArchiveProjection.trial[\s\S]*R549ToolProjection.verify/);
 assert.match(bridge,/nativeVisit\(root\.absolutePath\.toByteArray\(Charsets.UTF_8\),workers,java\.util\.function\.Consumer/);
 assert.match(native,/b"AFI2"/);
});

test('R609 isolates trial routing, compares fresh builds and retains one export',()=>{
 const trial=read(base+'build/R605CInventoryTrial.kt');
 const runner=read(base+'build/R539DeviceEvidence.kt');
 const copy=read(base+'build/R87PersistentContent.kt');
 const store=read(base+'build/RuntimeGenerationStore.kt');
 const guard=read(base+'build/R603StorageRetirement.kt');
 const archive=read(base+'build/R549ArchiveProjection.kt');
 const tools=read(base+'build/R549ToolProjection.kt');
 assert.match(trial,/withContext\(R609Build\(stage,native\)\)\{build\(\)\} else build\(\)/);
 assert.match(trial,/require\(inputs==baselineInputs\)/);
 assert.match(runner,/hybrid==null \|\| r608!=null/);
 assert.match(runner,/integrationPassed && \(r608==null \|\| hybrid!=null\)/);
 assert.match(guard,/stage.stableInventoryTrial[\s\S]*session\?\.finishTrial\(check\)/);
 assert.match(copy,/stableInventoryTrial[\s\S]*r609LocalInventory/);
 assert.match(store,/R609Copy.materialize[\s\S]*R540TermuxCopySeal.verifyAndRebase[\s\S]*action\(clone\)/);
 assert.match(tools,/R610Layers.matches\(before,plan.entries,fast.inventory\(root,canceled\),false,canceled\)/);
 assert.match(archive,/if\(trial\)checkAbsent\(root,row\)[\s\S]*source\(central,row\)[\s\S]*VerifiedArtifactCache.matches\(target,row.sha/);
});

test('R610 runs the import-free Rust fixture in the Node guest and rejects a wrong answer',()=>{
 const guest=read(base+'build/R610Guest.kt');
 const code=guest.split('script.writeText("""')[1].split('""".trimIndent()')[0];
 const wasm=Buffer.from('0061736d010000000105016000017f03020100070a0106616e7377657200000a06010400412a0b','hex');
 const run=new Function('require','console',code);
 const out=[];
 const invoke=()=>run(name=>{assert.equal(name,'fs');return {readFileSync:()=>wasm}}, {log:s=>out.push(s)});
 invoke();
 assert.deepEqual(out,['R610_WASM_ANSWER=42']);
 wasm[wasm.length-2]=41;
 assert.throws(invoke,/answer/);
 const scripts='android-app/app/src/main/assets/device-build/';
 const smoke=read(scripts+'r545-expo-candidate-smoke.sh');
 for(const prefix of ['npm ci --offline ','node node_modules/expo/bin/cli export '])
   assert.equal(smoke.split('\n').filter(l=>l.trimStart().startsWith(prefix)).length,1);
 assert.ok(read(scripts+'r545-expo-native-candidate.sh').includes('if "$gradle" "$@" :app:assembleRelease '));
 assert.ok(read(scripts+'r88-project-matrix.sh').includes('     echo R539_PINNED_NPM=PASS'));
 assert.ok(read(scripts+'prepare-offline-pack.sh').includes('      tail -80 "$gw_log"'));
});

test('R610A samples verification and both arms with cleanup even on cancellation',()=>{
 const trial=read(base+'build/R605CInventoryTrial.kt');
 const stats=read(base+'build/R610DeviceStats.kt');
 assert.match(trial,/finally\{stats.finish\(log\)\}/);
 assert.match(trial,/resources.begin\("VERIFY"\)[\s\S]*resources.end\(\)[\s\S]*resources.begin\(arm\)[\s\S]*resources.end\(\)/);
 assert.match(trial,/R610_WASM_GUEST=PASS ANSWER=42/);
 assert.match(stats,/EXTRA_TEMPERATURE[\s\S]*div\(10.0\)/);
 assert.match(stats,/poll.shutdownNow\(\)[\s\S]*unregisterListener/);
 for(const key of ['AMBIENT_C','BATTERY_C','APP_PSS_MIB','RAM_AVAILABLE_MIB','VOLUME_FREE_GIB'])assert.ok(stats.includes(key));
});
