package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.terminal.LinuxArchitecture
import com.appforge.studio.terminal.LinuxDistribution
import com.appforge.studio.terminal.LinuxRuntimeManifestRegistry
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

/**
 * Observed installer inputs per owner, not a full dependency closure or
 * an installed-root reuse credential. Dynamic Maven/npm, native runtime,
 * script and code compatibility still need separate acceptance.
 */
internal object R549EngineInputPlan {
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val sha=Regex("[0-9a-f]{64}")
    private const val FILE="r549-engine-inputs-v1.txt"
    private val aptOwners=setOf(OfflineModuleId.RUST,OfflineModuleId.RUST_ANDROID_NDK,
        OfflineModuleId.ANDROID_CORE,OfflineModuleId.EXPO_REACT_NATIVE,OfflineModuleId.PYTHON_ANDROID,
        OfflineModuleId.WINDOWS_NATIVE,OfflineModuleId.NODE_WEB)
    internal data class Row(val owner:OfflineModuleId,val digest:String)
    internal data class Plan(val apk:String,val release:String,val signature:String,val sequence:Long,
        val rows:List<Row>)
    enum class Difference { OBSERVED_INPUT_CHANGED, OBSERVED_INPUT_MATCH_REVALIDATE, NO_BASELINE }
    internal fun fingerprint(lines:List<String>):String{
        require(lines.isNotEmpty() && lines.size<=10000 && lines.all{it.isNotEmpty() && '\n' !in it && '\r' !in it})
        return R525Digest.linesSha(lines.sorted().distinct().asSequence())
    }
    internal fun capture(app:Context,identity:R549UpdateTransaction.Identity,check:()->Unit={}):Plan=
        captureWithStoragePolicy(app,identity,R557StorageMigration.POLICY,check)

    // Exact historical R563 ledger contract (19d64fae4adcfc02162e554b96a28613bd5c2975).
    // Never used by current installation, reuse, recovery or production dispatch.
    internal const val R563_STORAGE_POLICY="R556_SHARED_PAYLOAD_V1"
    internal fun captureHistoricalR563(app:Context,identity:R549UpdateTransaction.Identity,check:()->Unit={}):Plan=
        captureWithStoragePolicy(app,identity,R563_STORAGE_POLICY,check)

