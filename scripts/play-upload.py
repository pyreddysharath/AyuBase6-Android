#!/usr/bin/env python3
"""Uploads the signed Play bundle (.aab) to Google Play with the Google Play Developer API.

Used by .github/workflows/android-debug.yml. The service-account key comes only from the
environment variable PLAY_SERVICE_ACCOUNT_JSON (a GitHub secret); it is never written to a file.
Usage: play-upload.py <bundle.aab> <package> <track> [rollout-fraction]
  track: internal (default lane) or production. For production, a fraction below 1 makes a staged rollout.
"""
import json, os, sys
import google.auth.transport.requests as gtr
from google.oauth2 import service_account

aab, pkg, track = sys.argv[1], sys.argv[2], sys.argv[3]
frac = float(sys.argv[4]) if len(sys.argv) > 4 and sys.argv[4] else 1.0
vname = sys.argv[5] if len(sys.argv) > 5 else ""   # the version name, shown as the release name
info = json.loads(os.environ["PLAY_SERVICE_ACCOUNT_JSON"])
creds = service_account.Credentials.from_service_account_info(info, scopes=["https://www.googleapis.com/auth/androidpublisher"])
s = gtr.AuthorizedSession(creds)
API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/" + pkg
UP = "https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/" + pkg

def ok(r, what):
    if r.status_code >= 300:
        print("::error::Google Play said no while %s (HTTP %d): %s" % (what, r.status_code, r.text[:600]))
        sys.exit(1)
    return r.json() if r.text else {}

edit = ok(s.post(API + "/edits", json={}), "opening an edit")["id"]
with open(aab, "rb") as f:
    up = ok(s.post(UP + "/edits/%s/bundles?uploadType=media" % edit, data=f, headers={"Content-Type": "application/octet-stream"}), "uploading the bundle")
code = str(up["versionCode"])
print("Uploaded version code", code)

def release(status):
    rel = {"status": status, "versionCodes": [code]}
    if vname: rel["name"] = vname
    if status == "inProgress": rel["userFraction"] = frac
    return {"track": track, "releases": [rel]}

status = "inProgress" if (track == "production" and frac < 1) else "completed"
r = s.put(API + "/edits/%s/tracks/%s" % (edit, track), json=release(status))
if r.status_code >= 300 and "draft" in r.text.lower():
    print("The app is still a draft in Play Console, so the release is saved as a draft.")
    r = s.put(API + "/edits/%s/tracks/%s" % (edit, track), json=release("draft"))
ok(r, "setting the %s release" % track)
# Play wants the flag "changesNotSentForReview=true" while other changes are waiting in Publishing overview, and refuses it once nothing is waiting: try plain first, add the flag only if Play asks for it
r = s.post(API + "/edits/%s:commit" % edit, json={})
if r.status_code >= 300 and "please set the query parameter changesnotsentforreview" in r.text.lower():
    print("Other changes are waiting in Play Console's Publishing overview; committing without sending them for review.")
    r = s.post(API + "/edits/%s:commit?changesNotSentForReview=true" % edit, json={})
ok(r, "committing the edit")
print("Done: version code %s is on the %s track (%s)." % (code, track, status))
