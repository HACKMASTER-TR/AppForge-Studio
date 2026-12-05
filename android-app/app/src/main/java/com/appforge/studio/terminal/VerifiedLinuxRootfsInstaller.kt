package com.appforge.studio.terminal

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.File
import java.net.URI
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.coroutineContext

internal enum class LinuxInstallStage {
    PREPARING,
    DOWNLOADING,
    VERIFYING,
    EXTRACTING,
    FINALIZING,
    COMPLETE
}

internal data class LinuxInstallProgress(
    val stage: LinuxInstallStage,
    val completedBytes: Long = 0L,
    val totalBytes: Long? = null,
    val detail: String,
    val transfer:com.appforge.studio.build.ModuleProgress?=null
) {
    val percent: Int?
        get() =
            totalBytes
                ?.takeIf { it > 0L }
                ?.let {
                    ((completedBytes * 100L) / it)
                        .coerceIn(0L, 100L)
                        .toInt()
                }
}

internal class VerifiedLinuxRootfsInstaller(
    context: Context
) {
    private val appContext =
        context.applicationContext

    suspend fun install(
        manifest: LinuxRootfsManifest,
        layout: LinuxRuntimeLayout,
        onProgress: (LinuxInstallProgress) -> Unit = {}
    ) = installInternal(manifest,layout,null,onProgress)

    /** Candidate install uses only the supplied, already verified canonical archive. */
    internal suspend fun installFromVerifiedCache(
        manifest:LinuxRootfsManifest,layout:LinuxRuntimeLayout,source:File,
        onProgress:(LinuxInstallProgress)->Unit={}
    ) = installInternal(manifest,layout,source,onProgress)

    private suspend fun installInternal(
        manifest:LinuxRootfsManifest,layout:LinuxRuntimeLayout,localArchive:File?,
        onProgress:(LinuxInstallProgress)->Unit
    ) =
        withContext(Dispatchers.IO) {
            require(
                manifest.distribution ==
                    layout.distribution &&
                    manifest.architecture ==
                    layout.architecture
            ) {
                "Rootfs manifesti runtime düzeniyle eşleşmiyor."
            }

            onProgress(
                LinuxInstallProgress(
                    stage = LinuxInstallStage.PREPARING,
                    detail = "Güvenli Linux kurulum alanı hazırlanıyor."
                )
            )

            layout.runtimeDirectory.mkdirs()
            com.appforge.studio.build.RuntimeMutationLock.acquire(layout.runtimeDirectory).use { mutation ->
            RootfsActivationTransaction(layout.rootfsDirectory,layout.restoreDirectory,layout.metadataFile,heldLease=mutation).recover()
            layout.stagingDirectory.mkdirs()
            layout.restoreDirectory.mkdirs()
            require(layout.stagingDirectory.listFiles()?.isEmpty()==true){"Önceki rootfs staging içeriği korunuyor; yeni kurulum öncesi inceleme gerekli."}
            require(layout.restoreDirectory.listFiles()?.none{it.isDirectory}==true){"Geri alma rootfs kopyası korunuyor; yeni değiştirme engellendi."}
            val required=com.appforge.studio.build.RuntimeStorageBudget.RESERVE + manifest.maxArchiveBytes*2 + 6L*1024*1024*1024
            require(layout.runtimeDirectory.usableSpace>required){"Rootfs genişleme rezervi için yeterli alan yok; mevcut ortam ve cache korunur."}

            val transaction =
                File(
                    layout.stagingDirectory,
                    "install-${UUID.randomUUID()}"
                )

            val archive =
                File(
                    transaction,
                    manifest.archiveFileName
                )

            val extractedRootfs =
                File(
                    transaction,
                    "rootfs"
                )

            transaction.mkdirs()

            try {
                val installJob=coroutineContext[kotlinx.coroutines.Job]
                if(localArchive!=null) {
                    val expected=com.appforge.studio.build.R249RootfsCache.canonical(appContext.noBackupFilesDir,manifest.archiveSha256)
                    require(localArchive.absoluteFile==expected.absoluteFile)
                    com.appforge.studio.build.R540ArchivePrefetch.requirePinned(localArchive,manifest.archiveSha256,maxBytes=manifest.maxArchiveBytes)
                    localArchive.inputStream().use{input->archive.outputStream().use{input.copyTo(it)}}
                } else downloadVerifiedSource(
                    manifest = manifest,
                    target = archive,
                    cache = com.appforge.studio.build.R249RootfsCache.compact(
                        appContext.noBackupFilesDir,manifest.archiveSha256,manifest.maxArchiveBytes,
                        canceled={installJob?.ensureActive()}
                    ).file,
                    onProgress = onProgress
                )

                coroutineContext.ensureActive()

                onProgress(
                    LinuxInstallProgress(
                        stage = LinuxInstallStage.VERIFYING,
                        completedBytes = archive.length(),
                        totalBytes = archive.length(),
                        detail = "Ubuntu Base SHA-256 doğrulanıyor."
                    )
                )

                check(
                    LinuxRuntimeIntegrity.matches(
                        archive,
                        manifest.archiveSha256
                    )
                ) {
                    "Rootfs SHA-256 doğrulaması başarısız. Kurulum iptal edildi."
                }

                coroutineContext.ensureActive()

                onProgress(
                    LinuxInstallProgress(
                        stage = LinuxInstallStage.EXTRACTING,
                        detail = "Doğrulanmış rootfs izole alana çıkarılıyor."
                    )
                )

                LinuxTarGzExtractor.extract(
                    archive = archive,
                    destination = extractedRootfs
                ) {
                    coroutineContext.ensureActive()
                }

                validateRootfs(
                    extractedRootfs,
                    manifest.distribution
                )

                coroutineContext.ensureActive()

                onProgress(
                    LinuxInstallProgress(
                        stage = LinuxInstallStage.FINALIZING,
                        detail = "Rootfs etkinleştiriliyor ve metadata yazılıyor."
                    )
                )

                activateRootfs(
                    layout = layout,
                    stagedRootfs = extractedRootfs,
                    manifest = manifest,
                    mutation = mutation
                )

                onProgress(
                    LinuxInstallProgress(
                        stage = LinuxInstallStage.COMPLETE,
                        completedBytes = archive.length(),
                        totalBytes = archive.length(),
                        detail = "Rootfs kuruldu ve SHA-256 ile doğrulandı."
                    )
                )
            } finally {
                transaction.deleteRecursively()
            }
            }
        }

    /** Only explicit R540 preparation may acquire this immutable rootfs input.
     * Unlike legacy cache compaction, this never removes or moves retained archives. */
    internal fun prepareVerifiedCache(manifest:LinuxRootfsManifest,
        canceled:()->Boolean,progress:(com.appforge.studio.build.ModuleProgress)->Unit):File {
        val source=validateSourceUri(manifest.sourceUri)
        val cache=com.appforge.studio.build.R249RootfsCache.canonical(appContext.noBackupFilesDir,manifest.archiveSha256)
        if(!Files.exists(cache.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            com.appforge.studio.build.VerifiedModuleDownload.download(
                source.toString(),manifest.archiveSha256,cache,
                com.appforge.studio.build.OfflineModuleId.LINUX_RUNTIME,"r540-rootfs-${UUID.randomUUID()}",
                canceled=canceled,
                open={com.appforge.studio.build.DownloadNetwork.open(it).let{c->(c as HttpsURLConnection).apply{instanceFollowRedirects=false}}},
                progress=progress,maxBytes=manifest.maxArchiveBytes)
        }
        com.appforge.studio.build.R540ArchivePrefetch.requirePinned(cache,manifest.archiveSha256,maxBytes=manifest.maxArchiveBytes)
        return cache
    }

    private suspend fun downloadVerifiedSource(
        manifest:LinuxRootfsManifest,target:File,cache:File,onProgress:(LinuxInstallProgress)->Unit
    ) {
        val source=validateSourceUri(manifest.sourceUri)
        val operationJob=coroutineContext[kotlinx.coroutines.Job]
        com.appforge.studio.build.VerifiedModuleDownload.download(
            source.toString(),manifest.archiveSha256,cache,
            com.appforge.studio.build.OfflineModuleId.LINUX_RUNTIME,"rootfs-${java.util.UUID.randomUUID()}",
            canceled={operationJob?.isActive==false},
            open={com.appforge.studio.build.DownloadNetwork.open(it).let{c->(c as HttpsURLConnection).apply{instanceFollowRedirects = false}}},
            progress={e->onProgress(LinuxInstallProgress(
                when(e.phase){com.appforge.studio.build.ModulePhase.VERIFYING->LinuxInstallStage.VERIFYING;com.appforge.studio.build.ModulePhase.DOWNLOADING->LinuxInstallStage.DOWNLOADING;else->LinuxInstallStage.PREPARING},
                e.bytesDownloaded,e.bytesTotal,"SHA-256 sabit rootfs arşivi; güvenli devam ve son bütünlük doğrulaması",e))},
            maxBytes=manifest.maxArchiveBytes
        )
        coroutineContext.ensureActive()
        check(cache.length()<=manifest.maxArchiveBytes && LinuxRuntimeIntegrity.matches(cache,manifest.archiveSha256))
        target.parentFile?.mkdirs()
        cache.inputStream().use{input->target.outputStream().use{input.copyTo(it)}}
    }

    private fun validateSourceUri(uri: URI): URI {
        require(
            uri.scheme.equals(
                "https",
                ignoreCase = true
            ) &&
                uri.host
                    ?.lowercase() in
                    LinuxRootfsManifest.TRUSTED_ROOTFS_HOSTS &&
                uri.userInfo == null &&
                uri.query == null &&
                uri.fragment == null
        ) {
            "Rootfs kaynağı güvenilir HTTPS izin listesinde değil."
        }

        return uri
    }

    private fun validateRootfs(
        rootfs: File,
        distribution: LinuxDistribution
    ) {
        check(rootfs.isDirectory) {
            "Çıkarılan rootfs bulunamadı."
        }

        for (required in REQUIRED_ROOTFS_PATHS) {
            check(
                File(
                    rootfs,
                    required
                ).exists()
            ) {
                "Rootfs eksik: /$required"
            }
        }

        val osRelease =
            File(
                rootfs,
                "etc/os-release"
            )
                .takeIf {
                    it.isFile &&
                        it.length() <=
                        MAX_OS_RELEASE_BYTES
                }
                ?.readText(Charsets.UTF_8)
                .orEmpty()

        val expectedId =
            "ID=${distribution.id}"

        check(
            osRelease
                .lineSequence()
                .map { it.trim() }
                .any {
                    it.equals(
                        expectedId,
                        ignoreCase = true
                    ) ||
                        it.equals(
                            "ID=\"${distribution.id}\"",
                            ignoreCase = true
                        )
                }
        ) {
            "Rootfs dağıtım kimliği manifest ile eşleşmiyor."
        }
    }

    private fun activateRootfs(
        layout: LinuxRuntimeLayout,
        stagedRootfs: File,
        manifest: LinuxRootfsManifest,
        mutation:com.appforge.studio.build.RuntimeMutationLock.Lease
    ) {
        RootfsActivationTransaction(layout.rootfsDirectory,layout.restoreDirectory,layout.metadataFile,heldLease=mutation).activate(stagedRootfs,writeMetadata={
            LinuxRootfsMetadataCodec.write(layout.metadataFile,LinuxRootfsMetadata(
                distribution=manifest.distribution,architecture=manifest.architecture,release=manifest.release,archiveSha256=manifest.archiveSha256))
        })
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS =
            20_000

        private const val READ_TIMEOUT_MS =
            30_000

        private const val DOWNLOAD_BUFFER_BYTES =
            64 * 1024

        private const val MAX_OS_RELEASE_BYTES =
            64L * 1024L

        private const val MAX_RESTORE_POINTS =
            1

        private val REQUIRED_ROOTFS_PATHS =
            listOf(
                "etc",
                "usr",
                "bin",
                "etc/os-release"
            )
    }
}

internal object LinuxTarGzExtractor {
    private const val MAX_ENTRY_COUNT =
        250_000

    private const val MAX_TOTAL_EXTRACTED_BYTES =
        6L * 1024L * 1024L * 1024L

    private const val MAX_SINGLE_FILE_BYTES =
        1024L * 1024L * 1024L

    private const val UNIX_EXECUTE_BITS =
        73 // 0111

    private const val UNIX_WRITE_BITS =
        146 // 0222

    private const val UNIX_READ_BITS =
        292 // 0444

    fun extract(
        archive: File,
        destination: File,
        cancellationCheck: () -> Unit = {}
    ) {
        require(
            archive.isFile &&
                archive.canRead()
        ) {
            "Rootfs arşivi okunamıyor."
        }

        if (destination.exists()) {
            destination.deleteRecursively()
        }

        check(destination.mkdirs()) {
            "Rootfs çıkarma klasörü oluşturulamadı."
        }

        data class HardLinkRequest(
            val target: File,
            val linkName: String,
            val mode: Int
        )

        val hardLinks =
            mutableListOf<HardLinkRequest>()

        var entryCount = 0
        var totalExtracted = 0L

        archive.inputStream().buffered().use { fileInput ->
            GzipCompressorInputStream(fileInput).use { gzip ->
                TarArchiveInputStream(gzip).use { tar ->
                    while (true) {
                        cancellationCheck()

                        val entry =
                            tar.nextTarEntry
                                ?: break

                        entryCount += 1

                        check(
                            entryCount <=
                                MAX_ENTRY_COUNT
                        ) {
                            "Rootfs arşivi aşırı sayıda dosya içeriyor."
                        }

                        val target =
                            safeTarget(
                                destination,
                                entry.name
                            )

                        ensureNoSymlinkParents(
                            destination,
                            target.parentFile
                        )

                        when {
                            entry.isDirectory -> {
                                check(
                                    target.exists() ||
                                        target.mkdirs()
                                ) {
                                    "Rootfs klasörü oluşturulamadı: ${entry.name}"
                                }

                                applyMode(
                                    target,
                                    entry.mode
                                )
                            }

                            entry.isSymbolicLink -> {
                                target.parentFile?.mkdirs()
                                Files.deleteIfExists(
                                    target.toPath()
                                )
                                Files.createSymbolicLink(
                                    target.toPath(),
                                    Paths.get(
                                        entry.linkName
                                    )
                                )
                            }

                            entry.isLink -> {
                                hardLinks +=
                                    HardLinkRequest(
                                        target = target,
                                        linkName = entry.linkName,
                                        mode = entry.mode
                                    )
                            }

                            entry.isFile -> {
                                check(
                                    entry.size in
                                        0L..MAX_SINGLE_FILE_BYTES
                                ) {
                                    "Rootfs dosyası izin verilen boyutu aşıyor: ${entry.name}"
                                }

                                totalExtracted +=
                                    entry.size

                                check(
                                    totalExtracted <=
                                        MAX_TOTAL_EXTRACTED_BYTES
                                ) {
                                    "Rootfs çıkarma boyutu güvenlik sınırını aşıyor."
                                }

                                target.parentFile?.mkdirs()

                                target.outputStream()
                                    .buffered()
                                    .use { output ->
                                        copyEntry(
                                            tar,
                                            output,
                                            cancellationCheck
                                        )
                                    }

                                applyMode(
                                    target,
                                    entry.mode
                                )
                            }

                            else -> {
                                // Device/FIFO entries are intentionally not
                                // materialized. PRoot later supplies safe binds.
                            }
                        }
                    }
                }
            }
        }

        val unresolvedHardLinks =
            hardLinks.toMutableList()

        while (unresolvedHardLinks.isNotEmpty()) {
            cancellationCheck()

            var resolvedThisPass =
                0

            val iterator =
                unresolvedHardLinks.iterator()

            while (iterator.hasNext()) {
                cancellationCheck()

                val request =
                    iterator.next()

                val target =
                    request.target

                val source =
                    safeTarget(
                        destination,
                        request.linkName
                    )

                ensureNoSymlinkParents(
                    destination,
                    target.parentFile
                )

                if (!source.exists()) {
                    continue
                }

                check(
                    source.isFile &&
                        !Files.isSymbolicLink(
                            source.toPath()
                        )
                ) {
                    "Rootfs hard-link kaynağı güvenli bir dosya değil."
                }

                target.parentFile?.mkdirs()
                Files.deleteIfExists(
                    target.toPath()
                )

                val linked =
                    runCatching {
                        Files.createLink(
                            target.toPath(),
                            source.toPath()
                        )
                        true
                    }.getOrDefault(false)

                if (!linked) {
                    val copyBytes =
                        source.length()

                    check(
                        copyBytes in
                            0L..MAX_SINGLE_FILE_BYTES &&
                            totalExtracted <=
                                MAX_TOTAL_EXTRACTED_BYTES -
                                    copyBytes
                    ) {
                        "Rootfs hard-link kopyalama sınırı aşıldı."
                    }

                    Files.copy(
                        source.toPath(),
                        target.toPath(),
                        StandardCopyOption.REPLACE_EXISTING
                    )

                    totalExtracted +=
                        copyBytes
                }

                applyMode(
                    target,
                    request.mode
                )

                iterator.remove()
                resolvedThisPass += 1
            }

            check(resolvedThisPass > 0) {
                val unresolved =
                    unresolvedHardLinks
                        .firstOrNull()
                        ?.linkName
                        .orEmpty()

                "Rootfs hard-link zinciri çözümlenemedi: $unresolved"
            }
        }
    }

    private fun safeTarget(
        root: File,
        rawName: String
    ): File {
        val clean =
            rawName
                .replace('\\', '/')
                .removePrefix("./")
                .trimStart('/')

        require(
            clean.isNotBlank() &&
                '\u0000' !in clean &&
                clean.length <= 4_096
        ) {
            "Rootfs arşiv yolu geçersiz."
        }

        val rootPath =
            root.toPath()
                .toAbsolutePath()
                .normalize()

        val targetPath =
            rootPath
                .resolve(clean)
                .normalize()

        require(
            targetPath.startsWith(
                rootPath
            ) &&
                targetPath != rootPath
        ) {
            "Rootfs arşivinde path traversal engellendi."
        }

        return targetPath.toFile()
    }

    private fun ensureNoSymlinkParents(
        root: File,
        parent: File?
    ) {
        if (parent == null) {
            return
        }

        val rootPath =
            root.toPath()
                .toAbsolutePath()
                .normalize()

        val parentPath =
            parent.toPath()
                .toAbsolutePath()
                .normalize()

        require(
            parentPath.startsWith(
                rootPath
            )
        ) {
            "Rootfs hedefi güvenli alan dışında."
        }

        var cursor = rootPath

        for (part in rootPath.relativize(parentPath)) {
            cursor = cursor.resolve(part)

            require(
                !Files.isSymbolicLink(cursor)
            ) {
                "Rootfs arşivinde symlink üzerinden yazma engellendi."
            }
        }
    }

    private fun copyEntry(
        input: TarArchiveInputStream,
        output: java.io.OutputStream,
        cancellationCheck: () -> Unit
    ) {
        val buffer =
            ByteArray(64 * 1024)

        while (true) {
            cancellationCheck()

            val count =
                input.read(buffer)

            if (count < 0) {
                break
            }

            if (count > 0) {
                output.write(
                    buffer,
                    0,
                    count
                )
            }
        }
    }

    private fun applyMode(
        file: File,
        mode: Int
    ) {
        file.setReadable(
            mode and UNIX_READ_BITS != 0,
            false
        )
        file.setWritable(
            mode and UNIX_WRITE_BITS != 0,
            false
        )
        file.setExecutable(
            mode and UNIX_EXECUTE_BITS != 0,
            false
        )
    }
}
