# EasyTap · AI 开发规格（入口）

> 本文件是 ai-spec 的唯一入口，依次包含：项目简介与文档导航、项目总览与硬约束、AI 执行指令、术语表、废弃条款登记表。

---

## 项目简介与文档导航

本目录是**给 AI 消费的项目规格**，不是给人看的 README。
AI 读取后应能在不反复追问的前提下，按批次产出可运行代码。

### 使用方式

在 Android 项目根目录下放置本 `ai-spec/` 文件夹，然后对 AI 说：

```
请读取 ai-spec/README.md（含 AI 执行指令），
按 B0 批次（05-modules.md 的 M06 章节）开始实现，完成后输出自检清单。
```

### 文档地图

```
ai-spec/
├── README.md             入口：简介 + 总览 + 硬约束 + AI 执行指令 + 术语表 + 废弃登记
├── 01-foundation.md      工程基础：技术栈（A）+ 权限（B）+ 编码规范（C）
├── 02-data-model.md      数据模型（Entity + Model）
├── 03-domain-rules.md    业务规则 R1–R14（行为唯一定义）
├── 04-api-contracts.md   模块间接口契约（签名不得擅改）
├── 05-modules.md         模块实现规格：索引 + M01~M08（按批次加载）
├── 06-ui-testing.md      UI 规格（A）+ 测试要求（B）
├── 图1.jpg / 图2.jpg     UI 参考图
└── README.md             本文件
```

### 三条铁律

1. **纯 Java**：无 Kotlin、无 `build.gradle.kts`。
2. **手势只走 `dispatchGesture`**：不 Root、不用隐藏 API。
3. **延迟单位一律「秒」**：UI / DB 存秒，仅派发时转毫秒。

### 当前状态

- ✅ 规格文档已按文字需求完整生成
- ✅ `06-ui-testing.md` 已对齐用户提供的 2 张参考图（v2）
- ✅ 参考图新增能力已落地：`M08` 全屏取点、`TaskCenter` 当前任务、悬浮窗深色信息面板

### v2 变更摘要（对齐参考图）

| 新增/变更 | 说明 |
|---|---|
| `05-modules.md` | 「全屏添加/编辑点击点」——对照目标界面直接取点 |
| `TaskCenter`（`04-api-contracts.md` §11） | 「载入」= 设为当前任务，悬浮窗与主界面的操作目标 |
| `PointPicker`（`04-api-contracts.md` §12） | 取点层契约 |
| `03-domain-rules.md` R12/R13/R14 | 当前任务、全屏取点、悬浮窗形态与开关规则 |
| `M07` 重写 | 悬浮窗改为深色信息面板（当前任务/循环次数/状态） |
| `M04` 重写 | 主界面改为单页形态，新增载入、循环次数、悬浮球开关 |
| `06-ui-testing.md` 重写 | 按参考图重排，含「未采纳元素」说明 |

---

## 项目总览与硬约束

> 本文件是整个 `ai-spec/` 的**唯一入口**。AI 在任何开发动作开始前必须先完整读取本文件，再按 `README.md` 的顺序加载其余文档。

### 1. 项目一句话定义

一个基于 **Android 无障碍服务（AccessibilityService）** 的本地自动化点击工具 App（**项目名 EasyTap**，Java 实现），允许用户在**不 Root、不接入电脑**的前提下，录制 / 编排手势序列（点击、长按、滑动等），并以**可配置次数与延迟**自动重复播放，用于替代"反复点同一个按钮""反复上滑同一个页面"等机械操作。

### 2. 目标用户与典型场景

| 场景 | 用户动作 | App 行为 |
|---|---|---|
| 抢购 / 抢票 | 对某按钮连点 | 单坐标 CLICK，重复 N 次，间隔 X 秒 |
| 刷短视频 / 信息流 | 页面上滑 | SWIPE（下→上），无限循环，间隔 X 秒 |
| 游戏日常 / 签到 | 多步固定流程 | 方案内含多个事件，按顺序循环 |
| 表单重复提交 | 点击 + 延迟 + 再点击 | 事件间配置延迟（秒） |

### 3. 核心能力清单（Scope）

