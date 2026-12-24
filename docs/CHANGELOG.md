# Changelog

Version 1.0.0 is not released yet.

## 1.0.0

First version: private chats and groups, voice and video calls, files, voice messages, status for 24 hours, polls, shared lists, events with answers, contact cards, audio files, drawings, stickers, drawn profile marks, formatted text (*bold*, _slanted_, ~struck~, `code`), reactions, one-touch sheet with twelve kinds of attachment, scheduled messages (sent by the phone), location pins and live location on OpenStreetMap pictures with place search (setting "Maps"), four games (Hushword, a hidden word everybody looks for at once; Beadfall, four in a row; Homeward, a race home by the classic Ludo rules; Shades, a card game with X-ray, gift and trade cards), with hints that are off at first and that only the person who turns them on can see, a twist in every game that the host can switch off, and a head-to-head score for every game and every two people, an assistant that runs on the phone, a vault, encrypted backup, up to five phones for each account.

Service: no server to host. A cloud service on Cloudflare's free plan (Workers and Durable Objects), deployed by a GitHub workflow; open sign-up with proof of work (16 bits, 20 accounts per address and day, ceiling 2,000 accounts); messages pass straight to connected phones without being stored; files up to 100 MB, which the service forgets as soon as everybody has them, and which the phones of a chat send each other again later, however old they are; limits that stop the service instead of charging (6,000 stored messages per account and day, ten times as many handed over directly, 400,000,000 bytes of messages, a quarter of the file store per account); STUN always, TURN only if the Maintainer adds two secrets (300 credentials a month at most).

Design: "Loom" (docs/design/v2/DESIGN.md) replaces the first design.

Known limits: AGPL-3.0 (whoever gets the APK may ask for the source); the library for the phone's own AI model is not open source (`-PphoneAi=false` leaves it out); no outside security audit; billing counts, hibernation and the TURN interface are not measured on the real service.
