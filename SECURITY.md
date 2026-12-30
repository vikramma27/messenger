# Security

## Reporting a weakness

Please do not write the details in public. Open an [issue](https://github.com/vikramma27/messenger/issues) that says only that you have found a weakness and in which part; the Maintainer then opens a private way to tell the rest. Have ready which version it is (You, About), what you did and what happened. There is no reward, and one Maintainer who answers when there is time.

The newest version is the one that is repaired. Updates are installed over the old app; the chats stay.

## What to expect

| | |
|---|---|
| Messages, files, calls | end-to-end encrypted: Signal's own library, AES-256-GCM, DTLS-SRTP |
| Games | **not** end-to-end encrypted: the service is the referee and sees the moves |
| Metadata | the service sees which account sends to which, when, how much, and from which internet address |
| Outside audit | none so far |

What is protected against whom, and what is not: [threat model](docs/THREAT_MODEL.md). How it is built: [security architecture](docs/SECURITY_ARCHITECTURE.md).

## Is this the real app?

The installer on the release pages is signed with one key that never changes. Android refuses an update that is signed with another. Each release names the SHA-256 of its file.
