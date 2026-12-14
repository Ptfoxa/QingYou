plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.qingyou.swpu"
    // compileSdk 37.2：Miuix 0.9.5-rc05 的 AAR 元数据要求（android.newDsl=false 下用字符串版本）
    compileSdkVersion("android-37.2")

    defaultConfig {
        applicationId = "com.qingyou.swpu"
        minSdk = 26
        targetSdk = 36
        versionCode = 8
        versionName = "0.4.4"
        // 按用户偏好仅构建 arm64-v8a（真机目标）
        ndk {
            abiFilters.add("arm64-v8a")
        }
    }

    // 正式签名：密钥与密码都不入库。自备 release/keystore/qingyou-release.jks，
    // 并在用户级 gradle.properties 里提供 QINGYOU_RELEASE_STORE_PASSWORD（可选
    // QINGYOU_RELEASE_KEY_ALIAS，默认 qingyou）、QINGYOU_RELEASE_KEY_PASSWORD。
    // 两者缺任一项 → release 回退 debug 签名，保证克隆后 assembleRelease 直接可跑。
    val releaseKeystore = file("../release/keystore/qingyou-release.jks")
    val hasReleaseSigning = releaseKeystore.exists() &&
        providers.gradleProperty("QINGYOU_RELEASE_STORE_PASSWORD").orNull != null
    signingConfigs {
        create("previewTest") {
            initWith(getByName("debug"))
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
        create("release") {
            // Keep META-INF signatures for installers that also inspect JAR entries.
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
            if (hasReleaseSigning) {
                storeFile = releaseKeystore
                storePassword = providers.gradleProperty("QINGYOU_RELEASE_STORE_PASSWORD").orNull
                keyAlias = providers.gradleProperty("QINGYOU_RELEASE_KEY_ALIAS").orNull ?: "qingyou"
                keyPassword = providers.gradleProperty("QINGYOU_RELEASE_KEY_PASSWORD").orNull
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".preview"
        }
        release {
            // R8 裁剪 + 资源收缩：未裁剪时三个 dex 合计约 50MB，
            // dexopt 生成的 vdex 等比跟着膨胀（实测 49MB），是平板存储占用的主项。
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("preview") {
            initWith(getByName("release"))
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            applicationIdSuffix = ".preview"
            signingConfig = signingConfigs.getByName("previewTest")
            matchingFallbacks += listOf("release")
        }
    }

    sourceSets {
        getByName("preview") {
            res.srcDir("src/debug/res")
        }
    }

    androidResources {
        // 仅保留中英文：AndroidX / Material 的 AAR 携带上百种语言资源
        localeFilters += listOf("zh", "en")
    }

    packaging {
        resources {
            // SM2/SM4 使用 lightweight 引擎；这五项属于未使用的 Picnic / X.509 诊断。
            // Java 资源不会随 R8 代码裁剪移除，合计会给 APK 增加约 1.23 MB。
            // 仅排除已核实无调用的资源，不通配删除许可证或其他算法资源。
            excludes += setOf(
                "org/bouncycastle/pqc/crypto/picnic/lowmcL1.bin.properties",
                "org/bouncycastle/pqc/crypto/picnic/lowmcL3.bin.properties",
                "org/bouncycastle/pqc/crypto/picnic/lowmcL5.bin.properties",
                "org/bouncycastle/x509/CertPathReviewerMessages.properties",
                "org/bouncycastle/x509/CertPathReviewerMessages_de.properties",
            )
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
}

androidComponents {
    listOf("debug", "preview").forEach { previewType ->
        onVariants(selector().withBuildType(previewType)) { variant ->
            variant.outputs.forEach { output ->
                output.versionCode.set(12)
                output.versionName.set("0.4.4-preview")
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

dependencies {
    // Compose 基础（BOM 统一版本；Miuix 0.9.5-rc05 需要 2026.11 起的 Compose）
    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation("androidx.core:core-ktx:1.19.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // 生命周期
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")

    // 网络（OkHttp + Cookie 会话）
    implementation("com.squareup.okhttp3:okhttp:5.5.0")

    // 偏好存储（DataStore）与凭据加密存储
    implementation("androidx.datastore:datastore-preferences:1.2.1")
    implementation("androidx.security:security-crypto:1.1.0")

    // 液态玻璃效果库（调研验证：Kotlin 2.4.10 编译的 KMP 库，minSdk 21）
    implementation("io.github.kyant0:backdrop:2.0.1")
    // backdrop 以 implementation 发布 shapes（Capsule 等形状），需显式引入
    implementation("io.github.kyant0:shapes:1.2.1")

    // Miuix 0.9.5-rc05：菜单/弹层等组件逐步迁入，Glass 组件优先
    implementation("top.yukonga.miuix.kmp:miuix-glass-android:0.9.5-rc05")
    implementation("top.yukonga.miuix.kmp:miuix-ui-android:0.9.5-rc05")
    implementation("top.yukonga.miuix.kmp:miuix-icons-symbol-android:0.9.5-rc05")
    // 弹层返回处理需要编译期可见（miuix-glass 以 implementation 引入该库）
    implementation("androidx.navigationevent:navigationevent-compose:1.2.0")

    // 国密 SM2/SM4：只调用 lightweight API，不注册完整 BouncyCastleProvider；由 R8 裁剪代码。
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")

    // 测试
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.11.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
