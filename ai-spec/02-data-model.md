# 02 · 数据模型（唯一数据结构定义）

> 所有持久化字段以本文件为准。**Entity（DB）与 Model（业务）分离**：DB 层用 Room Entity，业务/UI/引擎层用不可变 Model，二者经 Mapper 转换。
> **所有数值范围不在此重复**，一律引用 `03-domain-rules.md R2`。

---

## 1. 概念关系

```
Scheme (方案) 1 ──── n GestureEvent (事件) 1 ──── n GesturePoint (轨迹点)
```

- `CLICK` / `SWIPE` 有 `points`；`WAIT` **没有** `points`（空列表，合法状态）。

---

## 2. 枚举 `GestureType`

```java
public enum GestureType {
    CLICK,   // 点击：单点
    SWIPE,   // 滑动：起点 + 终点
    WAIT     // 等待：无轨迹点，durationMs 即等待时长
}
```

- `WAIT` 不得被坐标校验拒绝，也不得进入 `GestureBuilder`。
- `Converters.toGestureType()` 对无法识别的字符串降级为 `CLICK` 并记 `LogX.w`（脏数据不得导致整表查询失败）。

---

## 3. 业务模型（`data/model/`）

### 3.1 `GesturePoint`

```java
public final class GesturePoint {
    public final float x;           // 屏幕绝对像素 X
    public final float y;           // 屏幕绝对像素 Y
    public final long timeOffsetMs; // 相对本次手势「按下」的时间偏移
}
```

坐标语义为**录入时屏幕方向下的绝对像素**，跨方向有效性由 `03-domain-rules.md R1` 保证，不做自动换算。

### 3.2 `GestureEvent`

```java
public final class GestureEvent {
    public final long id;                   // 本地自增 ID（0 = 新建）
    public final long schemeId;
    public final int orderIndex;            // 方案内顺序，0 起、连续唯一
    public final GestureType type;
    public final List<GesturePoint> points; // WAIT 为空列表（不得为 null）
    public final long durationMs;           // 手势按压时长 / WAIT 等待时长
    public final float delaySeconds;        // 本事件执行前的等待秒数
}
```

- `delaySeconds` 由取点按真实操作间隔生成，无 UI 编辑。
- `durationMs` 取值范围见 R2。
- **`WAIT` 的 `points` 必须为空列表**；其余类型必须 ≥1 个点。

### 3.3 `Scheme`

```java
public final class Scheme {
    public final long id;
    public final String name;
    public final int repeatCount;
    public final long createdAt;
    public final long updatedAt;
    public final long lastRunAt;            // 0 = 从未播放
    public final int recordedOrientation;   // 0=未知，1=竖屏，2=横屏
    public final int recordedWidth;         // 录入时屏幕宽（px），0=未知
    public final int recordedHeight;
    public final List<GestureEvent> events; // 按 orderIndex 升序
}
```

`recordedOrientation/Width/Height` 用于跨方向校验（R1-4）：录入环境与实际屏幕不一致时拒绝播放/取点，**不做缩放换算**。

---

## 4. Room Entity（`data/db/entity/`）

> **只有两张表**；轨迹点经 `points_json` 内联存储。

### 4.1 `SchemeEntity`

| 列名 | 类型 | 约束 | 说明 |
|---|---|---|---|
| `id` | INTEGER | PK, AUTOINCREMENT | |
| `name` | TEXT | NOT NULL | 长度见 R2 |
| `repeat_count` | INTEGER | NOT NULL, DEFAULT 1 | 循环次数，范围见 R2 |
| `created_at` | INTEGER | NOT NULL | epoch millis，列表排序依据 |
| `updated_at` | INTEGER | NOT NULL | |
| `last_run_at` | INTEGER | NOT NULL, DEFAULT 0 | |
| `recorded_orientation` | INTEGER | NOT NULL, DEFAULT 0 | 0=未知，1=竖屏，2=横屏 |
| `recorded_width` | INTEGER | NOT NULL, DEFAULT 0 | |
| `recorded_height` | INTEGER | NOT NULL, DEFAULT 0 | |

### 4.2 `GestureEventEntity`

| 列名 | 类型 | 约束 | 说明 |
|---|---|---|---|
| `id` | INTEGER | PK, AUTOINCREMENT | |
| `scheme_id` | INTEGER | NOT NULL, INDEX, FK → schemes(id) ON DELETE CASCADE | |
| `order_index` | INTEGER | NOT NULL | 同方案内唯一且连续 |
| `type` | TEXT | NOT NULL | `CLICK` / `SWIPE` / `WAIT` |
| `points_json` | TEXT | NOT NULL | Gson 序列化 `List<GesturePoint>`；`WAIT` 存 `"[]"` |
| `duration_ms` | INTEGER | NOT NULL | 写入前按 R2 裁剪 |
| `delay_seconds` | REAL | NOT NULL, DEFAULT 0 | |

