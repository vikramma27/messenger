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
| Waiting call (second call) on a locked screen | same: public with name | wrong | repaired the same way (no test: needs a call in progress); triggered: `OutsideEdgesTest.aWaitingCallNamesNobodyOnALockedScreen` |
| First notification of a call service (before the database is asked) | `CallService` used the caller's name even in a hidden chat | wrong | repaired: no name until the full one replaces it (read in code; not testable without a real service start); triggered: `OutsideEdgesTest.theFirstSignOfACallNamesNobody` |
| Missed call | `Phone.kt` missed(): base() with public "Missed call"; hidden or Nothing: no name | right | read in code; `OutsideEdgesTest.aMissedCallNamesNobodyWhereNothingMayBeSaid` |
| Share sheet and launcher shortcuts | `offer`/`shortcut`: never for a hidden chat; `forget` removes chats when hidden | right | read in code; `OutsideEdgesTest.aHiddenChatLeavesTheShareSheet` |
| Recent apps picture with the app lock | Android 13 and later: not taken. Android 8-12: it was taken | wrong on 8-12 | repaired: the window is secure while the app is away (onPause, onUserLeaveHint) and ordinary on return, so screenshots inside stay possible; `CallLooksTest.theRecentAppsPictureHidesWithTheLock` proves the flag. Unproven: whether every maker's launcher takes its picture after onPause; needs Android 8-12 phones |
| Call page over a locked phone | showed the name and face, also for a hidden chat | wrong | repaired: a hidden chat's call (and any call ringing at "Nothing") shows "Contact" without face or colour until the phone is unlocked, also a waiting call and the small window; the page follows the lock (unlock broadcast, KeyguardManager listener on 13+); `CallLooksTest.aHiddenChatsCallOverALockedPhone`. Unlocking while the page is open needs the emulator |
| Widgets | the app has none | right | CANNOT: the app has no widget, so there is nothing to give anything away |

