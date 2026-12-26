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
| The same on the narrowest phone, lying down, with large text, on a tablet | every word is whole | new | `CallWordsTest.aPausedPictureIsSaidOnTheNarrowestPhone`; `CallWordsTest.aPausedPictureIsSaidLyingDown`; `CallWordsTest.aPausedPictureIsSaidInLargeText`; `CallWordsTest.aPausedPictureIsSaidOnATablet` |
| Somebody mutes while their picture rests | it is not announced as "camera on" by that | new | `CallTest.onAWeakLineThePictureRestsAndTheVoiceStays` |
| A voice call on a weak line, then the camera is turned on | it is tried at once and rests again if the line cannot carry it; turned off it is "camera off", not "paused" | new | `CallTest.aWeakLineInAVoiceCallChangesNoPicture`; `WeakLineTest.whoTurnsTheCameraOnIsTriedAtOnce` |
| Three in a call, one has a weak line | only that one goes without the picture | new | `CallTest.inAGroupOnlyTheWeakLineRests` |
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
