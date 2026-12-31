# 错误记录（doc/mistake.md）

> 维护规则：索引编号升序排列；含错误原文、原因、解决方法；未解决标注「待解决」。

| 索引 | 日期 | 所属任务 | 状态 | 摘要 |
|------|------|---------|------|------|
| E-001 | 2026-12-25 | 001-T1 | 已解决 | T1 验证 `gradlew help` 因根 build.gradle.kts 引用尚未落盘的 `libs` 目录报 Unresolved reference |
| E-002 | 2026-12-25 | 001-T3 | 已解决（延至 T7 后复跑） | T3 阶段跑 `:app:jacocoTestReport` 因 strings/themes/图标资源未落盘导致 processDebugResources 资源链接失败 |
| E-003 | 2026-12-25 | 002-T14 | 已解决 | BudgetReportRepositories 调用 `dao.insert(...)` 报 Unresolved reference（BudgetDao 方法名为 insertEntry/insertPlan） |
| E-004 | 2026-12-25 | 003-T2 | 已解决（规格笔误，已上报） | 003 §3.2 AppSettings 代码块 `todoSortMode` 行末缺逗号，照抄无法编译 |
| E-005 | 2026-12-25 | 003-T6 | 已解决 | Robolectric 无 AndroidKeyStore provider；测试违反 003 §6 约定直接测了真实加密器，已按规格改用 FakeCryptoManager |
| E-006 | 2026-12-25 | 003-T6 | 已解决 | Robolectric 默认 SDK_INT=23，DataStore 走 File.renameTo，Windows 覆盖已存在目标必失败；改为 @Config(sdk=[26]) 走 Files.move |
| E-007 | 2026-12-25 | 004-T4 | 已解决（规格笔误，已上报） | 004 §3.2 代码块 import 列表缺 `kotlinx.serialization.json.JsonObject`，但接口返回类型 `AiResult<JsonObject>` 用到，逐字落盘会编译失败 |
| E-008 | 2026-12-25 | 005-T3 | 已解决（规格笔误，已上报） | 005 §3.2 代码块两类笔误：① `ChatMessage` content 传裸 String，未按 000 §3.3 冻结契约包 `ChatContent.Text(...)`（4 处）② import 列表漏 `long`、`double` 扩展属性 |
| E-009 | 2026-12-25 | 005-T5 | 已解决（规格遗漏，已上报） | 005 §3.5 给出 `viewModel { }` 工厂代码但 §5 依赖表未列 `lifecycle-viewmodel-compose`（007 T1 才加），T5 落盘需在 build.gradle.kts 补 1 行 |
| E-010 | 2026-12-25 | 005-T6 | 已解决 | TodoDialogs 优先级下拉用 `ExposedDropdownMenuBox`（material3 实验 API），缺 `@OptIn(ExperimentalMaterial3Api::class)` 编译报错 5 处 |
| E-011 | 2026-12-25 | 005-§7 真机验证 | 已解决 | 真机点「添加」后 ManualAddDialog 不关闭，连点 3 次入库 3 条重复待办；GenerateDialog 生成成功后同样不关闭 |
| E-012 | 2026-12-25 | 005-§7 真机验证 | 已解决（改以截图目验为准） | 真机为被真人同时使用的云真机（huzhenhua 串流 app/QQ 通知/人工操作并行），uiautomator dump 与 screencap 状态互相矛盾、adb 注入点击时灵时不灵 |
| E-013 | 2026-12-25 | 007-T5 | 已解决（规格笔误，已上报） | 007 §3.3 import `com.tomato.clock.appContainer` 缺 `.di` 包段（扩展属性实际定义于 di/AppContainer.kt），逐字落盘编译报 Unresolved reference 2 处 |
| E-014 | 2026-12-25 | 007-§1 验收口径 | 已解决（规格交叉口径，已上报） | 007 §1 要求「AndroidManifest 相比 001 零改动、uses-permission 仍为 0」，但 004 已按其 spec 加入 INTERNET，现状恒为 1；007 实际未碰 manifest |
| E-015 | 2026-12-25 | 007-T6 真机验证 | 已解决（规格内部矛盾，已上报） | 007 §3.3 逐字代码冷启动待机显示 00:00，§1 验收却要求「待机显示 25:00」且禁止 UI 硬编码 25——两条款互相矛盾 |
| E-016 | 2026-12-25 | 008-T2 | 已解决（规格结构笔误，已上报） | 008 §3.1 把 `<queries>` 画在 `<application>` 内，AAPT 报 `unexpected element <queries> found in <manifest><application>`——Android 规范要求 queries 为 manifest 直接子元素 |
| E-017 | 2026-12-25 | 008-T3 | 已解决（前置依赖缺口，转补 006） | 008 §3.3 引用 `ReminderReceiver.CHANNEL_ID`（006 交付物）编译报 Unresolved reference 'reminder'——006 未在 M1 顺序（001→005→007）中施工，008 前置依赖缺口 |
| E-018 | 2026-12-25 | 006-T2/T3 | 已解决（任务拆解顺序瑕疵，合并验证） | 006 §6 把 T2（Scheduler）与 T3（Receiver）拆开且 T2 验证=compileDebugKotlin，但 Scheduler 引用 `ReminderReceiver::class`（T3 交付）——T2 单独编译必失败，T2+T3 合并落盘后一次编译通过 |
| E-019 | 2026-12-25 | 006-T7 | 已解决（规格代码错误，已上报） | 006 §3.8 patch③ 把 `LocalContext.current`（@Composable 属性）写进 `LaunchedEffect` 协程体，编译报 '@Composable invocations can only happen from the context of a @Composable function' L82:32 |
| E-020 | 2026-12-25 | 008-T4 | 已解决（幻觉落盘，删除重写） | 008 T4 按压缩摘要误写为 `FocusCapsuleViewModel.kt`（引用 spec 中不存在的 FocusSessionRepository/FocusCapsuleUiState），编译报 15 条 Unresolved reference——008 §6 实为 UsageProbe.kt |
| E-021 | 2026-12-25 | 008-T5 | 已解决（规格内部冲突，已上报） | 008 §3.5 写 `import android.app.Activity` + `context as Activity` 传给 `viewModel(viewModelStoreOwner=...)`，但 `android.app.Activity` 未实现 `ViewModelStoreOwner`，编译报 None of the following candidates is applicable |
| E-022 | 2026-12-25 | 009-T1 | 已解决（规格笔误，已上报） | 009 §3.1 `activityInfo.loadLabel(context)` 形参应为 PackageManager，编译报 Argument type mismatch: actual type is 'Context' |
| E-023 | 2026-12-25 | 009-T3/T4 | 已解决（规格笔误，落盘时预修正） | 009 §3.3 `import com.tomato.clock.appContainer` 缺 `.di` 包段（同 E-013）；§3.4 import 列表漏 `androidx.compose.foundation.clickable` |
| E-024 | 2026-12-25 | 010-T2 | 已解决（规格笔误，落盘时预修正） | 010 §3.2 `import com.tomato.clock.appContainer` 缺 `.di` 包段（E-013/E-023 同类第 3 次出现） |
| E-025 | 2026-12-25 | 009-§7.2 真机验证 | 已解决（环境限制，验收子项转人工） | 云真机文本注入全被拦截：`input text`/`input keyevent` 字符/`cmd aiinputtext` 均不落框（tap 正常），009 搜索过滤子项无法自动验证 |
| E-026 | 2026-12-25 | 008-§1 真机验收 | 已解决（008 交付缺陷，已修复） | 25 分钟自然走完后收不到「番茄完成」通知：`tomato_reminders` 渠道未创建时 notify 被系统静默丢弃 + UI 层 stopService 抢先移除 endAt+500ms 兜底通知任务 |
| E-027 | 2026-12-25 | 011-T3 | 已解决（规格代码错误，已上报） | 011 §3.3 submitAnswers 把 `Pair` 与 `AiResult` 混在同一 when，`result` 推断失败，编译报 `component2() ambiguous` 等 6 错 |
| E-028 | 2026-12-25 | 011-T2 | 已解决（规格笔误，已上报，E-008 同类） | 011 §3.2 ChatMessage 4 处传裸 String，000 v1.3 已冻结 `ChatContent`；另落盘时自身引号转义笔误（`\\\"\`→`\\"`）由同次编译暴露并修正 |
| E-029 | 2026-12-25 | 011-T5 | 已解决（规格拆解遗漏，已上报） | §3.4 强制待办页顶栏「报告」入口，但 §2/§6 T5 只列 2 处 patch，实际需第三签名参数 `onOpenReport` |
| E-030 | 2026-12-25 | 012-T3/T7 | 已解决（规格内部矛盾，单测实证） | 012 §3.1 落盘硬性要求块的 `?.jsonPrimitive`/`?.jsonArray` 对类型不符值抛异常（kotlinx 强转语义），与 T7 用例 topicsNotArrayMapsToParse→Failure.Parse 矛盾；实测 IAE 失败后改安全类型转换 `as?` |
| E-031 | 2026-12-25 | 012-T6 | 已解决（规格文件清单遗漏，已上报） | 012 §2 清单未列 TodoListScreen，但 §3.3 要求「待办页顶栏追加笔记入口」——顶栏实际在 TodoListScreen（spec 误记为 MainActivity）→ 实际修改 8 文件 |
| E-032 | 2026-12-25 | 013-真机 | 已解决（规格内部矛盾，真机实证） | spec addCard 落库后不刷新 current，新建卡片后复习页正文仍显示「今日无到期卡片」（头部计数已+1），与 §1「到期即出现在复习页」验收冲突 |
| E-033 | 2026-12-25 | 013-T1 | 已解决（规格引用错误，以源码为准） | 013 §3.1 FsrsScheduler 代码调用 repeat()，但 reference/FSRS-Kotlin-main 源码方法为 calculate(card):List<Grade>——按 §3.1 硬性要求以源码为准适配 |
| E-034 | 2026-12-25 | 013-T5 | 已解决（规格 import 遗漏，落盘时补） | 013 CardEditorDialog 代码用 .padding(8.dp) 但 import 列表无 androidx.compose.ui.unit.dp |
| E-035 | 2026-12-25 | 013-T1 | 已解决（参考源码适配，MIT 只读复制） | reference FSRS.kt 原文引用本工程不存在的 R.color.grad_* 资源与 Room 注解、缺 java.time.LocalDateTime import，复制时替换为字面量 0/去注解/补 import（包名换为 com.tomato.clock.domain.fsrs.fsrs，MIT 头保留） |
| E-036 | 2026-12-25 | 013-真机 | 已解决（规格内部矛盾，按数据契约修正） | 000 §4.2 实体 todoId=「由哪个待办派生；null=手动创建」，但 spec addCard 硬编码 todoId=null 且建卡调用点不传参——待办建卡永久丢失关联（真机 card3 todoId=NULL 实证） |
| E-037 | 2026-12-26 | 014-排程 | 已解决（规格代码错误，已上报） | 取消总结闹钟沿用 006 `cancelTodo`——其 PI 组件为 ReminderReceiver，与 SummaryAlarmReceiver 的 PI 组件不同永不相等，cancel 静默无效；改同组件同 requestCode 直接 cancel |
| E-038 | 2026-12-26 | 014-落库 | 已解决（规格内部矛盾，已上报） | spec 落库 `aiGenerated = aiEnabled` 与 §1「AI 失败→回退本地仍落库且 aiGenerated=false」矛盾；改按实际生成来源 fromAi |
| E-039 | 2026-12-26 | 014-验收6 | 已解决（环境疑点 + 可观测性补强） | time=00:46 闹钟首测消失但未生成未重排且无日志不可诊断；新增 DailySummary 日志 4 处后受控复测 01:02 全链路通过（疑 MIUI 熄屏后台投递限制）；附带 PS `>` 重定向毁二进制复犯，改 adb exec-out+python |
| E-041 | 2026-12-26 | 016-T6 | 已解决（规格文件清单遗漏，已上报，E-031 同类） | 016 §2 涉及文件清单未列 DashboardScreen，但 §3.6 要求看板页加「预算管理」入口——实际修改含 DashboardScreen |
| E-042 | 2026-12-26 | 016-T2 | 已解决（规格笔误，已上报，E-008/E-028 同类） | 016 §3 BudgetAiAdvisor 代码 ChatMessage 传裸 String，未按 000 §3.3 冻结契约包 ChatContent.Text |
| E-043 | 2026-12-26 | 016-T3 | 已解决（规格笔误，已上报） | 016 §3 BudgetViewModel 调用 002 getMonthlyPlan 漏标 suspend（逐字落盘编译失败），补 suspend |
| E-044 | 2026-12-26 | 016-M9 真机验收 | 已解决（环境项，非代码缺陷） | USB 设备 POST_NOTIFICATIONS granted=false 致「预算超支提醒」通知被系统静默丢弃；pm grant 后应用链路端到端通，receiver 权限守卫按 006 §9.2 设计正确提前返回 |
| E-045 | 2026-12-26 | 017-T4 | 已解决（规格位置表述瑕疵，已上报） | §3.4 patch② 要求「VM 接线在页面底部」，但 patch① 顶栏提示引用 conflictGroups——Kotlin 局部声明须先于 Scaffold，字面底部接线无法编译；实施时声明提前、仅面板挂载留底部，一次编译通过 |
| E-046 | 2026-12-26 | 017-真机验收 | 已解决（验收步骤与 005 UI 能力不匹配，已上报） | §7 要求 UI 新建带时间待办并「列表中看到 B 时间变为 11:00」，但 005 ManualAddDialog 固定 startTime=null（无时间输入）、TodoListScreen 行不显示 startTime——造数与时间验证均改经 DB 注入/回读，功能本身按验收全过 |
| E-047 | 2026-12-26 | 018-T3 落盘 | 已解决（规格清单遗漏，已上报） | 018 §2 涉及文件清单未列 AppContainer.kt，但本模块契约要求追加 backupManager 成员——落盘时补改，clean assembleDebug 一次通过 |
| E-048 | 2026-12-26 | 018-T5 落盘 | 已解决（规格 UI 清单未描述，按验收反推补全） | 018 §3.4 未描述「启用 AI」开关，但 §7 验收步骤3（AI 配置恢复验证）与 M11 出口（AI 真实密钥联调）需要它控制 aiEnabled——SettingsScreen 的 AI 配置卡补三输入+启用开关 |
| E-049 | 2026-12-26 | 019-T5 | 已解决（规格代码类型错误，已上报） | 019 §3.5 硬性要求最终形态两处编译失败：① ProgressStyle.Segment(totalMillis) 形参为 Int 非 Long ② NotificationCompat.Builder.setStyle 不接受平台 Notification.ProgressStyle（两 Style 类型体系不兼容）——36 分支改用平台 Notification.Builder |
| E-050 | 2026-12-26 | M11 AI 联调 | 已解决（补诊断日志定位为端点环境问题，非代码缺陷） | 014 每日总结 AI 连续失败落本地回退且 AiClient 原零日志无法定性；补 logFailure（仅失败类型/状态码/响应片段，无 Key）后 logcat 抓到 network timeout——同端点 12:44 生成/排序成功、13:10 起全部超时，判定中继端点劣化，回退链路（000 §3.4）行为正确 |
| E-051 | 2026-12-26 | UI 墨刻落地 | 已解决（施工笔误，非规格问题） | ReportDetailScreen.kt 的 date 22sp 标题补 FontFamily.Serif 时缺 `import androidx.compose.ui.text.font.FontFamily`，编译报 Unresolved reference 'FontFamily'（唯一错误，已补 import） |
| E-052 | 2026-12-26 | UI 墨刻八屏对齐 | 已解决（施工笔误） | TodoListScreen 整屏重写漏 `Spacer` import，编译报 Unresolved reference 'Spacer' ×7 处，补 import 后通过 |
| E-053 | 2026-12-26 | A1（020 T1） | 已解决（规格文件清单遗漏，已上报，E-031/E-047 同类） | 020 T1 清单漏列实施必需的 V2Entities.kt、AppContainer.addMigrations 接线、TodoEntities.kt 加 goalId/parentId/progressPercent 三列 |
| E-054 | 2026-12-26 | A1（020 T1） | 已解决（施工笔误） | 迁移测试连环错：JS 反引号双重转义致 Kotlin 非法转义、`\${TABLE_NAME}` 转义丢失、createSql 子串截取越界（改 kotlinx.serialization 解析）、Robolectric 下 databaseBuilder 拒绝对路径（改传文件名） |
| E-055 | 2026-12-26 | A4（020 T4/T6） | 已解决（规格文件清单遗漏，已上报，E-047 同类） | 020 文件清单未列 goalRepository 的子容器接线，GoalInputScreen 依赖 → PomodoroContainer 追加 lazy val GoalRepositoryImpl(database) |
| E-056 | 2026-12-26 | A5（020 T5） | 已解决（规格文件清单遗漏，已上报，E-055 同类） | 020 T5 清单未列 MainActivity：goals、goal/{goalId}(NavType.LongType) 两路由与 todos 路由 onOpenGoals 接线均需改 MainActivity |
| E-057 | 2026-12-26 | 021-T1/T2 | 已解决（规格文件清单遗漏，已上报，E-055 同类） | 021 未列容器接线：chatRepository 入 PomodoroContainer、userStateRepository/cmdAuditRepository 入 StudyContainer、AppContainer.contextAssembler；另 022 T1 UserStateRepositories 于 B2 前提前落盘 |
| E-058 | 2026-12-26 | 021-T6 | 已解决（规格未给落库路径，授权追加） | 「确认待办带 goalId」「进度写 progressPercent」缺 TodoRepository 契约路径 → 追加 addFromChat/setProgress + TodoDao.updateProgress（FakeTodoRepository 同步） |
| E-059 | 2026-12-26 | 021-T2/T4 | 已解决（施工笔误） | ContextAssembler 缺 Json import + joinToString lambda 内调 suspend；ChatViewModel 缺 contentOrNull import；ChatLogicTest seed 用 copy(id=0) 会丢 todoId（改 addFromChat 带 goalId） |
| E-060 | 2026-12-26 | 022-T5 | 已解决（验收链路补齐） | ensureInitialized 只在定义与测试中出现，生产零调用点 → §3.2「首次由 StateUpdater.init 建空画像」无入口；TomatoApplication.onCreate 加 appScope.launch { container.stateUpdater.ensureInitialized() } |
| E-061 | 2026-12-26 | 022-T5 | 已解决（规格文件清单遗漏，已上报，E-055/E-057 同类） | 022 §2#4 只写调用点接线；实际需 AppContainer.stateUpdater 装配 + 三 VM 加 stateUpdater 可选参数 + 四屏传 container.stateUpdater |
| E-062 | 2026-12-26 | 022-T2/T5 | 已解决（施工笔误） | 读文件时路径记错：pomodoro/PomodoroViewModel.kt、ui/screens/todo/TodoViewModel.kt 均不存在（实际在 domain/pomodoro、domain/todo）；glob 定位后继续，无代码改动 |
| E-063 | 2026-12-26 | 023-T3 | 已解决（规格文件清单遗漏，E-061 同类） | 023 §3.2 只写「构造追加 eventSink」；但自动完成要读待办并改状态，PomodoroViewModel 原无 TodoRepository 依赖 → 追加 `todoRepository: TodoRepository? = null`，FocusScreen/PomodoroScreen 两工厂传 container.pomodoroContainer.todoRepository |
| E-064 | 2026-12-26 | 023-T3 | 已解决（边界预判，防重复计数） | 自动完成前若不判状态，已手动完成的待办会被再次 changeStatus+emit TodoCompleted → done7d/强项重复计数；改为 `get(todoId)` 非空且 status != 2 才写并 emit |
| E-065 | 2026-12-26 | 024-T1/T5 | 已解决（规格内部矛盾，已上报） | 000 §9.0「uses-permission 仍为 9」与 024 §4「无新运行时权限」同 Termux 0.118.3 冲突：RunCommandService 由 dangerous 权限 com.termux.permission.RUN_COMMAND 保护，调用方须声明+运行时授予；已加第 10 条权限并 000 升 v1.7 |
| E-066 | 2026-12-26 | 024-T2 | 已解决（跨规格文件归属） | 024 §2 列 CmdAuditRepositories.kt 为新增，但 022 已把 CmdAuditRepository/Impl 写在 UserStateRepositories.kt；拆出独立文件，接口/实现原样 |
| E-067 | 2026-12-26 | 024-T5 | 已解决（规格文件清单遗漏，已上报，E-055/E-061 同类） | 024 §2 未列 AppContainer 三个 lazy val 装配，也未列 ChatScreen 的命令输入/确认/结果状态机与运行时权限申请；已补，TermuxCommandExecutor 标 open 供测试 fake 继承，TermuxAiAdvisor 加可选 resolveAppComponent |
| E-068 | 2026-12-26 | 024-T3 | 已解决（按权威原文保守执行） | F0 硬黑名单 `^dd\s+of=/dev/` 只匹配 dd of=… 开头，常见 `dd if=… of=/dev/…` 落 HIGH 确认而非 REJECTED；F0 为唯一权威未擅扩，测试同时锁定两种口径 |
| E-069 | 2026-12-26 | 025-T1/T3/T4 | 已解决（规格文件清单遗漏，已上报） | 025 §2 只列 4 个文件：实际需 ReviewFactsLoader/ButlerReviewRunner/ButlerReviewText（并入 ButlerReviewGenerator.kt）、AppContainer reviewFactsLoader+butlerReviewRunner+adjustmentExecutor 3 lazy val、MainActivity `goal_input?todoId` 路由与 GoalInputScreen prefillTodoId、ChatScreen/ReportDetailScreen onOpenSplit；已补 |
| E-070 | 2026-12-26 | 025-T2 | 已解决（规格清单遗漏，E-057 同类） | 025 §3.2 拆分需建 parentId+goalId 子待办，但 TodoRepository 无此 API；追加 `addSubTodo(parentId, goalId, title, estimatedMinutes, now)` 接口+Impl+FakeTodoRepository |
| E-071 | 2026-12-26 | 025-T4 | 已解决（022 遗漏生产端，已上报） | 025 §3.4 要求 collect 022 suggestEvents，但 022 的 PassiveTriggerDetector 从未被调用、无生产者；在 StateUpdater 增 `detectPassiveTriggers(now): List<SuggestSplit>`（构造加 chatRepository，插在 now 前保留尾随 lambda），复盘页/总管家组合时先订阅 collector 再调检测并展示返回命中的最后一条（SharedFlow replay=0 会丢 pre-subscribe 事件） |
| E-072 | 2026-12-26 | 025-T3/T4 | 已解决（边界预判） | planAdjust 不持久化但需当场确认：SummaryViewModel 新增内存 `review: StateFlow<ButlerReview?>` 承接；ReportDetailScreen 以【管家复盘】marker 拆主文/复片段并展示 planAdjust 卡；采纳即 apply 并移除，拒绝仅移除（丢弃）；补生成昨日以 dayStart+12h 为参考 now |
| E-073 | 2026-12-26 | 023-T2（M12 真机验收） | 已解决（真机发现） | 「稍后」冷却存于 PomodoroScreen 的 `remember`，切底部页签后状态归零、推荐卡立刻回来；且 `now` 是普通局部变量，30 分钟到点无重组驱动、卡片不会自动恢复；冷却移至 Activity 级 PomodoroViewModel（snoozeUntil + snoozeRecommendation），页面 collect；now 改为每 500ms tick 的 state；PomodoroSnoozeTest 6 条 |
| E-074 | 2026-12-26 | UI 深色打磨（M12 真机发现） | 已解决（真机发现） | 深色此前只换了 M3 色板：InkTone 补充色写死浅色（标签/告知条/预算条夜里成亮纸块），Budget/Focus 另有硬编码浅色；另 targetSdk36 下状态栏图标明暗未按主题，浅色为白字不可见；新增 Light/Dark extra 走 CompositionLocal，清硬编码，补 values-night 主题与状态栏属性 |
| E-075 | 2026-12-26 | UI 液态玻璃（真机验收） | 已解决（真机发现） | 聚焦 AI 输入框默认 adjustPan 把标题与消息顶出屏幕；只设 adjustResize 又被键盘盖住输入舱，待办 FAB 还压住快速添加；Manifest adjustResize + NavHost imePadding + 键盘时隐藏底栏/FAB + 打开提及层先收键盘，一并修 |
| E-076 | 2026-12-26 | UI 液态玻璃 | 已解决（编译拦截） | 新增 LiquidGlassContrastTest 读 private InkLight 编译失败；将 Theme.kt 的 InkLight 由 private 改 internal（InkDark 已 internal），仅开放给同 module 守门测试 |
| E-077 | 2026-12-26 | UI 待办页液态玻璃 | 已解决（真机发现） | 待办页沿用玻璃语言：AlertDialog 改 Dialog+GlassSurface；首版无局部 scrim 时底层标题/待办名透过高透明玻璃与弹窗标题重影，长表单＋键盘时按钮在屏外需手滑；补 scrim（暗 .68 / 亮 .46）+ 内容 verticalScroll + imePadding，确认键盘下可滚到取消/添加；快速添加原 FAB 压记下改为面板内 ✦ AI 生成 |
| E-078 | 2026-12-26 | AI 流式（编译） | 已解决（编译拦截） | ChatViewModel 整块替换误吞 local-add 收尾行，when 分支漏 is；按语句边界补回，全量通过 |
| E-079 | 2026-12-26 | AI 流式（测试） | 已解决（测试拦截） | 离线回退 append 后才置 Error，messages/uiState 双 Flow 竞态；改为先置 Error 再 append |
| E-080 | 2026-12-26 | Markdown 公式渲染 | 已解决（编译拦截） | Compose 1.11 的 BaselineShift/TextDecoration 在 androidx.compose.ui.text.style 包；when 项尾不能带逗号；stdlib 无带 endIndex 的三参 indexOf（误报 private in file）→ 自写有界 findSub/findChar |
| E-081 | 2026-12-26 | tokens | 已解决（编译拦截） | ChatResponse 已有 completionTokens 又重复声明 → 去重，仅补 reasoningTokens；流式测试期望按 prompt=12 / completion=7 校正 |
| E-082 | 2026-12-26 | Markdown 公式渲染（真机） | 已解决（真机发现） | DeepSeek 用 \(…\) / \[…\] 定界符，首版只认 $ → 真机整段 LaTeX 裸露；appendInline 增加两种定界符解析，并修 \frac{x+1}{2} 未加括号的优先级 |
| E-083 | 2026-12-26 | 对话回退文案 | 已解决（真机发现） | trailingCount 含目标自身，「及其后的 N 条」off-by-one；改 count{id > target.id} 并按有无尾消息拼 tailPhrase |
| E-084 | 2026-12-26 | 对话回退输入 | 已解决（真机发现） | LaunchedEffect(pendingEdit) 先 consumeEditText 再 delay → key 变化取消协程，聚焦/键盘没执行；consume 移到末尾，真机验证原文回填+键盘自动弹出 |
| E-085 | 2026-12-26 | tokens 尾注 | 已解决（真机发现） | animateScrollToItem(index) 把最后一项顶到屏幕上沿，长回复的 token 尾注在屏外；改 scrollToItem(index, 100000) 滚到底，真机显示 644 tokens 尾注 |
| E-086 | 2026-12-26 | 测试/夹具 | 已解决（编译拦截） | Kotlin 测试字符串 $x^2 / $$E…$$ 触发模板编译失败 → \$ 转义；FakeChatRepository.append 同步补 completionTokens/reasoningTokens 两参 |
| E-087 | 2026-12-26 | 功能融合 / 学科 AI（真机） | 已解决（真机发现） | `chat` 路由模式未声明 `subjectName` 占位，`navArgument` 不解析额外 query → 学科对话标题无学科名、AI 答「未分学科…0 条」；pattern 补 `&subjectName={subjectName}` 后 AI 引用总结/复习卡 |
| E-088 | 2026-12-26 | 功能融合 / 推理 token（真机） | 已解决（真机发现） | reasoning 计满默认 maxTokens=2048 → 2047 推理 + 0 正文仍按 Success 落库空气泡；改 CHAT_MAX_TOKENS=4096 + 空正文可重试 Error（保留 reasoning/tokens）+ 测试 |
| E-089 | 2026-12-26 | 功能融合 / 归档 MD 表格 | 已解决（真机发现） | 完成总结 MD 的管道表格在 InkMarkdown 显示原始 `|` 行；新增 MdBlock.Table 解析与玻璃表格渲染 + 测试 |
| E-090 | 2026-12-26 | 功能融合 / 学习笔记入口（自查） | 已解决（自查） | 旧 dock 删除后 NoteListScreen 路由还在但无入口；待办对话头下补「学习笔记」GlassPillButton，onOpenNotes→notes?todoId=scopeId，真机可打开拍照/笔记页 |
| E-091 | 2026-12-26 | 液态玻璃折射 / 粘底滚动 | 已解决（真机发现） | scrollToItem(index,100000) 只把目标顶到上沿，不自动 clamp；且 bottomOverlayPx 首帧未测量 → 新 scrollToEnd（scrollToItem + scrollBy(1M)）+ withFrameNanos + LaunchedEffect(bottomOverlayPx) 才真贴底 |
| E-092 | 2026-12-26 | 液态玻璃折射 / 输入舱重叠 | 已解决（真机验收） | bottomInset=叠层−36dp 会把末条 token footer 压到输入舱下；reserve 60dp 对短内容无效 → bottomInset=叠层+8dp，停底不遮、折射靠滚动/键盘态呈现 |
| E-093 | 2026-12-26 | @引用/技能（编译） | 已解决（编译拦截） | ContextAssembler when 分支 `else -> "", // comment` 带尾逗号/else 非最后 → Any 返回类型错误；ChatPicker public 函数暴露 internal ChatPickerGroup/Row → 去尾逗号+改 internal |
| E-094 | 2026-12-26 | @ 选择器 / 键盘态（真机） | 已解决（真机发现） | @ 选择器 270dp 列表+头+输入舱超出 adjustResize 可用高度，输入舱被键盘顶出；首屏只见文件组 → header 压成单行、列表 max 150dp、加「全部/文件/学科/待办」分类胶囊 |
| E-095 | 2026-12-26 | @引用/技能 / IME 空格（真机） | 已解决（真机发现） | 中文 IME 在 / 后自动补空格 → 输入 `/ ` 时 detectChatTrigger 的 `$` 匹配不到、技能选择器不出现 → trimEnd 后检测、replace 从 start 截到末尾并带走尾空白；补 `/ `、`@…  `、`请 / ` 测试 |
| E-096 | 2026-12-26 | @引用/技能 / 命令台入口（自查） | 已解决（自查） | 取消「命令」按钮后 CommandDeck 失去入口 → / 技能加「终端命令」(仅 USER)，选中收键盘并开台；CommandDeck 头部加 GlassPillButton「收起」，否则无法关闭 |
| E-097 | 2026-12-26 | AI 对话 @/技能 token | 已解决（真机发现） | 选完 @ / 技能后用 String 流重建输入值，BasicTextField 光标回到 token 之前，继续输入变成 `/@拆解任务`；改 TextFieldValue + TextRange(newText.length) |
| E-098 | 2026-12-26 | AI 对话 / 技能缩略表 | 已解决（真机发现） | 只看名称的两列技能表初版 max 166dp 把第 7 项 `/终端命令` 挤出可视区；调 206dp 后 7 项全部直接可见 |
| E-099 | 2026-12-26 | 终端工具卡 / 自动滚底 | 已解决（真机发现） | 工具卡内容变化（规划中→待确认→执行中→完成/超时）不增 sized 但仅 key messages.size/sending → 卡片更新后不滚底、被输入舱遮住；LaunchedEffect key 加 lastMsg.id/content 后修复 |
| E-100 | 2026-12-26 | Termux / allow-external-apps | 已解决（真机配置+引导） | Termux 返回 RunCommandService requires allow-external-apps=true → run-as 写入 files/home/.termux/termux.properties=allow-external-apps=true 后 ls /sdcard 63ms 成功；friendlyTermuxError 给中文修复指引，工具卡 error 含 allow-external-apps 时提供打开 Termux 按钮 |
| E-101 | 2026-12-26 | Termux / termux-toast 超时 | 已解决（真机发现，方案替换） | 0.118.3 + Android 15 上 Termux:API 的 termux-toast 调用的 termux-api 客户端在后台执行一直挂起（waitFor 不返回），导致 15s 超时；不依赖 API：提醒改走显式 `am broadcast -n .../TermuxReminderReceiver` 应用内通知+Toast；本地模板/系统提示均不再输出 termux-toast，AI 漏写 -n 时 parsePlanned 自动补齐 |
| E-102 | 2026-12-26 | 提醒广播 / 隐式广播限制 | 已解决（真机发现） | 只写 `am broadcast -a ...TERMUX_REMINDER` 的隐式广播未到达新 manifest receiver，无通知 channel；改显式 `-n com.tomato.clock/.service.reminder.TermuxReminderReceiver` 后 dumpsys notification 见「习刻提醒」通知+Toast；单测固定规范化 |
| E-104 | 2026-12-27 | 数据库 / 迁移测试 | 已解决 | 新增 `goal_plans` 把 Room 升到 v6 后，`MigrationV2~V5Test` 构建器只加旧迁移，报 `A migration from 1..4 to 6 was required but not found`；修复：每个测试的 `addMigrations(...)` 末尾补 `AppDatabase.MIGRATION_5_6`（同时 Room 打开时会用 v6 实体校验新表 DDL） |
| E-105 | 2026-12-27 | 真机验证 / 三处缺陷 | 已解决 | ① GoalListScreen 进度文案把 `leaves` 列表拼进字符串，目标卡片显示 `TodoEntity(...)` 对象串 → 改 `${leaves.size}`；② 报告详情自建 SummaryViewModel 未注入 DailyPlanFeedbackRunner，手动「生成今日总结」不含负反馈段 → 传参修复；③ Health Connect 授权页 161ms 自动关闭（logcat `PermissionsActivity: App should support rationale intent, finishing!`）→ HealthPermissionActivity 补 `VIEW_PERMISSION_USAGE` + `HEALTH_PERMISSIONS` 类目 intent-filter |
| E-106 | 2026-12-27 | 健康 AI / 流式请求 503 | 已回退兜底（非代码缺陷） | 健康 AI 首条消息返回「AI 请求失败，已本地回退」，logcat `AiClient: completeStream failed: network HTTP 503`；同一时刻非流式的「生成健康分析」成功，判定为上游中继端点对流式接口限流/过载（与 E-050 同类）；应用按 021 契约回退本地提示并可点重试，无需改代码 |
| E-107 | 2026-12-27 | 健康分析 / 输出被截断 | 已解决（真机发现） | HealthAnalysisGenerator 首版 maxTokens=700，真机上「今天的建议」一句被截在半句（模型把推理 token 也计入预算）；提高到 1100 后四小节和建议完整输出 |
| E-103 | 2026-12-26 | 健康同步 / 依赖冲突 | 已解决 | 引入 `androidx.health.connect:connect-client:1.1.0` 后，传递约束把 `com.google.guava:listenablefuture` 顶成 `9999.0-empty-to-avoid-conflict-with-guava` 空包，CameraX 的 `ProcessCameraProvider.getInstance()` 返回类型 `ListenableFuture` 丢失，CaptureScreen 编译报 Cannot access class 'ListenableFuture'、Unresolved reference 'addListener'；在 app/build.gradle.kts 用 `configurations.configureEach { resolutionStrategy.force("com.google.guava:listenablefuture:1.0") }` 强制实包后恢复 |
| E-108 | 2026-12-27 | 联网检索 / 编译 | 已解决 | `WebSearchClient` 初版对 `post()` 返回的 `String` 调用 `.use { }`，编译报 `Unresolved reference. None of the following candidates is applicable because of a receiver type mismatch`（`use` 只扩展 `Closeable`）；改为直接取 `val text = post(...)` 解析 |
| E-109 | 2026-12-27 | 真机验证 / adb 输入 | 已解决（测试方法修正） | 向导中输入目标后按 `KEYCODE_BACK` 想收键盘，键盘已收起时该键直接退出了新建页（记录：BACK 是导航键，不能当收键盘用）；真机流程改用 tap 键盘收起箭头 / 临时 `ime disable` 后再 dump 坐标点击 |
| E-110 | 2026-12-27 | 目标 v7 / 迁移测试 | 已解决 | Room 升 v7 后 MigrationV2~V5 四个测试类仍只注册到 `MIGRATION_5_6`，报 `A migration from 1..4 to 7 was required but not found`；五个 `addMigrations(...)` 末尾统一补 `AppDatabase.MIGRATION_6_7` 后 398 项恢复全绿 |
| E-111 | 2026-12-27 | 目标调研 / 联网检索 | 已解决（0.1.7 多源方案） | 真机生成计划时知识点全部来自本地大纲，复核发现 `s.jina.ai` 及 DuckDuckGo/Wikipedia/Mojeek 在本机网络均不可达（ping 100% 丢包），单源失败即整体回退；改为 `auto` 五源并行（Bing 中国/Jina/DuckDuckGo/Wikipedia/Mojeek，单源 8s 超时、部分成功即合并），真机 Bing 返回 6 条并标注「已联网检索（自动多源（Bing））」 |
| E-112 | 2026-12-27 | 目标生成 / AI 归纳 | 已缓解（外部配额待复验） | `AiClient: completeJsonObject failed: parse raw=null` 与 `complete failed: quota http=429`：长提示词 + `response_format=json_object` 时中继返回 `content=null`，短时间多次调用触发 429；已加 JSON 抽取容错与「关闭 jsonMode + 放宽 maxTokens」重试一次，仍失败按设计回退本地大纲并标注来源；配额恢复后再复验 AI 版子目标/资源/即时验证 |
| E-113 | 2026-12-27 | 0.1.8 掌握度衰减 / 重排排序 | 已解决（编译拦截） | `compareBy({ reviewPriority(it.id, links) })` 内调用 suspend 函数，编译报 `Suspension functions can only be called within coroutine body`（3 处）；改为先在协程内预计算 `priorities` 映射，再用纯比较器排序 |
| E-114 | 2026-12-27 | 0.1.9 数据层 / Room 迁移 | 已解决（真机前静态发现） | `AppContainer` 的 `Room.databaseBuilder(...).addMigrations(...)` 只注册到 `MIGRATION_6_7`，漏掉 0.1.8 新增的 `MIGRATION_7_8`；升级到 v8（本次 v9）会抛 `A migration from 7 to 9 was required but not found` → 已补齐 `MIGRATION_7_8` 与 `MIGRATION_8_9` |
| E-115 | 2026-12-27 | 0.1.9 接口扩展 / 单测替身 | 已解决（编译拦截） | 给 `SettingsRepository`、`PomodoroRepository` 新增抽象方法后，7 个测试替身（FakeSettingsRepository / FakePomodoroRepository 等）全部报 `is not abstract and does not implement abstract member` → 新方法在接口上给默认实现（`{}` / `emptyList()`），DataStore 实现仍各自覆写 |
| E-116 | 2026-12-27 | 0.1.9 目标详情自测卡 | 已解决（编译拦截） | 自测卡新增客观项文案用了 `color = p.muted`，但该 Composable 作用域没有 palette 变量 `p`，报 `Unresolved reference 'p'` → 改用 `MaterialTheme.colorScheme.onSurfaceVariant` |
| E-117 | 2026-12-27 | 0.2.0 AI 追问重排 | 已解决（代码审查发现） | 追问对话框里「继续」按钮在 `state.finished` 时手动调用 `generate()`，同时 `LaunchedEffect(state.finished, state.round)` 也会触发生成，极端时序下会对 AI 发两次重排请求（浪费 token 且可能互相覆盖 drafts）→ 移除按钮内的手动生成，统一由 `LaunchedEffect` 触发，按钮只负责 `commitRound + ask` |
| E-118 | 2026-12-27 | 0.2.1 自动追问卡 | 已解决（实现时发现） | `AutoClarifyDialog` 首次调用 `engine.ask` 后，如果 AI 直接判定「信息已足够」，原实现只是把 `state.finished=true`，卡片停在一个没有任何问题的空状态，用户点不到「继续」，也不会执行原动作 → 首次判定完成时若 `finished` 则直接 `onProceed(originalInput)` 放行 |
| E-119 | 2026-12-27 | 0.2.2 目标 AI 无法调用 | 已定位（外部额度，非代码 bug） | 用户反馈目标 AI「无法调用」。真机 `AiClient` 日志：`http 429 body={"error":{"message":"You have reached the request limit: maximum 100 requests in 1440 minutes","type":"new_api_error"}}`——中转站 24 小时 100 次请求额度用尽，不是 baseUrl/model/Key 或请求路径问题；同时暴露「失败原因不展示、响应体不记录」的诊断缺口 → 已补日志响应体 + `Failure.describe()` + 目标向导/重排/调研的失败原因提示 |
| E-120 | 2026-12-27 | 0.2.3 模型列表单测 | 已解决（测试失败拦截） | `ModelPoolTest.parseSupportsMultipleSeparatorsAndDedupe` 用例数据写错：输入首项是 `a/b`，期望里却把 `a` 当成重复项去掉，实际返回 `[a/b, c, a, d, e]`，断言失败（`expected:<[a/b, c, d, e]> but was:<[a/b, c, a, d, e]>`）→ 修正用例数据为 `x, y，x; x` 验证去重 |
| E-121 | 2026-12-27 | 0.2.4 对话模型选择胶囊 | 已解决（真机验证发现） | 输入舱模型胶囊先用 `modelLabel.takeLast(20)` 截断，长模型名只剩尾巴（显示成 `ek/deepseek-v4-flash ▾`），用户看不出是哪个模型 → 改为保留前 28 字符并加省略号 `…` |
| E-122 | 2026-12-27 | 0.2.5 添加提供商弹窗 | 已解决（真机验证发现） | 键盘弹出时「创建提供商」被输入法挡住点不到：先试把按钮放进滚动区，实测滚动被输入框手势吞掉且按钮被裁到 Dialog 窗口外（点击=点窗外直接关窗，且什么都没保存）→ 改为按钮固定在底部 + `Modifier.imePadding()`，键盘弹出时整窗上移压缩，按钮稳定落在键盘上方 |
| E-123 | 2026-12-27 | 0.2.5 ProviderPool 单测 | 已解决（单测拦截） | `candidates_overrideModelGoesFirstAndHintWins` 期望写成 `[a2, b2]`，实际同名模型会在两个 provider 各排一次，返回 `[shared, a2, b2]` → 期望改为包含第二组 `shared`，并断言其 provider 为 `a` |
| E-124 | 2026-12-27 | 0.2.6 对话多工具重构 | 已解决（单测拦截） | 重构 `ChatViewModel.converse()` 后 `reasoningOnlyReplyKeepsReasoningAndShowsRetryableError` 失败：只输出思维链时追加的 `FALLBACK_EMPTY` 回退消息丢了 reasoning/completionTokens/reasoningTokens → 回退消息补回这三项，515 条单测恢复全绿 |
| E-125 | 2026-12-27 | 0.2.8 工具调用解析 | 已解决（真机反馈 + 单测覆盖） | MiMo 输出 `<tool_call><function=ask_user_question><parameter=questions>…` 原生 XML，旧解析器只认 `[TOOL]{...}` → 整段 XML 显示在气泡里（921 tokens 噪音）；未知工具还会进确认卡。修复：解析器兼容 XML/裸 JSON 并兜底剥离残标，`ask_user_question` 转成编号问题文本，未知工具不执行只提示，提示词增「禁止 XML / 禁止发明工具 / 澄清用正文 A-D 选项」 |
| E-126 | 2026-12-27 | 0.2.9 联网检索接入 | 已解决（编译期拦截） | `SearchOutcome` 是三层 sealed（Ok/Failed/Disabled），`ChatToolExecutor.webSearch()` 只写了 Ok/Failed → `when` 不穷尽编译失败；补 `else` 分支返回「联网检索暂不可用」 |
| E-127 | 2026-12-27 | 0.2.10 提问卡接入 | 已解决（单测拦截） | `answerAsk()` 先在协程内追加消息、之后才置 Sending，测试里 `awaitIdle` 可能在 Sending 前返回 → 断言第二次请求数为 1；改为在启动协程前就置 Sending（UI 也更稳） |
| E-128 | 2026-12-27 | 0.2.11 工具集施工 | 已解决（编译拦截） | 上轮把 ChatTools/Executor 常量与分支写好但 13 个 handler 未实现、Android 桥未接 → Unresolved reference 13 处；补齐所有 handler + AppContainer 桥 + ChatScreen 传参，并发现 AppContainer 缺 MIGRATION_9_10 |
| E-129 | 2026-12-27 | 0.2.11 迁移测试 | 已解决（测试拦截） | AppDatabase 升到 v10，但 MigrationV2~V5 测试只注册到 8_9 → "A migration from 1 to 10 was required but not found"；所有 addMigrations 统一补 MIGRATION_9_10（含 AppContainer） |
| E-130 | 2026-12-27 | 0.2.12 search_tools | 已解决（单测拦截） | 长尾工具定义缺「健康」「设备」关键词 → search_tools 查不到、后续 get_device_status 仍被未加载拦截；定义补关键词并加目录断言/动态路由端到端测试 |
| E-131 | 2026-12-27 | 0.2.11 UI 工具分流 | 已解决（代码审查） | handleToolCalls 起初只把 ASK_USER 从 actionable 排除，report_progress / confirm_action 会被当成 mutating 塞进 ToolPlan；补 uiNames 三件套分流 + 专属 state/cards/回执 |
| E-132 | 2026-12-27 | 0.2.13 截断修复 | 已解决（代码审查/单测） | AiClient 从未读 finish_reason → finish_reason=length 的截断回复被当正常结束，用户发「继续」仍只出前导句；ChatResponse 增 finishReason，流式/非流式均解析并在 finish_length 时自动续写 |
| E-133 | 2026-12-27 | 0.2.13 上下文预算 | 已解决（单测） | goalScopeFacts 全量列 85+ 待办与每条摘要、历史 20 条无字符预算 → prompt 顶满 max_tokens 后正文被 length 截断；facts 限 10 摘要/8 文档、历史 5000 字/单条 1400、facts 9000 预算 |
| E-134 | 2026-12-27 | 0.2.13 无 finish_reason 截断 | 已解决（单测） | 某些网关返回 stop/空 finish_reason 但正文停在冒号或 [TOOL] JSON 半截；新增 looksIncomplete + ChatTools.hasIncompleteToolCall 首轮兜底续写，截断工具行丢弃并要求重出 |
| E-135 | 2026-12-27 | 0.2.13 续写合并 | 已解决（单测） | 分段续写若各自落库会变成多个助手气泡且丢失前置 token/reasoning；新增 ChatContinuationCarry（partial/reasoning/completionTokens/reasoningTokens），全部段落合并成同一条 assistant 落库 |
| E-136 | 2026-12-27 | 0.2.14 Agent 轮次收尾 | 已解决（代码审查/单测） | MAX_ROUNDS 用满后直接 finishRound：最后一批工具结果不回灌、无最终答复，用户只看到上一条「已经拿到状态。」却看不到状态；改为额外一次「只总结不调工具」的 AI 收尾调用，仍调用工具则忽略并提示 |
| E-137 | 2026-12-27 | 0.2.14 Agent 历史回溯 | 已解决（设计缺口） | fitHistory 只做字符裁剪：旧消息被省略后 Agent 无手段取回，只能凭记忆猜；新增核心只读工具 search_history（当前 scope 关键词检索原文片段）+ 明确省略条数/工具提示，并预留提示字符保持 5000 总预算 |
| E-138 | 2026-12-27 | 0.2.14 Agent 可停止性 | 已解决（体验补强） | 发送中按钮变成不可点 spinner，长回复/多轮工具循环无法停止，只有「正在思考」无过程反馈；改为发送键变红色停止键、activeRun 可取消（CancellationException 不报错）、ThinkingBubble 显示 Agent 当前阶段（思考中/执行 N 个查询工具/已取得结果/整理总结） |
| E-139 | 2026-12-27 | 0.2.14 Agent 工具观察 | 已解决（设计缺口/单测） | handleToolCalls 每轮只把最新 results 作为 toolContext 回灌，前一轮查询发现（如 search_history 的旧偏好）在下一轮丢失；新增 turnToolTranscript 跨轮累积 + confirm/answer 续跑沿用，clipToolContext 改为保尾 5000 字 |
| E-140 | 2026-12-27 | 0.2.15 截断续写（真机复现） | 已解决（真机复现） | heuristicCut 只在 continuation==0 生效：一次续写仍停冒号后静默落库重复文本（「先拉取完整清单…：」×2）、回到 Idle 无提示；改为任意续写轮都兜底、合并去重、耗尽 Error 提示「可发送继续」 |
| E-141 | 2026-12-27 | 0.2.15 工具调用容错 | 已解决（单测） | 模型把 list_todos 包在 <tool_call>{JSON}</tool_call>、OpenAI function 对象、或 [TOOL] list_todos {...} 时被当噪音剥掉、工具未执行；扩展 ChatTools 解析与未闭合检测 |
| E-142 | 2026-12-27 | 0.2.16 真机「承诺工具但没发」 | 已解决（真机复现） | 正文完整句以「。」结尾、finish_reason=stop，不在冒号/未闭合 heuristic 内；模型思考里说 let me fetch list_todos 却只写过渡语就结束 → 新增 looksLikeToolPreamble（最后一句承诺 + reasoning 意图）自动续写/nudge；prompt 明确必须同条回复输出 [TOOL]；耗尽报 Error |
| E-143 | 2026-12-27 | 0.2.16 goal facts 矛盾提示 | 已解决（真机发现） | goalScopeFacts 已列出全部 22 条索引，却仍写「其余 12 条待办仅列索引」，模型思维链纠结并重复拉清单 → 「以上 N 条均已列出索引；其中 K 条未附对话摘要…只有需要对话细节时才 list_todos，不要因此重复拉取全部清单」；学科级同步改 |
| E-144 | 2026-12-27 | 0.2.17 工具活动测试 | 已解决（单测超时） | 直调长尾 `get_health_data` 等 `HealthFactsProvider.read()` 阻塞，却未先 `search_tools` 加载长尾定义 → 被 blockedForLoading，永远等不到「正在调用 get_health_data 工具…」，测试 5s 超时；测试改为先 search_tools 再调用，并断言两条 trace |
| E-145 | 2026-12-27 | 0.2.17 单气泡滚动 | 已解决（预判修正） | 工具轨迹写回只改 toolTrace、不改 messages.size/content；原滚动 key 不含 toolTrace 长度 → 轨迹/活动行增高后不触发贴底，可能被输入舱遮挡；新增 lastTraceLen key，并按 ChatTimeline 条目索引计算 target |
| E-146 | 2026-12-27 | 0.2.18 多行/紧邻 [TOOL] 泄漏 | 已解决（真机复现+单测） | 真机 19:56：8 个 update_todo 的 [TOOL] 原文（"args": 后换行、}}[TOOL] 紧邻）泄漏进正文、工具未执行；ChatTools.parse 按行只认行首 [TOOL] 单条 JSON → 改边界识别+括号配对跨行扫描，失败计 incomplete 并整段剥离；ChatToolsTest +3、ChatMultiToolTest 端到端 +1（确认卡 8 条→日期落库），全量 581/581 |
| E-147 | 2026-12-27 | 0.2.19 工具结果未折叠/DSH 工具行 | 已解决（真机截图+单测） | 20:24 截图：8 条 update_todo 执行后「已执行 8/8 项：…」大段回执仍是正文，工具行只有不可展开的「已调用 ×8」→ toolTrace 增 summary/input/output；ChatScreen 改 DSH 可展开行 + 输入/输出卡；时间线折叠本地回执（旧数据兼容），回执仍留作模型上下文；全量 586/586 |
| E-148 | 2026-12-27 | 0.3.0 AI 讲题 / 待办卡片计时 | 已解决（真机+单测） | 3 个后台子 agent 在交付前均 TRANSPORT 失败且无收尾消息，lecture-ui 未落 `LectureScreen.kt`，`MainActivity` 的 import 让 compileDebugKotlin 全线阻塞 → Lead 接管补全 UI/VM/Visuals/Speech 后重跑；`MathExpression.isSuperscript` 漏 ¹²³ 导致上标解析异常；两处测试期望算错；`OcrClientTest` 三处 mock 把 JSON 裸当字符串（未加引号）；未开始时旁白只显示 1 字、graph marker 标签压线 → 全文旁白预览 + 暗色 pill；离线检索 `retrievalNote` 必须明示；全量 643/643 |
| E-149 | 2026-12-27 | 0.3.0 live 教案渲染 / 错误页文案 | 已解决（真机实跑+单测） | 1+1 真实微课暴露：`\underbrace` 漏成英文命令；geometry 右端点「第二段末」裁成「第」；Bing 摘要出现 `&ensp;`/`&#0183;`；备课网关失败错误页却写「去配置 OCR 模型」→ InkMarkdown 支持 underbrace/overbrace；geometry 靠右改右对齐、顶部基线 clamp；stripTags 增 HTML 实体解码；错误页按钮改「前往 AI / OCR 设置」；新增 2 条回归，全量 643/643 |
| E-150 | 2026-12-28 | 0.4.0 | 已解决 | Edge 朗读通道握手 403 |
| E-151 | 2026-12-28 | 0.4.0 | 已解决 | WebView 内 WebGL / 动态 canvas 不被合成，3D 区域全空白 |
| E-152 | 2026-12-28 | 0.4.0 | 已解决 | 本轮三处编译错误 + 一次误判（旧 APK 被当成新代码） |
| E-153 | 2026-12-28 | 0.4.0 | 已解决 | CS64 移植时死循环 + 期望值不可自行迁就 |
| E-154 | 2026-12-28 | 0.4.1 | 已解决 | 新增免 Key 搜索源时百度/搜狗/searx 实测不可用，SE 默认 filter 无正文 |
| E-155 | 2026-12-28 | 0.4.2 预算 AI | 已解决 | 微信账单导入后类目全落「其他」：微信「交易类型」只有「商户消费」这类泛化值 |
| E-156 | 2026-12-28 | 0.4.2 预算 AI | 已解决 | 支付宝付款通知因含「收款方」三字被误判成收入，自动记账记成 +¥ |
| E-157 | 2026-12-28 | 0.4.2 预算 AI | 已解决 | 预算页加三个按钮后流水列表整块消失（LazyColumn weight(1f) 被压成 0 高） |
| E-158 | 2026-12-28 | 0.4.3 严格模式 | 已解决 | 屏幕固定只在开关切换时调用一次，Activity 重建/锁屏解锁后固定丢失，按 Home 直接回桌面 |
| E-175 | 2026-12-29 | 仓库迁移 | 已解决 | 首次推送 GitHub 被拒：无 .gitignore 的初始提交把 .gradle-home 等缓存纳入，超 100MB 单文件限制 |
| E-188 | 2026-12-29 | 0.4.38 互动讲题 | 已解决（单测拦截） | 新增互动规则单测首跑 3 项失败：选错也算已思考但测试断言写成 false、换我来讲兜底取 title 导致与 keyPoint 词面不重合、英文词内误高亮（ABC 里的 BC）；已修正规则与测试后 903/903 通过 |

