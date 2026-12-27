# Edge cases: a weak line in a call, video only on Wi-Fi, relays

Reviewed 27 December 2026 on branch `bigcalls`. Paths are under `android/app/src/main/java/app/relay/` and `cloud/`.
"New": there was nothing of it before.

## A weak line

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| A little loss, or a relay far away with a long delay | nothing changes, the picture stays whole | right | `WeakLineTest.aGoodLineChangesNothing` |
| One bad moment (a lift, a bridge) | nothing changes; only two bad looks one after the other count | right | `WeakLineTest.oneBadMomentIsNone` |
| The line stays bad | the picture gets smaller in two steps and then rests, the voice goes on; after 15 good seconds it comes back step by step | new | `WeakLineTest.thePictureGetsSmallerInStepsThenRestsAndComesBack`; `two:weak` |
| The line is very bad at once | the picture rests at the second look, without the steps between | new | `WeakLineTest.aVeryBadLineRestsAtOnce` |
| Little fits through although nothing is lost | the picture keeps to what fits; under 80 kbit/s it rests, so that the voice has the room | new | `WeakLineTest.aNarrowLineLeavesRoomForTheVoice` |
| A line at the edge: good without the picture, bad with it | it is tried less and less often, at most once a minute, instead of coming and going | new | `WeakLineTest.onALineAtTheEdgeItDoesNotComeAndGoAllTheTime` |
| My picture rests | my camera goes on, my small picture is darkened and a line says why; the other page says "Weak connection, picture paused" and keeps its buttons | new | `CallTest.onAWeakLineThePictureRestsAndTheVoiceStays`; `CallWordsTest.aPausedPictureIsSaid` |
| My picture rests while their video fills my screen and the buttons have stepped aside | the buttons come back with the words and stay eight seconds, long enough to be read | wrong: seen on two phones, the words stood on a panel nobody saw | `CallWordsTest.somethingNewAboutTheCallBringsTheButtonsBack` |
| The same on the narrowest phone, lying down, with large text, on a tablet | every word is whole; lying down the reason stands beside the face; the names of a group stand above the buttons | new | `CallWordsTest.aPausedPictureIsSaidOnTheNarrowestPhone`; `CallWordsTest.aPausedPictureIsSaidLyingDown`; `CallWordsTest.aPausedPictureIsSaidInLargeText`; `CallWordsTest.aPausedPictureIsSaidOnATablet` |
| Somebody mutes while their picture rests | it is not announced as "camera on" by that | new | `CallTest.onAWeakLineThePictureRestsAndTheVoiceStays` |
| A voice call on a weak line, then the camera is turned on | it is tried at once and rests again if the line cannot carry it; turned off it is "camera off", not "paused" | new | `CallTest.aWeakLineInAVoiceCallChangesNoPicture`; `WeakLineTest.whoTurnsTheCameraOnIsTriedAtOnce` |
| Three in a call, one has a weak line | only that one goes without the picture | new | `CallTest.inAGroupOnlyTheWeakLineRests` |
| One phone has this version, the other 1.1.0; either of them rings, for the voice or with a picture | the other one rings, answers, and they are connected | right | `e2e:bothways` after `older:update`; both apps share one virtual phone there, so Android holds one of the calls and no picture is seen to run |
| The same on two phones, each with one of the versions | both pictures run, whoever rings | right | two:old, as `two:older51980190964,old` |
| Who is called has two phones and answers on one | the other falls silent; it no longer ends the call with a "hangup" of its own | wrong, also in 1.1.0 | `CallTest.answeredOnOnePhoneTheOtherStopsRinging` |
| Declined on one of two phones | the other falls silent too, whoever calls is told "Declined", and no missed call is left | right | `CallTest.declinedOnOnePhoneItRingsOnNeither` |
| Whoever calls hangs up while both phones ring | both fall silent, each keeps a missed call | right | `CallTest.hungUpWhileItRingsBothPhonesFallSilent` |
| Somebody rings from one phone and again from their other one, then ends it there | that end counts | new | `CallTest.theEndCountsFromThePhoneThatRangLast` |
| The phone in the call loses its line, finds it again, and hangs up later | the call ends for both | right | `CallTest.afterALostLineTheEndStillCounts` |
| In a group somebody comes back on the same phone or on their other one | each seat belongs to the phone that sits in it; the one left behind ends nothing | new | `CallTest.everySeatOfAGroupKnowsItsPhone` |
| An address of this phone is found while the last ones are just being sent | it goes out after them; the two phones do not wait for one that is never told | wrong since the first version: it stayed behind until another was found, and a connection between pretended phones did not come. That it also kept real calls over a relay from connecting, whose address is found late, is reasoning and was not measured | `CallTest.anAddressFoundWhileOthersAreSentIsToldToo` |
| Somebody leaves a group call and comes back while addresses of the old connection are still being collected | they end with the old connection; the new one tells its own | wrong: they were told as the new one's, and the new one's own could stay behind | `CallTest.anAddressOfTheLastConnectionIsNotToldAsOneOfTheNext` |
| Somebody leaves a call of their group and calls the group again at once, before anybody could tell their phone that it goes on | they come back into the same call | wrong: a second call rang everybody | `CallTest.everySeatOfAGroupKnowsItsPhone` |
| Who calls has a second phone lying idle | it says nothing; and when it is one of version 1.1.0 that says "hangup", nobody takes it for the end | wrong, also in 1.1.0 | `CallTest.whoCallsMayHaveASecondPhone` |
| An installed app of version 1.1.0 is in the call | it reads "camera off", for it knows no other word | right | the signal says camera off: `CallTest.onAWeakLineThePictureRestsAndTheVoiceStays` |
| A phone in the street: Wi-Fi at its edge, a train | the steps as above | new | PHONE: a virtual phone has no antenna; the loss there is made (`two:weak`) |

