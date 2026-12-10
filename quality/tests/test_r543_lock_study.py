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

    def test_alternative_pin_rejects_deprecated_and_prerelease(self):
        from unittest.mock import patch
        import json
        meta={"name":"@electron/asar","version":"1.0.0","dist":{
            "integrity":"sha512-"+base64.b64encode(bytes(64)).decode(),
            "tarball":"https://registry.npmjs.org/@electron/asar/-/asar-1.0.0.tgz"}}
        with patch.object(study,"get",return_value=json.dumps(meta).encode()):
            self.assertEqual(study.stable_publisher_pin("@electron/asar")["version"],"1.0.0")
        meta["deprecated"]="withdrawn"
        with patch.object(study,"get",return_value=json.dumps(meta).encode()):
            with self.assertRaises(ValueError):
                study.stable_publisher_pin("@electron/asar")
        del meta["deprecated"]
        meta["version"]="2.0.0-rc.1"
        with patch.object(study,"get",return_value=json.dumps(meta).encode()):
            with self.assertRaises(ValueError):
                study.stable_publisher_pin("@electron/asar")

    def test_resolution_codes_are_bounded_and_do_not_include_raw_output(self):
        output="npm error code ERESOLVE\nnpm ERR! code EBADENGINE\nnpm error code ERESOLVE\nprivate text"
        self.assertEqual(study.resolution_codes(output),["EBADENGINE","ERESOLVE"])

    def test_prerelease_requesters_show_declared_ranges(self):
        lock={"packages":{"":{"dependencies":{"expo":"58.1.2"}},
              "node_modules/@babel/core":{"version":"7.29.17","dependencies":{"gensync":"^1.0.0-beta.2"}},
              "node_modules/other":{"version":"1.0.0","peerDependencies":{"gensync":"*"}}}}
        rows=study.prerelease_requesters(lock,[{"name":"gensync","version":"1.0.0-beta.2"}])
        self.assertEqual(len(rows),2)
        self.assertEqual(rows[0]["range"],"^1.0.0-beta.2")
        self.assertEqual(rows[1]["field"],"peerDependencies")
        self.assertEqual(study.prerelease_requesters(lock,[]),[])

if __name__=="__main__":
    unittest.main()
