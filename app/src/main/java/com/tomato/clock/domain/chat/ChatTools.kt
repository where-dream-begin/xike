package com.tomato.clock.domain.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * 2026-12-27 0.2.6 单轮多工具调用：
 * AI 在一条回复里可以输出多条 `[TOOL]{"name":…,"args":{…}}`，一次完成多条待办的增/改/删；
 * 查询类工具由系统自动执行并把结果回灌，AI 可在同一轮里继续下一轮调用（最多 [MAX_ROUNDS] 轮）。
 * 破坏性/写入类工具先汇总成一张确认卡，用户点「全部执行」才落库。
 */
data class ChatToolCall(val name: String, val args: JsonObject) {

    fun str(key: String): String =
        (args[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    fun int(key: String): Int? = (args[key] as? JsonPrimitive)?.intOrNull
}

/** 一次工具执行结果（会回灌给 AI 继续这一轮） */
data class ChatToolResult(val call: ChatToolCall, val ok: Boolean, val message: String)

/** 2026-12-27 0.2.10 AI 主动提问：问题 + 可选项（界面渲染成选项卡） */
data class AskOption(val label: String, val description: String = "")

data class AskQuestion(
    val question: String,
    val header: String = "",
    val multiple: Boolean = false,
    val options: List<AskOption> = emptyList()
)

/** 2026-12-27 0.2.11 长任务进度卡：AI 用 report_progress 汇报步骤与当前进度 */
data class ChatTaskProgress(
    val title: String,
    val steps: List<String>,
    val current: Int
) {
    val percent: Int get() = if (steps.isEmpty()) 0 else (current * 100 / steps.size).coerceIn(0, 100)
}

/** 2026-12-27 0.2.11 通用确认卡：高风险操作由 confirm_action 明确请求用户授权 */
data class ChatConfirmRequest(
    val title: String,
    val detail: String,
    val danger: String
)

object ChatTools {

    const val ADD_TODO = "add_todo"
    const val UPDATE_TODO = "update_todo"
    /** 0.4.15：把过长待办拆成多轮短待办，并接入番茄循环。 */
    const val SPLIT_TODO_CYCLES = "split_todo_into_cycles"
    const val COMPLETE_TODO = "complete_todo"
    const val DELETE_TODO = "delete_todo"
    const val LIST_TODOS = "list_todos"
    /** 0.2.14：跨上下文预算检索当前对话原文（Agent 可回溯被省略的历史） */
    const val SEARCH_HISTORY = "search_history"
    /** 0.4.4：分段读取当前 todospace / subjectspace / 知识库里的资料（不截断大文档） */
    const val READ_DOCUMENT = "read_document"
    const val SET_GOAL_PROGRESS = "set_goal_progress"

    /** 2026-12-27 0.2.9：自建联网检索（Tavily/博查/免 Key 源），任何模型都能用 */
    const val WEB_SEARCH = "web_search"

    // —— 0.2.12 动态工具路由：核心常驻 / 长尾先用 search_tools 加载 ——
    const val SEARCH_TOOLS = "search_tools"

    /** 0.3.0：AI 讲题工具——打开讲题页（读题→规范题→联网检索→备课→动画+语音同步授课） */
    const val TEACH_PROBLEM = "teach_problem"

    /** 0.4.6：学习播客工具 → 打开双人播客视图（读取当前对话与当前 space 作素材） */
    const val GENERATE_PODCAST = "generate_podcast"

    // —— 2026-12-27 0.2.11 感知类：让管家看得见时间与环境 ——
    const val GET_TIME = "get_time"
    const val GET_DEVICE_STATUS = "get_device_status"
    const val GET_HEALTH_DATA = "get_health_data"

    // —— 交互类：长任务进度 / 高风险操作授权 ——
    const val REPORT_PROGRESS = "report_progress"
    const val CONFIRM_ACTION = "confirm_action"

    // —— 执行类：系统日历 / 闹钟 / 应用内番茄计时 / 本地笔记 ——
    const val CREATE_EVENT = "create_event"
    const val QUERY_EVENTS = "query_events"
    const val SET_ALARM = "set_alarm"
    const val START_TIMER = "start_timer"
    // —— 0.4.37：开始/停止待办与学习（由工具直接驱动应用内番茄钟）——
    const val START_TODO = "start_todo"
    const val STOP_TODO = "stop_todo"
    const val START_STUDY = "start_study"
    const val STOP_STUDY = "stop_study"
    const val WRITE_NOTE = "write_note"
    const val READ_NOTE = "read_note"

    // —— 记忆类：长期记忆与自我复盘 ——
    const val SAVE_MEMORY = "save_memory"
    const val SEARCH_MEMORY = "search_memory"
    const val REFLECT_ON_TASK = "reflect_on_task"
    const val UPDATE_WIDGET = "update_widget"

    /** 单条回复最多执行的工具数（防止模型一口气写几十条） */
    const val MAX_CALLS_PER_REPLY = 8

    /** 同一用户消息内最多自动续跑的轮数（查询→改→查询…） */
    const val MAX_ROUNDS = 3

    /** 只读工具：不需要确认，系统立即执行并把结果回灌，AI 可继续下一轮 */
    fun isReadOnly(name: String): Boolean = name in READ_ONLY

    /** 写入/执行类工具：汇总成确认卡，用户点「全部执行」才落库 */
    val MUTATING: Set<String> = setOf(
        ADD_TODO, UPDATE_TODO, COMPLETE_TODO, DELETE_TODO, SET_GOAL_PROGRESS, SPLIT_TODO_CYCLES,
        CREATE_EVENT, SET_ALARM, START_TIMER, WRITE_NOTE, SAVE_MEMORY, REFLECT_ON_TASK,
        START_TODO, STOP_TODO, START_STUDY, STOP_STUDY
    )

    /** 只读集合：查询清单/联网/时间/设备/健康/日历/笔记/记忆检索 */
    private val READ_ONLY: Set<String> = setOf(
        LIST_TODOS, SEARCH_HISTORY, READ_DOCUMENT, WEB_SEARCH, GET_TIME, GET_DEVICE_STATUS, GET_HEALTH_DATA,
        QUERY_EVENTS, READ_NOTE, SEARCH_MEMORY, SEARCH_TOOLS, UPDATE_WIDGET
    )

    /** 0.2.12 核心常驻工具：每次对话都注入完整定义（高频） */
    val CORE_TOOL_NAMES: Set<String> = setOf(
        LIST_TODOS, SEARCH_HISTORY, READ_DOCUMENT, ADD_TODO, UPDATE_TODO, COMPLETE_TODO, DELETE_TODO, SET_GOAL_PROGRESS,
        SPLIT_TODO_CYCLES, WEB_SEARCH, ASK_USER, GET_TIME, REPORT_PROGRESS, CONFIRM_ACTION, SEARCH_TOOLS, TEACH_PROBLEM, GENERATE_PODCAST,
        START_TODO, STOP_TODO, START_STUDY, STOP_STUDY
    )

    /** 0.2.12 长尾工具：不常驻 Prompt，先调用 search_tools 查看定义，同一轮加载后可调用 */
    val LONG_TAIL_TOOL_NAMES: Set<String> = setOf(
        GET_DEVICE_STATUS, GET_HEALTH_DATA, QUERY_EVENTS, CREATE_EVENT, SET_ALARM,
        START_TIMER, WRITE_NOTE, READ_NOTE, SAVE_MEMORY, SEARCH_MEMORY, REFLECT_ON_TASK, UPDATE_WIDGET
    )

    fun isCoreTool(name: String): Boolean = name in CORE_TOOL_NAMES

    fun isLongTailTool(name: String): Boolean = name in LONG_TAIL_TOOL_NAMES

    /** 模型常自行发明的「提问」工具：识别后转成正文问题，不执行 */
    const val ASK_USER = "ask_user_question"

    /** 界面型工具：不落库，只驱动界面（提问 / 进度 / 授权确认 / 打开 AI 讲题页） */
    fun isUiTool(name: String): Boolean =
        name == ASK_USER || name == REPORT_PROGRESS || name == CONFIRM_ACTION || name == TEACH_PROBLEM || name == GENERATE_PODCAST

    /** 系统真正支持执行的工具（其余一律不执行） */
    fun isKnownTool(name: String): Boolean = isReadOnly(name) || name in MUTATING || isUiTool(name)

    /** 旧版全量工具提示词（保留供迁移参考；0.2.12 起 system prompt 改用按需加载的 [PROMPT]） */
    const val LEGACY_FULL_PROMPT: String = """

【工具调用协议（重要，必须严格遵守）】
你可以在一条回复里调用多个工具，用来真正增删改待办/目标进度。唯一写法：单独一行
[TOOL]{"name":"工具名","args":{…}}
- 一轮最多 8 条；只输出你有把握的调用，不要编造待办 id。
- 正文里用自然语言说明你做了什么/准备做什么；[TOOL] 行会被系统隐藏并解析。
- 决定调用工具时，必须在同一条回复里输出完整的 [TOOL] 行；不要只写「我先去查一下」之类过渡语就结束——没有 [TOOL] 行系统不会执行任何工具。
- 系统把每个调用的结果回灌给你后，你可以继续输出下一批 [TOOL] 行（同一轮内最多 3 批），最后再用正文总结。
- 写入类工具不会立刻生效：全部汇总成一张确认卡，用户点「全部执行」后才落库；查询类会自动执行。
- 用户想让你「讲题 / 解这道题 / 详细讲解某道题」时，必须调用 teach_problem（把题目原文放进 question）；不要在聊天正文里直接长篇解题。系统会打开 AI 讲题页，自动走「读题→规范题→联网检索→备课→动画+语音同步授课」。

【禁止事项（违反会导致输出作废）】
- 禁止使用 <tool_call>、<function=…>、<parameter=…> 这类 XML/函数式语法（本应用只认 [TOOL] 行）。
- 禁止发明上面清单之外的任何工具名（例如 search、glob 都不存在）。
- 需要向用户澄清时，直接在正文里按 1./2./3. 列出问题，每题给 A–D 选项并附 E. 其他；不要调用工具。

可用工具（args 均为 JSON 对象）：
1. list_todos {"keyword":"可选关键词","status":"active|done|all","limit":20} —— 查询待办清单（自动执行，返回 #id 列表）
2. add_todo {"title":"标题","minutes":25,"date":"yyyy-MM-dd 或空"} —— 新增一条待办
3. update_todo {"id":待办id 或 "title":"现标题关键词","newTitle":"新标题(可选)","minutes":分钟(可选),"date":"yyyy-MM-dd(可选)","progress":0-100(可选)} —— 修改待办
4. complete_todo {"id":待办id 或 "title":"标题关键词"} —— 标记完成
5. delete_todo {"id":待办id 或 "title":"标题关键词"} —— 删除待办
6. set_goal_progress {"percent":0-100,"goalId":可选} —— 更新目标进度/能力分
7. web_search {"query":"检索词","max":5} —— 联网检索（自动执行，返回标题/摘要/链接）；需要最新信息、资料出处时用，别凭记忆编造
8. ask_user_question {"questions":[{"question":"要问的问题","header":"短标签","multiple":false,"options":[{"label":"选项","description":"说明"}]}]}
   —— 主动向用户提问（1-4 题，每题建议 2-4 个选项）。界面会显示选项卡，用户选完/填「其他」后你会收到回答并继续。只在缺关键信息、且猜错代价高时使用。
9. get_time {} —— 获取当前时间/星期/时区/是否深夜（自动执行）；排程、提醒前先确认现在几点
10. get_device_status {} —— 读手机电量/是否充电/网络类型（自动执行）；电量过低时避免安排高耗时任务
11. get_health_data {} —— 读今日步数/最近睡眠/今日心率区间（自动执行）；未授权时返回提示，不报错
12. report_progress {"title":"任务名","steps":["步骤1","步骤2"],"current":1} —— 长任务时展示进度卡（界面型，不落库）；current 为已完成步骤数
13. confirm_action {"title":"操作名","detail":"具体做什么","danger":"high|medium|low"} —— 高风险操作（批量删除、发送、改大量数据）前请求用户确认（界面型）；用户点确认后你会收到回执再继续
14. query_events {"days":7,"limit":10} —— 查询系统日历未来几天的日程（自动执行）；需用户已授予日历读取权限
15. create_event {"title":"日程标题","date":"yyyy-MM-dd","time":"HH:mm","minutes":60,"detail":"备注"} —— 创建系统日历事件（写入类，需确认）
16. set_alarm {"time":"HH:mm","date":"yyyy-MM-dd 或空","label":"闹钟标签"} —— 设置系统闹钟（写入类，需确认）
17. start_timer {"minutes":25,"title":"专注内容"} —— 启动应用内番茄钟倒计时（写入类，需确认）
17.1 start_todo {"id":待办id 或 "title":"标题关键词","minutes":可选} —— 开始这条待办的番茄专注（写入类，需确认）；会绑定该待办
17.2 stop_todo {} —— 停止当前待办专注（提前结束；不足 1 分钟不计入统计；写入类，需确认）
17.3 start_study {"minutes":可选,"title":"可选专注内容"} —— 开始自由学习计时（不绑定待办；写入类，需确认）
17.4 stop_study {} —— 停止当前学习/专注（写入类，需确认）
18. write_note {"name":"笔记名","content":"Markdown 正文"} —— 把复盘/计划保存为本地笔记（写入类，需确认；正文最多 2 万字）
19. read_note {"name":"笔记名"} —— 读取本地笔记（自动执行）
20. save_memory {"key":"短标题","content":"要长期记住的偏好/结论"} —— 写入长期记忆（写入类，需确认）；如「晚上 10 点后不想被打扰」
21. search_memory {"query":"关键词"} —— 检索长期记忆（自动执行）；规划前先查用户偏好
22. reflect_on_task {"title":"任务关键词"} —— 对比任务计划时长与实际专注时长，生成复盘并写入记忆（写入类，需确认）
23. teach_problem {"question":"题目原文","subject":"可选学科","title":"可选短标题"} —— 用户要你讲题/解题时调用：打开 AI 讲题页

示例（一次新建三条并改一条）：
[TOOL]{"name":"add_todo","args":{"title":"背单词 30 个","minutes":20}}
[TOOL]{"name":"add_todo","args":{"title":"英语听力精听","minutes":30}}
[TOOL]{"name":"add_todo","args":{"title":"错题回顾","minutes":15}}
[TOOL]{"name":"update_todo","args":{"title":"数学卷子","minutes":60}}
不要输出本段说明本身；不需要工具时正常聊天即可。"""

    /** 0.2.12 长尾工具完整定义：仅在 search_tools 命中后回灌给模型 */
    private val LONG_TAIL_DEFS: Map<String, String> = linkedMapOf(
        GET_DEVICE_STATUS to "get_device_status {} —— 设备状态：读手机电量/是否充电/Wi-Fi 或蜂窝网络（自动执行）；电量 ≤20% 且未充电时建议暂停高耗任务",
        GET_HEALTH_DATA to "get_health_data {} —— 健康数据：读今日步数/最近睡眠/今日心率与活动消耗（自动执行，Health Connect 未授权时返回提示）",
        QUERY_EVENTS to "query_events {\"days\":7,\"limit\":10} —— 查询系统日历未来几天的日程（自动执行，需要日历读取权限）",
        CREATE_EVENT to "create_event {\"title\":\"日程标题\",\"date\":\"yyyy-MM-dd\",\"time\":\"HH:mm\",\"minutes\":60,\"detail\":\"备注\"} —— 创建系统日历事件（写入类，需确认；无写入权限会打开系统新建页）",
        SET_ALARM to "set_alarm {\"time\":\"HH:mm\",\"date\":\"yyyy-MM-dd 或空\",\"label\":\"闹钟标签\"} —— 设置系统闹钟（写入类，需确认）",
        START_TIMER to "start_timer {\"minutes\":25,\"title\":\"专注内容\"} —— 启动应用内番茄钟倒计时（写入类，需确认）",
        WRITE_NOTE to "write_note {\"name\":\"笔记名\",\"content\":\"Markdown 正文\"} —— 把复盘/计划保存为本地 Markdown 笔记（写入类，需确认；最多 2 万字）",
        READ_NOTE to "read_note {\"name\":\"笔记名\"} —— 读取本地笔记正文（自动执行）",
        SAVE_MEMORY to "save_memory {\"key\":\"短标题\",\"content\":\"要长期记住的偏好或结论\"} —— 写入长期记忆（写入类，需确认）；例如「晚上 10 点后不想被打扰」",
        SEARCH_MEMORY to "search_memory {\"query\":\"关键词\"} —— 检索长期记忆（自动执行）；做规划前先查用户偏好",
        REFLECT_ON_TASK to "reflect_on_task {\"title\":\"任务关键词\"} —— 对比任务计划时长与实际专注时长，生成复盘并写入长期记忆（写入类，需确认）",
        UPDATE_WIDGET to "update_widget {} —— 刷新桌面小组件中的待办列表与当前状态（自动执行）"
    )

    /** 按关键词查长尾工具定义（query 为空 / all / 全部 返回全部） */
    fun searchToolDefinitions(query: String): List<Pair<String, String>> {
        val q = query.trim().lowercase()
        if (q.isEmpty() || q == "all" || q == "*" || q == "全部") return LONG_TAIL_DEFS.toList()
        val tokens = q.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return LONG_TAIL_DEFS.filter { (name, line) ->
            val hay = (name + " " + line).lowercase()
            tokens.any { t -> hay.contains(t) } || hay.contains(q)
        }.toList()
    }

    /** 0.2.12 核心常驻工具提示词（长尾工具不常驻；先 search_tools 加载定义） */
    val PROMPT: String = """

【工具调用协议（重要，必须严格遵守）】
你可以在一条回复里调用多个工具，用来真正增删改待办、目标进度、日历、笔记等。唯一写法：单独一行
[TOOL]{"name":"工具名","args":{…}}
- 一轮最多 8 条；只输出你有把握的调用，不要编造待办 id。
- 正文里用自然语言说明你做了什么/准备做什么；[TOOL] 行会被系统隐藏并解析。
- 决定调用工具时，必须在同一条回复里输出完整的 [TOOL] 行；不要只写「我先去查一下」之类过渡语就结束——没有 [TOOL] 行系统不会执行任何工具。
- 系统把每个调用的结果回灌给你后，你可以继续输出下一批 [TOOL] 行（同一轮内最多 3 批），最后再用正文总结。
- 写入类工具不会立刻生效：全部汇总成一张确认卡，用户点「全部执行」后才落库；查询类会自动执行。

【0.2.12 动态工具路由】
- 以下「核心常驻工具」可直接调用。
- 长尾工具（设备状态/健康/系统日历/闹钟/番茄计时/笔记/长期记忆/复盘/小组件）不常驻：
  需要时先调用 search_tools {"query":"日历"} 之类的关键词，系统会回灌完整参数定义；下一批即可调用。
  没先加载就直接调用长尾工具会被拒绝。不要猜测长尾工具的参数。

【禁止事项（违反会导致输出作废）】
- 禁止使用 <tool_call>、<function=…>、<parameter=…> 这类 XML/函数式语法（本应用只认 [TOOL] 行）。
- 禁止发明上面清单之外的任何工具名（例如 search、glob 都不存在）。
- 需要向用户澄清时优先调用 ask_user_question（选项卡片）；没有必要时不要编造问题。
- 若历史消息里出现「历史消息过长已省略」，或需要核实之前说过的细节/决定，先调用 search_history 检索当前对话原文，不要凭记忆猜。

核心常驻工具（args 均为 JSON 对象）：
1. list_todos {"keyword":"可选关键词","status":"active|done|all","limit":20} —— 查询待办清单（自动执行，返回 #id 列表）
2. add_todo {"title":"标题","minutes":25,"date":"yyyy-MM-dd 或空"} —— 新增一条待办
3. update_todo {"id":待办id 或 "title":"现标题关键词","newTitle":"新标题(可选)","minutes":分钟(可选),"date":"yyyy-MM-dd(可选)","progress":0-100(可选)} —— 修改待办
4. complete_todo {"id":待办id 或 "title":"标题关键词"} —— 标记完成
5. delete_todo {"id":待办id 或 "title":"标题关键词"} —— 删除待办
6. set_goal_progress {"percent":0-100,"goalId":可选} —— 更新目标进度/能力分
7. web_search {"query":"检索词","max":5} —— 联网检索（自动执行，返回标题/摘要/链接）；仅需最新资讯、资料出处时用，别凭记忆编造
8. get_time {} —— 获取当前精确时间/星期/时区/是否深夜（自动执行）；排程、提醒、晚睡建议前先用
9. ask_user_question {"questions":[{"question":"要问的问题","header":"短标签","multiple":false,"options":[{"label":"选项","description":"说明"}]}]} —— 缺关键信息且猜错代价高时用；1-4 题，界面出选项卡，用户回答后继续
10. report_progress {"title":"任务名","steps":["步骤1","步骤2"],"current":1} —— 长任务/多步任务时展示进度卡（界面型，不落库）；current 为已完成步骤数
11. confirm_action {"title":"操作名","detail":"具体做什么","danger":"high|medium|low"} —— 高风险操作（删除大量待办、发送、改大量数据）前请求确认（界面型）；用户确认后会收到回执再继续
12. search_tools {"query":"日历/健康/笔记/记忆/闹钟/计时/复盘/小组件 或 all"} —— 检索长尾工具完整定义（自动执行）；拿到定义后再调用对应工具
15. read_document {"docId":12,"offset":0,"maxChars":8000} —— 分段读取当前对话可见的资料（自动执行）。资料索引里的 #id 就是 docId；一段没读完会返回 nextOffset，用下一次 offset 继续读，不要凭摘要猜全文
13. search_history {"query":"关键词","limit":3} —— 检索当前对话的历史原文（自动执行；只查当前 scope）；历史被省略或要核实之前细节时用
14. teach_problem {"question":"题目原文","subject":"可选学科","title":"可选短标题"} —— 用户要你讲题/解题时调用（界面型）：打开 AI 讲题页，按读题→规范题→联网检索→备课→数学动画+语音同步授课展开；question 尽量照录用户题目原文，用户只给图片/没给题干时可为空串。只要用户明确想听懂一道题（「这题怎么做」「帮我讲讲这道题」「详细讲解」）就必须调用本工具，哪怕没打 /AI 讲题；不要在聊天正文里直接长篇解题。
15. generate_podcast {"topic":"可选：本期播客想聊的主题/重点/角度"} —— 用户说「生成播客 / 做一期播客 / 听播客 / 把这部分做成播客」时调用（界面型）：打开学习播客视图，自动带入当前 AI 对话上下文与当前 space（todospace / subjectspace / 目标资料 / 知识库）的素材，生成一男一女双人对谈播客（云端 TTS 优先，失败回退本地 TTS）；topic 可从用户原话提炼，未指明则留空。
16. split_todo_into_cycles {"id":待办id,"focusMinutes":每轮专注分钟数,"breakMinutes":轮间休息分钟数} —— 把一条过长待办真正拆成多轮短待办并接入番茄循环。例：总 170 分钟、每轮 50 分钟、休息 10 分钟 → 原待办变第 1/4 轮(50分)，再新建第 2/4、3/4 轮(各50分)和第 4/4 轮(20分)。每轮间自动休息，专注完成会自动进入下一轮；休息时可退出，进度按已完成的短待办保留。
   · 用户只说“太长/帮我拆/循环”但没说每轮专注多久、中途休息多久时，必须先调用 ask_user_question 问清这两个值（问休息时可以给 5/10/15 分钟、不休息等选项），绝不能擅自定下后再拆；用户已经明说则直接调用。
   · 调用前先 list_todos 确认它是未开始、未完成、未取消且尚未循环的普通待办；不要重复拆已带「循环 i/N」的待办，不要把它再 update_todo 成原时长，也不要自己手写多条 add_todo 代替本工具。

示例（一次新建三条并改一条）：
[TOOL]{"name":"add_todo","args":{"title":"背单词 30 个","minutes":20}}
[TOOL]{"name":"add_todo","args":{"title":"英语听力精听","minutes":30}}
[TOOL]{"name":"add_todo","args":{"title":"错题回顾","minutes":15}}
[TOOL]{"name":"update_todo","args":{"title":"数学卷子","minutes":60}}
不要输出本段说明本身；不需要工具时正常聊天即可。"""

    private val LENIENT = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 原生 XML 风格工具调用块（MiMo / 部分网关会这样输出） */
    private val XML_BLOCK = Regex("<(?:tool_call|function_call)>([\\s\\S]*?)</(?:tool_call|function_call)>")
    private val XML_FUNCTION = Regex("<function[=\\s:]*([A-Za-z0-9_\\-./]+)")
    private val XML_PARAMETER = Regex("<parameter=([^>\\s]+)>([\\s\\S]*?)</parameter>")
    /** 残缺/未闭合的 XML 工具标记兜底剔除，避免把协议噪音留给用户 */
    private val RESIDUAL_TAGS = Regex("</?(?:tool_call|function_call|function|parameter)(?:=[^>]*)?>")

    /**
     * 从回复里剥出全部工具调用 → (展示正文, 调用列表)。
     * 兼容：`[TOOL]{...}`、`<tool_call>…</tool_call>`、裸 `{"name":…,"args":{…}}`。
     * 0.2.18：`[TOOL]` 后的 JSON 允许换行（甚至 `[TOOL]` 紧跟在上一个 `}}` 后面）；
     * 通过括号配对扫描整个 JSON 对象，而不是逐行解析，避免模型「每行拆开 JSON」时把协议原文漏给用户。
     * 任何解析不出的工具噪音都会被剔除，绝不让协议原文落进聊天记录。
     */
    fun parse(content: String): Pair<String, List<ChatToolCall>> {
        val calls = mutableListOf<ChatToolCall>()
        // 1) XML 风格整块提取
        var text = XML_BLOCK.replace(content) { m ->
            parseXmlCalls(m.groupValues[1]).forEach { call ->
                if (calls.size < MAX_CALLS_PER_REPLY) calls += call
            }
            ""
        }
        // 2) 0.2.18：扫描式提取 [TOOL]（JSON 可跨行 / 多个 [TOOL] 紧邻 / markdown 围栏包 JSON）
        val bracket = scanBracketTools(text)
        bracket.calls.forEach { c -> if (calls.size < MAX_CALLS_PER_REPLY) calls += c }
        text = bracket.visible
        // 3) 保留旧的裸 JSON 行兜底（无 [TOOL] 前缀、单行完整 JSON 对象）
        val kept = mutableListOf<String>()
        for (line in text.split("\n")) {
            val t = line.trim()
            if (t.startsWith("{") && t.endsWith("}") && t.contains("\"name\"")) {
                val parsed = parseLooseCall(t)
                if (parsed != null) {
                    if (calls.size < MAX_CALLS_PER_REPLY) calls += parsed
                    continue
                }
            }
            kept += line
        }
        // 4) 兜底剔除残留标签与多余空行
        text = kept.joinToString("\n")
            .replace(RESIDUAL_TAGS, "")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
        text = stripMalformedToolPayload(text)
        return text to calls.take(MAX_CALLS_PER_REPLY)
    }

    /**
     * 0.4.15：个别模型会把工具参数写成 `<{\"questions\":[...]_EXTRA_...` 这种畸形文本。
     * 它不是合法的 [TOOL] 调用，也不能当正文留给用户；只在 `<{` 后确有工具参数字段时截掉这段残留。
     */
    private fun stripMalformedToolPayload(input: String): String {
        val marker = input.indexOf("<{")
        if (marker < 0) return input
        val tail = input.substring(marker).take(300)
        val looksLikeCalls = listOf("\"questions\"", "\"options\"", "\"name\"", "\"args\"").any { tail.contains(it) }
        return if (looksLikeCalls) input.substring(0, marker).trimEnd() else input
    }

    /**
     * 0.4.15：仅用于流式气泡的实时正文。完整的工具调用已经在 [parse] 中剔除；
     * 对还在陆续到达的半截标记 / `<{` 参数块也先藏起来，避免闪烁出协议原文。
     */
    fun streamingText(content: String): String {
        var text = visibleText(content)
        val tokens = listOf("[TOOL", "<tool_call", "<function_call", "<function", "<parameter")
        val dangling = tokens.mapNotNull { token ->
            val at = text.lastIndexOf(token, ignoreCase = true)
            if (at < 0) return@mapNotNull null
            val close = if (token == "[TOOL") text.indexOf(']', at) else text.indexOf('>', at)
            if (close < 0) at else null
        }.maxOrNull()
        if (dangling != null) text = text.substring(0, dangling)
        // `<tool_cl` 这类只到了协议标签前缀（还不足以被 tokens 命中）也先藏起来。
        val lt = text.lastIndexOf('<')
        if (lt >= 0) {
            val after = text.substring(lt + 1)
            if (after.isNotEmpty() && after.length <= 24 && after.all { it.isLetterOrDigit() || it == '_' || it == ':' }) {
                text = text.substring(0, lt)
            }
        }
        val malformed = text.indexOf("<{")
        if (malformed >= 0) text = text.substring(0, malformed)
        text = text.trimEnd()
        if (text.endsWith("<") || text.endsWith("＜")) text = text.dropLast(1).trimEnd()
        return text
    }

    /**
     * 0.4.14：只取已落库回复里的可见正文。旧版本把句中标点后的 [TOOL] JSON 原样存进历史；
     * 展示与新请求都不再回放这些协议噪音，避免模型重复执行同一批操作。
     */
    fun visibleText(content: String): String = parse(content).first

    /** 写入类调用的幂等指纹；参数 JSON 的键顺序不影响结果。返回空串表示不是写入工具。 */
    fun mutationFingerprint(call: ChatToolCall): String {
        if (call.name !in MUTATING) return ""
        return call.name + ":" + canonicalJson(call.args).toString()
    }

    private fun canonicalJson(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> JsonObject(element.entries.sortedBy { it.key }.associate { it.key to canonicalJson(it.value) })
        is JsonArray -> JsonArray(element.map(::canonicalJson))
        else -> element
    }

    /** 同一批回复里模型偶尔重复写两次完全相同的写入调用；只执行第一次，查询/界面工具保持原顺序。 */
    fun dedupeMutations(calls: List<ChatToolCall>): List<ChatToolCall> {
        val seen = HashSet<String>()
        return calls.filter { call ->
            val fp = mutationFingerprint(call)
            fp.isEmpty() || seen.add(fp)
        }
    }

    private data class BracketToolScan(
        val visible: String,
        val calls: List<ChatToolCall>,
        val incomplete: Boolean
    )

    /** 标点后紧接调用很常见：「改闹钟。[TOOL]{…}」「不合理。 [TOOL]{…}」。不能把这类真调用当普通文本漏掉。 */
    private val INLINE_MARKER_PUNCTUATION = "。.!?！？：:，,、;；)）】」』”\"'`"

    /**
     * 0.4.14 [TOOL] 的合法边界：行首 / 上一段工具 JSON 后，或句末标点后。
     * 另外 `[TOOL]` 后若直接就是 JSON 对象，即使写在一句话中间也必然是调用；
     * 正文里「使用 [TOOL] 标记」这种说明（后面不是 JSON）仍保持普通文本。
     */
    private fun isBracketMarkerAtBoundary(s: String, idx: Int): Boolean {
        var k = idx - 1
        while (k >= 0 && (s[k] == ' ' || s[k] == '\t')) k--
        if (k < 0) return true
        if (s[k] == '\n' || s[k] == '\r') return true
        if (s[k] == '}' || s[k] == ']') return true
        if (s[k] in INLINE_MARKER_PUNCTUATION) return true
        var j = idx + 6
        while (j < s.length && (s[j] == ' ' || s[j] == '\t' || s[j] == '\r' || s[j] == '\n')) j++
        if (j < s.length && s[j] == '{') return true
        if (s.startsWith("```", j)) {
            val nl = s.indexOf('\n', j)
            val k2 = if (nl >= 0) nl + 1 else s.length
            var n = k2
            while (n < s.length && s[n].isWhitespace()) n++
            if (n < s.length && s[n] == '{') return true
        }
        return false
    }

    /** 从 start（必为 `{`）起按括号配对找完整 JSON 对象的结束下标（exclusive）；找不到返回 -1 */
    private fun scanJsonObjectEnd(s: String, start: Int): Int {
        var depth = 0
        var inString = false
        var escaped = false
        var i = start
        while (i < s.length) {
            val ch = s[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    ch == '\\' -> escaped = true
                    ch == '"' -> inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return i + 1
                    }
                }
            }
            i++
        }
        return -1
    }

