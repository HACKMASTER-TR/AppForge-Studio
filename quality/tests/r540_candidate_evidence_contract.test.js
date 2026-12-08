import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import test from 'node:test';
const read=name=>readFileSync(new URL('../../android-app/app/src/main/java/com/appforge/studio/build/'+name,import.meta.url),'utf8');
test('candidate evidence uses only the selected isolated candidate root',()=>{
  const s=read('R87PersistentContent.kt');
  assert.ok(s.includes('migrationStage?.rootForEvidence(app,id) ?: evidenceRoot(app,id)'));
  assert.ok(s.includes('require(migrationStage==null){"R540_CANDIDATE_PACKED_UNSUPPORTED"}'));
  const m=read('R88ProjectMatrix.kt');
  for(const field of ['seed','gradleSeed','partialBaseline'])assert.ok(m.includes('val '+field+'=if(migrationStage==null'));
  assert.ok(m.includes('migrationStage=migrationStage,action=build'));
  assert.ok(m.includes('R540_ACTIVE_PACKED_CATALOG_USED=NO'));
});
test('candidate matrix cannot claim activation or use a caller supplied report',()=>{
  const s=read('R539DeviceEvidence.kt');
  assert.ok(s.includes('passed.size==10 && passed.toSet()==expected'));
  assert.ok(s.includes('R540_ACTIVATION=NOT_AUTHORIZED'));
  assert.ok(s.includes('PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN'));
  const m=read('R540MigrationStage.kt');
  assert.ok(m.includes('R539DeviceEvidence.runCandidate(context,this,progress,onStage,onResult,checkpoint)'));
  assert.ok(m.includes('StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING'));
  assert.ok(m.includes('RuntimeFileClone.sync(parent,true)'));
});

test('R540 fixed project evidence is bound to exact immutable inputs before and after acceptance',()=>{
 const s=read('R539DeviceEvidence.kt');
 assert.match(s,/val inputs=migrationStage\?\.evidenceInputs\(app,::checkOffline\)/);
 assert.match(s,/val after=migrationStage.evidenceInputs\(app,::checkOffline\)/);
 assert.match(s,/require\(inputs==after\)/);
 assert.match(s,/R540BuildEvidenceBinding.lines\(after\)/);
 assert.match(s,/R540_STABLE_CLOSURE=NOT_VERIFIED/);
 const stage=read('R540MigrationStage.kt');
 assert.match(stage,/else -> inputs\["ROOT_"\+id.name\]=stableDigest\(app,id,canceled\)/);
 assert.match(stage,/TemplateIntegrity.requireBundled/);
 assert.match(stage,/WindowsPortableHostStore.requireVerifiedHost/);
 assert.match(stage,/app.applicationInfo.sourceDir/);
 assert.match(stage,/R540BuildEvidenceBinding.requireMatchingDiagnostic/);
 const review=stage.slice(stage.indexOf('internal fun reviewBuildEvidence'),stage.indexOf('internal fun recordEvidence'));
 assert.doesNotMatch(review,/\.select\(|\.rollback\(|\.write\(/);
});

test('offline matrix service owns only its own operation and partial reports cannot authorize activation',()=>{
 const screen=read('../OfflineBuildPackScreen.kt');
 const service=read('../R540OfflineService.kt');
 assert.ok(screen.includes('if(offlineToken!=null)return;pauseRequested=true;job?.cancel()'));
 assert.ok(screen.includes('if(!ownsOffline(token))return'));
 assert.ok(screen.includes('R540_CANCEL_REASON='));
 assert.ok(screen.includes('R540_PARTIAL_RESULTS='));
 assert.ok(service.includes('FOREGROUND_SERVICE_TYPE_SPECIAL_USE'));
 assert.ok(service.includes('PARTIAL_WAKE_LOCK'));
 assert.ok(service.includes('offlineServiceStopped'));
 assert.ok(read('R539DeviceEvidence.kt').includes('checkpoint()'));
});
