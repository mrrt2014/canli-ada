package com.mert.ada;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;

/** Ada üstte canlıyken konumu ve boyutu oklarla piksel piksel ayarlama ekranı. */
public class CalibrateActivity extends Activity {
    private static final String[] KEYS = {Prefs.X, Prefs.Y, Prefs.W, Prefs.H, Prefs.RADIUS,
            Prefs.XPX, Prefs.YPX, Prefs.WPX, Prefs.HPX};
    private static final int STEP_PX = 0, STEP_DP = 1, STEP_5DP = 2;

    private final Map<String, Object> snapshot = new HashMap<>();
    private final Handler h = new Handler(Looper.getMainLooper());
    private int step = STEP_DP;
    private TextView readout;
    private CutoutView cutoutView;
    private final Button[] stepBtns = new Button[3];
    private Button cutBtn;

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        try {
            WindowManager.LayoutParams.class.getField("layoutInDisplayCutoutMode").setInt(lp, 1);
        } catch (Throwable ignored) {
        }
        getWindow().setAttributes(lp);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        getWindow().setNavigationBarColor(0xFF050507);

        SharedPreferences sp = Prefs.sp(this);
        for (String k : KEYS) if (sp.contains(k)) snapshot.put(k, sp.getInt(k, 0));

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF050507);
        cutoutView = new CutoutView(this);
        root.addView(cutoutView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setPadding(dp(18), dp(16), dp(18), dp(18));
        GradientDrawable pg = new GradientDrawable();
        pg.setColor(0xFF15161C);
        pg.setCornerRadius(dp(26));
        panel.setBackground(pg);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        plp.setMargins(dp(12), 0, dp(12), dp(24));
        root.addView(panel, plp);
        setContentView(root);

        TextView t = text(L.t("Kalibrasyon"), 20, Color.WHITE, true);
        panel.addView(t);
        TextView hint = text(Hub.peek() != null && Hub.peek().hasWindow()
                ? L.t("Ada üstte canlı. Oklarla kaydır, basılı tutunca hızlı gider. Mavi çizgi adanın kenarı, kesikli çerçeve bulunan kamera.")
                : L.t("Ada şu an çalışmıyor. Önce ayarlardaki izinleri ver, sonra buraya dön."), 13, 0xFF9A9DA8, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(4), 0, dp(10));
        panel.addView(hint);

        // adım seçici
        LinearLayout steps = new LinearLayout(this);
        String[] sn = {L.t("1 piksel"), "1 dp", "5 dp"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            Button bt = button(sn[i]);
            bt.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    step = idx;
                    paintSteps();
                }
            });
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, dp(38), 1);
            if (i > 0) l.leftMargin = dp(8);
            steps.addView(bt, l);
            stepBtns[i] = bt;
        }
        panel.addView(steps, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        paintSteps();

        readout = text("", 13, 0xFFE0E2EA, false);
        readout.setTypeface(Typeface.MONOSPACE);
        readout.setGravity(Gravity.CENTER);
        readout.setPadding(0, dp(10), 0, dp(8));
        panel.addView(readout);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        // konum oku
        LinearLayout pad = new LinearLayout(this);
        pad.setOrientation(LinearLayout.VERTICAL);
        pad.setGravity(Gravity.CENTER_HORIZONTAL);
        pad.addView(arrow("▲", 0, -1));
        LinearLayout mid = new LinearLayout(this);
        mid.addView(arrow("◀", -1, 0));
        View gap = new View(this);
        mid.addView(gap, new LinearLayout.LayoutParams(dp(52), dp(52)));
        mid.addView(arrow("▶", 1, 0));
        pad.addView(mid);
        pad.addView(arrow("▼", 0, 1));
        row.addView(pad, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        // boyut
        LinearLayout size = new LinearLayout(this);
        size.setOrientation(LinearLayout.VERTICAL);
        size.addView(sizeRow(L.t("Genişlik"), Prefs.W, Prefs.WPX));
        size.addView(sizeRow(L.t("Yükseklik"), Prefs.H, Prefs.HPX));
        size.addView(sizeRow(L.t("Köşe"), Prefs.RADIUS, null));
        row.addView(size, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        panel.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        cutBtn = button("");
        cutBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.put(CalibrateActivity.this, Prefs.CUTOUT, !Prefs.b(CalibrateActivity.this, Prefs.CUTOUT));
                paintCut();
                cutoutView.invalidate();
            }
        });
        panel.addView(cutBtn, full(dp(12)));
        paintCut();

        LinearLayout bottom = new LinearLayout(this);
        Button auto = button(L.t("Otomatik hizala"));
        auto.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.clearPos(CalibrateActivity.this);
                update();
            }
        });
        Button cancel = button(L.t("Vazgeç"));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                restore();
                finish();
            }
        });
        Button save = button(L.t("Kaydet"));
        tint(save, 0xFF2E5BFF);
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, dp(46), 1);
        bottom.addView(auto, bl);
        LinearLayout.LayoutParams bl2 = new LinearLayout.LayoutParams(0, dp(46), 1);
        bl2.leftMargin = dp(8);
        bottom.addView(cancel, bl2);
        LinearLayout.LayoutParams bl3 = new LinearLayout.LayoutParams(0, dp(46), 1);
        bl3.leftMargin = dp(8);
        bottom.addView(save, bl3);
        panel.addView(bottom, full(dp(10)));
        update();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Hub.get(this).setCalibrating(true);
    }

    @Override
    protected void onPause() {
        Hub.get(this).setCalibrating(false);
        super.onPause();
    }

    private void restore() {
        SharedPreferences.Editor e = Prefs.sp(this).edit();
        for (String k : KEYS) {
            if (snapshot.containsKey(k)) e.putInt(k, (Integer) snapshot.get(k));
            else e.remove(k);
        }
        e.apply();
    }

    // ---------------------------------------------------------------- ayar adımları

    /** dp ayarına ya da piksel ince ayarına adım ekler */
    private void nudge(String dpKey, String pxKey, int dir) {
        Context c = this;
        if (step == STEP_PX && pxKey != null) {
            Prefs.put(c, pxKey, Prefs.sp(c).getInt(pxKey, 0) + dir);
        } else {
            int amount = step == STEP_5DP ? 5 : 1;
            int v = Prefs.i(c, dpKey) + dir * amount; // X/Y otomatikse bu değerden başlar
            if (Prefs.RADIUS.equals(dpKey)) v = Math.max(0, Math.min(100, v));
            if (Prefs.W.equals(dpKey) || Prefs.H.equals(dpKey)) v = Math.max(6, Math.min(400, v));
            Prefs.put(c, dpKey, v);
        }
        if (pxKey != null && (Prefs.X.equals(dpKey) || Prefs.Y.equals(dpKey))) {
            // diğer eksen de otomatikse sabitle, yoksa otomatik değer kayabilir
            String other = Prefs.X.equals(dpKey) ? Prefs.Y : Prefs.X;
            if (!Prefs.sp(c).contains(other)) Prefs.put(c, other, Prefs.i(c, other));
        }
        update();
    }

    private void update() {
        Context c = this;
        SharedPreferences sp = Prefs.sp(c);
        boolean auto = !sp.contains(Prefs.X) && !sp.contains(Prefs.Y);
        readout.setText(String.format(java.util.Locale.US,
                L.t("X %d dp %+d px   Y %d dp %+d px%nG %d dp %+d px   Y %d dp %+d px   köşe %%%d%s"),
                Prefs.i(c, Prefs.X), sp.getInt(Prefs.XPX, 0), Prefs.i(c, Prefs.Y), sp.getInt(Prefs.YPX, 0),
                Prefs.i(c, Prefs.W), sp.getInt(Prefs.WPX, 0), Prefs.i(c, Prefs.H), sp.getInt(Prefs.HPX, 0),
                Prefs.i(c, Prefs.RADIUS), auto ? L.t("\n(konum otomatik)") : ""));
        cutoutView.invalidate();
    }

    // ---------------------------------------------------------------- arayüz

    private View arrow(String s, final int dx, final int dy) {
        Button b = button(s);
        b.setTextSize(20);
        repeat(b, new Runnable() {
            @Override
            public void run() {
                if (dx != 0) nudge(Prefs.X, Prefs.XPX, dx);
                else nudge(Prefs.Y, Prefs.YPX, dy);
            }
        });
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(52), dp(52)));
        return b;
    }

    private View sizeRow(String name, final String dpKey, final String pxKey) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(3), 0, dp(3));
        TextView n = text(name, 14, Color.WHITE, false);
        r.addView(n, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button minus = button("−");
        repeat(minus, new Runnable() {
            @Override
            public void run() {
                nudge(dpKey, pxKey, -1);
            }
        });
        Button plus = button("+");
        repeat(plus, new Runnable() {
            @Override
            public void run() {
                nudge(dpKey, pxKey, 1);
            }
        });
        r.addView(minus, new LinearLayout.LayoutParams(dp(44), dp(40)));
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(dp(44), dp(40));
        pl.leftMargin = dp(6);
        r.addView(plus, pl);
        return r;
    }

    /** Dokununca bir kez, basılı tutunca hızlanarak tekrarlar */
    private void repeat(final View v, final Runnable action) {
        v.setOnTouchListener(new View.OnTouchListener() {
            int count;
            final Runnable rep = new Runnable() {
                @Override
                public void run() {
                    action.run();
                    count++;
                    h.postDelayed(this, count > 15 ? 25 : 70);
                }
            };

            @Override
            public boolean onTouch(View view, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        view.setPressed(true);
                        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        action.run();
                        count = 0;
                        h.postDelayed(rep, 380);
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        view.setPressed(false);
                        h.removeCallbacks(rep);
                        return true;
                }
                return true;
            }
        });
    }

    private void paintSteps() {
        for (int i = 0; i < 3; i++) tint(stepBtns[i], i == step ? 0xFF2E5BFF : 0xFF2C2D35);
    }

    private void paintCut() {
        boolean on = Prefs.b(this, Prefs.CUTOUT);
        cutBtn.setText(on ? L.t("Kamera çerçevesi: açık") : L.t("Kamera çerçevesi: kapalı"));
        tint(cutBtn, on ? 0xFF1F3A2A : 0xFF2C2D35);
    }

    private LinearLayout.LayoutParams full(int top) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        l.topMargin = top;
        return l;
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private void tint(View v, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(20));
        v.setBackground(g);
    }

    private Button button(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(14);
        b.setPadding(dp(6), 0, dp(6), 0);
        b.setStateListAnimator(null);
        tint(b, 0xFF2C2D35);
        return b;
    }

    /** Bulunan kamera deliğini ve merkez çizgilerini çizer. */
    private final class CutoutView extends View {
        private final Paint dash = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] loc = new int[2];

        CutoutView(Context c) {
            super(c);
            dash.setStyle(Paint.Style.STROKE);
            dash.setStrokeWidth(dp(1.5f));
            dash.setColor(0xFFFF4D6D);
            dash.setPathEffect(new DashPathEffect(new float[]{dp(4), dp(3)}, 0));
            line.setStrokeWidth(1f);
            line.setColor(0x55FF4D6D);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (!Prefs.b(getContext(), Prefs.CUTOUT)) return;
            getLocationOnScreen(loc);
            Rect r = Prefs.cutout(getContext());
            if (r == null) return;
            float l = r.left - loc[0], t = r.top - loc[1], rr = r.right - loc[0], b = r.bottom - loc[1];
            float cx = (l + rr) / 2f, cy = (t + b) / 2f;
            c.drawLine(cx, 0, cx, b + dp(90), line);
            c.drawLine(0, cy, getWidth(), cy, line);
            c.drawRect(l, t, rr, b, dash);
        }
    }
}
