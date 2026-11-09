# 07 · 文案表（唯一文案来源）

> 本文件是**全部用户可见文案**的唯一出处。其他文档只引用 `key`，不写具体中文；
> Java 代码只允许 `getString(R.string.<key>)` / `getString(R.string.<key>, args)`，**禁止硬编码中文**（`01-foundation.md §C7`）。

---

## 1. 命名与前缀

| 前缀 | 归属 |
|---|---|
| `common_` | 通用动作与状态 |
| `perm_` | 权限提示条与权限相关提示 |
| `scheme_` | 方案（列表、命名、删除、上限） |
| `event_` | 事件（列表、等待事件、上限） |
| `loop_` | 循环次数 |
| `run_` | 播放与校验失败 |
| `notif_` | 前台服务通知 |
| `float_` | 悬浮窗 |
| `pick_` | 全屏取点 |
| `settings_` | 设置页 |
| `app_` / 其他 | 应用级常量 |

规则：

1. 一个 key 只表达一种语义；同一句话在多处使用**必须复用同一 key**，不得复制。
2. 带占位符的 key 在「占位符」列标注类型与含义；调用方必须按顺序传参。
3. 删除功能时同步删除其 key，不留孤儿条目。

---

## 2. 通用 `common_`

| Key | 中文文案 | 用途 / 位置 |
|---|---|---|
| `app_name` | EasyTap | 应用名、首页标题 |
| `common_ok` | 确定 | 弹窗确认 |
| `common_cancel` | 取消 | 弹窗取消、取点取消 |
| `common_delete` | 删除 | 删除动作 |
| `common_back` | 返回 | 悬浮窗方案列表返回 |
| `common_undo` | 撤销 | Snackbar / 取点顶部条 |
| `common_unspecified` | 未选择 | 悬浮窗无当前任务 |
| `common_seconds` | 秒 | 等待事件输入框后缀 |
| `common_deleted` | 已删除 | 删除成功提示 |

---

## 3. 权限 `perm_`

| Key | 中文文案 | 用途 / 位置 |
|---|---|---|
| `perm_a11y_name` | 无障碍服务 | 首页权限条行首 |
| `perm_a11y_starting` | 无障碍服务 启动中… | 开关已开、服务未绑定 |
| `perm_a11y_missing` | 请先开启无障碍服务 | 播放被拒绝时 Toast |
| `perm_overlay_name` | 悬浮窗权限 | 首页权限条行首 |
| `perm_overlay_missing` | 请先授予悬浮窗权限 | 开关弹回 / 取点被拒时 Snackbar |
| `perm_notify_name` | 通知权限 | 首页权限条行首（13+） |
| `perm_notify_missing` | 未授予通知权限，播放状态不会显示在通知栏 | 请求被拒后 Toast |
| `perm_action_grant` | 去开启 | 权限条右侧按钮 |
| `perm_settings_unavailable` | 当前系统不支持跳转到设置页，请手动开启 | 跳转失败 Snackbar |
| `perm_still_missing` | 仍未检测到权限，请确认已开启 | 从设置页返回仍未授予 |
| `perm_rom_background_hint` | 如服务频繁被关闭，请在系统设置中锁定本应用后台运行 | 权限条下方灰色小字 |
| `accessibility_service_description` | EasyTap 通过无障碍服务模拟点击与滑动，用来按你录制的手势自动执行重复操作。仅在你主动播放方案时执行手势，不读取、不收集、不上传任何屏幕内容。 | 无障碍服务说明（系统设置页展示） |

---

## 4. 方案 `scheme_`

