# NOTICE · 权属与第三方组件

本项目不是「摩派 / MoiSpano / Dermandar / DMD」官方软件，与原权利人没有任何隶属或授权关系。它是一个面向自有设备的本地改造版本。

## 1. 原厂私有原生库 `libcorenew.so`（本项目**包含**）

| 项 | 值 |
|---|---|
| 是否随仓库分发 | **是**，路径 `app/src/main/jniLibs/arm64-v8a/libcorenew.so` |
| 大小 | 3,770,144 B |
| SHA-256（仓库内版本） | `bef115f6ac5735bf6194f7d66ae8084b33da31da0bdc90ae141949e31e9d8a75` |
| SHA-256（原厂未改动版） | `e01451a2674c44b1a4347e4f51cfb03d3ef8334ba68b6695a1c6e5dabacfa2c6` |
| 来源 | 从自有设备上 `com.deepai.moispano` 安装包中提取 |
| 权利归属 | 归原权利人（Dermandar 及其许可方）所有 |
| 授权状态 | **未取得再分发授权** |

**这是明知风险下的取舍。** 该库是上述 App 的核心拼接引擎，不含它项目无法运行，因此本项目选择随仓库一并提供，而非要求使用者自行提取。若权利人提出异议（DMCA 或其他通知），本项目承诺在收到通知后**立即移除** `app/src/main/jniLibs/arm64-v8a/libcorenew.so` 及对应的 Release 附件，仓库其余自有代码继续以 MIT 许可保留。

补丁位置（可逐字节核验，`python tools/extract_libcorenew.py` 使用同一组值）：

| 偏移 | 原值（`b.eq`） | 现值（`b`） | 位置 |
|---|---|---|---|
| `0xB70B0` | `890c0034` (`0x34000C89`) | `64000014` (`0x14000064`) | `fram::blend` 调试转储分支 |
| `0xBC3B0` | `28120034` (`0x34001228`) | `91000014` (`0x14000091`) | `pano::finishShot` 调试转储分支 |

如需自行复现，可用 `python tools/extract_libcorenew.py <你的原厂.apk>` 在本机提取并打补丁，输出与仓库内的字节完全一致；脚本不联网、不下载。

该库在本项目中仅以原样二进制形式被加载调用，未做反编译重建。为使它在修改过的环境下可运行，做了两处**最小二进制修补**：把 `fram::blend` 与 `pano::finishShot` 内的两段纯调试转储分支改为无条件跳转（原代码 `fopen` 失败后仍调用 `fprintf/fwrite`，触发 `FORTIFY: null FILE*` → SIGABRT）。共 6 字节，文件长度不变，未修改任何算法逻辑。取证报告见 `docs/analysis/libcorenew_复用可行性_取证报告.md`。

## 2. JNI 兼容壳

`app/src/main/java/com/nativesystem/Core.java`、`com/dermandar/dmd_lib/DMD_Capture.java`、`VRkitRotatorManager.java` 是为上述原生库所需而重写的**最小方法签名壳**，非原作者代码。类名与方法签名沿用原库要求，仅为满足 `RegisterNatives` 查找。

## 3. 第三方开源组件

运行时（打进 APK，经 `releaseRuntimeClasspath` 实测仅此 3 项）：

| 组件 | 版本 | 许可 | 用途 |
|---|---|---|---|
| OpenCV (Android) | 5.1.0 | Apache License 2.0 | 第二套拼接引擎（ORB + 单应） |
| AndroidX ExifInterface | 1.3.7 | Apache License 2.0 | 全景图元数据读写 |
| AndroidX Annotation | 1.9.1 | Apache License 2.0 | 编译期注解，运行时无实际代码 |

仅测试用（**不进入发布 APK**）：

| 组件 | 版本 | 许可 |
|---|---|---|
| JUnit | 4.13.2 | Eclipse Public License 1.0 |
| AndroidX Test (ext-junit / runner / core) | 1.2.1 / 1.6.2 / 1.6.1 | Apache License 2.0 |

各依赖的许可证名称与版本已对照 Maven POM 元数据核实（`~/.gradle/caches`）。

## 4. 图标

界面图标来自 Google Material Symbols。字体与图标的授权条款见 `ICONS-LICENSE.md`（随仓库提供）。

## 5. 本项目自有代码

`com.moispano.lite` 包下的 Java 源码、`docs/` 中的文档与截图，采用 MIT 许可，见 `LICENSE`。该许可**不覆盖**上述原生库与原厂资源。

## 6. 关于逆向分析报告

`docs/analysis/` 下的报告记录了原厂 APK 的结构分析。其中涉及的第三方平台凭据（各 SDK 的 AppKey/AppSecret）**已全部脱敏**处理，本仓库不承载、不传播这些密钥。相关结论用于说明原实现的设计缺陷，不构成对任何系统的攻击指导。

