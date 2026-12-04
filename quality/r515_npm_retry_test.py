import pathlib, tempfile, subprocess, os, unittest
helper=pathlib.Path(__file__).resolve().parents[1]/'android-app/app/src/main/assets/device-build/r515-npm-retry.sh'
class NpmRetry(unittest.TestCase):
    def test_six_scenarios(self):
        for name,first,second,offline,expected,attempts in [('clean','ok','ok',1,0,1),('retry','TAR_ENTRY_ERROR ENOENT','ok',1,0,2),('repeat','TAR_ENTRY_ERROR ENOENT','TAR_ENTRY_ERROR ENOENT',1,48,2),('integrity','TAR_ENTRY_ERROR ENOENT EINTEGRITY','ok',1,48,1),('online','TAR_ENTRY_ERROR ENOENT','ok',0,48,1),('cache','TAR_ENTRY_ERROR ENOENT ENOTCACHED','ok',1,48,1)]:
            with self.subTest(name=name), tempfile.TemporaryDirectory() as d:
                p=pathlib.Path(d); (p/'project').mkdir(); (p/'project/lock').write_text('original'); (p/'bin').mkdir(); (p/'count').write_text('0')
                node=p/'bin/node'; node.write_text('''#!/bin/sh
n=$(cat "$NPM_STAGE/count"); n=$((n+1)); echo "$n" > "$NPM_STAGE/count"
test "$(cat lock)" = original || exit 99
printf changed > lock
if [ "$n" = 1 ]; then printf '%s\\n' "$FIRST"; else printf '%s\\n' "$SECOND"; fi
'''); node.chmod(0o755)
                subprocess.run(['tar','-cf',str(p/'retry-source.tar'),'-C',str(p/'project'),'.'],check=True)
                env=dict(os.environ,NPM_STAGE=d,NPM_PROJECT=str(p/'project'),NODE_HOME=d,NPM_CLI='mock',NPM_ACTION='ci',NPM_INSTALL_LOG=str(p/'npm.log'),APPFORGE_DEVICE_OFFLINE=str(offline),FIRST=first,SECOND=second)
                result=subprocess.run(['sh','-c','. "$1"; r515_npm_install --offline','sh',str(helper)],cwd=p/'project',env=env,capture_output=True,text=True)
                self.assertEqual((result.returncode,int((p/'count').read_text())),(expected,attempts),result.stdout+result.stderr)
if __name__=='__main__': unittest.main()
