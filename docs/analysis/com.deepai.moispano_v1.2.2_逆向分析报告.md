# MoiSpano（com.deepai.moispano）v1.2.2 逆向分析报告

- 分析日期：2026-11-21
- 样本：`E:\AI_Workspace\com.deepai.moispano.apk`
- SHA-256：`1a53e74c71f365fc4f0e2f0b7a06267e16c10b1e4cfadde46dd0aaa58e10b35d`
- 分析环境：Windows / apktool 2.11.1 / jadx 1.5.1 / pyelftools 0.33 / capstone 5.0.7
- 说明：本报告为静态逆向（结合本目录已有的脱壳产物）。凡"推断"项均标注，未经真机抓包/动态验证。

---

## 0. 结论速览

| 维度 | 结论 |
|---|---|
| 产品形态 | 全景相机 App（MoisPano），配蓝牙电动云台 TL-6A / TL-6D，拍摄后本地拼接成 360°/720° 全景 |
| 核心技术 | 全景拼接与浏览引擎来自 **Dermandar**（`libcorenew.so` / `libviewer.so` / `libpanorenderer.so`），App 层是 Java + RxJava2/Retrofit2 的业务壳 |
| 加固 | **360 加固（Jiagu）**，`Application` 被替换为 `com.stub.StubApp`；APK 内只有 1 个 8.37 MB 的 `classes.dex`，业务代码运行时解密 |
| 壳的强度 | 中等。壳只保护 dex，**不校验随包 `.so`**；原生库未 strip，109 个 JNI 导出全暴露 |
| 云台协议 | BLE GATT 自定义协议：按设备名 `TL-6A` 扫描，服务 UUID 含 `1910`，`fff1` 写、`fff4` 通知，**17 字节定长指令帧**，指令在 native 拼装 |
| 后端 | `api.moispano.com` / `oss.moispano.com` / `h5.moispano.com` 全部下线，云端功能（作品/消息/评论/点赞）不可用 |
| 安全面 | 硬编码 8 家第三方平台密钥；全明文 HTTP；无任何请求签名；`allowBackup=true`；多个导出组件；targetSdk 30 |
| 签名 | 自签名证书 `CN=DeepAi`，RSA-2048 / SHA-256，v1 + v2（无 v3/v4） |

---

## 1. 样本指纹

| 项 | 值 |
|---|---|
| 文件大小 | 56,136,529 B |
| 包名 | `com.deepai.moispano` |
| versionName / versionCode | `1.2.2` / `122` |
| minSdk / targetSdk / compileSdk | 21 / 30 / 30 |
| 应用名 | `MoisPano`（`res/values/strings.xml: app_name`） |
| 版权声明 | `2017© All Rights Reserved` |
| 开发者标识 | 证书 `CN=DeepAi, OU=beijing deepai, O=beijing Deepai, L=beijing, S=xicheng, C=CN`；应用内隐私说明文本署名"三维润境科技有限公司" |
| 签名证书 | 自签名，序列号 `15C4D717`，有效期 2017-06-09 → 2042-08-31，指纹 `3620B97D0BB28AA433B4CD75103A8FFC3AE1C3DB` |
| 签名方案 | v1（`META-INF/MOSIPANA.RSA/.SF`）+ v2（APK Signing Block 4104 B） |

---

## 2. 包体结构

| 项 | 数量/大小 |
|---|---|
| ZIP 条目 | 2,327 |
| 解压后总大小 | 89,109,583 B（压缩后 55,761,341 B） |
| `classes.dex` | 1 个，8,372,748 B（壳） |
| `res/` | 2,214 个文件（1,591 PNG + 625 XML） |
| `lib/` | 54 个 `.so`（13 + 13 + 10 + 10 + 8，按 ABI） |
| `assets/` | 14 个文件，其中 4 个是 `libjiagu*.so`（754 KB ~ 776 KB） |
| `resources.arsc` | 1,024,788 B |
| 其他 | `okhttp3/internal/publicsuffix/publicsuffixes.gz`、`androidsupportmultidexversion.txt` |

