package com.mert.ada;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.telecom.Call;
import android.telecom.CallAudioState;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Tam ekran arama ekranı: ad, numara, süre, fotoğraf; sessiz, tuş takımı, hoparlör / ses çıkışı,
 * beklet, arama ekle, birleştir; kapat. Gelen aramada reddet, cevapla, mesajla reddet.
 */
public class CallActivity extends Activity {
    private static final List<CallActivity> open = new ArrayList<>();
    private final Handler h = new Handler(Looper.getMainLooper());
    private float d;
    private TextView status, nameV, numberV, dtmfV;
    private Avatar avatar;
    private LinearLayout grid, ringRow, endRow, keypad;
    private RoundBtn bMute, bKeys, bSpeaker, bHold, bAdd, bMerge;
    private final StringBuilder dtmf = new StringBuilder();

    static void refreshAll() {
        for (CallActivity a : new ArrayList<>(open)) a.refresh();
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().density;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        try {
            Activity.class.getMethod("setShowWhenLocked", boolean.class).invoke(this, true);
            Activity.class.getMethod("setTurnScreenOn", boolean.class).invoke(this, true);
        } catch (Throwable ignored) {
        }
        getWindow().setStatusBarColor(0xFF0E1116);
        getWindow().setNavigationBarColor(0xFF0B0D10);

        FrameLayout root = new FrameLayout(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF1A2230, 0xFF0B0D10}));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(24), dp(64), dp(24), dp(36));
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));

        status = text(16, 0xFFB8C0CC);
        col.addView(status);
        nameV = text(32, Color.WHITE);
        nameV.setPadding(0, dp(10), 0, 0);
        col.addView(nameV);
        numberV = text(16, 0xFF9AA3AF);
        col.addView(numberV);
        avatar = new Avatar(this);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(dp(120), dp(120));
        ap.topMargin = dp(28);
        col.addView(avatar, ap);

        View spacer = new View(this);
        col.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1));

        dtmfV = text(26, Color.WHITE);
        dtmfV.setVisibility(View.GONE);
        col.addView(dtmfV);

        // düğme ızgarası (Samsung'a yakın: 3 sütun, yuvarlak düğmeler ve altında yazı)
        grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout r1 = row(), r2 = row();
        bMute = new RoundBtn(this, Icons.MIC, L.t("Sessiz"));
        bKeys = new RoundBtn(this, RoundBtn.KEYPAD, L.t("Tuş takımı"));
        bSpeaker = new RoundBtn(this, Icons.SPEAKER, L.t("Hoparlör"));
        bHold = new RoundBtn(this, Icons.PAUSE, L.t("Beklet"));
        bAdd = new RoundBtn(this, RoundBtn.ADD, L.t("Arama ekle"));
        bMerge = new RoundBtn(this, RoundBtn.MERGE, L.t("Birleştir"));
        r1.addView(cell(bMute));
        r1.addView(cell(bKeys));
        r1.addView(cell(bSpeaker));
        r2.addView(cell(bHold));
        r2.addView(cell(bAdd));
        r2.addView(cell(bMerge));
        grid.addView(r1);
        grid.addView(r2);
        col.addView(grid, new LinearLayout.LayoutParams(-1, -2));

        keypad = buildKeypad();
        keypad.setVisibility(View.GONE);
        col.addView(keypad, new LinearLayout.LayoutParams(-1, -2));

        endRow = new LinearLayout(this);
        endRow.setGravity(Gravity.CENTER);
        RoundBtn end = new RoundBtn(this, Icons.PHONE_DOWN, null);
        end.bg = 0xFFE5483D;
        endRow.addView(end, new LinearLayout.LayoutParams(dp(76), dp(76)));
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(-1, -2);
        ep.topMargin = dp(26);
        col.addView(endRow, ep);

        ringRow = new LinearLayout(this);
        ringRow.setOrientation(LinearLayout.VERTICAL);
        ringRow.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout rb = new LinearLayout(this);
        rb.setGravity(Gravity.CENTER);
        RoundBtn dec = new RoundBtn(this, Icons.PHONE_DOWN, null);
        dec.bg = 0xFFE5483D;
        RoundBtn ans = new RoundBtn(this, Icons.PHONE, null);
        ans.bg = 0xFF2FB862;
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(76), dp(76));
        rb.addView(dec, bp);
        View gap = new View(this);
        rb.addView(gap, new LinearLayout.LayoutParams(dp(120), 1));
        rb.addView(ans, new LinearLayout.LayoutParams(dp(76), dp(76)));
        ringRow.addView(rb);
        TextView msg = text(15, 0xFFB8C0CC);
        msg.setText(L.t("Mesajla reddet"));
        msg.setPadding(dp(16), dp(22), dp(16), dp(8));
        ringRow.addView(msg);
        col.addView(ringRow, new LinearLayout.LayoutParams(-1, -2));

        setContentView(root);

        end.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Call c = CallService.primary();
                if (c != null) c.disconnect();
            }
        });
        dec.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Call c = CallService.primary();
                if (c != null) c.reject(false, null);
            }
        });
        ans.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Call c = CallService.primary();
                if (c != null) c.answer(0);
            }
        });
        msg.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                rejectWithMessage();
            }
        });
        bMute.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                CallService.setMute(!CallService.muted());
            }
        });
        bKeys.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = keypad.getVisibility() != View.VISIBLE;
                keypad.setVisibility(show ? View.VISIBLE : View.GONE);
                grid.setVisibility(show ? View.GONE : View.VISIBLE);
                avatar.setVisibility(show ? View.GONE : View.VISIBLE);
                dtmfV.setVisibility(show ? View.VISIBLE : View.GONE);
            }
        });
        bSpeaker.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int m = CallService.routes();
                if ((m & CallAudioState.ROUTE_BLUETOOTH) != 0) chooseRoute();
                else CallService.toggleSpeaker();
            }
        });
        bHold.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Call c = CallService.primary();
                if (c == null) return;
                if (c.getState() == Call.STATE_HOLDING) c.unhold();
                else c.hold();
            }
        });
        bAdd.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(CallActivity.this, DialerActivity.class);
                startActivity(i);
            }
        });
        bMerge.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                merge();
            }
        });
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!open.contains(this)) open.add(this);
        tick.run();
    }

    @Override
    protected void onPause() {
        super.onPause();
        open.remove(this);
        h.removeCallbacks(tick);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            h.postDelayed(this, 1000);
        }
    };

    private void refresh() {
        Call c = CallService.primary();
        if (c == null) {
            status.setText(L.t("Arama bitti"));
            h.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (CallService.primary() == null) finish();
                }
            }, 900);
            return;
        }
        int st = c.getState();
        String num = CallService.number(c);
        String nm = CallService.name(this, c);
        nameV.setText(nm);
        numberV.setText(nm.equals(num) ? "" : num);
        if (avatar.photo == null) avatar.set(CallService.photo(this, c), nm);
        boolean ringing = st == Call.STATE_RINGING;
        ringRow.setVisibility(ringing ? View.VISIBLE : View.GONE);
        endRow.setVisibility(ringing ? View.GONE : View.VISIBLE);
        if (ringing) {
            grid.setVisibility(View.GONE);
            keypad.setVisibility(View.GONE);
        } else if (keypad.getVisibility() != View.VISIBLE) {
            grid.setVisibility(View.VISIBLE);
        }
        long ct = 0;
        try {
            ct = c.getDetails().getConnectTimeMillis();
        } catch (Throwable ignored) {
        }
        if (ringing) status.setText(L.t("Gelen arama"));
        else if (st == Call.STATE_HOLDING) status.setText(L.t("Beklemede"));
        else if (st == Call.STATE_ACTIVE && ct > 0) {
            long s = Math.max(0, (System.currentTimeMillis() - ct) / 1000);
            status.setText(s >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
                    : String.format(Locale.US, "%02d:%02d", s / 60, s % 60));
        } else status.setText(L.t("Aranıyor…"));
        // düğme durumları
        bMute.on = CallService.muted();
        bMute.icon = Icons.MIC;
        bMute.slash = bMute.on;
        bMute.tint = true;
        bMute.on = false;
        int route = CallService.route();
        boolean bt = (CallService.routes() & CallAudioState.ROUTE_BLUETOOTH) != 0;
        bSpeaker.icon = route == CallAudioState.ROUTE_BLUETOOTH ? Icons.BLUETOOTH : route == CallAudioState.ROUTE_WIRED_HEADSET ? Icons.HEADPHONES : Icons.SPEAKER;
        bSpeaker.label = bt ? L.t("Ses çıkışı") : L.t("Hoparlör");
        bSpeaker.on = route == CallAudioState.ROUTE_SPEAKER || route == CallAudioState.ROUTE_BLUETOOTH;
        bSpeaker.tint = true;
        boolean canHold = c.getDetails().can(Call.Details.CAPABILITY_HOLD) || st == Call.STATE_HOLDING;
        bHold.enabled = canHold;
        bHold.on = st == Call.STATE_HOLDING;
        bHold.label = st == Call.STATE_HOLDING ? L.t("Devam et") : L.t("Beklet");
        bMerge.enabled = CallService.calls.size() > 1;
        bKeys.on = keypad.getVisibility() == View.VISIBLE;
        for (RoundBtn x : new RoundBtn[]{bMute, bKeys, bSpeaker, bHold, bAdd, bMerge}) x.sync();
    }

    private void chooseRoute() {
        final int m = CallService.routes();
        final List<String> names = new ArrayList<>();
        final List<Integer> vals = new ArrayList<>();
        if ((m & CallAudioState.ROUTE_EARPIECE) != 0) { names.add(L.t("Telefon")); vals.add(CallAudioState.ROUTE_EARPIECE); }
        if ((m & CallAudioState.ROUTE_SPEAKER) != 0) { names.add(L.t("Hoparlör")); vals.add(CallAudioState.ROUTE_SPEAKER); }
        if ((m & CallAudioState.ROUTE_WIRED_HEADSET) != 0) { names.add(L.t("Kablolu kulaklık")); vals.add(CallAudioState.ROUTE_WIRED_HEADSET); }
        if ((m & CallAudioState.ROUTE_BLUETOOTH) != 0) { names.add("Bluetooth"); vals.add(CallAudioState.ROUTE_BLUETOOTH); }
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(L.t("Ses çıkışı"))
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface di, int w) {
                        CallService.setRoute(vals.get(w));
                    }
                }).show();
    }

    private void rejectWithMessage() {
        final String[] msgs = {L.t("Şu an konuşamıyorum, sonra ararım."), L.t("Toplantıdayım, mesaj atar mısın?"), L.t("Yoldayım, birazdan ararım.")};
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(L.t("Mesajla reddet"))
                .setItems(msgs, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface di, int w) {
                        Call c = CallService.primary();
                        if (c != null) c.reject(true, msgs[w]);
                    }
                }).show();
    }

    private void merge() {
        Call a = CallService.primary();
        if (a == null) return;
        for (Call b : new ArrayList<>(CallService.calls)) {
            if (b != a) {
                try {
                    a.conference(b);
                } catch (Throwable ignored) {
                }
                return;
            }
        }
    }

    // ------------------------------------------------------------ tuş takımı (DTMF)

    private LinearLayout buildKeypad() {
        LinearLayout k = new LinearLayout(this);
        k.setOrientation(LinearLayout.VERTICAL);
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#"};
        for (int r = 0; r < 4; r++) {
            LinearLayout row = row();
            for (int cI = 0; cI < 3; cI++) {
                final String key = keys[r * 3 + cI];
                TextView t = text(30, Color.WHITE);
                t.setText(key);
                t.setGravity(Gravity.CENTER);
                GradientDrawable g = new GradientDrawable();
                g.setShape(GradientDrawable.OVAL);
                g.setColor(0xFF262A31);
                t.setBackground(g);
                t.setOnTouchListener(new View.OnTouchListener() {
                    @Override
                    public boolean onTouch(View v, MotionEvent e) {
                        Call c = CallService.primary();
                        if (e.getAction() == MotionEvent.ACTION_DOWN) {
                            v.setAlpha(0.6f);
                            if (c != null) c.playDtmfTone(key.charAt(0));
                            dtmf.append(key);
                            dtmfV.setText(dtmf.toString());
                        } else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                            v.setAlpha(1f);
                            if (c != null) c.stopDtmfTone();
                        }
                        return true;
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(68), dp(68));
                lp.setMargins(dp(14), dp(6), dp(14), dp(6));
                row.addView(t, lp);
            }
            k.addView(row);
        }
        TextView hide = text(15, 0xFFB8C0CC);
        hide.setText(L.t("Gizle"));
        hide.setPadding(0, dp(10), 0, 0);
        hide.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                bKeys.performClick();
            }
        });
        k.addView(hide);
        return k;
    }

    // ------------------------------------------------------------ küçük yardımcılar

    private int dp(float v) {
        return Math.round(v * d);
    }

    private TextView text(float sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER);
        return r;
    }

    private View cell(RoundBtn b) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.addView(b, new LinearLayout.LayoutParams(dp(64), dp(64)));
        b.labelView = text(13, 0xFFD5DAE1);
        b.labelView.setPadding(0, dp(6), 0, dp(14));
        c.addView(b.labelView);
        c.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        b.sync();
        return c;
    }

    /** Yuvarlak düğme: açıkken beyaz zemin, kapalıyken koyu */
    static final class RoundBtn extends View {
        static final int KEYPAD = -1, ADD = -2, MERGE = -3;
        int icon, bg = 0xFF262A31;
        String label;
        boolean on, enabled = true, slash, tint; // tint: açıkken zemin değil simge renklenir
        TextView labelView;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        RoundBtn(Context c, int icon, String label) {
            super(c);
            this.icon = icon;
            this.label = label;
        }

        void sync() {
            if (labelView != null && label != null) labelView.setText(label);
            setAlpha(enabled ? 1f : 0.35f);
            setEnabled(enabled);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h / 2f;
            p.setStyle(Paint.Style.FILL);
            boolean light = on && !slash && !tint;
            p.setColor(light ? 0xFFF2F4F7 : (slash || tint) ? 0xFF000000 : bg);
            c.drawCircle(cx, cy, Math.min(w, h) / 2f, p);
            if (slash || tint) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(getResources().getDisplayMetrics().density * 1.2f);
                p.setColor(0x55FFFFFF);
                c.drawCircle(cx, cy, Math.min(w, h) / 2f - p.getStrokeWidth() / 2f, p);
                p.setStyle(Paint.Style.FILL);
            }
            int fg = light ? 0xFF111418 : slash ? 0xFFFF453A : (tint && on) ? 0xFF4FC3FF : Color.WHITE;
            float s = Math.min(w, h) * 0.42f;
            if (icon == KEYPAD) {
                p.setColor(fg);
                float gp = s * 0.36f, r = s * 0.075f;
                for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) c.drawCircle(cx + i * gp, cy + j * gp, r, p);
                c.drawCircle(cx, cy + 2 * gp, r, p);
            } else if (icon == ADD || icon == MERGE) {
                p.setColor(fg);
                p.setStrokeWidth(s * 0.12f);
                p.setStrokeCap(Paint.Cap.ROUND);
                if (icon == ADD) {
                    c.drawLine(cx - s * 0.45f, cy, cx + s * 0.45f, cy, p);
                    c.drawLine(cx, cy - s * 0.45f, cx, cy + s * 0.45f, p);
                } else {
                    c.drawLine(cx - s * 0.45f, cy - s * 0.35f, cx, cy + s * 0.1f, p);
                    c.drawLine(cx + s * 0.45f, cy - s * 0.35f, cx, cy + s * 0.1f, p);
                    c.drawLine(cx, cy + s * 0.1f, cx, cy + s * 0.5f, p);
                }
            } else {
                Icons.draw(c, icon, cx, cy, s, fg, 0);
            }
            if (slash) {
                p.setColor(Color.WHITE);
                p.setStrokeWidth(s * 0.1f);
                p.setStrokeCap(Paint.Cap.ROUND);
                c.drawLine(cx - s * 0.5f, cy - s * 0.5f, cx + s * 0.5f, cy + s * 0.5f, p);
            }
        }
    }

    /** Yuvarlak kişi fotoğrafı; yoksa adın baş harfi */
    static final class Avatar extends View {
        Drawable photo;
        String letter = "";
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Avatar(Context c) {
            super(c);
        }

        void set(Drawable ph, String name) {
            photo = ph;
            letter = name == null || name.isEmpty() || !Character.isLetter(name.charAt(0)) ? "" : name.substring(0, 1).toUpperCase(new Locale("tr"));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), r = Math.min(w, h) / 2f;
            if (photo instanceof BitmapDrawable && ((BitmapDrawable) photo).getBitmap() != null) {
                Bitmap b = ((BitmapDrawable) photo).getBitmap();
                BitmapShader sh = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                android.graphics.Matrix m = new android.graphics.Matrix();
                float sc = Math.max(2 * r / b.getWidth(), 2 * r / b.getHeight());
                m.setScale(sc, sc);
                m.postTranslate(w / 2f - b.getWidth() * sc / 2f, h / 2f - b.getHeight() * sc / 2f);
                sh.setLocalMatrix(m);
                p.setShader(sh);
                c.drawCircle(w / 2f, h / 2f, r, p);
                p.setShader(null);
                return;
            }
            p.setColor(0xFF3A6EA5);
            c.drawCircle(w / 2f, h / 2f, r, p);
            p.setColor(Color.WHITE);
            if (!letter.isEmpty()) {
                p.setTextSize(r * 0.9f);
                p.setTextAlign(Paint.Align.CENTER);
                Paint.FontMetrics fm = p.getFontMetrics();
                c.drawText(letter, w / 2f, h / 2f - (fm.ascent + fm.descent) / 2f, p);
            } else {
                Icons.draw(c, Icons.PHONE, w / 2f, h / 2f, r, Color.WHITE, 0);
            }
        }
    }
}
