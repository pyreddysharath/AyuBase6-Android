# Gifted access: the `grants` collection

One document per person, in the Firestore collection `grants`. You edit these in the Firebase console. The app only reads them.

**Document ID**: the person's Gmail address, in lower case, with no spaces. Example: `name@gmail.com`. Do not use Auto-ID.

## Fields

| Field | Type | Required | Valid values | Meaning |
|---|---|---|---|---|
| `plan` | string | yes | `premium`, `trial`, `guest` (capitals do not matter) | What the person gets. See below. A missing plan counts as `premium`. Any other text is ignored. |
| `startDate` | timestamp | no | a date and time | The row starts to apply on this moment. Leave the field out to apply at once. |
| `expiryDate` | timestamp | no | a date and time | The row stops applying on this moment. Leave the field out for no end (permanent). |
| `days` | number | no | a whole or part number of days, e.g. `60` | The row also runs for this many days, counted from `startDate` (or, with no `startDate`, from the day the account's free trial started). With both `expiryDate` and `days`, the later end wins. Leave it out if not needed. A missing, zero, negative or non-number value is ignored. |
| `note` | string | no | any harmless text | Your own reminder. The app ignores it. Do not write anything private: the person's phone can read their own row. |

Dates must have the type `timestamp` (pick the date from the calendar box; there is no format to type). A date saved as text is ignored. The console does not accept an empty date: delete the field instead of leaving it blank.

## What each plan does

| `plan` | Result in the app |
|---|---|
| `premium` | Full access: all reminders and alarms. Shown as **Premium**. With `expiryDate`, it ends on that date and the person goes back to their normal trial or free state. |
| `trial` | A custom free trial. Everything is on until `expiryDate`, with the days left counted down to it. For example, set `expiryDate` 60 days ahead to give 60 days. Without `expiryDate`, the normal 30-day trial applies. |
| `guest` | The guest allowance only (nothing), even if the person has trial days left. Locked switches show a lock. Use it to end a trial early, or to test the guest view on your own account. With `expiryDate`, it applies only until that date. (The old value `free` still works and means the same.) |

Locking is on for guests (not signed in, or plan `guest`): every reminder switch shows a lock and nothing rings. An ended trial is not locked yet, until Play billing exists.

## Examples

| Document ID | plan | startDate | expiryDate | Result |
|---|---|---|---|---|
| `mom@gmail.com` | `premium` | (none) | (none) | Permanent Premium |
| `friend@gmail.com` | `premium` | 1 Dec 2026 | 31 Dec 2026 00:00 | Premium for December |
| `colleague@gmail.com` | `trial` | (none) | 15 Feb 2027 00:00 | Free trial until 15 February 2027 |
| `person@gmail.com` | `guest` | (none) | (none) | Guest allowance only, for good |

## Notes about the trial itself

The `trials` collection holds one row per account, made by the app, with the account's `email` and its trial `start` date. You can edit `start` in the console to move the trial: a later date extends it, a date more than 30 days ago ends it.

## A reminder row inside the database (optional)

Firestore has no built-in notes. If you want a reminder inside the console, add a document in `grants` with the Document ID `_readme` and one string field, for example `plan_values` = `premium = full access; trial = custom trial until expiryDate; guest = guest allowance only`. The app never reads `_readme`, because no email can match that ID.
