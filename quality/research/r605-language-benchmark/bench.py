#!/usr/bin/env python3
"""R605A standalone, disposable benchmark. No AppForge directories are accessed."""
import argparse, gzip, hashlib, os, pathlib as P, random, shutil, stat, statistics, subprocess, sys, tempfile, time

SOURCES = {
"python": r'''
import concurrent.futures as cf,gzip,hashlib,os,pathlib as P,shutil,stat,sys
def sha(p):
    with p.open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()
def inspect(root,entry):
    p=root/entry;s=p.lstat();m=stat.S_IMODE(s.st_mode)
    if stat.S_ISLNK(s.st_mode):return f"{entry}\tL\t{os.readlink(p)}"
    if stat.S_ISDIR(s.st_mode):return f"{entry}\tD\t{m}"
    if stat.S_ISREG(s.st_mode):return f"{entry}\tF\t{m}\t{s.st_size}\t{sha(p)}"
    raise RuntimeError("special file")
def paths(root):
    result=[]
    for d,dirs,files in os.walk(root,followlinks=False):
        result.extend(str((P.Path(d)/n).relative_to(root)) for n in dirs+files)
    return result
def cas(src):
    seen={};n=b=0
    with open(src) as f:
        for line in f:
            p=line.rstrip("\n").split("\t")
            if p[1]!="F":continue
            size=int(p[3]);n+=1;b+=size
            if p[4] in seen and seen[p[4]]!=size:raise RuntimeError("size conflict")
            seen[p[4]]=size
    print(n,len(seen),b,sum(seen.values()))
mode=sys.argv[1];src=P.Path(sys.argv[2])
if mode=="inventory":
    n=int(sys.argv[3]);ps=paths(src)
    if n==1:rows=[inspect(src,p) for p in ps]
    else:
        with cf.ThreadPoolExecutor(max_workers=n) as ex:rows=list(ex.map(lambda p:inspect(src,p),ps))
    print("\n".join(sorted(rows)))
elif mode=="copy":
    shutil.copytree(src,sys.argv[3],symlinks=True,copy_function=shutil.copy)
elif mode=="gzip":
    with open(src,"rb") as inp,open(sys.argv[3],"xb") as out:
        with gzip.GzipFile(filename="",mode="wb",fileobj=out,compresslevel=6,mtime=0) as z:shutil.copyfileobj(inp,z,65536)
elif mode=="cas":cas(src)
else:raise RuntimeError("mode")
''',
"node": r'''
const fs=require('node:fs'),p=require('node:path'),crypto=require('node:crypto'),zlib=require('node:zlib');
const {Worker,isMainThread,workerData,parentPort}=require('node:worker_threads');
const {pipeline}=require('node:stream/promises');
const nf=fs.constants.O_NOFOLLOW;
function list(root,base=root,out=[]){for(const e of fs.readdirSync(base,{withFileTypes:true})){let f=p.join(base,e.name);out.push(p.relative(root,f));if(e.isDirectory())list(root,f,out)}return out}
function sha(f){let h=crypto.createHash('sha256'),fd=fs.openSync(f,fs.constants.O_RDONLY|nf),b=Buffer.allocUnsafe(65536);try{let n;while((n=fs.readSync(fd,b,0,b.length,null))>0)h.update(b.subarray(0,n))}finally{fs.closeSync(fd)}return h.digest('hex')}
function row(root,r){let f=p.join(root,r),s=fs.lstatSync(f),m=s.mode&511;if(s.isSymbolicLink())return r+'\tL\t'+fs.readlinkSync(f);if(s.isDirectory())return r+'\tD\t'+m;if(s.isFile())return r+'\tF\t'+m+'\t'+s.size+'\t'+sha(f);throw Error('special file')}
function copy(src,dst){const s=fs.lstatSync(src);if(s.isSymbolicLink()){fs.symlinkSync(fs.readlinkSync(src),dst);return}if(s.isDirectory()){fs.mkdirSync(dst);for(const x of fs.readdirSync(src))copy(p.join(src,x),p.join(dst,x));fs.chmodSync(dst,s.mode&511);return}if(!s.isFile())throw Error('special file');fs.copyFileSync(src,dst,fs.constants.COPYFILE_EXCL);fs.chmodSync(dst,s.mode&511)}
function cas(src){let seen=new Map(),n=0,b=0;for(const row of fs.readFileSync(src,'utf8').trimEnd().split('\n')){let t=row.split('\t');if(t[1]!=='F')continue;let size=Number(t[3]);n++;b+=size;if(seen.has(t[4])&&seen.get(t[4])!==size)throw Error('size conflict');seen.set(t[4],size)}console.log(n,seen.size,b,[...seen.values()].reduce((a,b)=>a+b,0))}
if(!isMainThread){parentPort.postMessage(workerData.rows.map(x=>row(workerData.root,x)))}else(async()=>{
let [mode,src,arg]=process.argv.slice(2);if(mode==='inventory'){let rows=list(src),n=Number(arg);if(n===1)rows=rows.map(x=>row(src,x));else{let chunks=Array.from({length:n},()=>[]);rows.forEach((r,i)=>chunks[i%n].push(r));rows=(await Promise.all(chunks.map(c=>new Promise((res,rej)=>{let w=new Worker(__filename,{workerData:{root:src,rows:c}});w.once('message',res);w.once('error',rej);w.once('exit',code=>{if(code)rej(Error('worker '+code))})})))).flat()}console.log(rows.sort().join('\n'))}
else if(mode==='copy')copy(src,arg);else if(mode==='gzip')await pipeline(fs.createReadStream(src,{highWaterMark:65536}),zlib.createGzip({level:6}),fs.createWriteStream(arg,{flags:'wx'}));else if(mode==='cas')cas(src);else throw Error('mode')
})().catch(e=>{console.error(e);process.exitCode=1});
''',
"go": r'''
package main
import("bufio";"compress/gzip";"crypto/sha256";"fmt";"io";"os";"path/filepath";"sort";"strconv";"strings";"sync")
func ck(e error){if e!=nil{panic(e)}}
func filehash(p string)string{f,e:=os.Open(p);ck(e);defer f.Close();h:=sha256.New();_,e=io.CopyBuffer(h,f,make([]byte,65536));ck(e);return fmt.Sprintf("%x",h.Sum(nil))}
func row(root,r string)string{p:=filepath.Join(root,r);s,e:=os.Lstat(p);ck(e);m:=s.Mode().Perm()
if s.Mode()&os.ModeSymlink!=0{t,e:=os.Readlink(p);ck(e);return fmt.Sprintf("%s\tL\t%s",r,t)}
if s.IsDir(){return fmt.Sprintf("%s\tD\t%d",r,m)}
if s.Mode().IsRegular(){return fmt.Sprintf("%s\tF\t%d\t%d\t%s",r,m,s.Size(),filehash(p))};panic("special file")}
func inv(root string,n int){ps:=[]string{};ck(filepath.WalkDir(root,func(p string,d os.DirEntry,e error)error{if e!=nil{return e};if p!=root{r,e:=filepath.Rel(root,p);ck(e);ps=append(ps,r)};return nil}));rows:=make([]string,len(ps));var wg sync.WaitGroup
for w:=0;w<n;w++{wg.Add(1);go func(w int){defer wg.Done();for i:=w;i<len(ps);i+=n{rows[i]=row(root,ps[i])}}(w)};wg.Wait();sort.Strings(rows);fmt.Println(strings.Join(rows,"\n"))}
func copytree(src,dst string){s,e:=os.Lstat(src);ck(e);if s.Mode()&os.ModeSymlink!=0{t,e:=os.Readlink(src);ck(e);ck(os.Symlink(t,dst));return};if s.IsDir(){ck(os.Mkdir(dst,0700));es,e:=os.ReadDir(src);ck(e);for _,d:=range es{copytree(filepath.Join(src,d.Name()),filepath.Join(dst,d.Name()))};ck(os.Chmod(dst,s.Mode().Perm()));return};if !s.Mode().IsRegular(){panic("special file")};in,e:=os.Open(src);ck(e);out,e:=os.OpenFile(dst,os.O_WRONLY|os.O_CREATE|os.O_EXCL,0600);ck(e);_,e=io.Copy(out,in);ck(e);ck(out.Close());ck(in.Close());ck(os.Chmod(dst,s.Mode().Perm()))}
func cas(src string){f,e:=os.Open(src);ck(e);defer f.Close();seen:=map[string]int64{};var n,b,u int64;sc:=bufio.NewScanner(f);for sc.Scan(){t:=strings.Split(sc.Text(),"\t");if t[1]!="F"{continue};s,e:=strconv.ParseInt(t[3],10,64);ck(e);n++;b+=s;if old,ok:=seen[t[4]];ok{if old!=s{panic("size conflict")}}else{seen[t[4]]=s;u+=s}};ck(sc.Err());fmt.Println(n,len(seen),b,u)}
func main(){m,src,arg:=os.Getenv("R605_GO_MODE"),os.Getenv("R605_GO_SRC"),os.Getenv("R605_GO_ARG");if src==""{panic("missing source")};switch m{case "probe":fmt.Printf("%s\n%s\n%s\n",m,src,arg);case "inventory":n,e:=strconv.Atoi(arg);ck(e);if n<1||n>8{panic("workers")};inv(src,n);case "copy":copytree(src,arg);case "gzip":in,e:=os.Open(src);ck(e);defer in.Close();out,e:=os.OpenFile(arg,os.O_WRONLY|os.O_CREATE|os.O_EXCL,0600);ck(e);z,e:=gzip.NewWriterLevel(out,6);ck(e);_,e=io.CopyBuffer(z,in,make([]byte,65536));ck(e);ck(z.Close());ck(out.Close());case "cas":cas(src);default:panic(fmt.Sprintf("unexpected mode=%q",m))}}
''',
"rust": r'''
use std::{collections::HashMap,env,ffi::{c_char,c_int,c_uint,c_void,CString},fs,io::{BufRead,BufReader,Read},os::unix::{ffi::OsStrExt,fs::{PermissionsExt,symlink}},path::{Path,PathBuf},thread};
#[link(name="crypto")] extern "C"{
fn EVP_MD_CTX_new()->*mut c_void;fn EVP_MD_CTX_free(ctx:*mut c_void);
fn EVP_sha256()->*const c_void;fn EVP_DigestInit_ex(ctx:*mut c_void,typ:*const c_void,imp:*mut c_void)->c_int;
fn EVP_DigestUpdate(ctx:*mut c_void,data:*const c_void,count:usize)->c_int;
fn EVP_DigestFinal_ex(ctx:*mut c_void,md:*mut u8,sz:*mut c_uint)->c_int;
}
#[link(name="z")] extern "C"{
fn gzopen(path:*const c_char,mode:*const c_char)->*mut c_void;
fn gzwrite(file:*mut c_void,buf:*const c_void,len:c_uint)->c_int;
fn gzclose(file:*mut c_void)->c_int;
}
struct Md(*mut c_void);impl Drop for Md{fn drop(&mut self){unsafe{EVP_MD_CTX_free(self.0)}}}
fn sha(p:&Path)->String{let mut f=fs::File::open(p).unwrap();let mut b=[0u8;65536];let mut digest=[0u8;32];let mut nbytes=0u32;
unsafe{let ctx=Md(EVP_MD_CTX_new());assert!(!ctx.0.is_null());assert_eq!(EVP_DigestInit_ex(ctx.0,EVP_sha256(),std::ptr::null_mut()),1);loop{let n=f.read(&mut b).unwrap();if n==0{break}assert_eq!(EVP_DigestUpdate(ctx.0,b.as_ptr().cast(),n),1)}assert_eq!(EVP_DigestFinal_ex(ctx.0,digest.as_mut_ptr(),&mut nbytes),1);assert_eq!(nbytes,32)}
const HEX:&[u8]=b"0123456789abcdef";let mut out=String::with_capacity(64);for v in digest{out.push(HEX[(v>>4)as usize]as char);out.push(HEX[(v&15)as usize]as char)}out}
fn list(root:&Path,base:&Path,out:&mut Vec<PathBuf>){for e in fs::read_dir(base).unwrap(){let e=e.unwrap();let p=e.path();out.push(p.strip_prefix(root).unwrap().to_path_buf());if e.file_type().unwrap().is_dir(){list(root,&p,out)}}}
fn row(root:&Path,rel:&Path)->String{let p=root.join(rel);let s=fs::symlink_metadata(&p).unwrap();let r=rel.to_str().unwrap();let m=s.permissions().mode()&511;
if s.file_type().is_symlink(){format!("{}\tL\t{}",r,fs::read_link(p).unwrap().display())}else if s.is_dir(){format!("{}\tD\t{}",r,m)}else if s.is_file(){format!("{}\tF\t{}\t{}\t{}",r,m,s.len(),sha(&p))}else{panic!("special file")}}
fn inv(root:&Path,n:usize){let mut ps=vec![];list(root,root,&mut ps);let mut rows=thread::scope(|scope|{let mut handles=vec![];for worker in 0..n{let ps=&ps;handles.push(scope.spawn(move ||ps.iter().skip(worker).step_by(n).map(|p|row(root,p)).collect::<Vec<_>>()));}handles.into_iter().flat_map(|h|h.join().unwrap()).collect::<Vec<_>>()});rows.sort_unstable();println!("{}",rows.join("\n"))}
fn copytree(src:&Path,dst:&Path){let s=fs::symlink_metadata(src).unwrap();if s.file_type().is_symlink(){symlink(fs::read_link(src).unwrap(),dst).unwrap();return}if s.is_dir(){fs::create_dir(dst).unwrap();for e in fs::read_dir(src).unwrap(){let e=e.unwrap();copytree(&e.path(),&dst.join(e.file_name()))}}else{assert!(s.is_file());assert!(!dst.exists());fs::copy(src,dst).unwrap();}fs::set_permissions(dst,s.permissions()).unwrap()}
fn compress(src:&Path,dst:&Path){assert!(!dst.exists());let path=CString::new(dst.as_os_str().as_bytes()).unwrap();let mode=CString::new("wb6").unwrap();let mut f=fs::File::open(src).unwrap();let mut b=[0u8;65536];unsafe{let z=gzopen(path.as_ptr(),mode.as_ptr());assert!(!z.is_null());loop{let n=f.read(&mut b).unwrap();if n==0{break}assert_eq!(gzwrite(z,b.as_ptr().cast(),n as c_uint),n as c_int)}assert_eq!(gzclose(z),0)}}
fn cas(src:&Path){let f=BufReader::new(fs::File::open(src).unwrap());let mut seen=HashMap::new();let(mut n,mut b,mut u)=(0u64,0u64,0u64);for l in f.lines(){let l=l.unwrap();let a=l.split('\t').collect::<Vec<_>>();if a[1]!="F"{continue}let size=a[3].parse::<u64>().unwrap();n+=1;b+=size;if let Some(old)=seen.insert(a[4].to_string(),size){assert_eq!(old,size)}else{u+=size}}println!("{} {} {} {}",n,seen.len(),b,u)}
fn main(){let a:Vec<String>=env::args().collect();let src=Path::new(&a[2]);match a[1].as_str(){"inventory"=>inv(src,a[3].parse().unwrap()),"copy"=>copytree(src,Path::new(&a[3])),"gzip"=>compress(src,Path::new(&a[3])),"cas"=>cas(src),_=>panic!("mode")}}
''',
"java": r'''
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
public class Bench {
 static final LinkOption NF=LinkOption.NOFOLLOW_LINKS;
 static final ThreadLocal<MessageDigest> MD=ThreadLocal.withInitial(()->{try{return MessageDigest.getInstance("SHA-256");}catch(Exception e){throw new RuntimeException(e);}});
 static final ThreadLocal<byte[]> BUF=ThreadLocal.withInitial(()->new byte[65536]);
 static String sha(Path p)throws Exception{var md=MD.get();md.reset();var b=BUF.get();try(var in=Files.newInputStream(p,NF)){int n;while((n=in.read(b))>=0)if(n>0)md.update(b,0,n);}return HexFormat.of().formatHex(md.digest());}
 static String row(Path root,Path p)throws Exception{String r=root.relativize(p).toString();if(Files.isSymbolicLink(p))return r+"\tL\t"+Files.readSymbolicLink(p);var a=Files.readAttributes(p,BasicFileAttributes.class,NF);int m=0;for(var v:Files.getPosixFilePermissions(p,NF))m|=1<<(8-v.ordinal());if(a.isDirectory())return r+"\tD\t"+m;if(a.isRegularFile())return r+"\tF\t"+m+"\t"+a.size()+"\t"+sha(p);throw new IOException("special file");}
 static void inv(Path root,int n)throws Exception{List<Path> ps;try(var s=Files.walk(root)){ps=s.filter(p->!p.equals(root)).toList();}var rows=new ArrayList<String>();if(n==1){for(var p:ps)rows.add(row(root,p));}else{var exec=Executors.newFixedThreadPool(n);try{var futures=new ArrayList<Future<List<String>>>();for(int w=0;w<n;w++){final int worker=w;futures.add(exec.submit(()->{var out=new ArrayList<String>();for(int i=worker;i<ps.size();i+=n)out.add(row(root,ps.get(i)));return out;}));}for(var f:futures)rows.addAll(f.get());}finally{exec.shutdown();}}Collections.sort(rows);System.out.println(String.join("\n",rows));}
 static void copy(Path src,Path dst)throws Exception{if(Files.isSymbolicLink(src)){Files.createSymbolicLink(dst,Files.readSymbolicLink(src));return;}if(Files.isDirectory(src,NF)){Files.createDirectory(dst);try(var entries=Files.newDirectoryStream(src)){for(var e:entries)copy(e,dst.resolve(e.getFileName()));}Files.setPosixFilePermissions(dst,Files.getPosixFilePermissions(src,NF));return;}if(!Files.isRegularFile(src,NF))throw new IOException("special file");Files.copy(src,dst,StandardCopyOption.COPY_ATTRIBUTES);}
 static class Gz extends GZIPOutputStream{Gz(OutputStream out)throws IOException{super(out,65536);def.setLevel(6);}}
 static void cas(Path src)throws Exception{Map<String,Long> groups=new HashMap<>();long n=0,b=0,u=0;try(var reader=Files.newBufferedReader(src)){String l;while((l=reader.readLine())!=null){var a=l.split("\t");if(!a[1].equals("F"))continue;long s=Long.parseLong(a[3]);n++;b+=s;Long prior=groups.putIfAbsent(a[4],s);if(prior==null)u+=s;else if(prior!=s)throw new IOException("size conflict");}}System.out.println(n+" "+groups.size()+" "+b+" "+u);}
 public static void main(String[] args)throws Exception{var src=Path.of(args[1]);switch(args[0]){case "inventory"->inv(src,Integer.parseInt(args[2]));case "copy"->copy(src,Path.of(args[2]));case "gzip"->{try(var in=Files.newInputStream(src);var out=new Gz(Files.newOutputStream(Path.of(args[2]),StandardOpenOption.CREATE_NEW))){in.transferTo(out);}}case "cas"->cas(src);default->throw new IllegalArgumentException("mode");}}
}
'''
}

