# 06 · UI 规格与测试

> 两部分：**A · UI 规格**（视觉与交互的最终依据）、**B · 测试要求**。
> 引用约定：`§A3` 表示 A 部第 3 节，`§B4` 表示 B 部第 4 节（避免与另一部编号混淆）。
> 图中方括号内为 `07-strings.md` 的文案 key，文档内不写具体中文。
> 行为规则以 `03-domain-rules.md` 为准；本文件只描述**长什么样、点哪里、什么反馈**。

---

## A · UI 规格

### A1 设计语言

| 项 | 取值 |
|---|---|
| 主题 | `Theme.Material3.Light.NoActionBar` |
| 主色 | `#4F7CFF`；深 `#1C54B2`；浅 `#E8F1FF` |
| 成功 / 警告 / 危险 | `#22C55E` / `#F59E0B` / `#EF4444`（删除、停止） |
| 页面背景 | `#F5F7FA`（唯一背景色） |
| 卡片 | 白底、圆角 12dp、elevation 2dp |
| 主按钮 | 主色实心、圆角 8dp、高 48dp（全宽）/ 44dp（行内） |
| FAB | 56dp 圆形、主色实心、白色 `+`，距右 16dp、距下 16dp |
| 字号 | 标题 16sp / 正文 14sp / 辅助 12sp |
| 间距栅格 | 4 / 8 / 12 / 16 / 24 dp |
| 悬浮窗面板 | 背景 `#CC1F2126`（恒定深色，与应用主题无关）、圆角 16dp、elevation 8dp |

**仅浅色**：本版本不适配深色模式，不使用 `DayNight` 资源、不提供夜间配色；系统切换深色时界面保持浅色。

### A2 首页 `MainActivity`

```
┌─────────────────────────────────────────────┐
│ [app_name]                        [float]   │  ← Toolbar + 悬浮球开关
├─────────────────────────────────────────────┤
│ ⚠ [perm_a11y_name]          [perm_action_grant] │  ← 权限提示条（仅未授予行）
│ ⚠ [perm_overlay_name]       [perm_action_grant] │
│ ⚠ [perm_notify_name]        [perm_action_grant] │  ← 仅 13+ 未授予
│   [perm_rom_background_hint]                    │  ← 灰色小字，常驻
├─────────────────────────────────────────────┤
│ [scheme_list_title]                          │
│ ┌─────────────────────────────────────────┐ │
│ │ ● 方案名（单行省略）                     │ │
│ │   [scheme_meta]        [载入][删除]      │ │
│ └─────────────────────────────────────────┘ │
│ ┌─────────────────────────────────────────┐ │
│ │   方案名                                 │ │
│ │   [scheme_meta]        [载入][删除]      │ │
│ └─────────────────────────────────────────┘ │
│                                  (padding)   │  ← 列表底部 88dp 空白
│                                       ╭───╮  │
│                                       │ + │  │  ← FAB，固定右下
└───────────────────────────────────────╰───╯─┘
```

#### A2.1 Toolbar

- 标题 `app_name`；右侧悬浮球 `MaterialSwitch`，默认关，回显 `TaskCenter.floatBallEnabled()`。
- 打开时若无悬浮窗权限 → 开关弹回 + Snackbar `perm_overlay_missing`（带「去开启」）。
- **关闭时立即 `FloatWindowService.hide()`**，不等下次退出。

#### A2.2 权限提示条

- 三行按需出现：无障碍（`perm_a11y_name`，开关已开未绑定时显示 `perm_a11y_starting`）、悬浮窗（`perm_overlay_name`）、通知（`perm_notify_name`，仅 13+ 未授予）。
- 每行：`⚠`（警告色）│ 权限名（14sp）│ 右侧 `perm_action_grant`（主色文字按钮，高 40dp）。
- 全部满足时整条 `GONE`（不占位）。
- 提示条下方常驻一行 11sp 灰色 `perm_rom_background_hint`（仅无障碍未就绪时显示）。
- **该组件只存在于首页**；详情页不显示（`03-domain-rules.md R3-3`）。

#### A2.3 方案列表

