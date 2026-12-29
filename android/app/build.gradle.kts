import org.gradle.process.ExecOperations
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/** Builds the Blood planner into the library that `NativePlanner` loads. */
abstract class BuildPlanner
    @Inject
    constructor(
        private val exec: ExecOperations,
    ) : DefaultTask() {
        @get:InputFiles
        @get:PathSensitive(PathSensitivity.RELATIVE)
        abstract val sources: ConfigurableFileCollection

        @get:Internal
        abstract val workspace: DirectoryProperty

        @get:Internal
        abstract val sdk: DirectoryProperty

        @get:Input
        abstract val ndkVersion: Property<String>

        @get:OutputDirectory
        abstract val libraries: DirectoryProperty

        @TaskAction
        fun build() {
            val library = libraries.file("arm64-v8a/libptvbridge.so").get().asFile
            library.parentFile.mkdirs()
            exec.exec {
                workingDir = workspace.get().asFile
                environment("ANDROID_NDK_HOME", sdk.dir("ndk/${ndkVersion.get()}").get().asFile.path)
                commandLine(
                    "${System.getProperty("user.home")}/.blood/bin/blood",
                    "build",
                    "ptvandroid",
                    "--release",
                    "--emit",
                    "cdylib",
                    "--target",
                    "android-arm64",
                    "-o",
                    library.path,
                )
            }
        }
    }

/** Makes the timetable that comes inside the app. `--rerun` gets PTV's newest one, which every release needs. */
abstract class BuildTimetable
    @Inject
    constructor(
        private val exec: ExecOperations,
    ) : DefaultTask() {
        @get:InputFiles
        @get:PathSensitive(PathSensitivity.RELATIVE)
        abstract val sources: ConfigurableFileCollection

        @get:Internal
        abstract val script: RegularFileProperty

        @get:OutputDirectory
        abstract val files: DirectoryProperty

        @TaskAction
        fun build() {
            exec.exec { commandLine(script.get().asFile.path, files.get().asFile.path) }
        }
    }

val bloodNdk = "29.0.14206865"

android {
    namespace = "com.sammykins.ptv"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    ndkVersion = bloodNdk
    defaultConfig {
        applicationId = "com.sammykins.ptv"
        minSdk = 31
        targetSdk = 37
        versionCode = 18
        versionName = "0.18"
        // Blood can't build for x86-64 emulators yet: https://github.com/anomalyco/blood/issues/335
        ndk { abiFilters += "arm64-v8a" }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    lint {
        warningsAsErrors = true
        // New releases of tools and libraries mustn't break a build that worked yesterday.
        disable += setOf("AndroidGradlePluginVersion", "GradleDependency", "NewerVersionAvailable", "OldTargetApi")
        // Blood has no x86-64 build for Android.
        disable += "ChromeOsAbiSupport"
    }
}

val buildPlanner =
    tasks.register<BuildPlanner>("buildPlanner") {
        val blood = rootProject.layout.projectDirectory.dir("../blood")
        workspace = blood
        sources.from(blood.asFileTree.matching { exclude(".blood", "build") })
        sdk = androidComponents.sdkComponents.sdkDirectory
        ndkVersion = bloodNdk
    }

val buildTimetable =
    tasks.register<BuildTimetable>("buildTimetable") {
        // What this names is the pack format.
        sources.from(rootProject.layout.projectDirectory.dir("../blood/pack"))
        script = rootProject.layout.projectDirectory.file("../tools/timetable.sh")
    }

androidComponents.onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(buildTimetable, BuildTimetable::files)
    variant.sources.jniLibs?.addGeneratedSourceDirectory(buildPlanner, BuildPlanner::libraries)
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.core)
    implementation(libs.androidx.lifecycle.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    // It asks for the Tink that's for servers.
    implementation(libs.unifiedpush) { exclude("com.google.crypto.tink", "tink") }
    runtimeOnly(libs.tink)
}
