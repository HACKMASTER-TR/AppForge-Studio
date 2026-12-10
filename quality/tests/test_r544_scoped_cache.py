import pathlib,runpy,tempfile,unittest
M=runpy.run_path(str(pathlib.Path(__file__).resolve().parents[2]/"scripts/r544-scoped-cache.py"))
class CacheTest(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory();self.addCleanup(self.tmp.cleanup)
        self.root=pathlib.Path(self.tmp.name).resolve();self.src=self.root/"src";self.src.mkdir()
        (self.src/"a").mkdir();(self.src/"a/file").write_text("data");(self.src/"a/file").chmod(0o755)
        self.slot=self.root/"slot";self.dest=self.root/"dest";self.scope="a"*64
    def test_roundtrip_and_exact_mtime(self):
        M["publish"](self.src,self.slot,self.scope)
        M["restore"](self.slot,self.dest,self.scope)
        self.assertEqual(M["inventory"](self.src),M["inventory"](self.dest))
        (self.dest/"a/file").write_text("changed")
        self.assertEqual("data",(self.slot/"data/a/file").read_text())
    def test_wrong_scope_and_corruption(self):
        M["publish"](self.src,self.slot,self.scope)
        with self.assertRaises(ValueError):M["restore"](self.slot,self.dest,"b"*64)
        (self.slot/"data/a/file").write_text("evil")
        with self.assertRaises(ValueError):M["restore"](self.slot,self.dest,self.scope)
        self.assertFalse(self.dest.exists())
    def test_symlink_and_existing_slot(self):
        (self.src/"link").symlink_to(self.src/"a/file")
        with self.assertRaises(ValueError):M["publish"](self.src,self.slot,self.scope)
        self.assertFalse(self.slot.exists());(self.src/"link").unlink()
        M["publish"](self.src,self.slot,self.scope)
        with self.assertRaises(ValueError):M["publish"](self.src,self.slot,self.scope)
        self.assertEqual("data",(self.slot/"data/a/file").read_text())
    def test_overlapping_paths(self):
        with self.assertRaises(ValueError):M["publish"](self.src,self.src/"slot",self.scope)
if __name__=="__main__":unittest.main()
