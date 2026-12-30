package com.mert.ada;

import android.content.ComponentName;
import android.content.Context;
import android.os.Build;
import android.provider.Settings;

import java.net.URLEncoder;
import java.util.regex.Pattern;

/**
 * Hata bildirimi metni: konu, açıklama, cihaz bilgisi ve son çökme kaydından GitHub'a gidecek başlık ve gövde.
 * Hiçbir şey kendiliğinden gönderilmez; metin kullanıcıya önizlemede gösterilir, GitHub'da kullanıcı kendisi gönderir.
 * Uygulamada hiçbir anahtar ya da belirteç yoktur.
 */
final class BugReport {
    private BugReport() {}

    /** Konuların Türkçe adları (L.t ile çevrilir); GitHub'a giden başlıkta İngilizce adları kullanılır */
    static final String[] TOPICS = {"Ada görünmüyor", "Müzik", "Arama", "Bildirim", "Şarj", "Navigasyon", "Gemini", "Güncelleme", "Diğer"};
    static final String[] TOPICS_EN = {"Island not showing", "Music", "Calls", "Notifications", "Charging", "Navigation", "Gemini", "Update", "Other"};

    static final String CRASH_HEAD = "### Son çökme kaydı / Last crash";
    /** GitHub "issues/new" bağlantısı bu uzunluğu geçerse kısaltılır (sunucu ve tarayıcı sınırlarının altında) */
    static final int MAX_URL = 7000;

    private static final Pattern PHONE = Pattern.compile("(?<![\\w.])\\+?\\d[\\d ()\\-]{7,}\\d(?![\\w.])");
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+");

    static String title(int topic, String what) {
        String t = topic >= 0 && topic < TOPICS_EN.length ? TOPICS_EN[topic] : "Other";
        String w = what == null ? "" : what.trim().replace('\n', ' ').replace('\r', ' ');
        if (w.length() > 70) w = w.substring(0, 69).trim() + "…";
        return "[" + t + "] " + w;
    }

    /** Önizlemede gösterilen ve gönderilen gövde */
    static String body(int topic, String what, String how, String device, String crash) {
        StringBuilder b = new StringBuilder();
        String tn = topic >= 0 && topic < TOPICS.length ? TOPICS[topic] + " / " + TOPICS_EN[topic] : "Diğer / Other";
        b.append("**Konu / Topic:** ").append(tn).append("\n\n");
        b.append("### Ne oldu? / What happened?\n").append(what == null ? "" : what.trim()).append("\n\n");
        if (how != null && !how.trim().isEmpty())
            b.append("### Nasıl tekrar oluyor? / How to reproduce\n").append(how.trim()).append("\n\n");
        if (device != null && !device.isEmpty()) b.append("### Cihaz / Device\n").append(device).append("\n");
        if (crash != null && !crash.trim().isEmpty())
            b.append(CRASH_HEAD).append("\n```\n").append(sanitize(crash.trim())).append("\n```\n");
        return b.toString();
    }

