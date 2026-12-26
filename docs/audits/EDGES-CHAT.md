# Edge cases: in and around a chat (24 December 2026)

Area: writing, sending, answers, changes, deleting, forwarding, reactions, polls, events, lists, reminders, planned messages,
hidden and archived chats, search, voice, stickers, link cards, wallpaper. Pictures, videos and files, calls and notifications,
and people/groups/accounts belong to other reviews; faults seen there are listed at the end.

Verdicts: right / wrong / better possible. "Repaired" names the test. Tests: `ChatEdgesTest` (core), `ChatEdgesAppTest` (app).
Line numbers are those of the code before the repair.

## Repaired

| case | what happened (file:line) | verdict | what was done (test) |
|---|---|---|---|
| A video on the send page before it is played | the page was black: Android draws nothing before the first play | wrong | repaired: its first picture stands there until the film draws; `MoreProofsTest.aVideoShowsItsFirstPictureBeforeItIsPlayed` |
| Holding the microphone over a last message at the right edge | the dashed way up to "Lock" ran through its time | wrong | repaired: the way has ground of its own; `ChatVoiceEdgesTest.theWayToHandsFreeHasGroundOfItsOwn` |
| Words, view once, captions, drawing, cutting and order on the send page when the lock appears, the phone is turned or Android ends the app | all in `remember`, lost; only the picked files came back (ui/Send.kt:146-149, Conversation.kt:138) | wrong | the page is kept sealed with the phone's key outside backups until it is closed or sent (`theSendPageKeepsWordsAndViewOnceThroughTheLockAndTurning`) |
| A message whose picture cannot be made (file moved, phone full) | taken back, the words with it, one short line (core/Media.kt:166-169, ui/Send.kt:221) | wrong | the reason is said and the words go back into the box and the chat's draft (`aPictureThatCannotBeMadeGivesTheWordsBack`) |
| An answer or a change in progress when the lock appears, the phone is turned, or another page opens | `Writing` in `remember`: the next Send went as a plain message (ui/Conversation.kt:135) | wrong | kept by guid and read again; a message that went meanwhile is let go (`anAnswerInProgressSurvivesTheLockAndTurning`) |
| Draft of a chat when a forward, a share or a planned message arrives in it | cleared by every message shown (core/Chats.kt:57) | wrong | only the composer clears its draft (`aDraftStaysWhenAForwardArrivesInTheChat`) |
| The app is ended by force in the seconds in which a sent link waits for its picture | the words were nowhere but in the memory: lost | wrong | they stand in front of the draft until they are a message, and neither the list nor the page shows them as unsent (`ChatRowsEdgesTest.wordsOnTheirWayAreKeptUntilTheyAreAMessage`; `ChatRowsEdgesTest.whatIsOnItsWayStandsBeforeTheDraft`) |
| Answer to a message deleted for everybody or run out while the answer was written | the old words and picture were quoted and sent again (core/Chats.kt:128) | wrong, privacy | the message is read again; gone means no quote (`anAnswerToADeletedMessageDoesNotQuoteIt`) |
| Change saved after the message was deleted, after 24 hours, too long or empty | field cleared, nothing said, words lost (core/Chats.kt:233-234) | wrong | the reason is said and the words come back (`aChangeThatCannotBeMadeSaysWhy`) |
| Reaction on a message that went while the sheet was open | stored and sent (core/Chats.kt:288) | wrong | nothing happens (`noReactionOnAMessageThatWent`) |
| Two quick taps on a poll | the second built on the old screen and undid the first (ui/Bubble.kt:630) | wrong | each tap is counted against the stored choice (`twoQuickTapsOnAPollBothCount`) |
| "Keep this sticker" twice | a second copy on the shelf (core/Chats.kt:143) | wrong | kept once (`aStickerIsKeptOnce`) |
| Forward of a message deleted while "Forward to" was open; forward to several chats, one no longer writable | the old text went; the first refusal stopped all later chats (core/Chats.kt:322, 338) | wrong | messages read again; other chats still get theirs and the person is told which could not (`forwardingTakesWhatIsThereNowAndTheOtherChatsStillGetIt`) |
| Planned message rewritten | names dropped, link card kept without its link (core/Chats.kt:178) | wrong | names kept where they still stand, card goes with its link (`aPlannedMessageChangedAfterItWentSaysSo`) |
| Planned message rewritten or moved after it went | silent; "It goes out ..." said anyway (core/Chats.kt:171-176) | wrong | "It has already gone out." (same test); ChatEdgesTest.aPlannedMessageChangedAfterItWentSaysSo |
| Link card from a changed or hostile app: any scheme, any address, any length; a tap opened it | stored and opened as received (core/Inbox.kt:140, ui/Bubble.kt:414) | wrong, safety | only http(s) that stands in the words, title 200 and text 400 characters; only web pages open (`aLinkCardFromElsewhereIsOnlyAWebPageInTheWords`) |
| Unread messages in a hidden chat | counted on the Chats tab (ui/Home.kt:123) | wrong, privacy | not counted (`aHiddenChatGivesNothingAwayAndClosesWhenTheAppGoes`) |
| Hidden chats open, the app goes to the background | still open on return (ui/ChatList.kt:449) | wrong, privacy | closed again (same test); ChatEdgesAppTest.aHiddenChatGivesNothingAwayAndClosesWhenTheAppGoes |
| Search excerpt in a long text without spaces (address, Chinese, Japanese) | started at the beginning, the match not seen (ui/Search.kt:108) | wrong | starts shortly before the match (`aFoundWordIsSeenInALongTextWithoutSpaces`) |
| Search while it runs | "Nothing found" showed before the results (ui/Search.kt:60, 85) | wrong | only once the words on screen were searched; not checked by a test; ChatPagesEdgesTest.searchSaysNothingFoundOnlyOnceItHasLooked |
| A word is looked for in a chat | the page went there, but nothing in the message showed the word, and the light on it was gone after a second | better possible | every place is marked, the one the search stands on more strongly, and it stays lit (`SeekTest.theMatchIsShownAndMarked`) |
| The keyboard's search key | went on to the second match, the first was never looked at | wrong | puts the keyboard away and stays (`SeekTest.theMatchIsShownAndMarked`) |
| The word stands far down in a message that is folded or longer than the screen | only the beginning of the message was seen | wrong | unfolded, and the word itself comes into view (`SeekTest.aWordAtTheEndOfALongMessageIsBroughtIntoView`) |
| Capitals, accents, Tamil, part of a word, several words, signs | - | right | marked by the rule of the search: at the beginning of a word, whatever its accents (`SoughtTest.marksWhatTheSearchFinds`) |
| A message found by the search over all chats is opened | no mark; back ended in the list of chats | better possible | the chat opens with the word marked and the other places in reach; back goes to what was found (`SeekTest.fromTheCommonSearchAndBack`) |
| Nothing is found; the words are taken away again | the last light stayed | better possible | said in words, and no mark stays (`SeekTest.nothingFoundLeavesNoMark`) |
| Quick steps from match to match | two jumps ran at once | wrong | the last wish counts (`SeekTest.quickStepsEndAtTheLastOne`) |
| Go to a day, a month or a year | only Android's day picker, behind a sign in the search; days without messages looked like all others | better possible | a sheet from the menu of the chat, with days, months and years; only those with messages can be chosen (`SeekTest.toADayAMonthAndAYear`) |
| Days around the change to summer time, and in zones of half hours | a message late in the evening counted as the next day | wrong | the clock of that day counts (`DaysTest.aDayIsTheDayOfItsOwnClock`) |
| A chat without a message; a chat with one day only | - | right | said; no arrow leads anywhere (`SeekTest.aChatWithNothingInItHasNoDates`) |
| The names of the days over a month with the largest letters | each shrank on its own: "Mon" and "Wed" were smaller than "Tue" | wrong | the longest decides for all seven (`SeekTest.withTheLargestLettersOnASmallPhone`) |
| The empty field of a chat with the largest letters on the smallest phone | "Mes..." | wrong | the word gets smaller until it is whole (`SeekTest.withTheLargestLettersOnASmallPhone`) |
| The search and the sheet of dates with the largest letters, on a small phone and lying down | - | right | nothing is cut (`SeekTest.withTheLargestLettersOnASmallPhone`; `SeekTest.lyingDown`) |
| Voice message that cannot go (left the group, no longer connected) | recorded voice lost; a draft was dropped although it failed (ui/Composer.kt:417, 443; Conversation.kt:262) | wrong | sending waits for the result; on failure it stays as a voice draft and the answer comes back; not checked by a test; VoiceRecordTest.aVoiceMessageThatCannotGoWaitsAsADraft |
| Hands-free recording for minutes | the screen went dark and ended it into a draft (ui/Composer.kt:484) | better possible | the screen stays on while recording; not checked by a test; VoiceRecordTest.theScreenStaysOnWhileRecordingHandsFree |
| Back while the emoji panel is open | left the chat (ui/Composer.kt:199) | wrong | Back closes the panel first; not checked by a test; ChatPagesEdgesTest.backClosesTheEmojiBeforeTheChat |
| A missed reminder given another time | never rang (ui/Collect.kt:230, core/Db.kt:463) | wrong | rings at the new time; not checked by a test; ChatPagesEdgesTest.aMissedReminderGivenAnotherTimeRingsThen |
| "Remind me" on an event tapped twice | two reminders (ui/Cards.kt:258) | wrong | one, moved; not checked by a test; ChatPagesEdgesTest.aReminderForAnEventIsMovedAndNeverDoubled |
| Adding to a shared list that can no longer be written | the typed item was lost (ui/Collect.kt:150) | wrong | comes back into the field; not checked by a test; ChatPagesEdgesTest.whatWasTypedForAListComesBackWhenItCannotGo |
| Wallpaper: the photo of all chats, then "Set for this chat" | blank wallpaper (ui/Wallpaper.kt:325) | wrong | the photo becomes the chat's own; not checked by a test; ChatPagesEdgesTest.thePhotoOfAllChatsBecomesThisChatsOwn |
| Wallpaper photo when the phone is full | the app crashed, the old file could be cut (ui/Wallpaper.kt:225) | wrong, crash | written aside first, the person is told; not checked by a test; ChatPagesEdgesTest.aWallpaperThatCannotBeSavedSaysSoAndLeavesTheOldOne |
| View once seen a second time after the app ended, the lock or a call; the sender never told | burned when the viewer closed (ui/Viewer.kt:133, Bubble.kt:495) | wrong | spent and unreadable before the first frame, shown from memory; "Opened" for the sender (`aViewOnceLookCountsTheMomentItIsShownAndTellsTheSender`, `aViewOnceLookIsSpentTheMomentItIsShownEvenIfTheAppEnds`) |
| Photo from the camera drops the answer in progress | ui/Camera.kt:55 | wrong | camera inside the chat, the answer goes with it (`aPhotoFromTheCameraGoesAsTheAnswerInProgress`) |
| Poll, event, drawing, contact card, forward and share choices, rewrite sheet lost on the lock | ui/Composer.kt:669, Cards.kt:84, 191, Stickers.kt:119, Collect.kt:286, 321, Waiting.kt:329 | wrong | one sealed keeping, that of the send page (`aPollBeingWrittenComesBackAfterTheLock`, `anEventACardAndADrawingComeBackAfterTheLock`, `chatsChosenToForwardToAndNewWordsForAPlannedMessageComeBackAfterTheLock`) |
| Mentions lost with the draft; two people with the same name | ui/Composer.kt:141, 149 | wrong | kept with the draft, told apart by place (`twoPeopleWithTheSameNameAreToldApartAndNamesStayWithTheDraft`) |
| Selection mode opened photos, voice, links, polls | ui/Bubble.kt:221, 469, 504 | wrong | every tap picks (`whilePickingATouchOnAPollPicksTheMessageAndDoesNotVote`) |
| Voice draft: hidden during a change, back after Delete, left after "Clear chat" | ui/Composer.kt:251, 406, 429, core/Chats.kt:88 | wrong | `aMessageCanBeChangedWhileAVoiceDraftWaits`, `throwingAwayRightAfterStopAndListenLeavesNothing`, `emptyingTheChatTakesItsVoiceDraft` |
| Voice plays on after its message is deleted; "Play on" only in the newest 200 | ui/Audio.kt:323, Conversation.kt:192 | wrong | stops (`aVoiceMessageDeletedWhileItPlaysStops`); next voice from the database (`theVoiceThatFollowsIsFoundAlsoFarBackInALongChat`) |
| Planned message offline beyond 12 hours; service time offset lost when the app ends | core/Chats.kt:199-206, Engine.kt:105 | wrong | `aPlannedMessageWithoutAConnectionWaitsWhereTheTwelveHoursCount`, `theServiceTimeIsKeptWhenTheAppIsEnded` |
| Editing a list item while it is ticked undoes the tick | ui/Collect.kt:166 | wrong | `wordsOfAListItemChangedWhileSomebodyTicksItKeepTheTick` |
| Export of a chat | none | better possible | a zip (chat.txt + media) through Android's "save as"; hidden chats only after confirming; view once never in it (`anExportedChatHasTheWordsAndFilesButNeverAViewOnceLook`) |
| A new kind of message from a newer app shows nothing | core/Content.kt:171 | better possible | "Update the app to see it" (`aKindOfMessageOnlyANewerAppKnowsSaysSoInsteadOfNothing`) |
| `remindersTheyCouldNotShowAreToldLater` flaky | app SafetyAppTest | wrong | the activity is stopped before the reminder, so the race cannot happen |
| The message being answered is deleted meanwhile | the bar stayed | wrong | the bar goes, the answer goes without a quote: ChatPagesEdgesTest.theBarOfAnAnswerGoesWhenItsMessageIsDeleted |
| Emoji panel and keyboard at once | both open | wrong | one closes the other; `ChatRowsEdgesTest.theEmojiGoWhenTheFieldIsTouched`, `ChatPagesEdgesTest.backClosesTheEmojiBeforeTheChat` |
| Sliding a message to answer it, in a right-to-left language | slid the wrong way | wrong | follows the direction of reading; the page lies the same way round on every phone, so it is slid as everywhere: `ChatRowsEdgesTest.onAPhoneReadFromTheRightItIsSlidAsEverywhere`, `aMessageIsSlidInTheDirectionOfReading` |
| A pinned photo, poll, place or event | an empty bar | wrong | its kind is named; `ChatRowsEdgesTest.whatIsPinnedIsNamedByItsKind` |
| Every word of a change erased, then sent | nothing happened | better possible | offers to delete the message instead; `ChatRowsEdgesTest.everyWordErasedFromAMessageOffersToDeleteIt` |
| Several messages copied | only the words, without who and when | better possible | who and when with each; one alone stays plain; `ChatRowsEdgesTest.severalMessagesAreCopiedWithWhoAndWhenOneOnlyWithItsWords` |
| The filter chosen in the list: its folder is removed, nothing waits any more, the app is ended | an empty list | wrong | back to all chats; the choice is kept; `ChatPagesEdgesTest.aFolderRemovedElsewhereLeavesAllChats`, `aChosenFolderStaysChosenWhenThePageComesBack` |
| Archived by a swipe or a selection, then taken back | the pin was lost | wrong | pinned as before; `ChatRowsEdgesTest.anArchivedChatTakenBackIsPinnedAsBefore` |
| Search with more than 200 hits | the rest was cut without a word | wrong | says so, "Show more"; `ChatRowsEdgesTest.moreThanTwoHundredHitsAreSaidAndShown` |
| The card of a link closed just before sending | went along | wrong | stays away; `ChatRowsEdgesTest.theCardOfALinkClosedJustBeforeSendingStaysAway` |
| An event, a poll or a place deleted while its page is open | an old page | wrong | the page closes or says so; `ChatRowsEdgesTest.aPlaceDeletedWhileItsPageIsOpenClosesThePage`, `anEventDeletedWhileItIsBeingChangedIsNotSentAgain` |
| "Close" on a poll touched by mistake | closed at once | better possible | asks first; `ChatRowsEdgesTest.closingAPollAsksFirst` |
| Reminders of hidden chats in the list of reminders | shown to everybody | wrong, privacy | only how many, until it is confirmed; `ChatRowsEdgesTest.remindersOfHiddenChatsAreOnlyCounted` |
| A time chosen shortly before midnight | "today" was yesterday | wrong | worked out from the moment of choosing; `DaysTest.aSheetOpenOverMidnightKeepsTheChosenMoment` |
| Muting for a while, for ever, and again | no way back in the sheet | better possible | "Turn sound back on"; `ChatRowsEdgesTest.mutingAndHearingAgain` |
| Forwarding to more than ten chats | the eleventh was not taken, without a word | wrong | it is said; `ChatRowsEdgesTest.theEleventhChatOfAForwardIsRefusedInWords` |
| Another sound begins while recording (a call, an alarm) | the voice was lost | wrong | it stops and waits as a draft; `ChatRowsEdgesTest.anotherSoundWhileRecordingLeavesADraft` |
| A shared photo or file read after the app was started again | no longer allowed to read it | wrong | read at once, or the right to read is kept; `ProofsAppTest.whatWasSharedBeforeTheAppWasClosedIsAskedForAgain` |
| Words in Arabic, Hebrew and the like, on any phone, and a phone set to such a language | they began at the left; on such a phone the page was turned round, but sliding was not | wrong | the words begin at the right, the page lies the same way round everywhere; `ChatRowsEdgesTest.whatIsWrittenFromTheRightBeginsAtTheRight` |
| A change that reaches the other phone more than a day after the message | left aside there (core/Inbox.kt) | right | `TalkTest.aMessageCanBeChangedForADayOnly` |
| The service is busy for one message, and the next one, or a change of the first, is already waiting | the second went first and stayed first; a change of a message the other side did not have yet was thrown away there (core Engine.kt drain) | wrong | what goes to the same people waits its turn; `EngineEdgesTest.aBusyServiceDoesNotMixUpTheOrder` |
| The box of one person at the service is full | their messages wait | right | only theirs; `EngineEdgesTest.oneFullBoxHoldsUpNobodyElse` |
| The words of a photo are changed while it is still going up | the change left first and was thrown away: the others kept the old words (core Chats.kt edit) | wrong | as long as nobody can have the message, the message itself is changed; `EngineEdgesTest.wordsChangedWhileThePhotoGoesUpReachTheOthers` |
| "Try again" after a restore, for a poll, a place, a card, a date, a list or a game that had not gone | only the reason vanished, nothing was sent (core Chats.kt retry) | wrong | it is made again from what is kept; `EngineEdgesTest.afterARestoreWhatHadNotGoneCanBeSentAgainWhole` |
| "Try again" for a photo that did not come along with the backup | an empty message went out | wrong | it is said that the photo is no longer on this phone, and nothing is sent; `EngineEdgesTest.afterARestoreWhatHadNotGoneCanBeSentAgainWhole` |
| A message arrives while the phone is full | it was confirmed and lost: one tick for ever at the sender (core Inbox.kt take) | wrong | nothing is confirmed that is not kept; it waits at the service and comes once there is room; `EngineEdgesTest.aMessageThatComesToAFullPhoneIsNotLost`, `DecodeTest.aFullPhoneSaysThatMessagesWait` |
| Another app sends a message under a name of the app's own, or under that of somebody else's message, and deletes it | it could empty the sticker shelf and take the photos of a message that was not theirs (core Inbox.kt) | wrong | such names are not taken in; `EngineEdgesTest.anotherAppCannotReachWhatIsNotItsOwn` |

