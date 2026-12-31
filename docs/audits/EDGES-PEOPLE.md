# Edge cases: people, groups, devices, settings, assistant (24 December 2026)

Area: the start, profile, contacts, requests, blocking, invitations, groups, several phones, recovery, deleting the account,
privacy settings, the assistant, service limits. Read from the code; "needs a real phone" where the code cannot answer.
Verdict: right / wrong / better (possible improvement). Paths are under `android/app/src/main/java/app/relay/` (app) and
`android/core/src/main/java/app/relay/core/` (core), `cloud/src/` (service).

## The start

| case | what happens now | verdict | what was done |
|---|---|---|---|
| Handle taken at sign-up | `Refused handle_taken`; a made-up handle gets new digits, an own one is marked (ui/Onboarding.kt:179) | right | PeopleEdgesTest.aHandleThatIsTakenIsRefusedAndAnotherOneIsFree, StartEdgesTest.aHandleThatIsTakenIsSaidAndAnotherOneGoes |
| No connection at sign-up | "No connection to the service..." (ui/Words.kt:58); nothing half made: the account is written only after `register` (core/Accounts.kt:49-52) | right | PeopleEdgesTest.aSignUpWithoutAConnectionLeavesNothingHalfMade, StartEdgesTest.withoutAConnectionNothingIsLostAndTheSecondTryWorks |
| 20 sign-ups a day per address | `signup_today` (cloud/src/home.ts:456) explained with a way out: "tomorrow, or over mobile data" (ui/Words.kt:33) | right | StartEdgesTest.everyRefusalOfTheServiceHasASentence; cloud.test.ts: an address may sign up only a few times a day, also after a restart or eviction |
| Service full | `signup_full` and `quota_exceeded` each have a sentence (ui/Words.kt:35,38) | right | StartEdgesTest.everyRefusalOfTheServiceHasASentence; cloud.test.ts: the account ceiling closes sign-up, but an owner invitation still works |
| Invitation opened before sign-up | kept in `invited` (saveable), goes to the mark (ui/Onboarding.kt:118-124); the inviter becomes the first contact after joining (core/Accounts.kt:55-56) | right | InviteArrivesTest.theWebAddressOfAnInvitationOpensInTheApp |
| Invitation opened after sign-up, intro not finished | the door waits and is handled once the chats show (ui/Root.kt:95,139) | right | StartEdgesTest.anInvitationOpenedBeforeTheStartIsFinishedWaitsForItsEnd |
| Device code of another phone opened with the camera app before sign-up | nothing happened: `take` ignored it (ui/Onboarding.kt:124) | wrong | linking starts as if scanned in the app (ui/Onboarding.kt, LaunchedEffect(link)); emulator step 3; PeopleAppTest.aDeviceCodeFromOutsideStartsLinkingAndHearsStop |
| Device code opened on a phone that has an account | "This link is not an invitation, or it is damaged." | better | says "This code links a device. Open it on the new phone" (ui/Root.kt:139); PeopleAppTest.aDeviceCodeOnAPhoneWithAnAccountSaysWhereItBelongs |
| A link that is no invitation, opened before sign-up | nothing said | wrong | "That is not an invitation..." on the first page; StartEdgesTest.aLinkThatIsNoInvitationIsSaid |
| Invitation of another service | sheet "This invitation is not for this app" (ui/Onboarding.kt:215) | right | StartEdgesTest.anInvitationOfAnotherServiceIsSaid |
| Rotation during sign-up / restore / linking | the activity handles configuration changes itself (AndroidManifest.xml:80), nothing restarts; and when it does, everything typed stays | right | StartEdgesTest.whatWasTypedIsThereAgainWhenAndroidEndedTheApp, restoringOutlivesANewPageADamagedFileAndAWrongKey |
| App killed during sign-up | typed name, handle and mark survive (rememberSaveable); an account made just before the end goes on to permissions (ui/Onboarding.kt:128) | right | StartEdgesTest.whatWasTypedIsThereAgainWhenAndroidEndedTheApp |
| App killed or connection lost while a linked phone gets its chats | the phone was linked but stayed without its chats for good: one try only (core/Accounts.kt link) | wrong | the copy is remembered and fetched again at the next connection; `PeopleEdgesTest.aLinkedPhoneGetsItsChatsAfterABreak` |
| Permissions refused, refused for good | button turns to "Settings" (ui/Onboarding.kt:332), read again on return (`rememberAccess`) | right | StartEdgesTest.refusedNotificationsLeadToTheSettingsAndNothingStandsInTheWay |
| First start in aeroplane mode | sign-up says "No connection"; restore works offline and leaves the phone signed out with readable chats (core/Accounts.kt:240-252) | right | needs a real phone for the look; StartEdgesTest.withoutAConnectionNothingIsLostAndTheSecondTryWorks, MoveTest.aBackupOpensWithoutTheService |
| Wrong phone clock | all times follow the service's clock (core/Engine.kt:127-143); invitation codes count days by it too | right | TalkTest.aMovedClockDoesNotMoveMessages |
| Update from an older version with its data | database migrations (`Db.MIGRATIONS`), MigrationTest | right | `MigrationTest.everyOlderDatabaseBecomesTheOneOfToday`; on the phone the newest app over the one given away before: `older:update` |
| Nobody opens the app after an update | Android tells it (`MY_PACKAGE_REPLACED`): the line and the reminders come back | right | a message comes before anybody opens it: `older:update` |
| One of the two has the newest app, the other still the one before | both understand each other in both directions | right | `older:update` |
| Which installer is on this phone? | was: every one said "Version 1.0.0" | repaired | `DeliveryTest.aboutSaysWhichInstallerThisIs` |
| A backup that is damaged or cut off, a wrong key, the page made anew in between | a damaged file was called "No connection to the service" (every fault of reading looked like the network) | wrong | each has its own sentence and the page keeps file and key; StartEdgesTest.restoringOutlivesANewPageADamagedFileAndAWrongKey, MoveTest.aBackupThatCannotBeOpenedLeavesNothingAndSaysWhy |