- `RecyclerView` + `LinearLayoutManager`，按 `created_at DESC`。
- **`clipToPadding=false` + `paddingBottom = 88dp`**（等效于给最后一个 item 留出底部空白）：保证滚到底时最后一项的「载入/删除」按钮完全露出，不被 FAB 遮挡。不要用 item 的 `layout_marginBottom` 实现，否则中间项也会多出间距。
- **列表滚动时 FAB 不隐藏**，不做滚动隐藏/缩放动画。
- Item 两行：
  - 第 1 行：方案名 16sp 加粗、`maxLines=1`、`ellipsize=end`；当前任务时名前 8dp 主色圆点。
  - 第 2 行：`scheme_meta`（12sp 灰）。
- 右侧按钮：`scheme_action_load`（主色文字按钮 44×36dp）、`scheme_action_delete`（危险色文字按钮 44×36dp），两者间距 8dp。
- 点击 Item 主体 / 点「载入」→ 设为当前任务并进入详情页；点的是当前任务也进入。
- 删除 → 二次确认（`scheme_delete_title` / `scheme_delete_message`）→ 删除并 Toast `common_deleted`。

#### A2.4 FAB 与上限

- FAB 固定右下（右 16dp / 下 16dp），不随滚动隐藏。
- 点击：方案数已达 20 → Toast `scheme_limit_reached`，**不创建、不跳转**；否则创建 → 设为当前任务 → 进入详情页。
- 连续点击：300ms 内只处理一次。

#### A2.5 空态

- 居中：`scheme_empty_title`（16sp 灰）+ `scheme_empty_hint`（12sp 灰）；FAB 仍可点。

### A3 方案详情页 `SchemeDetailActivity`

```
┌─────────────────────────────────────────────┐
│ ←  <标题：最多 3 行，左对齐，超出省略>   ⋮   │
├─────────────────────────────────────────────┤
│ [scheme_running_readonly]                    │  ← 仅播放中显示
├─────────────────────────────────────────────┤
│ [event_section_title]                        │
│ ┌─────────────────────────────────────────┐ │
│ │ 1  [event_desc_click]                    │ │
│ │ 2  [event_desc_swipe]                    │ │
│ │ 3  [event_desc_wait]                     │ │
│ └─────────────────────────────────────────┘ │
│                                             │
│ [        event_action_pick        ]          │  ← 主色全宽 48dp
│ [        event_action_wait        ]          │  ← 描边次级 48dp
│                                             │
│ [loop_label]              [−] [ 3 ] [+]      │  ← 数字可点
└─────────────────────────────────────────────┘
```

- **无权限提示条**；无障碍掉线、权限缺失都不在本页提示，只在触发动作时校验并 Toast（`R3-3`）。

#### A3.1 标题

- 非编辑态：`TextView`，16sp 加粗、`maxLines=3`、`ellipsize=end`、`gravity=start`；**不用跑马灯**。
- 点击进入编辑态：`EditText` 获焦弹键盘、光标置尾；`InputFilter.LengthFilter(15)`；右下角 `scheme_name_counter`。
- `imeOptions=actionDone`：回车 → 去首尾空格 → 空则回退原值 + Toast `scheme_name_empty`；否则 `renameScheme` 并退出编辑态。
- 失焦同样触发保存。
- 播放中点击标题只 Toast `scheme_running_readonly`，不进入编辑态。

#### A3.2 事件列表

- Item：左侧序号（12sp 灰，宽 32dp，右对齐）+ 描述（14sp，`maxLines=1`，`ellipsize=end`）。
- 描述按类型取 `event_desc_click` / `event_desc_swipe` / `event_desc_wait`（坐标取整）。
- 点击 Item → Toast `event_tip_actions`。
- 右滑 → 直接删除（`ItemTouchHelper.SimpleCallback(0, LEFT)`，即从右向左滑动）→ Snackbar `common_deleted` + `common_undo`（4 秒）；撤销恢复原位置。
- 长按 → 进入拖动态（`dragDirs = UP|DOWN`），松手时重排 `orderIndex` 并落库一次。
- 空态：`event_empty`（居中 12sp 灰）。
- **`WAIT` 只在详情页可见可操作**，取点层不显示（A5）。

#### A3.3 底部操作

| 控件 | 行为 |
|---|---|
| 全屏添加手势 | 校验悬浮窗权限 → 校验未播放 → 退到后台 → 取点（A5）；完成后回本页并 Toast `pick_saved` |
| 增加等待事件 | 弹窗（A3.4） |
| 循环次数 | `[−] [数字] [+]`，数字可点（A3.5） |

#### A3.4 增加等待事件弹窗

