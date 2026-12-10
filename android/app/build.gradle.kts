import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt.android)
}

val keystoreProps = Properties().apply {
    val propFile = rootProject.file("keystore.properties")
    if (propFile.isFile) {
        propFile.inputStream().use(::load)
    }
}

fun resolveSigningProp(propKey: String, envKey: String): String? =
    keystoreProps.getProperty(propKey)?.trim()?.takeIf { it.isNotEmpty() }
        ?: System.getenv(envKey)?.trim()?.takeIf { it.isNotEmpty() }

val strictRelease: Boolean =
    providers.gradleProperty("veloxStrictRelease").orNull.equals("true", ignoreCase = true) ||
        System.getenv("VELOX_STRICT_RELEASE").equals("true", ignoreCase = true)

val enforceLicenseGate: Boolean = strictRelease ||
    providers.gradleProperty("veloxEnforceLicense").orNull.equals("true", ignoreCase = true) ||
    System.getenv("VELOX_ENFORCE_LICENSE").equals("true", ignoreCase = true)

/** Build number: bumped per release via -PveloxVersionCode / VELOX_VERSION_CODE. */
val appVersionCode: Int =
    (providers.gradleProperty("veloxVersionCode").orNull
        ?: System.getenv("VELOX_VERSION_CODE")
        ?: "1").trim().toIntOrNull()?.coerceAtLeast(1) ?: 1

val appVersionName: String =
    (providers.gradleProperty("veloxVersionName").orNull
        ?: System.getenv("VELOX_VERSION_NAME")
        ?: "1.0.0").trim().ifEmpty { "1.0.0" }

val includeX86_64: Boolean =
    providers.gradleProperty("veloxIncludeX86_64").orNull.equals("true", ignoreCase = true) ||
        System.getenv("VELOX_INCLUDE_X86_64").equals("true", ignoreCase = true)

val releaseStorePath = resolveSigningProp("storeFile", "VELOX_KEYSTORE_PATH")
val releaseStorePassword = resolveSigningProp("storePassword", "VELOX_KEYSTORE_PASSWORD")
val releaseKeyAlias = resolveSigningProp("keyAlias", "VELOX_KEY_ALIAS")
val releaseKeyPassword = resolveSigningProp("keyPassword", "VELOX_KEY_PASSWORD")
val releaseStoreFile = releaseStorePath?.let { path ->
    val direct = file(path)
    if (direct.isFile) direct else rootProject.file(path)
}
val allowDebugSigning: Boolean =
    providers.gradleProperty("veloxAllowDebugSigning").orNull.equals("true", ignoreCase = true) ||
        System.getenv("VELOX_ALLOW_DEBUG_SIGNING").equals("true", ignoreCase = true)

val hasReleaseSigning = releaseStoreFile != null &&
    releaseStoreFile.isFile &&
    releaseStorePassword != null &&
    releaseKeyAlias != null &&
    releaseKeyPassword != null

/**
 * Hard guard (#142): a debug-signed release APK can never update an installed
 * release build, so requesting one without a keystore must fail — but only when
 * such an artifact is really being built, never for tests or debug builds.
 */
gradle.taskGraph.whenReady {
    val buildsReleaseArtifact = allTasks.any { task ->
        val n = task.name
        (n.startsWith("package") || n.startsWith("assemble") || n.startsWith("bundle")) &&
            n.contains("Release") && !n.contains("AndroidTest")
    }
    if (!buildsReleaseArtifact || hasReleaseSigning || allowDebugSigning) return@whenReady
    throw GradleException(
        "Refusing to build a debug-signed release APK. Configure release signing " +
            "(android/keystore.properties or VELOX_KEYSTORE_*), or pass " +
            "-PveloxAllowDebugSigning=true for a throwaway test build.",
    )
}

android {
    namespace = "tm.veloxpass.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "tm.veloxpass.app"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("boolean", "LICENSE_GATE_ENABLED", enforceLicenseGate.toString())

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
            if (includeX86_64) {
                abiFilters += "x86_64"
            }
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = when {
                hasReleaseSigning -> signingConfigs.getByName("release")
                strictRelease -> throw GradleException(
                    "Strict release build requires release signing config " +
                        "(android/keystore.properties or VELOX_KEYSTORE_* env vars).",
                )
                // Configuration must not fail here: unit tests and debug builds also
                // configure this block. The hard guard runs in the task graph check
                // below, and only when a release artifact is actually requested.
                else -> {
                    logger.warn(
                        "VeloxPass: no release keystore configured; the release APK would be " +
                            "signed with the DEBUG key, which is refused unless " +
                            "-PveloxAllowDebugSigning=true is passed.",
                    )
                    signingConfigs.getByName("debug")
                }
            }
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }


    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

abstract class RustlsPlatformVerifierVersion : ValueSource<String, RustlsPlatformVerifierVersion.Params> {
    interface Params : ValueSourceParameters {
        val lockFile: RegularFileProperty
    }

    override fun obtain(): String {
        val lock = parameters.lockFile.get().asFile
        if (!lock.isFile) {
            return DEFAULT_VERSION
        }
        val lines = lock.readLines()
        val nameIdx = lines.indexOfFirst { it.trim() == "name = \"$CRATE_NAME\"" }
        if (nameIdx < 0) {
            return DEFAULT_VERSION
        }
        return lines.drop(nameIdx + 1)
            .firstOrNull { it.trimStart().startsWith("version = ") }
            ?.substringAfter('"', "")
            ?.substringBefore('"', "")
            ?.takeIf { it.isNotEmpty() }
            ?: DEFAULT_VERSION
    }

    companion object {
        const val CRATE_NAME = "rustls-platform-verifier-android"
        const val DEFAULT_VERSION = "0.2.0"
    }
}

val rustlsPlatformVerifierVersion = providers.of(RustlsPlatformVerifierVersion::class.java) {
    parameters.lockFile.set(layout.projectDirectory.file("../../Cargo.lock"))
}

configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.rustls" && requested.name == "rustls-platform-verifier") {
            useVersion(rustlsPlatformVerifierVersion.get())
            because("native component version must match ${RustlsPlatformVerifierVersion.CRATE_NAME}")
        }
    }
}

dependencies {
    implementation(libs.rustls.platform.verifier)
    implementation(project(":core:model"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:security"))
    implementation(project(":core:data"))
    implementation(project(":feature:auth"))
    implementation(project(":feature:schedule"))
    implementation(project(":feature:sniper"))
    implementation(project(":feature:tickets"))
    implementation(project(":feature:checkout"))
    implementation(project(":feature:vault"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.hilt.android)
    implementation(libs.androidx.hilt.navigation.compose)
    ksp(libs.hilt.compiler)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
}
