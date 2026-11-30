plugins {
    // AGP 9 自带 Kotlin 支持，不能再显式应用 org.jetbrains.kotlin.android
    // （否则构建直接报错，见 ADR-006）。
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// 版本与签名由环境变量注入，CI 发布时从 tag 与 Secrets 取值（见 ADR-014）。
// 本机通过 scripts/env.sh 自动引入 ~/.pulse-signing/pulse-signing-env.sh，
// 所以 debug 与 release 用同一套签名，可以直接覆盖安装已装过的包。
// 不设这些变量时 debug 走默认 debug keystore、release 包不签名。
val releaseKeystore: String? = System.getenv("PULSE_KEYSTORE")

android {
    namespace = "io.github.melos.pulse"
    // Miuix 0.9.5-rc02 的 AAR 声明 minCompileSdk=37 / minCompileMinorSdk=2，
    // 必须用 AGP 9 的 compileSdk 块表达 37.2，写 compileSdk = 37 会被拒绝。
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    // 必须显式指定：本机只装了 36.0.0，不写会触发 Gradle 自动下载缺失组件
    // （代理会吞掉 dl.google.com，见 scripts/env.sh）
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "io.github.melos.pulse"
        minSdk = 26
        targetSdk = 37
        versionCode = (System.getenv("PULSE_VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("PULSE_VERSION_NAME") ?: "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("PULSE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("PULSE_KEY_ALIAS")
                keyPassword = System.getenv("PULSE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            // 本机开发包也用正式签名：签名不同的 APK 不能覆盖安装，
            // 否则每次装 debug 包都要先卸载（本地数据一起没）。
            if (releaseKeystore != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        release {
            // R8：裁剪 + 优化 + 混淆 + 资源裁剪。Compose/Miuix/Coil/OkHttp/kotlinx-serialization
            // 都自带 consumer rules；本项目自己需要保留的只有 manifest 里的组件（AGP 自动处理）
            // 与反射入口，见 proguard-rules.pro。
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseKeystore != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        // 本机只有 JDK 21；AGP 9 的内置 Kotlin 会把 jvmTarget 对齐到这个值
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    sourceSets {
        getByName("main").java.srcDirs("src/main/kotlin")
        getByName("test").java.srcDirs("src/test/kotlin")
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    testOptions {
        // WebSocketConnection 里的 android.util.Log 在 JVM 测试中是桩，让它返回默认值而不是抛异常
        unitTests.isReturnDefaultValues = true
        unitTests.all {
            // Gradle 默认不把环境变量传给测试 JVM，集成测试（GOTIFY_E2E=1）需要它们
            listOf("GOTIFY_E2E", "GOTIFY_URL", "GOTIFY_CLIENT_TOKEN", "GOTIFY_APP_TOKEN")
                .forEach { key -> System.getenv(key)?.let { it1 -> it.environment(key, it1) } }
        }
    }
}

dependencies {
    // Compose 版本必须 ≥ Miuix 内部依赖的 1.13.0-rc01，否则 Gradle 会把它升回 rc01。
    // 不再使用 compose-bom：BOM 停留在 1.8，混用会让 ui 与 foundation 版本打架。
    val composeVersion = "1.13.0"
    val miuixVersion = "0.9.5-rc02"

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    // lifecycle 2.11.0 / serialization 1.13.0 是 miuix-nav 0.9.5-rc02 自身要求的版本，
    // 显式写出来，避免依赖被静默升级（AGP 9 的依赖校验对版本漂移很敏感）
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("androidx.lifecycle:lifecycle-service:2.11.0")

    implementation("androidx.compose.ui:ui:$composeVersion")
    implementation("androidx.compose.ui:ui-graphics:$composeVersion")
    implementation("androidx.compose.foundation:foundation:$composeVersion")
    implementation("androidx.compose.ui:ui-tooling-preview:$composeVersion")
    debugImplementation("androidx.compose.ui:ui-tooling:$composeVersion")

    implementation("top.yukonga.miuix.kmp:miuix-ui-android:$miuixVersion")
    implementation("top.yukonga.miuix.kmp:miuix-preference-android:$miuixVersion")
    implementation("top.yukonga.miuix.kmp:miuix-icons-android:$miuixVersion")
    // 512 个玻璃图标（含 MarkAllAsRead / MarkAsRead / GridView 等 miuix-icons 里没有的字形）
    implementation("top.yukonga.miuix.kmp:miuix-glass-icons-android:$miuixVersion")
    // 玻璃顶栏 / 玻璃按钮（miuix-blur 的 minSdk 是 33，manifest 里 overrideLibrary 放行，
    // 运行时用 Build.VERSION 判断，低于 33 回退普通顶栏）
    implementation("top.yukonga.miuix.kmp:miuix-glass-android:$miuixVersion")
    // 路由与转场：NavDisplay 默认就是 HyperOS 的整页滑动 + 四分之一视差 + 系统预测式返回
    implementation("top.yukonga.miuix.kmp:miuix-nav-android:$miuixVersion")

    // CommonMark + GFM 解析器（表格 / 删除线 / 任务列表 / 裸链接），渲染由我们自己做
    implementation("org.commonmark:commonmark:0.33.0")
    implementation("org.commonmark:commonmark-ext-gfm-tables:0.33.0")
    implementation("org.commonmark:commonmark-ext-gfm-strikethrough:0.33.0")
    implementation("org.commonmark:commonmark-ext-task-list-items:0.33.0")
    implementation("org.commonmark:commonmark-ext-autolink:0.33.0")

    // Markdown 图片加载（自动注册 OkHttp fetcher，复用项目已有的 OkHttp 生态）
    implementation("io.coil-kt.coil3:coil-compose:3.6.3")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.6.3")

    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}
