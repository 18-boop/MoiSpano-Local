# libcorenew.so 复用可行性 — 取证结论（2026-11-21）

对象：`com.deepai.moispano` v1.2.2 的 `lib/arm64-v8a/libcorenew.so`（3,770,144 B）
分析实体：`07_测试与工作区/work/device_orig_libcorenew.so`

---

## 一句话结论

**不需要逆向拼接算法。原版 `libcorenew.so` 可以直接被自制 app 加载复用**——它是白标构建、无 `JNI_OnLoad` 握手、无授权强制、无强制水印，且拼接主路径（`beginStitching` / `finishStitching` / `genEqui`）里没有任何 license 门控。

---

## 一、可以直接复用的证据

| 检查项 | 结果 | 依据 |
|---|---|---|
| 符号表 | **未剥离**，`.dynsym` 5429 个符号 | `STT_FUNC` 带真实 `st_size`，可反汇编 |
| JNI 注册方式 | **静态注册**（无 `JNI_OnLoad`） | 靠 `Java_<包>_<类>_<方法>` 函数名匹配，加载即生效 |
| 导出 JNI 函数 | **93 个**（`Java_com_nativesystem_Core_*`） | 全部有真实函数体，非桩函数 |
| 反调试 | **无** | 全库搜 `frida`/`xposed` 仅命中 `Friday`、`wellExposedness` |
| 强制水印 | **无** | `isWhiteLabeled()` = `mov w0,#1; ret`（恒 true） |
| `DT_NEEDED` | 仅 8 个系统库 | `liblog, libGLESv3, libEGL, libz, libc, libm, libstdc++, libdl` |
| 外部资产依赖 | **无** | APK 内无 `.mak` 校准文件；shader 已内嵌（`gl_FragColor`×57、`uniform sampler2D`×59） |

## 二、授权校验的真实范围（关键）

`.so` 内部**确实有** license 模块，但门控范围极窄：

- 字符串：`https://www.dermandar.com/php/license.php?bid=%s`、`License mode: enabled`、`RSA 公钥`、`config.bin`、`Core2X`
- **`license.php` 在所有代码里零引用**——只有字符串存在，没有发起请求的指令
- `getBundleID` / `validate` / `getWatermark` / `getParts` / `getPart1..7` / `init` 这 **12 个导出在 Java 侧完全没被声明**
- 唯一带授权门控的函数是 `genEquiRect` 和 `genEquiRectNonHDR`：

```
Java_com_nativesystem_Core_genEquiRect:
  mov  w0, #6
  bl   log(...)          ; "Unauthorized access to extension: EquiRect"
  mov  w0, wzr           ; 返回 void，什么都不做
  ret
```

**纯粹是打日志后直接返回**——无条件拒绝，连检查都没有。而这两个函数**在 Java 业务层零调用**（`Core.java` 未声明 → 编译期就不可能调用）。

**主路径全部无门控**（逐函数反汇编核实，license 关键词命中数均为 0）：

| 函数 | 指令数 | license 命中 |
|---|---|---|
| `Core_genEqui` | 353+ | 0 |
| `Core_beginStitching` | 9 | 0 |
| `Core_finishStitching` | 25 | 0 |
| `Core_init2` | 353 | 0（无任何授权分支/失败返回） |

## 三、Java 侧接口口径

| 项 | 数量 | 说明 |
|---|---|---|
| `.so` 导出 `Java_com_nativesystem_Core_*` | 93 | — |
| `Core.java` 声明的 native 方法 | 82 | — |
| 两边都能对应的 | **81** | 可直接调用 |
| 仅 SO 有（Java 未声明） | 12 | `init`、`validate`、`getBundleID`、`getWatermark`、`getParts`、`getPart1..7` |
| 仅 Java 有 | 1 | **`findCircle`** — 空声明，调用会抛 `UnsatisfiedLinkError` |

## 四、复用时必须满足的 3 个硬条件

1. **包名 + 类名必须一致**：`com.nativesystem.Core`（静态注册靠函数名匹配，改名就找不到）
2. **必须补齐同行类**：`com.dermandar.dmd_lib.VRkitRotatorManager`（`.so` 通过 `GetStaticObjectField` + `CallMethod` 反向回调它，用于蓝牙转台）
   - 反向回调字段：`rotatorCommander`（`Landroid/bluetooth/BluetoothGatt;`）、`rotator`（`Landroid/bluetooth/BluetoothGattCharacteristic;`）
   - 只做手机拍摄可给空实现（字段置 null，`.so` 内已有 `cbz` 空判）
3. **`Core.mContext` 必须赋值**（`.so` 会读这个静态字段）

## 五、加载清单（arm64-v8a）

只拷这 1 个就够拍+拼接：

```
lib/arm64-v8a/libcorenew.so     3,770,144 B
```

`libdmdviewer` / `libequiviewer` / `libDMD_XMP` **在 APK 里根本不存在**——`ViewerJNI`、`EquiViewerLib`、`DMDXMP` 三个类是死代码，不要抄。

若要 HDR 和全景浏览，另需（可选）：
```
lib/arm64-v8a/libpanorenderer.so   3,291,136 B
lib/arm64-v8a/libviewer.so           354,192 B
```

## 六、待真机验证项

| 项 | 状态 |
|---|---|
| 加载 `libcorenew.so` 不崩 | 待验证 |
| `Core.init2()` 传合理参数能初始化 | 待验证 |
| `genEqui` 能出等距柱状图 | 待验证 |
| 无 adb 设备连接 | **当前阻塞** |

---

*所有涉及 RSA 公钥、base64 授权数据的值均按敏感信息处理，不记录具体内容。*