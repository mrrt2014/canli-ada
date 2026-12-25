package com.mert.ada;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.telecom.TelecomManager;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Sade tuş takımı: numarayı yaz, yeşil düğmeyle ara. Varsayılan arama uygulaması olmak için gerekir. */
public class DialerActivity extends Activity {
    private TextView num;
    private float d;
    private static final String[] KEYS = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#"};
    private static final String[] SUBS = {"", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ", "", "+", ""};

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().density;
        getWindow().setStatusBarColor(0xFF0B0D10);
        getWindow().setNavigationBarColor(0xFF0B0D10);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(0xFF0B0D10);
        root.setPadding(dp(24), dp(48), dp(24), dp(32));

        View sp = new View(this);
        root.addView(sp, new LinearLayout.LayoutParams(1, 0, 1));
        num = new TextView(this);
        num.setTextSize(34);
        num.setTextColor(Color.WHITE);
        num.setGravity(Gravity.CENTER);
        num.setSingleLine(true);
        root.addView(num, new LinearLayout.LayoutParams(-1, -2));
        TextView del = new TextView(this);
        del.setText(L.t("Sil"));
        del.setTextSize(15);
        del.setTextColor(0xFFB8C0CC);
        del.setPadding(dp(16), dp(10), dp(16), dp(18));
        root.addView(del);

        for (int r = 0; r < 4; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER);
            for (int c = 0; c < 3; c++) {
                final int i = r * 3 + c;
                LinearLayout key = new LinearLayout(this);
                key.setOrientation(LinearLayout.VERTICAL);
                key.setGravity(Gravity.CENTER);
                GradientDrawable g = new GradientDrawable();
                g.setShape(GradientDrawable.OVAL);
                g.setColor(0xFF1C2027);
                key.setBackground(g);
                TextView t = new TextView(this);
                t.setText(KEYS[i]);
                t.setTextSize(28);
                t.setTextColor(Color.WHITE);
                t.setGravity(Gravity.CENTER);
                key.addView(t);
                if (!SUBS[i].isEmpty()) {
                    TextView s = new TextView(this);
                    s.setText(SUBS[i]);
                    s.setTextSize(10);
                    s.setTextColor(0xFF9AA3AF);
                    s.setGravity(Gravity.CENTER);
                    key.addView(s);
                }
                key.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        num.append(KEYS[i]);
                    }
                });
                if (i == 10) {
                    key.setOnLongClickListener(new View.OnLongClickListener() {
                        @Override
                        public boolean onLongClick(View v) {
                            num.append("+");
                            return true;
                        }
                    });
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(76), dp(76));
                lp.setMargins(dp(12), dp(7), dp(12), dp(7));
                row.addView(key, lp);
            }
            root.addView(row);
        }

        CallActivity.RoundBtn call = new CallActivity.RoundBtn(this, Icons.PHONE, null);
        call.bg = 0xFF2FB862;
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(76), dp(76));
        cp.topMargin = dp(18);
        root.addView(call, cp);
        setContentView(root);

        del.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                CharSequence s = num.getText();
                if (s.length() > 0) num.setText(s.subSequence(0, s.length() - 1));
            }
        });
        del.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                num.setText("");
                return true;
            }
        });
        call.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                place();
            }
        });
        fill(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        fill(i);
    }

    private void fill(Intent i) {
        if (i != null && i.getData() != null && "tel".equals(i.getData().getScheme())) {
            num.setText(i.getData().getSchemeSpecificPart());
        }
    }

    private void place() {
        String n = num.getText().toString().trim();
        if (n.isEmpty()) return;
        if (checkSelfPermission(android.Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.CALL_PHONE}, 9);
            return;
        }
        try {
            TelecomManager tm = (TelecomManager) getSystemService(TELECOM_SERVICE);
            tm.placeCall(Uri.fromParts("tel", n, null), new Bundle());
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Intent.ACTION_CALL, Uri.fromParts("tel", n, null)));
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code == 9 && res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) place();
    }

    private int dp(float v) {
        return Math.round(v * d);
    }
}
