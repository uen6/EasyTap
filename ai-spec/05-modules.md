# 05 · 模块实现规格（按批次加载）

> 本文件为模块实现规格合集：模块索引 + M01~M08，按开发批次加载对应章节。

---

## 模块索引与批次

| 批次 | 章节 | 模块 | 关键产出 |
|---|---|---|---|
| B0 | **M06** 工程骨架 | 工程骨架 | Gradle（纯 Java）、Manifest、主题、`core/*` |
| B1 | **M04 §1** 数据层 | 数据层 | Room Entity/DAO/Converters、`SchemeRepository`、`TaskCenter` |
| B2 | **M05** 权限中心 | 权限中心 | `PermissionCenter`、`PermissionState` |
| B3 | **M01** 无障碍服务 | 无障碍服务 | `AutoClickAccessibilityService`、`accessibility_service_config.xml` |
| B4 | **M02** 手势引擎 | 手势引擎 | `GestureBuilder`、`GestureEngine`、`SchemeExecutor` |
| B5 | **M03** 录制 | 录制 | `CaptureOverlay`、`TouchRecorder`、`GestureRecognizer` |
| B6 | **M04 §2–4** 主界面 | 主界面 | `MainActivity`（单页）、`SchemeAdapter` |
| **B6b** | **M08** 全屏取点 | 全屏取点 | **`PointPickerOverlay`、`PointPicker`、`PointMarkerView`** |
| B7 | **M07** 悬浮窗 | 悬浮窗 | `FloatWindowService`、`FloatPanelView`（深色信息面板） |
| B8 | （跨模块打磨） | 打磨 | 空态、引导、动画、深色模式、边界兜底 |

### 加载规则

1. **一个批次只加载对应的一篇**，不要一次性加载全部（避免上下文过载）。
2. 加载模块文档时，**必须同时已读**：`02-data-model.md`、`04-api-contracts.md`、`01-foundation.md`。
3. 涉及 UI 时额外加载 `06-ui-testing.md`。
4. 模块文档之间若出现冲突，优先级：`03-domain-rules.md` > 模块文档 > `06-ui-testing.md`。

### v2 变更（对齐参考图）

- 新增 **B6b / M08 全屏取点**（来源：参考图 2「全屏添加/编辑点击点」）。
- **M07** 悬浮窗改为深色信息面板（来源：参考图 1）；「开始」目标改为 `TaskCenter.currentId()`。
- **M04** 主界面改为单页形态，新增「载入」「循环次数」「悬浮球开关」（来源：参考图 2）。
- **04-api-contracts.md** 新增 `TaskCenter`（§11）与 `PointPicker`（§12）。
- **03-domain-rules.md** 新增 R12（当前任务）、R13（全屏取点）、R14（悬浮窗形态与开关）。

### v3 变更（对齐工程现状 + 用户决策 1~7）

- **决策 1**：悬浮窗恢复「录制手势」按钮（`M07 §4.2` / `M03 §6`）。
- **决策 2/5**：项目名与应用名统一为 **EasyTap**（包名 `com.example.easytap`）。
- **决策 3**：移除 `activity-ktx`；Kotlin 库仅在「不可替代且 Java 可调用」时例外引入（`01-foundation.md §3.2`）。
- **决策 4**：支持平板横竖屏；旋转即取消进行中的录制/播放/取点（`R1-5` / `RotationWatcher`）。
- **决策 6**：主色 `#4F7CFF`。
- **决策 7**：删除 `DOUBLE_CLICK` 枚举。

---

## M01 · 无障碍服务

**批次**：B3　**依赖**：B0、B2　**文件**：`service/AutoClickAccessibilityService.java`、`res/xml/accessibility_service_config.xml`

> ⚠️ **v3 解耦说明（评审 P1-13）**：本模块在 B3 实现，而 `SchemeExecutor` 属 B4（`M02`）。
> 旧版要求 `onUnbind`/`onDestroy` 里直接调 `SchemeExecutor.stop()`，会导致 B3 阶段引用尚不存在的类 ——
> 这与 `README.md §2`「未进入的批次严禁提前实现」冲突。
> **v3 改为回调解耦**：本模块只提供 `setOnDisconnectListener(Runnable)`，由 B4 的 `SchemeExecutor` 反向注册。
> 这样 B3 可独立编译完成，且符合 `04-api-contracts.md §10` 的通信约定风格。

---

### 1. 职责

- 作为系统绑定服务，持有 `dispatchGesture` 能力。
- 对外暴露「服务是否就绪」状态与「派发手势」方法。
- **不持有**任何业务逻辑（不读 DB、不做循环、不认识 Scheme）。
- 服务断开时**通知注册方**（不认识 `SchemeExecutor`，只持有一个 `Runnable`）。

### 2. 实现要求

#### 2.1 类骨架

```java
public final class AutoClickAccessibilityService extends AccessibilityService {
    private static final String TAG = "A11yService";
    private static volatile AutoClickAccessibilityService sInstance;
    private static volatile boolean sConnected;
    private static volatile Runnable sOnDisconnect;   // 由 SchemeExecutor 在 B4 注册（见 §2.2-2）

    public static boolean isConnected() { return sInstance != null && sConnected; }
    public static AutoClickAccessibilityService instance() { return sInstance; }

    /** 注册「服务断开」回调；B3 阶段无人注册，B4 由 SchemeExecutor 注册。传 null 可注销 */
    public static void setOnDisconnectListener(@Nullable Runnable l);

    @Override protected void onServiceConnected() { ... }
    @Override public void onAccessibilityEvent(AccessibilityEvent event);
    @Override public void onInterrupt() { LogX.w(TAG, "onInterrupt"); }
    @Override public boolean onUnbind(Intent intent) { ... }
    @Override public void onDestroy() { ... }

    public boolean dispatch(GestureDescription desc,
                            GestureResultCallback cb, Handler handler) { ... }
}
```

#### 2.2 关键实现点

1. `onServiceConnected()`：`sInstance = this; sConnected = true;` 并调用 `super.onServiceConnected()`，同时通知 `PermissionCenter` 刷新（`PermissionCenter.get(this).refresh()`）。
2. `onUnbind` / `onDestroy`：
   ```java
   sInstance = null; sConnected = false;
   Runnable l = sOnDisconnect;
   if (l != null) Executors.main().post(l);   // 让注册方（SchemeExecutor）停止派发
   PermissionCenter.get(this).refresh();
   ```
   **本类不得 import `SchemeExecutor`**（B3 阶段它还不存在）。回调由 B4 通过 `setOnDisconnectListener` 注入，`M02 §4.6` 规定了注册时机。
3. `dispatch()` 实现：
   ```java
   if (sInstance == null || !sConnected) return false;
   if (desc == null) return false;
   try {
       boolean ok = sInstance.dispatchGesture(desc, cb, handler == null ? Executors.main() : handler);
       if (!ok) LogX.w(TAG, "dispatchGesture returned false");
       return ok;
   } catch (IllegalStateException e) {          // canPerformGestures 未声明时会抛
       LogX.e(TAG, "dispatchGesture IllegalStateException", e);
       return false;                             // 不可崩溃（§2.2-5）
   }
   ```
   **必须判空**：服务可能刚被解绑。
4. `onAccessibilityEvent`：**保持空实现**（仅写一行 debug 日志，避免高频日志）。本模块不做控件遍历。
5. `canPerformGestures="true"` 必须在 XML 中声明（`01-foundation.md §3`），否则 `dispatchGesture` 抛 `IllegalStateException` —— **必须在 `dispatch()` 中 try-catch 该异常并记日志，不可崩溃**。

#### 2.3 线程

- `dispatchGesture` 必须在服务主线程调用；外部统一用 `Executors.main().post(...)` 包裹，或由 `GestureEngine` 保证（`M02 §3.2`）。

### 3. 与其他模块的边界

| 调用方 | 调用 | 说明 |
|---|---|---|
| `GestureEngine`（B4） | `dispatch(desc, cb, handler)` | 唯一的手势出口 |
| `PermissionCenter`（B2） | `isConnected()` | 判定 `serviceReady` |
| `SchemeExecutor`（B4） | `isConnected()` + `setOnDisconnectListener()` | R6 前置校验；**反向注册**断开回调，避免 B3 依赖 B4 |

❌ 禁止：本类直接操作数据库、直接更新 UI、直接显示悬浮窗、**直接 import `SchemeExecutor`**。

### 4. 边界情况

| 情况 | 处理 |
|---|---|
| 用户在系统设置中关闭服务 | `onUnbind` 触发 → 通过 `sOnDisconnect` 回调通知 `SchemeExecutor.stop()` |
| 服务被系统杀死后自动重启 | `onServiceConnected` 重新赋值；**运行状态不恢复**（R10-2，不做拉活） |
| `dispatchGesture` 返回 false | 记 `w` 日志，回调 `onError`，由引擎决定是否重试（v1 **不重试**） |
| `dispatchGesture` 抛 `IllegalStateException` | try-catch + `LogX.e` + 返回 false，**不崩溃** |
| 同时派发多个手势 | 不排队；引擎保证串行（前一个 `onCompleted` 后才派发下一个） |
| **屏幕旋转（平板，决策 4）** | 本模块**不感知旋转**。旋转取消逻辑在 `SchemeExecutor`（经 `RotationWatcher`，见 `M02 §4.7`）；服务本身在旋转中保持绑定，无需处理 |

### 5. Definition of Done

- [ ] `res/xml/accessibility_service_config.xml` 含 `canPerformGestures="true"` 与 `description`
- [ ] `settingsActivity` 全限定名为 `com.example.easytap.ui.SettingsActivity`（**不是** `autoclicker`）
- [ ] Manifest 中 `service` 标签含 `BIND_ACCESSIBILITY_SERVICE` permission 与 `meta-data`
- [ ] `isConnected()` 在开关打开前后返回值正确
- [ ] 关闭服务后调用 `dispatch()` 返回 false 且不崩溃
- [ ] `setOnDisconnectListener` 回调在服务关闭时被触发（B3 阶段用日志验证；B4 接入 `SchemeExecutor`）
- [ ] **本文件不 import `SchemeExecutor`**（`grep -n "SchemeExecutor" service/AutoClickAccessibilityService.java` 应无输出）
- [ ] 无任何 Kotlin、无业务逻辑混入
- [ ] 真机：系统设置页能看到服务名称与描述文字，点「设置」能跳回本 App

### 6. v3 变更（本文件）

| 变更 | 来源 |
|---|---|
| 依赖倒置修正：`onUnbind`/`onDestroy` 不再直接调 `SchemeExecutor.stop()`，改为 `setOnDisconnectListener(Runnable)` 回调由 B4 反向注册 | 评审 P1-13 |
| `dispatch()` 补 try-catch `IllegalStateException` 代码（旧版仅在文字中要求，代码片段缺失） | 评审 P1-13 附带 |
| §4 新增「屏幕旋转」行，明确本模块不感知旋转 | 决策 4 |
| §5 DoD 新增「不 import SchemeExecutor」grep 校验项、`settingsActivity` 包名校验项 | 评审 P1-13 / P0-1 |