**ABI 覆盖**：`arm64-v8a`、`armeabi-v7a`、`armeabi`、`x86`、`x86_64`。`armeabi` 里额外塞了百度地图的两个 SDK（`libBaiduMapSDK_base/map_v4_5_2.so`），说明是老项目按需拼装的产物。

15 个唯一原生库：`corenew`（全景核心）、`viewer`、`panorenderer`、`gvr`、`photoprocessing`、`RSSupport`、`rsjni`、`rsjni_androidx`、`imagepipeline`、`indoor`、`locSDK7b`、`weibosdkcore`、`wind`、`BaiduMapSDK_base/map`。

---

## 3. 加固与壳

### 3.1 壳结构

- `AndroidManifest.xml` 的 `android:name="com.stub.StubApp"`，`Application` 被壳接管。
- `assets/libjiagu.so / libjiagu_a64.so / libjiagu_x64.so / libjiagu_x86.so`：四 ABI 的 360 加固运行时。
- 壳 dex 反编译可见 7 个类：`com.stub.StubApp` + `com.qihoo.util.{a,b,c,Configuration,QHDialog}` + `R`。
- `StubApp` 声明了 20 余个 `native` 方法（`interface5~22`、`n010333`、`n0110` 等），全部由 `libjiagu` 动态注册实现。

### 3.2 壳的行为特征（字符串证据）

`libjiagu_a64.so` 中可见：`JIAGU_ENCRYPTED_DEX_NAME`、`JIAGU_HASH_FILE_NAME`、`JIAGU_APP_NAME`、`JIAGU_SO_BASE_NAME`、`/proc/self/maps`、`signal`。
→ 说明壳会：解密内嵌 dex、按 maps 自校验、用 signal 接管崩溃/反调试。

### 3.3 对逆向的实际影响

| 路线 | 结果 |
|---|---|
| 直接 jadx 打开 APK | 只能看到壳，业务代码是加密的 |
| 内存脱壳（Frida + dexdump） | 已产出 **136 个 dex / 158 MB**，jadx 反编译出 **6,232 个 java 文件**（本目录 `07_测试与工作区/work/dump_jadx_out/`） |
| apktool 重打包改 smali | **不可行**：360 的 method extraction 把 40 个方法（含 `SplashActivity.onCreate`）的方法体抽到 native，dump 出来永远是桩，重打包必闪退（已实测，产物留档 `07_测试与工作区/work/deadend_rebuild/`） |
| 改随包 `.so` | **可行**：壳不校验 `.so`，`libjiagu` 字符串表里无 `libcorenew` / `checkSign` 痕迹 |

---

## 4. 清单与组件

### 4.1 权限（24 条）

| 权限 | 用途 / 风险 |
|---|---|
| INTERNET / ACCESS_NETWORK_STATE / ACCESS_WIFI_STATE / CHANGE_WIFI_STATE | 联网、云端功能、OTA |
| CAMERA / RECORD_AUDIO / FLASHLIGHT | 拍摄、录像 |
| READ/WRITE_EXTERNAL_STORAGE、MOUNT_UNMOUNT_FILESYSTEMS | 相册与临时帧目录 |
| ACCESS_FINE/COARSE_LOCATION | 百度定位（蓝牙扫描在 Android 6~11 也需要定位） |
| BLUETOOTH / BLUETOOTH_ADMIN | 云台 BLE（**未声明** Android 12 的 `BLUETOOTH_SCAN/CONNECT`，因 targetSdk=30） |
| READ_PHONE_STATE、GET_ACCOUNTS、MANAGE_ACCOUNTS、WRITE_CONTACTS、WRITE_SETTINGS | 与全景业务无关，属第三方 SDK / 历史模板带入，权限面偏大 |
| REQUEST_INSTALL_PACKAGES | 应用内更新安装（`DownloadService`） |
| QUERY_ALL_PACKAGES | 检查微信/微博/QQ 是否安装（分享 SDK） |
| WAKE_LOCK、VIBRATE、MODIFY_AUDIO_SETTINGS | 拍摄常亮、快门反馈、音乐服务 |

