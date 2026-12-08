package com.cleardial.app;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.telecom.Call;
import android.view.Gravity;
import android.widget.*;

public class InCallActivity extends Activity {
    private TextView number, state, route;
    private boolean muted, speaker;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL); root.setGravity(Gravity.CENTER); root.setPadding(48, 96, 48, 96);
        number = text(32); state = text(18); route = text(14);
        root.addView(number); root.addView(state); root.addView(route);

        GridLayout g = new GridLayout(this); g.setColumnCount(3);
        g.addView(btn("Answer", v -> { if (CallService.current != null) CallService.current.answer(0); }));
        Button mute = btn("Mute", null);
        mute.setOnClickListener(v -> { muted = !muted; if (CallService.instance != null) CallService.instance.setMuted(muted); mute.setText(muted ? "Unmute" : "Mute"); });
        g.addView(mute);
        Button spk = btn("Speaker", null);
        spk.setOnClickListener(v -> { speaker = !speaker; if (CallService.instance != null) CallService.instance.speaker(speaker); spk.setText(speaker ? "Earpiece" : "Speaker"); });
        g.addView(spk);
        g.addView(btn("Use USB mic", v -> { if (CallService.instance != null) CallService.instance.applyRouting(); }));
        g.addView(btn("Hold", v -> { Call c = CallService.current; if (c == null) return;
            if (c.getDetails().getState() == Call.STATE_HOLDING) c.unhold(); else c.hold(); }));
        Button end = btn("End", v -> { Call c = CallService.current; if (c == null) { finish(); return; }
            if (c.getDetails().getState() == Call.STATE_RINGING) c.reject(false, null); else c.disconnect(); });
        end.setBackgroundColor(Color.parseColor("#E53935")); end.setTextColor(Color.WHITE);
        g.addView(end);
        root.addView(g);
        setContentView(root);
        CallService.uiUpdate = () -> runOnUiThread(this::refresh);
        refresh();
    }

    private void refresh() {
        Call c = CallService.current;
        if (c == null) { state.setText("Call ended"); number.postDelayed(this::finish, 800); return; }
        android.net.Uri h = c.getDetails().getHandle();
        number.setText(h != null ? h.getSchemeSpecificPart() : "Unknown");
        String[] names = {"New", "Dialing", "Ringing", "On hold", "Active", "Ended", "Connecting", "Ending", "Select account", "Pulling", "Audio processing", "Simulated ringing"};
        int s = c.getDetails().getState();
        state.setText(s >= 0 && s < names.length ? names[s] : "State " + s);
        route.setText("🎙 " + CallService.routeStatus);
    }

    @Override protected void onDestroy() { CallService.uiUpdate = null; super.onDestroy(); }

    private TextView text(int sp) { TextView t = new TextView(this); t.setTextSize(sp); t.setGravity(Gravity.CENTER); t.setPadding(0, 12, 0, 12); return t; }
    private Button btn(String s, android.view.View.OnClickListener l) {
        Button b = new Button(this); b.setText(s); if (l != null) b.setOnClickListener(l);
        GridLayout.LayoutParams p = new GridLayout.LayoutParams(); p.width = 300; p.setMargins(8, 8, 8, 8); b.setLayoutParams(p); return b;
    }
}
