package com.mert.ada;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;

/**
 * Navigasyon kartındaki gerçek 3B sahne: arabanın, tekerleklerin, yolun ve çevrenin 3B modelleri kurulur,
 * arabanın arkasındaki kameraya göre izdüşürülür, yüzeyler ışığa göre gölgelenir ve uzaktan yakına çizilir.
 * Küçük bir yazılım işleyicisidir; dış görsel ya da kütüphane kullanılmaz.
 */
final class NavScene {
    private NavScene() {}

    static final int CAR_SEDAN = 0, CAR_SUV = 1, CAR_SPORT = 2, CAR_ARROW = 3;
    static final int ENV_NIGHT = 0, ENV_DAY = 1, ENV_SUNSET = 2, ENV_CITY = 3;

    private static final Paint F = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path P = new Path();

    private static final float HW = 3.4f;          // yolun yarı genişliği (m)
    private static final float XR = HW * 0.5f;     // arabanın gittiği sağ şeridin ortası

    // ---- kamera: arabanın arkasında ve biraz üstünde
    private static final float[] CAM = {XR, 3.6f, -8.5f};
    private static final float[] TGT = {XR, 1.0f, 18f};
    private static final float[] FW = new float[3], RT = new float[3], UP = new float[3];
    private static final float NEAR = 0.25f;
    private static float scx, scy, focal;
    private static final float[] LIGHT = norm(new float[]{-0.45f, 1f, -0.55f});

    static {
        for (int i = 0; i < 3; i++) FW[i] = TGT[i] - CAM[i];
        normIn(FW);
        float[] r = cross(new float[]{0, 1, 0}, FW);
        normIn(r);
        System.arraycopy(r, 0, RT, 0, 3);
        float[] u = cross(FW, RT);
        System.arraycopy(u, 0, UP, 0, 3);
    }

    private static final class Poly {
        float[][] cam; // kamera uzayındaki köşeler (kırpılmış)
        int color;
        float depth;
    }

    private static final ArrayList<Poly> polys = new ArrayList<>();
    private static final Comparator<Poly> FAR_FIRST = new Comparator<Poly>() {
        @Override
        public int compare(Poly a, Poly b) {
            return Float.compare(b.depth, a.depth);
        }
    };

    /** Dönüş yönü: -1 sol, 1 sağ, 2 geri dönüş, 0 düz */
    static int direction(String title, String text) {
        String s = ((title == null ? "" : title) + " " + (text == null ? "" : text)).toLowerCase(new java.util.Locale("tr"));
        if (s.contains("u dönüş") || s.contains("u-turn") || s.contains("u turn") || s.contains("geri dön") || s.contains("wenden")
                || s.contains("cambio de sentido") || s.contains("demi-tour")) return 2;
        int r = first(s, "sağ", "right", "rechts", "derecha", "droite");
        int l = first(s, "sola", "solda", " sol ", "left", "links", "izquierda", "gauche");
        if (r < 0 && l < 0) return 0;
        if (r >= 0 && l >= 0) return r < l ? 1 : -1;
        return r >= 0 ? 1 : -1;
    }