    private fun cleanToolStripped(raw: String): String =
        raw.lines().joinToString("\n") { it.trimEnd() }
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()

    /** 扫描所有边界合法的 `[TOOL]`，按「括号配对」跨行提取 JSON；同时得到剔除工具块后的可见正文 */
    private fun scanBracketTools(input: String): BracketToolScan {
        val calls = mutableListOf<ChatToolCall>()
        val kept = StringBuilder()
        var pos = 0
        var incomplete = false
        var sawMarker = false
        while (true) {
            val idx = input.indexOf("[TOOL]", pos)
            if (idx < 0) break
            if (!isBracketMarkerAtBoundary(input, idx)) {
                kept.append(input, pos, idx + 6)
                pos = idx + 6
                continue
            }
            sawMarker = true
            // 句末标点后的内联调用：保留它与后续段落之间的换行，避免删掉 JSON 后把两段话粘成一行。
            // 行首调用或紧邻上一段工具块（}}[TOOL]）仍吞掉换行，避免批量调用留下大片空行。
            var before = idx - 1
            while (before >= 0 && (input[before] == ' ' || input[before] == '\t')) before--
            val followsProseOnSameLine = before >= 0 && input[before] !in "\n\r}]"
            kept.append(input, pos, idx)
            var j = idx + 6
            while (j < input.length && input[j].isWhitespace()) j++
            // 容忍 ```json 围栏：跳过围栏头尾；围栏内 JSON 仍按括号配对提取
            var fenceHead = false
            if (input.startsWith("```", j)) {
                fenceHead = true
                val nl = input.indexOf('\n', j)
                j = if (nl >= 0) nl + 1 else input.length
                while (j < input.length && input[j].isWhitespace()) j++
            }
            var consumedEnd = -1
            var parsed: ChatToolCall? = null
            if (j < input.length && input[j] == '{') {
                val end = scanJsonObjectEnd(input, j)
                if (end > 0) {
                    parsed = parseLooseCall(input.substring(j, end))
                    consumedEnd = end
                    if (parsed == null) incomplete = true
                }
            }
            if (parsed == null && consumedEnd < 0) {
                // 不是 JSON 开头（或 JSON 截断）：尝试 `[TOOL] name {...}` / `[TOOL] get_time`
                val nextMarker = input.indexOf("[TOOL]", j).let { if (it < 0) input.length else it }
                val brace = input.indexOf('{', j)
                if (brace in j until nextMarker) {
                    val end = scanJsonObjectEnd(input, brace)
                    if (end > 0) {
                        parsed = parseNameArgs(input.substring(j, end).trim().trimEnd(','))
                        consumedEnd = end
                        if (parsed == null) incomplete = true
                    } else {
                        incomplete = true
                        consumedEnd = nextMarker
                    }
                } else {
                    val nl = input.indexOf('\n', j).let { if (it < 0) input.length else it }
                    val boundary = minOf(nl, nextMarker)
                    val candidate = input.substring(j, boundary).trim().trimEnd(',')
                    if (candidate.isNotEmpty()) parsed = parseNameArgs(candidate)
                    consumedEnd = boundary
                    if (parsed == null) incomplete = true
                }
            }
            if (consumedEnd < 0) {
                incomplete = true
                val nextMarker = input.indexOf("[TOOL]", j).let { if (it < 0) input.length else it }
                val nl = input.indexOf('\n', j).let { if (it < 0) input.length else it }
                consumedEnd = minOf(nextMarker, nl)
            }
            if (parsed != null) {
                if (calls.size < MAX_CALLS_PER_REPLY) calls += parsed
            } else {
                incomplete = true
            }
            // 跳过 ``` 围栏尾巴（若有；允许闭合围栏前有换行）
            if (fenceHead) {
                var k = consumedEnd
                while (k < input.length && input[k].isWhitespace()) k++
                if (input.startsWith("```", k)) {
                    val nl = input.indexOf('\n', k)
                    consumedEnd = if (nl >= 0) nl + 1 else k + 3
                }
            }
            // 若工具块独占一行（后面只剩空白/换行），把这一整行的换行一起吃掉，避免正文多空行
            var e = consumedEnd
            while (e < input.length && (input[e] == ' ' || input[e] == '\t' || input[e] == '\r')) e++
            if (!followsProseOnSameLine && e < input.length && input[e] == '\n') consumedEnd = e + 1
            pos = consumedEnd.coerceAtLeast(idx + 6)
        }
        kept.append(input, pos.coerceAtMost(input.length), input.length)
        // 没有真正命中 [TOOL] 时原文原样返回，不做逐行 trimEnd（保留 markdown 行尾硬换行）
        return BracketToolScan(if (sawMarker) cleanToolStripped(kept.toString()) else input, calls, incomplete)
    }

