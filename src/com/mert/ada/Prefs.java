package com.mert.ada;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

/** Tüm ayarlar ve varsayılan değerleri. */
final class Prefs {
    private Prefs() {}

    static final String FILE = "ada";

    // Boyut ve konum (dp)
    static final String W = "w", H = "h", RADIUS = "radius", Y = "y", X = "x";
    static final String ACTIVE_W = "activeW", EXPAND_W = "expandW", ACTIVE_H = "activeH", MEDIA_H = "mediaH";
    // Boşta görünüm: 0 normal, 1 küçük, 2 gizli
    static final String IDLE = "idle";
    // Renk ve stil
    static final String BG = "bg", ACCENT = "accent", GLOW = "glow", ART_COLOR = "artColor", OPACITY = "opacity";
    // Animasyon
    static final String SPEED = "speed", BOUNCE = "bounce", FX = "fx", HAPTIC = "haptic";
    // Süreler (sn)
    static final String NOTIF_SEC = "notifSec";
    // Özellikler
    static final String F_NOTIF = "fNotif", F_MEDIA = "fMedia", F_CHARGE = "fCharge", F_CHARGE_STAY = "fChargeStay",
            F_LOWBAT = "fLowBat", F_RINGER = "fRinger", F_TIMER = "fTimer", F_HIDE_FG = "fHideFg", F_NAV = "fNav", F_GEMINI = "fGemini", F_SHARE = "fShare", SHARE_SEC = "shareSec", SHARE_COLOR = "shareColor", GEM_STYLE = "gemStyle", GEM_SPEED = "gemSpeed", GEM_GLOW = "gemGlow", GEM_DRAWIN = "gemDrawIn", GEM_SHARE_TEXT = "gemShareText", GEM_OVERLAY = "gemOverlay", GEM_LIVE = "gemLive", GEM_TAP = "gemTap", GEM_OVER = "gemOver", NAV_PIN = "navPin", NAV_NOTIF = "navNotif", NAV_3D = "nav3d", NAV_CAR = "navCar", NAV_CAR_COLOR = "navCarColor", NAV_ENV = "navEnv", NAV_ROAD = "navRoad", NAV_ENV_G = "navEnvG", NAV_TRAVEL = "navTravel", NAV_TKIND = "navTKind", NAV_TCOL = "navTCol", F_CALL = "fCall", F_PROGRESS = "fProgress",
            F_AUDIO = "fAudio", F_UNLOCK = "fUnlock", F_VOLUME = "fVolume", F_IDLE_TAP = "fIdleTap",
            F_LOCK = "fLock", F_LANDSCAPE = "fLandscape", F_SWIPE_CLEAR = "fSwipeClear", F_ONGOING = "fOngoing",
            F_PRIVATE = "fPrivate", ENABLED = "enabled",
            F_HIDE_HEADSUP = "fHideHeadsUp", F_HIDE_SHADE = "fHideShade";
    static final String COVER = "cover", CHARGE_STYLE = "chargeStyle", CHARGE_COLOR = "chargeColor", CHARGE_PCT = "chargePct",
            CHARGE_ETA = "chargeEta", CHARGE_SEC = "chargeSec", CHARGE_VIBE = "chargeVibe", CHARGE_SOUND = "chargeSound",
            PROG_STYLE = "progStyle", PROG_MARGIN = "progMargin", PROG_COLOR = "progColor", PROG_HIDE = "progHide",
            F_MIC = "fMic", CALL_RING = "callRing", CALL_VIS = "callVis", UNLOCK_W = "unlockW", MUSIC_TINY = "musicTiny", VINYL = "vinyl", UPD_AUTO = "updAuto";
    // Şarjda kamera halkası (kendi ayarları)
    static final String M_ART = "mArt", M_PLAY = "mPlay", M_GAP = "mGap", C_PHOTO = "cPhoto", C_PHOTO_S = "cPhotoS", MIC_PULSE = "rp14";
    static final String EXPAND_H = "expandH", RINGER_CARD = "ringerCard", F_MODE = "fMode", SF_AUTO = "sfAuto", SF_COLOR = "sfColor", SF_W = "sfW", RING_ROUND = "ringRound", MEDIA_OPEN = "mediaOpen", CALL_SOLO = "callSolo", CALL_POP = "callPop", IN_W = "inCallW", IN_NEW = "inCallNew", F_CAM = "fCam", CAM_COLOR = "camCol", IN_H = "inCallH", CAM_SPIN = "camSpin", CAM_SEG = "camSeg", EDGE_SIDE = "edgeSide", EDGE_TOP = "edgeTop", RING_G = "ringGapAll", RING_WD = "ringWAll", CALL_SENS = "callSens", CALL_SPIN = "callSpin", IN_PULSE = "inPulse", IN_PULSE_SPD = "inPulseSpd", IN_SPIN = "inSpin";
    static final String SMALL_W = "smallW", SMALL_H = "smallH", LOWBAT_AT = "lowBatAt";
    static final String CRING = "cRing", CRING_COLOR = "cRingColor", CRING_W = "cRingW", CRING_GLOW = "cRingGlow", CRING_PCT = "cRingPct";
    static final String IGNORED = "ignored";
    // Kalibrasyondan gelen piksel ince ayarları
    static final String XPX = "xPx", YPX = "yPx", WPX = "wPx", HPX = "hPx", CUTOUT = "showCutout";

