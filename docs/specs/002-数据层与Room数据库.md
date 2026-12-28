# 002-数据层与Room数据库

> 文档状态：已定稿 v1.2（2026-12-24）
> 修订记录：v1.2（2026-12-24）一致性修订：§3.2/§3.3/§3.4 标题中的任务编号与 §6 任务表对齐（§3.2 T12-T15→T11-T14、§3.3 T10→T15、§3.4 T11→T10）；§2 文件清单补 T17 新建的 3 个子容器文件（PomodoroContainer.kt / StudyContainer.kt / BudgetContainer.kt）。v1.1（2026-12-24）修订指令 R1：§7.3 schema 抽查口径修正（唯一索引查 indices 数组而非表级 createSql）；§8 AppDatabase.version 冻结措辞改为与 000 §4.1 迁移铁律对齐；§3.1/§3.2 closeStale / closeStaleSessions 改为无参（endedAt 由 SQL 固定为 startedAt）；§6 新增 T17 功能域子容器拆分任务。v1.0 初稿。
> 前置依赖：000-总体架构与全局约定.md（实体定义以 000 §4.2 为唯一权威源）、001-项目骨架与构建配置.md（toml 已含本模块全部依赖条目）
> 本文档承接需求：为 M1-M11 全部迭代提供持久化能力（需求 #1/#3/#4/#5/#6/#7/#9/#10/#12 的数据底座）。

---

## 1. 目标与验收标准

本模块目标：启用 Room（KSP2 注解处理），落盘 000 §4.2 的 10 张实体表、9 个 DAO、9 个 Repository，完成手动 DI 装配，并提供 DAO 级单测。

验收标准（逐项可勾选、可验证）：

- [ ] T1 完成后 `.\gradlew.bat :app:tasks` 配置期无报错
- [ ] T9 完成后 `.\gradlew.bat clean assembleDebug` 成功
- [ ] T9 完成后 `app\schemas\com.tomato.clock.data.db.AppDatabase\1.json` 存在，且其中 `todos` 表含列 `sortWeight`、`study_reports` 表含唯一索引 `date`（人工抽查）
- [ ] T16 完成后 `.\gradlew.bat testDebugUnitTest` 全部通过（≥ 9 个 DAO/Repository 用例）
- [ ] `di/AppContainer.kt` 行数 ≤ 200（000 §3.2 红线）
- [ ] T17 完成后三个子容器（PomodoroContainer / StudyContainer / BudgetContainer）各 ≤ 100 行
- [ ] Repository 全部方法为 suspend 或返回 Flow；`ui` 包不存在对 `data.db.*` 的直接 import（全库 grep 验证：`Grep pattern="data\.db" path="app\src\main\java\com\tomato\clock\ui"` 无结果）
- [ ] 全代码库搜不到 `fallbackToDestructiveMigration` 字符串

## 2. 涉及文件清单