    /** Çökme kaydından telefon numarası ve e-posta gibi kişisel bilgileri ayıklar (önizlemede ayrıca kontrol edilir) */
    static String sanitize(String s) {
        if (s == null) return "";
        s = EMAIL.matcher(s).replaceAll("[e-posta]");
        java.util.regex.Matcher m = PHONE.matcher(s);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String g = m.group();
            int digits = 0;
            for (int i = 0; i < g.length(); i++) if (Character.isDigit(g.charAt(i))) digits++;
            boolean date = g.matches(".*\\d{4}-\\d{2}-\\d{2}.*"); // çökme kaydının tarihi numara sayılmasın
            m.appendReplacement(out, digits >= 10 && !date ? "[numara]" : java.util.regex.Matcher.quoteReplacement(g));
        }
        m.appendTail(out);
        return out.toString();
    }

    static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return "";
        }
    }

    static String url(String page, String title, String body) {
        return page + "/issues/new?title=" + enc(title) + "&body=" + enc(body);
    }

    /** Bağlantı çok uzunsa önce çökme kaydını, gerekirse metnin sonunu kısaltır. [0] bağlantı, [1] "1" ise kısaltıldı */
    static String[] fitUrl(String page, String title, String body, String note) {
        String u = url(page, title, body);
        if (u.length() <= MAX_URL) return new String[]{u, "0"};
        String b = body;
        int ci = b.indexOf(CRASH_HEAD);
        if (ci >= 0) {
            int open = b.indexOf("```\n", ci);
            int close = open >= 0 ? b.indexOf("\n```", open + 4) : -1;
            if (open >= 0 && close > open) {
                String head = b.substring(0, open + 4), log = b.substring(open + 4, close), tail = b.substring(close);
                int lo = 0, hi = log.length();
                while (lo < hi) { // çökme kaydının sığan en uzun başı
                    int mid = (lo + hi + 1) / 2;
                    String cand = head + log.substring(0, mid) + "\n… " + note + tail;
                    if (url(page, title, cand).length() <= MAX_URL) lo = mid;
                    else hi = mid - 1;
                }
                b = head + log.substring(0, lo) + "\n… " + note + tail;
                u = url(page, title, b);
                if (u.length() <= MAX_URL) return new String[]{u, "1"};
            }
        }
        int lo = 0, hi = b.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (url(page, title, b.substring(0, mid) + "\n\n… " + note).length() <= MAX_URL) lo = mid;
            else hi = mid - 1;
        }
        return new String[]{url(page, title, b.substring(0, lo) + "\n\n… " + note), "1"};
    }

    // ---------------------------------------------------------------- cihaz bilgisi

    static String device(Context c) {
        StringBuilder b = new StringBuilder();
        b.append("- Canlı Ada: ").append(Updater.currentVersion(c)).append(" (").append(Updater.currentCode(c)).append(")\n");
        b.append("- Model: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n");
        b.append("- Android: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        String ui = oneUi();
        if (ui != null) b.append("- One UI: ").append(ui).append("\n");
        b.append("- Language: ").append(L.lang()).append("\n");
        b.append("- Permissions: accessibility ").append(yn(accessibilityOn(c)))
                .append(", notifications access ").append(yn(listenerOn(c)))
                .append(", overlay ").append(yn(Settings.canDrawOverlays(c)))
                .append(", post notifications ").append(yn(Build.VERSION.SDK_INT < 33
                        || c.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == 0))
                .append(", install updates ").append(yn(Updater.canInstall(c))).append("\n");
        b.append("- Features on: ").append(features(c)).append("\n");
        return b.toString();
    }

    private static String yn(boolean b) {
        return b ? "yes" : "no";
    }

    /** One UI sürümü: Samsung'un sistem özelliğinden (okunamazsa yok) */
    static String oneUi() {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            String v = (String) sp.getMethod("get", String.class, String.class).invoke(null, "ro.build.version.oneui", "");
            if (v != null && !v.isEmpty()) {
                int n = Integer.parseInt(v.trim()); // ör. 50100 -> 5.1
                return (n / 10000) + "." + ((n / 100) % 100);
            }
        } catch (Throwable ignored) {
        }
        try {
            int sem = Build.VERSION.class.getField("SEM_PLATFORM_INT").getInt(null);
            if (sem > 90000) {
                int n = sem - 90000; // ör. 140100 - 90000 = 50100
                return (n / 10000) + "." + ((n / 100) % 100);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static boolean accessibilityOn(Context c) {
        String s = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return s != null && s.contains(new ComponentName(c, IslandService.class).flattenToString());
    }

    private static boolean listenerOn(Context c) {
        String s = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(c.getPackageName());
    }

    private static String features(Context c) {
        String[][] fs = {{Prefs.F_NOTIF, "notifications"}, {Prefs.F_MEDIA, "music"}, {Prefs.F_CHARGE, "charging"}, {Prefs.F_CALL, "calls"},
                {Prefs.F_TIMER, "timer"}, {Prefs.F_PROGRESS, "downloads"}, {Prefs.F_NAV, "navigation"}, {Prefs.F_GEMINI, "gemini"},
                {Prefs.F_SHARE, "screen sharing"}, {Prefs.F_MIC, "mic"}, {Prefs.F_CAM, "camera"}, {Prefs.F_RINGER, "ringer"},
                {Prefs.F_AUDIO, "headphones"}, {Prefs.F_UNLOCK, "unlock"}, {Prefs.F_MODE, "modes"}, {Prefs.F_LOWBAT, "low battery"},
                {Prefs.F_HIDE_FG, "hide foreground app"}};
        StringBuilder b = new StringBuilder();
        for (String[] f : fs) {
            try {
                if (Prefs.b(c, f[0])) b.append(b.length() > 0 ? ", " : "").append(f[1]);
            } catch (Throwable ignored) {
            }
        }
        return b.length() == 0 ? "-" : b.toString();
    }
}
