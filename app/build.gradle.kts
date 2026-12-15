plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.organizingphotos.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.organizingphotos.app"
        // Android 11 이상: MediaStore.createWriteRequest 로 사진 이동 확인을 한 번에 받기 위함
        minSdk = 30
        targetSdk = 35
        // GitHub Actions 빌드 번호를 버전 코드로 쓴다 → 앱 안 업데이트가 새 버전을 알아봄
        val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionCode = buildNumber
        versionName = "0.1.$buildNumber-prototype"
        // 갤럭시 휴대폰용 CPU만 포함해 APK 용량을 줄인다
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        buildConfigField("String", "UPDATE_REPO", "\"snowblast7539/organizing-photos-APP\"")
    }

    signingConfigs {
        // 업데이트(덮어 설치)가 되려면 모든 빌드가 같은 키로 서명돼야 한다.
        // GitHub 저장소 Secrets 에 SIGNING_KEYSTORE_BASE64 등이 있으면 그것을 쓰고,
        // 없으면 저장소에 들어 있는 프로토타입용 키(signing/prototype.jks)를 쓴다.
        create("shared") {
            val ksFile = System.getenv("SIGNING_KEYSTORE_PATH")?.let { file(it) }
                ?: rootProject.file("signing/prototype.jks")
            storeFile = ksFile
            storePassword = System.getenv("SIGNING_STORE_PASSWORD") ?: "prototype"
            keyAlias = System.getenv("SIGNING_KEY_ALIAS") ?: "photos"
            keyPassword = System.getenv("SIGNING_KEY_PASSWORD") ?: "prototype"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("shared")
        }
        release {
            // 쓰지 않는 코드·리소스를 빼서 APK 용량을 줄인다
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("shared")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")

    implementation("io.coil-kt:coil-compose:2.7.0")

    // 온디바이스 분석 (모델이 앱 안에 포함되는 bundled 버전)
    implementation("com.google.mlkit:face-detection:16.1.7")
    implementation("com.google.mlkit:image-labeling:17.0.9")
}
