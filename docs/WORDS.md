# The words of Hushword

Where the hidden words come from, how a word gets into the game, how the stock grows by itself, and how to add one.

A hidden word has four, five or six letters. The standard is one sentence: **nearly everybody who uses English every day has said it or heard
it, also when English is their second language.** A word that makes a reader hesitate is out. That is why the lists are shorter than those of
other word games: quality goes before number.

Each word is in one of three states:

- **Open**: it is drawn now.
- **Waiting**: it has passed every test below and was read by eye, but it is a step less common. It opens later, by itself.
- **Shut**: never drawn, whatever happens. Most shut words may still be guessed.

The words lie at the service only (`cloud/src/games/wordlist.ts`). A new word reaches everybody without a new app.
The app has a copy of what may be written (`android/app/src/main/assets/words.txt`, made by the same script): the word chain between two people
takes its English words and its hints from there, without the service.

## How the stock is made

Three files under `scripts/words/`: `collect.py` reads the free lists and writes `counts.tsv`; `read.txt` holds what was read by eye and approved;
`make.py` tests every word, writes the list for the service and the table below. The same input gives the same words. No program here guesses
what a word means, and no word of another word game's list is used.

1. **Collect.** The dictionary is SCOWL. What people say and write comes from the sentences of Tatoeba and from the printed books counted by
   Google. What learners meet comes from the CEFR-J word list. All of them are free for every use; `docs/DEPENDENCY_LICENSES.md` names them.
2. **Form.** Four to six letters from a to z.
3. **How common.** Four independent sources are asked: the sentences (at least 4 times), the books (at least 500,000 times, or among the 10,000
   words most used in novels), the list for learners (up to B2), and the middling size of the dictionary. An open word needs three of
   them, a waiting one two. These lists lean on American and British texts, so a word that the second reader named as an everyday word in India
   (`[second]` in `read.txt`: petrol, hostel, lorry, queue) has one source more.
4. **Second language.** The list for learners counts as a source of its own, and the reading by eye asks for it again.
5. **What is refused.** Names, places, nations, days and months; abbreviations; insults, by two lists; what is rude, or about drugs, violence, illness or death.
6. **Look-alikes and tricks.** A word that America and Britain write in different ways. A form that is only a plural, or a shorter word with -ed, -er,
   -est or -ing; the few that are words of their own (`dinner`, `eraser`) stand under `[checked]` in `read.txt`. Of words that differ in the same
   one letter (bake, cake, lake) at most six stay: with more of them the last rows would be luck.
7. **Reading by eye**, first word to last, three times with other work in between. Only a word that stands in `read.txt` can ever be hidden.
8. **A second reader**, who does not know the marks of the first and reads with the English of India in mind.
9. **Tests in every build.** `scripts/checks/words_from_their_sources.py` makes the list again and compares. `cloud/test/wordstock.test.ts` plays
   20,000 games and two years.

What the second reader changed, of 3,397 words read:

| Decision | Words |
| --- | ---: |
| Shut: unknown to many, rude, a name, a mere form, or written in two ways | 120 |
| From open to waiting: known, but a step less common, or named with a doubt | 83 |
| From waiting to open: everyday words in India | 192 |
| Named with a doubt and left where they were | 83 |

After that the collected words of five letters were read once more, 953 of them, for those that the first reading had left out: 54 passed every test and
the eye, 7 of them open (check, yours, goods, slept, shawl, blown, slate). Words that only one source knows (dhoti, sitar, paisa) stay out: the bar is
the same for all.

How many words fell at each step:

<!-- table -->
| Step | What falls | Fell | Left | Examples |
| --- | --- | ---: | ---: | --- |
| Words of four to six letters in the dictionary |  |  | 36708 |  |
| Written the same way everywhere | a word that only Americans or only the British write like this, or that has a second spelling | 1510 | 35198 | porte, whiney, mammas, swop, epilog, dreamt, wilful |
| Not a name | it stands more often with a capital inside a sentence than without | 1098 | 34100 | jobe, lima, pope, lentos, jess, lobos, purim |
| Not an insult | it stands on one of two lists of insults; a word they name only for a second meaning may pass when it was approved by eye | 378 | 33722 | (not shown) |
| Common in at least two independent sources | fewer than two of: simple sentences, printed books, a list for learners, a middling dictionary | 24151 | 9571 | usably, giller, tikkas, tubar, bleb, huddup, blet |
| Not a trick form | only the plural, or a form with -ed, -er, -est, -ing, of a shorter word | 3160 | 6411 | teared, yoked, toed, stared, slaver, hugs, rupees |
| Read by eye and approved | old, technical, poetic, unknown to many for whom English is the second language, rude, sad or cruel, or simply not sure | 3050 | 3361 | idly, nodule, tipple, creak, servo, stoop, dully |
| No large family of look-alikes | more than 6 words that differ in the same one letter: the least known of them go | 30 | 3331 | mall, cape, hail, fold, pail, rear, vine |

