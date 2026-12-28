# Edge cases: voice messages and music, notes, lists, reminders, sharing, the assistant, viewer, sounds, wallpapers, linked phones

Read by a fresh reader on 25 December 2026, then each case brought about on purpose.

## Voice messages and music

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| The controls outside the app name the sender of a hidden chat | the name stood on the lock screen | `VoiceEdgesTest.theControlsOutsideTheAppKeepTheNameOfAHiddenChat` |
| The phone fills up while recording | the recording was deleted and called too short | `VoiceEdgesTest.aRecordingThatCouldNotBeKeptIsSaid` |
| The recording cannot be put away as a draft | the app ended | `VoiceEdgesTest.aDraftThatCannotBeWrittenDownIsSaid` |
| The app is ended while recording | the open recording lay on the phone for ever | `VoiceEdgesTest.aRecordingCutOffWithTheAppDoesNotLieThere` |
| The phone is full while a song is measured | the app ended at each opening of that chat | `VoiceEdgesTest.aFullPhoneLeavesASongWithoutItsMeasureAndNothingElseHappens` |
| A damaged recording | nothing happened, sometimes the app ended | `VoiceEdgesTest.aDamagedRecordingSaysSoAndNothingStaysOpen` |
| Played during a call | the call went on hold | `VoiceEdgesTest.duringACallNothingPlaysOverIt`; `VoiceEdgesTest.whatWasPausedDoesNotGoOnDuringACall` |
| A sound whose length is not known | each touch went back to the start | `VoiceEdgesTest.aSongOfUnknownLengthLearnsItFromThePlayer` |
| The bar in Android's controls | moving it did nothing | `VoiceEdgesTest.theBarInAndroidsControlsMovesTheVoice` |
| Paused for ten minutes | it lets the phone rest | `VoiceEdgesTest.pausedForTenMinutesItLetsThePhoneRest` |
| Another app sounds for a moment, or keeps the sound | goes on after it, or stays quiet | `VoiceEdgesTest.aShortSoundPausesAndACallEndsIt`; `VoiceEdgesTest.anotherAppThatKeepsTheSoundIsRespected` |
| A second sound is started | the first stops and keeps its place | `VoiceEdgesTest.aSecondSoundStopsTheFirstAndBothRememberTheirPlace` |
| Several in a row, at the chosen speed | each once | `VoicePlayTest.eachPlaysOnceInTurnAtTheChosenSpeed` |
| Headphones pulled out, the phone held to the ear | pause; the ear takes over | `VoicePlayTest.pulledHeadphonesPauseAndTheEarTakesOver` |
| Deleted while it plays | it stops | `ChatVoiceEdgesTest.aVoiceMessageDeletedWhileItPlaysStops` |
| Back, another app, a call or a refusal while recording | asked or kept | `VoiceRecordTest.backWhileRecordingAsksAndKeeps`; `VoiceRecordTest.leavingTheAppKeepsTheRecording`; `VoiceRecordTest.aVoiceMessageThatCannotGoWaitsAsADraft` |
| Held, slid to the left, let go before the end of the way | it was sent; from half the way on the line says "Let go to cancel", and nothing is sent | `VoiceRecordTest.lettingGoAfterSlidingLeftSendsNothing`; `VoiceRecordTest.slidingAllTheWayCancelsUnderTheFinger`; `VoiceRecordTest.whoSlidesBackStillSends` |
| The thumb moves in a bow, to the left and up | it locked and recorded on; what counts is where it goes most | `VoiceRecordTest.aBowToTheLeftCancelsAndDoesNotLock`; `VoiceRecordTest.aBowUpwardLocks` |
| Android takes the finger away, as for its own Back from the same edge | the recording ran on and the next touch sent it; it waits as a draft, and the key keeps its edge for itself | `VoiceRecordTest.aFingerTakenAwayNeverSends` |
| "Slide to cancel" and the running time, small phone, large letters | the words ran over the time | `VoiceRecordTest.theWordsNeverLieOverTheTime`; `VoiceRecordTest.theWordsNeverLieOverTheTimeOnASmallPhone`; `VoiceRecordTest.theWordsNeverLieOverTheTimeInLargeText` |
| The app was updated | "What is new" comes once, when the list of chats is in front, and stays in the settings | `NewsTest.whoUpdatesSeesItOnceAndEachThingHasItsWay` |
| The app was just installed | nothing is new to somebody who does not know the old | `NewsTest.whoHasJustInstalledIsNotTold` |
| Updated, and opened by a notification or in the middle of something | nobody is taken out of what they do | `NewsTest.nobodyIsTakenOutOfAChat` |
| The news on a small phone at night with large letters | each can be read whole | `NewsTest.itFitsASmallPhoneAtNightWithLargeLetters` |
| After the update both the question about the walk and the news want to be seen | the question first, the news when it is answered; never one upon the other, neither a second time | right | `NewsTest.theQuestionAboutTheWalkComesFirst` |
| Loudspeaker, ear and calls with the real sound of a phone | only there | PHONE: a virtual phone has no ear piece and no second sound that takes the loudspeaker away |

