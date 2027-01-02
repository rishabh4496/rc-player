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

android {
    namespace = "com.rcplayer.app"
    compileSdk = 36
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "com.rcplayer.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 27
        versionName = "0.7.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
        }

        externalNativeBuild {
            cmake {
                arguments += "-DNCNN_SDK_ROOT=${ncnnSdkRoot.get().asFile.absolutePath}"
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
    if (name.startsWith("configureCMake")) dependsOn(prepareNcnnAndroidSdk)
    if (name.startsWith("merge") && name.endsWith("JniLibFolders")) dependsOn(prepareNcnnAndroidSdk)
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
    implementation(libs.jellyfin.media3.ffmpeg)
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
