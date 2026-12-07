import java.util.Properties
import java.io.FileInputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.dagger.hilt)
    alias(libs.plugins.jetbrains.kotlin.android)
    alias(libs.plugins.jetbrains.serialization)
    alias(libs.plugins.kotlinter)
    alias(libs.plugins.ksp)
    alias(libs.plugins.secrets.gradle)
    alias(libs.plugins.room)
}

val keystorePropertiesFile = rootProject.file("app/keystores/keystore.properties")
val keystoreProperties: Properties? = if (keystorePropertiesFile.exists()) {
    Properties().apply {
        load(FileInputStream(keystorePropertiesFile))
    }
} else null

room {
    schemaDirectory("$projectDir/schemas")
}

// Debug-only: package the repo's manifest.json so debug builds read it locally (never in release).
val copyDebugManifest by tasks.registering(Copy::class) {
    from(rootProject.file("manifest.json"))
    into(layout.buildDirectory.dir("generated/debugManifest"))
}

android {
    namespace = "app.gamenative"
    compileSdk = 36

    // https://developer.android.com/ndk/downloads
    ndkVersion = "27.3.13750724"

    // build libsnappyjava.so from source: the maven jar's prebuilt is 4 KB-aligned, 64-bit libs need 16 KB.
    // System.loadLibrary finds it because PluviaApp sets org.xerial.snappy.use.systemlib=true on device.
    externalNativeBuild {
        cmake {
            path = file("../snappy-java/upstream/android/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    signingConfigs {
        create("pluvia") {
            if (keystoreProperties != null) {
                storeFile = file(keystoreProperties["storeFile"].toString())
                storePassword = keystoreProperties["storePassword"].toString()
                keyAlias = keystoreProperties["keyAlias"].toString()
                keyPassword = keystoreProperties["keyPassword"].toString()
            }
        }
    }

    defaultConfig {
        applicationId = "app.cerberus"

        minSdk = 26

        manifestPlaceholders["screenOrientation"] = "unspecified"
        buildConfigField("boolean", "XR_BUILD", "false")
        buildConfigField("boolean", "MODERN_XR", "false")

        versionCode = 11
        versionName = "0.5.0"

        buildConfigField("boolean", "GOLD", "false")
        fun secret(name: String) =
            project.findProperty(name) as String? ?: System.getenv(name) ?: ""

        buildConfigField("String", "STEAMGRIDDB_API_KEY", "\"${secret("STEAMGRIDDB_API_KEY")}\"")
        buildConfigField("String", "CLOUD_PROJECT_NUMBER", "\"${secret("CLOUD_PROJECT_NUMBER")}\"")
        val iconValue = "@mipmap/ic_launcher"
        val iconRoundValue = "@mipmap/ic_launcher_round"
        manifestPlaceholders.putAll(
            mapOf(
                "icon" to iconValue,
                "roundIcon" to iconRoundValue,
            ),
        )

        ndk {
            //abiFilters.addAll(listOf("arm64-v8a", "armeabi-v7a"))
        }

        // Localization support - specify which languages to include
        resourceConfigurations += listOf(
            "en",      // English (default)
            "es",      // Spanish
            "da",      // Danish
            "pt-rBR",  // Portuguese (Brazilian)
            "zh-rTW",  // Traditional Chinese
            "zh-rCN",  // Simplified Chinese
            "fr",      // French
            "de",      // German
            "uk",      // Ukrainian
            "it",      // Italian
            "ro",      // RomÃ¢nÄƒ
            "pl",      // Polish
            "ru",      // Russian
            "tr",      // Turkish
            "ko",      // Korean
            "ja",      // Japanese
            // TODO: Add more languages here using the ISO 639-1 locale code with regional qualifiers (e.g., "pt-rPT" for European Portuguese)
        )

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }

        proguardFiles(
            // getDefaultProguardFile("proguard-android-optimize.txt"),
            getDefaultProguardFile("proguard-android.txt"),
            "proguard-rules.pro",
        )
    }

    flavorDimensions += "androidApi"
    productFlavors {
        create("modern") {
            dimension = "androidApi"
            minSdk = 29
            targetSdk = 36
            ndk.abiFilters += listOf("arm64-v8a")
            buildConfigField("boolean", "MODERN_ANDROID", "true")
        }
    }

    buildTypes {
        debug {
            isDebuggable = true
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
        }
        create("release-signed") {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("pluvia")
        }
        create("release-gold") {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("pluvia")
            applicationIdSuffix = ".gold"
            buildConfigField("boolean", "GOLD", "true")
            val iconValue = "@mipmap/ic_launcher_gold"
            val iconRoundValue = "@mipmap/ic_launcher_gold_round"
            manifestPlaceholders.putAll(
                mapOf(
                    "icon" to iconValue,
                    "roundIcon" to iconRoundValue,
                ),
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
        // Exposes the openxr_loader_for_android AAR's native headers/lib to CMake, for the
        // (not yet wired into the default build â€” see xrimmersive/CMakeLists.txt) immersive
        // VR native module.
        prefab = true
    }

    packaging {
        resources {
            excludes += "/DebugProbesKt.bin"
            excludes += "/junit/runner/smalllogo.gif"
            excludes += "/junit/runner/logo.gif"
            excludes += "/META-INF/versions/9/OSGI-INF/MANIFEST.MF"
        }
        jniLibs {
            pickFirsts += "**/libc++_shared.so"
            // 'extractNativeLibs' was not enough to keep the jniLibs and
            // the libs went missing after adding on-demand feature delivery
            useLegacyPackaging = true
        }
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                // two 3 GB test JVMs on the 4-core / 16 GB CI runner; the Gradle daemon may grow to 8 GB
                // (gradle.properties) but has finished compiling by the time the tests run
                it.maxParallelForks = 2
                it.maxHeapSize = "3g"
                it.testLogging { events("started", "failed") }
                // downloads and installs every manifest.json entry; run with -PmanifestTests
                if (!project.hasProperty("manifestTests")) {
                    it.exclude("**/ManifestIdCorrelationTest*")
                }
            }
        }
    }

    lint {
        // Locale files ship full AndroidX appcompat (abc_*) translations that aren't in the
        // default locale. These extra translations are harmless and pre-existing; without this
        // the release-only lintVital pass fails on 150+ ExtraTranslation errors.
        disable += "ExtraTranslation"
    }
    dynamicFeatures += setOf(":ubuntufs")

    // Configure Assets to be used in different variants
    sourceSets {
        getByName("modern") {
            java.srcDir("src/nonXr/java")
            assets {
                srcDirs("src/modern/assets", "src/main/assets")
            }
        }
        getByName("debug") {
            assets.srcDir(copyDebugManifest)
        }
    }

    kotlinter {
        ignoreFormatFailures  = false
    }

    val hostCanRunXrPayloadScripts = System.getProperty("os.name").startsWith("Windows")

    tasks.register<Exec>("buildModernXrNative") {
        enabled = hostCanRunXrPayloadScripts
        commandLine(
            "powershell",
            "-ExecutionPolicy",
            "Bypass",
            "-File",
            rootProject.file("tools/build-xr-native.ps1").absolutePath,
        )
    }

    tasks.register<Exec>("buildWindowsXrRuntime") {
        enabled = hostCanRunXrPayloadScripts
        commandLine(
            "powershell",
            "-ExecutionPolicy",
            "Bypass",
            "-File",
            rootProject.file("tools/build-windows-xr-runtime.ps1").absolutePath,
        )
    }

    tasks.register<Exec>("stageWineXrBridge") {
        enabled = hostCanRunXrPayloadScripts
        dependsOn("buildModernXrNative")
        val companion = providers.environmentVariable("GAMENATIVE_WINE_XR_BRIDGE")
        doFirst {
            check(companion.isPresent) { "GAMENATIVE_WINE_XR_BRIDGE must point to the ARM64X Wine builtin companion" }
        }
        commandLine(
            "powershell",
            "-ExecutionPolicy",
            "Bypass",
            "-File",
            rootProject.file("tools/stage-wine-xr-bridge.ps1").absolutePath,
            "-CompanionPath",
            companion.getOrElse(""),
        )
    }

    tasks.register<Exec>("stageOpenComposite") {
        enabled = hostCanRunXrPayloadScripts
        commandLine(
            "powershell",
            "-ExecutionPolicy",
            "Bypass",
            "-File",
            rootProject.file("tools/stage-opencomposite.ps1").absolutePath,
        )
    }

    tasks.register<Exec>("verifyModernXrPayload") {
        enabled = hostCanRunXrPayloadScripts
        dependsOn("buildModernXrNative", "buildWindowsXrRuntime", "stageWineXrBridge", "stageOpenComposite")
        commandLine(
            "powershell",
            "-ExecutionPolicy",
            "Bypass",
            "-File",
            rootProject.file("tools/verify-xr-payload.ps1").absolutePath,
        )
    }

    tasks.register("prepareModernXrPayload") {
        dependsOn("verifyModernXrPayload")
    }


    // externalNativeBuild {
    //   cmake {
    //       path = file("src/main/cpp/asurfacerenderer/CMakeLists.txt")
    //   }
    // }

    // externalNativeBuild {
    //    cmake {
    //        path = file("src/main/cpp/evshim/CMakeLists.txt")
    //    }
    // }

    // xconnectorpatch is shipped as a prebuilt jniLib because our APK packaging flow
    // does not rebuild native libraries during release creation.
    // externalNativeBuild {
    //     cmake {
    //         path = file("src/main/cpp/xconnectorpatch/CMakeLists.txt")
    //         version = "3.22.1"
    //     }
    // }

    // build extras needed in libwinlator_bionic.so
    // externalNativeBuild {
    //     cmake {
    //         path = file("src/main/cpp/extras/CMakeLists.txt")   // the file shown above
    //         version = "3.22.1"
    //     }
    // }

    // cmake on release builds a proot that fails to process ld-2.31.so
    // externalNativeBuild {
    //     cmake {
    //         path = file("src/main/cpp/CMakeLists.txt")
    //         version = "3.22.1"
    //     }
    // }

    // Meta Quest immersive launch mode's native OpenXR module. Same convention as the
    // other native modules above: not part of the default build (native libs ship as
    // prebuilt .so files in jniLibs/) â€” temporarily uncomment to build+test locally,
    // then copy the resulting libxrimmersive.so into jniLibs/arm64-v8a/ and re-comment.
    // externalNativeBuild {
    //     cmake {
    //         path = file("src/main/cpp/xrimmersive/CMakeLists.txt")
    //         version = "3.22.1"
    //     }
    // }

    // (For now) Uncomment for LeakCanary to work.
    // configurations {
    //     debugImplementation {
    //         exclude(group = "junit", module = "junit")
    //     }
    // }
}

dependencies {
    implementation(libs.material)

    // Chrome Custom Tabs (Discord account linking)
    implementation("androidx.browser:browser:1.8.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation(libs.okhttp.dnsoverhttps)
    implementation(libs.jsoup)

    // Split Modules
    implementation(libs.bundles.google)

    // Winlator
    implementation(libs.bundles.winlator)
    implementation(libs.libarchive.android)
    // UnRAR (Alexander Roshal): extraÃ§Ã£o de RAR, inclusive RAR5 com senha.
    // O libarchive desta versÃ£o recusa criptografia RAR5. NÃ£o usar para criar RAR.
    implementation(libs.junrar)
    // innoextract (Daniel Scharrer, zlib) via the Android port (Alan Woolley, MIT).
    // GOG installers are Inno Setup archives. Wine cannot reopen them from this prefix.
    implementation("uk.co.armedpineapple.innoextract:service:2.1.0")
    implementation(libs.zstd.jni) { artifact { type = "aar" } }
    implementation(libs.xz)
    implementation(libs.jzlib)
    implementation("com.frostwire:jlibtorrent-android:2.1.2.1")

    // Jetpack Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.bundles.compose)
    implementation(libs.haze)
    implementation(libs.landscapist.coil)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.ui)
    debugImplementation(libs.androidx.ui.tooling)

    // Support
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.apng)
    implementation(libs.brotli.dec)
    implementation(libs.datastore.preferences)
    implementation(libs.jetbrains.kotlinx.json)
    implementation(libs.kotlin.coroutines)
    implementation(libs.timber)
    implementation(libs.zxing)

    // Google Protobufs
    implementation(libs.protobuf.java)

    // Hilt
    implementation(libs.bundles.hilt)

    // KSP (Hilt, Room)
    ksp(libs.bundles.ksp)

    // Room Database
    implementation(libs.bundles.room)

    // Memory Leak Detection
    // debugImplementation("com.squareup.leakcanary:leakcanary-android:3.0-alpha-8")

    // Testing
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.androidx.runner)
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.mockito.core)
    testImplementation(libs.mockito.kotlin)
    testImplementation(libs.mockk)
    testImplementation(libs.androidx.ui.test.junit4)
    testImplementation(libs.zstd.jni)
    testImplementation(libs.orgJson)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.rhino) // JVM JS engine -- executes pure shims (path.js, require-dispatcher.js) in tests

    // Samsung Performance SDK
    implementation(files("src/main/lib/perfsdk-v1.0.0.jar"))
}

