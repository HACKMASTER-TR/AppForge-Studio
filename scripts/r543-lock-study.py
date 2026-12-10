#!/usr/bin/env python3
"""R543 compatibility lock studies. No lifecycle scripts, build, or activation."""
import base64
import hashlib
import importlib.util
import io
import json
import os
import pathlib
import re
import shutil
import subprocess
import sys
import tarfile
import urllib.parse
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent
SPEC = importlib.util.spec_from_file_location("audit", ROOT / "scripts/r543-stable-audit.py")
audit = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(audit)

def get(url, limit):
    if not audit.registry_url(url):
        raise ValueError("Unapproved registry URL")
    req = urllib.request.Request(url, headers={"User-Agent":"AppForge-R543-Lock-Study/1"})
    with urllib.request.urlopen(req, timeout=60) as response:
        if not audit.registry_url(response.geturl()):
            raise ValueError("Unapproved redirect")
        data = response.read(limit+1)
    if len(data)>limit:
        raise ValueError("Registry object too large")
    return data

def expo_pair(version):
    meta = json.loads(get("https://registry.npmjs.org/expo/"+version, 4*1024*1024))
    if meta.get("name")!="expo" or meta.get("version")!=version or meta.get("deprecated"):
        raise ValueError("Expo identity")
    dist = meta["dist"]
    data = get(dist["tarball"], 64*1024*1024)
    digest = "sha512-"+base64.b64encode(hashlib.sha512(data).digest()).decode()
    if digest!=dist["integrity"]:
        raise ValueError("Expo archive SRI mismatch")
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:gz") as archive:
        member=archive.getmember("package/bundledNativeModules.json")
        if not member.isfile() or member.size>1024*1024:
            raise ValueError("Expo bundled native modules invalid")
        bundled=json.load(archive.extractfile(member))
    result={"expo":version}
    for name in ("react","react-native"):
        v=bundled[name]
        if audit.release_kind(v)!="STABLE_SEMVER":
            raise ValueError("Expo does not declare exact stable pair: "+name+" "+v)
        result[name]=v
    return result, {"archiveSha256":hashlib.sha256(data).hexdigest(),"archiveSRI":digest,"bundledNativeModules":result}

def stable_publisher_pin(name):
    meta=json.loads(get("https://registry.npmjs.org/"+urllib.parse.quote(name,safe="")+"/latest",4*1024*1024))
    version=meta.get("version")
    dist=meta.get("dist",{})
    if (meta.get("name")!=name or audit.release_kind(version)!="STABLE_SEMVER" or meta.get("deprecated")
            or not audit.integrity_ok(dist.get("integrity")) or not audit.registry_url(dist.get("tarball"))):
        raise ValueError("No eligible stable publisher tag: "+name)
    return {"name":name,"version":version,"integrity":dist["integrity"],"tarball":dist["tarball"]}

def summarize(lock):
    rows=audit.npm_entries(lock)
    return dict(entries=len(rows), prereleases=[r for r in rows if r["kind"]!="STABLE_SEMVER"],
                invalidPins=[r for r in rows if not r["sourcePinValid"]],
                missingLicense=[r for r in rows if not r["license"]],
                sourceStable=all(r["kind"]=="STABLE_SEMVER" and r["sourcePinValid"] and r["license"] for r in rows))

def gensync_stable_inventory():
    # Babel's observed ^1.0.0-beta.2 accepts stable releases >=1.0.0,<2.0.0.
    # Inspect the full publisher packument, not merely the latest dist-tag.
    name="gensync"
    raw=get("https://registry.npmjs.org/gensync",8*1024*1024)
    packument=json.loads(raw)
    if packument.get("name")!=name or not isinstance(packument.get("versions"),dict):
        raise ValueError("Gensync publisher inventory identity")
    stable=[]
    eligible=[]
    for version,meta in packument["versions"].items():
        if audit.release_kind(version)!="STABLE_SEMVER":
            continue
        stable.append(version)
        dist=meta.get("dist",{})
        if (not version.startswith("1.") or meta.get("name")!=name or meta.get("version")!=version
                or meta.get("deprecated") or not audit.integrity_ok(dist.get("integrity"))
                or not audit.registry_url(dist.get("tarball"))):
            continue
        eligible.append({"name":name,"version":version,"integrity":dist["integrity"],"tarball":dist["tarball"]})
    eligible.sort(key=lambda item:tuple(map(int,item["version"].split("."))),reverse=True)
    return {"packumentSha256":hashlib.sha256(raw).hexdigest(),"publishedVersionCount":len(packument["versions"]),
            "stableVersions":sorted(stable),"eligible":eligible,"observedRange":"^1.0.0-beta.2",
            "status":"STABLE_CANDIDATES_FOUND" if eligible else "NO_ELIGIBLE_STABLE_1X"}

