package com.mert.ada;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Adanın kendisi: şekil, içerik, animasyon ve dokunma. */
final class IslandView extends View {
    static final int M_IDLE = 0, M_COMPACT = 1, M_BANNER = 2, M_EXPANDED = 3;

    interface Host {
        void requestSize(int halfW, int h, boolean touchable);

        int screenWidth();

        /** Parmak kalktı: dokunma sırasında ertelenen boyut değişikliği uygulanabilir */
        void touchEnded();
    }

    private final Hub hub;
    private final Host host;
    private final float d;

    // Ayarlar
    private float idleW, idleH, activeH, mediaH;
    private int radiusPct, activeW, expandPct, idleMode, bg, accent, opacity, speed, bounce;
    private boolean glow, artColor, fx, haptic;

    // Sahne
    private Hub.Scene cur, prev;
    private long contentStart;

    // Şekil animasyonu
    private final float[] from = new float[7], to = new float[7], now = new float[7]; // w,h,r,alpha,bubble,top cover,x offset
    private long animStart, animDur = 1;
    private boolean animating, finalApplied = true;
    private boolean phased, shrinking; // içerik değişirken: küçülürken önce sön, sonra küçül, sonra yeni içerik
    private float press = 1f, pressTo = 1f;
    private long pulseStart;
    private boolean active = true;
    private float artAngle;
    private long lastAngleT;
    private int cover, chargeStyle, progStyle, progMargin, progColor, cRingColor;
    private float cRingW;
    private boolean cRing, cRingGlow, cRingPct;
    private boolean nav3d = true;
    private int gemStyle, gemSpeed = 100;
    private boolean gemGlow = true, gemDrawIn = true, gemShareText = true;
    private final int[] navShapeM = new int[4], navColM = new int[4], navEnvM = new int[4], navRoadM = new int[4];
    private int navEnvG, navTravelPref, navTKind;
    private final int[] navTCol = new int[6];
    private float navDist, navVis;
    private long navFrameAt;
    private int chargeColor, sfColor;
    private boolean ringRound = true, callSolo = false, callPop = true, inNew = true;
    private float inW = 0.88f, inH = 1f, inPulse = 0.06f, inPulseSpd = 1f;
    private int inSpin = 120;
    private boolean sfAuto;
    private float smallW = 1f, smallH = 1f, expandH = 1f;
    // özelliğe göre (tür numarasıyla): halka uzaklığı / kalınlığı (px), kart yüksekliği / köşe (%), kart saydamlığı
    private final float[] rGap = new float[19], rW = new float[19], eH = new float[19], eR = new float[19], eO = new float[19],
            cW = new float[19], cH = new float[19]; // cW/cH: özelliğin küçük hâli (%)
    private int micColor, camColor, callMine, callOther;
    private boolean micPulse, camPulse, callPhoto;
    private int camSpin = 90, camSeg = 10, edgeSide = 4, edgeTop = 3;

    /** Parça payı: 100'ü tam bölen en yakın değer (1, 2, 4, 5, 10, 20, 25, 50, 100) */
    static int div100(int v) {
        int[] ok = {1, 2, 4, 5, 10, 20, 25, 50, 100};
        int best = 10;
        for (int o : ok) if (Math.abs(o - v) < Math.abs(best - v)) best = o;
        return best;
    }
    private float callSens = 1f;
    private int callSpin = 40;
    private float mArt = 1f, mPlay = 1f, mGap, cPhotoS = 1f;
    private float camR;
    private boolean callRing;
    private int unlockW;
    private boolean musicTiny, vinyl;
    private float smMine, smOther;
    private boolean chargePct;
    private final RectF hitCompactPlay = new RectF();
    private final RectF[] hitBtns = new RectF[8];
    private final int[] btnCodes = new int[8];
    {
        for (int i = 0; i < hitBtns.length; i++) hitBtns[i] = new RectF();
    }
    private int btnCount;

    // Çizim araçları
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint tTitle = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint tBody = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint tSmall = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint tCompact = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint tBig = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF(), tmp = new RectF();
    private final Rect rc = new Rect();

    // Dokunma bölgeleri
    private final RectF hitPrev = new RectF(), hitPlay = new RectF(), hitNext = new RectF(), hitBar = new RectF(),
            hitOpen = new RectF(), hitClose = new RectF(), island = new RectF();
    private float bubbleX, bubbleY, bubbleR;

    private final GestureDetector gd;
    private StaticLayout notifLayout;
    private Act notifLayoutAct;
    private int notifLayoutW;

