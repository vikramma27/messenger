# Edge cases: the queue of the listening room, and speech to text

The room itself is in EDGES-ROOM.md. How well speech is understood is measured by the workflow Hear; the figures are in TECHNOLOGY_SELECTION.md.

| Case | What holds | Proof |
|---|---|---|
| Both change the queue at once, late, twice or in another order | both phones have the same queue in the end | `ListenQueueTest.inWhateverOrderTheChangesComeTheQueueIsTheSame` |
| A song is put between the same two again and again | there is always a place for it | `ListenQueueTest.aSongIsPutAnywhereAlsoAThousandTimesBetweenTheSameTwo` |
| The queue changes while a song plays | what is heard stays as it is, and no press of the other one is undone | `ListenQueueTest.aChangeOfTheOrderDoesNotTouchWhatIsHeard` |
| A change is lost on the way | noticed by a mark of the queue, and everything is sent once more | `ListenQueueTest.aLostMessageIsNoticedAndMended` |
| Both change it without a line, or in the same moment | one queue on both | `ListenQueueTest.changesAtTheSameMomentAndWithoutALineBecomeOneQueue`, `ListenQueueTest.bothAddMoveAndTakeAndItIsSaidWhoAdded` |
| The song that is heard is taken out | the next one begins | `ListenQueueTest.theSongThatIsHeardIsTakenOutAndTheNextOneBegins` |
| Repeating all, or one | round and round on both, without a message | `ListenQueueTest.theMusicGoesOnRoundAndRoundOrStaysWithOneSong` |
| Back at the end or the beginning of a song | first to its beginning, then to the song before | `ListenQueueTest.backGoesToTheBeginningAndThenToTheSongBefore` |
| Going on with last time, but a song was deleted meanwhile | it is left out, the place is kept | `ListenQueueTest.theQueueOfLastTimeGoesOn` |
| The queue is full | a sentence says so; with an older app there is room for fewer | `ListenQueueTest.aFullQueueSaysSo` |
| Music plays for hours and nobody presses | the room stays open while it plays, and closes three hours after the end | `ListenQueueTest.playingMusicKeepsTheRoomOpen` |
| The other one has an app from 1.9.0 to 1.9.2 | it hears one song after the other, what it adds goes to the end, and the page says what is missing | `ListenQueueTest.anOlderAppHearsOneSongAfterTheOther`, `ListenAppTest.anOlderAppIsToldOfInTheRoom` |
| Somebody sends signs without end, or a changed app does | few are sent, and few are let in | `ListenQueueTest.signsAndWordsArriveAtTheirMomentAndNobodyFloods`, `ListenQueueTest.aDamLetsOnlySoManyThrough`, `ListenAppTest.signsFlyOnBothPhonesAndTooManyAreSaid` |
| A sign comes before the name is read, or after it was changed | it is said with the name of now | `ListenAppTest.aSignIsSaidWithTheNameOfNow` |
| A changed app sends strange songs, places or names | left out | `ListenQueueTest.strangeEntriesAreLeftOut` |
| A room that the version before has stored | its list becomes the queue | `ListenQueueTest.aRoomFromTheVersionBeforeIsRead` |
| Moving, taking out and repeating by touch | the other phone has the same | `ListenAppTest.theQueueIsChangedByTouchAndTheOtherOneHasTheSame` |
| A song is held and pulled | it lies where it was let go | `ListenAppTest.aSongIsPulledToAnotherPlace` |
| The large picture, and Android's way back | small again, still in the room | `ListenAppTest.theLargePictureIsLeftAgain` |
| The phone lies down, at night | picture and queue stand side by side, everything can be reached | `ListenAppTest.lyingDownAtNight` |
| A tablet | two columns | `ListenAppTest.onATablet` |
| Letters twice as large on the smallest screen | nothing is cut, also over the whole screen | `ListenAppTest.withLettersTwiceAsLarge` |
| Less movement is wanted | the cloth rests, a sign stands still for a moment | `ListenAppTest.withLessMovementNothingRuns` |
| The last queue after both have left | one touch begins it again | `ListenAppTest.theQueueOfLastTimeIsOffered` |
| A voice message in a language that is not on the phone | the page says what is missing and how large it is; nothing is fetched before a yes | `HearAppTest.aVoiceMessageGrowsIntoWordsAfterTheLanguageWasFetched` |
| The download is stopped | what is here stays, and it goes on from there | `HearAppTest.aDownloadIsStopped`, `TonguesTest.severalComeAsOneAndAreStoppedAndGoOn` |
| Writing down is stopped halfway | the words so far stay | `HearAppTest.stoppedHalfwayTheWordsStay` |
| The chat is left while a message is written down | it ends at once | `HearAppTest.outOfSightNobodyListensOn` |
| Nobody speaks in it, or the phone has too little memory | each is said | `HearAppTest.nothingInItAndNoMemoryAreSaid` |
| Voice messages are to become text by themselves | only where the language is here, never with a question, and each only once | `HearAppTest.byItselfOnlyWhereItCan` |
| A large model is given silence, noise or a tune | what it says about the recording is not taken for words | `ScribeTest.aModelThatTalksAboutTheRecordingHasHeardNobody` |
| Mixed speech is dictated | the words stand there before a long stretch is complete, and no stretch is longer than twenty seconds | `ScribeTest.whoeverWatchesSeesTheWordsOfAnOpenStretch`, `ScribeTest.longTamilIsHeardInStretches` |
| A long recording | only the words are kept, and of the sound at most twenty seconds | `ScribeTest.aPieceEndsInAPauseAndNeverGrowsPastTwentySeconds` |
| Tamil and English in one recording | each stretch in its own language, a doubtful one as Tamil; English words are looked for in its holes | `ScribeTest.bothLanguagesAreHeardEachInItsOwn`, `ScribeTest.aDoubtfulPieceIsHeardAsTamil`, `ScribeTest.englishWordsAreFoundInTheHolesOfTamil` |
| Both languages, and nobody speaks | nothing is written; hums that come from rain are left out | `ScribeTest.whereNobodySpeaksNothingIsWritten`, `ScribeTest.rainIsNoWord` |
| The recogniser answers something strange, or cannot begin | no words, no crash, and a sentence | `ScribeTest.strangeAnswersAreNoWords`, `ScribeTest.withoutMemoryForItItSaysSo` |
| It is interrupted at any moment | the recogniser is let go | `ScribeTest.whateverEndsItTheRecogniserIsLetGo` |
| Recordings with any rate and with two channels | the same length, and high tones do not fold down | `ScribeTest.highTonesDoNotFoldDownAndTheTimeStays` |
| Somebody dictates and falls silent, or goes on for ever | it ends by itself | `ScribeTest.dictationEndsByItself` |
| Speaking to the assistant, stopping, taking back, another language in the middle | the words stay, go, or are heard anew; what stood there before is kept | `HearAppTest.oneSpeaksToTheAssistant` |
| Another app holds the microphone | a sentence says so | `HearAppTest.speakingOffersWhatItNeedsAndSaysWhenItCannot` |
| Only a language file is on the phone and no large model | questions about chats are answered; what needs the model says so | `HearAppTest.aSpokenQuestionIsAnsweredFromTheChats`, `HearAppTest.whatNeedsALargeModelSaysSo` |
| A large model is there | the spoken question goes to it with what was found in the chats, and it answers in the language chosen for answers | `HearAppTest.aSpokenQuestionReachesTheModelInAllThreeChoices` |
| Tanglish | typed in Latin letters, with the spelling and the names of the person's own chats | `HearAppTest.tanglishIsTypedAsItIsInTheChats`, `SpokenTest.wordsOfTheChatsKeepTheirSpelling`, `SpokenTest.tamilInLatinLetters`, `SpokenTest.shortWordsAreNotGuessed` |
| A name or a number was misheard | nothing is asked by itself, and it can be changed first | `HearAppTest.whatWasMisheardIsPutRightFirst` |
| A language is here already | it is offered nowhere again, and removing it says what else stops | `HearAppTest.oneDownloadServesAll`, `HearAppTest.theSettingsShowWhatIsHere` |
| Several ways are on the phone | the language file first, then Android's own way, then the model | `HearAppTest.whoWritesItDown` |
| Small screen with large letters, and a tablet | everything can be reached | `HearAppTest.withLettersTwiceAsLargeAtNight`, `HearAppTest.onATablet` |
