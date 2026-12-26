# Edge cases: the owner's numbers

Written with the page `/numbers` on 26 December 2026. Tests of the service are in `cloud/test`.

## Counting

| Case | What holds | Closed by |
|---|---|---|
| A phone comes again right after midnight, before the ended day was counted | it counts on both days: the ended day is counted before anything of the new one is written | numbers.test.ts: sums of several days are right, and accounts of our own tests are left out |
| Days on which nobody comes | each is kept with its zeros, and the 7 and 30 days run out rightly | numbers.test.ts: sums of several days are right, and accounts of our own tests are left out |
| A real person picks a handle close to one of our tests' | counted: only the exact words with exactly five small letters are left out | numbers.test.ts: only what our scripts make is taken for a test account |
| A script begins to sign up with another word | the test fails until the word is in the list | numbers.test.ts: only what our scripts make is taken for a test account |
| Midnight in UTC, and midnight in India | only India's midnight begins a day; two sign-ups minutes apart fall on two days | numbers.test.ts: a day is India's day: it ends at 18:30 UTC, and midnight in UTC changes nothing |
| A phone that calls a thousand times a day | written down once; connecting and writing add nothing | numbers.test.ts: a phone is written down once a day, whatever it does |
| A line stays open over midnight and nobody says a word | the service turns the day by itself and the phone counts on the new day | numbers.test.ts: a line that stays open over midnight counts on the new day, without a word from the phone; a closed one does not |
| A line looks open and is dead | not counted while something sent over it is unconfirmed; it counts as soon as the phone speaks | CANNOT: a line that dies without a word cannot be made up here; the same mark (`quiet`) decides about waking and is tested there |
| An account is deleted | gone from the numbers of now, the sums of ended days stay | numbers.test.ts: a deleted account is gone from the numbers of now, and the sums of days that are over stay |
| The service restarts, or sleeps for weeks | the kept days are there, and missed days are made up for, 60 at the most | numbers.test.ts: the sums are kept for two years and survive a restart |
| Older than two years | taken away | numbers.test.ts: the sums are kept for two years and survive a restart |
| Nothing can be written any more today (the plan's share is used up) | messages go on; the phones are counted on the old day until writing works again | CANNOT: Cloudflare's answer to a write beyond the share cannot be ordered up here; `newDay` and `inTouch` in `home.ts` catch it |
| The service in use gets the new table | who was there before counts from the first moment | upgrade.test.ts: keeps accounts and waiting messages, and can then wake phones |
| An older app asks for its phones | it gets the same fields; the day stays a UTC day | numbers.test.ts: older apps get what they got: the day of a phone stays a UTC day |
| A backup made before there were numbers | can be restored; the days begin anew | numbers.test.ts: a backup brings the kept days back, and one from before the numbers can still be restored |

## Who may see it

| Case | What holds | Closed by |
|---|---|---|
| No key, a wrong one, one letter changed, the operator's token itself, a phone's sign-in | refused | numbers.test.ts: the key from the link opens them; nothing else does, and the key opens nothing else |
| The link falls into other hands | they see sums; no other door opens with it | numbers.test.ts: the key from the link opens them; nothing else does, and the key opens nothing else |
| Somebody guesses | ten wrong keys a minute from one address, then a pause; the right key still works | numbers.test.ts: guessing is slowed down, and the right key still works meanwhile |
| The operator's token is missing or could be guessed | the numbers stay closed: from the key of the link such a token could be found by trying | numbers.test.ts: without an operator's token, or with one that can be guessed, there is no such door |
| Somebody opens the page without a link, or a search engine finds it | a page without any number, and it asks not to be listed | numbers.test.ts: the page itself holds no number and no key |
| The tool runs with the wrong token or against a service without the numbers | it says so and writes no file; the key is never printed | numbers.test.ts: recovery.mjs numbers writes the page with the link and its code, and never prints the key |
| A long address in the square code | every size up to 180 characters reads back | numbers.test.ts: the square code says what was put into it, in every size |

## The page

| Case | What holds | Closed by |
|---|---|---|
| Somebody looks at the address line, or GitHub is asked | the key stands in neither | numberspage.test.ts: takes the key out of the address, remembers it on this device, and forgets it when asked |
| A damaged or old link on a device that has a good one | the good one stays | numberspage.test.ts: a wrong link says so, and does not take the place of a good one |
| No network, the service has a fault, GitHub is away or wants a pause | it says which of them, and shows the rest; numbers that were there stay with their time | numberspage.test.ts: when the service or GitHub does not answer, it says which, and shows the rest |
| Other files in GitHub's list (films, checksums) | only installers are counted | numberspage.test.ts: counts only installers, and offers a sentence only from numbers that are worth one |
| The very first day; one account; one download | "The lines begin tomorrow"; one is written as one | numberspage.test.ts: counts only installers, and offers a sentence only from numbers that are worth one |
| Small numbers | no sentence to post, and a kind word why | numberspage.test.ts: counts only installers, and offers a sentence only from numbers that are worth one |
| Days are missing in the middle | the line has a gap there, nothing is made up | numberspage.test.ts: the line: 7 days, 30 days, all; the day that is not over is open; missing days are a gap; every day is in the table |
| A screen reader reads while a number counts up | it reads the whole number at once | numberspage.test.ts: counts up when movement is welcome, and ends on the true number |
| 320 px wide, a computer, night, large numbers | nothing is cut off or scrolls sideways | numberspage.test.ts: looks right on a small phone, a phone and a computer, by day and by night, with small and with large numbers |
