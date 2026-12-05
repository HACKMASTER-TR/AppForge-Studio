package com.appforge.studio.build

import android.content.Context
import java.io.File

/** Frozen Cargo.lock closure of examples/rust-python; acquired only by
 * an explicitly approved Rust Android NDK module installation/update. */
internal object R508Pyo3Seed {
    const val MAX_BYTES=64L*1024*1024
    data class Pin(val name:String,val version:String,val sha:String) {
        val url get()="https://static.crates.io/crates/$name/$name-$version.crate"
        val filename get()="$sha.crate"
    }
    val pins=listOf(
        Pin("autocfg","1.5.1","f2032f911046de80f0a198e0901378627c33f59ea0ac00e363d481118bd70a53"),
        Pin("cfg-if","1.0.5","4e7648175b45a9a48536d676f68d918270699102aa8dab5496df06904c914600"),
        Pin("heck","0.5.0","2304e00983f87ffb38b55b444b5e3b60a884b5d30c0fca7d82fe33449bbe55ea"),
        Pin("indoc","2.0.8","a37b2691796cffeb8a8cd305ac66e65841559f147f4e63231d0eafa4db5384d1"),
        Pin("libc","0.2.191","65cd87c9a6d60536580b316ad985726104730a5151c99845f2490428ef91240a"),
        Pin("memoffset","0.9.1","488016bfae457b036d996092f6cb448677611ce4449e970ceaf42695203f218a"),
        Pin("once_cell","1.21.4","9f7c3e4beb33f85d45ae3e3a1792185706c8e16d043238c593331cc7cd313b50"),
        Pin("portable-atomic","1.15.0","05c8b63e8d9609db387f0324918f81d68fe27748f084ef092fb35954d0539a85"),
        Pin("proc-macro2","1.0.107","985e7ec9bb745e6ce6535b544d84d6cd6f7ad8bd711c398938ae983b91a766d9"),
        Pin("pyo3","0.23.5","7778bffd85cf38175ac1f545509665d0b9b92a198ca7941f131f85f7a4f9a872"),
        Pin("pyo3-build-config","0.23.5","94f6cbe86ef3bf18998d9df6e0f3fc1050a8c5efa409bf712e661a4366e010fb"),
        Pin("pyo3-ffi","0.23.5","e9f1b4c431c0bb1c8fb0a338709859eed0d030ff6daa34368d3b152a63dfdd8d"),
        Pin("pyo3-macros","0.23.5","fbc2201328f63c4710f68abdf653c89d8dbc2858b88c5d88b0ff38a75288a9da"),
        Pin("pyo3-macros-backend","0.23.5","fca6726ad0f3da9c9de093d6f116a93c1a38e417ed73bf138472cf4064f72028"),
        Pin("quote","1.0.47","1fbf4db142a473a8d80c26bbf18454ed458bf8d26c8219c331daecfdbd079001"),
        Pin("rustversion","1.0.23","cf54715a573b99ac80df0bc206da022bcd442c974952c7b9720069370852e21f"),
        Pin("syn","2.0.119","872831b642d1a07999a962a351ed35b955ea2cfc8f3862091e2a240a84f17297"),
        Pin("target-lexicon","0.12.16","61c41af27dd6d1e27b1b16b489db798443478cef1f06a660c96db617ba5de3b1"),
        Pin("unicode-ident","1.0.27","a2c754d6c33795a1c324727428e5a7dedb5b06195f9890bdbcba760d3e246563"),
        Pin("unindent","0.2.4","7264e107f553ccae879d21fbea1d6724ac785e8c3bfc762137959b5802826ef3")
    )
    fun contains(name:String,version:String,sha:String)=pins.any{it.name==name && it.version==version && it.sha==sha}
    private fun cache(context:Context)=RecoveryPathAnchor.androidPlatformPath(
        File(context.applicationContext.noBackupFilesDir,"rust-crates-v1"))
    internal fun missing(cache:File):List<Pin> = pins.filter {
        R455LocalArtifact.select(listOf(File(cache,it.filename)),it.sha,MAX_BYTES)==null
    }
    fun ready(context:Context):Boolean=runCatching { missing(cache(context)).isEmpty() }.getOrDefault(false)
    internal fun acquire(context:Context,operation:String,canceled:()->Boolean,
        checkpoint:()->Unit,progress:(ModuleProgress)->Unit,preserveInvalid:Boolean=false) {
        val root=cache(context)
        RecoveryPathAnchor.check(root)
        require(root.isDirectory || root.mkdirs())
        val remaining=missing(root)
        if(preserveInvalid)for(pin in remaining) {
            checkpoint()
            val target=File(root,pin.filename)
            RecoveryPathAnchor.check(target)
            require(!java.nio.file.Files.exists(target.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)){
                "R540_EXISTING_PYO3_INVALID"
            }
        }
        for ((index,pin) in remaining.withIndex()) {
            checkpoint()
            VerifiedModuleDownload.download(pin.url,pin.sha,File(root,pin.filename),
                OfflineModuleId.RUST_ANDROID_NDK,operation,canceled=canceled,maxBytes=MAX_BYTES,
                progress={ progress(it.copy(acquisitionPending=true,
                    detail="PyO3 ${index+1}/${remaining.size} • ${pin.name} ${pin.version} • "+it.detail)) })
        }
        require(missing(root).isEmpty()){"OFFLINE_PYO3_SEED_MISSING"}
    }
}
