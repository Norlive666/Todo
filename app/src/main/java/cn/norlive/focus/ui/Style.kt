package cn.norlive.focus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.norlive.focus.data.*

val colors: ColorScheme @Composable get() = MaterialTheme.colorScheme

@Composable
fun PageHeading(title: String, sub: String = "", end: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 70.dp).padding(horizontal = 4.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 25.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold)
            if (sub.isNotEmpty()) Text(sub, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        end()
    }
}

@Composable
fun Panel(title: String = "", body: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(19.dp), color = colors.surface, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title.isNotEmpty()) Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            body()
        }
    }
}

@Composable
fun CategoryDot(name: String) {
    val palette = listOf(0xFFDA715B,0xFF389C89,0xFF6988D1,0xFFC79636,0xFFA878BF)
    Box(Modifier.size(9.dp).background(Color(palette[Math.floorMod(name.hashCode(),palette.size)]),CircleShape))
}

fun clock(seconds: Int): String {
    val n = seconds.coerceAtLeast(0)
    return if (n >= 3600) "%d:%02d:%02d".format(n/3600,n/60%60,n%60)
        else "%02d:%02d".format(n/60,n%60)
}
fun duration(seconds: Int): String = when {
    seconds < 60 -> "${seconds} 秒"
    seconds < 3600 -> "${seconds/60} 分钟"
    else -> "${seconds/3600} 小时 ${seconds/60%60} 分"
}

@Composable
fun RoundTool(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, click: () -> Unit) {
    IconButton(onClick=click) {
        Box(Modifier.size(40.dp).background(colors.surface,CircleShape), contentAlignment=Alignment.Center) {
            Icon(icon,label,tint=colors.onSurface)
        }
    }
}