| # | 文件路径 | 属性 |
|---|---------|------|
| 1 | app/build.gradle.kts | 修改 |
| 2 | app/src/main/java/com/tomato/clock/data/db/TodoEntities.kt | 新增（TodoEntity、PomodoroSessionEntity、SleepLogEntity、WhitelistAppEntity） |
| 3 | app/src/main/java/com/tomato/clock/data/db/StudyEntities.kt | 新增（NotePhotoEntity、ReviewCardEntity、ReviewLogEntity） |
| 4 | app/src/main/java/com/tomato/clock/data/db/BudgetEntities.kt | 新增（BudgetEntryEntity、BudgetPlanEntity、StudyReportEntity） |
| 5 | app/src/main/java/com/tomato/clock/data/db/TodoDao.kt | 新增 |
| 6 | app/src/main/java/com/tomato/clock/data/db/PomodoroSleepWhitelistDao.kt | 新增（PomodoroDao、SleepDao、WhitelistDao） |
| 7 | app/src/main/java/com/tomato/clock/data/db/StudyDao.kt | 新增（NotePhotoDao、ReviewCardDao、ReviewLogDao） |
| 8 | app/src/main/java/com/tomato/clock/data/db/BudgetReportDao.kt | 新增（BudgetDao、StudyReportDao） |
| 9 | app/src/main/java/com/tomato/clock/data/db/AppDatabase.kt | 新增 |
| 10 | app/src/main/java/com/tomato/clock/di/AppContainer.kt | 新增 |
| 11 | app/src/main/java/com/tomato/clock/TomatoApplication.kt | 修改 |
| 12 | app/src/main/java/com/tomato/clock/data/repository/TodoRepository.kt | 新增 |
| 13 | app/src/main/java/com/tomato/clock/data/repository/SessionSleepWhitelistRepositories.kt | 新增（PomodoroRepository、SleepRepository、WhitelistRepository） |
| 14 | app/src/main/java/com/tomato/clock/data/repository/StudyRepositories.kt | 新增（NotePhotoRepository、ReviewCardRepository、ReviewLogRepository、StudyReportRepository） |
| 15 | app/src/main/java/com/tomato/clock/data/repository/BudgetReportRepositories.kt | 新增（BudgetRepository） |
| 16 | app/src/test/java/com/tomato/clock/data/db/TodoDaoTest.kt | 新增 |
| 17 | app/src/test/java/com/tomato/clock/data/db/BudgetReportDaoTest.kt | 新增 |
| 18 | app/src/main/java/com/tomato/clock/di/PomodoroContainer.kt | 新增（T17 子容器：todoRepository / pomodoroRepository / sleepRepository） |
| 19 | app/src/main/java/com/tomato/clock/di/StudyContainer.kt | 新增（T17 子容器：notePhotoRepository / reviewCardRepository / reviewLogRepository / studyReportRepository） |
| 20 | app/src/main/java/com/tomato/clock/di/BudgetContainer.kt | 新增（T17 子容器：budgetRepository / whitelistRepository） |

## 3. 接口契约

### 3.1 DAO 完整签名（任务 T5-T8 逐字落盘）

```kotlin
package com.tomato.clock.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TodoDao {
    /** 主列表：AI 权重降序 → 优先级升序 → 有时间的排前 → 时间升序 */
    @Query("SELECT * FROM todos ORDER BY sortWeight DESC, priority ASC, startTime IS NULL ASC, startTime ASC")
    fun observeAll(): Flow<List<TodoEntity>>

    @Query("SELECT * FROM todos WHERE id = :id")
    suspend fun getById(id: Long): TodoEntity?

    @Query("SELECT * FROM todos WHERE status = :status")
    suspend fun getByStatus(status: Int): List<TodoEntity>

    @Query("SELECT * FROM todos WHERE completedAt >= :dayStart AND completedAt < :dayEnd")
    suspend fun getByCompletedRange(dayStart: Long, dayEnd: Long): List<TodoEntity>

    /** 将已过截止点的未完成待办标记为过期，返回受影响行数 */
    @Query("UPDATE todos SET status = 4, updatedAt = :now WHERE status = 0 AND startTime IS NOT NULL AND startTime + estimatedMinutes * 60000 <= :now")
    suspend fun markExpired(now: Long): Int

    @Insert
    suspend fun insert(todo: TodoEntity): Long

    @Update
    suspend fun update(todo: TodoEntity)

    @Query("UPDATE todos SET status = :status, completedAt = :completedAt, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateStatus(id: Long, status: Int, completedAt: Long?, updatedAt: Long)

    @Query("UPDATE todos SET sortWeight = :sortWeight, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateSortWeight(id: Long, sortWeight: Double, updatedAt: Long)

    @Query("DELETE FROM todos WHERE id = :id")
    suspend fun deleteById(id: Long)
}
```

