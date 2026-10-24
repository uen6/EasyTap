package com.example.easytap.data.repo;

import android.content.Context;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.Transformations;

import com.example.easytap.core.Executors;
import com.example.easytap.core.LogX;
import com.example.easytap.core.ScreenMetrics;
import com.example.easytap.data.db.AppDatabase;
import com.example.easytap.data.db.Converters;
import com.example.easytap.data.db.SchemeWithEvents;
import com.example.easytap.data.db.entity.GestureEventEntity;
import com.example.easytap.data.db.entity.SchemeEntity;
import com.example.easytap.data.model.GestureEvent;
import com.example.easytap.data.model.GesturePoint;
import com.example.easytap.data.model.GestureType;
import com.example.easytap.data.model.RepeatMode;
import com.example.easytap.data.model.Scheme;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 方案仓库：封装 Room 读写与 Entity→Model 映射。所有写/同步读操作必须在 io 线程。 */
public final class SchemeRepository {
    private static final String TAG = "SchemeRepository";

    /** 屏幕环境匹配结果（决策 4）。 */
    public enum ScreenMatch {
        MATCH,
        MISMATCH_ORIENTATION,
        MISMATCH_SIZE,
        UNKNOWN
    }

    private static SchemeRepository sInstance;
    private final Context appCtx;
    private final AppDatabase db;
    /** 方案头信息内存缓存：id -> {orientation, width, height}，供 checkScreenMatch 主线程只读。 */
    private final Map<Long, int[]> headerCache = new ConcurrentHashMap<>();

    private SchemeRepository(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
        this.db = AppDatabase.get();
    }

    public static SchemeRepository get(Context ctx) {
        if (sInstance == null) {
            synchronized (SchemeRepository.class) {
                if (sInstance == null) {
                    sInstance = new SchemeRepository(ctx);
                }
            }
        }
        return sInstance;
    }

    /** 观察方案列表（含 events）。Room LiveData，自动异步。 */
    public LiveData<List<Scheme>> observeSchemes() {
        return Transformations.map(db.schemeDao().observeWithEvents(), this::toSchemes);
    }

    /** 同步加载全部方案（仅后台线程调用）。 */
    public List<Scheme> loadSchemesSync() {
        return toSchemes(db.schemeDao().loadAllWithEvents());
    }

    /** 同步加载单个方案（仅后台线程调用）。 */
    public Scheme loadScheme(long id) {
        SchemeWithEvents swe = db.schemeDao().loadWithEvents(id);
        return swe == null ? null : toScheme(swe);
    }

    /** 创建方案；自动写入 recorded_orientation/width/height（决策 4）。 */
    public long createScheme(String name) {
        SchemeEntity e = new SchemeEntity();
        e.name = name == null || name.isEmpty() ? "未命名方案" : name;
        e.repeat_mode = RepeatMode.ONCE.name();
        e.repeat_count = 1;
        e.loop_interval_seconds = 0f;
        long now = System.currentTimeMillis();
        e.created_at = now;
        e.updated_at = now;
        e.last_run_at = 0L;
        e.recorded_orientation = ScreenMetrics.orientation(appCtx);
        e.recorded_width = ScreenMetrics.displayWidth(appCtx);
        e.recorded_height = ScreenMetrics.displayHeight(appCtx);
        long id = db.schemeDao().insert(e);
        cacheHeader(id, e.recorded_orientation, e.recorded_width, e.recorded_height);
        return id;
    }

    public void renameScheme(long id, String name) {
        SchemeEntity e = db.schemeDao().loadById(id);
        if (e == null) return;
        e.name = name;
        e.updated_at = System.currentTimeMillis();
        db.schemeDao().update(e);
        TaskCenter.get(appCtx).refreshCurrent();
    }

    /** 删除方案；若删的是当前任务，级联清空指针（04 §8 规则 2）。 */
    public void deleteScheme(long id) {
        db.schemeDao().deleteById(id);
        headerCache.remove(id);
        // 指针回调放到主线程：删除是在 io 线程发起的，直接改 LiveData 会崩
        Executors.main().post(() -> TaskCenter.get(appCtx).onSchemeDeleted(id));
        LogX.i(TAG, "deleteScheme id=" + id);
    }

    /** 全量覆盖 + orderIndex 重排（0..n-1 连续）。调用前须先 checkScreenMatch。 */
    public void saveEvents(long schemeId, List<GestureEvent> events) {
        ScreenMatch m = checkScreenMatch(schemeId);
        if (m == ScreenMatch.MISMATCH_ORIENTATION || m == ScreenMatch.MISMATCH_SIZE) {
            throw new IllegalStateException("screen mismatch, refuse saveEvents");
        }
        List<GestureEventEntity> list = new ArrayList<>();
        int i = 0;
        for (GestureEvent ev : events) {
            list.add(toEntity(ev, schemeId, i++));
        }
        db.gestureEventDao().replaceEvents(schemeId, list);
        touchUpdatedAt(schemeId);
        TaskCenter.get(appCtx).refreshCurrent();
        LogX.i(TAG, "saveEvents scheme=" + schemeId + " count=" + list.size());
    }

    /** 追加（录制/取点用），从 max(orderIndex)+1 开始。调用前须先 checkScreenMatch。 */
    public void appendEvents(long schemeId, List<GestureEvent> events) {
        ScreenMatch m = checkScreenMatch(schemeId);
        if (m == ScreenMatch.MISMATCH_ORIENTATION || m == ScreenMatch.MISMATCH_SIZE) {
            throw new IllegalStateException("screen mismatch, refuse appendEvents");
        }
        int start = maxOrderIndex(schemeId) + 1;
        int i = start;
        for (GestureEvent ev : events) {
            db.gestureEventDao().insert(toEntity(ev, schemeId, i++));
        }
        touchUpdatedAt(schemeId);
        TaskCenter.get(appCtx).refreshCurrent();
        LogX.i(TAG, "appendEvents scheme=" + schemeId + " count=" + events.size());
    }

