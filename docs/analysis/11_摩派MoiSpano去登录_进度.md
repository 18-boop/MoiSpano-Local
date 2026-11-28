# 摩派 MoiSpano 云台 APP 去登录 — 进度

## 一句话现状

**已跑通并在真机验证**：不改 APK、不重打包、不碰签名 —— 用 root 向 App 私有目录写入一个 `user.xml`（SharedPreferences `"user"`），App 即视为已登录；点快门按钮从「踢去登录页」变为直接进云台控制页 `ShooterActivity`。原版 APK 保持原样运行。

## 关键信息

| 项 | 值 |
|---|---|
| 目标 APK | `E:\AI_Workspace\com.deepai.moispano.apk` |
| 包名 | `com.deepai.moispano` |
| 版本 | v1.2.2 (versionCode 122, minSdk 21, targetSdk 30) |
| 原包 SHA-256 | `1a53e74c71f365fc4f0e2f0b7a06267e16c10b1e4cfadde46dd0aaa58e10b35d` |
| 加固 | 360 加固（Jiagu），壳入口 `com.stub.StubApp`，业务代码运行时解密 |
| 云台型号 | DLK35102 |
| 测试机 | POCO F5 (marble)，KSU root，Android 15 |
| 用户需求 | 长期可用 / 本地登录（随便输账号密码或内置离线账号） |

## 最终方案（唯一有效路线）

**root 写 SharedPreferences，不改包。**

```
/data/data/com.deepai.moispano/shared_prefs/user.xml
```

关键键值：

| 键 | 值 | 作用 |
|---|---|---|
| `K_UUID` | `offline-uuid-0001` | **登录态唯一判据**，非空即已登录 |
| `K_USERNAME` | `offline` | 显示在「我」页面 |
| `K_TOKEN` | `offline-token-0001` | 接口 token，伪造即可（本地功能不校验） |
| `K_USERID` | `10001` | 用户 ID |
| `K_CELL_PHONE` | `13800000000` | 手机号占位 |
| `K_RONG_TOKEN` | `offline-rong-0001` | 融云 IM token 占位 |

一键脚本：`apply_offline_login.py`

```bash
python apply_offline_login.py            # 写入登录态 + 云台型号 tl6a + 冷启动验证
python apply_offline_login.py --check    # 只查状态（登录态 + 云台型号）
python apply_offline_login.py --restore  # 删除 user.xml，回登录页
```

脚本自动取 App 真实 uid（`stat -c %U`）并 `chown`，换机/重装后可直接复用。写入时**同时**落 `rotatormodel.xml` = `tl6a`，免去首次启动手动点选型号。

### 云台型号对应关系（已验证）

| App 内选项 | SP 值 | 外观 | 是否 DLK35102 |
|---|---|---|---|
| TL_6A/6C | `tl6a` | 白色立式三脚架 | ✅ **是** |
| TL_6D | `tl6d` | 粉色锥形圆台 | ❌ 否 |

代码只有这两个取值（`RotatorChooseActivity.java:39/47`），默认落 `tl6d`，所以必须手动/脚本改成 `tl6a`。该值影响 `ShooterActivity` 的 UI 分支（`ShooterActivity.java:410/705/731/821`，共 9 处判断）。

## 登录链分析结论（已验证）

- `App.isLogin()` 仅判 `UserCache.getUUID()` 非空；`UserCache` = `SharedPreferences("user")`
- **App 启动不强制登录**：删掉 `user.xml` 仍能进 `MainActivity`
- **真正的拦截点**：`MainActivity.toCamera()`（快门按钮）
  ```java
  if (App.getInstance().isLogin()) {
      startActivity(new Intent(this, ShooterActivity.class));  // 进云台
  } else {
      LoginActivity.start(this);                               // 踢去登录
  }
  ```
- `ShooterActivity`（云台控制页）**完全不含 `isLogin()` 判断** —— 云台连接走蓝牙本地，与账号无关
- 登录只影响云端功能：作品上传、消息、评论、点赞（`UpLoadActivity` / `MessageFragment` / `MineFragment` 等）

## 真机验证记录（2026-11-20）

