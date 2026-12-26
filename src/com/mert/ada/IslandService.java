package com.mert.ada;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.content.res.Configuration;
import android.view.WindowManager;
import android.graphics.Rect;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.List;

/** Adayı durum çubuğunun da üstüne çizebilmek için erişilebilirlik katmanını kullanır. */
public class IslandService extends AccessibilityService {
    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        Hub.get(this).attachHost(this, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, true);
        Hub.get(this).announceUpdate();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        int t = event.getEventType();
        if (t != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && t != AccessibilityEvent.TYPE_WINDOWS_CHANGED) return;
        Hub hub = Hub.get(this);
        hub.setForeground(foregroundPkg());
        if (!Prefs.b(this, Prefs.F_HIDE_SHADE) || hub.locked()) {
            hub.setShadeOpen(false);
            return;
        }
        boolean open = false;
        try {
            List<AccessibilityWindowInfo> ws = getWindows();
            int screenH = getResources().getDisplayMetrics().heightPixels;
            Rect b = new Rect();
            for (AccessibilityWindowInfo w : ws) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_SYSTEM) continue;
                w.getBoundsInScreen(b);
                // Bildirim paneli / hızlı ayarlar açıkken sistem penceresi ekranın çoğunu kaplar
                if (b.height() > screenH * 0.6f) {
                    open = true;
                    break;
                }
            }
        } catch (Throwable ignored) {
        }
        hub.setShadeOpen(open);
    }

    /** Önde açık uygulama (etkin uygulama penceresinin paketi) */
    private String foregroundPkg() {
        try {
            List<AccessibilityWindowInfo> ws = getWindows();
            for (AccessibilityWindowInfo w : ws) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION || !w.isActive()) continue;
                android.view.accessibility.AccessibilityNodeInfo root = w.getRoot();
                if (root == null) continue;
                CharSequence p = root.getPackageName();
                root.recycle();
                return p != null ? p.toString() : null;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        Hub.get(this).onConfigChanged(newConfig);
    }

    @Override
    public boolean onUnbind(Intent intent) {
        Hub.get(this).detachHost(this);
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        Hub.get(this).detachHost(this);
        super.onDestroy();
    }
}