- **C1 权限中心**：检测并引导授予「无障碍服务」「悬浮窗」权限，主界面可视化展示授予状态，未授予可一键跳转系统设置页。
- **C2 方案（Scheme）管理**：支持新建、重命名、删除、列表展示方案；一个方案 = 一个或多个有序手势事件。
- **C3 手势事件编排**：事件类型支持 点击 / 长按 / 滑动；每个事件可配置 **触发次数（repeatCount）** 与 **延迟触发时间（delaySeconds，单位：秒）**。
- **C4 手势录制**：点击"录制"后，用户在屏幕上的真实触摸被捕获，自动转换为无障碍手势事件序列并回填到当前方案。
- **C5 播放 / 停止**：按方案执行手势序列，支持多次或无限循环，可随时停止。
- **C6 悬浮窗**：退出 App 后仍显示悬浮窗；展开态为**深色信息面板**（当前任务 / 循环次数 / 状态 + 开始·停止·编辑点·录制），可收起为圆球、可拖动。受主界面「悬浮球」开关控制。
- **C7 全屏取点**（对齐参考图）：进入全屏半透明取点层，对照目标应用界面**点哪里录哪里**，支持点击 / 长按 / 滑动三种类型，标记可拖动微调与删除。
- **C8 当前任务**：方案列表提供「载入」，把方案设为当前任务；悬浮窗与主界面编辑区均以此为操作目标。

### 4. 明确不做（Out of Scope）

> AI 严禁自行实现以下能力，除非本目录文档另有显式要求。

- ❌ 不实现 Root / `InputManager.injectInputEvent` / `sendevent` 等需要系统签名或 shell 权限的方案。
- ❌ 不实现图像识别、OCR、找色、找图（本项目为**纯坐标**驱动）。
- ❌ 不实现 Lua / JS 脚本引擎。
- ❌ 不实现网络同步、云方案、账号体系、埋点上报。
- ❌ 不编写任何 Kotlin 源码、不开启 Kotlin Gradle 插件；Kotlin 库仅在「不可替代且 Java 可调用」时例外引入（见 `01-foundation.md §3.2`）。
- ❌ 不支持折叠屏（Foldable）的多屏连续/分屏迁移；仅支持手机 + 平板（sw ≥ 600dp 平板可自由旋转，见 `01-foundation.md §2.1 T3`）。
- ❌ 不做应用内付费、广告 SDK。

### 5. 硬性约束（Hard Constraints）

| 编号 | 约束 |
|---|---|
| H1 | **源码语言 100% Java**：禁止 `.kt` 文件、禁止**直接声明** `kotlin-stdlib`、禁止 `org.jetbrains.kotlin` 插件；Kotlin 库仅按 `01-foundation.md §3.2` 例外引入并用 Java 调用。 |
| H2 | 手势注入**只能通过 `AccessibilityService#dispatchGesture()`**（API 24+）。 |
| H3 | 手势录制**只能通过「透明全屏触摸捕获层」**实现，禁止依赖无障碍服务的手势监听（不可靠且不回传坐标）。 |
| H4 | 所有用户可见文案使用 **简体中文**；代码标识符、日志 tag 使用英文。 |
| H5 | 所有时间/延迟在**数据模型与 UI 输入中以「秒」为单位**（可含 1 位小数）；仅在调用 `dispatchGesture`（毫秒）时做一次转换。 |
| H6 | 不申请与功能无关的权限；不收集、不上传任何用户数据。 |
| H7 | 目标用户设备 Android 7.0（API 24）及以上，**minSdk = 24**。 |

### 6. 术语速查

完整术语见 `README.md`。此处仅列最高频 5 个：

- **方案（Scheme）**：一组有序手势事件的容器，是播放的最小单元。
- **手势事件（GestureEvent）**：一次原子操作（点击/长按/滑动）+ 重复次数 + 延迟。
- **无障碍服务（AutoClickAccessibilityService）**：真正执行 `dispatchGesture` 的系统绑定服务。
- **捕获层（CaptureOverlay）**：录制时铺满屏幕的透明窗口，用于接收 `MotionEvent`。
- **取点层（PointPickerOverlay）**：全屏半透明遮罩，用于对照目标界面摆放点击坐标。
- **当前任务（Current Task）**：被「载入」的方案，是悬浮窗与主界面编辑区的操作目标。
- **悬浮窗（FloatPanelView / CollapsedBallView）**：退出 App 后的常驻控制入口，展开态为深色信息面板。

### 7. 文档加载顺序（AI 必读）

