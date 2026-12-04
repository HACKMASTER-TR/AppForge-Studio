#!/usr/bin/env python3
"""Export only Gradle artifact trees from the per-job native :app buildDir."""
import os
import pathlib
import re
import shutil
import stat
import sys

def checked_dir(path):
    if path.resolve(strict=True) != path or not path.is_dir():
        raise ValueError("R504 unexpected output directory")
    return path

def export(root, app):
    root = pathlib.Path(root)
    app = pathlib.Path(app)
    if not re.fullmatch(r"/opt/appforge-device/expo-native-gradle-work/[0-9]+", str(root)):
        raise ValueError("R504 invalid native root")
    if app != pathlib.Path("/workspace/source/android/app"):
        raise ValueError("R504 invalid app destination")
    checked_dir(root)
    checked_dir(app)
    source = checked_dir(root / "_app/outputs")
    build = app / "build"
    if build.is_symlink():
        raise ValueError("R504 linked build directory")
    build.mkdir(exist_ok=True)
    checked_dir(build)
    dest = build / "outputs"
    if os.path.lexists(dest):
        raise ValueError("R504 output destination already exists")
    candidates = []
    for kind in ("apk", "bundle"):
        tree = source / kind
        if not os.path.lexists(tree):
            continue
        checked_dir(tree)
        for path in tree.rglob("*"):
            if not (stat.S_ISREG(path.lstat().st_mode) or stat.S_ISDIR(path.lstat().st_mode)):
                raise ValueError("R504 nonregular output entry")
        candidates.append(tree)
    if not candidates:
        raise ValueError("R504 no native outputs")
    dest.mkdir()
    try:
        for tree in candidates:
            shutil.copytree(tree, dest / tree.name)
    except BaseException:
        shutil.rmtree(dest)
        raise
    print("R504_NATIVE_APP_OUTPUT_COPYBACK=PASS")

if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit(2)
    export(sys.argv[1], sys.argv[2])
