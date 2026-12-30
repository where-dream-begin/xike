package com.tomato.clock.ui.screens.workspace

import android.content.ClipData
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropSource
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.DragAndDropTransferData
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tomato.clock.data.db.WORKSPACE_DOC_DIALOG_CHARS
import com.tomato.clock.data.db.WorkspaceDocEntity
import com.tomato.clock.data.repository.SubjectNames
import com.tomato.clock.di.appContainer
import com.tomato.clock.domain.strict.StrictExternalFlow
import com.tomato.clock.domain.workspace.ParseStage
import com.tomato.clock.domain.workspace.SubjectOrganizer
import com.tomato.clock.domain.workspace.WorkspaceFileParser
import com.tomato.clock.domain.workspace.WorkspaceParseProgress
import com.tomato.clock.ui.components.GlassPillButton
import com.tomato.clock.ui.components.GlassPrimaryButton
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.InkMarkdownText
import com.tomato.clock.ui.components.InkTag
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.components.InkTopbar
import com.tomato.clock.ui.theme.rememberGlassPalette
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val DOC_DRAG_PREFIX = "tomato-clock-workspace-doc:"

/**
 * 0.4.9 我的文件：按学科组织全部 workspace 文档。
 *
 * 相比只读列表，这里支持：新建空学科 / 改名、导入资料到指定学科、长按文档拖动归类、
 * 多选后移动、交给管家 AI 看内容自动分诊，以及直接编辑 Markdown 全文。
 */
