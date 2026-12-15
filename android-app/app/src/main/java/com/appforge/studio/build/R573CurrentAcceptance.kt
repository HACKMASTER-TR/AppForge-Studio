package com.appforge.studio.build

import android.content.Context
import java.io.File
import java.util.zip.ZipFile

/** Current APK acceptance is distinct from the preserved R563 report.
 * Caller holds the app mutation lease. No device execution is inferred. */
internal object R573CurrentAcceptance {
    internal data class Proof(val apk:String,val name:String,val sha:String,val reportSha:String,val detached:String?=null)
    internal fun requireReport(report:String,inputs:Map<String,String>){
        R540BuildEvidenceBinding.requireMatchingDiagnostic(report,R564StorageAudit.STAGE,inputs)
        require(inputs.getValue("STUDIO_APK")!=R564StorageAudit.APK)
        for(row in listOf("R567_SCOPE=NEW_APK_FIXED_FIXTURES_ON_HISTORICAL_ROOTS",
            "R567_HISTORICAL_INPUTS_POSTCHECK=PASS","R567_ORIGINAL_EVIDENCE_MUTATION=NO",
            "R567_CURRENT_APK_FIXED_MATRIX=PASS","R541_INTEGRATION_BUILD=PASS")){
            require(report.lineSequence().count{it==row}==1){"R573_CURRENT_ACCEPTANCE_REQUIRED"}
        }
    }
    /** A recovery transaction binds a particular export, not the latest
     * file by modification time. Reject an absent or ambiguous exact match. */
    internal fun selectArchive(files:List<File>,expectedSha:String?,check:()->Unit={}):File{
        if(expectedSha==null)return files.firstOrNull()?:error("R573_CURRENT_MATRIX_ZIP_REQUIRED")
        require(expectedSha.matches(Regex("[a-f0-9]{64}")) && files.size<=64){"R592_ARCHIVE_SEARCH_LIMIT"}
        val hasher=R525Digest.FileHasher()
        val matches=files.filter{file->check();hasher.sha(file,check)==expectedSha}
        return matches.singleOrNull()?:error("R592_EXACT_APPROVED_EXPORT_REQUIRED")
    }
    internal fun verifyUnderMutation(app:Context,check:()->Unit,progress:(String)->Unit,expectedSha:String?=null):Proof{
        var observed:Map<String,String>?=null
        R564StorageAudit.historicalUnderMutation(app,R564StorageAudit.STAGE,check,progress,
            onVerified={old,apk->observed=R567Requalification.currentInputs(old,apk)})
        val inputs=requireNotNull(observed)
        val ns=requireNotNull(R567Requalification.existingNamespace(app.noBackupFilesDir)){"R573_RUN_R567_FIRST"}
        val pattern=Regex("R541-"+Regex.escape(R564StorageAudit.STAGE)+"-[a-f0-9-]{36}[.]zip")
        val archive=selectArchive(R541ArtifactExport.history(ns).filter{pattern.matches(it.name)},expectedSha,check)
        progress("R573_VERIFY_CURRENT_15_OUTPUTS")
        val report=ZipFile(archive).use{zip->
            val e=requireNotNull(zip.getEntry("build-evidence.txt"))
            require(!e.isDirectory && e.size in 1..2L*1024*1024)
            val raw=zip.getInputStream(e).use{input->input.readNBytes(e.size.toInt()).also{
                require(it.size.toLong()==e.size && input.read()==-1)
            }}
            raw.toString(Charsets.UTF_8).also{require(raw.contentEquals(it.toByteArray(Charsets.UTF_8)))}
        }
        requireReport(report,inputs)
        R541ArtifactExport.verifyPrepared(archive,R559AcceptanceCheckpoint.artifactProof(report),report,check)
        val hash=R525Digest.FileHasher().sha(archive,check)
        require(expectedSha==null || hash==expectedSha){"R592_APPROVED_EXPORT_CHANGED"}
        val reportHash=R525Digest.hex(java.security.MessageDigest.getInstance("SHA-256").digest(report.toByteArray(Charsets.UTF_8)))
        check()
        val rows=report.lineSequence().filter{it.startsWith("R576_DETACHED_HOLD_SHA256=")}.toList()
        require(rows.size<=1)
        val detached=rows.singleOrNull()?.substringAfter('=')?.also{
            require(it.matches(Regex("[a-f0-9]{64}")) &&
                report.lineSequence().count{line->line=="R576_FRESH_MATRIX_NO_REPLAY=YES"}==1 &&
                report.lineSequence().none{line->line.startsWith("R548_MATRIX_REUSED=")})
        }
        return Proof(inputs.getValue("STUDIO_APK"),archive.name,hash,reportHash,detached)
    }
}
