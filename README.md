# Focus 专注 2.0（原生架构重构版）

基于纯原生 **Kotlin + Jetpack Compose (Material 3)** 重新开发的 Android 番茄钟与页面监督应用，彻底移除 WebView 依赖（更低内存、杜绝 WebView 进程异常拖垮无障碍服务），并融合以下开源项目的成熟架构设计：

- **[aload0/Reef](https://github.com/aload0/Reef)**：原生前台服务计时（`START_STICKY`）、无障碍事件驱动拦截、`TYPE_WINDOW_CONTENT_CHANGED` 过时事件过滤、包名切换立即重置拦截状态、屏幕开关监听与开机恢复。
- **[akaMrNagar/Mindful](https://github.com/akaMrNagar/Mindful)**：锁屏/熄屏自动暂停后台检查、解锁瞬间立即复查、电池优化豁免引导。
- **[gkd-kit/gkd](https://github.com/gkd-kit/gkd)**：`TYPE_APPLICATION` 顶层应用窗口优先识别、实时根节点优先于窗口缓存、`ContentObserver` + `AccessibilityManager` 双重状态检测、以及可选 `WRITE_SECURE_SETTINGS` 无障碍自动恢复机制。

## 2.0 核心修复与改进

1. **彻底修复结束震动失效**：
   - 使用原生前台服务 `FocusSessionService` + `AlarmManager.setExactAndAllowWhileIdle` 双重兜底计时，切后台或锁屏仍准时结束。
   - 结束时自动获取短暂 `PARTIAL_WAKE_LOCK`，无论通知是否展示，始终直接通过 `VibratorManager`/`Vibrator` 以 `USAGE_ALARM` 播放 3 段式清晰闹钟波形震动（设置页内置「立即测试结束震动」按钮）。
2. **彻底修复退出监督应用后需重新打开 Focus 才生效的 Bug**：
   - 订阅 `typeWindowStateChanged | typeWindowsChanged | typeWindowContentChanged | typeViewScrolled`，补齐 `flagDefault | flagIncludeNotImportantViews` 并设置 `notificationTimeout="100"`。
   - `FocusAccessibilityService` 优先提取最顶层聚焦/活动的 `TYPE_APPLICATION` 窗口，不再被状态栏、手势条、输入法或 Toast 等系统窗口阻塞。
   - 优先读取实时 `window.root` / `rootInActiveWindow` 包名，动态清理已关闭窗口缓存；每次退出受监督应用切换到桌面或其他应用时立即重置本轮拦截状态，反复再次进入受监督应用 100% 立即拦截。
3. **大幅提升无障碍服务与后台存活率（适配 HyperOS / MIUI）**：
   - 划掉最近任务卡片不再主动停止本轮监督；前台服务采用 `START_STICKY` + `stopWithTask="false"`；无障碍服务重写 `onStartCommand` / `onUnbind(true)` / `onRebind` 并在重连时自动同步前台服务；熄屏时停止轮询零唤醒。
   - 内置 `BootReceiver`（开机与更新自动恢复）与监督页「防掉权限配置卡片」（一键忽略电池优化、一键直达应用详情开自启动、可选 ADB 自动恢复命令一键复制）。

## HyperOS / MIUI 防掉无障碍配置建议

1. 在「监督」页点击 **忽略电池优化**，将省电策略设为「无限制」。
2. 点击 **自启动/应用详情**，开启「允许自启动」。
3. 在手机多任务最近任务界面，对 Focus 卡片下拉或长按 **加锁**（防止一键清理触发系统 `force-stop` 清空无障碍开关）。
4. （可选进阶）电脑连接 ADB 执行一次即可在无障碍被系统关闭或断连时自动恢复：
   ```bash
   adb shell pm grant cn.norlive.focus android.permission.WRITE_SECURE_SETTINGS
   ```

## 构建

推送到 GitHub 后，GitHub Actions（`.github/workflows/android.yml`）会自动运行单元测试并打包调试 APK（`Focus-Android-APK`）。也可在配置好 JDK 17、Gradle 8.9 和 Android SDK 35 的环境中执行：

```bash
gradle --no-daemon testDebugUnitTest assembleDebug
```
