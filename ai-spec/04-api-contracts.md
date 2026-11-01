# 04 · 模块间接口契约

> 签名（方法名 / 参数 / 返回值）不得擅自变更；确需变更时**先改本文件**再改代码，并在回复中说明。
> 跨模块调用只能经这些接口，禁止直接访问对方内部字段。
> 行为规则见 `03-domain-rules.md`；数据结构见 `02-data-model.md`；文案 key 见 `07-strings.md`。

---

## 1. `permission.PermissionCenter`（单例）

```java
public final class PermissionCenter {
    public static PermissionCenter get(Context ctx);

    /** 重新检测全部权限并刷新 LiveData；在 Activity.onResume() 等时机调用 */
    public void refresh();

    public LiveData<PermissionState> state();
    public PermissionState current();

    /** 无障碍开关是否打开（Settings.Secure） */
    public static boolean isAccessibilitySwitchOn(Context ctx);
    /** 悬浮窗权限 */
    public static boolean canDrawOverlays(Context ctx);
    /** 通知权限（API < 33 恒 true） */
    public static boolean canPostNotification(Context ctx);

    /** 跳转系统设置页；返回 false 表示无可用页面 */
    public boolean gotoAccessibilitySettings(Context ctx);
    public boolean gotoOverlaySettings(Context ctx);
    public boolean gotoNotificationSettings(Context ctx);   // ACTION_APP_NOTIFICATION_SETTINGS，失败退化应用详情页

    /** 申请通知权限（API < 33 直接返回 false）；结果经 onRequestPermissionsResult 回调，调用方需 refresh() */
    public boolean requestNotificationPermission(Activity act, int reqCode);
}
```

`PermissionState` 字段与方法见 `01-foundation.md §B6`。

---

## 2. `service.AutoClickAccessibilityService`

```java
public final class AutoClickAccessibilityService extends AccessibilityService {
    /** 服务实例是否已绑定 */
    public static boolean isConnected();
    public static AutoClickAccessibilityService instance();   // 可能为 null

    /**
     * 注册「服务断开」回调（传 null 注销）。回调在主线程执行。
     * 本类禁止 import SchemeExecutor —— 依赖方向是「引擎注册进来」。
     */
    public static void setOnDisconnectListener(@Nullable Runnable l);

    @Override public void onServiceConnected();
    @Override public void onAccessibilityEvent(AccessibilityEvent event);  // 空实现，仅判活
    @Override public void onInterrupt();

    /**
     * 注入一个手势（必须在主线程调用）。
     * @return false = 服务未就绪 / 参数非法（调用方视为失败）
     */
    public boolean dispatch(GestureDescription desc,
                            AccessibilityService.GestureResultCallback cb,
                            Handler handler);
}
```

---

## 3. `engine.GestureBuilder`

```java
public final class GestureBuilder {
    /** 单事件 → GestureDescription（一次手势，不含循环与延迟） */
    public static GestureDescription build(GestureEvent event);
}
```

构造规则：

| 类型 | Path | startTime | duration |
|---|---|---|---|
| CLICK | `moveTo(x,y); lineTo(x,y)` | 0 | `durationMs` |
| SWIPE（多点为退化路径） | `moveTo(p0)` → 依次 `lineTo(p1..pn-1)` | 0 | `durationMs` |
| **WAIT** | **禁止构造**：抛 `IllegalArgumentException`，执行器必须在此前分支处理 | — | — |

- `points` 为空且类型非 `WAIT` → 抛 `IllegalArgumentException`。
- **`durationMs` 必须裁剪**：

```java
long d = Math.max(1, Math.min(event.durationMs, 该类型上限));   // 上限见 R2
if (d != event.durationMs) LogX.w(TAG, "durationMs clamped: " + event.durationMs + " -> " + d);
```

  下限固定为 1（`StrokeDescription` 要求 duration > 0）。

---

## 4. `engine.GestureEngine`（单事件执行器）

