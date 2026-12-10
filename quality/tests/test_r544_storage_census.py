import importlib.util,pathlib,tempfile,unittest,os
P=pathlib.Path(__file__).resolve().parents[2]/"scripts/r544-storage-census.py"
spec=importlib.util.spec_from_file_location("census",P);m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)
class StorageTests(unittest.TestCase):
    def test_hardlink_and_symlink(self):
        with tempfile.TemporaryDirectory() as tmp:
            a=pathlib.Path(tmp)/"a";b=pathlib.Path(tmp)/"b";a.mkdir();b.mkdir()
            p=a/"data";p.write_bytes(b"x"*8192);os.link(p,b/"hardlink");(b/"symlink").symlink_to(a)
            r=m.census([("a",a),("b",b)])
            self.assertTrue(r["complete"]);self.assertEqual(r["uniqueAllocatedBytes"],p.stat().st_blocks*512)
            self.assertEqual(r["roots"][1]["symlinks"],1);self.assertEqual(r["roots"][1]["logicalBytes"],8192)
    def test_symlink_root_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            a=pathlib.Path(tmp)/"a";a.mkdir();b=pathlib.Path(tmp)/"b";b.symlink_to(a)
            with self.assertRaises(ValueError):m.census([("bad",b)])

    def test_duplicate_or_nested_roots_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            a=pathlib.Path(tmp).resolve();b=a/"child";b.mkdir()
            for roots in [[("a",a),("b",a)],[("a",a),("b",b)],[("b",b),("a",a)],[("same",a),("same",b)]]:
                with self.assertRaises(ValueError):m.census(roots)
    def test_indirect_symlink_root_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            base=pathlib.Path(tmp).resolve();a=base/"a";a.mkdir();(a/"child").mkdir();link=base/"link";link.symlink_to(a)
            with self.assertRaises(ValueError):m.census([("bad",link/"child")])
