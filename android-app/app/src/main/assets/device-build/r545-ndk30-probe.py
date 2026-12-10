#!/usr/bin/env python3
import pathlib,runpy,sys
if len(sys.argv)!=2:raise SystemExit("usage: r545-ndk30-probe.py PRIVATE_PREFIX")
m=runpy.run_path(str(pathlib.Path(__file__).with_name("rust-android.py")))
m["probe_r543_candidate"](pathlib.Path(sys.argv[1]))
