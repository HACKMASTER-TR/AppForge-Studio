import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import test from 'node:test';
const read=name=>readFileSync(new URL('../../android-app/app/src/main/java/com/appforge/studio/build/'+name,import.meta.url),'utf8');
test('R540 verified delta admission precedes candidate creation; existing stages require explicit resume',()=>{
 const s=read('R540MigrationStage.kt');
 assert.ok(s.indexOf('R540ArchivePrefetch.requireVerified(app)')<s.indexOf('val candidate=if(resumeStageId!=null)'));
 assert.ok(s.includes('R540_EXISTING_STAGE_REQUIRES_EXPLICIT_RESUME'));
 assert.ok(s.includes('R540_SELECTED_STAGE_PROTECTED'));
 assert.ok(s.includes('reopen(app,resumeStageId)'));
 const p=read('R540ArchivePrefetch.kt');
 const gate=p.slice(p.indexOf('internal fun requireVerified'),p.indexOf('suspend fun fetch'));
 assert.match(gate,/VerifiedArtifactCache.matches/);
 assert.doesNotMatch(gate,/\.download|\.mkdir|\.delete/);
 const i=read('IsolatedModuleInstallerV3.kt');
 assert.equal(i.split('if(migrationStage!=null && R540ArchivePrefetch.requireIfDelta').length-1,2);
});
