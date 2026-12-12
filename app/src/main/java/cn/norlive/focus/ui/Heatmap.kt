package cn.norlive.focus.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.norlive.focus.data.*
import java.time.LocalDate
import kotlinx.coroutines.*

@Composable
fun Heatmap(state: AppState, today: LocalDate) {
    val first = today.minusDays(364)
    val monday = first.minusDays(first.dayOfWeek.value - 1L)
    val weeks = ((today.toEpochDay()-monday.toEpochDay())/7+1).toInt()
    var day by remember(today) { mutableStateOf(today) }
    val data by produceState(emptyMap<LocalDate,Int>(),state.records,today) {
        value = withContext(Dispatchers.Default) { dailySeconds(state.records,first,today) }
    }
    val target = state.settings.goalMinutes*60
    val list = rememberLazyListState(initialFirstVisibleItemIndex = weeks-1)
    Panel("近 365 天  ·  ${data.count{it.value>=target}} 天达标") {
        Text("每天 ${target/60} 分钟，颜色越深越接近目标", style=MaterialTheme.typography.bodySmall,
            color=colors.onSurfaceVariant)
        LazyRow(state=list, horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            items(weeks) { w ->
                val start = monday.plusWeeks(w.toLong())
                Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(if (start.dayOfMonth<=7) start.monthValue.toString() else "",
                        style=MaterialTheme.typography.labelSmall,fontSize=10.sp)
                    repeat(7) { i ->
                        val date = start.plusDays(i.toLong())
                        if (date<first || date>today) Spacer(Modifier.size(16.dp))
                        else {
                            val v = data[date] ?: 0
                            val tint = lerp(colors.surfaceVariant,colors.primary,
                                if (v==0) 0f else (.20f+.80f*v/target).coerceAtMost(1f))
                            val border = if(day==date) Modifier.border(1.5.dp,colors.onSurface,RoundedCornerShape(4.dp)) else Modifier
                            Box(Modifier.size(16.dp).clip(RoundedCornerShape(4.dp)).background(tint).then(border)
                                .semantics { contentDescription = date.toString()+" "+duration(v) }
                                .clickable { day=date })
                        }
                    }
                }
            }
        }
        Text("$day   ·   "+duration(data[day]?:0), style=MaterialTheme.typography.labelLarge)
    }
}
