# Edge cases: media (24 December 2026)

Area: photos, videos, documents, audio files, the page before sending, the phone's camera, the viewer, old files, status, location and live location, the vault, storage, backup and restore, sharing in and out. Read in the code, not tried on a phone unless a test says so. Line numbers are those before the repairs.

Verdicts: RIGHT, WRONG (repaired unless said), BETTER (a better way exists), OPEN (not repaired, see why), PHONE (needs a real phone).

## The phone's own camera (ui/Camera.kt, work/ShareProvider.kt, App.kt AppLock)

| Case | What happens now | Verdict | What was done (test) |
|---|---|---|---|
| Camera writes the place (GPS) into the photo | Photos are drawn anew and compressed (Attach.kt image): nothing of the file's own data goes | RIGHT | proven: CameraTest.aPhotoOfThePhonesCameraGoesIntoTheChat now writes a place into the photo and checks the other phone gets none |
| Camera writes the place into the video | The encoder copied every entry of the original (media3 SampleExporter hands `format.metadata` to the muxer, FrameworkMuxer/InAppMp4Muxer write Mp4LocationData): the other person got the place, in chats and in status | WRONG | Shrink.Placeless muxer keeps only the turn (MediaEdgesTest.aVideoGoesWithoutThePlaceWhereItWasFilmed) |
| Photo or video sent as a document, or a photo this phone cannot draw (goes as file) | Bytes go as they are, place included, without a word | WRONG | Send page reads EXIF / video location first and says "It goes exactly as it is, with the place where it was taken." (MediaEdgesTest.aFileThatTellsThePlaceIsKnownBeforeItGoes; the line on the page is not screen-tested) |
| An extra tap before every photo (choice page Photo / Video) | Always the choice page first | BETTER | The camera chosen last opens at once; back without a picture shows the choice (CameraTest.theCameraKnowsTheLastChoiceAndOneTapIsOne) |
| Photo tapped twice quickly | Two camera apps started; the first file was lost and "gave nothing back" shown | WRONG | Ignored while the camera opens (same test); `CameraTest.theCameraKnowsTheLastChoiceAndOneTapIsOne` |
| Camera turned off by a work profile, the administrator or parental controls | The camera app opens and closes, or nothing happens | WRONG | Said before: "The camera is turned off on this phone..." (CameraTest.aCameraTurnedOffByThePhonesAdministrator) |
| No camera app | Camera.kt:136 says so | RIGHT | `CameraTest.aPhoneWithoutACameraAppSaysSo` |
| Camera permission refused / refused for good | Notice with "Open settings" (Camera.kt:147) | RIGHT | `CameraTest.aRefusedCameraLeadsToTheSettings` |
| Video call uses the camera | Camera.kt:129 says to stop the video first | RIGHT | `CameraTest.aVideoCallThatUsesTheCameraIsNamed` |
| Camera app answers without the file but with an address | Copied from the address (Camera.kt:118-123) | RIGHT | CameraTest.nothingStaysOfWhatWasNotTaken covers the empty answer |
| Camera app answers OK with only a small picture in the extras (very old apps) | "gave nothing back" | BETTER | not done: a 160 px picture is not worth sending; `CameraTest.nothingStaysOfWhatWasNotTaken` |
| HEIC photo, HEVC or HDR video, 200 MP photo | ImageDecoder sniffs the content and decodes at most 2048/4096 px; HDR tone-mapped; HEVC decoded if the phone can | RIGHT / PHONE | PHONE: what the camera of a real phone writes can only be read by a real phone's decoders; the sizes: `PicturesTest.videoSizeAndFrames` |
| 4K or long video above 100 MB | The page shows the estimated size and "make it shorter" before sending (Send.kt:580-582); the cut is on the page | RIGHT | `ProofsAppTest.aVideoAboveTheLimitIsRefusedBeforeItGoes`, `PicturesTest.videoSizeAndFrames` |
| A copy also lands in the gallery (some camera apps) | Said on the vault's camera page (Camera.kt:152) | RIGHT | `ProofsVaultTest.theVaultsCameraNamesTheCopyInTheGallery` |
| Android ends the app while the camera is open | File name kept (rememberSaveable), result delivered after start; the lock is shown because the trip is not remembered | PHONE | `CameraTest.aPhotoComesBackToAPageMadeAnew` |
| The vault locks while the camera is open | The photo waits (v- file) and goes in at the next opening (VaultPage.kt:304) | RIGHT | CameraTest.onlyTheOneFileCanBeReached |
| Lock set to "at once": coming back with a photo | Not asked within 5 minutes; asked when coming back without | RIGHT | CameraTest.theLockKnowsTheWayToTheCamera |
| Turning the phone on the camera or send page | Kept (rememberSaveable; activity not recreated) | RIGHT | `CameraTest.theLastLookOutlivesANewPage` |
| Sticker or "send later" from a camera photo fails (full phone, empty picture) | The photo was deleted and the page closed anyway (Send.kt:202: onDone ran after the inner catch) | WRONG | The page and the photo stay; an empty picture says so (not screen-tested); `CameraTest.anEmptyPictureThatShallBeAStickerStaysOnThePage` |
| A camera photo whose message cannot be made (phone full) | Message taken back, page gone, the photo waits unseen in the private folder for a day | WRONG | the note says why with "Try again", which opens the photo's last look again without the camera (CameraTest.aPhotoThatCouldNotGoComesBackToItsLastLook) |

