import {readFileSync} from 'node:fs';
import assert from 'node:assert/strict';
import test from 'node:test';

const screen=readFileSync(new URL('../../android-app/app/src/main/java/com/appforge/studio/OfflineBuildPackScreen.kt',import.meta.url),'utf8');
const dialog=screen.slice(screen.indexOf('if(r540Confirm)AlertDialog'),screen.indexOf('if(r541HistoryOpen)AlertDialog'));
const front=screen.slice(screen.indexOf('item(key="r540-archive-delta")'),screen.indexOf('items(OfflineModules.all'));
const targeted=dialog.slice(dialog.indexOf('if(r605TestSection=="targeted")Column'),dialog.indexOf('Text("Depolama ve güvenli bakım'));
const maintenance=dialog.slice(dialog.indexOf('if(r605TestSection=="maintenance")Column'),dialog.indexOf('Text("Kurulum seçenekleri'));
const setup=dialog.slice(dialog.indexOf('if(r605TestSection=="setup")Column'));
test('R605 routine test UI is compact and advanced sections are closed initially',()=>{
  assert.match(screen,/var r605TestSection by remember\{mutableStateOf\(""\)\}/);
  assert.match(screen,/var r605ReportOpen by remember\{mutableStateOf\(false\)\}/);
  assert.match(front,/r605TestSection=if\(r540Stages.isEmpty\(\)\)"setup" else ""/);
  for(const label of ['Motor testleri','Teşhis merkezi','Test sonuçları'])assert.ok(front.includes(label));
  assert.match(dialog,/Tam çevrimdışı test/);
  assert.match(dialog,/Yeni APK ile bağımsız tam kabul/);
  assert.match(dialog,/Depolamayı ölç/);
  assert.doesNotMatch(front,/Son kapanış \/ çökme teşhisini kopyala|R541 Fast HTML/);
  assert.match(front,/if\(r605ReportOpen\)Column[\s\S]*?R540 raporunu kopyala[\s\S]*?Test ZIP dosyasını dışarı aktar[\s\S]*?Test çıktı geçmişi/);
});
test('R605 targeted and maintenance handlers stay separately reachable',()=>{
  for(const marker of ['integrationOnly=true','pythonOnly=true','normalPython=true','expoOnly=true','donorProbe=true','packedTrial=true','startR549SelectionRehearsal','startR553FrozenEngineReview','startR553VerityProbe','Son kapanış / çökme teşhisini kopyala','R541 Fast HTML','"PARALLEL"'])assert.ok(targeted.includes(marker),marker);
  for(const marker of ['startR549ObjectReview','startR555SharedEnginePlan','startR558RetirementReview','startR559AcceptanceCheckpoint','R603_HOLD','R603_RESTORE','R603_PREVIEW','R603_APPLY','RETIRE_PREVIEW','r573ReleaseConfirm=true','HOLD_OLD','RESTORE_OLD','RECOVER_LEGACY_HOLD','FINAL_PREVIEW','r576FinalConfirm=true','"PREVIEW"','r566RetireConfirm=true','r565CompressConfirm=true','r553CompressConfirm=true','r549GcConfirm=gc'])assert.ok(maintenance.includes(marker),marker);
  assert.match(setup,/confirmButton=\{if\(r605TestSection=="setup"\)TextButton\(enabled=!busy && !preparing && r540SdkConsent/);
  assert.match(setup,/startR540Prefetch\(context,r540Selected,r540SdkConsent/);
  assert.match(maintenance,/r540Confirm=false;r603RuntimeAttested=false;r603Confirm="R603_APPLY"/);
  assert.match(maintenance,/r540Confirm=false;r576RuntimeAttested=false;r576FinalConfirm=true/);
  assert.doesNotMatch(dialog,/startR549ObjectApply\(|startR553StorageOptimization\(/);
});
