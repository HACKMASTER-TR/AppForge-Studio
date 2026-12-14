package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R549ToolProjectionTest {
    @Test fun twoRootsShareOneObjectButRestorePrivateCopies(){
        val outer=Files.createTempDirectory("r549-tools").toFile()
        try{
            val cas=File(outer,"cas").apply{mkdir()}
            fun root(name:String)=File(outer,name).apply{mkdir()}
            val first=root("first");val second=root("second")
            val rel="opt/appforge-device/jdk-17/lib/shared.jar"
            val data=ByteArray(1024*1024){(it%251).toByte()}
            for(r in listOf(first,second))File(r,rel).apply{parentFile!!.mkdirs();writeBytes(data)}
            val original=RuntimeGenerationStore(first).treeDigest(RuntimeGenerationStore(first).snapshot())
            assertEquals(data.size.toLong(),R549ToolProjection.compact(first,cas,emptySet()).newBytes)
            assertEquals(0L,R549ToolProjection.compact(second,cas,emptySet()).newBytes)
            assertEquals(1,cas.listFiles()!!.size)
            assertFalse(File(first,rel).exists())
            assertEquals(original,R549ToolProjection.verify(first,cas,RuntimeGenerationStore(first).snapshot())!!.original)
            assertEquals(1,R549ToolProjection.restore(first,cas).files)
            assertArrayEquals(data,File(first,rel).readBytes())
            assertFalse(Files.isSameFile(File(first,rel).toPath(),cas.listFiles()!!.single().toPath()))
            File(first,rel).writeText("changed")
            assertEquals(1,R549ToolProjection.restore(second,cas).files)
            assertArrayEquals(data,File(second,rel).readBytes())
        }finally{outer.deleteRecursively()}
    }
    @Test fun protectedAndWritablePathsRemainOnDisk(){
        val outer=Files.createTempDirectory("r549-tools-protected").toFile()
        try{
            val cas=File(outer,"cas").apply{mkdir()}
            val root=File(outer,"root").apply{mkdir()}
            val protected="opt/appforge-device/jdk-17/bin/java"
            val state="root/.gradle-appforge/caches/9.4.1/transforms/x"
            for(rel in listOf(protected,state))File(root,rel).apply{parentFile!!.mkdirs();writeBytes(ByteArray(1024*1024))}
            assertEquals(0,R549ToolProjection.compact(root,cas,setOf(protected)).files)
            assertTrue(File(root,protected).isFile && File(root,state).isFile)
        }finally{outer.deleteRecursively()}
    }
    @Test fun symbolicWitnessAndCanonicalTargetRemainPrivate(){
        val outer=Files.createTempDirectory("r549-tools-alias").toFile()
        try{
            val cas=File(outer,"cas").apply{mkdir()}
            val root=File(outer,"root").apply{mkdir()}
            val rel="opt/appforge-device/jdk-17/lib/modules"
            val payload=File(root,rel).apply{parentFile!!.mkdirs();writeBytes(ByteArray(1024*1024))}
            val witness="opt/appforge-device/jdk-17/bin/java"
            val link=File(root,witness).apply{parentFile!!.mkdirs()}
            Files.createSymbolicLink(link.toPath(),java.nio.file.Paths.get("../lib/modules"))
            assertEquals(0,R549ToolProjection.compact(root,cas,setOf(witness)).files)
            assertTrue(payload.isFile && Files.isSymbolicLink(link.toPath()))
            assertTrue(cas.listFiles()!!.isEmpty())
        }finally{outer.deleteRecursively()}
    }
    @Test fun boundedCompressionAndSmallObjectsRestoreExactBytes(){
        val outer=Files.createTempDirectory("r549-compress").toFile()
        try{
            val cas=File(outer,"cas").apply{mkdir()}
            val root=File(outer,"root").apply{mkdir()}
            val large="opt/appforge-device/jdk-17/lib/modules"
            val small="opt/appforge-device/jdk-17/lib/small.jar"
            val data=ByteArray(1024*1024){(it%7).toByte()}
            val little=ByteArray(128*1024){(it%31).toByte()}
            File(root,large).apply{parentFile!!.mkdirs();writeBytes(data)}
            File(root,small).writeBytes(little)
            val r=R549ToolProjection.compact(root,cas,emptySet())
            assertEquals(2,r.files)
            assertTrue(r.newBytes<r.logicalBytes)
            assertEquals(2,R549ToolProjection.restore(root,cas).files)
            assertArrayEquals(data,File(root,large).readBytes())
            assertArrayEquals(little,File(root,small).readBytes())
        }finally{outer.deleteRecursively()}
    }
    @Test fun smallerReviewedPayloadsShareWithoutAdmittingWritableStateOrAliases(){
        val outer=Files.createTempDirectory("r553-small-objects").toFile()
        try{
            val cas=File(outer,"cas").apply{mkdir()}
            val first=File(outer,"first").apply{mkdir()}
            val second=File(outer,"second").apply{mkdir()}
            val rel="opt/appforge-device/jdk-17/lib/small.jar"
            val locale="usr/share/locale/en/LC_MESSAGES/example.mo"
            val data=ByteArray(48*1024){(it%251).toByte()}
            for(root in listOf(first,second)){
                fun put(path:String)=File(root,path).apply{parentFile!!.mkdirs();writeBytes(data)}
                put(rel);put(locale)
                val alias=put("opt/appforge-device/jdk-17/lib/alias.jar")
                Files.createLink(File(root,"opt/appforge-device/jdk-17/lib/hard.jar").toPath(),alias.toPath())
                val target=put("opt/appforge-device/jdk-17/other/protected.jar")
                Files.createSymbolicLink(File(root,"tool-directory-alias").toPath(),
                    java.nio.file.Paths.get("/opt/appforge-device/jdk-17/other"))
                val executable=put("opt/appforge-device/jdk-17/bin/small")
                assertTrue(executable.setExecutable(true))
                val state=put("root/.gradle-appforge/caches/9.4.1/transforms/x")
                val tooSmall=File(root,"opt/appforge-device/jdk-17/lib/tiny.jar").apply{writeBytes(ByteArray(2*1024))}
                val report=R549ToolProjection.compact(root,cas,emptySet())
                assertEquals(2,report.files)
                assertFalse(File(root,rel).exists());assertFalse(File(root,locale).exists())
                assertTrue(alias.isFile && target.isFile && executable.isFile && state.isFile && tooSmall.isFile)
                assertTrue(Files.isSameFile(alias.toPath(),File(root,"opt/appforge-device/jdk-17/lib/hard.jar").toPath()))
            }
            assertEquals(1,cas.listFiles()!!.size)
            for(root in listOf(first,second)){
                assertEquals(2,R549ToolProjection.restore(root,cas).files)
                assertArrayEquals(data,File(root,rel).readBytes())
                assertArrayEquals(data,File(root,locale).readBytes())
                assertFalse(Files.isSameFile(File(root,rel).toPath(),cas.listFiles()!!.single().toPath()))
            }
        }finally{outer.deleteRecursively()}
    }
    @Test fun aptDigestNamedPayloadAllowedButDpkgStateForbidden(){
        val sha="a".repeat(64)
        val e=RuntimeGenerationStore.Entry("file",1024L*1024,sha,false,"OWNER_READ")
        val prefix="opt/appforge-device/apt-snapshot-v1/arm64-"+AptModuleLocks.SNAPSHOT+"/archives/"
        assertTrue(R549ToolProjection.eligible(prefix+sha+".deb",e))
        assertFalse(R549ToolProjection.eligible(prefix+"b".repeat(64)+".deb",e))
        assertFalse(R549ToolProjection.eligible("var/lib/dpkg/status",e))
    }
    @Test fun ubuntuStaticPayloadsShareBytesButKeepPackageStateAndAliases(){
        val outer=Files.createTempDirectory("r549-ubuntu").toFile()
        try{
            val cas=File(outer,"cas").apply{mkdir()}
            val first=File(outer,"first").apply{mkdir()}
            val second=File(outer,"second").apply{mkdir()}
            val rel="usr/lib/aarch64-linux-gnu/libexample.a"
            val data=ByteArray(256*1024){(it%31).toByte()}
            for(root in listOf(first,second)){
                fun put(path:String)=File(root,path).apply{parentFile!!.mkdirs();writeBytes(data)}
                put(rel)
                val alias=put("usr/lib/aarch64-linux-gnu/libalias.a")
                Files.createLink(File(root,"usr/lib/aarch64-linux-gnu/libhard.a").toPath(),alias.toPath())
                val linked=put("usr/lib/aarch64-linux-gnu/libsymbol.a")
                Files.createSymbolicLink(File(root,"usr/lib/aarch64-linux-gnu/liblink.a").toPath(),
                    java.nio.file.Paths.get("/usr/lib/aarch64-linux-gnu/libsymbol.a"))
                put("var/lib/dpkg/status");put("usr/lib/aarch64-linux-gnu/libexample.so")
                assertTrue(linked.isFile)
            }
            val a=R549ToolProjection.compact(first,cas,emptySet())
            val b=R549ToolProjection.compact(second,cas,emptySet())
            assertEquals(1,a.ubuntuFiles);assertEquals(data.size.toLong(),a.ubuntuLogicalBytes)
            assertEquals(1,b.ubuntuFiles);assertEquals(0L,b.newBytes)
            assertEquals(1,cas.listFiles()!!.size)
            for(root in listOf(first,second)){
                assertFalse(File(root,rel).exists())
                assertTrue(File(root,"var/lib/dpkg/status").isFile)
                assertTrue(File(root,"usr/lib/aarch64-linux-gnu/libexample.so").isFile)
                assertTrue(File(root,"usr/lib/aarch64-linux-gnu/libsymbol.a").isFile)
                assertTrue(Files.isSameFile(File(root,"usr/lib/aarch64-linux-gnu/libhard.a").toPath(),
                    File(root,"usr/lib/aarch64-linux-gnu/libalias.a").toPath()))
                assertEquals(1,R549ToolProjection.restore(root,cas).ubuntuFiles)
                assertArrayEquals(data,File(root,rel).readBytes())
            }
            File(first,rel).writeText("private mutation")
            assertArrayEquals(data,File(second,rel).readBytes())
        }finally{outer.deleteRecursively()}
    }
    @Test fun npmContentSharesAcrossThreeCacheNamespacesWithoutSharingWritableIndex(){
        val outer=Files.createTempDirectory("r555-npm").toFile()
        try{
            val cas=File(outer,"cas").apply{mkdir()}
            val payload=ByteArray(128*1024){(it%251).toByte()}
            val sha512=R525Digest.hex(java.security.MessageDigest.getInstance("SHA-512").digest(payload))
            val suffix="/_cacache/content-v2/sha512/"+sha512.take(2)+"/"+sha512.substring(2,4)+"/"+sha512.substring(4)
            val prefixes=listOf("npm-cache-v1","npm-cache-expo54-v1","r545-expo-candidate/npm-cache")
            val roots=prefixes.mapIndexed{n,prefix->
                val root=File(outer,"root-"+n).apply{mkdir()}
                val base="opt/appforge-device/"+prefix
                val relative=base+suffix
                val data=File(root,relative).apply{parentFile!!.mkdirs();writeBytes(payload)}
                val index=File(root,base+"/_cacache/index-v5/entry").apply{parentFile!!.mkdirs();writeBytes(payload)}
                val report=R549ToolProjection.compact(root,cas,emptySet())
                assertEquals(1,report.npmFiles)
                assertEquals(payload.size.toLong(),report.npmLogicalBytes)
                if(n>0)assertEquals(0L,report.newBytes)
                assertFalse(data.exists());assertTrue(index.isFile)
                root to relative
            }
            assertEquals(1,cas.listFiles()!!.size)
            for((root,relative) in roots){
                assertEquals(1,R549ToolProjection.restore(root,cas).npmFiles)
                assertArrayEquals(payload,File(root,relative).readBytes())
                assertFalse(Files.isSameFile(File(root,relative).toPath(),cas.listFiles()!!.single().toPath()))
            }
            File(roots.first().first,roots.first().second).writeText("private mutation")
            assertArrayEquals(payload,File(roots.last().first,roots.last().second).readBytes())
        }finally{outer.deleteRecursively()}
    }
    @Test fun badNpmContentAddressFailsBeforeProjection(){
        val outer=Files.createTempDirectory("r555-npm-bad").toFile()
        try{
            val cas=File(outer,"cas").apply{mkdir()}
            val root=File(outer,"root").apply{mkdir()}
            val relative="opt/appforge-device/npm-cache-v1/_cacache/content-v2/sha512/aa/aa/"+"a".repeat(124)
            val file=File(root,relative).apply{parentFile!!.mkdirs();writeBytes(ByteArray(128*1024))}
            assertThrows(IllegalArgumentException::class.java){R549ToolProjection.compact(root,cas,emptySet())}
            assertTrue(file.isFile)
            assertTrue(cas.listFiles()!!.isEmpty())
            assertNull(R549ToolProjection.read(root))
        }finally{outer.deleteRecursively()}
    }
    @Test fun ubuntuHeadersAndIndependentVersionedLibrariesShareButRuntimeAliasesStayPrivate(){
        val outer=Files.createTempDirectory("r555-ubuntu-payload").toFile()
        try{
            val cas=File(outer,"cas").apply{mkdir()}
            val header="usr/include/example/shared.h"
            val library="usr/lib/aarch64-linux-gnu/libexample.so.1.2"
            val linked="usr/lib/aarch64-linux-gnu/liblinked.so.1"
            val llvm="usr/lib/llvm-20/lib/libExample.a"
            val payload=ByteArray(128*1024){(it%251).toByte()}
            val headerBytes=ByteArray(8192){(it%31).toByte()}
            val roots=(1..2).map{n->
                val root=File(outer,"root-"+n).apply{mkdir()}
                fun put(path:String,data:ByteArray=payload)=File(root,path).apply{parentFile!!.mkdirs();writeBytes(data)}
                put(header,headerBytes);put(library);put(llvm)
                val target=put(linked)
                Files.createSymbolicLink(File(root,"usr/lib/aarch64-linux-gnu/liblinked.so").toPath(),
                    java.nio.file.Paths.get("liblinked.so.1"))
                val config=put("etc/example.conf")
                val db=put("var/lib/dpkg/status")
                val executable=put("usr/lib/aarch64-linux-gnu/libexecutable.so.1")
                assertTrue(executable.setExecutable(true))
                val witness=put("usr/lib/aarch64-linux-gnu/libwitness.so.1")
                val report=R549ToolProjection.compact(root,cas,setOf(witness.relativeTo(root).invariantSeparatorsPath))
                assertEquals(3,report.ubuntuFiles)
                assertTrue(target.isFile && config.isFile && db.isFile && executable.isFile && witness.isFile)
                if(n==2)assertEquals(0L,report.newBytes)
                root
            }
            assertEquals(2,cas.listFiles()!!.size)
            for(root in roots){
                assertEquals(3,R549ToolProjection.restore(root,cas).ubuntuFiles)
                assertArrayEquals(headerBytes,File(root,header).readBytes())
                assertArrayEquals(payload,File(root,library).readBytes())
                assertArrayEquals(payload,File(root,llvm).readBytes())
            }
            File(roots[0],library).writeText("private mutation")
            assertArrayEquals(payload,File(roots[1],library).readBytes())
        }finally{outer.deleteRecursively()}
    }
    @Test fun wheelCachePayloadsShareAndRestoreWithoutChangingPrivateOriginMetadata(){
        val outer=Files.createTempDirectory("r555-python-wheels").toFile()
        try{
            val cas=File(outer,"cas").apply{mkdir()}
            val prefix="root/.cache/pip/wheels/aa/bb/cc/"+"d".repeat(56)+"/"
            val relative=prefix+"example-1.0-py3-none-any.whl"
            val bytes=java.io.ByteArrayOutputStream().also{out->
                java.util.zip.ZipOutputStream(out).use{zip->
                    for((name,data) in linkedMapOf(
                        "example.py" to kotlin.random.Random(42).nextBytes(16384),
                        "example-1.0.dist-info/WHEEL" to "Wheel-Version: 1.0\n".toByteArray(),
                        "example-1.0.dist-info/METADATA" to "Name: example\nVersion: 1.0\n".toByteArray(),
                        "example-1.0.dist-info/RECORD" to "example.py,,\n".toByteArray())){
                        zip.putNextEntry(java.util.zip.ZipEntry(name));zip.write(data);zip.closeEntry()
                    }
                }
            }.toByteArray()
            val roots=(1..2).map{n->
                val root=File(outer,"root-"+n).apply{mkdir()}
                val wheel=File(root,relative).apply{parentFile!!.mkdirs();writeBytes(bytes)}
                val origin=File(root,prefix+"origin.json").apply{writeText("private metadata")}
                val report=R549ToolProjection.compact(root,cas,emptySet())
                assertEquals(1,report.wheelFiles)
                assertEquals(bytes.size.toLong(),report.wheelLogicalBytes)
                if(n==2)assertEquals(0L,report.newBytes)
                assertFalse(wheel.exists());assertTrue(origin.isFile)
                root
            }
            assertEquals(1,cas.listFiles()!!.size)
            for(root in roots){
                assertEquals(1,R549ToolProjection.restore(root,cas).wheelFiles)
                assertArrayEquals(bytes,File(root,relative).readBytes())
                assertFalse(Files.isSameFile(File(root,relative).toPath(),cas.listFiles()!!.single().toPath()))
            }
            File(roots[0],relative).writeText("private mutation")
            assertArrayEquals(bytes,File(roots[1],relative).readBytes())
        }finally{outer.deleteRecursively()}
    }
    @Test fun malformedWheelIsRejectedBeforeProjection(){
        val outer=Files.createTempDirectory("r555-wheel-bad").toFile()
        try{
            val cas=File(outer,"cas").apply{mkdir()}
            val root=File(outer,"root").apply{mkdir()}
            val relative="root/.cache/pip/wheels/aa/bb/cc/"+"d".repeat(56)+"/bad-1.0-py3-none-any.whl"
            val wheel=File(root,relative).apply{parentFile!!.mkdirs();writeBytes(ByteArray(8192))}
            assertTrue(runCatching{R549ToolProjection.compact(root,cas,emptySet())}.isFailure)
            assertTrue(wheel.isFile);assertNull(R549ToolProjection.read(root));assertTrue(cas.listFiles()!!.isEmpty())
        }finally{outer.deleteRecursively()}
    }
    @Test fun smallRustSysrootLibrariesShareWithoutSharingCargoState(){
        val outer=Files.createTempDirectory("r555-rust-sysroot").toFile()
        try{
            val cas=File(outer,"cas").apply{mkdir()}
            val prefix="opt/appforge-device/rust-1.100.1/lib/rustlib/"
            val rel=prefix+"aarch64-unknown-linux-gnu/lib/libexample-abcd.rlib"
            val other=prefix+"wasm32-unknown-unknown/lib/libexample-abcd.rmeta"
            val bytes=ByteArray(8192){(it%251).toByte()}
            val roots=(1..2).map{n->
                val root=File(outer,"root-"+n).apply{mkdir()}
                fun put(path:String)=File(root,path).apply{parentFile!!.mkdirs();writeBytes(bytes)}
                val lib=put(rel);val meta=put(other)
                val index=put("root/.cargo/registry/index/state")
                val crate=put("root/.cargo/registry/cache/index/example-1.0.crate")
                val output=put("workspace/target/release/libexample.rlib")
                val witness=put(prefix+"aarch64-unknown-linux-gnu/lib/libwitness.rlib")
                val report=R549ToolProjection.compact(root,cas,setOf(witness.relativeTo(root).invariantSeparatorsPath))
                assertEquals(2,report.rustFiles)
                assertEquals(16384L,report.rustLogicalBytes)
                if(n==2)assertEquals(0L,report.newBytes)
                assertFalse(lib.exists());assertFalse(meta.exists())
                assertTrue(index.isFile && crate.isFile && output.isFile && witness.isFile)
                root
            }
            assertEquals(1,cas.listFiles()!!.size)
            for(root in roots){
                assertEquals(2,R549ToolProjection.restore(root,cas).rustFiles)
                assertArrayEquals(bytes,File(root,rel).readBytes())
                assertArrayEquals(bytes,File(root,other).readBytes())
                assertFalse(Files.isSameFile(File(root,rel).toPath(),cas.listFiles()!!.single().toPath()))
            }
            File(roots[0],rel).writeText("private mutation")
            assertArrayEquals(bytes,File(roots[1],rel).readBytes())
        }finally{outer.deleteRecursively()}
    }
    @Test fun windowsAndAndroidCmakeShareExactModuleBytesButNeverHostExecutables(){
        val outer=Files.createTempDirectory("r555-windows-content").toFile()
        try{
            val cas=File(outer,"cas").apply{mkdir()}
            val windows="opt/appforge-device/windows-native-v1/cmake-4.5.1-ninja-1.13.2/share/cmake-4.5/Modules/Example.cmake"
            val android="opt/appforge-device/android-sdk/cmake/3.22.1/share/cmake-3.22/Modules/Example.cmake"
            val mingw="usr/x86_64-w64-mingw32/lib/libexample.dll.a"
            val bytes=ByteArray(8192){(it%251).toByte()}
            val first=File(outer,"windows").apply{mkdir()}
            val second=File(outer,"android").apply{mkdir()}
            fun put(root:File,path:String)=File(root,path).apply{parentFile!!.mkdirs();writeBytes(bytes)}
            put(first,windows);put(first,mingw);put(second,android)
            val exe=put(first,"opt/appforge-device/windows-native-v1/AppForge-Windows-Host-v1.exe")
            val ready=put(first,"opt/appforge-device/windows-native-v1/.ready")
            val output=put(first,"workspace/out/libexample.a")
            val driver=put(first,"usr/bin/x86_64-w64-mingw32-gcc-posix")
            assertTrue(driver.setExecutable(true))
            val one=R549ToolProjection.compact(first,cas,emptySet())
            val two=R549ToolProjection.compact(second,cas,emptySet())
            assertEquals(2,one.windowsFiles);assertEquals(1,two.windowsFiles)
            assertEquals(0L,two.newBytes)
            assertEquals(1,cas.listFiles()!!.size)
            assertTrue(exe.isFile && ready.isFile && output.isFile && driver.isFile)
            assertFalse(File(first,windows).exists())
            assertFalse(File(second,android).exists())
            assertEquals(2,R549ToolProjection.restore(first,cas).windowsFiles)
            assertEquals(1,R549ToolProjection.restore(second,cas).windowsFiles)
            assertArrayEquals(bytes,File(first,mingw).readBytes())
            File(first,windows).writeText("private mutation")
            assertArrayEquals(bytes,File(second,android).readBytes())
        }finally{outer.deleteRecursively()}
    }
    @Test fun androidToolPayloadsShareAcrossVersionedPathsWithoutSubstitutingVersions(){
        val outer=Files.createTempDirectory("r555-android-tools").toFile()
        try{
            val cas=File(outer,"cas").apply{mkdir()}
            val one=File(outer,"one").apply{mkdir()}
            val two=File(outer,"two").apply{mkdir()}
            val base="opt/appforge-device/"
            val old=base+"android-sdk/ndk/27.1.12297006/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/include/example.h"
            val next=base+"r543-ndk30/target/sysroot/usr/include/example.h"
            val pinned=base+"r543-ndk30/target/lib/clang/21/lib/linux/aarch64/libunwind.a"
            val jdk=base+"jdk-17/jmods/example.jmod"
            val gradle=base+"gradle-9.9.3/lib/example.jar"
            val maven="root/.gradle-appforge/caches/modules-2/files-2.1/example/module/1.0/"+"a".repeat(40)+"/example.jar"
            val sdk=base+"android-sdk/platforms/android-37.2/android.jar"
            val data=ByteArray(8192){(it%251).toByte()}
            val different=ByteArray(8192){(it%239).toByte()}
            fun put(root:File,path:String,bytes:ByteArray=data)=File(root,path).apply{parentFile!!.mkdirs();writeBytes(bytes)}
            put(one,old);put(one,jdk);put(one,gradle);put(one,maven);put(one,sdk,different)
            put(two,next);put(two,jdk);put(two,sdk,different)
            val witness=put(two,pinned)
            val receipt=put(two,base+"r543-ndk30/assembly.json")
            val state=put(two,"root/.gradle-appforge/caches/9.9.3/transforms/example.jar")
            val first=R549ToolProjection.compact(one,cas,emptySet())
            val second=R549ToolProjection.compact(two,cas,emptySet())
            assertEquals(5,first.androidToolFiles);assertEquals(3,second.androidToolFiles)
            assertEquals(0L,second.newBytes)
            assertEquals(2,cas.listFiles()!!.size)
            assertTrue(witness.isFile && receipt.isFile && state.isFile)
            assertFalse(File(one,old).exists());assertFalse(File(two,next).exists())
            assertEquals(5,R549ToolProjection.restore(one,cas).androidToolFiles)
            assertEquals(3,R549ToolProjection.restore(two,cas).androidToolFiles)
            assertArrayEquals(data,File(one,old).readBytes())
            assertArrayEquals(data,File(two,next).readBytes())
            assertArrayEquals(different,File(two,sdk).readBytes())
            File(one,old).writeText("private mutation")
            assertArrayEquals(data,File(two,next).readBytes())
        }finally{outer.deleteRecursively()}
    }
    @Test fun freshBaseOnlyUnchangedPayloadsShareAndChangedOrResumedFilesRemainPrivate(){
        val outer=Files.createTempDirectory("r556-base").toFile()
        try{
            val cas=File(outer,"cas").apply{mkdir()}
            val relative="usr/share/zoneinfo/Example"
            val changed="usr/lib/python3.12/example.py"
            val trust="usr/share/ca-certificates/example.crt"
            val state="var/lib/dpkg/status"
            val bytes=ByteArray(8192){(it%251).toByte()}
            val altered=ByteArray(8192){(it%239).toByte()}
            val roots=(1..2).map{n->
                val root=File(outer,"root-"+n).apply{mkdir()}
                fun put(path:String)=File(root,path).apply{parentFile!!.mkdirs();writeBytes(bytes)}
                put(relative);val modified=put(changed);val cert=put(trust);val db=put(state)
                val snapshot=RuntimeGenerationStore(root).snapshot()
                modified.writeBytes(altered)
                val report=R549ToolProjection.compact(root,cas,emptySet(),baseline=snapshot)
                assertEquals(1,report.baseFiles)
                assertEquals(bytes.size.toLong(),report.baseLogicalBytes)
                if(n==2)assertEquals(0L,report.newBytes)
                assertFalse(File(root,relative).exists())
                assertTrue(modified.isFile && cert.isFile && db.isFile)
                root
            }
            val resumed=File(outer,"resumed").apply{mkdir()}
            File(resumed,relative).apply{parentFile!!.mkdirs();writeBytes(bytes)}
            assertEquals(0,R549ToolProjection.compact(resumed,cas,emptySet()).files)
            assertEquals(1,cas.listFiles()!!.size)
            for(root in roots){
                assertEquals(1,R549ToolProjection.restore(root,cas).baseFiles)
                assertArrayEquals(bytes,File(root,relative).readBytes())
                assertArrayEquals(altered,File(root,changed).readBytes())
                assertFalse(Files.isSameFile(File(root,relative).toPath(),cas.listFiles()!!.single().toPath()))
            }
            File(roots[0],relative).writeText("private mutation")
            assertArrayEquals(bytes,File(roots[1],relative).readBytes())
        }finally{outer.deleteRecursively()}
    }
    @Test fun rawRestoreIsIndependentAndReportsOnlyActualReflinks(){
        val outer=Files.createTempDirectory("r556-raw-restore").toFile()
        try{
            val cas=File(outer,"cas").apply{mkdir()}
            val root=File(outer,"root").apply{mkdir()}
            val relative="opt/appforge-device/jdk-17/lib/raw.jar"
            val bytes=kotlin.random.Random(556).nextBytes(64*1024)
            File(root,relative).apply{parentFile!!.mkdirs();writeBytes(bytes)}
            assertEquals(1,R549ToolProjection.compact(root,cas,emptySet()).files)
            val objectFile=cas.listFiles()!!.single()
            val restored=R549ToolProjection.restore(root,cas)
            assertEquals(1,restored.files)
            assertTrue(restored.reflinkFiles in 0..1)
            assertEquals(restored.reflinkFiles*bytes.size.toLong(),restored.reflinkLogicalBytes)
            val privateFile=File(root,relative)
            assertFalse(Files.isSameFile(privateFile.toPath(),objectFile.toPath()))
            assertArrayEquals(bytes,privateFile.readBytes())
            privateFile.writeText("private change")
            assertArrayEquals(bytes,objectFile.readBytes())
        }finally{outer.deleteRecursively()}
    }
    @Test fun sameLengthRawTamperingFailsDuringRestoreAndRemovesPartial(){
        val outer=Files.createTempDirectory("r553-restore-tamper").toFile()
        try{
            val cas=File(outer,"cas").apply{mkdir()}
            val root=File(outer,"root").apply{mkdir()}
            val rel="opt/appforge-device/jdk-17/lib/shared.jar"
            File(root,rel).apply{parentFile!!.mkdirs();writeBytes(ByteArray(256*1024){1})}
            assertEquals(1,R549ToolProjection.compact(root,cas,emptySet()).files)
            val obj=cas.listFiles()!!.single()
            obj.writeBytes(ByteArray(256*1024){2})
            assertTrue(runCatching{R549ToolProjection.restore(root,cas)}.isFailure)
            assertFalse(File(root,rel).exists())
            assertEquals(256L*1024,obj.length())
        }finally{outer.deleteRecursively()}
    }
    @Test fun changedSharedObjectFailsClosed(){
        val outer=Files.createTempDirectory("r549-tools-tamper").toFile()
        try{
            val cas=File(outer,"cas").apply{mkdir()}
            val root=File(outer,"root").apply{mkdir()}
            val rel="opt/appforge-device/jdk-17/lib/modules"
            File(root,rel).apply{parentFile!!.mkdirs();writeBytes(ByteArray(1024*1024))}
            assertEquals(1,R549ToolProjection.compact(root,cas,emptySet()).files)
            cas.listFiles()!!.single().writeText("tampered")
            assertTrue(runCatching{R549ToolProjection.verify(root,cas,RuntimeGenerationStore(root).snapshot())}.isFailure)
            assertTrue(runCatching{R549ToolProjection.restore(root,cas)}.isFailure)
            assertFalse(File(root,rel).exists())
        }finally{outer.deleteRecursively()}
    }
}
