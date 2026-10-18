# 04 · 模块间接口契约（Contract）

> 本文件定义各模块对外暴露的方法签名。**这是模块之间的"法律"**：
> - 签名（方法名 / 参数 / 返回值）不得擅自变更；
> - 若确需变更，必须**先改本文件**，再改代码，并在回复中说明。
> - 所有跨模块调用只能通过这些接口，禁止直接访问对方内部字段。

---

## 1. `permission.PermissionCenter`（单例）

```java
public final class PermissionCenter {
    public static PermissionCenter get(Context ctx);

    /** 重新检测全部权限，刷新内部 LiveData；在 Activity.onResume() 中调用 */
    public void refresh();

    /** 当前状态（LiveData，供 UI 观察） */
    public LiveData<PermissionState> state();

    /** 同步获取当前状态快照 */
    public PermissionState current();

    /** 无障碍开关是否打开（Settings.Secure） */
    public static boolean isAccessibilitySwitchOn(Context ctx);

    /** 悬浮窗权限 */
    public static boolean canDrawOverlays(Context ctx);

    /** 引导用户跳转系统设置页；返回 false 表示无可用页面 */
    public boolean gotoAccessibilitySettings(Context ctx);
    public boolean gotoOverlaySettings(Context ctx);
    public boolean requestNotificationPermission(Activity act, int reqCode);
}
```

---

## 2. `service.AutoClickAccessibilityService`

```java
public final class AutoClickAccessibilityService extends AccessibilityService {
    /** 服务实例是否已绑定（静态标志，onServiceConnected 置 true，onDestroy/onUnbind 置 false） */
    public static boolean isConnected();
    public static AutoClickAccessibilityService instance(); // 可能为 null

    /**
     * 注册「服务断开」回调（v3 新增，解决 B3→B4 批次依赖倒置，见 M01 抬头说明 / 评审 P1-13）。
     * 由 SchemeExecutor 在 B4 阶段注册；传 null 注销。回调在主线程执行。
     * ⚠️ 本类禁止 import SchemeExecutor —— 依赖方向必须是「引擎注册进来」，不是「服务调出去」。
     */
    public static void setOnDisconnectListener(@Nullable Runnable l);

    @Override public void onServiceConnected();
    @Override public void onAccessibilityEvent(AccessibilityEvent event); // 空实现，仅判活
    @Override public void onInterrupt();

    /**
     * 注入一个手势（必须在主线程调用）。
     * @param desc   手势描述
     * @param cb     完成回调（可能为 null）；回调在传入的 handler 线程，默认主线程
     * @return false 表示服务未就绪 / 参数非法，调用方应视为失败
     */
    public boolean dispatch(GestureDescription desc,
                            AccessibilityService.GestureResultCallback cb,
                            Handler handler);
}
```

---

## 3. `engine.GestureBuilder`（业务模型 → 系统对象）

```java
public final class GestureBuilder {
    /** 单事件 → GestureDescription（不含循环与延迟，仅描述"一次手势"） */
    public static GestureDescription build(GestureEvent event);

    /** 单事件 → GestureDescription（按屏幕缩放，预留） */
    public static GestureDescription build(GestureEvent event, float scaleX, float scaleY);
}
```

**构造规则（实现时必须遵守）：**

| 类型 | Path 构造 | startTime | duration |
|---|---|---|---|
| CLICK | `moveTo(x,y); lineTo(x,y)` | 0 | `event.durationMs`（默认 80） |
| LONG_PRESS | `moveTo(x,y); lineTo(x,y)` | 0 | `event.durationMs`（默认 1000） |
| SWIPE（1 点） | 同上（退化） | 0 | `durationMs` |
| SWIPE（n 点） | `moveTo(p0)` → 依次 `lineTo(p1..pn-1)` | 0 | `durationMs` |

> 若 `points` 为空 → 抛出 `IllegalArgumentException`，由调用方在 R6 前置校验阶段拦截。

**`durationMs` 裁剪（v3 新增，评审 P2-25）**：R2 的「UI 拦截」不足以兜底 —— 从 DB 读出的旧数据、`replaceEvents` 批量写入、`M08` 生成的事件都可能带越界值。因此实行**双层防护**：

```java
long d = Math.max(1, Math.min(event.durationMs, R2 对应类型的上限));
if (d != event.durationMs) LogX.w(TAG, "durationMs clamped: " + event.durationMs + " -> " + d);
```

- 下限固定为 **1**：`StrokeDescription` 要求 duration > 0，传 0 会抛 `IllegalArgumentException`。
- 上限按 R2 分类型取：CLICK 1000 / LONG_PRESS 5000 / SWIPE 10000。
- `M02 §2.1` 的构造代码必须包含该裁剪，不得直接用 `event.durationMs`。

---

## 4. `engine.GestureEngine`（单事件执行器）

