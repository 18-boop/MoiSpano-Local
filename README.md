# MoisPano — TL-6A 电动云台 360° 全景相机（摩派去登录重构版）

把「摩派 MoiSpano」（`com.deepai.moispano`）从一个需要联网登录、带云端 SDK 的商用相机 App，重构成一个**无账号、无网络、纯本地**的全景相机：直接接管原设备上的 DMD 原生拼接引擎，另配 OpenCV 作为第二套引擎，并用 Material 3 重写了全部界面。**配套硬件为 TL-6A 电动云台**（BLE 直连，无账号），App 与云台协同完成「转一圈、逐帧拍、本地拼」。

`Android 7.0+` · `arm64-v8a` · `纯 Java` · `无 INTERNET 权限` · `全部界面自绘`

> **这不是官方版本，也与原厂无关。** 本项目包含从原应用提取的私有原生库 `libcorenew.so`（`app/src/main/jniLibs/arm64-v8a/`），其著作权归原权利人，**未取得再分发授权**。详见 [NOTICE.md](NOTICE.md)。

![首页](docs/ui/01_首页.jpg)

## 现状

| 项 | 值 |
|---|---|
| 版本 | `1.8.30-bgstitch6`（versionCode 204） |
| 包名 | `com.deepai.moispano`（必须与原包一致，`Core.init2` 内有包名校验） |
| 架构 | 纯 Java，无 Kotlin；界面全部自绘（零 XML 布局） |
| 最低 / 目标 SDK | 24 / 35 |
| ABI | 仅 `arm64-v8a` |
| 验证机型 | vivo V2425A（Android 15）、POCO 23049PCD8G |

## 做了什么

### 1. 摘掉登录与联网

- 不声明 `INTERNET` 权限，不含登录、埋点、社区、分享、云同步 SDK。
- 原版按账号 + 设备指纹校验，未登录只放行内窥模式。本项目改用原包名通过原生库的包名校验，全部功能在本地解锁。
- 姿态门禁（原版要求手机按指定方向摆放才允许拍摄）已被拆解，判断逻辑保留在文档里但不再拦截。

### 2. 双拼接引擎

| 引擎 | 实现 | 输出 | 耗时（前台实测） |
|---|---|---|---|
| DMD 原生 | 复用 `libcorenew.so`，经最小 JNI 壳调用 | 4096×2048 | 1.4–1.6 s |
| OpenCV | ORB + 单应 + 分块累加 | 三档 2:1 精确 | standard ~6 s / high ~9 s / ultra ~6 s |

画质三档全部**精确 2:1**：`standard 2048×1024` / `high 4096×2048` / `ultra 6144×3072`。等距柱状投影 2:1 是格式定义，因此不裁边、不做二次旋转。

### 3. DMD 垂直视野修复

原版基线只有 46.1° 垂直 FOV（成片有效带 25.6%），修复后为 61.6–62.1°（34.5%）。

根因不在 `f35`、不在 `span`、不在 `genEqui` 宽度，而在 yaw 的取法：`yaw1 = sensorYaw; yaw2 = sensorYaw + nativeSpan` 会让引擎的帧挤在一起，垂直视野由「挤在一起 → 需要放大撑开」决定。改为直接取 native 积分器的 `gety1()/gety2()` 后恢复正常。完整 A/B 记录与九条已排除的死路见 [docs/analysis/DMD根因与标定可行性_v1.8.4.md](docs/analysis/DMD根因与标定可行性_v1.8.4.md)。

### 4. 后台拼接

前台 Service + 静态队列 + `PARTIAL_WAKE_LOCK`，Activity 只持有 UI 绑定。按 HOME 键退到后台后拼接继续，回到前台自动取回结果并打开查看器。

实测结论（vivo Funtouch）：**数据安全成立，后台速度受 ROM 管控。** freezer 在退后台 5 秒后冻结进程（`fg_to_bg_fgs_grace_duration=5000` + `use_freezer=true`），前台服务与 wakelock 都无法阻止，`dumpsys` 里能看到 wakelock 被 `mIsFrozen` 主动禁用。冻结期间 CPU 一字不动，但帧不丢；回前台解冻后继续跑完。详见 [docs/进度.md](docs/进度.md)。

### 5. 界面重构

按 Material 3 规范逐条校准（用本地 MD3 知识库作标尺），四页结构：首页 / 作品 / 云台 / 设置。作品页为双视图 + 双胶囊筛选；曝光锁在实拍生效。全部界面**零 XML 布局、纯 Java 自绘**。

| 首页 | 作品 |
|---|---|
| ![首页](docs/ui/01_首页.jpg) | ![作品](docs/ui/02_作品.jpg) |
| **云台** | **设置** |
| ![云台](docs/ui/03_云台.jpg) | ![设置](docs/ui/04_设置.jpg) |

