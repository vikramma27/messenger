# Edge cases: how loud the app is, and the lock of the assistant

Reviewed 28 December 2026 on branch `sound15`. Paths are under `android/app/src/main/java/app/relay/`. Both are new; "wrong" was wrong before.

## Loudness of notifications

| Case | What happens | Closed by |
|---|---|---|
| Nobody has moved anything, or the settings come from an older app | every sound is as loud as before, no channel is made anew | `VolumeTest.nothingChangesBeforeSomethingIsMoved`; `VolumeTest.oldSettingsKnowNothingOfIt` |
| Messages are put to a part | every kind of notification gets a new channel with a quieter copy of its own sound, the old one goes | `VolumeTest.everyNotificationGetsAQuieterSound`; `volume:loud` |
| Somebody has changed importance or vibration in Android's page | the new channel keeps it | `VolumeTest.everyNotificationGetsAQuieterSound` |
| Somebody has chosen another sound in Android's page | the copy is made of that sound | `VolumeTest.aSoundChosenInAndroidStaysChosen` |
| Silent is chosen as the sound | it stays silent at every loudness | `VolumeTest.silentStaysSilent` |
| A chat with a sound of its own | it is made quieter too, and keeps its sound | `VolumeTest.aChatWithItsOwnSoundToo` |
| The sound cannot be read or decoded | nothing changes, the bead goes back, and it is said | `VolumeTest.whatCannotBeMadeQuieterIsSaid`; `VolumeTest.whatDidNotWorkGoesBack` |
| The phone's own sound becomes another one | the next notifications have a copy of the new one | `VolumeTest.anotherSoundOfThePhoneIsHeard` |
| The copy is gone from the phone's storage | it is made when Android asks for it | `VolumeTest.theCopyIsThereWhenAndroidAsks` |
| Reminders | wrong: they used the volume of the alarm clock and passed silent mode; they are notifications now | `VolumeTest.remindersAreNoAlarmClock` |
| The app is closed when a message comes | the player of the phone reads the copy, the app plays nothing itself | `volume:loud` |
| The phone is at zero, or on Do not disturb | nothing is heard, whatever our own volume says | `volume:loud` |

## The four controls

| Case | What happens | Closed by |
|---|---|---|
| Each is moved by touch | it is saved, and an example is heard in the kind and the loudness it will have | `VolumeTest.fourControlsByTouch`; `VolumeTest.aSoundIsTriedAsItWillBe` |
| One bead is moved several times on the same page | each movement is kept; at first only the first one was, and the page still showed the last | `VolumeTest.everyMovementCounts`; `volume:loud` |
| The phone is on silent, only vibrates, is at zero, or Do not disturb is on | a line says which, and goes when it is over | `VolumeTest.thePhoneSaysWhyNothingIsHeard`; `VolumeTest.theWordAboutThePhone` |
| Ringing at 0 | no player is started; the phone still shakes as chosen | `VolumeTest.ringingFollowsItsControl` |
| Voices are moved during a call | the call that runs follows at once | `CallTest.theVoicesFollowTheControl` |
| Effects while the phone is on silent | nothing is heard | `VolumeTest.effectsAreSilentWithThePhone` |
| Small phone with large text, tablet, night | every word is whole | `VolumeTest.looksSmallWithLargeText`; `VolumeTest.looksOnATablet`; `VolumeTest.looksByNight` |
| How loud a voice in a call is in the ear | Android does not list it | PHONE: only an ear at a real phone can judge the loudness of a voice in a call |

## The lock of the assistant

| Case | What happens | Closed by |
|---|---|---|
| The assistant is opened for the first time | a card offers the lock, one touch switches it on | `AssistantLockTest.offeredOnceWithOneTouch` |
| An ordinary phone, not a tall one | both buttons of the card are in sight without scrolling; the head of the page folds for it | `AssistantLockTest.offeredWholeOnAnOrdinaryPhone` |
| "Not now" | it is never offered again, also after the phone was turned | `AssistantLockTest.notNowIsNeverAskedAgain` |
| The page slides in, the phone is turned | nothing of the talk is composed before it is open, in no picture | `AssistantLockTest.notForAMoment` |
| A wrong code, a finger that was never enrolled, the question closed | it stays shut; "Open" asks again | `AssistantLockTest.nothingIsSeenBeforeTheCode`; `volume:assistant` |
| The app is left | it shuts at once; what was begun in the field is there afterwards | `AssistantLockTest.leavingTheAppShutsIt`; `volume:assistant` |
| Another place for a few seconds, or for more than half a minute | the first asks nothing, the second asks | `AssistantLockTest.aShortMomentElsewhereIsNoLeaving` |
| An answer is being written when it shuts | it goes on and is there after opening | `AssistantLockTest.theAnswerGoesOn` |
| A link, a shortcut, "Ask about this chat" | none leads past the lock | `AssistantLockTest.noWayAroundIt` |
| The recent apps | the window is marked as private, Android shows no picture of it | `AssistantLockTest.nothingIsSeenBeforeTheCode`; `volume:assistant` |
| The app lock was opened a moment ago | no second question; long afterwards, or with an app that stayed open, it asks | `AssistantLockTest.whoJustCameThroughTheLockOfTheAppIsNotAskedTwice`; `AssistantLockTest.longAfterTheLockOfTheAppItAsks` |
| Switching it off | needs the finger or the code, from both places | `AssistantLockTest.theSwitchIsInTwoPlaces`; `volume:assistant` |
| No lock on the phone and no code | a code is chosen first; it stays when the lock of the app is switched off | `AssistantLockTest.withoutALockACodeComesFirst` |
| The finger does not work, or the fingers were changed | the PIN of the phone opens it | `volume:assistant` |
| The lock of the phone was taken away | the page stays shut until a new code is chosen, nobody is shut out for good | `AssistantLockTest.thePhoneLostItsLock`; `volume:assistant` |
| Small phone with large text, tablet, night | every word is whole | `AssistantLockTest.looksSmallWithLargeText`; `AssistantLockTest.looksOnATablet`; `AssistantLockTest.looksByNight` |