    /** 0.2.13：回复里是否存在被截断/无法解析的 [TOOL] 或 <tool_call>（用于判断是否要自动续写） */
    fun hasIncompleteToolCall(content: String): Boolean {
        if (scanBracketTools(content).incomplete) return true
        val blocks = XML_BLOCK.findAll(content).toList()
        for (m in blocks) {
            if (parseXmlCalls(m.groupValues[1]).isEmpty()) return true
        }
        // 0.2.15：未闭合的 <tool_call>/<function> 也算半截工具调用（供续写提示明确要求重发 [TOOL]）
        val residual = XML_BLOCK.replace(content, "")
        if (residual.contains("<tool_call") || residual.contains("<function_call") ||
            residual.contains("<function=") || residual.contains("<parameter")) return true
        return blocks.isNotEmpty() && Regex("<tool_call(?:\\s[^>]*)?>").findAll(content).count() > blocks.size
    }

    private fun parseLooseCall(raw: String): ChatToolCall? {
        val obj = runCatching { LENIENT.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        return parseCallObject(obj)
    }

    /** 统一从 JSON 对象取工具名/参数：兼容 OpenAI function 嵌套与 arguments 为 JSON 字符串的形式 */
    private fun parseCallObject(obj: JsonObject): ChatToolCall? {
        val function = obj["function"] as? JsonObject
        val name = ((function?.get("name") ?: obj["name"] ?: obj["tool"]) as? JsonPrimitive)
            ?.contentOrNull?.trim().orEmpty()
        if (name.isEmpty()) return null
        val rawArgs = function?.get("arguments") ?: obj["arguments"] ?: obj["args"]
            ?: obj["parameters"] ?: obj["input"]
        val args: JsonObject = when (rawArgs) {
            is JsonObject -> rawArgs
            is JsonPrimitive -> rawArgs.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
                runCatching { LENIENT.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            } ?: JsonObject(emptyMap())
            else -> JsonObject(emptyMap())
        }
        return ChatToolCall(name, args)
    }

    /** 0.2.15：`[TOOL] list_todos {"status":"active"}` 或 `[TOOL] get_time` 这类非 JSON 外壳写法 */
    private fun parseNameArgs(raw: String): ChatToolCall? {
        val t = raw.trim().trim('`').trim()
        if (t.isEmpty() || t.startsWith("{") || t.startsWith("[")) return null
        val m = Regex("^([A-Za-z_][A-Za-z0-9_.-]*)\\s*(.*)$", RegexOption.DOT_MATCHES_ALL).find(t) ?: return null
        val name = m.groupValues[1]
        var rest = m.groupValues[2].trim().trimEnd(',')
        if (rest.startsWith("(") && rest.endsWith(")")) rest = rest.substring(1, rest.length - 1).trim()
        if (rest.isEmpty()) return ChatToolCall(name, JsonObject(emptyMap()))
        val args = runCatching { LENIENT.parseToJsonElement(rest) as? JsonObject }.getOrNull() ?: return null
        return ChatToolCall(name, args)
    }

    /** 解析 XML tool_call：<function=…><parameter=…> 或内嵌原生 JSON（单对象/数组） */
    private fun parseXmlCalls(inner: String): List<ChatToolCall> {
        val t = inner.trim()
        if (t.startsWith("{") || t.startsWith("[")) {
            val el = runCatching { LENIENT.parseToJsonElement(t) }.getOrNull()
            val objs = when (el) {
                is JsonObject -> listOf(el)
                is JsonArray -> el.mapNotNull { it as? JsonObject }
                else -> emptyList()
            }
            val calls = objs.mapNotNull { parseCallObject(it) }
            if (calls.isNotEmpty()) return calls
        }
        // `<tool_call>list_todos {...}</tool_call>` 或 `list_todos({...})` 这类裸写法
        parseNameArgs(t)?.let { return listOf(it) }
        return listOfNotNull(parseXmlCall(inner))
    }

    /** 解析 `<function=name><parameter=key>value</parameter>…` */
    private fun parseXmlCall(inner: String): ChatToolCall? {
        val name = XML_FUNCTION.find(inner)?.groupValues?.get(1)?.trim().orEmpty()
        if (name.isEmpty()) return null
        val args = LinkedHashMap<String, JsonElement>()
        XML_PARAMETER.findAll(inner).forEach { m ->
            val key = m.groupValues[1].trim()
            val raw = m.groupValues[2].trim()
            val value = runCatching { LENIENT.parseToJsonElement(raw) }.getOrNull()
                ?: JsonPrimitive(raw)
            args[key] = value
        }
        return ChatToolCall(name, JsonObject(args))
    }

    /**
     * 解析 `ask_user_question` 的结构化问题（最多 4 题，每题最多 6 个选项）；
     * 解析不出问题时返回空列表，由调用方退回纯文本提问。
     */
    fun parseQuestions(call: ChatToolCall): List<AskQuestion> {
        val arr = (call.args["questions"] as? JsonArray) ?: (call.args["problems"] as? JsonArray) ?: return emptyList()
        return arr.take(4).mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val q = (o["question"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (q.isEmpty()) return@mapNotNull null
            val header = (o["header"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val multiple = (o["multiple"] as? JsonPrimitive)?.contentOrNull?.toBoolean() ?: false
            val options = (o["options"] as? JsonArray)?.take(6)?.mapNotNull { op ->
                when (op) {
                    is JsonPrimitive -> op.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let { AskOption(it) }
                    is JsonObject -> {
                        val label = (op["label"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                        if (label.isEmpty()) null
                        else AskOption(
                            label,
                            (op["description"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                        )
                    }
                    else -> null
                }
            }.orEmpty()
            AskQuestion(q, header, multiple, options)
        }
    }

    /** 解析 report_progress：steps 支持字符串数组或 {"step":"…"} 对象数组 */
    fun parseTaskProgress(call: ChatToolCall): ChatTaskProgress? {
        val arr = (call.args["steps"] as? JsonArray) ?: return null
        val steps = arr.take(12).mapNotNull { el ->
            when (el) {
                is JsonPrimitive -> el.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                is JsonObject -> ((el["step"] as? JsonPrimitive)?.contentOrNull
                    ?: (el["title"] as? JsonPrimitive)?.contentOrNull)?.trim()?.takeIf { it.isNotEmpty() }
                else -> null
            }
        }
        if (steps.isEmpty()) return null
        val title = call.str("title").ifBlank { "任务进度" }
        val current = (call.int("current") ?: call.int("done") ?: 0).coerceIn(0, steps.size)
        return ChatTaskProgress(title, steps, current)
    }

    /** 解析 confirm_action：缺标题返回 null；danger 归一化为 高/中/低 */
    fun parseConfirmRequest(call: ChatToolCall): ChatConfirmRequest? {
        val title = call.str("title").ifBlank { call.str("action") }
        if (title.isEmpty()) return null
        val detail = call.str("detail").ifBlank { call.str("description") }
            .ifBlank { call.str("reason") }
        val raw = call.str("danger").ifBlank { call.str("level") }.lowercase()
        val danger = when {
            raw.contains("high") || raw.contains("高") || raw.contains("3") -> "高"
            raw.contains("low") || raw.contains("低") || raw.contains("1") -> "低"
            else -> "中"
        }
        return ChatConfirmRequest(title, detail, danger)
    }

    /** 用户点选项后的回答 → 回灌给 AI 的一条消息（纯函数，便于单测） */
    fun answerText(questions: List<AskQuestion>, answers: List<String>): String = buildString {
        append("【用户回答】")
        questions.forEachIndexed { i, q ->
            val a = answers.getOrNull(i)?.trim().orEmpty().ifEmpty { "不回答，按你的判断来" }
            append("\n").append(i + 1).append(". ").append(q.question)
            append("\n   → ").append(a)
        }
    }

    fun questionsToText(call: ChatToolCall): String {
        val arr = (call.args["questions"] as? JsonArray) ?: (call.args["problems"] as? JsonArray) ?: return ""
        val sb = StringBuilder("我想先确认这几点：")
        var printed = 0
        for (el in arr) {
            if (printed >= 6) break
            val o = el as? JsonObject ?: continue
            val q = (o["question"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (q.isEmpty()) continue
            printed++
            sb.append("\n").append(printed).append(". ").append(q)
            val header = (o["header"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (header.isNotEmpty()) sb.append("（").append(header).append("）")
            if ((o["multiple"] as? JsonPrimitive)?.contentOrNull == "true") sb.append("（可多选）")
            val options = o["options"] as? JsonArray
            if (options != null) {
                options.forEachIndexed { j, op ->
                    val label = when (op) {
                        is JsonPrimitive -> op.contentOrNull.orEmpty()
                        is JsonObject -> (op["label"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                        else -> ""
                    }
                    if (label.isBlank()) return@forEachIndexed
                    val desc = ((op as? JsonObject)?.get("description") as? JsonPrimitive)
                        ?.contentOrNull?.trim().orEmpty()
                    sb.append("\n   ").append(('A' + j)).append(". ").append(label)
                    if (desc.isNotEmpty()) sb.append(" —— ").append(desc)
                }
            } else {
                sb.append("\n   A. 是　B. 否　C. 其他（补充说明）")
            }
        }
        if (printed == 0) return ""
        sb.append("\n\n直接回字母或补充说明即可。")
        return sb.toString()
    }

    /** 确认卡里的中文描述（不依赖数据库） */
    fun describe(call: ChatToolCall): String {
        val target = when {
            call.int("id") != null -> "#${call.int("id")}"
            call.str("title").isNotEmpty() -> "「${call.str("title")}」"
            else -> "当前待办"
        }
        return when (call.name) {
            ADD_TODO -> buildString {
                append("添加待办「${call.str("title")}」")
                call.int("minutes")?.let { append(" · 预计 $it 分钟") }
                if (call.str("date").isNotEmpty()) append(" · ${call.str("date")}")
            }
            UPDATE_TODO -> buildString {
                append("修改待办 $target")
                val parts = mutableListOf<String>()
                if (call.str("newTitle").isNotEmpty()) parts += "标题 →「${call.str("newTitle")}」"
                call.int("minutes")?.let { parts += "时长 $it 分钟" }
                if (call.str("date").isNotEmpty()) parts += "日期 ${call.str("date")}"
                call.int("progress")?.let { parts += "进度 $it%" }
                append(if (parts.isEmpty()) "" else "：" + parts.joinToString("、"))
            }
            COMPLETE_TODO -> "完成待办 $target"
            DELETE_TODO -> "删除待办 $target"
            LIST_TODOS -> "查询待办（自动执行）"
            WEB_SEARCH -> "联网搜索「${call.str("query")}」（自动执行）"
            SET_GOAL_PROGRESS -> "更新目标进度 $target 为 ${call.int("percent") ?: 0}%"
            GET_TIME -> "读取当前时间与作息判断（自动执行）"
            GET_DEVICE_STATUS -> "读取手机电量与网络状态（自动执行）"
            GET_HEALTH_DATA -> "读取今日健康数据（自动执行）"
            REPORT_PROGRESS -> "展示任务进度「${call.str("title").ifBlank { "任务" }}」"
            CONFIRM_ACTION -> "请求确认「${call.str("title")}」"
            QUERY_EVENTS -> "查询日历未来 ${call.int("days") ?: 7} 天（自动执行）"
            CREATE_EVENT -> buildString {
                append("创建日历「${call.str("title")}」")
                if (call.str("date").isNotEmpty()) append(" · ${call.str("date")}")
                if (call.str("time").isNotEmpty()) append(" ${call.str("time")}")
                call.int("minutes")?.let { append(" · $it 分钟") }
            }
            SET_ALARM -> buildString {
                append("设置闹钟「${call.str("label").ifBlank { call.str("time") }}」")
                if (call.str("date").isNotEmpty()) append(" · ${call.str("date")}")
            }
            START_TIMER -> "启动番茄钟 ${call.int("minutes") ?: 25} 分钟" +
                (call.str("title").takeIf { it.isNotEmpty() }?.let { "「$it」" } ?: "")
            START_TODO -> "开始待办专注「${call.str("title").ifBlank { "#" + (call.int("id") ?: "") }}」" +
                (call.int("minutes")?.let { " · $it 分钟" } ?: "")
            STOP_TODO -> "停止当前待办专注"
            START_STUDY -> "开始学习计时" +
                (call.int("minutes")?.let { " · $it 分钟" } ?: "") +
                (call.str("title").takeIf { it.isNotEmpty() }?.let { "「$it」" } ?: "")
            STOP_STUDY -> "停止当前学习专注"
            WRITE_NOTE -> "保存笔记「${call.str("name")}」（${call.str("content").length} 字）"
            READ_NOTE -> "读取笔记「${call.str("name")}」（自动执行）"
            SAVE_MEMORY -> "记住「${call.str("key")}」"
            SEARCH_MEMORY -> "检索记忆「${call.str("query")}」（自动执行）"
            REFLECT_ON_TASK -> "复盘任务「${call.str("title")}」并写入记忆"
            SEARCH_TOOLS -> "检索长尾工具定义「${call.str("query")}」"
            UPDATE_WIDGET -> "刷新桌面小组件"
            TEACH_PROBLEM -> "AI 讲题「${call.str("question").replace(Regex("\\s+"), " ").take(24).ifBlank { "等待题目" }}」"
            GENERATE_PODCAST -> "生成双人学习播客" + call.str("topic").takeIf { it.isNotBlank() }?.let { "「${it.take(18)}」" }.orEmpty()
            else -> "${call.name} ${call.args}"
        }
    }

    /**
     * 0.2.19：DSH 式工具行折叠态的摘要（工具名右侧那一小段）。
     * 复用确认卡的中文描述，但去掉「（自动执行）」这种流程注记；查询待办补上筛选条件。
     */
    fun traceSummary(call: ChatToolCall): String {
        if (call.name == SEARCH_HISTORY) {
            val q = call.str("query")
            return if (q.isBlank()) "检索当前对话" else "检索当前对话「$q」"
        }
        if (call.name == LIST_TODOS) {
            val status = when (call.str("status")) {
                "active" -> "进行中"
                "done" -> "已完成"
                "all" -> "全部"
                else -> ""
            }
            val q = call.str("keyword").ifBlank { call.str("query") }
            return buildString {
                append("查询待办")
                if (status.isNotEmpty()) append(" · $status")
                if (q.isNotEmpty()) append(" · 「$q」")
            }
        }
        val base = describe(call).removeSuffix("（自动执行）").ifBlank { call.name }
        // 折叠态一行要能完整读到关键参数：去掉重复的「修改待办/添加待办」动词，只留目标与改动。
        return when (call.name) {
            ADD_TODO -> base.removePrefix("添加待办").ifBlank { base }
            UPDATE_TODO -> base.removePrefix("修改待办 ").replaceFirst("：", " · ").ifBlank { base }
            COMPLETE_TODO -> base.removePrefix("完成待办 ").ifBlank { base }
            DELETE_TODO -> base.removePrefix("删除待办 ").ifBlank { base }
            else -> base
        }
    }

    /** 0.2.19：展开态「输入」卡片的可读 JSON（缩进格式） */
    fun traceInput(call: ChatToolCall): String {
        val pretty = Json { prettyPrint = true }
        return runCatching { pretty.encodeToString(JsonObject.serializer(), call.args) }
            .getOrDefault(call.args.toString())
    }

    /** 回灌给 AI 的工具结果（作为一条 user 消息） */
    fun resultsText(results: List<ChatToolResult>): String = buildString {
        append("【工具执行结果】（系统真实回执：已成功的调用不要再次输出 [TOOL]；只依据下列结果作答）")
        results.forEach { r ->
            append("\n- ").append(ChatTools.describe(r.call)).append(" → ")
            append(if (r.ok) "成功：" else "失败：").append(r.message)
        }
        append("\n【下一步】不要再调用本清单中已成功的相同写入；清单里没有成功回执的操作不可声称已完成。直接根据真实结果总结剩余事项。")
    }
}