def matching_virtualized_lists(pair):
    rn=pair["react-native"]
    name="@react-native/virtualized-lists"
    if audit.release_kind(rn)!="STABLE_SEMVER":
        raise ValueError("React Native is not stable")
    meta=json.loads(get("https://registry.npmjs.org/react-native/"+rn,4*1024*1024))
    if meta.get("name")!="react-native" or meta.get("version")!=rn or meta.get("deprecated"):
        raise ValueError("React Native publisher identity")
    if meta.get("dependencies",{}).get(name)!=rn:
        raise ValueError("Virtualized lists not an exact matching publisher dependency")
    dep=json.loads(get("https://registry.npmjs.org/"+urllib.parse.quote(name,safe="")+"/"+rn,4*1024*1024))
    dist=dep.get("dist",{})
    if (dep.get("name")!=name or dep.get("version")!=rn or dep.get("deprecated")
            or not audit.integrity_ok(dist.get("integrity")) or not audit.registry_url(dist.get("tarball"))):
        raise ValueError("Virtualized lists publisher identity or source pin")
    return dict(pair, **{name:rn}), {"name":name,"version":rn,"integrity":dist["integrity"],"tarball":dist["tarball"]}

def resolution_codes(output):
    # Only bounded npm error codes, never arbitrary command output or credentials.
    return sorted(set(re.findall(r"(?m)^npm (?:error|ERR!) code ([A-Z][A-Z0-9_]{1,39})\s*$", output)))[:20]

def prerelease_requesters(lock, prereleases):
    # Report declared edges, not a claim that every edge resolved to that instance.
    names={row["name"] for row in prereleases}
    edges=[]
    for path, item in sorted(lock.get("packages", {}).items()):
        for field in ("dependencies","optionalDependencies","peerDependencies","devDependencies"):
            for name, version_range in sorted(item.get(field, {}).items()):
                if name in names:
                    edges.append({"path":path or "<root>","version":item.get("version"),
                                  "field":field,"dependency":name,"range":version_range})
    return edges

def study(root, name, deps, dev=None):
    folder=root/name
    folder.mkdir()
    manifest={"name":"appforge-r543-"+name,"version":"1.0.0","private":True,
              "dependencies":deps,"devDependencies":dev or {}}
    (folder/"package.json").write_text(json.dumps(manifest,indent=2)+"\n")
    env=os.environ.copy()
    env.update(NPM_CONFIG_REGISTRY="https://registry.npmjs.org/",NPM_CONFIG_IGNORE_SCRIPTS="true",
               NPM_CONFIG_AUDIT="false",NPM_CONFIG_FUND="false",NPM_CONFIG_USERCONFIG=str(root/"empty-npmrc"),
               NPM_CONFIG_CACHE=str(root/"npm-cache"))
    cmd=["npm","install","--package-lock-only","--ignore-scripts","--strict-peer-deps",
         "--engine-strict","--no-audit","--no-fund","--registry=https://registry.npmjs.org/"]
    proc=subprocess.run(cmd,cwd=folder,env=env,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,
                        text=True,timeout=600)
    (folder/"resolution.log").write_text(proc.stdout)
    result={"name":name,"manifest":manifest,"resolutionExit":proc.returncode,"activation":"NO"}
    if proc.returncode:
        result["status"]="RESOLUTION_FAILED"
        result["resolutionCodes"]=resolution_codes(proc.stdout)
        return result
    path=folder/"package-lock.json"
    lock=json.loads(path.read_text())
    for key,version in {**deps,**(dev or {})}.items():
        if lock["packages"]["node_modules/"+key]["version"]!=version:
            raise ValueError("Direct pin mismatch: "+key)
    result.update(summarize(lock))
    result["prereleaseRequesters"]=prerelease_requesters(lock,result["prereleases"])
    result["lockSha256"]=hashlib.sha256(path.read_bytes()).hexdigest()
    result["status"]="STABLE_SOURCE_STUDY_ONLY" if result["sourceStable"] else "STABLE_GATE_BLOCKED"
    return result