    private static int first(String s, String... ws) {
        int best = -1;
        for (String w : ws) {
            int i = s.indexOf(w);
            if (i >= 0 && (best < 0 || i < best)) best = i;
        }
        return best;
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
        scx = r.centerX();
        scy = r.top + r.height() * 0.38f;
        focal = r.width() * 0.8f;

        // gökyüzü ve zemin
        float horizon = Math.max(r.top, Math.min(r.bottom, horizonY()));
        int[] sky = envSky(env);
        F.setShader(new LinearGradient(0, r.top, 0, horizon, sky[0], sky[1], Shader.TileMode.CLAMP));
        c.drawRect(r.left, r.top, r.right, horizon + 1, F);
        F.setShader(null);
        F.setColor(envGround(env));
        c.drawRect(r.left, horizon, r.right, r.bottom, F);
        if (env == ENV_NIGHT || env == ENV_CITY) {
            F.setColor(0x99FFFFFF);
            for (int i = 0; i < 16; i++) {
                float x = r.left + ((i * 73) % 100) / 100f * r.width();
                float y = r.top + ((i * 37) % 100) / 100f * (horizon - r.top) * 0.85f;
                c.drawCircle(x, y, (i % 3 == 0 ? 1.2f : 0.8f) * d, F);
            }
        } else if (env == ENV_SUNSET) {
            F.setColor(0xFFFFC76A);
            c.drawCircle(r.left + r.width() * 0.7f, horizon - 2 * d, r.height() * 0.1f, F);
        }

        polys.clear();
        float travel = (t / 1000f) * 11f; // 11 m/sn ileri gidiyoruz: dünya arabaya doğru (z küçülerek) akar
        float dash = 8f;
        float off = travel % dash;
        float zt = meters < 0 ? 45f : Math.max(10f, Math.min(80f, 6f + meters / 6f));
        boolean side = dir == 1 || dir == -1;

        // yol
        for (float z = -8f; z < 130f; z += 6f)
            ground(new float[][]{{-HW, 0, z}, {HW, 0, z}, {HW, 0, z + 6.05f}, {-HW, 0, z + 6.05f}}, roadColor);
        if (side) {
            for (float x = HW; x < 90f; x += 8f) {
                float xa = dir * x, xb = dir * (x + 8.05f);
                ground(new float[][]{{xa, 0, zt - HW}, {xb, 0, zt - HW}, {xb, 0, zt + HW}, {xa, 0, zt + HW}}, roadColor);
            }
        }
        for (float z = -8f; z < 130f; z += 6f) {
            boolean inX = side && z + 6f > zt - HW && z < zt + HW;
            if (!(inX && dir == -1)) stripe(-HW + 0.15f, z, z + 6.05f, 0.12f, 0xDDFFFFFF);
            if (!(inX && dir == 1)) stripe(HW - 0.15f, z, z + 6.05f, 0.12f, 0xDDFFFFFF);
        }
        // orta kesikli çizgi: ileri gittikçe çizgiler arabaya yaklaşır
        for (float z = -8f + dash - off; z < 130f; z += dash) {
            if (side && z + 3.5f > zt - HW && z < zt + HW) continue;
            stripe(0, z, z + 3.5f, 0.13f, 0xEEFFFFFF);
        }

        // rota şeridi
        int rc = (routeColor & 0x00FFFFFF) | 0xE0000000;
        float rw = 0.9f;
        if (dir == 0) {
            route(new float[][]{{XR - rw, 0, -2}, {XR + rw, 0, -2}, {XR + rw, 0, 110}, {XR - rw, 0, 110}}, rc);
        } else if (dir == 2) {
            route(new float[][]{{XR - rw, 0, -2}, {XR + rw, 0, -2}, {XR + rw, 0, zt}, {XR - rw, 0, zt}}, rc);
            route(new float[][]{{-XR - rw, 0, zt - 2 * rw}, {XR + rw, 0, zt - 2 * rw}, {XR + rw, 0, zt}, {-XR - rw, 0, zt}}, rc);
            route(new float[][]{{-XR - rw, 0, -2}, {-XR + rw, 0, -2}, {-XR + rw, 0, zt}, {-XR - rw, 0, zt}}, rc);
        } else {
            float laneZ = dir == 1 ? zt - HW * 0.5f : zt + HW * 0.5f; // çapraz yolda gidilecek şerit
            route(new float[][]{{XR - rw, 0, -2}, {XR + rw, 0, -2}, {XR + rw, 0, laneZ + rw}, {XR - rw, 0, laneZ + rw}}, rc);
            float xs = dir == 1 ? XR - rw : XR + rw, xe = dir * 60f;
            route(new float[][]{{xs, 0, laneZ - rw}, {xe, 0, laneZ - rw}, {xe, 0, laneZ + rw}, {xs, 0, laneZ + rw}}, rc);
            float ax = dir * (HW + 3.2f), bx = dir * (HW + 1.2f);
            route(new float[][]{{ax, 0, laneZ}, {bx, 0, laneZ - 1.7f}, {bx, 0, laneZ + 1.7f}}, 0xFFFFFFFF);
        }

        // çevre: yol kenarında, ileri gittikçe yaklaşır
        float step = 12f, soff = travel % step;
        for (float z = 120f - soff; z > -8f; z -= step) {
            for (int s = -1; s <= 1; s += 2) {
                float x = s * (HW + 3.0f);
                if (side && s == dir && z > zt - HW - 2 && z < zt + HW + 2) continue; // kavşağın yolunu kapatmasın
                switch (env) {
                    case ENV_DAY: tree(x + s, z); break;
                    case ENV_CITY: building(x + s * 3f, z, s, 0xFF2B3045); break;
                    case ENV_SUNSET: tree(x + s, z); lamp(x - s * 1.2f, z + 6f, s, 0xFFFFC76A); break;
                    default: lamp(x - s * 1.6f, z, s, 0xFFFFF1B0); break;
                }
            }
        }

        // araba
        float sway = (float) Math.sin(t / 900.0) * 0.05f;
        if (carShape == CAR_ARROW) arrow(XR + sway, carColor);
        else car(XR + sway, carColor, carShape, env, t);

        // uzaktan yakına çiz
        Poly[] arr = polys.toArray(new Poly[0]);
        Arrays.sort(arr, FAR_FIRST);
        for (Poly p : arr) {
            P.reset();
            for (int i = 0; i < p.cam.length; i++) {
                float[] v = p.cam[i];
                if (i == 0) P.moveTo(sxOf(v), syOf(v));
                else P.lineTo(sxOf(v), syOf(v));
            }
            P.close();
            F.setColor(p.color);
            c.drawPath(P, F);
        }
        // gece: farların yola düşen ışığı
        if (env == ENV_NIGHT || env == ENV_CITY) {
            float[] a = toCam(new float[]{XR - 0.9f, 0, 5.2f}), b = toCam(new float[]{XR + 0.9f, 0, 5.2f});
            float[] e = toCam(new float[]{XR + 2.8f, 0, 30f}), g = toCam(new float[]{XR - 2.8f, 0, 30f});
            P.reset();
            P.moveTo(sxOf(a), syOf(a));
            P.lineTo(sxOf(b), syOf(b));
            P.lineTo(sxOf(e), syOf(e));
            P.lineTo(sxOf(g), syOf(g));
            P.close();
            F.setShader(new LinearGradient(0, syOf(a), 0, syOf(e), 0x38FFF2C8, 0x00FFF2C8, Shader.TileMode.CLAMP));
            c.drawPath(P, F);
            F.setShader(null);
        }
        c.restoreToCount(sv);
    }

