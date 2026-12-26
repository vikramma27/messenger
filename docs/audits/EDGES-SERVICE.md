# Edge cases: the service, the invitation page, the website

Read by a fresh reader on 25 December 2026, then each case brought about on purpose. Service tests are in `cloud/test`, tests of the engine in `android/core/src/test`.

## What was wrong and is repaired

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| A photo or file sent while a limit of the service is reached | it failed for good although the app said it keeps trying; now it waits, says why, and goes by itself | `TalkTest.aPhotoOverTheLimitWaitsAndGoesByItself` |
| The line dies while waiting messages are handed out | the next message, even a call, did not wake the phone | wake.test.ts: the line dies while waiting messages are handed out: the next one wakes the phone |
| A phone that never comes back fills its box | everybody writing to that person, and every group with them, was stopped | edges.test.ts: a phone that has not come for weeks: only its own box is full |
| A game without a timer waits for somebody whose app is closed | their phone was woken about every 35 seconds | wake.test.ts: a game: connecting, looking and going away wake nobody; only what happens at the table does |
| One account sends very big messages all day | 1,500 of them could fill the store for all | edges.test.ts: big messages take as much of the day as they need |
| Google's sign-in does not answer for a moment | taken for a refusal: no second try, the permanent notification came back | wake.test.ts: Google's sign-in is away for a moment: nothing is forgotten, and the wake-up is tried again |
| The answer to a sign-up is lost | each new try said the own name is taken; it was blocked for good. Now the next try goes on with the same account, also after a restart and with another name | `PeopleEdgesTest.aSignUpWhoseAnswerIsLostGoesOnWithTheSameAccount`; edges.test.ts: the same sign-up again finds the account it has opened, and only with the same keys |
| Google takes the key back after phones have registered | they kept no line of their own and heard nothing | wake.test.ts: a key that Google takes back later: the phones hear it and keep their own line, until it works again |
| One account writes all day without sending messages | it could use up the day of everybody | edges.test.ts: what writes without being a message counts as well, and giving something back is always possible |
| Somebody is called back to a table while their phone sleeps | the caller believed they were called; nothing arrived | wake.test.ts: called back to the table while the phone sleeps: it is woken, and hears of it until the person comes |
| My turn comes while the phone is connected but shows something else, over a line that may be dead | it was not woken | wake.test.ts: my turn comes while the app shows something else: the phone is woken, its line may be dead |
| The service is restored from its backup | one-time keys that had been used came back | recovery.test.ts: restores into a service made from nothing: the same accounts sign in with their own keys |
| The report that a file is whole gets lost | the file went after two days instead of thirty | edges.test.ts: the report that a file is whole gets lost: it is made up for |
| An invitation whose name holds a star | the page did not take the link | page.test.ts: takes every name the app can write into a link |
| The invitation on an iPhone, a computer, or Android showing the desktop page | people were sent in circles | page.test.ts: says the truth on an iPhone, an iPad and a computer |
| An account is deleted while Google is still asked about its phone | the address stayed behind | wake.test.ts: an account deleted while Google is still asked about its phone leaves no address behind |
| The day's share of the plan is used up while a phone confirms | nothing more came over that line; now the line goes on and what could not be crossed out comes once more | CANNOT: the plan's own limit is Cloudflare's answer to a write and cannot be ordered up here; the order (first the line, then the store) is in `home.ts`, and a message that comes twice is shown once: live.test.ts: a message sent twice, or later to somebody else, keeps the list right |
| Signals of a call that ran out of time are still counted | every message was stored needlessly | edges.test.ts: signals that ran out of time do not stand in the way of the next message |
| Cloudflare refuses the relay key | 300 refusals used up the month of relayed calls | edges.test.ts: a relay key that Cloudflare refuses does not use up the month |
| The answer to a pairing note is lost and it is sent again | linking a second phone failed | edges.test.ts: the same pairing note again is no second phone |
| The service restarts in the middle of a new file and the phone never comes back | the bytes stayed for ever | edges.test.ts: the service restarts in the middle of a file and the phone never comes back: the bytes go |
| A file or its account is deleted while it still comes in | unreachable bytes stayed for days | edges.test.ts: a file deleted while it still comes in leaves nothing behind |
| A version set free by a tag | it did not reach the website's button | CANNOT: that way is gone; one script puts every installer into both places and reads its size back |
| A very old browser on the website | most of the page stayed invisible | page.test.ts: a browser that lacks something shows the whole page: nothing is hidden that nobody would bring back |
| The invitation page without scripts | a valid link looked wrong | page.test.ts: without scripts it says how the invitation still gets into the app, and offers the app |
| The website printed, still, or in the dark | chapters not scrolled to were empty on paper | page.test.ts: printed and without movement everything is there |
| A # in the invitation that a messenger turned into %23 | raw code on the screen | page.test.ts: a # that became %23 on the way still opens the invitation |
| A damaged address | an error of the service instead of "not there" | edges.test.ts: a person gets words, a program an error; never a fault of the service |
| A new app version speaks to a service that is older | no such service exists | CANNOT: there is one service, and it is always renewed before an app that needs it is given out |
| A chat goes on for an hour while the phone is in a pocket: many wake-ups through Google, then a call | the wake-ups replaced each other, and Google holds back such signals after 20 in a row: the call could ring minutes late | wake.test.ts: a sleeping phone is woken once, and Google learns nothing but that |
| A phone is off for a day while somebody writes all the time | a signal every ten minutes piled up at Google; above 100 Google throws all of them away | wake.test.ts: a phone that does not come is woken at growing intervals, and for a call soon |
| One sender fills the box of a phone that is off | at 10,000 messages everybody else was refused too; one sender may fill half of it | edges.test.ts: one sender cannot fill somebody's box, so others still find room in it |
| Somebody, perhaps blocked, sends "urgent" again and again to a sleeping phone | it was woken every 30 seconds for as long as they liked; each sender can wake a phone only so often, the others go on as before | wake.test.ts: one sender cannot empty somebody's battery, and keeps nobody else from waking the phone |
| An account is deleted while a contact's phone is off | its goodbye was deleted with it, and the contact went on writing to nobody; the goodbye waits seven days | edges.test.ts: whose phone is off still hears the goodbye of a deleted account, and nothing else of it |

