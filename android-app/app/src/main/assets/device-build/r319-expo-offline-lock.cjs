// Only reconstruct a lock in the disposable build workspace when the app-shipped
// integrity-pinned fixture is compatible with every authored dependency.
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const semver = require('/opt/appforge-device/node-26.14.0/lib/node_modules/npm/node_modules/semver');
const [manifestPath, fixturePath, outputPath] = process.argv.slice(2);
function reject(reason) { throw Error('APPFORGE_EXPO_OFFLINE_LOCK_REQUIRED: '+reason); }
try {
  const manifest = JSON.parse(fs.readFileSync(manifestPath,'utf8'));
  const lock = JSON.parse(fs.readFileSync(fixturePath,'utf8'));
  if (lock.lockfileVersion !== 3 || !lock.packages || !lock.packages['']) reject('fixture format');
  const root = lock.packages[''];
  for (const field of ['overrides','workspaces','bundleDependencies','bundledDependencies','peerDependenciesMeta']) {
    if (manifest[field] != null) reject(field);
  }
  for (const field of ['dependencies','devDependencies','optionalDependencies','peerDependencies']) {
    const wanted = manifest[field] || {};
    const pinned = root[field] || {};
    if (JSON.stringify(Object.keys(wanted).sort()) !== JSON.stringify(Object.keys(pinned).sort())) reject(field+' set');
    for (const [name, range] of Object.entries(wanted)) {
      const version = lock.packages['node_modules/'+name]?.version;
      if (typeof range !== 'string' || !semver.validRange(range) || !version || !semver.satisfies(version,range)) reject(name+' range');
    }
    if (manifest[field] != null) root[field] = wanted;
  }
  for (const [name, entry] of Object.entries(lock.packages)) {
    if (!name) continue;
    if (!/^https:\/\/registry\.npmjs\.org\/[A-Za-z0-9@._%+/-]+\.tgz$/.test(entry.resolved||'') ||
        !/^sha512-[A-Za-z0-9+/]{86}==$/.test(entry.integrity||'')) reject(name+' integrity');
  }
  root.name = lock.name = manifest.name || root.name;
  root.version = lock.version = manifest.version || root.version;
  fs.writeFileSync(outputPath,JSON.stringify(lock,null,2)+'\n',{flag:'wx'});
  console.log('R319_EXPO_OFFLINE_LOCK=COMPATIBLE_FIXTURE; ORIGINAL_PROJECT_UNCHANGED=YES');
} catch (e) {
  console.error(String(e.message||e));
  process.exitCode=1;
}
