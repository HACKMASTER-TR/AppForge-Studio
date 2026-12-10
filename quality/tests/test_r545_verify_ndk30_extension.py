import pathlib,runpy,unittest,json
M=runpy.run_path(str(pathlib.Path(__file__).resolve().parents[2]/"scripts/r545-verify-ndk30-extension.py"))
class SignerResponseTest(unittest.TestCase):
    def test_exact_request(self):
        _,payload=M["expected"]()
        doc=json.loads(payload)
        self.assertEqual(7,len(doc["objects"]))
        self.assertEqual("NO",doc["activation"])
    def test_fake_signature_rejected(self):
        _,payload=M["expected"]()
        with self.assertRaises(Exception):M["verify"](payload,bytes(64))
    def test_modified_payload_rejected(self):
        _,payload=M["expected"]()
        with self.assertRaises(ValueError):M["verify"](payload+b" ",bytes(64))
if __name__=="__main__":unittest.main()
