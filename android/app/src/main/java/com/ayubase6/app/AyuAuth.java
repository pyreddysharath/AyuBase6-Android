package com.ayubase6.app;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.CancellationSignal;

import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialException;

import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.AggregateSource;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.FirebaseApp;
import com.google.firebase.Timestamp;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.GoogleAuthProvider;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldPath;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.Source;
import com.google.firebase.firestore.Transaction;
import com.google.firebase.firestore.WriteBatch;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * Real Google sign-in (Firebase Authentication) and the plan record in Firestore.
 *   trials/{uid}        written once, with the server's own clock: { email, name, start }
 *   grants/{email}      written by the owner in the Firebase console: { plan, start, expiry, admin }  (no expiry = lifetime; admin true = admin tools)
 * Everything here is optional: without google-services.json (no Firebase in the build) available() is false and the page
 * keeps its simulated sign-in. The last answer is kept on the phone, so the plan still shows offline.
 */
final class AyuAuth {
    private AyuAuth() { }

    interface Result { void done(JSONObject state, String error); }

    private static final String PREFS = "ayu_auth";

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static boolean available(Context c) {
        try {
            if (FirebaseApp.getApps(c).isEmpty()) FirebaseApp.initializeApp(c);
            return !FirebaseApp.getApps(c).isEmpty() && webClientId(c) != null;
        } catch (Throwable t) { return false; }
    }

    private static String webClientId(Context c) {
        try {
            int id = c.getResources().getIdentifier("default_web_client_id", "string", c.getPackageName());
            return id == 0 ? null : c.getString(id);
        } catch (Throwable t) { return null; }
    }

    /** The state the page shows: who is signed in, the trial start and a gift, if any. */
    private static JSONObject base(boolean signed) {
        JSONObject o = new JSONObject();
        try { o.put("available", true); o.put("signed", signed); } catch (Exception ignored) { }
        return o;
    }

    /** The answer kept from the last time Firebase was reachable (offline start). */
    static JSONObject cached(Context c) {
        try {
            String s = prefs(c).getString("state", null);
            if (s != null) { JSONObject o = new JSONObject(s); o.put("offline", true); return o; }
        } catch (Throwable ignored) { }
        JSONObject o = base(false);
        return o;
    }

    private static void remember(Context c, JSONObject o) { try { prefs(c).edit().putString("state", o.toString()).apply(); } catch (Throwable ignored) { } }

