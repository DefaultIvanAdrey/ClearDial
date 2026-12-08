package com.cleardial.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;

/** Detects input devices (incl. USB mics) and applies the user's choice to calls. */
public class MicManager {
    public interface Listener { void onDevicesChanged(List<AudioDeviceInfo> inputs); }
    private static final String PREFS = "cleardial", KEY_MIC = "preferred_mic_type", KEY_AUTO_USB = "auto_usb";
    private final AudioManager am;
    private final SharedPreferences prefs;
    private Listener listener;

    private final AudioDeviceCallback cb = new AudioDeviceCallback() {
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added) { changed(); }
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) { changed(); }
    };

    public MicManager(Context c) {
        am = c.getSystemService(AudioManager.class);
        prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isUsb(AudioDeviceInfo d) {
        int t = d.getType();
        return t == AudioDeviceInfo.TYPE_USB_DEVICE || t == AudioDeviceInfo.TYPE_USB_HEADSET
                || t == AudioDeviceInfo.TYPE_USB_ACCESSORY;
    }

    public static String label(AudioDeviceInfo d) {
        String kind;
        switch (d.getType()) {
            case AudioDeviceInfo.TYPE_BUILTIN_MIC: kind = "Phone mic"; break;
            case AudioDeviceInfo.TYPE_USB_DEVICE: kind = "USB mic"; break;
            case AudioDeviceInfo.TYPE_USB_HEADSET: kind = "USB headset"; break;
            case AudioDeviceInfo.TYPE_USB_ACCESSORY: kind = "USB accessory"; break;
            case AudioDeviceInfo.TYPE_WIRED_HEADSET: kind = "Wired headset"; break;
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO: kind = "Bluetooth headset"; break;
            case AudioDeviceInfo.TYPE_BLE_HEADSET: kind = "Bluetooth LE headset"; break;
            default: kind = "Input (type " + d.getType() + ")";
        }
        String name = String.valueOf(d.getProductName());
        return kind + (isUsb(d) || name.length() > 0 ? " – " + name : "");
    }

    // AudioDeviceInfo.TYPE_ECHO_REFERENCE is @SystemApi (not in the public SDK).
    // Value 31 (0x1F) is stable across Android 14/15; the app only ships to 15+.
    private static final int TYPE_ECHO_REFERENCE_COMPAT = 31;

    public List<AudioDeviceInfo> inputs() {
        List<AudioDeviceInfo> out = new ArrayList<>();
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
            // Skip internal pseudo-devices (telephony rx, FM tuner, echo ref, etc.)
            int t = d.getType();
            if (t == AudioDeviceInfo.TYPE_TELEPHONY || t == AudioDeviceInfo.TYPE_FM_TUNER
                    || t == AudioDeviceInfo.TYPE_REMOTE_SUBMIX || t == TYPE_ECHO_REFERENCE_COMPAT) continue;
            out.add(d);
        }
        return out;
    }

    public AudioDeviceInfo firstUsb() {
        for (AudioDeviceInfo d : inputs()) if (isUsb(d)) return d;
        return null;
    }

    public void start(Listener l) {
        listener = l;
        am.registerAudioDeviceCallback(cb, new Handler(Looper.getMainLooper()));
        changed();
    }
    public void stop() { am.unregisterAudioDeviceCallback(cb); listener = null; }
    private void changed() { if (listener != null) listener.onDevicesChanged(inputs()); }

    public void setPreferredType(int type) { prefs.edit().putInt(KEY_MIC, type).apply(); }
    public int getPreferredType() { return prefs.getInt(KEY_MIC, AudioDeviceInfo.TYPE_BUILTIN_MIC); }
    public void setAutoUsb(boolean on) { prefs.edit().putBoolean(KEY_AUTO_USB, on).apply(); }
    public boolean isAutoUsb() { return prefs.getBoolean(KEY_AUTO_USB, true); }

    /** The input device that should be used right now (USB wins if auto-USB is on). */
    public AudioDeviceInfo resolvePreferredInput() {
        if (isAutoUsb()) { AudioDeviceInfo u = firstUsb(); if (u != null) return u; }
        for (AudioDeviceInfo d : inputs()) if (d.getType() == getPreferredType()) return d;
        return null;
    }

    /**
     * Route the active call's audio to the preferred device. Android routes voice calls by
     * "communication device"; a USB headset/mic must appear in that list to carry the SIM uplink.
     * Returns a human-readable result.
     */
    public String applyToCall() {
        AudioDeviceInfo want = resolvePreferredInput();
        if (want == null) return "Using system default mic";
        for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) {
            boolean match = d.getType() == want.getType()
                    || (isUsb(want) && isUsb(d));
            if (match) {
                boolean ok = am.setCommunicationDevice(d);
                return ok ? "Call audio → " + label(d) : "System refused route to " + label(d);
            }
        }
        if (want.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC) { am.clearCommunicationDevice(); return "Call audio → Phone mic"; }
        return label(want) + " not supported for SIM calls on this phone (OEM limitation)";
    }
}