```
README.md               ← 你在这里（含 AI 执行指令）
01-foundation.md        ← 技术栈 / 权限 / 编码规范
02-data-model.md        ← 数据模型
04-api-contracts.md     ← 模块契约
03-domain-rules.md      ← 业务规则
05-modules.md           ← 模块实现（按批次加载对应章节 M01~M08）
06-ui-testing.md        ← UI 规格（最终依据）+ 测试要求
```

---

## AI 执行指令

> 本文件定义 AI 在本仓库中**如何加载文档、如何分批次产出代码、遇到歧义如何处理**。
> 任何与本文件冲突的指令，以本文件为准。

### 1. 启动流程（每次会话都必须执行）

1. 读取 `ai-spec/README.md`，建立项目上下文与执行规则。
2. 读取 `ai-spec/01-foundation.md`，锁定技术选型、权限与编码规范。
3. 读取 `ai-spec/02-data-model.md` 与 `04-api-contracts.md`，锁定数据结构与模块契约。
4. **按开发批次**加载 `05-modules.md` 对应章节（M01~M08），再动手写代码。
5. 若任务涉及 UI，额外加载 `06-ui-testing.md`。

### 2. 开发批次（严格遵守顺序，禁止跳批）

| 批次 | 产出内容 | 依赖文档 |
|---|---|---|
| **B0 工程骨架** | Gradle 配置（Java、无 Kotlin）、包结构、Application、Manifest 骨架 | 01-foundation（技术栈/编码规范）、05-modules M06 |
| **B1 数据层** | Room Entity / DAO / Repository / 类型转换 | 02-data-model |
| **B2 权限中心** | 无障碍 & 悬浮窗权限检测、状态模型、跳转设置页 | 01-foundation（权限）、05-modules M05 |
| **B3 无障碍服务** | `AutoClickAccessibilityService` + XML 配置 + `dispatchGesture` 封装 | 05-modules M01 |
| **B4 手势引擎** | `GestureEngine`（单事件执行）、`SchemeExecutor`（序列 / 循环 / 停止） | 05-modules M02 |
| **B5 录制** | `CaptureOverlay` 触摸捕获 + 轨迹采样 + 事件识别算法 | 05-modules M03 |
| **B6 方案管理 UI** | 主界面（单页）：权限提示条、方案设置区、我的方案列表、载入/删除 | 05-modules M04/M06、06-ui-testing |
| **B6b 全屏取点** | `PointPickerOverlay`、取点手势识别、标记拖动/删除 | 05-modules M08、06-ui-testing |
| **B7 悬浮窗** | `FloatWindowService`、深色信息面板、收起圆球 / 拖动 / 快捷操作 | 05-modules M07、06-ui-testing |
| **B8 打磨** | 空态、权限引导、动画、深色模式、边界兜底 | 06-ui-testing |

> 同一批次内可以并行产出多个文件；**未进入的批次严禁提前实现**。

### 3. 代码实现铁律

1. **只用 Java**：新增代码文件后缀必须是 `.java`；Gradle 脚本中不得出现 `kotlin`、`kapt`。
2. **不引入未声明依赖**：`01-foundation.md` 之外的任何第三方库，必须先提问获得确认，禁止默认引入。
3. **契约先行**：`04-api-contracts.md` 中的接口签名不得擅自改名、改参数、改返回值；如确需变更，先更新该文档再改代码。
4. **不猜测业务规则**：`03-domain-rules.md` 未覆盖的情况一律视为"未定义"，必须先提问，禁止自行脑补默认值。
5. **单文件单一职责**：单文件超过 300 行或单方法超过 60 行时，必须拆分。
6. **注释语言**：类/公共方法用中文 Javadoc（`/** 中文说明 */`），行内注释中文。
7. **禁止 `System.out.println` / `printStackTrace`**：统一使用 `LogX`（见 07）。
8. **线程约定**：所有 `dispatchGesture` 必须在无障碍服务所在线程（主线程）调用；所有耗时循环/延迟不得阻塞主线程（使用 `Handler` / `ScheduledExecutorService`）。
9. **资源命名**：布局 `activity_xxx.xml` / `item_xxx.xml` / `view_xxx.xml`；字符串全部写入 `strings.xml`，**禁止硬编码中文**于 Java 代码。

### 4. 歧义处理规则

当出现以下任一情况时，**AI 必须停止写代码并向用户提问**，不得猜测：

