"""Acquire actual Ubuntu signed metadata for the isolated offline APT probe.
No production R2 authorization is asserted; the APK contains a fixed test fixture.
"""
import concurrent.futures, hashlib, lzma, gzip, pathlib, subprocess, sys, urllib.request, zipfile
runtime=pathlib.Path(sys.argv[1])
out=pathlib.Path(sys.argv[2])
out.mkdir(parents=True,exist_ok=True)
stamp="20261018T000000Z"
repo="https://snapshot.ubuntu.com/ubuntu/"+stamp+"/"
fingerprint="F6ECB3762474EDA9D21B7022871920D1991BC93C"
limit=128*1024*1024
def sha(data): return hashlib.sha256(data).hexdigest()
def get(path,size,digest):
    with urllib.request.urlopen(repo+path,timeout=120) as response:
        data=response.read(size+1)
    assert len(data)==size and sha(data)==digest,path
    return data
def acquire_release(row):
    suite,pin=row.split("\t")
    prefix=f"snapshot.ubuntu.com_ubuntu_{stamp}_dists_{suite}_"
    size={"noble":255850,"noble-updates":126125,"noble-security":126127,"noble-backports":126173}[suite]
    release=get(f"dists/{suite}/InRelease",size,pin)
    path=out/(prefix+"InRelease")
    path.write_bytes(release)
    plain=out/(suite+".plain")
    result=subprocess.run(["gpgv","--status-fd=1","--keyring","/usr/share/keyrings/ubuntu-archive-keyring.gpg","--output",str(plain),str(path)],check=True,capture_output=True,text=True)
    valid=[line for line in result.stdout.splitlines() if line.startswith("[GNUPG:] VALIDSIG ")]
    assert len(valid)==1 and valid[0].split()[2]==fingerprint
    lines=plain.read_text().splitlines()
    assert "Origin: Ubuntu" in lines and "Codename: noble" in lines and f"Suite: {suite}" in lines
    assert lines.count("SHA256:")==1
    table={}
    for line in lines[lines.index("SHA256:")+1:]:
        if not line.startswith(" "): break
        h,n,p=line.split()
        assert p not in table
        table[p]=(h,int(n))
    files=[path]
    for component in ("main","restricted","universe","multiverse"):
        raw=f"{component}/binary-arm64/Packages"
        h,n=table[raw]
        assert 0<=n<=limit
        if n==0: data=b""
        else:
            ext=next((e for e in (".xz",".gz") if raw+e in table),None)
            if ext:
                ch,cn=table[raw+ext]
                assert 0<cn<=limit
                compressed=get(f"dists/{suite}/{raw}{ext}",cn,ch)
                data=(lzma.decompress if ext==".xz" else gzip.decompress)(compressed)
            else: data=get(f"dists/{suite}/{raw}",n,h)
        assert len(data)==n and sha(data)==h,raw
        target=out/(prefix+component+"_binary-arm64_Packages")
        target.write_bytes(data)
        files.append(target)
    plain.unlink()
    print("R540_SIGNED_SUITE=PASS:"+suite,flush=True)
    return files
profile=runtime/"apt-snapshot-profile.tsv"
catalog=runtime/"apt-module-packages-v1.tsv"
assert sha(profile.read_bytes())=="356b70db7922a69651eac67811f59c78a612709e134b00b324721dd93b6c3ea2"
assert sha(catalog.read_bytes())=="77efb669105e5c17fda85dbd653b78b22b0614eaf70c4db8c7d00a8bb4df9e2f"
rows=profile.read_text().splitlines()
assert len(rows)==4
with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
    files=sorted(p for group in pool.map(acquire_release,rows) for p in group)
assert len(files)==20 and sum(p.stat().st_size for p in files)<1024*1024*1024
with zipfile.ZipFile(out/"signed-input.zip","w",compression=zipfile.ZIP_DEFLATED,compresslevel=6) as z:
    for p in files:z.write(p,"lists/"+p.name)
    for name in ("apt-snapshot-lock.sh","apt-snapshot-profile.tsv","apt-module-packages-v1.tsv"):
        z.write(runtime/name,"runtime/"+name)
print("R540_SIGNED_METADATA_HOST=PASS:4/4:16/16")
