# 01 · 工程基础（技术栈 + 权限 + 编码规范）

> 本文件合并三个主题：**A · 技术栈与环境**、**B · 权限设计**、**C · 编码规范**。

---

## A · 技术栈与环境

### 1. 语言与构建

| 项 | 取值 | 说明 |
|---|---|---|
| 开发语言 | **Java 11（源码级）** | 禁止编写 Kotlin 源码；Kotlin 库的使用策略见 §3.1 |
| 构建工具 | Gradle 9.4.x + Android Gradle Plugin 9.2.x | 使用 Groovy DSL `build.gradle`，**禁止 `build.gradle.kts`** |
| JDK | 17 | |
| 编译选项 | `sourceCompatibility / targetCompatibility = JavaVersion.VERSION_11` | 与工程现状一致 |
| 依赖声明 | **统一走 version catalog**（`gradle/libs.versions.toml`） | 禁止在 `app/build.gradle` 里硬编码版本号字符串 |

> **构建配置真源声明**：构建版本一律以下列工程文件为准 ——
> `gradle/libs.versions.toml`（AGP 与各库版本）、`gradle/wrapper/gradle-wrapper.properties`（Gradle 版本）、
> `app/build.gradle`（`namespace` / `compileSdk` / `minSdk` / `targetSdk` / `compileOptions`）。
> **本文件（含 §2、§3、§5）是上述文件的摘录与说明，若两者不一致，以工程文件为准，并回头修订本文件。**
> 包名同理：以 `app/build.gradle` 的 `namespace` 为唯一真源，任何文档不得另行声明包名。

#### Gradle 红线（写代码前先检查）
- ❌ 不得出现 `apply plugin: 'kotlin-android'`
- ❌ 不得出现 `id 'org.jetbrains.kotlin.android'`
- ❌ 不得出现 `implementation "org.jetbrains.kotlin:kotlin-stdlib:..."`（**直接**声明；见 §3.1 关于传递依赖的策略）
- ❌ 不得出现 `kotlinOptions {}`、`composeOptions {}`
- ❌ 不得出现 `.kt` 源文件
- ❌ 不得新增 `buildTypes` 里的 `minifyEnabled` / `proguardFiles` 写法 —— 本工程用 AGP 9 的 `optimization {}` 块，混淆规则写在 `app/src/main/keepRules/rules.keep`（见 `M06 §1`、`M06 §5`）
- ✅ 允许 `buildFeatures { viewBinding true }`（ViewBinding 是 Java 可用的，不用 `kotlin-android-extensions`）

> 提交前自检命令（在仓库根目录执行，两条均应无输出）：
> ```
> grep -rn "kotlin\|minifyEnabled\|proguardFiles" app/build.gradle gradle/libs.versions.toml
> find app/src -name "*.kt"
> ```

### 2. Android SDK

| 项 | 取值 | 理由 |
|---|---|---|
| `minSdk` | **24**（Android 7.0） | `AccessibilityService#dispatchGesture()` 自 API 24 起可用 |
| `targetSdk` | **36**（Android 16） | 与工程现状一致（`app/build.gradle`）；满足 Google Play 2026 年上架要求 |
| `compileSdk` | **36.1**（`release(36) { minorApiLevel = 1 }`） | 与工程现状一致 |

> 支持设备形态：**手机 + 平板**（不含折叠屏，见 `README.md §4`）。旋转处理规则见 `03-domain-rules.md R1`。

#### 2.1 targetSdk 36 强制行为变更适配清单（必读）

targetSdk ≥ 35/36 引入三项**无法通过配置退出**的系统行为，实现时必须逐条落地：

