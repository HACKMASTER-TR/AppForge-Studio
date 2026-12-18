package com.appforge.studio.build

import com.appforge.studio.terminal.LinuxArchitecture
import com.appforge.studio.terminal.LinuxDistribution
import com.appforge.studio.terminal.LinuxRuntimeLayout
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import org.json.JSONObject

/**
 * R540 research admission for a path-stable, unpublished candidate owner.
 * A fresh vendor baseline must already exist at its final private path before
 * the first Termux command. The root is NEVER renamed, copied over legacy,
 * or resealed by this class. Interrupted roots remain unselected.
 * The separate receipt is not an activation credential or a legacy seal.
 */
internal class R540PathStableGeneration private constructor(
    private val stage:File,private val owner:OfflineModuleId,private val arch:LinuxArchitecture
) {
    private val family=requireNotNull(stage.parentFile)
    val root=LinuxRuntimeLayout(File(stage,"isolated-modules-v1/"+owner.name.lowercase(java.util.Locale.ROOT)+"/rootfs"),
        LinuxDistribution.UBUNTU,arch).rootfsDirectory
    private val parent=requireNotNull(root.parentFile)
    private val record=File(parent,".r540-path-stable-v1.json")
    private val store=RuntimeGenerationStore(root)
    private val nf=LinkOption.NOFOLLOW_LINKS

    private fun checkPaths(){
        require(family.name=="r540-migration-v1" && stage.name.matches(STAGE))
        require(owner in R540MigrationStage.order && owner !in setOf(OfflineModuleId.FAST_HTML,OfflineModuleId.WINDOWS_PORTABLE))
        RecoveryPathAnchor.check(stage)
        RecoveryPathAnchor.check(root)
        RecoveryPathAnchor.check(record)
        require(stage.isDirectory && Files.isDirectory(root.toPath(),nf))
        // Never overwrite any legacy transaction or seal, including a packed root.
        for(name in listOf(".module-generation.json",".v3-active-generation.json",
            ".rootfs-activation.json",".r74-archive-compaction.json",".r78d-tmp-recovery.json",
            ".r87-content-state.json")){
            val file=File(parent,name)
            RecoveryPathAnchor.check(file)
            require(!Files.exists(file.toPath(),nf)){"R540_STABLE_LEGACY_RECORD:"+name}
        }
    }
    private fun unselected(){
        val state=R540SelectionStore(family).read()
        require(state.current?.stage!=stage.name && state.previous?.stage!=stage.name){"R540_STABLE_SELECTED_ROOT"}
    }
    private fun bytes(state:String,digest:String)=JSONObject().put("schema",1)
        .put("stage",stage.name).put("owner",owner.name).put("architecture",arch.id)
        .put("root",root.absolutePath).put("state",state).put("digest",digest)
        .toString().toByteArray(Charsets.UTF_8)
    private fun read():ByteArray{
        RecoveryPathAnchor.check(record)
        require(Files.isRegularFile(record.toPath(),nf) && record.length() in 1..8192){"R540_STABLE_RECORD_INVALID"}
        return record.readBytes()
    }
    private fun write(value:ByteArray,beforeRename:()->Unit={}){
        val tmp=Files.createTempFile(parent.toPath(),".r540-stable-",".part").toFile()
        try{
            FileOutputStream(tmp).use{it.write(value);it.fd.sync()}
            beforeRename()
            RecoveryPathAnchor.check(record)
            Files.move(tmp.toPath(),record.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            RuntimeFileClone.sync(parent,true)
        }finally{Files.deleteIfExists(tmp.toPath())}
    }

    /** No rewriting: all Termux two-hop targets must already resolve locally. */
    private fun checkedInventory(canceled:()->Unit,profile:R606Profile?=null):Map<String,RuntimeGenerationStore.Entry>{
        checkPaths()
        profile?.mark("ADMISSION")
        val before=when{
            profile==null->store.acceptanceInventory(canceled)
            profile.backend==R606Backend.JVM1->store.profileInventory(canceled,profile).also{profile.mark("SCAN_JVM")}
            else->R605BRust.fullInventory(root,canceled,profile)
        }
        profile?.counts?.inventory(before)
        val central=root.toPath().resolve(".l2s")
        var hasGroup=false
        for((relative,entry) in before){
            canceled()
            if(relative.startsWith(".l2s/"))hasGroup=true
            if(entry.kind!="link")continue
            val target=Paths.get(entry.digest)
            val reserved=target.fileName?.toString()?.startsWith(".l2s.")==true ||
                target.parent?.fileName?.toString()==".l2s"
            if(reserved){
                require(target.isAbsolute && target==target.normalize() && target.parent==central){"R540_STABLE_STALE_LINK"}
                hasGroup=true
            }else if(target.isAbsolute){
                require(!target.normalize().startsWith(family.toPath())){"R540_STABLE_FOREIGN_HOST_LINK"}
            }
        }
        if(before.containsKey(".l2s"))require(before.getValue(".l2s").kind=="directory")
        if(hasGroup){
            // The first inventory already hashed the complete contents.
            // Use the existing read-only local topology validator, not the
            // rebase API. Compare member-to-backing identities against the
            // same hashed inventory under the caller's mutation lease.
            val members=TermuxLinkRebase.validatedLocalMembers(root.toPath())
            require(members.isNotEmpty()){"R540_STABLE_EMPTY_LINK_GROUP"}
            val expected=linkedMapOf<java.nio.file.Path,java.nio.file.Path>()
            for((relative,entry) in before){
                canceled()
                if(entry.kind!="link" || relative.startsWith(".l2s/"))continue
                val target=Paths.get(entry.digest)
                if(target.parent!=central)continue
                val intermediate=before[ root.toPath().relativize(target).toString() ]
                require(intermediate?.kind=="link"){"R540_STABLE_LINK_CHAIN"}
                val backing=Paths.get(requireNotNull(intermediate).digest)
                require(backing.parent==central &&
                    before[root.toPath().relativize(backing).toString()]?.kind=="file"){"R540_STABLE_LINK_CHAIN"}
                expected[root.toPath().resolve(relative)]=backing
            }
            require(members==expected){"R540_STABLE_LINK_TOPOLOGY_CHANGED"}
            canceled()
        }
        return before
    }

    internal fun requirePreparing(){
        checkPaths();unselected()
        R549UpdateTransaction.requireOwnerMutable(stage,owner)
        require(read().contentEquals(bytes("PREPARING",""))){"R540_STABLE_PREPARATION_CHANGED"}
    }

    // Preservation admission is deliberately separate from execution admission.
    // A verified but outdated owner may be retained as opaque evidence, not run
    // or trusted. Validate every identity field; JSON key order is immaterial
    // here only. requirePreparing() and verifiedInventory() stay strict.
    internal fun preservationRecordState():String{
        checkPaths();unselected()
        val raw=read()
        val obj=JSONObject(raw.toString(Charsets.UTF_8))
        require(obj.keys().asSequence().toSet()==setOf("schema","stage","owner","architecture","root","state","digest")){
            "R547_EXPO_RECORD_FIELDS_INVALID"
        }
        require(obj.getInt("schema")==1 && obj.getString("stage")==stage.name &&
            obj.getString("owner")==owner.name && obj.getString("architecture")==arch.id &&
            obj.getString("root")==root.absolutePath){"R547_EXPO_RECORD_IDENTITY_INVALID"}
        val state=obj.getString("state")
        val digest=obj.getString("digest")
        require((state=="PREPARING" && digest.isEmpty()) || (state=="VERIFIED" && SHA.matches(digest))){
            "R547_EXPO_RECORD_STATE_INVALID"
        }
        require(read().contentEquals(raw)){"R547_EXPO_RECORD_CHANGED"}
        return state
    }

    /** Read-only verification. Caller holds the app-wide mutation lease or
     * the selection store's family lease; this method never takes it again. */
    internal data class VerifiedInventory(val digest:String,val entries:Map<String,RuntimeGenerationStore.Entry>)
    fun verifiedDigest(canceled:()->Unit={}):String=verifiedInventory(canceled).digest

    internal fun verifiedInventory(canceled:()->Unit={}):VerifiedInventory=verifiedInventoryImpl(canceled,null)

    /** Explicit trial only. No new seal, no activation, no automatic fallback on mismatch. */
    internal fun verifiedInventoryTrial(canceled:()->Unit,profile:R606Profile):VerifiedInventory{
        unselected()
        return verifiedInventoryImpl(canceled,profile)
    }

    private fun verifiedInventoryImpl(canceled:()->Unit,profile:R606Profile?):VerifiedInventory{
        checkPaths()
        val raw=read()
        val digest=JSONObject(raw.toString(Charsets.UTF_8)).getString("digest")
        require(SHA.matches(digest) && raw.contentEquals(bytes("VERIFIED",digest))){"R540_STABLE_NOT_VERIFIED"}
        val inventory=checkedInventory(canceled,profile)
        profile?.mark("TOPOLOGY")
        require(store.treeDigest(inventory)==digest){"R540_STABLE_SEAL_MISMATCH"}
        profile?.mark("SEAL_SHA")
        require(read().contentEquals(raw)){"R540_STABLE_RECORD_CHANGED"}
        return VerifiedInventory(digest,inventory)
    }

    internal inner class Preparing(private val lease:RuntimeMutationLock.Lease):AutoCloseable{
        private var closed=false
        private var finished=false
        val root:File get()=this@R540PathStableGeneration.root
        /** Caller supplies real module acceptance, not merely directory existence. */
        fun complete(verify:(File)->Unit,canceled:()->Unit={},beforeRename:()->Unit={}):String{
            check(!closed&&!finished)
            requirePreparing()
            canceled();verify(root);canceled()
            requirePreparing()
            val digest=store.treeDigest(checkedInventory(canceled))
            canceled()
            write(bytes("VERIFIED",digest),beforeRename)
            require(verifiedDigest(canceled)==digest)
            finished=true
            return digest
        }
        // Keep an interrupted root and its PREPARING record for inspection.
        // Never clean or authorize it automatically.
        override fun close(){if(!closed){closed=true;lease.close()}}
    }

    companion object{
        private val STAGE=Regex("stage-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        private val SHA=Regex("[a-f0-9]{64}")
        internal fun open(stage:File,owner:OfflineModuleId,arch:LinuxArchitecture)=
            R540PathStableGeneration(stage,owner,arch)
        internal fun begin(stage:File,owner:OfflineModuleId,arch:LinuxArchitecture,
            baselineVerified:(File)->Boolean):Preparing{
            val generation=open(stage,owner,arch)
            generation.checkPaths()
            val lease=RuntimeMutationLock.acquire(generation.family)
            try{
                generation.checkPaths();generation.unselected()
                R549UpdateTransaction.requireOwnerMutable(stage,owner)
                require(!Files.exists(generation.record.toPath(),generation.nf)){"R540_STABLE_EXISTING_ATTEMPT"}
                require(baselineVerified(generation.root)){"R540_STABLE_BASELINE_INVALID"}
                generation.write(generation.bytes("PREPARING",""))
                return generation.Preparing(lease)
            }catch(e:Throwable){lease.close();throw e}
        }
    }
}