```kotlin
package com.tomato.clock.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface PomodoroDao {
    @Query("SELECT * FROM pomodoro_sessions ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<PomodoroSessionEntity>>

    @Query("SELECT * FROM pomodoro_sessions WHERE startedAt >= :dayStart AND startedAt < :dayEnd")
    fun observeByRange(dayStart: Long, dayEnd: Long): Flow<List<PomodoroSessionEntity>>

    @Query("SELECT * FROM pomodoro_sessions WHERE id = :id")
    suspend fun getById(id: Long): PomodoroSessionEntity?

    @Query("SELECT * FROM pomodoro_sessions WHERE endedAt IS NULL LIMIT 1")
    suspend fun getOngoing(): PomodoroSessionEntity?

    @Insert
    suspend fun insert(session: PomodoroSessionEntity): Long

    @Update
    suspend fun update(session: PomodoroSessionEntity)

    /** 进程被杀后的脏数据清理：endedAt 固定为 startedAt（真实专注截止点），杜绝误传当前时间导致统计失真 */
    @Query("UPDATE pomodoro_sessions SET completed = 0, endedAt = startedAt WHERE endedAt IS NULL")
    suspend fun closeStale()
}

@Dao
interface SleepDao {
    @Insert
    suspend fun insert(log: SleepLogEntity): Long

    @Update
    suspend fun update(log: SleepLogEntity)

    @Query("SELECT * FROM sleep_logs WHERE id = :id")
    suspend fun getById(id: Long): SleepLogEntity?

    @Query("SELECT * FROM sleep_logs WHERE wakeAt IS NULL ORDER BY sleepAt DESC LIMIT 1")
    suspend fun getOpen(): SleepLogEntity?

    @Query("SELECT * FROM sleep_logs ORDER BY sleepAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<SleepLogEntity>>
}

@Dao
interface WhitelistDao {
    @Upsert
    suspend fun upsert(app: WhitelistAppEntity)

    @Query("SELECT * FROM whitelist_apps ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<WhitelistAppEntity>>

    @Query("SELECT * FROM whitelist_apps")
    suspend fun getAll(): List<WhitelistAppEntity>

    @Query("SELECT * FROM whitelist_apps WHERE packageName = :packageName")
    suspend fun getByPackage(packageName: String): WhitelistAppEntity?

    @Query("DELETE FROM whitelist_apps WHERE packageName = :packageName")
    suspend fun deleteByPackage(packageName: String)
}
```

```kotlin
package com.tomato.clock.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface NotePhotoDao {
    @Insert
    suspend fun insert(photo: NotePhotoEntity): Long

    @Query("SELECT * FROM note_photos WHERE id = :id")
    suspend fun getById(id: Long): NotePhotoEntity?

    @Query("SELECT * FROM note_photos ORDER BY takenAt DESC")
    fun observeAll(): Flow<List<NotePhotoEntity>>

    @Query("SELECT * FROM note_photos WHERE takenAt >= :dayStart AND takenAt < :dayEnd")
    suspend fun getByRange(dayStart: Long, dayEnd: Long): List<NotePhotoEntity>

    @Query("UPDATE note_photos SET aiAnalysis = :aiAnalysis WHERE id = :id")
    suspend fun updateAiAnalysis(id: Long, aiAnalysis: String?)

    @Query("DELETE FROM note_photos WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface ReviewCardDao {
    @Insert
    suspend fun insert(card: ReviewCardEntity): Long

    @Update
    suspend fun update(card: ReviewCardEntity)

    @Query("SELECT * FROM review_cards WHERE id = :id")
    suspend fun getById(id: Long): ReviewCardEntity?

    @Query("SELECT * FROM review_cards ORDER BY dueAt ASC")
    fun observeAll(): Flow<List<ReviewCardEntity>>

    @Query("SELECT * FROM review_cards ORDER BY dueAt ASC")
    suspend fun getAll(): List<ReviewCardEntity>

    @Query("SELECT * FROM review_cards WHERE dueAt <= :now ORDER BY dueAt ASC LIMIT :limit")
    suspend fun getDue(now: Long, limit: Int): List<ReviewCardEntity>

    @Query("SELECT COUNT(*) FROM review_cards WHERE dueAt <= :now")
    suspend fun countDue(now: Long): Int
}

@Dao
interface ReviewLogDao {
    @Insert
    suspend fun insert(log: ReviewLogEntity): Long

    @Query("SELECT * FROM review_logs WHERE cardId = :cardId ORDER BY reviewedAt ASC")
    fun observeByCard(cardId: Long): Flow<List<ReviewLogEntity>>

    @Query("SELECT * FROM review_logs WHERE cardId = :cardId ORDER BY reviewedAt ASC")
    suspend fun getByCard(cardId: Long): List<ReviewLogEntity>
}
```

