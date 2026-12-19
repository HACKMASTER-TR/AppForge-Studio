package com.appforge.studio.build

/** Aggregate only. Layer labels are hints, never a permission to share writable paths. */
internal class R608Layers {
    private data class Item(val owner:String,val bytes:Long,var layer:String,var shared:Boolean=false)
    private val items=HashMap<String,Item>()
    private var references=0L
    private var logical=0L
    fun record(owner:String,path:String,digest:String,bytes:Long){
        val layer=when{
            "ndk" in path -> "NDK"
            "jdk" in path || "/jvm/" in path -> "JDK"
            "gradle" in path -> "GRADLE_MAVEN"
            "sdk" in path -> "SDK"
            path.startsWith("usr/") || path.startsWith("lib/") || "apt-snapshot" in path -> "LINUX"
            else -> "OTHER"
        }
        val entry=items.getOrPut(digest){Item(owner,bytes,layer)}
        require(entry.bytes==bytes){"R608_LAYER_SIZE_CHANGED"}
        if(entry.owner!=owner)entry.shared=true
        if(entry.layer!=layer)entry.layer="MULTI"
        references++
        logical=Math.addExact(logical,bytes)
    }
    fun report(log:(String)->Unit){
        log("R608_LAYER_SCOPE=PROJECTED_TOOL_PATH_HINTS REFS=$references LOGICAL_BYTES=$logical UNIQUE_OBJECTS="+items.size+
            " WRITABLE_ROOT_SHARING=NO PHYSICAL_SAVINGS=NOT_MEASURED")
        for((name,rows) in items.values.groupBy{it.layer}.toSortedMap()){
            log("R608_LAYER=$name UNIQUE_BYTES="+rows.sumOf{it.bytes}+
                " MULTI_OWNER_UNIQUE_BYTES="+rows.filter{it.shared}.sumOf{it.bytes})
        }
    }
}
