package com.appforge.studio.build

import android.content.Context
import com.appforge.studio.model.ProjectDraft
import com.appforge.studio.model.SourceMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal data class WindowsPortablePackageSpec(
    val appName: String,
    val appId: String,
    val versionName: String,
    val versionCode: Int,
    val siteRoot: File,
    val startPage: String
)

internal object WindowsPortableExePackager {

    private val PAYLOAD_MAGIC =
        "AFEXEP01".toByteArray(Charsets.US_ASCII)

    private val FOOTER_MAGIC =
        "APPFORGE-EXE-V1!".toByteArray(Charsets.US_ASCII)

    private const val MAX_MANIFEST_BYTES = 256 * 1024
    private const val MAX_SITE_BYTES = 500L * 1024L * 1024L
    private const val MAX_SITE_FILES = 10_000
    private const val MAX_PAYLOAD_BYTES = 512L * 1024L * 1024L
    private const val COPY_BUFFER = 1024 * 1024

    suspend fun createAcceptanceSmoke(
        context: Context,
        onProgress: (String) -> Unit = {}
    ): File =
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val work = File(
                appContext.cacheDir,
                "windows-exe-acceptance"
            )

            work.deleteRecursively()

            val site = File(work, "site").apply {
                mkdirs()
            }

            File(site, "index.html").writeText(
                """
                <!doctype html>
                <html lang="tr">
                <head>
                    <meta charset="utf-8">
                    <meta name="viewport" content="width=device-width,initial-scale=1">
                    <title>AppForge Windows Device Test</title>
                    <style>
                        body {
                            margin: 0;
                            min-height: 100vh;
                            display: grid;
                            place-items: center;
                            background: #07101f;
                            color: #f8fafc;
                            font-family: system-ui, sans-serif;
                        }
                        main { text-align: center; padding: 32px; }
                        h1 { color: #48c7ea; }
                    </style>
                </head>
                <body>
                    <main>
                        <h1>APPFORGE_WINDOWS_DEVICE_SMOKE_OK</h1>
                        <p>Bu EXE Android cihaz üzerinde çevrimdışı paketlendi.</p>
                    </main>
                </body>
                </html>
                """.trimIndent(),
                Charsets.UTF_8
            )

            val target = File(
                work,
                "AppForge-Windows-Device-Smoke.exe"
            )

            packageLocalSite(
                context = appContext,
                spec = WindowsPortablePackageSpec(
                    appName = "AppForge Windows Device Smoke",
                    appId = "com.appforge.windows.devicesmoke",
                    versionName = "1.0.0",
                    versionCode = 1,
                    siteRoot = site,
                    startPage = "index.html"
                ),
                target = target,
                onProgress = onProgress
            )

