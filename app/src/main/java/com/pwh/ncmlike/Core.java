package com.pwh.ncmlike;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.provider.Settings;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 公共配置 + 收藏动作。
 *
 * 触发规则：可调窗口（默认 3 秒）内按 2 次「暂停/播放」
 *   · 当前歌曲未收藏  -> 收藏到「我喜欢的音乐」
 *   · 当前歌曲已收藏  -> 不做任何改动
 */
public class Core {

    public static final String PREFS = "cfg";
    public static final String K_COOKIE = "cookie";
    public static final String K_RUNNING = "running";
    public static final String K_USE_ID = "use_media_id";
    public static final String K_LIKED = "liked_ids";
    public static final String K_WINDOW_SEC = "window_sec";

    /** 按 2 次，固定 */
    public static final int CLICKS = 2;
    /** 触发窗口默认 3 秒，可在 App 里改 1–10 秒 */
    public static final int DEFAULT_WINDOW_SEC = 3;
    public static final int MIN_WINDOW_SEC = 1;
    public static final int MAX_WINDOW_SEC = 10;
    /** 触发后的冷却，避免同一次连按重复触发 */
    public static final long COOLDOWN_MS = 5000L;

    private static long lastLikeAt = 0L;

    public static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static int clicks(Context c) {
        return CLICKS;
    }

    /** 触发窗口秒数（1–10，默认 3） */
    public static int windowSec(Context c) {
        int v = prefs(c).getInt(K_WINDOW_SEC, DEFAULT_WINDOW_SEC);
        if (v < MIN_WINDOW_SEC) v = MIN_WINDOW_SEC;
        if (v > MAX_WINDOW_SEC) v = MAX_WINDOW_SEC;
        return v;
    }

    public static long windowMs(Context c) {
        return windowSec(c) * 1000L;
    }

    public static String cookie(Context c) {
        String s = prefs(c).getString(K_COOKIE, "");
        return s == null ? "" : s.trim();
    }

    public static boolean useMediaId(Context c) {
        return prefs(c).getBoolean(K_USE_ID, true);
    }

    public static ComponentName listener(Context c) {
        return new ComponentName(c.getPackageName(), NlsService.class.getName());
    }

    /** 是否已授予「通知使用权」 */
    public static boolean hasAccess(Context c) {
        try {
            String flat = Settings.Secure.getString(
                    c.getContentResolver(), "enabled_notification_listeners");
            if (flat == null || flat.length() == 0) return false;
            String pkg = c.getPackageName();
            String[] parts = flat.split(":");
            for (String p : parts) {
                if (p == null || p.length() == 0) continue;
                ComponentName cn = ComponentName.unflattenFromString(p);
                if (cn != null && pkg.equals(cn.getPackageName())) return true;
                if (p.startsWith(pkg + "/")) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** 找到网易云的 MediaController，找不到返回 null */
    public static MediaController find(Context c) {
        MediaSessionManager msm =
                (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
        if (msm == null) return null;
        List<MediaController> list;
        try {
            list = msm.getActiveSessions(listener(c));
        } catch (Throwable t) {
            return null;
        }
        if (list == null) return null;
        for (MediaController mc : list) {
            String pkg = mc.getPackageName();
            if (pkg == null) continue;
            if (pkg.contains("cloudmusic") || pkg.contains("netease")) return mc;
        }
        return null;
    }

    /** 返回 {标题, 歌手, 播放器上报的歌曲ID}，读不到返回 null */
    public static String[] meta(MediaController mc) {
        MediaMetadata md;
        try {
            md = mc.getMetadata();
        } catch (Throwable t) {
            return null;
        }
        if (md == null) return null;
        String title = md.getString(MediaMetadata.METADATA_KEY_TITLE);
        String artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
        if (artist == null || artist.length() == 0) {
            artist = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        }
        String id = md.getString(MediaMetadata.METADATA_KEY_MEDIA_ID);
        return new String[]{nz(title), nz(artist), nz(id)};
    }

    private static String nz(String s) {
        return s == null ? "" : s.trim();
    }

    // ------------------------------------------------------------ 收藏动作

    public static void likeCurrent(final Context ctx, final String reason) {
        final Context app = ctx.getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    doLike(app, reason);
                } catch (Throwable t) {
                    Logs.add("收藏异常: " + t.getClass().getSimpleName() + " " + t.getMessage());
                }
            }
        }, "ncmlike-worker");
        t.setDaemon(true);
        t.start();
    }

