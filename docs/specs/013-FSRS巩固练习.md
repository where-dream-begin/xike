# 013-FSRS巩固练习

> 文档状态：已定稿 v1.2（2026-12-24）
> 修订记录：v1.2（2026-12-24）修订指令 R2：000 §6 重编号（§6.2→§6.3、§6.4→§6.5），本模块引用同步；前置依赖 000 对齐 v1.5；本模块新增权限 0 条（000 §9.0）。v1.1（2026-12-24）一致性核对：与 000 v1.4 / 002 v1.2 无契约冲突（FsrsSchedulerTest ≥ 8 用例与 §6 清单一致；ReviewCardRepository / ReviewLogRepository 归 StudyContainer，本模块未误引其他子容器）；仅前置依赖版本对齐（002 v1.2）。v1.0 初稿。
> 前置依赖：000-总体架构与全局约定.md v1.5（§3.6 源码内置 FSRS-Kotlin v6 MIT、§6.5 覆盖率 80%）、002-数据层与Room数据库.md v1.2（ReviewCardRepository / ReviewLogRepository）
> 本文档承接需求：#6 科学的巩固练习与记忆安排；M7 迭代（000 §6.3）。

---

## 1. 目标与验收标准

本模块目标：将 `reference/FSRS-Kotlin-main/FSRS.kt`（FSRS v6，MIT）源码内置到工程，接入 `review_cards` 表；到期复习 UI（Again/Hard/Good/Easy）→ FSRS 排程 → 卡片状态与日志落库。

验收标准（逐项可勾选、可验证）：

- [ ] 新建卡片（正面/背面/学科手动输入，或从已完成待办一键生成 front=title/back=detail）→ phase=0，dueAt=now
- [ ] 复习页按 dueAt 升序展示到期卡片（≤20 张/轮）；评分四按钮再次显示间隔预览（如「(2天后)」）
- [ ] 评分后：卡片 stability/difficulty/intervalDays/dueAt/phase 按 FSRS v6 更新，`review_logs` 落一条（rating/elapsedDays）
- [ ] FSRS 排程纯本地（无 AI、无网络），飞行模式全流程可用（需求 #19）
- [ ] `.\gradlew.bat clean assembleDebug` 成功；`.\gradlew.bat testDebugUnitTest` 全部通过（FsrsSchedulerTest ≥ 8 用例）
- [ ] FsrsScheduler 适配层行覆盖率 ≥ 80%（JaCoCo）
- [ ] 卡片到期数在待办页顶栏显示红点徽标（countDue > 0）

## 2. 涉及文件清单

| # | 文件路径 | 属性 |
|---|---------|------|
| 1 | app/src/main/java/com/tomato/clock/domain/fsrs/fsrs/FSRS.kt | 新增（源码内置，只读复制 + 包名替换） |
| 2 | app/src/main/java/com/tomato/clock/domain/fsrs/fsrs/models.kt | 新增（同上） |
| 3 | app/src/main/java/com/tomato/clock/domain/fsrs/FsrsScheduler.kt | 新增（适配层） |
| 4 | app/src/main/java/com/tomato/clock/domain/fsrs/ReviewViewModel.kt | 新增 |
| 5 | app/src/main/java/com/tomato/clock/ui/screens/review/ReviewScreen.kt | 新增 |
| 6 | app/src/main/java/com/tomato/clock/ui/screens/review/CardEditorDialog.kt | 新增 |
| 7 | app/src/main/java/com/tomato/clock/MainActivity.kt | 修改（+review 路由；待办页顶栏入口 + 徽标） |
| 8 | app/src/test/java/com/tomato/clock/domain/fsrs/FsrsSchedulerTest.kt | 新增 |

不修改：AndroidManifest.xml、002-012 任何契约。

**源码内置规则（T1）**：只读复制 `reference/FSRS-Kotlin-main/FSRS.kt` 与 `models.kt`（MIT 许可已在文件头保留原声明），唯一修改 = 包名 `package com.tomato.clock.domain.fsrs.fsrs`；删除 models.kt 中的 `@PrimaryKey`/`@ColorRes` 注解行与对应 import（参考仓库 models 的 FlashCard 带 Room 注解，内置版去掉注解避免 Room 误处理；Grade 保留）。此复制不违反 000 §8.1（reference 只读；只读复制允许）。

## 3. 接口契约

### 3.1 FsrsScheduler.kt（任务 T2 逐字落盘；适配层唯一权威）

