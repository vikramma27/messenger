# Edge cases: four things about the chat

Written 28 December 2026: a call asks first, the notes of calls carry the sign of the app, the key that sends, and reactions nobody misses.
App tests are in `AskCallTest`, `CallLookTest`, `SendSignTest` and `UnseenReactionsTest`; those of the store in `UnseenTest` (engine).

## A call asks first

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| The button in the bar of the chat is touched by mistake | it rang at once; now nothing rings before the yes | `AskCallTest.fromTheChatItRingsOnlyAfterTheYes` |
| Android has not allowed the microphone yet | its question comes after the yes, never before | `AskCallTest.androidIsAskedAfterTheYes` |
| The button, and the yes, are touched twice | one question, one call | `AskCallTest.aDoubleTouchCallsOnce` |
| Somebody rings while the question stands | the question goes, so that nobody says yes to the wrong thing | `AskCallTest.aCallThatComesInTakesTheQuestionAway` |
| "Call back" in the note of a missed call | opens the app and asks there | `AskCallTest.fromTheNoteOfAMissedCall` |
| A group larger than a call | the choice of whom to ring is the yes: one window, not two | `AskCallTest.aGroupAndOneLargerThanACall` |
| At a game table with one other person | the question names that person | `AskCallTest.fromATable` |
| 320 dp, the largest letters, lying down, a tablet | every word is read to its end, both answers are in sight | `AskCallTest.withTheLargestText`, `AskCallTest.lyingDown`, `AskCallTest.onATablet` |

## The notes of calls

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| A call rings, runs or was missed, on Android 11 to 16 | the sign beside the face was a telephone; now it is the sign of the app, as with messages | `CallLookTest.theSignOfTheAppStandsBesideEveryFace` |
| Android cuts the picture round | the sign drawn into it lies wholly inside the round | `CallLookTest.theOwnSignIsNeverCut` |
| A maker's Android leaves the place of the small sign out | the phone is asked, and the sign is drawn into the picture | `CallLookTest.aPhoneWithoutThePlaceIsNoticed` |
| Somebody in the call opens a table | the face of whoever asks, with the sign | `CallLookTest.whoAsksToATableIsSeen` |
| Samsung's own drawing of a call | the same question is asked there; how it looks | PHONE: the virtual phones have Google's Android, not Samsung's |

## The key that sends

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| One line, and five | the key stays on the line of the attach button and the emoji | `SendSignTest.onTheNarrowestPhone` |
| The cloth is smaller than before | what is seen is 44 dp, what takes the finger 48 dp and more | `SendSignTest.withTheLargestText` |
| It is held | asks for the time; a screen reader is told "Send later" | `SendSignTest.heldItAsksForTheTime` |
| It is the same sign elsewhere | the assistant's key, also while there is nothing to send | `SendSignTest.theSameKeyAtTheAssistant` |
| It stands under a photo and in the answer to a status | the same needle, a stitch for each word there | `SendSignTest.inTheAnswerToAStatusAndUnderAPhoto` |
| It takes the place of the microphone | the plus, the field and the key stay where they are | `SendSignTest.nothingJumpsWhenTheKeyChanges` |
| More words than stitches, and only spaces | twelve at the most; none | `SendSignTest.aStitchForEachWord` |
| Two are sent while the needle is still on its way | both go at once, the way begins anew | `SendNeedleTest.oneAfterTheOtherAtOnce` |
| Somebody writes and then waits | the thread comes to rest and no frame is asked for any more | `SendNeedleTest.theThreadComesToRest` |
| Held with movement | the hand goes round once, then the time is asked for | `SendNeedleTest.heldItIsAClock` |
| The signs in the field stood 28 dp apart | 10 dp, and 10 to the edge; each keeps 36 dp and more for the finger, none over the other or the words | `SendSignTest.withTheLargestText` |
| Only spaces are written | the camera stays, the emoji does not jump | `SendSignTest.nothingJumpsWhenTheKeyChanges` |
| The phone reads from the right | the app does not turn round: the same row | `SendSignTest.whereThePhoneReadsFromTheRight` |
| The gap between the plus and the field was 22 dp | 9 dp, as between the field and the key; the finger still has 48 dp | `SendSignTest.onAnUsualPhone` |

## Reactions nobody misses

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Two came while the app was closed | nobody saw their moment; now one after the other, in the order in which they came, once | `UnseenReactionsTest.oneAfterTheOtherAndNeverAgain` |
| The app was ended in between | they are remembered | `UnseenReactionsTest.afterAnotherStartOfTheApp` |
| More than five | five one by one, the rest together in one movement | `UnseenReactionsTest.whatIsLeftAfterSomeComesTogether` |
| Taken back, changed, or the message deleted before anybody looked | nothing; only the last sign; nothing | `UnseenReactionsTest.takenBackChangedAndDeletedBefore`, `UnseenTest.changedTakenBackAndDeleted` |
| It changes in the very moment in which it is to be shown | the new one waits, nothing is lost | `UnseenTest.changedTakenBackAndDeleted` |
| The same sign arrives once more after it was seen | nothing | `UnseenTest.anotherSignIsNewAgain` |
| Its message is far up, nothing is unread | the page goes there calmly and comes back | `UnseenReactionsTest.thePageGoesThereAndComesBack` |
| Its message is far up, and there are unread messages | the page stays; a small sign tells of it and leads there | `UnseenReactionsTest.nobodyIsTakenAwayFromTheUnread` |
| The chat is open, but the phone is locked | counts as not seen | `UnseenReactionsTest.behindTheLockItIsNotSeen` |
| Several people in a group | each has a moment | `UnseenTest.severalPeopleInAGroup` |
| One's own other phone reacts | nothing; what others do waits on each phone | `UnseenTest.theOwnOtherPhone` |
| The list of chats is open | the row has a small moment, and the chat still has its own; a hidden chat says nothing | `UnseenReactionsTest.atTheRowOfItsChat` |
| No movement is wanted | the messages are lit, all at once | `UnseenReactionsTest.withoutMovementItIsOnlyLit` |
| Many at once on a slow phone | the pictures are made in the first frame and then only moved | `ChatWorkTest.manyTogether` |
| The chat is emptied or deleted | nothing is left in the store | `UnseenTest.changedTakenBackAndDeleted` |
