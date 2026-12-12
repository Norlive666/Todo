package cn.norlive.focus.ui

import android.content.Context
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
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
    var expanded by remember { mutableStateOf(true) }
    val counts = remember(state.records) { taskCounts(state.records) }
    val categories = state.tasks.map { it.category }.distinct()
    val chosen = filter?.takeIf { it in categories }
    val visible = state.tasks.filter { chosen==null || chosen==it.category }
    val pending = visible.filterNot { it.done }
    val done = visible.filter { it.done }
    if (editor) TaskEditor(editing,state,{editor=false},submit)
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(horizontal=16.dp)) {
        item {
            PageHeading("我的任务") {
                RoundTool(Icons.Rounded.Add,"新建任务") {editing=null;editor=true;filter=null}
            }
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                (listOf<String?>(null)+categories).forEach { category ->
                    val active=chosen==category
                    Column(Modifier.clickable {filter=category}.padding(horizontal=9.dp,vertical=8.dp),
                        horizontalAlignment=Alignment.CenterHorizontally) {
                        Text(category?:"全部",color=if(active)colors.onPrimaryContainer else colors.onSurfaceVariant,
                            fontWeight=if(active) FontWeight.SemiBold else FontWeight.Normal,fontSize=15.sp)
                        Spacer(Modifier.height(7.dp))
                        Box(Modifier.size(20.dp,3.dp).background(if(active) colors.primary else
                            androidx.compose.ui.graphics.Color.Transparent,CircleShape))
                    }
                }
            }
            Text("待完成  ${pending.size}",color=colors.onSurfaceVariant,
                style=MaterialTheme.typography.bodySmall,modifier=Modifier.padding(start=8.dp,top=15.dp,bottom=5.dp))
        }
        if(pending.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(vertical=56.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.CheckCircle,null,Modifier.size(42.dp),tint=colors.onPrimaryContainer)
                Spacer(Modifier.height(12.dp))
                Text(if(done.isEmpty()) "还没有任务" else "待办已全部完成",color=colors.onSurfaceVariant)
                TextButton(onClick={editing=null;editor=true;filter=null}) { Text("＋ 新建任务") }
            }
        }
        fun LazyListScope.rows(tasks: List<FocusTask>) {
            itemsIndexed(tasks,key={_,task -> task.id}) { index,task ->
                val selected=task.id==state.selectedTaskId && !task.done
                if(index>0) HorizontalDivider(color=colors.outlineVariant)
                Row(Modifier.fillMaxWidth().heightIn(min=80.dp).padding(vertical=6.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    IconButton(onClick={ feedback();submit { FocusStore.toggleTaskDone(it,task.id,!task.done) } }) {
                        Icon(if(task.done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                            if(task.done)"撤销完成" else "完成任务",
                            tint=if(task.done)colors.primary else colors.outline,modifier=Modifier.size(22.dp))
                    }
                    Column(Modifier.weight(1f).clickable {
                        if(task.done){editing=task;editor=true} else select(if(selected)null else task.id)
                    }.padding(vertical=7.dp)) {
                        Text(task.name,maxLines=2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Medium,
                            color=when {task.done->colors.onSurfaceVariant;selected->colors.onPrimaryContainer;else->colors.onSurface},
                            textDecoration=if(task.done)TextDecoration.LineThrough else null)
                        Spacer(Modifier.height(5.dp))
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            CategoryDot(task.category)
                            Text(task.category+"  ·  ${counts[task.id]?:0} / ${task.estimatedPomodoros} 个番茄",
                                color=colors.onSurfaceVariant,style=MaterialTheme.typography.bodySmall,maxLines=1,
                                overflow=TextOverflow.Ellipsis)
                        }
                    }
                    if(!task.done) {
                        IconButton(onClick={editing=task;editor=true}) {
                            Icon(Icons.Rounded.Edit,"编辑",tint=colors.onSurfaceVariant,modifier=Modifier.size(17.dp))
                        }
                        if(!state.timer.isStarted) IconButton(onClick={
                            feedback()
                            submit {
                                if(!FocusStore.state.value.timer.isStarted) {
                                    FocusStore.selectTask(it,task.id)
                                    if(!FocusStore.state.value.timer.mode.isWork) FocusStore.switchMode(it, TimerMode.FOCUS)
                                    FocusStore.startTimer(it)
                                }
                            }
                            openTimer()
                        }) {
                            Box(Modifier.size(36.dp).background(colors.primaryContainer,CircleShape),contentAlignment=Alignment.Center) {
                                Icon(Icons.Rounded.PlayArrow,"开始计时",tint=colors.primary)
                            }
                        }
                    }
                }
            }
        }
        rows(pending)
        if(done.isNotEmpty()) item {
            TextButton(onClick={expanded=!expanded}) {
                Text("已完成  ${done.size}",color=colors.onSurfaceVariant)
                Icon(if(expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,null,tint=colors.onSurfaceVariant)
            }
        }
        if(expanded)rows(done)
        item { Spacer(Modifier.height(18.dp)) }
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