    public void updateSchemeConfig(long id, RepeatMode mode, int count, float loopIntervalSec) {
        SchemeEntity e = db.schemeDao().loadById(id);
        if (e == null) return;
        e.repeat_mode = mode == null ? RepeatMode.ONCE.name() : mode.name();
        e.repeat_count = Math.max(1, count);
        e.loop_interval_seconds = loopIntervalSec;
        e.updated_at = System.currentTimeMillis();
        db.schemeDao().update(e);
        TaskCenter.get(appCtx).refreshCurrent();
    }

    public void touchLastRunAt(long id) {
        SchemeEntity e = db.schemeDao().loadById(id);
        if (e == null) return;
        e.last_run_at = System.currentTimeMillis();
        db.schemeDao().update(e);
    }

    /** @deprecated 录制追加目标已统一为 TaskCenter.current()，仅保留供历史排序参考。 */
    @Deprecated
    public Scheme lastUsedScheme() {
        List<SchemeWithEvents> all = db.schemeDao().loadAllWithEvents();
        if (all.isEmpty()) return null;
        Scheme latest = null;
        long maxRun = -1;
        for (SchemeWithEvents swe : all) {
            if (swe.scheme.last_run_at > maxRun) {
                maxRun = swe.scheme.last_run_at;
                latest = toScheme(swe);
            }
        }
        return latest;
    }

    /**
     * 判断当前屏幕是否与方案录入环境匹配。只读、主线程安全（读内存头缓存，不查库）。
     */
    public ScreenMatch checkScreenMatch(long schemeId) {
        int[] h = headerCache.get(schemeId);
        if (h == null) {
            // 缓存未命中：尝试从 DB 加载头信息（后台线程才可调用）
            LogX.w(TAG, "header cache miss for scheme " + schemeId);
            return ScreenMatch.UNKNOWN;
        }
        int recOri = h[0], recW = h[1], recH = h[2];
        if (recOri == 0 && recW == 0 && recH == 0) return ScreenMatch.UNKNOWN;
        int curOri = ScreenMetrics.orientation(appCtx);
        if (recOri != 0 && recOri != curOri) return ScreenMatch.MISMATCH_ORIENTATION;
        int curW = ScreenMetrics.displayWidth(appCtx);
        int curH = ScreenMetrics.displayHeight(appCtx);
        if ((recW != 0 && recW != curW) || (recH != 0 && recH != curH)) return ScreenMatch.MISMATCH_SIZE;
        return ScreenMatch.MATCH;
    }

    /** 供 TaskCenter 删除方案后清理缓存（由 deleteScheme 内部调用）。 */
    void onSchemeDeleted(long id) {
        headerCache.remove(id);
    }

    // ---------- Mapper ----------

    private List<Scheme> toSchemes(List<SchemeWithEvents> list) {
        List<Scheme> out = new ArrayList<>();
        if (list == null) return out;
        for (SchemeWithEvents swe : list) {
            Scheme s = toScheme(swe);
            if (s != null) out.add(s);
        }
        return out;
    }

    private Scheme toScheme(SchemeWithEvents swe) {
        if (swe == null || swe.scheme == null) return null;
        SchemeEntity se = swe.scheme;
        List<GestureEvent> events = new ArrayList<>();
        if (swe.events != null) {
            for (GestureEventEntity ee : swe.events) {
                events.add(toEvent(ee));
            }
        }
        cacheHeader(se.id, se.recorded_orientation, se.recorded_width, se.recorded_height);
        return new Scheme(se.id, se.name, Converters.toRepeatMode(se.repeat_mode), se.repeat_count,
                se.loop_interval_seconds, se.created_at, se.updated_at, se.last_run_at,
                se.recorded_orientation, se.recorded_width, se.recorded_height, events);
    }

    private GestureEvent toEvent(GestureEventEntity ee) {
        List<GesturePoint> points = Converters.toPointList(ee.points_json);
        return new GestureEvent(ee.id, ee.scheme_id, ee.order_index, Converters.toGestureType(ee.type),
                points, ee.duration_ms, ee.repeat_count, ee.delay_seconds, ee.interval_seconds, ee.remark);
    }

    private GestureEventEntity toEntity(GestureEvent ev, long schemeId, int orderIndex) {
        GestureEventEntity ee = new GestureEventEntity();
        ee.scheme_id = schemeId;
        ee.order_index = orderIndex;
        ee.type = Converters.fromGestureType(ev.type);
        ee.points_json = Converters.fromPointList(ev.points);
        ee.duration_ms = ev.durationMs;
        ee.repeat_count = ev.repeatCount;
        ee.delay_seconds = ev.delaySeconds;
        ee.interval_seconds = ev.intervalSeconds;
        ee.remark = ev.remark;
        return ee;
    }

    private int maxOrderIndex(long schemeId) {
        List<GestureEventEntity> list = db.gestureEventDao().loadEvents(schemeId);
        int max = -1;
        for (GestureEventEntity e : list) {
            if (e.order_index > max) max = e.order_index;
        }
        return max;
    }

    private void touchUpdatedAt(long schemeId) {
        SchemeEntity e = db.schemeDao().loadById(schemeId);
        if (e != null) {
            e.updated_at = System.currentTimeMillis();
            db.schemeDao().update(e);
        }
    }

    private void cacheHeader(long id, int ori, int w, int h) {
        headerCache.put(id, new int[]{ori, w, h});
    }
}