## Notes, lists and reminders

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| An alarm comes late and something plans in between | today's reminder never rang | `SharedEdgesTest.aReminderWhoseAlarmComesLateStillRings` |
| The alarm starts the ended app on a slow phone, and its few seconds are over before the chats are open | the message or reminder waited for the check every quarter of an hour; now the work goes on by itself | `TogetherAppTest.anAlarmOnASlowPhoneIsNotForgotten` |
| The time of a planned message comes while the app sleeps in the background without a line | it noted "waits for a connection", its alarm was taken back, and the message lay there until the app was opened or the next check came; now the line is opened for it | `TogetherAppTest.aPlannedMessageOpensTheLineItself`, visit `e2e:later` |
| The other person writes while I write the same note | their words vanished on all phones | `TogetherEdgesTest.aLineThatArrivesWhileOneWritesIsNotLost`; `SharedEdgesTest.wordsThatArriveWhileOneIsTypingAreKeptBesideTheNote` |
| Back at once after the last letter; the app lock while writing | the last words were gone | `TogetherEdgesTest.theLastLettersAreKeptWhenThePageIsLeftAtOnce`; `TogetherEdgesTest.whatWasTypedInANoteOutlivesTheLock` |
| Two changes at the same moment, each plans the alarm | the one that had looked first could win: the new reminder had no alarm; now one plans after the other | `ChatPagesEdgesTest.theAlarmIsAlwaysThatOfTheNextReminder` |
| A reminder missed by hours, or with notifications refused | it vanished without a word | `TogetherEdgesTest.aReminderOfAChatThatWasMissedIsToldWhenTheAppOpens`; `TogetherEdgesTest.withNotificationsOffAReminderIsToldInTheApp`; `SharedEdgesTest.aReminderNobodySawIsToldOfLater` |
| The phone is full when a reminder rings | the app ended | `TogetherEdgesTest.onAFullPhoneAReminderRingsOnce` |
| "For both" chosen, then the lock | it was set for the other alone | `TogetherEdgesTest.forWhomStaysChosenThroughTheLock` |
| The whole chat is erased while its list, note or reminder is open | grey lines for ever | `TogetherEdgesTest.aListAndAReminderWhoseChatIsErasedCloseTheirPages` |
| The time is not chosen after typing "Remind me of" | the words were gone | `TogetherEdgesTest.closingTheCalendarKeepsTheWords` |
| A note or a line that is too long | cut without a word | `TogetherEdgesTest.aNoteAndALineThatAreTooLongAreCutWithAWord` |
| Two reminders in the hour that the clock jumps over; the hour that comes twice | one of them did not ring; it rings once | `SharedEdgesTest.bothTimesInsideTheSkippedHourRing`; `SharedEdgesTest.theHourThatComesTwiceRingsOnce` |
| A flight to another time zone | it rings by the clock there | `TogetherEdgesTest.afterAFlightItRingsByTheClockOfTheNewPlace`; `SharedTest.theZoneOfTheReceiverCounts` |
| After a restart, with the other phone off | it rings | `TogetherAppTest.aReminderFromSomebodyRingsHereAtSixWhileTheirPhoneIsOff` |
| Two change a note while both are offline | both stay | `TogetherAppTest.aNoteChangedByTwoAtOnceKeepsBoth` |
| Short months, and a linked second phone | the last day; both know | `SharedTest.whenItRings`; `SharedTest.aLinkedSecondPhoneHasThemAndAnswersForTheSamePerson` |
| Late alarms while the phone sleeps deeply | only there | PHONE: how late Android lets an alarm ring depends on the maker of the phone; what happens then is tested above |
| A reminder on a day that does not exist, from another app | the calculation failed each time, and no reminder and no planned message rang any more | `EngineEdgesTest.aReminderOnADayThatDoesNotExistKeepsNothingFromRinging` |
| Somebody asks again and again for what is shared in a chat | each time up to 2,000 messages went out, until this person's share of the day was used up | `EngineEdgesTest.whoAsksAgainAndAgainIsAnsweredOnce` |

