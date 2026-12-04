package com.appforge.studio.build

internal enum class R499PreparationOrigin { NORMAL_BUILD, EXPLICIT_MODULE_OPERATION }

/** Notification ownership follows the initiating action, not shared busy state. */
internal object R499PreparationNotification {
    fun moduleServiceActive(origin:R499PreparationOrigin,busy:Boolean):Boolean =
        busy && origin==R499PreparationOrigin.EXPLICIT_MODULE_OPERATION

    fun requireAllowed(origin:R499PreparationOrigin,offlineVerification:Boolean,rustOnly:Boolean) {
        require(origin!=R499PreparationOrigin.NORMAL_BUILD || offlineVerification && rustOnly) {
            "Normal derleme çevrimiçi bağımlılık hazırlığı başlatamaz."
        }
    }
}