    IslandView(Context c, Hub hub, Host host) {
        super(c);
        this.hub = hub;
        this.host = host;
        d = c.getResources().getDisplayMetrics().density;
        Typeface med = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        tTitle.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        tTitle.setTextSize(14.5f * d);
        tTitle.setColor(Color.WHITE);
        tBody.setTextSize(13f * d);
        tBody.setColor(0xFFB9BCC6);
        tSmall.setTextSize(11f * d);
        tSmall.setColor(0xFF9A9DA8);
        tSmall.setFontFeatureSettings("tnum");
        tCompact.setTypeface(med);
        tCompact.setTextSize(13f * d);
        tCompact.setFontFeatureSettings("tnum");
        tBig.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        tBig.setTextSize(26f * d);
        tBig.setFontFeatureSettings("tnum");
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        loadPrefsOnly();
        longSlop = 22 * d;
        gd = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                if (longFired || moved) return true;
                onTap(e.getX(), e.getY());
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (longFired) return true;
                Act m = cur != null ? cur.main : null;
                if (Math.abs(vy) > Math.abs(vx)) {
                    if (vy < -600) {
                        buzz(HapticFeedbackConstants.VIRTUAL_KEY);
                        hub.swipeUp(m);
                        return true;
                    }
                    if (vy > 600 && m != null && cur.mode != M_EXPANDED) {
                        buzz(HapticFeedbackConstants.VIRTUAL_KEY);
                        hub.tap(m);
                        return true;
                    }
                } else if (m != null && cur.mode == M_EXPANDED && inNew && ringingCall(m) && Math.abs(vx) > 700) {
                    // gelen arama: sağa kaydır cevapla, sola kaydır reddet
                    buzz(HapticFeedbackConstants.VIRTUAL_KEY);
                    int ans = btnIndex(m, "cevap", "answer", "yanıtla", "aç");
                    int dec = btnIndex(m, "reddet", "decline", "kapat", "hang", "bitir", "end");
                    int code = vx > 0 ? (ans >= 0 ? ans : -93) : (dec >= 0 ? dec : -92);
                    if (code < 0) hub.special(m, code);
                    else hub.action(m, code);
                    return true;
                } else if (m != null && m.type == Act.NOTIF && vx < -700) {
                    buzz(HapticFeedbackConstants.VIRTUAL_KEY);
                    hub.swipeLeft(m); // sola kaydır: bildirimi sil
                    return true;
                } else if (m != null && m.type == Act.MEDIA && Math.abs(vx) > 700) {
                    buzz(HapticFeedbackConstants.VIRTUAL_KEY);
                    startSlide(vx < 0 ? -1 : 1);
                    hub.mediaCmd(vx < 0 ? 1 : -1);
                    return true;
                }
                return false;
            }
        });
        gd.setIsLongpressEnabled(false);
    }

    int pad() {
        return Math.round(28 * d);
    }

    void setActive(boolean a) {
        active = a;
        if (a) invalidate();
    }

    private void loadPrefsOnly() {
        Context c = getContext();
        idleW = Math.max(4, Prefs.px(c, Prefs.W, Prefs.WPX));
        idleH = Math.max(4, Prefs.px(c, Prefs.H, Prefs.HPX));
        activeH = Math.max(idleH, Prefs.i(c, Prefs.ACTIVE_H) * d);
        mediaH = Math.max(180 * d, Prefs.i(c, Prefs.MEDIA_H) * d);
        radiusPct = Prefs.i(c, Prefs.RADIUS);
        activeW = Prefs.i(c, Prefs.ACTIVE_W);
        expandPct = Prefs.i(c, Prefs.EXPAND_W);
        idleMode = Prefs.i(c, Prefs.IDLE);
        if (Hub.calibrating && idleMode == 2) idleMode = 0;
        bg = Prefs.i(c, Prefs.BG);
        accent = Prefs.i(c, Prefs.ACCENT);
        opacity = Prefs.i(c, Prefs.OPACITY);
        speed = Math.max(20, Prefs.i(c, Prefs.SPEED));
        bounce = Prefs.i(c, Prefs.BOUNCE);
        glow = Prefs.b(c, Prefs.GLOW);
        artColor = Prefs.b(c, Prefs.ART_COLOR);
        fx = Prefs.b(c, Prefs.FX);
        haptic = Prefs.b(c, Prefs.HAPTIC);
        cover = Prefs.i(c, Prefs.COVER);
        chargeStyle = Prefs.i(c, Prefs.CHARGE_STYLE);
        progStyle = Prefs.i(c, Prefs.PROG_STYLE);
        progMargin = Prefs.i(c, Prefs.PROG_MARGIN);
        progColor = Prefs.i(c, Prefs.PROG_COLOR);
        callRing = Prefs.b(c, Prefs.CALL_RING);
        unlockW = Prefs.i(c, Prefs.UNLOCK_W);
        musicTiny = Prefs.b(c, Prefs.MUSIC_TINY);
        vinyl = Prefs.b(c, Prefs.VINYL);
        android.graphics.Rect cut = Prefs.cutout(c);
        camR = cut != null ? Math.max(cut.width(), cut.height()) / 2f : idleH * 0.32f;
        chargePct = Prefs.b(c, Prefs.CHARGE_PCT);
        cRing = Prefs.b(c, Prefs.CRING);
        chargeColor = Prefs.i(c, Prefs.CHARGE_COLOR);
        sfAuto = Prefs.b(c, Prefs.SF_AUTO);
        ringRound = Prefs.b(c, Prefs.RING_ROUND);
        callSolo = Prefs.b(c, Prefs.CALL_SOLO);
        callPop = Prefs.b(c, Prefs.CALL_POP);
        inNew = Prefs.b(c, Prefs.IN_NEW);
        inW = Prefs.i(c, Prefs.IN_W) / 100f;
        inH = Prefs.i(c, Prefs.IN_H) / 100f;
        inPulse = Prefs.i(c, Prefs.IN_PULSE) / 100f;
        inPulseSpd = Math.max(0.1f, Prefs.i(c, Prefs.IN_PULSE_SPD) / 100f);
        inSpin = Prefs.i(c, Prefs.IN_SPIN);
        sfColor = Prefs.i(c, Prefs.SF_COLOR);
        // bütün halkalar aynı boyutta: tek uzaklık ve kalınlık ayarı
        float allGap = Prefs.i(c, Prefs.RING_G) / 10f * d;
        float allW = Math.max(0.5f, Prefs.i(c, Prefs.RING_WD) / 10f) * d;
        camPulse = Prefs.b(c, "rp16");
        camSpin = Prefs.i(c, Prefs.CAM_SPIN);
        edgeSide = Prefs.i(c, Prefs.EDGE_SIDE);
        callSens = Prefs.i(c, Prefs.CALL_SENS) / 100f;
        callSpin = Prefs.i(c, Prefs.CALL_SPIN);
        edgeTop = Prefs.i(c, Prefs.EDGE_TOP);
        camSeg = div100(Prefs.i(c, Prefs.CAM_SEG));
        for (int k = 1; k < 19; k++) {
            eH[k] = Prefs.i(c, "eh" + k) / 100f;
            eR[k] = Prefs.i(c, "er" + k) / 100f;
            eO[k] = Prefs.i(c, "eo" + k);
            cW[k] = Prefs.i(c, "sw" + k) / 100f;
            cH[k] = Prefs.i(c, "sh" + k) / 100f;
        }
        for (int k = 1; k < 19; k++) {
            rGap[k] = allGap;
            rW[k] = allW;
        }
        cRingW = allW;
        micColor = Prefs.i(c, "rc14");
        camColor = Prefs.i(c, Prefs.CAM_COLOR);
        callMine = Prefs.i(c, "rc6");
        callOther = Prefs.i(c, "ro6");
        micPulse = Prefs.b(c, Prefs.MIC_PULSE);
        callPhoto = Prefs.b(c, Prefs.C_PHOTO);
        mArt = Prefs.i(c, Prefs.M_ART) / 100f;
        mPlay = Prefs.i(c, Prefs.M_PLAY) / 100f;
        mGap = Prefs.i(c, Prefs.M_GAP) * d;
        cPhotoS = Prefs.i(c, Prefs.C_PHOTO_S) / 100f;
        expandH = Prefs.i(c, Prefs.EXPAND_H) / 100f;
        smallW = Prefs.i(c, Prefs.SMALL_W) / 100f;
        smallH = Prefs.i(c, Prefs.SMALL_H) / 100f;
        cRingColor = Prefs.i(c, Prefs.CRING_COLOR);
        cRingW = Math.max(1f, Prefs.i(c, Prefs.CRING_W) / 10f) * d;
        cRingGlow = Prefs.b(c, Prefs.CRING_GLOW);
        nav3d = Prefs.b(c, Prefs.NAV_3D);
        gemStyle = Prefs.i(c, Prefs.GEM_STYLE);
        gemSpeed = Math.max(10, Prefs.i(c, Prefs.GEM_SPEED));
        gemGlow = Prefs.b(c, Prefs.GEM_GLOW);
        gemDrawIn = Prefs.b(c, Prefs.GEM_DRAWIN);
        gemShareText = Prefs.b(c, Prefs.GEM_SHARE_TEXT);
        for (int k = 0; k < 4; k++) {
            navShapeM[k] = Prefs.i(c, Prefs.navKey(Prefs.NAV_CAR, k));
            navColM[k] = Prefs.i(c, Prefs.navKey(Prefs.NAV_CAR_COLOR, k));
            navEnvM[k] = Prefs.i(c, Prefs.navKey(Prefs.NAV_ENV, k));
            navRoadM[k] = Prefs.i(c, Prefs.navKey(Prefs.NAV_ROAD, k));
        }
        navEnvG = Prefs.i(c, Prefs.NAV_ENV_G);
        navTKind = Prefs.i(c, Prefs.NAV_TKIND);
        for (int k = 0; k < 6; k++) navTCol[k] = Prefs.i(c, Prefs.NAV_TCOL + k);
        navTravelPref = Prefs.i(c, Prefs.NAV_TRAVEL);
        cRingPct = Prefs.b(c, Prefs.CRING_PCT);
    }

    /**
     * Kamera boyutundaki küçük ada için genişlik / yükseklik ayarı.
     * Halka hep kamerada kalır: dikeyde ortası sabit, sola dayalı düzende sol kenar kameraya göre ölçeklenir.
     */
    private float kw(int type) {
        return smallW * (type > 0 && type < 19 ? cW[type] : 1f);
    }

    private float kh(int type) {
        return smallH * (type > 0 && type < 19 ? cH[type] : 1f);
    }

    private float[] small(float[] a, boolean leftAnchored, float dia, int type) {
        float sW = kw(type), sH = kh(type);
        if (Math.abs(sW - 1f) < 0.01f && Math.abs(sH - 1f) < 0.01f) return a;
        float w = a[0], h = a[1];
        float nw = w * sW, nh = h * sH;
        a[0] = nw;
        a[1] = nh;
        a[2] = Math.min(nh / 2f, a[2] * sH);
        a[5] = a[5] + (nh - h) / 2f;
        if (leftAnchored) a[6] = nw / 2f - dia / 2f * sW;
        return a;
    }

    /**
     * Kamera halkasının dolan kısmı. Yuvarlak uçta yay, uç yarıçapı kadar kısaltılır: uç halkanın dışına taşmaz,
     * başlangıç ve bitiş noktası da kaymaz. Tam dolunca uçsuz tam daire çizilir.
     */
    private void ringArc(Canvas c, RectF oval, float start, float sweep, float sw, float rad) {
        if (sweep <= 0.2f) return;
        if (sweep >= 359.5f) {
            stroke.setStrokeCap(Paint.Cap.BUTT);
            c.drawArc(oval, start, 360f, false, stroke);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            return;
        }
        if (!ringRound) {
            stroke.setStrokeCap(Paint.Cap.BUTT);
            c.drawArc(oval, start, sweep, false, stroke);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            return;
        }
        float cap = rad > 0 ? (float) Math.toDegrees((sw / 2f) / rad) : 0f;
        float s2 = sweep - 2f * cap;
        stroke.setStrokeCap(Paint.Cap.ROUND);
        if (s2 <= 0.1f) {
            // çok kısa: yay yerine uçların birleştiği küçük bir nokta
            c.drawArc(oval, start + sweep / 2f, 0.1f, false, stroke);
            return;
        }
        c.drawArc(oval, start + cap, s2, false, stroke);
    }

    /** Mod animasyonunun evresi: 0 halka açılıyor, 1 ada aşağıda (simge), 2 halka kapanıyor */
    private int modePhase(Act m) {
        long el = SystemClock.uptimeMillis() - m.since;
        long total = m.tempTotal > 0 ? m.tempTotal : 4000;
        if (el < Hub.MODE_OPEN) return 0;
        if (el >= total - Hub.MODE_CLOSE) return 2;
        return 1;
    }

    private void drawMode(Canvas c, Act m, RectF r, long t) {
        float dia = ringDia(Act.MODE);
        float sw = ringW(Act.MODE);
        float ccx = host != null ? camX() : r.centerX();
        float ccy = host != null ? camY() : (r.height() >= dia ? r.top + dia / 2f : r.centerY());
        float rad = host != null ? ringRadFixed(Act.MODE) : Math.min(Math.min(r.width(), r.height()) / 2f - sw / 2f - 0.5f * d,
                Math.max(sw / 2f + 1f * d, camR + ringGap(Act.MODE) + sw / 2f));
        long el = t - m.since;
        long total = m.tempTotal > 0 ? m.tempTotal : 4000;
        float sweep;
        if (el < Hub.MODE_OPEN) sweep = 360f * smooth(el / (float) Hub.MODE_OPEN);          // tepeden saat yönünde dolar
        else if (el > total - Hub.MODE_CLOSE) sweep = 360f * (1f - smooth((el - (total - Hub.MODE_CLOSE)) / (float) Hub.MODE_CLOSE)); // tepeye doğru sağdan sola geri sarılır
        else sweep = 360f;
        int col = m.color != 0 ? m.color : accent;
        stroke.setStrokeCap(Paint.Cap.BUTT);
        stroke.setStrokeWidth(sw);
        tmp.set(ccx - rad, ccy - rad, ccx + rad, ccy + rad);
        stroke.setColor(col);
        ringArc(c, tmp, -90, sweep, sw, rad);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        // aşağı uzayan kısımda modun simgesi
        float dropH = r.bottom - (ccy + dia / 2f);
        if (dropH > 6 * d) {
            float ia = Math.min(1f, dropH / (30 * d));
            float iz = Math.min(r.width() * 0.72f, dropH * 0.78f);
            float sc = 1f + 0.06f * (float) Math.sin(el / 180.0);
            float iy = ccy + dia / 2f + dropH / 2f;
            int sv = c.saveLayerAlpha(r.left, r.top, r.right, r.bottom, Math.round(ia * 255));
            if (m.bigIcon != null) drawAppIcon(c, m.bigIcon, ccx, iy, iz * sc);
            else Icons.draw(c, Act.MODE == m.type && "Rahatsız Etmeyin".equals(m.title) ? Icons.BELL_OFF : m.icon, ccx, iy, iz * 0.7f * sc, col, 0);
            c.restoreToCount(sv);
        }
    }

    /** Kameranın ekrandaki yatay merkezi (görünüm koordinatında) */
    private float camX() {
        return getWidth() / 2f;
    }

    /** Rengi siyahla karıştırır (k: kalan parlaklık 0..1), opak döner */
    private static int darken(int c, float k) {
        int r = Math.round(((c >> 16) & 0xFF) * k), g = Math.round(((c >> 8) & 0xFF) * k), b = Math.round((c & 0xFF) * k);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** Kamera deliğinin merkezi (kalibrasyondaki konum ve yükseklikten): halkalar her zaman buraya oturur */
    private float camY() {
        return pad() + idleH / 2f;
    }

    /** Halkanın yarıçapı adanın o anki boyutundan bağımsız: kamera + uzaklık + kalınlık */
    private float ringRadFixed(int type) {
        float sw = ringW(type);
        return Math.max(sw / 2f + 1f * d, camR + ringGap(type) + sw / 2f);
    }

    /** Şarj halkasının çapı: kendi kalınlığına göre kameraya oturur */
    private float cRingDia() {
        return ringDia(Act.CHARGE);
    }

    void loadPrefs() {
        loadPrefsOnly();
        if (cur != null) startAnim(cur, cur);
        invalidate();
    }

    // ------------------------------------------------------------------ sahne ve hedefler

    private static String keyOf(Act a) {
        return a == null ? "-" : a.type + ":" + a.key;
    }

    private long popStart;
    private boolean popPending;

    void setScene(Hub.Scene s, boolean instant) {
        s.look = liveLook(s);
        if (s.main != null && s.main.type == Act.CALL && s.look == 1
                && !(cur != null && cur.look == 1 && keyOf(cur.main).equals(keyOf(s.main)))) {
            // halka görünür olduğunda açılsın: önceki içerik sönerken kaçmasın (süre geçiş başlayınca hesaplanır)
            popStart = SystemClock.uptimeMillis();
            popPending = !(instant || cur == null);
        }
        if (cur != null && !instant && cur.mode == s.mode && keyOf(cur.main).equals(keyOf(s.main))
                && keyOf(cur.second).equals(keyOf(s.second))) {
            float[] t = target(s);
            boolean sameSize = Math.abs(t[0] - to[0]) < 1 && Math.abs(t[1] - to[1]) < 1;
            if (cur.main != s.main && s.main != null && s.main.temporary()) pulseStart = SystemClock.uptimeMillis();
            Hub.Scene old = cur;
            cur = s;
            boolean sameDrawing = s.main != null && s.main.type == Act.PROGRESS; // indirme halkası aynı çizim, sadece yanlar silinir
            if (old.look != s.look && !sameDrawing) {
                // aynı etkinlik ama görünüm değişiyor (ör. mikrofon simgesi -> kamera halkası): eski içerik söner, sonra boyut, sonra yeni içerik
                prev = old;
                contentStart = SystemClock.uptimeMillis();
                startAnim(old, s);
            } else if (!sameSize) startAnim(cur, s);
            if ((old.below != null) != (s.below != null) || (old.queued > 0) != (s.queued > 0)) applySize(to, to); // alttaki şerit / sayaç
            invalidate();
            return;
        }
        Hub.Scene old = cur;
        boolean newTempNotif = old != null && old.mode == M_BANNER && s.mode == M_BANNER;
        cur = s;
        contentStart = SystemClock.uptimeMillis();
        if (old == null || instant) {
            float[] t = target(s);
            System.arraycopy(t, 0, from, 0, 7);
            System.arraycopy(t, 0, to, 0, 7);
            System.arraycopy(t, 0, now, 0, 7);
            prev = null;
            animating = false;
            applySize(to, to);
            invalidate();
            return;
        }
        prev = old;
        startAnim(old, s);
        if (newTempNotif) pulseStart = SystemClock.uptimeMillis();
        if (s.main != null && s.main.type == Act.NOTIF && s.mode == M_BANNER) buzz(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private void startAnim(Hub.Scene a, Hub.Scene b) {
        System.arraycopy(now, 0, from, 0, 7);
        float[] t = target(b);
        System.arraycopy(t, 0, to, 0, 7);
        animStart = SystemClock.uptimeMillis();
        if (a == b) prev = null; // aynı sahnede sadece boyut değişiyor
        phased = prev != null;
        float areaFrom = from[0] * from[1], areaTo = to[0] * to[1];
        shrinking = areaTo < areaFrom * 0.97f;
        float base = 600f * 100f / speed;
        animDur = Math.max(70, Math.round(phased && shrinking ? base * 1.35f : base));
        animating = true;
        finalApplied = false;
        if (popPending) {
            // yeni içerik görünmeye başladığında halka açılsın
            popStart = animStart + (phased ? Math.round(animDur * (shrinking ? 0.66f : 0.35f)) : 0);
            popPending = false;
        }
        applySize(from, to);
        invalidate();
    }

    private int screenW() {
        int w = host != null ? host.screenWidth() : getWidth();
        if (w <= 0) w = getResources().getDisplayMetrics().widthPixels;
        return w;
    }

    private float expandW() {
        return Math.max(activeW * d, screenW() * expandPct / 100f);
    }

    /** Özelliğe göre açılan kart genişliği (ayarlanmamışsa genel ayar) */
    private float expandW(Act m) {
        if (m == null) return expandW();
        int pct = Prefs.i(getContext(), "ew" + m.type);
        return Math.max(activeW * d, screenW() * pct / 100f);
    }

    /** w, h, r, alpha, bubble */
    /** Ada ekranın tepesine değmesin: halkalar dışında hiçbir hâl kameranın üstünden ekranın kenarına uzanmaz */
    private float[] target(Hub.Scene s) {
        float[] a = targetRaw(s);
        if (s == null || s.mode == M_IDLE || ringOnlyLook(s)) return a;
        // ekranın yanlarından taşmasın: genişlik ekrana sığar, ada ekranın içinde kalacak kadar kayar
        float sw0 = screenW();
        if (sw0 > 0) {
            float maxW = sw0 - 2 * edgeSide * d;
            if (a[0] > maxW) {
                a[0] = maxW;
                a[2] = Math.min(a[2], a[1] / 2f);
            }
            float xOff = Prefs.px(getContext(), Prefs.X, Prefs.XPX);
            float lim = Math.max(0f, (sw0 - a[0]) / 2f - edgeSide * d);
            float co = Math.max(-lim, Math.min(lim, xOff + a[6]));
            if (host != null) a[6] = co - xOff;
        }
        float yTop = Math.max(0f, Prefs.px(getContext(), Prefs.Y, Prefs.YPX));
        float maxLift = Math.max(0f, yTop - edgeTop * d); // ekranın üst kenarıyla arasında ayarlanan pay kalsın
        if (a[5] > maxLift) {
            float cut = a[5] - maxLift;
            a[5] = maxLift;
            a[1] = Math.max(1f, a[1] - cut); // alt kenar yerinde kalır
            a[2] = Math.min(a[2], a[1] / 2f);
        }
        return a;
    }

    private float[] targetRaw(Hub.Scene s) {
        float h0 = idleH;
        float w, h, a = 1f, b = 0f;
        Act m = s.main;
        switch (s.mode) {
            case M_COMPACT:
                h = activeH; // etkinlikte aşağı doğru da büyür
                w = activeW * d;
                if (m != null) {
                    if (m.type == Act.UNLOCK) w = (idleMode == 0 ? idleW : h0) + unlockW * d;
                    else if (m.type == Act.AUDIO) w = activeW * d * 1.15f;
                    else if (m.type == Act.INFO) w = activeW * d * 1.05f;
                    else if (m.type == Act.NAV) w = activeW * d * 1.15f;
                }
                if (m == null || m.type != Act.UNLOCK) w = Math.max(w, idleMode == 0 ? idleW : h0);
                b = s.second != null ? 1f : 0f;
                break;
            case M_BANNER:
                if (m != null && m.type == Act.CHARGE) {
                    h = Math.max(64 * d, h0 * 1.8f);
                    w = Math.min(expandW(m), Math.max(activeW * d * 1.45f, 250 * d));
                } else {
                    h = Math.max(70 * d, h0 * 2f);
                    w = expandW(m);
                }
                break;
            case M_EXPANDED:
                if (inNew && ringingCall(m)) {
                    // gelen arama: üst sıra kameranın hizasında (düğmeler + halka), altında fotoğraf ve ad
                    // ada ekranın en üstünden başlar: düğmeler ekranın dışına taşmaz
                    float bz = inBtn() * 1.2f;
                    float yTop = Math.max(0f, Prefs.px(getContext(), Prefs.Y, Prefs.YPX));
                    float covIn = yTop;
                    float rowC = Math.max(covIn + h0 / 2f, bz / 2f + 10 * d);
                    float hIn = rowC + bz / 2f + (10 * d + 36 * d + 14 * d) * inH;
                    float sw0 = screenW();
                    float wIn = Math.min(sw0 - 12 * d, Math.max(180 * d, sw0 * inW));
                    float xOff = Prefs.px(getContext(), Prefs.X, Prefs.XPX);
                    float lim = (sw0 - wIn) / 2f;
                    float shift = Math.max(-lim - xOff, Math.min(lim - xOff, 0f)); // kamera kenardaysa ada ekranda kalsın
                    return new float[]{wIn, hIn, Math.min(hIn / 2f, 34 * d) * radiusPct / 100f, 1f, 0f, covIn, host != null ? shift : 0f};
                }
                w = expandW(m);
                if (hub.smallCard(m)) { // dokununca açılan küçük kart: simge, başlık, bir satır
                    h = Math.max(h0 + 8 * d, 62 * d) * (m != null && m.type < 19 ? eH[m.type] : 1f);
                    break;
                }
                h = expandedHeight(m, w) * expandH * (m != null && m.type < 19 ? eH[m.type] : 1f);
                break;
            default:
                if (idleMode == 0) {
                    w = idleW;
                    h = h0;
                } else if (idleMode == 1) {
                    w = h0;
                    h = h0;
                } else {
                    w = h0 * 0.8f;
                    h = h0 * 0.6f;
                    a = 0f;
                }
        }
        int ty = m != null ? m.type : 0;
        if (s.mode == M_COMPACT) { // küçük ada genişlik / yükseklik: genel ayar x özelliğin kendi ayarı
            w *= kw(ty);
            h *= kh(ty);
        } else if (s.mode == M_BANNER && ty > 0 && ty < 18) { // bildirim / şarj afişi: özelliğin kendi ayarı
            w = Math.min(screenW() * 0.98f, w * cW[ty]);
            h *= cH[ty];
        }
        float base = h <= activeH * kh(ty) + 1 ? h / 2f * radiusPct / 100f
                : (h0 / 2f + (h - h0) * 0.22f) * radiusPct / 100f;
        if (s.mode == M_EXPANDED && m != null && m.type < 19) base *= eR[m.type]; // karta özel köşe
        float rad = Math.min(h / 2f, base);
        if (ringMode(s) && look(s) == 2) {
            // sadece kameraya oturan halka: daire, merkezi tam kamera deliğinde
            float dia = ringDia(Act.PROGRESS);
            float cov2 = dia / 2f - h0 / 2f; // daire merkezi = boştaki adanın (kameranın) merkezi
            return new float[]{dia, dia, dia / 2f, 1f, b, cov2, 0f}; // halka kendi boyutunda (küçük görünüm ayarı etkilemez)
        }
        if (ringMode(s)) {
            // indirme: ada kameranın etrafında her yönden biraz büyür
            float mg = progMargin * d;
            float hh = h0 + 2 * mg;
            float ww = Math.max(activeW * d * 1.12f, (idleMode == 0 ? idleW : h0) + 2 * mg);
            return new float[]{ww, hh, Math.min(hh / 2f, hh / 2f * radiusPct / 100f), 1f, b, mg, 0f};
        }
        if (s.mode == M_COMPACT && m != null && m.type == Act.MEDIA && musicTiny) {
            // müzik: kamera boyutunda; solda oynat/durdur, ortada kamera, sağda dönen logo
            float dia = ringDia();
            float cov4 = dia / 2f - h0 / 2f;
            float side = Math.max(dia * mPlay * 0.42f, dia * 0.78f * mArt) + mGap;
            return small(new float[]{dia + 2f * (side + 4 * d), dia, dia / 2f, 1f, b, cov4, 0f}, false, dia, Act.MEDIA);
        }
        if (s.mode == M_COMPACT && m != null && m.type == Act.CHARGE && cRing) {
            // şarj: kameranın etrafında halka, sağda küçük yüzde; halka kamerada kalır
            float dia = cRingDia();
            float cov5 = dia / 2f - h0 / 2f;
            float ww = cRingPct ? dia + 34 * d : dia; // yüzde kapalıyken tam daire: sağda çıkıntı kalmasın
            return new float[]{ww, dia, dia / 2f, 1f, b, cov5, (ww - dia) / 2f};
        }
        if (s.mode == M_COMPACT && m != null && m.type == Act.MODE) {
            // mod / rutin: önce kameranın etrafında halka, sonra ada aşağı uzayıp simgeyi gösterir, sonra geri döner
            float dia = ringDia(Act.MODE);
            float covm = dia / 2f - h0 / 2f;
            if (modePhase(m) == 1) {
                float dw = Math.max(dia, 48 * d) * cW[Act.MODE];
                float dh = dia + 54 * d * cH[Act.MODE];
                return new float[]{dw, dh, Math.min(dw, dia) / 2f, 1f, b, covm, 0f};
            }
            return new float[]{dia, dia, dia / 2f, 1f, b, covm, 0f};
        }
        if (s.mode == M_COMPACT && m != null && m.type == Act.UNLOCK) {
            // kilit açma: sadece aşağı doğru biraz uzar, yanlara genişlemez
            float uw = (idleMode == 0 ? idleW : h0) * cW[Act.UNLOCK];
            float uh = (h0 + unlockW * d) * cH[Act.UNLOCK];
            float ur = Math.min(uw / 2f, h0 / 2f) * radiusPct / 100f;
            return new float[]{uw, uh, ur, 1f, 0f, 0f, 0f};
        }
        if (camMode(s)) {
            // mikrofon / arama: kameraya oturan halka; aramada sağda arayanın fotoğrafı
            float dia = ringDia(ringT(m));
            float cov3 = dia / 2f - h0 / 2f;
            if (m.type == Act.GEMINI && m.screenShare && gemShareText) {
                float tw = tCompact.measureText(L.t("Ekran paylaşımında")) + 16 * d;
                float ww = dia + tw;
                return new float[]{ww, dia, dia / 2f, 1f, b, cov3, (ww - dia) / 2f};
            }
            if (m.type == Act.SHARE && m.shareBump) { // halkanın sağına çıkıntı: uygulamanın logosu
                float ww = dia + dia * 0.86f + 10 * d;
                return new float[]{ww, dia, dia / 2f, 1f, b, cov3, (ww - dia) / 2f};
            }
            if (m.type == Act.CALL) {
                float photo = callPhoto ? dia * 0.86f * cPhotoS : 0f, gap = callPhoto ? 6 * d : 0f;
                float right = gap + photo + (callPhoto ? 4 * d : 0f);
                // solda sessize al düğmesi: ada sola doğru genişler, halka kamerada kalır
                float left = m.base > 0 || m.voip ? dia * 0.86f + 8 * d : 0f;
                float ww = dia + right + left;
                return new float[]{ww, dia, dia / 2f, 1f, b, cov3, (right - left) / 2f};
            }
            return new float[]{dia, dia, dia / 2f, 1f, b, cov3, 0f};
        }
        float cov = s.mode == M_IDLE ? 0f : cover * d;
        return new float[]{w, h + cov, rad, a, b, cov, 0f};
    }

    /** Halka kalınlığı, özelliğe göre */
    private float ringW(int type) {
        return type > 0 && type < 19 ? rW[type] : 2.8f * d;
    }

    /** Halkanın kameraya uzaklığı, özelliğe göre */
    private float ringGap(int type) {
        return type > 0 && type < 19 ? rGap[type] : 1.5f * d;
    }

    /** Halka yarıçapı: kameraya + seçilen uzaklık, adanın içine sığacak kadar */
    private float ringRad(int type, float h) {
        float sw = ringW(type);
        return Math.min(h / 2f - sw / 2f - 0.5f * d, Math.max(sw / 2f + 1f * d, camR + ringGap(type) + sw / 2f));
    }

    /** Halkanın iç kenarı = kamera deliği kenarı + uzaklık (eksi değer halkayı deliğin içine çeker) */
    private float ringDia(int type) {
        return 2f * Math.max(ringW(type) + 1f * d, camR + ringGap(type) + ringW(type)) + 1f * d;
    }

    /** kamera deliği + aralık + halka kalınlığı */
    private float ringDia() {
        return ringDia(0);
    }

    /** Halka ayarlarının türü: kamera kullanımda halkasının kendi ayarları var (16) */
    private static int ringT(Act m) {
        return m.cam ? 16 : m.type;
    }

    /** Kameraya oturan halka: mikrofonda kırmızı, aramada sağ yarı yeşil (sen), sol yarı kırmızı (karşı taraf) */
    private static final int[] GOOGLE = {0xFF4285F4, 0xFFEA4335, 0xFFFBBC04, 0xFF34A853};
    private static final int[] GEMINI_COLS = {0xFF4796E3, 0xFF6F7FE0, 0xFF9177C7, 0xFFCA6673};

    private int[] gemPalette() {
        if (gemStyle == 1) return GEMINI_COLS;
        if (gemStyle == 2) {
            int a = accent | 0xFF000000;
            return new int[]{a, darken(a, 0.7f), a, mix(a, 0xFFFFFFFF, 0.35f)};
        }
        return GOOGLE;
    }

    private static int mix(int a, int b, float k) {
        k = Math.max(0f, Math.min(1f, k));
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg2 = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000 | (Math.round(ar + (br - ar) * k) << 16) | (Math.round(ag + (bg2 - ag) * k) << 8) | Math.round(ab + (bb - ab) * k);
    }

    /**
     * Gemini halkası: önce tepeden başlayıp saat yönünde kendini çizer. Sonra renkler dönmez; Google'ın
     * animasyonundaki gibi yer yer akıp birbirine karışır, parıldar ve halka hafifçe nefes alır.
     */
    private void drawGeminiRing(Canvas c, float cx, float cy, float rad, float sw, long age, long t) {
        float draw = gemDrawIn ? Math.min(1f, age / 650f) : 1f;
        draw = 1f - (1f - draw) * (1f - draw);
        int seg = 60;
        float step = 360f / seg;
        float ts = t / 1000f * gemSpeed / 100f;
        int[] pal = gemPalette();
        float breathe = 1f + 0.12f * (float) Math.sin(ts * 2.1);
        stroke.setStrokeWidth(sw * breathe);
        stroke.setStrokeCap(Paint.Cap.BUTT);
        for (int i = 0; i < seg; i++) {
            float a0 = i * step;
            if (a0 > 360f * draw) break;
            double ang = Math.toRadians(a0);
            // iki yavaş dalganın toplamı: renk bölgeleri yerinde genişleyip daralır, kayar ama dönmez
            float n = (float) (Math.sin(ang * 2 + ts * 0.9) * 0.6 + Math.sin(ang * 3 - ts * 1.3 + 1.7) * 0.4);
            float pos = (n * 0.5f + 0.5f) * 4f + ts * 0.15f;
            int ci = ((int) Math.floor(pos)) & 3;
            float fr = pos - (float) Math.floor(pos);
            fr = fr * fr * (3f - 2f * fr);
            int col = mix(pal[ci], pal[(ci + 1) & 3], fr);
            float shimmer = 0.75f + 0.25f * (float) Math.sin(ang * 5 + ts * 3.2);
            stroke.setColor(withAlpha(col, shimmer));
            float sweep = Math.min(step + 0.6f, 360f * draw - a0 + 0.6f);
            c.drawArc(tmp2(cx, cy, rad), -90f + a0, sweep, false, stroke);
        }
        if (gemGlow) { // hafif dış parıltı
            stroke.setStrokeWidth(sw * 2.4f);
            stroke.setColor(withAlpha(mix(pal[((int) (ts * 0.5f)) & 3], pal[((int) (ts * 0.5f) + 1) & 3], (ts * 0.5f) % 1f), 0.14f * draw));
            c.drawCircle(cx, cy, rad, stroke);
        }
        stroke.setStrokeCap(Paint.Cap.ROUND);
    }

    /** Gemini kartı: halka ve durum yazısı; altta mikrofon, bitir, ekran paylaşımı */
    private void drawGeminiExpanded(Canvas c, Act m, RectF r, long t, boolean hits) {
        float p = 18 * d, iz = 46 * d;
        float ix = r.left + p + iz / 2f, iy = r.top + p + iz / 2f;
        drawGeminiRing(c, ix, iy, iz * 0.38f, 4 * d, t - m.since, t);
        drawAppIcon(c, m.appIcon, ix, iy, iz * 0.5f);
        boolean camOn = m.liveCam || (m.geminiLive && hub.cameraBusy());
        String st = m.screenShare ? L.t("Ekran paylaşımında") : camOn ? L.t("Live açık · kamera") : m.geminiLive ? L.t("Live açık") : "Gemini";
        TextPaint tp = tp(tTitle);
        tp.setColor(Color.WHITE);
        float tx = ix + iz / 2f + 12 * d;
        c.drawText(ell(st, tp, r.right - p - tx), tx, baseline(iy, tp), tp);
        boolean muted = hub.globalMicMuted();
        // solda mikrofon ve kamera, ortada bitir, sağda ekran paylaşımı
        int[] icons = {muted ? Icons.MIC_OFF : Icons.MIC, Icons.CAMERA, Icons.PHONE_DOWN, Icons.SIZE};
        int[] codes = {-70, -73, -71, -72};
        int[] colors = {muted ? 0xFFFF453A : 0xFF2C2D35, camOn ? 0xFF2E7BFF : 0xFF2C2D35, 0xFFE5483D, m.screenShare ? 0xFF2E7BFF : 0xFF2C2D35};
        int nb = 4;
        float bd = 50 * d, y = r.bottom - p - bd / 2f;
        float span = r.width() - 2 * p, gap = Math.min(40 * d, (span - nb * bd) / (nb - 1));
        float x0 = r.centerX() - (nb * bd + (nb - 1) * gap) / 2f + bd / 2f;
        for (int i = 0; i < nb; i++) {
            float x = x0 + i * (bd + gap);
            fill.setColor(colors[i]);
            c.drawCircle(x, y, bd / 2f, fill);
            if (icons[i] == Icons.SIZE) {
                // ekran paylaşımı simgesi: ekran çerçevesi ve yukarı ok
                stroke.setStrokeWidth(2f * d);
                stroke.setColor(Color.WHITE);
                tmp.set(x - bd * 0.22f, y - bd * 0.16f, x + bd * 0.22f, y + bd * 0.14f);
                c.drawRoundRect(tmp, 3 * d, 3 * d, stroke);
                c.drawLine(x, y + bd * 0.06f, x, y - bd * 0.08f, stroke);
                c.drawLine(x - bd * 0.06f, y - bd * 0.02f, x, y - bd * 0.08f, stroke);
                c.drawLine(x + bd * 0.06f, y - bd * 0.02f, x, y - bd * 0.08f, stroke);
            } else {
                Icons.draw(c, icons[i], x, y, bd * 0.46f, Color.WHITE, 0);
            }
            if (hits && i < hitBtns.length) {
                hitBtns[i].set(x - bd / 2f, y - bd / 2f, x + bd / 2f, y + bd / 2f);
                btnCodes[i] = codes[i];
            }
        }
        if (hits) {
            btnCount = nb;
            hitOpen.setEmpty();
            hitClose.setEmpty();
        }
    }

    private void drawCamRing(Canvas c, Act m, RectF r, long t) {
        float dia = ringDia(ringT(m));
        // kamera merkezi: adanın sol tarafındaki halka dairesinin merkezi
        float ccx = host != null ? camX() : (m.type == Act.CALL ? r.left + r.height() / 2f : r.centerX());
        float ccy = host != null ? camY() : r.centerY();
        float sw = ringW(ringT(m));
        float rad = host != null ? ringRadFixed(ringT(m)) : ringRad(ringT(m), r.height());
        float popA = 1f;
        if (m.type == Act.CALL && callPop) {
            // arama başlayınca halka kameradan dışa doğru hızla açılır, biraz taşıp yerine oturur
            long age = t - (popStart > 0 ? popStart : m.since);
            if (age < 0) {
                rad = Math.max(sw / 2f, rad * 0.55f);
                popA = 0f;
            } else if (age < 520) {
                float k = age / 520f;
                float sc = k < 0.55f ? 0.55f + (k / 0.55f) * 0.65f : 1.2f - ((k - 0.55f) / 0.45f) * 0.2f;
                rad = Math.max(sw / 2f, rad * sc);
                popA = Math.min(1f, k * 3f);
            }
        }
        tmp.set(ccx - rad, ccy - rad, ccx + rad, ccy + rad);
        if (m.type == Act.SHARE) { // ekran paylaşımı: bordo halka, çıkıntı açıkken sağda logo
            stroke.setStrokeWidth(sw);
            stroke.setColor(m.color);
            c.drawCircle(ccx, ccy, rad, stroke);
            float room = r.right - (ccx + rad);
            if (room > 6 * d && m.appIcon != null) {
                float iz = Math.min(r.height() * 0.78f, room - 6 * d);
                if (iz > 4 * d) drawAppIcon(c, m.appIcon, ccx + rad + 4 * d + iz / 2f, ccy, iz);
            }
            return;
        }
        if (m.type == Act.GEMINI) {
            drawGeminiRing(c, ccx, ccy, rad, sw, t - m.since, t);
            if (m.liveCam || (m.geminiLive && hub.cameraBusy())) { // Live kamerayla: halkanın sol altında küçük kamera
                float bz = Math.max(9 * d, rad * 0.9f);
                fill.setColor(0xFF1E1F24);
                c.drawCircle(ccx - rad * 0.72f, ccy + rad * 0.72f, bz * 0.62f, fill);
                Icons.draw(c, Icons.CAMERA, ccx - rad * 0.72f, ccy + rad * 0.72f, bz * 0.8f, Color.WHITE, 0);
            }
            if (m.screenShare && !gemShareText) { // yazı kapalıyken: halkanın altında küçük mavi nokta
                fill.setColor(0xFF2E7BFF);
                c.drawCircle(ccx + rad * 0.72f, ccy + rad * 0.72f, Math.max(2.5f * d, sw * 0.9f), fill);
            }
            if (m.screenShare && gemShareText) {
                tCompact.setColor(Color.WHITE);
                c.drawText(ell(L.t("Ekran paylaşımında"), tCompact, r.right - (ccx + rad + 8 * d) - 6 * d), ccx + rad + 8 * d, baseline(ccy, tCompact), tCompact);
            }
            return;
        }
        if (m.type == Act.LOWBAT) {
            // düşük pil: parlaklığı %10 ile %100 arasında gidip gelen kırmızı halka
            float a = 0.1f + 0.9f * (0.5f + 0.5f * (float) Math.sin(t / 500.0));
            stroke.setStrokeWidth(sw);
            stroke.setColor(withAlpha(0xFFFF453A, a));
            c.drawCircle(ccx, ccy, rad, stroke);
            return;
        }
        if (m.type == Act.MIC && m.cam && (hub.micActive || "demoBoth".equals(m.key))) {
            // kamera ve mikrofon birlikte: %10'luk kırmızı ve mavi parçalar, ayarlanan hızda döner
            float rot = (t / 1000f * camSpin) % 360f;
            stroke.setStrokeWidth(sw);
            android.graphics.Paint.Cap cap = stroke.getStrokeCap();
            stroke.setStrokeCap(android.graphics.Paint.Cap.BUTT);
            float seg = camSeg * 3.6f;
            int i = 0;
            for (float a0 = 0; a0 < 360f; a0 += seg, i++) {
                stroke.setColor(i % 2 == 0 ? micColor : camColor);
                c.drawArc(tmp, -90 + rot + a0, Math.min(seg, 360f - a0) + 0.5f, false, stroke);
            }
            stroke.setStrokeCap(cap);
            return;
        }
        if (m.type == Act.MIC) {
            boolean pz = m.cam ? camPulse : micPulse;
            // nabız saydamlıkla değil kalınlıkla: halka hep tam opak
            float k = pz ? 1f + 0.18f * (0.5f + 0.5f * (float) Math.sin(t / 300.0)) : 1f;
            stroke.setStrokeWidth(sw * k);
            stroke.setColor((m.cam ? camColor : micColor) | 0xFF000000);
            c.drawCircle(ccx, ccy, rad, stroke);
            return;
        }
        // konuşan taraf hafifçe kalınlaşıp incelir, susunca normale döner; ölçülemeyen taraf sabit durur
        float mineT = Math.max(0f, hub.myLevel()), otherT = Math.max(0f, hub.otherLevel());
        boolean meMuted = m.appMuted == 1;
        if (m.voip) otherT = 0f; // internet aramasında karşı taraf ayrı ölçülemiyor: mikrofon ikisini de duyar
        // ses ölçme kaldırıldı: halka sabit
        if (meMuted) mineT = 0f;
        // tek seferde bir taraf konuşur: karşı tarafın sesi baskınsa mikrofona gelen yankı yeşili oynatmasın, tersi de
        if (!m.voip && otherT > 0.08f && otherT >= mineT * 0.7f) mineT = 0f;
        else if (mineT > 0.05f) otherT *= Math.max(0f, 1f - mineT * 1.6f);
        smMine += (mineT - smMine) * 0.18f;
        smOther += (otherT - smOther) * 0.18f;
        if (callSolo) {
            // tek renk: halka hep aynı kalınlıkta
            stroke.setStrokeWidth(sw);
            stroke.setColor(withAlpha(callMine, popA));
            c.drawCircle(ccx, ccy, rad, stroke);
            drawCallPhoto(c, m, r, ccx, ccy, rad, dia);
            return;
        }
        // konuşan tarafın rengi kendi yanından öbür yana doğru uzar (sesi arttıkça daha çok), susunca yerine döner;
        // halka dışa doğru kalınlaşmaz
        if (true) {
            // aramada iki renkli halka sabit; solda sessize al düğmesi
            boolean muted = m.appMuted >= 0 ? m.appMuted == 1 : hub.micMuted();
            int mc = muted ? darken(callMine, 0.45f) : callMine;
            stroke.setStrokeWidth(sw);
            stroke.setColor(withAlpha(mc, popA));
            c.drawArc(tmp, -90, 180, false, stroke);   // yeşil (sen)
            stroke.setColor(withAlpha(callOther, popA));
            c.drawArc(tmp, 90, 180, false, stroke);    // kırmızı (karşı taraf)
            drawCallPhoto(c, m, r, ccx, ccy, rad, dia);
            drawCallMute(c, m, r, ccx, ccy, rad, dia, muted);
            return;
        }
        // iki taraf birbirinden bağımsız uzar (biri öbürünü götürmez); sesi yüksek olan üstte çizilir
        float extM = Math.min(85f, 90f * smMine * callSens), extO = Math.min(85f, 80f * smOther * callSens); // hassaslık ayarı
        int mineCol = meMuted ? darken(callMine, 0.45f) : callMine;
        stroke.setStrokeWidth(sw);
        boolean mineTop = smMine >= smOther;
        for (int pass = 0; pass < 2; pass++) {
            boolean drawMine = (pass == 0) != mineTop;
            if (drawMine) {
                stroke.setColor(withAlpha(mineCol, popA));
                c.drawArc(tmp, -90 - extM, 180 + 2 * extM, false, stroke);   // sağ taraf (sen)
            } else {
                stroke.setColor(withAlpha(callOther, popA));
                c.drawArc(tmp, 90 - extO, 180 + 2 * extO, false, stroke);    // sol taraf (karşı taraf)
            }
        }
        drawCallPhoto(c, m, r, ccx, ccy, rad, dia);
    }

    /** Kartın düğmeleri içinde cevapla / reddet / kapat düğmesinin sırası (yoksa -1) */
    private static int btnIndex(Act m, String... words) {
        for (int i = 0; m.btns != null && i < m.btns.size(); i++) {
            String l = L.orig(m.btns.get(i).label).toLowerCase(new Locale("tr"));
            for (String w : words) if (l.contains(w) && !m.btns.get(i).needsText()) return i;
        }
        return -1;
    }

    /** Gelen (henüz cevaplanmamış) arama */
    private boolean ringingCall(Act m) {
        return m != null && m.type == Act.CALL && m.base == 0 && btnIndex(m, "cevap", "answer", "yanıtla", "aç") >= 0;
    }

    private float inBtn() {
        return 52 * d;
    }

    /** Gelen arama: kameranın etrafında büyüyen halka, solda kırmızı reddet, sağda büyük yeşil cevapla, altta arayanın fotoğrafı ve adı */
    private boolean ringingNow(Act m) {
        return m != null && m.type == Act.CALL && m.base == 0 && btnIndex(m, "cevap", "answer", "yanıtla", "aç") >= 0;
    }

    private void drawIncoming(Canvas c, Act m, RectF r, long t, boolean hits) {
        float p = 14 * d;
        float bz = inBtn();
        float cy = host != null ? camY() : r.top + now[5] + idleH / 2f; // kameranın merkezi
        float ccx = host != null ? camX() : r.centerX();
        // halka: kameradan büyüyüp nabız gibi atar
        float sw = ringW(Act.CALL) * 1.2f;
        float base = camR + ringGap(Act.CALL) + sw / 2f;
        float pulse = 1f + 0.12f * (0.5f + 0.5f * (float) Math.sin(t / 1000.0 * Math.PI * 2 * 0.9 * inPulseSpd));
        float grow = Math.min(1f, (t - contentStart) / 380f);
        float rad = base * (0.7f + 0.3f * grow) * pulse;
        float rot = inSpin > 0 ? (t / 1000f * inSpin) % 360f : 0f; // gelen aramada halka döner
        stroke.setStrokeWidth(sw);
        stroke.setColor(callMine | 0xFF000000);
        c.drawArc(tmp2(ccx, cy, rad), -90 + rot, 180, false, stroke);
        stroke.setColor(callOther | 0xFF000000);
        c.drawArc(tmp2(ccx, cy, rad), 90 + rot, 180, false, stroke);
        // düğmeler
        int ans = btnIndex(m, "cevap", "answer", "yanıtla", "aç");
        int dec = btnIndex(m, "reddet", "decline", "kapat", "hang", "bitir", "end");
        float ly = Math.max(cy, r.top + bz * 0.6f + 10 * d); // düğmeler ekranın üstünden taşmasın
        float lx = r.left + p + bz / 2f, rxx = r.right - p - bz * 0.6f;
        fill.setColor(0xFFE5483D);
        c.drawCircle(lx, ly, bz / 2f, fill);
        Icons.draw(c, Icons.PHONE_DOWN, lx, ly, bz * 0.5f, Color.WHITE, 0);
        float az = bz * 1.2f;
        float ap = 1f + 0.05f * (float) Math.sin(t / 200.0);
        fill.setColor(0xFF2FB862);
        c.drawCircle(rxx, ly, az / 2f * ap, fill);
        Icons.draw(c, Icons.PHONE, rxx, ly, az * 0.5f, Color.WHITE, 0);
        // arayanın fotoğrafı ve adı
        // fotoğraf ve ad, düğmelerin altında kalan boşluğun ortasında
        float below = ly + az / 2f;
        float py = Math.max(below + 18 * d, below + (r.bottom - below) / 2f);
        float ph = 36 * d * Math.max(0.8f, Math.min(1.6f, inH));
        Drawable phd = m.bigIcon != null ? m.bigIcon : m.appIcon;
        String name = m.title == null || m.title.isEmpty() ? L.t("Gelen arama") : m.title;
        TextPaint np = tp(tTitle);
        np.setColor(Color.WHITE);
        float maxW = r.width() - 2 * p - ph - 10 * d;
        String nm = ell(name, np, maxW);
        float tw = np.measureText(nm);
        float total = ph + 10 * d + tw;
        float sx = r.centerX() - total / 2f;
        drawAppIcon(c, phd, sx + ph / 2f, py, ph);
        c.drawText(nm, sx + ph + 10 * d, baseline(py, np), np);
        if (hits) {
            hitBtns[0].set(lx - bz / 2f - 6 * d, ly - bz / 2f - 6 * d, lx + bz / 2f + 6 * d, ly + bz / 2f + 6 * d);
            btnCodes[0] = dec >= 0 ? dec : -92;
            hitBtns[1].set(rxx - az / 2f - 6 * d, ly - az / 2f - 6 * d, rxx + az / 2f + 6 * d, ly + az / 2f + 6 * d);
            btnCodes[1] = ans >= 0 ? ans : -93;
            btnCount = 2;
            hitOpen.set(r.left, py - ph / 2f - 4 * d, r.right, r.bottom);
            hitClose.setEmpty();
            hitPrev.setEmpty();
            hitPlay.setEmpty();
            hitNext.setEmpty();
            hitBar.setEmpty();
        }
    }

    private final RectF tmp2r = new RectF();

    private RectF tmp2(float cx, float cy, float rad) {
        tmp2r.set(cx - rad, cy - rad, cx + rad, cy + rad);
        return tmp2r;
    }

    /** Aramada sağda arayanın fotoğrafı */
    final RectF hitMute = new RectF();

    /** Aramada adanın solundaki sessize al düğmesi: açıkken beyaz mikrofon, sessizdeyken kırmızı ve çizgili */
    private void drawCallMute(Canvas c, Act m, RectF r, float ccx, float ccy, float rad, float dia, boolean muted) {
        hitMute.setEmpty();
        if (!(m.base > 0 || m.voip)) return;
        float bz = dia * 0.86f;
        float bx = ccx - dia / 2f - 8 * d - bz / 2f + 4 * d;
        if (bx - bz / 2f < r.left - 1) bx = r.left + bz / 2f + 2 * d;
        fill.setColor(0xFF000000);
        c.drawCircle(bx, ccy, bz / 2f, fill);
        stroke.setStrokeWidth(1f * d);
        stroke.setColor(0xFF3A3B42);
        c.drawCircle(bx, ccy, bz / 2f - 0.5f * d, stroke);
        Icons.draw(c, Icons.MIC, bx, ccy, bz * 0.42f, muted ? 0xFFFF453A : Color.WHITE, 0);
        if (muted) {
            stroke.setStrokeWidth(2f * d);
            stroke.setColor(Color.WHITE);
            c.drawLine(bx - bz * 0.26f, ccy - bz * 0.26f, bx + bz * 0.26f, ccy + bz * 0.26f, stroke);
        }
        hitMute.set(bx - bz / 2f - 6 * d, r.top - 8 * d, bx + bz / 2f + 4 * d, r.bottom + 8 * d);
    }

    private void drawCallPhoto(Canvas c, Act m, RectF r, float ccx, float ccy, float rad, float dia) {
        float photo = dia * 0.86f * cPhotoS;
        float px = r.right - 2 * d - photo / 2f;
        if (callPhoto && px - photo / 2f > ccx + rad + 2 * d) {
            Drawable ph = m.bigIcon != null ? m.bigIcon : m.appIcon;
            drawAppIcon(c, ph, px, ccy, photo);
        }
    }

    /** Sahnenin şu anki görünümü: 0 normal, 1 kamera halkası (mikrofon/arama), 2 sadece indirme halkası */
    private int liveLook(Hub.Scene s) {
        if (s == null || s.mode != M_COMPACT || s.main == null) return 0;
        Act m = s.main;
        if (m.type == Act.MIC && !hub.intro(m)) return 1;
        if (m.type == Act.GEMINI || m.type == Act.SHARE) return 1;
        if (m.type == Act.LOWBAT && m.lowRing) return 1;
        if (m.type == Act.CALL && callRing && (m.base > 0 || m.voip) && (callPop || !hub.intro(m))) return 1;
        if (ringMode(s) && hub.ringOnly(m)) return 2;
        return 0;
    }

    /** Geçiş sırasında eski sahne kendi görünümünü korur */
    private int look(Hub.Scene s) {
        return s.look >= 0 ? s.look : liveLook(s);
    }

    /** Mikrofon ya da arama, giriş animasyonu bittikten sonra */
    private boolean camMode(Hub.Scene s) {
        return s.mode == M_COMPACT && s.main != null && look(s) == 1;
    }

    private boolean ringMode(Hub.Scene s) {
        return s.mode == M_COMPACT && s.main != null && s.main.type == Act.PROGRESS && progStyle == 0;
    }

    private float expandedHeight(Act m, float w) {
        float p = 18 * d;
        if (m == null) return 100 * d;
        switch (m.type) {
            case Act.MEDIA:
                return mediaH;
            case Act.GEMINI:
                return p + 46 * d + 18 * d + 56 * d + p;
            case Act.NAV:
                return p + 46 * d + 16 * d + (nav3d || m.navAsking ? 128 * d : 0) + extraRow(m) + p;
            case Act.NOTIF: {
                StaticLayout l = notifLayout(m, (int) (w - 2 * p));
                return p + 44 * d + 12 * d + (l != null ? l.getHeight() : 0) + 14 * d + 36 * d + p + extraRow(m);
            }
            case Act.CHARGE:
                return p + 50 * d + 16 * d + 8 * d + 16 * d + 36 * d + p;
            case Act.PROGRESS:
                return p + 46 * d + 16 * d + 6 * d + 14 * d + p + extraRow(m);
            case Act.CALL:
                return p + 46 * d + 16 * d + 56 * d + p;
            case Act.TIMER:
                return p + 46 * d + 16 * d + p + (isOwn(m) ? 36 * d : extraRow(m));
            case Act.VOLUME:
                return p + 46 * d + 16 * d + 8 * d + 16 * d + 36 * d + p;
            case Act.INFO:
                return p + 46 * d + 18 * d + 8 * d + 16 * d + 36 * d + p;
            default:
                return p + 46 * d + 16 * d + 36 * d + p;
        }
    }

    /** Bildirimin kendi düğmeleri varsa ikinci düğme satırı */
    private float extraRow(Act m) {
        return m.btns != null && !m.btns.isEmpty() ? 44 * d : 0;
    }

    private boolean isOwn(Act m) {
        return "ownTimer".equals(m.key) || "ownWatch".equals(m.key);
    }

    private StaticLayout notifLayout(Act m, int w) {
        if (w <= 0) return null;
        if (notifLayoutAct == m && notifLayoutW == w && notifLayout != null) return notifLayout;
        String t = m.text == null ? "" : m.text;
        if (t.length() > 400) t = t.substring(0, 400) + "…";
        StaticLayout l = new StaticLayout(t, tBody, w, Layout.Alignment.ALIGN_NORMAL, 1.1f, 0, false);
        if (l.getLineCount() > 5) {
            int end = l.getLineEnd(4);
            String cut = t.substring(0, Math.max(0, end - 2)).trim() + "…";
            l = new StaticLayout(cut, tBody, w, Layout.Alignment.ALIGN_NORMAL, 1.1f, 0, false);
        }
        notifLayout = l;
        notifLayoutAct = m;
        notifLayoutW = w;
        return l;
    }

    private void applySize(float[] a, float[] b) {
        if (host == null) return;
        float bub = Math.max(a[4], b[4]) > 0.01f ? (6 * d + activeH) : 0;
        float maxW = Math.max(a[0], b[0]);
        float over = Math.abs(a[0] - b[0]) * 0.18f + 4 * d;
        int hw = Math.round(maxW / 2f + over + bub + pad() + Math.max(Math.abs(a[6]), Math.abs(b[6])));
        float maxH = Math.max(a[1], b[1]) + Math.abs(a[1] - b[1]) * 0.18f + 4 * d;
        if (cur != null && (cur.below != null || belowK > 0.01f)) {
            maxH += 64 * d; // navigasyonun altındaki bildirim şeridi
            hw = Math.max(hw, Math.round(Math.min(getWidth() - 24 * d, 300 * d) / 2f + pad()));
        }
        if (cur != null && cur.queued > 0) hw += Math.round(activeH + 20 * d); // sağdaki sayaç
        int hh = Math.round(maxH + 2 * pad());
        boolean touch = Math.max(a[3], b[3]) > 0.01f;
        host.requestSize(hw, hh, touch);
    }

    private static final float SHRINK_WAIT = 0.22f;

    /** 0..1 arası yumuşak geçiş */
    private static float smooth(float x) {
        x = Math.max(0f, Math.min(1f, x));
        return x * x * (3f - 2f * x);
    }

    private float spring(float t) {
        if (t >= 1f) return 1f;
        // yaylanma 0: hiç sekmeden oturur, 100: belirgin şekilde sekip oturur
        double z = 1.0 - bounce / 100.0 * 0.78;
        double w = Math.max(10.0, 4.8 / z);
        if (z >= 0.999) return (float) (1 - (1 + w * t) * Math.exp(-w * t));
        double wd = w * Math.sqrt(1 - z * z);
        return (float) (1 - Math.exp(-z * w * t) * (Math.cos(wd * t) + z / Math.sqrt(1 - z * z) * Math.sin(wd * t)));
    }

    private void step() {
        long t = SystemClock.uptimeMillis();
        float lin = Math.min(1f, (t - animStart) / (float) animDur);
        // küçülürken: önce eski içerik söner (ilk %22), sonra boyut değişir
        float sl = phased && shrinking ? Math.max(0f, (lin - SHRINK_WAIT) / (1f - SHRINK_WAIT)) : lin;
        float sp = spring(sl);
        float ease = 1f - (1f - sl) * (1f - sl);
        for (int i = 0; i < 3; i++) now[i] = Math.max(0, from[i] + (to[i] - from[i]) * sp);
        now[3] = from[3] + (to[3] - from[3]) * ease;
        now[4] = Math.max(0, from[4] + (to[4] - from[4]) * sp);
        now[5] = from[5] + (to[5] - from[5]) * sp;
        now[6] = from[6] + (to[6] - from[6]) * sp;
        if (lin >= 1f) {
            animating = false;
            System.arraycopy(to, 0, now, 0, 7);
            prev = null;
            if (!finalApplied) {
                finalApplied = true;
                applySize(to, to);
            }
        }
        // basma efekti
        press += (pressTo - press) * Math.min(0.8f, 0.35f * speed / 100f);
        if (Math.abs(pressTo - press) < 0.002f) press = pressTo;
    }

    // ------------------------------------------------------------------ çizim

    @Override
    protected void onDraw(Canvas c) {
        step();
        if (cur == null) return;
        long t = SystemClock.uptimeMillis();
        float pulse = 1f;
        if (pulseStart > 0) {
            float pt = (t - pulseStart) / (280f * 100f / speed);
            if (pt >= 1) pulseStart = 0;
            else pulse = 1f + 0.035f * (float) Math.sin(pt * Math.PI);
        }
        if (cur.mode != M_IDLE && ringingNow(cur.main) && inPulse > 0) {
            // gelen arama: ada nabız gibi büyüyüp küçülür
            pulse *= 1f + inPulse * (0.5f + 0.5f * (float) Math.sin(t / 1000.0 * Math.PI * 2 * 0.9 * inPulseSpd));
        }
        float sc = press * pulse;
        float w = now[0] * sc, h = now[1] * (1f - (1f - sc) * 0.4f), rad = Math.min(now[2] * sc, h / 2f);
        float alpha = Math.max(0, Math.min(1, now[3]));
        float cx = getWidth() / 2f + now[6];
        float top = pad() - now[5]; // üst kenar sabit: basınca kamera açığa çıkmaz
        // dönen kapak açısı
        long dtA = lastAngleT == 0 ? 0 : Math.min(40, t - lastAngleT);
        lastAngleT = t;
        if (isMediaPlaying(cur.main) || isMediaPlaying(cur.second)) artAngle = (artAngle + dtA * 0.06f) % 360f;
        r.set(cx - w / 2f, top, cx + w / 2f, top + h);
        island.set(r);
        // halka hâllerinde siyah zemin söner; ada görünmezken de güncellenir (takılı kalmasın)
        float bgTarget = ringOnlyLook(cur) ? 0f : 1f;
        if (Math.abs(bgK - bgTarget) < 0.02f) bgK = bgTarget;
        else bgK += (bgTarget - bgK) * 0.22f;

        if (alpha > 0.005f && w > 1 && h > 1) {
            int op = cur.main != null && cur.mode != M_IDLE && cur.main.type < 19 ? Math.round(eO[cur.main.type]) : opacity;
            int bgc = withAlpha(bg, op / 100f * alpha * bgK);
            Act m = cur.main;
            int ac = m != null ? colorOf(m) : accent;

            // kenar ışığı
            if (glow && m != null && cur.mode != M_IDLE && bgK > 0.05f) {
                float g = fx ? 0.55f + 0.35f * (float) Math.sin(t / 420.0) : 0.7f;
                stroke.setStrokeWidth(5 * d);
                stroke.setColor(withAlpha(ac, 0.16f * g * alpha));
                c.drawRoundRect(r, rad, rad, stroke);
                stroke.setStrokeWidth(1.3f * d);
                stroke.setColor(withAlpha(ac, 0.6f * g * alpha));
                tmp.set(r);
                tmp.inset(0.6f * d, 0.6f * d);
                c.drawRoundRect(tmp, rad, rad, stroke);
            }

            fill.setColor(bgc);
            c.drawRoundRect(r, rad, rad, fill);
            if (bgK < 0.99f && ringOnlyLook(cur) && r.width() > r.height() + 2 * d) {
                // halkanın yanında bir şey varsa (yüzde, fotoğraf): siyah zemin halkanın ortasından başlar,
                // halkanın dış kenarının dışında siyah kalmaz
                float rcx = host != null ? camX() : r.left + r.height() / 2f;
                fill.setColor(withAlpha(bg, op / 100f * alpha * (1f - bgK)));
                if (r.left < rcx - r.height() / 2f - 2 * d) {
                    c.drawRoundRect(r, rad, rad, fill); // iki yanda da bir şey var (sessize al düğmesi, fotoğraf): tam zemin
                } else {
                    tmp.set(rcx, r.top, r.right, r.bottom);
                    c.drawRoundRect(tmp, rad, rad, fill);
                    c.drawRect(rcx, r.top, Math.min(r.right, rcx + rad), r.bottom, fill);
                }
            }
            if (Hub.calibrating && host != null) {
                stroke.setStrokeWidth(1f);
                stroke.setColor(0xFF00E5FF);
                c.drawRoundRect(r, rad, rad, stroke);
            }

            // ikinci etkinlik baloncuğu
            bubbleR = 0;
            Hub.Scene bs = cur.second != null ? cur : (prev != null && prev.second != null ? prev : null);
            if (now[4] > 0.01f && bs != null) {
                float bd = activeH * sc * Math.min(1f, 0.4f + now[4] * 0.6f);
                float bxEnd = r.right + 6 * d + bd / 2f;
                float bxStart = r.right - bd / 2f;
                bubbleX = bxStart + (bxEnd - bxStart) * now[4];
                bubbleY = r.centerY();
                bubbleR = bd / 2f;
                fill.setColor(withAlpha(bg, opacity / 100f * alpha * Math.min(1f, now[4] * 1.5f)));
                c.drawCircle(bubbleX, bubbleY, bubbleR, fill);
                if (glow) {
                    stroke.setStrokeWidth(1.2f * d);
                    stroke.setColor(withAlpha(colorOf(bs.second), 0.5f * now[4]));
                    c.drawCircle(bubbleX, bubbleY, bubbleR - 0.6f * d, stroke);
                }
                int sv = c.save();
                path.reset();
                path.addCircle(bubbleX, bubbleY, bubbleR, Path.Direction.CW);
                c.clipPath(path);
                drawMini(c, bs.second, bubbleX, bubbleY, bubbleR * 2f, Math.min(1f, now[4]), t);
                c.restoreToCount(sv);
            }

            // içerik
            int sv = c.save();
            path.reset();
            path.addRoundRect(r, rad, rad, Path.Direction.CW);
            if (host != null && (ringOnlyLook(cur) || (prev != null && ringOnlyLook(prev)))) {
                // halka kameraya kilitli: ada geçiş sırasında küçükken de halka kesilmesin
                path.addCircle(camX(), camY(), camR + 30 * d, Path.Direction.CW);
            }
            c.clipPath(path);
            float ct = animating ? Math.min(1f, (t - animStart) / (float) animDur) : 1f;
            float oa, na;
            if (prev == null) {
                oa = 0f;
                na = 1f;
            } else if (shrinking) {
                // önce eski içerik söner, ada küçülür, en son yeni içerik belirir
                oa = 1f - smooth(ct / SHRINK_WAIT);
                na = smooth((ct - 0.62f) / 0.3f);
            } else {
                // büyürken: eski içerik hemen söner, ada büyürken yeni içerik yavaşça belirir
                oa = 1f - smooth(ct / 0.2f);
                na = smooth((ct - 0.3f) / 0.4f);
            }
            boolean closingRing = prev != null && prev.mode == M_COMPACT && ringOnlyLook(prev) && !hub.stillShown(prev.main);
            if (closingRing) {
                // halka bitti: sönmek yerine tepeden geri dönerek kapanır
                ringClosing = smooth(ct / (shrinking ? 0.8f : 0.6f));
                if (ringClosing < 0.999f) drawContent(c, prev, r, alpha, t, false);
                ringClosing = -1f;
            } else if (prev != null && oa > 0.01f) drawContent(c, prev, r, oa * alpha, t, false);
            if (na > 0.01f) drawContent(c, cur, r, na * alpha, t, true);
            c.restoreToCount(sv);
        }
        // Gemini halkası diğer etkinliğin üstünde: kameranın etrafında, içeriğin üstüne çizilir
        if (cur.ring != null && alpha > 0.005f && cur.mode != M_EXPANDED) {
            float gsw = ringW(Act.GEMINI);
            float gcx = host != null ? camX() : r.centerX(), gcy = host != null ? camY() : r.centerY();
            float grad = host != null ? ringRadFixed(Act.GEMINI) : ringRad(Act.GEMINI, Math.min(r.height(), activeH));
            drawGeminiRing(c, gcx, gcy, grad, gsw, t - cur.ring.since, t);
        }
        drawNavExtras(c, t);

        if (active && getVisibility() == VISIBLE) {
            if (animating || Math.abs(press - pressTo) > 0.001f || pulseStart > 0) postInvalidateOnAnimation();
            else if (needsAmbient(t)) postInvalidateOnAnimation(); // ekran yenilemesiyle eş: takılmadan akar
            else if (needsTick()) postInvalidateDelayed(500);
        }
    }

    private float bgK = 1f;

    /** Sadece halkanın göründüğü hâller: arama, mikrofon, kamera, düşük pil, şarj halkası, indirme halkası, mod halkası */
    private boolean ringOnlyLook(Hub.Scene s) {
        if (s == null || s.mode != M_COMPACT || s.main == null) return false;
        Act m = s.main;
        if (camMode(s)) return true;
        if (ringMode(s) && look(s) == 2) return true;
        if (m.type == Act.CHARGE && cRing) return true;
        return m.type == Act.MODE && modePhase(m) != 1;
    }

    private boolean needsAmbient(long t) {
        if (Math.abs(bgK - (ringOnlyLook(cur) ? 0f : 1f)) > 0.01f) return true;
        if (cur == null || cur.mode == M_IDLE) return false;
        Act m = cur.main;
        if (m != null && m.temporary()) return true;          // geri sayım halkası, simge animasyonları
        if (t - contentStart < 1500) return true;
        if (isMediaPlaying(m) || isMediaPlaying(cur.second)) return true; // dönen kapak
        if (m != null && (m.type == Act.MIC || m.type == Act.CALL || m.lowRing)) return true; // nabız / ses halkası
        if (m != null && m.type == Act.NAV && nav3d && cur.mode == M_EXPANDED) return true; // 3B yol akar
        if (m != null && m.type == Act.GEMINI) return true; // Gemini halkası
        if (cur.ring != null) return true; // üstteki Gemini halkası
        if (t - ringOpenAt < 1200) return true; // halka tepeden dönerek açılıyor
        if (sliding(t)) return true; // müzik kaydırma animasyonu
        if (belowK > 0.01f && belowK < 0.99f) return true; // alttaki şerit beliriyor / sönüyor
        if (m != null && m.type == Act.CHARGE && cRing && cRingGlow) return true; // şarj halkası parıltısı
        if (!fx) return false;
        if (glow) return true;
        if (isMediaPlaying(m) || isMediaPlaying(cur.second)) return true;
        if (m != null && m.type == Act.CHARGE) return true;
        return m != null && m.type == Act.PROGRESS && m.progress < 0;
    }

    private boolean isMediaPlaying(Act a) {
        return a != null && a.type == Act.MEDIA && a.playing;
    }

    private boolean needsTick() {
        if (cur == null) return false;
        return isTicking(cur.main) || isTicking(cur.second);
    }

    private boolean isTicking(Act a) {
        return a != null && (a.type == Act.TIMER || a.type == Act.CALL || a.type == Act.MEDIA);
    }

    private int colorOf(Act a) {
        if (a.type == Act.MEDIA && !artColor) return accent;
        if (a.type == Act.CHARGE) return sfAuto && hub.superFast() ? sfColor : chargeColor; // süper hızlı şarjda mavi
        return a.color != 0 ? a.color : accent;
    }

    private final Path wedge = new Path();
    private final RectF tmpW = new RectF();
    private String ringOpenKey;
    private long ringOpenAt, ringLastT;
    private float ringClosing = -1f; // eski halka kapanıyor: 0..1

    private void drawContent(Canvas c, Hub.Scene s, RectF r, float a, long t, boolean isCur) {
        if (a <= 0.01f || s.main == null) return;
        float lL = r.left, lT = r.top, lR = r.right, lB = r.bottom;
        if (host != null && ringOnlyLook(s)) { // halka kameraya kilitli: katman kamera çevresini de kapsasın
            float e = camR + 30 * d;
            lL = Math.min(lL, camX() - e);
            lT = Math.min(lT, camY() - e);
            lR = Math.max(lR, camX() + e);
            lB = Math.max(lB, camY() + e);
        }
        int sv = a >= 0.995f ? c.save() : c.saveLayerAlpha(lL, lT, lR, lB, Math.round(a * 255));
        Act m = s.main;
        if (m != null && m.type == Act.MEDIA && (s.mode == M_COMPACT || s.mode == M_EXPANDED)) {
            // müzikte kaydırma: içerik parmakla gelir, şarkı değişince bir yana kayıp öbür yandan girer
            float[] so = slideNow(t, r.width());
            if (so[0] != 0f || so[1] < 1f) {
                c.clipRect(r);
                c.translate(so[0], 0);
                if (so[1] < 0.99f) c.saveLayerAlpha(r.left - Math.abs(so[0]), r.top, r.right + Math.abs(so[0]), r.bottom,
                        Math.round(Math.max(0f, so[1]) * 255));
            }
        }
        switch (s.mode) {
            case M_COMPACT:
                if (ringOnlyLook(s)) {
                    // bütün halkalar: tepeden saat yönünde dönerek açılır, kapanırken tepeden geri (sola) dönerek kapanır
                    float sweep = 360f;
                    if (!isCur && ringClosing >= 0f) sweep = 360f * (1f - ringClosing);
                    else if (isCur) {
                        String k = keyOf(m);
                        if (!k.equals(ringOpenKey)) {
                            if (t - ringLastT > 250) ringOpenAt = t;
                            ringOpenKey = k;
                        }
                        ringLastT = t;
                        float od = 750f * 100f / speed;
                        float k2 = Math.min(1f, (t - ringOpenAt) / od);
                        sweep = 360f * (1f - (1f - k2) * (1f - k2));
                    }
                    if (sweep < 359.5f) {
                        float wcx = host != null ? camX() : (m.type == Act.CALL ? r.left + r.height() / 2f : r.centerX());
                        float wcy = host != null ? camY() : r.centerY();
                        float R = Math.max(r.width(), r.height()) * 2f + 60 * d;
                        wedge.reset();
                        wedge.moveTo(wcx, wcy);
                        tmpW.set(wcx - R, wcy - R, wcx + R, wcy + R);
                        wedge.arcTo(tmpW, -90f, Math.max(0.1f, sweep), false);
                        wedge.close();
                        c.clipPath(wedge);
                    }
                }
                drawCompact(c, m, r, t, look(s));
                break;
            case M_BANNER:
                if (m.type == Act.CHARGE) drawChargeBanner(c, m, r, t);
                else drawBanner(c, m, r, t);
                break;
            case M_EXPANDED:
                if (hub.smallCard(m) && !(inNew && ringingCall(m))) drawSmallCard(c, m, r, t);
                else if (m.type == Act.MEDIA) drawMediaExpanded(c, m, r, t, isCur);
                else if (m.type == Act.GEMINI) drawGeminiExpanded(c, m, r, t, isCur);
                else if (m.type == Act.NOTIF) drawNotifExpanded(c, m, r, isCur);
                else if (inNew && ringingCall(m)) drawIncoming(c, m, r, t, isCur);
                else if (m.type == Act.CHARGE || m.type == Act.TIMER || m.type == Act.CALL || m.type == Act.PROGRESS || m.type == Act.NAV || m.type == Act.SHARE)
                    drawLiveExpanded(c, m, r, t, isCur);
                else drawMiscExpanded(c, m, r, t, isCur);
                break;
            default:
                break;
        }
        c.restoreToCount(sv);
    }

    // ---- küçük (kompakt) görünüm

    private void drawCompact(Canvas c, Act m, RectF r, long t, int lk) {
        float h = r.height();
        float iz = h * 0.66f;
        float lx = r.left + h / 2f + h * 0.08f, cy = r.centerY();
        float rx = r.right - h / 2f - h * 0.08f;
        int col = colorOf(m);
        float at = Math.min(1f, (t - contentStart) / (900f * 100f / speed));
        tCompact.setColor(col);
        if (m.lowRing && lk == 1) {
            drawCamRing(c, m, r, t);
            return;
        }
        if (m.type == Act.GEMINI || m.type == Act.SHARE) { // her zaman kameraya oturan halka (Gemini, ekran paylaşımı)
            drawCamRing(c, m, r, t);
            return;
        }
        if (m.type == Act.MIC || m.type == Act.CALL) {
            boolean cam = lk == 1;
            if (cam) {
                drawCamRing(c, m, r, t);
                return;
            }
            if (m.type == Act.MIC) {
                // giriş: mikrofon simgesi ve yazı
                float pm = 1f + 0.08f * (float) Math.sin(t / 220.0);
                Icons.draw(c, m.cam ? Icons.CAMERA : Icons.MIC, lx, cy, iz * 0.7f * pm, m.cam ? camColor : col, 0);
                tCompact.setColor(Color.WHITE);
                textRight(c, m.cam ? L.t("Kamera") : L.t("Mikrofon"), rx + h * 0.2f, cy, tCompact);
                return;
            }
        }
        switch (m.type) {
            case Act.MEDIA: {
                if (musicTiny) {
                    float dia = ringDia();
                    float pz = dia * 0.42f * mPlay, az = dia * 0.78f * mArt;
                    float pcx = r.centerX() - dia / 2f - mGap - pz / 2f - 2 * d;
                    float acx = r.centerX() + dia / 2f + mGap + az / 2f + 2 * d;
                    Icons.draw(c, m.playing ? Icons.PAUSE : Icons.PLAY, pcx, cy, pz, Color.WHITE, 0);
                    hitCompactPlay.set(r.left - 8 * d, r.top - 8 * d, r.centerX() - dia / 2f, r.bottom + 8 * d);
                    drawArtCircle(c, m, acx, cy, az);
                    break;
                }
                Icons.draw(c, m.playing ? Icons.PAUSE : Icons.PLAY, lx, cy, iz * 0.62f, Color.WHITE, 0);
                hitCompactPlay.set(lx - h * 0.7f, r.top - 6 * d, lx + h * 0.7f, r.bottom + 6 * d);
                drawArtCircle(c, m, rx, cy, iz);
                if (fx && m.playing) drawEq(c, rx - iz / 2f - 8 * d, cy, h * 0.4f, col, true, t);
                break;
            }
            case Act.CHARGE: {
                if (cRing) {
                    float dia = cRingDia();
                    float ccx = host != null ? camX() : r.left + r.height() / 2f;
                    float sw = cRingW;
                    float rad = host != null ? ringRadFixed(Act.CHARGE) : ringRad(Act.CHARGE, r.height());
                    if (host != null) cy = camY();
                    col = sfAuto && hub.superFast() ? sfColor : cRingColor;
                    float glowA = 1f; // halka opak; parıltı kalınlıkla
                    float glowK = cRingGlow ? 1f + 0.15f * (0.5f + 0.5f * (float) Math.sin(t / 420.0)) : 1f;
                    float sweep = 360 * Math.max(0.03f, Math.min(1f, m.progress));
                    tmp.set(ccx - rad, cy - rad, ccx + rad, cy + rad);
                    // düz uçlu çizgi: yuvarlak uç, halkanın başında ve sonunda çıkıntı yapıyordu
                    stroke.setStrokeCap(Paint.Cap.BUTT);
                    // parıltı: halkanın kendisi yavaşça parlayıp söner; ayrı, daha kalın bir çizgi yok (halkayı kalın gösteriyordu)
                    stroke.setStrokeWidth(sw);
                    stroke.setColor(darken(col, 0.3f)); // iz: opak, rengin koyusu
                    c.drawCircle(ccx, cy, rad, stroke);
                    stroke.setColor(withAlpha(col, glowA));
                    stroke.setStrokeWidth(sw * glowK);
                    ringArc(c, tmp, -90, sweep, sw, rad);
                    stroke.setStrokeCap(Paint.Cap.ROUND);
                    if (cRingPct) {
                        TextPaint sp = tp(tCompact);
                        sp.setTextSize(Math.min(12f * d, r.height() * 0.42f));
                        sp.setColor(col);
                        String pc = m.side;
                        float tw = sp.measureText(pc);
                        float avail = r.right - (ccx + dia / 2f) - 2 * d;
                        if (tw > avail) sp.setTextSize(sp.getTextSize() * avail / tw);
                        c.drawText(pc, r.right - 3 * d - sp.measureText(pc), baseline(cy, sp), sp);
                    }
                    break;
                }
                if (chargeStyle == 2) fillWave(c, r, Math.max(0, m.progress), col, t);
                float s = fx ? 1f + 0.06f * (float) Math.sin(t / 380.0) : 1f;
                if (chargeStyle == 1) {
                    drawRing(c, lx, cy, iz * 0.38f, Math.max(0, m.progress), col, t);
                    Icons.draw(c, Icons.BOLT, lx, cy, iz * 0.42f * s, col, 0);
                } else {
                    Icons.draw(c, Icons.BOLT, lx, cy, iz * 0.82f * s, chargeStyle == 2 ? Color.WHITE : col, 0);
                }
                if (chargePct) {
                    tCompact.setColor(chargeStyle == 2 ? Color.WHITE : col);
                    textRight(c, m.side, rx + h * 0.2f, cy, tCompact);
                } else {
                    Icons.battery(c, rx, cy, h * 0.55f, Math.max(0, m.progress), 0xFF9A9DA8, col);
                }
                break;
            }
            case Act.TIMER:
            case Act.CALL:
                Icons.draw(c, m.icon, lx, cy, iz * 0.8f, col, m.type == Act.CALL ? 0 : (System.currentTimeMillis() % 60000) / 60000f);
                textRight(c, chrono(m), rx + h * 0.2f, cy, tCompact);
                break;
            case Act.MODE:
                drawMode(c, m, r, t);
                break;
            case Act.NAV:
                drawNavArrow(c, m, lx, cy, iz * 0.9f, col);
                tCompact.setColor(Color.WHITE);
                textRight(c, m.side, rx + h * 0.2f, cy, tCompact);
                break;
            case Act.PROGRESS:
                if (progStyle == 0) {
                    drawCameraRing(c, m, r, t);
                } else {
                    drawAppIcon(c, m.appIcon, lx, cy, iz);
                    drawRing(c, rx, cy, h * 0.27f, m.progress, col, t);
                }
                break;
            case Act.VOLUME: {
                Icons.draw(c, Icons.VOLUME, lx, cy, iz * 0.75f, Color.WHITE, 0);
                float bl = lx + h * 0.55f, br = r.right - h * 0.5f;
                drawBar(c, bl, br, cy, 5 * d, m.progress, col);
                break;
            }
            case Act.INFO: {
                tCompact.setColor(Color.WHITE);
                String time = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
                c.drawText(time, r.left + h * 0.55f, baseline(cy, tCompact), tCompact);
                int lv = hub.level();
                String p = lv >= 0 ? "%" + lv : "";
                tCompact.setColor(hub.charging() ? 0xFF5BE38C : lv >= 0 && lv <= 20 ? 0xFFFF5A4E : Color.WHITE);
                float tw = tCompact.measureText(p);
                c.drawText(p, rx + h * 0.2f - tw, baseline(cy, tCompact), tCompact);
                Icons.battery(c, rx + h * 0.2f - tw - h * 0.55f, cy, h * 0.55f, Math.max(0, lv) / 100f, 0xFF9A9DA8,
                        hub.charging() ? 0xFF5BE38C : lv <= 20 ? 0xFFFF5A4E : Color.WHITE);
                break;
            }
            case Act.UNLOCK: {
                // kameranın altında kilit, açılma animasyonuyla
                float drop = r.height() - idleH;
                if (drop < 6 * d) break;
                float ly = r.top + idleH + drop / 2f - 2 * d;
                float ls = Math.min(drop * 0.72f, r.width() * 0.55f);
                Icons.draw(c, Icons.LOCK, r.centerX(), ly, ls, Color.WHITE, ease(Math.max(0f, Math.min(1f, (at - 0.05f) * 4f)))); // kilit hızlı açılır
                break;
            }
            case Act.MIC:
                break;
            case Act.AUDIO: {
                Icons.draw(c, m.icon, lx, cy, iz * 0.75f, col, 0);
                float sw = tCompact.measureText(m.side);
                c.drawText(m.side, rx + h * 0.2f - sw, baseline(cy, tCompact), tCompact);
                TextPaint tp = tp(tCompact);
                tp.setColor(Color.WHITE);
                float avail = (rx + h * 0.2f - sw - 8 * d) - (lx + h * 0.5f);
                c.drawText(ell(m.title, tp, avail), lx + h * 0.5f, baseline(cy, tp), tp);
                break;
            }
            case Act.RINGER:
            case Act.LOWBAT:
                Icons.draw(c, m.icon, lx, cy, iz * 0.78f, col, m.type == Act.RINGER ? at : 0);
                textRight(c, m.side, rx + h * 0.2f, cy, tCompact);
                break;
            default:
                drawAppIcon(c, m.appIcon, lx, cy, iz);
                break;
        }
    }

    /** Baloncuk içindeki küçük simge */
    // ---- navigasyon açıkken bildirimler: altta şerit, sağda sayaç
    final RectF hitBelow = new RectF(), hitQueue = new RectF();
    private float belowK;
    private Act belowShown;

    private void drawNavExtras(Canvas c, long t) {
        hitBelow.setEmpty();
        hitQueue.setEmpty();
        if (cur == null) return;
        Act b = cur.below;
        if (b != null) belowShown = b;
        float target = b != null ? 1f : 0f;
        belowK += (target - belowK) * 0.25f;
        if (Math.abs(belowK - target) < 0.01f) belowK = target;
        RectF ir = island;
        if (belowK > 0.01f && belowShown != null) {
            Act m = belowShown;
            float bw = Math.max(ir.width(), Math.min(getWidth() - 24 * d, 300 * d));
            float bh = 52 * d;
            float cx = ir.centerX();
            float top = ir.bottom + 8 * d - (1f - belowK) * 10 * d;
            tmp.set(cx - bw / 2f, top, cx + bw / 2f, top + bh);
            int sv = c.saveLayerAlpha(tmp.left - 2, tmp.top - 2, tmp.right + 2, tmp.bottom + 2, Math.round(belowK * 255));
            fill.setColor(withAlpha(bg, opacity / 100f));
            c.drawRoundRect(tmp, bh / 2f, bh / 2f, fill);
            float iz = bh - 16 * d, ix = tmp.left + 10 * d + iz / 2f, cy = tmp.centerY();
            drawAppIcon(c, m.bigIcon != null ? m.bigIcon : m.appIcon, ix, cy, iz);
            float tx = ix + iz / 2f + 10 * d, tw = tmp.right - 18 * d - tx;
            TextPaint tp = tp(tTitle);
            tp.setColor(Color.WHITE);
            String title = m.title == null ? "" : m.title;
            String sub = m.text == null ? "" : m.text.replace('\n', ' ');
            if (sub.isEmpty()) c.drawText(ell(title, tp, tw), tx, baseline(cy, tp), tp);
            else {
                c.drawText(ell(title, tp, tw), tx, baseline(cy - 9 * d, tp), tp);
                c.drawText(ell(sub, tBody, tw), tx, baseline(cy + 10 * d, tBody), tBody);
            }
            c.restoreToCount(sv);
            if (b != null) hitBelow.set(tmp);
        } else if (belowK <= 0.01f) {
            belowShown = null;
        }
        if (cur.queued > 0 && cur.mode != M_IDLE) {
            float bd = Math.max(26 * d, Math.min(ir.height(), activeH) * 0.9f);
            float x = ir.right + 8 * d + bd / 2f + (bubbleR > 0 ? bubbleR * 2f + 6 * d : 0f);
            float y = ir.top + Math.min(ir.height(), activeH) / 2f;
            fill.setColor(withAlpha(bg, opacity / 100f));
            c.drawCircle(x, y, bd / 2f, fill);
            fill.setColor(0xFF2E7BFF);
            c.drawCircle(x, y, bd / 2f - 3 * d, fill);
            String n = cur.queued > 9 ? "9+" : String.valueOf(cur.queued);
            TextPaint tp = tp(tCompact);
            tp.setColor(Color.WHITE);
            tp.setTextSize(13 * d);
            c.drawText(n, x - tp.measureText(n) / 2f, baseline(y, tp), tp);
            hitQueue.set(x - bd / 2f - 6 * d, y - bd / 2f - 6 * d, x + bd / 2f + 6 * d, y + bd / 2f + 6 * d);
        }
    }

    private void drawMini(Canvas c, Act m, float cx, float cy, float size, float a, long t) {
        if (m == null) return;
        int col = withAlpha(colorOf(m), a);
        float iz = size * 0.6f;
        switch (m.type) {
            case Act.MEDIA:
                drawArtCircle(c, m, cx, cy, size * 0.78f);
                break;
            case Act.CHARGE:
                Icons.draw(c, Icons.BOLT, cx, cy, iz, col, 0);
                break;
            case Act.PROGRESS:
                drawRing(c, cx, cy, size * 0.3f, m.progress, col, t);
                break;
            default:
                Icons.draw(c, m.icon, cx, cy, iz, col, 0);
        }
    }

    // ---- bildirim afişi

    private void drawBanner(Canvas c, Act m, RectF r, long t) {
        float h = r.height();
        float p = 12 * d;
        float iz = h - 2 * p;
        float ix = r.left + p + iz / 2f + 4 * d, cy = r.centerY();
        if (m.bigIcon != null) {
            drawAppIcon(c, m.bigIcon, ix, cy, iz);
            if (m.appIcon != null) {
                float bz = iz * 0.4f;
                fill.setColor(bg | 0xFF000000);
                c.drawCircle(ix + iz * 0.36f, cy + iz * 0.36f, bz / 2f + 1.5f * d, fill);
                drawAppIcon(c, m.appIcon, ix + iz * 0.36f, cy + iz * 0.36f, bz);
            }
        } else {
            drawAppIcon(c, m.appIcon, ix, cy, iz);
        }
        float tx = ix + iz / 2f + 12 * d;
        float ringR = 8 * d;
        float right = r.right - p - ringR * 2 - 10 * d;
        float avail = right - tx;
        c.drawText(ell(m.title, tTitle, avail), tx, cy - 3 * d, tTitle);
        c.drawText(ell(m.text.replace('\n', ' '), tBody, avail), tx, cy + tBody.getTextSize() + 1 * d, tBody);
        // kalan süre halkası
        if (m.until > 0 && m.tempTotal > 0) {
            float left = Math.max(0, Math.min(1f, (m.until - t) / (float) m.tempTotal));
            float rcx = r.right - p - ringR - 4 * d;
            stroke.setStrokeWidth(2.2f * d);
            stroke.setColor(0xFF3A3B42); // iz: opak koyu gri
            c.drawCircle(rcx, cy, ringR, stroke);
            stroke.setColor(colorOf(m));
            tmp.set(rcx - ringR, cy - ringR, rcx + ringR, cy + ringR);
            c.drawArc(tmp, -90, 360 * left, false, stroke);
        }
    }

    private void drawChargeBanner(Canvas c, Act m, RectF r, long t) {
        float h = r.height();
        float p = 14 * d;
        float cy = r.centerY();
        float age = Math.min(1f, (t - contentStart) / (1100f * 100f / speed));
        float lv = m.progress < 0 ? 0 : m.progress * ease(age);
        float bw = 46 * d;
        float bx = r.left + p + bw / 2f + 4 * d;
        int col = colorOf(m);
        if (chargeStyle == 2) fillWave(c, r, lv, col, t);
        chargeIcon(c, bx, cy, bw, lv, col, t);
        float tx = bx + bw / 2f + 14 * d;
        TextPaint big = tp(tBig);
        big.setTextSize(22 * d);
        big.setColor(chargeStyle == 2 ? Color.WHITE : col);
        String pct = chargePct ? "%" + Math.round(lv * 100) : "";
        float pw = big.measureText(pct);
        c.drawText(pct, r.right - p - 6 * d - pw, baseline(cy, big), big);
        float avail = r.right - p - pw - 16 * d - tx;
        c.drawText(ell(m.title, tTitle, avail), tx, cy - 3 * d, tTitle);
        c.drawText(ell(m.text, tBody, avail), tx, cy + tBody.getTextSize() + 1 * d, tBody);
    }

    // ---- genişletilmiş görünümler

    private void drawMediaExpanded(Canvas c, Act m, RectF r, long t, boolean hits) {
        float p = 18 * d;
        float az = Math.max(58 * d, Math.min(96 * d, 58 * d + (mediaH - 178 * d) * 0.5f));
        float ax = r.left + p, ay = r.top + p;
        int col = colorOf(m);
        drawArtCircle(c, m, ax + az / 2f, ay + az / 2f, az);
        float tx = ax + az + 14 * d;
        float eqW = 26 * d;
        float avail = r.right - p - eqW - 8 * d - tx;
        TextPaint tt = tp(tTitle);
        tt.setTextSize(16 * d);
        float ty = ay + az / 2f;
        c.drawText(ell(m.title, tt, avail), tx, ty - 4 * d, tt);
        c.drawText(ell(m.side, tBody, avail), tx, ty + tBody.getTextSize() + 2 * d, tBody);
        drawEq(c, r.right - p, ay + 16 * d, 18 * d, col, m.playing, t);

        // kontroller alt kenara bağlı: ada aşağı büyüdükçe birlikte iner
        float ky = r.bottom - p - 20 * d;
        float by = ky - 40 * d;
        String a = fmt(m.mediaPos()), b = m.durMs > 0 ? "-" + fmt(Math.max(0, m.durMs - m.mediaPos())) : "";
        float aw = tSmall.measureText("00:00") + 10 * d;
        float bl = r.left + p + aw, br = r.right - p - aw;
        float prog = m.durMs > 0 ? m.mediaPos() / (float) m.durMs : 0;
        drawBar(c, bl, br, by, 5 * d, prog, Color.WHITE);
        c.drawText(a, r.left + p, baseline(by, tSmall), tSmall);
        float bw = tSmall.measureText(b);
        c.drawText(b, r.right - p - bw, baseline(by, tSmall), tSmall);

        float kx = r.centerX();
        Icons.draw(c, Icons.PREV, kx - 76 * d, ky, 24 * d, Color.WHITE, 0);
        Icons.draw(c, m.playing ? Icons.PAUSE : Icons.PLAY, kx, ky, 30 * d, Color.WHITE, 0);
        Icons.draw(c, Icons.NEXT, kx + 76 * d, ky, 24 * d, Color.WHITE, 0);
        if (hits) {
            hitPrev.set(kx - 106 * d, ky - 24 * d, kx - 46 * d, ky + 24 * d);
            hitPlay.set(kx - 30 * d, ky - 26 * d, kx + 30 * d, ky + 26 * d);
            hitNext.set(kx + 46 * d, ky - 24 * d, kx + 106 * d, ky + 24 * d);
            hitBar.set(bl, by - 14 * d, br, by + 14 * d);
            hitOpen.set(ax, ay, r.right - p, ay + az); // kapağa / başlığa dokun: uygulamayı aç
            hitClose.setEmpty();
            btnCount = 0;
        }
    }

    private void drawNotifExpanded(Canvas c, Act m, RectF r, boolean hits) {
        float p = 18 * d;
        float iz = 44 * d;
        float ix = r.left + p + iz / 2f, iy = r.top + p + iz / 2f;
        drawAppIcon(c, m.bigIcon != null ? m.bigIcon : m.appIcon, ix, iy, iz);
        float tx = r.left + p + iz + 12 * d;
        float avail = r.right - p - tx;
        c.drawText(ell(m.title, tTitle, avail), tx, iy - 2 * d, tTitle);
        c.drawText(ell(m.side, tSmall, avail), tx, iy + tSmall.getTextSize() + 3 * d, tSmall);
        StaticLayout l = notifLayout(m, (int) (r.width() - 2 * p));
        float ly = r.top + p + iz + 12 * d;
        if (l != null) {
            int sv = c.save();
            c.translate(r.left + p, ly);
            l.draw(c);
            c.restoreToCount(sv);
            ly += l.getHeight();
        }
        actionRow(c, m, r, r.bottom - p - 36 * d, colorOf(m), hits, true);
    }

    private void drawLiveExpanded(Canvas c, Act m, RectF r, long t, boolean hits) {
        float p = 18 * d;
        float iz = m.type == Act.CHARGE ? 50 * d : 46 * d;
        float ix = r.left + p + iz / 2f, iy = r.top + p + iz / 2f;
        int col = colorOf(m);
        String big;
        if (m.type == Act.CHARGE) {
            if (chargeStyle == 2) fillWave(c, r, Math.max(0, m.progress), col, t);
            chargeIcon(c, ix, iy, iz, Math.max(0, m.progress), col, t);
            big = chargePct ? m.side : "";
        } else if (m.type == Act.NAV) {
            drawNavArrow(c, m, ix, iy, iz, col);
            big = m.side;
        } else {
            drawAppIcon(c, m.appIcon, ix, iy, iz);
            if (m.type == Act.PROGRESS) big = m.progress < 0 ? "…" : "%" + Math.round(m.progress * 100);
            else big = chrono(m);
        }
        TextPaint bp = tp(tBig);
        bp.setColor(col);
        float bw = bp.measureText(big);
        c.drawText(big, r.right - p - bw, baseline(iy, bp), bp);
        float tx = r.left + p + iz + 12 * d;
        float avail = r.right - p - bw - 12 * d - tx;
        c.drawText(ell(m.title, tTitle, avail), tx, iy - 2 * d, tTitle);
        c.drawText(ell(m.text, tBody, avail), tx, iy + tBody.getTextSize() + 2 * d, tBody);
        float y = r.top + p + iz + 16 * d;
        if (m.type == Act.CHARGE) {
            drawBar(c, r.left + p, r.right - p, y + 4 * d, 8 * d, Math.max(0, m.progress), col);
            customRow(c, r, y + 24 * d, col, new String[]{L.t("Pil kullanımı"), L.t("Kapat")}, new int[]{-31, -2}, -1, hits);
            return;
        }
        if (m.type == Act.PROGRESS) {
            drawBar(c, r.left + p, r.right - p, y + 3 * d, 6 * d, m.progress < 0 ? (t % 1500) / 1500f : m.progress, col);
            y += 20 * d;
        }
        if ("ownTimer".equals(m.key)) {
            customRow(c, r, y, col, new String[]{L.t("+10 sn"), L.t("+1 dk"), m.paused ? L.t("Devam") : L.t("Duraklat"), L.t("İptal")},
                    new int[]{-60, -61, -62, -63}, -1, hits);
            return;
        }
        if ("ownWatch".equals(m.key)) {
            customRow(c, r, y, col, new String[]{m.paused ? L.t("Başlat") : L.t("Duraklat"), L.t("Sıfırla"), L.t("Kapat")},
                    new int[]{-64, -65, -66}, -1, hits);
            return;
        }
        if (m.type == Act.CALL) {
            callRow(c, m, r, y, hits);
            return;
        }
        if (m.type == Act.NAV && m.navAsking) {
            navAsk(c, m, r, y, col, hits);
            return;
        }
        if (m.type == Act.NAV && nav3d) {
            tmp.set(r.left + p, y, r.right - p, y + 118 * d);
            int tm = (navTravelPref > 0 && navTravelPref < 5 && (m.key == null || !m.key.startsWith("demo"))) ? navTravelPref - 1 : m.travel;
            tm = Math.max(0, Math.min(3, tm));
            int env = navEnvG > 0 ? navEnvG - 1 : navEnvM[tm]; // Oto: ortam yolculuk tarzının kendi ayarından
            // hareket etmiyorsak sahne de durur: mesafe bir süre değişmezse hız sıfıra iner
            float base = NavScene.modeSpeed(tm);
            long still = tm == NavScene.T_WALK ? 30000 : tm == NavScene.T_BIKE ? 15000 : tm == NavScene.T_TRANSIT ? 12000 : 9000;
            boolean demo = m.key != null && m.key.startsWith("demo");
            boolean moving = demo || m.navMoveAt == 0 || SystemClock.uptimeMillis() - m.navMoveAt < still;
            float target = !moving ? 0f : m.navSpeed > 0 ? Math.max(base * 0.5f, Math.min(base * 1.6f, m.navSpeed)) : base;
            float fdt = navFrameAt == 0 ? 0f : Math.max(0f, Math.min(0.1f, (t - navFrameAt) / 1000f));
            navFrameAt = t;
            navVis += (target - navVis) * Math.min(1f, fdt * 2.2f);
            navDist += navVis * fdt;
            int shape = navShapeM[tm], vcol = navColM[tm];
            if (tm == NavScene.T_TRANSIT) {
                // araç: ayardan sabit ya da bildirimden; denemede Oto iken araçlar sırayla gösterilir
                int kind = navTKind >= 1 && navTKind <= 7 ? navTKind - 1
                        : demo ? (int) ((t / 3000) % 6) : (m.transitKind >= 0 ? m.transitKind : 0);
                shape = kind;
                vcol = kind < 6 ? navTCol[kind] : navColM[tm];
            }
            NavScene.draw(c, tmp, 14 * d, t, NavScene.direction(m.title, m.text), NavScene.meters(m.side),
                    vcol, shape, env, navRoadM[tm], col, d, tm, navDist, Math.min(1f, navVis / base));
            y += 128 * d;
        }
        actionRow(c, m, r, y, col, hits, false);
    }

    /** Bilinen düğmeler için yazı yerine simge */
    private static int iconFor(Act.Btn b) {
        if (b.needsText()) return 0;
        String l = L.orig(b.label).toLowerCase(new Locale("tr"));
        if (l.contains("duraklat") || l.contains("pause")) return Icons.PAUSE;
        if (l.contains("devam") || l.contains("resume") || l.contains("başlat") || l.contains("start")) return Icons.PLAY;
        if (l.contains("durdur") || l.contains("stop") || l.contains("sıfırla") || l.contains("reset")) return Icons.STOP;
        if (l.contains("iptal") || l.contains("cancel") || l.contains("kapat") || l.contains("dismiss")) return Icons.CLOSE;
        if (l.contains("reddet") || l.contains("decline") || l.contains("bitir") || l.contains("hang")) return Icons.PHONE_DOWN;
        if (l.contains("cevap") || l.contains("answer")) return Icons.PHONE;
        if (l.contains("sessiz") || l.contains("mute")) return Icons.MIC_OFF;
        if (l.contains("hoparlör") || l.contains("speaker")) return Icons.SPEAKER;
        return 0;
    }

    /** Arama kartı: yazı yerine simgeli yuvarlak düğmeler */
    private void callRow(Canvas c, Act m, RectF r, float y, boolean hits) {
        int answer = -1, decline = -1, hang = -1, mute = -1, speaker = -1;
        for (int i = 0; m.btns != null && i < m.btns.size(); i++) {
            String l = L.orig(m.btns.get(i).label).toLowerCase(new Locale("tr"));
            if (l.contains("cevap") || l.contains("answer") || l.contains("yanıtla") && !m.btns.get(i).needsText()) answer = i;
            else if (l.contains("reddet") || l.contains("decline")) decline = i;
            else if (l.contains("kapat") || l.contains("bitir") || l.contains("hang") || l.contains("end")) hang = i;
            else if (l.contains("sessiz") || l.contains("mute")) mute = i;
            else if (l.contains("hoparlör") || l.contains("speaker")) speaker = i;
        }
        int[] icons;
        int[] codes;
        int[] colors;
        if (answer >= 0) { // gelen arama
            icons = new int[]{Icons.PHONE_DOWN, Icons.PHONE};
            codes = new int[]{decline >= 0 ? decline : (hang >= 0 ? hang : -92), answer};
            colors = new int[]{0xFFE5483D, 0xFF2FB862};
        } else {
            boolean muted = m.appMuted >= 0 ? m.appMuted == 1 : hub.micMuted(), spk = hub.speakerOn();
            icons = new int[]{Icons.MIC, Icons.SPEAKER, Icons.PHONE_DOWN};
            codes = new int[]{mute >= 0 ? mute : -90, speaker >= 0 ? speaker : -91, hang >= 0 ? hang : (decline >= 0 ? decline : -92)};
            colors = new int[]{0xFF000000, 0xFF000000, 0xFFE5483D};
        }
        int n = icons.length;
        float bd = 52 * d;
        float span = r.width() - 2 * 18 * d;
        float gap = (span - n * bd) / Math.max(1, n - 1);
        if (n == 2) gap = Math.min(gap, 90 * d);
        float total = n * bd + (n - 1) * gap;
        float x0 = r.centerX() - total / 2f;
        for (int i = 0; i < n; i++) {
            float bx = x0 + i * (bd + gap) + bd / 2f, by = y + bd / 2f;
            fill.setColor(colors[i]);
            c.drawCircle(bx, by, bd / 2f, fill);
            if (answer < 0 && i == 0) {
                // mikrofon: açıkken siyah üstünde beyaz, kapalıyken siyah üstünde kırmızı mikrofon ve beyaz çizgi
                boolean muted = hub.micMuted();
                stroke.setStrokeWidth(1.2f * d);
                stroke.setColor(0x55FFFFFF);
                c.drawCircle(bx, by, bd / 2f - 0.6f * d, stroke);
                Icons.draw(c, Icons.MIC, bx, by, bd * 0.42f, muted ? 0xFFFF453A : Color.WHITE, 0);
                if (muted) {
                    float k = bd * 0.24f;
                    stroke.setStrokeWidth(2.4f * d);
                    stroke.setColor(Color.WHITE);
                    c.drawLine(bx - k, by - k, bx + k, by + k, stroke);
                }
            } else if (answer < 0 && i == 1) {
                // hoparlör: mikrofonla aynı tarz; kapalıyken beyaz, açıkken renkli simge
                boolean spkOn = hub.speakerOn();
                stroke.setStrokeWidth(1.2f * d);
                stroke.setColor(0x55FFFFFF);
                c.drawCircle(bx, by, bd / 2f - 0.6f * d, stroke);
                Icons.draw(c, Icons.SPEAKER, bx, by, bd * 0.42f, spkOn ? 0xFF4FC3FF : Color.WHITE, 0);
            } else {
                Icons.draw(c, icons[i], bx, by, bd * 0.42f, colors[i] == 0xFFFFFFFF ? Color.BLACK : Color.WHITE, 0);
            }
            if (hits && i < hitBtns.length) {
                hitBtns[i].set(bx - bd / 2f, by - bd / 2f, bx + bd / 2f, by + bd / 2f);
                btnCodes[i] = codes[i];
            }
        }
        if (hits) {
            btnCount = n;
            hitOpen.set(r.left, r.top, r.right, y - 4 * d); // başlığa dokun: arama uygulamasını aç
            hitClose.setEmpty();
            hitPrev.setEmpty();
            hitPlay.setEmpty();
            hitNext.setEmpty();
            hitBar.setEmpty();
        }
    }

    /**
     * Önce kaynak uygulamanın kendi düğmeleri (duraklat, iptal, cevapla, yanıtla...), altında Aç (+ Kapat).
     * code: -1 aç, -2 kapat, n: bildirim düğmesi
     */
    private void actionRow(Canvas c, Act m, RectF r, float y, int col, boolean hits, boolean withClose) {
        float p = 18 * d;
        float bh = 36 * d;
        float gap = 8 * d;
        int k = 0;
        TextPaint bt = tp(tCompact);
        bt.setTextSize(13.5f * d);
        if (m.btns != null && !m.btns.isEmpty()) {
            int n = Math.min(4, m.btns.size());
            float w = (r.width() - 2 * p - gap * (n - 1)) / n;
            for (int i = 0; i < n; i++) {
                Act.Btn b = m.btns.get(i);
                float x = r.left + p + i * (w + gap);
                tmp.set(x, y, x + w, y + bh);
                fill.setColor(b.color != 0 ? b.color : 0xFF2C2D35);
                c.drawRoundRect(tmp, bh / 2f, bh / 2f, fill);
                int ic = iconFor(b);
                if (ic != 0) {
                    Icons.draw(c, ic, tmp.centerX(), tmp.centerY(), bh * 0.46f, Color.WHITE, 0);
                } else {
                    bt.setColor(Color.WHITE);
                    String l = ell((b.needsText() ? "✎ " : "") + L.t(b.label), bt, w - 12 * d);
                    c.drawText(l, tmp.centerX() - bt.measureText(l) / 2f, baseline(tmp.centerY(), bt), bt);
                }
                if (hits && k < hitBtns.length) {
                    hitBtns[k].set(tmp);
                    btnCodes[k++] = i;
                }
            }
            y += bh + gap;
        }
        // "Aç" düğmesi yok: karta dokununca uygulama zaten açılıyor. Bildirim kartında sadece Kapat kalır.
        if (withClose) {
            tmp.set(r.left + p, y, r.right - p, y + bh);
            fill.setColor(0xFF2C2D35);
            c.drawRoundRect(tmp, bh / 2f, bh / 2f, fill);
            bt.setColor(Color.WHITE);
            String l = L.t("Kapat");
            c.drawText(l, tmp.centerX() - bt.measureText(l) / 2f, baseline(tmp.centerY(), bt), bt);
            if (hits && k < hitBtns.length) {
                hitBtns[k].set(tmp);
                btnCodes[k++] = -2;
            }
        }
        if (hits) {
            btnCount = k;
            hitOpen.setEmpty();
            hitClose.setEmpty();
            hitPrev.setEmpty();
            hitPlay.setEmpty();
            hitNext.setEmpty();
            hitBar.setEmpty();
        }
    }

    /** Zil, ses, kulaklık, kilit, düşük pil ve saat kartları */
    private void drawMiscExpanded(Canvas c, Act m, RectF r, long t, boolean hits) {
        float p = 18 * d;
        float iz = 46 * d;
        float ix = r.left + p + iz / 2f, iy = r.top + p + iz / 2f;
        int col = colorOf(m);
        String title, sub, big = "";
        String[] labels;
        int[] codes;
        int sel = -1;
        float at = Math.min(1f, (t - contentStart) / (900f * 100f / speed));
        // simge dairesi
        fill.setColor(withAlpha(col, 0.18f));
        c.drawCircle(ix, iy, iz / 2f, fill);
        switch (m.type) {
            case Act.RINGER:
                Icons.draw(c, m.icon, ix, iy, iz * 0.5f, col, at);
                title = L.t("Zil modu");
                sub = m.side;
                labels = new String[]{L.t("Zil"), L.t("Titreşim"), L.t("Sessiz")};
                codes = new int[]{-10, -11, -12};
                sel = m.mode == android.media.AudioManager.RINGER_MODE_SILENT ? 2
                        : m.mode == android.media.AudioManager.RINGER_MODE_VIBRATE ? 1 : 0;
                break;
            case Act.VOLUME:
                Icons.draw(c, Icons.VOLUME, ix, iy, iz * 0.5f, col, 0);
                title = L.t("Medya sesi");
                sub = L.t("Müzik ve videolar");
                big = "%" + Math.round(Math.max(0, m.progress) * 100);
                labels = new String[]{"−", "+"};
                codes = new int[]{-20, -21};
                break;
            case Act.AUDIO:
                Icons.draw(c, m.icon, ix, iy, iz * 0.5f, col, 0);
                title = m.title;
                sub = m.side + (m.icon == Icons.BLUETOOTH ? L.t(" · Bluetooth") : L.t(" · Kablolu"));
                labels = new String[]{L.t("Bluetooth ayarları"), L.t("Kapat")};
                codes = new int[]{-50, -2};
                break;
            case Act.UNLOCK:
                Icons.draw(c, Icons.LOCK, ix, iy, iz * 0.5f, col, 1f);
                title = L.t("Kilit açıldı");
                sub = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
                labels = new String[]{L.t("Kapat")};
                codes = new int[]{-2};
                break;
            case Act.MIC:
                Icons.draw(c, m.cam ? Icons.CAMERA : Icons.MIC, ix, iy, iz * 0.5f, m.cam ? camColor : col, 0);
                title = m.cam ? L.t("Kamera kullanımda") : L.t("Mikrofon kullanımda");
                sub = m.cam ? L.t("Bir uygulama şu an kamerayı kullanıyor") : L.t("Bir uygulama şu an mikrofonu kullanıyor");
                labels = new String[]{L.t("Gizlilik ayarları"), L.t("Kapat")};
                codes = new int[]{-80, -2};
                break;
            case Act.SETUP:
                Icons.draw(c, Icons.TIMER, ix, iy, iz * 0.5f, col, at);
                title = L.t("Zamanlayıcı");
                sub = L.t("Süre seç, adada geri sayar");
                labels = new String[]{L.t("1 dk"), L.t("5 dk"), L.t("10 dk"), L.t("25 dk")};
                codes = new int[]{-70, -71, -72, -73};
                break;
            case Act.LOWBAT:
                Icons.battery(c, ix, iy, iz * 0.6f, Math.max(0, m.progress), col, col);
                title = L.t("Pil azaldı");
                sub = L.t("Şarj seviyesi düşük");
                big = m.side;
                labels = new String[0]; // düğme yok: kartın tamamına dokununca düşük güç modu
                codes = new int[0];
                break;
            default: { // INFO: saat kartı
                Icons.draw(c, Icons.CLOCK, ix, iy, iz * 0.5f, col, (System.currentTimeMillis() % 60000) / 60000f);
                Date now = new Date();
                big = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(now);
                title = new SimpleDateFormat("d MMMM", new Locale("tr")).format(now);
                sub = new SimpleDateFormat("EEEE", new Locale("tr")).format(now);
                labels = new String[]{L.t("Zamanlayıcı"), L.t("Kronometre"), L.t("Ayarlar")};
                codes = new int[]{-74, -75, -40};
            }
        }
        TextPaint bp = tp(tBig);
        bp.setColor(m.type == Act.INFO ? Color.WHITE : col);
        float bw = big.isEmpty() ? 0 : bp.measureText(big);
        if (bw > 0) c.drawText(big, r.right - p - bw, baseline(iy, bp), bp);
        float tx = r.left + p + iz + 12 * d;
        float avail = r.right - p - bw - 12 * d - tx;
        c.drawText(ell(title, tTitle, avail), tx, iy - 2 * d, tTitle);
        c.drawText(ell(sub, tBody, avail), tx, iy + tBody.getTextSize() + 2 * d, tBody);
        float y = r.top + p + iz + 16 * d;
        if (m.type == Act.VOLUME) {
            drawBar(c, r.left + p, r.right - p, y + 4 * d, 8 * d, Math.max(0, m.progress), col);
            y += 24 * d;
        } else if (m.type == Act.INFO) {
            int lv = hub.level();
            int bc = hub.charging() ? 0xFF5BE38C : lv <= 20 ? 0xFFFF5A4E : col;
            drawBar(c, r.left + p + 40 * d, r.right - p, y + 6 * d, 8 * d, Math.max(0, lv) / 100f, bc);
            c.drawText(lv >= 0 ? "%" + lv : "", r.left + p, baseline(y + 6 * d, tSmall), tSmall);
            y += 26 * d;
        }
        customRow(c, r, y, col, labels, codes, sel, hits);
        if (m.type == Act.LOWBAT) {
            // düğme yerine ipucu yazısı
            tmp.set(r.left + 18 * d, y, r.right - 18 * d, y + 36 * d);
            fill.setColor(withAlpha(col, 0.16f));
            c.drawRoundRect(tmp, 18 * d, 18 * d, fill);
            TextPaint hp = tp(tCompact);
            hp.setTextSize(14 * d);
            hp.setColor(col);
            String hint = ell(L.t("Düşük güç modunu açmak için karta dokunun"), hp, tmp.width() - 16 * d);
            c.drawText(hint, tmp.centerX() - hp.measureText(hint) / 2f, baseline(tmp.centerY(), hp), hp);
        }
    }

    /** Navigasyon başında: "Nasıl gidiyorsun?" ve dört tarz düğmesi (tahmin edilen işaretli) */
    private void navAsk(Canvas c, Act m, RectF r, float y, int col, boolean hits) {
        float p = 18 * d;
        TextPaint tp = tp(tTitle);
        tp.setColor(Color.WHITE);
        String q = L.t("Nasıl gidiyorsun?");
        c.drawText(q, r.centerX() - tp.measureText(q) / 2f, y + 22 * d, tp);
        String[] lb = {L.t("Araba"), L.t("Yürüyüş"), L.t("Bisiklet"), L.t("Toplu taşıma")};
        float bh = 40 * d, gap = 8 * d, w = (r.width() - 2 * p - gap) / 2f;
        TextPaint bt = tp(tCompact);
        bt.setTextSize(14 * d);
        for (int i = 0; i < 4; i++) {
            float x = r.left + p + (i % 2) * (w + gap), yy = y + 38 * d + (i / 2) * (bh + gap);
            tmp.set(x, yy, x + w, yy + bh);
            boolean on = i == m.travel;
            fill.setColor(on ? withAlpha(col, 0.9f) : 0xFF2C2D35);
            c.drawRoundRect(tmp, bh / 2f, bh / 2f, fill);
            bt.setColor(on && lum(col) > 0.6f ? Color.BLACK : Color.WHITE);
            String l = ell(lb[i], bt, w - 10 * d);
            c.drawText(l, tmp.centerX() - bt.measureText(l) / 2f, baseline(tmp.centerY(), bt), bt);
            if (hits && i < hitBtns.length) {
                hitBtns[i].set(tmp);
                btnCodes[i] = -80 - i;
            }
        }
        if (hits) {
            btnCount = Math.min(4, hitBtns.length);
            hitOpen.setEmpty();
            hitClose.setEmpty();
            hitPrev.setEmpty();
            hitPlay.setEmpty();
            hitNext.setEmpty();
            hitBar.setEmpty();
        }
    }

    private void customRow(Canvas c, RectF r, float y, int col, String[] labels, int[] codes, int sel, boolean hits) {
        float p = 18 * d;
        float bh = 36 * d;
        float gap = 8 * d;
        int n = labels.length;
        float w = (r.width() - 2 * p - gap * (n - 1)) / n;
        TextPaint bt = tp(tCompact);
        bt.setTextSize(14 * d);
        for (int i = 0; i < n; i++) {
            float x = r.left + p + i * (w + gap);
            tmp.set(x, y, x + w, y + bh);
            boolean on = sel >= 0 ? i == sel : (i == 0 && n > 1 && codes[i] != -20 && codes[i] != -60 && codes[i] > -70);
            fill.setColor(on ? withAlpha(col, 0.9f) : 0xFF2C2D35);
            c.drawRoundRect(tmp, bh / 2f, bh / 2f, fill);
            bt.setColor(on && lum(col) > 0.6f ? Color.BLACK : Color.WHITE);
            String l = ell(labels[i], bt, w - 10 * d);
            c.drawText(l, tmp.centerX() - bt.measureText(l) / 2f, baseline(tmp.centerY(), bt), bt);
            if (hits && i < hitBtns.length) {
                hitBtns[i].set(tmp);
                btnCodes[i] = codes[i];
            }
        }
        if (hits) {
            btnCount = Math.min(n, hitBtns.length);
            hitOpen.setEmpty();
            hitClose.setEmpty();
            hitPrev.setEmpty();
            hitPlay.setEmpty();
            hitNext.setEmpty();
            hitBar.setEmpty();
        }
    }

    /** İndirme: kameranın etrafında dolan halka, solda uygulama adı, sağda yüzde ve simge */
    private void drawCameraRing(Canvas c, Act m, RectF r, long t) {
        float h = r.height();
        float cx = host != null ? camX() : r.centerX(), cy = host != null ? camY() : r.centerY();
        float sw = ringW(Act.PROGRESS);
        float rad = host != null ? ringRadFixed(Act.PROGRESS) : ringRad(Act.PROGRESS, h); // kameraya seçilen uzaklıkta oturur
        stroke.setStrokeWidth(sw);
        stroke.setColor(0xFF3A3B42); // iz: opak koyu gri
        c.drawCircle(cx, cy, rad, stroke);
        stroke.setColor(progColor);
        tmp.set(cx - rad, cy - rad, cx + rad, cy + rad);
        if (m.progress < 0) ringArc(c, tmp, (t % 1200) * 0.3f, 90, sw, rad);
        else ringArc(c, tmp, -90, 360 * Math.max(0.02f, Math.min(1f, m.progress)), sw, rad);
        // yanlar ada daraldıkça silinir
        float dia = ringDia(Act.PROGRESS);
        float fullW = Math.max(activeW * d * 1.12f, (idleMode == 0 ? idleW : idleH) + 2 * progMargin * d);
        float side = Math.max(0f, Math.min(1f, (r.width() - dia) / Math.max(1f, fullW - dia)));
        side = side * side;
        if (side < 0.02f) return;
        int sv = c.saveLayerAlpha(r.left, r.top, r.right, r.bottom, Math.round(side * 255));
        float iz = h * 0.6f;
        float pad = h * 0.32f;
        // sağ: simge, onun solunda yüzde
        float icx = r.right - pad - iz / 2f;
        drawAppIcon(c, m.appIcon, icx, cy, iz);
        TextPaint tp = tp(tCompact);
        tp.setColor(progColor);
        String pct = m.progress < 0 ? "…" : "%" + Math.round(m.progress * 100);
        float pw = tp.measureText(pct);
        float pctRight = icx - iz / 2f - 6 * d;
        if (pctRight - pw > cx + rad + 4 * d) c.drawText(pct, pctRight - pw, baseline(cy, tp), tp);
        // sol: kısaltılmış uygulama adı
        TextPaint np = tp(tCompact);
        np.setColor(Color.WHITE);
        float nl = r.left + pad;
        float avail = cx - rad - 6 * d - nl;
        String name = m.pkg != null ? hub.appName(m.pkg) : m.title;
        if (avail > 8 * d) c.drawText(ell(name, np, avail), nl, baseline(cy, np), np);
        c.restoreToCount(sv);
    }

    private final RectF bpRect = new RectF();
    private final Path bpPath = new Path(), bpSeg = new Path(), wavePath = new Path();
    private final android.graphics.PathMeasure bpMeasure = new android.graphics.PathMeasure();

    /** Adanın kenarı boyunca, tepeden başlayıp saat yönünde dolan ilerleme çizgisi */
    private void drawBorderProgress(Canvas c, RectF r, float prog, int col, long t) {
        float sw = 2.6f * d;
        RectF b = bpRect;
        b.set(r);
        b.inset(sw / 2f + 0.5f * d, sw / 2f + 0.5f * d);
        float rr = Math.min(b.height() / 2f, now[2] - sw / 2f);
        Path bp = bpPath;
        bp.reset();
        bp.addRoundRect(b, rr, rr, Path.Direction.CW);
        android.graphics.PathMeasure pm = bpMeasure;
        pm.setPath(bp, true);
        float len = pm.getLength();
        if (len <= 0) return;
        stroke.setStrokeWidth(sw);
        stroke.setColor(0xFF3A3B42); // iz: opak koyu gri
        c.drawPath(bp, stroke);
        float start = Math.max(0, b.width() / 2f - rr); // yolun başı sol üst köşe sonrası: tepe ortasına kaydır
        float segLen;
        if (prog < 0) {
            start += (t % 1400) / 1400f * len;
            segLen = len * 0.25f;
        } else {
            segLen = len * Math.max(0.01f, Math.min(1f, prog));
        }
        Path seg = bpSeg;
        seg.reset();
        float s0 = start % len, e0 = s0 + segLen;
        if (e0 <= len) {
            pm.getSegment(s0, e0, seg, true);
        } else {
            pm.getSegment(s0, len, seg, true);
            pm.getSegment(0, e0 - len, seg, true);
        }
        stroke.setColor(col);
        c.drawPath(seg, stroke);
    }

    /** Şarj simgesi, seçilen stile göre */
    private void chargeIcon(Canvas c, float cx, float cy, float size, float lv, int col, long t) {
        if (chargeStyle == 1) {
            drawRing(c, cx, cy, size * 0.42f, lv, col, t);
            Icons.draw(c, Icons.BOLT, cx, cy, size * 0.42f, col, 0);
        } else if (chargeStyle == 2) {
            Icons.draw(c, Icons.BOLT, cx, cy, size * 0.6f, Color.WHITE, 0);
        } else {
            Icons.battery(c, cx, cy, size, lv, 0xFF8A8D98, col);
            Icons.draw(c, Icons.BOLT, cx - 2 * d, cy, size * 0.42f, Color.WHITE, 0);
        }
    }

    /** Adanın içini soldan dalgalı bir sıvı gibi doldurur (adanın kırpma alanı içinde çağrılır) */
    private void fillWave(Canvas c, RectF r, float lv, int col, long t) {
        float edge = r.left + r.width() * Math.max(0.03f, Math.min(1f, lv));
        float amp = 3.5f * d;
        float ph = fx ? t / 260f : 0;
        Path wp = wavePath;
        wp.reset();
        wp.moveTo(r.left, r.top);
        wp.lineTo(edge, r.top);
        int steps = 12;
        for (int i = 0; i <= steps; i++) {
            float yy = r.top + r.height() * i / steps;
            float xx = edge + amp * (float) Math.sin(ph + i * 0.9f);
            wp.lineTo(xx, yy);
        }
        wp.lineTo(r.left, r.bottom);
        wp.close();
        fill.setColor(withAlpha(col, 0.38f));
        c.drawPath(wp, fill);
    }

    /** Yuvarlak, çalarken dönen albüm kapağı */
    private void drawArtCircle(Canvas c, Act m, float cx, float cy, float size) {
        if (m.art != null) {
            circleBitmap(c, m.art, cx, cy, size, artAngle);
        } else {
            fill.setColor(0xFF2A2B33);
            c.drawCircle(cx, cy, size / 2f, fill);
            Bitmap ib = iconBitmap(m.appIcon);
            if (ib != null) circleBitmap(c, ib, cx, cy, size * 0.62f, artAngle);
        }
        // plak deliği sadece istenirse
        if (vinyl) {
            fill.setColor(0xCC000000);
            c.drawCircle(cx, cy, size * 0.09f, fill);
        }
        stroke.setStrokeWidth(1f);
        stroke.setColor(0xFF3A3B42); // iz: opak koyu gri
        c.drawCircle(cx, cy, size / 2f - 0.5f, stroke);
    }

    private final java.util.WeakHashMap<Bitmap, android.graphics.BitmapShader> shaderCache = new java.util.WeakHashMap<>();
    // her karede yeni yazı boyası yaratmamak için dönüşümlü kullanılan boyalar
    private final TextPaint[] tpPool = new TextPaint[8];
    private int tpIdx;

    private TextPaint tp(TextPaint src) {
        tpIdx = (tpIdx + 1) % tpPool.length;
        TextPaint p = tpPool[tpIdx];
        if (p == null) p = tpPool[tpIdx] = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.set(src);
        return p;
    }

    private final Paint shaderPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final android.graphics.Matrix shaderM = new android.graphics.Matrix();
    private final java.util.WeakHashMap<Drawable, Bitmap> iconCache = new java.util.WeakHashMap<>();

    /** Resmi köşeleri kesilmiş gerçek bir daire olarak çizer (kırpma değil, gölgelendirici ile: kenarlar pürüzsüz) */
    private void circleBitmap(Canvas c, Bitmap bm, float cx, float cy, float size, float angle) {
        if (bm == null || bm.isRecycled() || size <= 0) return;
        android.graphics.BitmapShader sh = shaderCache.get(bm); // her karede yeni gölgelendirici yaratmak takılmaya yol açıyordu
        if (sh == null) {
            sh = new android.graphics.BitmapShader(bm, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP);
            shaderCache.put(bm, sh);
        }
        float sc = size / Math.min(bm.getWidth(), bm.getHeight()); // ortadan kırp
        shaderM.reset();
        shaderM.setTranslate(-bm.getWidth() / 2f, -bm.getHeight() / 2f);
        shaderM.postScale(sc, sc);
        shaderM.postRotate(angle);
        shaderM.postTranslate(cx, cy);
        sh.setLocalMatrix(shaderM);
        shaderPaint.setShader(sh);
        c.drawCircle(cx, cy, size / 2f, shaderPaint);
        shaderPaint.setShader(null);
    }

    private Bitmap iconBitmap(Drawable dr) {
        if (dr == null) return null;
        Bitmap b = iconCache.get(dr);
        if (b != null && !b.isRecycled()) return b;
        try {
            int s = Math.round(96 * d);
            b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            Rect old = dr.copyBounds();
            dr.setBounds(0, 0, s, s);
            dr.draw(cv);
            dr.setBounds(old);
            iconCache.put(dr, b);
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    private void buttons(Canvas c, RectF r, float y, int col, boolean hits, boolean two) {
        float p = 18 * d;
        float bh = 36 * d;
        float gap = 10 * d;
        float w = two ? (r.width() - 2 * p - gap) / 2f : r.width() - 2 * p;
        tmp.set(r.left + p, y, r.left + p + w, y + bh);
        fill.setColor(withAlpha(col, 0.9f));
        c.drawRoundRect(tmp, bh / 2f, bh / 2f, fill);
        TextPaint bt = tp(tCompact);
        bt.setTextSize(14 * d);
        bt.setColor(Hub.bright(col) && lum(col) > 0.6f ? Color.BLACK : Color.WHITE);
        String o = L.t("Aç");
        c.drawText(o, tmp.centerX() - bt.measureText(o) / 2f, baseline(tmp.centerY(), bt), bt);
        if (hits) hitOpen.set(tmp);
        if (two) {
            tmp.set(r.left + p + w + gap, y, r.right - p, y + bh);
            fill.setColor(0xFF2C2D35);
            c.drawRoundRect(tmp, bh / 2f, bh / 2f, fill);
            bt.setColor(Color.WHITE);
            String k = L.t("Kapat");
            c.drawText(k, tmp.centerX() - bt.measureText(k) / 2f, baseline(tmp.centerY(), bt), bt);
            if (hits) hitClose.set(tmp);
        } else if (hits) {
            hitClose.setEmpty();
        }
        if (hits) {
            hitPrev.setEmpty();
            hitPlay.setEmpty();
            hitNext.setEmpty();
            hitBar.setEmpty();
        }
    }

    // ---- çizim yardımcıları

    /** Küçük kart: solda simge ya da kapak, yanında başlık ve tek satır; ikinci dokunuş uygulamayı açar */
    private void drawSmallCard(Canvas c, Act m, RectF r, long t) {
        float h = r.height();
        float p = 14 * d;
        float iz = Math.min(h - 18 * d, 40 * d);
        float ix = r.left + p + iz / 2f, cy = r.centerY();
        if (m.art != null || m.bigIcon != null || m.appIcon != null) {
            if (m.art != null) drawArtOrIcon(c, m, ix, cy, iz);
            else drawAppIcon(c, m.bigIcon != null ? m.bigIcon : m.appIcon, ix, cy, iz);
        } else {
            fill.setColor(0xFF2A2B33);
            c.drawCircle(ix, cy, iz / 2f, fill);
            Icons.draw(c, m.cam ? Icons.CAMERA : m.icon, ix, cy, iz * 0.5f, colorOf(m), 0);
        }
        String title = m.title != null && !m.title.isEmpty() ? m.title : smallTitle(m);
        String sub = m.text != null && !m.text.isEmpty() ? m.text : (m.side != null ? m.side : "");
        if (m.type == Act.CALL && m.base > 0) {
            long s = Math.max(0, (System.currentTimeMillis() - m.base) / 1000);
            sub = String.format(Locale.getDefault(), "%d:%02d", s / 60, s % 60);
        }
        float tx = ix + iz / 2f + 10 * d, tw = r.right - p - tx;
        TextPaint tp = tp(tTitle);
        tp.setColor(Color.WHITE);
        if (sub.isEmpty()) {
            c.drawText(ell(title, tp, tw), tx, baseline(cy, tp), tp);
        } else {
            c.drawText(ell(title, tp, tw), tx, baseline(cy - 9 * d, tp), tp);
            c.drawText(ell(sub.replace('\n', ' '), tBody, tw), tx, baseline(cy + 10 * d, tBody), tBody);
        }
        hitOpen.setEmpty();
        hitClose.setEmpty();
        btnCount = 0;
    }

    private static String smallTitle(Act m) {
        switch (m.type) {
            case Act.CHARGE: return L.t("Şarj");
            case Act.TIMER: return L.t("Zamanlayıcı");
            case Act.CALL: return L.t("Arama");
            case Act.PROGRESS: return L.t("İndiriliyor");
            case Act.RINGER: return L.t("Zil modu");
            case Act.AUDIO: return L.t("Kulaklık");
            case Act.UNLOCK: return L.t("Kilit açıldı");
            case Act.VOLUME: return L.t("Ses");
            case Act.LOWBAT: return L.t("Pil azaldı");
            case Act.MIC: return m.cam ? L.t("Kamera kullanımda") : L.t("Mikrofon kullanımda");
            case Act.MODE: return L.t("Mod");
            case Act.NAV: return L.t("Navigasyon");
            case Act.GEMINI: return "Gemini";
            case Act.SHARE: return L.t("Ekran paylaşılıyor");
            default: return "Canlı Ada";
        }
    }

    /** Navigasyonun dönüş oku: uygulamanın verdiği resim, yoksa kendi okumuz */
    private void drawNavArrow(Canvas c, Act m, float cx, float cy, float size, int col) {
        if (m.bigIcon != null) {
            int hs = Math.round(size / 2f);
            m.bigIcon.setBounds(Math.round(cx) - hs, Math.round(cy) - hs, Math.round(cx) + hs, Math.round(cy) + hs);
            m.bigIcon.draw(c);
        } else {
            Icons.draw(c, Icons.NAV, cx, cy, size * 0.8f, col, 0);
        }
    }

    private void drawAppIcon(Canvas c, Drawable dr, float cx, float cy, float size) {
        if (dr == null) {
            fill.setColor(0xFF3A3B45);
            c.drawCircle(cx, cy, size / 2f, fill);
            return;
        }
        Bitmap b = iconBitmap(dr);
        if (b != null) circleBitmap(c, b, cx, cy, size, 0);
    }

    private void drawArtOrIcon(Canvas c, Act m, float cx, float cy, float size) {
        if (m.art == null) {
            drawAppIcon(c, m.appIcon, cx, cy, size);
            return;
        }
        circleBitmap(c, m.art, cx, cy, size, 0);
    }

    /** Sağa yaslı hareketli ekolayzır çubukları; right = sağ kenar */
    private void drawEq(Canvas c, float right, float cy, float maxH, int col, boolean playing, long t) {
        float bw = 2.6f * d, gap = 2.2f * d;
        fill.setColor(col);
        for (int i = 0; i < 4; i++) {
            float amp;
            if (playing && fx) {
                amp = 0.3f + 0.7f * Math.abs((float) (Math.sin(t / 170.0 + i * 1.3) * Math.sin(t / 290.0 + i * 0.7)));
            } else {
                amp = playing ? (i % 2 == 0 ? 0.6f : 0.42f) : 0.22f;
            }
            float hh = Math.max(bw, maxH * amp);
            float x = right - (4 - i) * (bw + gap) + gap;
            tmp.set(x, cy - hh / 2f, x + bw, cy + hh / 2f);
            c.drawRoundRect(tmp, bw / 2f, bw / 2f, fill);
        }
    }

    private void drawRing(Canvas c, float cx, float cy, float rad, float prog, int col, long t) {
        stroke.setStrokeWidth(rad * 0.32f);
        stroke.setColor(0xFF3A3B42); // iz: opak koyu gri
        c.drawCircle(cx, cy, rad, stroke);
        stroke.setColor(col);
        tmp.set(cx - rad, cy - rad, cx + rad, cy + rad);
        if (prog < 0) c.drawArc(tmp, (t % 1200) * 0.3f, 90, false, stroke);
        else c.drawArc(tmp, -90, 360 * Math.max(0.02f, Math.min(1, prog)), false, stroke);
    }

    private void drawBar(Canvas c, float l, float rr, float cy, float h, float prog, int col) {
        tmp.set(l, cy - h / 2f, rr, cy + h / 2f);
        fill.setColor(0x33FFFFFF);
        c.drawRoundRect(tmp, h / 2f, h / 2f, fill);
        float p = Math.max(0, Math.min(1, prog));
        if (p <= 0) return;
        tmp.set(l, cy - h / 2f, l + Math.max(h, (rr - l) * p), cy + h / 2f);
        fill.setColor(col);
        c.drawRoundRect(tmp, h / 2f, h / 2f, fill);
    }

    private void textRight(Canvas c, String s, float right, float cy, TextPaint p) {
        if (s == null) return;
        c.drawText(s, right - p.measureText(s), baseline(cy, p), p);
    }

    private static float baseline(float cy, Paint p) {
        Paint.FontMetrics fm = p.getFontMetrics();
        return cy - (fm.ascent + fm.descent) / 2f;
    }

    private static String ell(String s, TextPaint p, float w) {
        if (s == null) return "";
        if (w <= 0) return "";
        return TextUtils.ellipsize(s, p, w, TextUtils.TruncateAt.END).toString();
    }

    private static float ease(float t) {
        return 1f - (1f - t) * (1f - t) * (1f - t);
    }

    private static float lum(int c) {
        return (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f;
    }

    static int withAlpha(int c, float a) {
        int al = Math.round(Color.alpha(c) * Math.max(0, Math.min(1, a)));
        return (c & 0x00FFFFFF) | (al << 24);
    }

    private static String fmt(long ms) {
        long s = Math.max(0, ms / 1000);
        long h = s / 3600;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, (s % 3600) / 60, s % 60);
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private String chrono(Act m) {
        if (m.paused) return fmt(m.countDown ? m.remain + 999 : m.remain);
        if (m.base <= 0) return m.type == Act.CALL ? L.t("Arama") : "";
        long nowMs = System.currentTimeMillis();
        long v = m.countDown ? m.base - nowMs : nowMs - m.base;
        if (m.countDown) v += 999;
        return fmt(v);
    }

    private void buzz(int kind) {
        if (!haptic) return;
        // hafif titreşim: tıklamada kısa "tık", basılı tutunca biraz daha belirgin
        boolean lng = kind == HapticFeedbackConstants.LONG_PRESS;
        try {
            android.os.Vibrator v = (android.os.Vibrator) getContext().getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null && v.hasVibrator()) {
                Class<?> ve = Class.forName("android.os.VibrationEffect");
                Object eff;
                try {
                    eff = ve.getMethod("createPredefined", int.class).invoke(null, lng ? 0 : 2); // EFFECT_CLICK / EFFECT_TICK
                } catch (Throwable t) {
                    eff = ve.getMethod("createOneShot", long.class, int.class).invoke(null, lng ? 18L : 10L, lng ? 120 : 70);
                }
                v.getClass().getMethod("vibrate", ve).invoke(v, eff);
                return;
            }
        } catch (Throwable ignored) {
        }
        performHapticFeedback(kind, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
    }

    // ------------------------------------------------------------------ dokunma

    // Basılı tutma: GestureDetector'ınki yerine kendi sayacımız. Ekran koordinatıyla ölçülür, böylece ada
    // ya da pencere parmak altındayken kayıp büyüse de iptal olmaz; küçük titremeler (22 dp'ye kadar) sayılmaz.
    private static final long LONG_MS = 420;
    private float longSlop, downRawX, downRawY;
    private boolean longFired, moved, touching;
    private final Runnable longRun = new Runnable() {
        @Override
        public void run() {
            if (!touching || moved) return;
            longFired = true;
            buzz(HapticFeedbackConstants.LONG_PRESS);
            if (!hitQueue.isEmpty() && hitQueue.contains(downX, downY)) {
                hub.clearQueue(); // sayaca basılı tut: biriken bildirimleri temizle
                return;
            }
            if (!hitBelow.isEmpty() && hitBelow.contains(downX, downY)) {
                hub.dismissBelow();
                return;
            }
            Act m = cur != null ? cur.main : null;
            hub.longPress(m); // boştaysa saat kartı açılır
        }
    };

    boolean isTouching() {
        return touching;
    }

    // müzik kaydırma animasyonu
    private float mDrag, mDragFrom, downX, downY;
    private long mDragRelT, slideT0;
    private int slideDir;
    private boolean hDrag;
    private static final long SLIDE_OUT = 170, SLIDE_IN = 240, DRAG_BACK = 220;

    private void startSlide(int dir) {
        slideDir = dir;
        slideT0 = SystemClock.uptimeMillis();
        mDragFrom = mDrag;
        mDrag = 0;
        mDragRelT = 0;
        invalidate();
    }

    private boolean sliding(long t) {
        return hDrag || (slideT0 > 0 && t - slideT0 < SLIDE_OUT + SLIDE_IN) || (mDragRelT > 0 && t - mDragRelT < DRAG_BACK);
    }

    /** {kayma (px), görünürlük 0..1} */
    private float[] slideNow(long t, float w) {
        if (slideT0 > 0) {
            long e = t - slideT0;
            if (e < SLIDE_OUT) {
                float p = smooth(e / (float) SLIDE_OUT);
                return new float[]{mDragFrom + (slideDir * w * 0.6f - mDragFrom) * p, 1f - p};
            }
            if (e < SLIDE_OUT + SLIDE_IN) {
                float q = (e - SLIDE_OUT) / (float) SLIDE_IN;
                float ease = 1f - (1f - q) * (1f - q) * (1f - q);
                return new float[]{-slideDir * w * 0.45f * (1f - ease), ease};
            }
            slideT0 = 0;
        }
        if (hDrag) return new float[]{mDrag, 1f - Math.min(0.5f, Math.abs(mDrag) / Math.max(1f, w))};
        if (mDragRelT > 0) {
            long e = t - mDragRelT;
            if (e < DRAG_BACK) {
                float p = smooth(e / (float) DRAG_BACK);
                return new float[]{mDragFrom * (1f - p), 1f};
            }
            mDragRelT = 0;
        }
        return new float[]{0f, 1f};
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            boolean inIsland = tmpContains(island, e.getX(), e.getY(), 10 * d)
                    || (bubbleR > 0 && dist(e.getX(), e.getY(), bubbleX, bubbleY) < bubbleR + 8 * d)
                    || hitBelow.contains(e.getX(), e.getY()) || hitQueue.contains(e.getX(), e.getY());
            if (!inIsland) return false;
            touching = true;
            longFired = false;
            moved = false;
            downRawX = e.getRawX();
            downRawY = e.getRawY();
            downX = e.getX();
            downY = e.getY();
            hDrag = false;
            mDrag = 0;
            removeCallbacks(longRun);
            postDelayed(longRun, LONG_MS);
            pressTo = cur != null && cur.mode == M_EXPANDED ? 0.985f : 0.94f;
            invalidate();
        } else if (a == MotionEvent.ACTION_MOVE) {
            if (!moved && dist(e.getRawX(), e.getRawY(), downRawX, downRawY) > longSlop) {
                moved = true;
                removeCallbacks(longRun);
            }
            float dx = e.getRawX() - downRawX, dy = e.getRawY() - downRawY;
            Act mm = cur != null ? cur.main : null;
            if (!longFired && mm != null && mm.type == Act.MEDIA && (cur.mode == M_COMPACT || cur.mode == M_EXPANDED)
                    && !hitBar.contains(downX, downY) && (hDrag || (Math.abs(dx) > 10 * d && Math.abs(dx) > Math.abs(dy) * 1.3f))) {
                hDrag = true;
                mDrag = dx * 0.55f;
                invalidate();
            }
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            touching = false;
            removeCallbacks(longRun);
            if (hDrag) {
                hDrag = false;
                // hızlı kaydırma değilse içerik yerine döner; şarkı değişirse onFling startSlide çağırır
                mDragFrom = mDrag;
                mDragRelT = SystemClock.uptimeMillis();
                invalidate();
            }
            pressTo = 1f;
            invalidate();
            if (host != null) host.touchEnded();
        }
        gd.onTouchEvent(e);
        return true;
    }

    private static boolean tmpContains(RectF rr, float x, float y, float slop) {
        return x >= rr.left - slop && x <= rr.right + slop && y >= rr.top - slop && y <= rr.bottom + slop;
    }

    private static float dist(float x1, float y1, float x2, float y2) {
        float dx = x1 - x2, dy = y1 - y2;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private void onTap(float x, float y) {
        if (cur == null) return;
        buzz(HapticFeedbackConstants.VIRTUAL_KEY);
        if (!hitQueue.isEmpty() && hitQueue.contains(x, y)) {
            hub.popQueue();
            return;
        }
        if (!hitBelow.isEmpty() && hitBelow.contains(x, y)) {
            hub.tapBelow();
            return;
        }
        if (bubbleR > 0 && cur.second != null && dist(x, y, bubbleX, bubbleY) < bubbleR + 8 * d) {
            hub.tapSecond(cur.second);
            return;
        }
        Act m = cur.main;
        if (cur.mode == M_COMPACT && m != null && m.type == Act.CALL && !hitMute.isEmpty() && hitMute.contains(x, y)) {
            hub.toggleCallMute(m);
            return;
        }
        if (cur.mode == M_COMPACT && m != null && m.type == Act.MEDIA && hitCompactPlay.contains(x, y)) {
            hub.mediaCmd(0);
            return;
        }
        if (cur.mode == M_EXPANDED && m != null) {
            for (int i = 0; i < btnCount; i++) {
                if (hitBtns[i].contains(x, y)) {
                    int code = btnCodes[i];
                    if (code == -1) hub.open(m);
                    else if (code == -2) hub.swipeUp(m);
                    else if (code <= -10) hub.special(m, code);
                    else hub.action(m, code);
                    return;
                }
            }
            if (m.type == Act.MEDIA) {
                if (hitPlay.contains(x, y)) {
                    hub.mediaCmd(0);
                    return;
                }
                if (hitPrev.contains(x, y)) {
                    hub.mediaCmd(-1);
                    return;
                }
                if (hitNext.contains(x, y)) {
                    hub.mediaCmd(1);
                    return;
                }
                if (hitBar.contains(x, y) && hitBar.width() > 0) {
                    hub.seek((x - hitBar.left) / hitBar.width());
                    return;
                }
                if (hitOpen.contains(x, y)) {
                    hub.open(m);
                    return;
                }
            } else {
                if (hitOpen.contains(x, y)) {
                    hub.open(m);
                    return;
                }
                if (hitClose.contains(x, y)) {
                    hub.swipeUp(m);
                    return;
                }
            }
        }
        hub.tap(m);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (host == null && cur != null) setScene(cur, true);
    }

}
