# MoiSpano v1.4.3-ui5 交付说明（液态玻璃铺开 + 浅色模式修复）

日期：2026-11-24　设备验证：vivo V2425A / Android 15　包名：`com.deepai.moispano`

## 一句话

把液态玻璃从「只有底部导航」铺到拍摄页控制台/参数抽屉/半屏，修好折射没生效的根因（参数取 A3 档），并修掉 Material You 浅色模式下一整套对比度问题。

## 交付物

| 文件 | 大小 | SHA-256 |
|---|---|---|
| `MoiSpano_v1.4.3_ui5.apk` | 40,813,633 B | `f26c55fc45d752622fe8ab4d11cf58705635f29f6b7d739511004374a16fae9a` |
| `MoiSpano_v1.4.3_ui5_src.tar.gz` | 1,591,276 B | `5d4896133fc27a001499e1051cece654be9f137075a1cce49586c41d61f390d5` |

APK 内部版本：`versionCode=143` / `versionName=1.4.3-ui5`（`aapt2 dump badging` 实测）。

> 签名沿用工程既有 debug 签名（与 v1.4.0–1.4.2 系列一致）。升级安装直接 `adb install -r`；若与更早的 release 签名版本共存需先卸载。

## 改了什么

### 1. 液态玻璃折射真正生效（核心）

现象：玻璃有模糊、有边缘高光，但边缘的背景线条**仍是直的** —— 按诊断口诀这是「折射 = 0」。

探针页 `GlassProbeActivity` 改成**条纹背景 + 参数扫描**，用直线是否弯折来判定，而不是靠纯色块（纯色被折射后还是同色，永远看不出弯折）：

| 对照组 | refractionHeight | bevelWidth | falloff | disp | 实测 |
|---|---|---|---|---|---|
| A1 | 0 | 2px | 2.0 | 0 | 条纹笔直 —— 对照组 |
| A2 | 72px | 60px | 2.0 | 0.12 | 轻微弯折 |
| A3 | 180px | 135px | 3.0 | 0.15 | 明显弯折 |
| A4 | 300px | 210px | 4.0 | 0.40 | 强弯折（边缘发虚） |

生产参数原先取 A2 档（24dp/20dp），在真实页面上弯折被模糊吃掉，用户看着就是毛玻璃。**改取 A3 档 60dp/45dp**，`LiquidGlass.java` 里已注明这是探针扫描选出来的值。

### 2. 玻璃铺到拍摄页与半屏

- 拍摄页底部控制台：`Glass.card` 换成真 `LiquidGlass.panelTinted`（深色洗底保证白字可读）；顶部返回/状态胶囊/设置按钮走 `LiquidGlass`。
- `GlassSheet` 半屏：dialog 内容层换成玻璃承载，`shell` 背景置空，否则不透明层会把透镜盖死。
- 新增 `Glass.navIndicator`：底部导航选中项单独一套指示器，不再复用 chip 的胶囊样式（深色模式下原样式比导航底更暗，等于看不见）。

### 3. Material You 浅色模式对比度

| 问题 | 根因 | 修法 |
|---|---|---|
| 选中胶囊浅薄荷绿底 + 绿字，看不清 | `Glass.pillSelected/accentCard/circle` 里硬编码青绿 `0x3FE0C8` 家族，不按模式分派 | 全部改为 `T.ACCENT` / `T.ACCENT_DEEP` 分派；新增 `T.ON_TONAL` 专管「选中态上的文字」 |
| 选中文字用 `T.ACCENT` 时浅色下泛白 | 同一令牌既当装饰色又当文字色 | 50 处 `T.ACCENT` 中属于文字的全部换成 `T.ON_TONAL`（nav 标签、chip、分段控件） |
| 云台页进度条/电池条消失 | 轨道写死 `0x26FFFFFF`，浅底上白轨不可见 | 新增 `T.TRACK`，深色 `0x26FFFFFF` / 浅色 `withAlpha(TEXT,0x22)` |
| 「左转5°/右转5°」禁用时字几乎看不见 | `setEnabled(false)` + 手动 `setAlpha(0.5f)` 叠乘 → 实际 25% | 去掉 setAlpha，改文字色 `T.TEXT_3` |
| 快门中心「拍摄」在棕金底上看不见 | `ON_ACCENT` 又叠 `0xB3` alpha，深棕字压深棕底 | 用满值 `ON_ACCENT`；副状态字 `0x99`→`0xCC`，字号 9→9.5sp |
| 参数胶囊条最右一个像被切断 | `OVER_SCROLL_NEVER` 抹掉了滚动提示 | 恢复 `OVER_SCROLL_IF_CONTENT_SCROLLS` + 右侧 28dp 渐隐 |

