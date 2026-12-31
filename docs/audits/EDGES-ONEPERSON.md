# Edge cases: a status for one person, then and now

## A status for one person

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Posted for one person | only they get it, and read that it is only for them; the others get nothing | `OnePersonTest.onlyThatPersonGetsItAndIsTold` |
| Deleted early | the word to delete it goes to that person alone; to everybody it would have told that there was something | `OnePersonTest.theOthersAreNotToldWhenItIsDeleted` |
| Somebody else claims to have seen it | does not count | `OnePersonTest.whoSawItCountsOnlyWhenItWasForThem` |
| A changed app sends somebody a status that names another person | not shown | `OnePersonTest.whatNamesSomebodyElseIsNotShown` |
| That person is blocked meanwhile | taken back on both sides; they cannot be chosen again | `OnePersonTest.blockedMeanwhileItIsTakenBack` |
| That person is removed meanwhile | taken back before the farewell | `OnePersonTest.removedMeanwhileItIsTakenBack` |
| Removed while the status is being written | nobody gets it, the words stay, the page says why | `OnePersonAppTest.removedMeanwhileNobodyGetsIt` |
| Posted without internet, one deleted before it went | the one goes later, the other never | `OnePersonTest.writtenWithoutInternetItGoesLaterAndDeletedBeforeThatNever` |
| A second phone, and a backup | both know for whom it is, and deleting works from both | `OnePersonTest.theSecondPhoneAndABackupKnowForWhomItIs` |
| The next status | begins with the usual choice | `OnePersonAppTest.oneIsChosenAndTheNextStatusIsForAllAgain` |
| All but one are switched off by hand | it is a status for one person | `OnePersonAppTest.severalAgainAfterOneIsAllAgain` |
| Android ends the app while a photo for one person is made | offered again for that person, apart from what was for all | `OnePersonAppTest.whatDidNotGoOutIsStillForThatPerson` |
| The notification on the lock screen | does not say that it is for one person | `OnePersonAppTest.whoGetsItReadsThatItIsOnlyForThemAndAnswers` |
| What the question before deleting says | names the person instead of everybody | `OnePersonAppTest.iSeeForWhomItIsAndWhatDeletingDoes` |
| A small phone and large letters | everything is reached, no word is broken | `OnePersonAppTest.onASmallPhoneWithLargeLettersItCanBeChosen` |

## Then and now

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Nobody has allowed anything | only one's own old pictures are kept | `FacesTest.onesOwnStayAndOthersKeepNothingUnlessTheyMay` |
| Switched off again | the pictures and their files go on the other phone | `FacesTest.switchedOffTheyAreDeletedThere` |
| Allowed for all but one, and then for all | the last choice counts; a new contact hears it by itself | `FacesTest.oneContactIsAnExceptionUntilItIsSetForAll` |
| Only the name changes, and the same picture comes again | it is not kept as an old one | `FacesTest.aChangeOfNameKeepsNoPictureTwice` |
| One is deleted | it goes from the other phones and does not come back | `FacesTest.aDeletedOneGoesThereAndDoesNotComeBack` |
| Blocked, unblocked, removed | nothing is kept; after unblocking the choice holds again | `FacesTest.blockedOrRemovedNothingStays` |
| A stranger sends a permission | nothing begins with it | `FacesTest.aStrangerCannotAllowOrDeleteAnything` |
| Very many or very large pictures | at most 36 own, 12 of each contact, 20 MB together; the oldest go | `FacesTest.thereIsALimit` |
| Files without an owner are swept | old pictures have one | `FacesTest.theSweepLeavesThem` |
| A second phone | has the same pictures and choices, and follows | `FacesTest.theSecondPhoneHasThemAndFollows` |
| A backup from before the permission was taken back | what the new phone says is told to the contacts again | `FacesTest.aBackupBringsThemWithPhotosAndLeavesNoHolesWithout` |
| A contact comes with a new account | their pictures and the choice go along | `FacesTest.theChoiceMovesToTheNewAccountOfAContact` |
| A file is missing, the book is damaged | left out, and the next change begins anew | `FacesTest.halfABookIsAnEmptyOne` |
| Movement switched off | the pictures stand half way at once | `ThenAppTest.withoutMovementItStandsHalfWayAtOnce` |
| A screen reader | the bead says how much of which picture is there | `ThenAppTest.myPicturesAreWovenThreadByThread` |
| No old picture yet, or not allowed | the page says why | `ThenAppTest.withoutAnOldOneThePageSaysWhy` |
| A small phone and large letters | no word is broken, all is reached | `ThenAppTest.onASmallPhoneWithLargeLetters` |
