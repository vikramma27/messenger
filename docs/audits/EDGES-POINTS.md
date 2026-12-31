# Edge cases: the second cloud, the sun, thank-yous, who sees when I was here, and more

## A second cloud when the first is full

| Case | What holds | Proof |
|---|---|---|
| Blomp has no room for the next photo | it goes on in Google Drive by itself, encrypted as it lies on the phone, and nothing counts as wrong | `OverflowTest.whenTheFirstIsFullTheyGoOnAtTheSecond` |
| The next copy, with both places as they are | nothing goes up a second time | `OverflowTest.whenTheFirstIsFullTheyGoOnAtTheSecond` |
| There is room at the first again | what is new goes there; what lies at the second stays | `OverflowTest.whenTheFirstIsFullTheyGoOnAtTheSecond` |
| A new phone is set up from Blomp, Google Drive is not connected yet | it knows that files lie at Google, and says that Google has to be allowed; once it is, they open | `OverflowTest.aNewPhoneFindsEachWhereItLies` |
| A new phone is set up from Google Drive | files there come at once, those at Blomp once Blomp is connected; nothing is sent twice | `OverflowTest.aNewPhoneThatBeginsAtTheSecondGetsBoth` |
| Both places are full | it is said, everything stays on the phone, and it goes on when there is room | `OverflowTest.bothFullIsSaidAndGoesOnLater`, `BlompPageTest.bothFullIsSaidInWords` |
| The mail of the person lives in the same Google account | the last gigabyte there stays free | `OverflowTest.theLastGigabyteOfTheSecondStaysFree` |
| Photos would take the last room at Blomp | 64 MB, or three times the chats, stay free there for the chats of tomorrow | `OverflowTest.theFirstKeepsRoomForTheChats` |
| Nobody switched on Google Drive | nothing goes there, and Blomp is filled as before | `OverflowTest.withoutASecondPlaceItIsAsBefore` |
| The line breaks while a file goes to the second place | the next copy sends it once more, and only that one | `OverflowTest.halfSentIsSentOnceMoreAndNeverTwice` |
| The app ended after a file arrived and before that was written down | it is found there and not sent again | `OverflowTest.halfSentIsSentOnceMoreAndNeverTwice` |
| Google asks for its permission again | what lies there counts as there; nothing is sent again to Blomp | `OverflowTest.whileTheSecondIsClosedNothingIsSentAgain` |
| Somebody deleted files at the second place | what is still on the phone is laid down anew | `OverflowTest.goneFromTheSecondItIsLaidDownAnew` |
| A message is deleted, or photos are left out of the copy | its file leaves the second place too | `OverflowTest.whatIsDeletedLeavesTheSecondToo` |
| Old files leave the phone to make room | also those at the second place, each asked for there first; a tap brings them back | `OverflowTest.whatLiesAtTheSecondMayLeaveThePhoneAndComesBack` |
| A file at the second place is damaged | the phone keeps its own, and lays a whole one down | `OverflowTest.aDamagedOneAtTheSecondDoesNotLetThePhoneForget` |
| The person wants nothing at Google any more, and files lie only there | they are brought back first, or everything stays as it is | `BlompPageTest.whenBlompIsFullPhotosGoOnAtGoogle`, `OverflowTest.whatLiesAtTheSecondMayLeaveThePhoneAndComesBack` |
| The chats with the keys do not lie at the second place yet | no photo goes there before them | `OverflowTest.nothingGoesToAPlaceWithoutTheChats` |
| A narrow phone with large letters; a tablet at night | the page says how much lies where | `BlompPageTest.twoPlacesOnTheNarrowestPhone`, `BlompPageTest.twoPlacesOnATabletAtNight` |

## Who sees when I am online and was last here

| Case | What holds | Proof |
|---|---|---|
| One contact is left out | nothing goes to their phone, and the service answers them nothing either; the others see it as before | `SeenTest.oneOfThemIsLeftOut` |
| Nobody may see it, except one | that one sees it, and the time; the others get neither | `SeenTest.nobodyButOne` |
| The choice changes while both look | they see the person go at once, and come back at once | `SeenTest.anotherChoiceCountsAtOnce` |
| Somebody left out asks this phone | no answer | `SeenTest.anotherChoiceCountsAtOnce` |
| A group with people who are not connected | nothing is sent to them; the contacts in the group see it | `SeenTest.aStrangerInTheGroup` |
| A call while one is left out | "On another call" does not reach them either | `SeenTest.theLeftOutHearOfNoCall` |
| Settings from before this version | on is the contacts, off is nobody, without exceptions | `SeenTest.theRuleOfSight` |
| From whom one hides it | one does not see theirs, in the chat and on their page | `SightTest.onTheirPage` |
| Chosen, turned round and taken back by touch | the exceptions stand in the settings and on the page of the person alike | `SightTest.forAllAndForOne`, `SightTest.onTheirPage` |
| A narrow phone with large letters; a tablet at night | names, "Never" and the cross stand beside each other | `SightTest.onTheNarrowestPhone`, `SightTest.onATabletAtNight` |

## Phones that stop apps by themselves

The steps were checked on 31 December 2026 against dontkillmyapp.com, the support page of Samsung (Sleeping apps), its page for developers (App management) and the user guides of HMD. The other makers publish no such page that could be read; there the pages have to be proven on the phones themselves.