```java
public final class GestureEngine {
    public interface Callback {
        void onEventStart(int index, GestureEvent event);
        void onEventProgress(int index, int done, int total); // done: 已完成次数
        void onEventFinish(int index, GestureEvent event);
        void onError(int index, String reason);
    }

    /** 执行单个事件（含 repeatCount 与 intervalSeconds），回调驱动、串行、不阻塞主线程（延迟/间隔走 Executors.timer，派发在主线程） */
    public void run(GestureEvent event, int index, Callback cb, Runnable onComplete);

    /** 请求中止（不中断系统已派发的手势，仅阻止后续派发） */
    public void cancel();
}
```

---

## 5. `engine.SchemeExecutor`（方案执行器，进程内单例）

```java
public final class SchemeExecutor {
    public static SchemeExecutor get();

    /** 当前运行状态（LiveData） */
    public LiveData<RunnerState> state();

    /**
     * 启动某方案。
     * @return true = **已受理**（进入异步加载与校验），false = 同步阶段即被拒绝（权限未就绪 / 正在录制或取点中）
     *
     * ⚠️ v3 语义修正（评审 P1-14）：返回 true **不代表已开始执行**。
     * R6 的五项校验分两批：同步（权限、未在录制/取点中）在本方法内完成；
     * 异步（方案非空、坐标在当前屏幕范围内、repeatCount 合法）在 Executors.io() 加载方案后完成。
     * **最终成败一律以 state() 的 RunnerState 为准**：
     *   - running=true  → 已通过全部校验，首轮已开始（此时才允许弹「开始执行」Toast，见 06-ui-testing.md §7）
     *   - running=false + hint 非空 → 校验失败，hint 即失败原因
     */
    public boolean start(Context ctx, long schemeId);

    /** 停止（见 R5-4 停止语义） */
    public void stop();

    public boolean isRunning();

    /** 注册状态变更时刷新通知/悬浮窗的钩子（由 UI 层注入，可为 null） */
    public void setStateListener(StateListener l);
    public interface StateListener { void onChanged(RunnerState s); }

    /**
     * v3 新增（评审 P2-29）：注册「因外部原因被取消」的回调，用于向用户解释为何中断。
     * reason 取值见 R1-5（旋转）、R5-5（被新方案抢占）、M01（服务断开）。
     */
    public void setCancelListener(CancelListener l);
    public interface CancelListener { void onCancelled(String reason); }
}
```

### 5.1 `data.model.RunnerState`（v3 新增独立契约，评审 P2-26）

> 旧版 `RunnerState` 只在 `02-data-model.md §7` 有字段定义，无构造方式；而 `M02` 多处需要创建它，
> 6 个同类型字段的全参构造极易错位（编译器不报错）。故在此固化创建方式。

```java
public final class RunnerState {
    public final boolean running;
    public final long runningSchemeId;    // 0 = 无
    public final int currentRound;        // 1-based；未运行 = 0
    public final int currentEventIndex;   // 0-based；未运行 = -1
    public final int totalEvents;         // 本轮事件总数，用于 hint 与进度展示
    public final String hint;             // 展示文案，如 "第 3 轮 · 事件 2/5"

    public static RunnerState idle();
    public static RunnerState running(long schemeId, int round, int eventIndex, int totalEvents, String hint);
    public RunnerState withRound(int round, String hint);
    public RunnerState withEventIndex(int index, String hint);
    public RunnerState withHint(String hint);
    public RunnerState stopped(String hint);
}
```

**使用约定：**
- 一律通过静态工厂与 `withXxx` 派生，**禁止在 `M02` 中直接 `new RunnerState(...)`**。
- `stopped(hint)` 保留 hint 供 UI 展示失败原因（如「存在超出屏幕的坐标」），不要清成空串。
- LiveData 跨线程更新用 `postValue`；`M02 §4.4` 要求 500ms 内刷新（R5-4）。

---

## 6. `record.TouchRecorder` + `record.GestureRecognizer`

```java
public final class TouchRecorder {
    public interface RecordCallback {
        void onGestureCountChanged(int count);   // 已录制手势数
        void onFinished(List<GestureEvent> events);
    }

    /** 开始录制：显示 CaptureOverlay 并接管触摸 */
    public boolean start(Context ctx, RecordCallback cb);

    /** 结束录制并回调结果 */
    public void stop();

    public boolean isRecording();
}
```

```java
public final class GestureRecognizer {
    /** 原始点序列 → 单个 GestureEvent（按 R3 判定类型、抽稀、裁剪时长） */
    public static GestureEvent recognize(List<RawPoint> raw, long startAt, long endAt);

    public static final class RawPoint {
        public final float x, y; public final long tMs;
    }
}
```

---

## 7. `data.repo.SchemeRepository`

