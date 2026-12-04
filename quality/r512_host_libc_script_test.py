import importlib.util,pathlib,tempfile,unittest
BASE=pathlib.Path(__file__).resolve().parents[1]/'android-app/app/src/main/assets/device-build'
spec=importlib.util.spec_from_file_location('builder',BASE/'rust-project.py')
builder=importlib.util.module_from_spec(spec);spec.loader.exec_module(builder)
OLD='/usr/lib/aarch64-linux-gnu/libc_nonshared.a'
SCRIPT='/* GNU ld script */\nOUTPUT_FORMAT(elf64-littleaarch64)\nGROUP ( /lib/aarch64-linux-gnu/libc.so.6 '+OLD+' AS_NEEDED ( /lib/ld-linux-aarch64.so.1 ) )\n'
class LibcScript(unittest.TestCase):
    def fixture(self,root,source=SCRIPT):
        libs=pathlib.Path(root).resolve()/'linux-dev/usr/lib/aarch64-linux-gnu';libs.mkdir(parents=True)
        (libs/'libc.so').write_text(source);(libs/'libc_nonshared.a').write_bytes(b'!<arch>\n')
        return libs
    def test_relocation_preserves_other_references(self):
        with tempfile.TemporaryDirectory() as root:
            libs=self.fixture(root)
            builder.r512_relocate_libc_script(libs)
            self.assertEqual((libs/'libc.so').read_text(),SCRIPT.replace(OLD,str(libs/'libc_nonshared.a')))
    def test_unknown_or_duplicate_script_rejected(self):
        for source in (SCRIPT.replace(OLD,OLD+'.other'),SCRIPT.replace(OLD,OLD+' '+OLD),SCRIPT.replace('GROUP','INPUT')):
            with tempfile.TemporaryDirectory() as root:
                libs=self.fixture(root,source)
                with self.assertRaisesRegex(ValueError,'SCRIPT_UNEXPECTED'):builder.r512_relocate_libc_script(libs)
                self.assertEqual((libs/'libc.so').read_text(),source)
    def test_missing_or_linked_archive_rejected(self):
        with tempfile.TemporaryDirectory() as root:
            libs=self.fixture(root);archive=libs/'libc_nonshared.a';archive.unlink()
            with self.assertRaisesRegex(ValueError,'MISSING_OR_UNSAFE'):builder.r512_relocate_libc_script(libs)
            archive.symlink_to(libs/'libc.so')
            with self.assertRaisesRegex(ValueError,'MISSING_OR_UNSAFE'):builder.r512_relocate_libc_script(libs)
    def test_invalid_archive_rejected(self):
        with tempfile.TemporaryDirectory() as root:
            libs=self.fixture(root);(libs/'libc_nonshared.a').write_bytes(b'bad data')
            with self.assertRaisesRegex(ValueError,'ARCHIVE_FORMAT'):builder.r512_relocate_libc_script(libs)
if __name__=='__main__':unittest.main()