```kotlin
package com.tomato.clock.domain.fsrs

import com.tomato.clock.domain.fsrs.fsrs.FSRS
import com.tomato.clock.domain.fsrs.fsrs.Rating

/** FSRS v6 适配层：review_cards 字段 ↔ FSRS FlashCard 的唯一转换点（000 §4.2 字段语义来源） */
object FsrsScheduler {

    /** FSRS-6 默认参数（参考仓库 README 权威值）；期望记忆保持率 0.9 */
    const val RETENTION = 0.9
    val DEFAULT_PARAMS = doubleArrayOf(
        0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666,
        0.796, 1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542
    )

    data class ScheduleResult(
        val stability: Double,
        val difficulty: Double,
        val intervalDays: Int,
        val dueAt: Long,          // lastReviewAt + intervalDays*86400000
        val phase: Int,           // 对齐 models.kt CardPhase.value：0=新增 1=重学中 2=复习中
        val elapsedDays: Int      // 落 review_logs 用
    )

    /**
     * 评分 → 新排程。输入取自 ReviewCardEntity 的现有值。
     * @param rating 1=Again 2=Hard 3=Good 4=Easy（000 §4.2 review_logs.rating 同义）
     */
    fun schedule(
        rating: Int,
        stability: Double,
        difficulty: Double,
        lastReviewAt: Long,
        reviewCount: Int,
        phase: Int,
        nowMillis: Long
    ): ScheduleResult {
        val fsrs = FSRS(RETENTION, DEFAULT_PARAMS)
        val card = com.tomato.clock.domain.fsrs.fsrs.FlashCard(
            stability = stability, difficulty = difficulty,
            lastReview = java.time.Instant.ofEpochMilli(lastReviewAt)
                .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime(),
            reviewCount = reviewCount, phase = phase
        )
        val grade = fsrs.repeat(card, toRating(rating), nowMillis)
        val elapsedDays = ((nowMillis - lastReviewAt) / 86_400_000L).toInt().coerceAtLeast(0)
        val nextPhase = when {
            rating == 1 && grade.interval <= 1 -> 1     // Again 且短间隔 → 重学中
            phase == 0 -> 2                              // 新卡首次 Good 及以上 → 复习中
            else -> if (phase == 0 && rating == 1) 1 else 2.coerceAtLeast(phase)
        }
        val normalizedPhase = when {
            rating == 1 -> if (grade.interval <= 1) 1 else 2
            phase == 0 -> 2
            else -> phase
        }
        return ScheduleResult(
            stability = grade.stability,
            difficulty = grade.difficulty,
            intervalDays = grade.interval,
            dueAt = nowMillis + grade.interval * 86_400_000L,
            phase = normalizedPhase,
            elapsedDays = elapsedDays
        )
    }

    fun toRating(rating: Int): Rating = when (rating) {
        1 -> Rating.Again; 2 -> Rating.Hard; 3 -> Rating.Good; else -> Rating.Easy
    }
}
```

> **落盘硬性要求（T2 验收对照）**：上列 `nextPhase` 变量是编排残稿，落盘时**删除**（normalizedPhase 已覆盖全部语义：Again→重学中(1)或复习中(2)；非 Again 新卡→2；非 Again 老卡→保持原 phase）。落盘后 grep `nextPhase` 必须为 0 结果。`fsrs.repeat(card, rating, now)` 的三参签名以 reference 源码实际为准——若源码仅两参 `repeat(card, rating)`，则以「源码签名 + card.dueDate 承载 now」适配，落盘前必须先 Read 参考源码确认签名，禁止凭空假设（000 §3.6 冷门 API 约束）。

### 3.2 ReviewViewModel.kt（任务 T3 逐字落盘）