| # | 变更 | 影响 | 强制要求 |
|---|---|---|---|
| **T1** | **预测性返回（Predictive Back）**：targetSdk ≥ 36 时系统**不再调用 `onBackPressed()`**，也不再分发 `KeyEvent.KEYCODE_BACK` | `M04` 的「编辑区未保存即离开 → 二次确认」若写在 `onBackPressed()` 里会**静默失效**，用户返回直接丢失未保存编辑 | 一律用 `OnBackInvokedDispatcher.registerOnBackInvokedCallback()`（API 33+）或 AndroidX `OnBackPressedDispatcher`（`androidx.activity`，Java 可调用）实现返回拦截；**禁止**重写 `onBackPressed()`。低版本回退：`OnBackPressedDispatcher` 已内部兼容，无需分支 |
| **T2** | **edge-to-edge 强制**：targetSdk ≥ 35 起应用绘制到系统栏之下，且 `windowOptOutEdgeToEdgeEnforcement` 在 API 36 **已失效** | 不处理 insets 时 `MaterialToolbar` 被状态栏遮挡、列表底部被手势条遮挡；悬浮窗吸附边界公式失效 | ① 每个 Activity 根布局消费 `WindowInsets`（推荐 `ViewCompat.setOnApplyWindowInsetsListener` + `ViewCompat.updatePadding`，Java 可用）；② 悬浮窗/取点层的边界计算改用 `core.ScreenMetrics.safeAreaInsets()`（见 `04-api-contracts.md §9`），不得再假设 `displayHeight` 已扣除导航栏 |
| **T3** | **大屏取消屏幕方向强制限制**：sw ≥ 600dp 设备上 `android:screenOrientation="portrait"` **不再生效**（平板即命中） | 平板上可自由旋转，R1「坐标基于竖屏」的前提被打破 | 不得依赖 `screenOrientation` 保证竖屏。改用 R1 的运行时策略：**旋转即取消正在进行的录制/播放/取点**，并在方向变化后重算屏幕边界、拒绝使用失效坐标。临时兼容属性 `PROPERTY_COMPAT_ALLOW_RESTRICTED_RESIZABILITY` 在 API 37 后失效，**禁止依赖** |

### 3. 依赖白名单（唯一允许使用的第三方库）

> 任何不在此表中的依赖，必须先向用户确认后才能引入。
> 版本以 `gradle/libs.versions.toml` 为真源，下表版本列为**应达到的目标版本**。

| 类别 | 依赖（catalog 别名） | 版本 | 状态 | 用途 |
|---|---|---|---|---|
| UI 基础 | `androidx.appcompat:appcompat`（`libs.appcompat`） | 1.6.1 | ✅ 已在工程 | AppCompatActivity、兼容主题 |
| UI 组件 | `com.google.android.material:material`（`libs.material`） | 1.11.0 | ⬆️ 工程为 1.10.0，**需升级** | Material3 主题、MaterialButton、Snackbar、MaterialAlertDialogBuilder、Chip |
| 列表 | `androidx.recyclerview:recyclerview`（`libs.recyclerview`） | 1.3.2 | ➕ **需新增** | 方案列表、事件明细列表 |
| 生命周期 | `androidx.lifecycle:lifecycle-viewmodel` / `lifecycle-livedata` | 2.7.0 | ➕ **需新增** | ViewModel / LiveData（Java 可用），全部跨模块状态暴露依赖它 |
| Activity | `androidx.activity:activity`（**非 `-ktx`**，`libs.activity`） | 1.8.0 | 🔁 **需替换** | `OnBackPressedDispatcher`（T1 返回拦截）、`ActivityResultLauncher` |
| 数据库 | `androidx.room:room-runtime` + `room-compiler`（`annotationProcessor`） | 2.6.1 | ➕ **需新增** | 方案与事件持久化（B1 数据层） |
| JSON | `com.google.code.gson:gson`（`libs.gson`） | 2.10.1 | ➕ **需新增** | 仅用于 `List<GesturePoint>` 的 Room TypeConverter |
| 注解 | `androidx.annotation:annotation`（`libs.annotation`） | 1.7.0 | ➕ **需新增** | `@NonNull` / `@Nullable` / `@MainThread`（`01-foundation.md §4` 强制要求） |
| 布局 | `androidx.constraintlayout:constraintlayout`（`libs.constraintlayout`） | 2.1.4 | ✅ 已在工程 | 布局约束 |
| 异步 | `java.util.concurrent`（JDK 内置） | - | - | `ScheduledExecutorService`、线程池 |
| 测试 | `junit:junit`（`libs.junit`） | 4.13.2 | ✅ 已在工程 | JVM 单元测试（`06-ui-testing.md §2`） |
| 测试 | `androidx.test.ext:junit`（`libs.ext.junit`） | 1.1.5 | ✅ 已在工程 | 仪器测试 |
| 测试 | `androidx.test.espresso:espresso-core`（`libs.espresso.core`） | 3.5.1 | ✅ 已在工程 | 仪器测试（`06-ui-testing.md §3`，可选） |

#### 3.1 必须移除的依赖（❌ 禁止使用）