---

## M02 · 手势执行引擎

**批次**：B4　**依赖**：B1、B3　**文件**：`engine/GestureBuilder.java`、`engine/GestureEngine.java`、`engine/SchemeExecutor.java`

---

### 1. 模块划分

| 类 | 职责 | 是否含循环 |
|---|---|---|
| `GestureBuilder` | 纯函数：`GestureEvent` → `GestureDescription` | 否 |
| `GestureEngine` | 执行**单个事件**（含该事件的 repeatCount / intervalSeconds） | 单事件级 |
| `SchemeExecutor` | 编排**整个方案**：事件顺序、delay、repeatMode、停止 | 方案级 |

---

### 2. GestureBuilder

#### 2.1 构造规则（严格实现）

```java
Path path = new Path();
GesturePoint p0 = event.points.get(0);
path.moveTo(p0.x, p0.y);
if (event.type == GestureType.SWIPE && event.points.size() > 1) {
    for (int i = 1; i < event.points.size(); i++) {
        path.lineTo(event.points.get(i).x, event.points.get(i).y);
    }
} else {
    path.lineTo(p0.x, p0.y);   // 原地，用于 CLICK / LONG_PRESS
}
GestureDescription.StrokeDescription stroke =
        new GestureDescription.StrokeDescription(path, 0, event.durationMs);
return new GestureDescription.Builder().addStroke(stroke).build();
```

- `points` 为空 → `throw new IllegalArgumentException("empty points")`。
- `durationMs` 必须 ≥ 1（系统限制上限约 60s，本项目按 R2 上限裁剪）。**v3 双层防护（`04-api-contracts.md §3`）**：除 R2 的 UI 拦截外，本方法内还需对 `durationMs` 做 `max(1, min(durationMs, R2 对应类型上限))` 裁剪，越界记 `LogX.w`，不得直接用 `event.durationMs`。
- **v1 只使用单指单 Stroke**；多 Stroke 为后续扩展，不实现。

---

### 3. GestureEngine（单事件执行）

#### 3.1 执行流程

```
run(event, index, cb, onComplete):
  0) 若 canceled -> 直接 onComplete
  1) Executors.main().post:
       a) 等待 (long)(event.delaySeconds * 1000)   ← 延时调度
       b) 执行第 i 次：
            - cb.onEventStart / onEventProgress
            - GestureBuilder.build(event)
            - A11y.dispatch(desc, callback, mainHandler)
            - callback.onCompleted -> 若 !canceled 且 i<repeatCount:
                  等待 intervalSeconds*1000 后执行第 i+1 次
              否则 -> cb.onEventFinish -> onComplete
            - callback.onCancelled -> cb.onError("手势被系统取消")
```

#### 3.2 实现约束

- 延时统一用 `Executors.timer().schedule(..., delay, TimeUnit.MILLISECONDS)`，**禁止 `Thread.sleep`**。
- 每次派发前**必须重新检查** `AutoClickAccessibilityService.isConnected()` 与 `canceled` 标志。
- `onCompleted` 回调可能在非主线程 → 必须 `Executors.main().post()` 后再继续下一步。
- 派发超时保护：若 8 秒内既无 `onCompleted` 也无 `onCancelled`，记 `w` 日志并强制进入下一步（避免流程卡死）。
- `cancel()` 只置标志位，**不中断**已派发的手势。

---

### 4. SchemeExecutor（方案级编排）

#### 4.1 状态机

```
IDLE ──start()──> RUNNING ──(完成/停止)──> IDLE
                    │
                    └──> (服务断开) ──> IDLE + 通知 UI
```

#### 4.2 start() 流程

```java
public boolean start(Context ctx, long schemeId) {
    // 1. 已在运行 -> 先 stop()
    if (running) stop();
    // 2. R6 同步可判项（权限）先行，不通过直接返回 false（同步可判）
    if (!PermissionCenter.get(ctx).current().canRun()) { hint="请先开启无障碍服务"; return false; }
    // 3. 异步加载方案（严禁主线程查库！loadScheme 走 Executors.io()）
    Executors.io().execute(() -> {
        Scheme scheme = repo.loadScheme(schemeId);
        if (scheme == null || scheme.events.isEmpty()) {
            Executors.main().post(() -> { hint="方案为空"; });   // 异步失败改写 RunnerState.hint
            return;
        }
        // R1-6 方向/尺寸校验（MISMATCH 拒绝播放，不做自动缩放；见 04-api-contracts.md §9.1）
        SchemeRepository.ScreenMatch m = repo.checkScreenMatch(schemeId);
        if (m != SchemeRepository.ScreenMatch.MATCH && m != SchemeRepository.ScreenMatch.UNKNOWN) {
            Executors.main().post(() -> { hint="方案坐标与当前屏幕不匹配，请在录入时的方向/尺寸下播放"; });
            return;
        }
        for (GestureEvent e : scheme.events) {
            if (e.points.isEmpty()
                    || !ScreenMetrics.inScreen(ctx, e.points.get(0).x, e.points.get(0).y)) {
                Executors.main().post(() -> { hint="存在超出屏幕的坐标"; });
                return;
            }
        }
        // 4. 加载成功，回主线程启动前台服务 + 首轮
        Executors.main().post(() -> {
            RunnerForegroundService.start(ctx, scheme.name);
            running = true; currentRound = 1; currentEventIndex = 0;
            runRound(scheme);
        });
    });
    return true; // 返回 true 仅表示"已受理并进入异步加载"，最终成败看 RunnerState.hint
}
```

#### 4.3 轮次执行

```java
private void runRound(Scheme scheme) {
    if (!running) { finish(); return; }
    updateState("第 " + currentRound + " 轮 · 事件 1/" + n);
    runEventAtIndex(scheme, 0);
}

private void runEventAtIndex(Scheme scheme, int i) {
    if (!running) { finish(); return; }
    if (i >= scheme.events.size()) {           // 本轮结束
        boolean more = scheme.repeatMode == INFINITE
                    || (scheme.repeatMode == COUNT && currentRound < scheme.repeatCount);
        if (!more) { finish(); return; }
        currentRound++;
        schedule(scheme.loopIntervalSeconds, () -> runRound(scheme));
        return;
    }
    currentEventIndex = i;
    gestureEngine.run(scheme.events.get(i), i, cb, () -> runEventAtIndex(scheme, i + 1));
}
```

#### 4.4 stop()

- `running = false; gestureEngine.cancel();`
- 取消所有已排程的 `ScheduledFuture`（保存引用集合）。
- 停前台服务、取消通知。
- 500ms 内 `RunnerState` 更新为 stopped（LiveData `postValue`）。

#### 4.5 对外状态

- `LiveData<RunnerState> state()`：`running / runningSchemeId / currentRound / currentEventIndex / totalEvents / hint`。
- `setStateListener()` 用于同步刷新通知与悬浮窗。

#### 4.6 服务断开与外部取消（v3）

- **服务断开**：在 `SchemeExecutor` 构造（B4 首次 `get()`）时调用 `AutoClickAccessibilityService.setOnDisconnectListener(() -> stop())`，解耦 B3→B4（`M01 §2.2` / `04-api-contracts.md §2`）。`stop()` 中不重新注册。
- **外部取消回调**：`setCancelListener()` 用于向 UI 解释中断原因（`04-api-contracts.md §5`）；旋转、服务断开、被新方案抢占时回调 `onCancelled(reason)`，UI 据此 Toast。

#### 4.7 屏幕旋转（v3，决策 4）

- 在 `get()` 时 `RotationWatcher.get(ctx).register(() -> { if (isRunning()) { stop(); RunnerForegroundService.stop(ctx); cancelListener.onCancelled("屏幕方向已改变，播放已停止"); } })`。
- 回调在主线程；`stop()` 内取消前台服务与通知（`04-api-contracts.md §14`），不得残留「正在执行」通知。

### 5. 边界情况

| 情况 | 处理 |
|---|---|
| 执行中服务被关闭 | 立即 `stop()`，`hint="无障碍服务已断开"` |
| 执行中方案被删除 | 下一轮检测到 `loadScheme == null` → `stop()` |
| 执行中用户修改方案 | **不生效**（已加载快照）；UI 提示"修改将在下次播放生效" |
| 屏幕旋转 | 经 `RotationWatcher` 取消播放：`stop()` + `RunnerForegroundService.stop()` + `onCancelled` 通知 UI（R1-5 / §4.7） |
| 事件数为 0 | R6 拦截 |

### 6. Definition of Done

- [ ] `GestureBuilder` 覆盖 CLICK / LONG_PRESS / SWIPE（多点）三类
- [ ] 单位换算正确：秒 → 毫秒，仅一次转换
- [ ] 停止后不再有新的 `dispatchGesture` 调用（用日志计数验证）
- [ ] 无限循环与指定次数均会在正确时机结束
- [ ] 通知显示"方案名 · 第 N 轮"
- [ ] 旋转后播放被取消且通知不残留（R1-5 / §4.7）
- [ ] 方向不匹配（`checkScreenMatch` MISMATCH）时拒绝播放并提示（R1-6）
- [ ] 主线程无阻塞（StrictMode 无 `DiskRead`/`Network` 报错）
- [ ] 无 Kotlin、无硬编码中文

---

## M03 · 手势录制

**批次**：B5　**依赖**：B2（悬浮窗权限）、B1（数据）　**文件**：`record/CaptureOverlay.java`、`record/TouchRecorder.java`、`record/GestureRecognizer.java`

---

### 1. 原理（AI 必须理解，不得用错方案）

> Android 的 `AccessibilityService` **不能**监听并回传用户真实触摸坐标（无公开 API）。
> 因此录制必须采用「**透明全屏窗口捕获触摸**」方案：

1. 通过 `WindowManager` 添加一个**铺满屏幕、完全透明、可接收触摸**的窗口（`CaptureOverlay`）。
2. 该窗口的 `View` 重写 `onTouchEvent(MotionEvent)`，拿到 `getRawX()/getRawY()` 与时间序列。
3. 由于窗口消费了触摸事件（`onTouchEvent` 返回 `true`），**下层的目标 App 不会收到点击**——即录制期间不产生真实副作用（符合 R8-3）。
4. 录制结束，原始点序列经 `GestureRecognizer` 判定为 CLICK / LONG_PRESS / SWIPE，生成 `GestureEvent` 列表。

❌ 禁止使用 `AccessibilityService` 的 `onGesture`（仅部分版本可用且无坐标）。
❌ 禁止使用 `InputManager.injectInputEvent` 或读取 `/dev/input/event*`（需 Root）。

---

### 2. CaptureOverlay 实现规格

#### 2.1 WindowManager 参数

```java
WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
        MATCH_PARENT, MATCH_PARENT,
        Build.VERSION.SDK_INT >= 26
            ? LayoutParams.TYPE_APPLICATION_OVERLAY
            : LayoutParams.TYPE_PHONE,
        LayoutParams.FLAG_NOT_FOCUSABLE
            | LayoutParams.FLAG_LAYOUT_IN_SCREEN
            | LayoutParams.FLAG_FULLSCREEN
            | LayoutParams.FLAG_NOT_TOUCH_MODAL,   // 允许后续按需调整
        PixelFormat.TRANSPARENT);
lp.gravity = Gravity.TOP | Gravity.START;
lp.x = 0; lp.y = 0;
```