## Video only on Wi-Fi

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| The phone leaves the Wi-Fi in a video call | the camera stops, the others are asked for no picture and are told; back on Wi-Fi both pictures come by themselves | new | `CallTest.videoOnlyOnWifi`; `two:wifi` |
| A video call begins on mobile data | it begins with the voices; the camera starts on Wi-Fi | new | `CallTest.aVideoCallBegunOnMobileDataWaitsForWifi` |
| The person touches Video while it waits | the camera stays off, also on Wi-Fi | new | `CallTest.aVideoCallBegunOnMobileDataWaitsForWifi` |
| The phone finds its Wi-Fi in a pocket | nobody looks at the page, so nothing is filmed until somebody does | new | `CallTest.theCameraWaitsUntilSomebodyLooks` |
| On hold when the Wi-Fi comes or goes | on hold nobody is filmed; afterwards the network decides | new | `CallTest.theCameraComesBackOnlyAfterTheHoldAndOnWifi` |
| The screen is to be shared on mobile data | it is said before Android asks its own question | new | `CallTest.videoOnlyOnWifi` |
| The other phone has version 1.1.0 | its picture still comes: that version does not know the word | better possible | CANNOT: an installed app cannot be taught; it goes with the next update |
| The choice on every kind of screen | one switch with one sentence | new | `CallLooksTest.theChoicesAboutCalls`; `CallLooksTest.theChoicesAboutCallsOnTheNarrowestPhone`; `CallLooksTest.theChoicesAboutCallsInLargeText` |

## A list of edge cases for calls from phone to phone, gone through line by line