## Sharing and saving outside

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Something is shared after the app was ended | the chat ticked before was ticked again: it could go to the wrong person | `PagesEdgesTest.whatWasTickedForAnotherShareIsNotTickedAgain` |
| Shared to three, one takes nothing | the third got nothing, a second try doubled the first | `PagesEdgesTest.oneChatThatTakesNothingDoesNotStopTheOthers` |
| The shared text is longer than a message | cut without a word | `PagesEdgesTest.aSharedTextThatIsTooLongIsCutWithAWord` |
| A hidden chat in the list to share to | it is not there, also not by its name | `PagesEdgesTest.aHiddenChatIsNotOfferedForSharing` |
| A chat is saved outside and one file cannot be read | a broken file each time | `PagesEdgesTest.anUnreadableFileDoesNotStopTheExport` |
| There is no room where the chat is saved | half a file stayed | `PagesEdgesTest.anExportThatFindsNoRoomLeavesNoHalfFile` |

## The assistant

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| A chat is hidden after the assistant was asked about it | its name and words stood on the page of the assistant | `PagesEdgesTest.theAssistantForgetsAChatThatIsHidden` |
| A message in an answer is deleted for everybody | its words stayed readable | `PagesEdgesTest.aDeletedMessageDoesNotStayReadableUnderAnAnswer` |
| A long question is typed, then the lock or the settings | gone | `PagesEdgesTest.whatWasTypedForTheAssistantWaitsThroughTheLockAndTheSettings` |
| "Speak" where Android cannot listen | a button that only gave an error | `PagesEdgesTest.speakIsOnlyOfferedWhereTheRecogniserIs` |
| Half a model that is on no list any more | gigabytes nobody could see or remove | `PagesEdgesTest.aHalfModelThatIsOnNoListCanBeRemoved` |
| A question of signs alone | nothing found, and said | `PagesEdgesTest.aQuestionOfSignsAloneIsAnsweredWithNothingFound` |
| The phone fills up while a model comes | tried again, then said | `AssistantTest.aModelThatDoesNotFitAnyMoreSaysSo`; `AssistantTest.aFullPhoneSaysSoWhenAModelIsFetched` |
| Android takes very long to say whether it has a model of its own, or falls over | the short answers above the text field never came, and a question waited without end; now the short answers come at once and the search ends after six seconds | `AssistantTest.anAndroidThatDoesNotAnswerHoldsNothingUp` |
| Memory is asked back; the model is taken away in the middle of a sentence | it leaves; it waits | `AssistantTest.theModelLeavesTheMemory`; `AssistantTest.nobodyTakesTheModelAwayInTheMiddleOfASentence` |
| The site of the models is out of reach | said, tried again | `ModelListTest.aModelIsChosenAndFetched`; `AssistantTest.aBusyModelSiteIsTriedAgain` |
| Spoken twice into the same question; the page is left while it listens | the second part stands behind the first; the microphone stayed open until it was quiet | `MoreProofsTest.whatIsSpokenIsTypedAndGoesOn` |
| A voice message is written down, in another language, or nothing is understood | the words stand under it with the hint that they may be wrong, or it says that nothing was understood | `MoreProofsTest.aVoiceMessageIsWrittenDownUnderItsBubble` |