```java
public final class GestureEngine {
    public interface Callback {
        void onEventStart(int index, GestureEvent event);
        void onEventFinish(int index, GestureEvent event);
        void onError(int index, String reason);
    }

    /**
     * 重置取消标记。**只能**由 SchemeExecutor.begin() 调用一次；
     * run() 内不得重置，否则用户停止后下一个被调度的事件会复活流程。
     */
    public void reset();

    /** 执行单个事件（WAIT 只等待不派发）；已取消时直接回调 onComplete */
    public void run(GestureEvent event, int index, Callback cb, Runnable onComplete);

    /** 请求中止：置取消标记 + cancel 掉已排期的 ScheduledFuture */
    public void cancel();
}
```

实现约束：内部持有当前挂起的 `ScheduledFuture`，`cancel()` 时一并 `cancel(false)`。

---

## 5. `engine.SchemeExecutor`（方案执行器，进程内单例）

```java
public final class SchemeExecutor {
    public static SchemeExecutor get();
    public LiveData<RunnerState> state();

    /**
     * 启动某方案。
     * @return true = **已受理**（进入异步加载与校验）；false = 同步阶段即被拒绝（权限未就绪 / 正在取点中）
     *
     * 校验分两批：
     *   同步（R8 第 1、4 项）在本方法内完成；
     *   异步（方案非空、非 WAIT 事件的坐标、方向匹配）在 Executors.io() 加载方案后完成。
     * 最终成败以 state() 为准：running=true 表示已通过全部校验并开始首轮；
     * running=false 且 hint 非空表示失败，hint 即原因（文案已格式化，key 见 07-strings.md §7）。
     */
    public boolean start(Context ctx, long schemeId);

    /** 停止（R10）：任意轮次立即生效，500ms 内推送 stopped */
    public void stop();

    public boolean isRunning();

    /** 状态变化钩子（刷新通知 / 悬浮窗），可为 null */
    public void setStateListener(StateListener l);
    public interface StateListener { void onChanged(RunnerState s); }

    /** 因外部原因被取消（旋转 / 服务断开 / 被抢占），用于向用户解释中断 */
    public void setCancelListener(CancelListener l);
    public interface CancelListener { void onCancelled(String reason); }
}
```

---

## 6. `data.model.RunnerState`

字段定义见 `02-data-model.md §6`。本契约只固定创建方式：

```java
public static RunnerState idle();
public static RunnerState running(long schemeId, int round, int eventIndex, int totalEvents, String hint);
public RunnerState withRound(int round, String hint);
public RunnerState withEventIndex(int index, String hint);
public RunnerState withHint(String hint);
public RunnerState stopped(String hint);
```

- 一律用静态工厂与 `withXxx` 派生，**禁止直接 `new RunnerState(...)`**（6 个同类型字段的全参构造极易错位且编译器不报错）。
- `stopped(hint)` 保留 hint 供 UI 展示失败原因，不清空。

---

## 7. `data.repo.SchemeRepository`

```java
public final class SchemeRepository {
    public static SchemeRepository get(Context ctx);

    /** Room LiveData，含 events；按 created_at DESC 排序 */
    public LiveData<List<Scheme>> observeSchemes();
    public List<Scheme> loadSchemesSync();       // 仅后台线程
    public Scheme loadScheme(long id);           // 仅后台线程

    /**
     * 创建方案，内部写入当前屏幕的 recordedOrientation / recordedWidth / recordedHeight。
     * **上限判定在此处单点实现**（R2）：方案数已达 20 → 返回 0，不写库。
     * @return 新方案 id；0 = 已达上限（调用方提示 scheme_limit_reached）
     */
    public long createScheme(String name);

    public void renameScheme(long id, String name);
    /** 删除方案；若删的是当前任务，内部级联 TaskCenter.clear() */
    public void deleteScheme(long id);

    /**
     * 全量覆盖 + orderIndex 重排（0..n-1 连续）。
     * 调用前须经 checkScreenMatch() 判定为 MATCH/UNKNOWN；内部再断言一次，
     * 不匹配抛 IllegalStateException（正常路径不应触达）。
     */
    public void saveEvents(long schemeId, List<GestureEvent> events);

    /** 追加事件（从 max(orderIndex)+1 开始） */
    public void appendEvents(long schemeId, List<GestureEvent> events);

    /** 更新循环次数；调用方 clamp 到 1~99，本方法内部再 clamp 一次 */
    public void updateSchemeCount(long id, int count);

    public void touchLastRunAt(long id);
}
```

