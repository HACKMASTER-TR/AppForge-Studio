package com.appforge.studio.build

import org.junit.Assert.*
import org.junit.Test

class R259ReviewedToolsTest {
    private val sha="f7605ecd8e5157f1df689951e0f200ff7ccb0b1443e8c4ab35a595cb1ccdc886"
    private val size=52710921L
    @Test fun exactDigestAndSizeRequiredForNewToolNamespace(){
        val path="opt/appforge-device/toolchain/lib/tool.bin"
        assertEquals("R259_PINNED_TOOL",R259ReviewedTools.category(path,sha,size))
        assertNull(R259ReviewedTools.category(path,sha,size+1))
        assertNull(R259ReviewedTools.category(path,"0".repeat(64),size))
    }
    @Test fun unknownMetadataAndUserPathsStayExcluded(){
        for(path in listOf("opt/appforge-device/modules-v3/tool.bin","opt/appforge-device/toolchain/tool.json","opt/appforge-device/toolchain/../tool.bin","opt/appforge-device/projects/tool.bin","home/user/tool.bin"))
            assertNull(R259ReviewedTools.category(path,sha,size))
    }
    @Test fun existingReviewedNamespaceRemainsCompatible(){
        assertEquals("JDK",R259ReviewedTools.category("opt/appforge-device/jdk-17/lib/modules","0".repeat(64),1))
    }
}