    private fun captureWithStoragePolicy(app:Context,identity:R549UpdateTransaction.Identity,
        storagePolicy:String,check:()->Unit):Plan{
        val arch=requireNotNull(LinuxArchitecture.fromAndroidAbis(android.os.Build.SUPPORTED_ABIS.toList()))
        require(arch==LinuxArchitecture.ARM64)
        val manifest=requireNotNull(LinuxRuntimeManifestRegistry.find(LinuxDistribution.UBUNTU,arch))
        val catalog=app.assets.open("device-build/verified-toolchain-sources-v4.json").bufferedReader().use{it.readText()}
        val apt=aptOwners.associateWith{id->check();R540SignedAptAdmission.plan(app,id).objects}
        val rows=R548EngineSpec.all.map{spec->
            check()
            val id=spec.id
            val request=ModuleIsolationV1.request(id)
            val deps=request.dependencyOrder.filter{it!=OfflineModuleId.LINUX_RUNTIME}
            val lines=buildList{
                add("owner="+id.name)
                add("boundary="+spec.boundary.name)
                add("dependencies="+request.dependencyOrder.joinToString(","){it.name})
                when(spec.boundary){
                    R548EngineSpec.Boundary.BUNDLED->{
                        for(name in listOf("html-apk-template.apk","html-aab-template.aab"))
                            add("template="+name+":"+TemplateIntegrity.expected(app,name))
                    }
                    R548EngineSpec.Boundary.VERIFIED_WINDOWS_HOST->
                        add("host="+WindowsPortableHostStore.HOST_SHA256+":"+WindowsPortableHostStore.HOST_BYTES)
                    R548EngineSpec.Boundary.SEALED_GUEST->{
                        add("storage-policy="+storagePolicy)
                        add("rootfs="+manifest.archiveSha256)
                        add("architecture="+arch.id)
                        val android=R68PinnedAndroidArchives.plan(catalog,deps,true)+
                            (if(id==OfflineModuleId.ANDROID_CORE)R543AndroidCore.archives else emptyList())+
                            (if(id==OfflineModuleId.EXPO_REACT_NATIVE)listOf(R545ExpoCandidateInputs.gradleArchive) else emptyList())
                        for(a in android)add("archive="+a.name+":"+a.sha256+":"+(a.bytes?.toString()?:"-"))
                        for(dep in deps){
                            for(a in IsolatedModuleInstallerV3.toolArchives(app,dep))
                                add("tool="+dep.name+":"+a.name+":"+a.sha256)
                            for(a in apt[dep].orEmpty())add("apt="+dep.name+":"+a.kind+":"+a.sha256+":"+a.bytes)
                        }
                        if(OfflineModuleId.PYTHON_ANDROID in deps)add("python="+R543PythonCandidate.CANDIDATE)
                        if(id==OfflineModuleId.EXPO_REACT_NATIVE)
                            for(pin in R545ExpoCandidateInputs.pins)add("expo="+pin.path+":"+pin.sha+":"+pin.bytes)
                        if(id==OfflineModuleId.RUST_ANDROID_NDK){
                            val auth=R545Ndk30Install.authorize(app)
                            add("ndk-extension="+auth.digest)
                            add("ndk-archive="+R545Ndk30Install.archive.sha256)
                        }
                    }
                }
            }
            Row(id,fingerprint(lines))
        }
        return Plan(identity.apk,identity.manifest,identity.signature,identity.sequence,rows)
    }
    internal fun compare(old:Plan?,next:Plan):Map<OfflineModuleId,Difference>{
        validate(next);old?.let(::validate)
        val previous=old?.rows?.associateBy{it.owner}.orEmpty()
        return next.rows.associate{r->
            r.owner to when(val prior=previous[r.owner]){
                null->Difference.NO_BASELINE
                r->Difference.OBSERVED_INPUT_MATCH_REVALIDATE
                else->Difference.OBSERVED_INPUT_CHANGED
            }
        }
    }
    private fun validate(p:Plan){
        require(listOf(p.apk,p.release,p.signature).all{sha.matches(it)} && p.sequence>0)
        require(p.rows.map{it.owner}==R548EngineSpec.installOrder && p.rows.all{sha.matches(it.digest)})
    }
    private fun encode(p:Plan):String{
        validate(p)
        return (listOf("R549_ENGINE_INPUTS_V1",p.apk,p.release,p.signature,p.sequence.toString())+
            p.rows.map{it.owner.name+" "+it.digest}).joinToString("\n",postfix="\n")
    }
    private fun file(home:File):File{
        RecoveryPathAnchor.check(home)
        require(home.isDirectory && home.parentFile?.name=="r540-migration-v1" &&
            home.name.matches(Regex("stage-[0-9a-f-]{36}")))
        return File(home,FILE).also{RecoveryPathAnchor.check(it)}
    }
    private fun bind(p:Plan,i:R549UpdateTransaction.Identity){
        require(p.apk==i.apk && p.release==i.manifest && p.signature==i.signature && p.sequence==i.sequence){
            "R549_ENGINE_INPUT_IDENTITY_MISMATCH"
        }
    }
    internal fun read(home:File,identity:R549UpdateTransaction.Identity):Plan?{
        if(R549UpdateTransaction.recoveryActive(home) || R549UpdateTransaction.completeRecoveryActive(home)){
            val original=requireNotNull(R549UpdateTransaction.readOriginal(home))
            val current=requireNotNull(R549UpdateTransaction.read(home))
            require(current.identity==identity)
            val prior=requireNotNull(readOriginal(home,original.identity))
            return prior.copy(apk=identity.apk).also{bind(it,identity)}
        }
        return readOriginal(home,identity)
    }
    private fun readOriginal(home:File,identity:R549UpdateTransaction.Identity):Plan?{
        val f=file(home)
        if(!Files.exists(f.toPath(),nf))return null
        require(Files.isRegularFile(f.toPath(),nf) && f.length() in 1..4096)
        val raw=f.readText()
        val lines=raw.split('\n')
        require(lines.size==16 && lines.first()=="R549_ENGINE_INPUTS_V1" && lines.last().isEmpty())
        val rows=lines.subList(5,15).map{
            val fields=it.split(' ');require(fields.size==2)
            Row(OfflineModuleId.valueOf(fields[0]),fields[1])
        }
        val p=Plan(lines[1],lines[2],lines[3],lines[4].toLong(),rows)
        require(raw==encode(p));bind(p,identity)
        return p
    }
    /** A matching observed plan is necessary, never sufficient for root reuse.
     * The caller must separately verify the journal, owner readiness and evidence.
     * Missing ledgers in journaled candidates are not silently reconstructed. */
    internal fun requireCurrent(home:File,identity:R549UpdateTransaction.Identity,current:()->Plan):Plan{
        val persisted=requireNotNull(read(home,identity)){"R549_ENGINE_INPUT_PLAN_MISSING"}
        val observed=current()
        bind(observed,identity)
        validate(observed)
        require(persisted==observed){"R549_ENGINE_INPUTS_CHANGED"}
        require(read(home,identity)==persisted){"R549_ENGINE_INPUT_PLAN_CHANGED"}
        return persisted
    }
    internal fun record(home:File,identity:R549UpdateTransaction.Identity,plan:Plan){
        bind(plan,identity)
        val f=file(home)
        require(!Files.exists(f.toPath(),nf))
        val temp=Files.createTempFile(home.toPath(),".r549-engine-inputs-",".part").toFile()
        try{
            FileOutputStream(temp).use{it.write(encode(plan).toByteArray(Charsets.UTF_8));it.fd.sync()}
            require(!Files.exists(f.toPath(),nf))
            Files.move(temp.toPath(),f.toPath(),StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(home,true)
            require(read(home,identity)==plan)
        }finally{Files.deleteIfExists(temp.toPath())}
    }
}
