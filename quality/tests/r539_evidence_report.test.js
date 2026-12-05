import assert from 'node:assert/strict';
import {spawnSync} from 'node:child_process';
import {mkdtempSync, rmSync, existsSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {fileURLToPath} from 'node:url';
import test from 'node:test';

const importer = fileURLToPath(new URL('../../scripts/termux/r539-import-report.py', import.meta.url));
const digest = 'a'.repeat(64);
const envelope = rows => ['APPFORGE_R539_OFFLINE_EVIDENCE_V1', ...rows, 'APPFORGE_R539_OFFLINE_EVIDENCE_END'].join('\n');
function invoke(input, check) {
  const directory = mkdtempSync(join(tmpdir(), 'r539-import-'));
  const output = join(directory, 'report.txt');
  try {
    check(spawnSync('python3', [importer, output], {input, encoding: 'utf8'}), output);
  } finally {
    rmSync(directory, {recursive: true, force: true});
  }
}

test('unrelated clipboard content is not archived', () => {
  invoke('private unrelated clipboard content', (result, output) => {
    assert.equal(result.status, 2, result.stderr);
    assert.equal(existsSync(output), false);
  });
});

test('empty artifacts, duplicate evidence and APK-only Android runs stay incomplete', () => {
  invoke(envelope([
    'FAST_HTML PROJECT=PASS EXIT_CODE=0',
    `NODE_WEB PROJECT=PASS PACKED_ORIGINAL=PASS ARTIFACT=r88-output.html BYTES=42 SHA256=${digest}`,
    `NODE_WEB PROJECT=PASS PACKED_ORIGINAL=PASS ARTIFACT=r88-output.html BYTES=42 SHA256=${digest}`,
    `ANDROID_CORE PROJECT=PASS PACKED_ORIGINAL=PASS ARTIFACT=r88-output.apk BYTES=42 SHA256=${digest}`,
    'R99_FIXTURE_ELAPSED_MS=FAST_HTML 1',
    'R99_FIXTURE_ELAPSED_MS=NODE_WEB 1',
    'R99_FIXTURE_ELAPSED_MS=ANDROID_CORE 1'
  ]), result => {
    assert.equal(result.status, 1, result.stderr);
    for (const module of ['FAST_HTML', 'NODE_WEB', 'ANDROID_CORE']) {
      assert.match(result.stdout, new RegExp(`^${module}\\tINCOMPLETE\\t`, 'm'));
    }
    assert.doesNotMatch(result.stdout, /APP_REPORTED_BUILD_OK/);
  });
});

test('validated row is attributed to AppForge and never implies physical execution', () => {
  invoke(envelope([
    `ANDROID_CORE PROJECT=PASS PACKED_ORIGINAL=PASS ARTIFACT=r88-output.apk BYTES=42 SHA256=${digest} AAB_BYTES=64 AAB_SHA256=${digest}`,
    'R99_FIXTURE_ELAPSED_MS=ANDROID_CORE 100'
  ]), result => {
    assert.equal(result.status, 1, result.stderr);
    assert.match(result.stdout, /^ANDROID_CORE\tAPP_REPORTED_BUILD_OK\tr88-output.apk\t42\t[a-f0-9]{64}\t100\t64\t[a-f0-9]{64}$/m);
    assert.match(result.stdout, /PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN/);
  });
});

test('new sealed-active evidence remains compatible with the collector', () => {
  invoke(envelope([
    `ANDROID_CORE PROJECT=PASS ORIGINAL_SEAL=PASS ARTIFACT=r88-output.apk BYTES=42 SHA256=${digest} AAB_BYTES=64 AAB_SHA256=${digest}`,
    `NODE_WEB PROJECT=PASS ORIGINAL_SEAL=PASS ARTIFACT=r88-output.html BYTES=42 SHA256=${digest}`,
    'R99_FIXTURE_ELAPSED_MS=ANDROID_CORE 100',
    'R99_FIXTURE_ELAPSED_MS=NODE_WEB 10'
  ]), result => {
    assert.equal(result.status, 1, result.stderr);
    assert.match(result.stdout, /^ANDROID_CORE\tAPP_REPORTED_BUILD_OK\t/m);
    assert.match(result.stdout, /^NODE_WEB\tAPP_REPORTED_BUILD_OK\t/m);
    assert.match(result.stdout, /PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN/);
  });
});
