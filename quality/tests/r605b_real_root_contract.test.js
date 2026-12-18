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
 assert.match(wire,/input\.available\(\)==0/);
 assert.doesNotMatch(trial,/recordEvidence|deleteRecursively|\.writeBytes\(|\.renameTo\(/);
});

test('R606 pairs equal workers and uses identical checks with inverse order',()=>{
 const trial=read(base+'build/R605CInventoryTrial.kt');
 const profile=read(base+'build/R606Profile.kt');
 assert.match(trial,/R606Profile\.order\(index,round\)/);
 assert.match(trial,/total\.values\.all\{it\.runs==16\}/);
 assert.match(profile,/JVM1\(1\), RUST1\(1\), RUST4\(4\)/);
 assert.match(profile,/rotated\.reversed\(\)/);
 assert.match(trial,/stage\.stableInventoryTrial\(app,id,check,profile\)/);
 assert.match(trial,/R606_SELECTION_UNCHANGED=PASS/);
 assert.match(bridge,/nativeInventoryWire\(root\.absolutePath\.toByteArray\(Charsets.UTF_8\),workers\)/);
});