            target
        }

    suspend fun packageLocalSite(
        context: Context,
        spec: WindowsPortablePackageSpec,
        target: File,
        onProgress: (String) -> Unit = {}
    ): File =
        withContext(Dispatchers.IO) {
            validateSpec(spec)

            val host =
                WindowsPortableHostStore.requireVerifiedHost(
                    context.applicationContext
                )

            onProgress("Windows EXE • proje payload hazırlanıyor...")

            val temporaryRoot = File(
                context.cacheDir,
                "windows-exe-packager/${UUID.randomUUID()}"
            ).apply { mkdirs() }

            val projectZip = File(
                temporaryRoot,
                "project.zip"
            )

            var pendingPart:File?=null
            try {
                createProjectZip(
                    siteRoot = spec.siteRoot,
                    target = projectZip
                )

                val manifest = createManifest(spec)
                val manifestBytes =
                    manifest.toString().toByteArray(Charsets.UTF_8)

                require(
                    manifestBytes.size in 1..MAX_MANIFEST_BYTES
                ) {
                    "Windows EXE manifest boyutu geçersiz."
                }

                val payloadLength =
                    12L +
                        manifestBytes.size.toLong() +
                        projectZip.length()

                require(
                    payloadLength in 1..MAX_PAYLOAD_BYTES
                ) {
                    "Windows EXE payload'ı 512 MB sınırını aşıyor."
                }

                val parent =
                    target.parentFile
                        ?: error(
                            "Windows EXE hedef klasörü bulunamadı."
                        )

                parent.mkdirs()

                val part = R544AtomicOutput.createPart(target).also{pendingPart=it}

                onProgress(
                    "Windows EXE • doğrulanmış host kopyalanıyor..."
                )

                copyHost(
                    source = host,
                    target = part
                )

                require(
                    part.length() ==
                        WindowsPortableHostStore.HOST_BYTES
                ) {
                    "Windows Host kopyası beklenen boyutta değil."
                }

                onProgress(
                    "Windows EXE • AppForge proje payload'ı ekleniyor..."
                )

                appendPayload(
                    target = part,
                    manifest = manifestBytes,
                    projectZip = projectZip,
                    payloadLength = payloadLength
                )

                verifyPackagedExe(
                    file = part,
                    expectedPayloadLength = payloadLength
                )

                val publicationJob = currentCoroutineContext()
                R544AtomicOutput.publish(part,target) { publicationJob.ensureActive() }
                pendingPart=null

                require(
                    target.isFile &&
                        target.length() >
                            WindowsPortableHostStore.HOST_BYTES
                ) {
                    "Windows EXE çıktısı geçersiz."
                }

                onProgress(
                    "Windows EXE • cihaz-local paketleme tamamlandı."
                )

                target

            } finally {
                try {
                    pendingPart?.let{java.nio.file.Files.deleteIfExists(it.toPath())}
                } finally {
                    temporaryRoot.deleteRecursively()
                }
            }
        }


    suspend fun packageProject(
        context: Context,
        draft: ProjectDraft,
        siteRoot: File?,
        target: File,
        onProgress: (String) -> Unit = {}
    ): File =
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val local = draft.sourceMode == SourceMode.LOCAL
            val localSite = if (local) {
                siteRoot?.canonicalFile
                    ?: error("Windows LOCAL proje çıktısı bulunamadı.")
            } else null

            if (local) {
                require(
                    localSite?.isDirectory == true &&
                        File(localSite, "index.html").isFile
                ) { "Windows LOCAL proje index.html bulunamadı." }
            } else {
                require(
                    draft.webUrl.startsWith("https://", ignoreCase = true) ||
                    draft.webUrl.startsWith("http://", ignoreCase = true)
                ) {
                    "Windows URL modu HTTP veya HTTPS gerektirir."
                }
                if (draft.remoteBridgeAllowed) {
                    require(draft.webUrl.startsWith("https://", ignoreCase = true)) {
                        "Windows uzak Native Bridge yalnız HTTPS URL ile kullanılabilir."
                    }
                }
            }

            if(local)RustProjectPolicy.requireWebSite(draft,requireNotNull(siteRoot))

            require(draft.appName.trim().isNotBlank()) {
                "Windows uygulama adı gerekli."
            }
            require(Regex("""^[A-Za-z_]\w*(\.[A-Za-z_]\w*)+$""").matches(draft.packageName)) {
                "Windows app ID geçersiz."
            }

            val host = WindowsPortableHostStore.requireVerifiedHost(appContext)
            val temporaryRoot = File(
                appContext.cacheDir,
                "windows-project-packager/${UUID.randomUUID()}"
            ).apply { mkdirs() }
            var pendingPart:File?=null
            try {
            val projectZip = if (local) {
                File(temporaryRoot, "project.zip").also {
                    createProjectZip(localSite!!, it)
                    RustProjectPolicy.verifyWebArchive(draft,it)
                }
            } else null

                val manifest = createProjectManifest(
                    draft,
                    if (local) "index.html" else ""
                )
                val manifestBytes = manifest.toString().toByteArray(Charsets.UTF_8)
                require(manifestBytes.size in 1..MAX_MANIFEST_BYTES) {
                    "Windows EXE manifest boyutu geçersiz."
                }
                val payloadLength =
                    12L + manifestBytes.size.toLong() + (projectZip?.length() ?: 0L)
                require(payloadLength in 1..MAX_PAYLOAD_BYTES) {
                    "Windows EXE payload'ı 512 MB sınırını aşıyor."
                }

                val parent = target.parentFile
                    ?: error("Windows EXE hedef klasörü bulunamadı.")
                parent.mkdirs()
                val part = R544AtomicOutput.createPart(target).also{pendingPart=it}

                onProgress("Windows EXE • doğrulanmış host kopyalanıyor...")
                copyHost(host, part)
                require(part.length() == WindowsPortableHostStore.HOST_BYTES) {
                    "Windows Host kopyası beklenen boyutta değil."
                }
                if (!draft.iconUri.isNullOrBlank()) {
                    onProgress("Windows EXE • uygulama simgesi gömülüyor...")
                    val icons = WindowsPeIconPatcher.install(appContext, draft.iconUri!!, part)
                    require(icons > 0 && part.length() == WindowsPortableHostStore.HOST_BYTES) {
                        "Windows EXE özel ikonu doğrulanamadı."
                    }
                }

                onProgress("Windows EXE • gerçek proje payload'ı ekleniyor...")
                appendPayload(part, manifestBytes, projectZip, payloadLength)
                verifyPackagedExe(part, payloadLength)
                verifyRustFinalArtifact(draft,part)

                val publicationJob = currentCoroutineContext()
                R544AtomicOutput.publish(part,target) { publicationJob.ensureActive() }
                pendingPart=null
                require(
                    target.isFile &&
                        target.length() > WindowsPortableHostStore.HOST_BYTES
                ) { "Windows EXE çıktısı geçersiz." }

                onProgress("Windows EXE • gerçek proje cihaz üzerinde paketlendi.")
                target
            } finally {
                try {
                    pendingPart?.let{java.nio.file.Files.deleteIfExists(it.toPath())}
                } finally {
                    temporaryRoot.deleteRecursively()
                }
            }
        }

    private fun createProjectManifest(
        draft: ProjectDraft,
        startPage: String
    ): JSONObject {
        val local = draft.sourceMode == SourceMode.LOCAL
        return JSONObject()
            .put("format", "appforge-project")
            .put("formatVersion", 1)
            .put("producer", "AppForge Studio")
            .put("platform", "windows")
            .put("appName", draft.appName.trim())
            .put("appId", draft.packageName)
            .put("versionName", draft.versionName.ifBlank { "1.0.0" })
            .put("versionCode", draft.versionCode.coerceAtLeast(1))
            .put("sourceMode", if (local) "LOCAL" else "URL")
            .put("webUrl", if (local) "" else draft.webUrl)
            .put("projectRoot", if (local) "project.zip" else JSONObject.NULL)
            .put(
                "startPage",
                if (local) normalizeRelativePath(startPage) else ""
            )
            .put(
                "webView",
                JSONObject()
                    .put("javaScriptEnabled", draft.webJavaScriptEnabled)
                    .put("domStorageEnabled", draft.webDomStorageEnabled)
                    .put("zoomEnabled", draft.webZoomEnabled)
                    .put("wideViewPortEnabled", draft.webWideViewPortEnabled)
                    .put("overviewModeEnabled", draft.webOverviewModeEnabled)
                    .put("mediaAutoplayEnabled", draft.webMediaAutoplayEnabled)
                    .put("mixedContentAllowed", draft.webMixedContentAllowed)
            )
            .put(
                "nativeBridge",
                JSONObject().put("mediaPlayer", draft.mediaPlayerBridge)
            )
            .put(
                "conversion",
                JSONObject().put("apkToExe", true).put("exeToApk", true)
            )
            .put("createdBy", "AppForge Studio")
            .put("target", "windows-x64")
    }

    private fun validateSpec(
        spec: WindowsPortablePackageSpec
    ) {
        require(
            spec.appName.trim().isNotBlank() &&
                spec.appName.length <= 120
        ) {
            "Windows uygulama adı geçersiz."
        }

        require(
            Regex(
                """^[A-Za-z_]\w*(\.[A-Za-z_]\w*)+$"""
            ).matches(spec.appId)
        ) {
            "Windows app ID geçersiz."
        }

        require(spec.versionName.length <= 100) {
            "Windows sürüm adı geçersiz."
        }

        require(spec.versionCode > 0) {
            "Windows versionCode geçersiz."
        }

        val root = spec.siteRoot.canonicalFile

        require(root.isDirectory) {
            "Windows web proje klasörü bulunamadı."
        }

        val startPage =
            normalizeRelativePath(spec.startPage)

        val startFile =
            File(root, startPage).canonicalFile

        require(
            startFile.isFile &&
                isInside(root, startFile)
        ) {
            "Windows başlangıç sayfası geçersiz."
        }
    }

    private fun createManifest(
        spec: WindowsPortablePackageSpec
    ): JSONObject =
        JSONObject()
            .put("format", "appforge-project")
            .put("formatVersion", 1)
            .put("producer", "AppForge Studio")
            .put("platform", "windows")
            .put("appName", spec.appName.trim())
            .put("appId", spec.appId)
            .put("versionName", spec.versionName)
            .put("versionCode", spec.versionCode)
            .put("sourceMode", "LOCAL")
            .put("webUrl", "")
            .put("projectRoot", "project.zip")
            .put(
                "startPage",
                normalizeRelativePath(spec.startPage)
            )
            .put(
                "conversion",
                JSONObject()
                    .put("apkToExe", true)
                    .put("exeToApk", true)
            )
            .put("createdBy", "AppForge Studio")
            .put("target", "windows-x64")

    private fun createProjectZip(
        siteRoot: File,
        target: File
    ) {
        val root = siteRoot.canonicalFile

        require(root.isDirectory) {
            "Windows site klasörü bulunamadı."
        }

        target.parentFile?.mkdirs()

        var fileCount = 0
        var totalBytes = 0L

        ZipOutputStream(
            BufferedOutputStream(
                FileOutputStream(target),
                COPY_BUFFER
            )
        ).use { zip ->
            zip.setLevel(Deflater.NO_COMPRESSION)

            val rustSource=File(root,"Cargo.toml").isFile
            root.walkTopDown().onEnter{directory->directory==root || !(rustSource && directory.parentFile==root && directory.name in setOf("target",".git",".gradle","node_modules"))}.forEach { candidate ->
                if (!candidate.isFile) {
                    return@forEach
                }

                val canonical =
                    candidate.canonicalFile

                require(
                    isInside(root, canonical)
                ) {
                    "Windows proje dosyası site klasörü dışına çıkıyor."
                }

                fileCount += 1

                require(
                    fileCount <= MAX_SITE_FILES
                ) {
                    "Windows projesi 10000 dosya sınırını aşıyor."
                }

                val length = canonical.length()

                require(length >= 0L) {
                    "Windows proje dosya boyutu geçersiz."
                }

                totalBytes += length

                require(
                    totalBytes <= MAX_SITE_BYTES
                ) {
                    "Windows projesi 500 MB sınırını aşıyor."
                }

                val relative =
                    normalizeRelativePath(
                        candidate
                            .relativeTo(root)
                            .invariantSeparatorsPath
                    )

                val entry =
                    ZipEntry(relative).apply {
                        time = 0L
                    }

                zip.putNextEntry(entry)

                canonical
                    .inputStream()
                    .buffered(COPY_BUFFER)
                    .use { input ->
                        input.copyTo(
                            zip,
                            COPY_BUFFER
                        )
                    }

                zip.closeEntry()
            }
        }

        require(fileCount > 0) {
            "Windows proje klasörü boş."
        }

        require(
            target.isFile &&
                target.length() > 0L
        ) {
            "Windows project.zip oluşturulamadı."
        }
    }

    private suspend fun copyHost(
        source: File,
        target: File
    ) {
        val job=currentCoroutineContext()
        val digest=java.security.MessageDigest.getInstance("SHA-256")
        var copied=0L
        target.parentFile?.mkdirs()

        source
            .inputStream()
            .buffered(COPY_BUFFER)
            .use { input ->
                FileOutputStream(
                    target,
                    false
                ).use { output ->
                    val buffer=ByteArray(COPY_BUFFER)
                    while(true){
                        job.ensureActive()
                        val n=input.read(buffer)
                        if(n<0)break
                        require(n>0)
                        copied=Math.addExact(copied,n.toLong())
                        require(copied<=WindowsPortableHostStore.HOST_BYTES)
                        digest.update(buffer,0,n);output.write(buffer,0,n)
                    }
                    require(copied==WindowsPortableHostStore.HOST_BYTES &&
                        R525Digest.hex(digest.digest())==WindowsPortableHostStore.HOST_SHA256){"Windows host copy SHA-256 mismatch"}
                    output.fd.sync()
                }
            }
    }

    private fun appendPayload(
        target: File,
        manifest: ByteArray,
        projectZip: File?,
        payloadLength: Long
    ) {
        FileOutputStream(
            target,
            true
        ).use { raw ->
            val output =
                DataOutputStream(
                    BufferedOutputStream(
                        raw,
                        COPY_BUFFER
                    )
                )

            output.write(PAYLOAD_MAGIC)
            output.writeInt(manifest.size)
            output.write(manifest)

            projectZip
                ?.inputStream()
                ?.buffered(COPY_BUFFER)
                ?.use { input ->
                    input.copyTo(
                        output,
                        COPY_BUFFER
                    )
                }

            output.writeLong(payloadLength)
            output.write(FOOTER_MAGIC)
            output.flush()
            raw.fd.sync()
        }
    }

    /*
     * WINDOWS_PORTABLE_AUTHENTICODE_PAYLOAD_VERIFY_V1
     *
     * Unsigned Portable EXEs end with the AppForge payload footer.
     *
     * Authenticode-signed Portable EXEs instead end with a PE
     * WIN_CERTIFICATE table. IMAGE_DIRECTORY_ENTRY_SECURITY contains
     * the physical file offset of that table, so the AppForge footer
     * must be validated immediately before it, allowing only 0..7
     * zero alignment bytes.
     *
     * This mirrors windows-host/payload.cjs and prevents a build from
     * being marked successful when Authenticode itself is valid but the
     * embedded AppForge project can no longer be located at runtime.
     */
    internal fun verifyFinalArtifact(
        file: File
    ) {
        readVerifiedPayloadLength(
            file
        )
    }

    /** The shared footer/Authenticode boundary parser locates the final local
     * ZIP; bounded verification never writes project files or re-runs Rust. */
    internal fun verifyRustFinalArtifact(draft:ProjectDraft,file:File) {
        val payloadDraft=RustProjectPolicy.webPayloadDraft(draft)
        if(RustProjectPolicy.sourceRoot(payloadDraft)==null)return
        val length=readVerifiedPayloadLength(file)
        RandomAccessFile(file,"r").use{raf->
            val footer=portablePayloadFooterEnd(raf,portablePayloadLogicalEnd(raf))
            val start=footer-8L-FOOTER_MAGIC.size-length
            raf.seek(start+PAYLOAD_MAGIC.size)
            val manifest=raf.readInt();require(manifest in 1..MAX_MANIFEST_BYTES && length>12L+manifest)
            raf.seek(start+12L+manifest)
            val bytes=length-12L-manifest
            val parent=RecoveryPathAnchor.androidPlatformPath(requireNotNull(file.parentFile));RecoveryPathAnchor.check(parent)
            require(parent.usableSpace>bytes+1024*1024){"Rust Windows son payload doğrulaması için geçici disk alanı yetersiz"}
            val temporary=java.nio.file.Files.createTempFile(parent.toPath(),".rust-overlay-",".zip")
            try {
                java.nio.file.Files.newOutputStream(temporary).use{out->val buffer=ByteArray(65536);var left=bytes
                    while(left>0){val n=raf.read(buffer,0,minOf(left,buffer.size.toLong()).toInt());require(n>0){"Windows payload kesik"};out.write(buffer,0,n);left-=n}
                }
                RustProjectPolicy.verifyWebArchive(payloadDraft,temporary.toFile())
            }finally{java.nio.file.Files.deleteIfExists(temporary)}
        }
    }

    /** Verify the exact bounded local-site ZIP inside the portable payload.
     * The existing footer parser also handles an Authenticode boundary. */
    internal fun verifyWebPayload(file:File,proof:R542WebHandoff.Proof,checkpoint:()->Unit={}){
        val length=readVerifiedPayloadLength(file)
        RandomAccessFile(file,"r").use{raf->
            val footer=portablePayloadFooterEnd(raf,portablePayloadLogicalEnd(raf))
            val start=footer-8L-FOOTER_MAGIC.size-length
            raf.seek(start+PAYLOAD_MAGIC.size)
            val manifest=raf.readInt()
            require(manifest in 1..MAX_MANIFEST_BYTES && length>12L+manifest)
            raf.seek(start+12L+manifest)
            val bytes=length-12L-manifest
            require(bytes in 1..32L*1024*1024)
            val parent=RecoveryPathAnchor.androidPlatformPath(requireNotNull(file.parentFile));RecoveryPathAnchor.check(parent)
            val temporary=java.nio.file.Files.createTempFile(parent.toPath(),".r569-overlay-",".zip")
            try{
                java.nio.file.Files.newOutputStream(temporary).use{out->
                    val buffer=ByteArray(65536);var left=bytes
                    while(left>0){
                        checkpoint();val n=raf.read(buffer,0,minOf(left,buffer.size.toLong()).toInt())
                        require(n>0);out.write(buffer,0,n);left-=n
                    }
                }
                R542WebHandoff.verifyArchive(temporary.toFile(),"",proof,checkpoint)
            }finally{java.nio.file.Files.deleteIfExists(temporary)}
        }
    }

    private fun readVerifiedPayloadLength(
        file: File
    ): Long {
        require(
            file.isFile &&
                file.length() >
                    0L
        ) {
            "Windows Portable EXE bulunamadı."
        }

        RandomAccessFile(
            file,
            "r"
        ).use {
            raf ->

            require(
                raf.length() >
                    WindowsPortableHostStore.HOST_BYTES
            ) {
                "Windows EXE çıktısı host boyutunu aşmıyor."
            }

            raf.seek(
                0L
            )

            require(
                raf.read() ==
                    'M'.code &&
                    raf.read() ==
                        'Z'.code
            ) {
                "Windows EXE MZ başlığı geçersiz."
            }

            val logicalEnd =
                portablePayloadLogicalEnd(
                    raf
                )

            val footerEnd =
                portablePayloadFooterEnd(
                    raf =
                        raf,
                    logicalEnd =
                        logicalEnd
                )

            val footerBytes =
                8L +
                    FOOTER_MAGIC
                        .size
                        .toLong()

            require(
                footerEnd >
                    footerBytes
            ) {
                "Windows EXE footer eksik."
            }

            raf.seek(
                footerEnd -
                    footerBytes
            )

            val payloadLength =
                raf.readLong()

            require(
                payloadLength in
                    1L..MAX_PAYLOAD_BYTES
            ) {
                "Windows EXE payload uzunluğu geçersiz."
            }

            val footerMagic =
                ByteArray(
                    FOOTER_MAGIC.size
                )

            raf.readFully(
                footerMagic
            )

            require(
                footerMagic.contentEquals(
                    FOOTER_MAGIC
                )
            ) {
                "Windows EXE AppForge footer imzası geçersiz."
            }

            val payloadOffset =
                footerEnd -
                    footerBytes -
                    payloadLength

            require(
                payloadOffset >=
                    WindowsPortableHostStore.HOST_BYTES
            ) {
                "Windows EXE payload konumu geçersiz."
            }

            raf.seek(
                payloadOffset
            )

            val payloadMagic =
                ByteArray(
                    PAYLOAD_MAGIC.size
                )

            raf.readFully(
                payloadMagic
            )

            require(
                payloadMagic.contentEquals(
                    PAYLOAD_MAGIC
                )
            ) {
                "Windows EXE payload başlığı doğrulanamadı."
            }

            return payloadLength
        }
    }

    private fun portablePayloadLogicalEnd(
        raf: RandomAccessFile
    ): Long {
        val physicalEnd =
            raf.length()

        if (
            physicalEnd <
                64L
        ) {
            return physicalEnd
        }

        val peOffset =
            readUnsignedIntLe(
                raf =
                    raf,
                offset =
                    0x3cL
            )

        if (
            peOffset <=
                0L ||
            peOffset +
                24L >
                physicalEnd
        ) {
            return physicalEnd
        }

        raf.seek(
            peOffset
        )

        val signature =
            ByteArray(
                4
            )

        raf.readFully(
            signature
        )

        if (
            signature[0] !=
                0x50.toByte() ||
            signature[1] !=
                0x45.toByte() ||
            signature[2] !=
                0x00.toByte() ||
            signature[3] !=
                0x00.toByte()
        ) {
            return physicalEnd
        }

        val optionalHeaderSize =
            readUnsignedShortLe(
                raf =
                    raf,
                offset =
                    peOffset +
                        20L
            )

        val optionalHeaderOffset =
            peOffset +
                24L

        val optionalHeaderEnd =
            optionalHeaderOffset +
                optionalHeaderSize
                    .toLong()

        if (
            optionalHeaderSize <
                2 ||
            optionalHeaderEnd >
                physicalEnd
        ) {
            return physicalEnd
        }

        val optionalMagic =
            readUnsignedShortLe(
                raf =
                    raf,
                offset =
                    optionalHeaderOffset
            )

        val dataDirectoryOffset =
            when (
                optionalMagic
            ) {
                0x020b ->
                    112

                0x010b ->
                    96

                else ->
                    return physicalEnd
            }

        /*
         * IMAGE_DIRECTORY_ENTRY_SECURITY = 4.
         * Unlike other PE data directories, VirtualAddress is a
         * physical file offset.
         */
        val securityDirectoryOffset =
            optionalHeaderOffset +
                dataDirectoryOffset
                    .toLong() +
                4L *
                    8L

        if (
            securityDirectoryOffset +
                8L >
                optionalHeaderEnd
        ) {
            return physicalEnd
        }

        val certificateOffset =
            readUnsignedIntLe(
                raf =
                    raf,
                offset =
                    securityDirectoryOffset
            )

        val certificateSize =
            readUnsignedIntLe(
                raf =
                    raf,
                offset =
                    securityDirectoryOffset +
                        4L
            )

        if (
            certificateOffset ==
                0L &&
            certificateSize ==
                0L
        ) {
            return physicalEnd
        }

        require(
            certificateOffset >
                0L &&
                certificateSize >
                    0L &&
                certificateOffset <=
                    physicalEnd &&
                certificateSize <=
                    physicalEnd -
                        certificateOffset
        ) {
            "Windows Authenticode sertifika tablosu geçersiz."
        }

        return certificateOffset
    }

    private fun portablePayloadFooterEnd(
        raf: RandomAccessFile,
        logicalEnd: Long
    ): Long {
        val physicalEnd =
            raf.length()

        val authenticodePresent =
            logicalEnd <
                physicalEnd

        val maxPadding =
            if (
                authenticodePresent
            ) {
                7
            } else {
                0
            }

        for (
            padding in
            0..maxPadding
        ) {
            val footerEnd =
                logicalEnd -
                    padding
                        .toLong()

            if (
                footerEnd <
                    FOOTER_MAGIC
                        .size
                        .toLong()
            ) {
                continue
            }

            if (
                padding >
                    0
            ) {
                raf.seek(
                    footerEnd
                )

                var alignmentValid =
                    true

                repeat(
                    padding
                ) {
                    if (
                        raf.read() !=
                            0
                    ) {
                        alignmentValid =
                            false
                    }
                }

                if (
                    !alignmentValid
                ) {
                    continue
                }
            }

            raf.seek(
                footerEnd -
                    FOOTER_MAGIC
                        .size
                        .toLong()
            )

            val candidate =
                ByteArray(
                    FOOTER_MAGIC.size
                )

            raf.readFully(
                candidate
            )

            if (
                candidate.contentEquals(
                    FOOTER_MAGIC
                )
            ) {
                return footerEnd
            }
        }

        error(
            "AppForge Windows payload imzası bulunamadı."
        )
    }

    private fun readUnsignedShortLe(
        raf: RandomAccessFile,
        offset: Long
    ): Int {
        raf.seek(
            offset
        )

        val b0 =
            raf.read()

        val b1 =
            raf.read()

        require(
            b0 >=
                0 &&
                b1 >=
                    0
        ) {
            "Windows PE başlığı beklenmedik biçimde sona erdi."
        }

        return b0 or
            (
                b1 shl
                    8
            )
    }

    private fun readUnsignedIntLe(
        raf: RandomAccessFile,
        offset: Long
    ): Long {
        raf.seek(
            offset
        )

        val b0 =
            raf.read()

        val b1 =
            raf.read()

        val b2 =
            raf.read()

        val b3 =
            raf.read()

        require(
            b0 >=
                0 &&
                b1 >=
                    0 &&
                b2 >=
                    0 &&
                b3 >=
                    0
        ) {
            "Windows PE başlığı beklenmedik biçimde sona erdi."
        }

        return (
            b0.toLong() or
                (
                    b1.toLong() shl
                        8
                ) or
                (
                    b2.toLong() shl
                        16
                ) or
                (
                    b3.toLong() shl
                        24
                )
            ) and
            0xffffffffL
    }

    private fun verifyPackagedExe(
        file: File,
        expectedPayloadLength: Long
    ) {
        val payloadLength =
            readVerifiedPayloadLength(
                file
            )

        require(
            payloadLength ==
                expectedPayloadLength
        ) {
            "Windows EXE payload uzunluğu doğrulanamadı."
        }
    }

    private fun normalizeRelativePath(
        value: String
    ): String {
        val normalized =
            value
                .replace('\\', '/')
                .trim()

        require(
            normalized.isNotBlank() &&
                !normalized.startsWith("/") &&
                !Regex(
                    """^[A-Za-z]:"""
                ).containsMatchIn(normalized)
        ) {
            "Windows proje yolu geçersiz."
        }

        val parts =
            normalized
                .split('/')
                .filter { it.isNotBlank() }

        require(
            parts.isNotEmpty() &&
                parts.none {
                    it == "." ||
                        it == ".."
                }
        ) {
            "Windows proje path traversal engellendi."
        }

        return parts.joinToString("/")
    }

    private fun isInside(
        root: File,
        file: File
    ): Boolean {
        val rootPath = root.canonicalPath
        val filePath = file.canonicalPath

        return filePath == rootPath ||
            filePath.startsWith(
                rootPath +
                    File.separator
            )
    }
}
