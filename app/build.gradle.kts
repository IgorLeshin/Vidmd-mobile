import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// vmde:// mpv C plugin output — see buildVmdeStreamPlugin at the end of this file.
val vmdeStreamPluginDir = layout.buildDirectory.dir("generated/vmdeStreamPlugin/jniLibs")

android {
    namespace = "com.vidmd.mobile"
    compileSdk = 35
    // Only used to compile the small vmde:// mpv plugin (src/main/cpp, see buildVmdeStreamPlugin
    // below) — no CMake/ndk-build involved.
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "com.vidmd.mobile"
        minSdk = 35
        targetSdk = 35
        // CI release builds pass the tag's version (`-Pvidmd.versionName=1.2.3`, from tag v1.2.3);
        // versionCode is derived from it (1.2.3 → 10203) so every release installs over the last.
        val ciVersion = (findProperty("vidmd.versionName") as String?)?.takeIf { it.isNotBlank() }
        versionName = ciVersion ?: "0.1.0"
        versionCode = ciVersion?.let { v ->
            val parts = v.split('.').map { it.toIntOrNull() }
            require(parts.size == 3 && parts.all { it != null && it in 0..99 }) {
                "vidmd.versionName must be X.Y.Z, each 0..99: $v"
            }
            parts[0]!! * 10000 + parts[1]!! * 100 + parts[2]!!
        } ?: 1

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }
    }

    // Release signing: from keystore.properties in the project root (git-ignored, never commit
    // it) if present, else from the VIDMD_* environment variables. With neither, the release
    // build is left unsigned (a signing config without a keystore would fail packageRelease).
    val keystoreProps = Properties().apply {
        val f = rootProject.file("keystore.properties")
        if (f.isFile) f.inputStream().use { load(it) }
    }
    fun signingValue(prop: String, env: String): String? =
        keystoreProps.getProperty(prop) ?: System.getenv(env)
    val keystorePath: String? = signingValue("storeFile", "VIDMD_KEYSTORE_PATH")
    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = rootProject.file(keystorePath)
                storePassword = signingValue("storePassword", "VIDMD_KEYSTORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "VIDMD_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "VIDMD_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    packaging {
        // mpv-android ships its own libc++_shared.so per ABI; keep the first one encountered.
        jniLibs.pickFirsts.add("lib/**/libc++_shared.so")
        // Extract native libs to nativeLibraryDir: mpv loads the vmde:// plugin by file path
        // (`scripts=<path>`), which a library kept inside the APK doesn't have.
        jniLibs.useLegacyPackaging = true
    }

    sourceSets["main"].jniLibs.srcDir(vmdeStreamPluginDir)

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.navigation.compose)
    implementation(libs.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}

// --- vmde:// mpv C plugin (src/main/cpp/vmde_stream.c) --------------------------------------
// Compiled straight with the NDK's clang for each ABI and linked against the vendored libmpv.so;
// the result is added as an extra jniLibs folder (see sourceSets above).
val vmdeStreamPluginTargets = mapOf(
    "arm64-v8a" to "aarch64-linux-android35",
    "armeabi-v7a" to "armv7a-linux-androideabi35",
)

val buildVmdeStreamPlugin by tasks.registering {
    val source = file("src/main/cpp/vmde_stream.c")
    val headers = file("src/main/cpp")
    val vendoredLibs = file("src/main/jniLibs")
    inputs.file(source)
    inputs.dir(file("src/main/cpp/mpv"))
    // Linked against the vendored libmpv.so — a new libmpv must rebuild the plugin.
    inputs.files(vmdeStreamPluginTargets.keys.map { vendoredLibs.resolve("$it/libmpv.so") })
    outputs.dir(vmdeStreamPluginDir)
    doLast {
        val hostTag = if (System.getProperty("os.name").startsWith("Windows")) "windows-x86_64"
            else if (System.getProperty("os.name").startsWith("Mac")) "darwin-x86_64" else "linux-x86_64"
        val exe = if (hostTag.startsWith("windows")) ".exe" else ""
        val clang = android.ndkDirectory.resolve("toolchains/llvm/prebuilt/$hostTag/bin/clang$exe")
        for ((abi, target) in vmdeStreamPluginTargets) {
            val outDir = vmdeStreamPluginDir.get().dir(abi).asFile.apply { mkdirs() }
            val result = providers.exec {
                commandLine(
                    clang.absolutePath, "--target=$target", "-shared", "-fPIC", "-O2", "-std=c11",
                    "-Wall", "-Wextra", "-Werror", "-fvisibility=hidden",
                    "-I", headers.absolutePath,
                    "-L", vendoredLibs.resolve(abi).absolutePath, "-lmpv",
                    "-Wl,--no-undefined", "-Wl,-z,max-page-size=16384", "-Wl,-soname,libvmdestream.so", "-s",
                    "-o", outDir.resolve("libvmdestream.so").absolutePath,
                    source.absolutePath,
                )
                isIgnoreExitValue = true
            }
            val code = result.result.get().exitValue
            if (code != 0) {
                throw GradleException("vmde_stream.c ($abi) failed: " + result.standardError.asText.get())
            }
        }
    }
}

tasks.matching { it.name.startsWith("merge") && it.name.endsWith("JniLibFolders") }.configureEach {
    dependsOn(buildVmdeStreamPlugin)
}
