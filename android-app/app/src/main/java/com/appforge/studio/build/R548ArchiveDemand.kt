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
    // Android broker rules cover only its own redirect route. Direct tool
    // archives were already admitted by the existing installer catalogue.
    // Restrict their route by owner and exact filename, without changing the
    // downloader, the global broker allowlist or any pinned source.
    private fun allowed(r:Request,u:URL):Boolean{
        if(u.protocol!="https" || u.userInfo!=null || u.ref!=null ||
            u.query!=null || u.port !in setOf(-1,443))return false
        if(r.redirect)return ModuleArtifactBroker.allowed(u)
        if(ModuleArtifactBroker.allowed(u))return true
        return when(r.owner){
            OfflineModuleId.NODE_WEB -> u.host=="registry.npmjs.org" &&
                u.path=="/npm/-/"+r.name && r.name=="npm-12.2.3.tgz"
            OfflineModuleId.RUST,OfflineModuleId.RUST_ANDROID_NDK ->
                u.host=="static.rust-lang.org" && u.path=="/dist/2026-11-27/"+r.name &&
                    r.name.matches(Regex("(rustc|cargo|rust-std)-1[.]100[.]1-[a-z0-9_-]+[.]tar[.]xz"))
            OfflineModuleId.WINDOWS_NATIVE -> u.host=="github.com" && (
                (u.path=="/Kitware/CMake/releases/download/v4.5.1/"+r.name &&
                    r.name.matches(Regex("cmake-4[.]5[.]1-linux-(aarch64|x86_64)[.]tar[.]gz"))) ||
                (u.path=="/ninja-build/ninja/releases/download/v1.13.2/"+r.name &&
                    r.name in setOf("ninja-linux-aarch64.zip","ninja-linux.zip")))
            else->false
        }
    }
    fun coalesce(requests:List<Request>):List<ObjectPlan>{
        require(requests.size<=4096)
        val byName=mutableMapOf<String,String>()
        for(r in requests){
            require(r.name.matches(Regex("[A-Za-z0-9_.-]+")) && r.sha.matches(Regex("[a-f0-9]{64}")))
            require(r.maxBytes in 1..(2L*1024*1024*1024) && (r.bytes==null || r.bytes in 1..r.maxBytes))
            val u=URL(r.url)
            require(allowed(r,u)){"R548_ARCHIVE_SOURCE_NOT_ADMITTED"}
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
