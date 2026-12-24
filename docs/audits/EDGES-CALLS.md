# Edge cases: calls, notifications, sounds, background, permissions, app lock

Reviewed 24 December 2026 on branch `edges-calls`. Paths are under `android/app/src/main/java/app/relay/`.
Verdict: right / wrong / better possible. "Repaired" names the test that proves it (all in `NotifyLevelsTest` unless said).

## Privacy: the three ways (hidden chat, phone's lock screen setting, "Who and what / Who / Nothing")

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| Message of a hidden chat, any level | `work/Notifier.kt` talk(): level forced to Nothing; app name, "New message", no person, no shortcut | right | proven at all levels: `everyKindAtEveryLevel` |
| Message at Who / Nothing | Who: name and "New message" per line; Nothing: app name and count | right | `everyKindAtEveryLevel` |
| Message on a locked screen that hides private content | public version "New message" | right | `everyKindAtEveryLevel` checks every public version |
| Reaction, any level, hidden | `reactionWords` | right | `everyKindAtEveryLevel` |
| New status of a favourite | name only, nothing for a hidden chat | right | `everyKindAtEveryLevel` |
| Reminder about a message | `work/Timers.kt` reminderWords | right | `everyKindAtEveryLevel` |
| Scheduled message that could not go out, hidden chat | showed the words of the message at "Who and what" even for a hidden chat | wrong | repaired: words only for a chat that is not hidden; `everyKindAtEveryLevel` |
| Incoming call on a locked screen that hides private content | `calls/Phone.kt` build(): VISIBILITY_PUBLIC with the caller's name and face | wrong | repaired: private, with a public version "Contact" without face; `everyKindAtEveryLevel` |
| Waiting call (second call) on a locked screen | same: public with name | wrong | repaired the same way (no test: needs a call in progress) |
| First notification of a call service (before the database is asked) | `CallService` used the caller's name even in a hidden chat | wrong | repaired: no name until the full one replaces it (read in code; not testable without a real service start) |
| Missed call | `Phone.kt` missed(): base() with public "Missed call"; hidden or Nothing: no name | right | read in code |
| Share sheet and launcher shortcuts | `offer`/`shortcut`: never for a hidden chat; `forget` removes chats when hidden | right | read in code |
| Recent apps picture with the app lock | Android 13 and later: not taken. Android 8-12: it was taken | wrong on 8-12 | repaired: the window is secure while the app is away (onPause, onUserLeaveHint) and ordinary on return, so screenshots inside stay possible; `CallLooksTest.theRecentAppsPictureHidesWithTheLock` proves the flag. Unproven: whether every maker's launcher takes its picture after onPause; needs Android 8-12 phones |
| Call page over a locked phone | showed the name and face, also for a hidden chat | wrong | repaired: a hidden chat's call (and any call ringing at "Nothing") shows "Contact" without face or colour until the phone is unlocked, also a waiting call and the small window; the page follows the lock (unlock broadcast, KeyguardManager listener on 13+); `CallLooksTest.aHiddenChatsCallOverALockedPhone`. Unlocking while the page is open needs the emulator |
| Widgets | the app has none | right | - |

