import javax.inject.Inject
import org.gradle.process.ExecOperations

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.nesterovba.orgnotes"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = namespace
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        compose = true
    }

    sourceSets.named("test") {
        resources.srcDir(rootProject.layout.projectDirectory.dir("fixtures"))
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.webkit)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
}

abstract class BuildWebAssets @Inject constructor(
    private val execOperations: ExecOperations,
) : DefaultTask() {
    @get:Internal
    abstract val webDirectory: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Input
    abstract val npmCommand: ListProperty<String>

    @get:OutputDirectory
    abstract val assetsDirectory: DirectoryProperty

    @TaskAction
    fun build() {
        execOperations.exec {
            workingDir(webDirectory.get().asFile)
            commandLine(npmCommand.get() + listOf(
                "run", "build", "--",
                "--outDir", assetsDirectory.dir("web").get().asFile.absolutePath,
                "--emptyOutDir",
            ))
        }
    }
}

val frontendDirectory = rootProject.layout.projectDirectory.dir("web")
val npm = if (System.getProperty("os.name").startsWith("Windows")) {
    listOf("cmd", "/c", "npm")
} else {
    listOf("npm")
}
val installWebDependencies = tasks.register<Exec>("installWebDependencies") {
    workingDir(frontendDirectory)
    commandLine(npm + listOf("ci", "--no-audit", "--no-fund"))
    inputs.files(frontendDirectory.file("package.json"), frontendDirectory.file("package-lock.json"))
    outputs.dir(frontendDirectory.dir("node_modules"))
}

val buildWebAssets = tasks.register<BuildWebAssets>("buildWebAssets") {
    dependsOn(installWebDependencies)
    webDirectory.set(frontendDirectory)
    npmCommand.set(npm)
    sources.from(frontendDirectory.asFileTree.matching {
        include("index.html", "package.json", "package-lock.json", "src/**", "vite.config.ts")
    })
    assetsDirectory.set(layout.buildDirectory.dir("generated/webAssets"))
}

androidComponents.onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(buildWebAssets, BuildWebAssets::assetsDirectory)
}
