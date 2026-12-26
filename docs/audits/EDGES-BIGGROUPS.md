# Edge cases: large groups

**What holds in the app: a group has at most 50 people, and every phone gets its own encrypted copy, as before.** The way for larger groups was begun and is
**switched off** (`CIRCLE_MAX` is 0) until the app has its half too. It cannot be switched on for more than 500 people: so many the tests of the service cover.

## The group as it is (at most 50 people)

| Case | What holds | Closed by |
|---|---|---|
| 50 people, 20 connected and 29 away; the message is sent again after a lost answer; one is removed between two messages | everybody gets everything once and in order; who was removed gets what was written before, and nothing after | live.test.ts: a group at its limit of fifty: everybody gets everything once and in order, also who was away; who was removed gets nothing after that |
| The 51st person | the group is refused or stays as it was, nothing half made | PeopleEdgesTest.aGroupHoldsFiftyPeopleAndNotOneMore |
| One phone is connected, one silent, one switched off | all three get it | live.test.ts: a group with one phone connected, one silent and one switched off |

## The way for larger groups: the design

A *circle* is a group as the service sees it: a number made from the group's id by a hash, the accounts that hold a *seat*, their phones, and who may take
a seat away. A message (*cast*) lies there once, encrypted once, and each phone keeps its *place*; what all have is deleted, the rest after 30 days. Meant
for sender keys of libsignal: one key for each phone and group, sent to each other phone over the pairwise session, a **new key** after somebody left, and
for somebody new the key only as it is then. The sender's own list of members decides who gets the key, never the service's. Phones with an older app get
their own copy in the same request. A place replaces the receipts of each single phone; up to when somebody read is told by a mark the service cannot open.

Measured with made-up phones and made-up encryption, one message that all of 50 people get and read, 60 % of them away: **157 rows written before
(run 52001965715), 4 with one copy for all (run 52003655278)**; about 114 and 121 requests. Requests are not saved: each phone that is woken comes by itself.

## The half in the service (switched off)

| Case | What holds | Closed by |
|---|---|---|
| Switched off, as it is delivered | nothing announced, taken or written; a group goes the old way | circles.test.ts: as delivered they are switched off: nothing is announced, nothing taken, nothing written, and a group goes the old way |
| Somebody switches it on for more people than were tried | 500 at most | circles.test.ts: cannot be switched on for more people than these tests cover |
| The answer is lost and the message is sent again, also after a restart of the service | it lies there once | circles.test.ts: sent again after a lost answer it does nothing, also after the service was restarted |
| A phone was off for two weeks | everything in order, page by page; after thirty days it goes | circles.test.ts: a phone that was off for two weeks gets everything in order, page by page, and only then hears that nothing waits |
| Somebody new, or a new phone of somebody | nothing from before | circles.test.ts: whoever joins later gets nothing from before, and a new phone of somebody neither |
| A member who is no longer in the group for the sender | gets nothing, and holds nothing back | circles.test.ts: who is not in the group for the sender gets nothing, and holds nothing back |
| An older app in the group | its own copy, in the same request | circles.test.ts: an older app gets its own copy in the same request, and an account with one older phone gets only such |
| The copy for the older app is refused | nothing goes to the others either | circles.test.ts: both arrive or neither: a wrong list of phones for the older app sends nothing to the others |
| 500 people: they come in by a link in parts, one leaves, one is removed while away, somebody takes the free place | everybody gets what was written while they were in it, once and in order; not one more than 500 | circles.test.ts: join, write, come back after a while, leave and are removed; not one more gets in |
| A phone comes back after a long time: "you were removed" comes as a single copy, older messages in pages | the single copies wait until the pages are through | circles.test.ts: a copy for one phone waits until the pages for all are through: being removed does not overtake what was written before |
| Two change the circle at the same moment | both changes count | circles.test.ts: two change it at the same moment: both changes count |
| Somebody without a seat asks, writes or lets themselves in | refused | circles.test.ts: everybody with a seat may give one, only admins take one away, and everybody can go |
| A flood from one person | it is stopped, the others go on | circles.test.ts: a flood from one person is stopped, and the others go on |

## Not done: without these it must not be switched on

| Case | What is missing | Closed by |
|---|---|---|
| The app writes and reads with sender keys | not written: there is no encryption for this way yet, neither the key for each group nor the new key after somebody left | |
| A key that did not arrive, a message that cannot be opened | not written | |
| Somebody is removed while their phone is off | their seat must stay until their phone has heard of it, or they lose what was written before the removal | |
| A real older app (1.1.0) in a mixed group | not tried on a phone | |
