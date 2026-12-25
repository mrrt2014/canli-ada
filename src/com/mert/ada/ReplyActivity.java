package com.mert.ada;

import android.app.Activity;
import android.app.RemoteInput;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Adadaki "Yanıtla" düğmesi için küçük yazma penceresi; yanıtı bildirimin kendi yanıt düğmesiyle gönderir. */
public class ReplyActivity extends Activity {
    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final Act act = Hub.replyAct;
        final Act.Btn btn = Hub.replyBtn;
        if (act == null || btn == null || !btn.needsText()) {
            finish();
            return;
        }
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(16), dp(18), dp(14));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF16171D);
        g.setCornerRadius(dp(24));
        box.setBackground(g);
        TextView t = new TextView(this);
        t.setText(act.title);
        t.setTextColor(Color.WHITE);
        t.setTextSize(16);
        box.addView(t);
        TextView sub = new TextView(this);
        sub.setText(act.text);
        sub.setTextColor(0xFF9A9DA8);
        sub.setTextSize(13);
        sub.setMaxLines(3);
        sub.setPadding(0, dp(4), 0, dp(10));
        box.addView(sub);
        final EditText et = new EditText(this);
        et.setHint(btn.label);
        et.setTextColor(Color.WHITE);
        et.setHintTextColor(0xFF6B6F7E);
        et.setImeOptions(EditorInfo.IME_ACTION_SEND);
        box.addView(et);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.END);
        Button cancel = new Button(this);
        cancel.setText(L.t("Vazgeç"));
        cancel.setAllCaps(false);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        Button send = new Button(this);
        send.setText(L.t("Gönder"));
        send.setAllCaps(false);
        send.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String text = et.getText().toString().trim();
                if (text.isEmpty()) return;
                try {
                    RemoteInput[] ris = btn.action.getRemoteInputs();
                    Bundle res = new Bundle();
                    for (RemoteInput ri : ris) res.putCharSequence(ri.getResultKey(), text);
                    Intent fill = new Intent();
                    RemoteInput.addResultsToIntent(ris, fill, res);
                    btn.action.actionIntent.send(ReplyActivity.this, 0, fill);
                } catch (Throwable ignored) {
                }
                finish();
            }
        });
        row.addView(cancel);
        row.addView(send);
        box.addView(row);
        setContentView(box);
        getWindow().setLayout(Math.round(getResources().getDisplayMetrics().widthPixels * 0.92f),
                WindowManager.LayoutParams.WRAP_CONTENT);
        getWindow().setGravity(Gravity.TOP);
        et.requestFocus();
    }
}
