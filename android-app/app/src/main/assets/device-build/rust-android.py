#!/usr/bin/env python3
"""Pinned Android target + explicit source-consent JNI preparation, offline only.
Caller owns disposable runtime/source stages and download/network approval.
"""
import argparse,hashlib,json,os,pathlib,shutil,struct,subprocess,tarfile,tempfile,sys
HERE=pathlib.Path(__file__).parent
# App-shipped trusted bytes; never load project bytecode or Python modules.
def trusted(name):
    scope={'__name__':'appforge_trusted_tool','__file__':str(HERE/name)}
    exec(compile((HERE/name).read_bytes(),str(HERE/name),'exec'),scope)
    return scope

def sha(path):
    h=hashlib.sha256()
    with path.open('rb') as f:
        for b in iter(lambda:f.read(65536),b''):h.update(b)
    return h.hexdigest()

def defined_exports(path):
    if path.is_symlink() or not path.is_file() or path.stat().st_size>64*1024*1024:raise ValueError('Unsafe JNI library')
    b=path.read_bytes()
    if len(b)<64 or b[:6]!=b'\x7fELF\x02\x01' or struct.unpack_from('<HH',b,16)!=(3,183):raise ValueError('Expected ARM64 ELF shared library')
    ph=struct.unpack_from('<Q',b,32)[0];phsize,phcount=struct.unpack_from('<HH',b,54)
    if phsize!=56 or not 1<=phcount<=1024 or ph+phsize*phcount>len(b):raise ValueError('Invalid ELF program headers')
    loads=0
    for i in range(phcount):
        kind,flags,offset,va,pa,fs,ms,align=struct.unpack_from('<IIQQQQQQ',b,ph+i*phsize)
        if kind!=1:continue
        loads+=1
        if align<16384 or align&(align-1) or offset%16384!=va%16384 or offset+fs>len(b) or fs>ms:raise ValueError('Android16 requires 16KiB aligned ELF load segments')
    if not loads:raise ValueError('ELF load segments missing')
    off=struct.unpack_from('<Q',b,40)[0];size,count=struct.unpack_from('<HH',b,58)
    if size!=64 or not 1<=count<=4096 or off+size*count>len(b):raise ValueError('Invalid ELF sections')
    sections=[struct.unpack_from('<IIQQQQIIQQ',b,off+i*size) for i in range(count)]
    names=[];symbols_seen=0
    for section in sections:
        if section[1]!=11:continue
        start,length,link,entry=section[4],section[5],section[6],section[9]
        symbols_seen+=length//24
        if symbols_seen>100000 or entry!=24 or length%entry or start+length>len(b) or link>=count:raise ValueError('Invalid ELF dynsym')
        strings=sections[link]
        if strings[1]!=3 or strings[4]+strings[5]>len(b):raise ValueError('Invalid ELF dynstr')
        table=b[strings[4]:strings[4]+strings[5]]
        for pos in range(start,start+length,entry):
            name,info,other,index,value,sz=struct.unpack_from('<IBBHQQ',b,pos)
            if not index or info>>4 not in (1,2) or info&15!=2 or other&3 not in (0,3):continue
            text=table[name:name+1025]
            if name>=len(table) or b'\0' not in text:raise ValueError('Invalid ELF symbol name or length')
            symbol=text.split(b'\0',1)[0].decode('ascii',errors='strict')
            names.append(symbol)
    return sorted(set(names))

def exports(path):
    names=[symbol for symbol in defined_exports(path) if symbol.startswith('Java_') or symbol=='JNI_OnLoad']
    if not names:raise ValueError('No defined JNI export; C ABI alone is not JNI integration')
    return names