| 依赖 | 工程现状 | 移除理由 |
|---|---|---|
| `androidx.activity:activity-ktx`（`libs.activity.ktx`） | `app/build.gradle:40` 存在 | `-ktx` 系列会**传递引入 `kotlin-stdlib`**，与 `README.md H1` 冲突。功能上 `androidx.activity:activity`（非 ktx）已提供本项目所需的全部 Java 可调用 API（`OnBackPressedDispatcher` / `ActivityResultLauncher`），**无不可替代性** → 按 §3.2 判定应移除 |
| `androidx.navigation:navigation-fragment` / `navigation-ui`（2.6.0） | `app/build.gradle:44-45` 存在 | v2 起主界面为**单页形态**（`SchemeEditActivity` 已内联进 `MainActivity`，见 `README.md D-1`），无任何页面导航需求 → 死依赖，移除 |

#### 3.2 Kotlin 库使用策略（决策落地，替代原「一刀切禁止」）

`README.md H1` 的铁律是**「不编写 Kotlin 源码」**，不是「禁止任何含 Kotlin 的库」。判定规则如下：

1. **默认移除**：若同一能力存在非 `-ktx` 的 Java 友好等价物（如 `activity-ktx` → `activity`），一律用等价物，移除 `-ktx` 变体。
2. **例外允许**：仅当某 Kotlin 库**不可替代**（无 Java 等价物，且功能为本项目必需）时，方可引入，并须同时满足：
   - 先在回复中说明「为何不可替代」并获得用户确认（`README.md §4`）；
   - **调用侧一律用 Java**：不得新增 `.kt` 文件，不得使用 Kotlin 专有语法（协程 `suspend`、扩展函数声明、`object` 单例、`data class`、默认参数、`sealed class` 等）；
   - 若该库 API 是 `suspend` 函数或依赖 Kotlin 协程，**Java 无法直接调用** → 视为「不可替代性不成立」，必须换方案，不得为此编写 Kotlin 桥接层；
   - 引入后在 §3 白名单登记，并注明「Kotlin 库，Java 调用」标记。
3. **禁止**：为使用某 Kotlin 库而开启 `kotlin-android` 插件、添加 `kotlinOptions {}`、或生成任何 `.kt` 文件（含桥接类）。
4. **传递依赖容忍**：若某必需库（如 material）自身传递引入 `kotlin-stdlib`，**属可接受**，不算违反 H1；H1 约束的是「本项目直接声明 kotlin 依赖」与「本项目编写 Kotlin 源码」。

> ⚠️ 因此 `M06 §6` 与 `01-foundation.md §1` 的自检命令针对的是 **`build.gradle` / `libs.versions.toml` 中的直接声明**与 **`.kt` 源文件**，不应因传递依赖树里出现 `kotlin-stdlib` 而判定不合格。

### 4. 关键系统 API 清单

| 能力 | API | 最低版本 |
|---|---|---|
| 注入手势 | `AccessibilityService#dispatchGesture(GestureDescription, Callback, Handler)` | 24 |
| 手势描述 | `GestureDescription.Builder`、`GestureDescription.StrokeDescription(Path, startTime, duration)` | 24 |
| 无障碍服务声明 | `android.accessibilityservice.AccessibilityService` + `res/xml/accessibility_service_config.xml` | 4 |
| 无障碍开关检测 | `Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)` | 3 |
| 跳转无障碍设置 | `Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)` | 3 |
| 悬浮窗 | `WindowManager.addView()` + `LayoutParams.TYPE_APPLICATION_OVERLAY` | 26 |
| 悬浮窗（旧） | `LayoutParams.TYPE_PHONE`（**仅 API 25 及以下回退**） | - |
| 悬浮窗权限 | `Settings.canDrawOverlays(ctx)` / `Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:"+pkg))` | 23 |
| 前台服务 | `Service#startForeground()` + `NotificationChannel` | 26 |
| 前台服务类型权限 | `FOREGROUND_SERVICE_SPECIAL_USE`（与 `FOREGROUND_SERVICE` 是**两个独立权限**，targetSdk ≥ 34 声明 `specialUse` 时必须同时声明） | 34 |
| 通知权限（13+） | `POST_NOTIFICATIONS` 动态申请 | 33 |
| 屏幕完整尺寸 | API 30+：`WindowManager.getCurrentWindowMetrics().getBounds()`；API 24–29：`Display.getRealMetrics()` | 30 / 24 |
| 系统栏 insets | `WindowInsetsCompat.getInsets(Type.systemBars())` + `ViewCompat.setOnApplyWindowInsetsListener()`（AndroidX，Java 可调用） | 全版本 |
| 返回拦截 | `OnBackPressedDispatcher`（`androidx.activity`）或 `OnBackInvokedDispatcher` | 33（Dispatcher 内部已兼容更低版本） |
| 方向监听 | `ComponentCallbacks#onConfigurationChanged` / `OrientationEventListener` | 1 / 3 |