    // ---------------------------------------------------------------- modeller

    private static void car(float x0, int col, int shape, int env, long t) {
        float w, len, bodyH, cabH, cabFront, cabBack, cabInset, clear;
        switch (shape) {
            case CAR_SUV: w = 1.9f; len = 4.6f; bodyH = 0.85f; cabH = 0.72f; cabFront = 0.30f; cabBack = 0.06f; cabInset = 0.1f; clear = 0.38f; break;
            case CAR_SPORT: w = 1.95f; len = 4.4f; bodyH = 0.48f; cabH = 0.46f; cabFront = 0.36f; cabBack = 0.28f; cabInset = 0.24f; clear = 0.2f; break;
            default: w = 1.8f; len = 4.5f; bodyH = 0.6f; cabH = 0.56f; cabFront = 0.32f; cabBack = 0.2f; cabInset = 0.16f; clear = 0.28f; break;
        }
        float hw = w / 2f, zb = 0.4f, zf = zb + len, y0 = clear, y1 = clear + bodyH;
        box(x0 - hw, y0, zb, x0 + hw, y1, zf, col);
        // tampon (koyu şerit)
        box(x0 - hw + 0.02f, y0 - 0.06f, zb - 0.05f, x0 + hw - 0.02f, y0 + 0.14f, zb + 0.2f, 0xFF1E1F24);
        // kabin: tepe içe ve kısa
        float ty = y1 + cabH;
        float czb = zb + len * cabBack, czf = zf - len * cabFront;
        float tzb = czb + (shape == CAR_SUV ? 0.15f : 0.45f), tzf = czf - 0.5f;
        float[] c = {x0, (y1 + ty) / 2f, (czb + czf) / 2f};
        int glass = env == ENV_DAY ? 0xFF5E7894 : 0xFF141B28;
        face(new float[][]{{x0 - hw + 0.06f, y1, czb}, {x0 + hw - 0.06f, y1, czb}, {x0 + hw - cabInset, ty, tzb}, {x0 - hw + cabInset, ty, tzb}}, glass, c);
        face(new float[][]{{x0 + hw - 0.06f, y1, czf}, {x0 - hw + 0.06f, y1, czf}, {x0 - hw + cabInset, ty, tzf}, {x0 + hw - cabInset, ty, tzf}}, glass, c);
        face(new float[][]{{x0 - hw + 0.06f, y1, czb}, {x0 - hw + cabInset, ty, tzb}, {x0 - hw + cabInset, ty, tzf}, {x0 - hw + 0.06f, y1, czf}}, glass, c);
        face(new float[][]{{x0 + hw - 0.06f, y1, czb}, {x0 + hw - 0.06f, y1, czf}, {x0 + hw - cabInset, ty, tzf}, {x0 + hw - cabInset, ty, tzb}}, glass, c);
        face(new float[][]{{x0 - hw + cabInset, ty, tzb}, {x0 + hw - cabInset, ty, tzb}, {x0 + hw - cabInset, ty, tzf}, {x0 - hw + cabInset, ty, tzf}}, col, c);
        // stop lambaları ve plaka (arka yüzün hemen önünde)
        boolean night = env != ENV_DAY;
        int tail = night ? 0xFFFF3B30 : 0xFFC9302A;
        float ly0 = y1 - bodyH * 0.4f, ly1 = y1 - bodyH * 0.12f, zr = zb - 0.012f;
        flat(new float[][]{{x0 - hw + 0.08f, ly0, zr}, {x0 - hw + 0.55f, ly0, zr}, {x0 - hw + 0.55f, ly1, zr}, {x0 - hw + 0.08f, ly1, zr}}, tail);
        flat(new float[][]{{x0 + hw - 0.55f, ly0, zr}, {x0 + hw - 0.08f, ly0, zr}, {x0 + hw - 0.08f, ly1, zr}, {x0 + hw - 0.55f, ly1, zr}}, tail);
        flat(new float[][]{{x0 - 0.27f, y0 + 0.2f, zr - 0.06f}, {x0 + 0.27f, y0 + 0.2f, zr - 0.06f}, {x0 + 0.27f, y0 + 0.34f, zr - 0.06f}, {x0 - 0.27f, y0 + 0.34f, zr - 0.06f}}, 0xFFEDEDED);
        if (shape == CAR_SPORT) { // spoiler
            box(x0 - hw + 0.1f, y1 + 0.13f, zb + 0.05f, x0 + hw - 0.1f, y1 + 0.19f, zb + 0.42f, shade(col, 0.6f));
            box(x0 - 0.5f, y1, zb + 0.15f, x0 - 0.42f, y1 + 0.14f, zb + 0.3f, 0xFF222222);
            box(x0 + 0.42f, y1, zb + 0.15f, x0 + 0.5f, y1 + 0.14f, zb + 0.3f, 0xFF222222);
        }
        // tekerlekler: ileri doğru dönen silindirler
        float wr = shape == CAR_SUV ? 0.42f : 0.36f, ww = 0.3f;
        float spin = -(t / 1000f) * 11f / wr;
        wheel(x0 - hw - 0.02f, wr, zb + len * 0.18f, wr, ww, spin, -1);
        wheel(x0 + hw + 0.02f, wr, zb + len * 0.18f, wr, ww, spin, 1);
        wheel(x0 - hw - 0.02f, wr, zf - len * 0.2f, wr, ww, spin, -1);
        wheel(x0 + hw + 0.02f, wr, zf - len * 0.2f, wr, ww, spin, 1);
        ground(new float[][]{{x0 - hw - 0.25f, 0, zb - 0.35f}, {x0 + hw + 0.25f, 0, zb - 0.35f},
                {x0 + hw + 0.25f, 0, zf + 0.25f}, {x0 - hw - 0.25f, 0, zf + 0.25f}}, 0x70000000, 999.8f);
    }

