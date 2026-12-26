# Edge cases: the copy in the person's own Google Drive (25 December 2026)

The engine (`core/Attic.kt`), the way to Google (`work/Drive.kt`, `src/google/…/Grant.kt`), the pages (`ui/CloudPage.kt`).

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| No Google services on this phone, or a build without them | nothing of it is offered; the folder stays | new | `CloudPageTest.aPhoneWithoutGoogleIsOfferedNothingOfIt` |
| Google's page is closed, refused, or the tick for the folder is taken away | a sentence; nothing changes | new | `CloudPageTest.whatIsNotThereOrNotAllowedIsSaid` |
| Google's own page on a real phone | opens over the app and comes back with the account | new | PHONE: needs a person signed in to Google; the way to the page and back is tried on the emulator (new:drive) |
| A code everybody tries first; two different codes | refused, with the reason | new | `CloudPageTest.aFewTouchesAndEverythingLiesInTheOwnDrive` |
| A digit in Tamil or Arabic script | counts as the same digit | new | `AtticTest.codesThatEverybodyTriesFirstAreKnown` |
| A new phone, the right code | account, chats and settings at once, photos follow; the copy goes on from there | new | `AtticTest.aLostPhoneLosesNothing` |
| A wrong code | says how many tries are left; the old phone sees that somebody tried | new | `AtticTest.aWrongCodeOpensNothingAndTenEndIt` |
| Ten wrong codes, then the right one | opens nothing; the person is told and chooses a new one | new | `AtticTest.aWrongCodeOpensNothingAndTenEndIt` |
| The code is forgotten | the recovery key opens the copy | new | `AtticTest.whoForgotTheCodeOpensItWithTheRecoveryKey` |
| Somebody reads the folder | finds no name, no word, no key, no hash | new | `AtticTest.theCloudSeesNothingAndKnowsNobody` |
| Deleted photos, photos to be seen once, messages that disappear | leave the cloud, or never go there | new | `AtticTest.whatIsDeletedOrPassingLeavesNoTraceThere` |
| Two phones of one person | one keeps the copy; the other can take it over, the first one stops and says so | new | `AtticTest.oneOfTwoPhonesKeepsTheCopy` |
| The Drive holds the copy of another account | asked before anything is replaced | new | `CloudPageTest.anotherPhoneOrAccountIsAskedAbout` |
| The connection breaks in the middle of a copy | the chats are safe first; only what is missing goes up next time | new | `AtticTest.aCopyThatBreaksOffGoesOn` |
| The connection breaks in the middle of a large file; the app is ended | goes on where it stopped | new | `DriveTest.aLargeFileGoesOnWhereItBrokeOff` |
| A download breaks off | goes on where it stopped | new | `DriveTest.aDownloadThatBreaksGoesOn` |
| The newest copy is damaged | the one before it is opened | new | `AtticTest.aDamagedCopyIsPassedOverForTheOneBefore` |
| Every copy is damaged, or somebody emptied the folder | says so; the phone stays as it was | new | `AtticTest.aDamagedCopyIsPassedOverForTheOneBefore` |
| Drive is full; the permission was taken back; Google is busy | each has its own sentence and its own way out | new | `DriveTest.everyRefusalHasItsName` |
| The pass runs out after an hour | exchanged without a question | new | `DriveTest.everyRefusalHasItsName` |
| More than 1,000 files there | every page of the list is read | new | `DriveTest.whatGoesUpComesDownTheSame` |
| The same file twice in the folder | the older one goes | new | `AtticTest.aCopyThatBreaksOffGoesOn` |
| A new recovery key | the code stays; the card gets the new key | new | `AtticTest.aNewRecoveryKeyLeavesTheCodeAsItIs` |
| Somebody deletes the card at Google | it is written again with the next copy | new | `AtticTest.aNewRecoveryKeyLeavesTheCodeAsItIs` |
| A photo of the notes, on no other phone | may leave this phone once it lies in the cloud, and a touch brings it back | new | `AtticTest.aPhotoOfTheNotesMayLeaveThePhoneOnceItLiesThere` |
| Switched off | stays there or is deleted, as the person says; not off before it is really gone | new | `AtticTest.switchedOffItIsLeftOrTakenAway` |
| The account is deleted while Google cannot be reached | says that the copy is still there and how to remove it by hand | new | `CloudPageTest.aDeletedAccountTakesItsCopyAlong` |
| Mobile data only | the chats go once a day; photos wait for Wi-Fi unless allowed | new | `CloudPageTest.photosWaitForWifi` |
| Dark, narrow, lying down, large text | whole on every one | new | `CloudPageTest.withLargeText` |
| The page goes on to the permissions while the copy still comes back | the new phone goes on with the copy where the old one stopped | stopped half way, and the new phone kept no copy; now the work runs to its end | `CloudPageTest.aNewPhoneGoesOnWhereTheOldOneStopped` |
| The copy is to be deleted, and there is no connection | the sheet says that it is still there and why, and a second touch tries again | the reason stood behind the sheet | `CloudPageTest.switchedOffItStaysOrGoes` |
| The person renames or moves the folder, or moves files out of it | folder and files are found by their mark; nothing is copied twice | new | `DriveTest.thePersonMayTidyUpInTheirDrive` |
| The person deletes a file of the copy by hand | it is missing in the list and goes up again, as long as the phone has it | new | `DriveTest.thePersonMayTidyUpInTheirDrive` |
| The folder is thrown into the bin, or deleted for good while a copy is running | a new one is made, and what is missing goes into it | new | `DriveTest.thePersonMayTidyUpInTheirDrive` |
| The person puts something of their own into the folder | never seen, never touched; the folder itself is never deleted by the app | new | `DriveTest.thePersonMayTidyUpInTheirDrive` |
| Two phones make the folder in the same moment | the older one is used from then on | new | `DriveTest.everythingLiesInOneFolderThatThePersonSees` |
| Permission taken back at Google and given again | the copy is still there | new | PHONE: needs a real Google account; part of the trial with the owner |
