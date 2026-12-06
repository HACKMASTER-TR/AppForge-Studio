#!/usr/bin/env python3
"""Stage verified native inputs for ONE unsigned internal R540 APK.
Not a production distribution or license-compliance approval.
"""
import pathlib, shutil, subprocess, sys
root=pathlib.Path(__file__).resolve().parent.parent
out=pathlib.Path(sys.argv[1]).resolve()
assert not out.exists(), "Refuse overwriting an existing candidate input"
out.mkdir(parents=True)
verified=out/"verified"
subprocess.run([sys.executable,str(root/"quality/research/r540-termux-probe/prepare_native.py"),str(verified)],check=True)
shutil.copytree(verified/"termux-native",out/"jniLibs/arm64-v8a")
assets=out/"assets/r540"
assets.mkdir(parents=True)
shutil.copyfile(verified/"native-libs.tsv",assets/"termux-native-libs.tsv")
shutil.copyfile(verified/"termux-packages.json",assets/"termux-packages.json")
print("R540_UNIFIED_NATIVE_INPUT=PASS")
print("R540_SOURCE_LICENSE_CLOSURE=NOT_VERIFIED")
print("R540_PRODUCTION_ACTIVATION=NO")
