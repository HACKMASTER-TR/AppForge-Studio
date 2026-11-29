package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.terminal.LinuxShellEngine
import java.io.File
import java.nio.file.Files
import java.util.UUID

/** Native parser/signature proof for reconstructed archives. No apt install,
 * dpkg --install, maintainer scripts, or shared writable mount of the CAS.
 * Execute only in an independent disposable clone; live root never passed to shell. */
internal object R78AptNativeProof {
    data class Counts(val releases:Int,val indices:Int,val debs:Int)
    internal val command="""
set -eu
export LC_ALL=C
export GNUPGHOME=/workspace/.gnupg
export TMPDIR=/workspace/.tmp
r=0
i=0
d=0
for f in /workspace/lists/*_InRelease; do
  test -f "${'$'}f"
  printf 'R78F_STAGE=GPGV:%s\n' "${'$'}((r+1))"
  /usr/bin/gpgv --keyring /usr/share/keyrings/ubuntu-archive-keyring.gpg --status-fd=1 --output "/workspace/.tmp/release-${'$'}r" "${'$'}f"
  r=${'$'}((r+1))
done
for f in /workspace/lists/*_Packages /workspace/lists/*_Packages.lz4; do
  if test ! -f "${'$'}f"; then continue; fi
  printf 'R78F_STAGE=APT_INDEX:%s\n' "${'$'}((i+1))"
  /usr/lib/apt/apt-helper cat-file "${'$'}f" >/dev/null
  i=${'$'}((i+1))
done
for f in /workspace/archives/*.deb; do
  test -f "${'$'}f"
  printf 'R78F_STAGE=DEB_INFO:%s\n' "${'$'}((d+1))"
  /usr/bin/dpkg-deb --info "${'$'}f" >/dev/null
  printf 'R78F_STAGE=DEB_CONTENTS:%s\n' "${'$'}((d+1))"
  /usr/bin/dpkg-deb --contents "${'$'}f" >/dev/null
  d=${'$'}((d+1))
done
printf 'R78_NATIVE_PROOF=%s:%s:%s\n' "${'$'}r" "${'$'}i" "${'$'}d"
""".trimIndent()
    /** Export only fixed diagnostic codes, never raw local paths or stderr. */
    internal fun failureCode(exit:Int,timedOut:Boolean,output:String):String {
        val pattern=Regex("R78F_STAGE=(GPGV|APT_INDEX|DEB_INFO|DEB_CONTENTS):([0-9]{1,3})")
        val lines=output.lineSequence().toList()
        val last=lines.indexOfLast{pattern.matches(it)}
        val stage=if(last>=0)pattern.matchEntire(lines[last]) else null
        val tool=stage?.groupValues?.get(1)?:"LAUNCH"
        val ordinal=stage?.groupValues?.get(2)?:"0"
        val tail=lines.drop(last+1)
        val status=tail.mapNotNull{Regex("^\\[GNUPG:] (NO_PUBKEY|BADSIG|ERRSIG|EXPSIG|EXPKEYSIG|REVKEYSIG|NODATA|FAILURE|ERROR)(?: .*)?$").matchEntire(it)?.groupValues?.get(1)}
        val error=tail.joinToString("\n").lowercase(java.util.Locale.ROOT)
        val reason=when {
            timedOut->"TIMEOUT"
            status.isNotEmpty()->status.last()
            "permission denied" in error || "operation not permitted" in error->"PERMISSION"
            "no such file" in error || "not found" in error->"NOT_FOUND"
            "no space left" in error->"NO_SPACE"
            "invalid" in error || "corrupt" in error || "unexpected end" in error->"FORMAT"
            "keyring" in error->"KEYRING"
            "failed" in error || "error" in error->"TOOL_ERROR"
            else->"UNCLASSIFIED"
        }
        return "R78F_"+tool+"_ITEM_"+ordinal+"_EXIT_"+exit.coerceIn(0,255)+"_"+reason
    }
    internal fun parse(exit:Int,timedOut:Boolean,output:String,indexFiles:Int,debFiles:Int):Counts {
        require(exit==0 && !timedOut){failureCode(exit,timedOut,output)}
        val lines=output.lineSequence().filter{it.startsWith("R78_NATIVE_PROOF=")}.toList()
        require(lines.size==1){"R78_MISSING_OR_DUPLICATE_PROOF"}
        val match=requireNotNull(Regex("R78_NATIVE_PROOF=([0-9]+):([0-9]+):([0-9]+)").matchEntire(lines.single()))
        val counts=Counts(match.groupValues[1].toInt(),match.groupValues[2].toInt(),match.groupValues[3].toInt())
        require(indexFiles==20 && counts.releases==4 && counts.indices==16 && counts.debs==debFiles && debFiles>0){"R78_COUNT_MISMATCH"}
        return counts
    }
    suspend fun verify(app:Context,root:File,replay:File,indexFiles:Int,debFiles:Int,canceled:()->Unit={}):Counts {
        RecoveryPathAnchor.check(root);RecoveryPathAnchor.check(replay)
        val mount=File(root,"workspace")
        RecoveryPathAnchor.check(mount)
        require(mount.isDirectory){"R78_EXISTING_WORKSPACE_REQUIRED"}
        val store=RuntimeGenerationStore(root)
        store.reviewArchiveSeal(canceled)
        for(name in listOf(".gnupg",".tmp")) {
            val dir=File(replay,name);RecoveryPathAnchor.check(dir);require(dir.mkdir())
            require(dir.setReadable(false,false) && dir.setWritable(false,false) && dir.setExecutable(false,false))
            require(dir.setReadable(true,true) && dir.setWritable(true,true) && dir.setExecutable(true,true))
        }
        canceled()
        val scratch=RecoveryPathAnchor.androidPlatformPath(app.cacheDir)
        val result=store.withDiagnosticClone(scratch,canceled) { clone ->
            LinuxShellEngine(app).execute("r78b-native-"+UUID.randomUUID(),clone,replay,command,confirmed=true,timeoutMs=600_000L)
        }
        canceled()
        return parse(result.exitCode,result.timedOut,result.output,indexFiles,debFiles)
    }
}
