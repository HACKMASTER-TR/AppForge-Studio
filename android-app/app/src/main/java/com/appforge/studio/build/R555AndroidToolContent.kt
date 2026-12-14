package com.appforge.studio.build

/** Byte-identical package payloads, not shared executable installations.
 * Keep version/ABI paths, receipts, compiler witnesses and writable caches.
 * R30 assembled target payloads live outside the legacy SDK directory. */
internal object R555AndroidToolContent {
    private const val BASE="opt/appforge-device/"
    private val version="[0-9]+([.][0-9]+){0,3}"
    private val segment="[A-Za-z0-9_+@.-]{1,180}"
    private val nested="($segment/)*"
    private val ndk=Regex(BASE+"(android-sdk/ndk/$version/toolchains/llvm/prebuilt/linux-(aarch64|x86_64)|r543-ndk30/target)/(sysroot/usr/(include|lib)|lib/clang/$version/(include|lib))/$nested$segment")
    private val sdk=Regex(BASE+"(android-sdk|expo-sdk-36)/(platforms/android-$version|build-tools/$version)/$nested$segment")
    private val jdk=Regex(BASE+"jdk-17/(jmods|lib)/$nested$segment")
    private val gradle=Regex(BASE+"gradle-$version/lib/$nested$segment")
    private val maven=Regex("root/[.]gradle-appforge/caches/modules-2/files-2[.]1/$segment/$segment/$segment/[a-f0-9]{40}/$segment")
    private val targetExtensions=setOf("h","hh","hpp","hxx","inc","a","so","o")
    private val archiveExtensions=setOf("jar","aar","jmod","zip")
    private val protectedR30=setOf(
        BASE+"r543-ndk30/target/lib/clang/21/lib/linux/libclang_rt.builtins-aarch64-android.a",
        BASE+"r543-ndk30/target/lib/clang/21/lib/linux/aarch64/libunwind.a")
    internal fun category(relative:String,e:RuntimeGenerationStore.Entry):String?{
        if(e.kind!="file" || e.executable || e.size !in 4096L..2L*1024*1024*1024 ||
            !e.digest.matches(Regex("[a-f0-9]{64}")))return null
        if(relative.split('/').any{it.isEmpty() || it=="." || it==".." || it.startsWith(".") && it!=".gradle-appforge"})return null
        if(relative in protectedR30)return null
        val ext=relative.substringAfterLast('.', "")
        return when{
            ndk.matches(relative) && ext in targetExtensions->"NDK_TARGET"
            sdk.matches(relative) && (ext in archiveExtensions || ext in targetExtensions)->"SDK_PAYLOAD"
            jdk.matches(relative) && (ext in archiveExtensions || ext=="so" || relative==BASE+"jdk-17/lib/modules")->"JDK_PAYLOAD"
            gradle.matches(relative) && ext=="jar"->"GRADLE_PAYLOAD"
            maven.matches(relative) && ext in archiveExtensions->"MAVEN_PAYLOAD"
            else->null
        }
    }
    internal fun eligible(relative:String,e:RuntimeGenerationStore.Entry)=category(relative,e)!=null
}