## E-055：020 未列 goalRepository 容器接线（A4，已解决，规格清单遗漏）

- **错误原文**（预判修正）：020 §2 文件清单只有 GoalInputScreen/MainActivity 等 UI 文件，无任何容器文件；但 GoalInputScreen 确认落库需 `container.pomodoroContainer.goalRepository`——不接线则 Unresolved reference。
- **原因**：规格按 UI/数据文件枚举，漏掉 000 §3.2 手动 DI 的 lazy val 接线（与 E-047 018 AppContainer 同类）。
- **解决方法**：PomodoroContainer 追加 `val goalRepository: GoalRepository by lazy { GoalRepositoryImpl(database) }`（目标待办树归 TodoRepository 同域），`assembleDebug` 与 `testDebugUnitTest` 双通过。已上报，规格文档不改。

## E-056：020 T5 清单未列 MainActivity 路由接线（A5，已解决，规格清单遗漏）

- **错误原文**（预判修正）：020 §6 T5 文件清单只有 GoalListScreen/GoalDetailScreen/TodoListScreen 三件，但目标列表与详情必须经 NavHost 可达——需在 MainActivity 加 `composable("goals")`、`composable("goal/{goalId}", arguments=[NavType.LongType])` 两路由，并给 todos 路由的 TodoListScreen 调用补 `onOpenGoals` 参数；不接线则入口按钮悬空。
- **原因**：规格按功能文件枚举，漏掉导航装配（与 E-047/E-055 同类；005 E-009 亦为参数接线类）。
- **解决方法**：MainActivity 追加上述两路由与参数（GoalListScreen→navigate("goal/{id}")、GoalInputScreen 复用 goal_input 路由），`clean assembleDebug + testDebugUnitTest` 出口门槛通过。附带修复：GoalRepositoriesTest 初版 `GoalEntity("空目标",…)` 位置参数从 `id` 起算致编译错，改命名参数即过。已上报，规格文档不改。

## E-057：021 未列容器接线（B1/B2，已解决，规格清单遗漏）

- **错误原文**（预判修正）：021 §2 文件清单只有 ChatRepositories/ChatModels/…/ChatScreen，无容器文件；但 ChatScreen 需 `container.pomodoroContainer.chatRepository`、`container.contextAssembler`，ContextAssembler 需 `studyContainer.userStateRepository` 等 8 个仓库。
- **原因**：与 E-055 同类——规格按功能文件枚举，漏 000 §3.2 手动 DI 接线。另 021 §3.4 构造参数含 `userStateRepository`（022 接口），故 022 T1 的 UserStateRepositories.kt 提前于 B2 落盘。
- **解决方法**：PomodoroContainer 追加 `chatRepository`；StudyContainer 追加 `userStateRepository`、`cmdAuditRepository`；AppContainer 追加 `contextAssembler`（跨域装配，只装配不含逻辑）。compileDebugKotlin 通过。已上报，规格文档不改。

## E-058：021 T6 缺待办落库/进度写入契约路径（B4，已解决，授权追加）

- **错误原文**（预判修正）：「确认待办在目标对话内自动带 goalId」与「进度评估写 todos.progressPercent」需要 TodoRepository 能力，但 002/020 契约只有 getByGoal 追加，无 add-with-goalId、无 progress setter。
- **原因**：021 规格未声明对 002 TodoRepository 的追加项（同 020 授权 getByGoal 的先例应补而未补）。
- **解决方法**：TodoRepository 追加 `addFromChat(title, estimatedMinutes, startTime, goalId, now)` 与 `setProgress(id, percent, now)`（0-100 clamp），TodoDao 追加 `updateProgress` SQL；FakeTodoRepository 同步两 override。compile + 190 单测通过。已上报，规格文档不改。

## E-059：021 施工期间三处小笔误（B2/B4，已解决，施工笔误）

- **错误原文**：`ContextAssembler.kt:103 Suspension functions can only be called within coroutine body`（`todoIds.joinToString { todoScopeFacts(it) }`）；`ContextAssembler.kt:115 Unresolved reference 'Json'`；`ChatViewModel.kt:270 contentOrNull` unresolved；ChatLogicTest `seedMixedData` 初版 `todo.copy(id=0)` 重插后旧 todoId 悬空（测试自捕）。
- **原因**：`joinToString` 的 transform 非 suspend；漏 import；测试 seed 想改 goalId 却用重插 hack。
- **解决方法**：先 `todoIds.map { todoScopeFacts(it) }` 再 join；补 `import kotlinx.serialization.json.Json` 与 `contentOrNull`；seed 改用 `todoRepository.addFromChat(..., goalId=goalId)`。修后 190/190 全绿。
## E-060：022 T5 未接 ensureInitialized 调用点（B3，已解决，验收链路补齐）

- **错误原文**（预判修正）：`grep ensureInitialized app/src/main` 只命中 StateUpdater.kt 定义，无生产调用点 → 022 §3.2「null=从未写过（首次由 StateUpdater.init 建空画像）」不成立（日常操作会被首条事件直接 save 成有数据画像，但首次打开时 user_state 无行）。
- **原因**：T5 清单只写「完成/专注/压缩三源」事件发送，漏掉首次建行入口。
- **解决方法**：TomatoApplication.onCreate 追加 `appScope.launch { container.stateUpdater.ensureInitialized() }`（已有画像则跳过，幂等）；compileDebugKotlin 通过。

## E-061：022 未列 stateUpdater 容器与 ViewModel/屏参数接线（A4，已解决，规格清单遗漏）

- **错误原文**（预判修正）：022 §2#4 只写「TomatoApplication.kt 或各调用点接线（事件发送）」；实际 T5 需 ① AppContainer 追加 `stateUpdater` 跨域装配（UserStateRepository/TodoRepository/PomodoroRepository + now）② PomodoroViewModel/ChatViewModel/TodoViewModel 各加 `stateUpdater: StateUpdater? = null` ③ PomodoroScreen/FocusScreen/ChatScreen/TodoListScreen 传 `container.stateUpdater`。
- **原因**：同 E-057/E-055，规格按功能文件枚举漏 000 §3.2 手动 DI 与 Compose 调用点。
- **解决方法**：按上述逐处追加（保持旧构造默认 null 兼容既有测试），compileDebugKotlin + 215 单测通过。

## E-062：022 施工期间路径笔误（B2，已解决，施工笔误）

- **错误原文**：read 时把 `domain/pomodoro/PomodoroViewModel.kt` 记为 `pomodoro/PomodoroViewModel.kt`、把 `domain/todo/TodoViewModel.kt` 记为 `ui/screens/todo/TodoViewModel.kt`，报 `cannot read ... not found` 两次。
- **原因**：仓库里 ViewModel 均在 `domain/*` 而非 ui 目录。
- **解决方法**：用 glob 按文件名定位实际路径后继续；无代码改动。修后 215/215 全绿。

## E-063：023 T3 未列 TodoRepository 依赖与工厂接线（A4，已解决，规格清单遗漏）

- **错误原文**（预判修正）：023 §3.2 只列「构造追加 eventSink: (StateEvent) -> Unit = {}」，但自动完成需 `todoRepository.get(todoId)` + `changeStatus(todoId, 2, phaseEndAt)`，PomodoroViewModel 原本没有 TodoRepository 入参。
- **原因**：同 E-061/E-055，规格按契约示意枚举，漏写 ViewModel 新增依赖与两屏工厂补参。
- **解决方法**：`PomodoroViewModel` 追加 `todoRepository: TodoRepository? = null`（旧调用兼容）；PomodoroScreen/FocusScreen 工厂同传 `container.pomodoroContainer.todoRepository`；`onTick` 自然结束读 `settingsRepository.currentSnapshot().focusAutoCompleteTodo` 再决定是否自动完成。

## E-064：023 T3 自动完成需防「已完成待办」重复计数（B2，已解决，边界预判）

- **错误原文**（预判修正）：若照 §3.2 伪代码直接 `changeStatus(todoId, 2, phaseEndAt)` 并 emit TodoCompleted，绑定待办若已手动勾完成（status==2）会再次发 TodoCompleted → 022 StateUpdater 的 done7d/强项频次重复 +1。
- **原因**：规格只写 todoId != null 与开关条件，未写 status 幂等判断。
- **解决方法**：`val todo = todoRepository?.get(todoId); if (todo != null && todo.status != 2) { changeStatus(...); emit(TodoCompleted(...)) }`；PomodoroAutoCompleteTest 7 条覆盖开/关/放弃/已完成不重复/事件载荷。修后 234/234 全绿。