def dynamic_libraries(path):
    defined_exports(path)  # Bound ELF architecture, segment and section validation.
    b=path.read_bytes();off=struct.unpack_from('<Q',b,40)[0];count=struct.unpack_from('<H',b,60)[0]
    sections=[struct.unpack_from('<IIQQQQIIQQ',b,off+i*64) for i in range(count)]
    needed=[];soname=None;examined=0
    for section in sections:
        if section[1]!=6:continue
        start,size,link,width=section[4],section[5],section[6],section[9]
        if width!=16 or size%16 or size//16>4096 or start+size>len(b) or link>=count:raise ValueError('Invalid ELF dynamic table')
        examined+=size//16
        if examined>65536:raise ValueError('Dynamic table operation limit')
        strings=sections[link]
        if strings[1]!=3 or strings[4]+strings[5]>len(b):raise ValueError('Invalid dynamic string table')
        text=b[strings[4]:strings[4]+strings[5]]
        for pos in range(start,start+size,16):
            tag,value=struct.unpack_from('<qQ',b,pos)
            if tag not in (1,14,15,29):continue
            raw=text[value:value+1025]
            if value>=len(text) or b'\0' not in raw:raise ValueError('Invalid ELF dependency name')
            name=raw.split(b'\0',1)[0].decode('ascii')
            if tag in (15,29) and name:raise ValueError('Unreviewed Android RPATH/RUNPATH')
            if tag in (1,14):
                import re
                if not re.fullmatch(r'[A-Za-z0-9_+.-]+\.so',name):raise ValueError('Absolute/unsafe Android dependency name')
                if tag==1:needed.append(name)
                else:
                    if soname is not None:raise ValueError('Duplicate ELF SONAME')
                    soname=name
    return soname,sorted(set(needed))

def config(root):
    p=root/'appforge-rust-android.json'
    if p.is_symlink() or not p.is_file() or p.stat().st_size>4096:raise ValueError('Explicit appforge-rust-android.json required')
    j=json.loads(p.read_text());name=j.get('library','')
    import re
    if j.get('schema')!=1 or j.get('module')!='app' or j.get('minApi')!=26 or not re.fullmatch('[A-Za-z][A-Za-z0-9_]{0,63}',name):raise ValueError('Unsupported JNI binding: app module / ARM64 / API26 required')
    if not ((root/'app/build.gradle').is_file() or (root/'app/build.gradle.kts').is_file()):raise ValueError('Android app Gradle module required')
    return name

def install_target(prefix,cache,base=None,target='aarch64-linux-android'):
    if target not in ('aarch64-linux-android','x86_64-pc-windows-gnu'):raise ValueError('Unsupported native target')
    manifest=json.loads((HERE/('rust-android-target-v1.json' if target=='aarch64-linux-android' else 'rust-windows-target-v1.json')).read_text());a=manifest['artifact']
    if manifest['schema']!=1 or manifest['version']!='1.100.1' or manifest['target']!=target:raise ValueError('Unsupported target manifest')
    archive=cache/a['file']
    if archive.is_symlink() or not archive.is_file() or archive.stat().st_size>128*1024*1024 or sha(archive)!=a['sha256']:raise ValueError('Android Rust target SHA-256 mismatch or cache missing')
    if prefix.is_symlink() or prefix.resolve()!=prefix:raise ValueError('Unsafe Rust prefix')
    if base is not None:
        if prefix.exists() or base.is_symlink() or base.resolve()!=base or not base.is_dir():raise ValueError('Fresh private target prefix required')
        files=list(base.rglob('*'))
        if any(p.is_symlink() or not (p.is_file() or p.is_dir()) for p in files):raise ValueError('Unsafe base compiler files')
        total=sum(p.stat().st_size for p in files if p.is_file())
        if shutil.disk_usage(prefix.parent).free<total+512*1024*1024:raise ValueError('Insufficient private compiler space')
        shutil.copytree(base,prefix)
    version=subprocess.check_output([str(prefix/'bin/rustc'),'--version'],text=True)
    if not version.startswith('rustc 1.100.1 '):raise ValueError('Rust target/compiler version mismatch')
    # Install only in caller's disposable generation; never overlay an active toolchain.
    if (prefix/'lib/rustlib'/target).exists():raise ValueError('Target already present; fresh isolated stage required')
    installer=trusted('install-rust-module.py')
    with tarfile.open(archive,'r:xz') as t:
        members=t.getmembers()
        if len(members)>20000:raise ValueError('Target archive member limit')
        total=sum(m.size for m in members if m.isfile())
        if total>1024*1024*1024 or shutil.disk_usage(prefix).free<total*2+64*1024*1024:raise ValueError('Insufficient target staging space')
    with tempfile.TemporaryDirectory(prefix='rust-android-',dir=prefix.parent) as work:
        installer['extract'](archive,pathlib.Path(work))
        entries=list(pathlib.Path(work).iterdir())
        if len(entries)!=1:raise ValueError('Invalid target archive root')
        subprocess.run(['/bin/sh',str(entries[0]/'install.sh'),'--prefix='+str(prefix),'--disable-ldconfig'],check=True)
    verify_native_target(prefix,target)

