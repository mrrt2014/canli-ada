package com.mert.ada;

import android.content.ComponentName;
import android.content.res.Configuration;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/** Bildirimleri ve medya oturumlarını adaya iletir. */
public class NotifService extends NotificationListenerService {
    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        Hub hub = Hub.get(this);
        hub.listenerConnected(this);
        if (!hub.hasWindow() && hub.canOverlay()) hub.attachHost(this, IslandWindow.TYPE_APP_OVERLAY, false);
    }

    // API 24+ (derleme jar'ı 23 olduğu için @Override yok)
    public void onListenerDisconnected() {
        Hub hub = Hub.get(this);
        hub.listenerDisconnected(this);
        hub.detachHost(this);
        try {
            NotificationListenerService.class.getMethod("requestRebind", ComponentName.class)
                    .invoke(null, new ComponentName(this, NotifService.class));
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        Hub.get(this).posted(sbn, false);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        Hub.get(this).removed(sbn);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        Hub.get(this).onConfigChanged(newConfig);
    }
}
