package com.mert.ada;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * Navigasyon kartındaki 3B görünüm: arkadan bakılan araba, perspektifli yol, sıradaki dönüşe giden rota şeridi.
 * Hepsi Canvas ile çizilir; dış görsel kullanılmaz.
 */
final class NavScene {
    private NavScene() {}

    static final int CAR_SEDAN = 0, CAR_SUV = 1, CAR_SPORT = 2, CAR_ARROW = 3;
    static final int ENV_NIGHT = 0, ENV_DAY = 1, ENV_SUNSET = 2, ENV_CITY = 3;

    private static final Paint F = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path P = new Path();

    // kamera
    private static float cx, hor, f, camH;
    private static final float Z_NEAR = 3f, Z_FAR = 90f;

    private static float sx(float x, float z) {
        return cx + x * f / z;
    }

    private static float sy(float z) {
        return hor + camH * f / z;
    }

    /** Dönüş yönü: -1 sol, 1 sağ, 2 geri dönüş, 0 düz */
    static int direction(String title, String text) {
        String s = ((title == null ? "" : title) + " " + (text == null ? "" : text)).toLowerCase(new java.util.Locale("tr"));
        if (s.contains("u dönüş") || s.contains("u-turn") || s.contains("u turn") || s.contains("geri dön") || s.contains("wenden")
                || s.contains("cambio de sentido") || s.contains("demi-tour")) return 2;
        int r = Math.max(idx(s, "sağ"), Math.max(idx(s, "right"), Math.max(idx(s, "rechts"), Math.max(idx(s, "derecha"), idx(s, "droite")))));
        int l = Math.max(idx(s, "sola"), Math.max(idx(s, "solda"), Math.max(idx(s, " sol "), Math.max(idx(s, "left"),
                Math.max(idx(s, "links"), Math.max(idx(s, "izquierda"), idx(s, "gauche")))))));
        if (r < 0 && l < 0) return 0;
        // ikisi de geçiyorsa (ör. "sağda kal, sola dön") önce geçen genelde asıl dönüştür
        if (r >= 0 && l >= 0) return r < l ? 1 : -1;
        return r >= 0 ? 1 : -1;
    }

    private static int idx(String s, String w) {
        return s.indexOf(w);
    }

    /** "250 m", "1,2 km", "0.3 mi", "500 ft" → metre; bulunamazsa -1 */
    static float meters(String side) {
        if (side == null) return -1;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s?(km|m|mi|ft|yd)", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(side);
        if (!m.find()) return -1;
        float v;
        try {
            v = Float.parseFloat(m.group(1).replace(',', '.'));
        } catch (Throwable t) {
            return -1;
        }
        String u = m.group(2).toLowerCase();
        switch (u) {
            case "km": return v * 1000f;
            case "mi": return v * 1609f;
            case "ft": return v * 0.3048f;
            case "yd": return v * 0.9144f;
            default: return v;
        }
    }

