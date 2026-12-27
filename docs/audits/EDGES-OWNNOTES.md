# Edge cases: notifications in the app's own look

Reviewed 27 December 2026 on branch `ownnotes`. Paths are under `android/app/src/main/java/app/relay/`. The look is made in `work/Woven.kt`, the words in `work/Notifier.kt`, calls in `calls/Phone.kt`.
A row is closed by the named test, by a step on the virtual phone (`shade:...`), or it says why it cannot be triggered here.

## What is said, and to whom

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| Own content of a hidden chat or at "Nothing" | says what the words of the notification say, never more | right | `everyKindAtEveryLevel` reads small, large and coming-down content too |
| Locked screen that hides private content | the public version has its own content: what it is, never who | right | `messagesHangOnAThreadAndStayAConversation`, `everyKindAtEveryLevel` |
| Colour of the caller or writer when the name is hidden | the app's own colour and sign, no face | right | `everyKindAtEveryLevel` |
| Missed call without a name | sign of a missed call, no face, nothing to call back with | right | `aMissedCallNamesNobodyWhereNothingMayBeSaid` |
| Waiting call on a locked screen | "Contact" | right | `aWaitingCallNamesNobodyOnALockedScreen` |
| Voice of a hidden chat in the player outside the app | no name | right | `theControlsOutsideTheAppKeepTheNameOfAHiddenChat` |
| Recorded call of a hidden chat in the player outside the app | no name, the app's own colour | right | `outsideTheAppARecordedCallPlaysInTheAppsLook` |

## Messages

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| Android needs the messages for conversations, cars and watches | the data stays beside the own content | right | `messagesHangOnAThreadAndStayAConversation` |
| Answer in the notification | only Android's own button can open the field, so "Reply" and "Mark as read" stay Android's | cannot be ours | `aMessageIsAnsweredFromTheNotification` |
| Answer was written | hangs on the thread as "You" | right | `aMessageIsAnsweredFromTheNotification` |
| More messages than fit | the last five; with a photo two; with very large letters three | right | `everyKindAtEveryLevel`, `picturesByDayAndNight` |
| More than 99 unread | "99+" | right | CANNOT: a virtual phone would need a hundred messages for one word; the line is in `content()` |
| Photo that is a long strip | cut so that it stays readable | right | `aPhotoIsInTheLargeContent` |
| Photo that cannot be read | the words without a picture | right | `photosShowSmallVoiceSaysHowLong` |
| Message edited, deleted, app started anew | the content is made anew with the message | right | `editedDeletedAnsweredAndAfterARestart` |
| Several chats | one summary, each chat with a knot in its colour | right | `severalChatsInOneSummary` |
| Lines of a closed group in the panel | Android draws them itself from title and words | cannot be ours | CANNOT: Android offers no content of its own for these lines |

## Look

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| Emoji in a title | written in Android's letters, so that it keeps its colours | right | `titlesAreInTheAppsLettersUnlessTheyHoldAPicture` |
| Title in Tamil, or from right to left | drawn, begins at the right side | right | `titlesAreInTheAppsLettersUnlessTheyHoldAPicture` |
| Very long name | ends with three dots, the button and the count stay | right | `titlesAreInTheAppsLettersUnlessTheyHoldAPicture`, `picturesByDayAndNight` |
| Screen reader | the drawn title carries its words | right | `messagesHangOnAThreadAndStayAConversation` |
| Small phone, large letters | the letters grow only as far as there is room, nothing that matters goes | right | `onASmallPhoneWithLargeLetters` |
| Tablet | the same content, wider | right | `onATablet` |
| Night begins while a notification stands | from Android 12 on the colours follow by themselves; before that messages are made anew | right | `theNightReachesAMessageThatStands` |
| Letters made larger while a message stands | made anew, quietly | right | `largerLettersReachAMessageThatStands` |
| Drawing fails, no memory | Android's own look with the same words and buttons | right | `theLookNeverCostsTheMessage` |
| Android up to 11 draws no frame around own content | paper, name and time are the app's | right | `onAndroid11` |

## Buttons

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| Own button in the panel and coming down | does what it says | right | `theOwnButtonsDoWhatTheySay`, `shade:kinds` |
| Android's second row of the same buttons | is not there | right | `theOwnButtonsDoWhatTheySay`, `shade:kinds` |
| Watch | knows the buttons all the same | right | `aReminderFromSomebodyRingsHereAtSixWhileTheirPhoneIsOff` |
| Bar of a download | the app's own; Android's does not stand beside it | right | `picturesByDayAndNight`, `shade:kinds` |

