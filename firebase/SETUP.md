# Firebase setup for AyuBase6 (real Google sign-in and plan record)

What this gives the app: real Google sign-in, one trial record per Google account (so a reinstall does not restart the 30 days), and a gift list for family and friends.

Nothing here changes what Google Play users see. The sign-in screen and profile appear only when the plan test switch is on. Until `google-services.json` is added to the build, the app keeps its simulated sign-in.

You need: a Google account, about 20 minutes, and access to this GitHub repository's settings.

---

## Step 1. Create the Firebase project

1. Open https://console.firebase.google.com and sign in with your Google account.
2. Click **Create a project** (or **Add project**).
3. Name: `AyuBase6`. Click **Continue**.
4. Google Analytics: switch it **off** (not needed). Click **Create project**.
5. Wait for "Your new project is ready", then click **Continue**. You are now on the **Project Overview** page.

## Step 2. Add the Android app

1. On Project Overview, click the **Android icon** (a small robot) under "Get started by adding Firebase to your app".
   If you do not see it: click the **gear icon** next to "Project Overview" (top left), choose **Project settings**, stay on the **General** tab, scroll to **Your apps**, click **Add app**, then the Android icon.
2. **Android package name**: `com.ayubase6.app` (exactly this, no spaces).
3. App nickname: `AyuBase6` (optional). Leave **Debug signing certificate SHA-1** empty for now.
4. Click **Register app**.
5. The next screens ask you to download the config file and add the SDK. Click **Next**, **Next**, then **Continue to console**. The build already contains the SDK. You will download the config file in Step 6, after sign-in is switched on.

## Step 3. Add the signing fingerprints

Google sign-in only works for apps whose signing key is registered here. Add the key of every kind of build you install:

| Build | Signed with | Where to get the fingerprint |
|---|---|---|
| APK from ayubase6.com and the Android workflow | your release keystore (`.jks`) | command below |
| Test builds from the workflow ("debug") | the workflow's debug keystore | see the note below |
| Google Play (later) | Google's App Signing key | Play Console, Test and release, App signing |

**What a fingerprint is.** It is a line of letters and numbers, like `A1:B2:C3:...` (20 pairs for SHA-1, 32 pairs for SHA-256). You do not type the keytool command into Firebase. The command is run once on your computer to print the fingerprint, and you then paste only the printed value into Firebase.

**A. Get the fingerprint of your release key (on your computer)**

1. Open a terminal: Windows, press the Windows key, type `cmd` and press Enter. Mac, open Terminal.
2. Go to the folder that holds your release keystore file (the `.jks` file) with `cd`, for example `cd Downloads`.
3. Copy this command, replace `release.jks` with your file name and `YOUR_ALIAS` with your key alias, and press Enter:

```
keytool -list -v -keystore release.jks -alias YOUR_ALIAS
```

4. It asks for the keystore password. Type it (nothing shows while you type) and press Enter.
5. The output includes lines like these. Your values will differ:

```
Certificate fingerprints:
         SHA1: 5A:3F:...:9C
         SHA256: 7B:21:...:E4
```

6. Select the part after `SHA1:` (the pairs of letters and numbers separated by colons) and copy it. Do the same later for the part after `SHA256:`.

If the terminal says `keytool is not recognized`, Java is not installed on that computer. In that case tell Claude: it will add a step to the build that prints the fingerprints, and you can copy them from the build log. They are public values, not secrets.

If you do not have the keystore file at all, the same applies: ask Claude for the build step.

**B. Same for the debug key (test builds)**

The workflow's debug keystore (`debug.keystore`) is separate. If you do not have it on your computer, skip this and ask Claude for the build step that prints its fingerprint. If you have it:

```
keytool -list -v -keystore debug.keystore -alias androiddebugkey -storepass android
```

**C. Paste them into Firebase**

1. Firebase console, gear icon, **Project settings**, **General** tab, **Your apps**, select `com.ayubase6.app`.
2. Scroll to **SHA certificate fingerprints** and click **Add fingerprint**.
3. A box appears. Paste only the value (for example `5A:3F:...:9C`, without the word `SHA1:`). Click **Save**.
4. The fingerprint is added to the list. Click **Add fingerprint** again and paste the SHA-256 value the same way. Repeat for the debug key.

You should end with at least two rows (SHA-1 and SHA-256) for each key you install builds from.

## Step 4. Turn on Google sign-in

1. In the left menu click **Build**, then **Authentication**, then **Get started**.
2. Open the **Sign-in method** tab, click **Google**.
3. Switch **Enable** on.
4. **Public-facing name** `AyuBase6`. **Support email**: choose your email.
5. Click **Save**.

## Step 5. Create the database and its rules

1. Left menu: **Build**, then **Firestore Database**, then **Create database**.
2. **Edition**: Standard. **Location**: `asia-south1 (Mumbai)`. Click **Next**.
3. Choose **Start in production mode**. Click **Create**.
4. Open the **Rules** tab. Delete what is there, paste the full contents of `firebase/firestore.rules` from this repository, click **Publish**.

## Step 6. Download the config file

Do this after Steps 3 and 4 (the file must be downloaded after Google sign-in is switched on and the fingerprints are added).

1. **Project settings**, **General** tab, **Your apps**, the Android app.
2. Click **google-services.json** to download it.
3. Open it in a text editor and check that it contains `"oauth_client"` entries, including one with `"client_type": 3`. If it does not, Step 3 or 4 was missed: finish it, then download the file again.

## Step 7. Give the file to the build (GitHub secret)

1. Turn the file into one line of text.
   - Windows PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("google-services.json"))`
   - Mac or Linux: `base64 -w0 google-services.json` (on Mac: `base64 -i google-services.json`)
2. Copy the whole output.
3. Open this repository on GitHub: **Settings**, **Secrets and variables**, **Actions**, **New repository secret**.
4. Name: `GOOGLE_SERVICES_JSON_B64`. Secret: paste the text. Click **Add secret**.
5. Do **not** commit `google-services.json` to the repository (it is already ignored).

## Step 8. Build and try it

1. GitHub, **Actions**, **Android debug APK**, **Run workflow**. In the log, the step "Firebase config (if set)" should say `Firebase config added`.
2. Install the new build.
3. Footer, **Backup & Restore**, **App updates**: tap seven times quickly on an empty space to switch plan test mode on. The app reloads.
4. On the launch screen tap **Sign in with Google** and choose your account.
5. Open the profile circle: it should show your name and email and "Free trial · 30 days left".
6. In the Firebase console, Firestore Database, **Data** tab: a `trials` collection now holds one document for your account.

If sign-in says "did not finish": check that the fingerprint of the build you installed is in Step 3 (a release APK and a debug APK have different fingerprints), and that the config file was downloaded after Step 4.

## Gifts (family, friends)

1. Firestore Database, **Data** tab, **Start collection** (first time) or **Add document** in `grants`.
2. Collection ID: `grants`. **Document ID**: their Gmail address in lower case, for example `name@gmail.com`.
3. Add these fields:
   - `plan` (string): `premium`
   - `start` (timestamp): optional, the first day of access
   - `expiry` (timestamp): leave this field out for lifetime access
4. Click **Save**. Their app picks it up at the next launch or within 3 hours, and shows "Premium · gifted".
5. To end a gift, delete the document or set `expiry` to a past date.

## What is stored

- `trials/{uid}`: email, name and the trial start (server time). One per Google account.
- `grants/{email}`: written only by you in the console. The app can only read its own row.

Before the Play Store release, add this to the Data Safety form and the privacy policy: Google account email and name are collected to run the free trial.

## Cost

The free Spark plan is enough for this use. No billing details are needed.
