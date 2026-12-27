# Edge cases: what the app opens and shows is its own (27 December 2026)

Area: choosing a day and a time, sliders, marks, menus, short notices, the list of the phone's sounds, passing something to another app, saving. Verdicts: RIGHT, WRONG (repaired), NEW (did not exist before), BETTER.

## Day and time (ui/When.kt)

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| A day and a time are chosen and arrive to the minute | Calendar on cloth, hour and minute on two cords; the button says the whole choice | NEW | WhenTest.aDayAndATimeAreChosenAndArrive |
| Closed by the cross or by Back after days and hours were moved | Nothing is changed, and the next opening begins with the old time | RIGHT | WhenTest.whoClosesItChangesNothing |
| A time that is over | Days before today cannot be touched; an hour that is over is refused with a sentence, the sheet stays | RIGHT | WhenTest.whatIsOverIsNotTaken |
| Open over midnight | "Today" becomes the new day; the old one can no longer be chosen | RIGHT | WhenTest.openOverMidnight |
| The phone changes to another time zone while the sheet is open | The time on the new clock counts | RIGHT | WhenTest.anotherTimeZoneWhileItIsOpen |
| Months: by the arrows, by a swipe, only looking | The choice stays until a day is touched | RIGHT | WhenTest.theMonthsPass |
| A month further, and the page is at rest | Nothing of the cloth of the month before looks in at the edge; it did on a phone | WRONG | WhenTest.howTheSheetMoves |
| The thread with the hours stands so that an hour is at its upper end | The hour fades before it reaches the row of days | WRONG | WhenTest.noHourLiesOverTheDays |
| The cord pulled slowly, touched beside its knot, at its end | One step for each value; after 59 comes 0 | NEW | WhenTest.aCordIsPulledAndTouched |
| The button touched twice quickly | One reminder | RIGHT | WhenTest.touchedTwiceItIsOne |
| Typed: fields left empty, a day that is over, 31 February, minute 75 | Empty stays as it is; the next such day; a sentence, and no button | RIGHT | WhenTest.typedToTheMinute, CalTest.daysThatDoNotExist, CalTest.aDayThatIsOverMeansTheNextOne |
| A message for later, typed | It waits for exactly that minute by the common clock | RIGHT | WhenTest.aMessageForLaterIsTypedToTheMinute |
| The phone counts 24 hours, or twelve | As the phone is set, in the cords, the fields and the button | RIGHT | WhenTest.aPhoneThatCountsTwentyFourHours, CalTest.theClockOfTwelveHours |
| Half past two in the night the clocks go forward | The button says half past three before it is taken | BETTER | WhenTest.theHourThatIsLeftOut, CalTest.theNightsWithAnHourMoreOrLess |
| A screen reader | Days with their whole name; cords can be set and moved by a step; tags say which is chosen | NEW | WhenTest.aScreenReaderFindsItsWay |
| The handle of every sheet had no name for a screen reader | "Pull down to put this away" | WRONG | WhenTest.onAPhone (no unnamed target on the sheet) |
| The phone is turned, the app locked and opened | The choice stays | RIGHT | WhenTest.turningThePhoneAndTheLockKeepIt |
| An event: day, begin, end | Each asked in the same sheet | RIGHT | WhenTest.theTimeOfAnEvent, WhenTest.theDaysAndTimesOfAReminderInAChat |
| 320 dp, large text, both, lying down, tablet, another language | Side by side, one under the other, or two tags, by the room there is | RIGHT | WhenTest.onASmallPhoneWithLargeText, WhenTest.lyingDown, WhenTest.onATablet, WhenTest.inAnotherLanguage |

