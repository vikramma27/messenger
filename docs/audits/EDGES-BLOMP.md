# Edge cases: the copy at Blomp, and the chats at a second place (28 December 2026)

The way to Blomp (`work/Blomp.kt`, on `work/PieceShelf.kt`), the second place (`core/Attic.kt`, `work/Attics.kt`), the pages (`ui/BlompPage.kt`, `ui/CloudPage.kt`).

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| The older way in (v2.0) is taken down | v3 is used; a wrong password is never tried at both | new | `BlompTest.theDoorSaysWhy` |
| Wrong password, locked, closed, password expired, storage not open yet, full, busy, no network, wrong clock, unsafe line | each has a sentence of its own | new | `BlompPageTest.eachTroubleHasItsOwnWords` |
| The password was changed at Blomp, and the copy runs several times a day | asked once, then after half an hour, an hour, two … up to sixteen; pressing Connect always asks | new | `BlompTest.aWrongPasswordIsNotTriedAgainAndAgain` |
| The token ends in the middle of a large file, or for six questions at once | one new token, the file goes on | new | `BlompTest.aTokenThatEndsInTheMiddleIsExchangedOnce` |
| The catalog names an address with http, or none, or nonsense | https, then Blomp's own address, or it stops; nothing goes over an open line | new | `BlompTest.nothingGoesOverAnOpenLine` |
| A large file breaks off, and the app forgets everything about it | only the missing pieces go up | new | `BlompTest.aLargeFileGoesInPiecesAndABreakCostsOneOfThem` |
| A byte turns over on the way, or somebody changes a piece there | found by its MD5 and sent again; or not relied on | new | `BlompTest.aByteThatTurnedOverOnTheWayIsFound` |
| The list there is some seconds behind | nothing is deleted before the piece itself was asked for | new | `BlompTest.aListThatIsBehindTakesNothingAway` |
| Files of the person in the same container, also inside a folder of the same name | left alone | new | `BlompTest.whatIsNotOursIsLeftAlone` |
| The container is not there yet | made once | new | `BlompTest.theContainerIsMadeWhereItIsMissing` |
| Thousands of names, or a place that gives fewer at a time than asked for | read to the end | new | `BlompTest.aLongListComesInPages` |
| The app is closed while the person confirms the letter in the browser | the address is still there, the password is not | new | `BlompPageTest.anAccountIsOpenedInTheBrowserAndThePageWaits` |
| Blomp loses everything | Google opens the chats with the same code | new | `BesideTest.whenTheFirstIsGoneTheSecondOpensWithTheSameCode` |
| The chats came back from Google, and Blomp is still there | connected again it goes on, the photos come back | new | `BesideTest.fromTheSecondBackToTheFirst` |
| One of the two places is full, shut or gone | the other one goes on; the page says which is behind | new | `BesideTest.troubleAtOneNeverStopsTheOther` |
| A new code while the second place cannot be reached | the old card there opens with the old code until it is replaced | new | `BesideTest.aNewCodeIsForBoth` |
| The Drive holds the copy of another account or phone | not touched without a word of the person | new | `BesideTest.whatAnotherAccountKeepsThereIsNotTouched` |
| A copy in the Drive from 1.4.1 | goes on unchanged; the move is offered once | new | `BlompPageTest.aCopyInTheDriveFrom141StaysAndIsOfferedTheMoveOnce` |
| Nobody signs in at Blomp for ten months | a quiet reminder, again after two weeks | new | `BlompPageTest.onceAYearTheAccountWantsToBeSeen` |
| The real Blomp | the same steps as in the tests | new | PHONE: `LiveBlompTest`, started by hand with an account (build.yml, blomp) |
