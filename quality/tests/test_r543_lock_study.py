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

    def test_exact_virtualized_lists_pin_requires_publisher_match(self):
        from unittest.mock import patch
        import json
        name="@react-native/virtualized-lists"
        rn={"name":"react-native","version":"0.81.5","dependencies":{name:"0.81.5"}}
        dep={"name":name,"version":"0.81.5","dist":{
            "integrity":"sha512-"+base64.b64encode(bytes(64)).decode(),
            "tarball":"https://registry.npmjs.org/@react-native/virtualized-lists/-/virtualized-lists-0.81.5.tgz"}}
        pair={"expo":"54.0.38","react":"19.1.0","react-native":"0.81.5"}
        with patch.object(study,"get",side_effect=[json.dumps(rn).encode(),json.dumps(dep).encode()]):
            direct,proof=study.matching_virtualized_lists(pair)
            self.assertEqual(direct[name],"0.81.5")
            self.assertEqual(proof["version"],"0.81.5")
        rn["dependencies"][name]="^0.81.5"
        with patch.object(study,"get",return_value=json.dumps(rn).encode()):
            with self.assertRaises(ValueError):
                study.matching_virtualized_lists(pair)

    def test_gensync_inventory_excludes_beta_deprecated_and_incompatible_major(self):
        from unittest.mock import patch
        import json
        def meta(v):
            return {"name":"gensync","version":v,"dist":{
                "integrity":"sha512-"+base64.b64encode(bytes(64)).decode(),
                "tarball":"https://registry.npmjs.org/gensync/-/gensync-"+v+".tgz"}}
        versions={v:meta(v) for v in ("1.0.0-beta.2","0.9.0","1.0.0","1.1.0","2.0.0")}
        versions["1.1.0"]["deprecated"]="withdrawn"
        payload={"name":"gensync","dist-tags":{"latest":"1.0.0-beta.2"},"versions":versions}
        with patch.object(study,"get",return_value=json.dumps(payload).encode()):
            result=study.gensync_stable_inventory()
            self.assertEqual(result["status"],"STABLE_CANDIDATES_FOUND")
            self.assertEqual([v["version"] for v in result["eligible"]],["1.0.0"])
        del versions["1.0.0"]
        with patch.object(study,"get",return_value=json.dumps(payload).encode()):
            self.assertEqual(study.gensync_stable_inventory()["status"],"NO_ELIGIBLE_STABLE_1X")

if __name__=="__main__":
    unittest.main()
