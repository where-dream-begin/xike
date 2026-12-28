package com.tomato.clock.ui.screens.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomato.clock.data.db.TodoEntity
import com.tomato.clock.data.repository.ChatScope
import com.tomato.clock.data.db.WorkspaceDocEntity
import com.tomato.clock.domain.chat.ChatRefScope
import com.tomato.clock.domain.chat.ChatReferences
import com.tomato.clock.domain.chat.ChatSkill
import com.tomato.clock.domain.chat.ChatSkillAction
import com.tomato.clock.ui.components.GlassBadge
import com.tomato.clock.ui.components.GlassSurface
import com.tomato.clock.ui.components.InkToneKind
import com.tomato.clock.ui.theme.rememberGlassPalette

/** @ 选择器的一行：glyph + 标题 + 说明 + 选中后插入的 token */
internal data class ChatPickerRow(val glyph: String, val title: String, val hint: String, val token: String)
internal data class ChatPickerGroup(val label: String, val rows: List<ChatPickerRow>)

/**
 * @ 的候选项：只从当前对话层级可见的 workspace docs / 学科 / 待办里取；
 * 与 ContextAssembler 使用同一份 ChatRefScope 规则，UI 不展示越权对象。
 */
internal fun buildAtPickerGroups(
    scopeType: Int, scopeId: Long, subjectName: String,
    docs: List<WorkspaceDocEntity>, todos: List<TodoEntity>, query: String
): List<ChatPickerGroup> {
    val q = query.trim()
    fun match(vararg fields: String): Boolean = q.isEmpty() || fields.any { it.contains(q, ignoreCase = true) }
    val accessTodos = ChatRefScope.accessibleTodos(scopeType, scopeId, subjectName, todos)
    val accessDocs = ChatRefScope.accessibleDocs(scopeType, scopeId, subjectName, docs, todos)
    val subjects = ChatRefScope.accessibleSubjects(scopeType, scopeId, subjectName, docs, todos)

    val fileRows = accessDocs.filter { match(it.title, it.subject, it.tags) }.take(8).map { d ->
        val kind = when (d.kind) { "summary" -> "完成总结 MD"; "photo" -> "照片笔记"; else -> "资料" }
        val origin = d.todoId?.let { " · 待办 #$it" }.orEmpty()
        ChatPickerRow(
            glyph = "▤", title = d.title,
            hint = d.subject.ifBlank { "未分学科" } + " · " + kind + origin,
            token = ChatReferences.fileToken(d.title, d.id)
        )
    }
    val subjectRows = subjects.filter { match(it) }.take(8).map { s ->
        val tc = accessTodos.count { ChatRefScope.normSubject(it.subject) == ChatRefScope.normSubject(s) }
        val dc = accessDocs.count { ChatRefScope.normSubject(it.subject) == ChatRefScope.normSubject(s) }
        ChatPickerRow(
            glyph = "学", title = s,
            hint = "学科空间 · " + tc + " 条待办 · " + dc + " 份资料",
            token = ChatReferences.subjectToken(s)
        )
    }
    val todoRows = accessTodos
        .filter { match(it.title, it.subject) }
        .sortedWith(compareBy({ if (it.status == 2 || it.status == 3) 1 else 0 }, { it.title }))
        .take(8)
        .map { t ->
            val st = when (t.status) { 0 -> "待办"; 1 -> "进行中"; 2 -> "已完成"; 3 -> "已取消"; 4 -> "已过期"; else -> "待办" }
            ChatPickerRow(
                glyph = "待", title = t.title,
                hint = st + " · " + t.subject.ifBlank { "未分学科" } + " · " + t.estimatedMinutes + " 分钟",
                token = ChatReferences.todoToken(t.title, t.id)
            )
        }
    val aiRows = if (scopeType == ChatScope.USER) {
        listOf(
            ChatPickerRow(
                glyph = "✦", title = "预算 AI",
                hint = "引入预算 AI：本月收支、分类支出、限额与最近流水",
                token = com.tomato.clock.domain.chat.ChatReferences.BUDGET_AI_TOKEN
            )
        )
    } else emptyList()
    return listOf(
        ChatPickerGroup("AI", aiRows),
        ChatPickerGroup("文件", fileRows),
        ChatPickerGroup("学科", subjectRows),
        ChatPickerGroup("待办", todoRows)
    ).filter { it.rows.isNotEmpty() }
}

