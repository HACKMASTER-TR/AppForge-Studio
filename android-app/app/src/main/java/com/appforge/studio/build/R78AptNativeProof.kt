package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.terminal.LinuxShellEngine
import java.io.File
import java.nio.file.Files
import java.util.UUID

/** Native parser/signature proof for reconstructed archives. No apt install,
 * dpkg --install, maintainer scripts, or shared writable mount of the CAS.
 * Only scratch lists/archives are exposed as the workspace; the live root is
 * used for its already-installed tools, with its seal checked before and after. */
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
  /usr/bin/gpgv --keyring /usr/share/keyrings/ubuntu-archive-keyring.gpg "${'$'}f" >/dev/null 2>&1
  r=${'$'}((r+1))
done
for f in /workspace/lists/*_Packages /workspace/lists/*_Packages.lz4; do
  if test ! -f "${'$'}f"; then continue; fi
  /usr/lib/apt/apt-helper cat-file "${'$'}f" >/dev/null
  i=${'$'}((i+1))
done
for f in /workspace/archives/*.deb; do
  test -f "${'$'}f"
  /usr/bin/dpkg-deb --info "${'$'}f" >/dev/null
  /usr/bin/dpkg-deb --contents "${'$'}f" >/dev/null
  d=${'$'}((d+1))
done
printf 'R78_NATIVE_PROOF=%s:%s:%s\n' "${'$'}r" "${'$'}i" "${'$'}d"
""".trimIndent()
    internal fun parse(exit:Int,timedOut:Boolean,output:String,indexFiles:Int,debFiles:Int):Counts {
        require(exit==0 && !timedOut){"R78_NATIVE_EXIT_"+exit}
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
        val result=try {
            LinuxShellEngine(app).execute("r78-native-"+UUID.randomUUID(),root,replay,command,confirmed=true,timeoutMs=600_000L)
        } finally {
            // Verify even if execution fails. Never reseal an altered guest.
            store.reviewArchiveSeal()
        }
        canceled()
        return parse(result.exitCode,result.timedOut,result.output,indexFiles,debFiles)
    }
}
