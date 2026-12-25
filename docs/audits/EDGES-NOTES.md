# Edge cases: notes to oneself (25 December 2026)

The place "Note to self": the cloth (`ui/Notes.kt`), the patches (`ui/Bubble.kt`), what is chosen (`core/Notes.kt`).

| Case | What happens now | Verdict | What was done |
|---|---|---|---|
| Nothing kept yet | says what the place is for; no cloth, no choices | new | `NotesPageTest.anEmptyPlaceSaysWhatItIsFor` |
| The first note | the cloth begins, "1 note" | new | `NotesPageTest.anEmptyPlaceSaysWhatItIsFor` |
| Notes of every kind, light, dark, black | each kind has its colour and its weave | new | `NotesPageTest.lightDarkAndTheirKinds` |
| What is chosen under the cloth and what the list shows | the same notes in the same order, for every choice | right | `NotesTest.theClothAndTheListChooseTheSame` |
| Notices, calls, deleted notes | are no notes | right | `NotesTest.theClothAndTheListChooseTheSame` |
| Done by mistake | the same touch opens it again | right | `NotesPageTest.oneTouchTiesItOffAndAnotherOpensItAgain` |
| Done on one device | known on every own device, also with an older app (it shows the sign as a reaction) | right | `NotesTest.everyOwnDeviceKnowsWhatIsKeptAndDone` |
| A tag in Tamil, with its vowel signs; "Nr. #12"; "C#"; an address with # | only words with # in front | right | `NotesTest.tagsAreWordsOfEveryScript` |
| A new note with the chosen tag, and one without | the first comes in at once, the second stays out | right | `NotesPageTest.aTagPutsNotesTogether` |
| The last note of the chosen kind is deleted | the choice goes, all notes are shown | right | `NotesPageTest.aTagPutsNotesTogether` |
| Pulling the cloth, a touch on it, a screen reader's slider | the list goes there, and the cloth follows the list | new | `NotesPageTest.theClothRunsThroughTheNotes`; new:notes |
| A note comes in while the page is open | the shuttle weaves it in; without movement it is simply there | new | `NotesPageTest.aNewNoteIsWovenIn` |
| A note is weeks old | it can still be changed; messages to others for a day | better | `NotesTest.aNoteIsChangedAlwaysAndAMessageForADay` |
| "Delete for everybody" on a note | made no sense, and left "Message deleted" behind | better | one "Delete" with "Undo": `NotesPageTest.theActionsOfANoteAreThoseOfANote` |
| New chats vanish by themselves (setting) | the notes took the same timer and went too | wrong | repaired: notes stay; `NotesTest.notesDoNotVanishBecauseNewChatsDo` |
| A message of another chat is kept | "Note to self" in its actions; the other side hears nothing of it | new | `NotesPageTest.aMessageOfAnotherChatIsKept` |
| A long press on the app's sign | "New note" with the keyboard open, once: not again on the way back from another page | new | `NotesPageTest.aLongPressOnTheAppsSignLeadsToANewNote` |
| The notes are hidden | the way from the app's sign goes, an old one asks for the lock first | right | `NotesPageTest.aLongPressOnTheAppsSignLeadsToANewNote` |
| Small phone, lying down, large text, tablet | the cloth gets narrow or steps aside, nothing is cut | right | `NotesPageTest.onTheNarrowestPhone`, `lyingDown`, `withLargeText`, `onATablet` |
| A jump to an old note while many notes were pinned since | it lands on the note; what is only told to the chat is not counted | new | `NotesPageTest.aJumpAmongTheNotesCountsOnlyNotes` |