A list from an earlier project (26 December 2026). What other lists cover already is named here once more, with its test.

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| 1.1 Both phones behind the address sharing of their providers | direct where it can be, else through the relay; without one it is said in plain words | right | `CallTest.networksThatCannotMeetAreNamed`; `relays.test.ts: gives ExpressTURN first, in the form the installed apps read, and counts it` |
| 1.2 The way breaks after minutes | looked for anew for 30 seconds; the call stays open | right | `CallTest.lostConnectionComesBack`; `CallTest.lostConnectionEndsAfterAWhile` |
| 1.3 One phone has only the newer kind of address, the other only the older | WebRTC offers both kinds by itself, the relay stands between them | right | PHONE: needs a network that only has the newer kind |
| 1.4 A network that lets no UDP through | the relay also answers over TCP | right | PHONE: needs such a network; the relay gave a place over TCP on 27 December 2026 |
| 1.4 A network that only lets port 443 through | the small relay answers there; it only carries voices, so a video call goes on with them and says why | new | `CallTest.aVoiceCallThatFindsNoWayGetsTheSmallRelay`; `CallTest.aVideoCallWithoutAnotherWayGoesOnWithTheVoices` |
| 2.1 The app was swiped away, or the phone slept for days | Google's wake-up brings the call | right | e2e:asleep |
| WebRTC's own thread stands while the call changes or closes a connection | hanging up would wait with it | known limit, as in 1.1.0; nothing in our code is known to cause it | CANNOT: moving the closing to another thread is a risk for calls of two |
| 2.1 The app was ended by force | Android lets nothing of it run until it is opened | right | CANNOT: Android itself forbids it, and the app promises nothing else |
| 2.2 The phone is locked during a call | the call goes on: its service is announced to Android for phone, microphone and camera | right | leaving the app in a video call: two:states; PHONE: whether every maker keeps the camera running under a locked screen |
| 2.3 Battery saving, makers that end apps | the start asks to be left out of it | right | PHONE: shows only on phones of those makers |
| 2.4 Another app takes the microphone | the call goes on, it is said, and the microphone is taken back when it is free | right | `CallTest.whoCannotBeHeardIsToldAndTheCallGoesOn`; `MicrophoneTest.aRefusedMicrophoneIsAskedForAgainAndRunsWhenItIsFree` |
| 2.5 A headset comes or goes | the way of the sound follows it; one that was chosen by hand stays | right | `CallTest.theWayOfTheSoundThatWasChosenStays`; PHONE: a real headset |
| 2.6 The camera is refused, taken or lost | the call goes on with the voice and says why | right | `CallTest.aWaitingVideoCallWithoutTheCameraSaysSo`; `CallTest.videoCallShowsBothPictures`; `CallLooksTest.aRefusedCameraOrMicrophoneIsSaidWithTheWayToTheSettings` |
| 2.7 A call comes in during a call | it rings softly inside; end one and answer the other, or decline: the caller hears busy | right | `CallTest.aSecondCallWaits`; `CallTest.busyPhone`; `CallTest.aWaitingCallNotAnsweredIsBusy` |
| 3.1 A slow line | smaller in steps, then only the voice, then "reconnecting" | new | `WeakLineTest.thePictureGetsSmallerInStepsThenRestsAndComesBack` |
| 3.2 Loss while the connection stands | loss, delay and what still fits through decide. Uneven arrival, dropped pictures and patched sound are not looked at besides: they follow from these three, and only the other side sees them | right | `WeakLineTest.aVeryBadLineRestsAtOnce`; `WeakLineTest.aNarrowLineLeavesRoomForTheVoice` |
| 3.3 Echo from the loudspeaker, noise, a low voice | the phone's own treatment where it has one, else that of WebRTC | right | PHONE: an echo needs a real loudspeaker and a real microphone |
| 3.4 One has a fast line, the other a slow one | every connection is looked at by itself, in its own direction | new | `CallTest.inAGroupOnlyTheWeakLineRests` |
| 3.5 Mobile data costs | less data, no camera, video only on Wi-Fi | new | `CallTest.lessDataLowersTheRates`; `CallTest.videoOnlyOnWifi` |
| 4.1 Both call each other at the same moment | one call comes of it | right | `CallTest.bothCallAtOnce` |
| 4.2 Nobody answers, or the caller gives up | it stops by itself and stands as missed | right | `CallTest.nobodyAnswers`; `CallTest.callerGivesUp` |
| 4.3 Two phones of one person ring, one is answered | the other falls silent, with no missed call and no second connection; the call goes on | wrong: about every second such call broke off at once | `CallTest.answeredOnOnePhoneTheOtherStopsRinging` |
| 4.4 Words of a call arrive in the wrong order | they go out one after the other and need no numbers; only "missed" travels another way, and a ring after it stays silent | right | `CallTest.aRingThatComesAfterItsOwnEndRingsNowhere` |
| 4.5 The service goes away during a call | the talk goes on; who is left alone after a hang-up notices within half a minute | right | `CallTest.theCallOutlivesTheService` |
| 4.6 From Wi-Fi to mobile data in the middle of a call | the call stays open while the new way is found | right | two:wifi; `CallTest.lostConnectionComesBack` |
| 5 The other phone sees the internet address | "Hide my internet address": only through the relay, or no call at all | right | `CallTest.aHiddenAddressNeverCallsWithoutARelay` |
| 5 False calls, calls of strangers, a call played back later | every word of a call is encrypted and signed for one phone; only contacts ring; a known or old call rings no more | right | `CallTest.aBlockedPersonsCallRingsNowhere`; `CallTest.aRingThatComesAfterItsOwnEndRingsNowhere` |
| 6 A relay is not there | the next one of the list; without any the direct way is tried and the reason is said | new | `relays.test.ts: the reserve stops at its count, when Metered says the month is nearly used up, and when Metered fails`; `CallTest.networksThatCannotMeetAreNamed` |