| 测试 | 操作 | 结果 |
|---|---|---|
| 未登录点快门 | 删除 `user.xml` → 点 (540,2280) | `topResumedActivity=LoginActivity` ✅ 复现"去登录" |
| 已登录点快门 | 写入 `user.xml` → 冷启动 → 点快门 | `topResumedActivity=ShooterActivity` ✅ 进入云台页 |
| 持久性 | `am force-stop` 后冷启动 | 仍直接进 `MainActivity`，`user.xml` 未被壳层清理 ✅ |
| 账号回显 | 点「我」页 | 显示 `offline`（即写入的 `K_USERNAME`），无"未登录"/无登录按钮 ✅ |
| 删除回退 | `--restore` 后点「我」页 | 显示「未登录」 ✅ 方案可逆 |
| 权限 | dumpsys package | CAMERA/RECORD_AUDIO/LOCATION/STORAGE 全部 `granted=true` ✅ |
| 云台页渲染 | 截图 | "保持设备垂直"校准引导正常显示；**预览为实时活画面**（未接云台也能出图，摄像头是手机自身的） |
| 云台型号选择 | 设置 → 选择云台 → 点 `tl_6a_ll` | `rotatormodel.xml` 写入 `model=tl6a`；默认值是 `tl6d`，DLK35102 应选 TL_6A/6C ✅ |
| 姿态门禁定位 | 读 `DMD_Capture.java:2754-2761` | `mIsCanStartShooting` 只由 native `Core.deviceVertical()` 决定；`false` 时 `startShooting()` 在 2366 行静默早退（不弹 Toast）→ 这就是"点了没反应"的根因 |
| 重力传感器实测 | `dumpsys sensorservice` 读 gravity | 平放桌面时 `(0.55, 0.00, 9.79)` → Z 轴为主 = 手机水平；**此时"保持设备垂直"是正确判断，不是 bug** |
| 30s 挂网观察 | 冷启动后等 30s 再查 | `K_UUID`/`K_TOKEN` 原样保留，未被清 ✅ |

设备上装的确为**原版 APK**（拉取 base.apk 算 SHA-256 = `1a53e74c...`，与原包逐字节相同）。

## 登录态不会被自动清除（已验证）

App 里唯一会自动清登录态的地方是全局错误拦截器：

```java
// ErrorTransformer.java:32
if ("请先登录或登录信息失效".equals(baseHttpResult.getMessage())) {
    App.getInstance().getUserCache().clear();   // 清空 K_UUID
}
```

**但这条永远不会触发**，因为后端已下线：

| 证据 | 结果 |
|---|---|
| `api.moispano.com` DNS（PC `nslookup`） | 超时，无 A 记录 |
| `api.moispano.com` DNS（手机 `ping`） | `ping: unknown host` |
| `curl http://api.moispano.com/` | `http_code=000`，连接超时 |
| 域名注册状态（RDAP verisign） | `moispano.com` 仍注册（到期 2027-09-05，NS = `a.share-dns.com`），但 **api 子域不再解析** → 后端已下线 |
| `ExceptionEngine`（网络异常处理器） | 全程无 `clear()` 调用，连接失败只弹"连接失败" |

网络异常走 `ExceptionEngine` 分支，只提示"连接失败"，**不碰 `user.xml`**。假 token 永远等不到服务端拒绝，登录态长期有效。

## 关键文件表

| 文件 | 说明 |
|---|---|
| `apply_offline_login.py` | **交付脚本**：一键写入/检查/还原离线登录态 |
| `07_测试与工作区/work/user.xml` | SP 模板（明文 XML） |
| `07_测试与工作区/work/patched/libcorenew.so` | **姿态门禁补丁**：`deviceVertical` 恒 true（arm64-v8a） |
| `07_测试与工作区/work/re/patch_libcorenew_vertical.py` | 打补丁 + 校验（三重保护） |
| `07_测试与工作区/work/re/install_patched_lib.sh` | 设备端安装/检查/还原补丁版 `.so` |
| `姿态门禁逆向定论.md` | native 判定完整逆向报告（含订正 720 报告的错误结论） |
| `07_测试与工作区/work/dump_jadx_out/` | jadx 反编译的业务代码（分析依据） |
| `07_测试与工作区/work/dump/` | Frida 脱壳 dex（136 个，classes03 含全部业务类） |
| `07_测试与工作区/work/dec_real/` | 由 classes03.dex 反编译的真实业务 smali |
| `07_测试与工作区/work/deadend_rebuild/` | 重打包失败版留档（闪退，见死路清单） |
| `07_测试与工作区/work/shot_camera_nologin.png` | 未登录点快门 → LoginActivity（对照证据） |
| `07_测试与工作区/work/shot_shooter.png` | 已登录点快门 → ShooterActivity（成功证据） |
| `07_测试与工作区/work/shot_mine.png` | 「我」页显示 offline |
| `07_测试与工作区/work/shot_after_restore.png` | 删除后「我」页显示「未登录」 |

