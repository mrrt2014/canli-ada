package com.mert.ada;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.app.NotificationManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Adanın beyni: olayları toplar, neyin gösterileceğine karar verir. */
final class Hub {
    private static Hub inst;
    static boolean calibrating;

    static Hub get(Context c) {
        L.init(c);
        if (inst == null) inst = new Hub(c.getApplicationContext());
        return inst;
    }

    static Hub peek() {
        return inst;
    }

    final Context app;
    final Handler h = new Handler(Looper.getMainLooper());
    private final List<IslandView> views = new ArrayList<>();
    private IslandWindow window;
    private Object windowOwner;

    // Canlı etkinlikler (bildirim anahtarına göre)
    private final Map<String, Act> live = new HashMap<>();
    private final Map<String, String> sigs = new HashMap<>();
    private Act temp;
    private String expandedKey;
    private String swapKey;           // baloncuğa dokunulunca öne alınan
    private boolean screenOn = true;
    private boolean shadeOpen;
    private final java.util.Set<String> selfCancelled = new java.util.HashSet<>();
    private final Map<String, Integer> copies = new HashMap<>();
    private static final String COPY_CHANNEL = "kopya";

    // Pil
    private int level = -1, plugged = -1, temperature;
    private boolean full;
    private Act charge;

    // Medya
    private MediaSessionManager msm;
    private ComponentName listener;
    private MediaController media;
    private Act mediaAct;
    private long mediaPausedAt;
    private boolean demoMedia;
    private final Map<String, android.media.session.MediaSession.Token> mediaNotifs = new HashMap<>();

    private NotificationListenerService notifService;
    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener;

