import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import test from 'node:test';
import {spawnSync} from 'node:child_process';
const root = new URL('../../', import.meta.url);
const read = path => readFileSync(new URL(path,root),'utf8');
const build = 'android-app/app/src/main/java/com/appforge/studio/build/';
const script = 'android-app/app/src/main/assets/device-build/r88-project-matrix.sh';
test('R539 strict evidence uses shared Linux and rejects absent pinned tools before clone', () => {
  const s=read(build+'R87PersistentContent.kt');
  const part=s.slice(s.indexOf('private fun evidenceRoot'),s.indexOf('internal fun packedExpoForProject'));
  assert.match(part,/OfflineBuildPackManager\.runtimeRootfs\(app\)/);
  assert.match(part,/require\(present \|\| recorded\)/);
  assert.ok(part.indexOf('requireEvidenceTools(active,id,p,timing)') < part.indexOf('withDisposableCopy(active,cas,p,scratch,canceled,timing,action)'));
  assert.ok(part.indexOf('requireEvidenceTools(active,id,null,timing)') < part.indexOf('withDiagnosticClone(scratch,canceled)'));
});
test('version evidence rejects fallback and shell remains syntactically valid',()=>{
  const s=read(script);
  assert.match(s,/R539_PINNED_NODE=PASS/);
  assert.match(s,/R539_PINNED_NPM=PASS/);
  assert.match(s,/R539_PINNED_RUST=PASS/);
  const r=spawnSync('sh',['-n'],{input:s,encoding:'utf8'});
  assert.equal(r.status,0,r.stderr);
});
test('sealed active roots can pass strict matrix while legacy packing contract stays intact',()=>{
  const s=read(build+'R88ProjectMatrix.kt');
  assert.ok(s.includes('passed==7 && (strictOffline || packed==7)'));
  assert.ok(s.includes('R(119|129|139|149|159|179|189|199|539)'));
  const gen=read(build+'RuntimeGenerationStore.kt');
  assert.ok(gen.includes('treeDigest(inventory(active,canceled))==j.getString("digest")'));
  assert.ok(gen.includes('R539_GENERATION_SEAL_MISMATCH'));
});
