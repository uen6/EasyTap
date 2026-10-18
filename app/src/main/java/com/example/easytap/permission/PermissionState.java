package com.example.easytap.permission;

/** 权限状态（不可变）。 */
public final class PermissionState {
    /** 无障碍开关（SWITCH_ON）。 */
    public final boolean accessibility;
    /** 无障碍服务已绑定。 */
    public final boolean serviceReady;
    /** 悬浮窗权限。 */
    public final boolean overlay;
    /** 通知权限（13+ 才校验，其余恒 true）。 */
    public final boolean notification;

    public PermissionState(boolean accessibility, boolean serviceReady, boolean overlay, boolean notification) {
        this.accessibility = accessibility;
        this.serviceReady = serviceReady;
        this.overlay = overlay;
        this.notification = notification;
    }

    /** 允许播放：无障碍开关开 且 服务已绑定。 */
    public boolean canRun() {
        return accessibility && serviceReady;
    }

    /** 允许录制：悬浮窗权限。 */
    public boolean canRecord() {
        return overlay;
    }

    /** 允许全屏取点：悬浮窗权限。 */
    public boolean canPickPoint() {
        return overlay;
    }

    /** 允许显示悬浮窗：悬浮窗权限。 */
    public boolean canFloat() {
        return overlay;
    }
}
