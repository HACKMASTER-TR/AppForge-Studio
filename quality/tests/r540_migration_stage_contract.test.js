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
  assert.match(s,/RuntimeGenerationStore\(root\).reviewArchiveSeal/);
  assert.match(read('IsolatedModuleRuntimeV2.kt'),/layout\(migrationStage\?\.checkedHome\(app\) \?: app.noBackupFilesDir/);
});
