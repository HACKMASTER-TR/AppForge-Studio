package com.appforge.studio.build

/** Read-only reference graph for one fully verified R540 stage.
 * It cannot authorize physical migration or garbage collection: legacy,
 * other stages, rollback and external hardlinks are not enumerated here.
 */
internal object R548ToolReferencePlan {
    data class Group(val sha:String,val bytes:Long,val owners:Set<OfflineModuleId>,
        val references:Int,val independentInodes:Int,val categories:Set<String>,
        val knownAllocated:Long?,val unknownAllocation:Int)
    data class Plan(val groups:List<Group>,val excludedInodes:Int){
        val logicalUpperBound:Long get()=groups.fold(0L){sum,g->
            Math.addExact(sum,Math.multiplyExact(g.bytes,(g.independentInodes-1).toLong()))
        }
        fun lines():List<String> = buildList{
            add("R548_TOOL_REF_GROUPS="+groups.size+" EXCLUDED_INODES="+excludedInodes)
            add("R548_TOOL_REF_PATHS="+groups.sumOf{it.references.toLong()})
            add("R548_TOOL_REF_INODES="+groups.sumOf{it.independentInodes.toLong()})
            add("R548_TOOL_CROSS_OWNER_LOGICAL_UPPER_BOUND="+logicalUpperBound)
            add("R548_TOOL_UNKNOWN_ALLOCATION="+groups.sumOf{it.unknownAllocation.toLong()})
            // Category combinations partition groups; no double-counting
            // of an object that appears under two different tool categories.
            for((category,rows) in groups.groupBy{it.categories.sorted().joinToString("+")}.toSortedMap()){
                add("R549_REF_CATEGORY="+category+" GROUPS="+rows.size+" LOGICAL_UPPER_BOUND="+
                    rows.sumOf{Math.multiplyExact(it.bytes,(it.independentInodes-1).toLong())})
            }
            // Bounded report. No full file paths or user content.
            for(g in groups.sortedByDescending{Math.multiplyExact(it.bytes,(it.independentInodes-1).toLong())}.take(20)){
                add("R548_TOOL_REF="+g.sha+" BYTES="+g.bytes+" OWNERS="+g.owners.map{it.name}.sorted().joinToString(",")+
                    " PATHS="+g.references+" INODES="+g.independentInodes+" CATEGORIES="+g.categories.sorted().joinToString(",")+
                    " ALLOCATED="+(g.knownAllocated?.toString()?:"UNKNOWN"))
            }
            add("R548_TOOL_GC=DISABLED REFERENCES_SCOPE=ONE_STAGE")
            add("R548_TOOL_SHARED_ROOT_MUTATION=NO PHYSICAL_SAVINGS=NOT_MEASURED")
        }
    }
    fun analyze(items:List<R544StoragePlan.Item>,protectedInodes:Set<String> = emptySet(),canceled:()->Unit={}):Plan{
        require(items.size<=1000000 && items.map{it.owner to it.relative}.distinct().size==items.size)
        val protected=protectedInodes+items.filter{it.protectedEvidence}.map{it.inode}
        val byInode=items.groupBy{it.inode}
        val eligible=ArrayList<List<R544StoragePlan.Item>>()
        var excluded=0
        for((inode,aliases) in byInode){
            canceled()
            val first=aliases.first()
            require(inode.isNotBlank() && first.digest.matches(Regex("[0-9a-f]{64}")) &&
                first.logical>=0 && first.allocated>=-1)
            require(aliases.all{it.digest==first.digest && it.logical==first.logical && it.allocated==first.allocated})
            if(inode in protected || aliases.any{it.logical<1024L*1024 ||
                R259ReviewedTools.category(it.relative,it.digest,it.logical)==null}){
                excluded++;continue
            }
            eligible.add(aliases)
        }
        val groups=eligible.groupBy{it.first().digest to it.first().logical}.mapNotNull{(identity,inodes)->
            canceled()
            val refs=inodes.flatten()
            val owners=refs.map{it.owner}.toSet()
            if(inodes.size<2 || owners.size<2)return@mapNotNull null
            val firsts=inodes.map{it.first()}
            val unknown=firsts.count{it.allocated<0}
            Group(identity.first,identity.second,owners,refs.size,inodes.size,
                refs.map{requireNotNull(R259ReviewedTools.category(it.relative,it.digest,it.logical))}.toSet(),
                if(unknown>0)null else firsts.fold(0L){sum,item->Math.addExact(sum,item.allocated)},unknown)
        }.sortedBy{it.sha}
        return Plan(groups,excluded)
    }
}
