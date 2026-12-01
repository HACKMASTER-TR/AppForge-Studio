package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R219ArchiveReviewTest {
    @Test fun memoryBudgetIsBoundedAndReservesHeadroom(){
        val mib=1024L*1024
        assertEquals(131072,R139TarReview.archiveMemoryLimitKiB(512*mib,128*mib))
        assertEquals(98304,R139TarReview.archiveMemoryLimitKiB(256*mib,96*mib))
        assertEquals(0,R139TarReview.archiveMemoryLimitKiB(128*mib,100*mib))
    }
    @Test fun namespacesDoNotExposeProtectedPathNames(){
        assertEquals("SIGNED_R2_CANARY",R69StorageInventory.evidenceNamespace(listOf("no_backup","v9-signed-r2-canary","private-name")))
        assertEquals("CAS_RETAINED_ARCHIVE",R69StorageInventory.evidenceNamespace(listOf("no_backup","r87-content-v1","zip-sources-v1","private-name")))
        assertEquals("ROLLBACK",R69StorageInventory.evidenceNamespace(listOf("no_backup","isolated-modules-v1","expo_react_native",".v3-previous-id","private-name")))
        assertEquals("OTHER_PRIVATE",R69StorageInventory.evidenceNamespace(listOf("files","private-name")))
    }
}