## 已完成

- [x] 确认 360 加固壳，静态不可改
- [x] Root + Frida + frida-dexdump 内存脱壳（136 dex）
- [x] 修复 dex 头 → jadx 分析登录逻辑
- [x] 定位拦截点 = `MainActivity.toCamera()`，非启动流程
- [x] 定位登录态存储 = `SharedPreferences("user")` 的 `K_UUID`
- [x] root 写入 `user.xml` → 真机验证绕过成功
- [x] 前后对照实验（未登录 vs 已登录点快门）
- [x] 持久性验证 + 可逆性验证（`--restore`）
- [x] 封装成一键脚本 `apply_offline_login.py`，端到端实测通过
- [x] 脚本升级：同时写入云台型号 `tl6a`，`--check` 一并回显型号
- [x] 云台型号判定 DLK35102 = TL_6A/6C（非 TL_6D），真机验证 `rotatormodel.xml` = `tl6a`
- 定位"保持设备垂直"根因：native `Core.deviceVertical()`，非登录问题
- [x] 逆向定论：`deviceVertical` 未被加固加密，就在 `libcorenew.so` @ `0xB2754`（32 字节），逻辑 = `return core->byte[0x187]`；写入点 `0xC868C`/`0xC8F50`，判据是 `|x|`/`|y|` 与容差比较（详见 `姿态门禁逆向定论.md`，已订正 720 报告里"符号不存在/无法静态分析"的错误结论）
- [x] 生成补丁 `07_测试与工作区/work/patched/libcorenew.so`（`deviceVertical` 恒 true，改 8 字节，长度不变）
- [x] 清理闪退版 APK 到 `07_测试与工作区/work/deadend_rebuild/`

## 死路清单

| 路线 | 为什么不行 |
|---|---|
| 直接 jadx 分析登录逻辑 | 真实代码加密在 `libjiagu.so`，静态只有壳 |
| 不脱壳直接改 smali | 壳校验失败 |
| **apktool 重打包改 `App.isLogin()` + `LoginPresenter`** | **已试，闪退**。根因：360 method extraction 把 40 个方法（含 `SplashActivity.onCreate`）的 body 抽进 `libjiagu.so`，dump 出来永远是 native 桩；重打包必然缺方法体。留档在 `07_测试与工作区/work/deadend_rebuild/` |
| Frida hook（运行时 patch） | frida 17 的运行时不自带 Java bridge，需 frida-compile 打包；打包后 `frida-java-bridge` 与 ART 版本不匹配，`Java.use()` 报 `invalid address` |
| `apkutils3` 提取 dex | API 调用全失败 |
| **输入任意账号密码登录** | **已证不可行**。`LoginModel.getLoginData()` 必须请求 `api/user/login`，服务端已关停 → 永远失败。且 `onError` 里还会 `userCache.clear()`，越试越干净 |
| **云端功能（作品/消息/评论/点赞）** | 同上，`api.moispano.com` 已下线，这些功能**无解**，非本方案缺陷 |

## 环境坑

- adb：使用 Android SDK platform-tools 中的 `adb`（本机 PATH 未包含，需显式指定）
- MSYS 路径转换已禁用，给原生工具（java/jadx/apktool/signer）传 `E:/` 风格路径
- 项目路径含中文 → `apktool b` 的 aapt2、`frida-compile` 都会失败，**必须移到纯 ASCII 路径**（`E:/tmp/`）
- frida-server 启动：`frida-server -D`（`-D` = daemonize）；nohup 后台会被 adb 会话回收
- frida-server 连接：`adb forward tcp:27042 tcp:27042`，连 `127.0.0.1:27042`
- 本机 python 无 `python3`，用 `python`
- shell 里写 XML heredoc 会把引号转义成 `\x27` → **必须本地写文件再 `adb push`**

## 局限 / 未覆盖

