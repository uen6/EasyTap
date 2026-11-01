# 05 · 模块实现规格

> 模块按开发批次连续编号 **M01~M09**，一个批次只加载对应章节。
> 加载时**必须同时已读**：`01-foundation.md`、`02-data-model.md`、`04-api-contracts.md`；涉及 UI 额外读 `06-ui-testing.md`。
> 冲突优先级：`03-domain-rules.md` > `04-api-contracts.md` > `06-ui-testing.md`（视觉） > 本文件（实现细节）。
> 本文件只写「怎么实现、容易踩什么坑」，**不重复规则与文案**。

## 模块与批次索引

| 批次 | 模块 | 关键产出 |
|---|---|---|
| B0 | **M01** 工程骨架 | Gradle 增量配置、主题、Manifest、`core/*` |
| B1 | **M02** 数据层 | Room 三件套、`SchemeRepository`、`TaskCenter` |
| B2 | **M03** 权限中心 | `PermissionCenter`、`PermissionState` |
| B3 | **M04** 无障碍服务 | `AutoClickAccessibilityService`、无障碍配置 |
| B4 | **M05** 手势引擎 | `GestureBuilder`、`GestureEngine`、`SchemeExecutor` |
| B5 | **M06** 首页 | `MainActivity`、`SchemeAdapter` |
| B6 | **M07** 方案详情页 | `SchemeDetailActivity`、`EventAdapter`、`CountStepperView` |
| B7 | **M08** 全屏取点 | `PointPicker`、`PointPickerOverlay`、`PointMarkerView`、`PathLayerView` |
| B8 | **M09** 悬浮窗 | `FloatWindowService`、`FloatPanelView`、`CollapsedStripView` |
| B9 | 打磨 | 空态、动画、边界兜底、真机验收 |

未进入的批次严禁提前实现。

---

## M01 · 工程骨架（B0）

**文件**：`gradle/libs.versions.toml`、`app/build.gradle`、`AndroidManifest.xml`、`core/*`、`res/values/*`、`res/xml/accessibility_service_config.xml`

工程已存在可用的 Gradle 骨架（AGP 9.2 + Gradle 9.4 + Java 11 + targetSdk 36 + version catalog），**B0 在既有文件上增量修改，禁止覆盖**。

### 1. 构建配置增量

#### 1.1 `libs.versions.toml`

`[versions]` 新增 `recyclerview = "1.3.2"`、`lifecycle = "2.7.0"`、`room = "2.6.1"`、`gson = "2.10.1"`、`annotation = "1.7.0"`；`material` 升到 `1.11.0`；把 `activityKtx = "1.8.0"` 重命名为 `activityVersion = "1.8.0"`。

`[libraries]` 新增 `activity`（非 ktx）、`recyclerview`、`lifecycle-viewmodel`、`lifecycle-livedata`、`room-runtime`、`room-compiler`、`gson`、`annotation`；删除 `activity-ktx`、`navigation-fragment`、`navigation-ui` 三个别名及其 `[versions]` 条目。

#### 1.2 `app/build.gradle` 依赖

```groovy
dependencies {
    implementation libs.appcompat
    implementation libs.material              // 1.11.0
    implementation libs.constraintlayout
    implementation libs.activity              // 替换 activity-ktx

    implementation libs.recyclerview
    implementation libs.lifecycle.viewmodel
    implementation libs.lifecycle.livedata
    implementation libs.annotation
    implementation libs.room.runtime
    annotationProcessor libs.room.compiler
    implementation libs.gson

    testImplementation libs.junit
    androidTestImplementation libs.ext.junit
    androidTestImplementation libs.espresso.core
}
```

#### 1.3 release 混淆

```groovy
buildTypes {
    release {
        optimization {
            enable true    // keep 规则在 app/src/main/keepRules/rules.keep，AGP 9 自动合并
        }
    }
}
```

> AGP 9 **不要写** `minifyEnabled` / `proguardFiles`；本工程不存在 `proguard-rules.pro`，规则写进去不生效。

#### 1.4 Room schema 导出

```groovy
defaultConfig {
    javaCompileOptions {
        annotationProcessorOptions {
            arguments += ["room.schemaLocation": "$projectDir/schemas".toString()]
        }
    }
}
```

`app/schemas/` 必须提交 git。

### 2. 主题与资源

```xml
<!-- res/values/themes.xml：单一样式，浅色唯一 -->
<style name="Theme.EasyTap" parent="Theme.Material3.Light.NoActionBar">
    <item name="colorPrimary">@color/color_primary</item>
    <item name="colorPrimaryDark">@color/color_primary_dark</item>
    <item name="colorPrimaryContainer">@color/color_primary_light</item>
    <item name="colorOnPrimary">@color/white</item>
    <item name="android:colorBackground">@color/color_bg_page</item>
</style>
```

- **删除模板遗留**：`Base.Theme.EasyTap`、`Theme.MaterialComponents.*` 引用、`purple_*` / `teal_*` 颜色。
- 不使用 `values-night/`，不做深色适配（`06-ui-testing.md §A1`）。
- 图标用 Material vector drawable：`ic_add_24`、`ic_play_24`、`ic_stop_24`、`ic_edit_24`、`ic_close_24`、`ic_collapse_24`、`ic_more_vert_24`、`ic_arrow_back_24`、`ic_drag_24`；不引入位图。
- `strings.xml` 的 key 必须与 `07-strings.md` 完全一致；新增文案先登记 key 再使用。

### 3. `core/` 基础类

#### 3.1 `App`

```java
public final class App extends Application {
    private static App sApp;
    private final AtomicInteger foregroundCount = new AtomicInteger(0);
    public static App get();
    public static boolean isForeground();      // foregroundCount > 0

    @Override public void onCreate() {
        super.onCreate();
        sApp = this;
        registerActivityLifecycleCallbacks(...);   // 维护 foregroundCount，避免 A→B 跳转时悬浮窗闪烁
        AppDatabase.init(this);
        TaskCenter.get(this).validateOnStartup();
        EdgeToEdge.init();
        if (BuildConfig.DEBUG) StrictMode.enableDefaults();
    }
}
```

必须注册 `android:name=".core.App"`（`01-foundation.md §B2`）。

#### 3.2 `EdgeToEdge`

