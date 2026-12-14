package com.pwh.ncmlike;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedList;
import java.util.Locale;

/** 极简内存日志，重启即清空。 */
public class Logs {

    private static final SimpleDateFormat FMT = new SimpleDateFormat("HH:mm:ss", Locale.CHINA);
    private static final LinkedList<String> LINES = new LinkedList<String>();
    private static final int MAX = 300;

    public static synchronized void add(String s) {
        if (s == null) s = "";
        LINES.addLast(FMT.format(new Date()) + "  " + s);
        while (LINES.size() > MAX) LINES.removeFirst();
    }

    public static synchronized void clear() {
        LINES.clear();
    }

    public static synchronized String dump() {
        StringBuilder sb = new StringBuilder();
        for (String s : LINES) {
            sb.append(s).append('\n');
        }
        return sb.toString();
    }
}
