import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters

plugins {
    alias(libs.plugins.androidLibrary)
}

/** Only one processor at a time, as each build already keeps all cores busy. */
abstract class NativeCompiler : BuildService<BuildServiceParameters.None>

val nativeCompiler = gradle.sharedServices.registerIfAbsent("nativeCompiler", NativeCompiler::class) {
    maxParallelUsages = 1
}
tasks.matching { it.name.startsWith("buildCMake") }.configureEach { usesService(nativeCompiler) }

android {
    namespace = "dev.jotrorox.catconvert.codecs"
    compileSdk {
        version = release(libs.versions.android.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        minSdk = libs.versions.android.minSdk.get().toInt()
        ndk {
            // All phones and tablets, and emulators on Intel computers.
            abiFilters += providers.gradleProperty("catconvert.abis").get().split(",")
        }
        externalNativeBuild {
            cmake {
                arguments("-DANDROID_STL=c++_static")
                targets("catcodecs")
            }
        }
        consumerProguardFiles("consumer-rules.pro")
    }

    externalNativeBuild {
        cmake {
            path = file("CMakeLists.txt")
            version = "4.1.2"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

androidComponents {
    // It would be the same: the codecs are always built with optimizations.
    beforeVariants(selector().withBuildType("debug")) { it.enable = false }
}