```java
public final class EdgeToEdge {
    /** 让 Activity 根布局避开系统栏（T2 强制） */
    public static void apply(@NonNull Activity act, @NonNull View root) {
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
    }
}
```

`MainActivity` / `SchemeDetailActivity` / `SettingsActivity` 根布局调用；悬浮窗与取点层**不用 padding 方案**，改 `ScreenMetrics.safeAreaInsets()` 参与边界计算。

#### 3.3 `Executors`

```java
private static final ExecutorService IO = java.util.concurrent.Executors.newSingleThreadExecutor();
private static final ScheduledExecutorService TIMER = java.util.concurrent.Executors.newScheduledThreadPool(2);
private static final Handler MAIN = new Handler(Looper.getMainLooper());
```

> 类名与 JDK 类同名，文件内引用 JDK 类必须写全限定名。

#### 3.4 `ScreenMetrics`

按 `04-api-contracts.md §9` 实现：`displayWidth/displayHeight`（含系统栏）+ `safeAreaInsets`（`int[4]`）+ `inScreen` + `orientation`；结果缓存，方向/尺寸变化失效。

#### 3.5 `RotationWatcher`

按 `04-api-contracts.md §13` 实现；`App` 注册唯一 `ComponentCallbacks` 转发，模块只 `register/unregister`。

### 4. Manifest 与无障碍配置

- 权限、三个 `<service>`、`android:name=".core.App"`：照 `01-foundation.md §B2` 写。
- `MainActivity` / `SchemeDetailActivity` 均加：

```xml
android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout|keyboardHidden"
```

  保留 `android:screenOrientation="portrait"`（对手机有意义），但**不得依赖它**保证竖屏（T3）。
- 不声明 `INTERNET`。
- 无障碍配置：照 `01-foundation.md §B3`。

### 5. 混淆规则 `app/src/main/keepRules/rules.keep`

```
## Room Entity：字段名参与列映射与 Gson 序列化
-keep class com.example.easytap.data.db.entity.** { *; }
## 业务 Model：GesturePoint 经 Gson 写入 points_json
-keep class com.example.easytap.data.model.** { *; }
## 无障碍服务由系统反射实例化
-keepclassmembers class * extends android.accessibilityservice.AccessibilityService { *; }
```

> 漏掉 Gson 相关的 keep 会导致 release 版坐标全部解析为 0，手势打到左上角。

### 6. Definition of Done

- [ ] `./gradlew assembleDebug` 通过，无 Kotlin 相关任务
- [ ] `grep -rn "kotlin\|minifyEnabled\|proguardFiles" app/build.gradle gradle/libs.versions.toml` 无输出
- [ ] `find app/src -name "*.kt"` 无输出
- [ ] `navigation` 与 `activity-ktx` 已从构建脚本移除
- [ ] `namespace` 与 `applicationId` 均为 `com.example.easytap`，全项目无 `autoclicker` 字样
- [ ] 白名单依赖可解析；`app/schemas/` 已生成并提交
- [ ] Manifest 含 `.core.App`、4 项权限（含 `FOREGROUND_SERVICE_SPECIAL_USE`）、3 个 Service
- [ ] 两个 Activity 均声明 `configChanges`
- [ ] 主题为 `Theme.Material3.Light.NoActionBar`，无 `values-night`，无模板紫色
- [ ] `StrictMode` 开启时无主线程磁盘/网络违规
- [ ] release 包：取点建一个含滑动的方案 → 杀进程重启 → 回放坐标正确（验证 keep 生效）
- [ ] 平板旋转：不崩溃、不白屏、Toolbar 未被状态栏遮挡、底部列表未被手势条遮挡

---

## M02 · 数据层（B1）

**文件**：`data/**`、`AppDatabase`
结构定义见 `02-data-model.md`，本模块只补实现约束。

### 1. Room 三件套

- `AppDatabase` 单例在 `App.onCreate()` 用 `applicationContext` 初始化；`exportSchema = true`。
- 开发阶段 `fallbackToDestructiveMigration()`，不写 `Migration`；正式发布前移除。
- 关闭主线程查询（不调用 `allowMainThreadQueries()`）。
- `GestureEventEntity` 的外键 `onDelete = CASCADE` + `@Index("scheme_id")`。
- `replaceEvents` 用 `@Transaction`：先 `deleteByScheme` 再批量 `insertAll`。

### 2. `SchemeRepository`

按 `04-api-contracts.md §7` 实现，重点：

- `createScheme()` **在此单点判方案上限**：`countSchemes() >= 20` → 返回 `0`，不写库；否则以当前 `ScreenMetrics.orientation/displayWidth/displayHeight` 写入 `recorded_*`，`repeatCount = 1`、`createdAt = updatedAt = now`。
- `observeSchemes()` 用 `@Transaction` 查询并映射为 `Scheme`，按 `created_at DESC`。
- `saveEvents()`：先校验方向（`checkScreenMatch`），再按传入顺序重排 `orderIndex = 0..n-1`，整体替换；完成后 `TaskCenter.refreshCurrent()`。
- `appendEvents()`：取 `max(order_index) + 1` 起追加；完成后 `refreshCurrent()`。
- `updateSchemeCount()`：`clamp(1, 99)` 后写库并 `refreshCurrent()`。
- `renameScheme()` / `deleteScheme()` 后同样 `refreshCurrent()`；`deleteScheme()` 若被删的是当前任务，级联 `TaskCenter.clear()`。
- `checkScreenMatch()` 读内存缓存的方案头信息（不查库），主线程可调；`recorded_* == 0` 返回 `UNKNOWN` 并记 `w`。
- 所有写操作与 `loadXxxSync` 必须在 `Executors.io()`。

### 3. `TaskCenter`

按 `04-api-contracts.md §11` 实现：

- 状态存 `SharedPreferences`（`sp_task_center`），key 见 `02-data-model.md §7`。
- `load()` / `validateOnStartup()` 在 io 线程读库并缓存 `Scheme` 快照；`current()` 只读缓存。
- **LiveData 线程安全**：主线程 `setValue`，子线程 `postValue`。删除方案在 io 线程触发 `clear()`，直接用 `setValue` 会崩。
- 快照失效（id 不一致）时 `current()` 返回 `null`，由 UI 观察 `currentIdLive()` 处理，**不在 getter 内改状态**。

