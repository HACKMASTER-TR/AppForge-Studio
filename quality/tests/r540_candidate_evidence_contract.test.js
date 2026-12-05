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
  assert.ok(m.includes('R539DeviceEvidence.runCandidate(context,this,progress)'));
  assert.ok(m.includes('StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING'));
  assert.ok(m.includes('RuntimeFileClone.sync(parent,true)'));
});
