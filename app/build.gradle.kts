plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val selfUpdater = providers.gradleProperty("selfUpdater").orElse("true").get().toBooleanStrict()
if (!selfUpdater) {
    layout.buildDirectory.set(rootProject.layout.buildDirectory.dir("without-updater/app"))
}

abstract class TvArtwork : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val artwork: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun generate() {
        val folder = output.dir("drawable-nodpi").get().asFile
        folder.mkdirs()
        artwork.forEach { it.copyTo(folder.resolve(it.name.replace('-', '_')), overwrite = true) }
    }
}

androidComponents.onVariants { variant ->
    val task = tasks.register<TvArtwork>("${variant.name}TvArtwork") {
        artwork.from(rootProject.files("assets/pippyplayer-launcher.png", "assets/pippyplayer-tv-banner.png"))
    }
    variant.sources.res!!.addGeneratedSourceDirectory(task, TvArtwork::output)
}

android {
    namespace = "app.pippyplayer.tv"
    compileSdk = 37
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "app.pippyplayer.tv"
        minSdk = 29
        // Keep the tested sideload target; API 37 requires a separate LAN permission flow.
        //noinspection OldTargetApi
        targetSdk = 36
        versionCode = 96
        versionName = "0.73.0"
    }
    buildFeatures { compose = true }
    sourceSets {
        if (selfUpdater) {
            getByName("main").apply {
                kotlin.directories.add("src/selfUpdater/kotlin")
                res.directories.add("src/selfUpdater/res")
            }
            getByName("test").kotlin.directories.add("src/selfUpdaterTest/kotlin")
            for (type in buildTypes) {
                getByName(type.name).manifest.srcFile("src/selfUpdater/AndroidManifest.xml")
            }
        } else {
            getByName("main").kotlin.directories.add("src/withoutUpdater/kotlin")
        }
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.systemProperty("selfUpdater", selfUpdater.toString()) }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        // Compress the native inference libraries for the universal TV APK.
        jniLibs.useLegacyPackaging = true
        resources.excludes += setOf("META-INF/INDEX.LIST", "META-INF/DEPENDENCIES")
    }
}

dependencies {
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
    implementation("com.google.mediapipe:tasks-vision:0.10.32")
    implementation("com.google.mlkit:face-detection:16.1.7")
    implementation("com.google.ai.edge.litert:litert:1.4.2")
    val media3Version = "1.11.1"
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-exoplayer-hls:$media3Version")
    implementation("androidx.media3:media3-exoplayer-dash:$media3Version")
    implementation("androidx.media3:media3-exoplayer-rtsp:$media3Version")
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.tv:tv-material:1.1.0")
    implementation("com.google.zxing:core:3.5.4")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("io.ktor:ktor-server-cio:3.6.1")
}
