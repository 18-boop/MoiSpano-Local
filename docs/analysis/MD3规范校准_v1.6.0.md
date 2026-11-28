# v1.6.0 — 用 Android-MD3-Knowledge 标尺逐条校准

**构建**：`BUILD SUCCESSFUL`，`02_安装包/MoiSpano-v1.6.0-md3spec.apk`（39,132,871 字节）
**SHA-256**：`580765710a6652a430c9b56547cc4cc0d5e597d2f663999de5a674747862b079`
**真机**：未安装（USB 与无线 `局域网 adb` 两次均不可达，`adb devices` 空）

标尺来源：`04_逆向资料/Android-MD3-Knowledge`（lwhhz，2026-11-14 建库，所有数值标注核验日期与官方出处）。

---

## 改了什么

### 形状（`01-Foundations/shape-system.md`：十档 4/8/12/16/20/28/32/48 + Full）

| 对象 | 改前 | 改后 | 依据 |
|---|---|---|---|
| 卡片圆角 | 22dp | **12dp**（medium） | `02-Components/cards.md` 规格表：圆角 12dp |
| 芯片圆角 | 胶囊（999f） | **8dp**（small） | `02-Components/chips.md`：容器形状 8dp 圆角 |
| 观看页底栏 | 26dp | **28dp**（extra large） | 归到十档，不再用 26 这个档外值 |

新增 `T.R_XS / R_SM`，把 22 这个「哪一档都不是」的值从令牌层删掉。

### 字体（`01-Foundations/typography.md`：15 档）

| 对象 | 改前 | 改后 | 档位 |
|---|---|---|---|
| 首页大标题 | 30sp / bold | **28sp / 400** | Headline Medium |
| 分节标题 | 15sp | **16sp / 500** | Title Medium |
| 导航标签 | 11sp | **12sp** | Label Medium |
| 按钮文字 | 15sp | **14sp** | Label Large |
| 行高 | 1.18（全局） | **1.27 标题 / 1.43 正文** | 官方行高比例 |
| 散落裸字号 | 13 / 12.5 / 10 / 9.5 | 收敛到 14 / 12 / 11 / 11 | 只留 11/12/14/16/22/28 |

正文行高那条不是审美选择：官网明确中文属「medium language height」，比拉丁基准要多约 7%，1.18 的多行段落一直是挤的。

### 层级（`01-Foundations/elevation.md`：六级 0/1/3/6/8/12）

| 对象 | 改前 | 改后 | 官方分级 |
|---|---|---|---|
| 首页 hero 卡 | 14dp | **0** | filled card = Level 0 |
| 图标按钮 | 6dp | **0** | icon button = Level 0 |
| 模态半屏 | 24dp | **1dp** | bottom sheet（模态）= Level 1 |
| 观看页底栏 | 16dp | **3dp** | 浮在内容上的 chrome = Level 2 |
| 导航栏 | 0 | **3dp** | navigation bar = Level 2 |
| 快门 | 16dp | **6dp** | FAB = Level 3 |

原来那批 14/16/24dp 是 M2 的「越重要越浮起来」思路。M3 的层级只表示 z 轴堆叠关系，视觉分离靠 surface container 色阶。

### 导航栏（`02-Components/navigation-bar.md`）

| 项 | 改前 | 改后 | 依据 |
|---|---|---|---|
| 选中指示器 | 56×30dp | **64×32dp** | 官方测量图明示值 |
| 栏内边距 | 上下各 8dp | **上 12 / 下 16** | 80 = 12+32+4+标签+16 |
| 选中图标色 | ACCENT | **onSecondaryContainer** | 官方颜色角色表 |
| 选中标签色 | ACCENT | **secondary**（比图标低一档） | 同上 |
| 标签字号 | 11sp | **12sp Label Medium** | 同上 |

官方把「选中图标」和「选中标签」分成两个角色，之前一个 `ACCENT` 两处共用，选中态是同一色叠同一色。

### 按钮与芯片（`02-Components/buttons.md`、`chips.md`）

