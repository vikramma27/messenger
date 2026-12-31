# Edge cases: what a second reading of the whole app found

Two fresh readers went through the pages and the engine on 25 December 2026. Each fault was first brought about by a test, then repaired.

## On the pages, in calls and in notifications

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| The first start on the smallest phone, with the largest letters or lying down | on the last page "Start" lay below the edge, and nothing told that there was more; the action of each step now stays in sight and the words move under it | `OnboardingLooksTest.theActionIsInSightOnTheSmallestPhone`; `OnboardingLooksTest.theActionIsInSightWithTheLargestLetters`; `OnboardingLooksTest.theActionIsInSightLyingDown`; `OnboardingLooksTest.theActionIsInSightLyingDownWithTheLargestLetters` |
| Android 8.0: a screen reader is switched on or off in the very moment a window closes | Android's own window code ends the app (seen twice, on the virtual phone, whose test tool does that all the time; everything after it went on, and the visit counts it apart); repaired by Google in 8.1 | CANNOT: the fault is in Android's own code and happens before any code of the app; the app comes back with everything as it was |
| Leaving the app with the details, photos, lists or another page of a hidden chat open | the page stood there again for whoever took the phone; now every page of a hidden chat closes with the app, not only the chat | `KeptThingsTest.nothingOfAHiddenChatStaysOpenWhenTheAppIsLeft` |
| Coming back from the camera or a picker that a hidden chat opened | the page is still there | `KeptThingsTest.nothingOfAHiddenChatStaysOpenWhenTheAppIsLeft` |
| Another chat is chosen for something shared, then the lock closes | it went to the chat Android had proposed; now to the one the person chose | `KeptThingsTest.whoWasChosenInsteadIsStillChosenAfterTheLock` |
| A call is put on hold with the camera or the screen on | the others still saw the picture; now nothing is filmed on hold, and it comes back afterwards | `CallTest.onHoldNobodyIsFilmedAndThePictureComesBack` |
| Somebody is added to a call while the app looks who still rings | the watch could stop for good | `CallTest.theWatchOverACallSurvivesSomebodyAdded` |
| The app lock is switched off while hidden chats exist, on a phone without a lock | the code went too, and the hidden chats lay open; now the code stays, and it is said | `LockTest.theCodeStaysForHiddenChats` |
| "Insert in chat" opened from a message, with words in the field | nothing happened; now the words go behind those in the field | `KeptThingsTest.wordsOfTheAssistantGoBehindWhatIsWritten` |
| The lock or another app comes while the recovery key is being written down | another key stood there afterwards, the one on paper opened nothing | `KeptThingsTest.aNewRecoveryKeyStaysTheSameThroughTheLock` |
| Somebody is rung again in a group call | they rang only as long as the first one had left | `CallTest.whoIsRungAgainKeepsTheirWholeTime` |
| "Call again" after a call to a large group | the page only closed; now it asks whom to ring | `CallLooksTest.callAgainInALargeGroupAsksWhomToRing` |
| The app lock closes over a game table in a call | the call page opened over the lock and the invitation to the table was withdrawn | `CallLooksTest.theLockOverATableChangesNothingAtIt` |
| Work ends after the person already went back | a second page closed | `KeptThingsTest.workThatEndsLateClosesOnlyItsOwnPage` |
| A reaction is taken back, a status is seen, a request is answered, a planned message is thrown away, a missed call is called back | the notification stayed; now it goes with its reason | `NotifyLevelsTest.aNotificationGoesWithItsReason` |
| Somebody reacts to a message of this person | the note showed the whole own message to whoever looked at the phone; now it says only "Reacted ... to your message", in a group with the name | `NotifyLevelsTest.aReactionNeverShowsTheOwnMessage` |
| Messages and reactions of one person | the reaction was a second note beside the messages; now both are one note, in the order in which they came | `NotifyLevelsTest.oneNoteForOnePerson` |
| A reaction in that note is taken back or changed, the messages beside it are deleted, or the app was ended meanwhile | the line goes or changes; the reactions stand on by themselves; what stands there is not lost; what was read once does not come again | `NotifyLevelsTest.oneNoteForOnePerson` |
| Several messages in a row | each one rang and came down by itself; now the first one rings, those of the next five seconds join its note, and after that the chat may ring again | `NotifyLevelsTest.messagesInARowRingOnce` |
| A reaction on a very narrow phone, or from somebody with a long name | the sentence was cut in the middle, or the name took its place; now it says "Reacted ..." where all of it does not fit | `WovenTest.aReactionIsShortOnASmallPhone` |
| Messages are deleted for oneself while their note stands | they stayed in it for as long as the deletion could be taken back; now they leave at once | `NotifyLevelsTest.oneNoteForOnePerson` |
| A group, a contact, a list or a reminder half filled in when the lock closes | the words were gone | `KeptThingsTest.wordsOnEveryPageWaitThroughTheLock` |
| The caller gives up while a message for them is being written | the words were gone; now they wait in the chat | `CallLooksTest.wordsForTheCallerWaitInTheChatWhenTheRingingEnds` |
| A status video starts while music plays | both sounded at once | `KeptThingsTest.aStatusVideoTakesTheSoundAndGivesItBack` |
| A notification on the locked screen that is not a message | it was called "New message"; now it says what it is | `NotifyLevelsTest.aNotificationGoesWithItsReason` |
| The page of the app lock and what notifications show | a switch that knew two of three levels; now the level itself, and the way to it | `KeptThingsTest.theLockPageSaysWhatNotificationsShow` |
| The earpiece was chosen and headphones come and go | the loudspeaker came back by itself | `CallTest.theWayOfTheSoundThatWasChosenStays` |
| The app ended during a call with somebody whose chat is hidden | the call stood there as going on for ever | `CallTest.aCallCutOffInAHiddenChatIsClosedToo` |
| Resigning a game of two | "the others play on"; now "the other player wins" | `KeptThingsTest.resigningSaysWhatItMeansForThoseWhoStay` |
| Choosing a point on the map for an event | the button said "Send this point" | `KeptThingsTest.theMapSaysWhatThePointIsFor` |
| Coming back to the list with a filter chosen | it had fallen back to "All" | `KeptThingsTest.chosenFiltersAreThereAfterComingBack` |
| The vault is hidden | the settings still led to it | `KeptThingsTest.aHiddenVaultIsNotListed` |
| A reminder that belongs to no chat is touched | nothing happened; now its words can be changed | `KeptThingsTest.theWordsOfAReminderCanBeChanged` |
| "Take out what is done" by mistake in a shared list | gone for everybody at once; now it can be undone | `KeptThingsTest.whatWasTakenOutOfAListComesBackWithUndo` |

