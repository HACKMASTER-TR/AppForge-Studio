package com.appforge.studio.build

import android.content.Context
import kotlinx.coroutines.CancellationException

/** Single operation: R77's existing full preflight gates native clone execution,
 * then a fresh seven-root seal review runs even after a handled native failure.
 * No permanent migration, package installation, reseal or live file removal. */
internal object R78ECombinedAcceptance {
    internal fun preflightPass(audit:R76AptStorageReview.Report):Boolean =
        audit.roots.map{it.id}.toSet()==R76AptStorageReview.owners.toSet() &&
            audit.roots.size==7 && audit.roots.all{it.ready && it.seal && it.metadata &&
                it.status=="COMPLETE" && it.rejected==0 && it.copies.all{c->c.inode!=null}}
    internal fun nativePass(rows:List<R77AptCasReplay.Row>):Boolean =
        rows.size==7 && rows.map{it.id}.toSet()==R76AptStorageReview.owners.toSet() &&
            rows.all{row->row.nativeProof?.let{it.releases==4 && it.indices==16 && it.debs>0 && it.controlStream in 0..it.debs &&
                row.files==it.releases+it.indices+it.debs}==true}
    internal fun sealReportPass(report:String):Boolean =
        report.lineSequence().count{it=="SEAL_PASS=7/7"}==1 &&
            R76AptStorageReview.owners.all{id->report.lineSequence().count{it.startsWith(id.name+" READY=true SEAL=PASS ")}==1}

    suspend fun run(app:Context,canceled:()->Unit={},progress:(Int,Int)->Unit={_,_->}):String {
        val log=StringBuilder("AppForge R78G — combined native acceptance\n")
        val rows=mutableListOf<R77AptCasReplay.Row>()
        var preflight=false
        var replayComplete=false
        var phase="PREFLIGHT"
        var nativeOwner:OfflineModuleId?=null
        try {
            val replay=R77AptCasReplay.rehearse(app,canceled,
                progress={a,_->progress(a,21)},nativeProof=true,
                auditObserver={audit->
                    audit.roots.forEach{row->
                        log.appendLine("PRE "+row.id.name+" READY="+row.ready+" SEAL="+row.seal+
                            " METADATA="+row.metadata+" STATUS="+row.status+" REJECTED="+row.rejected)
                    }
                    preflight=preflightPass(audit)
                    log.appendLine("PREFLIGHT="+(if(preflight)"PASS" else "FAIL"))
                    require(preflight){"R78E_PREFLIGHT"}
                    phase="REPLAY_OR_NATIVE"
                },rowObserver={row->
                    rows.add(row)
                    val proof=requireNotNull(row.nativeProof)
                    log.appendLine("NATIVE "+row.id.name+" FILES="+row.files+" BYTES="+row.bytes+
                        " GPGV="+proof.releases+" APT_INDEX="+proof.indices+" DPKG_DEB="+proof.debs+" DEB_INFO_DIRECT="+(proof.debs-proof.controlStream)+" DEB_CONTROL_STREAM="+proof.controlStream)
                },nativeObserver={id->nativeOwner=id;log.appendLine("NATIVE_BEGIN="+id.name)})
            replayComplete=nativePass(replay.rows) && replay.rows==rows
            log.appendLine("OBJECTS="+replay.objects+" UNIQUE_BYTES="+replay.uniqueBytes+" RESTORED_BYTES="+replay.restoredBytes)
            log.appendLine("TEMP_CLEANUP=PASS")
            log.appendLine("DEB_INFO_DIRECT_TOTAL="+rows.sumOf{requireNotNull(it.nativeProof).let{p->p.debs-p.controlStream}}+" DEB_CONTROL_STREAM_TOTAL="+rows.sumOf{requireNotNull(it.nativeProof).controlStream})
        } catch(e:CancellationException){throw e}
          catch(e:Exception){
            val safe=e.message?.takeIf{it.matches(Regex("R[0-9]+[A-Z]?_[A-Z0-9_]+"))} ?: "UNSPECIFIED"
            log.appendLine("FAILED_PHASE="+phase+" MODULE="+(nativeOwner?.name?:"NONE")+" TYPE="+e.javaClass.simpleName+" REASON="+safe)
        }
        canceled()
        val post=R78BSealReview.report(app,canceled){a,_->progress(14+a,21)}
        log.append(post)
        val postPass=sealReportPass(post)
        log.appendLine("NATIVE_ROOTS="+rows.size+"/7")
        log.appendLine("POST_SEAL_READY="+(if(postPass)"PASS" else "FAIL"))
        log.appendLine("COMBINED="+(if(preflight && replayComplete && postPass)"PASS" else "FAIL"))
        log.appendLine("ACTIVE_DELETE=NO; RESEAL=NO; SHARED_MOUNT=NO; DPKG_INSTALL=NOT_TESTED; PROJECT_BUILD=NOT_TESTED")
        return log.toString()
    }
}
