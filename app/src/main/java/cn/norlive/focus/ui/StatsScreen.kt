package cn.norlive.focus.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import cn.norlive.focus.data.*
import cn.norlive.focus.ui.theme.chartColors
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
fun StatsScreen(state: AppState, today: LocalDate) {
    var days by rememberSaveable { mutableIntStateOf(7) }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    var selected by remember(days,offset,today) { mutableIntStateOf(-1) }
    var byTask by rememberSaveable { mutableStateOf(true) }
    val zone=ZoneId.systemDefault()
    val end=today.minusDays(offset.toLong())
    val first=end.minusDays(days-1L)
    val n=if(days==1) 12 else days
    fun boundary(i: Int): Long = (if(days==1) first.atStartOfDay().plusHours(i*2L)
        else first.plusDays(i.toLong()).atStartOfDay()).atZone(zone).toInstant().toEpochMilli()
    val since=boundary(0)
    val until=boundary(n)
    val rows=remember(state.records,since,until) {
        state.records.filter { it.endMillis>since && it.startMillis<until && it.secondsIn(since,until)>0 }
    }
    val total=remember(rows,since,until) { rows.sumOf { it.secondsIn(since,until) }.roundToInt() }
    val bars=remember(rows,since,until,n) {
        List(n) { i ->
            val a=boundary(i)
            val b=boundary(i+1)
            rows.sumOf { it.secondsIn(a,b) }.roundToInt()
        }
    }
    val a=if(selected<0) since else boundary(selected)
    val b=if(selected<0) until else boundary(selected+1)
    val groups=remember(rows,a,b,byTask) { distribution(rows,a,b,byTask) }
    val dateFmt=DateTimeFormatter.ofPattern("M月d日")
    val fmt=DateTimeFormatter.ofPattern("MM-dd HH:mm")
    val range=if(days==1) end.format(dateFmt) else first.format(dateFmt)+" – "+end.format(dateFmt)
    val list=rememberLazyListState()
    val scope=rememberCoroutineScope()
    LazyColumn(state=list,modifier=Modifier.fillMaxSize(),contentPadding=PaddingValues(horizontal=15.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item {
            PageHeading("专注统计") {
                RoundTool(Icons.Rounded.History,"专注记录") { scope.launch { list.animateScrollToItem(5) } }
            }
            Surface(shape=CircleShape,color=colors.surface.copy(alpha=.64f)) {
                Row(Modifier.fillMaxWidth().padding(4.dp)) {
                    listOf(1,7,30).forEach { d ->
                        Surface(onClick={ days=d;offset=0;selected=-1 },modifier=Modifier.weight(1f),shape=CircleShape,
                            color=if(d==days)colors.surface else androidx.compose.ui.graphics.Color.Transparent) {
                            Box(Modifier.heightIn(min=37.dp),contentAlignment=Alignment.Center) {
                                Text(if(d==1)"今日" else "近 $d 天",fontSize=14.sp,
                                    color=if(d==days)colors.onPrimaryContainer else colors.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        item {
            Panel {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    IconButton(onClick={offset+=days}) { Icon(Icons.Rounded.ChevronLeft,"上一段时间") }
                    Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
                        Text(range,fontSize=14.sp,fontWeight=FontWeight.Medium)
                    }
                    IconButton(enabled=offset>0,onClick={offset=(offset-days).coerceAtLeast(0)}) {
                        Icon(Icons.Rounded.ChevronRight,"下一段时间")
                    }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Metric("专注次数",rows.size.toString(),"次")
                    Metric("专注时长",if(total>=3600) clock(total).dropLast(3) else (total/60).toString(),
                        if(total>=3600)"时:分" else "分钟")
                    Metric("日均时长",(total/(days*60f)).roundToInt().toString(),"分钟")
                }
            }
        }
        item {
            Panel(if(days==1)"时段分布 · 分钟" else "每日专注 · 分钟") {
                val peak=bars.maxOrNull()?.coerceAtLeast(1) ?: 1
                val highlight=if(selected<0) bars.lastIndex else selected
                Row(Modifier.fillMaxWidth().height(148.dp),verticalAlignment=Alignment.Bottom) {
                    bars.forEachIndexed { i,v ->
                        val active=i==highlight
                        val column=if(days==1) (i*2).toString() else first.plusDays(i.toLong()).dayOfMonth.toString()
                        Column(Modifier.weight(1f).fillMaxHeight().clickable { selected=if(selected==i) -1 else i },
                            verticalArrangement=Arrangement.Bottom,horizontalAlignment=Alignment.CenterHorizontally) {
                            if(n==7 && v>0) Text((v/60f).roundToInt().toString(),color=colors.onSurfaceVariant,fontSize=11.sp,maxLines=1)
                            val tint=when {v==0 -> colors.surfaceVariant;active -> colors.primary;else -> colors.primary.copy(alpha=.37f)}
                            Box(Modifier.padding(vertical=5.dp).fillMaxWidth(.55f)
                                .height((94f*v/peak).coerceAtLeast(if(v==0)2f else 5f).dp)
                                .background(tint,RoundedCornerShape(topStart=5.dp,topEnd=5.dp)))
                            if(n<30) Text(column,color=if(active)colors.onPrimaryContainer else colors.onSurfaceVariant,
                                fontSize=11.sp,maxLines=1)
                        }
                    }
                }
                if(n==30) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    listOf(0,7,14,21,29).forEach { Text(first.plusDays(it.toLong()).format(dateFmt),fontSize=11.sp) }
                }
                if(selected>=0) Text((if(days==1)"${selected*2}:00 – ${selected*2+2}:00"
                    else first.plusDays(selected.toLong()).format(dateFmt))+"  ·  "+duration(bars[selected]),
                    color=colors.onPrimaryContainer,style=MaterialTheme.typography.bodySmall)
            }
        }
        item {
            Panel {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(if(byTask)"任务分布" else "分类用时",Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
                    TextButton(onClick={byTask=!byTask}) { Text(if(byTask)"按分类" else "按任务") }
                }
                if(groups.isEmpty()) Text("这段时间还没有专注记录",color=colors.onSurfaceVariant)
                else RingChart(groups,state.settings.chartPalette)
            }
        }
        item { Heatmap(state,today) }
        item { Text("专注记录",fontWeight=FontWeight.SemiBold,modifier=Modifier.padding(horizontal=5.dp)) }
        if(rows.isEmpty()) item { Panel { Text("完成一次专注后，这里会显示记录。") } }
        items(rows.asReversed()) { rec ->
            Panel {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(rec.taskName,Modifier.weight(1f),maxLines=2,overflow=TextOverflow.Ellipsis)
                    Text(duration(rec.secondsIn(since,until).roundToInt()),color=colors.onPrimaryContainer)
                }
                Text(Instant.ofEpochMilli(rec.endMillis).atZone(zone).format(fmt)+" · "+rec.category+
                    if(rec.stopwatch)" · 正计时" else " · 番茄",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
            }
        }
        item { Spacer(Modifier.height(10.dp)) }
    }
}

@Composable
private fun Metric(title: String, value: String, unit: String) {
    Column(horizontalAlignment=Alignment.CenterHorizontally) {
        Text(title,style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
        Text(value,color=colors.onPrimaryContainer,fontSize=24.sp,maxLines=1)
        Text(unit,color=colors.onSurfaceVariant,fontSize=11.sp)
    }
}

@Composable
private fun RingChart(groups: List<Pair<String,Int>>, palette: Int) {
    val hues=chartColors(palette,colors.primary)
    val slices=if(groups.size<=5) groups else groups.take(4)+("其他" to groups.drop(4).sumOf { it.second })
    val total=slices.sumOf { it.second }.coerceAtLeast(1)
    var expanded by remember(groups) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(15.dp)) {
        Box(Modifier.fillMaxWidth(.39f).widthIn(max=110.dp).aspectRatio(1f),contentAlignment=Alignment.Center) {
            Canvas(Modifier.fillMaxSize().padding(8.dp)) {
                var angle=-90f
                slices.forEachIndexed { index,entry ->
                    val sweep=360f*entry.second/total
                    drawArc(hues[index],angle,if(slices.size==1)sweep else (sweep-1f).coerceAtLeast(.05f),
                        false,style=Stroke(14.dp.toPx()))
                    angle+=sweep
                }
            }
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                Text((total/60).toString(),fontSize=18.sp)
                Text("分钟",fontSize=11.sp,color=colors.onSurfaceVariant)
            }
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(9.dp)) {
            slices.forEachIndexed { i,(label,v) ->
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(hues[i],CircleShape))
                    Text(label,Modifier.weight(1f).padding(horizontal=6.dp),fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(duration(v),fontSize=12.sp,color=colors.onSurfaceVariant)
                }
            }
        }
    }
    if(groups.size>5) {
        TextButton(onClick={expanded=!expanded}) { Text(if(expanded)"收起明细" else "查看全部 ${groups.size} 项") }
        if(expanded) groups.forEach { (name,v) -> Text(name+" · "+duration(v),fontSize=13.sp) }
    }
}