    static void signIn(final Activity a, final Result cb) {
        final Context c = a.getApplicationContext();
        if (!available(c)) { cb.done(null, "unavailable"); return; }
        try {
            GetSignInWithGoogleOption opt = new GetSignInWithGoogleOption.Builder(webClientId(c)).build();
            GetCredentialRequest req = new GetCredentialRequest.Builder().addCredentialOption(opt).build();
            Executor ex = androidx.core.content.ContextCompat.getMainExecutor(a);
            CredentialManager.create(a).getCredentialAsync(a, req, new CancellationSignal(), ex,
                new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                    @Override public void onResult(GetCredentialResponse r) {
                        try {
                            Credential cred = r.getCredential();
                            if (cred instanceof CustomCredential && GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(cred.getType())) {
                                String idToken = GoogleIdTokenCredential.createFrom(cred.getData()).getIdToken();
                                AuthCredential ac = GoogleAuthProvider.getCredential(idToken, null);
                                FirebaseAuth.getInstance().signInWithCredential(ac).addOnCompleteListener(task -> {
                                    if (task.isSuccessful()) refresh(c, cb); else cb.done(null, "signin");
                                });
                            } else cb.done(null, "signin");
                        } catch (Throwable t) { cb.done(null, "signin"); }
                    }
                    @Override public void onError(GetCredentialException e) {
                        cb.done(null, e instanceof GetCredentialCancellationException ? "cancelled" : "signin");
                    }
                });
        } catch (Throwable t) { cb.done(null, "signin"); }
    }

    static void signOut(Context c, Result cb) {
        try { if (available(c)) FirebaseAuth.getInstance().signOut(); } catch (Throwable ignored) { }
        try { prefs(c).edit().remove("state").apply(); } catch (Throwable ignored) { }
        cb.done(base(false), null);
    }

    /** Reads the account, makes the trial record if this account has none, and looks for a gift. */
    static void refresh(final Context c, final Result cb) {
        try {
            if (!available(c)) { cb.done(null, "unavailable"); return; }
            final FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
            if (u == null) { JSONObject o = base(false); remember(c, o); cb.done(o, null); return; }
            final FirebaseFirestore db = FirebaseFirestore.getInstance();
            final String email = u.getEmail() == null ? "" : u.getEmail().toLowerCase(Locale.ROOT);
            final DocumentReference tref = db.collection("trials").document(u.getUid());
            // the gift rows are read at the same time as the trial record (they only need the email), so sign-in does not wait for them one after another
            final Task<DocumentSnapshot> g1 = email.isEmpty() ? null : db.collection("grants").document(email).get();
            final Task<DocumentSnapshot> g2 = email.isEmpty() ? null : db.collection("Grants").document(email).get();
            tref.get().addOnCompleteListener(t1 -> {
                if (!t1.isSuccessful()) { cb.done(cached(c), null); return; }
                DocumentSnapshot ts = t1.getResult();
                if (ts != null && ts.exists()) { gift(c, u, email, ts, db, g1, g2, cb); return; }
                // No trial record. If an admin deleted it, a "removed" note is left: the person is signed out once (the note is removed), and the next sign-in starts a new trial.
                // (If the note cannot be read, for example the rules are not published yet, this goes on as for a new account.)
                db.collection("removed").document(u.getUid()).get().addOnCompleteListener(tn -> {
                    if (tn.isSuccessful() && tn.getResult() != null && tn.getResult().exists()) {
                        db.collection("removed").document(u.getUid()).delete().addOnCompleteListener(td -> {
                            try { FirebaseAuth.getInstance().signOut(); } catch (Throwable ignored) { }
                            try { prefs(c).edit().remove("state").apply(); } catch (Throwable ignored) { }
                            JSONObject o = base(false);
                            try { o.put("removed", true); } catch (Exception ignored) { }
                            cb.done(o, null);
                        });
                        return;
                    }
                // This account has no trial record. If this email deleted an account before, its trial start was kept: use that date, so deleting does not give a new trial.
                // (If the kept record cannot be read, for example the rules are not published yet, a new trial starts as before.)
                db.collection("trialsKept").document(email).get().addOnCompleteListener(tk -> {
                    Timestamp kept = null;
                    try { if (tk.isSuccessful() && tk.getResult() != null && tk.getResult().exists()) kept = tk.getResult().getTimestamp("start"); } catch (Throwable ignored) { }
                    Map<String, Object> m = new HashMap<>();
                    m.put("email", email);
                    String nm = u.getDisplayName() == null ? "" : u.getDisplayName();
                    m.put("name", nm);
                    m.put("nameLower", nm.toLowerCase(Locale.ROOT));   // for the admin's name search
                    m.put("endAt", new Timestamp(new java.util.Date((kept != null ? kept.toDate().getTime() : System.currentTimeMillis()) + 30L * 86400000L)));   // the trial's end date, for the admin's date search (the app itself works the end out from "start")
                    m.put("start", kept != null ? kept : FieldValue.serverTimestamp());
                    tref.set(m).addOnCompleteListener(t2 -> {
                        if (!t2.isSuccessful()) { cb.done(cached(c), null); return; }
                        // the record was just written, so the phone already holds it: read it from there (no second trip to the server)
                        tref.get(Source.CACHE).addOnCompleteListener(t3 -> {
                            if (t3.isSuccessful() && t3.getResult() != null && t3.getResult().exists()) { gift(c, u, email, t3.getResult(), db, g1, g2, cb); return; }
                            tref.get().addOnCompleteListener(t4 -> {
                                if (!t4.isSuccessful()) { cb.done(cached(c), null); return; }
                                gift(c, u, email, t4.getResult(), db, g1, g2, cb);
                            });
                        });
                    });
                });
                });
            });
        } catch (Throwable t) { cb.done(cached(c), null); }
    }

    private static void gift(final Context c, final FirebaseUser u, final String email, final DocumentSnapshot trial, FirebaseFirestore db, final Task<DocumentSnapshot> g1, final Task<DocumentSnapshot> g2, final Result cb) {
        final JSONObject o = base(true);
        try {
            o.put("name", u.getDisplayName() == null ? "" : u.getDisplayName());
            o.put("email", email);
            o.put("photo", u.getPhotoUrl() == null ? "" : u.getPhotoUrl().toString());
            Timestamp st = trial == null ? null : trial.getTimestamp("start", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE);
            o.put("trialStart", st == null ? System.currentTimeMillis() : st.toDate().getTime());
            Timestamp ex = trial == null ? null : trial.getTimestamp("extendedTo", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE);   // an admin extended this trial
            if (ex != null) o.put("trialEnd", ex.toDate().getTime());
            if (trial != null && Boolean.TRUE.equals(trial.getBoolean("blocked"))) o.put("blocked", true);   // an admin deactivated this account: the page shows the locked card
        } catch (Exception ignored) { }
        if (email.isEmpty()) { remember(c, o); cb.done(o, null); return; }
        // The gift row may sit in "grants" or "Grants" (capitals do not matter for the collection name; the document id stays the lower-case email).
        g1.addOnCompleteListener(t -> {
            if (t.isSuccessful() && t.getResult() != null && t.getResult().exists()) { giftDone(c, o, t, cb); return; }
            g2.addOnCompleteListener(t2 -> {
                if (t2.isSuccessful() && t2.getResult() != null && t2.getResult().exists()) giftDone(c, o, t2, cb);
                else giftDone(c, o, t, cb);   // neither has it (or the second could not be read): the first answer decides
            });
        });
    }

    private static void giftDone(final Context c, final JSONObject o, final Task<DocumentSnapshot> t, final Result cb) {
        {

            try {
                if (t.isSuccessful() && t.getResult() != null && t.getResult().exists()) {
                    DocumentSnapshot g = t.getResult();
                    // admin (optional, true/false): set only in the Firebase console; it lets that person use the admin tools in the app's menu. Cached with the rest of the answer for offline use.
                    Object av = field(g, "admin", "isAdmin");
                    if (av instanceof Boolean ? (Boolean) av : (av instanceof String && ((String) av).trim().equalsIgnoreCase("true"))) o.put("admin", true);
                    Timestamp exp = ts(g, "expiryDate", "expiry", "Expiry Date");
                    Timestamp st = ts(g, "startDate", "start", "Start Date");
                    long now = System.currentTimeMillis();
                    // "days" (optional): the row also runs for that many days, counted from startDate, or from the account's trial start when there is no startDate.
                    // When both a date and days are given, the later end wins. Every field is optional; one that is missing or not valid is ignored.
                    long expMs = exp == null ? 0 : exp.toDate().getTime();
                    double days = num(g, "days", "Days");
                    if (days > 0) {
                        long from = st != null ? st.toDate().getTime() : o.optLong("trialStart", now);
                        if (from <= 0) from = now;
                        long daysEnd = from + Math.round(days * 86400000d);
                        if (daysEnd > expMs) expMs = daysEnd;
                    }
                    boolean started = st == null || st.toDate().getTime() <= now;
                    boolean live = expMs == 0 || expMs > now;
                    // plan: premium (full access), trial (a custom trial ending on the expiry date) or guest (back to the guest allowance; "free" still works as guest).
                    // Capitals and spaces do not matter; a missing plan means premium; anything else is ignored.
                    String pl = str(g, "plan", "Plan");
                    pl = pl == null ? "premium" : pl.trim().toLowerCase(Locale.ROOT);
                    boolean known = pl.equals("premium") || pl.equals("trial") || pl.equals("guest") || pl.equals("free");
                    if (started && live && known) {
                        JSONObject gj = new JSONObject();
                        gj.put("plan", pl);
                        gj.put("expiry", expMs);   // 0 = lifetime
                        o.put("grant", gj);
                    }
                }
            } catch (Exception ignored) { }
            if (t.isSuccessful()) remember(c, o);
            cb.done(t.isSuccessful() ? o : cached(c), null);
        }
    }

    // ── The person's app data in their own account: users/{uid}/backup/main (newest) and /prev (the copy before it) ──
    private static DocumentReference cloudDoc(String name) {
        FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
        if (u == null) return null;
        return FirebaseFirestore.getInstance().collection("users").document(u.getUid()).collection("backup").document(name);
    }

    private static JSONObject cloudAnswer(DocumentSnapshot d) {
        JSONObject o = new JSONObject();
        try {
            o.put("ok", true);
            boolean has = d != null && d.exists() && d.getString("data") != null;
            o.put("exists", has);
            if (has) {
                o.put("data", d.getString("data"));
                String enc = d.getString("enc");
                o.put("enc", enc == null ? "raw" : enc);
                Timestamp t = d.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE);
                o.put("updatedAt", t == null ? 0 : t.toDate().getTime());
            }
        } catch (Exception ignored) { }
        return o;
    }

    /** Reads the newest cloud copy straight from the server (never from a stale cache). */
    static void cloudLoad(Context c, final Result cb) {
        try {
            DocumentReference m = available(c) ? cloudDoc("main") : null;
            if (m == null) { cb.done(null, "signin"); return; }
            m.get(Source.SERVER).addOnCompleteListener(t -> {
                if (!t.isSuccessful()) cb.done(null, "offline"); else cb.done(cloudAnswer(t.getResult()), null);
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    /** Saves the data; the old newest copy becomes the previous one. A transaction fails when offline instead of queueing a stale write. */
    static void cloudSave(Context c, final String data, final String enc, final Result cb) {
        try {
            final DocumentReference m = available(c) ? cloudDoc("main") : null;
            final DocumentReference p = available(c) ? cloudDoc("prev") : null;
            if (m == null || p == null) { cb.done(null, "signin"); return; }
            FirebaseFirestore.getInstance().runTransaction((Transaction.Function<Void>) tr -> {
                DocumentSnapshot cur = tr.get(m);
                if (cur.exists() && cur.getData() != null) tr.set(p, cur.getData());
                Map<String, Object> n = new HashMap<>();
                n.put("data", data);
                n.put("enc", enc);
                n.put("updatedAt", FieldValue.serverTimestamp());
                tr.set(m, n);
                return null;
            }).addOnCompleteListener(t -> {
                if (!t.isSuccessful()) { cb.done(null, "offline"); return; }
                m.get(Source.SERVER).addOnCompleteListener(t2 -> {
                    if (!t2.isSuccessful()) cb.done(null, "offline"); else cb.done(cloudAnswer(t2.getResult()), null);
                });
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    /** Deletes both cloud copies. */
    static void cloudDelete(Context c, final Result cb) {
        try {
            final DocumentReference m = available(c) ? cloudDoc("main") : null;
            final DocumentReference p = available(c) ? cloudDoc("prev") : null;
            if (m == null || p == null) { cb.done(null, "signin"); return; }
            final DocumentReference pf = cloudDoc("pref");
            FirebaseFirestore.getInstance().runTransaction((Transaction.Function<Void>) tr -> {
                tr.delete(m); tr.delete(p);
                if (pf != null) { Map<String, Object> o = new HashMap<>(); o.put("on", false); o.put("updatedAt", FieldValue.serverTimestamp()); tr.set(pf, o); }
                return null;
            }).addOnCompleteListener(t -> {
                JSONObject o = new JSONObject();
                try { o.put("ok", t.isSuccessful()); } catch (Exception ignored) { }
                cb.done(t.isSuccessful() ? o : null, t.isSuccessful() ? null : "offline");
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    // ── Delete the account: the cloud copies, the trial record and the sign-in itself. Google is asked again only when Firebase wants a recent sign-in. ──
    private interface Cred { void got(AuthCredential ac, String error); }

    private static void googleCredential(final Activity a, final Cred cb) {
        final Context c = a.getApplicationContext();
        try {
            GetSignInWithGoogleOption opt = new GetSignInWithGoogleOption.Builder(webClientId(c)).build();
            GetCredentialRequest req = new GetCredentialRequest.Builder().addCredentialOption(opt).build();
            Executor ex = androidx.core.content.ContextCompat.getMainExecutor(a);
            CredentialManager.create(a).getCredentialAsync(a, req, new CancellationSignal(), ex,
                new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                    @Override public void onResult(GetCredentialResponse r) {
                        try {
                            Credential cred = r.getCredential();
                            if (cred instanceof CustomCredential && GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(cred.getType())) {
                                String idToken = GoogleIdTokenCredential.createFrom(cred.getData()).getIdToken();
                                cb.got(GoogleAuthProvider.getCredential(idToken, null), null);
                            } else cb.got(null, "signin");
                        } catch (Throwable t) { cb.got(null, "signin"); }
                    }
                    @Override public void onError(GetCredentialException e) {
                        cb.got(null, e instanceof GetCredentialCancellationException ? "cancelled" : "signin");
                    }
                });
        } catch (Throwable t) { cb.got(null, "signin"); }
    }

    private static void removeUser(final Activity a, final FirebaseUser u, final boolean retry, final Result cb) {
        final Context c = a.getApplicationContext();
        u.delete().addOnCompleteListener(t -> {
            if (t.isSuccessful()) {
                try { FirebaseAuth.getInstance().signOut(); } catch (Throwable ignored) { }
                try { prefs(c).edit().remove("state").apply(); } catch (Throwable ignored) { }
                cb.done(base(false), null);
                return;
            }
            Exception e = t.getException();
            if (retry && e instanceof FirebaseAuthRecentLoginRequiredException) {
                a.runOnUiThread(() -> googleCredential(a, (ac, err) -> {
                    if (ac == null) { cb.done(null, err == null ? "signin" : err); return; }
                    u.reauthenticate(ac).addOnCompleteListener(t2 -> {
                        if (!t2.isSuccessful()) cb.done(null, "signin"); else removeUser(a, u, false, cb);
                    });
                }));
            } else cb.done(null, "offline");
        });
    }

    static void deleteAccount(final Activity a, final Result cb) {
        final Context c = a.getApplicationContext();
        try {
            if (!available(c)) { cb.done(null, "unavailable"); return; }
            final FirebaseUser u = FirebaseAuth.getInstance().getCurrentUser();
            if (u == null) { cb.done(null, "signin"); return; }
            FirebaseFirestore db = FirebaseFirestore.getInstance();
            String uid = u.getUid();
            final String email = u.getEmail() == null ? "" : u.getEmail().toLowerCase(Locale.ROOT);
            final DocumentReference tref = db.collection("trials").document(uid);
            // Keep only the email and the trial start date (see firestore.rules, trialsKept), so deleting the account does not give a new free trial.
            tref.get().addOnCompleteListener(t0 -> {
                WriteBatch b = db.batch();
                DocumentReference bk = db.collection("users").document(uid);
                try {
                    Timestamp st = (t0.isSuccessful() && t0.getResult() != null && t0.getResult().exists()) ? t0.getResult().getTimestamp("start") : null;
                    if (st != null && !email.isEmpty()) {
                        Map<String, Object> k = new HashMap<>();
                        k.put("start", st);
                        k.put("deletedAt", FieldValue.serverTimestamp());   // when the account was deleted: shown in Admin > Users > Deleted
                        b.set(db.collection("trialsKept").document(email), k);
                    }
                } catch (Throwable ignored) { }
                b.delete(bk.collection("backup").document("main"));
                b.delete(bk.collection("backup").document("prev"));
                b.delete(bk.collection("backup").document("pref"));
                b.delete(tref);
                b.delete(db.collection("subs").document(uid));
                b.commit().addOnCompleteListener(t -> {
                    if (!t.isSuccessful()) { cb.done(null, "offline"); return; }
                    removeUser(a, u, true, cb);
                });
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    /** The person's answer to "Save your app data to the cloud?" is kept in the account too, so a reinstall does not ask again. */
    static void cloudPrefLoad(Context c, final Result cb) {
        try {
            DocumentReference d = available(c) ? cloudDoc("pref") : null;
            if (d == null) { cb.done(null, "signin"); return; }
            d.get(Source.SERVER).addOnCompleteListener(t -> {
                if (!t.isSuccessful()) { cb.done(null, "offline"); return; }
                JSONObject o = new JSONObject();
                try {
                    DocumentSnapshot r = t.getResult();
                    boolean has = r != null && r.exists() && r.getBoolean("on") != null;
                    o.put("ok", true); o.put("exists", has);
                    if (has) o.put("on", r.getBoolean("on"));
                } catch (Exception ignored) { }
                cb.done(o, null);
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    static void cloudPrefSave(Context c, boolean on, final Result cb) {
        try {
            DocumentReference d = available(c) ? cloudDoc("pref") : null;
            if (d == null) { cb.done(null, "signin"); return; }
            Map<String, Object> m = new HashMap<>();
            m.put("on", on);
            m.put("updatedAt", FieldValue.serverTimestamp());
            d.set(m).addOnCompleteListener(t -> {
                JSONObject o = new JSONObject();
                try { o.put("ok", t.isSuccessful()); } catch (Exception ignored) { }
                cb.done(t.isSuccessful() ? o : null, t.isSuccessful() ? null : "offline");
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }


    // ── Admin only (the Firestore rules decide who may): the grants table, shown and changed from the Admin page ──
    private static String grantErr(Exception e) {
        if (e instanceof FirebaseFirestoreException && ((FirebaseFirestoreException) e).getCode() == FirebaseFirestoreException.Code.PERMISSION_DENIED) return "denied";
        return "offline";
    }

    // Adds one collection's rows to the list (first collection wins when the same person is in both).
    private static void addGrantRows(org.json.JSONArray rows, java.util.Set<String> seen, com.google.firebase.firestore.QuerySnapshot qs) throws Exception {
        for (DocumentSnapshot g : qs.getDocuments()) {
            String id = g.getId();
            if (id.indexOf('@') <= 0 && !id.startsWith("_")) { String em = str(g, "email", "Email"); if (em != null && em.trim().length() > 0) id = em; }
            id = id.trim().toLowerCase(Locale.ROOT);
            if (!seen.add(id)) continue;
            JSONObject r = new JSONObject();
            r.put("email", id);
            String pl = str(g, "plan", "Plan");
            r.put("plan", pl == null ? "premium" : pl.trim().toLowerCase(Locale.ROOT));
            Timestamp st = ts(g, "startDate", "start", "Start Date");
            Timestamp ex = ts(g, "expiryDate", "expiry", "Expiry Date");
            r.put("start", st == null ? 0 : st.toDate().getTime());
            r.put("expiry", ex == null ? 0 : ex.toDate().getTime());
            r.put("days", num(g, "days", "Days"));
            Object av = field(g, "admin", "isAdmin");
            r.put("admin", av instanceof Boolean ? (Boolean) av : (av instanceof String && ((String) av).trim().equalsIgnoreCase("true")));
            if (g.getId().startsWith("_") && g.getData() != null) {
                org.json.JSONArray raw = new org.json.JSONArray();
                for (Map.Entry<String, Object> e : g.getData().entrySet()) {
                    Object v = e.getValue();
                    String sv = v instanceof Timestamp ? ((Timestamp) v).toDate().toString() : String.valueOf(v);
                    org.json.JSONArray f = new org.json.JSONArray(); f.put(e.getKey()); f.put(sv); raw.put(f);
                }
                r.put("raw", raw);
            }
            rows.put(r);
        }
    }

    // The list reads both "grants" and "Grants" (the app's own gift check does the same).
    static void grantsList(Context c, final Result cb) {
        try {
            if (!available(c) || FirebaseAuth.getInstance().getCurrentUser() == null) { cb.done(null, "signin"); return; }
            final FirebaseFirestore db = FirebaseFirestore.getInstance();
            db.collection("grants").get(Source.SERVER).addOnCompleteListener(t1 -> {
                try {
                    db.collection("Grants").get(Source.SERVER).addOnCompleteListener(t2 -> {
                        try {
                            boolean ok1 = t1.isSuccessful() && t1.getResult() != null, ok2 = t2.isSuccessful() && t2.getResult() != null;
                            if (!ok1 && !ok2) { cb.done(null, grantErr(t1.getException())); return; }
                            org.json.JSONArray rows = new org.json.JSONArray();
                            java.util.Set<String> seen = new java.util.HashSet<>();
                            if (ok1) addGrantRows(rows, seen, t1.getResult());
                            if (ok2) addGrantRows(rows, seen, t2.getResult());
                            JSONObject o = new JSONObject();
                            o.put("ok", true);
                            o.put("rows", rows);
                            cb.done(o, null);
                        } catch (Exception e) { cb.done(null, "offline"); }
                    });
                } catch (Exception e) { cb.done(null, "offline"); }
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    static void grantSave(Context c, String email, final String plan, final long start, final long expiry, final double days, final boolean admin, final Result cb) {
        try {
            if (!available(c) || FirebaseAuth.getInstance().getCurrentUser() == null) { cb.done(null, "signin"); return; }
            final String id = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
            if (id.isEmpty()) { cb.done(null, "offline"); return; }
            final DocumentReference ref = FirebaseFirestore.getInstance().collection("grants").document(id);
            ref.get(Source.SERVER).addOnCompleteListener(t -> {
                if (!t.isSuccessful()) { cb.done(null, grantErr(t.getException())); return; }
                Map<String, Object> out = new HashMap<>();
                DocumentSnapshot old = t.getResult();
                if (old != null && old.exists() && old.getData() != null) {
                    // the older spellings of these fields are dropped, so the new values are the ones the app reads
                    for (Map.Entry<String, Object> e : old.getData().entrySet()) {
                        String n = norm(e.getKey());
                        if (n.equals("start") || n.equals("startdate") || n.equals("expiry") || n.equals("expirydate") || n.equals("days") || n.equals("plan") || n.equals("admin") || n.equals("isadmin")) continue;
                        out.put(e.getKey(), e.getValue());
                    }
                }
                out.put("plan", ("trial".equals(plan) || "guest".equals(plan)) ? plan : "premium");
                if (start > 0) out.put("start", new Timestamp(new java.util.Date(start)));
                if (expiry > 0) out.put("expiry", new Timestamp(new java.util.Date(expiry)));
                if (days > 0) out.put("days", days);
                out.put("admin", admin);
                ref.set(out).addOnCompleteListener(t2 -> {
                    JSONObject o = new JSONObject();
                    try { o.put("ok", t2.isSuccessful()); } catch (Exception ignored) { }
                    cb.done(t2.isSuccessful() ? o : null, t2.isSuccessful() ? null : grantErr(t2.getException()));
                });
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    static void grantDelete(Context c, String email, final Result cb) {
        try {
            if (!available(c) || FirebaseAuth.getInstance().getCurrentUser() == null) { cb.done(null, "signin"); return; }
            String id = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
            if (id.isEmpty()) { cb.done(null, "offline"); return; }
            FirebaseFirestore.getInstance().collection("grants").document(id).delete().addOnCompleteListener(t -> {
                JSONObject o = new JSONObject();
                try { o.put("ok", t.isSuccessful()); } catch (Exception ignored) { }
                cb.done(t.isSuccessful() ? o : null, t.isSuccessful() ? null : grantErr(t.getException()));
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    /** A field of the gift row under the first of these names it has (the console fields may be typed in lower case or with capitals and spaces). */
    /** The value of the first of these fields, whatever its capitals, spaces or dashes ("Plan", "expiry date", "Expiry-Date"). */
    private static Object field(DocumentSnapshot g, String... names) {
        Map<String, Object> d = g.getData();
        if (d == null) return null;
        for (String n : names) {
            String k = norm(n);
            for (Map.Entry<String, Object> e : d.entrySet()) { if (e.getValue() != null && norm(e.getKey()).equals(k)) return e.getValue(); }
        }
        return null;
    }
    private static String norm(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", ""); }
    private static Timestamp ts(DocumentSnapshot g, String... names) {
        Object v = field(g, names);
        return v instanceof Timestamp ? (Timestamp) v : null;
    }
    /** A number field (a number, or text such as "60"); 0 when missing or not valid. */
    private static double num(DocumentSnapshot g, String... names) {
        try {
            Object v = field(g, names);
            if (v instanceof Number) { double d = ((Number) v).doubleValue(); if (d > 0 && d < 36500) return d; }
            else if (v instanceof String) { double d = Double.parseDouble(((String) v).trim()); if (d > 0 && d < 36500) return d; }
        } catch (RuntimeException ignored) { }
        return 0;
    }
    private static String str(DocumentSnapshot g, String... names) {
        Object v = field(g, names);
        return (v instanceof String && !((String) v).isEmpty()) ? (String) v : null;
    }

    // ── Admin: counts and searches over the trial and subscriber records (the rules let only an admin read them) ──
    private static final long DAY_MS = 24L * 3600 * 1000;

    /** Totals for the Admin dashboard: trials (all, still running, ending within 7 days) and subscribers. Counts only, so the cost is about one read per 1000 records. */
    static void adminStats(Context c, final Result cb) {
        try {
            if (!available(c) || FirebaseAuth.getInstance().getCurrentUser() == null) { cb.done(null, "signin"); return; }
            final FirebaseFirestore db = FirebaseFirestore.getInstance();
            long now = System.currentTimeMillis();
            Timestamp t30 = new Timestamp(new java.util.Date(now - 30 * DAY_MS)), t23 = new Timestamp(new java.util.Date(now - 23 * DAY_MS));
            final Task<com.google.firebase.firestore.AggregateQuerySnapshot> a = db.collection("trials").count().get(AggregateSource.SERVER);
            final Task<com.google.firebase.firestore.AggregateQuerySnapshot> b = db.collection("trials").whereGreaterThan("start", t30).count().get(AggregateSource.SERVER);
            final Task<com.google.firebase.firestore.AggregateQuerySnapshot> d = db.collection("trials").whereGreaterThan("start", t30).whereLessThanOrEqualTo("start", t23).count().get(AggregateSource.SERVER);
            final Task<com.google.firebase.firestore.AggregateQuerySnapshot> e = db.collection("subs").whereGreaterThan("expiry", new Timestamp(new java.util.Date(now))).count().get(AggregateSource.SERVER);   // Subscribed = an end date still ahead (a record whose end date has passed is not counted, even if its phone never reported the end)
            final Task<QuerySnapshot> x = db.collection("trials").orderBy("extendedTo").limit(1000).get(Source.SERVER);   // the few extended trials: their new end date decides
            final Task<com.google.firebase.firestore.AggregateQuerySnapshot> dl = db.collection("trialsKept").count().get(AggregateSource.SERVER);   // Deleted = the kept records (one per email that deleted its account)
            final Task<QuerySnapshot> sx = db.collection("subs").whereGreaterThan("expiry", new Timestamp(new java.util.Date(now))).whereLessThanOrEqualTo("expiry", new Timestamp(new java.util.Date(now + 7 * DAY_MS))).limit(1000).get(Source.SERVER);
            final Task<com.google.firebase.firestore.AggregateQuerySnapshot> ad = db.collection("grants").whereEqualTo("admin", true).count().get(AggregateSource.SERVER);   // Admin = grants rows with admin: true
            final Task<com.google.firebase.firestore.AggregateQuerySnapshot> bl = db.collection("trials").whereEqualTo("blocked", true).count().get(AggregateSource.SERVER);   // Deactivated = trials an admin blocked
            final long nowF = now;
            Tasks.whenAllComplete(a, b, d, e, x, sx, dl, ad, bl).addOnCompleteListener(t -> {
                try {
                    if (!a.isSuccessful() || !b.isSuccessful() || !d.isSuccessful()) { cb.done(null, grantErr(a.getException() != null ? a.getException() : b.getException())); return; }
                    long running = b.getResult().getCount(), ending = d.getResult().getCount();
                    if (x.isSuccessful() && x.getResult() != null) {
                        for (DocumentSnapshot g : x.getResult().getDocuments()) {
                            long st = ms(g, "start"), to = ms(g, "extendedTo");
                            if (st <= 0 || to <= 0) continue;
                            boolean inBase = st > nowF - 30 * DAY_MS, inEnding = inBase && st <= nowF - 23 * DAY_MS;
                            boolean active = to > nowF, soon = active && to <= nowF + 7 * DAY_MS;
                            if (inBase && !active) running--;
                            if (!inBase && active) running++;
                            if (inEnding) ending--;
                            if (soon) ending++;
                        }
                    }
                    JSONObject o = new JSONObject();
                    o.put("ok", true);
                    o.put("trials", a.getResult().getCount());
                    o.put("running", Math.max(0, running));
                    o.put("ending", Math.max(0, ending));
                    o.put("subs", e.isSuccessful() ? e.getResult().getCount() : 0);
                    long sEnding = 0;
                    if (sx.isSuccessful() && sx.getResult() != null) for (DocumentSnapshot g : sx.getResult().getDocuments()) if ("active".equals(g.getString("status"))) sEnding++;
                    o.put("subsEnding", sEnding);
                    if (dl.isSuccessful()) o.put("deleted", dl.getResult().getCount());
                    if (ad.isSuccessful()) o.put("admins", ad.getResult().getCount());
                    if (bl.isSuccessful()) o.put("blocked", bl.getResult().getCount());
                    o.put("at", System.currentTimeMillis());
                    cb.done(o, null);
                } catch (Exception ex) { cb.done(null, "offline"); }
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    private static long ms(DocumentSnapshot g, String f) {
        try { Timestamp t = g.getTimestamp(f, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE); return t == null ? 0 : t.toDate().getTime(); } catch (Throwable x) { return 0; }
    }

    /** Trials whose email or name starts with the typed text (at most 50 of each). */
    static void trialsFind(Context c, String q, final Result cb) {
        try {
            if (!available(c) || FirebaseAuth.getInstance().getCurrentUser() == null) { cb.done(null, "signin"); return; }
            final String k = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
            if (k.isEmpty()) { JSONObject o = new JSONObject(); o.put("ok", true); o.put("rows", new org.json.JSONArray()); cb.done(o, null); return; }
            final FirebaseFirestore db = FirebaseFirestore.getInstance();
            final Task<QuerySnapshot> a = db.collection("trials").orderBy("email").startAt(k).endAt(k + "\uf8ff").limit(50).get(Source.SERVER);
            final Task<QuerySnapshot> b = db.collection("trials").orderBy("nameLower").startAt(k).endAt(k + "\uf8ff").limit(50).get(Source.SERVER);
            Tasks.whenAllComplete(a, b).addOnCompleteListener(t -> {
                try {
                    if (!a.isSuccessful() || a.getResult() == null) { cb.done(null, grantErr(a.getException())); return; }
                    java.util.Set<String> seen = new java.util.HashSet<>();
                    org.json.JSONArray rows = new org.json.JSONArray();
                    for (DocumentSnapshot g : a.getResult().getDocuments()) { if (seen.add(g.getId())) rows.put(trialRow(g)); }
                    if (b.isSuccessful() && b.getResult() != null) {   // the name search is a bonus: if it fails, the email results still show
                        for (DocumentSnapshot g : b.getResult().getDocuments()) { if (seen.add(g.getId())) rows.put(trialRow(g)); }
                    }
                    JSONObject o = new JSONObject(); o.put("ok", true); o.put("rows", rows); cb.done(o, null);
                } catch (Exception x) { cb.done(null, "offline"); }
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    /** Trials whose start date ("start") or end date ("endAt") is in [from, to): one page; the next page starts after (afterT, afterId). */
    static void trialsByDate(Context c, String field, long from, long to, long afterT, String afterId, int n, final Result cb) {
        try {
            if (!available(c) || FirebaseAuth.getInstance().getCurrentUser() == null || from <= 0 || to <= from) { cb.done(null, "signin"); return; }
            final String f = "endAt".equals(field) ? "endAt" : ("blockedAt".equals(field) ? "blockedAt" : "start");
            Query q = FirebaseFirestore.getInstance().collection("trials")
                    .whereGreaterThanOrEqualTo(f, new Timestamp(new java.util.Date(from)))
                    .whereLessThan(f, new Timestamp(new java.util.Date(to)))
                    .orderBy(f).orderBy(FieldPath.documentId());
            if (afterId != null && !afterId.isEmpty()) q = q.startAfter(new Timestamp(new java.util.Date(afterT)), afterId);
            q.limit(Math.max(1, Math.min(n, 50))).get(Source.SERVER).addOnCompleteListener(t -> {
                try {
                    if (!t.isSuccessful() || t.getResult() == null) { cb.done(null, grantErr(t.getException())); return; }
                    org.json.JSONArray rows = new org.json.JSONArray();
                    for (DocumentSnapshot g : t.getResult().getDocuments()) rows.put(trialRow(g));
                    JSONObject o = new JSONObject(); o.put("ok", true); o.put("rows", rows); cb.done(o, null);
                } catch (Exception x) { cb.done(null, "offline"); }
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    /** Admin, one time: gives older trial records the lower-case name and the end date that the searches use. 300 records per call; "next" is where the next call starts ("" when done). */
    static void trialsBackfill(Context c, String after, final Result cb) {
        try {
            if (!available(c) || FirebaseAuth.getInstance().getCurrentUser() == null) { cb.done(null, "signin"); return; }
            final FirebaseFirestore db = FirebaseFirestore.getInstance();
            Query q = db.collection("trials").orderBy(FieldPath.documentId());
            if (after != null && !after.isEmpty()) q = q.startAfter(after);
            q.limit(300).get(Source.SERVER).addOnCompleteListener(t -> {
                try {
                    if (!t.isSuccessful() || t.getResult() == null) { cb.done(null, grantErr(t.getException())); return; }
                    final java.util.List<DocumentSnapshot> docs = t.getResult().getDocuments();
                    WriteBatch b = db.batch();
                    int upd = 0;
                    String last = "";
                    for (DocumentSnapshot g : docs) {
                        last = g.getId();
                        if (g.getString("nameLower") != null && g.getTimestamp("endAt") != null) continue;
                        Timestamp st = g.getTimestamp("start");
                        if (st == null) continue;
                        Timestamp ex = g.getTimestamp("extendedTo");
                        Timestamp end = ex != null ? ex : new Timestamp(new java.util.Date(st.toDate().getTime() + 30L * 86400000L));
                        String nm = g.getString("name") == null ? "" : g.getString("name");
                        Map<String, Object> m = new HashMap<>();
                        m.put("nameLower", nm.toLowerCase(Locale.ROOT));
                        m.put("endAt", end);
                        b.update(g.getReference(), m);
                        upd++;
                    }
                    final JSONObject o = new JSONObject();
                    o.put("ok", true);
                    o.put("scanned", docs.size());
                    o.put("updated", upd);
                    o.put("next", docs.size() < 300 ? "" : last);
                    if (upd == 0) { cb.done(o, null); return; }
                    b.commit().addOnCompleteListener(w -> {
                        if (w.isSuccessful()) cb.done(o, null); else cb.done(null, grantErr(w.getException()));
                    });
                } catch (Exception x) { cb.done(null, "offline"); }
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    private static JSONObject trialRow(DocumentSnapshot g) throws Exception {
        JSONObject r = new JSONObject();
        r.put("uid", g.getId());
        r.put("email", g.getString("email") == null ? "" : g.getString("email"));
        r.put("name", g.getString("name") == null ? "" : g.getString("name"));
        r.put("start", ms(g, "start"));
        r.put("extendedFrom", ms(g, "extendedFrom"));
        r.put("extendedTo", ms(g, "extendedTo"));
        r.put("extendedAt", ms(g, "extendedAt"));
        r.put("extendedBy", g.getString("extendedBy") == null ? "" : g.getString("extendedBy"));
        r.put("endAt", ms(g, "endAt"));
        r.put("nameLower", g.getString("nameLower") == null ? "" : g.getString("nameLower"));
        if (Boolean.TRUE.equals(g.getBoolean("blocked"))) { r.put("blocked", true); r.put("blockedAt", ms(g, "blockedAt")); }   // deactivated by an admin, and when
        return r;
    }

    /** One page of deleted accounts (the kept records) in email order, for Admin > Users > Deleted: email, trial start and, for newer ones, the date of deletion. */
    static void deletedList(Context c, String after, int n, final Result cb) {
        try {
            if (!available(c) || FirebaseAuth.getInstance().getCurrentUser() == null) { cb.done(null, "signin"); return; }
            Query q = FirebaseFirestore.getInstance().collection("trialsKept").orderBy(FieldPath.documentId());
            if (after != null && !after.isEmpty()) q = q.startAfter(after);
            q.limit(Math.max(1, Math.min(n, 50))).get(Source.SERVER).addOnCompleteListener(t -> {
                try {
                    if (!t.isSuccessful() || t.getResult() == null) { cb.done(null, grantErr(t.getException())); return; }
                    org.json.JSONArray rows = new org.json.JSONArray();
                    for (DocumentSnapshot g : t.getResult().getDocuments()) {
                        JSONObject r = new JSONObject();
                        r.put("email", g.getId());
                        r.put("start", ms(g, "start"));
                        r.put("deletedAt", ms(g, "deletedAt"));
                        rows.put(r);
                    }
                    JSONObject o = new JSONObject(); o.put("ok", true); o.put("rows", rows); cb.done(o, null);
                } catch (Exception x) { cb.done(null, "offline"); }
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    /** All extended trials (there are few): for the Extended filter. */
    static void extendedList(Context c, final Result cb) {
        try {
            if (!available(c) || FirebaseAuth.getInstance().getCurrentUser() == null) { cb.done(null, "signin"); return; }
            FirebaseFirestore.getInstance().collection("trials").orderBy("extendedTo", Query.Direction.DESCENDING).limit(300).get(Source.SERVER).addOnCompleteListener(t -> {
                try {
                    if (!t.isSuccessful() || t.getResult() == null) { cb.done(null, grantErr(t.getException())); return; }
                    org.json.JSONArray rows = new org.json.JSONArray();
                    for (DocumentSnapshot g : t.getResult().getDocuments()) rows.put(trialRow(g));
                    JSONObject o = new JSONObject(); o.put("ok", true); o.put("rows", rows); cb.done(o, null);
                } catch (Exception x) { cb.done(null, "offline"); }
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    /** Extends one trial: only the extension fields change, never the start date (the Firestore rules allow nothing else). */
    /** Admin > Users > delete: removes the trial records (and leaves a "removed" note for each, so the person is signed out at their next start). items: [{uid, email}]. Answers {done, failed:[email...]}. */
    static void trialsDelete(Context c, org.json.JSONArray items, final Result cb) {
        try {
            if (!available(c) || FirebaseAuth.getInstance().getCurrentUser() == null || items == null) { cb.done(null, "signin"); return; }
            final FirebaseFirestore db = FirebaseFirestore.getInstance();
            final int n = items.length(), size = 200;
            final JSONObject out = new JSONObject();
            final org.json.JSONArray failed = new org.json.JSONArray();
            final int[] done = { 0 };
            final String[] err = { null };
            chunk(db, items, 0, size, n, true, false, done, failed, err, () -> {
                try { out.put("done", done[0]); out.put("failed", failed); } catch (Exception ignored) { }
                cb.done(done[0] > 0 || n == 0 ? out : null, done[0] > 0 || n == 0 ? null : (err[0] == null ? "offline" : err[0]));
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    /** Admin > Users > deactivate / activate: sets the blocked flag on the trial records. items: [{uid, email}]. */
    static void trialsBlock(Context c, org.json.JSONArray items, final boolean on, final Result cb) {
        try {
            if (!available(c) || FirebaseAuth.getInstance().getCurrentUser() == null || items == null) { cb.done(null, "signin"); return; }
            final FirebaseFirestore db = FirebaseFirestore.getInstance();
            final int n = items.length(), size = 400;
            final JSONObject out = new JSONObject();
            final org.json.JSONArray failed = new org.json.JSONArray();
            final int[] done = { 0 };
            final String[] err = { null };
            chunk(db, items, 0, size, n, false, on, done, failed, err, () -> {
                try { out.put("done", done[0]); out.put("failed", failed); } catch (Exception ignored) { }
                cb.done(done[0] > 0 || n == 0 ? out : null, done[0] > 0 || n == 0 ? null : (err[0] == null ? "offline" : err[0]));
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    /** One batch of the list at a time (a batch holds at most 500 writes); a batch that fails is listed in "failed", the rest go on. */
    private static void chunk(final FirebaseFirestore db, final org.json.JSONArray items, final int from, final int size, final int n, final boolean del, final boolean on,
                              final int[] done, final org.json.JSONArray failed, final String[] err, final Runnable fin) {
        if (from >= n) { fin.run(); return; }
        final int to = Math.min(n, from + size);
        WriteBatch b = db.batch();
        final java.util.List<String> mails = new java.util.ArrayList<>();
        for (int i = from; i < to; i++) {
            org.json.JSONObject it = items.optJSONObject(i); if (it == null) continue;
            String uid = it.optString("uid", ""), email = it.optString("email", ""); if (uid.isEmpty()) continue;
            mails.add(email);
            if (del) {
                Map<String, Object> note = new HashMap<>(); note.put("email", email); note.put("at", FieldValue.serverTimestamp());
                b.set(db.collection("removed").document(uid), note);
                b.delete(db.collection("trials").document(uid));
            } else {
                Map<String, Object> m = new HashMap<>(); m.put("blocked", on); m.put("blockedAt", on ? FieldValue.serverTimestamp() : null);
                b.update(db.collection("trials").document(uid), m);
            }
        }
        b.commit().addOnCompleteListener(t -> {
            if (t.isSuccessful()) done[0] += mails.size();
            else { err[0] = grantErr(t.getException()); for (String m : mails) failed.put(m); }
            chunk(db, items, to, size, n, del, on, done, failed, err, fin);
        });
    }

    static void trialExtend(Context c, String uid, long from, long to, final Result cb) {
        try {
            final FirebaseUser u = available(c) ? FirebaseAuth.getInstance().getCurrentUser() : null;
            if (u == null || uid == null || uid.isEmpty() || to <= 0) { cb.done(null, "signin"); return; }
            Map<String, Object> m = new HashMap<>();
            if (from > 0) m.put("extendedFrom", new Timestamp(new java.util.Date(from)));
            m.put("extendedTo", new Timestamp(new java.util.Date(to)));
            m.put("endAt", new Timestamp(new java.util.Date(to)));
            m.put("extendedAt", FieldValue.serverTimestamp());
            m.put("extendedBy", u.getEmail() == null ? "" : u.getEmail().toLowerCase(Locale.ROOT));
            FirebaseFirestore.getInstance().collection("trials").document(uid).update(m).addOnCompleteListener(t -> {
                JSONObject o = new JSONObject();
                try { o.put("ok", t.isSuccessful()); } catch (Exception ignored) { }
                cb.done(t.isSuccessful() ? o : null, t.isSuccessful() ? null : grantErr(t.getException()));
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    /** Subscribers whose email or name starts with the typed text (at most 50). */
    static void subsFind(Context c, String q, final Result cb) {
        try {
            if (!available(c) || FirebaseAuth.getInstance().getCurrentUser() == null) { cb.done(null, "signin"); return; }
            final String k = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
            if (k.isEmpty()) { JSONObject o = new JSONObject(); o.put("ok", true); o.put("rows", new org.json.JSONArray()); cb.done(o, null); return; }
            final FirebaseFirestore db = FirebaseFirestore.getInstance();
            final Task<QuerySnapshot> a = db.collection("subs").orderBy("email").startAt(k).endAt(k + "\uf8ff").limit(50).get(Source.SERVER);
            final Task<QuerySnapshot> b = db.collection("subs").orderBy("nameLower").startAt(k).endAt(k + "\uf8ff").limit(50).get(Source.SERVER);
            Tasks.whenAllComplete(a, b).addOnCompleteListener(t -> {
                try {
                    if (!a.isSuccessful() && !b.isSuccessful()) { cb.done(null, grantErr(a.getException())); return; }
                    org.json.JSONArray rows = new org.json.JSONArray();
                    java.util.Set<String> seen = new java.util.HashSet<>();
                    for (Task<QuerySnapshot> q2 : java.util.Arrays.asList(a, b)) {
                        if (!q2.isSuccessful() || q2.getResult() == null) continue;
                        for (DocumentSnapshot g : q2.getResult().getDocuments()) {
                            if (!seen.add(g.getId())) continue;
                            JSONObject r = new JSONObject();
                            r.put("email", g.getString("email") == null ? "" : g.getString("email"));
                            r.put("name", g.getString("name") == null ? "" : g.getString("name"));
                            r.put("photo", g.getString("photo") == null ? "" : g.getString("photo"));
                            r.put("status", g.getString("status") == null ? "" : g.getString("status"));
                            r.put("product", g.getString("product") == null ? "" : g.getString("product"));
                            r.put("start", ms(g, "start"));
                            r.put("expiry", ms(g, "expiry"));
                            r.put("updated", ms(g, "updated"));
                            rows.put(r);
                        }
                    }
                    JSONObject o = new JSONObject(); o.put("ok", true); o.put("rows", rows); cb.done(o, null);
                } catch (Exception x) { cb.done(null, "offline"); }
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    /** One page of trials in email order, for "Show all": the next page starts after the given email. */
    static void trialsPage(Context c, String after, int n, final Result cb) {
        try {
            if (!available(c) || FirebaseAuth.getInstance().getCurrentUser() == null) { cb.done(null, "signin"); return; }
            Query q = FirebaseFirestore.getInstance().collection("trials").orderBy("email");
            if (after != null && !after.isEmpty()) q = q.startAfter(after);
            q.limit(Math.max(1, Math.min(n, 50))).get(Source.SERVER).addOnCompleteListener(t -> {
                try {
                    if (!t.isSuccessful() || t.getResult() == null) { cb.done(null, grantErr(t.getException())); return; }
                    org.json.JSONArray rows = new org.json.JSONArray();
                    for (DocumentSnapshot g : t.getResult().getDocuments()) rows.put(trialRow(g));
                    JSONObject o = new JSONObject(); o.put("ok", true); o.put("rows", rows); cb.done(o, null);
                } catch (Exception x) { cb.done(null, "offline"); }
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    /** Admin > Users > All: one page of trial records in the chosen order (field start / endAt / nameLower, ascending or descending); the next page starts after (afterT or afterS, afterId). */
    static void trialsSorted(Context c, String field, boolean desc, long afterT, String afterS, String afterId, int n, final Result cb) {
        try {
            if (!available(c) || FirebaseAuth.getInstance().getCurrentUser() == null) { cb.done(null, "signin"); return; }
            final String f = "endAt".equals(field) ? "endAt" : ("nameLower".equals(field) ? "nameLower" : "start");
            final Query.Direction d = desc ? Query.Direction.DESCENDING : Query.Direction.ASCENDING;
            Query q = FirebaseFirestore.getInstance().collection("trials").orderBy(f, d).orderBy(FieldPath.documentId(), d);
            if (afterId != null && !afterId.isEmpty()) q = q.startAfter("nameLower".equals(f) ? (Object) (afterS == null ? "" : afterS) : (Object) new Timestamp(new java.util.Date(afterT)), afterId);
            q.limit(Math.max(1, Math.min(n, 50))).get(Source.SERVER).addOnCompleteListener(t -> {
                try {
                    if (!t.isSuccessful() || t.getResult() == null) { cb.done(null, grantErr(t.getException())); return; }
                    org.json.JSONArray rows = new org.json.JSONArray();
                    for (DocumentSnapshot g : t.getResult().getDocuments()) rows.put(trialRow(g));
                    JSONObject o = new JSONObject(); o.put("ok", true); o.put("rows", rows); cb.done(o, null);
                } catch (Exception x) { cb.done(null, "offline"); }
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    /** The trial records of these emails (the people who hold a grant), so the Dashboard can leave them out of the free-trial numbers. */
    static void trialsByEmails(Context c, org.json.JSONArray emails, final Result cb) {
        try {
            if (!available(c) || FirebaseAuth.getInstance().getCurrentUser() == null) { cb.done(null, "signin"); return; }
            final FirebaseFirestore db = FirebaseFirestore.getInstance();
            java.util.List<Task<QuerySnapshot>> tasks = new java.util.ArrayList<>();
            for (int i = 0; i < emails.length(); i += 10) {
                java.util.List<String> chunk = new java.util.ArrayList<>();
                for (int j = i; j < Math.min(emails.length(), i + 10); j++) chunk.add(emails.optString(j, "").toLowerCase(Locale.ROOT));
                tasks.add(db.collection("trials").whereIn("email", chunk).get(Source.SERVER));
            }
            if (tasks.isEmpty()) { JSONObject o = new JSONObject(); o.put("ok", true); o.put("rows", new org.json.JSONArray()); cb.done(o, null); return; }
            Tasks.whenAllComplete(tasks).addOnCompleteListener(t -> {
                try {
                    org.json.JSONArray rows = new org.json.JSONArray();
                    for (Task<QuerySnapshot> q : tasks) {
                        if (!q.isSuccessful() || q.getResult() == null) { cb.done(null, grantErr(q.getException())); return; }
                        for (DocumentSnapshot g : q.getResult().getDocuments()) rows.put(trialRow(g));
                    }
                    JSONObject o = new JSONObject(); o.put("ok", true); o.put("rows", rows); cb.done(o, null);
                } catch (Exception x) { cb.done(null, "offline"); }
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    /** One page of subscriber records in email order. */
    static void subsPage(Context c, String after, int n, final Result cb) {
        try {
            if (!available(c) || FirebaseAuth.getInstance().getCurrentUser() == null) { cb.done(null, "signin"); return; }
            Query q = FirebaseFirestore.getInstance().collection("subs").orderBy("email");
            if (after != null && !after.isEmpty()) q = q.startAfter(after);
            q.limit(Math.max(1, Math.min(n, 50))).get(Source.SERVER).addOnCompleteListener(t -> {
                try {
                    if (!t.isSuccessful() || t.getResult() == null) { cb.done(null, grantErr(t.getException())); return; }
                    JSONObject o = new JSONObject(); o.put("ok", true); o.put("rows", subRows(t.getResult().getDocuments())); cb.done(o, null);
                } catch (Exception x) { cb.done(null, "offline"); }
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }

    private static org.json.JSONArray subRows(java.util.List<DocumentSnapshot> docs) throws Exception {
        org.json.JSONArray rows = new org.json.JSONArray();
        for (DocumentSnapshot g : docs) {
            JSONObject r = new JSONObject();
            r.put("email", g.getString("email") == null ? "" : g.getString("email"));
            r.put("name", g.getString("name") == null ? "" : g.getString("name"));
            r.put("photo", g.getString("photo") == null ? "" : g.getString("photo"));
            r.put("status", g.getString("status") == null ? "" : g.getString("status"));
            r.put("product", g.getString("product") == null ? "" : g.getString("product"));
            r.put("start", ms(g, "start"));
            r.put("expiry", ms(g, "expiry"));
            r.put("updated", ms(g, "updated"));
            rows.put(r);
        }
        return rows;
    }

    /** Remembers this person's Play subscription (status, start) for the Admin list. Written by the phone, so it is an approximate record, not proof. */
    static void subSave(Context c, String product, long start, long expiry, boolean renewing, boolean active, final Result cb) {
        try {
            final FirebaseUser u = available(c) ? FirebaseAuth.getInstance().getCurrentUser() : null;
            if (u == null) { cb.done(null, "signin"); return; }
            Map<String, Object> m = new HashMap<>();
            String name = u.getDisplayName() == null ? "" : u.getDisplayName();
            m.put("email", u.getEmail() == null ? "" : u.getEmail().toLowerCase(Locale.ROOT));
            m.put("name", name);
            m.put("nameLower", name.toLowerCase(Locale.ROOT));
            m.put("photo", u.getPhotoUrl() == null ? "" : u.getPhotoUrl().toString());
            m.put("product", product == null ? "" : product);
            if (start > 0) m.put("start", new Timestamp(new java.util.Date(start)));
            if (expiry > 0) m.put("expiry", new Timestamp(new java.util.Date(expiry)));
            m.put("renewing", renewing);
            m.put("status", active ? "active" : "ended");
            m.put("updated", FieldValue.serverTimestamp());
            FirebaseFirestore.getInstance().collection("subs").document(u.getUid()).set(m, com.google.firebase.firestore.SetOptions.merge()).addOnCompleteListener(t -> {
                JSONObject o = new JSONObject();
                try { o.put("ok", t.isSuccessful()); } catch (Exception ignored) { }
                cb.done(t.isSuccessful() ? o : null, t.isSuccessful() ? null : grantErr(t.getException()));
            });
        } catch (Throwable t) { cb.done(null, "offline"); }
    }
}
