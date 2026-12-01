# Firebase setup for AyuBase6 (real Google sign-in + plan record)

Nothing here changes what Google Play users see: the sign-in screen and profile only appear when the plan test switch is on.
Until `google-services.json` is added to the build, the app keeps its simulated sign-in.

## 1. Project and app
1. console.firebase.google.com → Add project (name: AyuBase6). Google Analytics can stay off.
2. Project settings → Add app → Android. Package name: `com.ayubase6.app`.
3. Add the fingerprints (Project settings → your Android app → Add fingerprint). Add every key that signs a build:
   - the release key that signs the APK on ayubase6.com (`keytool -list -v -keystore <your .jks> -alias <alias>` shows SHA-1 and SHA-256)
   - the debug key used by the test builds (same command on the debug keystore)
   - later, the Play App Signing key (Play Console → Test and release → App signing)
4. Download `google-services.json`.

## 2. Sign-in
Build → Authentication → Get started → Sign-in method → Google → Enable. Set the support email. Save.
(This creates the web client the app uses; it is inside the downloaded `google-services.json`. Download it again after enabling Google if the file has no `oauth_client` entry of type 3.)

## 3. Database
Build → Firestore Database → Create database → Production mode → location in India (asia-south1).
Rules tab → paste `firestore.rules` from this folder → Publish.

## 4. Give the file to the build
GitHub → this repository → Settings → Secrets and variables → Actions → New repository secret:
- Name: `GOOGLE_SERVICES_JSON_B64`
- Value: the output of `base64 -w0 google-services.json` (on Windows PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("google-services.json"))`)

Then run the Android build. The log says "Firebase config added".

## 5. Gifts (family, friends)
Firestore → Start collection `grants` → Document ID = their Gmail address in lower case → fields:
- `plan` (string) = `premium`
- `start` (timestamp) = optional
- `expiry` (timestamp) = leave this field out for lifetime access

## 6. What is stored
- `trials/{uid}`: email, name, start (server time). One per Google account; this is what stops a reinstall from restarting the 30 days.
- `grants/{email}`: written only by you.
Add these to the Data Safety form and the privacy policy before the Play release (Google account email and name, used for the free trial).
