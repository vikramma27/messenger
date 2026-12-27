# Edge cases: photos, videos and contacts that are chosen, sent, saved and looked at

Written on 27 December 2026 on branch `photos`. Paths are under `android/app/src/main/java/app/relay/`. Verdict: right / wrong / better possible.
Tests: `PhotoWeightTest` (size and kind), `GalleryTest` (choosing), `CopiesTest` (saving, large look); phone steps in `scripts/device/photos.py`.

## How a photo goes

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| A photo of a camera | `ui/Attach.kt` image(): 2048 dots on the longer side as WebP; in HD up to 4096 | right | `howLargeAPictureGoes`, `aPhotoTakesClearlyLessRoomThanBefore` |
| A photo that lies on its side in the file | stands upright, and says no place | right | `aTurnedPhotoStandsUprightAndSaysNoPlace` |
| A page of the screen, a drawing | keeps every dot where that takes no more room than a photo | right | `aPageOfTheScreenStaysAsItIsToTheDot` |
| A very long page | the shorter side keeps 1080 (HD 1440) dots, never more than 16 million altogether and never more than 8192 on the longer side: the version before opens and draws no more | right | `howLargeAPictureGoes`; step `photos:toold` |
| A very long page on Android 8, looked at closely | the graphics chip leaves out a picture longer than it takes, without a word: the page had arrived and was saved right, and the large look stayed blank | wrong | repaired: divided into pieces that lie over each other, no line is seen where they meet; `aPageLongerThanTheChipTakesIsThereAndWithoutALine`; step `photos:toold` |
| The same page in the chat on Android 8 | opened with every dot when it is narrow, longer than some chips take | wrong | repaired: thinned out until it goes in one piece; `noPictureOfAPageIsLongerThanThePhoneDraws` |
| The other phone has Android 8, a weak chip (4096 dots) and still version 1.1.0, and the page is longer than 4096 | the page arrives and can be saved, and its large look stays blank there until that phone has the new version | better possible | CANNOT: the older app can no longer be changed, and its update heals it; to avoid it, every phone would have to get such a page at half its width. The release says so |
| GIF, WebP that moves | goes as it is, untouched | right | `aWebpThatMovesGoesAsItIsAndAStillOneAsAPhoto` |
| Parts of the picture are nothing | on white, as before | right | `whatIsNothingInAPictureIsWhite` |
| 100 megapixels | opened at the size it is sent in, never whole | right | step `photos:huge` |
| The older app gets it | the type is written "image/WebP": it takes "image/webp" for one that moves | right | step `photos:toold` with the released 1.1.0 |
| HD for one sending | the button goes back to what the setting says for the next one | right | `hdIsChosenForOneSendingAndTheNextStartsAsUsual`, `whoAlwaysSendsInHdStartsWithIt` |
| The size on the button | was far too low for a photo with fine grain (253 kB said, 803 kB sent) | wrong | repaired: weighed from small pieces at their real size; `theSizeOnTheButtonIsAboutRight` |
| Android starts the page anew while the gallery is open | it opened again at its top, with nothing chosen | wrong | repaired: the choice, the album and the place are remembered with the page; `aNewPictureLeavesTheChosenOneAndThePlaceAmongTenThousand`, `anAlbumAndItsChoiceComeBackAfterANewStart` |
| Turned while small pictures are on their way | the threads that make them were gone, and the app fell over | wrong | repaired; `aSmallPictureAskedForTooLateIsNoCrash` |
| A page of text, before it goes | the button said 88 kB, and 200 kB went: six small pieces say little about letters | wrong | repaired: a page of the screen is weighed as a whole, the way it goes; `theSizeOnTheButtonIsRightForAPageOfText`, a tenth allowed |
| A page as tall as the screen, held to the light | the name, the day and the small pictures lay on its writing, and nobody could read either | wrong | repaired: bar and thread have a ground of their own, the page lies between them, a touch takes both away; `aPageAsTallAsTheScreenIsNotCoveredByTheBars`, also with large letters on a small screen and on a tablet |
| Two taps on a page many screens long, or on a panorama | it came six times closer at most, and some pages went past the sides of the screen | wrong | repaired: to the width of the screen, or its height for a panorama, at the place that was touched; `twoTapsBringALongPageToTheWidthOfTheScreen` |
| Somebody just added, whom the phone has not sorted in yet | two of them stood under one name, with the numbers of both | wrong | repaired; `oneNumberOfTheAddressBookIsChosenInTheApp` |
| Letters twice as large | the number in the circle was cut below | wrong | repaired: the circle grows with the letters; `howItLooks` measures it |
| The size comes a moment after the page | the button grew and pushed "View once" from under the finger | wrong | repaired: its room is kept; `theOtherButtonsStayWhereTheyAreWhenTheSizeComes` |
| Brighter lights of new phones (Ultra HDR) | the extra layer is not kept, as before | better possible | PHONE: only a phone that takes and shows such pictures could prove it |