def license_archive(root, name, version, expected_sri):
    # Read bounded license/notice files without extracting or executing tar members.
    meta=json.loads(get("https://registry.npmjs.org/"+urllib.parse.quote(name,safe="")+"/"+version,4*1024*1024))
    if meta.get("name")!=name or meta.get("version")!=version or meta["dist"]["integrity"]!=expected_sri:
        raise ValueError("License source pin mismatch")
    data=get(meta["dist"]["tarball"],16*1024*1024)
    if "sha512-"+base64.b64encode(hashlib.sha512(data).digest()).decode()!=expected_sri:
        raise ValueError("License archive SRI mismatch")
    out=root/"license-evidence"/(name+"-"+version)
    out.mkdir(parents=True)
    rows=[]
    with tarfile.open(fileobj=io.BytesIO(data),mode="r:gz") as archive:
        total=0
        for member in archive:
            total+=member.size
            if total>64*1024*1024:
                raise ValueError("Expanded archive bound")
            base=pathlib.PurePosixPath(member.name).name
            if not member.isfile() or not re.fullmatch(r"(?i)(licen[cs]e|copying|notice)([._-][a-z0-9]+)*",base):
                continue
            if member.size>256*1024 or len(rows)>=32:
                raise ValueError("License file bound")
            content=archive.extractfile(member).read()
            target=out/("%02d-"%len(rows)+base)
            target.write_bytes(content)
            rows.append({"archivePath":member.name,"evidenceFile":target.name,"sha256":hashlib.sha256(content).hexdigest()})
    return {"name":name,"version":version,"archiveSha256":hashlib.sha256(data).hexdigest(),
            "integrity":expected_sri,"metadataLicense":meta.get("license"),"files":rows,
            "status":"LICENSE_TEXT_REVIEW_REQUIRED" if rows else "LICENSE_TEXT_MISSING"}