## Pictures, films, documents, search

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| The picture or document a page was opened on is deleted | an empty screen | `PagesEdgesTest.aPictureAndADocumentDeletedWhileTheyAreOpenCloseTheirPages`; `PagesEdgesTest.anotherPictureDeletedLeavesTheOneThatIsLookedAt` |
| A damaged picture | said | `PagesEdgesTest.aPictureThatIsNoPictureSaysSo` |
| A film with sound, a call, and the app is left meanwhile | it sounded from the background after the call | `ViewerLooksTest.aFilmGoesOnAfterAShortSoundOnlyWhileItIsLookedAt` |
| Where more than two hundred films were left | any was forgotten, not the oldest | `PagesEdgesTest.theOldestPlacesInFilmsAreForgottenFirst` |
| More files, links or calls than a list shows | they seemed not to exist | `PagesEdgesTest.longListsHaveMoreAndSaySo` |
| A search for _ or %; a photo just deleted here | every file was found; the photo still showed | `SharedEdgesTest.signsInAFilesNameAreLookedForAsTheyAre` |
| "… freed" counts files that are kept | a wrong number | `SharedEdgesTest.freedSpaceCountsOnlyWhatReallyWent` |
| A drawing is left on purpose, or covered by the lock | gone; there again | `PagesEdgesTest.aDrawingLeftOnPurposeIsGone` |
| Words drawn to another place on a picture; a part of it blurred | the other person gets exactly that, and nothing can be read under the blur; the blur was made of single dots of the picture, spots of black and white, and is the average now | `MoreProofsTest.wordsOnAPictureGoWithItWhereTheyWereDrawnTo`; `MoreProofsTest.whatWasBlurredCannotBeReadInThePictureThatGoes` |
| A video is played before it goes and the app is left | it stops | `MoreProofsTest.aVideoIsLookedAtBeforeItGoes` |
| One of the chosen files, or the only one, cannot be read any more | it is said, the others stay; there is a way out | `MoreProofsTest.aFileThatCannotBeReadIsLeftOutAndSaid` |
| A picture that is not on this phone yet is shared outside | it is fetched first | `MoreProofsTest.aPictureIsFetchedBeforeItIsShared` |

## Sounds, wallpapers, movement, the way back

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| The chosen sound is deleted from the phone | messages came silently | `PagesEdgesTest.aChosenSoundThatWasDeletedIsReplacedAndSaid`; `PagesEdgesTest.aSoundThatOnlyAndroidMayReadStays` |
| The loudness chosen in Android, and a new sound | it goes along | `SoundsTest.androidsOwnSettingsGoAlong` |
| A chat with its own wallpaper is erased; its photo is damaged | the photo stayed on the phone; plain ground | `PagesEdgesTest.aChatsWallpaperGoesWithItAndALostPhotoLeavesPlainGround` |
| "Lock at once", and a picture is chosen | the choice was lost every time | `PagesEdgesTest.choosingAPictureDoesNotLockTheApp` |
| Two quick touches on the arrow | two pages closed | `PagesEdgesTest.twoQuickTouchesOnTheArrowCloseOnePage` |
| Movement is switched off in Android while the app is open | the threads kept moving | `MovementTest.movementTurnedOffInAndroidStopsHereToo` |
| Two write in a group | the threads swapped their colours | `StrandLooksTest.everybodyKeepsTheirColourWhoeverGaveTheLastSign` |
| The typing sign still, with large text, from right to left | readable | `StrandLooksTest.stillLargeTextAndRightToLeft` |
| The phone is turned and has room for two pages now | every page was made anew: what was typed or chosen in it was gone | `MoreProofsTest.whatWasTypedStaysWhenThePhoneIsTurned` |

