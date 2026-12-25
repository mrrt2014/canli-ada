package com.mert.ada;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/** Kodla çizilen basit simgeler. Hepsi (cx, cy) merkezli, s boyutlu bir kareye çizilir. */
final class Icons {
    private Icons() {}

    static final int NONE = 0, BOLT = 1, BELL = 2, BELL_OFF = 3, VIBRATE = 4, LOCK = 5, HEADPHONES = 6,
            PLAY = 7, PAUSE = 8, NEXT = 9, PREV = 10, TIMER = 11, PHONE = 12, DOWN = 13, VOLUME = 14,
            BLUETOOTH = 15, CLOCK = 16, BATTERY_LOW = 17, CHECK = 18,
            PILL = 19, SIZE = 20, PALETTE = 21, WAVE = 22, GEAR = 23, HAND = 24, SHIELD = 25, RESET = 26, MIC = 27,
            MIC_OFF = 28, STOP = 29, CLOSE = 30, PHONE_DOWN = 31, SPEAKER = 32, CAMERA = 33, NAV = 34;

    private static final Path P = new Path();
    private static final RectF R = new RectF();

    /** t: animasyon değeri (kilit açılması gibi), 0..1 */
    static void draw(Canvas c, int icon, float cx, float cy, float s, int color, float t) {
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        f.setColor(color);
        Paint st = new Paint(Paint.ANTI_ALIAS_FLAG);
        st.setColor(color);
        st.setStyle(Paint.Style.STROKE);
        st.setStrokeWidth(s * 0.11f);
        st.setStrokeCap(Paint.Cap.ROUND);
        st.setStrokeJoin(Paint.Join.ROUND);
        float h = s / 2f;
        P.reset();
        switch (icon) {
            case BOLT:
                P.moveTo(cx + h * 0.15f, cy - h);
                P.lineTo(cx - h * 0.62f, cy + h * 0.12f);
                P.lineTo(cx - h * 0.02f, cy + h * 0.12f);
                P.lineTo(cx - h * 0.18f, cy + h);
                P.lineTo(cx + h * 0.62f, cy - h * 0.15f);
                P.lineTo(cx + h * 0.02f, cy - h * 0.15f);
                P.close();
                c.drawPath(P, f);
                break;
            case BELL:
            case BELL_OFF: {
                float sw = (float) Math.sin(t * Math.PI * 6) * (1 - t) * 18f;
                c.save();
                c.rotate(sw, cx, cy - h * 0.8f);
                P.moveTo(cx - h * 0.72f, cy + h * 0.45f);
                P.cubicTo(cx - h * 0.55f, cy + h * 0.2f, cx - h * 0.62f, cy - h * 0.2f, cx - h * 0.55f, cy - h * 0.35f);
                P.cubicTo(cx - h * 0.45f, cy - h * 0.85f, cx + h * 0.45f, cy - h * 0.85f, cx + h * 0.55f, cy - h * 0.35f);
                P.cubicTo(cx + h * 0.62f, cy - h * 0.2f, cx + h * 0.55f, cy + h * 0.2f, cx + h * 0.72f, cy + h * 0.45f);
                P.close();
                c.drawPath(P, f);
                c.drawCircle(cx, cy + h * 0.65f, h * 0.17f, f);
                c.restore();
                if (icon == BELL_OFF) {
                    Paint cut = new Paint(st);
                    cut.setStrokeWidth(s * 0.1f);
                    c.drawLine(cx - h * 0.85f, cy - h * 0.85f, cx + h * 0.85f, cy + h * 0.85f, cut);
                }
                break;
            }
            case VIBRATE: {
                float sh = (float) Math.sin(t * Math.PI * 10) * (1 - t) * h * 0.15f;
                R.set(cx - h * 0.38f + sh, cy - h * 0.8f, cx + h * 0.38f + sh, cy + h * 0.8f);
                c.drawRoundRect(R, h * 0.15f, h * 0.15f, st);
                c.drawLine(cx - h * 0.68f, cy - h * 0.4f, cx - h * 0.68f, cy + h * 0.4f, st);
                c.drawLine(cx + h * 0.68f, cy - h * 0.4f, cx + h * 0.68f, cy + h * 0.4f, st);
                c.drawLine(cx - h * 0.95f, cy - h * 0.22f, cx - h * 0.95f, cy + h * 0.22f, st);
                c.drawLine(cx + h * 0.95f, cy - h * 0.22f, cx + h * 0.95f, cy + h * 0.22f, st);
                break;
            }
            case LOCK: {
                R.set(cx - h * 0.62f, cy - h * 0.1f, cx + h * 0.62f, cy + h * 0.85f);
                c.drawRoundRect(R, h * 0.18f, h * 0.18f, f);
                // açılma: önce çubuk azıcık kalkar, sonra sağ bacağın üstünden sola doğru döner (dönen halka yok)
                float up = Math.min(1f, t / 0.4f), sw = Math.max(0f, (t - 0.4f) / 0.6f);
                float lift = up * h * 0.14f;
                float ang = sw * 14f; // çok az döner
                c.save();
                c.rotate(-ang, cx + h * 0.38f, cy - h * 0.12f - lift);
                R.set(cx - h * 0.38f, cy - h * 0.8f - lift, cx + h * 0.38f, cy + h * 0.05f - lift);
                c.drawArc(R, 180, 180, false, st);
                c.drawLine(cx - h * 0.38f, cy - h * 0.38f - lift, cx - h * 0.38f, cy - h * 0.12f - lift - sw * h * 0.08f, st); // serbest bacak
                c.drawLine(cx + h * 0.38f, cy - h * 0.38f - lift, cx + h * 0.38f, cy - h * 0.12f - lift * 0.7f, st);
                c.restore();
                break;
            }
            case HEADPHONES: {
                R.set(cx - h * 0.8f, cy - h * 0.8f, cx + h * 0.8f, cy + h * 0.8f);
                c.drawArc(R, 180, 180, false, st);
                R.set(cx - h * 0.92f, cy + h * 0.05f, cx - h * 0.45f, cy + h * 0.85f);
                c.drawRoundRect(R, h * 0.2f, h * 0.2f, f);
                R.set(cx + h * 0.45f, cy + h * 0.05f, cx + h * 0.92f, cy + h * 0.85f);
                c.drawRoundRect(R, h * 0.2f, h * 0.2f, f);
                c.drawLine(cx - h * 0.8f, cy, cx - h * 0.8f, cy + h * 0.2f, st);
                c.drawLine(cx + h * 0.8f, cy, cx + h * 0.8f, cy + h * 0.2f, st);
                break;
            }
            case BLUETOOTH:
                P.moveTo(cx - h * 0.5f, cy - h * 0.45f);
                P.lineTo(cx + h * 0.45f, cy + h * 0.42f);
                P.lineTo(cx, cy + h * 0.85f);
                P.lineTo(cx, cy - h * 0.85f);
                P.lineTo(cx + h * 0.45f, cy - h * 0.42f);
                P.lineTo(cx - h * 0.5f, cy + h * 0.45f);
                c.drawPath(P, st);
                break;
            case PLAY:
                P.moveTo(cx - h * 0.55f, cy - h * 0.8f);
                P.lineTo(cx + h * 0.8f, cy);
                P.lineTo(cx - h * 0.55f, cy + h * 0.8f);
                P.close();
                c.drawPath(P, f);
                break;
            case PAUSE:
                R.set(cx - h * 0.62f, cy - h * 0.75f, cx - h * 0.18f, cy + h * 0.75f);
                c.drawRoundRect(R, h * 0.1f, h * 0.1f, f);
                R.set(cx + h * 0.18f, cy - h * 0.75f, cx + h * 0.62f, cy + h * 0.75f);
                c.drawRoundRect(R, h * 0.1f, h * 0.1f, f);
                break;
            case NEXT:
            case PREV: {
                float d = icon == NEXT ? 1 : -1;
                P.moveTo(cx - d * h * 0.85f, cy - h * 0.6f);
                P.lineTo(cx, cy);
                P.lineTo(cx - d * h * 0.85f, cy + h * 0.6f);
                P.close();
                P.moveTo(cx, cy - h * 0.6f);
                P.lineTo(cx + d * h * 0.85f, cy);
                P.lineTo(cx, cy + h * 0.6f);
                P.close();
                c.drawPath(P, f);
                break;
            }
            case TIMER:
            case CLOCK: {
                c.drawCircle(cx, cy + (icon == TIMER ? h * 0.1f : 0), h * 0.75f, st);
                float oy = icon == TIMER ? h * 0.1f : 0;
                if (icon == TIMER) c.drawLine(cx - h * 0.25f, cy - h * 0.9f, cx + h * 0.25f, cy - h * 0.9f, st);
                double a = t * Math.PI * 2 - Math.PI / 2;
                c.drawLine(cx, cy + oy, cx + (float) Math.cos(a) * h * 0.45f, cy + oy + (float) Math.sin(a) * h * 0.45f, st);
                if (icon == CLOCK) c.drawLine(cx, cy, cx + h * 0.3f, cy, st);
                break;
            }
            case PHONE: {
                c.save();
                c.rotate(-45 + (float) Math.sin(t * Math.PI * 8) * 6, cx, cy);
                R.set(cx - h * 0.85f, cy - h * 0.3f, cx + h * 0.85f, cy + h * 0.3f);
                c.drawRoundRect(R, h * 0.3f, h * 0.3f, f);
                R.set(cx - h * 0.95f, cy - h * 0.15f, cx - h * 0.45f, cy + h * 0.55f);
                c.drawRoundRect(R, h * 0.18f, h * 0.18f, f);
                R.set(cx + h * 0.45f, cy - h * 0.15f, cx + h * 0.95f, cy + h * 0.55f);
                c.drawRoundRect(R, h * 0.18f, h * 0.18f, f);
                c.restore();
                break;
            }
            case NAV:
                // navigasyon oku: yukarı bakan, alt ortası çentikli
                P.moveTo(cx, cy - h * 0.85f);
                P.lineTo(cx + h * 0.65f, cy + h * 0.8f);
                P.lineTo(cx, cy + h * 0.42f);
                P.lineTo(cx - h * 0.65f, cy + h * 0.8f);
                P.close();
                c.drawPath(P, f);
                break;
            case DOWN:
                c.drawLine(cx, cy - h * 0.8f, cx, cy + h * 0.35f, st);
                c.drawLine(cx - h * 0.45f, cy - h * 0.05f, cx, cy + h * 0.4f, st);
                c.drawLine(cx + h * 0.45f, cy - h * 0.05f, cx, cy + h * 0.4f, st);
                c.drawLine(cx - h * 0.7f, cy + h * 0.8f, cx + h * 0.7f, cy + h * 0.8f, st);
                break;
            case VOLUME:
                P.moveTo(cx - h * 0.85f, cy - h * 0.3f);
                P.lineTo(cx - h * 0.45f, cy - h * 0.3f);
                P.lineTo(cx, cy - h * 0.75f);
                P.lineTo(cx, cy + h * 0.75f);
                P.lineTo(cx - h * 0.45f, cy + h * 0.3f);
                P.lineTo(cx - h * 0.85f, cy + h * 0.3f);
                P.close();
                c.drawPath(P, f);
                R.set(cx - h * 0.35f, cy - h * 0.5f, cx + h * 0.55f, cy + h * 0.5f);
                c.drawArc(R, -50, 100, false, st);
                R.set(cx - h * 0.6f, cy - h * 0.9f, cx + h * 0.9f, cy + h * 0.9f);
                c.drawArc(R, -50, 100, false, st);
                break;
            case BATTERY_LOW:
            case CHECK:
                if (icon == CHECK) {
                    c.drawLine(cx - h * 0.6f, cy, cx - h * 0.15f, cy + h * 0.5f, st);
                    c.drawLine(cx - h * 0.15f, cy + h * 0.5f, cx + h * 0.7f, cy - h * 0.5f, st);
                } else {
                    battery(c, cx, cy, s, 0.12f, color, color);
                }
                break;
            case MIC_OFF:
                draw(c, MIC, cx, cy, s, color, t);
                c.drawLine(cx - h * 0.8f, cy - h * 0.8f, cx + h * 0.8f, cy + h * 0.8f, st);
                break;
            case STOP:
                R.set(cx - h * 0.55f, cy - h * 0.55f, cx + h * 0.55f, cy + h * 0.55f);
                c.drawRoundRect(R, h * 0.12f, h * 0.12f, f);
                break;
            case CLOSE:
                c.drawLine(cx - h * 0.55f, cy - h * 0.55f, cx + h * 0.55f, cy + h * 0.55f, st);
                c.drawLine(cx + h * 0.55f, cy - h * 0.55f, cx - h * 0.55f, cy + h * 0.55f, st);
                break;
            case PHONE_DOWN:
                c.save();
                c.rotate(45, cx, cy); // kapatma: ahize yatay, uçları aşağıda
                draw(c, PHONE, cx, cy, s, color, 0);
                c.restore();
                break;
            case SPEAKER:
                draw(c, VOLUME, cx, cy, s, color, 0);
                break;
            case CAMERA: {
                // video kamera: yuvarlak gövde ve sağda üçgen mercek
                R.set(cx - h * 0.9f, cy - h * 0.5f, cx + h * 0.35f, cy + h * 0.5f);
                c.drawRoundRect(R, h * 0.2f, h * 0.2f, f);
                P.reset();
                P.moveTo(cx + h * 0.42f, cy - h * 0.1f);
                P.lineTo(cx + h * 0.92f, cy - h * 0.42f);
                P.lineTo(cx + h * 0.92f, cy + h * 0.42f);
                P.lineTo(cx + h * 0.42f, cy + h * 0.1f);
                P.close();
                c.drawPath(P, f);
                break;
            }
            case MIC:
                R.set(cx - h * 0.3f, cy - h * 0.9f, cx + h * 0.3f, cy + h * 0.25f);
                c.drawRoundRect(R, h * 0.3f, h * 0.3f, f);
                R.set(cx - h * 0.58f, cy - h * 0.45f, cx + h * 0.58f, cy + h * 0.5f);
                c.drawArc(R, 0, 180, false, st);
                c.drawLine(cx, cy + h * 0.5f, cx, cy + h * 0.85f, st);
                break;
            case PILL:
                R.set(cx - h * 0.9f, cy - h * 0.38f, cx + h * 0.9f, cy + h * 0.38f);
                c.drawRoundRect(R, h * 0.38f, h * 0.38f, f);
                break;
            case SIZE:
                R.set(cx - h * 0.8f, cy - h * 0.55f, cx + h * 0.8f, cy + h * 0.55f);
                c.drawRoundRect(R, h * 0.3f, h * 0.3f, st);
                c.drawLine(cx - h * 0.35f, cy, cx + h * 0.35f, cy, st);
                c.drawLine(cx - h * 0.35f, cy, cx - h * 0.15f, cy - h * 0.18f, st);
                c.drawLine(cx - h * 0.35f, cy, cx - h * 0.15f, cy + h * 0.18f, st);
                c.drawLine(cx + h * 0.35f, cy, cx + h * 0.15f, cy - h * 0.18f, st);
                c.drawLine(cx + h * 0.35f, cy, cx + h * 0.15f, cy + h * 0.18f, st);
                break;
            case PALETTE:
                c.drawCircle(cx, cy, h * 0.82f, st);
                c.drawCircle(cx - h * 0.35f, cy - h * 0.2f, h * 0.15f, f);
                c.drawCircle(cx + h * 0.05f, cy - h * 0.42f, h * 0.15f, f);
                c.drawCircle(cx + h * 0.4f, cy - h * 0.1f, h * 0.15f, f);
                c.drawCircle(cx - h * 0.1f, cy + h * 0.35f, h * 0.2f, f);
                break;
            case WAVE:
                P.moveTo(cx - h * 0.9f, cy);
                P.cubicTo(cx - h * 0.6f, cy - h * 0.9f, cx - h * 0.3f, cy - h * 0.9f, cx, cy);
                P.cubicTo(cx + h * 0.3f, cy + h * 0.9f, cx + h * 0.6f, cy + h * 0.9f, cx + h * 0.9f, cy);
                c.drawPath(P, st);
                break;
            case GEAR:
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4;
                    c.drawLine(cx + (float) Math.cos(a) * h * 0.55f, cy + (float) Math.sin(a) * h * 0.55f,
                            cx + (float) Math.cos(a) * h * 0.88f, cy + (float) Math.sin(a) * h * 0.88f, st);
                }
                c.drawCircle(cx, cy, h * 0.55f, st);
                c.drawCircle(cx, cy, h * 0.2f, f);
                break;
            case HAND:
                c.drawCircle(cx, cy - h * 0.1f, h * 0.28f, f);
                c.drawCircle(cx, cy - h * 0.1f, h * 0.62f, st);
                c.drawLine(cx, cy + h * 0.52f, cx, cy + h * 0.9f, st);
                break;
            case SHIELD:
                P.moveTo(cx, cy - h * 0.9f);
                P.lineTo(cx + h * 0.75f, cy - h * 0.6f);
                P.cubicTo(cx + h * 0.75f, cy + h * 0.2f, cx + h * 0.4f, cy + h * 0.7f, cx, cy + h * 0.9f);
                P.cubicTo(cx - h * 0.4f, cy + h * 0.7f, cx - h * 0.75f, cy + h * 0.2f, cx - h * 0.75f, cy - h * 0.6f);
                P.close();
                c.drawPath(P, f);
                break;
            case RESET:
                R.set(cx - h * 0.7f, cy - h * 0.7f, cx + h * 0.7f, cy + h * 0.7f);
                c.drawArc(R, -60, 300, false, st);
                c.drawLine(cx + h * 0.35f, cy - h * 0.6f, cx + h * 0.72f, cy - h * 0.62f, st);
                c.drawLine(cx + h * 0.72f, cy - h * 0.62f, cx + h * 0.62f, cy - h * 0.25f, st);
                break;
            default:
                break;
        }
    }

    /** Yatay pil simgesi; level 0..1 */
    static void battery(Canvas c, float cx, float cy, float s, float level, int frame, int fill) {
        Paint st = new Paint(Paint.ANTI_ALIAS_FLAG);
        st.setStyle(Paint.Style.STROKE);
        st.setStrokeWidth(s * 0.07f);
        st.setColor(frame);
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        f.setColor(fill);
        float w = s, hh = s * 0.5f;
        RectF r = new RectF(cx - w / 2f, cy - hh / 2f, cx + w / 2f - s * 0.1f, cy + hh / 2f);
        c.drawRoundRect(r, hh * 0.28f, hh * 0.28f, st);
        Paint tip = new Paint(f);
        tip.setColor(frame);
        c.drawRoundRect(new RectF(r.right + s * 0.03f, cy - hh * 0.2f, r.right + s * 0.1f, cy + hh * 0.2f), 3, 3, tip);
        float in = s * 0.08f;
        float lv = Math.max(0.04f, Math.min(1f, level));
        RectF ir = new RectF(r.left + in, r.top + in, r.left + in + (r.width() - 2 * in) * lv, r.bottom - in);
        c.drawRoundRect(ir, hh * 0.16f, hh * 0.16f, f);
    }
}