def verify_native_target(prefix,target):
    # PRoot can expose the backing executable path through /proc/self/exe.
    # Never infer the sysroot from that path: use the caller's verified private prefix.
    expected=prefix/'lib/rustlib'/target/'lib'
    if expected.resolve()!=expected or not expected.is_dir():
        raise ValueError('R470_TARGET_DIRECTORY_MISSING: '+str(expected))
    libs=list(expected.glob('libstd-*.rlib'))
    if not libs or any(p.is_symlink() or not p.is_file() or p.stat().st_size==0 for p in libs):
        raise ValueError('R470_TARGET_STD_MISSING: '+str(expected))
    rustc=str(prefix/'bin/rustc')
    result=subprocess.check_output([rustc,'--sysroot',str(prefix),'--print','target-libdir','--target',target],text=True).strip()
    target_dir=pathlib.Path(result)
    if not target_dir.is_absolute() or target_dir.resolve()!=expected:
        raise ValueError('R470_TARGET_LIBDIR_MISMATCH: expected='+str(expected)+' reported='+result[:500])
    # A directory listing alone is not proof the compiler can load target std.
    with tempfile.TemporaryDirectory(prefix='rust-std-probe-',dir=prefix.parent) as work:
        output=pathlib.Path(work)/'probe.rmeta'
        subprocess.run([rustc,'--sysroot',str(prefix),'--edition=2021','--crate-name','appforge_std_probe',
            '--crate-type','lib','--target',target,'--emit=metadata','-o',str(output),'-'],
            input='pub fn answer() -> usize { std::mem::size_of::<usize>() }\n',text=True,check=True)
        if not output.is_file() or output.stat().st_size==0:
            raise ValueError('R470_STD_COMPILE_PROBE_MISSING')
    print('R470_NATIVE_SYSROOT=PASS',flush=True)


def probe_linker(path):
    # Fixed app-authored C probe, not source-project code. It must link against
    # the real API26 sysroot and emit a 16KiB-aligned ARM64 shared library.
    with tempfile.TemporaryDirectory(prefix='appforge-ndk-probe-') as name:
        work=pathlib.Path(name);source=work/'probe.c';result=work/'probe.so'
        source.write_text('#include <unistd.h>\nint appforge_ndk_probe(void) { return (int)getpid(); }\n')
        # R53: fixed, app-authored probe only. Capture bounded linker routing
        # proof before the disposable generation is rolled back. The -###
        # driver inspection does NOT execute another linker or user source.
        argv=[str(path),'--target=aarch64-linux-android26','-shared','-fPIC',
              '-Wl,-z,max-page-size=16384','-Wl,-z,common-page-size=16384',
              str(source),'-o',str(result)]
        p=subprocess.run(argv,capture_output=True,timeout=120)
        if p.returncode:
            # R55: distinguish the Rust API26 probe from earlier NDK C/C++ gates.
            print('APPFORGE_R55_FAILED_STAGE=RUST_API26_SHARED',file=sys.stderr)
            print('APPFORGE_R55_PROBE_TARGET=aarch64-linux-android26',file=sys.stderr)
            print('APPFORGE_R53_LINKER_EXIT='+str(p.returncode),file=sys.stderr)
            safe_name=pathlib.Path(path).name
            if safe_name not in ('appforge-rust-api26-crt-absolute-r52',
                                 'appforge-rust-api26-crt-linker-r51',
                                 'appforge-rust-aarch64-linux-android26-clang'):
                safe_name='OTHER'
            print('APPFORGE_R53_LINKER_ENTRY='+safe_name,file=sys.stderr)
            api=pathlib.Path('/opt/appforge-device/android-sdk/ndk/27.1.12297006/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/aarch64-linux-android/26')
            for item in ('crtbegin_so.o','crtend_so.o','libc.so','libdl.so'):
                obj=api/item
                state='PRESENT' if obj.is_file() and not obj.is_symlink() else 'ABSENT'
                print('APPFORGE_R53_API26_'+item+'='+state,file=sys.stderr)
            for item in ('appforge-rust-api26-crt-absolute-r52','appforge-rust-api26-crt-linker-r51'):
                entry=pathlib.Path(path).parent/item
                state='PRESENT' if entry.is_file() and not entry.is_symlink() else 'ABSENT'
                print('APPFORGE_R53_WRAPPER_'+item+'='+state,file=sys.stderr)
            try:
                driver=subprocess.run([argv[0],'-###',*argv[1:]],capture_output=True,timeout=30)
                print('APPFORGE_R53_CLANG_DRIVER_EXIT='+str(driver.returncode),file=sys.stderr)
                # No project/user-provided source: just the fixed C probe.
                lines=driver.stderr.decode('utf-8',errors='replace').splitlines()
                selected=[line for line in lines if any(marker in line for marker in
                          ('ld.lld','crtbegin','crtend','-L','--sysroot','aarch64-linux-android'))]
                for line in selected[-5:]:
                    print('APPFORGE_R53_CLANG_DRIVER='+line[:700],file=sys.stderr)
            except (OSError,subprocess.SubprocessError) as ex:
                print('APPFORGE_R53_CLANG_DRIVER_ERROR='+type(ex).__name__,file=sys.stderr)
            # The input is a fixed app-authored C file, not an untrusted project.
            # Surface bounded compiler diagnostics instead of silently discarding them.
            for line in p.stderr.decode('utf-8',errors='replace').splitlines()[:10]:
                print('APPFORGE_R49_LINKER_STDERR='+line[:220],file=sys.stderr)
            raise ValueError('NDK host cannot link a real ARM64/API26/16KiB library')
        if not result.is_file() or 'appforge_ndk_probe' not in defined_exports(result):
            raise ValueError('NDK host did not emit a validated ARM64/API26/16KiB ELF')
        return dict(target='aarch64-linux-android',minApi=26,elfSha256=sha(result),hostExecution=True,targetExecution=False)

