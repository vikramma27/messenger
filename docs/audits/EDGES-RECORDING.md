# Edge cases: recording calls

Written while it was built, 26 December 2026. First the file, because what is lost there is lost for good; then the sound, the picture, when a call is
recorded, the place for the recordings, and the phone. Tests: `ReelTest` (file, mixer), `RecordTest` (calls between two phones), `LoudTest`, `LayoutTest`,
`ReelPagesTest` (pages, with pictures). Steps on two virtual phones: `scripts/device/record.py`.

## The file

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Somebody copies the file and looks into it | no name, no word, no sound can be read, only noise | ReelTest.nothingReadableIsInTheFile, record:sealed |
| Somebody looks while it is being written | at no moment does anything readable lie there | ReelTest.nothingReadableIsThereAtAnyMoment |
| A wrong key | opens nothing | ReelTest.aWrongKeyOpensNothing |
| One byte is changed, wherever it is | noticed; that second is silent, the rest plays | ReelTest.oneChangedByteIsNoticedWhereverItIs |
| Two parts of a file change places, or come from another file | noticed | ReelTest.piecesCannotChangePlaces |
| The app is ended while it writes, at any byte | everything up to the last whole second can be played | ReelTest.endedAtEveryStepItCanBePlayed, record:cut |
| It is ended while the end of the file is written | opens as if closed, or is closed at the next start | ReelTest.endedWhileTheEndIsAdded |
| The app is ended in a call and started again | the list has the call, and says that it was cut off | RecordTest.endedInTheMiddleItIsClosedAtTheNextStart, record:cut |
| A part in the middle of the file is destroyed | only that part is missing, what follows stays at its time | ReelTest.aHoleInTheMiddleLosesOnlyItself |
| The storage fails while writing | what was written before stays | ReelTest.aMemoryThatFailsWhileWritingLosesNothingBefore |
| The name of the file | says only day and time | ReelTest.theNameOfTheFileSaysOnlyWhen, record:sealed |
| New installation with the recovery key | everything is found again: who, when, name, note, star | RecordTest.aNewInstallationFindsThemAgain |
| New installation with another recovery key | nothing opens; the page asks for the key they were made with | RecordTest.aNewInstallationFindsThemAgain |
| The recovery key is made after the recording | the file gets it too, and opens with it | RecordTest.aRecoveryKeyMadeLaterOpensOlderOnes |
| There is no recovery key | only this installation opens them, and the page says so | ReelTest.withoutARecoveryKeyOnlyThisAppOpensIt, ReelPagesTest.theListAndWhatOneCanDoInIt |
| The recovery key is changed | the old one and the new one open older files | ReelTest.theRecoveryKeyOpensItAndANewOneToo |
| Name, note and star changed later | added at the end of the file, nothing is written anew | ReelTest.nameNoteAndStarAreAddedAtTheEnd |

## The sound

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| The clocks of two phones run differently | the voices are still together after a long call | ReelTest.twoClocksThatDriftStayTogether |
| The connection breaks for some seconds | silence of the same length, the rest at its time | ReelTest.aGapIsSilenceAndWhatComesAfterIsAtItsTime |
| Sound comes late and all at once | nothing after it is shifted | ReelTest.whatComesInABurstDoesNotShiftTheRest |
| Another rate or two channels after a change to Bluetooth | comes out at the right pitch | ReelTest.otherRatesAndTwoChannelsComeOutRight |
| Everybody shouts at once | bent softly, never cut hard | ReelTest.twoWhoShoutAreBentNotCut |
| The phone is too busy to take the sound | the call never waits; a block of the recording is left out | ReelTest.theThreadOfTheSoundNeverWaits |
| The encoder of the sound falls behind, because the picture of a video call takes all of the phone | wrong: it was the same thread that takes the voices in, so whatever was said while it was late was lost, and it never caught up: half of the voices of a video call on two virtual phones; repaired: a thread of its own that goes before the picture, and up to three minutes of sound wait for it (one minute was not enough on a virtual phone that drew one picture a second) | ReelTest.anEncoderThatFallsBehindLosesNoWord, record:whole |
| A screen reader on the page of a recorded video call | wrong: it heard nothing of the picture, because Android puts the view itself in the place of its words; repaired: the view says it | record:listen |
| Muted | one's own voice is silent in the recording too | RecordTest.mutedIsSilent |
| On hold, by hand or by a second call | the recording rests and is not longer for it | RecordTest.onHoldItRests, ReelTest.onHoldItRestsAndIsNotLongerForIt |
| Are both voices really in it? | measured in the saved ordinary file with a tool that is not ours | record:file |
| Echo of the others in one's own microphone, on the loudspeaker | one's own voice is lowered while the others are far louder | PHONE: only a real room between loudspeaker and microphone makes an echo |

