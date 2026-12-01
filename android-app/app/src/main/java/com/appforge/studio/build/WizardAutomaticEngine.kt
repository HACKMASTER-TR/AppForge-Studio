package com.appforge.studio.build

import com.appforge.studio.model.ProjectDraft

/** UI has no manual HTML route switch. Use the detected source, output and
 * existing capability authority; never enable a missing SDK/permission or
 * erase a user selection to make a route appear valid. */
internal object WizardAutomaticEngine {
    fun resolve(draft:ProjectDraft):ProjectDraft {
        val fast=draft.copy(normalHtmlEngine=false)
        if(!FeatureSupportMatrix.fastRequested(fast))return fast
        if(FastHtmlApkPolicy.normalRouteReasons(fast).isEmpty())return fast
        val normal=fast.copy(normalHtmlEngine=true)
        // Do not turn an incompatible combination into a nominally ready build.
        return if(FeatureSupportMatrix.conflicts(normal).isEmpty())normal else fast
    }

    fun feature(draft:ProjectDraft,key:String):FeatureSupport {
        val routed=resolve(draft)
        val support=FeatureSupportMatrix.feature(routed,key)
        if(support.state!=FeatureSupportState.NORMAL_ENGINE_REQUIRED)return support
        val normal=routed.copy(normalHtmlEngine=true)
        val candidate=FeatureSupportMatrix.feature(normal,key)
        return if(candidate.selectable && FeatureSupportMatrix.conflicts(normal).isEmpty())candidate else support
    }

    fun acceptUserChange(before:ProjectDraft,next:ProjectDraft):ProjectDraft =
        resolve(FeatureSupportMatrix.acceptUserChange(resolve(before),resolve(next)))
}
