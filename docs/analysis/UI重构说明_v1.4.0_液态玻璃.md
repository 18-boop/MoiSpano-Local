# MoiSpanoLite UI 重构说明 · v1.4.0 液态玻璃

> 目标：参考 `E:\AI_Workspace\12_DJI_Mimo与Insta360_UI逆向分析` 的 DJI Mimo UI 与功能分级，把 MoiSpanoLite 从"功能能跑"的原生界面重做成安卓原生 + 苹果式液态玻璃（Liquid Glass）的完整视觉体系；业务逻辑（相机、云台 BLE、DMD/OpenCV 拼接、作品管理）全部保留。
>
> 时间：2026-11-23　工程：`03_源码工程/MoiSpanoLite`　包名：`com.deepai.moispano`　版本：`1.4.0-ui`（versionCode 140）

---

## 一、参照来源

| 来源文件 | 取用内容 |
|---|---|
| `12_.../05_分析报告/01_DJI_Mimo_UI逆向分析.md` | 深色底 + 青绿强调色、大圆角卡片、悬浮底部导航、沉浸取景页控制台 |
| `12_.../05_分析报告/03_双App_UI对比与复用建议.md` | 页面信息架构（首页 / 作品 / 设备 / 设置）、卡片-胶囊-分段控件的复用建议 |
| `12_.../05_分析报告/13_DJI功能面板详解.md` | 功能分级：拍摄主路径 vs 参数面板，参数按"拍摄 / 云台 / 拼接"分组收进底部半屏 |
| `12_.../04_设计素材/组件切片/DJI_底部玻璃导航_深色.png` | 底部导航的透明度、边缘高光、圆角与图标-标签排布（真机截图比对） |

不引入任何 UI 库（工程离线构建、无 Material Components / 无模糊库），全部自绘 `Drawable` + 原生 `View`。

---

## 二、设计系统（新增文件）

| 文件 | 行数级别 | 职责 |
|---|---|---|
| `T.java` | 84 | 设计令牌：颜色、字号、圆角、间距、触控尺寸、字体（regular/medium/bold/mono） |
| `Glass.java` | 270 | 液态玻璃材质：`Surface` 四层绘制（暗底渐变 → body sheen → 顶部镜面高光斑 → rim light 描边），外加 `card / panel / pill / pillSelected / accentPill / dangerPill / circle / rounded / ripple` 工厂 |
| `Glyph.java` | 339 | 自绘图标（Path 线性图标）：HOME/ALBUM/GIMBAL/SETTINGS/SHUTTER/BACK/CLOSE/MORE/SCAN/SAVE/SHARE/INFO/DELETE/WAVE/… |
| `AuroraView.java` | 111 | 氛围背景：多层线性/径向渐变光晕（青绿 → 蓝紫），让玻璃有颜色可"折射" |
| `Insets.java` | 96 | Edge-to-edge 适配：状态栏/导航栏 inset，`extraTop/extraBottom` 以 dp 计 |
| `W.java` | 422 | 程序化 UI 构造工具：text/medium/bold/display/sectionLabel、card、action（PRIMARY/GLASS/DANGER）、chip、iconButton、rowItem、empty、divider、Segmented 分段控件、press 缩放反馈 |
| `GlassNav.java` | 166 | 底部悬浮胶囊导航（4 tab + 右侧快门），选中态 accent 胶囊 + 图标变色 |
| `GlassSheet.java` | 168 | 玻璃底部半屏（原生 Dialog）：拖动条、标题、关闭键、滚动体、86% 高度上限、底部安全区 |
| `ShutterButton.java` | 86 | 圆形快门：accent 实心球 + 内环 + 主标签"拍摄" + 副标签（张数/状态） |
| `ThinProgress.java` | 68 | 5dp 细进度条（含 indeterminate 呼吸） |
| `Prefs.java` | 106 | 偏好单一数据源（挡位/步进/速度/画幅/分辨率/镜头/引擎/云台模式），首页-拍摄页-云台页-设置页共用 |
| `Thumbs.java` | 89 | 缩略图异步加载 + 复用缓存 |
| `ShareProvider.java` | 93 | 原生 ContentProvider（`content://com.deepai.moispano.share/<文件名>`），用于系统分享，不用第三方 FileProvider |

Tokens 关键值：背景 `#05070A`、强调 `#3FE0C8`、主文字 `#F2F6F8`、次文字 `#B3F2F6F8`、卡片圆角 20dp、胶囊 999dp、页面左右 20dp、底部悬浮区 152dp。

