# Edge cases: groups of up to 500 people

## The design

**Measured before (one message, 60 % of the phones away, all of them read it; run 52001965715).** 50 people: 157 rows written, 114 requests. 500 people:
1,597 rows written, 1,144 requests, 132,000 rows read. So 62 messages a day in one such group used up the whole free day of the service.

**The service.** A *circle* is a group as the service sees it: a number made from the group's id by a hash, the accounts that hold a *seat*, their phones,
and who may take a seat away (the admins). A message (*cast*) lies there **once**, in one row, encrypted once. Each phone has a *place* in the row of casts
and says, bundled, how far it has come; what all have is deleted, the rest after 30 days. Who was seated later never gets what was there before.
A sender says which version of the circle it knows; when a phone was added or removed meanwhile, the service answers with the circle as it is.
Only admins take seats away, everybody can give up the own one.

**The encryption.** Sender keys of libsignal. Each phone has one key for each group. It goes to each other phone over the pairwise session (PQXDH and
Double Ratchet), in the same request as the first message that uses it. Somebody left, was removed, or a phone is gone: the next message uses a **new key**,
which only those get who are in the group then. Somebody new gets the key as it is *now*: nothing before can be opened with it. The sender's own
list of members decides who gets the key, never the service's. A message that cannot be opened is asked for again and comes over the pairwise session.

**Older apps** (1.1.0 and before) do not know circles. **They get their own copy, as until now**, in the same request; everybody else shares the one copy.
So one old phone does not make a whole group expensive. An old app takes no group of more than 50: such a group grows only when every phone in it is new.
An older service does not name the circles: then everything goes the old way.

**Receipts.** No message for each reader. A phone tells its place, and with it an encrypted mark (read up to when), which the service cannot read. The
writer's phone fetches the marks while the chat is on the screen, and shows "Read by 214"; who, on demand.

**Waking.** Up to 30 sleeping phones at once, as before. More: in waves of 40 (the free plan allows 50 calls to Google at a time), and a big group has an
allowance: 1,500 wake-ups, refilled by 10 a minute. Who is named or answered is woken at once. Typing and "online" are told in groups of up to 50 only.