| Letters | Open | Waiting |
| ---: | ---: | ---: |
| 4 | 669 | 208 |
| 5 | 773 | 424 |
| 6 | 808 | 449 |
<!-- end of table -->

## How a game gets its words

- **Lengths.** The four words of a game have four, five or six letters: how many of which, and in which order, is drawn for each game. At least two
  lengths differ, and a table never gets the same row of lengths twice in a row. A length with more words left that nobody at the table has met
  comes a little more often, so that the three lists last equally long. The host can choose five letters only.
- **Chance.** Every word is drawn by itself with the random numbers of the service. There is no fixed order and nothing that follows from the date.
- **No repeats.** For each account the service remembers which words it has met: one bit for each word, no times, no partners, no results. It is
  deleted with the account. A word is drawn from those that nobody at the table has met. When there is none, from those that the fewest have met,
  and of these the ones that lie back the longest. Who has met nearly all of them begins a new round; the last third of the round before stays out
  of the first third of the new one. A word counts as met when it is shown, so a game that is broken off uses up nothing else.
- **No pattern.** Within one game no two words begin with the same letter, rhyme, or have three letters in the same places. Two words with the same kind
  of double letter never follow each other. Words with the same ending rhyme, so there is never more than one with -ing.
- **Only five letters.** The same rules with one list. Who has met all of its words gets the ones that lie back the longest, in a new order.
- **How long it lasts.** Measured in `cloud/test/wordstock.test.ts`: 795 mixed games, or 296 with only five letters, until the first word comes again. In 6,000
  games the same four words never stood together twice.

## How the stock grows

The service moves words from waiting to open by itself, without the lead, a new app, costs or any AI. For each word it keeps a few counters and nothing else:
at how many tables people typed it, in how many games it was hidden, and in how many it was found. Never who, when or where.

| Rule | Threshold |
| --- | --- |
| People typed a waiting word themselves as a guess | at 8 different tables; one that was sent back before needs 16. A table counts once for a word, and a word gains at most one a day, so nobody can push one in |
| A new week begins | one waiting word of four letters, two of five and two of six open, the easiest first, also when nobody plays. After a pause of the service at most four weeks are made up for. A word that was sent back is not among them |
| Somebody has met most of the open words of a length | from 70 percent on, the next 20 open, the easiest first |
| An open word is hardly ever found | after 40 games, when it is found less than 0.4 times as often as the others of its length: it goes back to waiting. At most 3 a day for each length, and never below three quarters of the first open list |

The five words of a week last about four years. Nothing outside the service is needed for it: no job, no download, no key. A job that takes further words
from the free lists by itself was thought through and not built: all words that at least two sources call common have been read by eye already, and what is
left was refused there. A program alone would bring exactly those in.

A word that is shut or unknown can never get in: only words of the waiting list are looked at. What people type and is in none of our lists is neither kept nor
counted. The work is done when a game ends and once a day with the other upkeep. The numbers page of the owner shows how many words are open, how many
wait, and how many opened this month.

## How to add or strike a word

- **Add**: write it into `scripts/words/read.txt`, under `[open 5]` or `[waiting 5]` with its number of letters, and run `python scripts/words/make.py`. It says when a test
  refuses the word, and why. A new word gets the next number.
- **Strike**: take it out of `read.txt` and run the same. The word keeps its number and is not drawn any more, so nobody's memory of met words is mixed up.
- **Refresh the counts**: load the files that `collect.py` names into one folder, run `python -I scripts/words/collect.py FOLDER`, then `make.py`.

Numbers live in `scripts/words/stock.txt`. Never change the order there.

## Short meanings at the end of a game

Not built. The free dictionaries that could give them explain words for scholars, at length, and none could be taken without checking every meaning by hand.
