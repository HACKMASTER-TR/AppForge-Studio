//! Read-only R605B inventory probe; not a production seal or execution authority.
use sha2::{Digest, Sha256};
use std::{
    ffi::CString,
    fs::{self, File, Metadata, OpenOptions},
    io::{self, Read},
    os::unix::{ffi::OsStrExt, fs::{MetadataExt, OpenOptionsExt}, io::{AsRawFd, FromRawFd}},
    path::{Component, Path, PathBuf},
    sync::atomic::{AtomicBool, Ordering},
};

const LIMIT: usize = 250_000;
static CANCELED: AtomicBool = AtomicBool::new(false);
fn invalid() -> io::Error { io::Error::new(io::ErrorKind::InvalidData, "inventory rejected") }
fn checkpoint() -> io::Result<()> {
    if CANCELED.load(Ordering::Acquire) { Err(io::Error::new(io::ErrorKind::Interrupted, "canceled")) } else { Ok(()) }
}
fn cstring(path: &Path) -> io::Result<CString> {
    CString::new(path.as_os_str().as_bytes()).map_err(|_| invalid())
}
fn fd_path(fd: &File) -> PathBuf { PathBuf::from(format!("/proc/self/fd/{}", fd.as_raw_fd())) }

// All intermediate directory components are opened without following links.
// The root is admitted by the Kotlin candidate/path validator and held by FD.
fn open_dir(root: &File, path: &Path) -> io::Result<File> {
    let mut fd = root.try_clone()?;
    for part in path.components() {
        checkpoint()?;
        let Component::Normal(name) = part else { return Err(invalid()); };
        let name = CString::new(name.as_bytes()).map_err(|_| invalid())?;
        let next = unsafe {
            libc::openat(fd.as_raw_fd(), name.as_ptr(),
                libc::O_RDONLY | libc::O_DIRECTORY | libc::O_NOFOLLOW | libc::O_CLOEXEC)
        };
        if next < 0 { return Err(io::Error::last_os_error()); }
        fd = unsafe { File::from_raw_fd(next) };
    }
    Ok(fd)
}

fn same(a: &Metadata, b: &Metadata) -> bool {
    a.dev() == b.dev() && a.ino() == b.ino() && a.mode() == b.mode() &&
    a.len() == b.len() && a.mtime() == b.mtime() && a.mtime_nsec() == b.mtime_nsec() &&
    a.ctime() == b.ctime() && a.ctime_nsec() == b.ctime_nsec()
}
fn executable(path: &Path) -> io::Result<bool> {
    let p = cstring(path)?;
    // POSIX real-UID access check mirrors Files.isExecutable, including noexec.
    Ok(unsafe { libc::access(p.as_ptr(), libc::X_OK) } == 0)
}
fn permissions(mode: u32) -> String {
    [(0o010,"GROUP_EXECUTE"),(0o040,"GROUP_READ"),(0o020,"GROUP_WRITE"),
     (0o001,"OTHERS_EXECUTE"),(0o004,"OTHERS_READ"),(0o002,"OTHERS_WRITE"),
     (0o100,"OWNER_EXECUTE"),(0o400,"OWNER_READ"),(0o200,"OWNER_WRITE")]
        .into_iter().filter_map(|(bit,n)| if mode & bit != 0 { Some(n) } else { None })
        .collect::<Vec<_>>().join(",")
}
fn hex(bytes: &[u8]) -> String {
    const HEX:&[u8;16]=b"0123456789abcdef";
    let mut out=String::with_capacity(bytes.len()*2);
    for &b in bytes { out.push(HEX[(b>>4) as usize] as char); out.push(HEX[(b&15) as usize] as char); }
    out
}
fn collect(root: &File) -> io::Result<Vec<String>> {
    let mut paths = vec![String::new()];
    let mut pending = vec![PathBuf::new()];
    while let Some(dir) = pending.pop() {
        checkpoint()?;
        let fd = open_dir(root, &dir)?;
        for child in fs::read_dir(fd_path(&fd))? {
            checkpoint()?;
            let child = child?;
            if paths.len() >= LIMIT { return Err(invalid()); }
            let name = child.file_name();
            let relative = dir.join(name);
            let key = relative.to_str().ok_or_else(invalid)?.to_owned();
            let kind = child.file_type()?;
            if kind.is_dir() { pending.push(relative); }
            else if !kind.is_file() && !kind.is_symlink() { return Err(invalid()); }
            paths.push(key);
        }
    }
    // Java/Kotlin String ordering is UTF-16 code-unit order, not UTF-8 byte order.
    paths.sort_unstable_by(|a,b| a.encode_utf16().cmp(b.encode_utf16()));
    Ok(paths)
}