@Composable
fun WorkspaceScreen(onClose: () -> Unit, onOpenSubjectChat: (String) -> Unit) {
    val context = LocalContext.current
    val container = context.appContainer
    val scope = rememberCoroutineScope()
    val docs by container.workspaceRepository.observeAll().collectAsState(initial = emptyList())
    val subjectRows by container.subjectRepository.observeAll().collectAsState(initial = emptyList())
    val allTodos by container.pomodoroContainer.todoRepository.observeTodos().collectAsState(initial = emptyList())
    var selected by remember { mutableStateOf<WorkspaceDocEntity?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    var createSubjectOpen by remember { mutableStateOf(false) }
    var renameSubject by remember { mutableStateOf<String?>(null) }
    var nameError by remember { mutableStateOf<String?>(null) }
    var moveIds by remember { mutableStateOf<Set<Long>?>(null) }
    var moveError by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    var importProgress by remember { mutableStateOf<WorkspaceParseProgress?>(null) }
    var uploadText by remember { mutableStateOf("") }
    var organizing by remember { mutableStateOf(false) }
    // 文件选择器是异步回调：记住这次是从哪个学科卡片发起的，避免全部误归到未分学科。
    var pendingImportSubject by remember { mutableStateOf("") }

    val subjectNames: List<String> = remember(subjectRows, docs, allTodos) {
        buildList {
            addAll(subjectRows.map { SubjectNames.clean(it.name) })
            addAll(docs.map { SubjectNames.clean(it.subject) })
            addAll(allTodos.map { SubjectNames.clean(it.subject) })
        }.filter { it.isNotEmpty() && it != SubjectNames.UNASSIGNED }.distinctBy { it.lowercase() }.sorted()
    }
    val groups: List<Pair<String, List<WorkspaceDocEntity>>> = remember(docs, subjectNames) {
        val bySubject = docs.groupBy { SubjectNames.clean(it.subject).ifBlank { SubjectNames.UNASSIGNED } }
        subjectNames.map { it to (bySubject[it].orEmpty()) } + (SubjectNames.UNASSIGNED to bySubject[SubjectNames.UNASSIGNED].orEmpty())
    }
    val inboxDocs = docs.filter { SubjectNames.clean(it.subject).ifBlank { SubjectNames.UNASSIGNED } == SubjectNames.UNASSIGNED }
    val organizer = remember(container) { SubjectOrganizer(container.aiClient) }

    suspend fun importUris(uris: List<Uri>, target: String) {
        if (uris.isEmpty() || importing) return
        importing = true
        var ok = 0
        val failed = ArrayList<String>()
        try {
            uris.forEachIndexed { index, uri ->
                uploadText = "正在读取 ${index + 1}/${uris.size} · ${uri.lastPathSegment?.substringAfterLast('/') ?: "资料"}"
                try {
                    val parser = WorkspaceFileParser(context, container.aiClient, container.lectureOcrClient)
                    val parsed = parser.parse(uri, target.ifBlank { "未分科" }, onProgress = { p ->
                        scope.launch { importProgress = p }
                    })
                    if (parsed.ok) {
                        container.workspaceRepository.addSource(
                            todoId = null, goalId = null, subject = target,
                            kind = parsed.kind, title = parsed.title, content = parsed.content,
                            tags = "学科:${target.ifBlank { "待分诊" }},格式:${parsed.formatLabel.ifBlank { "资料" }},转换:Markdown",
                            sourceName = parsed.title, now = System.currentTimeMillis()
                        )
                        if (target.isNotBlank()) container.subjectRepository.ensure(target)
                        ok++
                    } else failed += parsed.title.ifBlank { "资料 ${index + 1}" } + "：" + parsed.message
                } catch (e: Exception) {
                    failed += "资料 ${index + 1}：${e.message ?: "导入失败"}"
                }
            }
        } finally {
            importing = false
            importProgress = null
            uploadText = ""
        }
        notice = buildString {
            if (ok > 0) append("已导入 $ok 份资料").append(if (target.isBlank()) "到未分学科，可点「管家分诊」自动归类" else "到「$target」")
            if (failed.isNotEmpty()) {
                if (ok > 0) append("。")
                append(failed.joinToString("；").take(360))
            }
        }.ifBlank { "没有导入任何文件" }
    }

    val documentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        StrictExternalFlow.end()
        val target = pendingImportSubject
        pendingImportSubject = ""
        if (uris.isNotEmpty()) scope.launch { importUris(uris, target) }
    }

    fun classifyInbox() {
        if (organizing || importing) return
        val candidates = inboxDocs
        if (candidates.isEmpty()) { notice = "没有待分诊的资料。已归类的文件可以长按拖到别的学科调整。"; return }
        organizing = true
        notice = "管家正在阅读 ${candidates.size} 份资料的内容并判断学科…"
        scope.launch {
            try {
                val plan = organizer.plan(candidates, subjectNames)
                var moved = 0
                val failures = ArrayList<String>(plan.errors)
                plan.assignments.forEachIndexed { index, a ->
                    uploadText = "管家归档 ${index + 1}/${plan.assignments.size} · ${a.subject}"
                    val err = container.subjectRepository.moveDocument(a.docId, a.subject)
                    if (err == null) moved++ else failures += err
                }
                if (moved > 0) {
                    val created = plan.assignments.map { SubjectNames.clean(it.subject) }.filter { s -> subjectNames.none { it.equals(s, ignoreCase = true) } }.distinct()
                    notice = "管家按内容归档了 $moved 份资料" + if (created.isNotEmpty()) "，新建学科：${created.joinToString("、")}" else ""
                } else {
                    notice = if (failures.isNotEmpty()) "分诊未完成：${failures.joinToString("；").take(420)}" else "管家没有给出可用的归类建议，请稍后重试"
                }
                if (moved > 0 && failures.isNotEmpty()) notice = (notice.orEmpty() + "；另有 ${failures.size} 项未完成：" + failures.joinToString("；").take(240))
                selectedIds = emptySet()
            } catch (e: Exception) {
                notice = "分诊失败：${e.message ?: "未知错误"}"
            } finally {
                organizing = false
                uploadText = ""
            }
        }
    }

    fun moveDocuments(ids: Set<Long>, target: String) {
        if (ids.isEmpty()) return
        scope.launch {
            var moved = 0
            var error: String? = null
            ids.forEach { id ->
                val err = container.subjectRepository.moveDocument(id, target)
                if (err == null) moved++ else error = err
            }
            if (error == null) {
                notice = "已把 $moved 份资料移到「${SubjectNames.clean(target).ifBlank { SubjectNames.UNASSIGNED }}」"
                moveIds = null
                moveError = null
                selectedIds = selectedIds - ids
            } else {
                moveError = error
                if (moved > 0) notice = "已移动 $moved 份"
            }
        }
    }

    // 外部文件拖入卡片后直接按目标学科解析；同一套解析器与导入入口共享，格式支持完全一致。
    fun importDropped(uris: List<Uri>, target: String) {
        if (uris.isEmpty()) { notice = "没有读取到拖入的文件"; return }
        scope.launch { importUris(uris, target) }
    }

    Column(Modifier.fillMaxSize()) {
        InkTopbar(title = "我的文件", onBack = onClose)
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassPrimaryButton(text = if (importing) "导入中…" else "＋ 导入资料", enabled = !importing && !organizing, onClick = {
                    importProgress = null
                    notice = null
                    pendingImportSubject = ""
                    StrictExternalFlow.begin()
                    documentPicker.launch(arrayOf("*/*"))
                })
                GlassPillButton(text = "＋ 新建学科", enabled = !importing, onClick = { nameError = null; createSubjectOpen = true })
                GlassPillButton(
                    text = if (organizing) "管家分诊中…" else "✦ 管家分诊" + if (inboxDocs.isNotEmpty()) " ${inboxDocs.size}" else "",
                    enabled = !organizing && !importing && inboxDocs.isNotEmpty(),
                    onClick = { classifyInbox() }
                )
            }
            Text(
                "长按资料拖到学科卡片即可归类；也可以多选后移动。新导入先放「未分学科」，交给管家 AI 看内容自动分区。",
                fontSize = 11.5.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (importing) {
                val p = importProgress
                val stage = when (p?.stage) {
                    ParseStage.READING -> "读取文件"
                    ParseStage.CONVERTING -> "转换 Markdown"
                    ParseStage.ANALYZING -> "识别扫描件/图片"
                    ParseStage.SAVING -> "写入知识库"
                    ParseStage.DONE -> "解析完成"
                    ParseStage.FAILED -> "解析遇到问题"
                    null -> "准备导入"
                }
                GlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(uploadText.ifBlank { "正在导入资料…" }, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(stage + if (p?.message?.isNotBlank() == true) " · " + p.message else "", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            } else if (organizing) {
                GlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(18.dp)) {
                    Text(uploadText.ifBlank { "管家正在看每份资料的内容，按学科自动归档…" }, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(12.dp))
                }
            }
            notice?.let { msg ->
                GlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(18.dp)) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.Top) {
                        Text(msg, fontSize = 12.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        Text("关闭", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { notice = null }.padding(4.dp))
                    }
                }
            }
            if (selectedIds.isNotEmpty()) {
                GlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(18.dp)) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("已选 ${selectedIds.size} 份资料", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        GlassPillButton(text = "移到学科", onClick = { moveError = null; moveIds = selectedIds })
                        Spacer(Modifier.width(8.dp))
                        GlassPillButton(text = "取消选择", onClick = { selectedIds = emptySet() })
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (docs.isEmpty() && subjectNames.isEmpty()) {
                item("empty-hint") {
                    GlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(22.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("还没有知识文档", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                            Text("点上方「导入资料」，Word、PDF、PPT、Excel、图片、Markdown 等都会转为 Markdown 存入这里；也可以先新建一个空学科，再拖文件进去。", fontSize = 12.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            items(groups, key = { it.first }) { (subject, list) ->
                SubjectSection(
                    subject = subject,
                    docs = list,
                    totalDocs = docs.size,
                    selectedIds = selectedIds,
                    busy = importing || organizing,
                    onOpenDoc = { selected = it },
                    onToggleSelect = { id -> selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id },
                    onRename = { nameError = null; renameSubject = subject },
                    onCreateOrChat = { onOpenSubjectChat(if (subject == SubjectNames.UNASSIGNED) "" else subject) },
                    onClassify = { classifyInbox() },
                    onImportHere = {
                        if (!importing) {
                            StrictExternalFlow.begin()
                            // 目标为未分学科时，全局文件选择器导入后同样进入未分学科。
                            pendingImportSubject = if (subject == SubjectNames.UNASSIGNED) "" else subject
                            documentPicker.launch(arrayOf("*/*"))
                        }
                    },
                    onMove = { doc -> moveError = null; moveIds = setOf(doc.id) },
                    onDropLocal = { docId -> moveDocuments(setOf(docId), if (subject == SubjectNames.UNASSIGNED) "" else subject) },
                    onDropUris = { uris -> importDropped(uris, if (subject == SubjectNames.UNASSIGNED) "" else subject) }
                )
            }
            item("bottom-space") { Spacer(Modifier.height(18.dp)) }
        }
    }

    if (createSubjectOpen) {
        NameDialog(
            title = "新建学科", initial = "", confirmLabel = "创建",
            hint = "例如：数学、英语、物理。空学科也可以先建好，再把文件拖进来。",
            error = nameError,
            onDismiss = { createSubjectOpen = false; nameError = null },
            onSubmit = { input ->
                scope.launch {
                    val err = container.subjectRepository.create(input)
                    if (err == null) { notice = "已新建学科「${SubjectNames.clean(input)}」"; createSubjectOpen = false; nameError = null }
                    else nameError = err
                }
            }
        )
    }
    renameSubject?.let { old ->
        NameDialog(
            title = "编辑学科名", initial = old, confirmLabel = "保存新名字",
            hint = "改名会同步本学科的资料、待办、笔记、复习卡与学科对话，原文件内容不会变。",
            error = nameError,
            onDismiss = { renameSubject = null; nameError = null },
            onSubmit = { input ->
                scope.launch {
                    val err = container.subjectRepository.rename(old, input)
                    if (err == null) { notice = "已把「$old」改名为「${SubjectNames.clean(input)}」"; renameSubject = null; nameError = null }
                    else nameError = err
                }
            }
        )
    }
    moveIds?.let { ids ->
        MoveDialog(
            docs = docs.filter { it.id in ids }, subjects = subjectNames, error = moveError,
            onDismiss = { moveIds = null; moveError = null },
            onMove = { target -> moveDocuments(ids, target) }
        )
    }

    selected?.let { doc ->
        WorkspaceDocDialog(doc = doc, onDismiss = { selected = null }, onSaved = { selected = it })
    }
}

@Composable
private fun SubjectSection(
    subject: String,
    docs: List<WorkspaceDocEntity>,
    totalDocs: Int,
    selectedIds: Set<Long>,
    busy: Boolean,
    onOpenDoc: (WorkspaceDocEntity) -> Unit,
    onToggleSelect: (Long) -> Unit,
    onRename: () -> Unit,
    onCreateOrChat: () -> Unit,
    onClassify: () -> Unit,
    onImportHere: () -> Unit,
    onMove: (WorkspaceDocEntity) -> Unit,
    onDropLocal: (Long) -> Unit,
    onDropUris: (List<Uri>) -> Unit
) {
    val p = rememberGlassPalette()
    val isInbox = subject == SubjectNames.UNASSIGNED
    val hover = remember(subject) { mutableStateOf(false) }
    val latestDropLocal by rememberUpdatedState(onDropLocal)
    val latestDropUris by rememberUpdatedState(onDropUris)
    val target = remember(subject) {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) { hover.value = true }
            override fun onExited(event: DragAndDropEvent) { hover.value = false }
            override fun onEnded(event: DragAndDropEvent) { hover.value = false }
            override fun onDrop(event: DragAndDropEvent): Boolean {
                hover.value = false
                val clip = event.toAndroidDragEvent().clipData ?: return false
                localDocId(clip)?.let { id -> latestDropLocal(id); return true }
                val uris = droppedUris(clip)
                if (uris.isNotEmpty()) { latestDropUris(uris); return true }
                return false
            }
        }
    }
    GlassSurface(
        modifier = Modifier.fillMaxWidth().dragAndDropTarget(
            shouldStartDragAndDrop = { event ->
                val d = event.toAndroidDragEvent().clipData?.description
                d?.hasMimeType("text/plain") == true || d?.hasMimeType("text/uri-list") == true || d?.hasMimeType("text/*") == true
            },
            target = target
        ),
        shape = RoundedCornerShape(22.dp), strong = hover.value, elevated = hover.value
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(subject, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = p.text)
                        if (!isInbox) {
                            Spacer(Modifier.width(7.dp))
                            Text("改名", fontSize = 12.sp, color = p.accent, modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onRename).padding(horizontal = 7.dp, vertical = 5.dp))
                        }
                    }
                    Text(
                        (if (isInbox) "待整理" else "subjectspace") + " · ${docs.size} 份" + if (hover.value) " · 松手放到这里" else if (docs.isEmpty()) " · 拖文件到这里" else "",
                        fontSize = 11.sp, color = p.muted
                    )
                }
                GlassPillButton(
                    text = if (isInbox) "✦ 管家分诊" else "问学科 AI",
                    enabled = !busy,
                    onClick = if (isInbox) onClassify else onCreateOrChat
                )
            }
            if (docs.isEmpty()) {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, p.chipBorder, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 13.dp)
                ) {
                    Text(if (isInbox) "所有资料都已分好学科，或还没有新资料。" else "这个学科还是空的。点「导入到这」或把文件拖到这张卡片。", fontSize = 12.sp, color = p.muted)
                }
            } else {
                docs.sortedWith(compareBy<WorkspaceDocEntity> { if (it.kind == "summary") 0 else 1 }.thenByDescending { it.updatedAt }).forEach { doc ->
                    WorkspaceDocRow(
                        doc = doc,
                        checked = doc.id in selectedIds,
                        onCheckedChange = { onToggleSelect(doc.id) },
                        onClick = { onOpenDoc(doc) },
                        onMove = { onMove(doc) }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!isInbox) {
                    GlassPillButton(text = "＋ 导入到这", enabled = !busy, onClick = onImportHere)
                } else {
                    Text("把新资料拖到任意学科卡片即可直接归档", fontSize = 11.sp, color = p.muted)
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WorkspaceDocRow(
    doc: WorkspaceDocEntity,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onClick: () -> Unit,
    onMove: () -> Unit
) {
    val p = rememberGlassPalette()
    val isSummary = doc.kind == "summary"
    val dragged = rememberUpdatedState(doc.id)
    GlassSurface(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).dragAndDropSource(
            drawDragDecoration = {},
            block = {
                detectTapGestures(onLongPress = {
                    startTransfer(
                        DragAndDropTransferData(
                            clipData = ClipData.newPlainText("习刻资料", DOC_DRAG_PREFIX + dragged.value)
                        )
                    )
                })
            }
        ),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = checked, onCheckedChange = onCheckedChange)
                Column(Modifier.weight(1f).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        InkTag(text = if (isSummary) "完成总结 MD" else if (doc.kind == "photo") "照片笔记" else "资料", kind = if (isSummary) InkToneKind.Success else InkToneKind.Info)
                        Spacer(Modifier.width(8.dp))
                        Text(doc.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    }
                    Text(
                        text = doc.content.replace("\n", " ").take(110),
                        fontSize = 12.5.sp, lineHeight = 19.sp, color = p.muted, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "标签 · " + doc.tags.ifBlank { "无" },
                            fontSize = 10.5.sp, color = p.accent, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(doc.updatedAt)), fontSize = 10.5.sp, color = p.muted)
                    }
                }
                Text("移动", fontSize = 12.sp, color = p.accent, modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onMove).padding(7.dp))
            }
        }
    }
}