### 4. Definition of Done

- [ ] 方案增删改查、事件全量替换与追加、级联删除均正确
- [ ] 第 21 个方案 `createScheme()` 返回 0 且库中仍为 20 条
- [ ] `observeSchemes()` 按 `created_at DESC`；编辑任一方案后顺序不变
- [ ] 方向不匹配时 `saveEvents` / `appendEvents` 拒绝写入
- [ ] 删除当前任务后 `currentId == 0`、列表自动刷新
- [ ] `StrictMode` 下无主线程 DB 访问
- [ ] 单测覆盖 `Converters` 往返、脏 `type` 降级、`orderIndex` 重排

---

## M03 · 权限中心（B2）

**文件**：`permission/PermissionCenter.java`、`permission/PermissionState.java`

### 1. 职责

- 统一检测无障碍（开关 + 服务就绪）、悬浮窗、通知三类权限。
- 提供跳转系统设置页与申请通知权限的能力。
- 以 LiveData 暴露 `PermissionState`，**只供首页权限提示条使用**。

### 2. 检测实现

| 权限 | 实现 |
|---|---|
| 无障碍开关 | `isAccessibilitySwitchOn(ctx)`：读 `ENABLED_ACCESSIBILITY_SERVICES`，按 `:` 拆分后比对 `包名/完整类名`；返回 `null` 视为未开启 |
| 服务就绪 | `AutoClickAccessibilityService.isConnected()` |
| 悬浮窗 | `SDK_INT < 23 || Settings.canDrawOverlays(ctx)` |
| 通知 | `SDK_INT < 33 || checkSelfPermission(POST_NOTIFICATIONS) == GRANTED` |

`PermissionState` 为不可变类，字段 `final`，提供 `canRun()` / `canFloat()` / `canPickPoint()`。

### 3. 刷新时机

| 时机 | 调用 |
|---|---|
| `MainActivity.onResume()` | `refresh()` |
| `SchemeDetailActivity.onResume()` | `refresh()`（用于取点前判断，不渲染提示条） |
| `SettingsActivity.onResume()` | `refresh()` |
| `onServiceConnected()` / `onUnbind()` | `refresh()` |
| 配置变更后 | `refresh()` |
| `onRequestPermissionsResult` | `refresh()`（无论允许/拒绝） |

> 系统设置页无可靠回调，统一 `onResume` 刷新；**不要**改成 `registerForActivityResult` 等结果。

### 4. 跳转与通知请求

```java
public boolean gotoAccessibilitySettings(Context ctx) {
    Intent it = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    try { ctx.startActivity(it); return true; }
    catch (ActivityNotFoundException e) { LogX.e(TAG, "no a11y settings", e); return false; }
}

public boolean gotoOverlaySettings(Context ctx) {
    if (Build.VERSION.SDK_INT < 23) return false;
    Intent it = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:" + ctx.getPackageName()));
    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    try { ctx.startActivity(it); return true; }
    catch (ActivityNotFoundException e) { LogX.e(TAG, "no overlay settings", e); return false; }
}
```

通知权限流程（`01-foundation.md §B5`）：

1. `SDK_INT < 33` → 直接返回 false（无需申请）。
2. 未永久拒绝 → `ActivityCompat.requestPermissions(act, {POST_NOTIFICATIONS}, reqCode)`。
3. 已永久拒绝 → `gotoNotificationSettings(act)`（`ACTION_APP_NOTIFICATION_SETTINGS` + `EXTRA_APP_PACKAGE`），失败退化到 `ACTION_APPLICATION_DETAILS_SETTINGS`。
4. 请求结果回调后 `refresh()`；拒绝时 Toast `perm_notify_missing`。

**禁止在启动、`onCreate`、播放前自动弹权限框。**

### 5. UI 联动

- 首页权限提示条由 `state()` 驱动，只显示未授予的行（`06-ui-testing.md §A2.2`）。
- `canRun() == false` → 不影响任何按钮的启用状态（详情页不提示、不禁用）；点击「开始」时才 Toast `perm_a11y_missing`。
- `canFloat() == false` → 悬浮窗不显示；悬浮球开关点击后弹回 + Snackbar `perm_overlay_missing`。
- `canPickPoint() == false` → 取点入口点击后 Snackbar `perm_overlay_missing` + 「去开启」。
- 跳转失败 → Snackbar `perm_settings_unavailable`；从设置页返回仍未授予 → `perm_still_missing`。

### 6. `SettingsActivity`

- `accessibility_service_config.xml` 的 `settingsActivity` 指向本页全限定名。
- 极简页：`settings_title`；分组 `settings_section_about`（`settings_about_app`）、`settings_section_help`（`settings_help_a11y`）。
- **不承载任何开关或配置项**（悬浮球开关在首页）。
- 根布局走 `EdgeToEdge.apply()`；`onResume` 调 `refresh()`。

### 7. Definition of Done

- [ ] 三项权限状态与系统设置一致，从设置页返回自动刷新
- [ ] 无障碍「开关已开未绑定」→ `canRun() == false`，首页显示 `perm_a11y_starting`
- [ ] 通知权限：13 以下恒通过；13+ 点击「去开启」能弹系统框并回写状态；永久拒绝时跳通知设置页
- [ ] 所有 `startActivity` 有 `try-catch`，无 `ActivityNotFoundException` 崩溃
- [ ] 状态类只含 `canRun` / `canFloat` / `canPickPoint` 三个判定方法
- [ ] 无 Kotlin、无硬编码中文

---

## M04 · 无障碍服务（B3）

**文件**：`service/AutoClickAccessibilityService.java`、`res/xml/accessibility_service_config.xml`

### 1. 职责

- 系统绑定服务，唯一持有 `dispatchGesture` 能力。
- 对外暴露「是否就绪」与「派发手势」。
- **不含业务逻辑**：不读库、不做循环、不认识 `Scheme`。
- 服务断开时通过注册的 `Runnable` 通知引擎（**不 import `SchemeExecutor`**，避免 B3 依赖 B4）。

### 2. 类骨架

