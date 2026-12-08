package com.cleardial.app;

import android.content.Intent;
import android.os.OutcomeReceiver;
import android.telecom.Call;
import android.telecom.CallEndpoint;
import android.telecom.CallEndpointException;
import android.telecom.InCallService;
import java.util.List;
import java.util.concurrent.Executors;

/** Bound by Telecom when ClearDial is the default phone app. Owns SIM call control + routing. */
public class CallService extends InCallService {
    static CallService instance;
    static Call current;
    static String routeStatus = "";
    static Runnable uiUpdate;
    private MicManager mics;
    private List<CallEndpoint> endpoints;
s
// Build and post the notification with a high-importance channel

    @Override public void onCreate() { super.onCreate(); instance = this; mics = new MicManager(this); }
    @Override public void onDestroy() { instance = null; super.onDestroy(); }

    private final Call.Callback cb = new Call.Callback() {
        @Override public void onStateChanged(Call call, int state) {
            if (state == Call.STATE_ACTIVE) applyRouting();
            notifyUi();
        }
        
    };

    @Override public void onCallAdded(Call call) {
        current = call;
        call.registerCallback(cb);
        startActivity(new Intent(this, InCallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        applyRouting();
    }

    @Override public void onCallRemoved(Call call) {
        call.unregisterCallback(cb);
        if (current == call) current = null;
        notifyUi();
    }

    @Override public void onAvailableCallEndpointsChanged(List<CallEndpoint> list) {
        endpoints = list;            // fires when a USB headset/mic is plugged/unplugged mid-call
        applyRouting();
    }

    /** Route call audio to preferred (USB) device, via Telecom endpoint first, AudioManager fallback. */
    void applyRouting() {
        AndroidAudioPick: {
            if (mics.resolvePreferredInput() != null && MicManager.isUsb(mics.resolvePreferredInput()) && endpoints != null) {
                for (CallEndpoint ep : endpoints) {
                    if (ep.getEndpointType() == CallEndpoint.TYPE_WIRED_HEADSET) {   // USB headsets surface as wired
                        requestCallEndpointChange(ep, Executors.newSingleThreadExecutor(),
                                new OutcomeReceiver<Void, CallEndpointException>() {
                                    @Override public void onResult(Void r) { }
                                    @Override public void onError(CallEndpointException e) { }
                                });
                        break AndroidAudioPick;
                    }
                }
            }
        }
        routeStatus = mics.applyToCall();
        notifyUi();
    }

    void speaker(boolean on) {
        if (endpoints == null) return;
        for (CallEndpoint ep : endpoints)
            if (ep.getEndpointType() == (on ? CallEndpoint.TYPE_SPEAKER : CallEndpoint.TYPE_EARPIECE)) {
                requestCallEndpointChange(ep, getMainExecutor(), new OutcomeReceiver<Void, CallEndpointException>() {
                    @Override public void onResult(Void r) { } @Override public void onError(CallEndpointException e) { } });
                return;
            }
    }

    static void notifyUi() { if (uiUpdate != null) uiUpdate.run(); }
}
