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

// 签名来源（优先级）：
//   1) 项目根 keystore.properties（Android Studio 直接 Run 用；本地文件，已 git 忽略）
//   2) RELEASE_* 环境变量（CI 用）
// keystore 路径与密码绝不写进仓库。
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(propKey: String, envKey: String): String? =
    keystoreProps.getProperty(propKey)?.takeIf { it.isNotBlank() } ?: System.getenv(envKey)

val releaseStoreFile: String? = signingValue("storeFile", "RELEASE_KEYSTORE_PATH")
val releaseStorePassword: String? = signingValue("storePassword", "RELEASE_KEYSTORE_PASSWORD")
val releaseKeyAlias: String? = signingValue("keyAlias", "RELEASE_KEY_ALIAS")
val releaseKeyPassword: String? = signingValue("keyPassword", "RELEASE_KEY_PASSWORD")

android {
    namespace = "me.jegxiao.temprain"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "me.jegxiao.temprain"
        minSdk = 24
        targetSdk = 37
        versionCode = 6
        versionName = "1.5"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "QWEATHER_KEY", "\"$qweatherKey\"")
        // debug 包是否复用 release 签名（APP 内自更新据此判断能否直接覆盖安装）
        buildConfigField("boolean", "DEBUG_RELEASE_SIGNED", "false")
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        create("release") {
            if (!releaseStoreFile.isNullOrBlank()) {
                storeFile = file(releaseStoreFile)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            // 有 release 签名时，debug 包也用它 —— Android Studio Run 出来的包与
            // GitHub Release APK 同签名，可互相覆盖安装、保留应用数据（分册规范）。
            signingConfigs.findByName("release")
                ?.takeIf { it.storeFile != null }
                ?.let {
                    signingConfig = it
                    buildConfigField("boolean", "DEBUG_RELEASE_SIGNED", "true")
                }
        }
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