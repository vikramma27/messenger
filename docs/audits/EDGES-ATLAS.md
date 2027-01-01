# Edge cases: the atlas of history

A map of the world that goes with a wheel of time, cards with the works they were looked up in, places side by side, and a year to guess, alone or between two. Everything lies on the phone.

| Case | What holds | Proof |
|---|---|---|
| Every year from 3000 BC on, and the step from 1 BC to AD 1 | each has its place on the wheel, none is called 0, and the step counts as one year | `AtlasTest.theWheelGoesThroughAllYearsAndKnowsNoYearNought` |
| The clock of the phone is wrong | the wheel still reaches to the year the app was made in | `AtlasTest.theWheelGoesThroughAllYearsAndKnowsNoYearNought` |
| The wheel is turned further than the first or the last year | it stops there | `AtlasAppTest.theWheelMovesTimeAndTheMapWithIt` |
| A year after 1949 | no realm is drawn, and nowhere a border of today | `AtlasAppTest.theWheelMovesTimeAndTheMapWithIt` |
| Somebody takes the soft borders for true ones | the page about the atlas says that they are approximate and disputed, and that a choice was made | `AtlasAppTest.theAtlasSaysWhatItIsAndWhatNot` |
| The map is dragged and pinched, very near and to the whole world | the year stays, nothing outside the map is shown | `AtlasAppTest.theMapIsDraggedAndPinched` |
| North, south and the equator | the map finds the same place there and back | `AtlasTest.theMapIsTheSameThereAndBack` |
| A card without two different works, or with an address that cannot be opened | there is none | `AtlasTest.everyCardHasTwoWorksThatCanBeOpened` |
| The short form of a work in the file | becomes a name and an address, also with letters outside English | `AtlasTest.aWorkIsFoundFromItsShortForm` |
| A work of a card is touched | its page opens in the browser, the app itself loads nothing | `AtlasAppTest.aWorkOfACardIsOpenedInTheBrowser` |
| The card of the day, for as long as there are cards | each has its turn before one comes again, the same on every phone | `AtlasTest.everyCardHasItsDay` |
| Several moments in the same year | the arrows go through all of them, and say when there is no more | `AtlasTest.oneGoesFromMomentToMoment` |
| The card of the day is opened, then the next, then closed | one card at a time, opened in its place | `AtlasAppTest.theCardOfTheDayAndFromMomentToMoment` |
| A search by word, place or year, with and without marks on the letters | found; what stands in title or place comes first | `AtlasTest.wordsPlacesAndYearsAreFound` |
| A search for nothing, for signs only, or very long | an empty list and a sentence, never a crash | `AtlasTest.wordsPlacesAndYearsAreFound` |
| Something that is not in the atlas is looked for | it is said, with an example | `AtlasAppTest.somethingIsLookedFor` |
| Two or three places on one cord | every card of these places has its row, in the order of time; fewer than two is refused with a sentence | `AtlasAppTest.twoAndThreePlacesOnOneCord` |
| A year that is debated, or that stands in the title | nobody is asked for it | `AtlasTest.onlyFairQuestionsAreAsked` |
| All cards were asked | it begins again | `AtlasTest.onlyFairQuestionsAreAsked` |
| A guess where the year is known only roughly | ten years count for nothing | `AtlasAppTest.howFarOffIsSaidRightly` |
| Guessing alone, then asking somebody the same | the answer comes after the guess; the question that is sent does not show the guess | `AtlasAppTest.aloneOneGuessesAndSeesHowFarOff` |
| A question of another person | their guess is shown only after one's own, then the answer goes back by itself | `AtlasAppTest.aQuestionOfAnotherIsGuessedThenBothSee` |
| The same question is opened again to guess once more | the first guess counts, also after a restart | `AtlasTest.theFirstGuessCountsAndGoesWithItsQuestion` |
| A question is deleted | the guess on this phone goes with it, once the deleting cannot be taken back any more | `AtlasTest.theFirstGuessCountsAndGoesWithItsQuestion` |
| The one who asked opens the own question | is told that the other one has not guessed yet, and sees both once the answer is there | `AtlasAppTest.whoAskedWaitsAndIsShownTheAnswer` |
| A card or a moment is sent, and an older app gets it | the older app shows the words of the card, the new one a piece of the map | `AtlasAppTest.aMomentIsSentAndOpened` |
| What is sent and read again | is the same, for every card | `AtlasTest.whatIsSentComesBackTheSame` |
| Nonsense, numbers out of range or too long words from another phone | nothing is opened, nothing falls over | `AtlasTest.nonsenseFromAnotherPhoneIsNothing` |
| A card that only a later version has, or a moment that cannot be read | it is said; the map still goes to the year and the place | `AtlasAppTest.whatCannotBeReadOrIsNotHereIsSaid` |
| The phone is turned, or the page comes back | the same card, year and place | `AtlasAppTest.afterTurningThePhoneOneIsWhereOneWas` |
| Seen with a usual phone | everything to touch has a name and room, no word is broken | `AtlasAppTest.looksAsUsual` |
| At night | the same | `AtlasAppTest.looksAtNight` |
| 320 dp wide with letters twice as large | the same | `AtlasAppTest.looksSmallWithLargeText` |
| A tablet | the same | `AtlasAppTest.looksOnATablet` |
| A phone that lies on its side | the card stands beside the map, the same holds | `AtlasAppTest.looksLyingDown` |
| Time runs by itself and somebody turns the wheel, opens a card or reaches today | it stands at once; from today it begins with the oldest year | `AtlasAppTest.timeRunsByItselfAndStandsWhenItIsTouched` |
| Nothing is told of other lands at that time | no empty heading | `AtlasTest.meanwhileIsElsewhereAndAtTheSameTime` |
| A journey names a card that this version does not have | that halt is left out, and fewer than three are no journey | `AtlasTest.aJourneyIsReadAndWhatIsNotHereIsLeftOut` |
| Somebody looks for the worlds without knowing where they are | they stand on the page for playing, and in the settings | `AtlasAppTest.theWorldsAreFoundWithoutSearching` |
| Somebody goes so far away that the flat map ends | it rolls up into a ball in the night sky, and has no edge to the east or west | `AtlasAppTest.fromFarAwayTheMapIsABall`, `AtlasBallTest.acrossTheDateLineItIsNear` |
| A place lies on the other side of the ball | neither its knot nor its way is drawn or can be touched | `AtlasBallTest.nothingStandsOutsideTheBallAndWhatIsBehindIsNotSeen` |
| The packed file of finds is damaged | it is refused as a whole, and the atlas opens without its lights | `AtlasTest.aBrokenFileIsRefused` |
| A town that is not in the list, or none chosen yet | it is asked for, and said that a larger one nearby can be taken | `AtlasAppTest.myTownIsChosenAndKept` |
| Somebody wants to begin anew | the cloth is emptied after a question, and the town stays | `AtlasAppTest.whatWasOpenedIsWovenAndCanBeEmptied` |
| A find is not as sure as a card | it says that it comes from an open collection and was not checked | `AtlasAppTest.aFindIsOpenedKeptAndLeadsToWhatLiesAround` |
| Somebody looks for a setting by another word than the page uses | other words lead there too; a hidden vault is never found | `SettingsSearchTest.aSettingIsFoundByWhatPeopleCallIt`, `SettingsSearchTest.aHiddenVaultIsNotFound` |
| Somebody types the name of a game, a world or a setting into the search above the chats | it is shown under "In this app" instead of "Nothing found"; only from three letters on; never the hidden vault | `SettingsSearchTest.theSearchAboveTheChatsKnowsTheAppToo` |
| A question of five would be unfair: two years too close, a place named in the title, a card asked twice | such cards are not chosen | `AtlasTest.fiveQuestionsAreFairAndTheSameForTheSameNumber` |
| A touch beside the ball while a place is asked | nothing is set; a touch on it finds the very place | `AtlasBallTest.aTouchFindsTheSamePlaceAgain` |
| Somebody leaves a journey in the middle | it goes on from the same halt next time; nothing is read out any more | `AtlasAppTest.aJourneyIsToldHaltByHaltAndGoesOnLater` |
