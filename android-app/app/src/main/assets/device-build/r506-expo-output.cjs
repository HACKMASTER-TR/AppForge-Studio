'use strict';
const fs = require('node:fs');
const path = require('node:path');

function exists(p) {
  try { fs.lstatSync(p); return true; }
  catch (e) { if (e.code === 'ENOENT') return false; throw e; }
}
function checkedDir(p) {
  if (!fs.lstatSync(p).isDirectory() || fs.realpathSync(p) !== p)
    throw new Error('R506 unexpected output directory');
  return p;
}
function inspect(dir) {
  checkedDir(dir);
  for (const name of fs.readdirSync(dir)) {
    const entry = path.join(dir, name);
    const st = fs.lstatSync(entry);
    if (st.isDirectory()) inspect(entry);
    else if (!st.isFile()) throw new Error('R506 nonregular output entry');
  }
}
function copyTree(src, dest) {
  checkedDir(src);
  fs.mkdirSync(dest);
  for (const name of fs.readdirSync(src)) {
    const from = path.join(src, name), to = path.join(dest, name);
    const st = fs.lstatSync(from);
    if (st.isDirectory()) copyTree(from, to);
    else if (st.isFile()) fs.copyFileSync(from, to, fs.constants.COPYFILE_EXCL);
    else throw new Error('R506 nonregular output entry');
  }
}
function exportOutputs(root, app) {
  checkedDir(root); checkedDir(app);
  const source = checkedDir(path.join(root, '_app/outputs'));
  const build = path.join(app, 'build');
  if (!exists(build)) fs.mkdirSync(build);
  checkedDir(build);
  const dest = path.join(build, 'outputs');
  if (exists(dest)) throw new Error('R506 output destination already exists');
  const trees = ['apk', 'bundle'].map(k => path.join(source, k)).filter(exists);
  if (!trees.length) throw new Error('R506 no native outputs');
  for (const tree of trees) inspect(tree);
  fs.mkdirSync(dest);
  try {
    for (const tree of trees) copyTree(tree, path.join(dest, path.basename(tree)));
  } catch (error) {
    fs.rmSync(dest, {recursive: true, force: true});
    throw error;
  }
}
if (require.main === module) {
  try {
    const [root, app] = process.argv.slice(2);
    if (process.argv.length !== 4 || !/^\/opt\/appforge-device\/expo-native-gradle-work\/[0-9]+$/.test(root) || app !== '/workspace/source/android/app')
      throw new Error('R506 invalid export paths');
    exportOutputs(root, app);
    console.log('R506_NODE_OUTPUT_EXPORT=PASS');
    console.log('R504_NATIVE_APP_OUTPUT_COPYBACK=PASS');
  } catch (error) {
    console.error('R506_NATIVE_APP_OUTPUT_COPYBACK=FAIL: ' + error.message);
    process.exitCode = 1;
  }
}
module.exports = {exportOutputs};
