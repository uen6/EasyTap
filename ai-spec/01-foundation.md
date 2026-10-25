# 01 · 工程基础（技术栈 + 权限 + 编码规范）

> 三部分：**A · 技术栈与环境**、**B · 权限设计**、**C · 编码规范**。
> 构建配置的真源是工程文件本身（`gradle/libs.versions.toml`、`gradle/wrapper/gradle-wrapper.properties`、`app/build.gradle`）；本文件是摘录与说明，两者不一致时以工程文件为准并回头修订本文件。
> 包名唯一真源：`app/build.gradle` 的 `namespace` = **`com.example.easytap`**，任何文档不得另行声明。

---

## A · 技术栈与环境

### 1. 语言与构建

| 项 | 取值 |
|---|---|
| 开发语言 | **Java 11（源码级）** |
| 构建 | Gradle 9.4.x + AGP 9.2.x，Groovy DSL `build.gradle`（**禁止 `build.gradle.kts`**） |
| JDK | 17 |
| 依赖声明 | version catalog（`gradle/libs.versions.toml`），禁止在 `app/build.gradle` 硬编码版本字符串 |
| 视图绑定 | `buildFeatures { viewBinding true }` |
| 混淆 | AGP 9 的 `optimization {}` 块 + `app/src/main/keepRules/rules.keep`（**不存在 `proguard-rules.pro`**） |

#### 1.1 Gradle 红线

- ❌ `kotlin-android` 插件 / `org.jetbrains.kotlin.android` / `kotlinOptions {}` / `composeOptions {}`
- ❌ 直接声明 `kotlin-stdlib`（传递依赖不算，见 §3.2）
- ❌ `.kt` 源文件、`build.gradle.kts`、`dataBinding`、`synthetic`
- ❌ `minifyEnabled` / `proguardFiles`

提交前自检（均应无输出）：

```
grep -rn "kotlin\|minifyEnabled\|proguardFiles" app/build.gradle gradle/libs.versions.toml
find app/src -name "*.kt"
```

### 2. Android SDK

| 项 | 取值 | 理由 |
|---|---|---|
| `minSdk` | **24** | `dispatchGesture()` 自 API 24 起可用 |
| `targetSdk` | **36** | 上架要求 + 与工程现状一致 |
| `compileSdk` | **36.1**（`release(36) { minorApiLevel = 1 }`） | 与工程现状一致 |

支持设备：**手机 + 平板**（sw ≥ 600dp 可自由旋转）；不支持折叠屏（`README.md §4`）。

#### 2.1 targetSdk 36 强制行为变更

| # | 变更 | 强制要求 |
|---|---|---|
| **T1** | **预测性返回**：系统不再调用 `onBackPressed()`，也不分发 `KEYCODE_BACK` | 返回拦截一律用 `OnBackPressedDispatcher`（`androidx.activity`，Java 可调用）；**禁止重写 `onBackPressed()`** |
| **T2** | **edge-to-edge 强制**：应用绘制到系统栏之下，`windowOptOutEdgeToEdgeEnforcement` 在 API 36 已失效 | 每个 Activity 根布局消费 `WindowInsets`（`core.EdgeToEdge.apply()`）；悬浮窗 / 取点层边界用 `ScreenMetrics.safeAreaInsets()`，不得假设 `displayHeight` 已扣除导航栏 |
| **T3** | **大屏取消方向强制**：sw ≥ 600dp 上 `android:screenOrientation` 不生效 | 不得依赖 `screenOrientation` 保证竖屏；旋转安全由 `RotationWatcher` 取消播放/取点（R1-5）保证 |

### 3. 依赖白名单

> 表外依赖必须先向用户确认才能引入。版本以 `libs.versions.toml` 为真源。