```kotlin
package com.tomato.clock.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BudgetDao {
    @Insert
    suspend fun insertEntry(entry: BudgetEntryEntity): Long

    @Update
    suspend fun updateEntry(entry: BudgetEntryEntity)

    @Query("DELETE FROM budget_entries WHERE id = :id")
    suspend fun deleteEntry(id: Long)

    @Query("SELECT * FROM budget_entries WHERE spentAt >= :start AND spentAt < :end ORDER BY spentAt DESC")
    fun observeEntriesBetween(start: Long, end: Long): Flow<List<BudgetEntryEntity>>

    /** 无匹配行时返回 null（调用方按 0 处理） */
    @Query("SELECT SUM(amountCents) FROM budget_entries WHERE isExpense = :isExpense AND spentAt >= :start AND spentAt < :end")
    suspend fun sumBetween(isExpense: Boolean, start: Long, end: Long): Long?

    @Insert
    suspend fun insertPlan(plan: BudgetPlanEntity): Long

    @Update
    suspend fun updatePlan(plan: BudgetPlanEntity)

    @Query("SELECT * FROM budget_plans WHERE month = :month LIMIT 1")
    suspend fun getPlanByMonth(month: String): BudgetPlanEntity?

    @Query("SELECT * FROM budget_plans ORDER BY month ASC")
    fun observeAllPlans(): Flow<List<BudgetPlanEntity>>
}

@Dao
interface StudyReportDao {
    @Query("SELECT * FROM study_reports WHERE date = :date LIMIT 1")
    suspend fun getByDate(date: String): StudyReportEntity?

    @Query("SELECT * FROM study_reports ORDER BY generatedAt DESC LIMIT 1")
    fun observeLatest(): Flow<StudyReportEntity?>

    @Insert
    suspend fun insert(report: StudyReportEntity): Long

    @Update
    suspend fun update(report: StudyReportEntity)
}
```

### 3.2 Repository 完整签名（任务 T11-T14 逐字落盘；实现体为纯委托 + 实体构造，各 impl 见任务描述）

