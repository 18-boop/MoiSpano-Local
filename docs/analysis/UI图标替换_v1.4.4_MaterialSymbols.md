# 图标替换：手绘 Path → Material Symbols Outlined

版本：`v1.4.4-icons`（versionCode 144）
状态：**已完成真机验证（两套皮肤 × 四页）**
日期：2026-11-25

## 问题

原界面全部图标由 `Glyph.java` 用 `Canvas` / `Path` 手绘，在 24×24 网格上靠目测摆坐标。表现出来是：

- **线条粗细不统一**：有的图形 1.6dp，有的 1.9dp，并排放着就有轻有重
- **曲线不在栅格上**：拐点位置随意，放大看有轻微歪斜
- **语义乱配**：一个通用波浪线 `WAVE` 同时表示「拍摄分辨率」「拼接引擎」「正在载入」三件无关的事；「后置镜头」画成了一对引号；「保存位置」用的是房子（易读成首页）
- **重复**：设置页 8 行里五角星用了 3 次、波浪线用了 2 次，扫视时无法靠图标区分功能

## 方案

换成 Google 官方图标集 **Material Symbols Outlined**（Apache 2.0），weight 300。

选它的原因：与 Material You 同一血脉，在本项目 `ui_style=0` 的 M3 皮肤下线条气质天然一致；weight 300 的细线比默认 400 更贴近原设计的克制感；官方 24px 网格保证光学重心、留白、圆角全部对齐。

### 转换方式

Material Symbols 的 SVG 用 `viewBox="0 -960 960 960"`，路径数据在 960 用户单位、Y 轴负向的空间里。**路径数据一字不改**，只在 VectorDrawable 里加一层 group 变换映射到 24dp 视口：

```xml
<group android:scaleX="0.025" android:scaleY="0.025" android:translateY="24">
```

`scale = 24/960 = 0.025`，`translateY = +24` 抵消负向偏移。这样官方路径保持原样，后续要升级图标只需重跑同一个转换。

### 代码改动

`Glyph.java` 重写了内部实现，**对外 API 完全不变** —— 所有调用点（`W.iconButton`、各页面 `Glass`/`W` 里的用法）一行没改：

| 原 API | 现状 |
|---|---|
| `new Glyph(context, kind, color)` | 不变 |
| `.color(int)` | 不变，改为对 Drawable 重设 `PorterDuffColorFilter` |
| `.kind(Kind)` | 不变 |
| `.strokeWidthDp(float)` | **保留为 no-op** —— 这些是填充矢量而非描边路径，没有线宽可调；保留方法体是为了老调用点继续编译 |

图标通过 `PorterDuff.Mode.SRC_IN` 着色，所以同一份资源同时服务 Material You 与液态玻璃两套皮肤，不需要为皮肤准备两份资源。

## 语义修正（顺带修掉的老问题）

替换过程中把原来语义错配的图标重新指了位，并新增了 11 个枚举值：

| 设置项 | 原图标 | 现图标 | 理由 |
|---|---|---|---|
| 拍摄分辨率 | `WAVE` 波浪线 | `high_quality` | 波浪线和分辨率毫无关系 |
| 拼接引擎 | `WAVE` 波浪线 | `hub` | 节点互联，比波浪线更像「拼接融合」 |
| 默认挡位 | `STAR` 五角星 | `panorama_photosphere` | 挡位就是全景张数档，五角星像收藏 |
| 界面风格 | `STAR` 五角星 | `palette` 调色板 | 星形完全读不出「风格」 |
| 画幅比例 | `CAMERA` 相机 | `aspect_ratio` | 相机图标读不出「比例」 |
| 后置镜头 | `LINK` 引号状 | `camera_enhance` | 原来那个形状像一对引号 |
| 调试日志 | `CLOCK` 时钟 | `terminal` 终端 | 时钟像「定时」而非「日志」 |
| 正在载入 | `WAVE` 波浪线 | `progress_activity` | 波浪线和「加载」无关 |

新增枚举：`RESOLUTION`、`ENGINE`、`STYLE`、`LOADING`、`ASPECT`、`STEP`、`SPEED`、`LENS`、`PANORAMA`、`IMPORT_FILE`、`LOG`。
原有枚举全部保留，因此不会有调用点因枚举缺失而编译失败。

## 顺带修掉的对比度缺陷

真机验证时发现底部导航**未选中**的图标和文字对比度不达标。根因是它们用的是 `T.TEXT_3` —— 一个全局三级文字色，玻璃皮肤下 alpha 只有 40%（`0x66F2F6F8`）。

`TEXT_3` 在全工程有 20+ 处用途（注释、"信号 --"、空态提示等），直接改它会连带影响一大批本来正常的次要文字。因此新增专用 token：

