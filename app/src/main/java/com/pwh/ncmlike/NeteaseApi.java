package com.pwh.ncmlike;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 网易云「旧版 /api/」接口客户端 —— 不需要 weapi 的 AES/RSA 加密，
 * 只需要一条带 MUSIC_U 的 Cookie。
 */
public class NeteaseApi {

    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String BASE = "https://music.163.com";

    private static String uidCache = null;

    public static class Song {
        public String id = "";
        public String name = "";
        public String artists = "";

        @Override
        public String toString() {
            return name + " - " + artists + " (" + id + ")";
        }
    }

    // ---------------------------------------------------------------- HTTP

    private static String request(String url, String cookie, String postBody) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(12000);
            c.setReadTimeout(12000);
            c.setRequestProperty("Referer", "https://music.163.com");
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("Cookie", cookie == null ? "" : cookie);
            if (postBody != null) {
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                OutputStream os = c.getOutputStream();
                os.write(postBody.getBytes("UTF-8"));
                os.flush();
                os.close();
            } else {
                c.setRequestMethod("GET");
            }
            int code = c.getResponseCode();
            InputStream is = (code >= 400) ? c.getErrorStream() : c.getInputStream();
            String body = "";
            if (is != null) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
                is.close();
                body = new String(bo.toByteArray(), "UTF-8");
            }
            if (code != 200) throw new RuntimeException("HTTP " + code + " " + body);
            return body;
        } finally {
            c.disconnect();
        }
    }

    // -------------------------------------------------------------- 搜索

    /** 用「歌名 歌手」搜索，挑可信度最高的一首；找不到可信结果返回 null。 */
    public static Song search(String cookie, String title, String artist) throws Exception {
        String kw = (title == null ? "" : title) + " " + (artist == null ? "" : artist);
        String url = BASE + "/api/search/get?s=" + URLEncoder.encode(kw.trim(), "UTF-8")
                + "&type=1&limit=30&offset=0";
        String body = request(url, cookie, null);
        JSONObject root = new JSONObject(body);
        JSONObject result = root.optJSONObject("result");
        if (result == null) return null;
        JSONArray songs = result.optJSONArray("songs");
        if (songs == null || songs.length() == 0) return null;

        String nt = norm(title);
        String na = norm(artist);

        Song best = null;
        int bestScore = 0;
        for (int i = 0; i < songs.length(); i++) {
            JSONObject o = songs.optJSONObject(i);
            if (o == null) continue;
            Song s = new Song();
            s.id = String.valueOf(o.optLong("id"));
            s.name = o.optString("name", "");
            JSONArray ar = o.optJSONArray("artists");
            StringBuilder sb = new StringBuilder();
            if (ar != null) {
                for (int k = 0; k < ar.length(); k++) {
                    JSONObject a = ar.optJSONObject(k);
                    if (a == null) continue;
                    if (sb.length() > 0) sb.append("/");
                    sb.append(a.optString("name", ""));
                }
            }
            s.artists = sb.toString();

            String cs = norm(s.name);
            String ca = norm(s.artists);
            int score = 0;
            if (!nt.isEmpty() && cs.equals(nt)) score += 100;
            else if (!nt.isEmpty() && (cs.contains(nt) || nt.contains(cs))) score += 55;
            if (!na.isEmpty() && ca.contains(na)) score += 45;
            // 明显是翻唱/现场/伴奏的降权
            String rawName = s.name.toLowerCase(Locale.ROOT);
            if (rawName.contains("live") || rawName.contains("伴奏")
                    || rawName.contains("cover") || rawName.contains("翻自")) score -= 30;

            if (score > bestScore) {
                bestScore = score;
                best = s;
            }
        }
        if (best == null || bestScore < 60) return null;
        return best;
    }

    /** 用 trackId 反查歌曲信息（只用于日志确认收藏的是哪首）。 */
    public static Song detail(String cookie, String id) {
        try {
            String url = BASE + "/api/song/detail?ids=[" + id + "]";
            JSONArray arr = new JSONObject(request(url, cookie, null)).optJSONArray("songs");
            if (arr == null || arr.length() == 0) return null;
            JSONObject o = arr.optJSONObject(0);
            if (o == null) return null;
            Song s = new Song();
            s.id = id;
            s.name = o.optString("name", "");
            JSONArray ar = o.optJSONArray("artists");
            StringBuilder sb = new StringBuilder();
            if (ar != null) {
                for (int k = 0; k < ar.length(); k++) {
                    JSONObject a = ar.optJSONObject(k);
                    if (a == null) continue;
                    if (k > 0) sb.append("/");
                    sb.append(a.optString("name", ""));
                }
            }
            s.artists = sb.toString();
            return s;
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------ 用户 ID

    /** 从 Cookie 里拿到自己的 uid（红心歌单 id 等于 uid）。失败返回 null。 */
    public static String uid(String cookie) {
        if (uidCache != null) return uidCache;
        try {
            String body = request(BASE + "/api/nuser/account/get", cookie, null);
            JSONObject o = new JSONObject(body);
            JSONObject acc = o.optJSONObject("account");
            if (acc != null) {
                long id = acc.optLong("id", 0L);
                if (id > 0) {
                    uidCache = String.valueOf(id);
                    return uidCache;
                }
            }
            JSONObject prof = o.optJSONObject("profile");
            if (prof != null) {
                long id = prof.optLong("userId", 0L);
                if (id > 0) {
                    uidCache = String.valueOf(id);
                    return uidCache;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    // -------------------------------------------------------- 是否已收藏

    /**
     * 查这首歌是否已在「我喜欢的音乐」里。
     * true = 已收藏，false = 未收藏，null = 查不到（调用方按未收藏处理）。
     */
    public static Boolean isLiked(String cookie, String trackId) {
        if (cookie == null || cookie.trim().isEmpty()) return null;
        String uid = uid(cookie);
        if (uid == null) return null;

        // 1) 红心 id 列表（POST）
        try {
            String body = request(BASE + "/api/song/like/get", cookie, "uid=" + uid);
            JSONObject o = new JSONObject(body);
            if (o.optInt("code", 0) == 200) {
                JSONArray ids = o.optJSONArray("ids");
                if (ids != null) return contains(ids, trackId);
            }
        } catch (Exception ignored) {
        }
        // 2) 红心 id 列表（GET）
        try {
            String body = request(BASE + "/api/song/like/get?uid=" + uid, cookie, null);
            JSONArray ids = new JSONObject(body).optJSONArray("ids");
            if (ids != null) return contains(ids, trackId);
        } catch (Exception ignored) {
        }
        // 3) 兜底：直接看「我喜欢的音乐」歌单
        try {
            String body = request(BASE + "/api/playlist/detail?id=" + uid, cookie, null);
            JSONObject res = new JSONObject(body).optJSONObject("result");
            if (res != null) {
                JSONArray tids = res.optJSONArray("trackIds");
                if (tids != null) return contains(tids, trackId);
                JSONArray tracks = res.optJSONArray("tracks");
                if (tracks != null) return contains(tracks, trackId);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static Boolean contains(JSONArray arr, String trackId) {
        for (int i = 0; i < arr.length(); i++) {
            Object v = arr.opt(i);
            if (v == null) continue;
            if (v instanceof JSONObject) {
                JSONObject jo = (JSONObject) v;
                if (trackId.equals(String.valueOf(jo.optLong("id")))) return Boolean.TRUE;
                if (trackId.equals(jo.optString("trackId", ""))) return Boolean.TRUE;
            } else if (trackId.equals(String.valueOf(v))) {
                return Boolean.TRUE;
            }
        }
        return Boolean.FALSE;
    }

    // -------------------------------------------------------------- 收藏

    /**
     * 幂等收藏：like=true 显式写入，已收藏再调用也不会取消。
     * 返回 null 表示成功，否则返回错误描述。
     */
    public static String like(String cookie, String trackId) {
        if (cookie == null || cookie.trim().isEmpty()) return "未设置 Cookie";
        String[] urls = new String[]{
                BASE + "/api/radio/like?alg=itembased&trackId=" + trackId + "&like=true&time=25",
                BASE + "/api/song/like?trackId=" + trackId + "&like=true&time=25&alg=itembased"
        };
        List<String> errs = new ArrayList<String>();
        for (String u : urls) {
            try {
                String body = request(u, cookie, "csrf_token=");
                JSONObject o = new JSONObject(body);
                int code = o.optInt("code", -1);
                if (code == 200) return null;
                if (code == 301 || code == -462) return "Cookie 失效（code=" + code + "），请重新复制";
                errs.add("code=" + code + " " + o.optString("message", o.optString("msg", "")));
            } catch (Exception e) {
                errs.add(e.getClass().getSimpleName() + ":" + e.getMessage());
            }
        }
        return errs.toString();
    }

    // -------------------------------------------------------------- 工具

    private static String norm(String s) {
        if (s == null) return "";
        String r = s.toLowerCase(Locale.ROOT);
        // 去掉各种括号内容（版本/标注）
        r = r.replaceAll("[\\(（\\[【].*?[\\)）\\]】]", "");
        r = r.replaceAll("\\s+", "");
        r = r.replaceAll("[\\-—·,.，。!！?？'\"“”]", "");
        return r.trim();
    }
}