## Calls

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| Second call while one runs, Android 12 and later | Android refused the note; nobody saw it outside the page of the call | wrong | repaired: `androidTakesTheNoteOfASecondCall`, `shade:waiting` |
| Call on hold | the notification said "Call in progress" and its clock ran on | wrong | repaired: `aHeldCallSaysSoOutsideTheApp`, `shade:onhold` |
| Both begin to hear each other after the note was made | the note never showed how long the call lasts | wrong | repaired: `theNoteOfTheCallHearsOfItsClockAndOfAHold`, `shade:ended` |
| Answered call whose note is made once more | is not announced again as one that rings | right | `shade:panels` |
| Page of a call opens before the database answers | began with a stranger's face and colour, seen on Android 15 | wrong | repaired: `thePageBeginsWithTheFaceOfTheNote`, `shade:locked` |
| Rings for a while, nobody touches it | it stays over the other app | right | `shade:headsup` |
| Pushed up or aside while it rings | rings on, stays in the panel | right | `shade:panels` |
| Message, large or coming down, Android 12 and later | no "Reply" and no "Mark as read": Android leaves buttons out beside an own content | wrong | repaired: Android draws these two; `aMessageIsAnsweredFromItsNote`, `noNoteLosesItsButtons` |
| Note folded or coming down, small phone, largest letters | fixed words ended in dots ("Messages and calls arrive ov...") | wrong | repaired, short words there and the whole sentence where it is large: `whatTheAppSaysIsNeverCut`, `whatTheAppSaysIsNeverCutOnASmallPhone` |
| Two chats stand there, one is answered or read | the note of the other one, unread, vanished with it: Android takes every line of a group away with its head | wrong, older than these notes | repaired, the head goes after the last chat: `severalChatsInOneSummary`, `answeredInTheNote`, phone step `msgchats` |
| Answered in the note | the own answer stood there twice, and the note stayed after the chat was read: Android keeps a note that goes within half a second | wrong, older than these notes | repaired, it goes after three seconds: `answeredInTheNote`, phone steps `msgreply`, `msgchats` |
| A photo without words, three photos, a video, a voice message, a file, a photo to be seen once | from Android 12 on the note that comes down and the large one showed a small picture and no word | wrong, older than these notes | repaired, the words of the chat list stand before the picture: `whatCameIsSaidInWords`, phone step `msgphoto` |
| What of a message is not the app's own, Android 12 and later | Android draws the large note, the one that comes down, the frame around every note and the round sign in it; the app gives colour, sign, face and words. The small note is the app's own | right | an own content there would cost "Reply", "Mark as read" and the place among the conversations: `aMessageIsAnsweredFromItsNote`, `messagesHangOnAThreadAndStayAConversation` |
| When a message came, small note, Android 12 and later | nothing said it: Android writes the time only around the large one | wrong | repaired: the time of the newest message stands behind the name, the name gives way: `theTimeIsNeverCut`, `theTimeIsNeverCutOnASmallPhone`, `theTimeStandsThereOnce` |
| A note is made anew hours later (night, an answer) | the small note, also the hidden one, keeps the time of the message; Android's own line around the large one says "now", as before | right | `aNoteMadeAnewSaysNothingNewer` |
| Title of the app's own that needs the whole small note | it stands whole and the time is left out | right | `whatTheAppSaysIsNeverCut` |
| A small message is opened by night | the face turned from dark to light | wrong | repaired, one picture of it: `theFaceStaysTheSameWhenItOpens` |
| Answer in the note could not be sent | the small note says why in a few words, the large one and the data of the note in a whole sentence; it never sends the person to a chat that does not tell | right | `aMessageIsAnsweredFromTheNotification`, `whatTheAppSaysIsNeverCutOnASmallPhone` |
| A message of the chat is edited or runs out while the answer from its note is on its way | the note was made anew without the answer | wrong | repaired, the answer stays under what is true now: `answeredInTheNote` |
| The moment after "Send" in the note, Android 12 | Android first draws the note without the answer and up to two seconds later with it ("You: ..."), then it goes: seen in pictures of a slow virtual phone | right | `answeredInTheNote`, phone step `two:msgreply` |
| Missed call, shared location or download beside "Ready to receive", Android 15 | folded into a grey line of Android's, "Call back" and "Stop" two touches away, seen on the phone | wrong | repaired, every note names a group: `noNoteIsFoldedAway`, `shade:alone` |
| Several chats, their summary, and everything read | the chats and their summary stay one group, no empty head is left | right | `severalChatsInOneSummary`, `shade:alone` |
| Three photos sent together | they are one message: the note says "Photo", as the chat list does, and shows the first one | right | `whatCameIsSaidInWords`, phone step `two:msgphoto` |
| A call on hold, Android 8 to 11, on a watch or read aloud | the data of the note said "Ongoing call" whatever the call did | wrong, older than these notes | repaired, the same words as the note shows: `theDataSaysWhatTheNoteShows` |
| Two answers in one chat within three seconds | the end of the first would have taken the note away under the second, which was not shown | wrong in the first repair | repaired, both stand there and the last one ends it: `answeredInTheNote` |
| The app is ended within the three seconds | the answer is sent and the chat is read; the note stands until the next message of this chat, its opening or the next start of the app | bearable | `Notifier.left`, `answeredInTheNote` |
| A new message comes while an answer is sent from the note | it stays, unread | right | `answeredInTheNote` |
| Every kind with buttons, Android 11 to 16 | buttons are there in what Android builds | right | `noNoteLosesItsButtons`, `noCallLosesItsButtons` |
| Several chats stand there when the night begins, Android 8 to 11 | all are drawn anew | right | `theNightReachesEveryMessageThatStands` |
| Running call beside another note of the app, Android 15 | folded into one line with "Ready to receive": no clock, no button to end it, seen on the phone | wrong | repaired: `aNoteOfACallIsNeverFoldedAway`, `shade:ended` |
| Running call pushed aside | stays | right | `shade:ended` |
| Phone lies dark and locked | lights up, the page of the call fills it, answered without the code | right | `shade:locked` |
| A picture far taller than wide, such as a photographed page | Android made a strip as thin as a thread of it in the large note; the upper part goes there now | `NotifyLevelsTest.ofAVeryTallPictureTheUpperPartShows` |