## The scenes on the quiet pages (games, assistant, a short list of chats)

| Case | What happens | Closed by |
|---|---|---|
| A game is touched while its cloth still unrolls | it opens at once, nobody waits for the show | `ScenesTest.aGameOpensWhileItsClothStillUnrolls` |
| The person wants no movement | everything hangs in its place at once and nothing changes afterwards | `ScenesTest.whoWantsNoMovementSeesTheGamesAtOnce` |
| The page of games is opened again | the cord is not drawn a second time, the cloths stir once | `ScenesTest.theGamesUnrollFromTheirCord` |
| Small phone, tablet, letters twice as large | all four games can be read and touched | `ScenesTest.theGamesOnASmallPhone`, `ScenesTest.theGamesOnATablet`, `ScenesTest.theGamesInLargeText` |
| The assistant has few or no chats to take colours from | it borrows some, so that there is always more than one thread | `ScenesTest.theAssistantOnASmallPhone` |
| An answer is there, or somebody types | the drawing makes room for the words | `ScenesTest.theThreadsOfTheChatsRunThroughTheEye` |
| One, two, three chats, then more | the threads below them run on to the pencil; with a longer list there is no room and nothing is drawn | `ScenesTest.theThreadsOfAFewChatsRunOnToThePencil` |

## The finger on a message

| Case | What happens | Closed by |
|---|---|---|
| Pulled to the right or to the left, an own message or one of somebody else | the same everywhere: right answers, left sends on; before, each message moved one way only and both meant "answer" | `ChatRowsEdgesTest.aSwipeToTheRightAnswersAndToTheLeftSendsOn` |
| Let go half-way | it goes back and nothing happens | `ChatRowsEdgesTest.aSwipeToTheRightAnswersAndToTheLeftSendsOn` |
| Let go in the very moment of the last movement | the message stayed pushed aside, and the next pull on it did nothing; now it always slides back to its place | `ChatRowsEdgesTest.aSwipeToTheRightAnswersAndToTheLeftSendsOn` |
| Switched off in the settings, or messages are being picked, or the message is deleted, or nothing can be written in this chat | it does not move; in a closed chat it can still be sent on | `ChatRowsEdgesTest.whatCannotBeAnsweredOrSentOnDoesNotMove` |
| Held | the menu has everything that fits the message, for an own one also Edit and Details | `ChatRowsEdgesTest.theLongPressOffersEverythingThatFits` |

## Found while testing it all once more

| Case | What happens | Closed by |
|---|---|---|
| The app lock closes while somebody types in a sheet (a name for a contact, a new list, a folder, the name of a note, a reminder) | the sheet came back empty or not at all; now every sheet with words comes back with them | `KeptThingsTest.wordsOnEveryPageWaitThroughTheLock` |
| The app lock is switched on again with a code set long ago | it took the old code without asking, and who had forgotten it was locked out for good; now it asks for the code first | `LockTest.theCodeStaysForHiddenChats` |
| A status, a request or an unsent message arrives while the app is just looking which notifications have lost their reason | the new notification could go in the moment it was shown; now the app looks a second time before it takes one away | `NotifyLevelsTest.aListFromAMomentAgoTakesNothingAway` |
| A call or a big title on Android 8 | the wide letters stood apart, "L o cal User"; now that Android gets the letters of normal width | the step e2e:call on Android 8, its picture looked at |
| Largest text on a narrow phone, in a call | "Speaker" was broken in the middle of the word; the letters under a button become smaller until each word stands whole | `CallLooksTest.everyButtonAndItsNameAreWholeWithTheLargestText` |
| A game was taken out of the app, or a new one comes in | the page with the scores went on speaking of five games; now it counts them | `DuelLooksTest.theScoresKnowHowManyGamesThereAre` |
| A jump to an old message within seconds of sending one, or to one of the last few | the page could slide back to the newest message; now only something that has just come moves it | `ChatRowsEdgesTest.aJumpRightAfterAnOwnMessageStaysWhereItLeads` |
| A call was missed, nothing else is unread, and the caller takes a message back or changes one | the sign of the missed call vanished with it; now it stands until the chat was seen | `OutsideEdgesTest.aMissedCallStandsUntilTheChatWasSeen` |
| A chat is hidden while its missed call stands outside | the sign stays and says "Missed call", without the name | `OutsideEdgesTest.aMissedCallStandsUntilTheChatWasSeen` |
| A chat in which nothing is new is opened while a missed call or a reaction of it stands outside | the sign stayed; now it goes, as after reading | `OutsideEdgesTest.aMissedCallStandsUntilTheChatWasSeen` |
| A sheet or a question holds more than the screen shows: a small phone, the largest text, many people who ask to join | the last button lay below the edge and could not be reached; now what does not fit scrolls | `PagesEdgesTest.theLastButtonOfALongSheetIsReached` |
| The app says something while a sheet is open: "Copied" on the page of a group's link, or that something did not work | the words stood at the bottom of the page, behind the sheet, and nobody saw them; now the sheet shows them as well | `PagesEdgesTest.whatIsSaidWhileASheetIsOpenIsSeen` |