## Sending, loading, files (core/Media.kt, ui/Send.kt, ui/Attach.kt)

| Case | What happens now | Verdict | What was done (test) |
|---|---|---|---|
| "Free up space" or "Large files" while an own message still waits, is planned or failed | The file was removed; the message then went without it and nobody had it (Media.kt:465, 263) | WRONG | Such files stay (OldFilesTest.aFileThatHasNotGoneYetStays) |
| Connection lost mid-upload / mid-download | Resumed from the offset / by range, hash checked (Api.kt:200-242) | RIGHT | with the connection cut in the middle: `LoadTest.aFileOnItsWayUpGoesOnWhereItsConnectionBroke`, `aFileOnItsWayDownGoesOnWhereItsConnectionBroke` |
| App ended mid-download | LOADING set back at start (Engine.kt:147 resetLoading) | RIGHT | `LoadTest.aDownloadTheAppDidNotSurviveIsTakenUpAgain` |
| Same file tapped twice | One download per file (Media.kt:362) | RIGHT | `LoadTest.twoTapsAreOneDownload` |
| Old file asked from the other phones | Only READY, never view-once (Finder.kt:91) | RIGHT | `OldFilesTest.onlyForThoseWhoGotItAndNeverWhatWasToBeSeenOnce` |
| Storage numbers include failed or forgotten downloads that hold a path | Counted as on this phone (Db.kt storageFlow) | WRONG | storage, sizes and heavy files count only files that are READY (OldFilesTest.storageCountsOnlyWhatIsReallyHere) |
| Save many to Downloads, some fail | Says "Saved N files"; a cut file stays (Conversation.kt:499-505) | WRONG | Conversation.saveAll counts what was written and removes a file that failed; "Saved n of m files" (MediaEdgesTest.savingManyCountsRightAndLeavesNothingCut) |
| Source tells no size | Size checks skipped; refused only at upload | WRONG | measured after the copy and refused with the size and the limit before anything goes (no test: needs a provider without a size; PHONE); `ProofsAppTest.aFileWithoutASizeIsRefusedAtTheLimit` |
| The connection dies without a word in the middle of a file (another network, a lift) | the service still held the file for the dead connection, refused the next one, and the message was shown as failed | WRONG | what had arrived is kept and the file goes on there at once; LoadTest.aFileOnItsWayUpGoesOnWhereItsConnectionBroke, api.test.ts: a file whose connection died without a word goes on at once over a new one |
| A picture of a few kilobytes that is 65,000 x 400 or 5,200 x 5,200 dots large, as a profile picture, a tiny copy, a quote, a map or a link's picture | up to 104 MB in memory, and Android ended the app each time it was drawn: with a profile picture at every start (ui/Parts.kt decode) | WRONG | one decoder for all pictures, with a most of 4 million dots, 16 million close up; `DecodeTest.aTinyFileNeverBecomesAHugePicture`, `DecodeTest.theChatsOpenWithSuchPicturesInThem`; a check allows no other decoder (scripts/checks/one_decoder.py) |
| "Free up space" and a file in My notes, with one phone only | the only copy was deleted, although the words say that a tap brings it back (core Media.kt free) | WRONG | it stays until another phone of one's own has it; `EngineEdgesTest.aFileInMyNotesIsNotFreedWhileItIsNowhereElse` |
| A photo to be seen once is looked at on one of two phones of the same person | the other phone was told without the name of the chat, took no notice, and showed it once more (core Media.kt lookOnce) | WRONG | it is told with the chat and lets go of its copy; `EngineEdgesTest.aPhotoToBeSeenOnceIsSeenOnceOnAllPhonesTogether` |
| A photo to be seen once is still loading here while it is opened on another phone | the loading wrote the old row back, and it could be opened again (core Media.kt load) | WRONG | the row is read again before it is written; `EngineEdgesTest.aPhotoToBeSeenOnceIsNotReadableAgainOnTheOtherPhone` |
| Somebody answers a photo to be seen once | its small picture (64 dots) went along in the quote and stayed in both chats, also after the look; so in 1.1.0 | WRONG | no small picture is made of it, none is taken from an older app, and what 1.1.0 kept is taken away with the update (`ChatEdgesTest.aPhotoToBeSeenOnceLeavesNoSmallPictureAnywhere`, `whatAnOlderAppSendsAlongOfAPhotoToBeSeenOnceIsLeftOut`, `whatWasKeptOfPhotosToBeSeenOnceIsTakenAwayWithTheUpdate`) |

