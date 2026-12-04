import importlib.util,pathlib,unittest
BASE=pathlib.Path(__file__).resolve().parents[1]/'android-app/app/src/main/assets/device-build'
spec=importlib.util.spec_from_file_location('builder',BASE/'rust-project.py')
builder=importlib.util.module_from_spec(spec);spec.loader.exec_module(builder)
class RustDiagnostics(unittest.TestCase):
    def test_error_before_long_environment(self):
        self.assertEqual(builder.r511_error_excerpt('ld.lld: error: cannot open Scrt1.o\nPATH='+'x'*9000),'ld.lld: error: cannot open Scrt1.o')
    def test_distinct_errors(self):
        self.assertEqual(builder.r511_error_excerpt('error: linker failed\nld.lld: error: unable to find library -lc\nerror: linker failed'),'error: linker failed | ld.lld: error: unable to find library -lc')
    def test_no_error_is_not_success(self):
        self.assertEqual(builder.r511_error_excerpt('PATH=x\nLC_ALL=C'),'No compiler diagnostic available')
if __name__=='__main__':unittest.main()
