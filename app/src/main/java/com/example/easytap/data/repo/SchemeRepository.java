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
import com.example.easytap.data.model.Scheme;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 方案仓库：封装 Room 读写与 Entity→Model 映射。所有写/同步读操作必须在 io 线程。 */
public final class SchemeRepository {
    private static final String TAG = "SchemeRepository";
    private static final int MAX_SCHEME_COUNT = 20;

    /** 屏幕环境匹配结果。 */
    public enum ScreenMatch {
        /** 可写入 / 可播放。 */
        MATCH,
        /** 方向不同。 */
        MISMATCH_ORIENTATION,
        /** 方向相同但分辨率不同。 */
        MISMATCH_SIZE,
        /** recorded_* 为 0，无法判定 → 按 MATCH 放行。 */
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

    /** 观察方案列表（含 events）。Room LiveData，自动异步，按 created_at DESC。 */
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

    /**
     * 创建方案，内部写入当前屏幕的 recorded_*。
     * 上限判定在此单点实现（R2）：已达 20 个返回 0，不写库。
     * @return 新方案 id；0 = 已达上限。
     */
    public long createScheme(String name) {
        if (db.schemeDao().countSchemes() >= MAX_SCHEME_COUNT) {
            LogX.w(TAG, "scheme limit reached");
            return 0L;
        }
        SchemeEntity e = new SchemeEntity();
        e.name = name;
        e.repeat_count = 1;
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

    /** 删除方案；若删的是当前任务，级联 TaskCenter.clear()。 */
    public void deleteScheme(long id) {
        db.schemeDao().deleteById(id);
        headerCache.remove(id);
        if (TaskCenter.get(appCtx).currentId() == id) {
            TaskCenter.get(appCtx).clear();
        }
    }

    /** 全量覆盖 + orderIndex 重排（0..n-1 连续）。调用前须先 checkScreenMatch。 */
    public void saveEvents(long schemeId, List<GestureEvent> events) {
        assertMatch(schemeId);
        List<GestureEventEntity> list = new ArrayList<>();
        for (int i = 0; i < events.size(); i++) {
            list.add(toEntity(events.get(i), schemeId, i));
        }
        db.gestureEventDao().replaceEvents(schemeId, list);
        touchUpdatedAt(schemeId);
        TaskCenter.get(appCtx).refreshCurrent();
    }

    /** 追加事件（从 max(orderIndex)+1 开始）。调用前须先 checkScreenMatch。 */
    public void appendEvents(long schemeId, List<GestureEvent> events) {
        assertMatch(schemeId);
        int start = maxOrderIndex(schemeId) + 1;
        List<GestureEventEntity> list = new ArrayList<>();
        for (int i = 0; i < events.size(); i++) {
            list.add(toEntity(events.get(i), schemeId, start + i));
        }
        db.gestureEventDao().insertAll(list);
        touchUpdatedAt(schemeId);
        TaskCenter.get(appCtx).refreshCurrent();
    }

    /** 更新循环次数；调用方 clamp 到 1~99，本方法内部再 clamp 一次。 */
    public void updateSchemeCount(long id, int count) {
        SchemeEntity e = db.schemeDao().loadById(id);
        if (e == null) return;
        e.repeat_count = Math.max(1, Math.min(99, count));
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

    /** 判断当前屏幕是否与方案录入环境匹配。只读、主线程安全（读内存头缓存，不查库）。 */
    public ScreenMatch checkScreenMatch(long schemeId) {
        int[] h = headerCache.get(schemeId);
        if (h == null) {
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
        return new Scheme(se.id, se.name, se.repeat_count, se.created_at, se.updated_at,
                se.last_run_at, se.recorded_orientation, se.recorded_width, se.recorded_height, events);
    }

    private GestureEvent toEvent(GestureEventEntity ee) {
        List<GesturePoint> points = Converters.toPointList(ee.points_json);
        return new GestureEvent(ee.id, ee.scheme_id, ee.order_index, Converters.toGestureType(ee.type),
                points, ee.duration_ms, ee.delay_seconds);
    }

    private GestureEventEntity toEntity(GestureEvent ev, long schemeId, int orderIndex) {
        GestureEventEntity ee = new GestureEventEntity();
        ee.scheme_id = schemeId;
        ee.order_index = orderIndex;
        ee.type = Converters.fromGestureType(ev.type);
        ee.points_json = Converters.fromPointList(ev.points);
        ee.duration_ms = ev.durationMs;
        ee.delay_seconds = ev.delaySeconds;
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

    private void assertMatch(long schemeId) {
        ScreenMatch m = checkScreenMatch(schemeId);
        if (m == ScreenMatch.MISMATCH_ORIENTATION || m == ScreenMatch.MISMATCH_SIZE) {
            throw new IllegalStateException("screen mismatch, refuse write");
        }
    }

    private void cacheHeader(long id, int ori, int w, int h) {
        headerCache.put(id, new int[]{ori, w, h});
    }
}
