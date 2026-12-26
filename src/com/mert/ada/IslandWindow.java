package com.mert.ada;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

/**
 * Adayı ekranın en üstüne yerleştirir.
 *
 * Erişilebilirlik katmanında iki pencere kullanılır: çizim penceresi sabit boyutludur ve dokunmayı
 * geçirir (boyutu hiç değişmediği için animasyonda kayma olmaz); görünmez küçük dokunma penceresi
 * adanın üstünde durur ve boyutu adayla birlikte değişir. Yedek katmanda (diğer uygulamaların
 * üstünde) Android dokunmayı geçiren büyük pencereye izin vermediği için tek pencere kullanılır.
 */
final class IslandWindow implements IslandView.Host {
    static final int TYPE_APP_OVERLAY = 2038; // TYPE_APPLICATION_OVERLAY

    private final WindowManager wm;
    private final WindowManager.LayoutParams lp;      // çizim penceresi
    private final WindowManager.LayoutParams tlp;     // dokunma penceresi (iki pencereli modda)
    private final IslandView view;
    private final View touch;
    private final Hub hub;
    private final Context ctx;
    private final boolean split;
    private boolean added, touchAdded;
    private int halfW = 1, height = 1;
    private boolean touchable = true, shown = true;

    IslandWindow(Context c, int type, Hub hub) {
        this.ctx = c;
        this.hub = hub;
        wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        split = type != TYPE_APP_OVERLAY;
        view = new IslandView(c, hub, this);
        lp = base(type);
        lp.setTitle("CanliAda");
        if (split) {
            lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            tlp = base(type);
            tlp.setTitle("CanliAdaDokunma");
            touch = new View(c) {
                @Override
                public boolean onTouchEvent(MotionEvent e) {
                    MotionEvent m = MotionEvent.obtain(e);
                    m.offsetLocation(tlp.x - lp.x, tlp.y - lp.y);
                    boolean r = view.onTouchEvent(m);
                    m.recycle();
                    return r;
                }
            };
        } else {
            touch = null;
            tlp = null;
        }
        relayoutParams();
        wm.addView(view, lp);
        added = true;
        if (split) {
            wm.addView(touch, tlp);
            touchAdded = true;
        }
        hub.addView(view);
    }

    private WindowManager.LayoutParams base(int type) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams();
        p.type = type;
        p.format = PixelFormat.TRANSLUCENT;
        p.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
        p.gravity = Gravity.TOP | Gravity.LEFT;
        p.width = 10;
        p.height = 10;
        try {
            int mode = android.os.Build.VERSION.SDK_INT >= 30 ? 3 : 1;
            WindowManager.LayoutParams.class.getField("layoutInDisplayCutoutMode").setInt(p, mode);
        } catch (Throwable ignored) {
        }
        return p;
    }

    void remove() {
        hub.removeView(view);
        if (added) {
            try {
                wm.removeViewImmediate(view);
            } catch (Throwable ignored) {
            }
            added = false;
        }
        if (touchAdded) {
            try {
                wm.removeViewImmediate(touch);
            } catch (Throwable ignored) {
            }
            touchAdded = false;
        }
    }

    private int screenW() {
        Point p = new Point();
        wm.getDefaultDisplay().getRealSize(p);
        return p.x;
    }

    private void relayoutParams() {
        float d = ctx.getResources().getDisplayMetrics().density;
        int sw = screenW();
        int xOff = Math.round(Prefs.px(ctx, Prefs.X, Prefs.XPX));
        int y = Math.round(Prefs.px(ctx, Prefs.Y, Prefs.YPX)) - view.pad();
        int cx = sw / 2 + xOff;
        boolean canTouch = touchable && shown;
        if (split) {
            // sabit çizim penceresi: ekran genişliğinde, en büyük hâli sığacak yükseklikte
            lp.width = sw;
            lp.height = Math.round(380 * d) + 2 * view.pad();
            lp.x = xOff;
            lp.y = y;
            tlp.width = halfW * 2;
            tlp.height = height;
            tlp.x = cx - halfW;
            tlp.y = y;
            if (canTouch) tlp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            else tlp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        } else {
            lp.width = halfW * 2;
            lp.height = height;
            lp.x = cx - halfW;
            lp.y = y;
            if (canTouch) lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            else lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        }
    }

    private int lastW = -1, lastH = -1, lastX = Integer.MIN_VALUE, lastY = Integer.MIN_VALUE;

    void relayout() {
        relayoutParams();
        if (added && (!split || lp.width != lastW || lp.height != lastH || lp.x != lastX || lp.y != lastY)) {
            lastW = lp.width;
            lastH = lp.height;
            lastX = lp.x;
            lastY = lp.y;
            try {
                wm.updateViewLayout(view, lp);
            } catch (Throwable ignored) {
            }
        }
        if (touchAdded) {
            try {
                wm.updateViewLayout(touch, tlp);
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public void requestSize(int hw, int h, boolean touch) {
        hw = Math.max(1, hw);
        h = Math.max(1, h);
        if (view.isTouching()) {
            // parmak adadayken pencere yer değiştirmesin (basılı tutma ve dokunma kaçmasın): büyümeye izin ver,
            // küçülmeyi parmak kalkınca uygula
            wantW = hw;
            wantH = h;
            pendTouch = touch;
            pend = true;
            if (hw <= halfW && h <= height) return;
            hw = Math.max(hw, halfW);
            h = Math.max(h, height);
            touch = true;
        }
        if (!split) {
            // yedek modda pencere her boyut değişiminde yeniden konumlanır ve bir kare eski görüntü kayık görünür:
            // büyürken hemen büyü, küçülmeyi animasyon bitene kadar beklet
            wantW = hw;
            wantH = h;
            view.removeCallbacks(shrink);
            if (hw < halfW || h < height) {
                view.postDelayed(shrink, 900);
                hw = Math.max(hw, halfW);
                h = Math.max(h, height);
            }
        }
        if (hw == halfW && h == height && touch == touchable) return;
        halfW = hw;
        height = h;
        touchable = touch;
        relayout();
    }

    private int wantW = 1, wantH = 1;
    private boolean pend, pendTouch;

    @Override
    public void touchEnded() {
        if (!pend) return;
        pend = false;
        final int w = wantW, h = wantH;
        final boolean t = pendTouch;
        view.post(new Runnable() {
            @Override
            public void run() {
                requestSize(w, h, t);
            }
        });
    }
    private final Runnable shrink = new Runnable() {
        @Override
        public void run() {
            if (wantW == halfW && wantH == height) return;
            halfW = wantW;
            height = wantH;
            relayout();
        }
    };

    @Override
    public int screenWidth() {
        return screenW();
    }

    boolean isShown() {
        return shown && added;
    }

    void applyVisibility() {
        boolean show = Prefs.b(ctx, Prefs.ENABLED) && hub.screenOn();
        if (show && !Prefs.b(ctx, Prefs.F_LANDSCAPE) && hub.landscape()) show = false;
        if (show && !Prefs.b(ctx, Prefs.F_LOCK) && hub.locked()) show = false;
        if (show && hub.shadeOpen() && Prefs.b(ctx, Prefs.F_HIDE_SHADE)) show = false;
        if (Hub.calibrating) show = true;
        shown = show;
        view.setVisibility(show ? View.VISIBLE : View.GONE);
        relayout();
    }
}