| 类别 | 依赖（catalog 别名） | 版本 | 用途 |
|---|---|---|---|
| UI 基础 | `androidx.appcompat:appcompat`（`libs.appcompat`） | 1.6.1 | AppCompatActivity、兼容主题 |
| UI 组件 | `com.google.android.material:material`（`libs.material`） | 1.11.0 | Material3 主题、Button、Snackbar、Dialog、Switch |
| 列表 | `androidx.recyclerview:recyclerview`（`libs.recyclerview`） | 1.3.2 | 方案列表、事件列表 |
| 生命周期 | `lifecycle-viewmodel` / `lifecycle-livedata` | 2.7.0 | 跨模块状态 |
| Activity | `androidx.activity:activity`（**非 `-ktx`**） | 1.8.0 | `OnBackPressedDispatcher`、`ActivityResultLauncher` |
| 数据库 | `room-runtime` + `room-compiler`（`annotationProcessor`） | 2.6.1 | 方案与事件持久化 |
| JSON | `com.google.code.gson:gson` | 2.10.1 | `List<GesturePoint>` 的 TypeConverter |
| 注解 | `androidx.annotation:annotation` | 1.7.0 | `@NonNull` / `@Nullable` / `@MainThread` |
| 布局 | `androidx.constraintlayout:constraintlayout` | 2.1.4 | 布局约束 |
| 异步 | `java.util.concurrent`（JDK 内置） | — | 线程池、定时任务 |
| 测试 | `junit:junit` / `androidx.test.ext:junit` / `espresso-core` | 4.13.2 / 1.1.5 / 3.5.1 | 单测与仪器测试 |

#### 3.1 必须移除的依赖

| 依赖 | 理由 |
|---|---|
| `androidx.activity:activity-ktx` | 会传递引入 `kotlin-stdlib`；`activity`（非 ktx）已提供全部所需 Java API |
| `androidx.navigation:navigation-fragment` / `navigation-ui` | 无导航组件需求（页面跳转用显式 Intent），属死依赖 |

#### 3.2 Kotlin 库使用策略

1. 若同一能力存在非 `-ktx` 的 Java 等价物，一律用等价物。
2. 仅当某 Kotlin 库**不可替代**且功能必需时方可引入，且必须：先说明理由并获得确认；调用侧全部用 Java（不得用协程 / 扩展函数 / `object` / `data class` / 默认参数）；若 API 是 `suspend` 或依赖协程则视为不可替代性不成立。
3. **传递依赖**中出现 `kotlin-stdlib`（如 material 引起）**不算违规**；H1 约束的是「直接声明」与「编写 Kotlin 源码」。

### 4. 关键系统 API

| 能力 | API | 最低版本 |
|---|---|---|
| 注入手势 | `AccessibilityService#dispatchGesture(GestureDescription, Callback, Handler)` | 24 |
| 手势描述 | `GestureDescription.Builder`、`StrokeDescription(Path, startTime, duration)` | 24 |
| 无障碍开关检测 | `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` | 3 |
| 跳转无障碍设置 | `Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)` | 3 |
| 悬浮窗 | `WindowManager.addView()` + `TYPE_APPLICATION_OVERLAY`（API ≤25 回退 `TYPE_PHONE`） | 26 |
| 悬浮窗权限 | `Settings.canDrawOverlays()` / `ACTION_MANAGE_OVERLAY_PERMISSION` | 23 |
| 前台服务 | `startForeground()` + `NotificationChannel` | 26 |
| 前台服务类型权限 | `FOREGROUND_SERVICE_SPECIAL_USE`（与 `FOREGROUND_SERVICE` 是两个独立权限） | 34 |
| 通知权限 | `POST_NOTIFICATIONS` 运行时权限 | 33 |
| 通知设置页 | `Settings.ACTION_APP_NOTIFICATION_SETTINGS` | 26 |
| 屏幕完整尺寸 | API 30+：`getCurrentWindowMetrics().getBounds()`；API 24–29：`Display.getRealMetrics()` | 30 / 24 |
| 系统栏 insets | `WindowInsetsCompat.getInsets(Type.systemBars())` | 全版本 |
| 返回拦截 | `OnBackPressedDispatcher` | 全版本（内部兼容） |
| 方向监听 | `ComponentCallbacks#onConfigurationChanged` | 1 |

