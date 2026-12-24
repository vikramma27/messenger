# Edge cases: in and around a chat (24 December 2026)

Area: writing, sending, answers, changes, deleting, forwarding, reactions, polls, events, lists, reminders, planned messages,
hidden and archived chats, search, voice, stickers, link cards, wallpaper. Pictures, videos and files, calls and notifications,
and people/groups/accounts belong to other reviews; faults seen there are listed at the end.

Verdicts: right / wrong / better possible. "Repaired" names the test. Tests: `ChatEdgesTest` (core), `ChatEdgesAppTest` (app).
Line numbers are those of the code before the repair.

## Repaired

| case | what happened (file:line) | verdict | what was done (test) |
|---|---|---|---|
| Words, view once, captions, drawing, cutting and order on the send page when the lock appears, the phone is turned or Android ends the app | all in `remember`, lost; only the picked files came back (ui/Send.kt:146-149, Conversation.kt:138) | wrong | the page is kept sealed with the phone's key outside backups until it is closed or sent (`theSendPageKeepsWordsAndViewOnceThroughTheLockAndTurning`) |
| A message whose picture cannot be made (file moved, phone full) | taken back, the words with it, one short line (core/Media.kt:166-169, ui/Send.kt:221) | wrong | the reason is said and the words go back into the box and the chat's draft (`aPictureThatCannotBeMadeGivesTheWordsBack`) |
| An answer or a change in progress when the lock appears, the phone is turned, or another page opens | `Writing` in `remember`: the next Send went as a plain message (ui/Conversation.kt:135) | wrong | kept by guid and read again; a message that went meanwhile is let go (`anAnswerInProgressSurvivesTheLockAndTurning`) |
| Draft of a chat when a forward, a share or a planned message arrives in it | cleared by every message shown (core/Chats.kt:57) | wrong | only the composer clears its draft (`aDraftStaysWhenAForwardArrivesInTheChat`) |
| Answer to a message deleted for everybody or run out while the answer was written | the old words and picture were quoted and sent again (core/Chats.kt:128) | wrong, privacy | the message is read again; gone means no quote (`anAnswerToADeletedMessageDoesNotQuoteIt`) |
| Change saved after the message was deleted, after 24 hours, too long or empty | field cleared, nothing said, words lost (core/Chats.kt:233-234) | wrong | the reason is said and the words come back (`aChangeThatCannotBeMadeSaysWhy`) |
| Reaction on a message that went while the sheet was open | stored and sent (core/Chats.kt:288) | wrong | nothing happens (`noReactionOnAMessageThatWent`) |
| Two quick taps on a poll | the second built on the old screen and undid the first (ui/Bubble.kt:630) | wrong | each tap is counted against the stored choice (`twoQuickTapsOnAPollBothCount`) |
| "Keep this sticker" twice | a second copy on the shelf (core/Chats.kt:143) | wrong | kept once (`aStickerIsKeptOnce`) |
| Forward of a message deleted while "Forward to" was open; forward to several chats, one no longer writable | the old text went; the first refusal stopped all later chats (core/Chats.kt:322, 338) | wrong | messages read again; other chats still get theirs and the person is told which could not (`forwardingTakesWhatIsThereNowAndTheOtherChatsStillGetIt`) |
| Planned message rewritten | names dropped, link card kept without its link (core/Chats.kt:178) | wrong | names kept where they still stand, card goes with its link (`aPlannedMessageChangedAfterItWentSaysSo`) |
| Planned message rewritten or moved after it went | silent; "It goes out ..." said anyway (core/Chats.kt:171-176) | wrong | "It has already gone out." (same test) |
| Link card from a changed or hostile app: any scheme, any address, any length; a tap opened it | stored and opened as received (core/Inbox.kt:140, ui/Bubble.kt:414) | wrong, safety | only http(s) that stands in the words, title 200 and text 400 characters; only web pages open (`aLinkCardFromElsewhereIsOnlyAWebPageInTheWords`) |
| Unread messages in a hidden chat | counted on the Chats tab (ui/Home.kt:123) | wrong, privacy | not counted (`aHiddenChatGivesNothingAwayAndClosesWhenTheAppGoes`) |
| Hidden chats open, the app goes to the background | still open on return (ui/ChatList.kt:449) | wrong, privacy | closed again (same test) |
| Search excerpt in a long text without spaces (address, Chinese, Japanese) | started at the beginning, the match not seen (ui/Search.kt:108) | wrong | starts shortly before the match (`aFoundWordIsSeenInALongTextWithoutSpaces`) |
| Search while it runs | "Nothing found" showed before the results (ui/Search.kt:60, 85) | wrong | only once the words on screen were searched; not checked by a test |
| Voice message that cannot go (left the group, no longer connected) | recorded voice lost; a draft was dropped although it failed (ui/Composer.kt:417, 443; Conversation.kt:262) | wrong | sending waits for the result; on failure it stays as a voice draft and the answer comes back; not checked by a test |
| Hands-free recording for minutes | the screen went dark and ended it into a draft (ui/Composer.kt:484) | better possible | the screen stays on while recording; not checked by a test |
| Back while the emoji panel is open | left the chat (ui/Composer.kt:199) | wrong | Back closes the panel first; not checked by a test |
| A missed reminder given another time | never rang (ui/Collect.kt:230, core/Db.kt:463) | wrong | rings at the new time; not checked by a test |
| "Remind me" on an event tapped twice | two reminders (ui/Cards.kt:258) | wrong | one, moved; not checked by a test |
| Adding to a shared list that can no longer be written | the typed item was lost (ui/Collect.kt:150) | wrong | comes back into the field; not checked by a test |
| Wallpaper: the photo of all chats, then "Set for this chat" | blank wallpaper (ui/Wallpaper.kt:325) | wrong | the photo becomes the chat's own; not checked by a test |
| Wallpaper photo when the phone is full | the app crashed, the old file could be cut (ui/Wallpaper.kt:225) | wrong, crash | written aside first, the person is told; not checked by a test |