    private static void doLike(Context c, String reason) {
        long now = System.currentTimeMillis();
        if (now - lastLikeAt < 1200L) {
            Logs.add("冷却中，忽略（" + reason + "）");
            return;
        }

        String cookie = cookie(c);
        if (cookie.length() == 0) {
            Logs.add("未设置 Cookie，无法收藏");
            return;
        }
        if (!hasAccess(c)) {
            Logs.add("缺少通知使用权，读不到播放器");
            return;
        }
        MediaController mc = find(c);
        if (mc == null) {
            Logs.add("没找到网易云音乐会话（是否正在播放？）");
            return;
        }
        String[] m = meta(mc);
        if (m == null) {
            Logs.add("读不到当前歌曲信息");
            return;
        }
        String title = m[0];
        String artist = m[1];
        String mediaId = m[2];
        String trackId = null;

        // 1) 优先用播放器上报的 ID：网易云会把它填成歌曲 id，最准
        if (useMediaId(c) && mediaId.matches("\\d{3,}")) {
            NeteaseApi.Song d = NeteaseApi.detail(cookie, mediaId);
            if (d != null) {
                trackId = mediaId;
                if (d.name != null && d.name.length() > 0) title = d.name;
                if (d.artists != null && d.artists.length() > 0) artist = d.artists;
            }
        }

        // 2) 退化为按「歌名 歌手」搜索
        if (trackId == null) {
            if (title.length() == 0 && artist.length() == 0) {
                Logs.add("读不到当前歌曲信息");
                return;
            }
            try {
                NeteaseApi.Song s = NeteaseApi.search(cookie, title, artist);
                if (s == null) {
                    Logs.add("搜索无可信匹配，已放弃（避免收藏错版本）");
                    return;
                }
                trackId = s.id;
                Logs.add("匹配到: " + s.name + " - " + s.artists);
            } catch (Exception e) {
                Logs.add("搜索失败: " + e.getClass().getSimpleName());
                return;
            }
        }

        // 3) 已收藏就什么都不做
        if (isLikedLocally(c, trackId)) {
            Logs.add("已收藏，不改动: " + title);
            return;
        }
        Boolean liked = NeteaseApi.isLiked(cookie, trackId);
        if (liked == null) {
            Logs.add("查询收藏状态失败，按未收藏处理");
        } else if (liked.booleanValue()) {
            markLiked(c, trackId);
            Logs.add("已收藏，不改动: " + title);
            return;
        }

        // 4) 收藏（like=true 是幂等的，不会把红心取消掉）
        String err = NeteaseApi.like(cookie, trackId);
        if (err == null) {
            lastLikeAt = System.currentTimeMillis();
            markLiked(c, trackId);
            Logs.add("已加入「我喜欢的音乐」: " + title + " - " + artist);
        } else {
            Logs.add("收藏失败: " + err);
        }
    }

    // -------------------------------------------------- 本地已收藏缓存（兜底）

    private static Set<String> likedCache(Context c) {
        SharedPreferences p = prefs(c);
        Set<String> s = p.getStringSet(K_LIKED, null);
        return s == null ? new HashSet<String>() : new HashSet<String>(s);
    }

    private static boolean isLikedLocally(Context c, String trackId) {
        return likedCache(c).contains(trackId);
    }

    private static void markLiked(Context c, String trackId) {
        Set<String> s = likedCache(c);
        s.add(trackId);
        if (s.size() > 800) s.clear();
        prefs(c).edit().putStringSet(K_LIKED, s).apply();
    }
}
