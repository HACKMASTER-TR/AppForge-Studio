package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.BuildConfig
import com.appforge.studio.terminal.LinuxArchitecture
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Read-only cross-owner census. Exact content equivalence is not permission
 * to share writable files or to delete an installed root. Existing candidate
 * references are resolved once, not counted as additional physical copies. */
internal object R555SharedEnginePlan {
    private const val MIN=4096L
    private const val MAX_GROUPS=400000
    private val sha=Regex("[a-f0-9]{64}")
    private val nf=LinkOption.NOFOLLOW_LINKS
    internal enum class Storage { PRIVATE, TOOL_OBJECT, PINNED_ARCHIVE }
    private data class Group(val bytes:Long,var owners:Long=0,var rawOwners:Long=0,
        var raw:Int=0,var projected:Int=0,var allowlisted:Int=0,var toolRefs:Int=0,var archiveRefs:Int=0)
    internal data class Summary(val groups:Int,val crossOwnerGroups:Int,val sharedRawGroups:Int,
        val rawBytes:Long,val projectedBytes:Long,val logicalRawReductionCeiling:Long,
        val allowlistedRawCeiling:Long,val smallRawBytes:Long,
        val uniqueToolLogicalBytes:Long,val uniqueArchiveLogicalBytes:Long,val repeatedReferenceLogicalBytes:Long)
    internal class Census {
        private val groups=HashMap<String,Group>()
        private var rawBytes=0L
        private var projectedBytes=0L
        private var smallRawBytes=0L
        internal fun add(owner:OfflineModuleId,digest:String,bytes:Long,storage:Storage,allowlisted:Boolean=false){
            require(bytes>=0 && sha.matches(digest))
            if(storage==Storage.PRIVATE){
                rawBytes=Math.addExact(rawBytes,bytes)
                if(bytes<MIN){smallRawBytes=Math.addExact(smallRawBytes,bytes);return}
            }else{
                projectedBytes=Math.addExact(projectedBytes,bytes)
                if(bytes<MIN)return
            }
            val g=groups[digest]?:Group(bytes).also{
                require(groups.size<MAX_GROUPS){"R555_CENSUS_LIMIT"}
                groups[digest]=it
            }
            require(g.bytes==bytes){"R555_DIGEST_SIZE_CONFLICT"}
            val bit=1L shl owner.ordinal
            g.owners=g.owners or bit
            if(storage==Storage.PRIVATE){
                g.rawOwners=g.rawOwners or bit
                g.raw=Math.addExact(g.raw,1)
                if(allowlisted)g.allowlisted=Math.addExact(g.allowlisted,1)
            }else {
                g.projected=Math.addExact(g.projected,1)
                when(storage){
                    Storage.TOOL_OBJECT->g.toolRefs=Math.addExact(g.toolRefs,1)
                    Storage.PINNED_ARCHIVE->g.archiveRefs=Math.addExact(g.archiveRefs,1)
                    Storage.PRIVATE->error("R598_STORAGE_CLASS")
                }
            }
        }
        internal fun summary():Summary{
            var cross=0;var rawShared=0;var potential=0L;var allow=0L
            var uniqueTools=0L;var uniqueArchives=0L;var repeated=0L
            for(g in groups.values){
                if(g.toolRefs>0)uniqueTools=Math.addExact(uniqueTools,g.bytes)
                if(g.archiveRefs>0)uniqueArchives=Math.addExact(uniqueArchives,g.bytes)
                val repeat=(g.toolRefs-1).coerceAtLeast(0).toLong()+(g.archiveRefs-1).coerceAtLeast(0)
                repeated=Math.addExact(repeated,Math.multiplyExact(g.bytes,repeat))
                if(java.lang.Long.bitCount(g.owners)<2)continue
                cross++
                if(g.raw==0)continue
                rawShared++
                val copies=(g.raw-if(g.projected>0)0 else 1).coerceAtLeast(0)
                potential=Math.addExact(potential,Math.multiplyExact(g.bytes,copies.toLong()))
                // Allowlist is only an upper bound: alias, witness and
                // transaction admission are intentionally not inferred.
                val eligible=if(g.projected>0 || g.raw>g.allowlisted)g.allowlisted
                    else (g.allowlisted-1).coerceAtLeast(0)
                allow=Math.addExact(allow,Math.multiplyExact(g.bytes,eligible.toLong()))
            }
            return Summary(groups.size,cross,rawShared,rawBytes,projectedBytes,potential,allow,smallRawBytes,
                uniqueTools,uniqueArchives,repeated)
        }
    }
    /** Encoded file length, not allocated blocks. Distinct namespaces may
     * refer to the same content but are not assumed to share an inode. */
    internal class StoredObjects {
        private data class Size(val logical:Long,val encoded:Long)
        private val rows=HashMap<Pair<Storage,String>,Size>()
        internal data class Total(val objects:Int,val logical:Long,val encoded:Long)
        internal fun record(storage:Storage,digest:String,logical:Long,encoded:()->Long){
            require(storage!=Storage.PRIVATE && sha.matches(digest) && logical>0)
            val key=storage to digest
            val prior=rows[key]
            if(prior!=null){require(prior.logical==logical){"R600_STORED_SIZE_CONFLICT"};return}
            require(rows.size<MAX_GROUPS){"R600_OBJECT_LIMIT"}
            val n=encoded()
            require(n in 1..logical && (storage!=Storage.PINNED_ARCHIVE || n==logical))
            rows[key]=Size(logical,n)
        }
        internal fun total(storage:Storage):Total{
            val values=rows.filterKeys{it.first==storage}.values
            return Total(values.size,values.fold(0L){sum,v->Math.addExact(sum,v.logical)},
                values.fold(0L){sum,v->Math.addExact(sum,v.encoded)})
        }
    }
    private data class RootId(val stage:String,val owner:OfflineModuleId)
    internal fun run(context:Context,check:()->Unit={},progress:(String)->Unit={}):String{
        require(BuildConfig.DEBUG)
        val app=context.applicationContext
        return BuildModuleUsage.mutationLease().use{
            R549ScratchLifecycle.requireNoDiagnosticScratch(app)
            val ids=R540MigrationStage.existingStageIds(app)
            require(ids.isNotEmpty())
            val homes=ids.associateWith{R540MigrationStage.reopen(app,it).checkedHome(app)}
            val family=requireNotNull(homes.values.first().parentFile)
            RuntimeMutationLock.acquire(family).use{
                val prod=R540SelectionStore(family).read()
                val rehearsal=R540SelectionStore(family,rehearsal=true).read()
                val routes=homes.mapValues{R549MixedGeneration.read(it.value)}
                val journals=homes.mapValues{requireNotNull(R549UpdateTransaction.read(it.value))}
                val arch=requireNotNull(LinuxArchitecture.fromAndroidAbis(android.os.Build.SUPPORTED_ABIS.toList()))
                val owners=R548EngineSpec.all.filter{it.boundary==R548EngineSpec.Boundary.SEALED_GUEST}.map{it.id}
                val cas=R549ToolProjection.directory(app)
                val archives=File(RecoveryPathAnchor.checkedAndroidPath(app.noBackupFilesDir),R70SharedArchives.DIRECTORY)
                val pins=R70SharedArchives.pins(app)
                val objects=R553SharedVerificationSession()
                val census=Census()
                val stored=StoredObjects()
                val seals=linkedMapOf<RootId,String>()
                val claims=ArrayList<Pair<RootId,String>>()
                val rootRows=ArrayList<String>()
                var privateWheels=0L;var privateWheelBytes=0L;var projectedWheels=0L;var projectedWheelBytes=0L
                var wheelCacheCandidates=0L;var wheelCacheCandidateBytes=0L
                var rustPrivate=0L;var rustPrivateBytes=0L;var rustProjected=0L;var rustProjectedBytes=0L
                var cratePrivate=0L;var cratePrivateBytes=0L;var crateProjected=0L;var crateProjectedBytes=0L
                var windowsPrivate=0L;var windowsPrivateBytes=0L;var windowsProjected=0L;var windowsProjectedBytes=0L
                val androidToolPrivate=sortedMapOf<String,Long>()
                val androidToolProjected=sortedMapOf<String,Long>()
                var basePrivate=0L;var baseProjected=0L
                for((id,home) in homes){
                    check()
                    val journal=journals.getValue(id)
                    require(journal.completed==R548EngineSpec.installOrder){"R555_INCOMPLETE_STAGE"}
                    val route=routes.getValue(id)
                    if(route!=null){
                        require(route.donor in ids && routes.getValue(route.donor)==null &&
                            route.apk==journal.identity.apk && route.release==journal.identity.manifest &&
                            route.signature==journal.identity.signature && route.sequence==journal.identity.sequence)
                    }
                    for(owner in owners){
                        check()
                        val generation=R540PathStableGeneration.open(home,owner,arch)
                        val ref=route?.refs?.singleOrNull{it.owner==owner}
                        if(ref!=null){
                            require(ref.stage==route.donor && !Files.exists(generation.root.toPath(),nf))
                            claims.add(RootId(ref.stage,owner) to ref.seal)
                            continue
                        }
                        progress("VERIFY_"+owner.name)
                        val inventory=generation.verifiedInventory(check)
                        require(seals.put(RootId(id,owner),inventory.digest)==null)
                        val tools=R549ToolProjection.verify(generation.root,cas,inventory.entries,check,objects)
                        val pinned=R549ArchiveProjection.verify(generation.root,archives,pins,check,objects)
                        var raw=0L;var projected=0L
                        for((path,e) in inventory.entries){
                            check()
                            if(e.kind!="file" || path in setOf(".r549-tool-projection-v1.json",".r549-archive-projection-v1.tsv"))continue
                            census.add(owner,e.digest,e.size,Storage.PRIVATE,R549ToolProjection.eligible(path,e))
                            raw=Math.addExact(raw,e.size)
                            if(!R549ToolProjection.eligible(path,e) && R556UbuntuBaseContent.eligible(path,e))
                                basePrivate=Math.addExact(basePrivate,e.size)
                            if(R555RustContent.eligible(path,e)){rustPrivate++;rustPrivateBytes=Math.addExact(rustPrivateBytes,e.size)}
                            if(R555WindowsContent.eligible(path,e)){windowsPrivate++;windowsPrivateBytes=Math.addExact(windowsPrivateBytes,e.size)}
                            R555AndroidToolContent.category(path,e)?.let{category->
                                androidToolPrivate[category]=Math.addExact(androidToolPrivate[category]?:0L,e.size)
                            }
                            if(path.endsWith(".crate")){cratePrivate++;cratePrivateBytes=Math.addExact(cratePrivateBytes,e.size)}
                            if(path.endsWith(".whl")){
                                privateWheels++;privateWheelBytes=Math.addExact(privateWheelBytes,e.size)
                                if(R555PythonWheelContent.eligible(path,e)){
                                    wheelCacheCandidates++;wheelCacheCandidateBytes=Math.addExact(wheelCacheCandidateBytes,e.size)
                                }
                            }
                        }
                        for((path,e) in tools?.entries.orEmpty()){
                            check();census.add(owner,e.digest,e.size,Storage.TOOL_OBJECT)
                            stored.record(Storage.TOOL_OBJECT,e.digest,e.size){Files.size(File(cas,e.digest).toPath())}
                            projected=Math.addExact(projected,e.size)
                            if(!R549ToolProjection.eligible(path,e) && R556UbuntuBaseContent.eligible(path,e))
                                baseProjected=Math.addExact(baseProjected,e.size)
                            if(R555RustContent.eligible(path,e)){rustProjected++;rustProjectedBytes=Math.addExact(rustProjectedBytes,e.size)}
                            if(R555WindowsContent.eligible(path,e)){windowsProjected++;windowsProjectedBytes=Math.addExact(windowsProjectedBytes,e.size)}
                            R555AndroidToolContent.category(path,e)?.let{category->
                                androidToolProjected[category]=Math.addExact(androidToolProjected[category]?:0L,e.size)
                            }
                            if(path.endsWith(".crate")){crateProjected++;crateProjectedBytes=Math.addExact(crateProjectedBytes,e.size)}
                            if(path.endsWith(".whl")){projectedWheels++;projectedWheelBytes=Math.addExact(projectedWheelBytes,e.size)}
                        }
                        for(row in pinned){
                            check();census.add(owner,row.sha,row.bytes,Storage.PINNED_ARCHIVE)
                            stored.record(Storage.PINNED_ARCHIVE,row.sha,row.bytes){Files.size(File(archives,row.sha+".archive").toPath())}
                            projected=Math.addExact(projected,row.bytes)
                        }
                        rootRows.add("R555_ROOT="+id+" OWNER="+owner.name+" RAW_LOGICAL_BYTES="+raw+" PROJECTED_LOGICAL_BYTES="+projected)
                    }
                }
                for((origin,seal) in claims)require(seals[origin]==seal){"R555_DONOR_SEAL_CHANGED"}
                check()
                require(R540MigrationStage.existingStageIds(app)==ids &&
                    R540SelectionStore(family).read()==prod && R540SelectionStore(family,rehearsal=true).read()==rehearsal)
                require(homes.all{(id,home)->R549MixedGeneration.read(home)==routes[id] &&
                    R549UpdateTransaction.read(home)==journals[id]})
                R549ScratchLifecycle.requireNoDiagnosticScratch(app)
                val result=census.summary()
                val storedTools=stored.total(Storage.TOOL_OBJECT)
                val storedArchives=stored.total(Storage.PINNED_ARCHIVE)
                val total=R553StorageOptimization.appSize(app)
                buildString{
                    appendLine("R555_SHARED_ENGINE_PLAN=PASS")
                    appendLine("R555_SCOPE=VERIFIED_CANDIDATE_LOCAL_GUEST_ROOTS_AND_REFERENCED_OBJECTS")
                    appendLine("R555_STAGES="+ids.size)
                    appendLine("R555_LOCAL_ROOTS="+seals.size)
                    appendLine("R555_ROUTED_ROOTS_NOT_DOUBLE_COUNTED="+claims.size)
                    appendLine("R555_MIN_GROUP_BYTES="+MIN)
                    appendLine("R555_UNIQUE_CONTENT_GROUPS="+result.groups)
                    appendLine("R555_CROSS_ENGINE_GROUPS="+result.crossOwnerGroups)
                    appendLine("R555_CROSS_ENGINE_GROUPS_WITH_PRIVATE_COPIES="+result.sharedRawGroups)
                    appendLine("R555_ROOT_RAW_LOGICAL_BYTES="+result.rawBytes)
                    appendLine("R555_ALREADY_PROJECTED_LOGICAL_BYTES="+result.projectedBytes)
                    appendLine("R598_UNIQUE_TOOL_OBJECT_LOGICAL_BYTES="+result.uniqueToolLogicalBytes)
                    appendLine("R598_UNIQUE_ARCHIVE_LOGICAL_BYTES="+result.uniqueArchiveLogicalBytes)
                    appendLine("R598_REPEATED_REFERENCE_LOGICAL_BYTES="+result.repeatedReferenceLogicalBytes)
                    appendLine("R598_OBJECT_ACCOUNTING_MIN_BYTES="+MIN)
                    appendLine("R598_OBJECT_ACCOUNTING=LOGICAL_PER_NAMESPACE_NOT_PHYSICAL")
                    appendLine("R600_REFERENCED_TOOL_OBJECTS="+storedTools.objects)
                    appendLine("R600_REFERENCED_TOOL_LOGICAL_BYTES="+storedTools.logical)
                    appendLine("R600_REFERENCED_TOOL_ENCODED_BYTES="+storedTools.encoded)
                    appendLine("R600_REFERENCED_TOOL_ENCODING_REDUCTION_BYTES="+(storedTools.logical-storedTools.encoded))
                    appendLine("R600_REFERENCED_ARCHIVE_OBJECTS="+storedArchives.objects)
                    appendLine("R600_REFERENCED_ARCHIVE_ENCODED_BYTES="+storedArchives.encoded)
                    appendLine("R600_ENCODED_SCOPE=VERIFIED_REFERENCED_FILES_PER_NAMESPACE_NOT_ALLOCATED_BLOCKS")
                    appendLine("R600_UNREFERENCED_OBJECTS=NOT_MEASURED")
                    appendLine("R555_SMALL_RAW_BYTES_NOT_GROUPED="+result.smallRawBytes)
                    appendLine("R555_RAW_LOGICAL_REDUCTION_CEILING="+result.logicalRawReductionCeiling)
                    appendLine("R555_ALLOWLIST_RAW_LOGICAL_REDUCTION_CEILING="+result.allowlistedRawCeiling)
                    appendLine("R555_WHEEL_PRIVATE_FILES="+privateWheels)
                    appendLine("R555_WHEEL_PRIVATE_LOGICAL_BYTES="+privateWheelBytes)
                    appendLine("R555_WHEEL_PROJECTED_FILES="+projectedWheels)
                    appendLine("R555_WHEEL_PROJECTED_LOGICAL_BYTES="+projectedWheelBytes)
                    appendLine("R555_WHEEL_CACHE_PATH_CANDIDATES="+wheelCacheCandidates)
                    appendLine("R555_WHEEL_CACHE_PATH_CANDIDATE_BYTES="+wheelCacheCandidateBytes)
                    appendLine("R555_WHEEL_FORMAT_PROOF=NOT_RUN_IN_CENSUS")
                    appendLine("R555_RUST_SYSROOT_PRIVATE_FILES="+rustPrivate)
                    appendLine("R555_RUST_SYSROOT_PRIVATE_LOGICAL_BYTES="+rustPrivateBytes)
                    appendLine("R555_RUST_SYSROOT_PROJECTED_FILES="+rustProjected)
                    appendLine("R555_RUST_SYSROOT_PROJECTED_LOGICAL_BYTES="+rustProjectedBytes)
                    appendLine("R555_CRATE_PRIVATE_FILES="+cratePrivate)
                    appendLine("R555_CRATE_PRIVATE_LOGICAL_BYTES="+cratePrivateBytes)
                    appendLine("R555_CRATE_PROJECTED_FILES="+crateProjected)
                    appendLine("R555_CRATE_PROJECTED_LOGICAL_BYTES="+crateProjectedBytes)
                    appendLine("R555_PINNED_CRATE_STORE=EXISTING_SEPARATE_NAMESPACE_NOT_COUNTED")
                    appendLine("R555_WINDOWS_PRIVATE_FILES="+windowsPrivate)
                    appendLine("R555_WINDOWS_PRIVATE_LOGICAL_BYTES="+windowsPrivateBytes)
                    appendLine("R555_WINDOWS_PROJECTED_FILES="+windowsProjected)
                    appendLine("R555_WINDOWS_PROJECTED_LOGICAL_BYTES="+windowsProjectedBytes)
                    appendLine("R555_WINDOWS_PORTABLE_HOST=EXISTING_SEPARATE_NAMESPACE_NOT_COUNTED")
                    appendLine("R555_WINDOWS_PORTABLE_PINNED_HOST_BYTES="+WindowsPortableHostStore.HOST_BYTES)
                    for(category in listOf("NDK_TARGET","SDK_PAYLOAD","JDK_PAYLOAD","GRADLE_PAYLOAD","MAVEN_PAYLOAD")){
                        appendLine("R555_"+category+"_PRIVATE_LOGICAL_BYTES="+(androidToolPrivate[category]?:0L))
                        appendLine("R555_"+category+"_PROJECTED_LOGICAL_BYTES="+(androidToolProjected[category]?:0L))
                    }
                    appendLine("R556_BASE_ONLY_PRIVATE_PATH_CANDIDATE_BYTES="+basePrivate)
                    appendLine("R556_BASE_ONLY_PROJECTED_LOGICAL_BYTES="+baseProjected)
                    appendLine("R556_PRIVATE_BASE_MEMBERSHIP_PROOF=NOT_RUN_IN_CENSUS")
                    rootRows.forEach{appendLine(it)}
                    appendLine("R555_APP_TOTAL_BYTES="+(total?.total?.toString()?:"UNKNOWN"))
                    appendLine("R555_TARGET_BYTES="+R553StorageOptimization.TARGET)
                    appendLine("R600_APP_STORAGE_TARGET="+(if(total==null)"NOT_MEASURED" else if(total.total<=R553StorageOptimization.TARGET)"MET" else "NOT_MET"))
                    appendLine("R600_APP_STORAGE_OVER_TARGET_BYTES="+(total?.let{(it.total-R553StorageOptimization.TARGET).coerceAtLeast(0L).toString()}?:"UNKNOWN"))
                    appendLine("R555_QUARANTINE_AND_LEGACY_ROOTS=EXCLUDED_PROTECTED")
                    appendLine("R555_PHYSICAL_SAVINGS=NOT_MEASURED")
                    appendLine("R555_ROOT_REUSE_AUTHORIZATION=NO")
                    appendLine("R555_DELETE=NO")
                    appendLine("R555_R2_MUTATION=NO")
                    appendLine("PRODUCTION_ACTIVATION=NO")
                }
            }
        }
    }
}
