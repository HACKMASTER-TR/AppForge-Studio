import importlib.util
import pathlib
import unittest
import base64
path=pathlib.Path(__file__).resolve().parents[2]/"scripts/r543-lock-study.py"
spec=importlib.util.spec_from_file_location("study",path)
study=importlib.util.module_from_spec(spec)
spec.loader.exec_module(study)

class LockStudyTests(unittest.TestCase):
    def test_numeric_prerelease_and_license_gate(self):
        item={"version":"8.0.0-3","license":"MIT","resolved":"https://registry.npmjs.org/x/-/x.tgz",
              "integrity":"sha512-"+base64.b64encode(bytes(64)).decode()}
        lock={"lockfileVersion":3,"packages":{"":{},"node_modules/x":item}}
        self.assertFalse(study.summarize(lock)["sourceStable"])
        item["version"]="8.0.0"
        self.assertTrue(study.summarize(lock)["sourceStable"])
        del item["license"]
        self.assertFalse(study.summarize(lock)["sourceStable"])

if __name__=="__main__":
    unittest.main()
