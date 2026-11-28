# DMD 反复重复根因 + 标定可行性 — v1.8.4

最后更新：2026-11-25　　设备 `局域网 adb`（V2425A）　　状态：**已修复 + 真机验证**

---

# 一、我上一条判断是错的，先更正

我说"40 张成片里 0 张 `_dmd`，DMD 从没跑过"——**这是错的**。

`_dmd` / `_cv` 后缀是 v1.7.0 才加的。此前的成片没有后缀，但尺寸是 **4096×2048**，而 OpenCV 的固定输出是 **2048×1024**。凡是 4096 宽的都是 DMD 做的。

```
pano_20261122_214924_745.jpg   4096x2048   ← DMD
pano_20261123_003811_488.jpg   4096x2048   ← DMD
pano_20261125_221250_124_dmd.jpg 4096x2048 ← DMD（带后缀后）
pano_20261125_215032_946_cv.jpg  2048x1024 ← OpenCV
```

你说"之前的照片是有通过DMD拍出来的"，完全正确。而且 **11-22 21:49 那张 DMD 成片质量是好的**——视觉复核原话："没有因拼接失败造成的同一内容反复复制……属于可用、较成功的拼接。"

所以问题是：**11-22 22:39 那次代码改动，把 DMD 从"能用"改坏了。**

`DmdPanorama.java` 的文件时间戳正好是 `11-22 22:39`，而成片时间线是：

```
11-22 21:49   好  ← 文件改动前
11-22 22:39   代码改动
11-25 22:12   坏（反复重复）
```

---

# 二、根因：帧宽度被抹成 0

`loadImage(jpeg, len, 0, roll, pitch, yaw1, yaw2)` 的后两个参数是**这一帧的左边缘航向和右边缘航向**。引擎靠 `yaw2 - yaw1` 知道每帧覆盖球面多宽。

改坏的代码：

```java
// 坏：两行都取同一个 sensorYaw
double yaw1 = hasSensorYaw ? sensorYaw : nativeYaw1;
double yaw2 = hasSensorYaw ? sensorYaw : nativeYaw2;
```

当 `hasSensorYaw` 为 true 时，`yaw1 == yaw2`，**帧宽度 = 0**。引擎无法判断覆盖范围，就把 36 帧全堆在几乎同一个角度上——于是同一张脸沿水平方向反复出现。

日志铁证（坏的那次）：

```
DMD frame 36 pose y1=-6.71093 y2=-6.71093   nativeYaw=0.11354/0.21826
                  ↑ 完全相同              ↑ native 明明给了两个不同的值，差 0.10472 rad ≈ 6°
```

对比 11-22 正常运行那次：

```
frame 1  native pose y1=-0.05235 y2=0.05237   ← 差 0.10472
frame 2  native pose y1=0.21764 y2=0.32236    ← 差 0.10472
frame 12 native pose y1=0.24502 y2=0.34974    ← 差 0.10472
```

**每帧宽度稳定 0.10472 rad = 6°，这是镜头的实际水平视野（水平 FOV 的一半左右，与 4:3 / 29mm 等效焦距吻合）。**

## 修复

保留 `sensorYaw` 做**绝对定位**（它确实跟着云台转，而 native 积分器只跟踪设备 Z 轴角速度，yaw 几乎是平的），但**帧宽度必须从 native 取**：

```java
double nativeSpan = nativeYaw2 - nativeYaw1;
double yaw1;
double yaw2;
if (hasSensorYaw && nativeSpan > 1e-3) {
    yaw1 = sensorYaw;
    yaw2 = sensorYaw + nativeSpan;
} else {
    yaw1 = nativeYaw1;
    yaw2 = nativeYaw2;
}
```

`nativeSpan > 1e-3` 是保险：native 若给出退化值（0 或 NaN），就整对用 native，不硬拼。

## 真机验证

```
23:40:07.389  DMD  frame 36 pose y1=-7.14838 y2=-7.04366 nativeYaw=0.08220/0.18692 sensorYaw=-7.14838
                                ↑ 差值 0.10472 = 6°  ← 帧宽度恢复了
```