struct InventoryEntry {
    mask: u16, hash_ns: u64, relative: String, kind: &'static str, size: u64, digest: String, executable: bool, permissions: String,
}
impl InventoryEntry {
    fn row(&self) -> String {
        format!("{}\tEntry(kind={}, size={}, digest={}, executable={}, permissions={})",
            self.relative,self.kind,self.size,self.digest,self.executable,self.permissions)
    }
}
fn inspect(root: &File, paths: &[String]) -> io::Result<Vec<InventoryEntry>> {
    let mut out = Vec::with_capacity(paths.len());
    let mut cached: Option<(PathBuf,File)> = None;
    let mut buffer = vec![0u8; 65_536];
    for relative in paths {
        checkpoint()?;
        let rel = Path::new(relative);
        let full = if relative.is_empty() { fd_path(root).join(".") } else {
            let parent = rel.parent().ok_or_else(invalid)?;
            if cached.as_ref().map(|p|p.0.as_path()) != Some(parent) {
                cached = Some((parent.to_path_buf(),open_dir(root,parent)?));
            }
            fd_path(&cached.as_ref().ok_or_else(invalid)?.1).join(rel.file_name().ok_or_else(invalid)?)
        };
        let before = fs::symlink_metadata(&full)?;
        let kind = before.file_type();
        let mut hash_ns=0u64;
        let (ty,size,digest,exec,perm) = if kind.is_symlink() {
            let target = fs::read_link(&full)?;
            ("link",0,target.to_str().ok_or_else(invalid)?.to_owned(),false,String::new())
        } else if kind.is_dir() {
            ("directory",0,String::new(),executable(&full)?,permissions(before.mode()))
        } else if kind.is_file() {
            let started=std::time::Instant::now();
            let mut f = OpenOptions::new().read(true)
                .custom_flags(libc::O_NOFOLLOW | libc::O_CLOEXEC | libc::O_NONBLOCK).open(&full)?;
            let opened=f.metadata()?;
            if !opened.is_file() || !same(&before,&opened) { return Err(invalid()); }
            let mut hash=Sha256::new();
            let mut bytes=0u64;
            loop {
                checkpoint()?;
                let n=match f.read(&mut buffer) {
                    Err(e) if e.kind()==io::ErrorKind::Interrupted => continue,
                    other=>other?,
                };
                if n==0 { break; }
                bytes=bytes.checked_add(n as u64).ok_or_else(invalid)?;
                hash.update(&buffer[..n]);
            }
            if bytes!=before.len() || !same(&before,&f.metadata()?) { return Err(invalid()); }
            let digest=hex(&hash.finalize());
            hash_ns=started.elapsed().as_nanos().try_into().map_err(|_|invalid())?;
            ("file",bytes,digest,executable(&full)?,permissions(before.mode()))
        } else { return Err(invalid()); };
        if !same(&before,&fs::symlink_metadata(&full)?) { return Err(invalid()); }
        // Exact existing RuntimeGenerationStore.Entry.toString() representation.
        out.push(InventoryEntry { mask: if kind.is_symlink() {0} else {(before.mode() & 0o777) as u16}, hash_ns,relative:relative.clone(),kind:ty,size,digest,executable:exec,permissions:perm });
    }
    Ok(out)
}
fn entries(root: &Path, workers: usize) -> io::Result<(Vec<Vec<InventoryEntry>>,File,Metadata)> {
    if !matches!(workers,1|2|4|8) || !root.is_absolute() { return Err(invalid()); }
    checkpoint()?;
    let fd=OpenOptions::new().read(true).custom_flags(libc::O_DIRECTORY|libc::O_NOFOLLOW|libc::O_CLOEXEC).open(root)?;
    let identity=fd.metadata()?;
    let paths=collect(&fd)?;
    let count=paths.len();
    let chunk=(count+workers-1)/workers;
    let rows=std::thread::scope(|scope| {
        let mut handles=Vec::new();
        for part in paths.chunks(chunk) {
            let fd=&fd;
            handles.push(scope.spawn(move || inspect(fd,part)));
        }
        let mut result=Vec::new();
        let mut failure=None;
        for h in handles {
            match h.join() {
                Ok(Ok(rows))=>result.push(rows),
                Ok(Err(e))=>{if failure.is_none(){failure=Some(e);}},
                Err(_)=>{if failure.is_none(){failure=Some(invalid());}},
            }
        }
        if let Some(e)=failure { Err(e) } else { Ok(result) }
    })?;
    if rows.iter().map(Vec::len).sum::<usize>()!=count || !same(&identity,&fd.metadata()?) || !same(&identity,&fs::symlink_metadata(root)?) {
        return Err(invalid());
    }
    Ok((rows,fd,identity))
}
pub fn inventory(root: &Path, workers: usize) -> io::Result<String> {
    let (rows,fd,identity)=entries(root,workers)?;
    let count=rows.iter().map(Vec::len).sum::<usize>();
    let mut hash=Sha256::new();
    let mut first=true;
    let mut total=0u64;
    let mut checked=0usize;
    for entry in rows.into_iter().flatten() {
        checkpoint()?;
        if !first { hash.update(b"\n"); }
        first=false;
        hash.update(entry.row().as_bytes());
        checked+=1;
        total=total.checked_add(entry.size).ok_or_else(invalid)?;
    }
    if checked!=count || !same(&identity,&fd.metadata()?) || !same(&identity,&fs::symlink_metadata(root)?) {
        return Err(invalid());
    }
    Ok(format!("OK {} {count} {total}",hex(&hash.finalize())))
}