## Relays

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| Several relays are set up | ExpressTURN first, then Cloudflare; the answer keeps the form that version 1.1.0 reads | new | `relays.test.ts: gives ExpressTURN first, in the form the installed apps read, and counts it` |
| Somebody without an account asks, or only one half of the secrets is set | nothing is given out; no page of the operator repeats the password | right | `relays.test.ts: gives nothing to who is not signed in, and nothing when only one half is set` |
| A voice call finds no way, not even through the first relay | after nine seconds the small relay is asked for, once; the call then carries only voices and says so | new | `CallTest.aVoiceCallThatFindsNoWayGetsTheSmallRelay` |
| A video call finds no way but the small relay | it goes on with the voices, both are told why; no picture goes over it in either direction, whatever the other app is | new | `CallTest.aVideoCallWithoutAnotherWayGoesOnWithTheVoices`; `CallWordsTest.aPausedPictureIsSaid` |
| A better way appears during such a call | looked for every minute; when it has held for five seconds the pictures come back by themselves | new | `CallTest.thePicturesComeBackOnABetterWay` |
| The better way is gone again | the pictures rest again | new | `CallTest.thePicturesComeBackOnABetterWay` |
| The camera is touched while it waits | it stays off, also on a better way | new | `CallTest.aVideoCallWithoutAnotherWayGoesOnWithTheVoices` |
| A call that connects | asks for nothing more | right | `CallTest.aCallThatConnectsNeverAsksForTheSmallRelay` |
| The key of the small relay works only minutes after it was made | it is made ahead on every new day and lasts two days, longer than any call | new | `relays.test.ts: on a new day the reserve is made before anybody calls`; `relays.test.ts: the reserve is only given when it is asked for, was made ahead, and is not made anew for every call` |
| The small relay's month is used up, or its provider does not answer | the call goes on looking for the direct ways; nobody is asked again and again | new | `relays.test.ts: the reserve stops at its count, when Metered says the month is nearly used up, and when Metered fails` |
| A wrong password is entered | every deployment tries it and says so; it holds nothing back | new | `relays.test.ts: knows a good password from a wrong one and from a relay that is silent` |
| Two real networks that do not let phones reach each other | the first relay carries the call | new | PHONE: needs two such networks; the relay itself gave places over UDP and TCP on 27 December 2026 |

## One picture, encoded once for all

