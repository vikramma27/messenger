# Edge cases: the listening room

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Somebody is invited, and the music is running already | nothing plays on their phone before they join; then it begins at the right place | `ListensTest.anInvitationPlaysNothingUntilItIsTaken`, `ListenAppTest.anInvitationIsToldAndNothingPlaysBeforeJoining` |
| Android 8 and 9: the length of a sound or a film | it was read and then lost, because the reader was closed in a way that only newer Androids know: a sound stood there with 00:00 | `LengthsTest.anErrorInsideComesOutAsItIs`, `LengthsTest.theSecondIsAskedWhenTheFirstKnowsNothing`, `LengthsTest.nobodyKnows` |
| Both press at the same moment | the later press by the service's clock counts, in the same millisecond the name of the phone: the same on both | `ListensTest.eitherMayPressAndTheLaterPressCounts`, `ListensTest.inTheSameMillisecondTheNameDecides` |
| Somebody presses play right after joining | the answer to the joining does not undo it | `ListensTest.aPressRightAfterJoiningCounts` |
| A headset is connected in the middle of a call | the app asks then whether these are headphones | `ListenAppTest.besideACallItIsHeardOnlyThroughHeadphones` |
| Music is added while the room rests in the middle of a track | the place is kept, the new track waits in the list | `ListensTest.addingMusicKeepsThePlaceOfARestingRoom` |
| Both open a room at the same moment | one room remains, the other person is invited to it | `ListensTest.twoRoomsOpenedAtOnceBecomeOne` |
| A track ends | both go to the next one at the same moment without a message; after the last one it rests | `ListensTest.oneTrackFollowsTheOtherAndTheListIsTheSame` |
| The clock of one phone is wrong | the phones measure each other; the clock of the phone does not count | `ListensTest.theOtherClockIsMeasured`, `ListensTest.twoPhonesPlayTogether` |
| A network that is slower in one direction | it is less exact, and the promised accuracy says so | `ListensTest.overASlowLineTheGuessIsWorseAndItSaysSo` |
| The sound drifts, or a phone cannot keep up | a little is made up by speed, much by one jump, and jumps become rarer | `ListensTest.aLittleBesideItIsMadeUpBySpeedAndMuchByOneJump` |
| The file has not arrived yet | the page says so; it begins by itself at the right place | `ListensTest.aFileThatHasNotComeIsWaitedFor` |
| The file is damaged or of an unknown kind | said on both phones; whoever can play it goes on | `ListensTest.aDamagedFileSaysSoAndTheOtherOneHears`, `ListenAppTest.aDamagedFileIsNamedAndTheOtherOneGoesOn` |
| One is offline while somebody presses | the presses arrive later and the last one counts | `ListensTest.anInvitationWaitsForWhoIsOffline` |
| One leaves | the other one hears on; coming back is possible; the last one closes the room | `ListensTest.whoLeavesCanComeBackAndTheLastOneClosesIt`, `ListenAppTest.notNowIsToldAndLeavingEndsTheSound` |
| The app is ended in the middle | nothing plays by itself at the next start, the other one is told, coming back is possible | `ListensTest.anEndedAppIsOutOfTheRoomAndCanComeBack` |
| Nobody presses anything for three hours | the room closes on both phones | `ListensTest.afterThreeHoursWithoutAPressItCloses`, `ListenAppTest.afterHoursItClosesByItself` |
| The headphones are pulled out | silent at once, and paused for both; in a call only silent | `ListenAppTest.headphonesPulledOutRestForBoth`, `ListenAppTest.besideACallItIsHeardOnlyThroughHeadphones` |
| Another app plays for a moment, or for good | silent and back at the right place; or paused for both | `ListenAppTest.anotherSoundTakesItForAMomentOrForGood` |
| A call with each other without headphones, or over a Bluetooth loudspeaker | silent on this phone: the microphone would hear it. The app asks once whether these are headphones | `ListenAppTest.besideACallItIsHeardOnlyThroughHeadphones` |
| A call with somebody else | paused for both, and it does not begin again by itself | `ListenAppTest.aCallWithSomebodyElseRestsIt` |
| The other one has an older app | the page says so and no room stays open | `ListensTest.anOlderAppIsNoticed`, `ListensTest.aNewAppIsNeverTakenForAnOldOne`, `ListenAppTest.anOlderAppIsNamedAndNoRoomIsLeft` |
| A hidden chat | neither the invitation nor the media controls name the person or the music | `ListenAppTest.aHiddenChatSaysNothingOutside` |
| Somebody is blocked in the middle of it, or the chat is deleted | the room is over and nothing of it stays | `ListenAppTest.aBlockedPersonIsInNoRoom`, `ListensTest.strangeSignsChangeNothing` |
| A changed app sends presses from the future, unknown tracks or strange names | they change nothing | `ListensTest.strangeSignsChangeNothing` |
| A small screen with large letters | everything can be reached | `ListenAppTest.onASmallPhoneWithLargeLettersEverythingIsReached` |
