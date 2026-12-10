#!/usr/bin/env python3
"""Explicit-consent, offline Cargo artifact builder for reviewed workspace copies.
Output preparation is separate from app packaging; never downloads or injects JS.
"""
import argparse,hashlib,json,os,pathlib,subprocess,tomllib,shutil,shlex,tempfile,contextlib,sys
TARGETS={'wasm32-unknown-unknown':'wasm','aarch64-linux-android':'elf','x86_64-pc-windows-gnu':'pe'}
def digest(p):
    h=hashlib.sha256()
    with p.open('rb') as f:
        for block in iter(lambda:f.read(131072),b''):h.update(block)
    return h.hexdigest()
def input_files(root):
    ignored={'target','node_modules','.git','.gradle','.expo','.next','appforge-rust'}
    files=[];size=0
    if not (root/'src').is_dir() and not isinstance(tomllib.loads((root/'Cargo.toml').read_text()).get('workspace'),dict):raise ValueError('Rust src directory missing')
    def scan_error(error):raise error
    for current,dirs,names in os.walk(root,followlinks=False,onerror=scan_error):
        current=pathlib.Path(current)
        dirs[:]=[name for name in dirs if name!='.git' and not ((current==root or (current/'Cargo.toml').is_file()) and name in ignored)]
        for name in dirs:
            if (current/name).is_symlink():raise ValueError('Rust source symlink rejected')
        for name in names:
            path=current/name
            if path.is_symlink() or not path.is_file() or not path.resolve().is_relative_to(root):raise ValueError('Unsafe Rust source file/symlink')
            size+=path.stat().st_size;files.append(path)
            if len(files)>20000 or size>512*1024*1024:raise ValueError('Rust source input limit exceeded')
    return files

def source_digest(root):
    h=hashlib.sha256()
    for p in sorted(input_files(root),key=lambda p:p.relative_to(root).as_posix().encode('utf-16-be')):
        h.update(p.relative_to(root).as_posix().encode()+b'\0'+digest(p).encode()+b'\n')
    return h.hexdigest()
def export_wasm(root,result):
    if len(result['artifacts'])!=1 or result['artifacts'][0]['target']!='wasm32-unknown-unknown':raise ValueError('Exactly one WASM artifact required')
    item=result['artifacts'][0];src=root/item['path'];dest=root/'appforge-rust'
    if dest.is_symlink() or dest.exists():raise ValueError('Export directory exists; preserve old artifact and choose a fresh reviewed copy')
    dest.mkdir();shutil.copyfile(src,dest/src.name)
    receipt=dict(schema=2,target=item['target'],sourceSha256=source_digest(root),file=src.name,sha256=item['sha256'])
    with (dest/'artifacts.json').open('w') as f:json.dump(receipt,f);f.flush();os.fsync(f.fileno())
    return receipt

