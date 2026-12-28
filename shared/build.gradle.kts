import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    android {
        namespace = "dev.jotrorox.catconvert.shared"
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions {
            jvmTarget = JvmTarget.JVM_17
        }
        androidResources {
            enable = true
        }
        withDeviceTestBuilder {
            sourceSetTreeName = "test"
        }.configure {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }

    mapOf(iosArm64() to "iphoneos", iosSimulatorArm64() to "iphonesimulator").forEach { (target, sdk) ->
        val codecs = rootProject.layout.projectDirectory.dir("codecs")
        val folder = codecs.dir("build/ios/$sdk")
        val library = folder.file("libcatcodecs-merged.a")
        val buildCodecs = tasks.register<Exec>("buildCodecsFor${target.name.replaceFirstChar(Char::uppercase)}") {
            description = "Builds the image codecs for iOS"
            inputs.files(codecs.file("CMakeLists.txt"), codecs.file("build-ios.sh"), codecs.file("extract.cmake"))
            inputs.dir(codecs.dir("src/main/cpp"))
            outputs.file(library)
            commandLine("/bin/sh", codecs.file("build-ios.sh"), sdk, folder)
        }
        target.compilations.named("main") {
            cinterops.create("codecs") {
                includeDirs(codecs.dir("src/main/cpp"))
                extraOpts("-libraryPath", folder.asFile.path, "-staticLibrary", library.asFile.name)
                tasks.named(interopProcessingTaskName) {
                    dependsOn(buildCodecs)
                    inputs.file(library)
                }
            }
        }
        target.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.androidx.lifecycle.viewmodel.compose)
            implementation(libs.androidx.navigationevent.compose)
            implementation(libs.kotlinx.serialization.json)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.exifinterface)
            implementation(libs.androidx.media3.effect)
            implementation(libs.androidx.media3.exoplayer)
            implementation(libs.androidx.media3.transformer)
            implementation(projects.codecs)
        }
        getByName("androidDeviceTest").dependencies {
            implementation(libs.androidx.test.runner)
            implementation(libs.kotlin.test.junit)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

// Videos only play in a simulator that has started, not in the bare process the tests get otherwise.
val iosTest = tasks.named<KotlinNativeSimulatorTest>("iosSimulatorArm64Test")
val startSimulator = tasks.register<Exec>("startSimulator") {
    description = "Starts the simulator for the iOS tests, unless it runs already"
    val simulator = iosTest.flatMap { it.device }
    executable = "xcrun"
    argumentProviders.add { listOf("simctl", "bootstatus", simulator.get(), "-b") }
}
iosTest.configure {
    dependsOn(startSimulator)
    standalone = false
}

compose.resources {
    packageOfResClass = "dev.jotrorox.catconvert.resources"
}

dependencies {
    androidRuntimeClasspath(libs.compose.uiTooling)
}