## Message notifications compared with what people know

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| Several messages of one chat | MessagingStyle, last 8 unread, count on the icon | right | `NotifyLevelsTest.editedDeletedAnsweredAndAfterARestart` |
| Several chats | each its own, grouped by Android only after four, no summary | wrong | repaired: summary "N new messages from M chats" with a line per chat as far as the level allows; `severalChatsInOneSummary` |
| Photo | text "Photo" only | better possible | repaired: small picture (the photo once it is on the phone, else its preview); never for a view-once photo, never at Who or Nothing; `photosShowSmallVoiceSaysHowLong` |
| Voice message | "Voice message" | better possible | repaired: "Voice message (0:12)"; same test; `photosShowSmallVoiceSaysHowLong` |
| Edited on the other side while shown | kept the old words | wrong | repaired: shows the new words without a sound (one line in `core/Inbox.kt`); `editedDeletedAnsweredAndAfterARestart` |
| Deleted on the other side while shown | the whole notification went, other unread messages too | wrong | repaired: its words go, the notification stays for the other unread messages; same test; `editedDeletedAnsweredAndAfterARestart` |
| Read here or on another phone | cancelled through Event.Quiet | right | covered by existing `SafetyAppTest` and the summary test; `editedDeletedAnsweredAndAfterARestart`, `SafetyAppTest.aHiddenChatGivesNothingAwayOutside` |
| Own reply from the notification | cancelled at once | better possible | repaired: the answer shows as own line while it is sent, then the chat is read; same test; `editedDeletedAnsweredAndAfterARestart`, `SafetyAppTest.aMessageIsAnsweredFromTheNotification` |
| Reply without a connection | `Chats.send` stores and queues | right | existing `SafetyAppTest.aMessageIsAnsweredFromTheNotification` covers the sending |
| Reply to somebody who blocked or left | "Your answer was not sent" | right | `SafetyAppTest`; `SafetyAppTest.aMessageIsAnsweredFromTheNotification` |
| Notification for the open chat | `onScreen` | right | `OutsideEdgesTest.theChatInSightShowsNoNotification` |
| Mention in a muted group | muted unless named | right | read in code; `OutsideEdgesTest.aMutedGroupSpeaksUpOnlyWhenNamed` |
| After a restart of the phone | Android forgets all; the app showed nothing until the next message | wrong | repaired: unread chats shown again quietly at BOOT_COMPLETED; same test; an update of the app forgets them too: shown again as well; `OutsideEdgesTest.unreadChatsAreShownAgainAfterARestartAndAfterAnUpdate` |
| Hidden chat at "Nothing" | no notification at all | wrong (owner) | repaired: "New message" like every chat; `everyKindAtEveryLevel` |
| Bubbles | not offered | right (owner's decision) | CANNOT: not a feature of this app, by the owner's decision |
| Default "Who and what" and the switch on the lock page | `Settings.kt:23`, `ui/AppLock.kt:115` | right | `SafetyAppTest`; `NotifyLevelsTest.everyKindAtEveryLevel` |

## Calls, sounds, background, permissions, lock: not changed this round

| Case | What happens now | Verdict |
|---|---|---|
| Video call on hold, connecting, reconnecting or without picture of the others | `calls/CallScreen.kt` hid the buttons and names after 4 s whenever somebody was filmed: no visible way to end a held call | wrong | repaired: they step aside only in a running call with a picture of the others, never with a screen reader; `CallTest.theButtonsStayOnHoldAndForAScreenReader` |
| Sound files of the finished app | `raw/v_*`, `r_*`, `turn` looked up by name; kept by `res/raw/keep.xml` (from merged) | right | channels hold the sound by name (`android.resource://.../raw/v_loom`), which Android resolves when it plays, so channels made while the file was missing sound again after the update: no new channel round. Not checked on a device; PHONE: whether a channel made while the file was missing sounds again is heard only on a phone; that every voice is in the app: `SoundsTest.everyVoiceIsThere`, in the finished one: `proofs:sounds` |
| Receivers, services, provider of this area in the finished app | declared in the manifest, so the shrinker keeps them; no names looked up at run time in `work/` or `calls/` | right | read in code; the finished app runs on the virtual phone: e2e:asleep, e2e:later, e2e:reboot |
| Asked to play over the call while the call is small | `TableInvite` drawn only on the full call page: nothing seen in the chat list | wrong | repaired: the line at the top says "Host wants to play Homeward" with Not now and Join for as long as the ask stands; `CallTest.theAskIsSeenEverywhereAndAnswered` (words), picture test `CallLooksTest.theAskOnTheLineAndInTheSmallWindow` (light, dark, large text) |
| Asked to play with the app in the background | nothing | wrong | repaired: notification of the games kind with sound and Join; goes when answered, taken back or the call ends; a hidden chat or "Nothing" says only "A game in your call"; same test and `anAskTakenBackOrEndedGoes` |
| Asked to play in the small window | nothing | wrong | repaired: the word "Asked to play"; same picture test; `CallLooksTest.theAskOnTheLineAndInTheSmallWindow` |
| The one who asked | heard nothing back | wrong | repaired: the table's strip says "Contact is coming" or "Contact: not now"; `theAskIsSeenEverywhereAndAnswered` |
| The asker leaves the table before anybody came | the ask stayed on the other phones | wrong | repaired: taken back; `anAskTakenBackOrEndedGoes` |
| Two asks that cross | each phone took the other's ask: both waited at different tables | wrong | repaired: both keep the table with the smaller name; `twoAsksThatCrossMeetAtOneTable` (with one side on hold) |
| Somebody who joins later | gets the ask when the connection is up (`Calls.kt` up()) | right | read in code; `CallTest.whoJoinsLaterIsAskedToTheTableToo` |
| The other side has an older app | the answers are new signals that old apps ignore: the asker simply hears nothing back | right | `CallTest.wordsOfANewerAppDoNotDisturbTheCall` |
| Screen sharing stopped from Android's own bar | `Calls.share` callback | right | proven: `CallTest.sharingStopsWhenTheCallEnds` |
| Screen sharing when the call ends | the room closes the capture | right | same test; `CallTest.sharingStopsWhenTheCallEnds` |
| A third person added to a video call | rings as video, sees both | right | `CallTest.aThirdPersonJoinsAVideoCall` |
| Sharing refused by Android, or more than the allowed people | note on the call page | right | read in code; refusal needs the emulator; `OutsideEdgesTest.sharingThatCannotBeginIsSaid` |
| Ringing while a SIM call is on | `Calls.kt:560` soft tone | right (read in code); `CallTest.duringAPhoneCallItRingsSoftly`, `OutsideEdgesTest.anOrdinaryCallOfThePhoneIsNoticed` |
| Do not disturb, silent, vibrate | `Phone.kt` ring() respects them | right (read in code); `OutsideEdgesTest.aCallIsHeardWhenItsToneIsGoneAndSilentWhereSilenceIsWanted` |
| Ringtone gone or unreadable | falls back to the app's own voice | right (read in code); `OutsideEdgesTest.aCallIsHeardWhenItsToneIsGoneAndSilentWhereSilenceIsWanted` |
| Doze, battery saver, makers that end apps | foreground link service plus a 15-minute check; onboarding asks to be left out of battery saving | not checked, needs a real phone; in Doze a message and a call arrive: e2e:asleep; PHONE: makers that end apps in their own way show it only on their phones |
| Reboot, app update, changed clock or time zone | `work/LinkService.kt` BootReceiver restarts the link, reminders, plans | right (read in code); `OutsideEdgesTest.unreadChatsAreShownAgainAfterARestartAndAfterAnUpdate`, `TogetherAppTest.aReminderFromSomebodyRingsHereAtSixWhileTheirPhoneIsOff`, e2e:reboot |
| Force stop | Android allows nothing until the app is opened | right, as Android wants; CANNOT: Android itself lets nothing of a force-stopped app run until it is opened again |
| Headset, car, switching networks, screen sharing, lost camera | covered by `CallTest` on branch build-calls | not checked again; `CallTest.lostConnectionComesBack`, `theScreenIsShared`; PHONE: a headset and a car can only be tried with real ones |
| Permissions refused for good or taken away during a call | `CallScreen.kt` note with "Open settings" | not checked, needs a real phone; `CallLooksTest.aRefusedCameraOrMicrophoneIsSaidWithTheWayToTheSettings` |
| App lock with code, fingerprint, phone lock | `ui/AppLock.kt`, `LockTest` | not checked again; `LockTest.aCodeOfOnesOwn`, `guessingMakesOneWait`; the finger: proofs:fingerprint |
| The line to the service has died without a word while the phone slept, and a wake-up comes | what was still being asked over the dead line held the new one up for up to 40 seconds | wrong | given up at once, and an attempt that hangs after 10 seconds; `WakeTest.aWakeUpOverALineThatDiedUnnoticedOpensANewOne`, `whatWasAskedOverADeadConnectionIsGivenUpWithTheLine`, `aWakeUpGivesAnAttemptUpThatHangs` |
| A chat is hidden while its last notification still stands | the notification kept the name and the words | wrong | written again without both; `OutsideEdgesTest.aHiddenChatLeavesTheShareSheet` |
| A chat is hidden in the moment its entry for the share sheet is being drawn | the entry came back after it had been taken away | wrong | looked at once more right before it is offered; `OutsideEdgesTest.aHiddenChatLeavesTheShareSheet` |
| A ringing call is seen only as the line at the top | the line opened the call page and nothing more | better | Decline and Accept on the line; `CallLooksTest.aRingingCallIsAnsweredFromTheLine` |
| Another app holds the microphone when a call begins (before Android 10 only one app gets it) | WebRTC asked a second time, tripped over its own mark and ended the app | wrong | the call goes on, the page says that the others cannot hear you yet, and the microphone is asked for every 3 seconds until it is there; `MicrophoneTest.aRefusedMicrophoneIsAskedForAgainAndRunsWhenItIsFree`, `CallTest.whoCannotBeHeardIsToldAndTheCallGoesOn`; phone step `e2e:call` on Android 8 |
| The microphone cannot even be opened | every later try was refused as "called twice" | wrong | opened anew each time; `MicrophoneTest.aMicrophoneThatCannotBeOpenedIsOpenedAnewNextTime` |
| The phone cannot play the sound of a call | silence, and the next person who joined would have ended the app | wrong | the call ends and says why, with "Call again"; `CallTest.aCallThatCannotBePlayedEndsAndSaysWhy` |
| The names under the buttons of a call: long ones, large text, a narrow phone | "Stop video" stood in two lines, "Speaker" lost its last letter to a second one, "End" stood lower than the others | wrong | one size, one line and one height for the whole row; `CallLooksTest.everyButtonAndItsNameAreWholeWithTheLargestText` |

## Who speaks, and writing during a call (25 December 2026)

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| Who speaks in a video call | a thread as wide as the voice above the buttons, out of the name on each tile of a group, on the own corner; for a screen reader "Contact is speaking" | new | `CallWordsTest.theSpeakerIsSeen` |
| The small window over other apps | the name of whoever speaks, their tile framed | new | `CallWordsTest.theSmallWindowShowsWhoSpeaks` |
| A knock, a door, a cough | not taken for speech: it needs a quarter of a second | right | `VoiceTest.oneKnockIsNobodyAndAPauseBetweenTwoWordsIsStillThem` |
| A pause between two words | the same person still speaks | right | `VoiceTest.oneKnockIsNobodyAndAPauseBetweenTwoWordsIsStillThem` |
| The other's voice out of the own loudspeaker | not shown as one's own speaking | right | `VoiceTest.anEchoFromTheLoudspeakerIsNotOnesOwnVoice` |
| The sound stops coming (lost line, mute, hold) | nobody speaks | right | `VoiceTest.whoCannotBeHeardDoesNotSpeak` |
| Sound of an unknown form, or a buffer that says more than it holds | left alone, no crash | right | `VoiceTest.soundOfAnotherKindIsLeftAlone` |
| One person cannot speak | writes on the call page; the call goes on, the other answers by voice or in writing, all of it is in the chat | new | `CallWordsTest.oneSpeaksAndTheOtherWrites`; new:writecall |
| Written while nobody looks at the buttons | stands over the picture as long as it takes to read, then goes; still in the exchange | new | `CallWordsTest.whatComesStandsAsLongAsItTakesToReadAndGoes` |
| Back while writing | closes the line, not the call page | right | `CallWordsTest.aTouchOnTheWordsLeadsToTheAnswer` |
| The call ends, or the phone is turned, while words are half written | turned: they stay; ended: they wait in the chat behind what was begun there before, and the page says so | right | `CallWordsTest.wordsBegunWaitInTheChatWhenTheCallEnds` |
| The phone is locked under the call | only that something was written, with "Unlock"; it is not said to be read; an answer can be written | right | `CallWordsTest.nothingWrittenIsShownOverALockedPhone` |
| A hidden chat, or the app's own lock | only that something was written | right | `CallWordsTest.aHiddenChatAndTheAppsOwnLockKeepTheWords` |
| Older messages of this chat are unread | they are not marked as read by the call | right | `CallWordsTest.whatWaitedUnreadBeforeTheCallIsNotSaidToBeRead` |
| Somebody was added to the call | said above the line: only the person of this chat reads it | right | `CallWordsTest.whoWasAddedDoesNotGetTheWordsAndThatIsSaid` |
| Blocked, left, or only admins may write | writing is not offered | right | `CallWordsTest.whoCannotWriteIsNotOfferedIt` |
| Small phone, lying down, large text, tablet, keyboard open | words, voice and buttons do not cover each other | right | `CallWordsTest.onTheNarrowestPhone`, `lyingDown`, `withLargeText`, `onATablet` |
| The phone is at the ear when something is written | a soft sound at the ear; not marked as read, and it waits until the screen can be seen | new | PHONE: a virtual phone has no sensor for the ear |
| Their camera is off, on the narrowest phone | their sign lay a little under one's own small picture | wrong | the sign is as large as the room beside the picture lets it be; `CallWordsTest.theirFaceIsWholeOnTheSmallestPhone` |
| At a table, a camera is on and its first picture is not there yet (just opened, or come back to) | the place was pure black | wrong | their mark lies under the film, as large as with the camera off, and is not read out a second time; `TableRoomTest.beforeTheFirstPictureTheMarkIsThere`, `beforeTheFirstPictureInTheDark`, `beforeTheFirstPictureLyingDown` |
| At a table, the other face is made large on a phone with one way for the sound | of one's own name only three dots were left beside the button to hang up | wrong | the name stands above the button; on a low picture only the sign of the seat is left; `TableRoomTest.myNameIsWholeBesideALargeFace`; `TableRoomTest.myNameIsWholeBesideALargeFaceOnALowPhone` |
| Their camera is off and one begins to write | the panel with the keyboard lay over the lower half of their face | wrong | it stands in the middle of what is left, smaller if need be; `CallWordsTest.theirFaceIsWholeWhileOneWrites`; `CallWordsTest.theirFaceIsWholeOnTheSmallestPhone`; `CallWordsTest.theirFaceIsWholeOnATablet` |
| One's own small picture stands at the buttons and one begins to write | it would stand where the words are; it goes to the top for so long and comes back to its corner | new | `CallWordsTest.onesOwnPictureLeavesTheRoomToTheWords` |
| One's own small picture is pulled about in a video call, on a small phone that lies down | there was no lower place for it: pulling it ended the call page | wrong | now it stays at the top there. Elsewhere it keeps above the buttons, however high they stand, and finds its corner again when the page is turned | `CallLooksTest.onesOwnPictureGoesToAnyCornerLyingDown`, `CallLooksTest.onesOwnPictureGoesToAnyCorner`, `CallLooksTest.onesOwnPictureGoesToAnyCornerOnTheNarrowestPhone` |
| The keyboard opens over the page of a call | the line to write in stands right over it, the head of the page stays | wrong | Android pushed the page up and the page made room as well: an empty strip as high as half the keyboard, the head out of sight. Now the page says that it makes the room itself: `CallWordsTest.everyPageMakesRoomForTheKeyboardItself`; with the real keyboard `new:writecall` measures it |
| A game that one person can begin (Hushword, Twofold) is chosen in a call while the other is still rung | the table began at once, without them: "This game began without you" | wrong | repaired: it waits for everybody who is in the call or still rung, and never starts by itself for one; `CallTest.aTableWaitsForWhoIsStillRung` |
| The one who chose a game in a call goes to another app before the others sit down | the page of the table slept, and with it the start: the others waited until that person came back | wrong | the app starts it, not the page, and tries again when the service cannot be reached; `CallTest.theTableStartsWithoutThePageOfWhoSetIt`, on two phones `twofold:call` |
| Who has not sat down hangs up, while the others sit | the table begins with those who are left | new | `CallTest.theTableStartsWhenWhoDidNotSitLeavesTheCall` |
| A guest reads the page before a game | "You can start now", though only the host can | wrong | "The host can start now."; `GamesTest.theHostLeavesAndAPersonLeavesAndReturns` |
| The Wi-Fi is left at the moment a call rings or is answered: the ring or the answer arrived, but the word of the service that it did is lost | "No connection to the service", also when both talked already or the other phone rang | wrong | repaired: what the other phone does counts more; `CallTest.aLateNoDoesNotEndACallThatRuns`, `aLateNoDoesNotEndACallThatRings` |
| Android ends its own entry of a call because nothing changed there for five seconds (a busy phone; newer versions also while it rings at the other end) | the call was hung up, for both | wrong | repaired: only a person ends a call; the app then looks after the sound itself; `OutsideEdgesTest.androidEndsItsOwnEntryAndTheCallGoesOn`, `androidForgetsACallThatRingsHere` |
| Android does not take the answer, because the phone is busy | nobody looked at what Android said: its entry rang on or was gone, and with it the way to a headset | wrong | repaired: it is told again, and in the end the call runs without its entry; `OutsideEdgesTest.androidIsToldAgainThatBothTalk` |
| The note of a photo is opened before the photo itself is on the phone | Android drew the tiny preview dot for dot: a speck under the word "Photo" | wrong | repaired: the preview is drawn larger, soft but to be recognised; `NotifyLevelsTest.ofAVeryTallPictureTheUpperPartShows` |

## Where the sound goes (28 December 2026)

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| Somebody speaks through Bluetooth or a wired headset | the button showed the right sign, but looked switched off; only the loudspeaker lit it | wrong | it is lit like "Mute" for every way but the phone's own ear piece, in a call and at a game table, and screen readers hear "Bluetooth on": `ProofsCallTest.theSoundButtonIsLitWhileTheSoundGoesElsewhere` |
