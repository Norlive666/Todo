package cn.norlive.focus.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.norlive.focus.data.AppRule
import cn.norlive.focus.data.AppState
import cn.norlive.focus.data.FocusStore
import cn.norlive.focus.data.GuardAction
import cn.norlive.focus.data.GuardScope
import cn.norlive.focus.data.InstalledApp
import cn.norlive.focus.guard.AccessibilityHelper
import cn.norlive.focus.guard.GuardRules
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SupervisionScreen(
    state: AppState,
    guardStatus: String,
    ignoringBatteryOpt: Boolean,
    hasWriteSecureSettings: Boolean,
    installedApps: List<InstalledApp>,
    appLabelResolver: (String) -> String,
    onToggleGuardEnabled: (Boolean) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestIgnoreBatteryOpt: () -> Unit,
    onOpenBackgroundPopupPerms: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onResumeRound: () -> Unit,
    onTryAutoRestoreA11y: () -> Unit,
    onCopyText: (label: String, text: String) -> Unit,
    onSaveRule: (AppRule) -> Unit,
    onToggleRule: (String, Boolean) -> Unit,
    onDeleteRule: (String) -> Unit
) {
    var showEnableConfirm by remember { mutableStateOf(false) }
    var showAppPicker by remember { mutableStateOf(false) }
    var editingRulePkg by remember { mutableStateOf<String?>(null) }

    val rules = state.guard.rules.values.toList()
    val activeRuleCount = rules.count { it.enabled }
    val todayStart = FocusStore.startOfDaysAgo(0)
    val todayLogs = state.distractionLogs.filter { it.startMillis >= todayStart }.asReversed()
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.CHINA) }

    val diagnosticsText = remember(state.diagnostics) {
        if (state.diagnostics.isEmpty()) {
            "暂无诊断记录"
        } else {
            state.diagnostics.asReversed().joinToString("\n") {
                "${timeFmt.format(Date(it.timeMillis))}  ${it.message}"
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(Modifier.height(8.dp))
            Text("专注监督", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "仅在专注计时运行期间生效 · 纯本地识别 · 不上传任何页面信息",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("启用页面监督", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "当前状态：$guardStatus",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (guardStatus == "监督中") MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.guard.enabled,
                            onCheckedChange = { wantEnable ->
                                if (wantEnable) showEnableConfirm = true else onToggleGuardEnabled(false)
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onOpenAccessibilitySettings,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("无障碍权限设置")
                        }
                        if (guardStatus == "本轮监督已手动停止") {
                            Button(onClick = onResumeRound) {
                                Text("恢复监督")
                            }
                        } else if (hasWriteSecureSettings && guardStatus != "监督中") {
                            OutlinedButton(onClick = onTryAutoRestoreA11y) {
                                Text("自动重连")
                            }
                        }
                    }

                    if (guardStatus == "已授权，服务未连接") {
                        Text(
                            text = "系统已开启开关但服务未绑定（常见于 ROM 强制停止后）。请进入上方「无障碍权限设置」关闭「Focus 专注监督」后再重新开启" +
                                if (hasWriteSecureSettings) "，或直接点击「自动重连」。" else "。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "防掉无障碍授权与后台保活（HyperOS / MIUI 必看）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "1. 在「后台弹出与自启动」中开启「后台弹出界面」和「允许自启动」（支持检测到受监督应用后自动跳回 Focus）\n" +
                            "2. 省电策略设为「无限制」（忽略电池优化）\n" +
                            "3. 在多任务最近任务中给 Focus 卡片「加锁」，防止一键清理导致无障碍授权被系统关闭",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onRequestIgnoreBatteryOpt,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (ignoringBatteryOpt) "电池优化：已无限制" else "忽略电池优化")
                        }
                        OutlinedButton(
                            onClick = onOpenBackgroundPopupPerms,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("后台弹出/自启动")
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenNotificationSettings,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("通知权限设置")
                        }
                        OutlinedButton(
                            onClick = {
                                if (hasWriteSecureSettings) {
                                    onTryAutoRestoreA11y()
                                } else {
                                    onCopyText("ADB 授权命令", AccessibilityHelper.ADB_GRANT_COMMAND)
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (hasWriteSecureSettings) "ADB 自动恢复：已启用" else "复制 ADB 防掉命令")
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "监督应用 ($activeRuleCount 个已启用)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                FilledTonalButton(onClick = { showAppPicker = true }) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("添加应用")
                }
            }
        }

        if (rules.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Text(
                        "还没有配置监督规则，点击右上角「添加应用」选择需要限制的应用",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(rules, key = { it.packageName }) { rule ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingRulePkg = rule.packageName }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val label = appLabelResolver(rule.packageName)
                        Surface(
                            modifier = Modifier.size(40.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = label.take(1),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(label, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${rule.scope.label} · ${rule.action.label}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = rule.enabled,
                            onCheckedChange = { onToggleRule(rule.packageName, it) }
                        )
                    }
                }
            }
        }

        if (todayLogs.isNotEmpty()) {
            item {
                Spacer(Modifier.height(4.dp))
                Text("今日分心记录", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            items(todayLogs.take(20)) { log ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${appLabelResolver(log.packageName)} · ${log.reason}", fontWeight = FontWeight.Medium)
                            Text(
                                "${timeFmt.format(Date(log.startMillis))} · ${GuardAction.fromId(log.actionId).label}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text("${log.seconds} 秒", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("监督诊断日志", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                TextButton(
                    onClick = {
                        onCopyText(
                            "监督诊断",
                            "当前监督状态：$guardStatus\n$diagnosticsText"
                        )
                    }
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("复制日志")
                }
            }
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Text(
                    text = diagnosticsText,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showEnableConfirm) {
        AlertDialog(
            onDismissRequest = { showEnableConfirm = false },
            title = { Text("开启专注监督") },
            text = {
                Text("仅在专注计时期间读取所选应用的可访问页面信息，用于本地识别分心并提醒或退出。不截图、不读取密码与输入框，所有数据仅保存在本机。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEnableConfirm = false
                        onToggleGuardEnabled(true)
                    }
                ) { Text("开启") }
            },
            dismissButton = {
                TextButton(onClick = { showEnableConfirm = false }) { Text("取消") }
            }
        )
    }

    if (showAppPicker) {
        AppPickerDialog(
            installedApps = installedApps,
            existingRulePackages = state.guard.rules.keys,
            onDismiss = { showAppPicker = false },
            onSelect = { pkg ->
                showAppPicker = false
                editingRulePkg = pkg
            }
        )
    }

    editingRulePkg?.let { pkg ->
        val existing = state.guard.rules[pkg]
        RuleEditorDialog(
            packageName = pkg,
            appLabel = appLabelResolver(pkg),
            initial = existing,
            onDismiss = { editingRulePkg = null },
            onSave = { updated ->
                onSaveRule(updated)
                editingRulePkg = null
            },
            onDelete = if (existing != null) {
                {
                    onDeleteRule(pkg)
                    editingRulePkg = null
                }
            } else null
        )
    }
}

@Composable
private fun AppPickerDialog(
    installedApps: List<InstalledApp>,
    existingRulePackages: Set<String>,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(installedApps, query) {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) installedApps
        else installedApps.filter {
            it.label.lowercase(Locale.ROOT).contains(q) || it.packageName.lowercase(Locale.ROOT).contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择监督应用") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜索应用名称或包名") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(filtered, key = { it.packageName }) { app ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(app.packageName) }
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.label, fontWeight = FontWeight.Medium)
                                Text(
                                    app.packageName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = if (app.packageName in existingRulePackages) "编辑" else "添加",
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
private fun RuleEditorDialog(
    packageName: String,
    appLabel: String,
    initial: AppRule?,
    onDismiss: () -> Unit,
    onSave: (AppRule) -> Unit,
    onDelete: (() -> Unit)?
) {
    val isBili = GuardRules.isBilibili(packageName)
    val base = initial ?: AppRule(packageName = packageName)

    var scope by remember(packageName) { mutableStateOf(base.scope) }
    var action by remember(packageName) { mutableStateOf(base.action) }
    var words by remember(packageName) { mutableStateOf(base.words) }
    var biliShort by remember(packageName) { mutableStateOf(base.biliShort) }
    var biliRecommend by remember(packageName) { mutableStateOf(base.biliRecommend) }
    var biliComments by remember(packageName) { mutableStateOf(base.biliComments) }
    var biliAllowSearch by remember(packageName) { mutableStateOf(base.biliAllowSearch) }
    var biliRestrictVideo by remember(packageName) { mutableStateOf(base.biliRestrictVideo) }
    var biliKeywords by remember(packageName) { mutableStateOf(base.biliKeywords) }
    var biliCourses by remember(packageName) { mutableStateOf(base.biliCourses) }

    val availableScopes = if (isBili) {
        listOf(GuardScope.APP, GuardScope.BILI, GuardScope.KEYWORD)
    } else {
        listOf(GuardScope.APP, GuardScope.KEYWORD)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$appLabel · 监督规则") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("限制范围", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                availableScopes.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { scope = option },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = scope == option, onClick = { scope = option })
                        Text(option.label)
                    }
                }

                HorizontalDivider()
                Text("处理方式", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                GuardAction.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { action = option },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = action == option, onClick = { action = option })
                        Text(option.label)
                    }
                }

                if (scope == GuardScope.KEYWORD) {
                    HorizontalDivider()
                    OutlinedTextField(
                        value = words,
                        onValueChange = { words = it },
                        label = { Text("页面关键词或控件 ID（逗号/换行分隔）") },
                        placeholder = { Text("例如：推荐、短视频、直播") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (scope == GuardScope.BILI && isBili) {
                    HorizontalDivider()
                    Text("B 站页面细分规则", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    CheckboxRow("限制短视频", biliShort) { biliShort = it }
                    CheckboxRow("限制推荐页", biliRecommend) { biliRecommend = it }
                    CheckboxRow("限制评论区", biliComments) { biliComments = it }
                    CheckboxRow("允许搜索学习资料", biliAllowSearch) { biliAllowSearch = it }
                    CheckboxRow("仅允许白名单视频标题", biliRestrictVideo) { biliRestrictVideo = it }
                    OutlinedTextField(
                        value = biliKeywords,
                        onValueChange = { biliKeywords = it },
                        label = { Text("学习关键词") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = biliCourses,
                        onValueChange = { biliCourses = it },
                        label = { Text("课程白名单（标题或 BV 号）") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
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
                        if (scope == GuardScope.KEYWORD && words.trim().isEmpty()) return@TextButton
                        onSave(
                            base.copy(
                                scope = scope,
                                action = action,
                                words = words.trim(),
                                biliShort = biliShort,
                                biliRecommend = biliRecommend,
                                biliComments = biliComments,
                                biliAllowSearch = biliAllowSearch,
                                biliRestrictVideo = biliRestrictVideo,
                                biliKeywords = biliKeywords.trim(),
                                biliCourses = biliCourses.trim()
                            )
                        )
                    }
                ) { Text("保存") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun CheckboxRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(label)
    }
}