**异常点**：清单里有三条畸形权限名，运行时会被系统忽略：

```xml
<uses-permission android:name="android..GET_ACCOUNTS"/>
<uses-permission android:name="android.permispermissionsion.WRITE_CONTACTS"/>
<uses-permission android:name="android.permispermissionsion.WRITE_SETTINGS"/>
```

### 4.2 组件

- **Activity 50 个**（含 1 个 `activity-alias`）、**Service 5 个**、**Provider 3 个**。
- 业务 Activity 全部集中在 `com.deepai.moispano.ui.activity`，命名与功能一一对应：`SplashActivity`、`MainActivity`、`ShooterActivity`（云台控制/拍摄）、`PreviewActivity`、`Pano720DetailActivity`、`ImageEditActivity`、`VrViewActivity`、`UpLoadActivity`、`LoginActivity`、`RegistActivity`、`RotatorChooseActivity` 等。
- **导出组件（外部可拉起）**：

| 组件 | 说明 |
|---|---|
| `SplashActivity` | LAUNCHER + `http://com.deepai.moispano` 深链 + `emms.intent.action.check_authorization` |
| `MusicService` | `exported=true` 且**无权限保护** |
| `MobGuardPullUpService` / `MobACService` | Mob（ShareSDK）拉活/统计服务，导出 |
| `com.deepai.moispano.wxapi.WXEntryActivity` | 微信回调 `activity-alias`，导出 |
| `Weibo ShareResultActivity`、`ShareSDK ReceiveActivity` | 带 intent-filter，隐式导出 |

### 4.3 内嵌第三方配置（明文）

| 项 | 值 |
|---|---|
| 百度定位 AK | `[已脱敏]` |
| 友盟 AppKey | `[已脱敏]` |
| Mob AppKey / AppSecret | `[已脱敏]` / `[已脱敏]` |
| ShareSDK `.appkey` | `[已脱敏]` |
| 微博 | AppKey `[已脱敏]`，AppSecret `[已脱敏]` |
| QQ / QZone | AppId `[已脱敏]`，AppKey `[已脱敏]` |
| 微信 | AppId `[已脱敏]`，AppSecret `[已脱敏]` |
| Facebook / Twitter | `[已脱敏]` / `[已脱敏]`（含 secret） |

> **本表已脱敏**：原报告中记录了 8 家平台的真实 AppKey/AppSecret。这些密钥由第三方原厂硬编码在其客户端中，属于其自身的安全缺陷；本仓库不承载、不传播这些凭据。复现分析请在自有样本上进行，并自行对照 `assets/ShareSDK.xml` 与清单 meta-data。

> ShareSDK 的 Facebook/Twitter/微信 secret 直接放在 `assets/ShareSDK.xml`，属典型的客户端密钥泄露面。

---

## 5. 业务架构

### 5.1 代码分层

| 包 | 规模 | 说明 |
|---|---|---|
| `com.deepai.moispano` | 273 java | 业务主体（MVP：`ui` / `mvp` / `data` / `network` / `cache` / `utils`） |
| `com.dermandar.dmd_lib` | 30 java | Dermandar 相机/云台/拍摄控制层（`DMD_Capture` 144 KB、`DMDCamera2` 106 KB） |
| `com.nativesystem` | 7 java | native 引擎的 Java 门面（`Core` / `Viewer` / `DMDHDR` / `DMDXMP`） |
| `com.dermandar.pano_library_2` / `viewerlibrary` | — | 全景拼接参数与查看器 |
| 第三方 | 6,000+ | 见第 9 节 |

