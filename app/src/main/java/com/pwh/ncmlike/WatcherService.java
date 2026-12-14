package com.pwh.ncmlike;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 被动监听网易云的播放状态。
 *
 * 规则：3 秒内按 2 次「暂停/播放」-> 触发一次收藏检查
 *       （连按 2 次 = 状态来回翻转 2 次，净状态不变，音乐不会真的停）
 *       未收藏 -> 收藏；已收藏 -> 不动。
 */
public class WatcherService extends Service {

    private static final String CH = "watch";
    private static final int NID = 1001;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, MediaController> attached = new HashMap<String, MediaController>();
    private final Map<String, MediaController.Callback> callbacks =
            new HashMap<String, MediaController.Callback>();
    private final ArrayDeque<Long> hits = new ArrayDeque<Long>();

    private MediaSessionManager msm;
    private int lastState = PlaybackState.STATE_NONE;
    private long lastFireAt = 0L;
    private MediaSessionManager.OnActiveSessionsChangedListener sessionsListener;

    private String idleText() {
        return "待命中：" + Core.windowSec(this) + " 秒内按 " + Core.CLICKS + " 次暂停/播放";
    }

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            startForeground(NID, buildNotification(idleText()));
        } catch (Throwable t) {
            // Android 12+ 后台启动前台服务可能被拒，记日志别让进程崩掉
            Logs.add("前台服务启动被系统拒绝: " + t.getClass().getSimpleName());
        }
        msm = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
        if (msm == null) {
            Logs.add("系统不支持 MediaSessionManager");
            return;
        }
        sessionsListener = new MediaSessionManager.OnActiveSessionsChangedListener() {
            @Override
            public void onActiveSessionsChanged(List<MediaController> controllers) {
                attach(controllers);
            }
        };
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, Core.listener(this), handler);
            attach(msm.getActiveSessions(Core.listener(this)));
            Logs.add("监听已启动：3 秒内按 2 次触发");
        } catch (SecurityException e) {
            Logs.add("缺少通知使用权，无法监听");
        } catch (Throwable t) {
            Logs.add("启动失败: " + t.getClass().getSimpleName());
        }
    }

    private void attach(List<MediaController> controllers) {
        if (controllers == null) return;
        for (final MediaController mc : controllers) {
            String pkg = mc.getPackageName();
            if (pkg == null) continue;
            if (!pkg.contains("cloudmusic") && !pkg.contains("netease")) continue;
            final String key = mc.getSessionToken().toString();
            if (attached.containsKey(key)) continue;

            MediaController.Callback cb = new MediaController.Callback() {
                @Override
                public void onPlaybackStateChanged(PlaybackState st) {
                    onState(st);
                }

                @Override
                public void onSessionDestroyed() {
                    String k = mc.getSessionToken().toString();
                    attached.remove(k);
                    callbacks.remove(k);
                }
            };
            mc.registerCallback(cb, handler);
            attached.put(key, mc);
            callbacks.put(key, cb);
            Logs.add("已接入播放器: " + pkg);

            PlaybackState st = mc.getPlaybackState();
            if (st != null) lastState = st.getState();
        }
    }

    private void onState(PlaybackState st) {
        if (st == null) return;
        int s = st.getState();
        boolean play = (s == PlaybackState.STATE_PLAYING);
        boolean pause = (s == PlaybackState.STATE_PAUSED);
        if (!play && !pause) return;
        if (s == lastState) return;
        lastState = s;

        long now = System.currentTimeMillis();
        long window = Core.windowMs(this);
        hits.addLast(Long.valueOf(now));
        while (!hits.isEmpty() && now - hits.peekFirst().longValue() > window) {
            hits.pollFirst();
        }

        if (hits.size() < Core.CLICKS) return;

        hits.clear();
        if (now - lastFireAt < Core.COOLDOWN_MS) return;   // 冷却，防重复触发
        lastFireAt = now;

        Logs.add("检测到 " + Core.windowSec(this) + " 秒内按 " + Core.CLICKS + " 次，检查收藏状态…");
        Core.likeCurrent(this, "连按" + Core.CLICKS + "次");
        updateNotif("已触发，正在检查收藏状态…");
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                updateNotif(idleText());
            }
        }, 4000L);
    }

    private Notification buildNotification(String text) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CH) == null) {
                nm.createNotificationChannel(new NotificationChannel(
                        CH, "连点收藏", NotificationManager.IMPORTANCE_LOW));
            }
        }
        Intent i = new Intent(this, MainActivity.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(this, 0, i, flags);
        Notification.Builder b = (Build.VERSION.SDK_INT >= 26)
                ? new Notification.Builder(this, CH)
                : new Notification.Builder(this);
        b.setContentTitle("NCM 连点收藏")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setOngoing(true)
                .setContentIntent(pi);
        return b.build();
    }

    private void updateNotif(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NID, buildNotification(text));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        try {
            if (msm != null && sessionsListener != null) {
                msm.removeOnActiveSessionsChangedListener(sessionsListener);
            }
        } catch (Throwable ignored) {
        }
        for (Map.Entry<String, MediaController> e : attached.entrySet()) {
            try {
                MediaController.Callback cb = callbacks.get(e.getKey());
                if (cb != null) e.getValue().unregisterCallback(cb);
            } catch (Throwable ignored) {
            }
        }
        attached.clear();
        callbacks.clear();
        Core.prefs(this).edit().putBoolean(Core.K_RUNNING, false).apply();
        Logs.add("监听已停止");
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