```java
public final class AutoClickAccessibilityService extends AccessibilityService {
    private static final String TAG = "A11yService";
    private static volatile AutoClickAccessibilityService sInstance;
    private static volatile boolean sConnected;
    private static volatile Runnable sOnDisconnect;

    public static boolean isConnected() { return sInstance != null && sConnected; }
    public static AutoClickAccessibilityService instance() { return sInstance; }
    public static void setOnDisconnectListener(@Nullable Runnable l) { sOnDisconnect = l; }

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        sInstance = this; sConnected = true;
        PermissionCenter.get(this).refresh();
    }

    @Override public boolean onUnbind(Intent intent) {
        sInstance = null; sConnected = false;
        Runnable l = sOnDisconnect;
        if (l != null) Executors.main().post(l);
        PermissionCenter.get(this).refresh();
        return super.onUnbind(intent);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { /* 空实现，仅判活 */ }
    @Override public void onInterrupt() { LogX.w(TAG, "onInterrupt"); }

    public boolean dispatch(GestureDescription desc, GestureResultCallback cb, Handler handler) {
        if (sInstance == null || !sConnected || desc == null) return false;
        try {
            boolean ok = sInstance.dispatchGesture(desc, cb, handler == null ? Executors.main() : handler);
            if (!ok) LogX.w(TAG, "dispatchGesture returned false");
            return ok;
        } catch (IllegalStateException e) {   // canPerformGestures 未声明
            LogX.e(TAG, "dispatchGesture IllegalStateException", e);
            return false;
        }
    }
}
```

### 3. 边界

| 情况 | 处理 |
|---|---|
| 用户关闭无障碍服务 | `onUnbind` → 回调注册方 → `SchemeExecutor.stop()` + Toast `run_a11y_disconnected` |
| 服务被系统杀死后重启 | `onServiceConnected` 重新赋值；播放状态不恢复 |
| `dispatchGesture` 返回 false | 记 `w`，回调 `onError`，不重试 |
| `dispatchGesture` 抛 `IllegalStateException` | try-catch + `LogX.e` + 返回 false，不崩溃 |
| 同时派发多个手势 | 不排队；由引擎保证串行 |
| 屏幕旋转 | 本模块不感知；取消逻辑在 `SchemeExecutor`（`RotationWatcher`） |

### 4. Definition of Done

- [ ] `accessibility_service_config.xml` 含 `canPerformGestures="true"` 与 `description`
- [ ] `settingsActivity` 全限定名为 `com.example.easytap.ui.SettingsActivity`
- [ ] Manifest 中服务含 `BIND_ACCESSIBILITY_SERVICE` 与 `meta-data`
- [ ] `isConnected()` 在开关打开前后返回值正确
- [ ] 关闭服务后 `dispatch()` 返回 false 且不崩溃
- [ ] 断开回调被触发
- [ ] `grep -n "SchemeExecutor" service/AutoClickAccessibilityService.java` 无输出
- [ ] 真机：系统设置页能看到服务名与描述，点「设置」能跳回本 App

---

## M05 · 手势引擎（B4）

**文件**：`engine/GestureBuilder.java`、`engine/GestureEngine.java`、`engine/SchemeExecutor.java`

| 类 | 职责 |
|---|---|
| `GestureBuilder` | 纯函数：`GestureEvent` → `GestureDescription`（`WAIT` 不经过） |
| `GestureEngine` | 执行**单个事件**（延迟 + 派发 / `WAIT` 等待） |
| `SchemeExecutor` | 编排**整个方案**：顺序、轮数、停止 |

### 1. `GestureBuilder`

```java
if (event.type == GestureType.WAIT) throw new IllegalArgumentException("WAIT has no gesture");
if (event.points == null || event.points.isEmpty()) throw new IllegalArgumentException("empty points");

long duration = Math.max(1, Math.min(event.durationMs, maxFor(event.type)));  // 上限见 R2
Path path = new Path();
GesturePoint p0 = event.points.get(0);
path.moveTo(p0.x, p0.y);
for (int i = 1; i < event.points.size(); i++) path.lineTo(event.points.get(i).x, event.points.get(i).y);
if (event.points.size() == 1) path.lineTo(p0.x, p0.y);   // CLICK 原地
return new GestureDescription.Builder()
        .addStroke(new GestureDescription.StrokeDescription(path, 0, duration))
        .build();
```

只使用单指单 Stroke。

### 2. `GestureEngine`

```
run(event, index, cb, onComplete):
  若 canceled → onComplete 并返回
  等待 delaySeconds × 1000（Executors.timer，保存 ScheduledFuture）
  IF type == WAIT:
      onEventStart → 等待 durationMs → onEventFinish → onComplete   // 不派发
  ELSE:
      onEventStart
      dispatch(build(event)) → onCompleted: onEventFinish → onComplete
                             → onCancelled: onError → onComplete
```

约束：

- 延时统一 `Executors.timer().schedule`，**禁止 `Thread.sleep`**。
- 每次派发前重新检查 `isConnected()` 与 `canceled`。
- `onCompleted` 可能不在主线程 → `Executors.main().post()` 后继续。
- 派发超时 8 秒无回调 → 记 `w`，强制下一步。
- `cancel()` 不中断已派发手势，但必须取消挂起的 `ScheduledFuture`。
- `reset()` 是唯一清除取消标记的入口。

### 3. `SchemeExecutor`

状态机：`IDLE ──start()──> RUNNING ──(完成/停止/断连)──> IDLE`

```java
public boolean start(Context ctx, long schemeId) {
    if (running) stop();                                    // R10-4 抢占
    if (!PermissionCenter.get(ctx).current().canRun()) { state = stopped(perm_a11y_missing); return false; }
    if (SchemeExecutor.isPicking()) { state = stopped(run_picking_busy); return false; }

    Executors.io().execute(() -> {
        Scheme scheme = repo.loadScheme(schemeId);
        if (scheme == null || scheme.events.isEmpty()) { post(hint = run_empty); return; }
        if (mismatch(repo.checkScreenMatch(schemeId)))  { post(hint = run_screen_mismatch); return; }
        for (GestureEvent e : scheme.events) {
            if (e.type == GestureType.WAIT) continue;        // R8-3：WAIT 跳过坐标校验
            if (!ScreenMetrics.inScreen(ctx, e.points.get(0).x, e.points.get(0).y)) {
                post(hint = run_out_of_screen); return;
            }
        }
        Executors.main().post(() -> {
            RunnerForegroundService.start(ctx, scheme.name);
            gestureEngine.reset();                          // 取消标记只在这里清
            begin(scheme);
        });
    });
    return true;   // 已受理；最终成败看 state()
}
```