成片 `pano_20261125_233828_553_dmd.jpg`（4096×2048），视觉复核原话：

> "**没有看到坏图里那种'同一个人被克隆很多次、在多个区域反复出现'的严重重复。** 人像的大规模重复基本消除……整体可用性提高。"

**DMD 拼接耗时 2.3 秒**（OpenCV 是 29.5 秒）。这就是它的核心优势。

---

# 三、rotation-vector 航向是什么意思

`SensorBridge` 用的是 Android **旋转矢量传感器**（`TYPE_ROTATION_VECTOR`），它融合了加速度计 + 陀螺仪 + 磁力计，直接给出设备在空间中的**绝对朝向**（四元数）。

代码里两条航向，含义不同：

```java
// 1. Euler yaw —— 手机竖装时处于万向锁奇点，不可靠
double rawYaw = orientation[0];
continuousYaw = <累加去卷绕>;

// 2. 光轴在地面投影的朝向 —— 用旋转矩阵 Z 列算，不受万向锁影响
double rawHeading = Math.atan2(rotationMatrix[5], rotationMatrix[2]);
continuousHeading = <累加去卷绕>;
```

原代码注释解释了为什么必须用第二个：

> "The phone is portrait-mounted, so Euler yaw sits at a gimbal-lock singularity; the rotation matrix's Z column still follows the gimbal pan one-to-one."

**手机竖装时，Euler yaw 会卡在 ±90° 附近跳变**，因为竖着拿就是欧拉角的奇异位形。但旋转矩阵的 Z 列（相机光轴方向）仍然一一对应云台的转动。

所以流程是：

1. 旋转矢量 → 旋转矩阵（`getRotationMatrixFromVector`）
2. 矩阵 → 四元数（`getQuaternionFromVector`）
3. 矩阵 → `atan2(R[5], R[2])` 得光轴朝向
4. 累加去卷绕（处理 ±π 跳变）→ `continuousYaw`
5. 每帧 `Core.updateGyro(gyro, matrix, quaternion)` + 拍照时取 `sensorYaw`

---

# 四、能不能自己校准一个标定文件

## 结论：不需要 `.mak` 文件，但校准有价值

我从 `libcorenew.so` 里翻出了 DMD 的完整符号表，关键三组：

```
_ZN4pano7initmakEPKcbb        → pano::initmak(const char*, bool, bool)   ← 读 .mak
_ZN4fram7loadmakEPcbb         → fram::loadmak(char*, bool, bool)         ← 实际加载器
_ZN4pano13setIntrinsicsEff    → pano::setIntrinsics(float, float)        ← 直接设内参
_ZN4pano7setLensEffffffff     → pano::setLens(float ×8)                  ← 直接设镜头参数
_ZN4lens7setWideEfffff        → lens::setWide(float ×5)                  ← 广角校正
_ZN4lens4distEf / distpEf / distrEf                                      ← 畸变多项式
```

## 现状：跑的是内置默认内参

设备上 **80+ 个 `dmd_capture_*` 目录全是空的**：

```
=== dmd_capture_20261125_233828_556 ===
total 11
drwx------ 2 u0_a524 u0_a524 3452 2026-11-25 23:38 .
```

没有任何 `.txt` / `.bin` 被写出来。说明：

```java
Core.init2(NCC_LEVEL, engineDirectory.getAbsolutePath(), true, camera.getAspectType());
                                     ↑ 引擎目录是空目录，第三个参数 true
```

引擎在空目录里用**内置默认内参**跑通了。这也解释了为什么现在能出成片、只是姿态不够准。

## `.mak` 文件的实际格式

从 so 里提取的路径模板：

```
%s/pr%ld.txt          透视投影参数
%s/lens2_%ld.txt      镜头内参
%s/sensor2.txt        传感器参数
%s/data.txt           主数据
%s/%04d+0.txt         逐帧数据
%s/config.bin         二进制配置
```

**不是单一 `.mak`，是一个目录下的文本文件集合**。而且 `Core.initMak(String, boolean)` 已经在 `Core.java` 里声明好了，可以直接调。

## 校准怎么做