## Found by reading, in the second review of the features

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Several files are put into the vault and one of them cannot be read | the rest stayed outside, nothing said which, and a second try doubled the first ones; now each goes for itself and the number that failed is said | `ProofsVaultTest.oneFileThatCannotBeReadDoesNotStopTheOthers` |
| A picture of the vault's own camera cannot be put in | it held up every later one and doubled the earlier ones at each opening | `ProofsVaultTest.whatWaitsForTheVaultGoesInOnce` |
| A note in the vault cannot be saved, the phone is full | the app ended, or the page closed without the note; now it is said, and going back asks first | `ProofsVaultTest.aNoteThatCannotBeSavedIsSaidAndStays` |
| A file breaks off inside the vault | it was called a missing connection, and the vault has none | `ProofsVaultTest.aReadableCopyThatFailsHalfWayIsRemoved` |
| The app's own code is typed on a full phone | the app ended at every try and nobody could open it; now it says that the phone is full | `LockTest.aFullPhoneIsSaidAtTheLock` |
| A chat is deleted on one phone of a person with two | the other phone only emptied it; its row, lists and reminders stayed | `LinkedEdgesTest.aChatDeletedOnOnePhoneIsDeletedOnTheOther` |
| A group is emptied on one phone while the person is still in it | the group stays on both | `LinkedEdgesTest.aGroupIsNeverTakenOffTheOtherPhoneWhileOneIsInIt` |
| A place, a poll, a card, a date or an invitation to a game that nobody fetched in thirty days | it stayed "sent" for ever; now it says "Not sent" as words do | `TalkTest.notDeliveredInThirtyDays` |
| Somebody moves far over the map without changing the zoom | every square was kept until memory ended; now only those around | `PlaceEdgesTest.aMapKeepsOnlyWhatLiesAround` |
| The map cannot be reached | it stayed grey without a word and never came by itself | `PlaceEdgesTest.aMapThatCannotBeReachedSaysSoAndComesLater` |
| The copy to Google Drive waits for Wi-Fi, then mobile data is allowed | the new job stood behind the one that still waited for Wi-Fi | `CloudPageTest.oneJobWaitsForWifiAndNoneOnceMobileDataIsAllowed` |
| The phone's clock was years ahead at the last backup and is right again | no warning for years, the last backup lay in the future | `BackupsTest.whatCountsAsStopped` |
| The app was stopped by force, or reminders came with a backup | their alarms were not set until something was changed; now they are set as soon as the app runs | `StartEdgesTest.aReminderHasItsAlarmAgainWhenTheAppStarts`; on a phone `proofs:alarm` |
| The heart under a status is touched twice while the phone is busy: the first is sent, but the page has not looked again | a second heart went to the other person, and "Take back" took only one of them back; now a touch does what the button said, held against what is stored | `StatusEdgesTest.aTapBeforeThePageHasLookedAgainGivesNoSecondHeart` |
| The row of reactions of a status is open while its owner deletes this part, and the next one takes its place | the reaction belongs to the part in sight; feared after reading the code, but it was right already (the test is green without the change, too) | `StatusEdgesTest.aReactionGoesToThePartInSightAndNotToTheOneThatWasThere` |
| "Send" is touched twice as a habit: a place, a drawing, a card, an event, a new group | the page slid away for a quarter of a second and still took touches, while the work was done already: the same went twice; now a page on its way out takes no touches | `ChatEdgesAppTest.aDoubleTapOnSendMakesOneEvent` |
| Two touches on "Send" of a card, an event or a poll before the page is drawn again | nothing held the second one back; now each goes once, the button shows that it works, and after it was sent it stays shut until the page is gone | `ChatEdgesAppTest.twoTouchesOnSendMakeOneCard` |
| The same on "Create" of a group, "Set the reminder", "Connect" and "Ask to join" | two groups, two reminders, and the page behind was closed too; now one of each | `ChatEdgesAppTest.twoTouchesOnCreateMakeOneGroup`; `ChatEdgesAppTest.twoTouchesOnSetTheReminderMakeOneAndGoBackOnce` |
| Somebody was called back to a table, and the game ends before they come | "The others are waiting for you" stayed up to an hour | `TableEdgesTest.aCallBackGoesWhenTheGameIsOver` |
| An answer from a notification cannot be kept, the phone is full | it said "You can no longer write in this chat"; now it says that the phone is full | `SafetyAppTest.aMessageIsAnsweredFromTheNotification` |
| A video call waits during another call, and Android was never asked for the camera | "End and answer" connected without a picture and without a word; now the page says so and leads to the settings | `CallTest.aWaitingVideoCallWithoutTheCameraSaysSo` |
| Somebody looks into the service's storage while a message waits there | neither words nor file names nor the names of people are in it | `SafetyTest.theServiceHoldsNothingReadable` |
| The page of a link is slow to give its picture, and the next message is written meanwhile | the words were seen by nobody for up to eight seconds and longer, and the second message went out before the first; now they wait four seconds at most, go without the picture, and in their order | `ChatRowsEdgesTest.aSlowPageNeitherKeepsWordsBackNorMixesThemUp` |
| An answer to a status cannot go, because they are no longer connected or the phone is full | the words were gone; now they stand in the field again | `StatusEdgesTest.anAnswerThatCannotGoKeepsItsWords` |
| The connection breaks while a phone gives the service its new weekly keys, above all after more than a month without one | the phone took them for given and tried again a week later, and threw away the old ones, which the service still gave to others: a first message written with those could not be opened and had to be asked for again; now the same keys are offered until the service has them, and the old ones stay a month longer | `EngineEdgesTest.newKeysAreOfferedUntilTheServiceHasThemAndOldOnesStayAMonth` |
| Somebody is added to a group, or asks to come in with its link | the sleeping phone was woken and said nothing: who was added heard of the group with its first message, and who asked waited until an admin happened to open it; now both count and are told like a message, and read on one phone they are read on the other | `LinkedEdgesTest.beingAddedToAGroupIsReadOnBothPhonesAtOnce`, `NotifyLevelsTest.beingAddedAndAskingToJoinAreTold`, `JoinTest.anAdminLetsInWhoAskedWithTheLink` |
| An event is called off, or moved to another time or place | only its card changed, somewhere above: a sleeping phone was not woken, nobody was told, and somebody could set out for a dinner that was off; now a line at the foot of the chat says it, counts like a message and is told like one | `TalkTest.anEventThatMovesOrIsCalledOffIsNews`, `NotifyLevelsTest.anEventThatIsCalledOffIsTold` |
| A changed app sends words without end, or somebody pastes a long text full of bold words | the whole text was searched for addresses once for every bold word while the chat was being drawn: it stood still, at every opening again; now it is searched once, and what comes in is cut to what a message holds | `WordsTest.aLongTextFullOfBoldWordsIsDrawnAtOnce`, `EngineEdgesTest.wordsWithoutEndAreCutToWhatAMessageHolds` |

## A critic's look at every page