## Small parts (ui/Handles.kt, ui/Parts.kt)

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| A slider pulled, touched, set by a screen reader | A bead on a thread; the end of a pull is told once | NEW | HandlesTest.theBeadIsPulledTouchedAndSetByAReader |
| A slider with steps | Rests only on a step | RIGHT | HandlesTest.withStepsItRestsOnlyOnThem |
| Arrow keys of a keyboard | One step each | RIGHT | HandlesTest.theKeysOfAKeyboardMoveIt |
| The piece of a video: one bead pushed over the other | They never pass each other | RIGHT | HandlesTest.theTwoBeadsOfAPieceNeverPassEachOther |
| A menu at each corner, with large letters, lying down | Whole on the page, on the side where there is room | RIGHT | HandlesTest.theMenuStandsWholeAtEveryCorner, HandlesTest.theMenuWithLargeLettersOnASmallPhone, HandlesTest.theMenuLyingDown |
| A touch beside the menu, or Back | It closes and nothing under it is touched | RIGHT | HandlesTest.aTouchElsewhereOrBackClosesTheMenu |
| More files shared into the app than it takes | A sentence of the app with the numbers, no longer a small window of Android | BETTER | SharesTest.sharedFilesAboveTheMostAreNotLeftOutSilently |

## Sounds of the phone (ui/Tunes.kt)

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| A sound is heard, another, the same once more | Only the last one plays; a second touch stops it; nothing is taken before the button | NEW | TunesTest.aSoundIsHeardChosenAndUsed |
| Closed without the button | Everything as before | RIGHT | TunesTest.closingChangesNothing |
| A sound that cannot be read | A sentence; it is not chosen | RIGHT | TunesTest.aSoundThatCannotBeReadIsNotTaken |
| The file of the chosen sound is gone before Android gets it | The voice of the app stands in, messages are not silent | RIGHT | TunesTest.aSoundWithoutAFileLeavesNobodyInSilence |
| A sound in use that Android does not list | It stands first in the list | RIGHT | TunesTest.whatIsInUseIsAlwaysInTheList |
| A phone without sounds | It says so, and a file of one's own is still possible | RIGHT | TunesTest.aPhoneWithoutSoundsSaysSo |
| A file of one's own, and Android's window closed without one | Nothing changes | RIGHT | TunesTest.aFileOfOnesOwn |
| Android 8 and 9: a file of one's own for calls | It could never be taken: the app had no right to read it. Now Android is asked for access at the touch, the file is copied, and a call rings with it | WRONG (repaired) | OldSoundsTest.aFileOfOnesOwnRingsForACall |
| Android 8 and 9: a file of one's own for messages | The channel gets the copy, not the voice of the app | WRONG (repaired) | OldSoundsTest.aFileOfOnesOwnSoundsForAMessage |
| Android 8 and 9: a call and a message on a real screen, after a new start of the app | The player of the phone has the chosen file open | NEW | ours:ownsound |
| Access refused once, refused for good, given later in the settings | A sentence with "Ask again"; a sentence with "Open settings"; back from there the row is there again. The sound stays what it was | NEW | OldSoundsTest.whoSaysNoIsToldWhatIsMissing |
| Access taken away again after the choice | A call rings with the voice of the app, the choice stays | RIGHT | OldSoundsTest.aFileOfOnesOwnRingsForACall |
| Android 8 and 9: the same file chosen twice; another file of the same name | It lies there once; the other gets a number | NEW | OldSoundsTest.theSameSoundLiesThereOnlyOnce |
| Android 10 and newer: the copy breaks off | wrong: it said "No connection to the service"; repaired: nothing stays behind, and it is said that the file cannot be read | NEW | TunesTest.aTornFileOfOnesOwn |
| Android 8 and 9: the copy breaks off | Nothing stays behind, and it is said that the file cannot be read | NEW | OldSoundsTest.halfASoundIsTakenAway |
| Android 8 and 9: a name without an ending, with signs no folder takes, or very long | A name the phone can keep, with an ending that stands for a sound | NEW | OldSoundsTest.namesThatAPhoneCanKeep |