```java
public final class SchemeRepository {
    public static SchemeRepository get(Context ctx);

    public LiveData<List<Scheme>> observeSchemes();   // Room 直接返回，含 events
    public List<Scheme> loadSchemesSync();            // 仅后台线程调用
    public Scheme loadScheme(long id);                // 仅后台线程调用

    /**
     * 创建方案。v3（决策 4）：内部自动以当前屏幕状态写入
     * recordedOrientation / recordedWidth / recordedHeight（取 ScreenMetrics.orientation/displayWidth/displayHeight），
     * 调用方无需传参。
     */
    public long createScheme(String name);

    public void renameScheme(long id, String name);

    /** 删除方案。v3：内部必须级联调用 TaskCenter.clear() 当且仅当被删方案是当前任务（02-data-model.md §8 规则 2） */
    public void deleteScheme(long id);

    /**
     * 全量覆盖 + orderIndex 重排（0..n-1 连续）。
     * v3（决策 4）：调用方须先经 checkScreenMatch() 判定为 MATCH/UNKNOWN 再调用；
     * 本方法内部再断言一次，不匹配时抛 IllegalStateException 作为最后防线（正常路径不应触达）。
     */
    public void saveEvents(long schemeId, List<GestureEvent> events);

    /**
     * 追加（录制 / 取点用），从 max(orderIndex)+1 开始。
     * v3：同 saveEvents，调用前须先 checkScreenMatch()。
     */
    public void appendEvents(long schemeId, List<GestureEvent> events);

    public void updateSchemeConfig(long id, RepeatMode mode, int count, float loopIntervalSec);
    public void touchLastRunAt(long id);

    /**
     * @deprecated 录制追加目标已统一为 TaskCenter.current()（当前任务），本方法不再用于录制，
     * 仅保留供历史排序参考。v2 起废弃，见 README.md D-5。
     */
    public Scheme lastUsedScheme();
}
```

> **线程约定**：所有 `loadXxxSync` / 写操作必须在 `Executors.io()` 线程池执行；`observeSchemes()` 为 Room LiveData，自动异步。

**方向校验（v3 新增，决策 4）：**

`saveEvents` / `appendEvents` 的方向校验**不应以异常形式暴露给 UI** —— UI 需要在用户操作前就能判断可否进入。因此提供独立的只读判定方法：

```java
    /** v3 新增（决策 4）：屏幕环境匹配结果 */
    public enum ScreenMatch {
        MATCH,               // 可写入 / 可播放
        MISMATCH_ORIENTATION,// 方向不同（如方案竖屏录入、当前横屏）
        MISMATCH_SIZE,       // 方向相同但分辨率不同（如换了设备、进入多窗口）
        UNKNOWN              // 方案 recorded_* 为 0（历史数据），无法判定 → 按 MATCH 处理但记 w 日志
    }

    /**
     * 判断当前屏幕是否与方案的录入环境匹配。只读，可在主线程调用（不查库，读内存缓存的方案头信息）。
     * 各调用方按返回值取 strings.xml 中对应文案提示，不在此处返回文案。
     */
    public ScreenMatch checkScreenMatch(long schemeId);
```

调用时机与处理：

| 调用方 | 时机 | `MATCH`/`UNKNOWN` | `MISMATCH_*` |
|---|---|---|---|
| `M08 §2` | 进入取点前（步骤②之后） | 正常进入 | 不进入，Toast 对应文案 |
| `M03 §5` | 录制 `onFinished` 追加前 | 正常追加 | 丢弃录制结果，Toast 对应文案 |
| `M02 §4.2` | R6 前置校验 | 正常播放 | `RunnerState.stopped(文案)`，拒绝播放（`03-domain-rules.md R1-6`） |
| `M04 §2.3` | 点「保存」前 | 正常保存 | 拦截，Snackbar 对应文案 |

> ⚠️ **不做坐标自动缩放/换算**（R1-2）：换算会让「点同一个按钮」在不同分辨率下落到不同控件上，静默错误比直接拒绝更危险。
> `UNKNOWN` 按匹配放行是为了兼容新增列之前的历史方案，避免老数据不可用；同时记 `LogX.w` 便于排查。

---

## 8. `service.FloatWindowService` / `ui.view.FloatPanelView` / `ui.view.CollapsedBallView`

> 形态：悬浮窗 = 收起态圆球（`CollapsedBallView`）+ 展开态深色信息面板（`FloatPanelView`）。
> 旧版 `FloatingBallView`（横向胶囊）及其 `onPlay / onOpenMain` 已废弃，见 `README.md D-2/D-3`。
>
> ⚠️ **v3 变更（决策 1）**：悬浮窗**恢复「录制手势」能力**。
> v2 曾以「面板无录制按钮」为由移除该入口（D-3 的 `onRecord`、D-14「悬浮窗不直接发起录制」），
> v3 按用户要求恢复 —— **D-3 中的 `onRecord` 与 D-14 两项在 v3 被反转**，详见 `README.md §1.1`。
> `onPlay` / `onOpenMain` 仍保持废弃（播放目标已改为 `TaskCenter.currentId()`，主界面为单页无需跳转）。