> 注意：青绿强调色上**不使用白字**（对比度不足），实心 accent 按钮一律用深色字 `ON_ACCENT`。

---

## 三、页面结构与功能映射

| 页面 | 原有能力 | 新 UI 形态 |
|---|---|---|
| 首页 `HomePage` | 启动拍摄、导入图片、挡位选择 | 标题区（OFFLINE PANORAMA / MoisPano）+ 云台状态卡 + 主 CTA 卡（新建全景：开始拍摄 / 导入）+ 挡位分段卡（快速 12 / 均衡 20 / 质量 30，带帧数与说明）+ 最近作品横排缩略 |
| 作品 `AlbumPage` | 作品列表、打开、删除、导入 | 标题 + 计数 + 导入按钮；筛选胶囊（全部 / 最近 7 天 / 本月）；3 列**方形**玻璃缩略网格（360° 角标 + 日期）；长按进"作品操作"半屏（打开/保存到相册/分享/删除） |
| 云台 `DevicePage` | BLE 扫描、连接、电量、步进、速度、手动微调 | 设备状态卡（56dp 图标 + 状态胶囊 + 电量条 + RSSI + 扫描并连接）；拍摄步进 5 档胶囊（1/5/10/12/18/30°均分）；转动速度 4 档（10/20/40/60s）；手动微调（左转/右转 5°） |
| 设置 `SettingsPage` | 默认挡位、画幅、分辨率、镜头、拼接引擎、路径、日志、版本 | 三组玻璃卡片 + 玻璃行（图标 + 标题 + 副标题 + 当前值 + chevron），点击弹单选半屏；所有改动写回 `Prefs` |
| 拍摄 `CaptureActivity` | 相机预览、逐帧拍摄、云台联动、DMD/OpenCV 拼接、稳定提示 | 全屏取景 + 顶部玻璃行（返回 / 云台状态胶囊 / 参数）+ 悬浮稳定胶囊 + 底部玻璃控制台（挡位分段、状态/说明/参数行、细进度条、手动方向、圆形快门、完成并拼接） |
| 参数半屏 `GlassSheet` | 挡位/云台模式/步进/速度/镜头/画幅/分辨率/引擎/调试/恢复默认 | 分组玻璃半屏（拍摄挡位 / 云台 / 拍摄参数 / 拼接 / 调试），全部为胶囊控件，滚动 + 底部安全区 |
| 查看器 `ViewerActivity` | 全景球面查看、保存到相册、删除 | 全屏球面 + 玻璃顶栏（返回 / 文件名与日期 / 更多）+ 底部玻璃条（复位视角 / 保存到相册）+ "作品操作"半屏（保存/分享/信息/删除） |
| 调试 `DebugActivity` | 实时日志、导出 | 同套玻璃皮肤 + 等宽日志卡 + 行数统计 + 清空/导出 |

中央快门：`GlassNav` 右侧独立 64dp 圆形快门，任何页面一键进拍摄页。

---

## 四、功能行为保持不变的部分

- 云台协议、`GimbalController` 状态机、扫描/连接/断开、手动微调 5°、电量/RSSI 回调：未改逻辑，只换外观。
- DMD 原生拼接与 OpenCV 传感器姿态拼接、`applyPreset` 对步进/转速/引擎的联动：保留，并新增写回 `Prefs`。
- 作品目录 `Pictures/panoramas`、导入、保存到相册、MediaStore 写入：未改。
- 调试广播 `com.deepai.moispano.DEBUG`、`DUMP` 权限、日志系统：未改。
- 稳定提示（"保持设备垂直"）判定逻辑：未改，只把提示放到顶部悬浮胶囊。

---

## 五、真机验证记录（POCO F5 / Android 15，1080×2400，440dpi）

截图目录：`06_UI重构截图/`

| 截图 | 页面 | 结论 |
|---|---|---|
| `01_首页.png` | 首页 | 标题区、云台卡、主 CTA、挡位分段、最近作品、悬浮导航 + 快门均正常；状态栏未被遮挡 |
| `02_作品.png` | 作品 | 标题+计数、筛选胶囊、3 列方形缩略（360° 角标 + 日期）正常；空态与有作品两种状态都验过 |
| `03_云台.png` / `03b_云台_底部.png` | 云台 | 步进 6 档与速度 4 档胶囊完整均分显示、无裁切；手动微调两按钮完整、滚动到底与导航有间距 |
| `04_设置.png` / `04_设置_底部.png` | 设置 | 8 行设置完整、值未被裁切、长路径自动换行；滚动到底"关于"卡片完整、底部留白充足 |
| `05_拍摄页.png` | 拍摄页 | 相机预览正常（非黑屏）；云台状态胶囊与稳定胶囊上下分离不重叠；底部控制台挡位/状态/参数/进度/快门完整；云台实连时快门显示"拍摄 20 张" |
| `06_参数半屏.png` | 参数半屏 | 5 个分组完整、胶囊控件齐全；背景为不透明玻璃、底部不被手势条压住 |