> ❌ **禁止使用 `WindowMetricsCalculator`**：该类属 `androidx.window:window`（WindowManager Jetpack 库），不在 §3 白名单内，引入即违反 `README.md §3.2`。屏幕尺寸一律用上表的框架 API 取。

### 5. 包结构（固定，禁止随意新增顶层包）

> 包名以 `app/build.gradle` 的 `namespace` 为唯一真源，当前为 **`com.example.easytap`**。
> `PointMarkerView` 位于 `ui/view/`（与其他自定义 View 同目录），不在 `record/`。

```
com.example.easytap
├── core/                    # 基础工具
│   ├── App.java             # Application（必须在 Manifest 注册，见 M06 §4）
│   ├── LogX.java            # 日志封装
│   ├── Executors.java       # 线程池提供者
│   ├── ScreenMetrics.java   # 屏幕完整尺寸 + 系统栏 insets（见 04-api-contracts.md §9）
│   └── RotationWatcher.java # 屏幕方向变化监听（R1-5 取消策略，见 04-api-contracts.md §15）
├── data/                    # 数据层
│   ├── db/                  # AppDatabase / SchemeDao / GestureEventDao / Converters
│   │   └── entity/          # SchemeEntity / GestureEventEntity（仅两张表，无 PointEntity）
│   ├── repo/                # SchemeRepository / TaskCenter
│   └── model/               # 对外业务模型（Scheme / GestureEvent / GesturePoint / RunnerState）
├── service/                 # 系统服务
│   ├── AutoClickAccessibilityService.java
│   ├── FloatWindowService.java
│   └── RunnerForegroundService.java
├── engine/                  # 执行引擎
│   ├── GestureEngine.java
│   ├── SchemeExecutor.java
│   └── GestureBuilder.java  # 业务模型 → GestureDescription
├── record/                  # 录制 + 取点
│   ├── CaptureOverlay.java
│   ├── TouchRecorder.java
│   ├── GestureRecognizer.java
│   ├── PointPicker.java          # 全屏取点入口
│   └── PointPickerOverlay.java   # 全屏取点遮罩
├── permission/              # 权限中心
│   ├── PermissionCenter.java
│   └── PermissionState.java
├── ui/                      # 界面
│   ├── MainActivity.java
│   ├── SettingsActivity.java
│   ├── adapter/
│   └── view/                # 自定义 View：FloatPanelView / CollapsedBallView / PointMarkerView
└── util/
```

> 「当前任务」`TaskCenter` 归属 **`data/repo/`**（与 `SchemeRepository` 同包，因二者需协同处理指针失效）。旧文档若写 `task/` 包，一律以本节为准。

### 6. 运行环境要求

- 真机 Android 7.0+。**模拟器可用于基础功能验证**（`dispatchGesture` 在 API 24+ 模拟器基本可用，`canPerformGestures` 生效），但**手势时序、悬浮窗保活、ROM 后台限制必须真机验证** —— 模拟器与真机在这些维度上存在差异，不得以模拟器结果作为验收依据。
- 必须手动在「设置 → 无障碍 → 已下载的服务」中开启本 App 的服务。
- 必须在「设置 → 应用 → 显示在其他应用上层」中授予悬浮窗权限。
- **平板需单独验证**：sw ≥ 600dp 设备上 `screenOrientation` 失效（T3），旋转行为、坐标边界、悬浮窗吸附、取点遮罩尺寸均须实测（验收项见 `06-ui-testing.md §4.2`）。

### 7. v3 变更（本文件）