EXT={"python":"py","node":"cjs","go":"go","rust":"rs","java":"java"}
ALL=list(SOURCES)
def cmd_version(cmd):
    p=subprocess.run(cmd,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=15)
    if p.returncode:raise RuntimeError("preflight: "+str(cmd))
    return p.stdout.strip().splitlines()[0]
def tool(name):
    v=shutil.which(name)
    if not v:raise RuntimeError("MISSING_TOOL="+name)
    return v
def java_tools():
    prefix=os.environ.get("PREFIX","")
    candidates=[os.environ.get("R605_JAVA"),str(P.Path(prefix)/"lib/jvm/java-25-openjdk/bin/java") if prefix else None,shutil.which("java")]
    java=next((x for x in candidates if x and P.Path(x).is_file() and os.access(x,os.X_OK)),None)
    if not java:raise RuntimeError("MISSING_TOOL=java")
    return java
def build(work,selected):
    cmds={};env=dict(os.environ,GOTOOLCHAIN="local",GOPROXY="off",GOSUMDB="off",CGO_ENABLED="0",GOENV="off",GOWORK="off",GOCACHE=str(work/"go-cache"),GOPATH=str(work/"go-path"),GOTMPDIR=str(work/"go-tmp"))
    (work/"go-tmp").mkdir()
    # Android Go executables may require external linking; use the installed
    # Termux clang toolchain, never download a Go toolchain or build module.
    if P.Path("/system/bin/getprop").is_file():
        env.update(CGO_ENABLED="1",CC=tool("clang"),CXX=tool("clang++"))
    for lang in selected:
        p=work/("Bench.java" if lang=="java" else "bench."+EXT[lang]);p.write_text(SOURCES[lang],encoding="utf-8")
        if lang=="python":cmds[lang]=[sys.executable,str(p)];ver=cmd_version([sys.executable,"--version"])
        elif lang=="node":cmds[lang]=[tool("node"),str(p)];ver=cmd_version([cmds[lang][0],"--version"])
        elif lang=="go":
            go=tool("go");ver=cmd_version([go,"version"]);exe=work/"bench-go"
            subprocess.run([go,"build","-trimpath","-o",str(exe),str(p)],env=env,cwd=work,check=True,timeout=300);cmds[lang]=[str(exe)]
        elif lang=="rust":
            rust=tool("rustc");ver=cmd_version([rust,"--version"]);exe=work/"bench-rust";prefix=os.environ.get("PREFIX")
            flags=["-L","native="+str(P.Path(prefix)/"lib")] if prefix else []
            subprocess.run([rust,"--edition=2021","-C","opt-level=3","-C","panic=abort",*flags,str(p),"-o",str(exe)],cwd=work,check=True,timeout=300);cmds[lang]=[str(exe)]
        else:
            java=java_tools();ver=cmd_version([java,"-version"]);javac=P.Path(java).with_name("javac")
            if javac.is_file():subprocess.run([str(javac),str(p)],cwd=work,check=True,timeout=180)
            else:
                helper=work/"Compile.java";helper.write_text('import javax.tools.ToolProvider; class Compile {public static void main(String[] a){System.exit(ToolProvider.getSystemJavaCompiler().run(null,null,null,"Bench.java"));}}')
                subprocess.run([java,str(helper)],cwd=work,check=True,timeout=180)
            cmds[lang]=[java,"-cp",str(work),"Bench"]
        print("TOOL",lang,ver,flush=True)
    return cmds