| Key | 中文文案 | 占位符 | 用途 / 位置 |
|---|---|---|---|
| `scheme_list_title` | 我的方案 (%1$d) | 方案总数 | 首页列表标题 |
| `scheme_empty_title` | 暂无方案 | — | 首页空态 |
| `scheme_empty_hint` | 点击右下角 + 新建方案 | — | 首页空态副文案 |
| `scheme_unnamed` | 未命名方案 %1$d | 序号 | 新建默认名 |
| `scheme_meta` | 循环 %1$d 次 · %2$d 个事件 | 循环次数、事件数 | 列表项第二行 |
| `scheme_action_load` | 载入 | — | 列表项按钮 |
| `scheme_action_delete` | 删除 | — | 列表项按钮 |
| `scheme_delete_title` | 删除方案 | — | 二次确认标题 |
| `scheme_delete_message` | 确定删除「%1$s」？删除后无法恢复。 | 方案名 | 二次确认正文 |
| `scheme_limit_reached` | 方案数量已达上限 20 个 | — | 新建被拒 Toast |
| `scheme_name_empty` | 方案名称不能为空 | — | 标题保存校验 |
| `scheme_name_counter` | %1$d/15 | 当前字数 | 详情页标题编辑计数 |
| `scheme_not_found` | 方案不存在 | — | 详情页进入失败 |
| `scheme_running_readonly` | 正在运行，暂停后可编辑 | — | 详情页运行提示条 |
| `scheme_menu_more` | 更多 | — | 详情页右上菜单 |
| `scheme_switched` | 已载入 | — | 悬浮窗切换方案成功 |
| `scheme_current_already` | 已是当前任务 | — | 悬浮窗点当前项 |

---

## 5. 事件 `event_`

| Key | 中文文案 | 占位符 | 用途 / 位置 |
|---|---|---|---|
| `event_section_title` | 事件 (%1$d) | 事件数 | 详情页分组标题 |
| `event_empty` | 暂无事件，点击下方按钮添加 | — | 详情页空态 |
| `event_action_pick` | 全屏添加手势 | — | 详情页主按钮 |
| `event_action_wait` | 增加等待事件 | — | 详情页次按钮 |
| `event_desc_click` | 点击 · 坐标 %1$d, %2$d · 时长 %3$d ms | x, y, 时长 | 列表项描述 |
| `event_desc_swipe` | 滑动 · 起点 %1$d, %2$d → 终点 %3$d, %4$d · 时长 %5$d ms | x1,y1,x2,y2,时长 | 列表项描述 |
| `event_desc_wait` | 等待 · %1$s 秒 | 时长（1 位小数） | 列表项描述 |
| `event_tip_actions` | 长按进行换位，左滑进行删除 | — | 点击列表项提示 |
| `event_limit_reached` | 事件数量已达上限 50 个 | — | 新增被拒 Toast |
| `event_wait_dialog_title` | 增加等待事件 | — | 弹窗标题 |
| `event_wait_dialog_hint` | 等待时长 | — | 输入框标签 |
| `event_wait_range_hint` | 0.1~99.9 秒 | — | 输入框下方范围提示 |
| `event_wait_min` | 等待时长最短 0.1 秒 | — | 下界校验 |
| `event_wait_max` | 等待时长最长 99.9 秒 | — | 上界校验 |
| `event_wait_invalid` | 请输入 0.1~99.9 之间的秒数 | — | 非法输入 |

---

## 6. 循环 `loop_`

| Key | 中文文案 | 占位符 | 用途 / 位置 |
|---|---|---|---|
| `loop_label` | 循环次数 | — | 详情页 / 悬浮窗标签 |
| `loop_limit` | 循环次数已到上限 99 | — | 「+」到上限 Toast |
| `loop_min` | 循环次数最少 1 次 | — | 「−」到下限 Toast |
| `loop_input_title` | 设置循环次数 | — | 点击数字弹框标题 |
| `loop_input_hint` | 1~99 | — | 输入框提示 |
| `loop_invalid` | 请输入 1~99 之间的整数 | — | 输入越界保留原值 |

---

## 7. 播放 `run_`

| Key | 中文文案 | 占位符 | 用途 / 位置 |
|---|---|---|---|
| `run_started` | 开始执行：%1$s | 方案名 | 播放开始 Toast |
| `run_finished` | 执行完成 | — | 正常结束 Toast |
| `run_stopped` | 已停止 | — | 用户停止 Toast |
| `run_preempted` | 已停止当前方案 | — | 新方案抢占旧方案 |
| `run_empty` | 方案为空，请先添加事件 | — | 前置校验失败 |
| `run_out_of_screen` | 存在超出屏幕的坐标 | — | 前置校验失败 |
| `run_screen_mismatch` | 方案坐标与当前屏幕不匹配，请在录入时的方向下操作 | — | 前置校验失败 |
| `run_picking_busy` | 请先结束取点 | — | 前置校验失败 |
| `run_a11y_disconnected` | 无障碍服务已断开 | — | 播放中被系统断开 |
| `run_rotate_stopped` | 屏幕方向已改变，播放已停止 | — | 旋转取消播放 |