- 根布局：一个自定义 `FrameLayout`（`CaptureView`），背景透明。
- **必须** `onTouchEvent` 返回 `true`（消费事件，防止穿透）。

#### 2.2 顶部操作条

- 在 `CaptureView` 内叠一个 `LinearLayout`（顶部，高 56dp，背景 `#CC000000`）：
  - 左侧：红色脉冲圆点 + 文案「正在录制 · 已记录 N 个手势」
  - 右侧：按钮「完成」
- 操作条区域自身 `onTouch` 正常响应点击（不要被捕获逻辑吞掉）：判定 `y < 56dp` 且命中按钮时，直接结束录制。

#### 2.3 自动结束

- 用户无操作 **10 秒**（固定常量，`M05 §3.7` 明确不提供可配项）自动结束。
- 计时从最后一个 `ACTION_UP` 开始；有新的 DOWN 时重置。

---

### 3. 触摸采样

#### 3.1 事件处理

```java
@Override public boolean onTouchEvent(MotionEvent ev) {
    int action = ev.getActionMasked();
    switch (action) {
        case ACTION_DOWN:
            startNewStroke(ev.getRawX(), ev.getRawY(), now());
            break;
        case ACTION_MOVE:
            // 必须处理历史点，避免丢帧
            for (int i = 0; i < ev.getHistorySize(); i++) {
                appendPoint(ev.getHistoricalRawX(i), ev.getHistoricalRawY(i),
                            ev.getHistoricalEventTime(i));
            }
            appendPoint(ev.getRawX(), ev.getRawY(), ev.getEventTime());
            break;
        case ACTION_UP:
        case ACTION_CANCEL:
            appendPoint(...); finishStroke(now());
            break;
        case ACTION_POINTER_DOWN:   // 多指：忽略
            LogX.w(TAG, "multi-touch ignored");
            break;
    }
    return true;
}
```

#### 3.2 采样约束

- 单指：`ACTION_POINTER_DOWN` / `ACTION_POINTER_UP` 一律忽略，并记 `w` 日志。
- 坐标取整：保留 1 位小数或 `Math.round`，避免过多小数位。
- `timeOffsetMs` = 当前点时间 − 本 stroke 的 `ACTION_DOWN` 时间。

---

### 4. GestureRecognizer 判定算法

输入：`List<RawPoint>`（一个 stroke）+ `startAt/endAt`
输出：`GestureEvent`

```java
float maxDist = 0;
for (RawPoint p : raw) maxDist = max(maxDist, dist(p, raw.get(0)));
long duration = endAt - startAt;

if (maxDist < 24) {
    if (duration <= 300)  type = CLICK;      // durationMs 固定 80
    else                  type = LONG_PRESS; // durationMs = clamp(duration, 300, 5000)
} else {
    type = SWIPE;                             // durationMs = clamp(duration, 50, 10000)
}
points = decimate(raw);
```

#### 4.1 抽稀（decimate）规则

1. 保留首尾点。
2. 相邻点距离 `< 8px` 且时间差 `< 8ms` → 丢弃后点。
3. 若总点数 > 60 → 按等距抽样保留 60 个（含首尾）。
4. 输出 `List<GesturePoint>`，`timeOffsetMs` 保留原始相对时间。

#### 4.2 生成事件的默认参数

| 字段 | 值 |
|---|---|
| `repeatCount` | 1 |
| `delaySeconds` | `round((startAt - lastStrokeEndAt) / 1000, 1)`（相邻手势的自然间隔，保留 1 位小数）；第一个手势为 0 |
| `intervalSeconds` | 0 |
| `remark` | 空 |

> 该 `delaySeconds` 计算让"录制出的多步操作"回放时保持原有节奏，是**必须实现**的细节。

---

### 5. TouchRecorder 对外接口

按 `04-api-contracts.md` 第 6 节实现。补充：

- `start()` 前必须校验 `PermissionCenter.canDrawOverlays(ctx)`，否则返回 false 并提示。
- `start()` 成功 → 通知 `FloatWindowService` 切换为「录制中态」（红色脉冲圆点）。
- `stop()` → 移除 overlay → 归一化 points → `onFinished(events)` → 追加前先 `checkScreenMatch()`（R1-6），MISMATCH 则丢弃结果 + Toast；否则由调用方（主界面编辑区或悬浮窗控制层）调用 `SchemeRepository.appendEvents(schemeId, events)`。
- 录制期间禁止播放（见 R6）。

---

### 6. 与悬浮窗的协同

| 触发源 | 目标方案（追加到「当前任务」） |
|---|---|
| 主界面编辑区「录制手势」 | `TaskCenter.currentId()`：有当前任务→追加；无当前任务但已有方案→提示「请先载入方案」；零方案→按 R12-6 自动新建并载入后再追加 |
| 悬浮窗「录制」（v3 决策 1） | 同上（`TaskCenter.currentId()`）；点击后 `FloatWindowService.showRecordingState()` 切红色脉冲圆点（`M07 §6`），录制中点击圆点结束录制 |

---

#### 6.1 边界情况

| 情况 | 处理 |
|---|---|
| 10 秒无操作自动结束 | 由调用方（主界面编辑区 / 悬浮窗）响应 `onFinished`，回到原页面 |
| 录制中权限被回收 / 进程被杀 | **必须** `removeView`（`try-catch IllegalArgumentException`），遮罩不残留卡屏 |
| 多指触摸 | 忽略后续指针（`ACTION_POINTER_DOWN/UP` 记 `w` 日志），仅处理单指 |
| 与取点层（`M08`）同时出现 | 不允许；进入取点前应先结束录制 |
| 屏幕旋转 | `RotationWatcher` → `stop()` 并**丢弃未提交数据** + 移除捕获层 + `FloatWindowService.exitRecordingState()`，Toast（R1-5） |

### 7. Definition of Done

- [ ] 录制期间下层 App **不会**收到点击（用"计算器"验证：录制时点数字，计算器无反应）
- [ ] 轻点 → CLICK；长按 1 秒 → LONG_PRESS；画一条线 → SWIPE
- [ ] SWIPE 的 points 数量 ≤ 60 且首尾点正确
- [ ] 多步录制生成的事件，`delaySeconds` 反映真实间隔
- [ ] 顶部操作条「完成」可正常结束；10 秒无操作自动结束
- [ ] 无 Kotlin；`WindowManager` 在结束/异常时**必定** `removeView`（try-catch 防 `IllegalArgumentException`）
- [ ] 录制期间旋转/锁屏不会崩溃（锁屏视为 ACTION_CANCEL）

---

## M04 · 方案管理 + 主界面

**批次**：B1（数据层）、B6（UI）　**依赖**：B0、TaskCenter
**文件**：`data/**`、`ui/MainActivity.java`、`ui/adapter/SchemeAdapter.java`

> ✅ **v2 更新（对齐参考图 2）**：主界面采用「**设置 + 方案管理合一**」的单页形态，
> 新增「载入」（设为当前任务）、「循环次数」步进器、「全屏添加/编辑点击点」入口。
> 方案编辑区内联在主界面，不再单独开编辑页（参考图为单页架构）。

---

### 1. 数据层（B1）

按 `02-data-model.md` 实现 Room 三件套与 `SchemeRepository`。补充约束：

- `AppDatabase` 单例在 `App.java` 创建，使用 `applicationContext`。
- `SchemeRepository.get(ctx)` 持有 `ApplicationContext`，**禁止持有 Activity**。
- `observeSchemes()` 返回 Room `LiveData<List<Scheme>>`（含 events，用 `@Transaction` 查询）。
- `saveEvents()` 必须 `@Transaction`：先按 `scheme_id` 全删，再按 `orderIndex`（0..n-1 连续）插入。
- `appendEvents()`：查当前最大 `orderIndex`，从 `max+1` 追加。
- 所有 DB 调用于 `Executors.io()`。

#### 1.1 当前任务持久化（新增，对齐 A7）

`current_scheme_id` 等状态存 `SharedPreferences`（`sp_task_center`），不属于 Room。**`TaskCenter` 的完整契约以 `04-api-contracts.md §11` 为准（含浮窗开关/位置状态与内存缓存语义），本处不再重复拷贝。** 此处仅补充：

- `current_scheme_id`：`long`，`0` 表示无当前任务；
- 其余键（`float_ball_enabled` / `float_panel_collapsed` / `float_x` / `float_y`）见 `02-data-model.md §8`。

---

### 2. 主界面 `MainActivity`（B6，单页形态）

#### 2.1 结构（以 `06-ui-testing.md §3` 为最终依据）

```
Toolbar: EasyTap                      悬浮球 [Switch]
──────────────────────────────────────────────
权限提示条（未授予时显示，全部满足则 GONE）
  ⚠ 无障碍服务 未开启              [去开启]
  ⚠ 悬浮窗权限 未授予              [去开启]
──────────────────────────────────────────────
方案设置卡片
  方案名称  [____________]
           [新建] [保存]
  循环次数  [−] 1 [+]   ☐ 无限
  [    全屏添加 / 编辑点击点    ]     ← 主色全宽
  [       录制手势             ]     ← 描边次级
──────────────────────────────────────────────
我的方案 (3)
  ● 未命名方案
    循环 22 次 · 1 个点      [载入] [删除]
    签到流程
    循环 3 次 · 5 个点       [载入] [删除]
  （空态：暂无方案）
──────────────────────────────────────────────
```

#### 2.2 数据流

```
onCreate:
  PermissionCenter.get(this).state().observe(this, ::renderPermissionBar)
  SchemeRepository.get(this).observeSchemes().observe(this, list -> {
      adapter.submitList(list);
      emptyView.setVisibility(list.isEmpty() ? VISIBLE : GONE);
  })
  TaskCenter.get(this).currentIdLive().observe(this, ::renderCurrentTask)
  SchemeExecutor.get().state().observe(this, ::renderRunningState)

onResume:
  PermissionCenter.get(this).refresh()
  FloatWindowService.hide(this)          // 前台隐藏悬浮窗

onStop:
  if (!App.isForeground() && 悬浮球开关开) FloatWindowService.show(this)
```

#### 2.3 交互清单（必须全部实现）

