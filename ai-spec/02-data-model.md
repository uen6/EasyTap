# 02 · 数据模型（唯一数据源定义）

> 所有持久化的字段以本文件为准。**Entity（DB）** 与 **Model（业务）** 分离：DB 层用 Room Entity，业务/UI/引擎层用不可变 Model，二者通过 Mapper 转换。

## 1. 核心概念关系

```
Scheme (方案) 1 ──── n GestureEvent (手势事件) 1 ──── n GesturePoint (轨迹点)
```

## 2. 枚举定义

### 2.1 手势类型 `GestureType`

```java
public enum GestureType {
    CLICK,       // 点击：按下→抬起，位移小、时长短
    LONG_PRESS,  // 长按：按下→保持→抬起
    SWIPE        // 滑动：按下→移动（多点）→抬起
}
```

> **v3 变更（决策 7）**：删除原 `DOUBLE_CLICK` 枚举值。
> 原因：该值在所有链路上均无定义 —— R2 无它的 `durationMs` 区间、R3 识别规则不会产出它、`06-ui-testing.md §5` 取点 Chip 只有三项、`M04 §3` 事件明细的类型选项也只有三项，
> 而 `M02 §2.1` 的构造代码会把它落入 `else` 分支静默按单击处理（评审 P2-19）。保留一个「无任何入口能创建、但一旦存在就被静默降级」的值属悬空设计。
>
> **旧数据容错（必须实现）**：DB 中 `type` 列以 `String` 存储，历史数据或手工改库可能残留 `DOUBLE_CLICK`。
> `Converters.toGestureType(String)` **不得抛 `IllegalArgumentException`**（会导致整个方案查询失败、列表空白）。
> 规则：无法识别的值一律降级为 `CLICK`，记 `LogX.w(TAG, "unknown gesture type, fallback to CLICK: " + raw)`，
> 并在下次 `saveEvents()` 时被规范化写回。该降级属「数据修复」，与 `README.md §3.4`「不猜测业务规则」不冲突（已在本条明确定义）。

### 2.2 循环模式 `RepeatMode`

```java
public enum RepeatMode {
    ONCE,      // 整个方案执行 1 轮
    COUNT,     // 执行 repeatCount 轮
    INFINITE   // 无限循环，直到用户手动停止
}
```

存储方式：DB 中以 `String`（`name()`）存储，配 `@TypeConverter` 或 Room 自带 Enum 支持；**建议用 String 存，便于后续扩展**。

## 3. 业务模型（Model，位于 `data/model/`）

### 3.1 `GesturePoint`

```java
public final class GesturePoint {
    public final float x;        // 屏幕绝对像素 X（**录入当时的屏幕方向**，非固定竖屏，见下方 ⚠️）
    public final float y;        // 屏幕绝对像素 Y
    public final long timeOffsetMs; // 相对本次手势"按下"的时间偏移（毫秒，用于回放滑动速度）
}
```
> 说明：`timeOffsetMs` **仅录制产生**；手工编辑的事件该值为 0，回放时按 `durationMs` 均分。
>
> ⚠️ **v3 变更（决策 4，平板支持）**：坐标不再声明「以竖屏自然方向为准」。旧表述在平板上会导致误解 ——
> 平板可自由旋转（targetSdk 36 下 `screenOrientation` 在 sw ≥ 600dp 设备失效，见 `01-foundation.md §2.1 T3`），
> 旋转后屏幕宽高互换，竖屏录入的坐标在横屏下可能整体越界。
> 因此：**坐标语义 = 录入时屏幕方向下的绝对像素**，跨方向有效性由 `03-domain-rules.md R1-5/R1-6` 的旋转策略保证
> （旋转即取消进行中的录制/播放/取点，并在播放前按当前屏幕尺寸重新做 R6 范围校验），**不做自动换算**。

### 3.2 `GestureEvent`