def verified_appforge_arm64_linker(sdk,host,trusted_sdk=pathlib.Path('/opt/appforge-device/android-sdk')):
    """Return the ONLY additional ARM64 candidate: pinned, pretested AppForge NDK.

    Do not accept project-provided paths, PATH fallbacks, x86 host ELF executables,
    alternate NDK versions, unsigned wrappers, or a marker alone as proof.
    The caller MUST also perform a genuine API26/16KiB shared-library link.
    The optional trusted_sdk argument exists solely for isolated unit tests.
    """
    if host not in ('aarch64','arm64') or sdk != trusted_sdk or sdk.is_symlink():
        return None
    version=sdk/'ndk/27.1.12297006'
    prebuilt=version/'toolchains/llvm/prebuilt/linux-x86_64'
    bin_dir=prebuilt/'bin'
    compiler=bin_dir/'clang'
    properties=version/'source.properties'
    ready=sdk.parent/'.expo-arm64-ndk-host-v3'
    for d in (sdk,version,prebuilt,bin_dir):
        if d.is_symlink() or not d.is_dir():return None
    for f in (properties,compiler,ready):
        if f.is_symlink() or not f.is_file():return None
    if not os.access(compiler,os.X_OK):return None
    if properties.stat().st_size>8192 or compiler.stat().st_size>32768:return None
    if ready.stat().st_size>4096:return None
    if not __import__('re').search(r'(?m)^Pkg\.Revision\s*=\s*27\.1\.12297006\s*$',properties.read_text()):
        return None
    wrapper=compiler.read_text()
    if '# APPFORGE_EXPO_ARM64_NDK_CLANG_WRAPPER_V3' not in wrapper:return None
    if '--ld-path=/usr/lib/llvm-18/bin/ld.lld' not in wrapper:return None
    if '-resource-dir=' not in wrapper:return None
    return compiler

def verified_appforge_r50_api26_linker(sdk,host,trusted_sdk=pathlib.Path('/opt/appforge-device/android-sdk')):
    """Accept ONLY a byte-matched, trusted Rust API26 sysroot wrapper.

    The R49 verification of the real clang, NDK version and host marker
    remains mandatory. The final real 16KiB ELF check is still required.
    Unit tests may inject a disposable trusted_sdk; production cannot.
    """
    clang=verified_appforge_arm64_linker(sdk,host,trusted_sdk=trusted_sdk)
    if clang is None:return None
    ndk=sdk/'ndk/27.1.12297006'
    prebuilt=ndk/'toolchains/llvm/prebuilt/linux-x86_64'
    sysroot=prebuilt/'sysroot'
    rust_linker=prebuilt/'bin/appforge-rust-aarch64-linux-android26-clang'
    header=sysroot/'usr/include/unistd.h'
    api_libs=sysroot/'usr/lib/aarch64-linux-android/26'
    if sysroot.is_symlink() or not sysroot.is_dir():return None
    if header.is_symlink() or not header.is_file():return None
    if api_libs.is_symlink() or not api_libs.is_dir():return None
    if rust_linker.is_symlink() or not rust_linker.is_file() or not os.access(rust_linker,os.X_OK):
        return None
    if rust_linker.stat().st_size>4096:return None
    expected=('#!/bin/sh\n'
              '# APPFORGE_R50_RUST_API26_SYSROOT_WRAPPER_V1\n'
              'set -eu\n'
              f'exec "{clang}" --target=aarch64-linux-android26 --sysroot="{sysroot}" "$@"\n')
    if rust_linker.read_text()!=expected:return None
    return rust_linker

