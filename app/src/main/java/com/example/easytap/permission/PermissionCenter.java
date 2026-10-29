package com.example.easytap.permission;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.text.TextUtils;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.example.easytap.core.LogX;
import com.example.easytap.service.AutoClickAccessibilityService;

/** 权限中心（单例）：统一检测 P1/P2/P4 权限并暴露状态。 */
public final class PermissionCenter {
    private static final String TAG = "PermissionCenter";
    private static PermissionCenter sInstance;

    private final Context appCtx;
    private final MutableLiveData<PermissionState> stateLive = new MutableLiveData<>();

    private PermissionCenter(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
    }

    public static PermissionCenter get(Context ctx) {
        if (sInstance == null) {
            synchronized (PermissionCenter.class) {
                if (sInstance == null) {
                    sInstance = new PermissionCenter(ctx);
                }
            }
        }
        return sInstance;
    }

    /** 重新检测全部权限，刷新内部 LiveData；在 Activity.onResume() 等时机调用。 */
    public void refresh() {
        stateLive.setValue(buildState());
    }

    /** 当前状态（LiveData，供 UI 观察）。 */
    public LiveData<PermissionState> state() {
        return stateLive;
    }

    /** 同步获取当前状态快照。 */
    public PermissionState current() {
        PermissionState s = stateLive.getValue();
        return s == null ? buildState() : s;
    }

    private PermissionState buildState() {
        return new PermissionState(
                isAccessibilitySwitchOn(appCtx),
                AutoClickAccessibilityService.isConnected(),
                canDrawOverlays(appCtx),
                canPostNotification(appCtx));
    }

    /** 无障碍开关是否打开（Settings.Secure）。 */
    public static boolean isAccessibilitySwitchOn(Context ctx) {
        String expected = ctx.getPackageName() + "/" + AutoClickAccessibilityService.class.getName();
        String enabled = Settings.Secure.getString(
                ctx.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        TextUtils.SimpleStringSplitter splitter = new TextUtils.SimpleStringSplitter(':');
        splitter.setString(enabled);
        while (splitter.hasNext()) {
            if (expected.equals(splitter.next())) return true;
        }
        return false;
    }

    /** 悬浮窗权限。 */
    public static boolean canDrawOverlays(Context ctx) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx);
    }

    /** 通知权限（API < 33 恒 true）。 */
    public static boolean canPostNotification(Context ctx) {
        if (Build.VERSION.SDK_INT < 33) return true;
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    public boolean gotoAccessibilitySettings(Context ctx) {
        Intent it = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ctx.startActivity(it);
            return true;
        } catch (ActivityNotFoundException e) {
            LogX.e(TAG, "no a11y settings", e);
            return false;
        }
    }

    public boolean gotoOverlaySettings(Context ctx) {
        if (Build.VERSION.SDK_INT < 23) return false;
        Intent it = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + ctx.getPackageName()));
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ctx.startActivity(it);
            return true;
        } catch (ActivityNotFoundException e) {
            LogX.e(TAG, "no overlay settings", e);
            return false;
        }
    }

    /** 跳通知设置页；失败退化为应用详情页。 */
    public boolean gotoNotificationSettings(Context ctx) {
        Intent it = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
        it.putExtra(Settings.EXTRA_APP_PACKAGE, ctx.getPackageName());
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            ctx.startActivity(it);
            return true;
        } catch (ActivityNotFoundException e) {
            LogX.w(TAG, "no notification settings, fallback to app details", e);
            Intent it2 = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + ctx.getPackageName()));
            it2.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                ctx.startActivity(it2);
                return true;
            } catch (ActivityNotFoundException e2) {
                LogX.e(TAG, "no app details settings", e2);
                return false;
            }
        }
    }

    /** 申请通知权限（API < 33 直接返回 false）；结果经 onRequestPermissionsResult 回调，调用方需 refresh()。 */
    public boolean requestNotificationPermission(Activity act, int reqCode) {
        if (Build.VERSION.SDK_INT < 33) return false;
        if (canPostNotification(act)) return true;
        if (ActivityCompat.shouldShowRequestPermissionRationale(act, Manifest.permission.POST_NOTIFICATIONS)) {
            ActivityCompat.requestPermissions(act, new String[]{Manifest.permission.POST_NOTIFICATIONS}, reqCode);
            return true;
        }
        return gotoNotificationSettings(act);
    }
}