| 变更 | 来源 |
|---|---|
| 构建版本更正为 Gradle 9.4.x / AGP 9.2.x / JDK 17 / VERSION_11；新增「构建配置真源声明」 | 评审 P0-2 |
| targetSdk 34 → **36**；新增 §2.1 三项强制行为变更适配清单（T1/T2/T3） | 评审 P0-3 |
| §3 白名单按工程现状重写：补 room/gson/lifecycle/recyclerview/annotation/espresso，material 需升 1.11.0 | 评审 P0-6 |
| 新增 §3.1 必须移除的依赖（`activity-ktx`、`navigation-*`） | 评审 P0-4 / P0-6 + 决策 3 |
| 新增 §3.2 Kotlin 库使用策略（不可替代时允许引入，但调用侧一律 Java） | 决策 3 |
| §4 补 `FOREGROUND_SERVICE_SPECIAL_USE`；删除 `WindowMetricsCalculator`，改用框架 API + AndroidX insets | 评审 P0-5 / P1-16 |
| §5 包名 `autoclicker` → **`easytap`**；删除幽灵实体 `PointEntity`；Entity 路径统一为 `data/db/entity/`；新增 `RotationWatcher`；`TaskCenter` 归 `data/repo/` | 评审 P0-1 / P1-9 + 决策 4 |
| §6 更正模拟器表述；新增平板验证要求 | 评审 P3-39 + 决策 4 |

---

## B · 权限设计

> 包名以 `app/build.gradle` 的 `namespace` 为唯一真源：**`com.example.easytap`**（见 `01-foundation.md §1`）。

### 1. 权限总表

| # | 权限 / 开关 | 类型 | 必需性 | 获取方式 | 缺失后果 |
|---|---|---|---|---|---|
| P1 | `BIND_ACCESSIBILITY_SERVICE` | Manifest 声明 + 系统开关 | **必需** | 引导至 `ACTION_ACCESSIBILITY_SETTINGS` | 无法注入任何手势，App 核心能力不可用 |
| P2 | `SYSTEM_ALERT_WINDOW` | Manifest 声明 + 系统授权页 | **必需**（悬浮窗 / 录制 / 取点） | `ACTION_MANAGE_OVERLAY_PERMISSION` | 无法录制、无法取点、无悬浮窗 |
| P3a | `FOREGROUND_SERVICE` | Manifest 声明（Android 9+） | 必需 | 安装即授予 | `startForeground()` 抛 `SecurityException` |
| **P3b** | **`FOREGROUND_SERVICE_SPECIAL_USE`** | **Manifest 声明（Android 14+）** | **必需** | **安装即授予（normal 权限）** | **声明了 `foregroundServiceType="specialUse"` 却缺此权限 → `startForeground()` 抛 `SecurityException`，播放与悬浮窗常驻全部崩溃** |
| P4 | `POST_NOTIFICATIONS` | Manifest 声明 + 运行时申请（Android 13+） | 条件必需 | `requestPermissions` | 前台服务通知不显示，播放态不可见 |

> ⚠️ **P3a 与 P3b 是两个独立权限，必须同时声明。** Android 14（API 34）起每种 `foregroundServiceType` 都要求对应的类型专属权限；本项目两个 Service 都用 `specialUse`，故需 `FOREGROUND_SERVICE_SPECIAL_USE`。
> 已实测确认该常量存在于 `android.jar`（`android.Manifest$permission.FOREGROUND_SERVICE_SPECIAL_USE`），与 `FOREGROUND_SERVICE` 并列。
> 该缺陷属**编译期不报、运行期必崩**，且崩在核心路径（评审 P0-5）。

> 本 App **不申请** `INTERNET`、`READ_EXTERNAL_STORAGE`、位置、通讯录等任何无关权限（`README.md H6`）。
> 若 AI 发现某实现需要新权限，必须先提问（`README.md §4`）。

### 2. Manifest 声明（规范写法）

