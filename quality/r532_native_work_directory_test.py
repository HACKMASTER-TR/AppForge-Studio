#!/usr/bin/env python3
"""Test exact extracted helpers without running an Android or Windows compiler."""
import ast,contextlib,hashlib,os,pathlib,tempfile,unittest
from unittest.mock import patch
ROOT=pathlib.Path(__file__).resolve().parents[1]
SCRIPT=ROOT/'android-app/app/src/main/assets/device-build/rust-project.py'
tree=ast.parse(SCRIPT.read_text())
nodes=[n for n in tree.body if isinstance(n,ast.FunctionDef) and n.name in ('digest','native_work_directory')]
assert len(nodes)==2
scope=dict(hashlib=hashlib,contextlib=contextlib,os=os,pathlib=pathlib,tempfile=tempfile)
exec(compile(ast.Module(body=nodes,type_ignores=[]),str(SCRIPT),'exec'),scope)
digest=scope['digest'];work=scope['native_work_directory']
class NativeDirectoryTest(unittest.TestCase):
    def test_streaming_hash(self):
        with tempfile.TemporaryDirectory() as td:
            p=pathlib.Path(td)/'input'
            for n in (0,1,131071,131072,131073,1048576):
                b=(bytes(range(256))*(n//256))+bytes(range(n%256))
                p.write_bytes(b)
                self.assertEqual(digest(p),hashlib.sha256(b).hexdigest())
    def test_stable_collision_and_cleanup(self):
        with tempfile.TemporaryDirectory() as td,patch.dict(os.environ,{'APPFORGE_R532_STABLE_NATIVE_PATH':'1'}):
            root=pathlib.Path(td);prefix=root/'prefix';args=['cargo','--target','aarch64-linux-android']
            with work(args,root,prefix,False) as first:
                (first/'guard').write_text('preserve')
                with work(args,root,prefix,False) as second:self.assertNotEqual(first,second)
                self.assertEqual((first/'guard').read_text(),'preserve')
            self.assertFalse(first.exists())
            with work(args,root,prefix,False) as second:self.assertEqual(first,second)
            with work(args,root,prefix,True) as host:self.assertNotEqual(host,first)
            with work(['cargo','--target','x86_64-pc-windows-gnu'],root,prefix,False) as win:
                self.assertIn('r509',win.name)
            with self.assertRaises(RuntimeError):
                with work(args,root,prefix,False):raise RuntimeError('fixture')
            self.assertFalse(first.exists())
if __name__=='__main__':unittest.main()