---

## 8. 通知 `notif_`

| Key | 中文文案 | 占位符 | 用途 / 位置 |
|---|---|---|---|
| `notif_channel_runner` | 正在执行 | — | 播放通知渠道名 |
| `notif_channel_float` | 悬浮窗 | — | 悬浮窗服务渠道名 |
| `notif_runner_title` | 正在执行：%1$s · 第 %2$d 轮 | 方案名、轮次 | 播放通知标题 |
| `notif_action_stop` | 停止 | — | 通知按钮 |

---

## 9. 悬浮窗 `float_`

| Key | 中文文案 | 占位符 | 用途 / 位置 |
|---|---|---|---|
| `float_ball_switch` | 悬浮窗 | — | 首页右上悬浮窗开关名称 |
| `float_current_task` | 当前任务 | — | 面板标签 |
| `float_status` | 状态 | — | 面板标签 |
| `float_status_idle` | 待机 | — | 状态值 |
| `float_status_running` | 运行中 · 第 %1$d 轮 · 第 %2$d 事件 | 轮次、事件序号 | 状态值 |
| `float_action_start` | 开始 | — | 面板按钮 |
| `float_action_stop` | 停止 | — | 面板按钮 |
| `float_action_edit_points` | 编辑点 | — | 面板按钮 |
| `float_action_switch_scheme` | 切换方案 | — | 面板底部 |
| `float_action_collapse` | 收起 | — | 面板底部 |
| `float_action_close` | 关闭 | — | 面板底部 |
| `float_scheme_list_empty` | 暂无方案 | — | 列表模式空态 |
| `float_closed` | 悬浮窗已关闭 | — | 拖底关闭 Toast |
| `float_no_current_hint` | 请先在首页载入一个方案 | — | 无当前任务点开始 |
| `float_running_block_pick` | 正在运行，请先停止 | — | 播放中发起取点被拒 |

---

## 10. 取点 `pick_`

| Key | 中文文案 | 占位符 | 用途 / 位置 |
|---|---|---|---|
| `pick_title` | 取点模式 · 已添加 %1$d 个点 | 触摸类事件数 | 顶部条左侧 |
| `pick_type_click` | 点击 | — | 类型 Chip |
| `pick_type_swipe` | 滑动 | — | 类型 Chip |
| `pick_action_done` | 完成 | — | 顶部条按钮 |
| `pick_tip_edit` | 长按已有点：删除；拖动已有点：调整位置 | — | 取点层常驻操作提示 |
| `pick_hint_countdown` | 触摸屏幕开始记录手势，无操作 %1$d 秒后自动退出页面 | 剩余秒数 | 倒计时提示 |
| `pick_swipe_need_drag` | 滑动请按住并拖动 | — | 「滑动」类型下轻点 |
| `pick_out_of_screen` | 存在超出屏幕的坐标 | — | 越界不新增 |
| `pick_deleted` | 已删除该点，可点「撤销」恢复 | — | 长按删除标记 |
| `pick_saved` | 已保存 | — | 取点完成保存成功 |
| `pick_rotate_cancelled` | 屏幕方向已改变，取点已取消 | — | 旋转取消 |
| `pick_screen_mismatch` | 方案坐标与当前屏幕不匹配，请使用原方向录入 | — | 进入/保存时方向不符 |

---

## 11. 设置 `settings_`

| Key | 中文文案 | 用途 / 位置 |
|---|---|---|
| `settings_title` | 设置 | 设置页标题 |
| `settings_section_about` | 关于 | 分组标题 |
| `settings_about_app` | EasyTap · 本地手势自动化工具 | 关于项 |
| `settings_section_help` | 帮助 | 分组标题 |
| `settings_help_a11y` | 1. 开启无障碍服务\n2. 开启悬浮窗权限\n3. 用「全屏添加手势」录入动作 | 使用三步说明 |