技术栈：`RxJava2 + Retrofit2 + OkHttp3 + Gson`、`Dagger2`、`ButterKnife`、`EventBus`、`Glide/Fresco`、`GPUImage`、`ZXing`、`Google VR (Cardboard)`。

### 5.2 启动与主流程

```
StubApp(壳) → 解密 dex → App.onCreate()（MobSDK/UMConfigure 初始化）
   → SplashActivity（引导/版本检查/权限）
   → MainActivity（作品流 + 快门入口）
        ├─ 未登录 → LoginActivity（toCamera() 里的唯一门禁）
        └─ 已登录 → ShooterActivity（云台连接 + 实时预览 + 拍摄）
                       ├─ RotatorChooseActivity（选 TL-6A / TL-6D）
                       ├─ 拍摄 → FileManager 临时帧 → Core 拼接 → 输出全景
                       └─ Pano720DetailActivity / VrViewActivity / PanoDetaiActivity（浏览/分享）
```

### 5.3 拍摄管线（关键类）

| 类 | 职责 |
|---|---|
| `ShooterActivity` | 拍摄 UI，按云台型号（`tl6a`/`tl6d`）分支渲染，驱动 `DMD_Capture` |
| `DMD_Capture` | 拍摄状态机：`Core.startShooting()` / `canTakePhoto()` / `takingPhoto()` / `photoReady()`，陀螺仪经 `Core.updateGyro()` 进 native |
| `DMDCamera2` / `SensorService` | Camera2 封装 + 传感器（加速度/陀螺/磁力计）融合 |
| `VRkitRotatorManager` | BLE 云台管理（扫描、GATT、发指令、旋转完成回调） |
| `Core`（JNI） | 全景拼接引擎门面：`init` / `genEqui` / `beginStitching` / `finishStitching` / `deviceVertical` |

### 5.4 数据落盘

- SharedPreferences：`user`（登录态，键 `K_UUID`/`K_TOKEN`/`K_USERID`/`K_RONG_TOKEN` 等）、`rotatormodel`（`model=tl6a|tl6d`）。
- 外部私有目录：`Android/data/com.deepai.moispano/files/{temp,temp1,compress,compress360,video}`，帧文件按 `%02d.jpg` 命名。
- 成片经 MediaStore 写入相册；全景图写入 Google Panorama XMP（`XmpUtil`，命名空间 `http://ns.google.com/photos/1.0/panorama/`）。

---

## 6. 网络与后端

### 6.1 主机（`BuildConfig` + `Constant`）

| 常量 | 值 | 状态 |
|---|---|---|
| `API_HOST` | `http://api.moispano.com/` | DNS 不解析，后端已下线 |
| `OSS_HOST` | `http://oss.moispano.com/` | 同上 |
| `SHARE_HOST` | `http://h5.moispano.com/` | 同上 |
| `DownloadService.url` | `http://api.moispano.com/app/download` | OTA 失效 |
| 遗留调试域名 | `http://develop.hospitalityinspired.com.cn:8080`（`Constant.hostName`，未被 Retrofit 使用） | 代码模板残留 |

### 6.2 接口面

- `UserApiService` 14 个方法 + `WorkApiService` 28 个方法，路径集中在 `RequestApiPath`（46 条常量）。
- 账号：`api/user/login`、`register`、`thirdLogin`、`sendSms4Register`、`updatePWD`、`updateAvatar`…
- 作品：`api/work/findWorks`、`uploadWork`、`uploadWorkMp4`、`addPraise`、`addComment`、`findBarrage`…
- 设备：`api/lens/bindLens`、`api/lens/createLens`（鱼眼镜头绑定/认证）。
- **鉴权**：OkHttp 拦截器只加两个头——`X-AUTH-TOKEN: <UserCache 的 K_UUID>`、`Accept-language`。**无时间戳、无 nonce、无签名**。
- **传输**：全 `http://`，且 `android:usesCleartextTraffic="true"`。

