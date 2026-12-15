package com.appforge.studio.build

import java.io.File
import java.io.DataOutputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.security.DigestOutputStream
import java.security.MessageDigest

/** Physical, no-follow content proof for an owned, inactive tree.
 * Not a guest readiness seal. Length-framed records avoid ambiguous path
 * encodings. Caller excludes guest execution and concurrent mutation. */
internal object R575TreeProof {
    private val nf=LinkOption.NOFOLLOW_LINKS
    internal data class Proof(val sha:String,val entries:Int,val bytes:Long)
    internal fun scan(root:File,check:()->Unit={}):Proof=scanInternal(root,false,check)
    // Cross-parent rename can legitimately change the moved directory's own
    // mtime (e.g. F2FS updates its ".." entry). All descendant timestamps,
    // names, modes, symlink targets and file bytes remain in the digest.
    internal fun scanRelocatable(root:File,check:()->Unit={}):Proof=scanInternal(root,true,check)
    private fun scanInternal(root:File,relocatable:Boolean,check:()->Unit):Proof{
        RecoveryPathAnchor.check(root)
        require(Files.isDirectory(root.toPath(),nf))
        val digest=MessageDigest.getInstance("SHA-256")
        val fileDigest=MessageDigest.getInstance("SHA-256")
        val buffer=ByteArray(65536)
        var count=0
        var bytes=0L
        val sink=object:OutputStream(){override fun write(b:Int){};override fun write(b:ByteArray,off:Int,len:Int){}}
        val out=DataOutputStream(DigestOutputStream(sink,digest))
        fun field(value:String){
            val raw=value.toByteArray(Charsets.UTF_8)
            require(raw.size<=65536 && raw.toString(Charsets.UTF_8)==value)
            out.writeInt(raw.size);out.write(raw)
        }
        fun visit(path:Path,depth:Int){
            check()
            require(depth<=128 && ++count<=1_000_000){"R575_TREE_LIMIT"}
            val before=Files.readAttributes(path,BasicFileAttributes::class.java,nf)
            field(root.toPath().relativize(path).toString())
            if(before.isSymbolicLink){
                field("LINK");field(Files.readSymbolicLink(path).toString())
            }else{
                require(before.isDirectory || before.isRegularFile){"R575_SPECIAL_FILE_PROTECTED"}
                field(if(before.isDirectory)"DIR" else "FILE")
                field(Files.getPosixFilePermissions(path,nf).map{it.name}.sorted().joinToString(","))
                field(if(relocatable && depth==0)"ROOT_RENAME_MTIME" else before.lastModifiedTime().toString())
                if(before.isDirectory){
                    val children=Files.newDirectoryStream(path).use{stream->
                        val list=ArrayList<Path>()
                        for(child in stream){check();require(list.size<100000);list.add(child)}
                        list.sortedBy{it.fileName.toString()}
                    }
                    out.writeInt(children.size)
                    for(child in children)visit(child,depth+1)
                }else{
                    val size=before.size()
                    out.writeLong(size)
                    bytes=Math.addExact(bytes,size)
                    var total=0L
                    fileDigest.reset()
                    Files.newInputStream(path,nf).use{input->
                        while(true){
                            check();val n=input.read(buffer);if(n<0)break
                            total=Math.addExact(total,n.toLong());require(total<=size)
                            fileDigest.update(buffer,0,n)
                        }
                    }
                    require(total==size){"R575_FILE_CHANGED"}
                    out.write(fileDigest.digest())
                }
            }
            val after=Files.readAttributes(path,BasicFileAttributes::class.java,nf)
            require(before.isDirectory==after.isDirectory && before.isRegularFile==after.isRegularFile &&
                before.isSymbolicLink==after.isSymbolicLink && before.fileKey()==after.fileKey() &&
                before.size()==after.size() && before.lastModifiedTime()==after.lastModifiedTime()){"R575_TREE_CHANGED"}
        }
        field(if(relocatable)"R602_RELOCATABLE_TREE_V2" else "R575_PHYSICAL_TREE_V1")
        visit(root.toPath(),0)
        out.flush()
        return Proof(R525Digest.hex(digest.digest()),count,bytes)
    }
}