## Sharing in and out (MainActivity.kt, work/ShareProvider.kt)

| Case | What happens now | Verdict | What was done (test) |
|---|---|---|---|
| More than 30 files shared in | The rest dropped without a word | WRONG | Told how many were taken (SharesTest.sharedFilesAboveTheMostAreNotLeftOutSilently) |
| Styled text shared in | getStringExtra gave nothing: text lost | WRONG | read as text of any kind (not tested); `ProofsAppTest.wordsWithAStyleAreSharedAsWords` |
| A lent file breaks off (vault locked, file gone) while another app reads | IllegalStateException in the lending thread: the app crashed; or the other app kept a cut file as whole | WRONG | The pipe ends with an error (MediaEdgesTest.aLentFileThatBreaksOffEndsWithAnError) |
| Another app shares this app's own private files | Refused (MainActivity foreign()) | RIGHT | `ProofsAppTest.thisAppsOwnFilesAreNeverTakenFromOutside` |
| App ended after sharing in, before sending | The share page closes without a word (Collect.kt:292) | WRONG | says "The app was closed meanwhile. Share it again from the other app." (no test; PHONE: needs Android to end the app) |
| Another app shares `content://0@<this app>.share/...`: Android leaves the user in front of the "@" aside | the check compared the whole word, so a photo out of a notification could be put on the share page (MainActivity.kt, ui/Camera.kt) | WRONG | only what stands after the "@" counts; `ProofsAppTest.thisAppsOwnFilesAreNeverTakenFromOutside` |

## Status (ui/Status.kt, ui/StatusTab.kt, core Db.kt stories)

