# Edge cases: the large movements of the places

Written 26 December 2026 on branch `places`. The cloth over each place, the opening, the turning room, rows that become pages, day and night, the seam of the vault, the torn thread of the bar.

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| A touch while a row still grows into its page | It was lost when the button moved away under the finger. The growth is only drawn now: the page takes touches where its parts will stand, and back closes it at once | `PlacesTest.aTouchWhileThePageGrowsReachesThePage` |
| Back with the finger, half way, and let go | The page grows back and stays; the second time, let go to the end, it is gone | `PlacesTest.halfWayBackAndLetGoTheChatStays` |
| The row a page came from is gone when one goes back (archived meanwhile) | The page goes back to where the row was | `PlacesTest.aRowThatIsGoneStillLetsItsPageGo` |
| A page that opens without a touch (notification, link) | It comes out of the seam at the foot of the screen, and goes back into its row where the list shows one | `PlacesTest.aPageThatNobodyTouchedForComesToo` |
| Another place is chosen while the room still turns | The last choice counts, nothing of the place between stays | `PlacesTest.theNextPlaceIsChosenWhileTheRoomStillTurns` |
| To a place and back again within a tenth of a second | The first place is there and takes touches | `PlacesTest.thereAndBackWhileItTurns` |
| A touch on a place that is still coming in | It is reached before the movement is over | `PlacesTest.aTouchOnThePlaceThatIsJustComingIn` |
| Scrolling a page with the cloth hanging open | First the cloth gathers into the bar, then the list goes on; the title stays readable | `PlacesTest.theClothGathersFirstAndTheListComesAfter` |
| The cloth is left half gathered | It decides for the nearer side | `PlacesTest.halfWayItDecidesForOneSide` |
| Back to a page whose cloth was gathered | It is as it was left | `PlacesTest.aGatheredClothStaysSoWhenThePageComesBack` |
| Chats are picked with a long touch while the cloth hangs open | The bar with the actions takes the place of the title; the rows do not jump | `PlacesTest.whoPicksChatsKeepsTheListWhereItIs` |
| The hour at its borders: sunrise, sunset, midnight | Sun and moon change at 6:00 and 19:30, the light does not jump at midnight | `PlacesTest.theHourIsWhatThePhoneSays` |
| A touch on a chat while the app still opens | The chat opens; the opening is only drawn | `PlacesTest.theOpeningTakesNoTouchAway` |
| The app is started again on the same day, or the phone is turned | The knot comes once a day, the short opening once a start, turning is no start | `PlacesTest.theKnotComesOnceADayAndTheClothOnceAStart` |
| A touch while night falls over the page | It goes through to the page below | `PlacesTest.nightIsChosenAtOnceAndHoldsNobodyUp` |
| A screen reader on a switch that is now a knot | Its role, its name and its state are the same as before | `PlacesTest.aSwitchIsStillASwitch` |
| Two touches on a switch in quick succession | Both count | `PlacesTest.twoTouchesOnASwitchWhileItIsStillTying` |
| A call of nothing, of seconds, of hours | Each has a thread that can be seen, longer for a longer talk, never wider than the page | `PlacesTest.theThreadOfACallIsAsLongAsTheTalk` |
| The list of calls read out, and filtered for missed ones | Names, times and keys as before | `PlacesTest.theCallsAreReadOutAsBefore` |
| A touch into the vault while its two cloths still fall | It reaches what they covered | `PlacesTest.whatTheClothsCoveredCanBeTouchedWhileTheyFall` |
| The next PIN is typed while the seam still shakes | The digits count | `PlacesTest.aWrongPinIsSaidAndTheNextTryGoesOnAtOnce` |
| The connection is lost, and comes back | The words say so after four seconds and go with the connection | `PlacesTest.aShortGapTearsNothingAndALongOneIsSaid` |
| A found row is opened while its thread still falls | It opens | `PlacesTest.whatIsFoundCanBeOpenedWhileItsThreadStillFalls` |
| Another place is chosen while two threads meet | The touch counts, and the meeting goes by itself | `PlacesTest.aMeetingTakesNoTouchAndGoesByItself` |
| A request is accepted | The two are connected, whatever is drawn | `PlacesTest.aRequestThatIsAcceptedIsAMeeting` |
| The row of a blocked person in the settings | It took a touch and did nothing. It leads to the person now | `PlacesTest.aBlockedPersonsRowLeadsToThem` |
| Wallpapers and the copy in Google Drive | The page did not say that they stay on this phone | `PlacesTest.theDrivePageSaysThatWallpapersStay` |
| Less movement, battery saver, Android's own switch | Everything is there at once, with a short fade | `PlacesTest.withoutMovementEverythingIsThereAtOnce` |
| The phone is turned: too low for the large cloth | The slim bar stands there, and the list has the room | `PlacesTest.aTurnedPhoneKeepsThePlaceAndShowsItsList` |
| Nobody touches anything | Two pictures two seconds apart are the same: no cloth sways for ever | `PlacesTest.atRestNothingIsDrawnAnew` |
| The smallest phone, 320 dp | No name is cut or broken, nothing is too small to touch | `PlacesTest.nothingIsCutOnTheSmallestPhone` |
| A tablet, with the rail | The same | `PlacesTest.nothingIsCutOnATablet` |
| Letters twice as large | The same | `PlacesTest.nothingIsCutWithLargeLetters` |
| The first steps on a small phone with the cloth above them | "Invite someone" still ends above the bar | `QuietPagesTest.theFirstStepIsSeenOnTheSmallestPhone` |
| Below Android 13 there is no shader | The same cloth is put together from a woven tile and lines | `FilmTest.theClothOfAnOlderPhone` draws it; how fast it is there, only such a phone can tell (PHONE) |
| Sixty frames on a middle phone | Only the drawing changes while something moves | PHONE: the virtual phone has no graphics chip |
| A phone turned on its side | Play, the assistant and one's own face, the only way to the settings, lay below the edge; now all seven fit, as signs without words | `PlacesTest.onASmallPhoneOnItsSideEveryPlaceIsInReach`, `onALargePhoneOnItsSideEveryPlaceIsInReach` |
| The largest letters in the sheet of things to send | "Document" was broken into "Documen" and "t"; a word under a bead gets smaller instead | `PlacesTest.withTheLargestLettersNoWordUnderABeadIsBroken` |
| The largest letters on the very first page of a low phone | "Invite someone" lay half behind the bar; the sentence above it gives way | `QuietPagesTest.theFirstStepIsSeenWithTheLargestLetters` |
| A word chain is looked for on the page for playing | it stands there and asks with whom; only chats of two are offered | `PlacesTest.aWordChainBeginsFromThePageForPlaying` |
| A call is asked for while the phone has no connection | the question before the call says so; one can still try | `AskCallTest.withoutANetworkTheQuestionSaysSo` |
