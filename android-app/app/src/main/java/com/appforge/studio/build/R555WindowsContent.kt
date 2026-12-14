package com.appforge.studio.build

/** Reversible, byte-identical cross-toolchain payload storage.
 * Windows Portable's verified host EXE is a separate existing single-file
 * store. Never unpack it or treat its Windows binaries as Linux tools.
 * Only CMake module sources and MinGW target static/import libraries are
 * newly eligible. Compiler executables, package state and aliases stay private. */
internal object R555WindowsContent {
    private val cmake=Regex("opt/appforge-device/(windows-native-v1/cmake-[0-9]+[.][0-9]+[.][0-9]+-ninja-[0-9]+[.][0-9]+[.][0-9]+|android-sdk/cmake/[0-9]+[.][0-9]+[.][0-9]+)/(share/cmake-[0-9]+[.][0-9]+/Modules)/([A-Za-z0-9_+.-]+/)*[A-Za-z0-9_+.-]+[.]cmake")
    private val mingw=Regex("usr/(x86_64-w64-mingw32/lib|lib/gcc/x86_64-w64-mingw32/[0-9]+(-posix|-win32)?)/lib[A-Za-z0-9_+.-]+[.]a")
    internal fun eligible(relative:String,e:RuntimeGenerationStore.Entry):Boolean{
        if(e.kind!="file" || e.executable || e.size !in 4096L..2L*1024*1024*1024 ||
            !e.digest.matches(Regex("[a-f0-9]{64}")))return false
        if(relative.split('/').any{it.isEmpty() || it=="." || it==".." || it.startsWith(".")})return false
        return cmake.matches(relative) || mingw.matches(relative)
    }
}
