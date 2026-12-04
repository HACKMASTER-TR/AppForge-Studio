package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R499PreparationNotificationTest {
    @Test fun localRustBuildNeverOwnsModuleNotification() {
        assertFalse(R499PreparationNotification.moduleServiceActive(R499PreparationOrigin.NORMAL_BUILD,true))
        assertFalse(R499PreparationNotification.moduleServiceActive(R499PreparationOrigin.NORMAL_BUILD,false))
    }
    @Test fun explicitModuleOperationOwnsNotificationOnlyWhileActive() {
        assertTrue(R499PreparationNotification.moduleServiceActive(R499PreparationOrigin.EXPLICIT_MODULE_OPERATION,true))
        assertFalse(R499PreparationNotification.moduleServiceActive(R499PreparationOrigin.EXPLICIT_MODULE_OPERATION,false))
    }
    @Test fun normalBuildCannotRequestNetworkPreparation() {
        assertThrows(IllegalArgumentException::class.java) {
            R499PreparationNotification.requireAllowed(R499PreparationOrigin.NORMAL_BUILD,false,true)
        }
        assertThrows(IllegalArgumentException::class.java) {
            R499PreparationNotification.requireAllowed(R499PreparationOrigin.NORMAL_BUILD,true,false)
        }
        R499PreparationNotification.requireAllowed(R499PreparationOrigin.NORMAL_BUILD,true,true)
    }
    @Test fun explicitPreparationRetainsExistingModes() {
        for(offline in listOf(true,false)) for(rust in listOf(true,false))
            R499PreparationNotification.requireAllowed(R499PreparationOrigin.EXPLICIT_MODULE_OPERATION,offline,rust)
    }
}
