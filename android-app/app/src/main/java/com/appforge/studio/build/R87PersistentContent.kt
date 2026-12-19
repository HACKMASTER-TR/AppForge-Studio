package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.model.ProjectDraft
import com.appforge.studio.terminal.LinuxArchitecture
import com.appforge.studio.terminal.LinuxDistribution
import com.appforge.studio.terminal.LinuxRuntimeLayout
import java.io.File
import java.io.FileOutputStream
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFilePermission
import org.json.JSONObject

/** Durable, reversible storage packing. Original seal remains the commitment
 * to the complete tree. Packed roots are never passed to a native shell.
 * No live shared inode, symlink substitution, user project scan or reseal. */
internal object R87PersistentContent {
    const val DIRECTORY="r87-content-v1"
    private const val MARKER=".r87-content-state.json"
    private const val MAX_PLAN=8L*1024*1024
    private val shaPattern=Regex("[a-f0-9]{64}")
    private val nofollow=LinkOption.NOFOLLOW_LINKS
    internal data class Plan(val seal:String,val entries:Map<String,RuntimeGenerationStore.Entry>)
    private fun home(app:Context)=RecoveryPathAnchor.androidPlatformPath(app.applicationContext.noBackupFilesDir)
    private fun central(app:Context)=File(home(app),DIRECTORY)
    private fun root(app:Context,id:OfflineModuleId)=LinuxRuntimeLayout(File(home(app),"isolated-modules-v1/"+id.name.lowercase(java.util.Locale.ROOT)+"/rootfs"),
        LinuxDistribution.UBUNTU,LinuxArchitecture.ARM64).rootfsDirectory
    private fun marker(root:File)=File(requireNotNull(root.absoluteFile.parentFile),MARKER)
    fun hasMarker(root:File):Boolean=Files.exists(marker(root).toPath(),nofollow)
    private fun catalog(cas:File)=File(cas,"catalog.json")
    private fun objects(cas:File)=File(cas,"objects")
    private fun exists(file:File)=Files.exists(file.toPath(),nofollow)
    private fun read(file:File,max:Long=MAX_PLAN):JSONObject {
        RecoveryPathAnchor.check(file)
        require(Files.isRegularFile(file.toPath(),nofollow) && file.length() in 1..max){"R87_INVALID_RECORD:"+file.name}
        return JSONObject(file.readText())
    }
    private fun write(file:File,j:JSONObject) {
        RecoveryPathAnchor.check(file)
        val parent=requireNotNull(file.parentFile)
        val tmp=File(parent,file.name+".part")
        RecoveryPathAnchor.check(tmp)
        val bytes=j.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size.toLong()<=MAX_PLAN && parent.usableSpace>bytes.size+65536L)
        FileOutputStream(tmp).use{it.write(bytes);it.fd.sync()}
        Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
        RuntimeFileClone.sync(parent,true)
    }
    private fun ensureDir(dir:File) {
        RecoveryPathAnchor.check(dir)
        if(!exists(dir))require(dir.mkdir())
        require(Files.isDirectory(dir.toPath(),nofollow))
    }
    private fun seal(root:File):String {
        val j=read(File(requireNotNull(root.parentFile),".v3-active-generation.json"),8192)
        require(j.getInt("schema")==1 && j.getString("active")==root.name)
        return j.getString("digest").also{require(shaPattern.matches(it))}
    }
    private fun encode(e:RuntimeGenerationStore.Entry)=JSONObject().put("bytes",e.size).put("sha",e.digest).put("executable",e.executable).put("permissions",e.permissions)
    private fun decode(relative:String,j:JSONObject):RuntimeGenerationStore.Entry {
        val size=j.getLong("bytes");val sha=j.getString("sha");val permissions=j.getString("permissions")
        require(R259ReviewedTools.category(relative,sha,size)!=null && j.length()==4)
        require(size in 0..(2L*1024*1024*1024) && shaPattern.matches(sha))
        val mode=permissions.split(',').filter{it.isNotEmpty()}.map{PosixFilePermission.valueOf(it)}
        require(mode.map{it.name}.distinct().sorted().joinToString(",")==permissions)
        return RuntimeGenerationStore.Entry("file",size,sha,j.getBoolean("executable"),permissions)
    }
    private fun plan(j:JSONObject,id:OfflineModuleId):Plan {
        require(j.getInt("schema")==1 && j.getString("state") in setOf("PACKING","READY","RESTORING"))
        val owners=j.getJSONObject("owners")
        require(owners.keys().asSequence().toSet()==R76AptStorageReview.owners.map{it.name}.toSet())
        val row=owners.getJSONObject(id.name);val digest=row.getString("seal")
        require(shaPattern.matches(digest))
        val entries=row.getJSONObject("entries")
        require(entries.length() in 1..8192)
        return Plan(digest,entries.keys().asSequence().associateWith{decode(it,entries.getJSONObject(it))})
    }
    /** Diagnostic only. Report references from the current legacy packed
     * catalog, including interrupted PACKING/RESTORING. Retained sources
     * outside this catalog still remain protected; no GC permission. */
    internal fun archiveSourceReferences(cas:File,canceled:()->Unit={}):Map<String,Int>{
        val file=catalog(cas)
        RecoveryPathAnchor.check(file)
        if(!exists(file))return emptyMap()
        require(Files.isRegularFile(file.toPath(),nofollow) && file.length() in 1..MAX_PLAN)
        val raw=file.readBytes()
        val j=JSONObject(raw.toString(Charsets.UTF_8))
        val all=R76AptStorageReview.owners.flatMap{id->plan(j,id).entries.values}
        val objects=all.groupBy{it.digest}
        val refs=linkedMapOf<String,Int>()
        for((_,rows) in objects){
            canceled()
            val entry=rows.first()
            require(rows.all{it.size==entry.size})
            val objectFile=objectFile(cas,entry)
            require(Files.isRegularFile(objectFile.toPath(),nofollow)){"R548_LEGACY_OBJECT_MISSING"}
            val archive=R129ZipSource.referencedArchive(objectFile,entry.size)?:continue
            val source=R129ZipSource.retainedPath(cas,archive)
            require(Files.isRegularFile(source.toPath(),nofollow)){"R548_RETAINED_SOURCE_MISSING"}
            refs[archive]=Math.addExact(refs[archive]?:0,rows.size)
        }
        require(file.readBytes().contentEquals(raw)){"R548_LEGACY_CATALOG_CHANGED"}
        return refs
    }
    private fun objectFile(cas:File,e:RuntimeGenerationStore.Entry):File {
        require(shaPattern.matches(e.digest))
        return File(objects(cas),e.digest).also{RecoveryPathAnchor.check(it)}
    }
    private fun verifyObject(cas:File,e:RuntimeGenerationStore.Entry,hash:Boolean=true,session:R129ZipSource.Session?=null,canceled:()->Unit={}):File {
        val f=objectFile(cas,e)
        require(R91PackedObject.valid(f,e.size,e.digest,hash,session,canceled)){"R87_OBJECT_INVALID"}
        return f
    }
    internal fun projection(current:Map<String,RuntimeGenerationStore.Entry>,entries:Map<String,RuntimeGenerationStore.Entry>):Map<String,RuntimeGenerationStore.Entry> {
        require(entries.all{(path,e)->current[path]==null || current[path]==e}){"R87_CHANGED_FILE"}
        return current+entries
    }
    private fun validate(root:File,cas:File,p:Plan,canceled:()->Unit={},requireAbsent:Boolean=false,session:R129ZipSource.Session?=null,verifyBytes:Boolean=true):Map<String,RuntimeGenerationStore.Entry> {
        if(verifyBytes&&session==null)return R129ZipSource.Session().use{validate(root,cas,p,canceled,requireAbsent,it,true)}
        RecoveryPathAnchor.check(root)
        for(name in listOf(".module-generation.json",".rootfs-activation.json",".r74-archive-compaction.json",".r78d-tmp-recovery.json")) {
            val f=File(root.parentFile,name);RecoveryPathAnchor.check(f);require(!exists(f)){"R87_OTHER_JOURNAL"}
        }
        require(seal(root)==p.seal){"R87_ORIGINAL_SEAL_CHANGED"}
        val store=RuntimeGenerationStore(root)
        val current=store.acceptanceInventory(canceled)
        require(store.treeDigest(projection(current,p.entries))==p.seal){"R87_UNRELATED_CHANGE"}
        if(requireAbsent)require(p.entries.keys.none{it in current}){"R87_NOT_PACKED"}
        for(e in p.entries.values.distinctBy{it.digest}){canceled();require(R91PackedObject.valid(objectFile(cas,e),e.size,e.digest,verifyBytes,session,canceled)){"R87_OBJECT_INVALID"}}
        return current
    }
    // Scratch admission uses the complete reconstructed seal before execution.
    // Avoid hashing the identical packed source immediately before its independent copy.
    private fun checkDisposableRecords(root:File,cas:File,p:Plan,canceled:()->Unit) {
        RecoveryPathAnchor.check(root)
        for(name in listOf(".module-generation.json",".rootfs-activation.json",".r74-archive-compaction.json",".r78d-tmp-recovery.json")) {
            val f=File(root.parentFile,name);RecoveryPathAnchor.check(f);require(!exists(f)){"R87_OTHER_JOURNAL"}
        }
        require(seal(root)==p.seal){"R87_ORIGINAL_SEAL_CHANGED"}
        for(e in p.entries.values.distinctBy{it.digest}){canceled();verifyObject(cas,e,false,canceled=canceled)}
    }
    private fun setMarker(root:File,p:Plan,state:String) {
        write(marker(root),JSONObject().put("schema",1).put("seal",p.seal).put("state",state))
    }
    private fun markerState(root:File,p:Plan):String {
        val j=read(marker(root),8192)
        require(j.getInt("schema")==1 && j.getString("seal")==p.seal)
        return j.getString("state").also{require(it in setOf("PACKING","PACKED","RESTORING"))}
    }
    fun pending(app:Context):Boolean {
        val f=catalog(central(app))
        if(!exists(f))return false
        return runCatching{read(f).getString("state")!="READY"}.getOrDefault(true)
    }
    fun packedAvailable(app:Context,id:OfflineModuleId):Boolean=runCatching {
        val cas=central(app);val j=read(catalog(cas))
        require(j.getString("state")=="READY")
        val p=plan(j,id);val root=root(app,id)
        require(markerState(root,p) in setOf("PACKED","RESTORING") && seal(root)==p.seal)
        // UI is a lightweight availability check, not the admission to execution.
        // Every byte is rehashed against the complete seal before restoration.
        p.entries.values.distinctBy{it.digest}.forEach{verifyObject(cas,it,false)}
        true
    }.getOrDefault(false)
    /** Missing direct evidence is admissible only through a sealed catalog entry
     * and its full original digest. No arbitrary path or receipt is accepted. */
    fun packedRustTargetMatches(app:Context):Boolean=packedEvidenceMatches(app,OfflineModuleId.RUST_ANDROID_NDK,
        R460RustAndroidTarget.RELATIVE,R460RustAndroidTarget.SHA)

    fun packedEvidenceMatches(app:Context,id:OfflineModuleId,relative:String,sha:String):Boolean=runCatching {
        require(R119ArchiveReview.directEvidence(relative) ||
            (id==OfflineModuleId.RUST_ANDROID_NDK && relative==R460RustAndroidTarget.RELATIVE && sha==R460RustAndroidTarget.SHA))
        val r=root(app,id);val f=File(r,relative)
        RecoveryPathAnchor.check(f)
        require(!exists(f) && f.canonicalFile==f.absoluteFile)
        val cas=central(app);val j=read(catalog(cas))
        require(j.getString("state")=="READY")
        val p=plan(j,id)
        require(markerState(r,p) in setOf("PACKED","RESTORING") && seal(r)==p.seal)
        val e=requireNotNull(p.entries[relative])
        require(e.digest==sha)
        verifyObject(cas,e)
        true
    }.getOrDefault(false)
    private fun target(draft:ProjectDraft,plan:OfflineModulePlan):OfflineModuleId? {
        return IsolatedModuleInstallerV3.targetForPlan(draft,plan)
    }
    fun projectAdmission(app:Context,draft:ProjectDraft,plan:OfflineModulePlan):Boolean? {
        if(pending(app))return false
        val id=target(draft,plan)?:return null
        if(!hasMarker(root(app,id)))return null
        return packedAvailable(app,id) && IsolatedModuleInstallerV3.ready(app,id)
    }
    private fun createCatalog(app:Context,cas:File,canceled:()->Unit):JSONObject {
        val all=mutableListOf<R79R86Integrated.Candidate>()
        val inventories=linkedMapOf<OfflineModuleId,Map<String,RuntimeGenerationStore.Entry>>()
        val seals=linkedMapOf<OfflineModuleId,String>()
        for(id in R76AptStorageReview.owners) {
            canceled();val root=root(app,id)
            require(!hasMarker(root) && IsolatedModuleInstallerV3.ready(app,id)){"R87_ROOT_NOT_READY"}
            val store=RuntimeGenerationStore(root);val inventory=store.diagnosticInventory(canceled)
            inventories[id]=inventory;seals[id]=store.treeDigest(inventory)
            val protected=IsolatedModuleInstallerV3.protectedEvidencePaths(id).flatMap{rel->
                val f=File(root,rel).canonicalFile
                require(f.toPath().startsWith(root.toPath()))
                listOf(rel,f.relativeTo(root).invariantSeparatorsPath)
            }.toSet()
            for((relative,e) in inventory) {
                canceled()
                val cat=R79R86Integrated.category(relative)?:continue
                if(relative in protected || e.kind!="file" || (cat!="APT" && e.size<1024L*1024))continue
                val f=File(root,relative);RecoveryPathAnchor.check(f)
                val attrs=Files.readAttributes(f.toPath(),BasicFileAttributes::class.java,nofollow)
                require(attrs.isRegularFile && attrs.size()==e.size)
                val key=requireNotNull(attrs.fileKey()).toString()
                all.add(R79R86Integrated.Candidate(id,relative,e.digest,e.size,key,cat))
                require(all.size<=40000)
            }
        }
        val groups=R79R86Integrated.groups(all)
        require(groups.isNotEmpty() && groups.sumOf{it.bytes}<=16L*1024*1024*1024)
        require(cas.usableSpace>groups.sumOf{it.bytes}+256L*1024*1024){"R87_CAS_SPACE"}
        val owners=JSONObject()
        val entriesByOwner=R76AptStorageReview.owners.associateWith{JSONObject()}
        for(g in groups) {
            canceled()
            val first=g.copies.first()
            val e=inventories.getValue(first.owner).getValue(first.relative)
            val source=File(root(app,first.owner),first.relative)
            RecoveryPathAnchor.check(source)
            require(RuntimeGenerationStore(root(app,first.owner)).inspectRelative(first.relative)==e){"R87_SOURCE_CHANGED"}
            val dest=objectFile(cas,e)
            if(!exists(dest)) {
                val tmp=File(objects(cas),".object-"+e.digest+".part")
                RecoveryPathAnchor.check(tmp)
                if(exists(tmp)){require(Files.isRegularFile(tmp.toPath(),nofollow));Files.delete(tmp.toPath())}
                RuntimeFileClone.copy(source.toPath(),tmp.toPath(),false)
                require(tmp.length()==e.size && VerifiedModuleDownload.sha(tmp)==e.digest)
                Files.move(tmp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE)
                RuntimeFileClone.sync(objects(cas),true)
            }
            verifyObject(cas,e);require(!Files.isSameFile(source.toPath(),dest.toPath()))
            for(c in g.copies)entriesByOwner.getValue(c.owner).put(c.relative,encode(inventories.getValue(c.owner).getValue(c.relative)))
        }
        for(id in R76AptStorageReview.owners) {
            require(entriesByOwner.getValue(id).length()>0){"R87_EMPTY_OWNER"}
            owners.put(id.name,JSONObject().put("seal",seals.getValue(id)).put("entries",entriesByOwner.getValue(id)))
        }
        return JSONObject().put("schema",1).put("state","PACKING").put("owners",owners)
            .put("groups",groups.size).put("uniqueBytes",groups.sumOf{it.bytes}).put("excessBytes",groups.sumOf{it.excess})
    }
    internal fun packRoot(root:File,cas:File,p:Plan,canceled:()->Unit={},fault:(String)->Unit={}):Long =
        RuntimeMutationLock.acquire(requireNotNull(root.parentFile)).use {
            R129ZipSource.Session().use{session->
            val current=validate(root,cas,p,canceled,session=session)
            if(hasMarker(root)) {
                require(markerState(root,p)!="RESTORING"){"R87_RESTORE_PENDING"}
            } else {
                require(p.entries.all{(path,e)->current[path]==e}){"R87_SOURCE_MISSING"}
                RuntimeGenerationStore(root).reviewArchiveSeal(canceled)
            }
            setMarker(root,p,"PACKING")
            fault("packing-journal")
            var removed=0L
            val store=RuntimeGenerationStore(root)
            for((path,e) in p.entries) {
                canceled();val f=File(root,path);RecoveryPathAnchor.check(f)
                if(exists(f)) {
                    require(store.inspectRelative(path)==e){"R87_CHANGED_FILE"}
                    val obj=verifyObject(cas,e,session=session,canceled=canceled)
                    require(!Files.isSameFile(obj.toPath(),f.toPath())){"R87_SHARED_INODE"}
                    RuntimeFileClone.sync(obj);RuntimeFileClone.sync(objects(cas),true)
                    Files.delete(f.toPath())
                    RuntimeFileClone.sync(requireNotNull(f.parentFile),true)
                    removed=Math.addExact(removed,e.size)
                    fault("packed-file")
                }
            }
            validate(root,cas,p,canceled,true,session)
            setMarker(root,p,"PACKED")
            removed
            }
        }
    internal fun restoreRoot(root:File,cas:File,p:Plan,canceled:()->Unit={},fault:(String)->Unit={}):Long =
        RuntimeMutationLock.acquire(requireNotNull(root.parentFile)).use {
            if(!hasMarker(root))return@use 0L
            markerState(root,p)
            val current=validate(root,cas,p,canceled)
            val missing=p.entries.filterKeys{it !in current}
            require(root.usableSpace>missing.values.sumOf{it.size}+64L*1024*1024){"R87_RESTORE_SPACE"}
            setMarker(root,p,"RESTORING")
            val store=RuntimeGenerationStore(root)
            val tmp=File(root.parentFile,".r87-restore-file.part")
            RecoveryPathAnchor.check(tmp)
            if(exists(tmp)){require(Files.isRegularFile(tmp.toPath(),nofollow));Files.delete(tmp.toPath())}
            var bytes=0L
            R129ZipSource.Session().use{session->
            for((path,e) in missing) {
                canceled();val f=File(root,path);RecoveryPathAnchor.check(f)
                require(!exists(f))
                try {
                    R91PackedObject.materialize(verifyObject(cas,e,session=session,canceled=canceled),tmp,e.size,e.digest,session,canceled)
                    Files.setPosixFilePermissions(tmp.toPath(),e.permissions.split(',').filter{it.isNotEmpty()}.map{PosixFilePermission.valueOf(it)}.toSet())
                    require(tmp.length()==e.size && VerifiedModuleDownload.sha(tmp)==e.digest)
                    RuntimeFileClone.sync(tmp)
                    Files.move(tmp.toPath(),f.toPath(),StandardCopyOption.ATOMIC_MOVE)
                    RuntimeFileClone.sync(requireNotNull(f.parentFile),true)
                    require(store.inspectRelative(path)==e)
                    bytes=Math.addExact(bytes,e.size)
                } finally {Files.deleteIfExists(tmp.toPath())}
                fault("restored-file")
            }
            }
            require(store.treeDigest(store.snapshot())==p.seal && seal(root)==p.seal){"R87_RESTORE_SEAL"}
            Files.delete(marker(root).toPath());RuntimeFileClone.sync(requireNotNull(root.parentFile),true)
            store.reviewArchiveSeal(canceled)
            bytes
        }
    /** Restore using the actual R87 recovery code, but only into a disposable
     * independently copied packed tree. The original catalog/marker are not modified. */
    internal suspend fun <T> withRestoredCopy(root:File,cas:File,p:Plan,scratch:File,canceled:()->Unit={},action:suspend(File,File)->T):T =
        RuntimeMutationLock.acquire(requireNotNull(root.parentFile)).use {
            require(markerState(root,p)=="PACKED"){"R88_PACKED_REQUIRED"}
            val current=validate(root,cas,p,canceled,true)
            val beforeSeal=File(root.parentFile,".v3-active-generation.json").readBytes()
            val beforeMarker=marker(root).readBytes()
            RecoveryPathAnchor.check(scratch)
            require(scratch.isDirectory && scratch.usableSpace>projection(current,p.entries).values.sumOf{it.size}+512L*1024*1024){"R88_SCRATCH_SPACE"}
            val outer=Files.createTempDirectory(scratch.toPath(),"r88-project-").toFile()
            try {
                val clone=File(outer,root.name)
                RuntimeGenerationStore(root).copyPackedForAcceptance(clone,canceled)
                for(name in listOf(".v3-active-generation.json",MARKER)) {
                    val source=File(root.parentFile,name)
                    RecoveryPathAnchor.check(source)
                    RuntimeFileClone.copy(source.toPath(),File(outer,name).toPath(),false)
                }
                val restored=restoreRoot(clone,cas,p,canceled)
                require(restored==p.entries.values.sumOf{it.size} && !hasMarker(clone)){"R88_RESTORE_COUNT"}
                require(RuntimeGenerationStore(clone).snapshot()==projection(current,p.entries)){"R88_RESTORED_INVENTORY"}
                RuntimeGenerationStore(clone).reviewArchiveSeal(canceled)
                val workspace=File(outer,"project-workspace").apply{check(mkdir())}
                action(clone,workspace)
            } finally {
                try {
                    Files.walkFileTree(outer.toPath(),object:SimpleFileVisitor<Path>() {
                        override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult {
                            val mode=Files.getPosixFilePermissions(dir).toMutableSet()
                            mode.add(PosixFilePermission.OWNER_WRITE);mode.add(PosixFilePermission.OWNER_EXECUTE)
                            Files.setPosixFilePermissions(dir,mode);return FileVisitResult.CONTINUE
                        }
                        override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult {Files.delete(file);return FileVisitResult.CONTINUE}
                        override fun postVisitDirectory(dir:Path,error:java.io.IOException?):FileVisitResult {if(error!=null)throw error;Files.delete(dir);return FileVisitResult.CONTINUE}
                    })
                } finally {
                    require(beforeSeal.contentEquals(File(root.parentFile,".v3-active-generation.json").readBytes()) &&
                        beforeMarker.contentEquals(marker(root).readBytes())){"R88_ORIGINAL_RECORD_CHANGED"}
                    require(validate(root,cas,p,requireAbsent=true)==current){"R88_ORIGINAL_TREE_CHANGED"}
                }
            }
        }
    /** Fast targeted acceptance only. The durable recovery implementation
     * above remains the path for real restoration and final seven-module
     * acceptance. A crash cannot publish this independently owned scratch
     * tree or modify the original catalog. */
    internal suspend fun <T> withDisposableCopy(root:File,cas:File,p:Plan,scratch:File,canceled:()->Unit={},timing:(String)->Unit={},action:suspend(File,File)->T):T =
        RuntimeMutationLock.acquire(requireNotNull(root.parentFile)).use {
            require(markerState(root,p)=="PACKED"){"R88_PACKED_REQUIRED"}
            val start=System.nanoTime()
            // Every packed payload is checked while materializing below, and
            // all original payloads are rehashed after the guest exits.
            checkDisposableRecords(root,cas,p,canceled)
            var verifiedSource:Map<String,RuntimeGenerationStore.Entry>?=null
            val beforeSeal=File(root.parentFile,".v3-active-generation.json").readBytes()
            val beforeMarker=marker(root).readBytes()
            timing("R339_SOURCE_RECORDS_MS="+((System.nanoTime()-start)/1_000_000L))
            RecoveryPathAnchor.check(scratch)
            val restoreBytes=p.entries.values.sumOf{it.size}
            require(scratch.isDirectory && scratch.usableSpace>restoreBytes+512L*1024*1024){"R88_SCRATCH_SPACE"}
            val outer=Files.createTempDirectory(scratch.toPath(),"r88-project-").toFile()
            try {
                val clone=File(outer,root.name)
                val copyStart=System.nanoTime()
                RuntimeGenerationStore(root).copyPackedDisposable(clone,canceled)
                timing("R169_DISPOSABLE_COPY_MS="+((System.nanoTime()-copyStart)/1_000_000L))
                require(scratch.usableSpace>restoreBytes+512L*1024*1024){"R88_SCRATCH_SPACE"}
                val materialStart=System.nanoTime()
                R129ZipSource.Session().use{session->
                    var restored=0
                    for((path,e) in p.entries){
                        canceled()
                        val dest=File(clone,path)
                        RecoveryPathAnchor.check(dest)
                        require(dest.parentFile!!.canonicalFile.toPath().startsWith(clone.canonicalFile.toPath()))
                        require(dest.parentFile!!.isDirectory && !exists(dest))
                        R91PackedObject.materializeDisposable(objectFile(cas,e),dest,e.size,e.digest,session,canceled)
                        Files.setPosixFilePermissions(dest.toPath(),e.permissions.split(',').filter{it.isNotEmpty()}.map{PosixFilePermission.valueOf(it)}.toSet())
                        restored++
                        if(restored%256==0 || restored==p.entries.size) timing("R329_MATERIALIZE_PROGRESS=$restored/${p.entries.size}")
                    }
                    timing("R169_MATERIALIZE_MS="+((System.nanoTime()-materialStart)/1_000_000L)+" FILES="+p.entries.size+" ZIP_OPENS="+session.opens)
                }
                val verifyStart=System.nanoTime()
                val store=RuntimeGenerationStore(clone)
                val actual=store.acceptanceInventory(canceled)
                require(p.entries.all{(path,entry)->actual[path]==entry} && store.treeDigest(actual)==p.seal){"R88_RESTORED_INVENTORY"}
                verifiedSource=actual-p.entries.keys
                // Preserve original seal evidence in the scratch root, no
                // marker or recovery journal is ever published for it.
                Files.write(File(outer,".v3-active-generation.json").toPath(),beforeSeal,StandardOpenOption.CREATE_NEW)
                require(!hasMarker(clone) && seal(clone)==p.seal)
                timing("R169_CLONE_SEAL_MS="+((System.nanoTime()-verifyStart)/1_000_000L))
                val workspace=File(outer,"project-workspace").apply{check(mkdir())}
                action(clone,workspace)
            }finally{
                val cleanStart=System.nanoTime()
                try {
                    Files.walkFileTree(outer.toPath(),object:SimpleFileVisitor<Path>(){
                        override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult{
                            val mode=Files.getPosixFilePermissions(dir).toMutableSet()
                            mode.add(PosixFilePermission.OWNER_WRITE);mode.add(PosixFilePermission.OWNER_EXECUTE)
                            Files.setPosixFilePermissions(dir,mode);return FileVisitResult.CONTINUE
                        }
                        override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{Files.delete(file);return FileVisitResult.CONTINUE}
                        override fun postVisitDirectory(dir:Path,error:java.io.IOException?):FileVisitResult{if(error!=null)throw error;Files.delete(dir);return FileVisitResult.CONTINUE}
                    })
                }finally{
                    timing("R169_CLEANUP_MS="+((System.nanoTime()-cleanStart)/1_000_000L))
                    val postStart=System.nanoTime()
                    require(beforeSeal.contentEquals(File(root.parentFile,".v3-active-generation.json").readBytes()) &&
                        beforeMarker.contentEquals(marker(root).readBytes())){"R88_ORIGINAL_RECORD_CHANGED"}
                    R129ZipSource.Session().use{session->
                        val checked=validate(root,cas,p,requireAbsent=true,session=session)
                        require(verifiedSource==null || checked==verifiedSource){"R88_ORIGINAL_TREE_CHANGED"}
                        timing("R169_ORIGINAL_POSTCHECK_MS="+((System.nanoTime()-postStart)/1_000_000L)+" ZIP_OPENS="+session.opens)
                    }
                }
            }
        }
    internal suspend fun <T> acceptanceCopy(app:Context,id:OfflineModuleId,canceled:()->Unit={},fast:Boolean=false,timing:(String)->Unit={},action:suspend(File,File)->T):T {
        val cas=central(app)
        val scratch=RecoveryPathAnchor.androidPlatformPath(app.cacheDir)
        return RuntimeMutationLock.acquire(cas).use {
            val j=read(catalog(cas));require(j.getString("state")=="READY"){"R88_CATALOG_NOT_READY"}
            if(fast)withDisposableCopy(root(app,id),cas,plan(j,id),scratch,canceled,timing,action)
            else withRestoredCopy(root(app,id),cas,plan(j,id),scratch,canceled,action)
        }
    }
    private fun evidenceRoot(app:Context,id:OfflineModuleId):File =
        if(id==OfflineModuleId.LINUX_RUNTIME)
            requireNotNull(OfflineBuildPackManager.runtimeRootfs(app)){"R539_SHARED_LINUX_ROOT_MISSING"}
        else root(app,id)

    private fun evidenceTools(id:OfflineModuleId):List<Pair<String,String>> = when(id) {
        OfflineModuleId.NODE_WEB,OfflineModuleId.EXPO_REACT_NATIVE -> listOf(
            "NODE" to "opt/appforge-device/node-26.14.0/bin/node",
            "NPM" to "opt/appforge-device/node-26.14.0/lib/node_modules/npm/bin/npm-cli.js")
        OfflineModuleId.RUST,OfflineModuleId.RUST_ANDROID_NDK -> listOf(
            "RUSTC" to "opt/appforge-device/rust-1.100.1/bin/rustc",
            "CARGO" to "opt/appforge-device/rust-1.100.1/bin/cargo")
        OfflineModuleId.WINDOWS_NATIVE -> listOf(
            "CMAKE" to "opt/appforge-device/windows-native-v1/cmake-4.5.1-ninja-1.13.2/bin/cmake",
            "NINJA" to "opt/appforge-device/windows-native-v1/cmake-4.5.1-ninja-1.13.2/bin/ninja")
        else -> emptyList()
    }

    // Read-only rejection of definitely absent tools before expensive copying.
    // Presence is not executable, version, seal or artifact verification.
    private fun requireEvidenceTools(active:File,id:OfflineModuleId,packed:Plan?,timing:(String)->Unit) {
        for((name,relative) in evidenceTools(id)) {
            val present=Files.exists(File(active,relative).toPath(),nofollow)
            val recorded=packed?.entries?.containsKey(relative)==true
            timing("R539_TOOL_PRESENCE="+id.name+" "+name+" "+(if(present)"ON_DISK" else if(recorded)"PACKED_ENTRY" else "MISSING"))
            require(present || recorded){"R539_REQUIRED_TOOL_MISSING_"+name}
        }
    }

    /** R539 tests can also check installed, sealed modules that were never packed. */
    internal suspend fun <T> projectEvidenceCopy(app:Context,id:OfflineModuleId,canceled:()->Unit,
        timing:(String)->Unit={},migrationStage:R540MigrationStage?=null,
        onCandidateSeal:(String)->Unit={},action:suspend(File,File)->T):T {
        val fast=kotlinx.coroutines.currentCoroutineContext()[R609Build]?.session(app,id,migrationStage)
        val active=if(fast!=null)requireNotNull(migrationStage).r609ScratchSource(app,id)
            else migrationStage?.rootForEvidence(app,id) ?: evidenceRoot(app,id)
        RecoveryPathAnchor.check(active)
        require(active.isDirectory){"R539_ACTIVE_ROOT_MISSING"}
        val scratch=RecoveryPathAnchor.androidPlatformPath(app.cacheDir)
        if(hasMarker(active)) {
            require(migrationStage==null){"R540_CANDIDATE_PACKED_UNSUPPORTED"}
            require(id!=OfflineModuleId.LINUX_RUNTIME){"R539_SHARED_LINUX_PACKED_UNSUPPORTED"}
            timing("R539_COPY_ORIGIN=PACKED")
            val cas=central(app)
            return RuntimeMutationLock.acquire(cas).use {
                val j=read(catalog(cas));require(j.getString("state")=="READY"){"R88_CATALOG_NOT_READY"}
                val p=plan(j,id)
                require(markerState(active,p)=="PACKED" && seal(active)==p.seal){"R87_ORIGINAL_SEAL_CHANGED"}
                requireEvidenceTools(active,id,p,timing)
                withDisposableCopy(active,cas,p,scratch,canceled,timing,action)
            }
        }
        timing(if(migrationStage==null)"R539_COPY_ORIGIN=SEALED_ACTIVE" else "R540_COPY_ORIGIN=SEALED_CANDIDATE")
        if(migrationStage==null && id==OfflineModuleId.LINUX_RUNTIME)require(DeviceBuildRuntimeV3.isReady(app)){"R539_SHARED_LINUX_NOT_READY"}
        requireEvidenceTools(active,id,null,timing)
        val workspace=Files.createTempDirectory(scratch.toPath(),"r539-project-").toFile()
        var registered=false
        try {
            if(migrationStage!=null){R549ScratchLifecycle.register(app,workspace);registered=true}
            var verifiedSeal:String?=null
            var admitted=false
            if(fast!=null)timing("R609_CLONE_OWNER="+id.name+" BACKEND="+fast.backend.name)
            val candidateInventory:(()->R540PathStableGeneration.VerifiedInventory)?=migrationStage?.let{stage->
                {
                    val inventory=if(fast==null)stage.stableInventory(app,id,canceled)
                        else if(!admitted)stage.stableInventoryTrial(app,id,canceled,R606Profile(fast.backend),null).also{admitted=true}
                        else stage.r609LocalInventory(app,id,canceled,R606Profile(fast.backend))
                    verifiedSeal=inventory.digest
                    inventory
                }
            }
            val scratchOwner:((File)->Unit)?=if(migrationStage==null)null else {outer->R549ScratchLifecycle.register(app,outer)}
            val trial=kotlinx.coroutines.currentCoroutineContext()[R604PackedTrial]
            val packedCopy:((File,Map<String,RuntimeGenerationStore.Entry>,String)->Unit)?=trial?.let{session->
                val stageName=requireNotNull(migrationStage).checkedHome(app).name
                val callback:(File,Map<String,RuntimeGenerationStore.Entry>,String)->Unit =
                    {dest,entries,seal->session.materialize(stageName,id,dest,entries,seal,canceled)}
                callback
            }
            return RuntimeGenerationStore(active).withDiagnosticClone(scratch,canceled,candidateInventory=candidateInventory,timing=timing,scratchOwner=scratchOwner,fast=fast,packedCopy=packedCopy){clone->
                if(migrationStage!=null){
                    val tools=if(fast==null)R549ToolProjection.restoreDisposable(app,clone,canceled)
                        else R549ToolProjection.restoreTrial(app,clone,canceled,fast)
                    if(fast!=null)timing("R609_REUSED_DECODED_FILES="+fast.duplicateDecodesAvoided)
                    timing("R549_TOOL_RESTORE_FILES="+tools.files+" LOGICAL_BYTES="+tools.logicalBytes)
                    val restored=if(fast==null)R549ArchiveProjection.restoreDisposable(app,clone,canceled)
                        else R549ArchiveProjection.restoreTrial(app,clone,canceled)
                    timing("R549_ARCHIVE_RESTORE_FILES="+restored.files+" LOGICAL_BYTES="+restored.logicalBytes)
                }
                verifiedSeal?.let(onCandidateSeal)
                action(clone,workspace)
            }
        } finally {
            if(registered)R549ScratchLifecycle.removeOwned(scratch,workspace)
            else check(workspace.deleteRecursively()){"R539_WORKSPACE_CLEANUP_FAILED"}
        }
    }
    /** Route only a packed, single-target Expo project to an independent
     * verified build clone. Never unpack the live sealed module for it. */
    internal fun packedExpoForProject(app:Context,draft:ProjectDraft):Boolean {
        val id=target(draft,OfflineModules.forProject(draft))?:return false
        return id==OfflineModuleId.EXPO_REACT_NATIVE && draft.sourceBuildEngine.trim().equals("expo",true) && hasMarker(root(app,id))
    }
    /** The Node Android wrapper uses the same complete sealed owner, but
     * executes its own Node/Web engine, not the Expo preparation workflow. */
    internal fun packedNodeAndroidForProject(app:Context,draft:ProjectDraft):Boolean {
        if(!draft.sourceBuildEngine.trim().equals("node-web",true))return false
        val id=target(draft,OfflineModules.forProject(draft))?:return false
        return id==OfflineModuleId.EXPO_REACT_NATIVE && hasMarker(root(app,id))
    }
    internal fun packedAndroidOwnerForProject(app:Context,draft:ProjectDraft):OfflineModuleId? {
        val id=target(draft,OfflineModules.forProject(draft))?:return null
        val outputs=DeviceBuildCapabilities.requestedOutputs(draft.buildOutput).toSet()
        if(!R531PackedOwner.eligible(draft.sourceBuildEngine.trim().lowercase(),id,outputs))return null
        return id.takeIf{hasMarker(root(app,it)) && packedAvailable(app,it) && IsolatedModuleInstallerV3.ready(app,it)}
    }
    fun restoreForProject(app:Context,draft:ProjectDraft,canceled:()->Unit={},onRestoring:()->Unit={}) {
        restoreForPlan(app,draft,OfflineModules.forProject(draft),canceled,onRestoring)
    }
    internal fun restoreForPlan(app:Context,draft:ProjectDraft,plan:OfflineModulePlan,canceled:()->Unit={},onRestoring:()->Unit={}) {
        require(!pending(app)){"R87_PACK_PENDING"}
        val id=target(draft,plan)?:return
        val root=root(app,id)
        if(!hasMarker(root))return
        val cas=central(app)
        RuntimeMutationLock.acquire(cas).use {
            val j=read(catalog(cas));require(j.getString("state")=="READY"){"R87_PACK_PENDING"}
            if(hasMarker(root)) {
                onRestoring()
                restoreRoot(root,cas,plan(j,id),canceled)
                require(IsolatedModuleInstallerV3.ready(app,id)){"R87_RESTORED_NOT_READY"}
            }
        }
    }
    fun pack(app:Context,canceled:()->Unit={},progress:(Int,Int)->Unit={_,_->}):String {
        require(com.appforge.studio.BuildConfig.DEBUG)
        val home=home(app);val cas=central(app)
        RecoveryPathAnchor.check(home);ensureDir(cas)
        val before=home.usableSpace
        return RuntimeMutationLock.acquire(cas).use {
            ensureDir(objects(cas))
            val file=catalog(cas)
            val j=if(exists(file))read(file) else createCatalog(app,cas,canceled).also{write(file,it)}
            require(j.getString("state")!="RESTORING"){"R87_RESTORE_PENDING"}
            // Validate every root before deleting any additional bytes.
            for(id in R76AptStorageReview.owners)validate(root(app,id),cas,plan(j,id),canceled)
            j.put("state","PACKING");write(file,j)
            val log=StringBuilder("AppForge R87 — persistent content packing\n")
            var removed=0L
            for((n,id) in R76AptStorageReview.owners.withIndex()) {
                canceled();val p=plan(j,id);val delta=packRoot(root(app,id),cas,p,canceled)
                removed+=delta
                log.appendLine(id.name+" PACKED=PASS ORIGINAL_LOGICAL_SEAL=PASS FILES="+p.entries.size+" REMOVED_THIS_RUN="+delta)
                progress(n+1,7)
            }
            j.put("state","READY");write(file,j)
            require(R76AptStorageReview.owners.all{IsolatedModuleInstallerV3.ready(app,it)}){"R87_PACKED_NOT_READY"}
            log.appendLine("R87=PASS GROUPS="+j.getInt("groups")+" UNIQUE_BYTES="+j.getLong("uniqueBytes")+" PROVEN_EXCESS="+j.getLong("excessBytes")+" REMOVED_THIS_RUN="+removed)
            log.appendLine("FREE_BEFORE="+before+" FREE_AFTER="+home.usableSpace+" FREE_DELTA="+(home.usableSpace-before))
            log.appendLine("ORIGINAL_SEALS_RETAINED=YES; RESTORE_BEFORE_BUILD=YES; ROLLBACK_COPIES_UNCHANGED=YES; FULL_PROJECT_MATRIX=NOT_TESTED; MAIN_PROMOTION=NO")
            log.toString()
        }
    }
    /** Extend the existing durable plan, never replace the original seal.
     * Catalog publication precedes any extra deletion. Interrupted extension
     * uses the existing R87 PACKING resume or full restore path. */
    fun extendForR89(app:Context,canceled:()->Unit={},progress:(Int,Int)->Unit={_,_->},additionalPass:Boolean=false,r91:Boolean=false,r99:Boolean=false,r119:Boolean=false,r259:Boolean=false):String {
        require(com.appforge.studio.BuildConfig.DEBUG)
        val home=home(app);val cas=central(app)
        val before=home.usableSpace
        return RuntimeMutationLock.acquire(cas).use {
            val file=catalog(cas);val j=read(file)
            val prefix=if(r259 && j.optBoolean("r119Extended",false) && (j.getString("state")=="READY" || j.optBoolean("r259Extended",false)))"r259" else if(r119 && j.optBoolean("r99Extended",false) && (j.getString("state")=="READY" || j.optBoolean("r119Extended",false)))"r119" else if(r99 && j.optBoolean("r91Extended",false) && (j.getString("state")=="READY" || j.optBoolean("r99Extended",false)))"r99" else if(r91 && j.optBoolean("r90Extended",false) && (j.getString("state")=="READY" || j.optBoolean("r91Extended",false)))"r91" else if(additionalPass && j.optBoolean("r89Extended",false) && (j.getString("state")=="READY" || j.optBoolean("r90Extended",false)))"r90" else "r89"
            require(!r259 || prefix=="r259"){"R259_BASE_REQUIRED"}
            val already=j.optBoolean(prefix+"Extended",false)
            require(j.getString("state")=="READY" || (already && j.getString("state")=="PACKING")){"R89_CATALOG_NOT_READY"}
            val plans=R76AptStorageReview.owners.associateWith{plan(j,it)}
            val current=linkedMapOf<OfflineModuleId,Map<String,RuntimeGenerationStore.Entry>>()
            R129ZipSource.Session().use{session->for(id in R76AptStorageReview.owners) {
                canceled()
                val root=root(app,id);val p=plans.getValue(id)
                val state=markerState(root,p)
                require(state=="PACKED" || (already && state=="PACKING")){"R89_ALL_ROOTS_PACKED_REQUIRED"}
                current[id]=validate(root,cas,p,canceled,requireAbsent=!already,session=session)
            }}
            if(!already) {
                val referenced=plans.values.flatMap{it.entries.values}.associate{it.digest to it.size}
                val candidates=mutableListOf<R79R86Integrated.Candidate>()
                for(id in R76AptStorageReview.owners) {
                    val root=root(app,id)
                    val evidence=IsolatedModuleInstallerV3.protectedEvidencePaths(id).associateWith{relative->
                        val f=File(root,relative).canonicalFile
                        require(f.toPath().startsWith(root.toPath()))
                        f.relativeTo(root).invariantSeparatorsPath
                    }
                    val protected=evidence.flatMap{(relative,canonical)->listOf(relative,canonical)}.toSet()
                    // Only direct, named evidence with no other evidence alias.
                    // The receipt verifier supports these exact missing entries.
                    val reviewed=if(prefix=="r119")evidence.filter{(relative,canonical)->
                        relative==canonical && R119ArchiveReview.directEvidence(relative) &&
                        evidence.values.count{it==canonical}==1 &&
                        Files.isRegularFile(File(root,relative).toPath(),nofollow)
                    }.keys else emptySet()
                    for((relative,e) in current.getValue(id)) {
                        canceled()
                        val cat=if(prefix=="r259")R259ReviewedTools.category(relative,e.digest,e.size)?:continue else R79R86Integrated.category(relative)?:continue
                        if(prefix=="r259" && !R259ReviewedTools.reviewed(relative,e.digest,e.size) && e.digest !in referenced)continue
                        if((relative in protected && relative !in reviewed) || relative in plans.getValue(id).entries || e.kind!="file" || e.size<65536L)continue
                        if(prefix=="r119" && relative !in reviewed && e.digest !in referenced)continue
                        val f=File(root,relative);RecoveryPathAnchor.check(f)
                        val attrs=Files.readAttributes(f.toPath(),BasicFileAttributes::class.java,nofollow)
                        require(attrs.isRegularFile && attrs.size()==e.size)
                        val key=requireNotNull(attrs.fileKey()).toString()
                        candidates.add(R79R86Integrated.Candidate(id,relative,e.digest,e.size,key,cat))
                        require(candidates.size<=60000){"R89_CANDIDATE_LIMIT"}
                    }
                }
                val selected=R89FinalAcceptance.select(candidates,referenced,plans.mapValues{it.value.entries.size},maxPaths=if(prefix=="r259")2000 else if(prefix=="r91")4000 else 10000,maxNewObjects=if(prefix=="r259")64 else if(prefix=="r91")800 else 2000)
                var newBytes=selected.filter{!it.reuse}.sumOf{it.bytes}
                var gain=selected.sumOf{it.gain}
                require(cas.usableSpace>newBytes+256L*1024*1024){"R89_CAS_SPACE"}
                val owners=j.getJSONObject("owners")
                R129ZipSource.Session().use{session->for(g in selected) {
                    canceled()
                    val first=g.copies.first();val e=current.getValue(first.owner).getValue(first.relative)
                    val source=File(root(app,first.owner),first.relative)
                    RecoveryPathAnchor.check(source)
                    require(RuntimeGenerationStore(root(app,first.owner)).inspectRelative(first.relative)==e){"R89_SOURCE_CHANGED"}
                    val dest=objectFile(cas,e)
                    if(!exists(dest)) {
                        require(!g.reuse){"R89_REFERENCED_OBJECT_MISSING"}
                        val tmp=File(objects(cas),".object-"+e.digest+".part")
                        RecoveryPathAnchor.check(tmp)
                        if(exists(tmp)){require(Files.isRegularFile(tmp.toPath(),nofollow));Files.delete(tmp.toPath())}
                        RuntimeFileClone.copy(source.toPath(),tmp.toPath(),false)
                        require(tmp.length()==e.size && VerifiedModuleDownload.sha(tmp)==e.digest)
                        Files.move(tmp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE)
                        RuntimeFileClone.sync(objects(cas),true)
                    }
                    verifyObject(cas,e,session=session,canceled=canceled)
                    require(!Files.isSameFile(source.toPath(),dest.toPath()))
                    if(prefix in setOf("r119","r259") && !g.reuse && dest.length()==e.size) {
                        val saved=R91PackedObject.compress(dest,e.size,e.digest,canceled)
                        newBytes-=saved;gain+=saved
                        verifyObject(cas,e)
                    }
                    for(c in g.copies) {
                        val entry=current.getValue(c.owner).getValue(c.relative)
                        val entries=owners.getJSONObject(c.owner.name).getJSONObject("entries")
                        require(!entries.has(c.relative))
                        entries.put(c.relative,encode(entry))
                    }
                }}
                var singlePaths=0;var singleObjects=0;var singleGain=0L
                if(prefix=="r99") {
                    // New R99 single-object packing: admission only if measured encoded
                    // bytes are smaller. Original seal, protected evidence and atomic
                    // catalog-before-removal rules are identical to duplicate packing.
                    val existingObjects=referenced.keys+selected.map{it.sha}
                    val chosen=selected.flatMap{it.copies}.map{it.owner to it.relative}.toSet()
                    val counts=owners.keys().asSequence().associateWith{owners.getJSONObject(it).getJSONObject("entries").length()}.toMutableMap()
                    var inspected=0;var budget=0L
                    for(c in candidates.sortedByDescending{it.bytes}) {
                        canceled()
                        if(inspected>=1800 || budget>=3L*1024*1024*1024)break
                        if(c.bytes<256L*1024 || (c.owner to c.relative) in chosen || c.sha in existingObjects)continue
                        val entries=owners.getJSONObject(c.owner.name).getJSONObject("entries")
                        if(entries.has(c.relative) || counts.getValue(c.owner.name)>=8192)continue
                        if(c.bytes>3L*1024*1024*1024-budget)continue
                        inspected++;budget+=c.bytes
                        val entry=current.getValue(c.owner).getValue(c.relative)
                        val source=File(root(app,c.owner),c.relative)
                        require(RuntimeGenerationStore(root(app,c.owner)).inspectRelative(c.relative)==entry){"R99_SOURCE_CHANGED"}
                        val dest=objectFile(cas,entry)
                        val existed=exists(dest)
                        val stored=R99Codec.storeSmaller(source,dest,entry.size,entry.digest,canceled)
                        if(stored<=0)continue
                        require(verifyObject(cas,entry).length()==stored)
                        entries.put(c.relative,encode(entry))
                        counts[c.owner.name]=counts.getValue(c.owner.name)+1
                        singlePaths++
                        if(!existed){singleObjects++;newBytes+=stored}
                        val delta=entry.size-(if(existed)0 else stored)
                        singleGain+=delta;gain+=delta
                    }
                    j.put("r99SinglePaths",singlePaths).put("r99SingleGain",singleGain)
                        .put("r99SingleInspected",inspected).put("r99SingleInputBytes",budget)
                }
                j.put(prefix+"Extended",true).put(prefix+"AddedPaths",selected.sumOf{it.copies.size}+singlePaths)
                    .put(prefix+"EstimatedGain",gain).put(prefix+"NewBytes",newBytes)
                    .put("groups",j.getInt("groups")+selected.count{!it.reuse}+singleObjects)
                    .put("uniqueBytes",j.getLong("uniqueBytes")+newBytes)
                    .put("excessBytes",j.getLong("excessBytes")+gain)
                    .put("state","PACKING")
                // Every expanded projection must match the unchanged original seal.
                for(id in R76AptStorageReview.owners) {
                    val p=plan(j,id);val root=root(app,id)
                    require(RuntimeGenerationStore(root).treeDigest(projection(current.getValue(id),p.entries))==p.seal){"R89_PROJECTION"}
                }
                write(file,j)
            }
            var removed=0L
            val log=StringBuilder("AppForge R89 — incremental persistent packing\n")
            for((n,id) in R76AptStorageReview.owners.withIndex()) {
                canceled()
                val root=root(app,id);val p=plan(j,id)
                removed=Math.addExact(removed,packRoot(root,cas,p,canceled))
                log.appendLine(id.name+" PACKED=PASS ORIGINAL_LOGICAL_SEAL=PASS FILES="+p.entries.size)
                progress(n+1,7)
            }
            j.put("state","READY");write(file,j)
            require(R76AptStorageReview.owners.all{IsolatedModuleInstallerV3.ready(app,it)}){"R89_PACKED_NOT_READY"}
            log.appendLine(prefix.uppercase(java.util.Locale.ROOT)+"_EXTENSION=PASS ADDED_PATHS="+j.getInt(prefix+"AddedPaths")+" ESTIMATED_EXTRA="+j.getLong(prefix+"EstimatedGain")+" NEW_OBJECT_BYTES="+j.getLong(prefix+"NewBytes")+" REMOVED_THIS_RUN="+removed)
            if(prefix=="r99")log.appendLine("R99_SINGLE_PACK_PATHS="+j.optInt("r99SinglePaths")+" ESTIMATED_GAIN="+j.optLong("r99SingleGain")+" INSPECTED="+j.optInt("r99SingleInspected")+" INPUT_BYTES="+j.optLong("r99SingleInputBytes"))
            log.appendLine("EXTENSION_FREE_BEFORE="+before+" EXTENSION_FREE_AFTER="+home.usableSpace+" EXTENSION_FREE_DELTA="+(home.usableSpace-before))
            log.toString()
        }
    }
    /** Reversible encoding change, not deletion of original logical content.
     * Each atomic replacement is independently rehashed before publication. */
    fun compressForR91(app:Context,canceled:()->Unit={}):String {
        val cas=central(app)
        return RuntimeMutationLock.acquire(cas).use {
            val j=read(catalog(cas));require(j.getString("state")=="READY"){"R91_CATALOG_NOT_READY"}
            val entries=R76AptStorageReview.owners.flatMap{plan(j,it).entries.values}.distinctBy{it.digest}
            var saved=0L;var count=0
            for(e in entries.sortedByDescending{it.size}) {
                canceled()
                val f=verifyObject(cas,e,false)
                val delta=R91PackedObject.compress(f,e.size,e.digest,canceled)
                if(delta>0){saved=Math.addExact(saved,delta);count++}
            }
            for(id in R76AptStorageReview.owners)validate(root(app,id),cas,plan(j,id),canceled,true)
            "R91_CAS_COMPRESSION=PASS OBJECTS="+count+" STORED_BYTES_SAVED="+saved+" ORIGINAL_SEALS=PASS\n"
        }
    }
    fun recompressForR99(app:Context,canceled:()->Unit={}):String {
        val cas=central(app)
        return RuntimeMutationLock.acquire(cas).use {
            val j=read(catalog(cas));require(j.getString("state")=="READY"){"R99_CATALOG_NOT_READY"}
            val entries=R76AptStorageReview.owners.flatMap{plan(j,it).entries.values}.distinctBy{it.digest}
            val start=System.nanoTime()
            var saved=0L;var count=0;var examined=0;var inputBytes=0L
            var gzip=0;var bzip=0
            for(e in entries.sortedByDescending{it.size}) {
                canceled()
                if(examined>=900 || inputBytes>=2L*1024*1024*1024)break
                if(e.size<256L*1024 || e.size>2L*1024*1024*1024-inputBytes)continue
                val f=verifyObject(cas,e,false)
                val before=f.length()
                examined++;inputBytes+=e.size
                val delta=R99Codec.recompress(f,e.size,e.digest,canceled)
                if(delta>0){saved+=delta;count++;if(R99Codec.isBzip(f))bzip++ else gzip++}
                require(f.length()<=before){"R99_CODEC_GROWTH"}
            }
            for(id in R76AptStorageReview.owners)validate(root(app,id),cas,plan(j,id),canceled,true)
            "R99_CODEC=PASS REPACKED="+count+" GZIP9="+gzip+" BZIP2="+bzip+" STORED_BYTES_SAVED="+saved+" EXAMINED="+examined+" INPUT_BYTES="+inputBytes+" ELAPSED_MS="+((System.nanoTime()-start)/1_000_000L)+" ORIGINAL_SEALS=PASS\n"
        }
    }
    /** Read-only comparison of pinned ZIP entries with original packed objects
     * and remaining reviewed runtime files; no archive eviction is authorized. */
    fun archiveOverlapForR119(app:Context,canceled:()->Unit={}):String {
        val cas=central(app)
        return RuntimeMutationLock.acquire(cas).use {
            val j=read(catalog(cas));require(j.getString("state")=="READY"){"R119_CATALOG_NOT_READY"}
            val packed=R76AptStorageReview.owners.flatMap{plan(j,it).entries.values}.distinctBy{it.digest}
            val active=linkedMapOf<String,Long>()
            for(id in R76AptStorageReview.owners) {
                val current=validate(root(app,id),cas,plan(j,id),canceled,true)
                for((path,e) in current) {
                    if(e.kind=="file" && e.size>=65536L && R79R86Integrated.category(path)!=null)active[e.digest]=e.size
                }
            }
            val sizes=packed.associate{it.digest to it.size}+active
            val archiveRoot=R70SharedArchives.directory(app.noBackupFilesDir)
            val archives=R70SharedArchives.pins(app).filter{it.name.endsWith(".zip")}.distinctBy{it.sha}
                .map{it to R70SharedArchives.objectFile(archiveRoot,it.sha)}
                .filter{(_,f)->f.isFile}
            val matched=linkedSetOf<String>()
            var readBytes=0L;var count=0;var incomplete=false;var invalid=0
            for((pin,archive) in archives) {
                canceled()
                if(!VerifiedArtifactCache.matches(archive,pin.sha,pin.bytes,2L*1024*1024*1024)){invalid++;continue}
                val result=R119ArchiveReview.compareZip(archive,sizes,4L*1024*1024*1024-readBytes,canceled)
                matched.addAll(result.matches);readBytes+=result.readBytes;count++
                if(result.incomplete)incomplete=true
                if(readBytes>=4L*1024*1024*1024){incomplete=true;break}
            }
            val matchedPacked=packed.filter{it.digest in matched}
            val matchedActive=active.filterKeys{it in matched}
            val encoded=matchedPacked.sumOf{objectFile(cas,it).length()}
            "R119_ZIP_OVERLAP="+(if(incomplete||invalid>0)"PARTIAL" else "PASS")+" ARCHIVES="+count+
                " INVALID="+invalid+" HASHED_BYTES="+readBytes+" MATCHED_PACKED="+matchedPacked.size+
                " PACKED_ORIGINAL_BYTES="+matchedPacked.sumOf{it.size}+" PACKED_OBJECT_FILE_BYTES="+encoded+
                " MATCHED_ACTIVE_UNIQUE="+matchedActive.size+" ACTIVE_UNIQUE_BYTES="+matchedActive.values.sum()+
                " ARCHIVE_MUTATION=NO; ESTIMATED_PHYSICAL_SAVINGS=NOT_CLAIMED\n"
        }
    }
    /** Reference only original catalog bytes already present in exact pinned ZIPs.
     * The source archive is retained in a dedicated durable namespace before any
     * original CAS object is replaced. No root, receipt or original seal changes. */
    fun zipSourcesForR129(app:Context,canceled:()->Unit={}):String {
        val cas=central(app)
        return RuntimeMutationLock.acquire(cas).use {
            val j=read(catalog(cas));require(j.getString("state")=="READY"){"R129_CATALOG_NOT_READY"}
            val entries=R76AptStorageReview.owners.flatMap{plan(j,it).entries.values}.distinctBy{it.digest}
            for(id in R76AptStorageReview.owners)validate(root(app,id),cas,plan(j,id),canceled,true)
            val candidates=entries.filter{it.size>=65536L}.associate{it.digest to R129ZipSource.Item(objectFile(cas,it),it.size,it.digest)}
            val shared=R70SharedArchives.directory(app.noBackupFilesDir)
            var count=0;var saved=0L;var archives=0;var hashed=0L;var partial=false
            for(pin in R70SharedArchives.pins(app).filter{it.name.endsWith(".zip")}.distinctBy{it.sha}) {
                canceled()
                val source=R70SharedArchives.objectFile(shared,pin.sha)
                if(!source.isFile)continue
                require(VerifiedArtifactCache.matches(source,pin.sha,pin.bytes,2L*1024*1024*1024)){"R129_ARCHIVE_PIN"}
                val pending=candidates.filterValues{!R129ZipSource.isReference(it.file) && it.file.length()>4096L}
                if(pending.isEmpty())break
                val result=R119ArchiveReview.compareZip(source,pending.mapValues{it.value.size},(4L*1024*1024*1024-hashed).coerceAtLeast(0),canceled)
                hashed+=result.readBytes;partial=partial||result.incomplete
                if(result.entryNames.isNotEmpty()) {
                    val destination=R129ZipSource.retain(cas,source,pin.sha)
                    archives++
                    for((sha,name) in result.entryNames) {
                        canceled()
                        val item=pending.getValue(sha)
                        val delta=R129ZipSource.replace(item,destination,pin.sha,name,canceled)
                        if(delta>0){count++;saved+=delta}
                    }
                }
                if(hashed>=4L*1024*1024*1024){partial=true;break}
            }
            val swept=R109Blocks.sweep(objects(cas),entries.map{R109Blocks.Item(objectFile(cas,it),it.size,it.digest)},canceled)
            for(id in R76AptStorageReview.owners)validate(root(app,id),cas,plan(j,id),canceled,true)
            "R129_ZIP_SOURCES="+(if(partial)"PARTIAL" else "PASS")+" ARCHIVES="+archives+" OBJECTS="+count+
                " OBJECT_BYTES_SAVED="+saved+" UNUSED_BLOCK_BYTES="+swept+" HASHED_BYTES="+hashed+
                " ORIGINAL_SEALS=PASS; SOURCE_ARCHIVES_RETAINED=YES\n"
        }
    }
    /** Exact whole-archive duplicates use the already retained immutable source.
     * TAR entry review is read-only; never introduce slow sequential references. */
    fun archiveSourcesForR139(app:Context,canceled:()->Unit={}):String {
        val cas=central(app)
        return RuntimeMutationLock.acquire(cas).use {
            val j=read(catalog(cas));require(j.getString("state")=="READY"){"R139_CATALOG_NOT_READY"}
            val entries=R76AptStorageReview.owners.flatMap{plan(j,it).entries.values}.distinctBy{it.digest}
            R129ZipSource.Session().use{session->for(id in R76AptStorageReview.owners)validate(root(app,id),cas,plan(j,id),canceled,true,session)}
            val indexed=entries.associateBy{it.digest}
            val protected=R76AptStorageReview.owners.flatMap{id->plan(j,id).entries.filterKeys{R119ArchiveReview.directEvidence(it)}.values}.map{it.digest}.toSet()
            val shared=R70SharedArchives.directory(app.noBackupFilesDir)
            var count=0;var saved=0L;var reviewed=0;var unavailable=0;var partial=false;var scanned=0L
            val matched=linkedSetOf<String>()
            val tarLog=StringBuilder()
            var tarCount=0;var tarSaved=0L
            R129ZipSource.Session().use{session->
            for(pin in R70SharedArchives.pins(app).distinctBy{it.sha}) {
                canceled()
                val source=R70SharedArchives.objectFile(shared,pin.sha)
                if(!source.isFile)continue
                require(VerifiedArtifactCache.matches(source,pin.sha,pin.bytes,2L*1024*1024*1024)){"R139_ARCHIVE_PIN"}
                val e=indexed[pin.sha]
                if(e!=null && e.size==source.length()) {
                    val f=objectFile(cas,e)
                    if(!R129ZipSource.isReference(f) && f.length()>8192L) {
                        val dest=R129ZipSource.retain(cas,source,pin.sha)
                        val delta=R129ZipSource.replace(R129ZipSource.Item(f,e.size,e.digest),dest,pin.sha,R129ZipSource.WHOLE_ARCHIVE,canceled)
                        if(delta>0){count++;saved+=delta}
                    }
                }
                if(pin.name.endsWith(".tar.xz")||pin.name.endsWith(".tar.gz")||pin.name.endsWith(".tgz")) {
                    val archive=R70SharedArchives.objectFile(shared,pin.sha)
                    val candidates=entries.filter{!R129ZipSource.isReference(objectFile(cas,it)) && it.size>=65536L}.associate{it.digest to it.size}
                    val budget=(8L*1024*1024*1024-scanned).coerceAtLeast(0)
                    if(budget==0L){partial=true;continue}
                    val result=R139TarReview.compare(archive,pin.name,candidates,budget,canceled)
                    if(result.unavailable){unavailable++;continue}
                    reviewed++;scanned+=result.bytes;partial=partial||result.partial
                    matched.addAll(result.matches)
                    if(!result.partial){
                        val eligible=result.ordinals.filterKeys{it !in protected}.filter{(sha,_)->objectFile(cas,indexed.getValue(sha)).length()>8192L}
                        if(eligible.isNotEmpty()){
                            val destination=R129ZipSource.retain(cas,archive,pin.sha)
                            for((sha,ordinal) in eligible){
                                canceled();val entry=indexed.getValue(sha)
                                val delta=R129ZipSource.replace(R129ZipSource.Item(objectFile(cas,entry),entry.size,sha),destination,pin.sha,R229TarSource.name(pin.name,ordinal),canceled,session)
                                if(delta>0){tarCount++;tarSaved+=delta}
                            }
                        }
                    }
                    tarLog.appendLine("R219_TAR_ARCHIVE="+pin.name+" MATCHES="+result.matches.size+" EXPANDED_BYTES="+result.bytes+" PARTIAL="+result.partial+" MEMORY_LIMIT_KIB="+result.memoryLimitKiB+" MEMORY_NEEDED_KIB="+result.memoryNeededKiB)
                }
            }
            tarLog.appendLine("R229_TAR_INDEX_OPENS="+session.tarOpens)
            }
            val xz="R219_XZ_RECOMPRESSION=NOT_REPEATED"
            val swept=R109Blocks.sweep(objects(cas),entries.map{R109Blocks.Item(objectFile(cas,it),it.size,it.digest)},canceled)
            R129ZipSource.Session().use{session->for(id in R76AptStorageReview.owners)validate(root(app,id),cas,plan(j,id),canceled,true,session)}
            val matches=entries.filter{it.digest in matched && !R129ZipSource.isReference(objectFile(cas,it))}
            "R139_WHOLE_ARCHIVES=PASS OBJECTS="+count+" OBJECT_BYTES_SAVED="+saved+" UNUSED_BLOCK_BYTES="+swept+
                " ORIGINAL_SEALS=PASS\nR139_TAR_REVIEW="+(if(partial||unavailable>0)"PARTIAL" else "PASS")+
                " ARCHIVES="+reviewed+" CODEC_UNAVAILABLE="+unavailable+" EXPANDED_BYTES="+scanned+
                " MATCHED_OBJECTS="+matches.size+" MATCHED_OBJECT_FILE_BYTES="+matches.sumOf{objectFile(cas,it).length()}+
                " TAR_MUTATION="+(if(tarCount>0)"YES" else "NO")+"\n"+tarLog.toString()+
                "R229_TAR_REFERENCES=PASS OBJECTS="+tarCount+" OBJECT_BYTES_SAVED="+tarSaved+" SOURCE_ARCHIVES_RETAINED=YES ORIGINAL_SEALS=PASS\n"+xz+" ORIGINAL_SEALS=PASS\n"
        }
    }
    /** Rootfs archive migration leaves packed roots and rollback payloads unchanged. */
    fun rootfsCacheForR249(app:Context,canceled:()->Unit={}):String {
        val cas=central(app)
        return RuntimeMutationLock.acquire(cas).use {
            val j=read(catalog(cas));require(j.getString("state")=="READY"){"R249_CATALOG_NOT_READY"}
            R129ZipSource.Session().use{session->for(id in R76AptStorageReview.owners)validate(root(app,id),cas,plan(j,id),canceled,true,session)}
            val manifest=requireNotNull(com.appforge.studio.terminal.LinuxRuntimeManifestRegistry.find(LinuxDistribution.UBUNTU,LinuxArchitecture.ARM64)){"R249_MANIFEST"}
            val result=R249RootfsCache.compact(home(app),manifest.archiveSha256,manifest.maxArchiveBytes,canceled)
            require(VerifiedArtifactCache.matches(result.file,manifest.archiveSha256,null,manifest.maxArchiveBytes)){"R249_CANONICAL_MISSING"}
            R129ZipSource.Session().use{session->for(id in R76AptStorageReview.owners)validate(root(app,id),cas,plan(j,id),canceled,true,session)}
            "R249_ROOTFS_CACHE=PASS SHA256="+manifest.archiveSha256+" CANONICAL_BYTES="+result.file.length()+
                " MIGRATED="+result.migrated+" REMOVED_DUPLICATES="+result.removed+" LOGICAL_BYTES_SAVED="+result.saved+
                " PRESERVED_INVALID_OR_NONREGULAR="+result.preserved+" ORIGINAL_SEALS=PASS NETWORK=NOT_USED\n"
        }
    }
    /** Independent rollback storage; active CAS is never a rollback dependency. */
    fun rollbackPackForR239(app:Context,canceled:()->Unit={}):String {
        val cas=central(app)
        return RuntimeMutationLock.acquire(cas).use {
            val j=read(catalog(cas));require(j.getString("state")=="READY"){"R239_CATALOG_NOT_READY"}
            R129ZipSource.Session().use{session->for(id in R76AptStorageReview.owners)validate(root(app,id),cas,plan(j,id),canceled,true,session)}
            val log=StringBuilder();var count=0;var removed=0L;var saved=0L;var archiveBytes=0L
            for(id in R76AptStorageReview.owners){
                canceled();val parent=requireNotNull(root(app,id).parentFile)
                RuntimeMutationLock.acquire(parent).use{
                    for(name in listOf(".module-generation.json",".rootfs-activation.json",".r74-archive-compaction.json",".r78d-tmp-recovery.json"))require(!exists(File(parent,name))){"R239_PENDING_GENERATION"}
                    val dirs=parent.listFiles().orEmpty().filter{it.name.matches(Regex("[.]v3-previous-[0-9a-f-]{36}"))}
                    if(dirs.isNotEmpty()){
                        val registry=read(File(parent,".v3-snapshots.json"),1024L*1024)
                        for(dir in dirs){
                            canceled();require(registry.has(dir.name)&&!exists(File(parent,dir.name+".prune.json"))){"R239_REGISTRY"}
                            val expected=registry.getString(dir.name)
                            val result=R239RollbackArchive.pack(dir,expected,canceled)
                            require(RuntimeGenerationStore(dir).treeDigest(R239RollbackArchive.verifiedInventory(dir,expected,canceled))==expected)
                            count++;removed+=result.removed;saved+=result.saved;archiveBytes+=result.archiveBytes
                            log.appendLine("R239_ROLLBACK_OWNER="+id.name+" SEAL=PASS FILES_REMOVED="+result.files+" REMOVED_BYTES="+result.removed+" ARCHIVE_BYTES="+result.archiveBytes+" PACKED_SAVINGS="+result.saved)
                        }
                    }
                }
            }
            R129ZipSource.Session().use{session->for(id in R76AptStorageReview.owners)validate(root(app,id),cas,plan(j,id),canceled,true,session)}
            log.appendLine("R239_ROLLBACK_PACK=PASS SNAPSHOTS="+count+" REMOVED_THIS_RUN="+removed+" ARCHIVE_BYTES="+archiveBytes+" TOTAL_PACKED_SAVINGS="+saved+" CAS_DEPENDENCY=NO ORIGINAL_SEALS=PASS")
            log.toString()
        }
    }
    /** Read-only feasibility: compare independently sealed rollback files with
     * active CAS and with other verified rollback files. No snapshots rewritten. */
    fun rollbackReviewForR139(app:Context,canceled:()->Unit={}):String {
        val cas=central(app)
        return RuntimeMutationLock.acquire(cas).use {
            val j=read(catalog(cas));require(j.getString("state")=="READY"){"R139_CATALOG_NOT_READY"}
            var bytes=0L;var copies=0;var files=0L
            val known=R76AptStorageReview.owners.flatMap{plan(j,it).entries.values}.associate{it.digest to it.size}
            val seen=linkedMapOf<String,Long>()
            var verified=0;var unverified=0;var verifiedBytes=0L;var casOverlap=0L;var repeatBytes=0L
            val details=StringBuilder()
            for(id in R76AptStorageReview.owners) {
                canceled()
                val parent=requireNotNull(root(app,id).parentFile)
                RecoveryPathAnchor.check(parent)
                val registryFile=File(parent,".v3-snapshots.json")
                val registry=if(exists(registryFile))read(registryFile,1024L*1024) else JSONObject()
                for(dir in parent.listFiles().orEmpty().filter{it.name.matches(Regex("[.]v3-previous-[0-9a-f-]{36}"))}) {
                    RecoveryPathAnchor.check(dir)
                    require(dir.isDirectory)
                    val usage=RuntimeStorageBudget.measure(dir,canceled)
                    bytes+=usage.logicalBytes;files+=usage.files;copies++
                    val store=RuntimeGenerationStore(dir)
                    val expected=registry.optString(dir.name)
                    val inventory=if(R239RollbackArchive.packed(dir))R239RollbackArchive.verifiedInventory(dir,expected,canceled) else store.acceptanceInventory(canceled)
                    val actual=store.treeDigest(inventory)
                    if(!shaPattern.matches(expected)||expected!=actual){
                        unverified++
                        details.appendLine("R219_ROLLBACK_OWNER="+id.name+" SEAL=UNVERIFIED LOGICAL_BYTES="+usage.logicalBytes)
                        continue
                    }
                    verified++
                    var localCas=0L;var localRepeat=0L;var localUnique=0L;var localBytes=0L
                    for(e in inventory.values){
                        canceled()
                        if(e.kind!="file")continue
                        localBytes+=e.size
                        if(known[e.digest]==e.size)localCas+=e.size
                        else if(seen[e.digest]==e.size)localRepeat+=e.size
                        else {seen[e.digest]=e.size;localUnique+=e.size}
                    }
                    verifiedBytes+=localBytes;casOverlap+=localCas;repeatBytes+=localRepeat
                    details.appendLine("R219_ROLLBACK_OWNER="+id.name+" SEAL=PASS LOGICAL_BYTES="+localBytes+
                        " CAS_MATCH_BYTES="+localCas+" ROLLBACK_REPEAT_BYTES="+localRepeat+" UNIQUE_RAW_BYTES="+localUnique)
                }
            }
            "R139_ROLLBACK_REVIEW=PASS COPIES="+copies+" LOGICAL_BYTES="+bytes+" ENTRIES="+files+" MUTATION=NO\n"+
                details.toString()+"R219_ROLLBACK_PLAN=READ_ONLY VERIFIED="+verified+" UNVERIFIED="+unverified+
                " VERIFIED_BYTES="+verifiedBytes+" CAS_MATCH_BYTES="+casOverlap+" ROLLBACK_REPEAT_BYTES="+repeatBytes+
                " UNIQUE_RAW_BYTES="+seen.values.sum()+" ESTIMATED_PHYSICAL_SAVINGS=NOT_CLAIMED\n"
        }
    }
    /** Block encoding only of catalog-owned objects; original tree and file hashes remain unchanged. */
    fun blockPackForR109(app:Context,canceled:()->Unit={}):String {
        val cas=central(app)
        return RuntimeMutationLock.acquire(cas).use {
            val j=read(catalog(cas));require(j.getString("state")=="READY"){"R109_CATALOG_NOT_READY"}
            val entries=R76AptStorageReview.owners.flatMap{plan(j,it).entries.values}.distinctBy{it.digest}
            for(id in R76AptStorageReview.owners)validate(root(app,id),cas,plan(j,id),canceled,true)
            val candidates=entries.map{R109Blocks.Item(objectFile(cas,it),it.size,it.digest)}
            val report=R109Blocks.optimize(objects(cas),candidates,canceled)
            for(id in R76AptStorageReview.owners)validate(root(app,id),cas,plan(j,id),canceled,true)
            report+" ORIGINAL_SEALS=PASS\n"
        }
    }
    fun restoreAll(app:Context,canceled:()->Unit={},progress:(Int,Int)->Unit={_,_->}):String {
        val home=home(app);val cas=central(app);val before=home.usableSpace
        require(exists(catalog(cas))){"R87_NO_CATALOG"}
        return RuntimeMutationLock.acquire(cas).use {
            val file=catalog(cas);val j=read(file)
            var rollbackRestored=0L
            for(id in R76AptStorageReview.owners){
                val parent=requireNotNull(root(app,id).parentFile)
                RuntimeMutationLock.acquire(parent).use{rollbackRestored+=R239RollbackArchive.hydrateRegistered(parent,canceled)}
            }
            j.put("state","RESTORING");write(file,j)
            val log=StringBuilder("AppForge R87 — restore all\n")
            log.appendLine("R239_ROLLBACK_HYDRATE=PASS RESTORED_BYTES="+rollbackRestored)
            for((n,id) in R76AptStorageReview.owners.withIndex()) {
                canceled()
                val root=root(app,id)
                val p=plan(j,id)
                val bytes=restoreRoot(root,cas,p,canceled)
                require(!hasMarker(root))
                log.appendLine(id.name+" RESTORE=PASS BYTES="+bytes)
                progress(n+1,7)
            }
            // No manifest refers to an absent file now. Only catalog-owned,
            // independently hashed objects can be retired. Never touch other files.
            require(R76AptStorageReview.owners.none{hasMarker(root(app,it))})
            val entries=R76AptStorageReview.owners.flatMap{plan(j,it).entries.values}.distinctBy{it.digest}
            R129ZipSource.Session().use{session->for(e in entries) {
                canceled()
                val f=objectFile(cas,e)
                if(exists(f)){verifyObject(cas,e,session=session,canceled=canceled);Files.delete(f.toPath());RuntimeFileClone.sync(objects(cas),true)}
            }}
            R109Blocks.sweep(objects(cas),emptyList(),canceled)
            R129ZipSource.returnArchives(cas,File(home,R70SharedArchives.DIRECTORY),canceled)
            Files.delete(file.toPath());RuntimeFileClone.sync(cas,true)
            log.appendLine("R87=RESTORED FREE_BEFORE="+before+" FREE_AFTER="+home.usableSpace)
            log.appendLine("CAS_CATALOG_REMOVED=YES; ROLLBACK_COPIES_UNCHANGED=YES; MAIN_PROMOTION=NO")
            log.toString()
        }
    }
}