| 项 | 改前 | 改后 | 依据 |
|---|---|---|---|
| 按钮水平内边距 | 22dp | **24dp** | 按钮 Small 档明示值 |
| 按钮最小高度 | 无 | **40dp** | 同上 |
| 芯片容器高 | 40dp | **32dp** | chips 测量表 |
| 芯片图标 | — | **18dp**（非 24dp） | chips 测量表 |
| 未选中芯片 | 完全透明、无边界 | **1dp outlineVariant 描边** | chips 颜色角色 |
| 选中芯片 | 只换填充 | **填充 + 前置对勾** | chips 无障碍：颜色不能是唯一信号 |
| 芯片触控目标 | 40dp | **48dp** 外包 | chips：最小 48dp，与 32dp 容器解耦 |

### 分段按钮（`02-Components/segmented-button.md`）

| 项 | 改前 | 改后 | 依据 |
|---|---|---|---|
| 段高 | 38dp | **40dp** | 官方测量表 |
| 描边 | 填充轨道 | **1dp outline 描边全圆角轨道** | 官方默认形态是 outlined |
| 段内边距 | 6dp | **12dp** | 官方「左右内边距最小 12dp」 |
| 段高内部 | 38 | **32**（40 减去 4+4 轨道内边距） | — |

### 状态层（`01-Foundations/interaction-states.md`）

- 按下态从 `0x33`（20%）改 **10%**，并按明暗极化（深色白 / 浅色黑）。原来是硬编码白色，浅色主题下按下几乎看不见。
- **删掉 `W.press()` 的缩放回弹**（0.955 → 1.0 + `OvershootInterpolator`）。chips 规格明确要求按下态用 ripple，不要用高度/尺寸变化；这是 iOS 惯用法，且与每处已有的 ripple 打架。方法保留为空壳，十几处调用点不用改。

### 顺带修掉的一处半径泄漏

`Glass.ripple()` 原来给 `GradientDrawable` 的 mask 直接 `setCornerRadius(999dp)`，和 `RoundedRect` / `Outline` 是同一个越界问题（八边形）。现在复用 `RoundedRect`，掩码跟着真实边界钳制。

---

## 没做的事（明确记录）

1. **胶囊按钮没改成 8dp** —— 按钮规格确实写着圆形按钮（round）是 Full，这个保持胶囊是对的，`ActionButton` 没动形状。
2. **芯片对勾只在选中时出现** —— 官方要求选中态双通道，已实现；但「Filter chip 多选集合统一」这条没改，因为 `AlbumPage` 的筛选是真单选、`DevicePage` 的步进也是单选，语义本来就一致。
3. **`W.Style.GLASS` 枚举名没改** —— 玻璃主题已删，但这个名字是 10+ 处调用的公共 API，重命名属纯噪音改动，留待下次重构。
4. **大屏/横屏适配、200% 字体缩放、TalkBack 遍历** —— 属于 `07/ui-review-checklist.md` 的阻断项，本轮没有真机，无法验证。

---

## 待验证（需真机）

设备恢复后按这个顺序看：

1. 首页：hero 卡不再有阴影，圆角 12dp；「新建全景」是 28sp 常规字重不是粗体；正文行距松开
2. 底栏：指示器变宽到 64dp；选中图标与标签**不是同一个色**
3. 作品页：筛选芯片变矮（32dp）、8dp 方角、未选中项有细描边、选中项前面出现对勾
4. 云台页：步进芯片同作品页；选中对勾在 `°` 数字前面
5. 设置页：分段按钮有 1dp 描边轨道、40dp 高
6. 浅色 + 深色各走一遍，重点看浅色下按下是否有反馈
7. 拍摄页底部控制台（`CaptureActivity`）的折叠参数条：芯片变矮后一行能不能放下

---

## 备份

改动前整份源码：`03_源码工程/MoiSpanoLite/_bak/java_v150`
回退：`rm -rf app/src/main/java && mv _bak/java_v150 app/src/main/java`
