package com.appforge.studio.build

import java.io.File
import java.io.IOException
import java.nio.channels.Channels
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest

/**
 * Read-only diagnostic, not an ownership or cleanup plan.
 * No symlink traversal, no project-content hashing, no filesystem mutation.
 * Size totals are logical file bytes. Allocated block counts may overlap for
 * hard links or reflinks; duplicate content is never a physical savings claim.
 */
internal object R69StorageInventory {
    data class Bucket(val name:String,val bytes:Long,val files:Long)
    data class Progress(val entries:Long,val hashedBytes:Long,val hashing:Boolean)
    data class Evidence(val owner:String,val category:String,val relativePath:String,val namespace:String="UNKNOWN")
    data class Duplicate(val bytesPerFile:Long,val copies:Int,val logicalExtraBytes:Long,val owners:List<String>,
        val sha256:String="",val evidence:List<Evidence> = emptyList())
    data class Report(
        val logicalBytes:Long,val allocatedBlockSum:Long?,val files:Long,val links:Long,
        val byOwner:List<Bucket>,val byCategory:List<Bucket>,
        val duplicates:List<Duplicate>,val duplicateGroups:Int,val logicalExtraBytes:Long,
        val hashedBytes:Long,val duplicateMinimumBytes:Long,val incomplete:Boolean,val skipped:Long,
        val identityUnknown:Boolean
    )
    private data class Location(val owner:String,val category:String,val managed:Boolean)
    private data class Candidate(val path:Path,val size:Long,val modified:java.nio.file.attribute.FileTime,
        val key:String?,val owner:String,val category:String)
    private data class Count(var bytes:Long=0,var files:Long=0) {
        fun add(size:Long){bytes=Math.addExact(bytes,size);files++}
    }
    private val stageId=Regex("stage-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private fun candidateOwner(parts:List<String>):String? {
        if(parts.firstOrNull()!="no_backup" || parts.getOrNull(1)!="r540-migration-v1" ||
            parts.getOrNull(2)?.let{stageId.matches(it)}!=true || parts.getOrNull(3)!="isolated-modules-v1")return null
        val owner=parts.getOrNull(4)?.uppercase(java.util.Locale.ROOT)?:return null
        return owner.takeIf{it in OfflineModuleId.entries.map{id->id.name}}
    }
    private fun location(parts:List<String>):Location {
        val root=parts.firstOrNull().orEmpty()
        val privateArea=parts.getOrNull(1).orEmpty()
        val isolated=root=="no_backup" && privateArea=="isolated-modules-v1"
        val id=parts.getOrNull(2)?.uppercase(java.util.Locale.ROOT).orEmpty()
        val candidate=candidateOwner(parts)
        val quarantine=root=="no_backup" && privateArea=="r540-migration-v1" &&
            parts.getOrNull(2)?.let{stageId.matches(it)}==true &&
            parts.getOrNull(3)?.startsWith("r545-expo-quarantine-")==true
        val owner=when {
            quarantine -> "Aday Expo karantinası (korumalı)"
            candidate!=null -> "Aday "+parts[2]+" / "+candidate
            root=="no_backup" && privateArea=="r540-migration-v1" -> "Aday diğer korumalı veriler"
            root=="no_backup" && privateArea=="r548-matrix-checkpoint-v1" -> "Aday derleme checkpoint"
            isolated -> if(id in OfflineModuleId.entries.map { it.name }) id else "İzole diğer"
            root=="no_backup" && privateArea=="device-build" && parts.getOrNull(2)=="runtime-v3" -> "Ortak Linux"
            root=="no_backup" && privateArea=="offline-build-pack" && parts.getOrNull(2)=="windows-host-v1" -> "Windows Portable Host"
            root=="no_backup" && privateArea==R87PersistentContent.DIRECTORY && parts.getOrNull(2)==R549ToolProjection.DIRECTORY -> "Aday ortak araç deposu"
            root=="no_backup" && privateArea in setOf("module-downloads","v9-signed-r2-canary","verified-rootfs-downloads",R70SharedArchives.DIRECTORY,R72BrokerArchives.DIRECTORY,R87PersistentContent.DIRECTORY) -> "Ortak arşiv deposu"
            root=="cache" || root=="code_cache" -> "Android önbelleği"
            else -> "Diğer özel uygulama verileri"
        }
        // Candidate totals are visible, but legacy R69 duplicate evidence
        // must never turn them into cleanup/packing candidates. Use R544 for
        // verified, stage-specific duplicate and protected witness analysis.
        val managed=isolated || owner in setOf("Ortak Linux","Windows Portable Host","Ortak arşiv deposu")
        val category=when {
            !managed && candidate==null -> owner
            parts.any { it.startsWith(".v3-previous-") || it=="restore-points" } -> "Geri dönüş kopyaları"
            parts.any { it.startsWith(".v3-discard-") } -> "Karantina"
            parts.any { it.startsWith(".v3-stage-") || it=="staging" || it=="stages" } -> "Geçici kurulum alanları"
            parts.any { it==".gradle-appforge" || it==".gradle" } -> "Gradle / Maven"
            parts.any { it=="npm-cache-v1" || it==".npm" } -> "npm önbelleği"
            parts.any { it=="downloads" || it==".module-archive-cache-v5" || it=="cache" || it=="apt" } ||
                owner=="Ortak arşiv deposu" -> "Arşiv / paket önbelleği"
            owner=="Windows Portable Host" -> "Windows Host"
            parts.any { it=="rootfs" } -> "Kurulu çalışma ortamı"
            else -> "Diğer araç verileri"
        }
        return Location(owner,category,managed)
    }
    // Only known tool/cache paths are disclosed. Never export arbitrary project paths,
    // app-private absolute paths, or unrecognised names from a guest.
    internal fun evidencePath(parts:List<String>):String {
        val safe=parts.all { it.matches(Regex("[A-Za-z0-9_.+@=-]{1,180}")) && it!="." && it!=".." }
        if(!safe || parts.firstOrNull()!="no_backup" || parts.getOrNull(1)=="r540-migration-v1")return "[korumali yol]"
        val lastRoot=parts.indexOfLast { it=="rootfs" }
        if(lastRoot>=0) {
            val tail=parts.drop(lastRoot+1).joinToString("/")
            val prefixes=listOf("opt/appforge-device/cache/","opt/appforge-device/android-sdk/",
                "opt/appforge-device/jdk-17/","opt/appforge-device/gradle-",
                "opt/appforge-device/rust-","opt/appforge-device/node-",
                "opt/appforge-device/ndk-host-v7/","usr/lib/","usr/bin/",
                "var/cache/apt/archives/","root/.gradle-appforge/caches/modules-2/files-2.1/")
            // Only exact application-owned Ubuntu snapshot index/archive namespace.
            if(tail.matches(Regex("opt/appforge-device/apt-snapshot-v1/(arm64|amd64)-[0-9]{8}T[0-9]{6}Z/(lists|archives)/[A-Za-z0-9_.+@=-]{1,180}")))return parts.joinToString("/")
            if(prefixes.any { tail.startsWith(it) })return parts.joinToString("/")
        }
        val name=parts.lastOrNull().orEmpty()
        if(parts.getOrNull(1) in setOf(R70SharedArchives.DIRECTORY,R72BrokerArchives.DIRECTORY) &&
            name.matches(Regex("[a-f0-9]{64}[.]archive")))return parts.joinToString("/")
        if(parts.getOrNull(1)=="isolated-modules-v1" &&
            parts.getOrNull(parts.size-2) in setOf("downloads",".module-archive-cache-v5") &&
            (name.endsWith(".archive") || name.endsWith(".zip") || name.endsWith(".tar.gz") ||
                name.endsWith(".tar.xz") || name.endsWith(".deb")))return parts.joinToString("/")
        return "[korumali yol]"
    }
    /** Fixed namespace labels only; never disclose unknown user file names. */
    internal fun evidenceNamespace(parts:List<String>):String {
        if(parts.firstOrNull()!="no_backup")return "OTHER_PRIVATE"
        val top=parts.getOrNull(1).orEmpty()
        if(top=="r540-migration-v1")return "CANDIDATE_PROTECTED"
        if(top=="r548-matrix-checkpoint-v1")return "CHECKPOINT_PROTECTED"
        if(top==R87PersistentContent.DIRECTORY)return when(parts.getOrNull(2)){
            "objects"->"CAS_OBJECT";"blocks-v1"->"CAS_BLOCK";"zip-sources-v1"->"CAS_RETAINED_ARCHIVE"
            R549ToolProjection.DIRECTORY->"CANDIDATE_OBJECT_PROTECTED";else->"CAS_OTHER"
        }
        if(top==R70SharedArchives.DIRECTORY)return "SHARED_TOOL_ARCHIVE"
        if(top==R72BrokerArchives.DIRECTORY)return "SHARED_BROKER_ARCHIVE"
        if(top=="v9-signed-r2-canary")return "SIGNED_R2_CANARY"
        if(top=="verified-rootfs-downloads")return "VERIFIED_ROOTFS_DOWNLOAD"
        if(top=="module-downloads")return "MODULE_DOWNLOAD"
        if(parts.any{it.startsWith(".v3-previous-") || it=="restore-points"})return "ROLLBACK"
        val root=parts.indexOfLast{it=="rootfs"}
        if(root>=0){
            val relative=parts.drop(root+1).joinToString("/")
            return R79R86Integrated.category(relative)?.let{"REVIEWED_"+it}?:when {
                relative.startsWith("opt/appforge-device/")->"TOOL_ROOT_OTHER"
                relative.startsWith("root/.gradle-appforge/")->"GRADLE_OTHER"
                relative.startsWith("usr/")->"USR_OTHER"
                else->"RUNTIME_OTHER"
            }
        }
        if(parts.any{it==".module-archive-cache-v5"})return "MODULE_BROKER_CACHE"
        if(parts.any{it=="downloads"})return "MODULE_DOWNLOAD"
        return "OTHER_MANAGED"
    }
    fun scan(dataDir:File,canceled:()->Unit={},progress:(Progress)->Unit={},
        allocated:(String)->Long={RuntimeFileClone.allocatedBytes(it)},
        minDuplicateBytes:Long=1024L*1024,maxHashBytes:Long=64L*1024*1024*1024,
        maxEntries:Long=1_000_000L,maxCandidates:Int=40_000,hashDuplicates:Boolean=true):Report {
        require(minDuplicateBytes>0 && maxHashBytes>=0 && maxEntries>0 && maxCandidates>0)
        val root=RecoveryPathAnchor.androidPlatformPath(dataDir.absoluteFile)
        RecoveryPathAnchor.check(root)
        require(root.isDirectory)
        val owners=linkedMapOf<String,Count>()
        val categories=linkedMapOf<String,Count>()
        val bySize=hashMapOf<Long,MutableList<Candidate>>()
        var entries=0L;var files=0L;var links=0L;var bytes=0L;var blocks=0L
        var blockKnown=true;var incomplete=false;var skipped=0L;var candidateCount=0
        var identityUnknown=false;var hashed=0L
        val rootPath=root.toPath()
        fun visit(path:Path,attrs:BasicFileAttributes):FileVisitResult {
            canceled()
            if(entries>=maxEntries){incomplete=true;return FileVisitResult.TERMINATE}
            entries++
            if(entries%512L==0L)progress(Progress(entries,0,false))
            if(attrs.isSymbolicLink){links++;return FileVisitResult.CONTINUE}
            val n=allocated(path.toString())
            if(n<0)blockKnown=false else blocks=Math.addExact(blocks,n)
            if(!attrs.isRegularFile)return FileVisitResult.CONTINUE
            val loc=location(rootPath.relativize(path).map { it.toString() })
            val size=attrs.size()
            files++;bytes=Math.addExact(bytes,size)
            owners.getOrPut(loc.owner){Count()}.add(size)
            categories.getOrPut(loc.category){Count()}.add(size)
            if(hashDuplicates && loc.managed && size>=minDuplicateBytes) {
                if(candidateCount>=maxCandidates){incomplete=true;skipped++}
                else {
                    val key=attrs.fileKey()?.toString()
                    if(key==null)identityUnknown=true
                    bySize.getOrPut(size){mutableListOf()}.add(Candidate(path,size,attrs.lastModifiedTime(),key,loc.owner,loc.category))
                    candidateCount++
                }
            }
            return FileVisitResult.CONTINUE
        }
        Files.walkFileTree(rootPath,object:SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes)=visit(dir,attrs)
            override fun visitFile(file:Path,attrs:BasicFileAttributes)=visit(file,attrs)
            override fun visitFileFailed(file:Path,exc:IOException):FileVisitResult {
                canceled();incomplete=true;skipped++;return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir:Path,exc:IOException?):FileVisitResult {
                canceled();if(exc!=null){incomplete=true;skipped++};return FileVisitResult.CONTINUE
            }
        })
        val result=mutableListOf<Duplicate>()
        if(hashDuplicates)progress(Progress(entries,hashed,true))
        val buffer=ByteArray(128*1024)
        fun stable(c:Candidate):Boolean {
            val a=Files.readAttributes(c.path,BasicFileAttributes::class.java,LinkOption.NOFOLLOW_LINKS)
            return a.isRegularFile && a.size()==c.size && a.lastModifiedTime()==c.modified &&
                (c.key==null || a.fileKey()?.toString()==c.key)
        }
        for((size,items) in bySize.entries.sortedByDescending { it.key }) {
            canceled()
            // Known hard-link aliases are not separate copies.
            val unique=items.distinctBy { it.key ?: it.path.toString() }
            if(unique.size<2)continue
            val hashes=hashMapOf<String,MutableList<Candidate>>()
            for(c in unique) {
                canceled()
                if(c.size>maxHashBytes-hashed){incomplete=true;skipped++;continue}
                try {
                    RecoveryPathAnchor.check(c.path.toFile())
                    if(!stable(c)){incomplete=true;skipped++;continue}
                    val digest=MessageDigest.getInstance("SHA-256")
                    var read=0L
                    Files.newByteChannel(c.path,setOf<OpenOption>(StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)).use { channel ->
                        val input=Channels.newInputStream(channel)
                        while(true) {
                            canceled()
                            val n=input.read(buffer)
                            if(n<0)break
                            read+=n;hashed+=n
                            if(read>c.size)throw IOException("File changed during scan")
                            digest.update(buffer,0,n)
                            if(hashed%(64L*1024*1024)<n)progress(Progress(entries,hashed,true))
                        }
                    }
                    if(read!=c.size || !stable(c)){incomplete=true;skipped++;continue}
                    val key=digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
                    hashes.getOrPut(key){mutableListOf()}.add(c)
                } catch(e:IOException){incomplete=true;skipped++}
                  catch(e:IllegalArgumentException){incomplete=true;skipped++}
                  catch(e:SecurityException){incomplete=true;skipped++}
            }
            for((sha,group) in hashes.filterValues { it.size>1 }) {
                result.add(Duplicate(size,group.size,Math.multiplyExact(size,(group.size-1).toLong()),
                    group.map { it.owner }.distinct().sorted(),sha,
                    group.sortedBy { it.path.toString() }.take(20).map { c ->
                        Evidence(c.owner,c.category,evidencePath(rootPath.relativize(c.path).map { it.toString() }),evidenceNamespace(rootPath.relativize(c.path).map { it.toString() }))
                    }))
            }
        }
        canceled()
        fun rows(map:Map<String,Count>)=map.map { (name,c)->Bucket(name,c.bytes,c.files) }.sortedByDescending { it.bytes }
        return Report(bytes,if(blockKnown && !incomplete)blocks else null,files,links,
            rows(owners),rows(categories),result.sortedByDescending { it.logicalExtraBytes }.take(20),result.size,
            result.sumOf { it.logicalExtraBytes },hashed,minDuplicateBytes,incomplete,skipped,identityUnknown)
    }
}
