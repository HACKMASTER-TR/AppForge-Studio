package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Exact namespace keys, not caller-controlled paths. A new archive is
 * presented alongside historical exports without moving either namespace. */
internal object R568ArtifactHistory {
    private const val PREFIX="R567:"
    private val name=Regex("R541-(?:target-|python-|expo-)?stage-[a-f0-9-]{36}-[a-f0-9-]{36}[.]zip")
    private val full=Regex("R541-stage-[a-f0-9-]{36}-[a-f0-9-]{36}[.]zip")
    internal fun isNew(key:String)=key.startsWith(PREFIX)
    internal fun isWeb(key:String)=R571WebArchive.pattern.matches(key)
    internal fun displayName(key:String):String{
        if(isWeb(key))return key
        val filename=if(isNew(key))key.removePrefix(PREFIX) else key
        require((if(isNew(key))full else name).matches(filename))
        return filename
    }
    private fun home(noBackup:File,key:String):File{
        displayName(key)
        return if(isNew(key))requireNotNull(R567Requalification.existingNamespace(noBackup)) else noBackup
    }
    internal fun history(noBackup:File):List<String>{
        val rows=mutableListOf<Pair<String,Long>>()
        fun add(root:File,prefix:String){
            val dir=File(root,"r541-artifact-exports")
            RecoveryPathAnchor.check(dir)
            if(!Files.isDirectory(dir.toPath(),LinkOption.NOFOLLOW_LINKS))return
            for(file in R541ArtifactExport.history(root)){
                val key=prefix+file.name
                if(runCatching{displayName(key)}.isSuccess)rows.add(key to file.lastModified())
            }
        }
        add(RecoveryPathAnchor.checkedAndroidPath(noBackup),"")
        R567Requalification.existingNamespace(noBackup)?.let{add(it,PREFIX)}
        R571WebArchive.history(noBackup).forEach{rows.add(it.name to it.lastModified())}
        return rows.sortedWith(compareByDescending<Pair<String,Long>>{it.second}.thenByDescending{it.first}).map{it.first}
    }
    internal fun resolve(noBackup:File,key:String,check:()->Unit={}):File=
        if(isWeb(key))R571WebArchive.resolve(noBackup,key,check)
        else R541ArtifactExport.resolve(home(noBackup,key),displayName(key))
    internal fun apkPaths(key:String):List<String> =if(isWeb(key))emptyList() else R541ArtifactExport.apkPaths(displayName(key))
    internal fun extractApk(noBackup:File,key:String,path:String,destination:File,checkpoint:()->Unit={}):String=
        R541ArtifactExport.extractApk(home(noBackup,key),displayName(key),path,destination,checkpoint)
}