def validate(root):
    if root.is_symlink() or root.resolve()!=root:raise ValueError('Untrusted Rust project path')
    input_files(root)
    if any((root/name).stat().st_size>2*1024*1024 for name in ['Cargo.toml','Cargo.lock']):raise ValueError('Rust manifest/lock limit')
    namespace={'__name__':'appforge_rust_layout','__file__':str(pathlib.Path(__file__).with_name('rust-layout.py'))}
    script=pathlib.Path(namespace['__file__']);exec(compile(script.read_bytes(),str(script),'exec'),namespace)
    layout=namespace['resolve'](root);manifest=layout['manifest'];lock=tomllib.loads((root/'Cargo.lock').read_text())
    local={(m['package']['name'],m['package']['version']) for m in layout['packages'].values()}
    for package in lock.get('package',[]):
        if not package.get('source') and (package.get('name'),package.get('version')) not in local:raise ValueError('Unbound local Cargo package')
    if lock.get('version') not in (3,4):raise ValueError('Unsupported Cargo.lock')
    git_scope={'__name__':'trusted_git','__file__':str(pathlib.Path(__file__).with_name('rust-git.py'))}
    exec(compile(pathlib.Path(git_scope['__file__']).read_bytes(),git_scope['__file__'],'exec'),git_scope)
    git_pins=git_scope['pins'](root,lock);git_sources={p['source'] for p in git_pins}
    allowed={git_scope['source'](p['source'])[0] for p in git_pins}
    for m in layout['packages'].values():
        def check_git(v):
            if isinstance(v,dict):
                if 'git' in v and v['git'] not in allowed:raise ValueError('Unpinned Git dependency')
                for child in v.values():check_git(child)
            elif isinstance(v,list):
                for child in v:check_git(child)
        for section in ('dependencies','build-dependencies','dev-dependencies','target'):check_git(m.get(section,{}))
    for package in lock.get('package',[]):
        source=package.get('source','')
        if source in git_sources:continue
        if source and (source!='registry+https://github.com/rust-lang/crates.io-index' or len(package.get('checksum',''))!=64 or any(c not in '0123456789abcdef' for c in package.get('checksum',''))):
            raise ValueError('Only checksum-locked crates.io or explicit pinned Git bundles supported')
    return manifest

def native_compiler_launcher(prefix,directory,host_linker=None):
    """Host build scripts/proc macros do not receive Cargo target RUSTFLAGS.
    Route every compiler invocation through the same verified private sysroot.
    Keep this launcher outside project inputs and the sealed compiler prefix."""
    rustc=prefix/'bin/rustc'
    if prefix.resolve()!=prefix or rustc.is_symlink() or not rustc.is_file():
        raise ValueError('R509 unverified compiler path')
    launcher=directory/'rustc'
    with launcher.open('x') as f:
        command=shlex.quote(str(rustc))+' --sysroot '+shlex.quote(str(prefix))
        f.write('#!/bin/sh\n')
        if host_linker is not None:
            # Host invocations omit --target or explicitly name Linux.
            # Android/Windows retain their existing cross linker.
            f.write('target=host\nexpect=0\nfor arg in "$@"; do\n'
                ' if [ "$expect" = 1 ]; then target="$arg"; expect=0; continue; fi\n'
                ' case "$arg" in --target) expect=1;; --target=*) target="$arg";; esac\n'
                'done\ncase "$target" in host|aarch64-unknown-linux-gnu|--target=aarch64-unknown-linux-gnu)\n'
                ' exec '+command+' -C '+shlex.quote('linker='+str(host_linker))+' "$@";;\nesac\n')
        f.write('exec '+command+' "$@"\n')
    launcher.chmod(0o700)
    return launcher

# libc6-dev was intentionally excluded from the installed NDK host prefix.
# Use the already pinned archive, without dpkg installation or replacing libc.
HOST_DEV_SHA='9bf6acb8a3433ffe561182517640970d324425fabbbeb54a24d737ba1f3c816b'
HOST_DEV_BYTES=1596264
HOST_DEV_ARCHIVE=pathlib.Path('/opt/appforge-device/apt-snapshot-v1/arm64-20261018T000000Z/archives')/(HOST_DEV_SHA+'.deb')
HOST_TOOLS=pathlib.Path('/opt/appforge-device/ndk-host-v7')

