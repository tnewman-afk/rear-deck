<div align="center">

<img src="docs/images/banner.svg" width="100%" alt="Rear Deck. Your apps and notifications, on the back of your Xiaomi. Swipe up for apps, swipe left for notifications.">

<br>

[![Version 1.4](https://img.shields.io/badge/version-1.4-3482FF?style=flat-square&labelColor=141A2E)](dist)
![Made for the Xiaomi 17 and 18 Pro](https://img.shields.io/badge/made%20for-Xiaomi%2017%20%26%2018%20Pro-FF9E7A?style=flat-square&labelColor=141A2E)
![Tested on the 17 Pro Max](https://img.shields.io/badge/tested%20on-17%20Pro%20Max-35D07F?style=flat-square&labelColor=141A2E)
![No root](https://img.shields.io/badge/root-not%20needed-7A5CFF?style=flat-square&labelColor=141A2E)
[![Runs through Shizuku](https://img.shields.io/badge/runs%20through-Shizuku-8FB4FF?style=flat-square&labelColor=141A2E)](https://shizuku.rikka.app/)

**[Install](#install)** · **[Apps](#swipe-up-your-apps)** · **[Notifications](#swipe-left-your-notifications)** · **[Gestures](#every-gesture)** · **[ChatGPT](#chatgpt-on-the-back)** · **[Phones](#phones)** · **[Build](#build)**

</div>

**There is a second screen on the back of your phone. Rear Deck puts your apps and notifications on it.**
Swipe up for every app you have. Swipe in from the right for everything you have missed. Both follow your
finger, and both are drawn to look like they came with HyperOS.

- **It's still Xiaomi's rear screen.** Rear Deck is a see-through layer on top. The rear home, the camera, the
  Assistant and your pinned cards stay as they are, on the swipes they always had.
- **Two new swipes, on edges Xiaomi leaves free.** Rear Deck reads the touch panel without taking anything
  from it, so Xiaomi's software sees every touch it did before.
- **Your real apps, open on the back.** They run beside the cameras, and their colours carry on behind the lenses.
- **No root and no unlocked bootloader.** [Shizuku](https://shizuku.rikka.app/) gives it the few extra rights it uses.

> **中文：** 为小米 17 / 18 Pro 系列背屏打造的应用抽屉和通知列表。从底部上滑打开应用，从右侧边缘左滑查看通知。
> 小米原有的背屏功能全部保留。无需 Root，无需解锁 Bootloader，配合 Shizuku 使用。目前仅在 17 Pro Max 上测试过。

## Swipe up: your apps

<p align="center"><img src="docs/images/drawer.svg" width="88%" alt="The app drawer on the rear screen: most-used apps on top, every app from A to Z below, and a letter index beside the cameras"></p>

- **The ones you want come first.** Pinned apps, then whatever you open here most. Everything else follows from A to Z.
- **An index beside the cameras.** Slide your thumb down the letters to jump through the list.
- **Pick up where you left off.** Go home with an app open and it waits at the top of the drawer, one tap away.
- **Press and hold** an app to open it on the front, pin it, silence its pop-ups or hide it.

## Swipe left: your notifications

<p align="center"><img src="docs/images/notifications.svg" width="88%" alt="The notification list on the rear screen, with one message opened up to show Open here, Front screen and Reply"></p>

- **The same list as the front.** Newest first, and clearing one here clears it there. Calls, music and downloads
  are left out, because Xiaomi's rear screen already shows those.
- **Tap once to read it all, tap again to open it,** right there on the back. Or send it to the front.
- **Answer without turning the phone over.** An app's own buttons work, and Reply offers short answers like
  "On my way".
- **Swipe a card left** to clear it, or clear them all at the bottom of the list.
- **Nothing is stored or sent.** The list is held in memory and nowhere else.

### When something new arrives

<p align="center"><img src="docs/images/pop-up.svg" width="70%" alt="A message drops in on the rear screen while green light runs round the upper camera"></p>

A card drops in and light runs round the upper camera, in the colour of the app it came from. Tap the card to see
it in the list, or flick it away. It wakes the rear screen for 5 seconds (or 3, or 8), unless the back is covered,
and you choose which apps may do it. While the phone is locked, Xiaomi's own rear notifications do this job unless
you say otherwise.

## Every gesture

| On the rear home | With an app open |
|:---:|:---:|
| ![On the rear home: swipe up for apps and left from the right edge for notifications. Down for the Assistant and right for the camera stay Xiaomi's](docs/images/gestures-home.svg) | ![With an app open: swipe down from the top for Rear Deck's controls. Up for home and left from the right edge for back are HyperOS's own](docs/images/gestures-app.svg) |

<p align="center"><sub>Blue is Rear Deck. Grey was always there.</sub></p>

| Swipe | On the rear home | With an app open |
|---|---|---|
| **Up** from the bottom | **Your apps** | Home; the app waits in the drawer |
| **Left** from the right edge | **Your notifications** | Back |
| **Down** | Xiaomi's Assistant and pinned cards | **Controls:** front screen, app shape, alerts, close |
| **Right** | Xiaomi's rear camera | |

**Cover the back for a moment** and the open app moves to the front screen. That can also be set to go home, or to
do nothing. Either of the two new swipes can be switched off.

## ChatGPT on the back

<p>
  <img src="docs/images/chatgpt-home.png" width="32%" alt="ChatGPT on the rear, ready to listen">
  <img src="docs/images/chatgpt-listening.png" width="32%" alt="Dictating, with rings around both lenses">
  <img src="docs/images/chatgpt-pictures.png" width="32%" alt="A reply with pictures">
</p>

ChatGPT gets a screen of its own: a big microphone, a tick for when you have finished talking, and the model always
in view. Your own ChatGPT app does the work on a hidden display. It isn't modified, and on the front it is the normal app.

- The conversation is ChatGPT's own drawing of it, so pictures, tables and code look right.
- The corner button shows the whole app, for typing, attachments or old chats.
- Made for ChatGPT 1.2026.349. If an update renames one of its buttons, that control stops working until Rear Deck
  is updated; the whole app still works. More in [apps/chatgpt](apps/chatgpt/README.md).

Prefer the plain app? Turn off *Big ChatGPT controls* in settings.

## Install

You need [Shizuku](https://shizuku.rikka.app/), and a Windows computer with `adb` and USB debugging allowed on the phone.

1. Download this repo and connect the phone.
2. Run the installer from the repo's folder. It installs [the APK in `dist/`](dist), then checks for Shizuku and
   ChatGPT and opens the page for whichever is missing.

   ```powershell
   powershell -ExecutionPolicy Bypass -File install.ps1
   ```

3. Start Shizuku, then follow the steps Rear Deck shows on the front screen: Shizuku access, notification access,
   and *No restrictions* for the battery.
4. Turn the phone over and swipe up.

Add `-Check` to the command to see what is in place without changing anything.

**After a restart,** start Shizuku again, because it runs without root. Rear Deck reconnects by itself. Until then the
rear screen is simply Xiaomi's.

## Phones

| Phone | Rear screen | |
|---|---|---|
| **Xiaomi 17 Pro Max** | 2.9" | Built and tested on it: HyperOS 4.0.8, Android 17, China ROM |
| Xiaomi 18 Pro Max | 2.9" | Not tested yet. The rear screen is the same size, so it is the likeliest to fit |
| Xiaomi 17 Pro, 18 Pro | 2.7" | Not tested yet. The layout scales with the screen, but the camera positions are the 17 Pro Max's |

The installer warns you on anything but a 17 Pro Max.

## Good to know

<details>
<summary><b>Battery and sleep</b></summary>

- **Set Rear Deck to "No restrictions"** (App info, Power). HyperOS freezes it in the background otherwise, and the
  swipes stop working. The app tells you if this is off.
- **Auto-off.** An app left untouched for 4 minutes lets the rear screen sleep; waking it brings the app back. Choose
  2, 4 or 10 minutes, or never. Talking to ChatGPT or waiting for its answer doesn't count as untouched. It has no
  effect while Android's "stay awake while plugged in" is keeping screens on.

</details>

<details>
<summary><b>With the phone locked</b></summary>

- **Nothing new can be opened** from the rear while the phone is locked, apart from Xiaomi's camera. The notification
  list shows only as much as your lock screen is set to. An app you already had open stays usable; *Keep the open app
  usable* turns that off.
- **Rear PIN (optional).** Pick a four-digit code and the apps it may open, and you can use those on the rear without
  unlocking the phone. While a Rear PIN is set, every app needs it on a locked phone, even one that was already open.
  It is asked for again when the rear sleeps, is covered, or is left alone. Five wrong tries start a delay and ten
  block it until the phone is unlocked.
- **The PIN protects the rear only,** and is only as private as the people who know it. Leave banking and password
  apps off the list.

</details>

<details>
<summary><b>How apps look</b></summary>

- **Two shapes.** Apps open phone-shaped, except landscape-only ones, which open wide. Change it for one app from its
  controls, or for all of them in settings.
- **Black screens.** Banking apps and protected video show black beside the cameras. A rear-ready APK avoids that.
- **Rear-ready apps** use the whole panel, with their background running behind the lenses, and have a blue dot on
  their icon. [docs/REAR-API.md](docs/REAR-API.md) shows how to make one.

</details>

<details>
<summary><b>HyperOS updates</b></summary>

An update can change what this relies on. If the swipes stop, check here for a newer version. With Rear Deck switched
off, the rear screen is simply Xiaomi's.

</details>

## How it works

HyperOS refuses to show most apps on the rear display, and refuses overlay windows from other apps. So Rear Deck is
built in two halves:

- **A small server** (`server/`) runs as the shell user through Shizuku. It watches the rear touch panel for swipes that
  start at an edge, owns a private virtual display (the "stage") that ordinary apps run on, and moves apps between screens.
- **A see-through window** (`ui/RearActivity`) sits above Xiaomi's rear home. It draws the drawer, the notifications and
  the stage's pixels, and passes touches to the app on the stage.

<details>
<summary><b>Around the code</b></summary>

- `core/RearController` holds all of the behaviour.
- `core/NotificationHub` mirrors the notification shade in memory.
- `server/ChatBridge` reads ChatGPT's screen and presses its buttons; `ui/ChatScreen` is its rear screen. ChatGPT gets a
  second stage at the front screen's density, because it draws the replies in all of its windows at one size and would
  otherwise shrink the text on the front.
- `rear-kit/` is the drop-in kit for patching APKs so they use the full rear screen.

</details>

## Build

Open the folder in Android Studio, or:

```powershell
.\gradlew.bat :app:assembleRelease
```

Release builds are signed with the debug key of the computer that made them. The phone will want the APK from `dist/`
uninstalled before it accepts one you built yourself.

## Credits

[MiRearScreenSwitcher](https://github.com/AntiOblivionis/MiRearScreenSwitcher) showed that `miui.rear.policy`, the rear
proximity sensor and per-display wake locks work without root. The lens positions are measurements published by the
HyperRear project. No code was taken from either.

Rear Deck is an independent project, not affiliated with Xiaomi, OpenAI or any other company whose app is pictured.
App names and logos belong to their owners.

<sub>The pictures of the drawer, the notifications and the gestures are drawings made to the app's own measurements, with
made-up messages. Logos from [gilbarbara/logos](https://github.com/gilbarbara/logos) and [Simple Icons](https://simpleicons.org/).</sub>
