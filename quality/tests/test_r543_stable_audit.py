import importlib.util
import pathlib
import unittest

path = pathlib.Path(__file__).resolve().parents[2] / "scripts/r543-stable-audit.py"
spec = importlib.util.spec_from_file_location("r543", path)
audit = importlib.util.module_from_spec(spec)
spec.loader.exec_module(audit)

class StableAuditTests(unittest.TestCase):
    def test_prerelease_semver(self):
        for version in ("1.0.0-beta.2", "1.0.0-alpha.6", "8.0.0-3", "1.2.3-rc.1"):
            self.assertEqual(audit.release_kind(version), "PRERELEASE")
        for version in ("1.2.3", "1.2.3+build.5"):
            self.assertEqual(audit.release_kind(version), "STABLE_SEMVER")
        self.assertEqual(audit.release_kind("1:2.43.0-1ubuntu7.3"), "UNCLASSIFIED")
    def test_source_pins(self):
        import base64
        self.assertTrue(audit.integrity_ok("sha512-" + base64.b64encode(bytes(64)).decode()))
        self.assertFalse(audit.integrity_ok("sha512-invalid"))
        self.assertTrue(audit.registry_url("https://registry.npmjs.org/x/-/x-1.0.0.tgz"))
        self.assertFalse(audit.registry_url("https://registry.npmjs.org.evil.test/x"))
        self.assertFalse(audit.registry_url("https://user@registry.npmjs.org/x"))
    def test_parent_declarations_and_numeric_prerelease(self):
        lock = {"lockfileVersion":3,"packages":{"":{"dependencies":{"a":"^1.0.0-beta.2"}},
                "node_modules/a":{"version":"1.0.0-beta.2","license":"MIT"}}}
        row = audit.npm_entries(lock)[0]
        self.assertEqual(row["kind"],"PRERELEASE")
        self.assertEqual(row["parentDeclarations"][0]["range"],"^1.0.0-beta.2")
        self.assertFalse(row["sourcePinValid"])
    def test_release_choices_exclude_accidental_deprecated_release(self):
        import base64
        dist = {"integrity":"sha512-"+base64.b64encode(bytes(64)).decode(),
                "tarball":"https://registry.npmjs.org/a/-/a.tgz"}
        obj = {"dist-tags":{"latest":"0.88.2"},"versions":{
            "0.88.2":{"dist":dist}, "0.89.0":{"dist":dist},
            "1.0.0-beta.1":{"dist":dist},
            "1000.0.0":{"dist":dist,"deprecated":"accidentally published"}}}
        self.assertEqual(audit.release_choices(obj), ("1000.0.0","0.88.2","PUBLISHER_TAG"))
        obj["dist-tags"]["latest"]="1.0.0-beta.1"
        self.assertEqual(audit.release_choices(obj), ("1000.0.0","0.89.0","NONDEPRECATED_ALTERNATIVE"))
        obj["versions"]={"1.0.0-beta.1":{"dist":dist}}
        self.assertEqual(audit.release_choices(obj), (None,None,"NO_ELIGIBLE_STABLE"))
    def test_release_choices_reject_unpinned_stable(self):
        obj={"dist-tags":{"latest":"2.0.0"},"versions":{"2.0.0":{"dist":{}}}}
        self.assertEqual(audit.release_choices(obj), ("2.0.0",None,"NO_ELIGIBLE_STABLE"))
    def test_real_repository_has_ten_modules_and_known_blockers(self):
        report = audit.audit("none")
        self.assertEqual(report["totals"]["modules"],10)
        self.assertEqual(report["scope"],"SOURCE_DECLARATIONS_ONLY")
        self.assertEqual(report["activation"],"NO")
        self.assertEqual(report["installedClosure"],"NOT_VERIFIED")
        self.assertGreater(report["totals"]["npmEntries"], 3000)
        self.assertEqual(report["sourceStableGate"],"BLOCKED")
        self.assertTrue(any(row.get("version")=="1.0.0-beta.2" for row in report["blockers"]))

if __name__ == "__main__":
    unittest.main()
