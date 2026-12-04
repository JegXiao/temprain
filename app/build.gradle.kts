import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

// 和风天气 API Key 从 local.properties（已被 .gitignore）读取，绝不进源码/仓库。
// 拉取本项目后：在 local.properties 中加一行 QWEATHER_KEY=你的key 再编译。
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val qweatherKey: String = localProps.getProperty("QWEATHER_KEY") ?: ""

// release 签名只从环境变量读（本地/CI 同一套变量名），keystore 与密码永不入库。
// 未设置 RELEASE_KEYSTORE_PATH 时 release 产物为 unsigned，不影响 debug/本地开发。
val releaseKeystorePath: String? = System.getenv("RELEASE_KEYSTORE_PATH")

android {
    namespace = "me.jegxiao.temprain"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "me.jegxiao.temprain"
        minSdk = 24
        targetSdk = 37
        versionCode = 5
        versionName = "1.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "QWEATHER_KEY", "\"$qweatherKey\"")
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        create("release") {
            if (!releaseKeystorePath.isNullOrBlank()) {
                storeFile = file(releaseKeystorePath)
                storePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfigs.findByName("release")
                ?.takeIf { it.storeFile != null }
                ?.let { signingConfig = it }
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}