> 结合本目录已有结论：`api.moispano.com` 的 A 记录已消失，登录/上传等请求必然超时，`ErrorTransformer` 里"请先登录或登录信息失效"分支永远不会被服务端触发，因此本地伪造的登录态不会被清。

---

## 7. 云台 BLE 协议

### 7.1 发现与连接（`VRkitRotatorManager`，已验证源码）

| 环节 | 实现 |
|---|---|
| 扫描 | `BluetoothLeScanner.startScan()`，回调里过滤 `device.getName().contains("TL-6A")`，命中即停扫 |
| 连接 | `device.connectGatt(ctx, false, callback)`，非自动连接 |
| 服务发现 | 遍历服务，`uuid.toString().contains("1910")` 即目标服务 |
| 写通道 | 特征 UUID 含 `fff1` → `rotatorCommander` |
| 通知通道 | 特征 UUID 含 `fff4` → `setCharacteristicNotification(true)`，回调驱动旋转状态机 |
| 断开 | 状态 0 时 `close()`，清空 `rotator`/`rotatorCommander` |

### 7.2 指令帧（native 拼装，`Java_com_dermandar_dmd_1lib_VRkitRotatorManager_sendCommand` @ `0xB3034`，588 B）

Java 侧 `rotate(dir, speed, angle, sessionId)` → `sendCommand(angle, dir, speedCode)`：

- `speedCode`：`0=20s`、`1=40s`、`2=60s`、`3=10s`（枚举 `VRkitSpeed`）
- 角度定点化：`angle / 360.0f`，再 `FCVTZS #12`（12 位小数定点），取 16 bit
- 缓冲区 17 字节，最终 `rotatorCommander.setValue(byte[])` + `rotator.writeCharacteristic(...)`

**帧结构（据指令序列还原，偏移从缓冲区首字节起）**：

| off | 值 | 含义（推断） |
|---|---|---|
| 0 | `0x11` | 帧长 17 |
| 1 | `0x01` | 命令类型 |
| 2–3 | `0x55 0x01` | 固定头/魔数 |
| 4–5 | `0x02 0x08` | 子命令 |
| 6–7 | `angHi angLo` | 角度，`(angle/360)*4096` 的 16 bit 大端序 |
| 8 | `dir==0 ? 1 : 0` | 方向零位标志 |
| 9 | `dirCode` | 方向码（1~4） |
| 10–13 | `88 88 00 00` | 固定填充 |
| 14–15 | `00 0D` | 固定尾 |
| 16 | `0x0A` | 结束符 |

> 标注为**推断**：字节布局来自对 `0xb3058~0xb30d0` 的栈写入指令逐条还原，未做 BLE 抓包比对。速度参数（20s/40s/60s/10s）没有进入该帧，说明是云台侧按"总时长"自行插值，或通过另一条指令下发。

### 7.3 状态机

`onCharacteristicChanged` 每收到一次通知就翻转 `isRotating`：奇数次 = 开始旋转，偶数次 = 结束旋转 → 触发 `VRkitRotatorManagerFinishedRotating(sessionId)`，随后 `angDir *= -1` 反向再转，用于 720° 分段拍摄的往复。

---

## 8. 全景引擎（native 层）

### 8.1 `libcorenew.so`

| 项 | 值 |
|---|---|
| 大小 / SHA-256（arm64） | 3,770,144 B / `e01451a2674c44b1a4347e4f51cfb03d3ef8334ba68b6695a1c6e5dabacfa2c6` |
| ABI | arm64-v8a / armeabi-v7a / armeabi / x86 / x86_64 五套 |
| 导出符号 | 5,429 个（`.dynsym` 完整，无 `.symtab`，等价于"未 strip"） |
| JNI 导出 | **109 个** |
| 依赖 | `libGLESv3/libEGL/libz/libstdc++`，并**静态内置 OpenSSL + curl** |

