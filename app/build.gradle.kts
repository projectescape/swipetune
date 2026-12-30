plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val uploadKeystorePath = providers.environmentVariable("SWIPETUNE_UPLOAD_KEYSTORE").orNull
val uploadStorePassword = providers.environmentVariable("SWIPETUNE_UPLOAD_STORE_PASSWORD").orNull
val uploadKeyAlias = providers.environmentVariable("SWIPETUNE_UPLOAD_KEY_ALIAS").orNull
val uploadKeyPassword = providers.environmentVariable("SWIPETUNE_UPLOAD_KEY_PASSWORD").orNull
val hasUploadSigning = listOf(
    uploadKeystorePath,
    uploadStorePassword,
    uploadKeyAlias,
    uploadKeyPassword,
).all { !it.isNullOrBlank() }

val acoustIdClient = providers.gradleProperty("acoustIdClient")
val previewAcoustIdClient = acoustIdClient.orElse(
    providers.fileContents(rootProject.layout.projectDirectory.file(".acoustid-client")).asText
)

fun Provider<String>.acoustIdLiteral(): String {
    val key = orElse("").get().trim()
    require(key.matches(Regex("[A-Za-z0-9_-]*"))) { "Invalid AcoustID application key" }
    return "\"$key\""
}

// Each installable build type gets its own OAuth scheme, matching its applicationId. A shared
// scheme makes Android show a chooser, and the login can land in an app without the verifier.
// Every redirect URI must also be registered for the Client ID in the Spotify dashboard.
fun com.android.build.api.dsl.VariantDimension.spotifyCallback(scheme: String) {
    manifestPlaceholders["spotifyScheme"] = scheme
    buildConfigField("String", "SPOTIFY_REDIRECT", "\"$scheme://spotify/callback\"")
}

android {
    namespace = "dev.swipetune.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.swipetune.app"
        minSdk = 29
        targetSdk = 37
        versionCode = 8
        versionName = "0.7.0"
        val spotifyClientId = providers.gradleProperty("spotifyClientId")
            .orElse("e83c9c43ebba45c59a163b787483be8c").get()
        require(spotifyClientId.matches(Regex("[a-fA-F0-9]{32}"))) { "Invalid Spotify Client ID" }
        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"$spotifyClientId\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    signingConfigs {
        if (hasUploadSigning) {
            create("release") {
                storeFile = file(uploadKeystorePath!!)
                storePassword = uploadStorePassword
                keyAlias = uploadKeyAlias
                keyPassword = uploadKeyPassword
            }
        }
    }

    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
            spotifyCallback("dev.swipetune.app.debug")
            buildConfigField("String", "ACOUSTID_CLIENT", previewAcoustIdClient.acoustIdLiteral())
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            spotifyCallback("dev.swipetune.app")
            buildConfigField("String", "ACOUSTID_CLIENT", acoustIdClient.acoustIdLiteral())
            signingConfig = signingConfigs.findByName("release")
        }
        create("benchmark") {
            initWith(getByName("release"))
            applicationIdSuffix = ".benchmark"
            spotifyCallback("dev.swipetune.app.benchmark")
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.material3:material3:1.5.0-beta02")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-service:2.11.0")
    implementation("io.github.kyant0:taglib:1.0.6")
    implementation("androidx.documentfile:documentfile:1.1.0")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
    implementation("androidx.media3:media3-ui-compose:1.11.1")
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    implementation("androidx.room:room-paging:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("androidx.paging:paging-runtime-ktx:3.4.1")
    implementation("androidx.paging:paging-compose:3.4.1")
    implementation("androidx.datastore:datastore-preferences:1.2.0")
    implementation("androidx.navigation:navigation-compose:2.9.6")
    implementation("androidx.glance:glance-appwidget:1.1.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.room:room-testing:2.8.5")
    constraints {
        // room-testing reads schemas with serialization 1.8; test APKs must use the app's versions.
        implementation("org.jetbrains.kotlinx:kotlinx-serialization-core:1.8.1")
    }
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

ksp {
    arg("room.generateKotlin", "true")
    // Exported schemas are the baseline for writing and testing future migrations.
    arg("room.schemaLocation", "$projectDir/schemas")
}

// MigrationTestHelper reads the exported schemas from the test APK's assets.
android.sourceSets.getByName("androidTest").assets.srcDir("$projectDir/schemas")


val nativeAudioDir = layout.buildDirectory.dir("generated/audio/jni")
val androidSdk = androidComponents.sdkComponents.sdkDirectory
val buildFingerprint by tasks.registering(Exec::class) {
    val script = rootProject.file("scripts/build-fingerprint.sh")
    val ndk = "29.0.14206865"
    inputs.property("ndk", ndk)
    inputs.file(script)
    inputs.files(rootProject.fileTree("native/fingerprint") { include("Cargo.*", "src/**") })
    outputs.dir(nativeAudioDir)
    commandLine("bash", script, androidSdk.get().asFile, nativeAudioDir.get().asFile, ndk)
}
android.sourceSets.getByName("main").jniLibs.srcDir(nativeAudioDir.get().asFile)
tasks.matching { it.name.endsWith("JniLibFolders") }.configureEach { dependsOn(buildFingerprint) }