def digest(p):
    with p.open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()
def reference(root):
    rows=[];i=0
    for base,dirs,files in os.walk(root,followlinks=False):
        for name in dirs+files:
            f=P.Path(base)/name;r=f.relative_to(root).as_posix();s=f.lstat();m=stat.S_IMODE(s.st_mode)
            if stat.S_ISLNK(s.st_mode):rows.append(f"{r}\tL\t{os.readlink(f)}")
            elif stat.S_ISDIR(s.st_mode):rows.append(f"{r}\tD\t{m}")
            elif stat.S_ISREG(s.st_mode):rows.append(f"{r}\tF\t{m}\t{s.st_size}\t{digest(f)}");i+=1
            else:raise RuntimeError("special file")
    return ("\n".join(sorted(rows))+"\n").encode(),i
def make_data(work,smoke):
    root=work/"dataset";root.mkdir();rng=random.Random(605)
    pool=[rng.randbytes(8192) if i%2 else bytes([i])*8192 for i in range(128)]
    for d in range(8 if smoke else 128):
        p=root/f"dir{d:03}";p.mkdir();p.chmod(0o750 if d%3==0 else 0o755)
        for i in range(20 if smoke else 160):
            f=p/f"file{i:03}";f.write_bytes(pool[(d+i)%128]);f.chmod(0o755 if i%13==0 else 0o644)
        (p/"link").symlink_to("file000")
        if d%2==0:
            f=p/"large.bin";size=131072 if smoke else 2*1024*1024
            f.write_bytes(rng.randbytes(size));f.chmod(0o644)
    source=work/"stream.bin"
    with source.open("wb") as f:
        for i in range(2 if smoke else 32):
            f.write(rng.randbytes(512*1024));f.write(pool[i%128]*(64))
    return root,source