| Case | What should happen | Before | Proof |
|---|---|---|---|
| Seven people get the same picture | one encoder makes it once, and each connection gets the same bytes | better possible | `OnceTest.sevenPeopleOneEncoder` |
| A call of two | it keeps an encoder of its own, exactly as before | right | `CallTest.onlyALargerCallSharesOneEncoder` |
| Somebody joins while the others are talking | the first picture they get can be read; the others notice nothing | new | `OnceTest.whoComesLaterBeginsWithAPictureThatCanBeRead` |
| Several lines lose something at the same time | one key picture helps them all; a line that keeps losing cannot ask for one with every picture | new | `OnceTest.whoLostSomethingIsHelpedOnceForAll` |
| The encoder cannot keep up | pictures are left out for everybody, and nobody gets one that builds on a picture they never had | new | `OnceTest.aSlowEncoderLeavesPicturesOutForAll` |
| Some get a small picture, some a large one, one speaks another kind | one encoder for each size and kind | new | `OnceTest.anotherSizeOrKindHasItsOwnEncoder` |
| The last one leaves, or a connection changes its settings | the encoder is given back a moment after the last one; a change of settings does not start it anew | new | `OnceTest.theEncoderStaysWhileSomebodyNeedsItAndGoesWithTheLast` |
| The chip does not work, or stops working | after two new starts each connection has an encoder of its own again | new | `OnceTest.whenItDoesNotWorkEachHasItsOwnAgain` |
| One line is much slower than the others | the rate follows it down to half of the best, not further | new | `OnceTest.theRateFollowsTheSlowerLineButNotBelowHalf` |
| People come and go while it films | everybody gets pictures they can read, and there is no second encoder left over | new | `OnceTest.peopleComeAndGoWhileItFilms` |
| The picture comes out with an odd size (a third of 1280 is 427, with 3 people 853) | the last column or row is cut off, nothing is squeezed, and it is still encoded once for all | wrong: with 3, 8 and more people each connection got an encoder of its own again | `OnceTest.anOddSizeIsEncodedOnceToo`; trial:see |
| One connection stands still while it takes its picture, and others close at that moment | the others close at once; the encoder is given back when the last one is gone | new | `OnceTest.whoLeavesWaitsForNobodyElse` |
| A connection never says how it is, because its answer is lost while it closes | after three seconds the clock of the call goes on and asks that one again later; the others are looked after as before | wrong: everything the clock does stood still for all | `ManyTest.aLineThatNeverAnswersHoldsNothingUp` |
| WebRTC's own thread stands, and a connection is asked how it is | the question is put from elsewhere: whoever asked goes on after three seconds, and no second question is put behind it | wrong: the limit began only after the question, which itself waited for ever | trial:knot |
| WebRTC tells something while the phone is busy | it is only handed over: nothing waits on that thread, and no connection is asked from there | right | `ManyTest.whatWebRtcTellsIsOnlyHandedOver`; trial:knot |
| Heat and battery in a long call of many | less work than an encoder for each | better possible | PHONE: a virtual phone has neither a chip for pictures nor a battery |

## Up to 32 voices, up to 8 pictures