### 4. 顺手修的真 bug

- **调试产物混进作品区**：`debug_latest.jpg` 被当成全景显示在「最近作品」和作品网格里。`PanoramaStore.listWorks` 增加 `debug_` / `frame_` 前缀过滤，作品数从 33 回到 32（真实张数）。
- **最近作品名截断**：原来显示被截断的长文件名，改成 `月-日 时:分`。

## 验证（全部真机实测）

编译：`./gradlew --offline :app:assembleDebug` BUILD SUCCESSFUL（JDK 17）。

| 验证项 | 方法 | 结果 |
|---|---|---|
| 两种皮肤 × 四页渲染 | 逐页 `uiautomator dump` | Material You 27/31/33/39 控件、玻璃 27/31/33/39，**零尺寸控件 0 个** |
| 折射是否生效 | 条纹探针 A1–A4 对照 | A1 直、A2 轻、A3 明显、A4 强 —— 管线确认工作 |
| 浅色 Material You | 逐页截图 + 目视 | 米白底 + 棕金主色，**无青绿残留**，状态栏深色可见 |
| 浅色选中态 | 修复后截图 | 「快速」深棕实心 vs 未选中浅米灰，一眼可辨 |
| 禁用按钮 | 云台页（未连设备） | 「左转5°/右转5°」文字可读 |
| 快门文字 | 拍摄页特写 | 「拍摄」清晰，下方状态小字可辨 |
| 底部遮挡 | 设置页滚到底 + 坐标量测 | 「关于」止于 y=2052，导航起于 y=2613，余量 561px，无遮挡 |
| prefs 还原 | 8 键逐项比对 | **逐键一致** |
| 系统明暗还原 | `settings get secure ui_night_mode` | `2`（自动），与测试前一致 |

截图：`06_UI重构截图/v142/03_交付终验/`，共 15 张（深色 my 5、深色 glass 5、浅色 my 5）。

## 已知限制（实测发现，非本轮引入）

1. **相机预览黑屏**：`dumpsys media.camera` 确认相机已占用（State 2，本进程），但取景区全黑、无帧。这是 vivo 上 `cmd start` 路径的既有问题，与 UI 改动无关 —— 也因此**拍摄页的玻璃折射无法用真实画面验证**（黑底看不出弯折），只在探针页的条纹背景上验证了折射管线。真机手动点击「开始拍摄」拍摄功能本身此前已验证可用。
2. **快门与「开始拍摄」双主 CTA**：首页同时存在两个强主色按钮，语义有重叠。属 v1.4.2 既有结构，本轮未改动。
3. **玻璃在纯深色背景上折射不明显**：底部导航浮在近黑背景上，弯折缺少可弯的细节；这是光学事实，不是参数问题 —— 页面上有内容滚动过去时才明显。

## 复现命令

```bash
# 编译（必须 JDK 17，PATH 里默认是 24）
export JAVA_HOME="C:/Program Files/Java/jdk-17"
cd 03_源码工程/MoiSpanoLite && ./gradlew --offline :app:assembleDebug

# 装 + 切皮肤 + 逐页截图
export PATH="$PATH:<android-sdk>/platform-tools"
BO="am broadcast -a com.deepai.moispano.DEBUG -n com.deepai.moispano/com.moispano.lite.DebugCommandReceiver"
adb install -r MoiSpano_v1.4.3_ui5.apk
adb shell $BO --es cmd style --ei style 1     # 0=Material You, 1=液态玻璃
adb shell $BO --es cmd page --es page device
adb shell $BO --es cmd capture
adb shell am start -n com.deepai.moispano/com.moispano.lite.GlassProbeActivity   # 折射参数扫描页
```

隐式广播会被 vivo 拦，`-n pkg/Receiver` 不能省。