```kotlin
package com.tomato.clock.data.repository

import com.tomato.clock.data.db.*
import kotlinx.coroutines.flow.Flow

interface TodoRepository {
    fun observeTodos(): Flow<List<TodoEntity>>
    suspend fun get(id: Long): TodoEntity?
    suspend fun getByStatus(status: Int): List<TodoEntity>
    suspend fun getByCompletedRange(dayStart: Long, dayEnd: Long): List<TodoEntity>
    suspend fun add(title: String, subject: String, detail: String, priority: Int,
                    estimatedMinutes: Int, startTime: Long?, aiGenerated: Boolean,
                    sortWeight: Double, now: Long): Long
    suspend fun changeStatus(id: Long, status: Int, now: Long)
    suspend fun reschedule(id: Long, newStartTime: Long, now: Long)
    suspend fun setSortWeight(id: Long, sortWeight: Double, now: Long)
    suspend fun remove(id: Long)
    suspend fun expireOverdue(now: Long): Int
}

interface PomodoroRepository {
    fun observeSessions(): Flow<List<PomodoroSessionEntity>>
    fun observeSessionsInRange(dayStart: Long, dayEnd: Long): Flow<List<PomodoroSessionEntity>>
    suspend fun get(id: Long): PomodoroSessionEntity?
    suspend fun getOngoing(): PomodoroSessionEntity?
    suspend fun start(todoId: Long?, plannedMinutes: Int, startedAt: Long): Long
    suspend fun finish(id: Long, endedAt: Long, completed: Boolean)
    suspend fun closeStaleSessions()
}

interface SleepRepository {
    suspend fun punchSleep(sleepAt: Long): Long
    /** 返回 false = 当前无未闭合的入睡记录 */
    suspend fun punchWake(wakeAt: Long, quality: Int): Boolean
    suspend fun getOpenLog(): SleepLogEntity?
    fun observeRecent(limit: Int): Flow<List<SleepLogEntity>>
}

interface WhitelistRepository {
    fun observeAll(): Flow<List<WhitelistAppEntity>>
    suspend fun getAll(): List<WhitelistAppEntity>
    suspend fun getByPackage(packageName: String): WhitelistAppEntity?
    suspend fun addOrMoveToTop(packageName: String, label: String, taskTypeHint: String,
                               autoAdded: Boolean, now: Long)
    suspend fun remove(packageName: String)
}

interface NotePhotoRepository {
    fun observeAll(): Flow<List<NotePhotoEntity>>
    suspend fun get(id: Long): NotePhotoEntity?
    suspend fun add(subject: String, todoId: Long?, photoPath: String, takenAt: Long): Long
    suspend fun saveAiAnalysis(id: Long, aiAnalysis: String?)
    suspend fun remove(id: Long)
}

interface ReviewCardRepository {
    fun observeAll(): Flow<List<ReviewCardEntity>>
    suspend fun get(id: Long): ReviewCardEntity?
    suspend fun getAll(): List<ReviewCardEntity>
    suspend fun getDue(now: Long, limit: Int): List<ReviewCardEntity>
    suspend fun countDue(now: Long): Int
    suspend fun add(subject: String, front: String, back: String, todoId: Long?,
                    dueAt: Long, createdAt: Long): Long
    suspend fun updateCard(card: ReviewCardEntity)
}

interface ReviewLogRepository {
    fun observeByCard(cardId: Long): Flow<List<ReviewLogEntity>>
    suspend fun record(cardId: Long, rating: Int, reviewedAt: Long, elapsedDays: Int): Long
}

interface StudyReportRepository {
    suspend fun getByDate(date: String): StudyReportEntity?
    fun observeLatest(): Flow<StudyReportEntity?>
    /** 幂等写入：date 已存在时覆盖旧报告（000 §4.5 幂等规则，需求 #7 双触发正确性保证） */
    suspend fun upsertByDate(report: StudyReportEntity): Long
}

interface BudgetRepository {
    fun observeEntries(start: Long, end: Long): Flow<List<BudgetEntryEntity>>
    /** 无记录时返回 0L */
    suspend fun sumByType(isExpense: Boolean, start: Long, end: Long): Long
    suspend fun addEntry(amountCents: Long, isExpense: Boolean, category: String,
                         note: String, spentAt: Long): Long
    suspend fun updateEntry(entry: BudgetEntryEntity)
    suspend fun removeEntry(id: Long)
    /** 月度限额幂等写入：month 已存在时更新限额 */
    suspend fun setMonthlyLimit(month: String, monthlyLimitCents: Long, createdAt: Long)
    suspend fun getMonthlyPlan(month: String): BudgetPlanEntity?
    fun observeAllPlans(): Flow<List<BudgetPlanEntity>>
}
```

