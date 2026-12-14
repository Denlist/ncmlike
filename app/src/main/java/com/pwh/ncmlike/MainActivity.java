package com.pwh.ncmlike;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.session.MediaController;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private EditText edCookie;
    private EditText edWindow;
    private CheckBox cbId;
    private TextView status;
    private TextView descText;
    private TextView logView;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private String lastStatus = "";
    private String lastLog = "";

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            refreshStatus();
            String d = Logs.dump();
            if (!d.equals(lastLog)) {
                lastLog = d;
                logView.setText(d);
            }
            ui.removeCallbacks(this);
            ui.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        ScrollView sc = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        root.setPadding(p, p, p, p);
        sc.addView(root, new ScrollView.LayoutParams(-1, -2));
        setContentView(sc);

        status = new TextView(this);
        status.setTextSize(15);
        status.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(status, new LinearLayout.LayoutParams(-1, -2));

        descText = new TextView(this);
        descText.setTextSize(13);
        descText.setTextColor(Color.parseColor("#666666"));
        descText.setText(descString());
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, -2);
        dlp.topMargin = dp(6);
        root.addView(descText, dlp);

        root.addView(label("触发窗口（秒，1–10，默认 3）：这秒数内按 2 次就触发"), margin(14));
        edWindow = new EditText(this);
        edWindow.setHint(String.valueOf(Core.DEFAULT_WINDOW_SEC));
        edWindow.setInputType(InputType.TYPE_CLASS_NUMBER);
        edWindow.setSingleLine(true);
        edWindow.setTextSize(14);
        edWindow.setText(String.valueOf(Core.windowSec(this)));
        root.addView(edWindow, new LinearLayout.LayoutParams(-1, -2));

        root.addView(label("网易云 Cookie（浏览器登录 music.163.com 后复制 MUSIC_U=… 整段）"), margin(14));
        edCookie = new EditText(this);
        edCookie.setHint("MUSIC_U=xxxxx; __csrf=yyyyy");
        edCookie.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        edCookie.setSingleLine(false);
        edCookie.setMinLines(3);
        edCookie.setTextSize(12);
        edCookie.setTypeface(Typeface.MONOSPACE);
        edCookie.setText(Core.cookie(this));
        root.addView(edCookie, new LinearLayout.LayoutParams(-1, -2));

        cbId = new CheckBox(this);
        cbId.setTextSize(13);
        cbId.setText("优先使用播放器上报的歌曲 ID（更准）");
        cbId.setChecked(Core.useMediaId(this));
        root.addView(cbId, margin(8));

        root.addView(row(
                btn("保存配置", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        save();
                    }
                }),
                btn("通知使用权", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openListenerSettings();
                    }
                }),
                btn("电池白名单", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openBatterySettings();
                    }
                })
        ), margin(10));

        root.addView(row(
                btn("启动监听", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startWatch();
                    }
                }),
                btn("停止", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        stopWatch();
                    }
                })
        ), margin(6));

        root.addView(row(
                btn("立即测试收藏", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Core.likeCurrent(MainActivity.this, "手动");
                        toast("已开始处理，看日志");
                    }
                }),
                btn("探测播放器", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        probe();
                    }
                })
        ), margin(6));

        root.addView(row(
                btn("清空日志", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Logs.clear();
                    }
                })
        ), margin(6));

        root.addView(label("日志"), margin(14));
        logView = new TextView(this);
        logView.setTextSize(11);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextIsSelectable(true);
        logView.setText(Logs.dump());
        root.addView(logView, new LinearLayout.LayoutParams(-1, -2));

        maybeAskNotificationPermission();
        refreshStatus();
    }

    // ------------------------------------------------------------ 交互

    private String descString() {
        return "触发方式：" + Core.windowSec(this) + " 秒内按两下「暂停/播放」\n"
                + "· 当前歌曲没收藏 → 收藏到「我喜欢的音乐」\n"
                + "· 当前歌曲已收藏 → 不做任何改动";
    }

    private void save() {
        String ck = edCookie.getText() == null ? "" : edCookie.getText().toString().trim();

        int sec = Core.DEFAULT_WINDOW_SEC;
        String raw = edWindow.getText() == null ? "" : edWindow.getText().toString().trim();
        if (raw.length() > 0) {
            try {
                sec = Integer.parseInt(raw);
            } catch (NumberFormatException e) {
                sec = -1;
            }
        } else {
            sec = -1;
        }
        if (sec < Core.MIN_WINDOW_SEC || sec > Core.MAX_WINDOW_SEC) {
            sec = Core.DEFAULT_WINDOW_SEC;
            toast("窗口只能填 " + Core.MIN_WINDOW_SEC + "–" + Core.MAX_WINDOW_SEC + " 秒，已重置为 " + sec);
        }
        edWindow.setText(String.valueOf(sec));

        Core.prefs(this).edit()
                .putString(Core.K_COOKIE, ck)
                .putBoolean(Core.K_USE_ID, cbId.isChecked())
                .putInt(Core.K_WINDOW_SEC, sec)
                .apply();
        descText.setText(descString());
        Logs.add("配置已保存：" + sec + " 秒内按 2 次" + (ck.length() == 0 ? "（Cookie 为空）" : ""));
        toast("已保存");
        refreshStatus();
        restartIfRunning();
    }

    /** 改了窗口后重启一次监听，让常驻通知上显示的秒数跟着变 */
    private void restartIfRunning() {
        if (!Core.prefs(this).getBoolean(Core.K_RUNNING, false)) return;
        if (Core.cookie(this).length() == 0 || !Core.hasAccess(this)) return;
        stopService(new Intent(this, WatcherService.class));
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                Core.prefs(MainActivity.this).edit().putBoolean(Core.K_RUNNING, true).apply();
                startWatch();
            }
        }, 600L);
    }

    private void startWatch() {
        if (Core.cookie(this).length() == 0) {
            toast("先填 Cookie 再启动");
            return;
        }
        if (!Core.hasAccess(this)) {
            Logs.add("缺少通知使用权，无法监听");
            toast("请先授予通知使用权");
            openListenerSettings();
            return;
        }
        Intent i = new Intent(this, WatcherService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(i);
            } else {
                startService(i);
            }
        } catch (Throwable t) {
            startService(i);
        }
        Core.prefs(this).edit().putBoolean(Core.K_RUNNING, true).apply();
        Logs.add("已请求启动监听");
        refreshStatus();
    }

    private void stopWatch() {
        stopService(new Intent(this, WatcherService.class));
        Core.prefs(this).edit().putBoolean(Core.K_RUNNING, false).apply();
        Logs.add("已停止");
        refreshStatus();
    }

    private void probe() {
        if (!Core.hasAccess(this)) {
            Logs.add("缺少通知使用权（先去系统里勾选本应用）");
            return;
        }
        MediaController mc = Core.find(this);
        if (mc == null) {
            Logs.add("未检测到网易云播放（是否正在播放？）");
            return;
        }
        String[] m = Core.meta(mc);
        if (m == null) {
            Logs.add("读不到当前歌曲信息");
            return;
        }
        Logs.add("当前: " + m[0] + " - " + m[1] + " / id=" + (m[2].length() == 0 ? "(无)" : m[2]));
    }

    private void refreshStatus() {
        boolean run = Core.prefs(this).getBoolean(Core.K_RUNNING, false);
        boolean acc = Core.hasAccess(this);
        boolean ck = Core.cookie(this).length() > 0;
        String s = (run ? "● 运行中" : "○ 未运行")
                + "   通知使用权: " + (acc ? "已授予" : "未授予")
                + "   Cookie: " + (ck ? "已设置" : "未设置");
        if (!s.equals(lastStatus)) {
            lastStatus = s;
            status.setText(s);
            status.setTextColor(run ? Color.parseColor("#2E7D32") : Color.parseColor("#C62828"));
        }
    }

    private void openListenerSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        } catch (Throwable t) {
            try {
                Intent i = new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS");
                i.putExtra("android.provider.extra.NOTIFICATION_LISTENER_COMPONENT_NAME",
                        Core.listener(this).flattenToString());
                startActivity(i);
            } catch (Throwable t2) {
                toast("打不开设置页，请手动到「通知使用权」里勾选本应用");
            }
        }
    }

    private void openBatterySettings() {
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Throwable t2) {
                toast("请手动在电池设置里允许本应用后台运行");
            }
        }
    }

    private void maybeAskNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1001);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.removeCallbacks(ticker);
        ui.post(ticker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(ticker);
    }

    // ------------------------------------------------------------ 小工具

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private LinearLayout.LayoutParams margin(int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top);
        return lp;
    }

    private TextView label(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button btn(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.rightMargin = dp(6);
        b.setLayoutParams(lp);
        return b;
    }

    private LinearLayout row(View... views) {
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.HORIZONTAL);
        for (View v : views) ll.addView(v);
        return ll;
    }
}