def r512_relocate_libc_script(libs):
    """Relocate only the nonshared archive in the pinned glibc dev script.
    Keep guest libc.so.6 and its dynamic loader references unchanged."""
    script=libs/'libc.so'
    archive=libs/'libc_nonshared.a'
    if libs.resolve()!=libs or any(p.is_symlink() or not p.is_file() or p.resolve()!=p
            for p in (script,archive)):
        raise ValueError('R512_HOST_LIBC_LINK_INPUT_MISSING_OR_UNSAFE')
    if not 0<script.stat().st_size<=16384 or not 8<=archive.stat().st_size<=16*1024*1024:
        raise ValueError('R512_HOST_LIBC_LINK_INPUT_SIZE')
    with archive.open('rb') as f:
        if f.read(8)!=b'!<arch>\n':raise ValueError('R512_HOST_LIBC_ARCHIVE_FORMAT')
    raw=script.read_text(encoding='ascii')
    old='/usr/lib/aarch64-linux-gnu/libc_nonshared.a'
    # Exact standalone token, not a substring in another path or filename.
    import re
    pattern=r'(?<![^\s(])'+re.escape(old)+r'(?=[\s)])'
    if not re.search(r'\bGROUP\s*\(',raw) or len(re.findall(pattern,raw))!=1 or raw.count(old)!=1:
        raise ValueError('R512_HOST_LIBC_SCRIPT_UNEXPECTED')
    if not re.fullmatch(r'/[A-Za-z0-9_./-]+',str(archive)):
        raise ValueError('R512_HOST_LIBC_PATH_UNSAFE')
    updated=re.sub(pattern,lambda _:str(archive),raw)
    # This directory was freshly extracted into the temporary host workspace.
    # Neither the original .deb nor guest /usr are written.
    script.write_text(updated,encoding='ascii')
    print('R512_HOST_LIBC_SCRIPT_RELOCATED=PASS',flush=True)

def prepare_host_linker(work):
    archive=HOST_DEV_ARCHIVE
    if (archive.is_symlink() or archive.resolve()!=archive or not archive.is_file()
            or archive.stat().st_size!=HOST_DEV_BYTES or digest(archive)!=HOST_DEV_SHA):
        raise ValueError('R510_HOST_DEV_ARCHIVE_MISSING_OR_INVALID: '+str(archive))
    # Do not change the installed glibc or APT database. The matching Ubuntu
    # 2.39 development archive is extracted into this disposable workspace.
    dev=work/'linux-dev';dev.mkdir()
    subprocess.run(['/usr/bin/dpkg-deb','-x',str(archive),str(dev)],check=True)
    libs=dev/'usr/lib/aarch64-linux-gnu'
    gcc=HOST_TOOLS/'sysroot/usr/lib/gcc/aarch64-linux-gnu/13'
    clang=HOST_TOOLS/'bin/clang'
    for item in (libs/'Scrt1.o',libs/'crti.o',libs/'crtn.o',libs/'libc.so',
            gcc/'crtbeginS.o',gcc/'crtendS.o',gcc/'libgcc.a',clang,
            pathlib.Path('/usr/lib/llvm-18/bin/ld.lld')):
        if not item.is_file():raise ValueError('R510_HOST_LINK_INPUT_MISSING: '+str(item))
    r512_relocate_libc_script(libs)
    driver=work/'host-cc'
    flags=['--target=aarch64-unknown-linux-gnu','--gcc-install-dir='+str(gcc),
        '--ld-path=/usr/lib/llvm-18/bin/ld.lld','-B'+str(libs),'-L'+str(libs),
        '-L'+str(gcc),'-L/usr/lib/aarch64-linux-gnu',
        '-Wl,-rpath-link,/usr/lib/aarch64-linux-gnu']
    with driver.open('x') as f:
        f.write('#!/bin/sh\nexec '+shlex.quote(str(clang))+' '+shlex.join(flags)+' "$@"\n')
    driver.chmod(0o700)
    return driver

def r511_error_excerpt(raw):
    """Prefer specific errors over environment or long compiler argv dumps."""
    lines=[line.strip() for line in (raw or '').splitlines() if line.strip()]
    selected=[]
    for line in lines:
        if any(token in line for token in ('PATH=', 'LD_LIBRARY_PATH=', 'LC_ALL=', ' = note:  "', ' = note: some arguments')):
            continue
        low=line.lower()
        if any(token in low for token in ('ld.lld: error:', 'clang: error:', 'error:', 'fatal:', 'undefined reference', 'cannot find', 'not found', 'permission denied', 'no such file', 'failed to', 'cannot open')):
            if line[:360] not in selected:selected.append(line[:360])
    if not selected:
        selected=[line[:240] for line in lines if 'PATH=' not in line and 'LC_ALL=' not in line][:3]
    return ' | '.join(selected[:6])[:1600] or 'No compiler diagnostic available'

