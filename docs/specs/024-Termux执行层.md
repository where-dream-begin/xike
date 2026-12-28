# 024-Termux 执行层

> 文档状态：已定稿 v1.0（2026-12-26）
> 前置依赖：000 v1.6（cmd_audit 表已注册、§9.0：024 权限 0 条 + queries com.termux）、021 v1.0（对话执行入口挂载点）、022 v1.0（CommandResult 事件）
> 本文档承接需求 #25；M12 迭代。**本规格 §3.2 F0 三级命令白名单为 F2 分级器与 F3 Prompt 的唯一权威定义。**

---

## 1. 目标与验收标准

- [ ] Termux 执行器：经 com.termux.RUN_COMMAND 意图执行命令并取回输出/耗时/成败；未安装 Termux → 明确错误态 termux_missing（引导安装，不崩溃）
- [ ] Manifest 追加 <queries><package android:name="com.termux"/></queries>（**不计权限**，000 §9.0 已登记）
- [ ] **F0 三级白名单**（§3.2）：低=自动执行；中=确认后执行；高=讲明危害+确认后执行；**硬黑名单永不执行**
- [ ] 未匹配任何低/中模式的命令一律判高（最小权限默认拒绝）
- [ ] AI 命令生成：自然语言 → {command, declaredRisk, reason} JSON；**实际风险 = max(声明, 分级器判定)**
- [ ] 对话执行入口：低→执行+回显；中/高→分级确认卡（高风险列危害清单）→ 执行 → 结果回显
- [ ] **F5 执行结果事件化**：每次执行写 cmd_audit + 发 StateEvent.CommandResult → 022 画像 constraints.deviceLimits（失败=环境约束信号）
- [ ] clean assembleDebug + testDebugUnitTest 全过（RiskClassifierTest ≥12、CommandPipelineTest ≥4）
- [ ] RiskClassifier 行覆盖率 ≥80%

## 2. 涉及文件清单

| # | 文件路径 | 属性 |
|---|---------|------|
| 1 | AndroidManifest.xml（+queries com.termux） | 修改（024 T1；§9.0 已登记） |
| 2 | data/repository/CmdAuditRepositories.kt | 新增 |
| 3 | domain/termux/RiskClassifier.kt（F0 权威实现）+ TermuxCommandExecutor.kt + TermuxAiAdvisor.kt | 新增 |
| 4 | domain/termux/CommandPipeline.kt（分级→确认→执行→回写编排） | 新增 |
| 5 | ui/screens/chat/CommandConfirmCard.kt（挂 021 ChatScreen） | 新增 |
| 6 | app/src/test/.../termux/RiskClassifierTest.kt、CommandPipelineTest.kt | 新增 |

不修改：000 §4.2、AppDatabase（020 T1 已含 cmd_audit 与 dao）。

## 3. 接口契约

### 3.1 TermuxCommandExecutor（T2）

```kotlin
data class ExecResult(val status: String,    // ok | failed | termux_missing | timeout | rejected
                      val output: String, val durationMs: Long, val error: String? = null)
class TermuxCommandExecutor(private val context: Context) {
    /** Intent(ACTION=com.termux.RUN_COMMAND)，extras：
     *  com.termux.RUN_COMMAND_PATH=bash、RUN_COMMAND_ARGUMENTS=["-c", command]、
     *  RUN_COMMAND_WORKDIR=家目录；超时 15s；读回 Stdout/ExitCode extras */
    suspend fun execute(command: String): ExecResult
    fun isTermuxInstalled(): Boolean   // 经 <queries> 可见性解析
}
```

### 3.2 F0 三级命令白名单（**RiskClassifier 权威表；F3 Prompt 必须原文引用本节**）