实现规则（对应各 Impl 类，均为单行委托或 <10 行构造逻辑）：
- `TodoRepositoryImpl.add(...)` 构造 `TodoEntity(title=..., status = 0, createdAt = now, updatedAt = now)` 后 `dao.insert`
- `TodoRepositoryImpl.changeStatus(...)`：`completedAt = if (status == 2) now else null`，调 `dao.updateStatus`
- `TodoRepositoryImpl.reschedule/setSortWeight`：`dao.getById ?: return` → `dao.update(entity.copy(...))`
- `PomodoroRepositoryImpl.closeStaleSessions()`：单行委托 `dao.closeStale()`（无参；endedAt 由 SQL 固定为 startedAt，见 v1.1 修订 P1-5）
- `SleepRepositoryImpl.punchWake(...)`：`dao.getOpen() ?: return false` → `dao.update(log.copy(wakeAt = wakeAt, quality = quality))` → `true`
- `WhitelistRepositoryImpl.addOrMoveToTop(...)`：`dao.upsert(WhitelistAppEntity(packageName, label, taskTypeHint, autoAdded, now))`
- `StudyReportRepositoryImpl.upsertByDate(...)`：`val existing = dao.getByDate(report.date)`；null → `dao.insert(report)`，否则 `dao.update(report.copy(id = existing.id))` 后返回 existing.id
- `BudgetRepositoryImpl.sumByType(...)`：`dao.sumBetween(...) ?: 0L`
- `BudgetRepositoryImpl.setMonthlyLimit(...)`：existing 为 null → insert，否则 update(copy(monthlyLimitCents))

### 3.3 AppContainer 追加成员（任务 T15 落盘，000 §3.2 契约）

```kotlin
val todoRepository: TodoRepository
val pomodoroRepository: PomodoroRepository
val sleepRepository: SleepRepository
val whitelistRepository: WhitelistRepository
val notePhotoRepository: NotePhotoRepository
val reviewCardRepository: ReviewCardRepository
val reviewLogRepository: ReviewLogRepository
val budgetRepository: BudgetRepository
val studyReportRepository: StudyReportRepository
```

均为 `by lazy`，内部引用私有 `database: AppDatabase`（lazy 构造，`Room.databaseBuilder(context, AppDatabase::class.java, "tomato.db")`）。

T17 执行后调整：上述 Repository 成员改由三个功能域子容器持有——`PomodoroContainer`（todoRepository / pomodoroRepository / sleepRepository）、`StudyContainer`（notePhotoRepository / reviewCardRepository / reviewLogRepository / studyReportRepository）、`BudgetContainer`（budgetRepository / whitelistRepository）；`AppContainer` 自身仅保留 `database` 与子容器装配（`settingsRepository` 由 003 T5 追加，保留在 AppContainer）。注：reviewLogRepository 归入 StudyContainer 为架构师补位（R1 的 T17 拆分未覆盖该成员），如需调整请反馈。

### 3.4 TomatoApplication 修改（任务 T10 落盘）

```kotlin
class TomatoApplication : Application(), AppContainerProvider {
    override val container: AppContainer by lazy { AppContainer(this) }
    // companion object { const val APP_NAME: String = "习刻" } 保持不变
}
```

## 4. 数据结构

1. **实体定义唯一权威源**：000 §4.2 的代码块。T2-T4 落盘时逐字复制、禁止任何改动（字段、注释、索引全部保持一致），仅按下列拆分放入三个文件（各文件顶部统一 `package com.tomato.clock.data.db`，import `androidx.room.Entity` / `androidx.room.Index` / `androidx.room.PrimaryKey`）：

   | 文件 | 实体 |
   |------|------|
   | TodoEntities.kt | TodoEntity、PomodoroSessionEntity、SleepLogEntity、WhitelistAppEntity |
   | StudyEntities.kt | NotePhotoEntity、ReviewCardEntity、ReviewLogEntity |
   | BudgetEntities.kt | BudgetEntryEntity、BudgetPlanEntity、StudyReportEntity |

2. 数据库：文件名 `tomato.db`，version = 1，exportSchema = true，schema 输出 `app/schemas/com.tomato.clock.data.db.AppDatabase/1.json`（AppDatabase 类定义 = 000 §4.1 逐字落盘）。
3. Room 语义约定：DAO 的 `Flow<...>` 为 Room 响应式查询（表变更自动重发）；`suspend` 方法 Room 自动切执行线程；`getOngoing/getOpen/getByDate` 类 LIMIT 1 查询无匹配时返回 null。
4. 幂等锚点：`study_reports.date` 唯一索引 + `StudyReportRepository.upsertByDate`（需求 #7）；`budget_plans.month` 唯一索引 + `BudgetRepository.setMonthlyLimit`（需求 #9）。
5. 本模块无 DataStore、无 JSON Schema（003/018 文档负责）。

