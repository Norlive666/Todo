package cn.norlive.focus.ui

import android.content.Context
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cn.norlive.focus.data.*

@Composable
fun TasksScreen(state: AppState, select: (String?) -> Unit, feedback: () -> Unit,
                submit: ((Context) -> Unit) -> Unit, openTimer: () -> Unit) {
    var editing by remember { mutableStateOf<FocusTask?>(null) }
    var editor by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf(false) }
    val counts = remember(state.records) { taskCounts(state.records) }
    val categories = state.tasks.map { it.category }.distinct()
    val chosen = filter?.takeIf { it in categories }
    val visible = state.tasks.filter { chosen==null || chosen==it.category }
    val pending = visible.filterNot { it.done }
    val done = visible.filter { it.done }
    if (editor) TaskEditor(editing,state,{editor=false},submit)
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(18.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item {
            PageHeading("任务", "${pending.size} 项待完成  ·  ${done.size} 项完成") {
                FilledTonalButton(onClick={editing=null;editor=true}) {
                    Icon(Icons.Rounded.Add,null)
                    Text("新建")
                }
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                FilterChip(chosen==null,{filter=null},{Text("全部")})
                categories.forEach { name ->
                    FilterChip(chosen==name,{filter=name},{Text(name)},leadingIcon={CategoryDot(name)})
                }
            }
        }
        if (pending.isEmpty()) item {
            Panel { Text(if (done.isEmpty()) "新建一项任务，为它分配专注时间。" else "当前分类的待办已完成。") }
        }
        fun LazyListScope.rows(tasks: List<FocusTask>) {
            items(tasks,key={it.id}) { task ->
                val selected = task.id==state.selectedTaskId && !task.done
                Surface(onClick={ if(task.done){editing=task;editor=true} else select(if(selected)null else task.id) },
                    shape=RoundedCornerShape(22.dp),modifier=Modifier.fillMaxWidth().animateContentSize(),
                    color=if(selected)colors.primaryContainer else colors.surface) {
                    Row(Modifier.padding(horizontal=6.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                        Checkbox(task.done,{ checked -> feedback();submit { FocusStore.toggleTaskDone(it,task.id,checked) } })
                        Column(Modifier.weight(1f)) {
                            Text(task.name,fontWeight=FontWeight.SemiBold)
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                                CategoryDot(task.category)
                                Text(task.category+" · ${counts[task.id]?:0}/${task.estimatedPomodoros} 番茄",
                                    style=MaterialTheme.typography.labelMedium)
                            }
                        }
                        IconButton(onClick={editing=task;editor=true}) {Icon(Icons.Rounded.Edit,"编辑")}
                        if(!task.done && !state.timer.isStarted) {
                            IconButton(onClick={
                                feedback()
                                submit {
                                    if(!FocusStore.state.value.timer.isStarted) {
                                        FocusStore.selectTask(it,task.id)
                                        if (!FocusStore.state.value.timer.mode.isWork)
                                            FocusStore.switchMode(it, TimerMode.FOCUS)
                                        FocusStore.startTimer(it)
                                    }
                                }
                                openTimer()
                            }) {Icon(Icons.Rounded.PlayArrow,"开始计时",tint=colors.primary)}
                        }
                    }
                }
            }
        }
        rows(pending)
        if(done.isNotEmpty()) item {
            TextButton(onClick={expanded=!expanded}) {
                Text("已完成  ${done.size}")
                Icon(if(expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,null)
            }
        }
        if(expanded)rows(done)
    }
}

@Composable
fun TaskEditor(initial: FocusTask?, state: AppState, close: () -> Unit, submit: ((Context)->Unit)->Unit) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var category by remember { mutableStateOf(initial?.category ?: "学习") }
    var est by remember { mutableStateOf((initial?.estimatedPomodoros ?: 1).toString()) }
    var deleting by remember { mutableStateOf(false) }
    val tags = (listOf("学习","开发","生活","未分类")+state.tasks.map { it.category }).distinct()
    if(deleting && initial!=null) {
        AlertDialog(onDismissRequest={deleting=false},title={Text("删除任务？")},text={Text("已保存的专注记录会保留。")},
            confirmButton={TextButton(onClick={submit { FocusStore.deleteTask(it,initial.id) };close()}){Text("删除")}},
            dismissButton={TextButton(onClick={deleting=false}){Text("取消")}})
        return
    }
    AlertDialog(onDismissRequest=close,title={Text(if(initial==null)"新建任务" else "编辑任务")},
        text={ Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(name,{name=it},label={Text("任务名称")},singleLine=true)
            OutlinedTextField(category,{category=it.take(20)},label={Text("分类，可自定义")},singleLine=true)
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                tags.forEach { tag -> FilterChip(category==tag,{category=tag},{Text(tag)}) }
            }
            OutlinedTextField(est,{est=it.filter(Char::isDigit).take(2)},label={Text("预计番茄数（1–99）")},
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),singleLine=true)
            if (initial!=null) TextButton(onClick={deleting=true}) {Text("删除任务",color=colors.error)}
        } },
        confirmButton={Button(enabled=name.isNotBlank() && (est.toIntOrNull()?:0)>0,onClick={
            val label = category.trim().ifBlank{"未分类"}
            val title = name.trim()
            val estimate = est.toInt()
            submit { FocusStore.upsertTask(it,initial?.id,title,estimate,label) }
            close()
        }) {Text("保存")}},
        dismissButton={TextButton(onClick=close){Text("取消")}})
}
