package com.appforge.studio.build

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.io.RandomAccessFile
import java.security.MessageDigest

/** Transport primitive, not trust authority. Callers supply signed size/SHA-256.
 * R2's gateway caps ranges at 16 MiB; each request below is at most 8 MiB.
 */
internal object V9R2ObjectTransfer {
    const val MAX_BYTES = 128L * 1024 * 1024
    /** Only an explicitly started, authenticated acquisition may quarantine bad
     * cache bytes. Never remove a working runtime, valid object or user project. */
    @Synchronized fun quarantineDamaged(target:File,sha256:String,bytes:Long,userApproved:Boolean):Boolean {
        check(userApproved)
        require(sha256.matches(Regex("[a-f0-9]{64}")) && bytes in 1..MAX_BYTES)
        require(target.name==sha256 || target.name=="$sha256.archive")
        RecoveryPathAnchor.check(target)
        if(!target.exists())return false
        require(target.isFile && !Files.isSymbolicLink(target.toPath()))
        if(target.length()==bytes && VerifiedModuleDownload.sha(target)==sha256)return false
        val parent=requireNotNull(target.parentFile)
        val quarantine=File(parent,".r2-corrupt")
        require(!Files.isSymbolicLink(quarantine.toPath()))
        if(!quarantine.exists())require(quarantine.mkdir())
        require(quarantine.isDirectory && quarantine.canonicalFile.parentFile==parent.canonicalFile)
        require(quarantine.listFiles().orEmpty().size<16) { "R2 quarantine full; damaged bytes retained for review" }
        val preserved=File(quarantine,"$sha256-"+java.util.UUID.randomUUID())
        Files.move(target.toPath(),preserved.toPath(),StandardCopyOption.ATOMIC_MOVE)
        return true
    }
    fun download(target: File, sha256: String, bytes: Long,
                 canceled: () -> Boolean = { false },
                 open: (URL) -> HttpURLConnection = { DownloadNetwork.open(it) },
                 available: (File) -> Long = { it.usableSpace },
                 onNetwork: (Long, Long) -> Unit = { _, _ -> },
                 progress: (Long, Long) -> Unit = { _, _ -> }): File =
        downloadBounded(target,sha256,bytes,MAX_BYTES,canceled,open,available,onNetwork,progress)

