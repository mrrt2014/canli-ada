package com.mert.ada;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * GitHub'daki son sürümü denetler, varsa APK'yı indirip Android'in kurulum ekranını açar.
 * Kurulumu Android her seferinde kullanıcıya onaylatır.
 */
final class Updater {
    private Updater() {}

    static final String REPO = "mrrt2014/canli-ada";
    static final String PAGE = "https://github.com/" + REPO;
    /** Depodaki sürüm dosyası: {"versionCode":16,"versionName":"2.5","apk":"..."} */
    private static final String API = "https://raw.githubusercontent.com/" + REPO + "/main/update.json";
    /** GitHub'ın kendi adresi: önbellekte eski kopya beklemez (raw adresi 5 dakikaya kadar eski kopya verebiliyor) */
    private static final String API2 = "https://api.github.com/repos/" + REPO + "/contents/update.json?ref=main";
    /** Son denetimde depoda görülen sürüm adı (ekranda göstermek için) */
    static volatile String remoteName;

    /** Sürüm dosyasını okur: önce GitHub'ın kendi adresi, olmazsa önbelleği atlatan raw adresi */
    private static String fetch() throws Exception {
        String[] urls = {API2, API + "?t=" + System.currentTimeMillis()};
        Exception last = null;
        for (String u : urls) {
            HttpURLConnection con = null;
            try {
                con = (HttpURLConnection) new URL(u).openConnection();
                con.setUseCaches(false);
                con.setRequestProperty("User-Agent", "CanliAda-Updater");
                con.setRequestProperty("Cache-Control", "no-cache");
                if (u == API2) con.setRequestProperty("Accept", "application/vnd.github.raw");
                con.setConnectTimeout(10000);
                con.setReadTimeout(10000);
                int code = con.getResponseCode();
                if (code != 200) {
                    last = new Exception(code == 404 ? "404" : "HTTP " + code);
                    continue;
                }
                InputStream in = con.getInputStream();
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                in.close();
                return bo.toString("UTF-8");
            } catch (Exception e) {
                last = e;
            } finally {
                if (con != null) con.disconnect();
            }
        }
        throw last != null ? last : new Exception("?");
    }

    /** Son denetimde gelen yenilikler (seçilen dilde, yoksa Türkçe) */
    static volatile String remoteNotes;

    /** {"tr": "...", "en": "..."} ya da düz yazı: seçilen dildeki metin */
    static String pickLang(Object o) {
        if (o instanceof JSONObject) {
            JSONObject j = (JSONObject) o;
            String v = j.optString(L.lang(), "");
            if (v.isEmpty()) v = j.optString("tr", "");
            return v;
        }
        return o instanceof String ? (String) o : "";
    }

    /** APK'nın içindeki yenilikler listesinden bir sürümün notu */
    static String localNotes(Context c, String version) {
        try {
            InputStream in = c.getResources().openRawResource(R.raw.yenilikler);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            JSONObject all = new JSONObject(bo.toString("UTF-8"));
            return pickLang(all.opt(version));
        } catch (Throwable t) {
            return "";
        }
    }

    /** Yeni sürümün ilk açılışında bir kez yenilikleri gösterir (ilk kurulumda göstermez) */
    static void showWhatsNew(final Activity a) {
        int code = currentCode(a);
        android.content.SharedPreferences sp = Prefs.sp(a);
        int seen = sp.getInt("seenCode", 0);
        sp.edit().putInt("seenCode", code).apply();
        if (seen >= code) return; // ilk kurulumda dil ekranı seenCode yazar, gösterilmez
        String v = currentVersion(a), notes = localNotes(a, v);
        if (notes.isEmpty()) return;
        new AlertDialog.Builder(a)
                .setTitle(L.t("Canlı Ada ") + v + L.t(" sürümüne güncellendi"))
                .setMessage(notes)
                .setPositiveButton(L.t("Tamam"), null)
                .show();
    }

    interface Result {
        /** newer: yeni sürüm adı (yoksa null), apkUrl: indirme adresi, error: hata metni (yoksa null) */
        void done(String newer, String apkUrl, String error);
    }

    /** Güncelleme kurulduktan sonra indirilen APK'ları siler (sadece Canlı Ada'nın kendi indirme klasörü) */
    static void cleanup(Context c) {
        try {
            java.io.File dir = c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            java.io.File[] fs = dir != null ? dir.listFiles() : null;
            if (fs == null) return;
            String cur = currentVersion(c);
            for (java.io.File f : fs) {
                String n = f.getName();
                if (!n.startsWith("CanliAda-") || !n.endsWith(".apk")) continue;
                String v = n.substring(9, n.length() - 4);
                if (compare(v, cur) <= 0) f.delete(); // kurulu sürüm ya da eskisi
            }
        } catch (Throwable ignored) {
        }
    }