def verified_appforge_r51_crt_linker(sdk,host,trusted_sdk=pathlib.Path('/opt/appforge-device/android-sdk')):
    """Require the original pinned R50 Clang chain AND the R51 CRT paths."""
    original=verified_appforge_r50_api26_linker(sdk,host,trusted_sdk=trusted_sdk)
    if original is None:return None
    sysroot=sdk/'ndk/27.1.12297006/toolchains/llvm/prebuilt/linux-x86_64/sysroot'
    crt_dir=sysroot/'usr/lib/aarch64-linux-android/26'
    common_dir=sysroot/'usr/lib/aarch64-linux-android'
    bin_dir=original.parent
    candidate=bin_dir/'appforge-rust-api26-crt-linker-r51'
    for directory in (crt_dir,common_dir):
        if directory.is_symlink() or not directory.is_dir():return None
    for filename in ('crtbegin_so.o','crtend_so.o','libc.so','libdl.so'):
        f=crt_dir/filename
        if f.is_symlink() or not f.is_file():return None
    if candidate.is_symlink() or not candidate.is_file() or not os.access(candidate,os.X_OK):
        return None
    if candidate.stat().st_size>4096:return None
    expected=('#!/bin/sh\n'
              '# APPFORGE_R51_RUST_API26_CRT_WRAPPER_V1\n'
              'set -eu\n'
              f'exec "{original}" -B"{crt_dir}" -L"{crt_dir}" -L"{common_dir}" "$@"\n')
    if candidate.read_text()!=expected:return None
    return candidate

def verified_appforge_r52_crt_linker(sdk,host,trusted_sdk=pathlib.Path('/opt/appforge-device/android-sdk')):
    """Strict authenticated R51 chain plus exact-byte R52 JNI-only wrapper."""
    parent=verified_appforge_r51_crt_linker(sdk,host,trusted_sdk=trusted_sdk)
    if parent is None:return None
    api=sdk/'ndk/27.1.12297006/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/aarch64-linux-android/26'
    common=api.parent
    wrapper=parent.parent/'appforge-rust-api26-crt-absolute-r52'
    if api.is_symlink() or not api.is_dir() or common.is_symlink() or not common.is_dir():return None
    for name in ('crtbegin_so.o','crtend_so.o','libc.so','libdl.so'):
        obj=api/name
        if obj.is_symlink() or not obj.is_file():return None
    if wrapper.is_symlink() or not wrapper.is_file() or not os.access(wrapper,os.X_OK):return None
    if wrapper.stat().st_size>4096:return None
    expected=('#!/bin/sh\n'
              '# APPFORGE_R52_API26_CRT_ABSOLUTE_V1\n'
              'set -eu\n'
              'case " $* " in\n'
              '  *" -shared "*)\n'
              f'    exec "{parent}" -nostartfiles -Wl,-L,"{api}" -Wl,-L,"{common}" -Xlinker "{api / "crtbegin_so.o"}" "$@" -Xlinker "{api / "crtend_so.o"}"\n'
              '    ;;\n'
              f'  *) exec "{parent}" "$@" ;;\n'
              'esac\n')
    if wrapper.read_text()!=expected:return None
    return wrapper

def probe_r543_candidate(prefix):
    """Explicit diagnostic only, NOT a normal linker selector or admission.
    Caller must hold a private verified candidate-generation lease.
    """
    candidate=trusted('r543-ndk30-candidate.py')['verified_linker'](prefix)
    subprocess.run([str(candidate),'--version'],check=True,stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=30)
    proof=probe_linker(candidate)
    if proof.get('minApi')!=26 or not proof.get('hostExecution') or not proof.get('elfSha256'):
        raise ValueError('R543 candidate linker proof incomplete')
    print('APPFORGE_R543_NDK30_API26_REAL_ELF=PASS',file=sys.stderr)
    return str(candidate),proof