| 操作 | 行为 |
|---|---|
| 编辑方案名 | 输入后点「保存」写库；未保存离开时二次确认 |
| 「新建」 | 创建新方案（默认名「未命名方案 N」）→ 设为当前任务 → 清空编辑区点集 |
| 「保存」 | 校验（名称 1~30、次数 1~9999）→ `checkScreenMatch()` 方向校验（R1-6，MISMATCH 则 Snackbar 拦截）→ `renameScheme` + `saveEvents` + `updateSchemeConfig` → Snackbar「已保存」 |
| 循环次数 `[−][+]` | 1~9999，长按加速；勾选「无限」→ `RepeatMode.INFINITE`，步进器禁用 |
| 「全屏添加/编辑点击点」 | 走 `M08` 流程（需当前任务 + 悬浮窗权限） |
| 「录制手势」 | 走 `M03` 流程，结果追加到当前任务 |
| 列表 Item 主体点击 | 载入该方案为当前任务 + 编辑区刷新（**不跳转页面**） |
| 「载入」 | `TaskCenter.load(id)`；重复载入 → Toast「已是当前任务」 |
| 「删除」 | 二次确认 → `repo.deleteScheme`；若删的是当前任务 → `TaskCenter.clear()` |
| 悬浮球 Switch | 存 `SharedPreferences`；开启时若悬浮窗权限未授予 → 保持关闭 + Snackbar 引导 |
| 「去开启」 | 对应 `PermissionCenter.gotoXxxSettings` |

#### 2.4 当前任务渲染

- 当前任务的 Item：方案名前显示 6dp 主色实心圆点。
- 编辑区始终反映当前任务；无当前任务时编辑区显示「请先新建或载入方案」占位。

#### 2.5 运行态渲染

- 观察 `RunnerState`：若 `running && runningSchemeId == item.id`：
  - Item 副文案追加 ` · 运行中`
  - 编辑区「全屏取点」「录制」按钮置灰（运行中禁止改动点集）
- 运行中修改方案配置：提示「修改将在下次执行生效」（引擎已加载快照，见 `M02`）。

---

### 3. 事件参数编辑（内联）

> 原「方案编辑页」合并进主界面后，单事件的详细参数（时长/次数/延迟）改由两处编辑：
> 1. `M08` 取点层中点标记的轻点菜单（改类型 / 次数 / 延迟）
> 2. 主界面列表下方（可选）展开的「事件明细」折叠区

- 事件明细折叠区（可选实现，B8）：`RecyclerView` 展示当前任务的所有点，`[↑][↓][✕]`，点击弹 `BottomSheetDialog` 编辑：
  类型（点击/长按/滑动）、起止坐标、时长(ms)、重复次数、**延迟(秒，suffix「秒」，numberDecimal)**、备注。
- 校验规则全部按 `03-domain-rules.md R2`。

---

### 3.5 边界情况

| 情况 | 处理 |
|---|---|
| 无当前任务点「开始」 | 由悬浮窗 / 引擎拦截，Toast「请先载入方案」，不崩溃 |
| 编辑区未保存即离开 | 二次确认是否丢弃；「新建」清空点集 |
| 当前任务被删 | `TaskCenter.clear()`，编辑区显示占位「请先新建或载入方案」 |
| 运行中修改方案 | 提示「修改将在下次执行生效」（引擎已加载快照，见 `M02`） |
| 平板旋转 | `MainActivity` 声明 `configChanges` 不重建（`M06 §4`）；`PermissionCenter.refresh()` + insets 重算；进行中的录制/播放/取点由 `RotationWatcher` 取消（R1-5） |

### 4. Definition of Done

- [ ] 新建 / 保存 / 载入 / 删除 全部可用，删除有二次确认
- [ ] 列表副文案格式为 `循环 N 次 · M 个点`（无限循环时为 `无限循环 · M 个点`）
- [ ] 「载入」正确切换当前任务，主界面与悬浮窗同步更新
- [ ] 循环次数步进器与「无限」勾选正确写入 `RepeatMode` / `repeatCount`
- [ ] 「全屏添加/编辑点击点」按钮进入 `M08`，权限不足时正确引导
- [ ] 权限全部满足时提示条整体隐藏
- [ ] 空态显示；前台进/出时悬浮窗正确隐藏/显示
- [ ] 延迟字段 UI 显示为「秒」，DB 存秒，引擎转毫秒
- [ ] 无 Kotlin；所有文案在 `strings.xml`；`StrictMode` 下无主线程 DB 访问

---

## M05 · 权限中心

**批次**：B2　**依赖**：B0　**文件**：`permission/PermissionCenter.java`、`permission/PermissionState.java`

---

### 1. 职责

- 统一检测 P1（无障碍开关 + 服务就绪）、P2（悬浮窗）、P4（通知）三类权限状态。
- 提供跳转系统设置页的能力。
- 以 `LiveData` 向 UI 暴露状态，供主界面**权限提示条**渲染（v2 为一行式提示条，非常驻卡片，见 `06-ui-testing.md §3.2`）。

❌ 不负责：权限解释文案之外的任何业务逻辑；不负责请求权限后的自动重试播放。

---

### 2. 状态检测实现

#### 2.1 无障碍（P1）

- 读 `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES`，按 `:` 分割后逐项比对 `包名/完整类名`。方法名 **`isAccessibilitySwitchOn`**（契约 `04-api-contracts.md §1`；旧名 `isAccessibilityEnabled` 已废弃，评审 P1-8）。
- **额外叠加** `AutoClickAccessibilityService.isConnected()` 作为 `serviceReady`。
- 注意容错：`Settings.Secure` 查询可能返回 null（部分 ROM），视为未开启。

#### 2.2 悬浮窗（P2）

- `Build.VERSION.SDK_INT < 23` → 恒 true。
- 否则 `Settings.canDrawOverlays(ctx)`。

#### 2.3 通知（P4）

- `Build.VERSION.SDK_INT < 33` → 恒 true（且 UI 显示为"当前系统无需"）。
- 否则 `ContextCompat.checkSelfPermission(..., POST_NOTIFICATIONS)`。

---

### 3. 刷新时机（必须全部实现）

| 时机 | 调用 |
|---|---|
| `MainActivity.onResume()` | `refresh()` |
| `SettingsActivity.onResume()` | `refresh()` |
| 从系统设置页返回（onResume 覆盖） | 同上 |
| `AutoClickAccessibilityService.onServiceConnected()` | `refresh()` |
| `onUnbind` | `refresh()` |
| 悬浮窗展开时（若需显示状态） | `refresh()` |
| **屏幕旋转后**（平板，决策 4） | `refresh()` —— 部分 ROM 在配置变更后短暂回收悬浮窗权限判定；由 `MainActivity.onConfigurationChanged` 触发 |

> 因为系统设置页**不支持 `onActivityResult` 可靠回调**，统一用 `onResume` 轮询刷新，这是本项目的既定策略，不要改成 `registerForActivityResult`。
> 注意：该策略针对的是**跳系统设置页取权限**这一场景；P4 通知权限走 `requestPermissions` 属运行时权限，仍用 `ActivityCompat.requestPermissions` + `onRequestPermissionsResult`（`04-api-contracts.md §1` 的 `requestNotificationPermission`）。

---

#### 3.7 SettingsActivity（v2 极小值页）

- `01-foundation.md §3` 的 `android:settingsActivity` 属性指向本组件，**全限定名为 `com.example.easytap.ui.SettingsActivity`**（包名以 `namespace` 为真源；旧文档写 `autoclicker` 会指向不存在的类，用户点击后无响应或崩溃，评审 P0-1）。用户在系统无障碍设置页点击「设置」时跳回本 App。
- v2 角色**仅**为极小值页：展示关于 / 帮助 / 无障碍说明，**不再承载悬浮球开关**（开关已迁入主界面 Toolbar 右侧，见 R14-1 / D-6）。
- **也不承载任何可配置项**：录制超时固定为常量（`M03 §2.3`，评审 P2-21），取点完成后拉回前台为固定行为（`M08 §5`，评审 P2-22）。如后续确需设置项，须单开 `m09-settings.md` 定义，不得就地扩展本页。
- `onResume()` 中调用 `PermissionCenter.get(this).refresh()`（见 §3 刷新时机）。
- 布局须处理 edge-to-edge insets（`M06 §2.4`），横屏下正常显示（决策 4）。
- 不引入额外业务逻辑。

### 4. 跳转实现

```java
public boolean gotoAccessibilitySettings(Context ctx) {
    Intent it = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    try { ctx.startActivity(it); return true; }
    catch (ActivityNotFoundException e) { LogX.e(TAG, "no a11y settings", e); return false; }
}

public boolean gotoOverlaySettings(Context ctx) {
    if (Build.VERSION.SDK_INT >= 23) {
        Intent it = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + ctx.getPackageName()));
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { ctx.startActivity(it); return true; }
        catch (ActivityNotFoundException e) { LogX.e(TAG, "no overlay settings", e); return false; }
    }
    return false;   // API < 23 无需该权限（§2.2 恒 true），不应出现「去开启」入口
}
```

> 代码片段中不得留 `catch (...)` 这类占位写法（`README.md §6` 禁止占位实现）；异常类型统一为 `ActivityNotFoundException`，并 `LogX.e` 记录。

- 跳转失败（无该页面）→ Snackbar 提示"当前系统不支持跳转到设置页，请手动开启"。
- 跳转前记录 `sFromPermissionRequest = true`，回到 App 时若仍未授予，Snackbar 提示"仍未检测到权限，请确认已开启"。

---

### 5. UI 联动要求

> v2 单页形态下**主界面无独立「播放」按钮**（见 `README.md D-8`），播放入口只在悬浮窗面板。
> 悬浮球开关在**主界面 Toolbar 右侧**，SettingsActivity **不承载任何开关**（见 §3.7 / D-6）。

- 权限提示条由 `PermissionCenter.state()` 驱动，**仅在未授予时显示对应行**；全部授予时整体 `GONE`（`06-ui-testing.md §3.2`）。
- `canRun() == false` 时（无障碍开关未开 **或** 服务未绑定）：
  - 悬浮窗面板「开始」按钮置灰，点击弹 Toast「请先开启无障碍服务」（`M07 §4.2`）
  - 主界面「全屏添加/编辑点击点」「录制手势」按钮置灰（`M04 §2.5`）
  - Snackbar 带「去开启」Action，点击调 `gotoAccessibilitySettings`
  - 「开关已开但服务未绑定」时提示条显示中间态：「⚠ 无障碍服务 启动中…」（`06-ui-testing.md §3.2`），点击仍跳设置页
- `canFloat() == false` 时（悬浮窗权限未授予）：
  - 悬浮窗不显示（`M07 §2`）
  - 主界面「悬浮球」开关点击后立即弹回关闭 + Snackbar 引导授权（R14-2 / `06-ui-testing.md §3.1`）
- `canRecord() == false` 时：「录制手势」按钮点击后走 `gotoOverlaySettings`（`M03 §5`）
- `canPickPoint() == false` 时：「全屏添加/编辑点击点」按钮点击后走 `gotoOverlaySettings`（`M08 §2` 步骤①）

---

#### 5.1 边界情况

| 情况 | 处理 |
|---|---|
| 系统设置页无可靠 `onActivityResult` | 统一用 `onResume` 轮询 `refresh()`，不做 `registerForActivityResult` |
| 部分 ROM 返回 null | 视为未授予，不崩溃 |
| 跳转设置页无该 Activity | `try-catch`，失败 Snackbar 引导手动开启 |
| 用户跳转设置页后未授予就返回 | `sFromPermissionRequest` 标记 + Snackbar「仍未检测到权限，请确认已开启」（§4） |
| **平板旋转（决策 4）** | `onConfigurationChanged` 中 `refresh()`；权限本身不因旋转变化，但需重刷提示条布局与 insets |
| **悬浮窗权限在录制/取点中被回收** | 由 `M03 §6.1` / `M08 §7.1` 负责移除遮罩；本模块只在 `refresh()` 时反映新状态，不主动中断 |