```java
public final class GestureEvent {
    public final long id;                 // 本地自增 ID（0 表示新建）
    public final long schemeId;           // 所属方案
    public final int orderIndex;          // 在方案中的顺序，从 0 开始，唯一
    public final GestureType type;        // 手势类型
    public final List<GesturePoint> points; // 轨迹点；CLICK/LONG_PRESS 只需 1 个点
    public final long durationMs;         // 本次手势持续时间（毫秒）
                                          //   CLICK 默认 80ms
                                          //   LONG_PRESS 默认 1000ms
                                          //   SWIPE 默认 400ms（或录制实际时长）
    public final int repeatCount;         // 该事件连续触发次数，最小 1，最大 9999
    public final float delaySeconds;      // 【延迟触发时间】该事件执行前等待的秒数，
                                          //   单位：秒；取值 0 ~ 3600；UI 允许 1 位小数
    public final float intervalSeconds;   // 该事件内部多次 repeat 之间的间隔（秒），默认 0
    public final String remark;           // 用户备注，可空
}
```

**字段语义澄清（重要，AI 不得误解）：**
- `delaySeconds`：**执行本事件之前**的等待时间。
- `intervalSeconds`：`repeatCount > 1` 时，**同一事件相邻两次之间的间隔**。为 0 表示连续无间隔（受 `dispatchGesture` 回调驱动）。
- 一轮方案执行完毕后，是否等待再进入下一轮：由 Scheme 的 `loopIntervalSeconds` 决定。

### 3.3 `Scheme`

```java
public final class Scheme {
    public final long id;
    public final String name;             // 方案名，1~30 字符，默认 "未命名方案"
    public final RepeatMode repeatMode;   // 循环模式
    public final int repeatCount;         // repeatMode == COUNT 时有效，1~9999
    public final float loopIntervalSeconds; // 每轮之间的间隔（秒），默认 0
    public final long createdAt;          // 创建时间戳（毫秒）
    public final long updatedAt;          // 更新时间戳（毫秒）
    public final long lastRunAt;          // 最近一次播放时间，0 表示从未
    public final int recordedOrientation; // v3 新增（决策 4）：录入方向，0=未知
    public final int recordedWidth;       // v3 新增：录入时屏幕宽（px），0=未知
    public final int recordedHeight;      // v3 新增：录入时屏幕高（px），0=未知
    public final List<GestureEvent> events; // 有序事件列表
}
```

> **v3 新增三字段的用途（决策 4，平板支持）**：平板可自由旋转，旋转后屏幕宽高互换，
> 竖屏录入的坐标在横屏下**可能仍落在 `[0,w]×[0,h]` 内、却指向完全不同的位置** —— 单纯的 R6 范围校验挡不住这种「合法但语义错误」的坐标。
> 因此把录入时的方向与分辨率随方案一起存下来，播放前比对当前屏幕：不一致则拒绝播放并提示，**不做自动缩放换算**。
> 完整判定规则见 `04-api-contracts.md §9.1` 与 `03-domain-rules.md R1-6`。
> `0` 值表示历史数据/未知，此时跳过方向与分辨率校验、仅做范围校验（向后兼容）。

## 4. Room Entity（包路径：`data/db/entity/`）

> ⚠️ **v3 变更（评审 P1-9）**：Entity 的包路径**统一为 `data/db/entity/`**（`AppDatabase` 在 `data/db/`，Entity 在其子包 `entity/`）。
> 旧版 `01-foundation.md §5` 把 `db/` 与 `entity/` 画成平级目录，与 `M06 §5` 的 keep 规则 `com.example.easytap.data.db.entity.**` 不匹配 →
> 若按平级实现为 `data/entity/`，keep 规则匹配不到任何类，release 混淆后 Gson 字段名被改、坐标解析失败。
> `01-foundation.md §5` 已按本节修正，两处必须一致。
>
> **只有两张表**：`SchemeEntity`、`GestureEventEntity`。**不存在 `PointEntity`** —— 轨迹点经 `points_json` 内联存储（见 §4.3），
> 旧版 `01-foundation.md §5` 提到的 `PointEntity` 是幽灵实体，已删除。

### 4.1 `SchemeEntity`

