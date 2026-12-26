# Edge cases: room on the phone, and large files from phone to phone (27 December 2026)

The clearing (`core/Space.kt`), the copy it relies on (`core/Attic.kt`), the page (`ui/RoomPage.kt`); the way from phone to phone (`core/Straight.kt`), its line (`work/RtcCables.kt`), what a chat says about it (`ui/FarPart.kt`). The largest file is 2 GB: the size these tests cover.

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| Nobody switched the clearing on | nothing ever leaves by itself (Space.kt:34) | new | `SpaceTest.nothingLeavesWithoutTheChoice` |
| The app is ended while a copy goes up, or half of it lies in the Drive | half a copy counts as none; the file stays here | new | `SpaceTest.halfACopyIsNoCopy`, `SpaceTest.anAppThatEndsInTheMiddleLosesNothing` |
| The Drive is full | only what found room there may leave this phone | new | `SpaceTest.inAFullCloudOnlyWhatFoundRoomCounts` |
| The Drive is full, and what the person no longer wants there would make room for the chats | that goes first, then the chats go up | new | `SpaceTest.aFullCloudIsRelievedBeforeTheChatsGoUp` |
| Somebody deletes the copy by hand, also in the last moment | the file stays on this phone | new | `SpaceTest.deletedByHandThereAtTheLastMoment` |
| Deleted there after it had left this phone | said on the page; it may still come from another phone of the chat | new | `SpaceTest.whatIsDeletedThereMayStillBeOnAnotherPhone` |
| The account was disconnected, or the permission taken back | nothing leaves, and nothing is called lost only because the Drive cannot be read | fixed | `SpaceTest.withoutThePermissionNothingLeavesAndNothingIsCalledLost` |
| The file on this phone is damaged | it is never taken for the original, and never called safe | fixed | `SpaceTest.aFileThatIsDamagedHereIsNeverCalledSafe` |
| A place that tells no fingerprint | is never relied on: nothing leaves this phone for it | new | `SpaceTest.aPlaceThatDoesNotSayWhatItHoldsIsNotReliedOn` |
| Two phones of one account | the second one never deletes what the first one put there | fixed | `SpaceTest.anotherPhoneOfThePersonNeverTakesAwayWhatLiesOnlyThere` |
| A new recovery key | nothing leaves until the copy was made anew with it | new | `SpaceTest.withANewRecoveryKeyTheCopyHasToBeMadeAnewFirst` |
| The photos lie there, but not the whole of the chats | nothing leaves: without the chats nobody could find them again | new | `SpaceTest.withoutAWholeCopyOfTheChatsNothingLeaves` |
| Starred, seen once, disappearing, or not sent yet | never leaves by itself | new | `SpaceTest.whatIsMarkedPassingOrNotSentYetStays` |
| Taken off this phone less than 30 days after it came | does not come back by itself | fixed | `SpaceTest.whatWasTakenOffDoesNotComeBackByItself` |
| Photos and files are switched off in the copy, or the copy is deleted, while some lie only there | asked first, with their number and size; bringing them back is offered | fixed | `SpaceTest.whatLiesOnlyThereIsNotThrownAwayByAccident`, `RoomPageTest.deletingTheCopyAsksAboutWhatLiesOnlyThere` |
| A copy an older version made | what nobody needs there is tidied once, nothing else | new | `SpaceTest.whatAnOlderVersionLeftThereIsTidiedOnce` |
| Files picked by hand that are not in the Drive | a second question; "Keep" is the safe answer | new | `RoomPageTest.whatIsPickedByHandNeedsASecondWordWhenItIsNotInTheDrive` |
| Clearing with a real Google account | the same rules, by the size and the fingerprint Google itself tells | new | PHONE: needs a person signed in to Google; the answers of Google are played back in `DriveTest` |
| The line breaks in the middle of a large file | it goes on at the very byte; after the phone itself went off, at the last whole piece | new | `StraightTest.whatBreaksOffGoesOnWhereItStopped`, two:far |
| A weak line breaks near the beginning, again and again | what went counts, not what was asked for: the file comes whole on the same day | repaired | `StraightTest.aLineThatBreaksTwelveTimesStillBringsTheFileToday` |
| Much of what such a line was given is lost with it | of that only a little counts as given | repaired | `StraightTest.whatIsLostOnTheWayIsNotCountedAsGiven` |
| Somebody fetches the same file over and over | five times the whole file a day, then nothing until the next day | new | `StraightTest.nobodyDrawsTheWholeFileAgainAndAgain` |
| A line is closed, or the network under it is gone, and the other phone hears nothing of it | the words through the service say it: held back, going on, a new network; nobody sits before a dead line until its time is up | repaired | `StraightTest.aHoldAndItsEndAreHeardAlsoWhenTheLineJustFallsSilent`, `StraightTest.aDeadLineIsLeftAsSoonAsThereIsANewNetwork` |
| "Here" comes in the pause after a break | it goes on at once | repaired | `StraightTest.aWordThatComesInThePauseIsNotLost` |
| The other phone lets it go on while this one is away for long | asked again with the next line to the service | repaired | `StraightTest.whoWasAwayWhenItWasLetGoAsksAgain` |
| All of it had come, and the app is ended before it was compared | compared then, not fetched a second time | repaired | `StraightTest.whatCameWholeIsComparedAndNotFetchedAgain` |
| A changed app at the other end sends without end | above 16 MB that nobody has taken yet the line is given up | repaired | `StraightTest.aLineThatIsFloodedIsGivenUp` |
| The app is ended in the middle | the same, after it was opened or woken | new | `StraightTest.anAppEndedInTheMiddleGoesOnAfterwards`, two:far |
| The other phone is off | "Waits for the other phone"; it comes when both are online, within 14 days without another question | new | `StraightTest.itWaitsForThePhoneThatIsAwayAndForTheAppThatWasEnded` |
| A byte arrives wrong | found by the fingerprint; only that piece comes again | new | `StraightTest.aWrongByteIsFoundAndOnlyItsPieceIsFetchedAgain` |
| The sender's own file is no longer what the message describes | refused, and nothing of it stays | new | `StraightTest.aFileThatIsNotWhatTheMessageSaysIsNotTaken` |
| No room on the phone, from the start or in the middle | said; what came stays; it goes on once there is room | new | `StraightTest.withoutRoomNothingBeginsAndItComesOnceThereIsSome`, `StraightTest.aPhoneThatRunsFullInTheMiddleStopsAndGoesOnLater` |
| One of the phones is on mobile data | waits for Wi-Fi, or for the yes of that person, for this one file | new | `StraightTest.overMobileDataNothingGoesWithoutTheWordOfThatPerson`, `FarPageTest.overMobileDataThePersonDecides` |
| Somebody hides their address in calls | asked first, because on this way the other phone sees it | new | `StraightTest.aHiddenAddressStaysHidden`, `FarPageTest.whoHidesTheirAddressIsAskedFirst` |
| Two networks let no phone through to another | said so, tried again by itself; there is no relay for files, it would use up what is free | new | `StraightTest.phonesThatCannotReachEachOtherSaySoAndTryAgain` |
| Which mobile networks let two phones through | not known | open | PHONE: two real phones in two real networks |
| Somebody outside the chat asks for the file | gets the same answer as for a file that does not exist | new | `StraightTest.nobodyElseGetsItAndDeletedIsDeleted` |
| The message is deleted while the other phone waits | the waiting ends there | new | `StraightTest.nobodyElseGetsItAndDeletedIsDeleted` |
| A group | one after the other; whoever has it can give it on when the sender's phone no longer has it | new | `StraightTest.inAGroupItGoesToOneAfterTheOtherAndAnybodyWhoHasItHelps` |
| Several phones of one person | each gets it | new | `StraightTest.aNewPhoneOfTheSamePersonGetsItToo` |
| The clearing would take the sender's file before the others have it | it stays until everybody in the chat has it | new | `StraightTest.theSendersCopyStaysUntilTheOthersHaveIt` |
| "Not now" | what came stays, nothing comes by itself, a touch goes on there | new | `StraightTest.whoStopsItKeepsWhatCameAndItDoesNotComeByItself`, `FarPageTest.notNowMeansNotNow` |
| The other phone has an app from before this version (1.1.0) | it reads what the file is and that an update is needed, and shows no file that never comes | new | `StraightTest.anOlderAppReadsWhatToDo`, older:far |
| A file of 250 MB | goes whole, with a break in the middle, and never more than 5 MB of it are on the way | new | `StraightTest.aFileOfAQuarterGigabyteGoesWhole`, two:far |
| The largest file, 2 GB, and a little more: a break and a wrong byte past the place where 32 bits run over; one byte too little room | goes on there, only the piece with the wrong byte comes again; nothing begins without room | new | `TwoGigabytesTest.theEndOfTheLargestFileGoesOnAfterABreakAndAWrongByteIsFoundThere` |
| A film of 2 GB is locked and shown from any place | read there without what lies before | new | `TwoGigabytesTest.aFileThisLargeIsLockedAndReadAtAnyPlace` |
| The sender wants to stop it for a while, in the middle, and closes the app | it stops at once, stays on hold, and goes on where it stopped | new | `StraightTest.theSenderHoldsItBackAndLetsItGoOn`, `StraightTest.heldBackWhileItGoesItStopsAtOnce`, `FarPageTest.theSenderHoldsItBackAndLetsItGoOn` |
| Half a file lies there and nobody wants it any more | one touch deletes what came; a later wish begins anew | new | `StraightTest.whatCameCanBeThrownAway`, `FarPageTest.whatCameCanBeDeleted` |
| It is saved to the phone from the menu of its message, and the menu is gone before a place was chosen | it is written whole, and the app says so | repaired | `FarPageTest.whatCameIsSavedFromTheMenuOfTheMessage` |
| The phone is turned while a place is chosen | the file is remembered and written | repaired | `FarPageTest.whatIsToBeSavedIsRememberedWhileThePhoneIsTurned` |
| No network at all, and the file is not to go over mobile data | the line says that it waits for the network, not for Wi-Fi | repaired | `FarPageTest.overMobileDataThePersonDecides` |
| Larger than that | refused before anything is copied, with the number | new | `FarPageTest.theLimitIsTheSizeThatIsCovered`, `ProofsAppTest.aFileWithoutASizeIsRefusedAtTheLimit` |
| The phone's clock lags a little while a picture or a large file is still being made | it stays below what was sent before it | repaired | `MakingTest.whatIsStillBeingMadeStaysBelowWhatWentBeforeIt` |
| A second place over WebDAV says no fingerprint | what was laid down is read back and compared; it counts only while the place's mark for it stays the same, without marks it is read each time | new | `DavTest.aByteThatTurnedOverOnTheWayIsFound`, `DavTest.aPlaceWithoutMarksIsReadEachTimeSomebodyReliesOnIt` |
| Somebody changes, shortens or deletes a file there by hand, or a new phone takes the copy over | noticed before anybody relies on it; the file stays on the phone; what is unknown is read once, what is damaged is laid down anew | repaired | `DavTest.whatIsChangedThereIsNoticedBeforeAnybodyReliesOnIt`, `DavTest.theCopyLivesThereLikeInTheDrive` |
| The line breaks, or the app is ended, in the middle of a large file there | half a file counts as none; only the missing pieces go up again | new | `DavTest.aLargeFileGoesInPiecesAndABreakCostsOneOfThem` |
| What broke off there and is never finished | goes after two weeks | new | `DavTest.whatBrokeOffLongAgoTakesNoRoomForEver` |
| Files of the person's own in the same folder | never read, never deleted | new | `DavTest.whatIsNotOursIsLeftAlone` |
| Wrong password, full, busy, no word about room | said as what it is; busy is asked again | new | `DavTest.whatThePlaceSaysIsUnderstood` |
| The place points to another address, or has no safe line | the password goes nowhere else; an open line is refused | new | `DavTest.whatThePlaceSaysIsUnderstood` |
| Places write their answers in different ways, or cannot begin in the middle of a file | understood all the same | new | `DavTest.placesWriteTheirAnswersInDifferentWays`, `DavTest.whatGoesUpComesBackAndGoesAway` |
| A second place is typed in wrongly: the password, the address, no safe line, something else answers there, it is full, too busy, no connection | each is said in its own sentence, before anything is kept or any copy is touched | new | `PlacePageTest.whatIsWrongIsSaid`, `PlacePageTest.aPlaceIsTriedBeforeItIsUsed` |
| Something is changed after the test | the place has to be tested again before it can be used | new | `PlacePageTest.aPlaceIsTriedBeforeItIsUsed` |
| Somebody reads the files of the app, its settings, a report about a fault or its backup | the password for the place stands in none of them | new | `PlacePageTest.thePasswordStandsNowhere` |
| The password is changed or withdrawn at the place | the copy stops and says so on the page, in the chat list and as a notification; typed anew it goes on with the same code | new | `PlacePageTest.anotherPasswordAndTheSameCode` |
| The place is full | said; nothing leaves this phone; once there is room it goes on | new | `PlacePageTest.aFullPlaceIsSaidAndNothingIsLost` |
| The person goes from Google Drive to another place while files lie only in the Drive, and back | asked first, and brought back first if they want; what is known of one place is never taken for the other | new | `PlacePageTest.fromGoogleToAnotherPlaceAndBack`, `AtticTest.theCopyMovesToAnotherPlaceAndComesBack` |
| The copy there is switched off or deleted | the password is forgotten; it is kept only while files lie nowhere but there | new | `PlacePageTest.switchedOffThePasswordIsForgotten` |
| Android ends the app while a place is being chosen | the choice is lost, and no code is given to the place of before | new | `PlacePageTest.anAppThatIsClosedWhileThePlaceIsChosen` |
| The chats at such a place were damaged after they had been checked, and its list still says what was read then | they are asked for anew before a file leaves; it stays | new | `SpaceTest.aListThatOnlyRemembersIsNotBelievedAboutTheChats` |
| A new phone, and the copy lies at such a place | found there with the address, the name and the password, and opened with the code | new | `PlacePageTest.aNewPhoneFindsTheCopyThere` |
| A server that others have written (Apache): tried, a film of 70 MB, changed by hand, stopped in the middle, its disk full, a lost phone | the same answers as from the played one | new | `RealDavTest.aRealServerIsTriedAndUsed`, `RealDavTest.aServerThatStopsInTheMiddle`, `RealDavTest.aRealServerThatIsFull`, `RealDavTest.aLostPhoneComesBackFromThere` |
| The place cannot prove that it is what it says (a certificate of somebody nobody knows) | said; neither the name nor the password goes there | new | `cloud:there`, `PlacePageTest.whatIsWrongIsSaid` |
| The app is taken off the phone and put on again; the only copy lies at a server that speaks WebDAV | account, chats and a document come back with the code, the document is the same byte by byte, the other person notices nothing, and the copy goes on from the new phone | new | `cloud:again` |
| The network goes while the copy is asked for | nothing half stands there; it goes on afterwards | new | `cloud:there` |
| The real Koofr and InfiniCLOUD | not known: nobody has an account there | open | PHONE: an account of a real person at each of the two |
