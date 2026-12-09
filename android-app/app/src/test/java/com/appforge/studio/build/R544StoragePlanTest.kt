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
    @Test fun userProjectPathsNeverCountedAsCandidates(){
        val a=item(OfflineModuleId.ANDROID_CORE,"a","1").copy(relative="home/user/project.zip")
        val b=item(OfflineModuleId.NODE_WEB,"b","2").copy(relative="home/user/project.zip")
        assertEquals(0,R544StoragePlan.summarize(listOf(a,b)).candidateGroups)
    }
}
