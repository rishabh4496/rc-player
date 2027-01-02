import java.util.Properties
import java.net.URL
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val ncnnArchive = layout.buildDirectory.file("downloads/ncnn-20261020-android-vulkan-shared.zip")
val ncnnSdkRoot = layout.buildDirectory.dir("ncnn-sdk/ncnn-20261020-android-vulkan-shared")
val ncnnRuntimeJniLibs = layout.buildDirectory.dir("generated/ncnn-jniLibs")
val prepareNcnnAndroidSdk by tasks.registering {
    outputs.dir(ncnnSdkRoot)
    outputs.dir(ncnnRuntimeJniLibs)
    doLast {
        val archive = ncnnArchive.get().asFile
        val sdkRoot = ncnnSdkRoot.get().asFile
        val expectedSha256 = "1b01048590564bae1c3d2d2a2b37ff101d50ad86c2cd2dc862bce7087905444d"
        val expectedUrl = "https://github.com/Tencent/ncnn/releases/download/20261020/ncnn-20261020-android-vulkan-shared.zip"
        if (!archive.isFile) {
            archive.parentFile.mkdirs()
            // Timeouts so a stalled server fails the build instead of hanging it, and a temporary
            // name so an interrupted download is never mistaken for the archive.
            val partial = archive.resolveSibling(archive.name + ".part")
            val connection = URL(expectedUrl).openConnection().apply {
                connectTimeout = 30_000
                readTimeout = 60_000
            }
            connection.getInputStream().use { input ->
                partial.outputStream().use { output -> input.copyTo(output) }
            }
            if (!partial.renameTo(archive)) throw GradleException("Could not save the NCNN SDK archive")
        }
        val digest = MessageDigest.getInstance("SHA-256")
        archive.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
        if (actualSha256 != expectedSha256) {
            archive.delete()
            throw GradleException("NCNN SDK SHA-256 verification failed")
        }
        if (listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64").any { abi ->
                !sdkRoot.resolve("$abi/lib/cmake/ncnn/ncnnConfig.cmake").isFile
            }
        ) {
            project.copy {
                from(zipTree(archive))
                into(layout.buildDirectory.dir("ncnn-sdk").get().asFile)
            }
        }
        listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64").forEach { abi ->
            val source = sdkRoot.resolve("$abi/lib/libncnn.so")
            check(source.isFile) { "NCNN runtime library not found for $abi" }
            val target = ncnnRuntimeJniLibs.get().dir(abi).file("libncnn.so").asFile
            target.parentFile.mkdirs()
            source.copyTo(target, overwrite = true)
        }
    }
}

// FFmpeg is built from its release archive for the formats Android cannot play. The build
// directory lives under the Gradle home because FFmpeg's build does not accept paths with spaces.
val ffmpegVersion = "9.0.1"
val ffmpegSha256 = "cf38e0e28c7e5605942c4a77755349b0145804a397af37eb1fb4c77cb237f635"
val ffmpegScript = rootProject.file("ffmpeg/build-ffmpeg.sh")
val ffmpegNdk = "30.0.16248370"
val ffmpegAbis = listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
val ffmpegKey = MessageDigest.getInstance("SHA-256")
    .digest((ffmpegVersion + ffmpegNdk + ffmpegScript.readText().replace("\r", "")).toByteArray())
    .take(8).joinToString("") { "%02x".format(it) }
