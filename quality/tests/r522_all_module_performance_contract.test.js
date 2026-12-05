import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';

const root = fileURLToPath(new URL('../../', import.meta.url));
const read = p => fs.readFileSync(path.join(root,p),'utf8');
const matrix = JSON.parse(read('quality/acceptance/r522-all-module-performance-plan.json'));
test('all ten offline modules have one explicit performance plan', () => {
  const ids=read('android-app/app/src/main/java/com/appforge/studio/build/OfflineModulePlan.kt').match(/enum class OfflineModuleId \{([^}]+)\}/)[1].split(',').map(x=>x.trim()).sort();
  assert.equal(ids.length,10);
  assert.deepEqual(matrix.modules.map(x=>x.id).sort(),ids);
  for(const m of matrix.modules) {
    assert.ok(m.firstTargetSeconds>=m.repeatTargetSeconds && m.repeatTargetSeconds>0);
    assert.equal(m.status,'RESEARCH_AND_BASELINE_ONLY');
    assert.ok(m.baselineMs===null || m.baselineMs>0);
    assert.ok(m.strategy.length>20);
  }
  assert.equal(matrix.modules.at(-1).id,'WINDOWS_NATIVE');
});
test('common device worker records end-to-end terminal measurement', () => {
  const source=read('android-app/app/src/main/java/com/appforge/studio/build/DeviceBuildEngine.kt');
  assert.ok(source.includes('val r522SubmittedNs = System.nanoTime()'));
  assert.ok(source.includes('R522_JOB_TOTAL_MS='));
  assert.ok(source.indexOf('state.finishWorker(workerFailure)')<source.indexOf('R522_JOB_TOTAL_MS='));
  assert.ok(source.indexOf('R522_JOB_TOTAL_MS=')<source.indexOf('state.executionFinished=true'));
});
