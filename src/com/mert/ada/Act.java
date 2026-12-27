package com.mert.ada;

import android.app.PendingIntent;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;

/** Adada gösterilen bir olay ya da canlı etkinlik. */
final class Act {
    // Türler
    static final int NOTIF = 1, MEDIA = 2, CHARGE = 3, RINGER = 4, TIMER = 5, CALL = 6, PROGRESS = 7,
            AUDIO = 8, UNLOCK = 9, VOLUME = 10, INFO = 11, LOWBAT = 12, SETUP = 13, MIC = 14, MODE = 15, NAV = 16, GEMINI = 17, SHARE = 18;

    // Simge kodları (Icons)
    final int type;
    String key;            // bildirim anahtarı ya da sabit ad
    String pkg;
    int icon;              // Icons.*
    Drawable appIcon;      // uygulama simgesi
    Drawable bigIcon;      // bildirimin büyük resmi
    Bitmap art;            // albüm kapağı
    String title = "", text = "", side = "";
    int color;             // vurgu rengi
    boolean cam;           // MIC türünde: kamera kullanımda (mavi halka)
    boolean lowRing;
    int travel, transitKind = -1; // toplu taşıma aracı: 0 otobüs, 1 metrobüs, 2 tramvay, 3 metro, 4 tren, 5 vapur
    boolean navAsking, navAnswered;
    boolean shareBump; // ekran paylaşımı: halkanın sağındaki çıkıntı açık // navigasyon başında "nasıl gidiyorsun?" sorusu
    float navLastM = -1, navSpeed; long navMoveAt; String navLastTitle; // navigasyon yolculuk tarzı: 0 araba, 1 yürüyüş, 2 bisiklet, 3 toplu taşıma
    boolean geminiLive, screenShare, liveCam; // liveCam: denemede kamera açık // Gemini Live açık / ekran paylaşımında
    boolean micNote;       // uygulamanın "mikrofon açık" bildirimi (ör. Claude sesli görüşme)
    int appMuted = -1;     // o bildirimin düğmesine göre: 1 sessizde, 0 açık, -1 bilinmiyor       // LOWBAT türünde: karta dokunulmadı, kamerada nabız gibi kırmızı halka
    float progress = -1f;  // 0..1, yoksa -1
    long base;             // kronometre tabanı (ms, System.currentTimeMillis)
    boolean countDown;
    boolean playing;
    long posMs, durMs, posAt;
    float speed = 1f;
    PendingIntent intent;
    android.app.Notification.Action[] actions;
    java.util.List<Btn> btns = new java.util.ArrayList<>();
    boolean paused;        // adanın kendi zamanlayıcısı / kronometresi duraklatıldı mı
    long remain;           // duraklatılınca kalan (zamanlayıcı) ya da geçen (kronometre) süre

    /** Kaynak uygulamanın bildiriminden gelen bir düğme */
    static final class Btn {
        String label;
        PendingIntent pi;
        android.app.Notification.Action action; // yazı isteyen (yanıtla) düğmeler için
        int color;

        Btn(String label, PendingIntent pi, android.app.Notification.Action action, int color) {
            this.label = label;
            this.pi = pi;
            this.action = action;
            this.color = color;
        }

        boolean needsText() {
            return action != null && action.getRemoteInputs() != null && action.getRemoteInputs().length > 0;
        }
    }
    long until;            // geçici olaylar için bitiş zamanı (uptime ms), 0 = kalıcı
    long tempTotal;        // geçici olayın toplam süresi
    int priority;
    int mode;              // zil modu gibi ek bilgi
    long since;
    Object tc;             // Canlı Ada varsayılan arama uygulamasıyken Android'in arama nesnesi (android.telecom.Call)
    boolean voip;          // sesli görüşme bildirimi (kronometreli, saat uygulaması değil)            // indirme: yan parçaların görünmeye başladığı an (uptime ms)          // büyük olan önde

    Act(int type) {
        this.type = type;
    }

    boolean temporary() {
        return until != 0;
    }

    boolean live() {
        return type == TIMER || type == CALL || type == PROGRESS || type == MEDIA || type == CHARGE || type == MIC;
    }

    long mediaPos() {
        if (!playing) return posMs;
        long p = posMs + (long) ((android.os.SystemClock.elapsedRealtime() - posAt) * speed);
        return durMs > 0 ? Math.min(p, durMs) : p;
    }
}
