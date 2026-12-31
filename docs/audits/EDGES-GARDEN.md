# Edge cases: the small garden

Plants, grazers and hunters under glass, worked out in equal steps from one number.

| Case | What holds | Proof |
|---|---|---|
| The same beginning on two phones | the same garden, step for step | `GardenTest.theSameNumberMakesTheSameGarden` |
| Two phones with different versions of the app | the garden still goes the same way; a change is noticed by the test | `GardenTest.aNewVersionGoesTheSameWay` |
| A meadow left alone for 200 days, 40 numbers | all three kinds live in nearly all; the numbers rise and fall, and stay below the limits | `GardenTest.theMeadowStaysAliveForLong` |
| The desert, the driest beginning | the hunters sometimes die out, mostly not | `GardenTest.theDesertMostlyStaysAlive` |
| The island and the pond | nobody walks on water, all live on | `GardenTest.theIslandStaysAliveForLong`, `GardenTest.thePondStaysAliveForLong` |
| A child of two parents | lies near them in size, speed and sight, with a little that is new | `GardenTest.whatTheyAreBornWithIsHandedOnAndChanges` |
| Hundreds of animals have lived | the living keep their mothers' line, others are forgotten | `GardenTest.aFamilyIsRememberedBackwards` |
| Night, summer, winter | light and warmth follow, the diary tells the seasons | `GardenTest.dayAndNightSummerAndWinter` |
| A finger rains, warms, blows or sows, also outside the ground or on water | only there, within limits, one line a day in the diary | `GardenTest.rainWarmthWindAndSeedsDoSomething` |
| The ground is made hot under an animal | it goes away | `GardenTest.animalsLeaveHotGround` |
| New animals are let in without end, into the sea, or at a place that is no number | only up to the limit, only on land | `GardenTest.newOnesAreLetInUntilItIsFull` |
| A kind died out | the diary says when; two new ones can begin again | `GardenTest.aKindThatIsGoneIsToldAndCanComeBack` |
| A name of spaces, of hidden signs, very long, Tamil, or for nobody | cleaned and cut; a name changes nothing in the garden | `GardenTest.aNameIsKeptAndItsEndIsTold` |
| Keep three kinds for 100 days | can be reached | `GardenTest.threeKindsForAHundredDays` |
| 25 grazers through a winter | can be reached | `GardenTest.grazersComeThroughAWinter` |
| A named animal of 25 days | can be reached | `GardenTest.aNamedOneGrowsOld` |
| The 20th generation | can be reached | `GardenTest.aLineGrowsLong` |
| Grazers 15 percent faster | can be reached | `GardenTest.grazersBecomeQuick` |
| A green desert | can be reached | `GardenTest.theDesertTurnsGreen` |
| Two winters on the island | can be reached | `GardenTest.twoWintersOnTheIsland` |
| Twenty hunters at the pond | can be reached | `GardenTest.twentyHuntersAtThePond` |
| A task that belongs to another beginning | does not count | `GardenTest.aTaskOfAnotherBeginningIsNotDone` |
| The app is ended between two steps | the kept garden goes on exactly as it would have | `GardenTest.aKeptGardenGoesOnExactly` |
| A garden of 1100 days | stays small, its past becomes coarser | `GardenTest.itStaysSmallAlsoAfterYears` |
| A kept garden is damaged | left out, no crash | `GardenTest.aDamagedOneIsLeftOut` |
| The clock was set back, or a year went by | no time is made up, or 60 days at most | `GardenTest.missedTimeHasALimitAndNoClockGoesBackwards` |
| Many gardens; one is given away while it is being kept | twelve at most; it does not come back | `GardenTest.severalGardensOnOneShelf` |
| A sent garden is compared | the same until a hand reaches in, and it says whose | `GardenTest.aGiftBeginsTheSameAndIsCompared` |
| A changed app sends nonsense, or a newer one something unknown | not opened, with a sentence that fits | `GardenTest.nonsenseFromAnotherPhoneIsLeftOut`, `GardenAppTest.aGardenThatCannotBeRead` |
| The other one has an older app | reads words | `GardenTest.aGardenTravelsInAMessage` |
| A new phone, a backup | the gardens come along, and none of its own is lost | `GardenTest.aPersonsGardensComeAlongInTheBackup` |
| From the shelf to the first garden and back | begun, looked at, kept | `GardenAppTest.aGardenFromItsBeginningToItsBands` |
| A number that is empty or 0 | cannot be begun, and it says why | `GardenAppTest.aGardenFromItsBeginningToItsBands` |
| A garden is sent and opened there | one touch grows the same; the second time it offers one's own | `GardenAppTest.aGardenIsSentAndGrown` |
| The page was closed for two hours | twelve days went by, and it tells what happened | `GardenAppTest.whatHappenedMeanwhile` |
| It shall wait while nobody looks | no day goes by | `GardenAppTest.itWaitsWhenItIsToldTo` |
| The phone is turned, the app goes to the back | kept, and it goes on where it was | `GardenAppTest.turnedAndLeftItIsKept` |
| The app is out of sight | no step is made | `GardenAppTest.turnedAndLeftItIsKept` |
| Somebody who does not see the picture | every tool works in the middle, everybody is in a list | `GardenAppTest.withoutSeeingThePicture` |
| The garden was given away while its page was kept | it says so | `GardenAppTest.aGardenThatIsGone` |
| A small phone with the largest letters, at night, on a tablet, lying down | all can be read and touched | `GardenAppTest.looksSmallWithLargeText`, `GardenAppTest.looksAtNight`, `GardenAppTest.looksOnATablet`, `GardenAppTest.looksLyingDown` |
| Less movement is wanted | the picture changes once a second, without anything that glides | `GardenAppTest.withLessMovementTheTimeStillGoesOn` |
| Every light, season and weather, at the full number of animals | drawn without a fault | `GardenAppTest.everyLightAndSeason` |
| Smooth on a middling phone with everybody there | 60 pictures a second are the aim, with nothing made anew for a picture; neither is measured by a test | PHONE: how smooth it is can only be seen on a real phone |