## What was right and had no test

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Messages, invitations, tables and unfinished files that are old | they go | edges.test.ts: what is old goes: messages, invitations, tables; and files nobody finished |
| A sign-in older than a day, a riddle that is too old or from later than now | refused; the app signs in again by itself | edges.test.ts: a sign-in that ran out is refused and a new one goes on; a riddle that is too old, or from tomorrow, is no riddle; `TalkTest.aBusyServiceIsAskedAgainAndAnOldSignInIsRenewed` |
| Two sign-ups in the same moment, for one invitation or one name | one of them | edges.test.ts: two sign-ups in the same moment: one invitation is good for one, and one name belongs to one |
| Google says: signed out, too many, another project's address, a wrong address, no right | each has its own answer | wake.test.ts: every no of Google is understood: a sign-in that ran out, too many, another project's address, a wrong one |
| Odd ranges of a file, more bytes than announced, a restart half way that goes on | only the file as it was announced | edges.test.ts: odd pieces of a file, and more of it than was said |
| A step of the database fails half way | the step and its number are one transaction | CANNOT: the steps are fixed and all run in every test; that a transaction is whole or not at all is Cloudflare's part |
| Data of a newer version meets an older service | it is not touched | edges.test.ts: data of a newer version is never touched by an older one |
| A stored table cannot be read | left out, everybody can connect | edges.test.ts: a stored table that cannot be read harms nobody |
| Nonsense and damaged frames over the open line | left out; what is far too large ends the line | edges.test.ts: nonsense over the line is left out, and the next message comes all the same; live.test.ts: refusals over the live connection say the same as over a request |
| Somebody tries sign-ins at random | stopped after 120 a minute, alone | edges.test.ts: whoever tries sign-ins at random is stopped, and nobody else is |
| The service speaks a newer language than the app | the app says that it needs an update | `TalkTest.aServiceThatIsNewerThanTheAppSaysSo` |
| A text refused as "too many" or with a fault of the service | it waits and goes by itself | `TalkTest.aBusyServiceIsAskedAgainAndAnOldSignInIsRenewed` |
| The website asks somebody else for something, or has a way that leads nowhere | it does not | page.test.ts: asks nobody but itself for anything, and has a way for keyboards and for a wrong address |

