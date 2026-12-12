# Focus 专注 3.3.0

基于 Norlive666/Todo 的 2.2.1（eb72c28d），整合 2.3 至 3.3 的功能。Android 8.0 及以上，原生 Kotlin、Compose、Room。工程包含音频资源、测试和 GitHub Actions，不包含 APK 或签名密钥。

## 从 2.2.1 更新

1. 在旧版「设置 → 数据导入与导出」导出完整 JSON，核对文件已保存。建议先完成正在运行的计时。CSV 只用于统计，无法完整恢复任务、暂停区间和设置。
2. 包名和签名相同的覆盖更新会在首次打开时自动迁移。原版 SharedPreferences 保留，首次导入使用单个数据库事务，后续仅读取 Room。
3. 测试包为 cn.norlive.focus.preview，正式包为 cn.norlive.focus。不同的包名之间需手动导入 JSON。测试构建默认使用临时调试密钥，签名可能随运行环境变化。若提示签名冲突，先确认旧版 JSON 在外部可读，再处理旧安装。不要在没有备份时清除旧数据。
4. 手动导入会合并任务和记录并采用备份中的设置，不恢复旧的运行中会话。3.3 备份不能用 2.2.1 直接读取。旧记录缺少分类时按未分类处理。

## 功能入口

| 入口 | 使用方法 |
| --- | --- |
| 专注 | 点击模式切换专注、短休息、长休息或正计时。点击表盘进入全屏，计时页横屏自动显示大字时钟，返回键退出。 |
| 正计时 | 开始后可暂停、继续，满一秒后点保存。按有效秒数计入统计和每日目标，不增加番茄轮次。重置会放弃本轮。 |
| 任务 | 自定义分类或选用学习、开发、生活等标签，按分类筛选。列表中的播放按钮可直接开始，计时中切换只影响下一轮。 |
| 统计 | 查看今日和 7、30 天趋势及分类用时。左右滑动热力图查看近 365 天，点选一天显示时长。达标天数按当前目标计算。 |
| 设置 | 设置每日分钟数、自动沉浸、常亮和操作触感。铃声和环境音音量独立，实际音量受系统媒体音量影响。 |
| 桌面 | 长按桌面，在安卓小组件中添加 Focus 计时器。点击右侧按钮开始、暂停或继续，点击其余区域回到专注页。正计时需在应用内保存。 |

### 提醒与声音

- 水晶、和弦、木音、暮色四段原创短音可独立分配给专注和休息。默认仅震动，需在提醒区打开铃声，可分别试听和试震。
- 白噪音、棕噪音、合成海浪均为本地循环音轨。默认关闭。休息或暂停时停止，播放期间会保留前台通知。拔出耳机后若音频停止，可暂停再继续。
- 仅耳机模式先静音，再检查当前输出。部分蓝牙音箱同样使用 A2DP，系统切换输出也可能有延迟。需要完全安静时请关闭环境音和提示音。
- 为确保息屏结束提醒，建议开启通知和精确闹钟权限。不同厂商的后台策略会影响运行表现。

## 编译

使用 JDK 17、Gradle 8.9、Android SDK 35。本工程沿用系统 Gradle，需可访问 Google Maven 和 Maven Central。

```bash
gradle --no-daemon testDebugUnitTest assembleDebug assembleDebugAndroidTest
# 有模拟器或测试机时运行 Room 数据库测试
gradle --no-daemon connectedDebugAndroidTest
```

上传时保留隐藏目录 .github，确保 app、settings.gradle 与 .github 直接位于仓库根目录。推送 main、master 或 fix/*，或手动运行 Build Android APK。工作流运行 JVM 测试，构建预览 APK 及测试 APK。下载 Artifacts 下的 Focus-3.3.0-preview，解压得到 app-debug.apk。

如使用增量补丁，在原仓库 2.2.1 的干净工作区中执行下列命令。请将路径换成下载位置，完整源码和补丁任选一种。

```bash
git switch -c fix/focus-3.3.0
git apply --check ../Focus-3.3.0.patch
git apply --index ../Focus-3.3.0.patch
git commit -m "Focus 3.3.0"
git push -u origin fix/focus-3.3.0
```

正式签名沿用 2.2.1 的配置。使用自己的未公开发布密钥，在 GitHub Actions Secrets 中设置 FOCUS_KEYSTORE_BASE64、FOCUS_STORE_PASSWORD、FOCUS_KEY_ALIAS、FOCUS_KEY_PASSWORD。main 非 PR 构建会额外生成 Focus-3.3.0-release。本地用签名文件绝对路径 FOCUS_STORE_FILE 配合其余三项配置。不要使用此前已公开的密钥。

## 实现与验证范围

- FocusRepository 负责 Room 任务表、记录表和状态快照，正常结束一轮只追加该条历史。备份编解码、计时规则、分日统计及音频控制分开维护。界面和组件共用计时状态与同一存储层。
- 小组件和通知使用系统 Chronometer。界面只有可见的时钟刷新秒数，正计时按时间差计算，不安排每秒后台任务。计时基于系统时间，手动调整时间可能影响当前一轮。
- 旧版没有暂停区间的记录按实际时长占时间跨度的比例拆分。历史分类按开始计时时的任务分类保留。热力图使用本地日期。
- 交付时完成了 Kotlin 语法、XML、音频和本地逻辑检查。当前环境无 Android SDK，真实 Room、设备音频路由、通知、横屏和桌面组件仍需 Android 构建与设备验证。StorageTest 包含设备端 Room 迁移与追加测试，普通 Actions 构建不自动启动模拟器。