## E-065：000 §9.0 / 024 的 9 条权限与 Termux RUN_COMMAND 强制权限冲突（A4，已解决，规格内部矛盾已上报）

- **错误原文**（预判修正）：000 §9.0「全库 uses-permission 仍为 9」+ 024 §4「无新 key/表/运行时权限（queries 非权限）」；但真机 `dumpsys package com.termux` 显示 `com.termux/.app.RunCommandService ... permission com.termux.permission.RUN_COMMAND`（0.118.3，prot=dangerous），Termux 官方 wiki 要求调用方在 Manifest 声明并在运行时授予，否则 startService 抛 SecurityException。
- **原因**：P0 只登记 `<queries>` 可见性，漏了 Termux 服务侧的危险权限（第三方权限，非 Android 平台权限）。
- **解决方法**：Manifest 追加 `<uses-permission android:name="com.termux.permission.RUN_COMMAND" />`（第 10 条）；ChatScreen 首次点「生成」/确认执行前 `rememberLauncherForActivityResult(RequestPermission)` 运行时申请（拒绝给指引）；TermuxCommandExecutor 捕获 SecurityException 转可读错误；000 升 v1.7 §9.0（Android 平台 9 条 + Termux 第三方 1 条 = uses-permission 10；`<queries>` 仍不计）、024 §4 加实施勘误。

## E-066：024 §2 列 CmdAuditRepositories.kt 新增，但 022 已把它写在 UserStateRepositories.kt（B2，已解决，跨规格文件归属）

- **错误原文**（预判修正）：024 §2 #2 要求新增 data/repository/CmdAuditRepositories.kt；但 022 T1 已把 CmdAuditRepository/Impl 落在 UserStateRepositories.kt（当时无独立文件要求）。
- **原因**：022/024 两规格对同一仓储的文件归属不一致。
- **解决方法**：把 CmdAuditRepository/CmdAuditRepositoryImpl 从 UserStateRepositories.kt 原样拆到独立 CmdAuditRepositories.kt；UserStateRepositories.kt 只留 UserStateRepository；引用方（StudyContainer）无需改。

## E-067：024 §2/§6 未列 DI 与对话入口/权限接线（A4，已解决，规格清单遗漏）

- **错误原文**（预判修正）：§2 文件清单只有 domain/termux 各文件 + CommandConfirmCard + ChatScreen 小 patch；实际还需 ① AppContainer 三个 lazy val（termuxCommandExecutor / termuxAiAdvisor / commandPipeline，跨域装配 stateUpdater + cmdAuditRepository）② ChatScreen 命令入口状态机（命令输入/生成/确认/结果/专注门禁/权限申请，约 150 行）。
- **原因**：同 E-057/E-061，规格按纯逻辑文件枚举，漏 000 §3.2 手动 DI 与 Compose 交互细节。
- **解决方法**：按上追加；测试 fake 需继承 TermuxCommandExecutor → 类与 execute/isTermuxInstalled 标 open；TermuxAiAdvisor 追加可选参数 resolveAppComponent（默认 null；生产由 InstalledAppResolver(context) 经 <queries> LAUNCHER 查应用）以支持本地「打开应用」回退与单测。

## E-068：F0 硬黑名单正则照抄导致常见 dd 只到「高」不到「拒绝」（B2，已解决，按权威原文执行）

- **错误原文**（预判修正）：§3.2 `^dd\s+of=/dev/` 只匹配 dd of=… 开头；常见 `dd if=/dev/zero of=/dev/block/sda` 不中硬黑名单 → 走 HIGH 确认（hazards「会直接写入或格式化磁盘」），不会自动执行。`^rm\s+-[rfs]*\s+/(\s|$)` 同理仅匹配 `rm -rf /` 类。
- **原因**：权威表用前锚正则，未覆盖带 if= 的变体。
- **解决方法**：F0 为唯一权威不擅扩黑名单；RiskClassifierTest 同时断言 `dd of=/dev/...`=REJECTED 与 `dd if=… of=/dev/…`=HIGH；建议后续 000/024 修订 F0 时统一为 `^dd\b.*\bof=/dev/`。

## E-069：025 §2 文件清单漏聚合器/接线/预填入口（A4，已解决，规格清单遗漏已上报）

- **错误原文**（预判修正）：025 §2 只列 ButlerReviewGenerator.kt / AdjustmentExecutor.kt / DailySummaryGenerator.kt / ReportDetailScreen.kt / ChatScreen 小 patch；实际还需 ① ReviewFactsLoader + ButlerReviewRunner + ButlerReviewText（并入 ButlerReviewGenerator.kt）② AppContainer reviewFactsLoader / butlerReviewRunner / adjustmentExecutor 3 个 lazy val ③ MainActivity `goal_input?todoId` 路由 + GoalInputScreen prefillTodoId ④ ReportDetailScreen/ChatScreen onOpenSplit 参数。
- **原因**：同 E-061/E-067，规格按功能文件枚举漏手动 DI 与导航预填入口；020 goal_input 原本无参数、无法「todoId 预填」。
- **解决方法**：上述逐项追加；不新增表/key/权限；「拒绝」= UI 丢弃提案不调用 executor。

## E-070：025 拆分所需 addSubTodo API 缺失（A4，已解决，规格清单遗漏）

- **错误原文**（预判修正）：§3.2 kind=1 要新建子待办（parentId=todoId、goalId=原待办 goalId、estimatedMinutes=subMinutes），但 TodoRepository 只有 add()（无 parentId/goalId）、addFromChat、reschedule 等，做不到。
- **原因**：020 只加了列与 GoalRepository.createWithTodos，未提供单条子待办追加 API。
- **解决方法**：TodoRepository 追加 `addSubTodo(...)`（TODO 授权扩展注释），TodoRepositoryImpl 用 dao.insert 写 parentId/goalId/progress 0；FakeTodoRepository 同步 override；AdjustmentExecutorTest 断言 parentId/goalId/minutes/父 status 保持 0。

## E-071：022 被动触发只有检测器没有生产者；SharedFlow 先发后收会丢（A4/B2，已解决，已上报）

- **错误原文**（预判修正）：025 §3.4 写「collect 022 suggestEvents」，但全库 grep 只有 PassiveTriggerDetector 定义与测试，无任何生产调用 → 横幅永远不会出现。另 StateUpdater.suggestEvents 为 replay=0 的 MutableSharedFlow，若先 detect 再 collect，tryEmit 的事件直接丢弃。
- **原因**：022 T5 只接了完成/专注/压缩三源，未接 A6 被动检测；规格也未指明生产时机。
- **解决方法**：StateUpdater 构造追加 `chatRepository: ChatRepository? = null`（插到 now 前，保留既有两个 trailing-lambda 测试调用），新增 `detectPassiveTriggers(now): List<SuggestSplit>`：未完成待办逐个检查近 2 次专注 actual/planned<60% 与 TODO+USER 对话近 10 条 ≥3 条弱表达；命中写入 suggestEvents 并返回列表。ChatScreen（仅总管家）与 ReportDetailScreen 的 LaunchedEffect 先 launch collect，再调检测并用返回值直接置横幅；FOCUS 无页面组合 → 不弹窗（A6）。

## E-072：planAdjust 不持久化下的「当场确认」承载（B2，已解决，边界预判）

- **错误原文**（预判修正）：025 §3.1 规定 planAdjust 不持久化（当次展示+确认），但 SummaryViewModel 生成后只 upsert 报告文本，没有可给 UI 确认的提案状态；重进报告页应无提案。
- **原因**：规格把「不持久化」与「须用户确认」并置，需要内存态承载。
- **解决方法**：SummaryViewModel 新增内存 `review: StateFlow<ButlerReview?>`（不写 DB）；ReportDetailScreen 用【管家复盘】marker 拆出复盘段作「管家复盘」卡，并显示 planAdjust 卡：采纳→AdjustmentExecutor.apply 并移除该项，拒绝→仅移除（丢弃）；回到历史报告时仅显示已并入 overallSummary 的复盘文字。补生成昨日用 dayStart+12h 作为复盘 now。

## E-073：023 T2「稍后」冷却放 composable remember + now 非 state，切页签就丢且到点不恢复（B2，已解决，M12 真机发现）

- **错误原文**（真机验证发现）：`PomodoroScreen` 里 `var snoozeUntil by remember { mutableLongStateOf(0L) }` + `val now = System.currentTimeMillis()`。点「稍后」后切到「待办」再切回「番茄钟」，Lazy 页面离开组合 → remember 归零 → 推荐卡立即重新出现；即使不切页签，`now` 不变也不会重组，30 分钟到点后卡片不会自动回来。
- **原因**：把「纯内存态」误当成「放 composable 局部 remember」；冷却应在 Activity 级 ViewModel 中跨页签存活（进程重启归零），并需要可观察时钟触发重组。
- **解决方法**：`PomodoroViewModel` 新增 `_snoozeUntil` StateFlow + `snoozeRecommendation(now = engine.nowMillis())`（now+30min）；`PomodoroScreen` 用 `collectAsState` 读，`onLater = { vm.snoozeRecommendation(now) }`；`nowMillis` 改为 `mutableLongStateOf`，LaunchedEffect 每 500ms tick 同时更新。新增 `PomodoroSnoozeTest` 6 条（初始 0 / +30min / 显式 now / 跨开始与放弃保持 / 二次顺延 / 不改专注态），全量 311/311。真机复验：稍后→切待办→切回番茄钟，推荐卡仍未出现（仅余「开始番茄」自由入口）。




## E-074：深色模式遗漏——InkTone / Budget / Focus 仍写死浅色；系统状态栏图标不随主题（B2，已解决，真机发现）

- **错误原文**（2026-12-26 深色验收）：深色下「最多」「108%」等 InkTag 与 InkNotice 仍是浅粉/浅黄大色块（#F4E2DA / #F4E9CF），预算条用 #C99A3A 高饱和黄；`BudgetScreen.kt` 的 expenseColor/incomeColor 固定 #A0263F/#2E6B4A，`ink4` 在暗底几乎不可见；`FocusScreen.kt` 进度环底环与退出确认字固定浅色 #DCD4C3/#FBF8F2。浅色模式（此前未验收）状态栏时间/图标为白字，在纸底上几乎不可见。
- **原因**：022/025 时 `Theme.kt` 的 InkDark 只覆盖了 MaterialTheme colorScheme；`InkChrome.kt` 的 InkTone 仍是浅色静态常量，Budget/Focus 还绕过令牌；`themes.xml` 只有 Light 父主题且 targetSdk 36 下未设置状态栏图标明暗。
- **解决方法**：`Theme.kt` 新增 `InkExtraColors`（Light/Dark 两套）与 `LocalInkExtra`，`TomatoTheme` 用 CompositionLocalProvider 下发；`InkTone` 的 14 个 val 改 `@Composable @ReadOnlyComposable get()`，Canvas 里的调用提前 hoist 到 composable 作用域；Budget 用 InkTone.Danger/Success/Accent/MeterMid/MeterPale，Focus 底环用 `colorScheme.outlineVariant`、退出确认文字用 `onError`；`tokens.css` 夜读块与 `Theme.kt` 对齐；新增 `values-night/themes.xml` 与双模式 `windowLightStatusBar/windowLightNavigationBar`、`windowBackground` 跟纸色。
- **守门**：`InkThemeContrastTest` 4 条（Robolectric）：深色正文 onBackground/background 12.77:1、onSurface/surface 11.65:1；次要 onSurfaceVariant 对 bg/surface/surfaceVariant 7.57/6.91/6.14 ≥4.5；accent/success/warning/danger/info 对各自 soft 底色 5.17~6.94 ≥4.5，notice 正文对 soft 底 ≥7；全量 315/315。

## E-075：AI 对话聚焦输入框时 adjustPan 把标题和消息顶出；只设 adjustResize 又盖住输入舱（B2，已解决，真机发现）

- **错误原文**（2026-12-26 真机验收）：聚焦「说点什么…」后截图只剩暖光背景和输入舱，学习管家标题与 hello 气泡消失；uiautomator 显示根 Column 高 1841px 且整体 offset −707px → 窗口 `sim={adjust=pan}`。改 Manifest `windowSoftInputMode=adjustResize` 后标题回来，但输入舱完全被键盘盖住（Scaffold 不自动消费 ime inset）；待办页键盘打开时「AI 生成」FAB 还压在快速添加区。
- **原因**：targetSdk 36 强制 edge-to-edge 后未声明 softInputMode 默认 adjustPan；仅 adjustResize 还不够，Compose 需要 imePadding，Scaffold 的 bottomBar / FAB 不会随 ime 隐藏。
- **解决方法**：Manifest 加 `android:windowSoftInputMode="adjustResize"`；MainActivity 用 `WindowInsets.ime.getBottom(density) > 0` 得 imeVisible，键盘时隐藏 InkTabBar，NavHost 加 `Modifier.padding(innerPadding).imePadding()`；TodoListScreen 同法隐藏 AI 生成 FAB；ChatScreen 的 onMention 先 `LocalSoftwareKeyboardController.hide()` 再开提及层。验证：键盘态标题 / hello / 输入舱完整可见；待办快速添加可见，FAB 与底栏隐藏；@待办 打开时键盘已收、玻璃弹层完整。

## E-076：LiquidGlassContrastTest 访问 Theme.kt 的 private InkLight 编译失败（B3，已解决，编译拦截）

- **错误原文**：`LiquidGlassContrastTest.kt:45:56 Cannot access 'val InkLight: ColorScheme': it is private in file.`（InkDark 此前已 internal）。
- **原因**：新增深色守门时只把 InkDark 放宽为 internal，浅色仍 private；玻璃对比度测试要同时验 Light / Dark 的合成色对。
- **解决方法**：Theme.kt `private val InkLight` → `internal val InkLight`（只开放给同 module 测试，无行为变化）；重跑全量 320/320。

## E-077：待办页液态玻璃弹窗首版底文重影 / 键盘下按钮在屏外（B2，已解决，真机发现）

- **错误原文**（2026-12-26 真机验收）：把 TodoDialogs 从 AlertDialog 改成满屏 Dialog + GlassSurface 后，第一版没有局部 scrim——截图中底层「全部待办」「M爱同行homework25」仍清楚透在玻璃标题与输入框后面，和弹窗标题抢读；ManualAddDialog 键盘弹起时底部「取消 / 添加」滚出键盘外（表单本身可滑，但第一屏看不见按钮）。
- **原因**：usePlatformDefaultWidth=false 的 Dialog 铺满全屏，系统默认遮罩只压暗底层，不足以压住高亮正文；GlassSurface 为半透明（面板底部 alpha .66~.84），深色白字透过来仍然醒目。长表单 + 小高度键盘需要依赖滚动容器。
- **解决方法**：`InkDialog` 保留 Dialog + GlassSurface，在可点空白 dismiss 的底层 Box 上叠 `p.scrim.copy(alpha = if (p.isDark) 0.68f else 0.46f)`；面板内容 Column 加 `verticalScroll(rememberScrollState())` 且外层 `imePadding()`；真机验证暗/亮弹窗、AI 生成输入聚焦、ManualAdd 键盘态滑动到「添加」。顺带把原悬浮「AI 生成」FAB 收进快速添加玻璃面板（旧 FAB 会压住「记下」与提示），并新增 todo warning/muted 对比度守门 1 条，全量 321/321。

## E-078：ChatViewModel 整块替换吞掉 local-add 分支收尾行；when 分支漏 is（B3，已解决，编译拦截）

- **错误原文**：`compileDebugKotlin` 连环报 `Unresolved reference 'scopeType'`（类级）、`Const 'val' is only allowed on top level...`（companion 处）、`Syntax error: Missing '}'`；随后 `'when' expression must be exhaustive. Add the 'is Done' branch`、`Classifier 'data class Done' does not have a companion object`。
- **原因**：给 send() 接流式逻辑时用固定行号切片 [111..177] 当 old_string，起点落在 `chatRepository.append(` 的参数行中间，替换把 `)`、`_uiState=Idle`、`return@launch`、`}` 一并吞掉，send() 与 class 边界整体错位、companion 掉到文件级（报错行号随之漂移，掩盖了真正缺口）；AiStreamEvent.Done 是 data class，when 分支写成 `Done ->` 不穷举，须 `is AiStreamEvent.Done`。
- **解决方法**：补回被吞的 4 行（append 收尾 + Idle + return@launch + 括号），Done 分支加 `is`；重跑 compileDebugKotlin 通过。守则=整块替换前确认 old_string 首尾是完整语句边界、替换后先看花括号配平再逐条消错。

## E-079：未配置回退先落库后置状态，messages/uiState 双 Flow 竞态（B2，已解决，测试拦截）

- **错误原文**：`ChatLogicTest.send_offline_appendsFallbackWithoutAi` 断言 `uiState is Error` 失败（333 条中 1 failed）。
- **原因**：离线回退顺序是 append(回退消息)→uiState=Error；observeMessages 与 uiState 是两个独立 Flow，测试 `first { it.size >= 2 }` 一满足就断言 state，此时 Error 尚未派发，仍读到 Sending——真实 UI 上错误条也会晚一拍出现。
- **解决方法**：先置 `ChatUiState.Error` 再 append 回退消息（状态先于消息可见），全量重跑 **333/333**。守则=同一次交互改动两个 Flow 时，更新顺序按「观察者只订其一且先触发」的最不利假设排列。

## E-080：InkMarkdown 首版编译三连（B3，已解决，编译拦截）

- **错误原文**：`Unresolved reference 'BaselineShift'`/`TextDecoration`（`androidx.compose.ui.text.*` import 均已改为 1.11 的 `androidx.compose.ui.text.style.*`）；`Expecting a when-condition`（when 各项尾的逗号）；`Cannot access 'fun CharSequence.indexOf(..., endIndex, ignoreCase, last)' : it is private in file`（三参 indexOf）。
- **原因**：Compose 1.11 包位置；Kotlin when 项不能逗号分隔；stdlib 没有带 endIndex 的 indexOf 重载，编译器误匹配到内部私有候选。
- **解决方法**：改 import；去掉 3 处 when 项尾逗号；新增有界 `findSub(s,needle,from,until)` / `findChar(s,ch,from,until)` 替换 7 处 `indexOf(x,from,end)`；`compileDebugKotlin` 通过，InkMarkdownTest 10 条通过。

## E-081：ChatResponse.completionTokens 重复声明（B3，已解决，编译拦截）

- **错误原文**：`Conflicting declarations: val completionTokens: Int` / `Overload resolution ambiguity`；上一轮加入两字段时没注意构造已有 `completionTokens`。
- **解决方法**：`ChatResponse` 保持 `(content, promptTokens, completionTokens, reasoning="", reasoningTokens=0)` 单一声明；仅补 `reasoningTokens`；ChatStreamingTest 的 `ChatResponse(..., 12, 7, ...)` 应按 prompt=12/completion=7 断言（改 `assertEquals(7, msgs.last().completionTokens)`）。

## E-082：DeepSeek 的 \( … \) / \[ … \] 公式定界符 + 分数优先级（B2，已解决，真机发现）

- **错误原文**：真机公式原样显示 `\(\displaystyle \int xe^{x^2}\,dx\)`，不是排版后公式（模型不用 $ 包裹）；另 `\frac{x+1}{2}` 旧逻辑输出 `x+1/2` 丢括号。
- **解决方法**：`appendInline` 增加 `\(`找`\)`、`\[`找`\]` 两个分支，内容交 appendMath（未闭合按字面）；`SIMPLE_TOKEN` 去掉 `+-`，分数按分子/分母是否原子分别加括号 → `(x+1)/2`、`1/(x+1)`；真机复验 ∫ xe^{x²} dx、1/(1+√x)dx 等渲染正常。

## E-083：回退确认弹窗的 trailingCount 含目标自身（B2，已解决，真机发现）

- **错误原文**：对倒数第 2 条用户消息长按，弹窗写「这条提问及其后的 2 条消息会被删除」，实际目标后仅 1 条。
- **解决方法**：`trailingCount = messages.count { it.id > target.id }`；文案按 0/非 0 拼 `tailPhrase`（0 时「这条回复会被删除」；有尾消息时「及其后的 N 条消息」）；真机验证「这条回复及其后的 1 条消息会被删除」。

## E-084：回退后自动聚焦/弹键盘被 LaunchedEffect key 取消（B2，已解决，真机发现）

## E-090：删旧 dock 后学习笔记页面失去入口（B2，已解决，自查）

- **问题**：待办页旧 dock 移除（笔记 / 复习 / 报告 / 目标 / 学习管家）后，`NoteListScreen` 的 `notes?todoId=` 路由虽保留但没有任何跳转，用户无法再进入拍照笔记；同时 todo AI 的笔记摘要也只能读到已有数据。
- **解决方法**：`ChatScreen` 加 `onOpenNotes: (() -> Unit)?`，TODO scope 在 header 下方显示「▤ 学习笔记」`GlassPillButton`；MainActivity 的 chat 路由传 `onOpenNotes`（取 entry 的 scopeId）→ `notes?todoId=$sid`，进入 NoteListScreen 后点「拍照」仍走 `capture?todoId=$sid` 关联当前待办。真机验证：待办对话→学习笔记→标题「学习笔记」+ 空态「暂无笔记，点右上角拍照」。

- **错误原文**：`LaunchedEffect(pendingEdit) { input = pending; vm.consumeEditText(); delay(80); inputFocus.requestFocus(); ... keyboard?.show() }` → pendingEdit 被立刻置 null，key 变化取消协程，原文回填了但键盘/焦点没来。
- **解决方法**：把 `vm.consumeEditText()` 移到 `keyboard?.show()` 之后（无后续挂起）；真机验证长按「回退并编辑」→ 原文在输入框、光标就位、英文键盘自动弹出。
## E-087：学科对话路由未声明 subjectName 占位 → 学科 AI 降级为「未分学科」（B2，已解决，真机发现）

- **错误原文**：`onOpenSubjectChat` 导向 `chat?scopeType=3&scopeId=…&subjectName=高等数学`，但 composable 的 route 只写 `chat?scopeType={scopeType}&scopeId={scopeId}`；进入后标题仅「学科对话」、AI 回答「目前你的学科是未分学科状态…学科待办 0 条、完成总结 0 篇」。
- **原因**：Navigation Compose 只为 route pattern 中的占位解析参数；只 `navArgument("subjectName")` 不够。`ChatViewModel.subjectName` 取到空串，`subjectScopeFacts("")` 找不到任何待办/资料。
- **解决方法**：route 模式改为 `chat?scopeType={scopeType}&scopeId={scopeId}&subjectName={subjectName}`；重建安装后标题「学科对话 · 高等数学」，AI 回复引用「复习卡片 #13/#14」「1 篇完成总结」。守则：新增可选 query 参数必须同时改 pattern 与 navArgument；真机先看标题里带没带出学科名来确认参数。

## E-088：推理模型把 2048 max_tokens 全花在思考上，Success 仍落库空正文（B2，已解决，真机发现）

- **错误原文**：待办对话上传资料后点「帮我拆解这条待办」→ 气泡只有「思维链 · 2047 tokens」和「本次消耗 2048 tokens · 思维链 2047 tokens」，没有正文。
- **原因**：DeepSeek 的 reasoning tokens 计入 completion/max_tokens；`ChatRequest` 默认 maxTokens=2048 被推理吃满（2047+1），正文 0 字；原成功分支不校验空正文，仍 append 空 content 并置 Idle。
- **解决方法**：ChatViewModel 对话请求 `maxTokens = CHAT_MAX_TOKENS = 4096`；成功后计算 `emptyReply = parsed.first.isBlank() && 无建议/进度`，append `FALLBACK_EMPTY`（保留 reasoning + token 数）并置可重试 `ChatUiState.Error`；ChatStreamingTest 的原 emptyStreamSuccess 断言同步改错态，并新增 reasoning-only 用例。真机长按旧空回复 → 重新生成：823 tokens（思考 494）、正文完整引用 todospace 第 3/5 题。经验：推理模型 max_tokens 要按 reasoning+content 估；Success 也要做空正文兜底。

## E-089：完成总结 MD 含管道表格，InkMarkdown 原样吐 `|`（B2，已解决，真机发现）

- **错误原文**：我的文件 → 完成总结弹窗把 `| 项目 | 内容 |`、`|---|---|` 当普通段落显示，整段 Markdown 源码裸露。
- **原因**：AI 总结模板/润色常输出 pipe 表格，而 InkMarkdown 首版只有段落/标题/列表/代码/引用/公式；没有表格 block。
- **解决方法**：`MdBlock.Table(rows)` + `tableCells` 解析（过滤 `:?-{3,}:?` 分隔行）+ 玻璃表格渲染（列数取最大、缺格补空、表头 muted SemiBold、行间细线）；段落 special 分支识别 `|` 行。InkMarkdownTest 增表格解析断言，全量 **360/360**、50 类；真机已按两列表格展示。

## E-085：长回复滚不到底，token 尾注在屏外（B2，已解决，真机发现）

- **错误原文**：`listState.animateScrollToItem(target)` 把最后一项顶到 LazyColumn 上沿；近 1500px 的长回复底部「本次消耗 644 tokens · 思维链 469 tokens」被输入舱挡住；自动滚动 token 跟随也看不到新行。
- **解决方法**：两条 LaunchedEffect 均传 `scrollOffset=100_000`（animate/stream 两处），由 LazyList 自动 clamp 到末端；真机重新进入对话即滚到末尾，尾注可见；流式内容也能跟到最新 token。

## E-086：Markdown 测试的 `$` 模板与 FakeChatRepository 签名（B3，已解决，编译拦截）

- **错误原文**：`Unresolved reference 'x'` / `'E'`（Kotlin 字符串 `$x^2`、`$$E = mc^2$$` 被当模板）；ChatStreamingTest 追加尾部残留、`FakeChatRepository.append` 报 does not implement abstract member（新增 completionTokens/reasoningTokens 未同步）。
- **解决方法**：源码中的 `$` 改用 `\$` 转义，空 `$` 字符串占位删掉；FakeChatRepository.append 补两参；清掉重复尾部并补回 emptyStreamSuccess 的结束 `}`。全量 **349/349** 通过。

## E-091：粘底滚动只 scrollToItem 不够：先等一帧 + scrollBy 才真到底（B2，已解决，真机发现）

- **错误原文**：`listState.scrollToItem(target, 100_000)` 只把最后一项对齐到上沿；长回复尾部「本次消耗 … tokens」被输入舱挡，首屏进入与流式跟随也到不了底。
- **原因**：LazyList 的 scrollOffset 不会自动 clamp 到末端；且 `bottomOverlayPx` 首帧尚未测量，LaunchedEffect 在布局前执行。
- **解决方法**：新增 `suspend fun LazyListState.scrollToEnd(target)` = `scrollToItem(target, 100_000)` + `scrollBy(Int.MAX_VALUE.toFloat())`；粘底 LaunchedEffect 前加 `withFrameNanos {}` 等一帧布局；新增 `LaunchedEffect(bottomOverlayPx)` 贴底；真机首屏/发送/流式都滚到末条。
- **守则**：要真贴底用 scrollBy 大值，且先等一帧布局。

## E-092：输入舱重叠 36dp 会盖住末条 token 尾注，改回留 8dp 间隙（B2，已解决，真机验收）

- **错误原文**：为展示折射把 bottomInset 设为 bottomOverlayPx−36dp 让末条插到输入舱下，结果 token footer 被压住；改 reserve 60dp 又因内容短不可滚而无效。
- **解决方法**：`bottomInset = bottomOverlayPx + 8dp`，停底时末条完整停在输入舱上方；折射改由常规滚动（已滚出的内容穿过玻璃）与键盘弹出时（输入舱上移）可见；保留 18dp blur + 1.04 缩放 + 对齐采样，并补 refractive 特调 tint 与对比度守门测试（361/361）。
- **守则**：玻璃折射不要靠永久遮挡重要内容，用滚动/键盘态呈现即可。

## E-093：Kotlin when 分支尾逗号与 internal 类型暴露（B3，已解决，编译拦截）

- **错误原文**：`ContextAssembler.subjectReferenceFacts` 里 `else -> "", // SUBJECT...` → `Return type mismatch: expected 'String', actual 'Any'` + `'else' entry must be the last one in a 'when' expression`；`ChatPicker.kt` 报 `'public' function exposes its 'internal' parameter type argument 'ChatPickerGroup'` / `'ChatPickerRow'`。
- **解决方法**：注释移到 else 分支上方、去掉分支尾逗号；`ChatAtPicker` / `ChatSkillPicker` 改 `internal`。仅编译层，全量 371/371。

## E-094：@ 选择器展开后输入舱被键盘顶出，且首屏只见文件（B2，已解决，真机发现）

- **错误原文**：@ 选择器（头部 + 270dp 列表）+ 输入舱 + header 在 `adjustResize` 后超出可用高度，截图只见选择器，输入框 `@` 被键盘顶出；默认「全部」只露文件组，看不到学科 / 待办。
- **解决方法**：选择器 header 压成单行 `@ 引用 · 选文件、学科或待办 · 当前层级可见`；列表 `heightIn(max = 150.dp)`；加 `全部 / 文件 N / 学科 N / 待办 N` 分类胶囊（点一下只列该组），兼顾分类可达与输入舱可见；真机复验 composer 的 @ 与发送键都在键盘上方。
- **守则**：键盘常驻的浮层，先算「屏幕 − 键盘 − header − composer」剩多少 dp，再定列表上限。

## E-095：中文输入法在 / 后自动补空格，技能选择器不触发（B2，已解决，真机发现）

- **错误原文**：真机输入 `/` 后 BasicTextField 值为 `/ `（IME 自动补尾空格）；`detectChatTrigger` 的 `(^|[\s，。！？；：、])([@/])([^\s@/]*)$` 要求触发符在末尾，`query` 变成空但仍被尾空格挡住 → `/ 技能` 不出现。
- **解决方法**：`detectChatTrigger` 先 `text.trimEnd()` 再匹配（`start` 仍按原文下标，可用于替换）；`replaceChatTrigger` 从 start 截到原文末尾（同时带走尾随空白）；补 `detectChatTrigger("/ ")`、`"看看 @高数  "`、`replaceChatTrigger("请 / ")` 断言。
- **守则**：触发检测要容忍 IME 的尾随空白；只 trim 检测副本，不改变原文 start 下标。

## E-096：取消「命令」按钮后 CommandDeck 失去入口（B2，自查，已解决）

- **风险**：原命令台仅靠输入舱「命令」按钮开关；按需求删按钮后 CommandDeck 无法打开/收起。
- **解决方法**：`/` 技能新增 `终端命令`（id `command`，仅 `ChatScope.USER`，`ChatSkillAction.OPEN_COMMAND_DECK`）；选中后去掉 `/query`、`keyboard?.hide()`、`showCommand=true`；`CommandDeck` 头部加 `GlassPillButton("收起")` 调用 `onClose`（清 pending/notice）；确认/取消语义不变。真机走通 `/`→终端命令→命令台→收起。
- **守则**：删一个入口前先确认功能还有第二个可达路径，否则把它挂到新的命令体系上。

## E-097：选完 @ / 技能后继续输入插到 token 前面（B2，已解决，真机发现）

- **错误原文**：选 `/拆解任务` 后输入框显示 `/拆解任务 `，此时直接键入 `@` 得到 `/@拆解任务`；继续输入不会接在 token 后。
- **原因**：输入态是 `String` 的 `BasicTextField(value=...)`，用 `input = replaceChatTrigger(...) + " "` 程序化替换后内部 selection 没跟到末尾，保留/归到旧位置。
- **解决方法**：`var inputField by remember { mutableStateOf(TextFieldValue("")) }`，`val input = inputField.text`；`@`/`/` 选择器 `onPick` 一律 `TextFieldValue(newText, TextRange(newText.length))`，回退 `pendingEdit` 也带 TextRange；`ChatComposer(input: TextFieldValue, onInputChange: (TextFieldValue)->Unit)`；发送/拦截命令后 `TextFieldValue("")` 重置；token 高亮 `remember(input.text, p)`。真机复验：选 `/拆解任务` 后键入 ` myplan` → `/拆解任务 myplan`；再 `@` 选文件 → `/拆解任务 myplan @文件[fusion_diff_notes.md](2) `。
- **守则**：凡程序化改可编辑文本并期望后续键盘续写，必须用 TextFieldValue 明确携带 selection；String 重载不支持设定光标。