轮次执行：

```java
private void runRound() {
    if (!running) { finish(); return; }
    setState(runningState("round " + currentRound));
    runEventAtIndex(0);
}

private void runEventAtIndex(int i) {
    if (!running) { finish(); return; }
    if (i >= events.size()) {
        if (currentRound >= scheme.repeatCount) { finish(); return; }
        currentRound++;
        runRound();                       // 轮与轮之间立即衔接
        return;
    }
    currentEventIndex = i;
    gestureEngine.run(events.get(i), i, cb, () -> runEventAtIndex(i + 1));
}
```

`stop()`：`running = false` → 取消轮次 future → `gestureEngine.cancel()` → 停前台服务 → 500ms 内推送 `stopped(run_stopped)`；保留 `scheme` 引用直到 `finish()` 清理。

注册与外部取消：

- `get()` 时 `setOnDisconnectListener(() -> { stop(); toast(run_a11y_disconnected); })`。
- `get()` 时 `RotationWatcher.register(deg -> { if (isRunning()) { stop(); cancelListener(run_rotate_stopped); } })`。
- 抢占时 `cancelListener(run_preempted)`。

### 4. 边界

| 情况 | 处理 |
|---|---|
| 执行中服务被关闭 | `stop()`，hint `run_a11y_disconnected` |
| 执行中方案被删除 | 已加载快照继续执行；结束后不再可用 |
| 执行中用户修改方案 | 不生效（快照），UI 只读（R5-6） |
| 事件数为 0 | R8 拦截 |
| 屏幕旋转 | `RotationWatcher` → `stop()` + 清通知 + `run_rotate_stopped` |

### 5. Definition of Done

- [ ] `GestureBuilder` 覆盖 CLICK / SWIPE；`WAIT` 抛异常
- [ ] `WAIT` 只等待不派发，含等待事件的方案能跑完
- [ ] `delaySeconds` 秒 → 毫秒换算只做一次
- [ ] 循环 5 次、第 2 轮停止 → 剩余轮次不执行
- [ ] 通知显示 `notif_runner_title`，轮次随执行更新
- [ ] 旋转后播放取消且通知不残留
- [ ] 方向不匹配时拒绝播放并给出 `run_screen_mismatch`
- [ ] 主线程无阻塞（StrictMode 无 `DiskRead` / `Network`）

---

## M06 · 首页（B5）

**文件**：`ui/MainActivity.java`、`ui/adapter/SchemeAdapter.java`、`res/layout/activity_main.xml`、`res/layout/item_scheme.xml`

布局与视觉见 `06-ui-testing.md §A2`。

### 1. 结构要点

- 根布局 `CoordinatorLayout`：`MaterialToolbar`（标题 + 悬浮球开关）+ 权限条 + `RecyclerView` + `FloatingActionButton`。
- `RecyclerView`：`clipToPadding=false`、`paddingBottom=88dp`（保证最后一项的按钮不被 FAB 遮挡）；**不实现滚动隐藏 FAB**。
- FAB：`bottom|end`，margin 16dp；`OnClickListener` 需 300ms 防抖。
- 权限条为自定义 `LinearLayout`（三行按需 `VISIBLE`），整体由 `PermissionState` 驱动。

### 2. 数据流

```
onCreate:
  PermissionCenter.get(this).state().observe(this, this::renderPermissionBar)
  SchemeRepository.get(this).observeSchemes().observe(this, list -> {
      adapter.submitList(list);
      emptyView.setVisibility(list.isEmpty() ? VISIBLE : GONE);
      toolbarTitle = getString(R.string.scheme_list_title, list.size());
      fabEnabled  = list.size() < 20;      // 仅影响视觉，点击仍会提示上限
  })
  TaskCenter.get(this).currentIdLive().observe(this, adapter::setCurrentId)

onResume:
  PermissionCenter.get(this).refresh()
  FloatWindowService.hide(this)

onStop:
  if (!App.isForeground() && floatBallEnabled && canFloat && !PointPicker.isPicking())
      FloatWindowService.show(this)
```

### 3. 交互

| 操作 | 实现 |
|---|---|
| FAB | io 线程 `createScheme(scheme_unnamed)`；返回 0 → Toast `scheme_limit_reached`；否则 `TaskCenter.load(id)` + `startActivity(detail)` |
| Item 主体 / 「载入」 | `TaskCenter.load(id)` → 进入详情页（当前任务也跳转） |
| 「删除」 | `MaterialAlertDialogBuilder` 二次确认 → io `deleteScheme(id)` → Toast `common_deleted` |
| 悬浮球开关 | 无权限 → 弹回 + Snackbar；有关闭时 `FloatWindowService.hide()` |
| 权限条「去开启」 | 按行调 `PermissionCenter` 对应方法 |

### 4. `SchemeAdapter`

- 当前任务：方案名前 8dp 主色圆点（`View.VISIBLE/GONE`），`payload` 局部刷新避免整表重绘。
- 名称 `maxLines=1`、`ellipsize=end`；副标题 `scheme_meta`。
- 两个按钮 `minWidth=44dp`、`minHeight=36dp`，保证可点。

### 5. 边界

| 情况 | 处理 |
|---|---|
| 连续点 FAB | 300ms 内只处理一次 |
| 当前任务被删 | 指针清零，圆点消失 |
| 列表为空 | 空态显示，FAB 仍可点 |
| 列表 20 项 | FAB 点击提示上限，不创建 |
| 平板旋转 | `configChanges` 不重建；`refresh()` + insets 重算 |

### 6. Definition of Done

- [ ] 首页只有 Toolbar + 权限条 + 列表 + FAB
- [ ] 三行权限按需出现、全部满足时整条 `GONE`
- [ ] FAB 新建后直接进入详情页，且新方案为当前任务
- [ ] 第 21 个方案提示 `scheme_limit_reached`，不创建
- [ ] 点击 Item / 「载入」均进入详情页并设为当前任务
- [ ] 滚到最后一页时最后一项的「载入/删除」不被 FAB 遮挡
- [ ] 滚动列表 FAB 不隐藏
- [ ] 删除有二次确认；删当前任务后指针清零
- [ ] 列表按 `created_at DESC`，编辑后顺序不变
- [ ] 无 Kotlin；文案全走 key；StrictMode 无主线程 DB

