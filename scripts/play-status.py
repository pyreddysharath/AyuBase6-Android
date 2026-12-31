#!/usr/bin/env python3
"""Reads which version is on Google Play (Production and Internal testing) and writes play/status.json.

Used by .github/workflows/play-status.yml (daily) and by the build workflow (right after an upload).
The service-account key comes only from the environment variable PLAY_SERVICE_ACCOUNT_JSON (a GitHub secret).
The service account needs "View app information" (read-only) in Play Console. Nothing here changes anything on Google Play.
Usage: play-status.py <package> <output.json> [<track> <uploaded code> <version name>]
The optional last three come from a build that has just uploaded to Google Play: that code is written at once ("code"), and what Google Play itself lists is kept
beside it ("play"). The app shows the code in amber while "play" is not the same, so a new upload never waits for Google Play to catch up.
"""
import datetime, json, os, re, sys

TRACKS = ("production", "internal")

def pick(tracks, track):
    """The newest release Google Play lists on one track: {"code","name"[,"rollout"]} or None."""
    best = None
    for tr in tracks:
        if tr.get("track") != track: continue
        for rel in tr.get("releases", []):
            if rel.get("status") not in ("completed", "inProgress"): continue
            codes = [int(c) for c in rel.get("versionCodes", [])]
            if not codes: continue
            if best is None or max(codes) > best["code"]:
                name = (rel.get("name") or "").strip()
                m = re.match(r"^\d+\s*\((.+)\)$", name)   # the console's default "104 (1.0.0)"
                if m: name = m.group(1)
                best = {"code": max(codes), "name": name}
                if rel.get("status") == "inProgress" and rel.get("userFraction"):
                    best["rollout"] = round(float(rel["userFraction"]) * 100)
    return best

def merge(old, listed, up, now):
    """The file's content. listed = {track: pick() or None}; up = (track, code, name) of a build that has just uploaded, or None.
    "code" is the newest code we know of (never lower than before: a build that finishes late cannot put an older number back),
    "play" is the code Google Play lists on that track (None until it does)."""
    new = {}
    for k in TRACKS:
        p, o = listed.get(k), old.get(k) or {}
        cands = [(p["code"], p.get("name", "")) for p in [p] if p]
        if o.get("code"): cands.append((int(o["code"]), o.get("name", "")))
        if up and up[0] == k: cands.append((int(up[1]), up[2]))
        if not cands:
            new[k] = None; continue
        code, name = max(cands, key=lambda c: c[0])
        e = {"code": code, "name": name, "play": p["code"] if p else None}
        if p and p["code"] == code:
            e["name"] = p.get("name", "") or name
            if "rollout" in p: e["rollout"] = p["rollout"]
        # "since" = when that code first showed in the track (kept while the code stays the same; a file from before this field uses its own check time)
        same = bool(o) and o.get("code") == code
        e["since"] = (o.get("since") or old.get("checked") or now) if same else now
        new[k] = e
    return new

def main():
    import google.auth.transport.requests as gtr
    from google.oauth2 import service_account
    pkg, out = sys.argv[1], sys.argv[2]
    up = (sys.argv[3], int(sys.argv[4]), sys.argv[5] if len(sys.argv) > 5 else "") if len(sys.argv) > 4 else None
    info = json.loads(os.environ["PLAY_SERVICE_ACCOUNT_JSON"])
    creds = service_account.Credentials.from_service_account_info(info, scopes=["https://www.googleapis.com/auth/androidpublisher"])
    s = gtr.AuthorizedSession(creds)
    API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/" + pkg
    r = s.post(API + "/edits", json={})
    if r.status_code >= 300:
        print("::error::Google Play said no while opening a read-only look (HTTP %d): %s" % (r.status_code, r.text[:500]))
        sys.exit(1)
    edit = r.json()["id"]
    t = s.get(API + "/edits/%s/tracks" % edit)
    s.delete(API + "/edits/%s" % edit)   # nothing was changed; close the look
    if t.status_code >= 300:
        print("::error::Google Play said no while reading the tracks (HTTP %d): %s" % (t.status_code, t.text[:500]))
        sys.exit(1)
    tracks = t.json().get("tracks", [])
    old = {}
    try: old = json.load(open(out))
    except Exception: pass
    now = datetime.datetime.utcnow().strftime("%Y-%m-%dT%H:%M:%SZ")
    new = merge(old, {k: pick(tracks, k) for k in TRACKS}, up, now)
    if {k: old.get(k) for k in TRACKS} == new:
        print("Google Play versions unchanged:", json.dumps(new)); return   # keep the file as it is: no commit
    new["checked"] = now
    json.dump(new, open(out, "w"), indent=1); open(out, "a").write("\n")
    print("Wrote", out, json.dumps(new))

if __name__ == "__main__":
    main()
