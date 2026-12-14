package com.appforge.studio.io

import java.io.File
import org.json.JSONObject

data class ProjectTechnologyInfo(
    val id: String,
    val label: String,
    val buildEngine: String,
    val buildReady: Boolean,
    val reason: String
)

object ProjectTechnologyDetector {

    private const val MAX_DEPTH = 20
    private const val MAX_FILES = 5_000

    private val ignoredTrees=setOf(".git","node_modules",".gradle","target",".venv","venv","__pycache__")
    /** Bounded and no-follow. A partial scan cannot prove a build-ready route. */
    internal fun scan(root:File):List<File>{
        val result=ArrayList<File>()
        val nf=java.nio.file.LinkOption.NOFOLLOW_LINKS
        require(java.nio.file.Files.isDirectory(root.toPath(),nf))
        require(!java.nio.file.Files.isSymbolicLink(root.toPath()))
        var entries=0
        java.nio.file.Files.walkFileTree(root.toPath(),emptySet<java.nio.file.FileVisitOption>(),MAX_DEPTH,
            object:java.nio.file.SimpleFileVisitor<java.nio.file.Path>(){
                override fun preVisitDirectory(dir:java.nio.file.Path,attrs:java.nio.file.attribute.BasicFileAttributes):java.nio.file.FileVisitResult{
                    require(++entries<=MAX_FILES*4){"R570_DISCOVERY_ENTRY_LIMIT"}
                    if(dir!=root.toPath() && dir.fileName.toString() in ignoredTrees)return java.nio.file.FileVisitResult.SKIP_SUBTREE
                    return java.nio.file.FileVisitResult.CONTINUE
                }
                override fun visitFile(file:java.nio.file.Path,attrs:java.nio.file.attribute.BasicFileAttributes):java.nio.file.FileVisitResult{
                    require(++entries<=MAX_FILES*4){"R570_DISCOVERY_ENTRY_LIMIT"}
                    require(!attrs.isDirectory || file.fileName.toString() in ignoredTrees){"R570_DISCOVERY_DEPTH_LIMIT"}
                    if(attrs.isRegularFile){
                        require(result.size<MAX_FILES){"R570_DISCOVERY_FILE_LIMIT"}
                        result.add(file.toFile())
                    }
                    return java.nio.file.FileVisitResult.CONTINUE
                }
            })
        return result.sortedBy{it.relativeTo(root).invariantSeparatorsPath}
    }

    private fun text(file: File?): String =
        if (
            file == null ||
            !java.nio.file.Files.isRegularFile(file.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS) ||
            file.length() > 2L * 1024L * 1024L
        ) {
            ""
        } else {
            runCatching {
                file.readText(Charsets.UTF_8)
            }.getOrDefault("")
        }

    private fun validPdfIdentity(root: File): Boolean = runCatching {
        require(root.isDirectory && !java.nio.file.Files.isSymbolicLink(root.toPath()))
        val marker = File(root, "appforge-pdf.sha256")
        val document = File(root, "appforge-document.pdf")
        require(!java.nio.file.Files.isSymbolicLink(marker.toPath()) && marker.isFile && marker.length() == 64L)
        require(!java.nio.file.Files.isSymbolicLink(document.toPath()) && document.isFile && document.length() in 5..32L * 1024 * 1024)
        val sha = java.security.MessageDigest.getInstance("SHA-256")
        document.inputStream().use { input ->
            val buffer = ByteArray(8192)
            var total = 0L
            while (true) {
                val count = input.read(buffer); if (count < 0) break
                total += count; require(total <= 32L * 1024 * 1024)
                sha.update(buffer, 0, count)
            }
        }
        marker.readText() == sha.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }.getOrDefault(false)

