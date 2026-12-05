# Firebase setup for AyuBase6 (real Google sign-in and plan record)

What this gives the app: real Google sign-in, one trial record per Google account (so a reinstall does not restart the 30 days), and a gift list for family and friends.

In the Android app the launch screen with Google sign-in, the profile circle and the trial record are on by default. Guests are locked (a lock on every reminder switch, nothing rings); signed-in users are not locked until Play billing exists. The website (ayubase6.com) is unchanged and has no sign-in. Until `google-services.json` is added to the build, the app uses a simulated sign-in ("Test user").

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

Google sign-in only works for apps whose signing key is registered in Firebase. The "fingerprint" is a public line of letters and numbers that identifies the key. **You do not need a `.jks` file on your computer, you do not create anything, and no web address (URL) is needed.** Your keys already exist in GitHub, and the build prints their fingerprints for you.

**A. Get the fingerprints from the build**

1. Open this repository on GitHub, then click **Actions** (top menu).
2. Click **Android debug APK** (left side), then **Run workflow**, then the green **Run workflow** button. (You can skip this if a run has already finished since the "Print signing fingerprints" step was added.)
3. Wait until the run shows a green tick, then click on the run's name.
4. On the run page, scroll down to the **Summary** area. A box called **Signing fingerprints** shows two groups:
   - **Debug key (test builds)**
   - **Release key (APK on ayubase6.com)**
5. Each group has two lines. Examples (yours will differ):

```
SHA1: 5A:3F:2B:...:9C
SHA256: 7B:21:90:...:E4
```

(If you cannot see the box: click **build** on the left, open the step **Print signing fingerprints (for Firebase)**, and the same lines are there.)

**B. Paste them into Firebase**

1. Firebase console, **gear icon**, **Project settings**, **General** tab, **Your apps**, select `com.ayubase6.app`.
2. Scroll to **SHA certificate fingerprints**, click **Add fingerprint**.
3. A small box appears. Type or paste only the value after `SHA1:` (the letters and numbers with colons, for example `5A:3F:2B:...:9C`), then click **Save**.
4. Click **Add fingerprint** again and paste the next value. Do this for all four values (debug SHA1, debug SHA256, release SHA1, release SHA256).

**C. Later, for Google Play**

When the app is on Google Play, Google signs it with its own key. Then: Play Console, your app, **Test and release**, **App signing**, copy the SHA-1 and SHA-256 under "App signing key certificate", and add them in Firebase the same way.

## Step 4. Turn on Google sign-in

1. In the left menu click **Authentication**. It is under **Project shortcuts**, or open **Product categories** and then **Security**. If the left menu looks different, use **Search for products** at the top and type `Authentication`.
2. On the Authentication page click **Get started** (scroll to the top of the page if you only see "Learn more" cards).
3. Open the **Sign-in method** tab and click **Google**.
4. Switch **Enable** on.
5. **Public-facing name**: `AyuBase6`. **Support email**: choose your email.
6. Click **Save**.

## Step 5. Create the database and its rules

1. In the left menu open **Product categories**, then **Databases and storage**, then **Firestore**. (Or use **Search for products** and type `Firestore`.)
2. Click **Create database**.
3. **Edition**: Standard. **Location**: `asia-south1 (Mumbai)`. Click **Next**.
4. Choose **Start in production mode**. Click **Create**.
5. Open the **Rules** tab. Delete what is there, paste the full contents of `firebase/firestore.rules` from this repository, and click **Publish**.

**Admin Grants table (5 Dec 2026):** the Admin page can list, add, edit and remove grants. This needs the newest `firebase/firestore.rules` published (same steps: Rules tab, paste, Publish). Only a person whose own `grants` row has `admin` = true can do it; everyone else can still read only their own row.

**Updating an existing project (cloud saving of app data):** open Firestore, then the **Rules** tab, paste the full current `firebase/firestore.rules` over the old rules and click **Publish**. Without this the app still works, but saving to the cloud fails and the crossed orange cloud stays on.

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
2. Install the new build and open it. The launch screen animates, then shows **Sign in with Google** and **Continue as guest**.
3. Tap **Sign in with Google** and choose your account. (After you sign in once, later launches show only the short animation and open the home screen.)
4. Tap the profile circle (bottom left): it shows your name and email and "Signed in. Everything is on."
5. In the Firebase console, **Firestore**, **Data** tab: a `trials` collection now holds one document for your account, with the start date. Uninstalling and signing in again keeps that same date.

If sign-in says "did not finish": check that the fingerprint of the build you installed is in Step 3 (a release APK and a debug APK have different fingerprints), and that the config file was downloaded after Step 4 and after the fingerprints were added.

**Optional, for testing only: test mode.** It switches the locking on so you can try the guest and expired states. Open Backup & Restore, App updates, and tap seven times quickly on an empty space. The app reloads and the profile card shows a Test mode section with buttons for each state. Use **Turn test mode off** to go back. Normal users never see this.

## Gifts (family, friends)

1. Firestore, **Data** tab, **Start collection** (first time) or **Add document** in `grants`.
2. Collection ID: `grants`. **Document ID**: their Gmail address in lower case, for example `name@gmail.com`.
3. Add these fields. Field names are case-sensitive, so type them exactly like this (the app also still accepts `start`, `expiry`, `Plan`, `Start Date` and `Expiry Date`):

| Field name | Type | Value |
|---|---|---|
| `plan` | string | `premium`, `trial` or `guest` (see `firebase/GRANTS.md` for what each does) |
| `startDate` | timestamp | optional: the first day of access. Leave it out to start at once |
| `expiryDate` | timestamp | leave the field out for lifetime access |
| `note` | string | optional: your own reminder, for example "Brother, lifetime". The app ignores it |

   **Date fields must have the type `timestamp`**, not `string`. In the Firestore console, set the Type dropdown to `timestamp`, then pick the date and time from the calendar box. There is no format to type (no dd-MMM-yyyy). The console shows it like `1 December 2026 at 00:00:00 UTC+5:30`. A date typed as text is ignored, and then the access would never expire, so check the type.
   **Expiry:** access ends at the exact moment you set. To end after the last full day, pick the next day at 00:00 (for example, last day 30 December, set 31 December 00:00).
   **Notes:** keep them harmless. The signed-in person's own phone can read their whole row, so do not write anything private there.
4. Click **Save**. Their app picks it up at the next launch or within 3 hours, and shows **Premium**.
5. To end a gift, delete the document or set the expiry to a past date.

## What is stored

- `trials/{uid}`: email, name and the trial start (server time). One per Google account.
- `grants/{email}`: written by you in the console or by an admin from the Admin page (Grants). A normal user can only read their own row.
- `users/{uid}/backup/main` and `users/{uid}/backup/prev`: the signed-in person's app data (reminders, health records, settings), compressed. `main` is the newest copy, `prev` the copy before it. `users/{uid}/backup/pref`: the person's yes or no to cloud saving, so a reinstall does not ask again. Only that person can read, write or delete these ("Delete my cloud data" in Backup & Restore removes both). Guests and the website never write here.

Before the Play Store release, add this to the Data Safety form and the privacy policy: Google account email and name are collected to run the free trial, and a signed-in person's app data (including health entries they typed) is stored in their account so it can be restored on a new phone. See `play/play-console-answers.md`.

## Cost

The free Spark plan is enough for this use. No billing details are needed.