> 截图取自 vivo V2425A（Android 15，1260×2800），对应 `v1.8.30-bgstitch6`。作品页前几项为拼接引擎的彩色校准条测试图，其后为实拍全景缩略图。

### 6. TL-6A 云台接入

按设备名扫描 BLE（服务 `1910`，命令 `fff1`，状态 `fff4`），17 字节命令帧驱动步进，`01` 运动中 / `02` 到位后才允许拍下一张。协议细节见 [docs/analysis/云台蓝牙协议逆向分析.md](docs/analysis/云台蓝牙协议逆向分析.md)。

## 构建

要求 JDK 17、Android SDK 35、Build Tools 35.0.0。仓库已包含 `libcorenew.so`，克隆后可直接构建。

```bash
# Windows（本机实测命令）
set JAVA_HOME=<jdk-17 路径>
gradlew.bat assembleDebug --rerun-tasks
```

产物：`app/build/outputs/apk/debug/app-debug.apk`（约 39 MB，含 OpenCV 全 ABI）。

> 改了 Java 源码后必须加 `--rerun-tasks`，否则 Gradle 的增量编译会漏掉改动（本项目踩过）。

单元测试：

```bash
gradlew.bat testDebugUnitTest
```

`local.properties` 不入库，请按本机 SDK 路径自行创建。

> **注意 `assembleRelease` 会丢 `libcorenew.so`。** Gradle 的 `stripReleaseDebugSymbols` 处理该库时静默失败并丢弃文件，产出的 release APK 缺 DMD 引擎。当前请用 `assembleDebug`，或自行对 unsigned release APK 手动签名（同样需先确认 `.so` 在包内，`unzip -l` 可查）。

### 直接安装

[Releases](https://github.com/18-boop/MoiSpano-Local/releases) 提供已签名 APK，覆盖安装即可：**包名 `com.deepai.moispano` 与原版一致**，替换原厂 App；已装本项目旧版的直接覆盖，不丢数据。

签名证书为 Android 公共调试证书（DN `CN=Android Debug`，SHA-256 `8bb5bef0…6621`），因此该 APK 带 `DEBUGGABLE` 标志。这是刻意选择——不引入私钥，任何人都能验证产物来自这份源码。

## 已知边界

- **只支持此设备族**：DMD 引擎是原厂为特定机型编的 arm64 私有库，相机 id、focal35、FOV 都在 V2425A / POCO 上标定。换机型需要重新校准 `Camera2Controller.getHorizontalFovDegrees()`。
- **垂直视野仍差 13.7°**：要到 75° 需要一个 `.mak` 或引擎内部标定，当前没有。追剩下的视野属于未完成项。
- **后台拼接速度不可控**：见上，是 ROM 行为，App 侧绕不过。
- **近物视差双影**：云台旋转轴未穿过镜头光心，近物双影是硬件来源，软件只能减轻。
- **debug 签名**：用 Android 通用调试证书签名（`CN=Android Debug`），带 `DEBUGGABLE` 标志。不用私钥是刻意选择——任何人都能验证 APK 与源码的对应关系，但**不该上架应用商店**。

## 仓库结构

```
app/                     应用模块（44 个 Java 文件，全部自绘 UI）
  src/main/jniLibs/      libcorenew.so（原厂私有库，已随仓库提供，见 NOTICE.md）
docs/analysis/           逆向与调参报告：DMD 根因、云台协议、UI 校准、取证
docs/ui/                 界面截图（当前版本 v1.8.30）
tools/extract_libcorenew.py  从自有原厂 APK 复现原生库（可选，仓库已含成品）
```

## 文档索引

| 文档 | 内容 |
|---|---|
| [docs/进度.md](docs/进度.md) | 最新进度、后台拼接实测、DMD 视野校准全过程 |
| [DMD根因与标定可行性](docs/analysis/DMD根因与标定可行性_v1.8.4.md) | 垂直视野根因 + 九条已排除死路 |
| [DMD为什么调不动_复盘](docs/analysis/DMD为什么调不动_复盘_20261127.md) | 跨版本复盘 |
| [云台蓝牙协议逆向分析](docs/analysis/云台蓝牙协议逆向分析.md) | TL-6A 帧格式与 GATT |
| [姿态门禁逆向定论](docs/analysis/姿态门禁逆向定论.md) | 原版门禁如何拆 |
| [libcorenew_复用可行性](docs/analysis/libcorenew_复用可行性_取证报告.md) | 原生库取证 |
| [UI重构说明_v1.4.0_液态玻璃](docs/analysis/UI重构说明_v1.4.0_液态玻璃.md) | 历史文档：v1.4.x 深色液态玻璃的材质分工。当前版本已改为浅色 Material 3 单皮肤，仅作演进记录 |

## 许可

自有代码 MIT，第三方组件与原生库的权利归各自权利人。见 [NOTICE.md](NOTICE.md)。