```xml
<uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />

<application
    android:name=".core.App"
    ...>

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

**三处必须核对（均为 v3 修正项）：**

1. `android:name=".core.App"` —— **缺失则 `App.onCreate()` 永不执行**：数据库未初始化（首次 DB 访问 NPE）、`isForeground()` 恒 false → 悬浮窗在 App 前台也弹出、R7-1「前台隐藏悬浮窗」失效（评审 P0-7）。
2. `FOREGROUND_SERVICE_SPECIAL_USE` —— 见 §1 P3b（评审 P0-5）。
3. `<property>` 的 subtype 值用 **`easytap_*`**（旧文档写 `autoclicker_*`，属包名残留；该值仅作商店审核说明用途，需与项目名一致）。

> `MainActivity` 的 `android:configChanges` 与 `screenOrientation` 见 `05-modules.md §4`（平板旋转适配，决策 4）。

### 3. 无障碍服务配置文件：`res/xml/accessibility_service_config.xml`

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

**关键项解释（AI 必须理解，不得省略）：**
- `android:canPerformGestures="true"`：**必须**，否则 `dispatchGesture()` 抛 `IllegalStateException`。
- `android:description`：必须指向 `@string`，否则用户在设置页看不到说明文字。
- `android:canRetrieveWindowContent="true"`：为后续（可选）读取控件信息预留，本项目当前仅用于坐标注入，但保留声明。
- `android:settingsActivity`：用户在系统设置页点击「设置」时跳转回本 App。**必须写全限定类名 `com.example.easytap.ui.SettingsActivity`** —— 旧文档写 `com.example.autoclicker.ui.SettingsActivity`，指向不存在的类，用户点击后无响应或崩溃（评审 P0-1）。

### 4. 权限状态检测（唯一实现）

所有检测统一走 `permission/PermissionCenter.java`，**禁止在 UI 层散落检测逻辑**。
方法签名以 `04-api-contracts.md §1` 为准。

#### 4.1 无障碍服务开关是否已打开

> ⚠️ **方法名统一为 `isAccessibilitySwitchOn`**（契约 `04-api-contracts.md §1`）。旧文档此处写 `isAccessibilityEnabled`、`06-ui-testing.md` 亦沿用旧名，与契约冲突（评审 P1-8）。语义上「开关已开」与「服务已绑定」是两个独立状态（见下方 ⚠️），故名称必须体现 `SwitchOn`。

```java
public static boolean isAccessibilitySwitchOn(Context ctx) {
    String expected = ctx.getPackageName() + "/" + AutoClickAccessibilityService.class.getName();
    // 注意：Settings.Secure 允许的值为 "pkg/Cls" 或 "pkg/Cls:pkg2/Cls2"
    String enabled = Settings.Secure.getString(
            ctx.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
    if (enabled == null) return false;   // 部分 ROM 返回 null，视为未开启（M05 §2.1）
    TextUtils.SimpleStringSplitter splitter = new TextUtils.SimpleStringSplitter(':');
    splitter.setString(enabled);
    while (splitter.hasNext()) {
        if (expected.equals(splitter.next())) return true;
    }
    return false;
}
```

> ⚠️ 补充可靠性：系统设置里开关打开后，`Settings.Secure` 立刻生效，但 **`AccessibilityService` 实例可能尚未绑定**（`onServiceConnected` 未回调）。因此必须区分两个状态：
> - `SWITCH_ON`：设置开关已开（读 `Settings.Secure`）
> - `SERVICE_READY`：服务实例已连接（`AutoClickAccessibilityService.isConnected()` 静态标志）
> **只有两者同时为真，才允许播放。** UI 上「已授予」仅表示 `SWITCH_ON`；两者不一致时显示中间态「启动中…」（`06-ui-testing.md §3.2`）。

#### 4.2 悬浮窗权限

```java
public static boolean canDrawOverlays(Context ctx) {
    return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx);
}
```

#### 4.3 通知权限（仅 Android 13+）

```java
Build.VERSION.SDK_INT < 33
    || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
       == PackageManager.PERMISSION_GRANTED