## E-098：缩略技能表把第 7 项 `/终端命令` 挤出视口（B2，已解决，真机发现）

- **错误原文**：`ChatSkillPicker` 两列只显示名称后，`heightIn(max=166.dp)` 仅容纳 3 行（6 项）；第 7 项 `/终端命令` 需要滚动才可见。
- **解决方法**：内层滚动列 `heightIn(max=206.dp)`（仍保留 verticalScroll 兜底）；真机确认 7 项 `/今日规划 /拆解任务 /费曼讲解 /出题自测 /知识大纲 /学习复盘 /终端命令` 全显。

## E-099：终端工具卡状态更新不滚底，卡片被输入舱遮住（B2，已解决，真机发现）

- **错误原文**：/终端命令 发送后工具卡在 planning→awaiting→running→ok 状态间更新 `content`，但 message 数量不变；原滚底 LaunchedEffect(messages.size, sending) 不重跑，新卡片底下部分被底部输入舱盖住。
- **解决方法**：`val lastMsg = messages.lastOrNull()`；`LaunchedEffect(messages.size, lastMsg?.id, lastMsg?.content, sending)` 重新 `withFrameNanos{}` 后 `listState.scrollToEnd`；并实测 `ls /sdcard` 63ms 完成与文件编辑 44ms 完成卡都在输入舱上方。

## E-100：Termux 0.118.3 需要 allow-external-apps=true（真机）

- **错误原文**：`RunCommandService requires allow-external-apps property to be set to true in ~/.termux/termux.properties`。
- **解决方法**：`adb shell run-as com.termux` 写入 `files/home/.termux/termux.properties`（无该目录时新建）`allow-external-apps=true`，force-stop 后重试；TermuxCommandExecutor.friendlyTermuxError 返回中文修复指引（列出原命令），TerminalToolCard 在 error 含 allow-external-apps 时显示「打开 Termux 设置 allow-external-apps」按钮。设备复验：`ls /sdcard` 返回大目录输出、✓ 完成、耗时 63ms；文件编辑 `t36_note.md` 成功 44ms。

## E-101：termux-toast 经 Termux:API 在 Android 15 挂起（A4/B2，已解决，方案替换）

- **错误原文**：`termux-toast "该喝水了"` 执行卡在…执行中 15s → ✗ 超时；实际进程 `termux-api` 持续存在不退出，logcat 无广播结果；`ls /sdcard` 与文件编辑不走 API 均正常。
- **原因**：Termux 0.118.3 的 background RUN_COMMAND 用 `AppShell.waitFor`；termux-toast → termux-api 客户端 + Termux:API 服务在 Android 15 被缓存冻结/不响应，客户端一直挂起；已对照 Termux issue #4616 / termux-api #853 同类问题。
- **解决方法**：新增 TermuxReminderReceiver（manifest exported）+ `am broadcast -n com.tomato.clock/.service.reminder.TermuxReminderReceiver -a com.tomato.clock.action.TERMUX_REMINDER --es text '…'`，由本应用发高优通知+Toast；TermuxAiAdvisor.SYSTEM_PROMPT 提醒用该广播而非 termux-toast/termux-notification；localPlan 提醒模板也改广播命令（F0 原本允许自家 action 的 am broadcast → LOW 自动执行）；`parsePlanned` 对漏写 `-n` 的提醒广播自动补组件。真机复验（显式组件）：`/command remind me drink water` → 规划中 → ✓ 完成，dumpsys notification 见 pkg=com.tomato.clock「习刻提醒 / Drink water」、channel=termux_reminders，同时 Toast 显示 Drink water。人工广播同样能触达（验证显式组件）。

## E-102：隐式 am broadcast 未投递到 manifest receiver（B2，已解决，真机发现）

- **错误原文**：AI 已输出 `am broadcast -a ...TERMUX_REMINDER --es text '…'` 且工具卡 ✓ 完成，但 dumpsys notification 无 termux_reminders channel/通知。
- **原因**：Android 8+ 对 manifest-declared receiver 的隐式广播投递限制；仅 action 的广播未到达。显式组件发送后，收到 Toast 与 NotificationRecord（channel=termux_reminders，android.title=习刻提醒）。
- **解决方法**：广播命令必须带 `-n com.tomato.clock/.service.reminder.TermuxReminderReceiver`；本地模板、prompt、测试均写入；AI 漏写时 parsePlanned 归一化；测试 `aiReminderBroadcastWithoutComponentIsNormalized` 守门。

## E-105：真机验证暴露的三处缺陷（A3，已解决，真机发现）

- **错误原文**：① 目标列表卡片出现 `TodoEntity(id=31, title=…, …)` 对象串；② 报告页手动「生成今日总结」生成的正文缺少「### 目标能力负反馈」段（仅闹钟 21:30/07:00 路径有）；③ 设置页点 Health Connect 授权，权限页 161ms 自动关闭不显示，logcat `PermissionsActivity: App should support rationale intent, finishing!`。
- **原因**：① `"已完成 $done/$leaves 项 · $pct%"` 直接插入 List 对象；② ReportDetailScreen 自行构造 SummaryViewModel，未传 `planFeedbackRunner`；③ Android 14+ 要求声明 rationale 用的 `VIEW_PERMISSION_USAGE` action + `HEALTH_PERMISSIONS` category，且需与 `ACTION_SHOW_PERMISSIONS_RATIONALE` 并存。
- **解决方法**：① 文案改 `${leaves.size}`；② 传入 `DailyPlanFeedbackRunner(goalRepository, todoRepository, goalPlanRepository)`；③ AndroidManifest 的 HealthPermissionActivity 追加第二个 intent-filter（`android.intent.action.VIEW_PERMISSION_USAGE` + category `android.intent.category.HEALTH_PERMISSIONS`）。真机复验：目标卡片正常计数、报告含负反馈段、授权页正常弹出且已连接。

## E-108：对 String 使用 `use{}` 导致联网检索客户端编译失败（B3，已解决，编译拦截）

- **错误原文**：`WebSearchClient.kt:80:65 Cannot infer type for type parameter 'R'` / `Unresolved reference. None of the following candidates is applicable because of a receiver type mismatch: fun <T : Closeable?, R> T.use(block: (T) -> R): R`（tavily/bocha 两处）。
- **原因**：`post()` 已返回 `String`，`Closeable.use{}` 不适用于 String（此前 AiClient 的 `resp.use{}` 是 Response 才成立）。
- **解决方法**：`val text = post(url, body, key)` 后直接 `json.parseToJsonElement(text)` 解析；错误分支改 `return SearchOutcome.Failed(...)`。修后 `compileDebugKotlin`/`testDebugUnitTest`/`assembleDebug` 全过。

## E-109：真机点 BACK 误退出新建目标向导（B2，已解决，测试方法修正）

- **现象**：向导第 1 步输入目标后发 `adb shell input keyevent KEYCODE_BACK` 想收起键盘，键盘已收起时该事件被导航处理，直接退回目标列表、输入内容丢失。
- **原因**：BACK 是系统导航键，只有 IME 在前台时才会被键盘优先消费；不能把它当「收键盘」的通用手段。
- **解决方法**：改用点击键盘工具栏收起箭头，或临时 `adb shell ime disable <id>` 使键盘不弹（操作完 `ime enable` + `ime set` 恢复）；后续步骤一律先 `uiautomator dump` 取 bounds 再 tap，避免按截图缩放猜坐标。

## E-110：Room 升到 v7 后既有迁移测试缺 MIGRATION_6_7（B3，已解决，测试拦截）

- **错误原文**：`MigrationV2Test > migrationV1ToV2_validatesAndKeepsData FAILED ... IllegalStateException`（V3/V4/V5 同类，共 5 条），Room 报 `A migration from 1..4 to 7 was required but not found`。
- **原因**：v7 新增 `knowledge_points` / `todo_knowledge` / `replan_logs` 与 `goal_plans.planVersion`，迁移测试的 `Room.databaseBuilder(...).addMigrations(...)` 只注册到 `MIGRATION_5_6`。
- **解决方法**：五个测试的 `addMigrations(...)` 末尾统一追加 `AppDatabase.MIGRATION_6_7`；`testDebugUnitTest` 398 项恢复全绿（同时验证 v1→v7 全链路迁移后的实体校验）。

## E-111：目标调研走了本地大纲回退（B2，已解决 · 0.1.7 多源方案）

- **现象**：真机新建「KotlinCoroutine」目标，预览中的知识点全部是「目标 · 基础概念与术语」这类本地模板名，说明 `GoalPlanAi.researchKnowledge` 失败后按设计回退；设置页此时默认 Jina（免 Key）。
- **原因（0.1.7 复核）**：① `s.jina.ai` 在本机网络不可达（`adb shell ping s.jina.ai` 100% 丢包），DuckDuckGo / Wikipedia / Mojeek 同样超时；② 单源失败即整体失败，没有并行兜底；③ `researchKnowledge` 首版 maxTokens/读超时组合在慢中继上容易超时。
- **解决方法**：① 检索改为 `auto` 默认模式：Bing 中国（`cn.bing.com`）、Jina、DuckDuckGo、Wikipedia、Mojeek 五源并行，单源 `callTimeout=8s`，部分成功即去重合并，全部失败才回退；② 每源失败/空结果写 logcat（`WebSearchClient`），界面提示附带失败原因；③ 提示词片段压缩为 5 条 × 300 字，调研/分配 maxTokens=3072，AiClient 读超时 90s；④ 真机实测：`auto search ok: Bing · 6 hits`，预览标注「已联网检索（自动多源（Bing）· 6 条来源）」；⑤ 仍保留「AI 知识 → 本地大纲」降级链并明确标注，不伪造联网结果。

## E-112：目标生成时 AI 返回 `content=null` / 中继 429 导致归纳回退（B2，已缓解 · 外部配额待复验）

- **错误原文**：`AiClient: completeJsonObject failed: parse raw=null`；随后 `complete failed: quota http=429`。
- **原因**：① 云端/中继对长提示词 + `response_format=json_object` 的组合返回 `message.content=null`（推理预算或中继实现差异）；② 短时间内多次测评/调研/分配调用触发中转 429 配额。
- **解决方法**：① `AiClient.parseJsonObject` 容错（围栏/前后缀抽取）；② `GoalPlanAi.requestJson` 首次失败时追加「只输出 JSON」并关闭 jsonMode、放宽 maxTokens 重试一次；③ 仍失败则按设计回退本地大纲并在界面标注来源；④ 429 属外部配额，需间隔重试或更换 Key/中继；**待复验**：配额恢复后确认 AI 版「子目标/资源/里程碑/项目」与即时验证弹窗的真机表现。

## E-113：排序比较器里调用 suspend 函数导致编译失败（B3，已解决，编译拦截）

- **错误原文**：`GoalDetailScreen.kt:164:41 Suspension functions can only be called within coroutine body`（另 304、345 行同类，共 3 处）。
- **原因**：`sortedWith(compareBy({ reviewPriority(it.id, links) }, ...))` 直接在比较器 lambda 中调用 suspend 的 `reviewPriority`，而 `Comparator` 是同步接口，编译器无法在协程外调用挂起函数。
- **解决方法**：在协程内先预计算 `val priorities = list.associate { it.id to reviewPriority(it.id, links) }`，再写纯比较器 `compareBy({ priorities[it.id] ?: 100 }, { it.startTime ?: Long.MAX_VALUE })`；三处重排路径（自动/手动/滚动细化）统一修复后编译通过。

## E-114：AppContainer 漏注册 MIGRATION_7_8（0.1.9，已解决，真机前静态发现）

- **错误现象**：`app/src/main/java/com/tomato/clock/di/AppContainer.kt` 中 `Room.databaseBuilder(...).addMigrations(...)` 只列到 `MIGRATION_6_7`；0.1.8 新增的 `MIGRATION_7_8` 只写进了 `AppDatabase` 常量，未注册。Room 版本升到 v8/v9 后，旧设备打开即抛 `IllegalStateException: A migration from 7 to 9 was required but not found`。
- **原因**：迁移常量与注册点分离（两处需同步），0.1.8 只改了常量与测试，漏改装配处。
- **解决方法**：在 `AppContainer` 的 `addMigrations(...)` 末尾补齐 `MIGRATION_7_8`、`MIGRATION_8_9`；四个 MigrationV* 测试类的 `addMigrations` 同步补 `MIGRATION_8_9`。真机 v8→v9 升级启动无异常。

## E-115：接口新增抽象方法导致既有测试替身编译失败（0.1.9，已解决，编译拦截）

- **错误原文**：`Class 'FakePomodoroRepository' is not abstract and does not implement abstract member` / `Class 'FakeSettingsRepository' is not abstract and does not implement abstract members`（共 7 处）。
- **原因**：v9 给 `SettingsRepository`（4 个方法）与 `PomodoroRepository`（`sessionsForTodo`）加了抽象方法，测试替身未同步。
- **解决方法**：新方法在接口上提供默认实现（`setDayEndHour` 等空实现、`sessionsForTodo` 返回 `emptyList()`），`DataStoreSettingsRepository` / `PomodoroRepositoryImpl` 正常覆写；既有替身零改动，全量单测恢复全绿。

## E-116：自测卡文案引用未定义的 palette 变量（0.1.9，已解决，编译拦截）

- **错误原文**：`GoalDetailScreen.kt:516:63 Unresolved reference 'p'`。
- **原因**：详情页主体用 `MaterialTheme.colorScheme.*`，没有 `p = rememberGlassPalette()`；新增的「刚才的口述题，实际结果如何？」沿用了其他页面的 `p.muted`。
- **解决方法**：改为 `MaterialTheme.colorScheme.onSurfaceVariant` 后编译通过。

## E-117：追问对话框可能对 AI 重复发起重排请求（0.2.0，已解决，代码审查发现）

- **问题现象**：`ReplanInterviewDialog` 点击「继续」时，若本轮回答后 AI 判定信息已足够，按钮内会调用 `generate()`；同时负责「判定完成后生成」的 `LaunchedEffect(state.finished, state.round)` 也会触发一次，极端时序下重排 AI 会被调用两次。
- **影响**：浪费 token；两次结果先后写入 `drafts`，用户可能在预览里看到被覆盖后的版本；也可能出现「正在应用」与「正在了解情况」状态错乱。
- **解决方法**：删除按钮内的手动 `generate()`，只保留 `commitRound()` + `engine.ask()`，生成统一由 `LaunchedEffect` 触发；`generate()`/`applyPlan()` 由 `busy` 短路保护，保证同一时刻只有一个请求。

## E-118：自动追问卡在「信息已足够」时卡死（0.2.1，已解决，实现时发现）

- **问题现象**：`AutoClarifyDialog` 首次进入调用 `engine.ask`，若 AI 判定 `sufficient=true`，`ClarifyState.withDecision` 会把状态置为 `finished` 但 `questions` 为空；对话框因此渲染成一张没有问题、没有可点「继续」的空白卡，原动作（拆解待办 / 发送消息）也不会执行。
- **原因**：`onProceed` 只在用户点「继续」后调用，而「首次判定即足够」不会走按钮分支。
- **解决方法**：`LaunchedEffect(Unit)` 拿到首次判定后，若 `next.finished` 立即 `onProceed(originalInput)`，卡片直接关闭并放行；其余情况才展示问题。

## E-119：目标 AI「无法调用」= 中转站 24 小时 100 次额度用尽（0.2.2，已定位，外部额度）

- **现象**：目标创建向导的澄清/测评/规划全部退回本地方案，界面看起来像「AI 无法调用」。
- **排查证据**：`adb logcat -s AiClient:W` 中所有请求均返回同一错误：
  `http 429 body={"error":{"code":"","message":"You have reached the request limit: maximum 100 requests in 1440 minutes (request id: ...)","type":"new_api_error"}}`。
  设备配置为 `https://api.y-api.bestvirtualgoods.com/v1` + `deepseek/deepseek-v4-flash`，Key 有效（否则应为 401/403），请求路径 `${baseUrl}/chat/completions` 正确。
- **结论**：不是 API 之间的代码 bug；是该中转站的**每日请求上限（100 次 / 1440 分钟）已用完**，流式聊天同时段也全部 429。
- **处理**：① `AiClient` 记录非 2xx 的响应体片段（不含 Key）；② 新增 `AiResult.Failure.describe()`；③ `GoalPlanner.clarify` 增加 `onFailure`，目标向导在问题上方显示「AI 额度不足或被限流（HTTP 429）」；④ 调研/规划/重排的兜底文案带具体原因。
- **用户侧建议**：等待额度窗口重置、更换中转 Key/模型，或在设置页临时关闭 AI 以走纯本地方案。

## E-120：模型列表单测用例数据写错（0.2.3，已解决，测试失败拦截）

- **错误原文**：`org.junit.ComparisonFailure: expected:<[a/b, c, d, e]> but was:<[a/b, c, a, d, e]>`（`ModelPoolTest.parseSupportsMultipleSeparatorsAndDedupe`）。
- **原因**：用例想验证「重复项被去掉」，但输入 `"a/b, c，a; d\ne"` 首项是 `a/b`，`a` 并不是重复项，期望值写错。
- **解决方法**：改用 `"x, y，x; x"` 验证去重（期望 `[x, y]`），原输入改为验证分隔符与顺序；全量单测恢复全绿。

## E-121：对话模型胶囊把模型名截成了尾巴（0.2.4，已解决，真机验证发现）

- **现象**：输入舱模型胶囊显示为 `ek/deepseek-v4-flash ▾`，用户看不出当前选的是哪个模型。
- **原因**：实现时用 `modelLabel.takeLast(20)` 保留末尾 20 字符，长 id（`deepseek/deepseek-v4-flash`）刚好被切掉前缀。
- **解决方法**：改为保留前 28 字符，超长补 `…`；短名（如 `auto`）原样显示。



## E-122：添加提供商弹窗底部按钮被输入法挡住（0.2.5，已解决，真机验证发现）

- **现象**：点开「添加模型提供商」填写 API 密钥后，键盘占掉下半屏，「创建提供商」按钮被压在键盘下面点不到；尝试点击时反而把弹窗关掉且配置没有保存（DataStore 里 i_providers 仍为空）。
- **原因**：Compose Dialog 窗口不随输入法 resize，弹窗固定占屏幕 88% 高度，底部操作行正好落在键盘窗口下方；把操作行移进滚动区后，滚动又被 OutlinedTextField 的文字选择手势吞掉，且滚动到底时按钮已超出 Dialog 窗口可点范围。
- **解决方法**：操作行恢复为固定底部，并给弹窗外层 GlassSurface 加 Modifier.imePadding()：键盘出现时可用高度被压缩，标题/滚动区/底部按钮一起上移，按钮始终在键盘上方；后续真机验证「创建 → 编辑加模型 → 保存」全链路可点、DataStore 正确落盘（i_providers 与加密的 i_provider_keys）。

## E-123：ProviderPoolTest 候选顺序断言写错（0.2.5，已解决，单测拦截）

- **错误原文**：expected:<[a2, b2]> but was:<[shared, a2, b2]>（ProviderPoolTest.candidates_overrideModelGoesFirstAndHintWins）。
- **原因**：手选模型 shared 同时存在于两个 provider，候选里会先排两组 shared（hint provider 优先），用例却按「只剩一个 shared」写期望。
- **解决方法**：期望改为 drop(1) 后为 [shared, a2, b2] 并断言第二个候选的 provider 是 ；全量单测 504/504 恢复全绿。
## E-124：对话多工具重构后「只输出思维链」用例失败（0.2.6，已解决，单测拦截）

- **错误原文**：ChatStreamingTest.reasoningOnlyReplyKeepsReasoningAndShowsRetryableError FAILED（断言 msgs.last().reasoning == "想了很久"、completionTokens == 2048 不成立）。
- **原因**：把 send() 的 AI 调用抽成 converse() 时，正文为空、也没有工具调用的分支改成了 chatRepository.append(..., FALLBACK_EMPTY, now())，漏掉 
easoning/ completionTokens/ reasoningTokens 三个参数；原实现是带着这些统计一起落库的。
- **解决方法**：FALLBACK_EMPTY 回退消息恢复携带 ullReasoning.trim()、completionTokens、
easoningTokens；全量单测 515/515 通过。
## E-125：MiMo 原生 tool_call XML 泄漏到聊天正文（0.2.8，已解决，真机反馈 + 单测覆盖）

- **现象**（截图：目标对话）：用户「帮我重新细化目标」，MiMo-V2.6-flash 回复正文末尾直接出现
  `<tool_call><function=ask_user_question><parameter=questions>[{"question":…}]</parameter></function></tool_call>`，
  整段协议原文显示在气泡里，本次 921 completion tokens 基本全是噪音；而且 sk_user_question 这个工具我们从未定义。
- **原因**：
  1) ChatTools.parse() 只识别单行 [TOOL]{...}，其它格式原样保留 → 落库并显示；
  2) 提示词只写了「可以调用工具」，既没禁止 XML/函数式语法，也没说明调用清单之外的工具不存在，模型自行发明了提问工具；
  3) 未知工具会通过 MUTATING 之外的分支混进确认卡（describe() 兜底直接打印原始 args）。
- **解决方法**：
  1) parse() 同时支持 <tool_call>…</tool_call>（<function=name> + 多个 <parameter=key>，参数优先按 JSON 解析）、裸 {"name":…,"args"/"arguments":…} 行与 [TOOL] 行；再用 RESIDUAL_TAGS 兜底剔除未闭合/残缺标签与多余空行，保证协议噪音永不入正文、不落库。
  2) 新增 isKnownTool() 白名单：只有 list_todos / add_todo / update_todo / complete_todo / delete_todo / set_goal_progress 会被执行；sk_user_question 通过 questionsToText() 转成「1. 问题（标题）＋ A. 选项 —— 说明」的中文提问，其它未知工具只提示「AI 想调用暂不支持的工具 X，已忽略」。
  3) 提示词增加「禁止事项（违反会导致输出作废）」：禁止 <tool_call>/<function=/<parameter= 语法、禁止发明清单外工具名、需要澄清时直接在正文按 1./2./3. 列问题并给 A–D + E 其他。
  4) 单测新增 6 条：XML 整块解析并剥离、未闭合 XML 兜底、裸 JSON 调用、未知工具不可执行、VM 层「XML 提问不落库原始标签」与「未知工具仅提示」。全量 527/527 通过。
- **备注**：修复前已经产生的历史消息里仍留有那段 XML，可在对话里长按该条消息回退（会删除它及之后的回复）后重新生成。
## E-126：when (SearchOutcome) 未穷尽导致编译失败（0.2.9，已解决）

- **错误原文**：ChatToolExecutor.kt:45 'when' expression must be exhaustive. Add the 'Disabled' branch or an 'else' branch.
- **原因**：com.tomato.clock.ai.web.SearchOutcome 除 Ok / Failed 外还有表示「未配置」的第三种子类型，写 when 时只覆盖了前两种。
- **解决方法**：补 else -> ChatToolResult(call, false, "联网检索暂不可用")，保留 Ok/Failed 的差异化提示；全量 534 条单测全绿。
- **经验**：对既有 sealed 类做 when 分支时，先用 Grep 确认全部子类型，或直接写 else 兜底。
## E-127：提问回答后「续跑」测试偶发不等待（0.2.10，已解决）

- **错误原文**：ChatMultiToolTest.nativeXmlAskUser_opensQuestionCardWithoutLeakingXml → expected:<2> but was:<1>（第二次 AI 请求未发生）。
- **原因**：nswerAsk() 在 iewModelScope.launch 内部才把 _uiState 置为 Sending，测试的 waitIdle() 可能在此之前就返回 Idle，直接断言请求次数。
- **解决方法**：在启动协程**之前**就置 _uiState = Sending（confirmToolPlan() 早就是这种写法），并把「是否还有待确认计划」提前取快照；538 条单测全绿。
- **经验**：凡是「用户操作 → 异步续跑」的入口，状态切换要放在协程外，既方便观察者/测试等待，也避免连点。

## E-128：0.2.11 工具集施工中断——handler 未实现、Android 桥未接（A4，已解决，编译拦截）

- **错误原文**：ChatToolExecutor.kt:63 等 13 处 `Unresolved reference 'getDeviceStatus'`（以及 getHealthData/queryEvents/createEvent/setAlarm/startTimer/writeNote/readNote/saveMemory/searchMemory/reflectOnTask）。
- **原因**：上一轮只写完了 ChatTools 清单、ChatToolExecutor 分支、PerceptionTools/ExecutionTools 接口与 ChatToolBridges 实现，尚未写 executor 私有 helper，也未把 bridge 注入 AppContainer/ChatViewModel；另 AppContainer 的 addMigrations 漏了 MIGRATION_9_10。
- **解决方法**：补齐 13 个 handler 并通过注入参数调用 bridge；ChatViewModel 增加 deviceStatusProvider/healthFactsProvider/calendarGateway/alarmGateway/noteStore/memoryRepository/focusStarter/widgetRefresher 可选参数与 ChatToolExecutor 命名传参；AppContainer 增加 8 个 lazy 桥；ChatScreen 全量传入。全量 545 测试通过，APK 装到新设备 7PPZEMJNOREEOBVO 启动正常。
- **经验**：跨层新增工具顺序固定：常量+prompt → domain 接口 → Android 实现 → executor handler → DI → VM → UI；每一层先 grep 消费方，再补编译。

## E-129：迁移测试链只到 8_9，DB 已升 v10（B2，已解决，测试拦截）

- **错误原文**：MigrationV2Test 等 5 条报 `IllegalStateException: A migration from 1 to 10 was required but not found.`
- **原因**：AppDatabase 新增 v9→v10（ai_memories）后，迁移测试链只注册到 8_9；AppContainer 的 addMigrations 也漏了 9_10。
- **解决方法**：4 个迁移测试文件与 AppContainer 全部补齐 `MIGRATION_9_10`；现全量 545 通过。
- **经验**：新增 Migration 后先 grep `addMigrations(` 全项目，把测试链与生产链一起补到最新 version。

## E-130：search_tools 关键词目录缺「健康」「设备」（B2，已解决，单测拦截）

- **错误原文**：`searchToolDefinitions("健康")` 找不到 GET_HEALTH_DATA；动态路由端到端里 `search_tools{"query":"设备"}` 返回 0 条 → get_device_status 仍被未加载拦截，`reads expected 1 but was 0`。
- **原因**：长尾工具定义写了英文 Health Connect、没写中文「健康数据」「设备状态」。
- **解决方法**：两条定义前置关键词「设备状态」「健康数据」并补目录断言；全量 545 通过。
- **经验**：给模型检索的文档必须用用户/模型可能输入的词作关键词，而不是仅用实现术语。

## E-131：report_progress / confirm_action 被误放进写入确认卡（A2，已解决，代码审查）

- **错误原文**（预判修正）：handleToolCalls 原本 `actionable = known.filterNot { it.name == ASK_USER }`，于是 report_progress / confirm_action 被当作 mutating 放进 `_toolPlan` 并要求「全部执行」，与它们只是界面/确认回执的语义不符。
- **原因**：0.2.11 新增两个 UI 工具后，原分流只认识 ASK_USER。
- **解决方法**：`uiNames = setOf(ASK_USER, REPORT_PROGRESS, CONFIRM_ACTION)` 从 actionable 排除；report_progress 写入 `_taskProgress`；confirm_action 写入 `_confirmAction` 并暂停；新增 `answerConfirm(approved)` → 回执 `ChatTools.resultsText(listOf(...))` → converse 同轮续跑；任一 UI 卡等待时 uiState 回 Idle，不自动继续。新增 ViewModel 测试 2 条。
- **经验**：工具分类不能只有「读 / 写」二元；UI 型工具需要独立的第三类状态与回流。



## E-132：ChatResponse 没有 finish_reason → length 截断被当正常完成（A2，已解决，代码审查/单测）

- **错误原文**：用户截图显示目标对话长回复停在「继续补齐后两阶段…并开始第二阶段：」，消耗 1561 tokens / 思维链 1530；发「继续」仍停在冒号。`AiClient.parseChatResponse` 只取 `content`，`readSseStream` 只累计 delta，完全忽略 `choices[0].finish_reason`。
- **原因**：未读取 `finish_reason`，无法区分真正结束与被输出上限截断。
- **解决方法**：`ChatResponse` 增 `finishReason: String = ""`；流式/非流式都解析 `finish_reason`（SSE 中即使 choices 只有 finish 没有 delta 也读；usage-only chunk 仍更新 token）。`ChatViewModel` 对 `finishReason == "length"` 自动续写。
- **守则**：调用 LLM 必须保留 finish_reason；被截断和模型说「我没有更多了」不是同一件事。

## E-133：长上下文无预算 → 目标 facts 被 85+ 待办和摘要顶满（B2，已解决，单测）

- **错误原文**：用户大目标下 `goalScopeFacts` 会列所有待办并给每条待办最近 4 条对话摘要、`docsIndexText` 无限文档；`buildReq` 直接带最近 20 条历史，单条可上千字；`maxTokens=4096` 时 prompt 吃掉输出预算，产生 length 截断。
- **原因**：0.2.6 之后工具/资料/对话累积，但上下文组装还是全量注入思维。
- **解决方法**：`GOAL_DIGEST_LIMIT=10`、`DOC_INDEX_LIMIT=8`，同类 subject 也限流；未展开待办只留 `#id 标题 · 状态 · 学科 · 分钟 · %` 并提示用 list_todos 查详情；linkedGoal 用 4/4 摘要模式；docs 摘要 220 字/资料 120 字；`todoChatDigest` 限 4×60 字；新增 `fitHistory`（总 5000、单条 1400）与 `fitFacts`（9000，引用 6000，base 保底 3500），超限加「已省略…」提示。
- **守则**：要 AI 不猜 id，就列全 id 索引；但摘要和正文一定要有预算。

## E-134：finish_reason 缺失/stop 的冒号截断与半截 [TOOL] 漏判（B2，已解决，单测）

