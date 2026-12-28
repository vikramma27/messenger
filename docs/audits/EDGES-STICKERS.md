# Edge cases: stickers (28 December 2026)

The library of our own (`scripts/stickers`, `ui/Yarnfolk.kt`), the shelf (`ui/Shelf.kt`), the free sets (`ui/FreeSets.kt`), what is brought in (`core/Stickers.kt`, `ui/BringIn.kt`, `ui/Bring.kt`).

| Case | What happened before, or what holds | Closed by test |
|---|---|---|
| A sticker of the library is empty, cut off at the edge, or stands still | none is, at no eighth of its movement | `YarnfolkTest.everyOneIsPaintedWholeAndMoves` |
| The end of the movement does not meet its beginning | it is the same picture | `YarnfolkTest.everyOneIsPaintedWholeAndMoves` |
| Letters too small in a chat | none lower than 8 dp in a sticker of 120 dp | `YarnfolkTest.everyWordCanBeReadInAChat` |
| Two stickers with one number, a pack without stickers | not possible | `YarnfolkTest.theLibraryIsWhole` |
| The other person has an older app, or Android 8 | an ordinary WebP of 400 dots; its first picture is whole | `YarnfolkTest.aSentOneIsAnOrdinaryFile` |
| The app was ended while the file was being written | the half file is made again | `YarnfolkTest.aHalfWrittenFileIsMadeAgain` |
| Searched in Tamil, Hindi, Tanglish or by an emoji | found | `ShelfTest.theSearchKnowsTamilHindiAndEmoji`, `YarnfolkTest.theyAreFoundByWhatOneWouldType` |
| Searched for a word nobody knows | says so and names examples | `ShelfTest.theSearchKnowsTamilHindiAndEmoji` |
| Much lies in the shelf | "Draw one" and "From a photo" stay first | `ShelfTest.drawOneAndFromAPhotoStandFirst` |
| "ok" is the beginning of "okra", or of a sentence | nothing is offered | `ShelfTest.aShortWordOffersStickersAndOneTouchEndsThat` |
| The offers are not wanted | one touch ends them, a switch brings them back | `ShelfTest.aShortWordOffersStickersAndOneTouchEndsThat` |
| An offered sticker is chosen | it takes the place of the word; the word is not sent as well | `ShelfTest.anOfferedStickerTakesThePlaceOfTheWord` |
| One of ours is received and kept | a favourite, no second file | `ShelfTest.aReceivedOneOfOursIsKeptAsAFavouriteAndShowsItsPack` |
| A name from another phone with a path, a line end, turned writing or tags | read as a label only, cleaned | `ShelfTest.aStrangeNameIsJustASticker` |
| A sticker is saved or shared outside | under a plain name with an ending | `ShelfTest.oneOfOursIsSentAsAnOrdinaryFileWithItsMeaning` |
| A sticker file holds broken pictures, the same one twice, the small picture of the pack | the good ones are shown, the rest is counted | `ShelfTest.aSharedStickerFileIsShownFirstAndThenKept` |
| A file that only calls itself a sticker file, an empty or a cut one | says so, nothing is kept | `ShelfTest.aDamagedOrForeignFileSaysSoAndChangesNothing` |
| A sticker file is opened in a file manager | comes to the same page | `ShelfTest.aStickerFileOpenedInAnotherAppComesToTheSamePage` |
| The same stickers are brought in again | nothing is kept twice, and that is said | `ShelfTest.sharedPicturesCanBeKeptInsteadOfSent` |
| A folder with photos, hidden folders and stickers of a kind we cannot show | only its stickers; the others are counted | `ShelfTest.aChosenFolderGivesOnlyItsStickers` |
| A photo of 12 million dots; a picture that claims to be 2 thousand million dots wide | small; left out | `ShelfTest.hugePicturesBecomeSmallOrAreLeftOut` |
| The keyboard gives a screenshot, a GIF or a large picture | a picture with its last look, as before | `ShelfTest.onlyAStickerFromTheKeyboardIsASticker` |
| The pack from the website is changed, longer, cut or missing | thrown away unread, nothing is left behind | `ShelfTest.thePackFromTheWebsiteIsTakenOnlyWhole` |
| A name in that pack leads out of its folder | not written | `ShelfTest.thePackFromTheWebsiteIsTakenOnlyWhole` |
| A zip that unpacks to far more than it says, or has thousands of entries | stopped as soon as it is more than a pack can hold | `StickerTest.aPackThatWantsToFillThePhoneIsStopped` |
| A WebP whose lengths, sizes or places are not true | refused before a single dot is decoded | `StickerTest.aFileThatLiesIsRefused` |
| A sticker tells where, when or with what it was made | taken out before it is kept | `StickerTest.whereItIsFromIsTakenOut` |
| "sirippu", "siripu", "Sirippu!"; "kovam", "kobam" | the same word | `StickerTest.wordsFindAStickerHoweverTheyAreWritten` |
| A new phone is linked | before: kept stickers came as empty places, their files never; now the files, packs, favourites and the last ones come along | `StickerTest.packsAndFavouritesComeAlongToALinkedPhone` |
| A sticker is taken off the shelf that was used lately and is a favourite | gone from every list | `StickerTest.aPackComesIntoTheShelfOnceAndGoesAgain` |
| Five hundred stickers of one's own | only those that are seen are there; the others cost nothing | `ShelfTest.ofFiveHundredOnlyThoseThatAreSeenAreThere` |
| Pictures are shared on a small phone | before: the offer to keep them took the place of the chats; now it stands below them in the list | `NineMediaTest.aPhotoGoesToThreeSmall` |
| A sticker of the library stands still | before: three did; now the maker refuses it | `YarnfolkTest.everyOneIsPaintedWholeAndMoves` |
| Searched while the shelf stands far down | before: the finds began somewhere in the middle; now the best one is seen first | `ShelfTest.theShelfLooksGood` |
| A movement ends elsewhere than it began | before: seven jumped when they began anew, and "OUT!" rested with its arm half down; now the maker refuses it | `YarnfolkTest.everyOneIsPaintedWholeAndMoves` |
| Less movement is chosen while a sticker moves in the chat | before: it ran on; now it goes back to its first picture | visit `stickers:smooth` |
| The row of packs is pulled sideways at the lower edge of a phone without keys | Android takes the finger: the page slides aside for the next app, the row stands still | wrong | repaired: the row lies over the stickers; `ShelfTest.theRowOfSignsLiesOverTheStickers`, visit `stickers:free` |
