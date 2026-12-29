plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// Code shared by the TV app (:app) and the phone app (:mobile): AnimeLib API, library + sync,
// the live channel between devices, video engines and the upscaler.
android {
    namespace = "ru.qmods.anixq.core"
    compileSdk = 35
    defaultConfig {
        minSdk = 23
        val yaniToken = System.getenv("YANI_APPLICATION_TOKEN").orEmpty().replace("\\", "\\\\").replace("\"", "\\\"")
        val idBase = providers.gradleProperty("ANIXQ_ID_BASE_URL").orElse(providers.environmentVariable("ANIXQ_ID_BASE_URL")).orElse("https://31.77.157.42:8443").get().trim()
        require(idBase.isEmpty() || (idBase.startsWith("https://") && !idBase.contains("\"") && !idBase.contains("\\"))) { "ANIXQ_ID_BASE_URL must use HTTPS" }
        buildConfigField("String", "ANIXQ_ID_BASE_URL", "\"$idBase\"")
        buildConfigField("String", "YANI_APPLICATION_TOKEN", "\"$yaniToken\"")
        val frameTranslateUrl = providers.gradleProperty("ANIXQ_FRAME_TRANSLATE_URL").orElse(providers.environmentVariable("ANIXQ_FRAME_TRANSLATE_URL")).orElse("https://anixq-frame-translate.qmurzik7.workers.dev/v1/frame-translate").get().trim()
        require(frameTranslateUrl.isEmpty() || (frameTranslateUrl.startsWith("https://") && !frameTranslateUrl.contains('"') && !frameTranslateUrl.contains('\\'))) { "ANIXQ_FRAME_TRANSLATE_URL must use HTTPS" }
        buildConfigField("String", "ANIXQ_FRAME_TRANSLATE_URL", "\"$frameTranslateUrl\"")
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint { abortOnError = false }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    api("androidx.core:core-ktx:1.13.1")
    api("androidx.media3:media3-exoplayer:1.5.1")
    api("androidx.media3:media3-exoplayer-hls:1.5.1")
    api("androidx.media3:media3-exoplayer-dash:1.5.1")
    api("androidx.media3:media3-ui:1.5.1")
    api("androidx.media3:media3-effect:1.5.1")
    api("androidx.media3:media3-datasource-okhttp:1.5.1")
    api("io.coil-kt:coil:2.7.0")
    api("com.squareup.okhttp3:okhttp:4.12.0")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    api("androidx.tvprovider:tvprovider:1.0.0")
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")
    implementation("com.google.android.gms:play-services-mlkit-text-recognition-japanese:16.0.1")
    implementation("com.google.android.gms:play-services-mlkit-text-recognition-chinese:16.0.1")
    implementation("com.google.android.gms:play-services-mlkit-text-recognition-korean:16.0.1")
}
