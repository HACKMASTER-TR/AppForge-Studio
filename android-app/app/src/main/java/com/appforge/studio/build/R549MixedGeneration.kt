package com.appforge.studio.build

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

/** Immutable one-hop mixed diagnostic routing. Never a production selection.
 * Only shell owners with exact current-APK probe receipts may be referenced.
 * The caller independently validates the original donor and physical seal. */
internal object R549MixedGeneration {
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val hash=Regex("[0-9a-f]{64}")
    private val stage=Regex("stage-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private const val FILE="r549-mixed-generation-v1.txt"
    internal data class Route(val candidate:String,val donor:String,val apk:String,val release:String,val signature:String,
        val sequence:Long,val refs:List<R549GenerationReferences.Ref>)
    internal fun expected(candidate:String,plan:R549EngineInputPlan.Plan,ledger:R549GenerationReferences.Ledger,
        probed:Set<OfflineModuleId>):Route{
        require(probed.isNotEmpty() && probed.all{R548EngineSpec.get(it).matrixShell})
        require(plan.apk!=ledger.apk && plan.sequence>=ledger.sequence)
        val refs=ledger.refs.filter{it.owner in probed}
        require(refs.map{it.owner}.toSet()==probed)
        require(refs.all{ref->plan.rows.single{it.owner==ref.owner}.digest==ref.observed})
        return Route(candidate,ledger.stage,plan.apk,plan.release,plan.signature,plan.sequence,refs).also{encode(it)}
    }
    private fun encode(r:Route):String{
        require(stage.matches(r.candidate) && stage.matches(r.donor) && r.candidate!=r.donor)
        require(listOf(r.apk,r.release,r.signature).all{hash.matches(it)} && r.sequence>0)
        require(r.refs.isNotEmpty() && r.refs.map{it.owner}==R548EngineSpec.installOrder.filter{owner->r.refs.any{it.owner==owner}})
        require(r.refs.all{R548EngineSpec.get(it.owner).matrixShell && it.stage==r.donor && hash.matches(it.observed) && hash.matches(it.seal)})
        return (listOf("R549_MIXED_GENERATION_V1",r.candidate,r.donor,r.apk,r.release,r.signature,r.sequence.toString())+
            r.refs.map{it.owner.name+" "+it.observed+" "+it.seal}).joinToString("\n",postfix="\n")
    }
    private fun file(home:File):File{
        RecoveryPathAnchor.check(home)
        require(home.parentFile?.name=="r540-migration-v1" && stage.matches(home.name) && Files.isDirectory(home.toPath(),nf))
        return File(home,FILE).also{RecoveryPathAnchor.check(it)}
    }
    internal fun read(home:File):Route?{
        val f=file(home)
        if(!Files.exists(f.toPath(),nf))return null
        require(Files.isRegularFile(f.toPath(),nf) && f.length() in 1..8192)
        val raw=f.readText(Charsets.UTF_8)
        val rows=raw.split('\n')
        require(rows.size in 9..15 && rows[0]=="R549_MIXED_GENERATION_V1" && rows[1]==home.name && rows.last().isEmpty())
        val r=Route(rows[1],rows[2],rows[3],rows[4],rows[5],rows[6].toLong(),
            rows.subList(7,rows.lastIndex).map{
                val p=it.split(' ');require(p.size==3)
                R549GenerationReferences.Ref(OfflineModuleId.valueOf(p[0]),rows[2],p[1],p[2])
            })
        require(raw==encode(r)){"R549_MIXED_ROUTE_INVALID"}
        return r
    }
    internal fun record(home:File,r:Route){
        require(r.candidate==home.name && read(home)==null)
        val f=file(home)
        val tmp=Files.createTempFile(home.toPath(),".r549-mixed-",".part").toFile()
        try{
            FileOutputStream(tmp).use{it.write(encode(r).toByteArray(Charsets.UTF_8));it.fd.sync()}
            require(read(home)==null)
            Files.move(tmp.toPath(),f.toPath(),StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(home,true)
            require(read(home)==r)
        }finally{Files.deleteIfExists(tmp.toPath())}
    }
    /** Protect donor roots from the existing Expo quarantine operation. Unknown
     * or malformed stage metadata blocks mutation rather than permitting it. */
    internal fun requireNotReferenced(home:File,owner:OfflineModuleId){
        file(home)
        Files.newDirectoryStream(requireNotNull(home.parentFile).toPath(),"stage-*").use{dirs->
            for(path in dirs){
                val route=read(path.toFile())
                require(route==null || route.donor!=home.name || route.refs.none{it.owner==owner}){"R549_DONOR_REFERENCED"}
            }
        }
    }
}