| Case | What should happen | Before | Proof |
|---|---|---|---|
| Thirty-two people talk | every phone has a connection to every other one, whoever makes the offer | not possible, six at most | `ManyTest.thirtyTwoPeopleTalk`; `ManyTest.thirtyTwoPeopleTalkAlsoWhenTheOthersBegin` |
| One more wants to come in | they hear that the call is full, the others notice nothing; when somebody leaves there is room | right with six | `ManyTest.theThirtyThirdHearsThatItIsFull` |
| An app of version 1.1.0 is in the call | it stays at six people, for that app sends the seventh away; without it there is room again | new | `ManyTest.withAnOlderAppItStaysAtSix` |
| An app of version 1.1.0 answers a call that is larger already | it hears "full"; its own "full" throws nobody out | new | `ManyTest.anOlderAppCannotBreakALargeCall` |
| This phone is the one too many | it says so, and whoever began to connect hears that it left | better possible: the others waited half a minute | `ManyTest.whoComesTooLateHearsIt` |
| Eight people with pictures | each films, and nobody's picture is held back | not possible, four at most | `ManyTest.eightPeopleSeeEachOther` |
| A ninth person comes into a call with pictures | the cameras wait and say why, the voices go on, the pictures come back by themselves when there are fewer | new | `ManyTest.withTheNinthPersonThePicturesWait` |
| An app of version 1.1.0 is the fifth in a call with pictures | pictures of up to four, as before, and the page says why | new | `ManyTest.withAnOlderAppPicturesStayAtFour` |
| A group is told of a call that goes on | whoever is not in it can join while there is room, also when an older app in the call keeps it to six | new | `ManyTest.aCallThatGoesOnSaysHowManyItHolds` |
| Most people in a large call are silent | their phones ask each other to send almost nothing in that time | new | `ManyTest.theSilentAreAskedToSendNothing` |
| Too many people for sharing a screen | the page says how many it works with, and names an older app as the reason | better possible | `OutsideEdgesTest.sharingThatCannotBeginIsSaid` |
| More people | nobody gets more bits than with fewer people, and all pictures together stay below 1.8 Mbit/s | new | `WeakLineTest.everyStepIsLessAndTheVoiceIsNeverTouched` |
| Thirty-two real phones in one call | the same | new | PHONE: nobody has 32 phones here; the logic is tried with pretended members |

## Only what is seen, and the page of a call of many

| Case | What should happen | Before | Proof |
|---|---|---|---|
| Somebody does not show my picture: their page is covered, or another one stands in its place | my phone sends them none, the others get it as before, and no page says anything about it | sent all the time | `ManyTest.aPictureThatIsNotSeenIsNotSent` |
| My page is covered for more than three seconds | each of the others is asked for nothing; when I come back they are asked at once | new | `ManyTest.onlyWhatIsShownIsAskedFor` |
| My page shows their picture small, or large | they are asked for that size, in steps, and nothing is said while the buttons come and go | only at a game table | `CallWordsTest.thePageSaysWhatItShows`; `ManyTest.onlyWhatIsShownIsAskedFor` |
| An older app in the call | it is asked for nothing new and sends as before | right | `ManyTest.onlyWhatIsShownIsAskedFor` |
| A call of two | nothing changes: the picture is there at once when somebody comes back to the page | right | `CallTest.aCallOfTwoIsNotAskedForLess` |
| Thirty-one names on the page | a few stand there, whoever speaks among them, and "more" shows all with what they are doing | they ran over the page | `CallWordsTest.manyPeopleHaveRoom`; `ManyTest.whoSpeaksStandsInFront` |
| Five to eight pictures | every part is whole between the name and the buttons, and they take the page when the buttons step aside | the last row was behind the buttons | `CallWordsTest.manyPeopleHaveRoom` |
| The same on the narrowest phone, lying down, with large text, on a tablet | the same, by day and by night | new | `CallWordsTest.manyPeopleHaveRoomOnTheNarrowestPhone`; `CallWordsTest.manyPeopleHaveRoomLyingDown`; `CallWordsTest.manyPeopleHaveRoomInLargeText`; `CallWordsTest.manyPeopleHaveRoomOnATablet` |
| Many names on a small phone, or large text | the large face gets smaller or steps aside; it never stands on a name | wrong: it covered the second row of names on the smallest phone | `CallWordsTest.manyPeopleHaveRoomOnTheNarrowestPhone` |
| Large text over the small pictures of eight people | the face keeps clear of the name, and the name of who is muted is whole | wrong: both | `CallWordsTest.manyPeopleHaveRoomInLargeText` |

## A phone that passes on for two others