```java
public final class FloatWindowService extends Service {
    public static void show(Context ctx);
    public static void hide(Context ctx);
    public static boolean isShowing();
    /**
     * 以 specialUse 前台服务保活（见 §14）。
     * ⚠️ targetSdk 36 必须声明 foregroundServiceType="specialUse" 且必须持有
     * FOREGROUND_SERVICE_SPECIAL_USE 权限（01-foundation.md §1 P3b），否则抛异常。
     * Android 12+ 后台启动受限时须 try-catch ForegroundServiceStartNotAllowedException 并降级（01-foundation.md §7）。
     */
    public static void startForegroundSelf(Context ctx);

    /** v3 新增（决策 1）：切换为「录制中态」红色脉冲圆点；由 TouchRecorder.start() 成功后调用 */
    public static void showRecordingState(Context ctx);
    /** v3 新增：退出录制中态，恢复为收起态圆球或展开面板（按 panelCollapsed() 决定） */
    public static void exitRecordingState(Context ctx);
}

public final class FloatPanelView {
    public interface ActionListener {
        void onStart();      // 开始播放当前任务：SchemeExecutor.start(ctx, TaskCenter.currentId())
        void onStop();       // 停止播放
        void onRecord();     // v3 恢复（决策 1）：发起手势录制，走 M03 流程，结果追加到当前任务
        void onEditPoints(); // 进入 M08 全屏取点（编辑当前任务）
        void onCollapse();   // 收起为圆球
        void onClose();      // 隐藏本次悬浮窗（不影响悬浮球开关）
    }
    public void setActionListener(ActionListener l);
    public void setRunning(boolean running);    // 运行时置灰开始、高亮停止
    public void setRecording(boolean recording);// v3 新增：录制中置灰开始/录制、高亮停止
    public void setCollapsed(boolean collapsed);
}
```

**「录制」按钮行为约束（决策 1 落地细则）：**

| 项 | 规定 |
|---|---|
| 可用条件 | 有当前任务（`currentId() != 0`）+ `canRecord()`（悬浮窗权限）+ 未在播放 + 未在取点中 |
| 不可用时 | 按钮置灰，点击 Toast 对应原因（文案见 `06-ui-testing.md §7`） |
| 点击后 | 调用 `TouchRecorder.start(ctx, cb)`；成功 → `FloatWindowService.showRecordingState(ctx)` 切红色脉冲圆点 |
| 录制中点击圆点 | `TouchRecorder.stop()` → `exitRecordingState(ctx)`（`M07 §6`） |
| 与「开始」互斥 | 录制中「开始」置灰；播放中「录制」置灰（R8-1 / R6「未在录制中」） |
| 与取点互斥 | 取点中「录制」置灰（R13-9 / R6「未在取点中」） |
| 屏幕旋转 | 录制中旋转 → 取消录制并丢弃未提交数据，Toast 说明（R1-5，决策 4） |

---

## 9. `core.Executors` / `core.LogX` / `core.ScreenMetrics`

```java
public final class Executors {
    public static ExecutorService io();       // 单线程串行，DB 操作
    public static ScheduledExecutorService timer(); // 定时（延迟/间隔）
    public static Handler main();             // 主线程 Handler
}

public final class LogX {
    public static void d(String tag, String msg);
    public static void i(String tag, String msg);
    public static void w(String tag, String msg);
    public static void e(String tag, String msg, Throwable t);
    // 内部：BuildConfig.DEBUG 控制输出；release 仅保留 w/e
}

public final class ScreenMetrics {
    /**
     * v3 重写（评审 P1-15）。旧契约 height() 注释「不含导航栏的可视高度」，但 M06 §3.4 规定用
     * getRealMetrics()/getCurrentWindowMetrics() 取值 —— 这两个 API 返回的都是**含**系统栏的完整边界，
     * 而 M07 §5 的吸附公式又写 [statusBarH, screenH - h - navBarH]，等于把导航栏高度多扣一次。
     * v3 拆成两组语义明确的方法，调用方按需取用，不再靠注释约定。
     */

    /** 完整屏幕宽（含状态栏/导航栏），用于坐标范围校验 R1-3、inScreen() */
    public static int displayWidth(Context ctx);
    /** 完整屏幕高（含状态栏/导航栏），同上 */
    public static int displayHeight(Context ctx);

    /**
     * 系统栏 insets，用于悬浮窗吸附边界（M07 §5）、取点层顶部条避让（M08 §3）、Activity edge-to-edge（M06 §2.4）。
     * @return int[4] = {statusBarTop, navBarBottom, left, right}，单位 px；取不到时全 0（不抛异常）
     */
    public static int[] safeAreaInsets(Context ctx);

    /** 坐标是否在完整屏幕范围内（R1-3）；用 displayWidth/displayHeight 判定 */
    public static boolean inScreen(Context ctx, float x, float y);

    /**
     * v3 新增（决策 4）：当前屏幕方向。
     * @return Configuration.ORIENTATION_PORTRAIT / ORIENTATION_LANDSCAPE / ORIENTATION_UNDEFINED
     */
    public static int orientation(Context ctx);
}
```

