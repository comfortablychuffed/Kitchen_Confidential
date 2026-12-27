plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val appVersion: String = providers.gradleProperty("app.version").get()

android {
    namespace = "org.kitchenconfidential.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "org.kitchenconfidential.app"
        minSdk = 26
        targetSdk = 36
        versionName = appVersion
        versionCode = appVersion.split('.').map { it.toInt() }.let { (a, b, c) -> a * 10000 + b * 100 + c }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Phones since about 2016, and the emulator the build is tried on.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    signingConfigs {
        // Set by the build on GitHub (.github/workflows/android.yml). Without it the release isn't signed.
        val key = System.getenv("KC_KEYSTORE").orEmpty()
        if (key.isNotEmpty()) create("release") {
            storeFile = file(key)
            storeType = "pkcs12"
            storePassword = System.getenv("KC_KEYSTORE_PASSWORD")
            keyAlias = "kitchen"
            keyPassword = System.getenv("KC_KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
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

    // The product list is read in place, which only works when it isn't squeezed a second time.
    androidResources { noCompress += "bin" }

    // The tests of core/ also run on the emulator: Android's text matching isn't quite Java's.
    sourceSets["androidTest"].java.srcDir("../core/src/test/kotlin")

    packaging { resources.excludes += setOf("META-INF/*.version", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES", "DebugProbesKt.bin", "kotlin-tooling-metadata.json") }
    dependenciesInfo { includeInApk = false }
    lint { checkReleaseBuilds = false }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core"))

    // The screens (Jetpack Compose).
    val bom = platform("androidx.compose:compose-bom:2025.09.01")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")

    // Scanning: the camera, and reading barcodes on the phone (ZXing-C++, Apache-2.0).
    val camera = "1.4.1"
    implementation("androidx.camera:camera-camera2:$camera")
    implementation("androidx.camera:camera-lifecycle:$camera")
    implementation("androidx.camera:camera-view:$camera")
    implementation("io.github.zxing-cpp:android:2.3.0")
    // Making QR codes to share a recipe.
    implementation("com.google.zxing:core:3.5.3")
    // Reading a recipe from a photo, on the phone.
    implementation("com.google.mlkit:text-recognition:16.0.1")

    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("junit:junit:4.13.2")
}
