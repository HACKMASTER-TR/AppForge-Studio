package com.appforge.studio.build

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Durable, bounded metadata only. Never save commands, paths, passwords or raw compiler output.
 * A prior process's unfinished record is interrupted/unknown, never an invented failure or success. */
internal class R516BuildJournal(private val context:Context,private val id:String,private val buildNo:Long) {
    private val dir=File(context.noBackupFilesDir,"r516-build-journal")
    private val data=JSONObject().put("id",id).put("buildNo",buildNo)
        .put("epoch",epoch).put("status","running").put("stages",JSONArray())
    private var lastStage="worker-queued"
    private fun write() {
        runCatching {
            require(id.matches(Regex("local-[0-9a-f]{20}")))
            val safe=RecoveryPathAnchor.checkedAndroidPath(dir)
            require(safe.isDirectory || safe.mkdirs())
            val file=AtomicFile(File(safe,"$id.json"))
            data.put("updated",System.currentTimeMillis()).put("stage",lastStage)
            val stream=file.startWrite()
            try { stream.write(data.toString().toByteArray(Charsets.UTF_8));file.finishWrite(stream) }
            catch(t:Throwable){file.failWrite(stream);throw t}
        }
    }
    private fun label(value:String)=value.takeIf{it.matches(Regex("[A-Za-z0-9_-]{1,80}"))}?:"other-stage"
    @Synchronized fun stage(name:String) { lastStage=label(name);write() }
    @Synchronized fun stageResult(name:String,ms:Long,exit:Int,timeout:Boolean) {
        lastStage=label(name)
        val stages=data.getJSONArray("stages")
        if(stages.length()>=64)stages.remove(0)
        stages.put(JSONObject().put("stage",lastStage).put("ms",ms).put("exit",exit).put("timeout",timeout))
        write()
        R550Diagnostics.event(R550Diagnostics.Source.BUILD,
            if(exit==0 && !timeout)R550Diagnostics.Outcome.PASS else R550Diagnostics.Outcome.FAIL,
            if(timeout)R550Diagnostics.Category.TIMEOUT else if(exit!=0)R550Diagnostics.Category.GUEST_EXIT else R550Diagnostics.Category.NONE)
    }
    @Synchronized fun producerCheckpoint(scope:String,proof:String){
        require(scope.matches(Regex("[a-f0-9]{64}")) && proof.matches(Regex("[a-f0-9]{64}")))
        data.put("producerScope",scope).put("producerProof",proof)
        lastStage="node-producer-checkpoint"
        write()
    }
    @Synchronized fun finish(status:String,ms:Long,performance:List<String> = emptyList(),outputs:Map<String,File> = emptyMap()) {
        if(status=="success" && outputs.isNotEmpty()){
            // Optional for older unsupported artifact layouts; never claim
            // a recovered output without exact final bytes.
            val receipt=runCatching{R589BuildRecovery.encode(R589BuildRecovery.capture(context.filesDir,context.cacheDir,id,outputs))}.getOrNull()
            if(receipt!=null)data.put("artifactReceipt",receipt)
        }
        data.put("status",status.takeIf{it in setOf("success","failed","cancelled")}?:"unknown").put("totalMs",ms)
        data.put("performance",JSONArray(R535PerformanceReport.evidence(performance)))
        write()
        R550Diagnostics.event(R550Diagnostics.Source.BUILD,when(status){
            "success"->R550Diagnostics.Outcome.PASS
            "failed"->R550Diagnostics.Outcome.FAIL
            "cancelled"->R550Diagnostics.Outcome.CANCELED
            else->R550Diagnostics.Outcome.UNKNOWN
        })
    }
    companion object {
        private val epoch=UUID.randomUUID().toString()
        internal fun visibleStatus(status:String,sameProcess:Boolean):String =
            if(status=="running" && !sameProcess)"INTERRUPTED_UNKNOWN" else status
        internal data class Recovery(val buildNo:Long,val status:String,val lastStage:String,val rows:List<R589BuildRecovery.Row>?,
            val producerScope:String?=null,val producerProof:String?=null)
        internal fun recover(context:Context,id:String):Recovery?=runCatching{
            require(id.matches(Regex("local-[0-9a-f]{20}")))
            val dir=RecoveryPathAnchor.checkedAndroidPath(File(context.noBackupFilesDir,"r516-build-journal"))
            val f=File(dir,id+".json")
            RecoveryPathAnchor.check(f)
            // AtomicFile may have an interrupted write; only its committed
            // result is read. Bound the metadata before parsing.
            val raw=AtomicFile(f).openRead().use{input->
                val out=java.io.ByteArrayOutputStream()
                val buffer=ByteArray(4096)
                while(true){val n=input.read(buffer);if(n<0)break;require(out.size()+n<=256*1024);out.write(buffer,0,n)}
                out.toByteArray()
            }
            val j=JSONObject(raw.toString(Charsets.UTF_8))
            require(j.getString("id")==id && j.getLong("buildNo")>0)
            val status=visibleStatus(j.getString("status"),j.getString("epoch")==epoch)
            require(status in setOf("running","INTERRUPTED_UNKNOWN","success","failed","cancelled","unknown"))
            val stage=j.getString("stage");require(stage.matches(Regex("[A-Za-z0-9_-]{1,80}")))
            val rows=if(status=="success" && j.has("artifactReceipt"))R589BuildRecovery.decode(j.getJSONArray("artifactReceipt")) else null
            fun hash(key:String)=j.optString(key).takeIf{it.matches(Regex("[a-f0-9]{64}"))}
            Recovery(j.getLong("buildNo"),status,stage,rows,hash("producerScope"),hash("producerProof"))
        }.getOrNull()
        internal fun interruptedProducer(context:Context,scope:String,currentId:String):Pair<String,String>?{
            val dir=RecoveryPathAnchor.checkedAndroidPath(File(context.noBackupFilesDir,"r516-build-journal"))
            val records=dir.listFiles().orEmpty().filter{it.name.matches(Regex("local-[0-9a-f]{20}[.]json")) &&
                it.nameWithoutExtension!=currentId && java.nio.file.Files.isRegularFile(it.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)}
                .sortedByDescending{it.lastModified()}.take(32)
            for(file in records){
                val id=file.nameWithoutExtension
                val previous=recover(context,id)?:continue
                if(previous.status=="INTERRUPTED_UNKNOWN" && previous.producerScope==scope && previous.producerProof!=null)
                    return id to previous.producerProof
            }
            return null
        }
        fun latestReport(context:Context):String = runCatching {
            val dir=RecoveryPathAnchor.checkedAndroidPath(File(context.noBackupFilesDir,"r516-build-journal"))
            val records=dir.listFiles()?.filter{it.name.matches(Regex("local-[0-9a-f]{20}\\.json"))}
                ?.sortedByDescending{it.lastModified()}?.take(5).orEmpty()
            if(records.isEmpty())return "R516: Henüz kayıt yok (eski derlemeler geriye dönük kurtarılamaz)."
            buildString {
                appendLine("R516 — Kalıcı derleme aşama kaydı")
                for(f in records) {
                    RecoveryPathAnchor.check(f)
                    val j=JSONObject(AtomicFile(f).readFully().toString(Charsets.UTF_8))
                    appendLine("BUILD_NO="+j.getLong("buildNo")+" STATUS="+visibleStatus(j.getString("status"),j.getString("epoch")==epoch)+" LAST_STAGE="+j.optString("stage")+" TOTAL_MS="+j.optLong("totalMs",-1))
                    val performance=j.optJSONArray("performance")
                    if(performance!=null) R535PerformanceReport.evidence((0 until performance.length()).map{performance.optString(it)}).forEach{appendLine(it)}
                    val stages=j.getJSONArray("stages")
                    for(i in 0 until stages.length()) {
                        val item=stages.getJSONObject(i)
                        appendLine(item.getString("stage")+" MS="+item.getLong("ms")+" EXIT="+item.getInt("exit")+" TIMEOUT="+item.getBoolean("timeout"))
                    }
                }
            }
        }.getOrElse{"R516: Derleme aşama raporu okunamadı."}
    }
}
