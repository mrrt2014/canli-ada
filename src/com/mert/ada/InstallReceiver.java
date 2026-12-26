package com.mert.ada;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.widget.Toast;

/** Uygulama içi güncellemenin kurulum sonucu: onay gerekiyorsa Android'in onay ekranını açar, olmazsa eski yolla kurar */
public final class InstallReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        try {
            int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = (Intent) i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    c.startActivity(confirm);
                    return;
                }
            }
            if (st == PackageInstaller.STATUS_SUCCESS) return;
            Prefs.sp(c).edit().putLong("selfUpdateAt", 0).apply(); // kurulmadı: yeniden açma
            L.init(c);
            String apk = i.getStringExtra("apk");
            if (st != PackageInstaller.STATUS_FAILURE_ABORTED && apk != null) {
                // oturumla kurulamadı: Android'in kurulum ekranıyla dene
                Updater.viewInstall(c, Uri.parse(apk));
            } else if (st != PackageInstaller.STATUS_FAILURE_ABORTED) {
                String m = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                Toast.makeText(c, L.t("Kurulum yapılamadı.") + (m != null ? " " + m : ""), Toast.LENGTH_LONG).show();
            }
        } catch (Throwable ignored) {
        }
    }
}