JNI 命名空间两套：

- `Java_com_nativesystem_Core_*`（约 100 个）：`init` / `init2` / `startShooting` / `takingPhoto` / `photoReady` / `beginStitching` / `finishStitching` / `genEqui` / `genEqui1` / `genEquiRect` / `updateGyro` / `updateCompass` / `deviceVertical` / `deviceHorizontal` / `isWhiteLabeled` / `controlStart|Move|End|Zoom` …
- `Java_com_dermandar_dmd_lib_VRkitRotatorManager_sendCommand`：云台指令（见第 7 节）。

另有大量未 strip 的 C++ 符号，可直接定位算法：`ShootingManager::update_gyro`、`checkRollPitchOK`、`SensorsManager::roll/pitch/yaw`、`fram::buildBlend` 等。

### 8.2 姿态门禁（本目录已有定论，复核一致）

- `Core.deviceVertical()` @ `0xB2754`，32 字节，仅 `return core->byte[0x187]`。
- 写点在 `ShootingManager::update_gyro`（`0xC868C` / `0xC8F50`），判据是姿态解算残差 `|x|`、`|y|` 与运行期容差比较，**与重力压哪个轴无关**。
- 因此"手机平放可拍、竖持反提示保持垂直"是引擎的坐标系语义，不是 Bug；Java 层 `mIsCanStartShooting` 只是读取该标志。
- 详细反汇编、常数表、补丁方案见 `姿态门禁逆向定论.md`。

### 8.3 授权与白标

- 字符串：`https://www.dermandar.com/php/license.php?bid=%s%c` → 引擎按 **build id** 向 Dermandar 申请授权。
- `Core.isWhiteLabeled()` 控制是否显示 Dermandar 的阴阳（YinYang）品牌视图 → 本 App 是 Dermandar 的白标客户。
- 内置 curl/OpenSSL 说明授权请求由 native 自行发出，Java 层无感。

### 8.4 其余原生库

| 库 | JNI 数 | 归属 / 作用 |
|---|---|---|
| `libviewer.so` | 23 | `com.nativesystem.Viewer`：全景查看器（`loadPanorama` / `touchZoom` / `setHeading` / `getImageXandY`） |
| `libpanorenderer.so` | 43 | Google VR `VrPanoramaRenderer`（GL 球面渲染） |
| `libgvr.so` | 176 | Google VR / Cardboard 全套（头显、屏幕捕获、控制器） |
| `libphotoprocessing.so` | 22 | `com.xinlan.imageeditlibrary`：Instafix/Ansel/Testino/XPro/Retro/BW/Sepia/Cyano/Georgia/Sahara/HDR 共 11 种滤镜 |
| `libindoor.so` + `liblocSDK7b.so` | 9 + 17 | 百度定位（室内定位 + 加密/编码） |
| `libweibosdkcore.so` + `libwind.so` | 5 + 3 | 微博 SDK（`riseWind`/`getinode`/`getfsid` 做 SSO 校验） |
| `libRSSupport.so` / `librsjni.so` / `librsjni_androidx.so` / `libimagepipeline.so` | 0 / 1 / 1 / 1 | RenderScript + Fresco 图像管线 |

### 8.5 原生库加固

arm64 的 13 个库全部具备 `RELRO`、`NX`、`stack canary`、`_chk`（fortify）；除 `libgvr.so`、`libpanorenderer.so` 外均 `BIND_NOW`。
唯一系统性弱点是**符号未剥离**：核心逻辑（拼接、姿态、云台）都能通过 `.dynsym` 直接定位，无需盲扫。

---

## 9. 第三方 SDK 清单

