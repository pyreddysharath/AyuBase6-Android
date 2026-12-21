#!/usr/bin/env python3
"""Reads which version is on Google Play (Production and Internal testing) and writes play/status.json.

Used by .github/workflows/play-status.yml (daily) and by the build workflow (right after an upload).
The service-account key comes only from the environment variable PLAY_SERVICE_ACCOUNT_JSON (a GitHub secret).
The service account needs "View app information" (read-only) in Play Console. Nothing here changes anything on Google Play.
Usage: play-status.py <package> <output.json>
"""
import datetime, json, os, re, sys
import google.auth.transport.requests as gtr
from google.oauth2 import service_account

pkg, out = sys.argv[1], sys.argv[2]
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

def pick(track):
    best = None
    for tr in t.json().get("tracks", []):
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

new = {"production": pick("production"), "internal": pick("internal")}
old = {}
try: old = json.load(open(out))
except Exception: pass
now = datetime.datetime.utcnow().strftime("%Y-%m-%dT%H:%M:%SZ")
# "since" = when that code first showed in the track (kept while the code stays the same; a file from before this field uses its own check time)
for k in new:
    o = old.get(k)
    if new[k] is None: continue
    same = bool(o) and o.get("code") == new[k]["code"]
    new[k]["since"] = (o.get("since") or old.get("checked") or now) if same else now
if {k: old.get(k) for k in new} == new:
    print("Google Play versions unchanged:", json.dumps(new)); sys.exit(0)   # keep the file as it is: no commit
new["checked"] = now
json.dump(new, open(out, "w"), indent=1); open(out, "a").write("\n")
print("Wrote", out, json.dumps(new))