```

### 5. 状态模型

```java
public final class PermissionState {
    public final boolean accessibility;   // 无障碍开关（SWITCH_ON）
    public final boolean serviceReady;    // 无障碍服务已绑定
    public final boolean overlay;         // 悬浮窗
    public final boolean notification;    // 通知（13+ 才校验，其余恒 true）
    public boolean canRun();              // accessibility && serviceReady
    public boolean canRecord();           // overlay
    public boolean canPickPoint();        // overlay（M08 全屏取点，R13-1）
    public boolean canFloat();            // overlay
}
```

> `canPickPoint()` 为 v3 新增：取点层同样依赖 P2 悬浮窗权限（`M08 §1.1`），R13-1 的前置校验需要它。

### 6. UI 展示要求（详见 06-ui-testing.md）

- 主界面为**一行式权限提示条**（`06-ui-testing.md §3.2`），**仅在未授予时显示**；全部授予时整体 `GONE`，不占位。
- 每行展示一项未授予权限（P1 无障碍 / P2 悬浮窗 / P4 通知），右侧「去开启」按钮，点击后：
  - P1 → `PermissionCenter.gotoAccessibilitySettings(ctx)`
  - P2 → `PermissionCenter.gotoOverlaySettings(ctx)`
  - P4 → `PermissionCenter.requestNotificationPermission(act, reqCode)`
- **因系统设置页无法通过 `onActivityResult` 可靠回调结果**，必须在 `onResume()` 中重新调用 `PermissionCenter.refresh()` 刷新状态。
- P1 未就绪时的联动（v2 单页形态，**主界面无独立播放按钮**，见 `README.md D-8`）：
  - 悬浮窗「开始」按钮置灰，点击弹 Toast「请先开启无障碍服务」（`M07 §4.2`）
  - 主界面「全屏添加/编辑点击点」「录制手势」按钮置灰（`M04 §2.5`）
  - Snackbar 带「去开启」Action（`06-ui-testing.md §7`）

### 7. 边界与兼容

| 情况 | 处理 |
|---|---|
| 部分 ROM（MIUI / EMUI / ColorOS）限制后台启动无障碍服务 | 在权限提示条下方显示一行灰色小字提示：「如服务频繁被关闭，请在系统设置中锁定本应用后台运行」，**不做 ROM 适配代码** |
| Android 12+ 无障碍服务需 `isAccessibilityButtonAvailable` | 不依赖无障碍按钮，用户从系统设置进入即可 |
| 悬浮窗在 Android 10+ 上对 `TYPE_APPLICATION_OVERLAY` 有新限制 | 一律使用 `TYPE_APPLICATION_OVERLAY`，API ≤25 回退 `TYPE_PHONE` |
| Android 12+（API 31+）禁止后台启动前台服务 | 本项目**持有可见悬浮窗**时属豁免场景：从悬浮窗按钮触发播放，此时 overlay 可见，允许 `startForegroundService`。Android 15（API 35）起豁免收窄为「**必须持有 `SYSTEM_ALERT_WINDOW` 且有可见 overlay 窗口**」—— 本 App 两条均满足（P2 为必需权限，播放必经悬浮窗或前台 Activity 触发）。**仍须 try-catch `ForegroundServiceStartNotAllowedException` 并降级**：捕获后改为「不启动前台服务，仅播放 + 悬浮窗显示状态」，记 `w` 日志，不崩溃 |
| Android 14+ `foregroundServiceType="specialUse"` 需商店审核 | 保留声明 + `FOREGROUND_SERVICE_SPECIAL_USE` 权限；Google Play 上架时需在「应用内容」页填写 specialUse 用途说明 |
| **平板（sw ≥ 600dp）上 `screenOrientation` 失效**（targetSdk 36，T3） | 用户可随时旋转。权限流程本身不受影响，但**旋转会取消进行中的录制/播放/取点**（`03-domain-rules.md R1-5`、`M06 §3.5`）。权限提示条与「去开启」跳转在横屏下须正常显示（edge-to-edge insets，T2） |
| 折叠屏 | **不支持**（`README.md §4` Out of Scope），不做适配 |

### 8. v3 变更（本文件）

| 变更 | 来源 |
|---|---|
| §1 权限总表拆分 P3a/P3b，新增 `FOREGROUND_SERVICE_SPECIAL_USE`（附实测证据） | 评审 P0-5 |
| §2 Manifest 补 `android:name=".core.App"`、补 P3b 权限、subtype 值 `autoclicker_*` → `easytap_*` | 评审 P0-7 / P0-1 |
| §3 `settingsActivity` 包名 `autoclicker` → `easytap` | 评审 P0-1 |
| §4.1 方法名 `isAccessibilityEnabled` → **`isAccessibilitySwitchOn`**（与契约 `04-api-contracts.md §1` 对齐），并补 null 容错注释 | 评审 P1-8 |
| §5 `PermissionState` 新增 `canPickPoint()` | 决策 4 / R13-1 |
| §6 改为 v2 一行式提示条语义；删除「主界面播放按钮置灰」表述，改为悬浮窗「开始」+ 主界面取点/录制按钮置灰 | 评审 P1-10 / D-8 |
| §7 新增 Android 12/15 后台启动前台服务豁免与降级要求、平板旋转行、折叠屏不支持行 | 评审 P0-3 + 决策 4 |

---

## C · 编码规范

> 违反本文件的代码视为不合格，AI 应在自检时逐条核对。

### 1. 语言红线

- ✅ 只允许 `.java` 文件。
- ❌ 禁止 `.kt`、禁止**直接声明** `kotlin-stdlib`（传递依赖除外，见 `01-foundation.md §3.2`）、禁止 `kotlin-android` 插件、禁止 `build.gradle.kts`、禁止 Jetpack Compose、禁止 `synthetic` 视图绑定。
- ✅ 视图绑定使用 `ViewBinding`（`buildFeatures { viewBinding true }`）。

### 2. 命名

| 对象 | 规则 | 示例 |
|---|---|---|
| 类 | 大驼峰 | `SchemeExecutor` |
| 方法 / 变量 | 小驼峰 | `delaySeconds` |
| 常量 | 全大写下划线 | `MAX_REPEAT_COUNT` |
| 布尔成员 | `is/has/can` 前缀 | `isRunning` |
| 布局文件 | `activity_`/`item_`/`view_`/`dialog_` 前缀 | `item_gesture_event.xml` |
| 字符串资源 | `模块_位置_语义` | `scheme_edit_hint_delay` |
| drawable | `ic_`/`bg_`/`shape_` 前缀 | `ic_record_24` |
| 颜色 | `color_语义` | `color_state_ok` |

### 3. 文件组织

- 单文件不超过 **300 行**，单方法不超过 **60 行**，单方法圈复杂度不超过 **10**。
- 每个类顶部必须有 Javadoc，说明职责（中文）。
- 成员顺序：静态常量 → 静态工厂 → 成员字段 → 构造 → 生命周期 → 公共方法 → 私有方法 → 内部类。

### 4. 类型与空安全

- 所有公共方法参数与返回值必须加 `@NonNull` / `@Nullable`。
- 禁止返回 `null` 集合；无数据时返回 `Collections.emptyList()`。
- 业务 Model 一律 `final class` + `public final` 字段（不可变），通过 Builder 或全参构造创建。
- 禁止在 Model 中持有 `Context`、`View`、`AccessibilityService` 引用。

### 5. 线程

| 操作 | 线程 |
|---|---|
| `dispatchGesture` | 无障碍服务主线程 |
| Room 读写 | `Executors.io()` |
| 延迟 / 定时 | `Executors.timer()`（`ScheduledExecutorService`） |
| UI 更新 | `Executors.main()` 或 LiveData |

- 禁止 `Thread.sleep()` 阻塞主线程。
- 禁止在 `AccessibilityService` 中执行超过 50ms 的计算。
- 所有跨线程回调必须显式切回主线程再更新 UI。

### 6. 异常处理

- 禁止空 `catch (Exception e) {}`。
- 禁止 `e.printStackTrace()`；统一 `LogX.e(TAG, msg, e)`。
- 用户可感知的错误通过 `Snackbar` / `Toast` / 状态文案展示，**不弹裸异常信息**。
- `dispatchGesture` 返回 false 或回调 `onCancelled` 时，视为本次手势失败：记日志 + 计入 `RunnerState.hint`，按 R5 决定是否继续。

### 7. 资源

- 所有中文文案写入 `res/values/strings.xml`，**禁止 Java 代码硬编码中文**。
- 尺寸单位：控件 `dp`，文字 `sp`，手势坐标 `px`（不转 dp）。
- 颜色/圆角/描边统一写入 `colors.xml` / `themes.xml`，禁止在布局里写死十六进制（除临时调试）。

### 8. 注释

```java
/**
 * 执行单个手势事件，包含重复次数与内部间隔。
 *
 * @param event   待执行事件，坐标须已通过屏幕范围校验
 * @param index   事件在方案中的序号，用于回调定位
 * @param cb      进度回调，可能为 null
 * @param onComplete 全部重复执行完毕后回调（主线程）
 */
```

- 复杂算法（如手势识别、抽稀）必须写「为什么这么写」，而非「这行做了什么」。

### 9. 日志

- Tag 常量：`private static final String TAG = "SchemeExecutor";`
- `BuildConfig.DEBUG` 为 false 时只输出 `w` / `e`。
- **禁止打印用户坐标明文到 release 日志**（可打印 `x=..,y=..` 仅在 debug）。

### 10. 依赖注入

- 不使用 Dagger / Hilt。
- 使用**手动单例 + `Application` 上下文**：`Xxx.get(context)`，内部持有 `context.getApplicationContext()`，**禁止持有 Activity**。

### 11. 版本与兼容

- 所有 API 26+ 调用必须包 `if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)`。
- 使用 `ContextCompat` / `ActivityCompat` 做权限与颜色兼容。
- `startForegroundService()` 仅 API 26+；API 25 及以下用 `startService()`。

### 12. Git 提交（若涉及）

- 提交信息格式：`feat/fix/refactor/docs(module): 简述`，中文。
- 一个提交只做一件事。

---