def cas_reference(manifest):
    items=[]
    for row in manifest.decode().splitlines():
        fields=row.split("\t")
        if fields[1]=="F":items.append((fields[4],int(fields[3])))
    groups=dict(items);return f"{len(items)} {len(groups)} {sum(s for _,s in items)} {sum(groups.values())}\n".encode()
def execute(cmd,out,go_request=False):
    # No subprocess shell, no network operation, child-local process metrics.
    # Android Go/Termux reported unexpected argv. Use an explicit per-process
    # environment request for Go on every OS; never silently skip any task.
    child_env=None
    if go_request:
        assert len(cmd) in (3,4)
        child_env=dict(os.environ,R605_GO_MODE=cmd[1],R605_GO_SRC=cmd[2],R605_GO_ARG=cmd[3] if len(cmd)==4 else "")
        cmd=cmd[:1]
    with out.open("wb") as f:
        start=time.monotonic_ns();p=subprocess.Popen(cmd,stdout=f,stderr=None,env=child_env)
        try:
            _,status,ru=os.wait4(p.pid,0)
        except BaseException:
            p.kill();p.wait();raise
        p.returncode=os.waitstatus_to_exitcode(status);wall=(time.monotonic_ns()-start)/1e6
    if p.returncode:raise RuntimeError(f"PROCESS_FAIL={cmd[0]} EXIT={p.returncode}")
    return wall,(ru.ru_utime+ru.ru_stime)*1000,ru.ru_maxrss