| SDK | 包 | 用途 |
|---|---|---|
| 百度定位 | `com.baidu.location`、`com.baidu.lbsapi`、`liblocSDK7b/libindoor` | 定位（蓝牙扫描前置条件） |
| 百度地图 | `libBaiduMapSDK_*`（仅 armeabi） | 作品地点展示 |
| 友盟 | `com.umeng.commonsdk`、`com.umeng.analytics` | 统计/崩溃 |
| Mob / ShareSDK | `com.mob.*`、`cn.sharesdk.*` | 一键分享（微信/QQ/微博/Facebook/Twitter） |
| 微博 SDK | `com.sina.weibo`、`com.weibo.ssosdk` | 微博登录/分享 |
| 腾讯开放平台 | `com.tencent.tauth/connect` | QQ 登录 |
| Google VR | `com.google.vr.*` + `libgvr/libpanorenderer` | 全景 VR 播放 |
| Fresco / Glide | `com.facebook.imagepipeline`、`com.bumptech.glide` | 图片加载 |
| RxJava2 / Retrofit2 / OkHttp3 | `io.reactivex`、`retrofit2`、`okhttp3` | 网络与异步 |
| Dagger2 / ButterKnife / EventBus | `dagger`、`butterknife`、`de.greenrobot.event` | DI / 绑定 / 事件 |
| ZXing | `com.google.zxing` | 扫码认证鱼眼镜头 |
| 图片选择/编辑 | `com.donkingliang.imageselector`、`com.xinlan.imageeditlibrary` | 选图、滤镜编辑 |
| Adobe XMP | `com.adobe.xmp`、`com.drew.metadata` | 全景元数据读写 |

---

## 10. 安全评估

| # | 问题 | 级别 | 证据 | 影响 |
|---|---|---|---|---|
| 1 | 8 家平台密钥硬编码（含 AppSecret/ConsumerSecret） | 高 | `ShareSDK.xml`、清单 meta-data | 可被冒用调用开放平台接口、伪造分享回调 |
| 2 | 全站明文 HTTP + `usesCleartextTraffic=true` | 高 | `BuildConfig`、清单 | 中间人可篡改登录/作品/OTA 响应 |
| 3 | 鉴权仅 `X-AUTH-TOKEN: UUID`，无签名/nonce/时间戳 | 中高 | `OkHttp3Utils.java:57` | 令牌可伪造、可重放（后端虽已下线，但设计缺陷成立） |
| 4 | `allowBackup=true` | 中 | 清单 | 未 root 设备也可经 adb backup 导出 `user` SP（登录态/手机号） |
| 5 | 导出组件缺乏权限保护 | 中 | `MusicService`、`MobACService`、`MobGuardPullUpService`、`WXEntryActivity` | 第三方 App 可拉起服务/触发回调，存在拉活与劫持面 |
| 6 | 原生库未 strip，符号与算法全暴露 | 中 | `.dynsym` 5,429 导出 | 拼接/姿态/云台协议逆向成本极低 |
| 7 | 内置完整 OpenSSL/curl 静态副本，版本不可见 | 中 | `libcorenew.so` 字符串 | 若为旧版存在已知漏洞面，且无法通过系统更新修复 |
| 8 | targetSdk 30 + 过宽权限（READ_PHONE_STATE、MANAGE_ACCOUNTS、MOUNT_UNMOUNT_FILESYSTEMS、QUERY_ALL_PACKAGES） | 中 | 清单 | 上架合规风险；Android 12+ 蓝牙权限模型不兼容 |
| 9 | 三条畸形权限名 | 低 | 清单 | 申请无效，说明清单被手工改坏 |
| 10 | 自签名证书 + 仅 v1/v2 | 低 | `MOSIPANA.RSA`、APK Signing Block | 无 v3 密钥轮换；自签名便于二次打包 |
| 11 | 代码模板残留调试域名/第三方站点 | 低 | `Constant.hostName`、`MineFragment` 淘宝链接 | 信息泄露、来源可追溯 |
| 12 | 无自研反调试/反 Root（仅依赖 360 壳） | 中 | 全量 grep 无 `isRoot/frida/xposed` | 壳一旦脱掉，运行期无二次防护 |

