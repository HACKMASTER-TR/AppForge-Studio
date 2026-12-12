package com.appforge.studio.build

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Durable diagnostic probe receipt, separate from the original matrix.
 * Exact new APK, release, observed inputs, donor stage, original report and
 * original seals are bound. No routing, installation skip or activation.
 * Caller holds the app mutation lease and verifies actual roots independently.
 */
internal object R549DonorProbeReceipt {
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val stagePattern=Regex("stage-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val hash=Regex("[0-9a-f]{64}")
    private const val MAX=2L*1024*1024
    private const val PREFIX="r549-donor-probe-"
    internal data class Binding(val stage:String,val priorReportSha:String,val header:List<String>,
        val targets:Set<OfflineModuleId>)
    private fun sha(text:String)=R525Digest.hex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)))
    internal fun binding(old:R549UpdateTransaction.Record,ledger:R549GenerationReferences.Ledger,
        priorReport:String,current:R549EngineInputPlan.Plan,resolved:List<R549ReferenceResolver.Row>):Binding{
        R549UpdateTransaction.requireCompleteIdentity(old,old.identity)
        require(old.stage==ledger.stage && ledger.apk==old.identity.apk && ledger.release==old.identity.manifest &&
            ledger.signature==old.identity.signature && ledger.sequence==old.identity.sequence)
        require(old.identity.apk!=current.apk && current.sequence>=old.identity.sequence)
        require(listOf(current.apk,current.release,current.signature).all{hash.matches(it)})
        require(current.rows.map{it.owner}==R548EngineSpec.installOrder && current.rows.all{hash.matches(it.digest)})
        val targets=R549DonorProbe.targets(resolved)
        require(targets.isNotEmpty())
        val refs=ledger.refs.filter{it.owner in targets}
        require(refs.map{it.owner}.toSet()==targets && refs.size==targets.size)
        val header=buildList{
            add("APPFORGE_R549_DONOR_PROBE_V1")
            add("DONOR_STAGE="+old.stage);add("DONOR_APK="+old.identity.apk)
            add("CURRENT_APK="+current.apk);add("CURRENT_RELEASE="+current.release)
            add("CURRENT_SIGNATURE="+current.signature);add("CURRENT_SEQUENCE="+current.sequence)
            for(row in resolved)add("R549_RESOLVED_"+row.owner.name+"="+row.status.name)
            for(ref in refs){
                require(ref.stage==old.stage && hash.matches(ref.seal))
                val row=current.rows.single{it.owner==ref.owner}
                require(row.digest==ref.observed)
                add("R549_DONOR_SEAL_"+ref.owner.name+"="+ref.seal)
                add("R549_CURRENT_INPUT_"+ref.owner.name+"="+row.digest)
            }
        }
        return Binding(old.stage,sha(priorReport),header,targets)
    }
    internal fun validate(b:Binding,report:String){
        require(report.toByteArray(Charsets.UTF_8).size.toLong() in 1..MAX)
        val lines=report.split('\n')
        require(lines.take(b.header.size)==b.header){"R549_DONOR_PROBE_HEADER_CHANGED"}
        val protectedPrefixes=listOf("DONOR_STAGE=","DONOR_APK=","CURRENT_APK=","CURRENT_RELEASE=",
            "CURRENT_SIGNATURE=","CURRENT_SEQUENCE=","R549_RESOLVED_","R549_DONOR_SEAL_","R549_CURRENT_INPUT_")
        require(lines.drop(b.header.size).none{line->protectedPrefixes.any{line.startsWith(it)}})
        val footer=listOf("R549_DONOR_PROBE=PASS","R549_DONOR_ORIGINALS_UNCHANGED=PASS","R540_BUILD_MATRIX=NOT_RUN",
            "PHYSICAL_ARTIFACT_EXECUTION=NOT_RUN","R540_ACTIVATION=NOT_AUTHORIZED","ROOT_REUSE=NOT_AUTHORIZED")
        require(lines.takeLast(footer.size+1)==footer+listOf(""))
        for(row in footer)require(lines.filter{it.startsWith(row.substringBefore('=')+"=")}==listOf(row))
        require(R549DonorProbe.passed(b.targets,report)){"R549_DONOR_PROBE_OUTCOMES_INVALID"}
    }
    private fun path(home:File,b:Binding):File{
        RecoveryPathAnchor.check(home)
        require(home.name==b.stage && stagePattern.matches(home.name) &&
            home.parentFile?.name=="r540-migration-v1" && Files.isDirectory(home.toPath(),nf))
        val key=sha((listOf(b.priorReportSha)+b.header).joinToString("\n"))
        return File(home,PREFIX+key+".txt").also{RecoveryPathAnchor.check(it)}
    }
    internal fun review(home:File,b:Binding):Set<OfflineModuleId>{
        val f=path(home,b)
        if(!Files.exists(f.toPath(),nf))return emptySet()
        require(Files.isRegularFile(f.toPath(),nf) && f.length() in 1..MAX)
        val raw=f.readBytes()
        val report=raw.toString(Charsets.UTF_8)
        require(raw.contentEquals(report.toByteArray(Charsets.UTF_8)))
        validate(b,report)
        require(f.readBytes().contentEquals(raw)){"R549_DONOR_PROBE_RECEIPT_CHANGED"}
        return b.targets
    }
    internal fun record(home:File,b:Binding,report:String){
        validate(b,report)
        val f=path(home,b)
        if(Files.exists(f.toPath(),nf)){
            require(review(home,b)==b.targets)
            return // preserve first valid evidence, not a mutable log
        }
        // Bound accumulation; no automatic removal or overwriting.
        val count=Files.newDirectoryStream(home.toPath(),PREFIX+"*.txt").use{it.count()}
        require(count<8){"R549_DONOR_PROBE_RECEIPT_BUDGET"}
        val tmp=Files.createTempFile(home.toPath(),".r549-probe-",".part").toFile()
        try{
            FileOutputStream(tmp).use{it.write(report.toByteArray(Charsets.UTF_8));it.fd.sync()}
            require(!Files.exists(f.toPath(),nf))
            Files.move(tmp.toPath(),f.toPath(),StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(home,true)
            require(review(home,b)==b.targets)
        }finally{Files.deleteIfExists(tmp.toPath())}
    }
}