| Case | What happens | Closed by |
|---|---|---|
| A question is sent to the assistant while the keyboard is up, on a phone of ordinary size | the head of the page left 60 dp: the question was cut and the answer out of sight, and the room of the bar was taken off twice; now the head folds away during a talk, the keyboard goes, and the answer is seen at once | `PagesEdgesTest.theAnswerIsSeenAtOnceAlsoOverTheKeyboard` |
| The assistant's answer grows below the edge; somebody scrolls up meanwhile | the list follows the answer; it stops following as soon as the person scrolls up, and follows again from the end | `PagesEdgesTest.theListFollowsAGrowingAnswerUntilThePersonScrollsUp` |
| A page with nothing on it | every one showed the same loop; now the thread becomes what belongs there: photo frames, a telephone cord, a star, a clock, knots of a list, a lock | `BareLooksTest.everyEmptyPageHasAFigureOfItsOwn`, `QuietPagesTest.theEmptyPagesShowWhatBelongsThere`, `QuietPagesTest.theEmptyPlacesOfTheBar` |
| An empty page beside the list of chats, on a tablet | its thread began 12 dp to the left and lay over the list; now it ends at its own edge | `BareLooksTest.aFigureStaysInsideItsPage` |
| A button that cannot be used yet | a grey block with pale words that looked broken; now a quiet place with words that can be read | `BareLooksTest.aButtonThatWaitsCanBeRead` |
| A title beside a button, or one that is long | "Temporary gro…"; now the letters get smaller before a word is cut | `BareLooksTest.aTitleIsReadToItsEnd` |
| The person wants no movement, and something is loading | the signs of waiting stood still, but their clocks ran on behind them; now nothing runs | `BareLooksTest.signsOfWaitingStandStillWithoutMovement` |
| The start of the app in daylight | the clock and the battery were dark on dark cloth; now they are light there and dark again on the paper of the list | `QuietPagesTest.theClockCanBeReadOnTheClothOfTheStart` |
| "Tie the knot with your PIN" on a phone of 832 dp | there was no knot for want of room; now it stands in the row of the cross, and the line at the foot is still seen without scrolling | `BareLooksTest.theKnotOfThePinHasItsPlaceOnASmallPhone` |
| A list read by somebody who does not see the screen | a line did not say whether it was done; now it says "Done" or "To do", and shows it with a sign as well as a colour | `BareLooksTest.theLinesOfAListAreKnotsThatAreTied`, `QuietPagesTest.aListIsAThreadWithKnots` |
| Reminders for several days, and one that was missed | bare rows with two signs without words; now day by day on the thread of what is to come, the missed one first, with "Done" and "Another time" in words | `QuietPagesTest.remindersHangOnTheThreadOfWhatIsToCome` |
| A long word in a status, seen on its small paper | it was broken in two, "mornin / g"; now the letters get smaller until the longest word has room | `StatusLooksTest.noWordOfAStatusIsBrokenInTwo` |
| Somebody's invitation is opened | two people, two threads with their ends apart; they are tied when the answer is yes | `BareLooksTest.twoThreadsAreTiedWhenYouSayYes`, `StartEdgesTest` |
| One's own page and the settings | the same person looked different on each; now the same cloth, name, handle and thread | `QuietPagesTest.oneselfAndTheSettings` |
| A row that cannot be used yet, such as "Large files" while nothing is stored | its words were too pale to read; now they step back and stay readable | `BareLooksTest.aButtonThatWaitsCanBeRead`, `QuietPagesTest.oneselfAndTheSettings` |
| One device, several, or five | they hang on one thread, a dashed end shows how many more can be linked; with five there is none | `QuietPagesTest.oneselfAndTheSettings` |
| Large letters in "Photos and files" | "Voice" was three dots and "Links" was outside the screen, out of reach; now the row can be pushed | `QuietPagesTest.largeLettersBreakNothing` |
| Large letters on the assistant's page | "Transl / ate a text"; now the tasks stand one below the other | `QuietPagesTest.largeLettersBreakNothing` |
| Large letters in the bar at the foot | "Assistan"; now the names there end at a size at which the longest one fits | `QuietPagesTest.largeLettersBreakNothing` |
| A colour is chosen in Shades on a narrow phone, or the boards are used with large letters | "Ma…", "Draw a …", "Giv…"; now the letters get smaller until the word on a button is whole | `BoardLooksTest.narrow`, `BoardLooksTest.largeText` |
| The clock runs while the line above the buttons has two lines of words | its thread lay over the first line; now it runs in the gap above | `BoardLooksTest.clockTablet`, its picture looked at |
| "Make your mark" on a phone: the handle beside the tag | it was drawn at a quarter of its strength, pale blue on blue; now it is as strong as the name | `BareLooksTest.theHandleOnTheClothCanBeRead` |
| The keyboard is up on a page with a field at its bottom, or with fields in a long page | on the assistant a strip as high as the bar lay empty between the field and the keyboard; now every page with a field is held against the keyboard: the field in sight, nothing empty below it | `TourTest.nothingIsLostOverTheKeyboard`; with the real keyboard on the virtual phone, which measures its upper edge: `keyboard:talks`, `keyboard:pages`, `keyboard:sheets` |
| A field in the middle of a long page (Profile, New event) moves up for the keyboard | its frame stood right on the keyboard; now a little of the page is seen between the two | `TourTest.aFieldInALongPageKeepsSomeAirOverTheKeyboard` |
| The chat over the table of a game, with the keyboard up | under the line for writing lay a white strip of the sheet before the keyboard began; now the page reaches down to it | `keyboard:talks` (the colours between the field and the keyboard are read from the real picture) |
| A call goes on and the person looks at another page of the app | below the green line of the call the page left the room of the clock free a second time, and the clock stood dark on dark green (at night white on light green); now the page begins right below the line and the clock can be read | `PagesEdgesTest.aPageBeginsRightBelowTheLineOfACall` |
| Text at twice the size: a notice with a button beside it, and the row under a new status | the words of the notice broke in the middle, "All contacts" was cut; now the button stands below | `TourTest.everyPageWithLargeText` (it looks for words broken in the middle and names of buttons that are cut) |
| The small signs of the games on the Play page, on an invitation, in the score of two people, at every size | the three cards of Shades were seen through each other and their lines tangled in the middle; now the front card covers the ones behind, and every sign keeps to its own square and stands in its middle, so none is cut or touches the name | `SignLooksTest.theCardsOfShadesCoverEachOther`, `SignLooksTest.everySignKeepsToItsSquareAndStandsInTheMiddle` |
| Somebody who drew a sign of their own invites | the sheet and the chat list showed another sign in another colour until their phone answered; now the invitation carries the sign in short, and an older app's link still works | `PartsTest.anInvitationShowsTheInvitersOwnSign`; `PeopleEdgesTest.whoInvitedIsShownWithTheirSignBeforeTheyAnswer`; `BareLooksTest.whoInvitesIsMetWithTheirOwnSign` |
| A new PIN for the vault on a phone of 780 dp | the last line, "Hidden from recent apps", was cut off by the edge; the knot gives way now | `BareLooksTest.theLastLineUnderANewPinIsWhole` |
| Android does not show the notifications, or a sound was changed there | the notice ran from edge to edge over cards with a margin; now it has their margin | `QuietPagesTest.aNoticeHasTheMarginOfTheCards` |
| Names of the others beside the words in Hushword, with large letters | "Con...", "Foun..."; now the letters get smaller until the name is whole | `BoardLooksTest.largeText` |
| The line above the buttons of a board has two lines, with large letters | the second one was cut to three dots, and a higher room alone did not help: small letters kept the height of large lines; now the lines come closer with the letters | `BoardLooksTest.largeText`, which reads the sentence |
| A video call goes on, the others have no camera on, and one opens another page | Android's small window lay over the camera and the send key of the field, only to say what the line at the top says; now it is there only with a picture of somebody | `CallWordsTest.onlyAPictureOfSomebodyFloatsOverOtherPages` |
| A video call in which only this phone's camera is on | one's own face filled the page, with the sign of the other person on it; now the page is theirs and one's own picture the small one | `CallWordsTest.whoHasNoCameraOnIsStillWhoIsCalled` |
| Four people in a video call, with the buttons shown | the names of the lower two lay under the buttons; now they stand above them and go down with them | `CallWordsTest.theLowestNamesStandAboveTheButtons` |
| Double text in a video call | one's own picture began under the name and the time; now it hangs below them | `CallWordsTest.ownPictureHangsBelowTheNameWithLargeText` |
| A call ends | a face on empty paper; now its cord lets go and falls to both sides | `CallWordsTest.theEndOfACallIsSeen` |
| Note to self, before the first note | the words spoke of "the cloth above", but there was none; now its bare threads wait there | `NotesPageTest.anEmptyPlaceSaysWhatItIsFor` |
| Note to self on a narrow phone or with large text | "45 notes · only on y…" under the title; now the line gets smaller until it is whole | `NotesPageTest.withDoubleText` |
| Backup with a Google account: the drawing and the heading | the second cloth stuck out of its cloud and hung higher than the first, the heading stood 16 dp to the right of its words; now both are even | `CloudPageTest.aFewTouchesAndEverythingLiesInTheOwnDrive` |
| A table with free seats | the same row "Open seat" stood there up to five times and pushed the rules off the page; now one row counts them and shows the outline of each sign that is still free | `GamesTest.aFriendJoinsAndTheTableSurvivesABreak` |
| A photo, a file, a recording, a place, a poll, an event, a card and a call in one chat | seven widths from 262 to 309 dp under each other, and an empty line below for the time; now one width, and the time in the last line at the edge of every card | `EvenTest.everyCardOfAChatEndsAtOneEdge` |
| The same with double text, on the narrowest phone, in the dark | where the time has no room beside the last line it stands below it, at the same edge | `EvenTest.alsoWithDoubleText`, `EvenTest.alsoOnTheNarrowestPhone`, `EvenTest.alsoInTheDark` |
| An answer whose words are longer than what they answer | the box of the quote ended in the middle of the card; now it goes from edge to edge | `EvenTest.everyCardOfAChatEndsAtOneEdge` |
| The card of a game in a chat: asked, full, finished, from a table this phone does not know | the drawing and the button stood 5 dp from the edge, the time 12, and it was half as wide as its neighbours; now the margin and the width of every card | `EvenTest.theCardOfAGameHasTheMarginOfEveryCard`, `EvenTest.theCardOfAGameInTheDark`, `EvenTest.theCardOfAGameWithDoubleTextOnTheNarrowestPhone` |
| A poll and an event with double text | the time was cut in the poll and not there at all in the event; now it goes below when there is no room beside | `EvenTest.alsoWithDoubleText` |
| A sheet that is opened from a row in a card | it took over the margin of the card, 4 dp beside its own heading | `EvenTest.headingsStandInLineWithWhatTheyAreOver` |
| Larger letters chosen in the app itself, then a menu, a question or a sheet | the pages grew, but every window of its own kept the size of the phone; now the chosen size counts everywhere, and large words grow less than small ones there too, as on the pages | `EvenTest.theChosenLettersAreAlsoInMenusQuestionsAndSheets` |
| The line above the chats that says what is wrong, with a long key beside it, on 320 dp and with double text | the sentence had a strip a few letters wide; now the key goes below the words when they have no room beside each other | `NetTest.theLineHasRoomOnTheNarrowestPhone`, `NetTest.theLineHasRoomWithDoubleText`, `NetTest.theLineHasRoomWithDoubleTextOnAUsualPhone` |
| The first game on the Play page: on a phone of 360 dp, beside the list on a tablet, and with somewhat larger letters | the number of people was cut by the hem of the cloth; now the cloth is asked how wide it is, the picture gives the words room, and the cloth grows before a word is lost | `ScenesTest.theFirstClothOnAUsualSmallPhone`, `ScenesTest.theGamesOnATablet`, `ScenesTest.theFirstClothWithSomewhatLargerLetters` |
| Beadfall asks before a risky drop, with large text | the sentence and both buttons ended in dots; now shorter words that fit | `BoardLooksTest.largeText` |
| "Note to self" without a single note | the bare threads changed their tone at three quarters of the width, as if a cloth ended there; now they are the same from edge to edge | `NotesPageTest.anEmptyPlaceSaysWhatItIsFor` |
| The line at the bottom that says what was done | it was 4 dp wider than the cards above it, and its words began 4 dp beside theirs | `CloudPageTest.withDoubleText` |
| A short chat list with the row "Bring somebody in" | its words began 16 dp to the left of the names above | `EvenTest.whatBringsSomebodyInStandsInLineWithTheNames` |
| Headings on the pages of a new group and in the sheet of the lock | 4 dp beside the fields and answers they stand over | `EvenTest.headingsStandInLineWithWhatTheyAreOver` |
| A long explanation beside a switch (maps, link previews) | eight lines of three words; now it goes below, over the whole card | `EvenTest.aLongExplanationIsNotSqueezedBesideItsSwitch` |
| Older and newer find in a chat; sharing a contact | one arrow had a stem, the other had none; the page of the contact was two rows on empty paper | `EvenTest.pairsArePairs` |
| The recovery key | its two rows of three groups did not stand under each other; now they are columns, with the spool of the backup above | `KeptThingsTest.aNewRecoveryKeyStaysTheSameThroughTheLock` |
| A search that finds a chat, a message and a file | messages were two lines of words without a face, 24 dp beside the names above; now faces, pictures and names stand in the columns of the chat list | `EvenTest.whatIsFoundStandsInTheSameColumns` |
| Who has read a message | names on empty paper; now each with the face | `EvenTest.whatIsFoundStandsInTheSameColumns` |
| A call on hold | the page said it three times; now the short word at the name, and the reason once, beside the way back | `ProofsCallTest.theCallSaysHowGoodTheConnectionIs` |
| A big button on a tablet | it went over the whole pane like a bar; now it is never wider than 480 dp, and on the pages for a backup the words, the cards and the button are one column with one left edge | `EvenTest.aBigButtonKeepsItsSizeOnATablet` |
| A big button under a card that is wider than the button, on a tablet | it stood at the left edge; now in the middle of its place | `DuelLooksTest.theBigButtonStandsInTheMiddleUnderItsCard` |
| "Play again" in the scores with one person | its words began 10 dp beside the words above them; now in line | `DuelLooksTest.playAgainStandsInLineWithTheWordsOfItsCard` |
| The end of a game between two people on the smallest phone | the two cards of the result left only a strip of the finished quilt; on a low stage they take a small form, and the points stand in the card | `HemlineTest.onTheSmallestPhoneTheQuiltIsFree`, `HemlineTest.onALowPhoneWithBarsTheQuiltIsFree` |
| The end of Beadfall and Homeward on a phone of 360 x 640 or 360 x 720 dp with Android's bars | the two cards of the result lay on the finished board, in Beadfall on the four that won; the cards take their small form there too, and the board becomes smaller and lies whole between them | `BoardLooksTest.theFinishedBoardIsFreeOnALowPhone`, `BoardLooksTest.theFinishedBoardIsFreeOnAPhoneOfMiddleHeight`, `BoardLooksTest.whichStagesAreLow` |
| The end of Rosewood on a small phone | the cards lay on the board, and the sentence on the banner ended in dots; the board lies whole between the cards, the sentence is shorter and whole | `RosewoodTest.onASmallPhoneTheFinishedBoardIsFree` |
| The Play page beside an open page on a tablet | the cords ended as stubs in the bar at the left, across its line; the list ends at its own edge | `ScenesTest.theGamesOnATablet` |
| A menu with large letters | two entries of two lines stood together like one; each keeps a distance to the next, and the menu on the Status page looks and grows like the others | `EvenTest.theChosenLettersAreAlsoInMenusQuestionsAndSheets` |
| The vault before its first PIN, beside a list on a tablet | the button floated in the middle under words that begin at the left; words and button are one column | `EvenTest.aBigButtonKeepsItsSizeOnATablet` |
| A long call in the list of calls, on 360 and 320 dp and with double text | the length at the end of the line was cut; the line is a little smaller there, or has two lines | `EvenTest.theLengthOfACallIsWholeOnANarrowPhone`, `EvenTest.theLengthOfACallIsWholeOnTheNarrowestPhone`, `EvenTest.theLengthOfACallIsWholeWithDoubleText` |
| Scanning an invitation or a second phone at the start, on a small phone, lying down and with double text | the button "Use the camera" was pushed out of its field, nobody could allow the camera there, and the reason was cut; the button has its place first, the words take the rest, the field grows with large text | `OnboardingLooksTest.theCameraCanBeAskedOnTheSmallestPhone`, `OnboardingLooksTest.theCameraCanBeAskedOnALowPhone`, `OnboardingLooksTest.theCameraCanBeAskedWithDoubleText`, `OnboardingLooksTest.theCameraCanBeAskedLyingDown` |
| The eight colours on 320 dp | the dots lay on each other; they are smaller where they have less room | `OnboardingLooksTest.theColoursDoNotTouch` |
| The line above the board beside a button: "The app plays for you. Touch the table to go on yourself." | it ended in dots after half of the sentence; it takes a second line before a word is lost | `GamesTest.theTableWaitsUntilSomebodyIsBack`; the line of a table that waited a day is read in the test with the picture game-waited |
| The end of a game on an upright screen | the upper half of the seats and of "Talk while you play" looked out above the banner; they step back like the keys, the faces of a call stay | `BoardLooksTest.theFinishedBoardIsFreeOnALowPhone`, `BoardLooksTest.theFinishedBoardIsFreeOnAPhoneOfMiddleHeight` |
| The chat list as the start shows it, on 320 dp | "Folder" was only dots; the row runs off the edge as on the real page | `OnboardingLooksTest.theCameraCanBeAskedOnTheSmallestPhone` |
| The card of a status whose film has no small picture | the play arrow lay on a second sign; only one is drawn | `StatusLooksTest.everythingAt412Day` draws it, looked at in the picture 412-all-day |
| Seven games in the row of scores, on a phone 360 dp wide | they broke into four and three with a hole at the end; now they stand in one row, and on the narrowest phone the shorter line stands in the middle | `DuelLooksTest.sevenGamesStandEvenly` |
| The page of scores with somebody one has played only some games with | each game that was never played took a card as tall as a played one, and buried the scores; now one list of invitations below them | `DuelLooksTest.sevenGamesStandEvenly` |
| Seven games over a call, on a small phone, with double text, in the dark | another order than on the Play page; now the same, and the last one can be reached | `CallLooksTest.gamesOverACall`, `CallLooksTest.gamesOverACallOnASmallPhone` |
| Double text on a phone of 320 dp: the five names in the bar | the last one touched the edge of the screen; all five have one size now, measured from the longest word, with air on both sides | `EvenTest.theNamesInTheBarKeepAirToTheEdge` |
| Somebody calls while the app is open | Android's own sign came down over the page of the call and hid the name; now it stands quietly in the list while the page is seen, and is loud again when the page is left | `OutsideEdgesTest.theSignOfACallDoesNotLieOverItsPage` |
| The very first page on a small phone | "Invite someone" lay under the bar of places; now the drawing gives way | `QuietPagesTest.theFirstStepIsSeenOnTheSmallestPhone`, `QuietPagesTest.theFirstStepIsSeenOnALowPhone` |
| The page of a person, with double text on a narrow phone | "Play" stood alone in a second row; now all ways stand in one row and one size | `EvenTest.theWaysToAPersonStandInOneRowWithDoubleText` |
| The end of Beadfall, Homeward and Rosewood on a tablet or a phone on its side | the banner and the result lay on the finished board; now it goes under the banner, beside the result | `BoardLooksTest.theFinishedBoardIsFreeOnATablet`, `BoardLooksTest.theFinishedBoardIsFreeOnAnUprightTablet`, `BoardLooksTest.theFinishedBoardIsFreeOnAPhoneOnItsSide` |
| A page asks for the alarms to be planned and is gone in the same moment | the turn stayed taken and no later reminder was planned; now planning does not depend on the page | `ChatPagesEdgesTest.aPlanWhosePageIsGoneHoldsNobodyUp` |

