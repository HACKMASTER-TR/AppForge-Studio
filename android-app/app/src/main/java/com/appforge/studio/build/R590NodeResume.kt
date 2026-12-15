package com.appforge.studio.build

import java.io.File

/** One bounded producer-only checkpoint, never automatic source execution.
 * Resume is reached only through a new explicitly approved candidate build. */
internal object R590NodeResume {
    private val hash=Regex("[a-f0-9]{64}")
    internal fun scope(stage:String,sourceIdentity:String,sourceSeal:String,apk:String,node:String,android:String):String{
        require(stage.matches(Regex("stage-[a-f0-9-]{36}")) &&
            listOf(sourceIdentity,sourceSeal,apk,node,android).all{hash.matches(it)})
        return R525Digest.linesSha(sequenceOf("r590-node-handoff-v1",stage,sourceIdentity,sourceSeal,apk,node,android))
    }
    internal fun slot(scope:String,id:String):String{
        require(hash.matches(scope) && id.matches(Regex("local-[a-f0-9]{20}")))
        return R525Digest.linesSha(sequenceOf("r590-interrupted-only",scope,id))
    }
    internal fun restore(home:File,scope:String,priorId:String,expected:String,dest:File,check:()->Unit):R542WebHandoff.Proof?{
        require(hash.matches(expected))
        val result=R544ScopedDirectoryCache.restore(home,"node-handoff",slot(scope,priorId),dest,check)
        if(result!="HIT")return null
        val proof=R542WebHandoff.inventory(dest,check)
        require(proof.digest()==expected){"R590_PRODUCER_PROOF_CHANGED"}
        return proof
    }
    internal fun publish(home:File,scratch:File,site:File,proof:R542WebHandoff.Proof,scope:String,id:String,check:()->Unit):Boolean{
        if(proof.bytes>R544ScopedDirectoryCache.MAX_BYTES)return false
        R542WebHandoff.verify(site,proof,check)
        val pending=R544ScopedDirectoryCache.capture(site,File(scratch,"r590-node-handoff.bin"),"node-handoff",slot(scope,id),check)
        R542WebHandoff.verify(site,proof,check)
        return R544ScopedDirectoryCache.publish(home,pending,check)=="STORED"
    }
}
