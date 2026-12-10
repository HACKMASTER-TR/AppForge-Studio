import importlib.util,pathlib,struct,tempfile,unittest,zipfile
ROOT=pathlib.Path(__file__).resolve().parents[2]
def load(name):
    spec=importlib.util.spec_from_file_location(name,ROOT/"scripts"/(name+".py"))
    m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m);return m
elf=load("r545-check-16k");cache=load("r545-gradle-closure")
def blob(align=16384,machine=183,offset=0,va=0,filesz=120):
    b=bytearray(120);b[:7]=b"\x7fELF\x02\x01\x01"
    struct.pack_into("<HHI",b,16,3,machine,1);struct.pack_into("<Q",b,32,64)
    struct.pack_into("<HHH",b,52,64,56,1)
    struct.pack_into("<IIQQQQQQ",b,64,1,5,offset,va,0,filesz,filesz,align)
    return b
class ElfTests(unittest.TestCase):
    def test_good(self):self.assertEqual(elf.check_elf(blob(),183)[0]["alignment"],16384)
    def test_reject(self):
        for b in (blob(4096),blob(24576),blob(machine=62),blob(offset=1,filesz=1),blob(filesz=121),blob()[:63]):
            with self.subTest(b=b[:8]),self.assertRaises(ValueError):elf.check_elf(b,183)
    def test_archive(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d)/"test.aab"
            with zipfile.ZipFile(p,"w") as z:
                z.writestr("base/lib/arm64-v8a/libgood.so",blob())
                z.writestr("feature/lib/arm64-v8a/libbad.so",blob(4096))
            r=elf.audit(p);self.assertEqual(len(r["libraries"]),1);self.assertEqual(len(r["errors"]),1)
class CacheTests(unittest.TestCase):
    def seed(self,p):
        for n,b in (("caches/modules-2/files-2.1/a/b.jar",b"jar"),("caches/modules-2/metadata.bin",b"meta"),("wrapper/dists/gradle/bin/gradle",b"runner"),("caches/modules-2/a.lock",b"lock"),("daemon/secret",b"not included")):
            f=p/n;f.parent.mkdir(parents=True,exist_ok=True);f.write_bytes(b)
    def test_transfer(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d);s=p/"src";self.seed(s);t=p/"dst"
            r=cache.transfer(s,t);self.assertEqual(r["files"],3)
            self.assertFalse((t/"daemon").exists());self.assertFalse((t/"caches/modules-2/a.lock").exists())
            self.assertEqual(cache.inventory(s),cache.inventory(t))
            with self.assertRaises(ValueError):cache.transfer(s,t)
    def test_symlink(self):
        with tempfile.TemporaryDirectory() as d:
            p=pathlib.Path(d);s=p/"src";self.seed(s)
            (s/"caches/modules-2/link").symlink_to(s/"daemon/secret")
            with self.assertRaises(ValueError):cache.transfer(s,p/"dst")
if __name__=="__main__":unittest.main()