def verify_host_linker(launcher,work,env):
    # Prove both executable linkage/run and proc-macro dynamic loading
    # before invoking any project Cargo code.
    exe=work/'host-exec'
    macro=work/'libappforge_host_macro.so'
    consumer=work/'macro-consumer'
    commands=[
        ([str(launcher),'--edition=2021','--crate-name','appforge_host_exec','-o',str(exe),'-'],
         'fn main(){println!("HOST_EXEC_42");}'),
        ([str(launcher),'--edition=2021','--crate-name','appforge_host_macro','--crate-type','proc-macro','-o',str(macro),'-'],
         'extern crate proc_macro; use proc_macro::TokenStream; #[proc_macro] pub fn answer(_:TokenStream)->TokenStream{"42".parse().unwrap()}'),
        ([str(launcher),'--edition=2021','--crate-name','appforge_host_consumer','--extern','appforge_host_macro='+str(macro),'-o',str(consumer),'-'],
         'fn main(){println!("{}",appforge_host_macro::answer!());}')]
    for args,source in commands:
        result=subprocess.run(args,input=source,text=True,capture_output=True,env=env)
        if result.returncode:
            stage=exe.name if args==commands[0][0] else macro.name if args==commands[1][0] else consumer.name
            raise ValueError('R510_HOST_LINK_PROBE_FAILED: '+stage+' | '+r511_error_excerpt(result.stderr))
    for binary,expected in ((exe,'HOST_EXEC_42'),(consumer,'42')):
        result=subprocess.run([str(binary)],text=True,capture_output=True,env=env)
        if result.returncode or result.stdout.strip()!=expected:
            raise ValueError('R510_HOST_EXEC_PROBE_FAILED: '+binary.name+' | '+r511_error_excerpt(result.stderr))
    print('R510_HOST_EXEC_AND_PROC_MACRO=PASS',flush=True)

@contextlib.contextmanager
def native_work_directory(args,root,prefix,host_link):
    # Keep the pathname stable for the two Cargo invocations in one reviewed
    # Android preparation. A newly created directory is still required for each
    # invocation. Existing content is never trusted or removed.
    if 'aarch64-linux-android' in args and os.environ.get('APPFORGE_R532_STABLE_NATIVE_PATH')=='1':
        scope=hashlib.sha256((str(root)+'\0'+str(prefix)+'\0'+str(host_link)).encode()).hexdigest()[:32]
        path=pathlib.Path('/tmp')/('appforge-r532-rustc-'+scope)
        try:
            path.mkdir(mode=0o700)
        except FileExistsError:
            pass
        else:
            try:
                yield path
            finally:
                import shutil
                shutil.rmtree(path)
            return
    with tempfile.TemporaryDirectory(prefix='appforge-r509-rustc-',dir='/tmp') as directory:
        yield pathlib.Path(directory)

def native_cargo_run(args,root,env,prefix,host_link=False):
    # Native rootfs /tmp, not the /workspace bind mount used for project files.
    # Temporary files disappear before the caller rechecks the original seal.
    with native_work_directory(args,root,prefix,host_link) as work:
        host_linker=prepare_host_linker(work) if host_link else None
        launcher=native_compiler_launcher(prefix,work,host_linker)
        env=dict(env,RUSTC=str(launcher),RUSTC_WRAPPER='',RUSTC_WORKSPACE_WRAPPER='')
        # No --target here: prove the actual Linux host std can compile using
        # the exact same launcher Cargo will use for host and target crates.
        probe=work/'host.rmeta'
        check=subprocess.run([str(launcher),'--edition=2021','--crate-name','appforge_host_std_probe',
            '--crate-type','lib','--emit=metadata','-o',str(probe),'-'],
            input='pub fn probe() -> usize { std::mem::size_of::<usize>() }\n',
            text=True,capture_output=True,env=env)
        if check.returncode or not probe.is_file() or probe.stat().st_size==0:
            raise ValueError('R509_HOST_STD_PROBE_FAILED: '+r511_error_excerpt(check.stderr))
        print('R509_HOST_STD_PROBE=PASS',flush=True)
        if host_link:verify_host_linker(launcher,work,env)
        return subprocess.run(args,cwd=root,env=env,text=True,stdout=subprocess.PIPE,stderr=subprocess.PIPE)