- `MaterialAlertDialogBuilder` + 自定义布局：标题 `event_wait_dialog_title`，`TextInputLayout`（hint `event_wait_dialog_hint`，suffix `common_seconds`），`inputType=numberDecimal`，默认 `0.5`。
- 输入过滤：只允许数字 + 一个小数点 + 最多 1 位小数。
- 确定时按下界 / 上界 / 非法三种情况校验（范围见 `03-domain-rules.md R2`），分别提示 `event_wait_min` / `event_wait_max` / `event_wait_invalid`。
- 校验前先判事件上限（R2）：已达上限 → Toast `event_limit_reached`，不弹输入框。
- 弹窗按钮：`common_cancel` / `common_ok`。
- 通过 → 追加到列表末尾，`durationMs = round(秒 × 1000)`，落库。

#### A3.5 循环次数控件

- `CountStepperView`（详情页与悬浮窗共用同一实现，禁止各写一套）：
  - 范围见 R2；到上限 → Toast `loop_limit`；到下限 → Toast `loop_min`；
  - 点击中间数字 → 弹框（`loop_input_title` / `loop_input_hint`，数字键盘，默认当前值），越界 → `loop_invalid` 并保留原值；
  - 每次修改立即 `updateSchemeCount`，无「保存」按钮；
  - 播放中整体禁用。
- 尺寸：`[−]` / `[+]` 各 36×36dp，数字区最小 48dp 宽、居中。

#### A3.6 右上「⋮」菜单

- 图标 `ic_more_vert_24`，contentDescription `scheme_menu_more`。
- 唯一项：`scheme_action_delete` → 二次确认（`scheme_delete_title` / `scheme_delete_message`，按钮 `common_cancel` / `common_delete`）→ 删除 → 回首页。

### A4 悬浮窗

#### A4.1 展开态

```
┌───────────────────────────────┐
│ [float_current_task]  方案名称…│  ← 单行省略
│ [loop_label]     [−]  3  [+]   │
│ [float_status]  [float_status_running] │
│ ┌──────┬──────┬──────┐         │
│ │ 开始 │ 停止 │ 编辑点│         │
│ └──────┴──────┴──────┘         │
│ [切换方案]      [收起]  [关闭] │  ← 收起/关闭间距 12dp
└───────────────────────────────┘
```

- 尺寸：宽 232dp，高 `WRAP_CONTENT`；背景 `#CC1F2126`，圆角 16dp，elevation 8dp。
- 行结构：标签（左，固定 64dp，12sp `#99FFFFFF`）│ 值（右，剩余空间，13sp `#FFFFFF`）。
- 当前任务：`maxLines=1`、`ellipsize=end`，**不换行、不跑马灯**；无任务显示 `common_unspecified`（灰）。
- 状态：`float_status_idle`（灰）/ `float_status_running`（`#22C55E`，12sp 单行）。宽度不足时优先保证两个数字完整（见 R12）。
- 按钮区三等分：`float_action_start`（主色实心）/ `float_action_stop`（危险色，非运行置灰）/ `float_action_edit_points`（主色描边）；各高 40dp。
- 底部行：左 `float_action_switch_scheme`（文字按钮）；右侧 `float_action_collapse` 与 `float_action_close` 各 52×32dp、间距 12dp、距面板右边缘 8dp。
- 拖动把手为「当前任务」行；按钮区不触发拖动。
- 8 秒无操作自动收起为长条；任意触摸（含子控件）重置计时。

#### A4.2 方案列表模式

- 点「切换方案」→ 隐藏信息行与按钮行，显示列表；底部按钮变为 `common_back`。
- 每项一行方案名（13sp，单行省略），当前任务前加 `✓` 并高亮；高度自适应，最多 220dp，超出可滚动。
- 点某项 → 载入并回信息态 + Toast `scheme_switched`；点当前项 → Toast `scheme_current_already` 并回信息态。
- 列表为空 → `float_scheme_list_empty`。

#### A4.3 收起态长条

- 视觉：宽 16dp × 高 44dp，圆角 4dp，背景 `#E61F2126`，主色 1dp 描边，中间一条 2dp 主色竖线。
- 热区 48×64dp（视觉之外用透明边距放大），热区向屏幕内侧延伸以便抓取。
- 视觉长条贴住所在侧屏幕边缘（内缩 2dp），不得出现明显空隙。
- 点击 → 展开面板；拖动 → 移动，松手吸附最近左右边缘（`ValueAnimator` 200ms）。
- 3 秒无交互 → `alpha = 0.55`；触摸 → `1.0`。

