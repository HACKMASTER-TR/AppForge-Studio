pluginManagement {
    repositories {
        // R23: external Kotlin 2.4.10 BOM may be supplied only by CI, after
        // a pinned SHA-256 check in a disposable GitHub runner directory.
        val appforgeCIKotlinBomRepo = providers.gradleProperty("appforgeCIKotlinBomRepo").orNull
        if (appforgeCIKotlinBomRepo != null) {
            require(System.getenv("GITHUB_ACTIONS") == "true") { "CI-only Kotlin BOM repository" }
            val runnerTemp = java.io.File(requireNotNull(System.getenv("RUNNER_TEMP"))).canonicalFile.toPath()
            val bomRepo = java.io.File(appforgeCIKotlinBomRepo).canonicalFile.toPath()
            require(bomRepo.startsWith(runnerTemp) && bomRepo != runnerTemp) {
                "BOM repository must be under CI runner temporary storage"
            }
            maven {
                name = "appforgeCiPinnedKotlinGradleBom"
                url = uri(bomRepo.toFile())
                content {
                    includeModule("org.jetbrains.kotlin", "kotlin-gradle-plugins-bom")
                }
            }
        }
        // R32 CI only: plugin classpath dependencies missing on
        // the runner's default Maven routes. Fixed coordinates only.
        if (providers.gradleProperty("appforgeCIMavenGcs").orNull == "true") {
            require(
                System.getenv("GITHUB_ACTIONS") == "true" &&
                System.getenv("GITHUB_REPOSITORY") ==
                    "HACKMASTER-TR/AppForge-Studio"
            ) {
                "R32 Kotlin plugin mirror requires trusted GitHub CI"
            }
            maven {
                name = "appforgeR32CiKotlinPluginMirror"
                url = uri(
                    "https://maven-central.storage-download.googleapis.com/maven2/"
                )
                content {
                    includeVersionByRegex("org[.]jetbrains[.]kotlin", ".*", "2[.]4[.]10")
                    // The plugin marker has its own group, distinct from the implementation.
                    includeVersion("org.jetbrains.kotlin.plugin.compose", "org.jetbrains.kotlin.plugin.compose.gradle.plugin", "2.4.10")
                    // R543: exact failing classpath coordinate (Central HTTP 429).
                    includeVersion("org.apache.httpcomponents", "httpmime", "4.5.6")
                    // R547: httpmime inherits this exact parent POM; Central repeatedly returned HTTP 429.
                    includeVersion("org.apache.httpcomponents", "httpcomponents-client", "4.5.6")
                    // R547 v200: httpcomponents-client inherits this exact parent POM; Central returned HTTP 429.
                    includeVersion("org.apache.httpcomponents", "httpcomponents-parent", "10")
                    // R548: the same parent chain reaches Apache 18; CI Central
                    // returned HTTP 429 for this exact POM in all three attempts.
                    includeVersion("org.apache", "apache", "18")
                }
            }
        }
        google()
        // R548: opt-in full release mirror for APK and independent regression CI only.
        // Keep the pinned repositories and Google Maven ahead of this route;
        // retain Central as fallback. Never enable this in device builds.
        if (providers.gradleProperty("appforgeCIMavenGcsFull").orNull == "true") {
            require(
                System.getenv("GITHUB_ACTIONS") == "true" &&
                System.getenv("GITHUB_REPOSITORY") == "HACKMASTER-TR/AppForge-Studio" &&
                providers.gradleProperty("appforgeCIMavenGcs").orNull == "true"
            ) { "R548 full Maven mirror requires trusted GitHub CI" }
            maven {
                name = "appforgeR548CiCentralReleases"
                url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
                mavenContent { releasesOnly() }
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // CI-only Maven directory populated only after verifying JetBrains' SHA-256.
        // No production repository or dependency behavior is changed when absent.
        val appforgePinnedKotlinRepo = providers.gradleProperty("appforgePinnedKotlinCompilerRepo").orNull
        if (appforgePinnedKotlinRepo != null) {
            maven {
                name = "appforgeVerifiedKotlinCompiler"
                url = uri(appforgePinnedKotlinRepo)
                content {
                    includeModule("org.jetbrains.kotlin", "kotlin-compiler-embeddable")
                }
            }
        }
        // Opt-in CI mirror only: official Google Cloud Storage mirror of Maven Central.
        // Restricted to two groups that were unavailable in GitHub Actions.
        // This flag is NOT passed in device builds, Play, or regular Gradle use.
        if (providers.gradleProperty("appforgeCIMavenGcs").orNull == "true") {
            maven {
                name = "appforgeCIOnlyGcsMavenCentral"
                url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
                content {
                    includeGroup("com.google.zxing")
                    includeGroup("org.jetbrains.kotlinx")
                }
            }
        }
        google()
        // R548: opt-in full release mirror for APK and independent regression CI only.
        // Keep the pinned repositories and Google Maven ahead of this route;
        // retain Central as fallback. Never enable this in device builds.
        if (providers.gradleProperty("appforgeCIMavenGcsFull").orNull == "true") {
            require(
                System.getenv("GITHUB_ACTIONS") == "true" &&
                System.getenv("GITHUB_REPOSITORY") == "HACKMASTER-TR/AppForge-Studio" &&
                providers.gradleProperty("appforgeCIMavenGcs").orNull == "true"
            ) { "R548 full Maven mirror requires trusted GitHub CI" }
            maven {
                name = "appforgeR548CiCentralReleases"
                url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
                mavenContent { releasesOnly() }
            }
        }
        mavenCentral()
        maven(url = "https://jitpack.io")
    }
}
rootProject.name = "AppForgeStudio"
include(":app")
include(":html-apk-template")
include(":termux-terminal-emulator")
include(":termux-terminal-view")