## The lost line, 26 December

Found on a virtual phone: before the open app the line was gone for more than half a minute, and "Retry" was the only way.

| Edge | What happens now | Test |
|---|---|---|
| The service or the network was away for minutes, and somebody looks at the app | the next attempt was up to a minute and a half away; it is seconds now | `WakeTest.whoLooksAtTheAppDoesNotWaitAMinuteForTheNextAttempt` |
| Left for a few seconds and opened again while the line is gone | the engine did not hear of it; the line is asked for at once now | `WakeTest.whoComesBackToTheAppDoesNotWait`, `DeliveryTest.theEngineKnowsWhenSomebodyLooks` |
| The network is said to be back, but the first attempt still fails | the long pause went on where it had stopped; it begins anew now, with a second | `WakeTest.whoeverAsksForALineBeginsAnew` |
| An attempt gets no answer while somebody looks | it hung for 40 seconds; it is given up after 15 now | `WakeTest.anAttemptThatHangsIsGivenUpWhileSomebodyLooks` |
| The service is there and says no (its free day is used up) while somebody looks | it is not asked every few seconds; the pause grows as before, "Retry" asks at once | `WakeTest.aServiceThatRefusesIsLeftInPeace` |
| The line "The service cannot be reached" while the app tries again every few seconds | each attempt took it away for four seconds, it would have blinked; it stays until the line is there | `NetTest.theLineStaysWhileTheAppTriesAgain` |
| The internet goes away before the open app and comes back; a network that swallows everything, as in a tunnel; the app is left and opened meanwhile | connects by itself within seconds, and what was written goes | phone: `proofs:line` |
| A network so slow that an attempt needs more than 15 seconds | the second attempt may take 30, the third 45: it is not given up for ever | `WakeTest.aSlowNetworkIsNotGivenUpAgainAndAgain` |

