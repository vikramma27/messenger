# Edge cases: shapes of sound

A voice message, a song or the room becomes a picture that moves, and a video of it if one wants. Everything is worked out on the phone.

| Case | What holds | Proof |
|---|---|---|
| Known tones, five rates, from 70 to 3,300 hertz | each is loud in its own band and in its own group of bass, middle and treble | `ShapesTest.aKnownToneIsHeardInItsBand` |
| The transform against the slow sum | the same numbers | `ShapesTest.theTransformIsRight` |
| A sound of any rate | sixty moments a second | `ShapesTest.sixtyMomentsASecondWhateverTheRate` |
| Silence, or the hiss of a quiet room | nothing moves by it | `ShapesTest.silenceAndTheHissOfARoomAreNothing` |
| A very quiet recording | moves as much as a loud one | `ShapesTest.aQuietPieceMovesAsMuchAsALoudOne` |
| A drum, slow or far too fast | is heard as a beat, fewer than three a second | `ShapesTest.aDrumIsABeatAndNeverMoreThanThreeInASecond` |
| A tone that only stays | no beat | `ShapesTest.aSteadyToneHasNoBeat` |
| A jump far ahead or back in a long piece | what is heard there is read there; what is long past is forgotten | `ShapesTest.theScoreFollowsThePlaceAndAJump` |
| Bass, middle, treble, beat, loudness, each alone | every look shows each of them | `ShapesTest.everyLookShowsBassMiddleTrebleBeatAndLoudness` |
| A finger on the picture | bends every look, and lets go of it afterwards | `ShapesTest.aFingerBendsAndStirsEveryLook`, `ShapesAppTest.aFingerStirs` |
| Very wide, very narrow, a finger in the corner, no dye, dyes that do not exist | a picture all the same | `ShapesTest.strangePlacesAndDyesAreDrawnToo` |
| The loudest sound that goes on and off at any speed | no small part of the picture flashes more than three times a second, in any look | `ShapesTest.nothingFlashesMoreThanThreeTimesASecond` |
| The look changed five times a second | no flashing either | `ShapesTest.changingTheLookAgainAndAgainDoesNotFlash` |
| Brightness jumps in the sound | the picture follows only so fast | `ShapesTest.brightnessFollowsOnlySoFast` |
| Movement switched off on the phone, or Calm chosen | slower and softer in every look | `ShapesTest.calmIsCalmer`, `ShapesAppTest.withoutMovementItIsCalm` |
| Opened from a song in a chat, and left | plays, and everything is given back | `ShapesAppTest.aSongOfTheChatLeadsThere` |
| A message of words is held | the entry is not there | `ShapesAppTest.aVoiceMessageLeadsThereAndWordsDoNot` |
| A voice message to be heard once | is not shown | `ShapesAppTest.whatIsHeardOnlyOnceIsNotShown` |
| A sound that does not exist | said, and the page closes | `ShapesAppTest.aNumberThatDoesNotExistIsSaid` |
| Deleted while it is shown | it stops, and the page closes | `ShapesAppTest.aSoundThatIsDeletedMeanwhileIsGoneHereToo` |
| A file of the phone that is no sound | refused with a sentence | `ShapesAppTest.aSoundOfThePhoneIsChosenAndSomethingElseRefused` |
| A damaged sound | said, without a button that leads nowhere | `ShapesAppTest.aSoundThatCannotBeReadIsSaid` |
| The microphone is refused | the way to the settings, and nothing listens | `ShapesAppTest.theMicrophoneIsAskedForAndTheAnswerCounts` |
| The room is shown | the picture moves, no file is written | `ShapesAppTest.theRoomMovesThePictureAndNothingIsKept` |
| Another app has the microphone, or takes it | said, and it is given back | `ShapesAppTest.anotherAppHasOrTakesTheMicrophone` |
| A video of the room | has the sound of the same seconds, and the microphone is free afterwards | `ShapesAppTest.aVideoOfTheRoomHasItsSound` |
| The app is put away while it plays | everything is given back; it goes on from the same place, by touch only | `ShapesAppTest.putAwayItStopsAndWaits` |
| The app is put away while it listens | the microphone is free, and does not begin by itself | `ShapesAppTest.putAwayTheMicrophoneIsFree` |
| A call comes, or runs already | it stops; none begins beside a call | `ShapesAppTest.aCallStopsItAndNoneBeginsBesideIt` |
| The app locks itself | nothing goes on behind the lock | `ShapesAppTest.lockedNothingGoesOn` |
| Another app plays; the headphones are pulled out | it pauses | `ShapesAppTest.anotherSoundTakesIt` |
| The end of the sound | back to the beginning, and it can be played again | `ShapesAppTest.theEndLeadsBackToTheBeginning` |
| The player tells its place only roughly; a jump | the picture keeps with the sound | `ShapesAppTest.thePictureKeepsWithTheSound` |
| Paused for a while | nothing is drawn any more | `ShapesAppTest.nothingIsDrawnWhereNothingSounds` |
| The buttons are hidden | a touch, or a screen reader, brings them | `ShapesAppTest.aTouchHidesTheButtonsAndBringsThem` |
| Look and colours are changed, the page opened again | they stay; one dye always remains | `ShapesAppTest.coloursAndLookStay` |
| The video beside what was seen | the same picture, dot by dot | `ShapesTest.theSameMomentsMakeTheSamePicture`, `ShapesTest.theFilmShowsWhatWasSeen` |
| A video goes on and on | ends after thirty seconds | `ShapesAppTest.aVideoEndsByItselfAfterThirtySeconds` |
| Less than a second | too short, said | `ShapesAppTest.aVideoThatIsTooShortIsSaid` |
| An encoder refuses, at once or half way | the next one makes it from the start | `ShapesTest.anEncoderThatRefusesIsFollowedByAnother` |
| All encoders refuse | the last moment as a picture is offered | `ShapesAppTest.aPhoneWithoutAnEncoderOffersAPicture` |
| Six channels, 96,000 samples a second | made to fit every encoder | `ShapesTest.theSoundOfAFilmFitsEveryEncoder` |
| Cancelled while it is made | no file is left | `ShapesAppTest.makingIsCancelled`, `ShapesTest.aFilmThatIsStoppedLeavesNothing` |
| Left while it is made | it stops, says so, and leaves no file | `ShapesAppTest.leavingWhileItIsMadeLeavesNothing` |
| The sound cannot be read for the video | said, and no file is left | `ShapesAppTest.theSoundOfAVideoCannotBeRead` |
| Made, then sent or saved | goes to the choice of chats, or to the downloads | `ShapesAppTest.aVideoIsMadeAndSent`, `ShapesAppTest.aVideoIsSaved` |
| Small phone with large letters, tablet, lying down, night | nothing without a name, nothing cut | `ShapesAppTest.looksSmallWithLargeText`, `ShapesAppTest.looksOnATablet`, `ShapesAppTest.looksLyingDown`, `ShapesAppTest.looksAtNight` |
| The real encoder, decoder and microphone of a phone | need chips that the bench does not have | PHONE: the film, the reading of real files and the live room run only on real hardware |