> ⚠️ **实现约束**：
> - API 30+ 用 `WindowManager.getCurrentWindowMetrics().getBounds()`；API 24–29 用 `Display.getRealMetrics()`。
> - ❌ **禁止 `WindowMetricsCalculator`**（属 `androidx.window:window`，不在 `01-foundation.md §3` 白名单，引入即违反 `README.md §3.2`，评审 P1-16）。
> - insets 用 `WindowInsetsCompat.getInsets(Type.systemBars())`（AndroidX，Java 可调用）；无 View 上下文时用 `getMaximumWindowMetrics()` 与实际窗口差值推算。
> - 结果内存缓存，**必须在 `onConfigurationChanged`（方向/尺寸变化）时失效重算** —— 平板旋转后宽高互换，缓存不失效会导致坐标校验与吸附边界全错（决策 4）。

### 9.1 坐标与屏幕方向的绑定（v3 新增，决策 4 的关键设计）

**为什么需要**：平板可自由旋转（targetSdk 36 下 `screenOrientation` 在 sw ≥ 600dp 设备失效，见 `01-foundation.md §2.1 T3`）。旋转后屏幕宽高互换，竖屏录入的坐标在横屏下**可能仍在 `[0,w]×[0,h]` 范围内、却指向完全不同的位置** —— 单靠 R6 的范围校验挡不住这种「合法但语义错误」的坐标，会导致手势打到错误控件上。

**设计（已落库，进程重启后依然有效）**：

1. `SchemeEntity` 新增三列（见 `02-data-model.md §4.1`）：
   - `recorded_orientation`（INTEGER, NOT NULL, DEFAULT 0；`0`=未知/历史数据，`1`=竖屏，`2`=横屏，取值同 `Configuration.ORIENTATION_*`）
   - `recorded_width` / `recorded_height`（INTEGER, NOT NULL, DEFAULT 0；`0`=未知）
2. **一个方案只有一种录入方向与分辨率**：`SchemeRepository.createScheme()` 时以当时的 `ScreenMetrics.orientation(ctx)` / `displayWidth(ctx)` / `displayHeight(ctx)` 写入。
3. 追加事件（录制 `appendEvents` / 取点 `saveEvents`）时，若当前方向或分辨率 ≠ 方案记录值 → **拒绝并提示**「当前方案坐标为竖屏（1080×2400）录入，请在相同方向下继续添加」，不写入。这样从源头杜绝混合方向的方案。
4. 播放前（R6）校验：`recordedOrientation != 0 && != ScreenMetrics.orientation(ctx)`，或 `recordedWidth != 0 && != displayWidth(ctx)` → 拒绝播放，hint「方案坐标与当前屏幕不匹配，请在录入时的方向/尺寸下播放」。
5. 记录值为 `0`（历史数据或未知）→ 跳过该项校验，仅做范围校验（向后兼容，不因新列导致老方案不可用）。

> 该规则与 R1-5「旋转即取消进行中的录制/播放/取点」互补：R1-5 处理**进行中**的任务，本节处理**已存坐标**在新方向下的有效性。两者共同保证「旋转不产生错误点击」。
> **明确不做坐标自动缩放/换算**（R1-2）：换算会让「点同一个按钮」在不同分辨率下落到不同控件上，静默错误比直接拒绝更危险。

---

## 10. 跨模块通信约定

| 场景 | 机制 | 禁止 |
|---|---|---|
| UI ← 权限状态 | `PermissionCenter.state()` LiveData | 广播 |
| UI ← 方案列表 | `SchemeRepository.observeSchemes()` LiveData | 在 Activity 中开线程查 DB |
| UI ← 运行状态 | `SchemeExecutor.state()` LiveData | 轮询 |
| UI ← 当前任务 | `TaskCenter.currentIdLive()` LiveData | 轮询 SharedPreferences |
| UI → 引擎 | 直接调用 `start/stop` | 广播 Intent |
| 悬浮窗 → 主界面 | `Intent(FLAG_ACTIVITY_SINGLE_TOP/NEW_TASK)` | - |
| 进程内共享服务实例 | `AutoClickAccessibilityService.instance()` 静态引用 | `bindService` + AIDL |
| **服务断开 → 引擎**（v3） | `AutoClickAccessibilityService.setOnDisconnectListener(Runnable)` 反向注册 | 服务直接 import `SchemeExecutor`（批次倒置，见 M01） |
| **方向变化 → 各模块**（v3） | `RotationWatcher.register()`（§15），由 `App` 的单一 `ComponentCallbacks` 驱动 | 各模块自行 `new OrientationEventListener` |
| 录音/录屏冲突 | 不做处理（Out of Scope） | - |

---

## 11. `data.repo.TaskCenter`（当前任务）

> 归属包：`data/repo/`（与 `SchemeRepository` 同包，二者需协同处理指针失效）。旧文档写 `task/` 包，以 `01-foundation.md §5` 为准。

