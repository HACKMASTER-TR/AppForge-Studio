package com.appforge.studio.build

import java.io.*
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.time.Instant

/** Exact-scope disposable project cache. Never a signed dependency authority.
 * One bounded archive per lane. A guest receives only a private restored copy.
 * Stage only after successful tool execution; publish after owner/source postchecks. */
internal object R544ScopedDirectoryCache {
    const val MAX_BYTES=256L*1024*1024
    private const val MAX_ENTRIES=20000
    private const val MAX_ARCHIVE=MAX_BYTES+32L*1024*1024
    private const val MAGIC="APPFORGE-R544-DIRECTORY-1"
    private val lanes=setOf("node","python-wheel","cargo","node-tree","node-handoff")
    private val hash=Regex("[a-f0-9]{64}")
    private val nf=LinkOption.NOFOLLOW_LINKS
    data class Pending(val lane:String,val scope:String,val file:File)
    private fun safe(f:File)=RecoveryPathAnchor.checkedAndroidPath(f)
    private fun slot(home:File,lane:String):File {
        require(lane in lanes)
        return safe(File(safe(home),"r544-directory-cache-v1/$lane.bin"))
    }
    private fun rel(name:String):String {
        require(name.length<=1024 && name.none{it=='\u0000'||it=='\n'||it=='\r'||it=='\t'||it=='\\'} &&
            !name.startsWith("/") && (name.isEmpty()||name.split('/').all{it.isNotEmpty()&&it!="."&&it!=".."}))
        return name
    }
    private fun transfer(input:InputStream,output:OutputStream,n:Long,check:()->Unit):String {
        val sha=MessageDigest.getInstance("SHA-256")
        val buffer=ByteArray(128*1024)
        var left=n
        while(left>0){
            check();val read=input.read(buffer,0,minOf(left,buffer.size.toLong()).toInt())
            require(read>0){"R544_CACHE_TRUNCATED"}
            output.write(buffer,0,read);sha.update(buffer,0,read);left-=read
        }
        return R525Digest.hex(sha.digest())
    }
    private fun mode(file:File)=PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath(),nf))
    internal fun capture(source:File,pending:File,lane:String,scope:String,check:()->Unit={}):Pending {
        require(lane in lanes && hash.matches(scope))
        val root=safe(source);val target=safe(pending)
        require(root.isDirectory && !target.exists() && !target.toPath().startsWith(root.toPath()))
        val before=R528SourceSeal.digest(root,check)
        val paths=ArrayList<File>()
        var total=0L
        Files.walk(root.toPath()).use{stream->stream.iterator().forEachRemaining{p->
            check();require(paths.size<MAX_ENTRIES && !Files.isSymbolicLink(p))
            val f=p.toFile()
            require(Files.isRegularFile(p,nf)||Files.isDirectory(p,nf))
            if(f.isFile){total=Math.addExact(total,f.length());require(total<=MAX_BYTES)}
            else require(mode(f).startsWith("rwx")){"R544_CACHE_DIRECTORY_MODE"}
            paths.add(f)
        }}
        require(paths.size>1 && target.parentFile!!.usableSpace>total+32L*1024*1024)
        try{
            require(target.createNewFile())
            FileOutputStream(target).use{raw->
                DataOutputStream(BufferedOutputStream(raw)).use{out->
                    out.writeUTF(MAGIC);out.writeUTF(scope);out.writeUTF(before);out.writeInt(paths.size)
                    var bytes=0L
                    for(f in paths.sortedBy{root.toPath().relativize(it.toPath()).toString()}){
                        check();safe(f)
                        val name=rel(root.toPath().relativize(f.toPath()).toString())
                        val dir=Files.isDirectory(f.toPath(),nf)
                        require(dir||Files.isRegularFile(f.toPath(),nf))
                        out.writeUTF(name);out.writeBoolean(dir);out.writeUTF(mode(f))
                        if(!dir){
                            val n=f.length()
                            bytes=Math.addExact(bytes,n);require(bytes<=MAX_BYTES)
                            out.writeUTF(Files.getLastModifiedTime(f.toPath(),nf).toInstant().toString())
                            out.writeLong(n)
                            Files.newInputStream(f.toPath(),nf).use{input->
                                out.writeUTF(transfer(input,out,n,check))
                                require(input.read()==-1)
                            }
                        }
                    }
                    out.flush();raw.fd.sync()
                }
            }
            require(target.length() in 1..MAX_ARCHIVE && R528SourceSeal.digest(root,check)==before)
            check()
            return Pending(lane,scope,target)
        }catch(e:Throwable){Files.deleteIfExists(target.toPath());throw e}
    }
    internal fun publish(home:File,pending:Pending,check:()->Unit={}):String {
        val dest=slot(home,pending.lane);val source=safe(pending.file)
        require(hash.matches(pending.scope)&&Files.isRegularFile(source.toPath(),nf)&&source.length() in 1..MAX_ARCHIVE)
        val parent=requireNotNull(dest.parentFile)
        require(parent.isDirectory||parent.mkdirs());safe(parent)
        return RuntimeMutationLock.acquire(parent).use{
            require(parent.usableSpace>source.length()+32L*1024*1024)
            val temp=Files.createTempFile(parent.toPath(),".r544-",".part").toFile()
            try{
                val length=source.length()
                val digest=Files.newInputStream(source.toPath(),nf).use{input->
                    FileOutputStream(temp).use{out->
                        val h=transfer(input,out,length,check);require(input.read()==-1);out.fd.sync();h
                    }
                }
                require(R525Digest.FileHasher().sha(temp,check)==digest)
                check();Files.move(temp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
                RuntimeFileClone.sync(parent,true)
                "STORED"
            }finally{Files.deleteIfExists(temp.toPath())}
        }
    }
    internal fun restore(home:File,lane:String,scope:String,destination:File,check:()->Unit={}):String {
        require(hash.matches(scope))
        val source=slot(home,lane);val dest=safe(destination)
        require(!Files.exists(dest.toPath(),nf)&&dest.parentFile!!.isDirectory)
        if(!Files.exists(source.toPath(),nf))return "MISS"
        val temp=Files.createTempDirectory(dest.parentFile!!.toPath(),".r544-restore-").toFile()
        try{
            require(Files.isRegularFile(source.toPath(),nf)&&source.length() in 1..MAX_ARCHIVE)
            DataInputStream(BufferedInputStream(Files.newInputStream(source.toPath(),nf))).use{input->
                require(input.readUTF()==MAGIC)
                if(input.readUTF()!=scope)return "SCOPE_MISS"
                val proof=input.readUTF();require(hash.matches(proof))
                val count=input.readInt();require(count in 2..MAX_ENTRIES)
                val seen=hashSetOf<String>();val dirs=mutableListOf<Pair<File,String>>()
                var bytes=0L
                repeat(count){
                    check()
                    val name=rel(input.readUTF());require(seen.add(name))
                    val dir=input.readBoolean();val permissions=input.readUTF()
                    val f=if(name.isEmpty())temp else safe(File(temp,name))
                    require(f.toPath().startsWith(temp.toPath()))
                    val mode=PosixFilePermissions.fromString(permissions)
                    if(dir){
                        require(permissions.startsWith("rwx"))
                        if(name.isNotEmpty())require(f.mkdir())
                        else require(it==0)
                        dirs.add(f to permissions)
                    }else{
                        require(name.isNotEmpty()&&f.parentFile!!.isDirectory)
                        val modified=FileTime.from(Instant.parse(input.readUTF()))
                        val length=input.readLong();require(length in 0..(MAX_BYTES-bytes))
                        bytes+=length;require(temp.usableSpace>length+32L*1024*1024)
                        Files.newOutputStream(f.toPath(),StandardOpenOption.CREATE_NEW).use{out->
                            val actual=transfer(input,out,length,check);require(input.readUTF()==actual)
                        }
                        Files.setPosixFilePermissions(f.toPath(),mode);Files.setLastModifiedTime(f.toPath(),modified)
                        require(Files.getLastModifiedTime(f.toPath(),nf)==modified)
                    }
                }
                require(input.read()==-1)
                for((f,m) in dirs.asReversed())Files.setPosixFilePermissions(f.toPath(),PosixFilePermissions.fromString(m))
                require(R528SourceSeal.digest(temp,check)==proof)
                check();require(!Files.exists(dest.toPath(),nf))
                Files.move(temp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE)
                return "HIT"
            }
        }catch(e:Exception){
            if(e is java.util.concurrent.CancellationException)throw e
            check();return "INVALID"
        }finally{if(temp.exists())check(temp.deleteRecursively())}
    }
}