## Contacts, requests, blocking, invitations

| case | what happens now | verdict | what was done |
|---|---|---|---|
| "Your invitation: good for one person, for 7 days" | the secret stayed valid for anybody for 7 days: a forwarded link connected strangers without a question (core/Accounts.kt redeem) | wrong (privacy) | used once; whoever comes later is an ordinary request; `PeopleEdgesTest.anInvitationConnectsOnePersonOnly` |
| "Remove contact": the question says "The chat stays until you delete it" | the chat and all its messages were erased (core/Chats.kt remove) | wrong (lost data) | the chat stays readable; `PeopleEdgesTest.aRemovedContactsChatStaysReadable` |
| Unblocking a contact | became a stranger: the chat was dead and they had to ask again, though they were never told (core/Chats.kt block) | wrong | the friendship comes back; a "Bye" sent meanwhile is kept in mind; `PeopleEdgesTest.unblockingAContactKeepsTheFriendship` |
| Blocking a group admin ("You stay in shared groups") | every packet of the blocked person was dropped, also the group's news: who was removed kept getting this phone's messages (core/Inbox.kt:65) | wrong (privacy) | group news and leaving still count, content stays out; `PeopleEdgesTest.aBlockedAdminStillChangesWhoIsInTheGroup` |
| Blocked person writes, calls, sees status | dropped (core/Inbox.kt), status only to friends (core/Chats.kt postStory) | right | PeopleEdgesTest.nothingOfABlockedPersonComesThrough, CallTest.aBlockedPersonsCallRingsNowhere |
| Tapping "Connect" twice / for a friend | friend: only marks verified (core/Chats.kt:492); busy flag on the button | right | PeopleEdgesTest.askingAgainChangesNothing |
| Request while they also asked me | both ways meet: `accept` (core/Chats.kt:493) | right | PeopleEdgesTest.bothAskAtTheSameMomentAndAreConnected |
| Handle search, not found or not allowed | "Nobody with this handle can be found..." (ui/People.kt:87) | right | PeopleEdgesTest.aHandleIsFoundOnlyWhileItsOwnerAllowsIt |
| Report a person | no such action: there is no moderator behind the service | decided | none: there is no moderator; Block is the honest action, and no text promises a report; CANNOT: the action does not exist, by decision; blocking is tested in PeopleEdgesTest |
| Invitation answered on the inviter's second phone | that phone has no copy of the code and shows a request until the first phone's answer arrives | wrong | codes and their use travel to the other phones (SyncLooks); whichever is on connects (core/Accounts.kt redeem) - GroupEdgesTest.theSecondPhoneAnswersAnInvitationWhileTheFirstIsOff |
| The safety page of somebody without a key yet | it says that there is no code yet and offers nothing to scan | right | MoreProofsTest.theSafetyPageWithoutAKey |

