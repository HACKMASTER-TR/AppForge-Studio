#!/usr/bin/env python3
import hashlib
import importlib.util
import pathlib
import tempfile
import unittest
import warnings
import zipfile

spec = importlib.util.spec_from_file_location("verify", pathlib.Path(__file__).parents[1] / "tools/r548_verify_physical_export.py")
v = importlib.util.module_from_spec(spec)
spec.loader.exec_module(v)
STAGE = "stage-00000000-0000-0000-0000-000000000001"


def sha(b):
    return hashlib.sha256(b).hexdigest()


def fixture(studio):
    payload = {name: name.encode() for name in v.ARTIFACTS}
    inputs = {key: "a"*64 for key in v.INPUTS}
    inputs["STUDIO_APK"] = sha(studio)
    rows = ["APPFORGE_R540_CANDIDATE_EVIDENCE_V1", "R540_STAGE="+STAGE]
    for owner, names in v.OWNERS.items():
        name = names[0]
        b = payload[owner+"/"+name]
        line = owner+" PROJECT=PASS "
        if owner not in ("FAST_HTML", "LINUX_RUNTIME", "WINDOWS_PORTABLE"):
            line += "ORIGINAL_SEAL=PASS "
        line += f"ARTIFACT={name} BYTES={len(b)} SHA256={sha(b)}"
        if "r539-output.aab" in names:
            b = payload[owner+"/r539-output.aab"]
            line += f" AAB_BYTES={len(b)} AAB_SHA256={sha(b)}"
        rows.append(line)
        for item in names:
            if item.startswith("r541-"):
                path = owner+"/"+item
                b = payload[path]
                rows.append(f"R541_INTEGRATION_ARTIFACT={path} BYTES={len(b)} SHA256={sha(b)}")
    rows += ["R540_BUILD_MATRIX=PASS", "R541_INTEGRATION_BUILD=PASS", "PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN"]
    rows += [f"R540_INPUT_{k}={value}" for k,value in sorted(inputs.items())]
    rows += ["R540_STABLE_CLOSURE=NOT_VERIFIED", "R540_ACTIVATION=NOT_AUTHORIZED", "APPFORGE_R540_CANDIDATE_EVIDENCE_END"]
    payload["SHA256SUMS"] = "".join(f"{sha(payload[k])}  {k}\n" for k in sorted(payload)).encode()
    payload["build-evidence.txt"] = ("\n".join(rows)+"\n").encode()
    return payload


class VerifyTest(unittest.TestCase):
    def test_physical_receipt_never_promotes_build_proof_to_runtime_pass(self):
        with tempfile.TemporaryDirectory() as temp:
            root = pathlib.Path(temp)
            archive, studio = root/"export.zip", root/"studio.apk"
            studio.write_bytes(b"signed studio fixture")
            with zipfile.ZipFile(archive, "w") as z:
                for name, data in fixture(studio.read_bytes()).items():
                    z.writestr(name, data)
            verified = v.verify(archive, studio, STAGE)
            receipt = v.runtime_receipt(verified, True)
            self.assertEqual(receipt["android_runtime"], {"PASS": 0, "FAIL": 0, "NOT_RUN": 6})
            self.assertEqual(receipt["windows_runtime"]["NOT_RUN"], 2)
            self.assertEqual(receipt["production_activation"], "NO")
            name = "PYTHON_ANDROID/r88-output.apk"
            row = {"sha256": verified[2][name][1], "status": "PASS",
                   "environment": "Android fixture", "evidence": "Observed result 42"}
            observations = {"archive_sha256": verified[3], "observations": {name: row}}
            observed = v.runtime_receipt(verified, True, observations)
            self.assertEqual(observed["android_runtime"]["PASS"], 1)
            self.assertEqual(observed["full_physical_engine_closure"], "NOT_ESTABLISHED")
            self.assertEqual(observed["runtime_reuse_authorization"], "NO")
            for bad in (
                dict(observations, archive_sha256="0"*64),
                dict(observations, observations={name: dict(row, sha256="0"*64)}),
                dict(observations, observations={name: dict(row, evidence="")}),
                dict(observations, observations={"unknown": row}),
            ):
                with self.assertRaises(ValueError):
                    v.runtime_receipt(verified, True, bad)
            with self.assertRaises(ValueError):
                v.runtime_receipt(verified, False)
            duplicate = root/"observations.json"
            duplicate.write_text('{"archive_sha256":"a","archive_sha256":"b"}')
            with self.assertRaises(ValueError):
                v.read_observations(duplicate)

    def test_valid_and_negative_cases(self):
        with tempfile.TemporaryDirectory() as temp:
            root = pathlib.Path(temp)
            archive = root/"export.zip"
            studio = root/"studio.apk"
            studio.write_bytes(b"signed studio fixture")
            data = fixture(studio.read_bytes())

            def write(entries, duplicate=False):
                with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED) as z:
                    for path, b in entries.items():
                        z.writestr(path, b)
                    if duplicate:
                        with warnings.catch_warnings():
                            warnings.simplefilter("ignore")
                            z.writestr("SHA256SUMS", entries["SHA256SUMS"])

            write(data)
            self.assertEqual(len(v.verify(archive, studio, STAGE)[2]), 15)
            with self.assertRaises(ValueError):
                v.verify(archive, stage=STAGE[:-1]+"2")
            studio.write_bytes(b"wrong")
            with self.assertRaises(ValueError):
                v.verify(archive, studio)
            name = "FAST_HTML/html-output.apk"
            for changes in (
                {name: b"x"*len(data[name])},
                {"SHA256SUMS": b"wrong"},
                {"build-evidence.txt": data["build-evidence.txt"].replace(b"NOT_AUTHORIZED", b"AUTHORIZED")},
                {"build-evidence.txt": data["build-evidence.txt"].replace(b"ORIGINAL_SEAL=PASS", b"ORIGINAL_SEAL=FAIL")},
                {"../outside": b"bad"},
            ):
                write(dict(data, **changes))
                with self.assertRaises(ValueError):
                    v.verify(archive)
            incomplete = dict(data)
            del incomplete[name]
            write(incomplete)
            with self.assertRaises(ValueError):
                v.verify(archive)
            write(data, duplicate=True)
            with self.assertRaises(ValueError):
                v.verify(archive)
            self.assertFalse((root.parent/"outside").exists())
            self.assertEqual(set(x.name for x in root.iterdir()), {"export.zip", "studio.apk"})


if __name__ == "__main__":
    unittest.main()