```java
/** Nav bar idle icon+label: deliberately more opaque than TEXT_3 so thin 24dp glyphs clear 3:1. */
static int NAV_IDLE;
```

三套主题分别赋值：玻璃 `0xB8F2F6F8`、Material 深色 `withAlpha(TEXT, 0xC4)`、Material 浅色 `withAlpha(TEXT, 0xD8)`。`GlassNav.java` 里 4 处 `T.TEXT_3` 改为 `T.NAV_IDLE`。

**实测对比度**（截图像素测量，WCAG 图形基线 3:1）：

| 位置 | 修复前 | 修复后 |
|---|---|---|
| 浅色 · 未选中（作品/云台） | 2.92:1 ❌ | **5.14:1** ✅ |
| 玻璃 · 未选中（作品） | 2.83:1 ❌ | **4.00:1** ✅ |
| 玻璃 · 未选中（云台） | 2.94:1 ❌ | **4.10:1** ✅ |

## 资源清单

`app/src/main/res/drawable/` 内 37 个 `ic_*.xml`，全部为 Material Symbols Outlined wght300。
`ic_launcher.xml` 是原有的应用图标，不属于本批。

构建时做过校验：`Glyph` 引用的资源 0 个缺失；探索阶段下载的 37 个多余候选已全部删除，源码包里只留真正用到的。

许可与来源见工程根 `ICONS-LICENSE.md`（含 Apache 2.0 全文、原始 URL 模板、转换说明）。

> 踩坑记录：`ICONS-LICENSE.md` 最初放在 `res/drawable/` 里，aapt 因目录含非资源类型文件报错。许可证必须放工程根。

## 离线构建

图标已固化为工程内的 VectorDrawable，**不依赖任何运行时下载**。
`./gradlew --offline :app:assembleDebug` 通过，exit 0。

## 真机验证

设备 vivo V2425A / Android 15，两套皮肤 × 四个页面，共 8 张验收截图。

| 验证项 | 结果 |
|---|---|
| 编译（离线） | ✅ exit 0 |
| APK 版本号 | ✅ `aapt2` 确认 `versionCode 144` / `1.4.4-icons` |
| 安装 | ✅ `Success` |
| 首页 · Material You 浅色 | ✅ 四图标清晰，选中态胶囊明确 |
| 作品页 · 浅色 | ✅ 图片图标、下载按钮、导航均清晰 |
| 云台页 · 浅色 | ✅ 3D 旋转图标与导航一致 |
| 设置页 · 浅色 | ✅ 8 行图标逐个核对，语义正确、无缺损 |
| 首页/作品/云台/设置 · 玻璃深色 | ✅ 图标全部可见，无发黑 |
| 导航对比度 | ✅ 两皮肤均 ≥4:1（修复前 2.8–2.9） |
| prefs 还原 | ✅ 8 键与测试前快照 `diff` 完全一致 |
| 系统状态还原 | ✅ `screen_off_timeout=30000`、`mStayOn=false` |

设置页 8 行图标逐项核对结果：默认挡位 = 全景球体、画幅比例 = 画幅框、拍摄分辨率 = HD 屏幕、后置镜头 = 相机增强、拼接引擎 = 节点互联、保存位置 = 文件夹、界面风格 = 调色板、调试日志 = 终端。全部匹配。

## 产物

| 文件 | 大小 | SHA-256 |
|---|---|---|
| `MoiSpano_v1.4.4_icons.apk` | 41,016,074 B | `33ab97edc059eea7d1057d9bd83a44136bcc43188c404607e836e267936a1c8f` |
| `MoiSpano_v1.4.4_icons_src.tar.gz` | 1,606,221 B | `bfae9b4237f019a1496e338d00d6f498523156f7e66b93ff44c4655350a755de` |

源码包含 37 个图标 XML、`ICONS-LICENSE.md`、重写后的 `Glyph.java`、新增 `NAV_IDLE` 的 `T.java`。

## 截图归档

`06_UI重构截图/v142/04_图标替换/`：

- `00_新旧对照.png` — 离屏渲染的新旧对比（导航 / 设置页 / 快门空态）
- `F1-F4_my_*.png` — Material You 浅色四页
- `FG1-FG4_glass_*.png` — 液态玻璃深色四页
- `prefs_before_icons.xml` / `prefs_after_icons.xml` — prefs 快照与还原核对

## 可选调整

图标风格若还想变，只需改 URL 重跑转换：

- 加粗：`wght300` → `wght400`
- 圆润：`materialsymbolsoutlined` → `materialsymbolsrounded`
- 实心：路径加 `/fill1`