### 6. Definition of Done

- [ ] 三个权限状态在真机上能正确反映系统设置中的实际开关
- [ ] 从设置页返回后提示条状态自动刷新（无需重启 App）
- [ ] 无障碍「开关已开但服务未绑定」时显示中间态文案「启动中…」
- [ ] 所有 `startActivity` 均有 `try-catch`，无 `ActivityNotFoundException` 崩溃；无 `catch (...)` 占位写法
- [ ] 状态类不可变，字段全部 `final`；含 `canRun` / `canRecord` / `canFloat` / `canPickPoint` 四个判定方法
- [ ] 方法名为 `isAccessibilitySwitchOn`（**不是** `isAccessibilityEnabled`），与 `04-api-contracts.md §1` 契约一致
- [ ] 全文无「设置页开关」「主界面播放按钮」等 v1 残留表述（`grep -n "设置页.*开关\|主界面.*播放" 05-modules.md` 无输出）
- [ ] `settingsActivity` 指向 `com.example.easytap.ui.SettingsActivity`，真机点「设置」能跳回本 App
- [ ] 无 Kotlin、无硬编码中文（文案走 `strings.xml`）
- [ ] **平板实测**：旋转后提示条正常显示、未被状态栏遮挡

### 7. v3 变更（本文件）

| 变更 | 来源 |
|---|---|
| §2.1 方法名统一为 `isAccessibilitySwitchOn` | 评审 P1-8 |
| §1 职责「权限卡片」→「权限提示条」（v2 一行式） | 评审 P1-10 |
| §5 UI 联动全段重写：删除「主界面所有播放入口置灰」「设置页『显示悬浮窗』开关置灰」两处 v1 残留，改为悬浮窗「开始」+ 主界面取点/录制按钮置灰、悬浮球开关弹回；新增 `canPickPoint` 分支 | 评审 P1-10（D-6/D-8 残留） |
| §3 刷新时机新增「屏幕旋转后」；补 P4 运行时权限说明 | 决策 4 |
| §3.7 补包名真源 `easytap`、明确不承载任何可配置项、补 insets 与横屏要求 | 评审 P0-1 / P2-21 / P2-22 |
| §4 修正 `catch (...)` 占位写法为可编译代码 | 评审 P2 附带（`README.md §6`） |
| §5.1 新增平板旋转、录制中权限回收两行 | 决策 4 |
| §6 DoD 新增 5 项校验（方法名、v1 残留 grep、包名、平板、占位写法） | 评审 P1-8 / P1-10 |

---

## M06 · 工程骨架与配置

**批次**：B0　**依赖**：无　**文件**：`gradle/libs.versions.toml`、`app/build.gradle`、`AndroidManifest.xml`、`core/*`、资源文件

> ⚠️ **v3 重要变更**：本工程**已存在**可用的 Gradle 骨架（AGP 9.2.1 + Gradle 9.4.1 + Java 11 + targetSdk 36 + version catalog）。
> 因此本文件**不再提供「严格照抄」的完整 `build.gradle` 模板** —— 旧版模板是 AGP 8.x 写法，照抄会覆盖并破坏现有配置（评审 P0-2）。
> **B0 的正确做法是：在既有文件上做增量修改**，见 §1。构建配置真源见 `01-foundation.md §1`。

---

### 0. B0 开工前必读：现状盘点

`app/build.gradle` 现状（**保留，不要覆盖**）：

| 配置项 | 现值 | 处置 |
|---|---|---|
| `plugins { alias(libs.plugins.android.application) }` | version catalog 方式 | ✅ 保留 |
| `namespace` / `applicationId` | `com.example.easytap` | ✅ 保留（**唯一真源，禁止改成 autoclicker**） |
| `compileSdk { version = release(36) { minorApiLevel = 1 } }` | AGP 9 块写法 | ✅ 保留（禁止改成 `compileSdk 34`） |
| `minSdk` / `targetSdk` | 24 / 36 | ✅ 保留 |
| `buildTypes { release { optimization { enable false } } }` | AGP 9 块写法 | ✅ 保留结构；**但需按 §1.3 开启混淆** |
| `compileOptions` `VERSION_11` | Java 11 | ✅ 保留 |
| `buildFeatures { viewBinding true }` | 已开启 | ✅ 保留（`01-foundation.md §1` 要求） |
| `testInstrumentationRunner` | 已配置 | ✅ 保留 |

---

### 1. app/build.gradle 与 libs.versions.toml 的增量修改

#### 1.1 `gradle/libs.versions.toml`：新增版本与库别名

在 `[versions]` 段新增：

```toml
recyclerview = "1.3.2"
lifecycle = "2.7.0"
room = "2.6.1"
gson = "2.10.1"
annotation = "1.7.0"
```

将 `[versions]` 中 `material = "1.10.0"` **改为** `material = "1.11.0"`（`06-ui-testing.md §2` 的 Material3 配色属性需要）。

在 `[libraries]` 段新增：

```toml
activity = { group = "androidx.activity", name = "activity", version.ref = "activityVersion" }
recyclerview = { group = "androidx.recyclerview", name = "recyclerview", version.ref = "recyclerview" }
lifecycle-viewmodel = { group = "androidx.lifecycle", name = "lifecycle-viewmodel", version.ref = "lifecycle" }
lifecycle-livedata = { group = "androidx.lifecycle", name = "lifecycle-livedata", version.ref = "lifecycle" }
room-runtime = { group = "androidx.room", name = "room-runtime", version.ref = "room" }
room-compiler = { group = "androidx.room", name = "room-compiler", version.ref = "room" }
gson = { group = "com.google.code.gson", name = "gson", version.ref = "gson" }
annotation = { group = "androidx.annotation", name = "annotation", version.ref = "annotation" }
```

> `activityVersion = "1.8.0"` 沿用现有 `activityKtx` 的版本号：把 `[versions]` 的 `activityKtx = "1.8.0"` 重命名为 `activityVersion = "1.8.0"`，并**删除** `activity-ktx` 库别名。

#### 1.2 `app/build.gradle` dependencies：**移除 2 项、替换 1 项、新增 7 项**

```groovy
dependencies {
    // ✅ 保留
    implementation libs.appcompat
    implementation libs.material              // 1.11.0（§1.1 已升版）
    implementation libs.constraintlayout
    testImplementation libs.junit
    androidTestImplementation libs.ext.junit
    androidTestImplementation libs.espresso.core

    // 🔁 替换：activity-ktx → activity（非 ktx，避免传递引入 kotlin-stdlib，见 01-foundation.md §3.1/§3.2）
    implementation libs.activity

    // ➕ 新增
    implementation libs.recyclerview
    implementation libs.lifecycle.viewmodel
    implementation libs.lifecycle.livedata
    implementation libs.annotation
    implementation libs.room.runtime
    annotationProcessor libs.room.compiler
    implementation libs.gson

    // ❌ 删除以下三行（理由见 01-foundation.md §3.1）
    // implementation libs.activity.ktx        → 传递引入 kotlin-stdlib，违反 H1
    // implementation libs.navigation.fragment → 单页形态无导航需求，死依赖
    // implementation libs.navigation.ui       → 同上
}
```

删除后同步清理 `libs.versions.toml` 中 `activityKtx` / `navigationFragment` / `navigationUi` 三个 `[versions]` 条目与对应 `[libraries]` 别名（保留会产生「未使用别名」噪音）。

#### 1.3 release 混淆：开启并指向正确的规则文件

现状 `optimization { enable false }` 表示 release **不混淆**。但 `02-data-model.md` 用 Gson 序列化 `List<GesturePoint>`，release 必须靠 keep 规则保护字段名（`M06:131` 旧警告成立）。改为：

```groovy
    buildTypes {
        release {
            optimization {
                enable true          // 开启 R8
                // keep 规则位于 app/src/main/keepRules/rules.keep（AGP 9 自动合并，无需 proguardFiles 声明）
            }
        }
    }
```

> ⚠️ **AGP 9 不要写 `minifyEnabled` / `proguardFiles`**：本工程用 `optimization {}` 块；混淆规则文件位置是 `app/src/main/keepRules/rules.keep`，**不是** `proguard-rules.pro`（后者在本工程不存在，写进去规则不生效）。这是旧版 `M06` 的错误之一（评审 P0-2 #3）。
>
> 若开发期需要快速迭代，可保留 `enable false`，但**必须在 release 验收前开启**并跑通 `§6` DoD 的 release 项（评审已把它列为验收缺口）。

#### 1.4 Room schema 导出目录（补 `02-data-model.md §5` 的缺口）

`04:138` 声明了 `exportSchema = true`，必须提供导出目录，否则构建告警且无迁移基线：

```groovy
android {
    defaultConfig {
        // ...既有配置...
        javaCompileOptions {
            annotationProcessorOptions {
                arguments += ["room.schemaLocation": "$projectDir/schemas".toString()]
            }
        }
    }
}
```

导出的 `app/schemas/` 目录**必须提交到 git**（迁移基线依赖它）。

❌ 红线（B0 完成后逐条自查）：不得出现 `kotlin`、`kapt`、`compose`、`build.gradle.kts`、`buildFeatures { dataBinding }`、`minifyEnabled`、`proguardFiles`、`navigation`、`activity-ktx`。

---

### 2. 主题与资源

#### 2.1 主题：需修改现有 themes.xml（不是「继承」一句话）

现状 `app/src/main/res/values/themes.xml`：

- `Theme.EasyTap`（Manifest 实际应用的）parent = `Theme.MaterialComponents.DayNight.DarkActionBar` —— **Material2 + 带 ActionBar + 紫色配色**
- `Base.Theme.EasyTap`（未被引用）parent = `Theme.Material3.DayNight.NoActionBar`
- `colors.xml` 为模板紫色（`purple_500` / `teal_200`）

B0 必须改为：

```xml
<!-- themes.xml：让实际生效的 Theme.EasyTap 成为 Material3 NoActionBar，并删除冗余的 Base.Theme.EasyTap -->
<style name="Theme.EasyTap" parent="Theme.Material3.DayNight.NoActionBar">
    <item name="colorPrimary">@color/color_primary</item>
    <item name="colorPrimaryDark">@color/color_primary_dark</item>
    <item name="colorPrimaryContainer">@color/color_primary_light</item>
    <item name="colorOnPrimary">@color/white</item>
    <item name="colorSuccess">@color/color_state_ok</item>
    <item name="android:colorBackground">@color/color_bg_page</item>
    <!-- T2 edge-to-edge：targetSdk 36 无法退出，须让内容延伸到系统栏下并自行处理 insets（见 §2.4） -->
</style>
```

`colors.xml` 按 `06-ui-testing.md §2` 配色表定义（主色 **`#4F7CFF`**，见决策 6），并删除模板遗留的 `purple_*` / `teal_*`。

