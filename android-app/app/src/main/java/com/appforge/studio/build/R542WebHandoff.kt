package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Bytes-only handoff from a stopped Node build to an independent Android
 * workspace. No symlinks, executable toolchain reuse or writable shared roots.
 * Caller owns the private workspace and must stop the producer before capture. */
internal object R542WebHandoff {
    private const val MAX_ENTRIES=20000
    private const val MAX_BYTES=512L*1024*1024
    private val nofollow=LinkOption.NOFOLLOW_LINKS
    data class Entry(val bytes:Long,val sha256:String)
    data class Proof(val files:Map<String,Entry>,val directories:Set<String>) {
        val bytes:Long get()=files.values.sumOf{it.bytes}
        fun digest():String=R525Digest.linesSha(
            (directories.map{"D\t"+it}+files.map{(p,e)->"F\t"+p+"\t"+e.bytes+"\t"+e.sha256}).sorted().asSequence())
    }
    private fun relative(path:String):String {
        require(path.isNotEmpty() && path.length<=1024 && !path.startsWith("/") &&
            path.split('/').all{it.isNotEmpty() && it!="." && it!=".."} &&
            path.none{it=='\\' || it=='\u0000' || it=='\r' || it=='\n' || it=='\t'}){"R542_WEB_PATH"}
        return path
    }
    fun resolveOutput(source:File,output:String):File {
        val root=RecoveryPathAnchor.checkedAndroidPath(source)
        require(root.isDirectory)
        val site=RecoveryPathAnchor.checkedAndroidPath(File(root,relative(output)))
        require(site.toPath().startsWith(root.toPath()) && site.isDirectory){"R542_WEB_OUTPUT"}
        return site
    }
    fun inventory(site:File,checkpoint:()->Unit={}):Proof {
        val root=RecoveryPathAnchor.checkedAndroidPath(site)
        require(Files.isDirectory(root.toPath(),nofollow))
        val entries=linkedMapOf<String,Entry>()
        val directories=linkedSetOf<String>()
        val hasher=R525Digest.FileHasher()
        var total=0L
        Files.walk(root.toPath()).use{paths->
            paths.iterator().forEachRemaining{path->
                checkpoint()
                if(path==root.toPath())return@forEachRemaining
                require(entries.size+directories.size<MAX_ENTRIES){"R542_WEB_ENTRY_LIMIT"}
                val name=relative(root.toPath().relativize(path).toString())
                val attrs=Files.readAttributes(path,BasicFileAttributes::class.java,nofollow)
                require(!attrs.isSymbolicLink){"R542_WEB_SYMLINK"}
                if(attrs.isDirectory)directories.add(name)
                else{
                    require(attrs.isRegularFile){"R542_WEB_FILE_TYPE"}
                    total=Math.addExact(total,attrs.size())
                    require(total<=MAX_BYTES){"R542_WEB_SIZE_LIMIT"}
                    val digest=hasher.sha(path.toFile(),checkpoint)
                    val after=Files.readAttributes(path,BasicFileAttributes::class.java,nofollow)
                    require(after.isRegularFile && after.size()==attrs.size() &&
                        after.fileKey()==attrs.fileKey()){"R542_WEB_SOURCE_CHANGED"}
                    entries[name]=Entry(attrs.size(),digest)
                }
            }
        }
        require((entries["index.html"]?.bytes?:0L)>0L){"R542_WEB_INDEX_MISSING"}
        return Proof(entries.toMap(),directories.toSet())
    }
    fun verify(site:File,proof:Proof,checkpoint:()->Unit={}) {
        require(inventory(site,checkpoint)==proof){"R542_WEB_PROOF_MISMATCH"}
    }
    /** Fresh atomic destination; never replace an earlier successful handoff. */
    fun capture(source:File,destination:File,checkpoint:()->Unit={}):Proof {
        val src=RecoveryPathAnchor.checkedAndroidPath(source)
        val dest=RecoveryPathAnchor.checkedAndroidPath(destination)
        val parent=requireNotNull(dest.parentFile)
        require(parent.isDirectory && !Files.exists(dest.toPath(),nofollow))
        require(!dest.toPath().startsWith(src.toPath()) && !src.toPath().startsWith(dest.toPath())){"R542_WEB_OVERLAP"}
        val proof=inventory(src,checkpoint)
        require(parent.usableSpace>proof.bytes+64L*1024*1024){"R542_WEB_SPACE"}
        val temp=Files.createTempDirectory(parent.toPath(),".r542-web-").toFile()
        try{
            for(name in proof.directories.sortedBy{it.count{c->c=='/'}}){
                checkpoint();require(File(temp,name).mkdir())
            }
            for((name,entry) in proof.files){
                checkpoint()
                val input=RecoveryPathAnchor.checkedAndroidPath(File(src,name))
                require(Files.isRegularFile(input.toPath(),nofollow))
                val output=File(temp,name)
                val digest=MessageDigest.getInstance("SHA-256")
                var copied=0L
                Files.newInputStream(input.toPath(),nofollow).use{i->
                    output.outputStream().use{o->
                        val buffer=ByteArray(65536)
                        while(true){
                            checkpoint();val n=i.read(buffer);if(n<0)break
                            copied=Math.addExact(copied,n.toLong())
                            require(copied<=entry.bytes){"R542_WEB_SOURCE_CHANGED"}
                            digest.update(buffer,0,n);o.write(buffer,0,n)
                        }
                    }
                }
                require(copied==entry.bytes && R525Digest.hex(digest.digest())==entry.sha256){"R542_WEB_SOURCE_CHANGED"}
            }
            verify(src,proof,checkpoint)
            verify(temp,proof,checkpoint)
            checkpoint()
            require(!Files.exists(dest.toPath(),nofollow))
            Files.move(temp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE)
            return proof
        }finally{
            if(temp.exists())check(temp.deleteRecursively()){"R542_WEB_CLEANUP_FAILED"}
        }
    }
    /** Validate every packaged site file, not merely the index or ZIP CRC.
     * Empty directories need not be emitted by Android packaging. */
    fun verifyArchive(archive:File,prefix:String,proof:Proof,checkpoint:()->Unit={}) {
        require(prefix=="assets/site/" || prefix=="base/assets/site/")
        val path=RecoveryPathAnchor.checkedAndroidPath(archive)
        ZipFile(path).use{zip->
            val seen=linkedSetOf<String>()
            val all=zip.entries()
            while(all.hasMoreElements()){
                checkpoint()
                val entry=all.nextElement()
                if(!entry.name.startsWith(prefix))continue
                val raw=entry.name.removePrefix(prefix)
                if(entry.isDirectory){
                    if(raw.isNotEmpty())require(relative(raw.removeSuffix("/")) in proof.directories){"R542_WEB_ARCHIVE_DIRECTORY"}
                    continue
                }
                val name=relative(raw)
                val expected=requireNotNull(proof.files[name]){"R542_WEB_ARCHIVE_EXTRA"}
                require(seen.add(name) && entry.size==expected.bytes){"R542_WEB_ARCHIVE_ENTRY"}
                require(zip.getInputStream(entry).use{R541ArtifactExport.digest(it,expected.bytes,checkpoint)}==expected.sha256){"R542_WEB_ARCHIVE_HASH"}
            }
            require(seen==proof.files.keys){"R542_WEB_ARCHIVE_MISSING"}
        }
    }
}