**线程约定**：`loadXxxSync` / 写操作必须在 `Executors.io()` 执行；`observeSchemes()` 为 Room LiveData，自动异步。

**方向校验**（只读判定，供 UI 在操作前询问）：

```java
public enum ScreenMatch {
    MATCH,                 // 可写入 / 可播放
    MISMATCH_ORIENTATION,  // 方向不同
    MISMATCH_SIZE,         // 方向相同但分辨率不同
    UNKNOWN                // recorded_* 为 0，无法判定 → 按 MATCH 放行并记 w 日志
}

/** 只读，读内存缓存，可在主线程调用；不返回文案，调用方取对应 key */
public ScreenMatch checkScreenMatch(long schemeId);
```

| 调用方 | 时机 | `MISMATCH_*` 的处理 |
|---|---|---|
| 详情页 / 悬浮窗 | 进入取点前 | 不进入，Toast `pick_screen_mismatch` |
| `SchemeExecutor` | R8 前置校验 | `RunnerState.stopped(run_screen_mismatch)`，拒绝播放 |
| 详情页 / 悬浮窗 | 保存点集前 | 拦截，Snackbar `pick_screen_mismatch` |

---

## 8. `service.FloatWindowService` / `ui.view.FloatPanelView` / `ui.view.CollapsedStripView`

```java
public final class FloatWindowService extends Service {
    public static void show(Context ctx);
    public static void hide(Context ctx);
    public static boolean isShowing();

    /**
     * 以 specialUse 前台服务保活（渠道 easytap_float，渠道名 notif_channel_float，IMPORTANCE_LOW）。
     * 必须声明 foregroundServiceType="specialUse" 且持有 FOREGROUND_SERVICE_SPECIAL_USE；
     * Android 12+ 后台启动受限时 try-catch ForegroundServiceStartNotAllowedException 并降级。
     */
    public static void startForegroundSelf(Context ctx);
}
```

```java
public final class FloatPanelView {
    public interface ActionListener {
        void onStart();       // 播放当前任务
        void onStop();        // 停止（任意轮次立即生效）
        void onEditPoints();  // 进入全屏取点（编辑当前任务）
        void onCollapse();    // 收起为长条
        void onClose();       // 隐藏本次悬浮窗（不改变悬浮球开关）
    }
    /** 任意触摸（含子控件）触发，用于重置 8 秒自动收起计时 */
    public interface InteractionListener { void onInteraction(); }
    /** 面板拖动把手（「当前任务」行） */
    public interface DragListener { void onDrag(int dx, int dy); void onDragEnd(); }
    /** 方案快捷切换 */
    public interface SchemeSwitchListener {
        void onOpenSchemeList();
        void onSchemeSelected(long schemeId);
        void onCancelSchemeList();
    }
    /** 循环次数变更（与详情页共用 CountStepperView 逻辑） */
    public interface LoopListener { void onCountChanged(int newCount); }

    public void setActionListener(ActionListener l);
    public void setInteractionListener(InteractionListener l);
    public void setDragListener(DragListener l);
    public void setSchemeSwitchListener(SchemeSwitchListener l);
    public void setLoopListener(LoopListener l);

    public void renderTask(String name, int count);
    public void renderStatus(String text);      // float_status_idle / float_status_running
    public void setRunning(boolean running);    // 运行时置灰开始、高亮停止

    public void showSchemeList(List<Scheme> schemes, long currentId);
    public void hideSchemeList();
    public boolean isListMode();
}
```

```java
/** 收起态：16×44dp 视觉 / 48×64dp 热区（贴边，热区向内延伸），可拖动、可点击展开 */
public final class CollapsedStripView extends View {
    public interface Listener {
        void onClick();
        void onDragStart();
        void onDrag(int dx, int dy);
        void onDragEnd();   // 服务侧决定「吸附左右」还是「拖到底部关闭」
    }
    public void setListener(Listener l);
}
```

按钮与服务端行为以 `03-domain-rules.md R12` 为准，此处只约束接口。

---

## 9. `core.Executors` / `core.LogX` / `core.ScreenMetrics`