```java
public final class TaskCenter {
    public static TaskCenter get(Context ctx);

    public long currentId();                  // 0 = 无当前任务
    public Scheme current();                  // 可能为 null（指针失效或已删除）
    public void load(long schemeId);          // 载入为当前任务并持久化
    public void clear();                      // 指针归零
    public LiveData<Long> currentIdLive();    // 主界面 / 悬浮窗观察

    /**
     * v3 新增（02-data-model.md §8 规则 3 / M06 §3.1）：应用启动时校验指针有效性。
     * 在 Executors.io() 线程查库；方案已不存在则 clear() 并推送 currentIdLive()。
     * 由 App.onCreate() 调用，不阻塞主线程。
     */
    public void validateOnStartup();

    /** 悬浮球开关与悬浮窗状态（SharedPreferences 持久化，文件名 sp_task_center） */
    public boolean floatBallEnabled();
    public void setFloatBallEnabled(boolean on);
    public boolean panelCollapsed();
    public void setPanelCollapsed(boolean collapsed);
    public void savePosition(int x, int y);
    public int savedX(); public int savedY();
}
```

**前置条件与线程语义：**

- `TaskCenter` 在 `load()` / `validateOnStartup()` 时于 `Executors.io()` 线程加载当前 `Scheme` 并**缓存于内存**；`current()` 直接返回内存缓存快照（主线程安全，不查库）。
- ⚠️ **`current()` 是纯读取，不得有副作用**（评审 P2-26 附带）。旧版表述「`current()` 返回 `null` 并自动 `clear()`」把写操作藏在 getter 里 —— 多处调用 `current()` 会触发多次 `clear()` 与 LiveData 推送，且「读取」与「改状态」混在一个调用里难以推理。
  v3 明确：**指针失效的检测与清零只在 `validateOnStartup()` 和 `deleteScheme()` 两条路径发生**；`current()` 发现缓存与指针不一致时只返回 `null`，由 UI 观察 `currentIdLive()` 后决定如何提示，不在 getter 内改状态。
- 方案被删除时由 `SchemeRepository.deleteScheme()` 负责调用 `TaskCenter.clear()`（`02-data-model.md §8` 规则 2），不依赖 `current()` 的隐式清理。

---

## 12. `record.PointPicker`（全屏取点）

```java
public final class PointPicker {
    public interface PickerCallback {
        void onPointCountChanged(int count);
        void onFinished(List<GestureEvent> events);   // 点「完成」→ 保存
        void onCancelled();                            // 点「取消」/ 旋转 / 异常 → 丢弃，不保存
    }

    /** 进入取点模式；false = 权限或前置条件不满足（调用方负责提示） */
    public static boolean start(Context ctx, List<GestureEvent> existing, PickerCallback cb);

    public static void stop();        // 等同点击「完成」：保存并移除遮罩
    public static void cancel();      // v3 新增：放弃本次取点，移除遮罩，回调 onCancelled()
    public static boolean isPicking();
}
```

> **v3 新增 `cancel()` 的原因（评审 P2-23 + 决策 4）**：取点层是 `FLAG_NOT_FOCUSABLE` 全屏遮罩，**不接收返回键**（`M08 §3`），返回事件落到下层目标 App。
> 旧规格只有「完成 / 异常 / 15 分钟无操作」三种移除时机 —— 用户按返回键切走下层 App 后，遮罩仍盖在完全不同的界面上且吃掉全部触摸，体感是「屏幕卡死」，要等 15 分钟才解除。
> v3 要求：① 顶部操作条必须提供**「取消」**按钮（与「完成」并列，`06-ui-testing.md §5`）；② 旋转时经 `RotationWatcher` 调用 `cancel()`（R13-10）；③ 15 分钟超时缩短为 **2 分钟**并在顶部条显示倒计时（`M08 §5`）。
> 所有移除路径（完成/取消/旋转/超时/权限回收/进程被杀）都**必须** `removeView` 且 try-catch `IllegalArgumentException`，杜绝遮罩残留。

---

## 13. 契约变更记录

> 「废弃登记」列给出 `README.md` 的对应 D 编号，形成双向索引（评审 P3-40）。标 **↩️** 表示该条在 v3 被**反转**（v2 的废弃决定被撤销）。