private fun localDocId(clip: ClipData): Long? {
    for (i in 0 until clip.itemCount) {
        val text = clip.getItemAt(i).text?.toString().orEmpty()
        if (text.startsWith(DOC_DRAG_PREFIX)) return text.removePrefix(DOC_DRAG_PREFIX).toLongOrNull()
    }
    return null
}

private fun droppedUris(clip: ClipData): List<Uri> {
    val out = LinkedHashSet<Uri>()
    for (i in 0 until clip.itemCount) {
        val item = clip.getItemAt(i)
        item.uri?.let { out += it; continue }
        val s = item.text?.toString()?.trim().orEmpty()
        if (s.startsWith("content://") || s.startsWith("file://")) runCatching { out += Uri.parse(s) }
    }
    return out.toList()
}

@Composable
private fun NameDialog(
    title: String, initial: String, confirmLabel: String, hint: String, error: String?,
    onDismiss: () -> Unit, onSubmit: (String) -> Unit
) {
    val p = rememberGlassPalette()
    var value by remember(initial, title) { mutableStateOf(initial) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(p.scrim).imePadding().padding(22.dp), contentAlignment = Alignment.Center) {
            GlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(26.dp), strong = true, elevated = true) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    Text(title, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = p.text)
                    Text(hint, fontSize = 12.sp, lineHeight = 19.sp, color = p.muted)
                    BasicTextField(
                        value = value, onValueChange = { if (it.length <= 40) value = it },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 16.sp, color = p.text, fontWeight = FontWeight.Medium),
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.chipFill).border(1.dp, p.chipBorder, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 12.dp),
                        decorationBox = { inner ->
                            Box { if (value.isBlank()) Text("输入学科名", fontSize = 16.sp, color = p.muted); inner() }
                        }
                    )
                    error?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.weight(1f))
                        GlassPillButton(text = "取消", onClick = onDismiss)
                        GlassPrimaryButton(text = confirmLabel, enabled = value.isNotBlank(), onClick = { onSubmit(value) })
                    }
                }
            }
        }
    }
}