## Groups

| case | what happens now | verdict | what was done |
|---|---|---|---|
| Last admin leaves | every phone picks the same new admin (core/Chats.kt memberLeft) | right | PeopleEdgesTest.whenTheLastAdminLeavesEveryPhoneNamesTheSameNewOne |
| Removed while writing | the next news marks the chat left; writing fails with "You are no longer in this group." | right | PeopleEdgesTest.whoWasRemovedWhileWritingReachesNobody |
| More than 100 | refused with "A group can have up to 100 people." in all three ways (create, add, let in) | right | PeopleEdgesTest.aGroupHoldsAHundredPeopleAndNotOneMore |
| Two admins change at once | Each phone takes both changes together (core/Groups.kt); no two admins make the same revision | repaired: at the same millisecond each phone kept its own name | GroupsAtOnceTest.savingAtTheSameMomentEndsWithOneNameEverywhere |
| Join link renewed or switched off | old asks are ignored (core/Joins.kt asked) | right | JoinTest.aNewLinkEndsTheOldOneAndALinkCanBeSwitchedOff |
| Only admins write | not there | better | switch "Only admins write" for admins (ui/Info.kt); the others see why; every receiving phone leaves new messages from others aside; reactions and votes stay (core/Chats.kt setQuiet, core/Inbox.kt) - GroupEdgesTest.onlyAdminsWriteAndEveryPhoneKeepsToIt |
| "Only admins write" is switched on without the internet, and others write before the news is out | the messages were left aside on some phones, as the switch counted from a guessed moment | wrong | the switch counts from the moment the service took the news; what was written before is shown everywhere (core/Chats.kt reached) - GroupEdgesTest.whatIsWrittenBeforeTheNewsIsOutIsShownEverywhere |
| A message crosses the news that only admins write | its writer saw it as sent while nobody showed it | wrong | it is marked as not sent, with the reason in words (core/Engine.kt, core/Inbox.kt) - GroupEdgesTest.aMessageThatCrossesTheNewsIsNotCalledSent |
| A message that was put aside is sent again within the hour, once everybody may write | the service took it for a repeat and handed it to nobody, while its writer saw it as sent | wrong | it goes out under a new name; everybody gets it once - GroupEdgesTest.whatWasPutAsideArrivesWhenItIsSentAgain |
| The writer of such a message has a second phone | there it stood as sent | wrong | not sent there either, and sent once the first phone sent it again - GroupEdgesTest.whatWasPutAsideArrivesWhenItIsSentAgain |
| Admin who shared the link leaves | the people who asked wait for ever, unseen by the other admins | wrong | the link names the other admins; asks and answers travel between all admins (GroupDoor), and to who becomes admin or inherits; letting in wins over a decline - GroupEdgesTest (3 tests); GroupEdgesTest.anAdminWhoCameLaterAndAnAdminWhoLeftAreNoObstacle |
| Two admins change a group in the same moment, and the answer to one change is lost or late | each phone could keep another order of the two, so both admins could end up outside | wrong | a repeated change keeps the time of its first acceptance, and news waits until the own change is answered; GroupsAtOnceTest.aLostAnswerDoesNotTurnTheOrderRound, twoAdminsRemoveEachOtherTheFirstOneCounts |
| A temporary group ends while a phone is away | it was opened there after its end, for a moment | wrong | news of a group that is over is left aside (core/Inbox.kt); on the others its messages, members and files are gone - GroupEdgesTest.aTemporaryGroupEndsOnEveryPhone |
| A call in a group with nobody else in it | "Nobody else is in this group yet." | right | MoreProofsTest.aCallInAGroupWithNobodyElse |
| Somebody leaves a group in the very millisecond that a change of it carries | the others did not note the leaving, and whoever left could never be added again (core Chats.kt memberLeft); found while looking for the reason of one red run of `SafetyTest.theRulesOfAGroupHoldOnEveryPhone` | wrong | the leaving is noted right after the change; `EngineEdgesTest.whoLeavesInTheVeryMomentOfAChangeCanBeAddedAgain` |

## Several phones, recovery, account