| 版本 | 变更 | 影响模块 | 废弃登记 |
|---|---|---|---|
| v1 | 初版 | - | - |
| v2 | 新增 `TaskCenter`（§11）、`PointPicker`（§12）；`FloatWindowService` 面板形态改为深色信息面板 | M04 / M07 / M08 | D-12 |
| v2 | 「悬浮窗播放目标」由 `lastUsedScheme()` 改为 `TaskCenter.currentId()`（显式当前任务） | M07 / M02 | D-5 |
| v2 | 原「方案编辑页 `SchemeEditActivity`」内联进 `MainActivity`（单页形态），事件明细走折叠区 + 取点层菜单 | M04 / 09 | D-1 |
| v2 | 重写 §8 悬浮窗契约：废弃 `FloatingBallView` / `onPlay` / `onRecord` / `onOpenMain`，改为 `FloatPanelView` / `CollapsedBallView` | M07 / 09 | D-2 / D-3 / D-4 |
| v2 | 新增 §14 `RunnerForegroundService` 契约（start / updateProgress / stop + 通知「停止」Action + 渠道与 FGS type） | M02 / 03 | D-11 |
| v2 | 录制追加目标由 `lastUsedScheme()` 改为 `TaskCenter.current()`，`lastUsedScheme()` 标注废弃 | M03 / 03-domain-rules.md R8 | D-5 |
| v2 | 悬浮窗不再直接发起录制（无「录制」按钮） | M03 / M07 | D-14 |
| **v3** | **§8 恢复 `onRecord()`**：悬浮窗重新提供「录制手势」入口（决策 1）；新增 `setRecording()`、`showRecordingState()` / `exitRecordingState()` | **M03 / M07 / 09** | **↩️ D-3（部分）/ ↩️ D-14** |
| **v3** | §2 新增 `setOnDisconnectListener(Runnable)`：解除 B3→B4 批次依赖倒置（服务不再直接调 `SchemeExecutor`） | M01 / M02 | 新增（评审 P1-13） |
| **v3** | §3 新增 `durationMs` 双层裁剪规则（UI 拦截 + Builder clamp，下限 1） | M02 | 新增（评审 P2-25） |
| **v3** | §5 `start()` 返回值语义修正：true = 已受理（非已开始），最终成败以 `RunnerState` 为准；新增 `setCancelListener` | M02 / M04 / M07 / 09 | 新增（评审 P1-14 / P2-29） |
| **v3** | §5.1 新增 `RunnerState` 独立契约：静态工厂 + `withXxx` 派生，新增 `totalEvents` 字段，禁止直接 `new` | M02 / M04 / M07 | 新增（评审 P2-26） |
| **v3** | §9 `ScreenMetrics` 重写：`width/height` → `displayWidth/displayHeight`（含系统栏）+ 新增 `safeAreaInsets()` / `orientation()` | M02 / M06 / M07 / M08 | 新增（评审 P1-15） |
| **v3** | §9.1 新增「坐标与屏幕方向绑定」：`Scheme` / `SchemeEntity` 增 `recordedOrientation` + `recordedWidth/Height`，播放与追加前校验，不做自动换算 | 04 / M02 / M03 / M04 / M08 | 新增（决策 4） |
| **v3** | §11 `TaskCenter` 新增 `validateOnStartup()`；明确 `current()` **无副作用**，指针清零只发生在启动校验与删除方案两条路径 | M04 / M06 / M07 | 新增（评审 P2-26 附带） |
| **v3** | §12 `PointPicker` 新增 `cancel()`；顶部条必须提供「取消」按钮；超时 15 分钟 → **2 分钟**（带倒计时） | M08 / 09 | 新增（评审 P2-23） |
| **v3** | §14 通知渠道与 subtype 改名 `autoclicker_*` → **`easytap_*`**；补 `FOREGROUND_SERVICE_SPECIAL_USE` 权限、`FLAG_IMMUTABLE`、后台启动降级、旋转时取消通知 | 03 / M02 / M07 | 新增（评审 P0-1 / P0-5） |
| **v3** | **新增 §15 `RotationWatcher` 契约**：统一方向变化分发，5 个注册方及各自处理动作 | core / M02 / M03 / M04 / M08 | 新增（决策 4） |
| **v3** | §4 删除 `GestureType.DOUBLE_CLICK`；`Converters.toGestureType` 对未知值降级为 `CLICK`（不得抛异常） | 04 / M02 | 新增（决策 7 / 评审 P2-19） |
| **v3** | §7 `createScheme()` 需写入 `recordedOrientation/Width/Height`；`appendEvents()` / `saveEvents()` 需在方向不匹配时拒绝写入 | M04 / M03 / M08 | 新增（决策 4） |

---

## 14. `service.RunnerForegroundService`（播放前台服务）

> 播放期间必须以前台服务保活并显示通知（R10）。
> ⚠️ **targetSdk 36 两项强制要求，缺一即运行期崩溃**：
> ① Service 必须声明 `foregroundServiceType="specialUse"`，否则 `startForeground()` 抛 `MissingForegroundServiceTypeException`；
> ② 必须持有 `FOREGROUND_SERVICE_SPECIAL_USE` 权限（与 `FOREGROUND_SERVICE` 是两个独立权限），否则抛 `SecurityException`（`01-foundation.md §1` P3b）。

```java
public final class RunnerForegroundService extends Service {
    /** 启动前台服务并显示"正在执行：schemeName · 第 1 轮"通知，带「停止」Action */
    public static void start(Context ctx, String schemeName);

    /** 更新通知文案（如轮次变化）："正在执行：schemeName · 第 N 轮" */
    public static void updateProgress(Context ctx, String hint);

    /** 停止前台服务并取消通知 */
    public static void stop(Context ctx);
}
```