    fun detect(root: File): ProjectTechnologyInfo {
        if (!java.nio.file.Files.isDirectory(root.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return unknown("Proje klasörü bulunamadı.")
        }

        if (File(root, "appforge-pdf.sha256").exists()) {
            return if (validPdfIdentity(root))
                ProjectTechnologyInfo("pdf", "PDF / Çevrimdışı okuyucu", "webview-static", true,
                    "Gömülü PDF normal Android motorunda açılır; SDK/JDK/Gradle gerektirir.")
            else unknown("PDF proje bütünlüğü geçersiz; belgeyi yeniden içe aktarın.")
        }

        // Explicit local Rust consumer bindings precede heuristic language scans.
        // Discovery is not a build/READY receipt and never executes Cargo.
        val windowsRust=File(root,"appforge-rust-windows.json")
        if(File(root,"Cargo.toml").isFile && windowsRust.exists()) {
            val binding=if(!java.nio.file.Files.isSymbolicLink(windowsRust.toPath()) && windowsRust.length() in 1..4096)runCatching{JSONObject(windowsRust.readText())}.getOrNull()else null
            if(binding?.optInt("schema")==2 && binding.optString("target")=="x86_64-pc-windows-gnu" && binding.optString("library").matches(Regex("[A-Za-z0-9_-]{1,64}\\.dll")) && binding.optString("export").matches(Regex("[A-Za-z_][A-Za-z0-9_]{0,127}")))
                return ProjectTechnologyInfo("rust-windows-library","Rust / Windows DLL","windows-native",false,"DLL kitaplığı bulundu. Rust hazırlık kartından derleyip dosyayı dışa aktarın; EXE gibi çalıştırılamaz.")
            if(binding==null || binding.optInt("schema")!=1 || binding.optString("target")!="x86_64-pc-windows-gnu" || !binding.optString("executable").matches(Regex("[A-Za-z0-9_-]{1,64}\\.exe")))return unknown("Rust Windows bağlama bildirimi geçersiz; motor değiştirilmedi.")
            return ProjectTechnologyInfo("rust-windows-native","Rust / Windows Native","windows-native",false,"Açık Cargo Windows EXE hedefi bulundu. Rust hedefi ve MinGW linker ayrı doğrulanmalı; fiziksel Windows kabulü yapılmadı.")
        }

        val universalManifest =
            File(
                root,
                "appforge.universal.json"
            )

        if (java.nio.file.Files.exists(universalManifest.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            val manifest = runCatching{
                require(java.nio.file.Files.isRegularFile(universalManifest.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS) &&
                    universalManifest.length() in 1..2L*1024L*1024L)
                JSONObject(universalManifest.readText(Charsets.UTF_8))
            }.getOrNull()

            if (
                manifest?.optString(
                    "format"
                ) != "appforge-universal" ||
                manifest.optInt(
                    "formatVersion",
                    0
                ) != 1
            ) {
                return unknown(
                    "appforge.universal.json biçimi geçersiz."
                )
            }

            val targets =
                manifest.optJSONObject(
                    "targets"
                )

            val androidRoot =
                targets
                    ?.optJSONObject(
                        "android"
                    )
                    ?.optString(
                        "root",
                        ""
                    )
                    .orEmpty()
                    .trim()

            val windowsRoot =
                targets
                    ?.optJSONObject(
                        "windows"
                    )
                    ?.optString(
                        "root",
                        ""
                    )
                    .orEmpty()
                    .trim()

            if (
                androidRoot.isBlank() ||
                windowsRoot.isBlank()
            ) {
                return unknown(
                    "Universal proje Android ve Windows hedef köklerini tanımlamalı."
                )
            }

            return ProjectTechnologyInfo(
                id =
                    "appforge-universal",
                label =
                    "AppForge Universal • Android + Windows",
                buildEngine =
                    "universal-cross-platform",
                buildReady =
                    true,
                reason =
                    "appforge.universal.json bulundu; Android native ve Windows Portable EXE hedefleri tek proje içinde tanımlı."
            )
        }


        val all = runCatching{scan(root)}.getOrElse{return unknown("Proje taraması güvenli biçimde tamamlanamadı.")}
        val byName = all.groupBy { it.name.lowercase() }

        fun first(name: String): File? =
            byName[name.lowercase()]?.let{matches->matches.firstOrNull{it.parentFile==root}?:matches.firstOrNull()}

        fun has(name: String): Boolean =
            first(name) != null

        fun relative(file: File): String =
            file.relativeTo(root)
                .invariantSeparatorsPath
                .lowercase()

        fun hasPath(suffix: String): Boolean =
            all.any {
                relative(it).endsWith(suffix.lowercase())
            }

        fun hasExt(vararg ext: String): Boolean {
            val accepted = ext.map { it.lowercase() }.toSet()
            return all.any {
                it.extension.lowercase() in accepted
            }
        }

        val packageJson =
            text(first("package.json")).lowercase()

        val pubspec =
            text(first("pubspec.yaml")).lowercase()

        val pyproject =
            text(first("pyproject.toml")).lowercase()

        val composer =
            text(first("composer.json")).lowercase()

        val packageJsonCompact =
            packageJson.replace(
                Regex("\\s+"),
                ""
            )

        val nextConfig =
            listOf(
                "next.config.js",
                "next.config.mjs",
                "next.config.cjs",
                "next.config.ts"
            )
                .asSequence()
                .mapNotNull { first(it) }
                .map { text(it).lowercase() }
                .firstOrNull()
                .orEmpty()

        val nextConfigCompact =
            nextConfig.replace(
                Regex("\\s+"),
                ""
            )

        val csproj =
            all.firstOrNull {
                it.extension.equals("csproj", true)
            }

        val csprojText =
            text(csproj).lowercase()

        if (
            hasPath("projectsettings/projectversion.txt") &&
            all.any {
                val p = relative(it)
                p.startsWith("assets/") ||
                    p.contains("/assets/")
            }
        ) {
            return ProjectTechnologyInfo(
                id = "unity",
                label = "Unity / C#",
                buildEngine = "unity-android",
                buildReady = false,
                reason = "ProjectSettings/ProjectVersion.txt ve Assets klasörü bulundu."
            )
        }

        if (
            has("pubspec.yaml") &&
            (
                hasPath("lib/main.dart") ||
                pubspec.contains("flutter:")
            )
        ) {
            return ProjectTechnologyInfo(
                id = "flutter",
                label = "Flutter / Dart",
                buildEngine = "flutter",
                buildReady = true,
                reason = "pubspec.yaml ve Flutter proje yapısı bulundu."
            )
        }

        if (
            (
                has("settings.gradle") ||
                has("settings.gradle.kts")
            ) &&
            hasPath("app/src/main/androidmanifest.xml")
        ) {
            val kotlin =
                all.any {
                    val path = relative(it)

                    path.startsWith("app/src/") &&
                        path.endsWith(".kt") &&
                        !path.startsWith("app/src/test/") &&
                        !path.startsWith("app/src/androidtest/")
                }

            return ProjectTechnologyInfo(
                id = if (kotlin) "android-kotlin" else "android-java",
                label = if (kotlin) "Android / Kotlin" else "Android / Java",
                buildEngine = "android-gradle",
                buildReady = true,
                reason = "Android Gradle projesi ve AndroidManifest.xml bulundu."
            )
        }

        if (packageJson.contains("\"expo\"")) {
            fun dependencySpec(name: String): String =
                Regex("\\\"${Regex.escape(name.lowercase())}\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"")
                    .find(packageJson)?.groupValues?.getOrNull(1).orEmpty()

            fun hasMajorMinor(spec: String, major: Int, minor: Int): Boolean =
                Regex("(?<!\\d)$major\\.$minor(?:\\.|[^\\d]|$)")
                    .containsMatchIn(spec)

            val expoSpec = dependencySpec("expo")
            val reactNativeSpec = dependencySpec("react-native")
            val acceptedExpo =
                hasMajorMinor(expoSpec, 54, 0) &&
                    hasMajorMinor(reactNativeSpec, 0, 81)

            return ProjectTechnologyInfo(
                id = "expo",
                label = "Expo / React Native",
                buildEngine = "expo",
                buildReady = acceptedExpo,
                reason = if (acceptedExpo && File(root,"Cargo.toml").isFile && File(root,"appforge-rust-jsi.json").isFile) {
                    "Expo SDK 54 / React Native 0.81 kaynak ailesi uyumlu. Rust JSI ayrıca hazırlanmalı; bu bağlamanın fiziksel kabulü yapılmadı."
                } else if (acceptedExpo) {
                    "Expo SDK 54 / React Native 0.81 cihaz-local APK+AAB yolu fiziksel kabulü geçti."
                } else {
                    "Expo bulundu; READY cihaz yolu yalnız Expo SDK 54 / React Native 0.81 sürüm ailesi için doğrulandı."
                }
            )
        }

        if (packageJson.contains("\"react-native\"")) {
            return ProjectTechnologyInfo(
                id = "react-native",
                label = "React Native",
                buildEngine = "react-native",
                buildReady = false,
                reason = "package.json içinde react-native bulundu. Algılama build kabulü değildir; cihaz-local native toolchain henüz fiziksel olarak doğrulanmadı."
            )
        }

        if (
            csproj != null &&
            (
                csprojText.contains("<usemaui>true</usemaui>") ||
                csprojText.contains("microsoft.maui")
            )
        ) {
            val hasNet10AndroidTarget =
                csprojText.contains("net10.0-android")

            return ProjectTechnologyInfo(
                id = "dotnet-maui",
                label = ".NET MAUI / C#",
                buildEngine = "dotnet-maui-android",
                buildReady = hasNet10AndroidTarget,
                reason =
                    if (hasNet10AndroidTarget) {
                        ".NET MAUI ve net10.0-android hedefi bulundu."
                    } else {
                        ".NET MAUI bulundu. İlk canlı Android motoru net10.0-android hedefini destekliyor."
                    }
            )
        }

        if (
            csproj != null &&
            csprojText.contains("net10.0-android")
        ) {
            return ProjectTechnologyInfo(
                id = "dotnet-android",
                label = ".NET Android / C#",
                buildEngine = "dotnet-android",
                buildReady = true,
                reason = "MAUI olmayan net10.0-android projesi bulundu. dotnet restore + publish Android motoru destekleniyor."
            )
        }

        if (
            csproj != null &&
            (
                csprojText.contains("<usewpf>true</usewpf>") ||
                csprojText.contains("<usewindowsforms>true</usewindowsforms>") ||
                csprojText.contains("-windows")
            )
        ) {
            return ProjectTechnologyInfo(
                id = "dotnet-windows",
                label = ".NET Windows / C#",
                buildEngine = "unknown",
                buildReady = false,
                reason = "WPF/WinForms/Windows hedefli .NET proje doğrudan Android uygulamasına dönüştürülemez."
            )
        }

        if (csproj != null) {
            return ProjectTechnologyInfo(
                id = "dotnet-csharp",
                label = ".NET / C#",
                buildEngine = "unknown",
                buildReady = false,
                reason = ".NET proje bulundu ancak Android uyumlu net10.0-android hedefi yok."
            )
        }

        if (has("manage.py")) {
            return ProjectTechnologyInfo(
                id = "python-django",
                label = "Python / Django",
                buildEngine = "python-android",
                buildReady = true,
                reason = "Django projesi bulundu. Chaquopy loopback WSGI + WebView Android runtime destekleniyor."
            )
        }

        if (
            (
                has("requirements.txt") ||
                has("pyproject.toml") ||
                has("setup.py")
            ) &&
            (
                all.any {
                    it.name.equals("app.py", true) ||
                    it.name.equals("main.py", true)
                } &&
                (
                    pyproject.contains("flask") ||
                    all.filter {
                        it.extension.equals("py", true)
                    }.take(30).any {
                        text(it).lowercase().contains("from flask") ||
                            text(it).lowercase().contains("import flask")
                    }
                )
            )
        ) {
            return ProjectTechnologyInfo(
                id = "python-flask",
                label = "Python / Flask",
                buildEngine = "python-android",
                buildReady = true,
                reason = "Flask projesi bulundu. Chaquopy loopback WSGI + WebView Android runtime destekleniyor."
            )
        }

        if (
            has("requirements.txt") ||
            has("pyproject.toml") ||
            has("setup.py") ||
            hasExt("py")
        ) {
            val hasPythonEntry =
                all.any {
                    it.name.equals(
                        "main.py",
                        true
                    ) ||
                    it.name.equals(
                        "app.py",
                        true
                    )
                }

            return ProjectTechnologyInfo(
                id = "python",
                label = "Python",
                buildEngine = "python-android",
                buildReady = hasPythonEntry,
                reason =
                    if (
                        hasPythonEntry
                    ) {
                        "Python kaynakları ve main.py/app.py giriş dosyası bulundu."
                    } else {
                        "Python projesi bulundu ancak main.py veya app.py giriş dosyası yok."
                    }
            )
        }

        if (packageJson.contains("\"next\"")) {
            val hasStaticExport =
                nextConfigCompact.contains(
                    "output:\"export\""
                ) ||
                    nextConfigCompact.contains(
                        "output:'export'"
                    ) ||
                    packageJsonCompact.contains(
                        "\"staticexport\":true"
                    )

            return ProjectTechnologyInfo(
                id = "nextjs",
                label = "Next.js / React",
                buildEngine = "node-web",
                buildReady = hasStaticExport,
                reason =
                    if (hasStaticExport) {
                        "Next.js static export yapılandırması bulundu."
                    } else {
                        "Next.js SSR olabilir. Android WebView build için output: 'export' gerekli."
                    }
            )
        }

        if (packageJson.contains("\"nuxt\"")) {
            val hasGenerateScript =
                packageJsonCompact.contains(
                    "\"generate\":\"nuxtgenerate"
                ) ||
                    packageJsonCompact.contains(
                        "\"generate\":\"nuxigenerate"
                    ) ||
                    packageJsonCompact.contains(
                        "\"build:static\":\"nuxtgenerate"
                    ) ||
                    packageJsonCompact.contains(
                        "\"build:static\":\"nuxigenerate"
                    )

            return ProjectTechnologyInfo(
                id = "nuxt",
                label = "Nuxt / Vue",
                buildEngine = "node-web",
                buildReady = hasGenerateScript,
                reason =
                    if (hasGenerateScript) {
                        "Nuxt static generate scripti bulundu."
                    } else {
                        "Nuxt SSR olabilir. Android WebView build için nuxt/nuxi generate scripti gerekli."
                    }
            )
        }

        if (packageJson.contains("\"@angular/core\"")) {
            return ProjectTechnologyInfo(
                id = "angular",
                label = "Angular / TypeScript",
                buildEngine = "node-web",
                buildReady = true,
                reason = "package.json içinde Angular bulundu."
            )
        }

        if (packageJson.contains("\"svelte\"")) {
            return ProjectTechnologyInfo(
                id = "svelte",
                label = "Svelte / TypeScript",
                buildEngine = "node-web",
                buildReady = true,
                reason = "package.json içinde Svelte bulundu."
            )
        }

        if (packageJson.contains("\"vue\"")) {
            return ProjectTechnologyInfo(
                id = "vue",
                label = "Vue / TypeScript-JavaScript",
                buildEngine = "node-web",
                buildReady = true,
                reason = "package.json içinde Vue bulundu."
            )
        }

        if (packageJson.contains("\"react\"")) {
            return ProjectTechnologyInfo(
                id = "react",
                label = "React / TypeScript-JavaScript",
                buildEngine = "node-web",
                buildReady = true,
                reason = "package.json içinde React bulundu."
            )
        }

        if (
            packageJson.contains("\"vite\"") ||
            has("vite.config.js") ||
            has("vite.config.ts")
        ) {
            return ProjectTechnologyInfo(
                id = "vite",
                label = "Vite / Web",
                buildEngine = "node-web",
                buildReady = true,
                reason = "Vite yapılandırması bulundu."
            )
        }

        if (
            composer.contains(
                "laravel/framework"
            )
        ) {
            val hasRemoteContract =
                has(
                    "appforge.remote.json"
                )

            return ProjectTechnologyInfo(
                id = "laravel",
                label = "Laravel / PHP",
                buildEngine = "remote-backend",
                buildReady = hasRemoteContract,
                reason =
                    if (hasRemoteContract) {
                        "Laravel ve AppForge HTTPS remote backend kontratı bulundu."
                    } else {
                        "Laravel backend algılandı; appforge.remote.json ile önceden deploy edilmiş HTTPS backend gerekli."
                    }
            )
        }

        if (
            has("composer.json") ||
            hasExt("php")
        ) {
            val hasRemoteContract =
                has(
                    "appforge.remote.json"
                )

            return ProjectTechnologyInfo(
                id = "php",
                label = "PHP",
                buildEngine = "remote-backend",
                buildReady = hasRemoteContract,
                reason =
                    if (hasRemoteContract) {
                        "PHP remote backend kontratı bulundu. Server public HTTPS backendUrl doğrulamasından sonra WebView Android build yapılabilir."
                    } else {
                        "PHP Android içinde doğrudan çalıştırılmaz. appforge.remote.json ile önceden deploy edilmiş HTTPS backend URL'i gerekli."
                    }
            )
        }

        if (
            has("cmakelists.txt") ||
            hasExt("c", "cc", "cpp", "cxx", "h", "hpp")
        ) {
            val hasAppForgeNativeEntry =
                all.any {
                    it.name.lowercase() in setOf(
                        "appforge_main.c",
                        "appforge_main.cc",
                        "appforge_main.cpp",
                        "appforge_main.cxx"
                    )
                }

            return ProjectTechnologyInfo(
                id = "cpp",
                label = "C / C++",
                buildEngine = "android-ndk",
                buildReady = hasAppForgeNativeEntry,
                reason =
                    if (hasAppForgeNativeEntry) {
                        "C/C++ kaynakları ve appforge_main giriş dosyası bulundu."
                    } else {
                        "C/C++ projesi bulundu. Android build için appforge_main.c/cpp giriş kontratı gerekli."
                    }
            )
        }

        if (
            has("package.json") &&
            has("index.html")
        ) {
            val hasTypeScript =
                hasExt(
                    "ts",
                    "tsx"
                )

            return ProjectTechnologyInfo(
                id =
                    if (
                        hasTypeScript
                    ) {
                        "typescript-web"
                    } else {
                        "npm-web"
                    },
                label =
                    if (
                        hasTypeScript
                    ) {
                        "TypeScript / JavaScript Web"
                    } else {
                        "JavaScript / npm Web"
                    },
                buildEngine = "node-web",
                buildReady = true,
                reason = "package.json ve index.html bulundu."
            )
        }

        if (has("package.json")) {
            val hasRemoteContract =
                has(
                    "appforge.remote.json"
                )

            return ProjectTechnologyInfo(
                id = "nodejs",
                label = "Node.js / JavaScript-TypeScript",
                buildEngine =
                    if (hasRemoteContract) {
                        "remote-backend"
                    } else {
                        "node-web"
                    },
                buildReady = hasRemoteContract,
                reason =
                    if (hasRemoteContract) {
                        "Node.js remote backend kontratı bulundu. Server public HTTPS backendUrl doğrulamasından sonra WebView Android build yapılabilir."
                    } else {
                        "package.json bulundu; bunun web mi backend mi olduğu kesin değil. Backend için appforge.remote.json gerekli."
                    }
            )
        }

        if (
            has("index.html") ||
            hasExt(
                "html",
                "htm"
            )
        ) {
            return ProjectTechnologyInfo(
                id = "web-static",
                label = "HTML / CSS / JavaScript",
                buildEngine = "webview-static",
                buildReady = true,
                reason =
                    if (
                        has("index.html")
                    ) {
                        "index.html bulundu."
                    } else {
                        "HTML başlangıç sayfası bulundu; AppForge bunu index.html olarak hazırlayacak."
                    }
            )
        }


        // Universal Language Support: framework/language detection.
        // Tanıma ve gerçek build kabiliyeti ayrı tutulur.
        if (
            packageJson.contains("\"@capacitor/") ||
            packageJson.contains("\"@ionic/")
        ) {
            return ProjectTechnologyInfo(
                id = "capacitor-ionic",
                label = "Ionic / Capacitor",
                buildEngine = "node-web",
                buildReady = true,
                reason = "Ionic/Capacitor web projesi bulundu; web çıktısı Android kabuğunda hazırlanabilir."
            )
        }

        if (packageJson.contains("cordova")) {
            return ProjectTechnologyInfo(
                id = "cordova",
                label = "Apache Cordova",
                buildEngine = "node-web",
                buildReady = true,
                reason = "Cordova tabanlı web proje yapısı bulundu."
            )
        }

        if (packageJson.contains("electron")) {
            return ProjectTechnologyInfo(
                id = "electron",
                label = "Electron / JavaScript",
                buildEngine = "unknown",
                buildReady = false,
                reason = "Electron masaüstü projesi algılandı; doğrudan Android APK motoru değildir."
            )
        }

        if (
            packageJson.contains("@nestjs/") ||
            packageJson.contains("\"express\"")
        ) {
            val hasRemoteContract =
                has("appforge.remote.json")

            return ProjectTechnologyInfo(
                id =
                    if (packageJson.contains("@nestjs/")) {
                        "nestjs"
                    } else {
                        "express"
                    },
                label =
                    if (packageJson.contains("@nestjs/")) {
                        "NestJS / Node.js"
                    } else {
                        "Express / Node.js"
                    },
                buildEngine = "remote-backend",
                buildReady = hasRemoteContract,
                reason =
                    if (hasRemoteContract) {
                        "Node backend ve AppForge HTTPS remote kontratı bulundu."
                    } else {
                        "Backend proje algılandı; mobil istemci için appforge.remote.json HTTPS kontratı gerekli."
                    }
            )
        }

        if (
            has("cargo.toml") ||
            hasExt("rs")
        ) {
            return ProjectTechnologyInfo(
                id = "rust",
                label = "Rust",
                buildEngine = "unknown",
                buildReady = false,
                reason = "Rust kaynakları bulundu. Yerel WASM için HTML/Node; JNI, PyO3, JSI veya Windows için açık tüketici bildirimi gerekir. Hedef/linker doğrulanmadan motor seçilmez."
            )
        }

        if (
            has("go.mod") ||
            hasExt("go")
        ) {
            val hasRemoteContract =
                has("appforge.remote.json")

            return ProjectTechnologyInfo(
                id = "go",
                label = "Go",
                buildEngine = "remote-backend",
                buildReady = hasRemoteContract,
                reason =
                    if (hasRemoteContract) {
                        "Go backend ve HTTPS remote kontratı bulundu."
                    } else {
                        "Go projesi algılandı; backend ise appforge.remote.json ile HTTPS endpoint gerekli."
                    }
            )
        }

        if (
            has("gemfile") ||
            hasExt("rb")
        ) {
            val hasRemoteContract =
                has("appforge.remote.json")

            return ProjectTechnologyInfo(
                id = "ruby",
                label = "Ruby",
                buildEngine = "remote-backend",
                buildReady = hasRemoteContract,
                reason =
                    if (hasRemoteContract) {
                        "Ruby backend ve HTTPS remote kontratı bulundu."
                    } else {
                        "Ruby/Rails projesi algılandı; mobil istemci için HTTPS backend kontratı gerekli."
                    }
            )
        }

        if (hasExt("swift")) {
            return ProjectTechnologyInfo(
                id = "swift",
                label = "Swift",
                buildEngine = "unknown",
                buildReady = false,
                reason = "Swift kaynakları algılandı. iOS/macOS hedefi doğrudan Android APK'ya çevrilmez."
            )
        }

        if (
            hasExt("m", "mm") &&
            !hasExt("c", "cc", "cpp", "cxx")
        ) {
            return ProjectTechnologyInfo(
                id = "objective-c",
                label = "Objective-C",
                buildEngine = "unknown",
                buildReady = false,
                reason = "Objective-C/iOS kaynakları algılandı; doğrudan Android APK motoru değildir."
            )
        }

        if (hasExt("lua")) {
            return ProjectTechnologyInfo(
                id = "lua",
                label = "Lua",
                buildEngine = "unknown",
                buildReady = false,
                reason = "Lua kaynakları algılandı; çalışacağı runtime/framework ayrıca belirlenmeli."
            )
        }

        if (
            hasExt("sh", "bash", "zsh", "ps1")
        ) {
            return ProjectTechnologyInfo(
                id = "script",
                label = "Shell / PowerShell",
                buildEngine = "unknown",
                buildReady = false,
                reason = "Otomasyon/script projesi algılandı; tek başına Android uygulama projesi değildir."
            )
        }

        return unknown("Bilinen proje imzası bulunamadı.")
    }

    fun unknown(
        reason: String = "Proje türü bilinmiyor."
    ): ProjectTechnologyInfo =
        ProjectTechnologyInfo(
            id = "unknown",
            label = "Bilinmeyen proje",
            buildEngine = "unknown",
            buildReady = false,
            reason = reason
        )
}
