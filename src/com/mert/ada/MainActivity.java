package com.mert.ada;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Ayarlar: ana liste ve her satırın kendi alt ekranı. */
public class MainActivity extends Activity {
    private static final int BG = 0xFF0B0C10, CARD = 0xFF16171D, TXT = 0xFFF2F3F7, SUB = 0xFF9A9DA8, LINE = 0xFF24252D;

    private Hub hub;
    private int liveDemo;
    private String currentId = "main"; // bu sayfada ayar değişince adada gösterilecek özellik
    private final android.os.Handler ui = new android.os.Handler();
    private final Runnable liveDemoR = new Runnable() {
        @Override
        public void run() {
            if (liveDemo != 0) hub.demoShow(liveDemo);
        }
    };
    private IslandView preview;
    private FrameLayout previewBox;
    private FrameLayout frame;
    private LinearLayout root;
    private final List<Runnable> refreshers = new ArrayList<>();
    private final ArrayList<String> stack = new ArrayList<>();
    private boolean wentToCalibrate;

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        L.init(this);
        boolean askLang = false;
        if (L.chosen(this).isEmpty()) {
            // eski kurulumlar Türkçe devam eder; ilk kez açılınca dil sorulur
            if (Prefs.sp(this).contains("langAsk") || Prefs.sp(this).getAll().isEmpty()) {
                askLang = true;
                Prefs.sp(this).edit().putBoolean("langAsk", true).apply();
            } else {
                L.set(this, "tr");
            }
        }
        hub = Hub.get(this);
        frame = new FrameLayout(this);
        frame.setBackgroundColor(BG);
        setContentView(frame);
        preview = new IslandView(this, hub, null);
        hub.addView(preview);
        if (b != null && b.getStringArrayList("stack") != null) stack.addAll(b.getStringArrayList("stack"));
        if (askLang && stack.isEmpty()) stack.add("lang");
        if (stack.isEmpty()) stack.add("main");
        if (getIntent() != null && getIntent().getBooleanExtra("update", false) && !stack.contains("update")) stack.add("update");
        show(stack.get(stack.size() - 1), 0);
        Prefs.sp(this).edit().putBoolean("reopenPending", false).apply(); // açıldı: yeniden açmaya gerek yok
        if (!askLang) Updater.showWhatsNew(this); // son görüleni kendisi tutar: kayıtlı durumdan açılsa da gösterir
        if (!askLang) askAboutCrash();
        else if (askLang) Prefs.sp(this).edit().putInt("seenCode", Updater.currentCode(this)).apply();
        if (b == null && Prefs.b(this, Prefs.UPD_AUTO)) {
            Updater.check(this, new Updater.Result() {
                @Override
                public void done(String newer, String apkUrl, String error) {
                    if (newer != null && !isFinishing()) Updater.offer(MainActivity.this, newer, apkUrl);
                }
            });
        }
        if (Build.VERSION.SDK_INT >= 33 && b == null) {
            try {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putStringArrayList("stack", stack);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (wentToCalibrate) {
            wentToCalibrate = false;
            show(stack.get(stack.size() - 1), 0);
            return;
        }
        for (Runnable r : refreshers) r.run();
    }

    @Override
    protected void onDestroy() {
        hub.removeView(preview);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (stack.size() > 1) {
            stack.remove(stack.size() - 1);
            show(stack.get(stack.size() - 1), -1);
        } else {
            super.onBackPressed();
        }
    }

    private void open(String id) {
        stack.add(id);
        show(id, 1);
    }

    // ---------------------------------------------------------------- sayfa gösterimi

    /** dir: 1 ileri, -1 geri, 0 animasyonsuz */
    private void show(String id, int dir) {
        refreshers.clear();
        if (bugListener != null) {
            Prefs.sp(this).unregisterOnSharedPreferenceChangeListener(bugListener);
            bugListener = null;
        }
        liveDemo = 0;
        currentId = id;
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(BG);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(14), dp(16), dp(40));
        sv.addView(root);
        resetBtn = null;
        build(id);
        addResetButton();
        final View old = frame.getChildCount() > 0 ? frame.getChildAt(frame.getChildCount() - 1) : null;
        frame.addView(sv);
        if (dir != 0 && old != null) {
            float w = getResources().getDisplayMetrics().widthPixels;
            sv.setTranslationX(dir * w * 0.35f);
            sv.setAlpha(0f);
            sv.animate().translationX(0).alpha(1f).setDuration(260)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(2f)).start();
            old.animate().translationX(-dir * w * 0.25f).alpha(0f).setDuration(220).withEndAction(new Runnable() {
                @Override
                public void run() {
                    frame.removeView(old);
                }
            }).start();
        } else if (old != null) {
            frame.removeView(old);
        }
        for (Runnable r : refreshers) r.run();
    }

    private void build(String id) {
        switch (id) {
            case "lang": langPage(); break;
            case "perm": permPage(); break;
            case "general": generalPage(); break;
            case "size": sizePage(); break;
            case "idle": idlePage(); break;
            case "colors": colorsPage(); break;
            case "anim": animPage(); break;
            case "help": helpPage(); break;
            case "update": updatePage(); break;
            case "bug": bugPage(); break;
            case "f_notif": notifPage(); break;
            case "f_media":
                featurePage(L.t("Müzik ve medya"), Icons.PLAY, 0xFFB46CFF, Prefs.F_MEDIA,
                        L.t("Müzik çalarken ada kamera boyutunda kalır: kameranın hemen solunda oynat / durdur, sağında dönen yuvarlak logo (durdurunca dönmeyi bırakır). Dokununca çalan uygulama açılır, basılı tutunca büyük kart açılır: dönen kapak, şarkı adı, ilerleme çubuğu, önceki / oynat / sonraki. Çubuğa dokunarak şarkıda ileri geri gidersin, kapağa ya da şarkı adına dokununca çalan uygulama açılır. Adada sola kaydır: sonraki, sağa kaydır: önceki."),
                        Act.MEDIA);
                LinearLayout mg = card(L.t("Görünüm"));
                mg.addView(sw(L.t("Kameraya sığan küçük görünüm"), Prefs.MUSIC_TINY));
                mg.addView(sw(L.t("Kapakta plak deliği"), Prefs.VINYL));
                mg.addView(sw(L.t("Kapak rengini vurgu olarak kullan"), Prefs.ART_COLOR));
                mg.addView(slider(L.t("Müzik kartı yüksekliği"), Prefs.MEDIA_H, 180, 300, "dp"));
                mg.addView(slider(L.t("Küçükken yükseklik"), Prefs.ACTIVE_H, 20, 80, "dp"));
                mg.addView(slider(L.t("Kapak boyutu (küçük görünüm)"), Prefs.M_ART, 50, 150, "%"));
                mg.addView(slider(L.t("Oynat düğmesi boyutu"), Prefs.M_PLAY, 50, 160, "%"));
                mg.addView(slider(L.t("Kamerayla aradaki boşluk"), Prefs.M_GAP, 0, 16, " dp"));
                mediaStatusCard();
                break;
            case "f_charge":
                featurePage(L.t("Şarj"), Icons.BOLT, 0xFF5BE38C, Prefs.F_CHARGE,
                        L.t("Şarja takınca pil dolma animasyonu, yüzde, kaynak (adaptör, USB, kablosuz), sıcaklık ve dolma süresi görünür. Pil dolunca da haber verir. Basılı tutunca büyük kart açılır."),
                        Act.CHARGE);
                chargeOptions();
                break;
            case "f_lowbat":
                featurePage(L.t("Düşük pil"), Icons.BATTERY_LOW, 0xFFFF5A4E, Prefs.F_LOWBAT,
                        L.t("Pil seçtiğin yüzdeye (sonra %10 ve %5'e) düşünce ada doğrudan büyük kart olarak açılır: pil simgesi, yüzde ve \"Düşük güç modunu açmak için dokun\". Karta dokununca düşük güç modu açılır."), Act.LOWBAT);
                LinearLayout lb = card(L.t("Seçenekler"));
                lb.addView(slider(L.t("Uyarı yüzdesi"), Prefs.LOWBAT_AT, 5, 50, "%"));
                TextView lbt = text(Hub.canSetLowPower(this)
                        ? L.t("İzin verilmiş: karta dokununca düşük güç modu doğrudan açılır.")
                        : L.t("Android, uygulamaların düşük güç modunu kendisi açmasına izin vermiyor. Bu yüzden karta dokununca pil tasarrufu ayarı açılır, oradan tek dokunuşla açarsın. Bilgisayardan adb ile izin verirsen doğrudan açar:"), 12, SUB, false);
                lbt.setPadding(0, dp(6), 0, 0);
                lb.addView(lbt);
                if (!Hub.canSetLowPower(this)) {
                    TextView cmd = text("adb shell pm grant com.mert.ada android.permission.WRITE_SECURE_SETTINGS", 12, TXT, false);
                    cmd.setTextIsSelectable(true);
                    cmd.setTypeface(android.graphics.Typeface.MONOSPACE);
                    cmd.setPadding(0, dp(6), 0, 0);
                    lb.addView(cmd);
                }
                break;
            case "f_timer":
                featurePage(L.t("Zamanlayıcı ve kronometre"), Icons.TIMER, 0xFFFFA43A, Prefs.F_TIMER,
                        L.t("Saat uygulamasında zamanlayıcı ya da kronometre çalışırken kalan süre adada saniye saniye görünür."),
                        Act.TIMER);
                break;
            case "f_nav":
                featurePage(L.t("Navigasyon"), Icons.NAV, 0xFF4C8DFF, Prefs.F_NAV,
                        L.t("Google Haritalar, Waze, Yandex gibi bir uygulama yol tarifi verirken ada sıradaki dönüşün okunu ve mesafeyi gösterir. Dokununca navigasyon uygulaması açılır, basılı tutunca büyük kart açılır: dönüş, sokak adı ve varış bilgisi. Bilgiyi uygulamanın bildiriminden okur, bu yüzden bildirim erişimi açık olmalı."),
                        Act.NAV);
                LinearLayout nv = card(L.t("Navigasyon kartı"));
                nv.addView(sw(L.t("Basılı tutunca açık kalsın (yukarı kaydırınca kapanır)"), Prefs.NAV_PIN));
                nv.addView(sw(L.t("3B görünüm"), Prefs.NAV_3D));
                nv.addView(label(L.t("Navigasyon sırasında gelen bildirimler")));
                nv.addView(segment(Prefs.NAV_NOTIF, new String[]{L.t("Altında"), L.t("Sağda biriksin"), L.t("Üstüne gelsin")}));
                TextView nn = text(L.t("Altında: bildirim navigasyonun altında küçük bir şerit olarak çıkar. Sağda biriksin: adanın sağında bir sayaç birikir, dokununca en son bildirim gösterilir, basılı tutunca temizlenir."), 12, SUB, false);
                nn.setPadding(0, dp(4), 0, dp(6));
                nv.addView(nn);
                nv.addView(label(L.t("Ortam")));
                nv.addView(segment(Prefs.NAV_ENV_G, new String[]{L.t("Oto"), L.t("Gece"), L.t("Gündüz"), L.t("Gün batımı"), L.t("Şehir"), L.t("Park")}, 3));
                TextView ne = text(L.t("Oto: ortam yolculuk tarzına göre değişir, her tarzın ortamını aşağıdan seçersin. Diğerleri bütün tarzlarda aynı ortamı kullanır."), 12, SUB, false);
                ne.setPadding(0, dp(4), 0, dp(6));
                nv.addView(ne);
                LinearLayout tv = card(L.t("Yolculuk tarzları"));
                tv.addView(label(L.t("Yolculuk tarzı")));
                tv.addView(segment(Prefs.NAV_TRAVEL, new String[]{L.t("Oto"), L.t("Araba"), L.t("Yürüyüş"), L.t("Bisiklet"), L.t("Toplu taşıma"), L.t("Önce sor")}, 3));
                TextView nt = text(L.t("Oto: tarz navigasyon bildiriminden (otobüs, metro, durak, bisiklet gibi kelimeler) ve hızdan anlaşılır. Önce sor: navigasyon başlayınca ada nasıl gittiğini sorar, 20 saniye cevap gelmezse tahminle devam eder. Başlığa dokununca o tarzın ayarları açılır."), 12, SUB, false);
                nt.setPadding(0, dp(4), 0, dp(6));
                tv.addView(nt);
                int[] pal = {0xFFE53935, 0xFFFFFFFF, 0xFF1E1F24, 0xFF2E8BFF, 0xFFFFD23F, 0xFF34C759, 0xFFFF8A3D, 0xFF9C6BFF};
                String[] envs = {L.t("Gece"), L.t("Gündüz"), L.t("Gün batımı"), L.t("Şehir"), L.t("Park")};
                String[] tNames = {L.t("Araba"), L.t("Yürüyüş"), L.t("Bisiklet"), L.t("Toplu taşıma")};
                String[][] shapes = {{L.t("Sedan"), L.t("SUV"), L.t("Spor"), L.t("Ok")}, {L.t("Yürüyen kişi"), L.t("Ok")},
                        {L.t("Bisikletli"), L.t("Ok")}, {L.t("Otobüs"), L.t("Tramvay"), L.t("Ok")}};
                String[] shapeLbl = {L.t("Araba"), L.t("Görünüm"), L.t("Görünüm"), L.t("Araç")};
                String[] colLbl = {L.t("Araba rengi"), L.t("Kıyafet rengi"), L.t("Bisiklet rengi"), L.t("Araç rengi")};
                int[][] roads = {{0xFF3A3D46, 0xFF22242A, 0xFF5A5E68, 0xFF3B3326, 0xFF26324A}, {0xFF8A7A5E, 0xFF6E6A62, 0xFFB09C7A, 0xFF5A5E68, 0xFF3A3D46},
                        {0xFF7A3B32, 0xFF2E5A3A, 0xFF3A3D46, 0xFF26324A, 0xFF5A5E68}, {0xFF3A3D46, 0xFF22242A, 0xFF5A5E68, 0xFF3B3326, 0xFF26324A}};
                String[] kinds = {L.t("Otobüs"), L.t("Metrobüs"), L.t("Tramvay"), L.t("Metro"), L.t("Tren / Marmaray"), L.t("Vapur")};
                for (int k = 0; k < 4; k++) {
                    LinearLayout g = fold(tv, tNames[k], k);
                    if (k == 3) { // toplu taşıma: araç ve her aracın kendi rengi
                        g.addView(label(L.t("Araç")));
                        g.addView(segment(Prefs.NAV_TKIND, new String[]{L.t("Oto"), kinds[0], kinds[1], kinds[2], kinds[3], kinds[4], kinds[5], L.t("Ok")}, 4));
                        TextView tk = text(L.t("Oto: araç bildirimden anlaşılır (otobüs, metrobüs, tramvay, metro, tren, vapur). Denemede araçlar sırayla gösterilir."), 12, SUB, false);
                        tk.setPadding(0, dp(4), 0, dp(2));
                        g.addView(tk);
                        int[] tpal = {0xFFFFD23F, 0xFFE53935, 0xFF2E8BFF, 0xFFD0D4DC, 0xFFFFFFFF, 0xFF1E1F24, 0xFF34C759, 0xFFFF8A3D, 0xFF9C6BFF, 0xFF0E5FA8};
                        for (int q = 0; q < 6; q++) {
                            g.addView(label(kinds[q] + L.t(" rengi")));
                            g.addView(swatches(Prefs.NAV_TCOL + q, tpal));
                        }
                        g.addView(label(L.t("Ok rengi")));
                        g.addView(swatches(Prefs.navKey(Prefs.NAV_CAR_COLOR, k), pal));
                    } else {
                        g.addView(label(shapeLbl[k]));
                        g.addView(segment(Prefs.navKey(Prefs.NAV_CAR, k), shapes[k]));
                        g.addView(label(colLbl[k]));
                        g.addView(swatches(Prefs.navKey(Prefs.NAV_CAR_COLOR, k), pal));
                    }
                    g.addView(label(L.t("Ortam (Oto seçiliyken)")));
                    g.addView(segment(Prefs.navKey(Prefs.NAV_ENV, k), envs, 3));
                    g.addView(label(k == 1 ? L.t("Yol rengi (patika)") : L.t("Yol rengi")));
                    g.addView(swatches(Prefs.navKey(Prefs.NAV_ROAD, k), roads[k]));
                }
                break;
            case "f_gemini":
                featurePage("Gemini", Icons.MIC, 0xFF4285F4, Prefs.F_GEMINI,
                        L.t("Hey Google ya da Gemini açılınca ve Gemini Live sürerken kameranın etrafında Google renklerinde bir halka tepeden başlayıp kendini çizer, renkleri yer yer akıp değişir. Gemini açıkken ayrı mikrofon ve kamera halkası çıkmaz. Live'da kamera açılınca halkanın yanında küçük bir kamera simgesi görünür. Dokununca Gemini açılır. Basılı tutunca kart açılır: mikrofon, kamera, bitir ve ekran paylaşımı. Ekran paylaşımı sürerken adada yazar. Gemini kendi düğmesini vermiyorsa Gemini açılır; mikrofon düğmesi o zaman telefonun mikrofonunu kapatıp açar. Erişilebilirlik ve bildirim erişimi açık olmalı."),
                        Act.GEMINI);
                LinearLayout gm = card(L.t("Görünüm"));
                gm.addView(label(L.t("Halka renkleri")));
                gm.addView(segment(Prefs.GEM_STYLE, new String[]{L.t("Google"), "Gemini", L.t("Vurgu rengi")}));
                gm.addView(slider(L.t("Renk akışının hızı"), Prefs.GEM_SPEED, 25, 300, "%"));
                gm.addView(sw(L.t("Halka tepeden çizilerek açılsın"), Prefs.GEM_DRAWIN));
                gm.addView(sw(L.t("Halkanın çevresinde parıltı"), Prefs.GEM_GLOW));
                gm.addView(sw(L.t("Ekran paylaşımında yazısı (kapalıyken küçük mavi nokta)"), Prefs.GEM_SHARE_TEXT));
                LinearLayout gw = card(L.t("Ne zaman ve nasıl"));
                gw.addView(sw(L.t("Hey Google / Gemini paneli açılınca göster"), Prefs.GEM_OVERLAY));
                gw.addView(sw(L.t("Gemini Live sürerken göster"), Prefs.GEM_LIVE));
                gw.addView(sw(L.t("Diğer etkinliklerin üstünde dursun (müzik, navigasyon kapanmaz)"), Prefs.GEM_OVER));
                gw.addView(label(L.t("Tek dokunuş")));
                gw.addView(segment(Prefs.GEM_TAP, new String[]{L.t("Gemini'yi aç"), L.t("Kartı aç")}));
                break;
            case "f_share": {
                featurePage(L.t("Ekran paylaşımı"), Icons.SIZE, 0xFF800020, Prefs.F_SHARE,
                        L.t("Bir uygulama ekranını paylaşırken ya da kaydederken kameranın etrafında bordo bir halka tepeden saat yönünde dönerek çizilir. Sonra halkanın sağına bir çıkıntı açılır ve paylaşımı yapan uygulamanın logosu orada görünür; aşağıdaki süre kadar kalıp kapanır. Paylaşım bitince halka tepeden geri dönerek kapanır. Dokununca uygulama açılır, basılı tutunca kart açılır. Bildirim erişimi açık olmalı."),
                        Act.SHARE);
                LinearLayout sh = card(L.t("Görünüm"));
                sh.addView(slider(L.t("Logo kaç saniye görünsün"), Prefs.SHARE_SEC, 1, 15, L.t(" sn")));
                sh.addView(label(L.t("Halka rengi")));
                sh.addView(swatches(Prefs.SHARE_COLOR, new int[]{0xFF800020, 0xFFB0122F, 0xFFE53935, 0xFFFF8A3D, 0xFF9C6BFF, 0xFF2E8BFF, 0xFF34C759, 0xFFFFFFFF}));
                break;
            }
            case "f_call":
                featurePage(L.t("Aramalar"), Icons.PHONE, 0xFF5BE38C, Prefs.F_CALL,
                        L.t("Telefon ve internet aramalarında (WhatsApp, Claude Duet sesli görüşme gibi) kameranın etrafındaki halka dışa doğru hızlıca açılır: sağ yarısı senin rengin (varsayılan yeşil), sol yarısı karşı tarafın rengi (varsayılan kırmızı). Sağda arayanın fotoğrafı, solda sessize al düğmesi durur. İki rengi de aşağıdan seçersin, istersen tek renkli halkaya geçebilirsin. Arama sürerken adaya dokununca arama ekranı açılır, basılı tutunca kart açılır: sessiz, hoparlör, kapat. Gelen aramada ada büyür: solda reddet, sağda cevapla, altta arayanın adı ve fotoğrafı. Dene: 20 saniyelik deneme araması (gerçek aramaya dokunmaz)."), Act.CALL);
                callOptions();
                break;
            case "f_progress":
                featurePage(L.t("İndirme ve ilerleme"), Icons.DOWN, 0xFF4FC3FF, Prefs.F_PROGRESS,
                        L.t("İndirme, yükleme ya da kurulum sürerken ada kameranın etrafında biraz büyür. Kameranın çevresinde yüzdeyle dolan mavi bir halka çıkar, solda uygulamanın adı, sağda yüzde ve uygulamanın simgesi durur. Birkaç saniye sonra yanlar gizlenir, sadece kameraya oturan halka kalır; dokununca yanlar kısa süre geri gelir. Dokununca ya da basılı tutunca yüzde, uygulama ve Duraklat / İptal gibi düğmeler açılır."), Act.PROGRESS);
                LinearLayout pg = card(L.t("Görünüm"));
                pg.addView(segment(Prefs.PROG_STYLE, new String[]{L.t("Kamera halkası"), L.t("Geniş ada")}));
                pg.addView(slider(L.t("Kameranın etrafındaki pay"), Prefs.PROG_MARGIN, 0, 16, "dp"));
                ringCard(pg, Act.PROGRESS, true);
                pg.addView(slider(L.t("Kaç saniye sonra sadece halka kalsın (0 = hiç)"), Prefs.PROG_HIDE, 0, 10, L.t(" sn")));
                pg.addView(label(L.t("Halka rengi")));
                pg.addView(swatches(Prefs.PROG_COLOR, new int[]{0xFF2E8BFF, 0xFF4FC3FF, 0xFF5BE38C, 0xFFFFA43A, 0xFFFF5A8A, 0xFFB46CFF, 0xFFFFFFFF}));
                break;
            case "f_ringer":
                featurePage(L.t("Zil modu"), Icons.VIBRATE, 0xFFFFB443, Prefs.F_RINGER,
                        L.t("Zil, titreşim ya da sessiz moda geçince adada sallanan zil simgesi ve modun adı çıkar. İstersen doğrudan büyük kart açılır: Zil, Titreşim ve Sessiz düğmeleriyle oradan hemen değiştirirsin."), Act.RINGER);
                card(L.t("Görünüm")).addView(sw(L.t("Değişince büyük kart olarak aç"), Prefs.RINGER_CARD));
                break;
            case "f_audio":
                featurePage(L.t("Kulaklık"), Icons.HEADPHONES, 0xFF5BE38C, Prefs.F_AUDIO,
                        L.t("Bluetooth ya da kablolu kulaklık bağlanınca ya da ayrılınca adının yanında haber verir."), Act.AUDIO);
                break;
            case "f_unlock":
                featurePage(L.t("Kilit açma"), Icons.LOCK, 0xFFFFFFFF, Prefs.F_UNLOCK,
                        L.t("Kilidi açınca ada yanlara genişlemeden kameranın altına doğru biraz uzar, altta kilit açılır, sonra ada geri kameraya döner."), Act.UNLOCK);
                card(L.t("Görünüm")).addView(slider(L.t("Aşağı uzama"), Prefs.UNLOCK_W, 10, 60, "dp"));
                break;
            case "f_volume":
                featurePage(L.t("Ses seviyesi"), Icons.VOLUME, 0xFF4FC3FF, Prefs.F_VOLUME,
                        L.t("Ses tuşlarına basınca adada ses çubuğu görünür. Deneysel: bazı telefonlarda sistemin kendi ses çubuğu da çıkar."), Act.VOLUME);
                break;
            case "f_mode":
                featurePage(L.t("Modlar ve rutinler"), Icons.SHIELD, 0xFF7C6CFF, Prefs.F_MODE,
                        L.t("Bir mod açılınca, mod değişince ya da bir rutin çalışınca kameranın etrafında tepeden başlayan bir halka saat yönünde döner. Sonra ada aşağı uzar ve modun simgesi görünür, sonra ada küçülür ve halka tepeye doğru sağdan sola geri sarılır. Halkanın rengi modun simgesinden alınır. Samsung'un Modlar ve Rutinler uygulamasının bildirimlerinden ve Rahatsız Etmeyin modundan anlar."), Act.MODE);
                LinearLayout mo = card(L.t("Halka"));
                ringCard(mo, Act.MODE, true);
                break;
            case "f_mic":
                featurePage(L.t("Mikrofon"), Icons.MIC, 0xFFFF453A, Prefs.F_MIC,
                        L.t("Bir uygulama mikrofonu kullanmaya başlayınca önce mikrofon simgesi çıkar, sonra ada kameraya küçülür ve kameranın etrafında kırmızı bir halka yanar. Arama sürüyorsa arama halkası gösterilir. Android hangi uygulamanın kullandığını söylemiyor."), Act.MIC);
                LinearLayout mr = card(L.t("Halka"));
                ringCard(mr, Act.MIC, true);
                mr.addView(label(L.t("Renk")));
                mr.addView(swatches("rc14", RING_COLORS));
                mr.addView(sw(L.t("Halka nabız gibi atsın"), Prefs.MIC_PULSE));
                LinearLayout cc = card(L.t("Kamera"));
                cc.addView(text(L.t("Bir uygulama kamerayı açınca kameranın etrafında mavi halka yanar. Video çekerken mikrofon halkası yerine bu görünür."), 13, TXT, false));
                cc.addView(sw(L.t("Kamera kullanılınca göster"), Prefs.F_CAM));
                ringCard(cc, 16, true);
                cc.addView(label(L.t("Renk")));
                cc.addView(swatches(Prefs.CAM_COLOR, RING_COLORS));
                cc.addView(sw(L.t("Halka nabız gibi atsın"), "rp16"));
                cc.addView(slider(L.t("Kamera ve mikrofon birlikteyken dönme hızı"), Prefs.CAM_SPIN, 0, 720, "°/sn"));
                cc.addView(label(L.t("Her parçanın payı")));
                cc.addView(choice(Prefs.CAM_SEG, new int[]{1, 2, 4, 5, 10, 20, 25, 50, 100}, "%"));
                TextView spt = text(L.t("İkisi birden kullanılınca halka kırmızı (mikrofon) ve mavi (kamera) parçalardan oluşur ve döner. Hız 0'da durur."), 12, SUB, false);
                cc.addView(spt);
                cc.addView(sw(L.t("Halkanın uçları yuvarlak (bütün halkalarda)"), Prefs.RING_ROUND));
                Button camDemo = button(L.t("Kamera halkasını dene"), 0xFF2C2D35);
                camDemo.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        hub.demoCam();
                    }
                });
                cc.addView(camDemo, fullW(dp(8)));
                Button bothDemo = button(L.t("Kamera ve mikrofon birlikte dene"), 0xFF2C2D35);
                bothDemo.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        hub.demoCam(true);
                    }
                });
                cc.addView(bothDemo, fullW(dp(8)));
                final TextView md = text("", 12, TXT, false);
                md.setTypeface(android.graphics.Typeface.MONOSPACE);
                md.setPadding(0, dp(8), 0, 0);
                mr.addView(md);
                final String micPage = currentId;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!micPage.equals(currentId) || isFinishing()) return;
                        md.setText(hub.micDiag());
                        ui.postDelayed(this, 1000);
                    }
                });
                break;
            case "f_idletap":
                featurePage(L.t("Boştayken dokunma"), Icons.CLOCK, 0xFF9A9DA8, Prefs.F_IDLE_TAP,
                        L.t("Ada boştayken dokununca saat ve pil yüzdesi kısa süre görünür."), Act.INFO);
                break;
            default:
                mainPage();
        }
    }

    // ---------------------------------------------------------------- ana liste

    private void mainPage() {
        TextView title = text("Canlı Ada", 30, TXT, true);
        title.setPadding(dp(4), dp(6), 0, 0);
        root.addView(title);
        final TextView state = text("", 14, TXT, true);
        state.setPadding(dp(4), dp(4), 0, dp(12));
        root.addView(state);
        // tuş takımı artık ayrı bir uygulama simgesi değil, buradan açılır
        Button pad = button(L.t("Tuş takımı (numara çevir)"), 0xFF2C2D35);
        pad.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, DialerActivity.class));
            }
        });
        root.addView(pad, fullW(dp(12)));
        refreshers.add(new Runnable() {
            @Override
            public void run() {
                if (hub.hostIsAccessibility()) {
                    state.setText(L.t("● Ada çalışıyor"));
                    state.setTextColor(0xFF5BE38C);
                } else if (hub.hasWindow()) {
                    state.setText(L.t("● Yedek modda çalışıyor"));
                    state.setTextColor(0xFFFFB443);
                } else {
                    state.setText(L.t("● Ada kapalı: İzinler'e bak"));
                    state.setTextColor(0xFFFF5A4E);
                }
            }
        });
        addPreview(true);

        LinearLayout g1 = group(null);
        row(g1, Icons.SHIELD, 0xFF2E5BFF, L.t("İzinler"), permSummary(), null, "perm");
        row(g1, Icons.GEAR, 0xFF6B6F7E, L.t("Genel"), L.t("Açık / kapalı, kilit ekranı, panel, titreşim"), Prefs.ENABLED, "general");
        row(g1, Icons.SIZE, 0xFF00B3A4, L.t("Boyut ve konum"), L.t("Konum, kamera ve ekran boyutu kalibrasyonu"), null, "size");
        row(g1, Icons.PILL, 0xFF3A3C46, L.t("Boştayken"), new String[]{L.t("Normal"), L.t("Küçük"), L.t("Gizli")}[Math.max(0, Math.min(2, Prefs.i(this, Prefs.IDLE)))], null, "idle");
        row(g1, Icons.PALETTE, 0xFFFF5A8A, L.t("Renkler"), L.t("Ada rengi, vurgu, saydamlık, kenar ışığı"), null, "colors");
        row(g1, Icons.WAVE, 0xFFB46CFF, L.t("Animasyon"), L.t("Hız %") + Prefs.i(this, Prefs.SPEED) + L.t(", yaylanma %") + Prefs.i(this, Prefs.BOUNCE), null, "anim");

        LinearLayout g2 = group(L.t("Özellikler"));
        row(g2, Icons.BELL, 0xFFFF5A4E, L.t("Bildirimler"), L.t("Afiş, genişleyen kart, gizleme"), Prefs.F_NOTIF, "f_notif");
        row(g2, Icons.PLAY, 0xFFB46CFF, L.t("Müzik ve medya"), L.t("Kapak, ekolayzır, kontroller"), Prefs.F_MEDIA, "f_media");
        row(g2, Icons.BOLT, 0xFF2FB862, L.t("Şarj"), L.t("Dolma animasyonu, yüzde, sıcaklık"), Prefs.F_CHARGE, "f_charge");
        row(g2, Icons.BATTERY_LOW, 0xFFD9443A, L.t("Düşük pil"), L.t("%20, %10 ve %5 uyarısı"), Prefs.F_LOWBAT, "f_lowbat");
        row(g2, Icons.TIMER, 0xFFE58A1F, L.t("Zamanlayıcı"), L.t("Kalan süre, kronometre"), Prefs.F_TIMER, "f_timer");
        row(g2, Icons.NAV, 0xFF4C8DFF, L.t("Navigasyon"), L.t("Sıradaki dönüş ve mesafe"), Prefs.F_NAV, "f_nav");
        row(g2, Icons.MIC, 0xFF4285F4, "Gemini", L.t("Hey Google ve Gemini Live halkası"), Prefs.F_GEMINI, "f_gemini");
        row(g2, Icons.SIZE, 0xFF800020, L.t("Ekran paylaşımı"), L.t("Paylaşırken ya da kaydederken bordo halka"), Prefs.F_SHARE, "f_share");
        row(g2, Icons.PHONE, 0xFF2FB862, L.t("Aramalar"), L.t("Görüşme süresi"), Prefs.F_CALL, "f_call");
        row(g2, Icons.DOWN, 0xFF2E8BFF, L.t("İndirmeler"), L.t("İlerleme halkası"), Prefs.F_PROGRESS, "f_progress");
        row(g2, Icons.VIBRATE, 0xFFE5A01F, L.t("Zil modu"), L.t("Zil, titreşim, sessiz"), Prefs.F_RINGER, "f_ringer");
        row(g2, Icons.HEADPHONES, 0xFF1FA6A0, L.t("Kulaklık"), L.t("Bağlanınca / ayrılınca"), Prefs.F_AUDIO, "f_audio");
        row(g2, Icons.LOCK, 0xFF5A5E6E, L.t("Kilit açma"), L.t("Açılma animasyonu"), Prefs.F_UNLOCK, "f_unlock");
        row(g2, Icons.MIC, 0xFFD9443A, L.t("Mikrofon ve kamera"), L.t("Kırmızı ve mavi halka"), Prefs.F_MIC, "f_mic");
        row(g2, Icons.SHIELD, 0xFF7C6CFF, L.t("Modlar ve rutinler"), L.t("Kamerada dönen halka ve modun simgesi"), Prefs.F_MODE, "f_mode");
        row(g2, Icons.VOLUME, 0xFF2E5BFF, L.t("Ses seviyesi"), L.t("Deneysel"), Prefs.F_VOLUME, "f_volume");
        row(g2, Icons.CLOCK, 0xFF5A5E6E, L.t("Boştayken dokunma"), L.t("Saat ve pil"), Prefs.F_IDLE_TAP, "f_idletap");

        LinearLayout g3 = group(L.t("Diğer"));
        row(g3, Icons.DOWN, 0xFF2E8BFF, L.t("Güncellemeler"), L.t("Sürüm ") + Updater.currentVersion(this), null, "update");
        row(g3, Icons.BELL, 0xFFD9443A, L.t("Hata bildir"), L.t("Sorunu anlat, GitHub'a gönder"), null, "bug");
        row(g3, Icons.HAND, 0xFF6B6F7E, L.t("Hareketler"), L.t("Dokun, basılı tut, kaydır"), null, "help");
        View reset = row(g3, Icons.RESET, 0xFF7A2E35, L.t("Varsayılanlara dön"), L.t("Tüm ayarları sıfırla"), null, null);
        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(L.t("Tüm ayarlar varsayılana dönsün mü?"))
                        .setPositiveButton(L.t("Evet"), new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dd, int w) {
                                Prefs.sp(MainActivity.this).edit().clear().apply();
                                show("main", 0);
                            }
                        })
                        .setNegativeButton(L.t("Vazgeç"), null)
                        .show();
            }
        });
    }

    private String permSummary() {
        int miss = 0;
        if (!accessibilityOn() && !Settings.canDrawOverlays(this)) miss++;
        if (!listenerOn()) miss++;
        if (!batteryOk()) miss++;
        if (!postOk()) miss++;
        return miss == 0 ? L.t("Hepsi tamam") : miss + L.t(" izin eksik");
    }

    private boolean batteryOk() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private boolean postOk() {
        return Build.VERSION.SDK_INT < 33
                || checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
    }

    private LinearLayout group(String title) {
        if (title != null) {
            TextView t = text(title.toUpperCase(new java.util.Locale("tr")), 12, SUB, true);
            t.setPadding(dp(8), dp(18), 0, dp(6));
            root.addView(t);
        }
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setCornerRadius(dp(20));
        c.setBackground(g);
        c.setClipToOutline(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = title == null ? dp(14) : 0;
        root.addView(c, lp);
        return c;
    }

    /** Liste satırı: renkli simge, başlık, alt yazı, istenirse anahtar, sağda ok. */
    private View row(LinearLayout group, int icon, int color, String title, String sub, final String key, final String page) {
        if (group.getChildCount() > 0) {
            View div = new View(this);
            div.setBackgroundColor(LINE);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
            dl.leftMargin = dp(62);
            group.addView(div, dl);
        }
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(14), dp(11), dp(12), dp(11));
        r.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x26FFFFFF), null, new android.graphics.drawable.ColorDrawable(Color.WHITE)));
        r.addView(new IconBox(this, icon, color), new LinearLayout.LayoutParams(dp(34), dp(34)));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(dp(14), 0, dp(8), 0);
        tx.addView(text(title, 16, TXT, false));
        if (sub != null) tx.addView(text(sub, 12.5f, SUB, false));
        r.addView(tx, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (key != null) {
            final Switch s = switchOnly(key);
            r.addView(s);
        }
        if (page != null) {
            TextView arrow = text("›", 22, 0xFF5A5D68, false);
            arrow.setPadding(dp(8), 0, 0, dp(2));
            r.addView(arrow);
            r.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    open(page);
                }
            });
        }
        group.addView(r);
        return r;
    }

    private Switch switchOnly(final String key) {
        Switch w = new Switch(this);
        w.setChecked(Prefs.b(this, key));
        int[][] st = new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}};
        w.setThumbTintList(new ColorStateList(st, new int[]{0xFFFFFFFF, 0xFFB0B3BD}));
        w.setTrackTintList(new ColorStateList(st, new int[]{0xFF2E5BFF, 0xFF3A3C46}));
        w.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                Prefs.put(MainActivity.this, key, on);
                changed();
            }
        });
        return w;
    }

    /** Renkli yuvarlak kare içinde çizilmiş simge */
    private static final class IconBox extends View {
        private final int icon, color;
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF r = new android.graphics.RectF();

        IconBox(Context c, int icon, int color) {
            super(c);
            this.icon = icon;
            this.color = color;
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            r.set(0, 0, w, h);
            p.setColor(color);
            c.drawRoundRect(r, w * 0.28f, h * 0.28f, p);
            int fg = (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) > 200 ? Color.BLACK : Color.WHITE;
            Icons.draw(c, icon, w / 2f, h / 2f, w * 0.56f, fg, 0);
        }
    }

    // ---------------------------------------------------------------- alt sayfalar

    private void header(String title) {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("‹", 30, TXT, false);
        back.setPadding(dp(4), 0, dp(14), dp(4));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onBackPressed();
            }
        });
        h.addView(back);
        h.addView(text(title, 24, TXT, true));
        root.addView(h);
    }

    private void addPreview(boolean withDemos) {
        if (preview.getParent() != null) ((ViewGroup) preview.getParent()).removeView(preview);
        previewBox = new FrameLayout(this);
        GradientDrawable pbg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF2B2E52, 0xFF14151C});
        pbg.setCornerRadius(dp(26));
        previewBox.setBackground(pbg);
        previewBox.setClipToOutline(true);
        previewBox.addView(preview, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(210)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(210));
        lp.topMargin = dp(10);
        root.addView(previewBox, lp);
        if (withDemos) {
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.setPadding(0, dp(10), 0, 0);
            LinearLayout demos = new LinearLayout(this);
            hs.addView(demos);
            demos.addView(chip(L.t("Bildirim"), Act.NOTIF));
            demos.addView(chip(L.t("Müzik"), Act.MEDIA));
            demos.addView(chip(L.t("Zamanlayıcı"), Act.TIMER));
            demos.addView(chip(L.t("Şarj"), Act.CHARGE));
            demos.addView(chip(L.t("Sessiz mod"), Act.RINGER));
            demos.addView(chip(L.t("Kulaklık"), Act.AUDIO));
            demos.addView(chip(L.t("Kilit açma"), Act.UNLOCK));
            root.addView(hs);
        }
    }

    private void featurePage(String title, int icon, int color, String key, String desc, int demo) {
        header(title);
        addPreview(false);
        LinearLayout c = card(null);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(new IconBox(this, icon, color), new LinearLayout.LayoutParams(dp(40), dp(40)));
        TextView t = text(L.t("Açık"), 17, TXT, true);
        t.setPadding(dp(14), 0, 0, 0);
        top.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        top.addView(switchOnly(key));
        c.addView(top);
        TextView d = text(desc, 14, SUB, false);
        d.setPadding(0, dp(12), 0, 0);
        d.setLineSpacing(0, 1.15f);
        c.addView(d);
        final int at = cardType(key);
        liveDemo = demo;
        if (demo != 0) {
            Button b = button(L.t("Dene"), 0xFF2E5BFF);
            final int dt = demo;
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    hub.demo(dt);
                }
            });
            c.addView(b, fullW(dp(14)));
        }
        if (at != 0) {
          // küçük hâli olmayan ya da boyutu kendi ayarından gelenler: düşük pil (doğrudan büyük kart), indirme (halka / kendi payı)
          if (at != Act.LOWBAT && at != Act.PROGRESS) {
            LinearLayout sc = card(at == Act.NOTIF ? L.t("Küçük görünüm (afiş)") : L.t("Küçük görünüm"));
            sc.addView(slider(L.t("Genişlik"), "sw" + at, 50, 200, "%"));
            sc.addView(slider(L.t("Yükseklik"), "sh" + at, 50, 200, "%"));
            TextView sct = text(L.t("Sadece bu özelliğin küçük hâli. Boyut ve konum sayfasındaki genel küçük ada ayarıyla çarpılır. Kaydırıcıyı bırakınca adada denenir."), 12, SUB, false);
            sct.setPadding(0, dp(6), 0, 0);
            sc.addView(sct);
          }
            LinearLayout tc = card(L.t("Süre"));
            boolean tempType = at == Act.RINGER || at == Act.AUDIO || at == Act.UNLOCK || at == Act.VOLUME
                    || at == Act.LOWBAT || at == Act.INFO || at == Act.MODE;
            if (tempType) tc.addView(slider(L.t("Görünme süresi"), "dt" + at, 5, 150, L.t(" sn"), 10));
            tc.addView(slider(L.t("Açılan kart kaç saniye açık kalsın"), "xt" + at, 20, 300, L.t(" sn"), 10));
            if (at == Act.NOTIF || at == Act.CHARGE) {
                TextView tt = text(L.t("Küçük hâlin görünme süresi aşağıdaki seçeneklerde."), 12, SUB, false);
                tt.setPadding(0, dp(4), 0, 0);
                tc.addView(tt);
            }
            LinearLayout kc = card(L.t("Açılan kart"));
            kc.addView(slider(L.t("Genişlik"), "ew" + at, 50, 100, "%"));
            kc.addView(slider(L.t("Yükseklik"), "eh" + at, 70, 160, "%"));
            kc.addView(slider(L.t("Köşe yuvarlaklığı"), "er" + at, 0, 150, "%"));
            kc.addView(slider(L.t("Saydamlık"), "eo" + at, 30, 100, "%"));
        }
        final String[] extra = resetKeys(key);
        final String fkey = key;
        Button rs = button(L.t("Bu özelliği varsayılana döndür"), 0xFF2C2D35);
        rs.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.reset(MainActivity.this, at, extra);
                show(currentId, 0);
            }
        });
        resetBtn = rs;
        resetKey = fkey;
    }

    private Button resetBtn;
    private String resetKey;

    /** Sayfanın en altına sıfırlama düğmesi (sayfa kurulduktan sonra eklenir) */
    private void addResetButton() {
        if (resetBtn == null) return;
        LinearLayout c = card(null);
        c.addView(resetBtn, fullW(0));
        resetBtn = null;
    }

    private String[] resetKeys(String key) {
        switch (key) {
            case Prefs.F_CHARGE:
                return new String[]{Prefs.CRING, Prefs.CRING_COLOR, Prefs.CRING_W, Prefs.CRING_GLOW, Prefs.CRING_PCT,
                        Prefs.CHARGE_STYLE, Prefs.CHARGE_COLOR, Prefs.CHARGE_PCT, Prefs.CHARGE_ETA, Prefs.CHARGE_SEC,
                        Prefs.CHARGE_VIBE, Prefs.CHARGE_SOUND, Prefs.F_CHARGE_STAY, Prefs.SF_AUTO, Prefs.SF_COLOR};
            case Prefs.F_PROGRESS:
                return new String[]{Prefs.PROG_STYLE, Prefs.PROG_MARGIN, Prefs.PROG_COLOR, Prefs.PROG_HIDE};
            case Prefs.F_MEDIA:
                return new String[]{Prefs.MUSIC_TINY, Prefs.VINYL, Prefs.ART_COLOR, Prefs.MEDIA_H, Prefs.M_ART, Prefs.M_PLAY, Prefs.M_GAP, Prefs.MEDIA_OPEN};
            case Prefs.F_CALL:
                return new String[]{Prefs.CALL_RING, Prefs.CALL_VIS, Prefs.C_PHOTO, Prefs.C_PHOTO_S, Prefs.CALL_SOLO, Prefs.CALL_POP, Prefs.IN_NEW, Prefs.IN_W, Prefs.IN_H, Prefs.IN_PULSE, Prefs.IN_PULSE_SPD, Prefs.IN_SPIN};
            case Prefs.F_UNLOCK:
                return new String[]{Prefs.UNLOCK_W};
            case Prefs.F_NOTIF:
                return new String[]{Prefs.NOTIF_SEC, Prefs.F_HIDE_HEADSUP};
            case Prefs.F_LOWBAT:
                return new String[]{Prefs.LOWBAT_AT};
            case Prefs.F_SHARE:
                return new String[]{Prefs.SHARE_SEC, Prefs.SHARE_COLOR};
            case Prefs.F_GEMINI:
                return new String[]{Prefs.GEM_STYLE, Prefs.GEM_SPEED, Prefs.GEM_GLOW, Prefs.GEM_DRAWIN, Prefs.GEM_SHARE_TEXT, Prefs.GEM_OVERLAY, Prefs.GEM_LIVE, Prefs.GEM_TAP, Prefs.GEM_OVER};
            case Prefs.F_NAV:
                return new String[]{Prefs.NAV_PIN, Prefs.NAV_NOTIF, Prefs.NAV_3D, Prefs.NAV_ENV_G, Prefs.NAV_TRAVEL,
                        Prefs.NAV_CAR, Prefs.NAV_CAR_COLOR, Prefs.NAV_ENV, Prefs.NAV_ROAD,
                        "navCar1", "navCarColor1", "navEnv1", "navRoad1", "navCar2", "navCarColor2", "navEnv2", "navRoad2",
                        "navCar3", "navCarColor3", "navEnv3", "navRoad3", Prefs.NAV_TKIND,
                        "navTCol0", "navTCol1", "navTCol2", "navTCol3", "navTCol4", "navTCol5"};
            case Prefs.F_MIC:
                return new String[]{Prefs.MIC_PULSE};
            case Prefs.F_RINGER:
                return new String[]{Prefs.RINGER_CARD};
            default:
                return new String[0];
        }
    }

    /** Kameraya oturan halkanın ayarları (uzaklık, kalınlık) */
    private void ringCard(LinearLayout o, int type, boolean thickness) {
        o.addView(slider(L.t("Kameraya uzaklık (bütün halkalar)"), Prefs.RING_G, -80, 80, " dp", 10));
        TextView gh = text(L.t("Telefon kamera deliğini olduğundan biraz büyük bildirebiliyor. 0'da boşluk kalırsa eksiye çek, halka deliğe yaklaşır."), 12, SUB, false);
        gh.setPadding(0, 0, 0, dp(6));
        o.addView(gh);
        if (thickness) o.addView(slider(L.t("Halka kalınlığı (bütün halkalar)"), Prefs.RING_WD, 10, 80, " dp", 10));
    }

    private static final int[] RING_COLORS = {0xFFFF453A, 0xFF34C759, 0xFF4FC3FF, 0xFF2E8BFF, 0xFFFFD60A, 0xFFFFA43A, 0xFFFF5A8A, 0xFFB46CFF, 0xFFFFFFFF};

    private boolean isDefaultDialer() {
        try {
            android.telecom.TelecomManager tm = (android.telecom.TelecomManager) getSystemService(TELECOM_SERVICE);
            return getPackageName().equals(tm.getDefaultDialerPackage());
        } catch (Throwable t) {
            return false;
        }
    }

    /** Android'in "varsayılan arama uygulaması" sorusunu açar; seçim kullanıcının */
    private void askDialerRole() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                Object rm = getSystemService("role");
                Intent i = (Intent) rm.getClass().getMethod("createRequestRoleIntent", String.class).invoke(rm, "android.app.role.DIALER");
                startActivityForResult(i, 5);
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            Intent i = new Intent(android.telecom.TelecomManager.ACTION_CHANGE_DEFAULT_DIALER);
            i.putExtra(android.telecom.TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, getPackageName());
            startActivityForResult(i, 5);
        } catch (Throwable ignored) {
        }
    }

    private void callOptions() {
        LinearLayout o = card(L.t("Görünüm"));
        LinearLayout df = card(L.t("Varsayılan arama uygulaması"));
        final TextView dfs = text("", 14, TXT, false);
        df.addView(dfs);
        final Button dfb = button(L.t("Canlı Ada'yı varsayılan arama uygulaması yap"), 0xFF2E5BFF);
        df.addView(dfb, fullW(dp(10)));
        TextView dfn = text(L.t("Seçince aramalar Canlı Ada'dan geçer: gelen aramayı ada gösterir, adaya dokununca tam ekran arama ekranı açılır (sessiz, tuş takımı, hoparlör / ses çıkışı, beklet, arama ekle, birleştir, kapat). Numara çevirmek için ana sayfadaki \"Tuş takımı\" düğmesine bas. Geri almak için Ayarlar > Uygulamalar > Varsayılan uygulamalar > Telefon uygulamasından Samsung'un uygulamasını seç. Arama kaydını Android başka uygulamalara açmıyor."), 12, SUB, false);
        dfn.setPadding(0, dp(8), 0, 0);
        df.addView(dfn);
        refreshers.add(new Runnable() {
            @Override
            public void run() {
                boolean me = isDefaultDialer();
                dfs.setText(me ? L.t("Şu an varsayılan arama uygulaması Canlı Ada.") : L.t("Şu an varsayılan arama uygulaması başka bir uygulama."));
                dfb.setText(me ? L.t("Tuş takımını aç") : L.t("Canlı Ada'yı varsayılan arama uygulaması yap"));
            }
        });
        dfb.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isDefaultDialer()) {
                    startActivity(new Intent(MainActivity.this, DialerActivity.class));
                    return;
                }
                requestPermissions(new String[]{android.Manifest.permission.READ_CONTACTS, android.Manifest.permission.CALL_PHONE}, 4);
                askDialerRole();
            }
        });
        o.addView(sw(L.t("Kamerada halka"), Prefs.CALL_RING));
        o.addView(sw(L.t("Halka dışa doğru hızlıca açılsın (ada genişlemez)"), Prefs.CALL_POP));
        o.addView(sw(L.t("Tek renk halka (seçilen renk)"), Prefs.CALL_SOLO));
        o.addView(sw(L.t("Gelen aramada yeni görünüm (solda reddet, sağda cevapla)"), Prefs.IN_NEW));
        o.addView(slider(L.t("Gelen arama genişliği"), Prefs.IN_W, 50, 100, "%"));
        o.addView(slider(L.t("Gelen arama yüksekliği"), Prefs.IN_H, 60, 200, "%"));
        o.addView(slider(L.t("Gelen aramada büyüyüp küçülme"), Prefs.IN_PULSE, 0, 20, "%"));
        o.addView(slider(L.t("Büyüyüp küçülme hızı"), Prefs.IN_PULSE_SPD, 25, 300, "%"));
        o.addView(slider(L.t("Gelen aramada halkanın dönme hızı"), Prefs.IN_SPIN, 0, 360, "°/sn"));
        Button inDemo = button(L.t("Gelen aramayı dene"), 0xFF2C2D35);
        inDemo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hub.demoIncoming();
            }
        });
        o.addView(inDemo, fullW(dp(8)));
        ringCard(o, Act.CALL, true);
        o.addView(label(L.t("Senin tarafın, sağ yarı (tek renkte bütün halka)")));
        o.addView(swatches("rc6", RING_COLORS));
        o.addView(label(L.t("Karşı taraf, sol yarı")));
        o.addView(swatches("ro6", RING_COLORS));
        o.addView(sw(L.t("Sağda arayanın fotoğrafı"), Prefs.C_PHOTO));
        o.addView(slider(L.t("Fotoğraf boyutu"), Prefs.C_PHOTO_S, 60, 140, "%"));
        TextView spn = text(L.t("Aramada ada kameranın soluna doğru genişler, orada sessize al düğmesi durur. Dokununca mikrofon kapanır ya da açılır."), 12, SUB, false);
        spn.setPadding(0, dp(6), 0, 0);
        o.addView(spn);
        Button perm = button(L.t("Aramayı kapatma izni ver"), 0xFF2C2D35);
        perm.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestPermissions(new String[]{"android.permission.ANSWER_PHONE_CALLS"}, 3);
            }
        });
        o.addView(perm, fullW(dp(10)));
        TextView pn = text(L.t("Telefon aramasının bildiriminde kapatma düğmesi yoksa, karttaki kırmızı düğme bu izinle aramayı kapatır."), 12, SUB, false);
        pn.setPadding(0, dp(6), 0, 0);
        o.addView(pn);
    }

    private void chargeOptions() {
        LinearLayout rg = card(L.t("Kamera halkası"));
        rg.addView(sw(L.t("Şarjdayken kameranın etrafında halka"), Prefs.CRING));
        TextView rd = text(L.t("Açıkken ada kamera boyutunda kalır, kameranın etrafında pil seviyesiyle dolan bir halka yanar. Kapalıyken aşağıdaki stil kullanılır."), 12, SUB, false);
        rd.setPadding(0, 0, 0, dp(6));
        rg.addView(rd);
        rg.addView(label(L.t("Halka rengi")));
        rg.addView(swatches(Prefs.CRING_COLOR, new int[]{0xFF34C759, 0xFF5BE38C, 0xFF4FC3FF, 0xFFFFE14D, 0xFFFFA43A, 0xFFFF5A8A, 0xFFFFFFFF}));
        rg.addView(slider(L.t("Kameraya uzaklık (bütün halkalar)"), Prefs.RING_G, -80, 80, " dp", 10));
        TextView gh = text(L.t("Telefon kamera deliğini olduğundan biraz büyük bildirebiliyor. 0'da boşluk kalırsa eksiye çek, halka deliğe yaklaşır."), 12, SUB, false);
        gh.setPadding(0, 0, 0, dp(6));
        rg.addView(gh);
        rg.addView(slider(L.t("Halka kalınlığı (bütün halkalar)"), Prefs.RING_WD, 10, 80, " dp", 10));
        rg.addView(sw(L.t("Halkanın sağında yüzde"), Prefs.CRING_PCT));
        rg.addView(sw(L.t("Halkanın uçları yuvarlak (bütün halkalarda)"), Prefs.RING_ROUND));
        rg.addView(sw(L.t("Halka parıldasın"), Prefs.CRING_GLOW));
        LinearLayout st = card(L.t("Diğer stil (halka kapalıyken ve takınca açılan afişte)"));
        st.addView(segment(Prefs.CHARGE_STYLE, new String[]{L.t("Pil"), L.t("Halka"), L.t("Dalga")}));
        TextView sd = text(L.t("Dalga: adanın içi pil seviyesine kadar dalgalı bir sıvıyla dolar."), 12, SUB, false);
        sd.setPadding(0, dp(8), 0, 0);
        st.addView(sd);
        LinearLayout cl = card(L.t("Renk"));
        cl.addView(swatches(Prefs.CHARGE_COLOR, new int[]{0xFF5BE38C, 0xFF4FC3FF, 0xFFFFE14D, 0xFFFFA43A, 0xFFFF5A8A, 0xFFB46CFF, 0xFFFFFFFF}));
        LinearLayout sf = card(L.t("Süper hızlı şarj"));
        sf.addView(sw(L.t("Süper hızlı şarjda rengi kendiliğinden değiştir"), Prefs.SF_AUTO));
        sf.addView(label(L.t("Süper hızlı şarj rengi")));
        sf.addView(swatches(Prefs.SF_COLOR, new int[]{0xFF2E8BFF, 0xFF4FC3FF, 0xFF5BE38C, 0xFFFFE14D, 0xFFFFA43A, 0xFFFF5A8A, 0xFFB46CFF, 0xFFFFFFFF}));
        TextView sft = text(L.t("Şarj cihazı yaklaşık 20 W ve üstünü verince halka, yüzde ve pil bu renge döner, kartta \"Süper hızlı şarj\" yazar. Takınca birkaç saniye sonra anlaşılır."), 12, SUB, false);
        sft.setPadding(0, dp(6), 0, 0);
        sf.addView(sft);
        sf.addView(slider(L.t("Süper hızlı sayılma sınırı"), Prefs.SF_W, 10, 40, " W"));
        final TextView diag = text("", 12, TXT, false);
        diag.setTypeface(android.graphics.Typeface.MONOSPACE);
        diag.setTextIsSelectable(true);
        diag.setPadding(0, dp(8), 0, 0);
        sf.addView(diag);
        final String myPage = currentId;
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (!myPage.equals(currentId) || isFinishing()) return;
                diag.setText(L.t("Ölçüm\n") + hub.chargeDiag());
                ui.postDelayed(this, 1000);
            }
        });
        Button sfb = button(L.t("Süper hızlı şarjı dene"), 0xFF2C2D35);
        sfb.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hub.demoSuperFast();
            }
        });
        sf.addView(sfb, fullW(dp(8)));
        LinearLayout o = card(L.t("Seçenekler"));
        o.addView(sw(L.t("Yüzdeyi göster"), Prefs.CHARGE_PCT));
        o.addView(sw(L.t("Dolma süresini göster"), Prefs.CHARGE_ETA));
        o.addView(sw(L.t("Şarjdayken adada kalsın"), Prefs.F_CHARGE_STAY));
        o.addView(slider(L.t("Takınca görünme süresi"), Prefs.CHARGE_SEC, 2, 8, L.t(" sn")));
        o.addView(sw(L.t("Takınca titreşim"), Prefs.CHARGE_VIBE));
        o.addView(sw(L.t("Takınca ses"), Prefs.CHARGE_SOUND));
    }

    private void mediaStatusCard() {
        LinearLayout c = card(L.t("Durum"));
        final TextView st = text("", 14, TXT, false);
        c.addView(st);
        final Button b = button(L.t("Bildirim erişimini aç"), 0xFF2E5BFF);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
                } catch (Throwable ignored) {
                }
            }
        });
        c.addView(b, fullW(dp(10)));
        refreshers.add(new Runnable() {
            @Override
            public void run() {
                st.setText(hub.mediaStatus());
                boolean on = listenerOn();
                st.setTextColor(on ? TXT : 0xFFFF5A4E);
                b.setVisibility(on && hub.listenerOn() ? View.GONE : View.VISIBLE);
                if (on && !hub.listenerOn()) b.setText(L.t("Bildirim erişimini kapatıp tekrar aç"));
            }
        });
    }

    private int cardType(String key) {
        switch (key) {
            case Prefs.F_NOTIF: return Act.NOTIF;
            case Prefs.F_MEDIA: return Act.MEDIA;
            case Prefs.F_CHARGE: return Act.CHARGE;
            case Prefs.F_LOWBAT: return Act.LOWBAT;
            case Prefs.F_TIMER: return Act.TIMER;
            case Prefs.F_NAV: return Act.NAV;
            case Prefs.F_GEMINI: return Act.GEMINI;
            case Prefs.F_SHARE: return Act.SHARE;
            case Prefs.F_CALL: return Act.CALL;
            case Prefs.F_PROGRESS: return Act.PROGRESS;
            case Prefs.F_RINGER: return Act.RINGER;
            case Prefs.F_AUDIO: return Act.AUDIO;
            case Prefs.F_UNLOCK: return Act.UNLOCK;
            case Prefs.F_VOLUME: return Act.VOLUME;
            case Prefs.F_IDLE_TAP: return Act.INFO;
            case Prefs.F_MIC: return Act.MIC;
            case Prefs.F_MODE: return Act.MODE;
            default: return 0;
        }
    }

    private void notifPage() {
        featurePage(L.t("Bildirimler"), Icons.BELL, 0xFFFF5A4E, Prefs.F_NOTIF,
                L.t("Yeni bildirim gelince ada genişleyip uygulama simgesi, başlık ve yazıyla afiş olur. Dokununca bildirim doğrudan açılır, basılı tutunca büyük kart açılır (yanıt ve düğmeler), yukarı kaydırınca gizlenir, sola kaydırınca silinir."),
                Act.NOTIF);
        LinearLayout o = card(L.t("Seçenekler"));
        o.addView(slider(L.t("Görünme süresi"), Prefs.NOTIF_SEC, 2, 12, L.t(" sn")));
        o.addView(sw(L.t("Sistemin açılır bildirim balonunu gizle"), Prefs.F_HIDE_HEADSUP));
        TextView hh = text(L.t("Bildirim sadece adada açılır. Bildirim panelinde Canlı Ada'nın sessiz bir kopyası kalır, dokununca ve yanıt düğmeleriyle aynı yere gider."), 12, SUB, false);
        hh.setPadding(0, 0, 0, dp(6));
        o.addView(hh);
        o.addView(sw(L.t("Kilitliyken içeriği gizle"), Prefs.F_PRIVATE));
        o.addView(sw(L.t("Kalıcı bildirimleri de göster"), Prefs.F_ONGOING));
        o.addView(sw(L.t("Sola kaydırınca bildirimi sil (yukarı kaydırmak sadece gizler)"), Prefs.F_SWIPE_CLEAR));
        Button ig = button(L.t("Yok sayılan uygulamalar"), 0xFF2C2D35);
        ig.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickIgnored();
            }
        });
        o.addView(ig, fullW(dp(8)));
    }

    private void generalPage() {
        header(L.t("Genel"));
        LinearLayout c = card(null);
        c.addView(sw(L.t("Adayı göster"), Prefs.ENABLED));
        c.addView(sw(L.t("Kilit ekranında göster"), Prefs.F_LOCK));
        c.addView(sw(L.t("Yatay ekranda göster"), Prefs.F_LANDSCAPE));
        c.addView(sw(L.t("Bildirim paneli açılınca adayı gizle"), Prefs.F_HIDE_SHADE));
        c.addView(sw(L.t("Dokunmatik titreşim"), Prefs.HAPTIC));
        c.addView(sw(L.t("Uygulama açıkken onun etkinliğini adada gizle"), Prefs.F_HIDE_FG));
        TextView fgn = text(L.t("Örneğin Spotify açıkken müzik, Haritalar açıkken navigasyon adada görünmez. Erişilebilirlik açık olmalı."), 12, SUB, false);
        fgn.setPadding(0, dp(4), 0, 0);
        c.addView(fgn);
        LinearLayout lc = card("Dil / Language");
        Button lb = button(L.NAMES[langIndex()], 0xFF2C2D35);
        lb.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open("lang");
            }
        });
        lc.addView(lb, new LinearLayout.LayoutParams(-1, dp(44)));
    }

    private int langIndex() {
        String cur = L.chosen(this);
        for (int i = 0; i < L.CODES.length; i++) if (L.CODES[i].equals(cur)) return i;
        return cur.isEmpty() ? L.systemIndex() : 0;
    }

    /** Dil seçimi: ilk açılışta ve Genel sayfasından */
    private void langPage() {
        final boolean first = L.chosen(this).isEmpty();
        header("Dil / Language");
        TextView hi = text(first ? "Canlı Ada\nDilini seç · Choose your language · Sprache wählen · Elige tu idioma · Choisis ta langue"
                : "Dilini seç · Choose your language", 14, SUB, false);
        hi.setPadding(0, 0, 0, dp(10));
        root.addView(hi);
        LinearLayout c = card(null);
        int sel = langIndex();
        for (int i = 0; i < L.CODES.length; i++) {
            final String code = L.CODES[i];
            Button b = button(L.NAMES[i], i == sel ? 0xFF2E5BFF : 0xFF2C2D35);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    L.set(MainActivity.this, code);
                    stack.clear();
                    stack.add("main");
                    if (!first) stack.add("general");
                    if (hub != null) hub.refresh();
                    recreate();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(52));
            if (i > 0) lp.topMargin = dp(8);
            c.addView(b, lp);
        }
    }

    private void sizePage() {
        header(L.t("Boyut ve konum"));
        LinearLayout eg = card(L.t("Ekran boyutu kalibrasyonu (taşmasın)"));
        eg.addView(slider(L.t("Yanlardan en az boşluk"), Prefs.EDGE_SIDE, 0, 40, "dp"));
        eg.addView(slider(L.t("Tepeden en az boşluk"), Prefs.EDGE_TOP, 0, 30, "dp"));
        TextView egt = text(L.t("Kartlar, afişler ve ada ekranın yanlarından ve tepesinden bu kadar içeride kalır, taşmaz. Halkalar her zaman kamerada durur. Kaydırıcıyı bırakınca adada denenir."), 12, SUB, false);
        egt.setPadding(0, dp(6), 0, 0);
        eg.addView(egt);
        addPreview(false);
        LinearLayout k = card(L.t("Kalibrasyon"));
        Button cal = button(L.t("Kalibrasyon ekranını aç"), 0xFF2E5BFF);
        cal.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                wentToCalibrate = true;
                startActivity(new Intent(MainActivity.this, CalibrateActivity.class));
            }
        });
        k.addView(cal, fullW(0));
        Button fit = button(L.t("Kameraya otomatik hizala"), 0xFF2C2D35);
        fit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.clearPos(MainActivity.this);
                show("size", 0);
            }
        });
        k.addView(fit, fullW(dp(8)));
        TextView tip = text(L.t("Kalibrasyon ekranında ada üstte canlı durur, oklarla piksel piksel kaydırırsın."), 12, SUB, false);
        tip.setPadding(0, dp(8), 0, 0);
        k.addView(tip);
        LinearLayout s = card(L.t("Ölçüler"));
        s.addView(slider(L.t("Genişlik"), Prefs.W, 40, 240, "dp"));
        s.addView(slider(L.t("Yükseklik"), Prefs.H, 18, 60, "dp"));
        s.addView(slider(L.t("Köşe yuvarlaklığı"), Prefs.RADIUS, 0, 100, "%"));
        s.addView(slider(L.t("Dikey konum"), Prefs.Y, -20, 120, "dp"));
        s.addView(slider(L.t("Yatay konum"), Prefs.X, -200, 200, "dp"));
        s.addView(slider(L.t("Büyürken kamerayı örtme payı"), Prefs.COVER, 0, 16, "dp"));
        s.addView(slider(L.t("Etkinlikteki genişlik"), Prefs.ACTIVE_W, 120, 340, "dp"));
        s.addView(slider(L.t("Etkinlikteki yükseklik"), Prefs.ACTIVE_H, 20, 80, "dp"));
        s.addView(slider(L.t("Müzik kartı yüksekliği"), Prefs.MEDIA_H, 180, 300, "dp"));
        s.addView(slider(L.t("Açılınca kart genişliği (genel)"), Prefs.EXPAND_W, 50, 100, "%"));
        s.addView(slider(L.t("Açılınca kart yüksekliği (genel)"), Prefs.EXPAND_H, 70, 160, "%"));
        LinearLayout sm = card(L.t("Küçük ada (kamera boyutundaki görünüm)"));
        sm.addView(slider(L.t("Genişlik"), Prefs.SMALL_W, 60, 200, "%"));
        sm.addView(slider(L.t("Yükseklik"), Prefs.SMALL_H, 60, 160, "%"));
        TextView smt = text(L.t("Adanın küçük hâllerinin hepsine uygulanır: zamanlayıcı, kulaklık, zil gibi küçük görünümler ve kameraya oturan müzik, şarj, mikrofon, arama, indirme halkaları. Halka hep kamerada kalır. Kaydırıcıyı bırakınca adada deneme çıkar."), 12, SUB, false);
        smt.setPadding(0, dp(6), 0, 0);
        sm.addView(smt);
    }

    private void idlePage() {
        header(L.t("Boştayken"));
        addPreview(false);
        LinearLayout c = card(null);
        c.addView(segment(Prefs.IDLE, new String[]{L.t("Normal"), L.t("Küçük"), L.t("Gizli")}));
        TextView it = text(L.t("Normal: ada hep görünür. Küçük: sadece kameranın etrafında küçük bir daire. Gizli: boştayken görünmez, bir şey olunca açılır."), 13, SUB, false);
        it.setPadding(0, dp(10), 0, 0);
        c.addView(it);
    }

    private void colorsPage() {
        header(L.t("Renkler"));
        addPreview(true);
        liveDemo = Act.NOTIF;
        LinearLayout c = card(null);
        c.addView(label(L.t("Ada rengi")));
        c.addView(swatches(Prefs.BG, new int[]{0xFF000000, 0xFF1C1C22, 0xFF101A33, 0xFF24123A, 0xFF0E2A22, 0xFF3A1414, 0xFFF2F2F5}));
        c.addView(label(L.t("Vurgu rengi")));
        c.addView(swatches(Prefs.ACCENT, new int[]{0xFF4FC3FF, 0xFF5BE38C, 0xFFFFA43A, 0xFFFF5A8A, 0xFFB46CFF, 0xFFFFE14D, 0xFFFFFFFF}));
        c.addView(slider(L.t("Saydamlık"), Prefs.OPACITY, 30, 100, "%"));
        c.addView(sw(L.t("Kenar ışığı"), Prefs.GLOW));
        c.addView(sw(L.t("Müzikte kapak rengini kullan"), Prefs.ART_COLOR));
    }

    private void animPage() {
        header(L.t("Animasyon"));
        addPreview(true);
        liveDemo = Act.NOTIF;
        LinearLayout c = card(null);
        c.addView(slider(L.t("Hız"), Prefs.SPEED, 25, 300, "%"));
        c.addView(slider(L.t("Yaylanma"), Prefs.BOUNCE, 0, 100, "%"));
        c.addView(sw(L.t("Hareketli efektler (ekolayzır, nabız, parıltı)"), Prefs.FX));
        TextView an = text(L.t("Hız ve yaylanmayı bırakınca adada deneme bildirimi çıkar, farkı hemen görürsün."), 13, SUB, false);
        an.setPadding(0, dp(8), 0, 0);
        c.addView(an);
    }

    private void updatePage() {
        header(L.t("Güncellemeler"));
        LinearLayout c = card(null);
        c.addView(text(L.t("Şu anki sürüm: ") + Updater.currentVersion(this), 16, TXT, true));
        String wn = Updater.localNotes(this, Updater.currentVersion(this));
        if (!wn.isEmpty()) {
            TextView wt = text(L.t("Bu sürümde yeni olanlar:") + "\n" + wn, 13, SUB, false);
            wt.setPadding(0, dp(8), 0, 0);
            c.addView(wt);
        }
        final TextView st = text("", 14, SUB, false);
        st.setPadding(0, dp(8), 0, 0);
        c.addView(st);
        Button chk = button(L.t("Şimdi denetle"), 0xFF2E5BFF);
        chk.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                st.setText(L.t("Denetleniyor…"));
                Updater.check(MainActivity.this, new Updater.Result() {
                    @Override
                    public void done(String newer, String apkUrl, String error) {
                        if (error != null) st.setText(error);
                        else if (newer == null) st.setText(L.t("En son sürümü kullanıyorsun.") + (Updater.remoteName != null && !Updater.remoteName.isEmpty() ? L.t(" (Depodaki sürüm: ") + Updater.remoteName + ")" : ""));
                        else {
                            st.setText(L.t("Yeni sürüm: ") + newer);
                            Updater.offer(MainActivity.this, newer, apkUrl);
                        }
                    }
                });
            }
        });
        c.addView(chk, fullW(dp(12)));
        c.addView(sw(L.t("Açılışta ve günde bir kez kendiliğinden denetle"), Prefs.UPD_AUTO));
        final Button perm = button("", 0xFF2C2D35);
        perm.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Updater.openInstallPermission(MainActivity.this);
            }
        });
        c.addView(perm, fullW(dp(8)));
        refreshers.add(new Runnable() {
            @Override
            public void run() {
                boolean ok = Updater.canInstall(MainActivity.this);
                perm.setText(ok ? L.t("✓ Güncelleme kurma izni var") : L.t("Güncelleme kurma iznini ver"));
            }
        });
        TextView n = text(L.t("Yeni sürümler GitHub'daki ") + Updater.REPO + L.t(" deposundan gelir (depo herkese açık olmalı). Kurulumu Android her seferinde senden onaylatır."), 12, SUB, false);
        n.setPadding(0, dp(10), 0, 0);
        c.addView(n);
        if (getIntent() != null && getIntent().getBooleanExtra("update", false)) {
            getIntent().removeExtra("update");
            chk.performClick();
        }
    }

    // ---------------------------------------------------------------- hata bildir

    /** Uygulama çöktüyse sonraki açılışta bir kez sorar; aynı çökme için tekrar sormaz */
    private void askAboutCrash() {
        String crash = App.lastCrash(this);
        if (crash == null || crash.trim().isEmpty()) return;
        String id = crash.length() > 60 ? crash.substring(0, 60) : crash;
        final android.content.SharedPreferences sp = Prefs.sp(this);
        if (id.equals(sp.getString("crashAsked", null))) return;
        sp.edit().putString("crashAsked", id).apply();
        try {
            new AlertDialog.Builder(this)
                    .setMessage(L.t("Uygulama geçen sefer çöktü. Bildirmek ister misin?"))
                    .setPositiveButton(L.t("Bildir"), new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dd, int w) {
                            Prefs.put(MainActivity.this, "bugCrash", true);
                            open("bug");
                        }
                    })
                    .setNegativeButton(L.t("Vazgeç"), null)
                    .show();
        } catch (Throwable ignored) {
        }
    }

    private android.widget.EditText field(String hint, int minLines) {
        android.widget.EditText e = new android.widget.EditText(this);
        e.setHint(hint);
        e.setHintTextColor(0xFF6E7180);
        e.setTextColor(TXT);
        e.setTextSize(15);
        e.setMinLines(minLines);
        e.setGravity(Gravity.TOP | Gravity.START);
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF23252E);
        g.setCornerRadius(dp(14));
        e.setBackground(g);
        return e;
    }

    private boolean bugPreviewEdited, bugPreviewSetting;
    private android.content.SharedPreferences.OnSharedPreferenceChangeListener bugListener;

    private void bugPage() {
        header(L.t("Hata bildir"));
        final String crash = App.lastCrash(this);
        final boolean hasCrash = crash != null && !crash.trim().isEmpty();
        bugPreviewEdited = false;

        LinearLayout c1 = card(L.t("Konu"));
        String[] topics = new String[BugReport.TOPICS.length];
        for (int i = 0; i < topics.length; i++) topics[i] = L.t(BugReport.TOPICS[i]);
        c1.addView(segment("bugTopic", topics, 3));

        LinearLayout c2 = card(null);
        c2.addView(label(L.t("Ne oldu?") + " *"));
        final android.widget.EditText what = field(L.t("Ne gördün, ne bekliyordun?"), 3);
        c2.addView(what);
        c2.addView(label(L.t("Nasıl tekrar oluyor? (isteğe bağlı)")));
        final android.widget.EditText how = field(L.t("Adım adım: önce şunu açtım, sonra…"), 2);
        c2.addView(how);
        c2.addView(sw(L.t("Cihaz bilgisini ekle"), "bugDev"));
        TextView dn = text(L.t("Uygulama sürümü, telefon modeli, Android ve One UI sürümü, dil, izinler ve açık özellikler."), 12, SUB, false);
        dn.setPadding(0, 0, 0, dp(4));
        c2.addView(dn);
        if (hasCrash) c2.addView(sw(L.t("Son çökme kaydını ekle"), "bugCrash"));

        LinearLayout c3 = card(L.t("Gönderilecek metin"));
        TextView pn = text(L.t("Düzenleyebilirsin. Göndermeden önce kişi adı, telefon numarası, bildirim içeriği, şarkı adı ya da adres olmadığını kontrol et."), 12, SUB, false);
        pn.setPadding(0, 0, 0, dp(8));
        c3.addView(pn);
        final android.widget.EditText preview = field("", 6);
        preview.setTextSize(13);
        preview.setTypeface(Typeface.MONOSPACE);
        c3.addView(preview);
        final Button regen = button(L.t("Baştan oluştur"), 0xFF2C2D35);
        regen.setVisibility(View.GONE);
        c3.addView(regen, fullW(dp(8)));

        final Runnable build = new Runnable() {
            @Override
            public void run() {
                if (bugPreviewEdited) return;
                String dev = Prefs.b(MainActivity.this, "bugDev") ? BugReport.device(MainActivity.this) : null;
                String cr = hasCrash && Prefs.b(MainActivity.this, "bugCrash") ? crash : null;
                bugPreviewSetting = true;
                preview.setText(BugReport.body(Prefs.i(MainActivity.this, "bugTopic"), what.getText().toString(), how.getText().toString(), dev, cr));
                bugPreviewSetting = false;
            }
        };
        android.text.TextWatcher tw = new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int cc) {}
            public void onTextChanged(CharSequence s, int a, int b, int cc) {}
            public void afterTextChanged(android.text.Editable s) {
                build.run();
            }
        };
        what.addTextChangedListener(tw);
        how.addTextChangedListener(tw);
        preview.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int cc) {}
            public void onTextChanged(CharSequence s, int a, int b, int cc) {}
            public void afterTextChanged(android.text.Editable s) {
                if (bugPreviewSetting) return;
                bugPreviewEdited = true; // elle düzenlendi: artık kendiliğinden yenilenmez
                regen.setVisibility(View.VISIBLE);
            }
        });
        regen.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                bugPreviewEdited = false;
                regen.setVisibility(View.GONE);
                build.run();
            }
        });
        refreshers.add(build);
        bugListener = new android.content.SharedPreferences.OnSharedPreferenceChangeListener() {
            @Override
            public void onSharedPreferenceChanged(android.content.SharedPreferences sp, String key) {
                if (key != null && key.startsWith("bug")) build.run(); // konu ya da anahtarlar değişince
            }
        };
        Prefs.sp(this).registerOnSharedPreferenceChangeListener(bugListener);
        build.run();

        LinearLayout c4 = card(null);
        TextView pub = text(L.t("GitHub'daki bildirimler herkese açıktır."), 13, 0xFFFFB13B, true);
        pub.setPadding(0, 0, 0, dp(6));
        c4.addView(pub);
        Button gh = button(L.t("GitHub'da aç"), 0xFF2E5BFF);
        c4.addView(gh, fullW(0));
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        Button copy = button(L.t("Kopyala"), 0xFF2C2D35), share = button(L.t("Paylaş"), 0xFF2C2D35);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, dp(46), 1), l2 = new LinearLayout.LayoutParams(0, dp(46), 1);
        l2.leftMargin = dp(8);
        row2.addView(copy, l1);
        row2.addView(share, l2);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.topMargin = dp(8);
        c4.addView(row2, rl);
        TextView alt = text(L.t("GitHub hesabın yoksa metni kopyalayıp ya da paylaşıp bana başka yoldan gönderebilirsin."), 12, SUB, false);
        alt.setPadding(0, dp(8), 0, 0);
        c4.addView(alt);

        gh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!bugReady(what)) return;
                String body = preview.getText().toString();
                String title = BugReport.title(Prefs.i(MainActivity.this, "bugTopic"), what.getText().toString());
                String[] u = BugReport.fitUrl(Updater.PAGE, title, body, L.t("(kısaltıldı; tam metin panoya kopyalandı, buraya yapıştırabilirsin)"));
                if ("1".equals(u[1])) {
                    copyText(title + "\n\n" + body);
                    android.widget.Toast.makeText(MainActivity.this, L.t("Metin çok uzundu: kısalttım ve tamamını panoya kopyaladım. GitHub'da yapıştırabilirsin."), android.widget.Toast.LENGTH_LONG).show();
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u[0])).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Throwable t) {
                    android.widget.Toast.makeText(MainActivity.this, L.t("Tarayıcı açılamadı."), android.widget.Toast.LENGTH_LONG).show();
                }
            }
        });
        copy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!bugReady(what)) return;
                copyText(BugReport.title(Prefs.i(MainActivity.this, "bugTopic"), what.getText().toString()) + "\n\n" + preview.getText());
                android.widget.Toast.makeText(MainActivity.this, L.t("Panoya kopyalandı."), android.widget.Toast.LENGTH_SHORT).show();
            }
        });
        share.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!bugReady(what)) return;
                String title = BugReport.title(Prefs.i(MainActivity.this, "bugTopic"), what.getText().toString());
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_SUBJECT, "Canlı Ada: " + title);
                i.putExtra(Intent.EXTRA_TEXT, title + "\n\n" + preview.getText());
                try {
                    startActivity(Intent.createChooser(i, L.t("Paylaş")));
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** "Ne oldu?" boşsa gönderilmez */
    private boolean bugReady(android.widget.EditText what) {
        if (what.getText().toString().trim().isEmpty()) {
            what.setError(L.t("Önce ne olduğunu yaz."));
            what.requestFocus();
            android.widget.Toast.makeText(this, L.t("Önce ne olduğunu yaz."), android.widget.Toast.LENGTH_SHORT).show();
            return false;
        }
        return true;
    }

    private void copyText(String s) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Canlı Ada", s));
        } catch (Throwable ignored) {
        }
    }

    private void helpPage() {
        header(L.t("Hareketler"));
        LinearLayout c = card(null);
        c.addView(text(L.t("• Dokun: büyüt / küçült\n• Basılı tut: her özellikte büyük kartı aç (boştayken saat ve pil kartı)\n")
                + L.t("• Büyük kart açıkken basılı tut: uygulamayı aç\n")
                + L.t("• Zamanlayıcı, arama, indirme kartlarında bildirimin kendi düğmeleri (duraklat, durdur...) çıkar\n")
                + L.t("• Yukarı kaydır: kapat\n• Aşağı kaydır: büyüt\n• Müzikte sola / sağa kaydır: sonraki / önceki\n")
                + L.t("• Yandaki baloncuğa dokun: iki etkinliğin yerini değiştir"), 15, TXT, false));
    }

    private void permPage() {
        header(L.t("İzinler"));
        LinearLayout c = card(null);
        final TextView stateText = text("", 14, TXT, true);
        stateText.setPadding(0, 0, 0, dp(8));
        c.addView(stateText);
        refreshers.add(new Runnable() {
            @Override
            public void run() {
                if (hub.hostIsAccessibility()) {
                    stateText.setText(L.t("● Ada çalışıyor"));
                    stateText.setTextColor(0xFF5BE38C);
                } else if (hub.hasWindow()) {
                    stateText.setText(L.t("● Ada yedek modda çalışıyor (erişilebilirliği açarsan daha iyi olur)"));
                    stateText.setTextColor(0xFFFFB443);
                } else {
                    stateText.setText(L.t("● Ada kapalı: aşağıdaki izinleri ver"));
                    stateText.setTextColor(0xFFFF5A4E);
                }
            }
        });
        if (Build.VERSION.SDK_INT >= 33) {
            c.addView(permRow(L.t("Kısıtlı ayarlar (önce bu)"), L.t("Telefon izin vermezse: Uygulama bilgisi → sağ üst ⋮ → Kısıtlı ayarlara izin ver"),
                    null, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));
        }
        c.addView(permRow(L.t("Erişilebilirlik (ana izin)"), L.t("Yüklü uygulamalar → Canlı Ada → aç. Adayı durum çubuğunun üstüne çizer."),
                new Check() {
                    @Override
                    public boolean ok() {
                        return accessibilityOn();
                    }
                }, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        c.addView(permRow(L.t("Bildirim erişimi"), L.t("Bildirimler, müzik, zamanlayıcı ve aramalar için."),
                new Check() {
                    @Override
                    public boolean ok() {
                        return listenerOn();
                    }
                }, new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")));
        if (Build.VERSION.SDK_INT >= 33) {
            Intent ni = new Intent("android.settings.APP_NOTIFICATION_SETTINGS");
            ni.putExtra("android.provider.extra.APP_PACKAGE", getPackageName());
            c.addView(permRow(L.t("Bildirim gönderme"), L.t("Sistem balonunu gizlerken bildirimin panelde kalması için."),
                    new Check() {
                        @Override
                        public boolean ok() {
                            return postOk();
                        }
                    }, ni));
        }
        c.addView(permRow(L.t("Rahatsız Etmeyin erişimi"), L.t("Zil kartındaki Sessiz düğmesi için."),
                new Check() {
                    @Override
                    public boolean ok() {
                        android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                        return nm != null && nm.isNotificationPolicyAccessGranted();
                    }
                }, new Intent("android.settings.NOTIFICATION_POLICY_ACCESS_SETTINGS")));
        c.addView(permRow(L.t("Pil kısıtlaması yok"), L.t("Telefonun adayı kapatmaması için."),
                new Check() {
                    @Override
                    public boolean ok() {
                        return batteryOk();
                    }
                }, new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))));
        c.addView(permRow(L.t("Diğer uygulamaların üstünde (yedek)"), L.t("Erişilebilirliği açmazsan ada bununla çalışır."),
                new Check() {
                    @Override
                    public boolean ok() {
                        return Settings.canDrawOverlays(MainActivity.this);
                    }
                }, new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
    }

    interface Check {
        boolean ok();
    }

    private View permRow(String t, String s, final Check check, final Intent intent) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        final TextView tt = text(t, 15, TXT, true);
        tx.addView(tt);
        tx.addView(text(s, 12, SUB, false));
        row.addView(tx, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        final Button b = button(L.t("Aç"), 0xFF2E5BFF);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(intent);
                } catch (Throwable e) {
                    try {
                        startActivity(new Intent(Settings.ACTION_SETTINGS));
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        blp.leftMargin = dp(10);
        row.addView(b, blp);
        if (check != null) {
            refreshers.add(new Runnable() {
                @Override
                public void run() {
                    boolean ok = check.ok();
                    b.setText(ok ? L.t("✓ Açık") : L.t("Aç"));
                    tint(b, ok ? 0xFF1F3A2A : 0xFF2E5BFF);
                    b.setTextColor(ok ? 0xFF5BE38C : Color.WHITE);
                }
            });
        }
        return row;
    }

    private boolean accessibilityOn() {
        String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (s == null) return false;
        String me = new ComponentName(this, IslandService.class).flattenToString();
        String me2 = new ComponentName(this, IslandService.class).flattenToShortString();
        for (String p : s.split(":")) if (p.equalsIgnoreCase(me) || p.equalsIgnoreCase(me2)) return true;
        return false;
    }

    private boolean listenerOn() {
        String s = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(getPackageName());
    }

    // ---------------------------------------------------------------- yok sayılanlar

    private void pickIgnored() {
        final PackageManager pm = getPackageManager();
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> ris = pm.queryIntentActivities(i, 0);
        final List<String[]> apps = new ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (ResolveInfo ri : ris) {
            String p = ri.activityInfo.packageName;
            if (p.equals(getPackageName()) || !seen.add(p)) continue;
            apps.add(new String[]{p, ri.loadLabel(pm).toString()});
        }
        Collections.sort(apps, new Comparator<String[]>() {
            @Override
            public int compare(String[] a, String[] b) {
                return a[1].compareToIgnoreCase(b[1]);
            }
        });
        final Set<String> ign = Prefs.ignored(this);
        String[] labels = new String[apps.size()];
        final boolean[] checked = new boolean[apps.size()];
        for (int k = 0; k < apps.size(); k++) {
            labels[k] = apps.get(k)[1];
            checked[k] = ign.contains(apps.get(k)[0]);
        }
        new AlertDialog.Builder(this)
                .setTitle(L.t("Bu uygulamaların bildirimleri adada görünmesin"))
                .setMultiChoiceItems(labels, checked, new DialogInterface.OnMultiChoiceClickListener() {
                    @Override
                    public void onClick(DialogInterface dd, int w, boolean is) {
                        checked[w] = is;
                    }
                })
                .setPositiveButton(L.t("Kaydet"), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dd, int w) {
                        ign.clear();
                        for (int k = 0; k < apps.size(); k++) if (checked[k]) ign.add(apps.get(k)[0]);
                        Prefs.setIgnored(MainActivity.this, ign);
                    }
                })
                .setNegativeButton(L.t("Vazgeç"), null)
                .show();
    }

    // ---------------------------------------------------------------- arayüz parçaları

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private TextView label(String s) {
        TextView t = text(s, 14, SUB, false);
        t.setPadding(0, dp(10), 0, dp(6));
        return t;
    }

    private LinearLayout card(String title) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setCornerRadius(dp(20));
        c.setBackground(g);
        if (title != null) {
            TextView t = text(title, 17, TXT, true);
            t.setPadding(0, 0, 0, dp(8));
            c.addView(t);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        root.addView(c, lp);
        return c;
    }

    private LinearLayout.LayoutParams fullW(int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        lp.topMargin = top;
        return lp;
    }

    private void tint(View v, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(23));
        v.setBackground(g);
    }

    private Button button(String s, int color) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(14);
        b.setPadding(dp(16), 0, dp(16), 0);
        b.setStateListAnimator(null);
        tint(b, color);
        return b;
    }

    private View chip(String s, final int type) {
        Button b = button(s, 0xFF23252E);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hub.demo(type);
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        lp.rightMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    /** Ayar değişti: bu sayfanın özelliğini adada hemen göster */
    private void changed() {
        if (liveDemo == 0) return;
        ui.removeCallbacks(liveDemoR);
        ui.postDelayed(liveDemoR, 350);
    }

    private View sw(String s, final String key) {
        Switch w = new Switch(this);
        w.setText(s);
        w.setTextColor(TXT);
        w.setTextSize(15);
        w.setPadding(0, dp(8), 0, dp(8));
        w.setChecked(Prefs.b(this, key));
        int[][] st = new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}};
        w.setThumbTintList(new ColorStateList(st, new int[]{0xFFFFFFFF, 0xFFB0B3BD}));
        w.setTrackTintList(new ColorStateList(st, new int[]{0xFF2E5BFF, 0xFF3A3C46}));
        w.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                Prefs.put(MainActivity.this, key, on);
            }
        });
        return w;
    }

    private View slider(final String name, final String key, final int min, int max, final String unit) {
        return slider(name, key, min, max, unit, 1);
    }

    private static String fmt(int v, int div) {
        if (div <= 1) return String.valueOf(v);
        return String.format(new Locale("tr"), "%.1f", v / (float) div);
    }

    private View slider(final String name, final String key, final int min, int max, final String unit, final int div) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(6), 0, dp(2));
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        TextView n = text(name, 15, TXT, false);
        top.addView(n, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        final TextView val = text("", 14, SUB, false);
        top.addView(val);
        box.addView(top);
        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        int v = Prefs.i(this, key);
        sb.setProgress(Math.max(0, Math.min(max - min, v - min)));
        sb.setProgressTintList(ColorStateList.valueOf(0xFF2E5BFF));
        sb.setThumbTintList(ColorStateList.valueOf(0xFFFFFFFF));
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF3A3C46));
        val.setText(fmt(v, div) + unit);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                val.setText(fmt(p + min, div) + unit);
                if (user) Prefs.put(MainActivity.this, key, p + min);
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                // ayar değişince o özelliği adada hemen göster
                if (Prefs.SPEED.equals(key) || Prefs.BOUNCE.equals(key)) hub.demo(Act.NOTIF);
                else if (Prefs.SMALL_W.equals(key) || Prefs.SMALL_H.equals(key)) hub.demoShow(Act.MIC);
                else if (Prefs.IN_W.equals(key) || Prefs.IN_H.equals(key) || Prefs.IN_PULSE.equals(key)
                        || Prefs.IN_PULSE_SPD.equals(key) || Prefs.IN_SPIN.equals(key)) hub.demoIncomingShow();
                else if (Prefs.EDGE_SIDE.equals(key) || Prefs.EDGE_TOP.equals(key)) hub.demo(Act.NOTIF);
                else if (Prefs.CAM_SPIN.equals(key) || Prefs.CAM_SEG.equals(key)) { if (!hub.demoBothRunning()) hub.demoCam(true); else changed(); } // gelen arama görünümünde göster
                else changed();
            }
        });
        box.addView(sb);
        return box;
    }

    /** Değer seçimi: düğmeler, seçilen değerin kendisi kaydedilir */
    private View choice(final String key, final int[] vals, final String unit) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        final List<Button> bs = new ArrayList<>();
        final Runnable paint = new Runnable() {
            @Override
            public void run() {
                int sel = IslandView.div100(Prefs.i(MainActivity.this, key));
                for (int k = 0; k < bs.size(); k++) tint(bs.get(k), vals[k] == sel ? 0xFF2E5BFF : 0xFF2C2D35);
            }
        };
        int perRow = 5;
        LinearLayout row = null;
        for (int k = 0; k < vals.length; k++) {
            if (k % perRow == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
                if (k > 0) rp.topMargin = dp(8);
                box.addView(row, rp);
            }
            final int v = vals[k];
            Button b = button(v + unit, 0xFF2C2D35);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View vw) {
                    Prefs.put(MainActivity.this, key, v);
                    paint.run();
                    changed();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), 1);
            if (k % perRow > 0) lp.leftMargin = dp(6);
            row.addView(b, lp);
            bs.add(b);
        }
        int rest = (perRow - vals.length % perRow) % perRow;
        for (int k = 0; k < rest; k++) {
            View sp = new View(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), 1);
            lp.leftMargin = dp(6);
            row.addView(sp, lp);
        }
        paint.run();
        return box;
    }

    /** Başlığa dokununca aşağı açılan ayar grubu; açılınca deneme o yolculuk tarzıyla gösterilir */
    private LinearLayout fold(LinearLayout parent, final String title, final int mode) {
        final TextView h = text(title + "   ▾", 15, TXT, true);
        h.setPadding(0, dp(14), 0, dp(10));
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(View.GONE);
        body.setPadding(dp(8), 0, 0, dp(8));
        h.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean open = body.getVisibility() != View.VISIBLE;
                body.setVisibility(open ? View.VISIBLE : View.GONE);
                h.setText(title + (open ? "   ▴" : "   ▾"));
                if (open) hub.demoNavMode(mode);
            }
        });
        View line = new View(this);
        line.setBackgroundColor(0xFF2C2D35);
        parent.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
        parent.addView(h);
        parent.addView(body);
        return body;
    }

    /** Çok seçenekli: satır başına perRow düğme */
    private View segment(final String key, String[] names, int perRow) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        final List<Button> bs = new ArrayList<>();
        final Runnable paint = new Runnable() {
            @Override
            public void run() {
                int sel = Prefs.i(MainActivity.this, key);
                for (int k = 0; k < bs.size(); k++) tint(bs.get(k), k == sel ? 0xFF2E5BFF : 0xFF2C2D35);
            }
        };
        LinearLayout row = null;
        for (int k = 0; k < names.length; k++) {
            if (k % perRow == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
                if (k > 0) rp.topMargin = dp(8);
                col.addView(row, rp);
            }
            final int idx = k;
            Button b = button(names[k], 0xFF2C2D35);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Prefs.put(MainActivity.this, key, idx);
                    paint.run();
                    changed();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1);
            if (k % perRow > 0) lp.leftMargin = dp(8);
            row.addView(b, lp);
            bs.add(b);
        }
        for (int k = names.length % perRow; k > 0 && k < perRow; k++) { // son satırı hizala
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1);
            lp.leftMargin = dp(8);
            row.addView(new View(this), lp);
        }
        paint.run();
        return col;
    }

    private View segment(final String key, String[] names) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final List<Button> bs = new ArrayList<>();
        final Runnable paint = new Runnable() {
            @Override
            public void run() {
                int sel = Prefs.i(MainActivity.this, key);
                for (int k = 0; k < bs.size(); k++) tint(bs.get(k), k == sel ? 0xFF2E5BFF : 0xFF2C2D35);
            }
        };
        for (int k = 0; k < names.length; k++) {
            final int idx = k;
            Button b = button(names[k], 0xFF2C2D35);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Prefs.put(MainActivity.this, key, idx);
                    paint.run();
                    changed();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1);
            if (k > 0) lp.leftMargin = dp(8);
            row.addView(b, lp);
            bs.add(b);
        }
        paint.run();
        return row;
    }

    private View swatches(final String key, final int[] colors) {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        hs.addView(row);
        final List<View> vs = new ArrayList<>();
        final Runnable paint = new Runnable() {
            @Override
            public void run() {
                int sel = Prefs.i(MainActivity.this, key);
                for (int k = 0; k < vs.size(); k++) {
                    GradientDrawable g = new GradientDrawable();
                    g.setShape(GradientDrawable.OVAL);
                    g.setColor(colors[k]);
                    g.setStroke(dp(colors[k] == sel ? 3 : 1), colors[k] == sel ? 0xFF2E5BFF : 0xFF3A3C46);
                    vs.get(k).setBackground(g);
                }
            }
        };
        for (int k = 0; k < colors.length; k++) {
            final int c = colors[k];
            View v = new View(this);
            v.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View vv) {
                    Prefs.put(MainActivity.this, key, c);
                    paint.run();
                    changed();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(38), dp(38));
            lp.rightMargin = dp(10);
            row.addView(v, lp);
            vs.add(v);
        }
        paint.run();
        return hs;
    }
}