> 应用名（`app_name`）**保持 `EasyTap`**（决策 2/5）：`strings.xml` 现有 `<string name="app_name">EasyTap</string>` 无需修改。「自动点击器」「屏幕辅助器」只是功能描述，不得作为项目名或应用名写入任何位置。

#### 2.2 strings.xml 命名前缀

`perm_*`（权限）、`scheme_*`（方案）、`gesture_*`（手势）、`float_*`（悬浮窗）、`rec_*`（录制）、`pick_*`（取点）、`common_*`（通用）。禁止 Java 代码硬编码中文（`01-foundation.md §7`）。

#### 2.3 图标

使用 Material Icons 的 vector drawable（`ic_play_24`、`ic_stop_24`、`ic_record_24`、`ic_settings_24`、`ic_home_24`、`ic_add_24`、`ic_drag_24`、`ic_edit_24`、`ic_close_24`、`ic_collapse_24`），**不引入位图资源**。

#### 2.4 edge-to-edge（T2 强制，B0 就要落地基础设施）

targetSdk 36 下 `windowOptOutEdgeToEdgeEnforcement` 已失效，无法退出。B0 需提供统一工具，避免每个页面重复处理：

```java
/** core/EdgeToEdge.java —— 让 Activity 根布局自动避开系统栏（Java，AndroidX） */
public static void apply(@NonNull Activity act, @NonNull View root) {
    ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
        Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
        v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
        return WindowInsetsCompat.CONSUMED;
    });
}
```

`MainActivity` / `SettingsActivity` 的根布局调用它；**悬浮窗与取点层不用 padding 方案**，改用 `ScreenMetrics.safeAreaInsets()` 参与边界计算（见 `04-api-contracts.md §9`、`M07 §5`、`M08 §3`）。

---

### 3. 基础类（core/）

#### 3.1 `App.java`

```java
public final class App extends Application {
    private static App sApp;
    private final AtomicInteger foregroundCount = new AtomicInteger(0);
    public static App get() { return sApp; }
    /** > 0 视为前台；避免 A→B 跳转时悬浮窗闪烁（M07 §2） */
    public static boolean isForeground();
    @Override public void onCreate() {
        super.onCreate();
        sApp = this;
        registerActivityLifecycleCallbacks(...);   // 维护 foregroundCount
        AppDatabase.init(this);                     // 单例初始化
        TaskCenter.get(this).validateOnStartup();   // 02-data-model.md §8 规则 3：启动校验指针有效性
        if (BuildConfig.DEBUG) enableStrictMode();  // 见 §3.2
    }
}
```

> ⚠️ **必须在 Manifest 注册 `android:name=".core.App"`**（见 §4）。旧版 `M06 §4` 漏了这条，后果是 `App.onCreate()` 永不执行 → 数据库未初始化（首次 DB 访问 NPE）、`foregroundCount` 恒 0 → `isForeground()` 恒 false → 悬浮窗在 App 前台也弹出，R7-1「前台时隐藏悬浮窗」整条失效（评审 P0-7）。

#### 3.2 StrictMode

```java
if (BuildConfig.DEBUG) StrictMode.enableDefaults();
```

`enableDefaults()` 是 **API 1 起的公开方法**（已用 `javap` 实测确认存在于 `android.jar`，非 `@hide`），其默认 ThreadPolicy 含 `detectAll()` + `penaltyLog()`，**已覆盖主线程磁盘读写与网络检测**，满足 `M02 §6` 与 §6 DoD 的验证要求。

可选增强（若还想抓 SQLiteCursor 泄漏、未关闭的 Closeable）：

```java
StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder().detectAll().penaltyLog().build());
```

#### 3.3 `Executors.java`

```java
private static final ExecutorService IO = java.util.concurrent.Executors.newSingleThreadExecutor();
private static final ScheduledExecutorService TIMER = java.util.concurrent.Executors.newScheduledThreadPool(2);
private static final Handler MAIN = new Handler(Looper.getMainLooper());
```

> 类名与 `java.util.concurrent.Executors` 同名，文件内引用 JDK 类**必须写全限定名**（如上），否则编译歧义。

#### 3.4 `ScreenMetrics.java`

按 `04-api-contracts.md §9` 的契约实现，**两组语义必须分开**（评审 P1-15：旧定义与实现手段矛盾，导致悬浮窗吸附边界重复扣减导航栏高度）：

| 方法 | 语义 | 取法 |
|---|---|---|
| `displayWidth(ctx)` / `displayHeight(ctx)` | **含**系统栏的完整屏幕尺寸，用于坐标范围校验（R1-3） | API 30+：`wm.getCurrentWindowMetrics().getBounds()`；API 24–29：`Display.getRealMetrics()` |
| `safeAreaInsets(ctx)` | 返回 status bar / navigation bar 高度，用于悬浮窗吸附与取点层边界 | `WindowInsetsCompat.getInsets(Type.systemBars())`；无 View 时用 `WindowManager` 的 `getMaximumWindowMetrics()` 差值推算 |

- ❌ **禁止 `WindowMetricsCalculator`**（属 `androidx.window:window`，不在依赖白名单，评审 P1-16）。
- 结果做内存缓存，**在 `onConfigurationChanged`（方向/尺寸变化）时失效重算** —— 平板旋转后屏幕宽高互换，缓存不失效会导致坐标校验与吸附边界全错（决策 4）。

#### 3.5 `RotationWatcher.java`（新增，决策 4 / T3）

平板（sw ≥ 600dp）上 `android:screenOrientation="portrait"` 不再生效，用户可随时旋转。R1-5 规定「旋转时取消进行中的录制/播放/取点」。需要一个统一的监听分发点：

```java
/** core/RotationWatcher.java —— 屏幕方向变化监听与分发（进程内单例） */
public final class RotationWatcher {
    public interface OnRotateListener { void onRotated(int newOrientationDeg); }
    public static RotationWatcher get(Context ctx);
    public void register(OnRotateListener l);    // 弱引用持有，避免泄漏 Activity
    public void unregister(OnRotateListener l);
    /** 由 App 的 onConfigurationChanged 驱动；内部比较 orientation 是否真的变了 */
}
```

注册方：`SchemeExecutor`（取消播放）、`TouchRecorder`（取消录制）、`PointPicker`（退出取点并保存/丢弃，见 R13-10）。实现细节见 `04-api-contracts.md §15`。

---

### 4. AndroidManifest.xml 要点

在既有 Manifest（已含 `MainActivity` + LAUNCHER）基础上**增量修改**：

| # | 修改 | 说明 |
|---|---|---|
| 1 | `<application android:name=".core.App" ...>` | **必做**，否则 §3.1 全部失效（评审 P0-7） |
| 2 | 新增 4 项 `uses-permission` | `SYSTEM_ALERT_WINDOW`、`FOREGROUND_SERVICE`、**`FOREGROUND_SERVICE_SPECIAL_USE`**、`POST_NOTIFICATIONS`。完整写法见 `01-foundation.md §2`（缺 `FOREGROUND_SERVICE_SPECIAL_USE` 会在 `startForeground()` 抛 `SecurityException`，评审 P0-5） |
| 3 | 新增 3 个 `<service>` | `AutoClickAccessibilityService`（`exported="true"` + `BIND_ACCESSIBILITY_SERVICE`）、`FloatWindowService`、`RunnerForegroundService`（后两者 `exported="false"` + `foregroundServiceType="specialUse"` + 对应 `<property>`）。写法见 `01-foundation.md §2` |
| 4 | `MainActivity` 加 `android:configChanges` | 见下方 ⚠️ |
| 5 | 保留 `android:screenOrientation="portrait"` | 对**手机**仍有意义（避免无谓旋转）；但**不得依赖它保证竖屏** —— 平板上失效（T3），旋转安全由 §3.5 + R1 保证 |
| 6 | 不声明 `android.permission.INTERNET` | `README.md H6` |
| 7 | 保留既有 `dataExtractionRules` / `fullBackupContent` / 图标 / `supportsRtl` | 模板已有，无需改动 |

⚠️ **`MainActivity` 的 `configChanges`（T1/T3 关键）**：

```xml
<activity android:name=".MainActivity"
          android:exported="true"
          android:screenOrientation="portrait"
          android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout|keyboardHidden"
          android:windowSoftInputMode="adjustResize" ...>
```

必须声明 `configChanges`，否则平板旋转时 Activity **被销毁重建**：编辑区未保存内容丢失、`TaskCenter` 内存缓存重建、正在进行的取点/录制被打断且遮罩可能残留（评审 P2-23 的同类风险）。声明后旋转走 `onConfigurationChanged`，由 §3.5 `RotationWatcher` 统一分发取消逻辑，UI 状态得以保留。

> 注意：`configChanges` 只解决「不重建」，**不解决坐标失效** —— 旋转后屏幕宽高互换，已存坐标可能越界，仍须按 R1-5/R1-6 处理。

#### 4.1 `res/xml/accessibility_service_config.xml`

见 `01-foundation.md §3`（含 `canPerformGestures="true"` 与 `description`，二者缺一即核心功能不可用）。其中 `android:settingsActivity` 必须写 **`com.example.easytap.ui.SettingsActivity`**（包名以 `namespace` 为准，旧文档写的 `autoclicker` 会指向不存在的类，评审 P0-1）。

---

### 5. 混淆规则：写入 `app/src/main/keepRules/rules.keep`

> ⚠️ **文件位置**：本工程用 AGP 9 的 `src/main/keepRules/` 目录（AGP 自动合并该目录下所有 `.keep` 文件传给 R8），**不存在也不需要 `proguard-rules.pro`**。旧版 `M06 §5` 指向错误文件 → 规则完全不生效（评审 P0-2 #3）。

在既有 `rules.keep`（目前仅注释模板）末尾追加：

```
## Room Entity：字段名参与 Gson 序列化与列映射，混淆会导致坐标解析失败
-keep class com.example.easytap.data.db.entity.** { *; }
## 业务 Model：GesturePoint 经 Gson 序列化为 points_json，字段名不可混淆
-keep class com.example.easytap.data.model.** { *; }
## 无障碍服务由系统反射实例化
-keepclassmembers class * extends android.accessibilityservice.AccessibilityService { *; }
```

> 包名必须是 `com.example.easytap`（旧文档写 `autoclicker` → 规则匹配不到任何类，评审 P0-1）。
> `M06` 旧版警告成立且后果严重：**Gson 序列化字段必须 keep**，否则 release 版 `points_json` 字段名被混淆，回放时坐标全部解析为 0，手势打到屏幕左上角。

---

### 6. Definition of Done