- **通知渠道**：`channel_id = "easytap_runner"`，重要性 `IMPORTANCE_LOW`（无声音）。
- **通知「停止」Action**：`PendingIntent`（建议 `getBroadcast` + 静态 `BroadcastReceiver`，避免跨进程直接拿 `SchemeExecutor` 引用）→ 收到后调用 `SchemeExecutor.stop()`。
  ⚠️ `PendingIntent` 必须显式指定 `FLAG_IMMUTABLE`（API 31+ 强制，否则抛 `IllegalArgumentException`）。
- **`foregroundServiceType`**：`specialUse`；Manifest 中必须声明
  `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="easytap_runner" />`（详见 `01-foundation.md §2`）。`specialUse` 在 Google Play 上架时需在「应用内容」页补充用途说明。
- **悬浮窗保活服务 `FloatWindowService`** 同样需 `foregroundServiceType="specialUse"`（subtype `easytap_float`），渠道 `easytap_float`（`IMPORTANCE_LOW`）；否则 `startForeground` 同样抛异常（见 `M07 §3`）。
- **后台启动限制（Android 12+/15+）**：必须 try-catch `ForegroundServiceStartNotAllowedException` 并降级 —— 捕获后改为「不启前台服务，仅播放 + 悬浮窗显示状态」，记 `w` 日志，不崩溃（`01-foundation.md §7`）。本 App 从可见悬浮窗或前台 Activity 触发播放，符合豁免条件，但仍需兜底。
- 无障碍服务本身已具备保活能力，前台服务仅用于在播放/悬浮窗常驻时降低被杀概率；进程被杀后 `RunnerState` 重置为 stopped（R10-2），**不做拉活**。
- **旋转时（决策 4）**：`SchemeExecutor` 经 `RotationWatcher` 取消播放后必须调用 `stop(ctx)` 取消通知，不得残留「正在执行」通知（R1-5）。

---

## 15. `core.RotationWatcher`（屏幕方向监听，v3 新增 · 决策 4）

> **为什么需要**：平板（sw ≥ 600dp）上 `android:screenOrientation="portrait"` 在 targetSdk 36 下**不再生效**（`01-foundation.md §2.1 T3`），用户可随时旋转。
> 旋转会使「进行中的录制/播放/取点」所依赖的坐标系失效 —— 按 R1-5 必须取消这些任务。
> 需要一个统一的分发点，避免每个模块各自注册 `OrientationEventListener`（重复监听、时序不一致、易漏注销导致泄漏）。

```java
public final class RotationWatcher {
    public interface OnRotateListener {
        /**
         * 屏幕方向发生变化。回调在主线程。
         * @param newOrientationDeg 新方向角度（0/90/180/270）
         */
        void onRotated(int newOrientationDeg);
    }

    public static RotationWatcher get(Context ctx);

    /** 注册监听；内部用弱引用持有，避免泄漏 Activity/Service */
    public void register(OnRotateListener l);
    public void unregister(OnRotateListener l);

    /** 由 App 的 ComponentCallbacks#onConfigurationChanged 驱动；内部比较方向是否真的变了，未变则不分发 */
    public void onConfigurationChanged(Configuration newConfig);
}
```

**注册方与各自的处理（必须全部实现）：**

| 注册方 | 批次 | 收到 `onRotated` 后的动作 | 规则出处 |
|---|---|---|---|
| `SchemeExecutor` | B4 | 若 `isRunning()` → `stop()` + `RunnerForegroundService.stop()` + `setCancelListener` 通知 UI，Toast「屏幕方向已改变，播放已停止」 | R1-5 |
| `TouchRecorder` | B5 | 若 `isRecording()` → `stop()` **并丢弃**未提交数据 + 移除捕获层 + `FloatWindowService.exitRecordingState()`，Toast「屏幕方向已改变，录制已取消」 | R1-5 |
| `PointPicker` | B6b | 若 `isPicking()` → `cancel()`（丢弃，不保存）+ 移除遮罩，Toast「屏幕方向已改变，取点已取消」 | R13-10 |
| `ScreenMetrics` | B0 | 使尺寸与 insets 缓存失效并重算（旋转后宽高互换） | `M06 §3.4` |
| `MainActivity` | B6 | `PermissionCenter.refresh()` + 重刷布局 insets | `M05 §3` |

**实现约束：**
- 只在 `App` 中注册**一个** `ComponentCallbacks`（`registerComponentCallbacks`），由它转发给 `RotationWatcher`；禁止各模块自行 `new OrientationEventListener`。
- `register` 用弱引用集合（`WeakReference` 或注册时要求配对 `unregister`），防止 Activity/Service 泄漏。
- 分发前比较新旧方向，**相同则不分发**（`onConfigurationChanged` 会因非方向变化也触发）。
- 旋转**不销毁重建 Activity**：`MainActivity` 必须声明 `android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout|keyboardHidden"`（`M06 §4`）。
- 折叠屏不支持（`README.md §4`），无需处理多屏连续性（`onMultiWindowModeChanged` 的折叠态迁移）。

---