def discover_linker(sdk):
    # Existing signed/pinned module installer owns this SDK. Do not use project
    # linker paths, PATH fallback, or assume an x86 executable runs on ARM64.
    import platform,re
    host=platform.machine().lower()
    if host not in ('aarch64','arm64','x86_64','amd64'):raise ValueError('Unsupported Rust NDK host architecture')
    layouts=['linux-aarch64','linux-x86_64'] if host in ('aarch64','arm64') else ['linux-x86_64']
    ndks=sdk/'ndk'
    versions=sorted(ndks.iterdir() if ndks.is_dir() else [],key=lambda p:p.name,reverse=True)
    for version in versions:
        if not re.fullmatch(r'[0-9]+(?:\.[0-9]+){1,3}',version.name):continue
        for layout in layouts:
            path=version/'toolchains/llvm/prebuilt'/layout/'bin/aarch64-linux-android26-clang'
            if path.is_file() and os.access(path,os.X_OK):
                try:
                    subprocess.run([str(path),'--version'],check=True,stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=30)
                    probe_linker(path)
                    return str(path)
                except (OSError,ValueError,subprocess.SubprocessError):continue
    # R49: the real ARM64 AppForge host is installed under the official NDK
    # linux-x86_64 *directory*, whose x86 LLVM programs were replaced by
    # trusted ARM64 host wrappers. There is no aarch64-linux-android26-clang
    # alias. Permit only this exact pinned AppForge SDK and only after its
    # real API26 / 16KiB ELF probe passes; never fall back to PATH.
    candidate=verified_appforge_r52_crt_linker(sdk,host)
    if candidate is not None:
        print('APPFORGE_R49_PINNED_NDK_WRAPPER=VERIFIED',file=sys.stderr)
        print('APPFORGE_R50_PINNED_API26_SYSROOT=VERIFIED',file=sys.stderr)
        print('APPFORGE_R51_API26_CRT_PATHS=VERIFIED',file=sys.stderr)
        print('APPFORGE_R52_CRT_ABSOLUTE=VERIFIED',file=sys.stderr)
        try:
            subprocess.run([str(candidate),'--version'],check=True,
                           stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=30)
            proof=probe_linker(candidate)
            if proof.get('minApi')!=26 or not proof.get('hostExecution') or not proof.get('elfSha256'):
                raise ValueError('R49 linker proof contract incomplete')
            print('APPFORGE_R49_RUST_API26_16K_LINK=PASS',file=sys.stderr)
            print('APPFORGE_R50_RUST_API26_REAL_ELF=PASS',file=sys.stderr)
            print('APPFORGE_R51_RUST_API26_CRT_ELF=PASS',file=sys.stderr)
            print('APPFORGE_R52_RUST_API26_REAL_ELF=PASS',file=sys.stderr)
            return str(candidate)
        except (OSError,ValueError,subprocess.SubprocessError) as error:
            print('APPFORGE_R49_RUST_API26_16K_LINK=FAILED',file=sys.stderr)
            print('APPFORGE_R50_RUST_API26_REAL_ELF=FAILED',file=sys.stderr)
            print('APPFORGE_R51_RUST_API26_CRT_ELF=FAILED',file=sys.stderr)
            print('APPFORGE_R52_RUST_API26_REAL_ELF=FAILED',file=sys.stderr)
            print('APPFORGE_R49_LINKER_ERROR='+type(error).__name__+':'+str(error)[:240],file=sys.stderr)
    else:
        print('APPFORGE_R49_PINNED_NDK_WRAPPER=NOT_VERIFIED',file=sys.stderr)
        print('APPFORGE_R50_PINNED_API26_SYSROOT=NOT_VERIFIED',file=sys.stderr)
        print('APPFORGE_R51_API26_CRT_PATHS=NOT_VERIFIED',file=sys.stderr)
        print('APPFORGE_R52_CRT_ABSOLUTE=NOT_VERIFIED',file=sys.stderr)
    raise ValueError('Verified Android ARM64 API26 NDK linker missing or incompatible with Linux host; no fallback')