## Right as it is

| case | where |
|---|---|
| Typed text when the app is left or killed: kept as the chat's draft | ui/Composer.kt:211-213; ChatEdgesAppTest.anAnswerInProgressSurvivesTheLockAndTurning |
| Text send fails: words come back into the box | ui/Composer.kt:229; ChatPagesEdgesTest.aTextAboveTheLimitIsRefusedWithWordsAndStaysInTheField |
| Voice draft kept sealed when the app goes, Back while recording asks | ui/Composer.kt:214, Audio.kt:410 (VoiceRecordTest); VoiceRecordTest.leavingTheAppKeepsTheRecording, VoiceRecordTest.backWhileRecordingAsksAndKeeps |
| Recording refused while in a call; microphone in use said plainly | ui/Composer.kt:381-384; VoiceRecordTest.duringACallNothingIsRecordedAndItIsSaid |
| Polls: a single choice counts once whatever arrives; closed polls refuse votes | ui/Bubble.kt counted (WritingTest), core/Chats.kt:747; WritingTest.aSingleChoiceCountsOnceWhateverArrives, ChatEdgesTest.aClosedPollTakesNoMoreVotes |
| Pin and unpin on a deleted message do nothing | core/Chats.kt:295; ChatEdgesTest.pinningADeletedMessageDoesNothing |
| A planned message that comes much too late waits for the person | core/Chats.kt:204; ChatEdgesTest.aPlannedMessageWithoutAConnectionWaitsWhereTheTwelveHoursCount |
| Hidden chat opened from outside asks first | ui/Root.kt:143; SafetyAppTest.aHiddenChatGivesNothingAwayOutside |
| Search runs only on this phone and says so | ui/Search.kt:87; ChatPagesEdgesTest.searchSaysNothingFoundOnlyOnceItHasLooked |
| Messages longer than allowed are refused with words | core/Chats.kt:124, ui/Words.kt; ChatPagesEdgesTest.aTextAboveTheLimitIsRefusedWithWordsAndStaysInTheField, ChatEdgesTest.theLongestTextArrivesWholeAndOneLetterMoreIsRefused |
| A deleted list closes its page and says so | ui/Collect.kt:146; ChatPagesEdgesTest.aListTheOtherPersonDeletesClosesItsPageAndSaysSo |
| Forward of a view-once file is not offered | ui/Conversation.kt:423; ChatPagesEdgesTest.aPhotoThatOpensOnceOffersNoForwarding |

## Left, with the reason

None.

## Seen in other areas

- Camera button sends without the answer in progress (ui/Camera.kt:55: `reply = null`).
- A view-once picture is burned only when its viewer closes; killed in between, it opens again (ui/Viewer.kt:133).