val ffmpegHome = gradle.gradleUserHomeDir.resolve("rcplayer-ffmpeg")
val ffmpegRoot = ffmpegHome.resolve("$ffmpegVersion-$ffmpegKey")
val prepareFfmpeg by tasks.registering {
    val done = ffmpegRoot.resolve("done")
    val sdk = providers.provider { android.sdkDirectory }
    outputs.upToDateWhen { done.isFile }
    doLast {
        if (done.isFile) return@doLast
        val archive = ffmpegHome.resolve("ffmpeg-$ffmpegVersion.tar.xz")
        if (!archive.isFile) {
            ffmpegHome.mkdirs()
            val partial = archive.resolveSibling(archive.name + ".part")
            val connection = URL("https://ffmpeg.org/releases/ffmpeg-$ffmpegVersion.tar.xz").openConnection().apply {
                connectTimeout = 30_000
                readTimeout = 60_000
            }
            connection.getInputStream().use { input -> partial.outputStream().use { input.copyTo(it) } }
            if (!partial.renameTo(archive)) throw GradleException("Could not save the FFmpeg archive")
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(archive.readBytes())
            .joinToString("") { "%02x".format(it) }
        if (digest != ffmpegSha256) {
            archive.delete()
            throw GradleException("FFmpeg SHA-256 verification failed")
        }
        val windows = System.getProperty("os.name").startsWith("Windows")
        // Windows has its own bash.exe that starts WSL, so Git's is named explicitly.
        val bash = providers.environmentVariable("RC_BASH").orNull
            ?: if (windows) "C:/Program Files/Git/bin/bash.exe" else "bash"
        if (windows && !file(bash).isFile) {
            throw GradleException("Building FFmpeg needs Git for Windows, or set RC_BASH to a bash.exe")
        }
        val source = ffmpegHome.resolve("ffmpeg-$ffmpegVersion")
        source.deleteRecursively()
        val log = ffmpegHome.resolve("build.log")
        // Java garbles quotation marks in arguments on Windows, so the commands use none and
        // rely on the working directory.
        fun run(vararg command: String) {
            val process = ProcessBuilder(*command)
                .directory(ffmpegHome)
                .redirectErrorStream(true)
                .redirectOutput(log)
                .apply { environment()["CHERE_INVOKING"] = "1" }
                .start()
            if (process.waitFor() != 0) {
                throw GradleException(
                    "FFmpeg build failed, see $log\n" + log.readLines().takeLast(25).joinToString("\n"),
                )
            }
        }
        fun slashed(file: File) = file.absolutePath.replace('\\', '/')
        // A relative name keeps tar from reading "C:" as a remote host.
        run(bash, "-lc", "tar -xf ffmpeg-$ffmpegVersion.tar.xz")
        run(
            bash, "-l", slashed(ffmpegScript), slashed(source),
            slashed(sdk.get().resolve("ndk/$ffmpegNdk")), slashed(ffmpegRoot), *ffmpegAbis.toTypedArray(),
        )
        source.deleteRecursively()
        done.writeText(ffmpegKey)
    }
}

android {
    namespace = "com.rcplayer.app"
    compileSdk = 36
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "com.rcplayer.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 29
        versionName = "0.8.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
        }

        externalNativeBuild {
            cmake {
                arguments += "-DNCNN_SDK_ROOT=${ncnnSdkRoot.get().asFile.absolutePath}"
                arguments += "-DFFMPEG_ROOT=${ffmpegRoot.absolutePath.replace('\\', '/')}"
                cppFlags += "-std=c++17"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    sourceSets.getByName("main").jniLibs.srcDir(ncnnRuntimeJniLibs)
    sourceSets.getByName("main").jniLibs.srcDir(ffmpegRoot.resolve("lib"))

    val keystorePropsFile = rootProject.file("keystore.properties")
    val keystoreProps = Properties().apply {
        if (keystorePropsFile.isFile) {
            keystorePropsFile.inputStream().use(::load)
        }
    }

    signingConfigs {
        create("release") {
            val storePath = keystoreProps.getProperty("storeFile") ?: System.getenv("RC_KEYSTORE_PATH")
            if (!storePath.isNullOrBlank()) {
                storeFile = rootProject.file(storePath)
                storePassword = keystoreProps.getProperty("storePassword") ?: System.getenv("RC_KEYSTORE_PASSWORD")
                keyAlias = keystoreProps.getProperty("keyAlias") ?: System.getenv("RC_KEY_ALIAS")
                keyPassword = keystoreProps.getProperty("keyPassword") ?: System.getenv("RC_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            if (providers.gradleProperty("sideBySideDebug").orNull == "true") {
                applicationIdSuffix = ".audit"
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            val releaseConfig = signingConfigs.getByName("release")
            if (releaseConfig.storeFile != null) {
                signingConfig = releaseConfig
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*"
            )
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

tasks.configureEach {
    if (name.startsWith("configureCMake") || name.startsWith("buildCMake")) dependsOn(prepareNcnnAndroidSdk, prepareFfmpeg)
    if (name.startsWith("merge") && name.endsWith("JniLibFolders")) dependsOn(prepareNcnnAndroidSdk, prepareFfmpeg)
}

composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose_compiler_config.conf"))
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.window)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.datasource)
    implementation(libs.androidx.media3.effect)
    implementation(libs.androidx.media3.session)
    implementation(libs.universal.chardet)
    implementation(libs.coil.compose)
    implementation(libs.coil.video)
    // Coil reads web images only with a network module; TMDB posters need it.
    implementation(libs.coil.network)

    implementation(libs.smbj)
    implementation(libs.dcerpc) // lists a server's shares (SRVSVC)
    implementation(libs.commons.net)
    implementation(libs.jsch)
    implementation(libs.bouncycastle.bcprov)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.security.crypto)
    implementation(libs.kotlinx.coroutines.android)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    // Local unit tests use the real org.json implementation instead of Android's mockable stubs.
    testImplementation("org.json:json:20240303")
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
