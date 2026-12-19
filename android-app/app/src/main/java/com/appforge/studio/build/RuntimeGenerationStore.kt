package com.appforge.studio.build

import java.io.File
import java.io.FileOutputStream
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.UUID
import org.json.JSONObject

/** Private build-root generations only. Never follows links while copying/deleting. Original projects stay outside. */
internal class RuntimeGenerationStore @JvmOverloads constructor(private val active:File,private val defaultAvailableBytes:()->Long={requireNotNull(active.parentFile).canonicalFile.usableSpace}) {
    private val parent=requireNotNull(active.absoluteFile.parentFile)
    private val journal=File(parent,".module-generation.json")
    private val archiveJournal=File(parent,".r74-archive-compaction.json")
    private val tmpRecoveryJournal=File(parent,".r78d-tmp-recovery.json")
    private fun requireNoTmpRecovery() {
        RecoveryPathAnchor.check(tmpRecoveryJournal)
        require(!Files.exists(tmpRecoveryJournal.toPath(),LinkOption.NOFOLLOW_LINKS)){"R78D_PENDING: karantina işlemini sürdürün."}
    }
    private fun requireNoArchiveCompaction() {
        RecoveryPathAnchor.check(archiveJournal)
        require(!Files.exists(archiveJournal.toPath(),LinkOption.NOFOLLOW_LINKS)){"R74_PENDING: arşiv optimizasyonunu yeniden çalıştırın."}
    }
    private fun checkAnchor(allowArchiveCompaction:Boolean=false,allowTmpRecovery:Boolean=false){
        require(!R87PersistentContent.hasMarker(active)){"R87_HYDRATE_REQUIRED"}
        require(active.absoluteFile==active.canonicalFile && active.parentFile.canonicalFile==parent && active.isDirectory && !Files.isSymbolicLink(parent.toPath())){"R539_ACTIVE_ROOT_INVALID"}
        if(!allowArchiveCompaction)requireNoArchiveCompaction()
        if(!allowTmpRecovery)requireNoTmpRecovery()
    }
    private fun child(name:String):File {require(name.matches(Regex("\\.v3-(stage|previous|discard)-[0-9a-f-]{36}")));return File(parent,name)}
    private fun atomicWrite(target:File,bytes:ByteArray,availableBytes:()->Long=defaultAvailableBytes) {
        require(!Files.isSymbolicLink(parent.toPath()) && !Files.isSymbolicLink(target.toPath()))
        require(availableBytes()>bytes.size+65536L){"Generation günlüğü için yeterli depolama yok; önceki kayıt korunur."}
        val tmp=File(target.path+".tmp");require(!Files.isSymbolicLink(tmp.toPath()))
        try {
            FileOutputStream(tmp).use{it.write(bytes);it.fd.sync()}
            Files.move(tmp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            RuntimeFileClone.sync(parent,true)
        } catch(e:Throwable) {
            if(!Files.isSymbolicLink(tmp.toPath()))Files.deleteIfExists(tmp.toPath())
            throw e
        }
    }
    private fun write(value:JSONObject,availableBytes:()->Long=defaultAvailableBytes)=atomicWrite(journal,value.toString().toByteArray(Charsets.UTF_8),availableBytes)
    private val activeSeal=File(parent,".v3-active-generation.json")
    private fun seal(digest:String,availableBytes:()->Long=defaultAvailableBytes) {
        require(digest.matches(Regex("[a-f0-9]{64}")))
        atomicWrite(activeSeal,JSONObject().put("schema",1).put("active",active.name).put("digest",digest).toString().toByteArray(Charsets.UTF_8),availableBytes)
    }
    private fun verifyActiveSeal(canceled:()->Unit={}):String {
        require(activeSeal.isFile && !Files.isSymbolicLink(activeSeal.toPath()) && activeSeal.length()<8192){"R539_GENERATION_SEAL_MISSING_OR_INVALID"}
        val j=JSONObject(activeSeal.readText());require(j.getInt("schema")==1 && j.getString("active")==active.name){"R539_GENERATION_SEAL_IDENTITY_MISMATCH"}
        val actual=treeDigest(inventory(active,canceled))
        require(actual==j.getString("digest")){"R539_GENERATION_SEAL_MISMATCH"}
        return actual
    }
    /** Read-only evidence; no recovery, resealing or cleanup is invoked. Caller excludes mutations. */
    internal fun reviewArchiveSeal(canceled:()->Unit={}) {
        verifiedGenerationDigest(canceled)
    }

    /** Return the verified full inventory digest, never just an asserted seal string. */
    internal fun verifiedGenerationDigest(canceled:()->Unit={}):String {
        checkAnchor()
        for(control in listOf(journal,File(parent,".rootfs-activation.json"))) {
            RecoveryPathAnchor.check(control)
            require(!Files.exists(control.toPath(),LinkOption.NOFOLLOW_LINKS)){"PENDING_GENERATION"}
        }
        canceled()
        return verifyActiveSeal(canceled)
    }
    internal data class SealDiagnostic(val matches:Boolean,val expected:String,val actual:String,val entries:Int,
        val newer:Int,val areas:Map<String,Int>,val knownPaths:List<String>)
    /** Historical seals contain only a digest, not a prior file manifest.
     * Timestamp hints are not evidence of which bytes/permissions changed. */
    internal fun diagnoseSeal(canceled:()->Unit={}):SealDiagnostic {
        checkAnchor()
        for(control in listOf(journal,File(parent,".rootfs-activation.json"),activeSeal)) RecoveryPathAnchor.check(control)
        require(!journal.exists() && !File(parent,".rootfs-activation.json").exists())
        require(activeSeal.isFile && activeSeal.length() in 1..8192)
        val j=JSONObject(activeSeal.readText())
        require(j.getInt("schema")==1 && j.getString("active")==active.name)
        val expected=j.getString("digest")
        require(expected.matches(Regex("[a-f0-9]{64}")))
        val current=inventory(active,canceled)
        val actual=treeDigest(current)
        val since=Files.getLastModifiedTime(activeSeal.toPath(),LinkOption.NOFOLLOW_LINKS).toMillis()
        val areas=sortedMapOf<String,Int>();val known=mutableListOf<String>();var newer=0
        if(actual!=expected)for((relative,_) in current) {
            canceled()
            val path=if(relative.isEmpty())active.toPath() else File(active,relative).toPath()
            val mtime=Files.getLastModifiedTime(path,LinkOption.NOFOLLOW_LINKS).toMillis()
            val ctime=runCatching{(Files.getAttribute(path,"unix:ctime",LinkOption.NOFOLLOW_LINKS) as java.nio.file.attribute.FileTime).toMillis()}.getOrDefault(mtime)
            if(maxOf(mtime,ctime)<=since)continue
            newer++
            val area=when {
                relative.isEmpty()->"ROOT_DIRECTORY"
                relative=="root/.gnupg" || relative.startsWith("root/.gnupg/")->"GNUPG"
                relative=="root/.cache" || relative.startsWith("root/.cache/")->"ROOT_CACHE"
                relative.substringBefore('/') in setOf("dev","proc","tmp","run","etc","usr","var","root","opt","workspace")->relative.substringBefore('/')
                else->"OTHER"
            }
            areas[area]=(areas[area]?:0)+1
            if(relative in setOf("dev","dev/null","dev/zero","dev/random","dev/urandom","dev/tty","proc","tmp","run","workspace","etc/mtab","etc/ld.so.cache","root/.gnupg","root/.cache","root/.profile","root/.bash_history","var/lib/dpkg/status","var/log/dpkg.log","var/log/apt/history.log"))known.add(relative)
        }
        return SealDiagnostic(actual==expected,expected,actual,current.size,newer,areas,known)
    }
    /** Incident-specific read-only proof. No timestamp can authorize removal.
     * The only accepted projection reproduces the PREEXISTING whole-tree seal. */
    internal fun proveTmpRecovery(expectedIncident:String,observedIncident:String,canceled:()->Unit={}):R78CTmpProof.Result {
        checkAnchor()
        for(control in listOf(journal,File(parent,".rootfs-activation.json"),activeSeal))RecoveryPathAnchor.check(control)
        require(!journal.exists() && !File(parent,".rootfs-activation.json").exists())
        require(activeSeal.isFile && activeSeal.length() in 1..8192)
        val record=JSONObject(activeSeal.readText())
        require(record.getInt("schema")==1 && record.getString("active")==active.name)
        val expected=record.getString("digest")
        val current=inventory(active,canceled)
        val actual=treeDigest(current)
        require(expected==expectedIncident && actual==observedIncident){"R78C_INCIDENT_FINGERPRINT_CHANGED"}
        val tmp=File(active,"tmp");RecoveryPathAnchor.check(tmp)
        require(current["tmp"]?.kind=="directory")
        val names=current.keys.filter{it.startsWith("tmp/") && it.count{c->c=='/'}==1}.sorted()
        val since=Files.getLastModifiedTime(activeSeal.toPath(),LinkOption.NOFOLLOW_LINKS).toMillis()
        val newer=linkedSetOf<String>()
        for(relative in current.keys.filter{it.startsWith("tmp/")}) {
            canceled()
            val path=File(active,relative).toPath()
            val mtime=Files.getLastModifiedTime(path,LinkOption.NOFOLLOW_LINKS).toMillis()
            val ctime=runCatching{(Files.getAttribute(path,"unix:ctime",LinkOption.NOFOLLOW_LINKS) as java.nio.file.attribute.FileTime).toMillis()}.getOrDefault(mtime)
            if(maxOf(mtime,ctime)>since)newer.add("tmp/"+relative.removePrefix("tmp/").substringBefore('/'))
        }
        val candidates=if(names.size<=8)names else names.filter{it in newer}
        val proof=R78CTmpProof.search(current,expected,candidates,::treeDigest,canceled)
        require(treeDigest(inventory(active,canceled))==actual && JSONObject(activeSeal.readText()).getString("digest")==expected){"R78C_CONCURRENT_CHANGE"}
        return proof
    }
    internal data class TmpRecovery(val bytes:Long,val originalSeal:String,val resumed:Boolean)
    /** Exact incident, one regular immediate tmp file, atomic rename, durable
     * intent and retained evidence. Never changes the original seal. */
    internal fun quarantineProvenTmp(expected:String,observed:String,bytes:Long,
        verify:()->Unit,canceled:()->Unit={},fault:(String)->Unit={}):TmpRecovery =
        RuntimeMutationLock.acquire(parent).use {
            checkAnchor(allowTmpRecovery=true)
            require(expected.matches(Regex("[a-f0-9]{64}")) && observed.matches(Regex("[a-f0-9]{64}")) && expected!=observed && bytes in 1..65536)
            val retained=File(parent,".r78d-quarantined-file")
            val complete=File(parent,".r78d-tmp-recovery-complete.json")
            for(f in listOf(journal,File(parent,".rootfs-activation.json"),activeSeal,tmpRecoveryJournal,retained,complete,File(tmpRecoveryJournal.path+".tmp"),File(active,"tmp")))RecoveryPathAnchor.check(f)
            require(!journal.exists() && !File(parent,".rootfs-activation.json").exists())
            require(activeSeal.isFile && activeSeal.length() in 1..8192)
            val originalSeal=activeSeal.readText()
            val sealRecord=JSONObject(originalSeal)
            require(sealRecord.getInt("schema")==1 && sealRecord.getString("active")==active.name && sealRecord.getString("digest")==expected)
            val current=inventory(active,canceled)
            require(current["tmp"]?.kind=="directory")
            fun record(f:File):JSONObject {
                require(f.isFile && f.length() in 1..8192)
                return JSONObject(f.readText()).also {
                    require(it.getInt("schema")==1 && it.getString("expected")==expected && it.getString("observed")==observed && it.getLong("bytes")==bytes)
                }
            }
            fun parseEntry(j:JSONObject)=Entry("file",j.getLong("bytes"),j.getString("sha"),j.getBoolean("executable"),j.getString("permissions"))
            fun relative(j:JSONObject)=j.getString("relative").also {
                require(it.matches(Regex("tmp/[^/]+")) && it !in setOf("tmp/.","tmp/.."))
            }
            fun retainedMatches(e:Entry):Boolean {
                RecoveryPathAnchor.check(retained)
                return Files.isRegularFile(retained.toPath(),LinkOption.NOFOLLOW_LINKS) && retained.length()==e.size &&
                    VerifiedModuleDownload.sha(retained)==e.digest && Files.isExecutable(retained.toPath())==e.executable &&
                    Files.getPosixFilePermissions(retained.toPath(),LinkOption.NOFOLLOW_LINKS).map{it.name}.sorted().joinToString(",")==e.permissions
            }
            if(complete.exists()) {
                require(!tmpRecoveryJournal.exists())
                val j=record(complete);val rel=relative(j);val e=parseEntry(j)
                require(current[rel]==null && treeDigest(current)==expected && treeDigest(current+mapOf(rel to e))==observed && retainedMatches(e))
                verify()
                require(activeSeal.readText()==originalSeal)
                return@use TmpRecovery(bytes,expected,true)
            }
            val resumed=tmpRecoveryJournal.exists()
            val j=if(resumed)record(tmpRecoveryJournal) else {
                require(!retained.exists() && treeDigest(current)==observed)
                val proof=proveTmpRecovery(expected,observed,canceled)
                require(proof.status=="EXACT_ORIGINAL_SEAL" && proof.matches==1 && proof.selected.size==1 && proof.entries==1 && proof.bytes==bytes)
                val rel=proof.selected.single()
                val e=current.getValue(rel)
                require(e.kind=="file" && e.size==bytes && e.digest.matches(Regex("[a-f0-9]{64}")))
                require(treeDigest(current-rel)==expected)
                verify()
                JSONObject().put("schema",1).put("expected",expected).put("observed",observed).put("relative",rel)
                    .put("bytes",bytes).put("sha",e.digest).put("executable",e.executable).put("permissions",e.permissions).also {
                        atomicWrite(tmpRecoveryJournal,it.toString().toByteArray(Charsets.UTF_8))
                    }
            }
            val rel=relative(j);val e=parseEntry(j);val source=File(active,rel)
            RecoveryPathAnchor.check(source)
            require(treeDigest(current+mapOf(rel to e))==observed && treeDigest(current-rel)==expected){"R78D_UNRELATED_DRIFT"}
            canceled()
            if(current[rel]!=null) {
                require(current[rel]==e && inspectRelative(rel)==e && !retained.exists())
                require(treeDigest(inventory(active,canceled))==observed && activeSeal.readText()==originalSeal)
                RuntimeFileClone.sync(source)
                fault("before-move")
                Files.move(source.toPath(),retained.toPath(),StandardCopyOption.ATOMIC_MOVE)
                RuntimeFileClone.sync(parent,true)
                RuntimeFileClone.sync(requireNotNull(source.parentFile),true)
                fault("after-move")
            } else require(retainedMatches(e))
            require(retainedMatches(e) && !Files.exists(source.toPath(),LinkOption.NOFOLLOW_LINKS))
            RuntimeFileClone.sync(retained)
            RuntimeFileClone.sync(parent,true)
            RuntimeFileClone.sync(requireNotNull(source.parentFile),true)
            require(treeDigest(inventory(active,canceled))==expected && activeSeal.readText()==originalSeal){"R78D_FINAL_SEAL_MISMATCH"}
            verify()
            require(!complete.exists())
            Files.move(tmpRecoveryJournal.toPath(),complete.toPath(),StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(parent,true)
            TmpRecovery(bytes,expected,resumed)
        }
    /** Use a disposable independent copy for native probes; never activate it.
     * Both original digest and full clone inventory must match before execution. */
    internal suspend fun <T> withDiagnosticClone(scratchParent:File,canceled:()->Unit={},sourceFor:(String)->File?={null},candidateSeal:(()->String)?=null,candidateInventory:(()->R540PathStableGeneration.VerifiedInventory)?=null,timing:(String)->Unit={},scratchOwner:((File)->Unit)?=null,fast:R609Scratch?=null,packedCopy:((File,Map<String,Entry>,String)->Unit)?=null,action:suspend(File)->T):T {
        require(candidateSeal==null || candidateInventory==null)
        require(fast==null || (candidateInventory!=null && scratchOwner!=null && packedCopy==null))
        fun recheckCandidate():String= candidateInventory?.invoke()?.digest ?: requireNotNull(candidateSeal).invoke()
        fun measured(name:String,started:Long){
            runCatching{timing("R548_CLONE_"+name+"_MS="+((System.nanoTime()-started)/1_000_000L))}
        }
        val leaseStart=System.nanoTime()
        return RuntimeMutationLock.acquire(parent).use {
            measured("LOCK_WAIT",leaseStart)
            val initialSealStart=System.nanoTime()
            // Same attempt, same locked root, full verified inventory. No
            // metadata-only shortcut and no persisted trust across attempts.
            val initialVerified=candidateInventory?.invoke()
            val stableSeal=initialVerified?.digest ?: candidateSeal?.invoke()
            if(stableSeal==null)reviewArchiveSeal(canceled)
            measured("INITIAL_SEAL",initialSealStart)
            RecoveryPathAnchor.check(scratchParent)
            require(scratchParent.isDirectory && !scratchParent.toPath().startsWith(active.toPath()) &&
                !scratchParent.toPath().startsWith(parent.toPath()))
            val sourceInventoryStart=System.nanoTime()
            val before=initialVerified?.entries ?: inventory(active,canceled)
            if(initialVerified!=null){
                require(treeDigest(before)==stableSeal){"R548_VERIFIED_INVENTORY_DIGEST"}
                runCatching{timing("R548_CLONE_SOURCE_INVENTORY_REUSED=YES")}
            }
            measured("SOURCE_INVENTORY",sourceInventoryStart)
            require(scratchParent.usableSpace>before.values.sumOf{it.size}+256L*1024*1024){"R78B_CLONE_SPACE"}
            val outer=Files.createTempDirectory(scratchParent.toPath(),"r78b-native-").toFile()
            val clone=File(outer,"rootfs")
            var registered=false
            try {
                if(scratchOwner!=null){scratchOwner(outer);registered=true}
                val copyStart=System.nanoTime()
                if(packedCopy!=null){
                    packedCopy(clone,before,requireNotNull(stableSeal))
                    timing("R604_CLONE_SOURCE=COMPRESSED_SHARED_PAYLOAD")
                }else if(fast!=null && fast.backend.workers>=2){
                    R609Copy.materialize(active,clone,before,canceled,timing)
                }else copyTree(active,clone,canceled,availableBytes={scratchParent.usableSpace},probeParent=outer,sourceFor=sourceFor,durable=stableSeal==null,scratchReport={line->runCatching{timing(line)}})
                measured("COPY",copyStart)
                val cloneInventoryStart=System.nanoTime()
                val requiresRebase=stableSeal!=null && before.keys.any{it.startsWith(".l2s/")}
                // The Termux verifier itself independently reads and compares
                // the raw clone, then re-reads the projected tree. Do not hash
                // the same raw clone twice; never skip its independent check.
                if(!requiresRebase){
                    if(fast==null)require(inventory(clone,canceled)==before){"R78B_CLONE_MISMATCH"}
                    else {
                        require(fast.inventory(clone,canceled)==before){"R78B_CLONE_MISMATCH"}
                        fast.bind(clone,before)
                    }
                }
                else runCatching{timing("R548_CLONE_RAW_INVENTORY_GATE=TERMUX_VERIFIER")}
                measured("CLONE_INVENTORY",cloneInventoryStart)
                val preActionStart=System.nanoTime()
                if(stableSeal==null)reviewArchiveSeal(canceled) else {
                    require(recheckCandidate()==stableSeal)
                    require(treeDigest(before)==stableSeal)
                    if(requiresRebase)R540TermuxCopySeal.verifyAndRebase(active,clone,stableSeal,canceled,expectedRaw=before,fast=fast)
                    else require(TermuxLinkRebase.validatedLocalMembers(clone.toPath()).isEmpty())
                }
                measured("PRE_ACTION_SEAL_REBASE",preActionStart)
                canceled()
                action(clone)
            } finally {
                val cleanupStart=System.nanoTime()
                try {
                    // Walk without following any guest symlink.
                    if(registered)R549ScratchLifecycle.removeOwned(scratchParent,outer)
                    else Files.walkFileTree(outer.toPath(),object:SimpleFileVisitor<Path>() {
                        override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult {
                            val mode=Files.getPosixFilePermissions(dir).toMutableSet()
                            mode.add(java.nio.file.attribute.PosixFilePermission.OWNER_WRITE)
                            mode.add(java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE)
                            Files.setPosixFilePermissions(dir,mode)
                            return FileVisitResult.CONTINUE
                        }
                        override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult {Files.delete(file);return FileVisitResult.CONTINUE}
                        override fun postVisitDirectory(dir:Path,error:java.io.IOException?):FileVisitResult {if(error!=null)throw error;Files.delete(dir);return FileVisitResult.CONTINUE}
                    })
                } finally {
                    measured("CLEANUP",cleanupStart)
                    val finalSealStart=System.nanoTime()
                    if(stableSeal==null)reviewArchiveSeal() else require(recheckCandidate()==stableSeal)
                    measured("FINAL_SEAL",finalSealStart)
                }
            }
        }
    }
    /**
     * Compact only caller-approved pinned install archives. Reconstruct the exact
     * old inventory from the journal and current tree on every resumed invocation.
     * Never bless unrelated tree changes. Existing rollback snapshots stay intact.
     */
    internal fun compactInstallArchives(pins:List<R70SharedArchives.Pin>,central:File,
        verify:()->Unit,canceled:()->Unit={},fault:(String)->Unit={}):Pair<Int,Long> =
        RuntimeMutationLock.acquire(parent).use {
        checkAnchor(allowArchiveCompaction=true)
        require(central.name==R70SharedArchives.DIRECTORY)
        RecoveryPathAnchor.check(central)
        require(central.isDirectory && pins.isNotEmpty() && pins.size<=16)
        val approved=pins.associateBy{"opt/appforge-device/cache/"+it.name}
        require(approved.size==pins.size && pins.all{it.name.matches(Regex("[A-Za-z0-9_.-]+")) && it.name !in setOf(".","..") && it.sha.matches(Regex("[a-f0-9]{64}"))})
        for(control in listOf(journal,File(parent,".rootfs-activation.json"),archiveJournal,activeSeal)) {
            RecoveryPathAnchor.check(control)
        }
        require(!Files.exists(journal.toPath(),LinkOption.NOFOLLOW_LINKS) &&
            !Files.exists(File(parent,".rootfs-activation.json").toPath(),LinkOption.NOFOLLOW_LINKS))
        require(activeSeal.isFile && activeSeal.length() in 1..8192)
        val sealRecord=JSONObject(activeSeal.readText())
        require(sealRecord.getInt("schema")==1 && sealRecord.getString("active")==active.name)
        val sealDigest=sealRecord.getString("digest")
        val current=inventory(active,canceled)
        val records=linkedMapOf<String,Entry>()
        fun validateCentral(relative:String,entry:Entry) {
            val pin=approved.getValue(relative)
            require(entry.kind=="file" && entry.digest==pin.sha && entry.size in 1..(2L*1024*1024*1024))
            require(pin.bytes==null || pin.bytes==entry.size)
            val guest=File(active,relative)
            RecoveryPathAnchor.check(guest)
            val objectFile=R70SharedArchives.objectFile(central,pin.sha)
            require(VerifiedArtifactCache.matches(objectFile,pin.sha,entry.size,2L*1024*1024*1024)){"R74_CENTRAL_MISMATCH:"+pin.name}
            if(Files.exists(guest.toPath(),LinkOption.NOFOLLOW_LINKS)) {
                require(!Files.isSameFile(guest.toPath(),objectFile.toPath())){"R74_SHARED_INODE"}
            }
        }
        val beforeDigest:String
        val afterDigest:String
        if(archiveJournal.exists()) {
            require(archiveJournal.isFile && archiveJournal.length() in 1..32768)
            val j=JSONObject(archiveJournal.readText())
            require(j.getInt("schema")==1 && j.getString("active")==active.name)
            beforeDigest=j.getString("before");afterDigest=j.getString("after")
            val files=j.getJSONObject("files")
            require(files.length() in 1..approved.size)
            for(relative in files.keys()) {
                require(relative in approved)
                val e=files.getJSONObject(relative)
                val entry=Entry("file",e.getLong("size"),e.getString("digest"),e.getBoolean("executable"),e.getString("permissions"))
                require(current[relative]==null || current[relative]==entry){"R74_GUEST_CHANGED"}
                validateCentral(relative,entry)
                records[relative]=entry
            }
            require(treeDigest(current+records)==beforeDigest && treeDigest(current-records.keys)==afterDigest){"R74_UNRELATED_CHANGE"}
            require(sealDigest==beforeDigest || (sealDigest==afterDigest && records.keys.none{it in current})){"R74_SEAL_CHANGED"}
        } else {
            beforeDigest=treeDigest(current)
            require(sealDigest==beforeDigest){"R74_EXISTING_SEAL_MISMATCH"}
            for(relative in approved.keys) {
                canceled()
                val entry=current[relative]?:continue
                validateCentral(relative,entry)
                records[relative]=entry
            }
            verify()
            if(records.isEmpty())return@use 0 to 0L
            afterDigest=treeDigest(current-records.keys)
            val files=JSONObject()
            for((relative,e) in records)files.put(relative,JSONObject().put("size",e.size).put("digest",e.digest).put("executable",e.executable).put("permissions",e.permissions))
            val j=JSONObject().put("schema",1).put("active",active.name).put("before",beforeDigest).put("after",afterDigest).put("files",files)
            atomicWrite(archiveJournal,j.toString().toByteArray(Charsets.UTF_8))
        }
        verify()
        fault("journal")
        var removed=0;var bytes=0L
        for((relative,entry) in records) {
            canceled()
            val guest=File(active,relative)
            val pin=approved.getValue(relative)
            RuntimeMutationLock.acquire(central,".artifact-"+pin.sha+".lock").use {
                validateCentral(relative,entry)
                val objectFile=R70SharedArchives.objectFile(central,pin.sha)
                RuntimeFileClone.sync(objectFile);RuntimeFileClone.sync(central,true)
                if(Files.exists(guest.toPath(),LinkOption.NOFOLLOW_LINKS)) {
                    require(inspectRelative(relative)==entry){"R74_GUEST_CHANGED"}
                    Files.delete(guest.toPath())
                    RuntimeFileClone.sync(requireNotNull(guest.parentFile),true)
                    removed++;bytes=Math.addExact(bytes,entry.size)
                }
            }
            fault("archive-removed")
        }
        canceled()
        require(treeDigest(inventory(active,canceled))==afterDigest){"R74_FINAL_TREE_MISMATCH"}
        verify()
        for((relative,entry) in records)validateCentral(relative,entry)
        seal(afterDigest)
        fault("sealed")
        Files.delete(archiveJournal.toPath())
        RuntimeFileClone.sync(parent,true)
        removed to bytes
    }
    private fun cleanStaleTmpSidecars() {
        for(sidecar in listOf(File(journal.path+".tmp"),File(activeSeal.path+".tmp"),File(snapshotRegistry.path+".tmp"))) {
            require(!Files.isSymbolicLink(sidecar.toPath())){"Generation geçici dosyası symlink olamaz"}
            Files.deleteIfExists(sidecar.toPath())
        }
    }
    fun recover() = RuntimeMutationLock.acquire(parent).use { recoverLocked() }
    private fun recoverLocked() {
        require(!R87PersistentContent.hasMarker(active)){"R87_HYDRATE_REQUIRED"}
        requireNoArchiveCompaction()
        requireNoTmpRecovery()
        RecoveryPathAnchor.siblings(active,journal,activeSeal,snapshotRegistry,
            File(journal.path+".tmp"),File(activeSeal.path+".tmp"),File(snapshotRegistry.path+".tmp"))
        if(!journal.exists()){R239RollbackArchive.hydrateRegistered(parent);cleanStaleTmpSidecars();return}
        require(journal.isFile && !Files.isSymbolicLink(journal.toPath()) && journal.length()<8192)
        val j=JSONObject(journal.readText());require(j.getString("active")==active.name)
        val stage=child(j.getString("stage"));val old=child(j.getString("previous"))
        require(j.optInt("schema",0)==2){"Eski işlem günlüğünün bütünlük kanıtı yok; tüm ortamlar korundu, otomatik geçiş kapalı."}
        require(stage.name.startsWith(".v3-stage-") && old.name.startsWith(".v3-previous-")){"Generation journal yol rolleri geçersiz"}
        require(j.getString("module").matches(Regex("[A-Z0-9_:-]{1,100}")))
        val state=j.getString("state")
        require(state in setOf("COPYING","STAGED","COMMITTED"))
        require(j.getString("previousDigest").matches(Regex("[a-f0-9]{64}")))
        if(state!="COPYING")require(j.getString("stagedDigest").matches(Regex("[a-f0-9]{64}")))
        RecoveryPathAnchor.siblings(active,stage,old)
        require(state!="COPYING" || !old.exists()){"COPYING kaydı önceki generation geçişi içeremez"}
        // Only a discard recorded by THIS transaction can be automatically
        // reclaimed. Older/unowned quarantines are never silently erased.
        var ownedFailedActivation=j.optString("failedActivationDiscard","").takeIf{it.isNotEmpty()}?.let { name ->
            child(name).also { candidate ->
                require(candidate.name.startsWith(".v3-discard-"))
                RecoveryPathAnchor.siblings(active,candidate)
            }
        }
        // Validate the complete record before any temporary-file cleanup.
        if(state=="COMMITTED") {
            require(ownedFailedActivation==null) { "A completed generation cannot own a failed activation discard." }
            require(treeDigest(inventory(active,{}))==j.getString("stagedDigest")){"Aktifleştirme sonrası ortam değişmiş; kurtarma engellendi, dosyalar korundu."}
            seal(j.getString("stagedDigest"))
        } else if(old.exists()) {
            require(treeDigest(inventory(old,{}))==j.getString("previousDigest")){"Önceki generation bozuk; mevcut ortam değiştirilmedi."}
            if(active.exists()) {
                require(treeDigest(inventory(active,{}))==j.getString("stagedDigest")){"Yeni ortamda yabancı değişiklik var; kurtarma tüm dosyaları koruyarak durdu."}
                // Write an exact, transaction-bound cleanup target before moving
                // the failed activation. On process death, recovery can finish it.
                val failed=ownedFailedActivation ?: child(".v3-discard-${UUID.randomUUID()}").also {
                    j.put("failedActivationDiscard",it.name)
                    write(j)
                    ownedFailedActivation=it
                }
                require(!Files.exists(failed.toPath(),LinkOption.NOFOLLOW_LINKS))
                Files.move(active.toPath(),failed.toPath(),StandardCopyOption.ATOMIC_MOVE)
                RuntimeFileClone.sync(parent,true)
            }
            Files.move(old.toPath(),active.toPath(),StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(parent,true)
            seal(j.getString("previousDigest"))
        } else {
            if(state=="COPYING")checkAnchor()
            else require(treeDigest(inventory(active,{}))==j.getString("previousDigest")){"Çalışan ortam işlem sırasında değişmiş; kullanıcı verileri ve stage korundu."}
        }
        if(stage.exists()) {
            require(!Files.isSymbolicLink(stage.toPath()))
            val activeEntries=if(active.isDirectory)runCatching{inventory(active,{})}.getOrNull() else null
            // A journal-owned installation workspace is disposable if the active
            // tree has not changed. Installer-generated partial files must not
            // accumulate across retries. Never delete if switching is uncertain.
            if(state in setOf("COPYING","STAGED") && !old.exists() &&
                    activeEntries!=null && treeDigest(activeEntries)==j.getString("previousDigest")) {
                removeOwned(stage)
            } else {
                // Ownership/activation cannot be proven: keep data, fail closed.
                require(false) { "Kurulum geçişi belirsiz; aktif ortam ve stage korunuyor." }
            }
        }
        ownedFailedActivation?.let { failed ->
            // Original runtime has been restored. A current-generation discard
            // must exactly match the already journaled staged digest to be removed.
            require(state=="STAGED" && !old.exists() && active.isDirectory &&
                treeDigest(inventory(active,{}))==j.getString("previousDigest")) {
                "Etkin ortam doğrulanamadı; başarısız kurulum kopyası korunuyor."
            }
            if(Files.exists(failed.toPath(),LinkOption.NOFOLLOW_LINKS)) {
                require(treeDigest(inventory(failed,{}))==j.getString("stagedDigest")) {
                    "Başarısız kurulum dosyaları değişmiş; otomatik silinmedi."
                }
                removeOwned(failed)
            }
        }
        cleanStaleTmpSidecars()
        Files.delete(journal.toPath())
    }
    fun quarantinedDirectories():List<File> {
        checkAnchor()
        return parent.listFiles().orEmpty().filter{it.name.matches(Regex("\\.v3-discard-[0-9a-f-]{36}"))}.onEach{require(!Files.isSymbolicLink(it.toPath()))}.sortedBy{it.name}
    }
    fun quarantinedBytes():Long = quarantinedDirectories().sumOf{dir->inventory(dir,{}).values.sumOf{it.size}}
    /** Reviewable, explicitly approved failure-stage recovery. The backup URI must be
     *  selected by the user, reopened and verified before ANY source deletion.
     *  Rootfs and package caches are not removal targets.
     *  Toybox tar preserves Linux file modes and symlinks; it is never extracted here.
     */
    fun archiveAndPruneQuarantine(name:String,backup:java.io.OutputStream,
            reread:()->java.io.InputStream,canceled:()->Unit={}):Long = RuntimeMutationLock.acquire(parent).use {
        checkAnchor()
        val activationJournal=File(parent,".rootfs-activation.json")
        require(!journal.exists() && !Files.isSymbolicLink(journal.toPath()) &&
            !activationJournal.exists() && !Files.isSymbolicLink(activationJournal.toPath())){
            "Kesilmiş kurulum günlüğü var; hiçbir dosya silinmedi."
        }
        require(name.matches(Regex("\\.v3-discard-[0-9a-f-]{36}"))){"Yalnız tek bir karantina seçilebilir."}
        val target=child(name)
        require(target.isDirectory && !Files.isSymbolicLink(target.toPath())){"Karantina yok veya bağlantı içeriyor."}
        val activeBefore=inventory(active,canceled)
        val before=inventory(target,canceled)
        require(before.size>1){"Boş veya eksik karantina yedeklenmedi."}
        val bytes=before.values.sumOf{it.size}
        require(bytes>0){"Karantinanın içeriği doğrulanamadı."}
        val compressed=java.util.zip.GZIPOutputStream(backup)
        val initial=MessageDigest.getInstance("SHA-256")
        compressed.use { output ->
            streamTar(name,canceled) { chunk,n ->
                initial.update(chunk,0,n)
                output.write(chunk,0,n)
            }
        }
        val expected=initial.digest()
        // Read the actual user-selected archive back, checking gzip CRC and all raw TAR bytes.
        val replay=MessageDigest.getInstance("SHA-256")
        reread().use { input ->
            java.util.zip.GZIPInputStream(input).use { decoded ->
                val buf=ByteArray(65536)
                while(true){canceled();val n=decoded.read(buf);if(n<0)break;if(n>0)replay.update(buf,0,n)}
            }
        }
        require(java.util.Arrays.equals(expected,replay.digest())){"Yedek geri okunamadı veya içeriği değişti; karantina korundu."}
        // Recreate the archive from disk and compare its raw bytes to rule out a moving
        // source between backup and review. This never extracts untrusted symlinks.
        val after=MessageDigest.getInstance("SHA-256")
        streamTar(name,canceled) { chunk,n -> after.update(chunk,0,n) }
        require(java.util.Arrays.equals(expected,after.digest())){"Karantina yedekleme sırasında değişti; korunuyor."}
        canceled()
        require(!journal.exists() && !activationJournal.exists() &&
            inventory(active,canceled)==activeBefore){"Aktif Linux ortamı veya işlem günlüğü değişti; karantina korundu."}
        require(inventory(target,canceled)==before){"Karantina son kontrolde değişti; silinmedi."}
        require(target.parentFile.canonicalFile==parent && !Files.isSymbolicLink(target.toPath()))
        // The archive is verified at the selected document URI and remains with the user.
        // Explicit backup/cleanup consent has already been collected by the UI.
        removeOwned(target)
        require(inventory(active,canceled)==activeBefore){"Aktif ortam bütünlüğü değişti."}
        bytes
    }

    private fun streamTar(name:String,canceled:()->Unit,chunk:(ByteArray,Int)->Unit) {
        val executable=when {
            File("/system/bin/tar").canExecute()->"/system/bin/tar"
            File("/usr/bin/tar").canExecute()->"/usr/bin/tar" // desktop unit tests
            else->error("Güvenli TAR arşivleyici bulunamadı; silme yapılmadı.")
        }
        val proc=ProcessBuilder(executable,"-cf","-","-C",parent.absolutePath,name)
            .redirectError(ProcessBuilder.Redirect.to(File("/dev/null"))).start()
        try {
            proc.inputStream.use { source ->
                val buf=ByteArray(65536)
                while(true){canceled();val n=source.read(buf);if(n<0)break;if(n>0)chunk(buf,n)}
            }
            require(proc.waitFor(900,java.util.concurrent.TimeUnit.SECONDS) && proc.exitValue()==0){"TAR yedeklemesi başarısız; karantina korundu."}
        } finally { if(proc.isAlive)proc.destroyForcibly() }
    }
    /** Read-only, heavyweight SHA-256 comparison. Never count an unverified quarantine. */
    fun duplicateQuarantineBytes():Long {
        checkAnchor()
        require(!journal.exists()) { "Önce yarım kalmış generation işlemi kurtarılmalı." }
        val activeEntries=inventory(active,{})
        val bytes=activeEntries.values.sumOf{it.size}
        return quarantinedDirectories().sumOf { candidate ->
            if(runCatching { val entries=inventory(candidate,{});requireOwnedSnapshot(candidate,entries);entries }.getOrNull()==activeEntries) bytes else 0L
        }
    }
    /** User-approved and serialized by the manager. No symlinks followed; no non-identical tree removed. */
    fun pruneDuplicateQuarantines(canceled:()->Unit={}):Long = RuntimeMutationLock.acquire(parent).use {
        checkAnchor()
        require(!journal.exists()) { "Önce yarım kalmış generation işlemi kurtarılmalı." }
        val activeEntries=inventory(active,canceled)
        val bytes=activeEntries.values.sumOf{it.size}
        var reclaimed=0L
        for(candidate in quarantinedDirectories()) {
            canceled()
            if(runCatching { inventory(candidate,canceled) }.getOrNull()!=activeEntries) continue
            requireOwnedSnapshot(candidate,activeEntries)
            // Recheck both immediately before deletion. Files lacking exact proof are retained.
            require(!journal.exists() && inventory(active,canceled)==activeEntries)
            require(inventory(candidate,canceled)==activeEntries)
            removeOwned(candidate)
            reclaimed=Math.addExact(reclaimed,bytes)
        }
        return reclaimed
    }
    enum class CleanupScope { DUPLICATES, UNUSED, ALL }
    data class CleanupPlan(val activeDigest:String,val candidates:Map<String,String>,val logicalBytes:Long,val scope:CleanupScope=CleanupScope.DUPLICATES)
    fun duplicateCleanupPlan(canceled:()->Unit={}):CleanupPlan {
        checkAnchor();require(!journal.exists())
        val entries=inventory(active,canceled)
        val candidates=quarantinedDirectories().filter { candidate ->
            val contents=inventory(candidate,canceled)
            contents==entries && runCatching{requireOwnedSnapshot(candidate,contents)}.isSuccess
        }.associate{it.name to treeDigest(entries)}
        return CleanupPlan(treeDigest(entries),candidates,candidates.size*entries.values.sumOf{it.size})
    }
    fun unusedCleanupPlan(canceled:()->Unit={}):CleanupPlan {
        checkAnchor();require(!journal.exists())
        val keep=ModuleOwnershipStore(active).protectedSnapshots().toMutableSet()
        val latest=File(active,"opt/appforge-device/generations-v4/latest.json")
        if(latest.isFile)keep.add(R420GenerationRecord.read(latest).previous)
        val registered=registry()
        val snapshots=registered.keys().asSequence().map{child(it)}.filter{it.isDirectory}.toList()
        // Keep at least one *verified* rollback, regardless of wall-clock timestamps.
        val verified=snapshots.filter{candidate->runCatching{treeDigest(R239RollbackArchive.verifiedInventory(candidate,registered.getString(candidate.name),canceled))==registered.getString(candidate.name)}.getOrDefault(false)}
        if(snapshots.isNotEmpty())require(verified.isNotEmpty()){"Doğrulanmış geri alma yok; tüm kopyalar korundu."}
        if(keep.none{name->verified.any{it.name==name}})verified.maxByOrNull{it.lastModified()}?.let{keep.add(it.name)}
        val candidates=linkedMapOf<String,String>();var bytes=0L
        for(candidate in snapshots.filter{it.name !in keep && !R239RollbackArchive.packed(it)}) {
            canceled();val entries=inventory(candidate,canceled)
            if(runCatching{requireOwnedSnapshot(candidate,entries);require(treeDigest(entries)==registered.getString(candidate.name))}.isFailure)continue
            candidates[candidate.name]=treeDigest(entries);bytes=Math.addExact(bytes,entries.values.sumOf{it.size})
        }
        return CleanupPlan(treeDigest(inventory(active,canceled)),candidates,bytes,CleanupScope.UNUSED)
    }
    fun reviewedCleanupPlan(canceled:()->Unit={}):CleanupPlan {
        val duplicate=duplicateCleanupPlan(canceled);val unused=unusedCleanupPlan(canceled)
        require(duplicate.activeDigest==unused.activeDigest)
        return CleanupPlan(duplicate.activeDigest,duplicate.candidates+unused.candidates,Math.addExact(duplicate.logicalBytes,unused.logicalBytes),CleanupScope.ALL)
    }
    fun executeDuplicateCleanup(plan:CleanupPlan,canceled:()->Unit={}):Long = executeReviewedCleanup(plan,canceled)
    fun executeReviewedCleanup(plan:CleanupPlan,canceled:()->Unit={}):Long = RuntimeMutationLock.acquire(parent).use {
        val currentPlan=when(plan.scope){CleanupScope.DUPLICATES->duplicateCleanupPlan(canceled);CleanupScope.UNUSED->unusedCleanupPlan(canceled);CleanupScope.ALL->reviewedCleanupPlan(canceled)}
        require(currentPlan==plan){"Temizleme planı değişti; yeniden inceleme ve onay gerekli."}
        var removed=0L
        for((name,digest) in plan.candidates) {
            canceled();val target=child(name)
            val current=inventory(target,canceled)
            require(treeDigest(current)==digest && treeDigest(inventory(active,canceled))==plan.activeDigest)
            requireOwnedSnapshot(target,current)
            removeOwned(target);removed=Math.addExact(removed,current.values.sumOf{it.size})
            val records=registry();if(records.has(name)){records.remove(name);saveRegistry(records)}
        }
        removed
    }
    fun prepare(module:OfflineModuleId,availableBytes:()->Long=defaultAvailableBytes,canceled:()->Unit={}):Prepared=prepareOwner(module.name,availableBytes,canceled)
    fun prepareOwner(owner:String,availableBytes:()->Long=defaultAvailableBytes,canceled:()->Unit={}):Prepared {
        val lease=RuntimeMutationLock.acquire(parent)
        try {
        require(owner.matches(Regex("[A-Z0-9_:-]{1,100}")))
        recoverLocked();checkAnchor()
        RuntimeStorageBudget.requireAdmission(active,available=availableBytes())
        // The shared admission check above has already verified the old-snapshot
        // budget under the exclusive runtime mutation lock. Do not rescan it
        // with a divergent, unreportable second decision.
        val before=inventory(active,canceled)
        val bytes=before.values.sumOf{it.size}
        require(availableBytes()>bytes+256L*1024*1024){"İzole sürüm için yeterli depolama yok; çalışan modüller değişmedi."}
        val id=UUID.randomUUID().toString();val stage=child(".v3-stage-$id");val old=child(".v3-previous-$id")
        val j=JSONObject().put("active",active.name).put("stage",stage.name).put("previous",old.name).put("module",owner).put("state","COPYING").put("schema",2).put("previousDigest",treeDigest(before))
        write(j,availableBytes)
        try {
            copyTree(active,stage,canceled,availableBytes)
            check(inventory(stage,canceled)==before){"Sürüm kopyası bütünlüğü doğrulanamadı."}
            return Prepared(stage,old,j,before,canceled,availableBytes,lease)
        } catch(e:Throwable) {
            // Prepared.close does not exist yet. Recover the known clone even if its
            // post-copy inventory/cancellation check failed; preserve the original cause.
            try { recoverLocked() } catch(cleanup:Throwable) { e.addSuppressed(cleanup) }
            throw e
        }
        } catch(e:Throwable) {lease.close();throw e}
    }
    inner class Prepared internal constructor(val root:File,private val old:File,private val j:JSONObject,private val before:Map<String,Entry>,private val canceled:()->Unit,private val availableBytes:()->Long=defaultAvailableBytes,private val lease:java.io.Closeable):AutoCloseable {
        val previousRootName:String get()=old.name
        private var committed=false
        fun commit(verify:(File)->Unit,fault:(String)->Unit={}) {
            canceled();verify(root)
            require(inventory(active,canceled)==before){"Aktif ortam kopyalama sırasında değişti; kullanıcı verileri korunur, geçiş yapılmadı."}
            val after=inventory(root,canceled)
            val changed=(before.keys+after.keys).filter{before[it]!=after[it]}.sorted()
            val ownership=File(root,"opt/appforge-device/generations-v4")
            require(ownership.canonicalFile.toPath().startsWith(root.canonicalFile.toPath()))
            ownership.mkdirs()
            val latest=File(ownership,"latest.json");require(!Files.isSymbolicLink(latest.toPath()))
            R420GenerationRecord.write(latest,JSONObject().put("module",j.getString("module")).put("previous",old.name)
                .put("previousDigest",treeDigest(before)).put("changed",org.json.JSONArray(changed)).put("schema",1))
            registerSnapshot(old.name,treeDigest(before),availableBytes)
            val stagedDigest=treeDigest(inventory(root,canceled))
            j.put("stagedDigest",stagedDigest)
            j.put("state","STAGED");write(j,availableBytes);fault("before-switch")
            Files.move(active.toPath(),old.toPath(),StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(parent,true)
            try {
                fault("old-moved")
                Files.move(root.toPath(),active.toPath(),StandardCopyOption.ATOMIC_MOVE)
                RuntimeFileClone.sync(parent,true)
                fault("new-moved")
                j.put("state","COMMITTED");write(j,availableBytes);fault("committed-marker");seal(stagedDigest,availableBytes);committed=true;journal.delete()
            }catch(e:Throwable){recoverLocked();throw e}
        }
        override fun close(){try{if(!committed)recoverLocked()}finally{lease.close()}}
    }
    fun rollbackReason(module:OfflineModuleId):String?=runCatching {
        checkAnchor();require(!journal.exists()){"Kesilmiş işlem önce güvenle kurtarılmalı."}
        val f=File(active,"opt/appforge-device/generations-v4/latest.json")
        require(f.canonicalFile.toPath().startsWith(active.canonicalFile.toPath()))
        val j=R420GenerationRecord.read(f);require(j.module==module.name){"Yalnız son doğrulanmış modül işlemi geri alınabilir."}
        verifyActiveSeal()
        val old=child(j.previous)
        require(treeDigest(R239RollbackArchive.verifiedInventory(old,j.previousDigest))==j.previousDigest){"Önceki generation bütünlüğü bozuk."}
        null
    }.getOrElse{it.message?:"Generation doğrulanamadı."}
    fun rollbackAvailable(module:OfflineModuleId):Boolean=rollbackReason(module)==null
    fun rollback(module:OfflineModuleId,availableBytes:()->Long=defaultAvailableBytes,fault:(String)->Unit={},canceled:()->Unit={}) {
        RuntimeMutationLock.acquire(parent).use {
        recoverLocked();checkAnchor();require(rollbackReason(module)==null){rollbackReason(module)?:"Geri alma engellendi."}
        val record=R420GenerationRecord.read(File(active,"opt/appforge-device/generations-v4/latest.json"))
        val old=child(record.previous);val target=inventory(old,canceled)
        require(availableBytes()>target.values.sumOf{it.size}+256L*1024*1024){"Geri alma stage'i için depolama yetersiz; çalışan ortam korundu."}
        val before=inventory(active,canceled)
        val stage=child(".v3-stage-${UUID.randomUUID()}");val current=child(".v3-previous-${UUID.randomUUID()}")
        registerSnapshot(current.name,treeDigest(before),availableBytes)
        val j=JSONObject().put("schema",2).put("active",active.name).put("stage",stage.name).put("previous",current.name)
            .put("previousDigest",treeDigest(before)).put("stagedDigest",treeDigest(target)).put("module",module.name).put("state","COPYING")
        write(j,availableBytes)
        try {
            copyTree(old,stage,canceled,availableBytes);require(inventory(stage,canceled)==target);canceled()
            require(inventory(active,canceled)==before){"Aktif ortam geri alma sırasında değişti; geçiş engellendi."}
            j.put("state","STAGED");write(j,availableBytes);fault("before-switch")
            Files.move(active.toPath(),current.toPath(),StandardCopyOption.ATOMIC_MOVE);fault("old-moved")
            RuntimeFileClone.sync(parent,true)
            Files.move(stage.toPath(),active.toPath(),StandardCopyOption.ATOMIC_MOVE);fault("new-moved")
            RuntimeFileClone.sync(parent,true)
            j.put("state","COMMITTED");write(j,availableBytes);seal(j.getString("stagedDigest"),availableBytes);Files.delete(journal.toPath())
        }catch(e:Throwable){recoverLocked();throw e}
    }
    }
    private val snapshotRegistry=File(parent,".v3-snapshots.json")
    private fun registry():JSONObject {
        if(!snapshotRegistry.exists())return JSONObject()
        require(!Files.isSymbolicLink(snapshotRegistry.toPath()) && snapshotRegistry.length()<=1024*1024)
        return JSONObject(snapshotRegistry.readText())
    }
    private fun saveRegistry(j:JSONObject,availableBytes:()->Long=defaultAvailableBytes)=atomicWrite(snapshotRegistry,j.toString().toByteArray(Charsets.UTF_8),availableBytes)
    private fun registerSnapshot(name:String,digest:String,availableBytes:()->Long=defaultAvailableBytes) {val j=registry();require(j.length()<2048);j.put(name,digest);saveRegistry(j,availableBytes)}
    private fun requireOwnedSnapshot(root:File,entries:Map<String,Entry>) {
        val known=BaseRuntimeOwnership.paths(root).toMutableSet()
        require(known.isNotEmpty()){"Eski snapshot'ın vendor sahiplik envanteri yok; kullanıcı dosyaları korunur."}
        known.add(BaseRuntimeOwnership.FILE)
        known.add("opt/appforge-device/generations-v4/latest.json")
        known.addAll(OfflineModuleId.entries.map{"opt/appforge-device/modules-v3/${it.name}.json"})
        val ownership=File(root,"opt/appforge-device/ownership-v5")
        require(ownership.canonicalFile.toPath().startsWith(root.canonicalFile.toPath()))
        for(file in ownership.listFiles().orEmpty()) {
            require(!Files.isSymbolicLink(file.toPath()) && file.isFile && file.length()<=16L*1024*1024)
            val record=JSONObject(file.readText());require(record.getInt("schema")==1)
            val id=OfflineModuleId.valueOf(record.getString("module"));require(file.name==id.name+".json")
            val changes=record.getJSONObject("changes")
            for(key in changes.keys())if(!changes.getJSONObject(key).isNull("after"))known.add(key)
            known.add(file.relativeTo(root).invariantSeparatorsPath)
        }
        for((key,value) in entries) {
            if(key.isEmpty() || key in known)continue
            if(value.kind=="directory" && known.any{it.startsWith("$key/")})continue
            if(key=="opt/appforge-device/generations-v4/latest.json" && value.kind=="file")continue
            if(key.startsWith("opt/appforge-device/modules-v3/") && key.substringAfterLast('/') in OfflineModuleId.entries.map{it.name+".json"} && value.kind=="file")continue
            require(false){"Snapshot içinde kullanıcıya ait/sahipsiz içerik var; otomatik temizlenmez: $key"}
        }
    }
    fun minimumStagingBytes():Long {
        checkAnchor();var bytes=256L*1024*1024;var count=0
        Files.walkFileTree(active.toPath(),object:SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult {require(++count<=250000);return FileVisitResult.CONTINUE}
            override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult {require(++count<=250000);if(attrs.isRegularFile)bytes=Math.addExact(bytes,attrs.size());return FileVisitResult.CONTINUE}
        });return bytes
    }
    fun prunableBytes(protected:Set<String>,retain:Int=1):Long {
        checkAnchor();require(!journal.exists() && retain in 1..10)
        val j=registry();val keep=protected.toMutableSet()
        val latest=File(active,"opt/appforge-device/generations-v4/latest.json")
        require(latest.canonicalFile.toPath().startsWith(active.canonicalFile.toPath()))
        if(latest.isFile)keep.add(R420GenerationRecord.read(latest).previous)
        val candidates=j.keys().asSequence().map{child(it)}.filter{it.isDirectory}.sortedByDescending{it.lastModified()}.toList()
        keep.addAll(candidates.take(retain).map{it.name})
        return candidates.filter{it.name !in keep && !R239RollbackArchive.packed(it)}.sumOf{candidate->
            val files=inventory(candidate,{});requireOwnedSnapshot(candidate,files);require(treeDigest(files)==j.getString(candidate.name)){"Eski snapshot değiştirilmiş; silinebilir alan doğrulanamadı."};files.values.sumOf{it.size}
        }
    }
    fun pruneUnused(protected:Set<String>,retain:Int=1,canceled:()->Unit={}):Long = RuntimeMutationLock.acquire(parent).use {
        recoverLocked();checkAnchor();require(retain in 1..10)
        val j=registry();val keep=protected.toMutableSet()
        for(name in j.keys().asSequence().toList()) {
            val candidate=child(name)
            if(!candidate.exists() && !Files.isSymbolicLink(candidate.toPath())) {
                val obsolete=File(parent,name+".prune.json");require(!Files.isSymbolicLink(obsolete.toPath()));Files.deleteIfExists(obsolete.toPath());j.remove(name)
            }
        }
        saveRegistry(j)
        val latest=File(active,"opt/appforge-device/generations-v4/latest.json")
        require(latest.canonicalFile.toPath().startsWith(active.canonicalFile.toPath()))
        if(latest.isFile)keep.add(R420GenerationRecord.read(latest).previous)
        val candidates=j.keys().asSequence().map{child(it)}.filter{it.isDirectory}.sortedByDescending{it.lastModified()}.toList()
        keep.addAll(candidates.take(retain).map{it.name})
        var freed=0L
        for(candidate in candidates.filter{it.name !in keep}) {
            canceled();require(!Files.isSymbolicLink(candidate.toPath()))
            val planFile=File(parent,candidate.name+".prune.json");require(!Files.isSymbolicLink(planFile.toPath()))
            val expected:Map<String,Entry>
            if(planFile.exists()) {
                require(planFile.length()<=64L*1024*1024);val plan=JSONObject(planFile.readText());require(plan.optBoolean("ownershipValidated",false)){"Eski temizleme planının sahiplik kanıtı yok; dosyalar korundu."};val entries=plan.getJSONObject("entries")
                expected=entries.keys().asSequence().associateWith{key->val e=entries.getJSONObject(key);Entry(e.getString("kind"),e.getLong("size"),e.getString("digest"),e.getBoolean("executable"),e.getString("permissions"))}
            }else {
                expected=inventory(candidate,canceled)
                requireOwnedSnapshot(candidate,expected)
                require(treeDigest(expected)==j.getString(candidate.name)){"Eski sürüm değişmiş; temizlenmedi."}
                val entries=JSONObject();for((key,e) in expected)entries.put(key,JSONObject().put("kind",e.kind).put("size",e.size).put("digest",e.digest).put("executable",e.executable).put("permissions",e.permissions))
                val bytes=JSONObject().put("ownershipValidated",true).put("entries",entries).toString().toByteArray();require(bytes.size<=64*1024*1024)
                atomicWrite(planFile,bytes)
            }
            require(treeDigest(expected)==j.getString(candidate.name))
            val current=inventory(candidate,canceled)
            require(current.all{(key,value)->
                val old=expected[key]
                old==value || old!=null && old.kind=="directory" && value.kind=="directory" && value.permissions.split(',').toSet()==(old.permissions.split(',').filter{it.isNotEmpty()}.toSet()+setOf("OWNER_WRITE","OWNER_EXECUTE"))
            }){"Eski snapshot içinde yabancı/değişmiş dosya var; temizleme durdu."}
            canceled();freed+=current.values.sumOf{it.size};removeOwned(candidate)
            Files.delete(planFile.toPath());j.remove(candidate.name);saveRegistry(j)
        }
        return freed
    }
    internal data class Entry(val kind:String,val size:Long,val digest:String,val executable:Boolean,val permissions:String)
    internal fun treeDigest(map:Map<String,Entry>):String = R525Digest.linesSha(map.toSortedMap().entries.asSequence().map{"${it.key}\t${it.value}"})
    internal fun inspectRelative(relative:String):Entry? {
        require(relative.isNotEmpty() && !File(relative).isAbsolute && relative.split('/').none{it==".."||it=="."||it.isEmpty()})
        val file=File(active,relative);require(file.parentFile.canonicalFile.toPath().startsWith(active.canonicalFile.toPath()))
        val path=file.toPath();if(!Files.exists(path,LinkOption.NOFOLLOW_LINKS))return null
        if(Files.isSymbolicLink(path))return Entry("link",0,Files.readSymbolicLink(path).toString(),false,"")
        val attributes=Files.readAttributes(path,BasicFileAttributes::class.java,LinkOption.NOFOLLOW_LINKS)
        require(attributes.isDirectory || attributes.isRegularFile)
        return Entry(if(attributes.isDirectory)"directory" else "file",if(attributes.isDirectory)0 else attributes.size(),if(attributes.isDirectory)"" else VerifiedModuleDownload.sha(file),Files.isExecutable(path),Files.getPosixFilePermissions(path,LinkOption.NOFOLLOW_LINKS).map{it.name}.sorted().joinToString(","))
    }
    internal fun snapshot():Map<String,Entry> = inventory(active,{})
    internal fun acceptanceInventory(canceled:()->Unit={}):Map<String,Entry> = inventory(active,canceled)
    internal fun diagnosticInventory(canceled:()->Unit={}):Map<String,Entry> {
        reviewArchiveSeal(canceled)
        val entries=inventory(active,canceled)
        require(treeDigest(entries)==JSONObject(activeSeal.readText()).getString("digest")){"R79_INVENTORY_CHANGED"}
        return entries
    }
    internal fun profileInventory(canceled:()->Unit,profile:R606Profile)=inventory(active,canceled,profile)
    private fun inventory(root:File,canceled:()->Unit,profile:R606Profile?=null):Map<String,Entry> {
        require(root.isDirectory && !Files.isSymbolicLink(root.toPath()))
        val result=sortedMapOf<String,Entry>()
        val hasher=R525Digest.FileHasher()
        Files.walkFileTree(root.toPath(),object:SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult {canceled();require(result.size<250000);result[root.toPath().relativize(dir).toString()]=Entry("directory",0,"",Files.isExecutable(dir),Files.getPosixFilePermissions(dir,LinkOption.NOFOLLOW_LINKS).map{it.name}.sorted().joinToString(","));return FileVisitResult.CONTINUE}
            override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult {
                canceled();require(result.size<250000)
                val link=Files.isSymbolicLink(file);require(link||attrs.isRegularFile){"Desteklenmeyen özel dosya; aktif ortam korunur."}
                result[root.toPath().relativize(file).toString()]=Entry(if(link)"link" else "file",if(link)0 else attrs.size(),if(link)Files.readSymbolicLink(file).toString() else if(profile==null)hasher.sha(file.toFile(),canceled) else profile.fileHash{hasher.sha(file.toFile(),canceled)},if(link)false else Files.isExecutable(file),if(link)"" else Files.getPosixFilePermissions(file,LinkOption.NOFOLLOW_LINKS).map{it.name}.sorted().joinToString(","))
                return FileVisitResult.CONTINUE
            }
        });return result
    }
    /** Caller holds original-root and CAS locks; copies only the physical packed tree.
     * This copy has no execution authority until R87 restores and verifies its full seal. */
    internal fun copyPackedForAcceptance(destination:File,canceled:()->Unit={}) {
        require(R87PersistentContent.hasMarker(active)){"R88_PACKED_REQUIRED"}
        RecoveryPathAnchor.check(destination)
        require(!destination.toPath().startsWith(parent.toPath()) && !parent.toPath().startsWith(destination.toPath()))
        val before=inventory(active,canceled)
        copyTree(active,destination,canceled,availableBytes={destination.parentFile!!.usableSpace},probeParent=destination.parentFile!!)
        require(inventory(destination,canceled)==before && inventory(active,canceled)==before){"R88_PACKED_COPY_MISMATCH"}
    }
    /** Unpublished scratch clone only. Caller has already hashed source and
     * must verify the complete reconstructed inventory before running it. */
    internal fun copyPackedDisposable(destination:File,canceled:()->Unit={}) {
        require(R87PersistentContent.hasMarker(active)){"R88_PACKED_REQUIRED"}
        RecoveryPathAnchor.check(destination)
        require(!destination.toPath().startsWith(parent.toPath()) && !parent.toPath().startsWith(destination.toPath()))
        copyTree(active,destination,canceled,availableBytes={destination.parentFile!!.usableSpace},probeParent=destination.parentFile!!,durable=false)
    }
    private fun copyTree(from:File,to:File,canceled:()->Unit,availableBytes:()->Long=defaultAvailableBytes,probeParent:File=parent,sourceFor:(String)->File?={null},durable:Boolean=true,scratchReport:(String)->Unit={}) {
        require(!to.exists() && !Files.isSymbolicLink(to.toPath()))
        val reflink=RuntimeFileClone.supported(probeParent,durable)
        var cowFiles=0L;var cowBytes=0L;var copiedFiles=0L;var copiedBytes=0L
        // Count logical bytes only; shared extents and physical savings are
        // not established by a successful ioctl.
        if(!durable)scratchReport("R548_SCRATCH_REFLINK_SUPPORTED="+reflink)
        // Scratch copies are unpublished: batch statfs calls, while retaining
        // a conservative byte budget and independent ENOSPC failure/cleanup.
        var scratchBudget=0L
        var scratchFiles=0
        fun requireCopySpace(bytes:Long) {
            if(durable) {
                require(availableBytes()>bytes+64L*1024*1024){"Kopyalama sırasında depolama alanı tükendi; aktif ortam korundu."}
                return
            }
            if(scratchFiles>=128 || scratchBudget<=bytes || bytes>=16L*1024*1024) {
                scratchBudget=(availableBytes()-64L*1024*1024).coerceAtLeast(0L)
                scratchFiles=0
            }
            require(scratchBudget>bytes){"Kopyalama sırasında depolama alanı tükendi; aktif ortam korundu."}
            scratchBudget-=bytes
            scratchFiles++
        }
        Files.walkFileTree(from.toPath(),object:SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult {canceled();Files.createDirectory(to.toPath().resolve(from.toPath().relativize(dir)));return FileVisitResult.CONTINUE}
            override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult {
                canceled();val dst=to.toPath().resolve(from.toPath().relativize(file))
                if(Files.isSymbolicLink(file))Files.createSymbolicLink(dst,Files.readSymbolicLink(file)) else {
                    require(attrs.isRegularFile)
                    requireCopySpace(attrs.size())
                    val source=sourceFor(from.toPath().relativize(file).toString())
                    if(source==null) {
                        if(durable)RuntimeFileClone.copy(file,dst,reflink)
                        else {
                            // Avoid JNI overhead for tiny files. No storage
                            // reservation is reduced on the basis of reflink.
                            if(RuntimeFileClone.copyScratch(file,dst,reflink && attrs.size()>=65536L)){
                                cowFiles++;cowBytes=Math.addExact(cowBytes,attrs.size())
                            }else{
                                copiedFiles++;copiedBytes=Math.addExact(copiedBytes,attrs.size())
                            }
                        }
                    }
                    else {
                        RecoveryPathAnchor.check(source)
                        require(Files.isRegularFile(source.toPath(),LinkOption.NOFOLLOW_LINKS) && source.length()==attrs.size()){"R79_OBJECT_SIZE"}
                        RuntimeFileClone.copy(source.toPath(),dst,false)
                        require(!Files.isSameFile(source.toPath(),dst)){"R79_SHARED_INODE"}
                        Files.setPosixFilePermissions(dst,Files.getPosixFilePermissions(file,LinkOption.NOFOLLOW_LINKS))
                        Files.setLastModifiedTime(dst,attrs.lastModifiedTime())
                        RuntimeFileClone.sync(dst.toFile())
                        if(!durable){copiedFiles++;copiedBytes=Math.addExact(copiedBytes,attrs.size())}
                    }
                }
                return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir:Path,error:java.io.IOException?):FileVisitResult {
                if(error!=null)throw error
                val dst=to.toPath().resolve(from.toPath().relativize(dir));Files.setPosixFilePermissions(dst,Files.getPosixFilePermissions(dir));return FileVisitResult.CONTINUE
            }
        })
        if(!durable)scratchReport("R548_SCRATCH_COPY COW_FILES="+cowFiles+" COW_LOGICAL_BYTES="+cowBytes+
            " COPY_FILES="+copiedFiles+" COPY_LOGICAL_BYTES="+copiedBytes+" PHYSICAL_SAVINGS=NOT_MEASURED")
    }
    private fun removeOwned(root:File) {
        if(!root.exists() && !Files.isSymbolicLink(root.toPath()))return
        require(root.parentFile.canonicalFile==parent && root.name.matches(Regex("\\.v3-(stage|previous|discard)-[0-9a-f-]{36}")))
        Files.walkFileTree(root.toPath(),object:SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult {
                val permissions=Files.getPosixFilePermissions(dir).toMutableSet();permissions.add(java.nio.file.attribute.PosixFilePermission.OWNER_WRITE);permissions.add(java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE);Files.setPosixFilePermissions(dir,permissions);return FileVisitResult.CONTINUE
            }
            override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult {Files.delete(file);return FileVisitResult.CONTINUE}
            override fun postVisitDirectory(dir:Path,error:java.io.IOException?):FileVisitResult {if(error!=null)throw error;Files.delete(dir);return FileVisitResult.CONTINUE}
        })
    }
}
