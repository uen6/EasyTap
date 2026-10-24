package com.example.easytap.core;

import android.content.Context;
import android.graphics.Rect;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.WindowManager;
import android.view.WindowMetrics;

/**
 * 屏幕完整尺寸 + 系统栏 insets + 方向。
 * 两组语义必须分开：displayWidth/Height 是「含系统栏」的完整屏幕；safeAreaInsets 是系统栏高度。
 * 结果内存缓存，onConfigurationChanged 时由 App 调用 invalidate() 失效重算（平板旋转后宽高互换）。
 */
public final class ScreenMetrics {
    private static int sWidth = 0;
    private static int sHeight = 0;
    private static int[] sInsets = null;

    private ScreenMetrics() {
    }

    /** 旋转/尺寸变化时失效缓存，重算。 */
    public static void invalidate() {
        sWidth = 0;
        sHeight = 0;
        sInsets = null;
    }

    /** 完整屏幕宽（含状态栏/导航栏），用于坐标范围校验 R1-3。 */
    public static int displayWidth(Context ctx) {
        ensureSize(ctx);
        return sWidth;
    }

    /** 完整屏幕高（含状态栏/导航栏）。 */
    public static int displayHeight(Context ctx) {
        ensureSize(ctx);
        return sHeight;
    }

    private static void ensureSize(Context ctx) {
        if (sWidth > 0) return;
        WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        if (Build.VERSION.SDK_INT >= 30) {
            Rect b = wm.getMaximumWindowMetrics().getBounds();
            sWidth = b.width();
            sHeight = b.height();
        } else {
            DisplayMetrics dm = new DisplayMetrics();
            Display d = wm.getDefaultDisplay();
            d.getRealMetrics(dm);
            sWidth = dm.widthPixels;
            sHeight = dm.heightPixels;
        }
    }

    /**
     * 系统栏 insets。
     * @return int[4] = {statusBarTop, navBarBottom, left, right}，单位 px；取不到时全 0。
     */
    public static int[] safeAreaInsets(Context ctx) {
        if (sInsets != null) return sInsets;
        int top = 0, bottom = 0, left = 0, right = 0;
        if (Build.VERSION.SDK_INT >= 30) {
            WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
            WindowMetrics cur = wm.getCurrentWindowMetrics();
            WindowMetrics max = wm.getMaximumWindowMetrics();
            Rect c = cur.getBounds();
            Rect m = max.getBounds();
            top = Math.max(0, c.top);
            bottom = Math.max(0, m.bottom - c.bottom);
            left = Math.max(0, c.left);
            right = Math.max(0, m.right - c.right);
        }
        // 应用上下文（非 Activity/Service 窗口）取到的 current 与 max 相同，insets 全为 0，
        // 此时回退到系统 dimens，避免悬浮窗/取点层把内容画进状态栏与导航栏。
        if (top == 0) top = statusBarHeight(ctx);
        if (bottom == 0) {
            int navId = ctx.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
            if (navId > 0) bottom = ctx.getResources().getDimensionPixelSize(navId);
        }
        sInsets = new int[]{top, bottom, left, right};
        return sInsets;
    }

    /**
     * 状态栏高度（px）。overlay 窗口在应用上下文下取不到 window insets，
     * 这里用系统 dimens 兜底，保证顶部操作条不会被状态栏压住。
     */
    public static int statusBarHeight(Context ctx) {
        int resId = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (resId > 0) {
            int h = ctx.getResources().getDimensionPixelSize(resId);
            if (h > 0) return h;
        }
        return Math.round(24 * ctx.getResources().getDisplayMetrics().density);
    }

    /** 坐标是否在完整屏幕范围内（R1-3）。 */
    public static boolean inScreen(Context ctx, float x, float y) {
        return x >= 0 && y >= 0 && x <= displayWidth(ctx) && y <= displayHeight(ctx);
    }

    /** 当前屏幕方向：Configuration.ORIENTATION_PORTRAIT / LANDSCAPE / UNDEFINED。 */
    public static int orientation(Context ctx) {
        return ctx.getResources().getConfiguration().orientation;
    }
}
