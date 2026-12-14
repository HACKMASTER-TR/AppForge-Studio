package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R557StorageMigrationTest {
    @Test fun onlyTwoCompleteUnselectedStagesWithEnoughSpaceMayGetExtraSlot(){
        val stages=listOf("first","second")
        val empty=R540SelectionStore.State(0,null,null)
        val bytes=30_000_000_000L
        val free=R557StorageMigration.requiredFreeBytes(bytes)
        fun check(ids:List<String> = stages,complete:List<Boolean> = listOf(true,true),
            production:R540SelectionStore.State=empty,space:Long=free){
            R557StorageMigration.requireExtraSlot(ids,complete,production,empty,bytes,space)
        }
        check()
        assertThrows(IllegalArgumentException::class.java){check(space=free-1)}
        assertThrows(IllegalArgumentException::class.java){check(complete=listOf(true,false))}
        assertThrows(IllegalArgumentException::class.java){check(ids=stages+"third")}
        assertThrows(IllegalArgumentException::class.java){check(production=R540SelectionStore.State(1,R540SelectionStore.Ref("first","a".repeat(64)),null))}
    }
}