## 5. 依赖与版本号

无 toml 新增（001 已一次性落盘全部条目）。本模块在 `app/build.gradle.kts` 启用：

| 依赖/插件 | 版本 | 用法 |
|-----------|------|------|
| com.google.devtools.ksp | 2.2.21-2.0.4 | `alias(libs.plugins.ksp)` 加入 plugins 块 |
| androidx.room:room-runtime | 2.8.3 | `implementation(libs.room.runtime)` |
| androidx.room:room-ktx | 2.8.3 | `implementation(libs.room.ktx)` |
| androidx.room:room-compiler | 2.8.3 | `ksp(libs.room.compiler)` |
| kotlinx-coroutines-android | 1.11.0 | `implementation(libs.coroutines.android)`（Flow 所需） |
| kotlinx-coroutines-test | 1.11.0 | `testImplementation(libs.coroutines.test)` |
| org.robolectric:robolectric | 4.16.1 | `testImplementation(libs.robolectric)` |
| androidx.test:core | 1.7.0 | `testImplementation(libs.androidx.test.core)` |
| androidx.test.ext:junit | 1.3.0 | `testImplementation(libs.androidx.test.ext.junit)` |

KSP 配置（与依赖同任务落盘）：

```kotlin
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.incremental", "true")
    arg("room.generateKotlin", "true")
}
```

## 6. 任务拆解

| 任务 | 文件（≤3） | 新增业务行数 | 验证命令 |
|------|-----------|-------------|---------|
| T1 启用 Room/KSP | ① app/build.gradle.kts | ~22（plugins 1 行 + dependencies 9 行 + ksp 块 5 行） | `.\gradlew.bat :app:tasks` 配置期通过 |
| T2 实体文件 A | ① data/db/TodoEntities.kt | ~60 | `.\gradlew.bat :app:compileDebugKotlin` |
| T3 实体文件 B | ① data/db/StudyEntities.kt | ~50 | 同上 |
| T4 实体文件 C | ① data/db/BudgetEntities.kt | ~50 | 同上 |
| T5 TodoDao | ① data/db/TodoDao.kt | ~40 | 同上 |
| T6 DAO 文件 A | ① data/db/PomodoroSleepWhitelistDao.kt | ~55 | 同上 |
| T7 DAO 文件 B | ① data/db/StudyDao.kt | ~50 | 同上 |
| T8 DAO 文件 C | ① data/db/BudgetReportDao.kt | ~45 | 同上 |
| T9 AppDatabase + AppContainer | ① data/db/AppDatabase.kt ② di/AppContainer.kt | ~95（AppDatabase ~35 + Container ~60） | `.\gradlew.bat clean assembleDebug`；检查 `app\schemas\...\1.json` 生成 |
| T10 Application 接入 DI | ① TomatoApplication.kt | ~5（改类声明 + container 属性） | `.\gradlew.bat :app:assembleDebug` |
| T11 TodoRepository | ① data/repository/TodoRepository.kt | ~85 | `.\gradlew.bat :app:compileDebugKotlin` |
| T12 仓库文件 A | ① data/repository/SessionSleepWhitelistRepositories.kt | ~90 | 同上 |
| T13 仓库文件 B | ① data/repository/StudyRepositories.kt | ~105 | 同上 |
| T14 仓库文件 C | ① data/repository/BudgetReportRepositories.kt | ~70 | 同上 |
| T15 AppContainer 挂接仓库 | ① di/AppContainer.kt（追加 9 个 lazy val） | ~40 | `.\gradlew.bat :app:assembleDebug` |
| T16 DAO/幂等单测 | ① data/db/TodoDaoTest.kt ② data/db/BudgetReportDaoTest.kt | 测试代码不计行数 | `.\gradlew.bat testDebugUnitTest` |
| T17 拆分功能域子容器 | ① di/PomodoroContainer.kt ② di/StudyContainer.kt ③ di/BudgetContainer.kt（并同步修改 di/AppContainer.kt 持有三个子容器实例，自身仅保留 database / settingsRepository / 子容器装配；AppContainer 的同步修改经修订指令 R1 裁定豁免 ≤3 文件限制） | ~80 | `.\gradlew.bat :app:compileDebugKotlin`。约束：AppContainer 仍 ≤200 行；三个子容器各 ≤100 行 |

