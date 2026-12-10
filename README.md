# Focus 专注 2.1.0

轻量纯粹的原生 Android 番茄钟应用（Kotlin + Jetpack Compose Material 3），保留暖纸浅色与中性石墨深色主题，无广告、无无障碍权限申请、纯本地存储。

## 功能概览

- **番茄钟计时**：支持专注、短休息、长休息与自动进入下一阶段；通过原生前台服务 `FocusSessionService` + 精确 `AlarmManager` 兜底，切后台与锁屏持续准确计时。
- **可靠结束提醒**：结束时通过 `VibratorManager`/`Vibrator`（`USAGE_ALARM` + 短暂 `WakeLock`）触发 3 段式闹钟级震动，可选结束通知与提示音，设置页支持一键测试震动。
- **任务管理**：创建、编辑、勾选完成和删除待办任务，支持绑定当前番茄钟并追踪已完成番茄数。
- **专注统计与导出**：按今日 / 近 7 天 / 近 30 天查看专注次数、专注时长、柱状趋势图与历史记录，支持一键导出 CSV。

## 构建

推送到 GitHub 后，GitHub Actions（`.github/workflows/android.yml`）会自动运行单元测试并打包调试 APK（`Focus-Android-APK`）。也可在 JDK 17、Gradle 8.9、Android SDK 35 环境下执行：

```bash
gradle --no-daemon testDebugUnitTest assembleDebug
```