## The journal of a list, links, and writing, 29 December 2026

| Edge | What happens now | Test |
|---|---|---|
| "Deleted" with "Undo" at the foot of a page | it stood there until the app was closed; now it goes after eight seconds, and only what work is going on says stays | `TypingTest.aNoticeWithAButtonGoesByItself` |
| A letter is written in a chat | the row around the field was gone through for every letter, the page for every draft; now only the field | `TypingTest.aLetterTouchesOnlyTheField`, phone: `measure:typed` |
| The app is left before the hand has rested | the last letters were lost; they are kept | `TypingTest.leavingKeepsTheLastLetters` |
| An address in a row that is ticked by a touch | it only ticked; now the address opens and ticks nothing, the rest of the row ticks | `JournalTest.anAddressOpensAndTheRestTicks`, phone: `two:journal` |
| An address in a field, where it cannot be touched | a button below the field opens it | `JournalTest.anAddressInANoteAndInReminders` |
| "Milk.Bread", "9.30", an e-mail address | they are no web addresses | `JournalTest.whatIsAnAddress` |
| A photo for a list, in a chat whose messages disappear | it stays, on both phones, and the chat keeps its choice | `MemoryTest.aJournalStaysWhereMessagesDisappear` |
| It is passed on to another chat | there it belongs to no list | `MemoryTest.aGroupKeepsItTogetherAndForwardingTakesOnlyThePicture` |
| Another phone sends a name that is none, or a day still to come | the name is refused, the day becomes the day it was sent | `MemoryTest.namesAndDaysAreLookedAt` |
| The app makes room and takes old videos off the phone | those of a journal stay | `MemoryTest.makingRoomLeavesTheJournal` |
| The words of a thing are changed after it was done | the day it was done stays; undone, it is forgotten | `MemoryTest.theDayItWasDoneStays` |
| The list of a hidden chat is open when the app is left | it stayed open; it closes like every other page of that chat, and so does its journal | `JournalTest.nothingOfAHiddenChatStaysOpen` |
| The list is deleted while its journal is open on the other phone | the page closes; the photos stay in the chat | `JournalTest.takingItOut` |
| Somebody in the call takes an ordinary phone call | the other phone says "On hold" on the page, in the note, on the line and at the table; its clock rests | `CallTest.aHoldIsSaidAtTheOtherEnd`, `OutsideEdgesTest.aHeldCallSaysSoOutsideTheApp` |
| The network goes for a moment just then | the word is said again until it is heard, and only while it is true | `CallTest.theWordOfAHoldIsSaidUntilItIsHeard` |
| Android does not tell the app of the ordinary call | the app sees who has the sound, waits, and goes on afterwards; who had muted stays unheard | `CallTest.anOrdinaryCallThatAndroidDoesNotTellOf` |

