package com.appforge.studio.build

import java.io.*
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Bounded fixed-size deduplication of independently verified catalog objects.
 * Blocks are immutable; object identity remains the SHA-256 of decoded bytes.
 * Blocks precede manifest publication. Interrupted runs may retain redundant
 * blocks; sweep considers every catalog manifest before removing unused blocks.
 * This is not a live filesystem or an archive/rollback migration. */
internal object R109Blocks {
    private const val BLOCK=256*1024
    private const val MAX_BLOCKS=8192
    private val magic="AFB10901".toByteArray(Charsets.US_ASCII)
    private val shaPattern=Regex("[a-f0-9]{64}")
    private val nofollow=LinkOption.NOFOLLOW_LINKS
    data class Item(val file:File,val size:Long,val sha:String)
    private data class Ref(val sha:String,val size:Int)
    private data class Candidate(val item:Item,val refs:List<Ref>,val manifest:File)
    private fun regular(f:File)=Files.isRegularFile(f.toPath(),nofollow)
    private fun hex(b:ByteArray)=b.joinToString(""){"%02x".format(it.toInt() and 255)}
    private fun digest(b:ByteArray)=hex(MessageDigest.getInstance("SHA-256").digest(b))
    private fun root(objects:File)=File(requireNotNull(objects.parentFile),"blocks-v1")
    private fun dir(f:File) {RecoveryPathAnchor.check(f);if(!f.exists())require(f.mkdir());require(Files.isDirectory(f.toPath(),nofollow))}
    private fun blockFile(base:File,sha:String)=File(base,sha).also{require(shaPattern.matches(sha));RecoveryPathAnchor.check(it)}
    internal fun isManifest(f:File):Boolean=regular(f) && f.length()>=20 && f.inputStream().use{it.readNBytes(magic.size).contentEquals(magic)}
    private fun refs(f:File,size:Long):List<Ref> {
        require(isManifest(f))
        return DataInputStream(BufferedInputStream(f.inputStream())).use{input->
            require(input.readNBytes(8).contentEquals(magic) && input.readLong()==size)
            val n=input.readInt()
            require(size in 1..2L*1024*1024*1024 && n in 1..MAX_BLOCKS && n.toLong()==(size+BLOCK-1)/BLOCK)
            require(f.length()==20L+36L*n)
            val result=(0 until n).map{i->
                val sha=hex(input.readNBytes(32));val len=input.readInt()
                require(shaPattern.matches(sha) && len==minOf(BLOCK.toLong(),size-i.toLong()*BLOCK).toInt())
                Ref(sha,len)
            }
            require(input.read()==-1)
            result
        }
    }
    private fun readBlock(f:File,ref:Ref):ByteArray {
        require(regular(f) && f.length() in 1..ref.size.toLong())
        val input=if(f.length()==ref.size.toLong())f.inputStream() else GZIPInputStream(f.inputStream())
        val data=input.use{val b=it.readNBytes(ref.size+1);require(b.size==ref.size && it.read()==-1);b}
        require(digest(data)==ref.sha){"R109_BLOCK_SHA"}
        return data
    }
    private fun writeBlock(f:File,data:ByteArray) {
        val buffer=ByteArrayOutputStream()
        GZIPOutputStream(buffer).use{it.write(data)}
        val encoded=buffer.toByteArray()
        val bytes=if(encoded.size<data.size)encoded else data
        FileOutputStream(f).use{it.write(bytes);it.fd.sync()}
    }
    private fun writeManifest(f:File,item:Item,refs:List<Ref>) {
        FileOutputStream(f).use{raw->
            val out=DataOutputStream(raw);out.write(magic);out.writeLong(item.size);out.writeInt(refs.size)
            for(ref in refs){out.write(ref.sha.chunked(2).map{it.toInt(16).toByte()}.toByteArray());out.writeInt(ref.size)}
            out.flush();raw.fd.sync()
        }
    }
    fun open(f:File,size:Long):InputStream {
        val list=refs(f,size);val base=root(requireNotNull(f.parentFile))
        return object:InputStream(){
            private var index=0
            private var current:ByteArrayInputStream?=null
            override fun read():Int{val one=ByteArray(1);return if(read(one,0,1)<0)-1 else one[0].toInt() and 255}
            override fun read(b:ByteArray,off:Int,len:Int):Int {
                if(len==0)return 0
                while(true){
                    val n=current?.read(b,off,len)?:-1
                    if(n>=0)return n
                    if(index>=list.size)return -1
                    val ref=list[index++];current=ByteArrayInputStream(readBlock(blockFile(base,ref.sha),ref))
                }
            }
        }
    }
    private fun cleanupStage(stage:File) {
        if(!Files.exists(stage.toPath(),nofollow))return
        RecoveryPathAnchor.check(stage);require(Files.isDirectory(stage.toPath(),nofollow))
        for(f in requireNotNull(stage.listFiles())){
            require(regular(f) && (shaPattern.matches(f.name)||f.name.matches(Regex("[a-f0-9]{64}[.]manifest"))))
            Files.delete(f.toPath())
        }
        Files.delete(stage.toPath())
    }
    /** Conservative sweep: unknown object manifests prevent any deletion. */
    fun sweep(objects:File,items:List<Item>,canceled:()->Unit={}):Long {
        val base=root(objects);if(!base.exists())return 0
        RecoveryPathAnchor.check(base);require(Files.isDirectory(base.toPath(),nofollow))
        val known=items.associateBy{it.file.name}
        val used=hashSetOf<String>()
        for(f in requireNotNull(objects.listFiles())){
            canceled()
            if(!regular(f))continue
            if(!isManifest(f))continue
            val item=known[f.name]?:return 0
            if(f.length()==item.size)continue // raw bytes can begin with magic
            refs(f,item.size).forEach{used.add(it.sha)}
        }
        var saved=0L
        for(f in requireNotNull(base.listFiles())){
            canceled()
            if(!shaPattern.matches(f.name)||!regular(f)||f.name in used)continue
            RecoveryPathAnchor.check(f);saved+=f.length();Files.delete(f.toPath())
        }
        RuntimeFileClone.sync(base,true)
        return saved
    }
    private fun batch(objects:File,items:List<Item>,canceled:()->Unit):Pair<Int,Long> {
        if(items.isEmpty())return 0 to 0L
        val base=root(objects);dir(base)
        val stage=File(base,".stage");cleanupStage(stage);dir(stage)
        try {
            val candidates=mutableListOf<Candidate>()
            for(item in items){
                canceled()
                require(item.file.parentFile==objects && item.file.name==item.sha && R91PackedObject.valid(item.file,item.size,item.sha))
                val rs=mutableListOf<Ref>()
                val md=MessageDigest.getInstance("SHA-256")
                var total=0L
                R91PackedObject.decodedInput(item.file,item.size).use{input->
                    while(true){
                        canceled();val bytes=input.readNBytes(BLOCK);if(bytes.isEmpty())break
                        total+=bytes.size;require(total<=item.size);md.update(bytes)
                        val ref=Ref(digest(bytes),bytes.size);rs.add(ref);require(rs.size<=MAX_BLOCKS)
                        val live=blockFile(base,ref.sha);val pending=blockFile(stage,ref.sha)
                        if(live.exists())readBlock(live,ref)
                        else if(pending.exists())readBlock(pending,ref)
                        else {writeBlock(pending,bytes);readBlock(pending,ref)}
                    }
                }
                require(total==item.size && hex(md.digest())==item.sha)
                val manifest=File(stage,item.sha+".manifest");writeManifest(manifest,item,rs)
                if(manifest.length()<item.file.length())candidates.add(Candidate(item,rs,manifest))
            }
            // Include the actual incremental block cost, not just manifest length.
            val wanted=candidates.flatMap{it.refs}.distinctBy{it.sha}
            val newBlocks=wanted.map{blockFile(stage,it.sha)}.filter{it.exists()}
            val before=candidates.sumOf{it.item.file.length()}
            val after=candidates.sumOf{it.manifest.length()}+newBlocks.sumOf{it.length()}
            val saving=before-after
            if(saving<maxOf(65536L,before/100))return 0 to 0L
            for(ref in wanted){
                canceled()
                val live=blockFile(base,ref.sha);val pending=blockFile(stage,ref.sha)
                if(!live.exists()){
                    readBlock(pending,ref)
                    Files.move(pending.toPath(),live.toPath(),StandardCopyOption.ATOMIC_MOVE)
                }
                readBlock(live,ref)
            }
            RuntimeFileClone.sync(base,true)
            // Verify proposed whole-file content before replacing original.
            for(c in candidates){
                canceled()
                val tmp=File(objects,"."+c.item.sha+".r109.part")
                RecoveryPathAnchor.check(tmp)
                if(tmp.exists()){require(regular(tmp));Files.delete(tmp.toPath())}
                try{
                    RuntimeFileClone.copy(c.manifest.toPath(),tmp.toPath(),false)
                    require(R91PackedObject.valid(tmp,c.item.size,c.item.sha)){"R109_MANIFEST_VERIFY"}
                    require(R91PackedObject.valid(c.item.file,c.item.size,c.item.sha))
                    Files.move(tmp.toPath(),c.item.file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
                    RuntimeFileClone.sync(objects,true)
                }finally{Files.deleteIfExists(tmp.toPath())}
            }
            return candidates.size to saving
        }finally{cleanupStage(stage)}
    }
    fun optimize(objects:File,items:List<Item>,canceled:()->Unit={}):String {
        RecoveryPathAnchor.check(objects)
        val base=root(objects);dir(base);cleanupStage(File(base,".stage"))
        val reclaimed=sweep(objects,items,canceled)
        var input=0L;var count=0;var saved=0L;var examined=0
        val eligible=items.filter{it.size in 512L*1024..128L*1024*1024 && !isManifest(it.file)}
            .sortedWith(compareByDescending<Item>{it.size}.thenBy{it.sha})
        val pending=mutableListOf<Item>();var batchBytes=0L
        fun flush(){
            val (n,s)=batch(objects,pending,canceled);count+=n;saved+=s;pending.clear();batchBytes=0L
        }
        for(item in eligible){
            canceled()
            if(input+item.size>2L*1024*1024*1024 || examined>=180)continue
            if(batchBytes+item.size>256L*1024*1024 || pending.size>=16)flush()
            pending.add(item);batchBytes+=item.size;input+=item.size;examined++
        }
        flush()
        val swept=sweep(objects,items,canceled)
        return "R109_BLOCKS=PASS BLOCK_BYTES="+BLOCK+" OBJECTS="+count+" STORED_BYTES_SAVED="+saved+" EXAMINED="+examined+" INPUT_BYTES="+input+" ORPHAN_BYTES_RECLAIMED="+(reclaimed+swept)
    }
    /** Only approved top-level private cache names; do not expose user paths. */
    fun inventory(home:File,canceled:()->Unit={}):String {
        val safe=RecoveryPathAnchor.androidPlatformPath(home)
        val paths=listOf("r87-content-v1/objects","r87-content-v1/blocks-v1","r87-content-v1/zip-sources-v1","shared-tool-archives-v1","shared-r2-broker-archives-v1","module-downloads","v9-signed-r2-canary","verified-rootfs-downloads")
        val out=StringBuilder()
        for(rel in paths){
            canceled()
            val f=File(safe,rel);RecoveryPathAnchor.check(f)
            var bytes=0L;var count=0L
            if(f.exists())Files.walkFileTree(f.toPath(),object:SimpleFileVisitor<Path>(){
                override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{
                    canceled();if(attrs.isRegularFile){bytes=Math.addExact(bytes,attrs.size());count++};return FileVisitResult.CONTINUE
                }
            })
            out.appendLine("R109_ARCHIVE_AREA="+rel+" BYTES="+bytes+" FILES="+count)
        }
        return out.toString()
    }
}
