package com.mert.ada;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.ContactsContract;
import android.telecom.Call;
import android.telecom.CallAudioState;
import android.telecom.InCallService;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Canlı Ada varsayılan arama uygulaması olunca Android aramaları buraya verir.
 * Cevaplama ve kapatmayı ada yapar; tam ekran arama ekranı CallActivity'dir.
 */
public class CallService extends InCallService {
    static CallService inst;
    static final List<Call> calls = new ArrayList<>();
    private static final String CH_IN = "gelen_arama", CH_ON = "suren_arama";
    private static final int NOTIF_ID = 4242;
    private final Handler h = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock prox;

    private final Call.Callback cb = new Call.Callback() {
        @Override
        public void onStateChanged(Call call, int state) {
            changed();
        }

        @Override
        public void onDetailsChanged(Call call, Call.Details details) {
            changed();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        inst = this;
        channels();
    }

    @Override
    public void onDestroy() {
        releaseProx();
        if (inst == this) inst = null;
        super.onDestroy();
    }

    @Override
    public void onCallAdded(Call call) {
        calls.add(call);
        call.registerCallback(cb);
        changed();
        if (call.getState() == Call.STATE_RINGING) {
            // ekran kapalıysa ya da kilitliyse tam ekran arama ekranı açılır; açıksa ada gösterir
            Hub hub = Hub.get(this);
            if (!hub.screenOn() || hub.locked()) openScreen(this);
        }
    }

    @Override
    public void onCallRemoved(Call call) {
        call.unregisterCallback(cb);
        calls.remove(call);
        changed();
    }

    @Override
    public void onCallAudioStateChanged(CallAudioState audioState) {
        changed();
    }

    private void changed() {
        h.post(new Runnable() {
            @Override
            public void run() {
                try {
                    Hub.get(CallService.this).telecomChanged();
                } catch (Throwable ignored) {
                }
                updateNotif();
                updateProx();
                CallActivity.refreshAll();
            }
        });
    }

    // ------------------------------------------------------------ yardımcılar (her yerden)

    static boolean active() {
        return inst != null && primary() != null;
    }

    /** Öne çıkan arama: gelen, sonra süren, sonra aranan, sonra beklemedeki */
    static Call primary() {
        Call best = null;
        int bestRank = 99;
        for (Call c : new ArrayList<>(calls)) {
            int s = c.getState();
            int rank = s == Call.STATE_RINGING ? 0 : s == Call.STATE_ACTIVE ? 1
                    : (s == Call.STATE_DIALING || s == Call.STATE_CONNECTING) ? 2 : s == Call.STATE_HOLDING ? 3 : 99;
            if (rank < bestRank) {
                bestRank = rank;
                best = c;
            }
        }
        return best;
    }

    static String number(Call c) {
        try {
            Uri u = c.getDetails().getHandle();
            return u != null ? u.getSchemeSpecificPart() : "";
        } catch (Throwable t) {
            return "";
        }
    }

    /** Kişi adı: rehberden, yoksa numara */
    static String name(Context ctx, Call c) {
        String n = number(c);
        try {
            Object dn = c.getDetails().getClass().getMethod("getContactDisplayName").invoke(c.getDetails());
            if (dn != null && !dn.toString().isEmpty()) return dn.toString();
        } catch (Throwable ignored) {
        }
        try {
            String cn = c.getDetails().getCallerDisplayName();
            if (cn != null && !cn.isEmpty()) return cn;
        } catch (Throwable ignored) {
        }
        String[] r = lookup(ctx, n);
        if (r != null && r[0] != null) return r[0];
        return n.isEmpty() ? L.t("Bilinmeyen numara") : n;
    }

    static Drawable photo(Context ctx, Call c) {
        String[] r = lookup(ctx, number(c));
        if (r == null || r[1] == null) return null;
        try {
            InputStream in = ctx.getContentResolver().openInputStream(Uri.parse(r[1]));
            Bitmap b = BitmapFactory.decodeStream(in);
            if (in != null) in.close();
            return b != null ? new BitmapDrawable(ctx.getResources(), b) : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** {ad, fotoğraf adresi} */
    private static String[] lookup(Context ctx, String num) {
        if (num == null || num.isEmpty()) return null;
        if (ctx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return null;
        Cursor cur = null;
        try {
            Uri u = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(num));
            cur = ctx.getContentResolver().query(u, new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME,
                    ContactsContract.PhoneLookup.PHOTO_URI}, null, null, null);
            if (cur != null && cur.moveToFirst()) return new String[]{cur.getString(0), cur.getString(1)};
        } catch (Throwable ignored) {
        } finally {
            if (cur != null) cur.close();
        }
        return null;
    }

    static boolean muted() {
        try {
            return inst != null && inst.getCallAudioState() != null && inst.getCallAudioState().isMuted();
        } catch (Throwable t) {
            return false;
        }
    }

    static void setMute(boolean on) {
        if (inst != null) inst.setMuted(on);
    }

    static int route() {
        try {
            return inst != null && inst.getCallAudioState() != null ? inst.getCallAudioState().getRoute() : CallAudioState.ROUTE_EARPIECE;
        } catch (Throwable t) {
            return CallAudioState.ROUTE_EARPIECE;
        }
    }

    static int routes() {
        try {
            return inst != null && inst.getCallAudioState() != null ? inst.getCallAudioState().getSupportedRouteMask() : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    static void setRoute(int r) {
        if (inst != null) inst.setAudioRoute(r);
    }

    /** Hoparlörü aç / kapat (kapatınca kulaklık ya da kulaklık takılıysa o) */
    static void toggleSpeaker() {
        if (route() == CallAudioState.ROUTE_SPEAKER) {
            int m = routes();
            if ((m & CallAudioState.ROUTE_BLUETOOTH) != 0) setRoute(CallAudioState.ROUTE_BLUETOOTH);
            else if ((m & CallAudioState.ROUTE_WIRED_HEADSET) != 0) setRoute(CallAudioState.ROUTE_WIRED_HEADSET);
            else setRoute(CallAudioState.ROUTE_EARPIECE);
        } else {
            setRoute(CallAudioState.ROUTE_SPEAKER);
        }
    }

    static void openScreen(Context ctx) {
        try {
            Intent i = new Intent(ctx, CallActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            ctx.startActivity(i);
        } catch (Throwable ignored) {
        }
    }

    static PendingIntent screenIntent(Context ctx) {
        Intent i = new Intent(ctx, CallActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(ctx, 77, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    // ------------------------------------------------------------ kulağa koyunca ekran kararsın

    /** Süren aramada ses kulaklıktan geliyorsa yakınlık sensörü ekranı ve dokunmayı kapatır */
    private void updateProx() {
        Call c = primary();
        boolean want = c != null && (c.getState() == Call.STATE_ACTIVE || c.getState() == Call.STATE_DIALING
                || c.getState() == Call.STATE_CONNECTING) && route() == CallAudioState.ROUTE_EARPIECE;
        if (want) {
            if (prox == null) {
                try {
                    PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                    prox = pm.newWakeLock(32 /* PROXIMITY_SCREEN_OFF_WAKE_LOCK */, "CanliAda:yakinlik");
                } catch (Throwable ignored) {
                }
            }
            if (prox != null && !prox.isHeld()) {
                try {
                    prox.acquire(3 * 60 * 60 * 1000L);
                } catch (Throwable ignored) {
                }
            }
        } else {
            releaseProx();
        }
    }

    private void releaseProx() {
        if (prox != null && prox.isHeld()) {
            try {
                prox.release(1 /* RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY */);
            } catch (Throwable ignored) {
            }
        }
    }

    // ------------------------------------------------------------ bildirim (Android arama uygulamasından bunu ister)

    private void channels() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            Class<?> cls = Class.forName("android.app.NotificationChannel");
            java.lang.reflect.Constructor<?> k = cls.getConstructor(String.class, CharSequence.class, int.class);
            Object in = k.newInstance(CH_IN, L.t("Gelen aramalar"), 4); // IMPORTANCE_HIGH
            cls.getMethod("setSound", Uri.class, android.media.AudioAttributes.class).invoke(in, null, null); // zil sesini Android çalar
            nm.getClass().getMethod("createNotificationChannel", cls).invoke(nm, in);
            Object on = k.newInstance(CH_ON, L.t("Süren aramalar"), 2); // IMPORTANCE_LOW
            nm.getClass().getMethod("createNotificationChannel", cls).invoke(nm, on);
        } catch (Throwable ignored) {
        }
    }

    private void updateNotif() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        Call c = primary();
        if (c == null) {
            nm.cancel(NOTIF_ID);
            try {
                stopForeground(true);
            } catch (Throwable ignored) {
            }
            return;
        }
        boolean ringing = c.getState() == Call.STATE_RINGING;
        Notification.Builder b;
        try {
            b = (Notification.Builder) Notification.Builder.class.getConstructor(Context.class, String.class)
                    .newInstance(this, ringing ? CH_IN : CH_ON);
        } catch (Throwable t) {
            b = new Notification.Builder(this);
        }
        b.setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(name(this, c))
                .setContentText(ringing ? L.t("Gelen arama") : c.getState() == Call.STATE_HOLDING ? L.t("Beklemede")
                        : c.getState() == Call.STATE_ACTIVE ? L.t("Arama sürüyor") : L.t("Aranıyor…"))
                .setCategory(Notification.CATEGORY_CALL)
                .setOngoing(true)
                .setContentIntent(screenIntent(this));
        if (ringing) b.setFullScreenIntent(screenIntent(this), true);
        long ct = 0;
        try {
            ct = c.getDetails().getConnectTimeMillis();
        } catch (Throwable ignored) {
        }
        if (!ringing && ct > 0) b.setWhen(ct).setUsesChronometer(true);
        try {
            nm.notify(NOTIF_ID, b.build());
        } catch (Throwable ignored) {
        }
    }
}
