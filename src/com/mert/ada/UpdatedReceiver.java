package com.mert.ada;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Canlı Ada güncellenince: "güncellendi" bildirimi, adada kısa duyuru ve (uygulamanın içinden güncellendiyse) yeniden açılış */
public final class UpdatedReceiver extends BroadcastReceiver {
    static final String CHANNEL = "updates";

    @Override
    public void onReceive(Context c, Intent i) {
        if (i == null || !Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction())) return;
        try {
            L.init(c);
            String v = Updater.currentVersion(c);
            android.content.SharedPreferences sp = Prefs.sp(c);
            long at = sp.getLong("selfUpdateAt", 0);
            boolean self = at > 0 && System.currentTimeMillis() - at < 15 * 60 * 1000L;
            sp.edit().putString("justUpdated", v).putLong("selfUpdateAt", 0).putBoolean("reopenPending", self).apply();
            Updater.cleanup(c);
            Intent open = new Intent(c, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            open.putExtra("updated", v);
            notifyUpdated(c, v, open);
            Hub.get(c).announceUpdate();
            if (self) {
                try {
                    c.startActivity(open); // ekran üstünde gösterme izni olduğu için arka plandan açılabilir
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void notifyUpdated(Context c, String v, Intent open) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            Class<?> cls = Class.forName("android.app.NotificationChannel");
            Object ch = cls.getConstructor(String.class, CharSequence.class, int.class)
                    .newInstance(CHANNEL, L.t("Güncellemeler"), 3);
            nm.getClass().getMethod("createNotificationChannel", cls).invoke(nm, ch);
            Notification.Builder b = Notification.Builder.class.getConstructor(Context.class, String.class).newInstance(c, CHANNEL);
            PendingIntent pi = PendingIntent.getActivity(c, 7, open, PendingIntent.FLAG_UPDATE_CURRENT | 0x04000000 /* FLAG_IMMUTABLE */);
            b.setSmallIcon(c.getApplicationInfo().icon)
                    .setContentTitle(L.t("Canlı Ada ") + v + L.t(" sürümüne güncellendi"))
                    .setContentText(L.t("Yenilikleri görmek için dokun."))
                    .setContentIntent(pi)
                    .setAutoCancel(true);
            nm.notify(4242, b.build());
        } catch (Throwable ignored) {
        }
    }
}
