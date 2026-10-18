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

import com.example.easytap.core.LogX;
import com.example.easytap.engine.SchemeExecutor;

/** 播放前台服务：显示"正在执行：方案名 · 第 N 轮"通知，带「停止」Action。 */
public final class RunnerForegroundService extends Service {
    private static final String TAG = "RunnerForegroundService";
    private static final String CHANNEL_ID = "easytap_runner";
    private static final int NOTIF_ID = 1001;
    private static final String EXTRA_NAME = "name";
    private static final String EXTRA_HINT = "hint";

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    public static void start(Context ctx, String schemeName) {
        Intent it = new Intent(ctx, RunnerForegroundService.class);
        it.putExtra(EXTRA_NAME, schemeName);
        startInternal(ctx, it);
    }

    public static void updateProgress(Context ctx, String hint) {
        Intent it = new Intent(ctx, RunnerForegroundService.class);
        it.putExtra(EXTRA_HINT, hint);
        startInternal(ctx, it);
    }

    public static void stop(Context ctx) {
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
        String name = intent != null ? intent.getStringExtra(EXTRA_NAME) : null;
        String hint = intent != null ? intent.getStringExtra(EXTRA_HINT) : null;
        Notification n = buildNotification(name, hint);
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
                    CHANNEL_ID, "播放", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification(String name, String hint) {
        String title = (name == null || name.isEmpty()) ? "正在执行" : "正在执行：" + name;
        String text = (hint == null || hint.isEmpty()) ? "第 1 轮" : hint;

        Intent stopIntent = new Intent(this, StopActionReceiver.class);
        PendingIntent stopPi = PendingIntent.getBroadcast(this, 0, stopIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        NotificationCompat.Builder b = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .addAction(0, "停止", stopPi);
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