- [ ] `./gradlew assembleDebug` 通过，无任何 Kotlin 相关任务
- [ ] `grep -rn "kotlin\|minifyEnabled\|proguardFiles" app/build.gradle gradle/libs.versions.toml` 无输出（传递依赖树中出现 `kotlin-stdlib` 不算违规，见 `01-foundation.md §3.2`）
- [ ] `find app/src -name "*.kt"` 无输出
- [ ] `libs.navigation.*` 与 `libs.activity.ktx` 已从 `app/build.gradle` 与 `libs.versions.toml` 移除
- [ ] `namespace` 与 `applicationId` 均为 `com.example.easytap`，**全项目无 `autoclicker` 字样**
- [ ] 白名单新增依赖（recyclerview / lifecycle / annotation / room / gson）已就位，`./gradlew :app:dependencies` 可解析
- [ ] `app/schemas/` 已生成并提交 git（Room schema 导出）
- [ ] Manifest 含 `android:name=".core.App"`；4 项权限齐全（含 `FOREGROUND_SERVICE_SPECIAL_USE`）；3 个 Service 声明齐全
- [ ] `MainActivity` 含 `configChanges`，旋转不重建 Activity
- [ ] `Theme.EasyTap` parent 为 Material3 NoActionBar；`app_name` = `EasyTap`；主色 = `#4F7CFF`
- [ ] App 冷启动无崩溃，主界面空态正常显示
- [ ] `StrictMode` 开启时无主线程磁盘/网络违规
- [ ] **release 包**安装后 Room 与 Gson 正常工作（验证 `rules.keep` 生效：录制一个含滑动的方案 → 杀进程重启 → 回放坐标正确）
- [ ] **平板实测**：旋转设备后 App 不崩溃、不白屏、Toolbar 未被状态栏遮挡、底部列表未被手势条遮挡（T2 + T3）

### 7. v3 变更（本文件）

| 变更 | 来源 |
|---|---|
| 全文从「严格照抄模板」改为「既有工程增量修改」；新增 §0 现状盘点 | 评审 P0-2 |
| 包名 `autoclicker` → `easytap`（§1.2 注释、§4.1、§5 keep 规则） | 评审 P0-1 + 决策 2 |
| 依赖按 `01-foundation.md §3` 重写：移除 `activity-ktx`/`navigation-*`，新增 room/gson/lifecycle/recyclerview/annotation，material 升 1.11.0 | 评审 P0-4/P0-6 + 决策 3 |
| `minifyEnabled`/`proguardFiles` → `optimization {}`；混淆规则文件改指 `src/main/keepRules/rules.keep` | 评审 P0-2 #2/#3 |
| 新增 §1.4 Room schema 导出配置 | 评审 P1-17 |
| 新增 §2.1 主题具体改法（Material3 + `#4F7CFF` + 删冗余 Base 主题）；`app_name` 明确为 EasyTap | 评审 P3-38 + 决策 2/5/6 |
| 新增 §2.4 edge-to-edge 基础设施（T2） | 评审 P0-3 |
| §3.1 补 `TaskCenter.validateOnStartup()`；§3.4 `ScreenMetrics` 拆分 `displayXxx` / `safeAreaInsets`；删除 `WindowMetricsCalculator` | 评审 P1-15/P1-16 |
| §3.2 澄清 `StrictMode.enableDefaults()` 为公开 API（已实测），纠正评审初稿误判 | 评审 P3-35（撤销条） |
| 新增 §3.5 `RotationWatcher` | 决策 4 |
| §4 补 `android:name=".core.App"`、`FOREGROUND_SERVICE_SPECIAL_USE`、`configChanges` | 评审 P0-5/P0-7 + 决策 4 |
| §6 DoD 补包名、依赖移除、release Gson 验证、平板旋转 4 项 | 评审 P0-1/P0-6 + 决策 4 |

---

## M07 · 悬浮窗

**批次**：B7　**依赖**：B2（权限）、B4（引擎）、B5（录制）、TaskCenter（当前任务）
**文件**：`service/FloatWindowService.java`、`ui/view/FloatPanelView.java`、`ui/view/CollapsedBallView.java`

> ✅ **v2 更新（对齐参考图 1）**：悬浮窗展开态由「横向胶囊」改为**深色圆角信息面板**，
> 承载「当前任务 / 循环次数 / 状态」三项信息 + 「开始 / 停止 / 编辑点 / 录制」四按钮。
> 布局以 `06-ui-testing.md §4` 为最终依据。

---

### 1. 职责

- 退出 App 后提供常驻控制入口：**开始 / 停止 / 编辑点 / 录制 / 收起 / 关闭**，并可直接调节循环次数。
- 展示**当前任务**（TaskCenter）与运行状态。
- 支持展开态（深色面板）⇄ 收起态（圆球）切换、拖动、边缘吸附、闲置降透明度。

---

### 2. 显示/隐藏时机

| 事件 | 动作 |
|---|---|
| 任意 `Activity.onResume()` | `FloatWindowService.hide(ctx)` |
| 任意 `Activity.onStop()` 且 `!App.isForeground()` | 若「悬浮球」开关开 且 有悬浮窗权限 → `show(ctx)` |
| 「悬浮球」开关关闭 | 不 show；已显示则 hide |
| 悬浮窗权限被撤销 | 不 show；每次 show 前校验 `Settings.canDrawOverlays` |
| 录制/取点进行中 | 切为录制中态/不遮挡（取点由 `M08` 自己管理遮罩） |
| 面板点「关闭 ✕」 | 本次隐藏，下次退出 App 再出现（**不等于关闭悬浮球开关**） |

**前台判定**：`App` 中维护 `sForegroundCount`（`ActivityLifecycleCallbacks` 计数），`> 0` 视为前台，避免 A→B 跳转时闪烁。

---

### 3. WindowManager 规格

```java
int type = Build.VERSION.SDK_INT >= 26
        ? LayoutParams.TYPE_APPLICATION_OVERLAY : LayoutParams.TYPE_PHONE;
WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
        WRAP_CONTENT, WRAP_CONTENT, type,
        LayoutParams.FLAG_NOT_FOCUSABLE
            | LayoutParams.FLAG_LAYOUT_NO_LIMITS
            | LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT);
lp.gravity = Gravity.TOP | Gravity.START;
lp.x = savedX; lp.y = savedY;
```

- `show()` 前必判 `Settings.canDrawOverlays(ctx)`，否则 return 并记日志。
- `addView` / `removeView` / `updateViewLayout` 全部 `try-catch(IllegalArgumentException | BadTokenException)`。
- Service 用 `startForeground`（渠道 `easytap_float`，`IMPORTANCE_LOW`）降低被杀概率；
  Android 12+ 后台启动受限时降级为 `startService` 并注释说明。

> ⚠️ **targetSdk 36 必填**：`FloatWindowService` 必须在 Manifest 声明 `android:foregroundServiceType="specialUse"`、对应 `<property>`（subtype `easytap_float`）及 `FOREGROUND_SERVICE_SPECIAL_USE` 权限，否则 `startForeground` 抛 `MissingForegroundServiceTypeException` / `SecurityException`（见 `04-api-contracts.md §14` / `01-foundation.md §2`）。

---

### 4. 展开态：深色信息面板（对齐参考图 1）

#### 4.1 布局与内容

| 行 | 左（标签，12sp `#99FFFFFF`，宽 64dp） | 右（值，14sp `#FFFFFF`） |
|---|---|---|
| 当前任务 | 「当前任务」 | `TaskCenter.current().name`；无任务 → 灰「未选择」 |
| 循环次数 | 「循环次数」 | `[-] N [+]`，直接改当前任务 `repeatCount` 并即时持久化；`INFINITE` → 灰「无限」且禁用 |
| 状态 | 「状态」 | 待机（灰）/ `运行中 · 第 3 轮`（绿）/ 录制中（红） |

- 按钮区四等分：**开始**（主色实心）/ **停止**（危险色，非运行时置灰）/ **编辑点**（描边）/ **录制**（描边，录制中置灰）。
- 底部右端：`⤢ 收起`、`✕ 关闭` 两个 24dp 图标按钮。

#### 4.2 按钮行为

| 按钮 | 行为 | 不可用时的处理 |
|---|---|---|
| 开始 | `SchemeExecutor.start(ctx, TaskCenter.currentId())` | 无当前任务 → Toast「请先载入方案」；权限未就绪 → Toast「请先开启无障碍服务」；录制中 → Toast「请先结束录制」 |
| 停止 | `SchemeExecutor.stop()` | 非运行时置灰不可点 |
| 编辑点 | `PointPicker.start(ctx, 当前任务事件, cb)`（`M08`） | 无当前任务 → Toast |
| 录制 | `TouchRecorder.start(ctx, cb)`；成功后 `FloatWindowService.showRecordingState(ctx)` 切红色脉冲圆点 | 无当前任务 / 无悬浮窗权限 / 播放中 / 取点中 → Toast 对应原因 |
| 收起 ⤢ | 切为收起态圆球 | - |
| 关闭 ✕ | 隐藏本次悬浮窗 | - |

- 执行开始/停止后**保持面板展开**（便于观察状态），由「8 秒无操作自动收起」接管。

#### 4.3 状态同步

在 `FloatWindowService` 中注册 `SchemeExecutor.setStateListener()`：
- `running == true` → 开始按钮置灰、停止按钮高亮、状态行显示 `运行中 · 第 N 轮`
- `running == false` → 状态行回「待机」
- 录制中 → `setRecording(true)`：开始/录制置灰、停止高亮（`04-api-contracts.md §8`）
- 同时监听 `TaskCenter` 变化 → 刷新「当前任务」与「循环次数」

---

### 5. 收起态（CollapsedBallView）

- 直径 **44dp** 圆形，背景 `#E61F2126`，主色 1dp 描边，居中图标（待机 ▶ / 录制 ● 红）。
- **可拖动**：`ACTION_MOVE` 更新 `lp.x/y` + `updateViewLayout`；位移 > 8dp 视为拖动，抬起不触发点击。
- **松手吸附**：中心点靠左 → `lp.x = 8dp`；靠右 → `lp.x = screenW - w - 8dp`；`ValueAnimator` 200ms 回弹；`lp.y` 夹在 `[statusBarH, screenH - h - navBarH]`。
- **闲置降透明**：3 秒无交互 → `alpha = 0.55`；点击/拖动 → `1.0`。
- 位置与展开/收起态写入 `SharedPreferences`。

---

### 6. 录制中态

- 悬浮窗替换为 **44dp 红色脉冲圆点**（`ValueAnimator` 1.2s：`scale` 1.0↔1.15，`alpha` 1.0↔0.6）。
- 点击 → `TouchRecorder.stop()` → 恢复收起态。

---

### 7. 边界情况

| 情况 | 处理 |
|---|---|
| 权限被撤销后调用 show | 直接 return，记日志 |
| `addView` 抛 `BadTokenException` | catch 后重试一次，仍失败则放弃 |
| 当前任务被删除 | 「当前任务」显示「未选择」，开始按钮点击提示「请先载入方案」 |
| 屏幕旋转 | 重新计算边界并吸附（用 `ScreenMetrics.safeAreaInsets()`）；进行中的录制/播放由 `RotationWatcher` 取消（R1-5），本模块仅重算边界与 insets |
| App 进程被杀 | 悬浮窗随 Service 消失（不做拉活） |
| 面板与 `M08` 取点遮罩同时存在 | **互斥**：进入取点前先 hide 悬浮窗，取点结束后再 show |

---

### 8. Definition of Done

