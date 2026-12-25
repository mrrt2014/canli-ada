package com.mert.ada;

import android.content.Context;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.Locale;

/** Arayüz dili. Yazılar kodda Türkçe durur; seçilen dil için res/raw/ceviri.tsv'den karşılığı bulunur. */
final class L {
    static final String[] CODES = {"tr", "en", "de", "es", "fr"};
    static final String[] NAMES = {"Türkçe", "English", "Deutsch", "Español", "Français"};
    static final String KEY = "lang";

    private static Context app;
    private static String lang = null;
    private static HashMap<String, String> map, back;

    static void init(Context c) {
        if (app == null && c != null) app = c.getApplicationContext();
    }

    /** Seçilen dil; hiç seçilmediyse boş */
    static String chosen(Context c) {
        return Prefs.sp(c).getString(KEY, "");
    }

    static String lang() {
        if (lang == null) lang = app == null ? "tr" : chosen(app);
        if (lang.isEmpty()) return "tr";
        return lang;
    }

    static void set(Context c, String code) {
        Prefs.sp(c).edit().putString(KEY, code).apply();
        lang = code;
        map = null;
        back = null;
    }

    /** Telefonun diline en yakın seçenek (ilk açılışta öne çıkarılır) */
    static int systemIndex() {
        String s = Locale.getDefault().getLanguage();
        for (int i = 0; i < CODES.length; i++) if (CODES[i].equals(s)) return i;
        return 1;
    }

    static String t(String tr) {
        if (tr == null) return null;
        String l = lang();
        if ("tr".equals(l)) return tr;
        load(l);
        String v = map.get(tr);
        return v == null || v.isEmpty() ? tr : v;
    }

    /** Çevrilmiş bir yazının Türkçe aslı (düğme etiketlerini tanımak için); bulunamazsa olduğu gibi */
    static String orig(String s) {
        if (s == null || "tr".equals(lang())) return s;
        load(lang());
        String v = back.get(s);
        return v == null ? s : v;
    }

    private static synchronized void load(String l) {
        if (map != null) return;
        HashMap<String, String> m = new HashMap<>(), b = new HashMap<>();
        int col = 0;
        for (int i = 0; i < CODES.length; i++) if (CODES[i].equals(l)) col = i;
        if (app != null && col > 0) {
            try {
                BufferedReader r = new BufferedReader(new InputStreamReader(app.getResources().openRawResource(R.raw.ceviri), "UTF-8"));
                String line;
                while ((line = r.readLine()) != null) {
                    if (line.isEmpty() || line.startsWith("#")) continue;
                    String[] p = line.split("\t", -1);
                    if (p.length <= col) continue;
                    String k = un(p[0]), v = un(p[col]);
                    if (v.isEmpty()) continue;
                    m.put(k, v);
                    b.put(v, k);
                }
                r.close();
            } catch (Throwable ignored) {
            }
        }
        back = b;
        map = m;
    }

    private static String un(String s) {
        return s.replace("\\n", "\n").replace("\\t", "\t");
    }
}