def select_linker(sdk,candidate=False):
    """Only a caller with a verified candidate-generation lease may request r30.
    Receipt bytes alone do not authenticate a root: Kotlin also checks the
    signed extension and full generation seal before launching this route.
    No fallback if the requested compiler fails.
    """
    if not candidate:
        return discover_linker(sdk)
    import platform
    if platform.machine().lower() not in ('aarch64','arm64') or sdk!=pathlib.Path('/opt/appforge-device/android-sdk'):
        raise ValueError('R545_NDK30_CANDIDATE_HOST_OR_SDK')
    root=sdk.parent
    marker=root/'isolated-v3/r545-ndk30-signature.txt'
    expected='01a5c54d95b3c1f3a8f14d25b069c1cfa08dba5e5d184babd0f2729131fae99c\n'
    if marker.resolve()!=marker or not marker.is_file() or marker.stat().st_size!=65 or marker.read_text()!=expected:
        raise ValueError('R545_NDK30_CANDIDATE_RECEIPT_REQUIRED')
    linker,proof=probe_r543_candidate(root/'r543-ndk30')
    if not proof.get('hostExecution') or proof.get('target')!='aarch64-linux-android' or proof.get('minApi')!=26:
        raise ValueError('R545_NDK30_CANDIDATE_PROBE_REQUIRED')
    print('R545_NDK30_LINKER_SELECTED=PASS',file=sys.stderr,flush=True)
    return linker

def prepare(root,prefix,linker,vendor,export):
    builder=trusted('rust-project.py');builder['validate'](root);name=config(root)
    os.environ['RUSTFLAGS']='-C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,common-page-size=16384'
    result=builder['build'](root,'aarch64-linux-android',prefix,True,linker,vendor)
    items=[a for a in result['artifacts'] if pathlib.Path(a['path']).name=='lib'+name+'.so']
    if len(result['artifacts'])!=1 or len(items)!=1:raise ValueError('Exactly the declared JNI shared library required')
    item=items[0];artifact=root/item['path'];symbols=exports(artifact)
    if export:
        dest=root/'appforge-rust'
        if dest.exists() or dest.is_symlink():raise ValueError('Preserve previous/foreign export; use fresh private copy')
        dest.mkdir();shutil.copyfile(artifact,dest/artifact.name)
        j=dict(schema=2,target='aarch64-linux-android',minApi=26,module='app',sourceSha256=builder['source_digest'](root),file=artifact.name,sha256=sha(artifact),jniExports=symbols)
        with (dest/'artifacts.json').open('w') as f:json.dump(j,f);f.flush();os.fsync(f.fileno())
    result['jniExports']=symbols
    return result

if __name__=='__main__':
    ap=argparse.ArgumentParser();ap.add_argument('project',nargs='?');ap.add_argument('--prefix',default='/opt/appforge-device/rust-1.100.1');ap.add_argument('--cache');ap.add_argument('--probe-linker',action='store_true');ap.add_argument('--r545-candidate',action='store_true');ap.add_argument('--base-prefix');ap.add_argument('--prepare-target',action='store_true');ap.add_argument('--check-project',action='store_true');ap.add_argument('--linker');ap.add_argument('--sdk',default='/opt/appforge-device/android-sdk');ap.add_argument('--vendor');ap.add_argument('--export',action='store_true');ap.add_argument('--source-execution-consent',action='store_true');a=ap.parse_args()
    prefix=pathlib.Path(a.prefix).absolute()
    if a.r545_candidate and a.linker:
        raise ValueError('R545_NDK30_EXPLICIT_LINKER_FORBIDDEN')
    if a.probe_linker:
        linker=select_linker(pathlib.Path(a.sdk),a.r545_candidate);print(json.dumps(dict(linker=linker,**probe_linker(linker))))
    elif a.prepare_target:install_target(prefix,pathlib.Path(a.cache),pathlib.Path(a.base_prefix).absolute() if a.base_prefix else None);print('ANDROID_RUST_TARGET_STAGED_NOT_READY')
    elif a.check_project:
        root=pathlib.Path(a.project).absolute();trusted('rust-project.py')['validate'](root);config(root);print('EXPLICIT_JNI_PROJECT_VALIDATED_NO_CODE_EXECUTION')
    else:
        if not a.source_execution_consent:raise ValueError('Explicit source execution consent required')
        root=pathlib.Path(a.project).absolute();print(json.dumps(prepare(root,prefix,a.linker or select_linker(pathlib.Path(a.sdk),a.r545_candidate),pathlib.Path(a.vendor).absolute() if a.vendor else None,a.export)))
