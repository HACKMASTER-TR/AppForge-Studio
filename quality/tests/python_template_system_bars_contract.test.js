import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";

const source =
  fs.readFileSync(
    new URL(
      "../../android-app/app/src/main/assets/device-build/python-template/app/src/main/java/com/appforge/pythonruntime/MainActivity.kt",
      import.meta.url
    ),
    "utf8"
  );

test(
  "Python template applies status and navigation bar insets",
  () => {
    assert.match(
      source,
      /setOnApplyWindowInsetsListener/
    );

    assert.match(
      source,
      /WindowInsets\.Type\.systemBars\(\)/
    );

    assert.match(
      source,
      /systemWindowInsetTop/
    );

    assert.match(
      source,
      /systemWindowInsetBottom/
    );

    assert.match(
      source,
      /view\.setPadding\(\s*left,\s*top,\s*right,\s*bottom\s*\)/
    );

    assert.match(
      source,
      /requestApplyInsets\(\)/
    );
  }
);

test(
  "Python safe-area fix stays platform-only",
  () => {
    assert.doesNotMatch(
      source,
      /androidx\.core/
    );

    assert.match(
      source,
      /setContentView\(\s*root\s*\)/
    );
  }
);


const normalProbe = fs.readFileSync(
  new URL("../../android-app/app/src/main/assets/device-build/r548-python-normal/MainActivity.kt", import.meta.url),
  "utf8"
);

for (const [name, text] of [["production Python template", source], ["normal Python acceptance fixture", normalProbe]]) {
  test(name + " waits for attached content before accessing the insets controller", () => {
    assert.doesNotMatch(text, /\bwindow\s*\.\s*(?:insetsController|getInsetsController\s*\()/);
    const content = text.search(/setContentView\(\s*root\s*\)/);
    const post = text.search(/root\.post\s*\{/);
    const guard = text.indexOf("root.isAttachedToWindow");
    const controller = text.indexOf("root.windowInsetsController?.show(WindowInsets.Type.systemBars())");
    assert.ok(content >= 0 && content < post && post < guard && guard < controller);
    assert.match(text.slice(post), /root\.requestApplyInsets\(\)/);
    assert.match(text, /setOnApplyWindowInsetsListener/);
  });
}