## Two phones of one person, a new account

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| One hides a chat, the other, offline, mutes or pins it later | the hidden chat was back on both | `LinkedEdgesTest.aChatHiddenOnOnePhoneIsNotBroughtBackByMutingItOnTheOther`; `LinkedEdgesTest.theLaterOfTwoChangesOfTheSameThingWins` |
| A chat in several folders | the folder was empty on the other phone | `LinkedEdgesTest.everyFolderOfAChatIsOnBothPhones`; `LinkedEdgesTest.anOlderAppThatKnowsOneFolderTakesNoneAway` |
| A star is set and taken away on two phones | they could stay different | `LinkedEdgesTest.aStarTakenAwayLaterStaysAwayWhateverComesFirst` |
| A contact, or I, get a new account | folders and reminders were lost | `LinkedEdgesTest.foldersAndRemindersFollowSomebodyToTheirNewAccount` |
| The old phone is put away while the new one still gets its photos and files | nothing said there that it was still needed | `MoveTest.aLinkedPhoneGetsThePhotosAndFilesInTheBackground`; `MoveTest.howFarTheNewPhoneIsStaysTrueOnTheOldOne` |
| Somebody writes, changes or reads something in the seconds in which a second phone is being linked | it was neither in the copied chats nor sent to the new phone: missing there for good; the first phone passes it on now, with its time | `MoveTest.whatHappensWhileAPhoneIsLetInIsThereToo` |
| Copying the chats to the new phone takes a while and messages arrive meanwhile | the new phone listened already, knew nobody yet and dropped them; it listens once its chats are there | `MoveTest.aNewPhoneListensOnlyOnceItsChatsAreThere` |
| A phone that was removed is linked again and still has chats the first one has not | rows with the same number took each other's place: messages could vanish and files stand twice | `MoveTest.aPhoneLinkedAgainKeepsWhatOnlyItHadAndDoublesNothing` |
| A phone is linked and loses its connection at once; the person stars and deletes there | it did not know the first phone yet and dropped the news without a word: the two phones stayed different for good | `MoveTest.whatIsChangedOnANewPhoneBeforeItKnowsTheOtherIsNotLost` |
| A planned message is cancelled or changed after a second phone was linked | the second phone had the plan too and sent the old words; with a photo it sent an empty message | `CopyEdgesTest.aPlannedMessageStaysWithThePhoneThatPlannedIt` |
| Copying the chats takes longer than the code is good for | nobody was found, and every further try ended the same way; the pairing stays open while the copy is made | `LinkingEdgesTest.aCopyMayTakeLongerThanTheCodeIsGoodFor`; edges.test.ts: a pairing box stays open while the old phone works on the copy |
| The copy is larger than one file may be at the service | refused at once; it goes in parts, and nothing of it stays behind | `LinkingEdgesTest.aCopyLargerThanOneFileMayBeGoesInParts` |
| The code was not used in time, or the first phone was let in too late | both phones waited, or blamed the network; each says what it was | `LinkingEdgesTest.aCodeWhoseTimeIsOverIsNamedAsThat` |
| The new phone has no network when the answer comes, and the app on the first one is ended | what happened in between was only in memory and lost; it is kept until the new phone has it | `LinkingEdgesTest.whatHappensBeforeASlowNewPhoneIsInReachesIt` |
| The new phone is full when its chats come | it began without them, and threw away messages of people it did not know | `EngineEdgesTest.aFullPhoneThatIsBeingLinkedGetsItsChatsLater` |
| Read receipts, typing, "online" and the like are off on the first phone | the new one began with everything on and told the contacts; it starts with the choices of the first | `CopyEdgesTest.aLinkedPhoneStartsWithThePrivacyChoicesOfTheOther` |
| Blocked on one phone, unblocked on the other | a contact became a stranger on both | `CopyEdgesTest.whoIsUnblockedOnAnotherPhoneIsAContactAgain` |
| A photo is deleted for everybody while a phone is unlinked, and that phone is linked again | the message was gone there, the photo stayed in its storage | `CopyEdgesTest.aPhotoDeletedForEverybodyGoesFromAPhoneThatIsLinkedAgain` |
| A file that had not come before a phone was unlinked | it is fetched after linking again | `CopyEdgesTest.aFileStillMissingIsFetchedAfterLinkingAgain` |
| Signed out of one account, whose chats are still here, and then another account | two people's chats became one; the app asks first and erases the old ones, or refuses | `EngineEdgesTest.aPhoneWithTheChatsOfOneAccountTakesNoOther`; `StartEdgesTest.theChatsOfAnotherAccountAreErasedBeforeANewOneBegins` |
| A Wi-Fi that wants a sign-in first (hotel, train), or one without internet | the line above the chats said only that the service cannot be reached; it names it now, with the way to Android's Wi-Fi page | `NetTest.theLineAboveTheChatsNamesWhatIsWrong` |
| Signed in to such a Wi-Fi | it is the same network as before, so nothing told the app to try again; it does at once now | `NetTest.afterSigningInItTriesAgainAtOnce` |
| Abroad, while roaming | photos loaded as at home; only voice messages do by themselves now, the rest on a touch or when the phone is home again | `NetTest.abroadIsKnown`; `OldFilesTest.abroadOnlyVoiceMessagesLoadByThemselves` |
| Every page with a field over the keyboard: smallest phone, large letters, a phone on its side | the assistant's field lay behind the keyboard on 320 x 568; the head folds away as far as the field needs it. On its side also the field that checks a recovery key | `TourTest.nothingIsLostOverTheKeyboardOnTheSmallestPhone`, `TourTest.nothingIsLostOverTheKeyboardWithLargeLetters`, `TourTest.nothingIsLostOverTheKeyboardOnAPhoneOnItsSide` |
| The page of an invitation on a low screen | "Send as a link" and "Copy" lay below the edge; they stay below the page now | `TourTest.anInvitationCanBeSentWithoutLookingForTheButton`, `TourTest.anInvitationCanBeSentWithTheLargestLetters`, `TourTest.anInvitationCanBeSentOnAPhoneOnItsSide` |
| The first page on a low phone | the thread ran through the letters of the name; it keeps above them | `OnboardingLooksTest.theThreadNeverRunsThroughTheName` |
| A long page on a phone with Android's own three buttons | the words that scrolled away stood between the buttons; there the colour of the page lies over them now. With the line for the finger nothing is covered | `PagesEdgesTest.nothingShowsBetweenAndroidsButtons` |
| The only chat is hidden | the last button of the empty page was cut off by the bar below, because the row "Hidden chats" stands over it; the page is lower by that row now | `PagesEdgesTest.theEmptyPageLeavesRoomForTheRowOfHiddenChats` |
| A code or a PIN on a low phone | the button "Continue" lay half or wholly below the edge, seen by nobody; the keys give way now until it is in sight | `LockTest.theButtonUnderTheKeysIsInSightOnASmallPhone` |
| The safety code on a small phone | the last digit of every fourth group slipped into the next line and was read out in the wrong place; now as many groups stand in a row as fit whole | `PagesEdgesTest.aSmallPhoneShowsTheWallpaperButtonAndWholeDigits`, `TourTest.everyPageOnASmallPhone` |
| Choosing a wallpaper on a low phone | the button to set it lay below the edge; the example above it is smaller there | `PagesEdgesTest.aSmallPhoneShowsTheWallpaperButtonAndWholeDigits` |
| The first page of the vault on a low phone | the button "Choose a PIN" lay below the edge; the knot above it is smaller there | `PagesEdgesTest.aSmallPhoneShowsTheWallpaperButtonAndWholeDigits` |
