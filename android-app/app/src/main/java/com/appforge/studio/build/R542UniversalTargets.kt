package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import org.json.JSONObject

/** Validate explicit Universal roots on the frozen source snapshot.
 * This does not broaden the existing native Android + static Windows contract. */
internal object R542UniversalTargets {
    fun validate(root:File,outputs:Set<DeviceArtifactKind>):Map<String,File> {
        val source=RecoveryPathAnchor.checkedAndroidPath(root)
        val manifest=File(source,"appforge.universal.json")
        RecoveryPathAnchor.check(manifest)
        require(Files.isRegularFile(manifest.toPath(),LinkOption.NOFOLLOW_LINKS) && manifest.length() in 1..65536)
        val spec=JSONObject(manifest.readText(Charsets.UTF_8))
        require(spec.getString("format")=="appforge-universal" && spec.getInt("formatVersion")==1)
        require(outputs.isNotEmpty() && DeviceArtifactKind.WINDOWS_NATIVE_EXE !in outputs)
        val requested=linkedMapOf<String,String>()
        if(outputs.any{it==DeviceArtifactKind.APK || it==DeviceArtifactKind.AAB})requested["android"]="android-gradle"
        if(DeviceArtifactKind.WINDOWS_EXE in outputs)requested["windows"]="webview-static"
        val targets=spec.getJSONObject("targets")
        val result=requested.mapValues{(name,engine)->
            val target=targets.getJSONObject(name)
            require(target.optString("engine",engine)==engine){"R542_UNIVERSAL_ENGINE"}
            val raw=target.getString("root")
            require(raw.isNotBlank() && raw.length<=1024 && !raw.startsWith("/") &&
                !raw.contains('\\') && !raw.contains(':') && !raw.contains('\u0000') &&
                raw.split('/').all{it.isNotBlank() && it!="." && it!=".."}){"R542_UNIVERSAL_PATH"}
            val dir=RecoveryPathAnchor.checkedAndroidPath(File(source,raw))
            require(dir.toPath().startsWith(source.toPath()) && dir.isDirectory)
            if(name=="android")require(File(dir,"settings.gradle").isFile || File(dir,"settings.gradle.kts").isFile)
            else require(File(dir,"index.html").isFile)
            dir
        }
        val roots=result.values.toList()
        for((i,a) in roots.withIndex())for(b in roots.drop(i+1))
            require(!a.toPath().startsWith(b.toPath()) && !b.toPath().startsWith(a.toPath())){"R542_UNIVERSAL_OVERLAP"}
        return result
    }
}
