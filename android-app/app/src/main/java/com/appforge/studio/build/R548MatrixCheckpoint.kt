package com.appforge.studio.build

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.FileVisitResult
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import org.json.JSONObject

/**
 * One bounded, app-private recovery slot for the fixed diagnostic matrix.
 * Caller holds the app-wide mutation lease and has verified ALL input seals.
 * No receipt grants execution/activation authority; full input revalidation
 * and final R541 archive publication remain mandatory.
 */
internal class R548MatrixCheckpoint private constructor(
    private val root:File, private val binding:String, private val checkpoint:()->Unit
) {
    private data class Row(val file:File,val size:Long,val sha:String)
    private val staged=mutableMapOf<OfflineModuleId,MutableMap<String,Row>>()
    private val nf=LinkOption.NOFOLLOW_LINKS
    private fun group(id:OfflineModuleId)=File(root,id.name)
    private fun pending(id:OfflineModuleId)=File(root,".pending-"+id.name)
    private fun paths(id:OfflineModuleId)=requireNotNull(names[id])
    private fun checkBinding(){
        checkpoint()
        val record=File(root,"binding")
        RecoveryPathAnchor.check(record)
        require(Files.isRegularFile(record.toPath(),nf) && record.length()==64L &&
            record.readText()==binding){"R548_CHECKPOINT_BINDING_CHANGED"}
    }
    private fun proof(id:OfflineModuleId,rows:Map<String,Row>):String {
        require(rows.keys==paths(id).toSet())
        val main=rows.getValue(paths(id).first())
        val base=id.name+" PROJECT=PASS "+(if(id in simple)"" else "ORIGINAL_SEAL=PASS ")+
            "ARTIFACT="+main.file.name+" BYTES="+main.size+" SHA256="+main.sha
        val aab=rows["r539-output.aab"]
        return base+(if(aab==null)"" else " AAB_BYTES="+aab.size+" AAB_SHA256="+aab.sha)
    }
    private fun checkedRow(file:File,size:Long,sha:String):Row {
        RecoveryPathAnchor.check(file)
        require(Files.isRegularFile(file.toPath(),nf) && size in 1..MAX_FILE &&
            file.length()==size && hash.matches(sha)){"R548_CHECKPOINT_ARTIFACT_INVALID"}
        return Row(file,size,sha)
    }
    fun capture(id:OfflineModuleId,source:File,size:Long,sha:String){
        checkBinding()
        val input=checkedRow(RecoveryPathAnchor.checkedAndroidPath(source),size,sha)
        require(input.file.name in paths(id))
        val dir=pending(id)
        RecoveryPathAnchor.check(dir)
        val rows=staged.getOrPut(id){
            require(!group(id).exists()){"R548_CHECKPOINT_GROUP_ALREADY_COMMITTED"}
            removeOwned(dir)
            require(dir.mkdir())
            linkedMapOf()
        }
        require(input.file.name !in rows)
        // Bound all retained outputs, including currently staged ones.
        var retained=0L
        Files.walkFileTree(root.toPath(),object:SimpleFileVisitor<Path>(){
            override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{
                checkpoint()
                require(attrs.isRegularFile && !Files.isSymbolicLink(file))
                retained=Math.addExact(retained,attrs.size())
                return FileVisitResult.CONTINUE
            }
        })
        require(retained<=MAX_TOTAL-size && root.usableSpace>size+64L*1024*1024){"R548_CHECKPOINT_SPACE"}
        val dest=File(dir,input.file.name)
        require(!Files.exists(dest.toPath(),nf))
        FileOutputStream(dest).use{out->
            require(R541ArtifactExport.copy(input.file,out,checkpoint)==sha){"R548_CHECKPOINT_COPY_HASH"}
            out.fd.sync()
        }
        rows[dest.name]=checkedRow(dest,size,sha)
    }
    fun complete(id:OfflineModuleId,row:String){
        checkBinding()
        val rows=staged[id]?:return // Already replayed, not newly built.
        require(proof(id,rows)==row){"R548_CHECKPOINT_PROOF_MISMATCH"}
        val dir=pending(id)
        val receipt=JSONObject().put("binding",binding).put("owner",id.name).put("row",row)
        val entries=JSONObject()
        for((name,item) in rows)entries.put(name,JSONObject().put("bytes",item.size).put("sha",item.sha))
        receipt.put("entries",entries)
        write(File(dir,"receipt.json"),receipt.toString())
        RuntimeFileClone.sync(dir,true)
        require(!Files.exists(group(id).toPath(),nf))
        Files.move(dir.toPath(),group(id).toPath(),StandardCopyOption.ATOMIC_MOVE)
        RuntimeFileClone.sync(root,true)
        staged.remove(id)
    }
    fun discardPending(id:OfflineModuleId){
        staged.remove(id)
        removeOwned(pending(id))
    }
    fun restore(id:OfflineModuleId,deliver:(File,Long,String)->Unit):String?{
        checkBinding()
        discardPending(id) // No partially written output is eligible.
        val dir=group(id)
        RecoveryPathAnchor.check(dir)
        if(!Files.exists(dir.toPath(),nf))return null
        val rows:Map<String,Row>
        val row:String
        try{
            require(Files.isDirectory(dir.toPath(),nf))
            val receipt=File(dir,"receipt.json")
            RecoveryPathAnchor.check(receipt)
            require(Files.isRegularFile(receipt.toPath(),nf) && receipt.length() in 1..8192)
            val data=JSONObject(receipt.readText())
            require(data.getString("binding")==binding && data.getString("owner")==id.name)
            val entries=data.getJSONObject("entries")
            require(entries.keys().asSequence().toSet()==paths(id).toSet())
            require(dir.list()?.toSet()==paths(id).toSet()+"receipt.json")
            rows=paths(id).associateWith{name->
                val entry=entries.getJSONObject(name)
                checkedRow(File(dir,name),entry.getLong("bytes"),entry.getString("sha")).also{
                    require(it.file.inputStream().use{input->R541ArtifactExport.digest(input,it.size,checkpoint)}==it.sha){"R548_CHECKPOINT_HASH"}
                }
            }
            row=proof(id,rows)
            require(data.getString("row")==row)
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
         catch(e:Exception){
            // Recheck cancellation/network status before removing only this
            // owned invalid group. Never touch a source root or user project.
            checkpoint()
            removeOwned(dir)
            return null
        }
        // Validate the whole group BEFORE sending any file to the ZIP or
        // integration input collector. Delivery failure aborts the attempt.
        for(item in rows.values){checkpoint();deliver(item.file,item.size,item.sha)}
        return row
    }
    fun clearAfterPublication(){
        checkBinding()
        removeOwned(root)
    }
    companion object {
        private const val MAX_FILE=1024L*1024*1024
        private const val MAX_TOTAL=4L*1024*1024*1024
        private val hash=Regex("[0-9a-f]{64}")
        private val simple=setOf(OfflineModuleId.FAST_HTML,OfflineModuleId.LINUX_RUNTIME,OfflineModuleId.WINDOWS_PORTABLE)
        private val names=mapOf(
            OfflineModuleId.FAST_HTML to listOf("html-output.apk"),
            OfflineModuleId.LINUX_RUNTIME to listOf("linux-runtime.txt"),
            OfflineModuleId.WINDOWS_PORTABLE to listOf("windows-portable.exe"),
            OfflineModuleId.ANDROID_CORE to listOf("r88-output.apk","r539-output.aab"),
            OfflineModuleId.EXPO_REACT_NATIVE to listOf("r88-output.apk","r539-output.aab"),
            OfflineModuleId.PYTHON_ANDROID to listOf("r88-output.apk","r539-output.aab"),
            OfflineModuleId.NODE_WEB to listOf("r88-output.html"),
            OfflineModuleId.RUST to listOf("r88-output.wasm"),
            OfflineModuleId.RUST_ANDROID_NDK to listOf("r88-output.so"),
            OfflineModuleId.WINDOWS_NATIVE to listOf("r88-output.exe")
        )
        private fun removeOwned(dir:File){
            // Caller constructs only fixed names under the one owned slot.
            RecoveryPathAnchor.check(dir)
            if(!Files.exists(dir.toPath(),LinkOption.NOFOLLOW_LINKS))return
            Files.walkFileTree(dir.toPath(),object:SimpleFileVisitor<Path>(){
                override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{
                    Files.delete(file);return FileVisitResult.CONTINUE
                }
                override fun postVisitDirectory(path:Path,error:java.io.IOException?):FileVisitResult{
                    if(error!=null)throw error
                    Files.delete(path);return FileVisitResult.CONTINUE
                }
            })
        }
        private fun write(file:File,value:String){
            RecoveryPathAnchor.check(file)
            require(!Files.exists(file.toPath(),LinkOption.NOFOLLOW_LINKS))
            FileOutputStream(file).use{it.write(value.toByteArray(Charsets.UTF_8));it.fd.sync()}
        }
        fun open(noBackup:File,stage:String,inputs:Map<String,String>,checkpoint:()->Unit={}):R548MatrixCheckpoint{
            require(stage.matches(Regex("stage-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")))
            val binding=MessageDigest.getInstance("SHA-256").digest(
                (listOf("R548_FIXED_MATRIX_V1",stage)+R540BuildEvidenceBinding.lines(inputs)).joinToString("\n").toByteArray(Charsets.UTF_8)
            ).joinToString(""){"%02x".format(it)}
            val parent=RecoveryPathAnchor.checkedAndroidPath(noBackup)
            val root=File(parent,"r548-matrix-checkpoint-v1")
            RecoveryPathAnchor.check(root)
            val record=File(root,"binding")
            RecoveryPathAnchor.check(record)
            checkpoint()
            if(root.exists() && (!record.isFile || record.length()!=64L || record.readText()!=binding))removeOwned(root)
            if(!root.exists()){
                require(root.mkdir())
                write(record,binding)
                RuntimeFileClone.sync(root,true)
                RuntimeFileClone.sync(parent,true)
            }
            require(root.isDirectory)
            return R548MatrixCheckpoint(root,binding,checkpoint).also{it.checkBinding()}
        }
    }
}
