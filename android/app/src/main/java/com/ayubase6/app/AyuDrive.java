package com.ayubase6.app;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.Scope;

import java.util.Collections;

/**
 * Permission to use the person's own Google Drive hidden app folder (scope drive.appdata): the folder only this app can see.
 * The page (src/care/0623-drive-store) does the saving itself with the access token this class gets from Google Play services.
 * Silent when the person allowed it before; otherwise Google's own permission screen is shown (ui = true).
 */
final class AyuDrive {
    private AyuDrive() { }

    static final int REQ = 7311;
    private static final String SCOPE = "https://www.googleapis.com/auth/drive.appdata";
    interface Done { void done(String token, String error); }
    private static Done pending;

    private static AuthorizationRequest request() {
        return AuthorizationRequest.builder().setRequestedScopes(Collections.singletonList(new Scope(SCOPE))).build();
    }

    static void token(final Context ctx, final Activity act, final boolean ui, final Done cb) {
        try {
            final Context c = act != null ? act : ctx;
            Identity.getAuthorizationClient(c).authorize(request())
                .addOnSuccessListener(r -> {
                    try {
                        if (r.hasResolution()) {
                            PendingIntent pi = r.getPendingIntent();
                            if (!ui || act == null || pi == null) { cb.done(null, "consent"); return; }
                            pending = cb;
                            act.startIntentSenderForResult(pi.getIntentSender(), REQ, null, 0, 0, 0);
                        } else {
                            String t = r.getAccessToken();
                            cb.done(t, t == null ? "consent" : null);
                        }
                    } catch (Exception e) { pending = null; cb.done(null, "consent"); }
                })
                .addOnFailureListener(e -> cb.done(null, "consent"));
        } catch (Exception e) { cb.done(null, "consent"); }
    }

    /** Called by MainActivity for every activity result; true when it was ours. */
    static boolean onResult(Context ctx, int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ) return false;
        Done cb = pending; pending = null;
        if (cb == null) return true;
        if (resultCode != Activity.RESULT_OK || data == null) { cb.done(null, "cancelled"); return true; }
        try {
            AuthorizationResult r = Identity.getAuthorizationClient(ctx).getAuthorizationResultFromIntent(data);
            String t = r.getAccessToken();
            cb.done(t, t == null ? "consent" : null);
        } catch (Exception e) { cb.done(null, "consent"); }
        return true;
    }
}
