package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.terminal.LinuxArchitecture
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Read-only accounting of the new candidate's projected tool references.
 * Logical repeated bytes are not physical savings. Caller holds both leases
 * and has already verified the full current candidate and its export. */
internal object R594StorageAcceptance {
    internal data class Ref(val sha:String,val logical:Long)
    internal data class Totals(val references:Int,val unique:Int,val logical:Long,val uniqueLogical:Long,val stored:Long){
        val repeatedLogical:Long get()=logical-uniqueLogical
    }
    internal fun totals(refs:List<Ref>,storedSize:(String,Long)->Long):Totals{
        require(refs.size<=1_000_000)
        val unique=linkedMapOf<String,Long>()
        var logical=0L
        for(r in refs){
            require(r.sha.matches(Regex("[a-f0-9]{64}")) && r.logical in 1..2L*1024*1024*1024)
            val previous=unique.putIfAbsent(r.sha,r.logical)
            require(previous==null || previous==r.logical){"R594_CONTENT_SIZE_CONFLICT"}
            logical=Math.addExact(logical,r.logical)
        }
        var uniqueLogical=0L;var stored=0L
        for((sha,size) in unique){
            uniqueLogical=Math.addExact(uniqueLogical,size)
            val bytes=storedSize(sha,size)
            require(bytes in 1..size){"R594_STORED_SIZE_INVALID"}
            stored=Math.addExact(stored,bytes)
        }
        return Totals(refs.size,unique.size,logical,uniqueLogical,stored)
    }
    internal fun requireReceipt(report:String,r:R593StorageReceipt.Record){
        val rows=report.lineSequence().toList()
        require(rows.filter{it.startsWith("R594_STORAGE_RECEIPT_SHA256=")}==
            listOf("R594_STORAGE_RECEIPT_SHA256="+R593StorageReceipt.digest(r)) &&
            rows.filter{it.startsWith("R594_STORAGE_POLICY=")}==listOf("R594_STORAGE_POLICY="+R593StorageReceipt.POLICY)){
            "R594_RUN_CURRENT_STORAGE_MATRIX_REQUIRED"
        }
    }
    internal fun census(app:Context,home:File,check:()->Unit):List<String>{
        val arch=requireNotNull(LinuxArchitecture.fromAndroidAbis(android.os.Build.SUPPORTED_ABIS.toList()))
        require(R549MixedGeneration.read(home)==null)
        val refs=mutableListOf<Ref>()
        val rows=mutableListOf<String>()
        for(spec in R548EngineSpec.all.filter{it.boundary==R548EngineSpec.Boundary.SEALED_GUEST}){
            check()
            val root=R540PathStableGeneration.open(home,spec.id,arch).root
            val entries=R549ToolProjection.read(root)?.entries?.values.orEmpty()
            require(refs.size+entries.size<=1_000_000)
            val ownerRefs=entries.map{Ref(it.digest,it.size)}
            refs.addAll(ownerRefs)
            rows.add("R594_OWNER="+spec.id.name+" PROJECTED_FILES="+ownerRefs.size+" LOGICAL_BYTES="+ownerRefs.sumOf{it.logical})
        }
        val cas=R549ToolProjection.directory(app)
        val t=totals(refs){sha,size->
            check()
            val file=File(cas,sha)
            RecoveryPathAnchor.check(file)
            require(Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS))
            // Earlier stage review verified the exact decoded content. Recheck
            // size and identity again before counting this candidate's object.
            require(R91PackedObject.valid(file,size,sha,canceled=check))
            check();file.length()
        }
        return rows+listOf("R594_PROJECTED_REFERENCES="+t.references,"R594_UNIQUE_OBJECTS="+t.unique,
            "R594_PROJECTED_LOGICAL_BYTES="+t.logical,"R594_UNIQUE_LOGICAL_BYTES="+t.uniqueLogical,
            "R594_REPEATED_LOGICAL_BYTES="+t.repeatedLogical,"R594_REFERENCED_STORED_FILE_BYTES="+t.stored,
            "R594_CAS_SCOPE=REFERENCED_TOOL_OBJECTS_ONLY","R594_PHYSICAL_SAVINGS=NOT_MEASURED")
    }
}
