# Decisions

Short records: what, why, what it costs. Newest last. Comparisons of tools are in [TECHNOLOGY_SELECTION.md](TECHNOLOGY_SELECTION.md).

1. **Invitation only, no phone numbers.** Fits a private circle, avoids SMS costs and address books. Cost: people must meet or send a link.
2. **One server program, SQLite.** Nobody should need to administer it. Cost: one circle for each server, no federation.
3. **Pinned key in the invitation instead of a domain.** Works at home, costs nothing, stricter than web certificates. Cost: a server that was set up anew needs new invitations.
4. **libsignal, therefore AGPL-3.0 for the app.** The best reviewed encryption is worth the licence. Cost: whoever receives the app may ask for its source.
5. **Groups by sending to each person.** No group secrets on the server, and every message has full forward secrecy. Cost: 50 people at most, more upload.
6. **No sealed sender.** The host is part of the circle; the gain is small, the complexity large. Said openly in the threat model.
7. **No push service.** Google would learn when messages arrive, and a project would have to be kept. Cost: a quiet notification while connected, or messages after up to 15 minutes. The person chooses.
8. **Mesh calls.** End-to-end encryption without a trick, and no media server. Cost: 6 people, 4 with video.
9. **The server referees games.** Fair dice and hidden cards need a neutral place. Cost: it can see the moves. Chat during a game stays encrypted.
10. **Own games with own rules, names and pictures.** Homeward, Shades and Bazaar are in the style of well-known games but copy no protected name, board or picture.
11. **The phone's own language model first, then a downloaded one, then honest simple helpers.** Nobody needs to download 2 GB to write a message. Without a model the app does not pretend to be clever.
12. **Google's library for the phone's own model is optional at build time** (`-PphoneAi=false`). It is not open source, which does not fit AGPL-3.0 if the app is given to others. The default has it, because it was asked for.
13. **Two vaults always exist.** So storage does not show whether the second PIN is in use. It is described as hiding, never as encryption.
14. **All phones of an account share one identity key.** The safety number stays the same when somebody adds a phone. Cost: a linked phone is as trusted as the first.
15. **A changed key stops sending only to verified people.** Stopping for everybody would teach people to tap warnings away.
16. **Deleting for all leaves "This message was deleted".** Without a trace people would be confused by missing answers.
17. **No translated interface.** The requirements allow English only. Chats, search, fonts and the assistant handle Tamil.
18. **Screens and engine in two modules, no dependency-injection framework.** One `Graph` object makes the long-lived parts. Less to learn, faster builds.
19. **The product name lives in one file.** It can be decided late and changed cheaply.
20. **The website takes nothing from other sites.** No fonts, scripts or counters from outside: the page about privacy should show it.