The part by itself (`calls/Passer.kt`), with pretended phones and real UDP ports.

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| Two people of a call find no way to each other, a third reaches both | the third passes their sealed packets on, byte for byte, in both directions; WebRTC only sees one more address | new | `PasserTest.whatOneSaysReachesTheOtherByteForByte` |
| Both look for a way at the same moment, with five others who reach one or both of them | both end up with the same helper, and nobody else is kept busy | new | `PasserTest.bothSeekAtOnceAndMeetAtTheSamePhone` |
| Only one of the two looks for a way | nothing is passed on until the other one looks too; then it goes at once | new | `PasserTest.oneWaitsUntilTheOtherSeeksToo` |
| The questions or the answers are lost | asked again after half a second, one, then every two | new | `PasserTest.lostQuestionsAreAskedAgain` |
| A line that loses every third packet | the way stays | new | `PasserTest.aLineThatLosesEveryThirdPacketIsEnough` |
| Nobody answers for ten minutes | asked less and less often, at most once a minute | new | `PasserTest.withoutAnAnswerItIsAskedLessAndLess` |
| Whoever passes on leaves the call | the next one takes over and WebRTC keeps its port; with nobody left the address is taken back after a few seconds | new | `PasserTest.whenWhoPassesOnLeavesTheNextTakesOver` |
| Whoever passes on falls silent (the app hangs, the line is gone) | noticed after five seconds, the next one takes over | new | `PasserTest.whenWhoPassesOnFallsSilentTheNextTakesOver` |
| Only one of the two loses the helper | the other one follows to the next helper | new | `PasserTest.whenOnlyOneOfTheTwoLosesItBothMove` |
| A helper on mobile data or with a low battery | says no and is asked again later | new | `PasserTest.whoDoesNotWantToIsNotUsed` |
| A helper gets a low battery while it helps | stops within a second and says so to both; the next one takes over | new | `PasserTest.whoNoLongerWantsToSaysSoToBoth` |
| Nobody reaches both | no way and no address; as soon as somebody reaches both it goes | new | `PasserTest.withNobodyWhoReachesBothThereIsNoWay` |
| Somebody is reached only through a third phone | never counts as reached: nothing is passed on twice | new | `PasserTest.whoIsReachedThroughSomebodyIsNotReached` |
| More comes than 300 kbit/s | the rest is dropped, for each pair and each direction by itself | new | `PasserTest.theLimitHoldsInEachDirection` |
| Voice and picture together are too much | the picture loses packets, the voice none | new | `PasserTest.whenItIsTooMuchTheVoiceGoesFirst` |
| Three pairs ask the same phone | two are helped, the third hears no; when a place is free it gets it | new | `PasserTest.onePhoneHelpsTwoPairsAndNotAThird` |
| Broken, foreign, forged or too large packets | dropped; nobody can speak for somebody else, and nothing of it reaches WebRTC | new | `PasserTest.brokenAndForgedPacketsChangeNothing` |
| Somebody asks who is not in the call, or is asked for | gets no word, and nobody gets a way to them | new | `PasserTest.whoIsNotInTheCallIsNeverServed` |
| Another device in the network sends to the port | dropped: only this phone's own addresses count | new | `PasserTest.aPacketFromAnotherAddressIsDropped` |
| The phone has Wi-Fi and mobile data at once | WebRTC tries both; every answer goes to the port that asked, sound to the one in use | new | `PasserTest.anAnswerGoesToThePortThatAsked` |
| The network changes and the address of the port is gone | a new port at the new address, the old one is closed; the other end notices nothing | new | `PasserTest.thePortFollowsTheNetwork` |
| The phone has no address, or Android does not say it | the call is told that there is no way, and it is tried again | new | `PasserTest.aPhoneWithoutAnAddressSaysSo` |
| Which address is taken | one of a network that is up, never the loopback one, the older kind first | new | `PasserTest.theAddressesOfThisComputer` |
| WebRTC has no port of that kind of address | after ten seconds the other kind is taken | new | `PasserTest.whenWebrtcIsNotHeardTheOtherKindOfAddressIsTried` |
| An app that does not know this is in the call | it gets a few hellos in two minutes and is asked for nothing | new | `PasserTest.anOlderAppIsNotPestered` |
| A direct way is found, and later lost again | the port is closed and the helper is free; the next time there is a new address, also when both come in one breath | new | `PasserTest.whoIsDroppedCanBeSoughtAgain` |
| The own name, none, or one that is too long | ignored | new | `PasserTest.namesThatCannotBeAreIgnored` |
| The line breaks in the middle of sending | that packet is lost, the rest goes on | new | `PasserTest.aLineThatBreaksWhileSendingEndsNothing` |
| Two hundred thousand packets at once | one thread and a fixed number of waiting packets, the rest is dropped; afterwards it works as before | new | `PasserTest.aFloodNeedsNoMoreRoomAndNoMoreThreads` |
| The call ends | the others hear it, every port is free, the thread has ended, later calls do nothing | new | `PasserTest.closingGivesEverythingBackAndTellsTheOthers` |
| Calls from many threads, and closed by several at once | nothing hangs, nothing is left over | new | `PasserTest.callsFromManyThreadsAtOnce` |
| Two real networks that do not let phones reach each other, and a third phone | WebRTC takes the port as one more address of the other one | new | PHONE: needs such networks and the real WebRTC; here WebRTC is a pretended UDP port |
| In a call of more than two, two phones do not reach each other for six seconds | both look for somebody between them, and the list of people says through whom they are reached | wrong: they never heard each other | `ManyTest.whoIsNotReachedIsReachedThroughSomebodyElse`; trial:help |
| They reach each other straight again | after five seconds the phone between them is let go | new | `ManyTest.whoIsNotReachedIsReachedThroughSomebodyElse` |
| A phone on mobile data, with a low battery, or behind the relay is asked to pass on | it says no | new | `ManyTest.onlyAPhoneThatLosesNothingPassesOn` |
| A call of two | nothing of this is opened | right | `ManyTest.twoPeopleNeedNobodyBetween` |
| Whoever passes on wants to listen | it only has packets that are sealed for the two others | new | trial:help |
| WebRTC does not say yet which way it took to somebody who is reached through a third phone | nobody is let go and nothing is passed on over that line, until it is known | wrong: counted as straight, the only way was cut after five seconds | `ManyTest.aWayThatIsNotKnownYetCutsNothing`, `ManyTest.overAWayThatIsNotKnownYetNothingIsPassedOn` |
| Pictures to somebody who is reached through a third phone | small enough to fit through there beside the voice; the others keep theirs | wrong: too large, most of it was thrown away | `ManyTest.thePictureFitsThroughThePhoneBetween` |
| Somebody hangs up while a third phone passes on for them | it hears the goodbye before the lines close, and the microphone is off at once | wrong: the lines were closed first | `ManyTest.theGoodbyesAreSaidBeforeTheLinesClose` |

