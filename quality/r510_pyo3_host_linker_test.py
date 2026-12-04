import importlib.util,pathlib,tempfile,unittest,subprocess
from unittest import mock
BASE=pathlib.Path(__file__).resolve().parents[1]/'android-app/app/src/main/assets/device-build'
spec=importlib.util.spec_from_file_location('builder',BASE/'rust-project.py')
builder=importlib.util.module_from_spec(spec);spec.loader.exec_module(builder)
class HostLink(unittest.TestCase):
    def test_routing(self):
        with tempfile.TemporaryDirectory() as name:
            root=pathlib.Path(name).resolve();prefix=root/'rust';(prefix/'bin').mkdir(parents=True)
            cc=prefix/'bin/rustc';cc.write_text('#!/bin/sh\nprintf "%s\\n" "$@"\n');cc.chmod(0o700)
            work=root/'work';work.mkdir();linker=work/'host-cc'
            wrapper=builder.native_compiler_launcher(prefix,work,linker)
            for flags,is_host in [([],True),(['--target','aarch64-unknown-linux-gnu'],True),(['--target=aarch64-unknown-linux-gnu'],True),(['--target','aarch64-linux-android'],False),(['--target=x86_64-pc-windows-gnu'],False)]:
                self.assertEqual(subprocess.check_output([str(wrapper)]+flags,text=True).splitlines(),
                    ['--sysroot',str(prefix)]+(['-C','linker='+str(linker)] if is_host else [])+flags)
    def test_missing_archive_fails_before_extract(self):
        with tempfile.TemporaryDirectory() as name:
            root=pathlib.Path(name)
            with mock.patch.object(builder,'HOST_DEV_ARCHIVE',root/'missing'),mock.patch.object(builder.subprocess,'run') as run:
                with self.assertRaisesRegex(ValueError,'R510_HOST_DEV_ARCHIVE_MISSING'):
                    builder.prepare_host_linker(root)
                run.assert_not_called()
    def test_proc_macro_failure_stops_probe(self):
        with tempfile.TemporaryDirectory() as name:
            root=pathlib.Path(name)
            with mock.patch.object(builder.subprocess,'run',side_effect=[subprocess.CompletedProcess([],0,'',''),subprocess.CompletedProcess([],1,'','link error')]) as run:
                with self.assertRaisesRegex(ValueError,'R510_HOST_LINK_PROBE_FAILED'):
                    builder.verify_host_linker(root/'rustc',root,{})
                self.assertEqual(2,run.call_count)
if __name__=='__main__':unittest.main()