## Passing on (ui/Passing.kt)

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| Several apps, several doors of one app, this app itself, a door that is shut | By name, the one used last first; without this app and shut doors | NEW | PassingTest.theAppsAreShownByNameAndTheChosenOneGetsIt |
| Closed without a choice | Nothing leaves the app | RIGHT | PassingTest.closingPassesNothingOn |
| No app takes it | A sentence | RIGHT | PassingTest.nobodyThereIsSaid |
| One app opens a file, or two | One opens at once, two are asked | RIGHT | PassingTest.oneAppForAFileOpensAtOnceAndTwoAreAsked |
| Several files | They go together and may all be read | RIGHT | PassingTest.severalFilesGoTogether |
| The app goes away or locks while the question stands | The question is gone: it may come from a hidden chat | RIGHT | PassingTest.itDoesNotWaitWhileTheAppIsAway |
| A document of the vault, the question closed | The vault does not wait for a return, since nobody left | RIGHT | ProofsVaultTest.aDocumentIsOpenedWithAnotherApp |

## Saving (ui/Saving.kt)

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| One file into the downloads | Without a window of Android, in the folder of the app | NEW | SavingTest.aFileGoesToTheDownloads |
| It is opened from the notice; or the notice is left alone | With one app at once, with several our question; it goes after some seconds, later for whoever asked Android for more time | NEW | SavingTest.whatWasSavedIsOpenedAtOnce, SavingTest.theNoticeGoesByItself |
| One file to another place, from the menu of a message | The menu was gone when Android's window answered, and nothing was saved | WRONG | SavingTest.aFileGoesToAnotherPlace |
| The phone is turned, or the app ended, while the place is chosen | What is to be saved is remembered by its number | WRONG | SavingTest.whatIsToBeSavedIsRememberedWhileThePhoneIsTurned, SavingTest.theQuestionStaysWhileThePhoneIsTurned |
| A file above 100 MB | "Saving. A large file takes a while." stays until it is saved or not | NEW | SavingTest.aLargeFileSaysThatItTakesAWhile |
| Android's window for another place, and always on Android 8 and 9: what the file is | It was called "any kind", and its downloads then offered the calendar for a PDF. Now Android is told by the ending of the name | WRONG (repaired) | SavingTest.onOldPhonesAndroidLearnsWhatTheFileIs, SavingTest.aFileGoesToAnotherPlace |
| The ending of the name says nothing to Android | The type the file came with is kept; if that is empty or "any", it is a plain file | WRONG (repaired) | SavingTest.anUnknownEndingKeepsTheTypeItCameWith, SavingTest.aFileIsNeverSavedWithoutAType |
| Several files into a folder of the person's choice | Each is made there as what it is | WRONG (repaired) | SavingTest.aFolderLearnsWhatEachFileIs |
| Android 8 and 9: a chat, a document and a picture are saved on a real screen | Whole; the picture stands in the phone's own list of pictures | RIGHT | ours:save, ours:kept |
| No app opens what was saved, a zip for example | "Open" shows the downloads | WRONG | SavingTest.whatNoAppOpensIsShownInTheDownloads |
| The app is ended, or the work given up, in the middle of saving | In the downloads nobody sees the file before its last byte, and Android clears it away; what was given up is removed at once | WRONG | SavingTest.nobodySeesAFileBeforeItIsWhole, SavingTest.aFileThatIsNotFinishedIsTakenAway |
| Several files | Together, with one sentence | RIGHT | SavingTest.severalFilesGoTogether |
| Writing fails half way | The half file is taken away, and nobody says it was saved | RIGHT | SavingTest.whatDoesNotBecomeWholeIsTakenAway |
| A chat is exported | A whole zip in the downloads | RIGHT | SavingTest.aChatIsExportedToTheDownloads |
| A recording of a call is saved | Our own question after the warning, then a whole ordinary file in the downloads | NEW | ReelPagesTest.aRecordingIsSavedToTheDownloads |
| Android 8 and 9 have no downloads without a permission | Android's window, as before | RIGHT | SavingTest.onOldPhonesAndroidLearnsWhatTheFileIs |