| 列名 | 类型 | 约束 | 说明 |
|---|---|---|---|
| `id` | INTEGER | PK, AUTOINCREMENT | |
| `name` | TEXT | NOT NULL | |
| `repeat_mode` | TEXT | NOT NULL | ONCE / COUNT / INFINITE |
| `repeat_count` | INTEGER | NOT NULL, DEFAULT 1 | |
| `loop_interval_seconds` | REAL | NOT NULL, DEFAULT 0 | |
| `created_at` | INTEGER | NOT NULL | epoch millis |
| `updated_at` | INTEGER | NOT NULL | |
| `last_run_at` | INTEGER | NOT NULL, DEFAULT 0 | |
| **`recorded_orientation`** | **INTEGER** | **NOT NULL, DEFAULT 0** | **v3 新增（决策 4）**：坐标录入时的屏幕方向。`0`=未知/历史数据，`1`=竖屏，`2`=横屏（取值同 `Configuration.ORIENTATION_*`）。用于平板旋转后拒绝使用语义失效的坐标，完整规则见 `04-api-contracts.md §9.1` |
| **`recorded_width`** / **`recorded_height`** | **INTEGER** | **NOT NULL, DEFAULT 0** | **v3 新增（决策 4）**：录入时的屏幕宽高（px）。`0`=未知。用于在方向相同但分辨率不同的设备/多窗口场景下判断坐标是否仍有效；R6 据此拒绝播放并提示，**不做自动缩放** |

### 4.2 `GestureEventEntity`

| 列名 | 类型 | 约束 | 说明 |
|---|---|---|---|
| `id` | INTEGER | PK, AUTOINCREMENT | |
| `scheme_id` | INTEGER | NOT NULL, INDEX, FK → scheme(id) ON DELETE CASCADE | |
| `order_index` | INTEGER | NOT NULL | 同 scheme_id 内唯一 |
| `type` | TEXT | NOT NULL | **CLICK / LONG_PRESS / SWIPE**（`DOUBLE_CLICK` 已按决策 7 删除；残留值按 §2.1 降级为 CLICK） |
| `points_json` | TEXT | NOT NULL | Gson 序列化 `List<GesturePoint>` |
| `duration_ms` | INTEGER | NOT NULL | 写入前按 R2 区间裁剪（`03-domain-rules.md §R2` 越界处理为「UI 拦截 + Builder 裁剪」双层防护） |
| `repeat_count` | INTEGER | NOT NULL, DEFAULT 1 | |
| `delay_seconds` | REAL | NOT NULL, DEFAULT 0 | |
| `interval_seconds` | REAL | NOT NULL, DEFAULT 0 | |
| `remark` | TEXT | NULLABLE | |

**级联删除**：删除方案时必须级联删除其事件（`@ForeignKey(onDelete = CASCADE)`），并在 DAO 中提供 `@Transaction` 方法。

### 4.3 TypeConverter

```java
public class Converters {
    @TypeConverter public String fromPointList(List<GesturePoint> list);  // Gson → JSON；null/空 → "[]"
    @TypeConverter public List<GesturePoint> toPointList(String json);    // JSON → List；解析失败 → emptyList() + LogX.w

    @TypeConverter public String fromGestureType(GestureType t);          // t.name()
    @TypeConverter public GestureType toGestureType(String raw);          // 见 §2.1 旧数据容错：无法识别 → CLICK + LogX.w

    @TypeConverter public String fromRepeatMode(RepeatMode m);            // m.name()
    @TypeConverter public RepeatMode toRepeatMode(String raw);            // 无法识别 → ONCE + LogX.w（最保守：只跑 1 轮）
}
```
> `GesturePoint` 中的 `timeOffsetMs` 一并序列化，不单独拆表。
> **所有 `toXxx` 转换器都不得抛异常** —— 一行脏数据不应导致整个方案查询失败、列表空白（评审 P2-19 同类风险的推广）。
> Gson 序列化字段必须在 `app/src/main/keepRules/rules.keep` 中 keep，否则 release 版字段名被混淆导致坐标解析失败（`M06 §5`）。

## 5. 数据库

```java
@Database(entities = {SchemeEntity.class, GestureEventEntity.class}, version = 1, exportSchema = true)
public abstract class AppDatabase extends RoomDatabase {
    public abstract SchemeDao schemeDao();
    public abstract GestureEventDao gestureEventDao();

    /** 单例；必须在 App.onCreate() 中调用（M06 §3.1） */
    public static void init(Context appContext);
    public static AppDatabase get();
}
```

- **数据库文件名**：`easytap.db`（旧文档写 `autoclicker.db`，属包名残留，评审 P0-1）。
- 单例构建：
  ```java
  Room.databaseBuilder(appContext, AppDatabase.class, "easytap.db")
      .fallbackToDestructiveMigration()   // 见下方迁移策略
      .build();
  ```