```
低风险-自动执行（0）：
  ^am start\s                 打开应用（仅 start，不含 force-stop/root）
  ^am broadcast\s             仅白名单 action（com.tomato.clock.* 自家 action）
  ^termux-toast\s             通知提示
  ^(cat|head|tail|ls)\s       仅只读，且路径限定 /sdcard/Documents/ 等外部公共目录
中风险-确认后执行（1）：
  ^(cp|mv|mkdir|echo|tee)\s.*>\s*/sdcard/    写非沙盒目录/本地配置
  ^settings get\s             读系统设置
高风险-讲明危害后确认（2）：
  ^(rm|rmdir|dd|mkfs)\s、^sudo\s、^su\s
  ^(curl|wget|nc|ftp|ssh)\s  网络请求（AI API 由应用内 AiClient 完成，不经 Termux）
  ^settings (put|delete)\s、^pm (install|uninstall|disable)\s   改系统/应用状态
  其余一切未匹配命令（默认拒绝）
硬黑名单-永不执行（status=rejected，不弹确认）：
  ^rm\s+-[rfs]*\s+/(\s|$)、^rm\s+-rf\s+~、^mkfs、^dd\s+of=/dev/
  命令中含 分号 ;、&&、| 管道、反引号 `、$(  任一 → 判注入拼接，直接拒绝
  eval / exec / source 的任意调用
```

RiskClassifier.classify(command): Int 返回 0/1/2；硬黑名单返回 -1。**注入字符检测优先于一切分级**。

### 3.3 TermuxAiAdvisor（T4，F3）

```kotlin
class TermuxAiAdvisor(private val aiClient: AiClient) {
    /** 中文 system prompt 内嵌 §3.2 全表原文 + 输出 JSON {"command","declaredRisk","reason"}；jsonMode */
    suspend fun plan(userIntent: String): AiResult<PlannedCommand>
    // 校验：command 非空、无注入字符、declaredRisk∈0..2 → actualRisk = max(declaredRisk, classify(command))
}
data class PlannedCommand(val command: String, val declaredRisk: Int,
                          val reason: String, val actualRisk: Int)
```

**失败回退（000 §3.4）**：AI 不可用/失败 → 不生成命令，回退本地意图模板：仅支持「打开<应用名>」（查已安装→am start）与「提醒<文本>」（termux-toast），其余意图提示暂不可用。

### 3.4 CommandPipeline（T5 编排）

```kotlin
class CommandPipeline(private val executor: TermuxCommandExecutor,
                      private val audit: CmdAuditRepository,
                      private val stateUpdater: StateUpdater) {
    sealed interface Decision {
        data object AutoRun : Decision                                   // 低
        data class NeedConfirm(val risk: Int, val hazards: List<String>) : Decision  // 中/高
        data object Rejected : Decision                                 // 硬黑名单
    }
    fun decide(command: String): Decision
    suspend fun runConfirmed(command: String, risk: Int): ExecResult
        // 计时 → execute → audit.record → stateUpdater.onEvent(CommandResult) → 返回回显文本
}
```

对话入口（021 ChatScreen 增量 patch）：PlannedCommand → decide → AutoRun 直接 runConfirmed 回显；NeedConfirm → CommandConfirmCard（中=普通确认；高=危害清单+红色二次确认）；Rejected → 回显「该命令被安全策略拒绝」。

## 4. 数据结构

写 cmd_audit（000 §4.2 v1.6，**不入备份**）；无新 key/表（queries 非权限）。

> 实施勘误（E-065，000 v1.7）：Termux 0.118.3 的 RunCommandService 由 `com.termux.permission.RUN_COMMAND`（dangerous，Termux 定义）保护，调用方必须声明并在运行时授予；Manifest 追加该权限（000 §9.0 第 10 条），ChatScreen 首次执行前运行时申请，Termux 侧需 `allow-external-apps=true`。

## 5. 依赖与版本号

无 toml 新增；Intent 常量见 §3.1（com.termux.RUN_COMMAND 家族）。

## 6. 任务拆解

| 任务 | 文件（≤3） | 验证 |
|------|-----------|------|
| T1 Manifest queries | ① AndroidManifest.xml | :app:processDebugMainManifest |
| T2 Executor+AuditRepo | ① TermuxCommandExecutor.kt ② CmdAuditRepositories.kt | :app:compileDebugKotlin |
| T3 RiskClassifier（F0） | ① RiskClassifier.kt | 同上 |
| T4 TermuxAiAdvisor | ① TermuxAiAdvisor.kt | 同上 |
| T5 Pipeline+确认卡接线 | ① CommandPipeline.kt ② CommandConfirmCard.kt ③ ChatScreen 小 patch | :app:assembleDebug |
| T6 单测 | ① RiskClassifierTest ≥12 ② CommandPipelineTest ≥4 | testDebugUnitTest |

依赖：T1→T2→T3→T4→T5→T6。

## 7. 验收步骤

```powershell
.\gradlew.bat clean assembleDebug
.\gradlew.bat testDebugUnitTest
```

人工（M12）：无 Termux→termux_missing 提示；「打开XX」→低风险自动执行回显；「写文件到sdcard」→中风险确认；「删除…」→高风险危害清单；硬黑名单直接拒绝；执行失败后 022 画像 deviceLimits 出现信号；审计可见。
文档义务：version.md 追加 M12（024）；错误记入 mistake.md。

## 8. 禁止清单

- 不许绕过 RiskClassifier 执行；不许未匹配命令默认低/中风险；不许执行硬黑名单
- 不许申请 QUERY_ALL_PACKAGES；不许把 AI API Key 交给 Termux；不许在专注中自动执行命令
- 不许 cmd_audit 入备份；F5 事件不记录输出全文中的敏感数据（只记成败/耗时/命令）
- 000 §8/§9 全局禁令继续生效
