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
        // uygulamanın içinden güncellendiyse yeniden aç (erişilebilirlik hizmeti arka plandan açabilir)
        android.content.SharedPreferences sp = Prefs.sp(this);
        if (sp.getBoolean("reopenPending", false)) {
            sp.edit().putBoolean("reopenPending", false).apply();
            try {
                Intent i = new Intent(this, MainActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(i);
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        int t = event.getEventType();
        if (t != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && t != AccessibilityEvent.TYPE_WINDOWS_CHANGED) return;
        Hub hub = Hub.get(this);
        hub.setForeground(foregroundPkg());
        CharSequence ep = event.getPackageName();
        if (ep != null && Hub.isGeminiPkg(ep.toString())) hub.geminiEvent(ep.toString()); // panel penceresi listede görünmese de olay gelir
        geminiWindow(hub);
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

    /**
     * Hey Google / Gemini penceresi: etkin olmasa da, uygulama türünde olmasa da bütün pencerelere bakılır.
     * Ekranın bir kısmını kaplıyorsa panel (2), tam ekransa uygulamanın kendisi (1).
     */
    private void geminiWindow(Hub hub) {
        int state = 0;
        String pkg = null;
        try {
            int screenH = getResources().getDisplayMetrics().heightPixels;
            Rect b = new Rect();
            for (AccessibilityWindowInfo w : getWindows()) {
                android.view.accessibility.AccessibilityNodeInfo root = w.getRoot();
                CharSequence p = null;
                if (root != null) {
                    p = root.getPackageName();
                    root.recycle();
                }
                if (p == null) { // içeriği okunamayan pencere: başlığından anla
                    CharSequence ti = null;
                    try {
                        ti = (CharSequence) w.getClass().getMethod("getTitle").invoke(w);
                    } catch (Throwable ignored) {
                    }
                    String tt = ti == null ? "" : ti.toString().toLowerCase(java.util.Locale.ROOT);
                    if (tt.contains("gemini") || tt.contains("assistant") || tt.contains("asistan") || tt.contains("voiceinteraction"))
                        p = "com.google.android.googlequicksearchbox";
                }
                if (p == null || !Hub.isGeminiPkg(p.toString())) continue;
                w.getBoundsInScreen(b);
                int s = (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION || b.height() < screenH * 0.8f) ? 2 : 1;
                if (s > state) {
                    state = s;
                    pkg = p.toString();
                }
            }
        } catch (Throwable ignored) {
        }
        hub.setGeminiWindow(state, pkg);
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