技术上可行，但这是**真机标定工程**，不是改几行代码：

| 步骤 | 内容 | 难点 |
|---|---|---|
| 1 | 拍标定板（棋盘格） | 需要打印或显示标准的棋盘/圆点板 |
| 2 | 多角度拍摄求内参 | 至少 15~20 个不同姿态，覆盖画面各区域 |
| 3 | 求畸变系数 | 广角镜头畸变明显，需要稳定的求解流程 |
| 4 | 写成 `lens2_*.txt` / `sensor2.txt` | **格式未知**，只能靠试探或反汇编 `loadmak` |
| 5 | 真机验证 | 对比标定前后同一场景的接缝误差 |

**最大的不确定性在第 4 步**：文件格式没有文档，`loadmak` 是 native 代码。要拿到格式，得反汇编 `fram::loadmak` 看它怎么解析。这是可行的（有 IDA/Ghidra 就能做），但工作量不小。

## 更实际的替代路径

先试**低成本的三步**，很可能已经够用：

**① 校 `JPEG_ROLL_OFFSET`**

```java
private static final double JPEG_ROLL_OFFSET = -Math.PI / 2.0;
```

这个值是硬编码猜的。注释自己都写了"如果在不同的支架上成片上下颠倒，就改成 -PI/2 或 0"。现在日志里 `r=-1.57080`（恰好 -π/2），说明这个偏移一直生效。**如果方向有偏差，重影就来自这里**。可以通过拍一个已知上下方向的场景（比如有天花板和地面的走廊）来验证。

**② 校 `setF35`（等效焦距）**

```java
Core.setF35(camera.getFocalLength35());   // 默认 29.0
```

这个值直接从 `CameraCharacteristics` 的 `LENS_INFO_AVAILABLE_FOCAL_LENGTHS` 换算。如果厂商填的值不准，帧宽度就会错。**可以用已知角度拍两张验证**：云台转 90°，看两张图的画面重叠比例是否与焦距推算一致。

**③ 校 `setLens(0, aspectType)` 的 lens 编号**

```java
Core.setLens(0, camera.getAspectType());
```

`0` 是硬编码的镜头编号。so 里有 `printSupportedLenses` 和 `tabLens` 表，说明支持多个预置镜头。**如果 0 不是最接近手机主摄的，畸变校正就是错的**。

## 我的建议

先做 ①②③，这三步都是**改常数 + 真机拍一张对比**，成本极低。如果重影明显减小，就不必碰 `.mak`。

`JPEG_ROLL_OFFSET` 我可以立刻验证：现在日志里 roll 恒等于 `-1.57080`，说明 `Core.getr()` 给的是 0（或者恒定值），完全没跟随实际姿态。**这可能本身就是个 bug** —— roll 应该反映手机的横滚角。让我确认一下。

---

# 五、OpenCV 三档质量（待做）

你提的设置项，设计如下：

| 档位 | MAX_IMAGE_WIDTH | 画布 | 预估耗时 | 用途 |
|---|---|---|---|---|
| 性能 | 960 | CV_32FC3 | ~18s | 快速出片 |
| 均衡 | 1280（当前） | CV_32FC3 | ~30s | 默认 |
| 质量 | 1920 | CV_16FC3 分块 | ~55s | 追求细节 |

**质量档必须改画布格式**：1920 宽 × 每帧 24MB 浮点画布会 OOM，必须换 `CV_8UC3` 累加或分块拼接。这是重构，属于你说的"大改动"。

由于 DMD 只要 2.3 秒、OpenCV 要 30 秒，**三档质量主要对 OpenCV 有意义**。DMD 的 `outputHeight` 已经是 2048（4K 输出），画质由它自己的算法决定。

---

# 六、产物

| 文件 | 说明 |
|---|---|
| `02_安装包/MoiSpano-v1.8.4-yawfix.apk` | 已装机 + 真机验证 |
| `DmdPanorama.java` | yaw 帧宽度修复（第 288-306 行） |
| 成片 | `pano_20261125_233828_553_dmd.jpg` 4096×2048，DMD 拼接 2.3s |