- **错误原文**：网关可能送 `finish_reason=stop` 但正文实际停在「…：」或「[TOOL]{"name":"add_todo","args":{"title":"半截」；单靠 finish_reason 判断会直接落库并在用户「继续」时重新生成而接不上。
- **解决方法**：`looksIncomplete(text)` 检查结尾冒号/逗号/分号或引号/括号未配对；新增 `ChatTools.hasIncompleteToolCall`（逐行解析 `[TOOL]` 失败或未闭合 `<tool_call>` 块），只在本轮无成功工具且 continuation==0 时触发一次 heuristic 自动续写；`continuationPrompt` 明示截断点、附已输出部分并要求续写勿重复；截断的工具调用丢弃并要求重新完整输出。
- **守则**：finish_reason 是权威信号，但截断兜底也要覆盖网关不给信号的情况；截断工具行只能丢弃重出，不能执行。

## E-135：自动续写分段必须合并成同一条消息（B2，已解决，单测）

- **错误原文**（预判）：如果续写每段各自 append，就会变成多条 assistant 气泡，且 reasoning/token 统计只剩最后一段；用户回退/重新生成也会只回退一半。
- **解决方法**：`ChatContinuationCarry(partial, reasoning, completionTokens, reasoningTokens)` 在递归中累计；`combinedRaw = prior.partial + visibleRaw` → `parseMarkers` 后只落库一次（finalVisible=合并文本）；流式草稿用 `carry.partial + 新增量` 实时显示；总 token 合并计算；`finish_reason=length` 也最多自动续写 `MAX_AUTO_CONTINUES=2` 次，用尽后保留已有正文并给 Error（有正文 retryable=false，无正文 retryable=true）。
- **守则**：自动续写是同一轮回复的延续，不是新的一轮；合并展示、合并计费、最后一次落库。


## E-136：MAX_ROUNDS 用满后静默结束，工具结果没有最终总结（A2，已解决，代码审查/单测）

- **问题**：`handleToolCalls` 在 `round + 1 >= ChatTools.MAX_ROUNDS`（3 批）时直接 `finishRound()`，最后一批只读工具结果既不回灌也不总结。旧 `dynamicRouting_longTailToolNeedsSearchToolsFirst` 第 3 次回复的「已经拿到状态。」之后用户永远看不到真实状态。
- **原因**：Agent 循环把「工具预算用满」当成了「本轮结束」，忽略了 Agent 需要基于最后结果给用户答复。
- **解决方法**：用满工具轮次后额外发起一次只读总结调用（toolContext 附结果 +「工具轮次已达上限／不要再调用任何工具／请总结已完成、未完成、下一步」）；若模型仍输出工具调用，`handleToolCalls` 以 round>=MAX_ROUNDS 兜底忽略并给 notice「可发送『继续』接着处理」，不会无限循环。dynamicRouting 测试改为 4 次请求并断言末条回复含真实电量 80%。
- **守则**：Agent 预算用尽必须优雅收尾——给用户「结果 + 下一步」，不能静默止步。

## E-137：预算裁剪后 Agent 无法回溯历史 → 加 search_history（B2，已解决，设计缺口）

- **问题**：0.2.13 的 fitHistory 只按 5000 字硬裁；被丢弃的早期决策/偏好无检索入口，模型只能凭记忆猜；消息内截断只写了「历史消息过长已省略」，没告诉模型可以用什么工具；整条被丢弃的旧消息甚至没有提示。
- **解决方法**：新增核心只读工具 `search_history {"query":"关键词","limit":3}`（当前 scope 的 USER/ASSISTANT 原文，最多 5 条、每条 300 字摘录、只读自动执行）；写入 `ChatTools.PROMPT` 与 CORE_TOOL_NAMES/READ_ONLY；ChatViewModel 直接实现 scope 隔离检索；buildReq 在有消息被裁时插入「有 N 条更早消息未载入，可用 search_history 查原文」的系统提示，并预留 90 字提示预算，总历史仍 ≤5000；裁剪标记改为「…历史消息过长已省略；可用 search_history 查原文」；facts 省略提示也指向 search_history。
- **守则**：上下文预算的前提是「按需可检索」；精简的是注入量，不是记忆本身。

## E-138：Agent 长任务不可停止、无过程反馈（B2，已解决，体验补强）

- **问题**：`GlassSendButton(sending=true)` 只显示不可点击的 spinner；长回复 / 多轮工具循环中用户无法中止；`ThinkingBubble` 永远是「正在思考」，工具轮询期间没有状态。
- **解决方法**：`ChatViewModel.stop()`：仅 Sending 生效，`activeRun` 取消当前 send/confirm/answer 协程，清 streaming/activity 并回 Idle，notice「已停止本轮处理」；CancellationException 在四处 catch 中单独处理后 rethrow，不落到「发送失败」Error；Send 按钮 sending 时变强调底色 + Stop 图标，含义「停止生成」；新增 `agentActivity` StateFlow，经 ThinkingBubble 显示「正在准备上下文…／正在思考…／正在执行 N 个查询工具…／已取得 N 个工具结果，继续思考…／工具结果已就绪，正在整理最终总结…」；finishRound / 失败 / 待确认清空。
- **守则**：长任务必须可中断、有阶段反馈；取消协程时别被兜底 catch 当失败。

## E-139：Agent 多轮工具观察只看最新一批，前轮结果被丢弃（A2，已解决，设计缺口/单测）

- **问题**：`handleToolCalls` 每轮 `converse(toolContext = ChatTools.resultsText(results))` 只带本次结果；下一轮模型输出工具后再回灌时，上一轮结果就消失。若第 1 轮查了历史偏好、第 2 轮查了日历、第 3 轮整理总结，收尾时可能只剩日历结果，Agent 不得不在没有依据的情况下作答。
- **原因**：toolContext 被当作单次调用的临时参数，而非同一回合的观察记录；没有跨轮 memory。
- **解决方法**：新增 `turnToolTranscript`（同一 Agent 回合内累计，`send` 新用户消息时清空；confirm/answerAsk/answerConfirm 续跑沿用）；`handleToolCalls` 每批 `appendTurnToolContext(results)`，普通下一轮与「工具轮次已达上限」收尾轮都用累计文本；`confirmToolPlan` 的写入回执、`answerConfirm` 的回执同样追加；`answerAsk` 恢复时也带上前置 transcript。`clipToolContext` 改为 `takeLast(TOOL_CONTEXT_CHAR_LIMIT - 20)` 并在前部注明「较早工具结果已省略」，保证 5000 上限下保留最新发现。
- **守则**：Agent 的每轮工具观察都是本轮任务的 working memory；不能因为推进到下一步就丢掉上一步的事实与 id。

## E-140：重复冒号停住——heuristicCut 只第一轮生效、续写未去重且耗尽静默（B2，已解决，真机复现）

- **错误原文**（真机 19:07 截图）：目标 AI 输出「先拉取完整清单，再逐条核对哪些不够细、不合理：先拉取完整清单，再逐条核对哪些不够细、不合理：」，思维链 71 tokens / 总计 109 tokens，未执行 list_todos，界面回到 Idle 无提示。
- **原因**：0.2.13 的 heuristicCut 带 continuation == 0；第一轮截断自动续写一次后，模型重复同一句又停在冒号；第二轮 heuristicCut=false、finishReason 不是 length、exhausted=false → 直接把重复文本落库并静默 finishRound。拼接 prior.partial + visibleRaw 也未去重。
- **解决方法**：heuristicCut 取消首轮限制（任何续写轮次只要「无工具调用 + 无标记 + 停在冒号/未闭合」都继续）；`exhausted = truncatedByLength || heuristicCut`，到 MAX_AUTO_CONTINUES 仍停住时落库已有文本并 ChatUiState.Error「AI 回复中途停止，已自动续写 2 次仍未结束；可发送继续接着写」；新增 mergeContinuationText（整句相同/新文本以旧文开头/最长 4 字以上重叠→去重）替换简单拼接；continuationPrompt 禁止复述、明确「若准备调工具直接输出完整 [TOOL] 行，不要写过渡句」并提示第 N 次续写。
- **守则**：兜底续写不要只做第一轮；命中截断条件要持续到预算耗尽，耗尽必须给用户可见的恢复提示，绝不能静默落一段半截重复文。

## E-141：模型把 list_todos 包在 `<tool_call>{JSON}</tool_call>` / 裸 name+args 时解析失败被剥掉（B2，已解决，单测）

- **错误原文**（推断自 19:07 截图 + 0.2.8 实测同类）：模型在「先拉取完整清单…：」后发出 `<tool_call>{"name":"list_todos","arguments":{"status":"active","limit":…}}</tool_call>`（或 OpenAI function 对象 / `[TOOL] list_todos {...}`），ChatTools.parse 只认 `<function=…>` 与 `[TOOL]` JSON → XML 整块被清掉、calls 为空；hasIncompleteToolCall 也未覆盖未闭合 XML；于是 list_todos 从未执行，且续写失败路径无提示。
- **解决方法**：ChatTools.parseXmlCalls 现在先按 JSON 解析 `<tool_call>` 内容（单对象/数组/OpenAI function.arguments JSON 字符串）；新增 parseCallObject 统一 name/function.name/tool、arguments/args/parameters/input；parseNameArgs 支持 `[TOOL] list_todos {...}`、`[TOOL] get_time` 及 `<tool_call>name {...}</tool_call>`；XML_BLOCK/RESIDUAL_TAGS 兼容 function_call 别名；hasIncompleteToolCall 检测残留未闭合 `<tool_call>`/`<function=`/`<parameter` 与多余开标签。
- **守则**：模型的工具协议容错要覆盖「JSON、XML function、XML 包 JSON、name+args 裸文本」四类；解析失败必须视为 incomplete 触发续写并要求重发，不能静默丢弃。
## E-142：模型说「我先去查清单」但没发 [TOOL]，正文完整句后静默 Idle（A3，已解决，真机复现）

- **错误原文**（19:18 真机）：思维链 158 tokens「Let me fetch the full list first.」；正文「我先把该目标下的全部待办拉出来核对细节。」（174 tokens，finish_reason=stop），随后 Idle，无工具卡、无续写。
- **原因**：0.2.15 的 heuristicCut 只认冒号/逗号结尾、未闭合引号/半截工具；这句话以「。」收尾且没有任何工具语法，finish_reason 又是 stop，于是被当作正常完结。模型只是「说了要做」没有发出 [TOOL]。
- **解决方法**：`looksLikeToolPreamble(visible, reasoning)` 只看最后一句（按 。！？：: 换行切分，避免把已续写完整的长文误判）：匹配「我先/让我/我来/先… + 拉取/查看/核对… + 待办/清单/明细/细节/资料/列表…」或英文 let me fetch the list 或 reasoning 尾部有 let me call list_todos 且无拒绝词。命中后沿用自动续写预算（MAX_AUTO_CONTINUES=2），continuationPrompt 增加 missingTool=true 话术（说明系统没收到 [TOOL]、给 `[TOOL]{"name":"list_todos","args":{"status":"all"}}` 示例）；仍不发则保留正文并抛 `ChatUiState.Error`「AI 说要去查询，但没有发出工具调用…」。同时 ChatTools.PROMPT 增加「决定调用工具必须在同一条回复输出完整 [TOOL] 行」硬规则。
- **守则**：协议型工具调用有两类失败：语法错（半截/变体）与「根本没发出」。既要解析容错，也要检测正文承诺与工具意图；检测必须看最后一句避免把完整续写误当承诺。

## E-143：goalScopeFacts 摘要提示「其余 N 条仅列索引」自相矛盾（B2，已解决，真机发现）

- **错误原文**（19:18 真机思维链）：索引已列出 #65–#86 共 22 条，末尾却写「（其余 12 条待办仅列索引；需要细节时用 list_todos…）」，模型思考「wait, it lists 22 items already… contradictory」并再次想拉全部清单。
- **原因**：`skipped = todos.size - digestIds.size` 实际是「未附对话摘要的条数」，但文案用了「其余…仅列索引」，被理解成「还有 12 条没列出来」。
- **解决方法**：改为「（说明：以上 N 条待办均已列出索引（id 在上方，勿猜）；其中 K 条未附对话摘要。只有需要这些待办的对话细节时才调用 list_todos 按关键词/状态查询，不要因此重复拉取全部清单）」，学科级同步改；更新 ChatContinuationTest 断言防回归。
- **守则**：给模型的摘要提示必须准确区分「全部索引」与「未附对话摘要」，否则会诱发多余工具调用。

## E-144：工具活动测试直调长尾工具 get_health_data，未先 search_tools 加载导致 5s 超时（B3，已解决，单测拦截）

- **错误原文**：新测试 `toolActivityShowsConcreteToolNameWhileExecuting` 等待 `vm.agentActivity == "正在调用 get_health_data 工具…"` 超时：`TimeoutCancellationException: Timed out waiting for 5000 ms`。
- **原因**：`get_health_data` 属于 LONG_TAIL_TOOL_NAMES（0.2.12 动态路由），未先调用 `search_tools` 时被 `handleToolCalls` 归入 blockedForLoading（`allowed` 为空），readOnly 是空的，不会设置具体工具名的 activity，也不会调用 HealthFactsProvider。
- **解决方法**：QueueAiClient 先 `[TOOL] search_tools {"query":"健康"}`（加载定义），下一轮 `[TOOL] get_health_data {}`；用 CompletableDeferred 堵住 provider.read() 后断言 agentActivity 是「正在调用 get_health_data 工具…」，放行后断言两条工具 trace 均已持久化。
- **守则**：写依赖长尾工具的测试必须先验证 search_tools 加载路径；UI 的「正在调用 xxx 工具」也要以真正进入 allowed/readOnly 为前提。

## E-145：toolTrace 回写不改变 size/content，旧滚动 key 看不到高度变化（B2，已解决，设计预判）

- **错误原文**（设计阶段预判）：原有 `LaunchedEffect(messages.size, lastMsg?.id, lastMsg?.content, sending)` 及 `LaunchedEffect(bottomOverlayPx)` 都无法感知 `toolTrace` 字段更新；工具轨迹/活动行在同一个气泡内增高时 list 不会重新贴底。
- **原因**：toolTrace 是独立列，Room 发新消息列表但 size 与 content 字符串不变；同时分组后目标索引不能再按 messages.size 计算。
- **解决方法**：把 `messages.lastOrNull()?.toolTrace?.length` 纳入 key；用 `buildChatTimeline(messages)` 派生 `lastTimelineIndex = timeline.size - 1 + (liveSeparate?1:0)`；所有 scrollToEnd 使用该索引。
- **守则**：以 Room 字段驱动「同列表项内长高」时，滚动 effect 的 key 必须覆盖会增高的字段；UI 分组上线后所有 LazyColumn 索引都要按展示条目而不是底层消息数。

## E-146：多行 JSON / 紧邻 [TOOL] 的协议原文泄漏进气泡（真机 19:56，已解决）

- **错误原文**（真机截图 2026-12-27 19:56）：一条 assistant 气泡（思维链 51 tokens、共 307 tokens）正文为「好，开始批量写入日期，第一批 8 条：」，随后是 8 段 `[TOOL]{"name":"update_todo","args":\n{"id":71,…}}[TOOL]`；`"args":` 后换行、`}}[TOOL]` 紧邻无换行、后续 `{"name":…}` 行不以 `[TOOL]` 开头。8 个工具全部没执行，也没有「待执行操作」确认卡。
- **原因**：`ChatTools.parse` 仍按行解析：只看 `line.trim().startsWith("[TOOL]")` 的行，且一行只取一个 JSON。本回复的 JSON 跨行，第二个 `[TOOL]` 贴在 `}}` 后、后续 JSON 行又不以 `[TOOL]` 开头，导致除首个 `[TOOL]` 行前缀外全部落进 `kept` 正文；首段 JSON 也因跨行 `parseLooseCall` 失败被丢弃。`hasIncompleteToolCall` 用的是同一套逐行判断，同样检测不到，所以既没续写也没执行。
- **解决方法**：新增 `scanBracketTools`：只在「行首（允许前导空白）或紧跟 `}`/`]`」的边界识别 `[TOOL]`，对后续 `{` 做字符串/转义感知的括号配对，跨行提取完整 JSON；支持 `}}[TOOL]{…}` 紧邻、同行多个、```json 围栏、`[TOOL] name {…}` 与裸名。无论解析成败都从 visible 正文整段剔除协议块（不再漏 `[TOOL]` 行）；解析失败的 `[TOOL]` 计 incomplete，沿用原续写/提示链路；「你可以使用 [TOOL] 标记」这类非边界正文提及不误判。回归：`ChatToolsTest` +3（截图同款 8 连 id/date、围栏与跨行单块、正文提及+截断 incomplete）；`ChatMultiToolTest` +1 端到端（真实 ViewModel send → 8 条待确认计划 → confirm → 日期落库 + 8 条 update_todo ok trace，全过程无 `[TOOL]`/`"name":"update_todo"` 泄漏）。全量 **581/581**（74 类）通过；`assembleDebug` 安装 7PPZEMJNOREEOBVO。
- **守则**：模型工具协议 JSON 不保证单行，`[TOOL]` 也可能紧贴上一个 `}` 或与 JSON 同行；解析必须按「边界识别 + 括号配对 + 字符串转义」扫描，不要按行切；所有协议原文无论解析成败都必须从可见正文移除，失败必须能被 incomplete 检测到。
## E-147：工具调用结果仍是独立长文，工具行只有不可展开的「已调用 ×8」——向 DSH 工具行重构（真机 20:24，已解决）

- **错误原文**（真机截图 2026-12-27 20:24）：一条 assistant 气泡在「第一批 8 条写入成功。继续第二批（模拟阶段 + 考前收尾 9 条）：」后只有一行不可展开的 `>_ 已调用 update_todo 工具 ×8`，分隔线下紧接「已执行 8/8 项：」+ 8 行 `- 成功：#79「…」已更新：日期 2027-01-03` 的长回执正文，几乎把整屏占满、把之后的收尾回复顶到屏幕外；上一回合也残留同类回执。用户要求把工具调用结果折叠进工具调用，并把优化与设计向 DSH 靠拢。
- **原因**：① `confirmToolPlan` 把 `results.joinToString` 的大段回执 append 成独立 assistant 消息；② `ChatToolTraceEntry` 只有 `name/ok`，`ToolTraceBlock` 只能把同名同状态调用合并成一行不可点的 `已调用 xxx 工具 ×N`，看不到参数，也打不开输入/输出——调用与结果在数据、视觉上都割裂。DSH 的对照设计：每个工具调用一条 disclosure 行（leading icon + 标题 + 一行参数摘要 + chevron），展开是带 IN/OUT gutter 标签、细边 codeFill、单段可滚动的卡片，失败用 error 色。
- **解决方法**：① `ChatToolTraceEntry` 增 `summary/input/output`（默认空，兼容旧 JSON）；`ChatToolTraces.fromResults` + `ChatTools.traceSummary/traceInput` 在 read-only 执行、计划确认后把参数摘要、缩进输入、真实输出写进触发它的 assistant 的 `toolTrace`（同一 DB v11 字段，无迁移）。`update_todo` 摘要收紧为 `#71 · 日期 2026-12-28`，避免折叠态截掉关键日期。② `ChatScreen` 的 `ToolTraceBlock` 重写为 DSH 式行：`>_` 工具名 · 摘要 ▾（常规字重 / 低存在感分隔点），点按展开收起，长按仍触发原消息操作；展开是「输入/输出」gutter 标签 + codeFill 细边卡，单段 `heightIn(max = 132.dp)` + 内部 `verticalScroll`，失败用 error 色；无明细的旧轨迹退回同名同状态分组摘要（仍按 DSH 行排版，但无 chevron）。③ `ChatTimeline.foldLegacyToolReceipts`（纯函数）识别旧版零 token 的「已执行 N/N 项」本地回执，找到前面最近一条同数量轨迹的 assistant，把每条 message 写进对应 `trace.output` 并从展示时间线移除回执；找不到可匹配轨迹时转成一条可展开的合成「工具执行」行。只处理 completionTokens=0、无 reasoning、结构完整且成功数自洽的回执，模型自己写的总结不误折。④ **上下文不丢**：`confirmToolPlan` 仍把回执写进 DB（零 token、仅上下文、不在时间线显示），供后续 `buildReq` 让模型回忆真实结果；用户只看折叠工具行。⑤ 测试与验证：`ChatTimelineTest` +4、`ChatToolsTest` +1、`ChatMultiToolTest` 加强 0.2.18 用例（确认后 8 条 trace 的 summary/input/output；`buildChatTimeline` 不再显示回执正文）；全量 **586/586**（74 类）通过。7PPZEMJNOREEOBVO 用种子数据（8 条 update_todo + 零 token 回执）实机截图折叠态、展开 IN/OUT、再点收起；另 seed `list_todos` 长输出验证 132dp 内部滚动：`build/ui_0219_collapsed.png`、`ui_0219_expanded.png`、`ui_0219_list_scrolled_inside.png`。该机无 AI 配置，真实模型链路由 QueueAiClient 集成测试覆盖。
- **守则**：工具调用结果属于工具调用块，不应成为用户可见的独立正文；折叠只是展示层——模型上下文仍要拿得到真实结果（回执留库），不能为了视觉藏掉能力。折叠行必须带关键参数（改何物、改成什么），展开才看输入输出；展开卡参考 DSH 的 caption 标签 + 细边 codeFill 卡 + 单段内部滚动 + 失败色。旧数据折叠必须同时校验结构、token=0、reasoning 空和计数自洽，别把模型自己写的总结吞掉；无明细旧轨迹要优雅回退。

## E-148：0.3.0 讲题 UI 未落盘 / 上标解析漏判 / OCR 测试桩 JSON 未加引号 / 板书标签压线（真机+单测，已解决）

- **现象**：3 个并行后台子 agent（lecture-core / ocr-settings / lecture-ui）在交付前均以 `TRANSPORT` 失败、没有收尾消息；lecture-ui 承诺的 `LectureScreen.kt` 未落盘，导致 `MainActivity.kt` 的 import 让 `compileDebugKotlin` 一度全线阻塞，OCR 与核心实现也无法被验证。`MathExpression` 首版 `isSuperscript` 只覆盖了部分上标数字（漏 `¹`/`²`/`³`），上标数字会断开；两个新测试的期望值也算错（`x(x+1)/x` 在 x=2 应为 3，`x²-4x+3` 在 x=1 应为 0）。`OcrClientTest` 三处 mock 响应把 JSON 内容裸当字符串、未加引号；讲题示例未开始时旁白只显示 1 个字；函数图 marker 标签压在线条上可读性差；设备离线时知识检索卡必须如实说明没有联网结果。
- **原因**：三个子任务各自并行且都中断，关键 UI 接口没先落最小骨架就给其它人编译，导致错误一直蔓延到收尾；数学表达式、测试桩 JSON、Compose 播放起始态与 Canvas 标签都是「没真正跑起来就容易漏」的边界。
- **解决方法**：Lead 逐文件接管并手工补全 `ui/screens/lecture/*`（LectureViewModel、LectureScreen、LectureVisuals、LectureSpeech），完成 LectureScreen/Chat 接线后重跑全量；`MathExpression.isSuperscript` 补上 `¹²³` 并修正 2 处测试期望；3 处 OCR 测试桩改为合法 JSON 字符串；marker 标签加暗色 pill；未开始旁白从 1 字改为完整 `narration` 预览；结果页 sources 为空时显示 `retrievalNote` 的「离线/未获取到」说明；错误页（真机首次实跑时因主 AI 网关 DNS 失败触发）提供重试、修改题目、看示例，输入页「配置 OCR」与错误页设置入口均接设置。回归：新增/扩充 MathExpressionTest 7、LecturePipelineTest 17、LectureDemoTest 6、OcrClientTest 10、OcrSettingsRepositoryTest 4、LecturePlaybackTest 3、TodoFocusPolicyTest 3；全量 **643/643**（81 类）通过；APK 已装 65cb7c2，真机验证待办卡片→专注→退出不记今日、`/AI`→技能→讲题输入→离线示例→TTS/动画播放；再发送 `/AI 讲题 1+1` 实跑 live 流水线，产出 6 步微课并播放至「讲解完成 · 参考答案」。live 中暴露的 4 个渲染/文案问题见 E-149。
- **守则**：并行 UI 任务要先落可编译的最小接口/占位文件，或让每一波完成后立刻 `compileDebugKotlin`，不能把首次编译拖到所有子任务结束；子 agent 失败后先编译核验实际缺口再补写。解析 Unicode 上标必须覆盖 ⁰¹²³⁴⁵⁶⁷⁸⁹；测试桩的 content 本身必须是合法 JSON 文本（字符串要加引号）。讲题结果页必须诚实展示检索状态，无配置/无结果走错误说明与可操作出口，不假装成功。


## E-149：0.3.0 live 教案暴露四处渲染/文案问题（真机实跑，已解决）

- **现象**（2026-12-27 22:39–22:44，65cb7c2）：用 `/AI 讲题 1+1` 跑通真实主 AI 流程，6 步微课中：① 第 3 步板书 `\underbrace{1}_{第一段}+\underbrace{1}_{第二段}=\underbrace{2}_{总长}` 把命令名渲染成英文 `underbrace 第一段…`；② 同一步 geometry 画布最右端点标签「第二段末」被裁成「第」；③ 知识检索 Bing 摘要显示 `&ensp;`、`&#0183;` 等 HTML 实体（如「2026年12月1日&ensp;&#0183;&ensp;…」）；④ 首次备课因主 AI 网关 DNS 失败的错误页显示「去配置 OCR 模型」，会误导排查主 AI 配置。
- **原因**：InkMarkdown 数学子集只覆盖 frac/sqrt/…，未知命令回退为命令名；geometry 标签一律 `o.x + 6.dp` 左对齐；WebSearchClient.stripTags 只替换了 `&amp;`/`&quot;` 等 5 个实体；LectureErrorPage 的设置按钮无条件写 OCR，失败阶段却是 PREPARE。
- **解决方法**：① `appendMath` 增 `underbrace/overbrace`：取花括号内内容递归渲染，后续 `_{…}`/`^{…}` 仍按上下标显示标签，不再漏命令名（`InkMarkdownTest` 新增回归）；② geometry 靠右（`o.x > w - 82.dp`）时标签改 `o.x - 6.dp` + `Paint.Align.RIGHT`，顶部基线下压（`top + 11.dp`）；③ 把 `stripTags` 接到新的 `decodeSearchEntities`，支持命名 + 十进制 + 十六进制实体（`&ensp;`→空格、`&#0183;`→`·`）；`SearchRankingTest` 新增回归；④ 错误页按钮改为「前往 AI / OCR 设置」（该设置页同时含 AI 与 OCR），不再断言是 OCR。全量 **643/643**（81 类）通过并重新 `assembleDebug`、安装 65cb7c2。
- **守则**：AI 输出的 Markdown/LaTeX 子集不能假设「模型只会用我们列举过的命令」，装饰命令要有降级/语义化支持并加回归；Canvas 文字一律考虑边界并 clamp 对齐；网络来源文本展示前统一解码 HTML 实体；错误页的 CTA 文案必须随失败阶段区分，不能把网关/AI 失败都指到 OCR 设置。

## E-150：Edge 朗读免 Key 通道握手 403，云 TTS 全程降级为系统 TTS（已解决）

- **现象**（2026-12-27 23:44，65cb7c2）：讲题播放器语音标签一直显示「系统 TTS · 逐句同步」，logcat 为 `EdgeTts: synthesize failed: ... code=403`；同机同网络下 PC 端 `python -m edge_tts` 能正常合成。
- **原因**：微软已把 `Sec-MS-GEC` 升级为 v2 令牌（`<16 位 CS64>-<64 位摘要>`），且 `Sec-MS-GEC-Version` 与 User-Agent 主版本必须匹配（当前为 `2-143.0.3650.75` / `Edg/143`）；旧实现只做纯 SHA-256、版本写 `1-130.x`，还缺 `Cookie: muid=<32 位大写十六进制>`。另外该摘要并非标准 SHA-256（第 14 轮常量与预置状态被改过），不能直接用 `MessageDigest` 顶替。
- **解决方法**：按 edge-tts 7.3.1 的 `drm.py` 逐行移植 CS64 + 定制 SHA-256（全部 Long 承载 + `0xFFFFFFFF` 掩码保证 32 位语义，`_rol16` 用 `ushr`），版本号/UA 对齐 143，补 muid Cookie；用 Python 侧 4 个固定时间戳的期望值做逐字回归（`EdgeTtsSignTest` 5 例）。真机复测标签变为「云 TTS · 逐字同步」，字幕逐字点亮。
- **守则**：借用第三方免 Key 通道必须对齐「当前版本」的鉴权参数并用官方实现输出做向量回归；网关报错先比对官方库能否成功，再定位自身实现。

## E-151：WebView 里 WebGL 与动态 canvas 都不被合成，3D 区域全空白（已解决，改原生实现）

- **现象**（2026-12-28 00:12–00:20，65cb7c2）：3D 示例画面全白；页面日志证明在画（`scene pts=6 lines=9`、`calls=13 tris=2124`、60 帧、`canvas=676x496 css=338x248`、首点落点 118.9,159.3），但屏幕上没有任何像素；同一页面里另建的 40×40 2D canvas 红方块却能正常显示。
- **原因**：该机型 WebView(150) 无法把 WebGL 图层合成进应用窗口；退一步改成 Canvas2D + rAF 连续重绘后同样只合成静态内容（`#hint` 文本可见、canvas 始终空白），说明动态重绘的合成链路在该设备上是坏的，与 CSS 尺寸、硬件加速开关无关。
- **解决方法**：放弃 WebView/Three.js，改为原生 Compose Canvas 三维投影（`LectureSolidCanvas`：透视投影 + 画家算法面排序 + 原生拖动旋转/双指缩放 + 截面高亮），删除 `assets/lecture3d` 与 `Lecture3DView`。顺带获得原生手势、零 WebView 启动开销、体积 -600KB。
- **守则**：任何 WebView 画布/WebGL 方案先做最小合成验证（画一块红方块）再投工程量；渲染核心要可替换，别把业务数据绑死在某个渲染实现上。

## E-152：本轮编译错误与「拿旧 APK 排查」的误判（已解决）

- **现象/原因**：① `evaluateJavascript(holder.pending, null)` 传入可空 `String?` → 编译失败；② `Dp.toFloat()` 不存在（应为 `.dp.toPx()`）；③ `LectureSceneJson` 忘记 `import kotlinx.serialization.json.contentOrNull`；④ `GraphFactsTest` 期望值写错（`2*x^2+(-3)*x+abs(x)` 在 x=1 得 0 不是 5）。更麻烦的是：一次 `installDebug` 因编译失败没有更新 APK，而筛选日志时只看了 `Installed`，于是把「旧包里的 3D 空白」当成新代码的问题，多花了两轮真机排查。
- **解决方法**：逐项修正后立即 `:app:compileDebugKotlin`；脚本里同时打印 `BUILD SUCCESSFUL` 与 `e:` 行，避免只看 `Installed`。
- **守则**：改完立刻编译，不要连续多轮改动后再编译；真机排查前先确认 APK 里确实是新代码（比对资产内容或加一行版本日志）。

## E-153：移植 CS64 摘要时 `sha256Digest` 死循环，测试 JVM 空转 13 分钟（已解决）

- **现象**：子代理首次移植后跑单测，JVM 卡死 13 分钟无输出。
- **原因**：分块循环漏写 `offset += 64`，`while (offset < length)` 永不结束；同时该实现不是标准 SHA-256（预置 state + 改过轮常量），不能用 `MessageDigest` 顶替。
- **解决方法**：补上偏移推进并重跑；坚持用 Python `generate_sec_ms_gec_v2(ts)` 的输出做逐字断言，禁止改期望值迁就实现（4 个时间戳含 19 位 ticks 的补零分支）。
- **守则**：移植第三方算法必须配「已知输入→已知输出」向量测试，且测试要能快速判死（单次运行有上限），出现工具与自己认知冲突时先核对源码再动手。

## E-154：新增免 Key 搜索源时，三个候选在实测中全部不可用（已解决）

- **现象**（2026-12-28，PC 同网络实测）：① 百度 `www.baidu.com/s?wd=` 只返回 3244 字节的反爬占位页，标题/摘要正则命中 0；② 搜狗 `www.sogou.com/web?query=` 返回 4580 字节、`<h3>` 命中 0；③ `searx.be` 与 `baresearch.org` 的 `format=json` 均超时；④ Stack Exchange API 默认 filter 返回的 item 里**没有 body/excerpt**，只剩标题可用。
- **原因**：百度/搜狗对无 Cookie、无 JS 的直连请求返回验证页；SearXNG 公共实例普遍禁用 JSON 输出或已下线；SE API 的 `default` filter 只含元数据。
- **解决方法**：把不可用的候选换成实测可用的：加 `bing_intl`（`ensearch=1`，7 条命中）与 360（4 条命中）；Stack Exchange 请求追加 `&filter=withbody` 后拿到 `body`；解析统一抽到 `FreeSearchParsers` 并补 5 条单测。百度/搜狗/searx 不纳入，避免每次检索白跑请求。
- **守则**：新增免 Key 源必须先用真实网络做「可达性 + 命中数」实测再写解析，不要凭经验假设某站能直连；第三方 API 的 filter/字段集要按实际返回校验。


## E-155：微信账单导入后类目全部落「其他」（已解决）

- **现象**（2026-12-28，0.4.2）：`BillCsvImporterTest.parsesWechatCsvWithIncomeAndRefund` 失败，断言 `expected:<餐饮> but was:<其他>`——微信账单的「瑞幸咖啡 / 生椰拿铁」被归到「其他」。
- **原因**：类目映射只取「交易类型 / 交易分类」一列。支付宝的「交易分类」是「餐饮美食 / 交通出行」这类细分类目，但微信的「交易类型」只有「商户消费 / 转账」这类泛化值，单看这一列永远识别不出类目。
- **解决方法**：类目推断改为「交易类型 + 交易对方 + 商品」合并文本后交给 `mapCategory`（微信靠商户名和商品名推断，支付宝原有细分类目仍然优先命中）。全部 `domain.budget` 单测通过。
- **守则**：解析第三方账单不要假设「类目列语义一致」；两家导出的同名列含义可能完全不同，识别类目要允许多列证据合并。

## E-156：付款通知里的「收款方」被当成收入（已解决）

- **现象**（2026-12-28，0.4.2）：`PaymentCaptureParserTest.parsesAlipayPaymentSuccess` 失败 `java.lang.AssertionError`（`isExpense` 为 false）——「支付成功 ¥12.00 收款方：瑞幸咖啡」被判成收入。
- **原因**：收入判定写成 `!(text.contains("收款") || text.contains("到账"))`，而支付宝付款成功通知里固定带「收款方：xxx」字样，必然命中。
- **解决方法**：收入判定改为白名单 `收款到账 / 收款成功 / 到账 / 收到`（`INCOME_WORDS.none { ... }`），不再裸匹配「收款」；同时保留「退款 / 失败 / 待支付」的拒绝词优先级。
- **守则**：自动记账属于「没人复核就会写脏数据」的路径，收支方向、金额这类关键字段必须用白名单正向识别，禁止用宽泛否定式；并且一定要有「付款通知含收款方字样」这种真实反例的回归测试。

## E-157：预算页新增按钮后「最近流水」整块消失（已解决）

- **现象**（2026-12-28，0.4.2，真机 1200×2608）：加入「说一句记账 / 导入账单 / 自动记账」一行后，预算页滚动到中部就到底，`最近流水` 标题、列表、`AI 月度分析` 全部不可见（内容溢出且无法滚动）。
- **原因**：预算页外层是不可滚动的 `Column`，流水区是 `LazyColumn(Modifier.weight(1f))`；新增一行约 48dp 后，上方「记一笔」表单已经吃掉整屏高度，`weight(1f)` 分到 0 高度，流水区被压成 0 并溢出裁剪。
- **解决方法**：整页改为 `Modifier.verticalScroll(rememberScrollState())`；流水区由 `LazyColumn` 换成普通 `Column` + `monthEntries.forEach { }`（`LazyColumn` 不能嵌在 `verticalScroll` 里，否则测量高度无限直接崩），并移除不再使用的 `LazyColumn/items` 导入。真机复验：滚动到底可见「滴滴出行 -¥18.80 / 32 元消费 -¥32.00 / 得到App -¥199.00 / 肯德基 -¥38.50」。
- **守则**：给已有竖排页面追加一整行控件前，先确认这页是否有「weight 撑满的列表」；有就先把整页改成可滚动 + 普通 Column 渲染列表，否则新增控件会静默把列表挤成 0 高（不报错、不崩溃，只是消失）。

## E-158：严格模式的屏幕固定会「悄悄失效」，按 Home 直接回桌面（已解决）

- **现象**（2026-12-28，0.4.3）：真机开启严格模式后，按 Home 直接回到 MIUI 桌面且应用没有被拉回；`dumpsys activity activities` 显示 `mLockTaskModeState=NONE`，无障碍守护也毫无日志。
- **排查弯路**：一开始怀疑是新写的 `StrictGuardAccessibilityService` 没收到事件或 `startActivity` 被后台启动限制拦住，先后加了「事件日志」「锁定状态日志」；日志显示 `locked=false`，才发现**前一步测试时自己已经把严格模式开关关掉了**（`strictModeEnabled=false`），所以拦截与拉回全部按设计不生效——先怀疑代码、后核对状态，白绕一圈。
- **真实原因**：`startLockTask()` 只在 `LaunchedEffect(strictEnabled)` 里调用一次。锁屏自动锁定 → 解锁、或 Activity 被系统重建后，固定状态丢失，而开关没变化不会再触发该 effect，于是「固定」名存实亡；此时只有无障碍拉回还在兜底。
- **解决方法**：① `LaunchedEffect` 的 key 改为 `strictLocked`（开关 && 存在未完成待办），并在生命周期 `ON_RESUME` 时用 `ActivityManager.lockTaskModeState == LOCK_TASK_MODE_NONE` 判断后补一次 `startLockTask()`；② 无障碍守护日志改为只在真正拉回时打一条，便于现场判断是「没锁定」还是「没触发」。
- **守则**：① 依赖系统状态的强制手段（屏幕固定、勿扰、无障碍）都不是「设一次就永久」，Activity 重建、锁屏、被杀进程都会丢，必须在「回到前台」这一时机复核并重设；② 排查「拦截没生效」时，第一步先确认业务开关与数据状态（日志里同时打出 `locked` 的输入来源），再怀疑新代码，避免拿错误前提做实验。

## E-159：XLSX 转 Markdown 只剩第一列（已解决）

- **现象**（2026-12-28，0.4.4，单测）：`DocumentMarkdownConverterTest.xlsxTurnsSharedStringsIntoMarkdownTable` 输出 `| 姓名 |` / `| 小明 |`，第二列「分数」整列消失。
- **原因**：列宽用 `rows.maxOf { it.keys.maxOrNull() ?: 0 }`，把「最大列下标」当成了「列数」；0 基下标 0..1 只得到宽度 1。
- **解决方法**：列宽改为 `maxKey + 1`，并加断言覆盖两列数据；`DocumentMarkdownConverterTest` 6 条全过。
- **守则**：表格转换类代码最容易犯「索引/计数」差一错误；每一层（行列）都要有≥2列/≥2行的样例断言，不能只测一个单元格。

## E-160：严格模式会把系统文件选择器踢掉，上传无法完成（已解决）

- **现象**（2026-12-28，0.4.4，实现复核）：严格模式下点击「上传资料」会调用系统选择器，MainActivity 的 ON_STOP 会把自己重新拉回前台把选择器盖掉；即使不拉回，StrictGuardAccessibilityService 也会把 `documentsui` 等系统包当作别的前台应用拉回。
- **原因**：原有最高等级严格模式只允许习刻/系统 UI/输入法，没给「应用内发起的文件选择/拍照」留临时窗口，拉回逻辑不区分「用户逃逸」与「用户主动上传」。
- **解决方法**：新增 `StrictExternalFlow` 10 分钟窗口；Chat/Budget/Backup/Lecture 的选择器 launch 前 begin、回调 end；`StrictGuard.shouldPullBack` 仅在窗口内放行文件选择器/相册/相机包；MainActivity ON_STOP 拉回也跳过窗口；`StrictGuardTest` +2。
- **守则**：强制锁定类功能必须为「由应用自己发起的系统交互」设计临时豁免，否则最严格模式会连上传/拍照/导入备份一起封死；豁免只认窗口 + 包名白名单，绝不能全局放开。

## E-161：上传 120 万字资料后打开待办对话直接闪退（CursorWindow 超限，已解决）

- **现象**（2026-12-28，0.4.5，真机复现）：待办对话里上传 40000 段 DOCX（转 Markdown 1200103 字）成功入库，但再次打开任意待办对话即闪退回桌面；`logcat -b crash` 为 `android.database.sqlite.SQLiteBlobTooBigException: Row too big to fit into CursorWindow requiredPos=0, totalRows=6`，栈顶 `WorkspaceDao_Impl.observeAll$lambda$0(WorkspaceDao_Impl.kt:117)`。
- **原因**：`WorkspaceDao` 的列表查询全是 `SELECT * FROM workspace_docs`，单行 content 达 120 万字时超过 Android `CursorWindow`（按行整块读进窗口）；聊天页组合时必然 `workspaceRepository.observeAll()` 一次，于是「上传成功 → 下次进对话就崩」，崩溃与这份文档是否被打开无关。
- **解决方法**：① 列表查询改 `substr(content,1,4000) AS content` 只回预览（`WORKSPACE_DOC_PREVIEW_CHARS`）；② 新增 `contentSlice(id,start,length)` / `contentLength(id)` / `contentLengths()` 按需取正文与真实长度，`ChatToolExecutor.readDocument` 改为「真实总长 + 单窗口切片」（`maxChars` 钳 1000–12000，尾注「还剩 N 字 / 已读到文档末尾」）；③ `ContextAssembler` 的资料索引与 @ 引用事实改用真实字数，不再把 4000 字预览当全文；④ 两个文档详情弹窗打开时切片补读前 50000 字并提示剩余；⑤ `WorkspaceContentSliceTest` 5 条固化契约。真机复验：含 1200103 字文档打开对话不崩、`logcat -b crash` 为空；AI 实调 `read_document docId 8 offset 1000000` 返回 `[1000000,1001000)` 与「还剩 199103 字」（=1200103−1001000）。
- **守则**：Room 的 `SELECT *` 不是免费的——正文、JSON、base64 这类「可能极大」的列永远不能整行进列表查询；列表只放预览列，详情/工具按需 `substr` 切片，长度单独 `length()` 取。凡是「用户可上传任意大小文件」的功能，都必须拿一份超过 CursorWindow 的样例做回归，否则只会在真机大文件上炸。
- **附带**（需求 8）：解析进度卡片 `SpaceImportProgressCard` 只渲染在 todospace 抽屉里，而抽屉默认关闭，上传时用户看不到任何进度；改为上传一开始就 `spaceOpen = true` 自动拉开抽屉，真机连拍 16 次 dump 抓到「解析中」→「已转为 Markdown · 1200104 字」。

## E-162：微信/支付宝导出的 XLSX 账单无法导入（已解决）

- **现象**（2026-12-28，0.4.6）：用户在手机上有真实的微信支付账单 xlsx（16.65KB）无法导入，旧 `BillCsvImporter` 只把 bytes 当文本 decode，ZIP 头看起来像乱码，直接解析失败。
- **原因**：账单导入入口只认 CSV，没有 XLSX 的 ZIP/XML 读取；且真实导出的表头前有多行说明、金额/日期可能是共享字符串或 Excel 序列日期。
- **解决方法**：新增 `XlsxTableReader`（zip inflate + DOM，处理 sharedStrings/rich text、`t="inlineStr"` 要 lowercase、workbook rels、多 sheet）；`BillCsvImporter.parseBytes` 按 PK 魔数分流到 `parseXlsx`，OLE 旧 .xls 给明确提示；`parseRows` 按表头名字取列、按来源识别微信/支付宝、Excel 序列日期→LocalDateTime(1899-12-30)，未知/退款等跳过；`BudgetScreen` 文件选择加 xlsx MIME。真机实测真实微信导出识别 115 笔；生成微信样式 xlsx 识别 2 笔跳过 1 笔。
- **守则**：用户说「文件导不进去」先看真实文件魔数/格式，不要只看扩展名；CSV 不是表格的唯一形态，xlsx 的前置说明行和 Excel 日期序列是常见坑；拿到真实用户文件后不要真的导入改动账本——到预览确认前停手即可验证。

## E-163：AppDatabase 升到 v12 后 5 个旧迁移测试失败（已解决）

- **现象**：`MigrationV2Test`/`MigrationV3Test`/`MigrationV4Test`/`MigrationV5Test` 5 条测试报 `A migration from 1 to 12 was required but not found`。
- **原因**：新增 `MIGRATION_11_12` 但测试的 Room.builder `addMigrations(... MIGRATION_10_11)` 列表没加新的 11→12。
- **解决方法**：把 `MIGRATION_11_12` 追加进 5 处迁移测试列表；随后全量测试通过。设备验证：对 v0.4.5 数据库升级 v12 后 21 待办/3 文档保留、新增 `deadlineAt` `startReminder` 列。
- **守则**：每次改 AppDatabase version/Migration 后先 grep 所有测试的 `addMigrations` 列表，不要只加生产代码。

## E-164：播客生成模型把 speaker 写成「主持人A/B」导致声线解析为空（已解决）

- **现象**：`PodcastSpeakerRole.parse` 只认 女/男/female/male/A/B 等，模型按提示之外写成「主持人A/B」时解析返回 null，双人播客会全部落到女声。
- **解决方法**：`PodcastSpeakerRole.parse` 补 `主持人A/B`、小习/小刻、voice、role 等别名；`parseDialogue` 读 `speaker/role/voice/who` 四个键；解析失败时回落女声而不是崩溃。新增 `PodcastDialogueTest` 3 条（双人 lines、旧版单人口播兼容、别名）。
- **守则**：LLM JSON 的枚举字段永远要宽容解析并对缺失提供默认值，别让一个别名让整期播客变独白。

## E-165：APK 里的版本号一直是 0.1.0 / versionCode 1（已解决）

- **原因**：`app/build.gradle.kts` 的 defaultConfig 从工程骨架起就是 `versionCode = 1` / `versionName = "0.1.0"`，后面所有版本只在 doc/version.md 里记 0.4.x，从没改过 Gradle → 系统应用信息一直显示 0.1.0。
- **解决方法**：defaultConfig 改为 `versionName = "0.4.11"` / `versionCode = 411`；ADB `dumpsys package com.tomato.clock` 验证 versionName=0.4.11 / versionCode=411；设置页副标题用 PackageManager 读运行时 versionName 显示 `v0.4.11`。
- **守则**：发版行不能只写进 changelog——每次发版必须同步改 versionName 与单调递增的 versionCode，装机后用 adb shell dumpsys package 复核。

## E-166：看板「本周」与「本月」几乎没区别（已解决）

- **原因**：① 「本周」用的是滚动近 7 日（todayStart-6d），且顶部三项固定为「今日专注 / 本周番茄 / 本月支出」，不随 本周/本月 切换；② 睡眠折线固定近 7 日、x 轴 coerceIn(0,6) 固定 7 天，切到本月时用月分桶首日当起点，点数全被夹到最右；③ 当数据都集中在本周时三者数字完全一样。
- **解决方法**：本周改为自然周（周一 00:00 → 今天）；顶部三项与睡眠节标题全部跟随 isMonth；新增 DashboardData.rangeStartMillis/rangeEndMillis/rangeExpenseCents，睡眠折线用实际范围映射 x 轴；新增 sleepLineRange/focusBarsRange/expenseInRange 纯函数。真机验证：本周支出 ¥37.90，本月支出 ¥920.73。
- **守则**：带「本周/本月」切换的看板，所有数据区（含顶部汇总、折线 x 轴）都必须从同一个 rangeStart/rangeEnd 派生。

## E-167：睡眠卡只显示最近一次睡眠而不是当日合计（已解决）

- **原因**：`HealthHomeScreen.sleepValue` 取 `snapshot.sleepMinutes()` 或 `logs.firstOrNull()`，都只是最近一次；`HealthSnapshot` 也只存 sleepAt/wakeAt 单段。
- **解决方法**：新增 `HealthSleepSummary.summarize(logs, dayStart, now)` 汇总结束于今天的全部睡眠段（含昨夜跨零点）并给段数；健康页睡眠卡用「今日睡眠合计 + 入睡→起床 + N 段」；详情页直接读 Health Connect SleepSessionRecord.stages 画睡眠周期（深睡/浅睡/REM/清醒）。Health Connect 支持分期但数据源（如 Gadgetbridge）未必写入，无 stages 时详情页如实说明。
- **守则**：显示「今日 X」必须对今天内所有记录求和/汇总，不要拿 latest 一条冒充当日。

## E-168：AI 讲题上传题目图片后「无法识别图片」（已解决）

- **现象**：AI 讲题选图后提示「当前配置的模型不支持图片输入，也未配置 OCR 模型」或图片读不出内容；但设置里已有声明支持 image 的模型 / 已配置 OCR。
- **原因**：① `LecturePipeline` 只用「从对话继承的手选模型」做 `supportsInput(IMAGE, inherited)`，聊天里选的是纯文本模型时就判死，不会借用配置里其它多模态模型；② 旧版单 Base URL 配置（`aiProviders` 为空）的模型没有 `modelCapabilities`，`ProviderPool.effective` 构造的默认 provider 能力永远 UNKNOWN，即使随包 models.dev 目录有记录也被当纯文本；③ 讲题拍照用 `TakePicturePreview` 只给缩略图，且 Manifest 声明了 CAMERA 却从未申请运行时权限（部分系统直接抛 SecurityException）。
- **解决方法**：读图顺序改为「继承模型（支持图片时）→ 任意已配置多模态模型（`modelSelection=null` 让 AiClient 按能力自动挑）→ OCR 模型」，逐级记录失败原因；`AiClientImpl` 新增 `capabilityCatalog`，请求前按 models.dev 目录在内存补齐缺失/unknown 能力（缓存、不回写设置，避免破坏 legacy 密钥读取）；讲题拍照改 `TakePicture` + FileProvider（新增 `res/xml/file_paths.xml` 与 manifest provider）+ 运行时权限，解码前按 4 倍采样防 OOM。新增 `LecturePipelineTest.textOnlyInheritedModelBorrowsAutoVisionModelBeforeOcr`、`AiClientImplTest.legacyConfig_fillsImageCapabilityFromBundledCatalogBeforeRequest` 回归；全量 832 用例 0 失败，真机安装启动与 FileProvider 注册验证通过。
- **守则**：多模态能力判断不能只认「当前会话继承的模型」；读图是独立能力，应允许自动借用其它具备该能力的模型。能力未知时先按随包目录补齐再判断，别默认当纯文本。声明了 CAMERA 就必须运行时申请，且拍照要用全分辨率 URI，不能用缩略图预览冒充原图。

## E-169：AI 讲题进度像轮播假动画 / 题图未裁剪且方向可能不正 / 各环节容错不足（已解决）

- **现象**：① 运行页只有来回切换的猜测文案，用户不知道 AI 真正做到哪一步；② 拍照或大图直接送模型，杂项多、题图旋转 90° 时识别率差，也没有裁剪入口；③ 首段分镜偶发只返回 2 步或续写偶发失败时整节课直接中断。
- **原因**：旧 `withProgress` 用固定假动作列表轮播；选区只做缩放未读 EXIF 方向、无裁剪；PREPARE 无重试、检索无总超时。
- **解决方法**：新增 `LectureEvent.Activity`（真实动作 + 相对耗时 + 成败）与 `LectureActivity` 时间线，运行页展示真实流程与确定型进度条、阶段耗时；新增纯函数 `QuestionAutoCropper` 与 Compose 预裁框 `LectureCropDialog`（自动框 + 四角/四边拖拽 + 重新裁剪）；READ 增加 EXIF 方向纠正与识别文本清洗，RETRIEVE 增加 15 秒总超时与去重，NORMALIZE 难度归一，PREPARE 首段不足/续写失败各自动重试一次。
- **守则**：进度必须来自真实事件与真实耗时，不要用轮播假文案充数；上传题图先摆正、预裁再送模型；每个网络/模型环节都要有超时与有限重试，失败后保留断点可继续。

## E-170：番茄钟到点/双击并发重复结算、每日总结兜底误生成今日空报告、过期专注服务崩溃、照片恢复越界等（已解决）

- **现象**：① 番茄到点瞬间可能重复结算/重复发完成事件/连开两轮，强行双击「开始专注」会创建两条会话；离开专注页后计时不会自动结束；② 每天 07:00 兜底会生成今天 0 数据的空总结；③ 权限撤回竞态下每日闹钟排程可能让应用崩溃；④ 专注服务收到已过期 endAt 时直接 `stopSelf` 未 `startForeground`；⑤ 笔记 photoPath 为空/损坏时 `readBytes` 抛异常崩溃；⑥ 恶意备份可借 photoPath 的 `../` 越界写文件。
- **原因**：`onTick` 的防重入依赖 `_uiState.value !== state` 比较，跨 suspend 无效；开始专注无同步占位；兜底提醒与主提醒 Intent 相同无法区分且生成未 await；`scheduleDaily` 未捕获 SecurityException；前台服务对过期路径跳过 startForeground；照片分析未校验 path 与 IO 异常；恢复照片直接用 json 里的相对路径拼 File。
- **解决方法**：同步 `advancing/starting` 互斥并让 VM 自驱动 `autoTick`；`EXTRA_FALLBACK` 区分兜底并新增可 await 的总结生成方法；`scheduleDaily` 捕获后降级 `setAndAllowWhileIdle`、BootReceiver 兼容 `MY_PACKAGE_REPLACED`；过期路径先 `startForeground` 再 `stopSelf`，悬浮窗 `addView` 失败容错；照片保存失败回滚、分析做 isFile + runCatching；备份恢复照片名只取 basename 并校验 canonical 父目录。新增并发回归测试 2 条，全量 846 项单测通过。
- **守则**：协程互斥必须在挂起前同步置位，不能靠 StateFlow 引用比较；兜底任务要区分来源（Intent extra），且 `goAsync` 内要 await 落库；系统权限调用一律 try/catch SecurityException 并降级；`startForegroundService` 后必须无条件 `startForeground`；文件路径来自外部数据必须取 basename 并校验 canonical 目录。

## E-171：备份覆盖率不全并丢待办字段 / 停止聊天丢半截回复且重试残留失败气泡 / Termux 提醒可被第三方伪造 / 后台自动下一轮通知不同步（已解决）

- **现象**：① 备份恢复后目标、知识点、学科空间、聊天记录、长期记忆、学科等新数据不随备份走，且待办丢失 goalId/parentId/progressPercent；② 点停止只留下用户问题，已生成内容消失，重试后旧失败提示还在；③ 任意第三方 App 可发 `com.tomato.clock.action.TERMUX_REMINDER` 弹伪造通知；④ 专注页不在前台时，自动进入下一轮或休息后前台服务通知不更新/不停止。
- **原因**：`BackupFileDto/BackupMapper` 未覆盖后续新增表与待办新字段；`stop()` 只清空 `_streaming` 未持久化；接收器 exported 且无来源校验；前台服务启停写在 `FocusScreen` 的 `LaunchedEffect(state.phase)` 中，随页面离屏而失效。
- **解决方法**：扩展备份 DTO/Mapper/DAO 全量收集与清空重建（工作空间正文分片读），旧备份字段默认值兼容；导入加条目数与单条/总解压大小上限；停止时把非空草稿落库加停止标注，重试前删除末尾失败回退气泡；Android 14+ 用 `sentFromUid` 限制提醒广播来源（自身/root/shell/Termux）；把前台服务同步移入 `PomodoroViewModel` 并在所有状态变更与自动推进路径调用。
- **守则**：新增数据表必须同步登记到备份 DTO/Mapper 与清空重建流程，同时为新字段给默认值保持旧备份可读；导入外部归档必须限额；UI 生命周期里做的系统服务同步要下沉到状态机层，避免离屏失效；对外导出的接收器要在可用版本上校验发送方。

## E-172：修改日界线/恢复备份后系统闹钟未重排、断开健康连接残留同步闹钟、总结触发未校验自动开关（已解决）

- **现象**：设置里改「一天结束时间」后，次日重排兜底仍按旧时间触发；导入备份后每日总结时间/重排闹钟与桌面小组件仍是旧值；在设置里断开 Health Connect 后后台健康同步闹钟仍每 30 分钟唤醒；关闭自动总结后已排程闹钟仍会生成报告。
- **原因**：设置/备份恢复只改了 DataStore，没有触发 `SummaryAlarmReceiver.scheduleNext` 与 `WidgetUpdater.refreshIfChanged`；断开连接漏掉 `HealthSyncScheduler.scheduleNext`；`SummaryAlarmReceiver.onReceive` 未在触发时复核 `dailySummaryAuto`。
- **解决方法**：设置改日界线后立即重排总结闹钟；备份恢复成功后重排总结闹钟并刷新小组件；断开健康连接时同步取消健康同步闹钟；总结与兜底触发前检查 `dailySummaryAuto`，关闭则跳过生成并重排取消。
- **守则**：任何影响时间/开关的配置变更（设置页、备份恢复）都要同步重排对应 AlarmManager 排程并刷新派生 UI（小组件）；广播触发时要再校验业务开关，不能只信排程时的状态。

## E-173：循环待办在列表中被打散、删轮后断号/剩余轮数失真、循环推进卡死（已解决）

- **现象**：同一循环组的第 1/2/3/4 轮会被其它待办穿插；删掉某一轮后其它轮仍显示旧总数与旧编号，卡片剩余轮数把已删轮次也算进去；删掉紧邻的下一轮或手动提前完成下一轮时，番茄循环在休息后找不到下一轮直接结束；列表里也没有直接拆循环的入口。
- **原因**：列表仅按本地/AI 排序，未对循环组做聚合；进度用 `cycleTotal - 已完成数` 估算而非按实际成员统计；`TodoRepositoryImpl.remove` 直接删单行，未维护组内编号；`PomodoroViewModel` 下一轮只匹配 `cycleIndex == currentIndex + 1`。
- **解决方法**：新增 `TodoCycleRules` 纯规则（列表聚拢排序、真实进度统计、下一轮顺延、标题后缀还原）；删除单轮在事务中重排剩余轮次并更新标题与 `cycleTotal`，只剩一轮自动还原为普通待办；新增整组删除与列表内拆循环弹窗；番茄下一轮改为查找轮次更靠后的最近未开始轮次。
- **守则**：分组型数据（循环/父子任务）在列表展示时要保证成组连续与组内有序；删除分组内成员必须同步维护组内序号与总数；推进逻辑不能假设相邻序号一定存在。

## E-174：Compose `Modifier.padding` 同时传 `horizontal` 与 `top/bottom` 编译失败（已解决）

- **现象**：`TodoListScreen` 新增循环堆叠卡时，`Modifier.padding(horizontal = 6.dp, top = 1.dp)` 报 `None of the following candidates is applicable`。
- **原因**：Compose 的 `padding` 重载只允许 `horizontal + vertical` 或 `start/top/end/bottom` 组合，不能把 `horizontal` 与单边 `top/bottom` 混用。
- **解决方法**：改为 `padding(start = 6.dp, end = 6.dp, top = 1.dp[, bottom = 5.dp])` 后编译通过。
- **守则**：设置非对称内边距统一用 `start/top/end/bottom` 四个命名参数，避免与 `horizontal/vertical` 混用。

## E-175：推送 GitHub 被拒——初始提交误含 gradle 缓存导致超 100MB 单文件限制（已解决）

- **错误原文**：`remote: error: File .gradle-home/caches/8.14.3/generated-gradle-jars/gradle-api-8.14.3.jar is 176.73 MB; this exceeds GitHub's file size limit of 100.00 MB`，`remote: error: GH001: Large files detected`，`! [remote rejected] main -> main (pre-receive hook declined)`。
- **原因**：该仓库此前无远程、无 `.gitignore`，所有工作区文件（1.1GB 缓存/备份/APK/截图）被暂存，且存在一个并行工具自动生成的 `first commit` 把全部缓存纳入历史；仅重置索引后新提交仍以该提交为父，推送仍会携带父提交对象。
- **解决方法**：新增根目录 `.gitignore` 排除构建缓存、设备备份、截图、日志、APK、本地脚本与第三方参考资料；删除旧索引重新 `git add -A`（仅 489 个源码/文档/设计文件）；用 `git commit-tree HEAD^{tree}` 重建无父根提交替换 main，`git reflog expire --expire=now --all && git gc --prune=now` 清除残留对象（仓库从 1.1GB 降至 2.14MiB）；设置 `origin` 为 `https://github.com/where-dream-begin/xike.git` 并推送成功。
- **守则**：新仓库首次提交前必须先落 `.gitignore` 并检查最大文件；Windows 代理下推送无输出时先确认已在后台进行；提交前用 `git rev-list --objects HEAD` 核对可达对象数量与顶层目录，警惕工具自动生成的初始提交混入构建产物。

## E-175：0.4.23 更新通知编译与测试问题（已解决）

- **现象 1**：`UpdateCheckRunner` 使用 `android.R.drawable.stat_notify_sys` 报 `Unresolved reference`，随后 `Notification.Builder.setContentTitle` 也报未解析（链式调用被中断）。
- **原因**：`stat_notify_sys` 不是 compileSdk 36 可用的公开资源；改用应用自有矢量图标 `R.drawable.ic_launcher_foreground` 后恢复。
- **现象 2**：`PaymentCaptureParserTest.masksSensitiveInfoInMerchantAndNote` 中邮箱脱敏期望 `ab***@example.com`，实际输出 `abc***@example.com`。
- **原因**：邮箱正则前缀保留位 `{1,3}` 贪婪匹配吃掉 3 个字符；改为保留最多 2 位 `{1,2}` 并要求隐藏段至少 1 位，既符合预期也避免短邮箱被原样保留。
- **守则**：通知小图标统一用项目自有 drawable，不使用系统隐藏资源；脱敏正则写测试锁定保留位数与隐藏段长度。

## E-176：更新检查在仓库未发布 Release 时只报 HTTP 404（已解决）

- **现象**：应用内「检查更新」提示失败，GitHub API 返回 HTTP 404；自动检查静默失败。
- **原因**：仓库 `where-dream-begin/xike` 尚未发布任何 Release 或 tag，`repos/{owner}/{repo}/releases/latest` 必然 404；原逻辑把 404 当普通网络错误。
- **解决方法**：Release 接口 404 时回退 tags 接口取最高 `vX.Y.Z` 语义化 tag；没有 Release/tag 时给出明确文案，引导作者发布 Release（附 APK 资产）。真正的在线更新仍需先发布至少一个 Release 并上传 APK。
- **守则**：任何依赖远端发布状态的自动检查功能，先确认远端是否已有 Release/tag；对 404 与网络超时要区分提示，并提供可行降级路径。

## E-177：读题 JSON 拼接误把 List 传给字符串参数（已解决）

- **现象**：`LecturePipeline.parseReadJson` 编译报 `Argument type mismatch: actual type is 'List<String>', but 'String' was expected`。
- **原因**：`ParsedRead(listOf(text) + extra, unsure)` 的第一个参数需要合并后的题面字符串，却直接传了列表。
- **解决方法**：改为 `ParsedRead((listOf(text) + extra).joinToString("\n"), unsure)`。
- **附带发现**：截断重试单测最初期望 2 次调用，实际 4 次——继承模型与自动挑选模型各完成一轮「首次 + 截断重试」，属预期行为，已按实际断言并注释。
- **守则**：数据类构造前先确认字段类型（字符串 vs 列表）；对“重试 + 多引擎回退”叠加的调用次数，断言要按引擎数量乘算。

## E-178：讲题裁剪后 `Canvas: trying to use a recycled bitmap` 崩溃（已解决）

- **现象**：讲题页选图/裁剪后偶发闪退，logcat 为 `java.lang.RuntimeException: Canvas: trying to use a recycled bitmap`，栈在 `BitmapPainter.onDraw`。
- **原因**：`cropAndPrepare` 的 `finally` 会把「临时裁剪图」回收，但当长边 ≤1600 时该图正是 `prepareImageFromBitmap` 的返回值，同时被 `imagePreview` 拿去绘制；另外 `prepareImageFromBitmap` 在放大时会回收传入的 `source`，可能把原图（「重新裁剪」还要用）一起回收。
- **解决方法**：返回的 bitmap 所有权交给调用方/预览，绝不在工具函数里回收；`cropAndPrepare` 仅在「裁剪图既不是原图、也不是返回值」时回收；`prepareImageFromBitmap` 不再回收 source。
- **守则**：Bitmap 只在“确定没有任何 View/Painter 仍持有”时回收；凡是会作为 Compose `ImageBitmap` 显示的位图，一律不回收，宁可交给 GC。

## E-179：新增构造参数导致既有测试尾随 lambda 类型错（已解决）

- **现象**：给 `LecturePipeline` 追加 `readModel: suspend () -> AiModelSelection?` 后，`LecturePipeline(ai, null, null) { at }` 批量报 `Return type mismatch: expected AiModelSelection?, actual Long`。
- **原因**：Kotlin 尾随 lambda 永远绑定最后一个参数；新参数放在末尾后，原本传 `now` 的 lambda 变成了传 `readModel`。
- **解决方法**：把 `readModel` 放到 `now` 之前（`now` 保持最后），既有调用无需修改；测试替身同理把可选参数放到函数参数之前。
- **附带**：`PerspectiveCrop.drag` 最初用 `min(相邻两点)` 限制角点，导致左上角纵向下限被右上角 y=0 压成负数，测试暴露后改为“只约束水平相邻 x 与垂直相邻 y”。
- **守则**：给公开构造/函数追加参数时优先插在最后一个 lambda 参数之前，避免破坏所有尾随 lambda 调用点。

## E-180：MediaPlayer 无 `setPlaybackSpeed`、`InkToneKind` 包路径写错导致编译失败（已解决）

- **现象**：`LectureNarrator` 报 `Unresolved reference 'setPlaybackSpeed'`；`PermissionCenterScreen` / `GuideScreen` 的 `InkToneKind` 导入错误；`internal buildPermissionRows` 暴露私有类型 `PermRow/PermGroup`。
- **原因**：Android `MediaPlayer` 变速 API 是 `setPlaybackParams(PlaybackParams().setSpeed(x))`，不存在 `setPlaybackSpeed`；`InkToneKind` 位于 `ui.components` 而非 `ui.theme`；`PermRow`、`PermGroup` 声明为 private 而函数为 internal。
- **解决方法**：改用 `setPlaybackParams`；修正导入；将 `PermRow`、`PermGroup` 提升为 internal。
- **守则**：调用平台 API 前先确认真实方法名；跨文件复用的数据类与枚举可见性要与使用它们的函数一致（同为 internal）。

## E-181：`KeepAliveChecker` 同步调用挂起 `currentSnapshot()` 与缺少 `KeepAliveItem` 导入（已解决）

- **现象**：编译报 `Suspend function 'currentSnapshot' can only be called from a coroutine`；`HealthCheckScreen` 报 `Unresolved reference 'KeepAliveItem'`。
- **原因**：`KeepAliveChecker` 是同步类，直接调用挂起函数；重写 `HealthCheckScreen` 时漏了 `KeepAliveItem` 导入。
- **解决方法**：`KeepAliveChecker` 增加 `autostartConfirmed` 构造参数，由 `HealthCheckScreen` 在 `LaunchedEffect` 中读取设置后传入；补回 `KeepAliveItem` 导入。
- **守则**：同步工具类不要直接调用挂起的数据层函数，把状态通过参数注入；重写文件时核对全部被引用的类型导入。

## E-182：外层可滚动页面内嵌 LazyColumn 必须给定高度（已规避）

- **背景**：`0.4.29` 在讲题结果页（整页 `verticalScroll`）的播放器里新增步骤滚动区 `LazyColumn`。
- **风险**：可滚动组件嵌套时，若子列表没有固定高度，Compose 会按无限最大高度测量并抛出异常。
- **处理**：步骤滚动区使用固定高度 `height(252.dp)` 的 `Box` 包裹，外层页面保持 `verticalScroll`，真机启动与编译均正常。
- **守则**：在 `verticalScroll` 中嵌入 `LazyColumn` 必须设置固定高度或 `heightIn(max=...)`，否则会测量崩溃。

## E-183：自动滚动定位偏移与状态对象改名的遗漏引用（已解决）

- **现象**：编译报 `Unresolved reference 'progress' / 'spoken'`（播放器末尾「重播」按钮仍引用旧局部变量）；另发现步骤列表自动滚动位置不对——`animateScrollToItem(current.stepIndex)` 未计入朗读稿、板书、表头这些前置 item。
- **原因**：状态重构为 `progressState/spokenState` 后遗漏最后一处引用；LazyColumn 步骤起始下标为 `2 + (板书 ? 1 : 0)`，不能直接用步骤下标。
- **解决方法**：重播按钮改为写 `progressState.floatValue / spokenState.intValue`；自动滚动使用 `stepStartIndex + current.stepIndex`，并在 `isScrollInProgress` 时跳过、用 `runCatching` 包住。
- **守则**：重构状态变量名后全局搜索旧名称确认无遗漏；LazyColumn 混合固定头部与动态条目时务必维护“条目起始偏移”。

## E-184：函数图像在未开讲时空白（只显示坐标轴）+ MathPretty 排版细节（已解决）

- **现象**：讲题结果页/播放器函数图像区域只有坐标轴和刻度，没有抛物线；用户反馈“显示不全、观感难受”。另外 `MathPretty` 测试出现 `(1)/(2)`、嵌套上标 `e^{-t^2}`、`x ∈ [0,3]` 空格等期望不一致。
- **原因**：`drawLectureGraph` 用 `progress` 控制描线进度，`progress=0` 时 `maxIndex` 被钳到 1，`path` 只含第一个点；关键点也要进度到 0.42 后才出现。`MathPretty` 转换顺序先外层幂后内层单字符幂，且未包含已有上标字符的透传映射。
- **解决方法**：图像先画完整淡色曲线，预览态（progress≈0）全亮显示并展示全部关键点，播放中叠加高亮进度描线；`MathPretty` 先转单字符幂/下标再转花括号幂，补充 `t/r/d/c/e/...` 与已有上标字符映射、集合符两侧去空格，并修正单测期望。
- **守则**：进度驱动的图形动画必须为“0 进度”设计预览态，否则首屏会缺内容；写公式转换时按从内到外顺序处理嵌套结构。

## E-185：Kotlin 字符串 `$` 被当作模板插值导致单测编译失败（已解决）

- **现象**：`LatexHtmlTest` 编译报 `Unresolved reference 'a'`（`"公式 $a^2+b^2=c^2$ 成立"`）。
- **原因**：Kotlin 双引号字符串里 `$a` 被解析为变量模板，而这里本意是 LaTeX 定界符。
- **解决方法**：测试字面量中的 `$` 统一写成 `\$`（`"\$a^2...\$"`、`"\$\$...\$\$"`）。
- **守则**：Kotlin 字符串里出现字面 `$`（尤其是 LaTeX/正则/金额）必须转义 `\$`，或在多行原始字符串中处理。

## E-186：编辑 `LectureViewModel` 时误写入占位文本导致代码损坏（已解决）

- **现象**：一次 `Edit` 的 `new_string` 误写成占位符，替换掉了 `Success` 分支里的 `outline/errorMessage` 两行，产生非法 Kotlin。
- **原因**：批量编辑时参数填写错误。
- **解决方法**：立即读取该区域，按原逻辑恢复 `outline = lesson.outline`、`errorMessage = null`，并补入 `quickChecks/variant` 赋值；随后编译通过。
- **守则**：每次编辑后核对替换内容是否为完整有效代码；编译前先检查关键分支的 diff，避免占位/草稿文本进入源码。

## E-187：流水线新增独立复算 AI 调用导致 12 个既有单测失败（已解决）

- **现象**：接入 0.4.34 后 `LecturePipelineTest` / `LecturePipelineResumeTest` 共 12 项失败，集中在断言 AI 调用次数为 2、`jsonRequests[1]` 为备课请求等。
- **原因**：流水线在规范题后新增了一次复算请求，破坏了测试假 AiClient 的“按调用顺序返回规范化/备课结果”约定，`requests[1]` 被复算请求挤占。
- **解决方法**：改为依赖注入 `LectureAnswerChecker`（默认 `null` 跳过校验，保持旧测试与轻量场景行为不变）；生产在 `AppContainer` 注入 `AiAnswerChecker(aiClient)`，校验逻辑与规则单测保持不变。
- **守则**：在既有流水线里插入新的 AI 调用时，用可注入的校验器/钩子解耦，避免让所有既有按序编排的假客户端测试连锁失效；新增行为用独立单测覆盖。

## E-188：互动讲题规则单测首跑 3 项失败（已解决）

- **现象**：0.4.38 新增 `LectureInteractiveRulesTest` 首跑 3 项失败：`warmupAllDoneAndWrongOptionRetention` 断言选错后未完成；`teachBackScaffoldAndLocalJudge` 本地判定不通过；`syncFocusKeywordsMapLineToLabelAndHighlightFormula` 高亮区间数量不符。
- **原因**：① 设计上选错也算已作答（错选会保留在板书并原地订正），测试断言写错；② 换我来讲兜底步骤优先取 `title`（只有「移项」两字），与 keyPoint 词面不重合导致本地判定失败；③ 高亮按子串匹配，把 `ABC` 里的 `BC` 也单独高亮了。
- **解决方法**：规则兜底步骤改优先取 `keyPoint`；`highlightRanges` 对英文/数字关键词增加词边界检查，并合并重叠区间；修正测试期望。903/903 通过、assembleDebug 成功。
- **守则**：互动规则先明确「答错是否算完成」的语义并写进测试；关键词高亮要避免在更长单词内部误命中。
| E-189 | 2026-12-29 | GitHub 推送（0.4.39） | 已解决 | release 提交就绪后 push 失败：git 配置的代理 127.0.0.1:31180/31181 无进程监听，直连 github.com:443 超时/被重置；SSH 22 端口可握手但 id_ed25519 未在 GitHub 授权（Permission denied）。恢复网络后由用户代为推送成功，随后本地 fetch 正常 |
| E-190 | 2026-12-29 | 0.4.40 删除动画播放器 | 已解决 | 删除 `LecturePlayer.kt` 后编译失败：`LectureVisuals.kt` 依赖其内部 `easeOutCubic`（3 处 Unresolved reference） | 把缓动函数随画布需求迁到 `LectureVisuals.kt` 末尾（private），画布保持可编译可用 |
| E-191 | 2026-12-29 | 0.4.40 先想一想文案 | 已解决 | 单测 `warmupResolveUsesLessonWarmupsOrFallsBackToQuickChecks` 失败：兜底提问去掉了「先想一想：」前缀，测试仍断言该前缀 | 断言改为校验「先从哪里入手」，与界面标题「先想一想」不重复 |
| E-192 | 2026-12-29 | 0.4.40 弹窗按钮重叠 | 已解决 | 学情/提问弹窗里「收起」按钮画在长内容中间且压住文字（竖排 Column 内滚动时按钮位置错位） | 关闭按钮移到弹窗内容顶部右侧并固定，内容在其下滚动 |
| E-193 | 2026-12-29 | 0.4.44 逐字板书 | 已解决 | `LectureBoard.kt` 的 `delay(...)` 误写 `150f`，编译报 Float/Long 类型不匹配 | 改回 `150L`；Long 字面量统一加 L 后缀 |
| E-194 | 2026-12-29 | 0.4.47 读题截断 | 已解决 | `LectureReadConfirmTest.truncatedOutputIsRejectedInsteadOfReturningHalfQuestion` 失败：修复器把被 max_tokens 截断的半截 JSON 补全括号后当完整题面接受 | `readWithVisionModel` 先判断 `finish_reason=length`，截断一律走加大上限重试/失败，绝不把修复结果当完整题 |
| E-195 | 2026-12-29 | 0.4.47 schema 校验重试 | 已解决 | `missingNormalizedTextFailsNormalizeWithSpecificMessage` 仍断言 1 次请求，但新增 schema 失败带错误反馈重试后为 2 次 | 更新测试期望为 2 次（仍无 complete 回退），与新行为一致 |
| E-196 | 2026-12-29 | 0.4.48 使用时长聚合 | 已解决 | `AndroidAppUsageProvider.buildList` 对 `Map.Entry` 序列用 `filter { pkg -> getLaunchIntentForPackage(pkg) }`，编译报参数类型不匹配（Entry vs String） | 改为解构 `.filter { (pkg, _) -> ... }` |
| E-197 | 2026-12-29 | 0.4.49 灰度遮罩阻塞 | 已解决 | 护眼灰度开启后切到桌面/其他应用无法正常点击；logcat 提示 `system alert window ... FLAG_NOT_TOUCHABLE and LayoutParams.alpha = 1.00 > 0.80, setting alpha to 0.80`；且遮罩刚添加即被自身窗口事件移除 | 不透明度改由 `LayoutParams.alpha=0.24/0.34` 控制并补 `FLAG_NOT_TOUCH_MODAL`、去 `LAYOUT_NO_LIMITS`；遮罩 View 设 `IMPORTANT_FOR_ACCESSIBILITY_NO`；事件里按 className 区分自身 MainActivity 与遮罩窗口，仅 MainActivity 回前台才隐藏 |
| E-198 | 2026-12-29 | 0.4.50 系统灰度权限无效 | 已解决 | `pm grant com.tomato.clock WRITE_SECURE_SETTINGS` 返回 0 但 `dumpsys package` 无该权限、启动后系统灰度仍为 0 | Manifest 漏声明 `WRITE_SECURE_SETTINGS`（需 `tools:ignore="ProtectedPermissions"`）；补声明后重新安装授权，启动即写入 `accessibility_display_daltonizer_enabled=1` |
| E-199 | 2026-12-29 | 0.4.51 应用内更新真机验证 | 已解决 | 安装临时 0.4.49 调试验证包时 `adb install -r` 报 `adb.exe: no devices/emulators found`，`adb devices -l` 列表为空，真机 USB 连接已断开，无法完成下载进度条/安装器拉起真机验证 | 设备重新连接后实测通过：检查到 v0.4.50 → 进度条 0%→4%→49%→52%→78%→完成 → 首次未授权自动跳转「安装未知应用」页 → 授权返回自动拉起 HyperOS 系统安装器；随后已覆盖安装正式 release 0.4.51 |
| E-200 | 2026-12-30 | 0.4.52 板书公式源码外露 | 已解决 | 板书步骤出现 `**题目**` 与 `\alpha \sim c \cdot x^n \Rightarrow \alpha \text{ 为 } n\text{ 阶无穷小}` 等原始 Markdown/LaTeX 源码 | ① `LatexHtml` 公式片段扫描支持花括号内中文（`\text{中文}` 不再被截断），新增 `formulaMarkdown` 把纯 LaTeX 包成块级公式；② `board` 改用 `LatexMathText` 渲染（原用 MathPretty 纯文本导致 `**`、`\(...\)` 外露）；③ 解析阶段 `normalizeStepBoardFormula` 把误填进 `formula` 的 Markdown/题目整段迁移到 `board`；④ 同步加固提示词；⑤ `MathPretty` 剥离 `\(...\)`/`**` 并补充 `\sim`、`\arcsin` 等命令 |
| E-201 | 2026-12-30 | 0.4.53 讲完不出现课堂小结 | 已解决 | 播放到最后一句话结束后 `cursor` 停在 `lines.lastIndex`，而 `finished` 判断是 `cursor >= lines.size`，导致「关键方法」「全课归纳」卡片始终不显示 | 最后一句讲完时置 `cursor = lines.size`、`playing = false`，触发 `finished` 显示课堂小结并自动滚动到小结区；讲完后按播放从 0 重新回看 |
| E-202 | 2026-12-30 | 0.4.55 schema 校验过严 | 已解决 | 新增 `LectureJsonSchemas.validateNormalize` 强制要求 `approaches` 非空，导致旧模型/测试简化输出（只有 normalizedText）触发额外重试甚至失败，21 个讲题单测报错 | 将 `approaches` 改为可选字段（给出时校验必须为对象数组且含 name/idea），schema required 仅保留 `normalizedText`，重跑单测全部通过 |

## E-190：删除动画播放器后编译失败（已解决）
- **现象**：删除 `LecturePlayer.kt`、`SceneCanvas.kt` 后 `compileDebugKotlin` 报 `LectureVisuals.kt:71/356/365 Unresolved reference 'easeOutCubic'`。
- **原因**：`easeOutCubic` 原本定义在被删的播放器文件里，被 `LectureVisuals.kt` 跨文件复用。
- **解决**：把该缓动函数迁到 `LectureVisuals.kt` 末尾（private），画布能力完整保留。
- **守则**：删除被多处复用的文件前，先 grep 其中的顶层函数/常量，确认无跨文件依赖。

## E-191：先想一想兜底文案改动导致单测失败（已解决）
- **现象**：`LectureInteractiveRulesTest.warmupResolveUsesLessonWarmupsOrFallsBackToQuickChecks` 断言失败。
- **原因**：为消除界面「先想一想：先想一想：」重复，兜底提问去掉了「先想一想：」前缀，测试仍断言该前缀。
- **解决**：断言改为校验「先从哪里入手」。

## E-192：弹窗内关闭按钮与内容重叠（已解决）
- **现象**：学情弹窗里「收起」按钮出现在内容中间并压住文字，观感错乱。
- **原因**：按钮放在可滚动 Column 的末尾，长内容下位置不可控。
- **解决**：改为弹窗顶部右侧固定「关闭」，内容在其下滚动；提问弹窗同样处理。

## E-193：0.4.44 延时参数误写 Float 导致编译失败（已解决）
- **现象**：compileDebugKotlin 报 LectureBoard.kt:303 Argument type mismatch: actual type is 'Float', but 'Long' was expected。
- **原因**：改写逐句播放的 delay(...) 时把 coerceAtLeast(150L) 误写成 150f。
- **解决**：改回 150L，构建与真机验证通过。
- **守则**：delay(Long) / coerceAtLeast(Long) 一律用 L 后缀字面量，避免 Float/Long 混用。

## E-194：截断的读题 JSON 被修复器补全后误当完整题面（已解决）
- **现象**：`LectureReadConfirmTest.truncatedOutputIsRejectedInsteadOfReturningHalfQuestion` 失败：finish_reason=length 的半截 `{"text":"半截题干` 被 `JsonResilience` 自动补引号/括号后解析成功，返回了半截题干。
- **原因**：`JsonResilience` 为备课/续写场景加入了截断修复，但读题阶段必须拒绝截断结果；`readWithVisionModel` 原先先解析 JSON 再看 finish_reason。
- **解决**：`readWithVisionModel` 优先判断 `finish_reason=length`，截断直接走「加大 max_tokens 重试 → 仍截断则失败」路径；修复器仅用于输出完整但格式脏的场景。
- **守则**：截断属于「内容不完整」，不能用格式修复掩盖；修复前先检查 finish_reason。

## E-195：引入 schema 失败反馈重试后单测请求次数断言失效（已解决）
- **现象**：`missingNormalizedTextFailsNormalizeWithSpecificMessage` 报 `expected:<1> but was:<2>`。
- **原因**：新增「normalize 返回合法 JSON 但 normalizedText 为空 → 带原始输出与缺字段反馈再试一次」的防线。
- **解决**：更新测试期望为 2 次（且 complete 回退仍为 0 次），断言失败语义与事件顺序保持不变。

## E-196：UsageStats 聚合链式 filter 把 Map.Entry 当 String 传入（已解决）
- **现象**：compileDebugKotlin 报 `AndroidAppUsageProvider.kt:49:73 Argument type mismatch: actual type is 'Map.Entry<String, Long>', but 'String' was expected`。
- **原因**：`durations.entries.asSequence()` 上先 filter 键值对后再 filter 应用启动入口时，lambda 参数仍是 `Map.Entry`，误写成单参数 `pkg`。
- **解决**：改为解构写法 `.filter { (pkg, _) -> runCatching { pm.getLaunchIntentForPackage(pkg) != null }.getOrDefault(false) }`，编译与看板相关单测通过。

## E-197：护眼灰度全屏遮罩导致其他应用无法正常操作（已解决）
- **现象**：开启护眼灰度模式后切到桌面，桌面和其他应用点击异常/无法正常操作；真机排查发现系统日志 `WindowManager: App com.tomato.clock has a system alert window (type = 2038) with FLAG_NOT_TOUCHABLE and LayoutParams.alpha = 1.00 > 0.80, setting alpha to 0.80 to let touches pass through`；随后遮罩窗口在约 100ms 内又被移除（`EXIT_FLOAT_WINDOW`）。
- **原因**：
  1. 遮罩用 `View.setBackgroundColor(半透明灰)`，但 `LayoutParams.alpha` 保持默认 1.0，Android 12+ / HyperOS 的「不可信触摸遮挡」规则会将其视为遮挡窗口，触摸放行不可靠；
  2. 全屏窗口带 `FLAG_LAYOUT_NO_LIMITS`，易覆盖手势导航区域；
  3. `onAccessibilityEvent` 只判断 `pkg == packageName` 就隐藏遮罩，但自己添加的遮罩窗口也会触发 `TYPE_WINDOW_STATE_CHANGED`（包名同为 com.tomato.clock），导致遮罩被自己立刻删除并抖动。
- **解决**：`EyeCareAccessibilityService.overlayParams` 把不透明度移到 `LayoutParams.alpha`（0.24 / 降低对比度 0.34，均 < 0.8），背景改纯中性灰；补齐 `FLAG_NOT_TOUCH_MODAL`、去掉 `FLAG_LAYOUT_NO_LIMITS`；遮罩 View 设 `IMPORTANT_FOR_ACCESSIBILITY_NO`；事件处理中用 `event.className` 区分自身 Activity 与遮罩窗口，只有 MainActivity 回前台才隐藏遮罩。
- **验证**：真机开启灰度后按 Home，遮罩窗口稳定存在且半透明灰显示；点击桌面图标可正常打开其他应用；回到习刻遮罩自动消失，logcat 无 `alpha > 0.80` 警告。
- **守则**：全屏 `TYPE_APPLICATION_OVERLAY` 遮罩必须用 `LayoutParams.alpha < 0.8` + `FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL`，且自身遮罩窗口触发的无障碍窗口事件不能当作前台应用切换处理。

## E-198：Manifest 漏声明 WRITE_SECURE_SETTINGS 导致 pm grant 无效（已解决）
- **现象**：在真机执行 `adb shell pm grant com.tomato.clock android.permission.WRITE_SECURE_SETTINGS` 退出码 0，但 `dumpsys package com.tomato.clock` 找不到该权限；启动应用后 `Settings.Secure` 中的 `accessibility_display_daltonizer_enabled` 仍为 0。
- **原因**：`AndroidManifest.xml` 只写了读写逻辑，没有声明 `<uses-permission android:name="android.permission.WRITE_SECURE_SETTINGS" tools:ignore="ProtectedPermissions" />`，未声明的权限无法被授予。
- **解决**：在 Manifest 补充声明并重新安装，`pm grant` 后 `dumpsys package` 显示 `WRITE_SECURE_SETTINGS: granted=true`，启动应用后 `accessibility_display_daltonizer_enabled=1`、`accessibility_display_daltonizer=0`，且不再显示悬浮遮罩。
- **守则**：任何需要 `pm grant` 的特殊权限都必须先在 Manifest 声明（即使授予入口在外部 Termux/PC）。

## E-199：应用内更新真机验证时 adb 设备丢失（已解决·环境）
- **现象**：构建 0.4.51 后，为验证「发现新版本 → 应用内下载 → 拉起系统安装器」临时将版本号改为 0.4.49 生成 debug 包安装测试，执行 `adb install -r` 报 `adb.exe: no devices/emulators found`，随后 `adb devices -l` 列表为空。
- **原因**：测试机 USB 连接已断开（与代码无关）。
- **处理**：设备重新连接后（`65cb7c2`）使用该临时 0.4.49/versionCode 451 调试验证包实测：
  1. 设置页点「检查更新」发现「新版本 v0.4.50」，出现「下载并安装 v0.4.50」；
  2. 点击后进度条实时推进：`正在连接下载服务器…` → `1 KB / 5.5 MB · 0%` → `4%` → `49%` → `52%` → `78%` → 下载完成并通过 APK 校验；
  3. 首次未授予安装权限，自动跳转 HyperOS「安装未知应用」授权页；授权返回后自动继续，提示「已打开系统安装器，请按提示完成安装」；
  4. 系统安装器（`com.miui.packageinstaller`）成功拉起并识别安装包，显示「继续安装」（因测试包 versionCode 451 高于下载的 0.4.50/450 属预期降级冲突，未继续安装）；
  5. 最后已覆盖安装正式 release 0.4.51（versionCode 451），`dumpsys package` 确认 `versionName=0.4.51`。

## E-200：板书原始 LaTeX / Markdown 源码外露（已解决）
- **现象**：真机截图显示讲题板书的步骤卡片直接出现 `**题目**：...` 与 `\alpha \sim c \cdot x^n \Rightarrow \alpha \text{ 为 } n\text{ 阶无穷小}` 等源码；`\text{ 为 }` 含中文的公式被 KaTeX 报错按红字源码显示。
- **原因**：
  1. `LatexHtml` 的裸公式候选正则不允许中文，扫描到 `\text{ 为 }` 时在中文处截断，产出不完整的 `\text{ `，KaTeX 解析失败；
  2. `BoardStepBlock` 的 `board` 字段用 `Text(MathPretty.pretty(...))` 纯文本渲染，未走 Markdown/KaTeX，导致 `**粗体**`、`\(...\)` 定界符与未知命令原样显示；
  3. `formula` 字段被模型误填整段题目/Markdown 板书时，仍按纯 LaTeX 渲染。
- **解决**：
  1. `LatexHtml` 改为花括号感知的公式片段扫描（`{}` 内允许中文与标点），新增 `formulaMarkdown` 把纯 LaTeX 核心公式包成块级 `$$...$$`；
  2. `BoardStepBlock` 中 `formula` 走 `formulaMarkdown + LatexMathText`，`board` 改走 `LatexMathText`；
  3. `LecturePipeline.parseStep` 通过 `normalizeStepBoardFormula` 清洗 formula（去 `$` 定界符；含 `**`/列表/标题则迁回 board），并加固备课提示词；
  4. `MathPretty` 补充剥离 `\(...\)`/`\[...\]`/`**` 与 `\sim`、`\arcsin` 等命令，兜底旁白行；
  5. 新增/更新 `LatexHtmlTest`、`MathPrettyTest` 覆盖截图原文，单测通过。

## E-201：讲完不出现「关键方法 / 全课归纳」课堂小结（已解决）
- **现象**：0.4.53 想让讲完后总结，检查发现最后一句播放完毕时 `playing=false` 但 `cursor` 仍等于 `lines.lastIndex`；`finished = cursor >= lines.size` 永远为 false，小结卡片从不渲染。
- **解决**：播放结束分支改为 `cursor = lines.size`、`typed = 0`、`playing = false`；`finished` 生效后展示带「✎ 课堂小结」标题的 `LectureKeyMethodCard`（关键方法/易错点）与 `LectureSummaryCard`（全课归纳/答案），并自动滚动到小结区；讲完后再点播放会从头回看。

## E-202：schema 校验过严导致简化输出被误拒（已解决）
- **现象**：0.4.55 首次接入 `LectureJsonSchemas.validateNormalize` 时强制要求 `approaches` 非空，讲题单测中 21 个用例失败（旧模型/简化输出只返回 normalizedText）。
- **解决**：`approaches` 改为可选：存在时校验类型与条目 name/idea，不强制存在；schema required 仅保留 `normalizedText`。重跑 `LecturePipelineTest` / `LecturePipelineResumeTest` / `AiClientImplTest` / `LectureJsonSchemasTest` 全部通过。

## E-203：流式预览接入后事件顺序与回退请求数变化（已解决）
- **现象**：0.4.56 接入 SSE 后，既有单测出现 5 处失败：① happy path 阶段事件顺序断言把新增 `Partial` 当成阶段结果；② 模拟 `Failure.Parse` 的脏输出被流式与 `requestJson` 各请求一次，请求数翻倍；③ 网络失败路径多补打一次非流式请求，计数不符；④ 脏流式输出回退后重复 json_object 被默认正常结果覆盖，未按失败收场。
- **解决**：① 事件顺序断言排除 `Partial`（流式进度事件）；② 流式结果自带 raw（含 `Failure.Parse.raw`）先直接走 JsonResilience，失败时回退 `requestJson(skipJsonMode=true)` 不再重复 json_object；③ 流式明确网络失败直接返回，不额外补打；④ 同步修正单测预期并重跑通过。

## E-204：真机 SSE 仅返回 reasoning_content 导致预览空白（已解决）
- **现象**：真机实测第 3 题时，备课首段 SSE 耗时 51.7s 后 `LectureStream` 日志显示 `chars=0 deltas=0 result=Success`，预览卡从未出现，随后模型才输出（推理模型只先吐 reasoning_content，content 为空）。
- **解决**：`requestJsonStreaming` 已识别「流成功但 content 为空」→ 记录 `fallback non-stream: malformed/empty` 并自动回退 `requestJson`（json_object 失败再纯文本兜底），最终成功进入授课页；无需额外改动。另保留 `LectureStream` 诊断日志便于后续判断流式是否生效及回退原因。

## E-205：流水线直接调用 android.util.Log 导致 JVM 单测全挂（已解决）
- **现象**：0.4.57 在 `LecturePipeline.requestJsonStreaming` 中直接调用 `android.util.Log.w`，本地 JVM 单测出现 `Method w in android.util.Log not mocked`，24 个讲题用例失败。
- **解决**：诊断日志统一用 `runCatching { android.util.Log.w(...) }` 包裹（真机正常输出、JVM 单测安全忽略），重跑全量单测通过。

## E-206：三级流式/并行化改造后既有讲题单测与新事件顺序不一致（已解决）
- **现象**：0.4.59 把「大纲+前3步」拆成大纲→第1步→预取2、3步、检索/复算并行后，既有 `LecturePipelineTest` / `LecturePipelineResumeTest` 出现失败：请求次数由 2 变 4（normalize+大纲+第1步+续写）、`Prepared/Retrieved` 事件顺序随检索是否配置而变化、fake 未按新提示词路由大纲/第 1 步/续写、出现重复 `PREPARE RUNNING`、测试夹具缺 outline 时新大纲阶段拿不到 seconds。
- **解决**：① `emitDraft` 非完成态不再重复发 `Stage(PREPARE, RUNNING)`；② fake 增加大纲路由（从 prepareResult 推导 outline，缺省按旁白长度估算 seconds）、续写按标题匹配步骤；③ 更新既有用例的请求计数/事件顺序/活动文案断言；④ 新增三级流式顺序、检索与大纲并行、复算后台不阻塞三类用例；全量 944 项单测通过。

## E-207：后续分镜未写完就提前蹦出课堂小结（已解决）
- **现象**：边讲边写时第 1 步分镜刚讲完，后台还没把后续分镜写完，页面就直接出现了「✎ 课堂小结」。
- **原因**：① `LectureBoardView` 的 `lines` 只按 `lesson.createdAt` 缓存，后续 `LessonDraft` 同一 createdAt 追加步骤时不会重建板书时间轴；② `finished = cursor >= lines.size` 未区分「全部分镜已完成」与「已生成部分讲完、后台仍在写」。
- **解决**：`lines` 改为按 `lesson.createdAt, lesson.steps` 重建；新增 `LecturePlaybackRules.boardTail(cursor, lineCount, generationComplete, continuationError, demo)` 区分 finished / waitingForMore / interrupted；等待时显示「正在思考下一步…」提示卡（含已写步数并自动滚动），新分镜到达后自动续播；续写中断时显示原因与「继续生成」按钮；只有分镜全部完成或示例课才展示课堂小结。

## E-208：备课阶段反复同类出错、每次自动重试两次耗时很长（已解决）
- **现象**：每次备课模型输出总会同类出错并自动重试，白白占用大量时间；此前只有 `AiJsonLog` 落盘日志，历史错误没有被后续请求利用。
- **解决**：新增 `AiErrorLibrary`，把 JSON 解析失败（truncated / 单引号 / 尾逗号 / Python 字面量等）、schema 校验失败（大纲不足 3 条、标题重复、步骤缺 title/narration 等）、输出需自动修复、超时等智能归类为稳定 errorKey；按「任务 + 错误类型」去重入库（重复出现只累加次数，不重复新增），持久化到 `filesDir/ai_error_library.jsonl`；规范题、整课大纲、第 1 步分镜、续写分镜每次请求前先读取错误库并把「历史易错库提醒」注入提示词；`AppContainer` 注入流水线并新增 `AiErrorLibraryTest` 覆盖归类、去重、持久化与提示注入。

## E-209：非严格模式提前结束专注被记为放弃、看板进行中专注轴不刷新（已解决）
- **现象**：非严格模式下在专注页退出待办倒计时，本轮专注被记为「放弃」不计入今日待办时长；数据看板「今日专注时间轴」里进行中的会话一直显示 0 分钟，不会随时间实时变化。
- **解决**：新增 `PomodoroFinishRules.earlyFinishAllowed`，非严格模式下专注页退出与番茄钟提前结束都走 `finishFocusEarly()`（≥1 分钟计入、<1 分钟丢弃），严格模式仍按放弃并更新弹窗/按钮文案；`FocusTimelineItem` 增加 `ongoing`，`todayTimeline` 接收 `now` 实时计算进行中会话，`DashboardViewModel` 增加 5 秒时钟流驱动重算，UI 显示进行中标签与实时分钟。

## E-210：错误库只进不出、模型升级后旧指纹仍拦截（已解决）
- **现象**：错误库持续累积会让查询与提示词越来越重；旧模型时代的高频错误在新模型已不出现时仍被前置拦截。
- **解决**：`AiErrorLibrary` 增加 90 天半衰期衰减（`decayedWeight`，提示中标注已降权）并按权重/已修复状态清理旧条目；记录 `model`，模型升级后连续 2 次注入未复发标记 `repaired` 不再拦截，再次出现则自动复活；同类错误保留最近 2 条原始样本 `samples`；累计权重 ≥4 后反向统计高频易错字段并输出「高频易错字段·主动预防」，把错误库从被动拦截升级为主动预防。

## E-211：待办计时完成（待办完成）后不显示复盘（已解决）
- **现象**：通过待办计时倒计时自然结束并自动完成待办后，页面直接进入休息/结束，没有弹出复盘；手动在待办列表勾选完成才有复盘。
- **原因**：`PomodoroViewModel` 自动完成待办时只发出 `StateEvent.TodoCompleted`，`MainActivity` 未把该结果接到 `ReviewViewModel.startReview`。
- **解决**：`PomodoroViewModel` 新增 `onReviewTriggered` 回调，在计时自然完成自动完成待办、自然结束未自动完成、中途放弃、非严格模式提前结束且计入专注时触发；`MainActivity` 注入 `reviewVm.startReview(todoId)`；并新增番茄钟触发复盘单测。

## E-212：复盘像问卷、只输出文字、不能反哺下次规划（已解决）
- **解决**：`ReviewCoach` 按四类场景（顺利完成 / 完成但拖延 / 今天未完成 / 连续多次失败）做「观察 → 1 个关键问题 → 回答后 1 个追问 → 可执行建议」的教练式两轮；复盘结束生成行动规则并通过 `ActionRuleStore` 写入长期记忆 `ai_memories`，`TodoAiAssistant` 与 `ContextAssembler` 在下次 AI 规划待办前读取并注入【历史复盘行动规则】。

## E-213：函数图像参数滑块 min>max 时点滑块直接崩溃（P0，已解决）
- **现象**（0.4.64 体检发现）：模型输出的参数 JSON 可能给出 `min > max` 的非法区间，用户点击/拖动滑块即 `IllegalArgumentException` 崩溃。
- **原因**：`LectureParam.clamp` 直接 `v.coerceIn(min, max)`，`coerceIn` 要求下界≤上界；序列化无区间校验。
- **解决**：`clamp` 内取 `min(min,max)/max(min,max)` 容错交换，非法区间不再崩溃。

## E-214：取消读题后旧读题任务「复活」劫持页面、并发时串题（已解决）
- **现象**（0.4.64 体检发现）：读题进行中点「取消」→ 1~3 秒后页面自行跳到题干确认页或错误页；取消后立刻发纯文字题则可能「A 题题干 + B 题大纲」串题，且新任务「已用时」计时器被旧任务冻结。
- **原因**：`LectureViewModel.run()/reset()` 只取消 `runJob` 不取消 `readJob`；readJob 完成回调直接写 `phase=CONFIRM/ERROR` 无 token 门控，还会无条件 `stopTicker()`。
- **解决**：`run()/reset()` 补 `readJob?.cancel()`；readJob 完成回调与事件回调均按 `runToken` 门控，过期结果整体丢弃（不写状态、不停新计时器）。

## E-215：板书/原题/换我来讲里的超宽公式被裁掉且无法滑动（已解决）
- **现象**（0.4.64 体检发现）：0.4.60 只给「重点公式卡」开了横向滑动，`step.board`、原题题干、追问板书里的超宽公式仍被裁切（WebView 吞触摸、外层又无横向滚动容器）。
- **解决**：`LatexHtml.page` 新增 `wrapWidthPx` 混合模式（文本段落按容器宽 `max-width` 折行、仅块级公式不折行撑开自然宽度），`LatexMathText` 新增 `wrapText` 参数，板书/原题/追问板书三处启用——文本排版不变，超宽公式可左右滑动看全。

## E-216：模型漏写闭合 `$$` 时后续整段讲解被吞进公式（已解决）
- **现象**（0.4.64 体检发现）：模型输出 `$$` 开头但未闭合（LLM 常见）时，剩余所有行被拼进一个 `data-tex`，KaTeX 报错 → 讲解整段显示红码/空白。
- **原因**：`LatexHtml` 的块级公式扫描在未找到闭合标记时也把剩余行全部消费（`i = if (closed) j else j` 两分支相同）。
- **解决**：未闭合时只把首行剩余内容按公式渲染，后续行继续按正文解析，讲解不再整段丢失。

## E-217：播放体验四连——强拉回看、旋转重播、TTS 掐尾音、合成无提示（已解决）
- **现象**（0.4.64 体检发现）：① 讲解中上滑回看前文，几秒内被自动跟随强拉回当前行；② 旋转屏幕/返回再进课程一律从头播放；③ 系统 TTS 降级路径下长句尾音被下一句 `QUEUE_FLUSH` 掐断丢词；④ 云 TTS 缓存未命中时画面静止最长 15 秒无任何提示，像死机。
- **解决**：① 监听 `DragInteraction.Start`，用户拖动后 5 秒内暂停自动跟随，下一次推进自然接上；② 播放核心状态 `cursor/typed/playing/boardReady/spokenCursor/waitingMore` 改 `rememberSaveable`，旋转/重进不再从零开始；③ `LectureTts.speak` 改 `QUEUE_ADD` 排队（用户暂停/重播前 UI 已 `stop()` 清队，安全）；④ 合成期间底部显示「语音合成中…」提示。

## E-218：错误库把「自动选择模型」当真实模型名，「已修复」淘汰机制失效（已解决）
- **现象**（0.4.64 体检发现）：auto 模式下 modelLabel 是哨兵文案「自动选择模型」，`promptHints` 对 model 不匹配的条目累加 `missStreak`，两轮就把历史易错提示误标 `repaired` 不再注入——同类错误反复出现、重试变多；反向地真实模型的条目被 auto 运行冲掉修复计数。
- **解决**：`AiErrorLibrary.normalizeModel` 把哨兵名/空名归一为空：入库不落哨兵名（保留原模型归属），提示注入只在拿到真实模型名时才做「已修复」判定。

## E-219：公式切换沿用旧容器高度白闪跳变 + OCR 45s 超时误报裸 timeout（已解决）
- **现象**（0.4.64 体检发现）：① 讲解推进切换公式时容器沿用上一步高度，加载期间出现旧尺寸空白，随后 80/300/700ms 多次高度上报导致连续重排抖动；② 慢视觉模型读 2048px 题图常超过 45 秒，超时后用户只看到「OCR 请求失败：timeout」。
- **解决**：① `heightDp/widthPx` 改按 `html` 重置，切换内容即清零重报，不再沿用旧尺寸；② OCR 读超时放宽到 120 秒，`SocketTimeoutException` 映射为可行动提示（重试一次或换更快的 OCR 模型）。

## E-220：快速双击「开始讲题」并发两条流水线重复计费；复算校验提前失败不回收（已解决）
- **现象**（0.4.65 体检发现）：① 输入页快速双击会并发两条流水线（第二次只是取消第一次，OCR/模型请求已发出照常计费）；② 后台复算校验在备课/续写提前失败时不回收，「从断点继续」重试时校验模型重复调用。
- **解决**：① `run()/prepareRead()` 增加 `phase == RUNNING` 重入守卫；② 三个 `return fail` 分支前 `verifyJob?.cancel()` 并清空引用。

## E-221：单阶段重试风暴——多层重试相乘、无全局熔断，最坏一次讲题 20+ 次模型调用（已解决）
- **现象**（0.4.65 体检发现）：流式回退 × 纯文本回退 × 错误反馈重试×2 × 外层 attempt×2 是相乘关系，模型对某 prompt 系统性输出坏 JSON 时 outline 单阶段最坏约 9 次调用、整题最坏约 25 次，token 全量重复计费。
- **解决**：`LecturePipeline` 新增每次讲题 20 次的模型调用预算（`run()/readQuestionOnly` 开始时清零），`requestJson`/`requestJsonStreaming` 的每次调用前检查预算、调用后计数，超预算直接返回熔断提示不再继续重试。

## E-222：互动追问（followUp）回复串进新题的互动面板（已解决）
- **现象**（0.4.65 体检发现）：提问后点「重新出题」，旧题的 AI 回复到达后被追加进新题的 `tutorTurns`。
- **解决**：`requestFollowUp` 发起时记录课题 `createdAt` 与 `runToken`，回调按两者校验，过期回复整体丢弃。

## E-223：错误库在主线程做同步文件 IO、流式预览 O(n²) 重扫（已解决）
- **现象**（0.4.65 体检发现）：① 每次 record/promptHints 都在主线程全量序列化+重写整库文件（最多 80 条）；② 流式预览每 36 字符就对全量半截 JSON 重扫一次，长输出时解析成本 O(n²)。
- **解决**：① 错误库落盘改到后台单线程排队写（最后快照生效），新增 `flush()` 供测试等待，`clear()` 先 flush 再删文件避免被旧快照复活；② 解析阈值随全文长度放大（>1200 字 200、>3000 字 500），整段解析成本压回 O(n)。

## E-224：第 1 步分镜越权多写步骤导致与大纲错位（已解决）
- **现象**（0.4.65 体检发现）：模型无视「steps 只放第 1 步」返回 2~3 步且自造标题时照单全收，后续续写严格按大纲标题出题 → 相邻步骤内容重复或跳步。
- **解决**：第 1 步解析时除首步外只保留标题与大纲对应项一致的额外步骤，不一致的直接丢弃。

## E-225：播放器四处小体验问题（等待卡假启动/0 步不开播/首句 TTS 误报/恢复重讲）（已解决）
- **现象**（0.4.65 体检发现）：① 「正在思考下一步…」时点播放图标变暂停却无行可播；② 后台还在写分镜时进授课页，0 步使自动播放永不启动；③ 首句系统 TTS 只等 1.5 秒即误报「语音均不可用」；④ 暂停后恢复一律回到句首整句重讲。
- **解决**：① 等待卡时点播放直接置回等待态不再假启动；② 区分「0 步被动没播」与「用户主动暂停」（`userPaused`），分镜到达后自动开播；③ 系统 TTS 初始化等待放宽到 4 秒；④ 本句已完整写出时恢复播放不再重置 `typed/spokenCursor`，直接续播下一句。

## E-226：公式渲染四处小问题——scrollX 偏移残留、显式 $…$ 中文红码、下标 b 变 β、cot/sec/csc 图像消失（已解决）
- **现象**（0.4.65 体检发现）：① 公式 A 横向滑到中段后切到公式 B，B 停在 A 遗留偏移上「缺开头」；② `$当x=2$` 这类含中文的显式定界直接喂 KaTeX 渲染成红码；③ Unicode 无拉丁下标 b，此前映射成希腊 β 扭曲数学含义；④ `cot/sec/csc` 不在函数名表，含它们的函数题图像与数据卡整体静默消失。
- **解决**：① `ScrollState` 按 `html` 重建；② 新增 `hasPlainCjk`，显式定界含未包 `\text` 的中文时按普通文本输出；③ 移除 `b→ᵦ` 映射保留原字符；④ `MathExpression` 补齐 cot/sec/csc 求值（含零除保护）。

## E-227：换我来讲草稿被清空、滑块吞滚动与误改、重复参数名联动、OCR 大图 OOM、追问后强拉滚动（已解决）
- **现象**（0.4.65 体检发现）：① 换我来讲输入框以 `acceptedSteps.size/lastAttempt` 作 remember key，AI 异步返回时重建输入框清空草稿；② 参数滑块 `drag` 消费全方向手势，手指落在滑块上页面滚不动，且按下即误改参数；③ 模型输出重复参数名时两个滑块绑同一个值联动跳变；④ 48MP 原图解码峰值 60-70MB，OOM 被吞成「图片读取失败」；⑤ 提问后任意 `tutorBusy/tutorError` 变化强制滚到黑板底部。
- **解决**：① 草稿改常驻 `remember`（提交时手动清空）；② 滑块手势改为横向拖动调参、纵向不消费交给父级滚动、单击（未拖动）跳转；③ `params.distinctBy { name }` 去重；④ 题图解码上限收紧到 ~2048px 并在 OOM 时逐级加倍 `inSampleSize` 重试；⑤ 追问滚动效果复用用户拖动 5 秒暂停守卫。

## E-228：断点仅存内存——进程被杀后全链路重跑重复计费（已解决）
- **现象**（0.4.65 体检遗留）：`LectureCheckpoint` 纯内存对象，进程被杀 / 页面被系统回收后，重新讲同一道题要重新 OCR → 规范题 → 检索 → 备课，已完成阶段全部重新计费。
- **解决**（0.4.66）：`LectureCheckpoint` 新增 `copy()` 与 JSON 快照序列化（`toJson/restoreFrom`）；新增 `LectureCheckpointStore` 落盘（`filesDir/lecture_checkpoint/`，题图独立 jpg 避免单文件过大）；`LectureViewModel` 在读题确认、各阶段完成事件、讲题结束/失败时异步落盘，启动时恢复——整课已生成完直接回到授课页，部分完成则恢复题面供断点续跑；「重新出题/回到输入页」清空断点。修复 `android.util.Base64` 在 JVM 单测不可用的问题（Store 与测试统一改 `java.util.Base64`，minSdk 26 支持）。

## E-229：每段公式一个 WebView 实例——内存峰值高、滚动重建白屏（已解决）
- **现象**（0.4.65 体检遗留）：`LatexMathText` 每个实例 `new WebView()` 并各自加载 katex.min.js；多步课程同屏 10+ 个 WebView 同时存活，滚出 LazyColumn 即 destroy、滚回重新 load 白屏 + 字体重排。
- **解决**（0.4.66）：新增 `LatexWebViewPool` 共享池（上限 4）：`android.content.MutableContextWrapper` 创建、acquire 时重绑当前 context 并脱离旧父级、release 时 context 退回 application 再入池，超上限才 destroy；每次 factory 重新注册 webViewClient / JS Bridge，回调始终指向当前组合；`onDispose` 归还池而不是 destroy。

---

以下 E-230~E-236 为 0.4.67 全模块体检（AI 讲题之外）新发现，**均待解决**，按 P0 → P1 → P2 排序。

## E-230（P0）：上传资料无体积上限——大文件全量读入内存 OOM 崩溃（已解决，0.4.68）
- **现象**：`WorkspaceFileParser.readWithProgress`（WorkspaceFileParser.kt:348-382）用 `ByteArrayOutputStream` 把所选文件全量读入内存，无任何体积上限。上传入口的文件选择器接受任意类型，用户误选 1-2GB 视频时字节全进堆内存直接 OOM 崩溃；在线转换分支（parseOnline）同样先全量读再上传。
- **解决**（0.4.68）：companion 新增 `MAX_SOURCE_BYTES = 50MB`；`parse()` 在读入前用 `sizeOf` 预检（体积已知且超限直接返回「文件过大」）；`readWithProgress` 循环内补中途拦截（体积未知 sizeOf=-1 时也能在读超限时报错而不是 OOM）。
- **守则**：凡 `openInputStream` 全量读用户文件前，先查 `OpenableColumns.SIZE` 设防；体积查不到就在读循环里按累计量拦截。

## E-231（P1）：预算金额解析浮点截断——部分金额少记 1 分（已解决，0.4.68）
- **现象**：`BudgetCalc.parseYuanToCents`（BudgetCalc.kt:18）用 `(toDouble() * 100).toLong()` 截断。已数值验证：`"4.35"`→434（应 435）、`"2.05"`→204（应 205）、`"0.29"`→28（应 29）——二进制浮点表示略小于真值时 toLong() 向下截断，金额系统性少记 1 分。手动记账 / 账单导入 / AI 自然语言记账全部走这个入口。`BudgetCalcTest` 只覆盖 12.5/12.50/0.01/100 等恰好无损的样本，未暴露此缺陷。
- **解决**（0.4.68）：改为按字符串分段解析（正则已保证格式）：整数段 `toLongOrNull()*100` + 小数段（1 位 ×10、2 位直取），超 12 位整数判非法；`BudgetCalcTest` 新增 `parseYuanNoFloatTruncation` 回归用例（4.35/2.05/0.29/8.86/1686.01/0.1）。
- **守则**：金额一律不经浮点；「元转分」用字符串拆段或 BigDecimal。

## E-232（P1）：删除待办后 todospace 文件永久残留（已解决，0.4.68）
- **现象**：`WorkspaceDao.deleteSourcesForTodo`（WorkspaceEntities.kt:111）全工程**零调用方**。`TodoRepositoryImpl.remove/removeCycle` 只删 todo 行，`TodoViewModel.remove` 也无清理。删除待办后其 todospace 上传文件 / 照片笔记解析稿 / 引用副本（kind != summary）永久留在 workspace_docs，继续出现在「我的文件」、学科空间、知识索引与 AI 全局召回——既是数据堆积，也是脏数据串扰（已删待办的资料仍被其他对话召回）。
- **旁证（无需修）**：提醒闹钟清理由 `ReminderCoordinator` 差量取消兜底（进程内）+ BootReceiver 重建（重启后），闭环成立。
- **解决**（0.4.68）：`TodoRepositoryImpl.remove`（普通分支与循环轮次分支）与 `removeCycle` 在同一 Room 事务内调用 `database.workspaceDao().deleteSourcesForTodo(id)`，随待办清理其 todospace 文档（引用副本按拷贝语义一并删除）；summary 完成总结按设计保留全局可查。新增 `TodoRemovalCascadeTest` 2 项回归（普通删除清文件留总结、整组循环删除清每轮文件）。

## E-233（P2）：对话页流式输出强制拉回底部——用户回看被打断（待解决）
- **现象**：`ChatScreen.kt:515-528` 两个 LaunchedEffect 在 draft 每次增长时无条件 `scrollToEnd`。流式回答期间用户上滑回看历史消息会被持续拉回底部（AI 讲题页 0.4.64 已修同类问题：监听 `DragInteraction.Start` 暂停跟随 5 秒，对话页未同步）。
- **修法建议**：复用讲题页方案——`listState.interactionSource` 收集拖动事件，回看后 5 秒内暂停自动跟随。

## E-234（P2）：待办改标题后已排提醒仍播旧标题（待解决）
- **现象**：`ReminderCoordinator`（ReminderCoordinator.kt:47-63）只在 `triggerAt` 变化时重新排程；只改待办标题不动时间时，AlarmManager 里 PendingIntent 携带的仍是旧 title，闹钟触发时 `ReminderReceiver` 直接用 intent 里的 title 发通知——用户看到的是改名前的待办名。
- **修法建议**：diff 条件补上标题变化，或 Receiver 触发时按 todoId 查最新标题。

## E-235（P2）：备份恢复先清空照片目录，缺图备份产生裂图笔记（待解决）
- **现象**：`BackupManager` 恢复流程（BackupManager.kt:273-284）先 `photosDir.listFiles()?.forEach { it.delete() }` 清空照片目录再按 zip 写入。若备份 zip 缺某张照片（导出中断/换设备后照片目录不同），DB 里 NotePhoto 行恢复了但图片文件不存在 → 笔记页裂图，且旧照片已被清空无法回退。
- **修法建议**：恢复前校验 zip 照片与 DB 行完整性（缺失时提示「备份缺 N 张照片」），或改为逐张写入成功再清理旧文件的覆盖策略。

## E-236（P2）：金额显示用默认 Locale 格式化——逗号小数 locale 显示异常（待解决）
- **现象**：`BudgetCalc.centsToYuanDisplay`（BudgetCalc.kt:23）`"%.2f".format(cents / 100.0)` 使用默认 Locale；在逗号小数点的系统语言（fr/pt 等）下显示 `12,50`，与输入框只接受点号（parseYuanToCents 正则）口径不一致。
- **修法建议**：改 `String.format(Locale.CHINA, "%.2f", ...)`，与应用日期格式化口径一致。

## E-237（P1）：AI 讲题暂停后恢复播放，当前句整句重复朗读（已解决，0.4.69）
- **现象**：讲题中点暂停再点播放，正在朗读的句子从头重读一遍（整句重复），0.4.65 注释意图「本句写完不重讲」被暂停处理破坏。
- **根因**：暂停按钮处理（LectureBoard.kt）在暂停时执行 `spokenCursor = -1`——主循环 LaunchedEffect 恢复后看到 spokenCursor != cursor 就把本句重新发起朗读，与本句是否已写完无关。
- **解决**：暂停只 `narrator.stop()` 停声音、保留 `spokenCursor = cursor`；恢复时仅当 `typed < lineText.length`（半句）才 `typed=0; spokenCursor=-1` 回句首重讲，否则显式保持 `spokenCursor = cursor` 直接续播下一句。

## E-238（P1）：AI 讲题语音逐句堆积——同一句反复朗读 / 显示与语音错位（已解决，0.4.69）
- **现象**：长句朗读未完已推进到下一句时，系统 TTS 用 QUEUE_ADD 把新句排在旧句后继续读，队列越积越长；表现为语音反复读旧句、与字幕/板书推进不一致。
- **根因**：0.4.64 将 `LectureTts.speak` 改为 `QUEUE_ADD`（当时为保尾音），但 0.4.61 引入的 spokenCursor 守卫已保证同一句只会发起一次朗读，队列里永远只应有当前句，QUEUE_ADD 在重讲/快速推进等异常路径让旧句残留排队。
- **解决**：改回 `QUEUE_FLUSH`——新句发起时旧句立即出队，杜绝堆积。

## E-239（P1）：云端 TTS 与本地 TTS 同时出声，两路声音重叠（已解决，0.4.69）
- **现象**：上一句走系统 TTS 回退、下一句切换云端片段（或反之）时，新旧两路音频叠着播放出杂音。
- **根因**：主循环发起新句朗读前从不清理上一路引擎；`playClip` 只 stop MediaPlayer 不停系统 TTS，`system.speak` 也不停云端播放器。
- **解决**：主循环在 `spokenCursor != cursor` 分支最先调用 `narrator.stop()`（同时停云端播放器与系统队列）再合成/播放，保证同一时刻只有一个引擎出声；「先想一想」首句路径同理受 playClip 的 stopPlayer 保护。

## E-240（P2）：板书区被大段朗读文字稿占满，与字幕内容重复（已解决，0.4.69）
- **现象**：板书时间轴每行直接渲染 `cue.say`（朗读稿全文），板书区变成大段文字，核心步骤/公式被淹没，且与底部字幕完全重复。
- **解决**：`BoardLine` 增加 `board` 字段承载 cue.board 短板书；板书行只写短板书（无短板书的句子不上黑板），say 长文字稿退到字幕；新增全屏文字稿 Dialog（点字幕胶囊弹出，自动暂停/关闭自动恢复），短板书、target=line 批注与朗读稿逐句对应呈现；备课/续写 prompt 增加 cue.board（10–20 字、与 say 一一对应）输出说明。

## E-241（P0）：待办对话调用 AI 讲题后显示旧课、新题无法开讲（已解决，0.4.70）
- **现象**：在待办对话里让 AI 调用讲题（teach_problem）跳到讲题页后，页面展示的是上一次的旧课（READY 断点），新题没有开讲，用户感知为「待办 AI 没法调用讲题」。
- **根因**：`LectureViewModel.init → restoreCheckpoint()` 无条件恢复磁盘旧断点并直接置为 READY；`LectureScreen` 原先只在 `phase == INPUT` 时才 `run(新题)`，旧 READY 状态把新题挡掉了。
- **解决**：`LectureViewModel.startNewQuestion(text, subject, context, auto)`：若当前状态来自磁盘恢复，先取消任务、清空检查点/状态回到 INPUT，再在 auto 时用新题开跑；`LectureScreen` 对带入非空 `initialQuestion`（非 replayLesson）统一走该入口。

## E-242（P0）：跨待办引用原文可能被 4000 字预览截断 / emoji 长文跳读；源文档编辑后引用副本不同步（已解决，0.4.70）
- **现象**：跨待办空间引用进来的资料在部分场景下内容不完整或与源文档后续修改不一致，各模块（todospace 抽屉、我的文件、AI 上下文）看到的不是同一份内容。
- **根因**：① 引用拷贝与判重逻辑散落在 ChatScreen 界面层，用 4000 字预览内容兜底、按来源文案字符串判重；② `readFullContent` 与备份导出分段用 Kotlin `String.length`（UTF-16 单元）推进 SQLite `substr`（按码点计数）偏移，含 emoji 等增补字符时跳读/截断；③ 引用副本只是静态快照，源文档编辑后副本不更新。
- **解决**：Room v16 为 `workspace_docs` 增加 `refDocId`（MIGRATION_15_16 + 备份 DTO/Mapper 同步）；仓储新增 `copyReferenceToTodo`（整篇分段读全文、按 `refDocId` 判重、写入来源链接并返回 Ok/Duplicate/SourceMissing），ChatScreen 只负责展示结果；`editDocument` 后 `syncReferenceCopies` 把标题/正文/标签同步到所有引用副本；分段读取改按 `codePointCount` 推进；文件详情对话框展示「引用自」来源。

## E-243（P0）：默认厂商模型 API 请求失败，DeepSeek 系网关返回 HTTP 422 未触发降级（已解决，0.4.71）
- **现象**：配置 DeepSeek 等默认厂商后，智能管家 / 待办对话请求 AI 全部提示「这次没连上 AI，已切换本地模式」；真机日志：`http 422 body={"error":{"message":"Failed to deserialize the JSON body into the target type: tools[0].type: unknown variant \`web_search\`, expected \`function\` ..."}}`。
- **根因**：① 提供商开启「原生联网」时请求体带 `tools:[{type:"web_search"}]`，该网关不支持此字段且按 FastAPI/Rust 校验风格返回 **422**，而 `AiClient` 的自动降级只判断 `code == 400`，于是降级未触发直接失败；② json_schema / json_object / stream_options 被拒也只按 400 处理，且没有「完全不传 response_format」的兜底；③ 推理模型（deepseek-reasoner / R1 / o 系列）不支持 response_format 与 temperature，却仍按普通模型下发；④ Base URL 误粘 `/chat/completions` 时拼接会重复。
- **解决**：`AiVendorCompat` 统一识别参数被拒（400/422）、归一化 Base URL、识别推理模型；`AiClient` 流式与非流式都改为逐级降级链（tools → json_schema → json_object → 无 response_format → 去 stream_options）并记忆不支持项；推理模型主动省略 response_format / temperature / tools；补充 5 组单测。

## E-244（P0）：AI 讲题一次后，再让它讲题 / 读资料就「拉不起工具」（已解决，0.4.73）
- **现象**：用户在待办对话里让 AI 讲第 10/15 题，AI 回复「我先读文档确认第10题原题。」「第10题是定积分求面积的题，我开讲题页。」但讲题页没有打开、文档也没读；用户重复发同一句仍然只得到同类承诺，偶尔又能成功（截图 08:57 两次失败、09:08 成功）。
- **根因**：所谓「工具」是模型在正文里输出 [TOOL]{…} 行、由 App 解析执行。0.2.16 有「承诺句但无工具调用」的自动催促，但识别用的动词/名词表只覆盖「拉取待办/清单/明细/资料…」这类说法；`我先读文档确认第10题原题`（动词「读」、名词「文档/原题」）和 `我开讲题页`（讲题类承诺）都匹配不到，于是系统认为这是一条正常回复，回合直接结束，表现为「再也拉不起工具」。模型上下文里工具行的先例也在隐藏后丢失，越聊越难触发。
- **解决**：① 把承诺句识别抽成 `domain/chat/ToolPreambleDetector`（可单测）：补全动词（读/打开/调出/加载/载入/解析/翻看/翻开/翻出/确认/定位 等）与名词（文档/文件/原题/题目/试卷/原文/材料/课件/附件/图片），新增讲题承诺分支，reasoning 中也识别 teach_problem / read_document；② 整轮无任何工具调用时加确定性兜底：若回复是短承诺句（≤120 字、含讲题/讲解/读文档）且用户消息在问题目或要求讲题，系统直接打开 AI 讲题页（带该条用户消息）并留痕，不再空转；③ 自动续写提示补上 teach_problem 示例，降低模型再次「只说不做」。

## E-245（P1）：公式框内公式下半部分显示不全（已解决，0.4.73）
- **现象**：讲题板书「重点公式」框里，带大积分号 / 大根号的高公式底部被裁掉一截（截图 08:49、09:12）。
- **根因**：① CSS `.display{overflow-x:auto;overflow-y:hidden}` 会把超出行盒的高公式纵向裁掉；② 高度上报只用 `#content` 的 `getBoundingClientRect()`，最后一条公式的 7px margin 塌陷出父容器、取整误差也吃掉几像素，WebView 容器高度比实际内容矮；③ 公式框最小高度 72dp 偏紧。
- **解决**：`.display` 改 `overflow:visible`；`#content` 加 `padding-bottom:10px` 阻断 margin 塌陷；上报高度改取 `contentRect / scrollHeight / body.scrollHeight` 最大值并 +4px 余量；公式框最小高度 96dp、底部 padding 14dp。

## E-246（P1）：板书区域公式不渲染，直接露出 \frac 源码（已解决，0.4.73）
- **现象**：讲题板书正文出现 `\frac{1}{x\sqrt{4-x^2}}-\frac{1}{\sqrt{1+x^2}}`、`第一项：\dfrac{1}{x\sqrt{4-x^2}}`、`2x\cdot\dfrac{1}{x}=2` 等原始 LaTeX（截图 08:49、09:12）。
- **根因**：板书行（cue.board，逐句短板书）走的是纯文本 `PencilText`（Compose Text），完全没有 KaTeX 通道，模型在短板书里写 LaTeX 就只能原样显示；另外模型输出常带 `\left/\right` 不成对、`\displaystyle`、`\dfrac` 等，即使走 KaTeX 也可能解析失败后回落成源码。
- **解决**：① 板书行含 LaTeX（反斜杠或 `$` 定界）时改走 `LatexMathText`（KaTeX 渲染），并支持传入当前行强调色（`inkColor`）；② 新增 `LatexHtml.repairTex`：`\left/\right` 不成对时去掉、`\displaystyle`/`\!` 去除、`\dfrac`→`\frac`、括号不成对时截断；③ JS 端 KaTeX 渲染后若出现 `.katex-error`，先按修复版重试，仍失败则转成可读文本（`plainTex`：分式→(a)/(b)、`\sqrt{x}`→√(x)、常用符号→Unicode），保证板书永远不再出现反斜杠命令；④ 为控制 WebView 数量，只有「正在讲的这一步」板书行走 KaTeX，其余步骤用 MathPretty 转成可读文本。