> ❌ 禁止 `WindowMetricsCalculator`（属 `androidx.window:window`，不在白名单）。

### 5. 包结构（固定，禁止新增顶层包）

```
com.example.easytap
├── core/                 App / LogX / Executors / ScreenMetrics / RotationWatcher / EdgeToEdge
├── data/
│   ├── db/               AppDatabase / SchemeDao / GestureEventDao / Converters
│   │   └── entity/       SchemeEntity / GestureEventEntity
│   ├── repo/             SchemeRepository / TaskCenter
│   └── model/            Scheme / GestureEvent / GesturePoint / GestureType / RunnerState
├── service/              AutoClickAccessibilityService / FloatWindowService / RunnerForegroundService
├── engine/               GestureBuilder / GestureEngine / SchemeExecutor
├── record/               PointPicker / PointPickerOverlay
├── permission/           PermissionCenter / PermissionState
├── ui/
│   ├── MainActivity.java            首页
│   ├── SchemeDetailActivity.java    方案详情页
│   ├── SettingsActivity.java
│   ├── adapter/                      SchemeAdapter / EventAdapter
│   └── view/                         FloatPanelView / CollapsedStripView / PointMarkerView
│                                     / PathLayerView / CountStepperView
└── util/
```

### 6. 运行环境

- 真机 Android 7.0+。模拟器可用于功能验证，但**手势时序、悬浮窗保活、ROM 后台限制必须真机验证**。
- 需手动开启无障碍服务与悬浮窗权限。
- 平板（sw ≥ 600dp）需单独验证旋转行为、坐标边界、悬浮窗吸附、取点遮罩尺寸。

---

## B · 权限设计

### 1. 权限总表

| # | 权限 / 开关 | 类型 | 必需性 | 获取方式 | 缺失后果 |
|---|---|---|---|---|---|
| P1 | `BIND_ACCESSIBILITY_SERVICE` | Manifest 声明 + 系统开关 | **必需** | `ACTION_ACCESSIBILITY_SETTINGS` | 无法注入手势，核心能力不可用 |
| P2 | `SYSTEM_ALERT_WINDOW` | Manifest 声明 + 系统授权页 | **必需** | `ACTION_MANAGE_OVERLAY_PERMISSION` | 无悬浮窗、无法取点 |
| P3a | `FOREGROUND_SERVICE` | Manifest 声明 | 必需 | 安装即授予 | `startForeground()` 抛 `SecurityException` |
| P3b | `FOREGROUND_SERVICE_SPECIAL_USE` | Manifest 声明（API 34+） | 必需 | 安装即授予（normal） | 声明了 `specialUse` 却缺此权限 → `startForeground()` 抛 `SecurityException` |
| P4 | `POST_NOTIFICATIONS` | Manifest 声明 + 运行时申请（API 33+） | 条件必需 | `requestPermissions` / 通知设置页 | 前台服务通知不显示（播放态与「停止」入口不可见），**不阻塞播放** |

> P3a 与 P3b 是两个独立权限，必须同时声明。本 App 不申请 `INTERNET`、存储、位置、通讯录等任何无关权限（`README.md H6`）。

### 2. Manifest 声明

```xml
<uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />

<application android:name=".core.App" ...>

    <service
        android:name=".service.AutoClickAccessibilityService"
        android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE"
        android:exported="true">
        <intent-filter>
            <action android:name="android.accessibilityservice.AccessibilityService" />
        </intent-filter>
        <meta-data
            android:name="android.accessibilityservice"
            android:resource="@xml/accessibility_service_config" />
    </service>

    <service android:name=".service.FloatWindowService"
             android:exported="false"
             android:foregroundServiceType="specialUse">
        <property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
                  android:value="easytap_float" />
    </service>

    <service android:name=".service.RunnerForegroundService"
             android:exported="false"
             android:foregroundServiceType="specialUse">
        <property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
                  android:value="easytap_runner" />
    </service>
</application>
```