## 1.7.0: on another call

| Case | What happens | Test |
| --- | --- | --- |
| The person has not said yes, or hides "Online and last seen" | nothing is looked at, said or kept | `SeenTest.anotherCallIsSaidOnlyByWhoWantsIt`, `OtherCallTest.theOwnPhoneNotices` |
| A call of another app, an ordinary one, one that only rings | the first two are said, the last is none | `OtherCallTest.theOwnPhoneNotices` |
| The phone dies during the call | the sign runs out by itself after at most a minute and a half | `OtherCallTest.itRunsOutByItself` |
| The phone sleeps and has no line open | it is asked quietly when somebody opens the chat, at most every two minutes, and holds back no message | `wake.test.ts` |
| Somebody who may not know asks | no answer, and nobody is woken | `wake.test.ts`, `seen.test.ts` |
| Whoever opens the app in the middle of it | hears it with "last here" | `SeenTest.anotherCallIsSaidOnlyByWhoWantsIt` |
| Small phone, night, large letters | the words and the cords have room | `OtherCallTest.alsoOnASmallPhoneAtNight` |
| It is asked | not on the first day, once more after three weeks, never after a yes | `OtherCallTest.itIsAskedFirst` |
| A message is opened in the panel of a phone whose maker writes the app's name over it | the name of the person was gone and the words slid up beside the face; it stays now | `WovenTest.theNameStaysWhereTheMakerHasALineOfItsOwn` |
| A photo is added to a journal on Android 10 | the title of the page below shone through the photo page; what is covered is not drawn | phone step `journal`, measured in the picture |
| The step counter says nothing, or an old number, for a moment | everything since the start of the phone was counted twice; nothing is counted now until the counter goes on | `WalkKeptTest.aCounterThatStumblesCountsNothingTwice` |
| A step counter that goes on over a restart | only what is new counts | `WalkKeptTest.aCounterThatGoesOnOverARestartCountsNothingTwice` |
| A bumpy ride is counted as steps | the recorder has not seen them: they are taken out, and the page says how many | `WalkTest.whatNobodyWalkedIsTakenOut` |
| The recorder is missing, silent, or began later | the counter's number stays | `WalkTest.whereTheRecorderKnowsNothingTheCounterStays`, `WalkAppTest.aRecorderThatDoesNotAnswerTakesNothingAway` |
| Both have counted the same quarter of an hour | never added up, also when the clock is set or everything was deleted | `WalkKeptTest.theRecorderAndTheCounterAreNeverAddedUp` |
| Steps after midnight | they belong to the new day, the night stays in one piece | `WalkTest.theWholeDayGoesFromMidnightToMidnight` |
| The note about calls over the locked screen is closed | it stays closed, also after a new start | `LockScreenCallsTest.closedItStaysClosed`, visit `older:locked` |
| Android takes the permission away after it was given | the note says that it was allowed, not as if it were the first time | `LockScreenCallsTest.whatWasAllowedIsNotAskedAsIfForTheFirstTime`, `LockScreenCallsTest.allowedOnTheWayIsKnownWithoutOpeningTheCalls` |
| The permission goes while the list of calls is open | the note stands below the cloth, not hidden behind it | `LockScreenCallsTest.whatComesWhileThePageIsOpenIsSeen`, visit `older:locked` |
| A call missed before the permission was given, and the permission goes much later | the old call is not brought up again | `LockScreenCallsTest.anOldMissedCallIsNotBroughtUpAgain` |
| An update over the older app | everything allowed before is still allowed | visit `older:update` compares it |
| The step counter first says an old number, and the right one a second later | the steps count; only what nobody can walk is left out | `WalkKeptTest.whatComesAMomentLateIsNotThrownAway` |
| Somebody is asked whether they may be woken | nothing is set before their yes; after a no or "Do not wake me" nothing rings | `WakeAppTest.askedAgreedAndSetOnThePhonesAlarmClock` |
| The wake-up time comes | it rings by the phone's alarm clock, with the page before the locked screen; the next round is set before the first is over, should the app be ended | `WakeAppTest.itRingsAndSomebodyIsAwake` |
| The phone was restarted at night and nobody has unlocked it | a plain sound at the right time, no name; who says "I am awake" is not rung again after unlocking | `WakeAppTest.restartedAndStillLockedItRingsAllTheSame` |
| It is taken back by the other one while it rings | it falls silent at once | `WakeAppTest.takenBackWhileItRingsItIsQuiet` |
| The wake-up belongs to a hidden chat | neither the name nor the words stand on the locked screen | `WakeAppTest.aHiddenChatGivesNothingAway` |
| The answer is spoken with "five minutes more" | it rings again after exactly that time, and the other one sees it | `WakeAppTest.fiveMinutesMoreByVoice` |
| A wake-up comes with a recording and is answered with "I am coming" | the recording goes on to its end, then the time for the answer begins; an answer stops it | `WakeAppTest.theRecordingGoesOnAfterIAmComing` |
| Somebody wants to sleep on while it still rings | 5, 10, 15 minutes or a time of their own, already on the ringing page | `WakeAppTest.laterCanBeChosenWhileItRings` |
| Nobody answers and the one who asked wanted to call then | their phone rings for a minute and offers the call, once a morning; no call begins by itself; out of a hidden chat there is no name and no such button | `WakeAppTest.whoWantedToCallIsRung`, `WakesTest.theOneWhoAskedMayCallOnceNobodyAnswers` |
| No word comes from the phone that was to ring | said once, a quarter of an hour after the time or the last word; never for what is long over | `WakesTest.noWordIsAlsoAnAnswer` |
| That call comes to a phone that is silent | it rings like an alarm for half an hour after the missed wake-up, only from this person and only if that was agreed to | `OutsideEdgesTest.aCallIsHeardWhenItsToneIsGoneAndSilentWhereSilenceIsWanted`, `WakeAppTest.theCallIsNamedBeforeTheYes` |
| Words for the morning are wished for and no model is on the phone | the app's own sentences, with what was typed; they only fill the field | `WakeAppTest.wordsAreWrittenForMe` |
| The phone is turned while a voice for a wake-up is recorded, or after | the recording ends there, is kept, and goes with the wake-up; before, it was lost | `WakeAppTest.aRecordedVoiceStaysWhenThePhoneIsTurned` |
| The phone is turned over a wake-up that is being made | time, days, kind, words and switches stay, and so does an open clock | `WakeAppTest.nothingChosenIsLostWhenThePhoneIsTurned` |
| The phone is turned while a wake-up is changed, or over the question whether to take it back | the changes stay, the question still stands | `WakeAppTest.aChangeStaysWhenThePhoneIsTurned` |
| A call comes, the app is left or locked, another kind is chosen, or the page is left while it records | the microphone is free at once; what was said waits until the page is left | `WakeAppTest.theMicrophoneIsGivenBack` |
| A wake-up with a voice is refused, as there are too many | the recording is still there, and asking again does not send it to the chat twice | `WakeAppTest.aVoiceThatCouldNotBeAskedWithIsNotLost` |
| The recogniser writes a word wrongly | the known mistakes are understood, everything else is asked again and never guessed | `WakeWordsTest.asTheRecogniserWritesIt`, `WakeWordsTest.whatIsNotSureIsNotGuessed` |
| A photo comes during a call, is seen in the chat, and one goes back to the page of the call | it does not come up as new and makes no sound; what was sent from the chat neither; what nobody has seen does come up | `CallWordsTest.whatWasSeenInTheChatIsNotNewOnTheCallPage` |
| The other one puts our call on hold for another call | "On another call" on the page of the call, in the chat, in the list and in the notification, and gone when the call goes on | `OtherCallTest.whoPutsUsOnHoldIsOnAnotherCall`, `CallLooksTest.aNoticeNeverCoversWhoIsCalled`, `OutsideEdgesTest.aHeldCallSaysSoOutsideTheApp` |
