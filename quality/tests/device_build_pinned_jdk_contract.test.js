import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const here =
  path.dirname(
    fileURLToPath(import.meta.url)
  );

const repo =
  path.resolve(
    here,
    "../.."
  );

const read = relative =>
  fs.readFileSync(
    path.join(repo, relative),
    "utf8"
  );

test(
  "device Android toolchain does not install OpenJDK through apt",
  () => {
    const source =
      read(
        "android-app/app/src/main/assets/device-build/install-toolchain.sh"
      );

    const installArea =
      source.slice(
        source.indexOf("apt-get update"),
        source.indexOf('case "$ENGINE" in')
      );

    assert.doesNotMatch(
      installArea,
      /openjdk-17-jdk-headless/
    );
  }
);

test(
  "device build uses checksum-pinned Temurin JDK 17",
  () => {
    const source =
      read(
        "android-app/app/src/main/assets/device-build/install-toolchain.sh"
      );

    assert.match(
      source,
      /OpenJDK17U-jdk_aarch64_linux_hotspot_17\.0\.21\.1_2\.tar\.gz/
    );

    assert.match(
      source,
      /1d808f4b558e9de63d8ba3ead21ffc8b9de204894eff3c19d52c1480aa17cc58/
    );

    assert.match(
      source,
      /OpenJDK17U-jdk_x64_linux_hotspot_17\.0\.21\.1_2\.tar\.gz/
    );

    assert.match(
      source,
      /0b0ac5eab6db6abaec68c9913bcddb31321e5da411c45073d520d9c125e6f7b4/
    );
  }
);

test(
  "broken OpenJDK cleanup preserves healthy installed packages",
  () => {
    const source =
      read(
        "android-app/app/src/main/assets/device-build/install-toolchain.sh"
      );

    assert.match(
      source,
      /case "\$status" in[\s\S]*""\|ii\*\)[\s\S]*;;/
    );

    assert.match(
      source,
      /--purge[\s\S]*--force-all/
    );
  }
);

test(
  "Gradle always receives pinned device JAVA_HOME",
  () => {
    const source =
      read(
        "android-app/app/src/main/java/com/appforge/studio/build/DeviceBuildEngine.kt"
      );

    assert.match(
      source,
      /JAVA_HOME=\/opt\/appforge-device\/jdk-17/
    );

    assert.match(
      source,
      /PATH=\/opt\/appforge-device\/jdk-17\/bin/
    );
  }
);

test(
  "new deterministic JDK invalidates old toolchain ready marker",
  () => {
    const source =
      read(
        "android-app/app/src/main/assets/device-build/install-toolchain.sh"
      );

    assert.match(
      source,
      /READY="\$ROOT\/\.ready-v5"/
    );

    assert.match(
      source,
      /\[ -x "\$JAVA_HOME\/bin\/javac" \]/
    );
  }
);