| Case | What happens now | Verdict | What was done (test) |
|---|---|---|---|
| Hold a part to read it, let go | Letting go counted as a tap: jumped on | WRONG | onLongPress catches it (PicturesTest.holdingAStatusAndLettingGoStaysOnThePart) |
| The bin on an own part | Deleted for everybody with one tap | WRONG | Asks first, the part waits (PicturesTest.deletingAPartOfMyStatusAsksFirst) |
| Next person after the last part | The live list re-sorts as parts are seen: people were skipped or the viewer closed | WRONG | Order kept as it was at opening (not screen-tested); `StatusEdgesTest.thePeopleFollowOneAnotherInTheOrderOfTheBeginning` |
| Last part of a muted person | indexOf -1 opened somebody else | WRONG | Goes back (not screen-tested); `StatusEdgesTest.aMutedPersonsStatusOpensWithNameAndAnswerAndEndsThere` |
| A blocked person's status | Still shown, with a reply box | WRONG | Left out of both lists (TalkTest.pollsListsPlacesAndStatus) |
| Reply field touched but still empty | The part moved on and the answer quoted the next one | WRONG | Waits while the field has focus, goes on after sending (not screen-tested); `StatusEdgesTest.thePartWaitsWhileAnAnswerIsBegun` |
| Photo or video part without connection | Marked seen at once, endless spinner | WRONG | Seen only when shown; "could not be loaded" with Try again, or "not there any more" (not screen-tested); `StatusEdgesTest.aPictureThatDoesNotComeIsSaidAndNotCountedAsSeen` |
| Share tapped before "Who sees it" has loaded | Could go to everybody (Status.kt:93,112) | WRONG | Share and the page before sending wait until "Who sees my status" is read (no test: the read is too quick to catch on the bench); triggered with a busy phone: `StatusEdgesTest.shareWaitsUntilItIsKnownWhoMaySeeIt` |
| App ended while a status in parts is made | The rest of the parts vanish without a word (Media.kt:193-224) | WRONG | the parts not yet posted are written down (Unposted) until all went; the status place then offers "Choose again" or "Let it go" (PicturesTest.partsThatDidNotGoOutAreOfferedAgain; the real kill: PHONE) |
| Two quick taps on the heart | Two reactions possible (Status.kt:255) | WRONG | A second tap waits for the first, and finds the heart given even before the page has looked again; `StatusEdgesTest.twoQuickTapsOnTheHeartAreOneReaction`, `StatusEdgesTest.aTapBeforeThePageHasLookedAgainGivesNoSecondHeart` |
| Very long status words | Not scrollable, ends cut (Status.kt:354) | WRONG | words and captions scroll (no test; PHONE for the look); `StatusEdgesTest.sevenHundredLettersCanBeReadToTheEndOnASmallPhone` |
| TalkBack: no "Previous", photo without a name | Status.kt:231, 359 | WRONG | actions "Previous" and "Next"; a photo says "Status photo, part i of n" and its words (no test; PHONE with TalkBack); `StatusEdgesTest.aScreenReaderGoesBackAndForth` |
| Quoted status that has ended | "This status has ended." | RIGHT | PicturesTest.aQuotedStatusOpensWhileItLives |
| Up to 90 s, longer cut to a window or split in order | Shrink.parts | RIGHT | PicturesTest.statusLengths |
| Somebody becomes a contact while a status "only for these" is open or still being made | they could see it | WRONG, privacy | only who was there to choose from gets it, and a newcomer follows the choice; StatusEdgesTest.aNewContactDoesNotSeeAStatusMeantForOthers, MakingTest.whoBecomesAContactWhileAStatusIsMadeDoesNotGetIt |
| A part the service refused is tapped to go again; a part being made is stopped | nothing happened: both had slipped into a comment of the code | WRONG | StatusEdgesTest.aPartThatDidNotGoIsSentAgainAndOneBeingMadeIsStopped |
| A status that comes through a group, from somebody who is no contact | it was shown (core Inbox.kt) | WRONG | a status comes from a contact and straight; `EngineEdgesTest.aStatusComesFromAContactAndNotThroughAGroup` |

## Location and live location (work/PlaceService.kt, ui/Map.kt, core Chats.kt)