---

## M07 · 方案详情页（B6）

**文件**：`ui/SchemeDetailActivity.java`、`ui/adapter/EventAdapter.java`、`ui/view/CountStepperView.java`、`res/layout/activity_scheme_detail.xml`、`res/layout/item_event.xml`、`res/layout/dialog_count_input.xml`、`res/layout/dialog_wait_input.xml`

布局与视觉见 `06-ui-testing.md §A3`。

### 1. 进入与加载

```java
long id = getIntent().getLongExtra(EXTRA_SCHEME_ID, 0L);
if (id == 0L) { toast(scheme_not_found); finish(); return; }
TaskCenter.get(this).load(id);                    // 幂等：已是当前任务则只刷新快照
// 观察列表并过滤本方案，事件增删后自动刷新
repo.observeSchemes().observe(this, list -> {
    Scheme s = findById(list, id);
    if (s == null) { toast(scheme_not_found); finish(); return; }
    render(s);
});
```

- `onResume`：`PermissionCenter.refresh()` + `FloatWindowService.hide(this)`（只为取点前判断，**不渲染提示条**）。
- `onStop`：`!App.isForeground()` 且开关开且未取点 → `FloatWindowService.show(this)`。

### 2. 标题编辑

- 非编辑态 `TextView`（`maxLines=3`、`ellipsize=end`、`gravity=start`）；编辑态切换为 `EditText`。
- `setFilters(new InputFilter.LengthFilter(15))`；`TextWatcher` 更新 `scheme_name_counter`。
- `IME_ACTION_DONE` 与失焦都走 `commitTitle()`：

```java
String name = input.getText().toString().trim();
if (name.isEmpty()) { toast(scheme_name_empty); resetTitle(); return; }
if (!name.equals(current.name)) Executors.io().execute(() -> repo.renameScheme(id, name));
exitEditMode();
```

- 播放中点击标题只 Toast `scheme_running_readonly`。

### 3. 事件列表

- `EventAdapter` + `ItemTouchHelper.SimpleCallback(UP | DOWN, RIGHT)`。
- `onSwiped`：从内存列表移除 → `saveEvents()`（io）→ Snackbar `common_deleted` + `common_undo`（4s）；撤销把 `GestureEvent` 插回原 `orderIndex` 再 `saveEvents()`。
- `onMove`：交换内存列表并 `notifyItemMoved`；`clearView` 时统一重排 + 一次 `saveEvents()`。
- 播放中 `isItemViewSwipeEnabled()` / `isLongPressDragEnabled()` 返回 false，点击只 Toast。
- 描述文本用 `event_desc_click` / `event_desc_swipe` / `event_desc_wait`，坐标 `Math.round`。

### 4. 增加等待事件

```java
if (events.size() >= 50) { toast(event_limit_reached); return; }   // R5-2
// 弹窗：默认 0.5，suffix common_seconds，最多 1 位小数
float sec = parse(input);
if (sec < 0.1f) { toast(event_wait_min); return; }
if (sec > 99.9f) { toast(event_wait_max); return; }
GestureEvent ev = new GestureEvent(0, id, events.size(), WAIT,
        Collections.emptyList(), Math.round(sec * 1000), 0f);
events.add(ev);
repo.saveEvents(id, events);      // 整体替换，仍然做方向校验
```

`WAIT` 无坐标，不参与坐标校验，但整份 `saveEvents` 仍需方向匹配。

### 5. 循环次数 `CountStepperView`

- 自绘组合控件：`[−] [数字] [+]`；对外 `setValue(int)`、`getValue()`、`setOnValueChanged(Listener)`、`setEnabled(boolean)`。
- 内部 clamp 1~99，越界回调 Toast key（`loop_limit` / `loop_min`）；
- 点击数字 → 输入弹窗（`loop_input_title` / `loop_input_hint`），校验 `loop_invalid`；
- **详情页与悬浮窗共用同一实现**，禁止各写一套。
- 值变化后调用方立即 `updateSchemeCount(id, n)`（io）。

### 6. 全屏添加手势

```java
if (!PermissionCenter.canDrawOverlays(this)) { snackbar(perm_overlay_missing, 去开启); return; }
if (SchemeExecutor.get().isRunning() && runningSchemeId == id) { toast(float_running_block_pick); return; }
SchemeRepository.ScreenMatch m = repo.checkScreenMatch(id);
if (m != MATCH && m != UNKNOWN) { toast(pick_screen_mismatch); return; }
moveTaskToBack(true);
PointPicker.start(this, id, current.events, callback);
```

- `onFinished`：io `saveEvents(id, events)` → Toast `pick_saved` → `Intent(REORDER_TO_FRONT)` 回本页。
- `onCancelled`：恢复悬浮窗，不拉前台。

### 7. 右上菜单与只读态

- 菜单唯一项 `scheme_action_delete` → 二次确认 → `deleteScheme(id)` → `finish()`。
- 观察 `state()`：`running && runningSchemeId == id` 时显示 `scheme_running_readonly` 提示条，标题 / 列表 / 按钮 / 循环控件全部禁用；结束后恢复。

### 8. 边界

| 情况 | 处理 |
|---|---|
| `EXTRA_SCHEME_ID` 缺失或方案已删 | Toast `scheme_not_found` → `finish()` |
| 编辑标题时旋转 | 不重建 Activity，输入保留 |
| 撤销时原位置被占用 | clamp 到末尾 |
| 取点保存时方向不匹配 | Toast `pick_screen_mismatch`，原事件不变 |
| 播放中到达 | 整页只读 |
| 无障碍掉线 | **不提示、不禁用**，仅播放时校验 |

### 9. Definition of Done

