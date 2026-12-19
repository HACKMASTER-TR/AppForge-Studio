package com.appforge.studio.build

import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import com.appforge.studio.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFilePermission
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Exact R594 migration on the device accepted under R602C. The historical
 * report remains historical. Only the two named inactive trees are eligible;
 * shared CAS, archives, user projects, active selection and rollback are not.
 * No generic stage deletion authority is created.
 */
internal object R603StorageRetirement {
    const val KEEP="stage-36058ef4-1c41-4f77-9e16-edcbc98bbce6"
    const val OLD=R564StorageAudit.STAGE
    const val APK="eea9542374e0cc000ebc87d759a9883b8402a6b2d89653a03a53336d9d36041f"
    const val REPORT="a34b602306839a263c9846c18af488873eee4ca0c4c1f3b654382dda2b6d69fd"
    const val EXPORT="R541-stage-36058ef4-1c41-4f77-9e16-edcbc98bbce6-db11337b-1c2e-4523-b370-006b95994de6.zip"
    const val EXPORT_SHA="8a326993a90063191e4dbf082f81f2d5a8818defd675a8822e92639e9ddcd6a6"
    const val RECEIPT="6428f5e0384e388121734d52553c6780143669fdaa68d2b1877a06f1bb55f383"
    private const val SIGNER="f04693e62080489f41554ff357bab0789bf87b864aa8c5a9927279667de9d91b"
    private const val HOLD=".r603-storage-hold-v1"
    private const val PLAN="plan.txt"
    private const val INTENT="intent.txt"
    private const val START="erase-start.txt"
    private const val COMPLETE="r603-storage-retired-v1.txt"
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val hash=Regex("[a-f0-9]{64}")
    private val qName=Regex("r545-expo-quarantine-[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")
    private val zipName=Regex("R541-"+KEEP+"-[a-f0-9-]{36}[.]zip")
    internal data class Plan(val apk:String,val prod:Long,val trial:Long,val nonce:String,val q:String,val marker:String,
        val old:R575TreeProof.Proof,val interrupted:R575TreeProof.Proof)
    internal data class Intent(val plan:String,val name:String,val sha:String,val boot:Int)
    private fun digest(s:String)=R525Digest.hex(MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)))
    private fun proofText(p:R575TreeProof.Proof):String {
        require(hash.matches(p.sha) && p.entries in 1..1000000 && p.bytes>0)
        return p.sha+" "+p.entries+" "+p.bytes
    }
    private fun proof(s:String):R575TreeProof.Proof{
        val f=s.split(' ');require(f.size==3)
        return R575TreeProof.Proof(f[0],f[1].toInt(),f[2].toLong())
    }
    internal fun encode(p:Plan):String {
        require(hash.matches(p.apk) && p.apk!=APK && p.prod>=0 && p.trial>=0 &&
            java.util.UUID.fromString(p.nonce).toString()==p.nonce && qName.matches(p.q) && hash.matches(p.marker))
        return listOf("R603_HOLD_V1",p.apk,p.prod.toString(),p.trial.toString(),p.nonce,p.q,p.marker,
            proofText(p.old),proofText(p.interrupted)).joinToString("\n",postfix="\n")
    }
    internal fun decode(raw:String):Plan{
        val l=raw.split('\n');require(l.size==10 && l[0]=="R603_HOLD_V1" && l.last().isEmpty())
        return Plan(l[1],l[2].toLong(),l[3].toLong(),l[4],l[5],l[6],proof(l[7]),proof(l[8])).also{require(encode(it)==raw)}
    }
    internal fun intentText(p:Intent):String{
        require(hash.matches(p.plan) && zipName.matches(p.name) && hash.matches(p.sha) &&
            p.sha!=EXPORT_SHA && p.boot>=0)
        return listOf("R603_INTENT_V1",p.plan,p.name,p.sha,p.boot.toString()).joinToString("\n",postfix="\n")
    }
    internal fun intentDecode(raw:String):Intent{
        val l=raw.split('\n');require(l.size==6 && l[0]=="R603_INTENT_V1" && l.last().isEmpty())
        return Intent(l[1],l[2],l[3],l[4].toInt()).also{require(intentText(it)==raw)}
    }
    internal fun prefix(count:Int,held:Vector):Boolean = count in 0..2 &&
        held.old==(count>=1) && held.quarantine==(count>=2)
    internal data class Vector(val old:Boolean,val quarantine:Boolean)
    private fun exists(f:File)=Files.exists(f.toPath(),nf)
    private fun directory(f:File):Boolean{
        RecoveryPathAnchor.check(f)
        if(!exists(f))return false
        require(Files.isDirectory(f.toPath(),nf)){"R603_NOT_DIRECTORY"}
        return true
    }
    private fun file(parent:File,name:String)=File(parent,name).also{RecoveryPathAnchor.check(it);require(it.parentFile==parent)}
    private fun hold(family:File)=file(family,HOLD)
    private fun read(f:File):String?{
        RecoveryPathAnchor.check(f)
        if(!exists(f))return null
        require(Files.isRegularFile(f.toPath(),nf) && f.length() in 1..16384)
        return f.readText(Charsets.UTF_8)
    }
    private fun publish(f:File,value:String){
        require(!exists(f))
        val parent=requireNotNull(f.parentFile)
        val tmp=Files.createTempFile(parent.toPath(),".r603-",".part").toFile()
        try{
            FileOutputStream(tmp).use{it.write(value.toByteArray(Charsets.UTF_8));it.fd.sync()}
            require(!exists(f))
            Files.move(tmp.toPath(),f.toPath(),StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(parent,true);require(read(f)==value)
        }finally{Files.deleteIfExists(tmp.toPath())}
    }
    internal fun requireNoHold(family:File){
        require(!exists(hold(family))){"R603_RESTORE_OR_FINISH_HOLD_FIRST"}
    }
    private fun boot(app:Context)=Settings.Global.getInt(app.contentResolver,"boot_count",-1).also{require(it>=0)}
    @Suppress("DEPRECATION")
    private fun signer(app:Context){
        val info=requireNotNull(app.packageManager.getPackageInfo(app.packageName,PackageManager.GET_SIGNING_CERTIFICATES).signingInfo)
        require(R525Digest.hex(MessageDigest.getInstance("SHA-256")
            .digest(info.apkContentsSigners.single().toByteArray()))==SIGNER){"R603_ORIGINAL_SIGNER_REQUIRED"}
    }
    private fun states(family:File):Pair<Long,Long>{
        val prod=R540SelectionStore(family).read()
        val trial=R540SelectionStore(family,rehearsal=true).read()
        require(listOfNotNull(prod.current,prod.previous,trial.current,trial.previous).isEmpty()){"R603_SELECTION_PROTECTED"}
        return prod.revision to trial.revision
    }
    private fun names(home:File):List<String> = requireNotNull(home.listFiles()).filter{
        it.name.startsWith("r545-expo-quarantine-")
    }.map{require(qName.matches(it.name) && directory(it));it.name}.sorted()
    private fun requireOld(app:Context,family:File){
        val old=R540MigrationStage.reopen(app,OLD).checkedHome(app)
        require(old.parentFile==family && R549MixedGeneration.read(old)==null && names(old).isEmpty())
        val journal=requireNotNull(R549UpdateTransaction.read(old))
        require(journal.stage==OLD && journal.identity.apk==R564StorageAudit.APK &&
            journal.completed==R548EngineSpec.installOrder && R549GenerationReferences.read(old)!=null)
        require(digest(requireNotNull(R549ReferenceResolver.readReport(old)))==R564StorageAudit.REPORT)
    }
    /** Called only under both mutation leases. Exact old identity, ledger,
     * observed engine plan, root seals and 15-output ZIP are reverified. */
    private fun verify(app:Context,stage:R540MigrationStage,check:()->Unit,progress:(String)->Unit,trial:R609Build?=null):Map<String,String>{
        val home=stage.checkedHome(app);require(home.name==KEEP)
        val family=requireNotNull(home.parentFile);states(family);stage.requireUnselected(app)
        require(!exists(R574RetirementHolding.holding(family)))
        R549ScratchLifecycle.requireNoDiagnosticScratch(app)
        signer(app)
        val j=requireNotNull(R549UpdateTransaction.read(home))
        val current=R549UpdateTransaction.identity(app,check)
        require(j.stage==KEEP && j.identity.apk==APK && current.apk!=APK &&
            current.copy(apk=APK)==j.identity && j.completed==R548EngineSpec.installOrder)
        require(R549MixedGeneration.read(home)==null)
        val receipt=requireNotNull(R593StorageReceipt.read(home))
        require(receipt.stage==KEEP && receipt.apk==APK && receipt.preserved==listOf(OLD) &&
            R593StorageReceipt.digest(receipt)==RECEIPT)
        val prior=requireNotNull(R549EngineInputPlan.read(home,j.identity))
        require(prior==R549EngineInputPlan.capture(app,current,check).copy(apk=APK)){"R603_ENGINE_PLAN_CHANGED"}
        val report=requireNotNull(R549ReferenceResolver.readReport(home))
        require(digest(report)==REPORT){"R603_HISTORICAL_REPORT_CHANGED"}
        R594StorageAcceptance.requireReceipt(report,receipt)
        val inputs=linkedMapOf<String,String>()
        val session=trial?.let{it.requireStage(stage);R553SharedVerificationSession()}
        for(spec in R548EngineSpec.all){
            check();progress("VERIFY_"+spec.id.name)
            when(spec.boundary){
                R548EngineSpec.Boundary.BUNDLED->{
                    TemplateIntegrity.requireBundled(app,setOf("html-apk-template.apk","html-aab-template.aab"))
                    inputs["HTML_APK"]=TemplateIntegrity.expected(app,"html-apk-template.apk")
                    inputs["HTML_AAB"]=TemplateIntegrity.expected(app,"html-aab-template.aab")
                }
                R548EngineSpec.Boundary.VERIFIED_WINDOWS_HOST->
                    inputs["WINDOWS_HOST"]=VerifiedModuleDownload.sha(WindowsPortableHostStore.requireVerifiedHost(app))
                R548EngineSpec.Boundary.SEALED_GUEST->{
                    if(trial==null){
                        require(IsolatedModuleInstallerV3.ready(app,spec.id,migrationStage=stage))
                        inputs["ROOT_"+spec.id.name]=stage.stableInventory(app,spec.id,check).digest
                    }else{
                        val started=System.nanoTime()
                        val profile=R606Profile(trial.backend(app,spec.id)).also{it.objects=session}
                        inputs["ROOT_"+spec.id.name]=stage.stableInventoryTrial(app,spec.id,check,profile,null).digest
                        trial.phase("OWNER="+spec.id.name+" BACKEND="+profile.backend+" WALL_MS="+
                            ((System.nanoTime()-started)/1000000)+" "+profile.report())
                    }
                }
            }
        }
        session?.finishTrial(check)?.let{requireNotNull(trial).phase(it)}
        inputs["STUDIO_APK"]=APK
        R540BuildEvidenceBinding.requireMatchingDiagnostic(report,KEEP,inputs)
        require(report.lineSequence().count{it=="R541_INTEGRATION_BUILD=PASS"}==1)
        require(R549GenerationReferences.read(home)==R549GenerationReferences.expected(j,prior,inputs))
        progress("VERIFY_HISTORICAL_EXPORT")
        val dir=file(RecoveryPathAnchor.checkedAndroidPath(app.noBackupFilesDir),"r541-artifact-exports")
        val archive=file(dir,EXPORT)
        require(Files.isRegularFile(archive.toPath(),nf) && archive.length()==487158039L)
        R541ArtifactExport.verifyPrepared(archive,R559AcceptanceCheckpoint.artifactProof(report),report,check)
        require(R525Digest.FileHasher().sha(archive,check)==EXPORT_SHA)
        check()
        require(R549ReferenceResolver.readReport(home)==report && R549UpdateTransaction.read(home)==j &&
            R549EngineInputPlan.read(home,j.identity)==prior && R593StorageReceipt.read(home)==receipt &&
            R549MixedGeneration.read(home)==null && R549UpdateTransaction.identity(app,check)==current)
        R549ScratchLifecycle.requireNoDiagnosticScratch(app)
        return inputs+("STUDIO_APK" to current.apk)
    }
    private fun plan(h:File)=decode(requireNotNull(read(file(h,PLAN))){"R603_HOLD_PLAN_REQUIRED"})
    private fun bind(family:File,p:Plan){require(states(family)==(p.prod to p.trial))}
    private fun sources(family:File,home:File,p:Plan)=listOf(file(family,OLD),file(home,p.q))
    private fun saved(h:File,p:Plan)=listOf(file(h,OLD),file(h,p.q))
    private fun seals(p:Plan)=listOf(p.old,p.interrupted)
    private fun checkEntries(h:File,p:Plan){
        require(directory(h) && requireNotNull(h.list()).all{it in setOf(PLAN,INTENT,START,OLD,p.q)})
        require(plan(h)==p)
    }
    private fun position(app:Context,family:File,home:File,h:File,p:Plan):Int{
        bind(family,p);checkEntries(h,p)
        val src=sources(family,home,p);val dst=saved(h,p)
        val held=src.indices.map{i->
            val live=directory(src[i]);val moved=directory(dst[i])
            require(live!=moved){"R603_LOCATION_AMBIGUOUS"};moved
        }
        val count=held.count{it}
        require(prefix(count,Vector(held[0],held[1]))){"R603_HOLD_ORDER"}
        require(R540MigrationStage.existingStageIds(app)==if(held[0])listOf(KEEP) else listOf(KEEP,OLD).sorted())
        require(names(home)==if(held[1])emptyList<String>() else listOf(p.q))
        return count
    }
    private fun rehash(f:File,p:R575TreeProof.Proof,check:()->Unit){
        require(R575TreeProof.scanRelocatable(f,check)==p){"R603_HELD_CONTENT_CHANGED"}
    }
    private fun move(a:File,b:File,proof:R575TreeProof.Proof,check:()->Unit){
        require(directory(a) && !directory(b));rehash(a,proof,check);check()
        Files.move(a.toPath(),b.toPath(),StandardCopyOption.ATOMIC_MOVE)
        RuntimeFileClone.sync(requireNotNull(a.parentFile),true)
        RuntimeFileClone.sync(requireNotNull(b.parentFile),true)
        rehash(b,proof,check)
    }
    private fun fullyHeld(app:Context,home:File,family:File,h:File,p:Plan){
        require(!exists(file(h,START)) && position(app,family,home,h,p)==2){"R603_FULL_HOLD_REQUIRED"}
    }
    /** New-APK diagnostics only; never promotes or rewrites old evidence. */
    internal fun inputs(app:Context,stage:R540MigrationStage,check:()->Unit):Map<String,String>{
        val home=stage.checkedHome(app);val family=requireNotNull(home.parentFile)
        return RuntimeMutationLock.acquire(family).use{
            val h=hold(family);val p=plan(h)
            fullyHeld(app,home,family,h,p)
            verify(app,stage,check,{}).also{require(it.getValue("STUDIO_APK")==p.apk);fullyHeld(app,home,family,h,p)}
        }
    }
    /** Read-only proof for a later APK after R603 retirement completed. The
     * prior export remains bound to its own APK, never rewritten or replayed. */
    internal fun completedInputs(app:Context,stage:R540MigrationStage,check:()->Unit):Map<String,String> =
        completedInputs(app,stage,check,null)
    internal fun completedInputs(app:Context,stage:R540MigrationStage,check:()->Unit,trial:R609Build?):Map<String,String>{
        val home=stage.checkedHome(app);val family=requireNotNull(home.parentFile)
        return RuntimeMutationLock.acquire(family).use{
            requireNoHold(family)
            val raw=requireNotNull(read(file(family,COMPLETE))){"R604_R603_COMPLETION_REQUIRED"}
            val split=raw.indexOf("R603_INTENT_V1");require(split>0)
            val p=decode(raw.substring(0,split));val i=intentDecode(raw.substring(split))
            require(i.plan==digest(encode(p)))
            bind(family,p)
            require(sources(family,home,p).none{exists(it)} && names(home).isEmpty() &&
                R540MigrationStage.existingStageIds(app)==listOf(KEEP))
            val current=verify(app,stage,check,{},trial)
            val exportStart=System.nanoTime()
            currentExport(app,current+("STUDIO_APK" to p.apk),p,i,check)
            trial?.phase("CURRENT_EXPORT_MS="+((System.nanoTime()-exportStart)/1000000))
            require(read(file(family,COMPLETE))==raw)
            requireNoHold(family)
            current
        }
    }
    internal fun detachedProof(app:Context,check:()->Unit):String{
        val home=R540MigrationStage.reopen(app,KEEP).checkedHome(app)
        val family=requireNotNull(home.parentFile)
        return RuntimeMutationLock.acquire(family).use{
            val h=hold(family);val p=plan(h);check()
            fullyHeld(app,home,family,h,p);digest(encode(p))
        }
    }
    internal fun requireFresh(report:String,inputs:Map<String,String>,planHash:String){
        R540BuildEvidenceBinding.requireMatchingDiagnostic(report,KEEP,inputs)
        require(inputs.getValue("STUDIO_APK")!=APK && hash.matches(planHash))
        for(row in listOf("R603_DETACHED_HOLD_SHA256="+planHash,"R603_FRESH_MATRIX_NO_REPLAY=YES",
            "R567_SCOPE=NEW_APK_FIXED_FIXTURES_ON_HISTORICAL_ROOTS","R567_HISTORICAL_INPUTS_POSTCHECK=PASS",
            "R567_ORIGINAL_EVIDENCE_MUTATION=NO","R567_CURRENT_APK_FIXED_MATRIX=PASS","R541_INTEGRATION_BUILD=PASS")){
            require(report.lineSequence().count{it==row}==1){"R603_FRESH_MATRIX_REQUIRED"}
        }
        require(report.lineSequence().none{it.startsWith("R548_MATRIX_REUSED=")})
    }
    private fun currentExport(app:Context,inputs:Map<String,String>,p:Plan,expected:Intent?,check:()->Unit):Intent{
        val ns=requireNotNull(R567Requalification.existingNamespace(app.noBackupFilesDir))
        val files=R541ArtifactExport.history(ns).filter{zipName.matches(it.name)}
        val archive=if(expected==null)files.firstOrNull()?:error("R603_FRESH_EXPORT_REQUIRED")
            else files.single{it.name==expected.name}
        val report=ZipFile(archive).use{z->
            val e=requireNotNull(z.getEntry("build-evidence.txt"));require(!e.isDirectory && e.size in 1..2L*1024*1024)
            val raw=z.getInputStream(e).use{it.readNBytes(e.size.toInt()).also{b->require(b.size.toLong()==e.size)}}
            raw.toString(Charsets.UTF_8).also{require(raw.contentEquals(it.toByteArray(Charsets.UTF_8)))}
        }
        val ph=digest(encode(p))
        requireFresh(report,inputs,ph)
        R541ArtifactExport.verifyPrepared(archive,R559AcceptanceCheckpoint.artifactProof(report),report,check)
        val i=Intent(ph,archive.name,R525Digest.FileHasher().sha(archive,check),boot(app))
        require(expected==null || i.copy(boot=expected.boot)==expected){"R603_APPROVED_EXPORT_CHANGED"}
        intentText(i);return i
    }
    internal fun remaining(absent:List<Boolean>):Int{
        require(absent.size==2)
        val count=absent.count{it};require(absent==List(2){it<count}){"R603_ERASE_ORDER"}
        return count
    }
    /** No link following and no regular-file mode changes (hard links stay safe). */
    private fun erase(root:File,check:()->Unit){
        require(directory(root))
        Files.walkFileTree(root.toPath(),object:SimpleFileVisitor<Path>(){
            override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult{
                check();require(attrs.isDirectory && !Files.isSymbolicLink(dir))
                val mode=Files.getPosixFilePermissions(dir,nf).toMutableSet()
                mode.add(PosixFilePermission.OWNER_WRITE);mode.add(PosixFilePermission.OWNER_EXECUTE)
                Files.setPosixFilePermissions(dir,mode);return FileVisitResult.CONTINUE
            }
            override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{
                check();require(attrs.isRegularFile || attrs.isSymbolicLink)
                Files.delete(file);return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir:Path,error:java.io.IOException?):FileVisitResult{
                if(error!=null)throw error
                check();Files.delete(dir);return FileVisitResult.CONTINUE
            }
        })
        RuntimeFileClone.sync(requireNotNull(root.parentFile),true)
    }
    internal fun run(context:Context,mode:String,approved:Boolean,check:()->Unit={},progress:(String)->Unit={}):String{
        require(BuildConfig.DEBUG && mode in setOf("HOLD","RESTORE","PREVIEW","APPLY") && (mode=="PREVIEW" || approved))
        val app=context.applicationContext
        val before=R553StorageOptimization.appSize(app)?.total
        return BuildModuleUsage.mutationLease().use{
            val stage=R540MigrationStage.reopen(app,KEEP);val home=stage.checkedHome(app)
            val family=requireNotNull(home.parentFile);val h=hold(family)
            RuntimeMutationLock.acquire(family).use familyLease@{
                val complete=file(family,COMPLETE)
                val inputs=verify(app,stage,check,progress)
                val apk=inputs.getValue("STUDIO_APK")
                read(complete)?.let{raw->
                    require(mode=="APPLY"){"R603_ALREADY_RETIRED"}
                    val split=raw.indexOf("R603_INTENT_V1")
                    require(split>0)
                    val p=decode(raw.substring(0,split));val i=intentDecode(raw.substring(split))
                    require(i.plan==digest(encode(p)) && p.apk==apk)
                    bind(family,p)
                    require(sources(family,home,p).none{exists(it)} &&
                        names(home).isEmpty() && R540MigrationStage.existingStageIds(app)==listOf(KEEP))
                    currentExport(app,inputs,p,i,check)
                    if(directory(h)){
                        require(requireNotNull(h.list()).all{it in setOf(PLAN,INTENT,START)})
                        for((name,expected) in listOf(PLAN to encode(p),INTENT to intentText(i),START to intentText(i))){
                            val f=file(h,name)
                            read(f)?.let{require(it==expected);Files.delete(f.toPath())}
                        }
                        Files.delete(h.toPath());RuntimeFileClone.sync(family,true)
                    }
                    val after=R553StorageOptimization.appSize(app)?.total
                    return@familyLease "R603_RECOVERY=COMPLETE_METADATA_ONLY\nR603_LIVE_STAGES=1\nR603_APP_TOTAL_AFTER="+(after?:"UNKNOWN")+"\nDELETE=NO_NEW_PAYLOAD\nPRODUCTION_ACTIVATION=NO\n"
                }
                val existing=if(directory(h))read(file(h,PLAN))?.let(::decode) else null
                val p=existing?:run{
                    require(mode=="HOLD" && R540MigrationStage.existingStageIds(app)==listOf(KEEP,OLD).sorted())
                    requireOld(app,family)
                    val q=names(home).single()
                    val qm=file(home,q)
                    val marker=requireNotNull(R566QuarantineCleanup.receipt(home,qm,OfflineModuleId.EXPO_REACT_NATIVE,check)){"R603_INTERRUPTED_EXPO_RECEIPT_REQUIRED"}
                    val revisions=states(family)
                    progress("HASH_OLD");val old=R575TreeProof.scanRelocatable(file(family,OLD),check)
                    progress("HASH_INTERRUPTED_EXPO");val interrupted=R575TreeProof.scanRelocatable(qm,check)
                    val next=Plan(apk,revisions.first,revisions.second,java.util.UUID.randomUUID().toString(),q,marker.second,old,interrupted)
                    if(!directory(h)){require(h.mkdir());RuntimeFileClone.sync(family,true)}
                    require(h.list()?.isEmpty()==true);publish(file(h,PLAN),encode(next));next
                }
                require(apk==p.apk || mode=="RESTORE"){"R603_APK_CHANGED_RESTORE_FIRST"}
                bind(family,p);checkEntries(h,p)
                val src=sources(family,home,p);val dst=saved(h,p);val proof=seals(p)
                var removed=0
                var preview:Intent?=null
                when(mode){
                    "HOLD","RESTORE"->{
                        require(!exists(file(h,START))){"R603_PARTIAL_ERASE_PROTECTED"}
                        val held=position(app,family,home,h,p)
                        val indices=if(mode=="HOLD")(held until 2).toList() else (0 until held).reversed().toList()
                        for(i in 0..1)rehash(if(i<held)dst[i] else src[i],proof[i],check)
                        for(i in indices){
                            progress(mode+"_"+i);position(app,family,home,h,p)
                            if(mode=="HOLD"){
                                if(i==1)require(R566QuarantineCleanup.receipt(home,src[i],OfflineModuleId.EXPO_REACT_NATIVE,check)?.second==p.marker)
                                move(src[i],dst[i],proof[i],check)
                            }else move(dst[i],src[i],proof[i],check)
                        }
                        require(position(app,family,home,h,p)==if(mode=="HOLD")2 else 0)
                        // Keep an existing hold plan on failure; only remove
                        // transaction metadata after all payload is restored.
                        if(mode=="RESTORE"){
                            Files.deleteIfExists(file(h,INTENT).toPath())
                            Files.delete(file(h,PLAN).toPath());Files.delete(h.toPath());RuntimeFileClone.sync(family,true)
                        }
                    }
                    "PREVIEW"->{
                        fullyHeld(app,home,family,h,p)
                        for(i in 0..1)rehash(dst[i],proof[i],check)
                        val i=currentExport(app,inputs,p,null,check)
                        val previous=read(file(h,INTENT))?.let(::intentDecode)
                        if(previous==null)publish(file(h,INTENT),intentText(i))
                        else require(previous.copy(boot=i.boot)==i){"R603_PREVIEW_PINNED_RESTORE_TO_CHANGE"}
                        preview=previous?:i
                    }
                    "APPLY"->{
                        val i=intentDecode(requireNotNull(read(file(h,INTENT))){"R603_PREVIEW_REQUIRED"})
                        preview=i
                        val now=currentExport(app,inputs,p,i,check)
                        R566QuarantineCleanup.requireLaterBoot(i.boot,now.boot)
                        require(src.none{exists(it)} && names(home).isEmpty() &&
                            R540MigrationStage.existingStageIds(app)==listOf(KEEP))
                        val start=file(h,START)
                        val started=read(start)
                        val n=remaining(dst.map{!directory(it)})
                        require((started==null && n==0) || started==intentText(i)){"R603_UNAUTHORIZED_ABSENCE"}
                        for(k in n until 2)rehash(dst[k],proof[k],check)
                        if(started==null)publish(start,intentText(i))
                        for(k in n until 2){
                            bind(family,p);checkEntries(h,p)
                            require(read(start)==intentText(i) && src.none{exists(it)})
                            rehash(dst[k],proof[k],check);progress("ERASE_"+k)
                            erase(dst[k],check);removed++
                        }
                        require(dst.none{exists(it)} && src.none{exists(it)})
                        // Verify surviving sealed inputs again before publishing
                        // a completed single-stage retirement record.
                        require(verify(app,stage,check,progress)==inputs)
                        currentExport(app,inputs,p,i,check)
                        publish(complete,encode(p)+intentText(i))
                        Files.delete(file(h,START).toPath());Files.delete(file(h,INTENT).toPath())
                        Files.delete(file(h,PLAN).toPath());Files.delete(h.toPath());RuntimeFileClone.sync(family,true)
                    }
                }
                if(mode!="APPLY")require(verify(app,stage,check,progress)==inputs)
                val after=R553StorageOptimization.appSize(app)?.total
                buildString{
                    appendLine("R603_"+mode+"=PASS")
                    appendLine("R603_KEEP="+KEEP)
                    appendLine("R603_OLD="+OLD+" TREE_SHA256="+p.old.sha+" LOGICAL_BYTES="+p.old.bytes)
                    appendLine("R603_QUARANTINE="+p.q+" OWNER=EXPO_REACT_NATIVE TREE_SHA256="+p.interrupted.sha+" LOGICAL_BYTES="+p.interrupted.bytes)
                    appendLine("R603_PLAN_SHA256="+digest(encode(p)))
                    appendLine("R603_HISTORICAL_EVIDENCE=PASS")
                    appendLine("R603_LIVE_STAGES="+R540MigrationStage.existingStageIds(app).size)
                    appendLine("R603_REMOVED_THIS_RUN="+removed)
                    preview?.let{
                        appendLine("R603_CURRENT_MATRIX=10/10")
                        appendLine("R603_CURRENT_EXPORT=15/15")
                        appendLine("R603_CURRENT_EXPORT_SHA256="+it.sha)
                        appendLine("R603_PREVIEW_BOOT="+it.boot)
                    }
                    appendLine("R603_RUNTIME="+if(mode=="APPLY")"OPERATOR_ATTESTED" else "NOT_ATTESTED")
                    appendLine("R603_SINGLE_STAGE_STORAGE_ACCEPTANCE="+if(mode=="APPLY")"MEASURED" else "NOT_RUN")
                    appendLine("R603_APP_TOTAL_BEFORE="+(before?:"UNKNOWN"))
                    appendLine("R603_APP_TOTAL_AFTER="+(after?:"UNKNOWN"))
                    appendLine("R603_STORAGE_TARGET="+if(after==null)"UNKNOWN" else if(after<=R553StorageOptimization.TARGET)"MET" else "NOT_MET")
                    appendLine("R603_SHARED_CAS=PROTECTED")
                    appendLine("DELETE="+if(mode=="APPLY")"YES_OLD_AND_INTERRUPTED_EXPO_ONLY" else "NO")
                    appendLine("PRODUCTION_ACTIVATION=NO")
                }
            }
        }
    }
}