| case | what happens now | verdict | what was done |
|---|---|---|---|
| Phone removed | signed out at once, chats stay readable, can be linked again (core/Accounts.kt removed) | right | MoveTest.aRemovedPhoneStopsKeepsItsChatsAndCanBeLinkedAgain |
| One phone offline for weeks | messages wait 30 days on the service, then "Not delivered" (core/Engine.kt:532) | right | TalkTest.notDeliveredInThirtyDays |
| Five devices | "Five devices are linked already" (ui/Devices.kt:77) | right | MoveTest.fivePhonesAreLinkedAndTheSixthIsToldWhy |
| "Stop" on the old phone while linking | the new phone waits out its five minutes | better | the old phone leaves a one-byte stop in the pairing box; the new phone says so at once, no service change - GroupEdgesTest.stopOnTheOldPhoneIsHeardAtOnce, PeopleAppTest |
| Delete the account offline | nothing deleted, "No connection" | right | PeopleEdgesTest.deletingTheAccountWithoutAConnectionDeletesNothing |
| Restore a backup without the service knowing the account | chats readable, "open again" offered (core/Accounts.kt reopen) | right | MoveTest.aBackupOpensWithoutTheService |
| Two changes of the profile, the second while the first picture still goes up | the older name won at the contacts (core Accounts.kt setProfile) | wrong | only the newest card goes, with the picture that waits; `EngineEdgesTest.ofTwoQuickProfileChangesTheNewerOneStays` |
| A picture is taken away before it went | it came all the same, also to people met later (core Media.kt fetchAvatar) | wrong | it stays away; `EngineEdgesTest.aPictureTakenAwayBeforeItWentIsNotSeen` |

## Settings

Read receipts, online, typing, screenshots, private keyboard, maps, vault entry, status tab, swipe, Enter, hints, notifications,
best quality, auto-download: each switch is read where its work happens (core/Chats.kt typing/hereIAm, core/Inbox.kt receipt,
ui/Info.kt:111). Not every screen that shows "online" was checked for the presence switch: needs a real phone.

## Assistant

| case | what happens now | verdict | what was done |
|---|---|---|---|
| A model is here, another one is downloading (perhaps waiting days for Wi-Fi) | "This needs a language model": the one on the phone was not used (ai/Assistant.kt wake) | wrong | the model that is here answers meanwhile; `AssistantTest.aModelThatIsHereAnswersWhileAnotherComes` |
| Phone full when "Get it" is tapped | the note about the model was written without a catch: the app could end (ai/Brain.kt:118) | wrong (crash) | "There is not enough free space on this phone." on the list; not testable in Robolectric; AssistantTest.aFullPhoneSaysSoWhenAModelIsFetched |
| "Look again" after Gemini Nano failed to start | the empty answer was kept until a restart (ai/Assistant.kt:119,126) | wrong | looks really again; AssistantTest.aRefusedStartOfTheBuiltInModelIsTriedAgain |
| Rewrite a Tamil or Tanglish text while the chip says English | came back in English (ui/AssistantTab.kt:133) | wrong | stays in the text's own language; "Shorter" keeps the language of the answer; AssistantTest.aRewriteStaysInTheLanguageOfTheText |
| Ask about / draft a reply for a chat with no written message | an empty text went to the model, which could invent | wrong | says there is no written message to read; AssistantTest.aChatWithoutWrittenMessagesIsNotGuessedAbout |
| Assistant switched off | every entry point checks it; downloads stop | right | AssistantTest.staysSilentWhenOff |
| Download broken, app killed | continues from the part file, every byte checked (ai/Brain.kt:123-146) | right | AssistantTest.downloadGoesOnAndIsChecked |
| Download failed while the Assistant tab is open | the reason shows only on the settings list | better | small, in a screen file app-motion changes; PeopleAppTest.theAssistantTabSaysWhyADownloadFailed |
| Half a download | cannot be removed from the app | better | small: a "Remove" for the part file; PeopleAppTest.aHalfDownloadedModelCanBeRemoved |
| HTTP 429 from the model site | read as "no longer offered" (work/ModelWork.kt:52) | wrong | only 401, 403, 404, 410 mean gone; the rest is tried again; AssistantTest.aBusyModelSiteIsTriedAgain |
| Too little memory, Nano busy, recogniser never answers | needs a real phone | - | PHONE: the built-in model and the recogniser of the phone's maker exist on real phones only |
| Two admins remove each other in the same millisecond | the service gave both changes the same time, so each phone took its own for the first | wrong | every message has a time of its own; `GroupsAtOnceTest.twoAdminsRemoveEachOtherAtTheSameMoment`, `twoAdminsRemoveEachOtherTheFirstOneCounts` |
| Two admins change a group within the same 64 milliseconds, and only one of them already sees a newcomer | both made the same revision; the second change passed for one already known and was lost on every phone | wrong | each change says who wrote those its writer knew; `GroupsAtOnceTest.twoChangesWithTheSameRevisionBothCount`, `GroupsAtOnceTest.aChangeIsKnownByItsRevisionAndItsWriter` |
| The news of somebody's leaving is heard twice and has the time of another change | it was filed twice | wrong | looked for among all changes of that time; `GroupsAtOnceTest.aLeavingHeardTwiceAtTheTimeOfAChangeIsOneEntry` |

