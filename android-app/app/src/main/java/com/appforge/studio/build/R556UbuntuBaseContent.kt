package com.appforge.studio.build

import java.io.File

/** Common vendor-base payload layer, not a live shared Ubuntu root.
 * Only unchanged files captured from a fresh verified vendor baseline
 * are newly admitted to reversible candidate projection. No executables,
 * trust stores, package state, configuration, caches or writable mounts. */
internal object R556UbuntuBaseContent {
    private val part=Regex("[A-Za-z0-9_+@.=-]{1,180}")
    private val share=Regex("usr/share/(i18n|zoneinfo|terminfo|mime|locale|man|doc)/.+")
    private val language=Regex("usr/lib/(python3([.][0-9]+)?|perl|perl5)/.+[.](py|pm|pod|txt)")
    private val forbidden=setOf("site-packages","dist-packages","__pycache__","cache","tmp","config")
    internal fun eligible(path:String,e:RuntimeGenerationStore.Entry):Boolean{
        if(e.kind!="file" || e.executable || e.size !in 4096L..2L*1024*1024*1024 ||
            !e.digest.matches(Regex("[a-f0-9]{64}")))return false
        if(path.split('/').any{!part.matches(it) || it=="." || it==".." ||
            it.startsWith(".") || it in forbidden})return false
        return share.matches(path) || language.matches(path)
    }
    internal data class Snapshot(val root:File,val archive:String,
        val entries:Map<String,RuntimeGenerationStore.Entry>)
    /** Only after fresh verified vendor installation in the same invocation. */
    internal fun capture(root:File,archive:String,check:()->Unit={}):Snapshot{
        RecoveryPathAnchor.check(root)
        require(archive.matches(Regex("[a-f0-9]{64}")))
        val owned=BaseRuntimeOwnership.paths(root)
        require(owned.isNotEmpty())
        val entries=RuntimeGenerationStore(root).acceptanceInventory(check).filter{(path,e)->
            check();path in owned && eligible(path,e)
        }
        return Snapshot(root.absoluteFile,archive,entries)
    }
    internal fun unchanged(relative:String,e:RuntimeGenerationStore.Entry,
        snapshot:Map<String,RuntimeGenerationStore.Entry>):Boolean=
        eligible(relative,e) && snapshot[relative]==e
}