    static int currentCode(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
        } catch (Throwable t) {
            return 0;
        }
    }

    static String currentVersion(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "0";
        }
    }

    /** a > b ise pozitif (1.10 > 1.9) */
    static int compare(String a, String b) {
        String[] x = a.replaceAll("[^0-9.]", "").split("\\.");
        String[] y = b.replaceAll("[^0-9.]", "").split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length && !x[i].isEmpty() ? Integer.parseInt(x[i]) : 0;
            int q = i < y.length && !y[i].isEmpty() ? Integer.parseInt(y[i]) : 0;
            if (p != q) return p - q;
        }
        return 0;
    }

    static void check(final Context ctx, final Result cb) {
        final Context app = ctx.getApplicationContext();
        final Handler h = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                String newer = null, url = null, err = null;
                try {
                    JSONObject o = new JSONObject(fetch());
                    int vc = o.optInt("versionCode", 0);
                    String vn = o.optString("versionName", "");
                    remoteName = vn;
                    url = o.optString("apk", null);
                    remoteNotes = pickLang(o.opt("changes"));
                    if (remoteNotes.isEmpty()) remoteNotes = o.optString("notes", "");
                    // sadece kendi deposundan (dosya ya da sürüm sayfası) gelen APK'yı kabul et
                    if (url != null && !url.startsWith("https://raw.githubusercontent.com/" + REPO + "/")
                            && !url.startsWith("https://github.com/" + REPO + "/releases/download/")) url = null;
                    if (url != null && vc > currentCode(app)) newer = vn;
                } catch (Throwable t) {
                    String m = t.getMessage();
                    err = "404".equals(m) ? L.t("Güncelleme dosyasına ulaşılamadı (GitHub deposu herkese açık olmalı).")
                            : m != null && m.startsWith("HTTP") ? L.t("GitHub yanıt vermedi (") + m + ")." : L.t("İnternete bağlanılamadı.");
                }
                final String fn = newer, fu = url, fe = err;
                h.post(new Runnable() {
                    @Override
                    public void run() {
                        Prefs.sp(app).edit().putLong("updLast", System.currentTimeMillis()).apply();
                        cb.done(fn, fu, fe);
                    }
                });
            }
        }).start();
    }

    /** Ayarlar ekranından: sor, indir, kur */
    static void offer(final Activity a, final String version, final String url) {
        new AlertDialog.Builder(a)
                .setTitle(L.t("Yeni sürüm var: ") + version)
                .setMessage((remoteNotes != null && !remoteNotes.isEmpty() ? L.t("Yenilikler:") + "\n" + remoteNotes + "\n\n" : "")
                        + L.t("Canlı Ada ") + version + L.t(" indirilip kurulsun mu? Şu anki sürüm: ") + currentVersion(a)
                        + L.t(". Android kurulumu bir kez daha onaylamanı isteyecek."))
                .setPositiveButton(L.t("Güncelle"), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        download(a, version, url);
                    }
                })
                .setNegativeButton(L.t("Sonra"), null)
                .show();
    }

    static boolean canInstall(Context c) {
        try {
            Object r = c.getPackageManager().getClass().getMethod("canRequestPackageInstalls").invoke(c.getPackageManager());
            return !(r instanceof Boolean) || (Boolean) r;
        } catch (Throwable t) {
            return true;
        }
    }

    static void openInstallPermission(Activity a) {
        try {
            a.startActivity(new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES", Uri.parse("package:" + a.getPackageName())));
        } catch (Throwable t) {
            a.startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
        }
    }

    /**
     * Android'in kurulum oturumuyla kurar. Böyle kurulan güncellemeler "kısıtlı ayar" sayılmaz: erişilebilirlik
     * izni güncellemeden sonra da açık kalabilir. Olmazsa false döner, eski yolla kurulur.
     */
    static boolean sessionInstall(Context c, Uri apk) {
        android.content.pm.PackageInstaller.Session s = null;
        try {
            android.content.pm.PackageInstaller pi = c.getPackageManager().getPackageInstaller();
            android.content.pm.PackageInstaller.SessionParams p =
                    new android.content.pm.PackageInstaller.SessionParams(android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            p.setAppPackageName(c.getPackageName());
            try { // Android 12+: Canlı Ada kendini daha önce kurduysa onay penceresi hiç çıkmaz
                p.getClass().getMethod("setRequireUserAction", int.class).invoke(p, 2 /* USER_ACTION_NOT_REQUIRED */);
            } catch (Throwable ignored) {
            }
            int sid = pi.createSession(p);
            s = pi.openSession(sid);
            InputStream in = c.getContentResolver().openInputStream(apk);
            java.io.OutputStream out = s.openWrite("CanliAda.apk", 0, -1);
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            s.fsync(out);
            out.close();
            in.close();
            Intent cb = new Intent(c, InstallReceiver.class);
            cb.putExtra("apk", apk.toString());
            android.app.PendingIntent pend = android.app.PendingIntent.getBroadcast(c, sid, cb,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT | 0x02000000 /* FLAG_MUTABLE */);
            s.commit(pend.getIntentSender());
            s.close();
            return true;
        } catch (Throwable t) {
            if (s != null) {
                try {
                    s.abandon();
                } catch (Throwable ignored) {
                }
            }
            return false;
        }
    }

    /** Android'in kurulum ekranıyla kurar (eski yol) */
    static void viewInstall(Context c, Uri u) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(u, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (Throwable t) {
            try {
                Toast.makeText(c, L.t("Kurulum ekranı açılamadı. İndirilenler'den dosyayı aç."), Toast.LENGTH_LONG).show();
            } catch (Throwable ignored) {
            }
        }
    }

    static void download(final Activity a, String version, String url) {
        if (!canInstall(a)) {
            Toast.makeText(a, L.t("Önce Canlı Ada'ya \"bilinmeyen uygulamaları yükleme\" izni ver, sonra tekrar Güncelle'ye bas."), Toast.LENGTH_LONG).show();
            openInstallPermission(a);
            return;
        }
        final DownloadManager dm = (DownloadManager) a.getSystemService(Context.DOWNLOAD_SERVICE);
        DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
        r.setTitle(L.t("Canlı Ada ") + version);
        r.setMimeType("application/vnd.android.package-archive");
        r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE);
        r.setDestinationInExternalFilesDir(a, Environment.DIRECTORY_DOWNLOADS, "CanliAda-" + version + ".apk");
        final long id = dm.enqueue(r);
        Prefs.sp(a).edit().putLong("selfUpdateAt", System.currentTimeMillis()).apply();
        try { // "güncellendi" bildirimi için izin (Android 13+)
            if (android.os.Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != 0)
                a.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 11);
        } catch (Throwable ignored) {
        }
        // ilerleme penceresi: indirme yüzdesi, sonra kurulum; uygulama kapanırken ne olduğu görünsün
        final AlertDialog dlg = new AlertDialog.Builder(a)
                .setTitle(L.t("Canlı Ada ") + version)
                .setMessage(L.t("İndiriliyor…"))
                .setCancelable(false)
                .setNegativeButton(L.t("Arka planda devam et"), null)
                .create();
        try {
            dlg.show();
        } catch (Throwable ignored) {
        }
        final Handler h = new Handler(Looper.getMainLooper());
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                Cursor cur = dm.query(new DownloadManager.Query().setFilterById(id));
                int st = -1;
                long done = 0, total = 0;
                if (cur != null) {
                    if (cur.moveToFirst()) {
                        st = cur.getInt(cur.getColumnIndex(DownloadManager.COLUMN_STATUS));
                        done = cur.getLong(cur.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                        total = cur.getLong(cur.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                    }
                    cur.close();
                }
                if (st != DownloadManager.STATUS_SUCCESSFUL && st != DownloadManager.STATUS_FAILED && total > 0 && dlg.isShowing())
                    dlg.setMessage(L.t("İndiriliyor…") + " %" + Math.min(100, done * 100 / total));
                if (st == DownloadManager.STATUS_SUCCESSFUL) {
                    if (dlg.isShowing())
                        dlg.setMessage(L.t("Kuruluyor… Android onay isterse Güncelle'ye bas. Android uygulamayı tararken bu birkaç dakika sürebilir. Sonunda Canlı Ada kısa bir süre kapanır, bitince kendiliğinden açılır ve güncellendiğini söyler."));
                    final Uri u = dm.getUriForDownloadedFile(id);
                    // kurulum oturumu arka planda hazırlanır; olmazsa Android'in kurulum ekranı açılır
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            final boolean ok = sessionInstall(a, u);
                            h.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (!ok) {
                                        if (dlg.isShowing()) dlg.dismiss();
                                        viewInstall(a, u);
                                    }
                                }
                            });
                        }
                    }).start();
                    return;
                }
                if (st == DownloadManager.STATUS_FAILED) {
                    if (dlg.isShowing()) dlg.dismiss();
                    Toast.makeText(a, L.t("İndirme başarısız oldu."), Toast.LENGTH_LONG).show();
                } else {
                    h.postDelayed(this, 1000);
                }
            }
        }, 1000);
    }
}