```java
public final class Executors {
    public static ExecutorService io();               // 单线程串行，DB 操作
    public static ScheduledExecutorService timer();   // 延迟 / 定时
    public static Handler main();
}

public final class LogX {
    public static void d(String tag, String msg);
    public static void i(String tag, String msg);
    public static void w(String tag, String msg);
    public static void e(String tag, String msg, Throwable t);
}

public final class ScreenMetrics {
    /** 完整屏幕宽（含系统栏），用于坐标范围校验 */
    public static int displayWidth(Context ctx);
    public static int displayHeight(Context ctx);

    /** int[4] = {statusBarTop, navBarBottom, left, right}，px；取不到时全 0，不抛异常 */
    public static int[] safeAreaInsets(Context ctx);

    public static boolean inScreen(Context ctx, float x, float y);

    /** Configuration.ORIENTATION_PORTRAIT / LANDSCAPE / UNDEFINED */
    public static int orientation(Context ctx);
}
```

实现约束：

- API 30+ 用 `getCurrentWindowMetrics().getBounds()`；API 24–29 用 `Display.getRealMetrics()`。
- ❌ 禁止 `WindowMetricsCalculator`。
- insets 用 `WindowInsetsCompat.getInsets(Type.systemBars())`；无 View 上下文时用 `getMaximumWindowMetrics()` 与实际窗口差值推算。
- 结果内存缓存，**方向 / 尺寸变化时失效重算**。

---

## 10. `service.RunnerForegroundService`

```java
public final class RunnerForegroundService extends Service {
    /** 启动并显示 notif_runner_title，带「停止」Action */
    public static void start(Context ctx, String schemeName);
    /** 更新通知文案（轮次变化） */
    public static void updateProgress(Context ctx, String hint);
    /** 停止并取消通知 */
    public static void stop(Context ctx);
}
```

- 通知渠道 `easytap_runner`（渠道名 `notif_channel_runner`），`IMPORTANCE_LOW`。
- 「停止」Action 用 `PendingIntent`（`getBroadcast` + 静态 `BroadcastReceiver`，避免跨进程持 `SchemeExecutor` 引用）；**必须带 `FLAG_IMMUTABLE`**。
- `foregroundServiceType="specialUse"` + `<property ... easytap_runner>` + `FOREGROUND_SERVICE_SPECIAL_USE`（`01-foundation.md §B2`）。
- 后台启动受限必须 try-catch 降级（`01-foundation.md §B7`）。
- 无通知权限时 `startForeground` 不得中断播放（R3-4）。
- 播放被旋转 / 服务断开 / 用户停止取消后，必须 `stop(ctx)` 清除通知，不得残留播放通知。

---

## 11. `data.repo.TaskCenter`（当前任务）

```java
public final class TaskCenter {
    public static TaskCenter get(Context ctx);

    public long currentId();                    // 0 = 无
    public Scheme current();                    // 内存快照，可能为 null；纯读取无副作用
    public void load(long schemeId);            // 设为当前任务并持久化
    public void clear();                        // 指针归零
    /** 事件被取点 / 删除 / 换位 / 循环次数改写后调用，重建内存快照 */
    public void refreshCurrent();
    public LiveData<Long> currentIdLive();

    /** 应用启动时校验指针有效性（io 线程查库；方案不存在则 clear()） */
    public void validateOnStartup();

    public boolean floatBallEnabled();
    public void setFloatBallEnabled(boolean on);
    public boolean panelCollapsed();
    public void setPanelCollapsed(boolean collapsed);
    public void savePosition(int x, int y);
    public int savedX();
    public int savedY();
}
```

- `load()` / `validateOnStartup()` 在 `Executors.io()` 加载并缓存快照；`current()` 直接返回缓存，主线程安全。
- `current()` **不得有副作用**：指针失效的检测与清零只发生在 `validateOnStartup()` 与 `deleteScheme()` 两条路径。
- LiveData 推送必须线程安全：主线程 `setValue`，子线程 `postValue`（删除方案在 io 线程触发 `clear()`）。

---

## 12. `record.PointPicker`（全屏取点）

