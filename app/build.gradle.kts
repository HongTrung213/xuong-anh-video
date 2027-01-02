import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Khóa ký nằm ngoài git: keystore.properties gồm file, password, alias.
val signing = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "vn.xuong.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "vn.xuong.app"
        minSdk = 29
        targetSdk = 36
        versionCode = 6
        versionName = "1.5"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // Điện thoại dùng chip ARM. Chạy máy ảo thì thêm -Pabi=x86_64.
    val abi = (findProperty("abi") as String?)?.split(',') ?: listOf("arm64-v8a", "armeabi-v7a")
    defaultConfig { ndk { abiFilters += abi } }
    signingConfigs {
        if (signing.containsKey("file")) create("release") {
            storeFile = file(signing.getProperty("file"))
            storePassword = signing.getProperty("password")
            keyAlias = signing.getProperty("alias")
            keyPassword = signing.getProperty("password")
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
    buildFeatures { compose = true }
    androidResources { localeFilters += listOf("vi", "en"); noCompress += listOf("onnx", "bin") }
    // AiTest chạy mô hình thật ngay trên máy tính. Bộ nghe cần thư viện dựng cho máy tính: -Pnghe=<thư mục chứa libnghe.so>.
    testOptions.unitTests {
        isIncludeAndroidResources = true
        all { t -> t.maxHeapSize = "3g"; t.systemProperty("java.library.path", findProperty("nghe") ?: ""); t.systemProperty("ket.qua", layout.buildDirectory.dir("ai").get().asFile.path); t.systemProperty("thu", findProperty("thu") ?: "") }
    }
    // Nén thư viện AI trong APK: file tải về nhỏ hơn khoảng 40 MB, đổi lại lúc cài tốn thêm chỗ trên máy.
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"; jniLibs.useLegacyPackaging = true; dex.useLegacyPackaging = true }
}

// Bài thử trên máy tính dùng bản ONNX Runtime của máy tính
configurations.matching { it.name.endsWith("UnitTestRuntimeClasspath") }.configureEach { exclude(group = "com.microsoft.onnxruntime", module = "onnxruntime-android") }

dependencies {
    val media3 = "1.11.2"
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-transformer:$media3")
    implementation("androidx.media3:media3-effect:$media3")
    implementation("androidx.media3:media3-common:$media3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18")
    testImplementation("androidx.test:core:1.7.0")
    testRuntimeOnly("com.microsoft.onnxruntime:onnxruntime:1.32.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