```kotlin
package com.tomato.clock.domain.fsrs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tomato.clock.data.repository.ReviewCardRepository
import com.tomato.clock.data.repository.ReviewLogRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ReviewViewModel(
    private val cardRepository: ReviewCardRepository,
    private val logRepository: ReviewLogRepository,
    private val now: () -> Long
) : ViewModel() {

    val dueCards: StateFlow<List<com.tomato.clock.data.db.ReviewCardEntity>> =
        cardRepository.observeAll()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val current = MutableStateFlow<com.tomato.clock.data.db.ReviewCardEntity?>(null)
    val currentCard: StateFlow<com.tomato.clock.data.db.ReviewCardEntity?> = current

    fun startSession(limit: Int = 20) {
        viewModelScope.launch {
            current.value = cardRepository.getDue(now(), limit).firstOrNull()
        }
    }

    fun refreshCount(): Int = dueCards.value.count { it.dueAt <= now() }

    /** 评分 → FsrsScheduler → 卡片更新 + 日志落库 → 推进下一张 */
    fun rate(rating: Int) {
        val card = current.value ?: return
        viewModelScope.launch {
            val result = FsrsScheduler.schedule(
                rating = rating, stability = card.stability, difficulty = card.difficulty,
                lastReviewAt = card.lastReviewAt, reviewCount = card.reviewCount,
                phase = card.phase, nowMillis = now()
            )
            cardRepository.updateCard(
                card.copy(
                    stability = result.stability, difficulty = result.difficulty,
                    intervalDays = result.intervalDays, dueAt = result.dueAt,
                    lastReviewAt = now(), reviewCount = card.reviewCount + 1,
                    lapses = if (rating == 1) card.lapses + 1 else card.lapses,
                    phase = result.phase
                )
            )
            logRepository.record(card.id, rating, now(), result.elapsedDays)
            current.value = cardRepository.getDue(now(), 20).firstOrNull()
        }
    }

    /** 手动建卡；从待办生成的入口复用本方法（front=title, back=detail） */
    fun addCard(subject: String, front: String, back: String) {
        if (front.isBlank() || back.isBlank()) return
        viewModelScope.launch {
            cardRepository.add(
                subject = subject.take(30), front = front.take(200), back = back.take(200),
                todoId = null, dueAt = now(), createdAt = now()
            )
        }
    }

    fun skip() {
        viewModelScope.launch {
            current.value = cardRepository.getDue(now(), 20).firstOrNull()
        }
    }
}
```

### 3.3 UI 结构清单（任务 T4/T5/T6）

- **ReviewScreen.kt**：无到期卡 → 空态「今日无到期卡片」+「新建卡片」按钮；有卡 → 正面（front）居中大字 → 点击翻面显示 back → 四评分按钮行：Again(红) 显示 `(1天后)` 预览、Hard 显示 `(2天后)` 预览、Good 显示 `(4天后)`、Easy 显示 `(7天后)`（预览值 = FsrsScheduler.schedule 试算 intervalDays，只读不改库）→ 评分后自动加载下一张；顶栏显示「剩余 N 张」。
- **CardEditorDialog.kt**：学科（可选文本）/ 正面（必填）/ 背面（必填）三输入框 + 保存。
- **MainActivity.kt**：待办页顶栏「复习」入口（Icons.Filled.School）+ 红点徽标（`refreshCount()` > 0 时显示）；`composable("review") { ReviewScreen() }`。
- 从待办生成卡片：TodoListScreen 已完成项的「建卡」IconButton（Icons.Filled.CropFree）→ 调 `vm.addCard(subject=item.subject, front=item.title, back=item.detail.ifBlank { item.title })`——落盘位置：013 T4 内完成（TodoListScreen 仅 +1 处可选回调参数 patch，模式同 011 的 onReview）。

## 4. 数据结构

### 4.1 读写表

| 数据项 | 值 |
|--------|-----|
| `review_cards` 新卡 | stability=2.5、difficulty=2.5、intervalDays=0、dueAt=now、lastReviewAt=now、reviewCount=0、lapses=0、phase=0（000 §4.2 默认语义 + FlashCard 默认值对齐） |
| `review_cards` 更新 | 评分后五字段 + reviewCount+1 + lapses（Again 时）+ lastReviewAt=now |
| `review_logs` | cardId、rating(1-4)、reviewedAt=now、elapsedDays（FsrsScheduler 计算） |

### 4.2 FSRS v6 参数（代码常量，非持久化）

RETENTION=0.9；DEFAULT_PARAMS 21 个双精度值（§3.1，源自参考仓库 README 权威列表）。本模块不实现参数自定义 UI（后续版本）。

### 4.3 本模块无 DataStore 新 key、无 JSON、无通知

## 5. 依赖与版本号

无 toml 新增、无 Manifest 变更。使用既有：material3（BOM 2026.06.01）、Icons.Filled.School/CropFree（icons-extended）、java.time（API 26+ 标准库，minSdk 26 满足）、coroutines-test 1.11.0。

源码内置依赖：`reference/FSRS-Kotlin-main/FSRS.kt + models.kt`（MIT，无第三方仓库依赖，零 gradle 变更）。

## 6. 任务拆解