    static void draw(Canvas c, RectF r, float rad, long t, int dir, float meters, int carColor, int carShape, int env,
                     int roadColor, int routeColor, float d) {
        int sv = c.save();
        P.reset();
        P.addRoundRect(r, rad, rad, Path.Direction.CW);
        c.clipPath(P);

        cx = r.centerX();
        hor = r.top + r.height() * 0.30f;
        camH = 2.4f;
        f = (r.bottom - hor) * Z_NEAR / camH;

        // gökyüzü ve zemin
        int[] sky = envSky(env);
        F.setShader(new LinearGradient(0, r.top, 0, hor, sky[0], sky[1], Shader.TileMode.CLAMP));
        c.drawRect(r.left, r.top, r.right, hor + 1, F);
        F.setShader(null);
        F.setColor(envGround(env));
        c.drawRect(r.left, hor, r.right, r.bottom, F);
        if (env == ENV_NIGHT) { // yıldızlar
            F.setColor(0x99FFFFFF);
            for (int i = 0; i < 14; i++) {
                float x = r.left + ((i * 73) % 100) / 100f * r.width();
                float y = r.top + ((i * 37) % 100) / 100f * (hor - r.top) * 0.85f;
                c.drawCircle(x, y, (i % 3 == 0 ? 1.2f : 0.8f) * d, F);
            }
        } else if (env == ENV_SUNSET) { // batan güneş
            F.setColor(0xFFFFC76A);
            c.drawCircle(r.left + r.width() * 0.72f, hor - 2 * d, r.height() * 0.09f, F);
        }

        float move = (t / 1000f * 9f) % 8f; // yol çizgileri bize doğru akar
        float zt = meters < 0 ? 40f : Math.max(Z_NEAR + 6f, Math.min(70f, Z_NEAR + meters / 8f));

        // yan manzara
        scenery(c, r, env, move, d);

        // yol
        float hw = 3.2f;
        quad(c, -hw, Z_NEAR - 1.5f, hw, Z_NEAR - 1.5f, hw, Z_FAR, -hw, Z_FAR, roadColor);
        if (dir == 1 || dir == -1) {
            float x0 = dir * hw * 0.5f, x1 = dir * 60f;
            quad(c, x0, zt - hw, x1, zt - hw, x1, zt + hw, x0, zt + hw, roadColor);
        }
        // kenar çizgileri
        int edge = 0xCCFFFFFF;
        line(c, -hw, Z_NEAR - 1.5f, -hw, Z_FAR, 0.12f, edge);
        line(c, hw, Z_NEAR - 1.5f, hw, Z_FAR, 0.12f, edge);
        // orta kesikli çizgi
        for (float z = Z_NEAR - 1.5f + move - 8f; z < Z_FAR; z += 8f) {
            float a = Math.max(Z_NEAR - 1.5f, z), b = z + 3.5f;
            if (b <= a) continue;
            if ((dir == 1 || dir == -1) && b > zt - hw && a < zt + hw) continue; // kavşakta çizgi yok
            line(c, 0, a, 0, b, 0.14f, 0xE6FFFFFF);
        }

        // rota şeridi
        int rc = (routeColor & 0x00FFFFFF) | 0xD0000000;
        float rw = 1.1f, xr = hw * 0.5f; // sağ şeritte gider
        if (dir == 0) {
            quad(c, xr - rw, Z_NEAR - 1f, xr + rw, Z_NEAR - 1f, xr + rw, Z_FAR * 0.8f, xr - rw, Z_FAR * 0.8f, rc);
        } else if (dir == 2) {
            quad(c, xr - rw, Z_NEAR - 1f, xr + rw, Z_NEAR - 1f, xr + rw, zt, xr - rw, zt, rc);
            quad(c, -xr - rw, zt - rw * 2, xr + rw, zt - rw * 2, xr + rw, zt, -xr - rw, zt, rc);
            quad(c, -xr - rw, Z_NEAR - 1f, -xr + rw, Z_NEAR - 1f, -xr + rw, zt, -xr - rw, zt, rc);
        } else {
            float zIn = dir == 1 ? zt + rw : zt - rw; // sağa dönüşte kavşağın yakın kenarı, sola dönüşte uzak kenarı
            quad(c, xr - rw, Z_NEAR - 1f, xr + rw, Z_NEAR - 1f, xr + rw, zIn + rw, xr - rw, zIn + rw, rc);
            float xs = dir == 1 ? xr - rw : xr + rw, xe = dir * 40f;
            float za = zt - (dir == 1 ? -rw * 0.2f : rw * 1.8f), zb = za + rw * 2f;
            quad(c, xs, za, xe, za, xe, zb, xs, zb, rc);
            // dönüş oku ucu
            float tipX = dir * (hw + 2.4f), baseX = dir * (hw + 0.6f), mz = (za + zb) / 2f;
            P.reset();
            P.moveTo(sx(tipX, mz), sy(mz));
            P.lineTo(sx(baseX, mz - rw * 1.6f), sy(mz - rw * 1.6f));
            P.lineTo(sx(baseX, mz + rw * 1.6f), sy(mz + rw * 1.6f));
            P.close();
            F.setColor(0xFFFFFFFF);
            c.drawPath(P, F);
        }

        // araba (arkadan, sağ şeritte)
        car(c, sx(xr, Z_NEAR + 0.6f), r.bottom - r.height() * 0.06f, r.width() * 0.17f, carColor, carShape, env, t, d);

        if (env == ENV_NIGHT || env == ENV_CITY) { // farların yola düşen ışığı
            F.setShader(new LinearGradient(0, r.bottom, 0, hor, 0x33FFF6D0, 0x00FFF6D0, Shader.TileMode.CLAMP));
            P.reset();
            P.moveTo(sx(xr - 1.2f, Z_NEAR + 1f), sy(Z_NEAR + 1f));
            P.lineTo(sx(xr + 1.2f, Z_NEAR + 1f), sy(Z_NEAR + 1f));
            P.lineTo(sx(xr + 2.6f, 22f), sy(22f));
            P.lineTo(sx(xr - 2.6f, 22f), sy(22f));
            P.close();
            c.drawPath(P, F);
            F.setShader(null);
        }
        c.restoreToCount(sv);
    }

