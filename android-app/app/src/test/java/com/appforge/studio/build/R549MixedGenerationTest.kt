package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R549MixedGenerationTest{
    private val donor="stage-00000000-0000-0000-0000-000000000001"
    private val candidate="stage-00000000-0000-0000-0000-000000000002"
    private val identity=R549UpdateTransaction.Identity("a".repeat(64),"b".repeat(64),"c".repeat(64),1,
        listOf(R70SharedArchives.Pin("test.zip","d".repeat(64),100L)))
    private val j=R549UpdateTransaction.Record(donor,identity,R548EngineSpec.installOrder)
    private val plan=R549EngineInputPlan.Plan(identity.apk,identity.manifest,identity.signature,identity.sequence,
        R548EngineSpec.installOrder.map{R549EngineInputPlan.Row(it,R549EngineInputPlan.fingerprint(listOf(it.name)))})
    private val ledger=R549GenerationReferences.expected(j,plan,R540BuildEvidenceBinding.keys.associateWith{
        if(it=="STUDIO_APK")identity.apk else "e".repeat(64)})
    private val next=plan.copy(apk="f".repeat(64),sequence=2)
    @Test fun immutableRoutePreservesOriginalAndProtectsReferencedOwner(){
        val outer=Files.createTempDirectory("r549-mixed").toFile()
        try{
            val family=File(outer,"r540-migration-v1").apply{mkdir()}
            val old=File(family,donor).apply{mkdir()}
            val home=File(family,candidate).apply{mkdir()}
            val refs=setOf(OfflineModuleId.NODE_WEB,OfflineModuleId.EXPO_REACT_NATIVE)
            val route=R549MixedGeneration.expected(candidate,next,ledger,refs)
            R549MixedGeneration.record(home,route)
            assertEquals(route,R549MixedGeneration.read(home))
            assertNull(R549MixedGeneration.read(old))
            assertTrue(runCatching{R549MixedGeneration.record(home,route)}.isFailure)
            assertTrue(runCatching{R549MixedGeneration.requireNotReferenced(old,OfflineModuleId.EXPO_REACT_NATIVE)}.isFailure)
            R549MixedGeneration.requireNotReferenced(old,OfflineModuleId.RUST)
            val file=home.listFiles()!!.single()
            file.writeText(file.readText().replace("NODE_WEB ","LINUX_RUNTIME "))
            assertTrue(runCatching{R549MixedGeneration.read(home)}.isFailure)
        }finally{outer.deleteRecursively()}
    }
    @Test fun noReceiptNoRouteAndChangedInputRejected(){
        assertTrue(runCatching{R549MixedGeneration.expected(candidate,next,ledger,emptySet())}.isFailure)
        assertTrue(runCatching{R549MixedGeneration.expected(candidate,next,ledger,setOf(OfflineModuleId.LINUX_RUNTIME))}.isFailure)
        assertTrue(runCatching{R549MixedGeneration.expected(donor,next,ledger,setOf(OfflineModuleId.NODE_WEB))}.isFailure)
        val changed=next.copy(rows=next.rows.map{if(it.owner==OfflineModuleId.NODE_WEB)it.copy(digest="9".repeat(64)) else it})
        assertTrue(runCatching{R549MixedGeneration.expected(candidate,changed,ledger,setOf(OfflineModuleId.NODE_WEB))}.isFailure)
    }
}