    /** R540 APK-pinned archives use this explicitly bounded transport;
     * existing V9 callers retain the original method and 128 MiB limit. */
    internal fun downloadBounded(target: File, sha256: String, bytes: Long,
                 maxObjectBytes:Long,
                 canceled: () -> Boolean = { false },
                 open: (URL) -> HttpURLConnection = { DownloadNetwork.open(it) },
                 available: (File) -> Long = { it.usableSpace },
                 onNetwork: (Long, Long) -> Unit = { _, _ -> },
                 progress: (Long, Long) -> Unit = { _, _ -> }): File {
        // A scoped caller may narrow its maximum (e.g. signed NDK30 DEBs
        // at 64 MiB); the legacy default and global ceiling remain unchanged.
        require(maxObjectBytes in 1L..(256L*1024*1024))
        require(bytes in 1..maxObjectBytes)
        val url = URL(V9SignedR2CandidateDownload.urlForSha(sha256))
        RecoveryPathAnchor.check(target)
        val parent = requireNotNull(target.parentFile)
        parent.mkdirs()
        require(parent.isDirectory && parent.canonicalFile == parent.absoluteFile)
        return RuntimeMutationLock.acquire(parent,".artifact-$sha256.lock").use {
        var gets=0L;var networkBytes=0L
        onNetwork(0,0)
        val partial = File(target.path + ".part")
        val checkpoint=File(partial.path+".checkpoint")
        val checkpointTmp=File(checkpoint.path+".tmp")
        for (file in listOf(target, partial, checkpoint, checkpointTmp)) RecoveryPathAnchor.check(file)
        val sourceHash=MessageDigest.getInstance("SHA-256")
            .digest(("R548_R2_PREFIX_V1\n"+url.toExternalForm()+"\n"+bytes).toByteArray(Charsets.UTF_8))
            .joinToString(""){"%02x".format(it)}
        fun clearCheckpoint(){
            Files.deleteIfExists(checkpoint.toPath())
            Files.deleteIfExists(checkpointTmp.toPath())
        }
        if (VerifiedArtifactCache.reuse(target,sha256,bytes,maxObjectBytes)) {
            progress(bytes,bytes)
            return target
        }
        if (target.exists()) {
            require(VerifiedArtifactCache.matches(target,sha256,bytes)) {
                "Corrupt R2 cache; existing object preserved"
            }
            progress(bytes, bytes)
            return target
        }
        require(!partial.exists() || partial.isFile && partial.length() <= bytes)
        // A legacy prefix without a durable record is not a resumable prefix.
        // The only bytes discarded here are this object's private scratch bytes.
        val recovered=DownloadPartialCheckpoint.recover(partial,sourceHash,sha256,bytes,trim=true)
        if(recovered==null){
            Files.deleteIfExists(partial.toPath())
            clearCheckpoint()
        }
        var digest=MessageDigest.getInstance("SHA-256")
        fun hashPrefix():MessageDigest {
            val state=MessageDigest.getInstance("SHA-256")
            if(partial.isFile)partial.inputStream().use{input->
                val buf=ByteArray(64*1024)
                while(true){
                    if(canceled())throw java.util.concurrent.CancellationException("R2 paused during prefix verification")
                    val n=input.read(buf)
                    if(n<0)break
                    if(n>0)state.update(buf,0,n)
                }
            }
            return state
        }
        if(recovered!=null)digest=hashPrefix()
        fun checkpointPrefix(){
            if(partial.length()==0L)return
            // Reuse the rolling digest; only fall back to one full read if
            // the platform digest provider cannot snapshot its state.
            val snapshot=try{(digest.clone() as MessageDigest).digest().joinToString(""){"%02x".format(it)}}
                catch(_:CloneNotSupportedException){VerifiedModuleDownload.sha(partial)}
            DownloadPartialCheckpoint.write(partial,partial.length(),snapshot,sourceHash,sha256)
        }
        var transientFailures=0
        while (partial.length() < bytes) {
            if (canceled()) throw java.util.concurrent.CancellationException("R2 paused at transfer checkpoint")
            DownloadNetwork.check()
            val start = partial.length()
            val end = minOf(bytes - 1, start + V9SignedR2CandidateDownload.CHUNK_BYTES - 1)
            require(available(parent) > end - start + 1 + 64L * 1024 * 1024) { "Insufficient R2 storage" }
            try {
                val connection = MeasuredDownloadConnection(open(url),onResponse={gets++;onNetwork(gets,networkBytes)}) {
                    networkBytes+=it;onNetwork(gets,networkBytes)
                }
                try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 20_000
                connection.readTimeout = 20_000
                connection.setRequestProperty("Accept-Encoding", "identity")
                connection.setRequestProperty("Range", "bytes=$start-$end")
                if (connection.responseCode != 206) throw IOException("R2 HTTP ${connection.responseCode}; no snapshot fallback")
                require(connection.getHeaderField("Content-Range") == "bytes $start-$end/$bytes") { "R2 Content-Range mismatch" }
                require(connection.contentLengthLong == end - start + 1) { "R2 Content-Length mismatch" }
                require(connection.getHeaderField("Content-Encoding") in listOf(null, "identity"))
                var invalidBody=false
                var written=0L
                FileOutputStream(partial, true).use { output ->
                    try {
                        connection.inputStream.use { input ->
                            val buffer = ByteArray(64 * 1024)
                            var remaining = end - start + 1
                            var stalls = 0
                            while (remaining > 0) {
                                if (canceled()) throw java.util.concurrent.CancellationException("R2 paused")
                                DownloadNetwork.check()
                                val n = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                                if (n < 0) throw java.io.EOFException("R2 interrupted; partial bytes retained")
                                if (n == 0) { require(++stalls <= 32); continue }
                                stalls = 0
                                require(available(parent) > n + 64L * 1024 * 1024) { "Insufficient R2 storage" }
                                output.write(buffer, 0, n)
                                digest.update(buffer,0,n)
                                written+=n
                                remaining -= n
                                progress(start + (end - start + 1 - remaining), bytes)
                            }
                            if(input.read()!=-1){
                                invalidBody=true
                                throw IllegalArgumentException("R2 oversized body")
                            }
                        }
                    } finally {
                        // Only publish a checkpoint after the bytes are durable.
                        // A malformed oversized range must never be checkpointed.
                        if(invalidBody){
                            output.channel.truncate(start)
                            output.fd.sync()
                            digest=hashPrefix()
                        }else{
                            output.fd.sync()
                            // If write() failed after a partial kernel write,
                            // retain only the bytes acknowledged by the digest.
                            if(partial.length()!=start+written){
                                require(partial.length()>=start+written){"R2 prefix unexpectedly shortened"}
                                output.channel.truncate(start+written)
                                output.fd.sync()
                            }
                            checkpointPrefix()
                        }
                    }
                }
                } finally { connection.disconnect(); DownloadNetwork.release(connection) }
                transientFailures=0
            } catch(e: IOException) {
                // Never retry TLS, authorization, unexpected HTTP or integrity errors.
                // Socket/EOF errors preserve the exact partial prefix and use a
                // NEW signed-content Range request with final SHA-256 validation.
                if(e is javax.net.ssl.SSLException ||
                    (e !is java.net.SocketException &&
                     e !is java.net.SocketTimeoutException &&
                     e !is java.io.EOFException) || transientFailures >= 3) throw e
                transientFailures++
                if(canceled())throw java.util.concurrent.CancellationException("R2 paused")
                DownloadNetwork.check()
                Thread.sleep(500L * transientFailures)
            }
        }
        require(partial.length() == bytes)
        if (VerifiedModuleDownload.sha(partial) != sha256) {
            Files.deleteIfExists(partial.toPath()) // Never promote invalid complete prefixes.
            clearCheckpoint()
            throw SecurityException("R2 SHA-256 mismatch; installation denied")
        }
        require(!target.exists() && !Files.isSymbolicLink(target.toPath()))
        Files.move(partial.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        RuntimeFileClone.sync(parent,true)
        clearCheckpoint()
        return target
        }
    }
}
