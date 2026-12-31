# Edge cases: the silent SOS

## Whoever presses

| Case | What holds | Closed by |
|---|---|---|
| Pressed by mistake | ten seconds to take it back, in the quiet note, in the app and on the widget; nobody hears of it | `SosTest.takenBackInTimeNobodyHearsOfIt`, `SosAppTest.takenBackNobodyHearsOfIt` |
| Pressed twice, or again shortly after | nothing new is sent and nothing is taken back | `SosTest.pressedAgainNothingNewBeginsAndNothingIsTakenBack`, `SosAppTest.pressedTwiceItGoesOutOnce` |
| A real one is pressed while a test runs | the real one takes its place, never the other way round | `SosTest.aRealOneTakesThePlaceOfATestAndNeverTheOtherWayRound` |
| No network | kept, shown as not sent yet, and sent as soon as there is one | `SosTest.withoutANetworkItIsKeptAndGoesOutByItself`, `SosAppTest.withoutANetworkItSaysThatItWaits` |
| Android ends the app within the ten seconds | it goes out after the next start; an alarm of the phone starts the app for it | `SosTest.anAppThatWasEndedSendsItAfterItsStart` |
| The phone was off for more than a day after the press | it is not sent any more | `SosTest.aCallForHelpFromTheDayBeforeIsNotSent` |
| No permission for the place | the words go alone, and the page says so | `SosAppTest.withoutThePermissionTheWordsGoAlone` |
| No place is found at once | the words go first, the place follows once, a better one replaces it | `SosTest.thePlaceFollowsAndNeverHoldsTheWordsUp` |
| The person wants no place sent | none is sent | `SosTest.whoWantsNoPlaceSendsNone` |
| A live place, and then "I am safe" | it ends at once | `SosAppTest.thePlaceFollowsAndEndsWithSafe` |
| The battery is nearly empty | the live place ends after a quarter of an hour | `SosTest.aNearlyEmptyBatterySharesForAShorterTime` |
| Somebody chosen is blocked or gone | the others get it; who is left out is named in the setup and beside the SOS | `SosTest.whoIsBlockedOrGoneIsLeftOutAndNamed`, `SosAppTest.somebodyBlockedIsNamedInTheSetup` |
| Nobody is chosen | the press opens the setup | `SosAppTest.nobodyChosenOpensTheSetup` |
| More than five people, or endless words | five, and three hundred letters | `SosTest.atMostFivePeopleAndNoEndlessWords` |
| The locked phone | tile and note show no name | `SosAppTest.theTileSendsAndNamesNobody`, `SosAppTest.oneTouchOnTheWidgetSendsItAndSafeEndsIt` |
| The volume key pressed shortly, or switched off as a way in | nothing is sent | `SosAppTest.theVolumeKeyHeldForThreeSeconds` |
| An answer or a call comes after an SOS | the phone does not ring until "I am safe" | `SosAppTest.afterAnSosThisPhoneStaysQuiet` |
| A second phone of the same person | it knows of the SOS and can end it; the setup stays with each phone | `SosTest.theOtherPhoneOfTheSamePersonKnowsItAndCanEndIt` |
| A small screen and large letters | everything can be reached | `SosAppTest.aSmallPhoneWithLargeLetters` |
| The phone was restarted and not unlocked yet | the tile says that it must be unlocked once | CANNOT: before the first unlocking Android keeps the data of the app locked, and the tests have no such state |
| The place from the tile while the app is closed | asked for from the press on; refused, the words go alone | PHONE: whether Android gives the place then depends on its version and the maker |

## Whoever is called

| Case | What holds | Closed by |
|---|---|---|
| An app from before the SOS | an ordinary message with all words, the time and the number 112 | `SosTest.anOlderAppReadsItAsWords` |
| The chat is muted | the SOS is told all the same | `SosAppTest.aMutedChatIsHeardAllTheSame` |
| The SOS of this person is muted | it comes like any message | `SosTest.mutingIsForOnePersonAndStays`, `SosAppTest.mutedForOnePersonItComesLikeAnyMessage` |
| The chat is hidden | no name outside the app | `SosAppTest.aHiddenChatNamesNobody` |
| Nobody looks at it | it rings again, three times at most; whoever looked is left in peace | `SosAppTest.nobodyLookedAndItRingsAgain` |
| They are safe before anybody looked | the loud note becomes a quiet one | `SosAppTest.safeTakesTheNoteAway` |
| "I am safe" arrives before the SOS | it does not ring any more | `SosTest.safeThatComesFirstIsNotForgotten` |
| The phone restarts | an SOS nobody looked at stands there again, quietly | `SosAppTest.afterARestartItStandsThereAgain` |
| A test | it says so in the note, on the page and in the words | `SosTest.aTestSaysSoOnBothPhonesAndEndsWithoutAWord`, `SosAppTest.aTestSaysSoEverywhere` |
| The sender is blocked here | nothing | `SosTest.whoIsBlockedThereReachesNobody` |
| A changed app sends a time to come, or an old one | now at the latest, and an old one never covers a newer one | `SosTest.aChangedAppCannotPlayWithTheTime` |
| The chat is deleted | the SOS goes with it | `SosTest.aDeletedChatTakesItAlong` |
| Silent mode or Do Not Disturb | no sound unless the person allows it in Android; said in the setup and on the page | PHONE: what a phone lets through is decided by Android and its maker |
| The chat is hidden while its SOS stands on the screen | it stays an SOS, without the name | `SosAppTest.hiddenWhileTheSosStandsItStaysWithoutTheName` |