#### A4.4 拖到底部关闭（仅收起态）

- 松手时：长条中心距屏幕底部 < 10% 屏高 **且** 本次位移以纵向为主 → 关闭 + Toast `float_closed`。
- 展开态拖到底部**不关闭**，仅 clamp 位置。

#### A4.5 明确不做

- ❌ 点击面板外空白收起（需全屏透明层，会吞掉下层应用一次真实点击）。
- ❌ 收起态圆球（本版本为长条）。

### A5 全屏取点层

```
（本 App 退到后台，露出目标应用界面）
┌─────────────────────────────────────────────┐
│ ● [pick_title]      [撤销][取消][完成]       │  ← 顶部条（让出状态栏）
│            [ pick_type_click ] [ pick_type_swipe ] │
├─────────────────────────────────────────────┤
│                                              │
│        ┌──────────────────────────┐          │
│        │ [pick_hint_countdown 118]│          │  ← 倒计时（触摸后隐藏）
│        └──────────────────────────┘          │
│          ①                                   │
│                ② ═════════▶ ○                │  ← 轨迹 + 起点圆 + 终点圆
└─────────────────────────────────────────────┘
```

- 顶部条：高 48dp **+ 状态栏高度内边距**，背景 `#CC1F2126`；左侧 `pick_title`（13sp 白）；右侧三个文字按钮（`common_undo` / `common_cancel` / `pick_action_done`），热区高 48dp、宽 ≥ 56dp。
- 类型 Chip：两个胶囊（`pick_type_click` / `pick_type_swipe`），顶部条下方居中，默认「点击」；选中主色填充白字，未选中 20% 白底。**没有「长按」**。
- 遮罩：`#4D000000`，吃掉全部触摸。
- 倒计时提示：`pick_hint_countdown`，12sp 白、单行；半透明深色圆角卡片（`#CC000000`，圆角 12dp，padding 12/16dp），居中偏上（距顶部条 24dp），`clickable=false`。任意触摸后隐藏，空闲 15 秒重现；剩余 ≤10 秒文字变 `#EF4444`。
- 标记：
  - `CLICK`：32dp 序号圆点（主色实心 + 白色序号，10sp）。
  - `SWIPE`：主色 3dp 圆头折线 + 起点实心圆（r=5dp）+ 终点白心圆（r=7dp、主色描边）+ 距终点 8dp 的箭头。
  - `WAIT`：**不绘制、不提示、不占位**（只在详情页可见）。
- 事件上限：新增点前判 R2，达上限 → Toast `event_limit_reached`，不新增（已有标记仍可拖动/删除）。
- 长按标记 500ms 删除 → Toast `pick_deleted`；长按后抬手**不得**再新增点。

### A6 交互反馈

| 触发 | 反馈（key） |
|---|---|
| 新建方案 | 无 Toast，直接进入详情页 |
| 新建方案达上限 | `scheme_limit_reached` |
| 进入详情页 | 无 Toast，靠页面切换体现 |
| 删除方案 | 二次确认 → `common_deleted` |
| 删除事件（右滑） | Snackbar `common_deleted` + `common_undo`（4 秒） |
| 点击事件项 | `event_tip_actions` |
| 新增事件达上限 | `event_limit_reached` |
| 等待时长越界 | `event_wait_min` / `event_wait_max` / `event_wait_invalid` |
| 循环次数到 99 / 到 1 / 输入越界 | `loop_limit` / `loop_min` / `loop_invalid` |
| 播放开始 | `run_started` + 前台服务通知 |
| 播放完成 | `run_finished`；状态回 `float_status_idle`；通知取消 |
| 用户停止 | `run_stopped`（500ms 内生效） |
| 播放被新方案抢占 | `run_preempted` |
| 无当前任务点开始 | `float_no_current_hint` |
| 无障碍未就绪点开始 | `perm_a11y_missing` |
| 播放中发起取点 | `float_running_block_pick` |
| 悬浮球开关无权限 | 开关弹回 + `perm_overlay_missing` |
| 取点越界 | 不新增 + `pick_out_of_screen` |
| 取点完成 | `pick_saved` |
| 取点中旋转 | `pick_rotate_cancelled` |
| 播放中旋转 | `run_rotate_stopped` |
| 拖底关闭悬浮窗 | `float_closed` |
| 无障碍服务播放中断开 | `run_a11y_disconnected` |
| 通知权限被拒 | `perm_notify_missing` |
| 跳系统设置页失败 | `perm_settings_unavailable` |