- 需求文档未定义的行为（如"录制时是否允许录制多指手势"）。
- 需要新增 `01-foundation.md` 之外的依赖。
- 需要放宽 `README.md` 中的 Hard Constraints（H1–H7）。
- 同一需求存在两种以上合理实现且影响后续批次（如循环停止的判定时机）。

提问格式要求：
```
【阻塞点】涉及文件：<文件名>
【现状】文档中的描述是：……
【歧义】存在 A / B 两种理解
【影响】会导致 <模块> 的实现方式不同
【建议】倾向 A，因为……
```

### 5. 交付格式

- 每次输出代码前，先输出一段 **不超过 5 行的变更摘要**（改了哪些文件、为什么）。
- 文件路径使用仓库相对路径，并标注是「新增」还是「修改」。
- 一次回复中若代码超过 200 行，需按文件分段并说明每段职责。
- 每个批次完成后，输出**自检清单**（对照该模块文档末尾的 `Definition of Done`）。

### 6. 绝对禁止

- ❌ 生成 Kotlin / `build.gradle.kts` 相关代码。
- ❌ 生成需要 Root、系统签名、隐藏 API（`@hide`）、反射调用 `IWindowManager` 的代码。
- ❌ 生成"占位实现"（`// TODO: 实现`）后即宣称完成；未完成必须显式声明。
- ❌ 修改 `README.md` 的 Hard Constraints 而不经用户确认。

---

## 术语表

> 所有文档中的术语以本表为准，避免 AI 与用户理解偏差。

| 术语 | 英文 / 代码标识 | 定义 |
|---|---|---|
| 方案 | Scheme | 一组有序手势事件的容器，是播放与保存的最小单元。一个方案包含 1~n 个手势事件。 |
| 手势事件 | GestureEvent | 一次原子操作（点击/长按/滑动）+ 重复次数 + 延迟等参数的组合。 |
| 手势点 | GesturePoint | 手势轨迹中的一个坐标点（x, y, timeOffsetMs）。 |
| 点击 | CLICK | 按下后快速抬起，位移 < 24px、时长 ≤ 300ms 的手势。 |
| 长按 | LONG_PRESS | 在同一位置保持按压，位移 < 24px、时长 > 300ms。 |
| 滑动 | SWIPE | 有明显位移（≥ 24px）的按下→移动→抬起。 |
| 延迟触发时间 | delaySeconds | **某个事件执行前**等待的时间，单位秒，UI 与 DB 中均以秒存储。 |
| 事件内间隔 | intervalSeconds | 同一事件连续多次触发时，相邻两次之间的等待时间，单位秒。 |
| 轮间隔 | loopIntervalSeconds | 一个方案执行完一轮后，进入下一轮前的等待时间，单位秒。 |
| 重复次数 | repeatCount | 手势事件自身连续触发的次数（1~9999）。 |
| 循环模式 | RepeatMode | 方案级别的循环方式：ONCE（单次）/ COUNT（指定轮数）/ INFINITE（无限）。 |
| 无障碍服务 | AutoClickAccessibilityService | 继承 `AccessibilityService` 的系统绑定服务，是唯一能调用 `dispatchGesture` 的组件。 |
| 服务就绪 | serviceReady | 无障碍开关已开 **且** 服务实例已完成 `onServiceConnected`。只有此时才允许播放。 |
| 捕获层 | CaptureOverlay | 录制时铺满屏幕的透明窗口，用于接收用户真实触摸的 `MotionEvent`。 |
| 录制 | Recording | 通过捕获层采集用户触摸，并转换为 `GestureEvent` 序列的过程。 |
| 悬浮窗 | FloatPanelView / CollapsedBallView | 退出 App 后常驻屏幕的深色信息面板（展开）/ 圆球（收起）。旧名 FloatingBallView 已废弃（见 `README.md`） |
| 收起态 | Collapsed | 悬浮窗缩小为 44dp 圆点并吸附屏幕边缘的状态。 |
| 展开态 | Expanded | 悬浮窗展开为操作面板的状态。 |
| 前台服务 | RunnerForegroundService | 播放期间运行的前台服务，用于显示通知、降低被杀概率。 |
| 运行状态 | RunnerState | 进程内运行中的播放状态（是否运行、当前轮次、当前事件、提示文案）。 |
| 当前任务 | Current Task | 被「载入」的方案（`current_scheme_id`），是悬浮窗与主界面编辑区的操作目标。 |
| 载入 | Load | 把某个方案设为当前任务的操作，仅改指针，不改方案数据。 |
| 取点模式 | Point Picking | 全屏半透明遮罩下，对照目标应用界面点击/拖动以摆放坐标的模式。 |
| 取点层 | PointPickerOverlay | 取点模式的全屏遮罩，负责接收触摸并渲染已有点标记。 |
| 点标记 | PointMarkerView | 取点层中显示已添加坐标的序号圆点，可拖动微调、长按删除。 |
| 悬浮球开关 | FloatBall Switch | 主界面 Toolbar 右侧的悬浮窗总开关，默认关闭。 |
| 抽稀 | Decimation | 录制轨迹点过多时按最小间距/最大点数规则精简的过程。 |
| 派发 | dispatchGesture | 通过无障碍服务向系统注入手势的动作。 |