```java
public final class PointPicker {
    public interface PickerCallback {
        void onPointCountChanged(int count);           // 触摸类事件数（不含 WAIT）
        void onFinished(List<GestureEvent> events);    // 含原样保留的 WAIT 事件
        void onCancelled();
    }

    /**
     * 进入取点模式。
     * @param schemeId 目标方案（显式传 id，不依赖 currentId，避免「当前任务被切换」影响）
     * @param existing 该方案已有事件（用于渲染已有标记；WAIT 不渲染但会在完成时原样回传）
     * @return false = 权限或前置条件不满足（调用方负责提示）
     */
    public static boolean start(Context ctx, long schemeId, List<GestureEvent> existing, PickerCallback cb);

    public static void stop();     // 等同点「完成」：移除遮罩并回调 onFinished，保存由调用方执行
    public static void cancel();   // 放弃本次取点，移除遮罩，回调 onCancelled()
    public static boolean isPicking();
}
```

**必须实现**（细节见 `03-domain-rules.md R11` 与 `05-modules.md M08`）：

1. 顶部条高出状态栏（`safeAreaInsets()[0]` 内边距），「完成」不得被系统图标压住。
2. 类型只有「点击 / 滑动」。
3. 滑动画轨迹 + 起点 + 终点 + 箭头；标记位置用局部坐标校准。
4. 倒计时提示（真实剩余秒数、触摸隐藏、空闲 15 秒重现、≤10 秒变红）。
5. `WAIT` 事件不渲染、不提示，保存时原样保留。
6. 所有移除路径（完成/取消/旋转/超时/权限回收/进程被杀）都必须 `removeView` 并捕获 `IllegalArgumentException`。

---

## 13. `core.RotationWatcher`

> 平板（sw ≥ 600dp）上 `screenOrientation` 不生效（`01-foundation.md §A2.1 T3`），用户可随时旋转；旋转会使播放 / 取点依赖的坐标系失效（R1-5）。

```java
public final class RotationWatcher {
    public interface OnRotateListener { void onRotated(int newOrientationDeg); }

    public static RotationWatcher get(Context ctx);
    public void register(OnRotateListener l);      // 弱引用持有
    public void unregister(OnRotateListener l);
    /** 由 App 的单一 ComponentCallbacks#onConfigurationChanged 驱动；方向未变不分发 */
    public void onConfigurationChanged(Configuration newConfig);
}
```

| 注册方 | 收到 `onRotated` 后的动作 |
|---|---|
| `SchemeExecutor` | 若运行中 → `stop()` + `RunnerForegroundService.stop()` + 回调 `onCancelled`（`run_rotate_stopped`） |
| `PointPicker` | 若在取点 → `cancel()` + 移除遮罩（`pick_rotate_cancelled`） |
| `ScreenMetrics` | 尺寸与 insets 缓存失效重算 |
| `MainActivity` / `SchemeDetailActivity` | `PermissionCenter.refresh()` + 重刷 insets |

约束：只在 `App` 中注册**一个** `ComponentCallbacks` 并转发；禁止各模块自行 `new OrientationEventListener`；比较新旧方向，相同不分发。

---

## 14. 跨模块通信

| 场景 | 机制 | 禁止 |
|---|---|---|
| UI ← 权限状态 | `PermissionCenter.state()` LiveData | 广播 |
| UI ← 方案列表 | `SchemeRepository.observeSchemes()` LiveData | 在 Activity 中开线程查库 |
| UI ← 运行状态 | `SchemeExecutor.state()` LiveData | 轮询 |
| UI ← 当前任务 | `TaskCenter.currentIdLive()` LiveData | 轮询 SharedPreferences |
| UI → 引擎 | 直接调用 `start` / `stop` | 广播 Intent |
| 首页 → 详情页 | `Intent(SchemeDetailActivity, EXTRA_SCHEME_ID)`；取点完成后拉回用 `FLAG_ACTIVITY_REORDER_TO_FRONT` | 直接改对方 View |
| 悬浮窗 → App | `Intent(FLAG_ACTIVITY_NEW_TASK)`（仅在需要拉起详情页时） | — |
| 服务实例共享 | `AutoClickAccessibilityService.instance()` | `bindService` + AIDL |
| 服务断开 → 引擎 | `setOnDisconnectListener(Runnable)` 反向注册 | 服务直接 import `SchemeExecutor` |
| 方向变化 → 各模块 | `RotationWatcher`（§13），由 `App` 单一回调驱动 | 各自 `new OrientationEventListener` |