| Case | What happens now | Verdict | What was done (test) |
|---|---|---|---|
| Live location running, then the person is blocked | Positions still sent | WRONG | movePlace sends only where a message may go, and ends the share (SafetyTest.aLiveLocationStopsWhenDeletedOrBlocked) |
| Live message deleted (or chat left) while sharing | GPS and the notification ran on until the end | WRONG | The share ends and the service stops when none is left (same test); `PlaceEdgesTest.aDeletedShareEndsWithTheNextPositionAndTheServiceWithIt` |
| Stop in the notification after the message was deleted | Decoding an empty message crashed | WRONG | Guarded; the service still stops (not tested on the JVM); `PlaceEdgesTest.stopWorksAlsoWhenTheMessageIsGone` |
| Map of a place that is deleted while it is open | Crash on decoding | WRONG | Shows the empty page (not tested); `ChatRowsEdgesTest.aPlaceDeletedWhileItsPageIsOpenClosesThePage` |
| Phone clock set back while sharing | Updates stopped for as long | WRONG | elapsed time used (not tested); `PlaceEdgesTest.aPhoneClockSetBackDoesNotStopThePositions` |
| Restart of the app | Shares go on or end for both sides (PlaceService.kt:64-76) | RIGHT | SafetyTest.aLiveLocationGoesOnOrEndsHonestly |
| Location refused for good | Explanation and "Open settings" (Map.kt:313) | RIGHT | `PlaceEdgesTest.aRefusedLocationLeadsToTheSettings` |
| Place from another client with an end far away | Not limited (Inbox.kt:348) | WRONG | capped at 9 hours from arrival; an older move after a newer one is ignored (SafetyTest.aLiveLocationSendsOneNewPositionAndHasAnEnd) |
| Offline for hours while sharing | Every update queued, hundreds sent later | WRONG | an unsent older position of the same share is dropped: one goes (SafetyTest.aLiveLocationSendsOneNewPositionAndHasAnEnd) |
| Battery saver stops location with the screen off | The notification still says "Sharing" | WRONG / PHONE | said before sharing and on the map of one's own share (MediaEdgesTest.liveSharingSaysWhatMakesItUnreliable; the real effect: PHONE) |
| Notifications refused | Only the bubble in the chat shows the share | WRONG | said in the same place (same test); `PlaceEdgesTest.refusedNotificationsAreNamedBeforeSharing` |
| Lock screen text of the location notification | Public title "New message" (Notifier.kt:286) | WRONG | public title "Sharing your location", and "Location sharing has stopped" (MediaEdgesTest.theLockedScreenSaysWhatTheSharingIs) |

## Vault (ui/VaultPage.kt, core Vault.kt)

| Case | What happens now | Verdict | What was done (test) |
|---|---|---|---|
| Files chosen while the vault locked itself | Ignored without a word | WRONG | Said (not tested); `ProofsVaultTest.whatIsChosenAfterTheVaultLockedItselfIsNotTakenAndItIsSaid` |
| "Save a readable copy" while the vault locked, or a failure half-way | An empty or cut readable file stayed outside | WRONG | The file is removed again and it is said (not tested); `ProofsVaultTest.aReadableCopyIntoALockedVaultLeavesNoEmptyFile`, `aReadableCopyThatFailsHalfWayIsRemoved` |
| Wrong PIN, waiting time | Counted before the check, growing wait | RIGHT | VaultTest; `PartsTest.guessingGetsSlower` |
| Import ended half-way by Android | The encrypted part stays unused (Vault.kt:168) | WRONG | swept when the vault opens (PartsTest.openingRemovesWhatAHalfDoneImportLeft) |
| Thousands of items | All rows with thumbnails at once (Vault.kt:42) | WRONG | read a page at a time as scrolled to (VaultTest.thousandsOfNotesAreReadAPageAtATime) |
| The chats are damaged, or this phone was signed out, and they are erased | the vault went with them without a word (core Store.kt wipe) | WRONG | it stays behind its PIN, and the question says so; `DecodeTest.erasingDamagedChatsLeavesTheVaultAndSaysSo`, `PartsTest.erasingTheChatsLeavesTheVault` |
| The list of what is in the vault is lost | all its files were taken for leftovers and deleted at the next opening (core Vault.kt sweep) | WRONG | without a list nothing is tidied away; `PartsTest.aVaultWhoseListIsLostKeepsItsFiles` |
| The vault's database is damaged | SQLCipher never deletes a damaged file by itself (read in its source, DefaultDatabaseErrorHandler), unlike Android's own SQLite | right | CANNOT: SQLCipher runs only on a phone; what follows from an empty list is tested by `PartsTest.aVaultWhoseListIsLostKeepsItsFiles` |

