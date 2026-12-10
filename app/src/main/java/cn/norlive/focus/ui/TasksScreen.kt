package cn.norlive.focus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cn.norlive.focus.data.AppState
import cn.norlive.focus.data.FocusTask

@Composable
fun TasksScreen(
    state: AppState,
    onSelectTask: (String?) -> Unit,
    onToggleDone: (String, Boolean) -> Unit,
    onSaveTask: (id: String?, name: String, est: Int, keywords: String, courses: String) -> Unit,
    onDeleteTask: (String) -> Unit
) {
    var editingTask by remember { mutableStateOf<FocusTask?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    val pending = state.tasks.filter { !it.done }
    val done = state.tasks.filter { it.done }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(Modifier.height(8.dp))
            Text("任务管理", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "选择任务后开始专注，可为每个任务配置专属 B 站课程白名单",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { showCreateDialog = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("新建任务")
            }
        }

        item {
            Text(
                "待完成 · ${pending.size}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (pending.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Text(
                        "暂无待办任务",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(pending, key = { it.id }) { task ->
                val count = state.records.count { it.taskId == task.id }
                val selected = state.selectedTaskId == task.id
                TaskRowCard(
                    task = task,
                    completedPomodoros = count,
                    selected = selected,
                    onClick = { onSelectTask(if (selected) null else task.id) },
                    onToggleDone = { onToggleDone(task.id, it) },
                    trailing = {
                        IconButton(onClick = { editingTask = task }) {
                            Icon(Icons.Default.Edit, contentDescription = "编辑任务")
                        }
                    }
                )
            }
        }

        if (done.isNotEmpty()) {
            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    "已完成 · ${done.size}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            items(done, key = { it.id }) { task ->
                val count = state.records.count { it.taskId == task.id }
                TaskRowCard(
                    task = task,
                    completedPomodoros = count,
                    selected = false,
                    onClick = { editingTask = task },
                    onToggleDone = { onToggleDone(task.id, it) },
                    trailing = {
                        IconButton(onClick = { editingTask = task }) {
                            Icon(Icons.Default.Edit, contentDescription = "编辑任务")
                        }
                    }
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showCreateDialog) {
        TaskEditorDialog(
            initial = null,
            onDismiss = { showCreateDialog = false },
            onSave = { name, est, kw, courses ->
                onSaveTask(null, name, est, kw, courses)
                showCreateDialog = false
            },
            onDelete = null
        )
    }

    editingTask?.let { current ->
        TaskEditorDialog(
            initial = current,
            onDismiss = { editingTask = null },
            onSave = { name, est, kw, courses ->
                onSaveTask(current.id, name, est, kw, courses)
                editingTask = null
            },
            onDelete = {
                onDeleteTask(current.id)
                editingTask = null
            }
        )
    }
}

@Composable
fun TaskEditorDialog(
    initial: FocusTask?,
    onDismiss: () -> Unit,
    onSave: (name: String, est: Int, keywords: String, courses: String) -> Unit,
    onDelete: (() -> Unit)?
) {
    var name by remember(initial) { mutableStateOf(initial?.name.orEmpty()) }
    var estText by remember(initial) { mutableStateOf((initial?.estimatedPomodoros ?: 1).toString()) }
    var keywords by remember(initial) { mutableStateOf(initial?.keywords.orEmpty()) }
    var courses by remember(initial) { mutableStateOf(initial?.courses.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新建任务" else "编辑任务") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 100) name = it },
                    label = { Text("任务名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = estText,
                    onValueChange = { estText = it.filter(Char::isDigit).take(2) },
                    label = { Text("预计番茄数 (1-99)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = keywords,
                    onValueChange = { keywords = it },
                    label = { Text("学习关键词（可选，覆盖 B 站规则）") },
                    placeholder = { Text("如：高数、STM32、操作系统") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = courses,
                    onValueChange = { courses = it },
                    label = { Text("课程白名单标题或 BV 号（可选）") },
                    placeholder = { Text("如：BV1xxxxxxxxx") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text("删除", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(
                    onClick = {
                        val trimmed = name.trim()
                        if (trimmed.isNotEmpty()) {
                            onSave(trimmed, (estText.toIntOrNull() ?: 1).coerceIn(1, 99), keywords, courses)
                        }
                    }
                ) {
                    Text("保存")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