---

## 11. 复现步骤

```powershell
# 1. 指纹与包结构
python E:\tmp\moispano_re\01_overview.py

# 2. 解包清单与资源
java -jar E:\tmp\apktool_2.11.1.jar d -f -o E:\tmp\moispano_re\apktool E:\AI_Workspace\com.deepai.moispano.apk

# 3. 签名解析（PowerShell SignedCms）
#    见报告第 1 节；脚本化版本：02_extract_sig.py + 06_apksig.py

# 4. 原生库 ELF/JNI 清单
python E:\tmp\moispano_re\03_native.py

# 5. 云台指令反汇编
python E:\tmp\moispano_re\05_ble_disasm.py
python E:\tmp\moispano_re\07_rodata.py

# 6. 加固面
python E:\tmp\moispano_re\08_jiagu.py
python E:\tmp\moispano_re\09_hardening.py

# 7. 业务代码（复用已有脱壳产物）
#    jadx 目标：E:\AI_Workspace\11_摩派MoiSpano去登录\07_测试与工作区\work\dump\classes*.dex
#    产物：07_测试与工作区\work\dump_jadx_out\sources（6,232 java）
```

---

## 12. 未覆盖 / 待验证

1. **BLE 帧需抓包比对**：本报告帧结构为静态还原，建议用 `btsnoop` 抓一次 TL-6A 实拍，逐字节核对（尤其角度字节序与 `dirCode` 语义）。
2. **速度参数下发路径**：20s/40s/60s/10s 未出现在 17 字节帧中，可能在 `applyHack()` 分支或第二条指令里。
3. **`libcorenew` 授权实际行为**：`license.php?bid=` 的 `bid` 从何处来（APK 签名？assets？）未定位。
4. **`api/lens/bindLens` 的鱼眼认证逻辑**：与 `ScanActivity` 扫码绑定相关，未展开。
5. **壳的内嵌 dex 解密算法**：未做算法级还原（现有脱壳已满足分析需求）。

---

## 附录 A：产物清单

| 文件 | 说明 |
|---|---|
| `04_逆向资料/apk_filelist.txt` | 2,327 条 ZIP 条目（大小/压缩后/路径） |
| `04_逆向资料/native_report.json` | 54 个 `.so` 的 ELF 头、依赖、JNI 导出、符号表状态 |
| `04_逆向资料/strings_arm64-v8a_libcorenew.txt` | 核心引擎 19,331 条字符串 |
| `04_逆向资料/arm64-libs-hardening.txt` | 13 个 arm64 库的 RELRO/NX/BIND_NOW/canary 检测结果 |
| `07_测试与工作区/work/dump_jadx_out/sources` | 脱壳后 6,232 个 java 源文件（已有） |
| `姿态门禁逆向定论.md` | native 姿态判定完整反汇编（已有） |

## 附录 B：关键地址速查（arm64 `libcorenew.so`）

| 符号 | 偏移 | 大小 |
|---|---|---|
| `Java_com_nativesystem_Core_init` | `0xB20D4` | 500 |
| `Java_com_nativesystem_Core_startShooting` | `0xB0DB8` | 92 |
| `Java_com_nativesystem_Core_updateGyro` | `0xB24A0` | 376 |
| `Java_com_nativesystem_Core_deviceVertical` | `0xB2754` | 32 |
| `Java_com_nativesystem_Core_deviceHorizontal` | `0xB2774` | 32 |
| `Java_com_nativesystem_Core_genEqui` | `0xB1298` | 936 |
| `Java_com_dermandar_dmd_1lib_VRkitRotatorManager_sendCommand` | `0xB3034` | 588 |
| `ShootingManager::update_gyro` | `0xC84C8` | — |