依赖顺序：T1 → T2/T3/T4（可并行）→ T5/T6/T7/T8（可并行）→ T9 → T10 → T11/T12/T13/T14（可并行）→ T15 → T16 → T17。

单测用例要求（T16）：
- TodoDaoTest：insert 后 getById 命中；markExpired 仅影响超期未完成行；changeStatus=2 经 updateStatus 后 completedAt 非空；observeAll 排序符合 §3.1 注释（sortWeight DESC → priority ASC → startTime ASC）
- BudgetReportDaoTest：sumBetween 空表返回 null；sumBetween 按区间与类型过滤；setMonthlyLimit 幂等（同一 month 调两次仅一行且限额为最新）；StudyReportRepository.upsertByDate 幂等（同 date 调两次仅一行且内容为最新）

## 7. 验收步骤

```powershell
# 1. 编译
.\gradlew.bat clean assembleDebug
# 预期：BUILD SUCCESSFUL

# 2. 单测
.\gradlew.bat testDebugUnitTest
# 预期：≥9 个用例全过（含 001 的 SmokeTest）

# 3. schema 抽查（人工）
# 打开 app\schemas\com.tomato.clock.data.db.AppDatabase\1.json：
#   - entities 数组 = 10 张表
#   - todos.createSql 含 "sortWeight" REAL NOT NULL
#   - 唯一索引检查：entities[tableName == "study_reports"].indices 数组中存在
#     name == "index_study_reports_date" 且 unique == true 的条目。
#     注：Room 的唯一索引不会出现在表的 createSql 中，而是独立存放在 indices 数组，
#     其 createSql 形如 "CREATE UNIQUE INDEX IF NOT EXISTS `index_study_reports_date`
#     ON `${TABLE_NAME}` (`date`)"。检查表级 createSql 必然误判失败。

# 4. 安装与运行
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.tomato.clock/.MainActivity
adb shell pidof com.tomato.clock
# 预期：输出进程号，App 行为与 001 交付时一致（本模块无 UI 变化）

# 5. 分层约束 grep（人工）
# 在 ui/ 目录搜索 "data.db"：预期 0 结果
```

文档义务：开发方在 `doc/version.md` 追加 M1 数据层记录；错误记入 `doc/mistake.md`。

## 8. 禁止清单

- 不许改动 000 §4.2 的任何实体字段/索引（唯一权威源），发现冲突必须上报架构师修订 000
- M1 阶段 `AppDatabase.version` 恒为 1，禁止在本模块内修改。后续任何 schema 变更，按 000 §4.1 迁移铁律执行：先修订 000 §4.2 权威源，再 bump version 并编写 Migration，不得使用 `fallbackToDestructiveMigration()`
- 不许在 `AppDatabase` 之外再建第二个 RoomDatabase 子类
- 不许任何非 `data.repository.*` 包 import `data.db` 的 DAO 接口（DAO 只被 Repository 调用，000 §3.1）
- 不许在主代码出现 `allowMainThreadQueries()`（仅测试代码允许）
- 不许在本模块引入 003 范围的 DataStore、004 范围的 OkHttp 等后续依赖
- 不许在 `AppContainer` 写业务逻辑、超出 200 行（000 §3.2 红线）
- 不许为“省事”合并 T15 之前就创建 Repository 实例引用（保证每任务独立编译）
- 000 §8.2/§8.3 全局禁令继续生效