def main():
    if not __debug__:raise RuntimeError("R605_CORRECTNESS_ASSERTIONS_REQUIRED")
    ap=argparse.ArgumentParser();ap.add_argument("--smoke",action="store_true");ap.add_argument("--only",nargs="+",choices=ALL);args=ap.parse_args()
    selected=args.only or ALL;repeats=2 if args.smoke else 5
    if len(set(selected))!=len(selected):raise ValueError("duplicate languages")
    print("=== APPFORGE R605A LANGUAGE BENCHMARK ===",flush=True)
    print("SCOPE=SYNTHETIC_PRIVATE_SCRATCH_NOT_APPFORGE_ROOTS")
    print("TIMING=END_TO_END_PROCESS_STARTUP_INCLUDED; CACHE=WARM_NO_DROP; CPU=CHILD_USER_PLUS_SYSTEM; RSS=CHILD_PEAK_KIB")
    print("RUST_HASH=OPENSSL_EVP; RUST_GZIP=ZLIB; GO=STANDARD_LIBRARY; NODE=CRYPTO_ZLIB; JAVA=JDK; PYTHON=HASHLIB_GZIP")
    print("DEVICE="+os.uname().machine+" "+os.uname().sysname,"CPU_CORES="+str(os.cpu_count()))
    if shutil.which("getprop"):
        for name,key in (("MODEL","ro.product.model"),("SDK","ro.build.version.sdk")):
            print(name+"="+subprocess.check_output(["getprop",key],text=True).strip())
    with tempfile.TemporaryDirectory(prefix="appforge-r605a-") as tmp:
        work=P.Path(tmp)
        if shutil.disk_usage(work).free<2_000_000_000:raise RuntimeError("FREE_SPACE_BELOW_2GB")
        cmds=build(work,selected)
        if "go" in selected:
            probe=work/"go-probe.txt";src=str(work/"probe path")
            execute(cmds["go"]+["probe",src,"4"],probe,go_request=True)
            assert probe.read_bytes()==f"probe\n{src}\n4\n".encode(),"Go request preflight mismatch"
            print("R605_GO_REQUEST_PREFLIGHT=PASS TRANSPORT=ENV",flush=True)
        root,stream=make_data(work,args.smoke);manifest,count=reference(root)
        ref=work/"manifest.tsv";ref.write_bytes(manifest);cas=cas_reference(manifest);source_hash=digest(stream)
        print("FILES="+str(count),"ENTRIES="+str(len(manifest.splitlines())),"FILE_BYTES="+cas.decode().split()[2],"STREAM_BYTES="+str(stream.stat().st_size),flush=True)
        print("EXPECTED_MANIFEST_SHA256="+hashlib.sha256(manifest).hexdigest(),"EXPECTED_CAS="+cas.decode().strip(),flush=True)
        tasks=[("inventory",n) for n in (1,2,4,8)]+[("copy",1),("gzip",1),("cas",1)]
        samples={(l,m,n):[] for l in selected for m,n in tasks};rng=random.Random(605)
        def once(l,m,n):
            out=work/"stdout";dst=work/"copied";gz=work/"result.gz";cmd=cmds[l]
            if m=="inventory":res=execute(cmd+[m,str(root),str(n)],out,go_request=l=="go");assert out.read_bytes()==manifest,(l,m,n,"manifest mismatch")
            elif m=="copy":
                res=execute(cmd+[m,str(root),str(dst)],out,go_request=l=="go");assert reference(dst)[0]==manifest,(l,m,"copy mismatch");shutil.rmtree(dst)
            elif m=="gzip":
                res=execute(cmd+[m,str(stream),str(gz)],out,go_request=l=="go")
                with gzip.open(gz,"rb") as f:
                    h=hashlib.file_digest(f,"sha256").hexdigest()
                assert h==source_hash,(l,m,"gzip mismatch");res=(*res,gz.stat().st_size);gz.unlink()
            else:res=execute(cmd+[m,str(ref)],out,go_request=l=="go");assert out.read_bytes()==cas,(l,m,"CAS mismatch")
            return res
        # Warm every operation once; then alternate execution order in each round.
        for m,n in tasks:
            for l in selected:once(l,m,n)
        print("WARMUP=PASS",flush=True)
        for repeat in range(repeats):
            order=list(samples);rng.shuffle(order)
            for l,m,n in order:samples[(l,m,n)].append(once(l,m,n))
            print(f"ROUND={repeat+1}/{repeats} VERIFIED=PASS",flush=True)
        for (l,m,n),rows in samples.items():
            median=lambda i:statistics.median(r[i] for r in rows)
            print(f"R605_RESULT LANG={l} TASK={m} WORKERS={n} RUNS={repeats} WALL_MS={median(0):.3f} MIN_MS={min(r[0] for r in rows):.3f} MAX_MS={max(r[0] for r in rows):.3f} CPU_MS={median(1):.3f} PEAK_RSS_KIB={median(2):.0f}"+(f" GZIP_BYTES={median(3):.0f}" if m=="gzip" else "")+" CORRECTNESS=PASS")
        assert reference(root)[0]==manifest
        print("R605_SOURCE_POSTCHECK=PASS")
    print("R605_THERMAL=NOT_MEASURED R605_IO_WAIT=NOT_MEASURED")
    print("R605_SCRATCH_CLEANUP=PASS")
    print("R605A="+("PASS" if set(selected)==set(ALL) else "PARTIAL_PASS"))
    print("APPFORGE_ENGINE_MUTATION=NO USER_DATA_DELETION=NO PRODUCTION_ACTIVATION=NO")
if __name__=="__main__":main()