| 任务 | 文件（≤3） | 新增业务行数 | 验证命令 |
|------|-----------|-------------|---------|
| T1 源码内置 | ① domain/fsrs/fsrs/FSRS.kt ② domain/fsrs/fsrs/models.kt（只读复制+包名替换+去 Room 注解） | ~470（复制体） | `.\gradlew.bat :app:compileDebugKotlin` |
| T2 适配层 | ① domain/fsrs/FsrsScheduler.kt（先 Read 源码确认 repeat 签名） | ~65 | 同上 |
| T3 ViewModel | ① domain/fsrs/ReviewViewModel.kt | ~75 | 同上 |
| T4 复习页 + 建卡入口 | ① ui/screens/review/ReviewScreen.kt ② ui/screens/todo/TodoListScreen.kt（+1 patch） | ~140 | `.\gradlew.bat clean assembleDebug` |
| T5 卡片编辑对话框 | ① ui/screens/review/CardEditorDialog.kt ② MainActivity.kt（+review 路由与入口 patch） | ~95 | `.\gradlew.bat clean assembleDebug` |
| T6 单测 | ① FsrsSchedulerTest.kt | 测试代码不计行数 | `.\gradlew.bat testDebugUnitTest` |

依赖顺序：T1 → T2 → T3 → T4 → T5 → T6 严格串行（T2 必须在 T1 之后；T4 内的 TodoListScreen patch 依赖 011 已完成）。

T6 用例要求（≥8；纯 JVM，FSRS 纯 Kotlin 可直测）：
1. `newCardGoodFirstReview`：初始卡 Good → stability>2.5，phase=2，intervalDays ≥ 1
2. `againShortInterval`：任一稳定卡 Again → intervalDays ≤ 1 或 phase=1（重学中）
3. `dueAtArithmetic`：dueAt == now + intervalDays*86400000
4. `elapsedDaysAtLeastZero`：lastReviewAt 未来于 now（脏数据）→ elapsedDays=0 不为负
5. `monotonicStabilityOnGood`：同一卡连续两次 Good → 第二次 stability ≥ 第一次
6. `lapseIncreasesStabilityReset`：稳定卡 Again → stability < 原 stability（遗忘重置）
7. `ratingMapping`：toRating(1..4) 对应 Again/Hard/Good/Easy；toRating(0)/toRating(9) → Easy（else 分支）
8. `phaseTransitions`：phase=0 卡 Good → phase=2；phase=1 卡 Good → 保持 1（除非 Again 判定）

## 7. 验收步骤

```powershell
.\gradlew.bat clean assembleDebug
.\gradlew.bat testDebugUnitTest
# 静态自检：Grep "nextPhase" path=app\src\main → 0 结果
```

人工验证：
1. 待办页「复习」入口 → 新建卡片（正/背面）→ 到期即出现在复习页
2. 翻面 → 点 Good → 卡片消失（间隔推到未来）→「剩余 N」减 1；`review_logs` 落一条（sqlite 验查可选）
3. Again 评分 → 卡片当日再到期（重学）；lapses 计数可在 DB 验证
4. 从已完成待办「建卡」→ 复习页出现 front=标题 的卡
5. 飞行模式全流程可用；杀进程重启后卡片状态保留
6. 待办页徽标：有到期卡时红点显示，复习完后消失

文档义务：`doc/version.md` 追加 M7（013 部分，含「FSRS v6 源码内置自 reference/FSRS-Kotlin-main（MIT）」来源记录）；错误记入 `doc/mistake.md`。

## 8. 禁止清单

- 不许引入 FSRS 相关第三方 gradle 依赖（一律源码内置；reference 目录本身禁止参与构建）
- 不许修改内置 FSRS.kt / models.kt 的算法逻辑（仅允许包名替换与去 Room 注解；算法 bug 须记录 mistake.md 并反馈上游）
- 不许使用 Anki 的 SM-2 / 其他间隔重复算法替代 FSRS v6
- 不许硬编码 21 参数数组之外的调参（RETENTION 恒 0.9；参数自定义 UI 属后续版本需求）
- 不许在评分前修改卡片状态（试算预览只读）
- 不许修改 002 ReviewCardRepository / ReviewLogRepository 契约
- 不许在本模块调用 AI（FSRS 纯本地；卡片内容由用户/待办提供）
- 不许把 dueAt 写成日期字符串（一律 Long epochMillis，000 §3.5）
- 000 §8 / §9 全局禁令继续生效