| Case | What holds | Proof |
|---|---|---|
| A sister brand, another spelling, a long company name | the right steps | `MakersTest.eachPhoneIsKnownByItsName` |
| A phone of another maker | nothing is shown, only Android's own switch | `MakersTest.otherPhonesSeeNothingOfIt` |
| The maker's page exists | it opens; at Samsung the list of apps that never sleep | `MakersTest.thePageOfTheMakerOpens` |
| It does not exist in this version, or is locked for other apps | the page of this app opens, and that is said | `MakersTest.withoutThatPageTheOneOfTheAppOpensAndItIsSaid` |
| No page opens at all | it is said, the way by hand stands there | `MakersTest.withoutAnyPageNothingBreaks` |
| A narrow phone with the largest letters; a tablet at night | every step can be read | `MakersTest.onTheNarrowestPhone`, `MakersTest.onATabletAtNight` |

## Greetings with the sun

The times were compared on 31 December 2026 with those of the US Naval Observatory (aa.usno.navy.mil).

| Case | What holds | Proof |
|---|---|---|
| Cities in the north, the south and at the equator, in summer and winter | the published times, within a minute and a half | `SunTest.itRisesAndSetsWhenTheObservatorySaysSo` |
| Just beside the date line | the day of the clock there | `SunTest.onTheOtherSideOfTheDateLine` |
| The sun does not rise or set for weeks | the time of the clock counts, and the page says so | `SunTest.nearThePolesItStaysUpOrDown`, `NearAppTest.theSunOnTheNarrowestPhone` |
| It rises at three, or sets after midnight | not before four; the last minute of the same day | `SunTest.nearThePolesItStaysUpOrDown` |
| On a journey, far from the chosen city | the time of the clock counts, never a good morning at night | `SunTest.aPlaceFarFromTheClockSaysNothing` |
| Good night at sunset, and the clock says ten later | once a day | `SunTest.aGreetingGoesWithTheSun` |
| The location is not allowed | a city is chosen; Android is asked only when the person wants the place of the phone, and only for the rough one | `NearAppTest.whereThePhoneIsOnlyAfterAYes`, `NearAppTest.theGreetingGoesWithTheSunOfACity` |
| A city that is not in the list | it is said that a larger one nearby is close enough | `NearAppTest.theGreetingGoesWithTheSunOfACity` |
| The other person | never learns the place | `SunTest.aGreetingGoesWithTheSun` |

## Thank-yous counted for the two

| Case | What holds | Proof |
|---|---|---|
| Both sew, also at the same moment | one number, the same on both phones | `NearsTest.theThankYousOfBothAreCountedTogether`, `NearsTest.noneIsForgottenWhenTheListIsFull` |
| One of the two does not want it | no number on either phone, the patches stay; on again, none was lost | `NearsTest.oneNoIsEnoughForBoth`, `NearAppTest.theClothOfTheTwoGrows` |
| More than two hundred | the list keeps the last two hundred, the number goes on | `NearsTest.noneIsForgottenWhenTheListIsFull` |
| One deleted the chat | with the next patch the number is the same on both again | `NearsTest.theThankYousOfBothAreCountedTogether` |
| A changed app says a number beyond reason, or below nothing | it is held within bounds | `NearsTest.theThankYousOfBothAreCountedTogether` |
| None yet, one, and after the last piece of cloth | there are words for each | `NearAppTest.theClothHasWordsForEveryNumber` |
| A narrow phone with large letters at night | everything can be read | `NearAppTest.theClothOnTheNarrowestPhone` |

## Four words alone, in green, yellow and grey

| Case | What holds | Proof |
|---|---|---|
| Alone | right place green, elsewhere in the word yellow, not in it grey, by day and by night | `FourWordsTest.aloneItIsGreenYellowAndGrey`, `FourWordsTest.theBoardOfOneAloneWearsThem` |
| Eyes that do not tell green from yellow | the knot and the open ring stay, and one of the two is clearly darker | `FourWordsTest.aloneItIsGreenYellowAndGrey` |
| Two or more | colour says who found it, as before | `FourWordsTest.theBoardOfOneAloneWearsThem` |
| The smallest phone with the largest letters, lying down, a tablet | every letter fits | `FourWordsTest.aloneOnTheSmallestPhoneWithTheLargestText`, `FourWordsTest.aloneLyingDown`, `FourWordsTest.aloneOnATablet` |

## New words by themselves

| Case | What holds | Proof |
|---|---|---|
| Nobody plays, nobody works on it | five checked words open each week, the easiest first | wordstock.test.ts: every week five new words open by themselves, the easiest first, though nobody plays, until all were released; a second upkeep on a day adds none |
| The upkeep runs twice on a day | no word more | wordstock.test.ts: every week five new words open by themselves, the easiest first, though nobody plays, until all were released; a second upkeep on a day adds none |
| All were released | the game goes on; what lies back the longest comes again | wordstock.test.ts: every week five new words open by themselves, the easiest first, though nobody plays, until all were released; a second upkeep on a day adds none |
| The service stood still, or its clock was set back | at most four weeks at once, and never a stop | wordstock.test.ts: the weekly words: a long pause is made up for in part, a clock set back does no harm, a stock from before begins to count, a word sent back is not among them |
| A stock kept by the service from before | read as it is, and the weeks begin to count | wordstock.test.ts: the weekly words: a long pause is made up for in part, a clock set back does no harm, a stock from before begins to count, a word sent back is not among them |
| One person plays every day | no word twice before nearly all were met | wordstock.test.ts: one person, a game a day while new words arrive every week: no word comes twice before nearly all of them were met |

## The game that was taken out

| Case | What holds | Proof |
|---|---|---|
| A table of it still lies on the phone | the page says that the game is gone, and names nothing else | `TableEdgesTest.aTableOfTheGameThatWasTakenOut` |
| Its old name or line anywhere else | neither is in the app; every game there is has its own | `TableEdgesTest.noTextSpeaksOfTheGameThatWasTakenOut` |
