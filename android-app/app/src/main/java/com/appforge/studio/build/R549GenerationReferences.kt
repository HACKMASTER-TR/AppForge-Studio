package com.appforge.studio.build

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

/**
 * Immutable, local-only engine generation reference ledger. A stage is an
 * original path identity, not a relocatable directory or a selection pointer.
 * The ledger records already verified final matrix inputs. It cannot authorize
 * execution, cross-release sharing, activation or deletion.
 */
internal object R549GenerationReferences {
    private val hash=Regex("[0-9a-f]{64}")
    private val stagePattern=Regex("stage-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val nf=LinkOption.NOFOLLOW_LINKS
    private const val FILE="r549-generation-references-v1.txt"
    private val owners=R548EngineSpec.all.filter{it.boundary==R548EngineSpec.Boundary.SEALED_GUEST}.map{it.id}
    internal data class Ref(val owner:OfflineModuleId,val stage:String,val observed:String,val seal:String)
    internal data class Ledger(val stage:String,val apk:String,val release:String,val signature:String,
        val sequence:Long,val refs:List<Ref>)
    internal fun expected(journal:R549UpdateTransaction.Record,plan:R549EngineInputPlan.Plan,
        inputs:Map<String,String>):Ledger{
        R549UpdateTransaction.requireCompleteIdentity(journal,journal.identity)
        val i=journal.identity
        require(plan.apk==i.apk && plan.release==i.manifest && plan.signature==i.signature && plan.sequence==i.sequence)
        require(plan.rows.map{it.owner}==R548EngineSpec.installOrder && plan.rows.all{hash.matches(it.digest)})
        require(inputs.keys==R540BuildEvidenceBinding.keys && inputs.values.all{hash.matches(it)})
        require(inputs.getValue("STUDIO_APK")==i.apk)
        val observed=plan.rows.associate{it.owner to it.digest}
        return Ledger(journal.stage,i.apk,i.manifest,i.signature,i.sequence,owners.map{
            Ref(it,journal.stage,observed.getValue(it),inputs.getValue("ROOT_"+it.name))
        }).also{encode(it)}
    }
    private fun encode(l:Ledger):ByteArray{
        require(stagePattern.matches(l.stage) && listOf(l.apk,l.release,l.signature).all{hash.matches(it)} && l.sequence>0)
        require(l.refs.map{it.owner}==owners && l.refs.all{it.stage==l.stage && hash.matches(it.observed) && hash.matches(it.seal)})
        return (listOf("R549_GENERATION_REFERENCES_V1",l.stage,l.apk,l.release,l.signature,l.sequence.toString())+
            l.refs.map{it.owner.name+" "+it.stage+" "+it.observed+" "+it.seal})
            .joinToString("\n",postfix="\n").toByteArray(Charsets.UTF_8)
    }
    private fun file(home:File):File{
        RecoveryPathAnchor.check(home)
        require(Files.isDirectory(home.toPath(),nf) && home.parentFile?.name=="r540-migration-v1" && stagePattern.matches(home.name))
        return File(home,FILE).also{RecoveryPathAnchor.check(it)}
    }
    internal fun read(home:File):Ledger?{
        val target=file(home)
        if(!Files.exists(target.toPath(),nf))return null
        require(Files.isRegularFile(target.toPath(),nf) && target.length() in 1..8192)
        val raw=target.readBytes()
        val rows=raw.toString(Charsets.UTF_8).split('\n')
        require(rows.size==15 && rows[0]=="R549_GENERATION_REFERENCES_V1" && rows[1]==home.name && rows.last().isEmpty())
        val refs=rows.subList(6,14).map{row->
            val p=row.split(' ');require(p.size==4)
            Ref(OfflineModuleId.valueOf(p[0]),p[1],p[2],p[3])
        }
        val ledger=Ledger(rows[1],rows[2],rows[3],rows[4],rows[5].toLong(),refs)
        require(raw.contentEquals(encode(ledger))){"R549_GENERATION_REFERENCES_INVALID"}
        return ledger
    }
    internal fun verifyIfPresent(home:File,journal:R549UpdateTransaction.Record,plan:R549EngineInputPlan.Plan,
        inputs:Map<String,String>){
        val actual=read(home)?:return // pre-ledger or matrix not yet complete; no new authority
        require(actual==expected(journal,plan,inputs)){"R549_GENERATION_REFERENCES_CHANGED"}
        require(read(home)==actual){"R549_GENERATION_REFERENCES_CHANGED"}
    }
    internal fun record(home:File,journal:R549UpdateTransaction.Record,plan:R549EngineInputPlan.Plan,
        inputs:Map<String,String>){
        val next=expected(journal,plan,inputs)
        require(home.name==next.stage)
        val target=file(home)
        val existing=read(home)
        if(existing!=null){
            require(existing==next){"R549_GENERATION_REFERENCES_CHANGED"}
            return
        }
        val temp=Files.createTempFile(home.toPath(),".r549-generation-references-",".part").toFile()
        try{
            FileOutputStream(temp).use{it.write(encode(next));it.fd.sync()}
            require(read(home)==null)
            Files.move(temp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE)
            RuntimeFileClone.sync(home,true)
            require(read(home)==next)
        }finally{Files.deleteIfExists(temp.toPath())}
    }
}
