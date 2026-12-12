package cn.norlive.focus.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import cn.norlive.focus.data.*
import cn.norlive.focus.ui.theme.*
import kotlin.math.roundToInt

@Composable
fun PaletteDialog(s: TimerSettings, save: ((TimerSettings)->TimerSettings)->Unit, close: ()->Unit) {
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var draft by rememberSaveable { mutableStateOf(s.themeHex) }
    fun back() { if(mode==0) close() else mode=0 }
    Dialog(onDismissRequest=::back) {
        Surface(shape=RoundedCornerShape(30.dp),color=colors.surface) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text(listOf("选择主题颜色","自定义主题颜色","专注扇形图配色")[mode],
                    style=MaterialTheme.typography.titleMedium,modifier=Modifier.padding(vertical=6.dp))
                when(mode) {
                    0 -> {
                        swatches.chunked(4).forEach { group ->
                            Row(Modifier.fillMaxWidth()) {
                                group.forEach { option ->
                                    val active=s.themeHex==option.hex
                                    val c=pigment(option.hex)
                                    Column(Modifier.weight(1f).clickable {
                                        save { it.copy(themeHex=option.hex) }
                                    }.semantics { selected=active }.padding(vertical=4.dp),
                                        horizontalAlignment=Alignment.CenterHorizontally) {
                                        Box(Modifier.size(38.dp).background(c,CircleShape),contentAlignment=Alignment.Center) {
                                            if(active) Icon(Icons.Outlined.Check,"已选中",tint=readableOn(c))
                                        }
                                        Text(option.name,fontSize=12.sp,color=colors.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        FilledTonalButton({ draft=s.themeHex;mode=1 },Modifier.fillMaxWidth()) {
                            Icon(Icons.Outlined.Palette,null)
                            Text("  自定义主题颜色")
                        }
                        FilledTonalButton({ mode=2 },Modifier.fillMaxWidth()) {
                            Icon(Icons.Outlined.PieChart,null)
                            Text("  专注扇形图配色")
                        }
                    }
                    1 -> {
                        val hex=normalizeTheme(draft)
                        val c=pigment(hex ?: s.themeHex)
                        Box(Modifier.fillMaxWidth().height(56.dp).background(c,RoundedCornerShape(14.dp)),contentAlignment=Alignment.Center) {
                            Text("#"+(hex ?: s.themeHex),color=readableOn(c))
                        }
                        OutlinedTextField(draft,{ draft=it.trim().removePrefix("#").take(6).uppercase() },
                            singleLine=true,label={ Text("六位颜色值") },isError=hex==null)
                        val rgb=(hex ?: s.themeHex).toInt(16)
                        listOf("红","绿","蓝").forEachIndexed { i,label ->
                            val shift=16-i*8
                            val value=(rgb shr shift) and 255
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text(label)
                                Slider(value.toFloat(),{ v ->
                                    val next=(rgb and (255 shl shift).inv()) or (v.roundToInt() shl shift)
                                    draft=next.toString(16).padStart(6,'0').uppercase()
                                },modifier=Modifier.weight(1f).padding(horizontal=8.dp),valueRange=0f..255f)
                                Text(value.toString(),Modifier.width(34.dp),fontSize=13.sp)
                            }
                        }
                        Button(enabled=hex!=null,onClick={
                            if (hex!=null) save { it.copy(themeHex=hex) }
                            mode=0
                        },modifier=Modifier.fillMaxWidth()) { Text("应用颜色") }
                    }
                    else -> {
                        listOf("跟随主题","海风","暖阳").forEachIndexed { i,name ->
                            Row(Modifier.fillMaxWidth().clickable { save { it.copy(chartPalette=i) } }
                                .heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically) {
                                RadioButton(s.chartPalette==i,onClick=null)
                                Text(name,Modifier.weight(1f).padding(start=8.dp))
                                chartColors(i,colors.primary).forEach { tint ->
                                    Box(Modifier.padding(1.dp).size(15.dp).background(tint,CircleShape))
                                }
                            }
                        }
                    }
                }
                TextButton(onClick=::back) { Text(if(mode==0)"完成" else "返回") }
            }
        }
    }
}