- **需要 root**：这是唯一的硬性前提。非 root 设备无解（重打包路线已证明不可行）
- **云端功能不可用**：`api.moispano.com` 后端已下线（DNS 不解析），作品上传、消息、评论、点赞**永久不可用**，与本方案无关
- **卸载 App 会清数据**：需重跑 `apply_offline_login.py`
- **未接云台实测**：`ShooterActivity` 页面已进入、预览已是活画面、型号已切 `tl6a`，但 DLK35102 物理连接未验证
- 姿态门禁未绕过（不影响登录）：`Core.deviceVertical()` 是 native 判定。**已逆向清楚**：`libcorenew.so`
  @ `0xB2754`，逻辑仅 `return core->byte[0x187]`（32 字节包装）。写入点 `0xC868C`/`0xC8F50` 在
  `ShootingManager::update_gyro` 内，判据是姿态解算后的 `|x|`、`|y|` 与运行期容差比较，
  **与「重力压哪个轴」无关** → 这就是「竖着拿反而提示保持垂直、平放却可拍」的原因。
  已产出补丁 `07_测试与工作区/work/patched/libcorenew.so`（恒 true，改 8 字节，长度不变），待上机验证

## 2026-11-20 22:30 · 真机验证结果（已完成）

**姿态门禁补丁：验证通过。**

设备：POCO F5（`marble` / 23049PCD8G），无线 ADB `局域网 adb`，KernelSU root。

| 项 | 原版 `.so` | 补丁版 `.so` |
|---|---|---|
| 进入 `ShooterActivity` | 正常 | 正常 |
| 中央提示 | **保持设备垂直** | **点击屏幕任意位置开始拍照** |
| 点击屏幕 | — | **拍照进行中，请在下个提示出现后向右或向左旋转** |

同样的持机姿势（手机平放，对着显示器），只换了 `libcorenew.so`，提示文案与行为就变了。补丁有效。

`/proc/<pid>/maps` 显示 `libcorenew` 有 3 处映射；进程未崩溃；文件属主/权限保持 `system:system 755`。

**已验证的完整判定链**：`deviceVertical` @0xB2754 → `core->byte[0x187]` → 由 `ShootingManager::update_gyro` @0xC868C/0xC8F50 写入 → 依据 `|x|`/`|y|` 姿态解算残差。把 getter 改成恒 `true` 即可从 Java 层放行，不需要改任何陀螺/拼接逻辑。

---

## 2026-11-20 22:30 · 新发现：进入拍摄界面必崩（App 自身 bug，与补丁无关）

**症状**：点橙色快门进 `ShooterActivity` 立刻闪退回桌面。

**崩溃**：
```
java.lang.RuntimeException: Canvas: trying to draw too large(317050880bytes) bitmap.
  at android.graphics.drawable.BitmapDrawable.draw
  at android.widget.ImageView.onDraw
```

**根因**（`ShooterActivity.java:729`，`onCreateSub()` 内，`onCreate` 末尾无条件调用）：
```java
String recentlyPhotoPath = getRecentlyPhotoPath();   // MediaStore 按 date_added DESC 取最新一张
ivAlbumThumbnail.setImageBitmap(
    FileUtils.getBitmapFromUri(this, getImageContentUri(recentlyPhotoPath))
);
```
`FileUtils.getBitmapFromUri()` → `BitmapFactory.decodeFileDescriptor()`，**无 `inJustDecodeBounds`、无 `inSampleSize`、无 try-catch**。相册缩略图把最新一张照片按原始分辨率全量解码进内存。

**为什么正好 317050880**：相册里最新一张是手机自带相机拍的 `PANO_20261120_221628.jpg`，**18080 × 4384**。`18080 × 4384 × 4 = 317,050,880` —— 与日志数字逐字节吻合。

**对照实验（已验证）**：
- 最新照片是 18080×4384 全景 → 原版 `.so` 也崩，补丁版也崩
- 把该图移出 MediaStore 最新位置 → **原版 `.so` 正常进入拍摄界面**，显示「保持设备垂直」

所以这是 App 既有缺陷，任何大图（18080×4384、7232×10960 等 ≥ 约 2500 万像素）都会触发，与本次补丁无关。

**App 里已有正确实现但没用上**：同类里就有 `getSmallBitmap(path, w, h)` + `calculateInSampleSize()`（`ShooterActivity.java:1070-1085`），缩略图路径却没用。

**规避办法**：进拍摄界面前，确保相册最新一张不是超大图（把全景图挪进子目录或删掉 MediaStore 记录即可）。

**取证要点**：`content delete --uri content://media/external/images/media --where "_id=N"` 会**连同文件一起删**（Android 11+ 回收站机制），文件落到 `/storage/emulated/0/DCIM/.globalTrash/.<name>`，`mv` 回来 + `am broadcast -a MEDIA_SCANNER_SCAN_FILE` 即可完全恢复。

