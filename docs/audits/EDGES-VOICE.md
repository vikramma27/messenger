# Edge cases: less noise in voice messages, captions in calls

| Case | What holds | Test |
|---|---|---|
| The phone has a filter | a switch above the line of the recording, remembered for the next one | `LessNoiseTest.theSwitchIsRemembered` |
| The phone has none, or Android 8 or 9 | no switch, nothing is asked of the recorder | `LessNoiseTest.aPhoneWithoutAFilterShowsNone` |
| Small phone, double letters | switch and buttons are whole and can be touched | `LessNoiseTest.theSwitchOnASmallPhoneInLargeText` |
| The filter does not start although Android names one | it is said, the recording goes on | `LessNoiseTest.aFilterThatDoesNotStartIsSaidAndTheVoiceStays`, `FollowTest.aFilterThatDoesNotStartIsKnown` |
| Switched on and off while it records | the same recording goes on, one filter for it | `FollowTest.theFilterGoesOnOffAndWithTheRecording` |
| How much noise really goes | depends on the maker's filter | PHONE: only a real microphone and the filter of its maker show it |
| Captions turned on | the other phone shows it first, then their voice is understood | `CaptionsTest.theirWordsStandHereAndTheyKnowIt`, `CaptionsTest.nothingIsHeardBeforeTheyKnow` |
| The other phone never answers | off after ten seconds, with the reason | `CaptionsTest.aPhoneThatNeverAnswersIsNotWritten` |
| The other app is older | off, explained, nothing is sent | `CaptionsTest.anOlderAppIsNeverWrittenAndItIsSaid`, `CaptionLooksTest.anOlderAppIsExplained` |
| Voice call, video call, muted | microphone, camera and what was agreed stay as they were; one's own voice is never in it | `CaptionsTest.theySendNothingElseBecauseOfIt` |
| Hold, here or there | they stop and do not come back by themselves | `CaptionsTest.aHoldEndsThemOnEitherSide` |
| A third person is added | they stop, with the reason | `CaptionsTest.aThirdPersonEndsThem` |
| Little battery, battery saver, little memory | they stop, the call goes on | `CaptionsTest.littleBatteryOrMemoryEndsThem` |
| Small gaps in a long call, or a language file that opens slowly | they do not add up: only the last minute counts, and only what came after the opening | `CaptionsTest.smallGapsOfALongCallDoNotAddUp`, `FollowTest.whatWaitsTooLongIsLostAndCounted` |
| The phone does not keep up | what is late is dropped, then they stop | `CaptionsTest.aPhoneThatDoesNotKeepUpStops`, `FollowTest.whatWaitsTooLongIsLostAndCounted` |
| The call ends, here or there | no word is left in memory, chat or file; off in the next call | `CaptionsTest.afterTheCallNothingIsLeft`, `CaptionsTest.theySayingTheEndAlsoEndsThem` |
| No language file, or a damaged one | not even told, or off with the reason | `CaptionsTest.withoutTheLanguageTheyAreNotEvenTold`, `CaptionsTest.aLanguageFileThatDoesNotOpenIsSaid` |
| The language file | comes only after a yes | `CaptionLooksTest.theFileComesOnlyAfterAYes` |
| The network goes in between | the word is said again, also when the line stands anew | `CaptionsTest.aLostWordIsSaidAgain` |
| Two touches; both have captions on | told once; each ends by itself | `CaptionsTest.twoTouchesAndBothSidesAtOnce` |
| Nobody speaks for a while | the old words go | `CaptionsTest.oldWordsGoAfterAWhile` |
| Somebody speaks without a pause, or is silent for long | a new recognition begins, nothing grows | `FollowTest.aLongTalkAndALongSilenceBeginAnew` |
| Any rate, one or two channels | 16,000 numbers a second, no hiss folded into the voice | `FollowTest.everyRateBecomesWhatTheRecogniserKnows`, `FollowTest.aVoiceStaysAVoiceAndHissDoesNotBecomeOne` |
| Small phone, lying down, large letters, dark | the band lies over no picture, face or button | `CaptionLooksTest.theBandLiesOverNothing`, `CaptionLooksTest.theBandOnTheNarrowestPhone`, `CaptionLooksTest.theBandLyingDown`, `CaptionLooksTest.theBandInLargeText` |
| Tamil, English and both together, letters up to double size | a line stands whole or not at all | `CaptionLooksTest.noLineIsCutInHalf` |
| A game runs | the board moves down and is not begun anew | `CaptionLooksTest.aGameIsNotCovered` |
| Locked phone, hidden chat | no words, no name | `CaptionLooksTest.aLockedPhoneShowsNoWords` |
| The call is in the small window | it says that the other one has captions on | `CaptionLooksTest.theSmallWindowSaysItToo` |
| A processor without the recogniser | the menu does not offer them | `CaptionLooksTest.aPhoneWithoutTheRecogniserOffersNothing` |
| How well a real voice through a real call is understood | not known yet | PHONE: needs two people, two phones and the language file |