def build(root,target,prefix,source_consent=False,linker=None,vendor=None,host_link=False):
    if not source_consent:raise ValueError('Explicit source execution consent required (Cargo build.rs/proc macros execute code)')
    validate(root)
    if target not in TARGETS:raise ValueError('Unsupported Rust target')
    if target!='wasm32-unknown-unknown' and (not linker or not pathlib.Path(linker).is_file()):raise ValueError('Verified target linker required')
    if (root/'target').is_symlink() or (root/'target').resolve()!=root/'target':raise ValueError('Unsafe Cargo target directory')
    # Keep the actual project builder consistent with the verified Rust probe.
    # Cargo's child compiler must be resolved to this pinned toolchain.
    env=dict(os.environ,PATH=str(prefix/'bin')+os.pathsep+os.environ.get('PATH',''),CARGO_NET_OFFLINE='true',CARGO_TARGET_DIR=str(root/'target'),RUSTC=str(prefix/'bin/rustc'))
    if target!='wasm32-unknown-unknown':
        # R509: target-only flags must not leak into host build scripts.
        # The launcher supplies sysroot to BOTH host and target invocations;
        # encoded flags retain only target-specific linker/page-size options.
        flags=shlex.split(env.pop('RUSTFLAGS',''))
        if any(flag=='--sysroot' or flag.startswith('--sysroot=') for flag in flags):
            raise ValueError('Unexpected inherited Rust sysroot flag')
        env['CARGO_ENCODED_RUSTFLAGS']='\x1f'.join(flags)
    if linker:env['CARGO_TARGET_'+target.upper().replace('-','_')+'_LINKER']=linker
    layout_scope={'__name__':'appforge_rust_layout','__file__':str(pathlib.Path(__file__).with_name('rust-layout.py'))}
    exec(compile(pathlib.Path(layout_scope['__file__']).read_bytes(),layout_scope['__file__'],'exec'),layout_scope)
    selected=layout_scope['resolve'](root)
    before=digest(root/'Cargo.lock');before_inputs=source_digest(root)
    args=[str(prefix/'bin/cargo'),'build','--frozen','--offline','--release','--target',target,'--message-format=json','--package',selected['manifest']['package']['name']]
    # Source execution is authorized, NOT claimed sandboxed. Caller supplies reviewed disposable copy.
    if vendor is not None:
        if vendor.is_symlink() or not vendor.is_dir():raise ValueError('Invalid Cargo vendor directory')
        args.extend(['--config','source.crates-io.replace-with="appforge-vendor"','--config','source.appforge-vendor.directory='+json.dumps(str(vendor))])
    git_scope={'__name__':'trusted_git','__file__':str(pathlib.Path(__file__).with_name('rust-git.py'))}
    exec(compile(pathlib.Path(git_scope['__file__']).read_bytes(),git_scope['__file__'],'exec'),git_scope)
    args.extend(git_scope['config'](root,vendor))
    if host_link:
        if target!='aarch64-linux-android':raise ValueError('R510 host linker only authorized for Android PyO3')
        p=native_cargo_run(args,root,env,prefix,host_link=True)
    else:
        p=native_cargo_run(args,root,env,prefix) if target!='wasm32-unknown-unknown' else subprocess.run(args,cwd=root,env=env,text=True,stdout=subprocess.PIPE)
    if p.returncode:
        # Cargo JSON diagnostics are on stdout; do not discard the actual failure
        # or dump source spans/rendered snippets into the operation journal.
        errors=[]
        for line in p.stdout.splitlines():
            try:event=json.loads(line)
            except json.JSONDecodeError:continue
            if event.get('reason')=='compiler-message' and event.get('message',{}).get('level')=='error':
                message=event['message'];errors.append(str(message.get('message',''))[:500])
                errors.extend(str(child.get('message',''))[:500] for child in message.get('children',[])[:3] if child.get('level') in ('note','help') and 'PATH=' not in str(child.get('message','')))
        detail=r511_error_excerpt(getattr(p,'stderr','') or '')
        if detail!='No compiler diagnostic available':errors.insert(0,detail)
        raise ValueError('Cargo offline build failed (exit '+str(p.returncode)+'): '+'; '.join(dict.fromkeys(errors))[:1800])
    artifacts=[]
    fresh_count=0;compiled_count=0
    for line in p.stdout.splitlines():
        event=json.loads(line)
        if event.get('reason')!='compiler-artifact':continue
        if event.get('fresh') is True:fresh_count+=1
        elif event.get('fresh') is False:compiled_count+=1
        # Cross builds also emit host proc-macro shared libraries. Only artifacts
        # of the reviewed root manifest can be application outputs.
        if pathlib.Path(event.get('manifest_path','')).absolute()!=selected['directory']/'Cargo.toml':continue
        for value in event.get('filenames',[]):
            f=pathlib.Path(value);f=f if f.is_absolute() else root/f
            if f.suffix not in ('.wasm','.so','.exe','.dll'):continue
            if f.is_symlink() or not f.resolve().is_relative_to(root/'target'/target):raise ValueError('Artifact escapes selected Cargo target')
            data=f.read_bytes();kind=TARGETS[target]
            if kind=='wasm' and data[:8]!=b'\0asm\x01\0\0\0':raise ValueError('Invalid WASM')
            if kind=='elf' and (data[:4]!=b'\x7fELF' or data[4:6]!=b'\x02\x01' or int.from_bytes(data[18:20],'little')!=183):raise ValueError('Expected Android ARM64 ELF')
            if kind=='pe':
                off=int.from_bytes(data[60:64],'little')
                if data[:2]!=b'MZ' or data[off:off+4]!=b'PE\0\0' or data[off+4:off+6]!=b'\x64\x86':raise ValueError('Expected Windows x64 PE')
            artifacts.append(dict(path=str(f.relative_to(root)),sha256=digest(f),bytes=f.stat().st_size,target=target))
    if not artifacts or before!=digest(root/'Cargo.lock') or before_inputs!=source_digest(root):raise ValueError('No supported artifact or Cargo.lock changed')
    print('R531_CARGO_TASKS FRESH='+str(fresh_count)+' COMPILED='+str(compiled_count),file=sys.stderr)
    return dict(state='ARTIFACT_BUILT_NOT_APP_ACCEPTED',artifacts=artifacts,lockSha256=before)
if __name__=='__main__':
    ap=argparse.ArgumentParser();ap.add_argument('project');ap.add_argument('--target',choices=TARGETS,required=True);ap.add_argument('--prefix',default='/opt/appforge-device/rust-1.100.1');ap.add_argument('--vendor');ap.add_argument('--export-wasm',action='store_true');ap.add_argument('--linker');ap.add_argument('--source-execution-consent',action='store_true');a=ap.parse_args()
    root=pathlib.Path(a.project).absolute();result=build(root,a.target,pathlib.Path(a.prefix),a.source_execution_consent,a.linker,pathlib.Path(a.vendor).absolute() if a.vendor else None)
    if a.export_wasm:result['export']=export_wasm(root,result)
    print(json.dumps(result))