### 废弃近义词 / 类命名对照（v1 → v2）

以下词汇在 v1 中出现，v2 已废弃或重命名。**AI 读到旧词应停止并改用对应新词**（完整清单见 `README.md`）：

| 旧词（v1） | 新词 / 状态（v2） |
|---|---|
| `SchemeEditActivity` | 已内联进 `MainActivity`（单页形态） |
| `FloatingBallView` / `FloatBall` | `FloatPanelView`（展开面板）/ `CollapsedBallView`（收起圆球） |
| `onPlay` / `onOpenMain`（悬浮窗） | 已废弃；`onRecord` 在 v3 恢复（决策 1），其余用 `onStart` / `onStop` / `onEditPoints` / `onCollapse` / `onClose` |
| `lastUsedScheme()`（录制目标） | `TaskCenter.currentId()`（当前任务） |
| `currentSchemeId`（代码） | `TaskCenter.currentId()` |
| `PointMarker` | `PointMarkerView` |
| 「设置页悬浮球开关」 | 主界面 Toolbar 右侧「悬浮球」开关（R14-1） |
| 「主界面播放按钮」 | 悬浮窗「开始」按钮 |

### 缩写

| 缩写 | 全称 |
|---|---|
| AS | AccessibilityService |
| FG | Foreground |
| DB | Room Database |
| VM | ViewModel |

---

## 废弃条款登记表

> **用途**：v2 对齐 2 张 UI 参考图时，大量 v1 行为被重写。本表登记所有"旧条款已被取代"的条目，
> 供 AI 在读取任何文档时识别旧词、旧类名、旧行为，避免被残留的 v1 描述带偏。
> **凡列入本表的旧标识，AI 一律按"替代项"实现，不得沿用旧描述。**
> 登记来源：2026-10-17 规格健全性评审（android-architect 架架 + android-knowledge 识识）。

---

### 1. 废弃条款总表

