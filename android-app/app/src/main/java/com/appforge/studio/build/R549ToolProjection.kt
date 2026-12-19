package com.appforge.studio.build

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFilePermission
import org.json.JSONObject

/**
 * R87-style reversible content representation for fresh R540 candidates.
 * The original complete tree digest is committed in the compact root's
 * manifest, which is itself covered by the path-stable physical seal.
 * Candidate payloads use a separate namespace inside the existing R87
 * content store: no legacy catalog changes or GC authority.
 * Never execute a compact root or bind shared blobs into a writable guest.
 */
internal object R549ToolProjection {
    const val DIRECTORY="candidate-objects-v1"
    private const val MARKER=".r549-tool-projection-v1.json"
    private const val MAX=2L*1024*1024*1024
    private const val MAX_RECORD=8L*1024*1024
    private const val MIN=32L*1024
    private const val MIN_EXECUTABLE=128L*1024
    private const val COMPRESSION_BUDGET=512L*1024*1024
    private const val MAX_ENTRIES=8192
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val sha=Regex("[0-9a-f]{64}")
    internal data class Plan(val original:String,val entries:Map<String,RuntimeGenerationStore.Entry>)
    internal data class Report(val files:Int,val logicalBytes:Long,val newBytes:Long,
        val ubuntuFiles:Int=0,val ubuntuLogicalBytes:Long=0,
        val npmFiles:Int=0,val npmLogicalBytes:Long=0,
        val wheelFiles:Int=0,val wheelLogicalBytes:Long=0,
        val rustFiles:Int=0,val rustLogicalBytes:Long=0,
        val windowsFiles:Int=0,val windowsLogicalBytes:Long=0,
        val androidToolFiles:Int=0,val androidToolLogicalBytes:Long=0,
        val baseFiles:Int=0,val baseLogicalBytes:Long=0,
        val reflinkFiles:Int=0,val reflinkLogicalBytes:Long=0)
    fun directory(app:Context)=File(File(RecoveryPathAnchor.checkedAndroidPath(app.noBackupFilesDir),R87PersistentContent.DIRECTORY),DIRECTORY)
    private fun ensureDirectory(dir:File){
        RecoveryPathAnchor.check(dir)
        if(!Files.exists(dir.toPath(),nf))require(dir.mkdir())
        require(Files.isDirectory(dir.toPath(),nf))
    }
    internal fun eligible(relative:String,e:RuntimeGenerationStore.Entry):Boolean {
        val minimum=if(e.executable)MIN_EXECUTABLE else MIN
        if(e.kind!="file" || e.size !in 1..MAX || !sha.matches(e.digest))return false
        if(R549UbuntuContent.eligible(relative,e))return true
        if(R555PythonWheelContent.eligible(relative,e))return true
        if(R555RustContent.eligible(relative,e))return true
        if(R555WindowsContent.eligible(relative,e))return true
        if(R555AndroidToolContent.eligible(relative,e))return true
        if(R555NpmContent.eligible(relative,e))return true
        if(e.size<minimum)return false
        if(R259ReviewedTools.category(relative,e.digest,e.size)==null)return false
        val base="opt/appforge-device/"
        // Ubuntu is separately allowlisted. No dpkg state, .l2s, project
        // caches, transforms, npm writable state or metadata receipts.
        val apt=relative.matches(Regex(base+"apt-snapshot-v1/arm64-"+AptModuleLocks.SNAPSHOT+
            "/(archives/[a-f0-9]{64}[.]deb|lists/snapshot[.]ubuntu[.]com_ubuntu_[A-Za-z0-9_.-]+)"))
        // The signed snapshot and deb payloads are recoverable byte objects,
        // not dpkg state. A digest-named deb must match its own filename.
        if(apt)return !relative.endsWith(".deb") || relative.substringAfterLast('/').removeSuffix(".deb")==e.digest
        return relative.startsWith(base+"jdk-17/") ||
            relative.startsWith(base+"gradle-") ||
            relative.startsWith("root/.gradle-appforge/caches/modules-2/files-2.1/") ||
            relative.startsWith(base+"android-sdk/platforms/") ||
            relative.startsWith(base+"android-sdk/build-tools/") ||
            relative.startsWith(base+"android-sdk/ndk/") ||
            relative.startsWith(base+"android-sdk/cmake/") ||
            relative.startsWith(base+"ndk-host-v7/") ||
            relative.startsWith(base+"expo-sdk-36/platforms/") ||
            relative.startsWith(base+"expo-sdk-36/build-tools/") ||
            relative.startsWith(base+"rust-") ||
            relative.startsWith(base+"node-")
    }
    private fun mode(e:RuntimeGenerationStore.Entry):Set<PosixFilePermission>{
        val parsed=e.permissions.split(',').filter{it.isNotEmpty()}.map{PosixFilePermission.valueOf(it)}.toSet()
        require(parsed.map{it.name}.sorted().joinToString(",")==e.permissions)
        return parsed
    }
    private fun marker(root:File)=File(root,MARKER).also{RecoveryPathAnchor.check(it)}
    private fun objectFile(cas:File,e:RuntimeGenerationStore.Entry)=
        File(cas,e.digest).also{require(sha.matches(e.digest));RecoveryPathAnchor.check(it)}
    private fun encodedSource(cas:File,e:RuntimeGenerationStore.Entry):File{
        val f=objectFile(cas,e)
        require(Files.isRegularFile(f.toPath(),nf)){"R549_TOOL_OBJECT_INVALID"}
        // This namespace admits only raw or gzip. Format validation is not
        // content admission: the caller must hash or decode-and-hash.
        if(f.length()!=e.size)require(f.length() in 1 until e.size &&
            f.inputStream().use{it.read()==0x1f && it.read()==0x8b}){"R549_TOOL_OBJECT_INVALID"}
        return f
    }
    private fun source(cas:File,e:RuntimeGenerationStore.Entry,canceled:()->Unit,hasher:R525Digest.FileHasher):File{
        val f=encodedSource(cas,e)
        if(f.length()==e.size)require(hasher.sha(f,canceled)==e.digest){"R549_TOOL_OBJECT_INVALID"}
        else require(R91PackedObject.valid(f,e.size,e.digest,canceled=canceled)){"R549_TOOL_OBJECT_INVALID"}
        return f
    }
    private fun file(root:File,relative:String)=File(root,relative).also{
        require(!File(relative).isAbsolute && relative.split('/').none{p->p.isEmpty() || p=="." || p==".."})
        RecoveryPathAnchor.check(it)
        require(it.toPath().startsWith(root.toPath()))
    }
    private fun encode(plan:Plan):ByteArray{
        val entries=JSONObject()
        for((rel,e) in plan.entries.toSortedMap())entries.put(rel,JSONObject()
            .put("bytes",e.size).put("sha",e.digest).put("execute",e.executable).put("mode",e.permissions))
        return JSONObject().put("schema",1).put("original",plan.original).put("entries",entries)
            .toString().toByteArray(Charsets.UTF_8)
    }
    internal fun read(root:File):Plan?{
        val m=marker(root)
        if(!Files.exists(m.toPath(),nf))return null
        require(Files.isRegularFile(m.toPath(),nf) && m.length() in 1..MAX_RECORD)
        val raw=m.readBytes()
        val j=JSONObject(raw.toString(Charsets.UTF_8))
        require(j.length()==3 && j.getInt("schema")==1)
        val original=j.getString("original");require(sha.matches(original))
        val rows=j.getJSONObject("entries")
        require(rows.length() in 1..8192)
        val entries=rows.keys().asSequence().associateWith{relative->
            val row=rows.getJSONObject(relative);require(row.length()==4)
            val e=RuntimeGenerationStore.Entry("file",row.getLong("bytes"),row.getString("sha"),
                row.getBoolean("execute"),row.getString("mode"))
            require(eligible(relative,e) || R556UbuntuBaseContent.eligible(relative,e));mode(e);file(root,relative);e
        }
        val plan=Plan(original,entries)
        require(raw.contentEquals(encode(plan))){"R549_TOOL_MANIFEST_ENCODING"}
        return plan
    }
    private fun projection(raw:Map<String,RuntimeGenerationStore.Entry>,plan:Plan):Map<String,RuntimeGenerationStore.Entry>{
        require(raw[MARKER]?.kind=="file" && plan.entries.keys.none{it in raw}){"R549_TOOL_PROJECTION_COLLISION"}
        return (raw-MARKER)+plan.entries
    }
    /** Validates the projection relationship only, not its referenced bytes.
     * Storage maintenance collects these references and verifies every object
     * in its dedicated reencode pass. Never sufficient for execution. */
    internal fun verifyManifest(root:File,raw:Map<String,RuntimeGenerationStore.Entry>):Plan?{
        val plan=read(root)?:return null
        require(RuntimeGenerationStore(root).treeDigest(projection(raw,plan))==plan.original){"R549_TOOL_ORIGINAL_SEAL"}
        return plan
    }
    internal fun verify(root:File,cas:File,raw:Map<String,RuntimeGenerationStore.Entry>,canceled:()->Unit={},
        objects:R553SharedVerificationSession?=null,counts:R607Counts?=null):Plan?{
        val plan=verifyManifest(root,raw)?:return null
        counts?.layerObserver?.let{record->plan.entries.forEach{(path,e)->record(path,e.digest,e.size)}}
        val hasher=R525Digest.FileHasher()
        val groups=plan.entries.values.groupBy{it.digest}
        require(groups.values.all{rows->rows.all{it.size==rows.first().size}}){"R553_SHARED_OBJECT_SIZE_CONFLICT"}
        for(rows in groups.values){
            canceled()
            val e=rows.first()
            counts?.tool(e.digest,rows.size)
            if(objects==null)source(cas,e,canceled,hasher)
            else objects.verify(encodedSource(cas,e),e.digest,e.size,"TOOL_RAW_OR_GZIP",canceled){
                source(cas,e,canceled,hasher)
            }
        }
        return plan
    }
    fun verify(app:Context,root:File,raw:Map<String,RuntimeGenerationStore.Entry>,canceled:()->Unit={}){
        verify(root,directory(app),raw,canceled)
    }
    internal fun verifyInSession(app:Context,root:File,raw:Map<String,RuntimeGenerationStore.Entry>,
        canceled:()->Unit,objects:R553SharedVerificationSession){
        verify(root,directory(app),raw,canceled,objects)
    }
    fun compactPreparing(app:Context,root:File,owner:OfflineModuleId,stage:R540MigrationStage,canceled:()->Unit,
        baseline:R556UbuntuBaseContent.Snapshot?=null):Report{
        val arch=requireNotNull(com.appforge.studio.terminal.LinuxArchitecture.fromAndroidAbis(android.os.Build.SUPPORTED_ABIS.toList()))
        val generation=R540PathStableGeneration.open(stage.checkedHome(app),owner,arch)
        require(root==generation.root);generation.requirePreparing()
        if(baseline!=null){
            require(baseline.root==root.absoluteFile)
            val manifest=requireNotNull(com.appforge.studio.terminal.LinuxRuntimeManifestRegistry.find(
                com.appforge.studio.terminal.LinuxDistribution.UBUNTU,arch))
            require(baseline.archive==manifest.archiveSha256)
        }
        val protected=(IsolatedModuleInstallerV3.protectedEvidencePaths(owner)+
            listOf("opt/appforge-device/node-26.14.0/lib/node_modules/npm/bin/npm-cli.js")).flatMap{rel->
            val f=File(root,rel).canonicalFile
            require(f.toPath().startsWith(root.toPath()))
            listOf(rel,f.relativeTo(root).invariantSeparatorsPath)
        }.toSet()
        val cas=directory(app)
        ensureDirectory(requireNotNull(cas.parentFile));ensureDirectory(cas)
        return compact(root,cas,protected,canceled,baseline?.entries.orEmpty())
    }
    internal fun compact(root:File,cas:File,protected:Set<String>,canceled:()->Unit={}):Report=
        compact(root,cas,protected,canceled,emptyMap())