**级联删除**：删除方案必须级联删除其事件（`@ForeignKey(onDelete = CASCADE)`），DAO 提供 `@Transaction` 方法。

### 4.3 `Converters`

```java
public class Converters {
    @TypeConverter public String fromPointList(List<GesturePoint> list);  // null/空 → "[]"
    @TypeConverter public List<GesturePoint> toPointList(String json);    // 失败 → emptyList() + LogX.w

    @TypeConverter public String fromGestureType(GestureType t);          // t.name()
    @TypeConverter public GestureType toGestureType(String raw);          // 无法识别 → CLICK + LogX.w
}
```

- 所有 `toXxx` **不得抛异常**：一行脏数据不能导致整个方案查询失败。
- Gson 涉及的字段必须在 `app/src/main/keepRules/rules.keep` 中 keep（`05-modules.md M01 §5`），否则 release 混淆后坐标解析为 0。

---

## 5. 数据库与 DAO

```java
@Database(entities = {SchemeEntity.class, GestureEventEntity.class}, version = 1, exportSchema = true)
public abstract class AppDatabase extends RoomDatabase {
    public abstract SchemeDao schemeDao();
    public abstract GestureEventDao gestureEventDao();
    public static void init(Context appContext);
    public static AppDatabase get();
}
```

- 文件名 `easytap.db`；导出目录 `app/schemas/` 提交 git（`room.schemaLocation`）。
- **开发阶段**使用 `.fallbackToDestructiveMigration()`，改表直接清库，不写 `Migration`；首次正式发布前必须移除并补显式迁移。
- **禁止主线程 DB 操作**（不开启 `allowMainThreadQueries()`）。

### 5.1 DAO 摘要

| 方法 | 说明 |
|---|---|
| `LiveData<List<SchemeWithEvents>> observeWithEvents()` | 按 `created_at DESC` 排序 |
| `List<SchemeWithEvents> loadAllWithEvents()` | 同上，仅后台线程 |
| `SchemeWithEvents loadWithEvents(long id)` | |
| `SchemeEntity loadById(long id)` | |
| `int countSchemes()` | 方案数量，用于上限判定（R2） |
| `long insert(SchemeEntity)` / `int update(SchemeEntity)` / `int deleteById(long id)` | 事件由外键级联删除 |
| `List<GestureEventEntity> loadEvents(long schemeId)` | 按 `order_index ASC` |
| `void replaceEvents(long schemeId, List<GestureEventEntity>)` | `@Transaction`：先 delete 后 insert |

---

## 6. 运行时状态 `RunnerState`（不持久化）

```java
public final class RunnerState {
    public final boolean running;
    public final long runningSchemeId;      // 0 = 无
    public final int currentRound;          // 1-based；未运行 = 0
    public final int currentEventIndex;     // 0-based；未运行 = -1
    public final int totalEvents;
    public final String hint;               // 失败原因等，直接是文案 key 对应的已格式化文本

    public static RunnerState idle();
    public static RunnerState running(long schemeId, int round, int eventIndex, int totalEvents, String hint);
    public RunnerState withRound(int round, String hint);
    public RunnerState withEventIndex(int index, String hint);
    public RunnerState withHint(String hint);
    public RunnerState stopped(String hint);
}
```

- 不持久化；进程被杀视为已停止（R13）。
- 悬浮窗状态行需要结构化的 `currentRound` / `currentEventIndex`，不得只靠 `hint` 拼接。

---

## 7. 本地状态（`SharedPreferences`，文件 `sp_task_center`）

| 键 | 类型 | 说明 |
|---|---|---|
| `current_scheme_id` | `long` | `0` = 无当前任务 |
| `float_ball_enabled` | `boolean` | 悬浮球总开关，默认 `false` |
| `float_panel_collapsed` | `boolean` | 悬浮窗是否收起为长条 |
| `float_x` / `float_y` | `int` | 悬浮窗位置（收起态与展开态共用） |

规则：

1. 指针设置路径与清零条件见 `03-domain-rules.md R6`。
2. `App.onCreate()` 调 `TaskCenter.validateOnStartup()` 校验指针有效性（io 线程查库）。
3. LiveData 更新必须线程安全：主线程 `setValue`、子线程 `postValue`。

---

## 8. 三个易混淆概念

| 概念 | 字段 | 出现位置 | 含义 |
|---|---|---|---|
| 方案循环次数 | `Scheme.repeatCount` | 详情页、悬浮窗 | 整个方案跑几轮 |
| 事件前延迟 | `GestureEvent.delaySeconds` | 无 UI | 该事件执行前的等待，取点自动生成 |
| 等待事件 | `GestureEvent.type = WAIT` + `durationMs` | 详情页事件列表 | 用户显式插入的纯等待 |

三者互不替代；事件级没有「重复次数」与「事件内间隔」概念。
