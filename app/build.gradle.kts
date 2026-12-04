plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    //添加GMS模块用于FCM
    id("com.google.gms.google-services")
}

/**
 * 签名材料只从环境变量或本机 gradle.properties 读，仓库里既没有 keystore 也没有口令。
 *
 * 优先级：环境变量 > 命令行 -P > 项目 gradle.properties > ~/.gradle/gradle.properties。
 * CI 用 secrets 注入环境变量；本机写 ~/.gradle/gradle.properties 最省事（见 docs/signing.md）。
 */
fun signingMaterial(name: String): String? =
    (System.getenv(name) ?: project.findProperty(name) as String?)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

/** 老式 JKS 的魔数判定；读不出来时按 PKCS12 处理。 */
fun java.io.File.isJksKeystore(): Boolean = runCatching {
    inputStream().use { input ->
        val magic = ByteArray(4)
        input.read(magic) == 4 &&
            magic.contentEquals(byteArrayOf(0xFE.toByte(), 0xED.toByte(), 0xFE.toByte(), 0xED.toByte()))
    }
}.getOrDefault(false)

val signingKeystoreFile = signingMaterial("CHAHUA_KEYSTORE_FILE")
val signingStorePassword = signingMaterial("CHAHUA_KEYSTORE_PASSWORD")
val signingKeyAlias = signingMaterial("CHAHUA_KEY_ALIAS")
val signingKeyPassword = signingMaterial("CHAHUA_KEY_PASSWORD")

/**
 * keystore 是不是老式 JKS（首 4 字节魔数 `FE ED FE ED`）。
 *
 * PKCS12 不支持独立的密钥口令，keytool 会直接忽略 `-keypass`，所以对 PKCS12
 * 一律用库口令当密钥口令——写错一个口令就会得到 "Given final block not properly padded"。
 */
val signingKeystoreIsJks: Boolean = signingKeystoreFile
    ?.let { runCatching { file(it).exists() && file(it).isJksKeystore() }.getOrDefault(false) }
    ?: false

val effectiveKeyPassword = if (signingKeystoreIsJks) signingKeyPassword else signingStorePassword

/** 关键要素齐全且 keystore 真实存在时才算「可签名」，否则回退到默认行为。 */
val hasAppSigning = signingKeystoreFile != null &&
    file(signingKeystoreFile).exists() &&
    signingStorePassword != null &&
    signingKeyAlias != null &&
    effectiveKeyPassword != null

android {
    namespace = "net.paigu.chahua"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "net.paigu.chahua"
        minSdk = 24
        targetSdk = 36
        versionCode = 10
        versionName = "1.5.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasAppSigning) {
            create("release") {
                storeFile = file(signingKeystoreFile!!)
                storePassword = signingStorePassword
                keyAlias = signingKeyAlias
                keyPassword = effectiveKeyPassword
            }
        }
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
            if (hasAppSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            // debug 与 release 共用同一张证书：
            // 1) 模拟器 / 真机上可以直接覆盖安装正式包，不用先卸载（数据不丢）；
            // 2) 域名校验 assetlinks.json 里的指纹对 debug 包同样成立，App Links 才能真正验证通过；
            // 3) 代价是 debug 包不能当"随便外发"的临时包看待——它带着正式证书。
            // 没有配置签名材料时保持 Android 默认的 debug.keystore，不影响新克隆的仓库。
            if (hasAppSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("x86", "x86_64", "armeabi-v7a", "arm64-v8a")
            isUniversalApk = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.browser)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coil.compose)
    implementation(libs.coil.gif)
    implementation(libs.coil.network.okhttp)
    implementation(libs.coil.svg)
    implementation(libs.avif.coder.coil)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.effect)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.emoji2.emojipicker)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.window)
    //添加Firebase
    implementation(platform("com.google.firebase:firebase-bom:35.2.0"))
    implementation("com.google.firebase:firebase-messaging")
    //引用了 Firebase BoM 之后，BOM 会自动将各个 Firebase 库映射为相互兼容的版本，不用手动逐个填写版本号
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
