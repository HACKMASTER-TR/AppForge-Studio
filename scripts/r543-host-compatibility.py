#!/usr/bin/env python3
"""Run bounded host-only offline builds using verified research archives."""
import importlib.util,json,os,pathlib,platform,shutil,stat,subprocess,sys,tarfile,zipfile
ROOT=pathlib.Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location("archive",ROOT/"scripts/r543-archive-study.py")
archive=importlib.util.module_from_spec(spec);spec.loader.exec_module(archive)
def unzip(path,dest):
    with zipfile.ZipFile(path) as z:
        for item in z.infolist():
            p=pathlib.PurePosixPath(item.filename)
            mode=item.external_attr>>16
            if p.is_absolute() or ".." in p.parts or "\\" in item.filename or stat.S_ISLNK(mode):
                raise ValueError("Unexpected ZIP path or link")
            target=dest.joinpath(*p.parts)
            if item.is_dir():target.mkdir(parents=True,exist_ok=True);continue
            target.parent.mkdir(parents=True,exist_ok=True)
            with z.open(item) as src,target.open("xb") as dst:shutil.copyfileobj(src,dst)
            target.chmod(0o755 if mode&0o111 else 0o644)
def unpack(path,dest):
    dest.mkdir()
    if zipfile.is_zipfile(path):unzip(path,dest)
    else:
        with tarfile.open(path,"r:*") as t:t.extractall(dest,filter="data")
def run(cmd,env,cwd,log):
    proc=subprocess.run([str(x) for x in cmd],cwd=cwd,env=env,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=240)
    log.write_text(proc.stdout);print(proc.stdout[-2000:],flush=True)
    if proc.returncode:raise RuntimeError("Command exit "+str(proc.returncode))
    return proc.stdout
def main():
    out=pathlib.Path(sys.argv[1]).resolve();out.mkdir()
    work=out/"work";work.mkdir()
    machine=platform.machine()
    if machine not in ("aarch64","x86_64"):raise ValueError("Unexpected host architecture")
    jarch="aarch64" if machine=="aarch64" else "x64"
    names={
      "jdk17":"OpenJDK17U-jdk_"+jarch+"_linux_hotspot_17.0.21.1_2.tar.gz",
      "jdk27":"OpenJDK27U-jdk_"+jarch+"_linux_hotspot_27.0.1.1_4.tar.gz",
      "gradle":"gradle-9.9.3-bin.zip",
      "cmake":"cmake-4.5.1-linux-"+machine+".tar.gz",
      "ninja":"ninja-linux-aarch64.zip" if machine=="aarch64" else "ninja-linux.zip"}
    pins={r["file"]:r for r in json.loads((ROOT/"quality/acceptance/r539-upstream-archives.json").read_text())["archives"]}
    results={"host":machine,"scope":"HOST_BUILD_ONLY","activation":"NO","physicalAcceptance":"NOT_RUN","tools":{},"checks":{}}
    roots={}
    try:
        for tool,name in names.items():
            row=archive.verify(pins[name],work,keep=True)
            results["tools"][tool]=row
            target=work/tool;unpack(work/name,target);(work/name).unlink()
            roots[tool]=target
        gradle=next(roots["gradle"].glob("*/bin/gradle"))
        gradle.chmod(0o755)
        cmake=next(roots["cmake"].glob("*/bin/cmake"))
        ninja=roots["ninja"]/"ninja";ninja.chmod(0o755)
        env=os.environ.copy()
        for tool in ("jdk17","jdk27"):
            try:
                java=next(roots[tool].glob("*/bin/java"))
                local=env|{"JAVA_HOME":str(java.parent.parent),"PATH":str(java.parent)+":"+env["PATH"],"GRADLE_USER_HOME":str(work/("gradle-cache-"+tool))}
                project=work/("project-"+tool);project.mkdir()
                (project/"settings.gradle").write_text("rootProject.name = 'r543-compat'\n")
                (project/"build.gradle").write_text("plugins { id 'java' }\njava { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }\n")
                src=project/"src/main/java";src.mkdir(parents=True)
                (src/"Main.java").write_text('public class Main { public static void main(String[] args) { System.out.println("APPFORGE_R543_JAVA_42"); } }\n')
                run([java,"-version"],local,project,out/(tool+"-version.log"))
                run([gradle,"--offline","--no-daemon","--console=plain","compileJava"],local,project,out/(tool+"-gradle.log"))
                result=run([java,"-cp",project/"build/classes/java/main","Main"],local,project,out/(tool+"-result.log"))
                if result.strip()!="APPFORGE_R543_JAVA_42":raise ValueError("Java marker mismatch")
                results["checks"][tool+"-gradle"]="PASS"
            except Exception as exc:results["checks"][tool+"-gradle"]={"status":"FAIL","error":str(exc)}
        try:
            project=work/"c-project";project.mkdir()
            (project/"CMakeLists.txt").write_text("cmake_minimum_required(VERSION 3.20)\nproject(r543 C)\nadd_executable(marker main.c)\n")
            (project/"main.c").write_text('#include <stdio.h>\nint main(void) { puts("APPFORGE_R543_C_42"); return 0; }\n')
            run([cmake,"-S",project,"-B",project/"build","-G","Ninja","-DCMAKE_MAKE_PROGRAM="+str(ninja)],env,project,out/"cmake.log")
            run([cmake,"--build",project/"build"],env,project,out/"ninja.log")
            result=run([project/"build/marker"],env,project,out/"native-result.log")
            if result.strip()!="APPFORGE_R543_C_42":raise ValueError("C marker mismatch")
            results["checks"]["cmake-ninja"]="PASS"
        except Exception as exc:results["checks"]["cmake-ninja"]={"status":"FAIL","error":str(exc)}
    except Exception as exc:results["error"]=str(exc)
    finally:
        shutil.rmtree(work)
        (out/"report.json").write_text(json.dumps(results,indent=2))
        print(json.dumps(results),flush=True)
    return 0 if len(results["checks"])==3 and all(x=="PASS" for x in results["checks"].values()) and "error" not in results else 1
if __name__=="__main__":raise SystemExit(main())
