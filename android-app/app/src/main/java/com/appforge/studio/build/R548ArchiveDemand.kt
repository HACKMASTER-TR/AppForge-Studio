package com.appforge.studio.build

import java.net.URL

/** Coalesce only existing admitted static archive requests, not installed trees.
 * A digest may have multiple owners. The strictest size bound wins, and known
 * lengths must agree. Conflicting names or sources fail closed.
 */
internal object R548ArchiveDemand {
    data class Request(val owner:OfflineModuleId,val name:String,val url:String,val sha:String,
        val bytes:Long?,val maxBytes:Long,val redirect:Boolean)
    data class ObjectPlan(val owner:OfflineModuleId,val owners:Set<OfflineModuleId>,val name:String,
        val url:String,val sha:String,val bytes:Long?,val maxBytes:Long,val redirect:Boolean)
    fun coalesce(requests:List<Request>):List<ObjectPlan>{
        require(requests.size<=4096)
        val byName=mutableMapOf<String,String>()
        for(r in requests){
            require(r.name.matches(Regex("[A-Za-z0-9_.-]+")) && r.sha.matches(Regex("[a-f0-9]{64}")))
            require(r.maxBytes in 1..(2L*1024*1024*1024) && (r.bytes==null || r.bytes in 1..r.maxBytes))
            val u=URL(r.url)
            require(u.protocol=="https" && u.userInfo==null && u.ref==null && ModuleArtifactBroker.allowed(u))
            val prior=byName.putIfAbsent(r.name,r.sha)
            require(prior==null || prior==r.sha){"R548_ARCHIVE_NAME_CONFLICT"}
        }
        return requests.groupBy{it.sha}.values.map{group->
            val first=group.first()
            require(group.all{it.url==first.url && it.redirect==first.redirect}){"R548_ARCHIVE_SOURCE_CONFLICT"}
            val lengths=group.mapNotNull{it.bytes}.distinct()
            require(lengths.size<=1){"R548_ARCHIVE_SIZE_CONFLICT"}
            val max=group.minOf{it.maxBytes}
            val bytes=lengths.singleOrNull()
            require(bytes==null || bytes<=max){"R548_ARCHIVE_BOUND_CONFLICT"}
            ObjectPlan(first.owner,group.map{it.owner}.toSet(),first.name,first.url,first.sha,bytes,max,first.redirect)
        }
    }
}
