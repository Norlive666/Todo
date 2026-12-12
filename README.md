# Focus 专注 2.2.0

轻量纯粹的原生 Android 番茄钟应用（Kotlin + Jetpack Compose Material 3），采用深石板番茄自适应图标，支持暖纸浅色与中性石墨深色主题，纯本地存储。

## 2.2.0 新特性与修复

- **统计图表重绘**：修复「今日」整屏宽矩形和「近 30 天」横坐标裁切错位问题。「今日」改为 12 时段分布图（00:00–24:00），「近 7 天」与「近 30 天」柱体统一对齐基线并独立渲染横坐标。
- **支持数据导入**：除导出专注统计 CSV 外，新增 **导入统计 CSV**（自动去重合并）以及 **导出/导入完整 JSON 备份**（包含任务、记录与设置）。
- **修复提示音戴耳机仍外放 + 独立休息提醒**：提示音改走 `AudioAttributes.USAGE_MEDIA`（戴有线/蓝牙耳机时仅在耳机播放，不外放）；支持分别配置 **专注结束** 与 **休息结束** 的震动与提示音，并新增 **测试提示音** 按钮。
- **固定签名支持覆盖升级**：工程内配置了固定签名密钥（`app/focus-debug.keystore`），从 `2.2.0` 起后续所有新版本均可直接覆盖安装升级，无需卸载老版本。
- **全新自适应图标**：重新绘制深石板底色 + 珊瑚红番茄 + 嫩绿双叶与极简表盘的 Adaptive Icon。

## 构建

推送到 GitHub 后，GitHub Actions（`.github/workflows/android.yml`）会自动运行单元测试并打包调试 APK（`Focus-Android-APK`）。也可在 JDK 17、Gradle 8.9、Android SDK 35 环境下执行：

```bash
gradle --no-daemon testDebugUnitTest assembleDebug
```