### 验证中发现并已修复的问题

| # | 问题（真机现象） | 根因 | 修复 |
|---|---|---|---|
| 1 | 云台页步进/速度选项完全不可见 | `W.margin(0, WRAP_CONTENT, …)` 把宽度写成 0 | 宽度改 `WRAP_CONTENT`，步进 6 档改均分 weight + 小内边距 + 12.5sp |
| 2 | "右转 5°"按钮不见 | 同上，宽 0 且无 weight | 改 `LayoutParams(0, wrap, 1f)` + 左边距 |
| 3 | 云台页/设置页底部卡片被悬浮导航压住 | 页面底部留白 118dp 不足 | 统一 152dp |
| 4 | 拍摄页顶部"云台状态"与"稳定提示"两个胶囊重叠 | `Insets.padSystemBars` 的 extraTop 被当作 px，实际只偏移 64px | 内部按 dp 换算（`T.dp()`）后两胶囊正确分层 |
| 5 | 进作品页直接闪退（`IllegalArgumentException: The key must be an application-specific resource id`） | `View.setTag(android.R.id.text1, …)` 用系统资源 id 作 key | 改为自定义 `Cell` holder + 单参数 `setTag` |
| 6 | 作品缩略图是竖长方形不是方形 | GridView item 未锁定宽高比 | 新增 `SquareFrame.onMeasure`，高度 = 列宽 |
| 7 | 参数半屏透字、最后一行被手势条覆盖 | 半屏用 `Glass.card`(alpha 0.42) 且未加底部 inset | 改 `Glass.panel`(0.80) + `padSystemBars(bottom)` |
| 8 | 半屏"步进 18° / 20 张"长文案挤压 | 文案过长 | 缩短为"步进 18°" |
| 9 | 底部导航透出后方文字 | 导航面板过透 | 导航改用 `Glass.panel` |
| 10 | 步骤 6 个 30° 被裁切 | 6 个 chip 超出卡片宽度 | 均分 weight + 文案内边距压缩 |

### 尚未验证（环境受限）

- **查看器 `ViewerActivity`**：已改完并编译，但因手机无线调试中途掉线（`局域网 adb` 不可达，USB 也已拔），未能在真机截图确认。作品页点击缩略图 → 查看器的路径需要补测。
- **完整拍摄链路实测**：拍摄页 UI 显示"云台与相机已就绪 / 20 张 / 约 37s"，但尚未按下快门跑完一圈并拼接（约 40s + 拼接耗时）。

---

## 六、构建与产物

- 构建：`JAVA_HOME="C:/Program Files/Java/jdk-17" ./gradlew --offline :app:assembleDebug`
  - 注意：默认 `java` 为 JDK 24（major 68），Gradle 8.10 不支持，必须显式用 JDK 17。
- 产物：`03_源码工程/MoiSpanoLite/app/build/outputs/apk/debug/app-debug.apk`
- 交付副本：`MoiSpano_v1.4.0_ui2.apk`（38 MB）
- SHA-256：`2db8b77d8937004e59ae74764be4843da7f3594956acd1e31c4bff6dd3915038`
- 版本：`versionCode 140 / versionName 1.4.0-ui`；新增 `ShareProvider` 已在 `AndroidManifest.xml` 注册（`${applicationId}.share`）

## 七、源码改动清单

新增：`T/Glass/Glyph/AuroraView/Insets/W/GlassNav/GlassSheet/ShutterButton/ThinProgress/Prefs/Thumbs/ShareProvider/HomePage/AlbumPage/DevicePage/SettingsPage`

重写：`MainActivity`（四页 + 悬浮导航 + 导入/选择器）、`CaptureActivity`（仅 UI 层，业务回调保留）、`ViewerActivity`、`DebugActivity`

删除：`Ui.java`（旧 UI 工具，已无引用）

资源：`res/values/colors.xml`、`res/values/styles.xml`（新增 `Theme.MoiSpanoLite.Capture`）、`res/anim/moi_sheet_in.xml`、`res/anim/moi_sheet_out.xml`

Manifest：`CaptureActivity` 指定 `Theme.MoiSpanoLite.Capture`（全屏黑底），新增 provider