三处必须核对：

1. `android:name=".core.App"` —— 缺失则 `App.onCreate()` 永不执行：数据库未初始化、`isForeground()` 恒 false（悬浮窗在前台也弹出）。
2. `FOREGROUND_SERVICE_SPECIAL_USE` 权限存在（P3b），否则 `startForeground()` 运行期抛异常。
3. `<property>` 的 subtype 为 `easytap_*`。

### 3. 无障碍服务配置 `res/xml/accessibility_service_config.xml`

```xml
<accessibility-service xmlns:android="http://schemas.android.com/apk/res/android"
    android:description="@string/accessibility_service_description"
    android:accessibilityEventTypes="typeAllMask"
    android:accessibilityFeedbackType="feedbackGeneric"
    android:canPerformGestures="true"
    android:canRetrieveWindowContent="true"
    android:notificationTimeout="100"
    android:settingsActivity="com.example.easytap.ui.SettingsActivity" />
```

- `canPerformGestures="true"` 必须声明，否则 `dispatchGesture()` 抛 `IllegalStateException`。
- `description` 必须指向 `@string`（`accessibility_service_description`）。
- `settingsActivity` 必须写全限定类名。

### 4. 权限检测（唯一实现：`PermissionCenter`）

方法签名以 `04-api-contracts.md §1` 为准，**禁止在 UI 层散落检测逻辑**。

#### 4.1 无障碍（P1）

```java
public static boolean isAccessibilitySwitchOn(Context ctx) {
    String expected = ctx.getPackageName() + "/" + AutoClickAccessibilityService.class.getName();
    String enabled = Settings.Secure.getString(
            ctx.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
    if (enabled == null) return false;              // 部分 ROM 返回 null，视为未开启
    TextUtils.SimpleStringSplitter splitter = new TextUtils.SimpleStringSplitter(':');
    splitter.setString(enabled);
    while (splitter.hasNext()) {
        if (expected.equals(splitter.next())) return true;
    }
    return false;
}
```

两个状态必须区分：

- `SWITCH_ON`：设置开关已开（读 `Settings.Secure`，立即生效）；
- `SERVICE_READY`：服务实例已连接（`AutoClickAccessibilityService.isConnected()`）。

**只有两者同时为真才允许播放**。UI 上的已授予状态仅表示 `SWITCH_ON`；两者不一致时显示 `perm_a11y_starting`。

#### 4.2 悬浮窗（P2）

```java
public static boolean canDrawOverlays(Context ctx) {
    return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx);
}
```

#### 4.3 通知（P4，Android 13+）

```java
public static boolean canPostNotification(Context ctx) {
    return Build.VERSION.SDK_INT < 33
            || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
               == PackageManager.PERMISSION_GRANTED;
}
```

### 5. 通知权限（P4）完整流程

> 通知权限是三项权限中唯一的运行时权限，行为必须与另两项保持一致的「不打扰」策略：**不自动申请，只在用户点提示条时申请**。

