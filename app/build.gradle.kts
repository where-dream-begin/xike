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
        // 0.4.25：读题后先确认题干（可编辑+unsure 高亮）、读题改结构化 JSON、截断检测与 OCR 上限 2000
        // 0.4.26：读图失败自动探针补救、读题模型独立指定、本地四角透视矫正（2048 裁剪）
        // 0.4.27：新增用户指引页与权限中心（全部授权集中一页）、AI 讲题自定义倍速
        // 0.4.28：讲题动画优化、厂商自启动检测、取消保活自检对进入待办页的拦截
        // 0.4.29：讲题播放状态机、分屏式滚动讲解区、当前步骤手风琴与自动滚动、字幕渐进平滑
        // 0.4.30：重组隔离（叶子组件）、光标闪烁/思考动效、TTS 预取双缓冲、滚动防打断与定位修复
        // 0.4.31：函数图像不再空白（淡色整线预览+描线）、公式 Unicode 排版、步骤标题/提示/板书高亮卡片
        // 0.4.32：接入本地 KaTeX（WebView 离线渲染），题干/答案/板书支持完整 LaTeX 公式排版
        // 0.4.33：互动讲题闭环（没听懂重讲/追问多轮、随堂小测、变式题、错题本沉淀）
        // 0.4.34：独立复算校验答案（与参考答案比对，不一致时提示待核对）
        // 0.4.35：个人本地知识库检索（错题本/复习卡片注入备课与追问）
        // 0.4.36：解法思路择优（备课给多种解法，主推主线+备选折叠，讲题页展示解法卡片）
        // 0.4.37：提前结束番茄钟（<1 分钟不计入）、开始/停止待办与学习工具、待办 AI 拍照/上传选择、手机厂商差异化保活
        // 0.4.38：互动讲题升级——错答留存与原地订正、先想一想、换我来讲、图形公式联动、就地追问与全局回看
        // 0.4.39：课堂感布局——原题顶部固定锚点、延伸卡片、红笔批改动画、手写批注、拖动回放、能力热力图与错因报告
        // 0.4.40：极简讲题——备课完成页只留「开始授课」，移除动画/视频/配图；点开始进入一步一屏板书讲解界面
        // 0.4.41：板书自动播放——逐句逐字书写 + TTS 实时朗读 + 实时字幕；讲到需要动画时自动滑上动画舞台演示再滑回
        // 0.4.46：讲题板书朗读改为云端 TTS 优先（Edge 微软云），首句合成完成后再开始板书；失败自动回退系统 TTS；下句预取并按音频时长节奏逐字板书
        // 0.4.47：AI JSON 稳定性（抽取→修复→校验→带错重试→降级日志）、备课上下文裁剪与纯文本降级、护眼灰度（本应用灰度 + 其他应用悬浮遮罩）
        // 0.4.48：数据看板新增「前台应用使用时长」区块（今天 / 本周 / 本月，按应用排行 + 占比条，支持使用情况访问授权引导）
        // 0.4.49：修复护眼灰度遮罩导致其他应用无法正常操作（遮罩不透明度移到 LayoutParams.alpha、去掉 LAYOUT_NO_LIMITS、忽略自身遮罩窗口事件）
        // 0.4.50：护眼灰度优先系统级真灰度（WRITE_SECURE_SETTINGS + Settings.Secure）；有 Termux 时一键自动完成无线调试配对与 pm grant，无 Termux 自动降级遮罩
        // 0.4.51：设置页应用内下载更新（实时进度条、镜像回退、APK 校验），下载完成自动拉起系统安装器，首次引导「安装未知应用」并在授权返回后自动继续安装
        // 0.4.52：修复板书原始 LaTeX/Markdown 源码外露（\text{中文} 截断、formula 误填整段板书、board 用纯文本渲染）；用户追问/没听懂时自动收起面板并在黑板上分两步继续写
        // 0.4.53：老师手写批注（波浪线/方框/圈出/荧光笔/下划线/双下划线 + 短旁批），随文字稿同步标注文字稿与原题题干；讲完自动进入「课堂小结」（关键方法 + 全课归纳）
        // 0.4.54：批注笔迹改为拟人手绘——随机抖动/振幅漂移、倾斜、收笔出头、圈画绕过头、双线复描与荧光笔叠涂，文字稿与题干同步生效
        // 0.4.55：讲题结构化输出升级——支持 response_format=json_schema（不支持自动退回 json_object 并记忆），解析修复后统一过 schema 校验并带具体问题反馈重试，追问缺字段也自动重试
        // 0.4.56：规范题/骨架与备课首段接入 SSE 流式输出，半截 JSON 实时解析并边生成边渲染（Partial 预览）；流式不支持/失败自动回退非流式
        // 0.4.57：流式链路真机验证与诊断日志（LectureStream：内容增量数/字数/耗时/回退原因），覆盖 SSE 预览与推理模型空 content 自动回退非流式
        // 0.4.58：批注改为逐笔绘制动画——随文字稿实时描画，笔尖亮点跟着走、主笔/复描/第二圈依次落笔、荧光笔从左往右扫，旁批在笔画完成后出现
        // 0.4.59：备课三级流式（大纲骨架 → 第 1 步分镜 → 后台预取 2、3 步）；检索与大纲/复算与备课全部并行不阻塞，检索结果注入分镜 prompt
        // 0.4.60：重点公式框超宽时支持左右滑动查看——按公式自然宽度排版、上报宽度，超出即横向滚动并显示「↔ 左右滑动」提示
        // 0.4.61：讲完已生成分镜但后续仍在生成时停在「正在思考」等待续播，不再提前蹦出课堂小结；新增 AI 错误库（智能归类 + 同类去重持久化），备课/规范题前先注入历史易错提醒
        // 0.4.62：非严格模式待办倒计时可提前结束（≥1min 计入今日待办时长，<1min 丢弃）；错误库增加 90 天半衰期降权、模型升级已修复标记、保留双原始样本、高频易错字段反向预防；看板今日专注轴实时刷新进行中会话
        // 0.4.63：修复待办计时完成（待办完成）后不显示复盘的问题；复盘升级为教练式四场景两轮追问（观察→1 个关键问题→追问→可执行建议+行动规则），行动规则写入长期记忆并在下次 AI 待办规划时注入
        // 0.4.68：全模块体检修复（对照 mistake.md E-230~E-232）：① 上传资料加 50MB 体积上限（体积已知预检 + 未知体积读中途拦截），选择器误选大视频不再 OOM 崩溃；② parseYuanToCents 改字符串分段解析，修复 4.35/2.05/0.29 类金额经 toDouble()*100 截断少记 1 分；③ 删除待办/删除整组循环待办级联清理其 todospace 文档（deleteSourcesForTodo 此前零调用），summary 总结保留
        // 0.4.69：AI 讲题专项深度优化（对照 doc/version.md 0.4.69）：① 语音修复——暂停不再置 spokenCursor=-1（消除恢复时整句重读）、系统 TTS 改 QUEUE_FLUSH + 主循环发声前 narrator.stop()（消除句句堆积重复朗读与云/本地 TTS 同时出声冲突）；② 板书重构——板书行只写 cue.board 短板书，say 长文字稿退到字幕与全屏文字稿（点字幕弹出全屏文字稿并自动暂停、关闭自动恢复，批注/短板书与文字稿逐句对应）；③ 上下文连贯——备课与续写 prompt 加承接过渡硬约束，续写喂上一步完整结尾；④ 互动增强——关键知识点讲完自动弹「跟上了吗」（跟上了→按序推 1 道随堂练习；没跟上→重讲本步），复用备课 quickChecks，每课最多 2 次
        versionCode = 472
        versionName = "0.4.72"
    }

    buildTypes {
        release {
            // 沿用历史发布包签名（Android Debug 证书，与 v0.4.36 GitHub Release 一致），保证可直接覆盖安装
            signingConfig = signingConfigs.getByName("debug")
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
