import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import test from 'node:test';
import {createRequire} from 'node:module';
const read=name=>readFileSync(new URL('../../android-app/app/src/main/java/com/appforge/studio/build/'+name,import.meta.url),'utf8');
test('R540 verified delta admission precedes candidate creation; existing stages require explicit resume',()=>{
 const s=read('R540MigrationStage.kt');
 assert.ok(s.indexOf('R540ArchivePrefetch.requireVerified(app)')<s.indexOf('val resume=if(resumeStageId!=null)'));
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

test('R540 all reviewed static pins are prepared before new root creation and cannot fetch again in staged install',()=>{
 const s=read('R540MigrationStage.kt');
 assert.ok(s.indexOf('R540_SELECTED_STAGE_PROTECTED')<s.indexOf('R540ArchivePrefetch.prepareAdditionalPins(app,control,onProgress)'));
 assert.ok(s.indexOf('R540ArchivePrefetch.prepareAdditionalPins(app,control,onProgress)')<s.indexOf('val candidate=resume ?: create(app)'));
 const p=read('R540ArchivePrefetch.kt');
 const prep=p.slice(p.indexOf('internal suspend fun prepareAdditionalPins'));
 assert.match(prep,/R68PinnedAndroidArchives\.plan/);
 assert.match(prep,/IsolatedModuleInstallerV3\.toolArchives/);
 assert.match(prep,/for\(pin in R548ArchiveDemand.coalesce\(demands\)\)/);
 assert.equal(prep.split('!Files.exists(source.toPath(),LinkOption.NOFOLLOW_LINKS)').length-1,1);
 assert.equal(prep.split('pin.sha !in delta').length-1,1);
 assert.match(prep,/if\(pin.sha !in delta && !Files.exists\(source.toPath\(\),LinkOption.NOFOLLOW_LINKS\)\) \{[\s\S]*?if\(pin.redirect\)VerifiedModuleDownload.download[\s\S]*?else VerifiedModuleDownload.download[\s\S]*?\n            \}\n            requirePinned\(source,pin.sha,pin.bytes,pin.maxBytes\)/);
 const i=read('IsolatedModuleInstallerV3.kt');
 assert.equal(i.split('R540ArchivePrefetch.requirePinned(archiveSource').length-1,2);
});
test('R540 selection compares generation identity, not a mutable proof hash',()=>{
 const s=read('R540SelectionStore.kt');
 assert.match(s,/old.current\?\.stage!=candidate.stage/);
 assert.match(s,/old.previous\?\.stage!=candidate.stage/);
 assert.match(s,/state.current\?\.stage!=state.previous\?\.stage/);
});

test('R540 signed APT union preflight precedes new stage, staged install cannot fetch APT',()=>{
 const s=read('R540MigrationStage.kt');
 assert.ok(s.indexOf('R540ArchivePrefetch.prepareSignedApt(app,control,onProgress)')<s.indexOf('val candidate=resume ?: create(app)'));
 const p=read('R540ArchivePrefetch.kt');
 const prep=p.slice(p.indexOf('internal suspend fun prepareSignedApt'),p.indexOf('internal fun requireSignedApt'));
 assert.ok(prep.indexOf('V9SelectiveR2ModuleCache.status(app,plan)')<prep.indexOf('V9SelectiveR2ModuleCache.fetchSelectedWithConsent'));
 assert.match(prep,/missing.isEmpty\(\)/);
 const gate=p.slice(p.indexOf('internal fun requireSignedApt'),p.indexOf('internal suspend fun prepareAdditionalPins'));
 assert.match(gate,/signedPlan/);
 assert.match(gate,/missing.isEmpty\(\)/);
 assert.doesNotMatch(gate,/fetchSelectedWithConsent/);
 const i=read('IsolatedModuleInstallerV3.kt');
 assert.match(i,/if\(migrationStage!=null\) \{\s*R540ArchivePrefetch.requireSignedApt\(app,bundle,selectedApt,architecture.distroArchitecture\)\s*\} else V9SelectiveR2ModuleCache.fetchSelectedWithConsent/);
});

test('R540 rootfs and frozen PyO3 preflight precedes candidate creation and refuses installer fallback',()=>{
 const s=read('R540MigrationStage.kt');
 assert.ok(s.indexOf('R540ArchivePrefetch.prepareRootfsAndPyo3(app,control,onProgress)')<s.indexOf('val candidate=resume ?: create(app)'));
 const p=read('R540ArchivePrefetch.kt');
 assert.match(p,/prepareVerifiedCache\(manifest/);
 assert.match(p,/preserveInvalid=true/);
 const r=read('IsolatedModuleRuntimeV2.kt');
 assert.match(r,/installer.installFromVerifiedCache\(manifest,isolated,source,onProgress\)/);
 const i=read('IsolatedModuleInstallerV3.kt');
 assert.match(i,/if\(migrationStage!=null\) \{\s*require\(R508Pyo3Seed.ready\(app\)\)/);
 const terminal=readFileSync(new URL('../../android-app/app/src/main/java/com/appforge/studio/terminal/VerifiedLinuxRootfsInstaller.kt',import.meta.url),'utf8');
 assert.match(terminal,/if\(localArchive!=null\) \{/);
 assert.match(terminal,/\} else downloadVerifiedSource\(/);
 const preflight=terminal.slice(terminal.indexOf('internal fun prepareVerifiedCache'),terminal.indexOf('private suspend fun downloadVerifiedSource'));
 assert.match(preflight,/R249RootfsCache.canonical/);
 assert.doesNotMatch(preflight,/\.compact\(|\.delete\(/);
 assert.match(read('R508Pyo3Seed.kt'),/R540_EXISTING_PYO3_INVALID/);
});

test('R540 module-center diagnostic preserves explicit stage choice and isolates active journal',()=>{
 const s=readFileSync(new URL('../../android-app/app/src/main/java/com/appforge/studio/OfflineBuildPackScreen.kt',import.meta.url),'utf8');
 const prep=s.slice(s.indexOf('fun startR540Prefetch('),s.indexOf('fun startR540Offline('));
 assert.match(prep,/R540_STAGE_CHOICE_CHANGED/);
 assert.match(prep,/R540ArchivePrefetch.fetch\(app,true,downloadControl,onStep=/);
 assert.match(prep,/R540MigrationStage.prepareAll\(app,true,sdkConsent,downloadControl,resumeStageId,freshStageSnapshot=freshStageSnapshot,onStep=/);
 assert.doesNotMatch(prep,/\bpublish\(|completedInstall.value=selected/);
 const offline=s.slice(s.indexOf('fun startR540Offline('),s.indexOf('fun lifecycle('));
 assert.match(offline,/R540MigrationStage.reopen\(app,stageId\)/);
 assert.match(offline,/stage.verifyOffline\(app,onStage=/);
 assert.match(offline,/onResult=\{id,row->partial\[id.name\]=row\}/);
 assert.match(offline,/checkpoint=\{downloadControl.checkpoint\(\)\}/);
 assert.match(offline,/R540OfflineService.start\(app,token\)/);
 assert.match(offline,/R540_BUILD_MATRIX=PASS/);
 assert.doesNotMatch(offline,/\bpublish\(|R540SelectionStore|\.select\(/);
 assert.match(s,/RadioButton\(selected=r540Selected==id/);
 assert.match(s,/if\(r540Prefetch.value\)activeProgress.value=stopping else publish\(stopping\)/);
});

test('R540 installer only admits the exact path-stable PREPARING root and has no legacy fallback',()=>{
 const m=read('OfflineBuildPackManager.kt');
 const entry=m.slice(m.indexOf('internal suspend fun executeIsolatedForAcceptance'),m.indexOf('private suspend fun execute('));
 assert.match(entry,/migrationStage.requireInstallationRoot\(context,owner,module,rootfs\)/);
 assert.match(entry,/LinuxShellEngine\(context,candidateTermux=migrationStage!=null\)/);
 const s=read('R540MigrationStage.kt');
 const gate=s.slice(s.indexOf('internal fun requireInstallationRoot'),s.indexOf('internal fun requireUnselected'));
 assert.match(gate,/module in ModuleIsolationV1.request\(owner\).dependencyOrder/);
 assert.match(gate,/require\(rootfs==active\)/);
 assert.match(gate,/R540PathStableGeneration.open\(home,owner,arch\).requirePreparing\(\)/);
 assert.match(read('R540PathStableGeneration.kt'),/require\(read\(\).contentEquals\(bytes\("PREPARING",""\)\)\)/);
 const i=read('IsolatedModuleInstallerV3.kt');
 // Every acceptance entry point must forward the exact candidate owner.
 const calls=i.split('OfflineBuildPackManager.executeIsolatedForAcceptance(').slice(1);
 assert.equal(calls.length,9);
 assert.equal(i.split('control,migrationStage=migrationStage,owner=target)').length-1,calls.length);
 for(const call of calls) {
   const end=call.indexOf('control,migrationStage=migrationStage,owner=target)');
   assert.ok(end>=0, 'Acceptance call must retain exact candidate owner');
 }
 const expoStart=i.indexOf('if(migrationStage!=null && target==OfflineModuleId.EXPO_REACT_NATIVE){');
 assert.ok(expoStart>=0);
 const expo=i.slice(expoStart,i.indexOf('if(candidatePython) R543PythonCandidate.recordAccepted(staged)',expoStart));
 assert.equal(expo.split('OfflineBuildPackManager.executeIsolatedForAcceptance(').length-1,2);
 assert.match(expo,/R545ExpoCandidateInputs\.stage\(app,staged,canceled\)/);
 assert.match(expo,/val allowWarmup=OfflineBuildPackManager\.hasValidatedInternet\(app\)\s*if\(allowWarmup\)\{\s*DownloadNetwork\.requireExternalConsent\(\)/);
 for(const [mode,flag] of [['warm',0],['offline',1]]) {
   const command='"APPFORGE_DEVICE_OFFLINE='+flag+' /bin/sh /workspace/runtime/r545-expo-candidate-smoke.sh '+mode+'"';
   assert.ok(expo.includes(command));
   const pos=expo.indexOf(command);
   const before=expo.lastIndexOf('OfflineBuildPackManager.executeIsolatedForAcceptance(app,staged,workspace,target,operation,',pos);
   assert.ok(before>=0);
   assert.match(expo.slice(pos+command.length),/^\s*,\s*\{onProgress\(observed\(it\)\)\},control,migrationStage=migrationStage,owner=target\)/);
 }
 assert.match(expo,/\}\s*job\.ensureActive\(\);control\.checkpoint\(\)\s*OfflineBuildPackManager\.executeIsolatedForAcceptance/);
 const warmExpo=expo.indexOf('r545-expo-candidate-smoke.sh warm');
 const offlineExpo=expo.indexOf('r545-expo-candidate-smoke.sh offline');
 const receiptExpo=expo.indexOf('R545ExpoCandidateInputs.recordLocalExport(staged)');
 assert.ok(expo.indexOf('R545ExpoCandidateInputs.stage(app,staged,canceled)')<warmExpo && warmExpo<offlineExpo && offlineExpo<receiptExpo);
 assert.ok(expoStart+receiptExpo<i.indexOf('val seal = File(staged, RECEIPT)',expoStart));
 assert.match(i,/if\(target==OfflineModuleId.EXPO_REACT_NATIVE\)R545ExpoCandidateInputs\.requireNativeBuild\(root\)/);
 assert.ok(expo.indexOf('R545ExpoCandidateInputs.recordNativeBuild(staged)')>receiptExpo);
 assert.ok(expoStart+expo.indexOf('R545ExpoCandidateInputs.recordNativeBuild(staged)')<i.indexOf('val seal = File(staged, RECEIPT)',expoStart));
 assert.match(read('R540ArchivePrefetch.kt'),/\+ R545ExpoCandidateInputs\.gradleArchive/);
 assert.ok(s.indexOf('R545ExpoCandidateInputs.preflight(app)')>=0 && s.indexOf('R545ExpoCandidateInputs.preflight(app)')<s.indexOf('R70SharedArchives.migrateInstalled(app'));

 const ndkStart=i.indexOf('if(migrationStage!=null && target==OfflineModuleId.RUST_ANDROID_NDK){');
 const ndk=i.slice(ndkStart,i.indexOf('if(candidatePython) R543PythonCandidate.recordAccepted(staged)',ndkStart));
 assert.ok(ndkStart>=0);
 assert.match(ndk,/R545Ndk30Install\.stageInputs\(app,workspace,canceled\)/);
 assert.match(ndk,/job\.ensureActive\(\);control\.checkpoint\(\)/);
 assert.match(ndk,/"APPFORGE_DEVICE_OFFLINE=1 "\+command,\{onProgress\(observed\(it\)\)\},control,migrationStage=migrationStage,owner=target\)/);
 assert.ok(ndk.indexOf('R545Ndk30Install.record(staged,auth)')>ndk.indexOf('executeIsolatedForAcceptance'));
 assert.ok(s.indexOf('R545Ndk30Install.authorize(app)')<s.indexOf('R545Ndk30Install.prefetch(app,control,onProgress)'));
 assert.ok(s.indexOf('R545Ndk30Install.prefetch(app,control,onProgress)')<s.indexOf('val candidate=resume ?: create(app)'));
 const start=i.indexOf('if(migrationStage!=null && target==OfflineModuleId.ANDROID_CORE){');
 assert.ok(start>=0);
 const upgrade=i.slice(start,i.indexOf('if(candidatePython) R543PythonCandidate.recordAccepted(staged)',start));
 assert.match(upgrade,/DownloadNetwork\.requireExternalConsent\(\)/);
 assert.match(upgrade,/job\.ensureActive\(\);control\.checkpoint\(\)/);
 assert.match(upgrade,/executeIsolatedForAcceptance\(app,staged,workspace,target,operation,command,\s*\{onProgress\(observed\(it\)\)\},control,migrationStage=migrationStage,owner=target\)/);
 const install=upgrade.indexOf('APPFORGE_DEVICE_OFFLINE=0 /bin/sh /workspace/runtime/r543-install-android-core.sh');
 const warm=upgrade.indexOf('APPFORGE_DEVICE_OFFLINE=0 /bin/sh /workspace/runtime/prepare-offline-pack.sh android');
 const offline=upgrade.indexOf('APPFORGE_DEVICE_OFFLINE=1 /bin/sh /workspace/runtime/prepare-offline-pack.sh android');
 const record=upgrade.indexOf('R543AndroidCore.recordAccepted(staged)');
 assert.ok(install>=0 && warm>install && offline>warm && record>offline);
 assert.match(read('R540ArchivePrefetch.kt'),/\+ R543AndroidCore\.archives/);
 assert.match(i,/if\(migrationStage!=null && target==OfflineModuleId.ANDROID_CORE\) R543AndroidCore\.archives else emptyList\(\)/);
});
test('R540 offline diagnostic cannot overwrite evidence for selected or rollback generations',()=>{
 const s=read('R540MigrationStage.kt');
 const gate=s.slice(s.indexOf('internal fun requireUnselected'),s.indexOf('internal fun rootForEvidence'));
 assert.match(gate,/state.current\?\.stage!=stage.name && state.previous\?\.stage!=stage.name/);
 assert.match(s,/internal fun recordEvidence\(context:Context,report:String\) \{\s*requireUnselected\(context\)/);
 assert.match(read('R539DeviceEvidence.kt'),/mutationLease\(\).use \{\s*migrationStage\?\.requireUnselected\(app\)/);
});

test('R540 diagnostic failure keeps stage and bounded cause without active READY journal',()=>{
 const s=readFileSync(new URL('../../android-app/app/src/main/java/com/appforge/studio/OfflineBuildPackScreen.kt',import.meta.url),'utf8');
 assert.match(s,/r540Failure\(context,stage,activeProgress.value,e,selectedStageId=resumeStageId\)/);
 assert.match(s,/R540FailureDiagnostic.report\(stage,event\?\.moduleId\?\.name,event\?\.phase\?\.name,error\)/);
 assert.match(s,/val selected=selectedStageId\?\.takeIf\{it.matches\(Regex\("stage-\[0-9a-f-\]\{36\}"\)\)\}/);
 assert.match(s,/publishR540Report\(report\+\(if\(selected!=null\)"R540_SELECTED_STAGE="\+selected\+"\\n" else ""\)\)/);
 assert.match(s,/clipboard.setPrimaryClip\(android.content.ClipData.newPlainText\("R540 raporu",pending.report\)\)/);
 const m=read('R540MigrationStage.kt');
 for(const phase of ['SIGNED_RELEASE','DELTA_REVERIFY','SIGNED_APT','STATIC_TOOL_PINS','ROOTFS_PYO3','STAGE_CREATE'])assert.ok(m.includes('onStep("'+phase+'")'));
 assert.match(m,/onStep\("INSTALL_"\+id.name\)/);
});

test('isolated guest failure retains exit, command, APT phase and selected tail, without changing successful exit admission',()=>{
 const m=read('OfflineBuildPackManager.kt');
 assert.match(m,/if\(result.exitCode!=0 && diagnosticBase!=null && suffix.startsWith\("isolated-"\)\)/);
 assert.match(m,/CommandFailure\(result.exitCode,/);
 const d=read('R540FailureDiagnostic.kt');
 for(const field of ['EXIT_CODE=','COMMAND=','APT_PHASE=','GUEST='])assert.ok(d.includes(field));
 assert.match(d,/takeLast\(20\)/);
 const apt=readFileSync(new URL('../../android-app/app/src/main/assets/device-build/apt-snapshot-lock.sh',import.meta.url),'utf8');
 assert.match(apt,/APPFORGE_APT_INSTALL_EXIT/);
 assert.match(apt,/dpkg audit reports incomplete packages/);
 assert.match(apt,/installed package state mismatch/);
 assert.match(apt,/new transaction lock verification failed/);
});

test('R540 certificate recovery is limited to original authenticated Android Core clone and full verification',()=>{
 const m=read('OfflineBuildPackManager.kt');
 assert.match(m,/if\(migrationStage!=null\)"APPFORGE_R540_TERMUX_CANDIDATE=1 "/);
 const apt=readFileSync(new URL('../../android-app/app/src/main/assets/device-build/apt-snapshot-lock.sh',import.meta.url),'utf8');
 const recover=apt.slice(apt.indexOf('as_r540_recover_ca_certificates()'),apt.indexOf('as_install_files()'));
 assert.match(recover,/APPFORGE_R2_RELEASE_AUTHORIZED/);
 assert.match(recover,/\$as_owner" = ANDROID_CORE/);
 assert.match(recover,/\$as_arch" = arm64/);
 assert.match(recover,/\$2=="iF " && \$1=="ca-certificates"/);
 assert.match(recover,/if ! as_r540_probe_perl;then/);
 assert.match(recover,/dpkg --configure ca-certificates/);
 assert.doesNotMatch(recover,/dpkg --configure -a|--force|apt-get install/);
 assert.match(apt,/as_r540_recover_ca_certificates \|\| return 60/);
 assert.ok(apt.indexOf('as_r540_recover_ca_certificates || return')<apt.indexOf('as_audit=$(dpkg --audit)'));
});

test('R540 fresh PRoot reentry is one-shot, same-root and transaction digest bound',()=>{
 const m=read('OfflineBuildPackManager.kt');
 assert.match(m,/command.startsWith\("APPFORGE_R540_CANDIDATE=1 "\)/);
 assert.match(m,/result.exitCode==75 && windowsProrootReentry==0/);
 assert.match(m,/APPFORGE_R540_PERL_REENTRY_REQUIRED:/);
 assert.match(m,/findAll\(result.output\).toList\(\).singleOrNull\(\)/);
 assert.match(m,/execute\(shell,rootfs,workspace,"\$suffix-perl-reentry"/);
 const apt=readFileSync(new URL('../../android-app/app/src/main/assets/device-build/apt-snapshot-lock.sh',import.meta.url),'utf8');
 assert.match(apt,/as_r540_transaction_manifest/);
 assert.match(apt,/as_r540_reopen_reentry \|\|/);
 assert.match(apt,/APPFORGE_R540_PERL_REENTRY_AUTHENTICATED/);
 assert.match(apt,/APPFORGE_R540_PERL_PROBE_FAILED_FRESH_SESSION/);
 assert.match(apt,/as_r540_seal_reentry \|\| return "\$as_install_rc"/);
});

test('R540 alternate static-loader route is scoped to authenticated reentry and default Perl remains mandatory',()=>{
 const m=read('OfflineBuildPackManager.kt');
 const shell=readFileSync(new URL('../../android-app/app/src/main/java/com/appforge/studio/terminal/LinuxShellEngine.kt',import.meta.url),'utf8');
 assert.match(shell,/disableStaticLoader: Boolean = false/);
 assert.match(shell,/listOf\("--no-static-loader"\)/);
 assert.match(m,/val r540AlternateLoader=module==OfflineModuleId.ANDROID_CORE && r2Authorized/);
 assert.match(m,/windowsProrootReentry==1/);
 assert.match(m,/disableStaticLoader = r540AlternateLoader/);
 assert.match(m,/if\(r540AlternateLoader && result.exitCode==0\)/);
 assert.match(m,/normal.exitCode==0/);
 assert.match(m,/R540_DEFAULT_LOADER_PERL_FAILED/);
});

test('R540 terminal preparation and matrix results queue automatic clipboard copy until foreground focus',()=>{
 const s=readFileSync(new URL('../../android-app/app/src/main/java/com/appforge/studio/OfflineBuildPackScreen.kt',import.meta.url),'utf8');
 assert.match(s,/r540PendingClipboard.value=ClipboardReport\(clipboardSequence.incrementAndGet\(\),report\)/);
 assert.match(s,/publishR540Report\("R540_PREPARATION=PASS/);
 assert.match(s,/publishR540Report\("R540_PREPARATION=CANCELED/);
 const offline=s.slice(s.indexOf('fun startR540Offline('),s.indexOf('fun lifecycle('));
 const cancelStart=offline.indexOf('catch(e:CancellationException)');
 const cancelEnd=offline.indexOf('catch(e:Exception)',cancelStart);
 assert.ok(cancelStart>=0 && cancelEnd>cancelStart);
 const canceled=offline.slice(cancelStart,cancelEnd);
 // Preflight also has an Exception catch; find the terminal failure catch after cancellation.
 assert.match(canceled,/publishR540Report\(buildString\{[\s\S]*?appendLine\("R540_BUILD_MATRIX=CANCELED"\)/);
 assert.match(canceled,/appendLine\("R540_CANCEL_REASON="\+reason\)/);
 assert.match(canceled,/appendLine\("R540_LAST_STEP="\+current\)/);
 assert.match(canceled,/partial.values.forEach\{appendLine\(it\)\}/);
 assert.match(canceled,/appendLine\("PRODUCTION_ACTIVATION=NO"\)/);
 assert.match(offline,/val report=if\(integrationOnly\)R539DeviceEvidence.runIntegrationOnly[\s\S]*?else stage.verifyOffline[\s\S]*?publishR540Report\(report\)/);
 const normal=offline.slice(offline.indexOf('else stage.verifyOffline'),offline.indexOf('publishR540Report(report)'));
 const focused=offline.slice(offline.indexOf('val report=if(integrationOnly)'),offline.indexOf('else stage.verifyOffline'));
 for(const branch of [normal,focused]){
   assert.match(branch,/timing.step\(name\)/);
   assert.match(branch,/checkpoint=\{downloadControl.checkpoint\(\)\}/);
   assert.match(branch,/r540OfflineProgress.value=done/);
 }
 assert.match(s,/if\(busy \|\| !clipboardFocused \|\| !clipboardView.hasWindowFocus\(\)\)return@LaunchedEffect/);
 assert.match(s,/r540PendingClipboard.compareAndSet\(item,null\)/);
 assert.match(s,/Otomatik kopyalama başarısız/);
});

test('R540 new stage requires explicit snapshot, preserves previous stages and protects Linux receipt',()=>{
 const s=read('R540MigrationStage.kt');
 assert.match(s,/freshStageSnapshot==null \|\| \(resumeStageId==null && existing==freshStageSnapshot && existing.isNotEmpty\(\)\)/);
 assert.match(s,/require\(existingStageIds\(app\)==existing\)/);
 assert.match(s,/R540SelectionStore\(reopen\(app,existing.first\(\)\).checkedHome\(app\).parentFile!!\).read\(\)/);
 assert.doesNotMatch(s,/deleteRecursively\(|\.renameTo\(/);
 const i=read('IsolatedModuleInstallerV3.kt');
 assert.match(i,/\(target==OfflineModuleId.LINUX_RUNTIME && migrationStage==null\)/);
 assert.match(i,/File\(root,RECEIPT\).exists\(\) && !ready/);
 const ui=readFileSync(new URL('../../android-app/app/src/main/java/com/appforge/studio/OfflineBuildPackScreen.kt',import.meta.url),'utf8');
 assert.match(ui,/RadioButton\(selected=r540Fresh,onClick=\{r540Fresh=true;r540Selected=null\}\)/);
 assert.match(ui,/if\(r540Fresh\)r540Stages.toList\(\) else null/);
});

test('R540 Termux glue never creates mode-000 placeholders inside candidate roots; host inventory remains strict',()=>{
 const launcher=readFileSync(new URL('../../android-app/app/src/main/java/com/appforge/studio/terminal/R540TermuxLaunchContract.kt',import.meta.url),'utf8');
 assert.match(launcher,/env\["PROOT_DONT_POLLUTE_ROOTFS"\]="1"/);
 assert.match(launcher,/internal fun prepareShmMountpoint\(root:File\)/);
 assert.match(launcher,/RecoveryPathAnchor.check\(shm\)/);
 assert.match(launcher,/Files.createDirectory\(shm.toPath\(\),attributes\)/);
 const i=read('IsolatedModuleInstallerV3.kt');
 assert.match(i,/requirePreparing\(\)\s*com.appforge.studio.terminal.R540TermuxLaunchContract.prepareShmMountpoint\(staged\)/);
 const b=read('RuntimeStorageBudget.kt');
 assert.doesNotMatch(b,/catch\s*\([^)]*AccessDeniedException/);
 const m=read('OfflineBuildPackManager.kt');
 assert.match(m,/RuntimeStorageBudget.measure\(rootfs\).logicalBytes/);
});

test('R540 every terminal clipboard report includes monotonic attempt duration and stage times',()=>{
 const s=readFileSync(new URL('../../android-app/app/src/main/java/com/appforge/studio/OfflineBuildPackScreen.kt',import.meta.url),'utf8');
 assert.match(s,/val report=r540Timing\?\.decorate\(rawReport\)/);
 assert.match(s,/R540OperationTiming\("PREPARATION",android.os.SystemClock::elapsedRealtime\)/);
 assert.match(s,/R540OperationTiming\(if\(integrationOnly\)"TARGETED_INTEGRATION" else if\(pythonOnly\)"TARGETED_PYTHON" else if\(expoOnly\)"TARGETED_EXPO" else if\(donorProbe\)"DONOR_PROBE" else if\(packedTrial\)"R604_PACKED_TRIAL" else if\(historicalRequalification\)"R567_REQUALIFICATION" else "OFFLINE_MATRIX",android.os.SystemClock::elapsedRealtime\)/);
 assert.match(s,/fun advance\(next:String\)\{timing\.step\(next\);stage=next;r540Result\.value="Aday hazırlığı • "\+next\}/);
 assert.match(s,/onStep=\{advance\(it\)\}/);
 for(const [start,end] of [
  ['fun startR540Prefetch(', 'fun startR540Offline('],
  ['fun startR540Offline(', 'fun startR549SelectionRehearsal('],
  ['fun startR553StorageOptimization(', 'fun startR549ObjectReview(']
 ]){
  const begin=s.indexOf(start),finish=s.indexOf(end,begin+1);
  assert.ok(begin>=0 && finish>begin,start);
  assert.match(s.slice(begin,finish),/\.trackResources\(android\.os\.SystemClock::uptimeMillis,android\.os\.Process::getElapsedCpuTime\)/);
 }
 const timing=read('R540OperationTiming.kt');
 assert.match(timing,/R540_ELAPSED_MS=/);
 assert.match(timing,/R540_ELAPSED_HMS=/);
 assert.match(timing,/R540_STAGE_ELAPSED_MS=/);
 assert.match(timing,/THIS_ATTEMPT/);
});

test('R540 guest has fixed procfs for JVM discovery, verifies actual Java before SDK license and disables only APT PTY',()=>{
 const launcher=readFileSync(new URL('../../android-app/app/src/main/java/com/appforge/studio/terminal/R540TermuxLaunchContract.kt',import.meta.url),'utf8');
 assert.match(launcher,/"-b","\/proc:\/proc"/);
 assert.doesNotMatch(launcher,/"-b","\/dev:\/dev"/);
 const script=readFileSync(new URL('../../android-app/app/src/main/assets/device-build/install-toolchain.sh',import.meta.url),'utf8');
 const gate=script.slice(script.indexOf('# R540: file existence'),script.lastIndexOf('\naccept_android_sdk_license'));
 assert.match(gate,/APPFORGE_R540_TERMUX_CANDIDATE/);
 assert.match(gate,/\/usr\/bin\/readlink \/proc\/self\/exe/);
 assert.match(gate,/lib\/libjli.so lib\/server\/libjvm.so/);
 assert.match(gate,/"\$JAVA_HOME\/bin\/java" -version/);
 assert.match(gate,/"\$JAVA_HOME\/bin\/javac" -version/);
 assert.match(gate,/APPFORGE_R540_JDK_RUNTIME_PROBE=PASS/);
 const apt=readFileSync(new URL('../../android-app/app/src/main/assets/device-build/apt-snapshot-lock.sh',import.meta.url),'utf8');
 assert.match(apt,/if \[ "\$\{APPFORGE_R540_TERMUX_CANDIDATE:-0\}" = 1 \];then\s+set -- "\$@" -o Dpkg::Use-Pty=0/);
 assert.match(apt,/--no-download --no-remove/);
});

test('R540 candidate Node atomic uses exact signed Expo records and pinned APT only',()=>{
 const cache=read('V9SelectiveR2ModuleCache.kt');
 assert.match(cache,/atomicRequired=r540NodeAtomic && architecture=="arm64"/);
 assert.match(cache,/atomicFound==atomicNames/);
 assert.match(read('R540SignedAptAdmission.kt'),/seedForDebug\(context,root,owner,r540NodeAtomic=true\)/);
 const path='../../android-app/app/src/main/assets/device-build/';
 const apt=readFileSync(new URL(path+'apt-snapshot-lock.sh',import.meta.url),'utf8');
 assert.match(apt,/as_node_supplement=1/);
 assert.match(apt,/fdeab74e7ad8572cf69c7024e8040c7ac851f6e667d35f0d429e7a0352840f73/);
 const node=readFileSync(new URL(path+'install-node-module.sh',import.meta.url),'utf8');
 assert.match(node,/libatomic1=14\.2\.0-4ubuntu2~24\.04\.1 gcc-14-base=14\.2\.0-4ubuntu2~24\.04\.1/);
 assert.match(node,/APPFORGE_R540_NODE_LIBATOMIC=PASS/);
 assert.match(node,/APPFORGE_R540_NODE_GCC_RUNTIME=PASS/);
 assert.match(apt,/APPFORGE_APT_CATALOG_REJECT:module=/);
 assert.match(read('R540MigrationStage.kt'),/internal val order=R548EngineSpec.installOrder/);
 assert.match(read('R548EngineSpec.kt'),/Spec\(OfflineModuleId.LINUX_RUNTIME,[^\n]*\n\s*Spec\(OfflineModuleId.NODE_WEB,[^\n]*\n\s*Spec\(OfflineModuleId.ANDROID_CORE,/);
});

test('External telemetry snapshots immutable timestamp keys and bounded nofollow reads',()=>{
 const s=read('ExternalTelemetryChannels.kt');
 assert.match(s,/data class Sample\(val file:File,val modifiedMs:Long\)/);
 assert.match(s,/attrs.lastModifiedTime\(\).toMillis\(\)/);
 assert.match(s,/sortedWith\(newest\).take\(128\).sortedWith\(oldest\)/);
 assert.doesNotMatch(s,/sortedBy(?:Descending)?\{it.lastModified\(\)\}/);
 assert.match(s,/Files.newInputStream\(file.toPath\(\),LinkOption.NOFOLLOW_LINKS\)/);
 assert.match(s,/ByteArray\(2049\)/);
});

test('R541 Python-only UI uses the existing offline service and dedicated evidence path',()=>{
 const s=readFileSync(new URL('../../android-app/app/src/main/java/com/appforge/studio/OfflineBuildPackScreen.kt',import.meta.url),'utf8');
 const e=read('R539DeviceEvidence.kt');
 const t=e.slice(e.indexOf('internal suspend fun runPythonOnly'),e.indexOf('internal suspend fun runIntegrationOnly'));
 assert.match(s,/pythonOnly=true/);
 assert.match(s,/else if\(pythonOnly\)R539DeviceEvidence.runPythonOnly/);
 assert.match(t,/selected=setOf\(target\),strictOffline=true/);
 assert.match(t,/val target=OfflineModuleId.PYTHON_ANDROID/);
 assert.match(t,/before==after/);
 assert.match(t,/R540_BUILD_MATRIX=NOT_RUN/);
 assert.match(t,/R540_ACTIVATION=NOT_AUTHORIZED/);
 assert.doesNotMatch(t,/recordEvidence\(|R540_BUILD_MATRIX=PASS|R541_INTEGRATION_BUILD=PASS/);
});

test('R545 Expo retry only preserves an explicitly selected interrupted owner and keeps real native acceptance',()=>{
 const m=read('R540MigrationStage.kt'),r=read('R545ExpoRetry.kt'),i=read('IsolatedModuleInstallerV3.kt'),p=read('R545ExpoCandidateInputs.kt');
 const ui=readFileSync(new URL('../../android-app/app/src/main/java/com/appforge/studio/OfflineBuildPackScreen.kt',import.meta.url),'utf8');
 const native=readFileSync(new URL('../../android-app/app/src/main/assets/device-build/r545-expo-native-candidate.sh',import.meta.url),'utf8');
 assert.match(m,/!retryInterruptedExpo \|\| \(resumeStageId!=null && freshStageSnapshot==null\)/);
 assert.match(m,/if\(resume!=null && IsolatedModuleInstallerV3\.ready\(app,id,migrationStage=candidate\)\)\{[\s\S]*?continue/);
 assert.match(m,/if\(retryInterruptedExpo && id==OfflineModuleId.EXPO_REACT_NATIVE\)/);
 assert.match(r,/RuntimeMutationLock.acquire/);
 assert.match(r,/stage.requireUnselected/);
 assert.match(r,/generation.preservationRecordState\(\)/);
 assert.match(r,/if\(recordState=="VERIFIED"\)/);
 assert.match(r,/R547_EXPO_VERIFIED_CURRENT_PROOF_NOT_READY/);
 assert.match(read('R540PathStableGeneration.kt'),/R547_EXPO_RECORD_IDENTITY_INVALID/);
 assert.match(r,/Files.move\(base.toPath\(\),dst.toPath\(\),StandardCopyOption.ATOMIC_MOVE\)/);
 assert.doesNotMatch(r,/deleteRecursively|REPLACE_EXISTING|\.delete\(/);
 assert.match(p,/R545_EXPO_RETRY_ALREADY_ATTESTED/);
 assert.match(ui,/retryInterruptedExpo=r540Selected!=null && r545RetryExpo/);
 assert.match(i,/if\(id==OfflineModuleId.EXPO_REACT_NATIVE && !\(migrationStage!=null && target in setOf\(OfflineModuleId.EXPO_REACT_NATIVE,OfflineModuleId.RUST_ANDROID_NDK\)\)\)/);
 assert.match(i,/R545ExpoCandidateInputs.recordNativeBuild\(staged\)/);
 assert.match(native,/--init-script \/workspace\/runtime\/r199-expo-build-tools.init.gradle/);
 assert.match(native,/R545_EXPO_BUILD_TOOLS_PREFLIGHT=PASS/);
 assert.match(native,/--offline/);
 assert.match(native,/:app:assembleRelease :app:bundleRelease/);
});

test('R546 candidate installation avoids redundant legacy fixtures but retains native and offline acceptance',()=>{
 const i=read('IsolatedModuleInstallerV3.kt'),m=read('OfflineBuildPackManager.kt'),r=read('R546DeviceResources.kt');
 assert.match(i,/val expo58AndroidDependency=migrationStage!=null && target==OfflineModuleId.EXPO_REACT_NATIVE && id==OfflineModuleId.ANDROID_CORE/);
 assert.match(i,/setupCommands.filterNot\{expo58AndroidDependency && it=="prepare-offline-pack.sh android"\}/);
 assert.match(i,/if\(id in setOf\(OfflineModuleId.ANDROID_CORE,OfflineModuleId.PYTHON_ANDROID\) && !expo58AndroidDependency\)/);
 assert.match(i,/module-functional-test.sh/);
 assert.match(i,/R545ExpoCandidateInputs.recordNativeBuild\(staged\)/);
 assert.match(i,/R545Ndk30Install.record\(staged,auth\)/);
 assert.match(m,/R546DeviceResources.prefix\(context\)/);
 assert.match(r,/currentThermalStatus/);
 assert.match(r,/getMemoryInfo/);
 assert.match(r,/R546ResourcePolicy.decide/);
});

test('R547 Expo recovery never converts preservation into execution authority',()=>{
 const g=read('R540PathStableGeneration.kt'),r=read('R545ExpoRetry.kt'),i=read('IsolatedModuleInstallerV3.kt'),m=read('R540MigrationStage.kt');
 assert.match(g,/require\(read\(\).contentEquals\(bytes\("PREPARING",""\)\)\)/);
 assert.match(g,/state=="PREPARING" && digest.isEmpty\(\)/);
 assert.match(g,/state=="VERIFIED" && SHA.matches\(digest\)/);
 assert.match(g,/obj.getString\("root"\)==root.absolutePath/);
 assert.match(r,/if\(IsolatedModuleInstallerV3.ready\(app,owner,migrationStage=stage\)\)return false/);
 assert.match(r,/require\(!currentProof\)/);
 assert.doesNotMatch(r,/verifiedDigest\(|recordNativeBuild\(|requirePreparing\(\)|deleteRecursively/);
 const nativeProof=i.indexOf('if(target==OfflineModuleId.EXPO_REACT_NATIVE)R545ExpoCandidateInputs.requireNativeBuild(root)');
 const fullInventory=i.indexOf('val verified=R540PathStableGeneration.open(home,target,architecture).verifiedInventory()');
 const archiveProof=i.indexOf('R549ArchiveProjection.verify(context,root)',fullInventory);
 const toolProof=i.indexOf('R549ToolProjection.verify(context,root,verified.entries)',fullInventory);
 assert.ok(nativeProof>=0 && fullInventory>nativeProof && archiveProof>fullInventory && toolProof>archiveProof);
 assert.match(m,/internal fun expoStageLabel/);
});

test('R547 ARM64 Hermes Gradle binding replaces generated placeholder and rejects ambiguity',()=>{
 const require=createRequire(import.meta.url);
 const {bindHermes}=require('../../android-app/app/src/main/assets/device-build/r545-expo-native-prebuild.cjs');
 const template='react {\n    hermesCommand = new File(["node", "--print", "require.resolve(\\\'hermes-compiler/package.json\\\')"].execute(null, rootDir).text.trim()).getParentFile().getAbsolutePath() + "/hermesc/%OS-BIN%/hermesc"\n    bundleCommand = "export:embed"\n}\n';
 const result=bindHermes(template);
 assert.match(result,/hermesCommand = new File\(rootDir, "\.\.\/node_modules\/hermes-compiler\/hermesc\/linux64-bin\/hermesc"\)\.canonicalPath/);
 assert.doesNotMatch(result,/%OS-BIN%/);
 assert.match(result,/bundleCommand = "export:embed"/);
 assert.match(bindHermes('react {\n    // hermesCommand = "example"\n}\n'),/hermesCommand = new File/);
 assert.throws(()=>bindHermes('react {\n    hermesCommand = "/unknown"\n}\n'));
 assert.throws(()=>bindHermes('react {\n    hermesCommand = "/%OS-BIN%/hermesc"\n    hermesCommand = "/%OS-BIN%/hermesc"\n}\n'));
 assert.throws(()=>bindHermes('android {\n}\n'));
 const src=readFileSync(new URL('../../android-app/app/src/main/assets/device-build/r545-expo-native-prebuild.cjs',import.meta.url),'utf8');
 assert.match(src,/assert\.equal\(sha\(bytes\),pin\.compilerSha256\)/);
 assert.match(src,/assert\.equal\(sha\(hbc\),pin\.referenceFixtureSha256\)/);
 assert.match(src,/assert\.equal\(hbc\.readUInt32LE\(8\),pin\.bytecodeVersion\)/);
 assert.ok(src.indexOf('verifyInstalledCompiler();')<src.indexOf('cp.execFileSync(process.execPath'));
});

test('R547 signed ICU closure is limited to the Expo guest and verified before npm',()=>{
 const readAsset=name=>readFileSync(new URL('../../android-app/app/src/main/assets/device-build/'+name,import.meta.url),'utf8');
 const smoke=readAsset('r545-expo-candidate-smoke.sh'),icu=readAsset('r547-hermes-icu.sh');
 const sha='48f93acf50dcf237a8d58ce366730a28438ce52d3f06d7a2a88b51261dd791f7';
 const rows=readAsset('apt-module-packages-v1.tsv').split('\n').map(l=>l.split('\t'));
 assert.ok(rows.some(r=>r[0]==='EXPO_REACT_NATIVE'&&r[1]==='arm64'&&r[2]==='libicu74'&&r[3]==='74.2-1ubuntu3.1'&&r[5]===sha&&r[6]==='10806898'));
 const release=JSON.parse(readFileSync(new URL('../../android-app/app/src/debug/assets/v9-r2/release-v1.json',import.meta.url),'utf8'));
 assert.ok(release.objects.some(o=>o.kind==='deb'&&o.sha256===sha&&o.size===10806898));
 assert.ok(icu.includes(sha));
 assert.match(icu,/sha256sum -c/);
 assert.match(icu,/for name in libicui18n libicuuc libicudata/);
 assert.match(icu,/if \[ "\$mode" = warm \]/);
 assert.match(icu,/OFFLINE_MISSING/);
 assert.match(icu,/COLLISION/);
 assert.doesNotMatch(icu,/\bapt-get\b|\bdpkg -i\b|\bcurl\b/);
 assert.ok(smoke.indexOf('/workspace/runtime/r547-hermes-icu.sh')<smoke.indexOf('npm ci'));
 assert.ok(smoke.indexOf('/workspace/runtime/r545-hermes-guest-smoke.sh')<smoke.indexOf('npm ci'));
});

test('R547 Expo native acceptance uses admitted JDK and Node, not a separate Python engine',()=>{
 const asset=n=>readFileSync(new URL('../../android-app/app/src/main/assets/device-build/'+n,import.meta.url),'utf8');
 const native=asset('r545-expo-native-candidate.sh'),smoke=asset('r545-expo-candidate-smoke.sh'),gate=asset('R547ExpoArchiveCheck.java');
 assert.doesNotMatch(native,/\bpython3\b/);
 assert.match(native,/R547ExpoArchiveCheck\.java audit "\$apk"/);
 assert.match(native,/R547ExpoArchiveCheck\.java audit "\$aab"/);
 assert.match(native,/COPYFILE_EXCL/);
 assert.ok(smoke.indexOf('R547ExpoArchiveCheck.java --preflight')<smoke.indexOf('npm ci'));
 for(const marker of ['CRC32','SHA-256','duplicate ZIP entry','PT_LOAD alignment/congruence','Hermes bytecode header/version mismatch','zipalign rejected APK'])assert.ok(gate.includes(marker));
});


test('R548 broad Maven Central release mirror is opt-in and CI-only',()=>{
 const s=readFileSync(new URL('../../android-app/settings.gradle.kts',import.meta.url),'utf8');
 const blocks=s.split('if (providers.gradleProperty("appforgeCIMavenGcsFull").orNull == "true") {').slice(1);
 assert.equal(blocks.length,2);
 for(const tail of blocks){
   const block=tail.slice(0,tail.indexOf('mavenCentral()'));
   assert.match(block,/System.getenv\("GITHUB_ACTIONS"\) == "true"/);
   assert.match(block,/System.getenv\("GITHUB_REPOSITORY"\) == "HACKMASTER-TR\/AppForge-Studio"/);
   assert.match(block,/providers.gradleProperty\("appforgeCIMavenGcs"\).orNull == "true"/);
   assert.match(block,/https:\/\/maven-central.storage-download.googleapis.com\/maven2\//);
   assert.match(block,/mavenContent \{ releasesOnly\(\) \}/);
 }
 const w=readFileSync(new URL('../../.github/workflows/r545-unified-physical-unsigned.yml',import.meta.url),'utf8');
 assert.match(w,/-PappforgeCIMavenGcs=true -PappforgeCIMavenGcsFull=true/);
 const regression=readFileSync(new URL('../../.github/workflows/r540-android-compile.yml',import.meta.url),'utf8');
 assert.match(regression,/-PappforgeCIMavenGcs=true -PappforgeCIMavenGcsFull=true/);
 assert.doesNotMatch(regression,/--dependency-verification[= ]off/);
 assert.match(w,/v9_pinned_kotlin_compiler.py/);
 assert.match(w,/v549_r23_kotlin_bom.py/);
 assert.doesNotMatch(w,/--dependency-verification[= ]off/);
});


test('R548 engine contract unifies candidate order and artifact paths without changing legacy dispatch',()=>{
 const s=read('R548EngineSpec.kt');
 assert.match(s,/OfflineModules.spec\(id\).dependencies/);
 assert.match(s,/visited.containsAll\(get\(id\).dependencies\)/);
 assert.match(read('R541ArtifactExport.kt'),/R548EngineSpec.exportPaths.associateWith/);
 assert.match(read('R548MatrixCheckpoint.kt'),/R548EngineSpec.all.associate/);
 assert.match(read('R88ProjectMatrix.kt'),/R548EngineSpec.get\(id\)/);
 const a=read('R540ArchivePrefetch.kt');
 assert.match(a,/R548ArchiveDemand.coalesce\(demands\)/);
 assert.match(a,/requirePinned\(source,pin.sha,pin.bytes,pin.maxBytes\)/);
 assert.match(a,/pin.sha !in delta/);
});

test('R549 tool projection keeps physical seal and original content proof before independent execution',()=>{
 const p=read('R549ToolProjection.kt'),m=read('R540MigrationStage.kt'),r=read('R87PersistentContent.kt');
 assert.match(p,/generation.requirePreparing\(\)/);
 assert.match(p,/treeDigest\(projection\(raw,plan\)\)==plan.original/);
 assert.match(p,/source\(cas,e,canceled,hasher\)/);
 assert.match(p,/R91PackedObject.materializeDisposable\(obj,dest,e.size,e.digest,session,canceled\)/);
 assert.match(p,/!Files.isSameFile\(obj.toPath\(\),dest.toPath\(\)\)/);
 assert.match(p,/store.acceptanceInventory\(canceled\)==before\+plan.entries/);
 assert.doesNotMatch(p,/Files.createLink\(|Files.createSymbolicLink\(/);
 assert.match(m,/generation.verifiedInventory\(canceled\)[\s\S]*?R549ArchiveProjection.verify\(context,generation.root,canceled\)[\s\S]*?R549ToolProjection.verify\(context,generation.root,verified.entries,canceled\)/);
 assert.match(r,/withDiagnosticClone\(scratch,canceled,candidateInventory=candidateInventory,timing=timing,scratchOwner=scratchOwner,fast=fast,packedCopy=packedCopy\)\{clone->[\s\S]*?R549ToolProjection.restoreDisposable\(app,clone,canceled\)[\s\S]*?R549ArchiveProjection.restoreDisposable\(app,clone,canceled\)[\s\S]*?action\(clone,workspace\)/);
});

test('R549 donor probe is separately timed, offline, and non-promotable',()=>{
 const s=readFileSync(new URL('../../android-app/app/src/main/java/com/appforge/studio/OfflineBuildPackScreen.kt',import.meta.url),'utf8');
 const e=read('R539DeviceEvidence.kt');
 const probe=e.slice(e.indexOf('internal suspend fun runDonorProbe('),e.indexOf('internal suspend fun runPythonOnly('));
 assert.match(s,/startR540Offline\(context,id,donorProbe=true\)/);
 assert.match(s,/require\(!donorProbe \|\| !retainArtifacts\)/);
 assert.match(probe,/networks\.allNetworks\.isEmpty\(\)/);
 assert.match(probe,/BuildModuleUsage\.mutationLease\(\)\.use/);
 assert.match(probe,/selected=targets,strictOffline=true/);
 assert.match(probe,/R549_DONOR_ORIGINALS_UNCHANGED=PASS/);
 assert.match(probe,/ROOT_REUSE=NOT_AUTHORIZED/);
 assert.doesNotMatch(probe,/recordEvidence\(|recordGenerationReferences\(|R548MatrixCheckpoint\.open|\.select\(/);
});

test('R549 offline crash diagnostics preserve prior attempt breadcrumbs and foreground clipboard delivery',()=>{
 const ui=readFileSync(new URL('../../android-app/app/src/main/java/com/appforge/studio/OfflineBuildPackScreen.kt',import.meta.url),'utf8');
 const journal=read('R549CrashJournal.kt');
 const offline=ui.slice(ui.indexOf('fun startR540Offline('),ui.indexOf('fun startR549SelectionRehearsal('));
 assert.ok(offline.indexOf('R549CrashJournal.begin(app,token,stageId,diagnosticMode)')>=0);
 assert.ok(offline.indexOf('R549CrashJournal.begin(app,token,stageId,diagnosticMode)')<offline.indexOf('R540OfflineService.start(app,token)'));
 assert.match(offline,/catch\(e:Error\)\{[\s\S]*?terminalBestEffort\(app,token,"FATAL",e\)[\s\S]*?throw e/);
 assert.match(journal,/getHistoricalProcessExitReasons\(app.packageName,0,16\)/);
 assert.match(journal,/editor.commit\(\)/);
 assert.match(ui,/queueCrashDiagnostic\(report,true\)/);
 assert.match(ui,/Son kapanış \/ çökme teşhisini kopyala/);
});

test('R551 fixed HTML matrix uses checked Android cache path, separate source and bounded failure frames',()=>{
 const evidence=read('R539DeviceEvidence.kt');
 assert.match(evidence,/File\(RecoveryPathAnchor.checkedAndroidPath\(app.cacheDir\), "r539-evidence-/);
 assert.match(evidence,/val source=File\(work,"source"\).apply\{check\(mkdir\(\)\)\}/);
 assert.match(evidence,/importedFolder = source.path/);
 assert.match(evidence,/phase="ARTIFACT_AUDIT"[\s\S]*?R548ArtifactAudit.inspect\(artifact,::checkOffline\)/);
 assert.match(evidence,/R551_FIXTURE_FAILURE OWNER=/);
 assert.match(evidence,/R551_FIXTURE_FRAME=/);
 assert.match(evidence,/R550Diagnostics.failure\(e,id\)/);
 assert.match(evidence,/R551_HTML_ASSET_BYTES/);
});


test('R553 normal Python targeted fixture keeps diagnostic and full modes distinct',()=>{
 const m=read('R88ProjectMatrix.kt'),e=read('R539DeviceEvidence.kt');
 assert.match(m,/require\(!normalPythonOnly \|\| \(strictOffline && migrationStage!=null && selected==setOf\(OfflineModuleId.PYTHON_ANDROID\)\)\)/);
 assert.match(m,/targets==listOf\(OfflineModuleId.PYTHON_ANDROID\) && !normalPythonOnly/);
 assert.match(m,/\(targets.size>1 \|\| normalPythonOnly\)/);
 const p=e.slice(e.indexOf('internal suspend fun runPythonOnly'),e.indexOf('internal suspend fun runExpoOnly'));
 assert.match(p,/normalPythonOnly=normalPython/);
 assert.match(p,/R553_PYTHON_FIXTURE=/);
 assert.match(p,/R541_TARGET_INPUT_CHANGED/);
 assert.doesNotMatch(p,/recordEvidence\(|recordGenerationReferences\(|\.select\(/);
});

test('R553 Expo quarantine blocks GC before root scan and never authorizes deletion',()=>{
 const g=read('R549CandidateObjectGc.kt');
 const checked=g.slice(g.indexOf('private fun <T> checked'));
 assert.ok(checked.indexOf('requireNoQuarantine(')<checked.indexOf('val refs=references('));
 const guard=g.slice(g.indexOf('internal fun requireNoQuarantine'),g.indexOf('internal fun plan('));
 assert.match(guard,/r545-expo-quarantine-/);
 assert.doesNotMatch(guard,/walkFileTree|Files.delete|readText|\.sha\(/);
 assert.match(g,/R549_GC_DELETION=BLOCKED/);
});


test('R553 scratch restoration hashes during materialization and keeps independent final inventory',()=>{
 const p=read('R549ToolProjection.kt'),r=read('R91PackedObject.kt');
 const restore=p.slice(p.indexOf('internal fun restore('),p.indexOf('fun restoreDisposable('));
 assert.match(restore,/val obj=encodedSource\(cas,e\)/);
 assert.doesNotMatch(restore,/source\(cas,e,canceled,hasher\)/);
 assert.match(restore,/R91PackedObject.materializeDisposable\(obj,dest,e.size,e.digest,session,canceled\)/);
 assert.match(restore,/store.acceptanceInventory\(canceled\)==before\+plan.entries/);
 const copy=r.slice(r.indexOf('internal fun materializeDisposable('),r.indexOf('fun compress('));
 assert.match(copy,/decode\(f,size,sha,out,canceled,session\)/);
 assert.match(copy,/Files.deleteIfExists\(dest.toPath\(\)\)/);
});

test('R553 high ratio compression is explicit and legacy policy stays unchanged',()=>{
 const r=read('R91PackedObject.kt'),o=read('R553StorageOptimization.kt');
 assert.match(r,/compressWithPolicy\(f,size,sha,1024L\*1024,false,canceled\)/);
 assert.match(r,/compressWithPolicy\(f,size,sha,128L\*1024,true,canceled\)/);
 assert.match(r,/Deflater.BEST_COMPRESSION/);
 // The throwing decoder preserves cancellation and exact SHA/size validation.
 assert.match(r,/decode\(tmp,size,sha,canceled=canceled\)/);
 assert.match(r,/decode\(f,size,sha,canceled=canceled\)/);
 assert.match(r,/R91_OBJECT_SHA/);
 const publish=r.indexOf('Files.move(tmp.toPath(),f.toPath()');
 assert.ok(r.lastIndexOf('decode(tmp,size,sha,canceled=canceled)')<publish);
 assert.ok(r.lastIndexOf('decode(f,size,sha,canceled=canceled)')<publish);
 assert.match(r,/compressWithPolicy\(f,size,sha,16L\*1024,true,canceled\)/);
 assert.match(o,/R91PackedObject.compressCandidate\(file,ref.size,ref.digest,check\)/);
});


test('R553 metadata-only rehearsal retains one full proof under a continuous family lease',()=>{
 const r=read('R549SelectionRehearsal.kt'),s=read('R540SelectionStore.kt');
 assert.equal((r.match(/stage\.reviewBuildEvidence\(app,check\)/g)||[]).length,1);
 assert.ok(r.indexOf('RuntimeMutationLock.acquire(family)')<r.indexOf('stage.reviewBuildEvidence(app,check)'));
 assert.ok(r.indexOf('stage.reviewBuildEvidence(app,check)')<r.indexOf('trial.selectRehearsal('));
 assert.ok(r.indexOf('trial.selectRehearsal(')<r.indexOf('onStep("VERIFY_TRIAL_METADATA")'));
 assert.ok(r.indexOf('onStep("VERIFY_TRIAL_METADATA")')<r.lastIndexOf('trial.rollbackRehearsal('));
 assert.match(r,/R525Digest.FileHasher\(\).sha\(report,check\)==proof/);
 assert.match(r,/R553_FULL_PROOF_SCANS=1/);
 assert.match(r,/R553_POST_SWITCH_CHECK=METADATA_ONLY/);
 assert.match(r,/R553_ROOT_RESCAN=NOT_RUN/);
 assert.match(r,/PRODUCTION_ACTIVATION=NO/);
 assert.match(s,/internal fun selectRehearsal[\s\S]*?check\(rehearsal\)/);
 assert.match(s,/internal fun rollbackRehearsal[\s\S]*?check\(rehearsal\)/);
 assert.match(s,/lease\?\.borrow\(parent\)\?:RuntimeMutationLock.acquire\(parent\)/);
});


test('R553 scratch materialization keeps independent final byte proof without a third intermediate hash',()=>{
 const p=read('R549ToolProjection.kt');
 const r=p.slice(p.indexOf('internal fun restore('),p.indexOf('fun restoreDisposable('));
 assert.match(r,/R91PackedObject.materializeDisposable\(obj,dest,e.size,e.digest,session,canceled\)/);
 assert.match(r,/!Files.isSameFile\(obj.toPath\(\),dest.toPath\(\)\)/);
 assert.match(r,/Files.isRegularFile\(dest.toPath\(\),nf\) && dest.length\(\)==e.size/);
 assert.match(r,/Files.getPosixFilePermissions\(dest.toPath\(\),nf\)==mode\(e\)/);
 assert.doesNotMatch(r,/store.inspectRelative\(rel\)/);
 assert.match(r,/store.acceptanceInventory\(canceled\)==before\+plan.entries/);
});
