package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R544StoragePlanTest {
    private val sha="a".repeat(64)
    private fun item(owner:OfflineModuleId,name:String,inode:String,allocated:Long=1048576L)=
        R544StoragePlan.Item(owner,"opt/appforge-device/cache/"+name+".zip",sha,1048576L,allocated,inode)
    @Test fun sameInodeCountedOnceAndIndependentDuplicateEstimated(){
        val a=item(OfflineModuleId.ANDROID_CORE,"a","1")
        val b=item(OfflineModuleId.NODE_WEB,"b","1")
        val c=item(OfflineModuleId.EXPO_REACT_NATIVE,"c","2")
        val r=R544StoragePlan.summarize(listOf(a,b,c))
        assertEquals(3*1048576L,r.logical)
        assertEquals(2*1048576L,r.uniqueAllocated)
        assertEquals(1048576L,r.duplicateLogicalUpperBound)
        assertEquals(1,r.candidateGroups)
    }
    @Test fun unavailableAllocationNotRepresentedAsKnownZero(){
        val r=R544StoragePlan.summarize(listOf(item(OfflineModuleId.NODE_WEB,"a","1",-1)))
        assertEquals(1,r.unknownAllocated)
        assertEquals(0L,r.uniqueAllocated)
    }
    @Test(expected=IllegalArgumentException::class) fun inconsistentInodeRejected(){
        R544StoragePlan.summarize(listOf(item(OfflineModuleId.NODE_WEB,"a","1"),item(OfflineModuleId.ANDROID_CORE,"b","1",1)))
    }
    @Test fun mixedPolicyAliasesNeverCountedRegardlessOfInventoryOrder(){
        val reviewed=item(OfflineModuleId.ANDROID_CORE,"a","1")
        val unreviewed=item(OfflineModuleId.NODE_WEB,"b","1").copy(relative="home/user/project.zip")
        val independent=item(OfflineModuleId.EXPO_REACT_NATIVE,"c","2")
        val forward=R544StoragePlan.summarize(listOf(reviewed,unreviewed,independent))
        val reverse=R544StoragePlan.summarize(listOf(independent,unreviewed,reviewed))
        assertEquals(forward,reverse)
        assertEquals(2*1048576L,forward.uniqueAllocated)
        assertEquals(0L,forward.duplicateLogicalUpperBound)
        assertEquals(0,forward.candidateGroups)
    }
    @Test fun protectedInodeExcludedAcrossOwnerRoots(){
        val evidence=item(OfflineModuleId.ANDROID_CORE,"evidence","1").copy(protectedEvidence=true)
        val alias=item(OfflineModuleId.NODE_WEB,"alias","1")
        val independent=item(OfflineModuleId.EXPO_REACT_NATIVE,"independent","2")
        val all=R544StoragePlan.summarize(listOf(alias,independent,evidence))
        assertEquals(1048576L,all.logical)
        assertEquals(1048576L,all.uniqueAllocated)
        assertEquals(0L,all.duplicateLogicalUpperBound)
        assertEquals(0L,R544StoragePlan.summarize(listOf(alias),setOf("1")).logical)
    }
    @Test fun referencePlanCountsCrossOwnerObjectsAndProtectsAllAliases(){
        val a=item(OfflineModuleId.ANDROID_CORE,"a","1")
        val b=item(OfflineModuleId.PYTHON_ANDROID,"b","2")
        val alias=item(OfflineModuleId.EXPO_REACT_NATIVE,"alias","1")
        val plan=R548ToolReferencePlan.analyze(listOf(a,b,alias))
        assertEquals(1,plan.groups.size)
        assertEquals(3,plan.groups.single().references)
        assertEquals(2,plan.groups.single().independentInodes)
        assertEquals(3,plan.groups.single().owners.size)
        assertEquals(1048576L,plan.logicalUpperBound)
        val protected=R548ToolReferencePlan.analyze(listOf(a,b,alias.copy(protectedEvidence=true)))
        assertTrue(protected.groups.isEmpty())
        val foreign=R548ToolReferencePlan.analyze(listOf(a,b,alias.copy(relative="home/user/file")))
        assertTrue(foreign.groups.isEmpty())
        assertTrue(plan.lines().contains("R548_TOOL_GC=DISABLED REFERENCES_SCOPE=ONE_STAGE"))
    }
    @Test fun referencePlanSeparatesUnknownAllocationAndSingleOwnerGroups(){
        val a=item(OfflineModuleId.ANDROID_CORE,"a","1",-1)
        val b=item(OfflineModuleId.ANDROID_CORE,"b","2",-1)
        assertTrue(R548ToolReferencePlan.analyze(listOf(a,b)).groups.isEmpty())
        val cross=R548ToolReferencePlan.analyze(listOf(a,b.copy(owner=OfflineModuleId.PYTHON_ANDROID)))
        assertEquals(2,cross.groups.single().unknownAllocation)
        assertNull(cross.groups.single().knownAllocated)
    }
    @Test fun userProjectPathsNeverCountedAsCandidates(){
        val a=item(OfflineModuleId.ANDROID_CORE,"a","1").copy(relative="home/user/project.zip")
        val b=item(OfflineModuleId.NODE_WEB,"b","2").copy(relative="home/user/project.zip")
        assertEquals(0,R544StoragePlan.summarize(listOf(a,b)).candidateGroups)
    }
}