- **禁止在主线程执行 DB 操作**（保留 Room 默认的主线程校验，即**不要**调用 `allowMainThreadQueries()`）。
- **迁移策略（v3 明确，评审 P1-17）**：旧版此处写「不做迁移逻辑（但保留 `fallbackToDestructiveMigration()` **之外的**显式迁移骨架）」—— 该表述自相矛盾、无法实现。v3 明确为：
  - `version = 1`，**不写任何 `Migration`**；
  - **开发期**保留 `.fallbackToDestructiveMigration()`，避免改表后版本不匹配直接崩溃（会清空数据，仅限开发期可接受）；
  - **首次正式发布前必须移除该调用**，改为为每个版本递增编写显式 `Migration`（`1 → 2` 等）。正式发布后若仍保留 destructive migration，用户升级会**静默丢失全部方案数据**。
  - 该项已列入 `06-ui-testing.md §4` 发布前检查清单。
- `exportSchema = true` 必须配 `room.schemaLocation`（`M06 §1.4`），导出的 `app/schemas/` 提交 git 作为迁移基线。

## 6. DAO 契约摘要

| 方法 | 说明 |
|---|---|
| `List<SchemeEntity> loadAll()` | 按 `updated_at DESC` 排序 |
| `SchemeEntity loadById(long id)` | |
| `long insert(SchemeEntity)` | 返回自增 id |
| `int update(SchemeEntity)` | |
| `int deleteById(long id)` | 事件由外键级联删除 |
| `List<GestureEventEntity> loadEvents(long schemeId)` | 按 `order_index ASC` |
| `void replaceEvents(long schemeId, List<GestureEventEntity>)` | `@Transaction`：先 delete 后 insert |
| `long insertEvent(GestureEventEntity)` / `updateEvent` / `deleteEvent` | 单事件操作 |

## 7. 非持久化运行时状态（不入库）

```java
public final class RunnerState {   // 进程内单例，经 SchemeExecutor.state() 以 LiveData 暴露
    public final boolean running;
    public final long runningSchemeId;      // 0 = 无
    public final int currentRound;          // 当前第几轮（1-based；未运行时为 0）
    public final int currentEventIndex;     // 当前第几个事件（0-based；未运行时为 -1）
    public final int totalEvents;           // 本轮事件总数（用于 hint 拼装与进度展示）
    public final String hint;               // 用于悬浮窗/通知展示，如 "第 3 轮 · 事件 2/5"

    // v3 新增：不可变对象的创建方式（评审 P2-26 —— 旧版无构造定义，M02 多处需 new 却无顺序约定）
    public static RunnerState idle();                                   // running=false，其余为默认值
    public static RunnerState running(long schemeId, int round, int eventIndex, int totalEvents, String hint);
    public RunnerState withRound(int round, String hint);               // 派生：仅改轮次
    public RunnerState withEventIndex(int index, String hint);          // 派生：仅改事件序号
    public RunnerState withHint(String hint);                           // 派生：仅改提示（异步校验失败时用，M02 §4.2）
    public RunnerState stopped(String hint);                            // 派生：running=false 并保留 hint 供 UI 展示失败原因
}
```

> - 该状态**不做持久化**；进程被杀后视为已停止（R10-2）。
> - 契约层面见 `04-api-contracts.md §5.1`（`RunnerState` 独立契约章节）。
> - **为什么用派生方法而非全参构造**：`RunnerState` 在播放过程中被高频部分更新（轮次变化、事件序号变化、hint 变化），
>   全参构造要求每次传全部 6 个字段，极易在 `M02 §4.3` 的递归调用中传错顺序（`int` 参数错位编译器不报错）。
>   派生方法把「改哪个」写在方法名上，可读且防错。
> - `totalEvents` 为 v3 新增字段：`06-ui-testing.md §4.1` 悬浮窗状态行需显示「运行中 · 第 N 轮」，`M02 §4.3` 的 `updateState("第 N 轮 · 事件 1/M")` 需要 M，
>   旧版 `RunnerState` 无处存放该值，只能在 hint 字符串里硬拼 → UI 无法结构化取值。

---

## 8. 当前任务（Task Center）—— 新增，对齐参考图「载入」