## Right as it is

| case | where |
|---|---|
| Typed text when the app is left or killed: kept as the chat's draft | ui/Composer.kt:211-213 |
| Text send fails: words come back into the box | ui/Composer.kt:229 |
| Voice draft kept sealed when the app goes, Back while recording asks | ui/Composer.kt:214, Audio.kt:410 (VoiceRecordTest) |
| Recording refused while in a call; microphone in use said plainly | ui/Composer.kt:381-384 |
| Polls: a single choice counts once whatever arrives; closed polls refuse votes | ui/Bubble.kt counted (WritingTest), core/Chats.kt:747 |
| Pin and unpin on a deleted message do nothing | core/Chats.kt:295 |
| A planned message that comes much too late waits for the person | core/Chats.kt:204 |
| Hidden chat opened from outside asks first | ui/Root.kt:143 |
| Search runs only on this phone and says so | ui/Search.kt:87 |
| Messages longer than allowed are refused with words | core/Chats.kt:124, ui/Words.kt |
| A deleted list closes its page and says so | ui/Collect.kt:146 |
| Forward of a view-once file is not offered | ui/Conversation.kt:423 |

## Left, with the reason

| case | where | verdict | what it would take |
|---|---|---|---|
| Poll, event, drawing, contact card, forward and share choices, rewrite sheet lost when the lock appears | ui/Composer.kt:669, Cards.kt:84, 191, Stickers.kt:119, Collect.kt:286, 321, Waiting.kt:329 | wrong | the same keeping as the send page, sheet by sheet |
| Mentions of a draft lost when leaving the chat; two people with the same name | ui/Composer.kt:141, 149 | wrong | store mentions with the draft (a Kv row per chat) and track positions |
| Reply bar stays when the answered message is deleted (no quote goes now) | ui/Composer.kt:244 | better possible | clear `w.reply` when its message goes |
| Tap on the field while the emoji panel is open shows both | ui/Composer.kt:260 | wrong | close the panel on a tap in the field |
| Selection mode: tapping a photo, voice or link opens it instead of selecting | ui/Bubble.kt:221, 469, 504 | wrong | a clickable layer over the bubble while selecting |
| A voice draft cannot be kept while a message is changed | ui/Composer.kt:251 | wrong | show the text row while changing |
| Delete on a voice draft right after "Stop and listen" can come back | ui/Composer.kt:406, 429 | wrong | keep the save job and join it before dropping |
| Voice draft stays after "Clear chat" or "Delete this chat"; voice keeps playing a message deleted under it | core/Chats.kt:88-99, Audio.kt:323 | wrong | drop the draft and stop the player from the erase event |
| A notification sound pauses a voice message for good | ui/Audio.kt:213 | better possible | keep focus on a short loss and go on after it |
| "Play on" looks only at the newest 200 messages | ui/Conversation.kt:192 | wrong | ask the database for the next voice message after this one |
| Right-to-left: slide to cancel still needs a slide to the left | ui/Composer.kt:504 | wrong | mirror the direction |
| Pinned voice, document or sticker called "Photo" | ui/Conversation.kt:330 | wrong | pass the real kind |
| Edit with all words erased does nothing | ui/Composer.kt:219 | better possible | offer to delete the message |
| Copy of several messages has no names or times; copy after a selected one went copies old words | ui/Conversation.kt:470-474 | better possible | keep guids, read again, prefix name and time |
| A planned message waits in the outbox longer than 12 hours when the phone is offline | core/Chats.kt:199-206 | wrong | the same limit for unsent planned messages |
| The service time offset is lost when Android ends the app: planned messages early or late on a wrong clock | core/Engine.kt:105 | wrong | keep the offset in Kv |
| "Empty the chat" also cancels planned messages without saying so | core/Chats.kt:90, ui/Info.kt:243 | wrong | name the count in the question |
| Editing a list item while somebody ticks it undoes the tick | ui/Collect.kt:166 | wrong | change only the words, read inside the transaction |
| Archived chats in a folder, filter "Later" with only archived planned messages, all chats put away hides "New chat" | ui/ChatList.kt:123-205 | wrong | count and show consistently |
| Selection kept across filters; archiving several says nothing | ui/ChatList.kt:134, 369 | better possible | clear on change; "N archived" with Undo |
| Filter and gallery tab reset after opening a chat | ui/ChatList.kt:124, Info.kt:310 | better possible | `rememberSaveable` |
| More than 200 search matches cut without a word | core/Db.kt:309 | better possible | "200+" and more on demand |
| A new kind of message from a newer app shows nothing | core/Content.kt:171 | better possible | an "Update the app to see this" line |
| Link preview fetched on every pause in typing, its picture uploaded before sending, no way to remove the card | ui/Composer.kt:298, WebCard.kt:74 | better possible | upload on send, a close button |
| Sender of a view-once never learns it was opened | ui/Bubble.kt:495 | better possible | an "opened" receipt |
| Change of an event deleted from another phone can throw | ui/Cards.kt:188 | wrong | decode with `runCatching` and go back |
| Closing a poll asks nothing | ui/Bubble.kt:640 | better possible | a question first |
| Hidden reminders cannot be seen or cancelled | core/Db.kt:462 | better possible | list them behind the lock |
| Time sheet open over midnight keeps "today" | ui/Waiting.kt:93 | wrong | recompute at the change of date |
| "Mute" on a muted chat unmutes at once | ui/Info.kt:286 | better possible | always open the sheet |
| An 11th chat when forwarding does nothing | ui/Collect.kt:256 | better possible | say "Up to 10 chats" |
| A hidden chat page itself stays open after the app goes (only the list closes) | ui/Conversation.kt | better possible | close a hidden chat on ON_STOP as the list does |
| Export of a chat | none | better possible | a streamed text export |
| Phone call while recording a voice message on the chat screen | ui/Composer.kt:378 | not checked, needs a real phone | audio focus while recording |
| Picker grants after Android ended the app: the kept send page may find its files unreadable | ui/Send.kt | not checked, needs a real phone | copy picked files into the app at once |

## Seen in other areas

- Camera button sends without the answer in progress (ui/Camera.kt:55: `reply = null`).
- A view-once picture is burned only when its viewer closes; killed in between, it opens again (ui/Viewer.kt:133).