| # | 废弃标识 | 原文位置（v1） | 替代（v2） | 状态 |
|---|---|---|---|---|
| D-1 | `SchemeEditActivity` 类（独立编辑页） | `01-foundation.md §5`、`05-modules.md §5`、`05-modules.md §4`（screenOrientation） | `MainActivity` 单页形态，编辑区内联（见 `04-api-contracts.md §13`） | ✅ 已清除 |
| D-2 | `FloatingBallView` / `FloatBall` 类名 | `04-api-contracts.md §8`、`01-foundation.md §5`、`README.md`、`README.md §6` | `FloatPanelView`（展开面板）/ `CollapsedBallView`（收起圆球） | ✅ 已清除 |
| D-3 | 悬浮窗 `ActionListener`：`onPlay` / `onOpenMain`（`onRecord` 于 v3 恢复） | `04-api-contracts.md §8` | `onStart` / `onStop` / `onEditPoints` / `onRecord` / `onCollapse` / `onClose`（开始 = `TaskCenter.currentId()`） | ↩️ v3 部分反转（见 §1.1） |
| D-4 | 悬浮窗面板「录制 / 播放（最近方案）/ 停止 / 打开主界面」4 操作 | `03-domain-rules.md R7-5` | 开始 · 停止 · 编辑点 · 收起 · 关闭（深色信息面板） | ✅ 已清除 |
| D-5 | 录制追加目标 = `lastUsedScheme()`（最近使用方案） | `03-domain-rules.md R8-5`、`05-modules.md §6`、`04-api-contracts.md §7` | 追加到「当前任务」`TaskCenter.currentId()`（R12-3/4/6） | ✅ 已清除（方法保留但不再用于录制） |
| D-6 | 「设置页」悬浮球总开关 | `03-domain-rules.md R7-6`、`06-ui-testing.md §1 A2`、`05-modules.md §5` | 主界面 Toolbar 右侧「悬浮球」开关（R14-1） | ✅ 已清除 |
| D-7 | "v1 / 待参考图对齐" 标注 | `README.md §7`、`06-ui-testing.md 标题`、`README.md` 文档地图 | "已对齐参考图（v2）" | ✅ 已清除 |
| D-8 | 主界面「播放」按钮置灰 | `01-foundation.md §6` | 悬浮窗「开始」按钮置灰（v2 单页主界面无独立播放按钮） | ✅ 已清除 |
| D-9 | `TaskCenter.currentSchemeId`（代码字段/方法） | `06-ui-testing.md §3.3/§4.1`、`05-modules.md §5` | `TaskCenter.currentId()`（代码）/ `current_scheme_id`（存储键） | ✅ 已清除（编译级缺陷） |
| D-10 | `constraintlayout` 未入依赖白名单 | `05-modules.md §1` 使用、`01-foundation.md §3` 未列 | 已补入 `01-foundation.md §3` 白名单（2.1.4） | ✅ 已清除（B-3） |
| D-11 | `RunnerForegroundService` 无契约 | 仅散见 `03-domain-rules.md R10` / `03` / `M02 §4.2` | 新增 `04-api-contracts.md §14` 契约 | ✅ 已新增 |
| D-12 | `TaskCenter` 在 `M04 §1.1` 重复拷贝子集定义 | `05-modules.md §1.1` | 改为引用 `04-api-contracts.md §11`（D3） | ✅ 已清除 |
| D-13 | `SettingsActivity` 角色含糊（曾承载悬浮球开关） | `02/03/M05` 引用但无定义 | 明确为极小值页：a11y 设置回跳 + 关于/帮助，不承载开关（见 `M05 §3.7`） | ✅ 已澄清 |
| D-14 | 悬浮窗直接发起「录制」 | `03-domain-rules.md R8-1`、`05-modules.md §6` | **v3 反转（决策 1）**：悬浮窗恢复「录制」按钮，走 `M03` 流程，结果追加当前任务 | ↩️ v3 反转（见 §1.1） |

---

### 1.1 v3 反转登记（决策 1）

v3 按用户要求对 v2 的两条废弃决定做了**反转**（撤销）。AI 读到下述条目时应按 v3 生效口径实现：

| 条目 | v2 决定 | v3 反转 | 生效口径 |
|---|---|---|---|
| D-3 的 `onRecord` | 废弃（面板无录制按钮） | **恢复**（决策 1） | 悬浮窗面板重新提供「录制」按钮，`FloatPanelView.ActionListener.onRecord()` 走 `M03` 流程，结果追加当前任务 |
| D-14 悬浮窗录制 | 悬浮窗不直接发起录制 | **恢复**（决策 1） | 悬浮窗可发起录制，见 `M07 §4.2` / `M03 §6` |

> 未反转的 `onPlay` / `onOpenMain` 仍保持废弃；`lastUsedScheme()` 录制分支（D-5）仍保持废弃（追加目标 = 当前任务）。

---

### 2. 判定规则（AI 遇到旧词时）

1. 读到本表任意"废弃标识" → **立即改用替代项**，不沿用旧描述。
2. 若旧词出现在某文档且本表未覆盖 → 视为未定义行为，按 `README.md §4` 提问。
3. 本表与 `04-api-contracts.md` 冲突时，以契约文件为准；两者均覆盖不到时以 `03-domain-rules.md` 为准。

---

### 3. 修订后复查（Release Gate）

- [x] D-1~D-14 已清除/澄清；其中 D-3（onRecord）与 D-14 按 v3 反转（见 §1.1），生效口径以 §1.1 为准
- [x] `04-api-contracts.md §8` 不再出现 `FloatingBallView` / `onPlay`
- [x] `03-domain-rules.md` 不再出现"设置页开关"与"播放最近方案"
- [x] `currentSchemeId` 在代码引用处已全部改为 `currentId()`
- [x] `01-foundation.md §3` 含 `constraintlayout`
- [x] `04-api-contracts.md §14` 定义 `RunnerForegroundService`

---