- [ ] 三种入口均能进入，标题与事件列表正确
- [ ] 标题 15 字硬限制 + 计数；回车保存；空名拦截；3 行左对齐无跑马灯
- [ ] 事件项格式正确；右滑删除 + 撤销；长按换位落库
- [ ] 第 51 个事件被拦（等待事件与取点两处）
- [ ] 等待事件 0.1~99.9 校验、默认 0.5、追加末尾
- [ ] 循环控件与悬浮窗行为一致（共用 `CountStepperView`）
- [ ] 播放中整页只读并显示提示条
- [ ] 取点完成后自动回到本页
- [ ] 无障碍掉线时本页无任何提示
- [ ] 无 Kotlin、无硬编码中文

---

## M08 · 全屏取点（B7）

**文件**：`record/PointPicker.java`、`record/PointPickerOverlay.java`、`ui/view/PointMarkerView.java`、`ui/view/PathLayerView.java`

视觉与交互见 `06-ui-testing.md §A5`，规则见 `03-domain-rules.md R11`。

### 1. 为什么用 Overlay

透明 Activity 位于本 App 任务栈，下层显示的是本 App 页面，看不到目标应用按钮位置。因此必须 `moveTaskToBack(true)` + `WindowManager` 全屏 Overlay。该能力依赖悬浮窗权限。

### 2. Window 规格

```java
WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
        MATCH_PARENT, MATCH_PARENT,
        Build.VERSION.SDK_INT >= 26 ? TYPE_APPLICATION_OVERLAY : TYPE_PHONE,
        FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_IN_SCREEN | FLAG_FULLSCREEN,
        PixelFormat.TRANSPARENT);
```

| 层次 | 内容 |
|---|---|
| L0 | `PathLayerView`：SWIPE 轨迹 + 起点圆 + 终点圆 + 箭头（不消费触摸） |
| L1 | 遮罩 `#4D000000`（消费触摸用于取点） |
| L2 | `PointMarkerView`：CLICK 序号圆点（可拖动） |
| L3 | 顶部条（`paddingTop = safeAreaInsets()[0]`，内容高 48dp） |
| L4 | 类型 Chip（点击 / 滑动） |
| L5 | 倒计时提示卡片（`clickable=false`） |

- 顶部条触摸排除区用 `header.getBottom()` 动态取值，**不要写死**数值。

### 3. 双坐标系

```java
private final int[] rootLoc = new int[2];

onTouchEvent:
    getLocationOnScreen(rootLoc);
    float screenX = ev.getRawX(), screenY = ev.getRawY();
    float localX  = screenX - rootLoc[0], localY = screenY - rootLoc[1];
```

- 写入 `GestureEvent` 的坐标用 `getRawX/getRawY`；
- 标记 `leftMargin/topMargin`、命中测试用局部坐标；
- `onAttachedToWindow → post(this::rebuildMarks)` 校准一次。

### 4. 事件生成

| Chip | 手势 | 生成 |
|---|---|---|
| 点击 | 轻点（位移 < 16px） | `CLICK`，points = [该点]，`durationMs = 80` |
| 滑动 | 按下→拖动→抬起（位移 ≥ 16px） | `SWIPE`，points = [起点, 终点]，`durationMs = clamp(actual, 50, 10000)` |
| 滑动 | 轻点 | 忽略 + Toast `pick_swipe_need_drag` |

- 新增前判 `events.size() >= 50` → Toast `event_limit_reached`，不新增。
- `delaySeconds`：首个 0；后续 `round((now - lastAddTime)/1000, 1)`。
- 越界（`inScreen == false`）→ 不新增 + Toast `pick_out_of_screen`。

### 5. `WAIT` 事件的处理（关键）

- 初始化时把已有事件分为两组：`touchEvents`（CLICK/SWIPE，参与渲染与增删改）与 `waitEvents`（WAIT，保持原有相对顺序）。
- **`WAIT` 不绘制、不提示、不占位、不参与撤销计数**。
- 完成时合并：`WAIT` 锚定在「它前面最近的触摸类事件」之后（该触摸事件被删则继续向前找，找不到则置于最前）；触摸类事件按当前顺序排列，最后统一重排 `orderIndex`（0..n-1 连续）整体回传。
- 若实现为「只回传触摸事件」会**静默删除所有等待事件**，属严重缺陷。

### 6. 标记与轨迹

- 拖动：实时更新坐标；SWIPE 整体平移起点与终点，`invalidate()` 重绘。
- 长按 500ms 删除 → 移除 → Toast `pick_deleted`；删除后把 `consumedLongPress` 置 true，`ACTION_UP` 时若为 true 则**不再新增点**。
- 「撤销」：维护快照栈（每次新增/删除/拖动前 push 一份 `touchEvents` 副本），撤销回退并重绘。

### 7. 倒计时提示

- `Handler` 每 1000ms 递减 `remainSec`（初值 120），刷新 `pick_hint_countdown`。
- 任意触摸 → 隐藏提示、重置空闲计时；空闲 15 秒 → 重现。
- `remainSec <= 10` → 文字色 `#EF4444`。
- 到 0 → 走「完成」流程。

### 8. 退出与保存

```
完成 → removeView(try-catch) → 合并 WAIT → orderIndex 重排 → cb.onFinished(events)
     → 调用方 io 线程 checkScreenMatch + saveEvents
     → 详情页入口：REORDER_TO_FRONT 回详情页；悬浮窗入口：恢复悬浮窗
取消 → removeView → cb.onCancelled（丢弃，不保存）
旋转 → RotationWatcher → cancel()
超时/权限回收/进程被杀 → 必须 removeView
```

### 9. 边界

| 情况 | 处理 |
|---|---|
| 无悬浮窗权限 / 方案不存在 / 播放中 | 不进入，调用方提示 |
| 事件已达 50 | 可进入（可编辑已有点），新增时提示 |
| 取点中权限被回收 / 进程被杀 | `removeView`，遮罩不残留 |
| 与悬浮窗同时存在 | 互斥：进入前 hide，结束按开关恢复 |
| 屏幕旋转 | `cancel()` + 移除遮罩 + `pick_rotate_cancelled` |

### 10. Definition of Done