## The picture

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| One to twelve people, upright and lying | everybody is inside, nobody is covered | LayoutTest.everybodyIsInsideAndNobodyCovered |
| A picture of another shape | shown whole, nothing cut off | LayoutTest.nothingOfAPictureIsLost |
| Somebody coughs while another speaks | the large picture does not jump | LayoutTest.theSpeakerIsLargeButNotAtEveryCough |
| Somebody shares their screen | it is the large picture until it ends | LayoutTest.aSharedScreenComesFirst, LayoutTest.aSharedScreenIsKnownByItsLength |
| A camera is switched off | the face stands on its dye | RecordTest.aCameraThatIsOffShowsTheFace |
| A voice call becomes a video call | the voices go on; the picture only where video calls are recorded | RecordTest.becomesAVideoCallThePictureOnlyWhereItIsWanted |
| The phone has no video encoder to spare | only the voices, and the call page says so | RecordTest.aPhoneWithoutAnEncoderRecordsTheVoicesAndSaysSo |
| The encoder fails in the middle | the voices go on, it is said, it is not tried every second | RecordTest.aPictureThatFailsLeavesTheVoices |
| The phone gets warm, or saves battery | fewer pictures a second | LayoutTest.aWarmPhoneGetsFewerPictures |
| Encoders of real phones beside the one of the call | hardware only, H.265 before H.264 | PHONE: a virtual phone has no encoder in hardware |

## When a call is recorded

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| As delivered | nothing is recorded, no folder is made | RecordTest.offAsDelivered |
| Every call, chosen people, never for one person, a hidden chat | as chosen; Never wins; a hidden chat only when it was chosen itself | ReelTest.whoIsRecorded, RecordTest.onlyTheChosenPerson, RecordTest.neverForThisPersonCounts |
| Switched on for the first time | nothing is recorded before the card was read | ReelPagesTest.whoeverSwitchesItOnReadsTheCardOnce, record:choose |
| Started and stopped by hand in one call | two files, the call goes on | RecordTest.theKeyInTheCallStartsAndStops |
| Stopped by hand where every call is recorded | it does not begin again by itself in this call | RecordTest.stoppedByHandItStaysStopped |
| Do the others notice? | not one signal more than in a call without; nothing on their page | RecordTest.theOthersAreToldNothing, record:talk |
| The other phone | keeps nothing | RecordTest.thePhoneOfTheOtherKeepsNothing |
| Less than 500 MB are free | does not begin, and says so | RecordTest.aFullPhoneSaysSoAndTheCallGoesOn |
| Less than 200 MB while it runs | closed neatly, the call goes on | RecordTest.fullWhileItRunsItIsClosedAndTheCallGoesOn |
| A call that ends the moment it began | no file without a line, no line without a file | RecordTest.aCallThatEndsAtOnceLeavesNothingHalf |
| Two calls one after the other | two files, each with a key of its own | RecordTest.twoCallsAreTwoRecordings |

## The place for the recordings

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Nothing recorded yet | the page says what it is for and leads to the choices | ReelPagesTest.anEmptyPlaceSaysWhatItIsFor |
| The recording of a hidden chat | not in the common list, only on that person's page | RecordTest.aHiddenChatIsNotInTheList |
| The file was moved or deleted outside the app | said instead of an error; the line stays | ReelPagesTest.aFileThatIsGoneSaysSo |
| Deleted while it plays | it stops first, then file and line go | RecordTest.deletedWhileItPlays |
| Several are deleted | asked once, with the number | ReelPagesTest.severalAreChosenAndDeleted |
| Cleared after 30 or 90 days | those with a star stay | RecordTest.oldOnesGoAndStarredOnesStay, ReelTest.whatIsCleared |
| A call comes while one listens | it pauses | RecordTest.itGoesOnWhereItWasLeftAndStopsForACall |
| Opened again later | goes on where it was left | RecordTest.itGoesOnWhereItWasLeftAndStopsForACall |
| Skip silence | a breath stays, longer silence goes, the word begins whole | LoudTest.silenceIsLeftOutButNotABreath |
| A recording in which nobody spoke | runs to its end, nothing breaks | LoudTest.aRecordingInWhichNobodySpoke |
| Saved or shared as an ordinary file | one warning before; any player can play it | ReelPagesTest.nothingLeavesTheEncryptionWithoutAWord, record:file |
| How long the free space lasts | from what was really recorded, never a promise without it | LoudTest.howLongTheFreeSpaceLasts |
| A recording of an hour while its thread runs | sewn once in pieces and only moved, nothing heavy in any frame | ReelPagesTest.theRunningThreadIsSewnOnce |
| The screen goes off while it plays | it plays on | record:listen |
| 320 dp, the largest text, a tablet, a phone that lies down | every word whole, everything can be touched | ReelPagesTest.small, ReelPagesTest.largeText, ReelPagesTest.tablet, ReelPagesTest.lyingDown |
| A weak line makes the video of the other small, with a width that is no multiple of eight, and the phone decodes it in software | in the recording their picture was torn into slanting stripes; in the call it was right | wrong | repaired: the drawing place of the recording takes rows of every width; on the phone `trial:film` draws six widths, with and without the repair |
