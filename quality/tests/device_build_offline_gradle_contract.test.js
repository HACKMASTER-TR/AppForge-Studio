import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const repoRoot = path.resolve(
  path.dirname(fileURLToPath(import.meta.url)),
  "../.."
);

const engine = fs.readFileSync(
  path.join(repoRoot, "android-app/app/src/main/java/com/appforge/studio/build/DeviceBuildEngine.kt"),
  "utf8"
);

const installer = fs.readFileSync(
  path.join(repoRoot, "android-app/app/src/main/assets/device-build/install-toolchain.sh"),
  "utf8"
);

test("builds require a preinstalled Gradle distribution", () => {
  assert.match(engine, /if\(preparationPermit!=null && preparationRoot!=null\) draft\s+else draft.copy\(allowDependencyDownloads=false\)/);
  assert.match(engine, /draft\.allowDependencyDownloads && runCatching/);
  assert.match(engine, /state\.offline = !preparationNetwork/);
  assert.match(engine, /val gradleExecutable = "\/opt\/appforge-device\/gradle-\$gradleVersion\/bin\/gradle"/);
  assert.match(engine, /test -x .*APPFORGE_OFFLINE_GRADLE_MISSING/);
  assert.doesNotMatch(engine, /\/opt\/appforge-device\/ensure-gradle/);
});

test("offline Gradle does not download missing versions", () => {
  assert.match(
    installer,
    /APPFORGE_OFFLINE_GRADLE_MISSING/
  );

  assert.match(
    installer,
    /valid_cache=1/
  );

  assert.match(
    installer,
    /sha256sum -c -/
  );

  assert.ok(
    installer.indexOf('cat > "$ROOT/ensure-gradle"')
    <
    installer.indexOf('if [ -f "$READY" ]')
  );
});
