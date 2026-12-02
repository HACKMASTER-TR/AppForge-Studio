package com.appforge.studio.build

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Select only already-present immutable-pinned input. No downloader or fallback network. */
internal object R455LocalArtifact {
    fun select(candidates:List<File>,sha256:String,maxBytes:Long):File? {
        require(sha256.matches(Regex("[a-f0-9]{64}")) && maxBytes>0)
        return candidates.firstOrNull{candidate->
            runCatching {
                RecoveryPathAnchor.check(candidate)
                Files.isRegularFile(candidate.toPath(),LinkOption.NOFOLLOW_LINKS) &&
                    candidate.length() in 1..maxBytes &&
                    VerifiedModuleDownload.sha(candidate)==sha256
            }.getOrDefault(false)
        }
    }
}