## Backup and restore (work/Backups.kt, core Archive.kt)

| Case | What happens now | Verdict | What was done (test) |
|---|---|---|---|
| Wrong key, newer version, cut file | Refused, database rolled back (Archive.kt:81-110) | RIGHT | a damaged file was called "No connection": repaired; `MoveTest.aBackupThatCannotBeOpenedLeavesNothingAndSaysWhy` |
| Failure while writing the daily backup | The file is removed (Backups.kt:47) | RIGHT | `BackupsTest.aCopyThatFailsLeavesNoCutFile`, `anUnfinishedBackupNeverTakesTheRoomOfAWholeOne` |
| App ended while writing the daily backup | The cut file keeps the final name and counts among the three kept | WRONG | written as .part, renamed when whole; a .part never counts and is removed at the next run (BackupsTest.anUnfinishedBackupNeverTakesTheRoomOfAWholeOne, aFolderThatCannotRenameStillGetsWholeBackups) |
| "One copy elsewhere" fails half-way | Cut file stays (Devices.kt:154) | WRONG | Backups.single removes the cut file (BackupsTest.aCopyThatFailsLeavesNoCutFile) |
| Restored backup with a message still waiting | Shows as waiting, outbox empty (Archive.kt:153) | WRONG | shows "Send again" (MoveTest.aRestoredMessageThatHadNotGoneCanBeSentAgain) |
| Vault: Android's picker is open while the vault locks itself | the answer went to a page that was gone: nothing was said, an empty file stayed outside | WRONG | the vault keeps the answer until it is opened again; `ProofsVaultTest.whatIsChosenGoesIntoTheVaultThatWasOpenedAgain` |
| The connection breaks in the middle of a piece on its way up | the library sent the whole piece once more from the old place | WRONG | the service is asked how much it has, and it goes on there; `LoadTest.aFileOnItsWayUpGoesOnWhereItsConnectionBroke` |
| A status part is opened before the phone has looked whether its picture is here | it counted as seen, also when the picture never came | WRONG | nothing counts as shown or seen until that is known; `StatusEdgesTest.aPictureThatDoesNotComeIsSaidAndNotCountedAsSeen` |
| A very small backup is damaged | it looks the same as a wrong key | better | the words name both; `StartEdgesTest.restoringOutlivesANewPageADamagedFileAndAWrongKey` |
| The backup goes into a slow folder, such as a cloud app's or a memory card | while it was written no message went or came: the rows went straight there within one transaction (core Archive.kt) | WRONG | the rows go into a private encrypted file first, which takes a moment; `CopyEdgesTest.aSlowPlaceForTheBackupKeepsNobodyWaiting` |
| Folders, former contacts among the blocked, refused reminders, quiet hours of a chat, links of a group | missing after a restore and on a linked phone (core Archive.kt) | WRONG | they come along; `CopyEdgesTest.foldersComeAlongToALinkedPhoneAndWithABackup`, `CopyEdgesTest.whatIsKeptBesideTheTablesComesAlong` |
| The app is ended in the middle of a backup or of linking | half a copy stayed on the phone for good | WRONG | it is deleted at the next start; `EngineEdgesTest.halfACopyIsTidiedAwayAtTheNextStart` |