// uk.co.armedpineapple.innoextract calls main() as
//   Extractor -e <fd> -d <dir> -T none -p0 -c0
// There is no --gog, so a GOG setup reports success after writing only the
// wrapper (icon and webcache). -c0 is the color=0 display flag. Replacing that
// one string with -g keeps the argument count and unpacks the game archive.
tasks.configureEach {
    if (name.startsWith("merge") && name.endsWith("NativeLibs")) {
        doLast {
            val needle = byteArrayOf(0x2d, 0x63, 0x30, 0x00)
            val replacement = byteArrayOf(0x2d, 0x67, 0x00, 0x00)
            val libs = outputs.files.asFileTree.matching { include("**/libinnoextract.so") }.files
            libs.forEach { file ->
                val data = file.readBytes()
                val hits = mutableListOf<Int>()
                var index = 0
                while (index <= data.size - needle.size) {
                    if (data[index] == needle[0] &&
                        data[index + 1] == needle[1] &&
                        data[index + 2] == needle[2] &&
                        data[index + 3] == needle[3]
                    ) {
                        hits += index
                    }
                    index++
                }
                if (hits.isEmpty()) {
                    logger.lifecycle("innoextract: ${file.path} has no -c0 flag")
                    return@forEach
                }
                if (hits.size != 1) {
                    throw GradleException("innoextract: ${file.path} contains ${hits.size} -c0 strings")
                }
                val at = hits.single()
                data[at] = replacement[0]
                data[at + 1] = replacement[1]
                data[at + 2] = replacement[2]
                data[at + 3] = replacement[3]
                file.writeBytes(data)
                logger.lifecycle("innoextract: patched --gog into ${file.path} at $at")
            }
        }
    }
}

