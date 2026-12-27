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
| 1.4 A network that only lets port 443 through | voice calls get the small relay there; a video call finds no way and says so | better possible | `CallTest.aVoiceCallThatFindsNoWayGetsTheSmallRelay`; `CallTest.aVideoCallNeverAsksForTheSmallRelay` |
| 2.1 The app was swiped away, or the phone slept for days | Google's wake-up brings the call | right | e2e:asleep |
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
| A video call finds no way | it never uses the small relay, whose month would be gone with it | new | `CallTest.aVideoCallNeverAsksForTheSmallRelay` |
| A call that connects | asks for nothing more | right | `CallTest.aCallThatConnectsNeverAsksForTheSmallRelay` |
| The key of the small relay works only minutes after it was made | it is made ahead on every new day and lasts two days, longer than any call | new | `relays.test.ts: on a new day the reserve is made before anybody calls`; `relays.test.ts: the reserve is only given when it is asked for, was made ahead, and is not made anew for every call` |
| The small relay's month is used up, or its provider does not answer | the call goes on looking for the direct ways; nobody is asked again and again | new | `relays.test.ts: the reserve stops at its count, when Metered says the month is nearly used up, and when Metered fails` |
| A wrong password is entered | every deployment tries it and says so; it holds nothing back | new | `relays.test.ts: knows a good password from a wrong one and from a relay that is silent` |
| Two real networks that do not let phones reach each other | the first relay carries the call | new | PHONE: needs two such networks; the relay itself gave places over UDP and TCP on 27 December 2026 |