## Choosing

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| First time | our own words, then Android's question | right | `ourOwnWordsComeBeforeAndroidsQuestion` |
| Refused, to us or to Android | Android's window at once, now and later; the way back is in Settings, Storage and data | right | `whoSaysNoGetsAndroidsWindowNowAndLater` |
| Refused, on Android 9 | the window for documents opens, as it did in 1.1.0. On the virtual phone it said "No items", and its side list had "Recent" and "Downloads" but no "Images", though Android's own list of pictures knew all 151, none older than 16 days. The cause is not found; the way back in Settings stays | right | step `photos:gallery`, Android 9. PHONE: whether a real phone with Android 9 or older offers its pictures there |
| Only some photos (Android 14 and later) | a line says so, "Choose more" opens Android's choice | right | `onlySomePhotosWithAWayToMore` |
| The right is taken away while the app is closed | asked again in our words | right | `aRightThatWasTakenAwayIsAskedForAgain` |
| A picture taken while the gallery is open | appears by itself, the choice stays | right | `aNewPictureAppearsByItselfAndADeletedOneGoes` |
| A chosen picture is deleted elsewhere | leaves the choice, the numbers close up | right | `aNewPictureAppearsByItselfAndADeletedOneGoes` |
| More than twenty | the twenty-first is refused in words | right | `theTwentyFirstIsRefusedInWords` |
| Ten thousand pictures | the first three hundred are shown at once, small pictures only for what is seen | right | `tenThousandPicturesAreNotTenThousandLoads`; step `photos:gallery` |
| A finger flings through very many pictures | on virtual phones without a graphics chip behind Android's own list of settings, within the limit of 10 points of late frames. Android 16, ten thousand, two runs: 96.6 and 98.0 of 100 late against 91.3 and 88.5, the middle frame 85 and 109 ms against 89 and 93. Android 9, 150 pictures, two runs: 99.6 and 100 against 96.0 and 97.0, the middle frame 101 and 150 ms against 73 and 89 | right | step `photos:gallery`. PHONE: whether it is smooth on a real phone is not shown by this |
| A file the phone lists and cannot open | a sign instead of the picture; the send page says it goes as a file | right | `aFileThatIsNoPictureGoesAsAFile` |
| The phone has no pictures | says so; with a camera the tile alone | right | `aPhoneWithoutPicturesOffersTheCamera` |
| A number twice in the address book, from two accounts | stands there once | right | `oneNumberOfTheAddressBookIsChosenInTheApp` |
| A contact with several numbers | unfolds, and one is chosen | right | `oneNumberOfTheAddressBookIsChosenInTheApp` |
| A contact without a number | is not listed: there is nothing to give | right | `oneNumberOfTheAddressBookIsChosenInTheApp` |

## Saving what arrives, and the large look

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| Not switched on | nothing leaves the app | right | `nothingIsLaidThereUnlessItIsWanted` |
| View once, disappearing | never copied | right | `whatArrivesFromNowOnIsLaidThereOnce`, `aHiddenChatAndWhatDisappearsStayInTheApp` |
| Hidden chat | only when switched on for that chat itself | right | `aHiddenChatAndWhatDisappearsStayInTheApp` |
| The phone is full while it is written | nothing cut stays; it is not tried again before the next start | right | `aFullPhoneLeavesNothingCut` |
| A backup brings old pictures back | not copied again: only what is newer than the app on this phone | right | `whatIsOlderThanTheAppHereIsNotCopied` |
| The message is deleted later | the copy stays, and the setting says so | right | `aCopyStaysWhenItsMessageIsDeleted` |
| Reply from the large look | the chat opens with the picture quoted; not offered where nothing can be written | right | `aPictureIsAnsweredFromItsLargeLook` |
| What is answered has no words of its own: a photo, a film, a voice message | above the field stood "Message" and nothing else, however the answer was begun | wrong | repaired: its kind and its small picture, as in the answer that is sent; `aPictureIsAnsweredFromItsLargeLook` |
| What is answered may be seen once | its small picture would stand above the field, large enough to be made out | wrong | repaired: it is named, without a picture; `whatIsSeenOnceIsNotShownAboveTheField` |
| The large look of a picture of a hidden chat, and "Reply" in it | asks for no lock again: it opens only from inside the chat that was unlocked, is covered, and closes with it when the app goes | right | `theLargeLookOfAHiddenChatClosesWithIt` |
| The knot at the edge of the gallery, once the hand is gone | was taken away at once, its fading was never seen | wrong | repaired: it stays until nothing of it is seen; `theKnotAtTheEdgeFadesAway` |
| The knot is held, far back in the years | beside it stood "November 24" for November 2024: one reads a day | wrong | repaired: the month with its whole year; `theKnotAtTheEdgeFadesAway` |
| The large look of a held picture, by day | the clock and the battery were white on the light ground: its window took the signs of the keypad, and the wish of the page went to the window below | wrong | repaired: each window has its own signs; `theClockIsSeenOverTheHeldPicture` |
| GIF in the large look | moves, unless less movement is wanted | right | `aGifMovesInItsLargeLook`, `aGifStandsStillWhereNoMovementIsWanted` |
