# Google Play Console — answers for the forms

Prepared for when the app goes to Google Play. Check each answer against the app at the time of upload.

## Upload
- Upload the **app bundle** (`AyuBase6-<N>.aab`) from a publish run (Actions → the run → Artifacts → "AyuBase6-play-bundle-<N>").
- **Play App Signing**: accept Google's default. The key you created (`ayubase6-release.jks`) becomes the **upload key**; keep it safe.
- The version code must go up with every upload; each workflow run already gives a higher number.

## App content
### Privacy policy
https://ayubase6.com/privacy.html

### Ads
**Yes, my app contains ads.** (Google AdSense, shown in the app through Google's WebView API for Ads, only after the person agrees to Advertising.)

### App access
**Some or all functionality is restricted by login** once the trial and locking are switched on (guests can look around but cannot add reminders). Give the reviewers a **test Google account** (create a new Gmail account just for this; any Google account starts a free 30-day trial automatically) with its email and password, and the steps: open the app, tap **Sign in with Google**, choose that account. If everything is still unlocked for guests at the time of upload, answer **All functionality is available without special access** instead. Never put the password in this repository.

### Content rating (IARC questionnaire)
- Category: **Reference, News, or Educational** is not right; choose **"All other app types"**.
- Violence, sexuality, language, controlled substances, gambling: **No** to all.
- Users can interact or share content: **No** (feedback goes only to the developer).
- Shares the user's location: **No**.
- Digital purchases: **No** while the app is free. **Yes** once the paid plan (Google Play Billing) is added.
- Expected rating: Everyone / 3+.

### Target audience and content
- Target age group: **18 and over** (health guidance for adults; the Body plans include age groups, but the app is not made for children).
- Appeals to children: **No**.

### Health apps declaration
- Health features: **Physical activity and fitness**, **Nutrition and weight management**, **Mental health and wellness (general)**, **Habit tracking / reminders**, **Health measurements entered by the user** (vitals).
- Not a medical device; no diagnosis or treatment. The app says its content is general guidance, not medical advice.
- Health Connect: **not used**.

### Data safety
- Does the app collect or share user data? **Yes** — because of ads (the Google Mobile Ads SDK).
  - **Device or other IDs** (advertising ID): collected and shared, for **Advertising or marketing**; not processed ephemerally; collection is required for ads (people can refuse Advertising in the app's cookie settings).
  - **App activity → App interactions** and **App info and performance → Diagnostics**: collected by the ads SDK for ads and analytics of ads.
  - **Approximate location**: may be derived from the IP address by the ads SDK, for advertising.
- Everything the person enters (health readings, routines, reminders, choices): **stays on the device** for guests. For people **signed in with Google** it is also **saved to their account in the cloud (Firebase)** so it can be restored on a new phone. Declare: **Health and fitness → Health info** and **Fitness info**, and **App activity** if you list reminders there — **collected, not shared**, optional (only when signed in), purpose **App functionality** (also tick **Account management** for the sign-in). Also declare **Personal info → Email address, Name** (sign-in and trial), purpose **App functionality / Account management**.
- Feedback form: **name and message** are sent to the developer when the person submits feedback — **Personal info → Name**, **Messages → Other in-app messages**: collected, not shared, optional, for **App functionality / Developer communications**.
- Data encrypted in transit: **Yes** (HTTPS).
- People can ask for data deletion: **Yes**. In the app: menu → **Backup & Restore → Delete my cloud data** removes the cloud copy, and **Delete my account** opens the account deletion page. On the website: the profile icon → **Delete my account**. Web link to enter in Play Console (Data safety → Data deletion, and App content → Account deletion): **https://ayubase6.com/delete-account.html**. It deletes the cloud copy, the trial record (name, email, trial start date) and the Firebase sign-in record. On-device data is removed by clearing the app's data or uninstalling; feedback through the Feedback form.
- Data types for signed-in people, add: **Personal info → Name** and **Email address** (from Google sign-in and the trial record; collected, not shared, for **App functionality** and **Account management**; deletable), and **Health and fitness / App activity** data saved in the cloud copy (collected, not shared, for **App functionality**, optional, deletable).
- Privacy policy wording to add: *"If you sign in with Google, AyuBase6 saves a copy of your app data (reminders, health records and settings) in your own account on Google Firebase, so you can restore it on a new phone. Only you can read it. You can delete it any time from the menu (Delete my cloud data). Guests' data never leaves the phone."*
- Check Google's current "Mobile Ads SDK data disclosure" page before submitting; it lists exactly what the ads SDK collects.

### Exact alarms (`SCHEDULE_EXACT_ALARM`)
Reason, if asked: *"AyuBase6 is a reminder app. People set reminders for exact times (their own reminders, routine activities, water, eye breaks). Exact alarms are needed so each reminder arrives at the minute the person chose. The permission is requested in the app with an explanation, and the app still works without it (reminders may then be a few minutes late)."*

### Notifications (`POST_NOTIFICATIONS`)
Used only for the reminders the person turns on.

### Foreground services, background location, SMS, contacts, files
**Not used.**

## Testing (new personal developer accounts)
- A **closed test** must run before production: currently at least **12 testers**, opted in for **14 days in a row** (check the current rule in Play Console).
- Create a closed testing track, add testers by email list or a Google Group, share the opt-in link, upload the bundle.
- After 14 days, apply for production access in Play Console (Dashboard → "Apply for production").

## After going live
- The website's Get the app can point to the Play Store, and the in-app update card can open the Play page (small change; ask Claude).

## Account deletion (Play requirement for apps with sign-in)
- In-app path: menu → Backup & Restore → **Delete my account** (opens https://ayubase6.com/delete-account.html). Web link for the Console: the same address.
- The page signs the person in with Google again, then deletes the cloud copy (`users/{uid}/backup/*`), the trial record (`trials/{uid}`) and the Firebase user. Needs the Firestore rules in `firebase/firestore.rules` published (owner may delete `trials/{uid}`).
- Known trade-off: someone can delete the account and sign in again for a new 30-day trial. Once Google Play Billing is in, Play limits a free trial to one per Google account.

## Before the first upload (checklist)
1. Publish `firebase/firestore.rules` in the Firebase console (Firestore Database → Rules), including the trial-record delete rule.
2. `privacy.html` (updated 02-Dec-2026) lists sign-in, cloud saving, the trial record and account deletion; Data safety answers match it.
3. Raise `play/version.properties` code; run the publish workflow; take the `.aab` artifact.
4. Add the test Google account details in App access (if guests are locked).
5. Closed test (check the current tester and day requirement), then production.
6. Payments: not built. Create the subscription (₹365 a year, 30-day free trial) in Play Console and add Play Billing in the app before charging; until then the app is free.
7. Keep the website's Download App tab (APK) until the moment the Play listing is live, then point it to the Play Store link.
