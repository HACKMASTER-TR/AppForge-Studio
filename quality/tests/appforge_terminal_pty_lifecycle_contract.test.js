import test from "node:test";
import assert from "node:assert/strict";
import {readFile} from "node:fs/promises";
const read=name=>readFile(new URL("../../android-app/app/src/main/java/com/appforge/studio/terminal/"+name,import.meta.url),"utf8");
for(const name of ["InteractiveLinuxPtySession.kt","LocalPtyTerminalPanel.kt"]){
 test(name+" uses generation-bound waiter and startup cancellation gate",async()=>{
   const source=await read(name);
   assert.match(source,/startupGate.begin\(\)/);
   assert.match(source,/startupGate.requireHandoff\(\)/);
   assert.match(source,/scope.launch\(start=kotlinx.coroutines.CoroutineStart.ATOMIC\)/);
   assert.match(source,/if\(process!==spawned\)false[\s\S]*?running.getAndSet\(false\)[\s\S]*?closeDescriptors\(\)/);
   assert.match(source,/if \(shouldNotifyExit\) \{\s*onExit\(exitCode\)/);
   assert.match(source,/startupGate.close\(\)[\s\S]*?running.getAndSet\(false\)[\s\S]*?terminate\(\)/);
   assert.match(source,/if\(!handedOff\)\{[\s\S]*?abortStartup\(it,adopted\)/);
   assert.doesNotMatch(source,/waiterJob\?\.cancel\(\)/);
   assert.match(source,/startupGate.finish\(\)/);
 });
}
