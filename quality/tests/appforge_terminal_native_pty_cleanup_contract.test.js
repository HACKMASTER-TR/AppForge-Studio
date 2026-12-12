import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";

const nativePath =
  "../../android-app/app/src/main/cpp/appforge_pty.c";

const readNative = () =>
  readFile(
    new URL(nativePath, import.meta.url),
    "utf8"
  );

test(
  "native PTY spawn failures terminate and reap unreturned children",
  async () => {
    const source = await readNative();

    assert.match(
      source,
      /static void terminate_and_reap_child\(pid_t pid\)/
    );

    assert.match(
      source,
      /kill\(-pid,\s*SIGKILL\)/
    );

    assert.match(
      source,
      /kill\(pid,\s*SIGKILL\)/
    );

    assert.match(
      source,
      /waitpid\(pid,\s*&status,\s*0\)/
    );

    assert.match(
      source,
      /result == -1 && errno == EINTR/
    );

    assert.equal(
      (
        source.match(
          /terminate_and_reap_child\(pid\);/g
        ) || []
      ).length,
      3
    );
  }
);

test(
  "normal PTY terminate keeps graceful SIGHUP and SIGTERM behavior",
  async () => {
    const source = await readNative();

    const start = source.indexOf(
      "Java_com_appforge_studio_terminal_AppForgePtyBridge_nativeTerminate"
    );

    assert.notEqual(
      start,
      -1,
      "nativeTerminate bulunamadı"
    );

    const terminate = source.slice(start);
    assert.match(terminate,/pty_guard_terminate\(\(pid_t\)process_id, token\)/);
    const guard=await readFile(new URL("../../android-app/app/src/main/cpp/pty_child_guard.h",import.meta.url),"utf8");
    const graceful=guard.slice(guard.indexOf("static void pty_guard_terminate("),guard.indexOf("static int pty_guard_wait("));
    assert.match(graceful,/kill\(-pid, SIGHUP\)/);
    assert.match(graceful,/kill\(-pid, SIGTERM\)/);
    assert.match(graceful,/kill\(pid, SIGTERM\)/);
    assert.doesNotMatch(graceful,/SIGKILL/);
    assert.match(graceful,/pty_guard_find\(pid, token\)/);
    assert.match(guard,/WEXITED \| WNOWAIT/);
  }
);