def main():
    if len(sys.argv)!=2:
        raise SystemExit("usage: r543-lock-study.py OUTPUT")
    root=pathlib.Path(sys.argv[1]).resolve()
    if root.exists():
        raise ValueError("Fresh study directory required")
    root.mkdir(parents=True)
    (root/"empty-npmrc").write_text("")
    results=[]
    provenance={}
    try:
        deps,provenance=expo_pair("58.1.2")
        results.append(study(root,"expo58",deps))
        # Expo's optional web peer auto-resolved React DOM 19.3.1, while
        # its own bundled manifest specifies React 19.3.0. Match React DOM
        # to that exact React version rather than disabling peer checks.
        matched = dict(deps, **{"react-dom":deps["react"]})
        results.append(study(root,"expo58-matched-dom",matched))
        # A direct stable publisher pin must not force or override the nested
        # prerelease range. Audit the entire resolved graph again.
        try:
            gensync=stable_publisher_pin("gensync")
            lane=study(root,"expo58-gensync-publisher-stable",matched,{"gensync":gensync["version"]})
            lane["publisherPin"]=gensync
            results.append(lane)
        except (OSError,ValueError,KeyError,subprocess.TimeoutExpired) as exc:
            results.append({"name":"expo58-gensync-publisher-stable","status":"STUDY_BLOCKED","reason":str(exc)})
        try:
            inventory=gensync_stable_inventory()
            (root/"gensync-publisher-inventory.json").write_text(json.dumps(inventory,indent=2)+"\n")
            result={"name":"expo58-gensync-full-publisher-inventory","status":inventory["status"],
                    "publisherInventory":inventory,"activation":"NO"}
            if inventory["eligible"]:
                candidate=inventory["eligible"][0]
                result=study(root,"expo58-gensync-full-publisher-inventory",matched,{"gensync":candidate["version"]})
                result["publisherInventory"]=inventory
            results.append(result)
        except (OSError,ValueError,KeyError,subprocess.TimeoutExpired) as exc:
            results.append({"name":"expo58-gensync-full-publisher-inventory","status":"STUDY_BLOCKED","reason":str(exc)})
        # Publisher-tag candidate only; no overrides or relaxed peer rules.
        # Nested Babel/gensync remains subject to the full closure scan.
        try:
            babel=stable_publisher_pin("@babel/core")
            candidate=study(root,"expo58-babel-stable-tag",matched,{"@babel/core":babel["version"]})
            candidate["publisherPin"]=babel
            results.append(candidate)
        except (OSError,ValueError,KeyError,subprocess.TimeoutExpired) as exc:
            results.append({"name":"expo58-babel-stable-tag","status":"STUDY_BLOCKED","reason":str(exc)})
        # Separate patch-pair experiment, not the official bundled baseline.
        # RN 0.88.2 declares ^19.3.0, but real Expo acceptance is still needed.
        patch = dict(deps, react="19.3.1", **{"react-dom":"19.3.1"})
        results.append(study(root,"expo58-react-patch-pair",patch))
        # Search official stable patch releases in adjacent SDK major lanes.
        # No dependency overrides or prerelease exceptions; even a stable
        # lock is still research until native builds and physical gates pass.
        packument=json.loads(get("https://registry.npmjs.org/expo",32*1024*1024))
        versions=packument["versions"]
        for major in (58,57,56,55,54):
            eligible=[v for v,meta in versions.items()
                if re.fullmatch(str(major)+r"\.\d+\.\d+",v) and not meta.get("deprecated")]
            if not eligible:continue
            newest=max(eligible,key=lambda v:tuple(map(int,v.split("."))))
            if newest=="58.1.2":continue
            try:
                pair,proof=expo_pair(newest)
                candidate=study(root,"expo-stable-sdk-"+str(major),dict(pair,**{"react-dom":pair["react"]}))
                candidate["publisherProvenance"]=proof
                results.append(candidate)
                if major in (54,55) and "ERESOLVE" in candidate.get("resolutionCodes",[]):
                    lane_name="expo-stable-sdk-"+str(major)+"-exact-lists"
                    try:
                        direct,lists_proof=matching_virtualized_lists(dict(pair,**{"react-dom":pair["react"]}))
                        lane=study(root,lane_name,direct)
                        lane["publisherProvenance"]=proof
                        lane["virtualizedListsPublisherPin"]=lists_proof
                        results.append(lane)
                    except (OSError,ValueError,KeyError,subprocess.TimeoutExpired) as exc:
                        results.append({"name":lane_name,"status":"STUDY_BLOCKED","reason":str(exc)})
            except (OSError,ValueError,KeyError,subprocess.TimeoutExpired) as exc:
                results.append({"name":"expo-stable-sdk-"+str(major),"status":"STUDY_BLOCKED","reason":str(exc)})
    except (OSError,ValueError,KeyError,subprocess.TimeoutExpired) as exc:
        results.append({"name":"expo58","status":"STUDY_BLOCKED","reason":str(exc)})
    for name,deps,dev in [
        ("windows-current",{"adm-zip":"0.6.0"},{"electron":"43.4.1","electron-builder":"26.15.3"}),
        ("windows-latest",{"adm-zip":"0.6.1"},{"electron":"45.6.2","electron-builder":"26.18.0"}),
        ("windows-runtime-only",{"adm-zip":"0.6.1"},{}),
    ]:
        try:
            results.append(study(root,name,deps,dev))
        except (OSError,ValueError,KeyError,subprocess.TimeoutExpired) as exc:
            results.append({"name":name,"status":"STUDY_BLOCKED","reason":str(exc)})
    # Packager and ASAR are separate research lanes. Neither alone creates
    # the AppForge single-file portable host or replaces its outer launcher.
    alternative_pins={}
    for name,tool in (("windows-packager-study","@electron/packager"),("windows-asar-study","@electron/asar")):
        try:
            pin=stable_publisher_pin(tool)
            alternative_pins[tool]=pin
            results.append(study(root,name,{"adm-zip":"0.6.1"},
                                 {"electron":"45.6.2",tool:pin["version"]}))
        except (OSError,ValueError,KeyError,subprocess.TimeoutExpired) as exc:
            results.append({"name":name,"status":"STUDY_BLOCKED","reason":str(exc)})
    license_results=[]
    baseline=json.loads((ROOT/"examples/rust-expo-jsi/package-lock.json").read_text())
    for name in ("qrcode-terminal","requireg"):
        pin=baseline["packages"]["node_modules/"+name]
        try:
            license_results.append(license_archive(root,name,pin["version"],pin["integrity"]))
        except (OSError,ValueError,KeyError,tarfile.TarError) as exc:
            license_results.append({"name":name,"status":"UNVERIFIED","reason":str(exc)})
    report={"alternativePublisherPins":alternative_pins,"licenseEvidence":license_results,"source":subprocess.check_output(["git","rev-parse","HEAD"],cwd=ROOT,text=True).strip(),
            "node":subprocess.check_output(["node","--version"],text=True).strip(),
            "npm":subprocess.check_output(["npm","--version"],text=True).strip(),
            "expoProvenance":provenance,"studies":results,"scope":"LOCK_RESOLUTION_ONLY",
            "physicalAcceptance":"NOT_RUN","activation":"NO"}
    (root/"report.json").write_text(json.dumps(report,indent=2)+"\n")
    shutil.rmtree(root/"npm-cache",ignore_errors=True)
    for r in results:
        print(json.dumps({k:v for k,v in r.items() if k not in ("prereleases","invalidPins","missingLicense")}|{
            "prereleases":[(p["name"],p["version"]) for p in r.get("prereleases",[])],
            "invalidPins":len(r.get("invalidPins",[])),"missingLicense":len(r.get("missingLicense",[]))},sort_keys=True))
    print("R543_LICENSE_EVIDENCE="+json.dumps(license_results,sort_keys=True))
    print("R543_LOCK_STUDY_COMPLETE=YES ACTIVATION=NO")
    return 0

if __name__=="__main__":
    sys.exit(main())
