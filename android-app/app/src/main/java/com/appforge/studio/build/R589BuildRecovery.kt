package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import org.json.JSONArray
import org.json.JSONObject

/** Recovery of completed output bytes only, not a permission to replay source
 * execution. No project paths, commands, credentials or absolute paths saved. */
internal object R589BuildRecovery {
    private val idPattern=Regex("local-[0-9a-f]{20}")
    private val digestPattern=Regex("[a-f0-9]{64}")
    private val kinds=setOf("apk","aab","exe","native-exe")
    private val nf=LinkOption.NOFOLLOW_LINKS
    internal data class Row(val kind:String,val location:String,val name:String,val bytes:Long,val sha:String)
    private fun extension(kind:String)=if(kind=="native-exe")"exe" else kind
    private fun valid(r:Row):Boolean=r.kind in kinds && r.location in setOf("private","cache") &&
        r.name.length in 1..240 && r.name !in setOf(".","..") &&
        r.name.none{it=='/' || it=='\\' || it.isISOControl()} &&
        r.name.endsWith("."+extension(r.kind),ignoreCase=true) &&
        r.bytes in 1..2L*1024*1024*1024 && digestPattern.matches(r.sha)
    internal fun encode(rows:List<Row>):JSONArray{
        require(rows.size in 1..3 && rows.map{extension(it.kind)}.distinct().size==rows.size && rows.all(::valid))
        return JSONArray().also{a->rows.sortedBy{it.kind}.forEach{r->
            a.put(JSONObject().put("kind",r.kind).put("location",r.location).put("name",r.name).put("bytes",r.bytes).put("sha",r.sha))
        }}
    }
    internal fun decode(a:JSONArray):List<Row>{
        require(a.length() in 1..3)
        val rows=(0 until a.length()).map{i->
            val j=a.getJSONObject(i);require(j.length()==5)
            Row(j.getString("kind"),j.getString("location"),j.getString("name"),j.getLong("bytes"),j.getString("sha"))
        }
        require(encode(rows).toString()==a.toString()){"R589_RECEIPT_ENCODING"}
        return rows
    }
    private fun roots(files:File,cache:File,id:String):Map<String,File>{
        require(idPattern.matches(id))
        return mapOf("private" to File(RecoveryPathAnchor.checkedAndroidPath(files),"device-build/artifacts/"+id),
            "cache" to File(RecoveryPathAnchor.checkedAndroidPath(cache),"device-build/"+id))
    }
    internal fun capture(files:File,cache:File,id:String,outputs:Map<String,File>):List<Row>{
        val roots=roots(files,cache,id)
        val hasher=R525Digest.FileHasher()
        val rows=outputs.map{(kind,source)->
            val f=RecoveryPathAnchor.checkedAndroidPath(source)
            val loc=roots.entries.single{it.value==f.parentFile}.key
            require(Files.isRegularFile(f.toPath(),nf) && f.length()>0)
            val size=f.length()
            val sha=hasher.sha(f)
            require(f.length()==size)
            Row(kind,loc,f.name,size,sha)
        }
        encode(rows)
        return rows
    }
    internal fun resolve(files:File,cache:File,id:String,row:Row):File?{
        require(valid(row))
        val roots=roots(files,cache,id)
        val first=File(roots.getValue(row.location),row.name)
        // A successful UI history publication may have moved a fast output
        // into the persistent directory; only exact matching bytes qualify.
        val other=roots.getValue("private")
        val candidates=linkedSetOf(first)
        if(row.location=="cache"){
            RecoveryPathAnchor.check(other)
            if(Files.isDirectory(other.toPath(),nf)){
                Files.newDirectoryStream(other.toPath()).use{children->
                    var count=0
                    for(p in children){
                        require(++count<=32)
                        if(p.fileName.toString().endsWith("."+extension(row.kind),ignoreCase=true))candidates.add(p.toFile())
                    }
                }
            }
        }
        val hasher=R525Digest.FileHasher()
        return candidates.filter{file->
            RecoveryPathAnchor.check(file)
            Files.isRegularFile(file.toPath(),nf) && file.length()==row.bytes &&
                hasher.sha(file)==row.sha && file.length()==row.bytes
        }.let{matches->matches.firstOrNull{it.parentFile==other} ?: matches.singleOrNull()}
    }
}
