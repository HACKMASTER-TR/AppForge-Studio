package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Conservative retention census, NOT a reachability proof or GC planner.
 * All stages (including incomplete), both selections, all archive objects,
 * unknown objects and retained legacy sources stay protected. No writes.
 * Caller holds the app mutation and stage family leases.
 */
internal object R548ArchiveRetentionReview {
    private val nf=LinkOption.NOFOLLOW_LINKS
    private val archiveName=Regex("([0-9a-f]{64})[.]archive")
    internal data class Census(val objects:Int,val logical:Long,val pinned:Int,
        val legacy:Int,val unclassified:Int,val other:Int)
    internal fun inspect(dir:File,pins:Set<String>,legacy:Set<String>,canceled:()->Unit={}):Census{
        RecoveryPathAnchor.check(dir)
        if(!Files.exists(dir.toPath(),nf))return Census(0,0,0,0,0,0)
        require(Files.isDirectory(dir.toPath(),nf))
        var count=0;var logical=0L;var pinned=0;var old=0;var unknown=0;var other=0
        Files.newDirectoryStream(dir.toPath()).use{entries->
            for(entry in entries){
                canceled()
                require(count+other<100000){"R548_ARCHIVE_REVIEW_LIMIT"}
                val sha=archiveName.matchEntire(entry.fileName.toString())?.groupValues?.get(1)
                if(sha==null || !Files.isRegularFile(entry,nf)){other++;continue}
                count++
                logical=Math.addExact(logical,Files.size(entry))
                if(sha in pins)pinned++
                if(sha in legacy)old++
                if(sha !in pins && sha !in legacy)unknown++
            }
        }
        return Census(count,logical,pinned,old,unknown,other)
    }
    fun report(home:File,pins:List<R70SharedArchives.Pin>,stages:List<String>,
        selection:R540SelectionStore.State,canceled:()->Unit={}):List<String>{
        RecoveryPathAnchor.check(home)
        require(stages.size<=10000 && stages.distinct().size==stages.size &&
            stages.all{it.matches(Regex("stage-[0-9a-f-]{36}"))})
        require(listOfNotNull(selection.current,selection.previous).all{it.stage in stages})
        val cas=File(home,R87PersistentContent.DIRECTORY)
        val legacy=R87PersistentContent.archiveSourceReferences(cas,canceled)
        val pinned=R70SharedArchives.mergePins(pins).map{it.sha}.toSet()
        val rows=listOf(
            "STATIC" to inspect(File(home,R70SharedArchives.DIRECTORY),pinned,legacy.keys,canceled),
            "BROKER" to inspect(File(home,R72BrokerArchives.DIRECTORY),R72BrokerArchives.reviewed,emptySet(),canceled),
            "RETAINED" to inspect(File(cas,"zip-sources-v1"),pinned,legacy.keys,canceled))
        return buildList{
            add("R548_RETENTION_STAGES="+stages.size+" CURRENT="+(selection.current?.stage?:"LEGACY")+
                " PREVIOUS="+(selection.previous?.stage?:"LEGACY"))
            add("R548_RETENTION_STATIC_PINS="+pinned.size+" LEGACY_ARCHIVES="+legacy.size+
                " LEGACY_PATH_REFS="+legacy.values.sumOf{it.toLong()})
            for((name,row) in rows)add("R548_RETENTION_"+name+" OBJECTS="+row.objects+
                " LOGICAL_BYTES="+row.logical+" PINNED="+row.pinned+" LEGACY="+row.legacy+
                " UNCLASSIFIED_PROTECTED="+row.unclassified+" OTHER_PROTECTED="+row.other)
            add("R548_RETENTION_HASH_VERIFICATION=NOT_RUN SCOPE=THREE_ARCHIVE_NAMESPACES")
            add("R548_RETENTION_OTHER_STAGES=PROTECTED_NOT_SCANNED")
            add("R548_RETENTION_FULL_REACHABILITY=NOT_PROVEN GC=DISABLED DELETE=NO")
        }
    }
}