## Message notifications compared with what people know

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| Several messages of one chat | MessagingStyle, last 8 unread, count on the icon | right | - |
| Several chats | each its own, grouped by Android only after four, no summary | wrong | repaired: summary "N new messages from M chats" with a line per chat as far as the level allows; `severalChatsInOneSummary` |
| Photo | text "Photo" only | better possible | repaired: small picture (the photo once it is on the phone, else its preview); never for a view-once photo, never at Who or Nothing; `photosShowSmallVoiceSaysHowLong` |
| Voice message | "Voice message" | better possible | repaired: "Voice message (0:12)"; same test |
| Edited on the other side while shown | kept the old words | wrong | repaired: shows the new words without a sound (one line in `core/Inbox.kt`); `editedDeletedAnsweredAndAfterARestart` |
| Deleted on the other side while shown | the whole notification went, other unread messages too | wrong | repaired: its words go, the notification stays for the other unread messages; same test |
| Read here or on another phone | cancelled through Event.Quiet | right | covered by existing `SafetyAppTest` and the summary test |
| Own reply from the notification | cancelled at once | better possible | repaired: the answer shows as own line while it is sent, then the chat is read; same test |
| Reply without a connection | `Chats.send` stores and queues | right | existing `SafetyAppTest.aMessageIsAnsweredFromTheNotification` covers the sending |
| Reply to somebody who blocked or left | "Your answer was not sent" | right | `SafetyAppTest` |
| Notification for the open chat | `onScreen` | right | - |
| Mention in a muted group | muted unless named | right | read in code |
| After a restart of the phone | Android forgets all; the app showed nothing until the next message | wrong | repaired: unread chats shown again quietly at BOOT_COMPLETED; same test |
| Hidden chat at "Nothing" | no notification at all | wrong (owner) | repaired: "New message" like every chat; `everyKindAtEveryLevel` |
| Bubbles | not offered | right (owner's decision) | - |
| Default "Who and what" and the switch on the lock page | `Settings.kt:23`, `ui/AppLock.kt:115` | right | `SafetyAppTest` |

## Calls, sounds, background, permissions, lock: not changed this round

| Case | What happens now | Verdict |
|---|---|---|
| Video call on hold, connecting, reconnecting or without picture of the others | `calls/CallScreen.kt` hid the buttons and names after 4 s whenever somebody was filmed: no visible way to end a held call | wrong | repaired: they step aside only in a running call with a picture of the others, never with a screen reader; `CallTest.theButtonsStayOnHoldAndForAScreenReader` |
| Sound files of the finished app | `raw/v_*`, `r_*`, `turn` looked up by name; kept by `res/raw/keep.xml` (from merged) | right | channels hold the sound by name (`android.resource://.../raw/v_loom`), which Android resolves when it plays, so channels made while the file was missing sound again after the update: no new channel round. Not checked on a device |
| Receivers, services, provider of this area in the finished app | declared in the manifest, so the shrinker keeps them; no names looked up at run time in `work/` or `calls/` | right | read in code |
| Asked to play over the call while the call is small | `TableInvite` drawn only on the full call page: nothing seen in the chat list | wrong | repaired: the line at the top says "Host wants to play Homeward" with Not now and Join for as long as the ask stands; `CallTest.theAskIsSeenEverywhereAndAnswered` (words), picture test `CallLooksTest.theAskOnTheLineAndInTheSmallWindow` (light, dark, large text) |
| Asked to play with the app in the background | nothing | wrong | repaired: notification of the games kind with sound and Join; goes when answered, taken back or the call ends; a hidden chat or "Nothing" says only "A game in your call"; same test and `anAskTakenBackOrEndedGoes` |
| Asked to play in the small window | nothing | wrong | repaired: the word "Asked to play"; same picture test |
| The one who asked | heard nothing back | wrong | repaired: the table's strip says "Contact is coming" or "Contact: not now"; `theAskIsSeenEverywhereAndAnswered` |
| The asker leaves the table before anybody came | the ask stayed on the other phones | wrong | repaired: taken back; `anAskTakenBackOrEndedGoes` |
| Two asks that cross | each phone took the other's ask: both waited at different tables | wrong | repaired: both keep the table with the smaller name; `twoAsksThatCrossMeetAtOneTable` (with one side on hold) |
| Somebody who joins later | gets the ask when the connection is up (`Calls.kt` up()) | right | read in code |
| The other side has an older app | the answers are new signals that old apps ignore: the asker simply hears nothing back | right | - |
| Screen sharing stopped from Android's own bar | `Calls.share` callback | right | proven: `CallTest.sharingStopsWhenTheCallEnds` |
| Screen sharing when the call ends | the room closes the capture | right | same test |
| A third person added to a video call | rings as video, sees both | right | `CallTest.aThirdPersonJoinsAVideoCall` |
| Sharing refused by Android, or more than the allowed people | note on the call page | right | read in code; refusal needs the emulator |
| Ringing while a SIM call is on | `Calls.kt:560` soft tone | right (read in code) |
| Do not disturb, silent, vibrate | `Phone.kt` ring() respects them | right (read in code) |
| Ringtone gone or unreadable | falls back to the app's own voice | right (read in code) |
| Doze, battery saver, makers that end apps | foreground link service plus a 15-minute check; onboarding asks to be left out of battery saving | not checked, needs a real phone |
| Reboot, app update, changed clock or time zone | `work/LinkService.kt` BootReceiver restarts the link, reminders, plans | right (read in code) |
| Force stop | Android allows nothing until the app is opened | right, as Android wants |
| Headset, car, switching networks, screen sharing, lost camera | covered by `CallTest` on branch build-calls | not checked again |
| Permissions refused for good or taken away during a call | `CallScreen.kt` note with "Open settings" | not checked, needs a real phone |
| App lock with code, fingerprint, phone lock | `ui/AppLock.kt`, `LockTest` | not checked again |