    private static int[] envSky(int env) {
        switch (env) {
            case ENV_DAY: return new int[]{0xFF4FA3E8, 0xFFBFE3FF};
            case ENV_SUNSET: return new int[]{0xFF3B2A6B, 0xFFFF8A5B};
            case ENV_CITY: return new int[]{0xFF0B1020, 0xFF27304A};
            default: return new int[]{0xFF04060E, 0xFF16203A};
        }
    }

    private static int envGround(int env) {
        switch (env) {
            case ENV_DAY: return 0xFF4E9A45;
            case ENV_SUNSET: return 0xFF3A2C3A;
            case ENV_CITY: return 0xFF1A1C24;
            default: return 0xFF0E1410;
        }
    }

    /** Yol kenarındaki ağaçlar / direkler / binalar, yolla birlikte akar */
    private static void scenery(Canvas c, RectF r, int env, float move, float d) {
        for (float z = Z_NEAR + move + 40f; z > Z_NEAR; z -= 8f) {
            if (z > Z_FAR * 0.7f) continue;
            for (int side = -1; side <= 1; side += 2) {
                float x = side * 6.5f;
                float bx = sx(x, z), by = sy(z), s = f / z;
                switch (env) {
                    case ENV_DAY: { // ağaç
                        F.setColor(0xFF6B4A2E);
                        c.drawRect(bx - 0.12f * s, by - 0.9f * s, bx + 0.12f * s, by, F);
                        F.setColor(0xFF2E7D32);
                        P.reset();
                        P.moveTo(bx, by - 2.6f * s);
                        P.lineTo(bx + 0.9f * s, by - 0.7f * s);
                        P.lineTo(bx - 0.9f * s, by - 0.7f * s);
                        P.close();
                        c.drawPath(P, F);
                        break;
                    }
                    case ENV_CITY: { // bina
                        float bw = 1.6f * s, bh = (2.5f + ((int) (z * 7) % 3)) * s;
                        float x0 = side < 0 ? bx - bw : bx;
                        F.setColor(0xFF2B3045);
                        c.drawRect(x0, by - bh, x0 + bw, by, F);
                        F.setColor(0xCCFFD66B);
                        for (int wy = 1; wy < 5; wy++)
                            for (int wx = 0; wx < 2; wx++)
                                c.drawRect(x0 + bw * (0.18f + wx * 0.42f), by - bh + bh * wy * 0.18f,
                                        x0 + bw * (0.4f + wx * 0.42f), by - bh + bh * wy * 0.18f + bh * 0.07f, F);
                        break;
                    }
                    default: { // sokak lambası
                        F.setColor(0xFF5A5E6A);
                        c.drawRect(bx - 0.05f * s, by - 2.4f * s, bx + 0.05f * s, by, F);
                        F.setColor(env == ENV_SUNSET ? 0xFFFFC76A : 0xFFFFF1B0);
                        c.drawCircle(bx - side * 0.25f * s, by - 2.4f * s, Math.max(1.2f * d, 0.14f * s), F);
                        break;
                    }
                }
            }
        }
    }

    private static void quad(Canvas c, float x0, float z0, float x1, float z1, float x2, float z2, float x3, float z3, int col) {
        if (z0 <= 0.1f || z1 <= 0.1f || z2 <= 0.1f || z3 <= 0.1f) return;
        P.reset();
        P.moveTo(sx(x0, z0), sy(z0));
        P.lineTo(sx(x1, z1), sy(z1));
        P.lineTo(sx(x2, z2), sy(z2));
        P.lineTo(sx(x3, z3), sy(z3));
        P.close();
        F.setColor(col);
        c.drawPath(P, F);
    }

    private static void line(Canvas c, float x0, float z0, float x1, float z1, float w, int col) {
        quad(c, x0 - w, z0, x0 + w, z0, x1 + w, z1, x1 - w, z1, col);
    }

