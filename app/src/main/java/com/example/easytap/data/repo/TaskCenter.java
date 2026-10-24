package com.example.easytap.data.repo;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.example.easytap.core.Executors;
import com.example.easytap.data.model.Scheme;

/** 当前任务指针：与方案数据分离，存 SharedPreferences（sp_task_center）。 */
public final class TaskCenter {
    private static final String SP_NAME = "sp_task_center";
    private static final String KEY_CURRENT = "current_scheme_id";
    private static final String KEY_FLOAT_ENABLED = "float_ball_enabled";
    private static final String KEY_PANEL_COLLAPSED = "float_panel_collapsed";
    private static final String KEY_FLOAT_X = "float_x";
    private static final String KEY_FLOAT_Y = "float_y";

    private static TaskCenter sInstance;
    private final Context appCtx;
    private final SharedPreferences sp;
    private final SchemeRepository repo;
    private final MutableLiveData<Long> currentIdLive = new MutableLiveData<>(0L);

    private volatile long currentId;
    private volatile Scheme currentScheme;

    private TaskCenter(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
        this.sp = appCtx.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE);
        this.repo = SchemeRepository.get(appCtx);
        this.currentId = sp.getLong(KEY_CURRENT, 0L);
    }

    public static TaskCenter get(Context ctx) {
        if (sInstance == null) {
            synchronized (TaskCenter.class) {
                if (sInstance == null) {
                    sInstance = new TaskCenter(ctx);
                }
            }
        }
        return sInstance;
    }

    /** 0 = 无当前任务。 */
    public long currentId() {
        return currentId;
    }

    /** 当前任务方案（内存缓存快照），可能为 null。主线程安全，不查库。 */
    public Scheme current() {
        return currentScheme;
    }

    /** 载入为当前任务并持久化，仅改指针不改方案数据。 */
    public void load(long schemeId) {
        currentId = schemeId;
        sp.edit().putLong(KEY_CURRENT, schemeId).apply();
        publishCurrentId(schemeId);
        Executors.io().execute(() -> {
            Scheme s = repo.loadScheme(schemeId);
            if (s != null) {
                currentScheme = s;
            }
        });
    }

    /** 指针归零。 */
    public void clear() {
        currentId = 0L;
        currentScheme = null;
        sp.edit().putLong(KEY_CURRENT, 0L).apply();
        publishCurrentId(0L);
    }

    /**
     * 发布当前任务 id。
     * 删除方案时会从 io 线程调用 {@link #clear()}，直接 {@code setValue} 会抛
     * "Cannot invoke setValue on a background thread" 导致闪退，这里统一收敛到主线程。
     */
    private void publishCurrentId(long id) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            currentIdLive.setValue(id);
        } else {
            currentIdLive.postValue(id);
        }
    }

    /**
     * 重新从库里加载当前任务快照。
     * 方案事件被取点/录制改写后必须调用，否则 {@link #current()} 仍是旧快照
     * （悬浮窗「编辑点」据此初始化，旧快照会导致保存时把已有点全部覆盖掉）。
     */
    public void refreshCurrent() {
        long id = currentId;
        if (id == 0L) {
            currentScheme = null;
            return;
        }
        Executors.io().execute(() -> {
            Scheme s = repo.loadScheme(id);
            if (s != null && currentId == id) {
                currentScheme = s;
            }
        });
    }

    public LiveData<Long> currentIdLive() {
        return currentIdLive;
    }

    /** 应用启动时校验指针有效性，无效则清零（io 线程查库，不阻塞主线程）。 */
    public void validateOnStartup() {
        Executors.io().execute(() -> {
            long id = sp.getLong(KEY_CURRENT, 0L);
            if (id == 0) return;
            Scheme s = repo.loadScheme(id);
            Executors.main().post(() -> {
                if (s == null) {
                    currentId = 0L;
                    currentScheme = null;
                    sp.edit().putLong(KEY_CURRENT, 0L).apply();
                    currentIdLive.setValue(0L);
                } else {
                    currentId = id;
                    currentScheme = s;
                    currentIdLive.setValue(id);
                }
            });
        });
    }

    /** 由 SchemeRepository.deleteScheme 调用：若删的是当前任务则清零。 */
    void onSchemeDeleted(long id) {
        if (currentId == id) {
            clear();
        }
    }

    // ---------- 悬浮球开关与悬浮窗状态 ----------

    public boolean floatBallEnabled() {
        return sp.getBoolean(KEY_FLOAT_ENABLED, false);
    }

    public void setFloatBallEnabled(boolean on) {
        sp.edit().putBoolean(KEY_FLOAT_ENABLED, on).apply();
    }

    public boolean panelCollapsed() {
        return sp.getBoolean(KEY_PANEL_COLLAPSED, false);
    }

    public void setPanelCollapsed(boolean collapsed) {
        sp.edit().putBoolean(KEY_PANEL_COLLAPSED, collapsed).apply();
    }

    public void savePosition(int x, int y) {
        sp.edit().putInt(KEY_FLOAT_X, x).putInt(KEY_FLOAT_Y, y).apply();
    }

    public int savedX() {
        return sp.getInt(KEY_FLOAT_X, -1);
    }

    public int savedY() {
        return sp.getInt(KEY_FLOAT_Y, -1);
    }
}