### A7 状态与只读

| 状态 | 页面表现 |
|---|---|
| 列表为空 | `scheme_empty_title` + `scheme_empty_hint` |
| 事件为空 | `event_empty` |
| 播放中（详情页） | 顶部 `scheme_running_readonly` 灰底条；标题、列表、底部控件全部禁用 |
| 播放中（首页） | **不显示运行状态**（播放信息只在悬浮窗与通知，避免第三处状态源） |
| 无障碍掉线（详情页） | **无任何提示**，编辑不受影响（R3-3） |
| 取点中 | 悬浮窗隐藏（互斥） |

---

## B · 测试要求

### B1 原则

- 无需 100% 覆盖率，但**手势构建、执行时序、停止语义、数据转换必须有单元测试**。
- `AccessibilityService` / `WindowManager` 相关部分用 Fake / 接口抽象做单测，真机做手工验收。
- 测试代码同样 100% Java（`src/test/java`、`src/androidTest/java`）。

### B2 单元测试（JVM）

| 目标 | 用例 |
|---|---|
| `GestureBuilder` | CLICK / SWIPE 生成合法 `GestureDescription`；SWIPE 多点路径正确；`WAIT` 抛 `IllegalArgumentException`；非 WAIT 空 points 抛异常；duration 越界被裁剪 |
| `SchemeExecutor` 时序 | Fake 时钟验证事件顺序、`delaySeconds`、`WAIT` 等待毫秒、`repeatCount` 轮数、轮次递增 |
| `SchemeExecutor.stop()` | 第 N 轮中途 `stop()` → 后续事件与剩余轮次全部不执行；500ms 内 `running=false` |
| 前置校验 | 事件为空 / 含越界坐标 / 含 `WAIT` 空点 / 方向不匹配 → 分别给出对应 hint，且 `WAIT` 不被判为越界 |
| 等待事件换算 | `0.5 → 500`、`0.1 → 100`、`99.9 → 99900`；越界裁剪 |
| 循环次数边界 | 1 不能再减、99 不能再加；输入 0 / 100 / 空 → 保留原值 |
| 方案上限 | 已有 20 个方案时 `createScheme()` 返回 0 且不写库 |
| `Converters` | `List<GesturePoint>` 往返一致；未知 `type` 降级为 `CLICK` 不抛异常 |
| 权限判定 | `isAccessibilitySwitchOn` 解析多服务字符串正确；`canPostNotification` 在 33 以下恒 true |

### B3 仪器测试（可选）

- Room DAO：插入方案 → 插入事件 → 级联删除后事件清空；`countSchemes()` 正确。
- `orderIndex` 重排：删除中间项后序号连续。
- 右滑删除 + 撤销后，库与界面一致。

### B4 手工验收清单（真机必测）

**首页**
- [ ] 只有 Toolbar + 权限条 + 列表 + FAB，无输入框 / 保存 / 循环 / 取点控件
- [ ] 权限全部满足时提示条整体隐藏（不占位）
- [ ] 三行权限按需出现（13 以下不出现通知行）
- [ ] FAB 新建 → 直接进入详情页，默认名 `scheme_unnamed` 序号递增
- [ ] 第 21 个方案：Toast `scheme_limit_reached`，不创建、不跳转
- [ ] 点击列表项 / 点「载入」均进入详情页，且该方案成为当前任务（返回首页见圆点）
- [ ] 滚到列表最后一项：其「载入/删除」按钮**不被 FAB 遮挡**
- [ ] 滚动列表时 FAB **保持显示**（不隐藏）
- [ ] 删除有二次确认；删当前任务后指针清零、悬浮窗显示 `common_unspecified`
- [ ] 悬浮球开关关闭时已显示的悬浮窗立即消失
- [ ] 详情页改一次事件后回首页，列表顺序不变（`created_at DESC`）

