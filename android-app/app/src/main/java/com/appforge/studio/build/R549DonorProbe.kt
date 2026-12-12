package com.appforge.studio.build

/** Selection and strict result grammar for a non-promotable donor probe. */
internal object R549DonorProbe {
    internal fun targets(rows:List<R549ReferenceResolver.Row>):Set<OfflineModuleId>{
        require(rows.map{it.owner}==R548EngineSpec.installOrder)
        return rows.filter{it.status==R549ReferenceResolver.Status.REFERENCE_MATCH_NEEDS_CURRENT_ACCEPTANCE &&
            R548EngineSpec.get(it.owner).matrixShell}.map{it.owner}.toSet()
    }
    internal fun passed(targets:Set<OfflineModuleId>,report:String):Boolean{
        require(targets.isNotEmpty() && targets.all{R548EngineSpec.get(it).matrixShell})
        val outcomes=report.lineSequence().filter{it.matches(Regex("[A-Z_]+ PROJECT=(PASS|FAIL)( .*)?"))}.toList()
        return outcomes.size==targets.size && outcomes.all{it.matches(Regex("[A-Z_]+ PROJECT=PASS ORIGINAL_SEAL=PASS .+"))} &&
            outcomes.map{it.substringBefore(' ')}.toSet()==targets.map{it.name}.toSet()
    }
}
