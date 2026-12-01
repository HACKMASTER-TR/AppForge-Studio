package com.appforge.studio.build

import java.io.*
import java.nio.file.*
import java.nio.file.attribute.PosixFilePermission
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.json.JSONObject

/** Independent snapshot archives; no active CAS dependency. Original registry
 * seal authorizes the projected tree. Durable archive precedes every unlink.
 * Directories, links and small files remain in place. Resume is idempotent. */
internal object R239RollbackArchive {
    private val snapshot=Regex("[.]v3-previous-[0-9a-f-]{36}")
    private val sha=Regex("[a-f0-9]{64}")
    private val nofollow=LinkOption.NOFOLLOW_LINKS
    private const val MAX=512L*1024*1024
    private const val MANIFEST="manifest.json"
    data class Result(val files:Int,val removed:Long,val archiveBytes:Long,val saved:Long)
    private data class Proof(val selected:Map<String,RuntimeGenerationStore.Entry>,val actual:Map<String,RuntimeGenerationStore.Entry>,val full:Map<String,RuntimeGenerationStore.Entry>)
    private fun exists(f:File)=Files.exists(f.toPath(),nofollow)
    private fun path(root:File):File {
        require(snapshot.matches(root.name));RecoveryPathAnchor.check(root)
        return File(requireNotNull(root.parentFile),root.name+".r239.zip").also{RecoveryPathAnchor.check(it)}
    }
    fun packed(root:File):Boolean=snapshot.matches(root.name)&&exists(path(root))
    private fun relative(root:File,name:String):File {
        require(name.isNotEmpty()&&name.length<=4096&&!File(name).isAbsolute&&name.split('/').none{it.isEmpty()||it=="."||it==".."})
        return File(root,name).also{RecoveryPathAnchor.check(it);require(it.toPath().startsWith(root.toPath()))}
    }
    private fun mode(e:RuntimeGenerationStore.Entry)=e.permissions.split(',').filter{it.isNotEmpty()}.map{PosixFilePermission.valueOf(it)}.toSet()
    private fun digest(input:InputStream,size:Long,out:OutputStream?=null,canceled:()->Unit={}):String {
        val md=MessageDigest.getInstance("SHA-256");val buf=ByteArray(128*1024);var total=0L
        while(true){
            canceled();val n=input.read(buf);if(n<0)break
            total+=n;require(total<=size){"R239_SIZE"};md.update(buf,0,n);out?.write(buf,0,n)
        }
        require(total==size){"R239_SIZE"}
        return md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
    }
    private fun proof(root:File,archive:File,expected:String,canceled:()->Unit={}):Proof {
        RecoveryPathAnchor.check(archive)
        require(sha.matches(expected)&&Files.isRegularFile(archive.toPath(),nofollow)&&archive.length() in 1..MAX){"R239_ARCHIVE"}
        val store=RuntimeGenerationStore(root);val actual=store.acceptanceInventory(canceled)
        ZipFile(archive).use{zip->
            val manifest=requireNotNull(zip.getEntry(MANIFEST));require(manifest.size in 1..8L*1024*1024)
            val data=zip.getInputStream(manifest).use{it.readNBytes(8*1024*1024+1)}
            require(data.size.toLong()==manifest.size)
            val j=JSONObject(String(data,Charsets.UTF_8))
            require(j.getInt("schema")==1&&j.getString("seal")==expected&&j.getString("snapshot")==root.name)
            val rows=j.getJSONObject("entries");require(rows.length() in 1..8192)
            val selected=rows.keys().asSequence().associateWith{name->
                val file=relative(root,name);val row=rows.getJSONObject(name);require(file.parentFile!!.isDirectory)
                val e=RuntimeGenerationStore.Entry("file",row.getLong("size"),row.getString("sha"),row.getBoolean("executable"),row.getString("permissions"))
                require(e.size in 65536L..MAX&&sha.matches(e.digest)&&mode(e).map{it.name}.sorted().joinToString(",")==e.permissions)
                require(actual[name]==null||actual[name]==e){"R239_CHANGED_FILE"};e
            }
            require(selected.values.sumOf{it.size}<=MAX)
            val payloads=selected.values.distinctBy{it.digest}
            require(selected.values.groupBy{it.digest}.values.all{group->group.map{it.size}.distinct().size==1})
            val names=zip.entries().asSequence().map{it.name}.toList()
            require(names.size==payloads.size+1&&names.toSet()==payloads.map{it.digest}.toSet()+MANIFEST){"R239_ENTRY_SET"}
            for(e in payloads){
                canceled();val entry=requireNotNull(zip.getEntry(e.digest));require(!entry.isDirectory&&entry.size==e.size)
                require(zip.getInputStream(entry).use{digest(it,e.size,canceled=canceled)}==e.digest){"R239_PAYLOAD_SHA"}
            }
            val full=actual+selected
            require(store.treeDigest(full)==expected){"R239_SEAL"}
            return Proof(selected,actual,full)
        }
    }
    fun verifiedInventory(root:File,expected:String,canceled:()->Unit={}):Map<String,RuntimeGenerationStore.Entry> {
        val archive=path(root)
        if(exists(archive))return proof(root,archive,expected,canceled).full
        val store=RuntimeGenerationStore(root);val actual=store.acceptanceInventory(canceled)
        require(store.treeDigest(actual)==expected){"R239_SEAL"};return actual
    }
    fun pack(root:File,expected:String,canceled:()->Unit={},fault:(String)->Unit={}):Result {
        val archive=path(root);val parent=requireNotNull(root.parentFile);val store=RuntimeGenerationStore(root)
        if(!exists(archive)){
            val actual=verifiedInventory(root,expected,canceled)
            val selected=actual.filter{(name,e)->e.kind=="file"&&e.size>=65536L&&Files.isWritable(relative(root,name).parentFile!!.toPath())}
            if(selected.isEmpty()||selected.size>8192||selected.values.sumOf{it.size}>MAX)return Result(0,0,0,0)
            val before=selected.values.sumOf{it.size}
            require(parent.usableSpace>before+64L*1024*1024){"R239_SPACE"}
            val tmp=File(parent,archive.name+".part");RecoveryPathAnchor.check(tmp)
            if(exists(tmp)){require(Files.isRegularFile(tmp.toPath(),nofollow));Files.delete(tmp.toPath())}
            try{
                val rows=JSONObject()
                for((name,e) in selected)rows.put(name,JSONObject().put("size",e.size).put("sha",e.digest).put("executable",e.executable).put("permissions",e.permissions))
                val manifest=JSONObject().put("schema",1).put("seal",expected).put("snapshot",root.name).put("entries",rows).toString().toByteArray(Charsets.UTF_8)
                require(manifest.size<=8*1024*1024)
                FileOutputStream(tmp).use{raw->
                    ZipOutputStream(BufferedOutputStream(raw)).use{zip->
                        zip.setLevel(6);zip.putNextEntry(ZipEntry(MANIFEST));zip.write(manifest);zip.closeEntry()
                        for((name,e) in selected.entries.distinctBy{it.value.digest}){
                            canceled();zip.putNextEntry(ZipEntry(e.digest));val file=relative(root,name)
                            require(Files.isRegularFile(file.toPath(),nofollow)&&file.length()==e.size)
                            require(file.inputStream().use{digest(it,e.size,zip,canceled)}==e.digest){"R239_SOURCE_SHA"}
                            zip.closeEntry()
                        }
                        zip.finish();zip.flush();raw.fd.sync()
                    }
                }
                if(before-tmp.length()<maxOf(65536L,before/10))return Result(0,0,0,0)
                require(proof(root,tmp,expected,canceled).full==actual);canceled()
                require(store.acceptanceInventory(canceled)==actual){"R239_SOURCE_CHANGED"}
                Files.move(tmp.toPath(),archive.toPath(),StandardCopyOption.ATOMIC_MOVE)
                RuntimeFileClone.sync(parent,true);fault("published")
            }finally{Files.deleteIfExists(tmp.toPath())}
        }
        val p=proof(root,archive,expected,canceled)
        RuntimeFileClone.sync(archive);RuntimeFileClone.sync(parent,true)
        var removed=0L;var count=0
        for((name,e) in p.selected){
            canceled();val file=relative(root,name);if(!exists(file))continue
            require(store.inspectRelative(name)==e){"R239_SOURCE_CHANGED"}
            Files.delete(file.toPath());RuntimeFileClone.sync(file.parentFile!!,true)
            removed+=e.size;count++;fault("removed")
        }
        require(verifiedInventory(root,expected,canceled)==p.full){"R239_FINAL_SEAL"}
        return Result(count,removed,archive.length(),p.selected.values.sumOf{it.size}-archive.length())
    }
    fun hydrate(root:File,expected:String,canceled:()->Unit={},fault:(String)->Unit={}):Long {
        val archive=path(root);if(!exists(archive))return 0L
        val p=proof(root,archive,expected,canceled);val parent=requireNotNull(root.parentFile)
        val missing=p.selected.filterKeys{it !in p.actual}
        require(parent.usableSpace>missing.values.sumOf{it.size}+64L*1024*1024){"R239_SPACE"}
        val tmp=File(parent,archive.name+".hydrate.part");RecoveryPathAnchor.check(tmp)
        if(exists(tmp)){require(Files.isRegularFile(tmp.toPath(),nofollow));Files.delete(tmp.toPath())}
        var restored=0L
        ZipFile(archive).use{zip->
            for((name,e) in missing){
                canceled();val dest=relative(root,name);require(!exists(dest))
                try{
                    FileOutputStream(tmp).use{out->
                        require(zip.getInputStream(requireNotNull(zip.getEntry(e.digest))).use{digest(it,e.size,out,canceled)}==e.digest)
                        out.fd.sync()
                    }
                    Files.setPosixFilePermissions(tmp.toPath(),mode(e));RuntimeFileClone.sync(tmp)
                    Files.move(tmp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE);RuntimeFileClone.sync(dest.parentFile!!,true)
                    require(RuntimeGenerationStore(root).inspectRelative(name)==e)
                    restored+=e.size;fault("restored")
                }finally{Files.deleteIfExists(tmp.toPath())}
            }
        }
        val store=RuntimeGenerationStore(root)
        require(store.acceptanceInventory(canceled)==p.full&&store.treeDigest(p.full)==expected){"R239_RESTORE_SEAL"}
        Files.delete(archive.toPath());RuntimeFileClone.sync(parent,true);return restored
    }
    /** Caller holds module parent lease; no generation journal is pending. */
    fun hydrateRegistered(parent:File,canceled:()->Unit={}):Long {
        RecoveryPathAnchor.check(parent)
        val archives=parent.listFiles().orEmpty().filter{it.name.endsWith(".r239.zip")}
        if(archives.isEmpty())return 0L
        require(!exists(File(parent,".module-generation.json"))){"R239_PENDING_GENERATION"}
        val registry=File(parent,".v3-snapshots.json");RecoveryPathAnchor.check(registry)
        require(registry.isFile&&registry.length() in 1..1024L*1024)
        val records=JSONObject(registry.readText());var restored=0L
        for(archive in archives){
            canceled();val name=archive.name.removeSuffix(".r239.zip")
            require(snapshot.matches(name)&&records.has(name)){"R239_REGISTRY"}
            restored+=hydrate(File(parent,name),records.getString(name),canceled)
        }
        return restored
    }
}
