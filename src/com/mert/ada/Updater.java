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

import org.json.JSONArray;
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
    static final String PAGE = "https://github.com/" + REPO + "/releases";
    private static final String API = "https://api.github.com/repos/" + REPO + "/releases/latest";

    interface Result {
        /** newer: yeni sürüm adı (yoksa null), apkUrl: indirme adresi, error: hata metni (yoksa null) */
        void done(String newer, String apkUrl, String error);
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
                    HttpURLConnection con = (HttpURLConnection) new URL(API).openConnection();
                    con.setRequestProperty("Accept", "application/vnd.github+json");
                    con.setRequestProperty("User-Agent", "CanliAda-Updater");
                    con.setConnectTimeout(10000);
                    con.setReadTimeout(10000);
                    int code = con.getResponseCode();
                    if (code == 404) {
                        err = "Güncelleme sayfası bulunamadı (depo herkese açık değil ya da henüz sürüm yok).";
                    } else if (code != 200) {
                        err = "GitHub yanıt vermedi (" + code + ").";
                    } else {
                        InputStream in = con.getInputStream();
                        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                        in.close();
                        JSONObject o = new JSONObject(bo.toString("UTF-8"));
                        String tag = o.optString("tag_name", "");
                        JSONArray assets = o.optJSONArray("assets");
                        if (assets != null) {
                            for (int i = 0; i < assets.length(); i++) {
                                JSONObject a = assets.getJSONObject(i);
                                if (a.optString("name").endsWith(".apk")) {
                                    url = a.optString("browser_download_url");
                                    break;
                                }
                            }
                        }
                        if (url != null && compare(tag, currentVersion(app)) > 0) newer = tag.replaceFirst("^v", "");
                    }
                    con.disconnect();
                } catch (Throwable t) {
                    err = "İnternete bağlanılamadı.";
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
                .setTitle("Yeni sürüm var: " + version)
                .setMessage("Canlı Ada " + version + " indirilip kurulsun mu? Şu anki sürüm: " + currentVersion(a)
                        + ". Android kurulumu bir kez daha onaylamanı isteyecek.")
                .setPositiveButton("Güncelle", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        download(a, version, url);
                    }
                })
                .setNegativeButton("Sonra", null)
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

    static void download(final Activity a, String version, String url) {
        if (!canInstall(a)) {
            Toast.makeText(a, "Önce Canlı Ada'ya \"bilinmeyen uygulamaları yükleme\" izni ver, sonra tekrar Güncelle'ye bas.", Toast.LENGTH_LONG).show();
            openInstallPermission(a);
            return;
        }
        final DownloadManager dm = (DownloadManager) a.getSystemService(Context.DOWNLOAD_SERVICE);
        DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
        r.setTitle("Canlı Ada " + version);
        r.setMimeType("application/vnd.android.package-archive");
        r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE);
        r.setDestinationInExternalFilesDir(a, Environment.DIRECTORY_DOWNLOADS, "CanliAda-" + version + ".apk");
        final long id = dm.enqueue(r);
        Toast.makeText(a, "İndiriliyor…", Toast.LENGTH_SHORT).show();
        final Handler h = new Handler(Looper.getMainLooper());
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                Cursor cur = dm.query(new DownloadManager.Query().setFilterById(id));
                int st = -1;
                if (cur != null) {
                    if (cur.moveToFirst()) st = cur.getInt(cur.getColumnIndex(DownloadManager.COLUMN_STATUS));
                    cur.close();
                }
                if (st == DownloadManager.STATUS_SUCCESSFUL) {
                    Uri u = dm.getUriForDownloadedFile(id);
                    Intent i = new Intent(Intent.ACTION_VIEW);
                    i.setDataAndType(u, "application/vnd.android.package-archive");
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        a.startActivity(i);
                    } catch (Throwable t) {
                        Toast.makeText(a, "Kurulum ekranı açılamadı. İndirilenler'den dosyayı aç.", Toast.LENGTH_LONG).show();
                    }
                } else if (st == DownloadManager.STATUS_FAILED) {
                    Toast.makeText(a, "İndirme başarısız oldu.", Toast.LENGTH_LONG).show();
                } else {
                    h.postDelayed(this, 1000);
                }
            }
        }, 1000);
    }
}