    static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static int i(Context c, String k) {
        SharedPreferences p = sp(c);
        // bütün halkalar tek boyut: ilk kez okunurken mikrofon halkasının (yoksa varsayılanın) ayarı alınır
        if (RING_G.equals(k) && !p.contains(k)) return i(c, "rg14");
        if (RING_WD.equals(k) && !p.contains(k)) return i(c, "rw14");
        if (k.startsWith("ew") && !p.contains(k)) return p.getInt(EXPAND_W, defInt(EXPAND_W)); // özellik kartı genişliği: yoksa genel
        if ((Y.equals(k) || X.equals(k)) && !p.contains(k)) {
            int[] a = autoPos(c, p.getInt(H, defInt(H)));
            return Y.equals(k) ? a[1] : a[0];
        }
        if (isTyped(k) && !p.contains(k)) return typedDef(c, k);
        if (CHARGE_STYLE.equals(k)) {
            int v = p.getInt(k, defInt(k));
            return v == 3 ? 0 : v; // eski "Kamera" stili artık ayrı ayar
        }
        return p.getInt(k, defInt(k));
    }

    /** Kamera deliğine göre otomatik x ve y (dp). Bulunamazsa durum çubuğunu ortalar. */
    static int[] autoPos(Context c, int hDp) {
        float d = c.getResources().getDisplayMetrics().density;
        try {
            android.view.WindowManager wm = (android.view.WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
            android.view.Display disp = wm.getDefaultDisplay();
            Object cut = android.view.Display.class.getMethod("getCutout").invoke(disp);
            if (cut != null) {
                android.graphics.Rect top = (android.graphics.Rect) cut.getClass().getMethod("getBoundingRectTop").invoke(cut);
                if (top != null && !top.isEmpty() && top.top < 200 * d) {
                    android.graphics.Point p = new android.graphics.Point();
                    disp.getRealSize(p);
                    int x = Math.round((top.centerX() - p.x / 2f) / d);
                    int y = Math.round(top.centerY() / d - hDp / 2f);
                    return new int[]{x, Math.max(0, y)};
                }
            }
        } catch (Throwable ignored) {
        }
        int id = c.getResources().getIdentifier("status_bar_height", "dimen", "android");
        float sb = id > 0 ? c.getResources().getDimensionPixelSize(id) / d : 28;
        return new int[]{0, Math.max(1, Math.round((sb - hDp) / 2f))};
    }

    /** Özelliğe özel ayar: iki harf + tür numarası (ör. rg3 = şarj halkasının kameraya uzaklığı) */
    static boolean isTyped(String k) {
        if (k.length() < 3 || k.length() > 4 || !Character.isDigit(k.charAt(2))) return false;
        String p = k.substring(0, 2);
        return p.equals("eh") || p.equals("er") || p.equals("eo") || p.equals("rg") || p.equals("rw")
                || p.equals("rc") || p.equals("ro") || p.equals("sw") || p.equals("sh") || p.equals("dt") || p.equals("xt");
    }

    private static int typedDef(Context c, String k) {
        String p = k.substring(0, 2);
        int t = Integer.parseInt(k.substring(2));
        switch (p) {
            case "eh": case "er": return 100;          // kart yüksekliği / köşe (%)
            case "sw": case "sh": return 100;          // özelliğin küçük hâlinin genişliği / yüksekliği (%)
            case "dt":                                 // görünme süresi (x0,1 sn)
                switch (t) {
                    case 4: return sp(c).getBoolean(RINGER_CARD, true) ? 30 : 18;
                    case 8: return 22;
                    case 9: return 13;
                    case 10: return 15;
                    case 11: return 25;
                    case 12: return 90;
                    case 15: return 40;
                    default: return 30;
                }
            case "xt": return t == 2 ? 120 : 80;       // açılan kartın açık kalma süresi (x0,1 sn)
            case "eo": return sp(c).getInt(OPACITY, defInt(OPACITY)); // kart saydamlığı: genel ayar
            case "rg": return 15;                      // halkanın kameraya uzaklığı (x0,1 dp)
            case "rw": return t == 3 ? sp(c).getInt(CRING_W, defInt(CRING_W)) : 28; // halka kalınlığı (x0,1 dp)
            case "rc": return t == 6 ? 0xFF34C759 : 0xFFFF453A;  // halka rengi (aramada senin tarafın)
            case "ro": return 0xFFFF453A;              // aramada karşı taraf
            default: return 0;
        }
    }

    /** Bir özelliğin ayarlarını varsayılana döndürür */
    static void reset(Context c, int type, String... extra) {
        SharedPreferences.Editor e = sp(c).edit();
        for (String p : new String[]{"ew", "eh", "er", "eo", "rg", "rw", "rc", "ro", "rp", "sw", "sh", "dt", "xt"}) e.remove(p + type);
        for (String k : extra) e.remove(k);
        e.apply();
    }

    static void clearPos(Context c) {
        sp(c).edit().remove(X).remove(Y).remove(XPX).remove(YPX).apply();
    }

    /** dp ayarı + piksel ince ayarı, piksel olarak */
    static float px(Context c, String dpKey, String pxKey) {
        float d = c.getResources().getDisplayMetrics().density;
        return i(c, dpKey) * d + sp(c).getInt(pxKey, 0);
    }

    /** Ekranın üst kenarındaki kamera deliği (gerçek ekran koordinatları), yoksa null */
    static android.graphics.Rect cutout(Context c) {
        try {
            android.view.WindowManager wm = (android.view.WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
            Object cut = android.view.Display.class.getMethod("getCutout").invoke(wm.getDefaultDisplay());
            if (cut == null) return null;
            android.graphics.Rect top = (android.graphics.Rect) cut.getClass().getMethod("getBoundingRectTop").invoke(cut);
            return top == null || top.isEmpty() ? null : top;
        } catch (Throwable t) {
            return null;
        }
    }

    static boolean b(Context c, String k) {
        return sp(c).getBoolean(k, defBool(k));
    }

    static void put(Context c, String k, int v) {
        sp(c).edit().putInt(k, v).apply();
    }

    static void put(Context c, String k, boolean v) {
        sp(c).edit().putBoolean(k, v).apply();
    }

    /** Navigasyonda yolculuk tarzına göre ayar anahtarı: araba eski anahtarları kullanır */
    static String navKey(String base, int mode) {
        return mode <= 0 ? base : base + mode;
    }

    static int defInt(String k) {
        if (k.startsWith(NAV_TCOL) && k.length() == NAV_TCOL.length() + 1) { // toplu taşıma araçlarının renkleri
            int[] def = {0xFFFFD23F, 0xFFE53935, 0xFF2E8BFF, 0xFFD0D4DC, 0xFFFFFFFF, 0xFFFFFFFF};
            int m = k.charAt(k.length() - 1) - '0';
            return m >= 0 && m < def.length ? def[m] : 0xFFFFD23F;
        }
        if (k.length() > 6 && k.startsWith("nav") && Character.isDigit(k.charAt(k.length() - 1))) {
            int m = k.charAt(k.length() - 1) - '0';
            String b = k.substring(0, k.length() - 1);
            if (NAV_CAR_COLOR.equals(b)) return m == 1 ? 0xFF2E8BFF : m == 2 ? 0xFF34C759 : 0xFFFFD23F;
            if (NAV_ROAD.equals(b)) return m == 1 ? 0xFF8A7A5E : m == 2 ? 0xFF7A3B32 : 0xFF3A3D46;
            if (NAV_ENV.equals(b)) return m == 1 ? 4 : m == 2 ? 1 : 3; // yürüyüş park, bisiklet gündüz, toplu taşıma şehir
            if (NAV_CAR.equals(b)) return 0;
        }
        switch (k) {
            case W: return 104;
            case H: return 32;
            case RADIUS: return 100;     // yarı yüksekliğin yüzdesi
            case Y: return 8;
            case X: return 0;
            case ACTIVE_W: return 190;
            case ACTIVE_H: return 42;    // etkinlikteki yükseklik
            case MEDIA_H: return 200;    // müzik kartı yüksekliği
            case EXPAND_W: return 94;    // ekran genişliğinin yüzdesi
            case IDLE: return 0;
            case BG: return 0xFF000000;
            case ACCENT: return 0xFF4FC3FF;
            case OPACITY: return 100;
            case SPEED: return 100;      // yüzde; büyük = hızlı
            case BOUNCE: return 50;      // yaylanma miktarı
            case NOTIF_SEC: return 4;
            case COVER: return 4;          // kamerayı örtme payı (dp)
            case CHARGE_STYLE: return 0;   // 0 pil, 1 halka, 2 dalga (kamera halkası artık ayrı ayar)
            case CRING_COLOR: return 0xFF34C759;
            case SF_COLOR: return 0xFF2E8BFF;     // süper hızlı şarj rengi
            case CAM_COLOR: return 0xFF2E8BFF;    // kamera kullanımda halkası: mavi
            case CALL_SPIN: return 40;            // aramada halkanın dönme hızı (derece / sn), 0 durur
            case CALL_SENS: return 100;           // aramada halkanın konuşmaya göre hareket hassaslığı (%)
            case EDGE_SIDE: return 4;             // ada ile ekranın yan kenarı arasında en az (dp)
            case EDGE_TOP: return 3;              // ada ile ekranın üst kenarı arasında en az (dp)
            case CAM_SEG: return 10;              // kamera + mikrofon halkasında her parçanın payı (%)
            case CAM_SPIN: return 90;             // kamera + mikrofon halkasının dönme hızı (derece / sn)
            case IN_PULSE: return 6;              // gelen aramada ada büyüyüp küçülür (%)
            case IN_PULSE_SPD: return 100;        // büyüyüp küçülme hızı (%)
            case IN_SPIN: return 120;             // gelen aramada halkanın dönme hızı (°/sn)
            case IN_H: return 100;                // gelen arama görünümünün yüksekliği (%)
            case IN_W: return 88;                 // gelen arama görünümünün genişliği (ekranın %)
            case SF_W: return 17;                 // bu güçten (W) sonrası süper hızlı sayılır
            case EXPAND_H: return 100;     // açılan kartların yüksekliği (%), genel
            case SMALL_W: return 100;      // kamera boyutundaki küçük adanın genişliği (%)
            case SMALL_H: return 100;      // ve yüksekliği (%)
            case GEM_SPEED: return 100;
            case SHARE_SEC: return 3;              // ekran paylaşımında logo kaç saniye kalır
            case SHARE_COLOR: return 0xFF800020;   // bordo
            case NAV_TRAVEL: return 0;  // 0 oto (varsayılan), 1-4 sabit tarz, 5 her navigasyonda önce sor
            case NAV_CAR_COLOR: return 0xFFE53935;
            case NAV_ROAD: return 0xFF3A3D46;
            case LOWBAT_AT: return 20;     // düşük pil uyarısı (%)
            case M_ART: case M_PLAY: case C_PHOTO_S: return 100; // müzik kapağı / oynat düğmesi / arayan fotoğrafı boyutu (%)
            case M_GAP: return 2;          // müzikte kamerayla düğmeler arası (dp)
            case CRING_W: return 28;       // halka kalınlığı, dp x10
            case CHARGE_COLOR: return 0xFF5BE38C;
            case CHARGE_SEC: return 3;
            case PROG_STYLE: return 0;     // 0 kamera halkası, 1 geniş ada
            case PROG_MARGIN: return 5;    // kameranın etrafındaki pay (dp)
            case PROG_COLOR: return 0xFF2E8BFF;
            case UNLOCK_W: return 26;      // kilit açılınca adanın aşağı uzaması (dp)
            case PROG_HIDE: return 3;      // sn sonra sadece halka kalır, 0 = hiç
            default: return 0;
        }
    }

    static boolean defBool(String k) {
        switch (k) {
            case F_VOLUME:
            case F_PRIVATE:
            case F_ONGOING:
            case F_LANDSCAPE:
            case CHARGE_SOUND:
            case CALL_VIS:
            case VINYL:
            case CALL_SOLO:                // aramada iki renkli halka varsayılan
                return false;
            default:
                return true;
        }
    }

    static Set<String> ignored(Context c) {
        return new HashSet<>(sp(c).getStringSet(IGNORED, new HashSet<String>()));
    }

    static void setIgnored(Context c, Set<String> s) {
        sp(c).edit().putStringSet(IGNORED, new HashSet<>(s)).apply();
    }
}