## What was right and tested before

| Case | What happened before, or what holds | Closed by |
|---|---|---|
| Too many requests in a minute | a time to wait is said | api.test.ts: answers 429 with Retry-After |
| One sender's share of a day | ends for that one alone | cloud.test.ts: one account cannot use up the day of everybody, also after an eviction |
| The store for messages is full | said, and it goes on once there is room | cloud.test.ts: the message store has a limit and takes messages again once it is emptied |
| The store for files is full, or one account takes too much of it | refused | cloud.test.ts: refuses new uploads once the store is full; cloud.test.ts: one account can hold a quarter of the file store at most |
| Too large, empty, somebody else's, past the end | refused | api.test.ts: resume, range, ownership, limits |
| Many sign-ups from one address | stopped for the day | cloud.test.ts: an address may sign up only a few times a day, also after a restart or eviction |
| The riddle solved wrong, twice, or from another address | refused | cloud.test.ts: proof of work: required, checked, single use, bound to the address |
| A sign-in replayed or with a wrong key | refused | api.test.ts: sign in: tokens, nonces used once, wrong key, wrong purpose |
| The same message twice, two at once, an answer that got lost | once, in order | live.test.ts: a message sent again after a lost answer is answered with the time it came the first time |
| The service restarts, or forgets its memory | nothing is lost | api.test.ts: the queue survives a restart; cloud.test.ts: a connected phone keeps receiving after the object forgot its memory |
| The line dies without a word | the message is stored and the phone woken | live.test.ts: a phone that does not confirm gets the message stored, and only the first one waits for it; wake.test.ts: a line that is open but does not answer: the phone is woken |
| A file breaks off, up or down | it goes on where it was | api.test.ts: a file whose connection died without a word goes on at once over a new one; `LoadTest.aFileOnItsWayUpGoesOnWhereItsConnectionBroke` |
| Google does not know the address, is down, or the key is missing | the phone keeps its own line | wake.test.ts: a dead address is forgotten; the message still waits and the phone learns it must keep its own line |
| A phone is removed while others write; a sixth phone | nobody waits for it; refused with a reason | live.test.ts: nobody waits for a phone that is gone, and a phone that was not told does not count; `MoveTest.fivePhonesAreLinkedAndTheSixthIsToldWhy` |
| The account is deleted, or the service lost it | said; it can be opened again with its chats | `TalkTest.aMessageToAnAccountThatNoLongerExistsFails`; `MovedTest.anAccountTheServiceLostOpensAgainWithItsChatsAndTheContactsFollow` |
| Not delivered in thirty days | said, and can be sent again | `TalkTest.notDeliveredInThirtyDays` |
| The phone's clock is wrong | the messages keep their place | `TalkTest.aMovedClockDoesNotMoveMessages` |
| The service forgot a file, or gives a wrong one | the other phone sends it again; the wrong one is not taken | `OldFilesTest.theServiceForgetsWhatEverybodyHasAndTheOtherPhoneSendsItAgain`; `OldFilesTest.aWrongFileIsNotTakenAndAskedForAgain` |
| A new version of the service meets the old data and older apps | both go on | upgrade.test.ts: keeps accounts and waiting messages, and can then wake phones |
| The service is lost and made again from the backup | the same accounts sign in | recovery.test.ts: is refused without the owner's key, never given in the clear |
| An invitation copied before the app is there | picked up at the first start; anything else copied is left alone | `InviteArrivesTest.theInvitationThatLedToTheAppIsPickedUpAtTheFirstStart`; `InviteArrivesTest.anythingElseThatWasCopiedIsLeftAlone` |
| What Cloudflare answers once the day is used up, how long a dead line stays listed, Google slowing silent wake-ups | seen only in life | CANNOT: these are other companies' machines on a bad day; the app's part (waiting, asking again, its own check every 15 minutes) is tested above |
| The service is put back from a Windows computer | after everything was set up the script stopped at a harmless line of `gh`, before it showed the new operator key; it goes to its end now | recover.test.ts: deploys, checks, puts the accounts back and keeps the secrets, in this order; recover.test.ts: says what is missing, and shows a new operator token only when nothing else can keep it |