@Composable
private fun MoveDialog(
    docs: List<WorkspaceDocEntity>,
    subjects: List<String>,
    error: String?,
    onDismiss: () -> Unit,
    onMove: (String) -> Unit
) {
    val p = rememberGlassPalette()
    var newName by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(p.scrim).imePadding().padding(22.dp), contentAlignment = Alignment.Center) {
            GlassSurface(Modifier.fillMaxWidth().fillMaxHeight(0.86f), RoundedCornerShape(26.dp), strong = true, elevated = true) {
                Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    Text("把 ${docs.size} 份资料移到…", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = p.text)
                    Text(docs.joinToString("、") { it.title }.take(180), fontSize = 12.sp, color = p.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (subjects.isEmpty()) Text("还没有学科，可在下面新建一个。", fontSize = 12.sp, color = p.muted)
                        subjects.forEach { subject ->
                            GlassPillButton(text = "移到 $subject", onClick = { onMove(subject) })
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                    BasicTextField(
                        value = newName, onValueChange = { if (it.length <= 40) newName = it }, singleLine = true,
                        textStyle = TextStyle(fontSize = 15.sp, color = p.text),
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.chipFill).border(1.dp, p.chipBorder, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 11.dp),
                        decorationBox = { inner -> Box { if (newName.isBlank()) Text("新建一个学科并移入…", fontSize = 15.sp, color = p.muted); inner() } }
                    )
                    error?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.weight(1f))
                        GlassPillButton(text = "取消", onClick = onDismiss)
                        Spacer(Modifier.width(8.dp))
                        GlassPrimaryButton(text = "新建并移入", enabled = newName.isNotBlank(), onClick = { onMove(newName) })
                    }
                }
            }
        }
    }
}