---

# 1.4.1（2026-11-23 · 折叠参数 + 材质切换）

## 一、拍摄页改成"折叠参数条"（大厂拍摄 App 的交互）
常驻一行显示当前值的胶囊，点谁展开谁，选完自动收起，同一时间只展开一组：

| 胶囊 | 展开内容 | 应用后行为 |
|---|---|---|
| 18° | 步进 1/5/10/12/18/30° | 写入 `Prefs.step`、挡位改自定义、抽屉收起 |
| 20s | 速度 10/20/40/60s | 写入 `Prefs.speed` + `sequence.setManualSpeed` |
| 主摄 | 后置镜头列表（Camera2 实际枚举） | 重启相机流 |
| 16:9 | 16:9 / 4:3 | 更新预览比例 |
| 1080P | 1080P / 720P | 重启相机流 |
| OpenCV | DMD 原生 / OpenCV 姿态 | 切拼接引擎 |
| 自动 | 自动 / 手动 | 切换手动微调面板 |

- 展开面板在原位（参数条下方、快门上方）生长，带标题 + "收起"，`160ms` 淡入上移；选择后 `170ms` 自动折叠。
- 拍摄中（`captureActive`）拒绝展开，提示"请先结束本次拍摄"。
- 胶囊宽度重排后 6 个标签一行放得下（`18°/20s/主摄/16:9/1080P/OpenCV`），不再需要横向滚动。

## 二、界面风格开关（默认原生，可切液态玻璃）
| 模式 | 材质实现 | 说明 |
|---|---|---|
| 安卓原生（默认） | `Glass.plate()` 返回 `GradientDrawable`：实色 `#14181E`/`#1B2028`/`#0C0F14` + 1px 描边 `#2A313A` | 完全不透明，文字永不透底，Material 深色观感 |
| 液态玻璃 | 原 `Surface` 四层自绘（暗底渐变 / body sheen / 顶部镜面 / rim light），卡片 alpha 0.42、面板 0.86 | 半透明 + 高光边缘 |

- 开关位置：设置 → 其他 → **界面风格**（`安卓原生（默认）` / `液态玻璃`）。
- 切换后 `recreate()` 重建壳层；所有材质入口集中在 `Glass.*`，一次开关覆盖首页/作品/云台/设置/拍摄/查看器/调试全部页面。
- 玻璃模式下的半屏 `GlassSheet` 额外启用 `window.setBackgroundBlurRadius(28dp)`（API 31+），是真实的系统级背景模糊。

## 三、内置调试控制接口（不点屏幕）
广播（**必须显式指定组件**，vivo/Android 8+ 会拦隐式广播）：

```
adb shell am broadcast -n com.deepai.moispano/com.moispano.lite.DebugCommandReceiver   -a com.deepai.moispano.DEBUG --es cmd <命令> [extras]
```

| cmd | extras | 作用 |
|---|---|---|
| `page` | `--es page home/album/device/settings` | 切四页（走 Intent 带回，进程不在也会拉起） |
| `style` | `--ei style 0/1` | 切原生/玻璃并重建界面 |
| `capture` | — | 打开拍摄页 |
| `drawer` | `--es group step/speed/lens/ratio/res/engine/mode` | 展开对应参数组（等价于点胶囊） |
| `fold` | — | 收起参数抽屉 |
| `start` | `--ei step/--ei speed/--ei shots` | 开始串行拍摄 |
| `stop`/`reset` | — | 停止 |
| `finish` | `--ez force true` | 结束并拼接 |
| `shot` | — | 单张 |
| `step` | `--ei degrees/--ei direction/--ei speed` | 云台单步 |
| `engine` | `--ez opencv true` | 切引擎 |
| `view` | — | 打开最近结果 |
| `status` | — | 只刷新状态文件 |

状态回读：`/sdcard/Android/data/com.deepai.moispano/files/Pictures/panoramas/debug_status.json`。

## 四、本轮真机验证（vivo V2425A · Android 15 · 无线调试 局域网 adb）
已验证：首页、设置页（含界面风格行）、拍摄页折叠条、展开"拍摄步进"/"转动速度"抽屉、原生 vs 玻璃材质对比、云台 BLE 连接（TL-6A · 100%）、相机实时预览。

未验证（如实记录）：`cmd start` 触发后 `sequenceShot` 仍为 0、无新帧产生，日志不可读（vivo 限制 logcat），拍摄链路待查；查看器页面未截图。

截图目录：`06_UI重构截图_vivo/`（原生 01/02/03/04/08/10/11/12，玻璃 06/09）。