    /** Within the same manifest budget, prefer verified-address candidates
     * with an existing CAS object, then repeated content in this root, then
     * larger unique payloads. Existing objects still require full verification
     * before any private file can be removed. */
    internal fun selectEntries(candidates:Map<String,RuntimeGenerationStore.Entry>,limit:Int,
        hasObject:(RuntimeGenerationStore.Entry)->Boolean):Map<String,RuntimeGenerationStore.Entry> =
        selectEntries(candidates,limit,emptySet(),hasObject)

    internal fun selectEntries(candidates:Map<String,RuntimeGenerationStore.Entry>,limit:Int,
        commonBase:Set<String>,hasObject:(RuntimeGenerationStore.Entry)->Boolean):Map<String,RuntimeGenerationStore.Entry>{
        require(limit in 1..MAX_ENTRIES && candidates.keys.containsAll(commonBase))
        val groups=candidates.entries.groupBy{it.value.digest}
        require(groups.values.all{rows->rows.all{it.value.size==rows.first().value.size}}){
            "R598_PROJECTION_DIGEST_SIZE_CONFLICT"
        }
        val present=groups.mapValues{(_,rows)->hasObject(rows.first().value)}
        val ordered=groups.values.sortedWith(
            compareByDescending<List<Map.Entry<String,RuntimeGenerationStore.Entry>>>{it.first().value.size}
                .thenBy{rows->rows.minOf{it.key}})
        val selected=linkedMapOf<String,RuntimeGenerationStore.Entry>()
        fun take(rows:List<Map.Entry<String,RuntimeGenerationStore.Entry>>,count:Int){
            for(row in rows.sortedBy{it.key}.take(count))selected[row.key]=row.value
        }
        // Existing verified-address objects have no new payload cost.
        for(rows in ordered.filter{present.getValue(it.first().value.digest)}){
            take(rows,limit-selected.size)
        }
        // A new digest with only one admitted copy has no deduplication
        // benefit yet. Reserve at least two slots for a new repeated group.
        for(rows in ordered.filter{!present.getValue(it.first().value.digest) && it.size>1}){
            if(limit-selected.size>=2)take(rows,limit-selected.size)
        }
        // Seed substantial unchanged vendor-base objects before unproven
        // singletons. This gives later owners of the same verified Ubuntu
        // archive a chance to reuse them; it is not a savings guarantee.
        // Keep smaller base files in the ordinary size-ranked remainder.
        val remaining=candidates.entries.filter{it.key !in selected}
            .sortedWith(compareByDescending<Map.Entry<String,RuntimeGenerationStore.Entry>>{
                it.key in commonBase && it.value.size>=64L*1024
            }.thenByDescending{it.value.size}.thenBy{it.key})
        for(row in remaining.take(limit-selected.size))selected[row.key]=row.value
        return selected
    }
    internal fun compact(root:File,cas:File,protected:Set<String>,canceled:()->Unit={},
        baseline:Map<String,RuntimeGenerationStore.Entry>):Report{
        RecoveryPathAnchor.check(root);RecoveryPathAnchor.check(cas)
        require(Files.isDirectory(cas.toPath(),nf) && !Files.exists(marker(root).toPath(),nf))
        val store=RuntimeGenerationStore(root)
        val before=store.acceptanceInventory(canceled)
        fun key(f:File):String?=Files.readAttributes(f.toPath(),BasicFileAttributes::class.java,nf).fileKey()?.toString()
        val protectedKeys=protected.mapNotNull{rel->
            // Witnesses may themselves be authentic guest symlinks. The
            // canonical contained target was also added by the caller;
            // never pass a symbolic witness to the strict mutation path.
            val f=File(root,rel).canonicalFile
            require(f.toPath().startsWith(root.toPath()))
            if(Files.isRegularFile(f.toPath(),nf)){
                RecoveryPathAnchor.check(f);requireNotNull(key(f))
            }else null
        }.toSet()
        // Protect all direct aliases, including canonical targets of symlinks.
        val linked=before.filterValues{it.kind=="link"}.mapNotNull{(rel,_)->
            val resolved=runCatching{File(root,rel).canonicalFile}.getOrNull()?:return@mapNotNull null
            if(resolved.toPath().startsWith(root.toPath()) && Files.isRegularFile(resolved.toPath(),nf))key(resolved) else null
        }.toSet()
        // Absolute guest links are resolved relative to the guest root,
        // not the Android host. Protect direct targets and conservatively
        // exclude Ubuntu payloads below directory aliases.
        val ubuntuAliases=R549UbuntuContent.aliasTargets(root,before,canceled)
        val eligibleEntries=before.filter{(rel,e)->
            canceled()
            val admitted=eligible(rel,e) || R556UbuntuBaseContent.unchanged(rel,e,baseline)
            if(rel in protected || !admitted)false else {
                val original=file(root,rel)
                val inode=key(original)
                // Every projected file, not only Ubuntu payloads, must be
                // independent and outside direct or ancestor guest aliases.
                inode!=null && inode !in protectedKeys && inode !in linked &&
                    R549UbuntuContent.independent(original) &&
                    !R549UbuntuContent.coveredByAlias(rel,ubuntuAliases)
            }
        }
        // Unselected files remain private and intact.
        val commonBase=eligibleEntries.filter{(rel,e)->
            R556UbuntuBaseContent.unchanged(rel,e,baseline)
        }.keys
        val entries=selectEntries(eligibleEntries,MAX_ENTRIES,commonBase){e->
            canceled();Files.isRegularFile(objectFile(cas,e).toPath(),nf)
        }
        if(entries.isEmpty())return Report(0,0,0)
        // Verify each digest-addressed npm payload before creating any new
        // projection marker or removing private files. No cache-index mutation.
        for((rel,e) in entries){
            canceled()
            if(R555NpmContent.eligible(rel,e))R555NpmContent.requireContent(rel,file(root,rel),e,canceled)
            if(R555PythonWheelContent.eligible(rel,e))R555PythonWheelContent.requireContent(rel,file(root,rel),e,canceled)
            if(R555AndroidToolContent.expoCacheDigest(rel)!=null)
                R555AndroidToolContent.requireExpoCacheContent(rel,file(root,rel),e,canceled)
        }
        val plan=Plan(store.treeDigest(before),entries)
        val manifest=encode(plan);require(manifest.size.toLong()<=MAX_RECORD)
        var newBytes=0L
        var compressionInput=0L
        val hasher=R525Digest.FileHasher()
        for((rel,e) in entries.entries.distinctBy{it.value.digest}){
            canceled()
            val original=file(root,rel)
            val dest=objectFile(cas,e)
            if(!Files.exists(dest.toPath(),nf)){
                require(cas.usableSpace>e.size+64L*1024*1024){"R549_TOOL_CAS_SPACE"}
                val tmp=File(cas,".r549-"+java.util.UUID.randomUUID()+".part")
                try{
                    RuntimeFileClone.copy(original.toPath(),tmp.toPath(),false)
                    require(tmp.length()==e.size && hasher.sha(tmp,canceled)==e.digest)
                    require(!Files.exists(dest.toPath(),nf))
                    Files.move(tmp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE)
                    RuntimeFileClone.sync(cas,true)
                    // Reuse the existing verified gzip codec. Restrict CPU
                    // cost to a bounded number of likely compressible bytes.
                    // Already-compressed archives are left raw.
                    if(e.size>=1024L*1024 && compressionInput+e.size<=COMPRESSION_BUDGET &&
                        (rel.endsWith(".so") || rel.endsWith(".a") || rel.endsWith("/lib/modules") ||
                            rel.endsWith(".dll") || rel.endsWith(".exe") || rel.endsWith(".h"))){
                        compressionInput=Math.addExact(compressionInput,e.size)
                        R91PackedObject.compress(dest,e.size,e.digest,canceled)
                    }
                    newBytes=Math.addExact(newBytes,dest.length())
                }finally{Files.deleteIfExists(tmp.toPath())}
            }
            require(!Files.isSameFile(source(cas,e,canceled,hasher).toPath(),original.toPath()))
        }
        // PREPARING remains unselected on interruption. Original full seal is
        // recorded before removing only exact, recoverable private copies.
        val temp=Files.createTempFile(root.toPath(),".r549-tools-",".part").toFile()
        try{
            FileOutputStream(temp).use{it.write(manifest);it.fd.sync()}
            Files.move(temp.toPath(),marker(root).toPath(),StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(root,true)
        }finally{Files.deleteIfExists(temp.toPath())}
        for((rel,e) in entries){
            canceled()
            val original=file(root,rel)
            val obj=source(cas,e,canceled,hasher)
            require(store.inspectRelative(rel)==e && !Files.isSameFile(obj.toPath(),original.toPath()))
            require(R549UbuntuContent.independent(original)){"R553_TOOL_ALIAS_CHANGED"}
            Files.delete(original.toPath())
            RuntimeFileClone.sync(original.parentFile!!,true)
        }
        verify(root,cas,store.acceptanceInventory(canceled),canceled)
        val ubuntu=entries.filter{(rel,e)->R549UbuntuContent.eligible(rel,e)}
        val npm=entries.filter{(rel,e)->R555NpmContent.eligible(rel,e)}
        val wheels=entries.filter{(rel,e)->R555PythonWheelContent.eligible(rel,e)}
        val rust=entries.filter{(rel,e)->R555RustContent.eligible(rel,e)}
        val windows=entries.filter{(rel,e)->R555WindowsContent.eligible(rel,e)}
        val androidTools=entries.filter{(rel,e)->R555AndroidToolContent.eligible(rel,e)}
        val baseOnly=entries.filter{(rel,e)->!eligible(rel,e) && R556UbuntuBaseContent.unchanged(rel,e,baseline)}
        return Report(entries.size,entries.values.sumOf{it.size},newBytes,ubuntu.size,ubuntu.values.sumOf{it.size},npm.size,npm.values.sumOf{it.size},wheels.size,wheels.values.sumOf{it.size},rust.size,rust.values.sumOf{it.size},windows.size,windows.values.sumOf{it.size},androidTools.size,androidTools.values.sumOf{it.size},baseOnly.size,baseOnly.values.sumOf{it.size})
    }
    internal fun restore(root:File,cas:File,canceled:()->Unit={}):Report=restoreImpl(root,cas,canceled,null)
    private fun restoreImpl(root:File,cas:File,canceled:()->Unit,fast:R609Scratch?):Report{
        val plan=read(root)?:return Report(0,0,0)
        val store=RuntimeGenerationStore(root)
        // The caller independently verifies the compact clone and rebases .l2s
        // before this step. Its current seal is therefore the rebased variant.
        val before=fast?.take(root)?:store.acceptanceInventory(canceled)
        val decoded=HashMap<String,File>()
        require(plan.entries.keys.none{it in before})
        val bytes=plan.entries.values.sumOf{it.size}
        require(root.usableSpace>bytes+64L*1024*1024){"R549_TOOL_RESTORE_SPACE"}
        // A successful local isolation probe is required before using FICLONE.
        // Raw CAS bytes only; compressed objects still need verified decoding.
        val canClone=plan.entries.values.any{encodedSource(cas,it).length()==it.size} &&
            RuntimeFileClone.supported(root,false)
        var reflinkFiles=0;var reflinkBytes=0L
        val hasher=R525Digest.FileHasher()
        R129ZipSource.Session().use{session->
            for((rel,e) in plan.entries){
                canceled()
                val dest=file(root,rel)
                val obj=encodedSource(cas,e)
                // Decode and SHA-256 verify in the same write pass. A failed
                // decode removes the partial file; independent full output
                // inventory below remains mandatory before execution.
                val previous=decoded[e.digest]
                if(fast!=null && previous!=null){
                    // Only within this still private clone, never across execution.
                    RuntimeFileClone.copyScratch(previous.toPath(),dest.toPath(),canClone)
                    require(!Files.isSameFile(previous.toPath(),dest.toPath()) &&
                        dest.length()==e.size && hasher.sha(dest,canceled)==e.digest){"R609_DECODE_COPY_CHANGED"}
                    fast.duplicateDecodesAvoided++
                }else if(canClone && obj.length()==e.size){
                    try{
                        val cloned=RuntimeFileClone.copyScratch(obj.toPath(),dest.toPath(),true)
                        require(!Files.isSameFile(obj.toPath(),dest.toPath()) &&
                            dest.length()==e.size && hasher.sha(dest,canceled)==e.digest){"R556_CLONE_CONTENT_MISMATCH"}
                        if(cloned){reflinkFiles++;reflinkBytes=Math.addExact(reflinkBytes,e.size)}
                    }catch(error:Throwable){Files.deleteIfExists(dest.toPath());throw error}
                }else R91PackedObject.materializeDisposable(obj,dest,e.size,e.digest,session,canceled)
                try{
                    if(R555NpmContent.eligible(rel,e))R555NpmContent.requireContent(rel,dest,e,canceled)
                    if(R555PythonWheelContent.eligible(rel,e))R555PythonWheelContent.requireContent(rel,dest,e,canceled)
                    if(R555AndroidToolContent.expoCacheDigest(rel)!=null)
                        R555AndroidToolContent.requireExpoCacheContent(rel,dest,e,canceled)
                }catch(error:Exception){Files.deleteIfExists(dest.toPath());throw error}
                Files.setPosixFilePermissions(dest.toPath(),mode(e))
                require(!Files.isSameFile(obj.toPath(),dest.toPath()) &&
                    Files.isRegularFile(dest.toPath(),nf) && dest.length()==e.size &&
                    Files.getPosixFilePermissions(dest.toPath(),nf)==mode(e) &&
                    Files.isExecutable(dest.toPath())==e.executable)
                if(fast!=null && obj.length()<e.size && dest.canRead())decoded[e.digest]=dest
                // The streaming materializer already verified exact bytes.
                // The independent final acceptanceInventory below hashes
                // every restored file again; no extra per-file hash here.
            }
        }
        if(fast==null)require(store.acceptanceInventory(canceled)==before+plan.entries){"R549_TOOL_RESTORE_TREE_MISMATCH"}
        else require(R610Layers.matches(before,plan.entries,fast.inventory(root,canceled),false,canceled)){"R549_TOOL_RESTORE_TREE_MISMATCH"}
        val ubuntu=plan.entries.filter{(rel,e)->R549UbuntuContent.eligible(rel,e)}
        val npm=plan.entries.filter{(rel,e)->R555NpmContent.eligible(rel,e)}
        val wheels=plan.entries.filter{(rel,e)->R555PythonWheelContent.eligible(rel,e)}
        val rust=plan.entries.filter{(rel,e)->R555RustContent.eligible(rel,e)}
        val windows=plan.entries.filter{(rel,e)->R555WindowsContent.eligible(rel,e)}
        val androidTools=plan.entries.filter{(rel,e)->R555AndroidToolContent.eligible(rel,e)}
        val baseOnly=plan.entries.filter{(rel,e)->!eligible(rel,e) && R556UbuntuBaseContent.eligible(rel,e)}
        return Report(plan.entries.size,bytes,0,ubuntu.size,ubuntu.values.sumOf{it.size},npm.size,npm.values.sumOf{it.size},wheels.size,wheels.values.sumOf{it.size},rust.size,rust.values.sumOf{it.size},windows.size,windows.values.sumOf{it.size},androidTools.size,androidTools.values.sumOf{it.size},baseOnly.size,baseOnly.values.sumOf{it.size},reflinkFiles,reflinkBytes)
    }
    fun restoreDisposable(app:Context,root:File,canceled:()->Unit={}):Report=restoreTrial(app,root,canceled,null)
    internal fun restoreTrial(app:Context,root:File,canceled:()->Unit,fast:R609Scratch?):Report{
        val cache=RecoveryPathAnchor.checkedAndroidPath(app.cacheDir)
        RecoveryPathAnchor.check(root)
        require(root.parentFile?.parentFile==cache && root.parentFile!!.name.startsWith("r78b-native-") && root.name=="rootfs")
        return restoreImpl(root,directory(app),canceled,fast)
    }
}