    private Hub(Context c) {
        app = c;
        registerSystem();
        prefListener = new SharedPreferences.OnSharedPreferenceChangeListener() {
            @Override
            public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
                for (IslandView v : views) v.loadPrefs();
                if (window != null) window.applyVisibility();
                if (key != null && (key.startsWith("charge") || Prefs.F_CHARGE_STAY.equals(key) || Prefs.F_CHARGE.equals(key))) updateCharge();
                refresh();
            }
        };
        Prefs.sp(c).registerOnSharedPreferenceChangeListener(prefListener);
        startMicPoll();
        Updater.cleanup(app);
    }

    // ---------------------------------------------------------------- görünümler / pencere

    void addView(IslandView v) {
        if (!views.contains(v)) views.add(v);
        v.setScene(scene(), true);
    }

    void removeView(IslandView v) {
        views.remove(v);
    }

    /** Erişilebilirlik hizmeti varsa o, yoksa bildirim hizmeti adayı taşır. */
    void attachHost(android.app.Service s, int type, boolean preferred) {
        if (window != null) {
            if (windowOwner == s) return;
            if (!preferred) return;
            window.remove();
            window = null;
        }
        try {
            window = new IslandWindow(s, type, this);
            windowOwner = s;
            window.applyVisibility();
            announceUpdate(); // sürüm değiştiyse adada "güncellendi"
        } catch (Throwable t) {
            window = null;
            windowOwner = null;
        }
    }

    void detachHost(android.app.Service s) {
        if (window != null && windowOwner == s) {
            window.remove();
            window = null;
            windowOwner = null;
            // Yedek: bildirim hizmeti hâlâ çalışıyorsa ve üstte gösterme izni varsa ona geç
            if (notifService != null && s != notifService && canOverlay()) {
                attachHost(notifService, IslandWindow.TYPE_APP_OVERLAY, false);
            }
        }
    }

    void setCalibrating(boolean on) {
        calibrating = on;
        for (IslandView v : views) v.loadPrefs();
        if (window != null) window.applyVisibility();
        refresh();
    }

    boolean hasWindow() {
        return window != null;
    }

    boolean hostIsAccessibility() {
        return window != null && windowOwner instanceof IslandService;
    }

    boolean canOverlay() {
        return android.provider.Settings.canDrawOverlays(app);
    }

    void onConfigChanged(Configuration cfg) {
        if (window != null) {
            window.relayout();
            window.applyVisibility();
        }
    }

    boolean landscape() {
        return app.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    boolean locked() {
        KeyguardManager km = (KeyguardManager) app.getSystemService(Context.KEYGUARD_SERVICE);
        return km != null && km.isKeyguardLocked();
    }

    boolean screenOn() {
        return screenOn;
    }

    boolean shadeOpen() {
        return shadeOpen;
    }

    void setShadeOpen(boolean open) {
        if (open == shadeOpen) return;
        shadeOpen = open;
        if (window != null) window.applyVisibility();
    }

    // ---------------------------------------------------------------- sahne

    static final class Scene {
        int mode;      // IslandView.M_*
        Act main, second;
        int look = -1; // IslandView: 0 normal, 1 kamera halkası, 2 sadece indirme halkası (geçişte sabitlenir)
        Act below;     // navigasyon açıkken gelen bildirim: adanın altında küçük şerit
        int queued;    // navigasyon açıkken biriken bildirim sayısı (sağdaki sayaç)
        Act ring;      // Gemini halkası: diğer etkinliğin üstünde, kameranın etrafında
    }

    // ---- navigasyon hep önde: bildirimler önüne geçmez
    private Act belowAct;
    private final List<Act> navQueue = new ArrayList<>();

    /** Navigasyon adada görünüyor mu (özellik açık, uygulama önde değil) */
    boolean navVisible() {
        if (!Prefs.b(app, Prefs.F_NAV)) return false;
        for (Act a : live.values()) if (a.type == Act.NAV && !hiddenByForeground(a)) return true;
        return false;
    }

    /** true: bildirim navigasyonun önüne geçmedi (altta ya da sayaçta gösterildi) */
    private boolean routeAroundNav(Act a, long ms) {
        if (a.type != Act.NOTIF || calibrating || !navVisible()) return false;
        int mode = Prefs.i(app, Prefs.NAV_NOTIF);
        if (mode == 2) return false;
        if (mode == 1) {
            for (int i = navQueue.size() - 1; i >= 0; i--) if (navQueue.get(i).key != null && navQueue.get(i).key.equals(a.key)) navQueue.remove(i);
            navQueue.add(a);
            while (navQueue.size() > 30) navQueue.remove(0);
            refresh();
            return true;
        }
        showBelow(a, ms);
        return true;
    }

    private final Runnable belowEnd = new Runnable() {
        @Override
        public void run() {
            refresh();
        }
    };

    private void showBelow(Act a, long ms) {
        a.until = SystemClock.uptimeMillis() + ms;
        a.tempTotal = ms;
        belowAct = a;
        h.removeCallbacks(belowEnd);
        h.postDelayed(belowEnd, ms + 50);
        refresh();
    }

    /** Sağdaki sayaca dokunuldu: en son biriken bildirim adanın altında gösterilir */
    void popQueue() {
        if (navQueue.isEmpty()) return;
        Act a = navQueue.remove(navQueue.size() - 1);
        showBelow(a, Math.max(4000, Prefs.i(app, Prefs.NOTIF_SEC) * 1000L));
    }

    void clearQueue() {
        navQueue.clear();
        refresh();
    }

    /** Alttaki şeride dokunuldu: bildirimi aç */
    void tapBelow() {
        Act a = belowAct;
        belowAct = null;
        if (a != null) open(a);
        refresh();
    }

    void dismissBelow() {
        belowAct = null;
        refresh();
    }

    private void fillNavExtras(Scene s) {
        boolean nav = navVisible();
        if (!nav) {
            if (!navQueue.isEmpty()) navQueue.clear(); // navigasyon bitti: bildirimler panelde duruyor
            belowAct = null;
            return;
        }
        if (belowAct != null && belowAct.until > SystemClock.uptimeMillis()) s.below = belowAct;
        else belowAct = null;
        s.queued = navQueue.size();
    }

    Scene scene() {
        Scene s = sceneCore();
        if (s.mode != IslandView.M_IDLE || navVisible()) fillNavExtras(s);
        return s;
    }

    private Scene sceneCore() {
        Scene s = new Scene();
        if (calibrating) {
            s.mode = IslandView.M_IDLE;
            return s;
        }
        long now = SystemClock.uptimeMillis();
        if (temp != null && temp.until > 0 && temp.until <= now) temp = null;
        List<Act> lv = liveSorted();
        // Gemini halkası diğer etkinlikleri kapatmaz: başka bir şey varsa onun üstünde halka olarak durur
        if (Prefs.b(app, Prefs.GEM_OVER) && (temp != null || lv.size() > 1)) {
            for (int i = 0; i < lv.size(); i++) {
                Act g = lv.get(i);
                if (g.type == Act.GEMINI && (expandedKey == null || !expandedKey.equals(g.key))) {
                    s.ring = g;
                    lv.remove(i);
                    break;
                }
            }
        }
        if (temp != null) {
            s.main = temp;
            if (expandedKey != null && expandedKey.equals(temp.key)) s.mode = IslandView.M_EXPANDED;
            else s.mode = temp.type == Act.NOTIF || (temp.type == Act.CHARGE) ? IslandView.M_BANNER : IslandView.M_COMPACT;
            if (s.mode == IslandView.M_COMPACT && !lv.isEmpty()) s.second = lv.get(0);
            return s;
        }
        if (lv.isEmpty()) {
            expandedKey = null;
            s.mode = IslandView.M_IDLE;
            return s;
        }
        s.main = lv.get(0);
        if (lv.size() > 1) s.second = lv.get(1);
        if (expandedKey != null && expandedKey.equals(s.main.key)) {
            s.mode = IslandView.M_EXPANDED;
            s.second = null;
        } else {
            s.mode = IslandView.M_COMPACT;
        }
        return s;
    }

    /** Önde açık uygulama: o uygulamanın etkinliği adada gösterilmez (iOS gibi) */
    private volatile String fgPkg;

    static boolean isGeminiPkg(String p) {
        return "com.google.android.apps.bard".equals(p) || "com.google.android.googlequicksearchbox".equals(p);
    }

    /** Hey Google / Gemini paneli açıkken adada Gemini halkası */
    /** 0 Gemini penceresi yok, 1 tam ekran Gemini/Google uygulaması, 2 Hey Google paneli (ekranın bir kısmı) */
    private int geminiWin;

    private long geminiEventAt;

    /** Gemini / Google uygulamasından pencere olayı: Hey Google paneli açılmış olabilir */
    void geminiEvent(String pkg) {
        geminiEventAt = SystemClock.uptimeMillis();
        if (live.get("geminiOverlay") == null) updateGeminiOverlay(pkg);
        h.removeCallbacks(geminiSweep);
        h.postDelayed(geminiSweep, 4000);
    }

    /** Olaydan sonra pencere görünmüyor ve mikrofon da kapandıysa halkayı kaldır */
    private final Runnable geminiSweep = new Runnable() {
        @Override
        public void run() {
            if (geminiWin == 0 && !micActive && SystemClock.uptimeMillis() - geminiEventAt > 3500) {
                if (live.remove("geminiOverlay") != null) refresh();
            } else if (live.get("geminiOverlay") != null) h.postDelayed(this, 1500);
        }
    };

    /** Panel halkası görünsün mü: panel penceresi, ya da Gemini olayından sonra mikrofon açık */
    private boolean geminiPanelOn() {
        if (geminiWin == 2) return true;
        if (micActive && (geminiWin == 1 || SystemClock.uptimeMillis() - geminiEventAt < 15000)) return true;
        return micActive && geminiHold;
    }

    private boolean geminiHold;

    void setGeminiWindow(int state, String pkg) {
        if (state == geminiWin && (state == 0) == (live.get("geminiOverlay") == null)) return;
        geminiWin = state;
        if (state > 0) updateGeminiOverlay(pkg);
        else if (SystemClock.uptimeMillis() - geminiEventAt > 3500 && !micActive) updateGeminiOverlay(null);
    }

    private void updateGeminiOverlay(String pkg) {
        boolean on = pkg != null && isGeminiPkg(pkg) && Prefs.b(app, Prefs.F_GEMINI) && Prefs.b(app, Prefs.GEM_OVERLAY);
        if (on) {
            for (Act a : live.values()) if (a.type == Act.GEMINI && a.geminiLive) return; // Live zaten gösteriliyor
            if (live.get("geminiOverlay") != null) return;
            Act a = new Act(Act.GEMINI);
            a.key = "geminiOverlay";
            a.pkg = pkg;
            a.appIcon = appIcon(pkg);
            a.title = "Gemini";
            a.icon = Icons.MIC;
            a.color = 0xFF4285F4;
            a.priority = 39;
            a.since = SystemClock.uptimeMillis();
            live.put(a.key, a);
            refresh();
        } else if (live.remove("geminiOverlay") != null) {
            refresh();
        }
    }

    void setForeground(String pkg) {
        if (pkg == null || pkg.equals("com.android.systemui")) return; // panel ya da bilinmeyen: önceki geçerli
        if (pkg.equals(fgPkg)) return;
        fgPkg = pkg;
        if (Prefs.b(app, Prefs.F_HIDE_FG)) refresh();
    }

    private boolean hiddenByForeground(Act a) {
        if (a == null || a.pkg == null || fgPkg == null || !Prefs.b(app, Prefs.F_HIDE_FG)) return false;
        if (a.pkg.equals(app.getPackageName())) return false; // denemeler ve kendi kartlarımız
        if (a.type == Act.CALL && a.base == 0) return false; // gelen arama her zaman görünür
        if (a.type == Act.GEMINI) return false; // Gemini açıkken de halka görünür
        return a.pkg.equals(fgPkg);
    }

    private List<Act> liveSorted() {
        List<Act> l = new ArrayList<>();
        boolean gemOn = false; // Gemini / Live açıkken ayrı mikrofon ve kamera halkası çıkmaz
        for (Act g : live.values())
            if (g.type == Act.GEMINI && (!"geminiOverlay".equals(g.key) || geminiPanelOn())) gemOn = true;
        for (Act a : live.values()) {
            if (gemOn && a.type == Act.MIC) continue;
            if (hiddenByForeground(a)) continue;
            if (a.type == Act.GEMINI && "geminiOverlay".equals(a.key)) {
                boolean on = geminiPanelOn();
                geminiHold = on; // dinleme sürdükçe halka kalır
                if (!on) continue;
            }
            if (a.type == Act.CALL && !Prefs.b(app, Prefs.F_CALL)) continue;
            if (a.type == Act.CALL && a.voip && !micActive) continue; // sesli görüşme: mikrofon açıkken
            if (a.type == Act.MIC && a.cam && (!Prefs.b(app, Prefs.F_CAM) || hasVisibleCall())) continue;
            if (a.type == Act.MIC && !a.cam && (!Prefs.b(app, Prefs.F_MIC) || hasVisibleCall() || camShown())) continue;
            if (a.type == Act.TIMER && !Prefs.b(app, Prefs.F_TIMER)) continue;
            if (a.type == Act.NAV && !Prefs.b(app, Prefs.F_NAV)) continue;
            if (a.type == Act.SHARE && !Prefs.b(app, Prefs.F_SHARE)) continue;
            if (a.type == Act.PROGRESS && !Prefs.b(app, Prefs.F_PROGRESS)) continue;
            l.add(a);
        }
        // görüşme uygulamasının kendi medya oturumu ayrı bir baloncuk olarak çıkmasın
        boolean callFromMediaApp = false;
        if (mediaAct != null) {
            for (Act c : l) if (c.type == Act.CALL && c.pkg != null && c.pkg.equals(mediaAct.pkg)) callFromMediaApp = true;
        }
        if (mediaAct != null && Prefs.b(app, Prefs.F_MEDIA) && !callFromMediaApp && !hiddenByForeground(mediaAct)) l.add(mediaAct);
        if (charge != null) l.add(charge);
        java.util.Collections.sort(l, new java.util.Comparator<Act>() {
            @Override
            public int compare(Act a, Act b) {
                int pa = a.priority + (a.key != null && a.key.equals(swapKey) ? 100 : 0);
                int pb = b.priority + (b.key != null && b.key.equals(swapKey) ? 100 : 0);
                return pb - pa;
            }
        });
        return l;
    }

    private final Runnable refreshR = new Runnable() {
        @Override
        public void run() {
            refresh();
        }
    };

    void refresh() {
        Scene s = scene();
        for (IslandView v : views) v.setScene(s, false);
        h.removeCallbacks(refreshR);
        if (temp != null && temp.until > 0) {
            h.postAtTime(refreshR, temp.until + 5);
        }
    }

    void showTemp(Act a, long ms) {
        if (routeAroundNav(a, ms)) return;
        // özelliğin kendi görünme süresi ayarlandıysa onu kullan (bildirim ve şarjın kendi süre ayarları var)
        if (a.type != Act.NOTIF && a.type != Act.CHARGE && a.type > 0 && a.type < 19 && Prefs.sp(app).contains("dt" + a.type)) {
            ms = Prefs.i(app, "dt" + a.type) * 100L;
        }
        a.until = SystemClock.uptimeMillis() + ms;
        a.tempTotal = ms;
        if (a.key == null) a.key = "temp" + a.type;
        temp = a;
        if (expandedKey != null && !expandedKey.equals(a.key)) expandedKey = null;
        refresh();
    }

    // ---------------------------------------------------------------- dokunma eylemleri

    // ---------------------------------------------------------------- güncelleme

    private void dailyUpdateCheck() {
        if (!Prefs.b(app, Prefs.UPD_AUTO)) return;
        long last = Prefs.sp(app).getLong("updLast", 0);
        if (System.currentTimeMillis() - last < 24L * 3600 * 1000) return;
        Updater.check(app, new Updater.Result() {
            @Override
            public void done(String newer, String apkUrl, String error) {
                if (newer == null) return;
                Act a = new Act(Act.NOTIF);
                a.key = "update";
                a.pkg = app.getPackageName();
                a.appIcon = appIcon(a.pkg);
                a.title = L.t("Canlı Ada ") + newer + L.t(" hazır");
                a.text = L.t("Güncellemek için dokun");
                a.side = "Canlı Ada";
                a.color = Prefs.i(app, Prefs.ACCENT);
                Intent i = new Intent(app, MainActivity.class);
                i.putExtra("update", true);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                a.intent = PendingIntent.getActivity(app, 7, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                showTemp(a, 8000);
            }
        });
    }

    // ---------------------------------------------------------------- mikrofon ve arama

    boolean micActive;
    private float otherLevel = -1f;     // karşı tarafın ses seviyesi 0..1, ölçülemezse -1
    private android.media.audiofx.Visualizer vis;
    private boolean visFailed;

    // mikrofon yoklaması: Android'e sorma işi arka planda (ana iş parçacığı takılmasın), sonuç adada uygulanır
    private android.os.Handler bgH;

    android.os.Handler bg() {
        if (bgH == null) {
            android.os.HandlerThread t = new android.os.HandlerThread("AdaArka");
            t.start();
            bgH = new android.os.Handler(t.getLooper());
        }
        return bgH;
    }

    private final Runnable micPoll = new Runnable() {
        @Override
        public void run() {
            h.removeCallbacks(this);
            bg().post(micProbe);
        }
    };

    private final Runnable micProbe = new Runnable() {
        @Override
        public void run() {
            boolean on = false;
            try {
                AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
                Object l = am.getClass().getMethod("getActiveRecordingConfigurations").invoke(am);
                if (l instanceof List) {
                    // kendi ses ölçümümüzü oturum numarasıyla ayıkla (sayıdan düşmek titremeye yol açıyordu)
                    int others = 0;
                    for (Object cfg : (List<?>) l) {
                        int sid = -1;
                        try {
                            sid = (Integer) cfg.getClass().getMethod("getClientAudioSessionId").invoke(cfg);
                        } catch (Throwable ignored) {
                        }
                        if (recording && mySession > 0 && sid == mySession) continue;
                        if (rawRun && rawSession > 0 && sid == rawSession) continue;
                        others++;
                    }
                    if (recording && mySession <= 0) others = Math.max(0, others - 1);
                    if (rawRun && rawSession <= 0) others = Math.max(0, others - 1);
                    on = others > 0;
                }
            } catch (Throwable ignored) {
            }
            // telefon görüşme modundaysa (internet aramaları dahil) mikrofon listede görünmese de arama sürüyor say
            try {
                AudioManager am2 = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
                int mode = am2.getMode();
                if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION) on = true;
            } catch (Throwable ignored) {
            }
            final boolean raw = on;
            h.post(new Runnable() {
                @Override
                public void run() {
                    applyMic(raw);
                }
            });
        }
    };

    private void applyMic(boolean on) {
            // kapanış gecikmesi: mikrofon bir anlığına kaybolunca ada yanıp sönmesin (4 sn üst üste kapalıysa kapat)
            if (micNoteActive()) on = true; // uygulama "mikrofon açık" diyorsa (liste boş görünse de)
            if (on) micOffPolls = 0;
            else if (micActive && ++micOffPolls < 4) on = true;
            if (on != micActive) {
                micActive = on;
                if (on && Prefs.b(app, Prefs.F_MIC)) {
                    Act a = new Act(Act.MIC);
                    a.key = "mic";
                    a.icon = Icons.MIC;
                    a.color = 0xFFFF453A;
                    a.title = L.t("Mikrofon kullanımda");
                    a.text = L.t("Bir uygulama mikrofonu kullanıyor");
                    a.since = SystemClock.uptimeMillis();
                    a.priority = 38;
                    live.put(a.key, a);
                    scheduleIntro();
                } else {
                    live.remove("mic");
                }
                if (on) {
                    for (Act c : live.values()) if (c.type == Act.CALL && c.voip) c.since = SystemClock.uptimeMillis();
                    scheduleIntro(); // giriş bitince kamera halkasına geçsin
                }
                refresh();
            }
            updateVisualizer();
            h.removeCallbacks(micPoll);
            if (screenOn) h.postDelayed(micPoll, 1000);
    }

    /** Mikrofon sayfası için: Android'in bildirdiği kayıtlar ve adanın kararı */
    String micDiag() {
        int n = -1;
        int mode = -1;
        try {
            AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
            Object l = am.getClass().getMethod("getActiveRecordingConfigurations").invoke(am);
            if (l instanceof List) n = ((List<?>) l).size();
            mode = am.getMode();
        } catch (Throwable ignored) {
        }
        return L.t("Ölçüm\nKayıt yapan: ") + (n < 0 ? L.t("okunamadı") : String.valueOf(n))
                + (recording ? L.t(" (biri Canlı Ada'nın ses ölçümü)") : "")
                + L.t("\nGörüşme modu: ") + (mode == AudioManager.MODE_IN_CALL ? L.t("telefon araması") : mode == AudioManager.MODE_IN_COMMUNICATION ? L.t("internet araması") : "yok")
                + L.t("\nAdada mikrofon: ") + (micActive ? L.t("açık") : L.t("kapalı"))
                + (micActive && hasVisibleCall() ? L.t(" (arama halkası gösteriliyor)") : "")
                + "\n" + camDiag()
;
    }

    void startMicPoll() {
        h.post(micPoll);
        startCamWatch();
    }

    // ---------------------------------------------------------------- kamera kullanımda

    private final java.util.Set<String> camsBusy = new java.util.HashSet<>();
    private boolean camWatching;

    /** Kamera açıkken mikrofon halkası yerine kamera halkası gösterilir (video çekimi ikisini birden açar) */
    /** Herhangi bir kamera şu an kullanımda mı */
    boolean cameraBusy() {
        startCamWatch();
        return !camsBusy.isEmpty();
    }

    private boolean camShown() {
        if (!Prefs.b(app, Prefs.F_CAM)) return false;
        for (Act a : live.values()) if (a.type == Act.MIC && a.cam) return true;
        return false;
    }

    private void startCamWatch() {
        if (camWatching) return;
        try {
            android.hardware.camera2.CameraManager cm =
                    (android.hardware.camera2.CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
            if (cm == null) return;
            cm.registerAvailabilityCallback(new android.hardware.camera2.CameraManager.AvailabilityCallback() {
                @Override
                public void onCameraUnavailable(String id) {
                    camsBusy.add(id);
                    camChanged();
                }

                @Override
                public void onCameraAvailable(String id) {
                    camsBusy.remove(id);
                    camChanged();
                }
            }, h);
            camWatching = true;
        } catch (Throwable ignored) {
        }
    }

    private final Runnable camOff = new Runnable() {
        @Override
        public void run() {
            if (camsBusy.isEmpty() && live.remove("cam") != null) refresh();
        }
    };

    private void camChanged() {
        boolean on = !camsBusy.isEmpty();
        h.removeCallbacks(camOff);
        if (on) {
            if (live.containsKey("cam")) return;
            live.put("cam", camAct("cam", L.t("Bir uygulama kamerayı kullanıyor")));
            scheduleIntro();
            refresh();
        } else if (live.containsKey("cam")) {
            h.postDelayed(camOff, 1500); // kamera değiştirirken (ön/arka) yanıp sönmesin
        }
    }

    private Act camAct(String key, String text) {
        Act a = new Act(Act.MIC);
        a.cam = true;
        a.key = key;
        a.icon = Icons.CAMERA;
        a.color = Prefs.i(app, Prefs.CAM_COLOR);
        a.title = L.t("Kamera kullanımda");
        a.text = text;
        a.since = SystemClock.uptimeMillis();
        a.priority = 39;
        return a;
    }

    /** Ayarlardan: kamera halkasını dene */
    void demoCam() {
        demoCam(false);
    }

    boolean demoBothRunning() {
        return live.containsKey("demoBoth");
    }

    /** both: kamera ve mikrofon birlikte (karışık dönen halka) */
    void demoCam(boolean both) {
        final String k = both ? "demoBoth" : "demoCam";
        if (live.remove(k) != null) {
            refresh();
            return;
        }
        live.put(k, camAct(k, L.t("Deneme: bir uygulama kamerayı kullanıyor")));
        scheduleIntro();
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (live.remove(k) != null) refresh();
            }
        }, 12000);
        refresh();
    }

    String camDiag() {
        return L.t("Kullanılan kamera: ") + (camsBusy.isEmpty() ? "yok" : String.valueOf(camsBusy.size()))
                + (camWatching ? "" : L.t(" (izlenemiyor)"));
    }

    boolean hasVisibleCall() {
        for (Act a : live.values()) {
            if (a.type == Act.CALL && Prefs.b(app, Prefs.F_CALL) && (!a.voip || micActive)) return true;
        }
        return false;
    }

    /** Arama/mikrofon girişi: önce simge, sonra kameraya küçülür */
    boolean intro(Act a) {
        return a != null && SystemClock.uptimeMillis() - a.since < 2500;
    }

    private void scheduleIntro() {
        h.removeCallbacks(ringR);
        h.postDelayed(ringR, 2600);
    }

    /** 0..1 karşı tarafın sesi; ölçülemiyorsa -1 (görünüm yumuşak nabız gösterir) */
    float otherLevel() {
        return otherLevel;
    }

    boolean visWorks() {
        return vis != null && !visFailed;
    }

    // karşı tarafın sesi: genel ses çıkışı (oturum 0) ve görüşme uygulamasının kendi ses oturumu birlikte dinlenir;
    // ölçüm modu bazı Samsung'larda hep sessiz döner, o yüzden dalga biçiminden de ölçülür
    private final java.util.Map<Integer, android.media.audiofx.Visualizer> appVis = new java.util.HashMap<>();
    private byte[] waveBuf;
    private long lastSessScan;
    volatile String visDiag = "";
    private float otherPeak = 0.2f, otherFloor = 1f;

    private float visLevel(android.media.audiofx.Visualizer v) {
        float lv = 0f;
        try {
            android.media.audiofx.Visualizer.MeasurementPeakRms m = new android.media.audiofx.Visualizer.MeasurementPeakRms();
            v.getMeasurementPeakRms(m);
            if (m.mRms > -9000) lv = Math.max(0f, Math.min(1f, (m.mRms + 5500f) / 4500f));
        } catch (Throwable ignored) {
        }
        try {
            int n = v.getCaptureSize();
            if (waveBuf == null || waveBuf.length != n) waveBuf = new byte[n];
            if (v.getWaveForm(waveBuf) == android.media.audiofx.Visualizer.SUCCESS) {
                // ortalamaya göre ölç: bazı telefonlarda dalga 128'in biraz yanında durur, sessizken bile ses var sanılıyordu
                double mean = 0;
                for (byte b : waveBuf) mean += (b & 0xFF);
                mean /= Math.max(1, waveBuf.length);
                double sum = 0;
                for (byte b : waveBuf) {
                    double x = (b & 0xFF) - mean;
                    sum += x * x;
                }
                double rms = Math.sqrt(sum / Math.max(1, waveBuf.length)); // 0..128
                float wl = (float) Math.max(0, Math.min(1, (rms - 2) / 30.0));
                lv = Math.max(lv, wl);
            }
        } catch (Throwable ignored) {
        }
        return lv;
    }

    /** Görüşme uygulamalarının ses oturumlarını bulur (Android bunu her telefonda vermeyebilir) */
    private void scanSessions() {
        lastSessScan = SystemClock.uptimeMillis();
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        try {
            AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
            Object l = am.getClass().getMethod("getActivePlaybackConfigurations").invoke(am);
            if (l instanceof List) for (Object cfg : (List<?>) l) {
                int sid = -1;
                try {
                    sid = (Integer) cfg.getClass().getMethod("getSessionId").invoke(cfg);
                } catch (Throwable ignored) {
                }
                if (sid > 0) seen.add(sid);
            }
        } catch (Throwable ignored) {
        }
        for (Integer sid : seen) {
            if (appVis.containsKey(sid) || appVis.size() >= 4) continue;
            try {
                android.media.audiofx.Visualizer v = new android.media.audiofx.Visualizer(sid);
                v.setCaptureSize(android.media.audiofx.Visualizer.getCaptureSizeRange()[0]);
                v.setMeasurementMode(android.media.audiofx.Visualizer.MEASUREMENT_MODE_PEAK_RMS);
                v.setEnabled(true);
                appVis.put(sid, v);
            } catch (Throwable ignored) {
            }
        }
        java.util.Iterator<java.util.Map.Entry<Integer, android.media.audiofx.Visualizer>> it = appVis.entrySet().iterator();
        while (it.hasNext()) {
            java.util.Map.Entry<Integer, android.media.audiofx.Visualizer> e = it.next();
            if (!seen.contains(e.getKey())) {
                try {
                    e.getValue().release();
                } catch (Throwable ignored) {
                }
                it.remove();
            }
        }
    }

    private final Runnable visPoll = new Runnable() {
        @Override
        public void run() {
            if (vis == null) return;
            if (SystemClock.uptimeMillis() - lastSessScan > 3000) scanSessions();
            float lv = visLevel(vis), la = 0f;
            for (android.media.audiofx.Visualizer v : appVis.values()) la = Math.max(la, visLevel(v));
            float both = Math.max(lv, la);
            float el = echoLevel(); // hoparlörden gelen karşı taraf (yankı farkı)
            visDiag = L.t("genel çıkış ") + Math.round(lv * 100) + L.t("%, uygulama oturumu ")
                    + (appVis.isEmpty() ? L.t("bulunamadı") : Math.round(la * 100) + "%")
                    + L.t(", hoparlör yankısı ") + (el < 0 ? L.t("ölçülmüyor") : Math.round(el * 100) + "%");
            // sessizlikteki taban gürültüsü çıkarılır (kırmızı hep uzun duruyordu), sonra otomatik kazanç
            if (both < otherFloor) otherFloor = both;
            else otherFloor += (both - otherFloor) * 0.002f;
            both = Math.max(0f, both - otherFloor - 0.03f);
            otherPeak = Math.max(both, otherPeak * 0.996f);
            both = both / Math.max(0.2f, otherPeak) * 0.6f;
            if (el > 0) both = Math.max(both, Math.min(0.6f, el)); // ses çıkışı ölçülemiyorsa hoparlör yankısından
            if (both < 0.10f) both = 0f; // sessizlikte halka normale döner
            otherLevel = otherLevel < 0 ? both : otherLevel * 0.6f + both * 0.4f;
            bg().postDelayed(this, 60);
        }
    };

    // ---- kendi sesin: erişilebilirlik katmanı ekrandayken Android bazı telefonlarda eşzamanlı kayda izin verir
    private volatile boolean recording;
    private volatile int mySession = -1;
    private int micOffPolls;
    private volatile float myLevel = -1f;
    private volatile boolean recFailed;
    private volatile long recFailedAt;
    // görüşme kaynağı (yankı giderici): mert istedi, açık (Claude'un sesini biraz değiştirebilir)
    private volatile boolean useVoiceSrc = true;
    private Thread recThread;

    float myLevel() {
        return myLevel;
    }

    boolean myVoiceWorks() {
        return recording && !recFailed && myLevel >= 0;
    }

    // ---- karşı tarafın sesi, hoparlörden: yankı gidericisiz düz mikrofon hem seni hem hoparlörden gelen karşı tarafı duyar,
    // yankı gidericili ölçüm sadece seni. Aradaki fark karşı tarafın sesidir.
    private volatile boolean rawRun;
    private volatile int rawSession = -1;
    private volatile float rawLevel = -1f;
    private Thread rawThread;

    private boolean rawGaveUp() {
        return true; // 4.24 sahada: ikinci dinleme ilkini susturdu (yeşil de durdu); kapalı
    }

    float echoLevel() {
        if (!rawRun || rawLevel < 0 || myLevel < 0 || !useVoiceSrc) return -1f; // yankı gidericisiz ölçümde fark anlamsız
        return Math.max(0f, rawLevel - myLevel * 1.15f - 0.05f);
    }

    private void updateRawMic(boolean want) {
        if (want && rawThread == null) {
            rawRun = true;
            rawThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    android.media.AudioRecord ar = null;
                    try {
                        int rate = 16000;
                        int min = android.media.AudioRecord.getMinBufferSize(rate, android.media.AudioFormat.CHANNEL_IN_MONO,
                                android.media.AudioFormat.ENCODING_PCM_16BIT);
                        ar = new android.media.AudioRecord(android.media.MediaRecorder.AudioSource.MIC, rate,
                                android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 4096));
                        ar.startRecording();
                        rawSession = ar.getAudioSessionId();
                        short[] buf = new short[800];
                        double floorDb = 200, peakDb = 0;
                        long silentSince = SystemClock.uptimeMillis();
                        while (rawRun) {
                            int n = ar.read(buf, 0, buf.length);
                            if (n <= 0) break;
                            double sum = 0;
                            int peak = 0;
                            for (int i = 0; i < n; i++) {
                                sum += buf[i] * (double) buf[i];
                                peak = Math.max(peak, Math.abs(buf[i]));
                            }
                            if (peak == 0) {
                                if (SystemClock.uptimeMillis() - silentSince > 2500) break; // Android susturdu
                                continue;
                            }
                            silentSince = SystemClock.uptimeMillis();
                            double db = 20 * Math.log10(Math.max(1, Math.sqrt(sum / n)));
                            if (db < floorDb) floorDb = db;
                            else floorDb += (db - floorDb) * 0.003;
                            peakDb = Math.max(db, peakDb - 0.02);
                            double span = Math.max(12, peakDb - floorDb - 4);
                            float lv = (float) Math.max(0, Math.min(1, (db - floorDb - 4) / span));
                            rawLevel = rawLevel < 0 ? lv : rawLevel * 0.6f + lv * 0.4f;
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        try {
                            if (ar != null) {
                                ar.stop();
                                ar.release();
                            }
                        } catch (Throwable ignored) {
                        }
                        rawRun = false;
                        rawSession = -1;
                        rawLevel = -1f;
                    }
                }
            }, "AdaSesDuz");
            rawThread.start();
        } else if (!want && rawThread != null) {
            rawRun = false;
            rawThread = null;
            rawLevel = -1f;
        }
        if (rawThread != null && !rawRun) rawThread = null;
    }

    private void updateMyVoice(boolean want) {
        updateRawMic(want && !rawGaveUp());
        if (want && recThread == null && !recFailed) {
            recording = true;
            recThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    android.media.AudioRecord ar = null;
                    try {
                        int rate = 16000;
                        int min = android.media.AudioRecord.getMinBufferSize(rate, android.media.AudioFormat.CHANNEL_IN_MONO,
                                android.media.AudioFormat.ENCODING_PCM_16BIT);
                        // önce görüşme kaynağı (yankı giderici açık): hoparlörden gelen karşı tarafın sesi yeşili oynatmasın
                        final boolean vc = useVoiceSrc;
                        ar = new android.media.AudioRecord(vc ? android.media.MediaRecorder.AudioSource.VOICE_COMMUNICATION
                                : android.media.MediaRecorder.AudioSource.MIC, rate,
                                android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 4096));
                        try { // 4.23'teki gibi: yankı giderici her iki kaynakta da
                            if (android.media.audiofx.AcousticEchoCanceler.isAvailable()) {
                                android.media.audiofx.AcousticEchoCanceler ec = android.media.audiofx.AcousticEchoCanceler.create(ar.getAudioSessionId());
                                if (ec != null) ec.setEnabled(true);
                            }
                            if (android.media.audiofx.NoiseSuppressor.isAvailable()) {
                                android.media.audiofx.NoiseSuppressor ns = android.media.audiofx.NoiseSuppressor.create(ar.getAudioSessionId());
                                if (ns != null) ns.setEnabled(true);
                            }
                        } catch (Throwable ignored) {
                        }
                        ar.startRecording();
                        mySession = ar.getAudioSessionId();
                        short[] buf = new short[800];
                        double floorDb = 200, peakDb = 0;
                        long silentSince = SystemClock.uptimeMillis();
                        while (recording) {
                            int n = ar.read(buf, 0, buf.length);
                            if (n <= 0) break;
                            double sum = 0;
                            int peak = 0;
                            for (int i = 0; i < n; i++) {
                                sum += buf[i] * (double) buf[i];
                                peak = Math.max(peak, Math.abs(buf[i]));
                            }
                            if (peak == 0) {
                                // Android bizi susturuyor: ölçemiyoruz
                                if (SystemClock.uptimeMillis() - silentSince > 2500) {
                                    if (vc) { // görüşme kaynağı susturuldu: düz mikrofona geç, hemen tekrar dene
                                        useVoiceSrc = false;
                                        recFailedAt = 0;
                                    } else recFailedAt = SystemClock.uptimeMillis();
                                    recFailed = true;
                                    break;
                                }
                                continue;
                            }
                            silentSince = SystemClock.uptimeMillis();
                            double rms = Math.sqrt(sum / n);
                            double db = 20 * Math.log10(Math.max(1, rms));
                            // kendine ayarlanan seviye: görüşme kaynağı (yankı giderici) daha kısık gelir, sabit eşik sesini hiç göstermiyordu
                            if (db < floorDb) floorDb = db;
                            else floorDb += (db - floorDb) * 0.003;
                            peakDb = Math.max(db, peakDb - 0.02);
                            double span = Math.max(12, peakDb - floorDb - 4);
                            float lv = (float) Math.max(0, Math.min(1, (db - floorDb - 4) / span));
                            if (lv < 0.12f) lv = 0;
                            myLevel = myLevel < 0 ? lv : myLevel * 0.6f + lv * 0.4f;
                        }
                    } catch (Throwable t) {
                        recFailedAt = SystemClock.uptimeMillis();
                        recFailed = true;
                    } finally {
                        try {
                            if (ar != null) {
                                ar.stop();
                                ar.release();
                            }
                        } catch (Throwable ignored) {
                        }
                        recording = false;
                        mySession = -1;
                        myLevel = -1f;
                    }
                }
            }, "AdaSes");
            recThread.start();
        } else if (!want && recThread != null) {
            recording = false;
            recThread = null;
            myLevel = -1f;
        }
        if (!want) {
            recFailed = false; // her görüşmede yeniden dene
            useVoiceSrc = true;
        }
        else if (recFailed && SystemClock.uptimeMillis() - recFailedAt > 8000) recFailed = false; // susturulduysa 8 sn sonra tekrar dene (4.23'teki gibi)
        if (recThread != null && !recording) recThread = null;
    }

    private void updateVisualizer() {
        // aramada ses ölçme tamamen kaldırıldı (mert istedi: görüşme sesini bozuyordu): mikrofon ve ses çıkışı dinlenmez
        updateMyVoice(false);
        if (vis != null) releaseVis();
        if (true) return;
        boolean want = hasVisibleCall() && Prefs.b(app, Prefs.CALL_VIS) && !visFailed
                && app.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        updateMyVoice(hasVisibleCall() && Prefs.b(app, Prefs.CALL_VIS)
                && app.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED);
        if (want && vis == null) {
            try {
                otherFloor = 1f;
                otherPeak = 0.2f;
                vis = new android.media.audiofx.Visualizer(0);
                try {
                    vis.setCaptureSize(android.media.audiofx.Visualizer.getCaptureSizeRange()[0]);
                } catch (Throwable ignored) {
                }
                vis.setMeasurementMode(android.media.audiofx.Visualizer.MEASUREMENT_MODE_PEAK_RMS);
                vis.setEnabled(true);
                bg().post(visPoll);
            } catch (Throwable t) {
                visFailed = true;
                releaseVis();
            }
        } else if (!want && vis != null) {
            releaseVis();
        }
    }

    private void releaseVis() {
        if (bgH != null) bgH.removeCallbacks(visPoll);
        for (android.media.audiofx.Visualizer v : appVis.values()) {
            try {
                v.release();
            } catch (Throwable ignored) {
            }
        }
        appVis.clear();
        try {
            if (vis != null) {
                vis.setEnabled(false);
                vis.release();
            }
        } catch (Throwable ignored) {
        }
        vis = null;
        otherLevel = -1f;
    }

    static boolean isNavPkg(String p) {
        return p != null && (p.equals("com.google.android.apps.maps") || p.equals("com.waze") || p.equals("ru.yandex.yandexnavi")
                || p.equals("ru.yandex.yandexmaps") || p.equals("com.here.app.maps") || p.equals("com.sygic.aura")
                || p.startsWith("net.osmand") || p.equals("com.mapfactor.navigator") || p.equals("com.tomtom.gplay.navapp")
                || p.equals("app.organicmaps") || p.equals("com.mapswithme.maps.pro") || p.equals("com.google.android.apps.mapslite"));
    }

    /** Navigasyon yazısından mesafe ("250 m", "1,2 km", "0.3 mi"); bulunamazsa başlık */
    static String navDistance(String title, String text) {
        java.util.regex.Pattern p = java.util.regex.Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s?(km|m|mi|ft|yd|м|км)\\b", java.util.regex.Pattern.CASE_INSENSITIVE);
        for (String s : new String[]{title, text}) {
            if (s == null) continue;
            java.util.regex.Matcher mt = p.matcher(s);
            if (mt.find()) return mt.group(1) + " " + mt.group(2);
        }
        return title == null ? "" : (title.length() > 12 ? title.substring(0, 11) + "…" : title);
    }

    private Drawable callPhoto(Notification n) {
        try {
            Object person = n.extras.get("android.callPerson");
            if (person != null) {
                Object ic = person.getClass().getMethod("getIcon").invoke(person);
                if (ic instanceof Icon) {
                    Drawable dd = ((Icon) ic).loadDrawable(app);
                    if (dd != null) return dd;
                }
            }
        } catch (Throwable ignored) {
        }
        return largeIcon(n);
    }

    /** İndirmede yan parçalar gizlenip sadece kamera halkası mı kaldı */
    boolean ringOnly(Act a) {
        if (a == null || a.type != Act.PROGRESS || Prefs.i(app, Prefs.PROG_STYLE) != 0) return false;
        int sec = Prefs.i(app, Prefs.PROG_HIDE);
        if (sec <= 0) return false;
        return SystemClock.uptimeMillis() - a.since >= sec * 1000L;
    }

    private void scheduleRingOnly() {
        int sec = Prefs.i(app, Prefs.PROG_HIDE);
        if (sec > 0) {
            h.removeCallbacks(ringR);
            h.postDelayed(ringR, sec * 1000L + 60);
        }
    }

    private final Runnable ringR = new Runnable() {
        @Override
        public void run() {
            refresh();
        }
    };

    /** Dokunarak açılan küçük kart: anahtarı açılan kartla aynıysa kart küçük çizilir */
    String smallKey;

    boolean smallCard(Act a) {
        return a != null && a.key != null && a.key.equals(smallKey) && a.key.equals(expandedKey);
    }

    void tap(Act a) {
        if (a == null) {
            if (Prefs.b(app, Prefs.F_IDLE_TAP)) showInfo();
            return;
        }
        if (a.type == Act.LOWBAT && a.lowRing) { // halkaya dokun: düşük pil kartı yeniden açılır
            showLowBat(level > 0 ? level : Prefs.i(app, Prefs.LOWBAT_AT));
            return;
        }
        if (a.type == Act.GEMINI && Prefs.i(app, Prefs.GEM_TAP) == 1 && !a.key.equals(expandedKey)) {
            longPress(a); // ayar: dokununca Gemini kartı açılsın
            return;
        }
        if (canOpen(a)) { // tek dokunuş: kaynağı olan her şeyde uygulaması doğrudan açılır (müzik, bildirim, arama...)
            smallKey = null;
            open(a);
            if (temp == a) dismissTemp();
            else collapse();
            return;
        }
                boolean expanded = a.key != null && a.key.equals(expandedKey);
        if (!expanded) {
            // bütün küçük görünümlerde: ilk dokunuş kartı açar, ikinci dokunuş uygulamayı
            if (ringOnly(a)) a.since = SystemClock.uptimeMillis();
            expandedKey = a.key;
            smallKey = a.key;
            if (temp == a) temp.until = SystemClock.uptimeMillis() + 9000;
            refresh();
            restartCollapseTimer();
            return;
        }
        // kart açıkken dokunuş: kart kapanır (uygulama açılmaz)
        if (a.type == Act.LOWBAT && !smallCard(a)) { // düşük pilin büyük kartı: düşük güç modu
            lowPower();
            return;
        }
        smallKey = null;
        if (temp == a) dismissTemp();
        else collapse();
        restartCollapseTimer();
    }

    /** Açılacak bir uygulaması var mı (deneme ve Canlı Ada'nın kendi bilgileri hariç) */
    private boolean canOpen(Act a) {
        if (a.key != null && a.key.startsWith("demo")) return false;
        if (a.type == Act.CALL && a.base > 0) return true;
        return a.intent != null || (a.pkg != null && !"demo".equals(a.pkg) && !app.getPackageName().equals(a.pkg));
    }

    void tapSecond(Act a) {
        if (a == null) return;
        swapKey = a.key;
        expandedKey = null;
        refresh();
    }

    private final Runnable autoCollapse = new Runnable() {
        @Override
        public void run() {
            if (expandedKey != null) collapse();
        }
    };

    void restartCollapseTimer() {
        h.removeCallbacks(autoCollapse);
        if (expandedKey == null) return;
        int type = 0;
        if (mediaAct != null && expandedKey.equals(mediaAct.key)) type = Act.MEDIA;
        else if (temp != null && expandedKey.equals(temp.key)) type = temp.type;
        else if (live.get(expandedKey) != null) type = live.get(expandedKey).type;
        else if (charge != null && expandedKey.equals(charge.key)) type = Act.CHARGE;
        if (type == Act.NAV && live.get(expandedKey) != null && live.get(expandedKey).navAsking) return; // soru cevaplanana kadar açık
        if (type == Act.NAV && Prefs.b(app, Prefs.NAV_PIN)) return; // navigasyon kartı yukarı kaydırana kadar açık kalır
        long ms = type > 0 && type < 19 ? Prefs.i(app, "xt" + type) * 100L : 8000;
        h.postDelayed(autoCollapse, Math.max(1500, ms));
    }

    void collapse() {
        if (expandedKey != null && temp != null && expandedKey.equals(temp.key)) temp = null;
        expandedKey = null;
        refresh();
    }

    void dismissTemp() {
        temp = null;
        expandedKey = null;
        refresh();
    }

    /** Yukarı kaydırma: geçici olayı kapatır, istenirse bildirimi de siler. */
    void swipeUp(Act a) {
        // yukarı kaydır: sadece gizler, bildirim panelde kalır
        if (temp != null) dismissTemp();
        else collapse();
    }

    /** Sola kaydır: bildirimi siler (ayardan kapatılabilir) */
    void swipeLeft(Act a) {
        if (a != null && a.type == Act.NOTIF && Prefs.b(app, Prefs.F_SWIPE_CLEAR) && a.key != null) {
            cancelCopy(a.key);
            if (notifService != null) {
                try {
                    notifService.cancelNotification(a.key);
                } catch (Throwable ignored) {
                }
            }
        }
        if (temp != null) dismissTemp();
        else collapse();
    }

    void open(Act a) {
        if (a == null) return;
        PendingIntent pi = a.intent;
        boolean ok = false;
        if (a.type == Act.NOTIF) cancelCopy(a.key);
        if (pi != null) {
            try {
                Bundle opts = null;
                try {
                    android.app.ActivityOptions ao = android.app.ActivityOptions.makeBasic();
                    ao.getClass().getMethod("setPendingIntentBackgroundActivityStartMode", int.class).invoke(ao, 1);
                    opts = ao.toBundle();
                } catch (Throwable ignored) {
                }
                pi.send(app, 0, null, null, null, null, opts);
                ok = true;
            } catch (Throwable ignored) {
            }
        }
        if (!ok && a.pkg != null) {
            Intent li = app.getPackageManager().getLaunchIntentForPackage(a.pkg);
            if (li != null) {
                li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    app.startActivity(li);
                } catch (Throwable ignored) {
                }
            }
        }
        if (temp == a) temp = null;
        expandedKey = null;
        refresh();
    }

    /** Basılı tutma: her özellikte büyük karta aç, zaten açıksa uygulamayı aç. Boşta: saat kartı. */
    private String wasSmall;

    void longPress(Act a) {
        wasSmall = smallKey; // küçük kart açıkken basılı tut: büyük karta geçer
        smallKey = null; // basılı tutma: büyük kart
        if (a == null) {
            Act in = infoAct();
            showTemp(in, 9000);
            expandedKey = in.key;
            refresh();
            restartCollapseTimer();
            return;
        }
        if (a.key != null && a.key.equals(expandedKey) && !a.key.equals(wasSmall)) {
            collapse(); // büyük kart açıkken basılı tut: kapanır
            return;
        }
        expandedKey = a.key;
        if (temp == a) temp.until = SystemClock.uptimeMillis() + 9000;
        refresh();
        restartCollapseTimer();
    }

    /** Bildirimin kendi düğmesi (duraklat, durdur, kapat gibi) */
    static Act replyAct;
    static Act.Btn replyBtn;

    void action(Act a, int index) {
        if (a == null || a.btns == null || index < 0 || index >= a.btns.size()) return;
        Act.Btn b = a.btns.get(index);
        if (a.tc != null && b.pi == null) {
            String l = L.orig(b.label).toLowerCase(new java.util.Locale("tr"));
            telecomAction(a, l.contains("cevap") ? "answer" : l.contains("reddet") ? "reject" : "end");
            return;
        }
        if (a.type == Act.CALL && b.label != null) {
            String l = L.orig(b.label).toLowerCase(new java.util.Locale("tr"));
            if (l.contains("sessiz") || l.contains("mute")) { // uygulamanın kendi sessiz düğmesi: simge de değişsin
                mutedLocal = !l.contains("sesi aç") && !l.contains("unmute") ? !mutedLocal : false;
                for (IslandView v : views) v.invalidate();
            }
        }
        if (b.needsText()) {
            // yanıt yazmak için küçük bir pencere aç
            replyAct = a;
            replyBtn = b;
            Intent i = new Intent(app, ReplyActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            try {
                app.startActivity(i);
            } catch (Throwable ignored) {
            }
            collapse();
            return;
        }
        try {
            b.pi.send(app, 0, null, null, null, null, balOptions());
        } catch (Throwable ignored) {
        }
        restartCollapseTimer();
    }

    static Bundle balOptions() {
        try {
            android.app.ActivityOptions ao = android.app.ActivityOptions.makeBasic();
            ao.getClass().getMethod("setPendingIntentBackgroundActivityStartMode", int.class).invoke(ao, 1);
            return ao.toBundle();
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------------------------------------------------------------- adanın kendi zamanlayıcısı / kronometresi

    private final Runnable ownTimerEnd = new Runnable() {
        @Override
        public void run() {
            Act t = live.get("ownTimer");
            if (t == null || t.paused) return;
            long left = t.base - System.currentTimeMillis();
            if (left > 300) {
                h.postDelayed(this, left);
                return;
            }
            live.remove("ownTimer");
            if (expandedKey != null && expandedKey.equals("ownTimer")) expandedKey = null;
            Act f = new Act(Act.NOTIF);
            f.key = "ownTimerDone";
            f.pkg = app.getPackageName();
            f.appIcon = appIcon(f.pkg);
            f.title = L.t("Süre doldu");
            f.text = t.text;
            f.side = "Canlı Ada";
            f.color = 0xFFFFA43A;
            showTemp(f, 8000);
            try {
                android.os.Vibrator v = (android.os.Vibrator) app.getSystemService(Context.VIBRATOR_SERVICE);
                if (v != null) v.vibrate(new long[]{0, 400, 200, 400, 200, 400}, -1);
                final android.media.Ringtone rt = android.media.RingtoneManager.getRingtone(app,
                        android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM));
                if (rt != null) {
                    rt.play();
                    h.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                rt.stop();
                            } catch (Throwable ignored) {
                            }
                        }
                    }, 5000);
                }
            } catch (Throwable ignored) {
            }
        }
    };

    private void startOwnTimer(long ms) {
        Act a = new Act(Act.TIMER);
        a.key = "ownTimer";
        a.pkg = app.getPackageName();
        a.appIcon = appIcon(a.pkg);
        a.icon = Icons.TIMER;
        a.color = 0xFFFFA43A;
        a.title = L.t("Zamanlayıcı");
        a.text = fmtMin(ms);
        a.countDown = true;
        a.base = System.currentTimeMillis() + ms;
        a.priority = 35;
        live.put(a.key, a);
        if (temp != null && temp.type == Act.SETUP) temp = null;
        expandedKey = a.key;
        h.removeCallbacks(ownTimerEnd);
        h.postDelayed(ownTimerEnd, ms);
        refresh();
        restartCollapseTimer();
    }

    private void startOwnWatch() {
        Act a = new Act(Act.TIMER);
        a.key = "ownWatch";
        a.pkg = app.getPackageName();
        a.appIcon = appIcon(a.pkg);
        a.icon = Icons.CLOCK;
        a.color = 0xFF4FC3FF;
        a.title = L.t("Kronometre");
        a.text = "Canlı Ada";
        a.countDown = false;
        a.base = System.currentTimeMillis();
        a.priority = 34;
        live.put(a.key, a);
        if (temp != null) temp = null;
        expandedKey = a.key;
        refresh();
        restartCollapseTimer();
    }

    private static String fmtMin(long ms) {
        long s = ms / 1000;
        return s >= 60 ? (s / 60) + L.t(" dk") + (s % 60 > 0 ? " " + (s % 60) + L.t(" sn") : "") : s + L.t(" sn");
    }

    private void ownTimerCmd(int code) {
        Act t = live.get(code <= -64 && code >= -66 ? "ownWatch" : "ownTimer");
        if (t == null) return;
        long now = System.currentTimeMillis();
        switch (code) {
            case -60: // +10 sn
            case -61: // +1 dk
                long add = code == -60 ? 10000 : 60000;
                if (t.paused) t.remain += add;
                else {
                    t.base += add;
                    h.removeCallbacks(ownTimerEnd);
                    h.postDelayed(ownTimerEnd, Math.max(0, t.base - now));
                }
                break;
            case -62: // duraklat / devam
                if (t.paused) {
                    t.paused = false;
                    t.base = now + t.remain;
                    h.postDelayed(ownTimerEnd, t.remain);
                } else {
                    t.paused = true;
                    t.remain = Math.max(0, t.base - now);
                    h.removeCallbacks(ownTimerEnd);
                }
                break;
            case -63: // iptal
                live.remove("ownTimer");
                h.removeCallbacks(ownTimerEnd);
                expandedKey = null;
                break;
            case -64: // kronometre duraklat / devam
                if (t.paused) {
                    t.paused = false;
                    t.base = now - t.remain;
                } else {
                    t.paused = true;
                    t.remain = now - t.base;
                }
                break;
            case -65: // kronometre sıfırla
                t.paused = true;
                t.remain = 0;
                t.base = now;
                break;
            case -66: // kronometreyi kapat
                live.remove("ownWatch");
                expandedKey = null;
                break;
        }
        refresh();
        restartCollapseTimer();
    }

    void mediaCmd(int cmd) {
        if (media == null || demoMedia) {
            if (mediaAct != null && "demo".equals(mediaAct.pkg)) {
                if (cmd == 0) {
                    mediaAct.playing = !mediaAct.playing;
                    mediaAct.posMs = mediaAct.mediaPos();
                    mediaAct.posAt = SystemClock.elapsedRealtime();
                }
                refresh();
            }
            return;
        }
        MediaController.TransportControls tc = media.getTransportControls();
        PlaybackState st = media.getPlaybackState();
        switch (cmd) {
            case 0:
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING) tc.pause();
                else tc.play();
                break;
            case 1:
                tc.skipToNext();
                break;
            case -1:
                tc.skipToPrevious();
                break;
        }
        restartCollapseTimer();
    }

    void seek(float frac) {
        if (mediaAct == null) return;
        long pos = (long) (frac * mediaAct.durMs);
        if (media != null) media.getTransportControls().seekTo(pos);
        else {
            mediaAct.posMs = pos;
            mediaAct.posAt = SystemClock.elapsedRealtime();
            refresh();
        }
        restartCollapseTimer();
    }

    /** Düşük pil: ada doğrudan büyük kart olarak açılır, dokununca düşük güç modu */
    void showLowBat(int pct) {
        Act a = new Act(Act.LOWBAT);
        a.key = "lowbat";
        a.icon = Icons.BATTERY_LOW;
        a.color = 0xFFFF5A4E;
        a.side = "%" + pct;
        a.progress = pct / 100f;
        showTemp(a, 9000);
        expandedKey = a.key;
        smallKey = null;
        buzzOnce();
        live.remove("lowring");
        lowTapped = false;
        h.removeCallbacks(lowRingR);
        h.postDelayed(lowRingR, Math.max(1000, a.tempTotal) + 400);
        refresh();
    }

    private boolean lowTapped;

    /** Düşük pil kartına dokunulmadıysa kart küçülür, kamerada nabız gibi kırmızı halka kalır */
    private final Runnable lowRingR = new Runnable() {
        @Override
        public void run() {
            if (lowTapped || plugged > 0 || powerSave() || !Prefs.b(app, Prefs.F_LOWBAT)) return;
            if (temp != null && "lowbat".equals(temp.key)) { // kart hâlâ açık: biraz sonra tekrar bak
                h.postDelayed(this, 1000);
                return;
            }
            Act r = new Act(Act.LOWBAT);
            r.key = "lowring";
            r.lowRing = true;
            r.icon = Icons.BATTERY_LOW;
            r.color = 0xFFFF453A;
            r.side = level > 0 ? "%" + level : "";
            r.priority = 4; // başka bir şey olursa o önde görünür
            r.since = SystemClock.uptimeMillis();
            live.put(r.key, r);
            refresh();
        }
    };

    private boolean powerSave() {
        try {
            android.os.PowerManager pm = (android.os.PowerManager) app.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isPowerSaveMode();
        } catch (Throwable t) {
            return false;
        }
    }

    private void clearLowRing() {
        h.removeCallbacks(lowRingR);
        if (live.remove("lowring") != null) refresh();
    }

    private void buzzOnce() {
        try {
            android.os.Vibrator v = (android.os.Vibrator) app.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) v.vibrate(60);
        } catch (Throwable ignored) {
        }
    }

    /** Düşük güç modu: izin (adb ile) verilmişse doğrudan açar, yoksa pil tasarrufu ayarını açar */
    static boolean canSetLowPower(Context c) {
        return c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED;
    }

    private void lowPower() {
        lowTapped = true;
        clearLowRing();
        if (canSetLowPower(app)) {
            try {
                android.provider.Settings.Global.putInt(app.getContentResolver(), "low_power", 1);
                dismissTemp();
                Act b = new Act(Act.RINGER); // kısa bilgi: simge ve yazı
                b.key = "lowPowerOn";
                b.icon = Icons.BOLT;
                b.side = L.t("Düşük güç açık");
                b.color = 0xFFFFD60A;
                showTemp(b, 1800);
                return;
            } catch (Throwable ignored) {
            }
        }
        dismissTemp();
        startSettings(android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS);
    }

    /** Zil modu değişti: ayara göre küçük bilgi ya da doğrudan açılan kart (zil / titreşim / sessiz düğmeleriyle) */
    void showRinger(Act a) {
        boolean card = Prefs.b(app, Prefs.RINGER_CARD);
        if (a.key == null) a.key = "ringer";
        showTemp(a, card ? 3000 : 1800);
        if (card) {
            expandedKey = a.key;
            restartCollapseTimer();
            refresh();
        }
    }

    // ---------------------------------------------------------------- modlar ve rutinler

    private final java.util.Map<String, String> modeSeen = new java.util.HashMap<>();
    private long lastModeAt;
    private int lastFilter = -1;

    static boolean isModePkg(String pkg) {
        return "com.samsung.android.app.routines".equals(pkg) || "com.samsung.android.app.modes".equals(pkg)
                || pkg.endsWith(".routines") || pkg.contains("modesandroutines");
    }

    private Drawable smallIcon(Notification n, String pkg) {
        try {
            Icon ic = n.getSmallIcon();
            if (ic != null) return ic.loadDrawable(app.createPackageContext(pkg, 0));
        } catch (Throwable ignored) {
        }
        return appIcon(pkg);
    }

    /** Mod açıldı / değişti / rutin çalıştı: kameranın etrafında halka tepeden döner, ada aşağı uzayıp simgeyi gösterir, sonra kapanır */
    void showMode(String name, Drawable icon) {
        long now = SystemClock.uptimeMillis();
        if (now - lastModeAt < 2500) return; // aynı anda gelen iki sinyali (mod + rahatsız etmeyin) tek gösterir
        lastModeAt = now;
        Act a = new Act(Act.MODE);
        a.key = "mode";
        a.title = name;
        a.bigIcon = icon;
        a.icon = Icons.SHIELD;
        Bitmap b = toBitmap(icon);
        a.color = b != null ? artColor(b) : Prefs.i(app, Prefs.ACCENT);
        a.since = now;
        long total = Math.max(2500, Prefs.i(app, "dt" + Act.MODE) * 100L);
        showTemp(a, total);
        a.since = now;
        a.tempTotal = total;
        h.postDelayed(refreshR, 720);                  // halka tamamlandı: ada aşağı uzar
        h.postDelayed(refreshR, total - MODE_CLOSE);   // ada geri kameraya döner, halka kapanır
    }

    static final long MODE_OPEN = 700, MODE_CLOSE = 850;

    private void onInterruptionFilter() {
        try {
            NotificationManager nm = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
            int f = nm.getCurrentInterruptionFilter();
            boolean was = lastFilter > NotificationManager.INTERRUPTION_FILTER_ALL;
            boolean on = f > NotificationManager.INTERRUPTION_FILTER_ALL;
            lastFilter = f;
            if (on && !was && Prefs.b(app, Prefs.F_MODE)) showMode(L.t("Rahatsız Etmeyin"), null);
        } catch (Throwable ignored) {
        }
    }

    /** Güncellemeden sonra adada kısa duyuru: "Canlı Ada X sürümüne güncellendi" */
    void announceUpdate() {
        final SharedPreferences sp = Prefs.sp(app);
        final int cur = Updater.currentCode(app);
        int seen = sp.getInt("announcedCode", 0);
        boolean flagged = sp.getString("justUpdated", null) != null; // güncelleme alıcısı çalıştı
        if (!flagged && (seen == 0 || seen >= cur)) {
            if (seen == 0) sp.edit().putInt("announcedCode", cur).apply(); // ilk çalıştırma: bundan sonraki güncellemeler duyurulur
            return;
        }
        final String v = Updater.currentVersion(app);
        h.postDelayed(new Runnable() {
            int tries;

            @Override
            public void run() {
                if (window == null) { // ada henüz yok: biraz sonra tekrar
                    if (++tries < 10) h.postDelayed(this, 2000);
                    return;
                }
                if (sp.getInt("announcedCode", 0) >= cur && sp.getString("justUpdated", null) == null) return; // başka yoldan duyuruldu
                sp.edit().putInt("announcedCode", cur).remove("justUpdated").apply();
                Act a = new Act(Act.NOTIF);
                a.key = "updated";
                a.pkg = app.getPackageName();
                a.appIcon = appIcon(a.pkg);
                a.icon = Icons.DOWN;
                a.color = 0xFF34C759;
                a.title = L.t("Canlı Ada ") + v + L.t(" sürümüne güncellendi");
                a.text = L.t("Yenilikleri görmek için uygulamayı aç.");
                a.since = SystemClock.uptimeMillis();
                showTemp(a, 6000);
            }
        }, 2500);
    }

    void showInfo() {
        showTemp(infoAct(), 2500);
    }

    private Act infoAct() {
        Act a = new Act(Act.INFO);
        a.key = "info";
        a.icon = Icons.CLOCK;
        a.color = Prefs.i(app, Prefs.ACCENT);
        a.progress = level < 0 ? -1 : level / 100f;
        a.playing = plugged > 0;
        return a;
    }

    /** Büyük kartlardaki özel düğmeler */
    /** Adadaki sessize al düğmesi: görüşme uygulamasının kendi düğmesi, telefon aramasında Android'in sessizi */
    void toggleCallMute(Act a) {
        if (a == null) return;
        if (a.tc != null) {
            telecomAction(a, "mute");
            refresh();
            return;
        }
        for (int i = 0; a.btns != null && i < a.btns.size(); i++) {
            String l = L.orig(a.btns.get(i).label).toLowerCase(new java.util.Locale("tr"));
            if (l.contains("mute") || l.contains("sessiz")) {
                action(a, i);
                return;
            }
        }
        special(a, -90);
    }

    /** Gemini kartının düğmeleri: önce Gemini'nin kendi bildirim düğmesi, yoksa en yakın çalışan yol */
    private boolean geminiSpecial(Act a, int code) {
        if (code > -70 || code < -73) return false;
        String[][] keys = {{"mute", "unmute", "sessiz", "mikrofon", "microphone", "mic", "stumm", "silenciar", "micro"},
                {"end", "bitir", "sonlandır", "kapat", "stop live", "hang", "beenden", "finalizar", "terminer"},
                {"share", "paylaş", "screen", "ekran", "teilen", "compartir", "partager"},
                {"camera", "kamera", "video", "cámara", "caméra"}};
        String[] k = keys[-70 - code];
        for (int i = 0; a.btns != null && i < a.btns.size(); i++) {
            String l = L.orig(a.btns.get(i).label).toLowerCase(new java.util.Locale("tr"));
            for (String w : k) {
                if (l.contains(w)) {
                    action(a, i);
                    return true;
                }
            }
        }
        if (code == -70) {
            // Gemini'nin kendi düğmesi yok: telefonun mikrofonunu genel olarak kapat / aç
            AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) am.setMicrophoneMute(!am.isMicrophoneMute());
            refresh();
            return true;
        }
        open(a); // bitirme ve ekran paylaşımı yalnız Gemini'nin içinden: uygulamayı aç
        return true;
    }

    boolean globalMicMuted() {
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        return am != null && am.isMicrophoneMute();
    }

    void special(Act a, int code) {
        if (a != null && a.type == Act.GEMINI && geminiSpecial(a, code)) return;
        if (a != null && a.type == Act.NAV && code <= -80 && code >= -83) { // yolculuk tarzı seçildi
            a.travel = -80 - code;
            a.navAsking = false;
            a.navAnswered = true;
            restartCollapseTimer();
            refresh();
            return;
        }
        try {
            if (code >= -12 && code <= -10) {
                AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
                int mode = code == -10 ? AudioManager.RINGER_MODE_NORMAL
                        : code == -11 ? AudioManager.RINGER_MODE_VIBRATE : AudioManager.RINGER_MODE_SILENT;
                try {
                    am.setRingerMode(mode);
                } catch (SecurityException se) {
                    // Sessiz mod için "Rahatsız Etmeyin erişimi" gerekir
                    startSettings("android.settings.NOTIFICATION_POLICY_ACCESS_SETTINGS");
                }
            } else if (code == -20 || code == -21) {
                AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                        code == -20 ? AudioManager.ADJUST_LOWER : AudioManager.ADJUST_RAISE, 0);
                int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                if (a != null && max > 0) a.progress = am.getStreamVolume(AudioManager.STREAM_MUSIC) / (float) max;
            } else if (code == -30) {
                lowPower();
                return;
            } else if (code == -40) {
                Intent i = new Intent(app, MainActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                app.startActivity(i);
                collapse();
                return;
            } else if (code == -50) {
                startSettings(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS);
            } else if (a != null && a.tc != null && code <= -90 && code >= -93) {
                telecomAction(a, code == -90 ? "mute" : code == -91 ? "speaker" : code == -92 ? "reject" : "answer");
                return;
            } else if (a != null && a.key != null && a.key.startsWith("demo") && code <= -90 && code >= -93) {
                // deneme araması: gerçek aramaya dokunma
                if (code == -90) mutedLocal = !mutedLocal;
                if (code == -92) {
                    live.remove(a.key);
                    collapse();
                } else if (code == -93) { // cevapla: süren aramaya geç
                    a.base = System.currentTimeMillis();
                    a.btns.clear();
                    a.since = SystemClock.uptimeMillis();
                    collapse();
                }
                refresh();
                return;
            } else if (code == -93) { // cevapla (bildirimde cevapla düğmesi yoksa)
                try {
                    Object tm = app.getSystemService("telecom");
                    tm.getClass().getMethod("acceptRingingCall").invoke(tm);
                } catch (Throwable ignored) {
                }
            } else if (code == -90) { // sessize al
                AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
                boolean to = !micMuted();
                am.setMicrophoneMute(to);
                mutedLocal = to;
                refresh();
            } else if (code == -91) { // hoparlör
                AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
                am.setSpeakerphoneOn(!am.isSpeakerphoneOn());
            } else if (code == -92) { // kapat (bildirimde kapatma düğmesi yoksa telefon aramasını bitirmeyi dene)
                try {
                    Object tm = app.getSystemService("telecom");
                    tm.getClass().getMethod("endCall").invoke(tm);
                } catch (Throwable ignored) {
                }
            } else if (code == -80) {
                startSettings("android.settings.PRIVACY_SETTINGS");
            } else if (code == -31) {
                startSettings(Intent.ACTION_POWER_USAGE_SUMMARY);
            } else if (code <= -60 && code >= -66) {
                ownTimerCmd(code);
                return;
            } else if (code <= -70 && code >= -73) {
                long[] mins = {1, 5, 10, 25};
                startOwnTimer(mins[-70 - code] * 60000L);
                return;
            } else if (code == -74) {
                Act st = new Act(Act.SETUP);
                st.key = "setup";
                st.icon = Icons.TIMER;
                st.color = 0xFFFFA43A;
                showTemp(st, 9000);
                expandedKey = st.key;
                refresh();
                restartCollapseTimer();
                return;
            } else if (code == -75) {
                startOwnWatch();
                return;
            }
        } catch (Throwable ignored) {
        }
        if (temp != null && temp == a) temp.until = SystemClock.uptimeMillis() + 9000;
        restartCollapseTimer();
        refresh();
    }

    private void startSettings(String action) {
        try {
            Intent i = new Intent(action);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            app.startActivity(i);
        } catch (Throwable ignored) {
        }
    }

    /** Sessiz alma: kendi düğmemizle ya da uygulamanın sessiz düğmesiyle değiştirilen durum da sayılır */
    private boolean mutedLocal;

    /** Bildirimin Mute / Unmute düğmesinden uygulamanın kendi sessiz durumu */
    private static int appMuteState(Notification n) {
        if (n.actions == null) return -1;
        for (Notification.Action ac : n.actions) {
            if (ac == null || ac.title == null) continue;
            String l = ac.title.toString().toLowerCase(new java.util.Locale("tr"));
            if (l.contains("unmute") || l.contains("sesi aç") || l.contains("mikrofonu aç") || l.contains("sessizden çık")) return 1;
            if (l.contains("mute") || l.contains("sessiz")) return 0;
        }
        return -1;
    }

    /** Uygulamanın mikrofon bildirimi sürüyor mu */
    boolean micNoteActive() {
        for (Act a : live.values()) if (a.type == Act.CALL && a.micNote) return true;
        return false;
    }

    boolean micMuted() {
        if (CallService.active()) return CallService.muted();
        if (!hasVisibleCall()) mutedLocal = false; // arama bitince sıfırla
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        return mutedLocal || (am != null && am.isMicrophoneMute());
    }

    boolean speakerOn() {
        if (CallService.active()) return CallService.route() == android.telecom.CallAudioState.ROUTE_SPEAKER;
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        return am != null && am.isSpeakerphoneOn();
    }

    // ---------------------------------------------------------------- Canlı Ada'nın kendi aramaları (varsayılan arama uygulaması)

    /** CallService'teki aramalardan adadaki arama etkinliklerini yeniden kurar */
    void telecomChanged() {
        java.util.Iterator<java.util.Map.Entry<String, Act>> it = live.entrySet().iterator();
        while (it.hasNext()) if (it.next().getKey().startsWith("tc:")) it.remove();
        android.telecom.Call p = CallService.primary();
        if (p != null) {
            int st = p.getState();
            String key = "tc:" + System.identityHashCode(p);
            Act old = null;
            for (Act x : tcCache) if (x.key.equals(key)) old = x;
            Act a = old != null ? old : new Act(Act.CALL);
            a.key = key;
            a.tc = p;
            a.pkg = app.getPackageName();
            if (a.appIcon == null) a.appIcon = appIcon(a.pkg);
            if (old == null) {
                a.since = SystemClock.uptimeMillis();
                a.title = CallService.name(app, p);
                a.bigIcon = CallService.photo(app, p);
            }
            a.icon = Icons.PHONE;
            a.color = 0xFF5BE38C;
            a.intent = CallService.screenIntent(app);
            a.priority = 40;
            a.btns.clear();
            long ct = 0;
            try {
                ct = p.getDetails().getConnectTimeMillis();
            } catch (Throwable ignored) {
            }
            if (st == android.telecom.Call.STATE_RINGING) {
                a.base = 0;
                a.text = L.t("Gelen arama");
                a.btns.add(new Act.Btn("Reddet", null, null, 0xFFE5483D));
                a.btns.add(new Act.Btn("Cevapla", null, null, 0xFF2FB862));
                if (old == null || old.base != 0) expandedKey = key; // gelen aramada ada kendiliğinden açılır
            } else {
                boolean wasRinging = old != null && old.base == 0;
                a.base = st == android.telecom.Call.STATE_ACTIVE || st == android.telecom.Call.STATE_HOLDING ? (ct > 0 ? ct : System.currentTimeMillis()) : 0;
                a.text = st == android.telecom.Call.STATE_HOLDING ? L.t("Beklemede") : a.base > 0 ? L.t("Arama sürüyor") : L.t("Aranıyor…");
                a.btns.add(new Act.Btn("Kapat", null, null, 0xFFE5483D));
                if (wasRinging && key.equals(expandedKey)) expandedKey = null; // cevaplanınca kameraya küçülür
                if (wasRinging) a.since = SystemClock.uptimeMillis();
            }
            live.put(key, a);
            tcCache.clear();
            tcCache.add(a);
            scheduleIntro();
        } else {
            if (expandedKey != null && expandedKey.startsWith("tc:")) expandedKey = null;
            tcCache.clear();
        }
        refresh();
    }

    private final List<Act> tcCache = new ArrayList<>();

    /** Kendi aramalarımızda düğmeler: cevapla, reddet, kapat, sessiz, hoparlör */
    private boolean telecomAction(Act a, String what) {
        if (a == null || !(a.tc instanceof android.telecom.Call)) return false;
        android.telecom.Call c = (android.telecom.Call) a.tc;
        try {
            switch (what) {
                case "answer":
                    c.answer(0);
                    break;
                case "reject":
                    if (c.getState() == android.telecom.Call.STATE_RINGING) c.reject(false, null);
                    else c.disconnect();
                    break;
                case "end":
                    c.disconnect();
                    break;
                case "mute":
                    CallService.setMute(!CallService.muted());
                    break;
                case "speaker":
                    CallService.toggleSpeaker();
                    break;
                default:
                    return false;
            }
        } catch (Throwable ignored) {
        }
        refresh();
        return true;
    }

    /** Ses kartı için şu anki müzik sesi */
    Act volumeAct() {
        Act a = new Act(Act.VOLUME);
        a.icon = Icons.VOLUME;
        a.key = "volume";
        a.color = Prefs.i(app, Prefs.ACCENT);
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        int max = am != null ? am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) : 0;
        a.progress = max > 0 ? am.getStreamVolume(AudioManager.STREAM_MUSIC) / (float) max : 0;
        return a;
    }

    // ---------------------------------------------------------------- sistem olayları

    private void reg(BroadcastReceiver r, IntentFilter f) {
        try {
            // API 33+: dışa açık bayrağı
            app.getClass().getMethod("registerReceiver", BroadcastReceiver.class, IntentFilter.class, int.class)
                    .invoke(app, r, f, 2);
        } catch (Throwable t) {
            try {
                app.registerReceiver(r, f);
            } catch (Throwable ignored) {
            }
        }
    }

    private void registerSystem() {
        reg(new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                onBattery(i, isInitialStickyBroadcast());
            }
        }, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));

        try {
            NotificationManager nm0 = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
            lastFilter = nm0.getCurrentInterruptionFilter();
        } catch (Throwable ignored) {
        }
        reg(new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                onInterruptionFilter();
            }
        }, new IntentFilter(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED));

        reg(new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                if (isInitialStickyBroadcast()) return;
                if (!Prefs.b(app, Prefs.F_RINGER)) return;
                int m = i.getIntExtra(AudioManager.EXTRA_RINGER_MODE, -1);
                Act a = ringerAct(m);
                if (temp != null && temp.type == Act.RINGER && temp.key.equals(expandedKey)) {
                    // büyük kart açıkken: yerinde güncelle
                    temp.icon = a.icon;
                    temp.side = a.side;
                    temp.color = a.color;
                    temp.mode = a.mode;
                    temp.until = SystemClock.uptimeMillis() + 6000;
                    refresh();
                    return;
                }
                showRinger(a);
            }
        }, new IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION));

        IntentFilter sf = new IntentFilter();
        sf.addAction(Intent.ACTION_SCREEN_ON);
        sf.addAction(Intent.ACTION_SCREEN_OFF);
        sf.addAction(Intent.ACTION_USER_PRESENT);
        reg(new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                String a = i.getAction();
                if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                    screenOn = false;
                    shadeOpen = false;
                    expandedKey = null;
                    if (temp != null && temp.type != Act.NOTIF) temp = null;
                } else if (Intent.ACTION_SCREEN_ON.equals(a)) {
                    screenOn = true;
                    startMicPoll();
                    dailyUpdateCheck();
                } else if (Intent.ACTION_USER_PRESENT.equals(a)) {
                    screenOn = true;
                    if (Prefs.b(app, Prefs.F_UNLOCK)) {
                        Act u = new Act(Act.UNLOCK);
                        u.icon = Icons.LOCK;
                        u.color = 0xFFFFFFFF;
                        showTemp(u, 1300);
                    }
                }
                for (IslandView v : views) v.setActive(screenOn);
                if (window != null) window.applyVisibility();
                refresh();
            }
        }, sf);

        reg(new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                if (!Prefs.b(app, Prefs.F_VOLUME)) return;
                int stream = i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1);
                if (stream != AudioManager.STREAM_MUSIC && stream != AudioManager.STREAM_RING) return;
                int v = i.getIntExtra("android.media.EXTRA_VOLUME_STREAM_VALUE", 0);
                AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
                int max = am != null ? am.getStreamMaxVolume(stream) : 15;
                Act a = new Act(Act.VOLUME);
                a.icon = Icons.VOLUME;
                a.progress = max > 0 ? v / (float) max : 0;
                a.color = Prefs.i(app, Prefs.ACCENT);
                a.key = "volume";
                if (temp != null && temp.type == Act.VOLUME) {
                    temp.progress = a.progress;
                    temp.until = SystemClock.uptimeMillis() + 1500;
                    refresh();
                } else {
                    showTemp(a, 1500);
                }
            }
        }, new IntentFilter("android.media.VOLUME_CHANGED_ACTION"));

        try {
            AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
            final long readyAt = SystemClock.uptimeMillis() + 2000;
            am.registerAudioDeviceCallback(new AudioDeviceCallback() {
                @Override
                public void onAudioDevicesAdded(AudioDeviceInfo[] d) {
                    audioDevices(d, true, readyAt);
                }

                @Override
                public void onAudioDevicesRemoved(AudioDeviceInfo[] d) {
                    audioDevices(d, false, readyAt);
                }
            }, h);
        } catch (Throwable ignored) {
        }
    }

    Act ringerAct(int m) {
        Act a = new Act(Act.RINGER);
        a.mode = m;
        a.title = L.t("Zil modu");
        if (m == AudioManager.RINGER_MODE_SILENT) {
            a.icon = Icons.BELL_OFF;
            a.side = L.t("Sessiz");
            a.color = 0xFFFF5A4E;
        } else if (m == AudioManager.RINGER_MODE_VIBRATE) {
            a.icon = Icons.VIBRATE;
            a.side = L.t("Titreşim");
            a.color = 0xFFFFB443;
        } else {
            a.icon = Icons.BELL;
            a.side = L.t("Zil açık");
            a.color = 0xFFFFFFFF;
        }
        return a;
    }

    private void audioDevices(AudioDeviceInfo[] ds, boolean added, long readyAt) {
        if (SystemClock.uptimeMillis() < readyAt || !Prefs.b(app, Prefs.F_AUDIO)) return;
        for (AudioDeviceInfo d : ds) {
            if (!d.isSink()) continue;
            int t = d.getType();
            boolean bt = t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == 26 || t == 27;
            boolean wired = t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == 22;
            if (!bt && !wired) continue;
            Act a = new Act(Act.AUDIO);
            a.icon = bt ? Icons.BLUETOOTH : Icons.HEADPHONES;
            CharSequence n = d.getProductName();
            String name = n == null ? "" : n.toString().trim();
            if (name.isEmpty() || name.equalsIgnoreCase(android.os.Build.MODEL)) name = bt ? "Bluetooth" : L.t("Kulaklık");
            a.title = name;
            a.side = added ? L.t("Bağlandı") : L.t("Ayrıldı");
            a.color = added ? 0xFF5BE38C : 0xFFB0B0B8;
            showTemp(a, 2200);
            return;
        }
    }

    private void onBattery(Intent i, boolean initial) {
        int lv = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int pct = sc > 0 && lv >= 0 ? Math.round(lv * 100f / sc) : -1;
        int pl = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        temperature = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
        int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        int oldLevel = level, oldPl = plugged;
        level = pct;
        plugged = pl;
        boolean nowFull = status == BatteryManager.BATTERY_STATUS_FULL || pct >= 100;
        detectSuperFast(i, pl);
        if (!initial && oldPl >= 0) {
            if (oldPl == 0 && pl > 0 && Prefs.b(app, Prefs.F_CHARGE)) {
                Act a = chargeAct(true);
                a.key = "chargeIn";
                showTemp(a, Prefs.i(app, Prefs.CHARGE_SEC) * 1000L);
                chargeFeedback();
            } else if (oldPl > 0 && pl == 0 && Prefs.b(app, Prefs.F_CHARGE) && temp != null && "chargeIn".equals(temp.key)) {
                dismissTemp();
            }
            int at = Prefs.i(app, Prefs.LOWBAT_AT);
            if (pl == 0 && Prefs.b(app, Prefs.F_LOWBAT) && oldLevel > pct && (pct == at || (pct == 10 && at > 10) || (pct == 5 && at > 5))) {
                showLowBat(pct);
            }
            if (pl > 0 && nowFull && !full && Prefs.b(app, Prefs.F_CHARGE)) {
                Act a = chargeAct(true);
                a.key = "chargeFull";
                a.title = L.t("Şarj doldu");
                showTemp(a, 2600);
            }
        }
        // şarja takılınca, pil eşiğin üstüne çıkınca ya da düşük güç modu açılınca halka kalkar
        if (live.containsKey("lowring") && (pl > 0 || pct > Prefs.i(app, Prefs.LOWBAT_AT) || powerSave())) clearLowRing();
        else if (live.containsKey("lowring") && pct > 0) live.get("lowring").side = "%" + pct;
        full = nowFull;
        updateCharge();
        refresh();
    }

    private Act chargeAct(boolean big) {
        Act a = new Act(Act.CHARGE);
        a.icon = Icons.BOLT;
        a.color = Prefs.i(app, Prefs.CHARGE_COLOR);
        a.progress = level / 100f;
        a.side = "%" + Math.max(0, level);
        a.title = full ? L.t("Şarj doldu") : L.t("Şarj oluyor");
        String src = plugged == BatteryManager.BATTERY_PLUGGED_AC ? L.t("Adaptör")
                : plugged == BatteryManager.BATTERY_PLUGGED_USB ? "USB"
                : plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS ? L.t("Kablosuz") : L.t("Kablo");
        if (superFast()) src = L.t("Süper hızlı şarj");
        a.text = src + (temperature > 0 ? " · " + (temperature / 10) + "°C" : "");
        if (Prefs.b(app, Prefs.CHARGE_ETA) && !full) {
            try {
                BatteryManager bm = (BatteryManager) app.getSystemService(Context.BATTERY_SERVICE);
                long ms = (Long) bm.getClass().getMethod("computeChargeTimeRemaining").invoke(bm);
                if (ms > 0) {
                    long min = Math.max(1, ms / 60000);
                    a.text += " · " + String.format(L.t("%s içinde dolar"), min >= 60 ? (min / 60) + L.t(" sa ") + (min % 60) + L.t(" dk") : min + L.t(" dk"));
                }
            } catch (Throwable ignored) {
            }
        }
        a.priority = 10;
        a.key = big ? "chargeBig" : "charge";
        a.playing = big;
        return a;
    }

    private void chargeFeedback() {
        if (Prefs.b(app, Prefs.CHARGE_VIBE)) {
            try {
                android.os.Vibrator v = (android.os.Vibrator) app.getSystemService(Context.VIBRATOR_SERVICE);
                if (v != null) v.vibrate(new long[]{0, 35, 70, 35}, -1);
            } catch (Throwable ignored) {
            }
        }
        if (Prefs.b(app, Prefs.CHARGE_SOUND)) {
            try {
                android.media.Ringtone rt = android.media.RingtoneManager.getRingtone(app,
                        android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION));
                if (rt != null) rt.play();
            } catch (Throwable ignored) {
            }
        }
    }

    private void updateCharge() {
        if (plugged > 0 && Prefs.b(app, Prefs.F_CHARGE) && Prefs.b(app, Prefs.F_CHARGE_STAY)) {
            if (charge == null) {
                charge = chargeAct(false);
                charge.key = "chargeStay"; // anahtarsız etkinlik basılı tutunca açılamıyordu
            }
            Act n = chargeAct(false);
            charge.progress = n.progress;
            charge.side = n.side;
            charge.title = n.title;
            charge.text = n.text;
            charge.color = n.color;
        } else {
            charge = null;
        }
    }

    int level() {
        return level;
    }

    // ---------------------------------------------------------------- süper hızlı şarj

    private boolean superFast;
    private long demoSuperFastUntil;

    /** Süper hızlı şarj (yaklaşık 20 W ve üstü) */
    boolean superFast() {
        return superFast || SystemClock.uptimeMillis() < demoSuperFastUntil;
    }

    void demoSuperFast() {
        demoSuperFastUntil = SystemClock.uptimeMillis() + 12000;
        updateCharge();
        demo(Act.CHARGE);
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                updateCharge();
                refresh();
            }
        }, 12100);
    }

    // ölçüm bilgileri (Şarj sayfasında gösterilir)
    private float diagW, diagV, diagA, diagMaxW, diagPeakW;
    private String diagExtras = "";
    private boolean sfPolling;

    /** Şarj sayfası için: ölçülen güç, gerilim, akım ve telefonun ek şarj bilgileri */
    String chargeDiag() {
        if (plugged <= 0) return L.t("Şarjda değil.");
        StringBuilder b = new StringBuilder();
        b.append(String.format(java.util.Locale.US, L.t("Şu an: %.1f W (%.2f V x %.2f A), en yüksek: %.1f W"), diagW, diagV, diagA, diagPeakW));
        if (diagMaxW > 0) b.append(String.format(java.util.Locale.US, L.t("\nŞarj cihazı en fazla: %.1f W"), diagMaxW));
        b.append(L.t("\nSüper hızlı: ")).append(superFast ? "evet" : L.t("hayır")).append(L.t(" (sınır ")).append(Prefs.i(app, Prefs.SF_W)).append(" W)");
        if (!diagExtras.isEmpty()) b.append(L.t("\nEk bilgiler: ")).append(diagExtras);
        return b.toString();
    }

    private static final java.util.Set<String> STD_BAT = new java.util.HashSet<>(java.util.Arrays.asList(
            "status", "health", "present", "level", "scale", "icon-small", "plugged", "voltage", "temperature",
            "technology", "invalid_charger", "max_charging_current", "max_charging_voltage", "charge_counter",
            "seq", "android.os.extra.CYCLE_COUNT", "android.os.extra.CHARGING_STATUS", "battery_low"));

    /** Şarj sırasında her birkaç saniyede bir ölç: takınca hızlı şarjın devreye girmesi birkaç saniye sürer */
    private final Runnable sfPoll = new Runnable() {
        @Override
        public void run() {
            h.removeCallbacks(this);
            if (plugged <= 0) {
                sfPolling = false;
                return;
            }
            try {
                Intent bi = app.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                if (bi != null) measure(bi);
            } catch (Throwable ignored) {
            }
            h.postDelayed(this, 3000);
        }
    };

    private void detectSuperFast(Intent i, int pl) {
        if (pl == 0) {
            boolean was = superFast;
            superFast = false;
            diagPeakW = 0;
            diagMaxW = 0;
            diagExtras = "";
            h.removeCallbacks(sfPoll);
            sfPolling = false;
            if (was) onSuperFastChanged();
            return;
        }
        measure(i);
        if (!sfPolling) {
            sfPolling = true;
            h.postDelayed(sfPoll, 2000);
        }
    }

    /**
     * Süper hızlı şarj: Samsung'un ek bilgilerinde "super" geçen bir işaret, şarj cihazının bildirdiği en yüksek güç
     * ya da ölçülen güç (akım x gerilim) sınırı geçerse. Şarjdan çıkana kadar öyle kalır.
     */
    private void measure(Intent i) {
        boolean flag = false;
        StringBuilder ex = new StringBuilder();
        try {
            Bundle b = i.getExtras();
            if (b != null) {
                int n = 0;
                for (String k : b.keySet()) {
                    if (STD_BAT.contains(k)) continue;
                    Object v = b.get(k);
                    if (v == null || v instanceof Bundle || v instanceof android.os.Parcelable) continue;
                    if (n++ < 10) ex.append(ex.length() > 0 ? ", " : "").append(k).append('=').append(v);
                    String lk = k.toLowerCase(java.util.Locale.US);
                    if ((lk.contains("super") || lk.contains("sfc")) && (Boolean.TRUE.equals(v) || (v instanceof Integer && (Integer) v > 0))) flag = true;
                }
            }
        } catch (Throwable ignored) {
        }
        diagExtras = ex.toString();
        try {
            long mc = i.getIntExtra("max_charging_current", 0);   // mikroamper
            long mv = i.getIntExtra("max_charging_voltage", 0);   // mikrovolt
            if (mc > 0 && mv > 0) diagMaxW = (mc / 1e6f) * (mv / 1e6f);
        } catch (Throwable ignored) {
        }
        try {
            BatteryManager bm = (BatteryManager) app.getSystemService(Context.BATTERY_SERVICE);
            long cur = Math.abs((long) bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW));
            if (cur == Long.MIN_VALUE || cur > 50_000_000L) cur = 0;
            float amps = cur < 20000 ? cur / 1000f : cur / 1e6f;   // bazı telefonlar (Samsung) miliamper verir
            int mvNow = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
            float volts = mvNow > 1000 ? mvNow / 1000f : mvNow;     // milivolt ya da volt
            diagA = amps;
            diagV = volts;
            diagW = amps * volts;
            diagPeakW = Math.max(diagPeakW, diagW);
        } catch (Throwable ignored) {
        }
        int thr = Prefs.i(app, Prefs.SF_W);
        boolean sf = flag || (diagMaxW >= thr + 3) || diagPeakW * 1.1f >= thr;
        if (sf && !superFast) {
            superFast = true;
            onSuperFastChanged();
        }
    }

    private void onSuperFastChanged() {
        updateCharge();
        if (temp != null && temp.type == Act.CHARGE) {
            Act n = chargeAct(true);
            temp.text = n.text;
        }
        refresh();
    }

    boolean charging() {
        return plugged > 0;
    }

    // ---------------------------------------------------------------- bildirimler

    void listenerConnected(NotificationListenerService s) {
        notifService = s;
        listener = new ComponentName(s, NotifService.class);
        try {
            StatusBarNotification[] all = s.getActiveNotifications();
            if (all != null) for (StatusBarNotification sbn : all) posted(sbn, true);
        } catch (Throwable ignored) {
        }
        startMedia();
        refresh();
    }

    void listenerDisconnected(NotificationListenerService s) {
        if (notifService == s) notifService = null;
        live.clear();
        stopMedia();
        refresh();
    }

    boolean listenerOn() {
        return notifService != null;
    }

    void posted(StatusBarNotification sbn, boolean initial) {
        String pkg = sbn.getPackageName();
        if (app.getPackageName().equals(pkg)) return;
        if (Prefs.ignored(app).contains(pkg)) return;
        Notification n = sbn.getNotification();
        if (n == null) return;
        Bundle ex = n.extras;
        if (ex == null) ex = new Bundle();
        if (ex.containsKey(Notification.EXTRA_MEDIA_SESSION)) { // müzik: oturumu bildirimden de yakala
            mediaFromNotification(ex, sbn.getKey());
            return;
        }
        if (isModePkg(pkg) && Prefs.b(app, Prefs.F_MODE)) { // Samsung Modlar ve Rutinler
            String mk = sbn.getKey();
            String mt = str(ex.getCharSequence(Notification.EXTRA_TITLE));
            String mx = str(ex.getCharSequence(Notification.EXTRA_TEXT));
            String sig = mt + "|" + mx;
            if (!initial && !sig.equals(modeSeen.get(mk))) {
                Drawable ic = largeIcon(n);
                if (ic == null) ic = smallIcon(n, pkg);
                showMode(mt.isEmpty() ? (mx.isEmpty() ? L.t("Mod") : mx) : mt, ic);
            }
            modeSeen.put(mk, sig);
            return;
        }
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        String key = sbn.getKey();
        String title = str(ex.getCharSequence(Notification.EXTRA_TITLE));
        String text = str(ex.getCharSequence(Notification.EXTRA_TEXT));
        if (text.isEmpty()) text = str(ex.getCharSequence(Notification.EXTRA_BIG_TEXT));
        if (text.isEmpty() && n.tickerText != null) text = n.tickerText.toString();
        boolean ongoing = (n.flags & Notification.FLAG_ONGOING_EVENT) != 0 || (n.flags & Notification.FLAG_FOREGROUND_SERVICE) != 0;
        boolean chrono = ex.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false);
        int pmax = ex.getInt(Notification.EXTRA_PROGRESS_MAX, 0);
        boolean pind = ex.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false);
        int color = n.color != 0 && n.color != Notification.COLOR_DEFAULT ? (n.color | 0xFF000000) : 0;

        boolean ringing = ex.get("android.answerIntent") instanceof PendingIntent;
        boolean callStyle = ringing || ex.get("android.hangUpIntent") instanceof PendingIntent;
        boolean clockLike = Notification.CATEGORY_ALARM.equals(n.category) || "stopwatch".equals(n.category)
                || "timer".equals(n.category) || pkg.contains("clock") || pkg.contains("timer") || pkg.contains("alarm");
        boolean voip = chrono && ongoing && !clockLike && !callStyle && !Notification.CATEGORY_CALL.equals(n.category);
        // "Microphone on" gibi süren mikrofon bildirimi (ör. Claude sesli görüşme): mikrofon halkasına bağlanır
        String tl = (title + " " + text).toLowerCase(new java.util.Locale("tr"));
        boolean micNote = ongoing && !clockLike && !callStyle && (tl.contains("microphone on") || tl.contains("mic on")
                || tl.contains("mikrofon açık") || tl.contains("mikrofon kullanımda") || tl.contains("listening") || tl.contains("dinliyor"));
        if (micNote) voip = true;
        if (ongoing && isGeminiPkg(pkg) && Prefs.b(app, Prefs.F_GEMINI) && Prefs.b(app, Prefs.GEM_LIVE)) {
            String gl = (title + " " + text).toLowerCase(new java.util.Locale("tr"));
            if (gl.contains("live") || gl.contains("canlı") || micNote) {
                // Gemini Live: adada Gemini halkası; ekran paylaşımı yazısı
                Act a = liveAct(key, Act.GEMINI, sbn, title, text);
                a.geminiLive = true;
                startCamWatch();
                a.screenShare = gl.contains("paylaş") || gl.contains("shar") || gl.contains("ekran") || gl.contains("screen");
                a.icon = Icons.MIC;
                a.color = 0xFF4285F4;
                a.priority = 39;
                live.remove("geminiOverlay");
                live.put(key, a);
                refresh();
                return;
            }
        }
        if (ongoing && !isGeminiPkg(pkg) && Prefs.b(app, Prefs.F_SHARE) && isScreenShare(pkg, tl)) {
            // ekran paylaşımı / kaydı: bordo halka, sağda uygulamanın logosu
            boolean fresh = live.get(key) == null || live.get(key).type != Act.SHARE;
            Act a = liveAct(key, Act.SHARE, sbn, title, text);
            a.icon = Icons.SIZE;
            a.color = Prefs.i(app, Prefs.SHARE_COLOR);
            a.priority = 39;
            if (chrono && n.when > 0) a.base = n.when;
            live.put(key, a);
            if (fresh) scheduleShareBump(a);
            refresh();
            return;
        }
        if ((Notification.CATEGORY_CALL.equals(n.category) || callStyle || voip) && (ongoing || ringing)) {
            Act a = liveAct(key, Act.CALL, sbn, title, text);
            a.voip = voip;
            a.micNote = micNote;
            a.appMuted = appMuteState(n);
            if (micNote && !micActive) { // bildirim varsa mikrofon kullanımda say
                micActive = true;
                micOffPolls = 0;
            }
            a.bigIcon = callPhoto(n);
            a.icon = Icons.PHONE;
            a.color = 0xFF5BE38C;
            a.base = ringing ? 0 : (chrono || n.when > 0 ? n.when : 0);
            if (ringing) {
                a.text = a.text.isEmpty() ? L.t("Gelen arama") : a.text;
                expandedKey = key; // gelen aramada kart kendiliğinden açılır
            }
            a.priority = 40;
            live.put(key, a);
            scheduleIntro();
            refresh();
            return;
        }
        if (ongoing && (isNavPkg(pkg) || "navigation".equals(n.category))) {
            // navigasyon: sıradaki dönüş ve mesafe (dönüş oku bildirimin büyük simgesinden)
            Act a = liveAct(key, Act.NAV, sbn, title, text);
            a.bigIcon = largeIcon(n);
            a.icon = Icons.NAV;
            a.color = 0xFF4C8DFF;
            a.side = navDistance(title, text);
            String sub = str(ex.getCharSequence(Notification.EXTRA_SUB_TEXT));
            if (!sub.isEmpty()) a.text = a.text.isEmpty() ? sub : a.text + "\n" + sub;
            String big = str(ex.getCharSequence(Notification.EXTRA_BIG_TEXT));
            int tm = navTravel(title + " " + text + " " + sub + " " + big);
            if (tm < 0) tm = etaTravel(sub, text, big, title); // kelime yoksa: varış süresi ve kalan yoldan hız
            if (tm >= 0) a.travel = tm; // bulunamazsa önceki tarz kalır
            int tk = transitKind(title + " " + text + " " + sub + " " + big);
            if (tk >= 0) a.transitKind = tk;
            if (tk >= 0 && tm < 0) a.travel = 3; // araç adı geçtiyse toplu taşıma
            // hareket: mesafe ya da sıradaki dönüş değişince gidiyoruz; mesafeden hız tahmini
            long nowM = SystemClock.uptimeMillis();
            float mm = NavScene.meters(a.side);
            if (a.navMoveAt == 0) a.navMoveAt = nowM;
            if (mm >= 0 && a.navLastM >= 0 && mm != a.navLastM) {
                float dt = (nowM - a.navMoveAt) / 1000f;
                if (mm < a.navLastM && dt > 0.3f) {
                    float inst = Math.min(60f, (a.navLastM - mm) / dt);
                    a.navSpeed = a.navSpeed <= 0 ? inst : a.navSpeed * 0.6f + inst * 0.4f;
                }
                a.navMoveAt = nowM;
            } else if (a.navLastTitle != null && !a.navLastTitle.equals(a.title)) {
                a.navMoveAt = nowM;
            }
            if (mm >= 0) a.navLastM = mm;
            a.navLastTitle = a.title;
            if (!a.navAnswered && !a.navAsking && Prefs.i(app, Prefs.NAV_TRAVEL) == 5) askTravel(a);
            a.priority = 37; // navigasyon önde: müzik ve diğerlerinin önünde, aramaların arkasında
            live.put(key, a);
            refresh();
            return;
        }
        if (chrono && ongoing && clockLike) {
            Act a = liveAct(key, Act.TIMER, sbn, title, text);
            a.icon = Icons.TIMER;
            a.color = 0xFFFFA43A;
            a.base = n.when;
            a.countDown = ex.getBoolean("android.chronometerCountDown", false);
            a.priority = 30;
            live.put(key, a);
            refresh();
            return;
        }
        if ((pmax > 0 || pind) && ongoing) {
            Act a = liveAct(key, Act.PROGRESS, sbn, title, text);
            a.icon = Icons.DOWN;
            a.color = color != 0 && bright(color) ? color : Prefs.i(app, Prefs.ACCENT);
            a.progress = pind || pmax <= 0 ? -1 : ex.getInt(Notification.EXTRA_PROGRESS, 0) / (float) pmax;
            a.priority = 20;
            live.put(key, a);
            refresh();
            return;
        }
        if (live.remove(key) != null) refresh();
        if (initial) {
            sigs.put(key, title + "\n" + text);
            return;
        }
        if (!Prefs.b(app, Prefs.F_NOTIF)) return;
        if (ongoing && !Prefs.b(app, Prefs.F_ONGOING)) return;
        if (title.isEmpty() && text.isEmpty()) return;
        String sig = title + "\n" + text;
        if (sig.equals(sigs.get(key))) return;
        boolean seen = sigs.containsKey(key);
        sigs.put(key, sig);
        if (seen && (n.flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0) return;
        if (notifService != null) {
            try {
                NotificationListenerService.RankingMap rm = notifService.getCurrentRanking();
                NotificationListenerService.Ranking r = new NotificationListenerService.Ranking();
                if (rm != null && rm.getRanking(key, r) && !r.matchesInterruptionFilter()) return;
            } catch (Throwable ignored) {
            }
        }
        if (!screenOn) return;
        Act a = new Act(Act.NOTIF);
        a.key = key;
        a.pkg = pkg;
        a.appIcon = appIcon(pkg);
        a.bigIcon = largeIcon(n);
        a.intent = n.contentIntent;
        a.actions = n.actions;
        a.btns = buildBtns(n);
        a.color = color != 0 && bright(color) ? color : Prefs.i(app, Prefs.ACCENT);
        if (Prefs.b(app, Prefs.F_PRIVATE) && locked()) {
            a.title = appName(pkg);
            a.text = L.t("Yeni bildirim");
            a.bigIcon = null;
        } else {
            a.title = title.isEmpty() ? appName(pkg) : title;
            a.text = text;
        }
        a.side = appName(pkg);
        showTemp(a, Prefs.i(app, Prefs.NOTIF_SEC) * 1000L);
        if (!calibrating && Prefs.b(app, Prefs.F_HIDE_HEADSUP) && sbn.isClearable() && !ongoing
                && window != null && window.isShown()) {
            hideSystemPopup(sbn, a, title, text);
        }
    }

    /**
     * Sistemin kendi açılır bildirimini kapatır: önce sessiz bir kopyasını bildirim paneline koyar
     * (aynı dokunma ve yanıt düğmeleriyle), sonra aslını kaldırır. Kopya konamazsa hiçbir şey yapmaz.
     */
    private void hideSystemPopup(StatusBarNotification sbn, Act a, String title, String text) {
        if (notifService == null) return;
        android.app.NotificationManager nm = (android.app.NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        try {
            Object en = nm.getClass().getMethod("areNotificationsEnabled").invoke(nm);
            if (!(en instanceof Boolean) || !((Boolean) en)) return;
            ensureCopyChannel(nm);
            Notification n = sbn.getNotification();
            Notification.Builder b = (Notification.Builder) Notification.Builder.class
                    .getConstructor(Context.class, String.class).newInstance(app, COPY_CHANNEL);
            b.setSmallIcon(R.drawable.ic_stat);
            b.setContentTitle(title.isEmpty() ? appName(sbn.getPackageName()) : title);
            b.setContentText(text);
            b.setStyle(new Notification.BigTextStyle().bigText(text));
            b.setSubText(appName(sbn.getPackageName()));
            b.setWhen(n.when > 0 ? n.when : System.currentTimeMillis());
            b.setShowWhen(true);
            b.setAutoCancel(true);
            b.setOnlyAlertOnce(true);
            if (n.color != 0) b.setColor(n.color);
            Bitmap big = toBitmap(a.bigIcon != null ? a.bigIcon : a.appIcon);
            if (big != null) b.setLargeIcon(big);
            if (n.contentIntent != null) b.setContentIntent(n.contentIntent);
            if (n.actions != null) for (Notification.Action ac : n.actions) b.addAction(ac);
            b.setGroup("ada:" + sbn.getPackageName());
            Integer id = copies.get(sbn.getKey());
            if (id == null) {
                id = 1000 + (sbn.getKey().hashCode() & 0x3FFFFFFF) % 100000;
                copies.put(sbn.getKey(), id);
            }
            nm.notify(id, b.build());
            selfCancelled.add(sbn.getKey());
            notifService.cancelNotification(sbn.getKey());
        } catch (Throwable ignored) {
        }
    }

    private void ensureCopyChannel(android.app.NotificationManager nm) throws Exception {
        Class<?> cls = Class.forName("android.app.NotificationChannel");
        Object ch = cls.getConstructor(String.class, CharSequence.class, int.class)
                .newInstance(COPY_CHANNEL, L.t("Adada gösterilen bildirimler"), 2); // IMPORTANCE_LOW: sessiz, açılır balon yok
        nm.getClass().getMethod("createNotificationChannel", cls).invoke(nm, ch);
    }

    private void cancelCopy(String key) {
        Integer id = key == null ? null : copies.remove(key);
        if (id == null) return;
        android.app.NotificationManager nm = (android.app.NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(id);
    }

    private Bitmap toBitmap(Drawable dr) {
        if (dr == null) return null;
        try {
            if (dr instanceof android.graphics.drawable.BitmapDrawable) {
                Bitmap bm = ((android.graphics.drawable.BitmapDrawable) dr).getBitmap();
                if (bm != null) return bm;
            }
            int s = Math.round(64 * app.getResources().getDisplayMetrics().density);
            Bitmap bm = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(bm);
            dr.setBounds(0, 0, s, s);
            dr.draw(cv);
            return bm;
        } catch (Throwable t) {
            return null;
        }
    }

    void removed(StatusBarNotification sbn) {
        String key = sbn.getKey();
        final android.media.session.MediaSession.Token mt = mediaNotifs.remove(key);
        if (mt != null) {
            h.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (media != null && media.getSessionToken().equals(mt) && !isPlaying(media)) {
                        media.unregisterCallback(mediaCb);
                        media = null;
                        try {
                            if (msm != null && listener != null) pickMedia(msm.getActiveSessions(listener));
                        } catch (Throwable ignored) {
                        }
                        updateMedia();
                    }
                }
            }, 600);
        }
        if (selfCancelled.remove(key)) return; // sistem balonunu biz kapattık, adada kalsın
        sigs.remove(key);
        boolean ch = live.remove(key) != null;
        if (temp != null && key.equals(temp.key) && temp.type == Act.NOTIF) {
            temp = null;
            ch = true;
        }
        if (ch) refresh();
    }

    private Act liveAct(String key, int type, StatusBarNotification sbn, String title, String text) {
        Act a = live.get(key);
        if (a == null || a.type != type) {
            a = new Act(type);
            a.since = SystemClock.uptimeMillis();
            if (type == Act.PROGRESS) scheduleRingOnly();
        }
        Notification n = sbn.getNotification();
        a.key = key;
        a.pkg = sbn.getPackageName();
        if (a.appIcon == null) a.appIcon = appIcon(a.pkg);
        a.title = title.isEmpty() ? appName(a.pkg) : title;
        a.text = text;
        a.intent = n.contentIntent;
        a.actions = n.actions;
        a.btns = buildBtns(n);
        return a;
    }

    /** Bildirimin sunduğu tüm kontroller: arama düğmeleri (CallStyle) ve normal düğmeler */
    private List<Act.Btn> buildBtns(Notification n) {
        List<Act.Btn> l = new ArrayList<>();
        Bundle ex = n.extras;
        if (ex != null) {
            Object ans = ex.get("android.answerIntent"), dec = ex.get("android.declineIntent"), hang = ex.get("android.hangUpIntent");
            if (ans instanceof PendingIntent) l.add(new Act.Btn("Cevapla", (PendingIntent) ans, null, 0xFF2FB862));
            if (dec instanceof PendingIntent) l.add(new Act.Btn("Reddet", (PendingIntent) dec, null, 0xFFE5483D));
            if (hang instanceof PendingIntent) l.add(new Act.Btn("Kapat", (PendingIntent) hang, null, 0xFFE5483D));
        }
        if (n.actions != null) {
            for (Notification.Action a : n.actions) {
                if (a == null || a.title == null || a.actionIntent == null) continue;
                String t = a.title.toString().trim();
                boolean dup = false;
                for (Act.Btn b : l) if (b.label.equalsIgnoreCase(t) || b.pi.equals(a.actionIntent)) dup = true;
                if (dup) continue;
                String tl = t.toLowerCase(new java.util.Locale("tr"));
                int col = 0;
                if (tl.contains("cevap") || tl.contains("answer") || tl.contains("yanıtla") && a.getRemoteInputs() == null) col = 0xFF2FB862;
                if (tl.contains("reddet") || tl.contains("decline") || tl.contains("kapat") || tl.contains("bitir") || tl.contains("hang")
                        || tl.contains("iptal") || tl.contains("cancel") || tl.contains("sil") || tl.contains("delete")) col = 0xFFE5483D;
                l.add(new Act.Btn(t, a.actionIntent, a, col));
            }
        }
        return l;
    }

    // ---------------------------------------------------------------- medya

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override
                public void onActiveSessionsChanged(List<MediaController> list) {
                    pickMedia(list);
                }
            };

    private final MediaController.Callback mediaCb = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            updateMedia();
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            updateMedia();
        }

        @Override
        public void onSessionDestroyed() {
            if (media != null) media.unregisterCallback(this);
            media = null;
            mediaAct = null;
            if (msm != null && listener != null) {
                try {
                    pickMedia(msm.getActiveSessions(listener));
                } catch (Throwable ignored) {
                }
            }
            refresh();
        }
    };

    private void startMedia() {
        try {
            msm = (MediaSessionManager) app.getSystemService(Context.MEDIA_SESSION_SERVICE);
            msm.addOnActiveSessionsChangedListener(sessionsListener, listener, h);
            pickMedia(msm.getActiveSessions(listener));
        } catch (Throwable ignored) {
        }
    }

    private void stopMedia() {
        try {
            if (msm != null) msm.removeOnActiveSessionsChangedListener(sessionsListener);
        } catch (Throwable ignored) {
        }
        if (media != null) media.unregisterCallback(mediaCb);
        media = null;
        mediaAct = null;
    }

    private void pickMedia(List<MediaController> list) {
        MediaController best = null;
        if (list != null) {
            for (MediaController c : list) {
                PlaybackState st = c.getPlaybackState();
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING) {
                    best = c;
                    break;
                }
                if (best == null) best = c;
            }
        }
        if (media != null && best != null && media.getSessionToken().equals(best.getSessionToken())) {
            updateMedia();
            return;
        }
        if (media != null) media.unregisterCallback(mediaCb);
        media = best;
        if (media != null) media.registerCallback(mediaCb, h);
        updateMedia();
    }

    private final Runnable mediaTimeout = new Runnable() {
        @Override
        public void run() {
            updateMedia();
        }
    };

    private static boolean isPlaying(MediaController c) {
        PlaybackState st = c == null ? null : c.getPlaybackState();
        return st != null && (st.getState() == PlaybackState.STATE_PLAYING || st.getState() == PlaybackState.STATE_BUFFERING);
    }

    /** getActiveSessions çalışmasa da müzik bildirimindeki oturumdan kontrolcü kurar. */
    private void mediaFromNotification(Bundle ex, String key) {
        try {
            Object t = ex.getParcelable(Notification.EXTRA_MEDIA_SESSION);
            if (!(t instanceof android.media.session.MediaSession.Token)) return;
            android.media.session.MediaSession.Token tok = (android.media.session.MediaSession.Token) t;
            mediaNotifs.put(key, tok);
            if (media != null && media.getSessionToken().equals(tok)) {
                updateMedia();
                return;
            }
            MediaController c = new MediaController(app, tok);
            if (media == null || (!isPlaying(media) && isPlaying(c))) {
                if (media != null) media.unregisterCallback(mediaCb);
                media = c;
                media.registerCallback(mediaCb, h);
                updateMedia();
            }
        } catch (Throwable ignored) {
        }
    }

    /** Müzik ekranında gösterilen durum */
    String mediaStatus() {
        if (notifService == null) return L.t("Bildirim erişimi kapalı. Müziği görmek için gerekli: İzinler'den aç.");
        if (mediaAct != null && !demoMedia) return L.t("Şu an: ") + mediaAct.title + " · " + appName(mediaAct.pkg);
        if (media != null) return L.t("Müzik uygulaması bulundu (") + appName(media.getPackageName()) + L.t("), çalınca adada görünür.");
        return L.t("Şu an çalan müzik yok. Bir şarkı aç, adada görünür.");
    }

    private void updateMedia() {
        if (demoMedia) return;
        if (media == null) {
            mediaAct = null;
            refresh();
            return;
        }
        PlaybackState st = media.getPlaybackState();
        MediaMetadata md = media.getMetadata();
        int s = st == null ? PlaybackState.STATE_NONE : st.getState();
        boolean playing = s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_BUFFERING;
        boolean paused = s == PlaybackState.STATE_PAUSED;
        if (playing) mediaPausedAt = 0;
        else if (paused && mediaPausedAt == 0) mediaPausedAt = SystemClock.uptimeMillis();
        boolean show = md != null && (playing || (paused && SystemClock.uptimeMillis() - mediaPausedAt < 3 * 60 * 1000));
        if (!show) {
            if (mediaAct != null) {
                if (mediaAct.key.equals(expandedKey)) expandedKey = null;
                mediaAct = null;
                refresh();
            }
            return;
        }
        if (paused) {
            h.removeCallbacks(mediaTimeout);
            h.postDelayed(mediaTimeout, 3 * 60 * 1000 + 500);
        }
        Act a = mediaAct != null ? mediaAct : new Act(Act.MEDIA);
        a.key = "media";
        String mpkg = media.getPackageName();
        if (a.appIcon == null || !mpkg.equals(a.pkg)) a.appIcon = appIcon(mpkg);
        a.pkg = mpkg;
        String t = str(md.getText(MediaMetadata.METADATA_KEY_TITLE));
        String ar = str(md.getText(MediaMetadata.METADATA_KEY_ARTIST));
        if (ar.isEmpty()) ar = str(md.getText(MediaMetadata.METADATA_KEY_ALBUM_ARTIST));
        if (ar.isEmpty()) ar = appName(a.pkg);
        Bitmap art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (art == null) art = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (art == null) art = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        if (art != a.art) {
            a.art = art;
            a.color = art != null ? artColor(art) : Prefs.i(app, Prefs.ACCENT);
        }
        a.title = t.isEmpty() ? appName(a.pkg) : t;
        a.side = ar;
        a.playing = playing;
        a.durMs = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (st != null) {
            a.posMs = st.getPosition();
            a.posAt = st.getLastPositionUpdateTime() > 0 ? st.getLastPositionUpdateTime() : SystemClock.elapsedRealtime();
            a.speed = st.getPlaybackSpeed() == 0 ? 1 : st.getPlaybackSpeed();
        }
        a.intent = media.getSessionActivity();
        a.priority = playing ? 25 : 5;
        mediaAct = a;
        refresh();
    }

    // ---------------------------------------------------------------- demolar (ayarlar ekranı)

    void demo(int type) {
        Act a;
        switch (type) {
            case Act.NOTIF:
                a = new Act(Act.NOTIF);
                a.key = "demoNotif" + SystemClock.uptimeMillis();
                a.pkg = app.getPackageName();
                a.appIcon = appIcon(a.pkg);
                a.title = "Canlı Ada";
                a.text = L.t("Bu bir deneme bildirimi. Dokun: aç, basılı tut: büyük kart, yukarı kaydır: gizle, sola kaydır: sil.");
                a.side = "Canlı Ada";
                a.color = Prefs.i(app, Prefs.ACCENT);
                showTemp(a, Prefs.i(app, Prefs.NOTIF_SEC) * 1000L);
                break;
            case Act.CHARGE: {
                int old = level;
                if (level < 0) level = 76;
                a = chargeAct(true);
                a.key = "chargeIn";
                final Act ca = chargeAct(false); // takınca açılan afişten sonra küçük görünüm (kamera halkası)
                ca.key = "demoCharge";
                ca.priority = 35;
                level = old;
                live.put(ca.key, ca);
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (live.remove("demoCharge") != null) refresh();
                    }
                }, Prefs.i(app, Prefs.CHARGE_SEC) * 1000L + 9000);
                showTemp(a, Prefs.i(app, Prefs.CHARGE_SEC) * 1000L);
                chargeFeedback();
                break;
            }
            case Act.TIMER: {
                String k = "demoTimer";
                if (live.containsKey(k)) {
                    live.remove(k);
                    refresh();
                    break;
                }
                a = new Act(Act.TIMER);
                a.key = k;
                a.pkg = app.getPackageName();
                a.appIcon = appIcon(a.pkg);
                a.title = L.t("Deneme zamanlayıcı");
                a.text = L.t("1 dakika");
                a.icon = Icons.TIMER;
                a.color = 0xFFFFA43A;
                a.base = System.currentTimeMillis() + 60000;
                a.countDown = true;
                a.priority = 30;
                live.put(k, a);
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (live.remove("demoTimer") != null) refresh();
                    }
                }, 61000);
                refresh();
                break;
            }
            case Act.MEDIA:
                if (demoMedia) {
                    demoMedia = false;
                    mediaAct = null;
                    updateMedia();
                    refresh();
                    break;
                }
                if (mediaAct != null) { // gerçek müzik zaten adada
                    refresh();
                    break;
                }
                a = new Act(Act.MEDIA);
                a.key = "media";
                a.pkg = "demo";
                a.appIcon = appIcon(app.getPackageName());
                a.title = "Gece Yolu";
                a.side = L.t("Deneme Sanatçısı");
                a.color = 0xFFB46CFF;
                a.playing = true;
                a.durMs = 214000;
                a.posMs = 42000;
                a.posAt = SystemClock.elapsedRealtime();
                a.priority = 25;
                mediaAct = a;
                demoMedia = true;
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (demoMedia) {
                            demoMedia = false;
                            mediaAct = null;
                            updateMedia();
                            refresh();
                        }
                    }
                }, 30000);
                refresh();
                break;
            case Act.PROGRESS: {
                final String k = "demoProg";
                if (live.containsKey(k)) {
                    live.remove(k);
                    refresh();
                    break;
                }
                final Act pa = new Act(Act.PROGRESS);
                pa.key = k;
                pa.pkg = app.getPackageName();
                pa.appIcon = appIcon(pa.pkg);
                pa.title = L.t("Deneme indirmesi");
                pa.text = "dosya.zip";
                pa.icon = Icons.DOWN;
                pa.color = Prefs.i(app, Prefs.ACCENT);
                pa.progress = 0f;
                pa.priority = 20;
                pa.since = SystemClock.uptimeMillis();
                scheduleRingOnly();
                live.put(k, pa);
                h.post(new Runnable() {
                    @Override
                    public void run() {
                        if (live.get(k) != pa) return;
                        pa.progress += 0.02f;
                        if (pa.progress >= 1f) {
                            live.remove(k);
                            refresh();
                            return;
                        }
                        for (IslandView v : views) v.invalidate();
                        h.postDelayed(this, 150);
                    }
                });
                refresh();
                break;
            }
            case Act.RINGER: {
                AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
                showRinger(ringerAct(am != null ? am.getRingerMode() : AudioManager.RINGER_MODE_SILENT));
                break;
            }
            case Act.AUDIO:
                a = new Act(Act.AUDIO);
                a.icon = Icons.BLUETOOTH;
                a.title = L.t("Kulaklık");
                a.side = L.t("Bağlandı");
                a.color = 0xFF5BE38C;
                showTemp(a, 2200);
                break;
            case Act.UNLOCK:
                a = new Act(Act.UNLOCK);
                a.icon = Icons.LOCK;
                a.color = 0xFFFFFFFF;
                showTemp(a, 1300);
                break;
            case Act.LOWBAT:
                showLowBat(Math.min(Prefs.i(app, Prefs.LOWBAT_AT), level > 0 ? level : 20));
                break;
            case Act.VOLUME:
                a = new Act(Act.VOLUME);
                a.icon = Icons.VOLUME;
                a.key = "volume";
                a.color = Prefs.i(app, Prefs.ACCENT);
                a.progress = 0.6f;
                showTemp(a, 1800);
                break;
            case Act.INFO:
                showInfo();
                break;
            case Act.GEMINI: {
                final String k = "demoGemini";
                if (live.remove(k) != null) {
                    refresh();
                    break;
                }
                final Act ga = new Act(Act.GEMINI);
                ga.key = k;
                ga.pkg = app.getPackageName();
                ga.appIcon = appIcon(ga.pkg);
                ga.title = "Gemini Live";
                ga.geminiLive = true;
                ga.screenShare = false;
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (live.get(k) == ga) {
                            ga.liveCam = true; // denemede önce kamera açılır
                            refresh();
                        }
                    }
                }, 2500);
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (live.get(k) == ga) {
                            ga.screenShare = true; // denemede birkaç saniye sonra ekran paylaşımı da görünür
                            refresh();
                        }
                    }
                }, 5000);
                ga.icon = Icons.MIC;
                ga.color = 0xFF4285F4;
                ga.priority = 39;
                ga.since = SystemClock.uptimeMillis();
                live.put(k, ga);
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (live.get(k) == ga) {
                            live.remove(k);
                            refresh();
                        }
                    }
                }, 12000);
                refresh();
                break;
            }
            case Act.SHARE: {
                final String k = "demoShare";
                if (live.remove(k) != null) {
                    refresh();
                    break;
                }
                final Act sa = new Act(Act.SHARE);
                sa.key = k;
                sa.pkg = app.getPackageName();
                sa.appIcon = appIcon(sa.pkg);
                sa.title = L.t("Ekran paylaşılıyor");
                sa.text = L.t("Deneme");
                sa.icon = Icons.SIZE;
                sa.color = Prefs.i(app, Prefs.SHARE_COLOR);
                sa.priority = 39;
                sa.since = SystemClock.uptimeMillis();
                live.put(k, sa);
                scheduleShareBump(sa);
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (live.get(k) == sa) {
                            live.remove(k);
                            refresh();
                        }
                    }
                }, 9000);
                refresh();
                break;
            }
            case Act.NAV: {
                final String k = "demoNav";
                if (live.remove(k) != null) {
                    refresh();
                    break;
                }
                final Act na = new Act(Act.NAV);
                na.key = k;
                na.pkg = app.getPackageName();
                na.appIcon = appIcon(na.pkg);
                na.icon = Icons.NAV;
                na.color = 0xFF4C8DFF;
                na.title = L.t("300 m sonra sağa dön");
                na.text = L.t("Deneme Caddesi") + "\n" + L.t("12 dk · 4,5 km");
                na.side = "300 m";
                na.travel = demoTravel;
                na.priority = 37;
                na.since = SystemClock.uptimeMillis();
                live.put(k, na);
                if (Prefs.i(app, Prefs.NAV_TRAVEL) == 5) askTravel(na); // denemede de önce sorar
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (live.get(k) == na) {
                            live.remove(k);
                            refresh();
                        }
                    }
                }, 12000);
                refresh();
                break;
            }
            case Act.MODE: {
                lastModeAt = 0;
                Drawable ic = appIcon("com.samsung.android.app.routines");
                showMode(L.t("Uyku"), ic != null ? ic : appIcon(app.getPackageName()));
                break;
            }
            case Act.MIC: {
                final String k = "demoMic";
                if (live.remove(k) != null) {
                    refresh();
                    break;
                }
                a = new Act(Act.MIC);
                a.key = k;
                a.icon = Icons.MIC;
                a.color = 0xFFFF453A;
                a.title = L.t("Mikrofon kullanımda");
                a.text = L.t("Deneme: bir uygulama mikrofonu kullanıyor");
                a.since = SystemClock.uptimeMillis();
                a.priority = 38;
                live.put(k, a);
                scheduleIntro();
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (live.remove(k) != null) refresh();
                    }
                }, 12000);
                refresh();
                break;
            }
            case Act.CALL: {
                final String k = "demoCall";
                if (live.remove(k) != null) {
                    refresh();
                    break;
                }
                a = new Act(Act.CALL);
                a.key = k;
                a.pkg = app.getPackageName();
                a.appIcon = appIcon(a.pkg);
                a.icon = Icons.PHONE;
                a.color = 0xFF5BE38C;
                a.title = L.t("Deneme Kişi");
                a.text = L.t("Arama sürüyor");
                a.base = System.currentTimeMillis();
                a.since = SystemClock.uptimeMillis();
                a.priority = 40;
                live.put(k, a);
                scheduleIntro();
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (live.remove(k) != null) refresh();
                    }
                }, 20000);
                refresh();
                break;
            }
        }
    }

    /** Gelen arama genişliği değişince: deneme gelen arama açıksa yeniden çiz, değilse aç */
    void demoIncomingShow() {
        Act a = live.get("demoCall");
        if (a != null && a.base == 0) {
            expandedKey = a.key;
            refresh();
        } else {
            demoIncoming();
        }
    }

    /** Gelen arama denemesi: cevapla / reddet düğmeleriyle */
    void demoIncoming() {
        final String k = "demoCall";
        live.remove(k);
        Act a = new Act(Act.CALL);
        a.key = k;
        a.pkg = app.getPackageName();
        a.appIcon = appIcon(a.pkg);
        a.icon = Icons.PHONE;
        a.color = 0xFF5BE38C;
        a.title = L.t("Deneme Kişi");
        a.text = L.t("Gelen arama");
        a.base = 0;
        a.since = SystemClock.uptimeMillis();
        a.priority = 40;
        a.btns.add(new Act.Btn("Reddet", null, null, 0xFFE5483D));
        a.btns.add(new Act.Btn("Cevapla", null, null, 0xFF2FB862));
        live.put(k, a);
        expandedKey = k;
        refresh();
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (live.remove(k) != null) {
                    if (k.equals(expandedKey)) expandedKey = null;
                    refresh();
                }
            }
        }, 25000);
    }

    /** Ayar değişince o özelliği adada göster: süren deneme varsa kapatmaz, yeniden çizer */
    private int demoTravel;

    /** Navigasyon başında kart açılır ve yolculuk tarzı sorulur; cevap gelmezse tahminle devam edilir */
    private void askTravel(final Act a) {
        a.navAsking = true;
        expandedKey = a.key;
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (a.navAsking) {
                    a.navAsking = false;
                    a.navAnswered = true;
                    restartCollapseTimer();
                    refresh();
                }
            }
        }, 20000);
    }

    /** Navigasyon sayfasında bir yolculuk tarzının ayarları açılınca deneme o tarzla büyük kartta görünür */
    void demoNavMode(int m) {
        demoTravel = m;
        Act a = live.get("demoNav");
        if (a == null) {
            demo(Act.NAV);
            a = live.get("demoNav");
        }
        if (a == null) return;
        a.travel = m;
        a.navAsking = false;
        a.navAnswered = true;
        if (!"demoNav".equals(expandedKey)) longPress(a);
        refresh();
    }

    /** Bildirim yazısından yolculuk tarzı: -1 bilinmiyor */
    static int navTravel(String s) {
        s = s.toLowerCase(new java.util.Locale("tr"));
        if (has(s, "bisiklet", "bike", "cycl", "fahrrad", "bici", "vélo", " velo")) return 2;
        if (has(s, "otobüs", "metrobüs", "metro", "marmaray", "tramvay", "tren", "vapur", "feribot", "iskele", "dolmuş", "minibüs",
                "teleferik", "füniküler", "durak", "durağ", "aktarma", "istasyon", "peron", " hat ", " hattı", " hattına", "binin", " inin",
                " bus ", "bus ", "train", "tram", "subway", "transit", "board ", "boarding", "get off", "exit at", " stops", "station",
                "platform", " line ", " ride ", "ferry", "haltestelle", "bahn", "einsteigen", "aussteigen", "autobús", "parada", "andén",
                "arrêt", "gare", "métro", "quai")) return 3;
        if (has(s, "yürü", "yaya", "walk", "zu fuß", "gehen sie", "caminar", "camina", "a pie", "marche", "à pied", "marchez")) return 1;
        return -1;
    }

    private static final java.util.regex.Pattern P_MIN = java.util.regex.Pattern.compile(
            "(?:(\\d+)\\s?(?:sa|saat|h|hr|hrs|hour|hours|std\\.?|stunden?|horas?|heures?)\\.?\\s*)?(\\d+)\\s?(?:dk|dakika|min|mins|minutes?|minuten|minutos)\\b",
            java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern P_DIST = java.util.regex.Pattern.compile(
            "(\\d+(?:[.,]\\d+)?)\\s?(km|m|mi|ft|yd)\\b", java.util.regex.Pattern.CASE_INSENSITIVE);

    /** "13 dk · 1,1 km": kalan yol / kalan süre yürüme hızındaysa yürüyüş (1), yoksa -1 */
    static int etaTravel(String... parts) {
        for (String s : parts) {
            if (s == null || s.isEmpty()) continue;
            java.util.regex.Matcher mm = P_MIN.matcher(s);
            if (!mm.find()) continue;
            float min = Float.parseFloat(mm.group(2)) + (mm.group(1) != null ? Float.parseFloat(mm.group(1)) * 60f : 0f);
            java.util.regex.Matcher md = P_DIST.matcher(s);
            float m = -1;
            while (md.find()) m = NavScene.meters(md.group(1) + " " + md.group(2)); // süreyle aynı satırdaki son mesafe: kalan yol
            if (m < 80 || min < 2) continue;
            float v = m / (min * 60f);
            if (v < 2.4f) return 1; // saatte 8,6 km'den yavaş: yürüyüş
            return -1;
        }
        return -1;
    }

    /** Ekran paylaşımı / kaydı bildirimi (tr, en, de, es, fr) */
    static boolean isScreenShare(String pkg, String tl) {
        if ("com.samsung.android.app.smartcapture".equals(pkg) && (tl.contains("kayd") || tl.contains("record"))) return true;
        if ("com.samsung.android.smartmirroring".equals(pkg)) return true;
        return has(tl, "ekran paylaş", "ekranı paylaş", "ekranınız paylaş", "ekranınızı paylaş", "ekran kayd", "ekranı kayded", "ekran yansıt",
                "screen shar", "sharing your screen", "sharing screen", "screen record", "recording your screen", "recording screen",
                "you're presenting", "sunuyorsunuz",
                "bildschirm wird geteilt", "bildschirmfreigabe", "bildschirm teilen", "bildschirmaufnahme", "bildschirm wird aufgenommen",
                "compartiendo pantalla", "compartiendo tu pantalla", "compartir pantalla", "grabación de pantalla", "grabando la pantalla",
                "partage d'écran", "partage de l'écran", "partage de votre écran", "enregistrement de l'écran", "enregistrement d'écran");
    }

    /** Halka çizildikten sonra sağdaki çıkıntı açılır, ayarlanan süre kadar logo görünür, sonra kapanır */
    private void scheduleShareBump(final Act a) {
        final long open = Math.round(950 * 100f / Math.max(10, Prefs.i(app, Prefs.SPEED)));
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (live.get(a.key) != a) return;
                a.shareBump = true;
                refresh();
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        a.shareBump = false;
                        if (live.get(a.key) == a) refresh();
                    }
                }, Math.max(500, Prefs.i(app, Prefs.SHARE_SEC) * 1000L));
            }
        }, open);
    }

    /** Etkinlik hâlâ gösteriliyor mu (halka kapanış animasyonu için) */
    boolean stillShown(Act a) {
        return a != null && (live.get(a.key) == a || temp == a || charge == a || mediaAct == a);
    }

    /** Toplu taşıma aracı (tr, en, de, es, fr): -1 bilinmiyor */
    static int transitKind(String s) {
        s = " " + s.toLowerCase(new java.util.Locale("tr")) + " ";
        if (has(s, "vapur", "feribot", "iskele", "deniz otobüs", "ferry", "boat", "pier", "fähre", "schiff", "ferri", "barco", "bateau", "navette fluviale", "embarcadère")) return 5;
        if (has(s, "metrobüs", "metrobus", "brt")) return 1;
        if (has(s, "marmaray", "banliyö", "tren", "train", "rail", "s-bahn", "regionalbahn", "zug", "cercanías", "tren ", "ter ", "rer ", "intercity")) return 4;
        if (has(s, "tramvay", "tram", "straßenbahn", "tranvía", "tramway")) return 2;
        if (has(s, "metro", "subway", "underground", "u-bahn", "métro", " m1", " m2", " m3", " m4", " m5", " m6", " m7", " m8", " m9", " m10", " m11")) return 3;
        if (has(s, "otobüs", "dolmuş", "minibüs", " bus ", "bus ", "autobus", "autobús", "omnibus", " bus,", "coach")) return 0;
        return -1;
    }

    private static boolean has(String s, String... ws) {
        for (String w : ws) if (s.contains(w)) return true;
        return false;
    }

    void demoShow(int type) {
        boolean running = false;
        switch (type) {
            case Act.TIMER: running = live.containsKey("demoTimer"); break;
            case Act.GEMINI: running = live.containsKey("demoGemini"); break;
            case Act.NAV: running = live.containsKey("demoNav"); break;
            case Act.SHARE: running = live.containsKey("demoShare"); break;
            case Act.MEDIA: running = demoMedia || mediaAct != null; break;
            case Act.PROGRESS: running = live.containsKey("demoProg"); break;
            case Act.MIC: running = live.containsKey("demoMic"); break;
            case Act.CALL: running = live.containsKey("demoCall"); break;
            case Act.CHARGE: running = live.containsKey("demoCharge") || (temp != null && temp.type == Act.CHARGE); break;
            default: break;
        }
        if (running) refresh();
        else demo(type);
    }

    // ---------------------------------------------------------------- yardımcılar

    static String str(CharSequence s) {
        return s == null ? "" : s.toString().trim();
    }

    private final java.util.HashMap<String, Drawable> iconMemo = new java.util.HashMap<>();

    /** Uygulama simgesi: her seferinde yeni simge yüklemek (ve adada yeniden resme çevirmek) takılmaya yol açıyordu */
    Drawable appIcon(String pkg) {
        if (pkg == null) return null;
        Drawable dr = iconMemo.get(pkg);
        if (dr != null) return dr;
        try {
            dr = app.getPackageManager().getApplicationIcon(pkg);
            iconMemo.put(pkg, dr);
            return dr;
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    String appName(String pkg) {
        try {
            PackageManager pm = app.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Throwable e) {
            return pkg;
        }
    }

    private Drawable largeIcon(Notification n) {
        try {
            Icon ic = n.getLargeIcon();
            if (ic != null) return ic.loadDrawable(app);
        } catch (Throwable ignored) {
        }
        try {
            Object o = n.extras.get(Notification.EXTRA_LARGE_ICON);
            if (o instanceof Bitmap) return new android.graphics.drawable.BitmapDrawable(app.getResources(), (Bitmap) o);
        } catch (Throwable ignored) {
        }
        return null;
    }

    static boolean bright(int c) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        return hsv[2] > 0.45f;
    }

    /** Kapak resminden canlı bir renk çıkarır. */
    static int artColor(Bitmap b) {
        try {
            Bitmap s = Bitmap.createScaledBitmap(b, 16, 16, true);
            float bestScore = -1;
            int best = 0xFF4FC3FF;
            float[] hsv = new float[3];
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    int c = s.getPixel(x, y);
                    Color.colorToHSV(c, hsv);
                    float score = hsv[1] * 1.2f + hsv[2] * 0.8f - (hsv[2] < 0.25f ? 1 : 0);
                    if (score > bestScore) {
                        bestScore = score;
                        best = c;
                    }
                }
            }
            Color.colorToHSV(best, hsv);
            hsv[1] = Math.min(1f, hsv[1] * 1.1f);
            hsv[2] = Math.max(0.75f, hsv[2]);
            return Color.HSVToColor(hsv);
        } catch (Throwable t) {
            return 0xFF4FC3FF;
        }
    }
}
