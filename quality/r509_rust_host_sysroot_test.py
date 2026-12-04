import importlib.util, pathlib, tempfile, unittest, subprocess, json
from unittest import mock
BASE=pathlib.Path(__file__).resolve().parents[1]/'android-app/app/src/main/assets/device-build'
spec=importlib.util.spec_from_file_location('r509_builder',BASE/'rust-project.py')
builder=importlib.util.module_from_spec(spec);spec.loader.exec_module(builder)

class HostSysroot(unittest.TestCase):
    def test_launcher_preserves_host_and_target_arguments(self):
        with tempfile.TemporaryDirectory() as name:
            root=pathlib.Path(name).resolve()
            prefix=root/'private prefix'; (prefix/'bin').mkdir(parents=True)
            compiler=prefix/'bin/rustc'
            compiler.write_text('#!/bin/sh\nprintf "%s\\n" "$@"\n');compiler.chmod(0o700)
            stage=root/'launcher';stage.mkdir()
            launcher=builder.native_compiler_launcher(prefix,stage)
            for flags in (['--crate-type','proc-macro'],['--target','aarch64-linux-android','-C','opt-level=2']):
                self.assertEqual(subprocess.check_output([str(launcher)]+flags,text=True).splitlines(),
                    ['--sysroot',str(prefix)]+flags)
    def test_host_probe_failure_blocks_cargo(self):
        with tempfile.TemporaryDirectory() as name:
            prefix=pathlib.Path(name).resolve();(prefix/'bin').mkdir()
            (prefix/'bin/rustc').write_text('fixture')
            with mock.patch.object(builder.subprocess,'run',return_value=subprocess.CompletedProcess([],1,'','missing std')) as run:
                with self.assertRaisesRegex(ValueError,'R509_HOST_STD_PROBE_FAILED'):
                    builder.native_cargo_run(['cargo','build'],prefix,{},prefix)
                self.assertEqual(1,run.call_count)
    def test_host_probe_and_cargo_use_same_launcher(self):
        with tempfile.TemporaryDirectory() as name:
            prefix=pathlib.Path(name).resolve();(prefix/'bin').mkdir()
            (prefix/'bin/rustc').write_text('fixture')
            invocations=[]
            def run(args,**kwargs):
                invocations.append((args,kwargs))
                if '--emit=metadata' in args:
                    pathlib.Path(args[args.index('-o')+1]).write_bytes(b'metadata')
                return subprocess.CompletedProcess(args,0,'','')
            with mock.patch.object(builder.subprocess,'run',side_effect=run):
                builder.native_cargo_run(['cargo','build'],prefix,{'CARGO_NET_OFFLINE':'true'},prefix)
            self.assertEqual(invocations[0][0][0],invocations[1][1]['env']['RUSTC'])
            self.assertEqual('true',invocations[1][1]['env']['CARGO_NET_OFFLINE'])
            self.assertFalse(pathlib.Path(invocations[0][0][0]).exists())
if __name__=='__main__':unittest.main()
