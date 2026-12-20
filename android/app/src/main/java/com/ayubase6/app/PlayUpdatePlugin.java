package com.ayubase6.app;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.google.android.play.core.appupdate.AppUpdateInfo;
import com.google.android.play.core.appupdate.AppUpdateManager;
import com.google.android.play.core.appupdate.AppUpdateManagerFactory;
import com.google.android.play.core.appupdate.AppUpdateOptions;
import com.google.android.play.core.install.InstallState;
import com.google.android.play.core.install.InstallStateUpdatedListener;
import com.google.android.play.core.install.model.AppUpdateType;
import com.google.android.play.core.install.model.InstallStatus;
import com.google.android.play.core.install.model.UpdateAvailability;

/**
 * Google Play in-app update (flexible): the app asks Google Play whether a newer version exists, the person taps Update,
 * Google Play downloads it in the background while the app keeps running, and the person taps Restart to finish.
 * It works only on a copy installed from Google Play (Internal testing included); anywhere else check() says "not available".
 * Nothing here talks to Firebase or to the website.
 */
@CapacitorPlugin(name = "AyuPlayUpdate")
public class PlayUpdatePlugin extends Plugin {
    private AppUpdateManager mgr;
    private InstallStateUpdatedListener listener;

    private AppUpdateManager m() {
        if (mgr == null) mgr = AppUpdateManagerFactory.create(getContext());
        return mgr;
    }

    private void emit(String status, int pct) {
        JSObject o = new JSObject();
        o.put("status", status);
        o.put("pct", pct);
        notifyListeners("playUpdate", o);
    }

    private void listen() {
        if (listener != null) return;
        listener = new InstallStateUpdatedListener() {
            @Override
            public void onStateUpdate(InstallState s) {
                int st = s.installStatus();
                if (st == InstallStatus.DOWNLOADING || st == InstallStatus.PENDING) {
                    long total = s.totalBytesToDownload();
                    int pct = total > 0 ? (int) Math.max(0, Math.min(100, (s.bytesDownloaded() * 100L) / total)) : 0;
                    emit("downloading", pct);
                } else if (st == InstallStatus.DOWNLOADED) {
                    emit("downloaded", 100);
                } else if (st == InstallStatus.FAILED) {
                    emit("failed", 0);
                    stopListening();
                } else if (st == InstallStatus.CANCELED) {
                    emit("canceled", 0);
                    stopListening();
                } else if (st == InstallStatus.INSTALLED) {
                    stopListening();
                }
            }
        };
        try { m().registerListener(listener); } catch (Throwable ignored) {}
    }

    private void stopListening() {
        try { if (listener != null) m().unregisterListener(listener); } catch (Throwable ignored) {}
        listener = null;
    }

    /** Is a newer version on Google Play? Also tells whether one is already downloading or ready to restart. */
    @PluginMethod
    public void check(final PluginCall call) {
        try {
            m().getAppUpdateInfo().addOnSuccessListener(new com.google.android.gms.tasks.OnSuccessListener<AppUpdateInfo>() {
                @Override
                public void onSuccess(AppUpdateInfo info) {
                    JSObject o = new JSObject();
                    int ins = info.installStatus();
                    boolean downloaded = ins == InstallStatus.DOWNLOADED;
                    boolean downloading = ins == InstallStatus.DOWNLOADING || ins == InstallStatus.PENDING;
                    boolean avail = info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE
                            && info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE);
                    o.put("ok", true);
                    o.put("ua", info.updateAvailability());   // what Google Play said (1 = nothing newer, 2 = update available) - shown to admins
                    o.put("flex", info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE));
                    o.put("available", avail);
                    o.put("code", info.availableVersionCode());
                    o.put("downloaded", downloaded);
                    o.put("downloading", downloading);
                    if (downloading || downloaded) listen();
                    call.resolve(o);
                }
            }).addOnFailureListener(new com.google.android.gms.tasks.OnFailureListener() {
                @Override
                public void onFailure(Exception e) {
                    JSObject o = new JSObject();
                    o.put("ok", false);   // not installed from Google Play, or Google Play is not reachable
                    o.put("err", String.valueOf(e.getMessage()).replaceAll("[^A-Za-z0-9 ._:()-]", "").trim());
                    o.put("available", false);
                    call.resolve(o);
                }
            });
        } catch (Throwable t) {
            JSObject o = new JSObject();
            o.put("ok", false);
            o.put("available", false);
            call.resolve(o);
        }
    }

    /** Update was tapped: Google Play downloads the new version in the background (flexible update). */
    @PluginMethod
    public void start(final PluginCall call) {
        try {
            m().getAppUpdateInfo().addOnSuccessListener(new com.google.android.gms.tasks.OnSuccessListener<AppUpdateInfo>() {
                @Override
                public void onSuccess(AppUpdateInfo info) {
                    try {
                        if (info.installStatus() == InstallStatus.DOWNLOADED) { emit("downloaded", 100); call.resolve(); return; }
                        if (info.updateAvailability() != UpdateAvailability.UPDATE_AVAILABLE
                                || !info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)) { call.reject("none"); return; }
                        listen();
                        getActivity().runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    m().startUpdateFlow(info, getActivity(), AppUpdateOptions.newBuilder(AppUpdateType.FLEXIBLE).build())
                                        .addOnSuccessListener(new com.google.android.gms.tasks.OnSuccessListener<Integer>() {
                                            @Override
                                            public void onSuccess(Integer code) {
                                                // RESULT_OK (-1): Google Play started the download; anything else: the person said no
                                                if (code != null && code == android.app.Activity.RESULT_OK) { emit("downloading", 0); call.resolve(); }
                                                else { stopListening(); call.reject("declined"); }
                                            }
                                        })
                                        .addOnFailureListener(new com.google.android.gms.tasks.OnFailureListener() {
                                            @Override
                                            public void onFailure(Exception e) { stopListening(); call.reject("failed"); }
                                        });
                                } catch (Throwable t) { call.reject("failed"); }
                            }
                        });
                    } catch (Throwable t) { call.reject("failed"); }
                }
            }).addOnFailureListener(new com.google.android.gms.tasks.OnFailureListener() {
                @Override
                public void onFailure(Exception e) { call.reject("failed"); }
            });
        } catch (Throwable t) { call.reject("failed"); }
    }

    /** Restart was tapped: the downloaded version is installed and the app opens again. */
    @PluginMethod
    public void complete(PluginCall call) {
        try { m().completeUpdate(); call.resolve(); } catch (Throwable t) { call.reject("failed"); }
    }

    @Override
    protected void handleOnDestroy() {
        stopListening();
        super.handleOnDestroy();
    }
}
