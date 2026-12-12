package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class R549GenerationReferencesTest{
    private val stage="stage-00000000-0000-0000-0000-000000000001"
    private val identity=R549UpdateTransaction.Identity("a".repeat(64),"b".repeat(64),"c".repeat(64),1,
        listOf(R70SharedArchives.Pin("test.zip","d".repeat(64),100L)))
    private val journal=R549UpdateTransaction.Record(stage,identity,R548EngineSpec.installOrder)
    private val plan=R549EngineInputPlan.Plan(identity.apk,identity.manifest,identity.signature,identity.sequence,
        R548EngineSpec.installOrder.map{R549EngineInputPlan.Row(it,R549EngineInputPlan.fingerprint(listOf(it.name)))})
    private val inputs=R540BuildEvidenceBinding.keys.associateWith{if(it=="STUDIO_APK")identity.apk else "e".repeat(64)}
    @Test fun localReferencesAreCanonicalAndImmutable(){
        val outer=Files.createTempDirectory("r549-refs").toFile()
        try{
            val home=File(outer,"r540-migration-v1/"+stage).apply{mkdirs()}
            assertNull(R549GenerationReferences.read(home))
            R549GenerationReferences.record(home,journal,plan,inputs)
            val ledger=requireNotNull(R549GenerationReferences.read(home))
            assertEquals(8,ledger.refs.size)
            assertTrue(ledger.refs.all{it.stage==stage && it.seal=="e".repeat(64)})
            R549GenerationReferences.record(home,journal,plan,inputs)
            R549GenerationReferences.verifyIfPresent(home,journal,plan,inputs)
            val changed=inputs+("ROOT_NODE_WEB" to "f".repeat(64))
            assertTrue(runCatching{R549GenerationReferences.verifyIfPresent(home,journal,plan,changed)}.isFailure)
            assertTrue(runCatching{R549GenerationReferences.record(home,journal,plan,changed)}.isFailure)
            assertEquals(ledger,R549GenerationReferences.read(home))
            val file=File(home,"r549-generation-references-v1.txt")
            file.writeText(file.readText().replace("NODE_WEB "+stage,"NODE_WEB stage-00000000-0000-0000-0000-000000000002"))
            assertTrue(runCatching{R549GenerationReferences.read(home)}.isFailure)
        }finally{outer.deleteRecursively()}
    }
    @Test fun incompleteJournalOrDifferentApkCannotProduceReferences(){
        assertTrue(runCatching{R549GenerationReferences.expected(journal.copy(completed=emptyList()),plan,inputs)}.isFailure)
        assertTrue(runCatching{R549GenerationReferences.expected(journal,plan,inputs+("STUDIO_APK" to "f".repeat(64)))}.isFailure)
        assertTrue(runCatching{R549GenerationReferences.expected(journal,plan.copy(sequence=2),inputs)}.isFailure)
        assertTrue(runCatching{R549GenerationReferences.expected(journal,plan,inputs-"ROOT_NODE_WEB")}.isFailure)
    }
}
