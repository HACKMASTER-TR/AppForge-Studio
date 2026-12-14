import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import test from 'node:test';
const read=name=>readFileSync(new URL('../../android-app/app/src/main/java/com/appforge/studio/build/'+name,import.meta.url),'utf8');
test('R540 candidate namespace is private and has no promotion or removal operation',()=>{
  const s=read('R540MigrationStage.kt');
  assert.match(s,/private constructor\(private val home:File\)/);
  assert.match(s,/r540-migration-v1/);
  assert.match(s,/require\(home.mkdir\(\)\)/);
  assert.match(s,/BuildConfig.DEBUG && userApproved && sdkConsent/);
  assert.match(s,/BuildModuleUsage.mutationLease\(\)/);
  assert.match(s,/migrationStage=candidate/);
  assert.doesNotMatch(s,/deleteRecursively\(|fun (publish|activate|promote)\(/);
  assert.ok(s.includes('Files.move(temp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)'));
});
test('old module callers default to active paths and candidate receipts cannot borrow packed evidence',()=>{
  const s=read('IsolatedModuleInstallerV3.kt');
  assert.match(s,/migrationStage:R540MigrationStage\?=null/);
  assert.match(s,/migrationStage\?\.checkedHome\(app\) \?: app.noBackupFilesDir/);
  assert.match(s,/migrationStage==null && R87PersistentContent.hasMarker\(root\)/);
  assert.match(s,/migrationStage.stableDigest\(app,target\)/);
  assert.match(read('IsolatedModuleRuntimeV2.kt'),/layout\(migrationStage\?\.checkedHome\(app\) \?: app.noBackupFilesDir/);
});

test('R549 explicit unified consent acquires pinned portable host before creating candidate roots',()=>{
 const s=read('R540MigrationStage.kt');
 assert.match(s,/BuildModuleUsage.mutationLease\(\)[\s\S]*?onStep\("PREPARE_WINDOWS_PORTABLE"\)[\s\S]*?WindowsPortableHostStore.install\(app,[\s\S]*?R549_WINDOWS_PORTABLE_NOT_READY[\s\S]*?onStep\("STAGE_CREATE"\)/);
 assert.match(s,/if\(!OfflineBuildPackManager.moduleReady\(app,OfflineModuleId.WINDOWS_PORTABLE\)\)/);
 assert.match(s,/control.checkpoint\(\)[\s\S]*?acquisitionPending=true/);
 assert.doesNotMatch(s,/OfflineBuildPackManager.installModules\(/);
});
test('R549 candidate archive seeds use optional independent durable COW and retain hash gates',()=>{
 const s=read('IsolatedModuleInstallerV3.kt');
 assert.match(s,/migrationStage!=null && RuntimeFileClone.supported\(seedCache\)/);
 const copy=s.slice(s.indexOf('private fun copyToStage('));
 assert.match(copy,/VerifiedModuleDownload.sha\(source\) == expectedSha/);
 assert.match(copy,/RuntimeFileClone.copy\(source.toPath\(\),temp.toPath\(\),true\)/);
 assert.match(copy,/!Files.isSameFile\(source.toPath\(\),temp.toPath\(\)\)/);
 assert.match(copy,/VerifiedModuleDownload.sha\(temp\) == expectedSha/);
 assert.doesNotMatch(copy,/Files.createLink\(/);
});

test('R549 bounds new diagnostic stages without deleting old stages or blocking resume',()=>{
 const s=read('R540MigrationStage.kt');
 assert.match(s,/stages.count\{it !in retained\}<2/);
 assert.match(s,/if\(resume==null\)\{[\s\S]*?else requireFreshStageBudget\(app,existing\)[\s\S]*?val candidate=resume \?: create\(app\)/);
 assert.doesNotMatch(s,/deleteRecursively\(|Files.delete\(/);
});