- [ ] 进入后 App 退到后台，遮罩与顶部条正常显示
- [ ] 顶部条不被状态栏遮挡，三个按钮均可点
- [ ] Chip 只有「点击」「滑动」
- [ ] 点击落点与标记圆心重合（像素级验证）
- [ ] 滑动显示轨迹 + 起点 + 终点 + 箭头
- [ ] 含 `WAIT` 的方案：取点层看不到等待事件，完成后等待事件仍在原位置
- [ ] 第 51 个点被拦（`event_limit_reached`）
- [ ] 标记可拖动、长按删除、撤销可回退；长按后抬手不新增
- [ ] 倒计时每秒刷新、触摸隐藏、15 秒重现、≤10 秒变红
- [ ] 完成/取消/旋转/超时四条路径都不残留遮罩
- [ ] 纯 Java；所有 WindowManager 操作有异常保护

---

## M09 · 悬浮窗（B8）

**文件**：`service/FloatWindowService.java`、`ui/view/FloatPanelView.java`、`ui/view/CollapsedStripView.java`

视觉见 `06-ui-testing.md §A4`，规则见 `03-domain-rules.md R12`。

### 1. Service 要点

```java
int type = Build.VERSION.SDK_INT >= 26
        ? LayoutParams.TYPE_APPLICATION_OVERLAY : LayoutParams.TYPE_PHONE;
WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
        w, h, type,
        LayoutParams.FLAG_NOT_FOCUSABLE
            | LayoutParams.FLAG_LAYOUT_NO_LIMITS
            | LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT);
lp.gravity = Gravity.TOP | Gravity.START;
lp.x = savedX; lp.y = savedY;
```

- `show()` 前必判 `Settings.canDrawOverlays(ctx)`。
- `addView` 前判 `v.getParent() != null` 跳过（重复 addView 抛 `IllegalStateException`）；`addView` / `removeView` / `updateViewLayout` 全部 try-catch。
- 前台服务：渠道 `easytap_float`、`IMPORTANCE_LOW`、`foregroundServiceType="specialUse"` + `<property ... easytap_float>`。
- Android 12+ 后台启动受限 → try-catch 降级为 `startService`。
- 无通知权限时通知不可见但服务照常运行（`01-foundation.md §B5`）。

### 2. 显示/隐藏

| 事件 | 动作 |
|---|---|
| 任意 Activity `onResume` | `hide()` |
| 任意 Activity `onStop` 且 `!App.isForeground()` | 开关开 + 有权限 + 未取点 → `show()` |
| 开关关闭 | 立即 `hide()` |
| 权限被撤销 | 不 show |
| 面板「关闭」/ 长条拖底 | 隐藏本次，不改开关 |
| 进程被杀 | 随 Service 消失 |

### 3. `FloatPanelView`

- 宽 232dp，`WRAP_CONTENT` 高；`#CC1F2126`、圆角 16dp、elevation 8dp。
- 三行信息 + 三等分按钮 + 底部行（切换方案 / 收起 / 关闭）；收起与关闭各 52×32dp、间距 12dp。
- `dispatchTouchEvent` 拦截任意触摸 → `InteractionListener.onInteraction()` 重置 8 秒计时。
- 拖动：在「当前任务」行的 `onTouchEvent` 里处理，`DragListener.onDrag(dx,dy)` → Service `updateViewLayout`；`onDragEnd` → 吸附 + 重新计时。
- 列表模式：隐藏信息行与按钮行，显示方案列表，底部按钮变 `common_back`；最多 220dp 可滚动。

```java
public void renderTask(String name, int count);   // 名称单行省略
public void renderStatus(String text);            // float_status_idle / float_status_running
public void setRunning(boolean running);          // 开始置灰 / 停止高亮
public void showSchemeList(List<Scheme> schemes, long currentId);
public void hideSchemeList();
public boolean isListMode();
```

### 4. `CollapsedStripView`

- 绘制 16×44dp 圆角长条，`onMeasure` 返回 48×64dp 热区（视觉内容贴所在侧边缘绘制，热区向内侧延伸）。
- `Listener.onClick()` → 展开；`onDrag*` → 移动；`onDragEnd()` → 吸附或关闭。
- `lp.y` clamp 在 `[insets[0], displayHeight - h - insets[1]]`。
- 3 秒无交互 `alpha = 0.55`，触摸恢复 1.0。

### 5. 状态同步

- `SchemeExecutor.setStateListener()`：运行中 → 开始置灰 / 停止高亮 / 状态行 `float_status_running`；空闲 → `float_status_idle`。
- 观察 `TaskCenter.currentIdLive()` → 刷新当前任务与循环次数。
- **刷新必须校验快照 id**：`current()` 可能还是上一个任务的快照（`load()` 异步读库），id 不一致时以库为准重建，否则切换方案后名称显示旧值。

### 6. 收起 / 关闭 / 拖底关闭

- 收起：`panelCollapsed = true`，`removeView(panel)` + `addView(strip)`，写 `SharedPreferences`。
- 关闭：`hide()` + Toast `float_closed`（仅拖底路径）。
- 拖底关闭判定只在收起态：松手时中心距底 < 10% 屏高且 `|dy| > |dx|` → 关闭；展开态只 clamp。

### 7. 边界

| 情况 | 处理 |
|---|---|
| 权限被撤销后 `show()` | 直接 return，记日志 |
| `addView` 抛 `BadTokenException` | 重试一次，仍失败放弃 |
| 当前任务被删 | 显示 `common_unspecified`，点开始提示 `float_no_current_hint` |
| 屏幕旋转 | 用新 insets 重算并吸附；播放由 `RotationWatcher` 取消 |
| 取点中被拉起 | 不允许（`show()` 内判 `PointPicker.isPicking()`） |
| 循环到 99 | Toast `loop_limit` |

### 8. Definition of Done

- [ ] 退出显示、回前台隐藏、再退出再显示，无闪烁
- [ ] 面板只有 开始 / 停止 / 编辑点
- [ ] 当前任务超长显示省略号
- [ ] 状态行两个数字不被截断
- [ ] 循环次数与详情页完全一致（共用 `CountStepperView`）
- [ ] 停止在任意轮次立即生效
- [ ] 切换方案 ✓ 正确，切换后名称/次数同步
- [ ] 收起态为长条，可拖动、吸附、位置持久化
- [ ] 收起态拖底关闭；展开态拖底不关闭
- [ ] 8 秒无操作自动收起；点空白不收起
- [ ] 权限缺失时不显示且不崩溃
- [ ] 所有 `WindowManager` 操作有异常保护