- [ ] 退出 App 显示、回前台隐藏、再退出再显示，无闪烁
- [ ] 展开态为深色面板，正确显示当前任务名 / 循环次数 / 状态
- [ ] 循环次数 `[−][+]` 修改即时生效并持久化
- [ ] 开始 / 停止 / 编辑点 / 录制 四个按钮行为正确且有不可用态处理
- [ ] 收起态可拖动、吸附边缘、位置持久化
- [ ] 录制中态为红色脉冲圆点，点击可结束
- [ ] 运行状态实时反映到状态行与按钮可用性
- [ ] 权限缺失时不显示且不崩溃
- [ ] 无 Kotlin；所有 `WindowManager` 操作有异常保护
- [ ] 悬浮窗自身不拦截下层 App 触摸（录制/取点期间除外）

---

## M08 · 全屏取点

**批次**：B6b（紧接 B6）　**依赖**：B2（悬浮窗权限）、B1（数据）、04-api-contracts.md/TaskCenter
**文件**：`record/PointPickerOverlay.java`、`record/PointPicker.java`、`ui/view/PointMarkerView.java`

> 📌 **来源**：用户参考图 2 中的「全屏添加 / 编辑点击点」按钮。这是本项目**最核心的坐标录入方式**，
> 比"手填坐标"高效得多，取代了原 `M04` 中"取当前坐标不实现"的设定。

---

### 1. 功能定义

进入一个**覆盖全屏的半透明取点层**，用户在目标应用界面上**直接点哪里就录哪里**：
- 单击 → 在该位置添加一个点（类型由顶部 Chip 决定：点击 / 长按 / 滑动）
- 已有点的标记可**拖动微调**、**长按删除**
- 完成后点集保存回**当前任务（`TaskCenter.currentId()`）**的方案

#### 1.1 为什么用 Overlay 而不是透明 Activity

透明 Activity 位于本 App 任务栈内，下层显示的是**本 App 自己的页面**，用户看不到目标 App 的按钮位置，无法取点。
因此必须：

1. 调用 `moveTaskToBack(true)`（或 `startActivity(Intent.ACTION_MAIN + CATEGORY_HOME)`）把本 App 退到后台；
2. 用 `WindowManager` 添加全屏 Overlay，浮在**目标 App 之上**，用户即可对照真实界面取点。

> ⚠️ 因此该能力依赖 **P2 悬浮窗权限**（见 `01-foundation.md`）。

---

### 2. 进入流程

```
点击「全屏添加 / 编辑点击点」
  ↓
① 校验：PermissionCenter.canDrawOverlays()
     否 → Snackbar「请先授予悬浮窗权限」+ 跳设置页，终止
  ↓
② 校验：TaskCenter.current() != null
     否 → Toast「请先新建或载入一个方案」，终止
  ↓
②′ 校验：SchemeRepository.checkScreenMatch(schemeId)（R1-6 方向校验）
     MISMATCH_* → Toast「方案坐标与当前屏幕不匹配」，终止
  ↓
③ 校验：当前未在播放 / 未在录制
     是 → 先停止并 Toast，终止
  ↓
④ 保存当前快照：existing = currentScheme.events（用于渲染已有标记 + 撤销）
  ↓
⑤ Activity.moveTaskToBack(true)
  ↓
⑥ PointPicker.start(ctx, existing, cb) → addView 全屏 Overlay
```

### 3. Overlay 规格

```java
WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
        MATCH_PARENT, MATCH_PARENT,
        Build.VERSION.SDK_INT >= 26 ? TYPE_APPLICATION_OVERLAY : TYPE_PHONE,
        FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_IN_SCREEN | FLAG_FULLSCREEN,
        PixelFormat.TRANSPARENT);
```

| 层次 | 内容 | 背景 |
|---|---|---|
| L1 遮罩 | 全屏 `View`，`#4D000000`（30% 黑） | 消费触摸用于取点 |
| L2 标记 | `PointMarkerView`，绘制已有点序号圆点（32dp） | 透明 |
| L3 准星 | 跟随最后一次触摸的十字准星（可选，1dp 主色线） | 透明 |
| L4 顶部条 | 高 48dp，`#CC1F2126`，含「● 取点模式 · 已添加 N 个点」+「撤销」「取消」「完成」 | 不透明 |
| L5 类型 Chip | 顶部条下方居中：`[点击][长按][滑动]`，单选，默认「点击」 | 半透明胶囊 |

- **顶部条与 Chip 区域不参与取点**：`onTouch` 时若 `y < 操作条高度 + chip 高度 + 8dp` 且命中控件，则交给控件处理，不新增点。
- 返回键 / 手势返回：Overlay 不接收，需用户点「完成」；因此**必须**在顶部条提供「完成」。

---

### 4. 触摸处理

```java
@Override public boolean onTouchEvent(MotionEvent ev) {
    if (hitTopBar(ev)) return false;             // 交给顶部条
    switch (ev.getActionMasked()) {
        case ACTION_DOWN:
            downX = ev.getRawX(); downY = ev.getRawY(); downT = now();
            hitIndex = findMarkAt(downX, downY); // 命中已有标记 → 进入拖动模式
            break;
        case ACTION_MOVE:
            if (hitIndex >= 0) moveMark(hitIndex, ev.getRawX(), ev.getRawY()); // 拖动微调
            updateCrosshair(ev.getRawX(), ev.getRawY());
            break;
        case ACTION_UP:
            if (hitIndex >= 0) {                 // 是拖动，不是新增
                if (dist(down, up) < 8) showMarkMenu(hitIndex);   // 原地轻点 = 弹出菜单
                commitMove(hitIndex);
                hitIndex = -1; break;
            }
            if (dist(down, up) > 16) {           // 拖动了一段 → 按当前类型生成
                addPointByType(downX, downY, up.x, up.y, upT - downT);
            } else {                              // 轻点 → 单点
                addPointByType(up.x, up.y, up.x, up.y, 0);
            }
            break;
    }
    return true;
}
```

#### 4.1 类型与生成结果

| Chip | 触发方式 | 生成 `GestureEvent` |
|---|---|---|
| 点击 | 轻点（位移 < 16px） | `CLICK`，points = [该点]，`durationMs = 80` |
| 长按 | 轻点 | `LONG_PRESS`，points = [该点]，`durationMs = 1000` |
| 滑动 | 按下→拖动→抬起（位移 ≥ 16px） | `SWIPE`，points = [起点, 终点]，`durationMs = clamp(实际时长, 50, 10000)` |
| 滑动 | 轻点 | 忽略 + 顶部条提示「滑动请按住并拖动」 |

- 新增点的默认参数（与 `M03` 一致）：`repeatCount = 1`，`delaySeconds = 0`（首个）或 `round((now - lastAddTime)/1000, 1)`（后续，**保留真实操作节奏**），`intervalSeconds = 0`。
- 坐标超出屏幕 → 不新增 + 顶部条闪烁提示。

#### 4.2 标记交互

| 操作 | 行为 |
|---|---|
| 拖动标记 | 实时更新坐标；松手写回事件 points[0]（SWIPE 拖动时整体平移起点与终点） |
| 轻点标记 | 弹出小菜单：修改类型 / 修改次数与延迟 / 删除 |
| 长按标记（>500ms） | 直接弹「删除此点？」确认 |
| 「撤销」 | 移除最后新增/最后修改的一次操作（最多回退到进入时的快照） |

---

### 5. 退出与保存

```
点击「完成」
  ↓
① removeView（try-catch 防 IllegalArgumentException）
  ↓
② 归一化：所有点坐标保留 1 位小数；按添加顺序赋 orderIndex（0..n-1）
  ↓
③ cb.onFinished(events) → TaskCenter.currentId()
     → SchemeRepository.saveEvents(schemeId, events)（io 线程）
  ↓
④ 把 App 拉回前台：Intent(ACTION_MAIN + CATEGORY_LAUNCHER, SINGLE_TOP) 
     —— 固定行为（`M05 §3.7`：取点完成拉回前台为固定行为，不可配）
  ↓
⑤ 主界面刷新列表副文案「循环 N 次 · M 个点」
```

- **异常兜底**：`onDestroy` / Activity 被杀 / 权限被回收时必须 `removeView`，否则遮罩卡死屏幕。
- 若用户进入后 **2 分钟无操作**，自动按「完成」处理并在顶部条显示倒计时（防遮罩永久残留）。

---

### 6. 对外接口（契约）

```java
public final class PointPicker {
    public interface PickerCallback {
        void onPointCountChanged(int count);
        void onFinished(List<GestureEvent> events);
        void onCancelled();
    }

    /** 进入取点模式；返回 false 表示权限/前置条件不满足 */
    public static boolean start(Context ctx, List<GestureEvent> existing, PickerCallback cb);

    public static void stop();          // 等同点击「完成」：保存并移除遮罩
    public static void cancel();        // v3 新增：放弃本次取点，移除遮罩，回调 onCancelled()
    public static boolean isPicking();
}
```

---

### 7. 与「录制」的区别（AI 必须分清）

| 维度 | 全屏取点（本模块） | 录制（M03） |
|---|---|---|
| 场景 | 用户**慢慢挑**要点的位置，逐个摆点 | 用户**真实操作一遍**，系统照抄 |
| 是否产生真实副作用 | 否（遮罩吃掉触摸） | 否 |
| 产物 | 用户显式摆放的点，节奏靠自动 delay 计算 | 真实轨迹，含滑动路径与真实节奏 |
| 典型用途 | 「我要点这 3 个固定按钮」 | 「我要重复刚才那一串滑动」 |
| 入口 | 主界面「全屏添加/编辑点击点」、悬浮窗「编辑点」 | 主界面「录制手势」、悬浮窗「录制」 |

---

#### 7.1 边界情况

| 情况 | 处理 |
|---|---|
| 进入取点时无当前任务 / 无悬浮窗权限 | 终止并提示，不进入遮罩 |
| 取点中权限被回收 / 进程被杀 / 2 分钟无操作 | **必须** `removeView`，遮罩不残留（防卡死） |
| 坐标超出屏幕 | 不新增点 + 顶部条闪烁提示 |
| 与录制层（`M03`）同时出现 | 互斥：取点优先，录制应已结束 |
| 屏幕旋转 | `RotationWatcher` → `cancel()`（丢弃不保存）+ 移除遮罩（R13-10 / `04-api-contracts.md §12`） |

### 8. Definition of Done

- [ ] 点击按钮后 App 退到后台，屏幕出现半透明遮罩与顶部操作条
- [ ] 轻点屏幕 → 新增一个「点击」点并显示序号标记
- [ ] 切换「滑动」后按住拖动 → 生成 SWIPE（起点+终点）
- [ ] 已有标记可拖动微调，坐标写回事件
- [ ] 长按标记可删除；「撤销」可回退
- [ ] 「完成」后遮罩必定移除，方案事件数与主界面副文案同步更新
- [ ] 权限缺失时不进入且提示；任意异常路径下遮罩不会残留
- [ ] 后续点的 `delaySeconds` 反映真实操作间隔（保留 1 位小数）
- [ ] 纯 Java，无 Kotlin；`WindowManager` 全部操作有异常保护

---