| 环节 | 规定 |
|---|---|
| **用途** | 播放期间的前台服务通知（`notif_runner_title` + `notif_action_stop` 按钮）；悬浮窗服务通知。缺失时播放照常进行，但**通知栏看不到执行状态、也没有停止入口**（只能回到悬浮窗停止）。 |
| **声明** | Manifest 已声明 `POST_NOTIFICATIONS`（§2），无需运行时以外的额外配置。 |
| **检测** | `canPostNotification()`（§4.3）。API < 33 恒为 `true`，此时 UI **不显示**该行。 |
| **请求时机** | 首页权限提示条出现 `perm_notify_name` 行（13+ 且未授予）时，用户点 `perm_action_grant` 才请求。**禁止在启动、`onCreate`、播放前自动弹系统权限框**。 |
| **请求方式** | ① 若系统仍愿意展示弹窗（未永久拒绝）→ `ActivityCompat.requestPermissions(activity, {POST_NOTIFICATIONS}, REQ_NOTIFY)`；② 若已永久拒绝（`shouldShowRequestPermissionRationale` 为 false 且未授予）→ 跳 `Settings.ACTION_APP_NOTIFICATION_SETTINGS`（带 `EXTRA_APP_PACKAGE`）。 |
| **结果回调** | `onRequestPermissionsResult` 中无论允许/拒绝都调用 `PermissionCenter.refresh()`；拒绝时 Toast `perm_notify_missing`，提示条保持显示，**不重复自动弹窗**。 |
| **刷新时机** | 与另两项一致：`onResume()` / `onServiceConnected()` / `onUnbind()` / 旋转后（§6）。 |
| **UI 表现** | 首页权限条第三行：`⚠ perm_notify_name` + `perm_action_grant`；授予后该行消失；三行全部满足时整条 `GONE`。 |
| **系统设置页兜底** | `ACTION_APP_NOTIFICATION_SETTINGS` 不存在时（极少数 ROM）退化为 `ACTION_APPLICATION_DETAILS_SETTINGS`（应用详情页）。跳转失败 → Snackbar `perm_settings_unavailable`。 |
| **降级行为** | 通知渠道创建不依赖该权限（渠道可先建，通知在授权后自然出现）；`startForeground()` 在无通知权限时**不得抛异常中断播放**。 |

### 6. 状态模型与 UI 展示

```java
public final class PermissionState {
    public final boolean accessibility;   // SWITCH_ON
    public final boolean serviceReady;    // 服务已绑定
    public final boolean overlay;
    public final boolean notification;    // API<33 恒 true
    public boolean canRun();              // accessibility && serviceReady
    public boolean canFloat();            // overlay
    public boolean canPickPoint();        // overlay
}
```

- **权限提示条只在首页**；详情页不设提示条（`03-domain-rules.md R3-3`）。视觉与行顺序见 `06-ui-testing.md §A2.2`，文案见 `07-strings.md §3`。
- 点击「去开启」：
  - P1 → `gotoAccessibilitySettings(ctx)`
  - P2 → `gotoOverlaySettings(ctx)`
  - P4 → 通知请求流程（§5）
- 系统设置页无法通过 `onActivityResult` 可靠回调 → 一律 `onResume()` 重新 `refresh()`。
- 刷新时机：`MainActivity.onResume()`、`SettingsActivity.onResume()`、`AutoClickAccessibilityService.onServiceConnected()` / `onUnbind()`、配置变更后。
- 部分 ROM 限制后台启动无障碍服务 → 提示条下方显示一行灰色小字 `perm_rom_background_hint`，**不做 ROM 适配代码**。

### 7. 边界与兼容

| 情况 | 处理 |
|---|---|
| 悬浮窗在 Android 10+ 的限制 | 一律 `TYPE_APPLICATION_OVERLAY`，API ≤25 回退 `TYPE_PHONE` |
| 无障碍「开关已开但服务未绑定」 | 显示 `perm_a11y_starting`；播放被拒（`canRun() == false`） |
| Android 12+ 禁止后台启动前台服务 | 本 App 从可见悬浮窗或前台 Activity 触发播放，属豁免场景；仍须 try-catch `ForegroundServiceStartNotAllowedException` 并降级为「不启前台服务，仅播放 + 悬浮窗显示状态」，记 `w` 日志，不崩溃 |
| Android 14+ `specialUse` 需商店审核 | 保留声明与权限；上架时在「应用内容」页填写用途说明 |
| 平板旋转 | 权限流程不受影响；旋转取消进行中的播放/取点（R1-5）；提示条按 insets 正常显示 |
| 折叠屏 | 不支持（`README.md §4`） |

