package com.example.easytap.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.core.app.NotificationCompat;

import com.example.easytap.R;
import com.example.easytap.core.LogX;
import com.example.easytap.engine.SchemeExecutor;

/** 播放前台服务：显示「正在执行：方案名 · 第 N 轮」通知，带「停止」Action。 */
public final class RunnerForegroundService extends Service {
    private static final String TAG = "RunnerForegroundService";
    private static final String CHANNEL_ID = "easytap_runner";
    private static final int NOTIF_ID = 1001;
    private static final String EXTRA_TITLE = "title";

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /** 启动并显示 notif_runner_title（第 1 轮），带「停止」Action。 */
    public static void start(Context ctx, String schemeName) {
        String title = ctx.getString(R.string.notif_runner_title, schemeName, 1);
        Intent it = new Intent(ctx, RunnerForegroundService.class);
        it.putExtra(EXTRA_TITLE, title);
        startInternal(ctx, it);
    }

    /** 更新通知标题（轮次变化）。 */
    public static void updateProgress(Context ctx, String title) {
        Intent it = new Intent(ctx, RunnerForegroundService.class);
        it.putExtra(EXTRA_TITLE, title);
        startInternal(ctx, it);
    }

    /** 停止并取消通知。 */
    public static void stop(Context ctx) {
        if (ctx == null) return;
        try {
            ctx.stopService(new Intent(ctx, RunnerForegroundService.class));
        } catch (Exception e) {
            LogX.w(TAG, "stop failed", e);
        }
    }

    private static void startInternal(Context ctx, Intent it) {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                ctx.startForegroundService(it);
            } else {
                ctx.startService(it);
            }
        } catch (Exception e) {
            LogX.w(TAG, "start foreground service failed", e);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        createChannel();
        String title = intent != null ? intent.getStringExtra(EXTRA_TITLE) : null;
        if (title == null || title.isEmpty()) {
            title = getString(R.string.notif_runner_title, "", 1);
        }
        Notification n = buildNotification(title);
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Exception e) {
            LogX.w(TAG, "startForeground failed", e);
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        stopForeground(true);
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, getString(R.string.notif_channel_runner), NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification(String title) {
        Intent stopIntent = new Intent(this, StopActionReceiver.class);
        PendingIntent stopPi = PendingIntent.getBroadcast(this, 0, stopIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        NotificationCompat.Builder b = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title)
                .setOngoing(true)
                .addAction(0, getString(R.string.notif_action_stop), stopPi);
        return b.build();
    }

    /** 通知「停止」Action 的静态接收器：跨进程安全调用 SchemeExecutor.stop()。 */
    public static final class StopActionReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            SchemeExecutor.get().stop();
        }
    }
}