    /** x: dış yüzün merkezi, side: -1 sol, 1 sağ */
    private static void wheel(float x, float cy, float cz, float r, float w, float spin, int side) {
        int n = 10;
        float xo = x, xi = x - side * w;
        float[][] outer = new float[n][], inner = new float[n][];
        for (int i = 0; i < n; i++) {
            double a = spin + i * Math.PI * 2 / n;
            float y = cy + (float) Math.sin(a) * r, z = cz + (float) Math.cos(a) * r;
            outer[i] = new float[]{xo, y, z};
            inner[i] = new float[]{xi, y, z};
        }
        float[] ctr = {(xo + xi) / 2f, cy, cz};
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            face(new float[][]{outer[i], outer[j], inner[j], inner[i]}, (i % 2 == 0) ? 0xFF16171B : 0xFF24252B, ctr);
        }
        face(outer, 0xFF2A2C33, ctr);
        // jant ve dönen bir kol: dönme görünsün
        float[][] rim = new float[n][];
        for (int i = 0; i < n; i++) {
            double a = spin + i * Math.PI * 2 / n;
            rim[i] = new float[]{xo + side * 0.01f, cy + (float) Math.sin(a) * r * 0.58f, cz + (float) Math.cos(a) * r * 0.58f};
        }
        face(rim, 0xFFB8BCC6, ctr);
        float sa = (float) Math.sin(spin), ca = (float) Math.cos(spin);
        flat(new float[][]{{xo + side * 0.02f, cy - sa * r * 0.08f, cz - ca * r * 0.08f}, {xo + side * 0.02f, cy + sa * r * 0.08f, cz + ca * r * 0.08f},
                {xo + side * 0.02f, cy + sa * r * 0.08f + ca * r * 0.55f, cz + ca * r * 0.08f - sa * r * 0.55f},
                {xo + side * 0.02f, cy - sa * r * 0.08f + ca * r * 0.55f, cz - ca * r * 0.08f - sa * r * 0.55f}}, 0xFF6E727C);
    }

    private static void arrow(float x0, int col) {
        float y0 = 0.15f, y1 = 0.6f, zb = 0.6f, zf = 4.2f;
        float[][] top = {{x0, y1, zf}, {x0 + 1.3f, y1, zb}, {x0, y1, zb + 1.2f}, {x0 - 1.3f, y1, zb}};
        float[][] bot = {{x0, y0, zf}, {x0 + 1.3f, y0, zb}, {x0, y0, zb + 1.2f}, {x0 - 1.3f, y0, zb}};
        float[] c = {x0, (y0 + y1) / 2f, (zb + 1.2f + zf) / 2f};
        face(top, col, c);
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            face(new float[][]{top[i], top[j], bot[j], bot[i]}, col, c);
        }
        ground(new float[][]{{x0 - 1.5f, 0, zb - 0.2f}, {x0 + 1.5f, 0, zb - 0.2f}, {x0, 0, zf + 0.2f}}, 0x70000000, 999.8f);
    }

    private static void tree(float x, float z) {
        box(x - 0.15f, 0, z - 0.15f, x + 0.15f, 1.1f, z + 0.15f, 0xFF6B4A2E);
        float[] apex = {x, 4.0f, z};
        float s = 1.2f;
        float[][] base = {{x - s, 1.0f, z - s}, {x + s, 1.0f, z - s}, {x + s, 1.0f, z + s}, {x - s, 1.0f, z + s}};
        float[] c = {x, 1.8f, z};
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) % 4;
            face(new float[][]{base[i], base[j], apex}, 0xFF2E7D32, c);
        }
    }

    private static void lamp(float x, float z, int side, int light) {
        box(x - 0.07f, 0, z - 0.07f, x + 0.07f, 4.2f, z + 0.07f, 0xFF5A5E6A);
        float hx = x - side * 0.8f;
        box(Math.min(x, hx) - 0.05f, 4.1f, z - 0.06f, Math.max(x, hx) + 0.05f, 4.22f, z + 0.06f, 0xFF5A5E6A);
        float[][] bulb = {{hx - 0.22f, 3.98f, z - 0.16f}, {hx + 0.22f, 3.98f, z - 0.16f}, {hx + 0.22f, 3.98f, z + 0.16f}, {hx - 0.22f, 3.98f, z + 0.16f}};
        flat(bulb, light);
    }

    private static void building(float x, float z, int side, int col) {
        float bw = 2.6f, bd = 4f, bh = 5f + (Math.abs((int) (z * 13)) % 4);
        float x0 = x - bw / 2f, x1 = x + bw / 2f;
        box(x0, 0, z - bd / 2f, x1, bh, z + bd / 2f, col);
        float fx = side < 0 ? x1 + 0.02f : x0 - 0.02f;
        for (float wy = 1f; wy < bh - 0.6f; wy += 1.2f) {
            for (float wz = z - bd / 2f + 0.5f; wz < z + bd / 2f - 0.5f; wz += 1.1f) {
                if (((int) (wy * 7 + Math.abs(wz) * 3)) % 3 == 0) continue;
                flat(new float[][]{{fx, wy, wz}, {fx, wy, wz + 0.55f}, {fx, wy + 0.6f, wz + 0.55f}, {fx, wy + 0.6f, wz}}, 0xDDFFD66B);
            }
        }
    }

    // ---------------------------------------------------------------- yardımcılar

    private static void box(float x0, float y0, float z0, float x1, float y1, float z1, int col) {
        float[] c = {(x0 + x1) / 2f, (y0 + y1) / 2f, (z0 + z1) / 2f};
        face(new float[][]{{x0, y0, z0}, {x1, y0, z0}, {x1, y1, z0}, {x0, y1, z0}}, col, c);
        face(new float[][]{{x0, y0, z1}, {x0, y1, z1}, {x1, y1, z1}, {x1, y0, z1}}, col, c);
        face(new float[][]{{x0, y0, z0}, {x0, y1, z0}, {x0, y1, z1}, {x0, y0, z1}}, col, c);
        face(new float[][]{{x1, y0, z0}, {x1, y0, z1}, {x1, y1, z1}, {x1, y1, z0}}, col, c);
        face(new float[][]{{x0, y1, z0}, {x1, y1, z0}, {x1, y1, z1}, {x0, y1, z1}}, col, c);
    }

    /** Işığa göre gölgelenen, kameraya arkası dönükse atılan yüzey; c: modelin içinde bir nokta */
    private static void face(float[][] pts, int col, float[] c) {
        float[] a = pts[0], b = pts[1], e = pts[2];
        float[] n = cross(sub(b, a), sub(e, a));
        float[] mid = centroid(pts);
        if (dot(n, sub(mid, c)) < 0) n = new float[]{-n[0], -n[1], -n[2]};
        normIn(n);
        if (dot(n, sub(CAM, mid)) <= 0) return;
        float k = 0.36f + 0.64f * Math.max(0f, dot(n, LIGHT));
        add(pts, shade(col, k), 0f);
    }

    private static void flat(float[][] pts, int col) {
        add(pts, col, -0.03f);
    }

    private static void ground(float[][] pts, int col) {
        ground(pts, col, 999f);
    }

    private static void ground(float[][] pts, int col, float layer) {
        add(pts, col, layer);
    }

    private static void route(float[][] pts, int col) {
        add(pts, col, 999.4f);
    }

    private static void stripe(float x, float z0, float z1, float w, int col) {
        add(new float[][]{{x - w, 0, z0}, {x + w, 0, z0}, {x + w, 0, z1}, {x - w, 0, z1}}, col, 999.6f);
    }

    /** layer >= 999: zemin katmanı (yol < rota < çizgi < gölge sırasıyla, hepsi modellerden önce) */
    private static void add(float[][] world, int col, float layer) {
        float[][] cam = new float[world.length][];
        for (int i = 0; i < world.length; i++) cam[i] = toCam(world[i]);
        cam = clipNear(cam);
        if (cam == null) return;
        Poly p = new Poly();
        p.cam = cam;
        p.color = col;
        float s = 0;
        for (float[] v : cam) s += v[2];
        float z = s / cam.length;
        if (layer >= 999f) p.depth = 100000f - (layer - 999f) * 10000f + z; // zemin her zaman arkada; katmanlar sırayla
        else p.depth = z + layer;
        polys.add(p);
    }

    private static float[][] clipNear(float[][] in) {
        ArrayList<float[]> out = new ArrayList<>();
        for (int i = 0; i < in.length; i++) {
            float[] a = in[i], b = in[(i + 1) % in.length];
            boolean ain = a[2] >= NEAR, bin = b[2] >= NEAR;
            if (ain) out.add(a);
            if (ain != bin) {
                float k = (NEAR - a[2]) / (b[2] - a[2]);
                out.add(new float[]{a[0] + (b[0] - a[0]) * k, a[1] + (b[1] - a[1]) * k, NEAR});
            }
        }
        if (out.size() < 3) return null;
        return out.toArray(new float[0][]);
    }

    private static float[] centroid(float[][] pts) {
        float x = 0, y = 0, z = 0;
        for (float[] p : pts) {
            x += p[0];
            y += p[1];
            z += p[2];
        }
        return new float[]{x / pts.length, y / pts.length, z / pts.length};
    }

    private static float[] toCam(float[] p) {
        float dx = p[0] - CAM[0], dy = p[1] - CAM[1], dz = p[2] - CAM[2];
        return new float[]{dx * RT[0] + dy * RT[1] + dz * RT[2], dx * UP[0] + dy * UP[1] + dz * UP[2], dx * FW[0] + dy * FW[1] + dz * FW[2]};
    }

    private static float sxOf(float[] v) {
        return scx + v[0] * focal / v[2];
    }

    private static float syOf(float[] v) {
        return scy - v[1] * focal / v[2];
    }

    private static float horizonY() {
        return syOf(toCam(new float[]{XR, 0, 5000f}));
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

    private static int shade(int c, float k) {
        int r = Math.min(255, Math.round(((c >> 16) & 0xFF) * k));
        int g = Math.min(255, Math.round(((c >> 8) & 0xFF) * k));
        int b = Math.min(255, Math.round((c & 0xFF) * k));
        return (c & 0xFF000000) | (r << 16) | (g << 8) | b;
    }

    private static float[] sub(float[] a, float[] b) {
        return new float[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    private static float dot(float[] a, float[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static float[] cross(float[] a, float[] b) {
        return new float[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static float[] norm(float[] v) {
        float[] o = v.clone();
        normIn(o);
        return o;
    }

    private static void normIn(float[] v) {
        float l = (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        if (l < 1e-6f) return;
        v[0] /= l;
        v[1] /= l;
        v[2] /= l;
    }
}
