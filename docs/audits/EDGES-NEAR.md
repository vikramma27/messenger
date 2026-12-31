# Edge cases: between two people, and new versions of the app

## Between two people

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Only one of the two wants greetings | none goes out; the page says who is being waited for | `NearsTest.aGreetingGoesOutOnlyWhenBothWantIt` |
| The phone was off at the time of a greeting | more than an hour late it is left out, the next one goes at its time | `NearsTest.whoComesTooLateSaysNothing` |
| Somebody has written this morning already | no greeting on top of it | `NearsTest.whoHasWrittenThisMorningHasSaidIt` |
| A greeting in a chat where messages disappear | it disappears like the others | `NearsTest.aGreetingCarriesItsSignAndDisappearsLikeAnyMessage` |
| Support is never taken back | the glow ends by itself after a day | `NearsTest.supportIsSeenAnsweredAndTakenBack` |
| Support in a hidden chat | the notification names nobody | `NearAppTest.aHiddenChatSaysNothingOutside` |
| The other one takes it back before it was read | the notification goes as well | `NearAppTest.theirsGlowsInTheListAndIsAnsweredInTheChat` |
| "I answer later", and then an answer | the line under the message goes on both phones | `NearsTest.aPromiseStandsUntilTheyWrite`, `NearAppTest.anAnswerIsPutOffAndTheOtherOneSeesIt` |
| A changed app sends patches without end, or with a strange name | ten a day are taken, the rest and what has no proper name is left out | `NearsTest.aPatchComesOnceAndNotWithoutEnd` |
| The other one is blocked, or the chat is deleted | nothing can be sent, and nothing of the book stays | `NearsTest.nothingWorksWithoutAConnectionAndNothingIsLeftBehind` |
| A time to call after three days, or from weeks ago | not named before four days; what is older than fourteen days does not count | `NearsTest.aTimeThatSuitsBothNeedsFourDays` |
| A long call over several half hours | each counts; an unanswered call does not | `NearsTest.aCallCountsForEveryHalfHourItTouched` |
| Two questions with one word in common | not taken for the same | `NearsTest.theSameQuestionIsFoundAndAnotherOneIsNot` |

## New versions

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| The file about the newest version is strange, too large or not there | it is no version; nothing is fetched | `UpdatesTest.aStrangeFileIsNoVersion` |
| No network, or it breaks off | what is known stays known, and the download goes on where it stopped | `UpdatesTest.withoutANetworkWhatIsKnownStays` |
| The installer is damaged, another app, or signed by somebody else | thrown away, never handed to Android | `UpdatesTest.anotherAppOrAnotherSizeIsThrownAway` |
| Android 9 and 10 say of a right installer that nobody signed it | they are asked in the old way too; before, no update could be installed there | `UpdatesTest.whoSignedAFileIsAskedInBothWays`, and the visit on Android 10 |
| The new version needs a newer Android | it is not offered | `UpdatesTest.aVersionForANewerAndroidIsNotOffered` |
| The app is left, and Android stops it a few seconds later | Android keeps the time and wakes it for the installation; before, it waited for hours | `UpdatesTest.afterTheAppWasLeftAndroidKeepsTheTime`, and the visit on Android 15 |
| Somebody uses the app, or a wake-up is near | the installation waits | `UpdatesTest.byItselfOnlyWhatIsSwitchedOnAndOnlyWhenItIsQuiet` |
| Android wants to ask first | one notification, not one every six hours | `UpdatesTest.androidsQuestionComesOnceAndNotEverySixHours` |
| Told of a version first, allowed or fetched only later | it is installed by itself from then on | `UpdatesTest.whatWasOnlyToldIsInstalledOnceItIsAllowed` |
| Calls over the locked screen were allowed before the update | handed on to the new version; a version installed by hand loses it, Android's own installer does that | `UpdatesTest.whatWasAllowedForCallsIsHandedOn`; updates:byhand |
| The question of the assistant's lock is put away, then the app is left or replaced | it asks again by itself | `AssistantLockTest.putAwayOnceItAsksAgainAfterLeaving` |
| Android does not allow this app to install | told once; the page leads to the switch | `UpdatesTest.withoutTheLeaveItIsToldOnce` |
| The person says no in Android's window | the version one has stays; it can be tried again without fetching it twice | `UpdatesTest.foundBroughtAndHandedToAndroid` |
| After the update | the installer is deleted, the card goes | `UpdatesTest.theNewVersionCleansUpAndTheCardCanBePutAway` |
| A chat is hidden while notes of it stand on the screen: support, an invitation, a wake-up, a reminder, a message that was not sent | each says only what it is, without name and words, silently, and leads home | `NotifyLevelsTest.hiddenWhileTheNotesStand` |
| A message comes in the very moment its chat is hidden | its note stands without the name, whichever was first | `NotifyLevelsTest.hiddenInTheMomentAMessageComes` |