@Composable
internal fun WorkspaceDocDialog(doc: WorkspaceDocEntity, onDismiss: () -> Unit, onSaved: (WorkspaceDocEntity) -> Unit) {
    val p = rememberGlassPalette()
    val container = LocalContext.current.appContainer
    val scope = rememberCoroutineScope()
    var body by remember(doc.id) { mutableStateOf(doc.content) }
    var totalChars by remember(doc.id) { mutableStateOf(doc.content.length) }
    var editing by remember(doc.id) { mutableStateOf(false) }
    var loadingEdit by remember(doc.id) { mutableStateOf(false) }
    var saving by remember(doc.id) { mutableStateOf(false) }
    var editTitle by remember(doc.id) { mutableStateOf(doc.title) }
    var editTags by remember(doc.id) { mutableStateOf(doc.tags) }
    var draft by remember(doc.id) { mutableStateOf(doc.content) }
    var saveNotice by remember(doc.id) { mutableStateOf<String?>(null) }
    var saveError by remember(doc.id) { mutableStateOf<String?>(null) }

    suspend fun readFull(): String? {
        val total = container.workspaceRepository.contentLength(doc.id) ?: return null
        val sb = StringBuilder()
        var offset = 0
        while (offset < total) {
            val part = container.workspaceRepository.contentSlice(doc.id, offset, 50_000) ?: break
            if (part.isEmpty()) break
            sb.append(part)
            offset += part.length
        }
        return sb.toString()
    }

    LaunchedEffect(doc.id) {
        val total = runCatching { container.workspaceRepository.contentLength(doc.id) }.getOrNull()
        if (total != null) {
            totalChars = total
            if (total > body.length) {
                val slice = runCatching {
                    container.workspaceRepository.contentSlice(doc.id, 0, WORKSPACE_DOC_DIALOG_CHARS)
                }.getOrNull()
                if (!slice.isNullOrEmpty()) body = slice
            }
        }
    }

    fun beginEdit() {
        saveError = null; saveNotice = null
        if (editing || loadingEdit) return
        loadingEdit = true
        scope.launch {
            try {
                val full = readFull()
                if (full == null) { saveError = "无法读取原文，可能文档已被删除"; return@launch }
                draft = full; totalChars = full.length
                editTitle = doc.title; editTags = doc.tags; editing = true
            } catch (e: Exception) {
                saveError = "读取全文失败：${e.message ?: "未知错误"}"
            } finally { loadingEdit = false }
        }
    }

    fun saveEdit() {
        if (saving) return
        if (editTitle.isBlank()) { saveError = "标题不能为空"; return }
        saving = true; saveError = null
        scope.launch {
            try {
                val now = System.currentTimeMillis()
                val ok = container.workspaceRepository.editDocument(doc.id, editTitle.trim(), draft, editTags.trim(), now)
                if (ok) {
                    editing = false
                    totalChars = draft.length
                    body = if (draft.length > WORKSPACE_DOC_DIALOG_CHARS) draft.take(WORKSPACE_DOC_DIALOG_CHARS) else draft
                    val updated = doc.copy(title = editTitle.trim(), tags = editTags.trim(), updatedAt = now, content = body)
                    onSaved(updated)
                    saveNotice = if (draft.length > WORKSPACE_DOC_DIALOG_CHARS) "已保存全文（共 $totalChars 字）；预览只展示前 50,000 字，编辑时仍可处理全文。" else "已保存 Markdown"
                } else saveError = "保存失败：文档可能已被删除"
            } catch (e: Exception) {
                saveError = "保存失败：${e.message ?: "数据库写入异常"}"
            } finally { saving = false }
        }
    }

    Dialog(onDismissRequest = { if (!saving) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier.fillMaxSize().background(p.scrim).imePadding().padding(horizontal = 12.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            GlassSurface(
                modifier = Modifier.fillMaxWidth().fillMaxHeight(0.94f).clip(RoundedCornerShape(26.dp)),
                shape = RoundedCornerShape(26.dp), strong = true, elevated = true
            ) {
                Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("我的文件 · ${doc.subject.ifBlank { SubjectNames.UNASSIGNED }}", fontSize = 11.sp, color = p.accent, modifier = Modifier.weight(1f))
                        if (editing) {
                            GlassPillButton(text = "取消", enabled = !saving, onClick = {
                                editing = false; saveError = null; editTitle = doc.title; editTags = doc.tags; draft = body
                            })
                        } else {
                            GlassPillButton(text = if (loadingEdit) "读取全文…" else "编辑 MD", enabled = !loadingEdit && !saving, onClick = { beginEdit() })
                        }
                        Spacer(Modifier.width(7.dp))
                        GlassPillButton(text = "关闭", enabled = !saving, onClick = onDismiss)
                    }
                    Spacer(Modifier.height(6.dp))
                    if (editing) {
                        BasicTextField(
                            value = editTitle, onValueChange = { editTitle = it.take(120) }, singleLine = true,
                            textStyle = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, color = p.text),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            decorationBox = { inner -> Box { if (editTitle.isBlank()) Text("文档标题", fontSize = 20.sp, color = p.muted); inner() } }
                        )
                        BasicTextField(
                            value = editTags, onValueChange = { editTags = it.take(160) }, singleLine = true,
                            textStyle = TextStyle(fontSize = 11.sp, color = p.muted),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                            decorationBox = { inner -> Box { if (editTags.isBlank()) Text("标签（可选，用逗号分隔）", fontSize = 11.sp, color = p.muted); inner() } }
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                            Text("Markdown 源稿 · ${draft.length} 字", fontSize = 11.sp, color = p.accent, modifier = Modifier.weight(1f))
                            GlassPrimaryButton(text = if (saving) "保存中…" else "保存", enabled = !saving, onClick = { saveEdit() })
                        }
                        saveError?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            BasicTextField(
                                value = draft, onValueChange = { draft = it },
                                textStyle = TextStyle(fontSize = 14.sp, lineHeight = 23.sp, color = p.text, fontFamily = FontFamily.Monospace),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 320.dp).padding(bottom = 24.dp)
                            )
                        }
                    } else {
                        Text(editTitle, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = p.text)
                        if (doc.kind == "reference" && doc.sourceName.isNotBlank()) {
                            Text(doc.sourceName, fontSize = 11.sp, color = p.accent, modifier = Modifier.padding(top = 3.dp))
                        }
                        Text("标签 · ${editTags.ifBlank { "无" }} · Markdown 可编辑", fontSize = 11.sp, color = p.muted, modifier = Modifier.padding(top = 4.dp, bottom = 5.dp))
                        saveNotice?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 4.dp)) }
                        saveError?.let { Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error) }
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            InkMarkdownText(text = body, p = p, baseSize = 14.sp, lineHeight = 23.sp)
                            if (totalChars > body.length) {
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    "全文 $totalChars 字，此处显示前 ${body.length} 字。点「编辑 MD」会读取全文再修改；也可让 AI 用 read_document 分段读取。",
                                    fontSize = 11.sp, lineHeight = 17.sp, color = p.muted
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                }
            }
        }
    }
}