    private static int shade(int c, float k) {
        int r = Math.min(255, Math.round(((c >> 16) & 0xFF) * k));
        int g = Math.min(255, Math.round(((c >> 8) & 0xFF) * k));
        int b = Math.min(255, Math.round((c & 0xFF) * k));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** Arkadan görünen araba; bx alt orta noktası, w genişliği */
    private static void car(Canvas c, float bx, float by, float w, int col, int shape, int env, long t, float d) {
        // gölge
        F.setColor(0x66000000);
        c.drawOval(bx - w * 0.6f, by - w * 0.08f, bx + w * 0.6f, by + w * 0.08f, F);
        if (shape == CAR_ARROW) { // 3B ok
            float h = w * 0.9f;
            P.reset();
            P.moveTo(bx, by - h);
            P.lineTo(bx + w * 0.5f, by);
            P.lineTo(bx, by - h * 0.28f);
            P.lineTo(bx - w * 0.5f, by);
            P.close();
            F.setColor(shade(col, 0.6f));
            c.save();
            c.translate(0, w * 0.06f);
            c.drawPath(P, F);
            c.restore();
            F.setColor(col);
            c.drawPath(P, F);
            P.reset();
            P.moveTo(bx, by - h);
            P.lineTo(bx + w * 0.5f, by);
            P.lineTo(bx, by - h * 0.28f);
            P.close();
            F.setColor(shade(col, 0.8f));
            c.drawPath(P, F);
            return;
        }
        float bodyH, roofW, roofH, lowW;
        switch (shape) {
            case CAR_SUV: bodyH = 0.42f; roofW = 0.86f; roofH = 0.40f; lowW = 1.0f; break;
            case CAR_SPORT: bodyH = 0.26f; roofW = 0.62f; roofH = 0.22f; lowW = 1.06f; break;
            default: bodyH = 0.32f; roofW = 0.72f; roofH = 0.30f; lowW = 1.0f; break;
        }
        float hw = w * 0.5f * lowW;
        float bodyTop = by - w * bodyH - w * 0.06f;
        // tekerlekler
        F.setColor(0xFF111216);
        c.drawRoundRect(bx - hw * 0.92f, by - w * 0.14f, bx - hw * 0.62f, by + w * 0.02f, 2 * d, 2 * d, F);
        c.drawRoundRect(bx + hw * 0.62f, by - w * 0.14f, bx + hw * 0.92f, by + w * 0.02f, 2 * d, 2 * d, F);
        // kabin (cam ve tavan)
        float rw = w * 0.5f * roofW, roofTop = bodyTop - w * roofH;
        P.reset();
        P.moveTo(bx - hw * 0.86f, bodyTop + 1);
        P.lineTo(bx - rw, roofTop);
        P.lineTo(bx + rw, roofTop);
        P.lineTo(bx + hw * 0.86f, bodyTop + 1);
        P.close();
        F.setColor(shade(col, 0.75f));
        c.drawPath(P, F);
        // arka cam
        P.reset();
        float gi = w * 0.04f;
        P.moveTo(bx - hw * 0.86f + gi * 1.6f, bodyTop - gi * 0.3f);
        P.lineTo(bx - rw + gi, roofTop + gi);
        P.lineTo(bx + rw - gi, roofTop + gi);
        P.lineTo(bx + hw * 0.86f - gi * 1.6f, bodyTop - gi * 0.3f);
        P.close();
        F.setColor(env == ENV_DAY ? 0xFF6E8AA8 : 0xFF1C2433);
        c.drawPath(P, F);
        // gövde
        F.setColor(col);
        c.drawRoundRect(bx - hw, bodyTop, bx + hw, by - w * 0.04f, w * 0.08f, w * 0.08f, F);
        // gövdenin alt yarısı biraz koyu: hacim hissi
        F.setColor(shade(col, 0.82f));
        c.drawRoundRect(bx - hw, bodyTop + (by - bodyTop) * 0.55f, bx + hw, by - w * 0.04f, w * 0.08f, w * 0.08f, F);
        // stop lambaları
        boolean night = env == ENV_NIGHT || env == ENV_CITY || env == ENV_SUNSET;
        F.setColor(night ? 0xFFFF3B30 : 0xFFD0302A);
        float ly = bodyTop + (by - bodyTop) * 0.22f, lh = (by - bodyTop) * 0.2f;
        c.drawRoundRect(bx - hw * 0.94f, ly, bx - hw * 0.6f, ly + lh, 2 * d, 2 * d, F);
        c.drawRoundRect(bx + hw * 0.6f, ly, bx + hw * 0.94f, ly + lh, 2 * d, 2 * d, F);
        if (night) { // lambaların parıltısı
            F.setColor(0x40FF3B30);
            c.drawCircle(bx - hw * 0.77f, ly + lh / 2f, lh * 1.4f, F);
            c.drawCircle(bx + hw * 0.77f, ly + lh / 2f, lh * 1.4f, F);
        }
        // plaka
        F.setColor(0xFFEDEDED);
        float pw = w * 0.2f, ph = (by - bodyTop) * 0.16f, py = bodyTop + (by - bodyTop) * 0.56f;
        c.drawRect(bx - pw / 2f, py, bx + pw / 2f, py + ph, F);
        if (shape == CAR_SPORT) { // spoiler
            F.setColor(shade(col, 0.55f));
            c.drawRect(bx - hw * 0.8f, bodyTop - w * 0.05f, bx + hw * 0.8f, bodyTop - w * 0.015f, F);
        }
    }
}