**详情页**
- [ ] 标题第 16 个字输不进去，计数 `scheme_name_counter` 正确
- [ ] 标题超长显示 3 行左对齐并省略，**无跑马灯**
- [ ] 回车保存；空名被拦截并回退
- [ ] 事件项显示类型 / 坐标 / 时长；等待项显示等待时长
- [ ] 右滑直接删除 → Snackbar 撤销可恢复且顺序正确
- [ ] 长按拖动换位 → 松手落库 → 重新进入顺序正确
- [ ] 第 51 个事件：Toast `event_limit_reached`，不新增（等待事件与取点新增两处都要验证）
- [ ] 增加等待事件：默认 0.5 秒；输入 0.05 / 100 / 空 → 对应提示
- [ ] 加 5 秒等待后执行：确实停 5 秒且方案能跑完（**不得报 `run_out_of_screen`**）
- [ ] 循环次数 `+` 到 99 → `loop_limit`；点数字输入 50 → 生效并落库
- [ ] 播放中整页只读且有 `scheme_running_readonly` 提示条
- [ ] **无障碍服务被系统关闭时，本页无任何提示**，编辑仍可用；点悬浮窗开始才提示 `perm_a11y_missing`
- [ ] 「全屏添加手势」→ 退后台取点 → 完成后自动回到本页
- [ ] 右上「⋮ → 删除方案」→ 确认 → 回首页

**悬浮窗**
- [ ] 面板只有 开始 / 停止 / 编辑点 三个按钮
- [ ] 当前任务名超长显示省略号（不换行、不跑马灯）
- [ ] 状态行显示 `float_status_running`，两个数字不被截断
- [ ] 循环次数与 App 内完全一致（到限提示、点击数字可输入）
- [ ] 收起 / 关闭按钮间距足够，不误触
- [ ] 收起态是 8×44dp 长条（热区 24×56dp），距边 4dp
- [ ] 长条拖动松手吸附左右边缘；拖到底部 → 关闭 + `float_closed`
- [ ] 展开态拖到底部 → 不关闭
- [ ] 点击面板外空白 → **不收起**
- [ ] 8 秒无操作自动收起
- [ ] 点「切换方案」→ ✓ 标注正确 → 选中即切换并刷新

**取点层**
- [ ] 只有「点击」「滑动」两个 Chip
- [ ] 提示真实倒计时，触摸后消失，空闲 15 秒重现，≤10 秒变红
- [ ] 点击落点与标记圆心重合（像素比对，误差 ≤ 2px）
- [ ] 滑动后可见轨迹线 + 起点 + 终点箭头
- [ ] **含等待事件的方案进入取点层：看不到任何等待事件，也无提示**；完成后等待事件数量与时长不变
- [ ] 标记可拖动、长按删除、撤销可回退
- [ ] 取点期间下层 App 收不到真实点击
- [ ] 「完成」后遮罩消失、事件数同步、回到详情页
- [ ] 中途杀进程 / 权限被回收 → 遮罩不残留

**执行**
- [ ] 单点播放，目标 App 确实收到点击
- [ ] 循环 5 次、第 2 轮点停止 → **立即停止**，剩余轮次不执行
- [ ] 未开无障碍时点开始 → `perm_a11y_missing`，不崩溃
- [ ] 拒绝通知权限后播放正常，仅通知不可见
- [ ] 杀进程后 `RunnerState` 重置、无残留通知

**兼容**
- [ ] Android 7.0 / 10 / 14 / 15 各测一次
- [ ] 平板横竖屏：旋转取消进行中的播放/取点，坐标不串位
- [ ] 系统切深色：界面仍为浅色（本版本不适配深色）

### B5 性能与稳定性

| 指标 | 要求 |
|---|---|
| 冷启动到首页 | < 800ms（中端机） |
| 详情页打开（50 个事件） | < 300ms |
| 单手势派发延迟（调用→onCompleted） | < 100ms（不含系统动画） |
| 连续执行 100 次点击 | 无 ANR、内存增长 < 20MB |
| 悬浮窗拖动 | 60fps |
| 取点层拖动标记 | 无掉帧，标记与手指同步 |

### B6 Definition of Done（全局）

1. 实现模块文档中所有接口，签名与 `04-api-contracts.md` 一致。
2. 覆盖模块文档列出的所有规则分支。
3. 符合 `01-foundation.md §C`（编码规范 11 条）。
4. 无 Kotlin、无未声明依赖、无硬编码中文（文案 key 全部在 `07-strings.md` 登记）。
5. 关键路径有日志，异常有兜底。
6. 已输出该模块自检清单并说明如何真机验证。
