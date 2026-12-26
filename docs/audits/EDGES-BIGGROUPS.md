# Edge cases: groups of up to a hundred people

Written while it was built, 27 December 2026. Everybody still gets a copy of their own, encrypted for each of their phones; nothing about that
changed. A group passes fifty people only when everybody's app takes news of a larger one: 1.1.0 and older leave such news aside. The tests of
the engine are in `LargeGroupTest` (two or three phones, and pretended members with real keys), those of the pages in `LargeGroupAppTest`, those of
the service in `large.test.ts`.

## Coming, going, writing

| Case | What holds | Closed by |
|---|---|---|
| A hundred people get two messages, most of them while away | each one once and in order, on every phone | LargeGroupTest.aHundredPeopleWriteReadComeAndGo; large.test.ts: everybody gets everything once and in order, also who was away and who comes back late; who was removed gets nothing after that, who is new nothing from before |
| One leaves, one is removed while away, somebody new takes the place | who is out hears nothing more, who is new nothing from before | LargeGroupTest.aHundredPeopleWriteReadComeAndGo |
| Ten people write ten lines each while a phone is off for two weeks | all hundred are there, each person's in their order | LargeGroupTest.aHundredPeopleWriteReadComeAndGo; large.test.ts: many write at the same moment, and nothing is lost or doubled |
| The hundred and first person | refused with "A group can have up to 100 people."; the group is as it was | LargeGroupTest.aHundredPeopleWriteReadComeAndGo, PeopleEdgesTest.aGroupHoldsAHundredPeopleAndNotOneMore |
| Seventy who came with the link are let in at once | one piece of news for each, not seventy | LargeGroupTest.manyWhoAskedComeInWithOnePieceOfNews |
| Two admins add people at the same moment, and only together that would be more than fifty | fifty: nobody has asked then whether everybody's app takes more; when one side was large already, up to a hundred | LargeGroupTest.twoSmallAdditionsDoNotMakeALargeGroupTogether |
| The keys of one member cannot be used | the others get their messages at once; that one is tried again later | LargeGroupTest.oneMemberWithBadKeysHoldsNobodyUp |

## An app from before

| Case | What holds | Closed by |
|---|---|---|
| Somebody to be added, or in the group already, has an old app, and the group would pass fifty | nobody comes in; it is said who has to update; the group of up to fifty goes on as before | LargeGroupTest.aGroupGrowsPastFiftyOnlyWhenEverybodysAppIsNewEnough, LargeGroupAppTest.theFiftyFirst |
| "Send them the link" | members are named in one message in the group, contacts get one of their own, with the address of the newest app | LargeGroupTest.aGroupGrowsPastFiftyOnlyWhenEverybodysAppIsNewEnough, LargeGroupAppTest.theFiftyFirst |
| Somebody with an old app comes with the group's link | they stay outside and still ask; their phone shows why, and where the newest app is, once a day at most; the others come in | LargeGroupTest.whoComesWithTheLinkAndAnOldAppIsToldWhy |
| One of a person's phones is old, the other new | counts as old until both have the new app | large.test.ts: everybody until their app has said that it can, on each of their phones |
| An old phone that nobody uses any more | after thirty days it stands in nobody's way; when it comes back it counts again | large.test.ts: a phone that was not in touch for thirty days stands in nobody's way, and counts again when it comes back |
| The service is older than the app when the fifty-first is added | nobody comes in, and it is said that this service is not ready for more than fifty; up to fifty needs nothing | LargeGroupTest.aServiceFromBeforeIsNotReadyForLargeGroups, WordsTest.troubleOnThePhoneIsNotANetworkFault |
| No connection when the fifty-first is added | nobody comes in, and it is said that there is no connection; up to fifty needs none | LargeGroupTest.withoutAConnectionNobodyIsAddedToALargeGroup |

## What a hundred phones say by themselves

| Case | What holds | Closed by |
|---|---|---|
| Everybody reads line after line | what was read is told together after some seconds, also when the app ended in between; that a message came is not told in a large group | LargeGroupTest.inALargeGroupWhatWasReadIsToldTogether |
| Somebody writes | no phone says so in a large group | LargeGroupTest.inALargeGroupNoPhoneSaysThatSomebodyWrites |
| A reminder for everybody rings | each phone tells only whoever set it | LargeGroupTest.inALargeGroupAReminderIsAnsweredOnlyToWhoSetIt |
| Phones connect again and again | what their app can is written down once | large.test.ts: is written down once, not each time a phone connects, and is asked only by who has an account, for a group's worth of people |

## The pages

| Case | What holds | Closed by |
|---|---|---|
| A hundred members, on a usual phone, the smallest one, lying down, and with large letters | the group's page shows a few and leads to all, with a search; rights are given there | LargeGroupAppTest.aHundredOnAUsualPhone, LargeGroupAppTest.aHundredOnTheSmallestPhone, LargeGroupAppTest.aHundredOnAPhoneLyingDown, LargeGroupAppTest.aHundredWithLargeLetters |
| Twenty-five ask to join, on the smallest phone and with large letters | name and handle are read whole, the two buttons stand below them; all can be let in with one touch | LargeGroupAppTest.manyWhoAskAreLetInAtOnce, LargeGroupAppTest.manyWhoAskWithLargeLetters |
| Who read a message, of ninety-nine | how many, the first few, and all on a touch; what cannot be known is not claimed | LargeGroupAppTest.aHundredOnAUsualPhone |
| Many ask to join | the first twenty and how many more; all are let in with one touch | LargeGroupAppTest.manyWhoAskAreLetInAtOnce |
| A small group | everything as before | LargeGroupAppTest.aSmallGroupIsAsBefore |
