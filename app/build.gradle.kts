import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 跨平台安全的 keytool 路径查找（兼容 win/linux/mac，且规避路径带空格问题）
fun getKeytoolPath(): String {
    val javaHome = System.getProperty("java.home")
    val osName = System.getProperty("os.name").lowercase()
    val keytoolName = if (osName.contains("win")) "keytool.exe" else "keytool"
    val keytool = File(javaHome, "bin/$keytoolName")
    if (!keytool.exists()) {
        throw IllegalStateException("无法定位 keytool，路径: ${keytool.absolutePath}")
    }
    return keytool.absolutePath
}

// 安全自动生成签名
fun autoGenerateReleaseKeystore() {
    val keystoreFile = file("kit_release.jks")
    if (keystoreFile.exists()) return

    try {
        val keytool = getKeytoolPath()
        val process = ProcessBuilder(
            keytool,
            "-genkeypair", "-v",
            "-keystore", keystoreFile.absolutePath,
            "-alias", "kit",
            "-keyalg", "RSA",
            "-keysize", "2048",
            "-validity", "10000",
            "-storepass", "kit123456",
            "-keypass", "kit123456",
            "-dname", "CN=Kit FileManager, OU=OpenSource, O=Kit, L=City, S=State, C=CN"
        ).redirectErrorStream(true).start()

        val output = process.inputStream.bufferedReader().readText()
        if (process.waitFor() == 0) {
            println(">>> 跨平台自动生成发布签名成功: ${keystoreFile.absolutePath}")
        } else {
            println(">>> 自动生成签名输出: $output")
        }
    } catch (e: Exception) {
        println(">>> 自动生成签名跳过（${e.message}），不影响构建。")
    }
}

android {
    namespace = "com.kit.filemanager"
    compileSdk = 35
    buildToolsVersion = "34.0.0"

    defaultConfig {
        applicationId = "com.kit.filemanager"
        minSdk = 21
        targetSdk = 28
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        create("release") {
            // 尝试自动生成
            autoGenerateReleaseKeystore()

            val keystoreFile = file("kit_release.jks")
            if (keystoreFile.exists()) {
                storeFile = keystoreFile
                storePassword = "kit123456"
                keyAlias = "kit"
                keyPassword = "kit123456"
            } else {
                println(">>> 警告：未找到 Release 签名文件，构建将使用 debug 签名兜底。")
            }
        }
    }

    buildTypes {
        // Debug 版固定用 debug 签名
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }

        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (file("kit_release.jks").exists()) {
                signingConfigs.getByName("release")
            } else {
                println(">>> 无法使用 Release 签名，已切换到 Debug 签名继续构建。")
                signingConfigs.getByName("debug")
            }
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
        viewBinding = true
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation("androidx.fragment:fragment-ktx:1.6.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-livedata-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.activity:activity-ktx:1.8.2")
}