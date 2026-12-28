plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    jacoco
}

android {
    namespace = "com.tomato.clock"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.tomato.clock"
        minSdk = 26
        targetSdk = 36
        // 0.4.12：用户画像补记忆 / 能力 / 多维综合评定（0.4.11 起版本号真正打进 APK）
        // 0.4.14：工具调用句中标点后漏解析、历史协议泄漏清理与写入幂等
        // 0.4.15：畸形工具参数不泄漏 + 番茄循环拆解/自动休息/续轮 + 空间 MD 编辑
        // 0.4.16：AI 讲题图片识别修复（自动借用多模态模型 / 能力补齐 / 全分辨率拍照）
        // 0.4.17：AI 讲题真实进度时间线 + 题图预裁框（自动/手动） + 各环节优化
        // 0.4.18：全项目 bug 排查修复（番茄钟并发/后台推进、每日总结兜底逻辑、提醒排程容错、前台服务/悬浮窗、笔记照片异常、备份路径安全）
        // 0.4.19：继续优化（备份全量表 + zip 限制、聊天停止保留草稿与重试清旧失败气泡、Termux 提醒来源校验、后台下一轮前台服务同步）
        // 0.4.20：系统排程同步修复（日界线改后重排总结闹钟、恢复备份后同步闹钟与小组件、断开健康同步取消后台闹钟、总结触发时校验自动开关）
        // 0.4.21：循环待办专属优化（列表聚拢排序、真实进度条与剩余轮数、删轮重排/整组删除、列表内手动拆成番茄循环、番茄推进跳轮容错）
        // 0.4.22：循环待办堆叠显示（同组多轮默认折叠为一张叠层卡，显示当前轮，可展开全部轮次）
        // 0.4.23：审查建议落地（加密备份、支付脱敏与通道健康看板、排程中枢、自动更新+大陆镜像、日总结预算联动、整组删除确认）
        // 0.4.24：更新检查对未发布 Release 的仓库给出明确说明并回退版本 tag，避免只报 HTTP 404
        versionCode = 424
        versionName = "0.4.24"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// Health Connect 的传递约束会把 listenablefuture 顶成 empty 空包，CameraX 因此丢失 ListenableFuture；
// 统一改用 Guava Android 版提供 ListenableFuture，并排除空的 listenablefuture 避免重复类。
configurations.configureEach {
    exclude(group = "com.google.guava", module = "listenablefuture")
    resolutionStrategy.force("com.google.guava:guava:32.0.0-android")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.coroutines.android)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    implementation(libs.datastore.preferences)
    implementation(libs.serialization.json)
    implementation(libs.okhttp)
    testImplementation(libs.mockwebserver)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.androidx.lifecycle.viewmodel.compose)   // 005 E-009：§3.5 viewModel{} 工厂所需（007 T1 亦需，勿重复）
    implementation(libs.camera.camera2)      // 012 T1：CameraX 拍照（camera2/lifecycle/view + coil 共 4 行）
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.coil.compose)
    implementation(libs.glance.appwidget)   // 019 T1：桌面小组件（toml glance 1.2.0 已有）
    implementation(libs.health.connect.client) // 2026-12-26：Health Connect 睡眠读取（Gadgetbridge 经其同步）
    // 提供 ListenableFuture（CameraX 需要）；guava 的 Android 变体避免 java.* 冲突，listenablefuture 已在上面排除
    implementation("com.google.guava:guava:32.0.0-android")
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.incremental", "true")
    arg("room.generateKotlin", "true")
}

jacoco {
    toolVersion = "0.8.13"
}

tasks.withType<Test>().configureEach {
    configure<org.gradle.testing.jacoco.plugins.JacocoTaskExtension> {
        isIncludeNoLocationClasses = true
        excludes = listOf("jdk.internal.*")
    }
}

tasks.register<org.gradle.testing.jacoco.tasks.JacocoReport>("jacocoTestReport") {
    dependsOn("testDebugUnitTest")
    reports {
        xml.required.set(true)   // 000 §7 全局收尾：机器可读覆盖率对表
        html.required.set(true)
        html.outputLocation.set(layout.buildDirectory.dir("reports/jacoco"))
    }
    classDirectories.setFrom(
        fileTree(layout.buildDirectory.dir("tmp/kotlin-classes/debug")) {
            exclude("**/R.class", "**/R$*.class", "**/BuildConfig.*", "**/Manifest*.*")
        }
    )
    sourceDirectories.setFrom(files("src/main/java"))
    executionData.setFrom(fileTree(layout.buildDirectory) { include("jacoco/testDebugUnitTest.exec") })
}
