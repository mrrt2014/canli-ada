package com.mert.ada;

import android.app.Application;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;

/** Çökmeleri dosyaya yazar: Güncellemeler sayfasında "Son çökme" olarak görünür */
public final class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    StringWriter sw = new StringWriter();
                    e.printStackTrace(new PrintWriter(sw));
                    String s = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(new java.util.Date())
                            + "  " + Updater.currentVersion(App.this) + "  " + t.getName() + "\n" + sw;
                    if (s.length() > 6000) s = s.substring(0, 6000);
                    FileWriter w = new FileWriter(new File(getFilesDir(), "crash.txt"), false);
                    w.write(s);
                    w.close();
                } catch (Throwable ignored) {
                }
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
    }

    static String lastCrash(android.content.Context c) {
        try {
            File f = new File(c.getFilesDir(), "crash.txt");
            if (!f.exists()) return null;
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            byte[] b = new byte[(int) Math.min(f.length(), 8000)];
            int n = in.read(b);
            in.close();
            return new String(b, 0, Math.max(0, n), "UTF-8");
        } catch (Throwable t) {
            return null;
        }
    }

    static void clearCrash(android.content.Context c) {
        try {
            new File(c.getFilesDir(), "crash.txt").delete();
        } catch (Throwable ignored) {
        }
    }
}