## A phone that does not keep up with many pictures

| Case | What should happen | Before | Proof |
|---|---|---|---|
| Most pictures stutter at the same moment though nothing is lost on the way, for two looks | it asks for half the size, then for a quarter | new | `ManyTest.aPhoneThatDoesNotKeepUpAsksForLess` |
| That is not enough | four pictures at a time, whoever speaks among them; the page says why, the voices go on | new | `ManyTest.aPhoneThatDoesNotKeepUpAsksForLess` |
| One picture of many stutters, or a single one | nothing changes: that is the doing of its sender, or of the line | new | `EffortTest.whoKeepsUpLosesNothing` |
| One bad moment | nothing changes | new | `EffortTest.oneBadMomentIsNone` |
| It keeps up again | step by step back to all pictures, later each time that it did not last | new | `EffortTest.backStepByStepAndLaterWhenItDoesNotLast` |
| Android says that the phone is too hot | the same steps, whatever comes | new | `EffortTest.aHotPhoneAsksForLessWhateverComes` |
| The page is left while pictures are small | nothing comes, so nothing is known: the step stays until pictures come again | new | `EffortTest.whileNothingComesNothingIsKnown` |
| Somebody's picture rests because of this | their face and their name stand there, no picture that stands still | new | `CallWordsTest.whosePictureRestsHereHasAFace` |
| Real decoders that are too slow, a phone that really gets hot | as above | new | PHONE: needs a weak phone and seven others |