---

## 下一步

1. ~~**上机验证姿态门禁补丁**~~ → **已完成，验证通过**（见上文「真机验证结果」）。补丁产物保持原样，`07_测试与工作区/work/patched/libcorenew.so`；设备当前已还原为原版 `.so`。

2. **（新）处理相册缩略图崩溃**：进拍摄界面前把大图移出「最新一张」位置，或日后做 LSPosed hook `FileUtils.getBitmapFromUri` 加 `inSampleSize`（可选，不做也能用）。

3. **拍一张完整 720° 全景做端到端**：需要蓝牙云台 TL-6A/TL-6D 连接，否则只能手持分段。
4. 把手机放上云台接 DLK35102，实测蓝牙连接 + 拍摄 + 720° 合成。补丁重新安装命令：
   ```bash
   cd <你的逆向工作目录>
   ./install_patched_lib.sh --check    # 先看是原版还是补丁版
   ./install_patched_lib.sh            # 安装（自动备份原版）
   ./install_patched_lib.sh --restore  # 一键还原
   ```
5. 云端功能无解，不必再投入

---

## 2026-11-20 23:10 · 缩略图修复模块（已构建，待授权启用）

- 产物：`07_测试与工作区/work/thumbfix/moispano-thumbfix.apk`（约 13 KB），SHA-256 = `0379ee97005c4250de3b1d96154400f724c78d9628adfb5b95f1ec2374d8dc6b`。
- 模块包名 `com.moispano.offlinefix`，仅 hook `com.deepai.moispano` 的 `FileUtils.getBitmapFromUri(Context, Uri)`；两处调用均为 `ShooterActivity` 相册缩略图，不碰拍摄、合成和云端逻辑。
- 解码改为先读尺寸、再按 2 的幂采样，最长边不超过 2048。18080×4384 的触发图使用 `inSampleSize=16`，输出 1130×274，ARGB 内存约 1.18 MiB（原为 317050880 字节）。
- APK 已通过 apksigner v1/v2/v3 校验及 apktool 反编译复核；签名密钥 `07_测试与工作区/work/thumbfix/thumbfix.keystore` 保留用于后续升级。
- `apply_offline_login.py` 已补充启动前唤醒屏幕和 dismiss keyguard，修复息屏时误报“未知 Activity”；重新端到端实测通过，进入 `MainActivity`，登录态 `offline` / 型号 `tl6a` 正常。
- **手机当前未安装 LSPosed/Vector，修复模块尚未安装，未做真机启用验证。** 候选框架为稳定版 Vector v2.2 (3080)；安装框架属于系统级修改且需重启，必须经用户确认后进行。

---

## 2026-11-20 23:46 · 缩略图方案已撤销，TL-6A 连接验证通过

- 用户取消大图闪退修复。`com.moispano.offlinefix` 已停用并卸载，Vector 当前 `Enabled Modules: 0`；测试时恢复的全景图已放回原来的 `.trashed-1797778748-PANO_20261120_221628.jpg`，MediaStore 最新图片恢复为普通照片。Vector / RescueX 框架保留，RescueX 已正常启动、上次结果 `SUCCESS`，并已设 `DRY_RUN=false`。
- `VRkitRotatorManager.java:48-58` 直接 BLE 扫描广播名包含 `TL-6A` 的设备，`DMD_Capture.java:2027-2036` 自动扫描或重连，不依赖系统经典蓝牙配对列表。系统当前已有 `TL-6A_201810000000` 的 LE 配对记录。
- App 的 `BLUETOOTH_SCAN`、`BLUETOOTH_CONNECT`、定位权限均为 `granted=true`，蓝牙 `ON`、定位开启，排除权限和开关问题。
- 冷启动 `MainActivity` → 点快门 → `ShooterActivity`，23:45:43.142 开始扫描，23:45:44.739 找到设备并发起 GATT，23:45:45.190 BLE 连接成功，23:45:45.215 App 输出 `rot connected`。后续未出现 `rot disconnected` / `BLE-DISCONNECTED`，系统保持 `ACL LE:Y`，连接稳定。
- 证据：`07_测试与工作区/work/moispano_ble_repro.png`、`07_测试与工作区/work/moispano_ble_repro_logcat.txt`、`07_测试与工作区/work/moispano_ble_stability_bluetooth.txt`。当前停留在已连接的 `ShooterActivity`，无需再次系统配对。

---