参考图 2 的方案列表提供「载入」操作，即把某个方案设为**当前任务**（悬浮窗执行目标、编辑区编辑对象）。
因此需要一份**轻量的当前任务指针**，它与方案数据本身分离：

| 项 | 存储位置 | 说明 |
|---|---|---|
| `current_scheme_id` | `SharedPreferences`（文件 `sp_task_center`） | `long`，`0` 表示无当前任务 |
| `float_ball_enabled` | 同上 | 悬浮球总开关，默认 `false` |
| `float_panel_collapsed` | 同上 | 悬浮窗是否处于收起态 |
| `float_x` / `float_y` | 同上 | 悬浮窗收起态坐标 |

**规则：**
1. 「载入」= `TaskCenter.load(schemeId)`，仅改指针，不改方案数据。
2. 当前任务指向的方案被删除时，必须 `TaskCenter.clear()`（指针归 0）。
3. `Application` 启动时应校验指针有效性（对应方案是否仍存在），无效则清零 —— 实现为 `TaskCenter.validateOnStartup()`，由 `App.onCreate()` 调用（`M06 §3.1`），在 `Executors.io()` 线程查库。
4. 悬浮窗的「当前任务 / 循环次数」直接读 `TaskCenter.current()`；循环次数在悬浮窗上被 `[−][+]` 修改时，
   直接 `SchemeRepository.updateSchemeConfig(id, mode, count, loopInterval)` 写库，**不需要点保存**。
   ⚠️ 与主界面策略不同：主界面改循环次数需点「保存」（`M04 §2.3`），悬浮窗为即时写库（R14-5）。两处差异是有意设计，勿统一。
5. **「无限」勾选与 `repeatCount` 的关系（评审 P2-24）**：勾选「无限」时**保留 `repeatCount` 原值**、仅禁用步进器交互；
   取消勾选后恢复为 `COUNT` + 原值（原值为 1 则 `ONCE`）。禁止在勾选时把 `repeatCount` 清零 —— 否则用户的 22 次设置会静默丢失。
   循环模式推导规则见 `06-ui-testing.md §3.3`。

## 9. 循环次数的两处含义（易混淆，AI 必须区分）

| 概念 | 字段 | 位置 | 说明 |
|---|---|---|---|
| 方案循环次数 | `Scheme.repeatCount` + `RepeatMode` | 主界面「循环次数」步进器、悬浮窗「循环次数」行 | 整个方案跑几轮 |
| 单事件重复次数 | `GestureEvent.repeatCount` | 事件明细弹窗 | 该事件在一次轮次内重复几次 |

参考图 2 中「循环 22 次」与悬浮窗「循环次数」均指**方案级**循环次数。

---

## 10. v3 变更（本文件）

| 变更 | 来源 |
|---|---|
| §2.1 删除 `DOUBLE_CLICK` 枚举值；新增旧数据容错规则（无法识别的 type 降级为 CLICK + `LogX.w`，不得抛异常） | 决策 7 + 评审 P2-19 |
| §3.1 `GesturePoint.x/y` 注释去掉「以竖屏自然方向为准」，改为「录入当时的屏幕方向」，并说明跨方向有效性由 R1-5/R1-6 保证 | 决策 4 |
| §4 章节标题明确包路径为 `data/db/entity/`；新增真源说明，删除幽灵实体 `PointEntity` | 评审 P1-9 |
| §4.2 `type` 列取值删除 `DOUBLE_CLICK`；`duration_ms` 补裁剪要求 | 决策 7 + 评审 P2-25 |
| §4.3 补全 `GestureType` / `RepeatMode` 转换器签名；明确所有 `toXxx` 不得抛异常 | 评审 P2-19 |
| §5 数据库名 `autoclicker.db` → **`easytap.db`**；补 `init/get` 签名；**重写自相矛盾的迁移策略**（开发期 destructive、发布前必须移除）；补 schema 导出要求 | 评审 P0-1 / P1-17 |
| §7 `RunnerState` 新增 `totalEvents` 字段与静态工厂 + 派生方法（消除「多处 new 却无构造约定」的缺口） | 评审 P2-26 |
| §8 规则 3 明确为 `validateOnStartup()`；规则 4 补主界面/悬浮窗保存策略差异警告；新增规则 5（无限勾选保留原值） | 评审 P2-24 + `M06 §3.1` |

---