## Online and last here (28 December 2026)

| case | what happens now | verdict | what was done |
|---|---|---|---|
| A message comes to a phone whose app was closed long ago; the phone takes it and says "delivered" | every sign of the phone moved "last here" to now, as if the person had looked | wrong | only the app on the screen counts; `SeenTest.aDeliveredMessageSaysNothingOfThePerson` |
| A chat or a table was left open when the screen went off, then the phone is woken | it could answer "online" for its person | wrong | a phone answers only while its app is on the screen; `SeenTest.aDeliveredMessageSaysNothingOfThePerson` |
| An answer from the notification | the person did not open the app | right | not online, and "last here" stays; `SeenTest.aDeliveredMessageSaysNothingOfThePerson` |
| The app was left while the other phone was off | the goodbye was lost, and the time shown later was too old | wrong | the service keeps the one time; `SeenTest.whoComesLaterHearsWhenTheOtherWasLastHere`, seen.test.ts |
| The app is open, but in the list or the settings and not in a chat | no answer: shown as away after 90 seconds | wrong | answered from everywhere in the app; `SeenTest.whoHasTheAppOpenAnywhereIsOnline` |
| Two phones of one person, one is put down | shown as gone | wrong | gone only when both are; `SeenTest.oneOfTwoPhonesIsEnough` |
| The phone dies or loses its line while the app is open | nobody says goodbye | right | "online" runs out by itself, and the service takes the moment the line broke; `TalkTest.goneMeansGone`, seen.test.ts |
| "Online and last seen" is off | nothing may be known | right | nothing is sent and nothing kept, on none of the phones; `SeenTest.whoHidesItLeavesNoTimeBehind`, seen.test.ts |
| Times of before the update | they came from the phones, not from the people | wrong | forgotten once; the right one comes with the next connection; `SeenTest.timesFromBeforeAreForgottenOnce` |

## An invitation straight to a phone number

| Case | What holds | Closed by |
|---|---|---|
| A number is chosen or typed in | the app for text messages opens with the number and the invitation written; the person taps Send there; the link connects both | `InviteNumberTest.theInvitationGoesToTheNumberAndConnects` |
| Several people are invited one after the other | each gets a code of their own, good for one person | `InviteNumberTest.eachPersonGetsACodeOfTheirOwn` |
| Too short, too long, letters, service codes, Tamil digits | only what can be dialled is taken; digits of other scripts count | `InviteNumberTest.onlyWhatCanBeDialledIsTaken` |
| Where it is found | in New chat, and back leads there | `InviteNumberTest.itIsFoundFromTheListOfPeople` |
| Is it really their number, without a paid service? | who opens the text message sent to a number holds it; it is confirmed on the phone of the one who sent it, also between people who are connected already; a used link or one sent another way confirms nobody | `PeopleEdgesTest.whoOpensTheInvitationSentToANumberHasThatNumber`, `InviteNumberTest.theInvitationGoesToTheNumberAndConnects` |
| Somebody types a number that is not theirs | they are found with it, shown as not confirmed; the text message goes to the real holder | `InviteNumberTest.whoAllowsItIsFoundByTheNumber` |
| Somebody did not allow it, or is not here | nobody is found, and it is not said which of the two | `InviteNumberTest.nobodyIsFoundWhoDidNotAllowIt` |
| The own number is switched on and off | found, and no longer found | `InviteNumberTest.theOwnNumberIsSwitchedOnAndOff` |