@Composable
internal fun ChatAtPicker(
    groups: List<ChatPickerGroup>,
    query: String,
    onPick: (ChatPickerRow) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = rememberGlassPalette()
    var filter by remember { mutableStateOf<String?>(null) }
    val activeFilter = filter?.takeIf { f -> groups.any { it.label == f } }
    val visibleGroups = if (activeFilter == null) groups else groups.filter { it.label == activeFilter }
    GlassSurface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = RoundedCornerShape(24.dp),
        strong = true,
        elevated = true
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassBadge("@ 引用", kind = InkToneKind.Accent)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "选 AI、文件、学科或待办 · 当前层级可见",
                    fontSize = 12.sp,
                    color = p.text,
                    modifier = Modifier.weight(1f)
                )
                if (query.isNotBlank()) {
                    Text("@$query", fontSize = 11.sp, color = p.muted, fontFamily = FontFamily.Monospace)
                }
            }
            if (groups.isEmpty()) {
                Text(
                    text = if (query.isBlank()) "这里暂无可引用的内容" else "没有匹配「@$query」的文件、学科或待办",
                    fontSize = 13.sp,
                    color = p.muted,
                    modifier = Modifier.padding(vertical = 14.dp)
                )
            } else {
                // 分类胶囊：键盘占掉大半屏时也能一眼看到三类 & 直接切到待办/学科
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ChatFilterChip("全部", selected = activeFilter == null) { filter = null }
                    groups.forEach { group ->
                        ChatFilterChip(group.label + " " + group.rows.size, selected = activeFilter == group.label) {
                            filter = group.label
                        }
                    }
                }
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 150.dp).padding(top = 2.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    visibleGroups.forEach { group ->
                        Text(
                            text = group.label,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.accent,
                            letterSpacing = 1.sp,
                            modifier = Modifier.padding(top = 4.dp, bottom = 0.dp, start = 4.dp)
                        )
                        group.rows.forEach { row ->
                            ChatPickerItemRow(row = row, onClick = { onPick(row) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val p = rememberGlassPalette()
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) p.accent.copy(alpha = 0.18f) else p.chipFill)
            .border(1.dp, if (selected) p.accent.copy(alpha = 0.55f) else p.chipBorder, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = p.text,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun ChatPickerItemRow(row: ChatPickerRow, onClick: () -> Unit) {
    val p = rememberGlassPalette()
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(p.chipFill)
                .border(1.dp, p.chipBorder, RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(row.glyph, fontSize = 12.sp, color = p.accent, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(row.title, fontSize = 14.sp, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(row.hint, fontSize = 11.sp, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(6.dp))
        Text("选择 →", fontSize = 11.sp, color = p.muted)
    }
}
@Composable
internal fun ChatSkillPicker(
    skills: List<ChatSkill>,
    query: String,
    onPick: (ChatSkill) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = rememberGlassPalette()
    GlassSurface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = RoundedCornerShape(24.dp),
        strong = true,
        elevated = true
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassBadge("/ 技能", kind = InkToneKind.Accent)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "选技能 · 填入指令，可补充后发送",
                    fontSize = 12.sp,
                    color = p.text,
                    modifier = Modifier.weight(1f)
                )
                if (query.isNotBlank()) {
                    Text("/$query", fontSize = 11.sp, color = p.muted, fontFamily = FontFamily.Monospace)
                }
            }
            if (skills.isEmpty()) {
                Text(
                    text = if (query.isBlank()) "当前对话没有可用技能" else "没有匹配「/$query」的技能",
                    fontSize = 13.sp,
                    color = p.muted,
                    modifier = Modifier.padding(vertical = 14.dp)
                )
            } else {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 150.dp).padding(top = 2.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    skills.forEach { skill ->
                        ChatSkillRow(skill = skill, onClick = { onPick(skill) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatSkillRow(skill: ChatSkill, onClick: () -> Unit) {
    val p = rememberGlassPalette()
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(p.chipFill)
                .border(1.dp, p.chipBorder, RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                skill.glyph,
                fontSize = if (skill.glyph.length > 1) 10.sp else 12.sp,
                color = p.accent,
                fontWeight = FontWeight.SemiBold,
                fontFamily = if (skill.glyph.length > 1) FontFamily.Monospace else FontFamily.Serif
            )
        }
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(skill.title, fontSize = 14.sp, color = p.text)
            Text(skill.hint, fontSize = 11.sp, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(6.dp))
        Text("/" + skill.id, fontSize = 10.sp, color = p.muted, fontFamily = FontFamily.Monospace)
    }
}

