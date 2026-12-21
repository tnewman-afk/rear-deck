# ChatGPT for the rear screen

| | |
|---|---|
| **Made for and tested on** | ChatGPT **1.2026.349** (version code 2634919), from Google Play |
| **Included in** | Rear Deck 1.2 and later |
| **Phone** | Xiaomi 17 Pro Max, HyperOS 4.0.8, Android 17 |

<img src="../../docs/images/chatgpt-listening.png" width="48%"> <img src="../../docs/images/chatgpt-models.png" width="48%">

## Install

Run `.\install.ps1` from the top of this repo. There is no second app to install: this screen is part of
the Rear Deck APK in [`dist/`](../../dist). The script checks for the official ChatGPT app and opens its
store page on the phone if it is missing. Sign in once on the front screen, then open ChatGPT from the rear.

## What you get

- **Speak** starts ChatGPT's dictation, not voice mode. **Done** (the tick) shows what it heard; **Send** sends it straight away.
- **The model name** is always on screen. Tap it to change the model or thinking level.
- **Replies** are ChatGPT's own drawing, so pictures, tables and code look right.
- **The corner button** shows the whole app, for typing, attachments and old chats.

<img src="../../docs/images/chatgpt-pictures.png" width="48%"> <img src="../../docs/images/chatgpt-reply.png" width="48%">

## Why there is no ChatGPT APK here

The rear screen does not need one. Rear Deck runs the ChatGPT app already on the phone, on a hidden
display, and presses its real buttons.

- A modified ChatGPT has to be re-signed. The app checks for that, so signing in would be likely to fail,
  and it could no longer update from the store.
- The app is OpenAI's, and copies of it are theirs to hand out.

The official app stays as it is and works as normal on the front.

## When ChatGPT updates

Other versions usually work. Rear Deck finds the buttons by their accessibility names in English, such as
`Dictation`, `Stop recording`, `Send Message` and `Model selector`. If an update renames one, that control
stops working and the whole app still opens. The names are in
[`ChatBridge.java`](../../app/src/main/java/app/reardeck/server/ChatBridge.java).