## 2026-11-23 19:05 · MoiSpanoLite UI 重构 v1.4.0（液态玻璃）

- 参照 `12_DJI_Mimo与Insta360_UI逆向分析` 的 DJI Mimo UI 与功能分级，把 Lite 分支界面整体重做：深色液态玻璃、安卓原生自绘组件、四页 + 中央快门、拍摄页玻璃控制台、参数玻璃半屏、查看器与调试页同套皮肤。
- 工程：`03_源码工程/MoiSpanoLite`（包名 `com.deepai.moispano`）。产物 `MoiSpano_v1.4.0_ui2.apk`（38 MB），SHA-256 `2db8b77d8937004e59ae74764be4843da7f3594956acd1e31c4bff6dd3915038`；构建需 JDK 17（系统默认 JDK 24 会让 Gradle 8.10 报 "Unsupported class file major version 68"）。
- 详细说明见 `01_文档与报告/UI重构说明_v1.4.0_液态玻璃.md`，真机截图见 `06_UI重构截图/`。
- 已真机验证：首页、作品（空态 + 有作品）、云台（含滚动到底）、设置（含滚动到底）、拍摄页、参数半屏。修掉 10 个真机问题（0 宽控件、底部留白、Insets 单位、`setTag(android.R.id)` 闪退、缩略图非方形、半屏透字等）。
- 未完成：查看器真机截图（无线调试掉线）、完整拍摄→拼接链路实测。
- 遗留测试数据：作品目录 `/sdcard/Android/data/com.deepai.moispano/files/Pictures/panoramas/pano_20261123_test.jpg`（从 DCIM 复制的测试图），验证完需删除。
- 无线调试：POCO F5 序列号（已隐去），掉线后用 `adb mdns services` 找 `_adb-tls-connect` 再 `adb connect <ip>:<port>`；注意 `局域网 adb` 是另一台 vivo V2425A，别连错。

## 2026-11-23 23:20 · MoiSpanoLite v1.4.1-ui3（折叠参数 + 材质切换）

- 拍摄页参数改为折叠条：6 个值胶囊 + 原位展开抽屉（标题/收起/选项），选完 170ms 自动折叠，同时只展开一组。
- 新增"界面风格"开关（设置→其他）：默认安卓原生实色材质，可切液态玻璃；切换走 recreate，材质统一由 Glass.plate/Surface 分派。
- 玻璃模式下半屏启用系统级背景模糊（API31+ setBackgroundBlurRadius）。
- 内置调试接口扩展并全部真机验证：page / style / capture / drawer / fold（显式组件广播才能送达，隐式被 vivo 拦）。
- 真机：vivo V2425A Android 15，无线 adb 局域网 adb（5555 稳定；mDNS 端口会变）；无需 root。
- 产物：MoiSpano_v1.4.1_ui3.apk（38MB，versionCode 141，SHA-256 804730b7…e8d）。
- 待查：cmd start 未产生帧（sequenceShot 恒 0），vivo logcat 不可读；查看器未截图。


## 2026-11-24 01:20 · v1.4.2-ui（液态玻璃接入 + 原生 Material You）

**一句话**：液态玻璃换成成熟的第三方 `QWEA0/Liquid-Glass-Android v2.0.11`（真折射），
原生模式改成跟随系统动态取色的 Material You，两套都在真机跑通截图。

- 依赖：`com.github.QWEA0:liquidglass:v2.0.11`（JitPack），`minSdk 23→24`，APK 39 MB
- 新增 `LiquidGlass.java`（Java 包装）、`GlassProbeActivity`（材质探针页，`cmd probe` 打开）
- `T.java` 重写：颜色运行时字段 + `applyStyle` 按「玻璃 / Material You」两套赋值
- `GlassNav`：玻璃模式改用 `LiquidGlassView` 铺底
- `Insets`：新增 `applyBarIconContrast`，浅色面自动切深色系统栏图标
- `Glass`：M3 卡片去描边、主按钮改纯色
- 调试广播必须显式指定组件 `-n com.deepai.moispano/com.moispano.lite.DebugCommandReceiver`（vivo 拦隐式）
- 交付：`MoiSpano_v1.4.2_ui4.apk`，SHA-256 `5a236636392dc87a5bf1cb2503f7494ca32f3991bc1e5ba4c5ae3f6f05f8251b`
- 待办：玻璃铺到拍摄页控制台/半屏；浅色下次要文字对比度；`cmd start` 仍不出帧（拍摄链路待查）