---

## C · 编码规范

### 1. 语言红线

- ✅ 只允许 `.java`；视图绑定用 `ViewBinding`。
- ❌ Kotlin、`build.gradle.kts`、Jetpack Compose、`synthetic`。

### 2. 命名

| 对象 | 规则 | 示例 |
|---|---|---|
| 类 | 大驼峰 | `SchemeExecutor` |
| 方法 / 变量 | 小驼峰 | `delaySeconds` |
| 常量 | 全大写下划线 | `MAX_SCHEME_COUNT` |
| 布尔成员 | `is/has/can` 前缀 | `isRunning` |
| 布局 | `activity_` / `item_` / `view_` / `dialog_` | `item_event.xml` |
| 字符串 key | 见 `07-strings.md §1` | `scheme_limit_reached` |
| drawable | `ic_` / `bg_` / `shape_` | `ic_add_24` |
| 颜色 | `color_语义` | `color_state_ok` |

### 3. 文件组织

- 单文件 ≤ **300 行**，单方法 ≤ **60 行**，圈复杂度 ≤ **10**。
- 每个类顶部中文 Javadoc 说明职责。
- 成员顺序：静态常量 → 静态工厂 → 成员字段 → 构造 → 生命周期 → 公共方法 → 私有方法 → 内部类。

### 4. 类型与空安全

- 公共方法参数与返回值加 `@NonNull` / `@Nullable`。
- 禁止返回 `null` 集合；无数据返回 `Collections.emptyList()`。
- 业务 Model 一律 `final class` + `public final` 字段，经全参构造创建。
- Model 中禁止持有 `Context` / `View` / `AccessibilityService`。

### 5. 线程

| 操作 | 线程 |
|---|---|
| `dispatchGesture` | 无障碍服务主线程 |
| Room 读写 | `Executors.io()` |
| 延迟 / 定时 | `Executors.timer()` |
| UI 更新 | `Executors.main()` 或 LiveData |

- 禁止 `Thread.sleep()` 阻塞主线程；禁止在 `AccessibilityService` 中做超过 50ms 的计算。
- 所有跨线程回调必须切回主线程再更新 UI。

### 6. 异常处理

- 禁止空 `catch`、禁止 `e.printStackTrace()`；统一 `LogX.e(TAG, msg, e)`。
- 用户可感知的错误用 Snackbar / Toast / 状态文案呈现，不弹裸异常信息。
- `dispatchGesture` 返回 false 或回调 `onCancelled` → 记日志 + 写入 `RunnerState.hint`，由引擎按 R9 的超时兜底继续或终止。

### 7. 资源

- 所有中文文案写入 `strings.xml`，key 必须在 `07-strings.md` 登记；**禁止硬编码中文**。
- 尺寸：控件 `dp`、文字 `sp`、手势坐标 `px`（不转 dp）。
- 颜色 / 圆角 / 描边统一在 `colors.xml` / `themes.xml` 定义，布局中禁止写死十六进制。

### 8. 注释与日志

- 复杂算法写「为什么这么写」，而非「这行做了什么」。
- Tag：`private static final String TAG = "SchemeExecutor";`
- `BuildConfig.DEBUG == false` 时只输出 `w` / `e`；release 不得打印用户坐标明文。

### 9. 单例与依赖

- 不使用 Dagger / Hilt；用手动单例 `Xxx.get(context)`，内部持有 `applicationContext`，**禁止持有 Activity**。

### 10. 版本兼容

- API 26+ 调用包 `if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)`。
- 权限与颜色用 `ContextCompat` / `ActivityCompat`。
- `startForegroundService()` 仅 API 26+，API 25 及以下用 `startService()`。

### 11. Git（若涉及）

- 提交信息：`feat/fix/refactor/docs(module): 简述`（中文）；一个提交只做一件事。
