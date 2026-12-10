import importlib.util,pathlib,unittest
path=pathlib.Path(__file__).resolve().parents[2]/"scripts/r543_python_prepare_retry.py"
spec=importlib.util.spec_from_file_location("retry",path)
retry=importlib.util.module_from_spec(spec);spec.loader.exec_module(retry)
def marker(v):
    return "Plugin [id: 'com.chaquo.python', version: '"+v+"', apply: false] was not found\n(could not resolve plugin artifact 'com.chaquo.python:com.chaquo.python.gradle.plugin:"+v+"')"
class TestRetry(unittest.TestCase):
    def test_mirror_exact_coordinates_and_preserves_repositories(self):
        for kotlin in (True,False):
            original="pluginManagement {\n repositories { google(); mavenCentral(); gradlePluginPortal() } }\n"
            result=retry.with_ci_mirror(original,"17.2.0",kotlin)
            self.assertLess(result.index(retry.MIRROR),result.index("google()"))
            self.assertIn('includeVersion("com.chaquo.python", "com.chaquo.python.gradle.plugin", "17.2.0")',result)
            self.assertIn('includeVersion("com.chaquo.python", "gradle", "17.2.0")',result)
            self.assertIn('includeVersion("org.apache.httpcomponents", "httpmime", "4.5.6")',result)
            self.assertEqual(3,result.count("includeVersion("))
            self.assertIn("google(); mavenCentral(); gradlePluginPortal()",result)
            with self.assertRaises(ValueError):retry.with_ci_mirror(result,"17.2.0",kotlin)
            with self.assertRaises(ValueError):retry.with_ci_mirror(original,"17.3.0-beta",kotlin)
    def test_exact_version(self):
        for v in ("17.0.0","17.2.0"):self.assertTrue(retry.retryable(marker(v),v))
        self.assertFalse(retry.retryable(marker("17.0.0"),"17.2.0"))
    def test_security_and_build_failure(self):
        for x in ("checksum mismatch","PKIX","403 Forbidden","Dependency verification failed","Execution failed for task"):
            self.assertFalse(retry.retryable(marker("17.2.0")+x,"17.2.0"))
        self.assertFalse(retry.retryable("HTTP 429","17.2.0"))
    def test_exact_maven_rate_limit_only(self):
        detail="Could not resolve org.apache.httpcomponents:httpmime:4.5.6.\nCould not GET 'https://repo.maven.apache.org/maven2/org/apache/httpcomponents/httpmime/4.5.6/httpmime-4.5.6.pom'. Received status code 429 from server: Too Many Requests"
        self.assertTrue(retry.retryable(detail,"17.0.0"))
        self.assertTrue(retry.retryable(detail,"17.2.0"))
        self.assertFalse(retry.retryable(detail.replace("4.5.6","4.5.5"),"17.0.0"))
        self.assertFalse(retry.retryable(detail.replace("429","503"),"17.0.0"))
        self.assertFalse(retry.retryable(detail.replace("repo.maven.apache.org","example.com"),"17.0.0"))
        self.assertFalse(retry.retryable(detail+"\nDependency verification failed","17.0.0"))
    def test_bounded_success_and_exhaustion(self):
        calls=[];sleeps=[]
        def run(name,refresh):
            calls.append((name,refresh))
            if len(calls)<3:raise RuntimeError("failed")
            return 42
        self.assertEqual((42,3),retry.prepare(run,lambda _:marker("17.2.0"),"17.2.0",sleeps.append))
        self.assertEqual([("prepare",False),("prepare-retry-2",True),("prepare-retry-3",True)],calls)
        self.assertEqual([15,30],sleeps)
        calls.clear();sleeps.clear()
        def fail(name,refresh):
            calls.append(name);raise RuntimeError("failed")
        with self.assertRaises(RuntimeError):retry.prepare(fail,lambda _:marker("17.2.0"),"17.2.0",sleeps.append)
        self.assertEqual(3,len(calls));self.assertEqual([15,30],sleeps)
        calls.clear()
        with self.assertRaises(RuntimeError):retry.prepare(fail,lambda _:"PKIX","17.2.0",sleeps.append)
        self.assertEqual(1,len(calls))
if __name__=="__main__":unittest.main()
