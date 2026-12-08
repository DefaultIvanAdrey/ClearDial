package com.cleardial.app;

import android.Manifest;
import android.app.Activity;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.net.Uri;
import android.os.Bundle;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import android.text.InputType;
import android.view.Gravity;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    private EditText number;
    private Spinner simSpinner, micSpinner;
    private TextView micStatus, meters;
    private Button labBtn;
    private MicManager mics;
    private final VoiceEngine engine = new VoiceEngine();
    private List<AudioDeviceInfo> inputs = new ArrayList<>();
    private List<PhoneAccountHandle> sims = new ArrayList<>();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        mics = new MicManager(this);
        ScrollView sv = new ScrollView(this);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setPadding(40, 60, 40, 60);
        sv.addView(root);

        root.addView(header("ClearDial"));
        Button role = new Button(this); role.setText("Set as default phone app");
        role.setOnClickListener(v -> requestDialerRole()); root.addView(role);

        // --- Dialer ---
        number = new EditText(this); number.setInputType(InputType.TYPE_CLASS_PHONE); number.setTextSize(28);
        number.setGravity(Gravity.CENTER); number.setHint("Enter number");
        if (getIntent() != null && getIntent().getData() != null) number.setText(getIntent().getData().getSchemeSpecificPart());
        root.addView(number);
        GridLayout pad = new GridLayout(this); pad.setColumnCount(3);
        for (String k : new String[]{"1","2","3","4","5","6","7","8","9","*","0","#"}) {
            Button kb = new Button(this); kb.setText(k); kb.setTextSize(22);
            kb.setOnClickListener(v -> number.append(k));
            GridLayout.LayoutParams p = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            p.width = 0; kb.setLayoutParams(p); pad.addView(kb);
        }
        root.addView(pad);
        root.addView(label("SIM"));
        simSpinner = new Spinner(this); root.addView(simSpinner);
        LinearLayout row = new LinearLayout(this);
        Button del = new Button(this); del.setText("⌫"); del.setOnClickListener(v -> {
            String s = number.getText().toString(); if (!s.isEmpty()) number.setText(s.substring(0, s.length() - 1)); });
        Button call = new Button(this); call.setText("📞 Call"); call.setOnClickListener(v -> placeCall());
        row.addView(call, new LinearLayout.LayoutParams(0, -2, 3)); row.addView(del, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(row);

        // --- Microphone ---
        root.addView(header("Microphone"));
        micSpinner = new Spinner(this); root.addView(micSpinner);
        Switch autoUsb = new Switch(this); autoUsb.setText("Auto-switch to USB mic when plugged in");
        autoUsb.setChecked(mics.isAutoUsb()); autoUsb.setOnCheckedChangeListener((x, on) -> mics.setAutoUsb(on));
        root.addView(autoUsb);
        micStatus = label(""); root.addView(micStatus);
        micSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> p, android.view.View v, int i, long id) {
                if (i < inputs.size()) mics.setPreferredType(inputs.get(i).getType());
                if (CallService.instance != null) CallService.instance.applyRouting();
            }
            public void onNothingSelected(AdapterView<?> p) { }
        });

        // --- Voice Lab (noise cancellation + enhancement) ---
        root.addView(header("Voice Lab – Noise Cancellation"));
        root.addView(label("Noise reduction strength"));
        SeekBar strength = new SeekBar(this); strength.setMax(100); strength.setProgress(80);
        strength.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) { engine.strength = p / 100f; }
            public void onStartTrackingTouch(SeekBar s) { } public void onStopTrackingTouch(SeekBar s) { } });
        root.addView(strength);
        Switch enh = new Switch(this); enh.setText("Voice enhancement (EQ + compressor)"); enh.setChecked(true);
        enh.setOnCheckedChangeListener((x, on) -> engine.enhance = on); root.addView(enh);
        labBtn = new Button(this); labBtn.setText("Start live mic test (use headphones)");
        labBtn.setOnClickListener(v -> toggleLab()); root.addView(labBtn);
        meters = label("—"); meters.setTypeface(android.graphics.Typeface.MONOSPACE); root.addView(meters);

        setContentView(sv);
        askPermissions();
    }

    @Override protected void onStart() {
        super.onStart();
        mics.start(this::onInputs);
        loadSims();
    }
    @Override protected void onStop() { mics.stop(); engine.stop(); labBtn.setText("Start live mic test (use headphones)"); super.onStop(); }

    private void onInputs(List<AudioDeviceInfo> list) {
        inputs = list;
        List<String> names = new ArrayList<>(); int sel = 0;
        AudioDeviceInfo pref = mics.resolvePreferredInput();
        for (int i = 0; i < list.size(); i++) {
            names.add(MicManager.label(list.get(i)));
            if (pref != null && list.get(i).getId() == pref.getId()) sel = i;
        }
        micSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
        micSpinner.setSelection(sel, false);
        AudioDeviceInfo usb = mics.firstUsb();
        micStatus.setText(usb != null ? "✅ USB mic detected: " + MicManager.label(usb) : "No USB mic connected");
        if (CallService.instance != null && CallService.current != null) CallService.instance.applyRouting();
    }

    private void loadSims() {
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return;
        TelecomManager tm = getSystemService(TelecomManager.class);
        sims = tm.getCallCapablePhoneAccounts();
        List<String> names = new ArrayList<>();
        names.add("Default SIM");
        for (PhoneAccountHandle h : sims) names.add(String.valueOf(tm.getPhoneAccount(h).getLabel()));
        simSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
    }

    private void placeCall() {
        String n = number.getText().toString().trim();
        if (n.isEmpty()) return;
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) { askPermissions(); return; }
        engine.stop();
        Bundle extras = new Bundle();
        int i = simSpinner.getSelectedItemPosition();
        if (i > 0 && i - 1 < sims.size()) extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, sims.get(i - 1));
        getSystemService(TelecomManager.class).placeCall(Uri.fromParts("tel", n, null), extras);
    }

    private void toggleLab() {
        if (engine.isRunning()) { engine.stop(); labBtn.setText("Start live mic test (use headphones)"); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { askPermissions(); return; }
        int i = micSpinner.getSelectedItemPosition();
        AudioDeviceInfo dev = i >= 0 && i < inputs.size() ? inputs.get(i) : null;
        engine.start(dev, (in, out, noise) -> runOnUiThread(() -> meters.setText(String.format(
                "Input  %6.1f dB %s\nOutput %6.1f dB %s\nNoise floor %6.1f dB", in, bar(in), out, bar(out), noise))));
        labBtn.setText("Stop mic test");
    }
    private static String bar(float db) { int n = (int) Math.max(0, Math.min(20, (db + 70) / 3.5)); return "█".repeat(n); }

    private void requestDialerRole() {
        RoleManager rm = getSystemService(RoleManager.class);
        if (rm.isRoleHeld(RoleManager.ROLE_DIALER)) { Toast.makeText(this, "Already default", Toast.LENGTH_SHORT).show(); return; }
        startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_DIALER), 7);
    }
    private void askPermissions() {
        requestPermissions(new String[]{Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.RECORD_AUDIO}, 1);
    }
    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) { super.onRequestPermissionsResult(r, p, g); loadSims(); }

    private TextView header(String s) { TextView t = new TextView(this); t.setText(s); t.setTextSize(22); t.setPadding(0, 36, 0, 12);
        t.setTypeface(null, android.graphics.Typeface.BOLD); return t; }
    private TextView label(String s) { TextView t = new TextView(this); t.setText(s); t.setPadding(0, 8, 0, 8); return t; }
}