#[no_mangle]
pub extern "C" fn r605b_reset() { CANCELED.store(false,Ordering::Release); }
#[no_mangle]
pub extern "C" fn r605b_cancel() { CANCELED.store(true,Ordering::Release); }
#[no_mangle]
pub unsafe extern "C" fn r605b_scan(root: *const u8, len: usize, workers: u32, out: *mut u8, capacity: usize) -> i32 {
    if root.is_null() || out.is_null() || len==0 || len>4096 || capacity<160 { return 1; }
    let result=std::panic::catch_unwind(|| {
        let bytes=unsafe { std::slice::from_raw_parts(root,len) };
        let path=std::str::from_utf8(bytes).map_err(|_|invalid())?;
        inventory(Path::new(path),workers as usize)
    });
    match result {
        Ok(Ok(value)) if value.len()+1 <= capacity => {
            unsafe { std::ptr::copy_nonoverlapping(value.as_ptr(),out,value.len()); *out.add(value.len())=0; }
            0
        }
        _=>1
    }
}


// R605C: length-framed UTF-8, never split the legacy canonical text on delimiters.
// Every record remains independently subject to the existing JVM seal and topology checks.
const WIRE_LIMIT: usize = 64 * 1024 * 1024;
fn append(out: &mut Vec<u8>, bytes: &[u8]) -> io::Result<()> {
    if out.len().checked_add(bytes.len()).ok_or_else(invalid)? > WIRE_LIMIT { return Err(invalid()); }
    out.try_reserve(bytes.len()).map_err(|_|invalid())?;
    out.extend_from_slice(bytes);
    Ok(())
}
fn string(out: &mut Vec<u8>, value: &str) -> io::Result<()> {
    if value.len()>65536 { return Err(invalid()); }
    append(out,&(value.len() as u32).to_be_bytes())?;
    append(out,value.as_bytes())
}
pub fn inventory_wire(root: &Path, workers: usize) -> io::Result<Vec<u8>> {
    let (rows,fd,identity)=entries(root,workers)?;
    let count=rows.iter().map(Vec::len).sum::<usize>();
    let mut out=Vec::new();
    // Aggregate worker elapsed file-open/read/hash time. Parallel intervals overlap.
    let hash_ns=rows.iter().flatten().try_fold(0u64,|sum,e|sum.checked_add(e.hash_ns)).ok_or_else(invalid)?;
    append(&mut out,b"AFP1")?;
    append(&mut out,&hash_ns.to_be_bytes())?;
    append(&mut out,b"AFI2")?;
    append(&mut out,&(count as u32).to_be_bytes())?;
    for entry in rows.into_iter().flatten() {
        checkpoint()?;
        string(&mut out,&entry.relative)?;
        let kind=match entry.kind {"directory"=>0,"file"=>1,"link"=>2,_=>return Err(invalid())};
        append(&mut out,&[kind])?;
        append(&mut out,&entry.size.to_be_bytes())?;
        string(&mut out,&entry.digest)?;
        append(&mut out,&[u8::from(entry.executable)])?;
        append(&mut out,&entry.mask.to_be_bytes())?;
    }
    checkpoint()?;
    if !same(&identity,&fd.metadata()?) || !same(&identity,&fs::symlink_metadata(root)?) { return Err(invalid()); }
    Ok(out)
}
#[no_mangle]
pub unsafe extern "C" fn r605c_scan_wire(root:*const u8,len:usize,workers:u32,out_len:*mut usize)->*mut u8 {
    if root.is_null() || out_len.is_null() || len==0 || len>4096 {return std::ptr::null_mut();}
    unsafe {*out_len=0;}
    let result=std::panic::catch_unwind(||{
        let path=std::str::from_utf8(unsafe{std::slice::from_raw_parts(root,len)}).map_err(|_|invalid())?;
        inventory_wire(Path::new(path),workers as usize)
    });
    match result {
        Ok(Ok(value))=>{
            let value=value.into_boxed_slice();
            unsafe {*out_len=value.len();}
            Box::into_raw(value) as *mut u8
        }
        _=>std::ptr::null_mut()
    }
}
#[no_mangle]
pub unsafe extern "C" fn r605c_release_wire(ptr:*mut u8,len:usize) {
    if !ptr.is_null() && len>0 && len<=WIRE_LIMIT {
        drop(unsafe{Box::from_raw(std::ptr::slice_from_raw_parts_mut(ptr,len))});
    }
}
